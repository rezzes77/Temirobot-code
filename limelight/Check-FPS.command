#!/usr/bin/env python3
"""Mac USB monitor for Limelight 3A. Read-only, slot 9 by default."""
import argparse
import http.client
import json
import math
from pathlib import Path
import re
import statistics
import subprocess
import sys
import time

HOST = '172.29.0.1'


def read(*args):
    return subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                          timeout=1.5, text=True).stdout


def usb():
    devices = read('/usr/sbin/ioreg', '-p', 'IOUSB', '-l', '-w', '0')
    if '"USB Vendor Name" = "Limelight"' not in devices:
        return None
    mapping = read('/usr/sbin/networksetup', '-listnetworkserviceorder')
    ports = re.findall(r'Hardware Port: (?:Raspberry Pi Compute Module[^,]*|[^,]*Limelight[^,]*), Device: (en\d+)', mapping, re.I)
    for name in ports:
        iface = read('/sbin/ifconfig', name)
        addr = re.search(r'inet (172\.29\.0\.\d+) ', iface)
        if not addr or 'status: active' not in iface:
            continue
        if 'interface: '+name+'\n' not in read('/sbin/route', '-n', 'get', HOST):
            continue
        if read('/usr/sbin/ipconfig', 'getoption', name, 'server_identifier').strip() == HOST:
            return addr[1]
    return None


def get(local, path):
    conn = http.client.HTTPConnection(HOST, 5807, timeout=.8, source_address=(local, 0))
    try:
        conn.request('GET', path, headers={'Connection': 'close'})
        reply = conn.getresponse()
        if reply.status != 200:
            raise ValueError('HTTP')
        obj = json.loads(reply.read(750000))
        if not isinstance(obj, dict):
            raise ValueError('JSON')
        return obj
    finally:
        conn.close()


def number(n):
    return (type(n) is int and n.bit_length() < 1024) or (type(n) is float and math.isfinite(n))


def trial(slot):
    return type(slot) is int and 3 <= slot <= 8


def packet(frame, last, slot=9):
    data, ts = frame.get('PythonOut'), frame.get('ts')
    if (type(slot) is not int or (slot not in (0, 9) and not trial(slot))
            or not number(frame.get('pID')) or frame['pID'] != slot
            or not number(ts) or ts <= 0):
        return None
    if not isinstance(data, list) or len(data) not in (8, 32) or not all(map(number, data)):
        return None
    protocol, seq = data[:2]
    if not (1 <= seq <= 1000000 and seq == int(seq)):
        return None
    if last and (ts <= last[0] or not 0 < (seq-last[1]) % 1000000 < 500000):
        return None
    if protocol == 7301 and not trial(slot):
        if any(data[8:]):
            return None
        offset, end = 2, 8
    elif protocol == (7496 if trial(slot) else 7401) and len(data) == 32:
        n, w, h, cal, yaw, pitch = data[2:8]
        if (not number(frame.get('v')) or frame['v'] not in (0, 1)
                or not (0 <= n <= 8 and 80 <= w <= 4096 and 60 <= h <= 4096)
                or any(k != int(k) for k in (n, w, h)) or cal != int(w*3 == h*4)
                or abs(yaw) > 30 or abs(pitch) > 25
                or ((not n or not cal) and (yaw or pitch))):
            return None
        offset, end = 8, 8+3*int(n)
        if any(data[end:]):
            return None
    else:
        return None
    balls = []
    for j in range(offset, end, 3):
        x, y, d = data[j:j+3]
        if protocol == 7301 and x == y == d == 0:
            continue
        if (j != offset+3*len(balls) or (protocol == 7301 and frame.get('v') != 1)
                or not (abs(x) <= 1 and 0 < y <= 1 and 0 < d <= .5)):
            return None
        label = f'X {x:+.2f} Y {y:.2f} D {100*d:.1f}%'
        if protocol in (7401,7496):
            label = f'#{len(balls)+1} {label}'
            if not balls:
                label += f' yaw {yaw:+.2f}° pitch {pitch:+.2f}°' if cal else ' углы недоступны'
        balls.append(label)
    return (ts, int(seq)), balls


def main(argv=()):
    parser = argparse.ArgumentParser(description='Диагностика USB Limelight 3A без переключения пайплайна.')
    slots = parser.add_mutually_exclusive_group()
    slots.add_argument('--slot', type=int, choices=(0, 9),
                       help='Ожидаемый активный слот камеры, по умолчанию 9.')
    slots.add_argument('--trial-slot', type=int, choices=range(3,9),
                       help='Уже выбранный наставником свободный слот для BB9.6D-LAB. Только формат 7496.')
    parser.add_argument('--record', type=Path, metavar='NAME.jsonl',
                        help='Новый файл числовых ответов для тренажёра. Кадры не сохраняются.')
    args = parser.parse_args(argv)
    expected = args.trial_slot if args.trial_slot is not None else (9 if args.slot is None else args.slot)
    if args.record and args.record.suffix.lower() != '.jsonl':
        parser.error('Для журнала укажите новый файл .jsonl')
    print('Limelight 3A · замер за 10 с · опрос 2 раза в секунду · FPS сообщает камера')
    if trial(expected):
        print('BB9.6D-LAB · 7496 · только диагностика. Этот формат не принимается приложением робота.')
    print('Для первой цели положительный yaw означает влево, положительный pitch — вверх.')
    local = usb()
    if not local:
        print('USB Limelight не найден. Подключите камеру без нажатия синей кнопки и дождитесь загрузки.')
        return 2
    if not args.record:
        return observe(local, expected)
    try:
        target = args.record.open('x', encoding='utf-8')
    except OSError:
        print('Не удалось создать журнал. Выберите новое имя в доступной папке.')
        return 5
    with target:
        trace = Trace(target, expected)
        outcome = observe(local, expected, trace)
        trace.write(dict(end='CLOSED' if outcome in (0, 4) else 'INTERRUPTED', samples=trace.total))
    print('Журнал опроса', args.record, '· записей', trace.total)
    return outcome


