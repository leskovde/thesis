#!/bin/bash
# The frozen ask function controls the model, effort, transport and session resume.
set -euo pipefail
source "$1/session.sh"
work=$2 repo=$3 log=$work/log author=astra
shift 3

sandboxed() {
  env -i HOME="$work/home" CODEX_HOME="$work/home/.codex" USER=reviewer \
    LANG=en_US.UTF-8 TERM=dumb PATH=/opt/homebrew/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    TMPDIR="$work/tmp" JAVA_HOME="$REVIEW_JAVA_HOME" GIT_CONFIG_NOSYSTEM=1 \
    JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$work/tmp -Duser.home=$work/home" \
    GRADLE_OPTS="-Dorg.gradle.daemon.registry.base=$work/daemon -Dorg.gradle.daemon.idletimeout=60000 -Dorg.gradle.workers.max=2 -Duser.home=$work/home" \
    /usr/bin/sandbox-exec -f "$log/sandbox.sb" "$@"
}

# Keep archival file descriptors outside the sandbox. Codex sees ordinary pipes.
boxed() {
  { sandboxed "$@" 2>&1 1>&3 3>&- | /bin/cat >&2; } 3>&1 | /bin/cat
}

case $1 in
  ask) ask "$3" ;;
  run) shift; cd "$repo"; boxed "$@" ;;
  *) exit 2 ;;
esac
