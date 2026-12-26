#!/usr/bin/env python3
"""Mac USB monitor for Limelight 3A. Read-only. Run with Python 3."""
import http.client
import json
import math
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
    return type(n) in (int, float) and math.isfinite(n)


def packet(frame, last):
    data, ts = frame.get('PythonOut'), frame.get('ts')
    if frame.get('pID') != 9 or not number(ts) or ts <= 0:
        return None
    if (not isinstance(data, list) or len(data) not in (8, 32) or any(data[8:])
            or not all(map(number, data)) or data[0] != 7301):
        return None
    seq = data[1]
    if not (1 <= seq <= 1000000 and seq == int(seq)):
        return None
    if last and (ts <= last[0] or not 0 < (seq-last[1]) % 1000000 < 500000):
        return None
    balls = []
    for j in (2, 5):
        x, y, d = data[j:j+3]
        if x == y == d == 0:
            continue
        if (j != 2+3*len(balls) or frame.get('v') != 1
                or not (abs(x) <= 1 and 0 < y <= 1 and 0 < d <= .5)):
            return None
        balls.append(f'X {x:+.2f} Y {y:.2f} D {100*d:.1f}%')
    return (ts, int(seq)), balls


def main():
    print('Limelight 3A · замер за 10 с · опрос 2 раза в секунду · FPS сообщает камера')
    local = usb()
    if not local:
        print('USB Limelight не найден. Подключите камеру без нажатия синей кнопки и дождитесь загрузки.')
        return 2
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
        if slot != 9:
            print('Активный слот', slot if number(slot) else '?', '· выберите пайплайн 9 и повторите проверку.')
            return 3
        if number(fps) and fps >= 0:
            rates.append(fps)
        response = get(local, '/results')
        frame = response.get('Results', response)
        result = packet(frame, last) if isinstance(frame, dict) else None
        fresh = result is not None and last is not None
        message = 'нет нового пакета 7301'
        if result:
            last, balls = result
            message = 'жду следующий кадр'
            if fresh:
                tl = frame.get('tl')
                if number(tl) and tl >= 0:
                    delays.append(tl)
                message = f'кадр {last[1]} · шаров {len(balls)}  ' + '  '.join(balls)
        rate = f'{fps:.1f}' if number(fps) and fps >= 0 else '—'
        print(f'Слот 9 · FPS {rate} · {message}', flush=True)
        time.sleep(max(0, min(start+.5, end)-time.monotonic()))
    if rates:
        print(f'FPS камеры · медиана {statistics.median(rates):.1f} · минимум {min(rates):.1f}')
    else:
        print('Камера не сообщила FPS.')
    if delays:
        print(f'Обработка кадра (tl) · медиана {statistics.median(delays):.2f} мс · максимум {max(delays):.2f} мс')
    if not fresh:
        print('Обновление 7301 не подтверждено. Проверьте SnapScript в слоте 9 и соединение.')
        return 4
    print('Пакеты 7301 обновляются.')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (OSError, subprocess.TimeoutExpired, http.client.HTTPException, ValueError, OverflowError):
        sys.exit('Нет корректного ответа. Проверьте USB и дождитесь загрузки Limelight 3A.')
    except KeyboardInterrupt:
        sys.exit(130)
