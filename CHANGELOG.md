# Changelog

## [v0.9.2] — 2026-12-06

### 修复（真机验证发现）
- **启动即卡死（无窗口、无日志）**：`AppLogger.startCapture()` → `LogcatTailer.start()` 在 Windows 上 spawn 一个不存在的 `logcat`，失败后调用 `Log.w`，而 `Log` 走的是被 AppLogger 替换过的 `System.out`，又回到正在持有锁的 `startCapture` → 永久死锁。`jcmd Thread.print` 定位在 `"main" waiting for monitor entry at LogcatTailer.start`。桌面端改为诚实的空实现。
- **`MatrixCursor` 构造即 NPE**：`AbstractCursor.columnCount` 用 `= columnNames.size` 提前求值，而子类字段还没初始化 → 第一次查询（技能加载）就抛 `NullPointerException`，技能列表永远为空。改为按需 getter。
- **窗口整体左移被裁切**：重绘用的 1px `setSize` 抖动在"最大化状态由 Compose 保存"时会让 AWT 取消最大化并落回浮动矩形（该矩形可能在屏幕外）。改为几何无关的重绘（invalidate/validate/repaint + Compose 重绘令牌），并新增启动/重现时把窗口矩形夹回工作区。
- **日志文件中文乱码**：`PrintWriter(FileWriter(...))` 用平台默认编码（中文 Windows 是 GBK）。改为显式 UTF-8。

### 变更
- 新增桌面深色主题层（`desktop/ui/DesktopTheme.kt`）：窗口/侧栏/面板/卡片/终端分层有色阶，1dp 细描边，交互色沿用 Minis 蓝；不修改上游明亮主题。

## [v0.9.1] — 2026-12-06

### 修复
- **「Restore from backup」仍然崩溃**（`Factory.create(String, CreationExtras) is not implemented`）：0.9.0 的自动改写只匹配了简写 `= viewModel()`，漏掉了三个全限定名 `androidx.lifecycle.viewmodel.compose.viewModel()` 调用和一个位置传参 `viewModel(parent)` 的调用（都在 `AppNavigation.kt`）。改写改为**按调用形态扫描全部 `viewModel(…)`**，不再依赖字面量。

### 防回归
- 构建期硬门禁：复制过来的上游文件里若还有任何不带 factory 的 `viewModel(…)` 调用，**Gradle 直接构建失败**并列出文件与行号。这类问题以后由 CI 拦下，不再需要人工发现。

## [v0.9.0] — 2026-12-11

**收口版本**：把 0.8.0 以来整个桌面端批次的成果汇总成一条线，并修掉最后一批批次自己带进来的
回归（崩溃路径把进程挂死、UI 线程异常直接杀会话、降级实例抢端口、每次启动全量拷库、终端
停/启撒谎、退出时冻窗口）。下面按主题列一遍**这一整轮扫描**做了什么，再列本批次的回归修复。

### 崩溃与日志地基（0.8.1 起）
- `CrashHandler` 在 `main()` 第一件事安装：`Thread.setDefaultUncaughtExceptionHandler`、
  协程 `CoroutineExceptionHandler`、`fatalStartup` 三条写手，全部落到
  `%LOCALAPPDATA%\Minis\logs\crash-<yyyyMMdd>.log`；`AppLogger` 文件日志**默认开启**
  （打不开设置的人正是需要日志的人）。
- 致命失败用**纯 Swing** 的对话框（不依赖可能已经死掉的 Compose）告诉用户文件在哪，并且
  会自动走 `%TEMP%\Minis` 的备份根目录提示。

### 单实例与退出（0.8.0 / 0.8.3）
- `SingleInstance`：`instance.lock` 独占锁 + 环回端口握手（`MINIS/1` / `MINIS/1-OK`），
  三态 `ACQUIRED/HELD/BROKEN`——异常**不再**被当成「我是主实例」；`instance.port` 记录
  PID，用 `ProcessHandle` 判活，死 PID 的僵尸锁会被抢回。toast 点击（Windows 会起第二个
  进程）因此能落到正在运行的窗口里，而不是开第二个 Minis。
- `Shutdown`：托盘图标 → dock 终端会话 → Chromium → 单实例文件 → 日志，每一步有超时上限；
  JVM 关停钩子是最后兜底，`ran` 保证幂等。

### SQLite 引擎（0.8.5）
- `android.database.sqlite` 原来是**不落盘**的假实现：换成真实 JDBC 引擎（建表、事务、
  `last_insert_rowid`、预编译语句、WAL），`beginTransaction/endTransaction` 真的成事务，
  备份导入失败会回滚。
- Room 两个库（`AppDatabase` 14 / `ProviderDatabase` 4）装了
  `fallbackToDestructiveMigration`，schema 变更不再让老用户直接打不开。

### 定时任务（0.8.5）
- `PendingIntent.send()` 的参数类型不再把所有类型丢进 `else`，`AlarmManager.set*` 真的登记；
  `MinisApp` 初始化时（离开主线程）重新登记一遍，桌面设置 → 诊断里能看到调度器与闹钟数量。

### 通知管道（0.8.2 / 0.8.7）
- WinRT toast → 托盘气泡 → 应用内横幅三级降级，每一级**说实话**（装不上就说装不上，
  而不是假装发过）；AUMID 快捷方式注册从投递线程移到后台启动时执行（不再让第一条 toast
  堵 25 秒把队列撑爆）；投递线程有界队列 + 计数丢弃；`toast.ps1` 解压结果进程内缓存。

### 语音与音频的诚实性（0.8.5）
- `TextToSpeech` 不再「初始化成功、`speak()` 返回 SUCCESS 但什么都不说」：真正接系统 TTS，
  失败就返回错误；`AudioRecord` 在桌面抛「不支持」，而不是返回静音的假数据。

### 偏好设置与凭据（0.8.5 / 0.8.6）
- `SharedPreferences` JSON 损坏不再被吞掉后覆盖写（读失败保留原文件并备份）；
  `OffloadPermissionManager` 等进程内易失状态落盘。
- `EncryptedSharedPreferences`：API Key / OAuth token 走 DPAPI 加密，老的明文条目一次性
  迁移；读得到就解密，读不到**绝不**降级成空串（空串会被当成「未配置」再被覆盖）。
- 非 ASCII 用户名（`C:\Users\张伟`）下的编码路径全链路统一 UTF-8：PowerShell 启动用
  `-EncodedCommand`、`[Console]::InputEncoding/OutputEncoding` 在 bootstrap 里先钉死、
  toast/AUMID/自启的 PowerShell 脚本以 UTF-8 带 BOM 落盘。

### 数据库备份与迁移（0.8.6 → v0.9.0 改写）
- 打开前把 `<db>`（含 `-wal`/`-shm`）备份成 `<db>.bak-<时间戳>`，只留最新两份；
  破坏性迁移发生时 WARNING 里写明备份路径，用户的数据可以被找回。

### Dock / 终端 / 浏览器（0.8.4 / 0.8.5 / 0.8.7）
- 终端：整份 transcript 不再交给一个 `Text`（`dir /s` 会冻窗口）→ 2 000 行环形缓冲 +
  `LazyColumn`；Ctrl+C 说明「管道没有 SIGINT」并重启 shell；「打开终端」不再漏
  PowerShell 进程；每行终端会话一个 `TerminalSession`。
- 文件标签：列目录离开合成线程；加载/空/不存在/读失败四种状态分开说；预览 holder 由
  `FilesPreviewHolders` 持有，切标签不重建 Chromium；「浏览本会话文件」真的按会话根目录。
- 浏览器：CEF 未就绪时 `component()` 不再永久返回 null；标签池按会话复用；`+` 真的新开
  标签；关闭预览不会占住浏览器标签；标签标题在页面改名后跟着变；分隔条拖拽在窗口尺寸
  变化后不再跳。

### 外观 / 语言 / 窗口几何（0.8.7）
- 主题（浅/深/跟随系统）、字号、语言三件套即时生效；切语言**不再** remount `NavHost`
  （以前会把正在流式写入的回复掐断）。
- 主窗口与桌面设置窗口的尺寸/位置按 `getMaximumWindowBounds()` 裁剪并持久化到
  `config\desktop.json`；保存的坐标已不在任何显示器上时只用尺寸，位置交给系统。
- 从托盘恢复后强制重绘（不再是一片灰白，要拖一下才画出来）。

### 资源值与权限探测（0.8.7）
- 补齐/修正 `R` 里的字符串与复数资源、KaTeX 资源加载重试、占位色回退，让「文案缺失」
  不再表现为空白或 `%1$s`。
