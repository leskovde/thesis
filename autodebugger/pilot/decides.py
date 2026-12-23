#!/usr/bin/env python3
"""decides.py <study> [change ...]     does the call that an arm shows settle the matter for a person?

Runs after the arms. A session per change and call that a stop shows; if several arms show the same call, there is one
session. It sees the task, the change and the call, and is not told of arms, reasons or hidden results.
What it calls unclear goes into <study>/unclear.md, to be settled in notes.tsv.
"""
import shutil
import sys
from pathlib import Path

from arms import ARMS
from common import Study, answered, copy_program, instructions, side_by_side

ANSWERS = ("decides", "does not decide", "unclear")


def shown_calls(study, number):
    """The calls that stops of this change show, by name."""
    rows = [study.row(f"{number}.{arm}") for arm in ARMS]
    if None in rows:
        sys.exit(f"change {number}: not all arms have answered")
    return {r["shown"]["name"]: r["shown"]["file"] for r in rows if r["answer"] == "stop" and r["shown"]}


def judge_call(study, change, name, file):
    def work(directory):
        copy_program(study, change["task"], directory, change)
        shutil.copy(file, directory / "call.txt")
        given, cost = answered(study, directory, instructions(
            "decides", CALL=str(directory / "call.txt"), ANSWER=str(directory / "answer.json"),
            TASK=(directory / "TASK.md").read_text()))
        known = given and given["answer"] in ANSWERS
        return {"change": change["number"], "arm": "shown", "task": change["task"], "commit": change["head"],
                "name": name, "answer": given["answer"] if known else "unclear",
                "comment": str(given and given["reason"]), "own": cost}
    return study.once(f"{change['number']}.shown.{name}", work)


def unclear_list(study):
    parts = ["# Calls that a person has to judge\n",
             "Could you tell from the task and this call alone whether what the new program does here is wanted or a mistake?",
             "Write a line into `notes.tsv` for each, with tabs: `call`, its name, `decides` or `does not decide`.\n"]
    for file in sorted((study.root / "rows").glob("*.shown.*.json")):
        row = study.row(file.stem)
        if row["answer"] == "unclear":
            place = study.root / "s" / row["key"]
            call = (place / "call.txt").read_text()
            parts += [f"## {row['key']}\n", f"Why it is unclear: {row['comment']}\n", "**Task**\n",
                      *("> " + line for line in (place / "TASK.md").read_text().splitlines()), "",
                      f"**Call**, complete in [call.txt]({place / 'call.txt'})\n",
                      "```", call.split("== Before the call ==")[0].strip()[:3000], "```\n"]
    (study.root / "unclear.md").write_text("\n".join(parts))
    return sum(p.startswith("## ") for p in parts)


def main():
    study = Study(Path(sys.argv[1]))
    calls = [(study.changes[n], name, file) for n in sys.argv[2:] or sorted(study.changes)
             for name, file in shown_calls(study, n).items()]
    done = side_by_side(study, [lambda c=c: judge_call(study, *c) for c in calls])
    print(unclear_list(study), "for a person, see", study.root / "unclear.md")
    sys.exit(0 if done else 3)


if __name__ == "__main__":
    main()
