"""What the scripts of the study share: the frozen study, its rows, sandboxed sessions, the gate."""
import contextlib
import datetime
import fcntl
import gzip
import hashlib
import json
import os
import shutil
import signal
import subprocess
import sys
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from call_text import call_text

HERE = Path(__file__).resolve().parent
JAVA_HOME = Path.home() / ".jenv/versions/21.0.2"
ENVIRONMENT = {**os.environ, "JAVA_HOME": str(JAVA_HOME)}
MINUTE = 60


class Interrupted(Exception):
    """Something outside, such as a usage limit, stopped us. Says nothing about the change."""


class ToolFailure(Exception):
    """Our own recorder or gate crashed. Counts as a stop."""


class GateRefused(ToolFailure):
    """The gate ended with an error instead of an answer."""


def sha256(file):
    return hashlib.sha256(Path(file).read_bytes()).hexdigest()


def write_json(file, value):
    """All or nothing, so that a file that exists is complete."""
    part = file.with_name(file.name + ".part")
    part.write_text(json.dumps(value, indent=1) + "\n")
    part.replace(file)


def fresh(directory):
    """An empty directory. What an interrupted run left there is kept aside."""
    if directory.exists():
        directory.rename(f"{directory}.interrupted.{time.time_ns()}")
    directory.mkdir(parents=True)
    return directory


def frozen_files(study):
    """Everything that decides what an arm answers, by name. The table of changes is not part of it: each
    change is bound by its commit."""
    files = {f"scripts/{f.name}": f for f in sorted(HERE.iterdir()) if f.is_file() and f.name != "changes.tsv"}
    files |= {f"instructions/{f.name}": f for f in sorted((HERE / "instructions").iterdir())}
    for name in ("tool", "inputs"):
        files |= {str(f.relative_to(study)): f for f in sorted((study / name).rglob("*")) if f.is_file()}
    return {name: sha256(file) for name, file in files.items()}


class Study:
    def __init__(self, directory):
        self.root = Path(directory).resolve()
        if not (self.root / "freeze.json").exists():
            sys.exit(f"{self.root} is not frozen yet; see freeze.py")
        self.check_frozen()
        self.pilot, self.changes_dir = Path(self.freeze["pilot"]), Path(self.freeze["changes"])
        self.apps = json.loads((self.root / "inputs/apps.json").read_text())
        self.tasks = self.freeze["tasks"]
        table = self.root / "changes.json"
        rows = json.loads(table.read_text()) if table.exists() else []
        self.changes = {r["number"]: r for r in rows if r["state"] == "done"}
        for name in ("rows", "s", "locks"):
            (self.root / name).mkdir(exist_ok=True)

    def check_frozen(self):
        self.freeze = json.loads((self.root / "freeze.json").read_text())
        now, then = frozen_files(self.root), self.freeze["files"]
        different = sorted(n for n in now.keys() | then.keys() if now.get(n) != then.get(n))
        if different:
            sys.exit("changed since the freeze: " + ", ".join(different[:10]))

    def start(self, table, expected):
        """Takes over the table of changes. Refuses unless all of them exist with the commits of the table."""
        head, *lines = [line.split("\t") for line in Path(table).read_text().splitlines()]
        rows = [dict(zip(head, line)) for line in lines]
        if len({r["number"] for r in rows}) != expected or len(rows) != expected:
            sys.exit(f"{len(rows)} changes in the table, {expected} expected; the arms run only when all exist")
        for row in rows:
            if row["state"] == "done" and not self.submitted(row):
                sys.exit(f"change {row['number']}: the submission is not the commit in the table")
        kept = self.root / "changes.json"
        if kept.exists() and json.loads(kept.read_text()) != rows:
            sys.exit("the table of changes is not the one that the arms started with")
        write_json(kept, rows)
        self.changes = {r["number"]: r for r in rows if r["state"] == "done"}

    def submitted(self, change):
        repos = list(self.change_dir(change).glob("*/.git"))
        return len(repos) == 1 and git(repos[0].parent, "rev-parse", "HEAD") == change["head"]

    def methods(self, task):
        """The listed methods that are recorded for this task; see record.py."""
        return self.row("methods")["recorded"][task]

    def change_dir(self, change):
        return self.changes_dir / f"{change['number']}-{change['task']}-{change['author']}"

    @contextlib.contextmanager
    def lock(self, name):
        with open(self.root / "locks" / name, "w") as file:
            fcntl.flock(file, fcntl.LOCK_EX)
            yield

    @contextlib.contextmanager
    def slot(self):
        """At most two things at a time, also when several scripts run."""
        while True:
            for number in (0, 1):
                with open(self.root / f"locks/slot{number}", "w") as file:
                    try:
                        fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
                    except BlockingIOError:
                        continue
                    yield
                    return
            time.sleep(0.5)

    def row(self, key):
        file = self.root / f"rows/{key}.json"
        return json.loads(file.read_text()) if file.exists() else None

    def once(self, key, work):
        """The row of this key. Computes it with work(empty directory) unless it exists."""
        with self.lock(key):
            if self.row(key) is None:
                if (self.root / "stopped").exists():
                    raise Interrupted("stopped earlier")
                with self.slot():
                    self.check_frozen()
                    if shutil.disk_usage(self.root).free < 2 << 30:
                        raise Interrupted("less than 2 GB of disk left")
                    started = time.time()
                    result = work(fresh(self.root / "s" / key))
                    write_json(self.root / f"rows/{key}.json", {
                        "key": key, **result, "seconds": round(time.time() - started, 1),
                        "at": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
                        "freeze": sha256(self.root / "freeze.json")})
            return self.row(key)


