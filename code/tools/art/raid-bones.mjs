// Creature workbench. X is right on a front sheet, Y is height above the floor,
// -Z is the nose. All coordinates are voxel boundaries. No UV scaling by limb.
import {canvas} from './pixel-canvas.mjs';
import {mesh} from './crest-mesh.mjs';
import {colors,masks} from './raid-heads.mjs';

export function palette(theme, accents) {
  const scheme=colors(masks[theme]);
  const extra='493449 88545b c18464 ebbe86 ffe0a7 506474 8ba9ac e1ebe0 fff8e4';
  const palette={...scheme,...Object.fromEntries(extra.split(' ').map((c,i)=>['abcdehjkw'[i],Number.parseInt(c+'ff',16)]))};
  if(accents) for(const [i,c] of accents.split(' ').entries())
    palette['ABCDpq'[i]]=Number.parseInt(c+'ff',16);
  return palette;
}

const ramps=['01234','0ABCD','0pqqw','0abcde','0hjkw'];
function shade(color, delta){
  if(delta===0||color==='0'||color==='.') return color;
  const ramp=ramps.find(r=>r.includes(color));
  if(!ramp)throw Error('Unknown material '+color);
  return ramp[Math.max(0,Math.min(ramp.length-1,ramp.indexOf(color)+delta))];
}
export function creature(key,palette){
  const parts=[];
  // Box with bevel lighting. Textures on all six faces are generated from the same cells.
  function bone(motion,x,y,z,side=0) {
    const cells=new Map(),blocks=new Map();
    const hash=(x,y,z)=>x+64*y+4096*z;
    function box(cx,cy,cz,w,h,d,ink='3'){
      if(![cx,cy,cz,w,h,d].every(Number.isInteger)||Math.min(w,h,d)<1)throw Error(key+': invalid box');
      for(let i=0;i<w;i++)for(let j=0;j<h;j++)for(let k=0;k<d;k++){
        const X=cx+i,Y=cy+j,Z=cz+k;
        const point=[4+X-x,3+y-Y,4+Z-z];
        if(point.some(n=>n < -19 || n > 26))throw Error(key+' '+motion+' beyond item model limits '+point);
        const Q=typeof ink==='function'?ink(i,j,k):ink;
        if(Q==='.')continue;
        if(Q==='-'){cells.delete(hash(X,Y,Z));blocks.delete(hash(...point));continue;}
        if(!(Q in palette))throw Error('Unknown '+Q+' in '+key);
        cells.set(hash(X,Y,Z),{x:X,y:Y,z:Z,color:Q});
        blocks.set(hash(...point),{point,value:Q});
      }
      return self;
    }
    function panel(cx,cy,cz,w,h,d,mat='3'){
      return box(cx,cy,cz,w,h,d,(i,j,k)=>{
        const corner=Number(i===0||i===w-1)+Number(k===0||k===d-1);
        if(h>1 && j===0) return shade(mat,-1);
        if(h>1 && j===h-1) return shade(mat,corner===2?0:1);
        return shade(mat,corner===2?-1:((i*19+j*13+k*17+cx+cz)%37===0?1:0));
      });
    }
    function face(cx,top,cz,rows,d=1){
      for(const [j,line] of rows.split(' ').entries())box(cx,top-1-j,cz,line.length,1,d,i=>line[i]);
      return self;
    }
    function both(fn){for(const s of [-1,1])fn(s,self);return self;}
    function sym(cx,cy,cz,w,h,d,mat='3'){
      return both(s=>panel(s>0?cx:-cx-w,cy,cz,w,h,d,mat));
    }
    function dot(cx,cy,cz,mat='q'){return box(cx,cy,cz,1,1,1,mat);}
    const self={box,panel,face,both,sym,dot, motion,x,y,z,side,cells,blocks,
      at:(a,b,c)=>blocks.get(hash(a,b,c))?.value??'.'};
    parts.push(self);
    return self;
  }
  function pair(motion,x,y,z,fn) {
    for(const s of [-1,1]) {
      const part=bone(motion,x*s,y,z,s);
      // Relative to the centre: sx is the innermost edge.
      const add=(name)=>(sx,sy,sz,w,h,d,mat)=>part[name](s>0?sx:-sx-w,sy,sz,w,h,d,mat);
      fn(part,add('panel'),add('box'),s);
    }
  }
  return {key,palette,parts,bone,pair};
}

// Coalesce independent joints into a single atlas. A one-texel bleed protects
// each patch at mip transitions. Greedy exposed faces keep the baked models small.
export function bake(rig) {
  const {key,parts,palette}=rig;
  if(parts.length<4||parts.length>7)throw Error(key+' has '+parts.length+' joints');
  const source=parts.map((part,i)=>{
    if(part.cells.size===0)throw Error('Empty '+key+' '+part.motion);
    const {model,patches}=mesh(part,key+'_'+i,128);
    const lookup=new Map(patches.map(p=>[p.uv,p.patch]));
    const path='contribution:item/raid/beast_'+key;
    model.textures={skin:path,particle:path};
    delete model.display;
    for(const element of model.elements){
      const f=Object.values(element.faces)[0];
      f.patch=lookup.get(f.uv);
    }
    return model;
  });
  const faces=source.flatMap(m=>m.elements.map(e=>Object.values(e.faces)[0]));
  const table=new Map(faces.map(f=>[f.patch.join('/'),f.patch]));
  const grid=[...table].sort((a,b)=>b[1].length-a[1].length||b[1][0].length-a[1][0].length);
  for(const size of [64,128,256]){
    const atlas=canvas(size,size,palette),tiles=new Map();
    let x=0,y=0,h=0;
    for(const [id,patch] of grid){
      const w=patch[0].length,d=patch.length;
      if(x+w>size){x=0;y+=h;h=0;}
      if(y+d>size)break;
      atlas.paint(x,y,patch);
      tiles.set(id,[x+1,y+1,x+w-1,y+d-1].map(q=>q*16/size));
      x+=w;h=Math.max(h,d);
    }
    if(tiles.size!==grid.length)continue;
    for(const f of faces){
      f.uv=tiles.get(f.patch.join('/'));
      delete f.patch;
    }
    return {models:source,texture:atlas.png(),quads:faces.length,size};
  }
  throw Error(key+' atlas overflow');
}

