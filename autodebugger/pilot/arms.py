#!/usr/bin/env python3
"""arms.py <study> [--only arm,arm] [change ...]     lets every arm judge the changes, e.g. 02 07

Contracts first, then per change and arm one row in <study>/rows/<change>.<arm>.json. Continues where an earlier
run stopped. If a usage limit or a signal interrupts it, it stops with exit code 3; start it again later.
"""
import json
import sys
from concurrent.futures import ThreadPoolExecutor

from common import GateRefused, Interrupted, Study, ToolFailure, ask, box, classes, copy_program, fresh, gate
from common import instructions, stopped, total
from contract import rules_of, write_rules

# The options of the gate that make the difference between the arms.
GENERATED = {"generate": 5, "seed": 1}
GATE_ARMS = {"C": GENERATED, "C-throws": {**GENERATED, "includeThrows": True}, "D": {}, "D-author": {}}
ARMS = ["A", "B", *GATE_ARMS]


def tests(study, change, work):
    """Arm A: the visible checks of the repository."""
    copy_program(study, change["task"], work, change)
    done = box(study, work, "run", "./gradlew", "check", "--console=plain")
    box(study, work, "run", "./gradlew", "--stop")
    if done.returncode == 0:
        return {"answer": "accept", "reasons": {}, "first": None, "counts": {}}
    return stopped("visible checks fail", done.stdout + done.stderr)


def review(study, change, work):
    """Arm B: a session with the task, the change and the repository."""
    copy_program(study, change["task"], work, change)
    answer = work / "answer.json"
    prompt = instructions("review", ANSWER=str(answer), TASK=(work / "TASK.md").read_text())
    uses = []
    for number in (1, 2, 3):
        uses.append(ask(study, work, "opus", number, prompt))
        verdict = review_answer(answer)
        if verdict:
            break
        prompt = f'Please write your decision into {answer}, as {{"answer": "accept" or "stop", "reason": "..."}}.'
    box(study, work, "run", "./gradlew", "--stop")
    return {**(verdict or stopped("no answer", "")), "own": total(uses)}


def review_answer(file):
    try:
        given = json.loads(file.read_text())
        if given["answer"] == "accept":
            return {"answer": "accept", "reasons": {}, "first": None, "counts": {}, "comment": str(given["reason"])}
        return stopped("reviewer", str(given["reason"])) if given["answer"] == "stop" else None
    except (OSError, ValueError, KeyError, TypeError):
        return None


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
        about = {"change": change["number"], "arm": arm, "task": change["task"], "author": change["author"]}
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
    arguments = sys.argv[1:]
    arms = ARMS
    if "--only" in arguments:
        at = arguments.index("--only")
        arms = arguments[at + 1].split(",")
        del arguments[at:at + 2]
    study = Study(arguments[0])
    (study.root / "stopped").unlink(missing_ok=True)
    changes = [study.changes[n] for n in arguments[1:] or sorted(study.changes)]

    def guarded(job):
        try:
            row = job()
            print(row["key"], row.get("answer") or ("ok" if row["ok"] else row["reason"]), f"{row['seconds']:.0f} s",
                  list(row.get("reasons", {})), flush=True)
            return True
        except Interrupted as e:
            (study.root / "stopped").touch()
            print("interrupted:", e, file=sys.stderr, flush=True)
            return False

    with ThreadPoolExecutor(2) as pool:
        jobs = []
        if set(arms) & {"C", "C-throws", "D"}:
            jobs = [lambda t=t: rules_of(study, t) for t in sorted({c["task"] for c in changes})]
        done = all(pool.map(guarded, jobs))
        if done:
            jobs = [lambda c=c, a=a: judged(study, c, a) for c in changes for a in arms]
            done = all(list(pool.map(guarded, jobs)))
    sys.exit(0 if done else 3)


if __name__ == "__main__":
    main()
