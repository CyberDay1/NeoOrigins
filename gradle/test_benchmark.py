"""Exercise legacy and repeated pack schedules without launching a game server."""
import contextlib
import csv
import io
import json
import tempfile
import unittest
from pathlib import Path

from benchmark import compare, lifecycle_schedule, metrics, reload_groups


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

    def test_tick_tail_splits_landings_and_subtracts_the_matching_window(self):
        data = capture(False)
        samples = [dict(hookNs=10_000_000 if i % 10 == 0 else 1_000_000, cpuNs=0,
                        bytes=80 if i % 10 == 0 else 10, actions=8 if i % 10 == 0 else 0,
                        conditions=40 if i % 10 == 0 else 0) for i in range(20)]
        windows = [s["hookNs"] + (1 if s["actions"] else 4) * 1_000_000 for s in samples]
        data["ticks"].append(dict(players=1, powers=8, samples=samples, preToPostNs=windows, payloadBytes=1))
        values = metrics(data)
        for key, expected in (("hookP95Ms", 10), ("landingSamples", 2), ("noLandingSamples", 18),
                              ("landingP50Ms", 10), ("noLandingP95Ms", 1), ("landingBytesPerTick", 80),
                              ("noLandingBytesPerTick", 10), ("outsideHookP95Ms", 4)):
            self.assertEqual(values["1p-8powers", key], expected)
        windows[0] = 1
        with self.assertRaisesRegex(ValueError, "hook exceeds server window"):
            metrics(data)

    def test_each_visit_discards_its_own_warmup(self):
        results = metrics(capture(True))
        self.assertEqual(results["100", "reloadMedianMs"], 2)
        self.assertEqual(results["100-after-5000", "reloadMedianMs"], 12)

    def test_switching_pack_and_optional_jvm_counters_are_separate(self):
        data = capture(True)
        for row in data["reloads"]:
            n = row["iteration"] or 1000
            row.update(allocatedBytes=n * 2**20, processCpuNs=n * 2_000_000,
                       serverCpuNs=n * 1_000_000, gcMs=0)
        data["reloads"][1]["serverCpuNs"] = -1
        results = metrics(data)
        self.assertEqual(results["100", "reloadFirstMs"], 1000)
        self.assertEqual(results["100", "reloadMedianMs"], 2)
        self.assertEqual(results["100", "reloadAllocatedMiB"], 2)
        self.assertEqual(results["100", "reloadProcessCpuMs"], 4)
        self.assertEqual(results["100", "reloadGcMs"], 0)
        self.assertIsNone(results["100", "reloadServerCpuMs"])
        self.assertEqual(results["100-after-5000", "reloadServerCpuMs"], 2)
        self.assertIsNone(metrics(capture(False))["100", "reloadAllocatedMiB"])

    def test_mixed_pairs_are_visible_even_when_the_aggregate_is_slower(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder)
            for pair, factor in (("01", 2), ("02", .9)):
                for mode in ("baseline", "candidate"):
                    data = capture(False)
                    data.update(mode=mode, baseline="fixed", java="25", warmup=40)
                    data["lifecycle"] = {k: [1] * 50 for k in
                                         ("grant", "revoke", "selectOrigin", "clearOrigin", "respawnHook")}
                    for players, powers in ((0, 0), (1, 8), (10, 8), (25, 8), (50, 8), (50, 1), (50, 32)):
                        samples = []
                        for i in range(20):
                            n = (players + 9 - i % 10) // 10 * powers
                            samples.append(dict(hookNs=1, cpuNs=0, bytes=1, conditions=n * 5, actions=n))
                        data["ticks"].append(dict(players=players, powers=powers, samples=samples,
                                                  preToPostNs=[1] * 20, payloadBytes=1))
                    if mode == "candidate":
                        for row in data["reloads"]:
                            row["ns"] *= factor
                            row["allocatedBytes"] = 1024
                    (path / f"{mode}-{pair}.json").write_text(json.dumps(data), encoding="utf8")
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                compare(path)
            self.assertIn("mixed reload results (1 faster, 1 slower)", output.getvalue())
            with (path / "reload-pairs.csv").open(encoding="utf8") as stream:
                rows = list(csv.DictReader(stream))
            self.assertEqual([(r["pair"], float(r["delta_percent"])) for r in rows
                              if r["scenario"] == "100" and r["metric"] == "reloadMedianMs"],
                             [("01", 100), ("02", -10)])
            self.assertNotIn("reloadAllocatedMiB", {r["metric"] for r in rows})
            with (path / "tick-pairs.csv").open(encoding="utf8") as stream:
                ticks = list(csv.DictReader(stream))
            self.assertEqual([r["pair"] for r in ticks if r["metric"] == "landingP95Ms"], ["01", "02"])
            self.assertTrue(all(r["scenario"].endswith("powers") for r in ticks))

            for mode in ("candidate", "baseline"):
                f = path / f"{mode}-02.json"
                data = json.loads(f.read_text(encoding="utf8"))
                data["longLifecycle"] = True
                data["lifecycle"] = {k: [1] * 1000 for k in data["lifecycle"]}
                f.write_text(json.dumps(data), encoding="utf8")
                error = "mismatched lifecycle" if mode == "candidate" else "schedule between pairs"
                with self.assertRaisesRegex(ValueError, error):
                    compare(path)

    def test_lifecycle_schedule_defaults_to_the_original_capture_length(self):
        data = capture(False)
        names = ("grant", "revoke", "selectOrigin", "clearOrigin", "respawnHook")
        data["lifecycle"] = {k: [1] * 50 for k in names}
        self.assertEqual(lifecycle_schedule(data), 50)
        data["longLifecycle"] = True
        with self.assertRaisesRegex(ValueError, "incomplete grant"):
            lifecycle_schedule(data)
        data["lifecycle"] = {k: [1] * 1000 for k in names}
        self.assertEqual(lifecycle_schedule(data), 1000)
        data["longLifecycle"] = "false"
        with self.assertRaisesRegex(ValueError, "invalid lifecycle"):
            lifecycle_schedule(data)

    def test_optional_lifecycle_allocations_track_the_same_operations(self):
        data = capture(False)
        data["lifecycle"] = {"grant": [1500, 2700, 6000]}
        key = ("grant", "allocatedBytesPerOperation")
        self.assertIsNone(metrics(data)[key])
        data["lifecycleBytes"] = {"grant": [1800, 1600, 3000]}
        self.assertEqual(metrics(data)[key], 1800)
        for invalid in ({}, {"grant": [100]}, {"grant": [100, -1, 300]}):
            data["lifecycleBytes"] = invalid
            with self.assertRaises(ValueError):
                metrics(data)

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
