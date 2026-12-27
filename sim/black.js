/* Numerical replay of BB9.5. One direction only, from a file to a training report. */
(() => {
  'use strict';
  const maxBytes=1024*1024, limit=512;
  const ok=(v,msg)=>{ if(!v) throw new Error(msg); };
  const number=(v,lo,hi)=>Number.isFinite(v)&&lo<=v&&v<=hi;
  const whole=(v,lo,hi)=>Number.isSafeInteger(v)&&lo<=v&&v<=hi;
  const shape=(obj,keys)=>Object.keys(obj).length===keys.length && keys.every(k=>Object.hasOwn(obj,k));
  const median=data=>{
    const a=data.filter(Number.isFinite).sort((a,b)=>a-b), mid=Math.floor(a.length/2);
    return !a.length?null:a.length%2?a[mid]:(a[mid-1]+a[mid])/2;
  };

  // Factory LL3A 4:3 intrinsics. The SDK oracle independently recomputes every ray.
  function angles(x,y,w,h) {
    const u=(((1+x)*w/2+.5)*1280/w-.5-637.226)/1221.445;
    const v=((y*h+.5)*960/h-.5-502.549)/1223.398;
    let a=u,b=v;
    const p1=.002752733239126054,p2=.00036002841308005;
    for(let k=0;k<5;k++) {
      const q=a*a+b*b;
      const s=1+q*(.17716814022120847+q*(-.4573406421907695+q*.17825941966394934));
      const dx=2*p1*a*b+p2*(q+2*a*a),dy=p1*(q+2*b*b)+2*p2*a*b;
      a=(u-dx)/s; b=(v-dy)/s;
    }
    return [-Math.atan(a)*180/Math.PI,-Math.atan(b)*180/Math.PI];
  }

  function decode(p,protocol) {
    if(!Array.isArray(p)||p.length!==32||!p.every(Number.isFinite)) return null;
    const [id,seq,n,w,h,cal,yaw,pitch]=p;
    if(id!==protocol||!whole(seq,1,1e6)||!whole(n,0,8)||!whole(w,80,4096)||!whole(h,60,4096)||
      cal!==Number(3*w===4*h)||p.slice(8+3*n).some(v=>v!==0)) return null;
    if((!n||!cal)&&(yaw!==0||pitch!==0)) return null;
    const points=[];
    for(let i=0;i<n;i++) {
      const [x,y,d]=p.slice(8+3*i,11+3*i);
      if(Math.abs(x)>1||y<=0||y>1||d<=0||d>.5) return null;
      const [left,up]=cal?angles(x,y,w,h):[null,null];
      if(i===0&&cal&&(Math.abs(left-yaw)>.05||Math.abs(up-pitch)>.05)) return null;
      points.push({x,y,d,left,up,cx:(1+x)*w/2,cy:y*h,diameter:d*w});
    }
    return {seq,w,h,points};
  }

  function parse(text) {
    ok(typeof text==='string'&&text.length>0&&text.length<=maxBytes,'Проверьте размер журнала. Допустим файл до 1 МиБ.');
    const lines=text.trim().split(/\r?\n/);
    ok(lines.length>=3&&lines.length<=limit+2,'Ожидается журнал чёрных мячей из 1–512 опросов.');
    const json=lines.map((line,i)=>{
      let item;
      try { item=line.length<=4096?JSON.parse(line):null; } catch { item=null; }
      ok(item&&typeof item==='object'&&!Array.isArray(item),'Проверьте JSON в строке '+(i+1));
      return item;
    });
    const head=json.shift(),last=json.pop();
    const archive=head.source==='archive',synthetic=head.source==='synthetic';
    const saved=archive||synthetic;
    const lab=head.format==='Temirobot BB9.6D-LAB 1';
    const protocol=lab?7496:7401;
    const valid=lab?(head.source==='monitor'&&whole(head.slot,3,8)):
      (head.format==='Temirobot BB9.5 1'&&(saved||head.source==='monitor')&&[0,9].includes(head.slot));
    ok(shape(head,['format','source','slot'])&&valid,'Нужен журнал BB9.5 или BB9.6D-LAB с правильным слотом, созданный Check-FPS.command --record.');
    ok(shape(last,['end','samples'])&&last.end==='CLOSED'&&last.samples===json.length,
       'Журнал оборван или сумма записей не совпадает. Повторите замер.');
    let previous=null,primed=false,clock=-1;
    const rows=json.map((r,i)=>{
      const error='Проверьте формат опроса № '+(i+1);
      const t=saved?Math.round(r.ts-1):r.t;
      ok(r.idx===i+1&&whole(t,0,600000)&&t>=clock,error);
      clock=t;
      const keys=saved?['idx']:['idx','t','fps'];
      ok(saved||r.fps===null||number(r.fps,0,1000),error);
      const blank={idx:r.idx,t,fps:r.fps??null,accepted:0,points:[],usable:false};
      const stop=(state,extra={})=>({...blank,state,...extra});
      if(!saved&&shape(r,[...keys,'issue'])) {
        ok(['FORMAT','VALUE'].includes(r.issue),error);
        return stop(r.issue);
      }
      ok(shape(r,[...keys,'pID','ts','cl','tl','v','PythonOut'])&&number(r.ts,-1e13,1e13)&&
        number(r.cl,0,1e13)&&number(r.tl,0,1e13)&&whole(r.v,0,1)&&number(r.pID,0,1e13),error);
      if(r.pID!==head.slot) return stop('WRONG_SLOT');
      const age=r.cl+r.tl; // neither a network delay nor the age of a DS poll
      if(age>220) return stop('STALE');
      const frame=decode(r.PythonOut,protocol);
      if(!frame||r.ts<=0) return stop('BAD_PACKET');
      const {seq,w,h,points}=frame;
      const preview=points.length>0 && r.v===0;
      const meta={seq,w,h,cl:r.cl,tl:r.tl,v:r.v,ts:r.ts};
      if(previous) {
        const prev=previous;
        if(r.ts<prev.ts) return stop('OUT_OF_ORDER',meta);
        if(seq===prev.seq||r.ts===prev.ts) {
          if(t-prev.t+prev.age>220) return stop('FROZEN',meta);
          return stop(!primed&&!preview?'WAIT_NEXT':'REPEATED',meta);
        }
        if((seq-prev.seq+1e6)%1e6>=5e5) return stop('OUT_OF_ORDER',meta);
      }
      const first=!previous;
      previous={ts:r.ts,t,seq,age};
      if(first&&preview) return stop('INVALID_TARGET',meta);
      if(!preview&&!primed) { primed=true; return stop('WAIT_NEXT',meta); }
      const state=lab?'LAB_ONLY':preview?'INVALID_TARGET':points.length?'DETECTED':'CLEAR';
      return {...stop(state,meta),usable:true,points,accepted:lab||preview?0:points.length};
    });
    const fresh=rows.filter(r=>r.usable),interval=rows.at(-1).t-rows[0].t;
    return {slot:head.slot,archive,synthetic,lab,protocol,rows,total:rows.length,fresh:fresh.length,
      observed:fresh.reduce((s,r)=>s+r.points.length,0),accepted:fresh.reduce((s,r)=>s+r.accepted,0),
      v0:fresh.filter(r=>r.v===0&&r.points.length>0).length,
      sampleHz:!saved&&interval>0?(rows.length-1)*1000/interval:null,
      fps:median(rows.map(r=>r.fps)),cl:synthetic?null:median(fresh.map(r=>r.cl)),
      tl:synthetic?null:median(fresh.map(r=>r.tl))};
  }
  function compare(log,expected) {
    ok(whole(expected,0,8),'Укажите от 0 до 8 мячей.');
    let same=0,over=0,under=0,miss=0,maxMiss=0;
    for(const row of log.rows) {
      if(!row.usable) { miss=0; continue; }
      const n=row.points.length;
      if(n===expected) same++; else if(n>expected) over++; else under++;
      miss=n<expected?miss+1:0;
      maxMiss=Math.max(maxMiss,miss);
    }
    return {same,over,under,missing:log.total-log.fresh,maxMiss,
            fraction:log.fresh?same/log.fresh:null};
  }

  function csv(log) {
    const lines=['poll,t_ms,slot,sequence,state,native_v,usable,n_seen,n_accepted,camera_fps,capture_ms,process_ms,object,cx_px,cy_px,diameter_px,x_right,y_down,d_width,yaw_left_deg,pitch_up_deg'];
    for(const row of log.rows) {
      const first=[row.idx,row.t,log.slot,row.seq,row.state,row.v,Number(row.usable),
                   row.usable?row.points.length:null,row.accepted,row.fps,row.cl,row.tl];
      if(!row.points.length) lines.push([...first,...Array(9)].join(','));
      row.points.forEach((p,i)=>lines.push([...first,i+1,p.cx,p.cy,p.diameter,p.x,p.y,p.d,p.left,p.up].join(',')));
    }
    return (log.lab?lines.map((s,i)=>s+(i?',7496':',lab_protocol')):lines).join('\n')+'\n';
  }
  const api={parse,csv,compare,maxBytes};
  if(typeof module==='object'&&module.exports) module.exports=api;
  else window.Temi.black=api;
})();
