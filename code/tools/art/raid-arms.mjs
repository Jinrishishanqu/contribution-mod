import {art,steel,gold} from './raid-pixels.mjs';
import {palette} from './raid-bones.mjs';

// Hand ink the edges of narrow shafts. Automatic outlines thicken the grip and arrow.
const chart=(theme,rows)=>({colors:palette(theme),rows:rows.trim().split('\n')});

// The three custom swords deliberately differ in length, negative space and guard.
// The stock patrol blade is short, unlit and wrapped at the hilt.
export const arms={
  knife:art('depot',({haft,path,line,shape})=>{
    haft(1,6);line(5,9,11,3,'h');line(6,9,12,3,'j');line(6,8,11,3,'w');
    line(7,9,11,5,'h');shape(3,8,'C2. .C2. ..C2. ...C2 ....D');
    shape(1,12,'h.2 Dj. .2.');
  }),
  arrows:chart('depot',`
................
................
............jkw.
..........jkkj0.
..........hjjh0.
..........c0h0..
.........c0.0...
........c0......
.......c0.......
......c0........
.....c0.........
...DC0..........
..DkB0..........
..0C0...........
...0............
................
`),
  pulse:art('depot',({haft,shape,gem,path,line})=>{
    haft(1,10,'2','j');
    shape(4,1,'.jjh..... jkkjh.... h2C2jh... 12DC2jh.. .12C23jh. ..12321jh ...122C2j ....12DC2 .....12C2 ......121');
    path('D',5,3,6,2,8,4);line(11,9,13,7,'D');gem(9,6);shape(1,12,'C2. .C2 ..D');
  }),
  spark:art('depot',({haft,shape,path,ink,gem})=>{
    haft(2,6,'1','C');
    shape(5,1,'.......kq. ......kq3. .....kq31. ....kq3h.. ..kqp01... .kqq3..... .1qh32.... jpq31..... hq31......');
    path('D',3,6,3,9,6,12,9,12);path('A',4,6,5,9,7,11,9,11);
    gem(6,9);ink(14,1,'q');shape(1,12,'D2. Cp2 .21');
  }),
  forge:chart('forge',`
.........000....
........0qpC0...
.......0qDCB00..
......0qDCB1h0..
.....0qDCA13j0..
.....0pCA1Cp10..
......0B110A300.
.......0d00h10..
......0c0.00....
.....0B0........
....0b0.........
...0c0..........
..0C0...........
.0b0............
.00.............
................
`),
  frost:art('frost',({haft,shape,line,path,gem})=>{
    haft(1,6,'2','j');
    shape(4,1,'.......kkqw .....kkqwp. ....kpqqp3. ...kqpqj3.. ..kqp133... ..pqk23.... .pqh1...... kqj1....... h3h........');
    path('4',2,6,4,8,7,11,10,12);path('j',3,7,4,9,7,12,8,14);
    gem(5,10);shape(1,12,'3. p4 .3');
  }),
  siphon:art('grove',({haft,shape,gem,ink,path})=>{
    haft(1,6,'a','d');
    shape(4,1,'.....CDDDDD ....DCB..C. ...DC1..A.. ..DC2..B... ..C31.BC... .DB1.BC.... .C31BC..... B321C...... 11CB.......');
    path('C',3,6,3,9,6,12,9,12,10,10);
    gem(5,9);ink(2,13,'p');ink(8,5,'p');
  },'75324d af333d f55543 ffb16a e45362 ffd8ad'),
  repel:art('reef',({haft,shape,gem,line,ink})=>{
    haft(1,11,'2','j');
    shape(3,1,'kkjhhh..... .jkkkjhh... ...jhhkjh.. .....1C2jh. ....h2CC2jh ....12DC21k .....1221.k ..........j');
    line(3,9,6,12,'B');line(4,8,7,11,'D');
    gem(9,6);ink(1,13,'C');ink(2,14,'D');
  }),
  anchor:chart('reef',`
.......00.......
......0kk0......
.....0k00j0.....
.....0300h0.....
....00043000....
...0jkppkkjh0...
....000kh000....
..0...0k20...0..
.0k0..0k20..0k0.
0jkj0.0k20.0jkj0
0h030.0p20.030h0
.0jk000k2000jj0.
..0jkk34p3jjh0..
...00h3p23h00...
.....003200.....
.......00.......
`),
};

export const shots={bow:'depot',echo:'archive',bloom:'forge',tow:'reef',rain:'grove',
  rail:'depot',silence:'archive',wasp:'grove'};

