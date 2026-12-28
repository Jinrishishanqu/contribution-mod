// Coordinates start at the upper left front corner of an 8-pixel head.
// The same unit is used for face plates, horns, suspended hardware and UVs.
export const masks = {
  depot: {
    base:'273146 495467 75879a a3b4b3',
    trim:'7c321a ce571d f59220 ffce54',
    light:'2fc6b8 a7ffdf',
    face:'3433333343 2333333332 AABCCCBBAA 0A000000A0 10pqqqqp01 1200000021 223A22A322 2323002323 0133003310',
  },
  frost: {
    base:'162957 24447c 3666a6 82b8dc',
    trim:'67527c a77d65 d6a967 fee3aa',
    light:'4ad6fa deffff',
    face:'2112332112 11ABCCBA11 1B233332B1 0100110010 10pq00qp01 2301CC1032 12A1BB1A21 01B1AA1B10 0112222110',
  },
  forge: {
    base:'352633 55414b 7a5a58 b78670',
    trim:'82221b c34421 f47818 ffb528',
    light:'ff9b17 fff198',
    face:'3322222233 2332112332 1223113221 011BCCB110 10qp00pq01 310A00A013 A10pppp01A B20qppq02B 0210000120',
  },
  grove: {
    base:'2f4234 416040 729342 b2c565',
    trim:'5a3830 8a4f2c bd7837 edbf67',
    light:'c4eb49 fbffaf',
    face:'2B3C22C3B2 2BB1CC1BB2 A23133132A B1A2112A1B 10pqBBqp01 2201CC1022 13A0BB0A31 02B1001B20 001BAAB100',
  },
  dune: {
    base:'172447 113e62 196d86 3fa5a4',
    trim:'96502e c87b34 f4b749 ffe391',
    light:'6cd2ed dbffff',
    face:'2CADCCDAC2 1CB0pp0BC1 2CBAqqABC2 1CBBAABBC1 2C0q00q0C2 1CBA00ABC1 2CBCBBCBC2 1CAB00BAC1 21ABCCBA12',
  },
  reef: {
    base:'142b42 194861 1f8189 63bfaf',
    trim:'7e3867 b84d78 ee8592 ffcabc',
    light:'50e9d4 dafff1',
    face:'1133333311 1232CC2321 23A1pp1A32 12B3003B21 10qq00qq01 1A01BB10A1 22B1AA1B22 12C0000C21 0112332110',
  },
  bloom: {
    base:'351e39 542342 963655 db5266',
    trim:'894138 c75935 fb9238 ffdc74',
    light:'ffd187 fffdc9',
    face:'1B112211B1 232C33C232 A233CC332A B0B0000B0B 10pq00qp01 2100110012 13C1001C31 02BB00BB20 001C33C100',
  },
  archive: {
    base:'221f47 393473 5c53aa 967de4',
    trim:'76503d ac713f daa457 ffe29c',
    light:'81e8fe f9fffd',
    face:'1222332221 21ABCCBA12 2A310013A2 1B00pp00B1 2C0pqqp0C2 1B00pp00B1 2A310013A2 21ABCCBA12 0122332210',
  },
};

export function colors(spec) {
  const values=('11141f '+spec.base+' '+spec.trim+' '+spec.light).split(' ');
  return Object.fromEntries([...'01234ABCDpq'].map((c,i)=>[c,parseInt(values[i]+'ff',16)]));
}

