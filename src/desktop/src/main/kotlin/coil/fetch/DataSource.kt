package coil.fetch

/**
 * `coil.fetch.DataSource` — the name this task's surface promises.
 *
 * Coil 2 itself declares the enum in `coil.decode` (which is what upstream's
 * `ui/MinisImageFetcher` imports: `import coil.decode.DataSource`), so that is
 * where the real declaration lives; this alias lets either import path resolve to
 * the same type.
 */
typealias DataSource = coil.decode.DataSource
