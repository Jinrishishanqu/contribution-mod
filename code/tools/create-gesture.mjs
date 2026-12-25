// Blockbench Java item. Every cuboid is on a 16-unit grid. Atlas texels
// correspond to model units, including the underside and the narrow end faces.
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { crc32, deflateSync } from 'node:zlib';

const assets = fileURLToPath(new URL('../src/main/resources/assets/', import.meta.url));
const root = 'contribution/';
const id = 'contribution:item/middle_finger/';
function write(file, data) {
  mkdirSync(dirname(assets + file), {recursive:true});
  writeFileSync(assets + file, Buffer.isBuffer(data) ? data : JSON.stringify(data, null, 2) + '\n');
}

const size = 64, pixels = Buffer.alloc((size * 4 + 1) * size);
const dye = 0xffdf80;
const leather = ['4f3246','86455a','b9615a','d9896b','edac82','fad6ac','fff1ce','fffdf1'];
const cloth = ['171931','272441','3a3960','505679','7488a0','a05630','ed9d39','ffdf7e','35bbb3'];
const elements = [];
let u = 0, v = 0, shelf = 0;

// All faces have an individual patch. A wide face gets more pixels, never a
// stretched copy of the small one. Power-of-two atlas, no interpolation.
function patch(rows, width, height, material) {
  if (rows.length!==height || rows.some(row=>row.length!==width)) throw Error('Wrong face '+rows);
  if (u+width>size) { u=0; v+=shelf; shelf=0; }
  if (v+height>size) throw Error('Atlas is full');
  for(let j=0;j<height;j++) for(let i=0;i<width;i++) {
    const hex=material[Number(rows[j][i])];
    pixels.writeUInt32BE(parseInt(hex+'ff',16),(v+j)*(size*4+1)+1+(u+i)*4);
  }
  const uv=[u,v,u+width,v+height].map(n=>n*16/size);
  u+=width;
  shelf=Math.max(shelf,height);
  return {uv,texture:'#glove',...(material===leather?{tintindex:0}:{})};
}
function block(name, from, to, front, back, side, material=leather) {
  const [w,h,d]=to.map((x,i)=>x-from[i]);
  const skin=material===leather;
  const rows=(width,height,fn)=>Array.from({length:height},(_,j)=>
    Array.from({length:width},(_,i)=>fn(i,j)).join(''));
  const edge=side||rows(d,h,(i,j)=>j===0?6:j===h-1?3:i===0?5:i===d-1?3:4);
  elements.push({name,from,to,faces:{
    south:patch(front,w,h,material),
    north:patch(back||front,w,h,material),
    west:patch(edge,d,h,material),
    east:patch(edge.map(row=>[...row].reverse().join('')),d,h,material),
    up:patch(rows(w,d,(i,j)=>skin?(i===0&&j===0?7:j===d-1?5:6):(i===0||i===w-1?2:3)),w,d,material),
    down:patch(rows(w,d,()=>skin?2:1),w,d,material)
  }});
}

// Fingers. Front and back are painted in viewing order, from the top row down.
// The curl is a single step in depth. Dark inner pixels separate adjacent digits.
block('Middle',[6,6,5],[9,16,9],[
  '676','765','665','554','665','665','554','454','454','332'
],[
  '676','576','565','454','566','565','454','565','554','454'
],[
  '6665','5665','5654','4543','5554','5554','4543','4553','4543','3432'
]);
block('Index',[3,6,5],[6,9,11],[
  '676','652','432'
],['476','265','354']);
block('Ring',[9,6,5],[12,9,11],[
  '576','264','132'
],['673','652','443']);
block('Pinky',[12,4,6],[14,8,11],[
  '65','43','22','32'
],['65','53','34','23']);
block('Palm',[3,3,5],[12,6,10],[
  '344332223','355544443','234444332'
],['345555554','345565543','234444432']);
block('Fold',[6,6,9],[9,8,10],['453','342'],['343','333']);
block('Thumb base',[1,4,6],[3,7,11],['65','54','32'],['56','44','32']);
block('Thumb',[2,5,11],[5,8,13],['676','654','432'],['555','544','332']);
block('Thumb tip',[5,6,11],[8,8,13],['676','543'],['555','443']);
const band=['3343763433','1222652221','0111001110'];
block('Indigo cuff',[3,0,5],[13,3,11],band,null,['333443','222222','111111'],cloth);

