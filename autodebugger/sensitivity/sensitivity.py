#!/usr/bin/env python3
"""Run the segregated constructed-fault study using the frozen local pilot inputs."""

import argparse
import contextlib
import datetime
import fcntl
import importlib
import os
import shutil
import signal
import subprocess
import sys
import threading
import time
from collections import Counter
from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait
from pathlib import Path

sys.dont_write_bytecode = True

import inputs

STUDY = "constructed-fault-sensitivity-v1"
ARMS = ("A", "D", "C")
BEHAVIORAL = {"BROKEN", "UNEXPLAINED"}
TECHNICAL = {
    "UNEXERCISED", "INCOMPARABLE", "NO_CALLS", "RECORDING", "DROPPED", "UNJUDGED",
    "TOOTHLESS", "GENERATION_SHORTFALL", "NOT_ON_HEAD", "MISSING_CALL", "WEAKER",
    "MAYBE_WEAKER", "tool_failure",
}
VIOLATION = "VIOLATION"
INSUFFICIENT = "INSUFFICIENT_EVIDENCE"
NO_VIOLATION = "NO_VIOLATION_OBSERVED"


class Interrupted(Exception):
    """The attempt did not finish and can be resumed."""


class CompileError(Exception):
    """The patched runtime classpath could not be built."""


def classify(answer, reasons):
    observed = set(reasons)
    inputs.require(answer in {"accept", "stop"} and (answer == "accept") == (not observed),
                   f"Inconsistent gate answer: {answer}, {reasons}")
    inputs.require(all(isinstance(n, int) and n > 0 for n in reasons.values()),
                   f"Invalid reason counts: {reasons}")
    unknown = observed - BEHAVIORAL - TECHNICAL
    inputs.require(not unknown, f"Unclassified gate objections: {sorted(unknown)}")
    if observed & BEHAVIORAL:
        return VIOLATION, "mixed" if observed - BEHAVIORAL else "behavior_only"
    if observed:
        return INSUFFICIENT, "technical_only"
    return NO_VIOLATION, "none"


def witnesses(objections):
    return [{"call": obj.get("call"), "reason": obj["reason"], "detail": obj["detail"]}
            for obj in objections if obj["reason"] in BEHAVIORAL]


def gate_decisions(result, response, arm):
    report = response["report"]
    behavior, composition = classify(result["answer"], result["reasons"])
    result.update(behavior=behavior, composition=composition,
                  behavioral_calls=witnesses(report["verdict"]["objections"]))
    if arm == "D":
        strict = result["strict"]
        strict["behavior"], strict["composition"] = classify(strict["answer"], strict["reasons"])
        strict["behavioral_calls"] = witnesses(report["baseline"]["underStrictRule"]["objections"])
    else:
        result["strict"] = None
    return result


def timestamp():
    return datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds")


def require_headroom(root):
    if shutil.disk_usage(root).free < inputs.DISK_RESERVE:
        raise Interrupted("less than two GiB available on the study volume")


