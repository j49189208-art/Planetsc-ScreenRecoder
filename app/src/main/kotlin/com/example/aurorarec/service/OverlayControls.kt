package com.lbc.liblcat.planetsc.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.PathInterpolator
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import com.lbc.liblcat.planetsc.app.data.SettingsStore
import com.lbc.liblcat.planetsc.app.util.AppLog
import com.lbc.liblcat.planetsc.app.util.PlanetGlyphPaths
import kotlin.math.sin

/**
 * 常驻悬浮控制条。
 *
 * 两种模式：
 * - **待机**（[Mode.IDLE]）：只显示一个红色录制键。点它请求开始录制。
 * - **录制中**（[Mode.RECORDING]）：显示计时 + 暂停/继续 + 停止。
 *
 * 为什么待机模式也要常驻：用户希望切到任何应用都能随手开始/停止，
 * 而不是必须先回到 App 点录制。常驻悬浮球是这个交互的前提。
 *
 * ## 「开始」为什么必须经过一次系统弹窗
 *
 * Android 14+ 的 MediaProjection 授权 token 是**一次会话一次性**的，
 * 不能缓存复用，服务侧无法凭空发起录屏。所以点开始只能跳到 Activity
 * 走系统授权流程。这不是实现取舍，是平台强制。
 *
 * ## 实现用原生 View 而非 Compose
 *
 * 悬浮窗需要自己挂 WindowManager，没有 Activity/ComposeView 的生命周期。
 * 用 Compose 得额外搭 LifecycleOwner + SavedStateRegistry，
 * 为三个按钮的控件不划算。
 */
