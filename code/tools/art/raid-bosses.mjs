import {anatomy} from './raid-anatomy.mjs';

// Twenty-four authored assemblies. Pivots live at pins, jaws, wing roots or hoops.
// Secondary motion can therefore fold the silhouette without stretching the texture.
export const bosses={
  foreman(r){
    const {core,bone,pair,axles,exhaust}=anatomy(r);
    const c=core().panel(-6,4,-5,12,9,11,'3').panel(-5,9,-3,10,6,9,'C')
      .panel(-6,14,-4,12,2,10,'1').sym(3,11,-4,1,3,1,'D');
    exhaust(c,-3,15,3);
    c.panel(2,16,0,3,2,3,'B').box(3,17,1,1,2,1,'p');
    axles(6);
    bone('HEAD',0,10,-4).panel(-6,6,-7,12,8,4,'C')
      .face(-5,13,-7,'1110000111 1pqq00qqp1 1222222221 10hjhhjh01 10hjhhjh01 1111111111')
      .sym(5,11,-8,2,1,2,'4');
    bone('RAM',0,5,-5).orient('x',22.5,0,3,-8).panel(-7,2,-9,14,4,4,'h')
      .box(-6,3,-9,12,2,1,(i,j)=>(i+j)%4<2?'D':'0')
      .sym(5,2,-10,2,2,2,'2').panel(-2,0,-8,4,3,2,'A');
    pair('PISTON',6,9,-2,(b,p,s)=>{
      p(6,7,-4,3,5,7,'C');p(6,8,-8,3,3,5,'j');p(5,6,-10,5,6,3,'2');s(6,8,-10,3,2,1,'p');
    });
  },
  gantry(r){
    const {core,bone,claws,spindles,eyes}=anatomy(r);
    const c=core().panel(-7,5,-5,14,6,11,'2').panel(-6,10,-4,12,3,9,'C')
        .sym(5,10,0,2,7,3,'B').panel(-7,16,-1,14,2,5,'C');
    spindles(c,3,5,0);
    const head=bone('HEAD',0,9,-3).panel(-5,7,-7,10,5,4,'3').sym(2,10,-6,2,4,2,'1');
    eyes(head,11,-7,2);
    head.face(-3,10,-7,'0h0h0h 101010');
    claws();
    const crane=bone('WINCH',0,17,1).panel(-2,16,-10,4,3,13,'C').sym(1,16,-11,2,3,3,'1')
      .box(-2,17,-10,4,1,12,(i,j,k)=>k%4<2?'D':'0');
    crane.panel(-1,11,-11,2,6,2,'j').box(-1,11,-12,2,2,1,'p');
    bone('HOOK',0,11,-10).panel(-2,9,-12,4,2,3,'B').panel(0,5,-11,2,5,2,'j')
      .panel(-3,4,-11,5,2,2,'k').panel(-3,5,-11,1,2,2,'k');
  },
  dynamo(r){
    const {core,bone,pair,rings}=anatomy(r);
    core().panel(-5,4,-5,10,10,10,'2').panel(-4,3,-4,8,12,8,'3')
      .panel(-6,6,-4,12,6,8,'h').panel(-4,5,-6,8,8,12,'1');
    const rotor=bone('SPIN',0,9,-5).panel(-3,6,-7,6,6,2,'2');
    rings(rotor,0,9,-8,4,'D',1);
    rotor.orient('z',22.5,0,9,-8);
    rotor.face(-2,12,-8,'..p.. .pqp. pqqqp .pqp. ..p..');
    pair('MAGNET',6,9,0,(b,p,s,sign)=>{
      const pole=sign===1?'C':'p';
      p(8,4,-3,3,10,6,'3');p(5,14,-3,6,3,6,pole);p(5,1,-3,6,3,6,pole);
      p(3,1,-3,2,3,6,'k');p(3,14,-3,2,3,6,'k');
      s(8,9,-3,3,1,1,pole);if(sign===1)s(9,8,-3,1,3,1,pole);
    });
    const halo=bone('ORBIT',0,9,0);
    halo.sym(11,8,-2,3,3,4,'B').sym(12,9,-2,2,1,4,'q')
      .panel(-2,8,10,4,3,3,'j').box(-1,9,10,2,1,3,'p');
  },
  admiral(r){
    const {core,bone,fin,flippers,eyes}=anatomy(r);
    core().panel(-6,4,-4,12,9,11,'3').panel(-5,3,-4,10,3,10,'k')
      .panel(-4,12,-3,8,3,8,'2').panel(-1,14,2,2,4,4,'3').sym(5,8,-2,1,1,7,'p');
    const h=bone('HEAD',0,9,-3).panel(-6,5,-8,12,8,6,'2').panel(-4,5,-9,8,3,3,'k')
      .panel(-5,12,-7,10,3,4,'1').panel(-6,14,-8,12,1,5,'D')
      .panel(-3,15,-7,6,2,3,'1').face(-2,17,-7,'1qq1 pDDp');
    eyes(h,8,-8,3);
    bone('HORN',0,9,-7).panel(-1,8,-14,2,2,7,'k').panel(-1,9,-16,1,1,3,'w')
      .box(-1,8,-14,2,2,6,(i,j,k)=>(i+j+k)%3===0?'C':'.');
    fin(8,6);flippers(5,7,-3,'3');
  },
  iceclaw(r){
    const {core,bone,spindles,eyes,claws}=anatomy(r);
    const c=core().panel(-7,5,-5,14,7,11,'3').panel(-5,10,-3,10,4,9,'j')
      .sym(4,11,0,2,4,4,'k');
    for(const side of [-1,1]){
      const shard=c.tilt('z',-22.5*side,5*side,14,2,1/16);
      shard.panel(side>0?4:-6,13,1,2,6,2,'k').panel(side>0?5:-6,18,1,1,2,1,'w');
    }
    spindles(c,3,5,0);claws(5,8,-2,true);
    const face=bone('HEAD',0,9,-4).panel(-5,6,-7,10,6,4,'1').sym(3,5,-8,2,4,2,'k');
    eyes(face,8,-7);
    bone('VISOR',0,12,-3).panel(-5,11,-8,10,3,6,'k').sym(3,10,-9,2,3,3,'3')
      .panel(-2,12,-7,4,4,3,'p').panel(-1,15,-6,2,3,2,'q');
  },
  aurora(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,5,-6,10,6,13,'2').panel(-4,4,-6,8,2,12,'k')
      .panel(-3,10,-2,6,2,8,'3').panel(-1,11,0,2,3,5,'p').panel(-1,13,2,2,3,3,'D');
    const head=bone('HEAD',0,8,-4).panel(-6,6,-8,12,4,5,'3').sym(4,6,-11,2,3,5,'j')
        .sym(5,7,-12,1,3,3,'k').face(-3,8,-8,'p0pp0p 1kkkk1');
    eyes(head,8,-8,3);
    // One swept foil, striped leading edge and a lit tip. The hinge still beats at the shoulder.
    pair('SAIL',4,8,-3,(b,p,s,side)=>{
      b.orient('z',22.5*side);
      p(4,7,-6,5,2,12,'3');p(9,7,-5,4,2,9,'3');p(13,7,-3,3,2,6,'3');
      p(16,7,-1,2,2,3,'D');
      for(const [x,z,w,span] of [[4,-6,5,12],[9,-5,4,9],[13,-3,3,6],[16,-1,2,3]]){
        s(x,8,z,w,1,1,'k');s(x,7,z+1,w,2,1,'p');s(x,7,z+span-1,w,2,1,'C');
      }
      s(7,8,-3,2,1,6,'2');s(10,8,-2,1,1,4,'D');s(17,8,-1,1,2,2,'q');
    });
    bone('TAIL',0,7,5).panel(-1,6,6,2,2,10,'j').panel(0,7,15,1,1,4,'q').sym(1,6,12,2,1,4,'p');
  },
  smith(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-6,0,-6,12,3,12,'2').panel(-5,3,-5,10,8,10,'h')
      .panel(-7,10,-5,14,3,10,'B').sym(4,11,1,2,7,3,'3').panel(-6,17,0,12,2,5,'2')
      .face(-4,10,-5,'1pqqqqp1 00000000 0CC00CC0 0qqqqqq0 0pCpCCp0 00000000')
      .sym(4,3,-6,2,7,2,'1').panel(-3,2,-8,6,2,4,'B');
    bone('PRESS',0,15,0).panel(-2,13,-6,4,4,9,'j').panel(-5,10,-8,10,4,7,'2')
      .sym(3,10,-8,1,4,7,'C').face(-2,14,-8,'0pp0 pqqp 0pp0').box(-5,10,-8,10,1,1,'D');
    pair('HAMMER',5,10,0,(b,p,s,side)=>{
      b.orient('y',-22.5*side,side*7,9,-2);
      p(6,7,-3,3,5,6,'2');p(7,8,-8,2,2,6,'C');p(6,6,-10,5,6,4,'h');s(6,6,-10,5,1,4,'p');
      s(7,8,-10,3,2,1,'1');
    });
    bone('VENT',0,13,2).sym(2,12,3,3,5,4,'B').sym(2,16,3,3,1,4,'C').sym(3,17,4,1,1,2,'p');
  },
  crucible(r){
    const {core,bone,paws,eyes}=anatomy(r);
    core().panel(-5,3,-5,10,7,12,'2').panel(-6,7,-3,12,5,9,'B')
      .panel(-7,11,-4,14,2,11,'h').box(-6,12,-3,12,1,9,(i,j,k)=>(i+3*k)%7<2?'q':'C')
      .sym(5,6,0,1,3,3,'p').sym(6,10,0,1,2,1,'p');
    const h=bone('HEAD',0,6,-4).panel(-6,4,-9,12,5,6,'3').sym(4,8,-8,2,2,3,'2')
      .face(-4,7,-9,'00100100 CpqppqpC').sym(5,8,-6,2,3,1,'p');
    eyes(h,7,-9,3);
    paws(5,5,-3,'B','C');paws(5,5,4,'B','C',true);
    const tail=bone('TAIL',0,6,5).panel(-2,4,5,4,4,5,'3');
    tail.tilt('x',45,0,6,8,1/16).panel(-2,5,6,4,8,4,'B').sym(1,7,7,1,3,1,'C');
    tail.tilt('x',-22.5,0,10,12).panel(-1,9,11,2,6,2,'p').panel(0,14,11,1,3,1,'q');
  },
  bellows(r){
    const {core,bone,paws,eyes,exhaust}=anatomy(r);
    const c=core().panel(-6,4,-4,12,9,10,'2').panel(-5,12,-4,10,3,10,'B');
    for(let z=-3;z<=5;z+=2)c.sym(5,6,z,2,6,1,'C');
    exhaust(c,0,14,3);
    const skull=bone('HEAD',0,10,-2).panel(-6,6,-7,12,8,6,'3').sym(4,13,-4,3,3,3,'B')
      .sym(4,5,-8,2,4,3,'k');
    const tusks=skull.tilt('x',-22.5,0,6,-8,1/16);
    tusks.sym(4,5,-10,2,6,2,'k').sym(5,10,-10,1,3,2,'w');
    eyes(skull,10,-7,3);
    bone('BELLOWS',0,8,-5).panel(-4,5,-10,8,6,4,'C')
      .face(-4,11,-10,'hjjjjjjh j000000j j0pqqp0j j0pqqp0j j000000j hjjjjjjh');
    paws(5,6,-4,'2','B');paws(5,6,4,'2','B',true);
  },
  warden(r){
    const {core,bone,paws,eyes}=anatomy(r);
    const c=core().panel(-5,6,-5,10,8,12,'B').panel(-6,10,-3,12,4,9,'3')
      .sym(4,7,-3,2,4,3,'2').panel(-3,13,-1,6,3,6,'3');
    for(let i=-2;i<=2;i+=4)c.box(i,16,2,1,2,1,'p').panel(i-1,17,1,3,1,3,'D');
    const head=bone('HEAD',0,12,-4).panel(-4,9,-8,8,7,6,'B').panel(-3,8,-10,6,4,3,'c')
      .panel(-2,10,-11,4,2,1,'1').sym(4,14,-5,3,2,2,'3')
      .face(-2,16,-8,'1pp1 1qq1 1pp1 1DD1').sym(2,8,-8,1,3,1,'k');
    eyes(head,11,-8,2);
    const antlers=bone('CROWN',0,15,-4);
    for(const side of [-1,1]){
      const beam=antlers.tilt('z',-45*side,side*3,15,-4,-1/32);
      const x=side>0?2:-4;
      beam.panel(x,14,-5,2,10,2,'C').panel(x,22,-5,2,3,2,'D');
      beam.box(x,24,-5,2,1,1,'p');
      // Forks grow back toward the vertical, rather than following the main sweep.
      const tx=side>0?5:-6, tip=side>0?8:-9;
      antlers.panel(tx,17,-5,1,5,2,'D').box(tx,21,-5,1,2,1,'p')
        .panel(tip,20,-5,1,4,2,'D').box(tip,23,-5,1,1,1,'p');
      antlers.tilt('z',-22.5*side,side*7,19,-4,1/32)
        .panel(side>0?6:-12,18,-5,6,2,2,'C').box(side>0?11:-12,19,-5,1,1,1,'p');
    }
    paws(4,8,-3,'B','A');paws(4,8,4,'B','A',true);
  },
  pollen(r){
    const {core,bone,pair,eyes,antenna}=anatomy(r);
    core().panel(-3,5,-4,6,7,10,'1').panel(-4,7,-2,8,6,6,'k')
      .panel(-2,4,4,4,5,5,'3').panel(-1,4,8,2,3,3,'p').sym(2,5,-3,2,3,1,'h');
    const head=bone('HEAD',0,10,-2).panel(-4,7,-6,8,6,5,'2').panel(-3,6,-6,6,2,4,'k');
    eyes(head,9,-6);antenna(head,13,-4);
    pair('WING',3,11,-1,(b,p,s,side)=>{
      b.orient('y',-side*22.5);
      p(3,10,-1,5,5,2,'3');p(6,12,-1,7,7,2,'3');p(10,13,-1,5,6,2,'1');
      p(8,17,-1,5,4,2,'3');p(12,18,-1,2,2,2,'C');
      p(8,13,-1,5,5,2,'B');s(9,14,-1,3,3,2,'p');s(10,15,-1,1,1,2,'1');
      for(let i=0;i<3;i++)s(5+i*3,11+i,-1,1,1,2,'q');
      p(7,18,-1,5,2,2,'D');s(13,14,-1,1,4,2,'C');s(5,13,-1,2,2,2,'D');
    });
    pair('RIBBON',3,9,2,(b,p,s,side)=>{
      b.orient('z',side*22.5);
      p(3,6,1,7,5,3,'3');p(6,4,2,6,5,2,'C');p(9,2,2,2,3,2,'D');
      p(10,1,3,2,2,2,'p');s(6,7,1,2,2,3,'q');
    });
  },
  snap(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-5,0,-4,10,3,9,'1').panel(-3,1,-2,6,8,6,'3')
      .sym(3,1,1,4,4,3,'3').sym(6,1,2,3,1,3,'p').panel(-4,6,1,8,7,4,'1');
    bone('UPPER',0,11,2).panel(-6,11,-7,12,5,11,'B').panel(-5,15,-5,10,3,8,'C')
      .sym(4,14,-2,3,2,4,'3').sym(2,17,-2,2,2,2,'p')
      .face(-4,16,-7,'1pp11pp1 1qq11qq1 10011001')
      .sym(1,9,-7,1,2,1,'w').sym(4,8,-6,2,3,1,'k');
    bone('JAW',0,8,2).panel(-6,4,-7,12,4,11,'B').panel(-5,7,-7,10,1,9,'a')
      .sym(2,8,-7,1,2,1,'k').sym(5,8,-4,1,2,1,'k');
    bone('TONGUE',0,8,-1).panel(-2,7,-8,4,1,8,'C').panel(-1,7,-10,2,1,3,'p');
    pair('PETAL',5,9,1,(b,p,s,side)=>{
      b.orient('z',-side*22.5,side*6,7,0);
      p(5,6,-2,3,8,6,'3');p(7,9,0,3,6,4,'3');p(9,11,1,2,5,2,'4');
      s(6,8,-2,1,5,1,'p');
    });
  },
  pharaoh(r){
    const {core,bone,pair,eyes,tail}=anatomy(r);
    core().panel(-6,0,-4,12,4,11,'3').panel(-7,3,-3,14,3,8,'2')
      .panel(-4,5,-3,8,9,7,'3').panel(-3,5,-4,6,9,2,'C')
      .face(-3,12,-4,'ABBBBA CCCCCC AAAAAA DDDDDD AAAAAA DDDDDD');
    const face=bone('HEAD',0,13,-1).panel(-5,11,-7,10,6,7,'2')
      .panel(-4,10,-8,8,3,4,'C').sym(2,8,-8,1,3,1,'w')
      .panel(-5,16,-6,10,2,6,'C').panel(-2,17,-6,4,3,3,'D').panel(-1,18,-7,2,2,2,'p');
    eyes(face,13,-7);
    pair('HOOD',4,11,1,(b,p,s,side)=>{
      b.orient('z',side*22.5,side*5,14,0);
      p(4,6,-2,5,11,4,'C');p(8,10,-1,3,6,3,'C');p(5,16,-1,4,3,3,'D');
      for(let i=0;i<3;i++)s(4,8+3*i,-2,5,1,1,'2');
      s(7,12,-3,2,2,2,'p');
    });
    tail(4,5,'3','D',4);
  },
  stinger(r){
    const {core,bone,claws,eyes,spindles}=anatomy(r);
    const c=core().panel(-5,3,-4,10,6,11,'2').panel(-4,8,-3,8,3,10,'B');
    spindles(c,4,4,0);
    for(let i=0;i<3;i++)c.panel(-4,9,-2+3*i,8,2,1,'C');
    const head=bone('HEAD',0,6,-3).panel(-5,4,-8,10,5,6,'2').sym(2,3,-9,2,3,2,'C');
    eyes(head,6,-8);
    claws(5,6,-2);
    // Arc from the last abdominal plate to the venom sac. Keep the lit needle clear of the eyes.
    const spine=bone('STING',0,7,5);
    spine.tilt('x',45,0,7,5,1/32).panel(-2,6,3,4,7,4,'B').sym(1,8,4,1,2,1,'p');
    spine.panel(-2,10,7,4,5,4,'C').sym(1,12,8,1,1,1,'p');
    spine.tilt('x',-45,0,14,9,-1/32).panel(-2,13,7,4,8,4,'B').sym(1,16,8,1,2,1,'p');
    spine.panel(-2,17,-2,4,4,7,'C').sym(1,18,0,1,1,1,'p');
    spine.tilt('x',-22.5,0,19,-1,1/32).panel(-2,17,-8,4,4,8,'B').sym(1,18,-5,1,1,1,'p');
    spine.panel(-2,15,-9,4,4,4,'1');
    spine.tilt('x',22.5,0,16,-8).panel(-1,11,-9,2,6,2,'p').box(-1,10,-9,2,2,1,'q');
  },
  solstice(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,3,-5,10,10,11,'2').panel(-4,10,-4,8,5,9,'C').panel(-7,6,-3,14,4,6,'h');
    const h=bone('HEAD',0,8,-4).panel(-5,4,-8,10,8,5,'3').sym(3,4,-10,2,3,3,'D')
      .panel(-1,10,-9,2,6,2,'B').panel(-3,15,-9,6,2,2,'D');
    eyes(h,7,-8);
    pair('WHEEL',6,8,0,(b,p,s)=>{
      p(5,2,-5,3,12,10,'B');p(5,0,-3,3,16,6,'C');p(5,5,-8,3,6,16,'C');
      p(5,3,-7,3,10,14,'C');p(5,1,-5,3,14,10,'C');
      p(8,3,-3,1,10,6,'1');p(8,5,-5,1,6,10,'1');
      s(8,7,-5,1,2,10,'D');s(8,3,-1,1,10,2,'D');p(8,6,-2,2,4,4,'p');
    });
    bone('RAM',0,4,-6).orient('x',-22.5,0,2,-9).panel(-4,2,-9,8,3,4,'1').sym(2,1,-11,2,3,4,'C');
  },
  regent(r){
    const {core,bone,pair,eyes,rings}=anatomy(r);
    core().panel(-6,1,-6,12,5,12,'3').panel(-5,0,-5,10,2,13,'2')
      .panel(-5,5,-2,10,9,8,'C').sym(4,4,0,3,8,5,'B');
    const h=bone('HEAD',0,6,-3).panel(-5,3,-8,10,6,5,'2')
      .sym(2,7,-7,2,5,2,'3').sym(2,10,-8,3,3,3,'1').face(-2,7,-8,'k00k 1pp1');
    eyes(h,10,-8);
    const shell=bone('SPIN',0,12,2);
    rings(shell,0,12,-3,6,'D',7);
    shell.panel(-4,8,-3,9,9,8,'C').face(-4,17,-4,'..DDDDD.. .D11111D. D1ppppp1D D1p111p1D D1p1q1p1D D1p1ppp1D D1p11111D .DpppppD. ..DDDDD..');
    pair('TENDRIL',5,5,-3,(b,p,s,side)=>{
      b.orient('z',-side*22.5,side*7,5,-3);
      p(4,3,-5,5,3,4,'3');p(7,4,-6,3,5,3,'3');p(8,7,-7,2,4,2,'C');s(8,10,-7,2,1,2,'q');
    });
    bone('CROWN',0,16,1).panel(-3,17,-1,6,2,4,'C').sym(2,19,-1,1,2,1,'D')
      .panel(-1,18,-2,2,4,2,'p');
  },
  angler(r){
    const {core,bone,flippers,eyes,fin,lamp}=anatomy(r);
    core().panel(-6,4,-3,12,10,10,'1').panel(-4,6,5,8,7,5,'3').sym(5,6,-1,1,5,6,'3');
    const head=bone('UPPER',0,10,0).panel(-7,9,-7,14,5,8,'2').panel(-5,13,-5,10,2,5,'3')
      .sym(3,7,-8,2,3,2,'k').sym(1,8,-7,1,2,1,'w').panel(-6,5,-4,12,5,3,'0');
    eyes(head,11,-7,4);
    bone('JAW',0,5,-1).panel(-6,2,-8,12,4,9,'3').panel(-4,5,-8,8,1,6,'A')
      .sym(2,6,-8,1,2,1,'k').sym(5,6,-8,1,3,1,'k');
    flippers(5,7,-2,'C');fin(9,8);
    const lure=bone('LURE',0,14,-1);
    lure.tilt('x',-22.5,0,14,-1).panel(-1,13,-2,2,7,2,'4');
    lure.tilt('x',22.5,0,19,-3,1/32).panel(-1,18,-8,2,2,6,'4');
    lure.tilt('x',-45,0,21,-7).box(-1,20,-12,2,1,6,'D');
    lamp(lure,0,15,-11);
  },
  turtle(r){
    const {core,bone,paws,eyes}=anatomy(r);
    core().panel(-7,4,-6,14,8,13,'1').panel(-8,6,-7,16,4,15,'3').panel(-5,10,-5,10,4,11,'3')
      .sym(7,7,-5,1,1,12,'D').sym(3,9,-7,2,2,2,'C');
    const h=bone('HEAD',0,7,-5).panel(-4,4,-11,8,6,7,'3').panel(-3,3,-11,6,2,4,'k')
      .face(-2,7,-11,'1021 2222 0kk0');
    eyes(h,7,-11);
    const crown=bone('CROWN',0,13,0).panel(-5,13,-4,10,3,9,'j')
      .sym(3,14,-4,3,4,4,'B').sym(3,17,-4,3,1,4,'C').panel(-2,14,0,4,6,4,'k')
      .panel(-2,19,0,4,2,4,'C').sym(4,15,-4,1,2,1,'p').panel(-1,16,-1,2,2,2,'p');
    for(const side of [-1,1]){
      const branch=crown.tilt('z',-side*22.5,side*4,15,3);
      const x=side>0?4:-5;
      branch.panel(x,14,3,1,7,1,'p').panel(x-2,17,3,5,1,1,'C')
        .panel(x-2,17,3,1,2,1,'p').panel(x+2,17,3,1,3,1,'p');
    }
    paws(6,6,-4,'2','j');paws(6,6,4,'2','j',true);
  },
  watchman(r){
    const {core,bone,wings,lamp}=anatomy(r);
    core().panel(-5,3,-4,10,10,9,'2').panel(-4,4,-5,8,6,2,'k')
      .face(-3,10,-5,'CjjjjC 1CjjC1 j1CC1j jC11Cj 1jCCj1').sym(2,1,-3,2,3,3,'D').sym(1,0,-5,4,1,4,'B');
    bone('HEAD',0,12,-1).panel(-6,10,-6,12,8,9,'2').sym(4,16,-5,2,4,4,'3')
      .face(-6,18,-6,'BC22111122CB 1DC22CC22CD1 C0000DD0000C D0qq0CC0qq0D C0pp0DD0pp0C j0000BB0000j 1jjjj11jjjj1 11jj1111jj11')
      .panel(-1,10,-8,2,4,3,'D').sym(4,18,-4,3,2,2,'p');
    wings(4,9,-3,'3','D',5);
    const lantern=bone('LURE',0,9,-4).box(-1,6,-8,1,4,1,'B');
    lamp(lantern,0,5,-8);
  },
  vixen(r){
    const {core,bone,paws}=anatomy(r);
    core().panel(-5,4,-4,10,7,11,'C').panel(-4,4,-5,8,4,11,'k').panel(-5,9,-3,10,3,5,'3');
    const face=bone('HEAD',0,10,-3).panel(-5,7,-8,10,8,6,'k')
      .face(-5,15,-8,'BkkkCCkkkB kBkkBBkkBk wkBkkkkBkw k00CkkC00k kkppkkppkk BkkkkkkkkB')
      .panel(-2,7,-10,4,3,3,'w').panel(-1,9,-10,2,1,2,'0').sym(5,8,-7,2,3,3,'C');
    for(const side of [-1,1]){
      const ear=face.tilt('z',-22.5*side,side*3,14,-5);
      ear.panel(side>0?1:-5,13,-7,4,4,3,'C').panel(side>0?2:-4,17,-6,2,2,2,'1')
        .box(side>0?2:-4,15,-7,2,2,1,'B').box(side>0?3:-4,16,-7,1,1,1,'D');
    }
    paws(4,6,-3,'C','1');paws(4,6,4,'C','1',true);
    const fans=bone('TAIL',0,7,5);
    // Three clean tapered brushes. They fan around the same tail joint.
    for(const side of [-1,0,1]){
      const brush=side ? fans.tilt('z',-side*45,side*3,8,7) : fans.tilt('x',22.5,0,7,7);
      const x=side*3;
      brush.panel(x-1,6,6,2,4,3,'B').panel(x-2,9,5,4,7,5,'C')
        .panel(x-3,11,6,6,5,4,'C').panel(x-2,15,5,4,3,5,'w')
        .panel(x-1,18,6,2,2,3,'k').box(x-1,19,6,2,2,2,'p')
        .box(x-1,14,5,2,2,1,'w');
    }
  },
  taiko(r){
    const {core,bone,pair,eyes,rings}=anatomy(r);
    core().panel(-6,2,-4,12,8,10,'3').panel(-5,2,-6,10,5,6,'k').sym(4,0,0,4,5,6,'2').sym(5,0,-2,4,1,5,'D');
    const h=bone('HEAD',0,9,-1).panel(-7,7,-7,14,6,9,'3').sym(3,11,-7,4,4,4,'1')
      .face(-6,11,-7,'222222222222 100000000001 1CCCCCCCCCC1 kkkkkkkkkkkk');
    eyes(h,12,-7,4);
    const drum=bone('DRUM',0,6,-5).panel(-3,3,-10,7,7,5,'B');
    rings(drum,0,6,-10,4,'D',4);drum.face(-3,10,-10,'..kkk.. .kpppk. kppkkpk kpkCkpk kpkkppk .kpppk. ..kkk..');
    pair('MALLET',6,7,-1,(b,p,s,side)=>{
      b.orient('z',-side*22.5,side*8,7,-6);
      p(6,4,-5,4,4,5,'3');p(7,6,-7,2,6,2,'c');p(6,11,-8,4,3,4,'C');
      s(7,12,-8,2,1,1,'p');
    });
  },
  archivist(r){
    const {core,bone,pair,rings}=anatomy(r);
    core().panel(-4,4,-4,8,10,8,'2').panel(-5,6,-5,10,7,10,'3')
      .panel(-3,2,-3,6,2,6,'C').panel(-1,1,-1,2,2,2,'p')
      .panel(-2,14,-2,4,3,4,'D').panel(-1,17,-1,2,2,2,'q');
    const dial=bone('SPIN',0,9,-4);
    rings(dial,0,9,-6,5,'D',2);
    dial.face(-4,14,-6,'...CCC... ..C0p0C.. .C11p11C. C011p110C CpppqqppC C0111110C .C11011C. ..C000C.. ...CCC...');
    const halo=bone('ORBIT',0,9,0);
    for(let i=-8;i<=8;i++){
      let n=Math.round(Math.sqrt(64-i*i));
      for(const s of [-1,1])halo.box(i,8,s*n,1,1,1,'D').box(s*n,8,i,1,1,1,'D');
    }
    halo.panel(-2,7,7,4,3,3,'p').panel(-1,8,-9,2,2,2,'q');
    pair('LEAF',4,9,0,(b,p,s,side)=>{
      b.orient('z',side*22.5);
      p(4,5,-3,8,8,7,'k');
      s(4,5,-3,8,1,7,'B');s(4,12,-3,8,1,7,'D');
      for(let i=0;i<3;i++)s(6+i*2,8,-3,1,2,1,'3');
      s(11,5,-3,1,8,7,'C');
    });
  },
  palimpsest(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-5,6,-5,10,10,10,'1').panel(-6,13,-5,12,4,10,'3')
      .panel(-4,16,-3,8,3,6,'2').sym(5,9,0,2,5,4,'C');
    const face=bone('HEAD',0,11,-3).panel(-5,8,-7,10,6,4,'2').panel(-2,6,-7,4,3,3,'C')
      .face(-2,16,-6,'hkkh k22k k3pk k22k').sym(4,12,-8,2,2,1,'D');
    eyes(face,9,-7);
    pair('TENDRIL',4,8,-2,(b,p,s,side)=>{
      b.orient('y',-22.5*side);
      p(4,3,-5,3,7,4,'2');p(6,1,-6,4,4,3,'3');p(9,2,-6,2,6,3,'4');
      s(10,7,-6,1,3,2,'p');s(6,2,-6,3,1,1,'q');
    });
    pair('SCROLL',3,7,2,(b,p,s,side)=>{
      b.orient('x',22.5);
      p(2,1,1,4,7,2,'k');p(5,1,-1,3,3,4,'C');p(1,0,-2,2,3,4,'1');
      s(3,3,1,1,4,1,'2');s(4,4,1,1,2,1,'3');
    });
    bone('LURE',0,7,-2).panel(-1,2,-5,2,6,2,'3').panel(-2,1,-6,4,3,4,'p');
  },
  astrolabe(r){
    const {core,bone,flippers,eyes,fin}=anatomy(r);
    core().panel(-6,5,-4,12,8,12,'2').panel(-5,3,-5,10,5,12,'k')
      .panel(-5,11,-3,10,4,10,'3').panel(-3,12,1,6,4,5,'C')
      .sym(5,8,-2,2,4,8,'B').sym(6,9,-2,1,1,8,'p');
    const h=bone('HEAD',0,9,-3).panel(-7,6,-9,14,8,8,'3').panel(-6,4,-9,12,3,6,'k')
      .face(-5,8,-9,'1111111111 DDDDDDDDDD jkjkjkjkjk')
      .panel(-2,10,-10,4,4,2,'B').face(-2,14,-10,'BppB pqqp pqqp BppB');
    eyes(h,8,-9,4);
    flippers(5,7,-2,'3');fin(9,7);
    const axis=bone('ORBIT',0,16,0).orient('x',22.5,0,17,0);
    axis.panel(-1,14,-1,2,4,2,'1').panel(-10,17,-1,20,1,2,'D')
      .panel(-1,17,-10,2,1,20,'C').panel(-2,17,-2,4,2,4,'p')
      .panel(-2,17,-11,4,1,2,'q').panel(-1,17,-12,2,1,2,'q');
    for(let i=-8;i<=8;i+=4)axis.box(i,18,-1,1,1,2,'D');
  }
};
