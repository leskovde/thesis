import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

import runner


class ComparisonTest(unittest.TestCase):
    def test_pairs_and_weighted_missing_bounds(self):
        rows = {"a": {"answer": "stop"}, "b": {"answer": "accept"}, "d": {"answer": None}}
        result = runner.comparison(["a", "b", "c"], {"b", "d"}, {"d"}, {"a": 4, "b": 3, "c": 2}, rows)
        self.assertEqual(result["core"], {"stop": 1, "accept": 1, "missing": 1})
        self.assertEqual(result["pairs"], {(False, "stop"): 1, (True, "accept"): 1, (False, "missing"): 1})
        self.assertEqual(result["weighted"], {"stop": 4, "accept": 3, "missing": 2})
        self.assertEqual(result["flags"], {"accept": 1, "missing": 1})
        self.assertEqual(result["supported"], {"missing": 1})

    def test_resume_uses_only_terminal_attempts(self):
        with tempfile.TemporaryDirectory() as temp:
            out = Path(temp)
            failure = {"state": "interrupted"}
            valid = {"state": "answered", "answer": "stop"}
            no_answer = {"state": "no_answer", "answer": None}
            for key, attempt, row in (("a", "1", failure), ("a", "2", valid), ("b", "1", no_answer),
                                       ("c", "1", failure)):
                path = out / "attempts" / key / attempt / "result.json"
                path.parent.mkdir(parents=True)
                path.write_text(json.dumps(row))
            self.assertEqual(runner.read_answers(out, ["a", "b", "c"]), {"a": valid, "b": no_answer})
            duplicate = out / "attempts/a/3/result.json"
            duplicate.parent.mkdir()
            duplicate.write_text(json.dumps(valid))
            with self.assertRaisesRegex(runner.inputs.StudyError, "Multiple terminal"):
                runner.read_answers(out, ["a"])

    def test_cost_counts_retry_turn_and_ignores_truncated_event(self):
        with tempfile.TemporaryDirectory() as temp:
            log = Path(temp)
            turn = {"type": "turn.completed", "usage": {"input_tokens": 30, "cached_input_tokens": 20,
                                                         "output_tokens": 5}}
            (log / "try1.json").write_text(json.dumps(turn) + "\n")
            (log / "try2.json").write_text(json.dumps(turn) + '\n{"partial":')
            (log / "try3.json").write_text('{"type":"turn.failed"}\n')
            self.assertEqual(runner.cost_of(log), {"tokens": {"input": 20, "cached": 40, "output": 10},
                                                   "completed_turns": 2, "launched_prompts": 3})


@unittest.skipUnless(sys.platform == "darwin", "Arm B uses macOS Seatbelt")
class IsolationTest(unittest.TestCase):
    def test_isolation_probe_rejects_allowing_a_prior_artifact(self):
        with tempfile.TemporaryDirectory(dir="/private/tmp") as temp, runner.temporary_work() as work:
            outside = Path(temp)
            archive = outside / "attempts/current"
            archive.mkdir(parents=True)
            prior = outside / "attempts/prior/1/try1.json"
            prior.parent.mkdir(parents=True)
            prior.write_text("other review")
            (work / "log").mkdir()
            sandbox = work / "log/sandbox.sb"
            original = runner.profile(work, runner.inputs.JAVA_HOME.resolve())
            sandbox.write_text(original)
            study = SimpleNamespace(root=outside, sources={name: str(outside) for name in
                                                           ("material", "pilot", "natural_submissions")})

            def box(action, *args):
                self.assertEqual(action, "run")
                return subprocess.run(["/usr/bin/sandbox-exec", "-f", sandbox, *args], cwd=work,
                                      capture_output=True, text=True, timeout=10)

            runner.verify_isolation(box, study, outside, work, archive)
            self.assertTrue(json.loads((archive / "isolation.json").read_text())["passed"])
            sandbox.write_text(original + f'(allow file-read* (literal {json.dumps(str(prior))}))\n')
            with self.assertRaisesRegex(runner.inputs.StudyError, "accessible path"):
                runner.verify_isolation(box, study, outside, work, archive)


if __name__ == "__main__":
    unittest.main()
