/* Standard Node only, no network, test runner, npm install or DOM emulator required. */
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const gunzip=require('node:zlib').gunzipSync;
globalThis.window=globalThis;
globalThis.document={documentElement:{dataset:{engine:'offline'}}};
for(const f of ['base','examples','replay','season','study','navigation','reader','demo','marks','crew-demo','validity']) require('../../sim/'+f+'.js');
require('../../sim/observations.js');
const {reader:R,replay:Q,marks:M,observers:O}=Temi;
const root=path.resolve(__dirname,'../..');
const read=p=>fs.readFileSync(path.join(root,p),'utf8');
let count=0;
const check=(v,why)=>{assert.ok(v,why);count++;};
function rejects(fn) {assert.throws(fn);count++;}

function compareSeason() {
  const reference=TEMIROBOT_VALIDITY;
  check(reference.digest===TEMIROBOT_STUDY.digest && reference.first===TEMIROBOT_STUDY.firstSeed);
  for(const [stage,groups] of Object.entries(reference.groups)) {
    const key=stage==='PLAYOFF'?'playoff':'qual';
    for(const area of ['all','KZ']) {
      check(groups.archive[area].n===TEMIROBOT_SEASON[area][key].alliances);
    }
    for(const condition of ['BASE','HIVE_ONLY','DRIVE_ONLY']) {
      check(Object.keys(groups[condition]).length===4);
      for(const run of Object.values(groups[condition])) {
        check(run.n===600 && Math.abs(run.mean.net-run.mean.auto-run.mean.tele)<.00002);
        check(Object.values(run.count).every(v=>Number.isInteger(v) && v>=0 && v<=run.n));
        check(Object.values(run.distance).every(v=>Number.isFinite(v) && v>0));
        if(condition==='HIVE_ONLY') check(run.count.anyFlower===0 && run.mean.flower===0);
      }
    }
    check(groups.archive.all.count.anyFlower===(key==='qual'?247:24));
  }
}
function lessons() {
  check(TEMIROBOT_CREW.length===6);
  let n=0;
  for(const {code,trace,csv} of TEMIROBOT_CREW) {
    const log=gunzip(Buffer.from(csv,'base64')).toString('ascii');
    const run=[...R.parse(log).values()][0];
    check(R.summary(run).nature==='closed' && run.id.startsWith('SIM_CREW_'));
    check(trace.format==='CL1' && code.split('\n').length===trace.frames.length);
    check(trace.frames.at(-1).stopped && trace.frames.at(-1).power.every(x=>x===0));
    let time=-1;
    for(const f of trace.frames) {
      n++;
      check(time<=f.time && f.time<=119500);
      check(f.power.length===7 && f.power.every(x=>Number.isInteger(x) && Math.abs(x)<=1000));
      check(f.targets.length===(f.seen<0?0:Math.min(4,f.seen)) && (f.age>=0)===(f.seen>=0));
      check(f.objects.filter(t=>t[2]===1).length===f.inside && f.inside<=4);
      check(f.objects.filter(t=>t[2]===2).length===f.tray && f.objects.length===6);
      check(f.count>=-1 && f.count<=4 && f.known===(f.count>=0));
      check(f.power.slice(0,4).every(x=>!x || f.drive));
      check(f.power.slice(5).every(x=>!x || (f.consent && f.gate)));
      if(f.stopped) check(f.targets.length===0 && !f.consent && !f.gate && !f.drive);
      time=f.time;
    }
  }
  console.log('Duo offline lessons PASS',n,'steps including INIT');
}
function observers() {
  const {observer,robot,health,duo}=TEMIROBOT_DEMO;
  check(observer===read('data/demo/observer.csv').replace(/\r\n/g,'\n'));
  check(O.header===read('data/observer.csv').trim());
  const rows=O.parse('\ufeff'+observer.replace(/\n/g,'\r\n'));
  check(rows.size===8 && O.encode(rows.values())===observer);
  check(O.parse(observer.replace('D001,','"D001",')).has('D001'));
  const logs=new Map([...R.parse(robot)].map(([k,r])=>[k,O.snapshot(r)]));
  const result=O.evaluate(rows,logs);
  check(result.groups.length===4 && result.unmatched.length===0);
  check(result.details.get('D007').urgent.length===2);
  check(result.details.get('D008').urgent.length===0 && rows.get('D008').hits===null);
  const tele=result.groups.find(g=>g.window===120000);
  check(tele.n===4 && tele.pairs.length===2 && tele.phase==='TELEOP');
  const hits=tele.results[2];
  check(hits.a===3 && hits.ad===5 && hits.b===4 && hits.bd===5 && hits.count===2 && Math.abs(hits.delta-20)<1e-6);
  const first=rows.get('D001');
  for(const change of [{side:'R'},{variant:'C'},{driver:'Ivan'},{pair:''},{session:'=2*3'},{battery_band:'-A'},
    {position:'a,b'},{hive_pollen:-1},{hits:2},{pickup_attempts:'1e4'},{pickups_ok:1},{park:0},
    {feed_attempts:0},{exits:0},{critical:2},{interventions:0.15},{leave:3},{park_ms:31000},
    {window_ms:0},{durations_ms:'0|1'},{durations_ms:'10'},{jams:'NaN'},{run:'SIM_1',source:'FIELD'}]) {
    rejects(()=>O.validate({...first,...change}));
  }
  rejects(()=>O.match({...first,source:'FIELD'},logs.get(first.run)));
  rejects(()=>O.match({...first,window_ms:30001},logs.get(first.run)));
  rejects(()=>O.match({...rows.get('D003'),leave:0},logs.get('D003')));
  rejects(()=>O.evaluate(O.records([first,{...rows.get('D002'),variant:'A'}]),logs));
  rejects(()=>O.records([first,{...rows.get('D002'),source:'FIELD'}]));
  rejects(()=>O.records([first,first]));
  rejects(()=>O.parse(observer.replace('run,','abc,')));
  rejects(()=>O.parse(observer.replace('H1,','H,1,')));
  rejects(()=>O.parse(observer.replace('H1,','"H,1,')));
  rejects(()=>O.encode([]));
  for(const sample of [health,duo]) {
    const sampleRC=O.snapshot([...R.parse(sample).values()][0]);
    check(sampleRC.stopped && sampleRC.simulated && !sampleRC.incomplete && sampleRC.released===null);
    const input=O.records([{...rows.get('D003'),run:sampleRC.run}]);
    const ds=O.evaluate(input,new Map([[sampleRC.run,sampleRC]])).details.get(sampleRC.run);
    check(ds.urgent.length>0 && ds.review.length===2);
  }
  const noRC=O.evaluate(rows,new Map());
  check(!noRC.groups.length && noRC.details.get('D001').review.includes('Нет RC'));
  const unpaired=O.evaluate(O.records([first]),logs);
  check(unpaired.unmatched.length===7 && unpaired.groups[0].results.every(r=>r.delta==null && r.count===0));
  check(O.evaluate(O.records([{...first,exits:2}]),logs).details.get('D001').urgent.length>0);
  console.log('Observer forms PASS 29 columns, 8 examples, RC faults, 2 matched TeleOp pairs');
}
function logs() {
  const {duo,robot,health}=TEMIROBOT_DEMO;
  check(health===read('data/demo/health.csv').replace(/\r\n/g,'\n'));
  const series=R.parse(health).get('SIM_HEALTH'),status=R.summary(series);
  check(series.profiled && status.nature==='closed' && status.max===160 && status.p95===25);
  check(status.sample.loops===801 && status.sample.p95_work_us===15100 && status.sample.worst_work_us===82000);
  check(series.rows.some(row=>row.cpu_pct>100) && series.rows.some(row=>row.hz>20));
  check(status.sample.interruptions===1 && status.problems.some(({i})=>series.rows[i].gaps===1));
  check(status.max>Math.max(...series.rows.map(r=>r.cycle_ms||0)),'max gap not in selected rows');
  for(const [key,value] of Object.entries({worst_ms:'5',loops:'0',p95_ms:'120',heap_limit_kib:'0',cpu_pct:'-2',
          rejects:'',new_frames:'9',gaps:'999',worst_work_us:'2',p50_ms:'4.2'})) {
    const rows=health.trim().split('\n'),end=rows.pop().split(',');
    end[R.health.split(',').indexOf(key)]=value;
    rejects(()=>R.parse([...rows,end.join(',')].join('\n')));
  }
  check(duo===read('data/demo/duo.csv').replace(/\r\n/g,'\n'));
  check(robot===read('data/demo/robot.csv').replace(/\r\n/g,'\n'));
  const newRun=R.parse(duo).get('SIM_DUO_01'),old=R.parse('\ufeff'+robot.replace(/\n/g,'\r\n'));
  check(old.size===8 && newRun.rows.length===86);
  const st=R.summary(newRun);
  check(st.nature==='closed' && st.max===20 && st.unknown===39);
  check(st.problems.some(({i})=>newRun.rows[i].reason==='DUO_PAD_LOST'));
  check(st.events.some(({i})=>newRun.rows[i].inventory==='COUNT_PENDING'));
  check(st.final.pickup_requests===1 && st.final.feed_requests===1);
  check(st.final.collected===null && st.final.released===null);
  check(newRun.rows.some(r=>r.nonzero) && !st.final.nonzero);
  check(R.summary(old.get('D007')).problems.length===1);
  check(R.summary(old.get('D008')).nature==='legacy');
  check(R.summary(old.get('D001')).max===21);
  const lines=duo.trim().split('\n');
  const cols=R.full.split(',');
  const line=(n,extra={})=>{
    const fields=lines.at(n).split(',');
    for(const [k,value] of Object.entries(extra)) {assert(cols.includes(k));fields[cols.indexOf(k)]=value;}
    return fields.join(',');
  };
  const csv=(...rows)=>[R.full,...rows].join('\n');
  const test=(...rows)=>R.summary(R.parse(csv(...rows)).values().next().value);
  check(test(line(1)).nature==='truncated');
  check(test(line(-1,{zero_failures:2})).nature==='failed');
  check(test(line(1,{ms:120000,cmd_fl:1})).late===1);
  check(test(line(1,{ms:119999,cmd_fl:1})).late===0);
  check(test(line(1,{ms:30000,phase:'AUTO',gate_cmd:0})).late===1);
  check(test(line(1,{reason:'"A,B""C"'})).final.reason==='A,B"C');
  check(test(line(1,{ms:0}),line(-1,{ms:0})).nature==='closed');
  check(test(line(1,{tags:4,cluster:'42'})).final.tags===4);
  for(const bad of ['',R.full,robot.replace('D001','../file'),robot.replace('12.4','NaN'),
    robot.replace('DISARMED',''),duo.replace('DUO_CONFIRM_NONE','"unclosed'),duo.replace('dropped','drop'),
    csv(line(1),line(1)),csv(line(2),line(1)),csv(line(-1),line(-1,{ms:8000})),csv(line(1),line(2,{profile:'other'})),
    csv(line(1),line(2,{phase:'AUTO'})),csv(line(1,{collected:2}),line(2),line(3,{collected:1})),
    csv(line(1,{feed_requests:2}),line(2)),csv(line(-1,{armed:1})),csv(line(-1,{cam:'ON'})),
    csv(line(1)+',1'),csv(line(1).slice(0,-3)),
    ...[{ms:1.5},{ms:''},{cmd_fl:'NaN'},{cmd_fl:'2e309'},{cmd_fr:1.1},{cmd_bl:-1.01},{cycle_ms:-1},
      {armed:0,cmd_intake:.1},{roller_left:.1},{roller_unit:'rpm'},{roller_unit:'power',roller_left:.2,roller_right:0},
      {roller_unit:'power',roller_left:1.01,roller_right:.9},{gate_cmd:0,armed:0},{gate_cmd:-.1},
      {low:2,high:1},{high:5},{low:''},{inventory:''},{cam:''},{target:'POLLEN'},
      {seen:13},{seen:1},{seen:1,target:'POLLEN',u:0,v:.3,q:.9},{seen:1,target:'BLACK',u:.7,v:.3,q:.9},
      {u:.5},{left_deg:181},{tags:17},{cluster:30},{tags:3,cluster:43},{dropped:-1},{armed:2}].map(x=>csv(line(1,x)))]) {
    rejects(()=>R.parse(bad));
  }
  let previous=0;
  const repeated=Array.from({length:4000},(_,i)=>line(1,{ms:i*20,cycle_ms:1+i%83,cmd_fr:Math.sin(i),pickup_requests:Math.floor(i/25)}));
  const long=test(...repeated,line(-1,{ms:80000,pickup_requests:159}));
  check(long.max===83 && long.p95===79 && long.nature==='closed');
  const parsed=R.parse(csv(...repeated));
  for(const v of parsed.values().next().value.rows) {
    check(v.ms>=previous && v.nonzero===(v.cmd_fr!==0));previous=v.ms;
  }
  rejects(()=>R.parse(csv(...repeated,...repeated,...repeated,...repeated,...repeated,line(1))));
}

