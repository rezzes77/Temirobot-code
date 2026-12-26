"""Score a local set of independently labelled snapshots without connecting to a camera.
Usage: .venv/bin/python tools/vision/field_eval.py path/to/labels.csv --out report.json
"""
import argparse
from collections import Counter,defaultdict
import csv
import hashlib
import json
import math
from pathlib import Path
import re
import time

import season_eval as ev
from season_scenes import LABELS

cv2=ev.cv2
detector=ev.detector
COLUMNS='image scenario split width height class cx cy radius'.split()
MAX_RECORDS=5000
MAX_BYTES=16*1024*1024
EXAMPLES=ev.ROOT/'data/vision/season/labels.csv'


def annotations(handle):
    reader=csv.DictReader(handle)
    if reader.fieldnames!=COLUMNS:
        raise ValueError('Ожидается заголовок '+','.join(COLUMNS))
    frames={}
    sessions={}
    for row in reader:
        n=reader.line_num
        if n>MAX_RECORDS+1 or None in row or None in row.values():
            raise ValueError(f'Строка {n}. Лишние поля, пропуски или слишком много записей')
        image,scenario,split=row['image'],row['scenario'],row['split']
        if (not re.fullmatch(r'[\w][\w ().-]{0,115}\.(?:png|jpe?g)',image,re.I)
                or not re.fullmatch(r'[\w-]{1,48}',scenario) or split not in ('tune','test','example')):
            raise ValueError(f'Строка {n}. Некорректное имя файла, серия или выборка')
        if sessions.setdefault(scenario,split)!=split:
            raise ValueError(f'Строка {n}. Серия попала в две выборки')
        w,h=int(row['width']),int(row['height'])
        if not (80<=w<=4096 and 60<=h<=4096 and w*h<=8_500_000):
            raise ValueError(f'Строка {n}. Размер кадра')
        key=(w,h,scenario,split)
        existing,objects=frames.setdefault(image,(key,[]))
        if existing!=key or len(objects)>=56:
            raise ValueError(f'Строка {n}. Несовместимые метки одного файла')
        k=LABELS.index(row['class'])
        if not k:
            if objects or any(row[c] for c in ('cx','cy','radius')):
                raise ValueError(f'Строка {n}. NONE только в пустом кадре')
            objects.append(None)
            continue
        x,y,r=(float(row[c]) for c in ('cx','cy','radius'))
        if not (0<=x<w and 0<=y<h and 0<r<=max(w,h)) or None in objects:
            raise ValueError(f'Строка {n}. Геометрия или метка NONE')
        if any(math.hypot(x-u,y-v)<.4*min(r,s) for _,u,v,s in objects):
            raise ValueError(f'Строка {n}. Повтор центра')
        objects.append((k,x,y,r))
    if not frames:
        raise ValueError('Нет кадров')
    return {image:(key,[] if objects==[None] else objects) for image,(key,objects) in frames.items()}


def read_frame(folder,image,w,h):
    path=folder/image
    if path.is_symlink() or not path.is_file() or path.stat().st_size>MAX_BYTES:
        raise ValueError('Нужен локальный кадр до 16 МиБ в папке с CSV, файл '+image)
    pixels=cv2.imread(str(path),cv2.IMREAD_COLOR|cv2.IMREAD_IGNORE_ORIENTATION)
    if pixels is None or pixels.shape!=(h,w,3):
        raise ValueError(f'{image}. Проверьте резкость, размер и поворот исходника')
    return pixels


