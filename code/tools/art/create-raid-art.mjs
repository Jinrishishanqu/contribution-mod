// Original artwork. No game files, downloads, texture resampling or image dependencies.
// Run node code/tools/art/create-raid-art.mjs. The optional contact sheet stays under build/.
import {canvas} from './pixel-canvas.mjs';
import {mesh} from './crest-mesh.mjs';
import {masks,colors,helmet,staffCap} from './raid-heads.mjs';
import {warnings} from './raid-warnings.mjs';
import {hardware} from './raid-hardware.mjs';
import {sprites} from './raid-sprites.mjs';
import {readFileSync,existsSync,mkdirSync,writeFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {dirname} from 'node:path';

const root=fileURLToPath(new URL('../../src/main/resources/assets/',import.meta.url));
const pack=root+'contribution/';
const report=fileURLToPath(new URL('../../build/reports/raid/',import.meta.url));
const write=(path,bytes)=>{
  mkdirSync(dirname(path),{recursive:true});
  if(!existsSync(path)||!bytes.equals(readFileSync(path)))writeFileSync(path,bytes);
};
const json=(path,value)=>write(path,Buffer.from(JSON.stringify(value)+'\n'));
const defs=new Map(),index=[],previews=[];
function link(key,base,isBlock){
  if(!defs.has(base)){
    const fallback='minecraft:'+(isBlock?'block':'item')+'/'+base;
    defs.set(base,{model:{type:'minecraft:select',property:'minecraft:custom_model_data',index:0,
      cases:[],fallback:{type:'minecraft:model',model:fallback}}});
  }
  const id='contribution:raid/'+key;
  defs.get(base).model.cases.push({when:id,model:{type:'minecraft:model',model:'contribution:item/raid/'+key}});
  index.push({base,key});
}

const head={
  depot:'observer',frost:'blue_ice',forge:'blast_furnace',grove:'flowering_azalea',
  dune:'carved_pumpkin',reef:'prismarine_bricks',bloom:'redstone_lamp',archive:'bookshelf'
};
const attachment={
  depot:'iron_nugget',frost:'prismarine_shard',forge:'magma_cream',grove:'feather',
  dune:'gold_nugget',reef:'nautilus_shell',bloom:'soul_lantern',archive:'book'
};

function addModel(key,base,isBlock,voxel,theme,worn){
  const {size,model,patches}=mesh(voxel,key);
  const palette=colors(masks[theme]);
  const atlas=canvas(size,size,palette);
  for(const {x,y,patch} of patches)atlas.paint(x,y,patch);
  const texture='contribution:item/raid/'+key;
  model.textures={skin:texture,particle:texture};
  if(!worn) model.display={};
  model.display.gui={rotation:[22,213,0],scale:[.88,.88,.88]};
  json(pack+'models/item/raid/'+key+'.json',model);
  write(pack+'textures/item/raid/'+key+'.png',atlas.png());
  link(key,base,isBlock);
  if(!key.endsWith('_right')){
    const rows=[];
    for(let y=-8;y<16;y++){
      let line='';
      for(let x=-8;x<16;x++){
        let cell='.';
        for(let z=-8;z<16 && cell==='.';z++)cell=voxel.at(x,y,z);
        line+=cell;
      }
      rows.push(line);
    }
    previews.push({key,rows,palette});
  }
}

for(const theme of Object.keys(masks)){
  addModel('mask_'+theme,head[theme],true,helmet(theme),theme,true);
  addModel('visor_'+theme,head[theme],true,helmet(theme,true),theme,true);
  for(const side of ['left','right'])
    addModel('crest_'+theme+'_'+side,attachment[theme],false,hardware(theme,side==='right'),theme,false);
}
for(const [id,key,theme,base] of [[0,'vault','archive','barrel'],[1,'dispatch','depot','observer'],[2,'forge_desk','forge','blast_furnace']]){
  addModel('booth_'+id,base,true,hardware(key),theme,false);
  addModel('clerk_'+id,'air',false,staffCap(id),theme,true);
}
const blocks=new Set(['slime_block','shroomlight','tinted_glass','chorus_flower','jungle_log','blue_ice']);
for(const [key,[base,theme,kind,chart]] of Object.entries(sprites)){
  const palette=colors(masks[theme]);
  const rows=chart.trim().split('\n').map(r=>r.trim());
  if(rows.length!==16||rows.some(row=>row.length!==16))throw Error('Invalid pixel grid '+key);
  const frames=kind==='pulse'?4:1;
  const pixels=canvas(16,16*frames,palette);
  for(let f=0;f<frames;f++)pixels.paint(0,16*f,rows.map((row,j)=>[...row].map((v,i)=>{
    if(f===0 || (v!=='p' && v!=='q'))return v;
    if(f===2) return v==='p'?'3':'p';
    if(f===1) return (i+j)%3===0?'q':'p';
    return (i+j)%3===1?'p':'q';
  }).join('')));
  json(pack+'models/item/raid/'+key+'.json',{
    parent:kind==='hand'?'minecraft:item/handheld':'minecraft:item/generated',
    textures:{layer0:'contribution:item/raid/'+key}});
  const png=pack+'textures/item/raid/'+key+'.png';
  write(png,pixels.png());
  if(frames>1)json(png+'.mcmeta',{animation:{frametime:5,interpolate:false}});
  link(key,base,blocks.has(base));
  previews.push({key,rows,palette});
}
// 26.3 uses an empty model for minecraft:item/air. It keeps overlays invisible if
// the pack is absent; the regular particle, sound and text cues still play.
warnings((key,model)=>{
  json(pack+'models/item/raid/'+key+'.json',model);
  link(key,'air',false);
},(key,pixels)=>write(pack+'textures/item/raid/'+key+'.png',pixels));
for(const [base,def] of defs){
  const path=root+'minecraft/items/'+base+'.json';
  if(existsSync(path)){
    const old=JSON.parse(readFileSync(path,'utf8')).model;
    if(old?.property!=='minecraft:custom_model_data'||!old.cases.every(c=>c.when.startsWith('contribution:raid/')))
      throw Error('Other pack already defines '+base);
  }
  json(path,def);
}
json(pack+'raid-art.json',index);
const chars='01234ABCDpq';
const keys=Object.keys(masks);
const colorTable={'.':0x101820ff};
for(const [i,k] of keys.entries())
  for(const [j,v] of Object.values(colors(masks[k])).entries())
    colorTable[String.fromCharCode(256+i*chars.length+j)]=v;
const zoom=6,cell=26,cols=8;
const sheet=canvas(cell*cols*zoom,Math.ceil(previews.length/cols)*cell*zoom,colorTable);
for(const [n,{key,rows,palette}]of previews.entries()){
  const theme=keys.find(k=>colors(masks[k])['1']===palette['1']);
  const mapped=rows.map(row=>[...row].map(v=>v==='.'?'.':String.fromCharCode(256+keys.indexOf(theme)*chars.length+chars.indexOf(v))).join(''));
  const left=(cell*n% (cell*cols))+Math.floor((cell-rows.length)/2);
  const top=cell*Math.floor(n/cols)+Math.floor((cell-rows.length)/2);
  sheet.paint(left*zoom,top*zoom,mapped.flatMap(row=>Array(zoom).fill([...row].map(v=>v.repeat(zoom)).join(''))));
}
write(report+'raid-art.png',sheet.png());
console.log(index.length,'models,',defs.size,'item selectors,',previews.length,'front views');
