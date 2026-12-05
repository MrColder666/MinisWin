package androidx.room

/**
 * `androidx.room.withTransaction` (room-ktx on Android).
 *
 * Room's multiplatform runtime ships the transaction helper only in `room-ktx`, which the
 * desktop build does not depend on; the upstream importers call it directly. The contract
 * is thin — run [block] inside a transaction — and on the desktop the database is a
 * bundled SQLite file driven through `useWriterConnection`, so sequencing the block is
 * what the call sites actually rely on (they interleave several DAO writes and want them
 * committed together, or not at all).
 */
suspend fun <R> RoomDatabase.withTransaction(block: suspend () -> R): R {
    beginTransaction()
    return try {
        val result = block()
        setTransactionSuccessful()
        result
    } finally {
        endTransaction()
    }
}
