import {anatomy} from './raid-anatomy.mjs';

// Fixed defences, instruments and shells. Most of the detail is on the
// immutable core. The moving parts correspond to a tell or a change of guard.
export const sentinels={
  blizzard(r){
    const {core,bone,pair,rings}=anatomy(r);
    core().panel(-5,4,-5,10,10,10,'2').panel(-6,6,-3,12,6,6,'3')
      .panel(-3,3,-3,6,12,6,'3');
    const disk=bone('SPIN',0,9,-5);
    rings(disk,0,9,-6,4,'k',1);
    disk.face(-2,12,-6,'.qpq. ppqpp pqqqp ppqpp .qpq.');
    pair('ORBIT',5,8,0,(b,p,s)=>{
      b.orient('z',45*b.side);
      p(7,7,-2,3,4,4,'j');s(8,3,-1,1,12,2,'p');s(5,8,-1,7,1,2,'k');
    });
  },
  // The pupil is still. The two lids pull apart so the eye really opens.
  glass(r){
    const {core,bone,pair,rings}=anatomy(r);
    const gem=core().panel(-3,5,-3,6,7,7,'2').panel(-5,6,-2,10,5,5,'1')
      .panel(-4,5,-5,8,7,4,'1').panel(-2,6,-6,5,5,1,'p')
      .panel(0,6,-6,1,5,1,'0').dot(1,9,-6);
    gem.panel(-1,11,-1,2,5,2,'C').panel(-1,2,-1,2,5,2,'C');
    const bezel=bone('SPIN',0,8,-4);
    rings(bezel,0,8,-6,4,'C',1);
    for(const d of [-1,1])bezel.box(d*4,8,-6,1,1,1,'q').box(0,8+d*4,-6,1,1,1,'D');
    pair('HOOD',4,8,0,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      p(4,5,-4,2,7,5,'C');p(6,6,-4,3,5,4,'D');p(8,7,-4,3,3,3,'C');
      p(10,8,-4,2,1,2,'p');p(5,6,-7,1,5,4,'B');
      s(3,6,-7,2,5,1,'D');s(3,8,-7,4,1,1,'2');
    });
  },
  // A low drum of spines rather than the floating eye. Crests hinge upright.
  urchin(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-5,2,-4,10,7,9,'2').panel(-4,1,-3,8,9,6,'B')
      .sym(3,3,-5,3,4,9,'3').sym(2,0,-3,1,3,2,'C')
      .sym(2,7,-3,2,6,2,'C').sym(3,12,-3,1,2,1,'p')
      .panel(-1,8,1,2,7,2,'D').panel(0,14,1,1,2,1,'q');
    bone('SPIN',0,6,-4).panel(-3,3,-6,7,7,2,'1')
      .face(-3,10,-6,'.3CCC3. 3C000C3 C0ppp0C C0qqp0C C0p000C 3C0ppC3 .3CCC3.');
    pair('PISTON',4,6,0,(b,p,s)=>{
      for(const [x,y,z,len] of [[4,3,-3,6],[4,6,-2,7],[3,8,1,5],[4,4,3,5]]){
        p(x,y,z,len,2,2,'C');s(x+len-1,y+1,z,2,1,1,'q');
      }
      p(5,7,-1,2,5,2,'C');s(6,11,-1,1,2,1,'p');
    });
  },
  globe(r){
    const {core,bone,pair,rings}=anatomy(r);
    const c=core().panel(-3,6,-4,6,6,8,'3').panel(-4,5,-3,8,8,6,'2')
      .panel(-2,4,-2,4,10,4,'3').panel(-1,1,-1,2,4,2,'B')
      .panel(-2,0,-2,4,2,4,'p').panel(-1,13,-1,2,5,2,'C')
      .panel(-2,16,-2,4,2,4,'D');
    c.face(-3,11,-4,'k3k33k 30pp03 DDDDDD 3C3CC3');
    const meridian=bone('ORBIT',0,9,0);
    rings(meridian,0,9,0,7,'C',1);
    meridian.panel(-1,15,-1,2,2,2,'k').panel(-1,2,-1,2,2,2,'j');
    pair('ORBIT',3,9,0,(b,p,s)=>{
      b.orient('z',22.5);
      p(3,8,-1,7,1,2,'D');p(8,7,-2,3,3,4,'k');s(9,8,-2,2,1,4,'p');
    });
  },
  caster(r){
    const {core,bone,pair,eyes}=anatomy(r);
    const c=core().panel(-6,3,-5,12,9,10,'B').panel(-4,1,-4,8,3,8,'h')
      .sym(2,0,-3,3,2,5,'1').panel(-5,10,-4,10,3,8,'2');
    eyes(c,7,-5);c.face(-3,7,-5,'h1111h hpppph');
    bone('VISOR',0,12,3).panel(-6,12,-5,12,2,10,'C')
      .panel(-2,14,-2,4,3,4,'h').panel(-1,16,-1,2,2,2,'p');
    pair('VENT',5,9,0,(b,p,s)=>{
      b.orient('z',-22.5*b.side);
      p(5,7,-2,4,3,4,'C');p(8,5,-2,2,7,4,'B');p(6,11,-2,4,2,4,'C');
      p(7,12,-1,2,3,2,'h');s(7,14,-1,2,1,2,'p');
    });
  },
  // Open mouth with a hanging coin in each handle, weighed down to a pointed foot.
  urns(r){
    const {core,bone,pair,eyes}=anatomy(r);
    const c=core().panel(-3,1,-3,6,4,6,'2').panel(-4,3,-4,8,6,8,'B')
      .panel(-5,6,-5,10,5,10,'C').panel(-3,10,-3,6,3,6,'2')
      .panel(-4,0,-4,8,2,8,'C').sym(2,3,-4,1,3,1,'p');
    eyes(c,7,-5);
    bone('VISOR',0,12,3).panel(-4,12,-4,8,2,8,'B')
      .panel(-5,14,-5,10,2,10,'D').box(-4,15,-4,8,1,8,'0').box(-1,15,-1,2,1,2,'p');
    pair('VENT',4,10,0,(b,p,s)=>{
      p(4,10,-1,4,2,2,'C');p(7,7,-1,2,5,2,'B');p(5,6,-1,3,2,2,'D');
      s(7,3,0,1,4,1,'k');p(6,2,-1,3,3,2,'C');s(7,3,-1,1,1,1,'p');
    });
  },
  sarcophagus(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-6,1,-5,12,6,10,'2').panel(-7,5,-6,14,2,12,'B')
      .sym(3,0,-4,2,5,8,'C').face(-4,7,-6,'k0k0k0k0 DDDDDDDD');
    const lid=bone('UPPER',0,9,4).panel(-7,8,-6,14,5,12,'3').panel(-5,12,-4,10,3,8,'C')
      .sym(4,7,-6,1,2,1,'w');
    eyes(lid,9,-6);lid.panel(-1,9,-7,2,6,3,'D').panel(-2,15,-3,4,2,4,'p');
    pair('SCROLL',6,6,1,(b,p,s)=>{
      p(6,4,-1,4,3,4,'B');p(8,2,-3,2,7,3,'C');s(9,4,-3,1,3,1,'p');
    });
  },
  // A clasped folio. The pages close together with the two paper seals trailing.
  echobox(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,1,-4,10,6,9,'2').panel(-5,0,-4,10,2,9,'1')
      .panel(-5,6,-4,10,2,9,'C').panel(-4,3,-5,8,3,2,'k')
      .face(-4,6,-5,'khkhkhkk kkkkkkkk kkhkhhkk').sym(4,3,-5,1,5,2,'C')
      .panel(-1,4,-6,2,5,2,'D').panel(-2,5,-6,4,2,2,'p');
    const lid=bone('UPPER',0,9,3).panel(-5,8,-5,10,5,10,'3')
      .panel(-4,12,-4,8,4,9,'k').panel(-5,15,-4,10,2,9,'1')
      .panel(-2,16,-4,4,1,9,'B').panel(-1,13,-5,2,4,2,'D');
    eyes(lid,9,-5);
    pair('SCROLL',5,10,0,(b,p,s)=>{
      p(4,9,-2,4,2,4,'B');p(6,8,-3,3,4,2,'k');
      p(8,5,-3,2,5,2,'j');s(8,6,-3,2,1,1,'p');p(9,3,-3,2,3,2,'D');
    });
  },
  icicle(r){
    const {core,bone,eyes,pair}=anatomy(r);
    core().panel(-6,0,-5,12,4,12,'2').panel(-5,2,-4,10,5,10,'3');
    const f=bone('HEAD',0,5,-3).panel(-4,3,-7,8,5,5,'1').sym(2,7,-6,2,3,2,'3');
    eyes(f,5,-7);
    const shell=bone('VISOR',0,9,2);
    for(let i=0;i<5;i++)shell.panel(-6+i,5+i*3,-3+i,12-i*2,4,10-i*2,i%2?'k':'3');
    shell.panel(-1,16,2,2,4,2,'p');
    pair('TENDRIL',4,4,-2,(b,p,s)=>{
      b.orient('x',-22.5);
      p(4,2,-6,3,4,5,'3');p(6,4,-7,2,5,2,'C');s(6,8,-7,2,1,2,'q');
    });
  },
  // An asymmetric coal seam under a hot iron cap.
  coke(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-4,0,-6,8,4,15,'1').panel(-3,2,-4,6,5,10,'2')
      .panel(-2,1,7,4,2,5,'1').sym(3,1,-5,2,2,11,'B');
    const h=bone('HEAD',0,5,-3).panel(-4,2,-9,8,5,6,'1').sym(2,3,-10,1,2,2,'B');
    eyes(h,4,-9);
    const shell=bone('VISOR',0,8,2).panel(-6,5,-3,11,7,11,'1').panel(-4,11,-2,8,2,9,'2')
      .panel(-5,7,-4,6,5,2,'h').panel(-3,11,0,4,4,4,'1').panel(2,9,1,4,3,4,'h')
      .face(-5,12,-4,'h0p011 1p0011 1p111p 00ppp1 p1100p');
    shell.panel(-2,13,-1,2,4,2,'B').panel(2,12,2,2,3,2,'C').box(-2,16,-1,1,1,1,'p');
    pair('TENDRIL',3,5,-6,(b,p,s)=>{
      p(3,4,-8,2,2,3,'2');p(4,5,-7,1,4,2,'h');p(4,8,-7,2,2,2,'C');s(4,9,-7,2,1,1,'p');
    });
  },
  // A black fan-shell, two pearly claws, and upright coral on its ridges.
  sheller(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,1,-4,10,5,8,'1').sym(2,0,-3,2,3,6,'C')
      .sym(4,1,-2,3,2,6,'3').panel(-4,4,-3,8,5,7,'2');
    const h=bone('HEAD',0,5,-3).panel(-3,3,-7,6,5,6,'2');
    eyes(h,4,-7,1);
    const shell=bone('VISOR',0,8,2).panel(-5,5,-2,10,6,8,'1')
      .panel(-4,9,-2,8,4,6,'2').panel(-3,12,-1,6,3,4,'3')
      .panel(-1,14,0,2,3,2,'D').sym(4,7,-1,4,3,5,'B')
      .sym(5,9,0,2,4,3,'C').sym(6,12,1,1,3,2,'p');
    for(const x of [-3,0,3]) shell.box(x,8,-2,1,5,1,'p');
    pair('PINCER',4,4,-2,(b,p,s)=>{
      b.orient('x',22.5);
      p(4,2,-6,3,4,5,'3');p(5,2,-10,4,5,5,'C');p(4,5,-11,2,4,3,'D');
      p(7,5,-12,2,3,4,'k');s(6,4,-10,1,2,1,'p');
    });
  }
};
