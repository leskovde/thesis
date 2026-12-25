#!/usr/bin/env python3
"""report.py <directory with rows/> [notes.tsv]     every number of the study, from the raw rows only

notes.tsv is written by people, tab-separated:
  task    T07        fix | feature | refactoring
  change  08         repairs-only                a refactoring that is wrong only because it also repairs something
  change  09         also-repairs                a right fix or feature that also repairs a fault nobody mentioned
  change  12         right | wrong               the user's decision on a failure caused by an ambiguous task
  call    02.shown.ab12cd34ef  decides | does not decide    the user's decision on a call that is unclear
"""
import json
import sys
from collections import Counter
from pathlib import Path

ARMS = ["A", "B", "C", "C-throws", "D", "D-strict", "D-author"]
# Reasons that say something about the behaviour of the change. All others are technical.
BEHAVIOUR = {"BROKEN", "UNEXPLAINED", "reviewer", "visible checks fail"}
PLANNED, FEWEST_WRONG = 30, 5
SEEN_BY_COORDINATOR = {"T10", "T16"}  # deviation 7


def load(rows, notes=()):
    """All rows by change, plus the rules by task and what people noted."""
    data = {"changes": {}, "rules": {}, "kinds": {}, "repairs": set(), "also": set(), "ruled": {},
            "surveys": {}, "methods": None, "shown": {}, "calls": {}}
    for row in rows:
        if row["key"].endswith(".rules"):
            data["rules"][row["task"]] = row
        elif row["key"].endswith(".survey"):
            data["surveys"][row["task"]] = row
        elif row["key"] == "methods":
            data["methods"] = row
        elif ".shown." in row["key"]:
            data["shown"][row["key"]] = row
        else:
            data["changes"].setdefault(row["change"], {})[row["arm"]] = row
    for arms in data["changes"].values():
        for row in arms.values():
            if "answer" in row and (row["answer"] == "accept") != (not row["reasons"]):
                raise ValueError(f"{row['key']}: the answer does not fit the reasons")
    # The strict reading of D (deviation 15) is an arm of its own in the tables. Without an answer of the
    # gate ("no contract", "tool failure") both readings stop.
    judged = [arms for arms in data["changes"].values() if "D" in arms]
    if any(arms["D"].get("strict") for arms in judged):
        for arms in judged:
            if arms["D"].get("strict") or not arms["D"].get("gate_seconds"):
                arms["D-strict"] = {**arms["D"], **(arms["D"].get("strict") or {})}
    for what, name, note in notes:
        if what == "task":
            data["kinds"][name] = note
        elif what == "call":
            data["calls"][name] = note
        elif note in ("repairs-only", "also-repairs"):
            data["repairs" if note == "repairs-only" else "also"].add(name)
        else:
            data["ruled"][name] = note
    return data


def truth(data, change):
    row = data["changes"][change].get("truth")
    known = data["ruled"].get(change) or (row and row["check"])
    return known if known in ("right", "wrong") else None


def score(data, arm, changes):
    """Counts for one arm over the changes whose truth is known and that the arm has judged."""
    result = Counter()
    for change in changes:
        row, fact = data["changes"][change].get(arm), truth(data, change)
        if row is None:
            continue
        result["questions"] += row["answer"] == "stop"
        call = settles(data, change, row)
        result["with a call"] += call is not None
        result["decided by it"] += call == "decides"
        if fact:
            result["judged"] += 1
            result["wrong"] += fact == "wrong"
            result["right"] += fact == "right"
            result["wrong accepted"] += fact == "wrong" and row["answer"] == "accept"
            result["wrong, by behaviour"] += fact == "wrong" and bool(BEHAVIOUR & row["reasons"].keys())
            result["right stopped"] += fact == "right" and row["answer"] == "stop"
    return result


def settles(data, change, row):
    """Whether the call that a stop shows decides the matter; None if the stop shows none."""
    if row["answer"] != "stop" or not row.get("shown"):
        return None
    key = f"{change}.shown.{row['shown']['name']}"
    return data["calls"].get(key) or data["shown"].get(key, {}).get("answer", "not judged")


