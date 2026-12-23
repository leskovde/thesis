#!/usr/bin/env python3
"""contract.py <study> [task ...]     contract, permission and recording for each task

A session that sees the old program, the task and instructions/contract.md writes the rules. If they do not compile,
name methods that cannot be recorded or are refused by the gate, it gets the message, at most three tries.
What the gate would *decide* is kept in the row and not told to the writer.
"""
import json
import re
import shutil
import sys

from common import JAVA_HOME, GateRefused, Interrupted, Study, ToolFailure, ask, box, classes, copy_program, fresh
from common import gate, instructions, run, total
from record import app_of, record

TRIES = 3
FIELDS = {"methods", "contracts", "permissions"}
METHOD = re.compile(r"[\w.$]+#([\w$]+|<init>)(\([^()]*\)[^()]+)?")


class Refused(Exception):
    """The form of the rules is not acceptable; the text goes to the writer."""


def write_rules(study, work, task, model, change=None):
    """Returns a row. The rules are in <work>/rules, the recording in <work>/recording if ok."""
    repo = copy_program(study, task, work, change)
    handed_in = work / "rules"
    handed_in.mkdir()
    prompt = instructions("contract", RULES=str(handed_in),
                          METHODS="\n".join(f"- `{m}`" for m in app_of(study, task)["methods"]),
                          ADDITION=instructions("addition-author") if change else "",
                          TASK=(work / "TASK.md").read_text())
    uses, refusals, recording = [], [], None
    # What we make from the rules stays out of the writer's sight: it says what the gate thinks.
    judged = fresh(study.root / "judged" / work.name)
    for number in range(1, TRIES + 1):
        uses.append(ask(study, work, model, number, prompt))
        try:
            rules = compiled(study, task, handed_in, judged / f"try{number}")
            if recording is None or recording["extra"] != rules["methods"]:
                recording = {"extra": rules["methods"], **recorded(study, task, rules["methods"], judged / f"recording{number}"),
                             "trace": str(judged / f"recording{number}/trace.adbg")}
            itself = compare_with_itself(study, task, recording, rules, judged / f"itself{number}")
        except Refused as e:
            refusals.append(str(e))
            prompt = ("The rules cannot be used. Please correct the files. The message:\n\n" + str(e)[-6000:]
                      + "\n\nNothing else has been checked yet.\n")
            continue
        except ToolFailure as e:
            return {"task": task, "ok": False, "reason": "tool failure", "detail": str(e), "refusals": refusals, **total(uses)}
        finally:
            box(study, work, "run", "./gradlew", "--stop")
        return {"task": task, "ok": True, "tries": number, "refusals": refusals, "rules": rules,
                "recording": recording, "itself": itself, "session_seconds": sum(u["seconds"] for u in uses), **total(uses)}
    return {"task": task, "ok": False, "reason": "no contract", "detail": refusals[-1], "refusals": refusals, **total(uses)}


def compiled(study, task, handed_in, out):
    """The rules as the gate wants them, with their classes."""
    shutil.copytree(handed_in, out / "source")
    try:
        rules = json.loads((handed_in / "rules.json").read_text())
    except (OSError, ValueError) as e:
        raise Refused(f"rules.json: {e}") from e
    if not isinstance(rules, dict) or rules.keys() != FIELDS or not all(isinstance(v, list) for v in rules.values()):
        raise Refused("rules.json has to be an object with exactly the lists methods, contracts and permissions")
    if not all(isinstance(m, str) and METHOD.fullmatch(m) for m in rules["methods"]):
        raise Refused("methods has to list names like package.Class#method")
    sources = sorted(handed_in.rglob("*.java"))
    if not sources:
        if rules["contracts"] or rules["permissions"]:
            raise Refused("there are no .java files")
        return {**rules, "classes": None}
    old = ":".join(map(str, classes(study, task, task)))
    done = run([JAVA_HOME / "bin/javac", "-proc:none", "--release", "21", "-cp", old, "-d", out / "classes", *sources])
    if done.returncode:
        raise Refused(done.stderr)
    return {**rules, "classes": str(out / "classes")}


def recorded(study, task, extra, out):
    result = record(study, task, extra, fresh(out))
    names = {m.split("(")[0] for m in extra}
    failed = [f for f in result["failed"] if f.split("(")[0] in names]
    if failed:
        raise Refused("these methods cannot be recorded:\n" + "\n".join(failed))
    return result


def compare_with_itself(study, task, recording, rules, out):
    """The gate on the old program as the new one. Shows whether it accepts the form of the rules, and
    what it would say about somebody who did nothing."""
    old = classes(study, task, task)
    try:
        return gate(study, recording["trace"], old, old, rules, out)
    except GateRefused as e:
        raise Refused(str(e)) from e


def rules_of(study, task):
    return study.once(f"{task}.rules", lambda work: write_rules(study, work, task, "opus"))


if __name__ == "__main__":
    this = Study(sys.argv[1])
    try:
        for name in sys.argv[2:] or sorted({c["task"] for c in this.changes.values()}):
            row = rules_of(this, name)
            print(name, "ok" if row["ok"] else row["reason"], row["tokens"], row["seconds"], "s")
    except Interrupted as e:
        print("interrupted:", e, file=sys.stderr)
        sys.exit(3)
