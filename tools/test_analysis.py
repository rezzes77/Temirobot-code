"""Офлайн-регрессии схем, объединения RC и наблюдений, подсчётов и отказов."""
from contextlib import redirect_stdout
import csv
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
import shutil
import subprocess
import unittest

if __package__:
    from . import experiments as exp, matches as m
else:
    import experiments as exp
    import matches as m


class Copies(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory(prefix="FTC data ")
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def edit(self, path, change):
        with path.open(encoding="utf-8", newline="") as f:
            reader = csv.DictReader(f)
            rows = list(reader)
        change(rows)
        out = self.folder / path.name
        with out.open("w", encoding="utf-8-sig", newline="") as f:
            writer = csv.DictWriter(f, reader.fieldnames)
            writer.writeheader()
            writer.writerows(rows)
        return out


class Matches(Copies):
    def test_aktobe_stages_and_penalties(self):
        rows = m.load("KZAKQ1")
        self.assertEqual(len(rows), 47)
        all_results = m.summary(rows)
        self.assertEqual(all_results, dict(n=47, ahead=44, hive=3404, total=4388, auto=24,
                                        park=35, flowers=0, swarm=52,
                                        tips4=17, tips7=7,
                                        counter=["Q7", "Q22", "Q34"]))
        qualification = m.summary(rows, "Q")
        self.assertEqual([qualification[k] for k in ("n", "ahead", "hive", "total", "auto",
                                                      "park", "swarm", "tips4", "tips7")],
                         [37, 34, 2340, 3110, 16, 25, 37, 9, 4])
        self.assertEqual(m.tips(rows["P10"]["red"]), 8)
        self.assertEqual(rows["Q22"]["blue"]["penalty_pts_received"], 20)
        self.assertEqual(m.hive(rows["Q34"]["red"]), 44)

    def test_semey(self):
        stats = m.summary(m.load("KZSEQ1"))
        self.assertEqual((stats["n"], stats["ahead"], stats["flowers"], stats["counter"]),
                         (26, 23, 1, ["Q8", "Q13", "Q17"]))

    def test_invalid_score_result_url_and_shape(self):
        for change in ({"alliance": "blue"}, {"match": "Q0"}, {"total_pts": "24"},
                       {"source_url": "invalid"}, {"result": "win"}, {"auto_tips": "2"},
                       {"teleop_tips": "4"}, {"penalty_pts_received": "-20"}, {"auto_park_pts": ""}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                path = self.edit(m.default_csv("KZAKQ1"), lambda rows: rows[0].update(change))
                m.load("KZAKQ1", path)

    def test_missing_match(self):
        path = self.edit(m.default_csv("KZAKQ1"), lambda rows: rows.__delitem__(slice(0, 2)))
        with self.assertRaises(ValueError):
            m.load("KZAKQ1", path)


class Experiments(Copies):
    robot = exp.DATA / "demo" / "robot.csv"
    observer = exp.DATA / "demo" / "observer.csv"

    def test_two_driver_trace(self):
        path=exp.DATA/"demo"/"duo.csv"
        final=exp.read_robot([path])["SIM_DUO_01"]
        self.assertEqual(final["state"],"CLOSED")
        self.assertEqual(final["reason"],"DUO_PAD_LOST")
        self.assertIsNone(final["released"])
        self.assertIsNone(final["collected"])
        self.assertEqual(final["feed_requests"],"1")
        self.assertEqual(final["pickup_requests"],"1")
        def equal_time(rows):
            rows[-1]["ms"]=rows[-2]["ms"]
        exp.read_robot([self.edit(path,equal_time)])
        for change in ({"cmd_fr":"1.0001"},{"seen":"7"},{"gate_cmd":"2"},{"cam":"USB"},
                       {"armed":"1"},{"u":"nan"},{"left_deg":"-inf"},{"dropped":"-1"},{"feed_requests":"0"},
                       {"cluster":"32"},{"ms":"20"},{"cmd_fl":"0.1"},{"target":"RED_NECTAR"},
                       {"roller_unit":"RPM"},{"roller_left":"0.1"},{"roller_right":"inf"}):
            with self.subTest(change=change),self.assertRaises(ValueError):
                exp.read_robot([self.edit(path,lambda rows:rows[-1].update(change))])

    def test_diagnostics_trace(self):
        path=exp.DATA/"demo"/"health.csv"
        self.assertTrue(exp.read_robot([path])["SIM_HEALTH"]["rc_fault"])
        self.assertEqual((exp.DATA/"robot.csv").read_text().strip().split(","),exp.HEALTH)
        latest=exp.read_robot([path])["SIM_HEALTH"]["snapshot"]
        self.assertEqual((latest["loops"],latest["p95_ms"],latest["worst_ms"],latest["gaps"]),(801,25,160,1))
        self.assertEqual((latest["new_frames"],latest["interruptions"]),(365,1))
        for change in ({"heap_kib":"999999"},{"p95_ms":"300"},{"loops":"0"},{"cpu_pct":"NaN"},
                       {"new_frames":"0"},{"rejects":""},{"p50_ms":""},{"worst_work_us":"200"}):
            with self.subTest(change=change),self.assertRaises(ValueError):
                exp.read_robot([self.edit(path,lambda rows:rows[-1].update(change))])

    def test_incomplete_telemetry(self):
        path=exp.DATA/"demo"/"duo.csv"
        def read(change):
            return exp.read_robot([self.edit(path,change)])["SIM_DUO_01"]
        self.assertTrue(read(lambda rows: rows.pop())["log_incomplete"])
        self.assertTrue(read(lambda rows: rows[-1].update(dropped="1"))["log_incomplete"])
        self.assertTrue(read(lambda rows: rows[-1].update(zero_failures="1"))["rc_fault"])
        def rename(rows):
            for r in rows:
                if r["reason"]=="DUO_PAD_LOST":
                    r.update(reason="DEADLINE_OR_GAP",ms=str(119500+(r["state"]=="CLOSED")))
        self.assertFalse(read(rename)["rc_fault"])
        def failed(rows):
            rename(rows)
            rows[-1].update(zero_failures="1",reason="END")
        self.assertTrue(read(failed)["rc_fault"])

    def test_report(self):
        rows = exp.join([self.robot], self.observer)
        output = StringIO()
        with redirect_stdout(output):
            exp.report(rows)
        for expected in ("SYNTHETIC", "A 3/5, B 4/5", "+20.0 п. п.", "p95 11200 мс",
                         "AUTO (30 с)", "p95 4500 мс", "TELEOP (120 с)", "BLOCKED D007", "пропусков 1"):
            self.assertIn(expected, output.getvalue())
        self.assertEqual(rows[0]["collected"], 0)
        self.assertEqual(rows[0]["released"], 1)

    def test_demo_cannot_be_reclassified_as_field(self):
        fake = self.edit(self.observer, lambda rows: [r.update(source="FIELD") for r in rows])
        with self.assertRaisesRegex(ValueError,"FIELD"):
            exp.join([self.robot], fake)
        profiles = self.edit(self.robot, lambda rows: [r.update(profile="T5-duo") for r in rows])
        self.assertEqual(len(exp.join([profiles], fake)), 8)
        for flag in ("sim-v1", "T5-duo-synthetic", "test.Simulator"):
            log = self.edit(self.robot, lambda rows: [r.update(profile=flag) for r in rows])
            with self.assertRaisesRegex(ValueError,"FIELD"):
                exp.join([log], fake)

    def test_weighted_denominator(self):
        rows = [{"ok": 1, "n": 1}, {"ok": 2, "n": 9}, {"ok": None, "n": 9}]
        self.assertEqual(exp.fraction(rows, "ok", "n"), (3, 10, 2))
        self.assertIn("30.0%", exp.describe(rows, "ok", "n"))

    def test_wilson(self):
        low, high = exp.wilson(5, 5)
        self.assertAlmostEqual(low, 0.56552, places=4)
        self.assertAlmostEqual(high, 1)
        self.assertIsNone(exp.wilson(0, 0))
        with self.assertRaises(ValueError):
            exp.wilson(6, 5)

    def test_partial_and_missing(self):
        rows = exp.join([self.robot], self.observer)
        self.assertTrue(exp.describe(rows[-1:], "hits", "exits").startswith(exp.EMPTY))
        self.assertTrue(exp.describe(rows[:2], "pickups_ok", "pickup_attempts").startswith(exp.EMPTY))
        self.assertIsNone(exp.percentile([], .5))
        self.assertEqual(exp.percentile([20, 10, 25], .5), 20)
        self.assertEqual(exp.percentile([20, 10, 25], .95), 25)

    def test_comparison_requires_matching_conditions(self):
        trials = exp.join([self.robot], self.observer)[2:6]
        self.assertEqual(len(exp.matched(trials)), 2)
        for key, value in (("phase", "AUTO"), ("profile", "other")):
            with self.subTest(key=key):
                other = [{**trials[0], key: value}, *trials[1:]]
                self.assertEqual(len(exp.matched(other)), 1)
        trials[0]["position"] = "other"
        self.assertEqual(len(exp.matched(trials)), 1)
        trials[2]["hive_nectar"] = None
        self.assertEqual(len(exp.matched(trials)), 0)

    def test_invalid_measurements(self):
        for change in ({"left_tps": "NaN"}, {"voltage": "Infinity"}, {"high": "5"},
                       {"cycle_ms": "-1"}, {"ms": "0"}, {"phase": "TELEOP"},
                       {"profile": "other"}, {"state": ""}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                path = self.edit(self.robot, lambda rows: rows[1].update(change))
                exp.join([path], self.observer)

    def test_duplicate_runs_and_missing_notes(self):
        with self.assertRaises(ValueError):
            exp.join([self.robot, self.robot], self.observer)
        for fn in (lambda rows: rows.pop(), lambda rows: rows.append(rows[0])):
            with self.assertRaises(ValueError):
                exp.join([self.robot], self.edit(self.observer, fn))

    def test_counter_decrease_even_after_gap(self):
        def backwards(rows):
            rows[0]["released"] = "1"
            rows[1]["released"] = ""
            rows[2]["released"] = "0"
        with self.assertRaises(ValueError):
            exp.join([self.edit(self.robot, backwards)], self.observer)

    def test_missing_value_keeps_unknown_measurement(self):
        path = self.edit(self.robot, lambda rows: rows[2].update(released=""))
        row = exp.join([path], self.observer)[0]
        self.assertIsNone(row["released"])
        self.assertTrue(exp.safety([row]).startswith("CHECK"))

    def test_mismatch_preserves_both_sources(self):
        path = self.edit(self.robot, lambda rows: rows[2].update(released="2"))
        row = exp.join([path], self.observer)[0]
        self.assertEqual((row["released"], row["exits"], row["mismatch"]), (2, 1, ["released"]))
        self.assertTrue(exp.safety([row]).startswith("CHECK"))

    def test_any_fault_blocks_even_if_last_frame_clear(self):
        path = self.edit(self.robot, lambda rows: rows[1].update(state="FAULT"))
        row = exp.join([path], self.observer)[0]
        self.assertTrue(exp.safety([row]).startswith("BLOCKED"))
        double = {**row, "rc_fault": False, "exits": 2, "single_feeds": 0}
        self.assertTrue(exp.safety([double]).startswith("BLOCKED"))
        for key in exp.SAFETY:
            with self.subTest(key=key):
                self.assertTrue(exp.safety([{**row, "rc_fault": False, key: 1}]).startswith("BLOCKED"))

    def test_malformed_observation(self):
        for change in ({"hits": "2"}, {"driver": "name"}, {"window_ms": "30001"},
                       {"source": "FIELD"}, {"park": "0"}, {"park_ms": "31000"}, {"critical": "-1"}, {"durations_ms": "12|"},
                       {"full_cycles": "1"}, {"durations_ms": "12"}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                path = self.edit(self.observer, lambda rows: rows[0].update(change))
                exp.join([self.robot], path)

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_actual_recorder_roundtrip(self):
        source = self.folder / "Demo.java"
        source.write_text("""
import java.io.File;
import org.firstinspires.ftc.teamcode.core.*;
import org.firstinspires.ftc.teamcode.scoring.Mechanisms;
class Demo {
    public static void main(String[] args) throws Exception {
        Inputs inputs = new Inputs();
        Mechanisms.Output status = new Mechanisms.Output();
        Recorder log = Recorder.start(new File(args[0]), "D001");
        status.released = 1;
        inputs.sensors.rightTps = -123.5;
        log.record("D001","sim-v1","AUTO",123,19,inputs,new Command(2000),status,"");
        log.close();
        if (!log.await(2500) || log.failed() || log.dropped > 0)
            throw new AssertionError("Recorder did not flush");
    }
}
""", encoding="utf-8")
        java = exp.DATA.parent / "android/TeamCode/src/main/java"
        subprocess.run(["javac", "-encoding", "UTF-8", "--release", "8", "-Xlint:-options",
                        "-sourcepath", java, "-d", self.folder, source], check=True)
        subprocess.run(["java", "-cp", self.folder, "Demo", self.folder], check=True)
        observer = self.edit(self.observer, lambda rows: rows.__delitem__(slice(1, None)))
        row, = exp.join([self.folder / "D001.csv"], observer)
        self.assertEqual((row["released"], row["hits"], row["mismatch"]), (1, 1, []))
        self.assertEqual(float(row["right_tps"]), -123.5)
        self.assertEqual(row["frame_age_ms"], "")

    def test_broken_or_empty_file(self):
        bad = self.folder / "broken.csv"
        for text in ("", "run,profile\n1,1\n", ",".join(exp.ROBOT) + "\n", self.robot.read_text() + 'X,"'):
            bad.write_text(text, encoding="utf-8")
            with self.assertRaises((ValueError, csv.Error)):
                exp.join([bad], self.observer)


if __name__ == "__main__":
    unittest.main()
