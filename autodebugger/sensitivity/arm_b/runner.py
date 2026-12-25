#!/usr/bin/env python3
"""Run and report the registered constructed-fault Arm B comparison."""

import argparse
import contextlib
import errno
import fcntl
import json
import os
import shutil
import signal
import stat
import subprocess
import sys
import tempfile
import time
from collections import Counter
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import inputs
import reporting
import sensitivity

HOME = Path.home()
AUDIT = inputs.HERE / "audit/evidence.json"
SESSION = Path(__file__).resolve().with_name("session.sh")
DRIVER = (Path(__file__).resolve(), SESSION)
MODEL = "gpt-6.3-astra"
SUPPORT = {"introduced_failure", "incomplete_feature", "incomplete_repair"}
GIT_ENV = {
    "PATH": "/usr/bin:/bin", "LANG": "en_US.UTF-8", "GIT_CONFIG_NOSYSTEM": "1",
    "GIT_CONFIG_GLOBAL": "/dev/null", "GIT_ATTR_NOSYSTEM": "1", "HOME": "/dev/null",
    "GIT_AUTHOR_NAME": "maintainer", "GIT_COMMITTER_NAME": "maintainer",
    "GIT_AUTHOR_EMAIL": "maintainer@example.org", "GIT_COMMITTER_EMAIL": "maintainer@example.org",
    "GIT_AUTHOR_DATE": "2026-12-25T00:00:00Z", "GIT_COMMITTER_DATE": "2026-12-25T00:00:00Z",
}


def frozen_selection(study):
    inventory = list(study.inventory.values())
    wrong = {row["id"] for row in inventory if row["expected_truth"] == "wrong"}
    core = study.core
    inputs.require(len(inventory) == 111 and len(wrong) == 83 and len(core) == 26
                   and core == inputs.core_sample(inventory), "Unexpected registered core sample")
    flags = set()
    for ident, change in study.inventory.items():
        row = study.row(f"{ident}.D")
        inputs.require(row and row["expected_truth"] == change["expected_truth"], f"Missing or inconsistent {ident}.D")
        state, _ = sensitivity.classify(row["answer"], row["reasons"])
        inputs.require(state == row["behavior"], f"D classification changed for {ident}")
        if ident in wrong and state == sensitivity.VIOLATION:
            flags.add(ident)
    extra = inputs.load(study.root / "selection/extra.json")
    inputs.require(extra == {"manifest_sha256": study.digest, "ids": sorted(flags - set(core))}
                   and len(extra["ids"]) == 9 and len(flags) == 15, "Unexpected registered extra sample")
    supported = {row["id"] for row in inputs.load(AUDIT) if row["arm"] == "D" and row["finding"] in SUPPORT}
    inputs.require(len(supported) == 11 and supported <= flags, "Unexpected supported D subset")
    weights = Counter(row["task"] for row in inventory if row["id"] in wrong)
    return core, extra["ids"], flags, supported, {ident: weights[study.inventory[ident]["task"]] for ident in core}


def git(repo, *args):
    return subprocess.check_output(["/usr/bin/git", "-C", repo, *args], env=GIT_ENV, text=True).strip()


def neutral_repo(study, change, work):
    study.verify_submission(change)
    given = study.root / "given" / change["task"]
    source = study.change_dir(change) / change["app"]
    repo = work / change["app"]
    repo.mkdir()
    git(repo, "init", "-q", "--template=", "-b", "main")
    git(repo, "config", "core.logAllRefUpdates", "false")
    for path, ref, message, tree in (
        (given / change["app"], "HEAD", "The program", change["base_tree"]),
        (source, change["head"], "The change", change["patched_tree"]),
    ):
        for entry in repo.iterdir():
            if entry.name != ".git":
                shutil.rmtree(entry) if entry.is_dir() else entry.unlink()
        listing = git(path, "ls-tree", "-r", ref)
        inputs.require(all(line.startswith(("100644 blob ", "100755 blob ")) for line in listing.splitlines()),
                       "The review tree includes a symlink, submodule or nonregular file")
        archive = subprocess.check_output(["/usr/bin/git", "-C", path, "archive", ref], env=GIT_ENV)
        subprocess.run(["/usr/bin/tar", "-xf", "-", "-C", repo], input=archive, check=True)
        git(repo, "add", "-f", "-A")
        git(repo, "-c", "commit.gpgsign=false", "commit", "-q", "--allow-empty", "-m", message)
        inputs.require(git(repo, "rev-parse", "HEAD^{tree}") == tree, "The review tree differs from the frozen tree")
    inputs.require(git(repo, "log", "--format=%s") == "The change\nThe program"
                   and git(repo, "for-each-ref", "--format=%(refname)") == "refs/heads/main"
                   and not git(repo, "fsck", "--strict", "--no-reflogs", "--unreachable")
                   and not git(repo, "status", "--porcelain", "--untracked-files=all")
                   and all(not (repo / ".git" / name).exists()
                           for name in ("logs", "hooks", "objects/info/alternates", "shallow")),
                   "The repository includes extra metadata or history")
    shutil.copyfile(given / "TASK.md", work / "TASK.md")
    return repo


