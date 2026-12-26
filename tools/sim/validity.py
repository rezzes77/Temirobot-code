"""Matched simulation assumptions vs the archived season. No fitting, predictions or hardware I/O."""
from argparse import ArgumentParser
from collections import Counter, defaultdict
from hashlib import sha256
from itertools import chain
import json
import sys

from report import ROOT, RAW, FIRST_SEED, KINDS, PROFILES, require, rows

# Use the same checked protocol reader as the season dashboard.
sys.path.insert(0, str(ROOT / "tools/season"))
from analyze import load

OUTPUT = ROOT / "sim/validity.js"
MODES = ("BASE", "HIVE_ONLY", "DRIVE_ONLY")
LIMIT = 1200
AUTO = {3*leave+5*park: (leave, park) for leave in range(3) for park in range(3)}
FIELDS = ("net", "auto", "tele", "walk", "autoPark", "telePark", "tip", "cell", "garden", "flower")
FLAGS = ("bothAuto", "bothTele", "anyFlower", "swarm", "four", "seven")


class Results:
    def __init__(self):
        self.sum = Counter()
        self.hist = Counter()
        self.n = 0

    def add(self, auto, tele, leaves, parked, end, tips, cell, garden, flower):
        net = auto+tele
        walk, early, late, tip = leaves*3, parked*5, end*5, tips*20
        movement = walk+early+late
        require(all(0 <= x <= 2 for x in (leaves, parked, end)), "invalid mobility")
        require(net == movement+tip+cell+garden+flower and 0 <= auto <= net, "comparison points")
        require(0 <= auto-walk-early <= tip and (auto-walk-early) % 20 == 0, "comparison auto")
        self.n += 1
        self.hist[net] += 1
        self.sum.update(dict(zip(FIELDS, (net, auto, tele, walk, early, late, tip, cell, garden, flower), strict=True)))
        self.sum.update(dict(zip(FLAGS, (parked == 2, end == 2, flower > 0,
                                        movement >= 16, tips >= 4, tips >= 7), strict=True)))

    def archived(self, side):
        self.add(side.auto, side.tele, side.leave.bit_count(), side.auto_park.bit_count(),
                 side.park.bit_count(), side.tips, side.cell*2, side.garden, side.flower)

    def simulated(self, row):
        # Batch flags describe one robot. Reconstruct alliance movement using alliance scores.
        mobility_auto = row["auto"] - 20*row["autoTips"]
        require(mobility_auto in AUTO, "unexplained AUTO points")
        leaves, parked = AUTO[mobility_auto]
        park_points = row["mobility"] - mobility_auto
        require(park_points in (0, 5, 10), "unexplained TeleOp motion")
        end = park_points//5
        for individual, team in (("leave", leaves), ("autoPark", parked), ("telePark", end)):
            require(team-row[individual] in (0, 1), "inconsistent partner")
        self.add(row["auto"], row["tele"], leaves, parked, end, row["tips"], row["cell"],
                 row["garden"], row["bottom"]+row["owned"])

    def result(self):
        require(self.n == sum(self.hist.values()) and self.n > 0, "empty comparison")
        return {"n": self.n, "mean": {k: round(self.sum[k]/self.n, 5) for k in FIELDS},
                "count": {k: self.sum[k] for k in FLAGS}}


def distance(a, b):
    """Area between CDFs on integer scores. Sum integer differences before dividing by n*m."""
    gap = area = 0
    for points in range(max(max(a.hist), max(b.hist))+1):
        gap += a.hist[points]*b.n - b.hist[points]*a.n
        area += abs(gap)
    require(gap == 0, "CDF normalization")
    return round(area/(a.n*b.n), 5)


def validate_method():
    require(len(AUTO) == 9, "AUTO needs two unique counts")
    a, b, c = Results(), Results(), Results()
    for v in [0, 10]:
        a.add(0, v, 0, 0, 0, 0, 0, 0, v)
    for v in [5, 5, 5]:
        b.add(0, v, 0, 0, 0, 0, 0, 0, v)
    c.add(16, 0, 2, 2, 0, 0, 0, 0, 0)
    require(a.result()["mean"]["net"] == b.result()["mean"]["net"] and distance(a, b) == 5, "spread")
    require(distance(a, b) == distance(b, a) and distance(a, a) == 0, "symmetry")
    require(distance(c, a) == 11 and c.result()["count"]["bothAuto"] == 1, "shift")
    bad = dict(auto=5, tele=10, mobility=15, autoTips=0, tips=0, cell=0, bottom=0, owned=0, garden=0,
               leave=0, autoPark=1, telePark=0)
    try:
        c.simulated(bad)
    except ValueError:
        pass
    else:
        raise AssertionError("accepted two partner parks")


def observations():
    groups = defaultdict(Results)
    matches, events, _ = load()
    for side in chain.from_iterable(matches):
        kind = KINDS[int(side.level != "Quals")]
        groups[kind, "all"].archived(side)
        if events[side.event]["region"] == "KZ":
            groups[kind, "KZ"].archived(side)
    require([groups[k, "all"].n for k in KINDS] == [29618, 3212], "season changed")
    require([groups[k, "KZ"].n for k in KINDS] == [482, 124], "region changed")
    return groups


def run():
    validate_method()
    archive, samples = observations(), defaultdict(Results)
    digest = sha256()
    for block in rows(RAW, digest):
        first = block[0]
        if first["seed"]-FIRST_SEED >= LIMIT or first["variant"] not in MODES or first["fault"] != "NONE":
            continue
        for r in block:
            samples[r["kind"], r["variant"], r["profile"]].simulated(r)
    groups = {}
    for kind in KINDS:
        sources = {s: archive[kind, s] for s in ("all", "KZ")}
        groups[kind] = {"archive": {s: v.result() for s, v in sources.items()}}
        for mode in MODES:
            results = groups[kind][mode] = {}
            for profile in PROFILES:
                trial = samples[kind, mode, profile]
                require(trial.n == LIMIT//2, "paired subset size")
                results[profile] = dict(trial.result(), distance={k: distance(trial, v) for k, v in sources.items()})
    return dict(first=FIRST_SEED, seeds=LIMIT, digest=digest.hexdigest(), groups=groups)


def main():
    p = ArgumentParser(description=__doc__)
    p.add_argument("--check", action="store_true", help="verify embedded report")
    args = p.parse_args()
    data = run()
    text = "// Season protocols and virtual matches, kept separate.\nwindow.TEMIROBOT_VALIDITY=" + \
        json.dumps(data, ensure_ascii=True, separators=(",", ":")) + ";\n"
    if args.check:
        require(OUTPUT.read_text(encoding="ascii") == text, "stale model comparison")
    else:
        OUTPUT.write_text(text, encoding="ascii")
    print("Model comparison PASS 32830 observed alliance scores, 14400 matched virtual games")
    for kind, groups in data["groups"].items():
        for label, result in (list(groups["archive"].items())+[(m, groups[m]["BALANCED"]) for m in MODES]):
            mean, counts = result["mean"], result["count"]
            print(kind, label, "n", result["n"], "net", mean["net"], "AUTO", mean["auto"],
                  "flower", counts["anyFlower"], "bothTele", counts["bothTele"], "gap", result.get("distance"))


if __name__ == "__main__":
    main()
