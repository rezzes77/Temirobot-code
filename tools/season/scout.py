"""Local FTC BIOBUZZ pair review. Only team numbers and published score facts.

One compressed block per event so a phone or laptop never needs to materialize
the full season. Never infer an individual TIP, scored object or foul from a pair.
"""
import argparse
from base64 import b64decode, b64encode
import csv
import gzip
from itertools import groupby
import json
from statistics import median

from analyze import parse
from prepare import ROOT, FIELDS, check, sha

PATH = ROOT/'sim'/'scout-data.js'
PREFIX = 'window.TEMIROBOT_SCOUT='


def archive():
    seen=set()
    for folder in ('season','nonadvancement'):
        src=ROOT/'data'/folder
        manifest=json.loads((src/'source.json').read_text(encoding='utf-8'))
        for name in ('events.csv','scores.csv.gz'):
            check(sha(src/name)==manifest['sha256'][name],'changed source '+name)
        with (src/'events.csv').open('r',encoding='utf-8') as f:
            events={r['event']:r for r in csv.DictReader(f)}
        count=0
        with gzip.open(src/'scores.csv.gz','rt',encoding='ascii') as f:
            reader=csv.reader(f)
            check(next(reader)==FIELDS,'schema')
            for code,rows in groupby(reader,lambda a:a[0]):
                check(code not in seen,'duplicate event')
                seen.add(code)
                event=events.pop(code)
                pairs=[]
                for line in rows:
                    blue=next(rows,None)
                    check(blue and line[:4]==blue[:4] and line[4]=='red' and blue[4]=='blue'
                          and line[18]==blue[18],'unpaired scores')
                    a,b=parse(line),parse(blue)
                    check(len(set((*a.teams,*b.teams)))==4 and
                          (not pairs or pairs[-1][0].match<a.match),'stations or match order')
                    pairs.append((a,b))
                check(len(pairs)==int(event['used']),'count '+code)
                count+=len(pairs)
                yield event,pairs
        check(not any(int(v['used']) for v in events.values()),'missing games')
        check(count==manifest['counts']['matches'],'game count')


def stage(pair):
    return 'Q' if pair[0].level=='Quals' else 'P'


def clean(pair):
    """Both alliances have complete rosters, without exceptions or extra appearances."""
    return all(x.full and not x.surrogate for x in pair)


def per_team(pairs,team,kind):
    all_entries=[]
    for pair in pairs:
        if stage(pair)!=kind:
            continue
        for s in pair:
            if team in s.teams:
                all_entries.append((s,s.teams.index(team),clean(pair)))
    usable=[(s,slot) for s,slot,ok in all_entries if ok]
    n=len(usable)
    def typical(fn):
        return median(fn(s) for s,slot in usable) if n else None
    def successes(attribute):
        return sum(bool(getattr(s,attribute)&(1<<slot)) for s,slot in usable)
    return dict(number=team,all=len(all_entries),used=n,
                partners=len({s.teams[slot^1] for s,slot in usable}),
                leave=successes('leave'),autoPark=successes('auto_park'),telePark=successes('park'),
                net=typical(lambda x:x.net),auto=typical(lambda x:x.auto),tele=typical(lambda x:x.tele),
                tips=typical(lambda x:x.tips),penalties=sum(bool(s.minor or s.major) for s,j in usable),
                swarm=sum(s.swarm for s,j in usable) if kind=='Q' else None,
                pivotal=sum(bool(s.park&(1<<j)) and s.swarm and s.mobility-5<16
                            for s,j in usable) if kind=='Q' else None)


def pack(pair):
    red,blue=pair
    def side(s):
        return [*s.teams,s.dq,s.absent,s.surrogate,s.off,s.leave,s.auto_park,s.park,s.at,s.dt,s.cell,
                s.garden,s.flower,s.minor,s.major,s.credit,s.auto,s.tele,s.total,s.swarm,s.p1,s.p2]
    return [red.match,red.level,red.series,red.flowers,side(red),side(blue)]


def roster(pairs):
    return sorted({team for pair in pairs for side in pair for team in side.teams})


def compact(data):
    return json.dumps(data,separators=(',',':'),ensure_ascii=True,allow_nan=False)


def bundle(write):
    index={}
    if not write:
        text=PATH.read_text(encoding='ascii')
        check(text.startswith(PREFIX) and text.endswith(';\n'),'invalid asset')
        prior=json.loads(text[len(PREFIX):-2])
    matches,filtered,numbers,stations,odd=0,0,set(),0,0
    for item,pairs in archive():
        code=item['event']
        teams=roster(pairs)
        numbers.update(teams)
        meta=[item['region'],item['end'],item['type'],teams,len(pairs)]
        raw=compact([pack(pair) for pair in pairs]).encode('ascii')
        if write:
            zipped=bytearray(gzip.compress(raw,compresslevel=7,mtime=0))
            zipped[9]=255
            index[code]=meta+[b64encode(zipped).decode('ascii')]
        else:
            data=prior.pop(code)
            check(data[:-1]==meta and gzip.decompress(b64decode(data[-1]))==raw,'stale event '+code)
        filtered+=sum(not clean(pair) for pair in pairs)
        for pair in pairs:
            for s in pair:
                odd+=((s.off|s.absent)&(s.leave|s.auto_park|s.park)).bit_count()
        matches+=len(pairs)
        stations+=len(teams)
    if write:
        PATH.write_text(PREFIX+compact(index)+';\n',encoding='ascii')
    else:
        check(not prior,'extra event')
    print('Scout index PASS matches',matches,'excluded from comparisons',filtered,
          'team numbers',len(numbers),'event entries',stations,'inconsistent stations',odd,'asset bytes',PATH.stat().st_size)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    mode=parser.add_mutually_exclusive_group()
    mode.add_argument('--check',action='store_true')
    mode.add_argument('--write',action='store_true')
    mode.add_argument('--oracle',action='store_true')
    parser.add_argument('--event',help='например KZAKQ1')
    parser.add_argument('--team',type=int,help='номер из протокола')
    parser.add_argument('--stage',choices=['Q','P'],default='Q')
    parser.add_argument('--extra',action='store_true',help='отдельно события NonAdvancement')
    args=parser.parse_args()
    if args.write or args.check:
        bundle(args.write)
        return
    if not args.oracle and args.team is None and args.event is None:
        parser.error('Укажите --event или --team')
    found=0
    for item,pairs in archive():
        if not args.oracle and ((item['type']=='NonAdvancement')!=args.extra
                or args.event and item['event']!=args.event.upper()):
            continue
        teams=roster(pairs)
        if args.team is not None:
            if args.team not in teams:
                continue
            teams=[args.team]
        for key in (('Q','P') if args.oracle else (args.stage,)):
            records=[per_team(pairs,n,key) for n in teams]
            out=dict(event=item['event'],date=item['end'],kind=item['type'],stage=key,teams=records)
            print(compact(out))
            found+=1
    if not found:
        parser.error('Нет такого номера или события в выбранной части архива')


if __name__=='__main__':
    main()
