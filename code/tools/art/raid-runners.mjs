import {anatomy} from './raid-anatomy.mjs';

// Bodies with a grounded gait. A tail, lure or jaw is the fifth hinge where
// the action needs it; the tusks deliberately move as one with the lowered head.
export const runners={
  // Stocky otter with a block of ice strapped to its back.
  cub(r){
    const {core,bone,paws,eyes,tail}=anatomy(r);
    core().panel(-5,3,-3,10,8,9,'3').panel(-3,3,-4,6,4,9,'k')
      .sym(2,0,1,4,5,5,'2').sym(3,0,-1,3,2,5,'B').panel(-4,10,-1,8,4,6,'k')
      .panel(-3,14,0,6,1,4,'w').sym(1,13,-1,1,2,6,'p');
    const h=bone('HEAD',0,9,-2).panel(-5,6,-8,10,8,6,'3').panel(-3,6,-9,6,3,3,'k')
      .panel(-1,8,-9,2,1,2,'0').sym(3,13,-6,2,2,2,'k').sym(1,6,-9,1,2,1,'w');
    eyes(h,9,-8);paws(4,5,-3,'3','B');tail(6,4,'2','j',5);
  },
  // Sea stoat. Sits upright on a ring float that extends past the shoulders.
  sealion(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-3,3,-3,6,10,7,'2').panel(-2,5,-4,4,6,3,'k')
      .panel(-5,3,-6,10,3,11,'B').sym(5,3,-4,3,3,7,'C')
      .sym(2,3,-6,2,3,11,'k').sym(5,3,-2,3,3,2,'k')
      .panel(-3,1,2,6,3,6,'2').sym(0,0,6,4,2,4,'1');
    const h=bone('HEAD',0,12,-2).panel(-4,9,-6,8,6,6,'3')
      .panel(-2,9,-7,4,3,2,'k').panel(-1,11,-8,2,1,1,'0')
      .sym(1,8,-8,1,2,1,'w').sym(2,10,-7,4,1,1,'k');
    eyes(h,11,-6);
    pair('LEG',3,7,0,(b,p,s)=>{
      p(3,6,-2,2,3,4,'3');p(4,2,-6,2,5,4,'2');s(4,2,-6,1,2,1,'p');
    });
    bone('LURE',0,14,-2).panel(-1,14,-3,2,3,2,'h').panel(-2,16,-4,4,3,4,'p')
      .panel(-1,17,-4,2,1,4,'q');
  },
  // Sphinx resting on folded back legs. The paired flukes also act as its crown.
  sandman(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-4,2,-3,8,7,10,'C').sym(2,0,2,4,6,6,'B')
      .panel(-4,5,-5,8,6,6,'2').panel(-5,7,-5,10,2,6,'D')
      .panel(-3,1,-4,6,3,8,'1');
    const h=bone('HEAD',0,10,-3).panel(-4,8,-8,8,7,6,'2').panel(-3,8,-9,6,3,2,'C')
      .panel(-1,10,-10,2,1,2,'B').panel(-6,14,-8,12,2,6,'C')
      .sym(4,8,-7,2,7,5,'B').sym(5,6,-6,2,3,4,'C')
      .sym(4,15,-6,2,3,2,'D').panel(-1,15,-8,2,3,2,'p');
    eyes(h,11,-8);
    for(const y of [9,11,13]) h.sym(4,y,-7,2,1,2,'2');
    pair('LEG',3,5,-3,(b,p,s)=>{
      p(2,1,-6,3,6,5,'C');p(2,0,-10,3,3,7,'B');s(2,1,-10,3,1,1,'D');p(2,3,-7,3,1,2,'D');
    });
    bone('TAIL',0,4,6).panel(-1,3,5,2,2,6,'2').panel(-1,4,9,2,6,2,'3')
      .panel(-2,9,8,4,3,3,'C').panel(-1,11,9,2,2,2,'p');
  },
  // Two long scoops with a clean gap. Split crystal points, broad plated forehead.
  quartz(r){
    const {core,bone,paws,eyes}=anatomy(r);
    core().panel(-5,2,-3,10,8,11,'2').panel(-6,6,0,12,5,6,'B')
      .sym(2,0,3,3,4,4,'1').sym(2,0,3,3,1,4,'D')
      .sym(2,10,1,3,4,4,'k').panel(-1,10,1,2,6,3,'p').box(-1,15,1,1,2,1,'q');
    const h=bone('HEAD',0,8,-3).panel(-5,4,-9,10,8,7,'C')
      .panel(-3,4,-11,6,4,5,'B').sym(1,5,-11,1,2,1,'0')
      .panel(-1,8,-10,2,5,2,'k').panel(-2,11,-7,4,2,4,'k')
      .sym(4,5,-12,3,3,7,'k').sym(5,6,-13,2,5,3,'w')
      .sym(6,10,-14,1,4,2,'p').sym(6,13,-15,1,1,2,'q');
    eyes(h,8,-9);
    paws(4,5,-2,'3','h');
  },
  // Parade lion. Wide eyebrows and a lower jaw that swings separately.
  masker(r){
    const {core,bone,paws}=anatomy(r);
    core().panel(-5,3,-3,10,7,10,'3').sym(2,0,2,3,5,5,'2')
      .sym(2,0,1,3,2,3,'C').panel(-5,8,4,10,4,4,'D')
      .sym(4,4,0,2,1,7,'D').sym(4,7,0,2,1,7,'B');
    bone('HEAD',0,10,-3).panel(-6,6,-7,12,10,6,'C').sym(4,12,-9,3,4,4,'k')
      .face(-6,15,-8,'DkkDDCCDDkkD 0pp0BCCB0pp0 0qq0CCCC0qq0 1111DDDD1111 kkkkkkkkkkkk')
      .panel(-4,8,-10,8,3,4,'B').panel(-2,10,-11,4,2,3,'0')
      .sym(1,7,-10,1,2,2,'w').panel(-1,15,-7,2,3,3,'D');
    paws(4,5,-3,'3','B');
    bone('JAW',0,6,-5).panel(-5,3,-10,10,3,6,'C').sym(3,5,-10,1,2,1,'w')
      .panel(-2,5,-11,4,1,2,'p');
  },
  // Bell cat with an upright hooked tail and an openwork bell at its collar.
  charm(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-3,3,-2,6,6,9,'2').panel(-3,6,-4,6,5,5,'3')
      .sym(1,0,3,2,5,3,'1').sym(1,0,2,2,1,4,'k')
      .panel(-3,6,-6,6,2,4,'C').panel(-2,3,-7,4,3,3,'D')
      .face(-2,6,-7,'DBBD D00D DD0D').dot(0,2,-6,'p');
    const h=bone('HEAD',0,11,-3).panel(-4,8,-7,8,6,5,'C')
      .sym(2,13,-6,2,3,3,'3').sym(3,16,-5,1,2,2,'p').sym(2,14,-6,1,1,1,'k')
      .panel(-2,8,-8,4,2,2,'k').sym(3,9,-8,3,1,1,'w').dot(0,9,-8,'0');
    eyes(h,10,-7);
    pair('LEG',2,5,-2,(b,p,s)=>{
      p(2,0,-4,2,6,3,'2');p(2,0,-5,2,2,3,'k');s(2,2,-4,2,1,3,'D');
    });
    bone('TAIL',0,5,6).panel(-1,4,5,2,3,5,'B').panel(0,6,8,2,7,2,'3')
      .panel(0,12,8,5,2,2,'D').panel(3,10,8,2,2,2,'p');
  },
  // Long striped badger. Keep the wax candle visible over the head from the front.
  wax(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-4,2,-3,8,6,12,'2').panel(-3,3,8,6,4,4,'1')
      .panel(-2,5,10,4,3,3,'j').sym(2,0,4,3,4,3,'1')
      .panel(-4,7,-1,8,2,7,'C').panel(-2,9,0,4,3,5,'D').sym(2,6,1,1,4,1,'k');
    bone('HEAD',0,6,-3).panel(-5,3,-8,10,6,6,'3').panel(-3,3,-10,6,3,3,'j')
      .face(-5,9,-8,'33BBkkBB33 1000kk0001 0pq0kk0qp0 1000kk0001')
      .panel(-1,4,-11,2,2,2,'0').sym(3,8,-5,2,2,2,'1');
    pair('LEG',3,4,-2,(b,p,s)=>{
      p(3,1,-4,2,4,3,'2');p(3,0,-5,2,2,3,'B');s(3,0,-5,2,1,1,'D');
    });
    bone('VENT',0,11,2).panel(-2,10,0,4,6,4,'k').panel(-1,15,1,2,2,2,'0')
      .panel(-1,16,1,2,3,2,'p').box(0,18,1,1,2,1,'q');
  },
  // Caterpillar tucked under three strips of torn parchment. No quadruped snout.
  bookworm(r){
    const {core,bone,pair}=anatomy(r);
    const c=core().panel(-3,3,-4,6,5,11,'2');
    for(let i=0;i<3;i++){
      const y=i===1?5:3;
      c.panel(-4,y,-2+3*i,8,6,3,'B').panel(-4,y+5,-2+3*i,8,2,2,'k')
        .sym(3,y+1,-2+3*i,2,5,2,'k').sym(4,y+2,-2+3*i,1,1,2,'h');
    }
    bone('HEAD',0,6,-3).panel(-4,3,-8,8,7,5,'3').sym(2,2,-10,2,3,4,'D')
      .face(-4,10,-8,'21BBBB12 00000000 0p0pp0p0 00000000 1k1111k1')
      .sym(2,9,-7,1,4,1,'C').sym(3,12,-7,1,2,1,'p');
    pair('LEG',3,4,0,(b,p)=>{
      for(const z of [-4,0,4]){p(2,1,z,3,3,2,'1');p(4,0,z,2,2,2,'C');}
    });
    bone('TAIL',0,4,6).panel(-3,3,6,6,5,4,'B').panel(-2,2,9,4,4,3,'C')
      .sym(1,0,7,2,3,2,'1').sym(1,4,11,1,4,2,'p');
  }
};
