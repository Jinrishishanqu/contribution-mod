// Original armor for the wardrobe. Run with Node 22+ from any directory.
// Pixel charts are in viewing order, one character per Minecraft model unit.
// 0-9 shell, A-G trim, a-e gems and visor, . transparent. No filtering.
import { crc32, deflateSync } from 'node:zlib';
import { head } from './crest-geometry.mjs';
import { mesh } from './crest-mesh.mjs';
import { suits, hats } from './crest-patterns.mjs';
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname } from 'node:path';

const root = fileURLToPath(new URL('../src/main/resources/assets/contribution/', import.meta.url));
const wiki = fileURLToPath(new URL('../../docs/assets/images/armor/', import.meta.url));
const art = {
  // Riveted brass, smoked glass, regulator valve, twin air tanks.
  diver: {
    palette: '0a1224 112035 163249 174758 206265 298482 4cb1a3 81dad0 b4f3de fffae0 502c27 874331 b76335 e7984d f5be65 ffe79c fff8da 074e72 008bad 1ed7de 81fbf0 e6ffff',
    face:   'BDEFFEDB DCABBADE EBaabcBD DCbdccaB DbeedbaB CbddbaAB BDbbbaCB ABDEEDBA',
    side:   'BCDEEDCB BC3444BC C3BDEB3D A2D42FB5 BAE71DB4 32BCD23B C2233ABB CBBCCB21',
    crown:  'ABCDCDBA BCEFFFEB DECBBCED ED3344CE EC3443CE DCBBBBED BCEFEEDB ABCCCCBA',
    nape:   'BCDEEDCB AB3223BA 24455442 B53CC35B 442DD244 32B22B23 2C2442C2 BDCCCCDB',
    chest:  '333CC333 CFEDDEFC 2B3BB3B2 5B1BB1B5 4BBDDBB4 3BDddDB3 32BccB23 342BB243 23322332 1BD33DB1 12233221 ........',
    back:   '23C22C32 2BDEEDB2 1DE22ED1 1DF22FD1 1BD22DB1 1DE22ED1 1DD22DD1 1BB22BB1 1CD22DC1 2BB33BB2 12233221 ........',
    flank:  '2232 DCCD B32B B33B 2442 3433 2332 BCCB 2222 1111 1221 ....',
    arm:    'CDEB B54B 3653 3443 DBBC 2232 1322 1332 CDDB 3443 1221 ....',
    sleeve: 'DEED B33B 5cc5 3bb3 CDDB 2332 2222 3443 DEED 3443 1221 ....',
    belt:   'BBDEEDBB 10BCCB01 33211233',
    thigh:  '1223 2443 CB33 3232 2C32 3D32 1322 1221 2332',
    shin:   '2332 3443 BCCB 3C22 2B34 1223 1321 1BB1 1221',
    toe:    'CDDB 4322 3523 2322 CEDC 1111',
    ankle:  'DEED 2332 34C3 33B2 BCDD 1111'
  },
  // Lacquered lamellar armor. A forked crest and ivory fangs on a black mask.
  oni: {
    palette: '130f20 261a2b 422032 642133 922739 be3334 e84a32 ff8052 ffac63 fff0bd 593027 90442c bf7039 ed9c35 ffca53 ffea89 fff5c0 3c3245 5c5263 968190 d2bbac fff5d2',
    face:   'E465556E DE3BB3ED 4DEFFED4 54100145 17F00F71 41055014 4e3003e4 21d22d12',
    side:   '23455543 24565543 4DEEEEEC 110aaa0A 65543311 12221145 65443212 11211554',
    crown:  '23465432 34576443 45677654 56766765 45565554 34455443 23444432 23C44C32',
    nape:   '23455432 34566543 CDEEEEDC 11aaaa11 46555564 11233211 56655665 12222221',
    chest:  '30a11a03 6C0000C6 56C22C65 423DD324 142FF241 621CC126 35411453 11455411 43C11C34 11333311 221DD122 ........',
    back:   '03000030 64a11a46 51aDDa15 11D55D11 3D5FF5D3 11D55D11 51aDDa15 64a11a46 12222221 54411445 11122111 ........',
    flank:  '0000 3aa3 4124 11aa 3443 2112 3454 1111 3333 2112 1121 ....',
    arm:    'DEDB 6654 1211 4554 1211 5433 2111 1aa1 2CB2 4553 2321 ....',
    sleeve: 'EFFE 4654 2112 6556 2112 6556 3113 1111 3DD3 4554 1221 ....',
    belt:   '332EE233 1BC44CB1 12522521',
    thigh:  '5541 1311 6541 131a 4421 111a 1231 11a1 1101',
    shin:   '5445 2112 6556 2112 4444 3113 1111 2332 1111',
    toe:    '5DD4 1631 3411 211a aaca 1111',
    ankle:  '4664 1221 3533 1211 acba 1111'
  },
  // Fluted silver plate, pink enamel, a rose and two laurel leaves.
  rose: {
    palette: '1c1831 332543 473455 625477 83779b a89cb7 c2bdcf e6e2e7 fff9ef ffffff 701c46 a62a56 cd3964 ed6281 ff9ba0 ffdfc4 fff7e7 135255 2e7c71 57b580 a4e498 efffcd',
    face:   '56788765 87BDDB78 7CEDDEC7 64....46 5......5 7......7 65....56 .4....4.',
    side:   '45677765 67988865 59974456 66775457 C4579856 B3347654 6B445433 56B3324.',
    crown:  '45678654 56788765 67788776 78899887 67899876 56788765 55777755 56B77B65',
    nape:   '45677654 67788776 56677665 34566543 B334433B 64B33B46 574BB475 36733763',
    chest:  '65....56 877..778 78b33b87 67cDDc76 46DECB64 35BCDa53 4b3AB3b4 7cb44bc7 57377375 33655633 .437734. ..4554..',
    back:   '45....54 676..676 49744794 47866874 36977963 32799723 65277256 46366364 34655643 43344334 .532235. ..3443..',
    flank:  '3443 5765 6776 4674 3443 3333 4565 3553 2332 3423 .34. ....',
    arm:    '5776 7987 6786 4643 .343 ..33 .... ..34 4566 6775 3453 ....',
    sleeve: '7887 8998 5775 4BC4 .CD. .B.. .... .33. 4554 6776 3553 ....',
    belt:   'BBCEECBB 53ABBA35 76433467',
    thigh:  '6554 6743 45B3 34C2 2333 3243 2343 3443 2331',
    shin:   '6776 5665 4BB4 3CC3 2332 3343 3433 3333 2222',
    toe:    '4774 5853 3654 4B35 6787 3344',
    ankle:  '4774 5775 5665 4CB4 6765 4433'
  },
  // Indigo traveler, a comet clasp on the mantle and a crescent on the back.
  astral: {
    palette: '0a0a20 141431 24204b 342e69 484090 6553ba 8c73df b399f7 d3c6ff fef8ff 6e3c4a 915048 c77e51 e8a351 ffc966 fff4a1 fff6d4 19468e 167dcd 32bdec 7df6ff e9ffff',
    face:   '34566543 454DE454 34D11D43 3D0000D3 D1d00d1D 31000013 4bcbbb34 33abca32',
    side:   '34455443 35444333 3F432234 46533E3D 343222D2 234323D3 123332bc 1134acb2',
    crown:  '22344332 33455443 34456543 45E66554 45566554 33455443 23F44432 33455443',
    nape:   '33455433 34566543 33454443 34334434 43222234 23322332 12344321 11233211',
    chest:  '3abccbba bccbbbab abbaabbb 3a1DD1a3 2D1ce1D2 12DbbD21 3a1DD1a3 22311322 33D11D33 112DD211 11A22A11 ..1..1..',
    back:   'aabbbbaa 3abccba3 32DFF233 3DF122D3 3EE13123 3DE311F3 22EF42D2 3a2DED23 32133a32 23322332 14D33D41 .12..21.',
    flank:  'abba abca 3aa3 3223 2112 2222 2322 3223 3223 1221 1221 ....',
    arm:    '5654 4443 3F33 3242 D321 1D12 2122 22aa 3bb3 3DD3 1221 ....',
    sleeve: '6556 3443 33F3 2ab3 3bb3 3D13 2122 3233 4bb4 4DD4 2332 ....',
    belt:   'DDCEECDD 132BB231 34211243',
    thigh:  '3432 4342 D331 2D31 3212 1322 2121 1211 1221',
    shin:   '3333 34F3 3443 2332 2322 2112 2223 1322 1221',
    toe:    'bDDb 3ba2 22a1 1a21 4bc3 1111',
    ankle:  'bDDb 3ba3 2321 2121 33ba 1111'
  }
};

