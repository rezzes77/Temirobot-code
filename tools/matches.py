"""Офлайн-проверка двух полных таблиц BIOBUZZ за декабрь 2026. Python 3.9+."""
import argparse
import csv
from pathlib import Path
import re

DATA = Path(__file__).resolve().parents[1] / "data"
EVENTS = {"KZAKQ1": (37, 10), "KZSEQ1": (20, 6)}
POINTS = ("auto_leave_pts", "auto_park_pts", "auto_hive_pts", "teleop_hive_pts",
          "teleop_flowers_pts", "teleop_garden_pts", "teleop_park_pts", "penalty_pts_received")
COUNTS = POINTS + ("total_pts", "auto_tips", "teleop_tips")
FIELDS = ("match", "alliance", "result") + COUNTS + ("source_url",)
SIDES = ("red", "blue")


def default_csv(event):
    return DATA / f"{event}_2026_{sum(EVENTS[event])}_matches.csv"


def urls(event):
    nq, np = EVENTS[event]
    root = f"https://ftc-events.firstinspires.org/2026/{event}"
    return {**{f"Q{i}": f"{root}/qualifications/{i}" for i in range(1, nq + 1)},
            **{f"P{i}": f"{root}/playoff/{i}/1" for i in range(1, np + 1)}}


def validate_row(row, expected):
    if None in row or any(x is None or not x for x in row.values()):
        raise ValueError("пропущено значение или лишняя ячейка")
    if row["match"] not in expected or row["source_url"] != expected[row["match"]]:
        raise ValueError("неверный код матча или адрес протокола")
    if row["alliance"] not in SIDES:
        raise ValueError("сторона должна быть red или blue")
    for name in COUNTS:
        if not re.fullmatch(r"[0-9]+", row[name]):
            raise ValueError(f"{name} должно быть неотрицательным целым")
        row[name] = int(row[name])
    if sum(row[name] for name in POINTS) != row["total_pts"]:
        raise ValueError("сумма категорий и полученных штрафных очков расходится с итогом")
    if row["auto_leave_pts"] not in (0, 3, 6) or any(
            row[name] not in (0, 5, 10) for name in ("auto_park_pts", "teleop_park_pts")):
        raise ValueError("LEAVE/PARK выходят за шкалу двух роботов")
    remainder = row["teleop_hive_pts"] - 20 * row["teleop_tips"]
    if row["auto_hive_pts"] != 20 * row["auto_tips"] or remainder < 0 or remainder % 2:
        raise ValueError("числа TIP противоречат очкам HIVE")


def load(event, path=None):
    """Для этих двух турниров без ничьих и переигровок. Проверяем и число, и состав пар."""
    path = path or default_csv(event)
    expected = urls(event)
    rows = {code: {} for code in expected}
    with Path(path).open(encoding="utf-8-sig", newline="") as source:
        reader = csv.DictReader(source, strict=True)
        if tuple(reader.fieldnames or ()) != FIELDS:
            raise ValueError(f"{path}: неверная схема")
        for row in reader:
            try:
                validate_row(row, expected)
                match = rows[row["match"]]
                if row["alliance"] in match:
                    raise ValueError("повтор стороны в матче")
                match[row["alliance"]] = row
            except ValueError as ex:
                raise ValueError(f"{path}:{reader.line_num}: {ex}") from ex
    for key, match in rows.items():
        if set(match) != set(SIDES):
            raise ValueError(f"{key}: требуется по строке каждой стороны")
        red, blue = (match[s] for s in SIDES)
        delta = red["total_pts"] - blue["total_pts"]
        if delta == 0 or (red["result"], blue["result"]) != (
                ("win", "loss") if delta > 0 else ("loss", "win")):
            raise ValueError(f"{key}: исход противоречит итоговому счёту")
    return rows


