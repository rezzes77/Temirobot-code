"""Offline, event-filtered BIOBUZZ strategy report. Python 3.11, standard library only."""
import argparse
import csv
import gzip
import json
import math
import random
from collections import Counter, defaultdict
from dataclasses import dataclass
from itertools import chain
from pathlib import Path
from statistics import fmean, median, pstdev

from prepare import FIELDS, SNAPSHOT, check, sha


@dataclass(frozen=True, slots=True)
class Side:
    event: str
    match: int
    level: str
    series: int
    color: str
    team1: int
    team2: int
    dq: int
    absent: int
    surrogate: int
    off: int
    leave: int
    auto_park: int
    park: int
    at: int
    dt: int
    cell: int
    garden: int
    flowers: str
    flower: int
    minor: int
    major: int
    credit: int
    auto: int
    tele: int
    total: int
    swarm: int
    p1: int
    p2: int

    @property
    def net(self):
        return self.auto + self.tele

    @property
    def tips(self):
        return self.at + self.dt

    @property
    def mobility(self):
        return 3*self.leave.bit_count()+5*(self.auto_park.bit_count()+self.park.bit_count())

    @property
    def bonus(self):
        return self.swarm+self.p1+self.p2

    @property
    def teams(self):
        return self.team1, self.team2

    @property
    def full(self):
        return not (self.dq or self.absent or self.off)


def parse(row):
    check(len(row)==len(FIELDS), 'bad row length')
    return Side(*(v if j in (0,2,4,18) else int(v) for j,v in enumerate(row)))


def load(folder=SNAPSHOT, region=None, event=None, kind=None):
    manifest = json.loads((folder/'source.json').read_text(encoding='utf-8'))
    for name in ('events.csv','scores.csv.gz'):
        check(sha(folder/name)==manifest['sha256'][name], 'data checksum '+name)
    with (folder/'events.csv').open(encoding='utf-8') as f:
        events = {r['event']:r for r in csv.DictReader(f)}
    accepted = {k for k,e in events.items() if (region is None or e['region']==region)
                and (event is None or k==event) and (kind is None or e['type']==kind)}
    counts = Counter()
    matches = []
    last = None
    with gzip.open(folder/'scores.csv.gz','rt',encoding='utf-8') as f:
        reader = csv.reader(f)
        check(next(reader)==FIELDS,'schema')
        for line in reader:
            other = next(reader, None)
            check(other is not None and line[:4]==other[:4] and line[4]=='red'
                  and other[4]=='blue', 'no matched alliance')
            key = (line[0], int(line[1]))
            check(line[0] in events and (last is None or key > last),'duplicate or bad order')
            last = key
            counts[line[0]] += 1
            if line[0] in accepted:
                matches.append((parse(line),parse(other)))
    check(all(counts[k]==int(v['used']) for k,v in events.items())
          and sum(counts.values())==manifest['counts']['matches'],'event counts')
    check(matches,'no matches in this selection')
    return matches, events, manifest


def quantile(data,p):
    if not data or not 0<=p<=1:
        return None
    x = sorted(data)
    i = (len(x)-1)*p
    a = math.floor(i)
    return x[a]+(x[math.ceil(i)]-x[a])*(i-a)


def distribution(values):
    v = list(values)
    if not v:
        return None
    return dict(zip(('p10','p25','p50','p75','p90','p95','mean','sd'),
                    [quantile(v,p) for p in (.1,.25,.5,.75,.90,.95)]+[fmean(v),pstdev(v)]))


def sign(n):
    return (n>0)-(n<0)


def percent(num,den):
    return 100*num/den if den else None


def points(side, opponent):
    if side.level!='Quals':
        raise ValueError('no RP in playoffs')
    return side.bonus + (3 if side.total>opponent.total else int(side.total==opponent.total))