// Orthographic, depth-tested pixel projection for the bestiary icon and contact sheets.
// A sample ray intersects a unit cube. No shading depends on the rest of the scene.
export function portrait(rig,size=32,angle=.41,up=.29) {
  const {palette,parts}=rig;
  const cells=parts.flatMap(b=>[...b.cells.values()]);
  const sin=Math.sin(angle),cos=Math.cos(angle),rise=Math.sin(up),flat=Math.cos(up);
  const project=(x,y,z)=>[cos*x+sin*z,-flat*y-rise*(cos*z-sin*x),rise*y-flat*(cos*z-sin*x)];
  const corners=cells.flatMap(c=>[project(c.x+.5,c.y+.5,c.z+.5)]);
  const extents=[0,1].map(j=>{
    const a=corners.map(q=>q[j]);return [Math.min(...a),Math.max(...a)];
  });
  const scale=(size-2)/Math.max(...extents.map(([a,b])=>b-a+1.8));
  const [ox,oy]=extents.map(([a,b])=>size*.5-(a+b)*.5*scale);
  const colors={},grid=Array.from({length:size},()=>Array(size).fill('.'));
  function ink(k,g){
    const v=palette[k];
    const lit=channel=>Math.min(255,Math.round(((v>>>channel)&255)*g))<<channel;
    const rgba=(lit(24)|lit(16)|lit(8)|255)>>>0;
    const id=String.fromCharCode(256+([1,1.15,.77].indexOf(g)*64+Object.keys(palette).indexOf(k)));
    colors[id]=rgba;
    return id;
  }
  const inkTable=Object.fromEntries(Object.keys(palette).map(k=>[k,[1,1.15,.77].map(g=>ink(k,g))]));
  // A limb may meet the torso on a coplanar seam. Keep the earlier surface
  // on ties, without rounding one of two equal depths to float32 first.
  const depth=new Float64Array(size*size).fill(-Infinity);
  const V=[-sin*flat,-rise,cos*flat]; // into scene
  for(const [i,c] of cells.entries()) {
    const [cx,cy,cz]=corners[i];
    for(let u=Math.floor(cx*scale+ox-scale);u<=cx*scale+ox+scale;u++)for(let v=Math.floor(cy*scale+oy-scale);v<=cy*scale+oy+scale;v++){
      if(u<0||v<0||u>=size||v>=size)continue;
      const dx=(u+.5-ox)/scale-cx,dy=(v+.5-oy)/scale-cy;
      const rel=[cos*dx+sin*rise*dy,-flat*dy,sin*dx-cos*rise*dy];
      let a=-Infinity,b=Infinity,axis=0;
      for(let j=0;j<3;j++){
        if(Math.abs(V[j])<1e-8){if(Math.abs(rel[j])>.5)b=-Infinity;continue;}
        const lo=(-.5-rel[j])/V[j],hi=(.5-rel[j])/V[j];
        const near=Math.min(lo,hi);
        if(near>a){a=near;axis=j;}
        b=Math.min(b,Math.max(lo,hi));
      }
      const idx=v*size+u;
      if(a>b||cz-a<=depth[idx]+1e-9)continue;
      depth[idx]=cz-a;grid[v][u]=inkTable[c.color][axis===2?0:axis===1?1:2];
    }
  }
  const rows=grid.map(r=>r.join('')),out=canvas(size,size,colors);
  out.paint(0,0,rows);
  return {rows,colors,png:out.png()};
}

export function contact(frames,cols){
  const dim=frames[0].rows.length,width=dim+4, table={'.':0x00000000,'!':0x141e2fff,'~':0x1e2c40ff};
  const out=canvas(width*cols,Math.ceil(frames.length/cols)*width,table);
  let i=512;
  const map=new Map();
  for (const [n,{rows,colors}] of frames.entries()){
    const left=n%cols*width,top=Math.floor(n/cols)*width;
    const bg=(n%cols+Math.floor(n/cols))%2===0?'~':'!';
    out.paint(left,top,Array(width).fill(bg.repeat(width)));
    const indices={'.':bg};
    for(const [k,v] of Object.entries(colors)){
      if(!map.has(v)){map.set(v,String.fromCharCode(i++));table[map.get(v)]=v;}
      indices[k]=map.get(v);
    }
    out.paint(left+2,top+2,rows.map(r=>Array.from(r,k=>indices[k]).join('')));
  }
  return out.png();
}
