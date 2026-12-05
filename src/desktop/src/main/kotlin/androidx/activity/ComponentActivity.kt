package androidx.activity

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable

/**
 * `androidx.activity.ComponentActivity` on the desktop.
 *
 * Upstream's `ComponentActivity` adds three things to `Activity`: a Compose
 * content root, the activity-result registry, and the back-pressed dispatcher.
 * The desktop keeps all three shapes:
 *
 *  - [registerForActivityResult] hands back a launcher that runs the contract's
 *    desktop behaviour (see `ActivityResultContracts`),
 *  - [composeContent] stores the root composable for the desktop window layer to
 *    render (see `androidx.activity.compose.setContent` and [DesktopComposeHost]),
 *  - [onBackPressedDispatcher] accepts callbacks that the desktop never fires —
 *    there is no system back gesture on Windows.
 *
 * Lifecycle overrides (`onCreate`, `onNewIntent`, `attachBaseContext`) are
 * inherited from `android.app.Activity` rather than re-declared here, so the
 * desktop Activity shim keeps ownership of those signatures.
 */
open class ComponentActivity : android.app.Activity() {

    /** AndroidX's `OnBackPressedDispatcher`; callbacks register and never fire. */
    val onBackPressedDispatcher: OnBackPressedDispatcher = OnBackPressedDispatcher()

    /** The root composable the platform layer should render, if any. */
    var composeContent: (@Composable () -> Unit)? = null
        private set

    /**
     * Registers [callback] against [contract]. Unlike Android there is no
     * `STARTED` gate and no registry round-trip: the returned launcher resolves
     * synchronously on the calling thread.
     */
    fun <I, O> registerForActivityResult(
        contract: ActivityResultContract<I, O>,
        callback: (O) -> Unit,
    ): ActivityResultLauncher<I> = ActivityResultLauncher { input ->
        contract.launchDesktop(input, callback)
    }

    /** Called by `androidx.activity.compose.setContent`. */
    internal fun attachComposeContent(content: @Composable () -> Unit) {
        composeContent = content
        DesktopComposeHost.install(content)
    }
}

/**
 * Where a [ComponentActivity]'s root composable goes.
 *
 * Nothing in the port draws a window from an Activity — the desktop entry point
 * owns the frame — so this is the seam: an entry point installs a renderer once
 * and every `setContent {}` in upstream code reaches it. Without a renderer the
 * composable is simply kept on the activity.
 */
object DesktopComposeHost {

    @Volatile
    var renderer: ((@Composable () -> Unit) -> Unit)? = null

    internal fun install(content: @Composable () -> Unit) {
        renderer?.invoke(content)
    }
}

/** `androidx.activity.OnBackPressedCallback`. */
abstract class OnBackPressedCallback(enabled: Boolean = true) {

    private var enabledState: Boolean = enabled

    val isEnabled: Boolean get() = enabledState

    abstract fun handleOnBackPressed()

    fun setEnabled(enabled: Boolean) {
        enabledState = enabled
    }

    fun remove() {
        // The dispatcher never invokes it; nothing to unregister.
    }
}

/** `androidx.activity.OnBackPressedDispatcher`. */
class OnBackPressedDispatcher {

    private val callbacks = mutableListOf<OnBackPressedCallback>()

    fun addCallback(onBackPressedCallback: OnBackPressedCallback) {
        callbacks += onBackPressedCallback
    }

    fun addCallback(owner: Any?, onBackPressedCallback: OnBackPressedCallback) {
        callbacks += onBackPressedCallback
    }

    fun removeCallback(onBackPressedCallback: OnBackPressedCallback) {
        callbacks -= onBackPressedCallback
    }

    fun hasEnabledCallbacks(): Boolean = callbacks.any { it.isEnabled }

    /** Last-registered enabled callback wins, as on Android. */
    fun onBackPressed() {
        callbacks.lastOrNull { it.isEnabled }?.handleOnBackPressed()
    }
}
