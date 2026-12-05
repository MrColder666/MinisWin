package androidx.sqlite.db

import androidx.room.RoomRawQuery
import androidx.sqlite.SQLiteStatement

/**
 * Android's `androidx.sqlite.db.SimpleSQLiteQuery`, adapted to Room's multiplatform
 * runtime.
 *
 * `:syncUpstream` rewrites `@RawQuery` DAO parameters from Android's
 * `SupportSQLiteQuery` to `androidx.room.RoomRawQuery`, because room-runtime 2.8 no
 * longer ships the `SupportSQLite*` types on this target. Call sites in
 * `ChatRepository` still *construct* a `SimpleSQLiteQuery(sql, bindArgs)`, so the
 * same package/name is provided here as a factory function: the fully qualified
 * `androidx.sqlite.db.SimpleSQLiteQuery(sql, args)` keeps resolving, and what it
 * hands back is exactly what the DAO now takes.
 */
@Suppress("FunctionName")
fun SimpleSQLiteQuery(sql: String, bindArgs: Array<out Any?>? = null): RoomRawQuery =
    RoomRawQuery(sql) { statement ->
        bindArgs?.forEachIndexed { index, argument -> bindArg(statement, index + 1, argument) }
    }

private fun bindArg(statement: SQLiteStatement, index: Int, argument: Any?) {
    when (argument) {
        null -> statement.bindNull(index)
        is ByteArray -> statement.bindBlob(index, argument)
        is Boolean -> statement.bindLong(index, if (argument) 1L else 0L)
        is Byte -> statement.bindLong(index, argument.toLong())
        is Short -> statement.bindLong(index, argument.toLong())
        is Int -> statement.bindLong(index, argument.toLong())
        is Long -> statement.bindLong(index, argument)
        is Float -> statement.bindDouble(index, argument.toDouble())
        is Double -> statement.bindDouble(index, argument)
        else -> statement.bindText(index, argument.toString())
    }
}
