/* Paired logs from real FTC SDK parser + synthetic stationary reference. No npm. */
'use strict';
const {mount,survey}=require('./mount_report.cjs');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const file=n=>fs.readFileSync('data/demo/'+n,'utf8');
const a=file('mount-tune.jsonl'),b=file('mount-test.jsonl'),csv=file('mount.csv');
let count=0;
function verify(x) {assert.ok(x);count++;}
function fails(fn,pattern) {assert.throws(fn,pattern);count++;}
function fit(x=a,y=b,s=csv) {return mount.estimate(x,y,s);}
function rows(data,change) {
  const list=data.trim().split('\n').map(JSON.parse);
  change(list);
  return list.map(r=>JSON.stringify(r)).join('\n')+'\n';
}
function table(fn) {
  const [h,...lines]=csv.trim().split('\n');
  const list=lines.map(s=>s.split(','));
  fn(list);
  return h+'\r\n'+list.map(r=>r.join(',')).join('\r\n')+'\r\n';
}
const result=fit();
verify(result.status==='EXAMPLE_ONLY' && result.source==='SYNTHETIC');
verify(result.tune.n===10 && result.test.n===5 && result.test.rms_cm<.47 && result.test.max_cm<.63);
verify(result.tune.stations.every(s=>s.counts.usable===13 && s.coverage>.8 && s.max_gap_ms===149));
verify(result.influence.length===10 && result.influence.every(x=>x.rotation_change_deg<.2));
verify(!result.warnings.length && result.axes.angles_deg[1]==='pitch_down');
verify(survey.serialize(result)===survey.serialize(fit(a,b,'\ufeff'+table(()=>{}))));
const expect=[9.5,-3.25,31.5,4,3,-1.5];
[...result.model.translation_cm,...result.model.angles_deg].forEach((v,i)=>verify(Math.abs(v-expect[i])<.2));
for(const row of [...result.tune.stations,...result.test.stations]) {
  verify(row.predicted_cm.every((v,i)=>Math.abs(v-row.body_cm[i]-row.delta_cm[i])<1e-10));
  verify(Math.abs(row.error_cm-Math.hypot(...row.delta_cm))<1e-10);
}
fails(()=>fit(a,a),/разными/);
fails(()=>fit(file('color-trace.jsonl')),/TagCheck/);
fails(()=>fit(a,rows(b,r=>r.pop())),/END/);
fails(()=>fit(a,rows(b,r=>r.at(-1).error=true)),/END/);
fails(()=>fit(a,rows(b,r=>r.at(-1).lost=1)),/END/);
fails(()=>fit(a,rows(b,r=>r[0].ttl=181)),/настройки/);
fails(()=>fit(a,b,csv.replace('source','type')),/заголовок/);
fails(()=>fit(a,b,csv.replace('SIM_MOUNT_TUNE','V3')),/Код/);
fails(()=>fit(a,b,csv.replace('A01','B05')),/уникальное/);
fails(()=>fit(a,b,csv.replace('A01','-2')),/уникальное/);
fails(()=>fit(a,b,csv.replace('C30','C31')),/C30/);
fails(()=>fit(a,b,csv.replace('C30','C38')),/кадров/);
fails(()=>fit(a,b,csv.replace('101,880','400,880')),/интервалов/);
fails(()=>fit(a,b,csv.replace('101,880','101,960')),/интервалов/);
fails(()=>fit(a,b,table(ls=>ls.at(-1)[5]='4289')),/интервалов/);
fails(()=>fit(a,b,table(ls=>ls.splice(0,3))),/минимум/);
fails(()=>fit(a,b,table(ls=>ls.splice(-2))),/минимум/);
fails(()=>fit(a,b,table(ls=>ls.at(-1)[9]='0')),/координаты/);
for(const x of ['NaN','Infinity','1e10','0x10','-801','01','1 000','=1+1']) {
  fails(()=>fit(a,b,table(ls=>ls[1][7]=x)),/координаты/);
}
fails(()=>fit(a,b,table(ls=>ls[11].splice(7,3,...ls[5].slice(7)))),/повторяются/);
fails(()=>fit(a,b,table(ls=>ls.forEach(l=>l[8]=String(-l[8])))),/Зеркальные/);
fails(()=>fit(a,b,table(ls=>ls.forEach(l=>l[7]=(+l[7]*.7).toFixed(4)))),/Масштаб/);
fails(()=>fit(a,b,table(ls=>ls.forEach(l=>l[9]='1'))),/разброса/);
fails(()=>fit(a,b,table(ls=>ls.slice(-5).forEach(l=>l[9]='1'))),/Контрольные/);
fails(()=>fit(a,b,table(ls=>ls.forEach(l=>l[9]=(+l[9]+110).toFixed(3)))),/невозможное/);
function mutate(data,fn) {
  return rows(data,ls=>{
    for(const row of ls) if(row.ms<880 && row.clusters?.[0]?.[2]==='STABLE') fn(row,row.clusters[0]);
  });
}
const partial=mutate(a,(r,c)=>{r.tags.pop();c[1]=7;c[8]*=.75;});
fails(()=>fit(partial),/кадров/);
fails(()=>fit(mutate(a,(r,c)=>{c[2]='MOVING';c[8]=0;})),/кадров/);
fails(()=>fit(mutate(a,(r,c)=>{c[3]+=1;})),/расходятся/);
function slide(row,c,offset) {
  c[3]+=offset;
  row.tags.forEach(t=>t[6]+=offset);
}
fails(()=>fit(mutate(a,(r,c)=>slide(r,c,r.ms%100===0?5:-5))),/разброс/);
const shifted=fit(a,b,table(ls=>ls.at(-1)[7]=(+ls.at(-1)[7]+12).toFixed(3)));
verify(shifted.status==='REPEAT' && shifted.test.max_cm>10 && shifted.warnings.length);
verify(survey.serialize(shifted.model)===survey.serialize(result.model));
verify(survey.serialize(shifted.influence)===survey.serialize(result.influence));
const wrong=fit(a,b,table(ls=>ls[3][7]=(+ls[3][7]+10).toFixed(3)));
verify(wrong.status==='REPEAT' && wrong.tune.max_cm>5 && wrong.warnings.length>1);
const edge=fit(a,b,csv.replace('101,880','120,880'));
verify(edge.tune.stations[0].counts.boundary===1 && edge.tune.stations[0].counts.usable===13);
const outline=fit(a,b,csv.replace('101,880','300,880'));
verify(outline.tune.stations[0].counts.boundary===1 && outline.tune.stations[0].counts.usable===11);
const repeated=result.tune.stations.map(s=>({...s,camera_cm:[0,0,1]}));
fails(()=>mount.solve(repeated),/прямой/);
console.log('Mount contracts PASS',count,'checks, separate runs, axis, quality, units, jitter, holdout isolation');
