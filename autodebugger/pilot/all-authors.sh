#!/bin/bash
# all-authors.sh <frozen pilot directory> <new or partly filled directory for the changes> [author ...]
# The 30 changes, two authors at a time. Continues where an earlier run stopped.
# T01 to T04 are the known bugs, each repaired by two authors; the authors take turns.
set -eu
[ $# -ge 2 ] || { echo "usage: all-authors.sh <pilot> <changes> [author ...]" >&2; exit 2; }
here=$(cd "$(dirname "$0")" && pwd); pilot=$(cd "$1" && pwd); mkdir -p "$2"; out=$(cd "$2" && pwd)
( cd "$pilot" && ./manifest.sh check > /dev/null 2>&1 ) || { echo "the tasks have changed since they were frozen" >&2; exit 2; }

plan() {
  authors=(astra sonnet haiku); i=0
  for t in T01 T01 T02 T02 T03 T03 T04 T04 $(seq -f 'T%02g' 5 26); do
    echo "$(printf '%02d' $((i + 1))) $t ${authors[$((i % 3))]}"; i=$((i + 1))
  done
}
one() {
  dir="$out/$1-$2-$3"
  [ ! -e "$dir/result.txt" ] && [ ! -e "$out/stopped" ] || return 0
  # Interrupted from outside, for example by a usage limit: start this change again from nothing.
  [ ! -e "$dir" ] || mv "$dir" "$dir.interrupted.$(date +%s)"
  "$pilot/give-task.sh" "$2" "$dir" > /dev/null
  "$here/author.sh" "$dir" "$3" > "$dir.out" 2>&1 || { echo "$1 $2 $3 interrupted"; touch "$out/stopped"; }
}
export -f one; export here pilot out
shift 2; wanted=$(IFS='|'; echo "${*:-astra|sonnet|haiku}")
plan > "$out/plan.txt"; rm -f "$out/stopped"
xargs -P 2 -L 1 bash -c 'one "$@"' _ < <(grep -E " ($wanted)\$" "$out/plan.txt")
cat "$out"/*/result.txt | cut -d' ' -f1-3 | sort | uniq -c