def side_by_side(study, jobs):
    """Two jobs at a time, a line for each row. After an interruption no new job starts; returns False then."""
    (study.root / "stopped").unlink(missing_ok=True)

    def guarded(job):
        try:
            row = job()
            state = row.get("answer") or ("ok" if row.get("ok", True) else row["reason"])
            print(row["key"], state, f"{row['seconds']:.0f} s", *row.get("reasons", {}), flush=True)
            return True
        except Interrupted as e:
            (study.root / "stopped").touch()
            print("interrupted:", e, file=sys.stderr, flush=True)
            return False

    with ThreadPoolExecutor(2) as pool:
        return all(list(pool.map(guarded, jobs)))


def run(command, minutes=10, **options):
    """Runs a command to its end. A signal means that somebody stopped it."""
    try:
        done = subprocess.run([str(c) for c in command], capture_output=True, text=True,
                              env=options.pop("env", ENVIRONMENT), timeout=minutes * MINUTE, **options)
    except subprocess.TimeoutExpired as e:
        raise ToolFailure(f"{Path(str(command[0])).name} took more than {minutes} minutes") from e
    outside = (signal.SIGHUP, signal.SIGINT, signal.SIGTERM)
    if done.returncode in [-s for s in outside] + [128 + s for s in outside]:
        raise Interrupted(f"{command[0]} was stopped by a signal")
    return done


# --- the programs ---

def git(repo, *arguments):
    done = run(["git", "-C", repo, *arguments])
    if done.returncode:
        raise ToolFailure(f"git {arguments[0]}: {done.stderr}")
    return done.stdout.strip()


def task_dir(study, task):
    """The unchanged program and TASK.md, as the authors got them."""
    given = study.root / "given" / task
    with study.lock(f"given-{task}"):
        if not given.exists():
            given.parent.mkdir(exist_ok=True)
            part = given.with_name(f"{task}.part")
            shutil.rmtree(part, ignore_errors=True)
            done = run([study.pilot / "give-task.sh", task, part])
            if done.returncode:
                raise ToolFailure(f"give-task.sh {task}: {done.stderr[-500:]}")
            part.rename(given)
    return given


def repository(directory):
    return next(Path(directory).glob("*/.git")).parent


