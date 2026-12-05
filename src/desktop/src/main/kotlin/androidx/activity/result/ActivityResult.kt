package androidx.activity.result

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts

/**
 * `androidx.activity.result.*` on the desktop.
 *
 * The launcher plumbing is real; the pickers behind the contracts are not (see
 * `androidx.activity.result.contract.ActivityResultContracts`). [ActivityResult]
 * carries the two fields upstream reads for
 * `registerForActivityResult(StartActivityForResult())`.
 */
class ActivityResult(val resultCode: Int, val data: Intent?) {

    companion object {
        const val RESULT_OK = -1
        const val RESULT_CANCELED = 0
    }
}

/** `androidx.activity.result.ActivityResultLauncher`. */
fun interface ActivityResultLauncher<I> {
    fun launch(input: I)

    fun unregister() {
        // Nothing to unregister: the desktop launcher holds no registry entry.
    }
}

/**
 * `androidx.activity.result.PickVisualMediaRequest` — just the media type.
 * The desktop has no photo picker, so it only travels to the contract, which
 * answers with an empty result.
 */
class PickVisualMediaRequest(
    val mediaType: ActivityResultContracts.PickVisualMedia.VisualMediaType,
)
