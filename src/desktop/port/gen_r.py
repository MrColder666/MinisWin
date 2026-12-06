#!/usr/bin/env python3
"""Generate the desktop resource tables from the upstream Android res/ tree.

    python3 src/desktop/port/gen_r.py           # rewrite the generated files
    python3 src/desktop/port/gen_r.py --check   # fail (exit 1) if the tree is stale

What is generated (all of it committed; nothing is generated at build time):

  src/desktop/src/main/kotlin/com/openminis/app/R.kt
      `object R`: the `R.string` / `R.plurals` ids, the English tables
      (`R.strings`, `R.pluralsMap`) read from `res/values/`, the per-locale
      index (`R.localeTables`, `R.localePlurals`, `R.localeAliases`) and —
      copied verbatim from the previous run — the non-string id blocks
      (`drawable`, `mipmap`, `raw`, `arraysMap`).

  src/desktop/src/main/kotlin/com/openminis/app/rlocale/RLocale_<qualifier>.kt
      One file per `res/values-<qualifier>/` locale: a map from resource id to
      that language's text. `com.openminis.app.i18n.Strings` is what consults
      them; `R.strings` stays English so every existing call site keeps working.

Determinism: directories are walked in sorted order, `<string>`/`<plurals>`
entries in document order, ids assigned by first appearance (English `values/`
first, then the locales). That is exactly how the ids that shipped before this
generator existed were laid out, so the numeric ids are stable:
0x7F0F0000 + index for strings, 0x7F0F1000 + index for plurals.

A locale entry identical to the English one is dropped (the resolver falls back
to English anyway), which keeps the tables small without changing what is
displayed.
"""

import json
import os
import sys
import xml.etree.ElementTree as ET

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
RES = os.path.join(REPO, "src", "android", "app", "src", "main", "res")
OUT_MAIN = os.path.join(REPO, "src", "desktop", "src", "main", "kotlin", "com", "openminis", "app")
OUT_LOCALE = os.path.join(OUT_MAIN, "rlocale")

STRING_ID_BASE = 0x7F0F0000
PLURAL_ID_BASE = 0x7F0F1000

# Resource qualifiers that are NOT locales.
NOT_A_LOCALE = {"night"}

# `values-<qualifier>` -> BCP-47 tag, where the two differ. The tags are the
# ones `AppearanceScreen.kt`'s `languageOptions` writes into KEY_LANGUAGE.
TAG_FOR_QUALIFIER = {
    "in": "id",          # Android's legacy Indonesian qualifier
    "iw": "he",
    "zh-rTW": "zh-Hant", # what the Language picker calls Traditional Chinese
}

# Text the port deliberately says differently from the Android resources
# (Windows has no APK and no Play-style installer). Keyed by resource name; the
# value replaces whatever `res/values/strings.xml` says, in every locale.
WINDOWS_TEXT = {
    "check_update_no_apk_asset":
        "Release %1$s is published but doesn't include a Windows installer.",
    "check_update_install_launch_failed":
        "Failed to launch the installer. Try again, or run the downloaded MSI "
        "from the updates folder by hand.",
}

HEADER = """\
// GENERATED FILE — do not edit by hand.
//
// Written by src/desktop/port/gen_r.py from src/android/app/src/main/res/values*/.
// Re-run that script (and commit the result) after the upstream resources change;
// `python3 src/desktop/port/gen_r.py --check` fails when this file is stale.
"""


# --------------------------------------------------------------------------- #
# Android string escapes
# --------------------------------------------------------------------------- #
_ESCAPES = {
    "n": "\n", "t": "\t", "r": "\r", "\\": "\\", '"': '"', "'": "'",
    "@": "@", "?": "?", "#": "#", "b": "\b", "f": "\f",
}


