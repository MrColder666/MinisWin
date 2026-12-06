package android.net

import java.io.File
import java.io.FileNotFoundException

/**
 * The single place a `file:`/plain path string becomes a [File] on the desktop
 * (v0.8.6, audit C P1-9).
 *
 * ### The defect this replaces
 * `androidx.core.content.FileProvider.getUriForFile` used to build
 * `"file://" + authority + absolutePath.replace('\\','/')`, i.e.
 * `file://com.openminis.app.fileproviderC:/Users/John Smith/中文 文件.png`:
 * no percent-encoding, the authority glued onto the drive letter, and a bogus
 * authority. Consequences, in order of how they surfaced:
 *
 *  - `java.net.URI` cannot parse it (space, non-ASCII), and `Uri.parse` read the
 *    Windows drive as the **scheme** (`scheme = "C"`);
 *  - `ContentResolver.openInputStream` threw `IllegalArgumentException`
 *    (`URI has an authority component` / `Illegal character in path`), so
 *    sharing, exporting and backup delivery failed;
 *  - `DocumentsContract.getDocumentId` returned `""` for anything it could not
 *    map, and `File("")` is the **current working directory** — so a "delete this
 *    document" call could delete from the app's own directory instead of failing.
 *
 * ### The contract now
 *  - [androidx.core.content.FileProvider.getUriForFile] returns `Uri.fromFile(file)`,
 *    which is percent-encoded and parseable (`file:/C:/Users/John%20Smith/…`);
 *  - [Uri.parse] recognises `^[A-Za-z]:[\\/]` and wraps it as a `file:` URI, so a
 *    raw Windows path never becomes `scheme = "C"`;
 *  - [ContentResolver][android.content.ContentResolver] accepts **only** `file:`
 *    URIs and plain paths, and throws `FileNotFoundException` for anything else
 *    instead of guessing;
 *  - un-mappable document URIs are rejected here rather than silently turned into
 *    `File("")`.
 *
 * ### Sanity check (this is the exact case the audit used)
 * ```
 * C:\Users\John Smith\中文 文件.png
 *   FileProvider.getUriForFile(...) -> file:/C:/Users/John%20Smith/%E4%B8%AD%E6%96%87%20%E6%96%87%E4%BB%B6.png
 *   Uri.parse(above).scheme         -> "file"
 *   FileUriPaths.toFile(above)      -> C:\Users\John Smith\中文 文件.png   (byte-identical)
 *   FileUriPaths.toFile("C:\\Users\\John Smith\\中文 文件.png") -> the same File
 *   FileUriPaths.toFile("content://x/document/y") -> throws FileNotFoundException
 * ```
 */
object FileUriPaths {

    /** `C:\…` or `C:/…` — a Windows drive path, never a URI scheme. */
    private val WINDOWS_PATH = Regex("^[A-Za-z]:[\\\\/].*")

    /** `scheme:` per RFC 3986, but only when it is not a drive letter. */
    private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*):")

    fun isWindowsPath(value: String): Boolean = WINDOWS_PATH.matches(value.trim())

    /** The URI scheme of [value], or null for a plain/Windows path. */
    fun schemeOf(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || WINDOWS_PATH.matches(trimmed)) return null
        return SCHEME.find(trimmed)?.groupValues?.get(1)?.lowercase()
    }

    /**
     * Resolve a `file:` URI or a plain path to a [File].
     *
     * @throws FileNotFoundException when the scheme is not `file` (a `content:`
     *   URI has no provider on the desktop) — the audit's "silently mapped to the
     *   current directory" behaviour is exactly what this removes.
     */
    fun toFile(value: String): File {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) throw FileNotFoundException("empty uri/path")
        val scheme = schemeOf(trimmed) ?: return File(trimmed)
        if (scheme != "file") throw FileNotFoundException("unsupported scheme: $scheme ($trimmed)")

        var rest = trimmed.substring(trimmed.indexOf(':') + 1)
        if (rest.startsWith("//")) {
            rest = rest.substring(2)
            val slash = rest.indexOf('/')
            if (slash < 0) {
                // "file://C:" or "file://localhost" — nothing to read.
                throw FileNotFoundException("no path in uri: $trimmed")
            }
            val authority = rest.substring(0, slash)
            val path = rest.substring(slash)
            if (authority.isNotEmpty() && !authority.equals("localhost", ignoreCase = true)) {
                // UNC: file://server/share/x -> \\server\share\x
                return File(Uri.decode("//$authority$path"))
            }
            rest = path
        }
        return File(stripDriveLeadingSlash(Uri.decode(rest)))
    }

    /**
     * `file:/C:/x` has the path `/C:/x`; Windows wants `C:/x`. Without this the
     * decoded path starts with a separator and `File(...)` treats the drive as a
     * directory component.
     */
    private fun stripDriveLeadingSlash(path: String): String =
        if (path.length >= 3 && path[0] == '/' && path[1].isLetter() && path[2] == ':') {
            path.substring(1)
        } else {
            path
        }
}
