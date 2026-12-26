"""Сопоставление журнала RC и независимых отметок наблюдателя после тренировки."""
import argparse
from collections import defaultdict
import csv
import math
from pathlib import Path
import re

DATA = Path(__file__).resolve().parents[1] / "data"
ROBOT = ("run,profile,phase,ms,state,reason,low,high,collected,released,left_tps,"
         "right_tps,voltage,frame_age_ms,cycle_ms").split(",")
NEXT = ROBOT + ("pickup_requests,feed_requests,inventory,cam,seen,target,u,v,q,left_deg,tags,cluster,"
                "cmd_fl,cmd_fr,cmd_bl,cmd_br,cmd_intake,gate_cmd,roller_left,roller_right,roller_unit,"
                "armed,zero_failures,dropped").split(",")
DIAGNOSTICS = ("loops,p50_ms,p95_ms,p99_ms,worst_ms,gaps,p95_work_us,worst_work_us,"
               "cpu_pct,heap_kib,heap_limit_kib,new_frames,repeats,rejects,interruptions").split(",")
HEALTH = NEXT + DIAGNOSTICS
CONDITIONS = "session,pair,driver,side,position,battery_band,hive_nectar,hive_pollen,window_ms".split(",")
COUNTS = ("pickup_attempts,pickups_ok,feed_attempts,single_feeds,exits,hits,"
          "full_cycles,interventions,jams,false_permits,repeat_feeds,leave,park,"
          "alliance_tips,critical").split(",")
OBS = ["run", "source", "variant"] + CONDITIONS + COUNTS + ["durations_ms", "park_ms"]
PHASE_MS = {"AUTO": 30_000, "TELEOP": 120_000}
RATES = (("подборы", "pickups_ok", "pickup_attempts"),
         ("ровно один", "single_feeds", "feed_attempts"),
         ("попадания", "hits", "exits"),
         ("полные циклы", "full_cycles", "pickup_attempts"))
SAFETY = ("jams", "false_permits", "repeat_feeds", "critical")
EMPTY = "нет данных"


def require(ok, why):
    if not ok:
        raise ValueError(why)


def uint(value, name):
    if value == "":
        return None
    require(re.fullmatch("[0-9]+", value), f"{name} должно быть целым ≥ 0")
    return int(value)


def records(file, fields):
    with Path(file).open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream, strict=True)
        require(reader.fieldnames == fields or (fields == ROBOT and reader.fieldnames in (NEXT,HEALTH)),
                f"{file}: неверная схема, нужно {','.join(fields)}")
        for row in reader:
            require(None not in row and None not in row.values(),
                    f"{file}:{reader.line_num}: неверное число ячеек")
            require(re.fullmatch(r"[a-zA-Z0-9_.-]+", row["run"]), "неверный код run")
            yield row


def validate_next(row,prev):
    for col in ("pickup_requests","feed_requests","dropped","zero_failures","armed"):
        v=uint(row[col],col)
        require(v is not None,f"Пустое значение {col}")
        if prev and col!="armed":
            require(v>=int(prev[col]),f"Счётчик {col} уменьшился")
    require(row["armed"] in ("0","1"),"Неверный флаг разрешения")
    require(row["inventory"] and row["cam"],"Пропущено состояние датчиков")
    if row["seen"]:
        require(uint(row["seen"],"seen")<=12,"Слишком много детекций")
    if row["target"]:
        require(row["target"] in ("POLLEN","RED_NECTAR","BLUE_NECTAR")
                and row["seen"] and int(row["seen"])>0,"Класс или число целей")
        require(all(0<float(row[c])<1 for c in ("u","v")) and .5<=float(row["q"])<=1,"Центр или Q")
    else:
        require(not any(row[c] for c in ("u","v","q")) and row["seen"] in ("","0"),"Нет цели")
    if row["left_deg"]:
        require(abs(float(row["left_deg"]))<=180,"Неверный угол")
    if row["tags"]:
        require(uint(row["tags"],"tags")<=16,"Число меток")
    if row["cluster"]:
        require(row["cluster"] in ("30","34","38","42") and row["tags"] and int(row["tags"])>=1,"Группа меток")
    for col in ("cmd_fl","cmd_fr","cmd_bl","cmd_br","cmd_intake"):
        v=float(row[col])
        require(abs(v)<=1 and (v==0 or row["armed"]=="1"),"Амплитуда команды "+col)
    if row["gate_cmd"]:
        require(0<=float(row["gate_cmd"])<=1 and row["armed"]=="1","Команда сервопривода")
    unit=row["roller_unit"]
    pair=[float(row[k]) for k in ("roller_left","roller_right")]
    require(unit in ("power","tps","off") and all(math.isfinite(v) for v in pair),"Привод роликов")
    if unit=="off":
        require(pair==[0,0],"Не нулевая команда при off")
    else:
        require(all(v!=0 for v in pair) and row["armed"]=="1","Команда пары")
        require(unit!="power" or max(map(abs,pair))<=1,"Мощность роликов")
    if row["state"]=="CLOSED":
        require(row["armed"]=="0" and row["cam"]=="CLOSED","Незакрытый цикл")
    row["nonzero"]=(any(float(row[k])!=0 for k in ("cmd_fl","cmd_fr","cmd_bl","cmd_br","cmd_intake"))
                    or unit!="off" or bool(row["gate_cmd"]))