class OverlayControls(
    private val context: Context,
    /** 待机态点录制键时调用。 */
    private val onStartRequest: () -> Unit,
    private val onPauseToggle: () -> Unit,
    private val onStop: () -> Unit,
    /**
     * 用户把悬浮条拖进底部关闭区、成功收起时调用。
     *
     * 这里**只通知、不落盘任何「关闭」偏好**：拖拽关闭是本次会话的临时操作，
     * 下次进入 App（onResume 的 attach）或下次开始录制（RecordService 的 attach）
     * 悬浮条仍然会自动出现。所以控制器收到后只需要记日志、清掉引用。
     */
    private val onDismissed: () -> Unit = {},
) {

    enum class Mode { IDLE, RECORDING, PAUSED }

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /** 悬浮条本身就是直接挂在 WindowManager 上的窗口 View（不套外层容器、不扩全屏，杜绝位置错位）。 */
    private var bar: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null

    private var pauseIcon: ImageView? = null
    private var stopIcon: ImageView? = null
    private var recordIcon: ImageView? = null
    private var timerText: TextView? = null
    private var barHeight = 0

    private var mode = Mode.IDLE
    private var paused = false
    /** 当前窗口底板是否处于待机圆形形态。 */
    private var isIdleShape = true
    /** 录制时胶囊是否被用户收起成圆形（录制继续进行，仅隐藏操作控件）。 */
    private var collapsed = false
    private var shapeAnimator: ValueAnimator? = null

    /** 当前位置（窗口坐标），用于恢复上次拖到的位置。 */
    private var lastX = 24
    private var lastY = 160

    // ---- 拖拽关闭 ----
    /** 拖动时才挂出的「拖到这里关闭」圆区；不拖动时不占窗口。 */
    private var dismissZone: DismissZoneView? = null
    private var zoneCx = 0
    private var zoneCy = 0
    private var zoneRadius = 0
    /** 悬浮条当前是否压在关闭区上（决定松手时收起还是放回原处）。 */
    private var hoveringDismiss = false
    /** 当前是否正在拖动悬浮窗。 */
    private var isDraggingWindow = false
    /** 虚拟机容器不允许第二个悬浮窗时，退化为拖到屏幕底部中央时悬浮球变红提示。 */
    private var fallbackNoCircle = false

    val isShowing: Boolean get() = bar != null

    fun canShow(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        Settings.canDrawOverlays(context)
    } else {
        true
    }

    fun requestPermission() {
        if (canShow()) return
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:" + context.packageName),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun show() {
        if (bar != null) return
        if (!canShow()) {
            AppLog.w(TAG, "无悬浮窗权限，跳过显示")
            return
        }

        val density = context.resources.displayMetrics.density
        barHeight = activeHeightPx(density)
        loadPosition()
        // 首次显示（没存过位置）摆到右边缘、屏幕中线偏下：既贴边不挡内容，
        // 又在拇指够得到的区域。x 传屏幕宽度，后面的 clampInto 会把它拉到右边缘。
        val (screenW, screenH) = screenSize()
        val initialX = if (lastX < 0) screenW else lastX
        val initialY = if (lastY < 0) (screenH * 0.55f).toInt() else lastY

        val idleSize = idleSizePx(density)
        val overlayPrefs = context.applicationContext.getSharedPreferences(
            SettingsStore.PREFS_NAME, Context.MODE_PRIVATE,
        )
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding((barHeight * 0.10f).toInt(), 0, (barHeight * 0.10f).toInt(), 0)
            background = GradientDrawable().apply {
                cornerRadius = idleSize / 2f
                // 和 App 内一致的深空蓝 + 星青色细边
                setColor(0xE6111A2B.toInt())
                setStroke((1 * density).toInt(), 0x556FD3FF.toInt())
            }
        }

        // 顺序（录制展开态）：黄色星球（展开/收起）→ 停止 → 时间 → 暂停
        val planetSize = (barHeight * 0.52f).toInt()
        val controlSize = (barHeight * 0.82f).toInt()

        // 星球键：待机点它开始录制；录制/暂停时点它展开或收起胶囊
        recordIcon = ImageView(context).apply {
            setImageDrawable(IconPainter.record(Color.parseColor("#FFD27D")))
            val pad = (barHeight * 0.03f).toInt()
            setPadding(pad, pad, pad, pad)
            makeDraggable {
                val drawable = recordIcon?.drawable as? PlanetGlyphDrawable
                drawable?.wobble()
                when (mode) {
                    Mode.IDLE -> onStartRequest()
                    else -> {
                        collapsed = !collapsed
                        applyMode(animateShape = true)
                    }
                }
            }
        }
        // 用户自定义悬浮球图标：直接显示所选图片；未选择时使用 Planet.svg 路径。
        val customIcon = overlayPrefs.getString(SettingsStore.KEY_OVERLAY_ICON_PATH, null)
            ?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
        if (customIcon != null) {
            recordIcon?.setImageBitmap(customIcon)
            recordIcon?.scaleType = ImageView.ScaleType.FIT_CENTER
        }
        bar.addView(recordIcon, LinearLayout.LayoutParams(planetSize, planetSize))

        // 结束录制：仅在展开的录制/暂停态显示
        stopIcon = ImageView(context).apply {
            setImageDrawable(IconPainter.stop(Color.parseColor("#FFD27D")))
            setPadding(controlSize / 6, controlSize / 6, controlSize / 6, controlSize / 6)
            visibility = View.GONE
            makeDraggable { if (mode != Mode.IDLE) onStop() }
        }
        bar.addView(stopIcon, LinearLayout.LayoutParams(controlSize, controlSize))

        // 时间：位于停止与暂停之间
        timerText = TextView(context).apply {
            text = "00:00"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            visibility = View.GONE
            alpha = 0f
            setPadding((barHeight * 0.03f).toInt(), 0, (barHeight * 0.03f).toInt(), 0)
        }
        bar.addView(
            timerText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        // 暂停/继续，最右侧
        pauseIcon = ImageView(context).apply {
            setImageDrawable(IconPainter.pause(Color.WHITE))
            setPadding(controlSize / 5, controlSize / 5, controlSize / 5, controlSize / 5)
            visibility = View.GONE
            makeDraggable {
                if (mode == Mode.IDLE) return@makeDraggable
                paused = !paused
                setPaused(paused)
                onPauseToggle()
            }
        }
        bar.addView(pauseIcon, LinearLayout.LayoutParams(controlSize, controlSize))

        val lp = WindowManager.LayoutParams(
            idleSize,
            idleSize,
            overlayWindowType(),
            // 不可获得焦点，否则会抢走输入法/游戏手柄的焦点。
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // 先按屏幕范围钳一次：上次保存的位置可能来自横屏（x=1292），
            // 竖屏时屏幕只有 720 宽，悬浮条就被画在屏幕外面，日志里"已显示"
            // 但用户什么都看不到。
            val (sx, sy) = clampInto(initialX, initialY, barHeight, barHeight)
            x = sx
            y = sy
        }

        runCatching {
            windowManager.addView(bar, lp)
            this.bar = bar
            params = lp
            // 容器本身也挂拖动，这样按钮之间的间隙、计时文字区域同样能拖。
            bar.makeDraggable(null)
            applyMode()
            val (sw, sh) = screenSize()
            AppLog.d(
                TAG,
                "悬浮条已显示（待机态） loc=(${lp.x},${lp.y}) 屏幕 ${sw}x$sh",
            )
            bar.post { reclamp() }
            runCatching { context.registerComponentCallbacks(configCallbacks) }
        }.onFailure {
            AppLog.e(TAG, "悬浮条添加失败", it)
        }
    }

    /** 屏幕旋转等配置变化时把悬浮条重新拉回可见范围。 */
    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            if (!isDraggingWindow) bar?.post { reclamp() }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {}
    }

    /** 当前设置的悬浮球直径（dp），范围 40–88。 */
    private fun overlayBallDp(): Float = context.applicationContext
        .getSharedPreferences(SettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        .getFloat(SettingsStore.KEY_OVERLAY_SIZE_DP, SettingsStore.DEFAULT_OVERLAY_SIZE_DP)
        .coerceIn(40f, 88f)

    private fun idleSizePx(density: Float): Int = (overlayBallDp() * density).toInt()

    /** 录制胶囊高度随悬浮球一起缩放，默认球 56dp 时为 66dp。 */
    private fun activeHeightPx(density: Float): Int {
        val scale = overlayBallDp() / SettingsStore.DEFAULT_OVERLAY_SIZE_DP
        return (66f * scale * density).toInt().coerceAtLeast((48f * density).toInt())
    }

    /** 当前屏幕宽高（像素）。取不到就用 displayMetrics 兜底。 */
    private fun screenSize(): Pair<Int, Int> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }.getOrElse {
        val dm = context.resources.displayMetrics
        dm.widthPixels to dm.heightPixels
    }

    /** 把坐标钳进屏幕内，保证悬浮条整个可见。 */
    private fun clampInto(x: Int, y: Int, viewW: Int, viewH: Int): Pair<Int, Int> {
        val (sw, sh) = screenSize()
        val maxX = (sw - viewW).coerceAtLeast(0)
        val maxY = (sh - viewH).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    /** 悬浮窗类型。API 26 起必须用 APPLICATION_OVERLAY，否则 addView 直接抛异常。 */
    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    // ------------------------------------------------------------ 拖拽关闭

    /**
     * 开始拖动时挂出底部「拖到这里关闭」圆区。
     *
     * - 实体机：挂第二个独立悬浮窗圆区（允许），显示正常、松手位置判据精确；
     * - 虚拟机（拒绝第二个 2038 窗口）：不挂第二个窗口，使用屏幕底部同一圆心坐标做命中判定，
     *   命中时让悬浮球自身变红提示。
     * 两种情况下主悬浮窗本身都只用 lp.x/lp.y 跟随手指移动，从不移动到 (0,0)，因此不会左上角闪现。
     */
    private fun showDismissZone() {
        if (mode != Mode.IDLE || dismissZone != null) return
        val d = context.resources.displayMetrics.density
        val size = (DISMISS_ZONE_DP * d).toInt()
        val (sw, sh) = screenSize()
        val cx = sw / 2
        val cy = sh - (DISMISS_ZONE_BOTTOM_DP * d).toInt() - size / 2
        zoneCx = cx
        zoneCy = cy
        zoneRadius = size / 2
        hoveringDismiss = false

        val view = DismissZoneView(context)
        val lp = WindowManager.LayoutParams(
            size,
            size,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = cx - size / 2
            y = cy - size / 2
        }
        try {
            windowManager.addView(view, lp)
            dismissZone = view
            fallbackNoCircle = false
        } catch (t: Throwable) {
            dismissZone = null
            fallbackNoCircle = true
            AppLog.w(TAG, "关闭圆区独立窗口被当前环境拒绝，改用悬浮球变红提示：${t.message}")
        }
    }

    private fun hideDismissZone() {
        hoveringDismiss = false
        val zone = dismissZone
        dismissZone = null
        if (zone != null) runCatching { windowManager.removeView(zone) }
        if (fallbackNoCircle) {
            fallbackNoCircle = false
            paintBar(hovering = false)
        }
    }

    private fun paintBar(hovering: Boolean) {
        val d = context.resources.displayMetrics.density
        val h = bar?.height?.takeIf { it > 0 } ?: idleSizePx(d)
        bar?.background = GradientDrawable().apply {
            cornerRadius = h / 2f
            setColor(if (hovering) 0xF2FF3B5C.toInt() else 0xE6111A2B.toInt())
            setStroke(
                (1 * d).toInt(),
                if (hovering) 0xFFFFFFFF.toInt() else 0x556FD3FF.toInt(),
            )
        }
    }

    private fun updateDismissHover(lp: WindowManager.LayoutParams) {
        if (dismissZone == null && !fallbackNoCircle) return
        val view = bar ?: return
        val w = view.width.takeIf { it > 0 } ?: barHeight
        val h = view.height.takeIf { it > 0 } ?: barHeight
        val nearestX = zoneCx.coerceIn(lp.x, lp.x + w)
        val nearestY = zoneCy.coerceIn(lp.y, lp.y + h)
        val dx = (zoneCx - nearestX).toFloat()
        val dy = (zoneCy - nearestY).toFloat()
        val r = (zoneRadius * if (fallbackNoCircle) 1.3f else 1f).toFloat()
        setHovering(dx * dx + dy * dy <= r * r)
    }

    private fun setHovering(hit: Boolean) {
        if (hoveringDismiss == hit) return
        hoveringDismiss = hit
        dismissZone?.active = hit
        if (fallbackNoCircle) paintBar(hovering = hit)
        if (hit) {
            runCatching {
                bar?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    /** 松手落在关闭区：收起悬浮条。不写任何持久化偏好，下次照常自动显示。 */
    private fun dismissByUser() {
        AppLog.d(
            TAG,
            "悬浮条被拖入关闭区收起；未写入关闭偏好，回到 App 或开始录制时会重新显示",
        )
        hideDismissZone()
        onDismissed()
        hide()
    }

    /** 把当前悬浮条位置拉回屏幕内，并写回保存值。 */
    private fun reclamp() {
        if (isDraggingWindow) return
        val view = bar ?: return
        val container = bar ?: return
        val lp = params ?: return
        val w = view.width.takeIf { it > 0 } ?: barHeight
        val h = view.height.takeIf { it > 0 } ?: barHeight
        val (nx, ny) = clampInto(lp.x, lp.y, w, h)
        if (nx == lp.x && ny == lp.y) return
        AppLog.w(TAG, "悬浮条位置越界 (${lp.x},${lp.y}) → ($nx,$ny)")
        lp.x = nx
        lp.y = ny
        runCatching { windowManager.updateViewLayout(container, lp) }
        savePosition(nx, ny)
    }

    /**
     * 让某个 View 既能拖动悬浮条，又能在「点击」时触发 [onClick]。
     *
     * 为什么不能只在外层容器上设 OnTouchListener：
     * 内部的 ImageView 设了 OnClickListener 后会消费 ACTION_DOWN，
     * 父容器收不到触摸事件，等于拖不动。待机态只有一个按钮占满整条，
     * 表现就是「完全无法拖动」。
     *
     * 因此每个子 View 各自处理触摸，用位移阈值区分点击与拖动：
     * 抬起时若从未超过阈值 → 视为点击；超过过 → 视为拖动，不触发点击。
     *
     * [onClick] 传 null 表示该 View 只负责拖动（容器用）。
     */
    private fun View.makeDraggable(onClick: (() -> Unit)?) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        this.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (dx * dx + dy * dy) > TOUCH_SLOP_PX * TOUCH_SLOP_PX) {
                        dragging = true
                        isDraggingWindow = true
                        if (mode == Mode.IDLE) showDismissZone()
                    }
                    if (dragging) {
                        // 只用 lp.x/lp.y 移动窗口本身：永不移动窗口到 (0,0)，也不用子 View 平移补偿。
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        bar?.let {
                            runCatching { windowManager.updateViewLayout(it, lp) }
                        }
                        updateDismissHover(lp)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    isDraggingWindow = false
                    if (!dragging && onClick != null) onClick()
                    if (dragging) {
                        if (hoveringDismiss) {
                            dismissByUser()
                        } else {
                            hideDismissZone()
                            reclamp()
                            savePosition(lp.x, lp.y)
                            snapToEdge()
                        }
                    }
                    dragging = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    isDraggingWindow = false
                    hideDismissZone()
                    if (dragging) {
                        reclamp()
                        savePosition(lp.x, lp.y)
                    }
                    dragging = false
                    true
                }

                else -> false
            }
        }
    }

    /** 记住位置，下次显示时回到同一处。 */
    private fun savePosition(x: Int, y: Int) {
        lastX = x
        lastY = y
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_X, x)
                .putInt(KEY_Y, y)
                .apply()
        }
    }

    private fun loadPosition() {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // 没存过位置时不再用固定的 (24,160)：那个位置正好压在首页卡片的文字上。
        // -1 表示「还没摆过」，由 show() 按当前屏幕算一个贴右边缘的位置。
        lastX = prefs.getInt(KEY_X, -1)
        lastY = prefs.getInt(KEY_Y, -1)
    }

    /**
     * 松手后贴到最近的左右边缘。
     *
     * 悬浮球停在屏幕中间会一直压住内容，贴边是这类常驻控件的通行做法：
     * 横向只剩半个球宽占位，纵向位置完全由用户决定。
     */
    private fun snapToEdge() {
        if (isDraggingWindow) return
        val view = bar ?: return
        val container = bar ?: return
        val lp = params ?: return
        val w = view.width.takeIf { it > 0 } ?: barHeight
        val h = view.height.takeIf { it > 0 } ?: barHeight
        val (sw, _) = screenSize()
        val margin = (8 * context.resources.displayMetrics.density).toInt()
        val maxX = (sw - w).coerceAtLeast(0)
        val onLeftHalf = lp.x + w / 2 < sw / 2
        val targetX = if (onLeftHalf) margin else maxX - margin
        val (nx, ny) = clampInto(targetX.coerceIn(0, maxX), lp.y, w, h)
        if (nx == lp.x && ny == lp.y) return
        lp.x = nx
        lp.y = ny
        runCatching { windowManager.updateViewLayout(container, lp) }
        savePosition(nx, ny)
    }

    fun hide() {
        val view = bar ?: return
        isDraggingWindow = false
        hideDismissZone()
        shapeAnimator?.cancel()
        shapeAnimator = null
        isIdleShape = true
        runCatching { context.unregisterComponentCallbacks(configCallbacks) }
        runCatching { windowManager.removeView(view) }
        bar = null
        params = null
        pauseIcon = null
        stopIcon = null
        recordIcon = null
        timerText = null
        mode = Mode.IDLE
        paused = false
    }

    /** 切换模式并重排按钮可见性。 */
    fun setMode(newMode: Mode) {
        if (mode == newMode) return
        val previous = mode
        mode = newMode
        paused = newMode == Mode.PAUSED
        if (newMode == Mode.IDLE) collapsed = false
        if (previous == Mode.IDLE && newMode == Mode.RECORDING) collapsed = false
        applyMode(animateShape = true)
        AppLog.d(TAG, "悬浮条模式 → $newMode")
    }

    private fun applyMode(animateShape: Boolean = false) {
        val idle = mode == Mode.IDLE
        val expanded = !idle && !collapsed
        val circle = !expanded
        recordIcon?.visibility = View.VISIBLE
        stopIcon?.visibility = if (expanded) View.VISIBLE else View.GONE
        pauseIcon?.visibility = if (expanded) View.VISIBLE else View.GONE
        // 录制/暂停时星球变暖黄色（即使胶囊收起也保持黄色）
        (recordIcon?.drawable as? PlanetGlyphDrawable)?.setActive(!idle)
        val timer = timerText
        if (!expanded) {
            timer?.animate()?.cancel()
            timer?.visibility = View.GONE
            timer?.alpha = 0f
        } else if (timer != null) {
            if (timer.visibility != View.VISIBLE) {
                timer.visibility = View.VISIBLE
                timer.alpha = 0f
                timer.animate().alpha(1f).setDuration(240).start()
            } else {
                timer.alpha = 1f
            }
        }
        pauseIcon?.setImageDrawable(
            if (paused) IconPainter.play(Color.WHITE) else IconPainter.pause(Color.WHITE),
        )
        timerText?.setTextColor(if (paused) 0xFFFFC107.toInt() else Color.WHITE)
        if (isIdleShape != circle || !animateShape) {
            updateWindowShape(circle, animateShape && isIdleShape != circle)
        }
    }

    /**
     * 待机正圆 ↔ 录制胶囊的尺寸与圆角过渡。
     *
     * 宽度在动画期间用实测胶囊宽度（避免 WRAP_CONTENT 直接跳变），高度与圆角半径同步插值，
     * 所以矩形底板会像水滴一样平滑伸展开，而不是一下子换形状。
     */
    private fun updateWindowShape(idle: Boolean, animate: Boolean) {
        val view = bar ?: return
        val container = bar ?: return
        val p = params ?: return
        if (isDraggingWindow) return
        val density = context.resources.displayMetrics.density
        val idleSize = idleSizePx(density)
        val activeHeight = activeHeightPx(density)

        fun apply(w: Int, h: Int) {
            p.width = w
            p.height = h
            (view.background as? GradientDrawable)?.cornerRadius = h / 2f
            runCatching { windowManager.updateViewLayout(container, p) }
        }

        shapeAnimator?.cancel()
        shapeAnimator = null
        isIdleShape = idle

        if (!animate) {
            if (idle) {
                apply(idleSize, idleSize)
            } else {
                val targetW = measureActiveWidth(view, activeHeight, density)
                apply(targetW, activeHeight)
            }
            view.post { reclamp() }
            return
        }

        val startW = if (p.width > 0) p.width else view.width
        val startH = if (p.height > 0) p.height else view.height
        val targetH = if (idle) idleSize else activeHeight
        val targetW = if (idle) idleSize else measureActiveWidth(view, activeHeight, density)
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { value ->
                val f = value.animatedValue as Float
                val w = (startW + (targetW - startW) * f).toInt()
                val h = (startH + (targetH - startH) * f).toInt()
                apply(w.coerceAtLeast(1), h.coerceAtLeast(1))
            }
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (shapeAnimator === animation) {
                    shapeAnimator = null
                    view.post { reclamp() }
                }
            }
        })
        shapeAnimator = anim
        anim.start()
    }

    /** 量出录制胶囊需要的最小宽度。 */
    private fun measureActiveWidth(view: View, activeHeight: Int, density: Float): Int {
        val (sw, _) = screenSize()
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            (sw * 0.9f).toInt().coerceAtLeast(idleSizePx(density)),
            View.MeasureSpec.AT_MOST,
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(activeHeight, View.MeasureSpec.EXACTLY)
        view.measure(widthSpec, heightSpec)
        return view.measuredWidth.coerceAtLeast(idleSizePx(density))
    }

    fun setPaused(value: Boolean) {
        paused = value
        if (mode == Mode.IDLE) return
        pauseIcon?.setImageDrawable(
            if (value) IconPainter.play(Color.WHITE) else IconPainter.pause(Color.WHITE),
        )
        timerText?.setTextColor(if (value) 0xFFFFC107.toInt() else Color.WHITE)
    }

    fun setTimer(text: String) {
        timerText?.text = text
    }

    private companion object {
        const val TAG = "Overlay"

        const val PREFS = "overlay_pos"
        const val KEY_X = "x"
        const val KEY_Y = "y"

        /** 待机态的圆形底板直径（dp）。 */
        const val IDLE_SIZE_DP = 56f

        /** 录制/暂停态的胶囊高度（dp）；宽度随内容自适应。 */
        const val ACTIVE_HEIGHT_DP = 66f

        /** 判定「开始拖动」的位移阈值，单位像素。低于它视为点击。 */
        const val TOUCH_SLOP_PX = 12f

        /** 拖拽关闭圆区的直径（dp）。 */
        const val DISMISS_ZONE_DP = 62f

        /** 关闭区下缘距屏幕底部的高度（dp），避开手势导航条。 */
        const val DISMISS_ZONE_BOTTOM_DP = 132f
    }
}

