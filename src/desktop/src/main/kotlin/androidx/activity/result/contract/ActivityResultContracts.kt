package androidx.activity.result.contract

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.result.ActivityResult
import androidx.activity.result.PickVisualMediaRequest

/**
 * `androidx.activity.result.contract.ActivityResultContract` on the desktop.
 *
 * A contract's job on Android is to turn an input into an `Intent` and the
 * returned `Intent` back into an output. Neither half exists here, so the
 * desktop contract collapses both into [launchDesktop]: it produces the output
 * directly (usually "nothing was picked") and hands it to the callback. Pruning
 * the Android shape is deliberate — no upstream file calls `createIntent` or
 * `parseResult`, and keeping them would only invite code that cannot work.
 */
abstract class ActivityResultContract<I, O> {
    abstract fun launchDesktop(input: I, onResult: (O) -> Unit)
}

/**
 * The file-dialog seam for the desktop pickers.
 *
 * Every contract below answers "cancelled" by default, which is exactly what the
 * upstream screens handle (they all null-check the result and return). A desktop
 * implementation that wants real pickers installs [handler] once at startup —
 * a Win32 `IFileOpenDialog`, an AWT `FileDialog`, whatever — and every
 * `rememberLauncherForActivityResult` in the app starts returning real files.
 * Nothing else has to change.
 */
object DesktopFilePickers {

    /** What the caller wants; mirrors the SAF / photo-picker intent behind it. */
    enum class Kind { OPEN_FILE, OPEN_FILES, SAVE_FILE, OPEN_DIRECTORY, PICK_MEDIA }

    class Request(
        val kind: Kind,
        /** MIME types from the contract's input; empty means any. */
        val mimeTypes: List<String>,
        /** `CreateDocument`'s suggested file name, else null. */
        val suggestedName: String?,
        /** `PickMultipleVisualMedia`'s cap, else 0 for "no cap". */
        val maxItems: Int,
    )

    /**
     * Returns the chosen files (empty = cancelled) or null when no picker is
     * installed, in which case the contract answers cancelled.
     */
    @Volatile
    var handler: ((Request) -> List<java.io.File>?)? = null

    internal fun pick(request: Request): List<java.io.File>? = try {
        handler?.invoke(request)
    } catch (t: Throwable) {
        Log.w("DesktopFilePickers", "picker failed: ${t.javaClass.simpleName}: ${t.message}")
        null
    }

    internal fun toUris(files: List<java.io.File>?): List<Uri> =
        files.orEmpty().map { Uri.fromFile(it) }
}

/**
 * `androidx.activity.result.contract.ActivityResultContracts`.
 *
 * Every contract keeps the Android type parameters exactly (`Array<String>` in,
 * `Uri?` out, and so on) so the upstream call sites — including their explicit
 * lambda parameter types and `return@rememberLauncherForActivityResult` labels —
 * compile untouched.
 */
object ActivityResultContracts {

    class StartActivityForResult : ActivityResultContract<Intent, ActivityResult>() {
        override fun launchDesktop(input: Intent, onResult: (ActivityResult) -> Unit) {
            // Nothing was launched, so the caller gets its "user backed out"
            // branch and can clean up whatever state it parked for the result.
            onResult(ActivityResult(ActivityResult.RESULT_CANCELED, null))
        }
    }

    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun launchDesktop(input: String, onResult: (Boolean) -> Unit) {
            // Permissions are always granted on the desktop (see ContextCompat).
            onResult(true)
        }
    }

    class RequestMultiplePermissions :
        ActivityResultContract<Array<String>, Map<String, Boolean>>() {
        override fun launchDesktop(
            input: Array<String>,
            onResult: (Map<String, Boolean>) -> Unit,
        ) {
            onResult(input.associateWith { true })
        }
    }

    class GetContent : ActivityResultContract<String, Uri?>() {
        override fun launchDesktop(input: String, onResult: (Uri?) -> Unit) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.OPEN_FILE,
                    listOf(input),
                    null,
                    1,
                ),
            )
            onResult(DesktopFilePickers.toUris(files).firstOrNull())
        }
    }

    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun launchDesktop(input: Array<String>, onResult: (Uri?) -> Unit) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.OPEN_FILES,
                    input.toList(),
                    null,
                    1,
                ),
            )
            onResult(DesktopFilePickers.toUris(files).firstOrNull())
        }
    }

    class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>() {
        override fun launchDesktop(input: Array<String>, onResult: (List<Uri>) -> Unit) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.OPEN_FILES,
                    input.toList(),
                    null,
                    0,
                ),
            )
            onResult(DesktopFilePickers.toUris(files))
        }
    }

    class CreateDocument(private val mimeType: String) :
        ActivityResultContract<String, Uri?>() {
        override fun launchDesktop(input: String, onResult: (Uri?) -> Unit) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.SAVE_FILE,
                    listOf(mimeType),
                    input,
                    1,
                ),
            )
            onResult(DesktopFilePickers.toUris(files).firstOrNull())
        }
    }

    class OpenDocumentTree : ActivityResultContract<Uri?, Uri?>() {
        override fun launchDesktop(input: Uri?, onResult: (Uri?) -> Unit) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.OPEN_DIRECTORY,
                    emptyList(),
                    null,
                    1,
                ),
            )
            onResult(DesktopFilePickers.toUris(files).firstOrNull())
        }
    }

    class TakePicture : ActivityResultContract<Uri, Boolean>() {
        override fun launchDesktop(input: Uri, onResult: (Boolean) -> Unit) {
            onResult(false)
        }
    }

    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() {

        interface VisualMediaType

        object ImageOnly : VisualMediaType
        object VideoOnly : VisualMediaType
        object ImageAndVideo : VisualMediaType

        override fun launchDesktop(input: PickVisualMediaRequest, onResult: (Uri?) -> Unit) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.PICK_MEDIA,
                    mediaMimeTypes(input.mediaType),
                    null,
                    1,
                ),
            )
            onResult(DesktopFilePickers.toUris(files).firstOrNull())
        }
    }

    class PickMultipleVisualMedia(private val maxItems: Int = Int.MAX_VALUE) :
        ActivityResultContract<PickVisualMediaRequest, List<Uri>>() {
        override fun launchDesktop(
            input: PickVisualMediaRequest,
            onResult: (List<Uri>) -> Unit,
        ) {
            val files = DesktopFilePickers.pick(
                DesktopFilePickers.Request(
                    DesktopFilePickers.Kind.PICK_MEDIA,
                    mediaMimeTypes(input.mediaType),
                    null,
                    maxItems,
                ),
            )
            onResult(DesktopFilePickers.toUris(files).take(maxItems))
        }
    }

}

private fun mediaMimeTypes(type: ActivityResultContracts.PickVisualMedia.VisualMediaType): List<String> =
    when (type) {
        ActivityResultContracts.PickVisualMedia.ImageOnly -> listOf("image/*")
        ActivityResultContracts.PickVisualMedia.VideoOnly -> listOf("video/*")
        else -> listOf("image/*", "video/*")
    }
