"""Offline paired evaluation of the two real SnapScripts on labelled, numbered images."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import tempfile

from field_eval import COLUMNS, score, timeline, black_output, detector, black_detector, cv2
from far_ball_scenes import scenes as distant
from perforation_scenes import scenes as lookalikes
from season_scenes import sequence, LABELS


def need(ok, what):
    if not ok:
        raise AssertionError(what)


def reject(fn):
    try:
        fn()
    except ValueError:
        return
    raise AssertionError('invalid sequence accepted')


def write(folder, rows):
    folder.mkdir()
    path=folder/'labels.csv'
    with path.open('x',newline='',encoding='utf-8') as f:
        table=csv.writer(f,lineterminator='\n')
        table.writerow(COLUMNS)
        # Reverse file order to ensure sorting is by captured frame number.
        for file,series,image,truth in reversed(rows):
            success,binary=cv2.imencode('.png',image)
            need(success,'cannot encode example')
            with (folder/file).open('xb') as out:
                out.write(binary)
            base=[file,series,'example',image.shape[1],image.shape[0]]
            if not truth:
                table.writerow([*base,'NONE','','',''])
            for point in truth:
                table.writerow([*base,*point])
    return path


def examples(folder):
    rows=[]
    for i,(_,frame,truth) in enumerate(list(distant(320,240))[-2:]):
        rows.append((f'far_{9+i}.png','дальний',frame,[('BLACK',*t) for t in truth]))
    for i,(scene,frame,truth) in enumerate(lookalikes(320,240)):
        rows.append((f'фон_{100+i}.png',scene,frame,[('BLACK',*t) for t in truth]))
    return write(folder,rows)


def check_pan(folder):
    from black_trial import make
    source=hashlib.sha256(make("indoor").encode()).hexdigest()
    _,im,labels=list(distant())[-2]
    x,y,r=labels[0]
    rows=[]
    for j,index in enumerate((0,1,2,3,8,9,10,11)):
        shift=10*j
        frame=cv2.copyMakeBorder(im,0,0,100,100,cv2.BORDER_REPLICATE)[:,100-shift:740-shift].copy()
        rows.append((f"pan_{index:02}.png","turn",frame,[('BLACK',x+shift,y,r)]))
    path=write(folder/'Поворот',rows)
    trial=score(path,ordered=True,trial=True)
    need(trial['model']=='BB9.6C-LAB' and trial['source']==source,'lab ID and hash')
    need([row['correct'] for row in trial['details']]==[0,0,1,1]*2,'three fresh frames per run')
    need(trial['details'][4]['phase']=='GAP' and trial['results']['example']['total']['fp']==0,'reset on gap')
    need(trial['isolated']['example']['tp']==score(path,trial=True)['results']['example']['total']['tp']==0,
         'isolated frame borrowed history')
    need(score(path,ordered=True)['results']['example']['total']['tp']==0,'unexpected baseline change')
    reject(lambda:score(path,ordered=True,black=True,trial=True))
    print("BB9.6C-LAB PASS cold, history, gap and source digest")


def verify(folder):
    check_pan(folder)
    path=examples(folder/'Чёрные мячи')
    original={f:hashlib.sha256(f.read_bytes()).hexdigest() for f in path.parent.iterdir()}
    isolated=score(path)
    flow=score(path,ordered=True)
    compare=flow['isolated']['example']
    for k in ['fp','tp','fn','frames','emptyFalseFrames']:
        need(compare[k]==isolated['results']['example']['total'][k],'counterfactual mismatch')
    pair=sorted((r for r in flow['details'] if r['scenario']=='дальний'),key=lambda r:r['index'])
    need(len(pair)==2 and [r['phase'] for r in pair]==['FIRST','NEXT'],'sequence order')
    need(pair[0]['missed']==[0] and pair[1]['gained']==[0] and pair[1]['isolated']['fn']==1,'far confirmation')
    need(all(p['confidence'] is None for row in flow['details'] for p in row['predictions']),'no synthetic Q')
    need(all(hashlib.sha256(f.read_bytes()).hexdigest()==s for f,s in original.items()),'mutated input')
    need(not black_detector._previous and black_detector.DRAW,'BB9 state leaked')
    need(flow['results']['example']['total']['emptyFalseFrames']==0,'false lookalike')
    need(flow['results']['example']['total']['tp']==compare['tp']+1,'paired result')
    json.dumps(flow,allow_nan=False)
    # No candidate may bridge an interrupted series or a change in session.
    meta=((320,240,'test','test'),[])
    def phases(*names):
        return [(row[2],row[3]) for row in timeline(dict.fromkeys(names,meta),True)]
    need(phases('x11.png','x12.png','x9.png')==[(9,'FIRST'),(11,'GAP'),(12,'NEXT')],'gap')
    for bad in [('a1.png','b2.png'),('a.png','a2.png'),('a1.png','a01.png'),('a9.png','a11.png')]:
        reject(lambda:phases(*bad))
    reject(lambda:list(timeline({'a1.png':meta,'a2.png':((320,241,'test','test'),[])},True)))
    reject(lambda:black_output([0]*32,320,240))
    bad=[7401,1,1,320,240,1,0,0,1.2,.6,.1]+[0]*21
    reject(lambda:black_output(bad,320,240))
    bad[8]=float('nan')
    reject(lambda:black_output(bad,320,240))
    for index in range(8):
        packet=[7401,1,index+1,320,240,1,0,0]+[.25,.5,.125]*8
        points=black_output(packet,320,240)
        need(len(points)==index+1 and points[-1][1:]==(200.,120.,20.,None),'wire scaling')
    # Generate independent exposures with the original letter-case of the filenames.
    colored=[]
    for kind in ['several','fast_pan','moving','blue_on_blue']:
        for i,(_,im,truth) in enumerate(sequence(kind,0,41,frames=4)):
            colored.append((f'{kind}_{i:02}.png',kind,im,[(LABELS[k],x,y,r) for k,x,y,r in truth]))
    src=write(folder/'Pollen',colored)
    report=score(src,ordered=True)
    single=score(src)
    need(report['model']=='BB26.3' and report['mode']=='ordered' and len(report['details'])==16,'color sequence')
    need(not detector._previous and detector.DRAW,'color state leaked')
    for k in ('tp','fp','fn'):
        need(report['isolated']['example'][k]==single['results']['example']['total'][k],'color isolated '+k)
    reject(lambda:score(src,black=True))
    reject(lambda:score(src,trial=True))
    text=path.read_text(encoding='utf-8')
    mixed=folder/'mixed.csv'
    mixed.write_text(text.replace('BLACK','POLLEN',1),encoding='utf-8')
    reject(lambda:score(mixed))
    paths=path.parent
    (paths/'far_10.png').write_bytes((paths/'far_9.png').read_bytes())
    reject(lambda:score(path,ordered=True))
    need(not black_detector._previous and black_detector.DRAW,'state after aborted run')
    t=flow['results']['example']['total']
    print('Series evaluation PASS black=11 seasonal=16 isolatedTP='+str(compare['tp']),
          'orderedTP='+str(t['tp']),'FP='+str(t['fp']),'FN='+str(t['fn']),'emptyFalseFrames='+str(t['emptyFalseFrames']))


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--examples',type=Path,help='New folder for an annotated BB9.5 exercise')
    args=p.parse_args()
    if args.examples:
        print(examples(args.examples))
    else:
        with tempfile.TemporaryDirectory(prefix='temi-series-') as tmp:
            verify(Path(tmp))


if __name__=='__main__':
    main()
