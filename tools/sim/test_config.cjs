/* Engine tests for the offline XML checklist. The browser tests the DOM conversion. */
'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict');
globalThis.window={Temi:{}};
require('../../sim/profile.js');
require('../../sim/config.js');
const {configuration:C,namedProfile:P}=window.Temi;
const mk=(tag,a,items=[])=>({tag,a,items});
const pin=(tag,name,port)=>mk(tag,{name,port:String(port)});
const motor=(name,port)=>pin('RevRoboticsCoreHexMotor',name,port);
const gate=(name,port)=>pin('Servo',name,port);
const root=(...items)=>mk('Robot',{type:'FirstInspires-FTC'},items);
const hub=(port,...items)=>mk(P.module,{port:String(port),name:'Hub '+port},items);
const portal=(...items)=>mk(P.portal,{name:'Main',serialNumber:'hidden!'},items);
const camera=()=>mk(P.camera,{name:'limelight',ipAddress:'172.29.12.1',serialNumber:'camera!'});
const chassis=()=>hub(173,motor('frontLeft',0),motor('frontRight',1),motor('backLeft',2),motor('backRight',3));
const play=()=>hub(2,motor('intake',0),motor('shooterLeft',1),motor('shooterRight',2),gate('servo',0));
const sample=()=>root(portal(chassis(),play()),camera());
let n=0;
function check(a,b=true) { assert.deepEqual(a,b);n++; }
function issue(fn,reason) {
  const row=sample();
  fn(row.items[0].items[0].items,row.items[0].items[1].items,row.items[0],row);
  const data=C.analyze(row);
  check(data.issues.some(x=>x.code===reason));
  return data;
}
function basics() {
  const a=C.analyze(sample());
  check(a.groups,{drive:true,intake:true,feed:true,camera:true});
  check(a.issues,[]);check(a.hubs.length,2);
  check(a.pins.find(x=>x.role==='FR').items[0].alias);
  check(!/hidden!|camera!|172.29.12|Hub 173|Main/.test(JSON.stringify(a)));
  for(const tag of P.motors) {
    const r=sample();r.items[0].items[0].items[0].tag=tag;
    check(C.analyze(r).groups.drive);
  }
  for(const tag of [...P.continuous,'RevBlinkinLedDriver','OtherServo','Motor']) {
    check(issue((d,s)=>s[3].tag=tag,'TYPE').groups.feed,false);
  }
  for(const tag of P.servos) {
    const r=sample();r.items[0].items[1].items[3].tag=tag;
    check(C.analyze(r).groups.feed);
  }
  check(issue(d=>d[0].a.name='FrontLeft','CASE').groups.drive,false);
  check(issue(d=>d[0].a.name=' frontLeft ','SPACES').groups.drive);
  issue(d=>d[2].a.name='frontLeft','DUPLICATE_NAME');
  issue((d,s)=>s[0].a.name='','NAME');
  issue((d,s)=>s[0].a.enabled='false','DISABLED');
  const dup=issue((d,s)=>s.push(motor('AmirRight',3)),'ALIAS');
  check(dup.hubs[0].motor[1].ok,false);check(dup.hubs[1].motor[3].ok,false);
  issue((d,s)=>s.push(motor('spare',1)),'DUPLICATE_PORT');
  issue((d,s)=>s.push(pin('RevSPARKMini','spare',0)),'DUPLICATE_PORT');
  for(const port of ['','0.3','4','-1','00',' 3','NaN','9'.repeat(100)]) {
    check(issue(d=>d[2].a.port=port,'PORT').groups.drive,false);
  }
  issue((d,s)=>s[3].a.port='6','PORT');
  issue((d,s,p)=>p.items[0].a.port='2','DUPLICATE_MODULE');
  issue((d,s,p)=>p.items[0].a.port='11','MODULE');
  issue((d,s,p)=>p.a.parentModuleAddress='1','PARENT');
  issue((d,s,p)=>p.items.length=0,'NO_MODULE');
  issue((d,s,p)=>p.items.push(camera()),'PLACEMENT');
  issue((d,s,p,r)=>r.items.shift(),'NO_HUB');
  issue((d,s,p,r)=>r.items[1].a.serialNumber='hidden!','DUPLICATE_SERIAL');
  issue((d,s,p,r)=>delete r.items[1].a.serialNumber,'SERIAL');
  issue((d,s,p,r)=>r.items[1].a.ipAddress='not an IP','CAMERA_ADDRESS');
  issue((d,s,p,r)=>r.items.push(camera()),'DUPLICATE_IP');
  issue((d,s,p,r)=>r.items.push(gate('invalid',3)),'PLACEMENT');
  issue(d=>d[0].items.push(motor('x',1)),'NESTED');
  const extra=sample();
  extra.items[0].items[1].items.push(motor('other',3),pin('LynxEmbeddedIMU','imu',0));
  const b=C.analyze(extra);
  check(b.unknown,1);check(b.extra,1);check(b.issues.length,0);
  assert.throws(()=>C.analyze(mk('robot',{})));
  assert.throws(()=>C.analyze(mk('Robot',{type:'Another'})));
}
function oracle(file) {
  const lines=fs.readFileSync(file,'ascii').trim().split('\n'),names=lines.shift().split(',');
  check(lines.length,2**names.length);check(names.length,10);
  check([...names].sort(),P.pins.filter(x=>x[1]!=='USB').flatMap(x=>[x[2],x[3]].filter(Boolean)).sort());
  for(const [mask,bits] of lines.entries()) {
    const hubs=[hub(173),hub(2),hub(3)];
    let dc=0;
    names.forEach((name,i)=>{
      if(!(mask&(1<<i))) return;
      if(name==='servo') hubs[0].items.push(gate(name,0));
      else { hubs[Math.floor(dc/4)].items.push(motor(name,dc%4));dc++; }
    });
    const info=C.analyze(root(portal(...hubs)));
    const {drive,intake,feed}=info.groups;
    check([drive,intake,feed,info.conflict].map(Number).join(''),bits);
  }
  console.log('Profile cross-check PASS '+lines.length+' masks, T4 Drive and T5 Duo');
}
basics();
if(process.argv[2]) oracle(process.argv[2]);
console.log('Configuration checklist PASS '+n+' checks');
