# Sourced by author.sh and box.sh: a command line session of its own, in a sandbox.
# Expects: work, the only directory of ours it may read; repo, a git repository in there;
# log, a directory in there; author, the model.

write_sandbox() {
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
}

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
      n=$1
      case $author in opus) model=claude-opus-5-6;; sonnet) model=claude-sonnet-5-6;; *) model=claude-haiku-5-5;; esac
      if [ "$n" = 1 ]; then uuidgen | tr A-Z a-z > "$log/session"; how=--session-id; else how=--resume; fi
      boxed claude -p "$how" "$(cat "$log/session")" --model "$model" --effort medium \
        --setting-sources "" --strict-mcp-config --dangerously-skip-permissions \
        --disallowedTools WebSearch WebFetch \
        --output-format stream-json --verbose > "$log/try$n.json" 2> "$log/try$n.err";;
  esac
}
