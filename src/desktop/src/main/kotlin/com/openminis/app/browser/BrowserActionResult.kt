package com.openminis.app.browser

/**
 * Result of a browser action execution, mirroring iOS BrowserActionResult.
 * Copied from upstream `browser/BrowserActionResult.kt` — `ChatViewModel`'s
 * `BrowserArtifacts.toolResult` reads every field, so the shape is the contract.
 */
data class BrowserActionResult(
    val text: String,
    val success: Boolean = true,
    /** Base64-encoded JPEG for the vision API. */
    val base64Image: String? = null,
    /** Local file path where the screenshot was saved to disk. */
    val imageFilePath: String? = null,
    /** Raw downloaded file data (for the fetch action). */
    val fetchedFileData: ByteArray? = null,
    /** Determined filename for the fetched file. */
    val fetchedFileName: String? = null,
    /** The page URL at the time this action was executed. */
    val pageURL: String? = null,
    /**
     * [T-android-browser-result-tab-id] The tab id this action actually ran on:
     * the VERIFIED target, not the global selectedTabId, so the agent's follow-up
     * reads and scrolls land on the same tab.
     */
    val tabId: Int? = null,
) {
    companion object {
        fun error(message: String) = BrowserActionResult(
            text = "Error: $message",
            success = false,
        )
    }

    // ByteArray in a data class needs explicit equals/hashCode to behave.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BrowserActionResult) return false
        return text == other.text && success == other.success &&
            base64Image == other.base64Image && imageFilePath == other.imageFilePath &&
            (fetchedFileData?.contentEquals(other.fetchedFileData ?: ByteArray(0)) ?: (other.fetchedFileData == null)) &&
            fetchedFileName == other.fetchedFileName && pageURL == other.pageURL && tabId == other.tabId
    }

    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + success.hashCode()
        result = 31 * result + (base64Image?.hashCode() ?: 0)
        result = 31 * result + (imageFilePath?.hashCode() ?: 0)
        result = 31 * result + (fetchedFileData?.contentHashCode() ?: 0)
        result = 31 * result + (fetchedFileName?.hashCode() ?: 0)
        result = 31 * result + (pageURL?.hashCode() ?: 0)
        result = 31 * result + (tabId ?: 0)
        return result
    }
}