function uint(n) { const buffer=Buffer.alloc(4); buffer.writeUInt32BE(n); return buffer; }
function chunk(name, data) {
  const content=Buffer.concat([Buffer.from(name),data]);
  return Buffer.concat([uint(data.length),content,uint(crc32(content))]);
}
function png(n,data) {
  return Buffer.concat([
    Buffer.from('89504e470d0a1a0a','hex'),
    chunk('IHDR',Buffer.concat([uint(n),uint(n),Buffer.from([8,6,0,0,0])])),
    chunk('IDAT',deflateSync(data,{level:9})),chunk('IEND',Buffer.alloc(0))
  ]);
}
write(root+'textures/item/middle_finger/glove.png', png(size,pixels));

// Orthographic projection of the same palm for the offline Wiki.
const icon=Buffer.alloc(16*65);
for (const {from,to,faces} of [...elements].sort((a,b)=>a.to[2]-b.to[2])) {
  const {uv,tintindex}=faces.south;
  const [u0,v0]=uv.map(x=>x*size/16);
  for(let y=0;y<to[1]-from[1];y++) for(let x=0;x<to[0]-from[0];x++) {
    const src=(v0+y)*(size*4+1)+1+(u0+x)*4;
    const dst=(16-to[1]+y)*65+1+(from[0]+x)*4;
    for(let i=0;i<3;i++) {
      const tint=tintindex===0 ? (dye >> (16-8*i)) & 255 : 255;
      icon[dst+i]=Math.round(pixels[src+i]*tint/255);
    }
    icon[dst+3]=255;
  }
}
const iconPath=fileURLToPath(new URL('../../docs/assets/images/gesture/middle_finger.png',import.meta.url));
mkdirSync(dirname(iconPath),{recursive:true});
writeFileSync(iconPath,png(16,icon));

function mirror(element) {
  const {from,to,faces}=element;
  const flip=face=>({...face,uv:[face.uv[2],face.uv[1],face.uv[0],face.uv[3]]});
  return {...element,from:[16-to[0],from[1],from[2]],to:[16-from[0],to[1],to[2]],
    faces:{north:flip(faces.north),south:flip(faces.south),east:flip(faces.west),west:flip(faces.east),
      up:flip(faces.up),down:flip(faces.down)}};
}
const transform=(rotation,translation,k)=>({rotation,translation,scale:[k,k,k]});
function both(first, third) {
  return {firstperson_righthand:first,firstperson_lefthand:first,
    thirdperson_righthand:third,thirdperson_lefthand:third};
}
const display={
  gui:transform([8,-14,-5],[0,0,0],.94),
  head:transform([0,180,0],[0,12.9,0],.89),
  ground:transform([0,0,0],[0,3.8,0],.51),
  fixed:transform([0,180,0],[0,0,-.1],.86),
  ...both(transform([-8,-30,-8],[.1,3.55,-2.38],.53),transform([-90,0,0],[0,.2,-3.8],.56))
};
const raised=both(transform([7,-25,0],[1.2,3.05,-3.4],.55),transform([0,0,-17],[3.15,2.2,.7],.65));
function state(side) {
  const shape=suffix=>({type:'minecraft:model',model:id+side+suffix,tints:[{type:'minecraft:dye',default:dye-0x1000000}]});
  return {type:'minecraft:condition',property:'minecraft:using_item',on_true:shape('_raised'),on_false:shape('')};
}
for(const side of ['right','left']) {
  const model={texture_size:[size,size],textures:{glove:id+'glove',particle:'#glove'},gui_light:'front',
    display,elements:side==='right'?elements:elements.map(mirror)};
  write(root+'models/item/middle_finger/'+side+'.json',model);
  write(root+'models/item/middle_finger/'+side+'_raised.json',{parent:id+side,display:raised});
}
// The selected view follows the actual arm, even for a left-handed player.
const item={model:{type:'minecraft:select',property:'minecraft:display_context',cases:[
  {when:['firstperson_lefthand','thirdperson_lefthand'],model:state('left')}
],fallback:state('right')}};
write(root+'items/middle_finger.json',item);
for(const side of ['left','right']) write('minecraft/items/middle_finger_'+side+'.json',item);
