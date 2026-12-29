import {art,steel,gold,cloth,hide} from './raid-pixels.mjs';

// Museum pieces use an asymmetric motif that survives a 16px inventory slot.
// Family resemblance belongs in the metal and lighting ramps, not the silhouette.
export const relics={
  compass:art('depot',({ring,line,ink,path,gem})=>{
    ring(11,3,3,2,gold);ring(7,9,6,5,'1234',0);ring(7,8,6,5,gold,.81);
    path('3',4,10,7,5,10,6,11,9,8,12,4,10);
    line(4,11,10,5,'D');line(5,11,10,6,'B');line(7,8,11,4,'p');gem(7,8,'Cw');ink(10,5,'q');
  }),
  record:art('depot',({ring,path,ink,box,gem})=>{
    ring(7,8,6,6,'1h33',0);ring(7,8,5,5,'1122',.74);ring(7,8,3,3,'ABBC',0);
    path('k',2,6,4,4,6,3);path('4',9,13,11,12,12,10);box(9,2,7,2,'.');
    path('0',12,4,9,6,11,6,10,7);gem(7,8);ink(13,3,'k');ink(14,2,'3');ink(6,6,'D');
  }),
  blueprint:art('frost',({plate,box,path,shape,ink})=>{
    plate(1,4,14,10);path('4',4,12,4,6,9,6,9,8,12,8,12,11,7,11,7,9,4,9);
    path('p',6,8,7,8,7,6);box(5,10,1,2,'4');box(10,9,2,1,'q');ink(12,6,'p');
    for(let x of [1,12])shape(x,2,'dDe Dec edc edc edc edc edc edc edc edc ddc bcb');
  }),
  seed:art('grove',({path,shape,ring,gem})=>{
    path('2',7,10,5,7,5,4,7,2);path('4',7,8,7,5,10,3);
    shape(1,1,'....3444.. ..344333. .433332.. .2222....');
    shape(8,2,'...44q3 .343332 333332. 2222...');
    ring(7,10,5,4,hide,0);ring(7,10,4,3,gold,.68);
    shape(4,6,'.e3212d 3p42323 .3pp21. .13331. ..121.. ...1...');gem(7,10);
  }),
  sun:art('dune',({ring,diamond,box,path,ink})=>{
    diamond(7,8,6,gold);ring(7,9,6,4,'aabc',0);ring(7,8,6,4,gold,0);
    ring(7,8,4,3,'h123',0);box(7,2,1,7,'D');path('C',8,2,10,7,8,8,8,4);
    path('w',2,7,4,5,6,5);path('1',8,8,10,9,11,9);
    for(let x of [3,5,7,9,11])ink(x,11-Math.abs(7-x)/3,'p');
  }),
  pearl:art('reef',({ring,path,shape,gem})=>{
    shape(1,8,'jk3......344j 2343....34432 12343..344321 .12234433221. ..112333211.. ....hjjjh.... .....BDB.....');
    ring(7,6,4,4,'1234',0);ring(7,6,3,3,'23pp',0);
    path('q',4,6,6,4,8,4);path('p',8,8,10,6);gem(5,5,'qw');
  }),
  letter:art('bloom',({plate,path,shape,gem,line,box})=>{
    plate(1,5,14,9,hide);box(2,6,12,6,'e');path('c',2,6,7,10,8,10,13,6);
    line(2,12,5,9,'d');line(10,9,13,12,'d');
    shape(9,1,'1..4. 23.44 .33p3 ..pq. ..3..');gem(7,10,'Bp');
  }),
  whistle:art('depot',({ring,shape,line,plate,ink})=>{
    ring(3,12,2,2,steel,.48);plate(8,3,7,5,gold);line(5,7,10,3,'D');
    line(5,12,11,7,'A');line(6,10,11,5,'C');ring(6,9,4,4,gold,0);ring(6,9,2,2,'ABCC',0);
    shape(9,4,'1114 111B .AB.');ink(5,8,'k');ink(12,9,'p');ink(13,10,'q');
  }),
  mask:art('dune',({shape,gem,line})=>{
    shape(2,1,'C....DD....C DC.DCCCCD.CD .CDBBCCBBDC. .DDCCCCCCDD. .DCBBCCBBCB. .CB11CD11BC. .ACC1BB1CCB. ..BCBDBCCB.. ..ACAABCCA.. ...BCDDCB... ...ACBBCA... ....BCCB.... .....AA.....');
    gem(7,4);line(4,7,5,7,'p');line(10,7,11,7,'p');
  }),
  stamp:art('depot',({ring,box,plate,shape,line,ink})=>{
    ring(7,4,4,3,hide,0);box(5,5,5,5,'a');box(6,5,2,4,'c');line(5,7,9,7,'D');
    plate(2,9,12,5,steel);shape(1,12,'ABCCCCCCCCCCBA BAAAAAAAAAAAAB');
    line(5,2,8,2,'e');ink(4,3,'d');ink(7,10,'p');
  }),
  fin:art('frost',({path,shape,line,box})=>{
    shape(2,2,'....k4..... ...k43...4k ..k43..443j .k43444332. .43433332.. .3432232... ..32232.... ...332..... ....2......');
    path('p',3,6,4,5,7,6,9,6,11,4);line(4,5,12,13,'h');line(3,5,11,13,'j');
    box(9,10,4,2,'B');box(9,10,3,1,'D');
  }),
  tongs:art('forge',({path,gem,line,shape})=>{
    path('h',2,11,9,7,9,3,12,1);path('j',1,11,8,7,8,3,11,1);
    path('1',4,14,8,7,12,7,14,4);path('3',3,14,7,7,12,6,14,3);
    line(1,11,5,9,'C');line(3,14,5,11,'B');gem(8,7,'hk');shape(10,2,'.qp qpp pB.');
  }),
  wreath:art('grove',({ring,gem,path,shape,ink})=>{
    ring(7,8,5,5,'1123',.7);
    for(const [x,y] of [[2,5],[1,9],[6,1],[10,2],[11,8],[7,11],[3,10]]){
      shape(x,y,'.34 432 .21');
    }
    gem(4,4,'Dq');gem(11,11,'Dq');gem(2,8,'BC');gem(10,3,'BC');
    path('2',6,12,4,14,4,13);path('4',7,12,9,14);ink(13,7,'p');
  }),
  scarab:art('dune',({diamond,ring,shape,path,ink})=>{
    ring(7,3,2,2,gold,0);
    shape(1,3,'C...........C DC.........CD .DB..CCC..BD. .CCB1DDD1BCC. DDCB1CCC1BCDD .AB1p222p1BA. CDC1p323p1CDC .DB1p222p1BD. .C.12p2p21.C. ....13331.... .....121..... ......1......');
    path('D',7,7,7,12);ink(7,2,'w');
  }),
  chime:art('reef',({path,line,shape,box,gem})=>{
    path('B',2,6,7,1,13,6);line(1,5,14,5,'D');box(6,2,3,2,'4');
    for(const [x,len] of [[3,3],[6,6],[9,4],[12,2]]){
      line(x,6,x,6+len,'j');line(x+1,6,x+1,6+len,'h');line(x,6+len,x+1,6+len,'C');
    }
    gem(12,10);line(7,13,10,14,'3');line(8,13,10,13,'p');
  }),
  invite:art('bloom',({plate,path,gem,line,shape,ink})=>{
    plate(4,1,8,13,hide);plate(2,3,10,12,'ABCD');plate(5,2,8,12,'1234');
    line(3,4,3,11,'D');line(9,5,8,13,'D');line(7,4,7,7,'e');line(11,4,11,8,'e');
    path('p',5,13,8,11,11,12,14,9);gem(7,9,'Dq');gem(12,10,'Dq');ink(4,6,'C');
  }),
  atlas:art('archive',({plate,path,box,gem,ink,line,shape})=>{
    plate(2,2,11,12,'ABCD');box(3,3,8,9,'1');
    path('3',3,10,4,11,9,11,10,8,10,5,9,4,5,4,3,7);
    path('p',3,9,5,7,7,9,9,6,12,6);gem(5,7);gem(9,6);
    line(1,2,1,14,'B');line(13,1,13,13,'C');ink(7,9,'w');ink(5,5,'k');
  }),
  script:art('archive',({shape,plate,path,ink,ring,box,line})=>{
    plate(3,1,10,13,hide);box(4,2,8,10,'e');line(4,2,9,2,'w');ring(7,5,2,2,'1122',.65);
    for(let y of [8,10])line(5,y,10,y,'b');
    shape(9,1,'34.. 234. 1111');path('p',9,13,12,10,13,6,14,4);ink(12,10,'q');
  }),
  ocular:art('archive',({plate,ring,line,gem,box,ink})=>{
    for(let x of [4,11]){
      plate(x-2,3,5,8,steel);box(x-2,6,5,2,'2');line(x-2,6,x+2,6,'D');
      ring(x,10,3,3,gold,0);ring(x,10,2,2,'12pp',0);ink(x-1,9,'w');
    }
    line(6,7,9,7,'h');line(6,6,9,6,'k');box(7,5,2,2,'C');
  }),
  pawl:art('depot',({shape,ring,path,line,plate})=>{
    plate(5,1,6,5,gold);line(6,3,9,3,'1');ring(8,10,5,4,steel,.56);
    shape(3,6,'...hk1.... ..-hh..... ..---....k ..---...jk ......kjjh');
    path('C',8,5,10,6,10,8,8,10);line(9,6,6,10,'B');line(4,10,7,10,'D');
  }),
  magnet:art('depot',({plate,box,shape,line,gem,ink})=>{
    plate(2,3,4,9,steel);plate(10,3,4,9,steel);
    box(2,3,4,4,'B');box(2,3,3,3,'C');box(10,3,4,4,'3');box(10,3,3,3,'p');
    shape(2,10,'jk21....hk21 hkjkkkkkkjj1 1hjkjjjjjhh1 .1hhhhhhhh1. ..11111111..');
    box(7,2,2,6,'e');line(7,4,8,4,'b');ink(7,3,'B');
  }),
  hinge:art('frost',({plate,box,gem,ink,line})=>{
    plate(1,3,6,10,steel);plate(9,5,6,8,steel);box(7,2,2,12,'p');
    for(let y of [1,5,10])plate(6,y,4,4,gold);
    for(let [x,y] of [[3,6],[3,10],[12,7],[12,10]])gem(x,y,'h1');
    line(7,3,7,12,'j');ink(7,5,'q');ink(7,9,'q');
  }),
  keel:art('frost',({shape,line,path,ink,gem})=>{
    path('1',1,9,5,12,9,12,13,8,14,4);path('4',1,8,5,11,9,11,12,8,14,3);
    for(let i=0;i<4;i++){
      let x=4+i*2,y=[9,11,10,9][i];line(x,y,x+i-3,4-i,'j');line(x+1,y,x+i-2,4-i,'k');
    }
    path('p',2,7,6,9,9,9,12,6,13,2);gem(10,8);
  }),
  glaze:art('forge',({ring,shape,path,gem,ink})=>{
    ring(7,10,5,4,gold,0);
    shape(3,1,'.....D... ....DD... ....DC... ...DDC... ..DDCCB.. .DDCCCB.. DDCCCBBA. DCCCB33BA CBBB323BA');
    path('p',4,8,6,7,7,5,7,8,9,10,8,12,6,12);gem(5,9,'Dq');ink(10,11,'A');
  }),
  reed:art('forge',({path,line,shape,ink,box})=>{
    for(let i=0;i<4;i++){
      line(2+i,10+i,10+i,2+i,'B');line(2+i,9+i,10+i,1+i,'C');
    }
    path('D',2,10,10,2,11,2);path('A',3,12,10,5,12,5);path('1',5,9,10,4,10,6,7,9);
    line(5,10,12,3,'D');line(2,10,5,13,'h');line(3,9,6,12,'j');ink(4,10,'1');ink(13,4,'p');
  }),
  dustwing:art('grove',({shape,path,line,gem})=>{
    shape(2,1,'.........pq. ......3ppqq3 ...3pppqqpp2 ..3pqqpppp3. .3pqq3p3p3.. .3pp3p3p3... 3pq3p3p3.... 3p3p2p333... 3p2p233pq3.. 33233pppp3.. 223pp3p32... 1222332..... .12.........');
    path('C',2,14,5,9,8,5,12,2);path('D',4,11,8,9,11,10);gem(10,4,'Dq');gem(5,7,'Dq');
  },'643459 ac5289 eb84ad ffcbca b484d7 ffe7fa'),
  nectar:art('grove',({ring,path,line,shape,gem,box})=>{
    shape(2,5,'D..4....4..D CD344..443DC .CD344443DC. .2CC3333CC2. ..2CD44DC2.. ...123321... .....DD..... .....CB..... ...3DCCB3... ..DCCCCCBB..');
    ring(7,5,5,2,gold,.63);ring(7,4,2,3,'23pq',0);gem(6,4,'qw');line(7,8,8,8,'D');
  }),
  venom:art('dune',({line,path,shape,diamond,ink})=>{
    path('1',1,14,6,10,10,4,13,3);line(1,13,5,9,'p');
    for(const [x,y] of [[5,10],[7,9],[9,7],[10,5],[10,3],[12,2],[13,4]])
      diamond(x,y,1,gold);
    shape(4,9,'qC. pBA p1.');ink(2,13,'q');
  }),
  disc:art('dune',({ring,shape,gem,path,box})=>{
    ring(7,8,6,6,gold,.65);ring(7,8,3,3,'ABCD',0);
    box(7,1,4,4,'.');path('D',2,7,4,5,6,7,7,11);path('C',12,7,10,9,6,8,5,6);gem(7,8,'Dw');
    shape(9,1,'..D. .DCB ..A.');
  }),
  lure:art('reef',({path,line,shape,ring,gem})=>{
    path('3',1,10,2,5,6,1,10,1,12,3,11,6);path('j',2,10,3,5,6,2,9,2,11,4,10,7);
    ring(9,10,4,4,'1234',0);ring(9,10,3,3,'23pp',0);
    shape(6,5,'..BCB.. .CDDDC. BBCCCBB');path('1',8,7,7,10,8,13,11,13,12,10,11,7);gem(9,10,'qw');
  }),
  coral:art('reef',({path,line,shape,plate,box,ink})=>{
    shape(1,10,'....4....3.... .k4jjk4jk4jk4. 43333323333331 .221222221112. ...11211111...');
    for(const[x,y] of [[2,6],[6,2],[11,4]]){
      plate(x,y,3,12-y);box(x,y+1,3,1,'C');ink(x+1,y+3,'q');ink(x+1,10,'1');
    }
    path('p',3,11,1,7,1,5,3,5,3,3);path('C',9,12,9,8,12,7,14,5);line(9,8,9,6,'D');ink(10,3,'q');
  }),
  tail:art('bloom',({shape,path,line,gem})=>{
    shape(1,2,'......kk...... .....kwwk..... .kk..keek..kk. kwwk.kddk.kwwk keew3kdek3week .3de443344ed3. ..3344334433.. ...33344333... ....232232.... .....2332.....');
    for(const x of [1,4,8,11,14])line(7,13,x,6,'C');
    path('p',2,7,5,8,7,6,10,8,13,7);gem(7,12,'Dq');
  }),
  baton:art('bloom',({haft,ring,gem,path,line,ink})=>{
    haft(2,10,'2','4');line(2,13,5,10,'D');line(3,13,6,10,'B');
    ring(11,4,3,3,'1234',0);line(9,3,12,6,'C');line(8,4,11,7,'D');
    path('p',1,7,5,4,4,7,7,5);gem(12,3);ink(7,8,'q');
  },'503350 86604a cb9153 f8cd79 56e7de e7ffff'),
  inkwell:art('archive',({plate,box,path,ink,shape,line,gem})=>{
    plate(1,8,11,6);box(2,10,9,3,'1');plate(3,6,7,3,gold);box(4,6,5,1,'1');
    shape(8,1,'....kww ..kkwwj .kjwwjh .jwwjh. jwwjjh. jwjjh.. hjh.... hh.....');
    line(6,9,13,2,'C');ink(3,9,'k');path('p',2,11,4,12,8,12);gem(10,10);
  }),
  aster:art('archive',({shape,path,line,gem,ink})=>{
    shape(1,3,'k..........jk. kjhj......jwj. jkwwk....jwk.. .hkkwk..jwwk.. ..hkkkwwwwh... ...hjkkwkj.... .....jwwh..... ......hkh..... .......jh.....');
    path('C',1,4,4,6,8,8,11,7,13,4);path('k',8,9,9,13,11,14);
    gem(4,6);gem(8,8,'Dw');gem(12,5);ink(7,2,'p');ink(5,12,'p');
  })
};
