#!/usr/bin/env python3
"""record.py <study> [task ...]     which of the listed methods can be checked at all?

Runs the unchanged program of each task with the operations and the seed of the protocol, records the methods that
apps.json lists, and compares the old program with itself. From these rows (<task>.survey) follows one row,
`methods`, by a rule that was fixed before any recording of the pilot:

- The calls of a method are counted over all tasks of its program together. If it was called and not one call is
  comparable, it is taken off the list for all these tasks. One comparable call in one task keeps it for all.
- If not one call of a recording is comparable, the task is recorded again, at most RECORDINGS times in all. That is done
  before anybody judges a contract, and each attempt is in the row.
- A method that is not called in the recording of a task is ignored for this task.
"""
import json
import subprocess
import sys
import threading
from collections import Counter

from common import ENVIRONMENT, JAVA_HOME, MINUTE, Study, ToolFailure, classes, fresh, full_answer
from common import gate, method_name, repository, sha256, side_by_side, task_dir, tool, write_json

OPERATIONS = 1000
RECORDINGS = 3
COMPARED = ("CHANGED", "UNCHANGED")
JAVA = str(JAVA_HOME / "bin/java")
NO_RULES = {"contracts": [], "permissions": [], "classes": None}


def seed(task):
    return 9 + int(task[1:])


def program_of(study, task):
    return repository(task_dir(study, task)).name


def app_of(study, task):
    return study.apps[program_of(study, task)]


def is_method(listed, method):
    """Whether a name from a list, with or without a descriptor, means this method."""
    return listed in (method, method.split("(")[0])


def record(study, task, methods, out):
    """Records into <out>/trace.adbg. Returns counts, and the methods that could not be recorded."""
    app, old = app_of(study, task), classes(study, task, task)
    data = out / "data"
    data.mkdir()
    values = {"seed": seed(task), "operations": OPERATIONS, "directory": data}
    command = [JAVA, *app["options"], "-cp", ":".join(map(str, old)), app["main"],
               *(a.format(**values) for a in app["arguments"])]
    trace, agent = out / "trace.adbg", study.root / "tool/auto-debugger-agent.jar"
    with open(out / "program.txt", "w") as log:
        try:
            if app.get("control"):
                attach(app, command, agent, trace, methods, log)
            else:
                options = ",".join([f"trace={trace}", "rate=1000000", "queue=100000", *(f"probe={m}" for m in methods)])
                command.insert(1, f"-javaagent:{agent}={options}")
                subprocess.run(command, stdout=log, stderr=log, timeout=30 * MINUTE, check=True, env=ENVIRONMENT)
        except (OSError, subprocess.SubprocessError) as e:
            raise ToolFailure(f"recording {task}: {e}") from e
    result = {"seed": values["seed"], "operations": OPERATIONS, "methods": methods, **count(study, trace, methods)}
    write_json(out / "recording.json", result)
    return result


def comparable_recording(study, task, methods, out, attempts):
    """Records into <out>, again if no call is comparable with itself. Adds a line per recording to attempts. The
    comparison without rules is in <out>/alone; if the last recording is no better, it is used all the same."""
    for number in range(1, RECORDINGS + 1):
        attempt = {"calls": None, "comparable": None, "sha256": None, "reason": None}
        attempts.append(attempt)
        try:
            result = record(study, task, methods, fresh(out))
            attempt.update(calls=result["calls"], sha256=result["sha256"])
            old = classes(study, task, task)
            itself = gate(study, out / "trace.adbg", old, old, NO_RULES, out / "alone")
        except ToolFailure as e:
            attempt["reason"] = str(e)[:300]
            raise
        rows = full_answer(out / "alone")["report"]["facts"]["rows"]
        comparable = sum(r["status"] in COMPARED for r in rows)
        reasons = Counter(r["reason"][:300] for r in rows if r["status"] not in COMPARED)
        attempt.update(comparable=comparable, reason=reasons.most_common(1)[0][0] if reasons else None)
        if comparable:
            break
    return {**result, "itself": itself}


