import {anatomy} from './raid-anatomy.mjs';

// Keep a clear centre for melee. Read the work arm or raised carapace
// from the front; leave an open seam so the opposing action is visible.
export const arthropods={
  // Sorting blades form the two outer lanes of the attack.
  sorter(r){
    const {core,bone,pair,eyes,spindles,antenna}=anatomy(r);
    const back=core().panel(-4,3,-1,8,6,8,'2').panel(-3,6,-4,6,6,6,'3');
    spindles(back,2,3,0);
    const head=bone('HEAD',0,12,-2).panel(-5,10,-7,10,5,5,'2').sym(4,11,-6,2,4,4,'C');
    antenna(head,15,-4);eyes(head,11,-7);
    back.panel(-5,5,5,10,6,2,'j').box(-4,6,5,8,4,2,i=>i%3?'0':'k');
    pair('PINCER',4,9,-2,(b,p,s)=>{
      p(3,8,-5,4,3,5,'B');p(5,4,-7,2,7,3,'3');
      p(4,3,-8,3,3,2,'k');p(4,3,-11,2,2,4,'D');p(3,4,-12,1,2,3,'w');
      s(4,4,-10,2,1,4,(i,j,k)=>k%2?'1':'D');
    });
  },
  // Riveting station. Anvil feet and two corers, with no delicate antennae.
  rivet(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,3,-3,10,6,9,'h').panel(-3,8,-2,6,4,7,'2')
      .panel(-3,10,1,6,5,5,'B').panel(-2,14,2,4,2,3,'p')
      .sym(3,1,-3,3,5,3,'B').sym(3,0,-4,4,2,4,'h').sym(1,1,3,3,4,4,'C');
    const h=bone('HEAD',0,9,-2).panel(-4,6,-7,8,6,6,'1')
      .panel(-5,11,-7,10,2,6,'C').sym(1,6,-8,3,1,2,'h');
    eyes(h,8,-7);
    pair('PINCER',5,7,-2,(b,p,s)=>{
      b.orient('y',-22.5*b.side);
      p(4,6,-4,5,4,6,'2');p(6,4,-8,5,7,6,'B');
      p(7,5,-10,3,5,3,'h');p(6,5,-11,5,5,2,'k');
      s(7,6,-11,3,3,1,'0');s(8,7,-11,1,1,1,'p');
      p(7,10,-6,3,2,3,'D');p(10,6,-5,2,2,2,'p');
    });
  },
  // Willow mantis. Narrow face under a thorn crown. Sickle leaves meet at the tips.
  mantid(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-3,4,-2,6,5,9,'2').panel(-2,6,-4,4,7,5,'3')
      .panel(-2,7,5,4,4,5,'3').panel(-1,10,8,2,3,3,'4')
      .sym(2,4,3,4,2,2,'B').sym(5,0,3,1,6,2,'C')
      .sym(2,3,-2,2,2,2,'3').sym(3,0,-3,1,5,2,'4');
    bone('HEAD',0,12,-3).panel(-3,10,-7,6,5,5,'C')
      .sym(2,12,-6,3,3,3,'3').sym(3,14,-4,2,2,4,'4').sym(4,16,-2,1,2,3,'p')
      .face(-3,15,-7,'C3CC3C 000000 0q00q0 Bp00pB .D..D.').sym(1,9,-8,1,2,1,'D');
    pair('PINCER',2,9,-2,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      p(2,8,-4,5,2,4,'B');p(6,7,-6,3,5,4,'3');
      p(7,10,-8,3,3,3,'C');p(7,7,-9,2,5,2,'3');
      p(5,5,-10,3,3,2,'4');p(3,4,-10,3,2,1,'k');s(2,4,-10,2,1,1,'p');
      s(6,8,-9,1,1,2,'D');s(5,6,-9,2,1,2,'D');
    });
  },
  // Sun spear in the centre, two etched half-discs. The hands travel straight ahead.
  sundial(r){
    const {core,bone,pair,eyes,rings}=anatomy(r);
    const c=core().panel(-4,2,-4,8,7,10,'B').panel(-2,8,-3,4,5,6,'C')
      .sym(3,0,-3,2,4,3,'2').sym(3,0,2,2,4,4,'2').sym(4,1,1,2,2,3,'4');
    rings(c,0,11,0,6,'C',2);
    c.panel(-1,16,0,2,3,2,'D').dot(0,18,0,'p');
    const h=bone('HEAD',0,9,-3).panel(-4,6,-7,8,6,5,'2');
    eyes(h,7,-7);
    h.panel(-1,10,-12,2,2,7,'C').panel(0,11,-15,1,1,3,'q');
    pair('PISTON',4,6,-3,(b,p,s)=>{
      p(3,4,-6,3,4,5,'2');p(5,3,-9,2,4,6,'C');
      for(let i=0;i<3;i++){
        p(5+i,5+i,-10,2,2,5-i,'D');s(6+i,6+i,-9,1,1,3-i,'p');
      }
    });
  },
  // Porcelain insulators. Squared legs follow the danger frame.
  insulator(r){
    const {core,pair,bone,eyes}=anatomy(r);
    const back=core().panel(-5,4,-2,10,6,8,'2').panel(-4,8,0,8,4,7,'3');
    const h=bone('HEAD',0,7,-3).panel(-5,4,-7,10,6,5,'1').sym(2,2,-8,1,3,2,'k');
    eyes(h,5,-7,2);h.sym(3,8,-7,1,1,1,'p').sym(1,8,-7,1,1,1,'p');
    for(let i=0;i<3;i++)back.panel(-4,10+2*i,0,8,1,6,'k').panel(-2,11+2*i,1,4,1,4,'B');
    pair('LEG',4,6,0,(b,p,s)=>{
      for(let i=0;i<4;i++){
        const z=-6+4*i,x=(i===0||i===3)?8:10;
        p(4,5,z,x-2,2,2,'3');p(x,0,z,2,6,2,'1');p(x,5,z,2,2,2,'C');s(x,1,z,2,1,2,'p');
      }
    });
  },
  // Vine spider. Four splayed root legs on each side grow out of a seed capsule.
  spider(r){
    const {core,pair,bone,eyes}=anatomy(r);
    core().panel(-4,3,-3,8,5,9,'B').panel(-4,6,0,8,4,8,'3')
      .panel(-3,9,1,6,3,6,'4').panel(-2,11,2,4,2,4,'C')
      .sym(3,8,1,2,3,3,'2').sym(4,10,2,2,2,2,'p')
      .panel(-1,12,3,2,4,2,'3').sym(1,14,3,2,1,2,'4');
    const h=bone('HEAD',0,6,-3).panel(-3,3,-6,6,6,4,'2')
      .sym(2,6,-7,2,4,4,'3').sym(1,2,-7,1,3,2,'D');
    eyes(h,4,-6,1);h.sym(3,8,-7,1,1,1,'p');
    pair('LEG',4,6,0,(b,p,s)=>{
      for(let i=0;i<4;i++){
        const dz=i<2?-1:1,z=2*i-3,x=i===0||i===3?5:8;
        p(3,5,z,x-1,1,1,'2');p(x,4,z+(dz<0?-2:0),1,3,3,'3');
        p(x,2,z+dz*2,2,3,1,'C');s(x+1,0,z+dz*2,1,3,1,'B');
        s(x,6,z+dz*2,1,2,1,'p');
      }
    });
  },
  // Exposed spinning bobbin. Fangs under the disk, gold shuttle at the hub.
  spindle(r){
    const {core,pair,bone,eyes,rings}=anatomy(r);
    const c=core().panel(-5,3,-4,10,5,9,'1').panel(-3,6,-2,6,6,7,'2')
      .panel(-3,10,-1,6,5,6,'3').sym(1,1,-5,1,3,2,'k')
      .sym(3,6,-1,2,9,2,'B').panel(-4,13,-2,8,2,3,'C');
    eyes(c,4,-4);c.sym(3,6,-4,1,1,1,'q');
    const spool=bone('SPIN',0,12,-2).panel(-2,10,-4,4,4,3,'k');
    rings(spool,0,12,-4,4,'C',2);rings(spool,0,12,-4,3,'D',1);
    spool.panel(-1,11,-5,2,2,2,'p').box(-4,12,-4,9,1,1,'j')
      .box(0,8,-4,1,9,1,'j').box(0,15,-4,1,2,1,'q');
    pair('LEG',4,6,0,(b,p,s)=>{
      for(const dz of [-1,1]){
        p(4,4,2*dz,3,3,2,'B');p(6,4,2*dz,3,2,2,'C');
        p(8,0,2*dz,1,6,2,'k');s(8,4,2*dz,1,1,2,'p');
        p(4,4,dz>0?3:-5,2,2,3,'3');p(4,2,dz>0?5:-7,2,3,3,'C');
        s(4,0,dz>0?7:-7,1,3,1,'p');
      }
    });
  },
  chiseler(r){
    const {core,bone,pair,spindles,eyes}=anatomy(r);
    const c=core().panel(-5,4,-4,10,6,11,'1');spindles(c,3,3,0);
    const h=bone('HEAD',0,7,-3).panel(-5,4,-8,10,6,6,'2');
    eyes(h,6,-8);
    h.panel(-2,8,-11,4,5,5,'j').panel(-4,10,-12,8,3,3,'k').panel(-3,12,-12,6,1,2,'p');
    pair('LEAF',1,10,-1,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      p(0,8,-2,6,5,10,'3');p(1,12,-1,4,2,8,'B');s(1,13,1,4,1,3,'C');
      s(1,13,1,3,1,1,'0');
    });
  },
  // Meridian beetle. Crescent feelers around a swinging brass needle.
  compassbug(r){
    const {core,bone,pair,eyes}=anatomy(r);
    const c=core().panel(-3,2,-4,6,6,10,'2').panel(-4,4,-5,8,6,4,'B')
      .panel(-3,3,6,6,4,3,'1').sym(3,7,-6,1,5,2,'C')
      .sym(4,11,-6,2,3,2,'D').sym(5,13,-5,1,2,3,'q');
    for(const z of [-3,1,5]) c.sym(2,3,z,4,2,1,'3').sym(5,0,z,1,4,1,'C');
    eyes(c,5,-5);c.sym(2,3,-7,1,2,3,'k');
    bone('SPIN',0,10,-6).panel(-1,9,-8,2,3,3,'B')
      .box(0,6,-8,1,9,1,'D').box(-1,13,-8,3,2,1,'C').dot(0,15,-8,'q')
      .box(0,6,-8,1,3,1,'p');
    pair('LEAF',1,9,-1,(b,p,s)=>{
      p(0,6,-2,4,5,9,'2');p(1,7,6,2,3,5,'3');
      p(2,10,-1,2,2,6,'B');s(1,10,-2,1,1,9,'p');s(1,9,7,1,1,3,'D');
    });
  }
};
