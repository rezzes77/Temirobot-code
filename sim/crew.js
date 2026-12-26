/* T5 practice. Only the Java simulator resolves virtual requests. No Gamepad, Bluetooth or USB APIs. */
(() => {
  'use strict';
  const T=window.Temi;
  const { $, $$, e, icon, btn, option, message, clamp, num, save, modal, close, desktop, name, viewIntro }=T;
  const { group, note, block, info, subtitle }=T.layout;
  const lessons=window.TEMIROBOT_CREW;
  const titles=['Сбор и пересчёт','Отмена обоими водителями','Камера и потеря GP2',
    'Ручная подача в лоток','Пауза в цикле','Лимит TeleOp'];
  const focus=[11,14,12,22,10,10];
  const keys={1:'A',2:'B',4:'X',8:'Y',16:'RB',32:'LB',64:'↑',128:'↓',256:'←',512:'→',1024:'LT',2048:'RT'};
  const modes={OFF:'Без камеры',COLORS:'Цвета',APRILTAG:'AprilTag'};
  const phases={INIT:'Настройка',DUO_CONFIRM:'Подтверждение',DUO_RELEASE:'Отпустить кнопки',
    DUO_NEUTRAL:'Нейтраль',DUO_RUN:'Управление',STOP:'Остановлен'};
  const errors={PAD1:'Отключить GP1',PAD2:'Отключить GP2',LINK:'Потерять связь с DS',
    GAP:'Задержка 160 мс',USB:'Переключить камеру'};
  const camera={OFF:'Камера выключена',USB:'Камера отключена',CLOSED:'Камера закрыта',WARMING:'Ожидание кадров',
    NO_TAG:'В кадре нет меток',CLEAR:'В кадре нет мячей',COLOR_PACKET:'Пакет отклонён',TOP_4_ONLY:'Только 4 цели'};
  const hints={
    GP1_X_LOCK:'Выберите камеру стрелками GP1 и раскладку стрелками GP2. Зафиксируйте выбор кнопкой X на GP1.',
    RELEASE_BOTH:'Оба водителя отпускают кнопки. Нужно зафиксировать отдельный шаг в нейтрали.',
    ONE_KEY_ONLY:'В настройке допускается одна кнопка. Сначала отпустите обе панели.',
    LOCKED:'Камера и раскладка зафиксированы. Старт модели отпустит кнопки на обоих геймпадах.',
    RESET:'Выбор сброшен. Отпустите кнопки и заново задайте настройки.',
    BOTH_PRESS_A:'Выберите A на обоих геймпадах, сделайте шаг и отпустите кнопки.',
    RELEASE_ALL:'Оба водителя отпускают кнопки и возвращают стик в центр.',
    CENTER_RELEASE_DRIVE:'Отпустите кнопку движения и верните стик в центр. Затем включите ход с неподвижным стиком.',
    COUNT_AT_REST:'Для пересчёта нужны остановка и пауза. Изменение счёта в движении отменяет управление.',
    WAIT_RELEASE_COUNT:'Нужна нейтраль минимум 250 мс. Отпустите обе панели на 400 мс и пересчитайте заново.',
    COUNT_CONFIRMED:'Оператор подтвердил число всех подконтрольных мячей. Сверьте его с моделью.',
    DOWN_TO_CONFIRM:'Число пока предложено. Отпустите крестовину, затем подтвердите стрелкой ↓ на GP2.',
    RELEASE_DPAD:'Отпустите крестовину перед следующим изменением счёта.',
    RECOUNT:'Неизвестна загрузка. Сбор заблокирован. Верните управление и подтвердите число мячей после паузы.',
    CHECK_BALL_COUNT:'Для работы с подачей требуется подтверждённое ненулевое число мячей.',
    FULL:'Оператор подтвердил четыре мяча. Сбор заблокирован.',
    COLLECT:'Попытка сбора. Остановитесь и сверьте загрузку. Исчезновение мяча из кадра ничего не подтверждает.',
    REVERSE:'Сбор запущен в обратную сторону. После остановки потребуется пересчёт.',
    CANCEL_BOTH:'Кнопка B отменила команды обоих водителей. Для возврата отпустите кнопки и подтвердите A вдвоём.',
    INPUT_CONFLICT:'Несовместимые кнопки. Оба водителя должны отпустить всё и заново подтвердить управление.',
    MECHANISM_CONFLICT:'Сбор и подача взаимоисключающие. Дайте обоим водителям вернуться в нейтраль.',
    BUMPERS_CONFLICT:'Запрошены сбор и реверс одновременно. Моторы остановлены.',
    RELEASE_BUMPERS:'Перед сменой направления отпустите обе кнопки бамперов.',
    INTAKE_LIMIT:'Истёк лимит непрерывного сбора. Отпустите кнопки и проверьте загрузку.',
    GP1_HOLD_A_FIRST:'Сначала GP1 отдельно подтверждает согласие. GP2 в этот момент должен быть в нейтрали.',
    GATE_LOCKED:'Подача заблокирована. Состояние заслонки неизвестно. На площадке проверяет наставник.',
    GATE_HOME_COMMAND:'Модель получила команду закрыть заслонку. Фактическая позиция неизвестна.',
    Y_FIRST:'Команда подачи без предварительного разрешения заблокирована.',
    SPIN_ONLY:'Идёт только команда роликам. Данных о скорости нет.',
    CHECK_BALL_AND_RPM:'Датчиков скорости нет. Проверка механизма и мяча на площадке остаётся за наставником.',
    GATE_COMMAND:'Одна команда заслонке. В модели мяч уходит в лоток. Успешный выход программа подтвердить не может.',
    RELEASE_X:'Слишком раннее нажатие. Удержание кнопки не запустит подачу.',
    RELEASE_Y:'До следующей команды отпустите ролики. За одно включение возможна одна попытка.',
    SPIN_OFF:'Ролики остановлены. Проверьте число мячей.',
    SPIN_LIMIT:'Достигнут предел команды роликам. Отпустите кнопки.',
    STOP_AND_RELEASE:'Взаимоисключающие команды. Остановитесь и отпустите кнопки.',
    RELEASE_THEN_A:'Отказ при повторной проверке. Обоим водителям нужно отпустить кнопки и подтвердить A.',
    STOP:'Нажат STOP. Команды моторам обнулены. Новых команд заслонке нет.',
    PAD_CHANGED:'Потеряно назначение геймпада. Моторы остановлены до нового запуска.',
    LINK:'Связь с Driver Station потеряна. Модель завершила запуск и обнулила моторы.'
  };
  function advise(f) {
    if (f.known && f.inside!==f.count && !f.stopped) return 'Ошибка пересчёта. У оператора '+f.count+
      ', в модели '+f.inside+'. В T5 нет датчика, который мог бы обнаружить эту разницу за вас.';
    const reason=f.event||f.reason;
    if (reason==='DEADLINE_OR_GAP') return f.time>=119500?
      'Сработал запас остановки за 500 мс до конца TeleOp. Моторы обнулены.':
      'Задержка между тактами превысила допустимую. Модель остановилась до нового запуска.';
    if(reason==='CONTROL') {
      if(f.drive) return f.power.slice(0,4).some(Boolean)?'Шасси движется. Отпустите кнопку хода для нулевой команды.':
        'Ход разрешён. Удерживая кнопку движения, отклоните стик на следующем шаге.';
      if(f.consent) return 'GP1 удерживает A. Ход выключен. Виртуальная подача требует совместных действий.';
      if(!f.known) return 'Загрузка неизвестна. После паузы сверяйте предложенное число стрелками GP2. Нажмите ↓ для подтверждения.';
      return 'При стике в центре зажмите '+(f.mirror?'LB':'RB')+' на GP1. Отклоните стик отдельным шагом.';
    }
    return hints[reason] || 'Проверьте код состояния и предыдущий шаг. Верните оба геймпада в нейтраль.';
  }
  let history=[],frames=[],at=0,pads=[0,0,0,0],active=false,busy=false,demo=0;
  const current=()=>frames[at];
  const ctrl=(id,title,fn,style,glyph)=>{
    const b=btn(title,fn,style,glyph);b.id='duo-'+id;return b;
  };
  const quick=(id,title,glyph,fn)=>e('button',{id:'duo-'+id,class:'icon outline',title,'aria-label':title,onclick:fn},icon(glyph));
  const label=(id,text)=>{ $('duo-'+id).textContent=text; };
  const codeAt=()=>history.slice(0,at+1).join('\n');
  function buttons(mask) {
    return [...Object.keys(keys).filter(v=>mask&v).map(v=>keys[v]),...(mask&4096?['!']:[])].join(' + ') || '—';
  }
  function action(line) {
    if(line==='CL1') return 'Начало настройки';
    if(line==='S') return 'START · нейтраль';
    if(errors[line]) return line==='USB'?'Обрыв или возврат камеры':errors[line];
    if(line==='STOP') return 'STOP';
    const step=line.split(' '),timed=step[0]==='T',off=timed?2:1;
    const [a,b,x,y]=step.slice(off).map(Number);
    const stick=x || y?' · X '+x+' Y '+y:'';
    return (timed?step[1]+' мс':'INIT')+' · GP1 '+buttons(a)+stick+' · GP2 '+buttons(b);
  }
  function draw() {
    if(!active || !current()) return;
    const f=current(),tag=f.mode==='APRILTAG';
    T.draw.lane($('duo-lane'),f,frames.slice(0,at+1));
    const objects=f.targets.map(([id,u,v,d])=>[tag?-id:0,u,v,d/2]);
    T.draw.projection($('duo-lens'),f.age>=0,tag,objects,f.sticker==='STABLE',camera[f.camera]||'Нет данных');
    $('duo-lens').setAttribute('aria-label',f.seen<0?camera[f.camera]||'Нет данных':
      (tag?'Метки ':'Мячи ')+f.seen+', возраст кадра '+f.age+' мс');
    $('duo-lane').setAttribute('aria-label','Тренировочная половина поля. Поза модели '+$('duo-coordinate').textContent);
  }

  function refreshPad() {
    const f=current(),read=busy || !desktop || f.stopped || at>=240;
    for(const b of $$('#crew [data-mask]')) {
      b.disabled=read;
      b.setAttribute('aria-pressed',String(!!(pads[+b.dataset.pad]&+b.dataset.mask)));
    }
    const chosen=buttons(pads[0])+' · '+buttons(pads[1]);
    const moved=pads.some((v,i)=>f.pads[i]!==v);
    label('pending',moved?'Выбрано '+chosen:'Удержание GP1 / GP2 · '+chosen);
    for (const [i,d] of ['x','y'].entries()) {
      $('duo-'+d).disabled=read||!f.started;
      $('duo-'+d).value=pads[i+2];
      label(d+'-val',(pads[i+2]>0?'+':'')+pads[i+2]+'%');
    }
    $('duo-reset').disabled=busy||!desktop;
    $('duo-pick').disabled=busy;
    $('duo-file').disabled=busy||!desktop;
    $('duo-stage').disabled=busy;
    $('duo-first').disabled=$('duo-prev').disabled=busy||at===0;
    $('duo-next').disabled=$('duo-last').disabled=busy||at===frames.length-1;
    $('duo-start').hidden=f.started;
    $('duo-start').disabled=read||!f.locked||at>=239;
    $('duo-step').disabled=read || at>=239;
    $('duo-dt').disabled=read||!f.started;
    $('duo-release').disabled=read || at>=239;
    $('duo-center').disabled=read||!f.started;
    $('duo-stop').disabled=read||!f.started;
    $('duo-issue').disabled=$('duo-fault').disabled=read||!f.started || at>=239;
    const usb=$('duo-issue').querySelector('[value=USB]');
    usb.disabled=f.mode==='OFF';
    usb.textContent=f.usb?'Отключить камеру':'Вернуть камеру';
    if(usb.disabled && $('duo-issue').value==='USB') $('duo-issue').value='PAD2';
    $('duo-open').disabled=$('duo-csv').disabled=busy||!f.stopped||(!desktop && demo<0);
    $('duo-step').textContent=f.started?'Сделать шаг':'Применить';
    label('release','Отпустить всё'+(f.started?' · 400 мс':''));
    $('duo-step').title=at<history.length-1?'Заменить продолжение выбранными нажатиями':'Применить нажатия';
    $('duo-fork').hidden=read || (at===history.length-1 && at<239);
    label('fork',at>=239?'Лимит шагов. Нажмите STOP или вернитесь назад.':'Новый шаг заменит продолжение');
  }
  function paint() {
    const f=current(),tag=f.mode==='APRILTAG',what=f.event||f.reason;
    label('time',f.started?num(f.time/1000,2)+' с':'INIT');
    label('phase',phases[f.state]||f.state);
    label('reason',what);
    label('hint',advise(f));
    label('mode',modes[f.mode]+(f.mirror?' · Зеркально':' · Стандарт'));
    label('map1',(f.mirror?'LB ход · RT точность':'RB ход · LT точность'));
    label('map2',(f.mirror?'LB сбор · RB назад':'RB сбор · LB назад'));
    label('cam',f.seen>=0?(tag?'Меток ':'Мячей ')+f.seen+' · '+f.age+' мс':modes[f.mode]);
    label('view',f.seen>=0?(tag?name.cluster[f.sticker]+' · '+f.targets.map(t=>t[0]).join(' '):
      f.seen?'POLLEN · '+f.targets.length+' из '+f.seen:'В поле зрения пусто'):camera[f.camera]||'Нет готового кадра');
    label('coordinate',num(f.pose[0]/10,1)+' × '+num(f.pose[1]/10,1)+' см · '+num(f.pose[2]/10,1)+'°');
    const mismatch=f.known && f.count!==f.inside;
    $('duo-call').classList.toggle('warn',mismatch || (f.stopped && f.reason!=='STOP')
      || /CONFLICT|CANCEL|RECOUNT|FULL|LOCKED|FIRST|LIMIT|RELEASE_X|WAIT_RELEASE_COUNT/.test(what) && what!=='LOCKED');
    $('duo-step-no').value=at+' / '+(frames.length-1);
    $('duo-stage').max=frames.length-1;$('duo-stage').value=at;
    label('action',action(history[at]));
    label('op',f.known?String(f.count):'?');
    label('proposed',f.proposed);
    label('inside',f.inside);
    label('tray',f.tray);
    $('duo-op').classList.toggle('mismatch',mismatch);
    const detail=[
      ['Шасси',f.drive?'Разрешено':'Выключено'],
      ['Согласие GP1',f.consent?'Удерживает A':'Нет'],
      ['Заслонка',f.gate?'Разрешена':'Закрыта для команд'],
      ['Попытки сбора / подачи',f.attempts+' / '+f.feeds],
      ['Открытия / пустые',f.opens+' / '+f.misses]
    ];
    $('duo-output').replaceChildren(info(detail));
    const motor=(value)=>num(value/10,1)+'%';
    const w=f.power.map(motor);
    $('duo-vector').replaceChildren(info([
      ['Шасси FL / FR',w[0]+' / '+w[1]],['Шасси BL / BR',w[2]+' / '+w[3]],
      ['Сбор',w[4]],['Ролики L / R',w[5]+' / '+w[6]],['Действие',f.manual],
      ['Контакт с LZ',f.inZone?'Да':'Нет'],['Такты у препятствия',f.bumps],['Сбор сверх лимита',f.overflow]
    ]));
    label('status',f.stopped?'Конец прогона':f.started?num(Math.max(0,119500-f.time)/1000,2)+' с до отсечки':
      f.locked?'Выбор зафиксирован':'Выбор настроек');
    label('load',mismatch?'Счёт расходится с моделью.':f.known?'Число подтвердил оператор.':'Программа не знает, сколько мячей внутри.');
    $('duo-at').value=String(at);
    $('duo-pick').value=demo>=0?String(demo):'custom';
    $('duo-pick').querySelector('[value=custom]').hidden=demo>=0;
    $('duo-pick').querySelector('[value=custom]').disabled=demo>=0;
    refreshPad();draw();
  }
  function goto(n) {
    if(busy) return;
    at=clamp(n,0,frames.length-1);pads=current().pads.slice();
    const step=history[at].split(' ');
    if(step[0]==='T') {
      const select=$('duo-dt');
      const extra=select.querySelector('[data-temp]');
      if(extra) extra.remove();
      if(!Array.from(select.options).some(o=>o.value===step[1]) && +step[1]<=2000) {
        const custom=option(step[1],step[1]+' мс');custom.dataset.temp='yes';select.append(custom);
      }
      select.value=+step[1]<=2000?step[1]:'100';
    } else $('duo-dt').value='100';
    paint();
  }
  function install(code,trace,index,lesson=-1) {
    frames=trace.frames;history=code.split('\n');demo=lesson;
    $('duo-at').replaceChildren(...history.map((entry,n)=>option(n,n+' · '+action(entry))));
    message($('duo-error'));goto(index);
  }
  function loadLesson(i) {
    install(lessons[i].code,lessons[i].trace,focus[i],i);
  }
  async function request(body,csv=false) {
    const signal=new AbortController(),alarm=setTimeout(()=>signal.abort(),8000);
    try {
      const res=await fetch('/api/crew'+(csv?'/csv':''),{method:'POST',signal:signal.signal,
        headers:{'Content-Type':'text/plain','X-Temirobot-Practice':'yes'},body});
      if(!res.ok) throw new Error(res.status===400?'Недопустимая последовательность. Проверьте INIT, START и STOP.':
        'Ошибка пересчёта Duo. Прошлый результат сохранён.');
      if(csv) return await res.text();
      const result=await res.json();
      if(result.format!=='CL1'||result.frames?.length!==body.split('\n').length) throw new Error('Неверная версия Duo.');
      return result;
    } catch(err) {
      if(err instanceof TypeError || err.name==='AbortError') throw new Error('Нет ответа от Java. Запустите симулятор заново.');
      throw err;
    } finally { clearTimeout(alarm); }
  }
  async function job(work,bundled=false) {
    if(busy || (!desktop && !bundled)) return;
    busy=true;refreshPad();$('duo-at').disabled=true;message($('duo-error'));
    let done;
    try { done=await work(); }
    catch(err) { message($('duo-error'),err.message); }
    finally { busy=false;$('duo-at').disabled=false;refreshPad(); }
    if(done) done();
  }
  function step(command) {
    if(current().stopped) return;
    const code=codeAt()+'\n'+command;
    job(async()=>{
      const trace=await request(code);
      return ()=>install(code,trace,trace.frames.length-1);
    });
  }
  function reset() {
    install('CL1',{frames:[lessons[0].trace.frames[0]]},0);
  }
  function apply() {
    if(!current().started) step('I '+pads[0]+' '+pads[1]);
    else step('T '+$('duo-dt').value+' '+pads.join(' '));
  }
  function openLocal(file) {
    if(!file) return;
    job(async()=>{
      if(file.size>8192) throw new Error('Файл Duo превышает 8 КиБ.');
      const code=(await file.text()).replace(/\r\n/g,'\n').replace(/\n$/,'');
      if(!/^CL1(\n[A-Z0-9 -]{1,40}){0,240}$/.test(code)) throw new Error('Ожидается текстовый файл прогона Duo формата CL1.');
      const trace=await request(code);
      return ()=>install(code,trace,trace.frames.length-1);
    });
  }
  function exportCsv(open) {
    if(!current().stopped) return;
    job(async()=>{
      const data=desktop?await request(codeAt(),true):await T.replay.bundled(lessons[demo].csv).text();
      T.reader.parse(data);
      return ()=>{
        const filename='SIM_CREW_'+current().time+'.csv';
        if(!open) {save(filename,data,'text/csv');return;}
        const log=T.modules.log;
        if(!log.ready) {log.init();log.ready=true;}
        log.load(data,filename,true);
        T.view('log');
      };
    },demo>=0);
  }

  function makePad(id,title,masks) {
    const grid=group('duo-pad');
    for(const mask of masks) {
      const key=keys[mask];
      const b=e('button',{type:'button',id:'duo-p'+(id+1)+'-'+mask,'data-pad':id,'data-mask':mask,
        class:'duo-key','aria-label':'GP'+(id+1)+' '+key,'aria-pressed':'false',
        onclick:()=>{pads[id]^=mask;refreshPad();}},key);
      grid.append(b);
    }
    return group('duo-device',group('row',e('h4',null,title),e('span',{class:'duo-id'},'GP'+(id+1))),grid,
      e('span',{class:'note',id:'duo-map'+(id+1)}));
  }
  function axis(id,title,index) {
    return e('label',{class:'duo-axis',for:'duo-'+id},
      e('span',null,title),e('input',{id:'duo-'+id,type:'range',min:-100,max:100,step:1,value:0,
        oninput:ev=>{pads[index]=Number(ev.target.value);refreshPad();}}),
      e('output',{id:'duo-'+id+'-val',for:'duo-'+id}));
  }
  function guide() {
    modal('Как тренироваться в Duo',
      e('p',null,'Оба геймпада виртуальные. Выберите урок и двигайтесь по одному шагу стрелками. На панели подсвечены удерживаемые кнопки. Верхняя строка показывает действия выбранного шага.'),
      e('p',null,desktop?
        'Нажмите «С нуля» или измените кнопки прямо в уроке. «Сделать шаг» заменит последующие действия. Время идёт только внутри шага. Чтобы сохранить свой прогон, выгрузите файл CL1.':
        'Для собственного прогона запустите Start.command на Mac или Start.cmd в Windows. При открытии HTML доступны все шесть готовых уроков.'),
      e('h3',null,'Договоритесь о командах'),
      e('p',null,'Во время INIT используйте ← или → на GP1 для выбора камеры, на GP2 для смены раскладки. После каждого выбора примените его и отпустите всё. GP1 X фиксирует выбор. START в тренажёре начинается с нейтрали.'),
      e('p',null,'В обоих окнах нажмите A и сделайте шаг. Отпустите всё. После остановки сверяйте загрузку. На GP2 стрелки ← и → меняют предложенное число, ↓ подтверждает. Отпускайте крестовину после каждого нажатия.'),
      e('p',null,'Сначала включите ход при стике в центре. Следующим шагом измените X для поворота или Y для хода вперёд. Отпускание кнопки хода обнуляет тягу. Кнопка B отменяет команды обоих водителей. STOP завершает прогон.'),
      e('p',{class:'callout'},'В тренировочной полосе шесть условных мячей POLLEN. При подаче мяч перемещается в лоток. Скорость роликов, бросок и результат попадания здесь не моделируются. Физическая проверка проводится с наставником.'),
      btn('Вернуться к уроку',close,'btn primary'));
  }
  function timeline() {
    const select=e('select',{id:'duo-pick','aria-label':'Урок Duo',onchange:ev=>loadLesson(+ev.target.value)},
      ...titles.map((t,i)=>option(i,(i+1)+' · '+t)),option('custom','Свой прогон'));
    return group('duo-timeline',select,
      group('duo-scrub',
        quick('first','Первый шаг','first',()=>goto(0)),quick('prev','Назад','prev',()=>goto(at-1)),
        e('input',{id:'duo-stage',type:'range',min:0,max:1,step:1,'aria-label':'Номер шага',oninput:ev=>goto(+ev.target.value)}),
        e('output',{id:'duo-step-no',for:'duo-stage'}),
        quick('next','Следующий шаг','next',()=>goto(at+1)),quick('last','Последний шаг','first',()=>goto(frames.length-1))),
      group('actions',ctrl('guide','Как играть',guide,'btn outline','help'),ctrl('reset','С нуля',reset,'btn primary','refresh')));
  }
  function jump(title,target) {
    return btn(title,()=>{
      const spot=$(target);
      spot.focus({preventScroll:true});spot.scrollIntoView({block:'start'});
    },'link duo-jump','east');
  }
  function controls() {
    const input=e('input',{id:'duo-source',type:'file',accept:'.txt,.cl1,text/plain',hidden:true,
      onchange:ev=>{openLocal(ev.target.files[0]);ev.target.value='';}});
    return group('stack',
      e('section',{class:'block duo-controls',id:'duo-controls',tabindex:-1},
        group('row flow',e('h3',{id:'duo-phase'}),e('span',{class:'note',id:'duo-mode'})),
        e('div',{id:'duo-call',role:'status'},e('strong',{id:'duo-reason'}),e('p',{id:'duo-hint'})),
        group('duo-split',makePad(0,'Шасси',[32,1024,2048,16,4,8,1,2,256,64,128,512]),
          makePad(1,'Оператор',[32,1024,2048,16,4,8,1,2,256,64,128,512])),
        group('duo-sticks',group('stack',axis('x','X вправо',2),axis('y','Y вперёд',3)),
          ctrl('center','В центр',()=>{pads[2]=pads[3]=0;refreshPad();})),
        group('row flow',e('small',{id:'duo-pending'}),e('strong',{class:'duo-mode-note',id:'duo-fork'},'Новый шаг заменит продолжение')),
        group('duo-send',e('select',{id:'duo-dt','aria-label':'Длительность шага'},
          ...[20,100,200,300,400,500,600,800,1000,1500,2000].map(ms=>option(ms,ms+' мс'))),
        ctrl('step','Сделать шаг',apply,'btn primary'),ctrl('start','START',()=>step('S'),'btn outline'),
        ctrl('release','Отпустить всё',()=>step(current().started?'T 400 0 0 0 0':'I 0 0'),'btn outline'),
        ctrl('stop','STOP',()=>step('STOP'),'btn duo-stop')),
        e('p',{class:'note',id:'duo-mode-description'},desktop?
          'Кнопки остаются нажатыми до следующего изменения. Ход времени пошаговый.':
          'В режиме HTML доступны готовые уроки. Для своих шагов запустите Start.command или Start.cmd.'),
        group('duo-jumps',jump('Поле','duo-floor'),jump('Камера и мячи','duo-monitor'))),
      block(subtitle('Сбои и запись','Только в модели'),
        group('duo-issues',e('select',{id:'duo-issue','aria-label':'Испытание'},
          ...Object.entries(errors).map(([v,t])=>option(v,t))),ctrl('fault','Применить сбой',()=>step($('duo-issue').value))),
        e('label',null,'Шаг прогона',e('select',{id:'duo-at',onchange:ev=>goto(+ev.target.value)})),
        group('actions',input,ctrl('file','Открыть CL1',()=>input.click(),'btn outline','folder'),
          ctrl('save','Сохранить CL1',()=>save('Temirobot-Duo.cl1',history.join('\n'),'text/plain'),'btn outline','save'),
          ctrl('csv','CSV',()=>exportCsv(false),'btn outline','save'),
          ctrl('open','В журнал',()=>exportCsv(true),'btn outline','east')),
        note('CL1 хранит кнопки и время всего прогона. После STOP или сбоя с остановкой можно открыть в журнале команды моторам и причины блокировок.')));
  }
  function monitor() {
    const counter=(id,title)=>e('div',null,e('dt',null,title),e('dd',{id:'duo-'+id}));
    return e('div',{class:'stack duo-monitor',id:'duo-monitor',tabindex:-1},
      e('section',{class:'block duo-vision'},group('row flow',e('h3',null,'Камера'),e('span',{id:'duo-cam'})),
        e('canvas',{id:'duo-lens',role:'img'}),e('p',{id:'duo-view'})),
      block(subtitle('Мячи','шт.'),e('dl',{class:'duo-count'},
        counter('op','У оператора'),counter('proposed','Предложено'),counter('inside','В модели'),counter('tray','В лотке')),
        e('p',{id:'duo-load',class:'note'}),e('div',{id:'duo-output'}),jump('К управлению','duo-controls')));
  }
  T.crewText={advise,buttons,phases,camera,modes};
  T.modules.crew={init(){
    const title=viewIntro('Два водителя','Пройдите урок по шагам. Сравните запросы двух геймпадов с тем, что разрешил T5.',
      desktop?'T5 Duo · Локальная модель':'T5 Duo · Просмотр уроков');
    title.lastChild.replaceWith(e('a',{class:'btn outline',id:'duo-live',href:'#live'},
      icon('duo'),desktop?'Живая тренировка':'Повтор тренировки'));
    $('crew').append(title,timeline(),e('p',{id:'duo-error',class:'error',role:'alert',hidden:true}),
      group('duo-now',e('strong',{id:'duo-time'}),e('span',{id:'duo-action'}),e('span',{id:'duo-status'})),
      group('duo-columns',group('stack duo-left',
        e('figure',{class:'duo-floor',id:'duo-floor',tabindex:-1},e('canvas',{id:'duo-lane',role:'img'}),
          e('figcaption',null,e('span',{id:'duo-coordinate'}),jump('К управлению','duo-controls'))),
        block(e('h3',null,'Команды'),e('div',{id:'duo-vector'}))),
        controls(),monitor()),
      note('Изолированная модель тренировки на половине поля. На схеме нет соперников и зачёта очков. Пунктир соединяет положения в конце шагов. Положение заслонки и обороты не измеряются. Перед физическими проверками нужен наставник.'));
    const redraw=new ResizeObserver(draw);
    redraw.observe($('duo-lens'));redraw.observe($('duo-lane'));
    loadLesson(0);
  },show(){active=true;draw();},hide(){active=false;}};
})();