function grid(){
  const blocks=new Map();
  const key=(x,y,z)=>[x,y,z].join(',');
  function box(x,y,z,w,h,d,paint) {
    for(let u=0;u<w;u++)for(let v=0;v<h;v++)for(let t=0;t<d;t++){
      const point=[x+u,y+v,z+t], value=typeof paint==='function'?paint(u,v,t):paint;
      if(value!=='.')blocks.set(key(...point),{point,value});
    }
  }
  function front(x,y,z,rows,depth=1){
    for (const [i,row] of rows.split(' ').entries()) box(x,y+i,z,row.length,1,depth,a=>row[a]);
  }
  function pair(x,y,z,rows,depth=1){
    front(x,y,z,rows,depth);
    for(const [j,row] of rows.split(' ').entries())front(8-x-row.length,y+j,z,[...row].reverse().join(''),depth);
  }
  return {blocks,box,front,pair,at:(x,y,z)=>blocks.get(key(x,y,z))?.value??'.'};
}

// Leave the villager's nose, eyes and face readable below the brim.
export function staffCap(id){
  const mesh=grid();
  const {box,front,pair}=mesh;
  if(id===0){
    // Vault clerk: violet pillbox cap, stitched gold band and inset keyhole.
    box(-1,-3,-1,10,5,10,(i,j,k)=>j===4?'1':j===3?'C':j===0?'3':k===0?'2':'1');
    box(0,-4,0,8,1,8,'2');
    front(2,-3,-2,'.CC. CqqC BC1B B00B');
    pair(-1,1,3,'B C B',2);
  } else if(id===1){
    // Dispatcher: copper peaked cap, sea-green compass and wing insignia.
    box(-1,-2,-1,10,4,10,(i,j)=>j===3?'0':j===2?'A':'2');
    box(-2,-3,-2,12,2,12,(i,j,k)=>j?'1':k===0?'B':'3');
    box(-1,1,-4,10,1,3,(i,j,k)=>k===0?'C':'0');
    front(-1,-3,-3,'....CC.... ..BCqqCB.. CBBCppCBBC ...ACCA...');
    pair(-2,1,2,'23 1C 11',3);
  } else {
    // Smith: folded goggles on a leather head wrap, riveted side pieces.
    box(-1,-2,-1,10,4,10,(i,j)=>j===3?'A':j===1?'1':'2');
    box(0,-3,0,8,1,8,'2');
    front(-1,-2,-2,'.CCC..CCC. BqqpBBqqpB BpppAApppB .AAA..AAA.');
    pair(-2,-1,1,'AB 0C 1A',3);
    box(2,-4,5,4,1,3,'1');
  }
  return mesh;
}

