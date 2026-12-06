package android.provider

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/**
 * The content-provider surface upstream touches. On Windows there is no
 * MediaStore, no SAF and no contacts database: every provider URI is resolved
 * against the local filesystem where that is possible (SAF document URIs encode
 * their path, which is how [DocumentsContract] below round-trips), and every
 * "insert into the system provider" call fails cleanly instead of pretending.
 */

object OpenableColumns {
    const val DISPLAY_NAME = "_display_name"
    const val SIZE = "_size"
}

object MediaStore {
    const val ACTION_IMAGE_CAPTURE = "android.media.action.IMAGE_CAPTURE"
    const val ACTION_VIDEO_CAPTURE = "android.media.action.VIDEO_CAPTURE"
    const val EXTRA_OUTPUT = "output"
    const val AUTHORITY = "media"

    object MediaColumns {
        const val DISPLAY_NAME = "_display_name"
        const val SIZE = "_size"
        const val MIME_TYPE = "mime_type"
        const val DATE_ADDED = "date_added"
        const val DATE_MODIFIED = "date_modified"
        const val RELATIVE_PATH = "relative_path"
        const val DATA = "_data"
        const val WIDTH = "width"
        const val HEIGHT = "height"
        const val IS_PENDING = "is_pending"
    }

    /**
     * `Images.Media` / `Downloads.Media` repeat the column names instead of
     * inheriting them: Kotlin objects cannot extend objects, and every call site
     * upstream writes `MediaStore.Images.Media.RELATIVE_PATH`.
     */
    object Images {
        const val EXTERNAL_CONTENT_URI_STRING = "content://media/external/images/media"
        val EXTERNAL_CONTENT_URI: Uri = Uri.parse(EXTERNAL_CONTENT_URI_STRING)
        val INTERNAL_CONTENT_URI: Uri = Uri.parse("content://media/internal/images/media")

        object Media {
            val EXTERNAL_CONTENT_URI: Uri = Images.EXTERNAL_CONTENT_URI
            val INTERNAL_CONTENT_URI: Uri = Images.INTERNAL_CONTENT_URI
            const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME
            const val SIZE = MediaColumns.SIZE
            const val MIME_TYPE = MediaColumns.MIME_TYPE
            const val DATE_ADDED = MediaColumns.DATE_ADDED
            const val DATE_MODIFIED = MediaColumns.DATE_MODIFIED
            const val RELATIVE_PATH = MediaColumns.RELATIVE_PATH
            const val DATA = MediaColumns.DATA
            const val WIDTH = MediaColumns.WIDTH
            const val HEIGHT = MediaColumns.HEIGHT
            const val IS_PENDING = MediaColumns.IS_PENDING
        }

        @JvmStatic
        fun saveMediaStreamed(
            resolver: android.content.ContentResolver?,
            values: ContentValues,
            source: () -> InputStream,
        ): Uri? = null
    }

    object Video {
        val EXTERNAL_CONTENT_URI: Uri = Uri.parse("content://media/external/video/media")

        object Media {
            const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME
            const val SIZE = MediaColumns.SIZE
            const val MIME_TYPE = MediaColumns.MIME_TYPE
            const val RELATIVE_PATH = MediaColumns.RELATIVE_PATH
            const val DATA = MediaColumns.DATA
            const val IS_PENDING = MediaColumns.IS_PENDING
        }
    }

    object Audio {
        val EXTERNAL_CONTENT_URI: Uri = Uri.parse("content://media/external/audio/media")

        object Media {
            const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME
            const val SIZE = MediaColumns.SIZE
            const val MIME_TYPE = MediaColumns.MIME_TYPE
            const val RELATIVE_PATH = MediaColumns.RELATIVE_PATH
            const val DATA = MediaColumns.DATA
            const val IS_PENDING = MediaColumns.IS_PENDING
        }
    }

    object Downloads {
        const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME
        const val SIZE = MediaColumns.SIZE
        const val MIME_TYPE = MediaColumns.MIME_TYPE
        const val RELATIVE_PATH = MediaColumns.RELATIVE_PATH
        const val DATE_ADDED = MediaColumns.DATE_ADDED
        const val DATE_MODIFIED = MediaColumns.DATE_MODIFIED
        const val IS_PENDING = MediaColumns.IS_PENDING
        const val EXTERNAL_CONTENT_URI_STRING = "content://media/external/downloads"
        val EXTERNAL_CONTENT_URI: Uri = Uri.parse(EXTERNAL_CONTENT_URI_STRING)

