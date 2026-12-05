package com.openminis.app.sandbox.offload

import android.util.Log
import com.openminis.app.browser.BrowserTabPool
import java.util.concurrent.ConcurrentHashMap

/**
 * Browser pools owned by a shell-invoked `minis-browser-use` run.
 *
 * Upstream keeps one fallback [BrowserTabPool] per chat session for the case
 * where no live chat view model exists, and drops it when the session is
 * deleted. The desktop build has the same need, but nothing creates such a
 * pool yet (the CLI path is not ported), so the map stays empty and [release]
 * is a no-op that still does the right thing if a pool ever appears.
 */
object BrowserCliPools {

    private const val TAG = "BrowserCliPools"

    private val fallbackPools = ConcurrentHashMap<String, BrowserTabPool>()

    /** The pool a CLI run may use for [sessionId], created on first use. */
    fun poolFor(sessionId: String, create: () -> BrowserTabPool): BrowserTabPool =
        fallbackPools.getOrPut(sessionId) { create() }

    /** Drop a deleted session's CLI pool and its tabs. */
    fun release(sessionId: String) {
        val pool = fallbackPools.remove(sessionId) ?: return
        pool.destroyAllTabs()
        Log.i(TAG, "released CLI browser pool for session ${sessionId.take(8)}")
    }
}