/**
 * 「拖到这里关闭」圆区。
 *
 * 自己用 Canvas 画，而不是叠一层 drawable + 图：命中时要整体变色，
 * 一个 View 里改两个颜色字段就够，不用换图。
 */
private class DismissZoneView(context: Context) : View(context) {

    /** 悬浮条压在圆区上时置 true，圆区由半透明深色变成醒目的红色。 */
    var active: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f

        fill.color = if (active) 0xFFFF3B5C.toInt() else 0x99191D24.toInt()
        canvas.drawCircle(cx, cy, r, fill)

        cross.color = if (active) Color.WHITE else 0xE6FFFFFF.toInt()
        cross.strokeWidth = r * 0.15f
        val arm = r * 0.34f
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, cross)
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, cross)
    }
}

/**
 * 用 Canvas 画几个小图标，避免为悬浮条再引入 vector 资源。
 * 尺寸固定，按 Drawable 边界等比绘制。
 */
private object IconPainter {

    fun pause(color: Int): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                .apply { this.color = color }

            override fun draw(canvas: android.graphics.Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                val barW = w * 0.18f
                canvas.drawRoundRect(
                    w * 0.24f, h * 0.22f, w * 0.24f + barW, h * 0.78f,
                    barW / 2, barW / 2, paint,
                )
                canvas.drawRoundRect(
                    w * 0.58f, h * 0.22f, w * 0.58f + barW, h * 0.78f,
                    barW / 2, barW / 2, paint,
                )
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(cf: android.graphics.ColorFilter?) {
                paint.colorFilter = cf
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }

    fun play(color: Int): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                .apply { this.color = color; style = android.graphics.Paint.Style.FILL }
            private val path = android.graphics.Path()

            override fun draw(canvas: android.graphics.Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                path.reset()
                path.moveTo(w * 0.30f, h * 0.20f)
                path.lineTo(w * 0.78f, h * 0.50f)
                path.lineTo(w * 0.30f, h * 0.80f)
                path.close()
                canvas.drawPath(path, paint)
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(cf: android.graphics.ColorFilter?) {
                paint.colorFilter = cf
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }

    fun stop(color: Int): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                .apply { this.color = color; style = android.graphics.Paint.Style.FILL }

            override fun draw(canvas: android.graphics.Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                val r = w * 0.14f
                canvas.drawRoundRect(
                    w * 0.24f, h * 0.24f, w * 0.76f, h * 0.76f,
                    r, r, paint,
                )
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(cf: android.graphics.ColorFilter?) {
                paint.colorFilter = cf
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }

    /** 待机态的悬浮球：直接使用用户 Planet.svg 的星球与星环两条透明路径。 */
    fun record(@Suppress("UNUSED_PARAMETER") color: Int): android.graphics.drawable.Drawable =
        PlanetGlyphDrawable()
}

/**
 * 悬浮球用的星球图标 Drawable。
 *
 * 与首页录制键共用 [PlanetGlyphPaths] 的两条路径：
 * - 星球和星环都是透明底的矢量路径，只靠青紫渐变和光晕显形；
 * - 星环单独做缓慢的上下浮动（不绕中心旋转）；
 * - 点击时星环会轻轻晃动一下（[wobble]）。
 */
private class PlanetGlyphDrawable : android.graphics.drawable.Drawable() {
    private val bodyPath = PathParser.createPathFromPathData(PlanetGlyphPaths.BODY)!!
    private val ringPath = PathParser.createPathFromPathData(PlanetGlyphPaths.RING)!!
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val idleColors = intArrayOf(0xFF6FD3FF.toInt(), 0xFF8ED8FF.toInt(), 0xFFB485FF.toInt())
    private val activeColors = intArrayOf(0xFFFFC857.toInt(), 0xFFFFD27D.toInt(), 0xFFFFE9A8.toInt())
    private val argb = ArgbEvaluator()
    private var colorFraction = 0f
    private var colorAnimator: ValueAnimator? = null
    private var currentShader = LinearGradient(
        30f, 40f, 280f, 280f, idleColors, null, Shader.TileMode.CLAMP,
    )
    private var currentGlowColor = idleColors[0]
    private var bobPhase = 0f
    private var wobbleAngle = 0f
    private var alphaValue = 255
    private var bobAnimator: ValueAnimator? = null
    private var wobbleAnimator: ValueAnimator? = null

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (visible) startBob() else stopBob()
        return changed
    }

    private fun startBob() {
        if (bobAnimator != null) return
        bobAnimator = ValueAnimator.ofFloat(0f, (2.0 * Math.PI).toFloat()).apply {
            duration = 2400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                bobPhase = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    private fun stopBob() {
        bobAnimator?.cancel()
        bobAnimator = null
    }

    /** 录制/暂停时把星球和星环平滑过渡到暖黄色（反向切换则过渡回青紫色）。 */
    fun setActive(value: Boolean) {
        val target = if (value) 1f else 0f
        if (colorFraction == target) return
        colorAnimator?.cancel()
        colorAnimator = ValueAnimator.ofFloat(colorFraction, target).apply {
            duration = 380
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                colorFraction = anim.animatedValue as Float
                currentShader = lerpShader(colorFraction)
                currentGlowColor = argb.evaluate(colorFraction, idleColors[0], activeColors[0]) as Int
                invalidateSelf()
            }
            start()
        }
    }

    private fun lerpShader(fraction: Float): LinearGradient {
        val colors = IntArray(3) { i ->
            argb.evaluate(fraction, idleColors[i], activeColors[i]) as Int
        }
        return LinearGradient(30f, 40f, 280f, 280f, colors, null, Shader.TileMode.CLAMP)
    }

    /** 点击时星环轻轻晃动一下。 */
    fun wobble() {
        wobbleAnimator?.cancel()
        wobbleAnimator = ValueAnimator.ofFloat(0f, 4f, -3f, 2.2f, -1.5f, 0.8f, 0f).apply {
            duration = 520
            interpolator = LinearInterpolator()
            addUpdateListener {
                wobbleAngle = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val scale = minOf(w, h) / PlanetGlyphPaths.VIEWBOX * 0.96f
        val destCx = bounds.left + w / 2f
        val destCy = bounds.top + h / 2f
        val bobPx = sin(bobPhase) * minOf(w, h) * 0.02f

        fun layer(
            path: android.graphics.Path,
            expand: Float,
            dy: Float,
            wobble: Float,
            shaderMode: Boolean,
            color: Int,
            alpha: Int,
        ) {
            canvas.save()
            canvas.translate(destCx, destCy + dy)
            if (wobble != 0f) canvas.rotate(wobble)
            canvas.scale(scale * expand, scale * expand)
            canvas.translate(-PlanetGlyphPaths.CENTER_X, -PlanetGlyphPaths.CENTER_Y)
            paint.alpha = alpha
            if (shaderMode) {
                paint.shader = currentShader
            } else {
                paint.shader = null
                paint.color = color
            }
            canvas.drawPath(path, paint)
            canvas.restore()
        }

        val glowColor = currentGlowColor
        // 星球发光（静态）
        layer(bodyPath, 1.10f, 0f, 0f, false, glowColor, (alphaValue * 0.10f).toInt())
        layer(bodyPath, 1.05f, 0f, 0f, false, glowColor, (alphaValue * 0.17f).toInt())
        // 星环发光 + 上下浮动 + 点击晃动
        layer(ringPath, 1.10f, bobPx, wobbleAngle, false, glowColor, (alphaValue * 0.10f).toInt())
        layer(ringPath, 1.05f, bobPx, wobbleAngle, false, glowColor, (alphaValue * 0.17f).toInt())
        // 清晰的渐变图形
        layer(bodyPath, 1f, 0f, 0f, true, 0, alphaValue)
        layer(ringPath, 1f, bobPx, wobbleAngle, true, 0, alphaValue)
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
