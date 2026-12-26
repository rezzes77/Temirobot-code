"""Host-only comparison with FTC SDK 12 idle(). No device connection. In-memory summary."""
import math
import os
import statistics
import subprocess as sp
from collections import defaultdict
from pathlib import Path


def parse(output):
    groups = defaultdict(list)
    for line in output.splitlines():
        if line.startswith("LoopCost ") and "cpu_one_core_pct=" in line:
            _, name, stage, wall, cpu, mem = line.split()
            sample = [float(col.split("=")[1]) for col in (wall, cpu, mem)]
            groups[name + " " + stage].append(sample)
        elif line.startswith("ActivePeriods "):
            _, name, n, p, stop = line.split()
            if n != "n=750":
                raise ValueError("Unexpected requested rate test length")
            times = list(map(float, p.split("=")[1].split("/")))
            if len(times) != 4 or times != sorted(times) or min(times) < 0:
                raise ValueError("Unexpected interval percentiles")
            groups[name + " intervals"].append([*times, float(stop.split("=")[1])])
    expected = {kind + " " + stage for kind in ["PracticeDuo/MISSING_CAMERA", "PracticeDuo/CADENCE",
                                          "DuoCheck/REHEARSAL"] for stage in ("ACTIVE", "INIT")}
    expected |= {"ColorCheck/VIEW ACTIVE", "PracticeDrive/CADENCE ACTIVE",
                 "PracticeDrive intervals", "PracticeDuo intervals"}
    if set(groups) != expected or "LoopCost PASS trials=15" not in output:
        raise ValueError("Missing SDK loop measurement")
    for label, group in groups.items():
        if len(group) != 3 or not all(math.isfinite(x) for row in group for x in row):
            raise ValueError("Incomplete SDK measurement: " + label)
    return groups


def compare(folder, host, actual):
    ref = Path(folder)/"yield"
    ref.mkdir()
    sp.run(["javac", "--release", "8", "-Xlint:all,-options,-classfile", "-Werror",
            "-encoding", "UTF-8", "-cp", actual, "-d", ref,
            "tests/sdk/reference/IdleBudget.java"], check=True)
    groups = {}
    for label, override in [("paced", []), ("yield", [str(ref)])]:
        cp = os.pathsep.join(override + [str(host), actual])
        print("Measuring", label, flush=True)
        result = sp.run(["java", "-ea", "-Xms24m", "-Xmx96m", "-XX:ActiveProcessorCount=2",
                         "-cp", cp, "tests.sdk.LifecycleContract", host/label, "--meter"],
                        stdout=sp.PIPE, encoding="utf-8", timeout=80)
        print(result.stdout, flush=True)
        result.check_returncode()
        groups[label] = parse(result.stdout)
    print("Medians per mode: wall ms, CPU % of one core, allocated KiB/s")
    print("Intervals in us: median p50/p95/p99/max and time to first zero in a simulated write")
    for label in sorted(groups["paced"]):
        for scenario in ("paced", "yield"):
            values = groups[scenario][label]
            metrics = [statistics.median(col) for col in zip(*values)]
            print("Compared", label, scenario, *metrics)
    print("LoopCost comparison PASS SDK lifecycle wall-clock trials=30 simulated devices")
