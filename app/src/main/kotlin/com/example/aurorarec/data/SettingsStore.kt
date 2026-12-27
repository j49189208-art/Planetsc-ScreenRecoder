package com.lbc.liblcat.planetsc.app.data

import android.content.Context
import com.lbc.liblcat.planetsc.app.model.RecordingConfig
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 外观模式：跟随系统 / 深色 / 浅色。 */
enum class ThemeMode { SYSTEM, DARK, LIGHT }

/**
 * 录制设置的持久化。用 SharedPreferences 是刻意的选择：这份数据很小、
 * 需要在服务进程/Activity 之间同步读取，且不依赖协程调度即可拿到当前值。
 */
class SettingsStore(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(load())
    val config: StateFlow<RecordingConfig> = _config.asStateFlow()

    private val _themeMode = MutableStateFlow(
        runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)!!)
        }.getOrDefault(ThemeMode.SYSTEM),
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        if (_themeMode.value == mode) return
        _themeMode.value = mode
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    /** 自定义的应用背景图片（内部存储路径）；null 表示默认深空背景。 */
    private val _backgroundPath = MutableStateFlow(
        prefs.getString(KEY_BACKGROUND_PATH, null)?.takeIf { File(it).exists() },
    )
    val backgroundPath: StateFlow<String?> = _backgroundPath.asStateFlow()

    fun setBackgroundPath(path: String?) {
        _backgroundPath.value = path
        prefs.edit().putString(KEY_BACKGROUND_PATH, path).apply()
    }

    /** 自定义悬浮球图标路径；null 表示默认星球图标。 */
    private val _overlayIconPath = MutableStateFlow(
        prefs.getString(KEY_OVERLAY_ICON_PATH, null)?.takeIf { File(it).exists() },
    )
    val overlayIconPath: StateFlow<String?> = _overlayIconPath.asStateFlow()

    fun setOverlayIconPath(path: String?) {
        _overlayIconPath.value = path
        prefs.edit().putString(KEY_OVERLAY_ICON_PATH, path).apply()
    }

    /** 悬浮球尺寸（dp），范围 40–88，默认 56。 */
    private val _overlaySizeDp = MutableStateFlow(
        prefs.getFloat(KEY_OVERLAY_SIZE_DP, DEFAULT_OVERLAY_SIZE_DP).coerceIn(40f, 88f),
    )
    val overlaySizeDp: StateFlow<Float> = _overlaySizeDp.asStateFlow()

    fun setOverlaySizeDp(sizeDp: Float) {
        val coerced = sizeDp.coerceIn(40f, 88f)
        _overlaySizeDp.value = coerced
        prefs.edit().putFloat(KEY_OVERLAY_SIZE_DP, coerced).apply()
    }

    fun update(transform: (RecordingConfig) -> RecordingConfig) {
        val next = transform(_config.value)
        _config.value = next
        save(next)
    }

    fun get(): RecordingConfig = _config.value

    private fun load(): RecordingConfig {
        val defaults = RecordingConfig()
        return RecordingConfig(
            resolution = prefs.enumOf("resolution", defaults.resolution),
            customWidth = prefs.getInt("custom_width", defaults.customWidth),
            customHeight = prefs.getInt("custom_height", defaults.customHeight),
            frameRate = prefs.enumOf("frame_rate", defaults.frameRate),
            customFps = prefs.floatCompat("custom_fps", defaults.customFps),
            codec = prefs.enumOf("codec", defaults.codec),
            quality = prefs.enumOf("quality", defaults.quality),
            bitRateMbps = prefs.floatCompat("bit_rate_mbps", defaults.bitRateMbps),
            audio = prefs.enumOf("audio", defaults.audio),
            audioBitRate = prefs.getInt("audio_bitrate", defaults.audioBitRate),
            silentCapture = prefs.getBoolean("silent_capture", defaults.silentCapture),
            aspectRatio = prefs.enumOf("aspect_ratio", defaults.aspectRatio),
            customAspectW = prefs.floatCompat("aspect_w", defaults.customAspectW),
            customAspectH = prefs.floatCompat("aspect_h", defaults.customAspectH),
            orientation = prefs.enumOf("orientation", defaults.orientation),
            targetUids = prefs.getString("target_uids", null)
                ?.split(',')
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.toSet()
                ?: defaults.targetUids,
        )
    }

    companion object {
        const val PREFS_NAME = "aurora_settings"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_BACKGROUND_PATH = "app_background_path"
        const val KEY_OVERLAY_ICON_PATH = "overlay_icon_path"
        const val KEY_OVERLAY_SIZE_DP = "overlay_size_dp"
        const val DEFAULT_OVERLAY_SIZE_DP = 56f
    }

    private fun save(config: RecordingConfig) {
        prefs.edit()
            .putString("resolution", config.resolution.name)
            .putInt("custom_width", config.customWidth)
            .putInt("custom_height", config.customHeight)
            .putString("frame_rate", config.frameRate.name)
            .putFloat("custom_fps", config.customFps)
            .putString("codec", config.codec.name)
            .putString("quality", config.quality.name)
            .putFloat("bit_rate_mbps", config.bitRateMbps)
            .putString("audio", config.audio.name)
            .putInt("audio_bitrate", config.audioBitRate)
            .putBoolean("silent_capture", config.silentCapture)
            .putString("aspect_ratio", config.aspectRatio.name)
            .putFloat("aspect_w", config.customAspectW)
            .putFloat("aspect_h", config.customAspectH)
            .putString("orientation", config.orientation.name)
            // UID 集合存成逗号分隔串，避免 SharedPreferences 不支持 Set<Int>。
            .putString("target_uids", config.targetUids.joinToString(","))
            .apply()
    }

    private inline fun <reified T : Enum<T>> android.content.SharedPreferences.enumOf(
        key: String,
        fallback: T,
    ): T {
        val raw = getString(key, null) ?: return fallback
        return enumValues<T>().firstOrNull { it.name == raw } ?: fallback
    }

    /**
     * 读 Float，兼容旧版本以 Int 写入的同名键。
     *
     * SharedPreferences 的类型是死的：同一个键先前用 putInt 写过，再 getFloat
     * 会直接抛 ClassCastException，整个设置加载就崩了。自定义比例以前是整数，
     * 现在允许小数（2.35:1 这类），所以必须两边都能读。
     */
    private fun android.content.SharedPreferences.floatCompat(
        key: String,
        fallback: Float,
    ): Float = try {
        getFloat(key, fallback)
    } catch (_: ClassCastException) {
        try {
            getInt(key, fallback.toInt()).toFloat()
        } catch (_: ClassCastException) {
            fallback
        }
    }
}