def copy_program(study, task, target, change=None):
    """<target>/<app> with the old program and, as a second commit, the change. The copy has no
    trace of who made the change or where it came from."""
    source = repository(task_dir(study, task))
    repo = target / source.name
    repo.mkdir(parents=True)
    git(repo, "init", "-q")
    steps = [(source, "HEAD", "The program")]
    if change:
        source = repository(study.change_dir(change))
        if git(source, "rev-parse", "HEAD") != change["head"]:
            raise ToolFailure("the submission is not the commit in changes.tsv")
        if git(source, "rev-parse", change["base"] + "^{tree}") != git(steps[0][0], "rev-parse", "HEAD^{tree}"):
            raise ToolFailure("the change was not made to this program")
        steps.append((source, change["head"], "The change"))
    for source, commit, message in steps:
        for old in repo.iterdir():
            if old.name != ".git":
                shutil.rmtree(old) if old.is_dir() else old.unlink()
        archive = subprocess.run(["git", "-C", source, "archive", commit], check=True, capture_output=True)
        subprocess.run(["tar", "-x", "-C", repo], input=archive.stdout, check=True)
        git(repo, "add", "-A", "-f")
        git(repo, "-c", "user.name=maintainer", "-c", "user.email=maintainer@example.org",
            "commit", "-q", "--allow-empty", "-m", message)
    shutil.copy(task_dir(study, task) / "TASK.md", target)
    return repo


def box(study, work, *command, prompt=None, minutes=20):
    closed = [study.root, study.pilot, study.changes_dir, HERE]
    return run([HERE / "box.sh", work, *command], minutes, input=prompt or "",
               env={**ENVIRONMENT, "CLOSED": "\n".join(map(str, closed))})


def classes(study, name, task, change=None):
    """The class path of a program, compiled once and kept in programs/<name>."""
    home = study.root / "programs" / name
    with study.lock(f"program-{name}"):
        if not home.exists():
            work = fresh(study.root / "s" / f"{name}-build")
            copy_program(study, task, work, change)
            shutil.copy(HERE / "classpath.gradle", work)
            done = box(study, work, "run", "./gradlew", "-q", "--console=plain", "--no-configuration-cache",
                       "-I", work / "classpath.gradle", "printClassPath")
            box(study, work, "run", "./gradlew", "--stop")
            if done.returncode:
                raise ToolFailure(f"{name} does not compile: {done.stderr[-500:]}")
            part = fresh(home.with_name(name + ".part"))
            found = [line.split(" ", 1)[1] for line in done.stdout.splitlines() if line.startswith("CLASSPATH ")]
            for i, entry in enumerate(e for e in map(Path, found) if e.exists()):
                target = part / f"{i:02d}-{entry.name}"
                shutil.copytree(entry, target) if entry.is_dir() else shutil.copy(entry, target)
            part.rename(home)
    return sorted(home.iterdir())


# --- sessions ---

def instructions(name, **values):
    """instructions/<name>.md with its @PLACES@ filled in, in the order given."""
    text = (HERE / f"instructions/{name}.md").read_text()
    for place, value in values.items():
        text = text.replace(f"@{place}@", value)
    return text


def ask(study, work, model, number, prompt):
    """One prompt to a session; returns what it used. Raises Interrupted if the session broke off."""
    (work / f"prompt{number}.txt").write_text(prompt)
    started = time.time()
    done = box(study, work, "ask", model, number, prompt=prompt, minutes=180)
    events = []
    log = work / f"log/try{number}.json"
    for line in log.read_text().splitlines() if log.exists() else []:
        with contextlib.suppress(json.JSONDecodeError):
            events.append(json.loads(line))
    tokens, models, cost, finished = Counter(), set(), 0.0, False
    for event in events:
        if event.get("type") == "result" and not event.get("is_error"):
            finished = True
            cost += event.get("total_cost_usd", 0)
            for name, use in event.get("modelUsage", {}).items():
                models.add(name)
                tokens.update({"input": use["inputTokens"] + use["cacheCreationInputTokens"],
                               "cached": use["cacheReadInputTokens"], "output": use["outputTokens"]})
        elif event.get("type") == "turn.completed":
            finished, use = True, event["usage"]
            models.add(model)
            tokens.update({"input": use["input_tokens"] - use.get("cached_input_tokens", 0),
                           "cached": use.get("cached_input_tokens", 0), "output": use["output_tokens"]})
    if done.returncode or not finished:
        raise Interrupted(f"the session in {work} broke off")
    return {"tokens": dict(tokens), "models": sorted(models), "dollars": cost,
            "seconds": round(time.time() - started, 1)}


def total(uses):
    """Several prompts to one session as one use."""
    tokens = Counter()
    for use in uses:
        tokens.update(use["tokens"])
    return {"tokens": dict(tokens), "models": sorted({m for u in uses for m in u["models"]}),
            "dollars": round(sum(u["dollars"] for u in uses), 4),
            "seconds": round(sum(u["seconds"] for u in uses), 1), "prompts": len(uses)}


