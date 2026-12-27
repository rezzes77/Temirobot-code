"""Self-contained Java practice board and deterministic experiments. Standard library only."""
import argparse
from base64 import b64decode, b64encode
from pathlib import Path
import gzip
from hashlib import sha256
import json
import os
import re
import shutil
import subprocess
import tempfile
import zipfile

from report import ROOT, RAW, PROFILES, FAULTS, VARIANTS, KINDS, SIDES, analyze, plan, require, script, OUTPUT

BOARD = ROOT / "sim"
WORK = ROOT / ".verify"
JAVA = ROOT / "android/TeamCode/src/main/java"
SAMPLE = BOARD / "examples.js"
DEMOS = BOARD / "demo.js"
PRINT = {"charuco-a4.pdf":"CHARUCO_A4.pdf","t5-field.pdf":"T5_FIELD_RU.pdf"}
CREW = BOARD / "crew-demo.js"
LIVE = BOARD / "live-demo.js"
JAR = WORK / "Temirobot-Simulator.jar"
EXEC = ["java", "-ea", "-XX:ActiveProcessorCount=2", "-XX:+UseSerialGC", "-Xms24m", "-Xmx88m"]
ASSET = re.compile(r"[a-z0-9_-]+\.(js|html|css|svg|woff2)")
MANIFEST = b"Manifest-Version: 1.0\r\nMain-Class: tests.sim.Desktop\r\n\r\n"


def execute(*command):
    subprocess.run(list(map(str, command)), check=True, cwd=ROOT)


def compile_sources(classes):
    source = sorted((ROOT / "tests/sim").glob("*.java"))
    classes.mkdir(exist_ok=True)
    execute("javac", "-J-Xmx144m", "-J-XX:ActiveProcessorCount=2", "--release", "8", "-encoding", "UTF-8",
            "-Xlint:all,-options", "-Werror", "-implicit:class", "-sourcepath", JAVA, "-d", classes, *source)


def write_file(z, path, data):
    info = zipfile.ZipInfo(path, date_time=(2026, 1, 1, 0, 0, 0))
    info.external_attr = 0o100644 << 16
    z.writestr(info, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=6)


def build_jar(classes, destination):
    files = sorted(p for p in BOARD.iterdir() if p.is_file() and ASSET.fullmatch(p.name))
    names = [p.name for p in files]
    markup = (BOARD / "index.html").read_text(encoding="utf-8")
    ids = re.findall(r'\sid="([^"]+)"', markup)
    require(len(ids)==len(set(ids)), "duplicate HTML id")
    assets = {path for path in re.findall(r'(?:src|href)="([^"]+)"', markup) if not path.startswith("#")}
    # The compressed event index loads only when the team lookup is first opened.
    require("'scout-data.js'" in (BOARD/"scout-panel.js").read_text(encoding="utf-8"), "scout asset")
    assets.add("scout-data.js")
    require(assets == set(names) - {"index.html"}, "sim asset mismatch "+str(assets ^ (set(names)-{"index.html"})))
    require({"examples.js", "season.js", "navigation.js", "floor.js", "study.js", "validity.js", "demo.js", "crew.js",
             "crew.css", "crew-demo.js", "boot.js", "practice.js", "practice.css", "score.css", "score.js", "scoring.js",
             "live.js","drill.js","live.css","live-demo.js",
             "scout.js","scout-panel.js","scout-data.js","scout.css",
             "observations.js","trace.js","optics.js","optics.css","survey.js","stand.js",
             "black.js","black-panel.js","black.css",
             "profile.js","config.js","wiring.js","wiring.css",
             "lens.js","lens-panel.js","lens.css",
             "mount.js","fixture.js","mount.css","wheels.js","counter.js","counter.css"} <= assets, "missing assets")
    demonstrations(check=True)
    crew_examples(classes, check=True)
    dest = destination.resolve()
    require(dest.suffix.lower() == ".jar" and (dest == JAR.resolve() or not dest.exists()), "choose a new jar")
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=dest.parent) as temp:
        work = Path(temp) / "board.jar"
        with zipfile.ZipFile(work, "x") as z:
            write_file(z, "META-INF/MANIFEST.MF", MANIFEST)
            for p in sorted(classes.rglob("*.class")):
                name = p.relative_to(classes).as_posix()
                require(name.startswith(("org/firstinspires/ftc/teamcode/", "tests/sim/")), name)
                require(not any(seg in name for seg in ("/hardware/", "/opmode/", "/camera/")), name)
                require(b"com/qualcomm/" not in p.read_bytes(), name)
                write_file(z, name, p.read_bytes())
            for asset, document in PRINT.items():
                doc=ROOT/"docs"/document
                require(doc.is_file() and not doc.is_symlink() and doc.stat().st_size<500_000, document)
                pdf=doc.read_bytes()
                require(pdf.startswith(b"%PDF-"), document)
                write_file(z, "board/"+asset, pdf)
            for path in files:
                require(not path.is_symlink() and path.stat().st_size < 5_000_000, path)
                write_file(z, "board/"+path.name, path.read_bytes())
            rows = [f"{z.getinfo('board/'+name).CRC:08x} {name}\n" for name in names+list(PRINT)]
            write_file(z, "board/files.txt", "".join(rows).encode("ascii"))
        with zipfile.ZipFile(work) as z:
            require(z.testzip() is None, "jar CRC")
        os.replace(work, dest)
    print("Simulator JAR PASS", dest, sha256(dest.read_bytes()).hexdigest())


