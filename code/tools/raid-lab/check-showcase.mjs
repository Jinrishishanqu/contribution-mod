/** Desktop-only, fully offline test of the optional clip viewer. */
import assert from 'node:assert/strict';
import {existsSync} from 'node:fs';
import fs from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import {chromium} from 'playwright';

const reports = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../build/reports/raid');
const clips = JSON.parse(await fs.readFile(path.join(reports, 'film/clips.json'), 'utf8'));
const movie = pathToFileURL(path.resolve(process.argv[2] || path.join(reports,'film/战斗实录.html')));
const executablePath = process.env.WIKI_BROWSER || [
    'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'
].find(p=>existsSync(p));
const browser = await chromium.launch({executablePath, headless:true});
const errors = [];
let checked = 0;
try {
    for (const width of [1280, 1920]) {
        const page = await browser.newPage({viewport:{width, height:width===1280?720:1080},
            reducedMotion:width===1280?'no-preference':'reduce'});
        page.on('request', r=>{ if(!r.url().startsWith('file:'))errors.push(r.url()) });
        page.on('pageerror', e=>errors.push(String(e)));
        const now = async c=>{
            await page.waitForFunction(title=>document.getElementById('name').textContent===title, c.title);
            await page.locator('#film').evaluate(img=>img.decode());
            assert.equal(await page.locator('nav a[aria-current="true"]').innerText(), c.title);
            assert.equal(await page.locator('#first').innerText(), c.first);
            assert.equal(await page.locator('#second').innerText(), c.second);
            assert.equal(await page.locator('#file').getAttribute('href'), c.id+'.webp');
            if(c.startHP!=null)assert((await page.locator('#notes').innerText()).includes(c.startHP+' / '+c.hp));
        };
        const frame = async (c,k)=>{
            await page.locator('#step').evaluate((slider,s)=>{
                slider.value = s;
                slider.dispatchEvent(new Event('input'));
            },k);
            const sheet = await page.locator('#film').evaluate(async img=>{
                await img.decode();
                const a=img.getBoundingClientRect(), b=img.parentElement.getBoundingClientRect();
                return [img.getAttribute('src'),(b.left-a.left)/b.width,(b.top-a.top)/b.height,
                    a.width/b.width, a.height/b.height, b.width/b.height, a.bottom-b.bottom];
            });
            const a = c.across;
            assert.equal(sheet[0],c.sheets[Math.floor(k/(a*a))]);
            const colsAndRows=[k%a,Math.floor(k/a)%a,a,Math.ceil(Math.min(a*a,c.frames-Math.floor(k/(a*a))*a*a)/a),c.width/c.height];
            assert(colsAndRows.every((v,i)=>Math.abs(v-sheet[i+1])<.001) && sheet[6]>-.5,
                JSON.stringify({title:c.title,k,sheet,colsAndRows}));
            assert.equal(await page.locator('#earlier').isDisabled(), k===0);
            assert.equal(await page.locator('#later').isDisabled(), k===c.frames-1);
            assert((await page.locator('#time').innerText()).includes((c.samples[k]/1000).toFixed(2)));
            checked++;
        };
        await page.goto(movie.href);
        await now(clips[0]);
        assert.equal(await page.locator('#seek').isVisible(), width===1920);
        if(width===1280) {
            await page.keyboard.press('ArrowLeft');
            await now(clips.at(-1));
            await page.keyboard.press('ArrowRight');
            await now(clips[0]);
            await page.locator('#toggle').click();
        }
        for (const [i,c] of clips.entries()) {
            await page.locator('nav a').nth(i).click();
            await now(c);
            await frame(c,0);
            await page.keyboard.press('ArrowRight');
            assert.equal(await page.locator('#step').inputValue(),'1');
            await page.locator('#earlier').click();
            assert.equal(await page.locator('#step').inputValue(),'0');
            if(width===1280) {
                for(let k=c.across**2;k<c.frames;k+=c.across**2)await frame(c,k);
            }
            await frame(c,c.frames-1);
            await frame(c,Math.floor(c.frames*.35));
            const bad = await page.evaluate(()=>[...document.querySelectorAll('main,article,.row,.seek,p,nav a,h2,#trace')]
                .filter(v=>v.scrollWidth>v.clientWidth+1).map(v=>v.outerHTML.slice(0,100)));
            assert.deepEqual(bad,[]);
            if(!i||c.id==='stinger')await page.screenshot({path:path.join(reports,'replay-'+width+'-'+c.id+'.png'), fullPage:true});
            await page.locator('#toggle').click();
            await now(c);
            assert.equal(await page.locator('#film').getAttribute('src'), c.id+'.webp');
            await page.locator('#toggle').click();
        }
        await page.locator('#next').click();
        await now(clips[0]);
        await page.locator('#prev').click();
        await now(clips.at(-1));
        await page.close();
    }
    assert.deepEqual(errors,[]);
    console.log('REPLAY PASS',clips.length,'bosses,',checked,'samples at 1280/1920, local playback and stepping');
} finally {
    await browser.close();
}
