"""Recompute dashboard aggregates from every simulated match, offline, with bounded memory."""
from argparse import ArgumentParser
from collections import Counter
from dataclasses import dataclass, field
import gzip
from hashlib import sha256
import json
from math import ceil, sqrt
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "data/simulation/games.csv.gz"
OUTPUT = ROOT / "sim/study.js"
PROFILES = ("CONSERVATIVE", "BALANCED", "NAVIGATION", "PARKING")
VARIANTS = ("BASE", "DIM", "SLICK", "TIGHT", "LOOSE", "SLOW_PARTNER", "HIVE_ONLY", "DRIVE_ONLY")
FAULTS = ("NONE", "CAMERA", "STALE", "IMU", "ENCODER", "JAM", "BLOCKED", "CANCEL", "ACK", "DRIVER", "SLIP", "ENTRY", "SCALE")
SIDES = ("RED", "BLUE")
KINDS = ("QUALIFICATION", "PLAYOFF")
FIRST_SEED = 27_000_000
HEADER = ("seed,side,kind,variant,fault,profile,stage,reason,detour,stopMs,leave,autoPark,telePark,"
          "offers,autoAttempts,errorMm,maxErrorMm,rmseMm,seen,drop,stable,tries,picks,review,plays,hits,flowers,"
          "yieldTicks,forced,auto,tele,score,against,mobility,tips,autoTips,cell,bottom,owned,garden,rp,commands,"
          "audits,settlingMs,trace")
COLUMNS = HEADER.split(",")


def require(ok, why):
    if not ok:
        raise ValueError(why)


def plan(quick=False):
    yield "BASE", "NONE", 16 if quick else 12000
    for variant in VARIANTS[1:]:
        yield variant, "NONE", 4 if quick else 1200
    for fault in FAULTS[1:]:
        yield "BASE", fault, 4 if quick else 200


def rows(path, digest, quick=False):
    """No probabilistic reshuffling. Require the complete paired design, not just a row count."""
    with gzip.open(path, "rb") as stream:
        header = stream.readline(1024)
        require(header.decode("ascii").rstrip("\n") == HEADER, "schema")
        digest.update(header)
        for variant, fault, count in plan(quick):
            for j in range(count):
                block = []
                seed = FIRST_SEED + j
                for profile in PROFILES:
                    raw = stream.readline(1024)
                    require(raw.endswith(b"\n"), f"truncated or invalid row {seed}")
                    digest.update(raw)
                    fields = raw.decode("ascii").rstrip("\n").split(",")
                    require(len(fields) == len(COLUMNS), "columns")
                    require(fields[:6] == [str(seed), SIDES[j % 2], KINDS[(j >> 1) % 2], variant, fault, profile],
                            f"mispaired {fields[:6]}")
                    fields[0] = seed
                    fields[9:-1] = map(int, fields[9:-1])
                    row = dict(zip(COLUMNS, fields))
                    validate(row)
                    block.append(row)
                yield block
        require(not stream.read(1), "unexpected trials")


