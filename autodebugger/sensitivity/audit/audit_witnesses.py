#!/usr/bin/env python3
"""Audit the published C and D flags against the read-only sensitivity archive."""

import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
import gzip
import json
from pathlib import Path
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))

from inputs import JAVA_HOME, StudyError, below, checksum, load, require
from sensitivity import VIOLATION, classify, witnesses


MANIFEST_SHA = "c4c4cbdeb5ab538cc38aa9445e111413bd27ac0c6bbdb1eeedd849d54c48f268"
ARMS = ("C", "D")
PAIRS = {(True, True): "both", (True, False): "C_only",
         (False, True): "D_only", (False, False): "neither"}
SUPPORTED = {"introduced_failure", "incomplete_repair", "incomplete_feature"}
OTHER = {"unrelated_witness", "unresolved_attribution", "right_control"}


@dataclass
class Gate:
    report: dict
    objections: list

    def __post_init__(self):
        rows = self.report["facts"]["rows"]
        self.by_call = {row["id"]: row for row in rows}
        self.by_key = {row["key"]: row for row in rows}
        require(len(self.by_key) == len(self.by_call) == len(rows), "Duplicate gate call identity")
        self.rebased = {call["id"] for method in self.report["baseline"]["rebased"]
                        for call in method["calls"]}
        self.reasons = defaultdict(set)
        for objection in self.objections:
            call = objection["call"]
            require(call in self.by_call, f"Behavioral objection has no call: {call}")
            self.reasons[call].add(objection["reason"])

    def compare(self, key):
        row = self.by_key.get(key)
        if row is None:
            return {"status": "NO_MATCHING_INPUT"}
        ident = row["id"]
        return {"status": row["status"], "objections": sorted(self.reasons[ident]),
                "rebased": ident in self.rebased}


