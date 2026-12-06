package android.database

import java.io.Closeable

/**
 * `android.database.Cursor` and `MatrixCursor` on the desktop.
 *
 * The interface matches Android's so ported code compiles untouched; the two
 * implementations are [MatrixCursor] (a real in-memory result set) and
 * `SQLiteCursor` in the sqlite shim. Column access by name is case-insensitive, as
 * on Android.
 */
interface Cursor : Closeable {

    fun getCount(): Int
    fun getPosition(): Int
    fun isFirst(): Boolean
    fun isLast(): Boolean
    fun isBeforeFirst(): Boolean
    fun isAfterLast(): Boolean
    val isReadOnly: Boolean get() = false

    fun isClosed(): Boolean

    fun moveToFirst(): Boolean
    fun moveToLast(): Boolean
    fun moveToNext(): Boolean
    fun moveToPrevious(): Boolean
    fun move(offset: Int): Boolean
    fun moveToPosition(position: Int): Boolean

    val columnCount: Int
    fun getColumnNames(): Array<String>
    fun getColumnIndex(columnName: String): Int
    fun getColumnIndexOrThrow(columnName: String): Int
    fun getColumnName(columnIndex: Int): String

    fun getString(columnIndex: Int): String
    fun getInt(columnIndex: Int): Int
    fun getLong(columnIndex: Int): Long
    fun getFloat(columnIndex: Int): Float
    fun getDouble(columnIndex: Int): Double
    fun getShort(columnIndex: Int): Short
    fun getBlob(columnIndex: Int): ByteArray?
    fun isNull(columnIndex: Int): Boolean
    fun getType(columnIndex: Int): Int

    fun getStringOrNull(columnIndex: Int): String? = getString(columnIndex).takeIf { !isNull(columnIndex) }

    override fun close()

    companion object {
        const val FIELD_TYPE_NULL = 0
        const val FIELD_TYPE_INTEGER = 1
        const val FIELD_TYPE_FLOAT = 2
        const val FIELD_TYPE_STRING = 3
        const val FIELD_TYPE_BLOB = 4
    }
}

/** Base implementation over a row/column grid; subclasses supply the rows. */
abstract class AbstractCursor : Cursor {

    protected abstract val columnNames: List<String>
    protected abstract val rowCount: Int
    protected abstract fun value(row: Int, column: Int): Any?

    private var position = -1
    private var closed = false

    override fun getCount(): Int = rowCount
    override fun getPosition(): Int = position
    override fun isFirst(): Boolean = position == 0 && rowCount > 0
    override fun isLast(): Boolean = rowCount > 0 && position == rowCount - 1
    override fun isBeforeFirst(): Boolean = position < 0
    override fun isAfterLast(): Boolean = position >= rowCount
    override fun isClosed(): Boolean = closed

    override fun moveToFirst(): Boolean = moveToPosition(0)
    override fun moveToLast(): Boolean = moveToPosition(rowCount - 1)
    override fun moveToNext(): Boolean = moveToPosition(position + 1)
    override fun moveToPrevious(): Boolean = moveToPosition(position - 1)
    override fun move(offset: Int): Boolean = moveToPosition(position + offset)

    override fun moveToPosition(position: Int): Boolean {
        this.position = position
        return position in 0 until rowCount
    }

    // A GETTER, not an initialised val: `columnNames` is an abstract property the
    // subclass overrides, and a subclass's fields are only initialised AFTER its
    // base constructor has run. `= columnNames.size` therefore evaluated the
    // subclass override while its backing list was still null and threw
    //   NullPointerException: Cannot invoke "java.util.List.size()" because the
    //   return value of "android.database.AbstractCursor.getColumnNames()" is null
    // on the first real query (SkillRepository.loadAll). Compute it on demand.
    override val columnCount: Int get() = columnNames.size
    override fun getColumnNames(): Array<String> = columnNames.toTypedArray()

    override fun getColumnIndex(columnName: String): Int {
        val index = columnNames.indexOfFirst { it.equals(columnName, ignoreCase = true) }
        return if (index >= 0) index else -1
    }

    override fun getColumnIndexOrThrow(columnName: String): Int {
        val index = getColumnIndex(columnName)
        require(index >= 0) { "column '$columnName' does not exist" }
        return index
    }

    override fun getColumnName(columnIndex: Int): String = columnNames[columnIndex]

    private fun raw(columnIndex: Int): Any? =
        if (position in 0 until rowCount) value(position, columnIndex) else null

    override fun getString(columnIndex: Int): String = raw(columnIndex)?.toString() ?: ""
    override fun getInt(columnIndex: Int): Int = (raw(columnIndex) as? Number)?.toInt() ?: 0
    override fun getLong(columnIndex: Int): Long = (raw(columnIndex) as? Number)?.toLong() ?: 0L
    override fun getFloat(columnIndex: Int): Float = (raw(columnIndex) as? Number)?.toFloat() ?: 0f
    override fun getDouble(columnIndex: Int): Double = (raw(columnIndex) as? Number)?.toDouble() ?: 0.0
    override fun getShort(columnIndex: Int): Short = (raw(columnIndex) as? Number)?.toShort() ?: 0
    override fun getBlob(columnIndex: Int): ByteArray? = raw(columnIndex) as? ByteArray
    override fun isNull(columnIndex: Int): Boolean = raw(columnIndex) == null

    override fun getType(columnIndex: Int): Int = when (raw(columnIndex)) {
        null -> Cursor.FIELD_TYPE_NULL
        is Int, is Long, is Short -> Cursor.FIELD_TYPE_INTEGER
        is Float, is Double -> Cursor.FIELD_TYPE_FLOAT
        is ByteArray -> Cursor.FIELD_TYPE_BLOB
        else -> Cursor.FIELD_TYPE_STRING
    }

    override fun close() { closed = true }
}

/**
 * `android.database.MatrixCursor`: the in-memory cursor upstream builds for provider
 * queries and for its own `query()` helpers.
 */
open class MatrixCursor(columns: Array<String>, initialCapacity: Int = 16) : AbstractCursor() {

    private val names = columns.toList()
    private val rows = ArrayList<Array<Any?>>(initialCapacity)

    constructor(columns: Array<String>) : this(columns, 16)

    override val columnNames: List<String> get() = names
    override val rowCount: Int get() = rows.size

    override fun value(row: Int, column: Int): Any? = rows.getOrNull(row)?.getOrNull(column)

    open fun addRow(values: Array<Any?>) {
        require(values.size == names.size) {
            "column mismatch: expected ${names.size}, got ${values.size}"
        }
        rows += values.copyOf()
    }

    open fun addRow(values: Iterable<Any?>) = addRow(values.toList().toTypedArray())

    /** `newRow()` appends a blank row and returns a builder that fills it left to right. */
    open fun newRow(): RowBuilder {
        rows += arrayOfNulls(names.size)
        return RowBuilder(this, rows.size - 1)
    }

    internal fun put(row: Int, column: Int, value: Any?) {
        val target = rows.getOrNull(row) ?: return
        if (column in target.indices) target[column] = value
    }

    class RowBuilder internal constructor(
        private val cursor: MatrixCursor,
        private val rowIndex: Int,
    ) {
        private var column = 0

        fun add(value: Any?): RowBuilder = apply {
            cursor.put(rowIndex, column, value)
            column++
        }

        fun add(vararg values: Any?): RowBuilder = apply { values.forEach { add(it) } }
    }
}
