"""python3 -m unittest test_report     the report on eight made-up changes, worked out by hand

change  truth  B     C     C-throws  D      reasons of D
01      wrong  stop  ok    stop      stop   BROKEN, UNEXPLAINED     same task as 02
02      wrong  ok    ok    ok        stop   BROKEN
03      wrong  stop  stop  stop      ok
04      wrong  stop  ok    ok        ok
05      right  ok    ok    ok        ok
06      right  stop  ok    ok        stop   tool failure            the gate crashed: no strict answer
07      right  ok    stop  ok        ok                             strict: stop
08      wrong  ok    stop  ok        stop   UNEXPLAINED             a refactoring that repairs something
"""
import contextlib
import io
import unittest

import report
from common import summary

TRUTH = dict(zip(["01", "02", "03", "04", "05", "06", "07", "08"], "wwwwrrrw"))
STOPS = {"A": "", "B": "01 03 04 06", "C": "03 07 08", "C-throws": "01 03", "D": "01 02 06 08"}
D_REASONS = {"01": {"BROKEN": 3, "UNEXPLAINED": 2}, "02": {"BROKEN": 1}, "06": {"tool failure": 1}, "08": {"UNEXPLAINED": 9}}
TASKS = {"01": "T01", "02": "T01"}


def rows():
    result = [{"key": f"{t}.rules", "task": t, "ok": True, "tokens": {"input": 100, "cached": 1000, "output": 10},
               "dollars": 0.5, "seconds": 60, "prompts": 1} for t in ["T01", *(f"T{n:02d}" for n in range(3, 9))]]
    for change, fact in TRUTH.items():
        about = {"change": change, "task": TASKS.get(change, "T" + change), "author": "haiku"}
        for arm, stops in STOPS.items():
            stop = change in stops.split()
            reasons = (D_REASONS[change] if arm == "D" else {"reviewer": 1}) if stop else {}
            row = {**about, "key": f"{change}.{arm}", "arm": arm, "answer": "stop" if stop else "accept",
                   "reasons": reasons, "first": None, "shown": {"name": "x"} if stop and arm == "D" else None, "seconds": 30}
            if arm == "B":
                row["own"] = {"tokens": {"input": 5, "cached": 50, "output": 5}, "dollars": 0.1}
            if arm not in ("A", "B"):
                row["rules_from"] = about["task"] + ".rules"
            if arm == "D" and change != "06":
                strict = {"answer": "stop", "reasons": {"INCOMPARABLE": 4}} if change == "07" else {k: row[k] for k in ("answer", "reasons")}
                row.update(gate_seconds={"replays": 1}, strict=strict)
            result.append(row)
        result.append({**about, "key": f"{change}.truth", "arm": "truth", "check": {"w": "wrong", "r": "right"}[fact],
                       "requested": "done"})
    return result


