import {sentinels} from './raid-sentinels.mjs';
import {shallows} from './raid-shallows.mjs';
import {runners} from './raid-runners.mjs';
import {arthropods} from './raid-arthropods.mjs';
import {fliers} from './raid-fliers.mjs';
import {anatomy} from './raid-anatomy.mjs';

// Vehicles and small site-specific figures. Families with dedicated motion
// silhouettes are grouped by construction technique in their own modules.
function chariot(r,id){
  const {core,bone,axles}=anatomy(r);
  const c=core().panel(-6,3,-6,12,7,12,'3').panel(-5,9,-5,10,3,10,'C')
    .face(-5,9,-6,'0000000000 0qp0110pq0 1111111111 1hjjjjjjh1 1010101010');
  axles(6);
  const f=bone('RAM',0,5,-4);
  if(id==='fork'){
    c.sym(4,10,0,1,5,5,'h').panel(-5,14,0,10,1,6,'B').panel(-1,15,2,2,2,2,'p');
    f.sym(3,1,-8,2,13,2,'h').sym(3,1,-14,2,2,7,'k');
  }else{
    c.panel(-6,9,-3,12,5,10,'B').panel(-7,13,-4,14,1,12,'h').box(-5,13,-2,10,1,8,'0')
      .panel(-2,12,0,6,4,4,'b');
    f.panel(-8,1,-8,16,4,3,'h').box(-7,2,-8,14,2,1,(i,j)=>(i+j)%4<2?'C':'0');
  }
}
function bell(r,id){
  const {core,bone,pair,rings}=anatomy(r);
  const c=core().panel(-5,6,-4,10,7,8,'B').panel(-4,12,-3,8,3,6,'C').panel(-2,15,-1,4,2,2,'D');
  if(id==='gong'){
    rings(c,0,9,-3,7,'C',4);
    c.panel(-6,3,-3,13,12,3,'B').panel(-4,5,-4,9,9,2,'C').panel(-2,7,-5,5,5,2,'D')
      .face(-1,11,-5,'ppp pqp ppp');
    bone('MALLET',0,5,-3).panel(-1,0,-7,2,7,2,'c').panel(-2,4,-9,4,4,4,'3');
  }else if(id==='fog'){
    const trumpet=bone('BELLOWS',0,9,-2);
    trumpet.panel(-2,7,-9,4,4,7,'C').panel(-4,5,-10,8,8,3,'j').panel(-5,4,-11,10,10,1,'k')
      .panel(-4,5,-11,8,8,1,'1').panel(-2,7,-11,4,4,1,'p');
    c.panel(-1,8,3,2,2,7,'D');
  }else{
    c.panel(-6,4,-5,12,3,10,'C').face(-4,12,-4,'11111111 1pp00pp1 0qq00qq0 11111111')
      .panel(-2,14,-2,4,3,4,'p')
      .sym(1,10,3,2,2,5,'h').sym(1,10,7,2,3,2,'D')
      .panel(-2,6,-8,4,3,4,'B').face(-2,9,-8,'CDDC pqqp BCCB');
    bone('LURE',0,6,0).panel(-1,3,-1,2,3,2,'B').panel(-2,1,-2,4,3,4,'D');
  }
  pair(id==='gong'?'RIBBON':'VANE',5,9,0,(b,p,s)=>{
    p(5,8,-2,4,3,4,'2');p(8,6,-2,2,7,4,'3');s(8,8,-2,2,2,1,'p');
    if(id==='gong')p(8,1,-1,2,6,2,'C');
  });
}
function squid(r,id){
  const {core,bone,pair,eyes}=anatomy(r);
  const dome=core().panel(-5,7,-4,10,7,9,'3').panel(-4,13,-3,8,3,7,'C');
  const jaw=bone('HEAD',0,9,-3).panel(-4,6,-5,8,5,3,'1');eyes(jaw,7,-5);
  if(id==='jelly'){
    dome.panel(-7,10,-6,14,3,13,'C').panel(-6,12,-5,12,3,11,'D')
      .panel(-4,14,-4,8,3,9,'k').sym(4,10,-6,2,2,2,'p').panel(-3,9,-6,6,2,2,'p');
  }else{
    jaw.panel(-2,5,-8,4,3,3,'C').panel(-1,6,-8,2,1,1,'p');
    dome.sym(3,13,0,3,4,3,'4').panel(-1,15,0,2,4,2,'p');
  }
  pair('TENDRIL',3,7,0,(b,p,s)=>{
    for(let i=0;i<3;i++){
      const x=1+i*2;
      p(x,2+i,-3+3*i,2,6,2,i%2?'C':'3');s(x,1+i,-3+3*i,2,2,2,'p');
      if(id==='jelly')p(x,0,-3+3*i,1,2+i,1,'k');
    }
  });
}
function tower(r,id){
  const {core,bone,pair}=anatomy(r);
  const trunk=core().panel(-4,4,-4,8,9,8,'3')
    .face(-4,12,-4,'C111111C C0pppp0C C00pp00C C111111C')
    .panel(-5,3,-5,10,2,10,'B');
  const cap=bone('VENT',0,12,0).panel(-5,12,-5,10,2,10,'C');
  if(id==='rocket'){
    cap.panel(-4,14,-4,8,2,8,'C').panel(-3,16,-3,6,2,6,'D').panel(-1,18,-1,2,2,2,'q');
    trunk.panel(-2,1,-2,4,3,4,'1').panel(-1,0,-1,2,2,2,'p');
  }else{
    cap.panel(-3,14,-3,6,2,6,'D').panel(-1,16,-1,2,2,2,'C');
    trunk.sym(2,5,-5,1,7,1,'k').panel(-3,0,-3,6,4,6,'p');
  }
  pair(id==='rocket'?'FIN':'LEAF',4,8,0,(b,p,s)=>{
    if(id==='rocket'){
      b.orient('z',22.5*b.side,b.side*5,6,0);
      p(4,2,-2,2,7,4,'1');p(6,1,-2,2,5,4,'B');s(6,1,-2,2,1,4,'p');
    }else{
      p(4,7,-3,5,6,6,'k');p(8,9,-2,3,5,4,'j');s(5,9,-3,3,1,1,'h');
    }
  });
}
export const elites={
  ...sentinels,
  ...shallows,
  ...runners,
  ...arthropods,
  ...fliers,
  loader:r=>chariot(r,'fork'),
  trolley:r=>chariot(r,'cart'),
  stamper(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-6,0,-4,12,3,10,'2').sym(4,3,0,2,9,4,'C').panel(-6,12,-4,12,3,9,'B')
      .face(-4,15,-4,'11111111 1pp11pp1 11111111');
    bone('PRESS',0,12,-2).panel(-2,8,-6,4,5,5,'j').panel(-6,5,-9,12,4,7,'C')
      .panel(-6,4,-9,12,1,7,'1').face(-5,8,-9,'01010h1h1h h0h00hh011');
    pair('PISTON',5,9,0,(b,p,s)=>{
      p(6,5,-3,3,6,5,'h');p(7,4,-3,1,9,3,'j');s(6,8,-3,3,1,1,'p');
    });
  },
  siren:r=>bell(r,'alarm'),
  narrow:r=>bell(r,'fog'),
  sleigh(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-4,3,-5,8,5,12,'2').panel(-3,8,-3,6,3,7,'3')
      .panel(-4,8,2,8,5,5,'B').panel(-3,12,3,6,2,4,'k')
      .sym(2,7,-6,1,2,2,'p').panel(-2,6,-6,4,2,2,'1').sym(2,10,6,1,5,2,'h');
    pair('TREAD',4,3,0,(b,p,s)=>{
      p(3,0,-8,2,2,17,'j');p(3,1,-9,2,2,3,'k');p(3,1,-5,2,4,3,'1');
      p(3,1,3,2,5,3,'C');s(4,1,6,1,1,4,'p');
    });
    const f=bone('RAM',0,5,-4);
    for(let i=0;i<4;i++)
      f.sym(2*i,1,-12+i,2,4+i,3,'k').sym(2*i,4+i,-12+i,2,1,3,'p')
        .sym(2*i,1,-10+i,2,2,4,'h');
  },
  ladle(r){
    const {core,bone,pair,eyes}=anatomy(r);
    const c=core().panel(-5,2,-5,10,7,10,'B').sym(2,0,-4,3,3,6,'h');eyes(c,4,-5);
    bone('BELLOWS',0,8,1).panel(-6,8,-7,12,4,13,'C').panel(-5,11,-6,10,1,11,'p')
      .panel(-1,9,4,2,3,9,'h').panel(-1,11,11,2,6,2,'c');
    pair('TREAD',5,4,0,(b,p,s)=>{p(5,0,-3,2,7,7,'2');s(6,2,-2,1,3,4,'D');});
  },
  herbalist(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-4,0,-3,8,3,7,'B').panel(-2,2,-2,4,9,4,'3')
      .sym(3,1,-2,4,2,4,'2').sym(5,2,0,3,2,3,'3').sym(6,3,1,3,2,3,'p');
    const bloom=bone('HEAD',0,10,0).panel(-4,7,-4,8,7,7,'2')
      .sym(4,8,-3,3,5,5,'C').sym(1,13,-4,4,4,4,'D').panel(-1,13,-2,2,6,3,'p')
      .sym(3,6,-4,3,3,4,'B').sym(1,7,-5,1,2,1,'D');
    eyes(bloom,9,-4);
    pair('PETAL',2,6,0,(b,p,s)=>{
      b.orient('y',-22.5*b.side);
      p(1,4,-2,5,2,4,'3');p(5,5,-3,3,3,4,'4');
      p(7,6,-4,2,4,3,'3');s(7,9,-4,2,1,3,'p');
    });
  },
  cap(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-4,0,-4,8,3,9,'k').panel(-3,2,-2,6,8,5,'j').sym(3,1,0,3,2,4,'B')
      .sym(5,1,0,1,4,2,'k').sym(4,4,-1,3,2,4,'C');
    const hat=bone('HEAD',0,10,0).panel(-4,5,-4,8,6,7,'k')
      .panel(-8,10,-5,16,3,10,'B').panel(-6,12,-6,12,2,12,'B')
      .panel(-5,13,-4,10,3,9,'C').panel(-3,15,-3,6,2,6,'D')
      .sym(2,14,-4,2,2,3,'k').sym(4,12,-6,2,2,2,'p').panel(-1,9,-5,2,1,2,'D');
    eyes(hat,6,-4);
    pair('PETAL',3,6,0,(b,p,s)=>{
      p(3,6,-3,3,2,5,'k');p(5,5,-2,2,3,3,'B');s(6,5,-2,1,1,1,'p');
    });
  },
  thicket(r){
    const {core,claws,spindles,bone,eyes}=anatomy(r);
    const c=core().panel(-6,4,-4,12,6,10,'B').panel(-4,9,-2,8,6,6,'B')
      .panel(-5,13,-3,10,4,9,'3').sym(3,12,-1,4,3,5,'3');
    spindles(c,3,4,0);claws(4,6,-2);
    const f=bone('VISOR',0,10,-3).panel(-5,5,-6,10,5,3,'2').sym(2,9,-6,3,3,3,'3');
    eyes(f,6,-6);
  },
  cobra(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-6,0,-4,12,4,10,'3').panel(-4,3,-2,8,4,6,'C').panel(-2,6,-2,4,5,4,'3');
    const f=bone('UPPER',0,10,0).panel(-4,9,-7,8,5,9,'2').sym(2,7,-7,1,3,1,'k')
      .panel(-1,8,-10,2,1,4,'p');eyes(f,10,-7);
    pair('HOOD',2,9,0,(b,p,s)=>{
      b.orient('z',-22.5*b.side);p(2,7,-1,4,6,3,'B');s(3,8,-1,2,4,1,'C');s(4,10,-1,1,1,1,'q');});
  },
  cantor:r=>squid(r,'shell'),
  medusa:r=>squid(r,'jelly'),
  prawn(r){
    const {core,bone,eyes,claws,antenna}=anatomy(r);
    const c=core().panel(-4,3,-4,8,7,10,'C').sym(2,0,-2,2,4,6,'k');
    for(let i=1;i<4;i++)c.panel(-4+i,4+i*2,4+i*2,8-2*i,4,4,i%2?'C':'D');
    const f=bone('HEAD',0,7,-3).panel(-5,5,-7,10,5,5,'B').panel(-1,9,-11,2,2,7,'D');
    eyes(f,6,-7);antenna(f,10,-5);claws(4,6,-2);
  },
  kelp(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,0,-3,10,5,7,'B').panel(-6,4,-4,12,2,9,'C')
      .panel(-4,5,-3,8,5,7,'2').sym(3,1,-3,1,3,1,'3');
    const f=bone('HEAD',0,8,-1).panel(-4,6,-5,8,5,5,'2')
      .panel(-1,9,-2,2,7,2,'4').panel(0,15,-2,2,3,2,'p')
      .sym(2,9,0,2,5,3,'3').sym(3,13,1,2,3,2,'4');
    eyes(f,7,-5);
    pair('TENDRIL',4,6,1,(b,p,s)=>{
      b.orient('z',-22.5*b.side);
      p(4,5,-1,2,5,3,'3');p(5,9,-2,2,4,3,'4');p(6,12,-2,2,4,3,'3');
      p(7,15,-1,2,2,2,'p');s(5,8,-2,1,1,1,'D');s(6,13,-2,1,1,1,'D');
    });
  },
  courier(r){
    const {core,bone,pair,eyes,lamp}=anatomy(r);
    core().panel(-4,3,-3,8,8,8,'k').sym(2,0,-3,3,4,8,'3').panel(-4,5,-4,8,3,2,'B');
    const h=bone('HEAD',0,10,-2).panel(-5,8,-6,10,7,6,'k').panel(-1,9,-7,2,1,1,'B');
    eyes(h,10,-6);
    pair('EAR',3,14,-2,(b,p,s)=>{
      b.orient('z',-22.5*b.side);p(2,13,-4,3,8,3,'3');s(3,15,-4,1,5,1,'C');});
    const light=bone('LURE',0,8,-5).box(-1,6,-8,1,4,1,'1');lamp(light,0,5,-8);
  },
  dancer(r){
    const {core,bone,pair,eyes,antenna}=anatomy(r);
    core().panel(-3,4,-2,6,8,5,'1').panel(-4,6,-3,8,3,6,'C');
    const h=bone('HEAD',0,11,-1).panel(-4,9,-5,8,5,5,'3');
    eyes(h,10,-5);antenna(h,14,-3);
    pair('WING',3,9,0,(b,p,s)=>{
      b.orient('y',-22.5*b.side);
      p(3,8,0,6,7,2,'3');p(8,10,0,5,7,2,'C');p(5,4,0,6,5,2,'C');
      s(8,11,0,3,4,2,'k');s(9,12,0,1,2,2,'p');p(8,1,0,1,4,1,'p');
    });
  },
  firework:r=>tower(r,'rocket'),
  gong:r=>bell(r,'gong'),
  scribe(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-3,5,-3,6,8,7,'B').panel(-2,3,-2,4,3,4,'C');
    bone('HEAD',0,10,-3).panel(-3,6,-5,6,7,3,'1').face(-3,12,-5,'DDDDDD 0p00p0 0q00q0 001100 0D00D0');
    pair('LEAF',2,9,-2,(b,p,s)=>{
      b.orient('y',22.5*b.side);
      p(2,3,-4,8,12,4,'3');p(2,4,-5,7,10,4,'k');
      for(let j=0;j<4;j++)s(3,6+j*2,-5,4-j%2,1,1,'h');
      p(7,1,-5,1,6,1,'C');
    });
  },
  libra:r=>tower(r,'lamp'),
};