function replays() {
  const keys=new Set();
  let snapshots=0;
  for(const a of TEMIROBOT_EXAMPLES) {
    const raw=gunzip(Buffer.from(a[7],'base64')).toString();
    const g=Q.validate(JSON.parse(raw));
    check(Temi.key(Q.makeKey(g))===Temi.key(a));
    keys.add(Temi.key(a));
    check(g.result.trace===a[6] && g.result.stopMs<=29300);
    check(!JSON.stringify(g).includes('"locations"'));
    snapshots+=g.frames.length;
    check(g.locations.length===g.frames.length && g.locations.every(list=>list.length===56));
    for(const [i,f] of g.frames.entries()) {
      check(g.locations[i].every((p,id)=>p[0]===id));
      check(f[3].every(p=>p[1]+p[2]+p[12]===p[0]));
      if(f[0]>=158000 || (f[0]>=30000 && f[0]<38000)) check(f[1].every(r=>!r[10]&&!r[11]));
    }
  }
  check(keys.size===29);
  const sample=gunzip(Buffer.from(TEMIROBOT_EXAMPLES[1][7],'base64')).toString();
  for(const breakOne of [
    g=>g.seed=0,g=>g.side='GREEN',g=>g.profile='UNKNOWN',g=>g.result.trace='zz',g=>g.model=0,
    g=>g.route[0][2]=-1,g=>g.result.stopMs=30000,g=>g.result.rp[0]=-1,g=>g.result.playoff='BLUE_WIN',
    g=>g.frames.pop(),g=>g.frames[0][5].pop(),g=>g.frames[0][5][0][0]=1,g=>g.frames[0][5][0][3]=9,
    g=>g.frames[0][3][0][1]++,g=>g.frames[0][1][0][5]++,g=>g.frames[150][1][0][10]=1,
    g=>g.frames.at(-1)[1][2][11]=1,g=>g.frames[1][0]=225,g=>g.events.at(-1)[0]--,
    g=>g.events.find(v=>v[1]===2)[0]++,g=>g.frames[7][4][9]=99999,g=>g.names.place.reverse(),
    g=>g.frames[7][4][20].push([4,321,50,20,99]),g=>g.names.stage[0]='FORGED',g=>g.frames[0][1][1][6]=9,
  ]) {
    const copy=JSON.parse(sample);breakOne(copy);rejects(()=>Q.validate(copy));
  }
  console.log('Replays PASS',keys.size,'matches,',snapshots,'snapshots');
}

