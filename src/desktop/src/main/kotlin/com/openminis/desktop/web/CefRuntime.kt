package com.openminis.desktop.web

import com.openminis.app.browser.BrowserHistoryStore
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.EnumProgress
import me.friwi.jcefmaven.IProgressHandler
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter
import org.cef.CefApp
import org.cef.CefClient
import org.cef.CefSettings
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.CefRequestContext
import org.cef.callback.CefSchemeRegistrar
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefLoadHandler
import org.cef.callback.CefBeforeDownloadCallback
import org.cef.callback.CefDownloadItem
import org.cef.callback.CefDownloadItemCallback
import org.cef.handler.CefDownloadHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import java.awt.Desktop
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/**
 * The embedded Chromium, initialised once per process.
 *
 * JCEF itself is a native library that can only be brought up once, from any
 * thread, and that fails on machines where it is not allowed to run (missing
 * VC++ runtime, an antivirus blocking libcef.dll, a truncated bundle). None of
 * that may take the app down: [init] records a reason and reports through
 * [phase], and every caller keeps working without Chromium — see
 * `BrowserWebView`, which then renders the system-browser fallback.
 *
 * The natives are shipped inside the app image (see build.gradle.kts: the
 * `jcef` Gradle tasks). jcefmaven's own first-run download only happens when a
 * bundle is missing from the image, and then it lands in
 * %LOCALAPPDATA%\Minis\jcef\bundle with progress reported through [phase].
 */
object CefRuntime {

    private const val TAG = "CefRuntime"

    /**
     * Chromium 152 is what jcefmaven 152.0.6 ships, so the UA says 152 rather
     * than the 134 in `UserAgentProfile.DESKTOP_CHROME` — claiming an older
     * Chromium makes some sites serve their "unsupported browser" page.
     */
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/152.0.0.0 Safari/537.36 Minis/0.6.0"

    /** What [init] is doing; the browser view renders each case differently. */
    sealed interface Phase {
        /** Nothing has been started yet. */
        data object Idle : Phase

        /** Starting up (or, on a machine without the bundled natives, downloading). */
        data class Starting(val message: String, val percent: Int = -1) : Phase

        /** Chromium is up and can host browsers. */
        data class Ready(val version: String) : Phase

        /** Chromium could not be started; [reason] is shown to the user and logged. */
        data class Failed(val reason: String) : Phase
    }

    /** Page-level callbacks a client can install on its browsers. */
    interface PageEvents {
        fun onAddressChanged(url: String) {}
        fun onTitleChanged(title: String) {}
        fun onLoadingStateChanged(isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {}

        /**
         * A main-frame load finished (or failed). [httpStatusCode] is the HTTP
         * status on success and the CEF error code when the load failed, which
         * is what makes `navigate` able to say "settled" instead of "maybe".
         */
        fun onLoadFinished(url: String, httpStatusCode: Int) {}

        /**
         * CEF finished creating the browser. Before this the browser object is
         * *pending*: `getUIComponent()` and `getDevToolsClient()` return null and
         * a `loadURL` has nowhere to land, so the tab waits for it.
         */
        fun onBrowserCreated() {}

        /** The browser is gone; the owner may dispose the client it came from. */
        fun onBrowserClosed() {}

        /**
         * Chromium's render process for this browser died (crash, OOM, killed by
         * a security tool). The tab owner recreates the browser on next use;
         * `BrowserUseManager.isRendererDead` is set by the session.
         */
        fun onRenderProcessTerminated(status: String, exitCode: Int, url: String) {}

        /**
         * A download started. Return the file it should be written to, or null
         * to let Chromium pick a name in the default directory.
         */
        fun onDownloadBeforeDownload(
            suggestedName: String,
            url: String,
            mimeType: String,
            totalBytes: Long,
        ): java.io.File? = null

        /** A download progressed / finished / was cancelled. */
        fun onDownloadProgress(
            fileName: String,
            percent: Int,
            path: String,
            isComplete: Boolean,
            isCanceled: Boolean,
        ) {
        }
    }

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)

