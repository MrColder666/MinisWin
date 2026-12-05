package androidx.core.net

import android.net.Uri

/**
 * `androidx.core.net.String.toUri()` on the desktop: `Uri.parse` with a null
 * check, exactly as AndroidX defines it. Strings that cannot be parsed come
 * back as a URI wrapping the raw text, which is what Android does too.
 */
fun String.toUri(): Uri = Uri.parse(this)