- 权限探测（通知/麦克风/相机/文件）在桌面按真实能力回答，不再一律「已授予」。

### 本批次：v0.8.7 引入的回归（全部为「上一批的修法带来的新问题」）
- **P0-1 崩溃对话框把 EDT 锁死**：`showFatalDialog` 在 EDT 上直接 `show.run()`，模态框
  进入次级事件循环 → 进程永不退出、且常常没有窗口。现在绝不阻塞崩溃线程：先武装
  **180 秒守护线程**（到点 `System.exit(1)`），EDT 上 `invokeLater` 后立即返回，其它线程
  在辅助线程上显示并有界等待；`exitAfterFatal` 幂等且在自己的线程上跑 `Shutdown`。
  任何致命路径 180 秒内必定退出。
- **P0-2 UI 线程异常直接杀会话**：`AWT-EventQueue` / `SwingWorker` 上的任何异常都被当成
  致命 → `Shutdown` + `exit(1)`，一个坏监听器就能在回答写到一半时杀掉进程。现在**只有**
  `main`、以及**首帧之前**的 UI 线程算致命；应用已经起来之后，UI 线程异常记录 + 写崩溃
  日志 + 应用内横幅提示并继续运行，**60 秒内连续 3 次**才升级为致命。`markLive()` 在窗口
  挂载时调用。每种情况都留崩溃记录。
- **P0-3 降级实例抢走 `instance.port`**：`startListener` 无条件写端口文件、`release` 无条件
  删——降级启动会覆盖主实例的记录，它退出时又删掉文件，之后的启动「转发到虚空」并多开窗口。
  现在只有**真正持有文件锁**的进程才写 `instance.port`（降级实例在日志里明确说「不写」），
  `release()` 只在文件里记录的 PID 是自己时才删除。
- **P1-1 每次启动全量拷库**：只要文件存在就整库（+wal/shm）复制，100 MB 起步，而且在第一个
  碰仓库的线程上（冷启动就是 EDT）。现在先读文件头里的 `user_version`（100 字节、无需连接、
  只读），**只有**与本次要打开的版本不同（或迁移前 force）才备份，复制本身在 IO 线程上做。
- **P1-2 截断的备份被当成最新好备份**：直接写最终 `.bak-…` 名字，失败留下半个文件，prune 又
  把它当成最新而删掉完好的一份。现在写 `<name>.part` → `force(true)` → `ATOMIC_MOVE`，
  失败删掉 part；prune 永远不会把 `.part` 当备份。
- **P1-3 Ctrl+C / 新会话后终端状态撒谎**：读者协程停在不可取消的 `read()` 里，kill 落地时
  它把状态写成 `STOPPED` —— 而 `restart()` 已经把新 shell 置成 `RUNNING`，于是标签页以为
  没在跑、又起一个 shell，旧的变孤儿。现在 `start()` 领一个**代数**，读者只有在
  `generation == myGeneration` 时才碰 `_state`；`read()` 返回后检查 `isActive`；`stop()`
  **先杀进程再 cancel**。
- **P1-4 退出时在 EDT 上销毁 Chromium**：`exit()` 同步跑 `Shutdown`（1.5–10 秒冻结窗口，
  托盘图标已经没了），并在 `CefBrowserSurface` 还在合成时就 dispose CEF —— 可能抛在 EDT 上，
  配合 P0-2 就变成「正常退出时弹『启动失败』」。现在先隐藏窗口，`Shutdown` 在后台线程跑，
  完成后才在 EDT 上 `exitApplication()`；`Shutdown` 里新增「先摘窗口再 dispose CEF」的步骤
  （覆盖 JVM 钩子等直接进 `Shutdown` 的路径）。
- **P1-5 数据目录启动中止没有任何日志**：弹不出对话框时 `askChoice` 返回最后一个选项（退出），
  `main` 在 `startLogging()` 之前就 return，也没崩溃记录。现在每个 `return false` 之前都写
  `startup[dataDir]` 记录（`fatal = false`），且**没有可交互桌面**（headless / RDP 断开 /
  服务启动）时默认改用 `%TEMP%\Minis` 并继续启动。
- **P1-6 DPAPI 的 StringSet 静默丢成员**：解不开的元素被 `mapNotNull` 丢掉，下一次写入就把
  缩短后的集合持久化（环境变量集合、OAuth scope 永久消失）。现在解不开的成员**原样留在**
  store 里（记在 `undecryptable[key]`），同一 key 的每次写入都会合并回去，调用方只看到能用的
  成员，并有一行日志点名是哪个 key。
- **P2-1 单实例启动轮询**：等 `instance.port` 的 3 秒在主线程上（首帧之前）→ 收到 1.2 秒、
  轮询 40 ms（主实例几十毫秒内就会写文件，超时只会发生在僵尸/卡死进程上）。
- **P2-2 崩溃日志「忙」时静默丢弃**：CAS 失败时直接把记录丢了 → 现在把首行与栈头镜像到
  stderr（启动器就落在同一目录）。
- **P2-3 仍被缓存成 `val` 的路径**：`Context.noBackupFilesDir` / `externalCacheDir`、
  `ComputerUse.binDir/skillDir`、`BrowserHistoryStore.file` 都改成 `get()`，数据根目录切到
  `%TEMP%` 之后不会再指向不可写的那份。
- **P2-4 dock 宽度泄漏到桌面设置窗口**：`Adaptive.kt` 读的是进程级
  `DockController.occupiedWidthDp`，于是 580 dp 的设置窗口也减掉 420 dp → 判成 compact。
  现在由 `DesktopShell` 通过 `LocalDockOccupiedWidthDp` 提供，其它窗口默认 0。
- **P2-5 终端自动滚动在 2000 行后失效**：`LaunchedEffect` key 在 `lines.size` 上，环形缓冲满了
  就不再变。现在 key 在单调的 `revision` 上，并且**只在用户已经贴底时**才跟随（往上翻不再
  被下一次输出拽回底部）。
- **P2-6 文件列表先截断再排序**：`.take(2000)` 在 `sortedWith` 之前 → 大文件夹看到的是任意
  子集。现在先排序再取前 2000，并在列表顶部提示「只显示前 2000 项（共 N 项）」。
- **P2-7 SQLite 替身的三个问题**：`openWritableDatabase` 加 `@Synchronized`（两个线程会开出
  两条连接、`onCreate` 跑两次）；结果集物化上限 50 000 行（以前无上限，一次误写 `SELECT *`
  就是 OOM）；`last_insert_rowid` 拿不到时返回 **-1** 而不是自造一个不存在的行号。
- **P2-8 `ToastHelper.dropped` 永远是 0**：`DiscardPolicy()` 静默丢弃 → 现在用自定义拒绝
  处理器计数并写日志（第一次 + 每 20 次），桌面设置的诊断数字是真的。
- **P2-9 崩溃对话框文案**：会话中途崩溃不再说「Minis 启动失败」，按 phase 取标题
  （启动失败 / 遇到问题已退出）。

### 版本
- 0.8.7 → **0.9.0**（`build.gradle.kts` 的 `version` / `packageVersion`、
  `BuildConfig.VERSION_NAME = "0.9.0"`、`BuildConfig.VERSION_CODE = 900`）。未打 tag：
  发布流程单独走。

## [v0.8.7] — 2026-12-10

P2 收尾批次：修完审计 A 的窗口/通知项、审计 B 的 dock 项、审计 C 的 shim 项。全部是
「能看见但不致命」的缺陷 —— 每条都写清楚以前会怎样、现在会怎样。

### 桌面窗口
- **1366×768 @150% 的笔记本上设置窗口的按钮跑出屏幕（A P2-12）**：主窗口 1180×820 dp、
  桌面设置 580×780 dp 都是**写死的常量**，而 150% 缩放下可用桌面只有 910×512 dp —— 设置
  窗口底部那一排按钮（确定 / 测试通知）根本点不到。现在两个窗口都用
  `GraphicsEnvironment.getMaximumWindowBounds()`（已经是「逻辑像素」，和 dp 同一坐标系）
  换算出的屏幕尺寸裁剪，最小 720×480 dp，屏幕更小则以屏幕为准。主窗口的尺寸/位置/最大化
  状态写进 `%LOCALAPPDATA%\Minis\config\desktop.json`（`{"window":{x,y,w,h,maximized}}`），
  启动时恢复；**保存的坐标如果已经不在任何显示器上（拔掉第二块屏、改了分辨率）就当没有**，
  只用尺寸，位置交给系统，不会把窗口开到看不见的地方。
  **怎么看出来**：150% 缩放下打开「桌面设置」，底部的按钮都在屏幕内；拖动/最大化/还原后
  重启，窗口回到原处。