def attach(app, command, agent, trace, methods, log):
    """Lets the program warm up, attaches, runs the operations and detaches."""
    control = app["control"]
    pipes = {"stdin": subprocess.PIPE, "stdout": subprocess.PIPE, "stderr": log, "text": True, "env": ENVIRONMENT}

    def say(process, line, answer):
        if line:
            process.stdin.write(line + "\n")
            process.stdin.flush()
        for reply in process.stdout:
            log.write(reply)
            if reply.startswith(answer):
                return
        raise subprocess.SubprocessError(f"no answer to '{line}'; see program.txt")

    with subprocess.Popen(command, **pipes) as program:
        alarm = threading.Timer(30 * MINUTE, program.kill)
        alarm.start()
        try:
            say(program, None, control["ready"])
            say(program, control["run"].format(n=app["warm_up"]), control["done"])
            with subprocess.Popen([JAVA, "-jar", agent, str(program.pid), trace, "--rate", "1000000",
                                   "--queue", "100000", *methods], **pipes) as recorder:
                say(recorder, "help", "commands:")  # answered once all methods are being recorded
                say(program, control["run"].format(n=OPERATIONS), control["done"])
                say(recorder, "detach", "detached:")
            program.stdin.write(control["stop"] + "\n")
            program.stdin.close()
            program.wait(MINUTE)
        finally:
            alarm.cancel()
            program.kill()


def count(study, trace, methods):
    calls, offset = [], 0
    while True:
        done = tool(study, "calls", trace, "--offset", offset, "--limit", 500, "--json")
        if done.returncode:
            raise ToolFailure(f"cannot read the recording: {done.stderr[-500:]}")
        page = json.loads(done.stdout)
        calls += page["calls"]
        offset += 500
        if offset >= page["total"]:
            break
    coverage = page["coverage"]
    write_json(trace.with_name("calls.json"), {c["id"]: c["method"] for c in calls})
    return {"calls": len(calls), "with_gaps": sum(not c["complete"] for c in calls),
            "dropped": int(coverage["dropped"]), "ended": coverage["ended"],
            "per_method": {m: sum(is_method(m, c["method"]) for c in calls) for m in methods},
            "failed": [f"{method_name(g['method'])}: {g['reason']}" for g in coverage["gaps"] if g["tag"] == "ProbeFailed"],
            "bytes": trace.stat().st_size, "sha256": sha256(trace)}


def survey(study, task):
    """What the recording of the listed methods is worth for this task."""
    def work(_):
        program, listed = program_of(study, task), app_of(study, task)["methods"]
        out, attempts = study.root / "judged" / f"{task}.survey", []
        try:
            result = comparable_recording(study, task, listed, out, attempts)
            itself = result.pop("itself")
        except ToolFailure as e:
            return {"task": task, "program": program, "ok": False, "reason": "tool failure", "detail": str(e),
                    "recordings": attempts}
        methods = {}
        names = json.loads((out / "calls.json").read_text())
        rows = full_answer(out / "alone")["report"]["facts"]["rows"]
        for name in listed:
            mine = [r for r in rows if is_method(name, names[r["id"]])]
            bad = [r["reason"] for r in mine if r["status"] not in COMPARED]
            methods[name] = {"calls": result["per_method"][name], "comparable": len(mine) - len(bad),
                             "reason": bad[0][:300] if bad else None}
        (out / "trace.adbg").unlink()  # the contracts get recordings of their own
        return {"task": task, "program": program, "ok": True, "methods": methods, "recording": result, "itself": itself,
                "recordings": attempts}
    return study.once(f"{task}.survey", work)


def method_list(study):
    """The methods to record for each task, from the rows of the survey."""
    rows = [study.row(f"{task}.survey") for task in study.tasks]
    removed, recorded, ignored = {}, {}, {}
    for program in sorted({r["program"] for r in rows}):
        good = [r["methods"] for r in rows if r["program"] == program and r["ok"]]
        for name in study.apps[program]["methods"]:
            calls, comparable = (sum(m[name][k] for m in good) for k in ("calls", "comparable"))
            if calls and not comparable:
                reason = next(m[name]["reason"] for m in good if m[name]["reason"])
                removed.setdefault(program, {})[name] = {"calls": calls, "tasks": len(good), "reason": reason}
    for row in rows:
        left = [m for m in study.apps[row["program"]]["methods"] if m not in removed.get(row["program"], {})]
        silent = [m for m in left if row["ok"] and not row["methods"][m]["calls"]]
        recorded[row["task"]] = [m for m in left if m not in silent]
        ignored[row["task"]] = silent
    return {"removed": removed, "recorded": recorded, "ignored": ignored}


def survey_all(study):
    """All surveys and the list; True if nothing interrupted them."""
    if not side_by_side(study, [lambda t=t: survey(study, t) for t in study.tasks]):
        return False
    return side_by_side(study, [lambda: study.once("methods", lambda _: method_list(study))])


def main():
    study = Study(sys.argv[1])
    if sys.argv[2:]:
        sys.exit(0 if side_by_side(study, [lambda t=t: survey(study, t) for t in sys.argv[2:]]) else 3)
    done = survey_all(study)
    if done:
        print(json.dumps({k: study.row("methods")[k] for k in ("removed", "ignored")}, indent=1))
    sys.exit(0 if done else 3)


if __name__ == "__main__":
    main()