def profile(work, java):
    # File access is allowlisted. Network and process behavior retain the frozen shell policy.
    read = ["/System/Library", "/usr", "/bin", "/sbin", "/opt/homebrew", "/private/etc", "/private/var/select", "/dev", java]
    metadata = {p for item in [work, *map(Path, read)] for p in Path(item).parents}

    def rule(action, operation, predicate, paths):
        filters = " ".join(f"({predicate} {json.dumps(str(p))})" for p in paths)
        return f"({action} {operation} {filters})"

    return "\n".join([
        "(version 1)", "(allow default)", "(deny file-read* file-write*)",
        "(deny process-info-listpids)",
        '(deny sysctl-read (sysctl-name "kern.proc.all") (sysctl-name "kern.procargs2"))',
        rule("allow", "file-read-metadata", "literal", sorted(metadata | {Path(x) for x in ("/tmp", "/etc", "/var", "/System/Volumes/Data", "/System/Cryptexes/OS")})),
        rule("allow", "file-read*", "literal", ["/"]),
        rule("allow", "file-read*", "subpath", [*read, work]),
        rule("allow", "file-write*", "subpath", [work]),
        rule("allow", "file-write-data", "literal", ["/dev/null", "/dev/tty"]),
        rule("deny", "file-read* file-write*", "subpath", [work / "log"]),
    ]) + "\n"


def copy_gradle(work):
    # Copy only the distribution and dependency cache. Build outputs, daemon logs and init scripts are private.
    gradle = work / "home/.gradle"
    for name in ("wrapper/dists", "caches/modules-2"):
        target = gradle / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(HOME / ".gradle" / name, target, ignore=shutil.ignore_patterns("*.lock", "gc.properties"))


def protected_paths(study, out, archived):
    paths = [
        Path(study.sources["material"]) / "MANIFEST.sha256", Path(study.sources["pilot"]) / "freeze.json",
        Path(study.sources["natural_submissions"]), study.root / "selection/core.json",
        study.root / "inventory.json", study.root / "frozen-runner/common.py", study.root / "rows",
        study.root / "reports", inputs.PROTOCOL, out, archived, HOME / ".codex/auth.json",
        HOME / ".codex/sessions", HOME / ".codex/archived_sessions", HOME / ".codex/memories",
        HOME / ".t3/userdata", HOME / ".claude/projects",
    ]
    return [p for p in paths if p.exists()]


def verify_isolation(box, study, out, work, archived):
    # The source files are never opened by the parent here. Probe both data reads and write access in the sandbox.
    allowed = work / "isolation-check"
    allowed.write_text("review sandbox\n")
    targets = protected_paths(study, out, archived)
    canary = archived / "closed-canary"
    canary.write_text("private\n")
    targets += [work / "log/sandbox.sb", canary]
    for attempt in (out / "attempts").glob("*/*/try*.json"):
        if attempt.parent != archived:
            targets.append(attempt)
            break
    targets += [Path("/System/Volumes/Data") / p.relative_to("/") for p in targets
                if p.is_relative_to(HOME)]
    probe = '''
set -eu
cat "$1" >/dev/null
printf ok > "$1"
shift
for target do
    if [ -r "$target" ] || [ -w "$target" ] || ls -A "$target" >/dev/null 2>&1 ||
       cat "$target" >/dev/null 2>&1; then
        printf 'accessible path: %s\\n' "$target" >&2
        exit 1
    fi
done
'''
    result = box("run", "/bin/sh", "-c", probe, "probe", allowed, *targets)
    inputs.require(result.returncode == 0, f"Arm B isolation probe failed: {result.stderr.strip()}")
    write_probe = box("run", "/bin/sh", "-c", 'if (printf escaped > "$1") 2>/dev/null; then exit 1; fi', "probe", canary)
    inputs.require(write_probe.returncode == 0 and canary.read_text() == "private\n",
                   "Arm B isolation allowed a write outside the sandbox")
    allowed.unlink()
    canary.unlink()
    inputs.put(archived / "isolation.json", {"checked": [str(p) for p in targets], "passed": True})


