# 更新日志 / Changelog

## 1.4

版本号 / Version code：`versionCode 5` / `versionName 1.4`

### 新功能 / New Features
- **外观模式切换**：支持「跟随系统 / 深色 / 浅色」，立即生效并持久化，5 种外语同步补全。/ Appearance mode: Follow system / Dark / Light, persisted immediately.
- **自定义背景**：可将相册图片设为应用背景，自动叠加主题色遮罩保证文字可读性。/ Custom app background image with an automatic legibility scrim.
- **自定义悬浮球**：支持更换悬浮球图标与调整大小（40–88dp），悬浮窗使用 Planet.svg 行星矢量路径。/ Custom floating ball icon and size (40–88dp), drawn with the Planet.svg vector.
- **最低系统降至 Android 10（API 29）**：补齐旧系统屏幕尺寸读取与 Android 10–12 存储权限。/ Lowered minimum SDK to Android 10 (API 29).

### 星球视觉与悬浮窗 / Planet Visuals & Floating Window
- 首页录制键改用 Planet.svg 透明矢量：星环缓慢上下浮动、点击轻晃，青紫与暖黄平滑渐变。/ Home record dial uses Planet.svg paths with bobbing ring, tap wobble, and smooth color transition.
- 悬浮窗待机为圆形、录制展开为胶囊：左侧黄色星球（点击展开/收起）→ 结束录制 → 时间 → 暂停。/ Idle circle expands into a recording capsule: yellow planet (expand/collapse) → Stop → Timer → Pause.
- 顶栏改为向下渐淡的渐变模糊并与状态栏融合；支持自定义背景与星空背景。/ Top bar uses progressive fading blur merged with the status bar.
- 背景星点缓慢漂移循环回绕，不闪烁。/ Slow drifting stars with wrap-around.

### 修复与性能 / Fixes & Performance
- 修复停止录制时等待超时导致编码器异常回调误删成品文件的问题；MP4 写入相册统一使用 `video/mp4` 并校验字节数。/ Fixed stop-time race deleting the output file; enforced `video/mp4` container MIME and byte-count verification.
- 修复编码器尺寸粗粒度回退导致画面降到 430x958 变糊的问题，改为细步长逼近支持上限并提高自动码率。/ Fixed coarse encoder size fallback (e.g. 430x958) causing blurry recordings; finer size search and higher auto bitrate.
- 优化应用选择器：图标异步加载并缓存、点击不重复扫描，消除卡顿。/ App picker performance: async cached icons and no redundant package scans.
- 针对模拟器/虚拟机优化：自动降载软件编码器、减少高开销模糊与动画，并兼容拒绝第二悬浮窗的环境（关闭区自动兼容）。/ Emulator improvements: software-encoder load cap, reduced blur/animation cost, and dismiss-zone fallback for containers rejecting a second overlay window.
- 声音范围入口移至录制按钮下方，移除参数页旧入口。/ Moved sound-scope entry below the record button.

## 1.3.0

版本号：`versionCode 4` / `versionName 1.3.0`

### 新功能

- **左右滑动切换页签**：三个页面改为 `HorizontalPager`，滑动跟手、点底栏有位移动画
- **删除可撤销**：删除录像后进入 5 秒倒计时（横幅四周有黄色倒计时描边），期间可点「撤销」恢复；倒计时结束才真正从相册删除。撤销期间再次删除会先落盘上一批
- **批量处理**：录像列表新增「选择」模式，支持全选/取消全选、批量分享（`ACTION_SEND_MULTIPLE`）、批量删除（同样走可撤销流程）
- **录像缩略图**：列表每条显示真实帧缩略图，文件名显示为 `2026-12-23 16:14:49`，规格信息拆成固定三行
- **顶/底栏高斯模糊**：接入 haze（`dev.chrisbanes.haze:haze:2.3.0` + `haze-blur`），滚动内容从栏下经过时被模糊
- **提示横幅改为悬浮**：横幅浮在底栏上方、覆盖内容而不是挤压卡片，出现时渐显 + 从下往上轻移

### 改进

- 底栏选中态更明显：选中项用主色图标与 SemiBold 文字，指示器换成主色 22% 浅底
- 「授权与增强」卡片精简：能力标签改为自动折行，root 探测原始报错移进标签详情，冗余说明合并为一句；悬浮控制条改成开关行；日志入口整行可点
- 配色恢复深空蓝（`#080D18` 底、`#111B2E` 卡片），并去掉 secondary 的绿色，避免出现「蓝控件 + 绿滑轨」撞色
- 新增字阶（大标题加重收紧、卡片标题加重、中号文字 Medium）
- 卡片改用 MD3 `surfaceContainer` + 细描边，深度不再靠叠半透明灰
- 滑块（帧率/码率）去掉 Material3 默认的轨道末端停止指示点
- 页头副标题改为显示本机真实分辨率与刷新率，并常驻固定在顶部
- 语言选择不再重复显示「语言」标签
- 英文与其它语言若干译文重写（原为直译/语义不准）

### 修复

- 悬浮球默认位置会压住首页卡片文字；现在首次显示贴右边缘，松手后自动吸附到最近左右边缘
- Shizuku 状态标签在「未运行」时仍显示对勾图标
- 录像列表空态文案指向了不存在的按钮
- 悬浮球与「悬浮控制条」开关同屏时的语义重复

### 移除 / 变更

- 自定义的阻尼 overscroll 已移除，改回系统自带效果（自写版本存在抖动、乱弹、极限处久留等问题）
- 模块 `languageLevel` 由 `JAVA_8` 提升为 `JAVA_17`（haze 依赖要求 JVM 11+）

### 已知遗留

- 首页规格摘要仍是一行较密的信息
- 录制方向选项行在部分屏幕上会被底栏压住一部分
- 语言选项按每行两个折行，占用的垂直空间偏多

## 1.2.0-rc1 及更早

无归档记录。