def android_unescape(text):
    """Turn an Android string body into the text the platform would show."""
    if len(text) >= 2 and text[0] == '"' and text[-1] == '"':
        # A fully quoted string: quoting is how aapt is told "these quotes are
        # mine, and apostrophes inside need no escaping".
        text = text[1:-1]
    out = []
    i = 0
    while i < len(text):
        c = text[i]
        if c == "\\" and i + 1 < len(text):
            n = text[i + 1]
            if n == "u" and i + 6 <= len(text):
                try:
                    out.append(chr(int(text[i + 2:i + 6], 16)))
                    i += 6
                    continue
                except ValueError:
                    pass
            if n in _ESCAPES:
                out.append(_ESCAPES[n])
                i += 2
                continue
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def kotlin_literal(text):
    """A Kotlin string literal. JSON escaping covers everything Kotlin needs
    (backslash, quote, newline, control chars) except the template `$`."""
    return json.dumps(text, ensure_ascii=False).replace("$", "\\$")


# --------------------------------------------------------------------------- #
# Reading the res tree
# --------------------------------------------------------------------------- #
def xml_strings(path):
    """(name, text) for every <string>, in document order."""
    out = []
    for el in ET.parse(path).getroot():
        if el.tag == "string":
            out.append((el.get("name"), android_unescape("".join(el.itertext()))))
    return out


def xml_plurals(path):
    """(name, {quantity: text}) for every <plurals>, in document order."""
    out = []
    for el in ET.parse(path).getroot():
        if el.tag == "plurals":
            items = {}
            for item in el:
                if item.tag == "item" and item.get("quantity"):
                    items[item.get("quantity")] = android_unescape("".join(item.itertext()))
            out.append((el.get("name"), items))
    return out


def tag_for(qualifier):
    """BCP-47 tag for a `values-<qualifier>` directory, or None if not a locale."""
    if qualifier in NOT_A_LOCALE:
        return None
    if qualifier in TAG_FOR_QUALIFIER:
        return TAG_FOR_QUALIFIER[qualifier]
    # `zh-rTW` -> `zh-TW`; a bare language (`de`, `zh`, `fil`) is its own tag.
    return qualifier.replace("-r", "-")


def locale_dirs():
    """[(dir name, tag or None)] — `values` first, then locale dirs sorted."""
    plain = []
    locales = []
    for name in sorted(os.listdir(RES)):
        full = os.path.join(RES, name)
        if not os.path.isdir(full) or not name.startswith("values"):
            continue
        if name == "values":
            plain.append((name, None))
            continue
        tag = tag_for(name[len("values-"):])
        if tag:
            locales.append((name, tag))
    return plain + locales


def string_files(directory):
    return [
        os.path.join(directory, f)
        for f in sorted(os.listdir(directory))
        if f.startswith("strings") and f.endswith(".xml")
    ]


def read_all(directory):
    """(ordered [(name, text)], ordered [(name, {quantity: text})])."""
    strings, plurals = [], []
    for path in string_files(os.path.join(RES, directory)):
        strings += xml_strings(path)
        plurals += xml_plurals(path)
    return strings, plurals


def build():
    dirs = locale_dirs()

    # -- ids --------------------------------------------------------------- #
    # First appearance wins: the English `values/` tree defines the order the
    # ids shipped with, then any name that only exists in a translation.
    string_ids, string_order = {}, []
    plural_ids, plural_order = {}, []
    for directory, _tag in dirs:
        strings, plurals = read_all(directory)
        for name, _text in strings:
            if name not in string_ids:
                string_ids[name] = STRING_ID_BASE + len(string_order)
                string_order.append(name)
        for name, _items in plurals:
            if name not in plural_ids:
                plural_ids[name] = PLURAL_ID_BASE + len(plural_order)
                plural_order.append(name)

    english, english_plurals = read_all("values")
    english_map = {
        string_ids[name]: WINDOWS_TEXT.get(name, text) for name, text in english
    }
    english_plurals_map = {plural_ids[name]: items for name, items in english_plurals}

    # -- per-locale tables ------------------------------------------------- #
    tables = []   # (tag, qualifier, [(id, text)], [(id, {quantity: text})])
    for directory, tag in dirs:
        if tag is None:
            continue
        strings, plurals = read_all(directory)
        table, seen = [], set()
        for name, text in strings:
            rid = string_ids[name]
            if rid in seen:
                continue
            seen.add(rid)
            if english_map.get(rid) == text:
                continue  # identical to English: the fallback already says so
            table.append((rid, text))
        ptable = []
        for name, items in plurals:
            rid = plural_ids[name]
            eng = english_plurals_map.get(rid, {})
            if all(eng.get(q) == v for q, v in items.items()):
                continue
            ptable.append((rid, items))
        tables.append((tag, directory, table, ptable))

    return (string_order, string_ids, plural_order, plural_ids,
            english_map, english_plurals_map, tables)