- **从托盘恢复后是一片灰白，要拖一下窗口才画出内容（A P2-13）**：`isVisible = true` 只是让
  窗口管理器把**上一次的表面**显示出来，下面的 Compose 场景没有重新栅格化。现在显示之后
  强制重绘：1 px 尺寸抖动（最大化时只做 invalidate，避免被还原）+ 递归 repaint 子组件。
  DPI 变化（窗口跨到另一块缩放不同的屏）同样会留下旧像素，所以给 frame 装了
  去抖 250 ms 的 resize 监听，稳定后重绘一次。
  **怎么看出来**：点 ✕ 收进托盘再从托盘图标唤回，窗口内容立刻可见。
- **切换语言会把正在生成的回复掐断（A P2-20）**：`Main.kt` 用
  `key(languageTag, languageRevision)` 包住整个 `DesktopShell`，语言一变就**销毁 NavHost**，
  连同 `viewModelScope` 里正在流式写入的协程 —— 回复半句截断、已生成的部分丢失。现在不再
  remount：`stringResource` 自己订阅 `Strings.revision`，画面里的标签照常切换，导航图和
  ViewModel（以及它正在写的回答）都留着。
  **怎么看出来**：回答生成到一半时去设置里换语言，回答继续写完。

### 通知
- **启动瞬间的 toast 点击可能被丢掉（A P2-14）**：`SystemIntegration` 先读 `windowReady`、
  再入队，两步之间窗格可能刚好就绪，于是 token 落在已经被清空的队列里 —— 点击丢了，应用停在
  首页。现在「判断 + 入队」在同一把锁里完成，flush 循环到队列为空为止。
- **通知源装一半就永远装不上（A P2-15）**：`Notifier.install()` 先置 `installed = true`
  再订阅，中途失败就再也进不去（下次调用直接 return），缺的那几个源整个进程都缺。现在全部
  订阅成功才置位，失败会记日志 + 进崩溃日志，并**自动重试一次**（已订阅的源不会重复订阅）。
- **第一条 toast 把唯一的投递线程堵 25 秒（A P2-16）**：AUMID 快捷方式注册要跑一次
  PowerShell（最长 25 s），而它发生在投递线程里 —— 队列只有 8 格，于是第一条之后的全部被
  丢掉。现在注册在**启动时后台线程**跑（失联的临时失败会再试两次），投递路径只负责 post；
  注册还没完成时通知走托盘气泡，不会假装发过。设置里的「测试通知」会最多等 3 秒让注册落地。
- **每发一条通知都重新解压一次 `toast.ps1`（A P2-17）**：`isAvailable()` 每次投递都调
  `toastScript()`，于是每条通知都要读资源、读磁盘、逐字节比较（开着杀毒软件就是每条一次扫描，
  而且在投递线程上）。现在解压结果进程内缓存，只 stat 一下文件是否还在。

### Dock / 界面
- **页面改名后标签页标题不变（B）**：标签条里读的是 `pageTitle.value` —— 在 composition 里
  读 StateFlow 的 `.value` **不会订阅**，所以页面加载完再改标题（SPA 路由、PDF、视频、跳转）
  标签一直是旧标题。现在每个标签一个 composable，`collectAsState()` 订阅。
- **改完窗口大小再拖分隔条会跳（B）**：`pointerInput(Unit)` 把第一次的窗口宽度和 density
  冻在拖拽闭包里。现在按 `containerWidth, density` 重新 key。
- **切一次标签就重建一次 HTML 预览（B）**：文件标签的 preview holder 建在 `remember` 里，
  `onDispose` 调 `destroy()` —— 去看一眼终端再回来，Chromium 浏览器被销毁又重建、页面重新
  加载。现在 holder 由 `FilesPreviewHolders` 这个 owner 持有，卸载只 `detach()`（组件摘下、
  页面留着），换文件或点关闭才 `destroy()`。反过来，聊天里的 holder 以前**永远不销毁**
  （`DisposableEffect` 是空的），每个预览过的文件都留一个浏览器进程；现在离开会话就释放。
- **「浏览本会话文件」打开的是全局目录（B）**：`FilesTarget.sessionId` 被带着走却没人用。
  现在有 session id 时根目录变成 `files/minis-sessions/<id>/{workspace,attachments,offloads,browser}`
  （和上游 `SessionStorage` 的布局一致），再加一个 app 级的 `shared`；路径行标出「本会话」。
- **折叠后的图标条 46 dp 装不下 48 dp 的按钮（B）**：图标被两边切掉、没地方放文字说明。
  现在 56 dp、`clipToBounds`、每个按钮都有 tooltip（含「有新的请求」提示）。
- **任何预览/浏览器请求都会把你从正在用的标签上拽走（B）**：现在只有 dock 关闭、折叠、或
  请求的目标就是当前标签时才切换；否则在图标条上打一个红点徽标，当前标签不动。
- **Chromium 起来之后公式不会重试（B）**：`KaTeXRenderView` 的渲染 effect 只按
  (latex, displayMode, isDark) 触发，启动那几秒写下的公式会一直停留在等宽 LaTeX 片段。
  现在把 `CefRuntime.phase` 也作为 key，引擎就绪后自动重渲染一次（仍是就绪前可读的 LaTeX，
  不是空框）。
- **用完内嵌页面后输入框要再点一次才有焦点（B）**：JCEF 是真正的 AWT 组件，焦点留在它身上；
  关掉 dock、或从浏览器标签切走时组件被移除，焦点却挂在空容器上。现在这两处都会把焦点交回
  Compose 根（`WindowController.returnFocusToCompose`）。另外预览表面以前有**两条**释放路径
  （`DisposableEffect` + `CefSwingHost(onRelease)`），一次卸载 detach 两次、第二次传的是 null；
  现在只留 `onRelease` 一条。
- **文件标签分不清「空 / 不存在 / 读不出」（B P2-20）**：现在四种状态分开显示 —— 加载中、
  空文件夹、**文件夹已不存在**（带「重新加载 / 回到根目录」）、读取失败（系统原话 + 重试）。
  预览一个已被删除的文件会说「文件已不存在」并给「重新加载 / 关闭」，而不是抛异常或显示
  CEF 错误页。

### Shim 诚实度（审计 C）
- **`NotificationManagerCompat` 说「通知已启用」却只写日志（C P2-17）**：`notify()` 现在真的
  转发给 `DesktopNotificationCenter.post(...)`（`Notifier` 订阅它，于是照常走 toast →
  托盘气泡 → 应用内横幅），`cancel()` 会把它撤掉，`areNotificationsEnabled()` 之所以是
  `true` 是因为**真的会投递**。
- **权限探测两个方向都在撒谎（C P2-18）**：`checkSelfPermission` 永远 GRANTED、
  `hasSystemFeature` 永远 false、`Settings.canScheduleExactAlarms` 永远 true。现在
  `PlatformCapabilities` 一张表说清楚：桌面**真的有**的能力（通知、真实文件系统）→ GRANTED；
  桌面**没有实现**的（麦克风、相机、通讯录、日历、定位、媒体库、电话/短信/蓝牙/传感器）
  → DENIED 并**写明原因**，调用方走它自己的「本平台不支持/未授权」分支。因此麦克风按钮
  依旧是隐藏的 —— 但理由是「桌面版没有语音识别实现」，而不是「这台电脑没有麦克风」；未分类
  的权限按 GRANTED 处理并记一条日志。`canScheduleExactAlarms` 现在回答 `false`（关掉应用
  后无法按精确时间唤醒），调用方走「无精确闹钟」分支。运行时的权限申请遇到「整组权限在本平台
  都不存在」会**立刻**回答 DENIED 并记日志，而不是把后台工具调用挂 120 秒在没人能回答的
  对话框上。
  **怎么看出来**：日志里 `checkSelfPermission(android.permission.RECORD_AUDIO) -> DENIED:
  桌面版没有语音识别实现…`，设置里没有麦克风按钮但原因可查。
- **`Looper.isCurrentThread` 认错了 UI 线程，`post{}` 吞异常（C P2-19）**：主 looper 的线程
  是「第一个碰它的线程」—— 通常是后台的第一次工具调用，于是「我在 UI 线程吗」两个方向都答错。
  现在启动时在 AWT 事件分发线程上显式注册（未注册时回退到
  `SwingUtilities.isEventDispatchThread()`）。`post{}` / `handleMessage` / looper 队列里的异常
  不再被 `runCatching` 吞掉：记日志、写进崩溃日志（`logs\crash-*.log`）。
