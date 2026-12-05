package android.util

import java.util.Base64 as JBase64

/**
 * `android.util.Base64` on the desktop. Upstream uses it for image payloads and
 * OAuth PKCE; the flag constants are kept so the call sites compile unchanged.
 */
object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    const val NO_CLOSE = 16

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String {
        val encoder = if (flags and URL_SAFE != 0) JBase64.getUrlEncoder() else JBase64.getEncoder()
        val wrapped = if (flags and NO_PADDING != 0) encoder.withoutPadding() else encoder
        val text = wrapped.encodeToString(input)
        return if (flags and NO_WRAP != 0) text else text.chunked(76).joinToString("\n")
    }

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray()

    @JvmStatic
    fun decode(str: String, flags: Int): ByteArray {
        val cleaned = str.filterNot { it == '\n' || it == '\r' }
        return if (flags and URL_SAFE != 0) JBase64.getUrlDecoder().decode(cleaned) else JBase64.getDecoder().decode(cleaned)
    }

    @JvmStatic
    fun decode(str: ByteArray, flags: Int): ByteArray = decode(String(str), flags)
}
