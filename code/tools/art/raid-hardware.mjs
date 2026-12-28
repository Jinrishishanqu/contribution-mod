// Model space is in sixteenths. Model centre is at (4,4,4), just like the shared head mesher.
export function hardware(kind, mirror=false) {
  const blocks=new Map();
  function box(x,y,z,w,h,d,paint) {
    for(let u=0;u<w;u++)for(let v=0;v<h;v++)for(let t=0;t<d;t++){
      const point=[mirror?7-x-u:x+u,y+v,z+t],value=typeof paint==='function'?paint(u,v,t):paint;
      if(value!=='.')blocks.set(point.join(','),{point,value});
    }
  }
  function sign(x,y,z,rows,d=1){
    for (const [i,row] of rows.split(' ').entries()) box(x,y+i,z,row.length,1,d,a=>row[a]);
  }
  switch(kind){
    case 'vault':
      box(-3,0,0,14,9,8,(i,j,k)=>i===0||i===13||k===0||k===7?j===0||j===3||j===8?'C':'2':j===4?'1':'3');
      box(-2,-1,1,12,1,6,'2');
      box(0,-2,2,8,1,4,'A');
      for(const x of [-3,8]){
        box(x,0,-1,3,9,10,(u,v)=>u===2?'B':v===2||v===6?'D':'A');
        box(x,8,0,3,2,8,'1');
      }
      sign(0,1,-1,'23333332 212CC212 21DppD12 2BCpqCB2 222AA222 12133121');
      box(3,4,-2,2,2,1,'D');
      break;
    case 'dispatch':
      box(-3,6,0,14,2,8,(i,j,k)=>k===0||k===7||j?'A':'D');
      box(1,4,1,6,2,6,'2');
      box(2,2,2,4,2,4,'B');
      sign(-3,-5,3,'...23......23. ...2C....23C2. ...3BC3333B2.. ..0044pqqp22.. 0A3444p3332220 .1CDDDCBAA101. ...22334322... ...3B2..3B2... ..321....322..',2);
      box(3,-3,-1,2,3,3,'C');
      box(3,-2,-3,2,1,6,'q');
      break;
    case 'forge_desk':
      box(-3,6,-1,14,3,10,(i,j)=>j===0?'3':j===1?'A':'1');
      box(0,3,1,8,3,6,'2');
      box(-3,0,0,14,3,8,(i,j)=>j===0?'4':i===0||i===13?'3':'2');
      for(const x of [-2,8])box(x,-2,2,2,2,4,'C');
      sign(-2,-6,2,'C...p...q..B BC..q..pp.BC BCCpCCDDDCBA .1221222211.',3);
      frontMark();
      break;
    case 'depot':
      box(1,-2,1,6,11,6,(i,j)=>j===0||j===8?'A':'2');
      box(0,0,0,8,6,8,(i,j)=>j===0?'4':j===4?(i%4<2?'C':'1'):'3');
      box(1,8,1,6,3,6,'A');
      box(2,10,2,4,2,4,'D');
      sign(1,1,-1,'112211 2qppq2 2pppp2',2);
      break;
    case 'frost':
      sign(-2,-4,3,'.........p. ........4p. .......4q3. ......4qp2. .....4pp31. ....4qp320. ...4qp310.. ..4q4321... .4qp421.... .24421..... ..112......',3);
      box(0,3,2,6,3,5,(i,j)=>j===0?'D':'B');
      sign(1,6,3,'2223 1221 .21. .1.',3);
      break;
    case 'forge':
      box(1,-3,1,6,12,6,(i,j,k)=>j%5===0?'3':k===0?'p':'A');
      for(let i of [0,6])box(i,-1,0,2,9,8,(u,j)=>j===7?'C':j===0?'B':'2');
      box(2,-2,2,4,1,4,'0');
      sign(2,0,0,'1pp1 2qp2 1111 3223 1pp1 2qp2 1111');
      break;
    case 'grove':
      sign(-2,-4,2,'.......D.. .....3433. ...D332332 ..43213132 ..32p31132 .33213212. .3221122.. .211221... ..221..... ..B....... .C........ B.........',3);
      sign(1,1,1,'..4q4 .4pp2 4312. 321..');
      break;
    case 'dune':
      sign(-1,-4,2,'....CC.... ...CDDC... ..CB33BC.. .CA3pp3AC. CB2pDDp2BC C13DqqD31C B12pDDp21B .A23pp32A. ..B3333B.. ...B22B... ....CC.... ....AA.... ....33.... ....CC....',4);
      break;
    case 'reef':
      sign(-2,-4,3,'........D.. .......CC.. ......CB2.. ...D.CCB2.. ...CCB323.. ..CBB3422.D .DBB3pp32CC .BB3pqp23C. BB233323C.. 133223AB... 12122BA.... .11321..... ..121......',3);
      box(3,3,2,3,3,1,'p');
      break;
    case 'bloom':
      box(3,-4,3,2,3,2,'D');
      box(0,-1,0,8,2,8,'1');
      box(1,1,1,6,6,6,(i,j,k)=>i%5===0&&k%5===0?'A':j%5===0?'C':j%2?'q':'p');
      box(0,7,0,8,2,8,'2');
      box(3,9,3,2,3,2,'C');
      box(2,11,2,4,1,4,'A');
      break;
    case 'archive':
      sign(-3,0,1,'2222......2222 133322..223331 13344322344331 12433411433421 12344311434321 12433411343421 12444411444421 12222222222221 .11ABA00ABA11.',4);
      sign(0,-5,3,'...DD... ...qq... ..CppC.. .DppppD. CqqqqqqC .DBBBBBD',2);
      break;
    default: throw Error('No attachment for '+kind);
  }
  function frontMark(){sign(1,2,-1,'BCCCCB A3pp3A .1221.');}
  return {blocks,at:(x,y,z)=>blocks.get([x,y,z].join(','))?.value??'.'};
}
