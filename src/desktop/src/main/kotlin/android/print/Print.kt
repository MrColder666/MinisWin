package android.print

import android.os.Bundle

/**
 * `android.print.*`. Windows printing goes through the app's own export path
 * (HTML → browser print, PDF → shell open); there is no framework print spooler to
 * drive, so [PrintManager] accepts a job and reports it as impossible rather than
 * silently dropping it — ported screens already toast that failure.
 */
interface PrintDocumentAdapter {
    fun onLayout(
        oldAttributes: Any?,
        newAttributes: Any?,
        cancellationSignal: android.os.CancellationSignal?,
        callback: LayoutResultCallback,
        extras: android.os.Bundle?,
    )

    fun onWritePages(
        pages: Array<Any>?,
        destination: Any?,
        cancellationSignal: android.os.CancellationSignal?,
        callback: WriteResultCallback,
    )

    fun onFinish() {}
}

fun interface LayoutResultCallback {
    fun onLayoutFinished(info: Any?, changed: Boolean)
    fun onLayoutFailed(error: CharSequence?) {}
    fun onLayoutCancelled() {}
}

fun interface WriteResultCallback {
    fun onWriteFinished(pages: Array<Any>?)
    fun onWriteFailed(error: CharSequence?) {}
    fun onWriteCancelled() {}
}

/** `android.print.PrintManager` (the class form upstream casts to). */
open class PrintManager {

    open fun print(jobName: String, adapter: Any?, attributes: PrintAttributes?): Any? = null

    open fun getPrintJobs(): List<Any> = emptyList()
}

/** `android.print.PrintAttributes`. */
class PrintAttributes {

    class Builder {
        fun setMediaSize(mediaSize: MediaSize?): Builder = this
        fun setResolution(resolution: Resolution?): Builder = this
        fun setMinMargins(margins: Margins?): Builder = this
        fun setColorMode(colorMode: Int): Builder = this
        fun setDuplexMode(duplexMode: Int): Builder = this
        fun build(): PrintAttributes = PrintAttributes()
    }

    class MediaSize(val widthMils: Int = 8500, val heightMils: Int = 11000) {
        companion object {
            @JvmField val ISO_A4 = MediaSize(8268, 11693)
            @JvmField val NA_LETTER = MediaSize(8500, 11000)
        }
    }

    class Resolution(val id: String = "600dpi", val label: String? = "600 dpi", val horizontalDpi: Int = 600, val verticalDpi: Int = 600)

    class Margins(val leftMils: Int = 0, val topMils: Int = 0, val rightMils: Int = 0, val bottomMils: Int = 0) {
        companion object {
            @JvmField val NO_MARGINS = Margins()
        }
    }

    fun getMediaSize(): MediaSize? = null
    fun getResolution(): Resolution? = null
    fun getMinMargins(): Margins? = null
    fun getColorMode(): Int = COLOR_MODE_MONOCHROME
    fun getDuplexMode(): Int = DUPLEX_MODE_NONE

    companion object {
        const val COLOR_MODE_MONOCHROME = 1
        const val COLOR_MODE_COLOR = 2
        const val DUPLEX_MODE_NONE = 1
        const val DUPLEX_MODE_LONG_EDGE = 2
        const val DUPLEX_MODE_SHORT_EDGE = 4
    }
}