async function labels() {
  const dir='data/vision/season/';
  const raw=read(dir+'labels.csv');
  const items=[];
  for(const name of fs.readdirSync(path.join(root,dir)).filter(n=>n.endsWith('.png'))) {
    const file=new Blob([fs.readFileSync(path.join(root,dir+name))]);
    file.name=name;
    const {w,h}=await M.imageFile(file);check(w===320 && h===240);
    items.push({name,w,h,file,series:'field01',split:'test',points:[],none:false,history:[]});
  }
  const frames=M.parseCSV(raw,items);
  check(frames.length===48 && frames.every(M.ready) && !items.some(M.ready));
  check(frames.filter(r=>r.none).length>0);
  check(frames.reduce((n,r)=>n+r.points.length,0)===90);
  const output=M.csv(frames);
  assert.deepEqual(M.parseCSV(output,items),frames);
  const a=raw.indexOf('\n'),b=raw.indexOf('\n',a+1);
  const header=raw.slice(0,a+1),line=raw.slice(a+1,b+1);
  for(const bad of [header,header+line+line,raw.replace('320,240','319,240'),raw.replace('clear_00_0','../clear_00_0'),
      raw.replace('example','tune'),raw.replace('example','late'),raw.replace('POLLEN','NONE'),
      raw.replace('POLLEN','BLACK'),raw.replace('178,159','202,NaN'),raw.replace('178,159','320,200')])
    rejects(()=>M.parseCSV(bad,items));
  check(!M.validSet('-formula','tune') && M.validSet('стенд_2','test'));
  check(!M.validSet('команда 2','test') && !M.validSet('02','both'));
  rejects(()=>M.csv(items));
  rejects(()=>M.add(frames[0],['POLLEN',8,7,0]));
  const file=new Blob(['not an image'.repeat(5)]);file.name='bad.png';await assert.rejects(M.imageFile(file));
  const bytes=Buffer.concat([Buffer.from('89504e470d0a1a0a0000000d49484452ffffffffffffffff','hex'),Buffer.alloc(15)]);
  const large=new Blob([bytes]);large.name='oversize.png';await assert.rejects(M.imageFile(large));
}

