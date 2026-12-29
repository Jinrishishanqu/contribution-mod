/** Convert unedited, maximized game frames into silent clips. No renderer or test code ships in-game. */
import fs from 'node:fs/promises';
import path from 'node:path';
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import {catalog} from '../raid/raid-catalog.mjs';

const sharp = createRequire(import.meta.url)('sharp');
sharp.concurrency(2);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const projectLab = path.join(root,'code/build/raid-lab');
const work = process.env.CONTRIBUTION_RAID_LAB_WORK || projectLab;
const out = path.join(root, 'code/build/reports/raid/film');
const {combatants} = catalog(root);
await fs.mkdir(out, {recursive:true});
const input = process.argv.slice(2);
assert(input.length, 'Provide one or more motion-... directory names from the lab.');

// A browser can't seek in an animated <img> offline. Store a maximum of 16
// original samples per small contact sheet so the viewer can address every
// frame by number. Load one sheet on demand. No fetching from file:// URLs.
const across = 4;
async function stepSheets(enemy, frames, width, height) {
    const stride = width * 3;
    const ids = [];
    for(let start = 0; start < frames.length; start += across * across) {
        const count = Math.min(across * across, frames.length - start);
        const rows = Math.ceil(count / across);
        const pixels = Buffer.alloc(across * stride * height * rows);
        for(let i=0; i<count; i++) {
            const base = Math.floor(i/across) * height * stride * across + i%across * stride;
            for(let y=0; y<height; y++) {
                frames[start+i].copy(pixels, base + y*across*stride, y*stride, (y+1)*stride);
            }
        }
        const name = enemy + '-steps-' + ids.length + '.webp';
        const raw = {width:across*width, height:rows*height, channels:3};
        const info = await sharp(pixels, {raw}).webp({quality:86, effort:2}).toFile(path.join(out, name));
        assert.equal(info.width, raw.width);
        assert.equal(info.height, raw.height);
        ids.push(name);
    }
    return ids;
}

async function encode(folder, record) {
    const {frames, size, enemy, trace, theme} = record;
    const foe = combatants.find(e => e.id===enemy && e.boss);
    assert(foe && trace.some(s=>s.includes('蓄力')) && trace.some(s=>s.includes('破绽')));
    assert(frames.length >= 10 && frames.length < 100);
    if(record.startHP!=null) {
        assert(record.startHP > 0 && record.startHP <= foe.hp);
        assert.equal(record.startHP<=foe.hp/2, record.phaseTwo, enemy+' starting health');
    }
    const width = 896, height = Math.round(size[1] / size[0] * width);
    const rgb = [], delay = [];
    for(const [i, [file, ms]] of frames.entries()){
        assert.equal(file, enemy+'-'+String(i).padStart(3,'0'));
        const source = sharp(path.join(folder,'client/screenshots',file+'.png'));
        const info = await source.metadata();
        assert.deepEqual([info.width, info.height], size);
        // Respect the original view, frame order and real irregular sample intervals.
        const pixels = await source.removeAlpha().resize({width}).raw().toBuffer();
        assert.equal(pixels.length, width*height*3);
        rgb.push(pixels);
        const dt = i+1<frames.length ? frames[i+1][1]-ms : 550;
        assert(dt>0 && dt<60000);
        delay.push(dt);
    }
    // WebP readers may display a sub-11 ms frame for a full 100 ms. Keep
    // every captured frame and the overall runtime, borrowing only from
    // the directly adjacent delay. Capture times themselves stay unmodified.
    for(let i=0; i<delay.length-1; i++) {
        if(delay[i]>=12) continue;
        const delta=12-delay[i];
        delay[i]+=delta;
        delay[i+1]-=delta;
    }
    assert(delay.every(t=>t>=12));
    assert.equal(delay.reduce((a,b)=>a+b,0),frames.at(-1)[1]-frames[0][1]+550);
    const distinct = rgb.filter((buf,i)=>!i||!buf.equals(rgb[i-1])).length;
    assert(distinct>=10,'Not enough different frames for '+enemy);
    const file = path.join(out,enemy+'.webp');
    await sharp(Buffer.concat(rgb), {raw:{width,height:height*frames.length,channels:3,pageHeight:height}})
            .webp({loop:0, delay, quality:85, effort:3, mixed:true}).toFile(file);
    const check = await sharp(file,{animated:true}).metadata();
    assert.equal(check.pageHeight,height);
    assert.equal(check.width,width);
    const sum = list=>list.reduce((n,v)=>n+v,0);
    assert.equal(sum(check.delay),sum(delay));
    console.log(enemy, 'frames', frames.length, 'pages', check.pages, 'ms', frames.at(-1)[1], 'max-gap', Math.max(...delay.slice(0,-1)));
    const sheets = await stepSheets(enemy, rgb, width, height);
    const samples = frames.map(([,ms])=>ms);
    return {theme, enemy, width, height, trace, startHP:record.startHP, samples, sheets, across, seconds:(frames.at(-1)[1]/1000).toFixed(1),
        modded:record.modded, phaseTwo:record.phaseTwo, fixed:!!record.fixed, thirdPerson:!!record.thirdPerson,
        frames:frames.length, pages:check.pages};
}

const clips = new Map();
for (const take of input) {
    // Use a directory suffix such as :gantry,smith to select exact retakes.
    assert(/^motion-[a-z0-9_-]+(:[a-z]+(,[a-z]+)*)?$/.test(take));
    const [key, ids] = take.split(':');
    const wanted = ids ? new Set(ids.split(',')) : null;
    // A batch may include an earlier take archived in the project and a new
    // one from the selected lab volume. Never mix frames of a single take.
    let folder = path.join(work,key);
    try {
        await fs.access(path.join(folder,'motion.json'));
    } catch (err) {
        if (err.code!=='ENOENT' || work===projectLab) throw err;
        folder = path.join(projectLab,key);
    }
    const records = JSON.parse(await fs.readFile(path.join(folder,'motion.json'),'utf8'));
    for(const record of records) {
        if(wanted && !wanted.delete(record.enemy)) continue;
        assert(!clips.has(record.enemy), 'Choose one take per boss.');
        clips.set(record.enemy,await encode(folder,record));
    }
    assert(!wanted?.size, 'Unknown boss for ' + take);
}
const show = combatants.filter(c=>clips.has(c.id)).map(c=>({...c,...clips.get(c.id)}));
await fs.writeFile(path.join(out,'clips.json'),JSON.stringify(show,null,2)+'\n');
console.log('CLIPS PASS',show.length,'real casts');
