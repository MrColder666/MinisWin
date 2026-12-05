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

## M2 实现说明（v0.4.0）

`BrowserUseManager.engine` 不再是 null：`CefBrowserEngine.install()` 在 `main()` 里装好，每个动作都落到
标签自己的 `CefBrowser` 上（`CefTabSession`，由 `CefTabs` 按 `BrowserUseManager` 索引）。

| 动作 | 机制 | 说明 |
|---|---|---|
| `navigate` | 原生 + CDP 等待 | `CefBrowser.loadURL` → 等 `onLoadEnd`/`onLoadError`（超时 30 s，可用 `timeout` 覆盖） |
| 后退 / 前进 / 刷新 / 停止 | 原生 | 由 `TabRenderer` 驱动（工具栏与 `BrowserUseManager` 共用）；动作枚举里没有对应项 |
| `screenshot` | CDP `Page.captureScreenshot` | 先试原生截图（窗口化浏览器会抛 `UnsupportedOperationException`），再试组件重绘；`full_page` 用 `clip` + `captureBeyondViewport` |
| `get_text` | `Runtime.evaluate` | `document.body.innerText`，10 万字符上限 |
| `get_readable` | 注入 `readability.js` | 启发式正文抽取（标题/作者/站点/正文），不是 vendored Readability |
| `get_backbone` | 注入 `backbone.js` | 简化 DOM 树，`max_depth` 可控 |
| `get_page_info` | 注入脚本 | title / url / readyState / 视口 / 文档尺寸 / 滚动位置 / 表单链接图片计数 |
| `execute_js` | `Runtime.evaluate` | 先按表达式求值，失败再按语句块求值，结果 JSON 序列化；`awaitPromise` |
| `find_elements` | 注入 `find_elements.js` | `{tag,text,role,rect,selector}`，CSS 选择器或文本匹配 |
| `click` | JS `el.click()` → CDP `Input.dispatchMouseEvent` | 先 `find_elements` 解析目标，取元素中心做鼠标回退 |
| `type` | JS 设值 + `input`/`change` → CDP `Input.insertText` | 有选择器走前者，无选择器打到聚焦元素 |
| `hover` | JS 事件 + CDP `mouseMoved` | 让 CSS `:hover` 真正生效 |
| `scroll` | `window.scrollBy` + 帧等待 | 返回 scrollY / scrollHeight / 视口高 |
| `fetch` | 页面上下文 `fetch()` | 沿用页面 cookie，base64 回传，10 MB 上限 |
| `cookies` | `CefCookieManager` | 读写浏览器真实 cookie 库 |
| `set_user_agent` | `CefRuntime.setUserAgent` | 覆盖 `general.useragent.override` 并重载 |
| `set_viewport` | CDP `Emulation.setDeviceMetricsOverride` | `reset=true` 清除 |
| `scroll_and_collect` | 注入 `scroll_and_collect.js` | 逐步滚动 + 去重收集 |
| `wait_for_dom_stable` | 注入 `wait_dom_stable.js` | MutationObserver 静默窗口 |
| `new_tab`/`close_tab`/`list_tabs` | `BrowserTabPool` | 池先拦截；引擎自身也有一份可直接用的实现 |

**OSR 的结论（与上文 M2 计划不同）**：JCEF 152 的离屏渲染是 GL 实现 —— `CefBrowserOsr` 的构造函数就
`createGLCanvas()`，`onPaint` 在 `GLCanvas` 没有 `GLContext` 时**直接返回**，`CefRenderer` 也要 `GL2`；
jcefmaven 152.0.6 只带 `jcef-api` + 原生包，没有 JOGL。没有 GL 就永远收不到 `onPaint` 那一帧，所以 OSR
在这套依赖下不可能工作（补 JOGL 又会把 agent 标签绑死在有显卡驱动的机器上）。M2 因此统一用窗口化
`CefBrowserWr`：agent 标签只是不挂进 `SwingPanel` 的标签，像素由 CDP 从渲染器合成器取，验证在 RDP /
无显卡机器上同样有效。
