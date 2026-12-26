/* Live T5 training. The browser holds only the input recording and rendered samples.
 * Java on loopback calculates the practice lane. There is no hardware output API.
 */
(() => {
  'use strict';
  const T=window.Temi,D=T.drill,C=T.crewText,demo=window.TEMIROBOT_LIVE;
  const {$,e,btn,option,icon,save,message,time,num,desktop,viewIntro}=T;
  const {group,info,subtitle,note,block}=T.layout;
  const id=key=>$('live-'+key);
  const set=(key,s)=>{const a=id(key),v=String(s);if(a.textContent!==v)a.textContent=v;};
  const el=(tag,key,text='')=>e(tag,{id:'live-'+key},text);
  const cap=(key,title,fn,style='btn outline',glyph)=>{const b=btn(title,fn,style,glyph);b.id='live-'+key;return b;};
  const selector=(key,title,values)=>e('label',null,title,e('select',{id:'live-'+key},
    ...Object.entries(values).map(([id,s])=>option(id,s))));
  const metric=(key,title)=>e('div',null,e('dt',null,title),el('dd',key));
  let active=false, phase='idle',clock,now,session=null,sending=false,sentAt=0,lastSent=0;
  let code=demo.code,trace=demo.trace,index=0,frame=trace.frames[0],playing=false,token=0;
  let input=[],trail=[],stopNote='',lost=false,lastPaint=0,mandatory=0,usb=false,unsaved=false;
  const held=new Set();
  const stopped=()=>phase!=='run'&&phase!=='closing';
  const padNames=['gp1','gp2'];
  const fault=msg=>message(id('error'),msg);
  const wall=()=>performance.now();
  function status() {
    const idle=phase==='idle',run=phase==='run';
    id('settings').hidden=!desktop||!stopped();
    id('footer').hidden=!idle;
    id('replay').hidden=!idle||!trace;
    id('interrupts').hidden=!run;
    id('report').hidden=!idle||!trace;
    id('start').disabled=!idle;
    id('pads').disabled=!idle;
    id('save').disabled=!idle||!code;
    id('download').disabled=id('inspect').disabled=!idle||!trace;
    id('open').hidden=!desktop;
    id('record').textContent=run?'Идёт тренировка':phase==='closing'?'Остановка':phase==='load'?'Загрузка':
      !trace?'Прервано':code===demo.code?'Пример · повтор':'Ваш повтор';
    id('stage').classList.toggle('running',run);
    id('close').disabled=!run;
  }
  async function call(path,body) {
    const signal=new AbortController(),alarm=setTimeout(()=>signal.abort(),path===''?3000:9000);
    try {
      const r=await fetch('/api/drill'+path,{method:'POST',body,signal:signal.signal,
        headers:{'Content-Type':'text/plain','X-Temirobot-Practice':'yes'}});
      if(!r.ok) throw new Error([400,413].includes(r.status)?'Запись DL1 повреждена или не завершена.':
        'Ошибка локальной модели. Прогон остановлен.');
      if(path==='/csv') return await r.text();
      const result=await r.json();
      if(result.format!=='DL1'||result.limit!==D.LIMIT||
          (path==='')!==!!result.frame||(path==='/review'&&!result.frames?.at(-1).stopped))
        throw new Error('Обновите страницу после перезапуска Java.');
      return result;
    } catch(err) {
      if(err.name==='AbortError'||err instanceof TypeError)
        throw new Error('Нет ответа от локального Java. Откройте симулятор заново через Start.command или Start.cmd.');
      throw err;
    } finally {clearTimeout(alarm);}
  }

  function draw() {
    if(!active||!frame)return;
    const all=trace?trace.frames.slice(0,index+1):trail;
    T.draw.lane(id('lane'),frame,all);
    const tag=frame.mode==='APRILTAG',targets=frame.targets.map(([k,u,v,d])=>[tag?-k:0,u,v,d/2]);
    T.draw.projection(id('lens'),frame.age>=0,tag,targets,frame.sticker==='STABLE',C.camera[frame.camera]||'Нет данных');
  }
  function paint(f,result) {
    frame=f;
    const terminal=f.stopped,remaining=Math.max(0,120000-f.time);
    set('phase',C.phases[f.state]||f.state);
    let hint=C.advise(f);
    if(f.reason==='BOTH_PRESS_A')hint='Вместе нажмите F и U на клавиатуре или A на обоих пультах. Затем отпустите обе кнопки.';
    if(f.reason==='RELEASE_BOTH')hint='Отпустите кнопки на обоих пультах. Дождитесь подтверждения на экране.';
    if(f.reason==='CONTROL'&&f.drive&&!f.power.slice(0,4).some(Boolean))
      hint='Ход разрешён. Держите E и нажмите W, чтобы поехать вперёд. На пульте отклоните левый стик.';
    else if(f.reason==='CONTROL'&&!f.drive&&!f.consent&&f.known&&f.inside===f.count)
      hint='Сначала зажмите E при стике в центре. На GP1 это '+(f.mirror?'LB':'RB')+'. Дождитесь разрешения хода.';
    set('hint',terminal&&stopNote?stopNote:hint);
    set('code',f.event||f.reason);
    set('time',time(remaining));set('stamp',time(f.time));
    set('format',(f.mirror?'Зеркально':'Стандарт')+' · '+C.modes[f.mode]);
    set('inside',f.inside);set('tray',f.tray);set('known',f.known?f.count:'?');set('pending',f.proposed);
    set('location',num(f.pose[0]/10,1)+' × '+num(f.pose[1]/10,1)+' см · '+num(f.pose[2]/10,1)+'°');
    set('sight',f.seen>=0?(f.mode==='APRILTAG'?'Меток ':'Мячей ')+f.seen+' · '+f.age+' мс':'Виртуальная камера');
    const [one,two,x,y]=f.pads;
    set('one',C.buttons(one)+(x||y?' · '+x+' / '+y:''));set('two',C.buttons(two));
    set('load',f.gate?'Заслонка разрешена':'Заслонка закрыта для команд');
    set('path',(trace?'Весь путь ':'Пройдено ')+num(result.pathMm/10,1)+' см');
    id('numbers').classList.toggle('bad',f.known&&f.inside!==f.count);
    id('hintbox').classList.toggle('warn',terminal||/CONFLICT|CANCEL|RECOUNT|FULL|FIRST|LIMIT|RELEASE_X|LOST/.test(f.reason));
    id('time').classList.toggle('near',remaining<=10000);
    for(let j=0;j<5;j++) {
      const value=Math.round(f.power[[0,1,4,5,6][j]]/10), bar=id('bar-'+j);
      set('power-'+j,(value>0?'+':'')+value+'%');
      bar.style.width=Math.abs(value)/2+'%';
      bar.style.left=(value<0?50+value/2:50)+'%';
      bar.classList.toggle('negative',value<0);
    }
    if(trace) {
      id('slider').value=index;id('slider').setAttribute('aria-valuetext',time(f.time));
    } else if(!trail.length||f.time-trail.at(-1).time>=100) trail.push(f);
    draw();
  }
  function pause() {
    playing=false;
    cancelAnimationFrame(token);
    id('play').replaceChildren(icon('play'),'Смотреть');
  }
  function goto(n) {
    if(!trace)return;
    index=Math.max(0,Math.min(n,trace.frames.length-1));
    paint(trace.frames[index],trace);
  }
  function playback() {
    if(playing) {pause();return;}
    if(!trace||phase!=='idle')return;
    if(index===trace.frames.length-1)goto(0);
    playing=true;id('play').replaceChildren(icon('pause'),'Пауза');
    const start=wall()-frame.time;
    function update(t) {
      if(!playing)return;
      let i=index;
      while(i+1<trace.frames.length&&trace.frames[i+1].time<=t-start) i++;
      if(i!==index)goto(i);
      if(i===trace.frames.length-1)pause();else token=requestAnimationFrame(update);
    }
    token=requestAnimationFrame(update);
  }
  function install(value,data,last=false) {
    trace=data;code=value;
    id('slider').max=trace.frames.length-1;
    const end=data.frames.at(-1);
    id('summary').replaceChildren(info([
      ['Время прогона',num(end.time/1000,2)+' с'],['Отмена кнопкой B',data.cancels],
      ['Конфликты кнопок',data.conflicts],['Попыток сбора',end.attempts],
      ['Пересчётов',data.checks],['Ошибочных пересчётов',data.wrong],
      ['Расхождение с моделью',num(data.mismatchMs/1000,2)+' с'],['Мячей в лотке',end.tray]]));
    goto(last?trace.frames.length-1:0);
  }
  function allowReplace(fn) {
    if(phase!=='idle')return;
    if(!unsaved) {fn();return;}
    T.modal('Заменить текущий повтор?',e('p',null,'Прогон пока хранится в этой вкладке. Сохраните DL1, если хотите открыть его позже.'),
      group('actions',btn('Вернуться',T.close),btn('Сохранить DL1',()=>{download();T.close();},'btn outline'),
        btn('Заменить',()=>{T.close();fn();},'btn primary')));
  }
  function download() {
    if(!code||phase!=='idle')return;
    save('Duo-'+(trace?.frames.at(-1)?.time??'partial')+'.dl1',code+'\n','text/plain');
    unsaved=false;
  }
  async function readFile(file) {
    if(!file||phase!=='idle'||!desktop)return;
    pause();fault();phase='load';status();
    try {
      if(file.size>D.bytes)throw new Error('Запись DL1 больше 220 000 байт.');
      const value=D.read(await file.text()),data=await call('/review',value);
      stopNote='';unsaved=false;install(value,data);
    } catch(err) {fault(err.message);}
    finally {phase='idle';status();}
  }
  async function csv(open) {
    if(!trace||phase!=='idle')return;
    pause();fault();phase='load';status();
    try {
      const data=desktop?await call('/csv',code):await T.replay.bundled(demo.csv).text();
      const filename='SIM_LIVE_'+trace.frames.at(-1).time+'.csv';
      T.reader.parse(data);
      if(!open)save(filename,data,'text/csv');
      else if(active) {
        const target=T.modules.log;
        if(!target.ready){target.init();target.ready=true;}
        target.load(data,filename,true);T.view('log');
      }
    } catch(err) {fault(err.message);}
    finally {phase='idle';status();}
  }

  // Selectors are populated only on user request. Gamepad labels/IDs stay out of exports.
  function devices() {
    if(typeof navigator.getGamepads!=='function')throw new Error('Этот браузер не показывает геймпады. Выберите клавиатуру.');
    try {return Array.from(navigator.getGamepads());}
    catch {throw new Error('Разрешите доступ к геймпадам в браузере или выберите клавиатуру.');}
  }
  function identify() {
    if(!desktop||phase!=='idle')return;
    fault();
    try {
      const list=devices().filter(g=>g?.connected&&g.mapping==='standard');
      for(const key of padNames) {
        const menu=id(key),previous=menu.value;
        menu.replaceChildren(option('key','Клавиатура'),...list.map(g=>option(g.index,'Геймпад '+(g.index+1))));
        if(list.some(g=>String(g.index)===previous))menu.value=previous;
      }
      if(!list.length)fault('Нажмите и отпустите кнопку на каждом стандартном геймпаде и повторите поиск.');
      else T.notify('Выберите источник для каждого водителя. Доступно геймпадов — '+list.length+'.');
    } catch(err){fault(err.message);}
  }
  function selected() {
    const indices=padNames.map(k=>id(k).value);
    if(indices[0]!=='key'&&indices[0]===indices[1])throw new Error('Выберите два разных геймпада.');
    const list=indices.every(k=>k==='key')?[]:devices();
    return indices.map((key,i)=>{
      if(key==='key')return null;
      const g=list[Number(key)];
      if(!g||g.index!==Number(key))throw new Error('Геймпад GP'+(i+1)+' недоступен. Обновите список.');
      if(!D.neutral(D.sample(g,!!i)))throw new Error('GP'+(i+1)+' должен быть в нейтрали перед запуском.');
      return {at:g.index,name:g.id};
    });
  }
  function inputs() {
    const mirror=session.changes.startsWith('DL1 MIRROR '),list=input.some(Boolean)?devices():[];
    const both=input.map((g,i)=>{
      if(!g)return D.keyboard(held,!!i,mirror);
      const pad=list[g.at];
      if(!pad?.connected||pad.index!==g.at||pad.id!==g.name) {
        const error=new Error('Отключён GP'+(i+1)+'. Тренировка завершена.');
        error.reason=i?'PAD2':'PAD1';throw error;
      }
      return D.sample(pad,!!i);
    });
    if(mandatory&1)both[0].mask|=2;
    if(mandatory&2)both[1].mask|=2;
    return D.row(...both,usb);
  }
  function forgetKeys() {held.clear();mandatory=0;}
  function failure(err) {
    cancelAnimationFrame(clock);forgetKeys();
    if(session) {
      session.finish();
      code=session.text();
      frame=null;trace=null;
      const c=id('lane'),p=id('lens');
      for(const a of [c,p])a.getContext('2d').clearRect(0,0,a.width,a.height);
      for(let i=0;i<5;i++){set('power-'+i,'—');id('bar-'+i).style.width='0';}
      set('phase','Нет связи');set('code','STOP');set('hint','Сохраните DL1 и откройте запись после перезапуска.');
      set('sight','Нет данных');set('one','—');set('two','—');set('load','Расчёт остановлен');
    }
    phase='idle';session=null;input=[];sending=false;status();fault(err.message);
  }
  async function push() {
    if(sending||!session)return;
    sending=true;
    const ending=phase==='closing',body=session.text();
    lastSent=session.ms;sentAt=wall();
    try {
      const result=await call(ending?'/review':'',body);
      sending=false;
      if(ending) {
        session=null;input=[];phase='idle';
        install(body,result,true);
        status();
      } else if(phase==='closing') push();
      else if(phase==='run') {
        if(result.frame.stopped||result.frame.time!==lastSent)
          throw new Error('Время сценария изменилось. Прогон прерван.');
        paint(result.frame,result);
      }
    } catch(err) {failure(err);}
  }
  function conclude(reason='STOP',caption='') {
    if(phase!=='run')return;
    phase='closing';forgetKeys();cancelAnimationFrame(clock);
    session.finish(reason);stopNote=caption;
    code=session.text();status();push();
  }
  function step() {
    if(phase!=='run')return;
    const t=wall();
    if((sending&&t-sentAt>500)||t-lastPaint>120) {
      conclude('GAP','Пауза в браузере или ответе Java. Виртуальный прогон завершён.');return;
    }
    lastPaint=t;
    if(t-now-session.ms>=20) {
      try {
        session.write(t-now,inputs());mandatory=0;
      } catch(err){conclude(err.reason||'STOP',err.message);return;}
      if(session.done){conclude();return;}
      if(session.ms-lastSent>=40)push();
    }
    clock=requestAnimationFrame(step);
  }
  async function begin() {
    if(!desktop||phase!=='idle'||!active)return;
    pause();fault();forgetKeys();lost=false;
    phase='load';status();
    try {
      input=selected();
      const fresh=new D.Recording(id('layout').value==='mirror',id('mode').value);
      const result=await call('',fresh.text());
      if(lost||!active||document.hidden)throw new Error('Окно потеряло фокус. Нажмите «Старт» ещё раз.');
      input=selected();
      usb=false;id('usb').textContent='Обрыв камеры';id('usb').disabled=id('mode').value==='OFF';
      stopNote='';session=fresh;trace=null;code='';unsaved=true;trail=[];
      phase='run';status();
      id('stage').focus({preventScroll:true});
      id('stage').scrollIntoView({block:'nearest',behavior:'instant'});
      paint(result.frame,result);
      lastSent=0;now=lastPaint=wall();clock=requestAnimationFrame(step);
    } catch(err) {failure(err);}
  }
  function leave() {
    lost=true;
    pause();conclude('STOP','Окно потеряло фокус. Для новой попытки нажмите «Старт».');
  }
  function key(ev) {
    if(phase!=='run')return;
    if(ev.type==='keydown'&&ev.code==='Escape') {
      ev.preventDefault();conclude();return;
    }
    if(ev.altKey||ev.ctrlKey||ev.metaKey) {leave();return;}
    if(!D.allowed.has(ev.code))return;
    ev.preventDefault();
    if(ev.type==='keyup')held.delete(ev.code);
    else if(!ev.repeat) {
      held.add(ev.code);
      if(ev.code==='KeyR'&&!input[0])mandatory|=1;
      if(ev.code==='KeyP'&&!input[1])mandatory|=2;
    }
  }
  function disconnect(ev) {
    if(phase!=='run')return;
    const who=input.findIndex(g=>g?.at===ev.gamepad.index);
    if(who>=0)conclude(who?'PAD2':'PAD1','Потеря GP'+(who+1)+'. Для продолжения создайте новый прогон.');
  }
  function controls() {
    const card=(number,actions)=>group('pad-cheat',e('h3',null,number),
      ...actions.map(([k,role])=>e('div',null,e('kbd',null,k),e('span',null,role))));
    return group('live-keys',
      card('GP1 · шасси',[['F','A · подтверждение'],['E','Кнопка хода'],['WASD','Стик'],['Q','Точный ход'],['R','B · отмена']]),
      card('GP2 · механизмы',[['U','A · подтверждение'],['J K','Сбор / назад'],['← → ↓','Счёт / принять'],['↑ O I','Домой / Y / X'],['P','B · отмена']]));
  }
  function commands() {
    return group('live-motors',...['FL','FR','Сбор','Л. ролик','П. ролик'].map((k,i)=>e('div',null,
      e('span',null,k),e('span',{class:'live-scale'},el('i','bar-'+i)),el('b','power-'+i))));
  }
  function station() {
    return e('section',{class:'live-stage',id:'live-stage',tabindex:-1,'aria-label':'Виртуальная полоса T5'},
      group('live-clock',el('strong','time'),el('span','record'),el('span','format'),el('span','path'),
        group('actions',cap('close','STOP · Esc',()=>conclude(),'btn primary'))),
      group('live-main',
        e('figure',{class:'live-track'},e('canvas',{id:'live-lane',role:'img','aria-label':'Учебная полоса, шасси и мячи'}),
          el('figcaption','location')),
        group('live-mid',
          e('div',{id:'live-hintbox'},group('row flow',el('strong','phase'),el('code','code')),el('p','hint')),
          group('live-emphasis',e('div',null,'GP1',el('b','one')),e('div',null,'GP2',el('b','two'))),
          controls(),
          e('div',{class:'actions',id:'live-interrupts'},cap('usb','Обрыв камеры',()=>{
            usb=!usb;set('usb',usb?'Вернуть камеру':'Обрыв камеры');
          }),cap('lost','Потеря GP2',()=>conclude('PAD2')),cap('delay','Пауза 160 мс',()=>conclude('GAP')))),
        group('live-side',
          group('live-view',e('canvas',{id:'live-lens',role:'img','aria-label':'Виртуальная проекция с камеры'}),el('span','sight')),
          e('dl',{id:'live-numbers'},metric('known','Учтено'),metric('pending','Ввод'),metric('inside','Внутри'),metric('tray','Лоток')),
          commands(),el('span','load'))));
  }

  function settings() {
    return e('div',{id:'live-settings'},
      selector('gp1','GP1 · водитель',{key:'Клавиатура'}),selector('gp2','GP2 · оператор',{key:'Клавиатура'}),
      selector('layout','Раскладка',{std:'Стандарт',mirror:'Зеркально'}),
      selector('mode','Камера',{COLORS:'Цвета',APRILTAG:'AprilTag',OFF:'Выкл.'}),
      cap('pads','Найти пульты',identify,'btn outline','duo'),cap('start','Старт',()=>allowReplace(begin),'btn primary','play'));
  }
  function playbackBar() {
    return e('div',{id:'live-replay'},
      cap('play','Смотреть',playback,'btn primary','play'),
      e('input',{type:'range',id:'live-slider',min:0,max:1,step:1,'aria-label':'Момент повтора',
        oninput:ev=>{pause();goto(+ev.target.value);}}),e('output',{id:'live-stamp',for:'live-slider'}));
  }
  function footer() {
    const file=e('input',{type:'file',accept:'.dl1,.txt',id:'live-file',hidden:true,onchange:()=>{
      const item=file.files[0];file.value='';if(item)allowReplace(()=>readFile(item));
    }});
    return e('div',{class:'actions',id:'live-footer'},file,cap('open','Открыть DL1',()=>file.click(),'btn outline','library'),
      cap('save','Сохранить DL1',download),cap('download','Скачать CSV',()=>csv(false)),
      cap('inspect','В журнал',()=>csv(true),'btn outline','pulse'),
      cap('demo','Пример',()=>allowReplace(()=>{pause();stopNote='';fault();unsaved=false;install(demo.code,demo.trace);status();})));
  }
  function guide() {
    return block(subtitle('Первый проезд'),
      e('ol',{class:'live-guide'},
        e('li',null,'Для общей клавиатуры нажмите «Старт». Вдвоём нажмите F и U, затем отпустите обе. На двух пультах используйте две A.'),
        e('li',null,'Сверьте мячи в модели. После паузы в нейтрали нажмите ↓, чтобы подтвердить пустой отсек.'),
        e('li',null,'Зажмите E. Дождитесь «Ход разрешён». Двигайтесь вперёд на W и удерживайте J для сбора. Отпустите всё у первого мяча.'),
        e('li',null,'Сверьте число мячей. Выберите его стрелками ← → и подтвердите ↓. Проверьте отмену с R или P. Клавиша Esc завершает прогон.')),
      note('На пультах в обычной раскладке ход GP1 и сбор GP2 назначены на RB, точность на LT, реверс на LB. В зеркальной поменяйте RB и LB, LT и RT. Клавиатура сохраняет действия.'),
      note('При первом подключении нажмите и отпустите по кнопке, выберите «Найти пульты» и назначьте номера. Поддерживается раскладка браузера standard. Подключение к роботу отсутствует.'),
      e('a',{href:'#crew',class:'link'},'Пройти по шагам с подсказками'));
  }
  T.modules.live={init(){
    const title=viewIntro('Живая тренировка','Одна полоса, два водителя и 120 секунд. Остановка за 0,5 с до конца.',null);
    title.append(e('a',{href:'#crew',class:'btn outline'},icon('duo'),'Уроки Duo'));
    $('live').append(title,settings());
    if(!desktop)$('live').append(e('p',{class:'callout'},'Здесь доступен пример повтора. Для живой тренировки запустите Start.command на Mac или Start.cmd в Windows.'));
    $('live').append(
      e('p',{id:'live-error',class:'error',role:'alert',hidden:true}),station(),playbackBar(),footer(),
      group('two-wide',guide(),e('section',{class:'block',id:'live-report'},
        subtitle('Весь прогон'),el('div','summary'),
        note('Счёт оператора проверяется по состоянию виртуальной модели. На пульте таких данных нет. Учебный лоток не даёт очков матча.'))));
    install(code,trace);status();
    const ro=new ResizeObserver(draw);ro.observe(id('lane'));ro.observe(id('lens'));
    addEventListener('blur',leave);addEventListener('pagehide',leave);addEventListener('temi:pause',leave);
    document.addEventListener('visibilitychange',()=>{if(document.hidden)leave();});
    if(desktop) {
      addEventListener('keydown',key,true);addEventListener('keyup',key,true);
      addEventListener('gamepaddisconnected',disconnect);
    }
  },show(){active=true;draw();},hide(){active=false;leave();}};
})();
