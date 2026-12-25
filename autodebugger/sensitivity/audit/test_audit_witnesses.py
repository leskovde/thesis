import unittest

from audit_witnesses import Gate, returned


class CallComparisonTest(unittest.TestCase):
    def test_numeric_id_collision_does_not_match_another_input(self):
        gate = Gate({"facts": {"rows": [{"id": "7", "key": "7@recorded", "status": "UNCHANGED"}]},
                     "baseline": {"rebased": []}}, [{"call": "7", "reason": "BROKEN"}])

        self.assertEqual(gate.compare("7@generated"), {"status": "NO_MATCHING_INPUT"})
        self.assertEqual(gate.compare("7@recorded"),
                         {"status": "UNCHANGED", "objections": ["BROKEN"], "rebased": False})

    def test_return_projection_uses_values_instead_of_node_numbers(self):
        field = {"tag": "Text", "value": "same quote"}
        first = {"tag": "Returned", "result": {"nodes": [field], "roots": [{"tag": "Ref", "node": 0}]}}
        second = {"tag": "Returned", "result": {"nodes": [None, field], "roots": [{"tag": "Ref", "node": 1}]}}
        self.assertEqual(returned(first), returned(second))


if __name__ == "__main__":
    unittest.main()
