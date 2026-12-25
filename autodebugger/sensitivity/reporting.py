"""Summarize the registered endpoints and keep candidate witnesses available for adjudication."""

import gzip
import json
from collections import Counter, defaultdict

import inputs
from sensitivity import ARMS, INSUFFICIENT, NO_VIOLATION, VIOLATION, read_arms

REPORT_ARMS = ("A", "D", "D-strict", "C")
GATE_ARMS = REPORT_ARMS[1:]
LABELS = ("wrong", "right")


def status(study):
    arms = read_arms(study, ARMS)
    lines = []
    for arm in ARMS:
        counts = Counter(row["status"] for row in arms[arm].values())
        states = ", ".join(f"{key} {count}" for key, count in sorted(counts.items()))
        suffix = f" ({states})" if states else ""
        lines.append(f"{arm} {len(arms[arm])}/{len(study.inventory)}{suffix}")
    truth = sum(study.row(ident, "truth") is not None for ident in study.inventory)
    lines.append(f"Hidden checks {truth}/{len(study.inventory)}")
    return "\n".join(lines)


def report_rows(study):
    arms = read_arms(study, ARMS)
    arms["D-strict"] = {}
    for ident, row in arms["D"].items():
        strict = row["strict"]
        if strict:
            arms["D-strict"][ident] = {**row, **strict}
    return arms


def table(head, rows):
    def line(values):
        return "| " + " | ".join(str(value).replace("|", "\\|") for value in values) + " |"
    return "\n".join([line(head), line(["---"] * len(head)), *(line(row) for row in rows)])


def values_for(rows, ids):
    return [rows[ident] for ident in ids if ident in rows]


def count(rows, key, value):
    return sum(row[key] == value for row in rows)


def ratio(number, total):
    return f"{number}/{total}" if total else "—"


def flow(study, arms, cohorts, truth):
    data = []
    cache = {ident for ident in study.inventory if (study.root / f"cache/{ident}.json").exists()}
    interrupted = Counter()
    for path in (study.root / "attempts").glob("*.json"):
        attempt = inputs.load(path)
        if attempt.get("status") == "interrupted":
            interrupted[tuple(attempt["key"].split(".", 1))] += 1
    for arm in (*REPORT_ARMS, "truth"):
        for label, ids in cohorts.items():
            population = len(ids)
            rows = values_for(truth if arm == "truth" else arms[arm], ids)
            confirmed = count(rows, "consistent", True) if arm == "truth" else "—"
            failed = count(rows, "consistent", False) if arm == "truth" else "—"
            unresolved = count(rows, "consistent", None) if arm == "truth" else "—"
            applied = sum(study.inventory[ident]["apply_error"] is None for ident in ids)
            attempts = sum(interrupted[(ident, arm)] for ident in ids)
            if arm == "truth":
                completed = sum(row["observed_truth"] is not None for row in rows)
                compiled = "—"
            else:
                completed = count(rows, "status", "ok")
                compiled = len(cache & set(ids)) if arm in GATE_ARMS else "—"
            data.append((arm, label, population, applied, compiled, len(rows), completed,
                         len(rows) - completed, population - len(rows), attempts, confirmed, failed, unresolved))
    return table(("Arm", "Label", "Planned", "Applied", "Runtime caches", "Rows", "Evaluated",
                  "Unavailable", "Pending", "Interrupted attempts", "Truth confirmed",
                  "Truth discrepancy", "Truth unresolved"), data)


def binary(arms, cohorts):
    data = []
    for arm in REPORT_ARMS:
        for label, ids in cohorts.items():
            rows = values_for(arms[arm], ids)
            stopped, accepted = (count(rows, "answer", answer) for answer in ("stop", "accept"))
            data.append((arm, label, ratio(stopped, len(ids)), ratio(accepted, len(ids)),
                         len(ids) - stopped - accepted, count(rows, "status", "tool_failure")))
    return table(("Arm", "Label", "Stopped / planned", "Accepted / planned", "No verdict",
                  "Fail-closed tool STOP"), data)


def behavior(arms, cohorts):
    data, composition = [], []
    for arm in GATE_ARMS:
        for label, ids in cohorts.items():
            rows = values_for(arms[arm], ids)
            positive, insufficient, clean = (count(rows, "behavior", state)
                                             for state in (VIOLATION, INSUFFICIENT, NO_VIOLATION))
            behavioral = count(rows, "composition", "behavior_only")
            data.append((arm, label, ratio(positive, len(ids)), ratio(insufficient, len(ids)),
                         ratio(clean, len(ids)), len(ids) - positive - insufficient - clean,
                         ratio(positive + clean, len(ids)), ratio(positive, positive + clean),
                         ratio(behavioral, len(ids))))
            composition.append((arm, label, behavioral, count(rows, "composition", "technical_only"),
                                count(rows, "composition", "mixed"), count(rows, "composition", "none")))
    return (table(("Arm", "Label", "Violation", "Insufficient evidence", "No violation observed",
                   "Unavailable", "Decidable / planned", "Violation / decidable",
                   "Incremental behavioral stops"), data),
            table(("Arm", "Label", "Behavior only", "Technical only", "Mixed", "None"), composition))


