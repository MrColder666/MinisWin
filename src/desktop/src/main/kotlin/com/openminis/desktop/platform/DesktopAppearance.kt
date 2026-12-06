package com.openminis.desktop.platform

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import com.openminis.app.i18n.Strings
import com.openminis.app.ui.settings.KEY_FONT_APP_BASE
import com.openminis.app.ui.settings.KEY_LANGUAGE
import com.openminis.app.ui.settings.KEY_THEME_MODE
import com.openminis.app.ui.settings.fontScaleForLevel
import com.openminis.app.ui.settings.getAppearancePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The appearance the whole app renders with: theme, font scale and language.
 *
 * Upstream stores all three in `getAppearancePrefs()` (`appearance_prefs`) and
 * reads them per screen; the desktop's root composition is a single
 * `MinisTheme(...)` in `Main.kt`, so the values have to be lifted to the top —
 * and, because the settings screen writes them while that composition is live,
 * to Compose state. This object is that state, plus the one preference listener
 * that keeps it current:
 *
 *  - theme: `KEY_THEME_MODE` (0 = System, 1 = Light, 2 = Dark). System reads
 *    Windows' own setting ([WindowsTheme]) rather than Compose's
 *    `isSystemInDarkTheme`, which is a no-op on the desktop.
 *  - font: `KEY_FONT_APP_BASE` (a level -2..3), converted with upstream's
 *    `fontScaleForLevel` so the slider means the same thing here as on Android.
 *  - language: `KEY_LANGUAGE` (BCP-47, `""` = follow the system), handed to
 *    [Strings].
 *
 * Everything is a `mutableStateOf`, so `Main.kt` reading these in the
 * composition redraws the window the moment the setting changes — no restart,
 * which is the whole point (v0.8.2: an appearance change used to do nothing at
 * all). Nothing here can throw into a composition: a missing preference file, a
 * failed `reg.exe` query or an unknown language code keeps the current value.
 */
object DesktopAppearance {

    /** 0 = System, 1 = Light, 2 = Dark (`KEY_THEME_MODE`). */
    val themeMode = mutableStateOf(2)

    /** The resolved colour scheme. */
    val darkTheme = mutableStateOf(true)

    /** Upstream's `fontScaleForLevel(KEY_FONT_APP_BASE)` — 1f is the default. */
    val fontScale = mutableStateOf(1f)

    /** `KEY_LANGUAGE` as stored; `""` follows the system locale. */
    val languageTag = mutableStateOf("")

    private var prefs: SharedPreferences? = null
    private var languageApplied = false

    /** `reg.exe` is a process launch: never do it on the frame the UI needs. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + com.openminis.desktop.system.CrashHandler.handler("appearance"),
    )

    /** The preference keys that change what the window looks like. */
    private val watched = setOf(KEY_THEME_MODE, KEY_FONT_APP_BASE, KEY_LANGUAGE)

    /**
     * Reads the stored appearance once and subscribes to changes. Called from
     * `main()` before the first frame, with the same Context the settings screen
     * writes through, so the listener sees those writes (`SharedPreferences`
     * instances are per name process-wide — see `android.content.Context`).
     */
    fun install(context: Context) {
        if (prefs != null) return
        val store = getAppearancePrefs(context)
        prefs = store
        apply(store)
        store.registerOnSharedPreferenceChangeListener { _, key ->
            // `key` is null when the store was cleared wholesale.
            val changed = key
            if (changed == null || watched.contains(changed)) apply(store)
        }
    }

