import fs from 'node:fs/promises';
import path from 'node:path';
import {existsSync} from 'node:fs';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {chromium} from 'playwright';
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..');
const output=path.join(root,'code/build/documentation/site-previews');
await fs.mkdir(output,{recursive:true});
const standalone=await fs.mkdtemp(path.join(root,'code/build/documentation/standalone-wiki-'));
const executablePath = process.env.WIKI_BROWSER || [
 'C:/Program Files/Google/Chrome/Application/chrome.exe',
 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'
].find(file=>existsSync(file));
let browser;
const widths = process.argv.includes('--desktop') ? [1280] : [1280,390];

// Delay a real copy of the generated index. The test never contacts a public host.
async function checkDeferredSearch() {
 const test=await browser.newPage();
 const start='https://wiki.test/contribution-mod/';
 const indexURL=start+'assets/search-index.js';
 const errors=[];
 test.on('pageerror',e=>errors.push(e.message));
 const {promise,resolve}=Promise.withResolvers();
 let requests=0;
 await test.route('**/*',async route=>{
   const url=route.request().url();
   if(url===start) return route.fulfill({path:path.join(standalone,'index.html')});
   if(url!==indexURL) return route.abort();
   if(++requests===1) return route.fulfill({status:503,body:'offline'});
   await promise;
   return route.fulfill({path:path.join(standalone,'assets/search-index.js')});
 });
 try {
   await test.goto(start);
   const input=test.locator('#site-search'), results=test.locator('#site-search-results');
   if(requests)throw new Error('Index requested before search');
   // Deliver focus and input together so the first request fails with a query present.
   await input.evaluate(el=>{el.focus();el.value='头颅';el.dispatchEvent(new Event('input'));});
   await results.getByText(/重试/).waitFor({timeout:5000});
   const pending=test.waitForRequest(indexURL,{timeout:5000});
   await input.press('Enter');
   await pending;
   await input.fill('/stock portfolio');
   await input.press('Enter');
   await input.press('Escape');
   await test.locator('#theme-toggle').click();
   if(!await test.evaluate(()=>document.body.classList.contains('dark')))throw new Error('Blocked by search');
   resolve();
   await test.waitForFunction(()=>Array.isArray(window.WIKI_INDEX),null,{timeout:5000});
   if(test.url()!==start || await results.isVisible())throw new Error('Dismissed search reopened or navigated');
   await input.fill('头颅');
   await results.locator('a').filter({hasText:'特殊道具'}).first().waitFor({timeout:5000});
   if(requests!==2||errors.length)throw new Error('Search retry or reuse failed: '+errors.join(', '));
 }finally{resolve();await test.close();}
}