# --------------------------------------------------------------------------- #
# Emitting
# --------------------------------------------------------------------------- #
def emit_ids(name, ids, order, indent="    "):
    lines = [f"{indent}object {name} {{"]
    for n in order:
        lines.append(f"{indent}    const val {n} = {ids[n]}")
    lines.append(f"{indent}}}")
    return "\n".join(lines)


def emit_locale_file(tag, qualifier, table, ptable):
    safe = qualifier.replace("-", "_")
    out = [HEADER, "package com.openminis.app.rlocale", "",
           "/** `res/values-%s` (%s). Generated by port/gen_r.py. */" % (qualifier, tag),
           "val localeStrings_%s: Map<Int, String> = mapOf(" % safe]
    for rid, text in table:
        out.append("    %d to %s," % (rid, kotlin_literal(text)))
    out.append(")")
    out.append("")
    out.append("/** `res/values-%s` plurals (%s): id -> (quantity -> text). */" % (qualifier, tag))
    out.append("val localePlurals_%s: Map<Int, Map<String, String>> = mapOf(" % safe)
    for rid, items in ptable:
        inner = ", ".join('"%s" to %s' % (q, kotlin_literal(t)) for q, t in items.items())
        out.append("    %d to mapOf(%s)," % (rid, inner))
    out.append(")")
    out.append("")
    return "\n".join(out), safe


def tail_of_existing_r():
    """The non-string id blocks (drawable/mipmap/raw/arraysMap), copied verbatim."""
    path = os.path.join(OUT_MAIN, "R.kt")
    if not os.path.exists(path):
        return "    val arraysMap: Map<Int, List<String>> = mapOf(\n    )\n}"
    text = open(path, encoding="utf-8").read()
    marker = "    // Non-string resource ids."
    at = text.find(marker)
    if at < 0:
        raise SystemExit("R.kt: marker %r not found - refusing to lose the id blocks" % marker)
    return text[at:].rstrip() + "\n"


