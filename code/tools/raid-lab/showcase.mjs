/** Build a portable, local-only viewer for the successfully encoded recordings. */
import path from 'node:path';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {catalog} from '../raid/raid-catalog.mjs';
import {grid} from '../raid/raid-atlas.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const dir = path.join(root, 'code/build/reports/raid/film');
const {combatants} = catalog(root);
const sheet = grid("foes", combatants.map(e=>e.id));
const shots = JSON.parse(await fs.readFile(path.join(dir,'clips.json'),'utf8'));
for(const c of shots) {
    assert.equal(c.samples.length, c.frames);
    assert.equal(c.sheets.length, Math.ceil(c.frames / (c.across*c.across)));
    assert(c.samples.every((ms,i)=>i===0||ms>c.samples[i-1]));
    assert(c.sheets.every((key,i)=>key===c.id+'-steps-'+i+'.webp'));
    await Promise.all([...c.sheets, c.id+'.webp'].map(key=>fs.access(path.join(dir,key))));
}
const esc = str=>String(str).replaceAll('&','&amp;').replaceAll('<','&lt;')
    .replaceAll('>','&gt;').replaceAll('"','&quot;');
const version = /^mod_version=(.+)$/m.exec(await fs.readFile(path.join(root,'code/gradle.properties'),'utf8'))[1].trim();
const html = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>失落工程 · 首领动作实录</title>
<style>
*{box-sizing:border-box}
:root{color-scheme:dark;--text:#f1ecdb;--gold:#ffce76;--sea:#86ddc7;--low:#aebcc3;--line:#33424c;--ink:#121a20}
body{margin:0;background:var(--ink);font-family:"Segoe UI","Microsoft YaHei",sans-serif;color:var(--text)}
main{width: min(1450px,94vw);min-width:940px;margin:auto;padding:25px 0}
header,.row,footer{display:flex;align-items:center;justify-content:space-between;gap:14px}
header{padding-bottom:17px;border-bottom:1px solid var(--line)}
h1{font-size:26px;margin:0;letter-spacing:1px;font-weight:700} h1 i{font-style:normal;color:var(--gold)}
small,.hint{font-size:13px;color:var(--low);font-weight:400;line-height:1.7}
.viewer{display:grid;grid-template-columns:minmax(225px,20%) minmax(0,1fr) minmax(255px,24%);gap:22px;margin:21px 0}
nav{padding-right:9px;max-height:max(540px,68vh);overflow-y:auto;scrollbar-color:#5c767f transparent}
nav h3{font-size:13px;font-weight:500;color:var(--sea);margin:16px 0 7px 7px}
nav h3:first-child{margin-top:0}
nav a{text-decoration:none;display:flex;color:var(--text);align-items:center;gap:12px;font-weight:600;font-size:15px;padding:5px 10px;border-left:3px solid transparent;border-radius:3px;margin:3px 0}
nav a[aria-current=true]{color:var(--gold);background:#30373b;border-color:var(--gold)}
nav a:hover,button:hover{background:#26363f;border-color:#5e737b}
nav a span{flex:0 0 48px;height:48px;image-rendering:pixelated;background-image:url('raid-foes.png');background-size:${1.5*sheet.width}px ${1.5*sheet.height}px}
article{align-self:start;border-left:1px solid var(--line);padding-left:20px}
article h2{font-size:23px;margin:4px 0 10px;letter-spacing:1px;color:var(--gold)}
h4{font-size:15px;margin:22px 0 7px;color:var(--sea)}
p{font-size:15px;line-height:1.78;margin:0 0 8px;overflow-wrap:anywhere}
figure{margin:0;position:relative;overflow:hidden;background:#090f14;outline:1px solid var(--line)}
figure img{width:100%;display:block}
.seek{display:flex;gap:11px;align-items:center;padding:12px 0;border-bottom:1px solid var(--line)}
.seek[hidden]{display:none}
.seek button{padding:6px 9px;white-space:nowrap}
.seek output{font-size:13px;color:var(--sea);font-variant-numeric:tabular-nums;white-space:nowrap;min-width:88px;text-align:right}
.seek input{flex:1;min-width:35px;accent-color:var(--sea);cursor:pointer}
button:disabled{opacity:.5;cursor:default}
.controls{flex-wrap:wrap}
figure .badge{position:absolute;top:12px;left:12px;background:#0f1820dc;font-size:12px;border-radius:2px;color:var(--text);padding:5px 10px;letter-spacing:1px}
.controls{padding:14px 0 12px;border-bottom:1px solid var(--line)}
.controls .row{gap:7px}
button{background:#1e2b34;color:var(--text);border:1px solid #495964;border-radius:4px;padding:7px 13px;cursor:pointer;font:inherit;font-size:14px}
button:focus-visible,nav a:focus-visible{outline:2px solid var(--sea);outline-offset:-2px}
#toggle{color:var(--sea);min-width:105px}
#trace{margin:14px 0;color:var(--gold);display:flex;gap:10px;align-items:center;flex-wrap:wrap}
#trace span{border:1px solid #665337;padding:6px 11px;border-radius:3px;font-size:14px}
#trace span:last-child{color:var(--sea);border-color:#38655c}
#trace b{font-weight:400;color:#8b9eab}
#loot{color:var(--gold)}
.stats{margin:16px 0 8px;display:grid;grid-template-columns:repeat(3,1fr);padding:14px 0;border-block:1px solid var(--line)}
.stats strong{font-size:22px;font-weight:600;display:block;color:var(--text)}
footer{border-top:1px solid var(--line);padding:16px 0;color:var(--low);font-size:13px}
a{color:var(--sea)}
@media(max-width:1250px){.viewer{gap:14px}article{padding-left:14px}h1{font-size:22px}article h2{font-size:19px}.controls small{font-size:12px}p{font-size:14px}nav a{gap:9px;padding:4px;font-size:14px}}
</style></head>
<body><main>
<header><h1><i>失落工程</i>　首领动作实录</h1><small>Minecraft Java 26.3　/　贡献值模组 ${esc(version)}　/　${shots.length} 段实机采样</small></header>
<div class="viewer">
<nav aria-label="按地图选择录像">${shots.map((c,i)=>{
    const slot=sheet.slots.get(c.id);
    return (i===0||shots[i-1].map!==c.map?'<h3>'+esc(c.map)+'</h3>':'')+
        '<a href="#'+esc(c.id)+'"><span style="background-position:-'+slot.x*1.5+'px -'+slot.y*1.5+'px"></span>'+esc(c.title)+'</a>';
}).join('\n')}</nav>
<section><figure><img id="film" alt=""><span class="badge" id="badge"></span></figure>
<div class="row controls"><div class="row"><button id="prev">上一个</button><button id="toggle"></button><button id="next">下一个</button></div><small id="info"></small></div>
<div hidden class="seek" id="seek"><button id="earlier">上一帧</button>
<input id="step" min="0" type="range" step="1" aria-label="查看实拍帧">
<button id="later">下一帧</button><output id="time" for="step"></output></div>
<div id="trace"></div>
<p class="hint">播放时用左右键切换首领。逐帧时用左右键或滑块选帧。时间按截图请求时刻记录，帧间隔不等。</p>
<p class="hint">拍摄时隐藏了血条和背包。上方标签按客户端读到的招式排列，最后一次收招可能在片段结束后。</p>
<p class="hint" id="notes"></p>
</section>
<article aria-live="polite">
<small id="map"></small><h2 id="name"></h2><p id="mechanic"></p>
<div class="stats"><small>单人生命<strong id="hp"></strong></small><small>打断伤害<strong id="pressure"></strong></small><small>首段蓄力<strong id="windup"></strong></small></div>
<h4>看到这两招怎么应对</h4><p id="first"></p><p id="second"></p>
<h4>多人出击</h4><p id="pacing"></p>
<h4>核心区西台</h4><p id="loot"></p>
</article></div>
<footer><span>独立测试服 · 最大化窗口取景 · 无声循环播放 · 只在本地打开</span><a id="file">单独打开动图</a></footer>
<noscript>本地切换录像需开启 JavaScript。也可直接打开本目录下各个 WebP 文件。</noscript>
</main>
<script>
const clips=${JSON.stringify(shots).replaceAll('<','\\u003c')};
const el=id=>document.getElementById(id);
const nav=[...document.querySelectorAll('nav a')];
let current=0,playing=!matchMedia('(prefers-reduced-motion: reduce)').matches;
const step=el('step');
let started=0;
function showStep(index){
    const c=clips[current], a=c.across, n=a*a;
    const k=Math.max(0,Math.min(c.frames-1,index));
    step.value=k;
    const sheet=Math.floor(k/n), xy=k%n;
    const film=el('film');
    const src=c.sheets[sheet];
    if(film.getAttribute('src')!==src)film.src=src;
    // Relative to the viewport, so an incomplete last sheet keeps the same cell size.
    film.style.width=(100*a)+'%';
    film.style.position='absolute';
    film.style.left=(-100*(xy%a))+'%';
    film.style.top=(-100*Math.floor(xy/a))+'%';
    el('earlier').disabled=k===0;
    el('later').disabled=k===c.frames-1;
    el('time').value=(k+1)+' / '+c.frames+'　'+(c.samples[k]/1000).toFixed(2)+' 秒';
}
function renderMovie(index=0) {
    const c=clips[current], film=el('film');
    film.parentElement.style.aspectRatio=c.width+'/'+c.height;
    el('seek').hidden=playing;
    if(playing){
        started=performance.now();
        film.removeAttribute('style');
        film.src=c.id+'.webp';
    }else{
        step.max=c.frames-1;
        showStep(index);
    }
    el('toggle').textContent=playing?'逐帧查看':'从头播放';
    el('file').href=c.id+'.webp';
}
el('film').onload=()=>{ if(playing)started=performance.now() };
step.oninput=()=>showStep(+step.value);
el('earlier').onclick=()=>showStep(+step.value-1);
el('later').onclick=()=>showStep(+step.value+1);
function update(){
    current=Math.max(0,clips.findIndex(c=>c.id===location.hash.slice(1)));
    nav.forEach((a,i)=>a.setAttribute('aria-current',String(i===current)));
    const pane=nav[current].parentElement, b=nav[current].getBoundingClientRect(), area=pane.getBoundingClientRect();
    if (b.bottom>area.bottom || b.top<area.top) pane.scrollTop += (b.top-area.top)-area.height*.36;
    const c=clips[current];
    for(const key of ['hp','mechanic','first','second','pressure'])el(key).textContent=c[key];
    el('name').textContent=c.title;
    el('map').textContent=c.map+'　/　'+c.pace;
    el('windup').textContent=c.windup/20+' 秒';
    el('pacing').textContent='每多一人，生命增加 '+c.more+' 点，打断多需 2 点伤害。打断只累计本段蓄力期间的伤害。';
    el('loot').textContent='击败后去开桶，取出「'+c.reward+'」。全场只有一件。';
    el('badge').textContent=c.map+'  /  '+(c.phaseTwo?'半血阶段':'开场')+'  /  '+(c.thirdPerson?'第三人称定机位':c.fixed?'固定机位':'第一人称');
    el('info').textContent=(current+1)+' / '+clips.length+'　'+c.seconds+' 秒 · '+c.frames+' 帧';
    el('film').alt=c.title+' 在'+c.map+'施法';
    el('trace').replaceChildren();
    for(const name of c.trace){
        if(el('trace').children.length) {
            const arrow=document.createElement('b');
            arrow.textContent='→'; el('trace').append(arrow);
        }
        const node=document.createElement('span');node.textContent=name;el('trace').append(node);
    }
    el('notes').textContent=(c.modded?'模组客户端':'原版资源包与测试输入驱动')+'。'+(c.fixed?'用本地测试相机固定位置拍摄。':'镜头会随玩家受击移动。')+
        (c.startHP==null?'':'开始拍摄时首领还有 '+c.startHP+' / '+c.hp+' 点生命。')+
        '对手按场次指定，测试角色有抗性。演示只取一轮交锋的数秒。应对方法见右侧。';
    renderMovie();
}
function move(n){location.hash=clips[(current+n+clips.length)%clips.length].id}
el('toggle').onclick=()=>{
    const times=clips[current].samples;
    const now=(performance.now()-started)%(times.at(-1)-times[0]+550)+times[0];
    playing=!playing;
    renderMovie(times.findLastIndex(time=>time<=now));
};
el('prev').onclick=()=>move(-1);el('next').onclick=()=>move(1);
onhashchange=update;
document.addEventListener('keydown',e=>{
    if(e.metaKey||e.altKey||e.ctrlKey||e.shiftKey)return;
    if(e.key!=='ArrowLeft' && e.key!=='ArrowRight')return;
    e.preventDefault();
    const delta=e.key==='ArrowLeft'?-1:1;
    if(playing)move(delta);else showStep(+step.value+delta);
});
update();
</script></body></html>`;

await fs.copyFile(path.join(root,'docs/assets/images/atlas/raid-foes.png'),path.join(dir,'raid-foes.png'));
await fs.writeFile(path.join(dir,'战斗实录.html'),html,'utf8');
console.log('SHOWCASE', shots.length, 'clips in',dir);