let images=0;
try{
 await fs.cp(path.join(root,'docs'),standalone,{recursive:true});
 const pages=(await fs.readdir(standalone)).filter(f=>f.endsWith('.html')).sort();
 browser=await chromium.launch({executablePath,headless:true});
 await checkDeferredSearch();
 for(const width of widths){
  const context=await browser.newContext({viewport:{width,height:950}});const tab=await context.newPage();const errors=[];
  const requests=[];
  tab.on('request',request=>requests.push(request.url()));
  tab.on('pageerror',e=>errors.push(e.message));
  tab.on('requestfailed',request=>errors.push(`request: ${request.url()}`));
  for(const file of pages){
   requests.length=0;
   await tab.goto(pathToFileURL(path.join(standalone,file)).href);
   // Decode every original frame, but don't pin hundreds of MB of pixels in a single batch.
   await tab.evaluate(async()=>{
     const images = [...document.images];
     for (let i=0; i<images.length; i+=4) {
       await Promise.all(images.slice(i,i+4).map(async img=>{
         img.loading = 'eager';
         // A hidden, lazy image can have no current request until the browser starts its load.
         if (!img.complete) await new Promise((resolve,reject)=>{
           img.addEventListener('load',resolve,{once:true});
           img.addEventListener('error',()=>reject(new Error('Cannot load '+img.src)),{once:true});
         });
         try { await img.decode(); }
         catch { throw Error('Cannot decode '+img.src+' on '+location.pathname+' ('+img.naturalWidth+'px)'); }
       }));
       // Decoded data is retained through the next paint. Let Chromium release the previous set.
       if (images.slice(i,i+4).some(img=>img.naturalWidth>1600))
         await new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(done)));
     }
   });
   if (requests.some(url=>url.includes('assets/search-index.js')) || await tab.evaluate(()=>!!window.WIKI_INDEX))
     throw new Error(file+': index loaded before use');
   if (file==='index.html' && requests.length!==1) throw new Error('Extra landing page request: '+requests.join(', '));
   await tab.locator('#site-search').fill('头颅');
   await tab.locator('#site-search-results a').first().waitFor({timeout:5000});
   const result=await tab.evaluate(baseURL=>{
    const problems=[];
    if(document.documentElement.scrollWidth>innerWidth+2)problems.push('horizontal overflow');
    if(document.querySelector('.wiki-page').hidden)problems.push('hidden article');
    if(!document.querySelector('[aria-current="page"]'))problems.push('navigation');
    if(/(?:index|items|recipes|weapon-skins|advancement)/.test(location.pathname) && !document.images.length)problems.push('missing subject illustration');
    for(const img of document.images)if(!img.complete||!img.naturalWidth||!img.alt)problems.push('broken/inaccessible image');
    for(const link of document.querySelectorAll('[src],a[href]')){const url=new URL(link.getAttribute('src')??link.getAttribute('href'),location.href);if(url.protocol==='file:'&&!url.href.startsWith(baseURL))problems.push('asset escapes site');}
    const search=document.getElementById('site-search');
    if(![...document.querySelectorAll('#site-search-results a')].some(a=>a.textContent==='特殊道具'))problems.push('search');
    search.value='';search.dispatchEvent(new Event('input'));search.blur();
    if(innerWidth<1024){document.getElementById('mobile-nav').click();if(!document.body.classList.contains('nav-open'))problems.push('mobile navigation');document.getElementById('mobile-nav').click();}
    const theme=document.getElementById('theme-toggle');theme.click();if(!document.body.classList.contains('dark'))problems.push('theme');theme.click();
    const article=document.querySelector('.article').cloneNode(true);article.querySelectorAll('details,pre,code').forEach(node=>node.remove());
    if(/\b(?:Dialog|dialog|UI|GUI|modifier|tick|EMA|true|false)\b|商城|指令/.test(article.textContent))problems.push('unified terminology');
    return {problems,images:document.images.length};
   },pathToFileURL(standalone+path.sep).href);
   if(result.problems.length||errors.length)throw new Error(`${file} ${width}: ${JSON.stringify({result,errors})}`);
   images+=result.images;
   if(['stock.html','commands.html','index.html','items.html','recipes-basics.html','recipes-wings.html','recipes-hats.html','weapon-skins.html','special-items.html','advancement-details.html','basics.html'].includes(file))await tab.screenshot({path:path.join(output,`${file.slice(0,-5)}-${width}.png`)});
   if(file==='raid-foes.html'||file==='raid-items.html'){
     const enemies=file==='raid-foes.html';
     const selector=enemies?'#raid-foes-depot':'#raid-items-weapons';
     const count=enemies?88:148;
     const status=await tab.evaluate(()=>{
       const tiles=[...document.querySelectorAll('.raid-tile')];
       for (const word of document.querySelectorAll('.raid-word')) {
         const bounds=word.getBoundingClientRect();
         if (word.getClientRects().length!==1 || bounds.right>word.closest('td').getBoundingClientRect().right)
           throw Error('Split or overflowing enemy name '+word.textContent);
       }
       return {count:tiles.length,unique:new Set(tiles.map(t=>{
         const icon=t.querySelector('img');
         if(!icon||!icon.naturalWidth||icon.width!==icon.naturalWidth*2||icon.height!==icon.naturalHeight*2) throw Error('Broken sprite scale');
         if(icon.offsetLeft>0||icon.offsetTop>0||t.offsetWidth-icon.offsetLeft>icon.width||t.offsetHeight-icon.offsetTop>icon.height)throw Error('Clipped sprite');
         return icon.style.left+' '+icon.style.top;
       })).size};
     });
     if(status.count!==count||status.unique!==count)throw Error('Incomplete raid catalog '+JSON.stringify(status));
     await tab.locator(selector).evaluate(section=>section.scrollIntoView({block:'start'}));
     await tab.screenshot({path:path.join(output,`${file.slice(0,-5)}-${width}.png`)});
   }
   if(file==='recipes-basics.html'){await tab.locator('.recipe-figure').first().scrollIntoViewIfNeeded();await tab.screenshot({path:path.join(output,`recipe-detail-${width}.png`)});}
   if(file==='advancement-details.html'){await tab.locator('.wiki-section').nth(1).scrollIntoViewIfNeeded();await tab.screenshot({path:path.join(output,`advancement-detail-${width}.png`)});}
   if(file==='weapon-skins.html'){await tab.locator('.wiki-section').nth(1).scrollIntoViewIfNeeded();await tab.screenshot({path:path.join(output,`skin-gallery-${width}.png`)});}
  }
  await context.close();
 }
 const desktop = await browser.newPage({viewport:{width:1440,height:900}});
 const visit = file => desktop.goto(pathToFileURL(path.join(standalone,file)).href);
 await visit('index.html');
 const imagesOnHome=await desktop.evaluate(()=>[...document.images].map(i=>[i.dataset.asset,i.src]));
 for (const [file,url] of imagesOnHome) {
   if ((!file?.startsWith('assets/images/source/minecraft/') && file!=='assets/images/valley.png') || file.includes('..'))
     throw new Error('Non-vanilla home icon: '+file);
   const original=await fs.readFile(path.join(standalone,file));
   if (url!=='data:image/png;base64,'+original.toString('base64'))throw new Error('Changed home image: '+file);
 }
 await desktop.evaluate(()=>{
   // Keep the user's clipboard untouched.
   Object.defineProperty(navigator,'clipboard',{value:{writeText:async value=>window.lastCopied=value}});
 });
 await desktop.locator('.shortcuts .copy').first().click();
 if (await desktop.evaluate(()=>window.lastCopied)!=='/contribution') throw new Error('Command copy failed');
 await desktop.keyboard.press('/');
 await desktop.keyboard.type('/stock portfolio');
 await desktop.keyboard.press('Enter');
 await desktop.waitForURL('**/commands.html#cmd-stock-portfolio');
 if (!await desktop.locator('#cmd-stock-portfolio').isVisible()) throw new Error('Command search failed');
 await desktop.fill('#search','/stock portfolio');
 if (await desktop.locator('.cmd:visible').count()!==1) throw new Error('Ambiguous command filter');
 await desktop.selectOption('#command-role','1');
 if (await desktop.locator('.cmd:visible').count()) throw new Error('Management filter leaked a player command');
 await desktop.fill('#search','');
 for (const role of ['0','1','2','3']) {
   await desktop.selectOption('#command-role',role);
   const shown = desktop.locator('.cmd:visible');
   if (!await shown.count() || !await shown.evaluateAll((nodes, role)=>nodes.every(n=>n.dataset.role===role),role)) throw new Error('Command role filter '+role);
 }
 await desktop.selectOption('#command-role','');
 await desktop.fill('#search','unknown-zzzz');
 if (await desktop.locator('.cmd:visible').count()) throw new Error('Command zero matches');
 for (const [file,selector] of [['weapon-skins','.gallery-item'],['recipes-reinforcement','.wiki-section'],['advancement-details','.wiki-section']]) {
   await visit(file+'.html');
   const input = desktop.locator('.entry-filter input');
   const cards = desktop.locator(selector+':visible');
   const before = await cards.count();
   await input.fill('unknown-zzzz');
   if (await cards.count()!==(file==='weapon-skins'?0:1)) throw new Error('Entry filter '+file);
   await input.fill('');
   if (await cards.count()!==before) throw new Error('Entry filter reset '+file);
 }
 await visit('stock.html');
 await desktop.locator('#theme-toggle').click();
 await desktop.screenshot({path:path.join(output,'stock-dark-1440.png')});
 await visit('features.html');
 const gallery = desktop.locator('#features-map .captures');
 await desktop.screenshot({path:path.join(output,'guide-overview.png')});
 await desktop.locator('.atlas-map a[href="#features-market"]').click();
 await desktop.screenshot({path:path.join(output,'guide-market.png')});
 if (!await desktop.locator('#features-market h2').evaluate(h => h.getBoundingClientRect().top < innerHeight && h.getBoundingClientRect().bottom > 0)) throw new Error('Guide map navigation');
 await gallery.getByRole('button',{name:'原版首页'}).click();
 const active = gallery.locator('figure:visible img');
 if (!(await active.getAttribute('src')).endsWith('/vanilla-home.png')) throw new Error('Switch game screenshot');
 await active.click();
 const preview = desktop.locator('dialog[open]');
 await preview.waitFor();
 await desktop.keyboard.press('ArrowLeft');
 if (!(await preview.locator('img').getAttribute('src')).endsWith('/home.png')) throw new Error('Previous screenshot');
 await desktop.keyboard.press('Escape');
 await preview.waitFor({state:'hidden'});
 await desktop.locator('#features-market .captures').scrollIntoViewIfNeeded();
 await desktop.locator('#features-market .capture-tabs button').nth(2).click();
 await desktop.locator('#theme-toggle').click();
 await desktop.screenshot({path:path.join(output,'guide-gallery.png')});
 for (const file of ['raid-records.html','raid-foes.html']) {
   await visit(file);
   const clips = desktop.locator('a.raid-clip');
   if (await clips.count()!==24 || await desktop.locator('img[src$=".webp"]').count()) throw new Error('Clips must start unloaded');
   if(file==='raid-records.html') await desktop.screenshot({path:path.join(output,'raid-records.png')});
   await clips.first().click();
   await preview.waitFor();
   const image = preview.locator('img');
   await image.evaluate(img=>img.decode());
   const current = await image.getAttribute('src');
   if (!current.endsWith(await clips.first().getAttribute('href'))) throw new Error('First raid clip');
   await desktop.keyboard.press('ArrowLeft');
   await image.evaluate(img=>img.decode());
   if (!(await image.getAttribute('src')).endsWith(await clips.last().getAttribute('href'))) throw new Error('Clip wraparound');
   await desktop.keyboard.press('Escape');
   await desktop.locator('dialog img').waitFor({state:'detached'});
 }
 await desktop.locator('a.film-jump').nth(1).click();
 const film = desktop.locator('#raid-film');
 const sheet = film.locator('.film-view img');
 const slider = film.locator('input[type=range]');
 await slider.waitFor();
 await sheet.evaluate(img=>img.decode());
 if (!await film.locator('.film-maps').evaluate(el => el.getBoundingClientRect().top >= document.querySelector('.masthead').getBoundingClientRect().bottom))
   throw new Error('Recording link scrolled past map navigation');
 if (!(await sheet.getAttribute('src')).endsWith('/frames/gantry-steps-0.webp') || await slider.inputValue()!=='0')
   throw new Error('Bestiary frame link');
 await desktop.keyboard.press('ArrowRight');
 if(await slider.inputValue()!=='1') throw new Error('Frame key');
 await slider.press('End');
 await sheet.evaluate(img=>img.decode());
 if (await slider.inputValue()!=='84' || !await film.locator('[data-step="1"]').isDisabled()
     || !(await sheet.getAttribute('src')).endsWith('/gantry-steps-5.webp')) throw new Error('Last frame');
 await desktop.screenshot({path:path.join(output,'raid-film.png')});
 await film.locator('[data-toggle]').click();
 await sheet.evaluate(img=>img.decode());
 await desktop.keyboard.press('ArrowLeft');
 await film.locator('#raid-film-foreman:visible').waitFor();
 await desktop.keyboard.press('ArrowLeft');
 await film.locator('#raid-film-astrolabe:visible').waitFor();
 await film.locator('.film-maps a').first().click();
 await film.locator('#raid-film-foreman:visible').waitFor();
 await desktop.locator('#site-search').fill('悬吊蟹');
 await desktop.locator('#site-search-results a[href$="#raid-film-gantry"]').click();
 await film.locator('#raid-film-gantry:visible').waitFor();
 await visit('raid-server.html');
 if (await desktop.locator('.template').count()!==8) throw new Error('Server templates');
 await desktop.screenshot({path:path.join(output,'raid-server.png')});
 await desktop.close();
 const noScript=await browser.newContext({viewport:{width:widths.at(-1),height:950},javaScriptEnabled:false});const tab=await noScript.newPage();
 await tab.goto(pathToFileURL(path.join(standalone,'index.html')).href);
 if(!await tab.locator('.wiki-page').isVisible()||!await tab.locator('.sidebar').isVisible())throw new Error('no-script navigation');
 await tab.goto(pathToFileURL(path.join(standalone,'features.html')).href);
 const raw = tab.locator('.game-frame');
 if (!(await raw.count()) || await raw.count()!==await tab.locator('.game-frame:visible a[href$=".png"]').count()) throw new Error('Static game screenshots');
 await tab.goto(pathToFileURL(path.join(standalone,'raid-film.html')).href);
 if (await tab.locator('.film-take a[href$=".webp"]:visible').count()!==24)
   throw new Error('Static battle recordings');
 await noScript.close();
 const legacy=await browser.newPage();
 await legacy.goto(pathToFileURL(path.join(root,'documentation/wiki.html')).href+'#recipes-basics');
 await legacy.waitForSelector('#recipes-basics:not([hidden])');
 await legacy.evaluate(async()=>{await Promise.all([...document.querySelectorAll('#recipes-basics img')].map(img=>{img.loading='eager';return img.decode();}));});
 await legacy.fill('#site-search','/stock portfolio');
 await legacy.locator('#site-search').press('Enter');
 await legacy.waitForSelector('#commands:not([hidden]) #cmd-stock-portfolio');
 await legacy.goBack();
 await legacy.waitForSelector('#recipes-basics:not([hidden])');
 await legacy.goto(pathToFileURL(path.join(root,'documentation/wiki.html')).href+'#features-market');
 await legacy.waitForSelector('#features-market .captures .game-frame:visible');
 await legacy.locator('#features-market .capture-tabs button').nth(2).click();
 const shot = legacy.locator('#features-market .game-frame:visible img');
 await shot.evaluate(img=>img.decode());
 if (!(await shot.getAttribute('src')).endsWith('../docs/assets/images/game/estimate.png')) throw new Error('Offline gallery path');
 for (const key of ['raid-server-kit.zip','raid-items.xlsx','assets/images/raid/foreman.webp']) {
   if (!await legacy.locator('a[href="../docs/'+key+'"]').count()) throw new Error('Offline link: '+key);
 }
 await legacy.emulateMedia({reducedMotion:'reduce'});
 await legacy.goto(pathToFileURL(path.join(root,'documentation/wiki.html')).href+'#raid-film-astrolabe');
 await legacy.locator('#raid-film-astrolabe:visible').waitFor();
 const still = legacy.locator('.film-view img');
 await still.evaluate(img=>img.decode());
 if (!(await still.getAttribute('src')).endsWith('../docs/assets/images/raid/frames/astrolabe-steps-0.webp'))
   throw new Error('Offline reduced-motion frame');
 await legacy.evaluate(()=>{ location.hash='raid-foes'; });
 await legacy.locator('#raid-foes:visible').waitFor();
 if(await still.count()) throw new Error('Offscreen recording retained');
 await legacy.close();
 if(!(await fs.stat(path.join(standalone,'commands.xlsx'))).size)throw new Error('missing workbook');
 console.log(`WIKI_BROWSER_PASS: ${pages.length} pages × ${widths.length} viewport(s), ${images} loaded images, standalone assets, search, navigation, theme, no-script and workbook`);
} finally {
 try {
  await browser?.close();
 } finally {
  // This is the unique copy created for this audit, never the published site.
  await fs.rm(standalone, {recursive:true, force:true, maxRetries:3});
 }
}