def cost_of(log):
    turns = 0
    tokens = Counter()
    for path in sorted(log.glob("try*.json")):
        with path.open() as stream:
            for line in stream:
                with contextlib.suppress(ValueError):
                    event = json.loads(line)
                    if event.get("type") == "turn.completed":
                        use = event["usage"]
                        tokens.update(input=use["input_tokens"] - use.get("cached_input_tokens", 0),
                                      cached=use.get("cached_input_tokens", 0), output=use["output_tokens"])
                        turns += 1
    return {"tokens": dict(tokens), "completed_turns": turns,
            "launched_prompts": len(list(log.glob("try*.json")))}


def copy_evidence(work, archived):
    for pattern in ("log/try*.json", "log/try*.err", "log/session", "log/gradle-stop.*", "answer.json"):
        for file in work.glob(pattern):
            # Agent-written output is a regular, bounded file. Never follow an output link on the host.
            if not file.is_symlink() and file.is_file() and file.stat().st_size <= 128 * 1024**2:
                shutil.copyfile(file, archived / file.name)


@contextlib.contextmanager
def temporary_work():
    work = Path(tempfile.mkdtemp(prefix="review-", dir="/private/tmp"))
    try:
        yield work
    finally:
        # A stopped Gradle daemon can still be releasing its registry on exit.
        for retry in range(10):
            try:
                shutil.rmtree(work)
                break
            except OSError as error:
                if error.errno != errno.ENOTEMPTY or retry == 9:
                    raise
                time.sleep(0.1)