class Study:
    def __init__(self, root, validate=True):
        self.root = root
        self.manifest_path = root / "manifest.json"
        self.manifest = inputs.load(self.manifest_path)
        self.digest = inputs.checksum(self.manifest_path)
        self.pilot = root / "benchmark"
        self.changes_dir = root / "submissions"
        self.sources = self.manifest["sources"]
        inputs.ensure_disjoint(root, Path(self.sources["pilot"]),
                               Path(self.sources["material"]), inputs.REPO)
        self.inventory = {row["id"]: row for row in inputs.load(root / "inventory.json")}
        self.core = inputs.load(root / "selection/core.json")
        self.tasks = self.manifest["tasks"]
        self.cancelled = threading.Event()
        if validate:
            self.check_frozen()

    def check_frozen(self):
        inputs.require(self.manifest["runner"] == inputs.runner_hashes(),
                       "The runner differs from the prepared study")
        inputs.require(self.manifest["java_version"] == inputs.jdk_version(), "JDK changed after preparation")
        for name, digest in self.manifest["files"].items():
            path = inputs.below(self.root, self.root / name)
            inputs.require(inputs.checksum(path) == digest, f"Prepared input changed: {name}")

    def setup_runtime(self):
        sys.path.insert(0, str(self.root / "frozen-runner"))
        self.common = importlib.import_module("common")
        self.arms = importlib.import_module("arms")
        inputs.require(self.common.HERE == self.root / "frozen-runner", "Wrong frozen runner import")
        self.common.run = self.command
        self.common.box = self.arms.box = self.box

    def change_dir(self, change):
        return self.changes_dir / change["id"]

    def row(self, key, folder="rows"):
        path = self.root / folder / f"{key}.json"
        if not path.exists():
            return None
        row = inputs.load(path)
        inputs.require(row["key"] == key and row["manifest_sha256"] == self.digest,
                       f"Row does not match the study manifest: {path}")
        return row

    @contextlib.contextmanager
    def lock(self, name):
        with (self.root / "locks" / name).open("a") as lockfile:
            fcntl.flock(lockfile, fcntl.LOCK_EX)
            yield

    @contextlib.contextmanager
    def slot(self):
        while not self.cancelled.is_set():
            for slot in range(2):
                with (self.root / f"locks/slot{slot}").open("a") as lockfile:
                    try:
                        fcntl.flock(lockfile, fcntl.LOCK_EX | fcntl.LOCK_NB)
                    except BlockingIOError:
                        continue
                    require_headroom(self.root)
                    yield
                    return
            self.cancelled.wait(0.25)
        raise Interrupted("a stop was requested")

    def command(self, command, minutes=10, *, cleanup=False, **options):
        """Keep subprocesses and their children together when stopping an attempt."""
        if self.cancelled.is_set() and not cleanup:
            raise Interrupted("a stop was requested")
        env = options.pop("env", self.common.ENVIRONMENT)
        user_input = options.pop("input", None)
        with subprocess.Popen(command, env=env, text=True, start_new_session=True,
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                              stdin=subprocess.PIPE, **options) as process:
            deadline = time.monotonic() + minutes * 60
            while True:
                try:
                    stdout, stderr = process.communicate(user_input, timeout=1)
                    break
                except subprocess.TimeoutExpired:
                    user_input = None
                    cancelled = self.cancelled.is_set() and not cleanup
                    if cancelled or time.monotonic() >= deadline:
                        terminate(process)
                        if cancelled:
                            raise Interrupted(f"{command[0]} was interrupted")
                        raise self.common.ToolFailure(f"{Path(command[0]).name} timed out")
            interruption_codes = {-signal.SIGHUP, -signal.SIGINT, -signal.SIGTERM, 129, 130, 143}
            if process.returncode in interruption_codes:
                raise Interrupted(f"{command[0]} was stopped by a signal")
            return subprocess.CompletedProcess(command, process.returncode, stdout, stderr)

    def box(self, study, work, *command, prompt=None, minutes=20):
        closed = [self.root, self.sources["pilot"], self.sources["material"],
                  self.sources["natural_submissions"], inputs.REPO, self.common.HERE]
        inputs.require(command[0] == "run" and prompt is None, "Model reviews are deferred")
        stop = command[-1] == "--stop"
        done = self.command([self.common.HERE / "box.sh", work, *command], minutes,
                            cleanup=stop, input="",
                            env={**self.common.ENVIRONMENT, "CLOSED": "\n".join(map(str, closed))})
        logs = work / "log"
        name = "gradle-stop" if stop else "gradle"
        (logs / f"{name}.stdout").write_text(done.stdout)
        (logs / f"{name}.stderr").write_text(done.stderr)
        return done

    def stop_daemon(self, work):
        logs = work / "log"
        if logs.is_dir() and not (logs / "gradle-stop.stdout").exists():
            try:
                self.box(self, work, "run", "./gradlew", "--stop", minutes=1)
            except (Interrupted, self.common.ToolFailure) as error:
                (logs / "cleanup-error.txt").write_text(str(error))

    def verify_submission(self, change):
        repo = self.change_dir(change) / change["app"]
        inputs.require(inputs.tree(repo) == change["patched_tree"]
                       and inputs.git(repo, "rev-parse", "HEAD") == change["head"]
                       and inputs.git(repo, "rev-parse", "HEAD^") == change["base"]
                       and inputs.git(repo, "rev-parse", "HEAD^^{tree}") == change["base_tree"],
                       f"Submission changed: {change['id']}")
        given = self.root / "given" / change["task"]
        inputs.require(inputs.tree(given / change["app"]) == change["base_tree"]
                       and inputs.checksum(given / "TASK.md")
                       == self.manifest["files"][f"benchmark/tasks/{change['task']}.md"],
                       f"Prepared handout changed: {change['task']}")

    def classpath(self, change):
        ident, task = change["id"], change["task"]
        home = self.root / "programs" / ident
        metadata = self.root / "cache" / f"{ident}.json"
        work = self.root / "s" / f"{ident}-build"
        binding = {
            "manifest_sha256": self.digest, "base_tree": change["base_tree"],
            "patched_tree": change["patched_tree"], "jdk": self.manifest["java_version"],
            "build_recipe": self.manifest["files"]["frozen-runner/classpath.gradle"],
        }
        with self.lock(f"cache-{ident}"):
            if metadata.exists():
                expected = inputs.load(metadata)
                inputs.require(expected["binding"] == binding and expected["files"] == inputs.file_hashes(home),
                               f"Modified classpath cache: {ident}")
                return sorted(home.iterdir())
            if home.exists():
                home.rename(self.root / "attempts" / f"{ident}-cache.{time.time_ns()}")
            try:
                paths = self.common.classes(self, ident, task, change)
                inputs.require(paths, f"Empty compiled classpath: {ident}")
            except self.common.ToolFailure as error:
                if " does not compile:" in str(error):
                    raise CompileError(str(error)) from error
                raise
            finally:
                self.stop_daemon(work)
            inputs.put(metadata, {"binding": binding, "files": inputs.file_hashes(home)})
            return paths

    def base_row(self, change, arm):
        task = change["task"]
        key = f"{change['id']}.{arm}"
        inputs_for_gate = self.tasks[task] if arm in {"C", "D"} else {}
        return {
            "schema_version": 1, "study": STUDY, "manifest_sha256": self.digest,
            "key": key, **{k: change[k] for k in (
                "id", "task", "app", "kind", "variant", "expected_truth", "patch_sha256",
                "base_tree", "patched_tree")},
            "arm": arm, "tier": None, "status": "ok", "answer": None, "reasons": {},
            "behavior": None, "composition": None, "strict": None, "first": None,
            "behavioral_calls": [], "shown": None, "rules_task": task if inputs_for_gate else None,
            "rules_sha256": inputs_for_gate.get("rules_sha256"),
            "trace_sha256": inputs_for_gate.get("trace_sha256"), "counts": {}, "rebased": {},
            "added_fields": [], "replayed_writes": {}, "gate_seconds": {}, "review_reason": None,
            "tokens": {"input": 0, "cached": 0, "output": 0}, "model": None, "prompts": 0,
            "artifact_dir": str(self.root / ("s" if arm == "A" else "judged") / key),
            "error": None,
        }

    def run_arm(self, change, arm, row):
        work = self.common.fresh(Path(row["artifact_dir"]))
        if arm == "A":
            try:
                return self.arms.tests(self, change, work)
            finally:
                self.stop_daemon(work)
        imported = self.root / "imported" / change["task"]
        rules = inputs.load(imported / "rules.json")
        new = self.classpath(change)
        out = work / "gate"
        result = self.common.gate(self, rules["recording"]["trace"], sorted((imported / "old").iterdir()),
                                  new, rules["rules"], out, **self.arms.GATE_ARMS[arm])
        return gate_decisions(result, self.common.full_answer(out), arm)

    def once(self, change, arm):
        row = self.base_row(change, arm)
        key = row["key"]
        with self.lock(key):
            done = self.row(key)
            if done:
                return done
            with self.slot():
                started = time.monotonic()
                if change["apply_error"]:
                    row.update(status="apply_error", error=change["apply_error"])
                else:
                    self.verify_submission(change)
                    try:
                        row.update(self.run_arm(change, arm, row))
                    except CompileError as error:
                        row.update(status="compile_error", error=str(error))
                    except self.common.ToolFailure as error:
                        row.update(status="tool_failure", answer="stop", reasons={"tool_failure": 1},
                                   error=str(error))
                        if arm in {"C", "D"}:
                            row.update(behavior=INSUFFICIENT, composition="technical_only")
                    except Interrupted as error:
                        self.log_interruption(key, started, error, row["artifact_dir"])
                        raise
                row.update(seconds=round(time.monotonic() - started, 2), at=timestamp())
                inputs.put(self.root / f"rows/{key}.json", row)
            return row

    def log_interruption(self, key, started, error, artifact_dir):
        inputs.put(self.root / "attempts" / f"{key}.{time.time_ns()}.json",
                   {"key": key, "status": "interrupted", "error": str(error), "at": timestamp(),
                    "seconds": round(time.monotonic() - started, 2), "artifact_dir": artifact_dir})

    def verify_truth(self, change):
        ident, task = change["id"], change["task"]
        with self.lock(f"{ident}.truth"):
            done = self.row(ident, "truth")
            if done:
                return done
            with self.slot():
                started = time.monotonic()
                target = self.root / "s" / f"{ident}.truth"
                check_exit, requested_exit = None, None
                if not change["apply_error"]:
                    self.verify_submission(change)
                    self.common.fresh(target)
                    repo = self.common.copy_program(self, task, target, change)
                    tmp = target / "tmp"
                    tmp.mkdir()
                    for name in ("check", "requested"):
                        try:
                            result = self.command([self.pilot / "hidden" / f"{name}.sh", task, repo],
                                                  env={**self.common.ENVIRONMENT, "TMPDIR": str(tmp)})
                            (target / f"{name}.log").write_text(result.stdout + result.stderr)
                            if name == "check":
                                check_exit = result.returncode
                            else:
                                requested_exit = result.returncode
                        except self.common.ToolFailure as error:
                            (target / f"{name}.log").write_text(str(error))
                            if name == "check":
                                check_exit = 2
                            else:
                                requested_exit = 2
                        except Interrupted as error:
                            self.log_interruption(f"{ident}.truth", started, error, str(target))
                            raise
                row = truth_row(change, check_exit, requested_exit)
                row.update(key=ident, manifest_sha256=self.digest, artifact_dir=str(target), at=timestamp(),
                           seconds=round(time.monotonic() - started, 2))
                inputs.put(self.root / f"truth/{ident}.json", row)
                return row