def validate_diagnostics(row,prev):
    last=prev.get("snapshot") if prev else None
    if not any(row[k] for k in DIAGNOSTICS):
        row["snapshot"]=last
        return
    data={k:uint(row[k],k) for k in DIAGNOSTICS}
    require(all(data[k] is not None for k in DIAGNOSTICS[:8]),"Не хватает замеров цикла")
    require(data["p50_ms"]<=data["p95_ms"]<=data["p99_ms"]<=data["worst_ms"] and
            data["gaps"]<=max(0,data["loops"]-1) and data["p95_work_us"]<=data["worst_work_us"],
            "Нарушен порядок перцентилей или числа пропусков")
    require((data["heap_kib"] is None and data["heap_limit_kib"] is None) or
            (data["heap_kib"] is not None and data["heap_limit_kib"] is not None and
             data["heap_limit_kib"]>0 and data["heap_kib"]<=data["heap_limit_kib"]),"Границы памяти")
    require(sum(data[k] is not None for k in DIAGNOSTICS[-4:]) in (0,4),"Неполные счётчики камеры")
    if last:
        for k in ("loops","worst_ms","gaps","worst_work_us",*DIAGNOSTICS[-4:]):
            if last[k] is not None:
                require(data[k] is not None and data[k]>=last[k],"Сброс диагностики "+k)
    data["ms"]=row["ms"]
    row["snapshot"]=data


