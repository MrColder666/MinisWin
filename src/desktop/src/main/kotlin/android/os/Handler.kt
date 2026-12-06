package android.os

/**
 * `Handler` / `Looper` on the desktop: a single background thread with a queue.
 * Upstream posts delayed work (debounces, timeouts) through these; the timing
 * semantics are what matter, not the thread identity.
 *
 * Until v0.8.4 the removal half of the API was a lie: `removeCallbacks`,
 * `removeMessages` and `removeCallbacksAndMessages` did nothing and `hasMessages`
 * always answered false. A cancelled timeout therefore still ran — a speech
 * auto-stop firing after the user had already released the mic, a read-aloud
 * audio-focus release running twice — and any code guarding on `hasMessages(what)`
 * never took its "already posted" branch.
 *
 * Every post is now tracked, keyed by the `Runnable`, the message `what` and the
 * token, and removal cancels the scheduled `Future` *and* marks the entry so a task
 * the pool has already picked up still does nothing. [hasMessages] answers from the
 * same bookkeeping.
 */
class Handler(private val looper: Looper = Looper.getMainLooper()) {

    constructor(callback: Callback) : this() { this.callback = callback }

    interface Callback { fun handleMessage(msg: Message): Boolean }

    private var callback: Callback? = null

    /** In-flight work for this handler; every access is synchronized on the list. */
    private val pending = mutableListOf<Pending>()

    private class Pending(
        val token: Any?,
        val what: Int?,
        val runnable: Runnable?,
    ) {
        @Volatile var cancelled = false
        @Volatile var future: java.util.concurrent.Future<*>? = null
    }

    fun post(r: Runnable): Boolean = postDelayed(r, 0)

    fun postDelayed(r: Runnable, delayMillis: Long): Boolean =
        track(token = r, what = null, runnable = r, delayMillis = delayMillis) { r.run() }

    fun postAtTime(r: Runnable, uptimeMillis: Long): Boolean =
        postDelayed(r, (uptimeMillis - SystemClock.uptimeMillis()).coerceAtLeast(0))

    fun removeCallbacks(r: Runnable) = removeWhere { it.runnable === r }

    fun removeCallbacks(r: Runnable, token: Any?) = removeCallbacks(r)

    fun removeCallbacksAndMessages(token: Any?) = removeWhere { token == null || it.token === token }

    fun sendEmptyMessage(what: Int): Boolean = sendMessageDelayed(Message.obtain(this, what), 0)

    fun sendEmptyMessageDelayed(what: Int, delayMillis: Long): Boolean =
        sendMessageDelayed(Message.obtain(this, what), delayMillis)

    fun sendMessage(msg: Message): Boolean = sendMessageDelayed(msg, 0)

    fun sendMessageDelayed(msg: Message, delayMillis: Long): Boolean {
        val cb = callback ?: return false
        return track(token = msg, what = msg.what, runnable = null, delayMillis = delayMillis) {
            runCatching { cb.handleMessage(msg) }
        }
    }

    fun sendMessageAtTime(msg: Message, uptimeMillis: Long): Boolean =
        sendMessageDelayed(msg, (uptimeMillis - SystemClock.uptimeMillis()).coerceAtLeast(0))

    /**
     * True while a message with this `what` is still queued — the check upstream's
     * debounces and the speech auto-stop rely on.
     */
    fun hasMessages(what: Int): Boolean = synchronized(pending) {
        pending.any { it.what == what && !it.cancelled }
    }

    fun hasMessages(what: Int, obj: Any?): Boolean = hasMessages(what)

    fun removeMessages(what: Int) = removeWhere { it.what == what }

    fun removeMessages(what: Int, obj: Any?) = removeMessages(what)

    /** Android's `removeCallbacksAndMessages(null)`: drops everything this handler queued. */
    fun removeAll() = removeCallbacksAndMessages(null)

    private fun removeWhere(predicate: (Pending) -> Boolean) {
        val doomed = synchronized(pending) {
            val matching = pending.filter(predicate)
            pending.removeAll { item -> matching.any { it === item } }
            matching
        }
        doomed.forEach { item ->
            item.cancelled = true
            item.future?.cancel(false)
        }
    }

    private fun track(
        token: Any?,
        what: Int?,
        runnable: Runnable?,
        delayMillis: Long,
        action: Runnable,
    ): Boolean {
        val item = Pending(token, what, runnable)
        item.future = looper.schedule({
            // Cancellation is re-checked here: the pool may already have dequeued
            // the task when removeX() ran, and a cancelled timeout must not fire.
            val skip = synchronized(pending) {
                pending.removeAll { it === item }
                item.cancelled
            }
            if (!skip) action.run()
        }, delayMillis)
        synchronized(pending) { pending += item }
        return true
    }
}