function write(path, data) {
  mkdirSync(dirname(path), {recursive: true});
  writeFileSync(path, Buffer.isBuffer(data) ? data : JSON.stringify(data, null, 2) + '\n');
}

// PNG encoder. Byte 0 of each row selects the unfiltered scanline.
function chunk(name, data) {
  const value = Buffer.concat([Buffer.from(name), data]);
  const out = Buffer.alloc(12 + data.length);
  out.writeUInt32BE(data.length);
  value.copy(out, 4);
  out.writeUInt32BE(crc32(value), out.length - 4);
  return out;
}

function canvas(w, h, colors) {
  const stride = 1 + w * 4;
  const pixels = Buffer.alloc(h * stride);
  function paint(x, y, rows) {
    for (const [v, row] of rows.entries()) for (const [u, color] of [...row].entries()) {
      if (color === '.') continue;
      if (!(color in colors) || u+x >= w || v+y >= h) throw Error('Invalid chart: ' + row);
      pixels.writeUInt32BE(colors[color], (v+y)*stride + (u+x)*4 + 1);
    }
  }
  function png() {
    const header = Buffer.alloc(13);
    header.writeUInt32BE(w);
    header.writeUInt32BE(h, 4);
    header.set([8, 6], 8);
    return Buffer.concat([Buffer.from('89504e470d0a1a0a', 'hex'), chunk('IHDR',header),
      chunk('IDAT',deflateSync(pixels)), chunk('IEND',Buffer.alloc(0))]);
  }
  return {paint, png};
}