def sample_keys():
    for side, kind, seed in (("RED", "QUALIFICATION", 27000000), ("BLUE", "PLAYOFF", 27000003)):
        for profile in PROFILES:
            yield seed, side, kind, profile, "BASE", "NONE"
    for fault in FAULTS[1:]:
        yield 27000000, "RED", "QUALIFICATION", "BALANCED", "BASE", fault
    for variant in VARIANTS[1:]:
        yield 27000000, "RED", "QUALIFICATION", "BALANCED", variant, "NONE"
    for seed in (27000002, 27000074):
        yield seed, "RED", "PLAYOFF", "BALANCED", "BASE", "NONE"


def demonstrations(check):
    """Only committed sample data is embedded. Training logs are never included in releases."""
    rows = {name: (ROOT / f"data/demo/{name}.csv").read_text(encoding="utf-8")
            for name in ("duo", "robot", "health", "observer")}
    for i in range(1,4):
        trace=(ROOT/f"data/demo/bb95-{i}.jsonl").read_text(encoding="ascii")
        require(json.loads(trace.splitlines()[0])["source"]=="synthetic","no real BB9.5 logs")
        rows["bb95_"+str(i)]=trace
    for kind in ("color", "tag"):
        trace = (ROOT / f"data/demo/{kind}-trace.jsonl").read_text(encoding="ascii")
        require(json.loads(trace.splitlines()[0])["source"] == "SYNTHETIC", "no physical camera data")
        rows[kind+"Trace"] = trace
        rows[kind+"Stations"] = (ROOT / f"data/demo/{kind}-stations.csv").read_text(encoding="ascii")
    for kind in ("tune", "test"):
        trace = (ROOT / f"data/demo/mount-{kind}.jsonl").read_text(encoding="ascii")
        require(json.loads(trace.splitlines()[0])["source"] == "SYNTHETIC", "no physical stand logs")
        rows["mount_"+kind] = trace
    rows["mount_sheet"] = (ROOT / "data/demo/mount.csv").read_text(encoding="ascii")
    require(all(",SYNTHETIC," in line for line in rows["mount_sheet"].splitlines()[1:]), "no physical stand data")
    for key in ("tune", "test"):
        for suffix in ("", "-reference"):
            data = (ROOT / f"data/demo/wheels-{key}{suffix}.csv").read_text(encoding="ascii")
            require(all(",SYNTHETIC," in line for line in data.splitlines()[1:]), "no physical wheel data")
            rows["wheels_"+key+suffix] = data
    lens=(ROOT/"data/vision/lens-example.json").read_text(encoding="ascii")
    require(json.loads(lens)["source"]=="DEMO" and json.loads(lens)["verdict"]=="EXAMPLE_ONLY","no field lens data")
    rows["lens"]=lens
    src = "// Generated from data/demo and data/vision. Synthetic observations.\nwindow.TEMIROBOT_DEMO=" + \
          json.dumps(rows, ensure_ascii=True, separators=(",", ":")) + ";\n"
    if check:
        require(DEMOS.read_text(encoding="ascii") == src, "changed bundled log")
    else:
        DEMOS.write_text(src, encoding="ascii")


