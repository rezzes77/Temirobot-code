(() => {
  'use strict';
  const { $, $$, e, btn, icon, desktop, modules, match, modal, close, notify }=window.Temi;
  for (const part of $$('[data-i]')) part.replaceWith(icon(part.dataset.i));
  const sectionNames={match:'Матч',crew:'Duo',runs:'Серии',season:'Сезон',navigation:'Навигация',log:'Журнал',labels:'Разметка'};
  sectionNames.practice='Наблюдатель';
  sectionNames.optics='Limelight';
  sectionNames.black='Чёрные мячи BB9.5';
  sectionNames.mount='Крепление Limelight';
  sectionNames.intrinsics='Объектив Limelight';
  sectionNames.wheels='Энкодеры колёс';
  sectionNames.wiring='Карта подключений';
  sectionNames.score='Пересчёт очков';
  sectionNames.live='Живая тренировка Duo';
  sectionNames.scout='Команды и протоколы';
  let page;
  function menu(isOpen) {
    $('pages').classList.toggle('open',isOpen);
    $('menu').setAttribute('aria-expanded',String(isOpen));
    $('menu').replaceChildren(icon(isOpen?'close':'menu'));
  }
  function visit() {
    const part=location.hash.slice(1);
    const id=Object.hasOwn(sectionNames,part)?part:'match';
    if(part==='workspace' && page) return;
    menu(false);
    $('dialog').close();
    if(page===id) return;
    if(page) modules[page]?.hide?.();
    page=id;
    for(const el of $$('.view')) el.hidden=el.id!==id;
    for(const a of $$('#pages a')) {
      const current=['practice','optics','black','mount','wiring','intrinsics'].includes(id)?'log':
        ['score','scout'].includes(id)?'season':id==='wheels'?'navigation':id==='live'?'crew':id;
      if(a.hash==='#'+current) a.setAttribute('aria-current','page');
      else a.removeAttribute('aria-current');
    }
    document.title=sectionNames[id]+' · Temirobot BIOBUZZ';
    if(modules[id]) {
      const module=modules[id];
      if (!module.ready) { module.init?.(); module.ready=true; }
      module.show?.();
    }
    window.scrollTo(0,0);
  }
  $('dialog-close').onclick=close;
  $('dialog').onclick=ev=>{
    if(ev.target!==$('dialog')) return;
    const rect=$('dialog').getBoundingClientRect();
    if(ev.clientX<rect.left || ev.clientX>rect.right || ev.clientY<rect.top || ev.clientY>rect.bottom) close();
  };
  $('menu').onclick=()=>menu(!$('pages').classList.contains('open'));
  $('pages').onclick=()=>menu(false);
  document.querySelector('.skip').onclick=ev=>{
    ev.preventDefault(); $('workspace').focus(); $('workspace').scrollIntoView({block:'start'});
  };
  document.addEventListener('keydown',ev=>{
    if(ev.key==='Escape' && $('pages').classList.contains('open')) { menu(false); $('menu').focus(); }
  });
  document.addEventListener('pointerdown',ev=>{ if(!ev.target.closest('header') && $('pages').classList.contains('open')) menu(false); });
  $('close-app').hidden=!desktop;
  $('connection').lastChild.textContent=desktop?'Локально':'Офлайн';
  $('connection').title=desktop?'Симулятор работает только на этом компьютере':'Доступны встроенные сценарии';
  $('close-app').onclick=()=>modal('Завершить симулятор?',e('p',null,'Локальный процесс Java остановится. Файлы и журналы останутся на компьютере.'),
    e('div',{class:'actions'},btn('Продолжить работу',close),
      btn('Завершить',async()=>{
        try {
          const res=await fetch('/api/stop',{method:'POST',headers:{'X-Temirobot-Stop':'yes'}});
          if (!res.ok) throw new Error();
          close(); $('close-app').hidden=true;
          modal('Симулятор остановлен',e('p',null,'Перед закрытием вкладки скачайте нужные файлы. Для новых расчётов снова запустите Temirobot.'));
        } catch { close(); notify('Связи с локальным процессом нет.'); }
      },'btn primary','power')));
  $('help').onclick=()=>modal('Тренировка в Temirobot',
    e('div',{class:'actions'},window.Temi.paper(false,'paper-crew'),window.Temi.paper(true,'paper-board')),
    e('p',null,desktop?'Задайте условия и нажмите «Рассчитать матч». Повторите тот же номер с другим профилем, оставив остальные настройки.':
      'Открыты 29 встроенных повторов. Чтобы менять старт и сочетания условий, запустите Start.command на Mac или Start.cmd на Windows.'),
    e('p',{class:'callout'},'Это локальная модель. Команды не передаются роботу. Параметры синтетической механики непригодны для настройки моторов.'),
    e('h3',null,'Поле и камера'),
    e('p',null,'Жёлтым отмечен Temirobot и его фактический путь в модели. Белый пунктир показывает план AUTO, зелёный — путь по одометрии. Зона LZ нужна для парковки. R1 и R2 играют за красных, B1 и B2 за синих.'),
    e('p',null,'Камера показывает проекцию, рассчитанную для симулятора. Идентификаторы меток меняются вместе с верхней CELL. Качество — оценка геометрии и полноты группы.'),
    e('h3',null,'Управление повтором'),
    e('p',null,'Пробел запускает и приостанавливает повтор. Стрелки смещают время на секунду, с Shift — на один кадр. Home и End переходят к старту и итогу. Escape закрывает окно.'),
    e('p',null,'Нажмите на счёт для разбора очков и раскладки 56 мячей. Нажмите на изображение камеры для просмотра координат. Выберите событие для перехода к нему на поле. «Сохранить» выгружает весь повтор в JSON.'),
    e('h3',null,'Данные с тренировки'),
    e('p',null,'В разделе «Журнал» выберите «Limelight» для разбора записей ColorCheck и TagCheck. Клавиша X после START включает чтение с записью чисел. После B дождитесь SAVED. Перенесите файл JSONL с контроллера после STOP.'),
    e('p',null,'В Duo разбирайте нажатия обоих водителей по шагам. Запуск через Java позволяет продолжить урок с любого шага, отключить виртуальный датчик и открыть журнал модели.'),
    e('p',null,'«Журнал» открывает CSV с контроллера. Там же «Наблюдатель A/B» позволяет отдельно отметить измеренные результаты. «Разметка» готовит метки для снимков. Файлы читаются в браузере. Скачайте свои записи перед закрытием страницы.'),
    btn('Выбрать повтор',()=>{close(); if(page!=='match') { location.hash='match'; window.setTimeout(match.showLibrary,100); } else match.showLibrary();},'btn primary','library'));
  window.addEventListener('hashchange',visit);
  visit();
})();