const mirror = rows => rows.map(row => [...row].reverse().join(''));
const fill = (width, height, color) => Array(height).fill(color.repeat(width));
const zip = (...panels) => panels[0].map((_, i) => panels.map(panel => panel[i]).join(''));
const chart = (str, w, h) => {
  const rows = str.split(' ');
  if (rows.length !== h || rows.some(row => row.length !== w)) throw Error('Expected '+w+'x'+h+': '+str);
  return rows;
};

function plates(set) {
  const head = chart(set.face,8,8), crown = chart(set.crown,8,8);
  const side = chart(set.side,8,8), nape = chart(set.nape,8,8);
  const torso = chart(set.chest,8,12), flank = chart(set.flank,4,12), back = chart(set.back,8,12);
  const arm = chart(set.arm,4,12), sleeve = chart(set.sleeve,4,12);
  const thigh = chart(set.thigh,4,9), shin = chart(set.shin,4,9), belt = chart(set.belt,8,3);
  const toe = chart(set.toe,4,6), ankle = chart(set.ankle,4,6);
  const colors = Object.fromEntries(set.palette.split(' ').map((hex, i) =>
    ['0123456789ABCDEFGabcde'[i],parseInt(hex+'ff',16)]));
  const layer = canvas(64,32,colors), legs = canvas(64,32,colors);
  layer.paint(8,0,crown);
  layer.paint(0,8,zip(side,head,mirror(side),nape));
  layer.paint(20,16,[torso[0],torso[1],back[1],back[0]]);
  layer.paint(16,20,zip(flank,torso,mirror(flank),back));
  layer.paint(44,16,[arm[0],'5665','5655',arm[0]]);
  layer.paint(40,20,zip(sleeve,arm,mirror(sleeve),mirror(arm)));
  layer.paint(8,16,fill(4,4,'1'));
  layer.paint(0,26,zip(ankle,toe,mirror(ankle),mirror(toe)));
  legs.paint(4,16,fill(4,4,'2'));
  legs.paint(0,20,zip(shin,thigh,mirror(shin),mirror(thigh)));
  legs.paint(16,29,zip(shin.slice(0,3),belt,shin.slice(0,3),mirror(belt)));

  // 26.3 has separate baby mob UVs (9x8x8 head, 6x5x3 torso).
  const baby = canvas(64,64,colors);
  const widen = rows => rows.map(s => s.slice(0,4) + s[3] + s.slice(4));
  const narrow = rows => rows.map(s => s.slice(1,-1));
  baby.paint(8,0,widen(crown));
  baby.paint(0,8,zip(side,widen(head),mirror(side),widen(nape)));
  baby.paint(3,17,fill(6,3,'3'));
  const littleSide = flank.slice(0,5).map(s => s.slice(0,3));
  baby.paint(0,20,zip(littleSide,narrow(torso.slice(2,7)),littleSide,narrow(back.slice(2,7))));
  baby.paint(0,39,zip(littleSide.slice(0,2),narrow(belt.slice(0,2)),
    littleSide.slice(0,2),narrow(belt.slice(0,2))));
  for (const y of [17,25]) {
    baby.paint(33,y,fill(2,3,'5'));
    baby.paint(30,y+3,zip(littleSide,narrow(arm.slice(0,5)),littleSide,narrow(arm.slice(0,5))));
    baby.paint(18,y+3,thigh.slice(1,5).map(row => row.slice(0,3).repeat(4)));
  }
  for (const y of [25,29]) {
    baby.paint(0,y+3,[toe[4].slice(0,3).repeat(4)]);
    baby.paint(6,y,fill(3,3,'1'));
  }
  // The preview is the same front panels as the worn equipment.
  const preview = canvas(32,32,colors);
  preview.paint(12,0,head);
  preview.paint(12,8,fill(8,12,'1'));
  preview.paint(12,17,belt);
  preview.paint(8,8,zip(arm,torso,mirror(arm)));
  const leg = [...thigh.slice(0,6),...toe];
  preview.paint(12,20,zip(leg,mirror(leg)));
  const icons = {preview:preview.png()};
  // Four silhouettes remain distinct at the native 16px hotbar size.
  function icon(slot,x,y,rows) {
    const image = canvas(16,16,colors);
    for(const [j,row] of rows.entries()) for (const [i,c] of [...row].entries()) {
      if(c!=='.') image.paint(x+i-1,y+j-1,['.0.','000','.0.']);
    }
    image.paint(x,y,rows);
    icons[slot]=image.png();
  }
  const visor = head.map((s,i) => (i === 0 ? '.' : side[i][6])+s+(i === 0 ? '.' : side[i][6]));
  icon('helmet',3,3,['.'+crown[4]+'.',...visor,'.'+nape[7].slice(0,2)+'....'+nape[7].slice(-2)+'.']);
  const shoulder = arm.map((row,i)=>i<5?row.slice(0,3):'...');
  icon('chestplate',1,2,zip(shoulder,torso,mirror(shoulder)));
  const panel = thigh.map((s,i) => s+(i<=1?'2':'.'));
  icon('leggings',3,2,[...belt.map(s=>'2'+s+'2'),...zip(panel,mirror(panel))]);
  const foot = [...thigh.slice(2,5),...toe].map((s,i)=> (i>5?ankle[4][0]:'.')+s);
  icon('boots',2,4,zip(foot,fill(2,9,'.'),mirror(foot)));
  if(set.accessory){
    const card=canvas(40,40,{...colors,x:0xc18863ff,y:0x643930ff,z:0xebb384ff});
    card.paint(16,8,'yyyyyyyy yyxxxxyy yxxxxxxy xxxxxxxx y9yxx9yy xxxxxxxx xxxyyxxx xzzxxzzx'.split(' '));
    card.paint(16,16,fill(8,12,'1'));
    card.paint(16,25,belt);
    card.paint(12,16,zip(arm,torso,mirror(arm)));
    card.paint(16,28,zip(leg,mirror(leg)));
    card.paint(12,0,set.accessory.slice(1));
    icons.preview=card.png();
    icons.helmet=set.helmet;
  }
  return {icons, humanoid:layer.png(),humanoid_baby:baby.png(),humanoid_leggings:legs.png()};
}


