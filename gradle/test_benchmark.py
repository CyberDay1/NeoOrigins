"""Exercise legacy and repeated pack schedules without launching a game server."""
import unittest

from benchmark import metrics, reload_groups


def capture(repeat):
    groups = [(100, False), (1000, False), (5000, False)]
    if repeat:
        groups.append((100, True))
    rows = []
    for size, late in groups:
        for i in range(4):
            row = {"files": size, "iteration": i, "heapBytes": 0,
                   "ns": (1000 if i == 0 else i + 10 * late) * 1_000_000}
            if repeat:
                row["afterLarge"] = late
            rows.append(row)
    return {"reloads": rows, "ticks": [], "lifecycle": {}}


class ReloadScheduleTest(unittest.TestCase):
    def test_original_results_remain_readable(self):
        results = metrics(capture(False))
        self.assertEqual(results["100", "reloadMedianMs"], 2)
        self.assertNotIn(("100-after-5000", "reloadMedianMs"), results)

    def test_each_visit_discards_its_own_warmup(self):
        results = metrics(capture(True))
        self.assertEqual(results["100", "reloadMedianMs"], 2)
        self.assertEqual(results["100-after-5000", "reloadMedianMs"], 12)

    def test_incomplete_or_unlabelled_repeats_are_rejected(self):
        for change in ("truncated", "unlabelled", "duplicate"):
            data = capture(True)
            rows = data["reloads"]
            if change == "truncated":
                rows.pop()
            elif change == "unlabelled":
                rows[-1].pop("afterLarge")
            else:
                rows[-1] = rows[-2]
            with self.subTest(change=change), self.assertRaises(ValueError):
                reload_groups(data)


if __name__ == "__main__":
    unittest.main()