function charts() {
  check(TEMIROBOT_STUDY.games===91200 && Object.keys(TEMIROBOT_STUDY.groups).length===24);
  for(const rows of Object.values(TEMIROBOT_STUDY.groups)) {
    check(rows.length===4 && rows[3].versusPark.delta===0);
    for(const r of rows) {
      check(r.n===rows[3].n && r.n===Object.values(r.end).reduce((a,b)=>a+b));
      check(r.count.verified<=r.count.done && r.count.nominal<=r.count.verified && r.p.stopMs[2]<=29300);
      check(Math.abs(r.mean.auto+r.mean.tele-r.mean.score)<.00003);
    }
  }
  for(const k of ['all','KZ','KZAKQ1','KZSEQ1','UZ']) {
    const d=TEMIROBOT_SEASON[k];
    check(d.games===d.qual.matches+d.playoff.matches && !d.playoff.rp.counts);
    for(const phase of [d.qual,d.playoff]) check(phase.histogram.reduce((a,b)=>a+b)===phase.alliances);
    check(d.qual.rp.counts.reduce((a,b)=>a+b)===d.qual.alliances);
  }
  check(TEMIROBOT_SEASON.KZAKQ1.games===47 && TEMIROBOT_SEASON.all.games===16415);
  check(TEMIROBOT_NAV.track.length===300 && TEMIROBOT_NAV.results.length===5);
  for(const [i,r] of TEMIROBOT_NAV.track.entries()) check(r[0]===100*i && r.length===14 && r.every(Number.isFinite));
}
(async()=>{
  compareSeason();lessons();observers();logs();replays();await labels();charts();
  console.log('Board input contracts PASS',count,'checks');
})().catch(err=>{console.error(err);process.exitCode=1;});
