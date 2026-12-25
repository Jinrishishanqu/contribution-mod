// Original 32px sprites. Read the charts in screen coordinates. Each character is one
// texel. 0 is ink, 1-5 blade facets, 6-9 haft/inlay, a-d metal, * moving light.
const palettes = {
  tide:  '0c192d 123251 165377 138da2 56dfcf d8fff0 432d37 845545 d1895e ffdda0 284161 5085a0 9fcbd9 f8fbeb',
  solar: '211325 491b35 932938 d74522 ff9228 fff3a1 362536 623541 c47139 ffd46a 392e47 60506a b49188 ffe5b1',
  briar: '20162c 502442 902e59 d54a75 ff90a3 fff1d2 193740 246450 77b960 dbf58d 483047 996044 e6ab61 fff4b1',
  orbit: '0e112b 242055 45369a 7651df c692fc f9e5ff 1a294c 19558e 31c7e8 b6fffc 303361 65669d b8c3f1 f9fbff'
};
const key = '0123456789abcd';
const rgba = Object.fromEntries(Object.entries(palettes).map(([theme,str]) =>
  [theme, Object.fromEntries(str.split(' ').map((hex,i)=>[key[i],parseInt(hex+'ff',16)]))]));

// Offset of the leading edge, followed by the bevel. The back of a pick tapers to
// a second point, a hoe ends at the ferrule. No floating particles on hand tools.
const edges = {
  pickaxe:[ [11,'cccb'],[7,'cddddcccbba'],[5,'cdcbbaaa12332'],[3,'cbba1112344432'],
    [2,'ba11...12345543'],[1,'ba1......12345432'],[0,'a1.........1234432'] ],
  hoe:[ [6,'cccccb'],[3,'cdddccbb'],[2,'dcbbaaa12'],[1,'cb12233432'],[0,'ba134554432'],
    [0,'a1234431232'],[0,'12332...121'],[0,'132......1'],[0,'12'],[0,'1'] ],
  axe:[ [4,'dc'],[4,'dcb'],[4,'dcba1233'],[3,'dcba1234432'],[3,'cba123455432'],
    [3,'cba123432122'],[2,'dcba2343221'],[2,'dcba1233211'],[1,'dcba12321'],[1,'cbba1222'],
    [0,'dcbba121'],[0,'cbbbaa1'],[0,'cbbba1'],[0,'bba1'],[0,'ba'] ],
  shovel:[ [7,'dcbb'],[4,'cddcccb'],[3,'dcba123b'],[2,'dcba2343b'],[1,'dcba34543b'],
    [1,'cba234543b'],[1,'cba345432b'],[0,'dba23432ab'],[0,'cba1232ab'],[0,'bbba1aab'],[1,'abbcbb'] ]
};

