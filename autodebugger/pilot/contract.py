#!/usr/bin/env python3
"""contract.py <study> [task ...]     contract, permission and recording for each task

A session that sees the old program, the task and instructions/contract.md writes the rules. At most three times
they may be unusable: they do not compile, name methods that cannot be recorded, are refused by the gate, or give no
answer on the old program. The writer gets the message, and hears of methods it added that cannot be compared. Apart from that, a contract that calls every call wrong in the
old program is sent back once with REMARK. What the gate would *decide* is kept in the row and not told to the writer.
"""
import json
import re
import shutil
import sys
from pathlib import Path

from common import JAVA_HOME, GateRefused, Study, ToolFailure, ask, box, classes, copy_program, fresh, full_answer
from common import gate, instructions, run, side_by_side, total
from record import COMPARED, comparable_recording, is_method, survey_all

TRIES = 3
ENOUGH_CALLS = 20
REMARK = """In the old program, every call is wrong according to {names}. A contract judges the call that it is given. It
must not run the program on inputs of its own. If the contract is meant as it is, leave it as it is.
"""
LOST = """You added {names}. No call of it was recorded that can be compared, also not between the old program and itself.
Rules about it, and calls that cannot be compared, stop every program. Better take it off the list, with its rules.
"""
MOST_PROMPTS = 6  # remarks do not use up a try, but they end
FIELDS = {"methods", "contracts", "permissions"}
METHOD = re.compile(r"[\w.$]+#([\w$]+|<init>)(\([^()]*\)[^()]+)?")


class Recording(dict):
    """What the row keeps of a recording, and which method each call belongs to, which it does not keep."""

    def __init__(self, about, names):
        super().__init__(about)
        self.names = names


class Refused(Exception):
    """The form of the rules is not acceptable; the text goes to the writer."""


def write_rules(study, work, task, model, change=None):
    """Returns a row. The rules are in <work>/rules, the recording in judged/ if ok."""
    copy_program(study, task, work, change)
    handed_in = work / "rules"
    handed_in.mkdir()
    prompt = instructions("contract", RULES=str(handed_in),
                          METHODS="\n".join(f"- `{m}`" for m in study.methods(task)) or "None.",
                          ADDITION=instructions("addition-author") if change else "",
                          TASK=(work / "TASK.md").read_text())
    uses, refusals, remarked, told, attempts, recording = [], [], [], [], [], None
    # What we make from the rules stays out of the writer's sight: it says what the gate thinks.
    judged = fresh(study.root / "judged" / work.name)

    def result(**more):
        box(study, work, "run", "./gradlew", "--stop")
        return {"task": task, "refusals": refusals, "remarked": remarked, "told": told, "recordings": attempts,
                "session_seconds": sum(u["seconds"] for u in uses), **total(uses), **more}

    pending_notice = []
    while len(refusals) < TRIES:
        number = len(uses) + 1
        uses.append(ask(study, work, model, number, prompt))
        told.extend(pending_notice)
        pending_notice = []
        lost = []
        try:
            rules = compiled(study, task, handed_in, judged / f"try{number}")
            if recording is None or recording["extra"] != rules["methods"]:
                recording = recorded(study, task, rules["methods"], judged / f"recording{number}", attempts)
            alone = Path(recording["trace"]).parent / "alone"
            lost = [m for m in incomparable(rules["methods"], recording, alone) if m not in told]
            if lost and len(uses) >= MOST_PROMPTS:
                raise Refused("The rules still add methods without comparable calls.")
            itself = compare_with_itself(study, task, recording, rules, judged / f"itself{number}")
            answers = contract_answers(recording, judged / f"itself{number}")
            refuse_silence(answers, judged / f"itself{number}")
        except Refused as e:
            refusals.append(str(e))
            prompt = f"The rules cannot be used. Please correct the files. The message:\n\n{str(e)[-6000:]}\n"
            if lost:
                prompt += "\n" + LOST.format(names=", ".join(lost))
                pending_notice = lost
            continue
        except ToolFailure as e:
            return result(ok=False, reason="tool failure", detail=str(e))
        everywhere = always_wrong(answers)
        remarks = []
        if everywhere and not remarked:
            remarked += everywhere
            remarks.append(REMARK.format(names=", ".join(everywhere)))
        if lost:
            pending_notice = lost
            remarks.append(LOST.format(names=", ".join(lost)))
        if remarks and len(uses) < MOST_PROMPTS:
            prompt = "\n".join(remarks)
            continue
        return result(ok=True, rules=rules, recording=recording, itself=itself, always_wrong=everywhere)
    return result(ok=False, reason="no contract", detail=refusals[-1])


