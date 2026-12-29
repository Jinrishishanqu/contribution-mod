// Compact 16px drawing board shared by loot, weapons and equipment icons.
// Coordinates and strokes are integral. Automatic one-pixel outlines are applied
// after combining silhouettes. All maps share steel, leather and linen ramps.
import {palette} from './raid-bones.mjs';
import {canvas} from './pixel-canvas.mjs';

export function grid(theme,accent){
  const colors=palette(theme,accent), cells=Array.from({length:16},()=>Array(16).fill('.'));
  const ink=(x,y,k)=>{
    x=Math.round(x);y=Math.round(y);
    if(x>=0&&x<16&&y>=0&&y<16)cells[y][x]=k;
  };
  const at=(x,y)=>cells[y]?.[x]??'.';
  function box(x,y,w,h,k){
    for(let j=0;j<h;j++)for(let i=0;i<w;i++)ink(x+i,y+j,k);
  }
  function plate(x,y,w,h,r='1234'){
    box(x,y,w,h,r[0]);box(x,y,w-1,h-1,r[2]);box(x+1,y+1,w-2,h-2,r[1]);
    box(x+1,y,w-2,1,r[3]);ink(x,y+1,r[3]);
  }
  function line(x,y,X,Y,k){
    const n=Math.max(Math.abs(X-x),Math.abs(Y-y),1);
    for(let i=0;i<=n;i++)ink(x+(X-x)*i/n,y+(Y-y)*i/n,k);
  }
  function path(k,...v){
    for(let i=2;i<v.length;i+=2)line(v[i-2],v[i-1],v[i],v[i+1],k);
  }
  function shape(x,y,chart) {
    for(const [j,row] of chart.split(' ').entries())for(const [i,c] of [...row].entries()){
      if(c!=='.')ink(x+i,y+j,c==='-'?'.':c);
    }
  }
  // A solid diagonal from the grip at lower left. The bright edge faces the light.
  function haft(i=1,j=12,c='b',f='d'){
    line(i,15-i,j,15-j,c);line(i,14-i,j,14-j,f);line(i+1,15-i,j,16-j,'a');
    for(let n=i+1;n<=j;n+=3)ink(n,15-n,f);
  }
  function diamond(x,y,r,c='ABCD'){
    for(let j=-r;j<=r;j++)for(let i=-r;i<=r;i++){
      if(Math.abs(i)+Math.abs(j)>r)continue;
      ink(x+i,y+j,c[Math.abs(i)+Math.abs(j)===r?(i+j<0?3:0):i+j<0?2:1]);
    }
  }
  function ring(x,y,w,h,r='hjkww',hole=.52){
    for(let j=-h;j<=h;j++)for(let i=-w;i<=w;i++){
      const d=i*i/(w*w)+j*j/(h*h);
      if(d>1.13||d<hole*hole)continue;
      const light=i/w+j/h;
      ink(x+i,y+j,r[d<.57?light<0?0:2:light<-.55?3:light<.2?2:light<.75?1:0]);
    }
  }
  function gem(x,y,k='pq'){
    ink(x,y-1,k[0]);ink(x-1,y,k[0]);ink(x,y,k[1]);ink(x+1,y,k[0]);ink(x,y+1,k[0]);
  }
  function rows(outline=true){
    return cells.map((row,j)=>row.map((v,i)=>{
      if(v!=='.'||!outline)return v;
      return [[0,1],[0,-1],[1,0],[-1,0]].some(([x,y])=>at(i+x,j+y)!=='.')?'0':'.';
    }).join(''));
  }
  return {colors,ink,at,box,plate,line,path,shape,haft,diamond,ring,gem,rows};
}

export function picture({colors,rows},pulse=false) {
  let frames=pulse?4:1;
  const png=canvas(16,16*frames,colors);
  if(rows.length!==16||rows.some(r=>r.length!==16))throw Error('Bad icon dimensions');
  for(let i=0;i<frames;i++)png.paint(0,16*i,rows.map((row,y)=>[...row].map((v,x)=>{
    if(i===0||v!=='p'&&v!=='q')return v;
    if(i===2)return v==='p'?'4':'p';
    return (x+y)%4===(i===1?1:2)?'q':'p';
  }).join('')));
  return png.png();
}
export const steel='1hjk',gold='ABCD',cloth='1234',hide='abcd';

export function art(theme,fn,accent){
  const brush=grid(theme,accent);
  fn(brush);
  return {rows:brush.rows(),colors:brush.colors};
}
export function enlarge({rows,colors},zoom=6){
  return {colors,rows:rows.flatMap(s=>Array(zoom).fill([...s].map(v=>v.repeat(zoom)).join('')))};
}