def main():
    check = "--check" in sys.argv

    (string_order, string_ids, plural_order, plural_ids, english_map,
     english_plurals_map, tables) = build()

    out = [HEADER, "package com.openminis.app", "",
           "/**",
           " * The app's resource ids, and the string tables behind `stringResource` /",
           " * `Context.getString`.",
           " *",
           " * `R.strings` / `R.pluralsMap` are English (`res/values/`), which is also the",
           " * fallback for every locale; `R.localeTables` / `R.localePlurals` hold one",
           " * table per `res/values-<qualifier>/` directory, keyed by the BCP-47 tag the",
           " * Language picker stores. `com.openminis.app.i18n.Strings` picks the table.",
           " */",
           "object R {",
           emit_ids("string", string_ids, string_order),
           "",
           emit_ids("plurals", plural_ids, plural_order),
           "",
           "    object array {",
           "    }",
           "",
           "    /** English (`res/values/`) - the fallback table. */",
           "    val strings: Map<Int, String> = mapOf("]
    for name in string_order:
        rid = string_ids[name]
        if rid in english_map:
            out.append("        %d to %s," % (rid, kotlin_literal(english_map[rid])))
    out.append("    )")
    out.append("")
    out.append("    /** English plurals: id -> (quantity -> text). */")
    out.append("    val pluralsMap: Map<Int, Map<String, String>> = mapOf(")
    for name in plural_order:
        rid = plural_ids[name]
        items = english_plurals_map.get(rid)
        if not items:
            continue
        inner = ", ".join('"%s" to %s' % (q, kotlin_literal(t)) for q, t in items.items())
        out.append("        %d to mapOf(%s)," % (rid, inner))
    out.append("    )")
    out.append("")

    files, safe_names = [], {}
    for tag, qualifier, table, ptable in tables:
        text, safe = emit_locale_file(tag, qualifier, table, ptable)
        files.append((safe, text))
        safe_names[tag] = safe

    out.append("    /** BCP-47 tag -> that language's string table (English is [strings]). */")
    out.append("    val localeTables: Map<String, Map<Int, String>> = mapOf(")
    for tag, _q, _t, _p in tables:
        out.append('        "%s" to com.openminis.app.rlocale.localeStrings_%s,' % (tag, safe_names[tag]))
    out.append("    )")
    out.append("")
    out.append("    /** BCP-47 tag -> that language's plural table. */")
    out.append("    val localePlurals: Map<String, Map<Int, Map<String, String>>> = mapOf(")
    for tag, _q, _t, _p in tables:
        out.append('        "%s" to com.openminis.app.rlocale.localePlurals_%s,' % (tag, safe_names[tag]))
    out.append("    )")
    out.append("")
    out.append("    /** Region/legacy spellings that mean one of [localeTables]. */")
    out.append("    val localeAliases: Map<String, String> = mapOf(")
    for alias in ('"zh-TW" to "zh-Hant"', '"zh-HK" to "zh-Hant"', '"zh-MO" to "zh-Hant"',
                  '"zh-CN" to "zh"', '"zh-SG" to "zh"', '"in" to "id"', '"iw" to "he"',
                  '"pt" to "pt-BR"'):
        out.append("        %s," % alias)
    out.append("    )")
    out.append("")
    out.append("    /** The table for [localeTag], or an empty map (callers fall back to [strings]). */")
    out.append("    fun stringsFor(localeTag: String): Map<Int, String> = localeTables[localeTag] ?: emptyMap()")
    out.append("")
    out.append(tail_of_existing_r())

    r_text = "\n".join(out)
    if not r_text.endswith("\n"):
        r_text += "\n"

    os.makedirs(OUT_LOCALE, exist_ok=True)
    changed = []

    def write(path, text):
        old = open(path, encoding="utf-8").read() if os.path.exists(path) else None
        if old != text:
            changed.append(os.path.relpath(path, REPO))
            if not check:
                open(path, "w", encoding="utf-8").write(text)

    write(os.path.join(OUT_MAIN, "R.kt"), r_text)
    for safe, text in files:
        write(os.path.join(OUT_LOCALE, "RLocale_%s.kt" % safe), text)

    # Drop locale files whose language no longer exists upstream.
    keep = {"RLocale_%s.kt" % safe for safe in safe_names.values()}
    for name in sorted(os.listdir(OUT_LOCALE)):
        if name.endswith(".kt") and name not in keep:
            changed.append(os.path.relpath(os.path.join(OUT_LOCALE, name), REPO))
            if not check:
                os.remove(os.path.join(OUT_LOCALE, name))

    print("locales (%d): %s" % (len(tables), ", ".join(tag for tag, _q, _t, _p in tables)))
    print("strings: %d ids, plurals: %d ids" % (len(string_order), len(plural_order)))
    if check and changed:
        print("STALE: " + ", ".join(changed))
        return 1
    print(("would rewrite " if check else "rewrote ") + str(len(changed)) + " file(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
