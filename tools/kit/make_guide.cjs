/* Compile local Markdown at packaging time only. Viewer needs no JavaScript libraries or network.
 * Node >=22, marked 17.0.5. Run against a reviewed repository or its verified source ZIP. */
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const {marked}=require('marked');
const root=path.resolve(__dirname,'../..');
const read=file=>fs.readFileSync(path.join(root,file),'utf8');
const [rev,out]=process.argv.slice(2);
assert.match(rev,/^[0-9a-f]{40}$/);
assert.ok(out && !fs.existsSync(out),'Use a new name for the output HTML');
const version=rev.slice(0,12),archive=`Temirobot-NEXT-source-${version}.zip`;
const groups=[
 ['На тренировке',[
  ['start','План занятия'],['mentor','Проверка с наставником'],['drivers','Два водителя'],
  ['live','Живая тренировка Duo'],['diagnostics','Поиск неисправности'],['limitations','Что ещё не проверено']]],
 ['Шасси и оборудование',[
  ['wiring','Карта подключений'],['wheels','Энкодеры'],['drive','Ручной ход'],['profile','Профиль робота'],
  ['biobuzz_practice','Manual и Drive · T4'],['mechanisms','Механизмы · T4']]],
 ['Камера и измерения',[
  ['limelight_next','Мячи сезона и AprilTag'],['black_practice','Чёрные мячи'],['black_lab','BB9.5 и вариант D'],
  ['frame_series','Разметка кадров'],['limelight_9','Настройка BB9.5'],['camera_log','Журнал камеры'],
  ['lens','Объектив'],['camera_mount','Крепление камеры'],['floor','Положение мяча'],['vision_bench','Точность и задержка']]],
 ['Матч и стратегия',[
  ['simulation','Тренажёр BIOBUZZ'],['virtual_matches','Виртуальные матчи'],['season','Результаты сезона'],
  ['scout','Разбор партнёров'],['experiments','Сравнение проб'],['rules_compliance','Правила и ограничения'],
  ['updates_qa','Бюллетени и вопросы']]],
 ['Программирование',[
  ['programmer','Сборка и запуск'],['architecture','Архитектура'],['navigation','Навигация'],
  ['telemetry','Телеметрия и журналы'],['java_for_team','Java для команды'],['test_report','Отчёт испытаний'],
  ['engineering_research','Выбор решений'],['audit','Проверка старого кода'],['migration','Перенос кода'],['readme','Обзор проекта']]],
 ['Материалы до NEXT',[
  ['first_practice','Первая тренировка · T1'],['rules','Правила · архив'],['sources','Источники · архив'],
  ['vision','Камера · архив'],['strategy','Стратегия · архив'],['worklog','История разработки']]]
];
const docs=new Map();
const escape=s=>String(s).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
for(const [,list] of groups)for(const [id,title] of list){
  if(id==='start')continue;
  const file=(id==='readme'||id==='worklog'?'':'docs/')+id.toUpperCase()+'.md';
  assert.ok(!docs.has(file));
  docs.set(file,{id,title});
}
for(const file of fs.readdirSync(path.join(root,'docs')).filter(x=>x.endsWith('.md')))
  assert.ok(docs.has('docs/'+file),'Missing guide chapter '+file);
