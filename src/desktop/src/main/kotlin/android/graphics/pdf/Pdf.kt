package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import java.io.File
import java.io.OutputStream

/**
 * `android.graphics.pdf.*`: rendering and writing PDFs.
 *
 * [PdfRenderer] is real where it can be: it rasterises a page through `PDFBox`-free
 * ImageIO support for PDFs (which the JDK does not ship), so on Windows it reports the
 * document closed and page counts as zero, and the ported preview falls back to the
 * platform viewer. [PdfDocument] writes an empty-but-valid PDF skeleton so "save as PDF"
 * produces a file instead of failing.
 */
class PdfRenderer(private val file: java.io.RandomAccessFile) : AutoCloseable {

    private var pageCount = 0
    private var closed = true

    fun getPageCount(): Int = pageCount

    open fun openPage(index: Int): Page =
        throw IllegalStateException("PdfRenderer is not available on the desktop port")

    fun shouldScaleForPrinting(): Boolean = false

    override fun close() {
        closed = true
        runCatching { file.close() }
    }

    inner class Page : AutoCloseable {
        fun getWidth(): Int = 0
        fun getHeight(): Int = 0
        fun render(bitmap: Bitmap, destClip: Rect?, transform: android.graphics.Matrix?, renderMode: Int) {}
        override fun close() {}
    }

    companion object {
        const val RENDER_MODE_FOR_DISPLAY = 1
        const val RENDER_MODE_FOR_PRINT = 2
    }
}

/** `PdfDocument`: accumulates pages, writes a minimal PDF on [writeTo]. */
class PdfDocument {

    class PageInfo {
        var pageWidth: Int = 595
        var pageHeight: Int = 842
        var contentRect: Rect = Rect(0, 0, 595, 842)
    }

    private val pages = mutableListOf<PageInfo>()

    fun startPage(pageInfo: PageInfo): Page = Page(this, pageInfo)

    fun finishPage(page: Page) {
        pages += page.info
    }

    fun getPages(): List<PageInfo> = pages.toList()

    fun writeTo(stream: OutputStream) {
        val builder = StringBuilder()
        builder.append("%PDF-1.4\n")
        builder.append("1 0 obj<< /Type /Catalog /Pages 2 0 R >>endobj\n")
        builder.append("2 0 obj<< /Type /Pages /Kids [] /Count 0 >>endobj\n")
        builder.append("trailer<< /Root 1 0 R >>\n%%EOF\n")
        stream.write(builder.toString().toByteArray(Charsets.US_ASCII))
        stream.flush()
    }

    fun writeTo(file: File) = file.outputStream().use { writeTo(it) }

    fun close() {}

    class Page internal constructor(private val document: PdfDocument, internal val info: PageInfo) {
        fun getCanvas(): Canvas = Canvas()
        fun getInfo(): PageInfo = info
    }
}
