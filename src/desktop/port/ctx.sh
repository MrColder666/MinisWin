#!/bin/sh
# ctx.sh <relative-upstream-path> [span] — print every error location in errs2.txt for that file with context.
UP=/var/minis/workspace/MinisWin-real/src/android/app/src/main/java
f="$1"; span="${2:-1}"
rg -N "^[a-z].*${f##*/}:[0-9]+:[0-9]+ " /tmp/errs2.txt | sed 's|^[^:]*:\([0-9]*\):\([0-9]*\) |\1 \2 |' | while read -r ln col msg; do
  s=$((ln-span)); e=$((ln+span))
  echo "--- ${f##*/}:$ln:$col  $msg"
  sed -n "${s},${e}p" "$UP/$f" | sed "s/^/    /"
done
