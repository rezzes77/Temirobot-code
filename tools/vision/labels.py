"""Offline review of real, manually annotated camera observations. Standard library only."""
import argparse
import csv
import io
import math
from pathlib import Path
import re
import statistics

COLUMNS = "session light split sequence frame task target prediction true_deg predicted_deg true_cm predicted_cm latency_ms".split()
IDS = {"30", "34", "38", "42", "none"}


def number(text, low, high):
    if not text:
        return None
    value = float(text)
    if not low <= value <= high:
        raise ValueError("non-finite or out-of-range measurement")
    return value


def read(source):
    reader = csv.DictReader(source)
    if reader.fieldnames != COLUMNS:
        raise ValueError("Unexpected header, see data/vision/labels.csv")
    split_for = {}
    previous = {}
    for row in reader:
        n = reader.line_num
        if None in row or any(v is None for v in row.values()):
            raise ValueError(f"row {n}: width")
        split = row["split"]
        task = row["task"]
        if split not in {"tune", "test"} or task not in {"POLLEN", "CELL"}:
            raise ValueError(f"row {n}: split or task")
        for key in ("session", "light", "sequence"):
            if not re.fullmatch("[a-zA-Z0-9_-]{1,32}", row[key]):
                raise ValueError(f"row {n}: use anonymous codes")
            # Hold out entire sessions AND lighting setups. No adjacent frame leakage.
            if key != "sequence" and split_for.setdefault((key, row[key]), split) != split:
                raise ValueError(f"row {n}: {key} crosses tune/test")
        series = (row["session"], row["light"], row["sequence"], task)
        frame = int(row["frame"])
        if frame <= previous.get(series, -1):
            raise ValueError(f"row {n}: duplicate/out-of-order frame")
        previous[series] = frame
        for key in ("target", "prediction"):
            if task == "CELL":
                if row[key] not in IDS:
                    raise ValueError(f"row {n}: cluster")
            elif not re.fullmatch("none|[1-9][0-9]*", row[key]):
                raise ValueError(f"row {n}: track")
        for key in ("true_deg", "predicted_deg", "true_cm", "predicted_cm", "latency_ms"):
            row[key] = number(row[key], -180 if key.endswith("_deg") else 0,
                              180 if key.endswith("_deg") else 600 if key.endswith("_cm") else 120000)
        yield dict(row, frame=frame, series=series)


def metrics(rows):
    n = fp = negatives = misses = positives = predicted = wrong = transitions = switches = 0
    angles, distances, latencies = [], [], []
    previous = {}
    for r in rows:
        n += 1
        actual = r["target"] != "none"
        chosen = r["prediction"] != "none"
        negatives += not actual
        positives += actual
        predicted += chosen
        fp += not actual and chosen
        same = actual and chosen and (r["task"] == "POLLEN" or r["target"] == r["prediction"])
        misses += actual and not same
        wrong += chosen and not same
        before = previous.get(r["series"])
        previous[r["series"]] = r
        if (actual and chosen and before and before["frame"] + 1 == r["frame"]
                and before["prediction"] != "none" and before["target"] == r["target"]):
            transitions += 1
            switches += before["prediction"] != r["prediction"]
        if same:
            if r["true_deg"] is not None and r["predicted_deg"] is not None:
                angles.append(abs(math.remainder(r["true_deg"] - r["predicted_deg"], 360)))
            if r["true_cm"] is not None and r["predicted_cm"] is not None:
                distances.append(abs(r["true_cm"] - r["predicted_cm"]))
        if r["latency_ms"] is not None:
            latencies.append(r["latency_ms"])

    def ratio(a, b):
        return f"{a}/{b}" if b else "нет данных"

    def error(values):
        return f"{statistics.mean(values):.3f} (n={len(values)})" if values else "нет данных"

    p95 = sorted(latencies)[math.ceil(.95 * len(latencies)) - 1] if latencies else "нет данных"
    return dict(n=n, false_positive=ratio(fp, negatives), missed=ratio(misses, positives),
                wrong_selection=ratio(wrong, predicted), switches=ratio(switches, transitions),
                mae_deg=error(angles), mae_cm=error(distances), p95_ms=p95, n_latency=len(latencies))


def self_test():
    header = ",".join(COLUMNS) + "\n"
    rows = [
        "A,L1,tune,N,12,POLLEN,none,none,,,,,",
        "B,L2,test,M,1,CELL,30,34,,,,,50",
        "B,L2,test,M,2,CELL,34,34,-179,179,100,98,45",
        "B,L2,test,M,3,CELL,none,34,,,,,",
        "B,L2,test,K,0,POLLEN,1,5,,,,,",
        "B,L2,test,K,1,POLLEN,1,6,,,,,",
    ]

    def load(lines):
        return list(read(io.StringIO(header + "\n".join(lines))))

    parsed = load(rows)
    report = metrics(parsed[1:4])
    changes = metrics(load(["B,L2,test,N,2,CELL,34,34,,,,,",
                            "B,L2,test,N,3,CELL,34,30,,,,,",
                            "B,L2,test,N,4,CELL,34,34,,,,,"]))
    if not (report["wrong_selection"] == "2/3" and report["missed"] == "1/2"
            and report["mae_deg"] == "2.000 (n=1)" and report["p95_ms"] == 50
            and changes["switches"] == "2/2" and changes["false_positive"] == "нет данных"
            and report["n_latency"] == 2 and metrics(parsed[4:])["switches"] == "1/1"):
        raise AssertionError(report)
    for invalid in [rows[-1], rows[1].replace("L2", "L1"), rows[1].replace("B,", "A,"),
                    rows[1].replace("30", "99").replace("M,", "U,"), rows[-1].replace("K,", "U,") + "NaN", rows[0] + ",bad"]:
        try:
            load(rows + [invalid])
        except ValueError:
            pass
        else:
            raise AssertionError("accepted invalid data")
    print("labels PASS (synthetic metrics and 6 malformed rows)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path, nargs="?")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
    if not args.file:
        if args.self_test:
            return
        parser.error("Specify a file or --self-test")
    with args.file.open(encoding="utf-8-sig", newline="") as f:
        data = list(read(f))
    for task in ("POLLEN", "CELL"):
        subset = [r for r in data if r["split"] == "test" and r["task"] == task]
        print("Real holdout", task, metrics(subset) if subset else "NOT MEASURED")


if __name__ == "__main__":
    main()
