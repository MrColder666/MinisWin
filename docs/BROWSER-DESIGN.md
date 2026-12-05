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

| 里程碑 | 内容 | 状态 |
|---|---|---|
| M1 | JCEF 依赖 + 打包 native + 能加载 URL 的 `SwingPanel` 组件（替换 `BrowserWebView` 占位） | ✅ v0.3.0 |
| M2 | 标签池接 `CefBrowser`；`navigate/back/forward/reload/screenshot` 真跑通 | ✅ v0.4.0 |
| M3 | DOM 类动作（`get_text`/`execute_js`/`find_elements`/`click`/`type`/`scroll`） | ✅ v0.4.0 |
| M4 | `minis://` scheme + 下载 + cookie + 历史 | ✅ v0.6.0（下载/cookie 在 v0.4.0 已完成） |
| M5 | KaTeX 渲染服务 + 网页预览切到真浏览器 | ✅ v0.6.0 |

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

## M4 实现说明（v0.6.0）

### `minis://`（`com.openminis.desktop.web.MinisScheme`）

CEF 不会路由一个没声明过的 scheme，声明只发生在 `CefAppHandler.onRegisterCustomSchemes`（context 创建之前）。
所以分两步：

1. `CefRuntime` 的 app handler 里 `MinisScheme.registerCustomScheme(registrar)`：
   `addCustomScheme("minis", standard=true, local=false, displayIsolated=false, secure=true,
   corsEnabled=true, cspBypassing=false, fetchEnabled=true)`。
   `standard` 才能解析出 host 并让相对 URL 生效；`secure` 让页面是可信源（`crypto.subtle`/`localStorage` 可用）；
   `corsEnabled` + 响应头 `Access-Control-Allow-Origin: *` 才能让 https 页面里的 `minis://` 图片不被挡。
2. `builder.build()` 之后 `MinisScheme.install(app)` → `registerSchemeHandlerFactory("minis", "", factory)`。
   JCEF 侧不需要额外的 `CefSettings` 字段，scheme 的全部语义都在上面的 registrar 参数里。

映射（根来自 `AppPaths`，不是硬编码路径）：

| URL | 目录 |
|---|---|
| `minis://workspace/…` | `%LOCALAPPDATA%\Minis\workspace` |
| `minis://attachments/…` | `%LOCALAPPDATA%\Minis\attachments` |
| `minis://shared/…` | `%LOCALAPPDATA%\Minis\shared` |
| `minis://offloads/…` | `%LOCALAPPDATA%\Minis\offloads` |
| `minis://browser/…` | `%LOCALAPPDATA%\Minis\browser` |
| `minis://skills/…` | `%LOCALAPPDATA%\Minis\skills` |
| `minis://memory/…` | `%LOCALAPPDATA%\Minis\memory` |
| `minis://docs|downloads|config|logs/…` | 同名目录 |
| `minis://app/…` | classpath 资源（`/katex/*`，KaTeX 页与脚本） |

响应：真字节 + 真 `Content-Type`（html/css/js/png/jpg/svg/json/md/pdf/mp4/mp3/woff2/… 共 30 余种），
目录 URL 有 `index.html` 就返回它，否则返回一个可点的目录列表。
越权防护在解码之后做：`..`、解码后仍是绝对路径、带盘符（`C:\…`）、UNC（`\\server\…`）、
以及 normalize 之后跑出根目录的路径一律 403；不存在的路径 404 并给一张说明页。
`CefResourceHandler` 的**新旧两套接口都实现**（`processRequest`/`readResponse` 与 `open`/`read`/`skip`）：
JCEF 的原生层只会调其中一套，缺了另一半会静默返回空 body。

### 历史（`BrowserHistoryStore`）

- `CefRuntime.wireEvents` 的 `onLoadEnd`（main frame）→ 只对 `http://` / `https://` 记录，
  `minis://` 文件视图和 `about:blank` 不算访问。
- `onTitleChange` 来得比 `onLoadEnd` 晚，所以先用 URL 建条目，标题到了再 `recordTitle()` 原地回填，
  不打乱访问顺序。