    /** Startup state, collectable from Compose. */
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val startLock = Any()
    private var started = false
    private val initFinished = CountDownLatch(1)

    @Volatile
    private var app: CefApp? = null

    @Volatile
    private var userAgent: String? = null

    @Volatile
    private var bundleDir: Path? = null

    /** Clients handed out by [createClient]; jcefmaven only disposes the app itself. */
    private val clients: MutableList<CefClient> = Collections.synchronizedList(mutableListOf())

    /** True once Chromium is usable. */
    val isAvailable: Boolean
        get() = _phase.value is Phase.Ready

    /** Why Chromium is unavailable, or null. */
    val failureReason: String?
        get() = (_phase.value as? Phase.Failed)?.reason

    /** Chromium version string, e.g. "152.0.7977.83". */
    val version: String?
        get() = (_phase.value as? Phase.Ready)?.version

    /** Directory the native libraries were loaded from, once known. */
    val bundleDirectory: Path?
        get() = bundleDir

    /** Persistent profile (cookies, localStorage, caches) for every tab. */
    val cacheDirectory: Path
        get() = AppPaths.root.resolve("jcef").resolve("cache")

    /**
     * Starts Chromium in the background. Idempotent: the second call is a no-op
     * and never starts a second CEF instance.
     */
    fun initAsync() {
        start()
    }

    /**
     * Starts Chromium and waits for the outcome.
     *
     * Never called on the AWT event thread with a wait: there it only kicks the
     * work off and answers the current state, so the UI cannot freeze for the
     * (up to two minutes of) download a broken install would trigger.
     */
    fun init(): Boolean {
        start()
        if (SwingUtilities.isEventDispatchThread()) return isAvailable
        return awaitReady(180_000)
    }

    /** Waits (off the AWT thread) for startup to settle. */
    fun awaitReady(timeoutMs: Long): Boolean {
        if (_phase.value is Phase.Ready) return true
        if (!started) start()
        runCatching { initFinished.await(timeoutMs, TimeUnit.MILLISECONDS) }
        return isAvailable
    }

    /**
     * Sets the user agent for tabs created from now on. Applied to CEF's global
     * request context when Chromium is already running (an override preference
     * CEF understands), stored for startup otherwise.
     */
    fun setUserAgent(ua: String?) {
        userAgent = ua
        if (app == null || ua == null) return
        runCatching {
            CefRequestContext.getGlobalContext()?.setPreference("general.useragent.override", ua)
        }.onFailure {
            AppLogger.warning(TAG, "jcef: user agent override failed: ${it.message}")
        }
    }

    /**
     * A client for one browser. Null when Chromium is not up — callers fall back
     * instead of guessing.
     *
     * [events] is optional: it is how a tab learns its URL/title/loading state.
     */
    fun createClient(events: PageEvents? = null): CefClient? {
        val instance = app
        if (instance == null) {
            AppLogger.warning(TAG, "jcef: createClient before a successful init")
            return null
        }
        return try {
            val client = instance.createClient()
            if (events != null) wireEvents(client, events)
            clients.add(client)
            client
        } catch (t: Throwable) {
            AppLogger.error(TAG, "jcef: createClient failed: ${t::class.simpleName}: ${t.message}")
            null
        }
    }

    /**
     * Shuts Chromium down. jcefmaven already registers a JVM shutdown hook, so
     * this exists for an orderly exit (and for tests) — an init after [dispose]
     * cannot succeed, CEF is a once-per-process library.
     */
    fun dispose() {
        val instance = app ?: return
        app = null
        runCatching { clients.toList().forEach { client -> runCatching { client.dispose() } } }
        clients.clear()
        runCatching { instance.dispose() }
            .onFailure { AppLogger.warning(TAG, "jcef: dispose failed: ${it.message}") }
        _phase.value = Phase.Idle
    }

    // ---------------------------------------------------------------- startup

