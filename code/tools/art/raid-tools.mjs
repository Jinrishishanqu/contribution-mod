import {art,steel,gold,cloth,hide} from './raid-pixels.mjs';

const red='781d34 b62e3b e34b45 ff8267 ffd25d fffcec';
export const tools={
  first_aid:art('depot',({plate,box,ink,shape})=>{
    plate(5,2,6,5,steel);box(6,3,4,2,'0');
    plate(1,5,14,9,gold);box(2,8,12,2,'A');
    box(3,6,1,7,'e');box(11,6,1,7,'e');
    shape(5,6,'..ww.. ..ww.. wwwwww wwwwww ..ww.. ..ww..');
    ink(13,11,'D');
  },red),
  bandage:art('bloom',({box,shape,line,plate})=>{
    shape(1,3,'...hkkkkh..... ..hkwkkwwhh... .hkwwwhhhjh... .jwkwhjkjwhj.. .jkkjhh1hjhh.. .hjkwhjjjkkj.. .hjjkwwwwkjh.. ..hjjkkwwkh... ...hhjjhhhjjh. ......hjkkwwjh .......hhhhhh.');
    line(3,6,7,10,'C');line(4,5,8,9,'D');
  },red),
  shield:art('reef',({shape,gem,path})=>{
    shape(2,1,'..kjhhhhjk.. kkwwwwwwwwkk kj444pp444jk j31pp33pp13j j31p3113p13j h31p3113p13h .j3pp33pp3j. .h32pqqp23h. ..j332233j.. ...j3223j... ....j33j.... .....hh.....');
    gem(8,6);
  }),
  flash:art('depot',({plate,box,ring,ink,gem,path})=>{
    ring(10,3,2,2,steel);box(5,3,4,2,'B');box(4,4,6,3,'2');
    plate(3,6,9,8,steel);box(3,9,9,2,'1');box(4,7,7,1,'C');box(4,12,7,1,'C');
    gem(7,9);path('k',2,4,1,3);path('D',12,7,14,6);
  }),
  flare:art('bloom',({box,line,shape,gem,plate,ink})=>{
    plate(5,7,6,7,steel);plate(4,5,8,4,gold);box(6,7,4,1,'q');
    box(6,10,4,2,'3');line(8,4,8,1,'p');gem(8,3);
    shape(1,1,'..D .B. B.C A.C B.C .B. ..D');shape(12,1,'D.. .B. C.B C.A C.B .B. D..');
  }),
  sprint:art('depot',({box,plate,line,shape,gem})=>{
    plate(3,8,10,6,steel);plate(6,3,4,7,gold);box(7,3,1,7,'D');plate(3,2,10,3,steel);
    box(4,10,8,2,'1');shape(5,9,'..pp.. .pqqp. p.33.p');line(1,5,1,9,'C');line(14,5,14,9,'C');
  }),
  blast:art('forge',({diamond,gem,box,path})=>{
    diamond(8,8,6,steel);diamond(8,8,5,cloth);diamond(8,8,3,gold);gem(8,8);
    for(let i of [2,12])for(let j of [2,12])box(i,j,2,2,'C');
    path('p',3,5,2,6,1,8);path('D',11,11,12,10,13,8);
  }),
  decoy:art('archive',({path,haft,line,ink,gem})=>{
    haft(2,7,'b','D');
    path('h',10,1,5,6,9,10,14,5);path('k',9,1,4,6,9,11,14,6);
    path('C',8,1,10,3);path('C',12,5,14,7);gem(7,8);ink(2,13,'p');
    line(9,5,10,6,'p');line(11,3,12,4,'q');
  }),
  mend:art('grove',({box,plate,shape,gem,ink})=>{
    plate(5,6,7,8,steel);plate(6,3,5,4,cloth);box(3,3,6,2,'j');
    box(6,8,5,4,'3');box(8,8,1,4,'q');box(7,9,3,1,'q');
    shape(1,2,'.wk kwj .j. .w. jk.');gem(3,8);
  }),
  coil:art('depot',({line,ring,plate,shape})=>{
    plate(2,5,12,7,steel);
    for(let i=4;i<=10;i+=2){
      line(i,4,i,11,'B');line(i+1,4,i+1,10,'C');line(i,4,i+1,4,'D');line(i,11,i+1,11,'A');
    }
    shape(1,2,'..p.qqq.p.. .p.......p.');shape(1,12,'.p.......p. ..p.qqq.p..');
  }),
  veil:art('archive',({plate,line,shape,box,ink})=>{
    plate(3,7,8,7,cloth);box(5,5,4,3,'h');box(4,9,6,1,'p');box(5,11,4,1,'4');
    shape(5,1,'....hjkk. ...jkkjh. ..hhjh... .jhh.jjk. hhj...hh.');
    ink(12,8,'j');ink(13,10,'k');
  }),
  beacon:art('depot',({ring,line,path,shape,ink})=>{
    ring(7,8,5,5,hide,.58);ring(7,8,4,4,gold,.60);line(5,6,10,11,'C');line(5,7,9,11,'d');
    path('k',9,5,12,2,14,2,14,5,10,9);path('j',10,5,13,2);line(10,11,12,14,'C');ink(13,5,'p');
  }),
  lamp:art('grove',({plate,ring,box,path,ink})=>{
    plate(2,4,12,8,cloth);ring(7,8,4,4,steel,0);ring(7,8,3,3,'32pp',0);
    box(6,6,2,2,'q');box(12,6,2,4,'h');ink(13,7,'p');path('C',5,3,7,1,9,3);
  }),
  jump:art('reef',({path,plate,line,ink})=>{
    path('k',4,4,11,6,4,8,11,10,4,12);path('3',4,5,11,7,4,9,11,11,4,13);
    plate(2,2,12,3,steel);plate(2,12,12,3,steel);line(5,3,9,3,'p');line(5,13,9,13,'p');
  }),
  antidote:art('grove',({shape,box,plate})=>{
    shape(3,1,'...ddd... ...bcb... ..kjjjk.. ...h.k... ...j.k... ..k..jk.. .kh...jk. kwwpppppj kpp3434ph j434p344h h3333332h .h22222h. ..hhhhh..');
    box(7,9,1,3,'q');box(6,10,3,1,'q');
  }),
  ration:art('depot',({plate,box,shape,line})=>{
    plate(2,3,12,10,hide);line(3,4,12,4,'e');line(3,11,12,11,'A');box(3,6,10,4,'C');
    shape(5,5,'..kk.. .keek. kkeedk kkccbk .hhhh.');box(10,2,3,3,'j');
  }),
  seeker:art('dune',({haft,shape,diamond,ink,path})=>{
    haft(1,12,'h','k');shape(2,9,'Ck.. BCk. .BCk ..BC');
    diamond(11,4,3,gold);diamond(11,4,2,cloth);ink(11,4,'q');path('p',11,1,11,7);path('q',8,4,14,4);
  }),
  ward:art('bloom',({shape,line,box,path})=>{
    shape(4,1,'..hBBh.. .CkCCkC. ekwwwwke ekAwwwke ekCCAAke ekCkCCke ekCAACke ekCCCwke ekAwCCke ekwCCwke ekwwwkke eCCCCCBe .BB..BB. .C....C.');
    line(7,3,8,3,'p');
  }),
  quiver:art('grove',({shape,path,plate,line,box})=>{
    for(let i=0;i<3;i++){
      line(5+i*2,9,8+i*2,2,'d');shape(7+i*2,1,'k.k kkj .j.');
    }
    shape(2,4,'....CDDDC.. ...CabbbcC. ...bbbaac.. ..bcbbcc... ..bccBbA... .BBBCca.... .bcbbba.... abcbbc..... aabaB...... .AAA.......');
    line(5,8,7,10,'p');
  }),
  cutter:art('depot',({path,line,plate,gem,ink})=>{
    path('2',2,13,5,9,9,6,9,2,8,1);path('j',3,14,6,9,10,6,10,2,9,1);
    path('h',12,14,9,9,5,6,5,2,6,1);path('k',13,13,10,9,4,6,4,2,5,1);
    line(2,13,5,10,'C');line(12,13,9,10,'C');plate(6,6,4,4,steel);ink(7,7,'D');
  }),
  mirror:art('archive',({ring,haft,diamond,ink,path})=>{
    haft(1,6,'2','C');ring(9,6,5,5,gold,0);ring(9,6,4,4,cloth,0);
    path('k',6,7,10,3);path('p',8,9,12,5);ink(7,5,'q');ink(10,7,'q');diamond(2,13,1,gold);
  }),
  vortex:art('reef',({ring,ink,path,gem,shape})=>{
    path('3',1,7,2,4,6,2,11,2,14,6,14,10,10,14,5,14,2,11,3,6);
    path('C',2,7,3,4,8,3,12,5,13,9,10,13,6,13,3,10,4,7,7,5,10,6,11,9,9,11,6,10);
    path('p',2,6,5,4,9,4,12,7);gem(8,8);
  }),
  censer:art('forge',({plate,path,box,shape,ink})=>{
    plate(3,7,10,6,gold);plate(2,6,12,3,steel);box(4,9,8,2,'A');
    shape(3,1,'....h..h. ..h..j.j. .j..h.h.. ..h..D... ...CCC...');shape(4,9,'pq0qp0qp .D.DD.D.');
    box(4,13,2,1,'C');box(10,13,2,1,'C');
  }),
  aegis:art('reef',({shape,ink,gem})=>{
    shape(2,1,'....kkk..... ...k4ppk.... ..k4p3ppk... .k4p312ppk.. kpp31213ppk. h332121233h. hCC33333CCh. .jCCDCDCCj.. .h2CCCCC2h.. ..h33333h... ...h333h.... ....h3h..... .....h......');
    gem(7,6);
  }),
  salt:art('frost',({shape,box,ink,plate})=>{
    shape(2,2,'.....jkwk.. ..kk.jwkj.. .jwwkkwjj.k hkwkjkkjjkwj hkjjjjjjjjjh .jkhhhhkkhh. .bccccccca.. .abbppbbba.. ..bbqqbba... ..abbccba... ...aaaaa....');
    ink(4,3,'p');ink(10,2,'q');
  }),
  horn:art('dune',({shape,gem,line,path})=>{
    shape(1,2,'.........jjj.. ........hkjjC. .......hDDCBBj ......hDCBBACk ..k..hDCBACBk. .k..hDCBACBk.. hkjhDCBAABk... hCCBBABCBk.... .hDCCCBhk..... ..hhhhh.......');
    path('p',6,6,9,9);line(10,3,13,6,'D');gem(4,11);
  })
};