def validate(r):
    done = r["stage"] == "DONE"
    require((done or r["stage"] == "STOP") and done == (r["reason"] == "COMPLETED"), "terminal stage")
    require(0 <= r["stopMs"] <= 29300 and 0 <= r["settlingMs"] <= 12000, "match time")
    require((r["stopMs"] == 0) == (r["variant"] == "DRIVE_ONLY"), "unexpected hold")
    require(all(r[k] in (0, 1) for k in ("leave", "autoPark", "telePark", "forced")), "booleans")
    require(0 <= r["autoAttempts"] <= r["offers"] <= (4 if r["profile"] == "BALANCED" else 0), "offer")
    require(0 <= r["picks"] <= r["tries"] and r["tries"] == r["picks"] + r["review"], "entries")
    require(0 <= r["hits"] + r["flowers"] <= r["plays"], "transfers")
    if r["maxErrorMm"] == -1:
        require(r["errorMm"] == r["rmseMm"] == -1 and not done and r["stopMs"] <= 100, "missing data")
    else:
        require(0 <= r["errorMm"] <= r["maxErrorMm"] and 0 <= r["rmseMm"] <= r["maxErrorMm"], "odometry")
    require(0 <= r["stable"] <= r["seen"] and r["seen"] + r["drop"] <= 1500, "camera")
    require(r["audits"] >= 158 and re.fullmatch(r"[0-9a-f]{1,16}", r["trace"]), "conservation or trace")
    require(0 <= r["autoTips"] <= r["tips"] and 0 <= r["mobility"] <= 26, "alliance")
    require(r["auto"] + r["tele"] == r["score"] == r["mobility"] + r["tips"] * 20
            + sum(r[c] for c in ("cell", "bottom", "owned", "garden")), "points")
    require(r["auto"] >= r["leave"] * 3 + r["autoPark"] * 5 + r["autoTips"] * 20, "auto points")
    rp = 3 if r["score"] > r["against"] else int(r["score"] == r["against"])
    rp += (r["mobility"] >= 16) + (r["tips"] >= 4) + (r["tips"] >= 7)
    require(r["rp"] == (rp if r["kind"] == KINDS[0] else -1), "RP")


def percentile(freq, p):
    rank = ceil(sum(freq.values()) * p / 100)
    n = 0
    for val, count in sorted(freq.items()):
        n += count
        if n >= rank:
            return val
    raise ValueError("empty sample")


@dataclass
class Summary:
    n: int = 0
    totals: Counter = field(default_factory=Counter)
    hist: dict = field(default_factory=lambda: {k: Counter() for k in ("stopMs", "score", "maxErrorMm")})
    endings: Counter = field(default_factory=Counter)
    diversions: Counter = field(default_factory=Counter)
    delta: Counter = field(default_factory=Counter)

    def add(self, r, parking):
        self.n += 1
        v = self.totals
        for k in COLUMNS[9:-1]:
            if k.endswith("Mm") and r[k] < 0:
                continue
            if k != "rp" or r[k] >= 0:
                v[k] += r[k]
        for k, h in self.hist.items():
            if r[k] >= 0:
                h[r[k]] += 1
        v["measured"] += int(r["maxErrorMm"] >= 0)
        v["qual"] += int(r["rp"] >= 0)
        v["done"] += int(r["stage"] == "DONE")
        v["verified"] += int(r["stage"] == "DONE" and r["autoPark"])
        v["unconfirmed"] += int(r["stage"] == "DONE" and not r["autoPark"])
        v["nominal"] += int(r["stage"] == "DONE" and r["autoPark"] and r["detour"] == "NONE")
        v["win"] += int(r["score"] > r["against"])
        v["draw"] += int(r["score"] == r["against"])
        v["swarm"] += int(r["mobility"] >= 16)
        v["four"] += int(r["tips"] >= 4)
        v["seven"] += int(r["tips"] >= 7)
        self.endings[r["reason"]] += 1
        self.diversions[r["detour"]] += 1
        delta = r["score"] - parking["score"]
        self.delta["sum"] += delta
        self.delta["sum2"] += delta * delta
        self.delta["better"] += int(delta > 0)
        self.delta["worse"] += int(delta < 0)
        self.delta["auto"] += r["auto"] - parking["auto"]
        self.delta["rp"] += r["rp"] - parking["rp"]

    def result(self, profile):
        n, v, d = self.n, self.totals, self.delta
        mean = d["sum"] / n
        paired_se = sqrt(max(0, d["sum2"] / n - mean * mean) / (n - 1)) if n > 1 else None
        values = {k: round(v[k]/n, 5) for k in ("score", "auto", "tele", "tips", "autoTips", "mobility",
                  "offers", "autoAttempts", "errorMm", "rmseMm", "tries", "picks", "plays", "hits", "flowers",
                  "review", "yieldTicks", "seen", "drop", "stable")}
        values["rp"] = round(v["rp"]/v["qual"], 6) if v["qual"] else None
        for k in ("errorMm", "rmseMm"):
            values[k] = round(v[k]/v["measured"], 5) if v["measured"] else None
        counts = {k: v[k] for k in ("done", "nominal", "verified", "unconfirmed", "autoPark", "telePark",
                  "leave", "forced", "qual", "measured", "win", "draw", "swarm", "four", "seven")}
        quantiles = {k: [percentile(h, pct) if h else None for pct in (5, 50, 95)] for k, h in self.hist.items()}
        return dict(profile=profile, n=n, count=counts, mean=values, p=quantiles,
                    versusPark=dict(delta=round(mean, 5), se=None if paired_se is None else round(paired_se, 5),
                        better=d["better"], worse=d["worse"], auto=round(d["auto"]/n, 5),
                        rp=round(d["rp"]/v["qual"], 5) if v["qual"] else None),
                    end=dict(self.endings), fallback=dict(self.diversions))


