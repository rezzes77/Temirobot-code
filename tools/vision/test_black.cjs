/* Numerical parity against tests/sdk/RecordedBlackTest and damaged monitor sessions. */
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const B=require('../../sim/black.js');
const archive=!!process.argv[3];
const folder=process.argv[3]||path.resolve(__dirname,'../../data/demo');
const records=[1,2,3].map(i=>fs.readFileSync(path.join(folder,'bb95-'+i+'.jsonl'),'utf8'));
const oracle=fs.readFileSync(process.argv[2],'ascii').trim().split('\n').slice(1);
let points=0,error=0,rejected=0;
for(const [session,source] of records.entries()) {
  const log=B.parse(source);
  assert.equal(log.total,35);
  assert.equal(log.fresh,34);
  assert.equal(log.accepted,0);
  assert.equal(log.v0,archive?34:[26,34,4][session]);
  assert.equal(log.fps,null);
  assert.equal(log.sampleHz,null);
  assert.equal(log.observed,(archive?[89,103,95]:[26,68,4])[session]);
  for(const r of log.rows) {
    const [s,n,status,preview,accepted,...packet]=oracle.shift().split(',');
    assert.equal(+s,session+1);
    assert.equal(+n,r.idx);
    assert.equal(status,r.state);
    assert.equal(+preview,r.points.length);
    assert.equal(+accepted,r.accepted);
    assert.equal(packet.length,5*r.points.length);
    for(const p of r.points) {
      for(const x of [p.x,p.y,p.d,p.left,p.up]) {
        const delta=Math.abs(x-Number(packet.shift()));
        assert.ok(delta<1e-10);
        error=Math.max(error,delta);
      }
      points++;
    }
  }
  const lines=B.csv(log).trim().split('\n');
  assert.equal(lines.length,log.observed+1+log.total-log.v0);
  for(const line of lines) assert.equal(line.split(',').length,21);
  assert.equal(B.compare(log,0).over,log.v0);
  assert.equal(B.compare(log,8).under,34);
  assert.equal(B.compare(log,8).maxMiss,34);
}
assert.equal(points,archive?287:98);
assert.equal(oracle.length,0);

