/* Local preflight for the Mentor checklist. Only fixed profile names are rendered. */
(() => {
  'use strict';
  const T=window.Temi,{e,icon,btn,message,viewIntro,save,configuration:C}=T;
  const id=x=>T.$('cfg-'+x);
  const box=(c,...parts)=>e('div',{class:c},...parts);
  const note=t=>e('p',{class:'note'},t);
  const title={FL:'Переднее левое',FR:'Переднее правое',BL:'Заднее левое',BR:'Заднее правое',
    INTAKE:'Сбор',LEFT:'Левый ролик',RIGHT:'Правый ролик',GATE:'Заслонка',LL:'Limelight 3A',SPINNER:'Резерв'};
  const names={drive:'Шасси',intake:'Сбор',feed:'Пара и заслонка',camera:'Камера'};
  const model={RevRoboticsCoreHexMotor:'REV Core Hex',RevRobotics20HDHexMotor:'REV HD Hex 20',
    RevRobotics40HDHexMotor:'REV HD Hex 40',RevRoboticsUltraplanetaryHDHexMotor:'REV HD Hex UltraPlanetary',
    Motor:'Мотор без модели',Servo:'Сервопривод',ServoFullRange:'Серво, полный диапазон',
    ContinuousRotationServo:'Непрерывное вращение',EthernetDevice:'Ethernet по USB',Webcam:'UVC-камера'};
  const why={
    ALIAS:'В списке есть и AmirRight, и frontRight. Выясните с наставником, где переднее правое колесо.',
    DUPLICATE_NAME:'Одно имя встречается несколько раз. Сверьте подписи с конфигурацией на DS.',
    DUPLICATE_PORT:'Один и тот же канал назначен дважды. Сверьте разъёмы и сохранённую конфигурацию.',
    DUPLICATE_MODULE:'Повтор адреса Hub внутри одного подключения.',
    DUPLICATE_SERIAL:'Повтор серийного номера. Сверьте устройства на DS.',
    DUPLICATE_IP:'Повтор адреса камеры. Проверьте раздел Ethernet на DS.',
    MODULE:'Проверьте адрес блока и его тип в приложении FTC.',
    PARENT:'Родительский модуль по указанному адресу не найден.',
    PORT:'Выбран канал вне диапазона Hub либо отсутствует номер.',
    PLACEMENT:'Нет поддержки этого типа контроллера или вложенности. Проверьте схему вручную.',
    NO_HUB:'Модули Control Hub и Expansion Hub в XML не найдены.',
    NO_MODULE:'Нет модулей в группе USB.',NESTED:'Неизвестный вложенный узел. Проверьте вручную.',
    CAMERA_ADDRESS:'Проверьте поле IP камеры на DS.',SERIAL:'Проверьте привязку по серийному номеру на DS.',
    DISABLED:'Устройство выключено или параметр enabled не распознан.',
    NAME:'Нет имени устройства.',SPACES:'Есть внешние пробелы. Сверьте написание на DS.',
    CASE:'Есть похожее имя с другим регистром. Сравните прописные и строчные буквы.',
    TYPE:'Проверьте тип устройства у соответствующего имени.'
  };
  const optional=r=>r==='SPINNER'||r==='LL';
  const sign=x=>x.sign===1?'FORWARD':x.sign===-1?'REVERSE':x.role==='SPINNER'?'Отключён':'';
  const nameList=x=>[x.name,x.alias].filter(Boolean).join(' / ');
  const detail=x=>x.items.map(p=>p.loc+' · '+(model[p.tag]||p.tag||'Другой тип')).join(' / ');
  function verdict(x) {
    if(!x.status) return x.type==='USB'?'USB':x.type==='SERVO'?'Позиционное серво':'Мотор';
    return ({MISSING:optional(x.role)?'Необязательно':'Не найдено',FOUND:'Есть в XML',
      TYPE:'Другой тип',CASE:'Регистр',DUPLICATE:'Несколько записей'})[x.status];
  }
  function review(data) {
    const notes=data.issues.map(x=>[x.role,x.loc,why[x.code]].filter(Boolean).join(' · '));
    const missing=data.pins.filter(p=>p.status==='MISSING'&&!optional(p.role));
    if(missing.length) notes.push('Нет в XML — '+missing.map(nameList).join(', ')+'.');
    if(data.pins.some(x=>x.items.some(p=>p.tag==='Motor'))) notes.push('Хотя бы для одного мотора не указана модель. Сверьте маркировку.');
    if(data.pins.some(x=>x.items.some(p=>p.tag==='ServoFullRange'))) notes.push('Для серво задан полный диапазон. До любых команд наставник должен сверить импульсы и механические пределы.');
    if(data.pins.find(x=>x.role==='LL').status==='MISSING') notes.push('Камера не найдена. В Duo оставьте OFF.');
    if(data.extra) notes.push('Других приводов или камер в XML — '+data.extra+'. Сверьте имена и роли.');
    return notes;
  }
  function pinsTable(pins) {
    return box('cfg-rows',...pins.map(x=>{
      const problem=x.status && x.status!=='FOUND' && !(optional(x.role)&&x.status==='MISSING');
      return e('div',{id:'cfg-pin-'+x.role,class:'cfg-row'+(problem?' flagged':'')},
        box('cfg-name',e('b',null,title[x.role]),e('code',null,
          x.status==='FOUND' && x.alias?(x.items[0].alias?x.alias:x.name):nameList(x))),
        box('cfg-kind',e('strong',null,verdict(x)),detail(x)),
        e('code',{class:'cfg-sign'},sign(x)));
    }));
  }
  function slotBank(group,label,short) {
    return box('cfg-bank',e('strong',null,label),box('cfg-sockets',...group.map((p,i)=>
      box('cfg-port'+(p?(p.ok?(p.role==='SPINNER'?'':' assigned'):' problem'):''),e('span',null,short+i),
        e('b',null,p?(p.collision?'×':p.role?(p.ok?'':'!')+p.role:'?'):'—')))));
  }
  function hubBlock(h) {
    return e('section',{class:'block cfg-hub'},box('row flow',
      e('h3',null,h.label+' · '+(h.address===T.namedProfile.control?'Control Hub':'Модуль')),
      e('span',null,'USB '+h.portal+' · адрес '+(h.address<0?'?':h.address))),
      slotBank(h.motor,'Моторы','M'),slotBank(h.servo,'Серво','S'));
  }
  function text(data,source) {
    const lines=['Temirobot NEXT · сверка имён · '+source,
      'Только XML и ожидаемые направления в коде. Проверка с наставником обязательна.',
      'Имена и типы сопоставлены отдельно. Это не допуск к движению.',''];
    for(const x of data.pins) {
      const named=x.alias&&x.status==='FOUND'?(x.items[0].alias?x.alias:x.name):nameList(x);
      lines.push([x.role,title[x.role],named,verdict(x),detail(x),sign(x)].filter(Boolean).join(' · '));
    }
    lines.push('','Проверка',...review(data),'Прочих узлов вне проверки — '+data.unknown+'.',
      'Сравнить с активной конфигурацией на DS и подтвердить реальные устройства через Inspect.');
    return lines.join('\n')+'\n';
  }

  let current=null,source='',generation=0;
  function render() {
    const data=current,root=id('body'),hints=data?review(data):[];
    id('download').disabled=!data;
    id('clear').disabled=!data;
    id('source').textContent=source||'Только имена из кода';
    const lookup=data?box('cfg-groups',...Object.entries(data.groups).map(([g,v])=>
      box(v?'':'flagged',e('strong',null,names[g]),e('span',null,v?'Имена в XML':data.conflict&&g!=='camera'?'Проверить схему':'Сверить вручную')))):null;
    const pins=data?data.pins:C.pinList.map(x=>({...x,items:[]}));
    const caution='Проверьте на DS, что выбрана та же конфигурация. Файл не подтверждает подключение, тип физического мотора, направление вращения или ход заслонки.';
    const details=box('stack');
    if(data) {
      if(hints.length) details.append(box('block cfg-warning',e('h3',null,'Что сверить'),
        e('ul',{id:'cfg-issues'},...hints.map(v=>e('li',null,v)))));
      details.append(...data.hubs.map(hubBlock),
        note('H — порядок модулей в файле. M и S — разные разъёмы. Прочерк означает отсутствие записи известного привода, × — повтор канала, ! — проверьте роль, ? — другое имя. Прочих узлов вне проверки — '+data.unknown+'.'));
    } else {
      details.append(box('block',e('h3',null,'Как проверить схему'),
        e('ol',null,e('li',null,'Вместе с наставником найдите копию активного XML из папки FIRST на Robot Controller.'),
          e('li',null,'Нажмите «Открыть XML». Проверьте имена, типы и каналы каждого Hub.'),
          e('li',null,'Для переднего правого колеса нужен один мотор с именем AmirRight или frontRight.'),
          e('li',null,'Сверьте вывод с режимом Diagnostics → Inspect до физических проб.')),
        note('Доступны два вымышленных примера для изучения панели без оборудования. Не копируйте из них номера портов.')));
    }
    root.replaceChildren(...[lookup,box('cfg-content',
      box('block cfg-list',e('h3',null,'Имена и направления'),
        note('FORWARD и REVERSE задаются программой. Они не берутся из XML. Для питания и управления действуют отдельные проверки.'),
        pinsTable(pins)),details),note(caution)].filter(Boolean));
  }
  function show(data,label) {
    generation++;
    current=data;
    source=label;
    message(id('error'));
    render();
  }
  const demo=bad=>`<Robot type="FirstInspires-FTC">
  <LynxUsbDevice name="Example" serialNumber="(embedded)" parentModuleAddress="173">
    <LynxModule name="Hub" port="173">
      <RevRobotics20HDHexMotor name="frontLeft" port="0"/>
      <RevRobotics20HDHexMotor name="AmirRight" port="1"/>
      <RevRobotics20HDHexMotor name="backLeft" port="2"/>
      <RevRobotics20HDHexMotor name="backRight" port="3"/>
      <LynxEmbeddedIMU name="imu" port="0" bus="0"/>
    </LynxModule>
    <LynxModule name="Expansion" port="2">
      <RevRoboticsCoreHexMotor name="${bad?'Intake':'intake'}" port="0"/>
      <RevRobotics40HDHexMotor name="shooterLeft" port="1"/>
      <RevRobotics40HDHexMotor name="shooterRight" port="2"/>
      ${bad?'<Motor name="frontRight" port="3"/><ContinuousRotationServo name="servo" port="1"/>':'<Servo name="servo" port="1"/>'}
    </LynxModule>
  </LynxUsbDevice>
  <EthernetDevice name="limelight" serialNumber="example" ipAddress="172.29.1.1"/>
</Robot>`;
  async function read(file) {
    if(!file) return;
    show(null,'Чтение XML');
    const stamp=generation;
    id('clear').disabled=false;
    try {
      if(!/\.xml$/i.test(file.name)||!file.size||file.size>C.MAX) throw new Error('Выберите один XML до 128 КиБ включительно.');
      const raw=await file.text();
      if (stamp!==generation) return;
      show(C.parse(raw),'Файл команды');
    } catch(err) {
      if(stamp!==generation) return;
      show(null,'Файл не принят');
      message(id('error'),err instanceof DOMException?'Не удалось прочитать файл на этом устройстве.':err.message);
    }
  }
  function action(key,label,fn,style='btn outline',symbol) {
    const b=btn(label,fn,style,symbol); b.id='cfg-'+key; return b;
  }
  T.modules.wiring={init(){
    const input=e('input',{type:'file',id:'cfg-input',accept:'.xml',hidden:true});
    input.addEventListener('change',()=>{const next=input.files[0];input.value='';read(next);});
    T.$('wiring').append(viewIntro('Карта подключений',
      'Сопоставьте копию XML с именами T4 и T5. Панель работает локально и не изменяет конфигурацию.','FTC SDK 12'),
      box('actions',input,action('open','Открыть XML',()=>input.click(),'btn primary','folder'),
        action('demo','Пример',()=>show(C.parse(demo(false)),'Учебная схема')),
        action('fault','Пример с ошибками',()=>show(C.parse(demo(true)),'Учебные ошибки')),
        action('download','Список TXT',()=>{if(current)save('Temirobot-checklist.txt',text(current,source),'text/plain;charset=utf-8');},'btn outline','save'),
        action('clear','Сбросить',()=>show(null,''),'link'),
        e('a',{href:'#log',class:'link'},'Журнал',icon('east')),
        e('strong',{id:'cfg-source',role:'status'})),
      e('p',{id:'cfg-error',class:'error',role:'alert',hidden:true}),
      e('div',{id:'cfg-body',class:'stack'}));
    render();
  }};
})();