export function helmet(id,elite=false){
  const mesh=grid();
  const {box,front,pair}=mesh;
  const {face}=masks[id];
  if(face.split(' ').some(row=>row.length!==10))throw Error('Mask width '+id);
  box(-1,-1,-1,10,9,10,(i,j,k)=>j===0?(i===0||i===9||k===0||k===9?'3':'2'):
    (j===8?'1':k===1||k===8?'A':j===3?'B':j===5?'1':j===1?'3':'2'));
  front(-1,-1,-1,face);
  // A different rear crest keeps the facing of the combatant readable.
  front(1,1,8,'133331 21CC12 11BB11 21AA12 221122');
  pair(-2,2,1,'C BD A',3);
  if(elite){
    // Common rank mark and one cropped crest. No tall boss ornament.
    front(0,-2,0,'23BCCB32',2);
    front(-1,2,-2,'1223333221');
    pair(-2,4,2,'D B 1',2);
  } else switch(id){
    case 'depot':
      box(-2,-1,-3,12,1,11,(i,j,k)=>k===0?(i%4<2?'D':'1'):'B');
      box(0,-3,-1,8,2,9,(u,v,w)=>u===1||u===6?'C':v?'2':'3');
      front(2,-3,-2,'2DD2 2qq2 2pp2');
      box(-3,1,1,2,5,4,(i,j)=>j===0?'4':'2');
      box(10,-4,4,1,7,1,'3');
      box(10,-5,4,1,2,1,'p');
      pair(-2,5,-2,'32 A2 02',4);
      break;
    case 'frost':
      box(-3,-2,-2,14,2,11,(i,j,k)=>j===0?'3':k<2?'B':'2');
      box(-2,0,-4,12,1,5,(i,j,k)=>k===0?'C':'1');
      front(-2,-4,-3,'..22333322.. 2333BDDB3332 3223CqpC3223 22133CC33122',4);
      pair(-4,-4,2,'D CB .C2 .B3 ..B',2);
      pair(-2,4,5,'3B 2C B3 2p .3 .2',3);
      front(2,6,-2,'B11B C21C .11.');
      break;
    case 'forge':
      box(-1,-2,-1,10,1,10,'3');
      for(const x of [-3,8]) {
        box(x,-5,4,3,8,3,(i,j,k)=>j===0||j===3?'A':j===1?'C':'2');
        box(x+1,-6,5,1,2,1,'p');
      }
      front(1,-3,-2,'A2332A B3DD3B A3CC3A',7);
      front(1,4,-2,'230032 B0pp0B C0qq0C 212212');
      pair(-3,2,-1,'32 AC 2B 11',4);
      break;
    case 'grove':
      pair(-7,-7,2,'.C...B.. .B..AB.. .BB.B... ..BBB.C. C..BB.B. BB..BBB. .BBBBBA. ...AABB. .....AB.',2);
      pair(-6,-5,1,'33 243 .31',2);
      pair(-4,1,0,'.342 2321 21B1 .2A. .21. ..2. ..3.',4);
      box(1,-3,2,6,2,5,'2');
      front(1,-4,-1,'..34.. .3322. 243342 132221',3);
      front(3,2,-2,'CC pD AC',2);
      break;
    case 'dune':
      pair(-4,-1,1,'..CB .CBA .C21 .C32 BC21 BC32 BC21 BC32 BC21 BC32 BC21 CCBA',6);
      pair(-3,1,-2,'..B .AC .C2 .C1 BC2 BC1 BC2 BC1 BC2 CB1',3);
      box(-1,-2,-1,10,2,10,(i,j)=>j?'B':'C');
      front(0,-7,1,'..CCCC.. .CB00BC. CB0CC0BC C0DqqD0C C0DppD0C CB0BB0BC .CB00BC. ..CCCC..',2);
      front(3,6,-2,'CC 22 BA 21 CB');
      break;
    case 'reef':
      pair(-6,-5,2,'...C.. ..DC.. .CDCB. .CBDC. .BBpB. C.BB3. CB.B2. .CB23. .AB32. ..A21.',3);
      pair(-3,2,5,'D2 C3 B2 A1 32 21 .p .q',3);
      front(0,-4,-1,'...DC... ..DCBB.. .DCppBA. 3CqpBBB3 23BCCB32',4);
      front(2,4,-2,'2BB2 2pp2 1221',2);
      break;
    case 'bloom':
      box(-4,-1,-4,16,1,16,(i,j,k)=>i<1||k<1||i>14||k>14?'A':(i+k)%3?'1':'2');
      box(-2,-2,-2,12,1,12,'2');
      box(0,-3,0,8,1,8,'3');
      box(2,-4,2,4,1,4,'C');
      pair(-4,0,1,'.B. .B. .B. 1B1 BpB CqC BpB 1A1 .B. .C.',2);
      front(0,1,-2,'CC2112CC .BC33CB.');
      break;
    case 'archive':
      pair(-5,-5,3,'...C... ..BC... .CA.... .C...D. CB..BB. C...B.. C..B... C..C... C..B... CB..B.. .C...B. .BC.... ..AB... ...C...',1);
      front(0,-5,3,'BBCCCCBB',1);
      front(2,-4,-1,'.CC. CppC .CC.',2);
      front(-2,0,-2,'C12......21C .CB......BC. ..AB....BA.. ...2B..B2... ...2C..C2... ..AB....BA.. .CB......BC. C12......21C');
      box(3,7,0,2,2,2,'C');
      break;
    default:throw Error(id);
  }
  return mesh;
}
