#!/usr/bin/env python3
"""Analyze the frozen pilot from its saved verdicts, without rerunning the gate."""

import argparse
from collections import Counter
from fractions import Fraction
import gzip
from hashlib import sha256
import json
from math import comb
from pathlib import Path


ARMS = ("C", "C-throws", "D", "D-strict")
TECHNICAL_VETOES = {"UNEXERCISED", "INCOMPARABLE"}
VIOLATIONS = {"BROKEN", "UNEXPLAINED", "WEAKER"}
POLICIES = ("Frozen D", "Ignore File#exists()", "Drop UNEXERCISED",
            "Drop INCOMPARABLE", "Three-valued")
SAMPLE_SIZES = (1, 5, 10, 25, 50, 100, 250, 500, 1000, None)
FILE_EXISTS = "Unused recorded crossing java.io.File#exists()Z"


def technical_decision(reasons):
    return "stop" if TECHNICAL_VETOES.intersection(reasons) else "accept"


def verify_classifier(changes):
    results = {}
    for arm in ARMS:
        mismatches = [
            change["change"] for change in changes
            if technical_decision(change["arms"][arm]["reasons"]) != change["arms"][arm]["answer"]
        ]
        results[arm] = {
            "matches": len(changes) - len(mismatches),
            "total": len(changes),
            "mismatches": mismatches,
        }
    return results


def incomparable_cause(detail):
    # A two-sided replay failure must be entirely due to this crossing to be ignored.
    sides = detail.split(" / ")
    if all(side.endswith(": " + FILE_EXISTS) for side in sides):
        return "File#exists()"
    for marker, category in (
        ("Read the new field ", "added field read"),
        ("Changed field count in class ", "schema evolution (field count)"),
        ("Changed field layout in class ", "field layout"),
        ("NoSuchMethodException:", "signature change"),
    ):
        if marker in detail:
            return category
    return "other incomparable"


def policy_decisions(objections):
    reasons = {o["reason"] for o in objections}
    without_file_exists = {
        o["reason"] for o in objections
        if o["reason"] != "INCOMPARABLE" or incomparable_cause(o["detail"]) != "File#exists()"
    }
    three_valued = "VIOLATION" if reasons & VIOLATIONS else (
        "INSUFFICIENT EVIDENCE" if reasons else "ACCEPT"
    )
    return dict(zip(POLICIES, (
        "STOP" if reasons else "ACCEPT",
        "STOP" if without_file_exists else "ACCEPT",
        "STOP" if reasons - {"UNEXERCISED"} else "ACCEPT",
        "STOP" if reasons - {"INCOMPARABLE"} else "ACCEPT",
        three_valued,
    )))


def availability(total, vetoes, size):
    """Exact probability that a uniform subset of min(size, total) calls has no veto."""
    if not 0 <= vetoes <= total or (size is not None and size < 0):
        raise ValueError("expected 0 <= vetoes <= total and a nonnegative sample size")
    drawn = total if size is None else min(size, total)
    return Fraction(comb(total - vetoes, drawn), comb(total, drawn))


def evidence_volume(changes):
    right = [change for change in changes if change["truth"] == "right"]
    rows = []
    for size in SAMPLE_SIZES:
        same = cross = fixed = Fraction()
        for change in right:
            total = change["calls"]
            same += availability(total, change["same_version_vetoes"], size)
            probability = availability(total, change["cross_version_vetoes"], size)
            cross += probability
            if not (change["arms"]["D"]["reasons"].keys() - {"INCOMPARABLE"}):
                fixed += probability
        rows.append({
            "sample": "full" if size is None else size,
            "same_version_veto_only": float(same / len(right)),
            "d_incomparable_veto_only": float(cross / len(right)),
            "d_other_vetoes_fixed": float(fixed / len(right)),
        })
    return rows


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def read_report(path):
    with gzip.open(path, "rt", encoding="utf-8") as file:
        return json.load(file)["report"]


def incomparable_calls(report, label):
    calls = {o["call"] for o in report["verdict"]["objections"] if o["reason"] == "INCOMPARABLE"}
    if None in calls or not calls <= {row["id"] for row in report["facts"]["rows"]}:
        raise ValueError(f"{label}: incomparable veto outside the call population")
    return calls


def diff_example(root, number, objections, report):
    if not any(o["reason"] == "UNEXPLAINED" for o in objections):
        return None
    # D can show an incomparable call before it shows an unexplained difference.
    for arm in ("D", "C", "C-throws"):
        saved = report if arm == "D" else read_report(
            root / "judged" / f"{number}.{arm}" / "gate" / "answer.json.gz"
        )
        example = saved["example"]
        if example and example["difference"] and any(
            o["call"] == example["id"] and o["reason"] == "UNEXPLAINED"
            for o in saved["verdict"]["objections"]
        ):
            return {"arm": arm, "call": example["id"], **example["difference"]}
    return None


