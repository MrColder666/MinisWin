package android.content

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Manifest-declared `BroadcastReceiver`s, as a runtime registry.
 *
 * Android knows these receivers from `AndroidManifest.xml`: the system instantiates
 * the class named in the intent's component (or in a `<receiver>` whose filter matches
 * the action) and calls `onReceive` on a background thread. The desktop build has no
 * manifest and no system broadcast bus, so nothing was registered at all — a
 * `PendingIntent.getBroadcast(...)` for an alarm fired into `Context.startActivity`
 * (a logging no-op) and the receiver it named never ran. That is why scheduled tasks
 * "registered" and never fired.
 *
 * [android.app.PendingIntent.send] now routes a broadcast to this registry, which
 * instantiates the receiver the intent names — or, when the intent carries no
 * component, every receiver registered for its action — and calls `onReceive` on a
 * dedicated worker thread (never on the alarm/UI thread: receivers upstream do real
 * work through `goAsync()`).
 *
 * The app side registers its known receivers and actions in
 * `com.openminis.app.scheduled.AlarmDispatch.install()`.
 */
object ManifestReceivers {

    private const val TAG = "ManifestReceivers"

    /** action -> receiver classes, in registration order. */
    private val byAction = ConcurrentHashMap<String, MutableList<Class<out BroadcastReceiver>>>()

    /**
     * One thread, so deliveries keep the order their alarms fired in (a fire that
     * reschedules itself must not race the next fire's task lookup).
     */
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "minis-receiver").apply { isDaemon = true }
    }

    /** Registers [receiverClass] for [action] (idempotent). */
    @JvmStatic
    fun register(action: String, receiverClass: Class<out BroadcastReceiver>) {
        val list = byAction.getOrPut(action) { java.util.Collections.synchronizedList(mutableListOf()) }
        if (!list.contains(receiverClass)) list += receiverClass
    }

    /** Every action the desktop knows a receiver for, for the diagnostics page. */
    @JvmStatic
    fun registeredActions(): Set<String> = byAction.keys.toSortedSet()

    /**
     * Delivers [intent] to its manifest receiver(s).
     *
     * @return true when at least one receiver was found (delivery itself is
     *   asynchronous, exactly like the platform's).
     */
    @JvmStatic
    fun deliver(context: Context, intent: Intent): Boolean {
        val targets = resolve(intent)
        if (targets.isEmpty()) {
            android.util.Log.w(
                TAG,
                "no receiver for action=${intent.action} component=${intent.component?.className}; " +
                    "nothing was delivered",
            )
            return false
        }
        val appContext = context.applicationContext
        targets.forEach { target ->
            executor.execute {
                try {
                    val receiver = target.getDeclaredConstructor().newInstance()
                    receiver.onReceive(appContext, intent)
                } catch (t: Throwable) {
                    android.util.Log.e(TAG, "receiver ${target.name} failed: ${t.message}", t)
                }
            }
        }
        return true
    }

    /** Delivers [intent] to exactly [receiverClass], used by `PendingIntent.getService`. */
    @JvmStatic
    fun deliverTo(context: Context, receiverClass: Class<out BroadcastReceiver>, intent: Intent) {
        val appContext = context.applicationContext
        executor.execute {
            runCatching { receiverClass.getDeclaredConstructor().newInstance().onReceive(appContext, intent) }
                .onFailure { android.util.Log.e(TAG, "receiver ${receiverClass.name} failed: ${it.message}", it) }
        }
    }

    private fun resolve(intent: Intent): List<Class<out BroadcastReceiver>> {
        val named = intent.component?.className?.let { className ->
            runCatching {
                val cls = Class.forName(className)
                if (BroadcastReceiver::class.java.isAssignableFrom(cls)) {
                    @Suppress("UNCHECKED_CAST")
                    cls as Class<out BroadcastReceiver>
                } else {
                    null
                }
            }.getOrNull()
        }
        if (named != null) return listOf(named)
        val action = intent.action ?: return emptyList()
        return synchronized(byAction) { byAction[action]?.toList().orEmpty() }
    }
}
