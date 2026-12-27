"""Small, deliberately selected camera lessons for the no-camera UI. Not benchmark data."""
import argparse
import base64
import csv
import hashlib
import json
from pathlib import Path
import tempfile

from field_eval import score,COLUMNS,cv2
from black_trial import ROOT
import numpy as np

DEST=ROOT/'sim/black-lesson.js'
LABEL='window.Temi.blackLesson='


def examples():
    for series,kind,r,speed in (('Поворот','ball',5,5),('Винт','bolt',5,1),
                                ('Блик','gloss',5,5),('Мелкий','ball',4,1)):
        for j in range(5):
            x,y=132+speed*j,156
            im=np.empty((240,320,3),np.uint8)
            im[:116]=(236,221,176)
            im[116:]=(230,125,5)
            cv2.line(im,(20,116),(4,239),(190,110,5),1)
            if kind in ('ball','gloss'):
                cv2.circle(im,(x,y),r,(75,40,18),-1)
                cv2.ellipse(im,(x,y-r//2),(int(.75*r),max(1,r//3)),0,0,360,(132,99,72),-1)
                if kind=='ball':
                    for a,b in ((-.53,-.2),(.12,-.53),(.53,.06),(-.17,.40)):
                        p=x+round(a*r),y+round(b*r)
                        cv2.circle(im,p,1,(39,20,6),-1)
                        cv2.circle(im,p,0,(230,124,3),-1)
            else:
                cv2.circle(im,(x,y),r,(71,34,12),-1,cv2.LINE_AA)
                cv2.line(im,(x-r+1,y+1),(x+r-1,y-1),(118,52,22),1,cv2.LINE_AA)
            truth=['BLACK',x,y,r] if kind=='ball' else ['NONE','','','']
            yield [f'{series}_{j+1:02}.png',series,'example',320,240,*truth],im


def materialize(folder,stored=None):
    path=folder/'labels.csv'
    files={}
    with path.open('x',encoding='utf-8',newline='') as table:
        out=csv.writer(table,lineterminator='\n')
        out.writerow(COLUMNS)
        for row,image in examples():
            out.writerow(row)
            key=row[0]
            if stored is not None:
                data=base64.b64decode(stored[key],validate=True)
                actual=cv2.imdecode(np.frombuffer(data,np.uint8),cv2.IMREAD_COLOR)
                if not np.array_equal(actual,image):
                    raise ValueError("wrong lesson pixels "+key)
            else:
                ok,encoded=cv2.imencode('.png',image,[cv2.IMWRITE_PNG_COMPRESSION,9])
                if not ok:
                    raise ValueError("PNG failure")
                data=encoded.tobytes()
            with (folder/key).open('xb') as f:
                f.write(data)
            files[key]=base64.b64encode(data).decode('ascii')
    reports=[]
    for lab in (False,True):
        result=score(path,ordered=True,trial=lab)
        reports.append({key:result[key] for key in ('format','model','source','mode','details')})
        values=[row['count'] for row in result['details']]
        expected=([0]*2+[1]*3+[0]*7+[1]*3+[0]*5 if lab else [0]*6+[1]*4+[0]*6+[1]*4)
        if values!=expected:
            raise ValueError('Unexpected lesson counts '+result['model']+' '+str(values))
    return dict(files=files,labels=path.read_text(encoding='utf-8'),reports=reports)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--create',action='store_true',help='write the new synthetic exercise once')
    args=p.parse_args()
    cv2.setNumThreads(0)
    with tempfile.TemporaryDirectory() as tmp:
        if args.create:
            example=materialize(Path(tmp))
            with DEST.open('x',encoding='utf-8',newline='\n') as file:
                file.write(LABEL+json.dumps(example,ensure_ascii=False,separators=(',',':'),allow_nan=False)+';\n')
        else:
            example=json.loads(DEST.read_text(encoding='utf-8').strip().removeprefix(LABEL).removesuffix(';'))
            if example!=materialize(Path(tmp),example['files']):
                raise ValueError('Demo is out of date')
    print('BlackLesson PASS 20 frames, 4 short series, 2 real SnapScripts, SHA',
          hashlib.sha256(DEST.read_bytes()).hexdigest()[:12])


if __name__=='__main__':
    main()
