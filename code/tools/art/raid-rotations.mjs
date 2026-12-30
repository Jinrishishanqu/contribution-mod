// Angles are specified in the artist's frame (right, up, back), before joint animation.
// No rescale: one texture pixel still spans one model unit along the rotated edge.
export function rotation(axis,angle,x,y,z,offset=0) {
  if(!['x','y','z'].includes(axis)||![22.5,45].includes(Math.abs(angle))||
     ![x,y,z,offset].every(Number.isFinite)||Math.abs(offset)>.5) throw Error('Invalid creature rotation');
  const d='xyz'.indexOf(axis), u=(d+1)%3, v=(d+2)%3;
  const cos=Math.cos(angle*Math.PI/180),sin=Math.sin(angle*Math.PI/180);
  const p=[x,y,z];
  function turn(vector,dir=1) {
    const a=vector[u],b=vector[v];
    vector[u]=cos*a-dir*sin*b;
    vector[v]=dir*sin*a+cos*b;
    return vector;
  }
  function position(point,dir=1) {
    const relative=point.map((n,i)=>n-p[i]);
    relative[d]+=dir*offset;
    return turn(relative,dir).map((n,i)=>n+p[i]);
  }
  function model(bone) {
    // crest-mesh reflects local X and moves the origin to the centre of a 16px item.
    return {origin:[8+bone.x-x,8+y-bone.y,8+z-bone.z],axis,angle:axis==='x'?angle:-angle};
  }
  // Keep the exposed sides at a lap joint on separate planes without changing UVs.
  function apply(element,bone) {
    const slide=d===0?-offset:offset;
    element.from[d]+=slide;
    element.to[d]+=slide;
    element.rotation=model(bone);
  }
  return {turn,position,apply};
}

// Test centres in the assembled frame. Snapping each source voxel to its nearest
// grid point instead would leave gaps and bias the silhouette checks.
export function* occupied(part){
  for(const layer of part.layers){
    const {cells,rotation:r}=layer;
    if(!r){
      yield* cells.values();
      continue;
    }
    const low=[Infinity,Infinity,Infinity],high=[-Infinity,-Infinity,-Infinity];
    for(const {x,y,z} of cells.values()){
      const p=r.position([x+.5,y+.5,z+.5]);
      for(let i=0;i<3;i++){
        low[i]=Math.min(low[i],Math.floor(p[i]-1));
        high[i]=Math.max(high[i],Math.ceil(p[i]+1));
      }
    }
    for(let z=low[2];z<high[2];z++)for(let y=low[1];y<high[1];y++)for(let x=low[0];x<high[0];x++){
      const [i,j,k]=r.position([x+.5,y+.5,z+.5],-1).map(Math.floor);
      const hit=cells.get(i+64*j+4096*k);
      if(hit&&hit.x===i&&hit.y===j&&hit.z===k)yield {x,y,z};
    }
  }
}
