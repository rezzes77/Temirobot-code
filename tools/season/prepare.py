"""Extract anonymous score facts (public team numbers only) for offline analysis.
Input is the cache made by download.py. Reject a whole match if either side fails.
"""
import argparse
import csv
import gzip
import hashlib
import io
import json
import re
from collections import Counter
from pathlib import Path

from download import SEASON, TYPES

ROOT = Path(__file__).resolve().parents[2]
SNAPSHOT = ROOT / 'data' / 'season'
FIELDS = ('event id level series color team1 team2 dq absent surrogate off '
          'leave autoPark park autoTips tipsTele cell garden flowers flowerPoints '
          'minor major credit auto tele total swarm p1 p2').split()
FLOWERS = ('redAllianceFlowerState', 'blueAllianceFlowerState',
           'scoringFlowerState', 'audienceFlowerState')
PIECES = {'RedNectar': 'R', 'BlueNectar': 'B', 'Pollen': 'P'}
LOCAL = ('KZAKQ1_2026_47_matches.csv', 'KZSEQ1_2026_26_matches.csv')


def check(valid, why):
    if not valid:
        raise ValueError(why)


def number(x):
    check(type(x) is int and 0 <= x < 10_000_000, 'invalid number')
    return x


def bit(x):
    check(type(x) is bool, 'invalid flag')
    return int(x)


def mask(values, weight, label):
    check(all(number(v) in (0, weight) for v in values), label)
    return int(bool(values[0])) + 2*int(bool(values[1]))


def flower_score(stacks, own, reverse=False):
    points = 0
    for stack in stacks.split('/'):
        colors = stack.replace('P', '')
        if colors:
            if reverse:
                colors = colors[::-1]
            points += 5*(colors[0] == own) + 2*len(stack)*(colors[-1] == own)
    return points


def project(match, code):
    key = number(match['id'])
    level = match['tournamentLevel']
    series = number(match['series'])
    check(level in ('Quals', 'DoubleElim', 'Finals'), 'unexpected level')
    check((level == 'Quals' and series == 0 and key > 0)
          or (level != 'Quals' and 0 < key - 20_000 - 1000*series < 1000), 'series')
    scores = match['scores']
    for part in (match, scores, scores['red'], scores['blue'], *match['teams']):
        check(part['eventCode'] == code and part.get('eventSeason', part.get('season')) == SEASON
              and part.get('matchId', key) == key, 'mismatched keys')
    check(len(match['teams']) == 4 and len({t['teamNumber'] for t in match['teams']}) == 4,
          'roster size or duplicate')
    check(all(scores['red'][k] == scores['blue'][k] for k in FLOWERS), 'flower mismatch')
    stacks = '/'.join(''.join(PIECES[v] for v in scores['red'][k]) for k in FLOWERS)
    check(stacks.count('R') <= 8 and stacks.count('B') <= 8 and stacks.count('P') <= 40,
          'flower stock')
    rows = []
    for color, other in [('red', 'blue'), ('blue', 'red')]:
        s, opp = scores[color], scores[other]
        check(s['alliance'].lower() == color, 'wrong color')
        pair = sorted((t for t in match['teams'] if t['alliance'].lower() == color), key=lambda t:t['station'])
        check([t['station'] for t in pair] == ['One', 'Two'], 'invalid stations')
        flags = [bit(pair[0][k]) + 2*bit(pair[1][k]) for k in ['dq','noShow','surrogate','onField']]
        leave = mask([s['autoLeave1'], s['autoLeave2']], 3, 'leave')
        pa = mask([s['autoParkPoints1'], s['autoParkPoints2']], 5, 'auto park')
        pt = mask([s['dcParkPoints1'], s['dcParkPoints2']], 5, 'park')
        move = 3*leave.bit_count() + 5*pa.bit_count()
        mobility = move + 5*pt.bit_count()
        a, t = number(s['autoHiveTips']), number(s['dcHiveTips'])
        c, g = number(s['dcHivePollenNectar']), number(s['dcGardenPollenNectar'])
        f = number(s['dcFlowerPoints'])
        mi, ma = number(s['minorsCommitted']), number(s['majorsCommitted'])
        cr = number(s['penaltyPointsByOpp'])
        auto, tele, total = number(s['autoPoints']), number(s['dcPoints']), number(s['totalPoints'])
        check(a+t <= 2000 and c+g <= 56, 'invalid stock or tips')
        check((s['autoLeavePoints'], s['autoParkPoints'], s['dcParkPoints']) ==
              (3*leave.bit_count(), 5*pa.bit_count(), 5*pt.bit_count()), 'mobility')
        check((s['tips'], s['autoHivePoints'], s['dcHivePoints'], s['dcGardenPoints'])
              == (a+t, 20*a, 20*t+2*c, g), 'component')
        check(5*mi+20*ma == s['penaltyPointsCommitted'] == opp['penaltyPointsByOpp']
              and mi == opp['minorsByOpp'] and ma == opp['majorsByOpp'], 'penalties')
        check(auto == move+20*a and tele == 5*pt.bit_count()+20*t+2*c+g+f
              and auto+tele == s['totalPointsNp'] and total == auto+tele+cr, 'score')
        bonus = tuple(bit(s[k]) for k in ('swarmRp','pollinator1Rp','pollinator2Rp'))
        check(bonus == (mobility >= 16, a+t >= 4, a+t >= 7), 'bonus flags')
        row = [code, key, level, series, color, *(number(t['teamNumber']) for t in pair),
               *flags[:3], 3-flags[3], leave, pa, pt, a, t, c, g, stacks, f,
               mi, ma, cr, auto, tele, total, *bonus]
        check(len(row) == len(FIELDS), 'columns')
        rows.append(row)
    # Preserve raw lists. Do not select an order per match by fitting to the reported score.
    same = all(flower_score(stacks, k, True) == flower_score(stacks, k)
               for k in 'RB')
    check(all(flower_score(stacks, k) == row[19] for k,row in zip('RB', rows)), 'flower score')
    check(len(stacks)-3+sum(r[16]+r[17] for r in rows) <= 56, 'combined stock')
    return rows, 'either' if same else 'forward'