        object Media {
            const val DISPLAY_NAME = MediaColumns.DISPLAY_NAME
            const val SIZE = MediaColumns.SIZE
            const val MIME_TYPE = MediaColumns.MIME_TYPE
            const val RELATIVE_PATH = MediaColumns.RELATIVE_PATH
            const val DATA = MediaColumns.DATA
            const val IS_PENDING = MediaColumns.IS_PENDING
        }
    }
}

/**
 * Storage Access Framework documents. A tree/document URI produced by this shim
 * carries the absolute Windows path in its path segment, so `DocumentFile`-style
 * traversal upstream performs keeps working against the real filesystem.
 */
object DocumentsContract {
    const val EXTRA_ERROR = "error"
    const val EXTRA_URI = "uri"
    const val EXTRA_INITIAL_URI = "android.provider.extra.INITIAL_URI"
    const val PATH_ROOT = "root"
    const val PATH_DOCUMENT = "document"
    const val PATH_CHILDREN = "children"
    const val PATH_TREE = "tree"
    const val ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT"
    const val ACTION_OPEN_DOCUMENT_TREE = "android.intent.action.OPEN_DOCUMENT_TREE"
    const val ACTION_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT"

    /** Columns the SAF cursor exposes. */
    object Document {
        const val COLUMN_DOCUMENT_ID = "document_id"
        const val COLUMN_DISPLAY_NAME = "_display_name"
        const val COLUMN_MIME_TYPE = "mime_type"
        const val COLUMN_SIZE = "_size"
        const val COLUMN_LAST_MODIFIED = "last_modified"
        const val COLUMN_FLAGS = "flags"
        const val COLUMN_ICON = "icon"
        const val COLUMN_SUMMARY = "summary"
        const val MIME_TYPE_DIR = "vnd.android.document/directory"
        const val FLAG_SUPPORTS_WRITE = 1 shl 1
        const val FLAG_SUPPORTS_DELETE = 1 shl 2
        const val FLAG_SUPPORTS_RENAME = 1 shl 6
        const val FLAG_DIR_SUPPORTS_CREATE = 1 shl 3
    }

    object Root {
        const val COLUMN_ROOT_ID = "root_id"
        const val COLUMN_TITLE = "title"
        const val COLUMN_AVAILABLE_BYTES = "available_bytes"
        const val COLUMN_DOCUMENT_ID = "document_id"
        const val COLUMN_FLAGS = "flags"
    }

    @JvmStatic
    fun buildDocumentUri(authority: String, documentId: String): Uri =
        Uri.parse("content://$authority/document/${Uri.encode(documentId)}")

    @JvmStatic
    fun buildTreeDocumentUri(authority: String, documentId: String): Uri =
        Uri.parse("content://$authority/tree/${Uri.encode(documentId)}")

    @JvmStatic
    fun buildDocumentUriUsingTree(treeUri: Uri, documentId: String): Uri =
        Uri.parse("${treeOf(treeUri)}/document/${Uri.encode(documentId)}")

    /**
     * `buildChildDocumentsUriUsingTree(…)`.
     *
     * [parentDocumentId] is nullable because [getDocumentId] is (v0.8.6, audit C
     * P1-9): a URI that cannot be mapped must not become `…/document//children`,
     * whose "document id" then reads back as `""` and resolves to the working
     * directory. Throwing here makes the failure happen at the call site, where
     * upstream either propagates it (LocalFolderDelivery.delete) or catches it
     * (deleteChild's runCatching).
     */
    @JvmStatic
    fun buildChildDocumentsUriUsingTree(treeUri: Uri, parentDocumentId: String?): Uri {
        val id = parentDocumentId?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("cannot map a document id from $treeUri")
        return Uri.parse("${treeOf(treeUri)}/document/${Uri.encode(id)}/children")
    }

    /** Upstream dereferences the result directly, so an unmatched URI yields "". */
    @JvmStatic
    fun getTreeDocumentId(uri: Uri): String {
        val parts = uri.path?.trimStart('/')?.split('/').orEmpty()
        val index = parts.indexOfFirst { it == PATH_TREE }
        return if (index >= 0 && parts.size > index + 1) Uri.decode(parts[index + 1]) else ""
    }

