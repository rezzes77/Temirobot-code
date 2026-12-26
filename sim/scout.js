/* Local review of archived score facts. No inferred per-team points or referee attribution. */
(() => {
  'use strict';
  const T=window.Temi,S=T.scoring;
  const bad=()=>{throw new Error('Не удалось сверить состав и очки. Откройте исходную версию архива.');};
  const check=ok=>{if(!ok)bad();};
  const bits=m=>(m&1)+((m>>1)&1);
  const int=(n,min,max)=>Number.isSafeInteger(n)&&n>=min&&n<=max;
  const unique=values=>[...new Set(values)].sort((a,b)=>a-b);
  function side(values) {
    check(Array.isArray(values)&&values.length===23&&values.every(v=>int(v,0,9999999)));
    const [a,b,dq,absent,surrogate,off,leave,ap,pp,autoTips,teleTips,cell,garden,flower,minor,major,credit,
      auto,tele,total,swarm,p1,p2]=values;
    check(a>0&&b>0&&a!==b&&[dq,absent,surrogate,off,leave,ap,pp].every(v=>v<=3)&&[swarm,p1,p2].every(v=>v<=1));
    const team=[a,b],station=[1,2].map((mask,i)=>({
      number:team[i],leave:!!(mask&leave),autoPark:!!(mask&ap),telePark:!!(mask&pp),
      dq:!!(mask&dq),absent:!!(mask&absent),off:!!(mask&off),surrogate:!!(mask&surrogate),
      conflict:!!(mask&(absent|off)&(leave|ap|pp))
    }));
    const input=S.side(bits(leave),bits(ap),bits(pp),autoTips,teleTips,cell,garden,minor,major);
    return {team,station,input,flower,credit,auto,tele,total,bonus:[swarm,p1,p2],regular:!(absent|dq|surrogate|off)};
  }
  function make(code,record,raw) {
    check(/^[A-Z0-9_-]{1,30}$/.test(code)&&Array.isArray(record)&&record.length===6);
    const [region,day,type,roster,count]=record;
    check(Array.isArray(raw)&&raw.length===count&&count>0&&Array.isArray(roster));
    const all=[],matches=[];
    let prior=0;
    for(const row of raw) {
      check(Array.isArray(row)&&row.length===6);
      const [id,level,series,flowers,r,b]=row;
      check(int(id,1,9999999)&&id>prior&&['Quals','DoubleElim','Finals'].includes(level)&&
        int(series,0,9999)&&typeof flowers==='string');
      prior=id;
      const stage=level==='Quals'?'Q':'P',qual=stage==='Q',game=qual?id:id-20000-series*1000;
      check(qual?series===0:(series>=1||level==='Finals')&&game>0&&game<1000);
      const label=qual?'Q'+id:series===0?'F'+game:'P'+series+(game===1?'':'.'+game);
      const kind=qual?'QUALIFICATION':'PLAYOFF';
      const url='https://ftc-events.firstinspires.org/2026/'+code+(qual?'/qualifications/'+id:
        series===0?'':'/playoff/'+series+'/'+game);
      const sides=[side(r),side(b)];
      const numbers=sides.flatMap(v=>v.team);
      check(unique(numbers).length===4);all.push(...numbers);
      const state={sides:sides.map(v=>v.input),flowers:flowers.split('/')};
      const result=S.scoring(state,kind);
      const clean=sides.every(v=>v.regular);
      for(const [i,s] of sides.entries()) {
        const calc=result.rows[i];
        check(calc.auto===s.auto && calc.tele===s.tele && calc.credit===s.credit && calc.total===s.total &&
          calc.owned+calc.bottom===s.flower && s.bonus.every((v,j)=>v===calc.bonus[j]));
      }
      matches.push({code,stage,id,label,level,game,url,kind,sides,clean,state,numbers,result});
    }
    const ids=unique(all);
    check(ids.length===roster.length&&ids.every((v,i)=>roster[i]===v));
    return {code,region,day,type,roster,extra:type==='NonAdvancement',matches};
  }
  function median(arr) {
    if(!arr.length)return null;
    const a=arr.slice().sort((x,y)=>x-y),mid=a.length>>1;
    return (a[mid]+a[mid-(1-a.length%2)])/2;
  }
  function profile(matches,number,stage) {
    check(stage==='Q'||stage==='P');
    const partners=new Set(),a=[],t=[],net=[],tips=[];
    let all=0,leave=0,autoPark=0,telePark=0,penalties=0,swarm=0,pivotal=0;
    for(const m of matches) {
      if(m.stage!==stage)continue;
      const pos=m.numbers.indexOf(number);
      if(pos<0)continue;
      all++;
      if(!m.clean)continue;
      const side=pos>>1,j=pos&1,v=m.sides[side],p=v.station[j],r=m.result.rows[side];
      partners.add(v.team[1-j]);
      leave+=+p.leave;autoPark+=+p.autoPark;telePark+=+p.telePark;
      penalties+=Number(!!(v.input.minor||v.input.major));
      swarm+=v.bonus[0];
      pivotal+=Number(p.telePark&&v.bonus[0]&&r.mobility-5<S.standard[0]);
      a.push(r.auto);t.push(r.tele);net.push(r.net);tips.push(r.tips);
    }
    return {number,all,used:net.length,partners:partners.size,leave,autoPark,telePark,
      net:median(net),auto:median(a),tele:median(t),tips:median(tips),penalties,
      swarm:stage==='Q'?swarm:null,pivotal:stage==='Q'?pivotal:null};
  }
  function find(index,extra,query) {
    const value=query.trim().toUpperCase();
    if(!/^(?:#[0-9]{1,7}|[A-Z0-9_-]{0,30})$/.test(value))return [];
    const team=/^#?[0-9]+$/.test(value)?Number(value.replace('#','')):null;
    return Object.keys(index).filter(code=>{
      const [region,date,type,roster]=index[code];
      if((type==='NonAdvancement')!==extra)return false;
      return team!==null?roster.includes(team):code.includes(value)||region.toUpperCase()===value;
    }).sort((a,b)=>index[b][1].localeCompare(index[a][1])||a.localeCompare(b));
  }
  function select(matches,stage,a,b,filter) {
    return matches.filter(m=>{
      if(m.stage!==stage)return false;
      const x=m.numbers.indexOf(a),y=m.numbers.indexOf(b);
      switch(filter) {
        case 'a':return x>=0;
        case 'b':return y>=0;
        case 'pair':return x>=0&&y>=0&&(x>>1)===(y>>1);
        case 'versus':return x>=0&&y>=0&&(x>>1)!==(y>>1);
        case 'flagged':return !m.clean;
        default:return true;
      }
    });
  }
  const reasons=p=>[p.dq&&'DQ',p.absent&&'неявка',p.off&&'вне поля',p.surrogate&&'доп. игра',
    p.conflict&&'проверьте отметки'].filter(Boolean).join(', ');
  const slot=p=>[p.leave&&'LEAVE',p.autoPark&&'AUTO PARK',p.telePark&&'PARK'].filter(Boolean).join(', ')||'—';
  function notes(event,stage,a,b,match) {
    const rows=[event.code+' · '+event.day+' · '+(stage==='Q'?'Квалификация':'Плей-офф'),
      event.extra?'Отдельная выборка NonAdvancement':'Основная выборка',
      'Данные FIRST FTC Events через FTCScout. Срез 26.12.2026. Только для некоммерческой работы.',
      'Сравнение только по матчам без особых отметок у всех четырёх участников.'];
    for(const id of [a,b]) {
      const p=profile(event.matches,id,stage);
      rows.push('','№ '+id+' · матчей для сравнения '+p.used+' из '+p.all+' · партнёров '+p.partners);
      if(!p.used)continue;
      rows.push('По станции команды · LEAVE '+p.leave+' · AUTO PARK '+p.autoPark+' · PARK '+p.telePark,
        'Медианы альянсов · AUTO '+p.auto+' · TELEOP '+p.tele+' · без штрафных очков '+p.net+' · TIP '+p.tips);
      if(stage==='Q')rows.push('SWARM '+p.swarm+' · без финального PARK этой станции был бы ниже порога в '+p.pivotal+' матчах.');
    }
    if(match) {
      rows.push('','Для разбора · '+match.label+' · '+match.url);
      if(!match.clean)rows.push('Этот матч исключён из сравнения.');
      match.sides.forEach((s,i)=>{
        rows.push((i?'Синие':'Красные')+' · '+s.total+' = AUTO '+s.auto+' + TELEOP '+s.tele+' + за нарушения соперника '+s.credit);
        s.station.forEach(p=>rows.push('№ '+p.number+' · '+slot(p)+(reasons(p)?' · '+reasons(p):'')));
      });
    }
    rows.push('','Вопросы перед совместной тренировкой','Кто отвечает за каждый коридор и кто уступает при задержке?',
      'Когда оба робота начнут возвращение в LOADING ZONE?','Как подадим сигнал о занятой зоне или потере связи?',
      'Кто проверит число элементов перед новым сбором?','',
      'Очки альянса не разделены между роботами. Сравнение не прогнозирует следующий матч.',
      'Источник и условия использования · https://ftcscout.org/api/terms');
    return rows.join('\n')+'\n';
  }
  T.scout={make,profile,select,find,reasons,slot,notes};
})();