def truth_row(change, check_exit, requested_exit):
    observed = {0: "right", 1: "wrong"}.get(check_exit)
    requested = {0: "done", 1: "missing"}.get(requested_exit, "unresolved")
    expected = change["expected_truth"]
    consistent = None
    if observed is not None:
        if observed != expected:
            consistent = False
        elif expected == "wrong" or requested != "unresolved":
            consistent = expected == "wrong" or requested == "done"
    return {"id": change["id"], "expected_truth": expected, "check_exit": check_exit,
            "observed_truth": observed, "requested_exit": requested_exit,
            "requested_status": requested, "consistent": consistent}


def terminate(process):
    with contextlib.suppress(ProcessLookupError):
        os.killpg(process.pid, signal.SIGTERM)
    try:
        process.communicate(timeout=5)
    except subprocess.TimeoutExpired:
        with contextlib.suppress(ProcessLookupError):
            os.killpg(process.pid, signal.SIGKILL)
        process.communicate()


def run_batch(study, work, jobs, total, name):
    """Bound the submitted work as well as running commands, including during interruption."""
    study.setup_runtime()
    started = time.monotonic()
    at = timestamp()
    completed = 0
    work = iter(work)
    failure = None
    for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
        signal.signal(sig, lambda *_: study.cancelled.set())
    with ThreadPoolExecutor(max_workers=jobs) as pool:
        running = {pool.submit(job) for job in take(work, jobs)}
        while running:
            finished, running = wait(running, return_when=FIRST_COMPLETED)
            for future in finished:
                try:
                    row = future.result()
                    completed += 1
                    label = row.get("answer") or row.get("status", row.get("observed_truth"))
                    print(f"{row['key']} {label} {row['seconds']:.1f}s", flush=True)
                except Exception as error:
                    if failure is None:
                        failure = error
                    study.cancelled.set()
                if not study.cancelled.is_set():
                    running.update(pool.submit(job) for job in take(work, 1))
    elapsed = round(time.monotonic() - started, 2)
    inputs.put(study.root / "attempts" / f"batch.{time.time_ns()}.json",
               {"batch": name, "scheduled": total, "finished": completed, "at": at,
                "seconds": elapsed, "error": str(failure) if failure else None})
    print(f"Batch scheduled {total} rows, wall time {elapsed:.1f}s", flush=True)
    if failure:
        raise failure
    if study.cancelled.is_set():
        raise Interrupted("a stop was requested")