function bow(key,stage){
  const pull=[0,1,3,5][stage];
  return art(shots[key],({ink,line,path,gem,shape,box})=>{
    let peak=13-(stage>=2?1:0),notch=7+pull;
    let top=stage===3?3:2;
    path('h',peak,top,notch,notch,top,peak);
    if(stage){
      line(notch,notch,2,2,'j');
      line(notch,notch-1,3,2,'e');
      shape(1,1,'kkk khh kh.');
      ink(notch+1,notch-1,'C');ink(notch-1,notch+1,'C');
    }
    const colors=key==='bow'?['b','d','e']:['2','3','4'];
    // Mirror around the arrow line so the grip and nocking point stay registered.
    for(const flip of [0,1]){
      function at(x,y,c){if(flip)ink(y,x,c);else ink(x,y,c);}
      function draw(k,...coords){
        path(k,...(flip?coords.map((_,i)=>coords[i^1]):coords));
      }
      draw(colors[0],5,5,8,2,11,2,peak,top);
      draw(colors[1],6,6,9,3,11,3,peak,top+1);
      draw(colors[2],6,5,9,2,11,2);
      at(peak,top,'C');at(peak+1,top,'D');
      if(key==='echo'){
        draw('C',7,3,9,1,10,1);at(9,3,'p');at(11,3,'q');draw('p',12,2,14,1);
      }else if(key==='bloom'){
        draw('B',7,4,9,2,10,4,11,4,13,2);at(8,2,'C');at(8,1,'q');at(10,2,'p');
      }else if(key==='tow'){
        draw('k',8,4,10,3,13,3,14,1);draw('C',10,2,11,1,12,1,13,2);at(10,4,'p');at(8,3,'p');
      }else if(key==='rain'){
        draw('3',8,4,8,1,10,1);draw('C',9,3,11,1,14,1);at(8,2,'p');at(12,2,'q');
      }
    }
    line(4,7,7,4,'1');line(5,7,7,5,'b');line(4,6,6,4,key==='bow'?'e':'D');
    if(key!=='bow')gem(5,5);
    if(stage>0)ink(1,1,key==='bow'?'k':'q');
  });
}
function crossbow(key,stage){
  return art(shots[key],({line,path,ink,plate,gem,shape})=>{
    const n=[7,8,10,12,12,12][stage];
    path('j',2,12,n,n,12,2);
    for(const i of [-1,0,1])line(3+i,3,13+i,13,['j','2','1'][i+1]);
    line(7,7,13,13,'B');line(10,9,14,13,'C');line(12,14,14,12,'2');
    for(const flip of [0,1]){
      const stroke=(k,...v)=>path(k,...(flip?v.map((_,i)=>v[i^1]):v));
      stroke('1',4,4,7,2,10,1,13,2,14,4);
      stroke('3',5,5,7,3,10,2,13,3);
      stroke('4',5,4,8,2,11,2);
      stroke('C',12,2,13,3,14,3);
      if(key==='wasp'){
        stroke('D',8,4,9,2,10,2,10,4);stroke('B',7,5,10,5);stroke('p',9,3,9,4);
      }else if(key==='silence'){
        stroke('h',5,2,6,1,9,1,10,2);stroke('p',6,2,8,2);stroke('C',8,4,11,4);
      }else{
        stroke('k',5,3,10,8);stroke('p',6,3,10,7);stroke('C',6,4,7,5);
      }
    }
    plate(4,4,4,4,steel);gem(5,5);
    if(stage>=4){
      line(2,2,10,10,'d');line(3,2,10,9,'k');
      if(stage===4)shape(1,1,'kww khk wk.');
      else shape(1,1,'CDDD qCCD CCCB DBBB');
      ink(8,9,'p');ink(9,8,'q');
    }else if(stage>0)ink(n,n,'p');
  },key==='wasp'?'6b3420 c4772e e6b331 ffe98a f8bc2e fff9bc':undefined);
}
export function frames(key,base) {
  const cross=base==='crossbow';
  return Array.from({length:cross?6:4},(_,i)=>cross?crossbow(key,i):bow(key,i));
}

export function compass(frame){
  return art('depot',({ink,ring,box,plate,line})=>{
    const x=8,y=8,angle=frame*Math.PI/16,dx=Math.sin(angle),dy=-Math.cos(angle);
    plate(5,1,7,4,gold);ring(x,y,6,6,steel,0);ring(x,y,5,5,'1122',0);ring(x,y,6,6,gold,.84);
    for(let i=0;i<4;i++)ink(x+5*Math.sin(i*Math.PI/2),y-5*Math.cos(i*Math.PI/2),'k');
    line(x,y,x-dx*3,y-dy*3,'j');
    line(x,y,x+dx*4,y+dy*4,'p');
    ink(x+dx*4,y+dy*4,'q');ink(x,y,'D');
    ink(x+dx*2+dy,y+dy*2-dx,'p');ink(x+dx*2-dy,y+dy*2+dx,'p');
  });
}
