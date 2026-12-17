"""Run AB/BA server pairs or summarize previously saved raw samples. Python 3.10+, stdlib."""
import argparse
import csv
import json
import math
import os
import subprocess
import time
from pathlib import Path
from statistics import mean, median

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build" / "gameplay"
ARMS = ("baseline", "candidate")


def percentile(xs, p):
    return sorted(xs)[math.ceil(p * len(xs)) - 1]


def reload_groups(data):
    # Older captures have only the initial sweep. Never pool the two 100-file samples.
    groups = [(100, False), (1000, False), (5000, False)]
    if any(r.get("afterLarge", False) for r in data["reloads"]):
        groups.append((100, True))
    if [(r["files"], r.get("afterLarge", False), r["iteration"]) for r in data["reloads"]] != [
            (size, late, i) for size, late in groups for i in range(4)]:
        raise ValueError("incomplete reload series")
    return groups


def metrics(data):
    results = {}
    for load in data["ticks"]:
        players, powers = load["players"], load["powers"]
        samples = load["samples"]
        span = load["preToPostNs"]
        label = f"{players}p-{powers}powers"
        if len(span) != len(samples) or not samples:
            raise ValueError(f"incomplete samples for {label}")
        for name, values in (("hook", [s["hookNs"] for s in samples]), ("serverWindow", span)):
            results[label, name + "MeanMs"] = mean(values) / 1e6
            for p in (50, 95, 99):
                results[label, f"{name}P{p}Ms"] = percentile(values, p / 100) / 1e6
        # A single player lands on only one tick in ten. Keep the original mixed
        # percentile and expose how much of its tail comes from each kind of tick.
        if players and any(not s["actions"] for s in samples):
            for name, active in (("landing", True), ("noLanding", False)):
                group = [s for s in samples if bool(s["actions"]) == active]
                if not group:
                    continue
                results[label, name + "Samples"] = len(group)
                results[label, name + "BytesPerTick"] = mean(s["bytes"] for s in group)
                for p in (50, 95):
                    results[label, f"{name}P{p}Ms"] = percentile([s["hookNs"] for s in group], p / 100) / 1e6
        # Subtract matched intervals before taking the percentile.
        outside = [window - s["hookNs"] for window, s in zip(span, samples)]
        if min(outside) < 0:
            raise ValueError(f"hook exceeds server window for {label}")
        results[label, "outsideHookP95Ms"] = percentile(outside, .95) / 1e6
        results[label, "allocatedBytesPerTick"] = mean(s["bytes"] for s in samples)
        results[label, "ticksOver50ms"] = sum(t > 50_000_000 for t in span)
        if players:
            results[label, "wallUsPerPlayerTick"] = mean(s["hookNs"] for s in samples) / players / 1000
            # Windows may quantize hundreds of short CPU samples to zero. Do not report false wins.
            cpu = [s["cpuNs"] for s in samples]
            results[label, "cpuUsPerPlayerTick"] = mean(cpu) / players / 1000 if median(cpu) > 0 else None
            results[label, "modelPayloadBytes"] = load["payloadBytes"]
            results[label, "checksPerTick"] = mean(s["conditions"] for s in samples)
    for size, late in reload_groups(data):
        series = [r for r in data["reloads"] if r["files"] == size
                  and r.get("afterLarge", False) == late and r["iteration"] > 0]
        label = "100-after-5000" if late else str(size)
        # The first load switches packs. Show it separately without changing the
        # historical three-sample metric for subsequent reloads of the same pack.
        first = next(r for r in data["reloads"] if r["files"] == size
                     and r.get("afterLarge", False) == late and r["iteration"] == 0)
        results[label, "reloadFirstMs"] = first["ns"] / 1e6
        results[label, "reloadMedianMs"] = median(r["ns"] for r in series) / 1e6
        for field, name, divisor in (("allocatedBytes", "reloadAllocatedMiB", 2**20),
                                     ("gcMs", "reloadGcMs", 1),
                                     ("processCpuNs", "reloadProcessCpuMs", 1e6),
                                     ("serverCpuNs", "reloadServerCpuMs", 1e6)):
            # Older captures omit these counters. A negative value means unavailable.
            values = [r.get(field, -1) for r in series]
            results[label, name] = median(values) / divisor if min(values) >= 0 else None
        results[label, "heapAfterGcMiB"] = median(r["heapBytes"] for r in series) / 2**20
    for name, times in data["lifecycle"].items():
        results[name, "medianUs"] = median(times) / 1e3
        results[name, "p95Us"] = percentile(times, .95) / 1e3
        values = data.get("lifecycleBytes", {}).get(name)
        if "lifecycleBytes" in data and (not values or len(values) != len(times) or min(values) < 0):
            raise ValueError(f"incomplete {name} allocation samples")
        results[name, "allocatedBytesPerOperation"] = median(values) if values else None
    return results