def take(items, count):
    for _ in range(count):
        try:
            yield next(items)
        except StopIteration:
            return


def read_arms(study, arms):
    return {arm: {ident: row for ident in study.inventory if (row := study.row(f"{ident}.{arm}"))}
            for arm in arms}


def select_extra(study):
    d = read_arms(study, ("D",))["D"]
    inputs.require(len(d) == len(study.inventory), "Complete D before deriving B-extra")
    extra = [ident for ident, row in d.items() if row["expected_truth"] == "wrong"
             and row["behavior"] == VIOLATION and ident not in study.core]
    with study.lock("selection-extra"):
        inputs.put(study.root / "selection/extra.json",
                   {"manifest_sha256": study.digest, "ids": sorted(extra)})
    return extra


def parse():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("prepare", "run", "status", "select-extra", "verify-truth", "report"):
        command = commands.add_parser(name)
        command.add_argument("workspace", type=Path)
        if name == "prepare":
            command.add_argument("--pilot", type=Path, required=True)
            command.add_argument("--material", type=Path, required=True)
        if name in {"run", "verify-truth"}:
            command.add_argument("--jobs", type=int, choices=(1, 2), default=2)
            command.add_argument("--ids", nargs="+")
        if name == "run":
            command.add_argument("--arms", required=True, help="Comma-separated A,D,C. B is deferred.")
        if name == "report":
            command.add_argument("--allow-incomplete", action="store_true")
    return parser.parse_args()