def cost(data, arm, changes):
    """Tokens, seconds and reported dollars (None if unpriced). Shared rules count once."""
    seconds, tasks, uses = 0.0, set(), []
    for change in changes:
        row = data["changes"][change].get(arm)
        if row is None:
            continue
        seconds += row["seconds"]
        uses.append(row.get("own", {}))
        if row.get("rules_from", "").endswith(".rules"):
            tasks.add(row["task"])
    for task in tasks:
        rules = data["rules"][task]
        seconds += rules["seconds"]
        uses.append(rules)

    tokens, dollars, unpriced = Counter(), 0.0, False
    for use in uses:
        usage = use.get("tokens", {})
        price = use.get("dollars") or 0.0
        tokens.update(usage)
        dollars += price
        # Codex rows record token use but leave dollars at zero when no price is reported.
        if not price and any(usage.values()):
            unpriced = True
    return tokens, seconds, None if unpriced else dollars


def reasons(data, arm, changes):
    """Per reason: how many changes it stopped, how many it stopped alone, and how many of those are right."""
    result = {}
    for change in changes:
        row = data["changes"][change].get(arm)
        for reason in row["reasons"] if row else ():
            line = result.setdefault(reason, Counter())
            alone = len(row["reasons"]) == 1
            line["changes"] += 1
            line["alone"] += alone
            line["alone, right"] += alone and truth(data, change) == "right"
    return result


def stop_rules(data, changes):
    """'What ends it', word by word. Each entry is (rule, holds, numbers); holds is None for no verdict."""
    a = {arm: score(data, arm, changes) for arm in ARMS}
    wrong = sum(truth(data, c) == "wrong" for c in changes)
    enough = wrong >= FEWEST_WRONG

    def no_worse(one, other):
        return (a[one]["wrong accepted"] <= a[other]["wrong accepted"]
                and a[one]["right stopped"] <= a[other]["right stopped"])

    def numbers(*arms):
        return "; ".join(f"{x}: {a[x]['wrong accepted']} wrong accepted, {a[x]['right stopped']} right stopped" for x in arms)
    # Deviation 8: the variant of C that does better decides. If any variant is as good as D on both, the better one is.
    better = [arm for arm in ("C", "C-throws") if no_worse(arm, "D")]
    return [
        ("Drop the gate: D stops more than half of the right changes", 2 * a["D"]["right stopped"] > a["D"]["right"],
         f"{a['D']['right stopped']} of {a['D']['right']}"),
        ("Drop the gate: B accepts no more wrong changes than D and stops no more right ones",
         no_worse("B", "D") if enough else None, numbers("B", "D")),
        ("Drop recorded calls: C does as well as D on both", bool(better) if enough else None, numbers("C", "C-throws", "D")),
        (f"No verdict on the last two: fewer than {FEWEST_WRONG} of the changes are wrong", not enough, f"{wrong} wrong"),
    ]


def complete(data, changes):
    """Changes with a truth and an answer of every arm that the stop rules need."""
    return [c for c in changes if truth(data, c) and {"B", "C", "C-throws", "D"} <= data["changes"][c].keys()]


def table(head, lines):
    # What a session wrote may contain line breaks and bars.
    lines = [[" ".join(str(cell).split()).replace("|", "\\|") for cell in line] for line in lines]
    widths = [max(len(str(line[i])) for line in [head, *lines]) for i in range(len(head))]
    for n, line in enumerate([head, *lines]):
        print("| " + " | ".join(str(cell).ljust(w) for cell, w in zip(line, widths)) + " |")
        if n == 0:
            print("|" + "|".join("-" * (w + 2) for w in widths) + "|")
    print()


def show_arms(data, changes):
    lines = []
    for arm in ARMS:
        s = score(data, arm, changes)
        n = sum(arm in data["changes"][c] for c in changes)
        if not n:
            continue
        tokens, seconds, dollars = cost(data, arm, changes)
        price = "n/a" if dollars is None else f"{dollars:.2f}"
        lines.append([arm, n, f"{s['wrong accepted']} of {s['wrong']}", s["wrong, by behaviour"],
                      s["wrong"] - s["wrong accepted"] - s["wrong, by behaviour"], f"{s['right stopped']} of {s['right']}",
                      s["questions"], s["with a call"], s["decided by it"], f"{sum(tokens.values()):,}", f"{tokens['output']:,}",
                      price, f"{seconds / 60:.1f}", f"{seconds / 60 / n:.1f}"])
    table(["Arm", "Changes", "Wrong accepted", "Wrong stopped by behaviour", "only technical", "Right stopped", "Questions",
           "with a call", "that decides", "Tokens", "of them output", "Dollars at list price", "Minutes", "per change"], lines)


