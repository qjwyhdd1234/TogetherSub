# TogetherSub 同影译（Android 悬浮字幕翻译软件）

专为在安卓手机上使用 **Togetherly「一起看」**（以及其他本地播放器、浏览器视频、非 DRM 视频软件）观看外语电视剧和电影而设计的实时屏幕字幕 OCR 翻译应用。

## 核心功能

- **三语任意互译**：支持 **中文（ZH）、英语（EN）、俄语（RU）** 自动识别或指定互译。
- **仅显示译文单语悬浮窗**：减少遮挡 Togetherly 聊天与视频画面；支持拖拽位置、调整字号/透明度、以及**锁定防误触**（触摸穿透到底层视频）。
- **Togetherly 竖屏 / 横屏双布局记忆**：竖屏「一起看」（视频在上、聊天在下）与横屏全屏播放的 OCR 框选区与译文条位置独立保存，旋转屏幕自动切换。
- **本地离线 + 云端 AI 混合架构**：
  - **离线 OCR（默认主力）**：内置 **PaddleOCR `PP-OCRv5 Mobile`** ONNX 模型（中/英通用识别 + 东斯拉夫/俄语识别 + 文本检测），配合相邻双帧「动静分离」抑制人物走动与背景闪光干扰，并保留 ML Kit + Tesseract 兼容备用开关。
  - **离线翻译**：Google ML Kit 离线翻译模型（支持中/英/俄互译，无网或未填 API Key 时自动可用）。
  - **云端增强（默认预配 Gemini `gemini-3.5-flash-lite`）**：已默认预配好 Google Gemini 接口地址、视觉与文本模型及流式出字（SSE Streaming）、整屏自动识剧 + 角色人名专词表锁定、侧边半透明迷你字幕回看框与俄语系统自动预设「中文→俄语」；开源版安装包**不内置任何密钥**，填入你自己的 Gemini（或 DeepSeek / OpenRouter / OpenAI）API Key 即可直接使用。
- **防自识别遮罩与帧差分去重**：自动遮罩自身译文悬浮窗与识别框的重叠区域，避免自己翻译自己；仅在字幕画面变化时触发识别，低耗电高响应。

## 如何编译成手机安装包 (APK)

### 方式一：Android Studio 本地编译（最简单）
1. 在电脑安装 [Android Studio](https://developer.android.com/studio)（自带 JDK 17 与 Android SDK）。
2. 用 Android Studio 打开本文件夹 `TogetherSub`。
3. 等待 Gradle Sync 自动拉取依赖后，点击菜单 `Build -> Build Bundle(s) / APK(s) -> Build APK(s)`。
4. 将生成的 `app/build/outputs/apk/debug/app-debug.apk` 传到安卓手机安装即可（或插上数据线开 USB 调试直接点绿色运行按钮安装）。

### 方式二：GitHub Actions 云端自动打包（电脑无需装任何 SDK）
项目已自带 `.github/workflows/build-apk.yml`：
1. 将本工程上传到你的 GitHub 仓库（`main` 分支）。
2. 打开仓库的 **Actions** 页面，等待工作流跑完。
3. 在工作流底部的 **Artifacts** 中直接下载 `TogetherSub-debug-apk` 并解压安装。

## 在 Togetherly「一起看」里的使用步骤

1. 在「离线模型」页签中，按需下载 **俄语离线 OCR (`rus`)** 及 **中/英/俄 ML Kit 离线翻译模型**（若用云端 AI 模式且看英文剧，可免下翻译包）。
2. 在「主页」授予 **悬浮窗权限** 与 **通知权限**。
3. 选择原字幕语言（或`自动识别`）与目标显示语言，点击 **开启屏幕悬浮翻译**。
4. 系统弹出屏幕共享确认框时，推荐选择 **「共享整个屏幕」** 或 **「单个应用 → Togetherly」**（Android 14+ 支持单应用采集，隐私更好）。
5. 切回 Togetherly 的「一起看」，拖动蓝色虚线框罩住外语硬字幕，把译文悬浮条放在视频下方空白处，点击左侧悬浮球「**锁定**」即可安心看剧。

> 注意：若播放受强版权保护（DRM / `FLAG_SECURE`）的内容，Android 系统安全策略会将截帧画面置黑，属于系统级限制。
