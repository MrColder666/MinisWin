package coil

import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options

/**
 * Coil 2's `coil.ComponentRegistry` — the immutable set of [Fetcher.Factory]s and
 * [Keyer]s an [ImageLoader] consults, plus the [Builder] that
 * `ImageLoader.Builder.components { … }` drives.
 *
 * Upstream registers four things in one `components { }` block
 * (`MinisApp.newImageLoader()`): a String fetcher factory, a Uri fetcher factory
 * and the two matching mtime keyers. Order is preserved — the first factory that
 * returns a non-null fetcher for a model wins, exactly as in Coil.
 */
class ComponentRegistry internal constructor(
    internal val fetcherFactories: List<Fetcher.Factory<*>>,
    internal val keyerFactories: List<Keyer.Factory<*>>,
) {

    /** Mutable builder for a [ComponentRegistry]. */
    class Builder {

        private val fetcherFactories = mutableListOf<Fetcher.Factory<*>>()
        private val keyerFactories = mutableListOf<Keyer.Factory<*>>()

        /** Register a fetcher factory. */
        fun add(fetcherFactory: Fetcher.Factory<*>): Builder = apply {
            fetcherFactories += fetcherFactory
        }

        /**
         * Register a keyer instance.
         *
         * Coil 2 accepts a bare [Keyer] here (not only a [Keyer.Factory]); it is
         * wrapped in a factory that matches any model the keyer can answer for,
         * and answers null for the rest — which is how a `Keyer<Uri>` and a
         * `Keyer<String>` coexist in one registry.
         */
        fun add(keyer: Keyer<*>): Builder = apply {
            keyerFactories += DirectKeyerFactory(keyer)
        }

        /** Register a keyer factory. */
        fun add(keyerFactory: Keyer.Factory<*>): Builder = apply {
            keyerFactories += keyerFactory
        }

        fun build(): ComponentRegistry =
            ComponentRegistry(fetcherFactories.toList(), keyerFactories.toList())
    }

    companion object {
        /** No extensions: only the loader's built-in handling runs. */
        @JvmField
        val EMPTY: ComponentRegistry = ComponentRegistry(emptyList(), emptyList())
    }
}

/**
 * Adapts a registered [Keyer] instance to the factory shape the registry stores.
 *
 * The cast is erased at runtime, so a keyer typed for `Uri` would be handed a
 * `String` — `key()` then throws `ClassCastException`, which is the "not mine"
 * answer here.
 */
internal class DirectKeyerFactory(private val keyer: Keyer<*>) : Keyer.Factory<Any> {

    override fun create(data: Any, options: Options, imageLoader: ImageLoader): Keyer<Any>? =
        object : Keyer<Any> {
            override fun key(data: Any, options: Options): String? {
                @Suppress("UNCHECKED_CAST")
                val typed = keyer as Keyer<Any>
                return try {
                    typed.key(data, options)
                } catch (_: ClassCastException) {
                    null
                }
            }
        }
}