def show(data):
    changes = sorted(data["changes"])
    print("# Results\n")
    judged = [c for c in changes if truth(data, c)]
    print(f"{len(changes)} changes with rows, {len(judged)} with a known truth, "
          f"{sum(truth(data, c) == 'wrong' for c in judged)} of them wrong.\n")
    show_arms(data, changes)
    without = [c for c in changes if task(data, c) not in SEEN_BY_COORDINATOR]
    if without != changes:
        print("## Without T10 and T16 (deviation 7)\n")
        show_arms(data, without)
    kinds = sorted({data["kinds"].get(task(data, c), "unknown kind") for c in changes})
    for kind in kinds if len(kinds) > 1 else ():
        print(f"## Only {kind}\n")
        show_arms(data, [c for c in changes if data["kinds"].get(task(data, c), "unknown kind") == kind])

    print("## Refactorings that also repair something (deviation 10)\n")
    if data["repairs"]:
        print("Counted as wrong above. Without them:\n")
        show_arms(data, [c for c in changes if c not in data["repairs"]])
        table(["Change", *ARMS], [[c, *(data["changes"][c].get(a, {}).get("answer", "") for a in ARMS)]
                                  for c in sorted(data["repairs"])])
    else:
        print("None is noted. Whoever compares the wrong refactorings with the hidden checks notes them.\n")

    print("## Fixes and features that also repair an unmentioned fault (item 21)\n")
    if data["also"]:
        print("They count as what the hidden check says. Only these:\n")
        show_arms(data, sorted(data["also"] & set(changes)))
    else:
        print("None is noted.\n")

    print("## Why the arms stopped\n")
    table(["Arm", "Reason", "Changes", "the only reason", "of these right"],
          [[arm, reason, n["changes"], n["alone"], n["alone, right"]] for arm in ARMS
           for reason, n in sorted(reasons(data, arm, changes).items(), key=lambda x: -x[1]["changes"])])

    print("## What ends it\n")
    done = complete(data, changes)
    if len(done) != PLANNED:
        print(f"**Provisional.** The rules are about {PLANNED} changes, and {len(done)} are complete.\n")
    table(["Rule", "Holds", "Numbers"], [[rule, {True: "YES", False: "no", None: "no verdict"}[holds], numbers]
                                         for rule, holds, numbers in stop_rules(data, done)])

    show_methods(data)
    show_calls(data)
    show_recordings(data)
    print("## Recordings and rules\n")
    lines = []
    for name, row in sorted(data["rules"].items()):
        rec, itself = row.get("recording", {}), row.get("itself", {})
        seen = itself.get("counts", {})
        lines.append([name, "yes" if row["ok"] else row["reason"], len(row.get("refusals", [])),
                      "yes" if row.get("remarked") else "", ", ".join(row.get("always_wrong", [])),
                      ", ".join(row.get("told", [])),
                      sum(row["tokens"].values()), rec.get("calls", ""),
                      rec.get("dropped", ""), rec.get("with_gaps", ""), rebased(itself), seen.get("unknown", 0) + seen.get("unfaithful", 0),
                      ", ".join(itself.get("reasons", {})) or itself.get("answer", "")])
    table(["Task", "Rules", "Refused", "Sent back once", "Says always wrong", "Told: not comparable", "Tokens", "Calls", "Dropped",
           "With gaps", "Re-based", "Not comparable", "Old program against itself"],
          lines)

    print("## Every change\n")
    table(["Change", "Task", "Author", "Commit", "Truth", "Asked for", *ARMS, "Re-based in D"],
          [[c, task(data, c), next((r["author"] for r in data["changes"][c].values() if "author" in r), ""),
            next((r["commit"][:8] for r in data["changes"][c].values() if "commit" in r), ""),
            (truth(data, c) or "unknown") + (" (ruled)" if c in data["ruled"] else ""),
            data["changes"][c].get("truth", {}).get("requested", ""),
            *(cell(data["changes"][c].get(a)) for a in ARMS),
            rebased(data["changes"][c].get("D", {}))] for c in changes])

    limits = []
    for change in changes:
        for arm in ("C", "C-throws", "D", "D-author"):
            row = data["changes"][change].get(arm, {})
            limits.extend([change, arm, f"{f['class']}::{f['field']}", f["calls"], "Added field left out"]
                          for f in row.get("added_fields", []))
            limits.extend([change, arm, path, calls, "Output compared between replays"]
                          for path, calls in sorted(row.get("replayed_writes", {}).items()))
    if limits:
        print("## Added fields and file or socket writes\n")
        table(["Change", "Arm", "Field or output", "Calls", "Comparison"], limits)