def read_robot(files):
    runs = {}
    for path in files:
        file_runs = set()
        for row in records(path, ROBOT):
            run = row["run"]
            prev = runs.get(run)
            require(not prev or run in file_runs, f"{run}: повтор запуска в другом файле")
            file_runs.add(run)
            require(row["phase"] in PHASE_MS and row["profile"].strip() and row["state"].strip(),
                    f"{run}: проверьте phase, profile, state")
            for name in ("ms", "low", "high", "collected", "released"):
                row[name] = uint(row[name], name)
            require(row["ms"] is not None, f"{run}: нет времени")
            lo, hi = row["low"], row["high"]
            require((lo is None and hi is None) or
                    (lo is not None and hi is not None and 0 <= lo <= hi <= 4),
                    f"{run}: проверьте границы запаса")
            for name in ("left_tps", "right_tps", "voltage", "frame_age_ms", "cycle_ms"):
                if row[name]:
                    x = float(row[name])
                    require(math.isfinite(x) and (name.endswith("_tps") or x >= 0),
                            f"{run}: неверное значение {name}")
            extended="armed" in row
            if extended:
                validate_next(row,prev)
            if "loops" in row:
                validate_diagnostics(row,prev)
            if prev:
                closing=extended and row["state"]=="CLOSED" and row["ms"]==prev["ms"]
                require((prev["ms"] < row["ms"] or closing) and prev["state"]!="CLOSED",
                        f"{run}: повтор, обратное время или запись после остановки")
                for name in ("profile", "phase"):
                    require(prev[name] == row[name], f"{run}: изменилась {name}")
            # Сохраняем последнюю известную величину отдельно от последней строки.
            for k in ("collected", "released"):
                last = prev.get("last_" + k) if prev else None
                require(last is None or row[k] is None or last <= row[k],
                        f"{run}: уменьшился счётчик {k}")
                row["last_" + k] = last if row[k] is None else row[k]
            markers = row["state"] + " " + row["reason"]
            hard_limit=PHASE_MS[row["phase"]]
            delayed=(row.get("snapshot") or {}).get("gaps",0)>0
            timing_fault=(row["reason"]=="DEADLINE_OR_GAP" and row["ms"]<hard_limit-3000)
            row["rc_fault"] = bool((prev and prev["rc_fault"]) or delayed or timing_fault or
                                   (extended and (int(row["zero_failures"])>0 or
                                    (row["nonzero"] and row["ms"]>=hard_limit))) or
                                   row["reason"] in {"LINK","PAD","EXCEPTION","STOP_AFTER_WRITE","STALE_OR_STOP",
                                                     "INVALID_PAD","INIT_EXPIRED","INIT_INTERRUPTED"} or
                                   re.search(r"FAULT|JAM|ZERO_FAILED|WRITE_|READ_ERROR|READ_OR_STEP_|"
                                             r"PAD_LOST|PAD_CHANGED|OUTPUT_PROFILE|MOTION_DURING_FEED", markers))
            row["log_incomplete"]=extended and (row["state"]!="CLOSED" or int(row["dropped"])>0)
            runs[run] = row
        require(file_runs, f"{path}: пустой журнал")
    return runs


def read_observer(path):
    result = {}
    for row in records(path, OBS):
        run = row["run"]
        require(run not in result, f"{run}: повтор наблюдения")
        require(row["source"] in ("SYNTHETIC", "FIELD") and row["variant"] in ("A", "B"),
                f"{run}: укажите источник и вариант A/B")
        require(row["side"] in ("RED", "BLUE"), f"{run}: нужна сторона RED или BLUE")
        require(re.fullmatch("D[0-9]+", row["driver"]), f"{run}: вместо имени нужен код D01, D02…")
        for key in ("session", "pair", "position", "battery_band"):
            require(re.fullmatch("[a-zA-Z0-9_.-]+", row[key]), f"{run}: нужен код {key}")
        for key in ["window_ms", "hive_nectar", "hive_pollen", "park_ms"] + COUNTS:
            row[key] = uint(row[key], key)
        for key in ("leave", "park", "critical"):
            require(row[key] in (0, 1, None), f"{run}: {key} должен быть 0, 1 или пустым")
        for _, num, den in RATES:
            require(row[num] is None or row[den] is None or row[num] <= row[den],
                    f"{run}: {num} больше {den}")
        for num, den in (("single_feeds", "exits"), ("full_cycles", "pickups_ok"),
                         ("full_cycles", "exits")):
            require(row[num] is None or row[den] is None or row[num] <= row[den],
                    f"{run}: {num} больше {den}")
        durations = row["durations_ms"]
        times = [uint(t, "durations_ms") for t in durations.split("|")] if durations else []
        require(all(t is not None and t > 0 for t in times), f"{run}: проверьте длительности")
        require(not times or (row["full_cycles"] is not None and len(times) <= row["full_cycles"]),
                f"{run}: больше времён, чем завершённых циклов")
        row["durations_ms"] = times
        result[run] = row
    require(result, "нет строк наблюдений")
    require(len({row["source"] for row in result.values()}) == 1,
            "измерения FIELD и пример SYNTHETIC анализируют отдельно")
    return result


