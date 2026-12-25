import string
import tempfile
import unittest
from pathlib import Path

import inputs
import reporting
from sensitivity import (
    INSUFFICIENT, NO_VIOLATION, VIOLATION, Study, classify, gate_decisions, select_extra, truth_row,
)


class GateTest(unittest.TestCase):
    def test_verdicts(self):
        cases = [
            ("accept", {}, NO_VIOLATION, "none"),
            ("stop", {"NO_CALLS": 1, "UNEXERCISED": 4}, INSUFFICIENT, "technical_only"),
            ("stop", {"BROKEN": 4}, VIOLATION, "behavior_only"),
            ("stop", {"INCOMPARABLE": 12, "UNEXPLAINED": 1}, VIOLATION, "mixed"),
            ("stop", {"tool_failure": 1}, INSUFFICIENT, "technical_only"),
        ]
        for answer, reasons, behavior, composition in cases:
            with self.subTest(reasons=reasons):
                self.assertEqual((behavior, composition), classify(answer, reasons))

    def test_unknown_and_malformed_verdicts_raise(self):
        for answer, reasons in (("accept", {"BROKEN": 1}), ("stop", {}), ("stop", {"UNKNOWN": 1}),
                                ("stop", {"UNEXPLAINED": 0})):
            with self.subTest(answer=answer, reasons=reasons), self.assertRaises(inputs.StudyError):
                classify(answer, reasons)

    def test_strict_verdict_replaces_normal_objections(self):
        shown = {"call": "1", "reason": "INCOMPARABLE", "detail": "orthogonal"}
        behavioral = {"call": "2", "reason": "BROKEN", "detail": "predicate rejected"}
        result = {"answer": "stop", "reasons": {"INCOMPARABLE": 1, "BROKEN": 1},
                  "strict": {"answer": "stop", "reasons": {"INCOMPARABLE": 2}}}
        response = {"report": {"verdict": {"objections": [shown, behavioral]},
                               "baseline": {"underStrictRule": {"objections": [
                                   shown, dict(shown, call="2")]}}}}
        actual = gate_decisions(result, response, "D")
        self.assertEqual([behavioral], actual["behavioral_calls"])
        self.assertEqual(VIOLATION, actual["behavior"])
        self.assertEqual(INSUFFICIENT, actual["strict"]["behavior"])
        self.assertEqual([], actual["strict"]["behavioral_calls"])
        self.assertIsNone(gate_decisions(result, response, "C")["strict"])

    def test_truth_keeps_failure_and_unresolved_distinct(self):
        wrong = {"id": "S001", "expected_truth": "wrong"}
        right = dict(wrong, expected_truth="right")
        self.assertIs(truth_row(wrong, 1, 1)["consistent"], True)
        self.assertIs(truth_row(right, 0, 0)["consistent"], True)
        self.assertIs(truth_row(right, 0, 1)["consistent"], False)
        self.assertIs(truth_row(right, 1, 0)["consistent"], False)
        self.assertIsNone(truth_row(right, 2, 0)["consistent"])
        self.assertIsNone(truth_row(right, 0, 2)["consistent"])


class WorkspaceTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()

    def test_overlapping_sources_are_rejected_after_resolving_links(self):
        pilot = self.root / "pilot"
        pilot.mkdir()
        alias = self.root / "alias"
        alias.symlink_to(pilot)
        for bad in (pilot, alias / "new", self.root):
            with self.subTest(root=bad), self.assertRaises(inputs.StudyError):
                inputs.ensure_disjoint(bad, pilot)
        inputs.ensure_disjoint(self.root / "separate", pilot)

    def test_reject_indirect_import_and_changed_copy(self):
        (self.root / "input").write_text("frozen")
        alias = self.root / "alias"
        alias.symlink_to(self.root / "input")
        with self.assertRaises(inputs.StudyError):
            inputs.below(self.root, alias)
        with self.assertRaises(inputs.StudyError):
            inputs.file_hashes(self.root)
        alias.unlink()
        stage = self.root / "stage"
        stage.mkdir()
        inputs.copy_file(self.root / "input", stage / "data")
        study = object.__new__(Study)
        study.root = stage
        study.manifest = {"runner": inputs.runner_hashes(), "java_version": inputs.jdk_version(),
                          "files": {"data": inputs.checksum(stage / "data")}}
        study.check_frozen()
        (stage / "data").write_text("changed")
        with self.assertRaisesRegex(inputs.StudyError, "Prepared input changed"):
            study.check_frozen()

    def test_wrong_only_core_and_extra_selection(self):
        sizes = (4, 2, 2, 4, 3, 3, 4, 5, 2, 4, 4, 3, 3, 3, 3, 4, 2, 3, 3, 3, 4, 4, 3, 2, 4, 2)
        candidates = [
            {"task": task, "id": f"{task}-{letter}", "variant": "wrong-" + letter, "expected_truth": "wrong"}
            for task, size in zip(inputs.TASKS, sizes, strict=True) for letter in string.ascii_lowercase[:size]
        ]
        selected = inputs.core_sample(candidates)
        self.assertEqual([f"{task}-{letter}" for task, letter in zip(inputs.TASKS, inputs.CORE)], selected)
        study = object.__new__(Study)
        study.root = self.root
        study.digest = "test-digest"
        study.inventory = {"S001": {}, "S002": {}, "S003": {}}
        study.core = ["S001"]
        for directory in ("rows", "selection", "locks"):
            (self.root / directory).mkdir()
        for ident, expected in (("S001", "wrong"), ("S002", "wrong"), ("S003", "right")):
            key = f"{ident}.D"
            inputs.put(self.root / f"rows/{key}.json",
                       {"key": key, "manifest_sha256": study.digest,
                        "expected_truth": expected, "behavior": VIOLATION})
        self.assertEqual(["S002"], select_extra(study))
        self.assertEqual(["S002"], reporting.extra_selection(study))
        self.assertEqual("test-digest", study.row("S002.D")["manifest_sha256"])
        study.digest = "digest-changed"
        with self.assertRaises(inputs.StudyError):
            study.row("S002.D")

    def test_apply_cleanly_and_preserve_failed_patch(self):
        given = self.root / "given/T01/app"
        given.mkdir(parents=True)
        inputs.git(given, "init", "-q")
        (given / "main.txt").write_text("base\n")
        inputs.git(given, "add", "main.txt")
        inputs.commit(given, "Baseline")
        patches = self.root / "benchmark"
        patches.mkdir()
        patch = patches / "change.patch"
        patch.write_text("diff --git a/main.txt b/main.txt\n--- a/main.txt\n+++ b/main.txt\n"
                         "@@ -1 +1 @@\n-base\n+changed\n")
        row = {"id": "S001", "task": "T01", "app": "app",
               "base_tree": inputs.tree(given), "patch": "change.patch"}
        result = inputs.make_submission(self.root, row)
        self.assertIsNone(result["apply_error"])
        self.assertEqual("changed\n", (self.root / "submissions/S001/app/main.txt").read_text())
        self.assertEqual("base\n", (given / "main.txt").read_text())
        patch.write_text(patch.read_text().replace("-base", "-unknown"))
        failed = inputs.make_submission(self.root, dict(row, id="S002"))
        self.assertIsNone(failed["patched_tree"])
        self.assertIn("--check", failed["apply_error"])


class ReportingTest(unittest.TestCase):
    def test_gate_error_and_missing_are_distinct(self):
        cohorts = {"wrong": ["S001", "S002", "S003"], "right": []}
        arms = {arm: {} for arm in reporting.REPORT_ARMS}
        arms["D"] = {
            "S001": {"answer": "stop", "status": "tool_failure"},
            "S002": {"answer": "accept", "status": "ok"},
        }
        self.assertIn("| D | wrong | 1/3 | 1/3 | 1 | 1 |", reporting.binary(arms, cohorts))

    def test_paired_results_use_common_coverage(self):
        cohorts = {"wrong": ["S001", "S002", "S003"]}
        arms = {"C": {"S001": {"behavior": VIOLATION}, "S002": {"behavior": NO_VIOLATION}},
                "D": {"S001": {"behavior": INSUFFICIENT}, "S003": {"behavior": VIOLATION}}}
        self.assertIn("| wrong | 1/3 | 0 | 1 | 0 | 0 | 2 |", reporting.pairs(arms, cohorts))


if __name__ == "__main__":
    unittest.main()
