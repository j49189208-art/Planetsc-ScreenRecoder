# Planetsc

**开源许可 / License**：[GPL-3.0](LICENSE) · **包名 / Package**：`com.lbc.liblcat.planetsc.app` · **最低系统 / Min SDK**：Android 10 (API 29)

一款专注**内录（系统音频）**与**免弹窗录制**的 Android 录屏工具，采用 Kotlin + Jetpack Compose (Material 3) 构建，带有星球（Planet）主题视觉与灵活的悬浮控制窗。

An Android screen recorder focused on **internal (system) audio capture** and **consent-prompt-free recording**, built with Kotlin and Jetpack Compose (Material 3), featuring a planet-themed UI and a flexible floating controller.

## 截图 / Screenshots

<p align="center">
  <img src="dist/screenshots/en-1.png" width="230" alt="Planetsc Screenshot 1">
  <img src="dist/screenshots/en-2.png" width="230" alt="Planetsc Screenshot 2">
  <img src="dist/screenshots/en-3.png" width="230" alt="Planetsc Screenshot 3">
</p>

## 下载 / Download

- [GitHub Releases](https://github.com/j49189208-art/Planetsc-ScreenRecoder/releases)（1.4 版本请下载 `Planetsc-1.4.apk` / Download `Planetsc-1.4.apk` from Releases）
- 要求 Android 10（API 29）及以上。安装后按需授予麦克风、悬浮窗与通知权限。
- Requires Android 10 (API 29) or higher. Grant microphone, overlay, and notification permissions as needed.

---

## 中文说明

### ✨ 功能特性

#### 录制参数
- **分辨率**：360p / 480p / 720p / 1080p / 1440p / 原生画质 / 自定义宽高
- **画面比例**：跟随屏幕 / 16:9 / 4:3 / 3:2 / 1:1 / 21:9 / 自定义（支持小数，按比例裁切不拉伸）
- **帧率**：20–120 帧，滑块调节或手动输入
- **码率**：0（自动按分辨率 / 帧率 / 编码器计算推荐值，并标注在滑块上）/ 手动设置
- **编码**：自动 / H.264 / H.265（编码器能力不足时自动回退并调整至可用最大尺寸）
- **录制方向**：自动（录制中旋转自动重排像素铺满画布）/ 竖屏 / 横屏

#### 内录（系统音频）
三条路径按本机能力自动回退：

| 路径 | 前提 |
| --- | --- |
| 特权内录 | 刷入「导出特权模块」生成的 Magisk 模块并重启，获得 `CAPTURE_AUDIO_OUTPUT` |
| root 助手 | KernelSU / Magisk / APatch，走 `REMOTE_SUBMIX`（要求 ROM 带 `r_submix` HAL） |
| 系统录屏授权 | 无需 root，内录范围受被录应用策略限制 |

- 支持只录麦克风、只录内录或两者混录。
- **声音范围入口**：录制键正下方点击「声音范围」即可选择只录哪些应用的 UID 声音（带搜索和图标缓存的应用选择器），界面更精简。

#### 免弹窗录制
以 root 调用系统 `screenrecord`，跳过系统录屏授权弹窗。代价是不能自由选择编码器与精确帧率；若设备缺少 `r_submix`，只能录麦克风。

#### 星球悬浮控制窗
- 与首页一致的行星矢量图标（支持在设置中**自定义悬浮球图标与大小**）。
- **待机态为正圆**：直接点击开始录制；拖动可移动位置并贴边。
- **录制态平滑展开为胶囊**：从左往右依次为 **黄色星球（点击展开/收起）→ 结束录制 → 时间 → 暂停/继续**；点击左侧星球可收起成圆继续录制，再点一下展开。
- 颜色过渡平滑，支持拖动到关闭区域收起本次悬浮窗。

#### 录像管理
- 缩略图预览，文件名显示为 `2026-12-23 16:14:49` 这样的时间格式，点击直接调用相册/播放器播放。
- **删除可撤销**：删除后 5 秒倒计时，期间可撤销恢复。
- **批量处理**：选择模式下可全选、批量分享（`ACTION_SEND_MULTIPLE`）与批量删除（同样可撤销）。

#### 星球视觉与个性化
- **Planet 图标语言**：首页录制按钮使用 Planet.svg 行星矢量路径，星环缓慢上下浮动、点击轻晃，录制时星球平滑渐变为暖黄色并带柔和发光。
- **动态星空**：少量多色星点缓慢漂移且循环回绕（不会飘光），部分带轻微光晕。
- **渐变模糊**：顶栏采用自上而下强度递减的渐变模糊与状态栏融合；底部导航栏小半径玻璃模糊（Android 13+，Android 12 及以下自动退化为半透明纯色保证流畅）。
- **外观模式**：设置 → 外观，支持「跟随系统 / 深色 / 浅色」，实时生效并持久化。
- **自定义背景**：支持设置相册图片为应用背景，并自动叠加主题色遮罩保证文字与卡片可读性。
- **性能优化**：模拟器或软件编码器环境下自动关闭高开销模糊与动画，并将软件编码自动降载，避免拖慢整个界面。

#### 其他
- **6 种语言**：简体中文、English、繁體中文、日本語、한국어、Español，可跟随系统；语言包为 `assets/i18n/` 下的 JSON 文件，添加语言无需改代码（详见 [LANGUAGE_PACKS.md](LANGUAGE_PACKS.md)）。
- **应用内日志**：设置页可查看、复制运行日志，方便排障。

### 权限说明

| 权限 | 用途 |
| --- | --- |
| `RECORD_AUDIO` | 录制麦克风声音 |
| `QUERY_ALL_PACKAGES` | 仅用于「只录哪些应用声音」的选择器列出已安装应用，不做统计或上报 |
| `CAPTURE_AUDIO_OUTPUT` | 系统签名级权限，仅通过自建 Magisk 模块生效 |
| `SYSTEM_ALERT_WINDOW` | 显示悬浮控制球 / 控制条 |
| `POST_NOTIFICATIONS` / `FOREGROUND_SERVICE_*` | 录制前台服务通知（mediaProjection / microphone / dataSync） |
| `READ_MEDIA_VIDEO` / `READ_EXTERNAL_STORAGE` | 读取录像列表（后者仅 Android 12L 及以下） |

### 构建

环境要求：JDK 21、Gradle 9.3.1（已附 Wrapper）、AGP 9.1.0、Kotlin 2.4.0、Android SDK Platform 37 与 Build-Tools 36+。

```sh
# Linux / macOS
./gradlew :app:assembleRelease

# Windows
.\gradlew.bat :app:assembleRelease
```

构建产物：`app/build/outputs/apk/release/app-release.apk`

Release 默认生成未签名 APK。若需自动签名，请在 `gradle.properties`（或 `~/.gradle/gradle.properties`）中配置：

```properties
PLANETSC_KEYSTORE=/path/to/release.jks
PLANETSC_KEYSTORE_PASSWORD=******
PLANETSC_KEY_ALIAS=key0
PLANETSC_KEY_PASSWORD=******
```

---

## English

### ✨ Features

#### Recording
- **Resolution**: 360p / 480p / 720p / 1080p / 1440p / Native / Custom width & height
- **Aspect ratio**: Follow screen / 16:9 / 4:3 / 3:2 / 1:1 / 21:9 / Custom (decimals supported; crops instead of stretching)
- **Frame rate**: 20–120 fps, via slider or direct numeric input
- **Bitrate**: 0 (auto-computed recommendation based on size, fps and codec, marked on the slider) / manual
- **Codec**: Auto / H.264 / H.265 (automatically falls back and fits the encoder's supported max size when unsupported)
- **Orientation**: Auto (re-arranges pixels on rotation) / Portrait / Landscape

#### Internal Audio Capture
Three paths with automatic fallback by device capability:

| Path | Requirement |
| --- | --- |
| Privileged capture | Flash the Magisk module exported by the app and reboot to obtain `CAPTURE_AUDIO_OUTPUT` |
| Root helper | KernelSU / Magisk / APatch via `REMOTE_SUBMIX` (ROM must include `r_submix` HAL) |
| System recording consent | No root needed; capture scope is limited by each app's policy |

- Mic only, internal audio only, or both mixed together.
- **Sound scope entry**: tap the sound-range row directly below the record button to pick specific app UIDs (searchable, cached icons); removed from the parameter list to keep it clean.

#### Consent-Prompt-Free Recording
Invokes `screenrecord` with root to bypass the system consent dialog. Trade-off: no codec / exact FPS selection; only microphone audio is available on devices without `r_submix`.

#### Planet Floating Controller
- Uses the same planet vector glyph as the home screen; **custom icon and size** supported in Settings.
- **Idle state is a circle**: tap to start; drag to reposition (snaps to screen edges).
- **Recording expands smoothly into a capsule**: from left to right: **Yellow planet (tap to expand/collapse) → Stop → Timer → Pause/Resume**. Tapping the yellow planet collapses back to a circle while recording continues, or expands again.
- Smooth color transitions; drag to the dismiss zone to hide for the current session.

#### Recording Library
- Thumbnail previews and human-readable timestamp names (`2026-12-23 16:14:49`); tap to open in gallery/player.
- **Undoable deletion**: 5-second countdown with Undo.
- **Batch actions**: select all, batch share (`ACTION_SEND_MULTIPLE`), and batch delete (also undoable).

#### Planet Design & Customization
- **Planet glyph**: the home record button uses the Planet.svg vector with a gently bobbing ring, a subtle wobble on tap, and a smooth fade to warm yellow with glow while recording.
- **Live starfield**: a small set of tinted stars drifts slowly and wraps around the screen, some with a soft glow.
- **Progressive blur**: top bar uses a fading progressive blur merged with the status bar; bottom navigation uses a subtle glass blur on Android 13+ and falls back to a clean translucent surface on Android 12 and below for smoothness.
- **Appearance mode**: Settings → Appearance → Follow system / Dark / Light, applied immediately and persisted.
- **Custom background**: pick any image as the app background with an automatic theme-colored overlay for legibility.
- **Performance**: on emulators or software encoders, heavy blurs/animations are reduced and software encoding is automatically downscaled to avoid UI lag.

#### Others
- **6 languages**: Simplified Chinese, English, Traditional Chinese, Japanese, Korean, Spanish, plus Follow system; language packs are JSON files in `assets/i18n/` — add languages without touching code (see [LANGUAGE_PACKS.md](LANGUAGE_PACKS.md)).
- **In-app logs**: view and copy runtime logs from Settings.

### Permissions

| Permission | Purpose |
| --- | --- |
| `RECORD_AUDIO` | Record microphone audio |
| `QUERY_ALL_PACKAGES` | Only to list installed apps in the per-app audio picker; never collected or reported |
| `CAPTURE_AUDIO_OUTPUT` | Signature-level permission, effective only via the self-built Magisk module |
| `SYSTEM_ALERT_WINDOW` | Floating ball / controller |
| `POST_NOTIFICATIONS` / `FOREGROUND_SERVICE_*` | Recording foreground service notifications |
| `READ_MEDIA_VIDEO` / `READ_EXTERNAL_STORAGE` | Read recorded videos list |

### Build

Requires JDK 21, Gradle 9.3.1 (wrapper included), AGP 9.1.0, Kotlin 2.4.0, Android SDK Platform 37 and Build-Tools 36+.

Run `./gradlew :app:assembleRelease` (or `.\gradlew.bat :app:assembleRelease` on Windows).

Output: `app/build/outputs/apk/release/app-release.apk` (unsigned by default). To sign automatically, set `PLANETSC_KEYSTORE`, `PLANETSC_KEYSTORE_PASSWORD`, `PLANETSC_KEY_ALIAS`, and `PLANETSC_KEY_PASSWORD` in `gradle.properties` or `~/.gradle/gradle.properties`.

---

## 项目结构 / Project Structure

源码包名为 `com.lbc.liblcat.planetsc.app`，目录沿用早期路径 `app/src/main/kotlin/com/example/aurorarec/`。
Source package is `com.lbc.liblcat.planetsc.app`; directories keep the legacy `app/src/main/kotlin/com/example/aurorarec/` layout.

## 🤝 反馈与 Issue / Feedback

欢迎提交 Issue 反馈问题或建议！
Issues and suggestions are welcome!

## 许可证 / License

本项目采用 [GNU General Public License v3.0](LICENSE) 开源，**禁止闭源再分发**：任何修改或衍生作品在分发时都必须以 GPL-3.0 同样开源。

Licensed under **GPL-3.0**; closed-source redistribution is prohibited. Any modified or derivative works must be released under GPL-3.0 when distributed.

Copyright (C) 2026 Planetsc contributors (`j49189208-art`).