- **资源值全返回「没有」，图标和外观预览是空白（C P2-20）**：`getColor` 返回黑色、
  `getDimension` 返回 0、`getDrawable` 返回 null、`painterResource` 返回**透明**画刷。
  现在 `DesktopResourceValues` 把这份编译集合实际用到的 id（`R.drawable.*` 22 个、
  `R.mipmap.*` 3 个；集合里没有 `R.color.*` / `R.dimen.*`）映射成真实值：启动图 mipmap →
  包里的 `/icons/minis.png`，工具/通知 drawable → 对应的 Material 图标（和
  `ChatToolFormatting.toolIconFor` 同一套词汇），其余一律返回**看得见的灰色占位块**并记一条
  日志，而不是什么都不画。`Drawable.toBitmap` 也修好了 —— 它以前无论 drawable 里有什么都
  返回一张**空白**位图，这才是外观页三个图标格子空着的直接原因。
  **怎么看出来**：设置 → 外观 → 应用图标 三个格子显示图标，不再是空白方块。

## [v0.8.6] — 2026-12-09

剩余 P1 批次。五条缺陷，每条都能用一个**具体用户**说清楚「以前会怎样、现在会怎样」。

### 修复
- **非 ASCII 用户名下通知/开机自启/终端全部失效（P1-6 / P2-19）**：`ToastHelper` 把
  脚本路径、payload 路径、快捷方式路径、exe 路径都放在 `powershell.exe` 的
  **命令行参数**里。JDK 17 在 Windows 上给子进程的命令行是 ANSI 的，PowerShell 5.1 用
  ANSI 代码页解码，于是 `C:\Users\张伟\…` 变成 `C:\Users\???\…`：脚本「找不到」、
  快捷方式指向乱码路径、toast 永远不出现（而且没有任何报错）。`PowerShell.kt` 又把 5.1
  按 OEM 代码页写的输出按 UTF-8 解，诊断信息本身就是乱码。
  现在**命令行上一个非 ASCII 字符都没有**：所有参数走 `-EncodedCommand`（UTF-16LE 的
  base64，纯 ASCII），脚本侧按 UTF-8 读 JSON payload（写入时带 BOM，5.1 不会猜错编码），
  wscript 包装脚本只收一个 base64 参数（脚本名用相对名 + 宽字符工作目录）。
  终端同理：`powershell.exe -Command -` 换成一串 `-EncodedCommand` 引导脚本，先设
  `[Console]::InputEncoding`/`OutputEncoding` = UTF-8，再逐行读 stdin，所以
  `C:\Users\张伟` 下打中文命令、`ls 中文 目录` 都不再是乱码。
  **怎么看出来**：建一个名为 `张伟` 的 Windows 用户 → 通知能弹出、快捷方式指向正确路径、
  dock 终端里输入中文路径能执行。
- **关窗可能把应用藏进「无处可寻」（P1-9）**：托盘图标是异步装的，Explorer 重启后 AWT
  的通知区图标会消失，而 `trayIcon != null` 依然表示「已安装」—— 这时隐藏窗口，用户就再也
  找不回来。而且 0.8.5 用**应用内横幅**告诉用户「还在托盘里」，横幅画在刚刚被隐藏的窗口里，
  谁也看不到。现在隐藏前先用 `SystemTray.getTrayIcons()` 核实图标真的在；不在就重新添加；
  加不回来就**不隐藏**，改为正常最小化，并在日志和横幅里说明原因。提示改走系统通道
  （WinRT toast → 托盘气泡）。
  **怎么看出来**：任务管理器里重启 Explorer → 点 ✕ → 图标回到通知区，提示以系统通知出现。
