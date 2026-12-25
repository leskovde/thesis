import itertools
from fractions import Fraction
import unittest

from ablations import ARMS, FILE_EXISTS, availability, evidence_volume, policy_decisions, verify_classifier


def objection(reason, detail=""):
    return {"reason": reason, "detail": detail}


class AvailabilityTests(unittest.TestCase):
    def test_exact_probability_matches_exhaustive_subsets(self):
        for total in range(7):
            for vetoes in range(total + 1):
                for size in (0, 1, 2, 4, 9, None):
                    with self.subTest(total=total, vetoes=vetoes, size=size):
                        drawn = total if size is None else min(size, total)
                        subsets = list(itertools.combinations(range(total), drawn))
                        accepted = sum(all(call >= vetoes for call in subset) for subset in subsets)
                        self.assertEqual(availability(total, vetoes, size), Fraction(accepted, len(subsets)))

    def test_invalid_population(self):
        for arguments in ((-1, 0, 1), (10, -1, 1), (10, 11, None), (10, 1, -1)):
            with self.subTest(arguments=arguments), self.assertRaises(ValueError):
                availability(*arguments)

    def test_curves_average_right_changes_and_keep_other_d_vetoes_fixed(self):
        changes = [
            {"truth": "right", "calls": 2, "same_version_vetoes": 1, "cross_version_vetoes": 1,
             "arms": {"D": {"reasons": {"INCOMPARABLE": 1}}}},
            {"truth": "right", "calls": 4, "same_version_vetoes": 0, "cross_version_vetoes": 2,
             "arms": {"D": {"reasons": {"INCOMPARABLE": 2, "UNEXERCISED": 1}}}},
            {"truth": "wrong", "calls": 4, "same_version_vetoes": 4, "cross_version_vetoes": 4,
             "arms": {"D": {"reasons": {"INCOMPARABLE": 4}}}},
        ]
        curves = evidence_volume(changes)
        self.assertEqual(curves[0], {
            "sample": 1,
            "same_version_veto_only": 0.75,
            "d_incomparable_veto_only": 0.5,
            "d_other_vetoes_fixed": 0.25,
        })
        self.assertEqual(curves[-1], {
            "sample": "full",
            "same_version_veto_only": 0.5,
            "d_incomparable_veto_only": 0.0,
            "d_other_vetoes_fixed": 0.0,
        })


class PolicyTests(unittest.TestCase):
    def test_ignoring_the_crossing_only_removes_that_objection(self):
        file_exists = objection(
            "INCOMPARABLE", f"UNKNOWN Old version: replay failed: {FILE_EXISTS} / New version: {FILE_EXISTS}"
        )
        self.assertEqual(policy_decisions([file_exists]), {
            "Frozen D": "STOP",
            "Ignore File#exists()": "ACCEPT",
            "Drop UNEXERCISED": "STOP",
            "Drop INCOMPARABLE": "ACCEPT",
            "Three-valued": "INSUFFICIENT EVIDENCE",
        })
        field = "New version: Read the new field example.PriceKey.tier"
        mixed = objection("INCOMPARABLE", f"UNKNOWN Old version: {FILE_EXISTS} / {field}")
        for objections in ([file_exists, objection("INCOMPARABLE", field)], [mixed]):
            self.assertEqual(policy_decisions(objections)["Ignore File#exists()"], "STOP")

    def test_unexercised_ablation_keeps_other_checks(self):
        uncovered = objection("UNEXERCISED")
        self.assertEqual(policy_decisions([uncovered])["Drop UNEXERCISED"], "ACCEPT")
        self.assertEqual(
            policy_decisions([uncovered, objection("NO_CALLS")])["Drop UNEXERCISED"], "STOP"
        )

    def test_a_policy_violation_takes_precedence_over_missing_evidence(self):
        for reason in ("BROKEN", "UNEXPLAINED", "WEAKER"):
            with self.subTest(reason=reason):
                decisions = policy_decisions([objection("INCOMPARABLE"), objection(reason)])
                self.assertEqual(decisions["Drop INCOMPARABLE"], "STOP")
                self.assertEqual(decisions["Three-valued"], "VIOLATION")
        self.assertEqual(policy_decisions([objection("UNJUDGED")])["Three-valued"], "INSUFFICIENT EVIDENCE")
        self.assertEqual(set(policy_decisions([]).values()), {"ACCEPT"})


class ClassifierTests(unittest.TestCase):
    def test_compares_predictions_against_each_saved_arm_answer(self):
        changes = [
            {"change": "01", "arms": {arm: {"reasons": {}, "answer": "accept"} for arm in ARMS}},
            {"change": "02", "arms": {
                arm: {"reasons": {"UNEXERCISED": 1}, "answer": "stop"} for arm in ARMS
            }},
            {"change": "03", "arms": {
                arm: {"reasons": {"INCOMPARABLE": 1, "UNEXPLAINED": 3}, "answer": "stop"} for arm in ARMS
            }},
        ]
        changes[0]["arms"]["D-strict"] = {"reasons": {"UNEXPLAINED": 1}, "answer": "stop"}
        results = verify_classifier(changes)
        for arm in ("C", "C-throws", "D"):
            self.assertEqual(results[arm], {"matches": 3, "total": 3, "mismatches": []})
        self.assertEqual(results["D-strict"], {"matches": 2, "total": 3, "mismatches": ["01"]})


if __name__ == "__main__":
    unittest.main()
