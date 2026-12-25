// Positions are measured from the upper left corner of an 8px skin face.
// y increases downwards, z towards the back. Hats clear the outer skin layer.
export function head(id) {
  const blocks=new Map();
  const key=(x,y,z)=>x+','+y+','+z;
  function box(x,y,z,w,h,d,col){
    for(let i=0;i<w;i++)for(let j=0;j<h;j++)for(let k=0;k<d;k++){
      const point=[x+i,y+j,z+k], value=typeof col==='function'?col(i,j,k):col;
      if(value!=='.')blocks.set(key(...point),{point,value});
    }
  }
  function mask(x,y,z,s,d=1){
    s.split(' ').forEach((row,j)=>box(x,y+j,z,row.length,1,d,i=>row[i]));
  }
  function pair(x,y,z,s,d=1){
    mask(x,y,z,s,d);
    s.split(' ').forEach((row,j)=>mask(8-x-row.length,y+j,z,[...row].reverse().join(''),d));
  }
  function shell(top,sides,rim,depth=7){
    box(-1,-1,-1,10,1,10, (i,j,k)=>i===0||i===9||k===0||k===9?rim:top);
    box(-1,0,8,10,depth,1,(i,j)=>j===depth-1?rim:i===1||i===8?sides:top);
    for(let x of [-1,8])box(x,0,0,1,depth,8,(i,j,k)=>j===depth-1?rim:k===0||k===7?sides:top);
  }
  function brim(y,r,k,l){
    box(-r,y,-r,8+r*2,1,8+2*r,(i,j,z)=>
      (i===0||i===7+r*2)&&(z===0||z===7+r*2)?'.':i===0||z===0||i===7+r*2||z===7+r*2?k:l);
  }
  function circlet(col,k){
    box(-1,0,-1,10,1,10,(i,j,z)=>i===0||i===9||z===0||z===9?k:'.');
    mask(-1,0,-1,col);
  }
  // Nape emblems sit in the existing surface so they do not add another shell.
  function embroidery(y,rows){
    rows.split(' ').forEach((row,j)=>[...row].forEach((c,i)=>{
      const old=blocks.get(key(i,y+j,8));
      if(old&&c!=='.')old.value=c;
    }));
  }
  switch(id){
    case 'longyuan':
      shell('3','4','C');
      mask(-1,-1,-1,'D54455445D 45DEFFED54 3D466664D3 23D4DD4D32 3315445133 3Db0440bD3 24E3223E42 .D243342D. ..23DD32..');
      mask(1,3,-2,'542245 *6336* 255552 .D22D.');
      embroidery(0,'D..DD..D .D4554D. 25D66D52 .432234. .D3443D. 32.DD.23');
      mask(2,5,-3,'4334 1221 D33D');
      pair(-3,-6,1,'..F... E.D... DDE..F .DE.DE ..DDE. ...D4. ...23.',2);
      pair(-3,0,3,'D.. ED. .54 .43 .D2 .C. .C.',3);
      pair(-2,2,-2,'DDE. .D43 ..** ..32 .DD. .C..');
      break;
    case 'apiary':
      shell('6','4','2',6);
      box(-1,-2,-1,10,1,9,(i,j,k)=>k===3||k===6?'2':i===0||i===9?'5':'7');
      mask(-1,-1,-1,'5788888875 2246776422 2131111312 4........4 5........5 3........3 2........2');
      pair(-1,1,-2,'.777. 8dcca 7~*!4 6ba22 .231.');
      embroidery(0,'..7887.. 32E88E23 34E33E43 22E**E22 5..77..5');
      pair(0,-5,0,'88. 65. .2. .2. ..2',2);
      for(let x of [-2,9])box(x,0,2,1,4,4,(i,j,k)=>j===1||j===2?k===0||k===3?'3':'8':'2');
      break;
    case 'kiln':
      shell('3','2','5',8);
      mask(-1,-1,-1,'3455555543 D43233234D 3DC4444CD3 22DCCCCD22 42aabbba24 35CCDDCC53 22D3333D22 24D2222D42 122CCCC221');
      mask(0,1,-2,'.CDEEDC. D211112D E!~**~!D C344443C .12CC21. .3C33C3. .2D22D2. ..2112..');
      embroidery(0,'D445544D 21433412 1CD**DC1 2B2442B2 21211212 C1C11C1C B2B22B2B');
      box(2,5,-3,4,2,1,i=>'2c2c'[i]);
      for(let x of [-2,8]){
        box(x,-2,4,2,7,3,(i,j,k)=>j===1||j===5?'C':k===0?'5':'2');
        box(x,-3,4,2,1,3,(i,j,k)=>k===1?'1':'6');
        box(x,2,1,2,3,3,(i,j,k)=>k===1&&j===1?'E':'C');
      }
      break;
    case 'tundra':
      shell('7','5','8',7);
      mask(-1,-1,-1,'5788668875 6757887576 5546776455 4!*6886*!4 56.6776.65 7..7887..7 8........8 75......57 6........6');
      embroidery(0,'67899876 56877865 67466476 48655684 67977976 88677688 67888876');
      box(0,-2,0,8,1,8,(i,j,k)=>i===3||i===4?'6':'8');
      pair(-1,-5,0,'86.. 7a6. 8ab6 8775',3);
      mask(2,2,-3,'8778 9229 8118 .77.',2);
      pair(-2,2,0,'56 78 89 87 .5 67 .6',4);
      break;
    case 'jackal':
      shell('1','2','E',8);
      mask(-1,-1,-1,'D22333322D b212DD212b D321EE123D b1D2222D1b D1bD22Db1D b2!*22*!2b E32122123E b21122112b E.1D22D1.E');
      embroidery(0,'EbcDDcbE DbEccEbD cbEDDEbc DbDccDbD cbEccEbc DbEDDEbD EbEccEbE DEFEEFED');
      pair(-1,-7,1,'2... 32.. 3C2. 3BC2 3BC2 3222 1DD1',2);
      for(let x of [-2,8])box(x,0,-1,2,8,7,(i,j,k)=>j===7?'E':k%2===0?'c':'D');
      mask(2,3,-2,'3443 3223 2112 1121 .DD.',2);
      mask(2,5,-4,'2112 1001 .22.');
      mask(3,-2,-2,'EE *E DD bD EE');
      break;
    case 'kitsune':
      shell('d','4','c',5);
      pair(-1,-6,0,'d... d4.. d54. d544 dcd4 dccd',2);
      mask(-1,-1,-1,'cdddeedddc 4d4d55d4d4 d4ed44de4d dedd44dded d124dd421d 4!*1dd1*!4 d44deed44d .ced44dec. ..cddddc..');
      mask(2,4,-2,'deed d11d c44c .cc.');
      embroidery(0,'ccdeedcc d434434d 4D4554D4 d35EE53d d43dd34d');
      mask(1,1,9,'4D44D4 342243 .4..4. .E..E. .4..4.');
      pair(-2,1,2,'.EE E5D 4DD .4. .D. .4. .E.',2);
      box(1,-2,5,6,1,3,'4');
      break;
    case 'raven':
      shell('2','3','1',7);
      mask(-1,-1,-1,'3444554443 2345445432 3223443223 13~2222~31 1D*2442*D1 3112332113 23.2112.32 12..22..21');
      embroidery(0,'23344332 14355341 22455422 23244232 32322323 2D1221D2 13D11D31');
      mask(2,3,-2,'2332 5445 4334 .22.',2);
      mask(3,4,-4,'53 43 12',2);
      box(3,5,-5,2,2,1,j=>'32'[j]);
      pair(-3,-3,4,'6... 54.. .54. .435 .354 ..43 ..32 ..1.',3);
      pair(-2,1,1,'5.. 45. .34 .33 .22 .41',3);
      break;
    case 'morel':
      brim(-1,3,'F','8');
      box(-2,-3,-2,12,2,12,(i,j,k)=>
        (i===0||i===11)&&(k===0||k===11)?'.':
          (i===0||i===11?(k+1)%7<2:k===0||k===11?(i+j)%7<2:false)?'9':j?'C':'D');
      box(0,-5,0,8,2,8,(i,j,k)=>(i<2&&k>=3&&k<6||i>=4&&i<=5&&k<3||i===6&&k>5)?'9':j?'D':'E');
      circlet('8768888876','7');
      mask(5,-3,-3,'.8. ~*9 .!.');
      mask(1,-3,10,'..9 99. .8.');
      pair(-1,0,1,'76 87 67 .6 .7',3);
      break;
    case 'reef':
      shell('5','4','D',5);
      mask(-1,-1,-1,'5688998865 D684EE486D 6D57dd75D6 4.4!**!4.4 3..2EE2..3 4........4 D........D');
      embroidery(0,'46766764 36D77D63 43DEED34 5D3**3D5 D4.77.4D');
      pair(-4,-5,2,'...F... .E.E... .D.E.F. DDEDED. ..CDD.. ...D6.. ...34..',2);
      pair(-4,0,1,'8... 776. .876 ..75 ..64 ..D3 ...D',3);
      mask(2,-2,-2,'.89. 8ee8 8de8 .77.');
      break;
    case 'orrery':
      brim(-1,4,'D','3');
      box(-1,-3,-1,10,2,10,(i,j,k)=>j===1?'1':i%3===0?'5':'4');
      box(0,-5,0,8,2,8,(i,j,k)=>k%5===0?'4':'3');
      box(2,-7,1,5,2,5,(i,j,k)=>i===4?'2':'4');
      box(5,-8,2,4,2,3,'4');
      box(8,-7,2,2,2,2,'3');
      mask(8,-5,2,'EE E* .D',2);
      mask(1,-4,-2,'..F.. .E~D. E!*~b .D!D.');
      mask(1,-3,9,'...F.. ..F*F.');
      pair(-1,0,3,'42 32 2. 2.',5);
      break;
    case 'loaf':
      box(0,-4,0,8,4,8,(i,j,k)=>j===3?'8':k%3===0?'4':'6');
      mask(0,-7,-1,'7......7 787..787 64466446 65766756 6?6886?6 98722789 .888888.',3);
      pair(0,-2,-2,'78 98',3);
      box(8,-3,1,1,3,6,(i,j,k)=>k%3?'5':'4');
      box(8,-5,5,1,2,2,'8');
      break;
    case 'axolotl':
      box(0,-4,0,8,4,8,(i,j,k)=>j===3?'F':'E');
      mask(0,-5,-1,'DEEEEEED EFFEEFFE E?EEEE?E DEE22EED .FFFFFF.',3);
      pair(-3,-6,0,'C.. .DC ..D CDD ..D .DC C..',2);
      pair(-1,-2,3,'ED FE',2);
      box(3,-6,6,2,4,3,'D');
      box(3,-7,7,2,2,2,'F');
      break;
    case 'steam':
      circlet('BCCCBCCCCB','B');
      box(-1,1,8,10,1,1,'A');
      for(let x of [-1,8])box(x,1,0,1,1,8,'B');
      pair(-1,-2,-2,'.CDC. D6~bD E!*4C C342C .CBC.',2);
      pair(-2,0,2,'DC EE CB',3);
      break;
    case 'sprout':
      box(0,-2,0,8,2,8,(i,j,k)=>!j?((k+i)%3===0?'6':'4'):(k*5+i)%3===0?'c':'b');
      mask(-1,-8,3,'.......7.. .....67... 67..75..88 .5665..!*9 ...45...87 ....5...4.',2);
      break;
    case 'cavalier':
      brim(-1,3,'3','1');
      box(0,-7,0,8,6,8,(i,j,k)=>j===0?'3':j>3?'4':i===1||k===1?'3':'2');
      mask(2,-4,-1,'DEED D11D CDDC');
      mask(7,-9,0,'...d ..dc .d~* .cb. cba. ba.. a...',2);
      break;
    case 'kettle':
      box(0,-5,0,8,5,8,(i,j,k)=>j===4?'3':j===0?'5':i===1||k===1?'9':'7');
      box(1,-6,1,6,1,6,'6');
      box(3,-7,3,2,1,2,'2');
      mask(-4,-6,3,'12.. 87.. 687. .787 ..67',2);
      mask(8,-5,2,'22. .32 ..2 .32 22.',3);
      mask(-4,-9,3,'.* !. ..');
      mask(2,-4,-1,'.... .cc. cccc .bb.');
      break;
    default:throw Error(id);
  }
  return {blocks,at:(x,y,z)=>blocks.get(key(x,y,z))?.value??'.'};
}