- **数据库 schema 一改，老用户就打不开（P1-10）**：`AppDatabase`（14）和
  `ProviderDatabase`（4）有版本号但**没有 Migration、也没有 fallback**，任何一次 schema
  变更都会让已有用户在第一句查询就 `IllegalStateException: A migration from N to M was
  required but not found`（有崩溃处理器之后是弹窗，不是卡死，但一样不能用）。现在打开前
  先备份成 `<db>.bak-<时间戳>`（保留最近 2 份，含 `-wal`/`-shm`），两个 builder 都加了
  `fallbackToDestructiveMigration(dropAllTables = true)`，重建时打一条 WARNING 并写出备份
  的完整路径；能写真正 Migration 的地方优先写 Migration（本树内的版本变更），原因与边界
  写在文件头和 `DatabaseSafety` 里。
  **怎么看出来**：升级后 `%LOCALAPPDATA%\Minis\files\` 里出现 `minis.db.bak-…`，日志里有
  一行 WARNING 指向它，而不是弹「数据库打不开」。
- **API Key / OAuth token 明文躺在磁盘上（P1-4）**：`EncryptedSharedPreferences` 原来
  直接返回普通 `SharedPreferences`，所以 provider API key、OAuth refresh token、环境变量
  值都是 `%LOCALAPPDATA%\Minis\prefs\*.json` 里的明文。现在值用 **Windows DPAPI**
  （`CryptProtectData`，JNA + jna-platform 的 win32 绑定）加密，存成 `dpapi1:` + base64；
  只有当前 Windows 用户能解密，拷到别的机器/别的账户都读不出来。旧明文条目在**读取时**
  透明通过、并在 `create` 时一次性迁移成密文（不会丢 key）；文件 ACL 顺带收紧到当前用户。
  DPAPI 不可用时**明说**：日志一行「本平台不加密本地密钥」+ 桌面设置诊断行 + 保留 ACL，
  绝不假装已加密。
  **怎么看出来**：桌面设置 → 诊断 → 「本地密钥（prefs）」显示「已加密（Windows DPAPI，
  仅当前用户可解密）」，`prefs/*.json` 里看到的是 `dpapi1:…`。
- **带空格/中文的路径一分享就炸（P1-9）**：`FileProvider.getUriForFile` 拼的是
  `"file://" + authority + 路径`，既没转义又把 authority 粘在盘符前面
  （`file://com.openminis.app.fileproviderC:/Users/John Smith/中文 文件.png`）：
  `java.net.URI` 解析失败、`Uri.parse` 把盘符当成 `scheme=C`、
  `ContentResolver.openInputStream` 抛 `IllegalArgumentException`，而
  `DocumentsContract.getDocumentId` 返回 `""` 时 `File("")` 是**当前工作目录**——「删除」
  可能删到应用自己的目录里。现在 `getUriForFile` 用 `Uri.fromFile`，`Uri.parse` 认得
  `^[A-Za-z]:[\\/]` 并包成 `file:` URI，`ContentResolver` 只接受 `file:`/纯路径（其他
  scheme 抛 `FileNotFoundException("unsupported scheme: …")`），`getDocumentId` 映射不了
  就返回 null，`fileOf` 明确抛错而不是猜。
  **怎么看出来**：把一个 `C:\Users\John Smith\中文 文件.png` 分享/导出/备份，能打开而
  不是「分享失败」；删除不会动到别处。

### 版本
- 0.8.6（`BuildConfig.VERSION_CODE = 806`）。

## [v0.8.5] — 2026-12-08

UI 正确性批次（第 3a 批）。这一版只处理**界面**：看不见、点不动、卡住、显示错的，
每一条都能一句话说出「用户原来会看到什么」。

### 修复
- **终端把整个应用卡死（P0）**：控制台原来把整份 transcript（上限 20 万字符）交给
  一个 `Text` 放在 `verticalScroll` 里，shell 每写 8 KB 就要在 UI 线程上重新排版整个
  字符串 —— 一条 `dir /s`、`git log` 就能把窗口冻住到命令结束。现在 `TerminalSession`
  发布**有界行列表**（环形缓冲，最后 2 000 行），终端用 `LazyColumn` + `LazyListState`
  渲染、自动跟随尾部；单字符串形式只留给复制/导出。`clearVersion` 语义不变。
- **Ctrl+C 什么也不做（P1）**：按钮调的是 `sendInterrupt()`（往管道写一个 0x03，
  没有 VINTR 就没人理），现在调 `session.interrupt()`：说明「管道没有 SIGINT」并在
  终端里写明已终止当前进程、正在重启 shell，然后真的重启。
- **预览页把浏览器标签页永久占住（P1）**：`_preview` 一旦设置，关掉 dock、切到
  终端/文件再切回来都还在，holder 死了就只剩一个空白框。现在 `close()` 与任何
  「切到非浏览器标签」都会清掉 `_preview`；holder 已销毁或没有 URL 时显示
  **「此页面已关闭」+ 返回网页**。
- **浏览器处于「永久 null」状态（P1）**：`component()` 在 CEF 还没建完浏览器时返回
  null 是正常的，但合成把它 `remember` 住了，于是「这个标签页还没有浏览器」会跟着这个
  屏幕一辈子，重开 dock 也没用。现在合成拿到的是一个**立即存在的 `JPanel` 外壳**，
  真正的浏览器由协程（IO 线程，EDT 上创建）填进去；崩溃的渲染进程通过
  「重新加载页面」→ `recreate()` 换一个新浏览器，不再只剩空白。
- **文件列表在合成线程上跑（P1）**：`remember { listDirectory(...) }` 会在 UI 线程上做
  `listFiles` + 每个子项 3 次 stat + 整体排序，大目录要卡 0.5–3 秒且没有任何提示。
  现在改成 `produceState` + `Dispatchers.IO`（键是目录与「显示隐藏」），带**加载中**
  与**失败重试**状态，并且 `take(2 000)` 在任何 stat 之前生效。
- **「+」永远不会新建标签页（P1）**：`ensureTabForUI()` 只是选中第一个已存在的标签，
  所以点击看着像没反应。现在走 `selectOrCreateTabForURL("about:blank")`，真的新建并选中。
- **每次「打开终端」都漏一个 PowerShell 进程（P1）**：`openTerminal()` 直接换掉
  `_terminal`，旧 session 没人 `stop()`。现在被替换的会话会被停掉（dock 自己的默认会话
  除外），默认会话仍由 `Shutdown` 在退出时终止。
- **文件预览弹出一个空白系统窗口（P1）**：`Routes.FILE_PREVIEW` 是 `dialog()` 目的地，
  桌面端就是一个真的第二窗口，而桌面替身什么都不画 —— 空白窗口闪一下、抢走焦点，还可能
  卡住。现在文件在 dock 里直接打开（不再经由该路由），而该路由万一仍被走到（深链接），
  替身画的是**「已在右侧打开」提示**而不是空白。
- **聊天两栏判断无视 dock（P1）**：`currentWindowAdaptiveInfo()` 量的是整个窗口，所以
  dock 打开时会话列表仍占 340 dp，消息列只剩 ~344 dp（比手机还窄）。现在 `DockPanel`
  把真实宽度（含拖拽条）发布到 `DockController.occupiedWidthDp`，桌面版
  `currentWindowAdaptiveInfo()` 把它减掉，两栏按**内容宽度**决策。
- **浏览器标签页可能一整个会话都不可用（P1）**：`remember { MinisApp.sharedBrowserTabPool }`
  一旦在子系统未就绪时抛异常，就把 null 钉死一辈子。现在以 `CefRuntime.phase` 为键
  重新求值，并在 Chromium 启动过程中带退避重试；失败时显示真实原因。

## [v0.8.4] — 2026-12-07

正确性批次（第 2 批）。这一版处理的不是崩溃，而是**「看起来生效、实际什么都没做」**：
报告成功、返回成功、界面显示已登记，但数据没落盘、闹钟没有接收方、朗读没有声音。

### 修复
- **定时任务从不触发（P0）**：`PendingIntent.send()` 之前把所有类型都送进
  `Context.startActivity`（桌面上只是打日志）。现在按类型分发：`TYPE_BROADCAST` →
  新的 `ManifestReceivers` 运行时注册表（按组件的类名，或按 action 注册的接收者），
  `TYPE_SERVICE` → 目标 `Service` 子类的 `onStartCommand`，`TYPE_ACTIVITY` → `startActivity`。
  `ScheduledTaskAlarmReceiver` 是清单里声明的接收者，桌面没有清单 —— 由
  `com.openminis.app.scheduled.AlarmDispatch` 把 `ScheduledTaskManager.ACTION_FIRE`
  映射到它，并在**工作线程**上调用 `onReceive`。
- **启动时重新登记任务（P0）**：`MinisApp` 的初始化路径现在会（离开主线程）调用
  `ScheduledTaskManager(this).rescheduleAll()` 与 `ScheduledInAppTimer.start(this)`，
  并记录实际重新登记的启用任务数。
- **不再用「已登记」收尾**：桌面设置 → 诊断新增「定时任务调度器 / 闹钟接收者」两行，
  明确写出 **Windows 版没有系统级闹钟服务：任务只在 Minis 运行时触发，退出后不会触发**。
- **SQLite 不落盘 → 真实引擎（P0）**：`android.database.sqlite` 的桌面实现原来
  `execSQL` 只记日志、`insert` 返回假行号、`rawQuery` 返回空游标。现在换成
  **`org.xerial:sqlite-jdbc` 3.50.3.0**（自包含、含 win64 原生库），在它之上实现了
  `SQLiteOpenHelper` / `SQLiteDatabase` / `SQLiteStatement` / 真实 `Cursor`，事务通过
  `BEGIN/COMMIT/ROLLBACK` 真正生效，schema 版本用 SQLite 的 `user_version`。
  jpackage 的 jlink 镜像额外带上 `java.sql` / `jdk.unsupported` 模块，否则安装包装出来
  的版本一开库就失败（IDE 里跑却是好的）。收益：**技能启停 / use_count、MCP 会话级
  覆盖、`minis-config` 的审计（撤销）日志** 现在都能跨重启保留；语音纠错学习库同理。
- **朗读说谎（P0）**：`TextToSpeech` 原来初始化为成功、`speak()` 立即返回 `SUCCESS`
  并触发 `onDone`。现在 `onInit(ERROR)`（工作线程，异步）走上游自己的 `initFailed`
  分支，`speak()` 返回 `ERROR`、`isSpeaking` 保持 false —— 用户看到的是
  「朗读失败：没有可用的语音引擎」。真正的合成留到后续批次。
- **Room 事务不是事务（P1）**：`withTransaction` 原来是 `= block()`，备份导入失败会留下
  写了一半的数据。现在用运行时真正提供的 API：
  `useWriterConnection { transactor -> transactor.withTransaction(IMMEDIATE) { block() } }`
  （`room-ktx` 的版本和阻塞式 `runInTransaction` 在这个 KMP 产物里都不存在）。
- **权限设置易失（P1）**：`OffloadPermissionManager` 把等级放在进程内 Map，重启后
  NOT_ALLOWED 悄悄变回 BYPASS。现在读写 `offload_permissions`（`level_<tool>`）与
  `offload_permissions_asked`，与上游同一个文件、同一套键。
- **SharedPreferences 损坏（P1）**：JSON 解析失败原来被吞掉，下一次 `apply()` 用空表覆盖
  文件（所有偏好静默重置）。现在解析失败把文件改名为 `*.corrupt-<时间戳>`、以 ERROR 记日志、
  继续提供默认值，并在保存时写新文件而不是覆盖读不出来的那个；写入在原子改名之前
  `fsync`；`getStringSet` 现在能读回它自己写的 JSON 数组。
- **Handler 移除是空操作（P1）**：`removeCallbacks` / `removeMessages` /
  `removeCallbacksAndMessages` 现在真的取消已排期的任务（并且标记过，已经被线程池取走的
  任务也不会执行），`hasMessages(what)` 反映真实队列 —— 语音自动停止、朗读音频焦点释放
  不会再在取消之后仍然触发。
- **AudioRecord 不再伪装（P1）**：`startRecording()` / `read()` 抛
  `UnsupportedOperationException("microphone capture is not implemented on Windows yet")`，
  `state` 为 `STATE_UNINITIALIZED`，上游走它自己的 `audio_error` 分支。不再上传 16 kHz 静音
  然后告诉用户「没有听到语音」。真实采集是后续批次。

## [v0.8.3] — 2026-12-07

稳定性批次（第 1 批）。这一版解决的是「装了打不开 / 点了没反应」这一类没有任何痕迹的失败：
之前**没有崩溃处理器，也没有崩溃日志**，`main()` 里任何异常都会让进程静默退出。

### 新增
- **崩溃兜底**：`main()` 第一件事就是安装 `Thread.setDefaultUncaughtExceptionHandler` 和应用级
  作用域的 `CoroutineExceptionHandler`，两者都追加到
  `%LOCALAPPDATA%\Minis\logs\crash-<yyyyMMdd>.log`（时间戳 / 线程 / 完整调用栈 / pid / 数据目录）。
  主线程或 EDT 死亡、以及 `runApp()` 抛出的启动失败，会再用**纯 Swing** 弹一个
  「Minis 启动失败」+ 日志路径的对话框（Compose 挂了也能显示），然后走统一退出流程。
- **日志默认开启**：`AppLogger.primeContext` + `AppLogger.init` 之后立即把文件日志打开
  （不再需要用户先在设置里勾选 —— 打不开设置的那个人正是最需要日志的人）。
- **`Shutdown`（统一退出）**：托盘图标 → dock 创建的终端会话（含默认终端，销毁子进程 →
  `CefRuntime.dispose()`（3 秒上限）→ 删除 `instance.port` → flush 日志。
  由 `Runtime.addShutdownHook`、`WindowController.exit()`、更新安装前的退出路径统一调用；
  `CefRuntime.dispose()` 在此之前**根本没有调用方**。
- **数据目录可写性校验**：`AppPaths.ensureWritable()` 启动时对每个根目录建目录 + 写读删探针；
  失败时弹窗点名是哪个路径，并给出「改用 %TEMP%\Minis 启动」或「退出」两个选项，
  绝不带着不可写的目录继续启动。回退时 `android.content.Context.root()` 也跟随新根目录。

### 修复
- **单实例握手**（第二个进程会把参数交给已在运行的窗口）：
  - 取锁结果改成三态 `ACQUIRED / HELD / BROKEN`；`BROKEN`（异常）不再被当成「我是主实例」
    （原来的 `getOrDefault(true)` 会让两个进程都以为自己是主实例）。
  - `HELD` 时最多轮询 `instance.port` 3 秒（主实例取锁后几毫秒才写这个文件，只读一次是竞态）；
    文件里同时写 **pid**，用 `ProcessHandle` 判断存活 —— pid 已死的残留文件不再被相信。
  - 转发必须收到 `MINIS/1-OK` 应答（1 秒超时）才算交接成功；没应答就重新抢锁、自己当主实例，
    而不是「写成功就退出」把这次启动吞掉。
  - 退出时（shutdown hook）删除 `instance.port` 并关闭 `ServerSocket`；accept 循环在 socket
    关闭后退出（原来是 `continue` → 空转吃满一个核）。
- **启动不再被阻塞**：`AutoStart.status()`（5 秒超时的 `reg.exe`）和 Windows 深浅色查询
  （`reg.exe`，1.5 秒）都搬出启动线程 —— 窗口先出来，结果在 `Dispatchers.IO` 上算完再填进
  桌面设置界面（启动路径只剩本地文件读写）。`ComputerUse.install()` 的三个文件写入改为非致命
  并记录失败原因。
- **`LaunchedEffect(window)`**：`WindowController.attach` 与 `SystemIntegration.onWindowReady`
  各自 `runCatching` + 记录，后者放在 `finally` 里 —— attach 抛异常时，启动这个进程的那次点击
  的参数（例如打开某个会话）不会再被丢掉。

## [v0.8.2] — 2026-12-06

两个装完之后才暴露的运行时 bug：一个按钮永远失败，一个设置页完全无效。

### 修复
- **「从备份恢复」点了就死**：`viewModel()` 不带工厂时走导航返回栈的默认工厂，而
  `lifecycle-viewmodel-desktop 2.9.x` 的 `ViewModelProvider.Factory` 只有一个成员
  `create(modelClass: KClass<T>, extras: CreationExtras)`，默认实现直接抛
  `Factory.create(String, CreationExtras) is not implemented…`。异常从组合里抛出，整个界面失去响应。
  新增 `com.openminis.desktop.compat.DesktopVmFactory`（实现该 KClass 重载：Application 构造 →
  Context 构造 → 无参构造，失败时异常里点名是哪个 ViewModel），并在 `:syncUpstream` 里把 4 处
  无工厂的 `= viewModel()` 改写成显式传工厂（另外 22 处已带工厂的不动）。覆盖的页面：
  备份恢复、rclone 目标、恢复服务器、Rootfs 管理。
- **设置 → 外观改了没用**：`Main.kt` 把 `MinisTheme(darkTheme = true)` 写死，从不读偏好。
  现在主题 / 字号 / 语言都从 `appearance_prefs` 提升到根组合的 Compose state，
  改完立即生效，不用重启：
  - 主题：0 跟随系统时读 Windows 自己的 `HKCU\…\Themes\Personalize\AppsUseLightTheme`
    （`reg.exe`，2 秒合并缓存 + 1.5 秒硬超时 + 管道输出不弹控制台，读不到就当深色），
    窗口重新获得焦点或每 ~30 秒重读一次；1 浅色 / 2 深色直接生效。
  - 字号：`fontScaleForLevel(KEY_FONT_APP_BASE)` 传给 `MinisTheme(fontScale = …)`。
  - 语言：`KEY_LANGUAGE` 变化时 `Locale.setDefault(...)` 并 bump 一个 Compose state，
    `stringResource` / `Context.getString` 都改走新的 `com.openminis.app.i18n.Strings`，
    逐条回退英文；界面随即整屏重读，不用重启。`""` 跟随系统语言。

### 新增
- **22 个语言的字符串表**：`src/desktop/port/gen_r.py` 从 `res/values*/` 生成
  `com.openminis.app.R`（id + 英文表 + 本地化索引）和 `com.openminis.app.rlocale` 下的
  每语言表（cs / de / es / fa / fil / fr / hr / hu / id / it / ja / ko / ms / nl / pl /
  pt-BR / ro / ru / th / tr / zh / zh-Hant），`--check` 可校验是否过期。
  顺带修好三个老问题：生成器不再双重转义 `\'` `\"`（界面里曾显示成 `You\'re`）、
  `\n` 现在是真的换行、`pluralStringResource` 之前对多语言复数返回空串。