def join(files, observer):
    runs, notes = read_robot(files), read_observer(observer)
    missing = sorted(set(runs) ^ set(notes))
    require(not missing, f"запуск без пары RC + наблюдатель: {', '.join(missing)}")
    result = []
    for run, last in runs.items():
        row = {**last, **notes[run]}
        # Positive markers catch accidental reuse of a demo or simulator file.
        # Their absence alone is not evidence of a physical test.
        simulated = (run.upper().startswith("SIM_") or
                     re.search(r"(?:^|[._-])(?:sim(?:ulator)?|synthetic)(?:$|[._-])", last["profile"], re.I))
        require(not simulated or row["source"] == "SYNTHETIC",
                f"{run}: виртуальная запись не может иметь источник FIELD")
        duration = PHASE_MS[row["phase"]]
        require(row["window_ms"] is None or 0 < row["window_ms"] <= duration,
                f"{run}: окно наблюдения больше периода или нулевое")
        require(row["phase"] == "AUTO" or row["leave"] is None, f"{run}: LEAVE есть только в AUTO")
        require(row["park_ms"] is None or (row["park"] == 1 and row["park_ms"] > 0),
                f"{run}: park_ms нужен только для подтверждённой парковки")
        require(sum(row["durations_ms"]) + (row["park_ms"] or 0) <= (row["window_ms"] or duration),
                f"{run}: длительности последовательных циклов не помещаются в окно")
        row["window"] = ("полный" if row["window_ms"] == duration else
                         f"частичный {row['window_ms']} мс" if row["window_ms"] else "неизвестный")
        row["mismatch"] = [k for k, obs in (("collected", "pickups_ok"), ("released", "exits"))
                           if last[k] is not None and row[obs] is not None and last[k] != row[obs]]
        result.append(row)
    return result


def wilson(successes, n):
    """Двусторонний интервал Уилсона 95 %, без поправки на непрерывность."""
    require(0 <= successes <= n, "неверная дробь")
    if not n:
        return None
    z = 1.959963984540054
    p = successes / n
    center = p + z*z / (2*n)
    radius = z * math.sqrt(p*(1-p)/n + z*z/(4*n*n))
    scale = 1 + z*z/n
    return max(0.0, (center - radius) / scale), min(1.0, (center + radius) / scale)


def percentile(times, p):
    """Nearest-rank. Единица времени — мс."""
    return sorted(times)[math.ceil(len(times)*p)-1] if times else None


def fraction(rows, num, den):
    pairs = [(r[num], 1 if den is None else r[den]) for r in rows
             if r[num] is not None and (den is None or r[den] is not None)]
    return sum(a for a, _ in pairs), sum(b for _, b in pairs), len(pairs)


def describe(rows, num, den):
    a, b, count = fraction(rows, num, den)
    interval = wilson(a, b)
    text = EMPTY if interval is None else (
        f"{a}/{b} ({100*a/b:.1f}%, Уилсон 95% {100*interval[0]:.1f}–{100*interval[1]:.1f}%)")
    return text + f" [пропусков {len(rows)-count}]"


def possible_multiple_exit(row):
    exits = row["exits"]
    return exits is not None and any(row[k] is not None and exits > row[k]
                                     for k in ("single_feeds", "feed_attempts"))


def safety(rows):
    if any(r["rc_fault"] or possible_multiple_exit(r) or any(r[k] for k in SAFETY) for r in rows):
        return "BLOCKED · устранить сбой"
    if any(r["mismatch"] or r.get("log_incomplete") or any(r[k] is None for k in (*SAFETY, "collected", "released"))
           for r in rows):
        return "CHECK · сверить свидетельства"
    return "наблюдаемых критических событий нет, нужен отдельный допуск"


def overview(rows):
    for label, num, den in RATES:
        print(f"  {label}  {describe(rows, num, den)}")
    for name in ("leave", "park"):
        if name == "leave" and rows[0]["phase"] != "AUTO":
            continue
        print(f"  {name.upper()}  {describe(rows, name, None)}")
    for key in ("collected", "released", "interventions", *SAFETY, "alliance_tips"):
        known = [r[key] for r in rows if r[key] is not None]
        print(f"  {key}  {sum(known) if known else EMPTY} [записей {len(known)}/{len(rows)}]")
    times = [v for r in rows for v in r["durations_ms"]]
    timing = (f"p50 {percentile(times, .5)} мс, p95 {percentile(times, .95)} мс"
              if times else EMPTY)
    print(f"  От подбора до готовности, n={len(times)}  {timing}")
    if rows[0]["phase"] == "AUTO":
        lanes = defaultdict(list)
        for row in rows:
            lanes[row["side"], row["position"], row["hive_nectar"], row["hive_pollen"]].append(row)
        for (side, position, nectar, pollen), lane in sorted(lanes.items(), key=lambda kv: str(kv[0])):
            park = [r["park_ms"] for r in lane if r["park_ms"] is not None]
            cycles = [ms for r in lane for ms in r["durations_ms"]]
            print(f"  {side} {position} HIVE N/P {nectar if nectar is not None else '?'}/"
                  f"{pollen if pollen is not None else '?'} · PARK {describe(lane, 'park', None)}")
            for label, values in (("цикл", cycles), ("парковка", park)):
                p95 = f"{percentile(values, .95)} мс" if values else EMPTY
                print(f"    {label} · n={len(values)}, p95 {p95}")


