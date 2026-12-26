/* Host-only checks of the paired angular and straight wheel diagnostics. */
'use strict';
const {wheels:W}=require('./bench_wheels.cjs');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const load=name=>fs.readFileSync('data/demo/wheels-'+name+'.csv','utf8');
const [a,b]=['tune','test'].map(s=>({journal:load(s),sheet:load(s+'-reference')}));
let count=0;
const check=(test,msg)=>{assert.ok(test,msg);count++;};
const reject=(fn,pattern)=>{assert.throws(fn,pattern);count++;};
function edit(text,fn) {
  const [h,...lines]=text.trimEnd().split('\n');
  const rows=lines.map(r=>r.split(','));
  fn(rows);
  return [h,...rows.map(r=>r.join(','))].join('\r\n')+'\r\n';
}
const change=(pair,fn)=>({...pair,sheet:edit(pair.sheet,fn)});
const result=W.examine([a,b]);
const m=result.model;
check(result.status==='EXAMPLE_ONLY' && result.rows.length===27 && result.runs.length===2);
check(Math.abs(m.shared_ticks_cm-17.425)<.001 && Math.abs(m.track_cm-37.6)<.02);
check(m.control_line.shared_error_cm.rms<.15 && m.control_line.shared_error_cm.maxAbs<.18);
check(m.control_turn.error_deg.rms<.122 && m.control_turn.error_deg.maxAbs<.23);
check(m.per_wheel_ticks_cm.every((x,i)=>Math.abs(x-[17.3,17.48,17.35,17.56][i])<.015));
for(const r of result.rows) {
  check(!r.issues.length);
  if(r.kind==='LINE') {
    check(Math.abs(r.individual_cm-r.reference)<.45);
    check(r.shared_range_cm>0);
  }
  if(r.kind==='TURN') check(Math.abs(r.heading_error_deg)<.8);
}
for(const pair of [a,b]) {
  const log=W.parse('\ufeff'+pair.journal),refs=W.readSheet(pair.sheet,log);
  check(W.sheet(log,refs[0].split,refs).replaceAll('\r\n','\n')===pair.sheet);
}
check(W.examine([a]).status==='MORE_DATA');
check(W.examine([b]).model.shared_ticks_cm===null);
reject(()=>W.examine([]),/Загрузите/);
reject(()=>W.examine([a,a]),/Повторяется/);
reject(()=>W.examine([a,{journal:b.journal,sheet:a.sheet}]),/нужна строка/);
reject(()=>W.examine([change(a,rows=>rows[4][3]='test')]),/одной серии/);
reject(()=>W.examine([change(a,rows=>rows[1][0]='SIM_WHEEL_TEST')]),/Уточните/);
for(const value of ['-34','34.9999','401','0','NaN','Infinity','+1.6','+123','12e2','=1','1/2']) {
  reject(()=>W.examine([a,change(b,rows=>rows[1][5]=value)]));
}
for(const value of ['-44','0','181','380','1.0000']) {
  reject(()=>W.examine([a,change(b,rows=>rows[5][5]=value)]));
}
for(const [col,value] of [[0,'2'],[1,'FIELD'],[2,'Bad'],[3,'ERROR'],[4,'3'],[5,'2454'],[6,'120000'],[7,'7'],
  [8,'351'],[9,'121'],[10,'2147483648'],[11,'-2147483649'],[12,'0'],[14,'0'],[17,'1'],
  [18,'3'],[22,'1'],[25,'2'],[26,'-1'],[27,'NaN'],[28,'Infinity'],[30,'-2'],[32,'13'],[33,'15000000']]) {
  reject(()=>W.parse(edit(a.journal,rows=>rows[0][col]=value)));
}
reject(()=>W.parse(edit(a.journal,rows=>rows.pop())),/END/);
reject(()=>W.parse(edit(a.journal,rows=>rows.at(-1)[5]='3')),/END/);
reject(()=>W.parse(edit(a.journal,rows=>rows.at(-1)[4]='1')),/END/);
reject(()=>W.parse(edit(a.journal,rows=>rows.splice(3,1))),/END/);
reject(()=>W.parse(edit(a.journal,rows=>rows[1][5]=rows[0][6])),/Сроки/);
reject(()=>W.parse('x'.repeat(W.maxBytes+1)),/32/);
const holdout=W.examine([a,change(b,rs=>{rs[0][5]='155';rs[4][5]='61';})]);
check(holdout.status==='REPEAT' && holdout.model.warnings.length>=2);
check(holdout.model.control_line.shared_error_cm.maxAbs>60 && holdout.model.control_turn.error_deg.maxAbs>40);
check(holdout.model.shared_ticks_cm===m.shared_ticks_cm && holdout.model.track_cm===m.track_cm);
const crossed=W.examine([change(a,rs=>rs[2][4]='BL'),b]);
check(crossed.status==='REPEAT' && crossed.rows[2].issues.length===2);
check(crossed.rows[2].issues[0].startsWith('FR') && crossed.rows[2].issues[1].startsWith('BL'));
const stalled=W.examine([change(a,rs=>{rs[0][4]='LINE';rs[0][5]='40';}),b]);
check(stalled.model.shared_ticks_cm===null && stalled.rows[0].issues.length===4);
const wrongSign=W.examine([change(a,rs=>rs[5][5]='-55'),b]);
check(wrongSign.model.shared_ticks_cm===null && wrongSign.rows[5].issues.every(s=>s.endsWith('знак')));
const errLog=edit(a.journal,rs=>rs[0][30]='42');
check(W.examine([{journal:errLog,sheet:a.sheet},b]).status==='REPEAT');
const fake=key=>Object.fromEntries(Object.entries(b).map(([k,v])=>[k,v.replaceAll('SYNTHETIC','FIELD').replaceAll('SIM_WHEEL_TEST',key)]));
reject(()=>W.examine([a,fake('Wsynthetic')]),/смешивать/);
check(W.examine([fake('Wsynthetic')]).status==='MORE_DATA');
console.log('Wheel worksheet PASS',count,'checks, wraparound, signs, metadata, no test leakage, dropout, sequence');