- 桌面构建的 Windows 专属文案（更新页的 “Windows installer” / “下载的 MSI”）现在是生成器里
  显式声明的覆盖项，不再靠手改生成文件。

## [v0.8.1] — 2026-12-06

### 修复
- **应用图标**：`minis.ico` 改为标准 BMP 帧（16/24/32/48/64/128/192/256，32bpp），此前用 PNG 压缩帧，安装程序把它渲染成红色禁止图标。
- **安装失败 `Config.Msi` Error 5**：MSI 需要在用户选择的安装盘上创建回滚目录，受限的非系统盘会失败。

### 新增
- **便携版**：发布同时提供 `Minis-<ver>-portable.zip`（解压即用，无需安装程序、不碰 MSI/ACL）。

## [v0.8.0] — 2026-12-06

Windows 系统集成：托盘常驻、关窗到托盘、开机自启、WinRT 通知（决策 #3 / #4 / #6 / #7 / #8 / #9）。
新包 `com.openminis.desktop.system`，不改上游设置页——桌面外壳有自己的「桌面设置」窗口。

### 新增
- **系统托盘 `com.openminis.desktop.system.TrayIcon`**（决策 #3 / #9）：`java.awt.SystemTray` 常驻图标，
  左键单击/双击 → 抬起并聚焦主窗口；右键菜单 **主窗口 / 新会话 / 终端 / 桌面设置 / 退出**。
  终端和新会话都走既有表面：`DockController.openTerminal()`、`Routes.chat("__new__<uuid>")`。
  图标随包（`resources/system/minis-tray-{16,32,64}.png`，由同目录 `make-tray-icon.py` 生成），
  按 `SystemTray.getTrayIconSize()` 选最接近的尺寸；资源缺失时用同样的几何形状现画，绝不空白。
- **关窗到托盘 + 单实例**（决策 #3）：`WindowController.onCloseRequested` 默认隐藏窗口（托盘不存在时才真退出），
  `desktop.json` 的 `closeToTray` 可改成关窗即退出。窗口**保持 Windows 原生装饰**（决策 #1，没有 undecorated）。
  单实例：`SingleInstance` 用 `config\instance.lock` 排他锁 + 回环端口转发，第二次启动把命令行参数交给已在运行的实例后退出。
- **开机自启 `AutoStart`**（决策 #4）：`HKCU\Software\Microsoft\Windows\CurrentVersion\Run\Minis = "<Minis.exe>"`，
  `reg.exe` + 参数数组（不经 `cmd.exe`，无注入面），路径加引号；读取时把值反查回来，
  路径变了会显示「指向另一个路径」。开发运行（javaw.exe）直接说明不可用。
