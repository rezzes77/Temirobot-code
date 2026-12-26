/* Standard Node only, no network, test runner, npm install or DOM emulator required. */
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const gunzip=require('node:zlib').gunzipSync;
globalThis.window=globalThis;
globalThis.document={documentElement:{dataset:{engine:'offline'}}};
for(const f of ['base','examples','scoring','replay','season','study','navigation','reader','demo','marks','crew-demo','validity']) require('../../sim/'+f+'.js');
require('../../sim/observations.js');
require('../../sim/trace.js');
require('../../sim/lens.js');
require('../../sim/survey.js');
require('../../sim/live-demo.js');
require('../../sim/drill.js');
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
function survey() {
  const S=Temi.survey,D=TEMIROBOT_DEMO;
  const a=Temi.trace.parse(D.colorTrace),b=Temi.trace.parse(D.tagTrace);
  const near=(x,y,tol=1e-9)=>check(Math.abs(x-y)<tol,String(x)+' vs '+String(y));
  const color=D.colorStations,tag=D.tagStations;
  check(color===read('data/demo/color-stations.csv') && tag===read('data/demo/tag-stations.csv'));
  const [blue,blackout,floor,red]=S.estimate(a,color).stations;
  check(blue.counts.measured===5 && blue.counts.preview===3 && blue.frames===8);
  check(blue.covered_ms===359 && blue.longest_gap_ms===100 && blue.first_ms===100);
  near(blue.errors.angular_deg.p95Abs,.1285902576043);
  check(blue.errors.position_cm===null && blackout.frames===0 && blackout.first_ms===null);
  check(blackout.coverage===0 && blackout.longest_gap_ms===310 && blackout.errors.angular_deg===null);
  check(floor.counts.empty===3 && floor.covered_ms===120 && !floor.expected && !floor.counts.measured);
  check(red.counts.measured===21 && red.errors.left_deg && red.covered_ms===1035 && red.first_ms===1200);
  const [nearby,returning,offset]=S.estimate(b,tag).stations;
  check(nearby.counts.unstable===4 && nearby.counts.noGeometry===1 && nearby.first_ms===200);
  check(nearby.errors.position_cm.maxAbs===0 && nearby.errors.angular_deg.p95Abs===0);
  check(returning.counts.missing===1 && returning.counts.noGeometry===1 && returning.longest_gap_ms===350);
  check(offset.counts.boundary===1 && offset.first_ms===2050 && offset.counts.measured===8);
  near(offset.errors.position_cm.p95Abs,Math.sqrt(6));near(offset.errors.right_cm.bias,2);
  near(offset.errors.forward_cm.median,1);near(offset.errors.down_cm.mad,0);
  check(JSON.stringify(S.estimate(a,S.csv(S.parse(a,color))))===JSON.stringify(S.estimate(a,color)));
  check(S.parse(b,'\ufeff'+tag).length===3);
  rejects(()=>S.parse(a,tag));rejects(()=>S.parse(b,color));
  for(const bad of ['','\n',{},' '.repeat(65537),S.header+'\n',color.replace('Blue1','=42'),
    color.replace('Blue1','Blue2'),color.replace('example','tune'),color.replace('SYNTHETIC','FIELD'),
    color.replace('0,650','650,650'),color.replace('0,650','1,651'),color.replace('0,650','-1,650'),
    color.replace('0,650','0.5,650'),color.replace('0,650','0,100000'),color.replace('2635','2636'),
    color.replace(',27,',',NaN,'),color.replace(',27,',',+1,'),color.replace(',27,',',1.00005,'),
    color.replace('27,-21','27,'),color.replace('-21,100','-21,0'),color.replace('-21,100','-21,601'),
    color.replace('BLUE_NECTAR','C42'),color.replace('NONE,,,','NONE,1,,')]) rejects(()=>S.parse(a,bad));
  const actual=Temi.trace.parse(D.colorTrace.replace('SYNTHETIC','FIELD').replace('SIM_COLORS','V906f'));
  const measured=color.replaceAll('SYNTHETIC','FIELD').replaceAll('SIM_COLORS','V906f');
  rejects(()=>S.parse(actual,measured));
  check(S.estimate(actual,measured.replaceAll('example','tune')).split==='tune');
  rejects(()=>S.parse(actual,measured.replaceAll('example','test').replace('test','tune')));
  for(const end of [{type:'STATE'},{lost:1},{status:'STOP_FAILED'},{error:true},{full:true}])
    rejects(()=>S.estimate({...a,end:{...a.end,...end}},color));
  const only=(log,body)=>S.estimate(log,S.header+'\nSIM_COLORS,SYNTHETIC,COLORS,example,X,0,180,'+body).stations[0];
  check(only(a,'NONE,,,').counts.unexpected===2);
  const pair=Temi.trace.parse(D.colorTrace.split('\n').map((line,i)=>i===2||i===3?
    line.replace('["POLLEN",','["BLUE_NECTAR",').replace(',3,1,1,1]',',3,0,1,2]'):line).join('\n'));
  check(only(pair,'BLUE_NECTAR,27,-21,100').counts.ambiguous===2);
  const noAngle=Temi.trace.parse(D.colorTrace.replace('-15.1378039,11.5863911','null,null'));
  check(only(noAngle,'BLUE_NECTAR,27,-21,100').counts.noGeometry===1);
  near(S.angles([-1,0,1])[0],45);near(S.angles([0,1,1])[1],-45);
  near(S.separation([179,0],[-179,0]),2);near(S.separation([0,90],[90,90]),0);
  const series=Array.from({length:20},(_,i)=>i-10);
  near(S.stats(series).median,-.5);near(S.stats(series).mad,5);near(S.stats(series).p95Abs,9);
  let seed=378008;
  const rand=()=>((seed=(Math.imul(1664525,seed)+1013904223)>>>0)/4294967296);
  const point=()=>[2*rand()-1,2*rand()-1,.001+rand()];
  for(let i=0;i<4000;i++) {
    const a=point(),b=point(),d=a.reduce((v,x,j)=>v+x*b[j],0);
    const expected=Math.acos(Math.min(1,Math.max(-1,d/(Math.hypot(...a)*Math.hypot(...b)))))*180/Math.PI;
    near(S.separation(S.angles(a),S.angles(b)),expected,1e-8);
  }
  console.log('Station measurements PASS 4000 orientations, intervals, dropouts, empty and ambiguous scenes');
}