- 存储：进程内单例（`BrowserHistoryStore.shared()`，因此没有 `Context` 的加载器也能写），
  落盘 `%LOCALAPPDATA%\Minis\browser\history.json`，上限 500 条；
  `BrowserHistorySheet` 的 `search` / `clear` 直接读它。

## M5 实现说明（v0.6.0）

### KaTeX（`com.openminis.desktop.web.KatexRenderService`）

- **一个共享隐藏浏览器**：`CefDetachedBrowser`（不属于任何标签的 `CefBrowser`，窗口化 —— OSR 在 JCEF 152 上需要 GL，
  见 M2 结论）载入 `minis://app/katex/minis-katex.html`。这个页面加载的就是 Android 那套本地 KaTeX 包：
  构建期 `copyKatexAssets` 把 `src/android/app/src/main/assets/katex` 复制进 `resources/katex`，
  再由 `MinisScheme` 以 `minis://app/katex/…` 吐给浏览器（不重复 vendor，也不用 `file://`）。
- **尺寸从哪来**：`Runtime.evaluate("window.minisKatex.render(tex, display, fontPx, dark)")`，
  页面里 `katex.render` 之后等 `document.fonts.ready` + 两个 `requestAnimationFrame`，再
  `#math.getBoundingClientRect()` 回报 CSS 盒（和 Android 版同样的 rAF 修法，避免截到上一帧）；
  `awaitPromise: true` + `returnByValue` 拿回 `{"width":…,"height":…}`（或 `{"error":…}`）。
  `	ag` 的公式会加 `.has-tag`，先改宽度再量，否则编号会被裁掉。
- **截图**：`Page.captureScreenshot`，`clip = {0,0,measuredW,measuredH}`、`scale = 2`、
  `captureBeyondViewport: true`、`fromSurface: true`。页面 viewport 由
  `Emulation.setDeviceMetricsOverride`（2048×512）固定，太宽的公式会放宽到 4000 再量一次。
- **透明底**：页面是不透明底 + 单色墨，PNG 直接贴到聊天气泡上会出现白框。解码后按「离底色的距离」算 alpha
  （浅色主题 `alpha = 255 - min(r,g,b)`，深色主题 `alpha = max(r,g,b)`），
  既能去掉底色又不破坏抗锯齿和 `\color{…}`。
- **缓存**：键 = `(displayMode, isDark, fontSize, tex)`，LRU（400 条 / 24 MB PNG 字节）。
  流式输出会反复请求同一条公式，命中即零成本；`isDark` 在键里是因为墨色烤进了位图。
- **展示**：`KaTeXRenderView` 用 `Image` 按 KaTeX 量出的 CSS 尺寸（`.dp`）显示，高度与上游一致；
  `MathBlockView` 仍是整行居中。渲染中/失败/无 Chromium → 回到等宽 LaTeX（v0.5.0 的行为）。

### 网页预览（`com.openminis.app.ui.preview`）

- `WebViewHolder` 持有一个 `CefDetachedBrowser`（预览专用，不进 `BrowserTabPool`，不参与 `list_tabs`），
  `currentUrl` / `pageTitle` / `isLoading` 是 Compose 状态，由浏览器 handler 推送；
  `detach()` 只把 AWT 组件从容器上摘下来，浏览器和页面都活着 —— sheet ↔ 全屏因此不会重载。
- `WebPreviewBottomSheet` / `WebPreviewFullscreenScreen` 保持上游签名（`ChatScreen` 是按原样编译的），
  内部都走 `PreviewScaffold`：工具栏（标题 / URL / 加载指示 / **Open in browser** 次要按钮 / 全屏·收起 / 刷新 / 关闭）
  + 正文；正文在有浏览器时是 `CefSwingHost`（`SwingPanel` 挂 AWT 组件，与标签页共用的那个组件桥），
  没有浏览器时是 v0.5.0 的「URL + 打开方式」页，并说明原因。
- 预览浏览器与标签页共用同一个 CEF profile（cookie / localStorage 一致）。
  为了让沙箱产物（`file://…/index.html` + 同目录 `app.js`）能跑起来，启动参数加了
  `--allow-file-access-from-files`。
