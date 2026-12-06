package com.openminis.app.browser

import android.content.Context
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/** One visited page, as the browser history sheet lists it. */
data class BrowserHistoryEntry(
    val url: String,
    val title: String,
    val visitedAt: Long = System.currentTimeMillis(),
)

/**
 * Desktop counterpart of upstream `browser/BrowserHistoryStore`.
 *
 * Same singleton shape as Android's SharedPreferences log, same read API
 * (`search`, `all`, `record`, `remove`, `clear`) so `BrowserHistorySheet` and
 * `BrowserSheet` compile and behave unchanged — but it is filled from a real
 * source: `CefRuntime`'s load handler records every committed http/https
 * navigation (see `CefRuntime.wireEvents`), and the log is persisted to
 * `%LOCALAPPDATA%\Minis\browser\history.json` so it survives a restart.
 *
 * Recording is deliberately forgiving: a crash inside history must never take
 * a page load with it, so every I/O path is guarded and a failure only logs.
 */
class BrowserHistoryStore private constructor(private val context: Context?) {

    companion object {
        private const val TAG = "BrowserHistory"
        private const val DEFAULT_KEY = "minis"
        private const val FILENAME = "history.json"
        private const val LIMIT = 500

        private val instances = ConcurrentHashMap<String, BrowserHistoryStore>()

        /** The one store, whatever context a caller happens to hold. */
        @JvmStatic
        fun getInstance(context: Context): BrowserHistoryStore = shared()

        /**
         * The store without a `Context`: `CefRuntime`'s load handler has none,
         * and a per-context instance would mean the browser recorded into a
         * different list than the sheet reads from.
         */
        @JvmStatic
        fun shared(): BrowserHistoryStore =
            instances.getOrPut(DEFAULT_KEY) { BrowserHistoryStore(null) }
    }

    private val entries = ArrayDeque<BrowserHistoryEntry>()
    private val lock = Any()

    // A getter (v0.9.0, P2-3): the browser root is not final until the data
    // directory probe is done, and this instance can be created before that.
    private val file: Path get() = AppPaths.browser.resolve(FILENAME)

    init {
        load()
    }

    /** Records a committed navigation; the newest visit of a URL wins the top slot. */
    fun record(url: String, title: String? = null) {
        if (url.isBlank()) return
        val clean = url.trim()
        synchronized(lock) {
            entries.removeAll { it.url == clean }
            entries.addFirst(
                BrowserHistoryEntry(
                    url = clean,
                    title = title?.takeIf { it.isNotBlank() } ?: clean,
                ),
            )
            while (entries.size > LIMIT) entries.removeLast()
        }
        save()
    }

    /**
     * Fills in (or replaces) the title of a URL that is already in the log.
     *
     * Chromium reports `onLoadEnd` before `onTitleChange`, so the entry is
     * created with the URL as its label and named a moment later. Deliberately
     * does not reorder: the visit's position is the navigation's, not the
     * title's.
     */
    fun recordTitle(url: String, title: String) {
        if (url.isBlank() || title.isBlank()) return
        var changed = false
        synchronized(lock) {
            val index = entries.indexOfFirst { it.url == url }
            if (index >= 0 && entries[index].title != title) {
                val previous = entries[index]
                entries[index] = previous.copy(title = title)
                changed = true
            }
        }
        if (changed) save()
    }

    fun all(): List<BrowserHistoryEntry> = synchronized(lock) { entries.toList() }

    fun search(query: String): List<BrowserHistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return all()
        return all().filter {
            it.url.contains(q, ignoreCase = true) || it.title.contains(q, ignoreCase = true)
        }
    }

    fun remove(entry: BrowserHistoryEntry) {
        synchronized(lock) { entries.removeAll { it.url == entry.url } }
        save()
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
        save()
    }

    // ------------------------------------------------------------------ storage

    private fun save() {
        val snapshot = all()
        runCatching {
            Files.createDirectories(file.parent)
            val array = JSONArray()
            for (entry in snapshot) {
                array.put(
                    JSONObject()
                        .put("url", entry.url)
                        .put("title", entry.title)
                        .put("visitedAt", entry.visitedAt),
                )
            }
            Files.write(file, array.toString().toByteArray())
        }.onFailure {
            AppLogger.warning(TAG, "could not persist history: ${it.message}")
        }
    }

    private fun load() {
        if (!runCatching { Files.isRegularFile(file) }.getOrDefault(false)) return
        runCatching {
            val array = JSONArray(String(Files.readAllBytes(file)))
            synchronized(lock) {
                entries.clear()
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url")
                    if (url.isBlank()) continue
                    entries.addLast(
                        BrowserHistoryEntry(
                            url = url,
                            title = obj.optString("title").ifBlank { url },
                            visitedAt = obj.optLong("visitedAt", 0L),
                        ),
                    )
                }
                while (entries.size > LIMIT) entries.removeLast()
            }
        }.onFailure {
            AppLogger.warning(TAG, "could not read history: ${it.message}")
        }
    }
}