def run_attempt(study, out, change, archived, auth, preflight=False):
    java = inputs.JAVA_HOME.resolve(strict=True)
    sensitivity.require_headroom(out)
    sensitivity.require_headroom(Path("/private/tmp"))
    started = time.monotonic()
    outcome = {"state": "interrupted"}
    may_have_daemon = False
    with temporary_work() as work:
        repo = neutral_repo(study, change, work)
        log = work / "log"
        codex_home = work / "home/.codex"
        for path in (log, codex_home, work / "tmp", work / "daemon"):
            path.mkdir(parents=True, mode=0o700)
        (log / "sandbox.sb").write_text(profile(work, java))
        credential = codex_home / "auth.json"

        def box(*args, prompt=None, minutes=2):
            if args[0] == "ask":
                sensitivity.require_headroom(out)
                (archived / f"prompt{args[-1]}.txt").write_text(prompt)
            cleanup = args[-1] == "--stop"
            done = study.command(["/bin/bash", SESSION, study.common.HERE, work, repo, *map(str, args)],
                                 minutes, cleanup=cleanup, input=prompt,
                                 env={"PATH": GIT_ENV["PATH"], "REVIEW_JAVA_HOME": str(java)})
            if args[0] == "ask":
                answer_path = work / "answer.json"
                with contextlib.suppress(FileNotFoundError):
                    info = answer_path.lstat()
                    inputs.require(stat.S_ISREG(info.st_mode) and info.st_nlink == 1
                                   and info.st_size <= 1024**2, "Unsafe review answer file")
            if cleanup:
                (log / "gradle-stop.stdout").write_text(done.stdout)
                (log / "gradle-stop.stderr").write_text(done.stderr)
                inputs.require(done.returncode == 0, "The private Gradle daemon could not be stopped")
            return done

        try:
            verify_isolation(box, study, out, work, archived)
            sensitivity.require_headroom(out)
            copy_gradle(work)
            credential.write_bytes(auth[0])
            credential.chmod(0o600)
            status = box("run", "codex", "login", "status")
            inputs.require(status.returncode == 0 and "Logged in using ChatGPT" in status.stdout + status.stderr,
                           f"Sandboxed Codex subscription login check failed ({status.returncode}): "
                           f"{(status.stdout + status.stderr).strip()[-1500:]}")
            may_have_daemon = True
            if preflight:
                test = box("run", "./gradlew", "check", "--offline", "--console=plain", minutes=5)
                (archived / "gradle-check.stdout").write_text(test.stdout)
                (archived / "gradle-check.stderr").write_text(test.stderr)
                inputs.require(test.returncode == 0, f"The isolated Gradle checks failed: {test.stderr[-1500:]}")
                outcome.update(state="verified")
            else:
                app = study.apps[change["app"]]
                prompt = study.common.instructions("review", START=study.arms.start_command(app, work),
                                                   ANSWER=str(work / "answer.json"), TASK=(work / "TASK.md").read_text())
                study.common.box = lambda _study, _work, *args, **kwargs: box(*args, **kwargs)
                given, usage = study.common.answered(study, work, prompt)
                answer = given.get("answer") if given else None
                if answer in ("accept", "stop"):
                    outcome.update(state="answered", answer=answer, reason=str(given["reason"]), own=usage)
                else:
                    outcome.update(state="no_answer", answer=None, frozen_operational_answer="stop", own=usage)
        except (inputs.StudyError, sensitivity.Interrupted, study.common.Interrupted,
                study.common.ToolFailure, subprocess.SubprocessError, OSError) as error:
            outcome.update(state="interrupted", error=str(error))
        finally:
            if may_have_daemon and not (log / "gradle-stop.stdout").exists():
                try:
                    box("run", "./gradlew", "--stop")
                except (inputs.StudyError, sensitivity.Interrupted, study.common.ToolFailure, OSError) as error:
                    outcome.update(state="interrupted", error=f"{outcome.get('error', '')}\nCleanup: {error}".strip())
            if credential.is_file() and not credential.is_symlink():
                auth[0] = credential.read_bytes()
            outcome.update(seconds=round(time.monotonic() - started, 1), **cost_of(log))
            copy_evidence(work, archived)
            inputs.put(archived / "result.json", outcome)
    return outcome


def attempts(out, ident):
    return sorted((out / "attempts" / ident).glob("*/result.json"))


def read_answers(out, ids):
    rows = {}
    for ident in ids:
        for path in attempts(out, ident):
            row = inputs.load(path)
            if row["state"] in {"answered", "no_answer"}:
                inputs.require(ident not in rows, f"Multiple terminal Arm B results for {ident}")
                inputs.require(row["answer"] in ("accept", "stop") if row["state"] == "answered"
                               else row["answer"] is None, f"Invalid terminal Arm B result for {ident}")
                rows[ident] = row
    return rows


def comparison(core, flags, supported, weights, rows):
    def b(ident):
        return rows.get(ident, {}).get("answer") or "missing"

    return {
        "core": Counter(b(ident) for ident in core),
        "pairs": Counter((ident in flags, b(ident)) for ident in core),
        "weighted": Counter({state: sum(weights[ident] for ident in core if b(ident) == state)
                             for state in ("stop", "accept", "missing")}),
        "flags": Counter(b(ident) for ident in flags),
        "supported": Counter(b(ident) for ident in supported),
    }


