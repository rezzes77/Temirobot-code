/* Numerical Limelight journal. All coordinates refer to the selected camera frame. */
(() => {
  'use strict';
  const T=window.Temi;
  const {$,e,btn,pair,option,trace,fill,viewIntro,icon,clamp,fit,num,message,save}=T;
  const group=(style,...nodes)=>e('div',{class:style},...nodes);
  const title=label=>e('h3',null,label);
  const note=value=>e('p',{class:'note'},value);
  const block=(...nodes)=>e('section',{class:'block'},...nodes);
  const stats=values=>e('dl',{class:'info-grid'},...values.map(v=>pair(...v)));
  const action=(id,label,on,style='btn outline',glyph)=>{
    const b=btn(label,on,style,glyph);
    b.id=id;
    return b;
  };
  const seconds=ms=>num(ms*.001,3)+' с';
  const ms=x=>x>=0?num(x)+' мс':'—';
  const quantity=x=>x<0?'—':num(x);
  const f=(x,k=1)=>Number.isFinite(x)?num(x,k):'—';
  const duo=(a,b,k=1)=>f(a,k)+' / '+f(b,k);
  const hues=['#ffcc40','#ff747b','#75b4ff'];
  const short=['P','R','B'];
  const code={COLORS:'Цветные мячи',CLEAR:'Нет цветных целей',RELATIVE_ONLY:'Метки относительно камеры',
    NO_TAG:'Нет меток',WARMING:'Проверка потока',WRONG_PIPELINE:'Проверьте слот',
    USB:'Камера недоступна',NO_RESULT:'Нет результата USB',STALE:'Кадр устарел',EXPIRED:'Истёк срок кадра',
    REORDERED:'Нарушен порядок',FROZEN:'Поток застыл',TYPE:'Другой тип обработки',SLOT:'Другой слот',
    COLOR_PACKET:'Неверный пакет',SIGNATURE:'Другая версия',FRAME_CONFLICT:'Номер прежний, данные другие',
    SCENE_LIMIT:'Лимит объектов','8_VALUES_PREVIEW':'Только первая цель',BLUE_UNCERTAIN:'Спорный синий фон',
    GAP:'Пауза между наблюдениями',MALFORMED:'Ошибка формата',TAG_PACKET:'Неверный ответ AprilTag',
    DUPLICATE_ID:'Повтор ID метки',ID_FAMILY_OR_POSE:'Проверьте ID, семейство и позу метки',LOCAL_CLOCK:'Сбой времени',
    TOP_4_ONLY:'Первые четыре цели',SDK_V0_PREVIEW:'SDK не подтвердил результат',STOP_FAILED:'Ошибка закрытия',OFF:'Опрос завершён'};
  const label=r=>code[r.status]||r.status;
  const flag=r=>!['COLORS','CLEAR','RELATIVE_ONLY','NO_TAG','OFF'].includes(r.status);
  let log,ids,index=0,revision=0,playing=false,raf,origin,start,range,tagExtent;
  let cursor,gap;
  const chosen=()=>gap||log.rows[ids[index]];
  function summary() {
    const {h,rows,frames,end,rate,warnings}=log;
    const [count,repeats,rejects,breaks,gap,median,p95,processing,parse]=end.stats;
    const color=h.mode==='COLORS';
    $('eye-run').textContent=(h.source==='SYNTHETIC'?'Синтетический пример':'Запись с площадки')+
      '   ·   '+h.run+'   ·   '+(color?'ColorCheck':'TagCheck')+'   ·   слот '+h.slot;
    $('eye-summary').replaceChildren(pair('Новые кадры',quantity(count)),pair('Частота приёма, Гц',f(rate)),
      pair('Возраст p95',ms(p95)),pair('Без кадра, макс.',ms(gap)),pair('Прерывания',quantity(breaks)));
    message($('eye-warning'),warnings.join(' '));
    const eligible=frames.filter(r=>color?r.evidence:r.clusters.some(c=>c[2]==='STABLE')).length;
    $('eye-breakdown').replaceChildren(title('Весь запуск'),stats([
      ['Длительность записи',seconds(end.ms)],['Запрошено / срок',h.hz+' Гц / '+ms(h.ttl)],
      ['Сохранено кадров',num(frames.length)+' из '+num(count)],
      [color?'Свежая цель по фильтру':'Кадры со STABLE',num(eligible)],
      ['Повторы / отказы',num(repeats)+' / '+num(rejects)],
      ['Потери записи',num(end.lost)],['Возраст p50',ms(median)],
      ['Съёмка + расчёт, p95',ms(processing)],['Разбор SDK, p95',ms(parse)]]),
      note('Частота рассчитана между первым и последним новым кадром. FPS самой камеры измеряют на устройстве. Повтор не продлевает срок цели.'),
      note('Потери записи относятся к файлу. Прерывания считаются при потере работавшего потока. Нулевое число целей тоже может прийти в исправном кадре.'));
    const choices={all:'Все записи',frames:'Только кадры',warnings:'Проверки и сбои',
      useful:color?'Есть свежая цель':'Есть стабильная группа'};
    fill($('eye-filter'),choices);
    for(const item of $('eye-filter').options) {
      item.disabled=!rows.some(r=>matches(r,item.value));
    }
    $('eye-filter').value='all';
    tagExtent=[24,12];
    if(!color) for(const r of frames) {
      for(const t of r.tags) if(t[8]>0) {
        tagExtent[0]=Math.max(tagExtent[0],Math.abs(t[6])+6);
        tagExtent[1]=Math.max(tagExtent[1],Math.abs(t[7])+6);
      }
      for(const c of r.clusters) if(c[5]!=null) {
        tagExtent[0]=Math.max(tagExtent[0],Math.abs(c[3])+6);
        tagExtent[1]=Math.max(tagExtent[1],Math.abs(c[4])+6);
      }
    }
    $('eye-mode').textContent=color?'Схема кадра':'Вид от камеры';
    $('eye-hint').textContent=color?'Горизонталь вправо, вертикаль вниз. Метки P / R / B показывают центры и видимый диаметр.':
      'Проекция на плоскость вправо / вниз в см. Крест отмечает центр ряда, пунктир соединяет метки. Глубина приведена отдельно.';
  }
  function matches(r,key) {
    if(key==='warnings') return flag(r);
    if(key==='frames') return r.type==='FRAME';
    if(key==='useful') return r.evidence || r.clusters?.some(c=>c[2]==='STABLE') || false;
    return true;
  }
  function table(name,columns,rows) {
    return e('div',{class:'table-scroll',role:'region','aria-label':name,tabindex:0},
      e('table',{class:'table','aria-label':name},
        e('thead',null,e('tr',null,...columns.map(c=>e('th',{scope:'col'},c)))),
        e('tbody',null,...rows.map(values=>e('tr',null,...values.map((value,j)=>e(j?'td':'th',j?null:{scope:'row'},value)))))));
  }
  function showContents(r) {
    const target=$('eye-details');
    if(!r.time) {
      target.replaceChildren(title(label(r)),note(r.type==='END'?'Запись закончена. Вернитесь к кадрам для просмотра целей.':
        'В этой записи нет нового измерения. Координаты предыдущей цели здесь не показываются.'));
      return;
    }
    if(r.colors) {
      const [seq,w,h,,total,p,y,b]=r.colors;
      const rows=r.targets.map(([kind,u,v,d,q,left,up],i)=>[String(i+1)+' · '+kind,
        w?duo(u*w-.5,v*h-.5):duo(u,v,3),w?f(d*w):f(d,4),f(q,2),duo(left,up)]);
      target.replaceChildren(title('Мячи в кадре '+seq),
        e('p',null,`Всего ${total}    ·    P / R / B    ${quantity(p)} / ${quantity(y)} / ${quantity(b)}`),
        rows.length?table('Центры и лучи', ['Цель',w?'X / Y, px':'u / v',w?'Ø, px':'Ø / ширина','Q','Влево / вверх, °'],rows):note('В этом кадре нет отмеченных целей.'),
        note(w?'Углы оценены по справочной линзе. Q характеризует форму. При показе части целей в таблице не более четырёх строк.':
          'В коротком пакете нет размера кадра, разбиения по цветам и углов. Диаметр указан в долях ширины.'));
    } else {
      const groups=r.clusters.map(([id,mask,state,x,y,z,roll,err,q])=>[id+'–'+(id+3),
        T.name.cluster[state],num(mask.toString(2).split('1').length*25-25)+'%',duo(x,y)+' / '+f(z),
        f(roll),f(err,2),f(q,2)]);
      const members=r.tags.map(([id,x,y,u,v,area,a,b,z])=>[id,duo(x,y),duo(u,v),f(area,2),z>0?duo(a,b)+' / '+f(z):'—']);
      target.replaceChildren(title('Группы AprilTag 36h11'),groups.length?
        table('Относительные центры',['ID','Состояние','Видно','R / D / F, см','Крен, °','Ошибка, см','Q'],groups):
        note('В этом кадре нет меток.'),
        members.length?table('Метки',['ID','X / Y, px','От прицела, px','Площадь, %','R / D / F, см'],members):nullNode(),
        note('R / D / F — вправо, вниз, вперёд от камеры. Ошибка означает невязку прямой в группе. Центр ряда меток на CELL подвижен.'));
    }
  }
  const nullNode=()=>document.createDocumentFragment();

  function sample(r) {
    const state=e('strong',{class:flag(r)?'eye-bad':'eye-good'},label(r));
    const facts=[['Тип',r.status],['Номер принятого кадра',r.type==='FRAME'?r.stats[0]:'—'],
      ['Ожидался слот / получен',log.h.slot+' / '+quantity(r.actual)]];
    if(r.time) {
      const [age,cl,tl,decode]=r.time;
      facts.push(['Захват от начала, мс',num(r.ms-age)],['Возраст',ms(age)],['Съёмка, мс',f(cl,2)],
        ['Обработка, мс',f(tl,2)],['Разбор SDK, мс',f(decode,2)],['Признак valid',r.valid?'да':'нет']);
      if(r.colors) facts.push(['Свежая цель',r.evidence?'да':'нет']);
    }
    $('eye-time').textContent=seconds(r.ms);
    $('eye-sample').replaceChildren(group('row flow',title(seconds(r.ms)),state),stats(facts),note(
      r.time?'Захват оценён по задержкам, время в пути по USB неизвестно. Наблюдение не подтверждает подбор.':
      gap?'Истёк срок цели или следующая запись скрыта фильтром. Время отмечает начало паузы.':
      r.type==='END'?'Конец журнала.':'Отметка состояния потока. Для следующего результата после сбоя требуются два исправных пакета.'));
  }
  function line(ctx,x1,y1,x2,y2,color,width=1) {
    ctx.beginPath();ctx.moveTo(x1,y1);ctx.lineTo(x2,y2);ctx.strokeStyle=color;ctx.lineWidth=width;ctx.stroke();
  }
  function text(ctx,msg,x,y,color='#deebef',align='center',size=12) {
    ctx.fillStyle=color;ctx.textAlign=align;ctx.textBaseline='middle';ctx.font=`550 ${size}px system-ui`;
    ctx.fillText(msg,x,y);
  }
  function scene() {
    if(!log || $('optics').hidden) return;
    const {ctx,w,h}=fit($('eye-view'));
    if(w<40) return;
    const r=chosen(),color=log.h.mode==='COLORS';
    ctx.fillStyle='#142b30';ctx.fillRect(0,0,w,h);
    const size=color && r.colors?.[1]?[r.colors[1],r.colors[2]]:color?[4,3]:tagExtent.map(x=>x*2);
    const scale=Math.min((w-36)/size[0],(h-32)/size[1]);
    const dw=size[0]*scale,dh=size[1]*scale;
    const x0=(w-dw)/2,y0=(h-dh)/2;
    if(color) {
      ctx.fillStyle='#1d3941';ctx.fillRect(x0,y0,dw,dh);
      ctx.strokeStyle='#62828a';ctx.lineWidth=1;ctx.strokeRect(x0,y0,dw,dh);
      for(let j=1;j<4;j++) {
        const k=j/4,tint=j===2?'#62828a':'#3c5861';
        line(ctx,x0+dw*k,y0,x0+dw*k,y0+dh,tint);
        line(ctx,x0,y0+dh*k,x0+dw,y0+dh*k,tint);
      }
    } else {
      const step=tagExtent[0]>100?50:tagExtent[0]>50?20:10;
      for(let j=0;j<=tagExtent[0];j+=step) {
        for(const sign of j?[1,-1]:[1]) {
          const x=w/2+sign*j*scale;
          line(ctx,x,16,x,h-28,j?'#36545d':'#698991');
          text(ctx,String(sign*j),x,h-14,'#aec3c8');
        }
      }
      for(let j=0;j<=tagExtent[1];j+=step) for(const sign of j?[1,-1]:[1]) {
        const y=h/2+sign*j*scale;
        line(ctx,18,y,w-14,y,j?'#36545d':'#698991');
      }
    }
    $('eye-size').textContent=!color?'см':r.colors?.[1]?r.colors[1]+' × '+r.colors[2]+' px':r.colors?'u / v':'';
    if(!r.time || color && !r.targets.length || !color && !r.tags.some(t=>t[8]>0)) {
      ctx.fillStyle='#142b30dc';ctx.fillRect(0,0,w,h);
      text(ctx,r.tags?.length?'Нет измеренной глубины':label(r),w/2,h/2,'white','center',14);
      return;
    }
    if(color) r.targets.forEach(([kind,u,v,d],j)=>{
      const i=trace.kinds.indexOf(kind);
      const x=x0+u*dw,y=y0+v*dh,radius=d*dw/2,tint=hues[i];
      ctx.fillStyle=tint+'36';ctx.strokeStyle=tint;ctx.lineWidth=2;
      ctx.beginPath();ctx.arc(x,y,radius,0,2*Math.PI);ctx.fill();ctx.stroke();
      line(ctx,x-3,y,x+3,y,tint,1.4);line(ctx,x,y-3,x,y+3,tint,1.4);
      text(ctx,(j+1)+' · '+short[i],clamp(x,23,w-23),y-radius<20?y+radius+12:y-radius-13,tint);
    });
    else for(const [first,,state,a,b] of r.clusters) {
      const group=r.tags.filter(t=>t[0]>=first && t[0]<first+4 && t[8]>0).sort((p,q)=>p[0]-q[0]);
      const tint=first<38?hues[1]:hues[2];
      for(let i=0;i<group.length;i++) {
        const t=group[i],x=w/2+t[6]*scale,y=h/2+t[7]*scale;
        if(i) {
          ctx.setLineDash([5,4]);
          line(ctx,w/2+group[i-1][6]*scale,h/2+group[i-1][7]*scale,x,y,tint);
          ctx.setLineDash([]);
        }
        ctx.fillStyle=tint;ctx.fillRect(x-5,y-5,10,10);
        text(ctx,String(t[0]),x,y+(i%2?17:-17),tint);
      }
      if(a!==null) {
        const x=w/2+a*scale,y=h/2+b*scale;
        const marker=state==='STABLE'?'#79e2c4':'#ffcf60';
        line(ctx,x-8,y,x+8,y,marker,2);line(ctx,x,y-8,x,y+8,marker,2);
      }
    }
  }
  function chart() {
    if(!log || $('optics').hidden) return;
    const {ctx,w,h}=fit($('eye-plot'));
    if(w<40) return;
    const {h:header,rows,end}=log;
    const left=40,right=w-16,top=17,bottom=h-25;
    const finish=Math.max(end.ms,1);
    const x=ms=>left+ms/finish*(right-left);
    const y=age=>bottom-(bottom-top)*age/header.ttl;
    range={left,right,finish};
    ctx.fillStyle='#fff';ctx.fillRect(0,0,w,h);
    for(const age of [0,Math.round(header.ttl/2),header.ttl]) {
      const yy=y(age);
      line(ctx,left,yy,right,yy,age===header.ttl?'#d9a0a7':'#dae2e0');
      text(ctx,num(age),left-6,yy,'#536567','right');
    }
    for(let i=0;i<=4;i++) text(ctx,num(finish*i/4000,1),left+(right-left)*i/4,h-10,'#536567',i===4?'right':'center');
    let previous;
    for(const row of rows) {
      const xx=x(row.ms);
      if(row.time) {
        const yy=y(row.time[0]);
        if(previous && row.ms-previous.ms+previous.time[0]<header.ttl)
          line(ctx,x(previous.ms),y(previous.time[0]),xx,yy,'#278770',1.5);
        ctx.fillStyle=flag(row)?'#ac6900':'#08705e';
        ctx.beginPath();ctx.arc(xx,yy,2.6,0,2*Math.PI);ctx.fill();
        previous=row;
      } else {
        if(flag(row)) line(ctx,xx,bottom-13,xx,bottom,'#bb364a',2);
        previous=null;
      }
    }
    const active=chosen(), at=x(active.ms);
    line(ctx,at,top-5,at,bottom+3,'#142b30',1.4);
    if(active.time) {
      ctx.fillStyle='#ffcd3b';ctx.strokeStyle='#142b30';ctx.lineWidth=1.5;
      ctx.beginPath();ctx.arc(at,y(active.time[0]),4.7,0,2*Math.PI);ctx.fill();ctx.stroke();
    }
  }

  function redraw() { scene();chart(); }
  function select(n) {
    if(!log || !ids?.length) return;
    index=clamp(n,0,ids.length-1);
    gap=null;
    cursor=chosen().ms;
    paint();
  }
  function paint() {
    const r=chosen();
    $('eye-line').value=String(index);
    $('eye-line').setAttribute('aria-valuetext',seconds(r.ms)+' · '+label(r));
    $('eye-number').textContent=(index+1)+' / '+ids.length;
    $('eye-prev').disabled=index===0;
    $('eye-next').disabled=index===ids.length-1;
    $('eye-play').disabled=ids.length<2;
    sample(r);showContents(r);redraw();
  }
  function playingState(active) {
    playing=active;
    const b=$('eye-play'), action=active?'Пауза':'Смотреть запись';
    b.title=action; b.setAttribute('aria-label',action);
    b.replaceChildren(icon(active?'pause':'play'));
  }
  function stop() {
    if(!playing) return;
    cancelAnimationFrame(raf);
    playingState(false);
  }
  function move(n) { stop();select(n); }
  function tick(t) {
    if(!playing) return;
    const now=origin+(t-start)*Number($('eye-speed').value);
    let next=index;
    while(next+1<ids.length && log.rows[ids[next+1]].ms<=now) next++;
    if(index!==next) select(next);
    cursor=now;
    if(chosen().time && next<ids.length-1 && now>=trace.holdUntil(log,ids[index])) {
      gap={ms:trace.holdUntil(log,ids[index]),status:'GAP',actual:-1};
      paint();
    }
    if(next===ids.length-1) stop();
    else raf=requestAnimationFrame(tick);
  }
  function play() {
    if(playing) return stop();
    if(index===ids.length-1) select(0);
    playingState(true);
    origin=cursor;start=performance.now();
    raf=requestAnimationFrame(tick);
  }
  function filter(startRow) {
    const k=$('eye-filter').value;
    ids=[];
    log.rows.forEach((r,i)=>{ if(matches(r,k)) ids.push(i); });
    $('eye-line').max=String(ids.length-1);
    let pos=ids.findIndex(i=>i>=startRow);
    if(pos===-1) pos=ids.length-1;
    move(pos);
  }
  function load(data,example) {
    const parsed=trace.parse(data);
    const token=revision;
    stop();
    T.stand.replace(()=>{
      if(token!==revision) return;
      log=parsed;
      message($('eye-error'));
      summary();filter(parsed.selected);
      T.stand.show(log,example);
    });
  }
  function demo(key) {
    revision++;
    load(window.TEMIROBOT_DEMO[key+'Trace'],window.TEMIROBOT_DEMO[key+'Stations']);
  }
  function stand() {
    stop();
    $('stand').open=true;
    $('stand').scrollIntoView({block:'start'});
    $('stand').querySelector('summary').focus({preventScroll:true});
  }
  const transport=(id,what,glyph,on)=>e('button',{id,class:glyph==='play'?'icon go':'icon dark',
    type:'button',title:what,'aria-label':what,onclick:on},icon(glyph));
  T.modules.optics={init(){
    const file=e('input',{type:'file',id:'eye-file',accept:'.jsonl,.ndjson',hidden:true});
    file.onchange=async()=>{
      const chosen=file.files[0];file.value='';
      if(!chosen) return;
      const token=++revision;
      stop();
      try {
        if(chosen.size>trace.maxBytes) throw new Error('Размер записи превышает 4 МиБ.');
        const text=await chosen.text();
        if(token===revision) load(text);
      } catch(err) {
        if(token===revision) message($('eye-error'),err.message+' На экране остался предыдущий журнал.');
      }
    };
    const view=e('canvas',{id:'eye-view',role:'img','aria-label':'Схема видимых целей из числовой записи'});
    const plot=e('canvas',{id:'eye-plot',role:'img','aria-label':'Возраст кадров в миллисекундах по времени приёма'});
    plot.onpointerdown=ev=>{
      if(!range || ev.button!==0) return;
      const t=range.finish*clamp((ev.clientX-plot.getBoundingClientRect().left-range.left)/(range.right-range.left),0,1);
      let nearest=0;
      for(let i=1;i<ids.length;i++) if(Math.abs(log.rows[ids[i]].ms-t)<Math.abs(log.rows[ids[nearest]].ms-t)) nearest=i;
      move(nearest);
    };
    const scrub=group('log-scrub eye-scrub',transport('eye-prev','Строка назад','prev',()=>move(index-1)),
      transport('eye-play','Смотреть запись','play',play),transport('eye-next','Строка вперёд','next',()=>move(index+1)),
      e('input',{id:'eye-line',type:'range',min:0,max:1,step:1,'aria-label':'Запись камеры',oninput:ev=>move(+ev.target.value)}),
      e('output',{id:'eye-number',for:'eye-line'}),
      e('select',{id:'eye-speed','aria-label':'Скорость повтора',onchange:()=>{start=performance.now();origin=cursor;}},
        ...[.25,.5,1,2,4].map(k=>option(k,num(k,k===.25?2:k===.5?1:0)+'×'))));
    $('optics').append(viewIntro('Журнал Limelight','Числа из ColorCheck или TagCheck. Снимки с камеры не сохраняются.','Запись по X  ·  JSONL'),
      group('actions',file,action('eye-open','Открыть JSONL',()=>{ stop();file.click(); },'btn primary','folder'),
        action('eye-colors','Пример с мячами',()=>demo('color')),action('eye-tags','Пример с метками',()=>demo('tag')),
        action('eye-stand','Сверить с замерами',stand,'btn outline','compare'),
        action('eye-black','Чёрные мячи',()=>{stop();T.view('black');},'btn outline','camera'),
        action('eye-mount','Крепление камеры',()=>{stop();T.view('mount');},'btn outline','camera'),
        action('eye-lens','Объектив',()=>{stop();T.view('intrinsics');},'btn outline','focus'),
        action('eye-export','Координаты CSV',()=>{ stop();save(log.h.run+'-observations.csv',trace.csv(log),'text/csv;charset=utf-8'); },'btn outline','save'),
        e('a',{class:'link',href:'#log'},'Журнал робота',icon('east'))),
      e('p',{id:'eye-error',class:'error',role:'alert',hidden:true}),
      group('row flow eye-source',e('strong',{id:'eye-run'}),e('label',null,'Показать',e('select',{id:'eye-filter',onchange:()=>filter(ids[index])}))),
      e('p',{id:'eye-warning',class:'error',role:'status',hidden:true}),e('dl',{id:'eye-summary',class:'key-values'}),
      group('two-wide eye-grid',
        group('stack',group('log-scene',group('row flow eye-top',e('strong',{id:'eye-mode'}),e('span',{id:'eye-time'}),e('span',{id:'eye-size'})),view,scrub),
          note('Перелистывайте записи стрелками. На схеме видны только числовые наблюдения из выбранного кадра.'),
          block(group('row flow',title('Возраст кадров, мс'),e('span',{class:'note'},'Время приёма, с')),plot,
            note('Точки показывают новые результаты. Оранжевые имеют предупреждение, красные штрихи отмечают проверку или отказ. Нажмите на график для перехода.')),
          e('section',{class:'block',id:'eye-details'})),
        group('stack',e('section',{class:'block',id:'eye-sample'}),
          e('section',{class:'block',id:'eye-breakdown'}))),
      T.stand.build(),block(title('Как читать схему'),e('p',{id:'eye-hint'}),
        note('После START в ColorCheck или TagCheck отпустите все кнопки GP1 и нажмите X отдельно. Для закрытия нажмите B. При штатной остановке дождитесь SAVED, затем STOP. Скопируйте файл из temirobot/vision после тренировки. В BallCheck другие кнопки.')));
    $('eye-speed').value='1';
    const resize=new ResizeObserver(redraw);
    resize.observe(view);resize.observe(plot);
    addEventListener('temi:pause',stop);
    document.addEventListener('visibilitychange',()=>{if(document.hidden) stop();});
    document.addEventListener('keydown',ev=>{
      if($('optics').hidden || $('dialog').open || ev.target.closest('input,select,a,textarea,button,[contenteditable]')) return;
      if(ev.key==='ArrowLeft' || ev.key==='ArrowRight') { ev.preventDefault();move(index+(ev.key==='ArrowLeft'?-1:1)); }
    });
    demo('color');
  },hide:stop,show:redraw};
})();
