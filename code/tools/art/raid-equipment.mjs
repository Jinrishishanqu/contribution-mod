import {relics} from './raid-relics.mjs';
import {salvage} from './raid-salvage.mjs';
import {tools} from './raid-tools.mjs';
import {arms,shots,frames,compass} from './raid-arms.mjs';
import {coats} from './raid-coats.mjs';
import {sprites} from './raid-sprites.mjs';
import {colors,masks} from './raid-heads.mjs';
import {enlarge,picture} from './raid-pixels.mjs';
import {contact} from './raid-bones.mjs';
import {readFileSync} from 'node:fs';

// Inventory order follows Goods, which owns the immutable keys and vanilla bases.
const issued={
  knife:'stone_sword',bow:'bow',arrows:'arrow',first_aid:'red_dye',
  field_axe:'stone_axe',guide:'compass',jacket:'leather_chestplate',boots:'leather_boots'
};
const group=/^\s*(\w+)\(\s*"([^"]+)",\s*"(\w+)",\s*(?:Type\.(\w+)|(\d+),\s*RaidPart)/gm;
const source=readFileSync(new URL('../../src/main/java/cn/contribution/raid/Goods.java',import.meta.url),'utf8');
const goods=Array.from(source.matchAll(group),([,id,label,base,type])=>({key:id.toLowerCase(),label,base,type:type||'PART'}));
const all=[...Object.entries(issued).map(([key,base])=>({key,base,type:'KIT'})),
  ...['WEAPON','ARMOR','TOOL','PART','RELIC'].flatMap(type=>goods.filter(g=>g.type===type))];
const pulse=new Set([
  'pulse','frost','siphon','shield','flash','flare','decoy','lamp','ward','seeker',
  'gyro','chip','pearl','sun','compass','seed','chime','atlas','keel','glaze',
  'nectar','lure','tail','baton','inkwell','aster'
]);
const ref=key=>({type:'minecraft:model',model:'contribution:item/raid/'+key});
const suffix=['','_pulling_0','_pulling_1','_pulling_2','_arrow','_firework'];

// Preserve the base item's draw thresholds, charged projectile tests and mirroring.
// Only model pointers change. The normal fallback remains the full unmarked definition.
function ranged(base,key,original) {
  return JSON.parse(JSON.stringify(original,(k,v)=>{
    if(k!=='model'||typeof v!=='string')return v;
    const part=v.slice(('minecraft:item/'+base).length);
    if(!v.startsWith('minecraft:item/'+base)||!suffix.includes(part))throw Error('Unexpected draw state '+v);
    return ref(key+part).model;
  }));
}

export function equipment({model,texture,equip,link,report,atlas}) {
  const wardrobe=coats(),icons=new Map(),draw=[];
  const spritesToAdd={...arms,...tools,...salvage,...relics};
  const chart=(key,sprite)=>{
    if(icons.has(key))throw Error('Duplicate art '+key);
    icons.set(key,sprite);
  };
  const write=(key,icon,parent,animated=false)=>{
    const item={parent:'minecraft:item/'+parent,textures:{layer0:ref(key).model}};
    if(key==='anchor'){
      // The anchor sits upright in the inventory. Rotate the flukes out, leaving
      // the eye at the hand. Head direction matches a diagonal handheld tool.
      const grip=(side,angle,translation,scale)=>({
        rotation:[0,side*-90,side*angle],translation,scale:[scale,scale,scale]
      });
      item.display={
        thirdperson_righthand:grip(1,-170,[0,3.5,.5],.8),
        thirdperson_lefthand:grip(-1,-170,[0,3.5,.5],.8),
        firstperson_righthand:grip(1,160,[1.13,3,1.13],.64),
        firstperson_lefthand:grip(-1,160,[1.13,3,1.13],.64)
      };
    }
    model(key,item);
    texture(key,picture(icon,animated),animated);
  };
  for(const [key,[,theme,,tile]] of Object.entries(sprites))
    chart(key,{colors:colors(masks[theme]),rows:tile.trim().split('\n').map(row=>row.trim())});
  for(const {key,base,type} of all){
    if(Object.hasOwn(sprites,key)){
      if(sprites[key][0]!==base)throw Error('Unexpected base: '+key);
      continue;
    }
    if(Object.hasOwn(shots,key)){
      const steps=frames(key,base);
      steps.forEach((icon,i)=>write(key+suffix[i],icon,base));
      draw.push(...steps,...Array(6-steps.length).fill({colors:{},rows:Array(16).fill('................')}));
      chart(key,steps[0]);
      link(key,base,fallback=>ranged(base,key,fallback));
    }else if(key==='guide'){
      const steps=Array.from({length:32},(_,i)=>compass(i));
      const id=i=>key+(i%32===0?'':'_'+(i%32));
      steps.forEach((icon,i)=>write(id(i),icon,'generated'));
      chart(key,steps[0]);
      link(key,base,()=>({
        type:'minecraft:range_dispatch',property:'minecraft:compass',target:'lodestone',scale:32,
        entries:Array.from({length:33},(_,i)=>({threshold:i===0?0:i-.5,model:ref(id(i))}))
      }));
      report('needle',contact(steps.map(v=>enlarge(v,5)),8));
    }else{
      const worn=wardrobe[key];
      const icon=worn?.icon??spritesToAdd[key];
      if(!icon)throw Error('No inventory drawing for '+key);
      chart(key,icon);
      const handheld=type==='WEAPON'||key==='knife';
      write(key,icon,handheld?'handheld':'generated',pulse.has(key)&&icon.rows.some(row=>/[pq]/.test(row)));
      if(worn)equip(key,worn.png);
      link(key,base,undefined,!!worn);
    }
  }
  const total=Object.keys(spritesToAdd).length+Object.keys(wardrobe).length+Object.keys(shots).length+Object.keys(sprites).length+1;
  if(total!==icons.size||icons.size!==all.length)throw Error('Unbound inventory art '+total+' vs '+all.length);
  const tile=(list,z=6)=>list.map(({key})=>enlarge(icons.get(key),z));
  atlas('items',icons);
  report('items',contact(tile(all),12));
  report('ranged',contact(draw.map(v=>enlarge(v,7)),6));
  report('wear',contact(tile(all.filter(({key})=>wardrobe[key]),8),5));
  for(const type of ['KIT','WEAPON','TOOL','PART','RELIC'])
    report(type.toLowerCase(),contact(tile(all.filter(g=>g.type===type),8),type==='KIT'?4:type==='RELIC'?9:6));
  console.log(icons.size,'inventory items,',Object.keys(wardrobe).length,'equipment layers');
}
