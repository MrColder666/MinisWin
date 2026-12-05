# Changelog

## [v0.3.0] — 2026-12-05

内置浏览器接上了**真的 Chromium**（里程碑 M1，设计见 `docs/BROWSER-DESIGN.md`）。

### 新增
- **JCEF（Chromium 152）**：`me.friwi:jcefmaven:152.0.6`，纯 Java 引导，不引入 KCEF / compose-webview 这类用更高 Kotlin 编译的库（本工程编译器是 2.2.20）。
- **原生包随安装包一起发**：`:fetchJcefNatives` → `:unpackJcefNatives` → `:unpackJcefBundle` 把 `me.friwi:jcef-natives-windows-amd64` 解包到 `build/jcef`，`:prepareJcefAppResources` 再按 jpackage 的 `appResourcesRootDir` 布局放到 `windows/jcef`。安装后的应用从 `$APPDIR/jcef` 直接加载，**首次启动不联网下载 ~170 MB**。
- `com.openminis.desktop.web.CefRuntime`：进程内单例初始化（`CefAppBuilder` + `setInstallDir` + `setAppHandler`），持久化 profile 缓存放在 `%LOCALAPPDATA%\Minis\jcef\cache`，开启 `windowless_rendering_enabled`（M2 的 agent 标签要用 OSR），统一 UA。
- `CefBrowserSurface`：用 `SwingPanel` 承载 `CefBrowser.getUIComponent()`，浏览器随 Composable 生命周期创建/关闭（`DisposableEffect`），所有 AWT 组件操作都在 EDT 上。
- `BrowserWebViewHandle` 的 `loadURL / stopLoading / reload / goBack / goForward / clearCache` 现在真的驱动 `CefBrowser`；标题、地址、加载状态、前进后退可用性由 CEF 的 load/display handler 回写标签状态。

### 修复
- 内置浏览器标签不再是「只显示 URL + 用系统浏览器打开」的占位视图。

### 兜底
- Chromium 起不来（缺 VC++ 运行库、被杀软拦截、包损坏）时**不会崩**：`CefRuntime` 记录原因，界面退回 0.2.x 的行为（显示 URL + 用系统浏览器打开），并在视图里显示失败原因。
- 若安装包里没有原生包，退化路径是 `%LOCALAPPDATA%\Minis\jcef\bundle` 的首次下载，界面显示可见进度（打包版不会走到这里）。

### 已知限制
- 切标签会重建 `CefBrowser`（M2 的标签池会改成保留浏览器、只换组件）。
- `browser_use` 的截图 / DOM 动作、`minis://` scheme、下载、KaTeX 仍待 M2–M5。

## [v0.2.1] — 2026-12-05

### 修复
- **文件选择器接上了**：上游通过 SAF 取文件，桌面端的 `DesktopFilePickers.handler` 一直是空，导致「从文件选择…」、图片附件、选择文件夹全部静默返回「取消」。现在装的是原生 Windows 对话框（`FileDialog`），目录选择用 `JFileChooser`。
- 备份恢复的 `.minisbak` 导入因此可用（本地文件 / 本地文件夹目的地）。

## [v0.2.0] — 2026-12-05

首个可安装的 Windows 构建：**上游 OpenMinis `0-beta-build48` 的 UI 与功能原样编译**，不是重画。

### 新增
- `src/desktop`：独立的 Compose Multiplatform 桌面工程（Kotlin 2.2.20 / Compose 1.13.0 / JDK 17）。
- `port/upstream-files.txt`：编译清单——列出的上游文件由 `:syncUpstream` 原样复制编译，永不修改。
- 平台层：Android 框架 shim（Context / SharedPreferences / Intent / Bundle / Bitmap / Uri / Handler / Log / Base64 …）、AndroidX 支持库 shim、Coil 2 兼容层（含真实解码与内存缓存）、Room KMP 数据库（`AppDatabase` / `ProviderDatabase`）。
- 桌面替代实现：sandbox（PRoot → 宿主 shell）、service（前台服务 → 内存状态）、browser（WebView → 系统浏览器 + 占位视图）、offload、accessibility、webapp。
- `:syncUpstream` 的机械改写规则（每条都有注释）：`@RawQuery` 参数类型、SavedState getter 注入、ViewModel Factory 签名、Compose 文本样式、Skia 绘制桥接导入、对话框参数。

### 降级（Windows 上无对应能力，明确说明而不是假装成功）
- KaTeX 公式渲染为等宽 LaTeX；网页预览/内置浏览器改为「用系统浏览器打开」。
- PRoot rootfs、容器、DNS、镜像目录：仅提示不可用。
- 语音识别 / TTS / 通知 / 无障碍服务：空实现。
- 快捷分享（离屏 Android View 渲染）：改为桌面分享面板。

### 已知限制
- 本版本只验证到「编译 + 打包」，尚未在真机跑通全流程。
- 内部对话同步尚未实现（设计见 `docs/SYNC-DESIGN.md`）。

## [v1.14.1] — 2026-12-05

（早期 lixin786 基线上的 HTTP/1.1 流式修复，已被 v0.2.0 取代。）