// Icons and equipment UVs are painted from a projection of the same head volume.
// A small neutral face fills the opening on the suit card only.
const catalog=fileURLToPath(new URL('../src/main/resources/contribution/cosmetics.json',import.meta.url));
const products=JSON.parse(readFileSync(catalog,'utf8'));
const newEntries=[];
function register(key,name,price,category,description,icon) {
  newEntries.push({key,name,category,price,description,icon:'minecraft:'+icon});
}
function front(vox,x,y,w,h,axis=2,dir=1){
  return Array.from({length:h},(_,j)=>Array.from({length:w},(_,i)=>{
    const p=[x+i,y+j,0];
    if(axis===1)p[2]=y+j;
    if(axis===0)p[2]=x+i;
    for(let a=-12;a<16;a++){
      p[axis]=dir*a;
      const value=vox.at(...p);
      if(value!=='.')return '*~!'.includes(value)?'9':value==='?'?'0':value;
    }
    return '.';
  }).join(''));
}
function writeCrest(key,pattern,isHat){
  const id=isHat?key:'crest_'+key;
  const vox=head(key);
  const {size,model,patches}=mesh(vox,id);
  const colors=Object.fromEntries(pattern.palette.split(' ').map((color,i)=>
    ['0123456789ABCDEFGabcde'[i],parseInt(color+'ff',16)]));
  const blink=key==='loaf'||key==='axolotl';
  const glow=({longyuan:'bcde',apiary:'bcde',kiln:'bcde',tundra:'bcde',jackal:'bcde',
    kitsune:'CDEF',raven:'acde',morel:'DEFG',reef:'bcde',orrery:'bcde',steam:'4679',
    sprout:'CDEF',cavalier:'bcde',kettle:'7898'})[key];
  const texture='item/wardrobe/headgear/'+id;
  const image=canvas(size,size*(blink?2:4),colors);
  for(let f=0;f<(blink?2:4);f++)for(const {x,y,patch} of patches){
    const panel=patch.map(s=>s.replaceAll('*',glow?.[f]??'9')
      .replaceAll('~',glow?.[[1,2,3,2][f]]??'9').replaceAll('!',glow?.[[2,3,2,1][f]]??'9')
      .replaceAll('?',f===0?'0':key==='loaf'?'6':'E'));
    image.paint(x,y+f*size,panel);
  }
  write(root+'textures/'+texture+'.png',image.png());
  const animation=blink?{frames:[{index:0,time:65},{index:1,time:3},{index:0,time:6},{index:1,time:3}]}:
    {frames:[0,1,2,3,2,1],frametime:key==='kiln'?3:6,interpolate:false};
  write(root+'textures/'+texture+'.png.mcmeta',{animation});
  write(root+'models/'+texture+'.json',model);
  const face=front(vox,0,0,8,8).join(' ');
  const accessory=front(vox,-4,-9,16,18);
  const first=accessory.findIndex(row=>/[^.]/.test(row));
  const last=accessory.findLastIndex(row=>/[^.]/.test(row));
  const portrait=accessory.slice(first,last+1);
  const icon=canvas(16,16,colors);
  icon.paint(0,Math.max(0,Math.floor((16-portrait.length)/2)),portrait.slice(0,16));
  const group=isHat?'hat/':'armor/';
  const token=isHat?id:id+'_helmet';
  const location='contribution:item/wardrobe/'+group+token;
  const definition={type:'minecraft:select',property:'minecraft:display_context',
    cases:[{when:'head',model:{type:'minecraft:model',model:'contribution:'+texture}}],
    fallback:{type:'minecraft:model',model:location}};
  if(isHat){
    write(root+'models/item/wardrobe/'+group+token+'.json',{parent:'minecraft:item/generated',textures:{layer0:location}});
    write(root+'textures/item/wardrobe/'+group+token+'.png',icon.png());
    write(wiki+id+'.png',icon.png());
    register('skin/hat/'+id,hats[key].name,100,'立体头饰',hats[key].detail+'仅限头盔或海龟壳。需配套资源包。','diamond_helmet');
  }else{
    const chart=(axis,d)=>front(vox,0,0,8,8,axis,d).join(' ');
    const flank=pattern.chest.split(' ').map((r,j)=>r[0]+r[1]+r[6]+pattern.back.split(' ')[j][0]).join(' ');
    art[id]={...pattern,face,crown:chart(1,1),side:chart(0,1),nape:chart(2,-1),
      flank,shin:pattern.thigh,ankle:pattern.toe,accessory,helmet:icon.png()};
    register('skin/armor/'+id,pattern.name+'套装',270,'盔甲套装',pattern.detail+'含动态立体头盔和三件护甲。需配套资源包。','diamond_chestplate');
  }
  return [root+'items/wardrobe/skin/'+group+token+'.json',{model:definition}];
}
const equipped=[
  ...Object.entries(suits).map(([key,pattern])=>writeCrest(key,pattern,false)),
  ...Object.entries(hats).map(([key,hat])=>writeCrest(key,suits[hat.base],true))
];