class ReportTest(unittest.TestCase):
    def setUp(self):
        self.data = report.load(rows(), [("change", "08", "repairs-only")])
        self.all = sorted(TRUTH)

    def errors(self, arm, data=None):
        s = report.score(data or self.data, arm, self.all)
        return s["wrong accepted"], s["wrong"], s["right stopped"], s["right"], s["questions"]

    def test_errors_of_each_arm(self):
        self.assertEqual((5, 5, 0, 3, 0), self.errors("A"))
        self.assertEqual((2, 5, 1, 3, 4), self.errors("B"))         # accepts 02 08, stops 06
        self.assertEqual((3, 5, 1, 3, 3), self.errors("C"))         # accepts 01 02 04, stops 07
        self.assertEqual((3, 5, 0, 3, 2), self.errors("C-throws"))  # accepts 02 04 08
        self.assertEqual((2, 5, 1, 3, 4), self.errors("D"))         # accepts 03 04, stops 06
        self.assertEqual((2, 5, 2, 3, 5), self.errors("D-strict"))  # stops 06 and 07

    def test_behaviour_or_only_technical(self):
        changed = rows()
        for row in changed:
            if row["key"] == "02.D":
                row["reasons"] = {"INCOMPARABLE": 7}
            if row["key"] == "08.D":  # one reason about behaviour is enough
                row["reasons"] = {"INCOMPARABLE": 7, "UNEXPLAINED": 1}
        s = report.score(report.load(changed), "D", self.all)
        # Of five wrong ones 03 and 04 are accepted, 01 and 08 stopped for behaviour, 02 only technically.
        self.assertEqual((2, 2), (s["wrong accepted"], s["wrong, by behaviour"]))
        self.assertEqual(3, report.score(self.data, "B", self.all)["wrong, by behaviour"])

    def test_shown_calls(self):
        # D stops 01, 02, 06 and 08, and shows a call each time.
        shown = [{"key": f"{c}.shown.x", "change": c, "name": "x", "answer": answer, "comment": "a | b\nc", "seconds": 1,
                  "own": {"tokens": {"input": 1}}} for c, answer in [("01", "decides"), ("02", "unclear"), ("06", "unclear")]]
        data = report.load(rows() + shown, [("call", "02.shown.x", "decides"), ("call", "06.shown.x", "does not decide")])
        s = report.score(data, "D", self.all)
        self.assertEqual((4, 2), (s["with a call"], s["decided by it"]))
        self.assertEqual("not judged", report.settles(data, "08", data["changes"]["08"]["D"]))
        self.assertEqual(0, report.score(data, "B", self.all)["with a call"])
        self.assertIn("| 02.shown.x | D, D-strict | unclear | decides         | a \\| b c |", self.shown(data))

    def test_methods_and_unmentioned_repairs(self):
        methods = {"key": "methods", "recorded": {}, "ignored": {"T02": ["b.B#n"], "T03": ["b.B#n"]},
                   "removed": {"app": {"a.A#m": {"calls": 250, "tasks": 2, "reason": "a gap"}}}}
        text = self.shown(report.load(rows() + [methods], [("change", "06", "also-repairs")]))
        self.assertIn("| app     | a.A#m  | 250   | 2        | a gap |", text)
        self.assertIn("| b.B#n  | T02 T03  |", text)
        # Change 06 is right although it repairs more, so stopping it stays an error of the gate.
        part = text.split("(item 21)")[1].split("##")[0]
        self.assertRegex(part, r"\| D +\| 1 +\| 0 of 0 +\| 0 +\| 0 +\| 1 of 1 ")

    def test_recorded_again(self):
        lost, good = {"calls": 9, "comparable": 0, "reason": "order"}, {"calls": 9, "comparable": 9, "reason": None}
        changed = rows()
        changed[0]["recordings"] = [lost, good]
        changed.append({**changed[-1], "key": "08.D-author", "arm": "D-author", "answer": "accept", "reasons": {},
                        "seconds": 1, "rules": {"recordings": [good]}})
        text = self.shown(report.load(changed))
        self.assertIn("3 recordings, 1 of them without", text)
        self.assertRegex(text, r"\| T01, rules +\| 1 +\| 9 +\| 0 +\| order")
        self.assertRegex(text, r"\| T01, rules +\| 2 +\| 9 +\| 9 +\|")

    def test_comparison_limits(self):
        verdict = {"decision": "accept", "objections": []}
        response = {"report": {"verdict": verdict, "totals": {}, "facts": {"rows": []}, "timingsNanos": {},
                               "baseline": {"underStrictRule": verdict, "rebased": []}}}
        self.assertEqual([], summary(response)["added_fields"])
        self.assertEqual({}, summary(response)["replayed_writes"])

        response["report"]["addedFields"] = [{"declaringClass": "a.A", "field": "extra", "calls": "3"}]
        response["report"]["baseline"]["written"] = [{"path": "writes/receiver.log", "calls": ["2", "7"]}]
        changed = rows()
        next(r for r in changed if r["key"] == "05.D").update(summary(response))
        text = self.shown(report.load(changed))
        self.assertRegex(text, r"\| 05 +\| D +\| a.A::extra +\| 3 +\| Added field left out")
        self.assertRegex(text, r"\| 05 +\| D +\| writes/receiver.log +\| 2 +\| Output compared between replays")
        self.assertEqual(1, text.count("writes/receiver.log"))

    def test_shared_rules_cost_once(self):
        tokens, seconds, dollars = report.cost(self.data, "D", ["01", "02", "03"])
        self.assertEqual(2 * 1110, sum(tokens.values()))
        self.assertEqual(3 * 30 + 2 * 60, seconds)
        self.assertEqual(1.0, dollars)
        self.assertEqual(8 * 60, sum(report.cost(self.data, "B", self.all)[0].values()))

    def test_list_price_requires_a_price_for_all_model_usage(self):
        text = self.shown(self.data)
        self.assertRegex(text, r"\| A +\|[^\n]*\| 0\.00 +\|")
        self.assertRegex(text, r"\| B +\|[^\n]*\| 0\.80 +\|")

        changed = rows()
        review = next(row for row in changed if row["key"] == "01.B")
        review["own"].update(models=["astra"], dollars=0.0)
        self.assertRegex(self.shown(report.load(changed)), r"\| B +\|[^\n]*\| n/a +\|")

        rules = next(row for row in changed if row["key"] == "T01.rules")
        del rules["dollars"]
        self.assertRegex(self.shown(report.load(changed)), r"\| D +\|[^\n]*\| n/a +\|")

    def test_reasons(self):
        found = {k: tuple(v[n] for n in ("changes", "alone", "alone, right"))
                 for k, v in report.reasons(self.data, "D", self.all).items()}
        self.assertEqual({"BROKEN": (2, 1, 0), "UNEXPLAINED": (2, 1, 0), "tool failure": (1, 1, 1)}, found)

    def rules(self, data):
        return [holds for _, holds, _ in report.stop_rules(data, self.all)]

    def test_what_ends_it(self):
        # D stops 1 of 3. B equals D with 2 and 1. Both variants of C accept 3 wrong ones, D 2. Five are wrong.
        self.assertEqual([False, True, False, False], self.rules(self.data))

    def test_no_verdict_with_four_wrong_changes(self):
        data = report.load(rows(), [("change", "08", "right")])
        self.assertEqual((2, 4, 2, 4, 4), self.errors("D", data))
        # 2 of 4 is not more than half.
        self.assertEqual([False, None, None, True], self.rules(data))

    def test_better_variant_of_c_decides(self):
        changed = rows()
        for row in changed:
            if row["key"] == "02.C-throws":  # now 04 and 08 accepted, nothing right stopped: better than D
                row.update(answer="stop", reasons={"BROKEN": 1})
        self.assertEqual([False, True, True, False], self.rules(report.load(changed)))

    def test_gate_is_dropped_above_half(self):
        changed = rows()
        for row in changed:
            if row["key"] == "05.D":
                row.update(answer="stop", reasons={"BROKEN": 1})
        self.assertTrue(self.rules(report.load(changed))[0])

    def test_answer_has_to_fit_the_reasons(self):
        changed = rows()
        next(r for r in changed if r["key"] == "05.D")["answer"] = "stop"
        with self.assertRaises(ValueError):
            report.load(changed)

    def shown(self, data):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            report.show(data)
        return out.getvalue()

    def test_whole_report(self):
        self.assertIn("**Provisional.**", self.shown(self.data))
        self.assertIn("without them", self.shown(self.data).lower())

    def test_call_text_handles_omitted_arraylist_backing_array(self):
        from call_text import Graph

        snapshot = {
            "nodes": [
                {
                    "tag": "Instance",
                    "type": "java.util.ArrayList",
                    "fields": [
                        {"name": "elementData", "value": {"tag": "Ref", "node": 1}},
                        {"name": "size", "value": {"tag": "Primitive", "type": "INT", "bits": 2}},
                    ],
                },
                {"tag": "Omitted", "type": "[Ljava.lang.Object;", "reason": "depth"},
            ],
            "roots": [{"tag": "Ref", "node": 0}],
            "statics": [],
        }
        rendered = "\n".join(Graph(snapshot).roots())
        self.assertIn("java.util.ArrayList #1", rendered)
        self.assertIn("Omitted", rendered)


if __name__ == "__main__":
    unittest.main()