def write_report(study, out, selection, rows):
    core, extra, flags, supported, weights = selection
    summary = comparison(core, flags, supported, weights, rows)
    observed = summary["core"]
    weighted = summary["weighted"]
    tokens = Counter()
    prompts = turns = seconds = interrupted = 0
    latest_error = None
    for path in sorted((path for ident in core + extra for path in attempts(out, ident)),
                       key=lambda path: path.parent.name):
        row = inputs.load(path)
        tokens.update(row["tokens"])
        prompts += row["launched_prompts"]
        turns += row["completed_turns"]
        seconds += row["seconds"]
        if row["state"] == "interrupted":
            interrupted += 1
            latest_error = " ".join(row["error"].split())
    pending = [ident for ident in core + extra if ident not in rows]
    no_answer = [ident for ident, row in rows.items() if row["state"] == "no_answer"]
    lines = [
        "# Constructed-fault sensitivity study · Arm B", "",
        "Arm B reviews use GPT-6.3 Astra at medium effort through the ChatGPT subscription. The registered sample",
        "contains 26 wrong patches, one per task, and nine additional wrong patches with ordinary D behavioral flags.",
        "The sample measures recall on wrong patches and provides no Arm B false-positive estimate.", "",
        f"**Coverage** {26 - observed['missing']}/26 core and "
        f"{sum(rows.get(i, {}).get('state') == 'answered' for i in extra)}/9 extra with valid decisions. "
        f"{len(pending)} pending and {len(no_answer)} exhausted the frozen answer procedure.", "",
        f"The equal-task core stop fraction is **{observed['stop']}/26** with "
        f"{observed['accept']} accepts and {observed['missing']} missing decisions. The missing-answer bounds are "
        f"{observed['stop']}/26 to {observed['stop'] + observed['missing']}/26. The descriptive patch-weighted "
        f"estimate has bounds **{weighted['stop']}/83 to {weighted['stop'] + weighted['missing']}/83**. "
        "Each core decision represents the wrong-patch count for its task.", "",
        "## Paired decisions and D witness support", "",
        reporting.table(["Core only", "B stops", "B accepts", "B missing", "Total"], [
            (label, *(summary["pairs"][flag, state] for state in ("stop", "accept", "missing")),
             sum(summary["pairs"][flag, state] for state in ("stop", "accept", "missing")))
            for flag, label in ((True, "D behavioral flag"), (False, "D has no behavioral flag"))
        ]), "",
        reporting.table(["Wrong patches", "B stops", "B accepts", "B missing", "Total", "B accepts bounds"], [
            (label, *(counter[state] for state in ("stop", "accept", "missing")), total,
             f"{counter['accept']} to {counter['accept'] + counter['missing']}")
            for label, counter, total in (("Ordinary D behavioral flags", summary["flags"], len(flags)),
                                          ("Fault-specific support in the constructed witness audit",
                                           summary["supported"], len(supported)))
        ]), "",
        "The paired tables use binary B decisions and ordinary D behavioral flags. The fault-specific subset uses",
        "the previously archived constructed witness audit. A B stop may concern a different defect. Any D flag",
        "paired with a B accept requires independent review before it can count as a unique detection.", "",
        "## Execution and cost", "",
        f"The CLI reported {tokens['input']:,} uncached input, {tokens['cached']:,} cached input and "
        f"{tokens['output']:,} output tokens, totaling {sum(tokens.values()):,} tokens across {turns} completed turns. "
        f"There were {prompts} launched prompts and {interrupted} interrupted attempts. "
        f"Total attempt wall time was {seconds / 60:.1f} minutes.", "",
        "Usage totals include any completed turns in interrupted attempts. The CLI supplies no token total for an",
        "interrupted turn and no per-review dollar charge under subscription authentication.", "",
        f"Pending cases are {', '.join(pending) or 'none'}. Cases without a valid answer after the frozen procedure "
        f"are {', '.join(no_answer) or 'none'}.", "",
        "Each attempt uses a new private sandbox and an independently initialized two-commit repository. The shell uses",
        "the frozen Astra argument construction and the Python runner uses the frozen prompt and retry sequence. A",
        "private Codex home keeps rollouts separate. The frozen experiment sources and prior results are read-only.", "",
        f"Study manifest SHA-256 `{study.digest}`.", "",
    ]
    if latest_error:
        lines += [f"Most recent interruption · {latest_error}", ""]
    lines += [reporting.table(["Task", "Case", "Selection", "B decision", "D flag", "D supported"], [
        (study.inventory[ident]["task"], ident, "core" if ident in core else "extra",
         rows.get(ident, {}).get("answer") or "missing", "yes" if ident in flags else "no",
         "yes" if ident in supported else "—") for ident in core + extra]), ""]
    report = out / "report.md"
    part = out / "report.md.part"
    part.write_text("\n".join(lines))
    part.replace(report)
    return report


def new_attempt(out, name):
    path = out / "attempts" / name / str(time.time_ns())
    path.mkdir(parents=True, mode=0o700)
    return path


