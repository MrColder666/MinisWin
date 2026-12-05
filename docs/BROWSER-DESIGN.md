# 内置浏览器 · 设计（JCEF / Chromium）

目标：**功能完全对齐**，不是占位。上游在 Android 上用系统 WebView 实现的一切，桌面端都要有：
内置浏览器（多标签、地址栏、下载、历史）、网页预览、KaTeX 公式渲染、`browser_use` 全部动作、`minis://` 资源、cookie 管理。

## 引擎选择

**JCEF（Chromium Embedded Framework）**，通过 `me.friwi:jcefmaven` 引导（Chromium 152）。
不用 Electron/Tauri 套壳：我们要的是**在现有 Compose 应用内嵌一个浏览器**，而不是把应用塞进浏览器里。

打包：jcefmaven 的 native 包在构建期下载并解包进 app image（`jpackage` 的 `appResourcesRoot`），
运行时只从本地目录加载 —— 不能依赖首次启动联网下载 100MB。

## 两种渲染模式

| 用途 | 模式 | 说明 |
|---|---|---|
| 用户可见的浏览器标签、网页预览、KaTeX | 有窗口（windowed） | 通过 Compose `SwingPanel` 嵌入 `CefBrowser` 的 AWT 组件 |
| `browser_use` 驱动的 Agent 标签 | 离屏（OSR） | 固定视口 1280×800，不占用界面，`CefRenderHandler` 收像素 |

标签池（`BrowserTabPool`）为每个标签持有一个 `CefBrowser`；可见标签只有用户正在看的那一个，
其余（含全部 Agent 标签）走 OSR。切换标签 = 换 `SwingPanel` 里的组件，不重建浏览器。

## `browser_use` 动作映射

| 动作 | 实现 |
|---|---|
| `navigate` / `back` / `forward` / `reload` | `CefBrowser` 原生方法 |
| `screenshot` | OSR 像素缓冲区 → PNG（可见标签则截 AWT 组件） |
| `click` | 优先 `executeJavaScript` 命中元素 `click()`；坐标点击走 `Input.dispatchMouseEvent`（CDP） |
| `type` | CDP `Input.insertText`，或对聚焦元素设置 `value` 并派发 `input` 事件 |
| `scroll` | `window.scrollBy` + 需要时等待 `requestAnimationFrame` |
| `get_text` | `document.body.innerText` |
| `get_readable` | 注入 Readability（随包内置脚本）→ 正文 JSON |
| `get_backbone` | 注入 DOM 骨架脚本 → 简化树 |
| `get_page_info` | `title` / `location.href` / `documentElement.scrollHeight` |
| `execute_js` | `executeJavaScript`（JSON 序列化返回值，带超时） |
| `find_elements` | 注入脚本：按选择器/文本返回 `{tag, text, role, rect, selector}` |
| `fetch` | 页面上下文 `fetch()` → base64（沿用会话 cookie） |
| `cookies` | `CefCookieManager` 读写 |
| `new_tab` / `close_tab` / `list_tabs` | 标签池 |

所有注入脚本放在 `src/desktop/src/main/resources/webview/*.js`，用一个 `JsBridge` 统一注入与结果解析。

## `minis://` 与本地文件

注册 `CefSchemeHandlerFactory`：`minis://workspace/…`、`attachments/`、`shared/`、`offloads/`、`browser/`
映射到 `%LOCALAPPDATA%\Minis\<dir>`。这样 markdown 里的图片、预览页、下载的附件在浏览器里都能打开，
和移动端行为一致。

## KaTeX

上游用一个 WebView 渲染公式并量高度。桌面端改为**共享离屏渲染服务**：
一个常驻 OSR 浏览器加载本地 KaTeX 页，`render(tex, displayMode)` → 返回高度与 PNG；
按公式哈希缓存，避免流式输出时反复渲染。Compose 侧显示为图片 + 正确高度，视觉与 KaTeX 一致。

## 下载 / 历史 / 设置

`CefDownloadHandler` → 存 `%LOCALAPPDATA%\Minis\downloads`，进度进 `BrowserTabPool.downloads`；
历史写入 `BrowserHistoryStore`（对齐上游 `BrowserHistorySheet`）；设置页复用上游的 `BrowserSettingsSheet`。

## 失败兜底

JCEF 初始化失败（缺 VC++ 运行库、被杀软拦截）时，退回当前行为：明确提示 + 用系统浏览器打开，
绝不让应用起不来。

## 里程碑

1. **M1（已完成，v0.3.0）**：JCEF 依赖 + 打包 native + 一个能加载 URL 的 `SwingPanel` 组件（替换 `BrowserWebView` 占位）
2. **M2**：标签池接 `CefBrowser`；`navigate/back/forward/reload/screenshot` 真跑通
3. **M3**：DOM 类动作（`get_text`/`execute_js`/`find_elements`/`click`/`type`/`scroll`）
4. **M4**：`minis://` scheme + 下载 + cookie + 历史
5. **M5**：KaTeX 渲染服务 + 网页预览切到真浏览器

## M1 实现说明（v0.3.0）

- 依赖：`me.friwi:jcefmaven:152.0.6`（jcef-api 的 `release_tag` 是
  `jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83`；原生包 `me.friwi:jcef-natives-windows-amd64`
  就发布在这个 tag 下，不是 152.0.6）。
- 打包：`fetchJcefNatives`（下载 ~170 MB jar）→ `unpackJcefNatives`（取出其中的 `.tar.gz`）→
  `unpackJcefBundle`（解包到 `build/jcef`，补 `install.lock`）→ `prepareJcefAppResources`
  （摆成 `build/jcef-app-resources/windows/jcef`，即 jpackage 的 `appResourcesRootDir`）。
  安装后落在 `$APPDIR/jcef`，`CefRuntime` 用 `compose.application.resources.dir` 找到它，
  并 `setSkipInstallation(true)`，运行期**不检查、不下载、不删目录**。
- 运行期：`com.openminis.desktop.web.CefRuntime`（单例、后台线程初始化、失败只记录原因）+
  `CefBrowserSurface`（`SwingPanel` + `DisposableEffect`，AWT 线程上创建/关闭）。
- 兜底：起不来就退回占位视图（URL + 系统浏览器），应用照常启动。
- M2 待办：`BrowserTabPool` 为每个标签持有 `CefBrowser`（切换只换组件、不重建），
  agent 标签走 OSR（`CefRenderHandler` → 像素 → `createScreenshot` 也可用于可见标签），
  `BrowserUseManager.engine` 接到真实浏览器上。
