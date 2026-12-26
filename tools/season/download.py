"""One public, cached request per event. No tokens, no HTML, no telemetry uploads."""
import argparse
import gzip
import json
import re
import shutil
import subprocess
import time
from pathlib import Path

BASE = 'https://api.ftcscout.org/rest/v1/events/'
CLIENT = 'Temirobot-NEXT-FTC-training/1.0 (+https://github.com/rezzes77/Temirobot-code)'
TYPES = ('Qualifier', 'LeagueTournament', 'Championship', 'LeagueMeet')
SEASON = 2026
LIMIT = 12_000_000


class DownloadError(Exception):
    pass


def load(cache, key, path, online):
    dst = cache / (key + '.json.gz')
    if dst.exists():
        with gzip.open(dst, 'rt') as f:
            return json.load(f)
    if not online:
        raise DownloadError('not cached')
    if shutil.disk_usage(cache).free < 4*2**30:
        raise SystemExit('Stopped before downloading. Less than 4 GiB available.')
    time.sleep(1.5)
    proc = subprocess.run(['curl', '-sS', '--compressed', '--proto', '=https', '--max-time', '42',
                           '--connect-timeout', '12', '--max-filesize', str(LIMIT), '-A', CLIENT,
                           '--write-out', '\\n%{http_code}', BASE + path], capture_output=True)
    if proc.returncode:
        raise DownloadError('curl %d' % proc.returncode)
    body, _, status = proc.stdout.rpartition(b'\n')
    if status in (b'429', b'403', b'401'):
        raise SystemExit('Stop at HTTP ' + status.decode() + '. Check service policy before resuming.')
    if status != b'200' or len(body) > LIMIT:
        raise DownloadError(str(status))
    try:
        data = json.loads(body)
    except ValueError as exc:
        raise DownloadError('non JSON response') from exc
    if not isinstance(data, list):
        raise DownloadError('not an array')
    tmp = dst.with_suffix('.tmp')
    with gzip.open(tmp, 'wb', compresslevel=3) as f:
        f.write(body)
    tmp.replace(dst)
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('cache', type=Path)
    parser.add_argument('--online', action='store_true')
    parser.add_argument('--through', default='2026-12-26')
    parser.add_argument('--supplement', action='store_true',
                        help='Select only published NonAdvancement events for a separate sensitivity check.')
    parser.add_argument('--limit', type=int)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    events = load(args.cache, 'index', 'search/2026?hasMatches=true&limit=2000', args.online)
    types = ('NonAdvancement',) if args.supplement else TYPES
    def order(e):
        return (e['regionCode'] not in ('KZ','KG','UZ'),
                types.index(e['type']), e['end'], e['code'])
    chosen = sorted((e for e in events if e['end']<=args.through and e['season']==SEASON
                     and e['type'] in types and not e['modifiedRules'] and e['published']), key=order)
    print('Selected',len(chosen),'of',len(events),flush=True)
    n = bad = consecutive = 0
    for i, e in enumerate(chosen[:args.limit]):
        code = e['code']
        if not re.fullmatch('[A-Za-z0-9_-]{1,30}',code):
            raise SystemExit('Unrecognized event code')
        try:
            rows = load(args.cache, code, f'2026/{code}/matches', args.online)
            if any(r['eventCode']!=code or r['eventSeason']!=SEASON for r in rows):
                raise DownloadError('mismatched event')
            n += sum(bool(r['hasBeenPlayed'] and r['scores']) for r in rows)
            consecutive = 0
        except DownloadError as exc:
            bad += 1
            consecutive += 1
            print(code, exc, flush=True)
            if args.online and consecutive >= 5:
                raise SystemExit('Stopped after 5 missing events')
        if (i+1)%20 == 0 or i < 10:
            print(i+1,code,n,'played with scores',bad,'missing events',flush=True)
    print('Matches with score records:',n,'missing events:',bad)


if __name__ == '__main__':
    main()