    /**
     * The document id encoded in a `…/document/<id>…` URI, or **null** when the
     * URI is not a document URI at all (v0.8.6, audit C P1-9).
     *
     * It used to return `""`, and `File("")` is the process working directory — so
     * `deleteDocument(uri)` on an unmappable URI deleted from wherever the app was
     * running. Null forces every caller to decide; [fileOf] throws instead of
     * guessing. Nullability is safe for the compiled upstream callers: their only
     * use is `buildChildDocumentsUriUsingTree(parentDoc, getDocumentId(parentDoc))`,
     * which accepts a nullable id and rejects a blank one.
     */
    @JvmStatic
    fun getDocumentId(uri: Uri): String? {
        val parts = uri.path?.trimStart('/')?.split('/').orEmpty()
        val index = parts.indexOfFirst { it == PATH_DOCUMENT }
        if (index < 0 || parts.size <= index + 1) return null
        return Uri.decode(parts[index + 1]).takeIf { it.isNotBlank() }
    }

    /**
     * Delete the document behind [uri]. False — never a cwd-relative delete — when
     * the URI cannot be mapped to a concrete path.
     */
    @JvmStatic
    fun deleteDocument(resolver: android.content.ContentResolver?, uri: Uri): Boolean =
        runCatching {
            val file = fileOf(uri)
            if (!isTargetOf(file)) return@runCatching false
            file.delete()
        }.getOrDefault(false)

    @JvmStatic
    fun renameDocument(
        resolver: android.content.ContentResolver?,
        uri: Uri,
        displayName: String,
    ): Uri? {
        val source = fileOf(uri)
        if (!isTargetOf(source) || source.parentFile == null) return null
        val target = File(source.parentFile, displayName)
        return if (source.renameTo(target)) Uri.fromFile(target) else null
    }

    @JvmStatic
    fun createDocument(
        resolver: android.content.ContentResolver?,
        parentUri: Uri,
        mimeType: String,
        displayName: String,
    ): Uri? {
        val dir = fileOf(parentUri)
        if (!isTargetOf(dir)) return null
        dir.mkdirs()
        val created = File(dir, displayName)
        return if (created.createNewFile()) Uri.fromFile(created) else null
    }

    @JvmStatic
    fun isDocumentUri(context: Context?, uri: Uri?): Boolean =
        uri?.scheme == "content" && (uri.path?.contains("/document/") == true)

    /**
     * Absolute path encoded in a document/tree URI, or the plain path of a file URI.
     *
     * Every branch is explicit now (v0.8.6, audit C P1-9): `getDocumentId` returns
     * null for an unmappable URI and `getTreeDocumentId` returns `""`, so the old
     * `?:` chain fell through to `File("")` — the working directory. A URI this
     * port cannot map throws instead, and the verbs above check the result before
     * doing anything destructive.
     */
    @JvmStatic
    fun fileOf(uri: Uri): File {
        val scheme = uri.scheme
        if (scheme == null || scheme.equals("file", ignoreCase = true)) {
            // Plain path or file: URI — one resolver for both (FileUriPaths).
            return android.net.FileUriPaths.toFile(uri.toString())
        }
        val id = getDocumentId(uri)?.takeIf { it.isNotBlank() }
            ?: getTreeDocumentId(uri).takeIf { it.isNotBlank() }
            ?: uri.path?.trimStart('/')?.takeIf { it.isNotBlank() }
            ?: throw FileNotFoundException("no path in $uri")
        return File(id)
    }

    /** True when [file] names a specific target — never the empty (cwd) path. */
    private fun isTargetOf(file: File): Boolean = file.path.isNotBlank()

    private fun treeOf(treeUri: Uri): String {
        val raw = treeUri.toString()
        val cut = raw.indexOf("/document/")
        return if (cut >= 0) raw.substring(0, cut) else raw
    }
}

object ContactsContract {
    const val AUTHORITY = "com.android.contacts"
    const val CONTENT_URI_STRING = "content://com.android.contacts/contacts"
    val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
    const val CALLER_IS_SYNCADAPTER = "caller_is_syncadapter"

    object Contacts {
        const val CONTENT_URI_STRING = "content://com.android.contacts/contacts"
        const val DISPLAY_NAME = "display_name"
        const val _ID = "_id"
        const val LOOKUP_KEY = "lookup"
        const val HAS_PHONE_NUMBER = "has_phone_number"
        val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
    }

