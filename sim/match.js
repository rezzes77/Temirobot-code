/* One deterministic recording drives field, camera, score, warnings and event navigation. */
(() => {
  'use strict';
  const T=window.Temi;
  const { $, $$, e, icon, btn, option, fill, desktop, name, key, view, pct, num, time, clamp, save, modal,
    close, notify, draw, message }=T;
  const samples=window.TEMIROBOT_EXAMPLES;
  const {ensure,validate,validateKey,example,enumList,sampleIndex,makeKey}=T.replay;
  async function calculate(a,signal) {
    validateKey(a);
    if (!desktop) return example(a);
    let res;
    try {
      res=await fetch('/api/run/'+key(a),{cache:'no-store', signal});
    } catch (err) {
      if (err.name==='AbortError') throw err;
      throw new Error('Нет ответа от локального симулятора. Откройте Start.command или Start.cmd заново.');
    }
    if (!res.ok) throw new Error('Не удалось рассчитать матч. Проверьте параметры и журнал в терминале.');
    const data=await res.json();
    ensure(key(makeKey(data))===key(a));
    return data;
  }

  let game=null, clock=0, end=158000, playing=false, active=true, queued=null;
  let raf=0, lastTick=0, painted=-1, lastFrame=-1, lastEvent=-1, sequence=0, request;
  const form=$('settings'), exampleChoice=$('sample-case');
  const flags={plan:true,trace:true,estimate:true,tags:true,eye:true};
  function routeIcon(id) {
    const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
    svg.setAttribute('viewBox','0 0 34 24');
    svg.setAttribute('aria-hidden','true');
    const road={CONSERVATIVE:'M4 19H18L30 5',BALANCED:'M4 19L13 7h10l7 12',
      NAVIGATION:'M4 19l8-13 10 12 8-13',PARKING:'M4 19 30 5'}[id];
    const path=document.createElementNS(svg.namespaceURI,'path');
    path.setAttribute('d',road); path.setAttribute('stroke','currentColor'); path.setAttribute('fill','none');
    path.setAttribute('stroke-width','1.8'); path.setAttribute('stroke-linejoin','round'); svg.append(path);
    const dots={CONSERVATIVE:[[4,19],[18,19],[30,5]],BALANCED:[[4,19],[13,7],[23,7],[30,19]],
      NAVIGATION:[[4,19],[12,6],[22,18],[30,5]],PARKING:[[4,19],[30,5]]}[id];
    for(const [x,y] of dots) {
      const circle=document.createElementNS(svg.namespaceURI,'circle');
      circle.setAttribute('cx',x);circle.setAttribute('cy',y);circle.setAttribute('fill','currentColor');
      circle.setAttribute('r',2.8);svg.append(circle);
    }
    return svg;
  }
  function profiles(root,group) {
    for (const id of enumList('profile')) {
      const input=e('input',{type:'radio',name:group,value:id,checked:id==='BALANCED'});
      $(root).append(e('label',{title:id+' · '+name.hint[id]},input,e('span',null,routeIcon(id),name.profile[id])));
    }
  }
  function shortLabel(a) {
    const [seed, side, kind, profile, variant, fault]=a;
    if (fault!=='NONE') return name.fault[fault];
    if (variant!=='BASE') return name.variant[variant];
    if (seed===27000002) return 'Поздний возврат';
    if (seed===27000074) return 'Отказ при смене CELL';
    return name.profile[profile]+' · '+name.side[side].toLowerCase();
  }
  const labelId=i=>i<0?'Загруженный JSON':shortLabel(samples[i]);
  const labelName=id=>id<4?(id<2?'R':'B')+(id%2+1):id===4?'R':id===5?'B':'';
  function showLibrary() {
    const list=e('div',null);
    for (const [i,a] of samples.entries()) {
      if (i===0 || i===8 || i===20 || i===27)
        list.append(e('h3',{class:'subhead'},i===0?'Профили и альянсы':i===8?'Сбои':i===20?'Условия':'Особые случаи'));
      list.append(e('button',{class:'example',onclick:()=>{close(); load(a.slice(0,6),true);}},
        e('span',null,e('strong',null,shortLabel(a)),e('small',null,a[0]+' · '+name.kind[a[2]]+' · '+name.profile[a[3]])),
        e('b',{class:'actor '+(a[1]==='RED'?'r':'b')},a[1]==='RED'?'R1':'B1'),icon('east')));
    }
    modal('Готовые повторы',list);
  }
  function updateSettings(g,imported=false) {
    const a=makeKey(g), idx=sampleIndex(a);
    if(desktop) {
      for(const f of ['side','profile','kind','variant','fault','seed']) form.elements[f].value=g[f];
      $('run').classList.remove('dirty');
      $('run').replaceChildren(icon('refresh'),'Рассчитать матч');
    } else {
      $('sample-info').replaceChildren(e('div',{class:'row'},e('strong',null,'№ '+a[0]),
        e('span',null,e('b',{class:'dot '+(g.main?'blue':'red')}),name.side[g.side])),
        e('span',null,name.kind[g.kind]+' · '+(imported?'Из файла':'Встроенный')));
      for(const input of $$('input', $('sample-profiles'))) input.checked=input.value===g.profile;
      if (exampleChoice.querySelector('option[value="-1"]')) exampleChoice.querySelector('option[value="-1"]').remove();
      if(idx===-1 || imported) exampleChoice.prepend(option('-1',labelId(-1)));
      exampleChoice.value=String(imported?-1:idx);
      $('sample-desc').replaceChildren(e('strong',null,name.hint[g.profile]),
        e('span',null,'Для произвольного старта и сочетаний сбоев запустите Start.command на Mac или Start.cmd на Windows.'));
    }
    $('robot-tag').textContent=labelName(g.main)+(imported?' · JSON':' · Модель');
    $('robot-tag').classList.toggle('blue-side',g.main===2);
  }
  const formKey=()=>[Number(form.elements.seed.value),form.elements.side.value,form.elements.kind.value,
    form.elements.profile.value,form.elements.variant.value,form.elements.fault.value];
  function setGame(data,initial,imported=false) {
    const next=validate(data);
    stop();
    game=next;
    end=game.frames.at(-1)[0]; clock=Math.min(initial,end);
    $('timeline').max=end;
    $('save-json').disabled=$('play').disabled=false;
    updateSettings(game,imported);
    const markers=[];
    for(const [t,i,who] of game.events) {
      const kind=game.names.event[i], issue=['FAULT','LOST_ACK','AUTO_STOP','DRIVER_STOP'].includes(kind);
      if (!issue && !(kind==='TIP' && who===game.main/2+4)) continue;
      const mark=e('i',{class:issue?'issue':''});mark.style.left=pct(t,end,3).replace(',','.');
      markers.push(mark);
    }
    $('marks').replaceChildren(...markers);
    const spans=$$('.segments span');
    spans[3].style.flex=String((end-98000)/1000);
    lastEvent=lastFrame=-1; painted=-1;
    message($('scenario-msg'));
    render(true);
    if(active && $('to-field').offsetWidth && $('arena').getBoundingClientRect().bottom<=0) returnToField();
  }
  async function load(a,preset=false,initial=0) {
    stop();
    const current=++sequence;
    request?.abort(); request=new AbortController();
    $('run').disabled=true;
    try {
      const data=await (preset?example(a):calculate(a,request.signal));
      if(current===sequence) setGame(data,initial);
    } catch(err) {
      if(current===sequence && err.name!=='AbortError') {
        message($('scenario-msg'),err.message);
        if(active && $('to-field').offsetWidth) $('scenario-msg').scrollIntoView({block:'nearest'});
        if(!game) message($('board-alert'),'Повтор недоступен. Откройте JSON или выберите другой сценарий.');
      }
    } finally { if(current===sequence) $('run').disabled=false; }
  }
  const issues=['LOST_ACK','EMPTY','UNKNOWN','BLOCK','DRIVER_STOP','AUTO_STOP','DETOUR','FAULT','CAMERA_LOST','VETO'];
  const important=['TIP','START','TELEOP','TRANSITION','OPEN','END','SETTLED','RESERVE'];
  function describe(a) {
    const [,code,who,v]=a,d=game.names,id=d.event[code], piece=' №'+(v+1);
    switch(id) {
      case 'START': return 'Старт AUTO';
      case 'TRANSITION': return 'Переход · 8 секунд';
      case 'TELEOP': return 'Старт TeleOp';
      case 'OPEN': return 'Открыт NECTAR для FLOWER';
      case 'END': return 'Конец TeleOp';
      case 'SETTLED': return 'Итоговый счёт'+(v?' · ещё '+v+' мс':'');
      case 'AUTO': return name.stage[d.stage[v]];
      case 'DETOUR': return 'Возврат · '+name.reason[d.reason[v]];
      case 'AUTO_STOP': return 'Стоп · '+name.reason[d.reason[v]];
      case 'AUTO_DONE': return 'План завершён';
      case 'GOAL': return 'К точке '+(v+1);
      case 'AUTO_ASSESSED': return 'LEAVE и PARK · +'+v;
      case 'TELE_ASSESSED': return 'PARK в TeleOp · +'+v;
      case 'IDLE': return 'Ожидание в зоне';
      case 'CONFIRM_LOAD': return 'Пересчёт · '+v+' из 4';
      case 'TARGET': return name.intent[d.intent[v]];
      case 'OFFER': return 'Запрос передачи №'+v;
      case 'ACK': return 'Ответ на запрос №'+v;
      case 'LOST_ACK': return 'Нет ответа №'+v;
      case 'ATTEMPT': return 'Попытка сбора'+piece;
      case 'PICK': return 'Подтверждён вход'+piece;
      case 'EMPTY': return 'Нет импульса'+piece;
      case 'UNKNOWN': return 'Неясна загрузка'+piece;
      case 'TRANSFER': return 'Передан мяч'+piece;
      case 'HIT': return 'Вход в CELL'+piece;
      case 'MISS': return 'Мимо цели'+piece;
      case 'TIP_PENDING': return 'HIVE в движении';
      case 'TIP': return 'TIP №'+v+' · +20';
      case 'RESERVE': return 'NECTAR в зоне'+piece;
      case 'FLOWER': return 'NECTAR в FLOWER '+(v+1);
      case 'BLOCK': return 'Препятствие';
      case 'DRIVER_STOP': return 'Стоп · геймпад отключён';
      case 'STOP': return 'Команды сняты';
      case 'FAULT': return name.fault[d.fault[v]];
      case 'RECOVER': return 'Конец воздействия';
      case 'CAMERA_LOST': return name.cam[d.camera[v]];
      case 'CAMERA_BACK': return 'Камера вернулась';
      case 'VETO': return 'Попытка отклонена';
      default: return 'Событие '+who;
    }
  }
  function eventButton(a) {
    const [at,i,actor]=a, id=game.names.event[i];
    const b=e('button',{class:'event'+(issues.includes(id)?' alert':''),onclick:()=>{
      if ($('dialog').open) close();
      jump(at);
    }}, e('time',null,time(at)), actor!==6 && e('b',{class:'actor '+([0,1,4].includes(actor)?'r':'b')},labelName(actor)),
    e('span',null,describe(a)||'Событие'));
    b.title='К моменту '+time(at);
    return b;
  }
  function relevant(a) {
    return a[2]===game.main || a[2]===6 || (a[2]===4+game.main/2 && important.includes(game.names.event[a[1]]));
  }
  function events() {
    if(!game) return;
    const list=e('div'), filters=e('div',{class:'filters'});
    function display(filter) {
      for(const b of filters.children) b.setAttribute('aria-pressed',String(b.dataset.value===filter));
      const selected=game.events.filter(a=>filter==='all'||(filter==='ours'?relevant(a):issues.includes(game.names.event[a[1]])));
      list.replaceChildren();
      if(!selected.length) list.append(e('p',{class:'callout'},'В этом повторе нет таких событий.'));
      let current=null;
      for(const a of selected) {
        const button=eventButton(a);
        if(a[0]<=clock) current=button;
        list.append(button);
      }
      if(current) current.classList.add('past');
      requestAnimationFrame(()=>{ if(current) current.scrollIntoView({block:'center'}); });
    }
    for(const [value,label] of [['ours','Temirobot'],['alerts','Предупреждения'],['all','Все роботы']]) {
      const control=btn(label,()=>display(value)); control.dataset.value=value; filters.append(control);
    }
    modal('История событий',filters,list);
    display('ours');
  }
  function indexAt(t) {
    const last=game.frames.length-1;
    return t>=end?last:Math.min(last-1, Math.floor(t/200));
  }
  const typeOfPiece=id=>id<40?'POLLEN':id<48?'Красный NECTAR':'Синий NECTAR';
  function lensDetails() {
    if(!game) return;
    const frame=game.frames[indexAt(clock)],s=frame[4],mode=game.names.camera[s[8]];
    const objects=s[20], visible=mode==='FLOOR'||mode==='TAG';
    const counts=objects.reduce((m,p)=>{
      const id=p[0],label=id<0?'AprilTag':typeOfPiece(id);
      m.set(label,(m.get(label)||0)+1);return m;
    },new Map());
    const rows=objects.map(([id,u,v,rad,q])=>[id<0?'ID '+(-id):typeOfPiece(id)+' №'+(id+1),u,v,rad,num(q)+'%']);
    const detail=visible && objects.length?T.layout.table(['В кадре','X','Y','r','Q'],rows,'Детали кадра'):
      e('p',{class:'callout'},visible?'Объекты не видны.':'Данные не используются. Предыдущие цели не подставляются.');
    const at=s[9]>=0?time(s[9]):'—',age=s[9]>=0?String(frame[0]-s[9])+' мс':'—';
    modal('Виртуальная камера · '+time(frame[0]),
      T.layout.info([['Режим',name.cam[mode]],['Время съёмки',at],['Возраст кадра',age],
        ...[...counts].map(([k,v])=>[k,String(v)])]),
      detail,e('p',{class:'note'},'Кадр 320 × 240. X растёт вправо, Y вниз. Радиус мяча или половина стороны метки r указаны в пикселях. Q задаёт модель видимости. Номер мяча действует только в этом повторе.'),
      e('p',{class:'callout'},'Метки перемещаются вместе с CELL. Пиксельные координаты сами по себе не задают положение робота на поле. Видимый мяч не считается собранным.'),
      btn('Где остальные мячи',inventoryDetails,'btn outline','field'));
  }
  function inventoryDetails() {
    const at=indexAt(clock),frame=game.frames[at],places=game.locations[at];
    const groups=[['Роботы',0],['FLOWER',1],['Верхние CELL',2],['Резерв',3],
      ['Поле',4],['Передача',5],['Падают',6],['Катятся',7],['Всего',-1]];
    const rows=groups.map(([label,id])=>{
      const counts=[0,0,0];
      for(const [k,place] of places) if(id<0 || place===id) counts[k<40?0:k<48?1:2]++;
      return [label,...counts,counts[0]+counts[1]+counts[2]];
    });
    const layer=(owner,partial)=>places.filter(p=>p[1]===1&&p[2]===owner&&(!partial || T.scoring.inFlower(p))).sort((a,b)=>a[3]-b[3])
      .map(p=>p[0]<40?'P':p[0]<48?'R':'B').join(' · ')||'Пусто';
    const custody=frame[1].map((r,i)=>[labelName(i),r[5],r[6]-r[5],r[6],r[9]?r[6]:r[7]+'–'+r[8]]);
    modal('Раскладка 56 мячей · '+time(frame[0]),
      T.layout.table(['Где','P','R','B','Всего'],rows,'Распределение элементов'),
      e('p',{class:'note'},'P — POLLEN, R и B — красный и синий NECTAR. В число мячей на поле включены обе зоны GARDEN.'),
      e('h3',null,'Загрузка и данные оператора'),
      T.layout.table(['Робот','P','NECTAR','Внутри','Учёт'],custody,'Загрузка по роботам'),
      e('p',{class:'note'},'«Внутри» известно только модели. В графе «Учёт» после потери сигнала остаётся диапазон до подтверждения.'),
      e('h3',null,'FLOWER от нижнего мяча вверх'),
      T.layout.table(['FLOWER','Вся стопка','В зачётном объёме'],
        ['Верхняя','Левая','Нижняя','Правая'].map((label,i)=>[label,layer(i,false),layer(i,true)]),'Мячи между кольцами'),
      e('p',{class:'note'},'При подсчёте берём только мячи, заходящие в объём между средним и верхним кольцами.'),
      btn('Разбор очков',scoreboard,'btn outline','score'));
  }
  function scoreboard() {
    if(!game) return;
    const f=game.frames[indexAt(clock)], p=f[3], final=clock>=end;
    const table=e('table',{class:'table score-table'}, e('thead',null,e('tr',null,
      e('th',null,'Показатель'),e('th',{class:'actor r'},'Красные'),e('th',{class:'actor b'},'Синие'))));
    const body=e('tbody');
    const row=(label,calc,cls)=>body.append(e('tr',{class:cls},e('th',{scope:'row'},label),...[0,1].map(i=>e('td',null,calc(p[i],i)))));
    row('LEAVE',a=>a[3]);
    row('PARK в AUTO',a=>a[4]);
    row('TIP в AUTO',a=>20*a[6]);
    row('Итого AUTO',a=>a[1],'subtotal');
    row('PARK в TeleOp',a=>a[5]);
    row('TIP в TeleOp',a=>20*a[7]);
    row('Верхняя CELL',a=>a[8]);
    row('Нижний NECTAR',a=>a[10]);
    row('Владение FLOWER',a=>a[9]);
    row('GARDEN',a=>a[11]);
    row('Итого TeleOp',a=>a[2],'subtotal');
    row('От нарушений соперника',a=>a[12]);
    row('Зафиксировано',a=>a[1]+a[5]+20*a[7]+a[12]);
    row(final?'Итог матча':'Проекция сейчас',a=>a[0],'subtotal');
    row('Мобильность',a=>a[3]+a[4]+a[5]);
    row('Число TIP',a=>a[6]+a[7]);
    if(game.kind==='QUALIFICATION') row('RP',(_,i)=>final?game.result.rp[i]:'—');
    table.append(body);
    const explanation=final?(game.kind==='QUALIFICATION'?'RP рассчитаны по порогам 16 очков мобильности, 4 и 7 TIP.':
        'В плей-офф нет RP. При ничьей нужна ещё одна игра.'):
      'Табло показывает, сколько очков уже зафиксировано. Проекция добавляет текущую раскладку CELL, FLOWER и GARDEN. PARK фиксируется в конце периода.';
    modal('Разбор счёта · '+time(clock),e('p',null,explanation), table, e('p',{class:'callout'},
      'В этом симуляторе нет судейских решений, штрафов и дисквалификаций. Счёт показывает результат двух роботов на каждой стороне.'),
      e('div',{class:'actions'},btn('Раскладка 56 мячей',inventoryDetails,'btn outline','field'),
        final&&btn('Пересчитать итог',()=>T.score.open(game),'btn primary','score')));
  }
  const statusRows=['Состояние','Позиция, см','Курс','Одометрия','Контроль','Сбор','CELL'];
  const measures=statusRows.map(label=>{
    const d=T.pair(label,'—'); $('readings').append(d);return d.lastChild;
  });
  function value(i,txt,style='') {
    const a=measures[i]; if (a.textContent!==txt) a.textContent=txt;
    if (a.className!==style) a.className=style;
  }
  function report(index) {
    const f=game.frames[index], t=f[0], d=game.names, b=f[1][game.main], o=f[4], h=f[2][game.main/2];
    const stop=d.state[b[3]]==='STOP', auto=t<30000;
    const state=stop && auto?name.reason[d.reason[o[15]]]:name.states[d.state[b[3]]];
    value(0,state,stop?'alert':'');
    value(1,num(b[0]/10,1)+' · '+num(b[1]/10,1));
    value(2,num(b[2]/10,1)+'°');
    const odometry=auto?(o[5]<0?'Потеряна':num(o[5]/10,1)+' см ошибки'):'Вне AUTO';
    value(3,odometry,(auto && (o[5]<0 || o[5]>80))?'alert':'');
    value(4,b[9]?b[6]+' из 4':'Неясно · '+b[7]+'–'+b[8],!b[9]?'alert':'');
    value(5,b[14]+' из '+b[15]+' попыток');
    value(6,(h[3]?'TIP…':h[1]+' в ячейке')+' · '+h[0]+' TIP');
    $('readings').title=auto?name.estimate[d.estimate[o[6]]]+' · оценка обновлена '+time(o[7]):'В TeleOp показано положение в модели.';
    for(let side=0;side<2;side++) {
      const p=f[3][side], el=$(side?'blue-score':'red-score');
      const fixed=p[1]+p[5]+20*p[7]+p[12];
      el.textContent=t===end?p[0]:fixed;
      el.parentNode.title='Разобрать счёт · с текущими мячами '+p[0];
    }
    const mainAuto=d.stage[o[14]];
    let warning='';
    if (auto && mainAuto==='STOP') warning='Стоп · '+name.reason[d.reason[o[15]]];
    else if (stop && t<157400) warning='Стоп · команды сняты';
    else if (!b[9]) warning='Сбор заблокирован до пересчёта';
    else if (o[19] && game.fault!=='NONE') warning=name.fault[game.fault];
    else if (auto && mainAuto==='PARK' && ['NO_VIEW','IMU_LIMIT','VETO','BUDGET'].includes(d.reason[o[15]]))
      warning='Парковка · '+name.reason[d.reason[o[15]]];
    else if (auto && mainAuto==='DONE' && !game.result.autoPark) warning='План завершён вне зоны';
    message($('board-alert'),warning);
    draw.camera(game,index);
    $('arena').setAttribute('aria-label','Поле, '+labelName(game.main)+' · '+state+', X '+num(b[0]/10,1)+', Y '+num(b[1]/10,1)+' см.');
  }
  function updateTime() {
    const at=clock, phase=at<30000?'AUTO':at<38000?'Переход':at<158000?'TeleOp':at<end?'Расчёт':'Итог';
    const left=at<30000?30000-at:at<38000?38000-at:at<158000?158000-at:0;
    $('clock').textContent=time(left);
    $('phase').textContent=phase;
    $('clock').parentNode.classList.toggle('warn',left>0 && left<=5000);
    $('elapsed').textContent=time(at);
    $('timeline').value=String(Math.round(at));
    $('timeline').setAttribute('aria-valuetext',phase+' · '+time(at));
    $('timeline').parentNode.style.setProperty('--progress',(at/end*100)+'%');
    const selected=at<30000?'0':at<38000?'30000':at<98000?'38000':at<158000?'98000':'end';
    for(const item of $$('.jump button')) item.classList.toggle('active',item.dataset.at===selected);
    const list=game.events;
    let lo=0,hi=list.length;
    while (lo<hi) { const mid=(lo+hi)>>1; if (list[mid][0]<=at) lo=mid+1; else hi=mid; }
    if(lastEvent===lo) return;
    lastEvent=lo;
    const recent=[];
    for(let i=lo-1;i>=0 && recent.length<6;i--) if (relevant(list[i])) recent.push(eventButton(list[i]));
    if (!$('recent').contains(document.activeElement)) $('recent').replaceChildren(...recent);
  }
  function render(force=false) {
    if(!game || !active || $('match').hidden) return;
    const idx=indexAt(clock), frame=game.frames[idx], next=game.frames[idx+1];
    const f=next?clamp((clock-frame[0])/(next[0]-frame[0]),0,1):0;
    if (force || painted!==Math.floor(clock/100)) {
      updateTime(); painted=Math.floor(clock/100);
    }
    if(force || lastFrame!==idx) { report(idx); lastFrame=idx; }
    draw.field(game,idx,f,flags);
  }
  function stop() {
    if(!playing) return;
    cancelAnimationFrame(raf); playing=false;
    $('play').replaceChildren(icon('play'));
    $('play').setAttribute('aria-label','Запустить повтор'); $('play').title='Запустить повтор (пробел)';
  }
  function tick(now) {
    if (!playing) return;
    if(now-lastTick>=30) {
      clock=Math.min(end,clock+(now-lastTick)*Number($('speed').value));
      lastTick=now; render();
      if(clock>=end) { stop(); return; }
    }
    raf=requestAnimationFrame(tick);
  }
  function toggle() {
    if (!game) return;
    if (playing) { stop(); return; }
    if(clock>=end) clock=0;
    playing=true; lastTick=performance.now();
    $('play').replaceChildren(icon('pause'));
    $('play').setAttribute('aria-label','Пауза'); $('play').title='Пауза (пробел)';
    raf=requestAnimationFrame(tick);
  }
  function jump(t) {
    if(!game) return;
    stop(); clock=clamp(t,0,end); render(true);
  }
  function expand(force) {
    const full=document.body.classList.toggle('expanded',force??!document.body.classList.contains('expanded'));
    $('enlarge').replaceChildren(icon(full?'shrink':'expand'));
    $('enlarge').setAttribute('aria-label',full?'Свернуть поле':'Развернуть поле');
    $('enlarge').title=full?'Свернуть поле (Escape)':'Развернуть поле';
    for (const el of [document.querySelector('.top'),...$$('.match-grid>aside')]) if(el) el.inert=full;
    render(true);
  }
  function loadFile() {
    $('json-file').click();
  }
  function section(selector) {
    const panel=document.querySelector(selector);
    panel.focus({preventScroll:true});panel.scrollIntoView({block:'start'});
  }
  function returnToField(){ section('.stage'); }
  function init() {
    profiles('profiles','profile'); profiles('sample-profiles','replay-profile');
    fill($('condition'),name.variant); fill($('failure'),name.fault);
    for(let i=0;i<samples.length;i++) exampleChoice.append(option(String(i),labelId(i)));
    form.hidden=!desktop; $('offline').hidden=desktop;
    $('examples').onclick=$('open-library').onclick=$('to-examples').onclick=showLibrary;
    $('to-controls').onclick=()=>section('.controls');
    $('to-telemetry').onclick=()=>section('.monitor');
    $('to-field').onclick=returnToField;
    exampleChoice.onchange=()=>{
      const id=Number(exampleChoice.value);
      if (id>=0) load(samples[id].slice(0,6),true);
    };
    $('sample-profiles').onchange=ev=>{
      const profile=ev.target.value;
      let preset=samples.find(a=>a[3]===profile && a[1]===game?.side && a[4]==='BASE' && a[5]==='NONE');
      if(!preset) preset=samples.find(a=>a[3]===profile);
      load(preset.slice(0,6),true);
    };
    form.onsubmit=ev=>{ ev.preventDefault(); load(formKey()); };
    const pending=()=> {
      if (!game || !desktop) return;
      const dirty=key(formKey())!==key(makeKey(game));
      $('run').replaceChildren(icon('refresh'),dirty?'Применить и рассчитать':'Рассчитать матч');
      $('run').classList.toggle('dirty',dirty);
      if(dirty) stop();
    };
    form.addEventListener('input',pending);
    $('dice').onclick=()=>{
      $('seed').value=String(1+Math.floor(Math.random()*999999998)); pending();
    };
    $('play').onclick=toggle;
    $('rewind').onclick=()=>jump(0);
    $('prev').onclick=()=>jump(clock-1000);
    $('next').onclick=()=>jump(clock+1000);
    $('timeline').oninput=ev=>jump(Number(ev.target.value));
    for(const el of $$('.jump button')) el.onclick=()=>jump(el.dataset.at==='end'?end:Number(el.dataset.at));
    $('all-events').onclick=events;
    $('inspect-lens').onclick=lensDetails;
    for(const id of ['points-red','points-blue','score-open']) $(id).onclick=scoreboard;
    $('enlarge').onclick=()=>expand();
    $('layers').onclick=()=>{
      const show=$('layer-box').hidden;
      $('layer-box').hidden=!show;
      $('layers').setAttribute('aria-expanded',String(show));
    };
    document.addEventListener('pointerdown',ev=>{
      if(!$('layer-box').hidden && !$('layer-box').contains(ev.target) && !$('layers').contains(ev.target)) $('layers').click();
    });
    for(const [id,prop] of Object.entries({true:'trace',plan:'plan',est:'estimate',eye:'eye',tags:'tags'})) {
      const item=$('line-'+id);
      item.onchange=()=>{ flags[prop]=item.checked; render(true); };
    }
    $('save-json').onclick=()=>{ if (game) save('Temirobot-'+makeKey(game).join('-')+'.json',JSON.stringify(game)); };
    $('load-json').onclick=loadFile;
    $('json-file').onchange=async ev=>{
      const file=ev.target.files[0]; ev.target.value='';
      if(!file) return;
      stop(); request?.abort(); const current=++sequence;
      $('run').disabled=false;
      try {
        if(file.size>3*1024*1024) throw new Error('Для повтора выберите JSON размером не больше 3 МиБ.');
        const data=JSON.parse(await file.text());
        if(current===sequence) { setGame(data,0,true); notify('Открыт локальный повтор № '+data.seed); }
      } catch(err) {
        if(current===sequence) message($('scenario-msg'),err instanceof SyntaxError?'Файл не читается как JSON.':err.message);
      }
    };
    window.addEventListener('temi:pause',stop);
    document.addEventListener('visibilitychange',()=>{ if(document.hidden) stop(); });
    document.addEventListener('keydown',ev=>{
      if(!active || $('dialog').open || ev.altKey || ev.ctrlKey || ev.metaKey) return;
      if(ev.key==='Escape') {
        if(!$('layer-box').hidden) $('layers').click();
        else if(document.body.classList.contains('expanded')) expand(false);
        return;
      }
      if(ev.target.closest('input,select,textarea,[contenteditable]')) return;
      if(ev.code==='Space' && ev.target.closest('button,a')) return;
      if(ev.code==='Space') toggle();
      else if(ev.key==='ArrowLeft') jump(clock-(ev.shiftKey?200:1000));
      else if(ev.key==='ArrowRight') jump(clock+(ev.shiftKey?200:1000));
      else if(ev.key==='Home') jump(0);
      else if(ev.key==='End') jump(end);
      else return;
      ev.preventDefault();
    });
    new ResizeObserver(()=>render(true)).observe($('arena'));
    new ResizeObserver(()=>{ if(game && active && !$('match').hidden) draw.camera(game,indexAt(clock)); }).observe($('lens'));
    const first=queued || [[27000000,'RED','QUALIFICATION','BALANCED','BASE','NONE'],3200];
    queued=null;
    load(first[0],false,first[1]);
  }
  function openScenario(a,t=0) {
    let desired=a.slice(0,6);
    if (!desktop && sampleIndex(desired)<0) {
      const near=samples.find(p=>p[5]===a[5] && p[4]===a[4] && p[3]===a[3]) ||
        samples.find(p=>p[5]===a[5] && p[4]===a[4]);
      if (!near) { notify('Для этого сочетания запустите симулятор Java.'); return false; }
      const chosen=near.slice(0,6);
      modal('Доступен другой пример',e('p',null,'Для выбранного сочетания запустите Start.command или Start.cmd. Сейчас можно открыть встроенный пример с этими условиями.'),
        btn(shortLabel(chosen)+' · '+name.profile[chosen[3]],()=>{close();openScenario(chosen,t);},'btn primary'));
      return false;
    }
    if(!T.match.ready) queued=[desired,t];
    else load(desired,false,t);
    view('match'); return true;
  }
  T.match={init, openScenario, showLibrary, validate, example, setGame, makeKey, scoreboard, events,
    show(){ active=true; render(true); },hide(){ active=false; stop(); if(document.body.classList.contains('expanded')) expand(false); }};
  T.modules.match=T.match;
})();