- **WinRT 通知 `Notifier` + `ToastHelper`**（决策 #6 / #7 / #8）：
  - 四类事件全接：**等你回答**（`UserAskCenter.asks`，含权限确认、`ConfigConfirmationGate` 的「需要你拍板」）、
    **回合结束**（`SessionActivityTracker.activeSessions` 退出 + `AgentForegroundService.onWorkFinished`）、
    **后台任务完成**（`AgentJobRegistry.completions` 的 DONE）、**错误失败**（FAILED / TIMEOUT / 回合以 `ToolOutcome.Error` 收尾）；
    另接 `android.app.NotificationManager` 那条老路径（`DesktopNotificationCenter` 现在会给出 channel / category / 会话 id）。
  - **只在应用不在前台时发**（决策 #7）：`ForegroundState` 实时问 AWT「本进程有没有显示且聚焦的窗口」，
    前台时抑制并计数；被抑制的问题在窗口失焦那一刻补发（`rescan`）。
  - **WinRT toast**：随包 `resources/system/toast.ps1` 用
    `[Windows.UI.Notifications.ToastNotificationManager, …, ContentType=WindowsRuntime]` 手搓 toast XML，
    带标题/正文/`launch` 参数和 **前往对话 / 忽略** 两个按钮；同脚本用 `IShellLink + IPropertyStore`
    在开始菜单写带 `System.AppUserModel.ID` 的 `Minis.lnk`（Add-Type 被策略挡住时退回 WScript.Shell 的普通快捷方式）。
    AUMID 落在 `%LOCALAPPDATA%\Minis\config\aumid.txt`。
  - **点击回到对应会话**：toast 的 `launch`/按钮参数是 `minis:open/<sessionId>` / `minis:ignore/<sessionId>`；
    应用未被运行时会以该参数启动，`SingleInstance` 转发给运行中的实例，`Notifier.handleActivation` 解析后
    抬起窗口并 `navigate(Routes.chat(sessionId))`。
  - **回退链**：toast → 托盘气泡（`TrayIcon.displayMessage`）→ 窗口内横幅（`NotificationBanner`），
    每一步失败都记日志并在「桌面设置 → 诊断」里显示脚本的退出码/原话；通知链路坏掉不会崩应用。
  - **不闪黑框 + 硬超时**：默认经 `wscript.exe`（GUI 子系统，window style 0）拉起 PowerShell，
    单线程有界队列（队列满即丢弃并计数），注册 25 s / 发送 15 s 超时，超时即 kill 进程树。
- **桌面设置窗口 `DesktopSettingsScreen`**（托盘 → 桌面设置）：关闭行为、开机自启（写完回读）、
  通知总开关 + 四类分项 + 「只在前台不发」+ toast/隐藏控制台开关、测试通知、重新注册 AUMID、
  以及一块诊断（托盘状态、前台判定、AUMID、快捷方式、辅助脚本路径、最近一次 toast/注册结果、通知计数、配置路径）。
- 版本 0.7.0 → **0.8.0**（`build.gradle.kts` 的 `version` / `packageVersion`、
  `BuildConfig.VERSION_NAME` / `VERSION_CODE = 800`）。

### 变更
- `Main.kt`：`main(args)` 先跑 `SystemIntegration.install(args)`（设置 / AUMID / 单实例 / 启动参数 / 通知源），
  再由 `WindowController.attach` 装上托盘、焦点跟踪和退出动作；导航控制器由 `Main.kt` 自己 `rememberNavController()`
  并传给 `AppNavigation`，托盘与通知只需投递一条路由。第二个顶层窗口（桌面设置）在同一 `application { }` 里声明。
- `android/app/Notifications.kt`：`DesktopNotificationCenter` 的 `Item` 增加 `channelId` / `category` / `sessionId`
  与 `addItemListener`（原有 `addListener` 不变），`PendingIntent` 暴露 `sourceIntent` 供取出 `minis://session/<id>`。
- `com/openminis/app/service/AgentForegroundService.kt`：新增 `onWorkFinished` 钩子（`stopService` 时触发），
  让走服务契约收尾的定时任务也能进通知链路。

### 说明 / 限制
- 上游后台通知走的是 `androidx.core.app.NotificationManagerCompat`，桌面替身只写日志；
  本轮没有改那个文件（不在本任务的归属范围），改为直接订阅它背后的状态源（`UserAskCenter`、
  `ConfigConfirmationGate`、`SessionActivityTracker`、`AgentJobRegistry`）——不会漏事件，也是通知能带会话 id 的原因。
- 真实 Windows 上仍需人工确认的项见 `docs/DESKTOP-SYSTEM.md` 的「需要真机验证」。


## [v0.7.0] — 2026-12-06

终端 / 浏览器 / 文件预览不再弹窗：右侧 dock 面板接管（决策 #2），Rootfs 入口在桌面端删除。

### 新增
- **右侧 dock 面板 `com.openminis.desktop.dock`**：窗口布局变成 `[ AppNavigation | dock ]`
  的兄弟列（`Main.kt` 的 `DesktopShell`），不是浮层——打开终端时聊天区变窄而不是被盖住。
  - `DockController`（object）：`StateFlow<DockState>`（可见 / 当前 tab / 宽度比例 / 是否收起）
    + 每个 tab 的请求对象；`open(tab)`、`toggle(tab)`、`close()`、`openTerminal/openBrowser/
    openPreview/openFiles`，以及 `consumeInitCommand()` / `closePreview()` / `closePanel()`。
  - `DockPanel`：Material3 tab row（终端 / 浏览器 / 文件）、左侧 6 dp 拖拽条调整宽度
    （22%–68%，默认 42%，按窗口宽度算比例）、chevron 收起到 46 dp 图标条、✕ 关闭；
    宽度与最后使用的 tab 记在 `%LOCALAPPDATA%\Minis\config\dock.txt`，重启后仍在。
- **终端 tab = 真 PowerShell 控制台**：`TerminalSession` 默认启动
  `powershell.exe -NoLogo -NoProfile -NoExit -Command -`（`MINIS_SHELL` 可覆盖，找不到 PowerShell
  才退回 Git Bash/sh），stdin/stdout 管道；同一个 runspace 存活，所以 `cd`、变量、函数跨命令保留。
  新增 `transcript: StateFlow<String>`（UTF-8 增量解码 + ANSI 转义剥离 + `\r\n` 归一 + 20 万字符上限，
  切换 tab 不丢）、`sendLine()`（管道不回显，由界面回显 `PS> …`）、`restart()`、`interrupt()`；
  控制台按钮：`Ctrl+C`（管道无 SIGINT → 说明后重启）、`清屏`、`新会话`。
- **浏览器 tab = 同一个 Chromium**：复用 `CefTabs` / `CefBrowserSurface` / `BrowserTabPool`，
  标签页、地址栏、前进后退刷新、下载/历史/设置都变成面板内的 inline 面板（不再是 Dialog）。
- **文件 tab = `%LOCALAPPDATA%\Minis` 浏览器 + 就地预览**：workspace / attachments / shared /
  offloads / browser / skills / memory / downloads 一键切换，文本与图片用上游现成的
  `TextPreview` / `ImagePreview`，HTML 用同一个内嵌 Chromium。

### 变更
- 上游那四个占位屏全部改成「请求 dock + 紧凑提示卡（已在右侧打开）+ 自动返回」：
  `TerminalScreen`（Routes.TERMINAL）、`FileBrowserScreen`（Routes.FILE_BROWSER / CHAT_FILES）、
  `FilePreviewScreen`（Routes.FILE_PREVIEW，原来是 `dialog()` 路由）、
  `WebPreviewBottomSheet` / `WebPreviewFullscreenScreen`（网页预览，改为在 dock 的浏览器 tab 里打开，
  关闭时回调上游的 `onDismiss`）。签名一律保持上游原样。
- **`BrowserSheet` 换成桌面替身**：上游 `ui/browser/BrowserSheet.kt`（ModalBottomSheet）不再按原样编译
  （已从 `port/upstream-files.txt` 移除，理由写在该文件末尾）。`BrowserDesktop.kt` 提供同包同名同签名的
  `BrowserSheet(tabPool, onDismiss)`，把聊天自己的 `BrowserTabPool` 交给 dock 的浏览器 tab 并关掉上游的
  sheet 状态。`BrowserDownloadsSheet` / `BrowserHistorySheet` / `BrowserSettingsSheet` 同样改为 dock 请求。
- **Rootfs 入口删除**：`RootfsManagementScreen` 只剩「Android-only」说明，原来的「浏览文件」按钮
  和镜像列表一并去掉（`onBrowseFiles` / `onMirrorCategoryClick` 参数保留，只为 `AppNavigation` 编译）；
  `MirrorCategoryDetailScreen` / `ContainerDnsScreen` 也只是说明。桌面端不再有任何 Rootfs 按钮。
- 版本 0.6.0 → **0.7.0**（`build.gradle.kts` 的 `version` / `packageVersion`、
  `BuildConfig.VERSION_NAME` / `VERSION_CODE = 700`）。

