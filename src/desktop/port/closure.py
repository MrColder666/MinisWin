#!/usr/bin/env python3
"""Dependency closure analysis for the MinisWin desktop port.

Indexes top-level declarations in the Android source tree, computes the
transitive closure of files reachable from the current port list, and
reports which reachable files are missing from the list.
"""
import os, re, sys, json
from collections import defaultdict

ROOT = "/var/minis/workspace/MinisWin-real/src/android/app/src/main/java"
LIST = "/var/minis/workspace/MinisWin-real/src/desktop/port/upstream-files.txt"

EXCLUDED_DIRS = [
    "com/openminis/app/accessibility/",
    "com/openminis/app/aot/",
    "com/openminis/app/browser/",
    "com/openminis/app/offload/",
    "com/openminis/app/service/",
    "com/openminis/app/speech/",
    "com/openminis/app/webapp/",
    "com/openminis/app/sandbox/",
    "com/openminis/app/terminal/",
    "com/openminis/app/notification/",
    "com/openminis/app/ui/webview/",
    "com/openminis/app/ui/terminal/",
    "com/openminis/app/ui/browser/",
    "com/openminis/app/ui/sandbox/",
    "com/openminis/app/debug/",          # debug-only
    "com/openminis/app/diagnostics/",    # keep? decide later
]

DECL_RE = re.compile(
    r'^(?:@\w+(?:\([^)]*\))?\s*)*'          # annotations (rough)
    r'(?:(?:public|private|internal|protected|override|open|abstract|final|sealed|data|inline|suspend|operator|expect|actual|external|const|lateinit|value)\s+)*'
    r'(class|object|interface|typealias|fun|val|var)\s+'
    r'(?:<[^>]*>\s*)?'
    r'([`A-Za-z_][A-Za-z0-9_]*)'
)

def scan():
    index = defaultdict(set)   # name -> set of relpaths
    files = []
    for dirpath, _, fnames in os.walk(ROOT):
        for fn in fnames:
            if not fn.endswith(".kt"): continue
            p = os.path.join(dirpath, fn)
            rel = os.path.relpath(p, ROOT).replace(os.sep, "/")
            files.append(rel)
            try:
                text = open(p, encoding="utf-8").read()
            except Exception:
                continue
            depth = 0
            for line in text.splitlines():
                s = line.strip()
                # track brace depth so we only record top-level decls
                opens = line.count("{") - line.count("}")
                if depth == 0:
                    m = DECL_RE.match(s)
                    if m:
                        name = m.group(2).strip("`")
                        index[name].add(rel)
                depth += max(opens, 0) if opens > 0 else opens
                if depth < 0: depth = 0
    return index, files

def identifiers(text):
    """All simple identifiers in the file (rough superset of used names)."""
    return set(re.findall(r'\b[A-Za-z_][A-Za-z0-9_]*\b', text))

def main():
    index, files = scan()
    current = []
    for line in open(LIST):
        line = line.strip()
        if line and not line.startswith("#"):
            current.append(line)
    cur = set(current)

    excluded = set()
    for rel in files:
        for d in EXCLUDED_DIRS:
            if rel.startswith(d):
                excluded.add(rel)

    # closure
    seen = set(cur)
    queue = list(cur)
    newly = []
    while queue:
        rel = queue.pop()
        path = os.path.join(ROOT, rel)
        if not os.path.exists(path):
            continue
        text = open(path, encoding="utf-8").read()
        for ident in identifiers(text):
            for target in index.get(ident, ()):
                if target in seen:
                    continue
                seen.add(target)
                newly.append(target)
                queue.append(target)

    addable = [f for f in newly if f not in excluded]
    blocked = [f for f in newly if f in excluded]
    print(f"current={len(cur)} closure={len(seen)} new={len(newly)}")
    print(f"== ADD ({len(addable)}) ==")
    for f in sorted(addable): print(f)
    print(f"== BLOCKED-by-exclusion ({len(blocked)}) ==")
    for f in sorted(blocked): print(f)

if __name__ == "__main__":
    main()
