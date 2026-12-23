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

cat > "$log/sandbox.sb" <<P
(version 1)
(allow default)
(deny file-write* (subpath "$HOME"))
(allow file-write*
  (subpath "$work")
  (subpath "$HOME/.gradle")
  (subpath "$HOME/.codex")
  (subpath "$HOME/Library/Caches")
  (regex #"^$HOME/\.claude"))
(deny file-read* file-write*
  (subpath "$HOME/.t3/worktrees/diploma-thesis")
  (subpath "$HOME/.t3/userdata")
  (subpath "$HOME/repos")
  (subpath "$HOME/.codex/memories")
  (regex #"^$HOME/\.claude/projects/.*diploma")
  (regex #"^/private/tmp/claude-[0-9]+/.*diploma"))
; Nor the changes of the other authors, or what they said while making them.
(deny file-read* file-write* (subpath "$(dirname "$work")"))
(allow file-read-metadata (subpath "$(dirname "$work")"))
(allow file-read* file-write* (subpath "$work"))
(deny file-read* file-write* (regex #"^$HOME/\.claude/projects/.*maintenance"))
(allow file-read* file-write* (subpath "$HOME/.claude/projects/$(printf %s "$repo" | sed 's/[^A-Za-z0-9]/-/g')"))
P

# A Gradle daemon of its own: one started outside would build outside the sandbox.
boxed() {
  env -i HOME="$HOME" USER="$USER" LANG=en_US.UTF-8 TERM=dumb \
    PATH="/opt/homebrew/bin:/usr/bin:/bin:/usr/sbin:/sbin" \
    JAVA_HOME="$HOME/.jenv/versions/21.0.2" CLAUDE_CODE_DISABLE_AUTO_MEMORY=1 \
    GRADLE_OPTS="-Dorg.gradle.daemon.registry.base=$work/daemon -Dorg.gradle.daemon.idletimeout=60000 -Dorg.gradle.workers.max=2" \
    /usr/bin/sandbox-exec -f "$log/sandbox.sb" "$@"
}

# ask <try>: the prompt comes on standard input, so that no process list shows it.
ask() {
  cd "$repo"
  case $author in
    astra)
      set -- "$1" --ignore-user-config --json --dangerously-bypass-approvals-and-sandbox \
        -m gpt-6.3-astra -c model_reasoning_effort=medium
      n=$1; shift
      if [ "$n" = 1 ]; then boxed codex exec "$@" -
      else boxed codex exec resume "$@" "$(cat "$log/session")" -; fi > "$log/try$n.json" 2> "$log/try$n.err"
      [ "$n" != 1 ] || grep -m1 -oE '"thread_id":"[^"]+"' "$log/try1.json" | cut -d'"' -f4 > "$log/session";;
    *)
      n=$1; model=claude-sonnet-5-6; [ "$author" = sonnet ] || model=claude-haiku-5-5
      if [ "$n" = 1 ]; then uuidgen | tr A-Z a-z > "$log/session"; how=--session-id; else how=--resume; fi
      boxed claude -p "$how" "$(cat "$log/session")" --model "$model" --effort medium \
        --setting-sources "" --strict-mcp-config --dangerously-skip-permissions \
        --disallowedTools WebSearch WebFetch \
        --output-format stream-json --verbose > "$log/try$n.json" 2> "$log/try$n.err";;
  esac
}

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