const upcoming=new Set(),paths=new Set(),hosted=new Set();
const direct=p=>/^(?:docs\/[^/]+\.(?:pdf|svg)|sim\/index\.html|limelight\/(?:black_balls_9|biobuzz)\.py|limelight\/next-config\.json)$/.test(p);
function local(raw,file){
  const [ref,...rest]=raw.replaceAll('&amp;','&').split('#');
  const p=path.posix.normalize(path.posix.join(path.posix.dirname(file),decodeURIComponent(ref)));
  const target=path.resolve(root,p);
  assert.ok(target.startsWith(root+'/')&&!p.startsWith('.') && fs.existsSync(target),file+' points outside source or is missing: '+p);
  if(docs.has(p))return {href:'#'+docs.get(p).id};
  if(direct(p)) {
    hosted.add(p);
    return {href:p+(rest.length?'#'+rest.join('#'):'')};
  }
  assert.ok(!p.split('/').some(k=>k.startsWith('.')),'Only source documents: '+p);
  paths.add(p);
  return {href:archive,source:p};
}
function attributes(raw,file,isImage) {
  if(/^https?:\/\//i.test(raw)){
    assert.ok(!isImage,'External dependencies not allowed in the guide.');
    return 'href="'+escape(raw.replaceAll('&amp;','&'))+'" target="_blank" rel="noopener noreferrer"';
  }
  const {href,source}=local(raw,file);
  assert.ok(!isImage || !source,'Picture cannot be located in zip');
  let result=(isImage?'src':'href')+'="'+escape(href)+'"';
  if(source)result+=' data-source="'+escape(source)+'"';
  if(href.startsWith('sim/') || href.endsWith('.pdf'))result+=' target="_blank" rel="noopener"';
  if(!isImage && href.startsWith('limelight/'))result+=' download';
  return result;
}
function render(file,{id,title}) {
  const renderer=new marked.Renderer();
  renderer.html=({text})=>escape(text);
  renderer.link=function({tokens,href}){return '<a '+attributes(href,file,false)+'>'+this.parser.parseInline(tokens)+'</a>';};
  renderer.image=({text,href})=>'<img '+attributes(href,file,true)+' alt="'+escape(text)+'" loading="lazy">';
  const head=read(file).replace(/\r\n/g,'\n');
  let article=marked.parse(head,{gfm:true,async:false,renderer});
  article=article.replaceAll('<table>','<div class="scroll" tabindex="0"><table>').replaceAll('</table>','</table></div>');
  const count=article.match(/<input disabled="" type="checkbox">/g)?.length||0;
  if(id==='mentor'){
    assert.ok(count>=10,'Incomplete mentor checklist');
    article=article.replaceAll('<input disabled="" type="checkbox">','<input type="checkbox" class="check">');
    article=article.replace('</h1>','</h1>'+read('tools/kit/checks.html'));
  }
  const old=groups.at(-1)[1].some(([key])=>key===id);
  if(old)article='<p class="warning">Материал прежней версии. Для работы с роботом откройте <a href="#mentor">актуальный порядок испытаний NEXT</a>.</p>'+article;
  const group=groups.find(([,list])=>list.some(([key])=>key===id))[0];
  assert.ok(article.includes('<h1>'),file+' has no title');
  return `<article hidden id="${id}" data-label="${escape(title)}" data-part="${escape(group)}">
    <div class="context">${escape(group)} <span>/</span> ${escape(file)}</div>
    ${article}
    <footer><a href="#start">Вернуться к плану</a><a href="#mentor">Проверка с наставником</a></footer>
    </article>`;
}
const navigation=groups.map(([label,list])=>`<section><h2>${escape(label)}</h2>${list.map(([id,title])=>
  `<a href="#${id}">${escape(title)}</a>`).join('')}</section>`).join('\n');
const parts={
  style:read('tools/kit/guide.css'),navigation,chapters:Array.from(docs).map(([file,meta])=>render(file,meta)).join('\n'),
  script:read('tools/kit/guide.js'),version,archive
};
const html=read('tools/kit/guide.html').replace(/@@([a-z]+)@@/g,(s,key)=>{
  assert.ok(Object.hasOwn(parts,key),s);
  return parts[key];
});
assert.doesNotMatch(html,/@@[a-z]+@@/);
assert.equal((html.match(/<script>/g)||[]).length,1);
for(const match of html.matchAll(/\bhref="#([^"]*)"/g))if(!html.includes('id="'+match[1]+'"'))upcoming.add(match[1]);
assert.equal(upcoming.size,0,[...upcoming].join(','));
fs.writeFileSync(out,html,{encoding:'utf8',flag:'wx'});
console.log('Guide compiled',version,'chapters',docs.size+1,'source links',paths.size,'local media',hosted.size,'bytes',Buffer.byteLength(html));