def score(path):
    with path.open('r',encoding='utf-8-sig',newline='') as handle:
        frames=annotations(handle)
    totals=defaultdict(ev.Stats)
    colors=defaultdict(lambda:defaultdict(ev.Stats))
    groups=defaultdict(ev.Stats)
    limits=defaultdict(Counter)
    details=[]
    seen={}
    old_draw=detector.DRAW
    detector.DRAW=False
    try:
        for image,((w,h,scenario,split),truth) in frames.items():
            pixels=read_frame(path.parent,image,w,h)
            code=hashlib.sha256(pixels).hexdigest()
            if seen.setdefault(code,split)!=split:
                raise ValueError('Одинаковые пиксели в разных выборках, файл '+image)
            # Still images are independent. Never prime the tracker on an unrelated snapshot.
            detector._previous=[]
            begin=time.perf_counter_ns()
            _,_,packet=detector.runPipeline(pixels,[])
            dt=time.perf_counter_ns()-begin
            found=ev.decode(packet)
            flags=int(packet[14])
            limits[split]['rejected']+=int(bool(flags&3))
            limits[split]['blueUncertain']+=int(bool(flags&4))
            limits[split]['shortList']+=int(packet[2]>4)
            totals[split].add(found,truth,dt,first=True)
            groups[scenario].add(found,truth,first=True)
            for k in range(1,4):
                colors[split][LABELS[k]].add([o for o in found if o[0]==k],
                                            [o for o in truth if o[0]==k],first=True)
            hits,labels,_=ev.match(found,truth)
            with (path.parent/image).open('rb') as raw:
                original=hashlib.file_digest(raw,'sha256').hexdigest()
            details.append(dict(image=image,scenario=scenario,split=split,flags=flags,
                         file_sha256=original,width=w,height=h,
                         truth=[[LABELS[k],x,y,r] for k,x,y,r in truth],
                         count=int(packet[2]),correct=len(hits),missed=[i for i in range(len(truth)) if i not in labels],
                         predictions=[dict(label=LABELS[k],cx=round(x,2),cy=round(y,2),r=round(r,2),
                         confidence=round(float(q),4),matched=i in hits)
                         for i,(k,x,y,r,q) in enumerate(found)]))
    finally:
        detector.DRAW=old_draw
        detector._previous=[]
    def compact(stats):
        s=stats.report()
        s.pop('countFlip')  # no temporal data for unrelated snapshots
        if s['tp']+s['fp']==0:
            s['precision']=None
        if s['tp']+s['fn']==0:
            s['recall']=None
        if s['tp']+s['fp']+s['fn']==0:
            s['f1']=None
        return s
    return dict(format='Temirobot field-eval 1',source=hashlib.sha256(Path(detector.__file__).read_bytes()).hexdigest(),
        results={k:dict(total=compact(s),flags=limits[k],colors={name:compact(value) for name,value in colors[k].items()})
                 for k,s in totals.items()},
        series={k:compact(s) for k,s in groups.items()},details=details)


def self_test():
    from io import StringIO
    report=score(EXAMPLES)
    assert len(report['details'])==48 and len(report['series'])==24
    total=report['results']['example']['total']
    assert total['precision']>.80 and total['recall']>.70
    assert report['series']['empty']['recall'] is None
    for item in report['details']:
        assert item['file_sha256']==hashlib.sha256((EXAMPLES.parent/item['image']).read_bytes()).hexdigest()
        assert item['correct']+len(item['missed'])==len(item['truth'])
        assert item['correct']==sum(p['matched'] for p in item['predictions'])
    head=','.join(COLUMNS)+'\n'
    sample='a.png,room,tune,320,240,POLLEN,4,5,12\n'
    empty='b.png,room,test,320,240,NONE,,,\n'
    for broken in (sample*2,sample+empty,'',sample.replace('4,5','nan,5'),
                   sample.replace('a.png','../a.png'),sample.replace('tune','new'),
                   sample.replace('POLLEN','NONE'),sample.replace('320','-1'),
                   sample+empty.replace('test','tune').replace('b.png','a.png')):
        try:
            annotations(StringIO(head+broken))
        except ValueError:
            continue
        raise AssertionError('bad label accepted')
    print('FieldEval PASS local examples=48 malformedSets=9',total['tp'],total['fp'],total['fn'])


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('csv',type=Path,nargs='?')
    p.add_argument('--out',type=Path,help='New local JSON file. Images are never copied or sent.')
    p.add_argument('--self-test',action='store_true')
    args=p.parse_args()
    if args.self_test:
        self_test()
        return
    if not args.csv:
        p.error('Укажите путь к labels.csv')
    try:
        report=score(args.csv)
        for key,info in report['results'].items():
            print(key,info['total']['frames'],'кадров')
            for name,s in [('Всего',info['total']),*info['colors'].items()]:
                print(' ',name,'TP',s['tp'],'FP',s['fp'],'FN',s['fn'],'precision',s['precision'],'recall',s['recall'])
            print(' Ограничения',dict(info['flags']))
        for row in report['details']:
            if row['missed'] or row['correct']!=len(row['predictions']) or row['flags']:
                print(' Проверить',row['image'],'пропущено',len(row['missed']),'ложных',
                      len(row['predictions'])-row['correct'],'флаги',row['flags'])
        if args.out:
            content=json.dumps(report,ensure_ascii=False,allow_nan=False,indent=2)+'\n'
            with args.out.open('x',encoding='utf-8') as f:
                f.write(content)
    except (OSError,ValueError,cv2.error) as e:
        p.error(str(e))


if __name__=='__main__':
    main()