class Archive:
    def __init__(self, root):
        self.root = root
        self.files = {}
        manifest_path = self.path("manifest.json")
        require(self.files["manifest.json"] == MANIFEST_SHA, "Expected the published study manifest")
        self.manifest = load(manifest_path)
        self.inventory = {row["id"]: row for row in load(self.frozen("inventory.json"))}
        require(Counter(row["expected_truth"] for row in self.inventory.values()) ==
                {"right": 28, "wrong": 83}, "Unexpected cohort")

    def path(self, name):
        path = below(self.root, self.root / name)
        if name not in self.files:
            self.files[name] = checksum(path)
        return path

    def frozen(self, name, digest=None):
        path = self.path(name)
        require(self.files[name] == (digest or self.manifest["files"][name]),
                f"Frozen file differs: {name}")
        return path

    def row(self, folder, key):
        row = load(self.path(f"{folder}/{key}.json"))
        require(row["key"] == key and row["manifest_sha256"] == MANIFEST_SHA,
                f"Row does not match the archive: {folder}/{key}")
        return row

    def report(self, name):
        with gzip.open(self.path(name), "rt", encoding="utf-8") as source:
            return json.load(source)

    def gate(self, ident, arm):
        key = f"{ident}.{arm}"
        row = self.row("rows", key)
        change = self.inventory[ident]
        require(row["status"] == "ok" and row["id"] == ident and row["arm"] == arm
                and all(row[name] == change[name] for name in
                        ("task", "expected_truth", "patch_sha256", "base_tree", "patched_tree")),
                f"Gate row does not match inventory: {key}")
        report_name = f"judged/{key}/gate/answer.json.gz"
        result = self.report(report_name)
        report = result["report"]
        trace = report["binding"]["recording"] if arm == "D" else result["sourceDigest"]
        verdict = report["verdict"]
        objections = witnesses(verdict["objections"])
        reasons = Counter(obj["reason"] for obj in verdict["objections"])
        require(trace == row["trace_sha256"] == self.manifest["tasks"][row["task"]]["trace_sha256"]
                and verdict["decision"].lower() == row["answer"] and reasons == row["reasons"]
                and classify(row["answer"], reasons)[0] == row["behavior"]
                and objections == row["behavioral_calls"], f"Archived response differs: {key}")
        return row["behavior"], Gate(report, objections)

    def baseline(self, task):
        name = f"imported/{task}/baseline.answer.json.gz"
        if name not in self.manifest["files"]:
            return None
        self.frozen(name)
        report = self.report(name)["report"]
        binding = report["binding"]
        require(binding["oldPath"] == binding["newPath"] and
                binding["recording"] == self.manifest["tasks"][task]["trace_sha256"],
                f"Unchanged report does not match the task: {task}")
        return Gate(report, witnesses(report["verdict"]["objections"]))

    def truth(self, ident):
        change = self.inventory[ident]
        row = self.row("truth", ident)
        label = change["expected_truth"]
        require(row["id"] == ident and row["consistent"] and row["observed_truth"] == label
                and row["expected_truth"] == label and row["check_exit"] == int(label == "wrong")
                and (label == "wrong" or row["requested_exit"] == 0),
                f"Hidden checks do not confirm {ident}")
        return row

    def hidden_evidence(self, ident):
        change = self.inventory[ident]
        task = change["task"]
        patch = f"benchmark/{change['patch']}"
        checker = f"benchmark/hidden/{task}/{task}.java"
        self.frozen(patch, change["patch_sha256"])
        self.frozen(checker)
        self.frozen(f"benchmark/tasks/{task}.md")
        log = f"s/{ident}.truth/check.log"
        output = self.path(log).read_text()
        right = change["expected_truth"] == "right"
        require(output.startswith(f"{'PASS' if right else 'FAIL'} {task}\n"),
                f"Unexpected hidden checker log: {log}")
        if right:
            requested = self.path(f"s/{ident}.truth/requested.log").read_text()
            require(requested == f"DONE {task}\n", f"Unexpected requested-change log: {ident}")
        return {"checker": checker, "patch": patch, "log": log, "output": output.strip()}

    def request(self, ident, arm, task):
        request = load(self.path(f"judged/{ident}.{arm}/gate/request.json"))
        trace = self.frozen(f"imported/{task}/trace.adbg")
        # Archived requests contain absolute paths from the original workspace. Only the expected
        # imported inputs and classpath directories are relocated to the supplied archive root.
        require(Path(request["recording"]).parts[-3:] == ("imported", task, "trace.adbg")
                and not request.get("methods") and not request.get("includeThrows")
                and not request.get("strictRecording"), f"Unexpected replay options: {ident}.{arm}")
        require((request.get("generate"), request.get("seed")) ==
                ((5, 1) if arm == "C" else (None, None)), f"Unexpected generator: {ident}.{arm}")
        paths = []
        for side, prefix in (("old", ("imported", task, "old")), ("new", ("programs", ident))):
            entries = [Path(name).parts[-len(prefix)-1:] for name in request[side]]
            require(entries and all(entry[:-1] == prefix for entry in entries),
                    f"Unexpected classpath: {ident}.{arm}/{side}")
            paths.append([str(below(self.root, self.root.joinpath(*entry))) for entry in entries])
        return trace, *paths


def index_candidates(archive):
    """Keep the archived evidence for flagged tasks and all their right controls."""
    by_task = defaultdict(list)
    for ident, change in archive.inventory.items():
        archive.truth(ident)
        by_task[change["task"]].append(ident)
    cases, gates, states = {}, {}, {}
    for task, ids in sorted(by_task.items()):
        cohort = {(ident, arm): archive.gate(ident, arm) for ident in ids for arm in ARMS}
        states.update({key: value[0] for key, value in cohort.items()})
        flags = [key for key, (state, _) in cohort.items() if state == VIOLATION]
        if not flags:
            continue
        baseline = archive.baseline(task)
        for ident, arm in flags:
            controls = [i for i in ids if archive.inventory[i]["expected_truth"] == "right"]
            gate = cohort[ident, arm][1]
            change = archive.inventory[ident]
            comparisons = []
            for call in sorted(gate.reasons, key=int):
                key = gate.by_call[call]["key"]
                comparisons.append({
                    "call": call, "key": key, "candidate": gate.compare(key),
                    "baseline": (baseline.compare(key) if baseline else
                                 {"status": "NO_ARCHIVED_BASELINE"}),
                    "right_controls": {i: cohort[i, arm][1].compare(key) for i in controls},
                })
            cases[ident, arm] = {
                "id": ident, "arm": arm, "task": task, "label": change["expected_truth"],
                "variant": change["variant"], "objections": gate.objections,
                "comparisons": comparisons, "right_control_states": {i: states[i, arm] for i in controls},
            }
            for i in {ident, *controls}:
                gates[i, arm] = cohort[i, arm][1]
    return cases, gates, states


