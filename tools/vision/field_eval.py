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
import tempfile
import time

import season_eval as ev
from season_scenes import LABELS as SEASON
import black_balls_9 as black_detector

cv2=ev.cv2
detector=ev.detector
LABELS=SEASON+('BLACK',)
BLACK=len(SEASON)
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
    # Decode bytes to also support Cyrillic names with Windows OpenCV.
    pixels=cv2.imdecode(ev.np.frombuffer(path.read_bytes(),dtype=ev.np.uint8),
                        cv2.IMREAD_COLOR|cv2.IMREAD_IGNORE_ORIENTATION)
    if pixels is None or pixels.shape!=(h,w,3):
        raise ValueError(f'{image}. Проверьте резкость, размер и поворот исходника')
    return pixels


def timeline(frames, ordered):
    if not ordered:
        for name,info in frames.items():
            yield name,info,None,'STILL'
        return
    groups=defaultdict(dict)
    properties={}
    for name,info in frames.items():
        (w,h,series,_),_=info
        match=re.fullmatch(r'(.*?)(\d{1,10})',Path(name).stem)
        if not match or (match[1] and match[1][-1].isdigit()):
            raise ValueError('Для --ordered нужен номер кадра перед расширением, файл '+name)
        key=(match[1],w,h)
        if properties.setdefault(series,key)!=key:
            raise ValueError('В серии должны совпадать начало имени и размеры, файл '+name)
        number=int(match[2])
        if number in groups[series]:
            raise ValueError('Повтор номера в серии '+series)
        groups[series][number]=(name,info)
    if not any(n+1 in group for group in groups.values() for n in group):
        raise ValueError('Для --ordered нужна хотя бы одна пара соседних кадров')
    for group in groups.values():
        last=None
        for n,(name,info) in sorted(group.items()):
            yield name,info,n,'FIRST' if last is None else 'NEXT' if last+1==n else 'GAP'
            last=n


def black_output(packet,w,h):
    if (len(packet)!=32 or packet[0]!=7401 or packet[3]!=w or packet[4]!=h or
            type(packet[2]) is not int or not 0<=packet[2]<=8 or not all(map(math.isfinite,packet))):
        raise ValueError('Некорректный пакет BB9.5')
    found=[]
    for j in range(8,8+3*packet[2],3):
        x,y,d=packet[j:j+3]
        if not (-1<=x<1 and 0<=y<1 and 0<d<=1):
            raise ValueError('Проверьте координаты BB9.5')
        # Legacy BB9.5 normalizes pixel centres directly and transmits no confidence.
        found.append((BLACK,(x+1)*w/2,y*h,d*w/2,None))
    return found


def score(path,ordered=False,black=False,trial=False):
    if trial:
        if black:
            raise ValueError('Выберите одну версию детектора чёрных мячей')
        from black_trial import make
        from check_black_9 import load
        with tempfile.TemporaryDirectory(prefix='Temirobot BB96 ') as tmp:
            script=Path(tmp).resolve()/'trial.py'
            script.write_text(make('mixed'),encoding='utf-8',newline='\n')
            return _score(path,ordered,True,load('bb96_field',script))
    return _score(path,ordered,black,None)