/**
 * A serial queue that hands back the scheduled `Future` so the owning [Handler] can
 * cancel it. [remove] and [clear] drop everything still queued.
 */
class Looper private constructor(private val executor: java.util.concurrent.ScheduledThreadPoolExecutor) {

    private val tasks = java.util.Collections.synchronizedMap(
        java.util.LinkedHashMap<java.util.concurrent.Future<*>, Runnable>(),
    )

    fun post(r: Runnable, delayMillis: Long): Boolean {
        schedule(r, delayMillis)
        return true
    }

    internal fun schedule(r: Runnable, delayMillis: Long): java.util.concurrent.Future<*> {
        val future = executor.schedule(
            { runCatching { r.run() } },
            delayMillis,
            java.util.concurrent.TimeUnit.MILLISECONDS,
        )
        tasks[future] = r
        // The executor's own removeOnCancelPolicy drops cancelled entries; keeping
        // the map bounded matters more than the bookkeeping itself.
        if (tasks.size > 512) tasks.keys.removeAll { it.isDone || it.isCancelled }
        return future
    }

    fun remove(r: Runnable) {
        val victims = tasks.entries.filter { it.value === r }.map { it.key }
        victims.forEach {
            it.cancel(false)
            tasks.remove(it)
        }
    }

    fun clear() {
        tasks.keys.forEach { it.cancel(false) }
        tasks.clear()
        executor.queue.clear()
    }

    /**
     * The thread that owns this looper **as a UI thread**, registered explicitly
     * (audit C P2-19).
     *
     * It used to be `Thread.currentThread()` captured at construction, i.e.
     * whichever thread happened to *touch* the main looper first. On the desktop
     * that is usually a worker — the first tool call, the first notifier source —
     * so `isCurrentThread` answered "no" for the real UI thread and "yes" for an
     * arbitrary background one, and upstream code that guards on it (`markdown`
     * deciding whether it may touch a View, `HangDetector` dumping the UI stack)
     * made the wrong decision in both directions.
     *
     * `Main.kt` now calls [registerUiThread] on the AWT event dispatch thread
     * before anything else can look. Until it does, the answer falls back to AWT's
     * own question — `SwingUtilities.isEventDispatchThread()` — which is correct
     * on this platform even unregistered.
     */
    @Volatile
    private var threadRef: Thread? = null

    /** Called on the UI thread at startup; also settable again after a restart. */
    fun registerUiThread(thread: Thread = Thread.currentThread()) {
        threadRef = thread
        runCatching {
            com.openminis.app.logging.AppLogger.info("android.os.Looper", "UI thread registered as '${thread.name}'")
        }
    }

    /**
     * `Looper.getThread()` / `Looper.isCurrentThread()`. Upstream reads both as
     * properties (HangDetector dumps the main thread's stack, markdown asks whether
     * it is on it); a `val` and a `getX()` function would clash on the JVM, so the
     * getters carry distinct JVM names.
     */
    @get:JvmName("looperThread")
    val thread: Thread get() = threadRef ?: Thread.currentThread()

    @get:JvmName("looperIsCurrentThread")
    val isCurrentThread: Boolean
        get() = threadRef?.let { Thread.currentThread() === it }
            ?: javax.swing.SwingUtilities.isEventDispatchThread()

    companion object {
        private val main by lazy {
            Looper(java.util.concurrent.ScheduledThreadPoolExecutor(1).apply {
                removeOnCancelPolicy = true
                threadFactory = ThreadFactory("minis-looper")
            })
        }

        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = main
        @JvmStatic fun prepare() {}
        @JvmStatic fun loop() {}

        /**
         * Registers the current thread as the app's UI thread. `main()` posts this
         * to the AWT event dispatch thread before the first frame, so every later
         * `Looper.getMainLooper().isCurrentThread` is answered about the thread
         * that really draws the UI.
         */
        @JvmStatic
        fun registerUiThread() {
            getMainLooper().registerUiThread(Thread.currentThread())
        }
    }

    private class ThreadFactory(private val name: String) : java.util.concurrent.ThreadFactory {
        private var n = 0
        override fun newThread(r: Runnable): Thread = Thread(r, "$name-${n++}").apply { isDaemon = true }
    }
}

class Message {
    var what: Int = 0
    var arg1: Int = 0
    var arg2: Int = 0
    var obj: Any? = null
    var handler: Handler? = null

    fun sendToTarget() { handler?.sendMessage(this) }

    companion object {
        @JvmStatic fun obtain(h: Handler?, what: Int): Message = Message().apply { handler = h; this.what = what }
        @JvmStatic fun obtain(): Message = Message()
    }
}

/** `android.os.SystemClock`: monotonic milliseconds and realtime. */
object SystemClock {
    @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun currentThreadTimeMillis(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun sleep(ms: Long) = Thread.sleep(ms)
}