for (const [key, set] of Object.entries(art)) {
  const {icons, ...textures} = plates(set);
  const layers = {};
  for (const [name, image] of Object.entries(textures)) {
    write(root+'textures/entity/equipment/'+name+'/wardrobe/'+key+'.png', image);
    layers[name]=[{texture:'contribution:wardrobe/'+key}];
  }
  write(root+'equipment/'+key+'.json',{layers});
  write(root+'equipment/'+key+'_winged.json',{layers:{...layers,
    wings:[{texture:'minecraft:elytra',use_player_texture:true}]}});
  for (const [part,image] of Object.entries(icons)) {
    const id = key+(part==='preview'?'':'_'+part);
    const location = 'contribution:item/wardrobe/armor/'+id;
    write(root+'items/wardrobe/skin/armor/'+id+'.json',{model:{type:'minecraft:model',model:location}});
    write(root+'models/item/wardrobe/armor/'+id+'.json',{parent:'minecraft:item/generated',textures:{layer0:location}});
    write(root+'textures/item/wardrobe/armor/'+id+'.png',image);
  }
  write(wiki+key+'.png',icons.preview);
}

for(const [path,item] of equipped)write(path,item);
for(const product of newEntries){
  const index=products.findIndex(e=>e.key===product.key);
  if(index<0)products.push(product);
  else products[index]=product;
}
write(catalog,products);