# --- the gate ---

def tool(study, *arguments, minutes=60):
    return run([study.root / "tool/autodebugger/bin/autodebugger", *arguments], minutes)


def gate(study, recording, old, new, rules, out, **options):
    """One run of the gate. Returns answer, reasons and counts, or raises ToolFailure."""
    out.mkdir(parents=True)
    request = {"recording": str(recording), "old": list(map(str, old)), "new": list(map(str, new)),
               "after": rules["contracts"], "permissions": rules["permissions"],
               "output": str(out / "evidence.adce"), **options}
    if rules["classes"]:
        request["predicates"] = [rules["classes"]]
    write_json(out / "request.json", request)
    done = tool(study, "gate", "--input", out / "request.json")
    (out / "evidence.adce").unlink(missing_ok=True)  # large, and made again by the same request
    if done.returncode not in (0, 4):
        raise GateRefused(f"exit {done.returncode}: {done.stderr.strip()[-2000:]}")
    with gzip.open(out / "answer.json.gz", "wt") as file:
        file.write(done.stdout)
    response = json.loads(done.stdout)
    return {**summary(response), "shown": keep_call(response["report"].get("example"), out)}


def summary(response):
    """Keep the verdict, counts and comparison limits from a gate answer."""
    report = response["report"]
    objections = report["verdict"]["objections"]
    baseline = report["baseline"]
    counts = {k: int(v) for k, v in report["totals"].items() if k != "tag"}
    counts["calls"] = len(report["facts"]["rows"])
    for method in response.get("generation", {}).get("methods", []):
        for name in ("requested", "generated", "novel", "shortfall"):
            counts[name] = counts.get(name, 0) + int(method[name])
    return {**decision(report["verdict"]), "counts": counts,
            "first": first(objections[0]) if objections else None,
            "gate_seconds": {k: round(int(v) / 1e9, 1) for k, v in report["timingsNanos"].items() if k != "tag"},
            "strict": decision(baseline["underStrictRule"]),
            "added_fields": [{"class": f["declaringClass"], "field": f["field"], "calls": int(f["calls"])}
                             for f in report.get("addedFields", [])],
            "replayed_writes": {w["path"]: len(w["calls"]) for w in baseline.get("written", [])},
            "rebased": {method_name(m["method"]): {"rebased": len(m["calls"]), "compared": m["compared"]}
                        for m in baseline["rebased"]}}


def keep_call(example, out):
    """The call that a person would see, as text. Arms that show the same call get the same name."""
    if not example:
        return None
    text = call_text(example)
    (out / "call.txt").write_text(text)
    return {"call": example["id"], "file": str(out / "call.txt"), "name": hashlib.sha256(text.encode()).hexdigest()[:10]}


def decision(verdict):
    return {"answer": verdict["decision"].lower(),
            "reasons": dict(Counter(o["reason"] for o in verdict["objections"]))}


def first(objection):
    return {"reason": objection["reason"], "call": objection.get("call"), "detail": objection["detail"][:1000]}


def method_name(ref):
    return f"{ref['className']}#{ref['name']}{ref['descriptor']}"


def full_answer(out):
    """Everything that the gate said in the run that gate() put into this directory."""
    with gzip.open(out / "answer.json.gz", "rt") as file:
        return json.load(file)


def answered(study, work, prompt):
    """Asks Astra until <work>/answer.json has the form of an answer, at most three times.
    Returns the answer, None if there is none, and what it cost."""
    uses, given = [], None
    for number in (1, 2, 3):
        uses.append(ask(study, work, "astra", number, prompt))
        with contextlib.suppress(OSError, ValueError):
            given = json.loads((work / "answer.json").read_text())
        if isinstance(given, dict) and {"answer", "reason"} <= given.keys():
            break
        given = None
        prompt = f"Please write your answer into {work / 'answer.json'}, in the form described."
    box(study, work, "run", "./gradlew", "--stop")
    return given, total(uses)


def stopped(reason, detail, **more):
    return {"answer": "stop", "reasons": {reason: 1}, "first": {"reason": reason, "call": None, "detail": detail[-2000:]},
            "counts": {}, "shown": None, **more}
