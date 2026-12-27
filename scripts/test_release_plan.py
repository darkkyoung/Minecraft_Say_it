import unittest
from release_plan import choose_targets

class ReleasePlanTests(unittest.TestCase):
    def test_main_and_candidate(self):
        self.assertEqual(["26.4", "26.4.1"], choose_targets("push", ""))
        self.assertEqual(["26.4", "26.4.1"], choose_targets("workflow_dispatch", ""))
    def test_exact_manual_and_schedule(self):
        self.assertEqual(["26.4.1"], choose_targets("workflow_dispatch", "26.4.1"))
        self.assertEqual(["27.1"], choose_targets("schedule", "", "27.1"))
        with self.assertRaises(ValueError):
            choose_targets("workflow_dispatch", "26.4.1-rc-1")
