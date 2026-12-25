// Bake just the exposed voxel surfaces into rectangular faces. Use the same 1:1 texel
// density for every normal. No transparent box sides, hidden faces or coincident quads.
const views = [
  ['north',2,-1,0,1,1,1],['south',2,1,0,-1,1,1],
  ['west',0,1,2,1,1,1],['east',0,-1,2,-1,1,1],
  ['up',1,-1,0,-1,2,-1],['down',1,1,0,-1,2,1]
];
export function mesh({blocks,at},key) {
  const quads=[];
  for(const [name,axis,dir,u,du,v,dv] of views){
    const planes=new Map();
    for(const {point:p,value} of blocks.values()){
      let n=p.slice();n[axis]+=dir;
      if(at(...n)!=='.')continue;
      if(!planes.has(p[axis]))planes.set(p[axis],new Map());
      planes.get(p[axis]).set(64*p[v]*dv+p[u]*du,{x:p[u]*du,y:p[v]*dv,value});
    }
    for(const [z,plane] of planes){
      for(const i of [...plane.keys()].sort((a,b)=>a-b)){
        if(!plane.has(i))continue;
        const {x,y}=plane.get(i);
        let w=1,h=1;
        while(plane.has(i+w))w++;
        const columns=Array.from({length:w},(_,j)=>j);
        while(columns.every(j=>plane.has(i+64*h+j)))h++;
        const rows=Array.from({length:h},(_,k)=>columns.map(j=>{
          const address=i+64*k+j, cell=plane.get(address);
          plane.delete(address);
          return cell.value;
        }).join(''));
        // North faces are viewed looking south. Minecraft model x increases to the left.
        const from=[],to=[];
        function bounds(a,l,r){
          const min=Math.min(l,r),max=Math.max(l,r)+1;
          from[a]=a===2?4+min:12-max;
          to[a]=a===2?4+max:12-min;
        }
        bounds(axis,z,z);bounds(u,x*du,(x+w-1)*du);bounds(v,y*dv,(y+h-1)*dv);
        quads.push({rows,w,h,from,to,name});
      }
    }
  }
  const elements=[], patches=new Map(), size=64;
  let x=0,y=0,line=0;
  for(const q of quads.sort((a,b)=>b.h-a.h||b.w-a.w)){
    const {rows,w,h,from,to,name}=q, signature=rows.join('/');
    if(!patches.has(signature)){
      if(x+w+2>size){x=0;y+=line;line=0;}
      if(y+h+2>size)throw Error(key+' atlas overflow');
      // Extend edges one texel to protect the silhouette at reduced mip levels.
      const patch=[rows[0],...rows,rows.at(-1)].map(s=>s[0]+s+s.at(-1));
      patches.set(signature,{x,y,patch,uv:[x+1,y+1,x+1+w,y+1+h].map(n=>n*16/size)});
      x+=w+2; line=Math.max(line,h+2);
    }
    const {uv}=patches.get(signature);
    elements.push({from,to,faces:{[name]:{uv,texture:'#skin'}}});
  }
  const texture='contribution:item/wardrobe/headgear/'+key;
  const model={textures:{skin:texture,particle:texture},display:{head:{scale:[1.6,1.6,1.6]}},elements};
  return {size,model,patches:[...patches.values()]};
}