def rankings(matches):
    """Eligibility and all Table 13-1 deterministic keys. No attempt at the random sort."""
    totals = defaultdict(lambda:[0]*5)
    for r,b in matches:
        if r.level!='Quals':
            continue
        for side, other in ((r,b),(b,r)):
            for bit,team in zip((1,2),side.teams):
                if side.surrogate & bit:
                    continue
                state = totals[side.event,team]
                state[0] += 1
                if side.dq & bit:
                    continue
                for j,score in enumerate([points(side,other),side.net,side.tips,side.auto],1):
                    state[j] += score
    return {k:(n,*(x/n for x in v)) for k,(n,*v) in totals.items() if n}


def pairs(matches):
    """Strength selected using qualifications only. Never condition on a playoff win."""
    ranks = rankings(matches)
    results, strength = defaultdict(list), {}
    for r,b in matches:
        if r.level=='Quals' or not (r.full and b.full):
            continue
        for side in (r,b):
            key = side.event,*sorted(side.teams)
            prior = [ranks.get((side.event,t)) for t in side.teams]
            if any(s is None or s[0]<3 for s in prior):
                continue
            strength[key] = fmean(s[2] for s in prior)
            results[key].append(side.net)
    cutoff = quantile(list(strength.values()),.75)
    report = {}
    for name, upper in [('top',True),('other',False)]:
        sample = [scores for k,scores in results.items() if (strength[k]>=cutoff)==upper]
        enough = [v for v in sample if len(v)>=3]
        report[name] = dict(pairs=len(sample), three=len(enough), games=sum(map(len,enough)),
                            priorThreshold=cutoff, sampleMedian=median([median(v) for v in enough]) if enough else None,
                            sampleMAD=median([median([abs(x-median(v)) for x in v]) for v in enough]) if enough else None,
                            sampleRange=median([max(v)-min(v) for v in enough]) if enough else None)
    return report


def clustered_mean(matches, seed=262612, reps=1000):
    totals = defaultdict(lambda:[0,0])
    for r,b in matches:
        v = totals[r.event]
        v[0] += r.net+b.net
        v[1] += 2
    blocks = list(totals.values())
    if len(blocks)<2:
        return None
    rng = random.Random(seed)
    res = []
    for _ in range(reps):
        score = count = 0
        for v,n in rng.choices(blocks, k=len(blocks)):
            score += v
            count += n
        res.append(score/count)
    return [quantile(res,.025),quantile(res,.975)]