    private fun start() {
        synchronized(startLock) {
            if (started) return
            started = true
        }
        Thread({ runInit() }, "cef-init").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }.start()
    }

    private fun runInit() {
        val beganAt = System.currentTimeMillis()
        _phase.value = Phase.Starting("Locating the Chromium bundle…")
        try {
            val bundled = findBundledBundle()
            val installDir = bundled ?: AppPaths.root.resolve("jcef").resolve("bundle").also {
                runCatching { Files.createDirectories(it) }
            }
            bundleDir = installDir
            val shipped = bundled != null
            AppLogger.info(TAG, "jcef: install dir $installDir (shipped with the app: $shipped)")

            val builder = CefAppBuilder()
            builder.setInstallDir(installDir.toFile())
            if (shipped) {
                // The image already holds an extracted, locked installation:
                // skip every check so a stale bundle can never make the app
                // download ~170 MB at launch.
                builder.setSkipInstallation(true)
            }
            builder.setProgressHandler(
                IProgressHandler { step, percent ->
                    _phase.value = Phase.Starting(
                        message = describe(step),
                        percent = if (percent >= 0f) (percent * 100).toInt() else -1,
                    )
                },
            )

            val settings = builder.cefSettings
            // Off-screen rendering must be enabled for the agent tabs of M2; a
            // windowed browser still works with it on.
            settings.windowless_rendering_enabled = true
            settings.cache_path = cacheDirectory.toString()
            settings.log_file = AppPaths.logs.resolve("jcef.log").toString()
            settings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_WARNING
            settings.user_agent = userAgent ?: DEFAULT_USER_AGENT

            builder.setAppHandler(object : MavenCefAppHandlerAdapter() {
                override fun stateHasChanged(state: CefApp.CefAppState?) {
                    AppLogger.info(TAG, "jcef: state $state")
                }

                // M4: `minis://` must exist before the request context does —
                // CEF refuses to route a scheme it was never told about, and
                // this callback is the only place (pre-context) to declare it.
                override fun onRegisterCustomSchemes(registrar: CefSchemeRegistrar?) {
                    MinisScheme.registerCustomScheme(registrar)
                }
            })
            // Chromium's own GPU sandbox is unhappy inside a JVM that already
            // owns the process on some drivers; software compositing is a safer
            // default for an app shell (it can be revisited once embedding is
            // proven on real hardware).
            builder.addJcefArgs("--disable-gpu-shader-disk-cache")
            // The HTML preview loads sandbox output straight from disk
            // (`file://…/index.html` with sibling `app.js` / `style.css`), which
            // Chromium refuses by default.
            builder.addJcefArgs("--allow-file-access-from-files")

            val instance = builder.build()
            app = instance
            // M4: the scheme is declared (above, pre-context); now attach the
            // handler that answers it. Failure is not fatal — minis:// links
            // then 404 like they did before M4, everything else works.
            MinisScheme.install(instance)
            val chrome = runCatching { instance.version?.chromeVersion }.getOrNull()
            _phase.value = Phase.Ready(chrome ?: "unknown")
            AppLogger.info(
                TAG,
                "jcef: Chromium ${chrome ?: "?"} ready in ${System.currentTimeMillis() - beganAt} ms",
            )
        } catch (t: Throwable) {
            val reason = "${t::class.simpleName}: ${t.message ?: "no detail"}"
            _phase.value = Phase.Failed(reason)
            AppLogger.error(TAG, "jcef: startup failed: $reason")
        } finally {
            initFinished.countDown()
        }
    }

    private fun describe(step: EnumProgress?): String = when (step) {
        EnumProgress.LOCATING -> "Locating the Chromium bundle…"
        EnumProgress.DOWNLOADING -> "Downloading the Chromium bundle…"
        EnumProgress.EXTRACTING -> "Unpacking the Chromium bundle…"
        EnumProgress.INSTALL -> "Installing the Chromium bundle…"
        EnumProgress.INITIALIZING -> "Starting Chromium…"
        EnumProgress.INITIALIZED -> "Chromium started"
        null -> "Starting Chromium…"
    }

    // ------------------------------------------------------------- directories

    /**
     * The bundle that ships in the app image.
     *
     * Compose Desktop points `compose.application.resources.dir` at the app
     * image directory, and appResourcesRootDir/&lt;os&gt; was merged into it, so the
     * bundle is `&lt;app&gt;/jcef`. The remaining candidates cover `gradle run`
     * (where build/jcef is the unpacked bundle) and a plain classpath launch.
     */
    private fun findBundledBundle(): Path? {
        val resourcesDir = System.getProperty("compose.application.resources.dir")?.let { Paths.get(it) }
        val candidates = buildList {
            resourcesDir?.let { add(it.resolve("jcef")) }
            // Compose Desktop flattens appResourcesRootDir/<os>/** into the app
            // directory itself (checked on CI), so the bundle can also be the
            // app directory: $APPDIR/libcef.dll, $APPDIR/locales, …
            resourcesDir?.let { add(it) }
            appDirectory()?.let { add(it.resolve("jcef")) }
            appDirectory()?.let { add(it) }
            val cwd = Paths.get("").toAbsolutePath()
            add(cwd.resolve("build/jcef"))
            add(cwd.resolve("src/desktop/build/jcef"))
        }
        val found = candidates.firstOrNull { looksLikeBundle(it) }
        if (found == null) {
            AppLogger.warning(TAG, "jcef: no shipped bundle in ${candidates.joinToString(" | ")}")
        }
        return found
    }

    private fun appDirectory(): Path? {
        val location = runCatching { CefRuntime::class.java.protectionDomain?.codeSource?.location }.getOrNull()
            ?: return null
        val path = runCatching { Paths.get(location.toURI()) }.getOrNull() ?: return null
        return if (Files.isDirectory(path)) path else path.parent
    }

    /**
     * A complete JCEF bundle: the two libraries jcefmaven loads by absolute path
     * plus the data file CEF cannot start without. (`cef.pak` is deliberately not
     * required — the Chromium 152 bundle ships `chrome_*_percent.pak` instead.)
     */
    private fun looksLikeBundle(dir: Path): Boolean =
        Files.isRegularFile(dir.resolve("libcef.dll")) &&
            Files.isRegularFile(dir.resolve("jcef.dll")) &&
            Files.isRegularFile(dir.resolve("icudtl.dat"))

    // ---------------------------------------------------------------- handlers

    private fun wireEvents(client: CefClient, events: PageEvents) {
        // M4: history. Every committed top-level navigation lands in
        // `BrowserHistoryStore`, which is what `BrowserHistorySheet` reads.
        // Only http/https is history: a `minis://` file view or `about:blank`
        // is not a visit, and recording it would bury the real pages.
        client.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadingStateChange(
                browser: CefBrowser?,
                isLoading: Boolean,
                canGoBack: Boolean,
                canGoForward: Boolean,
            ) {
                events.onLoadingStateChanged(isLoading, canGoBack, canGoForward)
            }

            override fun onLoadEnd(browser: CefBrowser?, frame: CefFrame?, httpStatusCode: Int) {
                if (frame?.isMain != true) return
                val url = browser?.url ?: ""
                if (url.isNotEmpty()) events.onAddressChanged(url)
                recordHistory(url, title = null)
                events.onLoadFinished(url, httpStatusCode)
            }

            override fun onLoadError(
                browser: CefBrowser?,
                frame: CefFrame?,
                errorCode: CefLoadHandler.ErrorCode?,
                errorText: String?,
                failedUrl: String?,
            ) {
                AppLogger.warning(TAG, "jcef: load error $errorCode ($errorText) for $failedUrl")
                // A failed main-frame load still ends the navigation: without
                // this, a DNS failure would leave `navigate` waiting for its
                // full timeout.
                if (frame?.isMain == true) {
                    val code = runCatching { errorCode?.code ?: -1 }.getOrDefault(-1)
                    events.onLoadFinished(browser?.url ?: failedUrl ?: "", code)
                }
            }
        })
        client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onAddressChange(browser: CefBrowser?, frame: CefFrame?, url: String?) {
                if (url != null) events.onAddressChanged(url)
            }

            override fun onTitleChange(browser: CefBrowser?, title: String?) {
                if (title != null) {
                    events.onTitleChanged(title)
                    // onLoadEnd fires before the title is known, so the entry
                    // was created labelled by its URL; name it now.
                    recordHistory(runCatching { browser?.url }.getOrNull(), title)
                }
            }
        })
        // Downloads: %LOCALAPPDATA%\Minis\downloads, progress to the tab pool.
        client.addDownloadHandler(object : org.cef.handler.CefDownloadHandlerAdapter() {
            override fun onBeforeDownload(
                browser: CefBrowser?,
                downloadItem: CefDownloadItem?,
                suggestedName: String?,
                callback: CefBeforeDownloadCallback?,
            ): Boolean {
                val item = downloadItem
                val name = suggestedName?.takeIf { it.isNotBlank() }
                    ?: item?.getSuggestedFileName()?.takeIf { it.isNotBlank() }
                    ?: "download"
                val target = events.onDownloadBeforeDownload(
                    name,
                    item?.getURL() ?: "",
                    item?.getMimeType() ?: "",
                    item?.getTotalBytes() ?: -1L,
                )
                // showDialog = false: the app never opens a native save dialog.
                callback?.Continue(target?.absolutePath ?: name, false)
                return true
            }

            override fun onDownloadUpdated(
                browser: CefBrowser?,
                downloadItem: CefDownloadItem?,
                callback: CefDownloadItemCallback?,
            ) {
                val item = downloadItem ?: return
                events.onDownloadProgress(
                    item.getSuggestedFileName()?.ifBlank { "download" } ?: "download",
                    item.getPercentComplete(),
                    item.getFullPath() ?: "",
                    item.isComplete,
                    item.isCanceled,
                )
            }
        })

        // A dead renderer must reach the tab owner instead of leaving a blank
        // browser that silently answers nothing.
        client.addRequestHandler(object : org.cef.handler.CefRequestHandlerAdapter() {
            override fun onRenderProcessTerminated(
                browser: CefBrowser?,
                status: org.cef.handler.CefRequestHandler.TerminationStatus?,
                errorCode: Int,
                errorDescription: String?,
            ) {
                AppLogger.error(
                    TAG,
                    "jcef: render process terminated: $status ($errorCode) $errorDescription",
                )
                events.onRenderProcessTerminated(
                    status?.name ?: "UNKNOWN",
                    errorCode,
                    runCatching { browser?.url }.getOrNull() ?: "",
                )
            }
        })

        client.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            // One window: a target=_blank link loads in the tab it was clicked
            // in instead of opening a second, unmanaged Chromium window.
            override fun onBeforePopup(
                browser: CefBrowser?,
                frame: CefFrame?,
                targetUrl: String?,
                targetFrameName: String?,
            ): Boolean {
                if (targetUrl != null && browser != null) {
                    runCatching { browser.loadURL(targetUrl) }
                }
                return true
            }

            override fun onAfterCreated(browser: CefBrowser?) {
                // Without this jcef refuses to close the browser, which turns
                // every tab switch into a leaked native window.
                runCatching { browser?.setCloseAllowed() }
                events.onBrowserCreated()
            }

            override fun onBeforeClose(browser: CefBrowser?) {
                events.onBrowserClosed()
            }
        })
    }

    /** True for the URLs a history log is about. */
    private fun isHistoric(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        return value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)
    }

    /**
     * Writes a navigation (or a late title) into [BrowserHistoryStore].
     *
     * Never throws: history is a convenience, and a full disk must not break a
     * page load.
     */
    private fun recordHistory(url: String?, title: String?) {
        if (!isHistoric(url)) return
        val clean = url!!.trim()
        runCatching {
            val store = BrowserHistoryStore.shared()
            if (title.isNullOrBlank()) store.record(clean) else store.recordTitle(clean, title)
        }.onFailure { AppLogger.warning(TAG, "history record failed: ${it.message}") }
    }

    /** Opens a URL in the user's default browser — the fallback path's action. */
    fun openExternally(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
            }
        }.onFailure {
            AppLogger.warning(TAG, "jcef: opening $url externally failed: ${it.message}")
        }
    }
}
