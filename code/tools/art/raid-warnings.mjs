// A pixel represents 1/8 block. ItemDisplay turns the top face 180° before applying
// the entity yaw. Up on the chart is therefore forward. RaidArtChecks compares every
// pixel's coverage against actual server hit tests, including the holes in the ring.
import {canvas} from './pixel-canvas.mjs';

const shapes = {
  pulse: (x,z) => x*x+z*z <= 16,
  mark: (x,z) => x*x+z*z <= 9,
  line: (x,z) => Math.abs(z) <= 5 && x <= 1.5,
  fan: (x,z) => x*x+z*z <= 49 && z >= x,
  ring: (x,z) => x*x+z*z >= 4 && x*x+z*z <= 49,
  cross: (x,z) => Math.max(x,Math.abs(z)) <= 5 && Math.min(x,Math.abs(z)) <= 1,
  bands: (x,z) => Math.abs(z) <= 4.5 && x >= 1.25 && x <= 3.75,
  ice: (x,z) => x*x+z*z <= 9
};

// Leave most pixels open so the floor, doors and controls remain readable. No
// translucency sorting, shaders or renderer extensions. A double rim makes the
// edge distinct on snow or stone; short dashes point into the hazardous side.
export function warnings(writeModel,writeSprite) {
  for(const [name,inShape] of Object.entries(shapes)) {
    const key='tell_'+name;
    const colors = name==='ice'
      ? {D:0x093569ff,E:0xc4ffffff,R:0x22d9ffff,S:0x409de8ff}
      : {D:0x661a37ff,E:0xffed9cff,R:0xff432dff,S:0xff7b28ff};
    const sprite=canvas(128,128,colors);
    const covered=(i,j)=>inShape(Math.abs(i-63.5)/8,(63.5-j)/8);
    const rows=Array.from({length:128},(_,j)=>{
      let line='';
      for(let i=0;i<128;i++){
        if(!covered(i,j)){line+='.';continue;}
        const edge=n=>!covered(i-n,j)||!covered(i+n,j)||!covered(i,j-n)||!covered(i,j+n);
        if(edge(1))line+='D';
        else if(edge(2))line+='E';
        else if(edge(3))line+='R';
        else if((i+j)%8===0)line+=(i-j+128)%16<5?'R':'S';
        else if((i+j)%8===1&&(i-j+128)%16<5)line+='R';
        else line+='.';
      }
      return line;
    });
    sprite.paint(0,0,rows);
    writeSprite(key,sprite.png());
    const path='contribution:item/raid/'+key;
    writeModel(key,{
      ambientocclusion:false,
      textures:{skin:path,particle:path},
      elements:[{from:[0,8,0],to:[16,8,16],shade:false,
        faces:{up:{uv:[0,0,16,16],texture:'#skin'}}}]
    });
  }
}
