package androidx.activity.compose

import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * `androidx.activity.compose.*` on the desktop.
 *
 * [setContent] stores the root composable on the activity and forwards it to
 * `DesktopComposeHost`, which the desktop entry point uses to draw the window.
 * [rememberLauncherForActivityResult] is the real thing — it wraps the contract
 * in an [ActivityResultLauncher] whose result callback resolves through
 * `rememberUpdatedState`, so a stale lambda can never receive the result.
 * [BackHandler] registers a back callback that Windows has no gesture for.
 */
fun ComponentActivity.setContent(content: @Composable () -> Unit) {
    attachComposeContent(content)
}

/**
 * `androidx.activity.compose.rememberLauncherForActivityResult`.
 *
 * The launcher is created once and kept across recompositions; both the
 * contract and the result callback are read through `rememberUpdatedState` so
 * the latest lambda always runs (this is what makes
 * `return@rememberLauncherForActivityResult` behave as on Android).
 */
@Composable
fun <I, O> rememberLauncherForActivityResult(
    contract: ActivityResultContract<I, O>,
    onResult: (O) -> Unit,
): ActivityResultLauncher<I> {
    val currentContract = rememberUpdatedState(contract)
    val currentOnResult = rememberUpdatedState(onResult)
    return remember {
        ActivityResultLauncher<I> { input ->
            currentContract.value.launchDesktop(input) { result ->
                currentOnResult.value(result)
            }
        }
    }
}

/**
 * `androidx.activity.compose.BackHandler`.
 *
 * A Windows window has no system back gesture, so nothing is registered: the
 * call is a no-op that keeps the signature (and the `enabled` flag it is called
 * with) so upstream screens compile unchanged. Screens that rely on back —
 * `FileBrowserScreen`, `WebPreviewFullscreenScreen` — provide their own
 * on-screen affordance, which is the only way out on a desktop anyway.
 */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    // No system back gesture on the desktop.
}