def lifecycle_schedule(data):
    extended = data.get("longLifecycle", False)
    if not isinstance(extended, bool):
        raise ValueError("invalid lifecycle schedule")
    samples = 1000 if extended else 50
    for operation in ("grant", "revoke", "selectOrigin", "clearOrigin", "respawnHook"):
        if len(data["lifecycle"][operation]) != samples:
            raise ValueError(f"incomplete {operation} samples")
    return samples


def validate(data):
    # Reject truncated outputs and check equivalent work independently of the Java assertions.
    expected = [(0, 0), (1, 8), (10, 8), (25, 8), (50, 8), (50, 1), (50, 32)]
    if [(x["players"], x["powers"]) for x in data["ticks"]] != expected:
        raise ValueError("missing or unexpected load scenarios")
    length = len(data["ticks"][0]["samples"])
    for load in data["ticks"]:
        if length < 20 or len(load["samples"]) != length:
            raise ValueError("incomplete tick series")
        for tick, sample in enumerate(load["samples"]):
            count = ((load["players"] + 9 - tick % 10) // 10) * load["powers"]
            if sample["actions"] != count or sample["conditions"] != 5 * count:
                raise ValueError("unequal work in tick sample")
    reload_groups(data)
    lifecycle_schedule(data)
    return length


def compare(directory):
    pairs = []
    pair_ids = []
    if len(list(directory.glob("candidate-*.json"))) != len(list(directory.glob("baseline-*.json"))):
        raise ValueError("unpaired results")
    for path in sorted(directory.glob("baseline-*.json")):
        candidate = directory / path.name.replace("baseline-", "candidate-")
        a, b = (json.loads(f.read_text(encoding="utf8")) for f in (path, candidate))
        if (a["mode"], b["mode"]) != ARMS:
            raise ValueError("wrong comparison arms")
        for key in ("baseline", "java", "warmup"):
            if a[key] != b[key]:
                raise ValueError(f"mismatched {key}")
        if a.get("ownership", "grant") != b.get("ownership", "grant"):
            raise ValueError("cannot compare different sources of powers")
        length = validate(a)
        if validate(b) != length:
            raise ValueError("sample count changed between arms")
        if a.get("longLifecycle", False) != b.get("longLifecycle", False):
            raise ValueError("mismatched lifecycle schedules")
        if reload_groups(a) != reload_groups(b):
            raise ValueError("mismatched reload schedules")
        current = (a["baseline"], a["java"], a["warmup"], length, a.get("ownership", "grant"),
                   reload_groups(a), a.get("longLifecycle", False))
        if pairs and current != identity:
            raise ValueError("different baseline, JVM, ownership, tick count or measurement schedule between pairs")
        identity = current
        pairs.append((metrics(a), metrics(b)))
        pair_ids.append(path.stem.removeprefix("baseline-"))
    if not pairs:
        raise ValueError("no complete pairs")
    # Keep each pair visible. A large shift in a single server launch can dominate
    # a two-pair comparison even when the other pair goes the opposite way.
    for filename, prefix in (("reload-pairs.csv", "reload"), ("tick-pairs.csv", None)):
        with (directory / filename).open("w", newline="", encoding="utf8") as stream:
            writer = csv.writer(stream)
            writer.writerow(["pair", "scenario", "metric", "baseline", "candidate", "delta_percent"])
            for pair_id, (a, b) in zip(pair_ids, pairs):
                for key, old in a.items():
                    include = key[1].startswith(prefix) if prefix else key[0].endswith("powers")
                    if not include or old is None or b[key] is None:
                        continue
                    delta = round((b[key] / old - 1) * 100, 2) if old else ""
                    writer.writerow([pair_id, *key, round(old, 6), round(b[key], 6), delta])
    with (directory / "comparison.csv").open("w", newline="", encoding="utf8") as stream:
        writer = csv.writer(stream)
        writer.writerow(["scenario", "metric", "baseline", "candidate", "delta_percent",
                         "pairs_candidate_lower", "pairs"])
        for key in pairs[0][0]:
            if any(arm[key] is None for pair in pairs for arm in pair):
                continue
            old, new = (median(pair[i][key] for pair in pairs) for i in (0, 1))
            delta = round((new / old - 1) * 100, 2) if old else ""
            writer.writerow([*key, round(old, 6), round(new, 6), delta,
                             sum(b[key] < a[key] for a, b in pairs), len(pairs)])
            if key[1] == "reloadMedianMs":
                lower = sum(b[key] < a[key] for a, b in pairs)
                higher = sum(b[key] > a[key] for a, b in pairs)
                if lower and higher:
                    print(f"{key[0]:>14} mixed reload results ({lower} faster, {higher} slower), see reload-pairs.csv")
            if key[1] in ("hookP50Ms", "hookP95Ms", "allocatedBytesPerTick", "reloadMedianMs", "reloadFirstMs"):
                print(f"{key[0]:>14} {key[1]:>22} {old:10.4f} -> {new:10.4f}  {delta}")
    print(directory / "comparison.csv")


def run(args):
    output = OUT / time.strftime("%Y%m%d-%H%M%S")
    output.mkdir(parents=True)
    def git(*options):
        return subprocess.check_output(["git", *options], cwd=ROOT, text=True).strip()
    metadata = {"commit": git("rev-parse", "HEAD"), "status": git("status", "--porcelain"),
                "pairs": args.pairs, "ticks": args.ticks, "ownership": args.ownership,
                "repeatSmall": args.repeat_small, "longLifecycle": args.long_lifecycle}
    (output / "checkout.json").write_text(json.dumps(metadata, indent=2), encoding="utf8")
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    for i in range(args.pairs):
        for mode in (ARMS if i % 2 == 0 else reversed(ARMS)):
            raw = OUT / (mode + ".json")
            filename = f"{mode}-{i+1:02}"
            raw.unlink(missing_ok=True)
            print(f"Running {filename} in {output}", flush=True)
            cmd = [str(wrapper), "--console=plain", f"-Pgameplay={mode}", f"-PbenchTicks={args.ticks}",
                   f"-PbenchOwnership={args.ownership}", "runApiSmoke"]
            if args.long_lifecycle:
                cmd.append("-PbenchLongLifecycle=true")
            if args.repeat_small:
                cmd.append("-PbenchRepeatSmall=true")
            if args.offline:
                cmd.append("--offline")
            with (output / (filename + ".log")).open("wb") as log:
                subprocess.run(cmd, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT, check=True)
            raw.replace(output / (filename + ".json"))
    compare(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ownership", choices=("grant", "origin"), default="grant")
    parser.add_argument("--pairs", type=int, default=2)
    parser.add_argument("--ticks", type=int, default=200)
    parser.add_argument("--repeat-small", action="store_true",
                        help="repeat the 100-file pack after 5000 and report it separately")
    parser.add_argument("--long-lifecycle", action="store_true",
                        help="warm up for 2000 iterations per operation and measure 1000")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--summarize", type=Path)
    opts = parser.parse_args()
    if opts.summarize:
        compare(opts.summarize)
    elif opts.pairs < 1 or not 20 <= opts.ticks <= 10000:
        parser.error("use at least one pair and 20..10000 ticks")
    else:
        run(opts)