def crew_examples(classes, check):
    result = subprocess.check_output([*EXEC, "-cp", classes, "tests.sim.CrewLabTest", "lessons"], cwd=ROOT)
    text = result.decode("ascii").replace("\r\n", "\n")
    prefix = "window.TEMIROBOT_CREW="
    require(text.startswith(prefix) and text.endswith("];\n"), "bad Duo asset")
    lessons = json.loads(text[len(prefix):-2])
    logs = subprocess.check_output([*EXEC, "-cp", classes, "tests.sim.CrewLabTest", "logs"], cwd=ROOT)
    logs = [v.replace(b"\\n", b"\n") for v in logs.splitlines()]
    require(len(logs) == len(lessons) == 6, "lesson count")
    for lesson, raw in zip(lessons, logs):
        trace = lesson["trace"]
        frames = trace["frames"]
        require(len(frames) == len(lesson["code"].splitlines()) and trace["format"] == "CL1", "lesson format")
        require(frames[-1]["stopped"] and not any(frames[-1]["power"]), "Duo stop")
        require(b"\nSIM_CREW_" in raw and b",CLOSED," in raw and len(raw) < 2_000_000, "lesson log")
        if not check:
            data = bytearray(gzip.compress(raw, compresslevel=6, mtime=0))
            data[9] = 255
            lesson["csv"] = b64encode(data).decode("ascii")
    if check:
        text = CREW.read_text(encoding="ascii")
        require(text.startswith(prefix) and text.endswith("];\n"), "invalid bundled lessons")
        prior = json.loads(text[len(prefix):-2])
        require(len(prior) == len(lessons), "missing lessons")
        for item, raw in zip(prior, logs):
            require(gzip.decompress(b64decode(item.pop("csv"))) == raw, "changed lesson log")
        require(prior == lessons, "stale Duo lessons")
    else:
        CREW.write_text(prefix + json.dumps(lessons, separators=(",", ":")) + ";\n", encoding="ascii")
    print("Duo lessons PASS", len(lessons))
    demo = subprocess.check_output([*EXEC, "-cp", classes, "tests.sim.LiveLabTest", "demo"], cwd=ROOT)
    code, raw, csv = demo.replace(b"\r\n", b"\n").split(b"\n", 2)
    trace = json.loads(raw)
    require(trace["format"]=="DL1" and trace["frames"][-1]["stopped"] and trace["cancels"]==1
            and trace["wrong"]==0 and trace["checks"]==2 and trace["frames"][-1]["inside"]==1
            and b",CLOSED," in csv, "DL1 demo invariant")
    title = "window.TEMIROBOT_LIVE="
    lesson = dict(code=code.decode("ascii").replace("\\n","\n"), trace=trace)
    if check:
        text = LIVE.read_text(encoding="ascii")
        require(text.startswith(title) and text.endswith("};\n"), "DL1 asset")
        prior = json.loads(text[len(title):-2])
        require(gzip.decompress(b64decode(prior.pop("csv"))) == csv and prior == lesson, "stale DL1 demo")
    else:
        data = bytearray(gzip.compress(csv, compresslevel=6, mtime=0))
        data[9] = 255
        lesson["csv"] = b64encode(data).decode("ascii")
        LIVE.write_text(title + json.dumps(lesson,separators=(",", ":")) + ";\n",encoding="ascii")
    print("Live Duo demo PASS",len(trace["frames"]),"frames")


def check_trace(raw, key):
    data = json.loads(raw)
    require(data["format"] == "TEMIROBOT_1" and data["model"] == 1, "trace version")
    require(tuple(data[k] for k in ("seed", "side", "kind", "profile", "variant", "fault")) == key, "trace key")
    frames, names = data["frames"], data["names"]
    require(791 <= len(frames) <= 851 and frames[-1][0] >= 158000, "trace length")
    require(data["main"] == SIDES.index(key[1])*2, "trace actor")
    require(data["result"]["stopMs"] <= 29300, "AUTO duration")
    places = [None]*56
    for i, (t, robots, hives, scores, sensor, updates) in enumerate(frames):
        require(t == 200*i or (i+1 == len(frames) and t == 200*i-100), "frame time")
        require(len(robots) == 4 and len(hives) == len(scores) == 2 and len(sensor) == 21, "frame schema")
        ids = set()
        for change in updates:
            k, place, owner, layer, x, y, z = change
            require(0 <= k < 56 and k not in ids and 0 <= place < len(names["place"]), "piece id")
            ids.add(k)
            require(0 <= layer < 16 and -1 <= owner < 4 and 0 < z < 4096, "piece dimensions")
            places[k] = (names["place"][place], owner, layer)
        require(None not in places, "missing initial snapshot")
        observed = [0]*4
        cell = [0]*2
        for label, n, _ in places:
            if label == "CARGO":
                observed[n] += 1
            elif label == "CELL":
                cell[n] += 1
        for j, bot in enumerate(robots):
            require(len(bot) == 18 and 0 <= bot[7] <= bot[6] == observed[j] <= bot[8] <= 4, "recorded custody")
            if 30000 <= t < 38000 or t >= 158000:
                require(bot[10:12] == [0, 0], "nonzero terminal speed")
        for j, score in enumerate(scores):
            require(len(score) == 13 and score[0] == score[1]+score[2]+score[12], "replay score")
            require(score[8] == cell[j]*2 and hives[j][1] == cell[j], "upward CELL mismatch")
        for oid, x, y, r, q in sensor[20]:
            require((0 <= oid < 56 or -45 <= oid <= -30) and 0 <= x < 320 and 0 <= y < 240
                    and r >= 1 and 0 <= q <= 100, "virtual image")
    time = -1
    for t, event, actor, _ in data["events"]:
        require(time <= t <= frames[-1][0] and 0 <= event < len(names["event"]) and 0 <= actor <= 6, "event order")
        time = t
    require(names["event"][data["events"][-1][1]] == "SETTLED", "unfinished")
    return data["result"]["trace"]


