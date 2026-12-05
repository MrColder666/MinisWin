# Changelog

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
