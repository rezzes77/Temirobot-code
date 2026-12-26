/* Shared offline UI helpers. No arbitrary HTML, uploads or remote fonts. */
(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const $$ = (query, root = document) => [...root.querySelectorAll(query)];
  const desktop = document.documentElement.dataset.engine === 'desktop' &&
    location.protocol === 'http:' && location.hostname === '127.0.0.1';
  const e = (tag, attrs, ...parts) => {
    const el = document.createElement(tag);
    for (const [key, value] of Object.entries(attrs || {})) {
      if (value == null || value === false) continue;
      if (key.startsWith('on') && typeof value === 'function') el.addEventListener(key.slice(2), value);
      else if (key === 'class') el.className = value;
      else if (key === 'checked' || key === 'disabled' || key === 'hidden') el[key] = !!value;
      else el.setAttribute(key, String(value));
    }
    for (const item of parts.flat()) if (item !== false && item != null) el.append(item);
    return el;
  };
  const glyphs = {
    duo: 'M8 6h8c3 0 4 2 5 5l1 6c0 3-2 4-4 2l-3-3H9l-3 3c-2 2-4 1-4-2l1-6c1-3 2-5 5-5zM6 11h4M8 9v4m7-2h.2M18 9h.2',
    field: 'M3 3h18v18H3zM3 12h18M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0M9 3v3h6V3m-6 18v-3h6v3',
    compare: 'M3 4v16h18M7 16V9m5 7V4m5 12v-5',
    cup: 'M7 3h10v5c0 4-2 7-5 7s-5-3-5-7zM7 5H3c0 4 1 6 5 6m9-6h4c0 4-1 6-5 6m-4 4v5m-4 1h8',
    route: 'M7 17a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0M17 7a2.5 2.5 0 1 1 5 0 2.5 2.5 0 0 1-5 0M7 17h9a2.5 2.5 0 0 0 0-5H8a2.5 2.5 0 0 1 0-5h9',
    pulse: 'M2 12h5l3-9 4 18 3-9h5',
    focus: 'M8 3H3v5m13-5h5v5M3 16v5h5m13-5v5h-5M16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
    laptop: 'M4 16V5h16v11M2 17h20l-2 2H4z',
    help: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M9 9a3 3 0 0 1 6 0c0 2-3 2.5-3 5m0 3v.1',
    power: 'M12 2v10M6 5a9 9 0 1 0 12 0',
    library: 'M3 4h4v16H3zm7 0v16m4-15 3-1 4 15-3 1z',
    refresh: 'M20 8a8.5 8.5 0 0 0-15-1L3 10m0-6v6h6m-5 6a8.5 8.5 0 0 0 15 1l2-3m0 6v-6h-6',
    folder: 'M3 18V5h7l2 3h9v3M3 19l2-8h17l-3 8z',
    save: 'M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4',
    shuffle: 'M3 6h3c6 0 6 12 12 12h3m-3-3 3 3-3 3M3 18h3c1.5 0 2-.6 3-1.5M15 7.5c1-.9 1.5-1.5 3-1.5h3m-3-3 3 3-3 3',
    layers: 'm2 8 10-5 10 5-10 5zM2 12l10 5 10-5M2 16l10 5 10-5',
    expand: 'M9 4H4v5m11-5h5v5M4 15v5h5m11-5v5h-5',
    shrink: 'M4 9h5V4m11 5h-5V4M4 15h5v5m11-5h-5v5',
    first: 'M5 5v14M19 5 8 12l11 7z',
    prev: 'M11 6 5 12l6 6m7-12-6 6 6 6',
    next: 'M5 6l6 6-6 6m7-12 6 6-6 6',
    play: 'M7 4v16l13-8z',
    pause: 'M6 5h4v14H6zM14 5h4v14h-4z',
    score: 'M3 5h18v15H3zM3 10h18m-9 0v10M7 5V3m10 2V3',
    east: 'M3 12h17m-7-7 7 7-7 7',
    camera: 'M3 7h4l2-3h6l2 3h4v13H3zM16 13a4 4 0 1 1-8 0 4 4 0 0 1 8 0',
    close: 'M6 6l12 12M18 6 6 18',
    menu: 'M3 6h18M3 12h18M3 18h18',
    check: 'm4 12 5 5L20 6',
    alert: 'm12 3 10 17H2zM12 9v4m0 3v.1',
    undo: 'm8 4-5 5 5 5M3 9h11a6 6 0 0 1 0 12',
    erase: 'M4 6h16M9 3h6M6 6l1 15h10l1-15M10 10v7m4-7v7',
    image: 'M3 4h18v16H3zM3 17l5-5 4 4 4-6 5 7M9 8a1 1 0 1 1-2 0 1 1 0 1 1 2 0',
    up: 'M12 20V4m-7 7 7-7 7 7'
  };
  const icon = name => {
    const ns = 'http://www.w3.org/2000/svg', svg = document.createElementNS(ns, 'svg');
    for (const [key,value] of Object.entries({
      viewBox: '0 0 24 24', width: 20, height: 20, fill: ['play', 'pause'].includes(name) ? 'currentColor' : 'none',
      stroke: 'currentColor', 'stroke-width': 1.8, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true'
    })) svg.setAttribute(key, value);
    const path = document.createElementNS(ns, 'path');
    path.setAttribute('d', glyphs[name] || glyphs.help);
    svg.append(path);
    return svg;
  };
  const btn = (text, handler, style = 'btn outline', glyph) =>
    e('button', {class: style, type: 'button', onclick: handler}, glyph && icon(glyph), text);
  const pair = (label, value) => e('div', null, e('dt',null,label), e('dd',null,value));
  const option = (value, label) => e('option', {value}, label);
  const fill = (target, names) => target.replaceChildren(...Object.entries(names).map(([id, name]) => option(id, name)));
  const message = (target, msg = '') => { target.hidden = !msg; target.textContent = msg; };
  const clamp = (x, lo, hi) => Math.max(lo, Math.min(hi, x));
  const formats = new Map();
  const num = (x, places = 0) => {
    if (!Number.isFinite(x)) return '—';
    if (!formats.has(places)) formats.set(places, new Intl.NumberFormat('ru-RU', {
      minimumFractionDigits: places, maximumFractionDigits: places
    }));
    return formats.get(places).format(x);
  };
  const pct = (part, all = 1, places = 1) => all && Number.isFinite(part) ? num(part*100/all, places)+'%' : '—';
  const time = (ms, precise = true) => {
    const tenth = Math.round(Math.max(0, ms)/100);
    return Math.floor(tenth/600)+':'+String(Math.floor(tenth/10)%60).padStart(2, '0') +
      (precise ? '.'+tenth%10 : '');
  };
  const save = (name, content, type = 'application/json') => {
    const url = URL.createObjectURL(new Blob([content], {type}));
    const a = e('a', {href: url, download: name});
    document.body.append(a);
    a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  };
  const modal = (title, ...children) => {
    const d = $('dialog');
    if (!d.open) {
      window.dispatchEvent(new Event('temi:pause'));
      d.showModal();
    }
    $('dialog-title').textContent = title;
    $('dialog-body').replaceChildren(...children);
    $('dialog-body').scrollTop = 0;
    $('dialog-close').focus({preventScroll:true});
  };
  const close = () => $('dialog').close();
  let toastTimer;
  function notify(text) {
    clearTimeout(toastTimer);
    message($('toast'), text);
    toastTimer = setTimeout(() => message($('toast')), 4000);
  }
  const viewIntro = (title, summary, tag) => e('div', {class:'intro'},e('div', null,
    e('h2',null,title),e('p',null,summary)),tag && e('span',{class:'tag'},tag));
  const key = values => values.slice(0,6).join('/');
  const name = {
    profile: {CONSERVATIVE:'Осторожный', BALANCED:'Баланс', NAVIGATION:'Навигация', PARKING:'Парковка'},
    hint: {CONSERVATIVE:'Точка и возврат', BALANCED:'CELL и парковка', NAVIGATION:'Четыре точки', PARKING:'Короткий маршрут'},
    variant: {BASE:'Базовые', DIM:'Мало света', SLICK:'Скользкое поле', TIGHT:'Тугой HIVE', LOOSE:'Лёгкий HIVE',
      SLOW_PARTNER:'Медленный партнёр', HIVE_ONLY:'Без FLOWER', DRIVE_ONLY:'Только шасси'},
    fault: {NONE:'Без сбоя', CAMERA:'Камера отключена', STALE:'Зависший кадр', IMU:'Нет курса IMU',
      ENCODER:'Пропал энкодер', JAM:'Заклинило шасси', BLOCKED:'Проезд закрыт', CANCEL:'Отмена AUTO',
      ACK:'Потеря ответа', DRIVER:'Отключён геймпад', SLIP:'Пробуксовка', ENTRY:'Нет сигнала входа', SCALE:'Ошибка масштаба'},
    kind: {QUALIFICATION:'Квалификация', PLAYOFF:'Плей-офф'},
    side: {RED:'Красный', BLUE:'Синий'},
    states: {READY:'Готов к старту', ROUTE:'Маршрут', OBSERVE:'Проверка CELL', WAIT:'Ожидание',
      PARK:'Возврат в зону', PARKED:'Маршрут завершён', STOP:'Остановка', TRANSITION:'Переход', SEEK:'Подъезд',
      ALIGN:'Выравнивание', COLLECT:'Сбор', PLAY:'Передача', REVIEW:'Сверка загрузки', END:'Матч завершён'},
    intent: {WAIT:'Ожидание', PARK:'Парковка', GET_POLLEN:'Сбор POLLEN', GET_NECTAR:'Сбор NECTAR', FLOWER:'Загрузка FLOWER', HIVE:'Игра в HIVE'},
    stage: {SETUP:'Начало AUTO', ROUTE:'Выход на маршрут', OBSERVE:'Проверка CELL', WAIT_ACK:'Ожидание ответа',
      PARK:'Возврат в зону', DONE:'Маршрут пройден', STOP:'Остановка AUTO'},
    reason: {START:'Старт', CHECKPOINT:'Точка пройдена', VIEW:'Проверка обзора', PENDING:'Ждём ответ',
      COMPLETED:'Маршрут завершён', BUDGET:'Резерв времени', NO_VIEW:'Нет свежей цели', IMU_LIMIT:'Нет курса IMU',
      LOAD_LIMIT:'Неясна загрузка', SENSOR:'Нет энкодеров', LOST:'Потеря позиции', CLOCK:'Сбой времени', CANCEL:'Ручная отмена',
      BLOCKED:'Проезд закрыт', TIME_LIMIT:'Лимит AUTO', LATE_ACK:'Нет ответа', STALLED:'Нет движения',
      BAD_ACK:'Ошибка ответа', VETO:'Отказ до передачи', DIVERGENCE:'Ошибка одометрии'},
    cam: {WARM:'Первый кадр', FLOOR:'Поле', TAG:'AprilTag', STALE:'Кадр просрочен', OFF:'Связи нет', PAUSED:'Пауза'},
    cluster: {NONE:'Нет меток', SINGLE:'Одна метка', NO_POSE:'Нет позы', GEOMETRY:'Геометрия', TRACKING:'Наблюдение',
      STABLE:'Стабильно', MOVING:'Смещение', REACQUIRE:'Поиск заново'},
    estimate: {UNINITIALIZED:'Нет данных', WHEELS:'Энкодеры', FUSED:'Колёса + IMU', IMU_REJECTED:'Без IMU', LOST:'Позиция потеряна'}
  };
  const view = (page) => { if (location.hash !== '#'+page) location.hash = page; };
  const fit = (canvas) => {
    const dpr=Math.min(devicePixelRatio || 1,2);
    const box=canvas.getBoundingClientRect();
    const w=Math.max(1,Math.round(box.width*dpr)), h=Math.max(1,Math.round(box.height*dpr));
    if (canvas.width!==w || canvas.height!==h) { canvas.width=w; canvas.height=h; }
    const ctx=canvas.getContext('2d');
    ctx.setTransform(w/Math.max(1,box.width),0,0,h/Math.max(1,box.height),0,0);
    return {ctx,w:box.width,h:box.height,dpr};
  };
  const paper = (target,id) => {
    const name=target?'CHARUCO_A4.pdf':'T5_FIELD_RU.pdf';
    const href=desktop?(target?'charuco-a4.pdf':'t5-field.pdf'):'../docs/'+name;
    return e('a',{id,href,download:name,class:'btn outline'},icon('save'),target?'Мишень A4':'Памятка T5');
  };
  window.Temi = {$,$$,e,icon,btn,pair,option,fill,message,clamp,num,pct,time,save,modal,close,notify,viewIntro,paper,
    desktop,name,key,view,fit,modules:{},hooks:{},colors:{red:'#c1383d',blue:'#1665b5',gold:'#f1b925',ink:'#162529',teal:'#08705e'}};
})();
