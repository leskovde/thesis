#!/usr/bin/env python3
"""arms.py <study> <changes.tsv> [--expect N] [--only arm,arm] [change ...]     lets every arm judge the changes

Refuses to start unless the table has 30 changes, or N if --expect says so, and each submission is the commit in the
table. Survey and contracts first if they are missing, then per change and arm one row in
<study>/rows/<change>.<arm>.json. Continues where an earlier run stopped. If a usage limit or a signal interrupts it, it
stops with exit code 3; start it again later.
"""
import argparse
import shutil
import sys

from common import HERE, GateRefused, Study, ToolFailure, answered, box, classes, copy_program, fresh, gate
from common import instructions, side_by_side, stopped
from contract import rules_of, write_rules
from record import app_of, survey_all

# The options of the gate that make the difference between the arms.
GENERATED = {"generate": 5, "seed": 1}
GATE_ARMS = {"C": GENERATED, "C-throws": {**GENERATED, "includeThrows": True}, "D": {}, "D-author": {}}
ARMS = ["A", "B", *GATE_ARMS]
PLANNED = 30


def tests(study, change, work):
    """Arm A: the visible checks of the repository."""
    copy_program(study, change["task"], work, change)
    done = box(study, work, "run", "./gradlew", "check", "--console=plain")
    box(study, work, "run", "./gradlew", "--stop")
    if done.returncode == 0:
        return {"answer": "accept", "reasons": {}, "first": None, "counts": {}, "shown": None}
    return stopped("visible checks fail", done.stdout + done.stderr)


def review(study, change, work):
    """Arm B: a session with the task, the change and the repository."""
    copy_program(study, change["task"], work, change)
    given, cost = answered(study, work, instructions(
        "review", START=start_command(app_of(study, change["task"]), work), ANSWER=str(work / "answer.json"),
        TASK=(work / "TASK.md").read_text()))
    if given and given["answer"] == "accept":
        row = {"answer": "accept", "reasons": {}, "first": None, "counts": {}, "shown": None, "comment": str(given["reason"])}
    elif given and given["answer"] == "stop":
        row = stopped("reviewer", str(given["reason"]))
    else:
        row = stopped("no answer", str(given))
    return {**row, "own": cost}


def start_command(app, work):
    """How to start the program with its simulated users. SEED and OPERATIONS are left to the reader."""
    shutil.copy(HERE / "classpath.gradle", work)
    path = (f"$(./gradlew -q --no-configuration-cache -I {work / 'classpath.gradle'} printClassPath"
            " | sed -n 's/^CLASSPATH //p' | paste -sd: -)")
    values = {"seed": "SEED", "operations": "OPERATIONS", "directory": "$(mktemp -d)"}
    arguments = " ".join(a.format(**values) for a in app["arguments"])
    command = f'"$JAVA_HOME/bin/java" {" ".join(app["options"])} \\\n  -cp "{path}" \\\n  {app["main"]} {arguments}'
    control = app.get("control")
    if control:
        command = f"printf '{control['run'].format(n='OPERATIONS')}\\n{control['stop']}\\n' | " + command
    return command


def judge(study, change, work, arm):
    """Arms C and D. The rules are those of the task, or of the author of the change."""
    own = {}
    if arm == "D-author":
        source = f"{change['number']}.{arm}"
        rules = write_rules(study, work, change["task"], change["author"], change)
        own = {"own": {k: rules[k] for k in ("tokens", "dollars", "models", "prompts")}, "rules": rules}
    else:
        source, rules = f"{change['task']}.rules", study.row(f"{change['task']}.rules")
    if not rules["ok"]:
        return {**stopped(rules["reason"], rules["detail"]), "rules_from": source, **own}
    old = classes(study, change["task"], change["task"])
    new = classes(study, change["number"], change["task"], change)
    out = study.root / "judged" / work.name
    if arm != "D-author":  # there write_rules made it
        fresh(out)
    answer = gate(study, rules["recording"]["trace"], old, new, rules["rules"], out / "gate", **GATE_ARMS[arm])
    return {**answer, "rules_from": source, **own}


def judged(study, change, arm):
    def work(directory):
        about = {"change": change["number"], "arm": arm, "task": change["task"], "author": change["author"],
                 "commit": change["head"]}
        try:
            if arm == "A":
                row = tests(study, change, directory)
            elif arm == "B":
                row = review(study, change, directory)
            else:
                row = judge(study, change, directory, arm)
        except ToolFailure as e:
            kind = "the gate" if isinstance(e, GateRefused) else "a tool"
            row = stopped("tool failure", f"{kind}: {e}")
        return {**about, **row}
    return study.once(f"{change['number']}.{arm}", work)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("study")
    parser.add_argument("table")
    parser.add_argument("changes", nargs="*")
    parser.add_argument("--expect", type=int, default=PLANNED)
    parser.add_argument("--only", default=",".join(ARMS))
    given = parser.parse_args()
    study = Study(given.study)
    study.start(given.table, given.expect)
    arms = given.only.split(",")
    changes = [study.changes[n] for n in given.changes or sorted(study.changes)]
    done = survey_all(study)
    if set(arms) & {"C", "C-throws", "D"}:
        tasks = sorted({c["task"] for c in changes})
        done = done and side_by_side(study, [lambda t=t: rules_of(study, t) for t in tasks])
    done = done and side_by_side(study, [lambda c=c, a=a: judged(study, c, a) for c in changes for a in arms])
    sys.exit(0 if done else 3)


if __name__ == "__main__":
    main()