function traces() {
  const T=Temi.trace;
  const array=data=>data.trim().split(/\r?\n/).map(l=>JSON.parse(l));
  const encode=data=>data.map(obj=>JSON.stringify(obj)).join('\r\n')+'\r\n';
  const log=key=>array(TEMIROBOT_DEMO[key+'Trace']);
  const test=(key,fn)=>{const rows=log(key);fn(rows);rejects(()=>T.parse(encode(rows)));};
  const getCsv=trace=>{
    const [head,...data]=T.csv(trace).trimEnd().split('\r\n');
    const fields=head.split(',');
    check(fields.length===new Set(fields).size);
    return data.map(row=>{
      const cells=row.split(',');
      check(fields.length===cells.length);
      check(cells.every(cell=>cell===''||Number.isFinite(Number(cell))||/^[a-zA-Z0-9_]+$/.test(cell)));
      return Object.fromEntries(fields.map((k,i)=>[k,cells[i]]));
    });
  };
  for(const key of ['color','tag']) {
    const sample=read('data/demo/'+key+'-trace.jsonl');
    check(TEMIROBOT_DEMO[key+'Trace']===sample);
    const p=T.parse(sample), color=key==='color';
    check(p.frames.length===(color?35:37) && p.rows.length===47 && p.rate===(color?13.6:14.4));
    check(p.h.source==='SYNTHETIC' && p.warnings.length===0 && p.end.stats[4]===550);
    check(p.rows[p.selected].time && p.end.type==='END' && !p.end.time);
    const csv=getCsv(p);
    check(csv.at(-1).event==='END' && csv.at(-1).item==='');
    for(const [i,r] of p.rows.entries()) {
      const subset=csv.filter(v=>+v.ms===r.ms && v.event===r.type);
      check(subset.length===Math.max(1,r.targets?.length??((r.tags?.length||0)+(r.clusters?.length||0))));
      check(subset.every(v=>v.status===r.status && +v.accepted===r.stats[0] && +v.lost===r.lost));
      if(!r.time) {
        check(subset.every(v=>v.item==='' && !v.seq && !v.age_ms && !v.u && !v.right_cm && !v.x_px));
        continue;
      }
      check(T.holdUntil(p,i)<=r.ms-r.time[0]+p.h.ttl && T.holdUntil(p,i)<=p.rows[i+1].ms);
      for(const [j,t] of (r.targets||[]).entries()) {
        const v=subset[j],w=r.colors[1],h=r.colors[2];
        check(v.item===t[0] && +v.index===j+1 && +v.total===r.colors[4] && +v.seq===r.colors[0]);
        check(+v.u===t[1] && +v.v===t[2] && +v.diameter_width===t[3] && +v.q===t[4]);
        check(w?(+v.x_px===w*t[1]-.5 && +v.y_px===h*t[2]-.5 && +v.diameter_px===w*t[3]):!v.x_px && !v.y_px && !v.diameter_px);
        check(t[5]!=null?(+v.left_deg===t[5] && +v.up_deg===t[6]):!v.left_deg && !v.up_deg);
      }
      for(const [j,t] of (r.tags||[]).entries()) {
        const v=subset[j];
        check(v.item==='TAG' && +v.index===t[0] && v.x_px===String(t[1]??'') && v.y_px===String(t[2]??''));
        check(+v.cross_x_px===t[3] && +v.cross_y_px===t[4] && +v.area_pct===t[5]);
        check(t[8]>0?(+v.right_cm===t[6] && +v.down_cm===t[7] && +v.forward_cm===t[8]):!v.right_cm && !v.down_cm && !v.forward_cm);
      }
      for(const [j,t] of (r.clusters||[]).entries()) {
        const v=subset[j+r.tags.length];
        check(v.item==='CLUSTER' && +v.index===t[0] && v.state===t[2] && +v.mask===t[1]);
        check(v.right_cm===String(t[3]??'') && v.down_cm===String(t[4]??'') && v.forward_cm===String(t[5]??''));
        check(v.roll_deg===String(t[6]??'') && v.residual_cm===String(t[7]??'') && +v.q===t[8]);
      }
    }
    const rows=log(key);
    check(T.parse(encode(rows.slice(0,-1))).warnings.some(s=>s.includes('END')));
    check(T.parse(encode(rows.slice(0,2))).warnings.length===2);
    const short=rows.at(-1);
    short.lost=4;short.full=short.error=true;short.status='STOP_FAILED';
    check(T.parse(encode(rows)).warnings.length===4 && T.parse(encode(rows)).rate===null);
    for(const mutate of [
      x=>x[0].version++, x=>x[0].mode='UNKNOWN',x=>x[0].slot=0,x=>x[0].slot=9,x=>x[0].run='=1',
      x=>x[0].source='FIELD',x=>x[0].ttl=401,x=>x[0].hz=4,x=>x[0].extra='bad',x=>x.pop() && x.reverse(),
      x=>x.push(x.at(-1)),x=>x[2].ms=1,x=>x[2].actual++,x=>x[2].status='=1',x=>x[2].time[0]=180,
      x=>x[2].time[2]=19e4,x=>x[2].time.pop(),x=>x[2].time[1]=-1,x=>x[2].stats[5]--,x=>x[2].stats[0]++,
      x=>x[3].stats[4]--,x=>x[2].stats[7]++,x=>x.at(-1).stats[8]++,x=>x.at(-1).full=true,
      x=>x[1].lost=2,x=>x[2].evidence=!x[2].evidence,x=>x[3].valid=false,x=>x[1].type='ACTUATE'
    ]) test(key,mutate);
  }
  for(const mutate of [
    r=>r.colors[0]=1.5,r=>r.colors[3]=2,r=>r.colors[4]++,r=>r.colors[5]++,r=>r.targets.pop(),
    r=>r.targets[0][1]=0,r=>r.targets[0][2]=.999999,r=>r.targets[0][0]='BLUE_NECTAR',
    r=>r.targets[0][4]=.49,r=>r.targets[0][3]=0,r=>r.targets[1][5]=null,r=>r.status='TOP_4_ONLY',
    r=>r.targets[0].splice(1,2,...r.targets[1].slice(1,3))
  ]) test('color',rows=>mutate(rows[2]));
  for(const mutate of [
    r=>r.tags[0][0]=29,r=>r.tags[0][0]=46,r=>r.tags[0][0]=31,r=>r.tags[0][8]=-1,r=>r.tags[0][1]=null,
    r=>r.tags[0][5]=0,r=>r.tags[0].splice(6,3,0,0,0),r=>r.clusters.pop(),r=>r.clusters[0][1]=2,
    r=>r.clusters[0][2]='ARMED',r=>r.clusters[0][2]='SINGLE',r=>r.clusters[0][8]=.255,
    r=>r.clusters[0][4]=null,r=>r.clusters[0][6]=200
  ]) test('tag',rows=>mutate(rows[2]));
  for(const data of ['',true,'💡','\n','null',' '.repeat(T.maxBytes+1),'{"x":1}\n{}\n','{}\r\n'.repeat(16002)])
    rejects(()=>T.parse(data));
  const [header,warm,frame]=log('color');
  const resumed={...warm,ms:400,stats:[1,0,0,1,300,21,21,16,2]};
  const pause=T.parse(encode([header,warm,frame,resumed]));
  check(T.holdUntil(pause,1)===259 && pause.end.stats[3]===1 && pause.end.stats[2]===0);
  const long=[header,warm];
  for(let i=0;i<6000;i++) {
    const ms=100+20*i,stats=[i+1,0,0,0,i>0?20:0,21,21,16,2];
    long.push({...frame,ms,stats,colors:[i+2,...frame.colors.slice(1)]});
  }
  header.hz=50;
  long.push({...log('color').at(-1),ms:120100,stats:long.at(-1).stats});
  const run=T.parse(encode(long));
  check(run.rate===50 && run.frames.length===6000 && run.end.stats[4]===20 && run.warnings.length===0);
  check(T.csv(run).trim().split('\r\n').length===18003);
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

function scoring() {
  const S=Temi.scoring;
  const ex=S.example();
  const totals=s=>S.evaluate(s).trial.rows.map(r=>[r.total,r.rp]);
  assert.deepEqual(totals(ex),[[80,0],[82,3]]);
  ex.trial.sides[0].telePark++;
  assert.deepEqual(totals(ex),[[85,4],[82,0]]);
  ex.trial.sides[0].minor++;
  assert.deepEqual(totals(ex),[[85,1],[87,3]]);
  ex.trial.sides[0].teleTips++;
  assert.deepEqual(totals(ex),[[105,5],[87,0]]);
  ex.trial.sides[0].major++;
  assert.deepEqual(totals(ex),[[105,2],[107,3]]);
  ex.limits=[20,5,9];
  assert.deepEqual(totals(ex),[[105,0],[107,3]]);
  ex.kind='PLAYOFF';
  assert.deepEqual(totals(ex),[[105,null],[107,null]]);
  const blank=S.sheet();
  assert.deepEqual(totals(blank),[[0,1],[0,1]]);
  blank.kind='PLAYOFF';
  check(S.evaluate(blank).trial.outcome==='ADDITIONAL_MATCH');
  assert.deepEqual(S.load(S.serialize(ex)),ex);
  check(S.evaluate(ex).base.rows[0].total===80);
  for(const change of [
    s=>s.format='old',s=>s.seed='unknown',s=>s.seed=-1,s=>s.limits=[16,7,4],s=>s.limits=[16,0,0],
    s=>s.kind=1,s=>s.trial.sides[1].leave=3,s=>s.trial.sides[0].telePark=NaN,
    s=>s.trial.sides[0].minor=-1,s=>s.trial.sides[1].major=100,s=>s.trial.sides[1].teleTips=.1,
    s=>s.trial.sides[0].garden='1',s=>s.base.sides.pop(),s=>s.trial.flowers[0]='X',
    s=>s.trial.flowers[1]='R\n',s=>s.trial.flowers[2]='BB'.repeat(5),
    s=>s.trial.flowers[3]='P'.repeat(41),s=>s.trial.sides[0].cell=56,
    s=>s.trial.score=888,s=>s.extra='x',s=>s.base=null
  ]) {const copy=S.copy(ex);change(copy);rejects(()=>S.evaluate(copy));}
  for(const text of ['','{}','[0]','undefined',' '.repeat(20000)])rejects(()=>S.load(text));
  const flowers=['RPPBP','BR','PPPP','PPRBRP'];
  const mixed=S.scoring({sides:S.blank().sides,flowers}).rows;
  check(mixed[0].bottom===10&&mixed[1].bottom===5&&mixed[0].owned===16&&mixed[1].owned===10);
  let matches=0;
  for(const group of ['season','nonadvancement']) {
    const file='data/'+group+'/scores.csv.gz';
    const rows=gunzip(fs.readFileSync(path.join(root,file))).toString().trimEnd().split('\n');
    const header=rows[0].split(',');
    check(header.length===29 && header[18]==='flowers' && rows.length%2===1);
    const bits=n=>(n&1)+((n>>1)&1);
    const side=r=>S.side(bits(+r[11]),bits(+r[12]),bits(+r[13]),+r[14],+r[15],+r[16],+r[17],+r[20],+r[21]);
    for(let i=1;i<rows.length;i+=2) {
      const a=rows[i].split(','),b=rows[i+1].split(',');
      check(a[0]===b[0] && a[1]===b[1] && a[18]===b[18]);
      const state={sides:[side(a),side(b)],flowers:a[18].split('/')};
      const result=S.scoring(state,a[2]==='Quals'?'QUALIFICATION':'PLAYOFF');
      [a,b].forEach((r,j)=>{
        const v=result.rows[j];
        check(v.bottom+v.owned===+r[19] && v.credit===+r[22] && v.auto===+r[23] &&
          v.tele===+r[24] && v.total===+r[25] && v.bonus.every((n,k)=>n===+r[26+k]),file+' row '+(i+j));
      });
      matches++;
    }
  }
  check(matches===18557);
  console.log('Training score PASS',matches,'recorded results,',2*matches,'alliance scores, example, limits and errors');
}

function replays() {
  const keys=new Set();
  let snapshots=0;
  for(const a of TEMIROBOT_EXAMPLES) {
    const raw=gunzip(Buffer.from(a[7],'base64')).toString();
    const g=Q.validate(JSON.parse(raw));
    const review=Temi.scoring.transfer(g);
    check(review.seed===g.seed && review.kind===g.kind && review.base!==review.trial);
    check(Temi.key(Q.makeKey(g))===Temi.key(a));
    keys.add(Temi.key(a));
    check(g.result.trace===a[6] && g.result.stopMs<=29300);
    check(!JSON.stringify(g).includes('"locations"'));
    snapshots+=g.frames.length;
    check(g.locations.length===g.frames.length && g.locations.every(list=>list.length===56));
    for(const [i,f] of g.frames.entries()) {
      check(g.locations[i].every((p,id)=>p[0]===id));
      check(f[3].every(p=>p[1]+p[2]+p[12]===p[0]));
      const model=Temi.scoring.scoring(Temi.scoring.project(f[3],g.locations[i]),g.kind);
      check(model.rows.every((r,n)=>r.total===f[3][n][0] && r.owned===f[3][n][9] && r.bottom===f[3][n][10]));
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
    g=>{const p=g.frames.at(-1)[3][0]; p[9]+=2;p[2]+=2;p[0]+=2;},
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
function lenses() {
  const raw=read('data/vision/lens-example.json'),validate=Temi.lens.validate;
  check(raw===TEMIROBOT_DEMO.lens && validate(raw).source==='DEMO');
  const demo=JSON.parse(raw);
  check(demo.testViews===10 && demo.candidateTest.pixels.n===513);
  const local={...demo,source:'LOCAL',verdict:'REVIEW_WITH_MENTOR'};
  check(validate(JSON.stringify(local)).source==='LOCAL');
  const failed={...local,verdict:'REPEAT',reasons:['rejected'],rejected:['test-11']};
  check(validate(JSON.stringify(failed)).rejected.length===1);
  const inverse={...local,verdict:'REPEAT',reasons:['inverse'],inverse:{points:3185,bounded:true,failed:1,valid:false},
    candidateTest:null,foldP95Deg:null,shift:null};
  check(!validate(JSON.stringify(inverse)).inverse.valid);
  for(const fn of [
    d=>d.source='FIELD', d=>d.verdict='GO',d=>d.verdict='REVIEW_WITH_MENTOR',
    d=>d.size[1]--,d=>d.tuneViews=15,d=>d.board[2]=0,d=>d.board[4]=15,
    d=>d.reference[0]=1280,d=>d.candidate[3]=0,d=>d.candidate[6]=123,
    d=>d.tuneCoverage.cells[1]=-1,d=>d.testCoverage.cells[1]++,
    d=>d.fitRmsPx=8,d=>d.normalSpan[1]=.1,d=>d.inverse.failed=1,d=>d.inverse.points=0,
    d=>d.testCoverage.fraction=.01,d=>d.rejected.push('test-01'),d=>d.reasons.push('rejected'),
    d=>d.rejected.push('test-11'),d=>d.candidateTest.views[0].pixels.p95=100,d=>d.shift.samples.pop(),
    d=>d.shift.samples[0][0]='1',d=>d.shift.normDeg.p95=0,d=>d.shift.grid[1]=8,
    d=>d.referenceTest.views[0].view='test-02',d=>d.candidateTest.views[0].view='test-10',
    d=>d.candidateTest.views[1].pixels.n=61,d=>d.candidateTest.pixels.rms+=.02,
    d=>d.referenceTest.views.pop(),d=>d.referenceTest.views[1].rayDeg.n=1,d=>d.foldP95Deg[1]=null
  ]) {
    const d=JSON.parse(raw);fn(d);rejects(()=>validate(JSON.stringify(d)));
  }
  rejects(()=>validate(raw.slice(0,-5)));rejects(()=>validate(' '.repeat(131073)));
}
function driverTraining() {
  const d=Temi.drill,demo=window.TEMIROBOT_LIVE;
  const pad=()=>({buttons:Array.from({length:18},()=>({pressed:false,value:0})),axes:[0,0,0,0],
    mapping:'standard',connected:true});
  for(const second of [false,true]) {
    const mapping=[1,2,4,8,32,16,second?1024:0,second?2048:0,0,0,4096,4096,64,128,256,512,0,4096];
    for(const [i,m] of mapping.entries()) {
      const g=pad();
      g.buttons[i]={pressed:true,value:1};
      const p=d.sample(g,second);
      check(p.mask===m && !d.neutral(p));
      check(p.system===[8,9,16].includes(i));
      if(!second)check(p.lt===(i===6?100:0)&&p.rt===(i===7?100:0));
    }
    for(let i=0;i<4;i++)for(const value of [-1,-.0801,-.08,0,.08,.0801,1]) {
      const g=pad();g.axes[i]=value;
      const o=d.sample(g,second);
      check(d.neutral(o)===(Math.abs(value)<=.08));
      check(!!(o.mask&4096)===((second||i>1)&&Math.abs(value)>.08));
      if(!second&&i<2&&Math.abs(value)>.08)
        check(Math.sign(o[i?'y':'x'])===(i?-1:1)*Math.sign(value));
    }
  }
  for(const mutate of [g=>g.connected=false,g=>g.mapping='',g=>g.axes[1]=NaN,g=>g.axes[3]=2,
    g=>g.buttons[6].value=Infinity,g=>g.buttons[0]=null,g=>g.axes=[],g=>g.buttons.length=10])
    rejects(()=>{const g=pad();mutate(g);d.sample(g,false);});
  for(const mirror of [false,true]) {
    const keys=new Set(['KeyE','KeyW','KeyD','KeyQ','KeyJ','ArrowDown']);
    const a=d.keyboard(keys,false,mirror),b=d.keyboard(keys,true,mirror);
    check(d.row(a,b,false)===(mirror?'32 160 100 100 0 100':'16 144 100 100 100 0'));
    check(d.row(a,b,true).startsWith(String(a.mask+8192)+' '));
  }
  const initial=new d.Recording(false,'COLORS');
  initial.write(40,'1 1 0 0 0 0');initial.write(58,'1 1 0 0 0 0');
  check(initial.text()==='DL1 STD COLORS\n20 0 0 0 0 0 0\n40 1 1 0 0 0 0\n@ 40');
  initial.write(180,'0 0 0 0 0 0');check(initial.done&&initial.stop==='GAP');
  for(const offset of [NaN,Infinity,-1,140]) {
    const record=new d.Recording(true,'OFF');record.write(offset,'1 1 0 0 0 0');check(record.stop==='GAP');
  }
  const log=new d.Recording(true,'APRILTAG');
  for(let t=20;t<=120000;t+=20)log.write(t,(t%40===0?'13311':'13310')+' 8191 -100 -100 100 100');
  check(log.done&&log.ms===119500&&log.text().length<=d.bytes&&log.text().endsWith('@ 119500'));
  check(d.read(demo.code.replace(/\n/g,'\r\n')+'\r\n')===demo.code);
  check(demo.trace.frames.at(-1).stopped&&demo.trace.wrong===0&&demo.trace.cancels===1);
  const [run]=R.parse(gunzip(Buffer.from(demo.csv,'base64')).toString('utf8')).values();
  check(run.id.startsWith('SIM_LIVE_')&&R.summary(run).nature==='closed');
  rejects(()=>d.read('X'+demo.code));rejects(()=>d.read('DL1 STD OFF\n'+'1'.repeat(d.bytes)));
}
(async()=>{
  driverTraining();
  if(process.argv.includes('--drill-only')) {
    console.log('Duo recording and gamepad contracts PASS',count,'checks');
    return;
  }
  lenses();
  compareSeason();scoring();lessons();observers();logs();traces();survey();replays();await labels();charts();
  console.log('Board input contracts PASS',count,'checks');
})().catch(err=>{console.error(err);process.exitCode=1;});
