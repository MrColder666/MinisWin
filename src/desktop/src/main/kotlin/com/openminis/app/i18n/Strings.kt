package com.openminis.app.i18n

import androidx.compose.runtime.mutableStateOf
import com.openminis.app.R
import java.util.Locale

/**
 * The desktop's string layer: one English table (`res/values/`), one table per
 * translated `res/values-<qualifier>/` (generated into `com.openminis.app.rlocale`
 * by `src/desktop/port/gen_r.py`), and the rules for picking between them.
 *
 * Android hands this job to `Resources` + a per-`Context` configuration; Compose
 * Desktop has no configuration object and the ported screens read strings through
 * two shims — `androidx.compose.ui.res.stringResource` and `Context.getString` —
 * so both call into this object. Two consequences worth knowing:
 *
 *  * Android falls back per resource, and so does this: a value missing from the
 *    active table (or identical to English, which the generator drops) comes from
 *    [R.strings]. A half-translated locale therefore shows English only where it
 *    has no translation, never a blank label.
 *  * [revision] is a Compose state. `stringResource` reads it on every call, so
 *    [setLanguage] recomposes exactly the composables that resolve a string —
 *    that is what makes a language change visible without restarting the app.
 *
 * Nothing here throws: an unknown tag, a missing id or a broken `%s` format ends
 * in the English text (or `""`), never in an exception inside a composition.
 */
object Strings {

    /** The locale the process started with — restored when the user picks "System". */
    private val systemLocale: Locale = Locale.getDefault()

    /** `KEY_LANGUAGE` as stored: a BCP-47 tag, or `""` for "follow the system". */
    @Volatile
    private var requested: String = ""

    /** The table key actually in use (`"zh-Hant"`, `"en"`, …). */
    @Volatile
    private var active: String = "en"

    private val revisionState = mutableStateOf(0)

    /**
     * Bumped on every language change. Read it from a composable to subscribe;
     * `stringResource` does that on every call, which is the whole mechanism
     * behind "the UI switches language immediately".
     */
    val revision: Int get() = revisionState.value

    /** The resolved table key, for `Configuration`/diagnostics. */
    val activeTag: String get() = active

    /** What the user asked for (`""` = system). */
    val requestedTag: String get() = requested

    /**
     * Applies a `KEY_LANGUAGE` value. Cheap and idempotent: called at startup and
     * from the preference listener.
     */
    fun setLanguage(languageTag: String) {
        val tag = languageTag.trim()
        val next = match(tag)
        val changed = next != active || tag != requested
        requested = tag
        active = next
        runCatching {
            if (tag.isEmpty()) {
                Locale.setDefault(systemLocale)
            } else {
                // Keep JVM formatting (dates, numbers, case) in step with the UI.
                Locale.setDefault(Locale.forLanguageTag(tag))
            }
        }.onFailure {
            android.util.Log.w("Strings", "Locale.setDefault($tag) failed: ${it.message}")
        }
        if (changed) revisionState.value = revisionState.value + 1
    }

    /** The text for [id] in the active language, English when it has no entry. */
    fun text(id: Int): String {
        val table = R.localeTables[active]
        if (table != null) {
            val value = table[id]
            if (value != null) return value
        }
        return R.strings[id] ?: ""
    }

    /**
     * [text] with the language-change subscription spelled out. `stringResource`
     * passes its own read of [revision] here so the call site is recomposed when
     * the language changes, without an unused-property warning at every call.
     */
    @Suppress("UNUSED_PARAMETER", "unused")
    fun text(id: Int, revision: Int): String = text(id)

    /** [text] with `String.format`; a bad format argument falls back to the raw text. */
    @Suppress("UNUSED_PARAMETER", "unused")
    fun formatted(id: Int, args: Array<out Any?>, revision: Int): String = formatted(id, args)

    fun formatted(id: Int, args: Array<out Any?>): String {
        val raw = text(id)
        if (args.isEmpty()) return raw
        return runCatching { String.format(raw, *args) }.getOrDefault(raw)
    }

    /**
     * Plural form for [count] (`pluralStringResource`). Picks the CLDR category
     * for the active language, then falls back to `other`/`many`/the first entry —
     * so a language that only translated `other` still reads correctly.
     */
    @Suppress("UNUSED_PARAMETER", "unused")
    fun plural(id: Int, count: Int, args: Array<out Any?>, revision: Int): String =
        plural(id, count, args)

    fun plural(id: Int, count: Int, args: Array<out Any?>): String {
        val items = R.localePlurals[active]?.get(id) ?: R.pluralsMap[id] ?: return ""
        val quantity = quantity(active, count)
        val raw = items[quantity]
            ?: items["other"]
            ?: items["many"]
            ?: items.values.firstOrNull()
            ?: return ""
        val all: Array<Any?> = arrayOf(count, *args)
        return runCatching { String.format(raw, *all) }.getOrDefault(raw)
    }

    /** Resolves a tag to a key of [R.localeTables] (`"en"` when nothing matches). */
    fun match(languageTag: String): String {
        if (languageTag.isBlank()) return matchSystem()
        val normalized = languageTag.replace('_', '-')
        exact(normalized)?.let { return it }
        // Region/legacy spellings the picker uses ("zh-Hant", "zh-TW", "in", …).
        for ((alias, target) in R.localeAliases) {
            if (alias.equals(normalized, ignoreCase = true) && R.localeTables.containsKey(target)) {
                return target
            }
        }
        // A region we have no table for ("de-AT") uses the language's table.
        val language = normalized.substringBefore('-').lowercase()
        for (key in R.localeTables.keys) {
            if (key.substringBefore('-').lowercase() == language) return key
        }
        // "zh-TW" style tags whose language row only holds "zh".
        return exact(language) ?: "en"
    }

    private fun matchSystem(): String {
        val tag = runCatching { Locale.getDefault().toLanguageTag() }.getOrDefault("en")
        // A JVM can report an empty tag; `match("")` would land back here.
        if (tag.isBlank()) return "en"
        return match(tag)
    }

    private fun exact(tag: String): String? =
        R.localeTables.keys.firstOrNull { it.equals(tag, ignoreCase = true) }

    /**
     * The plural category for [count]. A deliberately small CLDR subset: the
     * languages the app ships translations for, with `other` for everything else
     * (which is also what a language without grammatical number wants).
     */
    private fun quantity(tag: String, count: Int): String {
        val language = tag.substringBefore('-').lowercase()
        val n = if (count < 0) -count else count
        return when (language) {
            // No grammatical plural: one form for every count.
            "ja", "ko", "zh", "th", "id", "ms", "vi", "tr", "fa" -> if (n == 0) "zero" else "other"
            // Slavic: one / few / many.
            "ru", "uk", "pl", "cs", "hr", "sk" -> when {
                n == 1 -> "one"
                n % 10 in 2..4 && n % 100 !in 12..14 -> "few"
                else -> "many"
            }
            // Romanian: one / few (0, 2..19) / other.
            "ro" -> when {
                n == 1 -> "one"
                n == 0 || n % 100 in 2..19 -> "few"
                else -> "other"
            }
            else -> when (n) {
                0 -> "zero"
                1 -> "one"
                else -> "other"
            }
        }
    }
}