def crosscheck(rows, names=LOCAL):
    source = {}
    for row in rows:
        code, key, level, series, color = row[:5]
        label = 'Q'+str(key) if level == 'Quals' else 'P'+str(series)
        if level != 'Quals' and key-20000-series*1000 != 1:
            continue
        leave, ap, park, at, tt, cell, garden, _, flower = row[11:20]
        source[code, label, color] = (3*leave.bit_count(), 5*ap.bit_count(), 20*at,
            20*tt+2*cell, flower, garden, 5*park.bit_count(), row[22], row[25], at, tt)
    result = {}
    for name in names:
        code = name.split('_')[0]
        with (ROOT/'data'/name).open(encoding='utf-8-sig', newline='') as f:
            local = list(csv.reader(f))[1:]
        if not any(r[0]==code for r in rows):
            result[code] = {'missing':len(local)}
            continue
        mismatch = [l[:2] for l in local if source.get((code,*l[:2])) != tuple(map(int,l[3:14]))]
        result[code] = {'compared':len(local), 'columns':11, 'mismatch':mismatch}
    return result


def read_json(file):
    with gzip.open(file,'rt',encoding='utf-8') as f:
        return json.load(f)


def sha(file):
    with file.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def build(cache, out, through, supplement=False):
    catalog = read_json(cache / 'index.json.gz')
    stats = Counter()
    metadata, issues, seen, rows = [], [], set(), []
    selected = ('NonAdvancement',) if supplement else TYPES
    for e in sorted(catalog, key=lambda v: v['code']):
        if not (e['type'] in selected and e['end'] <= through and e['season'] == SEASON
                and not e['modifiedRules'] and e['published']):
            stats['excluded_events'] += 1
            continue
        code = e['code']
        check(re.fullmatch('[A-Za-z0-9_-]{1,30}',code) and code not in seen, 'bad event key')
        seen.add(code)
        file = cache / (code+'.json.gz')
        if not file.is_file():
            issues.append([code, '-', 'event not cached'])
            stats['missing_events'] += 1
            continue
        matches = read_json(file)
        ids = Counter(r['id'] for r in matches)
        before = len(rows)
        stats['cached_events'] += 1
        for m in sorted(matches, key=lambda r:r['id']):
            key = m['id']
            stats['scheduled'] += 1
            if not m['hasBeenPlayed'] or not m['scores']:
                stats['unplayed_or_unscored'] += 1
                issues.append([code, key, 'unplayed or missing scores'])
                continue
            try:
                check(ids[key]==1, 'duplicate')
                parts, orientation = project(m,code)
            except (ValueError, KeyError, TypeError, AttributeError) as error:
                stats['invalid'] += 1
                issues.append([code,key,str(error)[:70]])
                continue
            rows.extend(parts)
            stats['stack_'+orientation] += 1
            stats['matches'] += 1
        n = (len(rows)-before)//2
        if n:
            stats['used_events'] += 1
        metadata.append((code,e['regionCode'],e['type'],e['end'],n,len(matches)))
    check(rows, 'empty selection')
    out.mkdir(parents=True,exist_ok=True)
    path = out/'scores.csv.gz'
    with path.open('wb') as dest, gzip.GzipFile(fileobj=dest, filename='', mode='wb', mtime=0) as gz:
        with io.TextIOWrapper(gz,encoding='utf-8',newline='') as stream:
            writer = csv.writer(stream,lineterminator='\n')
            writer.writerow(FIELDS)
            writer.writerows(rows)
    with (out/'events.csv').open('w',encoding='utf-8',newline='') as stream:
        writer = csv.writer(stream,lineterminator='\n')
        writer.writerow(['event','region','type','end','used','scheduled'])
        writer.writerows(metadata)
    manifest = {'season':SEASON, 'through':through, 'source':'https://api.ftcscout.org/rest/v1/events/',
                'catalog':len(catalog), 'counts':dict(stats), 'issues':issues,
                'event_types':selected, 'checks':{} if supplement else crosscheck(rows),
                'sha256':{f.name:sha(f) for f in (path,out/'events.csv')}}
    (out/'source.json').write_text(json.dumps(manifest,indent=2,sort_keys=True)+'\n',encoding='utf-8')
    print(stats,manifest['checks'], 'bytes',path.stat().st_size)
    return manifest


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('cache', type=Path)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--through', default='2026-12-26')
    parser.add_argument('--supplement', action='store_true')
    args = parser.parse_args()
    build(args.cache, args.out, args.through, args.supplement)
