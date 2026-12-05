package com.openminis.app.browser

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/** One visited page, as the browser history sheet lists it. */
data class BrowserHistoryEntry(
    val url: String,
    val title: String,
    val visitedAt: Long = System.currentTimeMillis(),
)

/**
 * Desktop stand-in for upstream `browser/BrowserHistoryStore` (an Android
 * SharedPreferences-backed history log). The desktop keeps the same singleton
 * shape and an in-memory ring buffer; nothing is persisted between runs.
 */
class BrowserHistoryStore private constructor(private val context: Context) {

    companion object {
        private val instances = ConcurrentHashMap<String, BrowserHistoryStore>()

        @JvmStatic
        fun getInstance(context: Context): BrowserHistoryStore =
            instances.getOrPut(context.applicationContext.packageName ?: "minis") {
                BrowserHistoryStore(context.applicationContext)
            }
    }

    private val limit = 500
    private val entries = ArrayDeque<BrowserHistoryEntry>()

    @Synchronized
    fun record(url: String, title: String? = null) {
        if (url.isBlank()) return
        entries.removeAll { it.url == url }
        entries.addFirst(BrowserHistoryEntry(url = url, title = title?.takeIf { it.isNotBlank() } ?: url))
        while (entries.size > limit) entries.removeLast()
    }

    @Synchronized
    fun all(): List<BrowserHistoryEntry> = entries.toList()

    @Synchronized
    fun search(query: String): List<BrowserHistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return all()
        return entries.filter { it.url.contains(q, ignoreCase = true) || it.title.contains(q, ignoreCase = true) }
    }

    @Synchronized
    fun remove(entry: BrowserHistoryEntry) {
        entries.removeAll { it.url == entry.url }
    }

    @Synchronized
    fun clear() = entries.clear()
}