def _score(path,ordered,black,candidate):
    with path.open('r',encoding='utf-8-sig',newline='') as handle:
        frames=annotations(handle)
    kinds={k for _,truth in frames.values() for k,_,_,_ in truth}
    black=black or BLACK in kinds
    if black and kinds-{BLACK}:
        raise ValueError('Чёрные мячи и сезонные метки разделите на два набора')
    script=candidate or (black_detector if black else detector)
    model='BB9.6D-LAB' if candidate else 'BB9.5' if black else 'BB26.3'
    history=('_previous','_older') if candidate else ('_previous',)

    def reset():
        for key in history:
            getattr(script,key).clear()

    targets=(BLACK,) if black else (1,2,3)
    limit=8 if black else 4

    def decode(packet,w,h):
        return black_output(packet,w,h) if black else ev.decode(packet)

    totals=defaultdict(ev.Stats)
    cold=defaultdict(ev.Stats)
    colors=defaultdict(lambda:defaultdict(ev.Stats))
    groups=defaultdict(ev.Stats)
    limits=defaultdict(Counter)
    details=[]
    seen={}
    old_draw=script.DRAW
    script.DRAW=False
    try:
        for image,((w,h,scenario,split),truth),index,phase in timeline(frames,ordered):
            pixels=read_frame(path.parent,image,w,h)
            code=hashlib.sha256(pixels).hexdigest()
            if code in seen and seen[code]!=split:
                raise ValueError('Одинаковые пиксели в разных выборках, файл '+image)
            if ordered and code in seen:
                raise ValueError('Вместо повтора снимка нужен новый кадр, файл '+image)
            seen[code]=split
            first=phase!='NEXT'
            if first:
                reset()
            begin=time.perf_counter_ns()
            _,_,packet=script.runPipeline(pixels,[])
            dt=time.perf_counter_ns()-begin
            found=decode(packet,w,h)
            flags=0 if black else int(packet[14])
            limits[split]['rejected']+=int(bool(flags&3))
            limits[split]['blueUncertain']+=int(bool(flags&4))
            limits[split]['shortList']+=int(packet[2]>limit)
            totals[split].add(found,truth,dt,first=first)
            groups[scenario].add(found,truth,first=first)
            for k in targets:
                colors[split][LABELS[k]].add([o for o in found if o[0]==k],
                                            [o for o in truth if o[0]==k],first=first)
            hits,labels,_=ev.match(found,truth)
            with (path.parent/image).open('rb') as raw:
                original=hashlib.file_digest(raw,'sha256').hexdigest()
            row=dict(image=image,scenario=scenario,split=split,flags=flags,
                     file_sha256=original,width=w,height=h,
                     truth=[[LABELS[k],x,y,r] for k,x,y,r in truth],
                     count=int(packet[2]),correct=len(hits),missed=[i for i in range(len(truth)) if i not in labels],
                     predictions=[dict(label=LABELS[k],cx=round(x,2),cy=round(y,2),r=round(r,2),
                     confidence=None if q is None else round(float(q),4),matched=i in hits)
                     for i,(k,x,y,r,q) in enumerate(found)])
            if ordered:
                # Same recorded frame, two independent interpretations. Preserve chronological
                # tracker history and the sequence counter. No old pixel buffer is retained.
                independent=found
                if not first:
                    saved={key:list(getattr(script,key)) for key in history}
                    seq=script._seq
                    reset()
                    try:
                        independent=decode(script.runPipeline(pixels,[])[2],w,h)
                    finally:
                        for key,previous in saved.items():
                            setattr(script,key,previous)
                        script._seq=seq
                cold[split].add(independent,truth,first=True)
                cold_hits,cold_labels,_=ev.match(independent,truth)
                row.update(index=index,phase=phase,
                           isolated=dict(tp=len(cold_hits),fp=len(independent)-len(cold_hits),
                                         fn=len(truth)-len(cold_hits)),
                           gained=sorted(labels-cold_labels),lost=sorted(cold_labels-labels))
                limits[split]['gaps']+=int(phase=='GAP')
                limits[split]['first']+=int(phase=='FIRST')
            details.append(row)
    finally:
        script.DRAW=old_draw
        reset()

    def compact(stats,paired=ordered):
        s=stats.report()
        if not paired:
            s.pop('countFlip')  # no temporal data for unrelated snapshots
        else:
            s.update(comparable=stats.adjacent,changes=stats.flips)
            if not stats.adjacent:
                s['countFlip']=None
        if s['tp']+s['fp']==0:
            s['precision']=None
        if s['tp']+s['fn']==0:
            s['recall']=None
        if s['tp']+s['fp']+s['fn']==0:
            s['f1']=None
        return s
    source=Path(script.__file__).read_bytes().replace(b'\r\n',b'\n')
    return dict(format='Temirobot field-eval 1',source=hashlib.sha256(source).hexdigest(),
        mode='ordered' if ordered else 'stills',model=model,
        results={k:dict(total=compact(s),flags=limits[k],colors={name:compact(value) for name,value in colors[k].items()})
                 for k,s in totals.items()},
        isolated={key:compact(s,False) for key,s in cold.items()},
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
    p.add_argument('--ordered',action='store_true',help='Кадры одной серии пронумерованы подряд, например floor_001.png')
    mode=p.add_mutually_exclusive_group()
    mode.add_argument('--black',action='store_true',help='BB9.5 для набора без мячей. При метке BLACK выбирается автоматически.')
    mode.add_argument('--black-trial',action='store_true',help='BB9.6D-LAB для локального сравнения с BB9.5 на тех же кадрах.')
    args=p.parse_args()
    if args.self_test:
        self_test()
        return
    if not args.csv:
        p.error('Укажите путь к labels.csv')
    try:
        report=score(args.csv,ordered=args.ordered,black=args.black,trial=args.black_trial)
        print(report['model'],report['mode'])
        for key,info in report['results'].items():
            print(key,info['total']['frames'],'кадров')
            for name,s in [('Всего',info['total']),*info['colors'].items()]:
                print(' ',name,'TP',s['tp'],'FP',s['fp'],'FN',s['fn'],'precision',s['precision'],'recall',s['recall'])
            print(' Ограничения',dict(info['flags']))
            if args.ordered:
                s=report['isolated'][key]
                print(' Те же кадры независимо. TP',s['tp'],'FP',s['fp'],'FN',s['fn'])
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
