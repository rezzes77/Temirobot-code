/* Smoke-test the actual generated, portable file, including downloads. No network or robot. */
'use strict';
const path=require('node:path');
const fs=require('node:fs');
const {pathToFileURL,fileURLToPath}=require('node:url');
const {chromium}=require('playwright');
const assert=require('node:assert/strict');

async function main(){
  const file=path.resolve(process.argv[2]),preview=process.argv.includes('--preview');
  const root=path.dirname(file);
  const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||undefined,headless:true,
    args:['--disable-background-networking','--no-first-run','--disable-extensions','--disable-sync']});
  const faults=[];
  try {
    const context=await browser.newContext({locale:'ru',acceptDownloads:true,offline:true});
    const page=await context.newPage();
    page.setDefaultTimeout(6000);
    page.on('pageerror',e=>faults.push(e.message));
    page.on('request',r=>{if(/^https?:/.test(r.url()))faults.push('network');});
    page.on('console',msg=>{if(msg.type()==='error')faults.push(msg.text());});
    const at=css=>page.locator(css);
    const goto=async id=>{
      await page.evaluate(id=>location.hash=id,id);
      await at('#'+id).waitFor({state:'visible'});
    };
    await page.goto(pathToFileURL(file).href,{waitUntil:'domcontentloaded'});
    await at('#progress').waitFor({state:'attached'});
    const links=await page.evaluate(()=>[...document.querySelectorAll('a[href],img[src]')].map(a=>a.href||a.src));
    const all=await page.evaluate(()=>[...document.querySelectorAll('article')].map(x=>x.id));
    assert.equal(all.length,45);
    assert.equal(await at('main article:not([hidden])').count(),1);
    assert.equal(await at('nav [aria-current="page"]').getAttribute('href'),'#start');
    const pages=fs.readFileSync(preview?path.resolve(__dirname,'../../sim/index.html'):path.join(root,'sim/index.html'),'utf8');
    assert.equal(await at('a[href$=".pdf"]:not([target="_blank"])').count(),0);
    assert.equal(await at('#start a[href^="qa/"][target="_blank"]').count(),3);
    let local=0;
    for(const url of links){
      if(/^https?:/.test(url))continue;
      const u=new URL(url);assert.equal(u.protocol,'file:');
      const p=fileURLToPath(u);
      assert.ok(p.startsWith(root+path.sep));
      if(!preview)assert.ok(fs.existsSync(p),'missing local reference '+p);
      if(p===file&&u.hash)assert.ok(u.hash==='#body'||all.includes(u.hash.slice(1)),'bad chapter '+u.hash);
      if(p.split(path.sep).slice(-2).join('/')==='sim/index.html'&&u.hash)assert.ok(pages.includes('id="'+u.hash.slice(1)+'"'),u.hash);
      local++;
    }
    console.log('Guide link check',local,'local references,',links.length-local,'explicit external links');
    const frames=[{width:1366,height:838},{width:900,height:710},{width:375,height:770},{width:320,height:620}];
    for(const viewport of frames){
      await page.setViewportSize(viewport);
      for(const id of all){
        await goto(id);
        const issues=await page.evaluate(()=>{
          const bad=[];
          const root=document.querySelector('main article:not([hidden])');
          if(!root||document.documentElement.scrollWidth>innerWidth+1)bad.push('viewport overflow');
          for(const el of document.querySelectorAll('article:not([hidden]) *,header *')){
            if(!el.getClientRects().length||el.clientWidth<1||el.closest('svg'))continue;
            if(el.scrollWidth>el.clientWidth+4&&getComputedStyle(el).overflowX==='visible')
              bad.push([el.tagName,el.className,el.scrollWidth,el.clientWidth,el.textContent.slice(0,45)]);
          }
          return bad;
        });
        assert.deepEqual(issues,[],'Layout '+id+' at '+viewport.width+' '+JSON.stringify(issues.slice(0,3)));
        if(preview&&((id==='start'&&[1366,375].includes(viewport.width))||(id==='mentor'&&viewport.width===1366))){
          await page.screenshot({path:path.join(root,'page-'+id+'-'+viewport.width+'.png')});
        }
      }
    }
    console.log('Guide responsive PASS',all.length*frames.length,'chapter/width pairs');
    await page.setViewportSize(frames[0]);
    await goto('start');
    await page.keyboard.press('/');
    assert.equal(await page.evaluate(()=>document.activeElement.id),'query');
    await at('#query').fill('ошибоквыдуманныйтермин');
    assert.match(await at('#matches').textContent(),/нет/);
    await at('#query').fill('BB9.6D-LAB');
    await at('nav [href="#black_lab"]').click();
    await at('#black_lab').waitFor();
    assert.ok(await at('#black_lab mark').count()>0);
    await at('#match').click();
    await page.keyboard.press('Escape');
    assert.equal(await at('mark').count(),0);
    await at('#black_lab a[data-source]').first().click();
    await at('#source').waitFor();
    assert.match(await at('#location').textContent(),/\//);
    await at('#close').click();
    await goto('mentor');
    assert.equal(await at('#mentor .check').count(),16);
    await at('#rig').fill('Учебный робот № 1');
    await at('#notes').fill('Учебная проверка без подключения. Остановлено.');
    await at('#row-0').check();await at('#row-3').check();
    if(!preview){
      await goto('start');
      for(const name of ['verification','extended','durability']){
        const [report]=await Promise.all([page.waitForEvent('popup'),at('#start a[href="qa/'+name+'.txt"]').click()]);
        await report.waitForLoadState();
        assert.match(await report.locator('body').innerText(),/[А-Яа-яЁё]{4}/u,'unreadable Cyrillic in '+name);
        await report.close();
      }
      await goto('mentor');
      assert.match(await at('#notes').inputValue(),/Остановлено\./);
    }
    await goto('start');await goto('mentor');
    assert.equal(await at('#row-0').isChecked(),true);
    assert.match(await at('#progress').textContent(),/2 из 16/);
    const [saved]=await Promise.all([page.waitForEvent('download'),at('#save').click()]);
    const content=fs.readFileSync(await saved.path(),'utf8');
    assert.match(content,/Учебный робот № 1/);
    assert.match(content,/Остановлено\./);
    assert.equal(content.split('[x] ').length-1,2);
    assert.equal(content.split('[ ] ').length-1,14);
    await saved.delete();
    await page.emulateMedia({media:'print'});
    assert.equal(await at('#paper-notes').isVisible(),true);
    assert.match(await at('#paper-notes').innerText(),/Остановлено\./);
    assert.equal(await at('#notes').isVisible(),false);
    assert.equal(await at('article:visible').count(),1);
    // Check actual paged media with filled notes, in memory. Font metrics can differ by OS.
    const avoid=await at('#mentor > p:last-of-type').evaluate(p=>getComputedStyle(p).breakInside);
    assert.equal(avoid,'avoid');
    const print=await page.pdf({format:'A4',preferCSSPageSize:true,printBackground:true});
    assert.equal(print.subarray(0,5).toString(),'%PDF-');
    const pagesPrinted=(print.toString('latin1').match(/\/Type\s*\/Page\b/g)||[]).length;
    assert.ok(pagesPrinted>=2 && pagesPrinted<=5,'Unexpected length of printed mentor checklist '+pagesPrinted);
    console.log('Guide A4 PASS filled mentor checklist, pages',pagesPrinted);
    await page.emulateMedia({media:'screen'});
    page.once('dialog',d=>d.accept());
    await at('#reset').click();
    assert.equal(await at('#row-0').isChecked(),false);
    assert.equal(await at('#notes').inputValue(),'');
    await page.setViewportSize(frames[3]);
    await at('#toggle').click();
    await at('nav [href="#limitations"]').click();
    await at('#limitations').waitFor();
    assert.equal(await at('#toggle').getAttribute('aria-expanded'),'false');
    console.log('Guide controls PASS search, source paths, 16 checklist items, note export and mobile navigation');
    await page.setViewportSize(frames[0]);
    await goto('season');
    await at('#season img').first().scrollIntoViewIfNeeded();
    await page.waitForFunction(()=>document.querySelector('#season img').naturalWidth>0);
    await goto('navigation');
    await at('#navigation img').first().scrollIntoViewIfNeeded();
    await page.waitForFunction(()=>document.querySelector('#navigation img').naturalWidth>0);
    if(!preview){
      await goto('start');
      const [offline]=await Promise.all([page.waitForEvent('popup'),at('#start a[href="sim/index.html#match"]').click()]);
      await offline.locator('#match').first().waitFor({state:'visible'});
      await offline.close();
    }
    assert.deepEqual(faults,[]);
    console.log('Guide PASS. Both charts available offline. No requests to remote sites.');
    await context.close();
  } finally {await browser.close();}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