    private fun apply(store: SharedPreferences) {
        runCatching {
            val mode = store.getInt(KEY_THEME_MODE, 0)
            themeMode.value = mode
            darkTheme.value = when (mode) {
                1 -> false
                2 -> true
                // System: the query is `reg.exe`, i.e. a child process that can
                // take 1.5 s (and 5 s on a machine where even that is blocked).
                // v0.8.2 ran it inline, inside `main()` → the window appeared
                // seconds late or not at all. Keep the last known value now and
                // let the answer arrive later; nothing else waits for it.
                else -> {
                    refreshSystemTheme(force = true)
                    darkTheme.value
                }
            }
            fontScale.value = fontScaleForLevel(store.getInt(KEY_FONT_APP_BASE, 0))

            val tag = store.getString(KEY_LANGUAGE, "") ?: ""
            if (tag != languageTag.value || !languageApplied) {
                languageTag.value = tag
                languageApplied = true
                Strings.setLanguage(tag)
            }
        }.onFailure {
            android.util.Log.w("DesktopAppearance", "could not read the appearance prefs: ${it.message}")
        }
    }

    /**
     * Re-reads Windows' light/dark preference when the theme follows the system.
     * Called when the window regains focus, on a ~30 s timer (`Main.kt`) and once
     * from [install] — always on [Dispatchers.IO]: the query spawns `reg.exe`.
     * [WindowsTheme] coalesces the queries, so calling it often is cheap.
     */
    fun refreshSystemTheme(force: Boolean = false) {
        if (themeMode.value != 0) return
        scope.launch {
            if (force) WindowsTheme.invalidateCache()
            val dark = WindowsTheme.appsUseDark()
            if (dark != darkTheme.value) darkTheme.value = dark
        }
    }
}

/**
 * Windows' "Choose your default app mode" — the only place the desktop can learn
 * what the OS theme is.
 *
 * `reg.exe query HKCU\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize
 * /v AppsUseLightTheme` answers `AppsUseLightTheme  REG_DWORD  0x1` (light) or
 * `0x0` (dark). The query is:
 *
 *  - cached for [COALESCE_MS], so a focus storm or a 30 s timer cannot spawn a
 *    process per frame;
 *  - bounded by [TIMEOUT_MS] and killed past it — a hung `reg.exe` must not hang
 *    the app;
 *  - piped (never inherited), which is what keeps a console window from flashing
 *    up: the child is created with its stdio redirected to pipes;
 *  - dark on any doubt (not Windows, no key, unparsable output), because dark is
 *    what this port shipped before it could read the setting at all.
 */
internal object WindowsTheme {

    private const val KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize"
    private const val VALUE = "AppsUseLightTheme"
    private const val COALESCE_MS = 2_000L
    private const val TIMEOUT_MS = 1_500L

    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    @Volatile
    private var cachedDark = true

    @Volatile
    private var lastQueryAt = 0L

    private val pattern = Regex("$VALUE\\s+REG_DWORD\\s+0x([0-9a-fA-F]+)")

    fun appsUseDark(): Boolean {
        if (!isWindows) return true
        val now = System.currentTimeMillis()
        if (now - lastQueryAt < COALESCE_MS) return cachedDark
        lastQueryAt = now
        cachedDark = query()
        return cachedDark
    }

    /**
     * Drops the coalescing window so the next [appsUseDark] really queries the
     * registry. Used once by [DesktopAppearance.install]: the first read after a
     * launch must not be answered from a cache left by a previous window state.
     */
    fun invalidateCache() {
        lastQueryAt = 0L
    }

    private fun query(): Boolean = runCatching {
        val process = ProcessBuilder("reg.exe", "query", KEY, "/v", VALUE)
            .redirectErrorStream(true)
            .start()
        try {
            if (!process.waitFor(TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                android.util.Log.w("WindowsTheme", "reg.exe query timed out after ${TIMEOUT_MS}ms")
                return@runCatching true
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val light = pattern.find(output)?.groupValues?.get(1)?.toIntOrNull(16)
            if (light == null) {
                android.util.Log.d("WindowsTheme", "AppsUseLightTheme not found in: ${output.take(120)}")
                true
            } else {
                // 1 = apps use the LIGHT theme, 0 = dark.
                light == 0
            }
        } finally {
            runCatching { process.destroy() }
        }
    }.getOrDefault(true)
}
