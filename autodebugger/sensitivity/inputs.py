"""Verify the frozen sources and prepare the independent study workspace."""

import hashlib
import json
import shutil
import subprocess
import tempfile
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
PROTOCOL = HERE.parent / "docs/SENSITIVITY.md"
PILOT_COMMIT = "0e51372279c6bbdd0cda46c3b504cabce757f457"
PILOT_SHA = "b97a12cc592db7644ade02c0a80d45f9838d2de4bba34d9bb6694e14a3e97c87"
EARLY_SHA = "8f1a9bcf44132b46d93bb76ca7a413da27d43b7510bb12e3eabd10d58ec623b4"
EARLY_TASKS = {"T01", "T02", "T03", "T05"}
BENCHMARK_SHA = "0c2d44ec01f39f0def5a97a88cc18c1a386b0c6e21ad86504ef4a5cf13497771"
TASKS = [f"T{i:02d}" for i in range(1, 27)]
CORE = "cbbbc" "bacbb" "abccc" "caacb" "cbcbaa"
JAVA_HOME = Path.home() / ".jenv/versions/21.0.2"
DISK_RESERVE = 2 * 1024**3


class StudyError(Exception):
    """An input or invariant failed verification."""


def require(condition, message):
    if not condition:
        raise StudyError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def checksum(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def load(path):
    return json.loads(path.read_text())


def put(path, data):
    part = path.with_suffix(path.suffix + ".part")
    part.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")
    part.replace(path)


def git(repo, *args):
    return subprocess.check_output(
        ["git", "-C", repo, *args], stderr=subprocess.PIPE, text=True
    ).strip()


def tree(path):
    return git(path, "rev-parse", "HEAD^{tree}")


def below(root, path):
    path = Path(path)
    path.resolve().relative_to(root.resolve())
    require(path.absolute() == path.resolve(), f"Indirect input path: {path}")
    return path


def ensure_disjoint(root, *sources):
    root = root.resolve()
    for source in sources:
        source = source.resolve()
        require(not (root.is_relative_to(source) or source.is_relative_to(root)),
                f"Overlapping workspace and input paths: {root}, {source}")


def file_hashes(directory):
    require(directory.is_dir(), f"Missing input directory: {directory}")
    files = {}
    for path in sorted(directory.rglob("*")):
        require(not path.is_symlink(), f"Unexpected symbolic link: {path}")
        if path.is_file():
            files[str(path.relative_to(directory))] = checksum(path)
    return files


def copy_file(source, destination):
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, destination)


def copy_tree(source, destination):
    expected = file_hashes(source)
    shutil.copytree(source, destination)
    require(file_hashes(destination) == expected, f"Copy changed: {source}")
    return expected


def archive(source, ref, destination, *paths):
    destination.mkdir(parents=True)
    data = subprocess.check_output(["git", "-C", source, "archive", ref, *paths])
    subprocess.run(["tar", "-xf", "-", "-C", destination], input=data, check=True)


def commit(repo, message):
    git(repo, "-c", "user.name=maintainer", "-c", "user.email=maintainer@example.org",
        "-c", "core.hooksPath=/dev/null", "-c", "commit.gpgsign=false",
        "commit", "-q", "--allow-empty", "--date=2026-12-25T00:00:00Z", "-m", message)
    return git(repo, "rev-parse", "HEAD")


def init_baseline(source, ref, destination, expected):
    archive(source, ref, destination)
    git(destination, "init", "-q")
    git(destination, "add", "-A", "-f")
    base = commit(destination, "The program")
    require(tree(destination) == expected, f"Baseline changed: {destination}")
    return base


def read_benchmark(material, target):
    manifest = material / "MANIFEST.sha256"
    require(checksum(manifest) == BENCHMARK_SHA, "Unexpected benchmark manifest")
    copy_file(manifest, target / "MANIFEST.sha256")
    checked = {}
    apps = {}
    for line in manifest.read_text().splitlines():
        digest, name = line.split("  ", 1)
        if name.startswith("apps/") and "@" in name and name.count("/") == 1:
            app, head = name.split("@")
            source = below(material, material / app)
            require(git(source, "rev-parse", "HEAD") == head, f"Modified benchmark head: {app}")
            require(sha((head + "\n").encode()) == digest, f"Invalid benchmark head digest: {app}")
            require(git(source, "rev-list", "--max-parents=0", head) == head,
                    f"Benchmark head is not the unique root: {app}")
            apps[source.name] = {"head": head, "tree": tree(source)}
            init_baseline(source, head, target / app, apps[source.name]["tree"])
            continue
        source = below(material, material / name)
        require(checksum(source) == digest, f"Modified benchmark file: {name}")
        if name.startswith(("tasks/", "hidden/")):
            copy_file(source, target / name)
        checked[name] = digest
    return apps, checked


