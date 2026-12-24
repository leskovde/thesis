#!/usr/bin/env python3
"""freeze.py <new study directory> <frozen pilot directory> <changes directory> <apps.json> <first task> <last task>

Copies the installed tool and the inputs into the study and writes freeze.json with the SHA-256 of the
tool, these scripts, the instructions and the inputs. From then on every script refuses to run if one differs.
Done once. The changes may still be missing: arms.py takes their table, and each is bound by its commit there.
Refuses while an instruction has an OPEN PLACE, except with --development, which is noted in freeze.json.
Build first: ./gradlew :cli:installDist :agent:assemble
"""
import shutil
import subprocess
import sys
from pathlib import Path

from common import ENVIRONMENT, HERE, frozen_files, write_json


def main():
    given = [a for a in sys.argv[1:] if a != "--development"]
    if len(given) != 6:
        sys.exit(__doc__)
    study, pilot, changes, apps = (Path(a).resolve() for a in given[:4])
    first, last = (int(t[1:]) for t in given[4:])
    unfinished = [f.name for f in (HERE / "instructions").iterdir() if "OPEN PLACE" in f.read_text()]
    if unfinished and "--development" not in sys.argv:
        sys.exit("unfinished instructions: " + ", ".join(unfinished))
    study.mkdir(parents=True)
    project = HERE.parent
    shutil.copytree(project / "cli/build/install/autodebugger", study / "tool/autodebugger")
    shutil.copy(project / "agent/build/agent/auto-debugger-agent.jar", study / "tool")
    (study / "inputs").mkdir()
    shutil.copy(apps, study / "inputs/apps.json")

    def output(*command):
        return subprocess.run(command, cwd=project, env=ENVIRONMENT, capture_output=True, text=True).stdout.strip()

    write_json(study / "freeze.json", {
        "tasks": [f"T{n:02d}" for n in range(first, last + 1)],
        "pilot": str(pilot), "changes": str(changes), "commit": output("git", "rev-parse", "HEAD"),
        "development": "--development" in sys.argv,
        "uncommitted": output("git", "status", "--porcelain", "."),
        "claude": output("claude", "--version"),
        "codex": output("codex", "--version"),
        "files": frozen_files(study)})
    print("frozen in", study / "freeze.json")


main()
