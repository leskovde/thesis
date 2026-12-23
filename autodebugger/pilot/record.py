#!/usr/bin/env python3
"""record.py <study> <task> [method ...]     tries a recording and prints what it is worth

Runs the unchanged program with the operations and the seed of the protocol, records the listed methods
of the program (apps.json) and any others that are named, and compares the old program with itself.
Whatever is not comparable here stops every change in arm D.
"""
import collections
import json
import subprocess
import sys
import threading

from common import ENVIRONMENT, JAVA_HOME, MINUTE, Study, ToolFailure, classes, fresh, gate, repository
from common import sha256, task_dir, tool, write_json

OPERATIONS = 1000
JAVA = str(JAVA_HOME / "bin/java")
NO_RULES = {"contracts": [], "permissions": [], "classes": None}


def seed(task):
    return 9 + int(task[1:])


def app_of(study, task):
    name = repository(task_dir(study, task)).name
    return study.apps[name]


def record(study, task, extra, out):
    """Records into <out>/trace.adbg. Returns counts, and the methods that could not be recorded."""
    app, old = app_of(study, task), classes(study, task, task)
    methods = list(dict.fromkeys(app["methods"] + extra))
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


def name(method):
    return f"{method['className']}#{method['name']}{method['descriptor']}"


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
    recorded = collections.Counter(c["method"].split("(")[0] for c in calls)
    return {"calls": len(calls), "with_gaps": sum(not c["complete"] for c in calls),
            "dropped": int(coverage["dropped"]), "ended": coverage["ended"],
            "per_method": {m: recorded[m.split("(")[0]] for m in methods},
            "failed": [f"{name(g['method'])}: {g['reason']}" for g in coverage["gaps"] if g["tag"] == "ProbeFailed"],
            "bytes": trace.stat().st_size, "sha256": sha256(trace)}


def main():
    study, task, extra = Study(sys.argv[1]), sys.argv[2], sys.argv[3:]
    out = fresh(study.root / "tries" / task)
    result = record(study, task, extra, out)
    print(json.dumps(result, indent=1))
    old = classes(study, task, task)
    itself = gate(study, out / "trace.adbg", old, old, NO_RULES, out / "itself")
    print("the old program against itself:", json.dumps(itself, indent=1))


if __name__ == "__main__":
    main()
