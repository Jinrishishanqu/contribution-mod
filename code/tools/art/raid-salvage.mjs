import {art,steel,gold,cloth,hide} from './raid-pixels.mjs';

// Machine parts remain identifiable at hotbar scale. Each functional silhouette
// shows the thing the player might use: a chip has pins, a fuse has two end caps.
export const salvage={
  cable:art('depot',({path,ink,line})=>{
    path('1',1,12,4,12,6,10,6,8,9,5);
    path('3',1,11,4,11,5,10,5,8,8,5);
    path('h',2,13,4,13,7,10,7,8,9,6);
    line(8,5,10,3,'C');line(9,6,12,5,'D');line(10,7,12,7,'B');
    path('A',2,6,3,5,3,3,5,1);path('C',3,6,4,5,4,3,6,1);line(2,6,1,8,'D');ink(4,6,'q');
  }),
  bolt:art('depot',({haft,shape,line,ink})=>{
    haft(2,10,'h','k');
    for(let i=2;i<8;i+=2)line(i-1,14-i,i+1,16-i,'j');
    shape(7,1,'..hjkk. .hjjkkj hkh11kh kj1hj1h kjj11jh .hjjjh. ..hhh..');
    ink(10,4,'0');
  }),
  belt:art('depot',({ring,plate,line,ink})=>{
    ring(7,7,6,4,hide,.55);ring(7,10,6,3,hide,.69);line(1,7,1,10,'b');line(13,7,13,10,'a');
    for(let i=4;i<11;i+=2)ink(i,11,'k');
    plate(9,8,5,5,steel);line(10,10,12,10,'b');
  }),
  rust:art('forge',({ring,ink,box})=>{
    ring(8,8,6,6,steel,.42);ring(8,8,5,5,hide,.67);ring(8,8,3,3,steel,.56);
    for(let i=0;i<8;i++){
      let x=Math.round(8+4*Math.sin(i*Math.PI/4)),y=Math.round(8+4*Math.cos(i*Math.PI/4));
      ink(x,y,i%2?'c':'j');
    }
    box(3,5,2,2,'B');box(9,12,2,2,'b');ink(4,6,'d');
  }),
  fuse:art('reef',({line,shape,path})=>{
    line(2,10,10,2,'k');line(5,13,13,5,'h');line(3,10,10,3,'4');
    path('p',4,11,6,9,8,10,7,7,9,8,10,5,12,4);
    shape(9,1,'..jk.. .kkjj. hkjhhj .hhkhh ..hjh1 ...h1.');
    shape(1,9,'..kj.. .kjjh. kjkhhj hhhh11 .1hh1. ..11..');
  }),
  seal:art('reef',({ring,ink,line})=>{
    ring(7,7,6,5,'1hhh',.53);ring(7,8,6,5,'1123',.60);ring(7,8,5,4,'h332',.72);
    line(8,4,10,5,'j');line(5,12,8,12,'3');ink(11,10,'4');
  }),
  ticket:art('depot',({shape,box,ink})=>{
    shape(1,4,'bcccccccccccb. cDDDDDDDeDdDC. ceeebbbeeDeeC. .bbcaceeeBbd.. .eebbaeeeBee.. .beeeeeeebba.. ceccceecedddC. cDDDCDDDdDdDC. bbbbbbbbbbbba.');
    box(2,5,1,7,'B');ink(12,8,'1');
  }),
  spool:art('forge',({plate,box,line,path})=>{
    plate(3,2,10,3,steel);plate(3,11,10,3,steel);box(4,5,8,6,'B');
    for(let y=5;y<11;y+=2)line(5,y,11,y+1,'C');
    line(5,5,5,10,'D');path('C',11,10,14,8,14,5);
  }),
  gauge:art('depot',({ring,line,plate,ink})=>{
    plate(6,11,4,4,gold);ring(8,7,6,5,steel,0);ring(8,7,5,4,'hkkw',0);
    for(let x=5;x<=11;x+=2)ink(x,x===5||x===11?5:4,'1');
    line(7,8,11,5,'B');ink(8,7,'0');ink(7,9,'h');
  }),
  valve:art('forge',({ring,line,plate,ink,box})=>{
    plate(2,8,12,5,steel);box(5,7,6,5,'j');box(4,6,8,2,'1');
    ring(8,6,6,4,'ABBC',.63);line(3,5,12,7,'C');line(6,9,10,3,'C');plate(6,4,4,4,gold);
    line(7,5,8,5,'k');
  }),
  clamp:art('depot',({path,plate,line,box})=>{
    path('h',10,4,10,2,2,2,2,12,10,12,10,10);path('j',11,4,11,3,3,3,3,13,10,13);
    plate(1,4,4,7,steel);line(9,5,9,12,'k');line(7,6,12,6,'C');line(7,12,12,12,'C');
    box(8,2,4,2,'B');
  }),
  shard:art('frost',({shape,line,ink})=>{
    shape(2,1,'.......pkk.. .....pqwk... ...pqqwj4... ..kqqj43.... .kqwj43..... .kjj4433.... .j34p333.... .h3pp2...... .h3p21...jk. .h321...jj.. .h21....h... .h1......... .1..........');
    ink(8,8,'p');
  }),
  gear:art('depot',({ring,box,ink})=>{
    for(let i=0;i<8;i++){
      let x=Math.round(7+5*Math.cos(i*Math.PI/4)),y=Math.round(7+5*Math.sin(i*Math.PI/4));
      box(x-1,y-1,3,3,'h');box(x-1,y-1,2,2,'j');
    }
    ring(7,7,5,5,steel,.32);ring(7,7,3,3,gold,.55);ink(5,5,'w');
  }),
  rotor:art('frost',({plate,ring,shape,gem})=>{
    plate(2,2,12,12,steel);ring(8,8,5,5,'1112',0);
    shape(3,3,'....jjk... ....hjkj.. ....hh.... .hk..h..jk jkjhCChhkk kjhjCCjjk. kj..j..hh. ....hh.... ..jkjh.... ...kjh....');
    gem(8,8);
  }),
  die:art('forge',({plate,box,line,shape,ink})=>{
    plate(2,7,12,6,steel);plate(2,4,12,5,cloth);box(4,6,8,4,'1');
    shape(5,5,'hkkkkh hj11jh kjCCjk kjCCjk hj11jh hkkkkh');
    line(2,4,4,2,'k');line(4,2,13,2,'j');line(4,3,13,3,'h');ink(11,11,'D');
  }),
  relay:art('depot',({plate,box,path,line,ink})=>{
    for(let i=3;i<13;i+=3)box(i,11,1,4,'d');
    plate(2,3,12,9,steel);plate(4,5,4,5,gold);
    path('1',8,4,11,6,11,9,9,9);line(5,7,10,4,'k');ink(10,8,'p');
  }),
  radio:art('grove',({plate,box,line,ink,shape})=>{
    plate(3,4,10,10,cloth);line(4,1,4,5,'h');box(9,3,2,2,'h');box(5,6,6,3,'1');line(6,7,9,7,'p');
    for(let i=5;i<=9;i+=2)line(i,10,i,12,'h');
    ink(10,11,'C');
  }),
  pump:art('reef',({box,ring,path,plate,line,ink})=>{
    plate(2,11,12,3,steel);plate(4,3,6,9,cloth);ring(8,9,4,4,steel,0);ring(8,9,3,3,cloth,.35);
    path('j',2,8,2,3,6,3);line(8,5,13,5,'j');box(12,4,2,3,'h');ink(8,9,'p');
  }),
  lens:art('frost',({ring,line,ink,plate})=>{
    ring(7,9,6,5,steel,0);ring(7,8,6,5,gold,0);ring(7,8,5,4,cloth,0);
    line(3,8,7,4,'p');line(5,9,9,5,'q');line(7,10,9,8,'p');ink(11,11,'k');
  }),
  solenoid:art('forge',({plate,line,path,box,ink})=>{
    plate(2,9,12,5,steel);
    for(let x of [3,9]){
      plate(x,3,4,9,cloth);
      for(let i=4;i<=10;i+=2)line(x,i,x+3,i,'C');
      box(x+1,2,2,2,'j');
    }
    path('D',4,2,4,1,10,1,10,2);line(7,7,8,7,'p');
  }),
  cell:art('grove',({box,plate,line,shape})=>{
    plate(4,3,8,11,steel);plate(6,1,4,3,hide);box(5,5,6,7,'1');
    for(let i=0;i<3;i++)box(6,6+i*2,4,1,i===0?'4':'p');
    shape(7,1,'ww');
  }),
  motor:art('depot',({plate,box,ring,line,shape})=>{
    plate(2,4,12,8,cloth);plate(5,2,5,4,gold);box(12,6,3,4,'j');
    for(let x=7;x<=11;x+=2)line(x,6,x,10,'h');
    ring(5,8,4,4,steel,0);ring(5,8,2,2,cloth,.3);line(2,8,5,8,'k');box(6,12,7,2,'h');
  }),
  pcb:art('reef',({plate,line,path,box,ink})=>{
    plate(2,2,12,12,cloth);path('D',4,3,4,7,8,11,10,11,11,12);
    path('j',12,4,10,4,9,5,9,8,11,8);line(3,11,6,11,'p');
    plate(6,5,4,4,steel);box(7,6,2,2,'1');ink(4,4,'q');for(let i=3;i<=11;i+=2)ink(i,13,'D');
  }),
  watch:art('bloom',({ring,box,plate,ink,path})=>{
    ring(8,2,2,1,gold);box(7,3,3,2,'B');
    ring(8,9,5,5,gold,0);ring(8,9,4,4,'hkww',0);
    path('1',8,6,8,9,10,10);ink(8,9,'C');ink(5,9,'h');ink(11,9,'h');ink(8,12,'h');
  }),
  chip:art('archive',({plate,line,box,gem})=>{
    for(let i=4;i<=12;i+=2){line(1,i,14,i,'C');line(i,1,i,14,'D');}
    plate(3,3,10,10,steel);plate(5,5,6,6,cloth);gem(8,8);
  }),
  drive:art('depot',({plate,box,ring,line,ink})=>{
    plate(2,2,12,12,steel);plate(3,3,10,10,cloth);
    ring(8,7,4,4,'hjkk',0);ring(8,7,2,2,steel,.44);
    line(4,11,8,8,'C');line(4,10,8,7,'D');ink(11,11,'p');
  }),
  crystal:art('archive',({shape,path,ink})=>{
    shape(2,1,'.....q...... ....pqp..... ...pqw4..... ...p443..... k..p433..p.. kw.4432.pkq. .kj43322pq4. .4p4332p43.. ..4pp2p432.. ..233p331... ...23331.... ....212..... .....1......');
    path('D',4,11,7,13,11,10);
  }),
  gyro:art('dune',({ring,box,line,gem,path})=>{
    ring(8,8,6,6,gold,.8);ring(8,8,4,6,steel,.73);ring(8,8,6,3,cloth,.72);
    line(8,1,8,14,'C');gem(8,8);
  }),
  core:art('depot',({shape,gem,ink,box})=>{
    shape(2,1,'...jkkkkj... .kj22pp22jk. j2233333322j k3phhhhhhp3k k3h1CCCC1h3k k3h100001h3k k3h1CCCC1h3k j3h111111h3j j3phhhhhhp3j h3333322333h .h23pppp32h. ..hhhjjhhh..');
    ink(4,5,'q');ink(11,5,'q');
  }),
  cache:art('depot',({plate,box,line,shape,ink})=>{
    plate(1,4,14,9,hide);box(2,6,12,2,'B');line(5,5,5,11,'D');line(11,5,11,11,'D');
    shape(6,3,'..kwwk .kwwkj kwwkj. kkkj..');box(7,8,3,3,'C');ink(8,9,'p');
  })
};
