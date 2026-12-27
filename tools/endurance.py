"""Independent checks of the 54-column SDK recordings. Host fixtures only."""
from experiments import HEALTH, read_robot, records, require


def verify(folder, profiles=False):
    if profiles:
        for name in ("PracticeDrive", "PracticeManual"):
            require(not (folder/name/"temirobot").exists(), name+" unexpected log")
    cases=[("Driver", "TELEOP")] if profiles else [("MatchAuto", "AUTO"), ("PracticeDuo", "TELEOP")]
    for mode, phase in cases:
        paths = list((folder/mode/"temirobot").glob("*.csv"))
        require(len(paths)==1, f"missing {mode} recording")
        runs = read_robot(paths)
        require(len(runs)==1, f"incomplete {mode} recording")
        final = next(iter(runs.values()))
        require(final["phase"]==phase and not final["log_incomplete"] and
                not final["nonzero"] and final["zero_failures"]=="0", mode+" did not close")
        rows = list(records(paths[0], HEALTH))
        for row in rows:
            require(row["gate_cmd"]=="" and float(row["cmd_intake"])==0
                    and row["roller_unit"]=="off" and row["pickup_requests"]==row["feed_requests"]=="0",
                    "unrequested mechanism in "+mode)
            require(not row["collected"] and not row["released"], "camera counted an element")
        if mode in ("MatchAuto","Driver"):
            reason="HOLD" if phase=="AUTO" else "DRIVE_PROFILE"
            require(rows[0]["reason"]==reason and all(row["armed"]=="0" and
                    all(float(row["cmd_"+k])==0 for k in ("fl","fr","bl","br")) for row in rows)
                    and not final["rc_fault"] and final["ms"]<1000, "unconfirmed profile")
            print("Endurance CSV",mode,"PASS",len(rows),"rows, immediate",reason)
            continue
        stats = final["snapshot"]
        # An SDK write at the cutoff may be interrupted by the final clock check itself.
        require(119_500<=final["ms"]<120_000 and
                final["reason"] in {"DEADLINE_OR_GAP","STALE_OR_STOP","STOP_AFTER_WRITE"},
                "unexpected shutdown "+final["reason"]+" at "+str(final["ms"]))
        require(stats["gaps"]==0 and stats["loops"]>0 and stats["new_frames"]>0
                and stats["interruptions"]>=3 and stats["rejects"]>0 and stats["repeats"]>0, str(stats))
        for begin, issue in [(15000,"USB"), (50000,"STALE"), (90000,"SLOT")]:
            fault = [r for r in rows if 900<=int(r["ms"])-begin<3000]
            ok = [r for r in rows if 4000<=int(r["ms"])-begin<5500]
            require(fault and all(r["cam"]==issue and not any(r[k] for k in
                    ("seen","frame_age_ms","target","u","v","q","left_deg","tags","cluster")) for r in fault),
                    "expired target after "+issue)
            require(ok and any(r["target"]=="POLLEN" for r in ok), "no recovery from "+issue)
            require(all([float(r["cmd_"+k]) for k in ("fl","fr","bl","br")]==[1,-1,1,-1]
                        for r in fault+ok), "camera modified manual command")
        peak = max(int(r["heap_kib"]) for r in rows if r["heap_kib"])
        print("Endurance CSV TELEOP PASS",len(rows),"rows, last=",final["reason"],
              "peak_sample_KiB=",peak,"summary=",stats)