export function drawWeapon(family,theme,pose,f) {
  const c=rgba[theme], raw=Array.from({length:32},()=>Array(32).fill('.'));
  const sea=theme==='tide', fire=theme==='solar', leaf=theme==='briar', voided=theme==='orbit';
  function put(x,y,k){ if(x>0&&x<31&&y>0&&y<31&&k!=='.') raw[y][x]=k; }
  function line(k,x,y,...pairs){
    for(let i=0;i<pairs.length;i+=2){
      const a=pairs[i], b=pairs[i+1], n=Math.max(1,Math.abs(a-x),Math.abs(b-y));
      for(let j=0;j<=n;j++) put(Math.round(x+(a-x)*j/n),Math.round(y+(b-y)*j/n),k);
      x=a;y=b;
    }
  }
  function stamp(x,y,chart,reflect=false) {
    chart.split(' ').forEach((row,j)=>[...row].forEach((k,i)=>put(x+(reflect?-i:i),y+j,k)));
  }
  // A different socket, pommel and carved silhouette for each collection.
  function seal(x,y){
    if(leaf) stamp(x-3,y-3,'..3443. .435343 3512233 4419*2. .32344. 83.337. 7...78.');
    if(fire) stamp(x-2,y-2,'..9. .841. 94*49 .148. ..81');
    if(sea) stamp(x-2,y-2,'.998. 98328 945*8 84*26 .866.');
    if(voided) stamp(x-2,y-2,'..9.. .c8b. 98*89 .b8a. ..7..');
  }
  function shaft(end,start=3,heavy=false){
    for(let i=start;i<=end;i++){
      const band=(i-start)%6;
      const row=heavy?['a','b','c','a','1']:band<2?['6','9','8','7','6']:['6','8','7','6','1'];
      const col=(i===start+2||i===end-4)?'69986':row;
      for(let j=0;j<col.length;j++)put(i,30-i+j,col[j]);
    }
    if(leaf)stamp(5,23,'8.. 987. .78. ..6');
    if(heavy)stamp(2,26,'..bc. .c88b c894a b48a. .aa');
    else stamp(start-1,30-start,sea?'.98. 94*8 836. .6':fire?'.68 9846 96. 6':leaf?'..8 .97 986 76':'.b8 89a 76');
  }
  function edge(name,x,y){
    for(const [j,[u,s]] of edges[name].entries())stamp(x+u,y+j,s);
  }
  function blade(){
    shaft(13);
    for(let y=2;y<=19;y++){
      let x=31-y;
      if(sea){
        if(y<7)x++;
        stamp(x-Math.min(3,y-2),y,['d','dc4','dc443','dc*432'][Math.min(3,y-2)]);
        if(y===9||y===14)stamp(x+2,y,'4 3 2');
      }else if(fire){
        const width=y<5?y-2:(y===8||y===14)?4:3;
        stamp(x-width,y,['9','d94','d9*31','d9*421a','98a*421a'][width]);
        if(y>=6&&y%6===0)stamp(x+2,y,'a ab a');
      }else if(leaf){
        stamp(x-1,y,y<5?'54':y<13?'d431':'d*321');
        if(y===9||y===15)stamp(x-3,y-1,'83 84 .7');
      }else{
        stamp(x-2,y,y<4?'d8':'d8214');
        if(y>4&&y<13) {raw[y][x]='.';}
        if(y===7||y===14)stamp(x+3,y,'b 8 a');
      }
    }
    if(sea)stamp(5,12,'99. .988 .6888 ..6448 ...6a99 ....6a8');
    if(fire)stamp(5,12,'8.... 94..9 .8a.8 .aba8 .a8ba9 ..a88a');
    if(leaf)stamp(5,11,'..8.. 8.97. 9878. .897. .6788 ..67');
    if(voided)stamp(5,12,'9.... .84.8 ..3a8 ...78 ...b8 ..a87');
    for(let i=-5;i<6;i++){
      put(12+i,19+i,'6');put(12+i,18+i,'8');put(12+i,17+i,'9');
    }
    stamp(15,20,leaf?'..89 .787 886 76':fire?'..8a. .99a 8ba. .ab. ..b':voided?'..89 .87 8a. .a..7':'...9 ..98 .986 86. .6');
    seal(12,19);
  }
  function tool(){
    shaft(24);
    // Fittings point towards the cutting edge, away from the hand.
    if(family==='axe'){
      stamp(22,5,fire?'..d98 .9ba. .ba9. 84a89 8248b .12ab ..aba ...ba ...ab ....b':
        voided?'..89 .87. bba. a378 .a3a7 ..ab8 ...89':'..98. .98.. 68ab. 78acb .6a4ca ..6ab.');
      edge('axe',9,2);
      if(sea)stamp(11,8,'..4. .54. 54.. 431 32');
      if(leaf)stamp(12,6,'...98 ..87 687 7');
      if(fire)stamp(8,12,'..9 .94 94 4');
      if(voided)stamp(9,5,'...8 ..8 .7 7');
      seal(21,10);
    }else if(family==='pickaxe'){
      // Both halves meet at the socket. The second half is reflected around x+y=31.
      edge('pickaxe',4,3);
      for(let y=3;y<=9;y++) for(let x=4;x<=21;x++) put(31-y,31-x,raw[y][x]);
      if(fire){stamp(10,7,'9a8 84 .3');stamp(22,19,'ab89 .a9');}
      if(leaf){stamp(12,2,'87 987');stamp(27,14,'..9 .87');}
      if(voided){stamp(8,9,'..89 87');stamp(21,20,'9 8 7');}
      if(sea){stamp(12,7,'84. .34');stamp(22,17,'.43 4');}
      seal(21,10);
    }else if(family==='hoe'){
      edge('hoe',11,3);
      stamp(21,6,'...9 .898. 68ab. .accb ..aba');
      if(leaf)stamp(23,4,'..9 .98 786');
      if(fire)stamp(10,10,'9 84 3');
      if(voided)stamp(14,10,'.9 87 7');
      if(sea)stamp(14,8,'434 3');
      seal(20,10);
    }else if(family==='shovel'){
      edge('shovel',18,2);
      stamp(17,10,'9.. 898 6898 .6898 ..686');
      if(leaf)stamp(16,7,'8.. 98. 787 .68');
      if(fire)stamp(22,7,'..9 94 43 3');
      if(voided)stamp(21,6,'..8 .8 87 7');
      if(sea)stamp(23,10,'.48 84');
    }
  }
  function hammer(){
    shaft(22,3,true);
    for(let y=-9;y<=9;y++)for(let x=-9;x<=9;x++){
      const i=x+y,j=x-y;
      if(Math.abs(i)>10||Math.abs(j)>7)continue;
      let k=Math.abs(i)===10?'d':Math.abs(i)>7?(j<0?'c':'b'):Math.abs(i)===7?'a':j===7?'a':i===-6?'9':j===-7?'8':j<-4?'4':i<0?'3':'2';
      if(Math.abs(i)<5&&Math.abs(j)<5)k='1';
      if(fire&&Math.abs(i)>8&&Math.abs(j)>3)k='8';
      put(20+x,11+y,k);
    }
    for(const s of [-1,1]){
      for(let j=-3;j<=3;j++){
        let i=5-Math.abs(j);
        put(20+s*i+j,11+s*i-j,'8');
      }
    }
    if(fire)stamp(22,2,'...9 ..84 .843 832');
    if(leaf)stamp(22,2,'...98 9.987 887 76');
    if(sea)stamp(22,3,'.98 946 .6');
    if(voided)stamp(22,3,'..8 .89 8a');
    for(const s of [-1,1])line('8',20+s*4,11+s*4,20+s*5,11+s*3);
    seal(20,11);
  }
  function spear(){
    shaft(25);
    if(sea){stamp(15,6,'..9 .94 .84 .43 343 32');stamp(20,12,'...49 4348 329 2');}
    if(fire)stamp(16,7,'...9 ..94 .84 .43 342 21');
    if(leaf)stamp(13,10,'8..98 98.87 .987 .6878 ..77');
    if(fire)stamp(15,9,'9. .4 84. .32');
    if(sea)stamp(15,9,'..9 9.8 84. 83');
    if(voided){stamp(16,6,'...9 ..8 .87 .7 7');stamp(21,12,'...8 ..87 .87 7');}
    for(let i=0;i<11;i++){
      const x=29-i,w=i<2?0:i<4?1:i<9?2:1;
      stamp(x-w,2+i,w===0?'d':w===1?'d43':sea?'d5442':fire?'d943a':leaf?'d*431':'d8243');
    }
    stamp(16,12,'8. 984 .683 ..6');
    if(pose){ // spear_in_hand has the opposite sprite diagonal from the icon
      for(const row of raw)row.reverse();
    }
  }
  const pull=pose.startsWith('pulling_')?Number(pose.at(-1))+1:0;
  function bow(){
    const mid=[16,18,21,24][pull], tip=27-pull, base=5+pull;
    const flip=([x,y])=>[y,x];
    for(const mirror of [true,false]){
      const pt=(x,y)=>mirror?flip([x,y]):[x,y];
      line('a',...pt(base,tip),mid,mid);
      line('d',...pt(base+1,tip),mid,mid);
      const limb=[pt(11,11),pt(8,14),pt(6,15),pt(4+pull,20),pt(4+pull,tip-2),pt(base,tip)];
      for(let i=2;i>=-1;i--)line(['c','4','3','1'][i+1],...limb.flatMap(([x,y])=>[x+i,y+i]));
      for(const [x,y,k] of [[4+pull,tip-2,'9'],[5+pull,tip-1,'8'],[6+pull,tip,'8'],[7,15,'8'],[8,15,'9']])put(...pt(x,y),k);
      if(leaf)line('8',...pt(7,16),...pt(3,13),...pt(6,13));
      if(sea)line('8',...pt(7,15),...pt(3,15),...pt(4,17));
      if(fire)line('8',...pt(6,16),...pt(2,13),...pt(3,17));
      if(voided)line('8',...pt(6,15),...pt(4,13),...pt(5,12));
      seal(...pt(6+pull,tip-4));
    }
    for(let x=8;x<=14;x++)stamp(x,20-x,'9876');
    if(pull){
      let t=mid-16;
      line('a',mid,mid,t+1,t+1);line('c',mid-1,mid,t,t+1);
      stamp(t,t,'dccc ccbb cb c');
      stamp(mid-3,mid-3,'7... 88.7 .78 ..78');
    }
  }
  function crossbow(){
    const bolt=pose==='arrow', rocket=pose==='firework', cock=bolt||rocket?3:pull;
    const mid=14+3*cock;
    for(let x=9;x<29;x++)stamp(x,x-2,x<24?'ab9a6':'67876');
    stamp(25,23,'..86 .886 88776 87661 76611 .611');
    line('d',4+cock,24,mid,mid,24,4+cock);
    for(const mirror of [false,true]){
      const pt=(x,y)=>mirror?[y,x]:[x,y];
      const beam=[pt(11,11),pt(7,14),pt(5+cock,18),pt(4+cock,24),pt(3+cock,26)];
      for(let i=2;i>=-1;i--)line(['c','4','3','1'][i+1],...beam.flatMap(([x,y])=>[x+i,y+i]));
      line('8',...pt(3+cock,23),...pt(5+cock,25));
      if(leaf||fire)line('8',...pt(4+cock,17),...pt(2+cock,17),...pt(2+cock,14));
      if(voided||sea)line('8',...pt(4+cock,17),...pt(2+cock,17),...pt(2+cock,20));
      seal(...pt(6+cock,19));
    }
    if(bolt||rocket){
      line('d',3,3,21,21);line('b',4,3,22,21);
      if(bolt)stamp(2,2,'ddccc dcba cbb ca c');
      else{
        stamp(2,2,'rrr rrrrr rrrrdr rrrdrrd .rdrrdd ..rrdd ...dd');
        stamp(8,8,'..r ..r rr');
      }
    }else seal(11,11);
    stamp(17,16,'.a8 a89a 8acb .ab');
  }
  function rod(){
    shaft(15);
    line('7',12,19,21,9,27,4,29,4);
    line('b',12,18,21,8,27,3,29,3);
    for(const [x,y] of [[15,16],[21,9],[27,4]])stamp(x,y,'9 8');
    stamp(10,18,'..98. .9cca 8c1ab 8cbb6 .6a6.');
    seal(13,21);
    if(!pose){
      line('b',15,19,23,11,29,5,29,21,26,24,24,24,23,22);
      stamp(27,11,'.d. dcd 8*8 .8');
      stamp(23,21,'c b...c .cbc');
    }
  }
  switch(family){
    case 'sword':blade();break;
    case 'axe':case 'hoe':case 'pickaxe':case 'shovel':tool();break;
    case 'mace':hammer();break;
    case 'bow':bow();break;
    case 'crossbow':crossbow();break;
    case 'spear':spear();break;
    case 'fishing_rod':rod();break;
    default:throw Error(family);
  }
  const filled=(x,y)=>raw[y]?.[x]&&raw[y][x]!=='.';
  return raw.map((row,y)=>row.map((k,x)=>{
    if(k==='.')return filled(x-1,y)||filled(x+1,y)||filled(x,y+1)||filled(x,y-1)?c[0]:0;
    if(k==='r')return 0xef393aff;
    if(k==='*')return c['345dd543'[f]];
    // A band of light runs inside the bevel, never through the outlines or string.
    const rev=family==='crossbow'||(family==='spear'&&pose);
    const pos=rev?x+y:31+x-y;
    const d=((pos-4*f+32)%32+32)%32;
    if(d<4&&'23478bc'.includes(k))return c['34589cd'['23478bc'.indexOf(k)]];
    if(d===4&&'34c8'.includes(k))return c.d;
    if(!c[k])throw Error(k);
    return c[k];
  }));
}