    object CommonDataKinds {
        object Phone {
            const val CONTENT_URI_STRING = "content://com.android.contacts/data/phones"
            const val NUMBER = "data1"
            const val TYPE = "data2"
            val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
        }

        object Email {
            const val CONTENT_URI_STRING = "content://com.android.contacts/data/emails"
            const val ADDRESS = "data1"
            val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
        }

        object StructuredPostal {
            const val CONTENT_URI_STRING = "content://com.android.contacts/data/postals"
            val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
        }
    }

    object Data {
        const val CONTENT_URI_STRING = "content://com.android.contacts/data"
        const val CONTACT_ID = "contact_id"
        const val MIMETYPE = "mimetype"
        const val DATA1 = "data1"
        val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
    }
}

object CalendarContract {
    const val AUTHORITY = "com.android.calendar"
    const val ACTION_INSERT = "android.intent.action.INSERT"
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val EXTRA_EVENT_BEGIN_TIME = "beginTime"
    const val EXTRA_EVENT_END_TIME = "endTime"
    const val EXTRA_EVENT_ALL_DAY = "allDay"
    const val EVENT_ID = "event_id"

    object Events {
        const val CONTENT_URI_STRING = "content://com.android.calendar/events"
        val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
        const val _ID = "_id"
        const val TITLE = "title"
        const val DESCRIPTION = "description"
        const val EVENT_LOCATION = "eventLocation"
        const val DTSTART = "dtstart"
        const val DTEND = "dtend"
        const val ALL_DAY = "allDay"
        const val CALENDAR_ID = "calendar_id"
        const val DURATION = "duration"
        const val EVENT_TIMEZONE = "eventTimezone"
        const val HAS_ALARM = "hasAlarm"
    }

    object Calendars {
        const val CONTENT_URI_STRING = "content://com.android.calendar/calendars"
        val CONTENT_URI: Uri = Uri.parse(CONTENT_URI_STRING)
        const val _ID = "_id"
        const val CALENDAR_DISPLAY_NAME = "calendar_displayName"
        const val VISIBLE = "visible"
    }
}

object AlarmClock {
    const val ACTION_SET_ALARM = "android.intent.action.SET_ALARM"
    const val ACTION_SET_TIMER = "android.intent.action.SET_TIMER"
    const val ACTION_SHOW_ALARMS = "android.intent.action.SHOW_ALARMS"
    const val ACTION_DISMISS_ALARM = "android.intent.action.DISMISS_ALARM"
    const val EXTRA_HOUR = "android.intent.extra.alarm.HOUR"
    const val EXTRA_MINUTES = "android.intent.extra.alarm.MINUTES"
    const val EXTRA_MESSAGE = "android.intent.extra.alarm.MESSAGE"
    const val EXTRA_DAYS = "android.intent.extra.alarm.DAYS"
    const val EXTRA_VIBRATE = "android.intent.extra.alarm.VIBRATE"
    const val EXTRA_SKIP_UI = "android.intent.extra.alarm.SKIP_UI"
    const val EXTRA_LENGTH = "android.intent.extra.alarm.LENGTH"
    const val EXTRA_ALARM_SEARCH_MODE = "android.intent.extra.alarm.SEARCH_MODE"
}

/**
 * A `DocumentsProvider` base class. Minis registers one to expose its sandbox over
 * SAF on Android; Windows has no such registry, so the class exists for source
 * compatibility and is never instantiated there.
 */
abstract class DocumentsProvider {
    abstract fun queryRoots(projection: Array<String>?): Cursor
    abstract fun queryDocument(documentId: String, projection: Array<String>?): Cursor

    abstract fun openDocument(
        documentId: String,
        mode: String,
        signal: android.os.CancellationSignal?,
    ): android.os.ParcelFileDescriptor

    open fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?): Cursor =
        throw UnsupportedOperationException("queryChildDocuments")

    open fun onCreate(): Boolean = true
    open fun deleteDocument(documentId: String) = Unit
    open fun renameDocument(documentId: String, displayName: String): String = displayName
    open fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String =
        throw UnsupportedOperationException("createDocument")
}

/** Local helper: copy a document into a stream (used by ported export paths). */
fun Uri.openStream(): InputStream = DocumentsContract.fileOf(this).inputStream()

fun Uri.outputStream(): OutputStream = DocumentsContract.fileOf(this).outputStream()
