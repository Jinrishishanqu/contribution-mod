// Small shared construction vocabulary. The face chart reads top to bottom.
// Each mirrored pair has its own pivot, so front/rear gaits are phase opposed.
export function anatomy(rig){
  const {bone,pair}=rig;
  const core=()=>bone('CORE',0,8,0);
  function paws(x,y,z,mat='2',feet='C',rear=false){
    pair(rear?'HIND':'LEG',x,y,z,(b,p)=> {
      p(x-2,1,z-2,4,y,4,mat);
      p(x-2,0,z-3,4,2,5,feet);
      p(x-2,0,z-3,1,1,1,'k');
      p(x,0,z-3,1,1,1,'k');
    });
  }
  function axles(x,y=3){
    pair('TREAD',x,y,0,(b,p,s)=>{
      p(x-1,1,-6,3,4,12,'1');
      p(x-1,0,-5,3,6,10,'1');
      for (let i=-4;i<=4;i+=4) {
        p(x+2,1,i-1,1,4,3,'h');s(x+2,2,i,1,2,1,'C');
      }
      for(let i=-4;i<=4;i+=2)s(x-1,0,i,3,1,1,'h');
    });
  }
  function claws(x=6,y=8,z=-3,ice=false){
    pair('PINCER',x,y,z,(b,p,s,side)=>{
      p(x-1,y-2,z-2,5,4,5,'2');
      p(x+2,y-2,z-5,4,6,5,ice?'j':'C');
      p(x+3,y-1,z-8,3,5,4,ice?'k':'C');
      s(x+5,y,z-6,1,2,4,'p');
      // Fixed and opposing fingers bend toward the open space between them.
      const hook=b.tilt('y',side*(ice?45:22.5),side*(x+4),y,z-7);
      hook.outer(x+3,y,z-12,2,3,6,ice?'w':'D');
      hook.fill(x+3,y+1,z-13,1,1,2,ice?'p':'k');
      const thumb=b.tilt('y',-side*22.5,side*x,y,z-4,1/32);
      thumb.outer(x-1,y-2,z-7,2,5,5,'3');
      thumb.outer(x-1,y-1,z-9,2,3,3,ice?'p':'D');
    });
  }
  function spindles(c,n=3,x=5,foot=1) {
    for(let i=0;i<n;i++) {
      const z=(i-(n-1)*.5)*4;
      c.sym(x,3,z-1,4,2,2,'2').sym(x+3,foot,z-1,2,5-foot,2,'B').sym(x+3,foot,z-1,2,1,2,'k');
    }
  }
  function eyes(c,y,z,x=2,iris='p'){
    c.sym(x-1,y,z,3,3,1,'0').sym(x,y+1,z,2,1,1,iris).sym(x,y+1,z,1,1,1,'q');
  }
  function tail(y,z,mat='3',tip='C',length=6){
    const t=bone('TAIL',0,y,z);
    t.panel(-2,y-1,z,4,3,length-1,mat).panel(-2,y,z+length-2,4,4,4,mat)
      .panel(-1,y+2,z+length+1,2,3,3,tip);
    return t;
  }
  function fin(y=7,z=5){
    const f=bone('TAIL',0,y,z);
    f.panel(-2,y-2,z,4,5,5,'3').panel(-1,y-1,z+4,2,3,3,'B');
    for(const side of [-1,1]){
      const blade=f.tilt('y',-side*22.5,0,y,z+6,side/32);
      blade.panel(side<0?-7:1,y-1,z+5,6,2,4,'C')
        .panel(side<0?-8:6,y-1,z+7,2,2,3,'D');
    }
    return f;
  }
  function flippers(x=5,y=7,z=-2,mat='3'){
    pair('FIN',x,y,z,(b,p,s,side)=>{
      b.orient('z',-side*22.5);
      p(x-1,y-1,z,6,2,5,mat);p(x+5,y-1,z+1,3,2,4,mat);
      s(x,y,z,5,1,1,'C');s(x+5,y,z+1,2,1,1,'D');
      s(x+6,y,z+3,2,1,1,'p');
    });
  }
  function rings(b,x,y,z,r,mat='C',d=2){
    for(let i=-r;i<=r;i++){
      const a=Math.round(Math.sqrt(r*r-i*i));
      b.box(x+i,y+a,z,1,1,d,mat).box(x+i,y-a,z,1,1,d,mat)
        .box(x+a,y+i,z,1,1,d,mat).box(x-a,y+i,z,1,1,d,mat);
    }
  }
  function wings(x=4,y=10,z=-2,mat='3',edge='C',wide=4){
    pair('WING',x,y,z,(b,p,s,side)=>{
      // The owl has a full fan of overlapping primaries, the ray a thin continuous foil.
      b.orient('x',22.5);
      p(x-1,y-1,z,wide*2+2,3,5,mat);
      p(x,y-2,z+1,7,2,4,'2');
      s(x,y+1,z,wide*2+1,1,1,edge);
      for(let i=0;i<wide;i++){
        const head=y-1+Math.floor(i/2);
        p(x+2*i,head,z+3,2,2,5+i,i===wide-1?edge:mat);
        s(x+2*i,head+1,z+5+i,2,1,2,'1');
        s(x+2*i,head,z+7+i,2,2,1,edge);
      }
    });
  }
  function antenna(b,y,z,x=2) {
    for(const side of [-1,1]){
      const stalk=b.tilt('z',-22.5*side,side*x,y,z);
      const start=side===1?x:-x-1;
      stalk.panel(start,y-1,z,1,5,1,'1').panel(side===1?x:-x-2,y+3,z,2,2,1,'D')
        .dot(start,y+4,z,'q');
    }
  }
  function lamp(b,x,y,z,r=2){
    b.panel(x-r,y-r,z-r,r*2,r*2,r*2,'C').panel(x-r+1,y-r,z-r,r*2-2,r*2,r*2,'p')
      .box(x-r,y+r,z-r,r*2,1,r*2,'1').box(x-r,y-r-1,z-r,r*2,1,r*2,'1');
  }
  function exhaust(b,x,y,z){
    b.panel(x-1,y,z-1,3,5,3,'h').panel(x-2,y+4,z-2,5,2,5,'B').box(x-1,y+5,z-1,3,1,3,'0');
  }
  return {bone,pair,core,paws,axles,claws,spindles,eyes,tail,fin,flippers,rings,wings,antenna,lamp,exhaust};
}
