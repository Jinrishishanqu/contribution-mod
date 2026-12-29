import {canvas} from './pixel-canvas.mjs';
import {grid,art} from './raid-pixels.mjs';

// Humanoid clothing texture coordinates. One texel per vanilla armour model pixel.
// Chest fronts are also used for the inventory portrait. The back is the surface
// most frequently seen in cooperative play; each coat carries its own back mark.
const suits={
  jacket:['depot',
    '33....33 243..342 22211222 2h211222 1hh11hhh 12311232 12211222 12211222 1aaCCaa1 aBbDDbBa 1aa11aa1 .11..11.',
    'hjjh j22h 3223 1hh1 1221 1221 1111 1aa1 1bb1 1111 .... ....',
    'hhh.h j22hj 22222 22222', 'stripe'],
  scout:['reef',
    '43....34 234..432 B23113B2 2Bb12B32 32BbBpp2 2jbCbpj2 22BbCb22 2Bb2BCb2 aBaaCBba bccDdccb aaabaaba .12..21.',
    'hkkh h33h 1221 CBBc DcCB 2112 2332 h22h 1221 1pp1 1111 ....',
    'aaDaa bDCDb DpqpD bDCDb aaDaa','pack'],
  bulwark:['frost',
    'hh1..1hh kkh11hkk j3kjjk3j h2jkkj2h 121kk121 132pp231 133qq331 1j2pp2j1 12h33h21 h1jhhj1h 1hhjjhh1 112hh211',
    'kkkk k44j j33h 12h1 kkjh 3hh1 1111 hjjh 2332 1pp1 1331 1hh1',
    'kjjjk j4p4j hjqjh 1jpj1 .1j1.','plate'],
  runner:['depot',
    'C3....3C 1C3..3C1 31C11C13 1DC22CD1 2CDCCDC2 32CDDC23 233pp332 12311321 11hDDh11 3Ca11aC3 2B2112B2 .11..11.',
    'DCCD CCBB 1211 1332 1322 pppp 1111 CBB1 2111 .... .... ....',
    'D...D CD.DC .CDC. ..q.. ..p..','stripe'],
  firefighter:['forge',
    '11h..h11 hBkhhkBh CCC1hCCC CBB1hBBC 22211222 DDD11DDD www11www 12211221 h2h11h2h aabjjbaa bBabbaBb 11111111',
    'hhjh BBBB CCCC BABB 1111 DDDD wwww 1121 1B21 1CB1 hhh1 1111',
    '..D.. .DCD. DCqCD DqqqD .DDD.','tank'],
  rest:['grove',
    '3D....D3 23D..D32 421DD124 341pD143 134pq431 123pp321 231CC132 42CBBC24 CBCaaCBC 111DD111 23C11C32 1B2..2B1',
    '.443 3432 2341 4p21 2311 2121 3411 1211 .C1. .B.. .... ....',
    '.434. 44344 3ppp3 .3q3. ..C..','leaf'],
  sandwalk:['dune',
    'CD....DC 4CD..DC4 DC4DD4CD BDC33CDB 2BDppDB2 12DqqD21 3CDppDC3 CB2DD2BC 31C22C13 aaBDDBaa bcaCCacb 132DD231',
    'DDDD DCCC B22A 1232 CCBC 3pp2 1111 1221 BCCB 1AA1 1111 ....',
    '..D.. .DCD. DpqpD .DCD. B...B','plate'],
  parasol:['bloom',
    'Ck....kC 3Ck..kC3 23CkkC32 123Ck321 k233Ck3k 3k2Ck3k3 32Ck3234 AABBCCBA CCDppDCC BBAaaABB 34k22k43 23....32',
    'CkkC 3443 3kk3 k3C3 4332 2342 2332 2332 1221 CDDC BAAB .11.',
    '4.k.4 .4C4. kCqCk .4C4. 4.k.4','leaf'],
  spikes:['grove',
    'k3....3k j4h..h4j 3j4114j3 131pp131 4h3pp3h4 1k3443k1 32j33j23 231jj132 hh3CC3hh 11hDDh11 23122132 .12..21.',
    'k.kk 4k4j 243h 1h32 k123 j3p2 h2p1 12h1 32j2 1111 .11. ....',
    'k...k .4.4. k3p3k .4p4. k.3.k','plate'],
  nautilus:['reef',
    'jjj..jjj 1CjkkjC1 31C33C13 j2CppC2j h2pqqp2h 12pqqp21 1jCppCj1 31jCCj13 hhj11jhh BCAbbACB jjhCChjj 11211211',
    'kjjj jCpj hpph 1111 jh31 3p31 13h1 CCB1 1121 jhh1 2pp2 1111',
    '.ppp. p3p3p ppq3p p333p .ppp.','tank'],
  medic:['bloom',
    'kj....jk wwk..kww jkwhhwkj kj1hh1jk kw1kk1wk hhkCChhh jCCCCCCj jCCCCCCj kkkCCkkk abbhhbba jhw11whj .jk..kj.',
    'kwkk kCkj CCCj kCkj hhh1 kjj2 jkkh h21h h33h khhk 1hh1 ....',
    '..C.. ..C.. CCqCC ..C.. ..C..','pack'],
  strider:['frost',
    'B4....4B C34..43C 3D3113D3 2BD33DB2 32BCCB23 22jDDj22 khC22Chk jBh11hBj aacDDcaa Dba11abD 2Cb11bC2 .2C..C2.',
    '3443 4pp3 3442 1111 CDDC 1221 hjj1 2111 jhh1 jkkj 1hh1 ....',
    '..k.. .k4k. k434k 43C34 3CDC3','pack'],
  ballast:['depot',
    'hh2..2hh khj11jhk hCBjjBCh j2CCCC2j h3BppB3h 2hhjjhh2 1kh11hk1 1jh22hj1 BAhCChAB CChDDhCC h1j11j1h 11hjjh11',
    'jjjk CCCC B222 11hh jjjh hh21 1j31 hjjh h2h2 1CC1 1BB1 11h1',
    '..C.. .CDC. ..C.. j.C.j .jkj.','tank'],
  reach:['archive',
    '31....13 221..122 1p2112p1 312pp213 12p33p21 1p2112p1 241pp142 31p33p13 11hCCh11 12C11C21 21p11p12 .11..11.',
    'hh32 12p3 1332 p211 1221 12p2 1331 p211 1h21 3pp3 1221 1111',
    'p...p .p.p. ..q.. .p.p. p...p','stripe']
};

