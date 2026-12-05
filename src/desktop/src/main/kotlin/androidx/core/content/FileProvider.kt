package androidx.core.content

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * `androidx.core.content.FileProvider` on the desktop.
 *
 * There is no content-provider registry, so [getUriForFile] hands back a plain
 * `file://` URI rooted at the same authority the caller asked for
 * (`file://<authority>/<absolute path>`). Upstream only ever uses the result to
 * hand a path to a share / open flow, and every consumer on the desktop reads
 * the path back out of the URI, so nothing is lost.
 */
class FileProvider {

    companion object {
        @JvmStatic
        fun getUriForFile(context: Context, authority: String, file: File): Uri =
            Uri.parse("file://$authority${file.absolutePath.replace('\\', '/')}")
    }
}