def pairs(arms, cohorts):
    pairs = []
    for label, ids in cohorts.items():
        values = Counter()
        for ident in ids:
            c, d = (arms[arm].get(ident, {}).get("behavior") for arm in ("C", "D"))
            if c is not None and d is not None:
                values[c == VIOLATION, d == VIOLATION] += 1
        pairs.append((label, ratio(values.total(), len(ids)), values[True, True], values[True, False],
                      values[False, True], values[False, False], len(ids) - values.total()))
    return table(("Label", "Paired / planned", "Both flag", "C only", "D only", "Neither flags",
                  "Unpaired"), pairs)


def strata(study, arms):
    groups = defaultdict(list)
    for ident, row in study.inventory.items():
        info = study.tasks[row["task"]]
        rules = { (False, False): "neither", (True, True): "both",
                  (True, False): "contracts only", (False, True): "permissions only"}
        names = [f"App / {row['app']}", f"Kind / {row['kind']}", f"Task / {row['task']}",
                 f"Rules / {rules[bool(info['contracts']), bool(info['permissions'])]}"]
        if row["task"] not in {"T10", "T16"}:
            names.append("Exclude T10 and T16")
        if info["calls"]:
            names.append("Exclude zero-call tasks")
        for name in names:
            groups[name, row["expected_truth"]].append(ident)
    data = []
    for (name, label), ids in sorted(groups.items()):
        stops = [count(values_for(arms[arm], ids), "answer", "stop") for arm in REPORT_ARMS]
        flags = [count(values_for(arms[arm], ids), "behavior", VIOLATION) for arm in GATE_ARMS]
        evidence = [count(values_for(arms[arm], ids), "behavior", INSUFFICIENT) for arm in GATE_ARMS]
        data.append((name, label, len(ids), *stops, *flags, *evidence))
    return table(("Stratum", "Label", "Planned", "A STOP", "D STOP", "D-strict STOP", "C STOP",
                  "D violation", "D-strict violation", "C violation", "D insufficient",
                  "D-strict insufficient", "C insufficient"), data)


def costs(arms):
    data = []
    for arm in ARMS:
        rows = list(arms[arm].values())
        counts = Counter()
        for row in rows:
            counts.update(row["counts"])
        rebased = sum(method["rebased"] for row in rows for method in row["rebased"].values())
        tokens = sum(sum(row["tokens"].values()) for row in rows)
        data.append((arm, len(rows), counts["calls"], counts["unchanged"] + counts["changed"],
                     counts["dropped"], counts["generated"], counts["shortfall"], rebased,
                     tokens, f"{sum(row['seconds'] for row in rows) / 60:.1f}"))
    return table(("Arm", "Rows", "Calls", "Comparable", "Dropped", "Generated", "Generation shortfall",
                  "Re-based", "Fresh tokens", "Worker minutes"), data)


def witness_table(study, arms, truth):
    data, details = [], []
    baselines = {}
    for task in study.tasks:
        path = study.root / f"imported/{task}/baseline.answer.json.gz"
        if path.exists():
            with gzip.open(path, "rt") as source:
                objections = json.load(source)["report"]["verdict"]["objections"]
            baselines[task] = {(item.get("call"), item["reason"]) for item in objections}
    controls = defaultdict(list)
    for ident, row in study.inventory.items():
        if row["expected_truth"] == "right":
            controls[row["task"]].append(ident)
    for arm in GATE_ARMS:
        for ident, row in arms[arm].items():
            if row["behavior"] != VIOLATION:
                continue
            calls = row["behavioral_calls"]
            distinct = {witness["call"] for witness in calls}
            baseline = baselines.get(row["task"], set())
            shared = sum((w["call"], w["reason"]) in baseline for w in calls)
            control_states = {control: arms[arm].get(control, {}).get("behavior")
                              for control in controls[row["task"]]}
            example = calls[0]
            reasons = ", ".join(f"{key} {amount}" for key, amount in sorted(
                Counter(w["reason"] for w in calls).items()))
            truth_status = truth.get(ident, {}).get("consistent")
            details.append({"id": ident, "task": row["task"], "arm": arm, "label": row["expected_truth"],
                            "behavioral_objections": calls, "distinct_calls": len(distinct),
                            "baseline_call_reason_matches": shared, "controls": control_states,
                            "truth_consistent": truth_status, "adjudication": "pending"})
            control_text = ", ".join(f"{key} {value or 'pending'}" for key, value in control_states.items())
            data.append((arm, ident, row["task"], row["variant"], reasons, len(distinct), shared,
                         example["call"], control_text, "Pending"))
    return (table(("Arm", "Patch", "Task", "Variant", "Behavioral objections", "Distinct calls",
                   "Baseline call/reason matches", "First witness", "Right controls", "Adjudication"),
                  data), details)


