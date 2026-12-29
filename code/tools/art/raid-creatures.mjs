import {readFileSync} from 'node:fs';
import {bake,creature,portrait,contact,palette} from './raid-bones.mjs';
import {bosses} from './raid-bosses.mjs';
import {elites} from './raid-elites.mjs';

const declarations=readFileSync(new URL('../../src/main/java/cn/contribution/raid/RaidThreat.java',import.meta.url),'utf8');
export const roster=[...declarations.matchAll(/^\s*([A-Z_]+)\(\s*([A-Z]+),\s*"([^"]+)",\s*Body\.(\w+),\s*Habit\.(\w+)/gm)]
  .map(([,id,theme,title,body,habit])=>({key:id.toLowerCase(),theme:theme.toLowerCase(),title,body,habit}));
const dyes={
  gantry:'533a32 a75f27 e5a529 ffea88 60dede ffffdf',
  dynamo:'642345 c23845 f35b48 ffab69 2ac9ef b2f8ff',
  iceclaw:'19367d 3068c8 59a2e7 b3ebff 9c97ff fffaff',
  aurora:'513895 786de1 af72dd ffa5fa 50faca d6fff4',
  crucible:'762439 b92c26 ef580d ffa21a ffcc24 fff9c0',
  bellows:'672c2e 9e5731 cd8843 ffca6d fa5537 ffffa9',
  pollen:'7b4461 b94d79 ef8091 ffd9ad e6e96a fffff7',
  snap:'7e2339 b73558 e75643 ffaa5e ffcc64 fff4bc',
  stinger:'9c3026 b9492f f68537 ffe392 a2e246 f5ffbf',
  solstice:'795123 b68326 fac838 fff291 ff8c45 fffebb',
  angler:'412451 6c489c 9661b8 d3a2db cafe54 f5ffcf',
  turtle:'aa413b d96241 ed9368 ffc488 5cebd2 c9ffff',
  taiko:'75203f b82836 e04a39 fda33b f4db85 ffffe3',
  vixen:'973133 bc4131 f27337 ffb640 75c6f6 c7ffff',
  palimpsest:'473e66 765591 c987cc e8d6e3 5cffee d4fff5',
  astrolabe:'603370 9957ae c986da f3bbc4 ffd673 fffff7'
};
export function assemble({key,theme,body}){
  const c=creature(key,palette(theme,dyes[key]));
  const sketch=bosses[key]??elites[key];
  if(!sketch)throw Error('Missing figure '+key+' '+body);
  sketch(c);
  return c;
}
export function creatures({model,sprite,link,index,report,atlas}){
  if(roster.length!==88||Object.keys(bosses).length!==24||Object.keys(elites).length!==64)
    throw Error('Figure count mismatch');
  const gallery=[],kings=[],pivots=[],heads=new Map();
  let quads=0,joints=0;
  for (const entry of roster){
    const {key,theme,body}=entry, rig=assemble(entry);
    const {models,texture,quads:count}=bake(rig);
    const prefix='beast_'+key;
    sprite(prefix,texture);
    const bones=rig.parts.map(({motion,x,y,z,side},i)=>{
      const slot=prefix+'_'+i;
      model(slot,models[i]);
      link(slot,i===0?'observer':'air');
      return {motion,x,y,z,side};
    });
    pivots.push({key,body,bones});
    quads+=count;joints+=bones.length;
    const icon='face_'+key;
    model(icon,{parent:'minecraft:item/generated',textures:{layer0:'contribution:item/raid/'+icon}});
    const head=portrait(rig);
    heads.set(key,head);
    sprite(icon,head.png);
    link(icon,'observer');
    gallery.push(portrait(rig,110));
    if(bosses[key])kings.push(portrait(rig,186));
  }
  atlas("foes",heads);
  index(pivots);
  report('creatures',contact(gallery,11));
  report('bosses',contact(kings,6));
  console.log('Raid creatures:',roster.length,'bodies,',joints,'joints and',quads,'exposed quads');
}

if(process.argv.includes('--bestiary')){
  const {mkdirSync,writeFileSync}=await import('node:fs');
  const folder=new URL('../../build/reports/raid/',import.meta.url);
  mkdirSync(folder,{recursive:true});
  for(const [name,set,cols,sz] of [['bosses',bosses,6,186],['elites',elites,8,128]]){
    const frames=[];
    let faces=0;
    for(const item of roster.filter(it=>set[it.key])){
      const rig=assemble(item);
      faces+=bake(rig).quads;
      frames.push(portrait(rig,sz));
    }
    if(frames.length)writeFileSync(new URL(name+'.png',folder),contact(frames,cols));
    console.log(name,frames.length,faces);
  }
}