def matched(rows):
    groups = defaultdict(dict)
    for row in rows:
        if any(row[k] is None for k in CONDITIONS):
            continue
        key = (row["profile"], row["phase"], *(row[k] for k in CONDITIONS))
        require(row["variant"] not in groups[key], f"{row['run']}: повтор варианта в паре")
        groups[key][row["variant"]] = row
    return [(pair["A"], pair["B"]) for pair in groups.values() if len(pair) == 2]


def compare(rows):
    pairs = matched(rows)
    print(f"  A/B при равных условиях, пар {len(pairs)}, вне пар {len(rows)-2*len(pairs)}")
    for label, num, den in RATES:
        valid = [(a, b) for a, b in pairs if all(x[num] is not None and x[den] for x in (a, b))]
        if not valid:
            print(f"    {label}  {EMPTY}")
            continue
        a, b = zip(*valid)
        aa, ad, _ = fraction(a, num, den)
        ba, bd, _ = fraction(b, num, den)
        delta = 100*(ba/bd-aa/ad)
        print(f"    {label}  A {aa}/{ad}, B {ba}/{bd}, B−A {delta:+.1f} п. п. "
              f"[пар {len(valid)}]")


def report(rows):
    print(f"{rows[0]['source']} · n={len(rows)} запусков. Единица анализа — попытка внутри варианта.")
    print("Повторы зависимы. Доли по суммарным попыткам. TIP относится ко всему альянсу.")
    for r in rows:
        if r["rc_fault"]:
            print(f"BLOCKED {r['run']} · аварийное событие RC")
        if r.get("log_incomplete"):
            print(f"CHECK {r['run']} · проверить пропуски и наличие CLOSED")
        if possible_multiple_exit(r):
            print(f"BLOCKED {r['run']} · проверить возможную двойную выдачу")
        if r["mismatch"]:
            print(f"CHECK {r['run']} · RC и наблюдатель расходятся по {','.join(r['mismatch'])}")
    profiles = defaultdict(list)
    groups = defaultdict(list)
    for r in rows:
        profiles[(r["profile"], r["variant"])].append(r)
        groups[(r["profile"], r["phase"], r["window"])].append(r)
    for key, trials in sorted(profiles.items()):
        print(f"{key[0]} {key[1]} · {safety(trials)}")
    for (profile, phase, window), trials in sorted(groups.items()):
        print(f"{profile} {phase} ({PHASE_MS[phase]//1000} с), охват {window}")
        for variant in ("A", "B"):
            selected = [r for r in trials if r["variant"] == variant]
            if selected:
                print(f"  {variant} · запусков {len(selected)}")
                overview(selected)
        compare(trials)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--demo", action="store_true", help="только синтетические данные")
    parser.add_argument("--robot", type=Path, nargs="+", help="один или несколько CSV из RC")
    parser.add_argument("--observer", type=Path, help="записи наблюдателя")
    args = parser.parse_args()
    if args.demo and not (args.observer or args.robot):
        args.robot, args.observer = [DATA/"demo"/"robot.csv"], DATA/"demo"/"observer.csv"
    elif args.demo or not (args.robot and args.observer):
        parser.error("выберите --demo или --robot <файлы> --observer <файл>")
    try:
        report(join(args.robot, args.observer))
    except (OSError, ValueError, csv.Error) as ex:
        parser.exit(1, f"FAIL {ex}\n")


if __name__ == "__main__":
    main()
