// Original 32 px pixel art. No source textures or external tools are needed.
// Run from any directory with Node 22.15+ after editing the silhouettes below.
import { drawWeapon } from './art/arsenal-art.mjs';
import { crc32, deflateSync } from 'node:zlib';
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const resources = root + '/code/src/main/resources';
const pack = resources + '/assets/contribution/';
const tiles = root + '/docs/assets/images/atlas/';
const catalog = resources + '/contribution/cosmetics.json';
const size = 32, frames = 8;
const families = { sword:'剑', axe:'斧', pickaxe:'镐', shovel:'铲', hoe:'锄', spear:'矛', bow:'弓', crossbow:'弩', fishing_rod:'钓鱼竿', mace:'重锤' };
const sets = {
  tide:  ['潮汐',35, '0b1933 163369 196999 19c6cc 98fff4 ecfffc 9c523f ffaf72 fff2b0', '浪尖 珊瑚礁 潜渊 贝壳 白沙 鲸歌 月潮 破浪 珠线 海螺'],
  solar: ['熔日',100,'28132a 572039 a23632 f96927 ffb832 fff5b2 673344 c48661 ffd69b', '日珥 赤轮 裂隙 余火 镏金 太阳针 红莲 流焰 金钩 坠阳'],
  briar: ['蔷薇',100,'201833 37264d 833361 e65587 ff97af fff1db 19504a 3ab68c cdfa8e', '花刺 花冠 棘枝 萌芽 新叶 繁花 花弦 蜜蜂 悬铃 蓓蕾'],
  orbit: ['星轨',210,'100e2b 292259 5841ba 8855ff d79cff f8f9ff 1d5b96 22dbfa aeffee', '天隙 半月 星环 月壤 星尘 彗尾 辰弦 脉冲 流星 奇点']
};
function save(path, data) {
  mkdirSync(dirname(path), {recursive:true});
  writeFileSync(path, data);
}
const json = (path, value) => save(path, JSON.stringify(value, null, 2) + '\n');
function u32(n) { const b=Buffer.alloc(4); b.writeUInt32BE(n); return b; }
function chunk(key, data) {
  const body=Buffer.concat([Buffer.from(key), data]);
  return Buffer.concat([u32(data.length),body,u32(crc32(body))]);
}
function png(rows, extra=[]) {
  const dimensions=Buffer.concat([u32(rows[0].length),u32(rows.length)]);
  const header=Buffer.concat([dimensions,Buffer.from([8,6,0,0,0])]);
  const chunks=[Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',header)];
  let sequence=0;
  if(extra.length) chunks.push(chunk('acTL',Buffer.concat([u32(extra.length+1),u32(0)])));
  for(const [index,frame] of [rows,...extra].entries()) {
    if(extra.length) chunks.push(chunk('fcTL',Buffer.concat([
      u32(sequence++),dimensions,u32(0),u32(0),Buffer.from([0,3,0,20,0,0])
    ])));
    const pixels=Buffer.alloc((frame[0].length*4+1)*frame.length);
    let pos=0;
    for(const row of frame) {
      pos++;
      for(const value of row) pos=pixels.writeUInt32BE(value,pos);
    }
    const data=deflateSync(pixels,{level:9});
    chunks.push(index===0?chunk('IDAT',data):chunk('fdAT',Buffer.concat([u32(sequence++),data])));
  }
  return Buffer.concat([...chunks,chunk('IEND',Buffer.alloc(0))]);
}
function draw(family, theme, pose, frame) {
  if (Object.hasOwn(families,family)) return drawWeapon(family,theme,pose,frame);
  const colors=sets[theme][2].split(' ').map(hex=>parseInt(hex+'ff',16));
  const field = () => Array.from({length:size},()=>Array(size).fill(0));
  const raw=field(), light=field();
  const tide=theme==='tide', sun=theme==='solar', rose=theme==='briar', space=theme==='orbit';
  const phase=[0,1,2,3,4,3,2,1][frame], gleam=[3,4,4,5,5,4,4,3][frame];
  function pixel(x,y,c,target=raw) {
    x=Math.round(x); y=Math.round(y);
    if(x>=0 && x<size && y>=0 && y<size) target[y][x]=colors[c];
  }
  function dot(x,y,r,c,target=raw) {
    for(let i=-r;i<=r;i++) for(let j=-r;j<=r;j++) {
      if(i*i+j*j <= r*r+r/2) pixel(x+i,y+j,c,target);
    }
  }
  function line(c,r,...p) {
    for(let i=2;i<p.length;i+=2) {
      const [x,y,a,b]=p.slice(i-2,i+2), d=Math.max(Math.abs(a-x),Math.abs(b-y),1);
      for(let j=0;j<=d;j++) dot(x+j*(a-x)/d,y+j*(b-y)/d,r,c);
    }
  }
  function poly(c,...p) {
    for(let y=0;y<size;y++) {
      const cuts=[];
      for(let i=0;i<p.length;i+=2) {
        const [a,b,x,h]=[p[i],p[i+1],p[(i+2)%p.length],p[(i+3)%p.length]];
        if((b>y)!==(h>y)) cuts.push(a+(y-b)*(x-a)/(h-b));
      }
      cuts.sort((a,b)=>a-b);
      for(let i=0;i<cuts.length;i+=2) for(let x=Math.ceil(cuts[i]);x<=cuts[i+1];x++) pixel(x,y,c);
    }
    line(c,0,...p,...p.slice(0,2));
  }
  function jewel(x,y,r=2) {
    dot(x,y,r+1,1); dot(x,y,r,6); dot(x,y-1,r-1,7); dot(x,y,r-1,gleam);
    pixel(x-1,y-1,8); pixel(x,y-1,5);
  }
  function glint(x,y,n) {
    if(n===0) return;
    dot(x,y,0,5,light);
    for(let a=1;a<n;a++) for(const [dx,dy] of [[0,1],[0,-1],[1,0],[-1,0]]) pixel(x+a*dx,y+a*dy,a===1?4:3,light);
  }
  switch(family) {
    case 'fold_rule':
      line(6,3,5,23,22,6);line(8,2,5,22,22,5);line(5,0,3,21,20,4);
      for(let i=0;i<5;i++) line(1,0,6+i*3,19-i*3,7+i*3,20-i*3);
      line(1,3,6,24,25,24);line(3,2,6,23,25,23);line(4,0,6,21,26,21);
      for(let x=11;x<=25;x+=3)line(1,0,x,24,x,25);
      jewel(6,23,2);glint(10+frame*2,21,2);break;
    case 'pocket_watch': {
      dot(16,5,4,7);dot(16,5,2,1);line(8,1,13,7,19,7);
      dot(16,18,11,6);dot(16,17,10,4);dot(16,17,9,8);dot(16,17,8,1);
      for(let i=0;i<8;i++){
        const a=Math.PI*i/4;
        dot(16+Math.round(7*Math.cos(a)),17+Math.round(7*Math.sin(a)),0,8);
      }
      const a=frame*Math.PI/4;
      line(7,0,12,14,16,17);line(5,0,16,17,16+Math.round(6*Math.sin(a)),17-Math.round(6*Math.cos(a)));
      dot(16,17,1,3);glint(9,11,2);break;
    }
    case 'chunk_dial':
      poly(1,3,10,16,3,29,10,29,21,16,29,3,21);
      poly(2,4,11,16,18,16,27,4,20);poly(6,16,18,28,11,28,20,16,27);
      poly(3,3,10,16,3,29,10,16,17);
      for(let i=0;i<=3;i++){
        line(4,0,4+i*4,10-i*2,16+i*4,16-i*2,16+i*4,27-i*2);
        line(8,0,4+i*4,10+i*2,16+i*4,4+i*2);line(3,0,4+i*4,11+i*2,4+i*4,21+i*2);
      }
      line(5,0,4,10+phase*2,16,16+phase*2,28,10+phase*2);jewel(16,10,1);break;
    case 'reed_pipe':
      line(6,3,6,25,25,6);line(7,2,5,25,24,6);line(8,0,4,23,23,4);
      for(let i=0;i<4;i++)dot(10+i*3,21-i*3,1,1);
      for(const x of [6,21,24])line(3,1,x-2,29-x,x+2,33-x);
      line(4,0,20,13,24,19,22+phase,24);jewel(22+phase,24,1);
      dot(10,10-phase,1,4);line(4,0,11,10-phase,11,5-phase,14,6-phase);break;
    case 'heart_box':
      poly(1,4,13,16,9,28,13,26,24,16,28,6,24);
      poly(2,5,15,16,19,16,27,7,23);poly(6,16,19,27,15,25,23,16,27);
      line(8,1,5,15,16,19,27,15);jewel(16,20,2);
      for(const x of [12,20])dot(x,10-phase,4,3);
      poly(3,8,10-phase,16,17-phase,24,10-phase);line(4,0,10,11-phase,15,15-phase);
      line(5,0,10,9-phase,11,8-phase,13,8-phase);break;
    case 'hand_game':
      for(let i=0;i<3;i++){
        const x=3+i*6,y=8-Math.trunc(i===1?phase:0);
        poly(1,x,y,x+11,y-2,x+13,y+14,x+2,y+16);
        poly(i===1?5:8,x+1,y+1,x+10,y-1,x+12,y+13,x+3,y+15);
        if(i===0)dot(x+5,y+7,3,2);
        if(i===1) {line(2,1,x+5,y+3,x+9,y+10);line(2,1,x+9,y+3,x+5,y+10);}
        if(i===2) {line(2,1,x+6,y+4,x+7,y+9);line(4,0,x+9,y+3,x+10,y+9);}
      }
      jewel(16,26,2);break;
    case 'palette_fan':
      for(let i=0;i<6;i++){
        const a=(-.93+.37*i)*(1-phase*.05), x=16+Math.round(Math.sin(a)*22),y=27-Math.round(Math.cos(a)*22);
        line(1,2,16,26,x,y);line([6,7,8,2,3,4][i],2,16,24,x,y);
        line(8,0,16,26,x,y);
      }
      jewel(16,26,2);break;
    case 'wind_rose':
      dot(16,16,11,6);dot(16,16,10,8);dot(16,16,9,1);
      for(let i=0;i<8;i++){
        const a=Math.PI*i/4;
        line(i%2?2:3,1,16,16,16+Math.round((i%2?8:12)*Math.cos(a)),16+Math.round((i%2?8:12)*Math.sin(a)));
      }
      poly(7,6+phase,25,13,14,19,18);poly(5,26-phase,6,13,14,19,18);
      jewel(16,16,2);break;
    case 'sugar_die':
      poly(7,4,9,16,3,27,9,27,22,16,29,4,22);
      poly(8,4,9,16,15,16,29,4,22);
      poly(5,4,9,16,3,27,9,16,15);
      line(5,0,4,10,4,22,15,28);line(4,0,16,16,27,10,27,22);
      for(const [x,y] of [[7,15],[13,18],[7,20],[13,23],[19,22],[24,16],[16,9]]) dot(x,y,1,1);
      break;
    case 'sun_coin':
      dot(16,16,13,1);dot(16,15,12,6);dot(16,15,11,8);dot(16,15,10,2);
      for(let i=0;i<8;i++) {
        const a=Math.PI*(i+frame/8)/4;
        line(4,1,16+Math.round(7*Math.cos(a)),15+Math.round(7*Math.sin(a)),16+Math.round(8*Math.cos(a)),15+Math.round(8*Math.sin(a)));
      }
      dot(16,15,6,4);dot(18,13,5,1);line(5,0,14,11,12,13,12,16);glint(19,12,3);break;
    case 'star_prism':
      poly(2,16,3,29,23,15,29,2,23);
      poly(7,16,3,15,25,2,23);poly(3,16,3,15,25,29,23);
      poly(4,16,7,20,21,16,25);line(5,0,15,5,3,23,15,26,28,23);
      line(8,0,2,19,9,18,15,15,22,14,29,8);glint(16,15,phase+1);break;
    case 'wind_chime':
      line(7,0,16,1,16,7,21,8,25,14,26,17,6,17,7,13,11,7,16,6);
      poly(6,6,17,10,9,16,6,22,9,26,17);
      poly(3,9,15,11,9,16,7,21,9,23,15);
      line(5,0,11,13,13,9,16,8);line(8,1,6,17,26,17);dot(16,20,2,7);
      line(8,0,16,21,16,25);poly(7,16,23,12+phase,26,9+phase,30,15+phase,28,17,25);
      line(4,0,17,23,14+phase,27,10+phase,30);break;
    default: throw Error(family);
  }
  // Sweep only the coloured metal, preserving a solid outline during every frame.
  const out=field();
  for(let y=0;y<size;y++) for(let x=0;x<size;x++) {
    const col=raw[y][x], k=colors.indexOf(col);
    const d=((family==='crossbow'||(family==='spear'&&pose))?x+y:x-y+32)-frame*7-8;
    if(col) out[y][x]=(Math.abs(d)<3 && [2,3,4,6,7].includes(k))?colors[Math.abs(d)<=1?5:k+1]:col;
    else if(raw[y-1]?.[x]||raw[y+1]?.[x]||raw[y][x-1]||raw[y][x+1]) out[y][x]=colors[0];
  }
  if(!pose || !['spear','bow','crossbow'].includes(family)) {
    glint(5,6+(sun?-phase:phase),[1,2,3,2,1,0,0,0][frame]);
    glint(25,21-phase,[0,0,0,0,1,2,3,2][frame]);
  }
  return out.map((row,y)=>row.map((v,x)=>light[y][x]||v));
}

// Optional local Blockbench fixture. Java item/generated has no explicit geometry
// in a model JSON. Bake one frame into 1-unit-thick strips for the Display editor.
// This output is never packaged. The vanilla parents supply the inherited transforms.
const vanillaRoot=process.argv.find(a=>a.startsWith('--minecraft='))?.slice(12);
function preview(asset,model,frame) {
  const directory=root+'/code/build/atlas-bb/assets/contribution/';
  const elements=[];
  for(let y=0;y<size;y++) for(let x=0;x<size;) {
    if(!frame[y][x]) { x++; continue; }
    const origin=x;
    while(x<size && frame[y][x]) x++;
    const a=origin/2, b=x/2, v=y/2, w=v+0.5;
    const face=(u,h)=>({uv:[u,v,h,w],texture:'#0'});
    elements.push({from:[a,16-w,7.5],to:[b,16-v,8.5],faces:{
      north:face(b,a),south:face(a,b),east:face(b-0.5,b),west:face(a,a+0.5),up:face(a,b),down:face(a,b)
    }});
  }
  let display={...model.display},parent=model.parent;
  while(parent && !parent.includes('builtin/')) {
    const json=JSON.parse(readFileSync(resolve(vanillaRoot,'models',parent.replace('minecraft:','')+'.json'),'utf8'));
    display={...json.display,...display};
    parent=json.parent;
  }
  save(directory+'textures/'+asset+'.png',png(frame));
  json(directory+'models/'+asset+'.json',{gui_light:'front',textures:{'0':'contribution:'+asset},elements,display});
}

function displayFor(family,pose) {
  const paired=(x,y,z,yaw,roll,scale,pitch=0,leftYaw=-yaw)=>Object.fromEntries([1,-1].map(side=>[
    'firstperson_'+(side===1?'right':'left')+'hand',
    {rotation:[pitch,side===1?yaw:leftYaw,side*roll],translation:[x,y,z],scale:[scale,scale,scale]}
  ]));
  if(['sword','axe','shovel','hoe','pickaxe','mace'].includes(family)){
    const hand=side=>({rotation:[0,-74*side,55*side],translation:[0,4,0.7],scale:[0.9,0.9,0.45]});
    return {...paired(-1.75,3.75,-3.0,-78,28,0.595,0,102),thirdperson_righthand:hand(1),thirdperson_lefthand:hand(-1)};
  }
  if(family==='fun') return paired(0,4.1,-2.1,-58,12,0.45,0,118);
  if(family==='bow') return pose ? paired(0,3.35,-1.3,-83,25,0.56) : paired(-1.2,3.65,-2.95,-79,27,0.56,0,101);
  if(family==='crossbow') {
    // The raised charging pose presents the stock edge-on at the vanilla -90°.
    // Keep the string visible above the hotbar without rotating the loaded projectile.
    const pull=pose.startsWith('pulling_');
    const translation=pull ? [0.6,5.65,0.25] : pose ? [1.13,4,1.13] : [-0.85,3.85,-3.1];
    const scale=pull?0.60:pose?0.65:0.55;
    const hand=angle=>({rotation:[pull?-59:pose?-87:-77,0,angle],translation,scale:[scale,scale,scale]});
    return {firstperson_righthand:hand(-55),firstperson_lefthand:hand(35)};
  }
  if(family==='fishing_rod')return paired(-0.7,2.6,-1.35,88,25,0.64);
  if(family==='spear'&&pose) {
    const hand=side=>({rotation:[-20,90*side,-35*side],translation:[-0.4,2.2,-3.0],scale:[1.21,1.21,0.605]});
    return {firstperson_righthand:hand(1),firstperson_lefthand:hand(-1)};
  }
}

function model(family,theme,name,pose='') {
  const key=family==='fun'?name:family+'/'+theme+(pose?'_'+pose:'');
  const asset='item/atlas/'+key;
  const parent=({bow:'bow',crossbow:'crossbow',fishing_rod:'handheld_rod',spear:pose?'spear_in_hand':'generated',mace:'handheld_mace',fun:'generated'})[family]||'handheld';
  const strips=Array.from({length:frames},(_,f)=>draw(family==='fun'?name.slice(4):family,theme,pose,f));
  save(pack+'textures/'+asset+'.png',png(strips.flat()));
  json(pack+'textures/'+asset+'.png.mcmeta',{animation:{frametime:3,interpolate:false}});
  const model={parent:'minecraft:item/'+parent,textures:{layer0:'contribution:'+asset},display:displayFor(family,pose)};
  // item/generated extrudes 1 model unit. In a 32px sprite each pixel spans half
  // a unit, so a single exposed edge has the same density as the blade face.
  if(family!=='fun')for(const view of Object.values(model.display??{}))view.scale[2]=view.scale[0]/2;
  json(pack+'models/'+asset+'.json',model);
  if(vanillaRoot) preview(asset,model,strips[1]);
  if(!pose) save(tiles+key+'.png',png(strips[1]));
  return {type:'minecraft:model',model:'contribution:'+asset};
}
function definition(family,theme) {
  const view=pose=>model(family,theme,'',pose);
  const base=view('');
  const condition=(prop,yes)=>({type:'minecraft:condition',property:'minecraft:'+prop,on_true:yes,on_false:base});
  const select=(prop,cases,fallback)=>({type:'minecraft:select',property:'minecraft:'+prop,cases,fallback});
  if(family==='spear') return {model:select('display_context',[
    {when:['gui','ground','fixed','on_shelf'],model:base}],view('in_hand')),swap_animation_scale:1.95};
  if(family==='fishing_rod') return {model:condition('fishing_rod/cast',view('cast'))};
  if(family!=='bow' && family!=='crossbow') return {model:base};
  const bow=family==='bow';
  const pull=condition('using_item',{type:'minecraft:range_dispatch',
    property:bow?'minecraft:use_duration':'minecraft:crossbow/pull',...(bow?{scale:0.05}:{}),
    fallback:view('pulling_0'),entries:[{threshold:bow?0.65:0.58,model:view('pulling_1')},
      {threshold:bow?0.9:1,model:view('pulling_2')}]});
  return {model:bow?pull:select('charge_type',[{when:'arrow',model:view('arrow')},{when:'rocket',model:view('firework')}],pull)};
}

const toys={sugar_die:'tide',sun_coin:'solar',star_prism:'orbit',wind_chime:'tide',
  fold_rule:'tide',pocket_watch:'solar',chunk_dial:'tide',reed_pipe:'briar',
  heart_box:'briar',hand_game:'solar',palette_fan:'briar',wind_rose:'orbit'};
function drawToys(){
  for(const [key,theme] of Object.entries(toys))
    json(pack+'items/fun/'+key+'.json',{model:model('fun',theme,'fun/'+key)});
}
if(process.argv.includes('--fun-only')){drawToys();process.exit(0);}
const items=JSON.parse(readFileSync(catalog,'utf8'));
for(const [theme,[title,price]] of Object.entries(sets)) {
  Object.entries(families).forEach(([family,category],index)=>{
    const key='skin/'+family+'/atlas_'+theme;
    const material=index<6?'golden_':'';
    const name=title+'·'+sets[theme][3].split(' ')[index]+category;
    if(!items.some(entry=>entry.key===key)) items.push({key,name,category,price,description:'动态 · '+category+'外观 · 需配套资源包',icon:'minecraft:'+material+family});
    json(pack+'items/wardrobe/'+key+'.json',definition(family,theme));
  });
}
if(items.length!==JSON.parse(readFileSync(catalog,'utf8')).length) json(catalog,items);
drawToys();

// Render the very same drawings at inventory zoom for the desktop contact sheet.
const sheets=[];
for(let frame=0;frame<frames;frame++) {
  const sheet = [];
  function row(icons) {
    for(let y=-2;y<size+2;y++) {
      const pixels=[];
      for(const [i,icon] of icons.entries()) for(let x=-2;x<size+2;x++) {
        const color=icon[y]?.[x]||((i+Math.floor(sheet.length/144))%2?0x283342ff:0x354153ff);
        for(let k=0;k<4;k++) pixels.push(color);
      }
      for(let k=0;k<4;k++) sheet.push(pixels);
    }
  }
  for(const theme of Object.keys(sets)) row(Object.keys(families).map(k=>draw(k,theme,'',frame)));
  row([draw('sugar_die','tide','',frame),draw('sun_coin','solar','',frame),draw('star_prism','orbit','',frame),
    draw('wind_chime','tide','',frame),...['pulling_0','pulling_1','pulling_2'].map(p=>draw('bow','tide',p,frame)),
    draw('crossbow','solar','arrow',frame),draw('crossbow','solar','firework',frame),draw('fishing_rod','briar','cast',frame)]);
  sheets.push(sheet);
}
save(root+'/code/build/atlas-preview.png',png(sheets[0],sheets.slice(1)));
