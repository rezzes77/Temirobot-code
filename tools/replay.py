"""Read-only playback of sparse RC events. Does not reconstruct unrecorded control inputs."""
import argparse
from experiments import records, read_robot, ROBOT


def timeline(path, selected=None):
    runs=read_robot([path])
    if selected is not None and selected not in runs:
        raise ValueError("Нет такого запуска")
    last={}
    for r in records(path,ROBOT):
        key=r["run"]
        if selected is not None and key!=selected:
            continue
        fields=[r[k] or "?" for k in ("low","high","collected","released")]
        state=(r["state"],r["reason"],*fields)
        if last.get(key)==state:
            continue
        last[key]=state
        yield (f'{key} {r["phase"]} {int(r["ms"]):6d} ms {state[0]} {state[1] or "-"} '
               f'контроль {fields[0]}..{fields[1]} вход {fields[2]} выход {fields[3]}')


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file")
    parser.add_argument("--run")
    args=parser.parse_args()
    for line in timeline(args.file,args.run):
        print(line)