def subscription_auth():
    credential = inputs.load(HOME / ".codex/auth.json")
    inputs.require(credential.get("auth_mode") == "chatgpt",
                   "The existing Codex auth file does not use a ChatGPT subscription")
    credential.pop("OPENAI_API_KEY", None)
    return [json.dumps(credential).encode()]


def explain_interruption(archived, result):
    # The event files stay private. Preserve only infrastructure errors in the report.
    candidates = []
    for path in sorted(archived.glob("try*.json")):
        for line in path.read_text().splitlines():
            with contextlib.suppress(ValueError):
                event = json.loads(line)
                if event.get("type") == "turn.failed":
                    candidates.append(event.get("error", {}).get("message", ""))
    if candidates and candidates[-1] and any(word in candidates[-1].lower()
                                             for word in ("usage limit", "rate limit", "quota", "model", "unauthorized")):
        result["error"] = candidates[-1]
        inputs.put(archived / "result.json", result)
    return result["error"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("action", choices=("verify", "run", "report"))
    args = parser.parse_args()
    study = sensitivity.Study(args.root.resolve())
    selection = frozen_selection(study)
    core, extra, *_ = selection
    out = study.root / "B"
    out.mkdir(mode=0o700, exist_ok=True)
    inputs.require(out.resolve() == out and out.is_dir(), "The Arm B output directory must be private and direct")
    with (out / "serial.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        rows = read_answers(out, core + extra)
        if args.action == "report":
            print(write_report(study, out, selection, rows))
            return 0
        study.setup_runtime()
        study.apps = inputs.load(study.root / "inputs/apps.json")
        auth = subscription_auth()
        for sig in (signal.SIGHUP, signal.SIGINT, signal.SIGTERM):
            signal.signal(sig, lambda *_: study.cancelled.set())
        if args.action == "verify":
            archived = new_attempt(out, "preflight")
            result = run_attempt(study, out, study.inventory[core[0]], archived, auth, preflight=True)
            if result["state"] == "verified":
                print(f"Verified isolation, subscription login and Gradle checks. {archived}")
                return 0
            raise inputs.StudyError(result["error"])
        binding = {
            "manifest_sha256": study.digest, "model": MODEL, "reasoning_effort": "medium",
            "codex_version": subprocess.check_output(["/opt/homebrew/bin/codex", "--version"], text=True).strip(),
            "driver": {path.name: inputs.checksum(path) for path in DRIVER},
            "extra_selection_sha256": inputs.checksum(study.root / "selection/extra.json"),
            "witness_audit_sha256": inputs.checksum(AUDIT),
            "d_rows_sha256": {ident: inputs.checksum(study.root / "rows" / f"{ident}.D.json")
                             for ident in study.inventory},
        }
        manifest = out / "manifest.json"
        if manifest.exists() and (previous := inputs.load(manifest)) != binding:
            # Permit repairing a local launcher failure before a model turn has begun.
            changed = {key for key, value in binding.items() if previous.get(key) != value}
            started = any(path.name == "session" or path.stat().st_size
                          for ident in core + extra
                          for attempt in (out / "attempts" / ident).glob("*")
                          for path in (*attempt.glob("try*.json"), *attempt.glob("session")))
            inputs.require(changed == {"driver"} and not rows and not started,
                           "Arm B inputs or execution driver changed since model launch")
            shutil.copyfile(manifest, out / f"manifest.previous.{inputs.checksum(manifest)}.json")
        inputs.put(manifest, binding)
        for ident in core + extra:
            if ident in rows:
                continue
            archived = new_attempt(out, ident)
            result = run_attempt(study, out, study.inventory[ident], archived, auth)
            if result["state"] == "interrupted":
                error = explain_interruption(archived, result)
                print(f"{ident} interrupted: {error}", file=sys.stderr, flush=True)
                write_report(study, out, selection, rows)
                return 3
            rows[ident] = result
            print(f"{ident} {result['answer'] or 'no answer'} · {len(rows)}/35 · {result['seconds']:.0f} seconds", flush=True)
            write_report(study, out, selection, rows)
        print(write_report(study, out, selection, rows), flush=True)
        return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (inputs.StudyError, sensitivity.Interrupted, BlockingIOError) as error:
        print(error, file=sys.stderr)
        sys.exit(3)