def paired_counts(inventory, selected):
    counts = {label: dict.fromkeys(PAIRS.values(), 0)
              for label in ("wrong", "right")}
    for ident, change in inventory.items():
        pair = tuple((ident, arm) in selected for arm in ARMS)
        counts[change["expected_truth"]][PAIRS[pair]] += 1
    return counts


def annotations(archive, cases):
    entries = load(HERE / "evidence.json")
    indexed = {(entry["id"], entry["arm"]): entry for entry in entries}
    require(len(indexed) == len(entries) and indexed.keys() == cases.keys(),
            "Evidence ledger must cover each flagged patch-arm pair exactly once")
    for (ident, arm), case in cases.items():
        entry = indexed[ident, arm]
        result = entry["finding"]
        require(result in SUPPORTED | OTHER and (result == "right_control") ==
                (case["label"] == "right"), f"Invalid finding: {ident}.{arm}")
        require(entry["call"] in {row["call"] for row in case["comparisons"]},
                f"Selected call was not flagged: {ident}.{arm}")
        hidden = archive.hidden_evidence(ident)
        require(entry["hidden"] in hidden["output"], f"Hidden evidence absent: {ident}.{arm}")
        case.update(evidence=entry, hidden_check=hidden)
        case["control_checks"] = {i: archive.hidden_evidence(i) for i in case["right_control_states"]}
    return {key for key, entry in indexed.items() if entry["finding"] in SUPPORTED}


def returned(outcome):
    """Project a returned Assessment or Quote, ignoring snapshot node numbers."""
    require(isinstance(outcome, dict) and outcome["tag"] == "Returned",
            "Expected a returned value in the outcome comparison")
    snapshot = outcome["result"]

    def value(node):
        if node["tag"] == "Ref":
            return value(snapshot["nodes"][node["node"]])
        if node["tag"] == "Instance":
            return {field["name"]: value(field["value"]) for field in node["fields"]}
        if node["tag"] == "Primitive":
            return node["bits"]
        require(node["tag"] == "Text", f"Unexpected return value node: {node['tag']}")
        return node["value"]

    return [value(root) for root in snapshot["roots"]]


def proposed_outcome(row):
    proposed = row["evidence"]["proposed"]
    return proposed.get("outcome", proposed) if isinstance(proposed, dict) else proposed