def reference_rows(keys):
    want = set(keys)
    found = {}
    with gzip.open(RAW, "rt", encoding="ascii") as stream:
        next(stream)
        for line in stream:
            seed, side, kind, variant, fault, profile, more = line.split(",", 6)
            key = int(seed), side, kind, profile, variant, fault
            if key in want:
                found[key] = more.rstrip().rsplit(",", 1)[-1]
    require(want == found.keys(), "sample outside study")
    return found


def examples(classes, temp, check):
    samples = []
    keys = list(sample_keys())
    ref = reference_rows(keys)
    for i, key in enumerate(keys):
        path = temp / f"replay{i}.json"
        execute(*EXEC, "-cp", classes, "tests.sim.ReplayCli", *key, path)
        raw = path.read_bytes()
        path.unlink()
        digest = check_trace(raw, key)
        require(digest == ref[key], f"replay changed {key}")
        data = bytearray(gzip.compress(raw, compresslevel=6, mtime=0))
        data[9] = 255   # portable gzip OS marker
        samples.append([*key, digest, b64encode(data).decode("ascii")])
    prefix = "// Generated virtual replays. No camera recordings.\nwindow.TEMIROBOT_EXAMPLES="
    if check:
        text = SAMPLE.read_text(encoding="ascii")
        require(text.startswith(prefix), "example wrapper")
        previous = json.loads(text[len(prefix):].rstrip(";\n"))
        require(len(previous) == len(samples), "sample count")
        for a, b in zip(previous, samples):
            require(a[:-1] == b[:-1] and gzip.decompress(b64decode(a[-1])) == gzip.decompress(b64decode(b[-1])),
                    "stale embedded game")
    else:
        SAMPLE.write_text(prefix + json.dumps(samples, separators=(",", ":")) + ";\n", encoding="ascii")
    print("Embedded games PASS", len(samples), "bytes", SAMPLE.stat().st_size)


def compare_quick(path):
    small = analyze(path, True)
    raw = sha256()
    with gzip.open(RAW, "rb") as stream:
        raw.update(stream.readline())
        for actual, quick in zip(plan(), plan(True)):
            for i in range(actual[-1]*4):
                row = stream.readline(1024)
                if i < quick[-1]*4:
                    raw.update(row)
        require(not stream.read(1) and raw.hexdigest() == small["digest"], "quick replay changed")
    print("Paired smoke PASS", small["games"], small["digest"])


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("target", choices=["jar", "examples", "check", "full", "quick", "run", "demos", "crew"])
    p.add_argument("--output", type=Path, help="new output JAR or CSV.gz file")
    p.add_argument("--mode", choices=["open", "no-open", "check"], default="open")
    args = p.parse_args()
    require(args.target=="run" or args.mode=="open", "--mode is only for run")
    if args.target == "demos":
        require(not args.output, "unexpected output option")
        demonstrations(check=False)
        return
    require(shutil.which("javac") and shutil.which("java"), "JDK 21 required")
    require(not args.output or args.target in ("jar", "full", "quick"), "unexpected output option")
    WORK.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=WORK, prefix="practice ") as directory:
        temp = Path(directory)
        classes = temp / "classes"
        compile_sources(classes)
        if args.target in ("crew", "examples"):
            crew_examples(classes, check=False)
        if args.target in ("examples", "check"):
            examples(classes, temp, args.target == "check")
        if args.target in ("full", "quick", "check"):
            full = args.target == "full"
            path = (args.output or (temp/"matches.csv.gz")).resolve()
            require(not path.exists(), "choose a new output file")
            execute(*EXEC, "-cp", classes, "tests.sim.Batch", "full" if full else "quick", path)
            if full:
                report = analyze(path)
                require(OUTPUT.read_text(encoding="utf-8") == script(report), "changed full experiment")
                print("Full study PASS", report["games"], report["digest"])
            else:
                compare_quick(path)
        if args.target in ("jar", "check", "run"):
            build_jar(classes, args.output or JAR)
    if args.target == "run":
        execute(*EXEC, "-jar", JAR, "--"+args.mode)


if __name__ == "__main__":
    main()