def analyze(path=RAW, quick=False):
    digest = sha256()
    games = audits = 0
    examples, groups = {}, {}
    def retain(name, r):
        if name not in examples:
            examples[name] = {k: r[k] for k in ("seed", "side", "kind", "variant", "fault", "profile", "trace")}
    for block in rows(path, digest, quick):
        ref = block[-1]
        for r in block:
            games += 1
            audits += r["audits"]
            base = r["variant"] == "BASE" and r["fault"] == "NONE"
            groups_to_add = [r["fault"] if r["fault"] != "NONE" else r["variant"]]
            if base:
                groups_to_add.extend([r["side"], r["kind"]])
                if r["stage"] == "DONE" and not r["autoPark"]:
                    retain("wrongPark", r)
                if not r["telePark"]:
                    retain("late", r)
                if r["detour"] != "NONE":
                    retain("fallback", r)
                if r["profile"] == "BALANCED" and r["offers"] == 4 and r["autoTips"] > 0 and r["telePark"]:
                    retain("balanced", r)
            if r["fault"] == "SLIP" and r["stage"] == "DONE" and not r["autoPark"]:
                retain("slip", r)
            if r["fault"] == "SCALE" and r["reason"] == "DIVERGENCE":
                retain("scale", r)
            if r["fault"] == "STALE" and r["profile"] == "BALANCED":
                retain("stale", r)
            if r["fault"] == "ENTRY" and r["forced"]:
                retain("entry", r)
            for label in groups_to_add:
                if label not in groups:
                    groups[label] = {p: Summary() for p in PROFILES}
                groups[label][r["profile"]].add(r, ref)
    return dict(version=1, games=games, identityChecks=audits, firstSeed=FIRST_SEED,
                seeds=16 if quick else 12000, digest=digest.hexdigest(), examples=examples,
                groups={label: [a.result(p) for p, a in by_profile.items()] for label, by_profile in groups.items()})


def script(report):
    return "// Generated by tools/sim/report.py, synthetic games only.\nwindow.TEMIROBOT_STUDY=" + \
        json.dumps(report, ensure_ascii=False, separators=(",", ":"), allow_nan=False) + ";\n"


def main():
    p = ArgumentParser()
    p.add_argument("path", type=Path, nargs="?", default=RAW)
    p.add_argument("--quick", action="store_true")
    out = p.add_mutually_exclusive_group()
    out.add_argument("--write", type=Path)
    out.add_argument("--check", action="store_true")
    args = p.parse_args()
    report = analyze(args.path, args.quick)
    if args.write:
        args.write.write_text(script(report), encoding="utf-8")
    if args.check:
        require(OUTPUT.read_text(encoding="utf-8") == script(report), "stale sim/study.js")
    for row in report["groups"]["BASE"]:
        print(row["profile"], row["count"], row["mean"]["score"], row["p"]["stopMs"])
    print("simulation rows PASS", report["games"], "audit samples", report["identityChecks"], "sha256", report["digest"])


if __name__ == "__main__":
    main()
