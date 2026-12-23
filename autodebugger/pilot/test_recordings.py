"""python3 -m unittest test_recordings     when a task is recorded again; without programs and without the gate"""
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import record


class RecordingsTest(unittest.TestCase):
    def record(self, *recordings):
        """Each recording is the list of what the gate says about its calls."""
        made, attempts = iter(recordings), []

        def answer(_):
            rows = [{"status": s, "reason": "" if s in record.COMPARED else "order"} for s in next(made)]
            return {"report": {"facts": {"rows": rows}}}
        with tempfile.TemporaryDirectory() as out, mock.patch.multiple(
                record, record=mock.Mock(return_value={"sha256": "x"}), classes=mock.Mock(), gate=mock.Mock(),
                full_answer=answer):
            record.comparable_recording(None, "T01", ["a.A#m"], Path(out) / "r", attempts)
        return [(a["calls"], a["comparable"], a["reason"]) for a in attempts]

    def test_one_comparable_call_is_enough(self):
        self.assertEqual([(3, 1, "order")], self.record(["UNKNOWN", "UNCHANGED", "UNFAITHFUL"]))

    def test_again_until_one_is_comparable(self):
        self.assertEqual([(2, 0, "order"), (1, 1, None)], self.record(["UNKNOWN"] * 2, ["UNCHANGED"], ["UNCHANGED"]))

    def test_three_at_most(self):
        self.assertEqual([(1, 0, "order")] * 3, self.record(*[["UNKNOWN"]] * 5))

    def test_no_calls_are_no_reason(self):
        self.assertEqual([(0, 0, None)], self.record([], ["UNCHANGED"]))


if __name__ == "__main__":
    unittest.main()
