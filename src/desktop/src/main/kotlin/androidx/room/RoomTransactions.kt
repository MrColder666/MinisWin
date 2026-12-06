package androidx.room

/**
 * `androidx.room.withTransaction` (room-ktx on Android), implemented on the
 * multiplatform Room runtime this build actually links.
 *
 * Upstream's backup importer interleaves several DAO writes and relies on them
 * committing together: with the v0.8.3 body — `= block()` — a failure halfway through
 * an import left the first half written and the second half missing, and nothing
 * rolled it back. (The call sites all look transactional; they were not.)
 *
 * What Room's multiplatform runtime offers instead of room-ktx (checked against
 * `androidx.room:room-runtime-jvm:2.8.5`):
 *
 *  - `RoomDatabase.useWriterConnection { transactor -> … }` ([useWriterConnection]),
 *    which reserves the single writer connection *and* puts Room's
 *    `RoomExternalOperationElement` in the coroutine context — that element is what
 *    makes DAO calls issued inside the block join the transaction instead of
 *    starting their own;
 *  - `Transactor.withTransaction(type) { scope -> … }`, or the `immediateTransaction
 *    { }` extension, which runs the block inside `BEGIN IMMEDIATE` / `COMMIT`, and
 *    rolls back if the block throws. `TransactionScope.rollback(value)` allows an
 *    explicit rollback.
 *
 * `runInTransaction` (the blocking Android API) and room-ktx's own `withTransaction`
 * do not exist in this artifact, so the shape below is the equivalent: writer
 * connection + IMMEDIATE transaction, with the block's value returned on commit and
 * its exception (after rollback) rethrown to the caller.
 */
suspend fun <R> RoomDatabase.withTransaction(block: suspend () -> R): R =
    useWriterConnection { transactor ->
        transactor.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) {
            block()
        }
    }
