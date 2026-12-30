import {anatomy} from './raid-anatomy.mjs';

// One carrier, four parts per flier. The wings pivot at the inside of the
// shoulder, even on the mechanical fliers. -Z faces the target.
export const fliers={
  // Parcel reader. Long illuminated slot, hanging barcode and twin fan ducts.
  scanbug(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-4,6,-3,8,6,8,'h').panel(-3,7,4,6,4,3,'B')
      .panel(-3,4,-2,6,2,6,'1').panel(-2,1,-2,4,4,1,'k')
      .face(-2,5,-2,'kkkk 0k00 0k00 kkkk')
      .sym(3,4,1,1,2,3,'C').sym(2,11,-2,1,4,1,'h').sym(2,14,-2,1,1,1,'p');
    bone('HEAD',0,9,-3).panel(-6,7,-6,12,5,4,'2').panel(-5,6,-7,10,6,2,'C')
      .face(-5,12,-7,'hCCCCCCCCh C00000000C 0ppqqqqpp0 C00000000C hBBB00BBBh .hjjppjjh.')
      .sym(5,8,-5,2,3,2,'j');
    pair('WING',4,10,0,(b,p,s)=>{
      p(3,9,-1,4,2,3,'h');
      p(6,9,-3,2,3,7,'B'); p(11,9,-3,2,3,7,'B');
      p(7,9,-4,5,3,2,'C'); p(7,9,3,5,3,2,'C');
      s(8,10,-2,3,1,5,'1'); s(9,10,-2,1,1,5,'j'); s(8,10,0,3,1,1,'j');
      p(9,10,0,1,2,1,'p'); s(8,10,-4,3,1,1,'p');
    });
  },
  // Black-and-white magpie with a single steel tack in its beak. Deep forked tail.
  magpie(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-3,4,-3,6,6,9,'1').panel(-3,4,-4,6,4,5,'k')
      .sym(1,2,-2,1,3,2,'h').sym(1,1,-3,2,1,3,'C')
      .panel(-2,6,5,4,3,6,'1').sym(1,7,9,2,2,6,'2').sym(2,8,14,1,1,2,'p');
    const h=bone('HEAD',0,10,-2).panel(-4,8,-7,8,6,6,'1')
      .panel(-3,13,-5,6,2,5,'3').sym(3,9,-6,1,2,4,'k');
    eyes(h,10,-7);
    h.panel(-1,8,-11,2,2,5,'C').box(-2,8,-11,4,1,1,'h')
      .box(-1,8,-14,2,1,4,'j').box(-1,8,-15,2,1,1,'k');
    pair('WING',3,9,0,(b,p,s)=>{
      b.orient('y',22.5*b.side);
      p(3,7,-2,3,4,7,'2'); p(5,6,0,3,4,7,'k');
      for(let i=0;i<3;i++){
        p(6+i,5-i,3+i,2,2,8-i,'1');
        s(6+i,5-i,9,2,1,2,'p');
      }
    });
  },
  // Plunging auk. High shoulders and narrow, swept-back blades expose its direction.
  auk(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-4,4,-4,8,7,10,'2').panel(-3,3,-5,6,6,9,'k')
      .panel(-3,6,5,6,4,4,'1').sym(1,5,8,2,2,3,'C')
      .sym(1,1,0,2,3,4,'B').sym(1,1,-2,2,1,3,'C');
    bone('HEAD',0,10,-3).panel(-4,8,-8,8,6,6,'1')
      .face(-4,14,-8,'11111111 kkk11kkk k00kk00k 0qq00qq0 kkkkkkkk kkCCCCkk')
      .panel(-2,8,-11,4,2,4,'C').panel(-1,8,-13,2,2,3,'D')
      .sym(1,13,-5,2,2,5,'j').sym(2,14,-2,1,2,4,'p');
    pair('WING',4,9,-2,(b,p,s,side)=>{
      b.orient('y',-45*side);
      p(3,8,-4,8,3,10,'h');p(10,8,-3,6,3,7,'j');
      s(4,10,-4,7,1,7,'2');s(3,9,-4,8,1,1,'p');s(11,9,-3,5,1,1,'p');
      p(15,8,-2,2,3,5,'k');s(15,10,-1,2,1,2,'C');
    });
  },
  // Boiler owl. Square kiln door, twin stacks and shutter blades on hinges.
  flue(r){
    const {core,bone,pair,exhaust}=anatomy(r);
    const c=core().panel(-5,2,-3,10,9,8,'2').panel(-4,1,-5,8,6,5,'h')
      .sym(2,0,-3,2,2,5,'B').face(-3,6,-5,'hhhhhh 000000 0p0p00 0q0qp0 111111');
    exhaust(c,-3,10,2);exhaust(c,3,10,2);
    const h=bone('HEAD',0,10,-3).panel(-5,7,-7,10,7,5,'B')
      .face(-5,14,-7,'CBBCCCCBBC B000CC000B C0qqBBqq0C D0pp00pp0D k000pp000k kkBBBBBBkk 1kkk11kkk1');
    h.panel(-1,8,-9,2,3,3,'C').sym(4,12,-6,2,3,2,'h');
    pair('WING',4,9,-1,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      p(4,7,-3,3,4,6,'h');
      for(let i=0;i<3;i++){
        p(5+i,3+2*i,-2+i,3+i,2,6,'2');
        s(6+i,3+2*i,-2+i,1+i,1,1,'p');
      }
    });
  },
  // Cicada. Raised welding screen, split arc fork, foil wings folded on its sides.
  sparkbox(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-3,3,-3,6,7,8,'B').panel(-2,4,3,4,5,6,'2')
      .sym(2,2,-3,2,2,7,'h').sym(3,1,-3,1,3,2,'C').sym(3,1,2,1,3,2,'C')
      .panel(-1,5,8,2,3,3,'p').box(-1,6,10,2,1,1,'q');
    bone('VISOR',0,10,-3).panel(-5,5,-7,10,9,6,'h')
      .panel(-4,4,-8,8,11,2,'2').face(-4,14,-8,
      'hjjjjjjh h000000h hpqppqph hqpqqpqh h000000h hjjjjjjh h110011h h110011h 0C0000C0')
      .sym(2,14,-5,1,3,1,'j').sym(1,16,-5,2,1,1,'p').sym(0,17,-5,1,1,1,'q')
      .sym(4,8,-8,2,3,3,'C').sym(1,3,-10,1,3,3,'j');
    pair('WING',3,9,-1,(b,p,s)=>{
      b.orient('y',22.5*b.side);
      p(3,8,-2,3,3,5,'C');
      for(let i=0;i<3;i++){
        p(4+i,7-i,1+2*i,2,5,6-i,'j');
        s(5+i,9-i,2+2*i,1,1,4-i,'p');
      }
      p(6,5,8,2,3,3,'h');
    });
  },
  // Bee. Heavy striped, drooping abdomen. The amber barb points along the dash line.
  apis(r){
    const {core,bone,pair,antenna}=anatomy(r);
    const c=core().panel(-4,4,-3,8,7,8,'C')
      .panel(-5,3,1,10,8,5,'B').panel(-4,3,6,8,7,4,'C').panel(-2,4,9,4,4,3,'B');
    for(const [x,y,z,w,h] of [[4,4,-1,8,7],[5,3,4,10,8],[4,3,8,8,7]])
      c.box(-x,y,z,w,h,1,'1');
    c.sym(2,1,-2,1,4,2,'1').sym(2,1,3,1,4,2,'1').sym(2,1,-3,1,1,2,'D');
    const h=bone('HEAD',0,8,-3).panel(-4,5,-8,8,7,6,'C')
      .face(-4,12,-8,'DCCCCCCD 00CCCC00 0p0CC0p0 000CC000 11B00B11 CCB00BCC CBBCCBBC');
    antenna(h,12,-6,3);
    h.panel(-1,5,-11,2,2,4,'B').panel(0,5,-13,1,1,3,'p');
    pair('WING',3,10,0,(b,p,s,side)=>{
      b.orient('z',22.5*side);
      p(2,10,-1,4,2,4,'2');p(4,10,-3,7,2,6,'j');p(10,10,-2,3,2,4,'k');
      s(5,11,-2,2,1,4,'p');s(7,11,-3,4,1,2,'w');s(11,11,-2,1,1,3,'D');
      p(5,10,3,4,1,3,'k');p(8,10,4,3,1,3,'j');s(8,10,6,2,1,1,'p');
    });
  },
  // Leaf thrush. Three long leaf blades share the fan with the centre quill.
  sylph(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-3,5,-3,6,6,8,'B').panel(-2,4,-4,4,4,7,'D')
      .panel(-1,7,4,2,2,9,'4').sym(1,7,6,1,1,5,'p')
      .sym(1,3,0,1,3,1,'C').sym(1,2,-1,2,1,2,'C');
    const h=bone('HEAD',0,10,-2).panel(-3,8,-6,6,6,5,'2')
      .panel(-1,8,-9,2,2,4,'D').panel(-1,13,-4,2,2,5,'3')
      .panel(0,15,-2,1,2,5,'4').box(0,17,1,1,1,2,'p');
    eyes(h,9,-6,1);
    pair('WING',3,9,-1,(b,p,s)=>{
      b.orient('y',-22.5*b.side);
      for(let i=0; i<5; i++){
        const z=-3+i, y=8+i;
        p(2+2*i,y,z,3,2,i===4?3:6,i%2?'3':'2');
        s(3+2*i,y+1,z+1,2,1,1,'D');
      }
      p(12,13,2,3,2,1,'p');p(4,7,2,3,2,5,'3');p(7,8,5,3,2,3,'4');
    });
  },
  // A luminous seed pod suspended under two cotyledons.
  seedling(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-3,2,-2,6,9,6,'C').panel(-4,4,-3,8,6,7,'p')
      .panel(-2,1,-1,4,2,4,'B').panel(-1,0,0,2,2,2,'3')
      .sym(2,3,-3,1,6,1,'2').sym(2,4,4,1,5,1,'2').panel(-2,10,-1,4,6,4,'3')
      .sym(0,15,0,3,2,2,'4').sym(2,16,0,2,2,2,'p');
    const h=bone('HEAD',0,9,-2).panel(-4,6,-5,8,6,4,'2').panel(-3,11,-4,6,2,4,'3');
    eyes(h,7,-5);
    pair('WING',3,11,0,(b,p,s)=>{
      b.orient('y',-22.5*b.side);
      p(2,10,-1,4,2,4,'3');p(4,11,-2,4,2,6,'4');p(7,12,-1,3,2,4,'3');
      s(3,11,0,2,1,1,'D');s(5,12,0,3,1,1,'D');s(8,13,0,2,1,1,'p');
    });
  },
  // Vulture. Bald crook of a neck, bone ruff, five ragged primaries.
  vulture(r){
    const {core,bone,pair,eyes}=anatomy(r);
    core().panel(-4,5,-3,8,6,9,'1').panel(-3,6,5,6,3,4,'2')
      .sym(1,6,8,1,2,3,'C').sym(2,3,-2,1,3,2,'C').sym(1,2,-3,2,1,3,'B')
      .panel(-2,8,-5,4,6,5,'B').panel(-4,9,-6,8,2,6,'k').panel(-2,11,-5,4,4,4,'d');
    const h=bone('HEAD',0,13,-4).panel(-3,12,-9,6,5,6,'d')
      .sym(2,14,-7,2,2,2,'C').panel(-2,11,-12,4,3,4,'C')
      .panel(-1,9,-13,2,4,2,'h').panel(-1,9,-12,2,1,2,'0');
    eyes(h,13,-9,1);
    pair('WING',4,9,0,(b,p,s)=>{
      b.orient('z',22.5*b.side);
      p(3,8,-3,7,3,7,'2');p(9,9,-3,4,2,6,'B');p(12,10,-4,3,2,5,'C');
      s(5,10,-2,5,1,1,'D');
      for(let i=0;i<5;i++){
        p(5+2*i,8+(i>>1),1,2,2,8-i,'1');
        s(5+2*i,8+(i>>1),7-i,1,2,2,'k');
      }
    });
  },
  // Ink owl. The wings unfold as book covers; the quill trails a drop above the right ear.
  owl(r){
    const {core,bone,pair}=anatomy(r);
    core().panel(-4,3,-2,8,7,7,'B').sym(1,2,-3,2,2,4,'C')
      .panel(-3,4,-4,6,4,3,'k').face(-3,8,-4,'bbbbbb kDDDDk k1111k kkkkkk')
      .panel(-2,4,4,4,5,3,'1');
    bone('HEAD',0,10,-2).panel(-5,8,-6,10,7,6,'2').panel(-4,14,-5,8,2,4,'C')
      .face(-5,15,-6,'BCBCCCCBCB C000BB000C k0qp00pq0k k000CC000k CkkkCCkkkC 11kkkkkk11 11B1DD1B11')
      .panel(-1,9,-8,2,3,3,'C').sym(4,14,-5,2,3,2,'D')
      .panel(4,15,-2,1,4,1,'h').panel(5,17,-2,2,3,1,'k').dot(6,16,-2,'p');
    pair('WING',4,8,-1,(b,p,s)=>{
      b.orient('y',-22.5*b.side);
      p(4,4,-2,2,9,5,'B');p(5,3,-2,6,10,3,'2');
      s(6,4,-2,4,8,1,'k');s(6,5,-2,3,1,1,'h');s(6,8,-2,4,1,1,'h');s(6,10,-2,2,1,1,'h');
      p(10,4,-3,1,8,2,'C');s(8,1,-1,1,3,1,'p');
    });
  }
};