def audit_html(event, rows, folder):
    """Дополнительно сверяет уже сохранённые публичные протоколы FTC Events v6.0.6."""
    labels = ["Auto Leave", "Auto Park", "Auto Hive", "Teleop Hive", "Teleop Flowers",
              "Teleop Garden", "Teleop Park", "Penalties from opponent", "Total"]
    for key, match in rows.items():
        path = folder / f"{event.lower()}-{key.lower()}.html"
        html = path.read_text(encoding="utf-8")
        data = re.findall(r'<td class="text-end">([0-9]+)</td><td class="text-center">'
                          r'([^<]+)</td><td class="text-start">([0-9]+)</td>', html)
        table = {label: (a, b) for a, label, b in data}
        tips = re.findall(r"TIPS</td><td class='auto-artifact-box'[^>]*>([0-9]+)</td>", html)
        if len(tips) != 4 or len(table) != len(data) or not set(labels) <= table.keys():
            raise ValueError(f"{path}: другая разметка FIRST, нужна сверка")
        for i, side in enumerate(SIDES):
            values = [table[label][i] for label in labels] + tips[2*i:2*i+2]
            for field, value in zip(COUNTS, values):
                if int(value) != match[side][field]:
                    raise ValueError(f"{path}: расхождение {side} {field}")
            banner = re.search(f'deep-scoreboard-totalpoints-{side}">([0-9]+)</div>', html)
            if not banner or int(banner[1]) != match[side]["total_pts"]:
                raise ValueError(f"{path}: проверьте итоговый счёт {side}")


def hive(row):
    return row["auto_hive_pts"] + row["teleop_hive_pts"]


def tips(row):
    return row["auto_tips"] + row["teleop_tips"]


def summary(rows, stage=""):
    pairs = [sorted(match.values(), key=lambda r: -r["total_pts"])
             for key, match in rows.items() if key.startswith(stage)]
    winners = [w for w, _ in pairs]
    all_rows = [r for pair in pairs for r in pair]
    return {
        "n": len(pairs),
        "ahead": sum(hive(w) > hive(loser) for w, loser in pairs),
        "hive": sum(map(hive, winners)),
        "total": sum(r["total_pts"] for r in winners),
        "auto": sum(r["auto_hive_pts"] > 0 for r in winners),
        "park": sum(r["teleop_park_pts"] == 10 for r in winners),
        "flowers": sum(r["teleop_flowers_pts"] > 0 for r in all_rows),
        "swarm": sum(r["auto_leave_pts"] + r["auto_park_pts"] +
                     r["teleop_park_pts"] >= 16 for r in all_rows),
        "tips4": sum(tips(r) >= 4 for r in all_rows),
        "tips7": sum(tips(r) >= 7 for r in all_rows),
        "counter": [w["match"] for w, loser in pairs if hive(w) <= hive(loser)],
    }


def report(event, rows):
    print(f"{event} · {len(rows)} матчей · {2*len(rows)} строк · PASS")
    print("Этап | победители выше по HIVE | доля HIVE | AUTO HIVE > 0 | два PARK TELEOP")
    for stage in ("Q", "P", ""):
        s = summary(rows, stage)
        share = f"{100*s['hive']/s['total']:.1f}%" if s["total"] else "нет данных"
        print(f"{stage or 'Все'} | {s['ahead']}/{s['n']} | {s['hive']}/{s['total']} "
              f"({share}) | {s['auto']}/{s['n']} | {s['park']}/{s['n']}")
    print(f"FLOWER > 0 у {s['flowers']}/{2*s['n']} альянсов.")
    q = summary(rows, "Q")
    n = 2 * q["n"]
    print(f"Квалификации, все альянсы. LEAVE + PARK ≥ 16 у {q['swarm']}/{n}, "
          f"TIP ≥ 4 у {q['tips4']}/{n}, TIP ≥ 7 у {q['tips7']}/{n}.")
    for key in s["counter"] + [f"P{EVENTS[event][1]}"]:
        print(key, *[f"{side} {r['total_pts']} (HIVE {hive(r)}, TIP {tips(r)}, "
                    f"от штрафов {r['penalty_pts_received']})" for side, r in rows[key].items()],
              rows[key]["red"]["source_url"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--event", choices=EVENTS)
    parser.add_argument("--csv", type=Path, help="собственная копия CSV для выбранного события")
    parser.add_argument("--audit-html", type=Path, help="каталог со всеми локальными протоколами HTML")
    args = parser.parse_args()
    if args.csv and not args.event:
        parser.error("с --csv укажите --event")
    try:
        for event in ([args.event] if args.event else EVENTS):
            rows = load(event, args.csv)
            if args.audit_html:
                audit_html(event, rows, args.audit_html)
                print(f"{event} · сверка всех числовых полей с HTML · PASS")
            report(event, rows)
    except (OSError, ValueError, csv.Error) as ex:
        parser.exit(1, f"FAIL {ex}\n")


if __name__ == "__main__":
    main()
