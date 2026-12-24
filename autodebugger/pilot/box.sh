#!/bin/bash
# box.sh <work> ask <opus|sonnet|haiku|astra> <try>    one prompt from standard input to a session
# box.sh <work> run <command ...>                      a command on the program in <work>
# The sandbox of the authors, and stricter: it also closes the directories listed in CLOSED, one per
# line, and everything that other sessions have said. Only <work> stays open.
set -eu
work=$(cd "$1" && pwd -P); what=$2; shift 2
author=opus; [ "$what" != ask ] || { author=$1; shift; }
repo=$(dirname "$(ls -d "$work"/*/.git)"); log="$work/log"; mkdir -p "$log" "$work/daemon"
. "$(dirname "${BASH_SOURCE[0]}")/session.sh"; write_sandbox

mangled() { printf %s "$1" | sed 's/[^A-Za-z0-9]/-/g'; }
{
  echo "(deny file-read* file-write* (subpath \"$HOME/.claude/projects\"))"
  find "$HOME/.codex/sessions" -type f 2> /dev/null | sed 's/.*/(deny file-read* (literal "&"))/' || true
  while IFS= read -r closed; do
    [ -n "$closed" ] || continue
    echo "(deny file-read* file-write* (subpath \"$closed\"))"
    echo "(deny file-read* file-write* (regex #\"^/private/tmp/claude-[0-9]+/$(mangled "$closed")\"))"
  done <<< "${CLOSED:-}"
  up=$work; while [ "$up" != / ]; do up=$(dirname "$up"); echo "(allow file-read-metadata (literal \"$up\"))"; done
  echo "(allow file-read-metadata (literal \"$HOME/.claude/projects\"))"
  echo "(allow file-read* file-write* (subpath \"$work\") (subpath \"$HOME/.claude/projects/$(mangled "$repo")\")"
  echo "  (regex #\"^/private/tmp/claude-[0-9]+/$(mangled "$repo")\"))"
  if [ -s "$log/session" ]; then
    sid=$(cat "$log/session")
    find "$HOME/.codex/sessions" -type f -name "*$sid*" 2> /dev/null | sed 's/.*/(allow file-read* (literal "&"))/' || true
  fi
} >> "$log/sandbox.sb"

if [ "$what" = ask ]; then ask "$1"; else cd "$repo"; boxed "$@"; fi
