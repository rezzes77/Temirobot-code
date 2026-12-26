/* No rendering or robot commands here. Validate a complete scenario before it replaces the active one. */
(() => {
  'use strict';
  const T=window.Temi;
  const {name,key}=T;
  const samples=window.TEMIROBOT_EXAMPLES;
  const isList=(list,n)=>Array.isArray(list) && list.length===n;
  const ints=(list,n)=>isList(list,n) && list.every(x=>Number.isSafeInteger(x) && Math.abs(x)<=1e7);
  const within=(value,min,max)=>Number.isSafeInteger(value)&&value>=min&&value<=max;
  function ensure(condition) { if (!condition) throw new Error('Некорректный повтор Temirobot. Проверьте версию и целостность JSON.'); }
  const makeKey=g=>[g.seed,g.side,g.kind,g.profile,g.variant,g.fault];
  const sampleIndex=a=>samples.findIndex(b=>key(a)===key(b));
  const enumList=(type)=>Object.keys(name[type]);
  const events=('START TRANSITION TELEOP OPEN END SETTLED AUTO DETOUR AUTO_STOP AUTO_DONE GOAL AUTO_ASSESSED '+
    'TELE_ASSESSED IDLE CONFIRM_LOAD TARGET OFFER ACK LOST_ACK ATTEMPT PICK EMPTY UNKNOWN TRANSFER HIT MISS '+
    'TIP_PENDING TIP RESERVE FLOWER BLOCK DRIVER_STOP STOP FAULT RECOVER CAMERA_LOST CAMERA_BACK RULE_CALL VETO').split(' ');
  const dictionaries={state:enumList('states'),camera:enumList('cam'),event:events,
    place:'CARGO FLOWER CELL RESERVE FLOOR TRANSIT FALL ROLL'.split(' ')};
  function ranking(game) {
    const points=game.frames.at(-1)[3],r=game.result;
    const delta=points[0][0]-points[1][0];
    if(game.kind==='PLAYOFF') {
      ensure(r.rp.every(x=>x===-1) && r.playoff===(delta>0?'RED_WIN':delta<0?'BLUE_WIN':'ADDITIONAL_MATCH'));
      return;
    }
    ensure(r.playoff==='');
    points.forEach((p,i)=>{
      const tips=p[6]+p[7], mobility=p[3]+p[4]+p[5];
      const win=p[0]>points[1-i][0]?3:delta===0?1:0;
      ensure(r.rp[i]===win+Number(tips>=4)+Number(tips>=7)+Number(mobility>=16));
    });
  }
  function validateKey(a) {
    ensure(isList(a,6) && within(a[0],1,999999999));
    ['side','kind','profile','variant','fault'].forEach((prop,i)=>ensure(enumList(prop).includes(a[i+1])));
  }
  function validate(g) {
    ensure(g && g.format==='TEMIROBOT_1' && g.model===1 && g.result && g.names);
    validateKey(makeKey(g));
    const d=g.names;
    for(const n of ['event','state','intent','place','camera','cluster','estimate','stage','reason','fault']) {
      const expected=dictionaries[n] || enumList(n);
      ensure(isList(d[n],expected.length) && d[n].every((v,i)=>v===expected[i]));
    }
    ensure(g.main===(g.side==='RED'?0:2) && Array.isArray(g.route) && within(g.route.length,1,11));
    for (const a of g.route) ensure(ints(a,3) && within(a[0],0,3658) && within(a[1],0,3658) && within(a[2],10,300));
    const r=g.result;
    ensure(typeof r.trace==='string' && /^[a-f0-9]{1,16}$/.test(r.trace) && ints(r.rp,2) && r.rp.every(a=>within(a,-1,6)) &&
      within(r.stopMs,0,29300) && [true,false].includes(r.autoPark) && [true,false].includes(r.telePark) &&
      within(r.maxErrorMm,-1,12000) && within(r.audits,158,10000));
    ensure(Array.isArray(g.frames) && within(g.frames.length,791,851) &&
      within(g.frames.at(-1)?.[0],158000,170000));
    let stored=new Array(56).fill(null);
    // Snapshots reuse immutable piece tuples. Loading a full frame never copies the input file.
    const locations=[];
    g.frames.forEach((frame,i)=>{
      ensure(isList(frame,6));
      const [t,robots,hives,points,o,delta]=frame;
      ensure(t===i*200 || (i===g.frames.length-1 && t>=158000 && t===i*200-100));
      ensure(isList(robots,4) && isList(hives,2) && isList(points,2) && isList(o,21) && Array.isArray(delta) && delta.length<=56);
      ensure(ints(o.slice(0,20),20) && d.camera[o[8]] && d.cluster[o[13]] && d.estimate[o[6]] && d.stage[o[14]] && d.reason[o[15]]);
      ensure(within(o[0],-1,8000) && within(o[1],-1,8000) && within(o[9],-1,t) && within(o[12],0,100));
      ensure(Array.isArray(o[20]) && o[20].length<=60);
      for(const a of o[20]) ensure(ints(a,5) && (within(a[0],0,55)||within(a[0],-45,-30))
        && within(a[1],0,319) && within(a[2],0,239) && within(a[3],1,150) && within(a[4],0,100));
      const seen=new Set();
      if (delta.length) stored=stored.slice();
      for(const a of delta) {
        ensure(ints(a,7) && within(a[0],0,55) && !seen.has(a[0]) && within(a[1],0,7));
        ensure(within(a[2],-1,3) && within(a[3],0,15) && within(a[4],-500,4100)
          && within(a[5],-500,4100) && within(a[6],0,4095));
        stored[a[0]]=a;
        seen.add(a[0]);
      }
      const sizes=[0,0,0,0],pollen=[0,0,0,0],flowers=[0,0,0,0],cells=[0,0],reserves=[0,0],layers=new Set();
      for(const a of stored) {
        ensure(a);
        const [,place,owner,level]=a;
        if(place<4) {
          const code=place*1000+owner*100+level;
          ensure(!layers.has(code) && within(owner,0,place<2?3:1)); layers.add(code);
          if(place===0) {
            sizes[owner]++;
            if(a[0]<40) pollen[owner]++;
            else ensure((a[0]<48)===(owner<2));
          }
          if(place===1) flowers[owner]++;
          if(place===2) cells[owner]++;
          if(place===3) reserves[owner]++;
        }
      }
      const counts=[sizes,flowers,cells];
      for (const a of stored) if (a[1]<3) ensure(a[3]<counts[a[1]][a[2]]);
      locations.push(stored);
      robots.forEach((b,id)=>{
        ensure(ints(b,18) && d.state[b[3]] && d.intent[b[4]] && within(b[0],0,3658) && within(b[1],0,3658));
        ensure(within(b[6],0,4) && b[6]===sizes[id] && b[5]===pollen[id] && within(b[7],0,b[6]) && within(b[8],b[6],4) && within(b[9],0,1));
        ensure(!b[9] || b[7]===b[8]);
        ensure(b[12]>=b[13]+b[16] && b[15]>=b[14] && b.slice(12,17).every(x=>x>=0));
        if ((t>=30000 && t<38000) || t>=158000) ensure(b[10]===0 && b[11]===0);
      });
      points.forEach((p,id)=>{
        const h=hives[id];
        ensure(ints(p,13) && p.every(x=>x>=0 && x<100000) && p[0]===p[1]+p[2]+p[12]);
        ensure(ints(h,5) && h[1]===cells[id] && p[8]===cells[id]*2 && (id?[38,42]:[30,34]).includes(h[2]) &&
          h[4]===reserves[id] && within(h[4],0,5) && within(h[3],0,1) && h[0]===p[6]+p[7]);
        ensure(p[1]===p[3]+p[4]+p[6]*20 && p[2]===p[5]+p[7]*20+p[8]+p[9]+p[10]+p[11]);
      });
    });
    ensure(Array.isArray(g.events) && within(g.events.length,2,8000));
    const boundaries=new Map([['START',0],['TRANSITION',30000],['TELEOP',38000],['OPEN',98000],['END',158000],['SETTLED',g.frames.at(-1)[0]]]);
    const visited=new Set();
    let last=-1;
    for(const a of g.events) {
      ensure(ints(a,4) && within(a[0],Math.max(0,last),g.frames.at(-1)[0]) && d.event[a[1]] && within(a[2],0,6));
      const code=d.event[a[1]];
      if(boundaries.has(code)) {
        ensure(!visited.has(code) && boundaries.get(code)===a[0] && a[2]===6);
        visited.add(code);
      }
      last=a[0];
    }
    ensure(d.event[g.events[0][1]]==='START' && d.event[g.events.at(-1)[1]]==='SETTLED' && last===g.frames.at(-1)[0]);
    ensure(visited.size===boundaries.size);
    ranking(g);
    Object.defineProperty(g,'locations',{value:locations,enumerable:false});
    return g;
  }
  function bundled(encoded) {
    if (typeof DecompressionStream==='undefined') throw new Error('Откройте повтор в современном браузере или запустите Java-симулятор.');
    const zipped=Uint8Array.from(atob(encoded),c=>c.charCodeAt(0));
    const stream=new Blob([zipped]).stream().pipeThrough(new DecompressionStream('gzip'));
    return new Response(stream);
  }
  async function example(a) {
    const encoded=samples[sampleIndex(a)];
    if (!encoded) throw new Error('Для нового сценария запустите Start.command или Start.cmd.');
    const g=await bundled(encoded[7]).json();
    ensure(g.result.trace===encoded[6] && key(makeKey(g))===key(a));
    return g;
  }
  T.replay={ensure,validate,validateKey,bundled,example,enumList,sampleIndex,makeKey};
})();
