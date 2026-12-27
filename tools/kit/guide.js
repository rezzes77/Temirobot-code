(() => {
  'use strict';
  const by=id=>document.getElementById(id);
  const nav=document.querySelector('nav');
  const anchors=[...nav.querySelectorAll('a')];
  const pages=Array.from(document.querySelectorAll('main article'));
  const normalize=text=>text.toLowerCase().replaceAll('ё','е').replace(/\s+/gu,' ').trim();
  const currentId=()=>pages.some(page=>'#'+page.id===location.hash)?location.hash.slice(1):'start';
  const names=new Map(pages.map(page=>[page.id,normalize([page.dataset.label,page.dataset.part,page.textContent].join(' '))]));
  const search=by('query');
  const menu=by('menu');
  const mobile=matchMedia('(max-width: 850px)');
  function expanded(on) {
    document.body.classList.toggle('expanded',on);
    by('toggle').setAttribute('aria-expanded',String(on));
    menu.inert=mobile.matches&&!on;
    if(on&&mobile.matches)menu.scrollTop=0;
  }
  expanded(false);
  mobile.addEventListener('change',()=>expanded(false));
  by('toggle').onclick=()=>{const open=!document.body.classList.contains('expanded');expanded(open);if(open)search.focus();};
  by('print').onclick=()=>window.print();
  const close=()=>by('source').close();
  by('close').onclick=close;
  let highlights=[],position=-1;
  function move() {
    if(!highlights.length)return;
    if(position>=0)highlights[position].classList.remove('active');
    position=(position+1)%highlights.length;
    const mark=highlights[position];mark.classList.add('active');
    by('match').textContent='Совпадение '+(position+1)+' / '+highlights.length+' ↓';
    mark.scrollIntoView({block:'center'});
  }
  by('match').onclick=move;
  function highlight(page,advance) {
    for(const note of highlights) {
      const parent=note.parentNode;
      note.replaceWith(document.createTextNode(note.textContent));parent.normalize();
    }
    highlights=[];position=-1;by('match').hidden=true;
    const term=normalize(search.value);
    if(!term||term.length<2)return;
    const walker=document.createTreeWalker(page,NodeFilter.SHOW_TEXT);
    const nodes=[];
    for(let el=walker.nextNode();el;el=walker.nextNode()){
      if(!el.parentElement.closest('svg,button,input,textarea,mark,#checks,footer,pre') && normalize(el.data).includes(term))nodes.push(el);
    }
    for(const node of nodes) {
      if(highlights.length>=300)break;
      const content=node.data;
      const fold=content.toLowerCase().replaceAll('ё','е');
      let start=0;
      const fragment=document.createDocumentFragment();
      for(let i=fold.indexOf(term);i!==-1&&highlights.length<300;i=fold.indexOf(term,start)) {
        fragment.append(content.slice(start,i));
        const mark=document.createElement('mark');mark.textContent=content.slice(i,i+term.length);
        highlights.push(mark);fragment.append(mark);start=i+term.length;
      }
      fragment.append(content.slice(start));node.replaceWith(fragment);
    }
    if(!highlights.length)return;
    by('match').hidden=false;
    by('match').textContent='Совпадения · '+highlights.length+' ↓';
    if(advance)move();
  }
  function show() {
    const id=currentId(),page=by(id);
    for(const element of pages)element.hidden=element!==page;
    anchors.forEach(a=>{if(a.hash==='#'+id)a.setAttribute('aria-current','page');else a.removeAttribute('aria-current');});
    document.title=page.dataset.label+' · Temirobot NEXT';
    expanded(false);
    by('body').focus({preventScroll:true});
    window.scrollTo(0,0);
    highlight(page,true);
    const active=nav.querySelector('[aria-current]');
    if(active && !mobile.matches && !active.hidden && !search.value) {
      const top=active.getBoundingClientRect().top;
      if(top<120||top>innerHeight-50)menu.scrollTop+=top-innerHeight*.35;
    }
  }
  function filter() {
    const query=normalize(search.value);
    let count=0;
    for(const a of anchors){
      a.hidden=!!query&&!names.get(a.hash.slice(1)).includes(query);
      if(!a.hidden)count++;
    }
    for(const section of nav.children)section.hidden=!section.querySelector('a:not([hidden])');
    by('matches').hidden=!query;
    by('matches').textContent=count?'Разделов найдено · '+count:'Совпадений нет. Сократите запрос.';
    highlight(by(currentId()),false);
  }
  search.addEventListener('input',filter);
  search.addEventListener('keydown',event=>{
    if(event.key==='Enter') {
      event.preventDefault();nav.querySelector('a:not([hidden])')?.click();
    }
  });
  addEventListener('hashchange',show);
  document.addEventListener('click',event=>{
    const link=event.target.closest('a');
    if(document.body.classList.contains('expanded')&&!event.target.closest('#menu,#toggle'))expanded(false);
    if(!link)return;
    if(link.hasAttribute('data-source')) {
      event.preventDefault();by('location').textContent=link.dataset.source;by('source').showModal();
    } else if(link.getAttribute('href')==='#body') {
      event.preventDefault();by('body').focus();
    } else if(link.getAttribute('href')==='#'+currentId()) {
      event.preventDefault();show();
    }
  });
  document.addEventListener('keydown',event=>{
    if(by('source').open || event.ctrlKey || event.metaKey || event.altKey)return;
    if(event.key==='Escape'){
      if(search.value) {search.value='';filter();}
      else {expanded(false);if(mobile.matches)by('toggle').focus();}
    }
    if(event.key==='/'&&!event.target.closest('input,textarea')){
      event.preventDefault();if(mobile.matches)expanded(true);search.focus();search.select();
    }
  });

  const checks=[...document.querySelectorAll('#mentor .check')];
  checks.forEach((c,i)=>{
    c.id='row-'+i;
    const li=c.parentElement;
    const label=document.createElement('label');
    label.htmlFor=c.id;
    while(c.nextSibling)label.append(c.nextSibling);
    li.append(label);li.classList.add('task');
  });
  const local=new Date();
  by('day').value=new Date(local.getTime()-local.getTimezoneOffset()*60000).toISOString().slice(0,10);
  const notes=()=>by('notes').value.trim(),rig=()=>by('rig').value.trim();
  const count=()=>checks.filter(c=>c.checked).length+' из '+checks.length;
  const text=()=>['TEMIROBOT NEXT · Лист испытаний',by('start').querySelector('.context').textContent,
    'Дата '+(by('day').value||'не указана'),'Робот '+(rig()||'не указан'),'Отмечено '+count(),'',
    ...checks.map(c=>(c.checked?'[x] ':'[ ] ')+c.nextElementSibling.textContent.trim()),
    '','Наблюдения',notes()||'Нет записей','','Этот лист не даёт автоматического допуска к движению и соревнованиям.',''].join('\n');
  let snapshot=text(),dirty=false;
  const refresh=()=>{
    dirty=text()!==snapshot;
    by('progress').textContent='Отмечено '+count()+(dirty?' · не сохранено':'');
    by('paper-notes').textContent=['Дата '+(by('day').value||'_____________'),'Робот '+(rig()||'___________________'),
      'Отмечено '+count(),'Наблюдения',notes()||'_____________________________________________'].join('\n');
  };
  by('mentor').addEventListener('input',refresh);
  by('reset').onclick=()=>{
    if(!confirm('Очистить все отметки и записи в этой вкладке? Ранее скачанные файлы сохранятся.'))return;
    for(const c of checks)c.checked=false;
    by('notes').value='';by('rig').value='';snapshot=text();refresh();
  };
  by('save').onclick=()=>{
    const result=text();
    const href=URL.createObjectURL(new Blob(['\ufeff'+result],{type:'text/plain;charset=utf-8'}));
    const a=document.createElement('a');
    a.href=href;a.download='Temirobot-check-'+(by('day').value||'session')+'.txt';
    document.body.append(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(href),30000);
    snapshot=result;refresh();by('progress').textContent=count()+' · проверьте загрузки';
  };
  addEventListener('beforeunload',event=>{if(dirty){event.preventDefault();event.returnValue='';}});
  refresh();show();
})();