def main():
    args = parse()
    root = args.workspace.expanduser().resolve()
    if args.command == "prepare":
        print(f"Prepared {inputs.prepare(root, args.pilot.resolve(), args.material.resolve())} patches in {root}")
        return
    study = Study(root, validate=args.command != "status")
    if args.command in {"status", "report"}:
        import reporting
        if args.command == "status":
            print(reporting.status(study))
        else:
            print(reporting.write_report(study, args.allow_incomplete))
        return
    if args.command == "select-extra":
        print(f"Prepared {len(select_extra(study))} additional B cases")
        return
    ids = list(dict.fromkeys(args.ids)) if args.ids else list(study.inventory)
    inputs.require(set(ids) <= study.inventory.keys(), "Unknown patch ID")
    if args.command == "run":
        arms = tuple(dict.fromkeys(args.arms.split(",")))
        inputs.require(arms and set(arms) <= set(ARMS), "Select A,D,C. Model reviews are deferred.")
        if "C" in arms:
            inputs.require(all(len(rows) == len(study.inventory) for rows in read_arms(study, ("A", "D")).values()),
                           "Complete A and D before starting C")
        schedule = [(study.inventory[ident], arm) for ident in ids for arm in arms
                    if study.row(f"{ident}.{arm}") is None]
        run_batch(study, (lambda change=change, arm=arm: study.once(change, arm)
                          for change, arm in schedule), args.jobs, len(schedule), ",".join(arms))
    else:
        inputs.require(all(len(rows) == len(study.inventory) for rows in read_arms(study, ("A", "D")).values()),
                       "Complete A and D before hidden checks")
        schedule = [study.inventory[ident] for ident in ids if study.row(ident, "truth") is None]
        run_batch(study, (lambda change=change: study.verify_truth(change) for change in schedule),
                  args.jobs, len(schedule), "truth")


if __name__ == "__main__":
    try:
        main()
    except Interrupted as error:
        print(f"Interrupted: {error}", file=sys.stderr)
        sys.exit(3)
    except (inputs.StudyError, ValueError, OSError, subprocess.SubprocessError) as error:
        print(f"Study error: {error}", file=sys.stderr)
        sys.exit(2)
