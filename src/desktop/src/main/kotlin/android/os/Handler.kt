package android.os

/**
 * `Handler` / `Looper` on the desktop: a single background thread with a queue.
 * Upstream posts delayed work (debounces, timeouts) through these; the timing
 * semantics are what matter, not the thread identity.
 */
class Handler(private val looper: Looper = Looper.getMainLooper()) {

    constructor(callback: Callback) : this() { this.callback = callback }

    interface Callback { fun handleMessage(msg: Message): Boolean }

    private var callback: Callback? = null

    fun post(r: Runnable): Boolean = looper.post(r, 0)
    fun postDelayed(r: Runnable, delayMillis: Long): Boolean = looper.post(r, delayMillis)
    fun removeCallbacks(r: Runnable) = looper.remove(r)
    fun removeCallbacksAndMessages(token: Any?) = looper.clear()
    fun sendEmptyMessage(what: Int): Boolean = sendMessageDelayed(Message.obtain(this, what), 0)
    fun sendEmptyMessageDelayed(what: Int, delayMillis: Long): Boolean = sendMessageDelayed(Message.obtain(this, what), delayMillis)
    fun sendMessage(msg: Message): Boolean = sendMessageDelayed(msg, 0)

    fun sendMessageDelayed(msg: Message, delayMillis: Long): Boolean {
        val cb = callback ?: return false
        return looper.post({ cb.handleMessage(msg) }, delayMillis)
    }

    fun hasMessages(what: Int): Boolean = false
    fun removeMessages(what: Int) {}
}

class Looper private constructor(private val executor: java.util.concurrent.ScheduledThreadPoolExecutor) {

    fun post(r: Runnable, delayMillis: Long): Boolean {
        executor.schedule({ runCatching { r.run() } }, delayMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
        return true
    }

    private val threadRef: Thread = Thread.currentThread()

    /**
     * `Looper.getThread()` / `Looper.isCurrentThread()`. Upstream reads both as
     * properties (HangDetector dumps the main thread's stack, markdown asks whether
     * it is on it); a `val` and a `getX()` function would clash on the JVM, so the
     * getters carry distinct JVM names.
     */
    @get:JvmName("looperThread")
    val thread: Thread get() = threadRef

    @get:JvmName("looperIsCurrentThread")
    val isCurrentThread: Boolean get() = Thread.currentThread() === threadRef

    fun remove(r: Runnable) {}
    fun clear() {}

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
