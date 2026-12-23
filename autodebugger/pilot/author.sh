#!/bin/bash
# author.sh <directory from give-task.sh> <astra|sonnet|haiku>
# One author makes one change. The first submission that builds and passes the visible checks
# counts; after three failed tries the task is recorded as not done.
#
# The author is a command line session of its own, without notes, settings or servers of this
# machine's user. A sandbox denies it this project, the hidden checks and all earlier sessions.
set -eu
[ $# -eq 2 ] || { echo "usage: author.sh <directory> <astra|sonnet|haiku>" >&2; exit 2; }
work=$(cd "$1" && pwd -P); author=$2
case $author in astra|sonnet|haiku) ;; *) echo "unknown author" >&2; exit 2;; esac
[ ! -e "$work/result.txt" ] || { echo "has a result already" >&2; exit 2; }
repo=$(dirname "$(ls -d "$work"/*/.git)")
base=$(git -C "$repo" rev-parse HEAD)
log="$work/log"; mkdir -p "$log" "$work/daemon"

. "$(dirname "${BASH_SOURCE[0]}")/session.sh"; write_sandbox

started=$(date +%s)
for try in 1 2 3; do
  if [ $try = 1 ]; then
    { cat "$work/TASK.md"; cat <<'P'

---
You are in the repository of this program. Make the change that the text above asks for. Work on your own;
nobody can answer questions. `./gradlew check` runs the tests and the lint and has to pass when you are done.
Leave the change in the working tree; do not commit.
P
    } > "$log/prompt$try.txt"
  else
    { echo '`./gradlew check` fails on your change. Please repair it. The end of the output:'; echo
      tail -n 80 "$log/check$((try - 1)).txt"; } > "$log/prompt$try.txt"
  fi
  if ! ( ask $try ) < "$log/prompt$try.txt"; then
    echo "author $author stopped at try $try, which says nothing about the change" >&2; exit 3
  fi
  if ( cd "$repo" && boxed ./gradlew check --console=plain ) > "$log/check$try.txt" 2>&1 < /dev/null; then
    git -C "$repo" add -A
    git -C "$repo" -c user.name=author -c user.email=author@example.org commit -q --allow-empty -m "Submission"
    printf 'done author=%s tries=%s seconds=%s base=%s head=%s files=%s\n' "$author" $try \
      $(($(date +%s) - started)) "$base" "$(git -C "$repo" rev-parse HEAD)" \
      "$(git -C "$repo" diff --name-only "$base" HEAD | wc -l | tr -d ' ')" > "$work/result.txt"
    cat "$work/result.txt"; exit 0
  fi
done
printf 'not-done author=%s tries=3 seconds=%s base=%s\n' "$author" $(($(date +%s) - started)) "$base" > "$work/result.txt"
cat "$work/result.txt"