def analyze(root):
    rows = root / "rows"
    submitted = sorted(read_json(root / "changes.json"), key=lambda row: row["number"])
    if [row["number"] for row in submitted] != [f"{i:02}" for i in range(1, 31)]:
        raise ValueError("expected the 30 frozen submissions, numbered 01 through 30")
    methods = read_json(rows / "methods.json")
    surveys = {}
    baselines = {}
    changes = []
    for submission in submitted:
        number, task = submission["number"], submission["task"]
        arms = {arm: read_json(rows / f"{number}.{arm}.json") for arm in ARMS[:-1]}
        arms["D-strict"] = arms["D"]["strict"]
        truth = read_json(rows / f"{number}.truth.json")["check"]
        if truth not in {"right", "wrong"}:
            raise ValueError(f"{number}: unknown truth {truth!r}")
        if task not in surveys:
            surveys[task] = read_json(rows / f"{task}.survey.json")
            rules = read_json(rows / f"{task}.rules.json")
            itself = rules["itself"]
            baselines[task] = (itself["counts"]["calls"], itself["reasons"].get("INCOMPARABLE", 0))
            if baselines[task][0] != rules["recording"]["calls"]:
                raise ValueError(f"{task}: same-version call count differs from the recording")
        program = surveys[task]["program"]
        excluded = methods["removed"].get(program, {})
        report = read_report(root / "judged" / f"{number}.D" / "gate" / "answer.json.gz")
        objections = report["verdict"]["objections"]
        counts = Counter(o["reason"] for o in objections)
        decisions = policy_decisions(objections)
        total, same_vetoes = baselines[task]
        cross_vetoes = len(incomparable_calls(report, number))
        if (counts != arms["D"]["reasons"]
                or decisions["Frozen D"].lower() != arms["D"]["answer"]
                or total != len(report["facts"]["rows"]) or total != arms["D"]["counts"]["calls"]):
            raise ValueError(f"{number}: D answer, objections or call counts disagree")
        uncovered = [o["detail"] for o in objections if o["reason"] == "UNEXERCISED"]
        changes.append({
            "change": number, "task": task, "program": program, "truth": truth,
            "arms": {arm: {key: row[key] for key in ("answer", "reasons")} for arm, row in arms.items()},
            "calls": total, "same_version_vetoes": same_vetoes, "cross_version_vetoes": cross_vetoes,
            "unexercised": uncovered,
            "survey_excluded_unexercised": [
                method for method in uncovered if method.split("(")[0] in excluded
            ],
            "incomparable_causes": dict(Counter(
                incomparable_cause(o["detail"]) for o in objections if o["reason"] == "INCOMPARABLE"
            )),
            "unexplained_example": diff_example(root, number, objections, report),
            "policies": decisions,
        })

    if Counter(change["truth"] for change in changes) != {"right": 29, "wrong": 1}:
        raise ValueError("expected the frozen truth split of 29 right changes and one wrong change")
    categories = Counter()
    category_calls = Counter()
    for change in changes:
        categories.update(change["incomparable_causes"].keys())
        category_calls.update(change["incomparable_causes"])

    return {
        "freeze_sha256": sha256((root / "freeze.json").read_bytes()).hexdigest(),
        "classifier": verify_classifier(changes),
        "right_stops_by_arm": {
            arm: sum(c["truth"] == "right" and c["arms"][arm]["answer"] == "stop" for c in changes)
            for arm in ARMS
        },
        "changes": changes,
        "d_reasons_by_change": dict(Counter(
            reason for change in changes for reason in change["arms"]["D"]["reasons"]
        )),
        "d_incomparable_by_cause": {
            cause: {"changes": categories[cause], "calls": category_calls[cause]}
            for cause in sorted(categories)
        },
        "policies": {
            policy: {
                truth: dict(Counter(c["policies"][policy] for c in changes if c["truth"] == truth))
                for truth in ("right", "wrong")
            }
            for policy in POLICIES
        },
        "survey_removed": methods["removed"],
        "survey_listed": len({
            method for survey in surveys.values() if survey["ok"] for method in survey["methods"]
        }),
        "same_version": {"calls": sum(n for n, _ in baselines.values()),
                         "vetoes": sum(k for _, k in baselines.values()), "units": len(baselines)},
        "cross_version": {"calls": sum(c["calls"] for c in changes),
                          "vetoes": sum(c["cross_version_vetoes"] for c in changes),
                          "units": len(changes)},
        "evidence_volume": evidence_volume(changes),
    }


