/* Compare every event, team number and stage with the independent Python reader. */
'use strict';
const assert=require('node:assert/strict');
const {spawn}=require('node:child_process');
const {once}=require('node:events');
const {createInterface}=require('node:readline');
const {gunzipSync}=require('node:zlib');
const path=require('node:path');
globalThis.window={Temi:{}};
for(const source of ['scoring','scout','scout-data'])require('../../sim/'+source+'.js');
const T=window.Temi,F=T.scout,index=window.TEMIROBOT_SCOUT;
const pack=key=>JSON.parse(gunzipSync(Buffer.from(index[key][5],'base64')));
const event=key=>F.make(key,index[key],pack(key));
function proof() {
  const e=event('KZAKQ1'),q=e.matches[0],pair=F.select(e.matches,'Q',23088,39033,'pair');
  assert.equal(e.matches.length,47);assert.equal(q.label,'Q1');
  assert.deepEqual(q.sides[0].team,[23088,39033]);assert.equal(pair[0],q);
  assert.equal(q.sides[0].station[1].telePark,true);
  assert.equal(q.sides[0].station[0].telePark,false);
  assert.equal(F.select(e.matches,'Q',q.numbers[0],q.numbers[3],'versus')[0],q);
  assert.equal(q.url,'https://ftc-events.firstinspires.org/2026/KZAKQ1/qualifications/1');
  assert.equal(e.matches.at(-1).url,'https://ftc-events.firstinspires.org/2026/KZAKQ1/playoff/10/1');
  assert(F.notes(e,'Q',23088,39033,q).includes(q.url));
  assert(F.find(index,false,'#23088').includes(e.code));
  assert(F.find(index,false,'KZ').includes(e.code));
  assert.deepEqual(F.find(index,false,'kzAkq1'),['KZAKQ1']);
  assert.deepEqual(F.find(index,true,'KZAKQ1'),[]);
  assert.deepEqual(F.find(index,false,'!'),[]);
  assert.equal(F.find(index,false,'').length,624);
  assert.equal(F.find(index,true,'').length,122);
  assert.equal(F.profile(e.matches,-1,'Q').net,null);
  assert.equal(F.profile(e.matches,23088,'P').pivotal,null);
  const red=q.sides[0];
  for(const f of [m=>m[0][4][1]=m[0][4][0],m=>m[1][0]=m[0][0],
    m=>m[0][4][17]++,m=>m[0][5][19]++,m=>m[0][5][22]=10,
    m=>m[0][3]='////',m=>m.pop(),m=>m[0][2]=2,m=>m[0][1]='Other',m=>m[0][4][2]=4])
    assert.throws(()=>{const a=pack(e.code);f(a);F.make(e.code,index[e.code],a);});
  assert.equal(red.input.telePark,1);
}
(async()=>{
  proof();
  const root=path.resolve(__dirname,'../..');
  const child=spawn(process.argv[2]||'python3.11',['-B','tools/season/scout.py','--oracle'],
    {cwd:root,stdio:['ignore','pipe','inherit']});
  const exit=once(child,'exit'),done=new Set();
  let records=0,matches=0,flagged=0,special=0,conflicts=0,pairs=0,versus=0;
  try {
    for await(const line of createInterface({input:child.stdout,crlfDelay:Infinity})) {
      const p=JSON.parse(line),key=p.event+'/'+p.stage;
      assert(!done.has(key));done.add(key);
      const e=event(p.event);
      assert.equal(e.day,p.date);assert.equal(e.type,p.kind);
      assert.deepEqual(p.teams.map(t=>t.number),e.roster);
      let observations=0;
      for(const r of p.teams) {
        const actual=F.profile(e.matches,r.number,p.stage);
        assert.deepEqual(actual,r,key+' '+r.number);
        records++;observations+=r.used;
      }
      const slice=e.matches.filter(m=>m.stage===p.stage);
      matches+=slice.length;
      const valid=slice.filter(m=>m.clean).length;
      flagged+=slice.length-valid;
      assert.equal(observations,4*valid);
      if(e.extra)special+=slice.length;
      for(const m of slice) {
        const [a,b,c]=m.numbers;
        if(F.select(slice,p.stage,a,b,'pair').includes(m))pairs++;
        if(F.select(slice,p.stage,a,c,'versus').includes(m))versus++;
        for(const s of m.sides)for(const station of s.station)if(station.conflict)conflicts++;
        const calc=T.scoring.sheet(m.state,m.kind),before=JSON.stringify(m);
        assert.equal(T.scoring.evaluate(calc).trial.rows[0].total,m.sides[0].total);
        calc.trial.sides[0].garden++;assert.equal(JSON.stringify(m),before);
      }
    }
  } finally {if(!child.killed&&child.exitCode===null&&done.size!==2*Object.keys(index).length)child.kill();}
  assert.equal((await exit)[0],0);
  assert.equal(done.size,1492);assert.equal(records,24718);
  assert.equal(matches,18557);assert.equal(pairs,matches);assert.equal(versus,matches);
  assert.equal(special,2142);assert.equal(flagged,1201);assert.equal(conflicts,382);
  console.log('Team profiles PASS records='+records,'events='+done.size/2,'matches='+matches,
    'filtered='+flagged,'conflicts='+conflicts,'playoff and qualification kept separate');
})().catch(error=>{console.error(error);process.exitCode=1;});