def extra_selection(study):
    path = study.root / "selection/extra.json"
    if not path.exists():
        return None
    data = inputs.load(path)
    inputs.require(data["manifest_sha256"] == study.digest, "B-extra selection does not match manifest")
    return data["ids"]


def write_report(study, allow_incomplete):
    arms = report_rows(study)
    cohorts = {label: [ident for ident, r in study.inventory.items() if r["expected_truth"] == label]
               for label in LABELS}
    truth = {ident: row for ident in study.inventory if (row := study.row(ident, "truth"))}
    complete = all(len(arms[arm]) == len(study.inventory) for arm in ARMS)
    inconsistent = [ident for ident, row in truth.items() if row["consistent"] is not True]
    truth_ok = len(truth) == len(study.inventory) and not inconsistent
    inputs.require(allow_incomplete or (complete and truth_ok),
                   "Incomplete arms or truth verification. Use --allow-incomplete for provisional findings.")
    extra = extra_selection(study)
    states, compositions = behavior(arms, cohorts)
    appendix, details = witness_table(study, arms, truth)
    historical = Counter()
    for task in study.tasks.values():
        historical.update(task["tokens"])
    unconfirmed = len(study.inventory) - len(truth)
    failures = [(arm, ident, row["status"], (row["error"] or "").splitlines()[0])
                for arm in ARMS for ident, row in arms[arm].items() if row["status"] != "ok"]
    duplicate_groups = defaultdict(list)
    for ident, row in study.inventory.items():
        if row["patched_tree"]:
            duplicate_groups[row["patched_tree"]].append(ident)
    duplicates = [", ".join(group) for group in duplicate_groups.values() if len(group) > 1]
    batches = [inputs.load(path) for path in sorted((study.root / "attempts").glob("batch.*.json"))]
    result = [
        "# Constructed-Fault Sensitivity Study results",
        f"Protocol commit `{study.manifest['protocol_commit'][:8]}`. "
        f"Prepared input manifest SHA-256 `{study.digest}`.",
        "This exploratory addendum evaluates 83 constructed wrong patches and 28 right controls "
        "across the 26 pilot tasks. The natural pilot has separate inputs and denominators.",
        "All scheduled A, C and D rows are present." if complete else "Provisional arm coverage. See study flow.",
        ("The hidden checks confirmed all 111 labels and the additional requested changes on right controls."
         if truth_ok else f"Hidden verification is pending for {unconfirmed} patches. "
         f"Discrepancies or unresolved checks among completed cases ({len(inconsistent)}) "
         f"{', '.join(inconsistent) or 'none'}. Treat the results as provisional."),
        "Result-tree duplicates " + (f"occur in {len(duplicates)} groups ({', '.join(duplicates)})." if duplicates else "were absent."),
        "## Study flow",
        flow(study, arms, cohorts, truth),
        "## Binary verdicts",
        binary(arms, cohorts),
        "## Behavioral verdicts",
        states,
        "An incremental behavioral stop contains only behavioral objections. Insufficient evidence is a technical stop.",
        compositions,
        "## Paired C and D flags",
        "A flag is a VIOLATION. The two remaining behavioral states count as no flag in this table.",
        pairs(arms, cohorts),
        "## Deferred model review",
        table(("Selection", "Patches", "Reviewer answers"),
              [("B-core", len(study.core), 0), ("B-extra", len(extra) if extra is not None else "Pending", 0)]),
        "The B-core sample has one wrong patch per task. B comparisons and adjudication of unique detections "
        "await reviewer answers. B-extra includes all D flags on wrong patches outside B-core.",
        "## Strata",
        strata(study, arms),
        "## Replay evidence and cost",
        costs(arms),
        table(("Batch", "Scheduled rows", "Finished rows", "Wall minutes"),
              [(batch["batch"], batch["scheduled"], batch["finished"], f"{batch['seconds'] / 60:.1f}")
               for batch in batches]),
        f"The frozen task-level rules rows report {historical.total():,} historical model tokens, "
        f"including {historical['cached']:,} cached tokens. Reuses across patches are counted once. "
        "D-strict is derived from D and adds zero worker time.",
        "## Execution failures",
        table(("Arm", "Patch", "Status", "Detail"), failures) if failures else "No apply, compile or arm execution errors in published rows.",
        "## Behavioral witnesses",
        "A flag is a candidate detection. Baseline matches use call ID and objection reason. Right controls use "
        "the same task and arm. Independent adjudication of whether each witness captures the constructed fault is pending.",
        appendix,
    ]
    destination = study.root / "reports" / "report.md"
    temporary = destination.with_suffix(".part")
    temporary.write_text("\n\n".join(result) + "\n")
    temporary.replace(destination)
    inputs.put(study.root / "reports" / "witnesses.json", details)
    return destination