def rebased(row):
    methods = row.get("rebased")
    return "" if methods is None else sum(m["rebased"] for m in methods.values())


def show_methods(data):
    print("## Listed methods that cannot be checked\n")
    if data["methods"] is None:
        print("No survey.\n")
        return
    table(["Program", "Method", "Calls", "in tasks", "Why"],
          [[program, name, m["calls"], m["tasks"], m["reason"]] for program, removed in data["methods"]["removed"].items()
           for name, m in removed.items()])
    ignored = {}
    for name, methods in data["methods"]["ignored"].items():
        for method in methods:
            ignored.setdefault(method, []).append(name)
    if ignored:
        print("Not called, and therefore ignored:\n")
        table(["Method", "in tasks"], [[m, " ".join(t)] for m, t in sorted(ignored.items())])
    failed = [f"{t}: {r['detail']}" for t, r in data["surveys"].items() if not r["ok"]]
    if failed:
        print("Surveys that failed:\n\n- " + "\n- ".join(failed) + "\n")


def show_recordings(data):
    print("## Recorded again (item 23)\n")
    made = [(f"{t}, survey", r) for t, r in data["surveys"].items()] + [(f"{t}, rules", r) for t, r in data["rules"].items()]
    made += [(f"{c}, D-author", arms["D-author"]["rules"]) for c, arms in data["changes"].items()
             if "rules" in arms.get("D-author", {})]
    attempts = [(name, n, a) for name, row in sorted(made, key=lambda m: m[0])
                for n, a in enumerate(row.get("recordings", []), 1)]
    lost = sum(a["comparable"] == 0 for _, _, a in attempts)
    print(f"{len(attempts)} recordings, {lost} of them without a call that is comparable with itself.\n")
    if attempts:
        table(["For", "Recording", "Calls", "Comparable", "Reason"],
              [[name, n, a["calls"] if a["calls"] is not None else "",
                a["comparable"] if a["comparable"] is not None else "", a["reason"] or ""]
               for name, n, a in attempts])


def show_calls(data):
    print("## Does the shown call decide the matter?\n")
    lines = []
    for key, row in sorted(data["shown"].items()):
        arms = [a for a, r in data["changes"].get(row["change"], {}).items()
                if r.get("answer") == "stop" and (r.get("shown") or {}).get("name") == row["name"]]
        lines.append([key, ", ".join(arms), row["answer"], data["calls"].get(key, ""), row["comment"]])
    table(["Call", "Shown by", "Session", "A person", "Why"], lines)
    uses = [r["own"] for r in data["shown"].values()]
    print(f"{len(uses)} sessions, {sum(sum(u['tokens'].values()) for u in uses):,} tokens, "
          f"{sum(r['seconds'] for r in data['shown'].values()) / 60:.1f} minutes. Not part of the cost of an arm.\n")


def cell(row):
    return "" if row is None else "accept" if row["answer"] == "accept" else "stop: " + ", ".join(row["reasons"])


def task(data, change):
    return next(iter(data["changes"][change].values()))["task"]


def main():
    root = Path(sys.argv[1])
    notes = root / "notes.tsv" if len(sys.argv) < 3 else Path(sys.argv[2])
    noted = [line.split("\t")[:3] for line in notes.read_text().splitlines() if line.strip()] if notes.exists() else []
    data = load([json.loads(f.read_text()) for f in sorted((root / "rows").glob("*.json"))], noted)
    show(data)


if __name__ == "__main__":
    main()