def contract_answers(recording, out):
    """What each contract says about the comparable calls of its method in the old program:
    {name of the rule: [(answer, message), ...]}."""
    found = {}
    for row in full_answer(out)["report"]["facts"]["rows"]:
        for reading in row["contracts"]:
            rule = reading["predicate"]["method"]
            name = f"{rule['className']}#{rule['name']} for {recording.names[row['id']].split('(')[0]}"
            found.setdefault(name, []).append((reading["result"]["answer"], reading["result"]["reason"]))
    return found


def incomparable(added, recording, out):
    """The added methods without one comparable call."""
    rows = full_answer(out)["report"]["facts"]["rows"]
    seen = {name: [r["status"] for r in rows if is_method(name, recording.names[r["id"]])] for name in added}
    return [name for name, found in seen.items() if not any(s in COMPARED for s in found)]


def always_wrong(answers):
    return sorted(name for name, given in answers.items()
                  if len(given) >= ENOUGH_CALLS and all(answer == "DOES_NOT_HOLD" for answer, _ in given))


def refuse_silence(answers, out):
    """Rules without an answer on the old program go back with the message of the tool."""
    messages = []
    for name, given in answers.items():
        reasons = dict.fromkeys(message for answer, message in given if answer == "NO_ANSWER")
        messages += [f"{name} gives no answer on the old program: {m}" for m in list(reasons)[:3]]
    # The gate tries a permission on kept and slightly altered results, and keeps the first message.
    for test in full_answer(out)["report"]["facts"]["tests"]:
        if test["role"] == "PERMISSION" and test["observed"] and test["unanswered"] >= test["observed"] + test["mutations"]:
            rule = test["predicate"]["method"]
            messages.append(f"{rule['className']}#{rule['name']} never gives an answer on results of the old program: "
                            f"{test['silence']}")
    if messages:
        raise Refused("\n".join(messages))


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


def recorded(study, task, extra, out, attempts):
    result = comparable_recording(study, task, list(dict.fromkeys(study.methods(task) + extra)), out, attempts)
    result.pop("itself")  # the same without rules
    names = {m.split("(")[0] for m in extra}
    failed = [f for f in result["failed"] if f.split("(")[0] in names]
    if failed:
        raise Refused("these methods cannot be recorded:\n" + "\n".join(failed))
    names = json.loads((out / "calls.json").read_text())
    return Recording({"extra": extra, **result, "trace": str(out / "trace.adbg")}, names)


def compare_with_itself(study, task, recording, rules, out):
    """The gate on the old program as the new one. Shows whether it accepts the form of the rules, and
    what it would say about somebody who did nothing."""
    old = classes(study, task, task)
    try:
        return gate(study, recording["trace"], old, old, rules, out)
    except GateRefused as e:
        raise Refused(str(e)) from e


def rules_of(study, task):
    return study.once(f"{task}.rules", lambda work: write_rules(study, work, task, "astra"))


def main():
    study = Study(sys.argv[1])
    tasks = sys.argv[2:] or study.tasks
    done = survey_all(study) and side_by_side(study, [lambda t=t: rules_of(study, t) for t in tasks])
    sys.exit(0 if done else 3)


if __name__ == "__main__":
    main()