const input=records[1].trim().split('\n').map(s=>JSON.parse(s));
const examples=input.slice(1,-1).map((r,i)=>({...r,t:i*500,fps:60}));
function build(...data) {
  return [{...input[0],source:'monitor'},...data.map((r,i)=>({...r,idx:i+1})),
          {end:'CLOSED',samples:data.length}].map(r=>JSON.stringify(r)).join('\n')+'\n';
}
const [a,b,c,d,e]=examples;
const actual=B.parse(build(a,b,c));
assert.equal(actual.fps,60);
assert.equal(actual.sampleHz,2);
assert.equal(actual.rows[0].usable,false);
const good=r=>({...r,v:1});
const status=(...rows)=>B.parse(build(...rows)).rows.at(-1).state;
assert.equal(status(good(a)),'WAIT_NEXT');
assert.equal(status(a,good(b)),'WAIT_NEXT');
assert.equal(status(a,good(b),good(c)),'DETECTED');
assert.equal(status(a,b,{...b,t:b.t+1}),'REPEATED');
assert.equal(status(a,b,{...b,t:b.t+501}),'FROZEN');
assert.equal(status(a,b,{...c,pID:9}),'WRONG_SLOT');
assert.equal(status(a,b,{...c,cl:221}),'STALE');
assert.equal(status(a,b,{...a,t:c.t}),'OUT_OF_ORDER');
assert.equal(status(a,b,{...c,ts:-1}),'BAD_PACKET');
function change(row,k,x) {
  const values=row.PythonOut.slice();
  values[k]=x;
  return {...row,PythonOut:values};
}
assert.equal(status(a,b,change(c,1,1)),'OUT_OF_ORDER');
assert.equal(status(change(a,1,1000000),change(b,1,1)),'INVALID_TARGET');
for(const [i,x] of [[0,7301],[1,.5],[2,9],[3,0],[4,60.1],[5,0],[6,35],[7,45],[8,1.01],[9,0],[10,.501],[31,.1]]) {
  assert.equal(status(a,b,change(c,i,x)),'BAD_PACKET');
}
const y={...good(c),PythonOut:[7401,c.PythonOut[1],0,960,720,1,...Array(26).fill(0)]};
const empty=B.parse(build(good(a),y));
assert.equal(empty.rows[1].state,'CLEAR');
assert.equal(B.compare(empty,0).fraction,1);
assert.equal(B.compare(B.parse(build(a)),0).fraction,null);
const crop=change(change(change(change(c,4,540),5,0),6,0),7,0);
assert.equal(B.parse(build(a,crop)).rows[1].points[0].left,null);
const lost={t:c.t,fps:null,issue:'VALUE'};
assert.equal(B.compare(B.parse(build(a,b,lost,d,e)),7).maxMiss,2);
assert.equal(B.compare(B.parse(build(a,b,lost,d,e)),7).missing,2);
const goodText=build(a,b);
const labFrame=r=>({...r,pID:3,v:1,PythonOut:[7496,...r.PythonOut.slice(1)]});
const labSession=(...rows)=>build(...rows.map(labFrame)).replace('BB9.5','BB9.6D-LAB').replace('"slot":0','"slot":3');
const labText=labSession(a,b,c);
const lab=B.parse(labText);
assert.equal(lab.lab,true);assert.equal(lab.protocol,7496);
// The first packet primes the stream. Subsequent packets carry 2 or 3 observations per frame.
assert.equal(lab.accepted,0);assert.equal(lab.observed,archive?6:4);
for(const tail of [[b,c],[b,y],[b,c,d]]) {
  const sample=B.parse(labSession(a,...tail));
  assert.equal(sample.rows[0].state,'WAIT_NEXT');
  assert.deepEqual(sample.rows.slice(1).map(row=>row.points.length),tail.map(row=>row.PythonOut[2]));
  assert.equal(sample.observed,tail.reduce((n,row)=>n+row.PythonOut[2],0));
  assert.ok(sample.rows.every(row=>row.accepted===0));
}
assert.equal(lab.rows[1].state,'LAB_ONLY');
assert.equal(lab.rows[1].v,1);
assert.ok(B.csv(lab).includes('lab_protocol'));
assert.equal(B.parse(labText.replaceAll('7496,','7401,')).fresh,0);
assert.equal(B.parse(goodText.replaceAll('7401,','7496,')).fresh,0);
for(const slot of [0,1,2,9,3.5])assert.throws(()=>B.parse(labText.replace('"slot":3','"slot":'+slot)));
assert.throws(()=>B.parse(labText.replace('BB9.6D-LAB','BB9.5')));
assert.throws(()=>B.parse(labText.replace('monitor','synthetic')));
console.log('BB9.6D-LAB 7496 PASS preview only at v=1, invalid IDs and slots rejected');
for(const text of ['', '[]','\n','x'.repeat(B.maxBytes+1),goodText+goodText,
     goodText.replace('CLOSED','INTERRUPTED'),goodText.replace('"idx":1','"idx":2'),
     goodText.replace('"samples":2','"samples":1'),goodText.replace('"slot":0','"slot":2'),
     goodText.replace('"source":"monitor"','"source":"other"'),build(a,{...b,t:-1}),build(a,{...b,fps:'55'}),
     build(a,{...b,v:true}),build(a,{...b,note:'freeform'}),build(a,{...lost,issue:'custom'})]) {
  assert.throws(()=>B.parse(text));
  rejected++;
}
for(const n of [-1,NaN,9,1.1]) assert.throws(()=>B.compare(actual,n));
console.log('BB9.5 reader PASS records=105 points='+points+' worst numeric delta='+error+' rejected files='+rejected);