def summary(matches, qualifying):
    if not matches:
        return None
    sides = list(chain.from_iterable(matches))
    # Score distributions describe records, without pretending a numeric result overrides playoff DQ.
    clean = [(r,b) for r,b in matches if r.full and b.full]
    comparable = list(chain.from_iterable(clean))
    n = len(sides)
    totals = sum(s.net for s in sides)
    histogram = [0]*13
    for s in sides:
        histogram[min(12, s.total//25)] += 1
    leaders = [sign(r.auto-b.auto)*sign(r.total-b.total) for r,b in clean if r.auto!=b.auto]
    def changed(f):
        return sum(sign(f(r)-f(b))!=sign(r.total-b.total) for r,b in clean)
    park_groups = []
    for k in range(3):
        group = [s for s in sides if s.park.bit_count()==k]
        park_groups.append({'parked':k, 'n':len(group), 'net':fmean(s.net for s in group) if group else None,
                            'swarm':percent(sum(s.swarm for s in group),len(group)) if qualifying else None})
    components = dict(leave=sum(3*s.leave.bit_count() for s in sides), autoPark=sum(5*s.auto_park.bit_count() for s in sides),
                      autoHive=sum(20*s.at for s in sides), teleHive=sum(20*s.dt for s in sides),
                      cell=sum(2*s.cell for s in sides), garden=sum(s.garden for s in sides),
                      flower=sum(s.flower for s in sides), park=sum(5*s.park.bit_count() for s in sides))
    check(sum(components.values())==totals,'score decomposition')
    rp = {}
    if qualifying:
        with_bonus = [points(s,other) for r,b in matches for s,other in ((r,b),(b,r))]
        rp = dict(mean=fmean(with_bonus), counts=[with_bonus.count(i) for i in range(7)],
                  swarm=percent(sum(s.swarm for s in sides),n), first=percent(sum(s.p1 for s in sides),n),
                  second=percent(sum(s.p2 for s in sides),n),
                  parkEssential=sum(s.swarm and s.mobility-5*s.park.bit_count()<16 for s in sides),
                  parkExtra=sum(not s.swarm and s.park.bit_count()<2 and s.mobility+5>=16 for s in sides))
    counts = Counter(s.event for s in sides)
    return dict(matches=len(matches), events=len(counts), alliances=n, clean=len(clean),
                total=distribution(s.total for s in sides), net=distribution(s.net for s in sides),
                fullNet=distribution(s.net for s in comparable),
                auto=distribution(s.auto for s in sides), tele=distribution(s.tele for s in sides),
                tips=distribution(s.tips for s in sides), autoShare=percent(sum(s.auto for s in sides),totals),
                teleShare=percent(sum(s.tele for s in sides),totals), components={k:v/n for k,v in components.items()},
                histogram=histogram, rp=rp, autoLead=percent(leaders.count(1),len(leaders)), leads=len(leaders),
                flower=percent(sum(s.flower>0 for s in sides),n), parked=park_groups,
                leaveBoth=percent(sum(s.leave==3 for s in sides),n), autoParkBoth=percent(sum(s.auto_park==3 for s in sides),n),
                parkBoth=percent(sum(s.park==3 for s in sides),n),
                hadFoul=percent(sum(s.minor+s.major>0 for s in sides),n), minor=sum(s.minor for s in sides),
                major=sum(s.major for s in sides), credit=fmean(s.credit for s in sides),
                resultWithNoFouls=changed(lambda s:s.net),
                resultWithNoFinalPark=changed(lambda s:s.total-5*s.park.bit_count()),
                within5=sum(abs(r.total-b.total)<=5 for r,b in clean),
                tied=sum(r.total==b.total for r,b in clean),
                dqSides=sum(bool(s.dq) for s in sides), offSides=sum(bool(s.off) for s in sides))


def rounded(v):
    if isinstance(v,dict):
        return {k:rounded(x) for k,x in v.items()}
    if isinstance(v,list):
        return [rounded(x) for x in v]
    return round(v,3) if isinstance(v,float) else v


def study(matches, intervals=False):
    q = [m for m in matches if m[0].level=='Quals']
    po = [m for m in matches if m[0].level!='Quals']
    teams = rankings(q)
    result = {'games':len(matches), 'qual':summary(q,True), 'playoff':summary(po,False),
              'pairStability':pairs(matches), 'ranking':distribution(r[1] for r in teams.values()),
              'teamEvents':len(teams)}
    if intervals:
        result['qualCI'] = clustered_mean(q)
        result['playoffCI'] = clustered_mean(po)
    return rounded(result)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--data',type=Path,default=SNAPSHOT)
    p.add_argument('--region')
    p.add_argument('--event')
    p.add_argument('--type')
    p.add_argument('--out',type=Path)
    p.add_argument('--rankings',type=Path)
    p.add_argument('--intervals',action='store_true')
    args = p.parse_args()
    matches,_,source = load(args.data,args.region,args.event,args.type)
    result = study(matches,args.intervals)
    result['through'] = source['through']
    text = json.dumps(result,allow_nan=False,indent=2)+'\n'
    if args.out is None:
        print(text,end='')
    else:
        args.out.write_text(text,encoding='utf-8')
    if args.rankings:
        with args.rankings.open('w',newline='',encoding='utf-8') as f:
            w = csv.writer(f,lineterminator='\n')
            w.writerow(['event','team','matches','RS','meanNet','meanTips','meanAuto'])
            for (event,team), values in sorted(rankings(matches).items(),key=lambda row:
                    (row[0][0], *(-v for v in row[1][1:]), row[0][1])):
                w.writerow([event,team,*values])


if __name__=='__main__':
    main()
