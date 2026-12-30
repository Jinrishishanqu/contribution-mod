import {anatomy} from './raid-anatomy.mjs';

// The attack shape is visible in the pose: pike, broad hammer, opening jaws.
// These hinged fins also work on a dry floor with a vanilla carrier.
export const shallows={
  harpoon(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-3,5,-5,6,6,14,'2').panel(-3,4,-4,6,2,11,'k')
      .sym(3,6,-4,1,2,10,'p').panel(-1,10,3,2,4,4,'j')
      .panel(0,13,5,1,2,3,'q').panel(-2,6,8,4,3,3,'C');
    const h=bone('HEAD',0,8,-4).panel(-4,5,-8,8,6,5,'3');
    eyes(h,7,-8);
    h.panel(-2,6,-14,4,2,7,'j').panel(-1,6,-16,2,1,3,'k')
      .box(-1,7,-14,2,1,5,'p').sym(2,6,-14,1,1,2,'k');
    bone('TAIL',0,8,9).panel(-1,5,9,2,5,4,'3').panel(0,2,12,1,11,2,'C')
      .panel(0,1,13,1,3,2,'k').panel(0,11,13,1,3,2,'k');
    pair('FIN',3,7,0,(b,p,s)=>{
      b.orient('y',22.5*b.side);
      p(3,6,-3,3,2,6,'j');p(5,6,1,3,1,7,'k');p(7,6,6,2,1,4,'p');
      s(4,7,-2,1,1,4,'C');
    });
  },
  hammerhead(r){
    const {core,bone,fin,flippers}=anatomy(r);
    core().panel(-5,4,-4,10,8,12,'3').panel(-4,3,-5,8,3,12,'k')
      .panel(-1,11,0,2,4,4,'C').panel(-1,14,1,2,2,3,'D')
      .sym(3,6,2,2,2,1,'h').sym(3,6,4,2,2,1,'h');
    bone('HEAD',0,9,-4).panel(-5,5,-8,10,7,5,'2').panel(-9,6,-8,18,5,4,'h')
      .sym(6,7,-9,3,3,3,'B').sym(7,8,-9,1,1,1,'p').sym(8,5,-9,2,7,6,'k')
      .panel(-4,5,-9,8,2,3,'1').face(-4,7,-9,'00000000 k0kk0k0k');
    fin(8,6);flippers(5,7,-2,'C');
  },
  piranha(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-5,4,-5,10,9,10,'2').panel(-4,5,4,8,7,3,'C')
      .panel(-4,7,-8,8,6,4,'1').sym(3,9,-7,3,3,3,'B')
      .sym(4,10,-7,1,1,1,'q').face(-4,13,-8,
        'CDD00DDC 10000001 p000000p 00pppp00 0q0000q0 k0kk0k0k')
      .panel(-4,7,-9,8,1,1,'0').face(-4,8,-9,'k0k0k0k0')
      .panel(-1,12,-3,2,3,6,'C').panel(-1,14,-2,2,2,3,'D')
      .panel(0,15,0,1,2,3,'p');
    bone('JAW',0,6,-4).panel(-5,3,-9,10,3,7,'B').panel(-4,2,-8,8,2,7,'C')
      .panel(-4,5,-10,8,2,2,'1').face(-4,7,-10,'0k0k0k0k 0pppppp0');
    bone('TAIL',0,8,5).panel(-2,6,5,4,4,4,'1').panel(-1,5,8,2,6,3,'B')
      .panel(0,4,10,1,3,2,'D').panel(0,9,10,1,3,2,'D');
    pair('FIN',4,7,0,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      p(4,6,-2,3,3,5,'3');p(6,7,0,3,3,4,'C');s(7,8,0,1,1,4,'k');
    });
  },
  skate(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-4,5,-5,8,5,12,'3').panel(-3,4,-5,6,2,10,'k');
    const head=bone('HEAD',0,8,-3).panel(-5,6,-7,10,4,4,'1');eyes(head,7,-7);
    head.sym(4,6,-10,1,2,4,'C').panel(-2,10,-2,4,2,5,'p');
    pair('SAIL',3,8,-2,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      for(let i=0;i<5;i++){
        p(3+2*i,7,i-4,2,1,10-2*i,i%2?'C':'4');
        s(3+2*i,7,i-4,1,1,10-2*i,'p');
      }
    });
    bone('TAIL',0,7,5).panel(0,7,4,1,1,10,'D').panel(-1,7,13,3,2,3,'p');
  },
  // A folded kite has a tall spine and crossed struts rather than the ray's low crest.
  paperkite(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-2,6,-5,4,6,11,'C').panel(-1,7,5,2,3,5,'1')
      .panel(-1,10,-3,2,5,5,'D').panel(-1,13,-2,2,4,2,'p')
      .panel(-7,8,-1,14,1,2,'b');
    const h=bone('HEAD',0,9,-3).panel(-4,7,-7,8,5,5,'3')
      .sym(2,11,-6,2,4,2,'k').panel(-1,7,-9,2,2,3,'C');
    eyes(h,8,-7);
    pair('SAIL',2,10,-2,(b,p,s,side)=>{
      // Fold each kite along its spar, without a staircase between sheets.
      b.orient('z',side*22.5);
      p(1,9,-3,4,1,11,'k');p(5,9,-4,4,1,10,'B');p(9,9,-5,3,1,8,'D');
      p(12,9,-6,3,1,5,'k');p(14,9,-7,2,1,3,'p');
      s(3,9,-2,1,1,8,'B');s(6,9,-2,2,1,5,'k');s(9,9,-4,1,1,6,'C');
      s(5,9,0,4,1,1,'b');s(8,9,-1,4,1,1,'b');s(11,9,-3,2,1,2,'b');
    });
    bone('TAIL',0,8,5).sym(0,7,5,2,1,6,'k').sym(1,6,9,2,1,4,'p')
      .sym(2,4,11,2,2,3,'k').sym(3,3,13,2,2,3,'C');
  }
};
