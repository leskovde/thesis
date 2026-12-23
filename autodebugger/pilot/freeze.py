#!/usr/bin/env python3
"""freeze.py <new study directory> <frozen pilot directory> <changes directory> <changes.tsv> <apps.json>

Copies the installed tool and the inputs into the study and writes freeze.json with the SHA-256 of the
tool, these scripts, the instructions and the inputs. From then on every script refuses to run if one differs.
Build first: ./gradlew :cli:installDist :agent:assemble
"""
import shutil
import subprocess
import sys
from pathlib import Path

from common import ENVIRONMENT, HERE, frozen_files, write_json


def main():
    if len(sys.argv) != 6:
        sys.exit(__doc__)
    study, pilot, changes, table, apps = (Path(a).resolve() for a in sys.argv[1:])
    study.mkdir(parents=True)
    project = HERE.parent
    shutil.copytree(project / "cli/build/install/autodebugger", study / "tool/autodebugger")
    shutil.copy(project / "agent/build/agent/auto-debugger-agent.jar", study / "tool")
    (study / "inputs").mkdir()
    shutil.copy(table, study / "inputs/changes.tsv")
    shutil.copy(apps, study / "inputs/apps.json")

    def output(*command):
        return subprocess.run(command, cwd=project, env=ENVIRONMENT, capture_output=True, text=True).stdout.strip()

    write_json(study / "freeze.json", {
        "pilot": str(pilot), "changes": str(changes), "commit": output("git", "rev-parse", "HEAD"),
        "uncommitted": output("git", "status", "--porcelain", "."), "claude": output("claude", "--version"),
        "files": frozen_files(study)})
    print("frozen in", study / "freeze.json")


main()
