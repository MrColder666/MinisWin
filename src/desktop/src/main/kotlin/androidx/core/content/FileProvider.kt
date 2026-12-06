package androidx.core.content

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * `androidx.core.content.FileProvider` on the desktop.
 *
 * There is no content-provider registry, so [getUriForFile] hands back a `file:`
 * URI — but a **valid** one (v0.8.6, audit C P1-9).
 *
 * The 0.8.5 body was:
 * ```
 * Uri.parse("file://$authority" + file.absolutePath.replace('\\', '/'))
 * ```
 * which produced `file://com.openminis.app.fileproviderC:/Users/John Smith/中文 文件.png`:
 * the authority was glued onto the drive letter and nothing was percent-encoded.
 * `java.net.URI` cannot parse a space, `Uri.parse` read `scheme = "C"`, and
 * `ContentResolver.openInputStream` threw — sharing, export and backup delivery
 * of any file in a path with a space or a Chinese character all failed.
 *
 * [Uri.fromFile] is the correct answer: it goes through `File.toURI()`, which
 * percent-encodes every non-ASCII byte and every space, and yields
 * `file:/C:/Users/John%20Smith/%E4%B8%AD%E6%96%87%20%E6%96%87%E4%BB%B6.png`.
 * See [android.net.FileUriPaths] for the resolution side and the round-trip
 * sanity check.
 */
class FileProvider {

    companion object {
        @JvmStatic
        fun getUriForFile(context: Context, authority: String, file: File): Uri =
            // `authority` is ignored on purpose: there is nothing to register it
            // with here, and putting it in a file: URI is what broke parsing.
            Uri.fromFile(file)
    }
}