const chart=(s,w,h)=>{
  const a=s.split(' ');
  if(a.length!==h||a.some(row=>row.length!==w))throw Error('Bad cloth chart: '+a.filter(v=>v.length!==w).join(' ')+' '+s);
  return a;
};
const mirror=rows=>rows.map(r=>[...r].reverse().join(''));
const zip=(...all)=>all[0].map((_,i)=>all.map(r=>r[i]).join(''));

export function coats(){
  const result={};
  for(const [key,[theme,body,arm,patch,cut]] of Object.entries(suits)){
    const front=chart(body,8,12), sleeve=chart(arm,4,12);
    const brush=grid(theme);
    const layer=canvas(64,32,brush.colors);
    const panel=front.map(s=>s[0]==='.'?'....':s.slice(0,2)+s.slice(0,2).split('').reverse().join(''));
    const back={
      plate:'hjjjjjjh kj3333jk j321123j h211112h 12111121 12111121 12111121 12h11h21 1hj22jh1 hhhCChhh 1jBhhBj1 11h11h11',
      pack:'23322332 1CC11CC1 2bccccb2 1cdccdc1 1bccccb1 1bccccb1 1bccccb1 1bccbcb1 1aaaaaa1 2aCbbCa2 1aaaaaa1 .11..11.',
      stripe:'33311333 22233222 h221122h 22111122 21111112 21111112 21111112 21111112 22233222 11hCCh11 12211221 .11..11.',
      tank:'hh1hh1hh kj1221jk jh1221hj j211112j j211112j h211112h h211112h h211112h h211112h j1hCCh1j h112211h 11111111',
      leaf:'43211234 42344324 23433432 32322323 23111132 12111121 12211221 23433432 ABCDDCBA 1CCBBCC1 23411432 12....21'
    }[cut];
    layer.paint(20,16,[front[0],front[1],front[1],front[0]]);
    layer.paint(28,16,[front[11],front[10],front[10],front[11]]);
    layer.paint(16,20,zip(panel,front,mirror(panel),chart(back,8,12)));
    layer.paint(33,23,chart(patch,5,patch.split(' ').length));
    layer.paint(44,16,[sleeve[0],sleeve[1],sleeve[1],sleeve[0]]);
    layer.paint(48,16,[sleeve[11],sleeve[10],sleeve[10],sleeve[11]]);
    layer.paint(40,20,zip(mirror(sleeve),sleeve,sleeve,mirror(sleeve)));
    const icon=art(theme,({shape})=>{
      shape(4,2,body);
      const left=sleeve.slice(0,6).map(q=>q.slice(1));
      shape(1,2,left.join(' '));shape(12,2,mirror(left).join(' '));
    });
    result[key]={icon,png:layer.png()};
  }
  const boot=canvas(64,32,grid('depot').colors);
  const toe=chart('h11h hCCh 3223 1pp1 hjjh 1221',4,6);
  const heel=chart('h22h BBBB 1121 h221 333h 1111',4,6);
  boot.paint(0,26,zip(heel,toe,mirror(heel),mirror(toe)));
  boot.paint(8,16,Array(4).fill('1111'));
  result.boots={icon:art('depot',({shape})=>{
    shape(2,3,'hjjj..jjjh 2pp2..2pp2 3223..3223 1CC1..1CC1 3223..3223 1hh1..1hh1 3jj2..3jj2');
    shape(1,10,'hhjj2..2jjhh 33332..23333 11111..11111');
  }),png:boot.png()};
  return result;
}