def import_tool(pilot, stage):
    source = pilot / "freeze.json"
    require(checksum(source) == PILOT_SHA, "Unexpected frozen pilot manifest")
    copy_file(source, stage / "pilot-freeze.json")
    freeze = load(source)
    require(freeze["commit"] == PILOT_COMMIT and freeze["tasks"] == TASKS
            and not freeze["development"] and not freeze["uncommitted"],
            "Unexpected frozen pilot configuration")
    with tempfile.TemporaryDirectory(dir=stage) as extracted:
        extracted = Path(extracted) / "sources"
        archive(REPO, PILOT_COMMIT, extracted, "autodebugger/pilot")
        for name, digest in freeze["files"].items():
            group, tail = name.split("/", 1)
            if group in {"scripts", "instructions"}:
                relative = Path("instructions") / tail if group == "instructions" else Path(tail)
                source = extracted / "autodebugger/pilot" / relative
                destination = stage / "frozen-runner" / relative
            else:
                source = below(pilot, pilot / name)
                destination = stage / name
            require(checksum(source) == digest, f"Frozen file changed: {name}")
            copy_file(source, destination)
    return freeze


def original_requests(pilot):
    changes = load(pilot / "changes.json")
    require(len(changes) == 30, "Unexpected natural pilot size")
    requests = {task: [] for task in TASKS}
    sources = {}
    for change in changes:
        path = pilot / f"judged/{change['number']}.D/gate/request.json"
        requests[change["task"]].append(load(path))
        sources[str(path.relative_to(pilot))] = checksum(path)
    return requests, sources


def import_task(pilot, stage, root, task, requests):
    original_row = pilot / f"rows/{task}.rules.json"
    row = load(original_row)
    require(row["ok"] and row["task"] == task, f"Invalid rules row: {task}")
    require(row["freeze"] == (EARLY_SHA if task in EARLY_TASKS else PILOT_SHA),
            f"Wrong rules freeze: {task}")
    trace = below(pilot, row["recording"]["trace"])
    require(checksum(trace) == row["recording"]["sha256"], f"Modified recording: {task}")
    rules = row["rules"]
    classes = below(pilot, rules["classes"]) if rules["classes"] else None
    old = sorted((pilot / "programs" / task).iterdir())
    require(old and requests, f"Missing frozen classpath or D requests: {task}")
    for request in requests:
        require(request["recording"] == str(trace) and request["old"] == list(map(str, old))
                and request["after"] == rules["contracts"] and request["permissions"] == rules["permissions"]
                and request.get("predicates", []) == ([str(classes)] if classes else []),
                f"Frozen natural D request disagrees with task inputs: {task}")
    imported = stage / "imported" / task
    imported.mkdir(parents=True)
    copy_file(trace, imported / "trace.adbg")
    copy_file(original_row, imported / "rules.original.json")
    copy_tree(pilot / "programs" / task, imported / "old")
    if classes:
        copy_tree(classes, imported / "predicates")
    shown = row["itself"]["shown"]
    if shown:
        baseline = below(pilot, Path(shown["file"]).with_name("answer.json.gz"))
        copy_file(baseline, imported / "baseline.answer.json.gz")
    # Keep runtime references distinct from the original provenance record.
    row["recording"]["trace"] = str(root / "imported" / task / "trace.adbg")
    rules["classes"] = str(root / "imported" / task / "predicates") if classes else None
    put(imported / "rules.json", row)
    return {
        "calls": row["recording"]["calls"], "contracts": len(rules["contracts"]),
        "permissions": len(rules["permissions"]), "trace_sha256": checksum(trace),
        "rules_sha256": checksum(original_row), "source_trace": str(trace),
        "source_predicates": str(classes) if classes else None,
        "source_classpath": list(map(str, old)), "baseline": row["itself"]["reasons"],
        "tokens": row["tokens"], "seconds": row["seconds"],
    }


def inventory(stage, pilot, apps, benchmark_files):
    rows = []
    benchmark = stage / "benchmark"
    for task in TASKS:
        handout = benchmark / f"tasks/{task}.md"
        frozen = pilot / "given" / task
        require(handout.read_bytes() == (frozen / "TASK.md").read_bytes(), f"Changed task: {task}")
        fields = dict(line.split(": ", 1) for line in handout.read_text().splitlines()
                      if line.startswith(("Repository: ", "Kind: ")))
        app = fields["Repository"]
        baseline = apps[app]
        require(tree(frozen / app) == baseline["tree"], f"Changed task baseline: {task}")
        given = stage / "given" / task
        init_baseline(benchmark / "apps" / app, "HEAD", given / app, baseline["tree"])
        copy_file(handout, given / "TASK.md")
        for patch in sorted((benchmark / "hidden/solutions" / task).glob("*.patch")):
            variant = patch.stem
            require(variant.startswith(("wrong-", "correct")), f"Unexpected variant: {patch}")
            relative = str(patch.relative_to(benchmark))
            require(relative in benchmark_files, f"Unlisted patch: {patch}")
            rows.append({"task": task, "app": app, "kind": fields["Kind"], "variant": variant,
                         "patch": relative, "patch_sha256": benchmark_files[relative],
                         "expected_truth": "wrong" if variant.startswith("wrong-") else "right",
                         "base_tree": baseline["tree"]})
    require(Counter(row["expected_truth"] for row in rows) == {"wrong": 83, "right": 28},
            "Unexpected patch counts")
    require(len({row["patch_sha256"] for row in rows}) == len(rows), "Duplicate patch bytes")
    rows.sort(key=lambda r: sha(f"CFSS-ID-v1|{r['task']}|{r['variant']}.patch".encode()))
    for index, row in enumerate(rows, 1):
        row["id"] = f"S{index:03d}"
    return rows


