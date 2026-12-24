#!/usr/bin/env python3
"""truth.py <study> [change ...]     runs the hidden checks, after all arms

Keeps only the exit codes: the checks print secrets, so their output is thrown away. Refuses a change
for which a row of an arm is missing.
"""
import subprocess
import sys

from arms import ARMS
from common import ENVIRONMENT, MINUTE, Interrupted, Study, copy_program

ANSWERS = {"check": {0: "right", 1: "wrong"}, "requested": {0: "done", 1: "missing"}}


def hidden(study, script, task, repo):
    done = subprocess.run([study.pilot / f"hidden/{script}.sh", task, repo], env=ENVIRONMENT, timeout=60 * MINUTE,
                          stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if done.returncode < 0 or done.returncode > 128:
        raise Interrupted(f"{script}.sh was stopped by a signal")
    return done.returncode


def truth(study, change):
    def work(directory):
        repo = copy_program(study, change["task"], directory, change)
        codes = {script: hidden(study, script, change["task"], repo) for script in ANSWERS}
        return {"change": change["number"], "arm": "truth", "task": change["task"], "commit": change["head"], "exit": codes,
                **{s: ANSWERS[s].get(code, "could not run") for s, code in codes.items()}}
    return study.once(f"{change['number']}.truth", work)


def main():
    study = Study(sys.argv[1])
    for number in sys.argv[2:] or sorted(study.changes):
        missing = [arm for arm in ARMS if study.row(f"{number}.{arm}") is None]
        if missing:
            sys.exit(f"change {number}: no hidden check before the arms {', '.join(missing)} have answered")
        row = truth(study, study.changes[number])
        print(number, row["check"], row["requested"], flush=True)


if __name__ == "__main__":
    try:
        main()
    except Interrupted as e:
        print("interrupted:", e, file=sys.stderr)
        sys.exit(3)