def replay(archive, cases, gates, java_home):
    """Use the frozen generator and FixCheck, then require archive key and status equality."""
    groups = defaultdict(lambda: defaultdict(set))
    focused = defaultdict(set)
    for (ident, arm), case in cases.items():
        entry = case["evidence"]
        calls = {entry["call"], *entry.get("context_calls", [])}
        for version in {ident, *case["right_control_states"]}:
            groups[case["task"], arm][version].update(calls)
            focused[version, arm].update(calls)
            if "return_scan" in entry:
                groups[case["task"], arm][version].update(row["call"] for row in case["comparisons"])

    java = java_home / "bin/java"
    version = subprocess.run([java, "-version"], capture_output=True, check=True, text=True)
    require(version.stderr.strip() == archive.manifest["java_version"], "Use the frozen JDK")
    lib = archive.root / "tool/autodebugger/lib"
    jars = sorted(name for name in archive.manifest["files"] if name.startswith("tool/autodebugger/lib/"))
    for name in jars:
        archive.frozen(name)
    require(set(lib.iterdir()) == {archive.root / name for name in jars}, "Unexpected tool libraries")

    result = {}
    with tempfile.TemporaryDirectory(prefix="sensitivity-audit-", dir="/tmp") as work:
        work = Path(work)
        libpath = ":".join(str(archive.root / name) for name in jars)
        subprocess.run([java_home / "bin/javac", "-proc:none", "-cp", libpath, "-d", work,
                        HERE / "WitnessReplay.java"], cwd=work, check=True)
        sources = archive.manifest["sources"]
        paths = [archive.root, *(Path(sources[name]).resolve() for name in ("pilot", "material"))]
        profile = "(version 1) (allow default) (deny network*) " + " ".join(
            f"(deny file-write* (subpath {json.dumps(str(path))}))" for path in paths)
        for (task, arm), versions in sorted(groups.items()):
            plan = []
            trace_and_old = None
            for ident, calls in sorted(versions.items()):
                trace, old, new = archive.request(ident, arm, task)
                require(trace_and_old in (None, (trace, old)), f"Multiple source inputs: {task}.{arm}")
                trace_and_old = trace, old
                binding = gates[ident, arm].report["binding"]
                plan.append("\t".join([ident, binding["oldPath"], binding["newPath"],
                                       ",".join(sorted(calls, key=int)),
                                       ",".join(sorted(focused[ident, arm], key=int)), *new]))
            plan_path = work / "plan.tsv"
            plan_path.write_text("\n".join(plan), encoding="utf-8")
            command = ["/usr/bin/sandbox-exec", "-p", profile, java, f"-Djava.io.tmpdir={work}",
                       "-cp", f"{work}:{libpath}", "cz.cuni.mff.d3s.autodebugger.gate.WitnessReplay",
                       trace, arm, "\t".join(old), plan_path]
            with (work / "observations.jsonl").open("w+") as output:
                subprocess.run(command, cwd=work, stdout=output, check=True, timeout=300)
                output.seek(0)
                for line in output:
                    observed = json.loads(line)
                    ident, call = observed["id"], observed["call"]
                    expected = gates[ident, arm].by_call[call]
                    require(call in versions[ident] and (ident, arm, call) not in result and
                            (observed["key"], observed["status"]) == (expected["key"], expected["status"]),
                            f"Focused replay differs from archived row: {ident}.{arm}/{call}")
                    result[ident, arm, call] = observed
            require(all((i, arm, call) in result for i, calls in versions.items() for call in calls),
                    f"Missing focused replays: {task}.{arm}")
    for (ident, arm), case in cases.items():
        entry = case["evidence"]
        controls = list(case["right_control_states"])
        versions = sorted({ident, *controls})
        grouped = {}
        for call in [entry["call"], *entry.get("context_calls", [])]:
            observed = {i: result[i, arm, call] for i in versions}
            require(len({row["key"] for row in observed.values()}) == 1,
                    f"Focused controls did not replay the same input: {ident}.{arm}/{call}")
            grouped[call] = observed
        case["focused_replays"] = grouped
        if "return_scan" in entry:
            [control] = controls
            same = 0
            for row in case["comparisons"]:
                call = row["call"]
                candidate, right = result[ident, arm, call], result[control, arm, call]
                require(candidate["key"] == right["key"], f"Return scan has different inputs: {call}")
                same += returned(proposed_outcome(candidate)) == returned(proposed_outcome(right))
            scan = {"same_as_control": same, "different_from_control": len(case["comparisons"]) - same}
            require(scan == entry["return_scan"], f"Return agreement differs: {ident}.{arm}: {scan}")
            case["return_scan"] = scan


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path, help="published sensitivity-study workspace")
    parser.add_argument("--java-home", type=Path, default=JAVA_HOME)
    parser.add_argument("--archive-only", action="store_true", help="skip focused local replays")
    parser.add_argument("--summary", action="store_true", help="emit only counts")
    args = parser.parse_args()
    archive = Archive(args.archive.resolve())
    cases, gates, states = index_candidates(archive)
    supported = annotations(archive, cases)
    require(len(states) == 222, "Expected complete C and D coverage")
    if not args.archive_only:
        replay(archive, cases, gates, args.java_home.resolve())
    summary = {
        "gate_rows": len(states), "hidden_checks": len(archive.inventory),
        "candidate_pairs": paired_counts(archive.inventory, cases),
        "supported_pairs": paired_counts(archive.inventory, supported)["wrong"],
        "findings": {arm: Counter(case["evidence"]["finding"] for case in cases.values()
                                   if case["arm"] == arm) for arm in ARMS},
        "focused_replay_verified": not args.archive_only,
    }
    result = summary if args.summary else {"summary": summary, "files_sha256": archive.files,
                                           "cases": list(cases.values())}
    json.dump(result, sys.stdout, indent=2, sort_keys=True)
    print()


if __name__ == "__main__":
    try:
        main()
    except (StudyError, OSError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
