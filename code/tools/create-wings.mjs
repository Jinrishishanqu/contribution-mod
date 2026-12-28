// Run with Node 22+. Rebuild the sprite index with index-dialog-sprites.py afterwards.
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname } from 'node:path';
import { canvas } from './art/pixel-canvas.mjs';
import { wings } from './art/wing-patterns.mjs';

const root = fileURLToPath(new URL('../src/main/resources/assets/contribution/', import.meta.url));
const catalog = fileURLToPath(new URL('../src/main/resources/contribution/cosmetics.json', import.meta.url));
const wiki = fileURLToPath(new URL('../../docs/assets/images/wings/', import.meta.url));
const items = JSON.parse(readFileSync(catalog, 'utf8'));

function write(path, data) {
  mkdirSync(dirname(path), {recursive:true});
  writeFileSync(path, Buffer.isBuffer(data) ? data : JSON.stringify(data, null, 2) + '\n');
}

const colors = {b: 0x0b1320ff, p: 0x253546ff};
const sheet = canvas(1100, 460, colors);
for (const [i, {id, name, price, detail, palette, edge, chart}] of wings.entries()) {
  const rows = chart.trim().split(/\s+/);
  if (edge.length !== 20 || rows.length !== 20 || rows.some(row => row.length !== 10))
    throw Error('Expected a 10 x 20 wing: ' + id);
  const ink = Object.fromEntries(palette.split(' ').map((hex,n) =>
    [n.toString(36).toUpperCase(), parseInt(hex + 'ff', 16)]));
  const has = (x,y) => rows[y]?.[x] && rows[y][x] !== '.';

  // 26.3 uses a 64 x 32 UV layout. As on the vanilla glider the broad surface is
  // double-sided. The camera looks straight down the thin edge during flight.
  const wing = canvas(64,32,ink);
  // X advances towards the spine in the back view, opposite the icon chart.
  wing.paint(36,2,rows.map(row => [...row].reverse().join('')));
  for (let y=0; y<20; y++) {
    // Side texels must meet the panel so there are no detached strips at oblique angles.
    if (has(9,y)) wing.paint(35,y+2,[edge[y]]);
    if (has(0,y)) wing.paint(22,y+2,[edge[y]]);
  }
  for (let x=0;x<10;x++) if (has(x,0)) wing.paint(24+x,1,['0']);
  write(root+'textures/entity/equipment/wings/wardrobe/'+id+'.png',wing.png());

  // A pair is drawn directly from the in-world panels. No scaling or smoothing.
  const icon = canvas(32,32,ink);
  const torn = canvas(32,32,{...ink, X:0xfd4b45ff, Y:0xffc1a2ff});
  const horizontal = (y) => Math.floor(y * .33);
  for (let y=0; y<20; y++) for (let x=0; x<10; x++) if (has(x,y)) {
    const dx = horizontal(y) + x;
    for (const u of [15-dx,16+dx]) {
      icon.paint(u,6+y,[rows[y][x]]);
      if (y < 11 + ((x * 5) % 4) || (y >= 16 && y <= 17 && x > 7))
        torn.paint(u,y+6,[rows[y][x]]);
    }
  }
  torn.paint(13,16,['0...0','XY.YX','.XXX.','..X..','.XXX.','XX.XX','0...0']);
  const location = 'contribution:item/wardrobe/elytra/'+id;
  for (const [suffix, sprite] of [['',icon],['_broken',torn]]) {
    write(root+'textures/item/wardrobe/elytra/'+id+suffix+'.png',sprite.png());
    write(root+'models/item/wardrobe/elytra/'+id+suffix+'.json',{
      parent:'minecraft:item/generated', textures:{layer0:location+suffix}
    });
  }
  const key = 'skin/elytra/'+id;
  write(root+'items/wardrobe/'+key+'.json',{model:{
    type:'minecraft:condition', property:'minecraft:broken',
    on_false:{type:'minecraft:model', model:location},
    on_true:{type:'minecraft:model', model:location+'_broken'}
  }});
  write(wiki+id+'.png',icon.png());
  const entry = {key,name,category:'鞘翅',price,description:detail+'需配套资源包。',icon:'minecraft:elytra'};
  const index = items.findIndex(it=>it.key===key);
  if (index<0) items.push(entry);
  else items[index] = entry;

  const ox = (i%5)*220, oy = Math.floor(i/5)*230;
  Object.assign(colors,ink);
  sheet.paint(ox,oy,Array(230).fill('b'.repeat(220)));
  sheet.paint(ox+4,oy+4,Array(222).fill('p'.repeat(212)));
  for (let y=0;y<20;y++) for(let x=0;x<10;x++) if(has(x,y)) {
    for (const sign of [-1,1]) {
      const u=ox+110 + sign*(x*8+Math.floor(y*1.15)) - (sign<0?8:0);
      sheet.paint(u,oy+35+y*8,Array(8).fill(rows[y][x].repeat(8)));
    }
  }
}
write(catalog,items);
write(fileURLToPath(new URL('../build/wing-designs.png', import.meta.url)),sheet.png());
console.log('WINGS: '+wings.length+' panels, normal and broken items, catalog and wiki icons');
