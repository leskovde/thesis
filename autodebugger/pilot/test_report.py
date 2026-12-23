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

    def test_shared_rules_cost_once(self):
        tokens, seconds, dollars = report.cost(self.data, "D", ["01", "02", "03"])
        self.assertEqual(2 * 1110, sum(tokens.values()))
        self.assertEqual(3 * 30 + 2 * 60, seconds)
        self.assertEqual(1.0, dollars)
        self.assertEqual(8 * 60, sum(report.cost(self.data, "B", self.all)[0].values()))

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

    def test_whole_report(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            report.show(self.data)
        self.assertIn("**Provisional.**", out.getvalue())
        self.assertIn("without them", out.getvalue().lower())


if __name__ == "__main__":
    unittest.main()
