package androidx.lifecycle

/**
 * `ProcessLifecycleOwner` on the desktop. The multiplatform lifecycle runtime
 * has no process-wide owner, so the desktop build exposes one whose lifecycle
 * is permanently STARTED — the window is up for as long as the app runs.
 */
object ProcessLifecycleOwner {

    private val owner = object : LifecycleOwner {
        override val lifecycle: Lifecycle = LifecycleRegistry(this)
    }

    @JvmStatic
    fun get(): LifecycleOwner {
        (owner.lifecycle as? LifecycleRegistry)?.currentState = Lifecycle.State.RESUMED
        return owner
    }
}