class Trace:
    """Bounded numerical sample. No operator details, images, IP or other USB inventory."""
    def __init__(self, target, expected):
        self.target = target
        self.total = 0
        self.start = time.monotonic()
        self.first = None
        self.protocol = 7496 if trial(expected) else 7401
        label = 'BB9.6D-LAB' if trial(expected) else 'BB9.5'
        self.write(dict(format='Temirobot '+label+' 1', slot=expected, source='monitor'))

    def write(self, record):
        self.target.write(json.dumps(record, allow_nan=False, separators=(',', ':'))+'\n')
        self.target.flush()

    def add(self, frame, rate):
        self.total += 1
        row = dict(idx=self.total, t=round((time.monotonic()-self.start)*1000),
                   fps=rate if number(rate) and 0 <= rate <= 1000 else None)
        # Keep repeated, invalid and missing packets in the denominator. The offline
        # reader runs independent checks of timing, structure, angles and sequence.
        data = frame.get('PythonOut') if isinstance(frame, dict) else None
        if not isinstance(data, list) or len(data) != 32 or data[0] != self.protocol:
            row['issue'] = 'FORMAT'
        elif (not all(number(v) and abs(v) <= 1000000 for v in data)
              or not all(number(frame.get(k)) and 0 <= frame[k] < 1e13 for k in ('pID','v','ts','cl','tl'))
              or frame['ts'] <= 0 or frame['v'] not in (0, 1)):
            row['issue'] = 'VALUE'
        else:
            if self.first is None:
                self.first = frame['ts']
            row.update(pID=frame['pID'], ts=round(frame['ts']-self.first+1, 6), v=frame['v'],
                       cl=frame['cl'], tl=frame['tl'], PythonOut=data)
        self.write(row)


def observe(local, expected, trace=None):
    rates, delays = [], []
    last, fresh = None, False
    end = time.monotonic()+10
    for i in range(20):
        start = time.monotonic()
        if start >= end:
            break
        if i and i % 5 == 0 and usb() != local:
            print('Связь по USB потеряна.')
            return 2
        status = get(local, '/status')
        if status.get('hwType') != 7:
            print('Модель Limelight 3A не подтверждена.')
            return 2
        slot, fps = status.get('pipelineIndex'), status.get('fps')
        if not number(slot) or slot != expected:
            print('Активный слот', slot if number(slot) else '?', f'· ожидался слот {expected}.')
            return 3
        if number(fps) and fps >= 0:
            rates.append(fps)
        response = get(local, '/results')
        frame = response.get('Results', response)
        if trace is not None:
            trace.add(frame, fps)
        result = packet(frame, last, expected) if isinstance(frame, dict) else None
        fresh = result is not None and last is not None
        message = 'нет нового пакета 7496' if trial(expected) else 'нет нового пакета 7301 или 7401'
        if result:
            protocol = int(frame['PythonOut'][0])
            last, balls = result
            message = 'жду следующий кадр'
            if fresh:
                tl = frame.get('tl')
                if number(tl) and tl >= 0:
                    delays.append(tl)
                message = f'кадр {last[1]} · шаров {len(balls)}  ' + '  '.join(balls)
            if protocol == 7496:
                message = 'LAB · только просмотр · ' + message
            elif protocol == 7401 and frame['v'] == 0:
                message = 'SDK v=0 · только диагностика, движение запрещено · ' + message
        rate = f'{fps:.1f}' if number(fps) and fps >= 0 else '—'
        print(f'Слот {expected} · FPS {rate} · {message}', flush=True)
        time.sleep(max(0, min(start+.5, end)-time.monotonic()))
    if rates:
        print(f'FPS камеры · медиана {statistics.median(rates):.1f} · минимум {min(rates):.1f}')
    else:
        print('Камера не сообщила FPS.')
    if delays:
        print(f'Обработка кадра (tl) · медиана {statistics.median(delays):.2f} мс · максимум {max(delays):.2f} мс')
    if not fresh:
        print(f'Нет свежих данных. Проверьте SnapScript в слоте {expected} и соединение.')
        return 4
    print(f'Пакеты {protocol} обновляются.')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main(sys.argv[1:]))
    except (OSError, subprocess.TimeoutExpired, http.client.HTTPException, ValueError, OverflowError):
        sys.exit('Нет корректного ответа. Проверьте USB и дождитесь загрузки Limelight 3A.')
    except KeyboardInterrupt:
        sys.exit(130)