def core_sample(rows):
    selected = []
    for task, letter in zip(TASKS, CORE, strict=True):
        candidates = [r for r in rows if r["task"] == task and r["expected_truth"] == "wrong"]

        def key(row):
            filename = row["variant"] + ".patch"
            return sha(f"CFSS-v1|{task}|{filename}".encode()), filename

        winner = min(candidates, key=key)
        require(winner["variant"] == f"wrong-{letter}", f"Prespecified Arm B selection changed: {task}")
        selected.append(winner["id"])
    return selected


def make_submission(stage, row):
    task, app = row["task"], row["app"]
    baseline = stage / "given" / task / app
    repo = stage / "submissions" / row["id"] / app
    base = init_baseline(baseline, "HEAD", repo, row["base_tree"])
    patch = stage / "benchmark" / row["patch"]
    for option in ("--check", "--index"):
        done = subprocess.run(["git", "-C", repo, "apply", option, patch], capture_output=True, text=True)
        if done.returncode:
            return dict(row, base=base, head=None, patched_tree=None,
                        apply_error=f"{option}: {done.stderr.strip()}")
    head = commit(repo, "The change")
    return dict(row, base=base, head=head, patched_tree=tree(repo), apply_error=None)


def jdk_version():
    return subprocess.run([JAVA_HOME / "bin/java", "-version"],
                          capture_output=True, text=True, check=True).stderr.strip()


def runner_hashes():
    return {path.name: checksum(path) for path in sorted(HERE.glob("*.py"))}


def prepare(root, pilot, material):
    ensure_disjoint(root, pilot, material, REPO)
    require(not root.exists(), f"Workspace already exists: {root}")
    require(shutil.disk_usage(root.parent).free >= DISK_RESERVE + 1024**3,
            "Preparation needs one GiB above the disk reserve")
    protocol_path = str(PROTOCOL.relative_to(REPO))
    registered = git(REPO, "log", "-1", "--format=%H", "--", protocol_path)
    require(registered and not git(REPO, "status", "--porcelain", "--", protocol_path),
            "Commit the protocol before preparing the study")
    freeze_pilot = pilot / "freeze.json"
    with tempfile.TemporaryDirectory(dir=root.parent, prefix=f".{root.name}-prepare-") as temp:
        stage = Path(temp) / "study"
        stage.mkdir(mode=0o700)
        freeze = import_tool(pilot, stage)
        require(Path(freeze["pilot"]).resolve() == material, "Wrong benchmark source for frozen pilot")
        requests, request_hashes = original_requests(pilot)
        apps, benchmark_files = read_benchmark(material, stage / "benchmark")
        rows = inventory(stage, pilot, apps, benchmark_files)
        task_inputs = {
            task: import_task(pilot, stage, root, task, requests[task]) for task in TASKS
        }
        for directory in ("rows", "truth", "programs", "cache", "locks", "s", "attempts",
                          "judged", "reports", "selection"):
            (stage / directory).mkdir()
        put(stage / "selection/core.json", core_sample(rows))
        put(stage / "inventory.json", [make_submission(stage, r) for r in rows])
        copy_file(PROTOCOL, stage / "protocol.md")
        immutable = {"protocol.md": checksum(stage / "protocol.md"),
                     "pilot-freeze.json": checksum(stage / "pilot-freeze.json"),
                     "inventory.json": checksum(stage / "inventory.json"),
                     "selection/core.json": checksum(stage / "selection/core.json")}
        for name in ("tool", "inputs", "imported", "frozen-runner", "benchmark/hidden", "benchmark/tasks"):
            immutable.update({f"{name}/{path}": digest
                              for path, digest in file_hashes(stage / name).items()})
        put(stage / "manifest.json", {
            "schema_version": 1, "protocol_commit": registered, "files": immutable,
            "runner": runner_hashes(), "java_version": jdk_version(), "tasks": task_inputs,
            "sources": {"pilot": str(pilot), "pilot_freeze": checksum(freeze_pilot),
                        "natural_submissions": freeze["changes"], "requests": request_hashes,
                        "material": str(material), "benchmark_manifest": BENCHMARK_SHA},
        })
        require(not root.exists(), f"Another preparation published {root}")
        stage.rename(root)
    return len(rows)
