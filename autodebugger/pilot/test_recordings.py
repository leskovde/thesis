"""python3 -m unittest test_recordings     when a task is recorded again; without programs and without the gate"""
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import contract
import record


class RecordingsTest(unittest.TestCase):
    def record(self, *recordings):
        """Each recording is the list of what the gate says about its calls."""
        made, attempts = iter(recordings), []

        def answer(_):
            rows = [{"status": s, "reason": "" if s in record.COMPARED else "order"} for s in next(made)]
            return {"report": {"facts": {"rows": rows}}}
        with tempfile.TemporaryDirectory() as out, mock.patch.multiple(
                record, record=mock.Mock(side_effect=[{"sha256": "x", "calls": len(r)} for r in recordings]), classes=mock.Mock(), gate=mock.Mock(),
                full_answer=answer):
            record.comparable_recording(None, "T01", ["a.A#m"], Path(out) / "r", attempts)
        return [(a["calls"], a["comparable"], a["reason"]) for a in attempts]

    def test_one_comparable_call_is_enough(self):
        self.assertEqual([(3, 1, "order")], self.record(["UNKNOWN", "UNCHANGED", "UNFAITHFUL"]))

    def test_again_until_one_is_comparable(self):
        self.assertEqual([(2, 0, "order"), (1, 1, None)], self.record(["UNKNOWN"] * 2, ["UNCHANGED"], ["UNCHANGED"]))

    def test_three_at_most(self):
        self.assertEqual([(1, 0, "order")] * 3, self.record(*[["UNKNOWN"]] * 5))

    def test_no_calls_also_trigger_a_retry(self):
        self.assertEqual([(0, 0, None), (1, 1, None)], self.record([], ["UNCHANGED"]))


    def test_writer_hears_about_its_added_method_when_gate_refuses(self):
        method = "app.Shop#neverCalled"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            work = root / "writer"
            work.mkdir()
            (work / "TASK.md").touch()
            study = mock.Mock(root=root)
            study.methods.return_value = []
            recording = contract.Recording({"extra": [method], "trace": str(root / "trace.adbg")}, {})
            def compare(*args):
                if not args[3]["methods"]:
                    return {}
                raise contract.Refused("Give an explicit method descriptor")

            with mock.patch.multiple(
                    contract, copy_program=mock.Mock(), instructions=mock.Mock(return_value="Write rules"),
                    ask=mock.Mock(return_value={"seconds": 0}), box=mock.Mock(), total=mock.Mock(return_value={}),
                    compiled=mock.Mock(side_effect=[{"methods": [method]}, {"methods": []}]),
                    recorded=mock.Mock(return_value=recording), compare_with_itself=compare,
                    full_answer=mock.Mock(return_value={"report": {"facts": {"rows": [], "tests": []}}})):
                row = contract.write_rules(study, work, "T01", "model")
                prompt = contract.ask.call_args.args[-1]
            self.assertTrue(row["ok"])
            self.assertEqual([method], row["told"])
            self.assertIn("Give an explicit method descriptor", prompt)
            self.assertIn(f"You added {method}. No call of it was recorded that can be compared", prompt)


if __name__ == "__main__":
    unittest.main()
