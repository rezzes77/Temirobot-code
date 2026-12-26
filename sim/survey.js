/* One fixed target of the chosen kind per interval. Never assign by nearest known angle.
 * This is an offline measurement, with no output consumed by TeamCode.
 */
(() => {
  'use strict';
  const T=window.Temi,{trace}=T;
  const header='run,source,mode,split,station,from_ms,until_ms,target,right_cm,down_cm,forward_cm';
  const fields=header.split(',');
  const maxBytes=65536, maxStations=200;
  const modes={COLORS:[...trace.kinds,'NONE'],APRILTAG:['C30','C34','C38','C42','NONE']};
  const need=(v,message)=>{if(!v)throw new Error(message);};
  const decimal=v=>typeof v==='string' && /^-?(?:0|[1-9]\d{0,2})(?:\.\d{1,4})?$/.test(v);
  const time=v=>typeof v==='string' && /^(?:0|[1-9]\d{0,5})$/.test(v);
  function parse(log,str) {
    need(typeof str==='string' && str.length<=maxBytes && !/[^\x20-\x7e\r\n\ufeff]/.test(str),'Нужен CSV до 64 КиБ.');
    const [names,...lines]=str.replace(/^\ufeff/,'').trimEnd().split(/\r?\n/);
    need(names===header && lines.length>0 && lines.length<=maxStations,'Проверьте заголовок и число строк (1–200).');
    const ids=new Set(),h=log.h;
    let set='',end=0;
    return lines.map((line,i)=>{
      const values=line.split(',');
      const [run,source,mode,split,station,a,b,target,x,y,z]=values;
      const check=(v,msg)=>need(v,`Строка ${i+2}. ${msg}`);
      check(values.length===fields.length && line.length<300,'Нужно 11 полей через запятую.');
      check(run===h.run && source===h.source && mode===h.mode,'Другой код журнала, источник или режим.');
      check((source==='FIELD'?['tune','test'].includes(split):split==='example') && (!set || split===set),
        'Один запуск относится к единственной выборке. Для примеров допустимо только example.');
      set=split;
      check(/^[A-Za-z][A-Za-z0-9_-]{0,31}$/.test(station) && !ids.has(station),
        'Укажите уникальную метку точки с латинской буквы, до 32 символов.');
      ids.add(station);
      check(time(a) && time(b) && +a>=end && +a<+b && +b<=log.end.ms,
        'Интервалы в миллисекундах должны идти по порядку, без наложений, в пределах записи.');
      end=+b;
      check(modes[mode].includes(target),'Цель не соответствует режиму записи.');
      const empty=target==='NONE';
      check(empty?!x&&!y&&!z:[x,y,z].every(decimal) && Math.abs(+x)<=600 && Math.abs(+y)<=600 && +z>0 && +z<=600,
        empty?'Для пустой сцены оставьте три координаты пустыми.':
          'Нужны три числа в см, до 600 по модулю. Глубина строго положительна. В файле указывайте точку.');
      return {run,source,mode,split,station,from_ms:+a,until_ms:+b,target,
        right_cm:empty?null:+x,down_cm:empty?null:+y,forward_cm:empty?null:+z};
    });
  }
  function csv(stations) {
    return [header,...stations.map(r=>fields.map(f=>r[f]).join(','))].join('\r\n')+'\r\n';
  }

  const deg=180/Math.PI;
  const angles=([x,y,z])=>[Math.atan2(-x,z)*deg,Math.atan2(-y,Math.hypot(x,z))*deg];
  function separation(a,b) {
    // Cross/dot avoids the loss of precision of acos near zero.
    const [l,u]=a.map(x=>x/deg),[s,v]=b.map(x=>x/deg);
    const x=Math.cos(v)*Math.sin(s-l);
    const y=Math.cos(u)*Math.sin(v)-Math.sin(u)*Math.cos(v)*Math.cos(s-l);
    const d=Math.sin(u)*Math.sin(v)+Math.cos(u)*Math.cos(v)*Math.cos(s-l);
    return Math.atan2(Math.hypot(x,y),d)*deg;
  }
  function stats(values) {
    if(!values.length) return null;
    const sorted=seq=>seq.slice().sort((a,b)=>a-b);
    const median=a=>(a[Math.floor((a.length-1)/2)]+a[Math.floor(a.length/2)])*.5;
    const mid=median(sorted(values)),abs=sorted(values.map(Math.abs));
    return {bias:values.reduce((a,b)=>a+b,0)/values.length,median:mid,
      mad:median(sorted(values.map(v=>Math.abs(v-mid)))),medianAbs:median(abs),
      p95Abs:abs[Math.ceil(abs.length*.95)-1],maxAbs:abs.at(-1)};
  }

  function measurement(r,s) {
    if(r.ms-r.time[0]<s.from_ms) return 'boundary';
    if(s.target==='NONE') {
      if(r.colors?.[4] || r.tags?.length) return 'unexpected';
      return ['CLEAR','NO_TAG'].includes(r.status)?'empty':'preview';
    }
    if(r.targets) {
      if(['8_VALUES_PREVIEW','TOP_4_ONLY','SDK_V0_PREVIEW','BLUE_UNCERTAIN'].includes(r.status)) return 'preview';
      const matches=r.targets.filter(row=>row[0]===s.target);
      if(!matches.length) return 'missing';
      if(matches.length>1) return 'ambiguous';
      const row=matches[0];
      if(!r.evidence || row[5]==null || row[6]==null) return 'noGeometry';
      return {angles:row.slice(5,7)};
    }
    const group=r.clusters.find(c=>'C'+c[0]===s.target);
    if(!group) return 'missing';
    if(group[3]==null) return 'noGeometry';
    if(group[2]!=='STABLE') return 'unstable';
    const xyz=group.slice(3,6);
    return {angles:angles(xyz),xyz};
  }
  function interval(log,point,start) {
    const {from_ms:from,until_ms:to,right_cm:right,down_cm:down,forward_cm:forward,target}=point;
    const truth=[right,down,forward];
    const expected=target==='NONE'?null:angles(truth);
    let covered=0,last=from,worst=0,frames=0,first=null;
    const counts={measured:0,empty:0,unexpected:0,missing:0,ambiguous:0,preview:0,noGeometry:0,unstable:0,boundary:0};
    const errors={left_deg:[],up_deg:[],angular_deg:[],right_cm:[],down_cm:[],forward_cm:[],position_cm:[]};
    const samples=[];
    let i=start;
    for(;i<log.rows.length;i++) {
      const row=log.rows[i];
      if(row.ms>=to) break;
      if(row.ms<from || !row.time) continue;
      frames++;
      const measured=measurement(row,point);
      const kind=typeof measured==='string'?measured:'measured';
      counts[kind]++;
      const end=Math.min(trace.holdUntil(log,i),to);
      const good=kind==='measured'||kind==='empty';
      const sample={at_ms:row.ms,until_ms:end,verdict:kind};
      samples.push(sample);
      if(!good) continue;
      if(first===null) first=row.ms;
      covered+=end-row.ms;
      worst=Math.max(worst,row.ms-last);
      last=end;
      if(kind==='empty') continue;
      const [left,up]=measured.angles;
      errors.left_deg.push(left-expected[0]);errors.up_deg.push(up-expected[1]);
      sample.angular_deg=separation(expected,measured.angles);
      errors.angular_deg.push(sample.angular_deg);
      if(measured.xyz) {
        const diff=measured.xyz.map((x,j)=>x-truth[j]);
        errors.right_cm.push(diff[0]);errors.down_cm.push(diff[1]);errors.forward_cm.push(diff[2]);
        sample.position_cm=Math.hypot(...diff);
        errors.position_cm.push(sample.position_cm);
      }
    }
    worst=Math.max(worst,to-last);
    return {next:i,result:{point,expected,frames,counts,covered_ms:covered,duration_ms:to-from,
      longest_gap_ms:worst,first_ms:first,coverage:covered/(to-from),
      errors:Object.fromEntries(Object.entries(errors).map(([k,v])=>[k,stats(v)])),samples}};
  }
  function estimate(log,source) {
    const points=parse(log,source);
    need(log.end.type==='END' && log.end.status==='OFF' && !log.end.lost && !log.end.full && !log.end.error,
      'Для измерений нужен завершённый журнал без потерь записи и ошибок закрытия.');
    let offset=0;
    const stations=points.map(point=>{
      const {next,result}=interval(log,point,offset);
      offset=next;
      return result;
    });
    return {version:1,source:log.h.source,mode:log.h.mode,run:log.h.run,split:points[0].split,stations};
  }
  // Different runtimes can differ in the last ulp of atan2. Normalize only at export.
  function serialize(report) {
    return JSON.stringify(report,(_,v)=>typeof v==='number'?Number(v.toFixed(8)):v,2)+'\n';
  }
  T.survey={header,maxBytes,maxStations,modes,parse,csv,angles,separation,stats,estimate,serialize};
})();