def table(headers, rows):
    def line(cells):
        escaped = [str(cell).replace("|", r"\|") for cell in cells]
        return "| " + " | ".join(escaped) + " |"

    print(line(headers))
    print(line(["---"] * len(headers)))
    for row in rows:
        print(line(row))
    print()


def format_counts(counts):
    return ", ".join(f"{key} ({value:,})" for key, value in counts.items()) or "—"


def print_markdown(result):
    print(f"Frozen manifest SHA-256 `{result['freeze_sha256']}`\n")
    print("## Technical classifier\n")
    table(("Arm", "Exact matches", "Right changes stopped", "Mismatched changes"), (
        (arm, f"{row['matches']}/{row['total']}", f"{result['right_stops_by_arm'][arm]}/29",
         ", ".join(row["mismatches"]) or "—")
        for arm, row in result["classifier"].items()
    ))
    print("## Replay populations\n")
    table(("Comparison", "Units", "Incomparable calls", "Total calls"), (
        (label, row["units"], f"{row['vetoes']:,}", f"{row['calls']:,}")
        for label, row in (("Same version (tasks)", result["same_version"]),
                           ("D cross version (changes)", result["cross_version"]))
    ))
    excluded = result["survey_removed"]
    print(f"## Survey exclusions ({sum(map(len, excluded.values()))}/{result['survey_listed']})\n")
    table(("Program", "Excluded method", "Survey calls", "Tasks", "Saved reason"), (
        (program, f"`{method}`", f"{row['calls']:,}", row["tasks"], row["reason"])
        for program, methods in excluded.items() for method, row in methods.items()
    ))
    print("## D stop taxonomy\n")
    print("Changes with each objection: " + format_counts(result["d_reasons_by_change"]) + ".\n")
    table(("Incomparable cause", "Changes", "Calls"), (
        (cause, counts["changes"], f"{counts['calls']:,}")
        for cause, counts in result["d_incomparable_by_cause"].items()
    ))
    table(("Change / task", "Truth", "D", "Objections (count)", "Incomparable cause (calls)",
           "Unexercised methods also excluded at survey", "Unexplained example"), (
        (f"{c['change']}/{c['task']}", c["truth"], c["arms"]["D"]["answer"].upper(),
         format_counts(c["arms"]["D"]["reasons"]), format_counts(c["incomparable_causes"]),
         ", ".join(f"`{m}`" for m in dict.fromkeys(
             method.split("(")[0] for method in c["survey_excluded_unexercised"]
         )) or "—",
         example_text(c["unexplained_example"]))
        for c in result["changes"]
    ))
    print("## Counterfactual policies\n")
    table(("Policy", "Right changes (29)", "Wrong change (1)", "Changes flipped to ACCEPT"), (
        (policy, format_counts(result["policies"][policy]["right"]),
         format_counts(result["policies"][policy]["wrong"]),
         ", ".join(c["change"] for c in result["changes"]
                   if c["policies"]["Frozen D"] == "STOP" and c["policies"][policy] == "ACCEPT") or "—")
        for policy in POLICIES
    ))
    print("## Evidence volume\n")
    print("Mean probability of acceptance over 29 right changes. Sample sizes are capped at each "
          "recording's call count. An empty subset triggers no per-call veto.\n")
    table(("Calls sampled", "Same-version veto only", "D incomparable veto only", "D other vetoes fixed"), (
        (row["sample"], f"{row['same_version_veto_only']:.4%}", f"{row['d_incomparable_veto_only']:.4%}",
         f"{row['d_other_vetoes_fixed']:.4%}")
        for row in result["evidence_volume"]
    ))


def example_text(example):
    if example is None:
        return "—"
    return (f"{example['arm']} call {example['call']}, `{example['path']}` "
            f"(`{example['before']}` → `{example['after']}`)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pilot-dir", required=True, type=Path)
    parser.add_argument("--json", action="store_true", help="emit JSON instead of Markdown")
    args = parser.parse_args()
    try:
        result = analyze(args.pilot_dir)
    except (OSError, EOFError, KeyError, ValueError) as error:
        parser.exit(1, f"ablations: {error}\n")
    if args.json:
        print(json.dumps(result, indent=2))
    else:
        print_markdown(result)
    return int(any(row["mismatches"] for row in result["classifier"].values()))


if __name__ == "__main__":
    raise SystemExit(main())