### 说明 / 限制
- 管道没有 PTY：没有行编辑、没有提示符重绘；`Ctrl+C` 只能重启 PowerShell（界面上写明了）。
- 上游「设置 → 存储」里仍有一行 `storage_overview_shell` 指向 `Routes.ROOTFS_MANAGEMENT`
  （`SettingsScreen.kt` / `StorageManagementScreen.kt` 在 `port/upstream-files.txt` 里按原样编译，
  本轮不可改）；它落到的是上面那个纯说明页，不会打开任何 Rootfs 功能。


## [v0.6.0] — 2026-12-06

内置浏览器补齐里程碑 M4 + M5：`minis://` 真的能被浏览器打开，历史真的会被记录，
公式真的由 KaTeX 排版，网页预览真的跑在 Chromium 里。

### 新增
- **`minis://` scheme（M4）**：`com.openminis.desktop.web.MinisScheme` 在 `CefAppHandler.onRegisterCustomSchemes`
  里声明 scheme（standard / secure / CORS / fetch），`CefRuntime` 启动后 `registerSchemeHandlerFactory` 挂上处理器。
  `minis://workspace|attachments|shared|offloads|browser|skills|memory|docs|downloads|config|logs/…`
  直接映射到 `%LOCALAPPDATA%\Minis\<dir>`，`minis://app/…` 映射到随包资源（KaTeX 等）。
  正确的 MIME（html/css/js/png/jpg/svg/json/md/pdf/mp4/mp3/woff2…）、目录 URL → `index.html` 或目录列表、
  `..` / 绝对路径 / 盘符逃逸一律 403，响应带 `Access-Control-Allow-Origin: *`（跨源图片不再被挡）。
- **历史记录（M4）**：`CefRuntime` 的 `CefLoadHandler.onLoadEnd` 只对 http/https 提交记录
  `BrowserHistoryStore.record(url)`，`onTitleChange` 再回填标题，`BrowserHistorySheet` 显示的是真实浏览记录；
  历史落盘到 `%LOCALAPPDATA%\Minis\browser\history.json`（上限 500 条），重启后仍在。
- **KaTeX 渲染服务（M5）**：`com.openminis.desktop.web.KatexRenderService` 用一个隐藏的窗口化 `CefBrowser`
  载入 `minis://app/katex/minis-katex.html`（KaTeX 资源在构建期从 `src/android/…/assets/katex` 复制进
  `resources/katex`，`copyKatexAssets` 任务），`Runtime.evaluate` 排版 + 量 `getBoundingClientRect`，
  再按同一矩形 `Page.captureScreenshot`（`scale=2`、`captureBeyondViewport`）取图；按
  `(tex, displayMode, isDark, fontSize)` 缓存（LRU，24 MB / 400 条）。
  `KaTeXRenderView` / `MathBlockView` 现在显示真正排版的公式图片（底色 alpha 抠掉，深色主题下不会出现白框），
  高度按 KaTeX 量出的 CSS 盒计算。
- **网页预览跑真浏览器（M5）**：`WebViewHolder` 持有一个真实的 `CefBrowser`（不是标签，是预览专用浏览器），
  `WebPreviewBottomSheet` / `WebPreviewFullscreenScreen` 通过 `CefSwingHost`（`SwingPanel`）挂载它的 AWT 组件，
  sheet ↔ 全屏只是重新挂载同一个组件，页面不重载；标题/URL/加载态来自浏览器自己的 handler。
  「Open in browser」保留为工具栏上的次要按钮。

### 说明 / 限制
- **退化仍然诚实**：Chromium 起不来 → 预览回到「URL + 用系统浏览器打开」，公式回到等宽 LaTeX；
  `minis://` 处理失败只让这些链接 404，不影响其余功能。
- `StreamingMarkdownText` 走的仍是上游的 `KatexWebViewPool`（该文件在 `port/upstream-files.txt` 里按原样编译，
  桌面 `WebView` 是空壳），所以流式输出阶段显示等宽 LaTeX，消息定稿后由 `MarkdownText` 渲染成真公式。
- 预览里的 Chromium 与标签页共用同一个 profile（cookie / localStorage 一致），但不进 `BrowserTabPool`，
  不出现在标签列表和 `browser_use` 的 `list_tabs` 里。

## [v0.5.0] — 2026-12-06

### 新增
- **原生 computer use**：内置 `minis-computer`（`%LOCALAPPDATA%\Minis\bin`），agent 通过 `shell_execute` 直接操作真实桌面：
  `screenshot`（全屏/指定窗口）、`click`/`move`/`drag`/`scroll`、`type`/`key`（SendKeys）、`windows`（枚举窗口）、
  `focus`（激活窗口）、`uia`（UI Automation 控件树，按控件而不是坐标点击）、`size`。
- 随包附带 `computer-use` skill，教模型何时用、如何「先截图 → 读控件树 → 点击 → 再截图验证」。
- 每条 shell 命令的 `PATH` 自动带上该目录，命令在任意工作目录下都能直接调用。

### 说明
- 底层是 PowerShell + .NET（`System.Drawing` 截屏、`user32` 注入鼠标键盘、`UIAutomationClient` 读控件树），不额外打包依赖。
- UAC 安全桌面上的窗口普通权限点不到；破坏性操作由 skill 约定先询问用户。

## [v0.4.0] — 2026-12-06

`browser_use` 在 Windows 上**真的能用了**（里程碑 M2）：22 个动作全部由内嵌 Chromium 执行，没有一个返回“不支持”。

### 新增
- **`com.openminis.desktop.web.CefBrowserEngine`**：装进 `BrowserUseManager.engine` / `snapshotter`，每个 `BrowserAction` 都有实现：
  - 原生 `CefBrowser`：`navigate`（等待 load 结束，带超时）、后退/前进/刷新/停止（`TabRenderer`，工具栏与 `BrowserUseManager` 走同一条路）；
  - CDP（`CefBrowser.getDevToolsClient().executeDevToolsMethod`）：`execute_js` / `get_text` / `find_elements` / `get_backbone` / `get_readable` / `get_page_info` / `scroll` / `scroll_and_collect` / `wait_for_dom_stable` 的注入脚本（`Runtime.evaluate`，JSON 序列化返回值 + 超时），`click`/`hover` 的坐标回退与 `type` 的聚焦元素路径（`Input.dispatchMouseEvent` / `Input.insertText`），`screenshot`（`Page.captureScreenshot`，支持 `full_page`），`set_viewport`（`Emulation.setDeviceMetricsOverride`），`fetch`（页面上下文 `fetch()` → base64）；
  - `CefCookieManager`：`get_cookies` / `set_cookies`；
  - 标签池：`new_tab` / `close_tab` / `list_tabs`。
- **标签即浏览器**：`CefTabSession` / `CefTabs` 让每个 `Tab` 持有自己的 `CefBrowser`，由 `BrowserTabPool` 创建与关闭；切换标签只换 `SwingPanel` 里的 AWT 组件，**不重建浏览器**（历史、页面状态、登录态都在）。
- **注入脚本随包内置**：`src/desktop/src/main/resources/webview/`（readability / backbone / find_elements / scroll_and_collect / wait_dom_stable），由 `InjectedScripts` 统一包装：脚本一律返回 JSON 字符串，抛错变成 `__error`，不再让协议层报错。
- **下载**：`CefDownloadHandler` 写到 `%LOCALAPPDATA%\Minis\downloads`（重名自动加序号），进度进 `BrowserTabPool.downloads` / `activeDownload`，完成事件进 `onDownloadEvent`。
- **渲染进程死亡**：`CefRequestHandler.onRenderProcessTerminated` → `BrowserUseManager.isRendererDead`，标签在下次使用时自动重建浏览器。
- 截图落盘到 `%LOCALAPPDATA%\Minis\browser`（PNG），同时按 `BrowserActionResult` 返回 base64（JPEG，给视觉模型）。
- CI：`actions/cache@v4` 缓存 `src/desktop/build/jcef-cache`（key 带 natives tag），`packageMsi` 不再每次重下 163 MB Chromium。

### 说明 / 限制
- **OSR 在 JCEF 152 上不可用**：`CefBrowserOsr` / `CefRenderer` 依赖 `com.jogamp.opengl.**`，构造函数就会 `createGLCanvas()`，而 `onPaint` 在没有 GL 上下文时直接 return —— 没有 JOGL 就永远拿不到像素，jcefmaven 也不带 JOGL。因此所有标签都用窗口化 `CefBrowserWr`，agent 标签只是“不挂到界面上”的标签，像素走 CDP 截图（对未显示的浏览器同样有效），退化路径再试 `createScreenshot` 与 AWT 重绘。
- 视口覆盖（`set_viewport`）走 `Emulation.setDeviceMetricsOverride`，是 CSS 视口而不是窗口尺寸；`reset=true` 清除覆盖。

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
