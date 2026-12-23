// Original 32 px pixel art. No source textures or external tools are needed.
// Run from any directory with Node 22.15+ after editing the silhouettes below.
import { crc32, deflateSync } from 'node:zlib';
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const resources = root + '/code/src/main/resources';
const pack = resources + '/assets/contribution/';
const tiles = root + '/wiki/assets/images/atlas/';
const catalog = resources + '/contribution/cosmetics.json';
const size = 32, frames = 8;
const families = { sword:'剑', axe:'斧', pickaxe:'镐', shovel:'铲', hoe:'锄', spear:'矛', bow:'弓', crossbow:'弩', fishing_rod:'钓鱼竿', mace:'重锤' };
const sets = {
  tide:  ['潮汐',35, '0b1933 163369 196999 19c6cc 98fff4 ecfffc 9c523f ffaf72 fff2b0', '浪尖 珊瑚礁 潜渊 贝壳 白沙 鲸歌 月潮 破浪 珠线 海螺'],
  solar: ['熔日',100,'28132a 572039 a23632 f96927 ffb832 fff5b2 673344 c48661 ffd69b', '日珥 赤轮 裂隙 余火 镏金 太阳针 红莲 流焰 金钩 坠阳'],
  briar: ['蔷薇',100,'201833 37264d 833361 e65587 ff97af fff1db 19504a 3ab68c cdfa8e', '花刺 花冠 棘枝 萌芽 新叶 繁花 花弦 蜜蜂 悬铃 蓓蕾'],
  orbit: ['星轨',210,'100e2b 292259 5841ba 8855ff d79cff f8f9ff 1d5b96 22dbfa aeffee', '天隙 半月 星环 月壤 星尘 彗尾 辰弦 脉冲 流星 奇点']
};
function save(path, data) {
  mkdirSync(dirname(path), {recursive:true});
  writeFileSync(path, data);
}
const json = (path, value) => save(path, JSON.stringify(value, null, 2) + '\n');
function u32(n) { const b=Buffer.alloc(4); b.writeUInt32BE(n); return b; }
function chunk(key, data) {
  const body=Buffer.concat([Buffer.from(key), data]);
  return Buffer.concat([u32(data.length),body,u32(crc32(body))]);
}
function png(rows, extra=[]) {
  const dimensions=Buffer.concat([u32(rows[0].length),u32(rows.length)]);
  const header=Buffer.concat([dimensions,Buffer.from([8,6,0,0,0])]);
  const chunks=[Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',header)];
  let sequence=0;
  if(extra.length) chunks.push(chunk('acTL',Buffer.concat([u32(extra.length+1),u32(0)])));
  for(const [index,frame] of [rows,...extra].entries()) {
    if(extra.length) chunks.push(chunk('fcTL',Buffer.concat([
      u32(sequence++),dimensions,u32(0),u32(0),Buffer.from([0,3,0,20,0,0])
    ])));
    const pixels=Buffer.alloc((frame[0].length*4+1)*frame.length);
    let pos=0;
    for(const row of frame) {
      pos++;
      for(const value of row) pos=pixels.writeUInt32BE(value,pos);
    }
    const data=deflateSync(pixels,{level:9});
    chunks.push(index===0?chunk('IDAT',data):chunk('fdAT',Buffer.concat([u32(sequence++),data])));
  }
  return Buffer.concat([...chunks,chunk('IEND',Buffer.alloc(0))]);
}
function draw(family, theme, pose, frame) {
  const colors=sets[theme][2].split(' ').map(hex=>parseInt(hex+'ff',16));
  const field = () => Array.from({length:size},()=>Array(size).fill(0));
  const raw=field(), light=field();
  const tide=theme==='tide', sun=theme==='solar', rose=theme==='briar', space=theme==='orbit';
  const phase=[0,1,2,3,4,3,2,1][frame], gleam=[3,4,4,5,5,4,4,3][frame];
  function pixel(x,y,c,target=raw) {
    x=Math.round(x); y=Math.round(y);
    if(x>=0 && x<size && y>=0 && y<size) target[y][x]=colors[c];
  }
  function dot(x,y,r,c,target=raw) {
    for(let i=-r;i<=r;i++) for(let j=-r;j<=r;j++) {
      if(i*i+j*j <= r*r+r/2) pixel(x+i,y+j,c,target);
    }
  }
  function line(c,r,...p) {
    for(let i=2;i<p.length;i+=2) {
      const [x,y,a,b]=p.slice(i-2,i+2), d=Math.max(Math.abs(a-x),Math.abs(b-y),1);
      for(let j=0;j<=d;j++) dot(x+j*(a-x)/d,y+j*(b-y)/d,r,c);
    }
  }
  function poly(c,...p) {
    for(let y=0;y<size;y++) {
      const cuts=[];
      for(let i=0;i<p.length;i+=2) {
        const [a,b,x,h]=[p[i],p[i+1],p[(i+2)%p.length],p[(i+3)%p.length]];
        if((b>y)!==(h>y)) cuts.push(a+(y-b)*(x-a)/(h-b));
      }
      cuts.sort((a,b)=>a-b);
      for(let i=0;i<cuts.length;i+=2) for(let x=Math.ceil(cuts[i]);x<=cuts[i+1];x++) pixel(x,y,c);
    }
    line(c,0,...p,...p.slice(0,2));
  }
  function jewel(x,y,r=2) {
    dot(x,y,r+1,1); dot(x,y,r,6); dot(x,y-1,r-1,7); dot(x,y,r-1,gleam);
    pixel(x-1,y-1,8); pixel(x,y-1,5);
  }
  function glint(x,y,n) {
    if(n===0) return;
    dot(x,y,0,5,light);
    for(let a=1;a<n;a++) for(const [dx,dy] of [[0,1],[0,-1],[1,0],[-1,0]]) pixel(x+a*dx,y+a*dy,a===1?4:3,light);
  }
  function crest(x,y,dir=1) {
    const X=k=>x+k*dir;
    if(rose) {
      for(const [a,b] of [[0,2],[2,0],[-2,0],[0,-2]]) dot(x+a,y+b,1,3);
      line(4,0,x-1,y-2,x+1,y-2); dot(x,y,1,2); pixel(x,y,5);
      line(7,0,X(3),y+2,X(5),y+2,X(6),y+1);
    } else if(space) {
      poly(2,x-4,y,x-1,y-1,x,y-5,x+1,y-1,x+4,y,x+1,y+1,x,y+4,x-1,y+1);
      line(7,0,x-3,y,x+3,y);line(4,0,x,y-3,x,y+3); glint(x,y,phase>2?2:1);
    } else if(sun) {
      poly(2,X(-3),y+1,X(-2),y-3,x,y-2,X(2),y-6,X(3),y-1,X(1),y+2);
      poly(4,X(-1),y+1,X(-1),y-2,x,y-1,X(2),y-3,X(1),y+1);
      pixel(x,y,5);
    } else {
      line(3,1,X(-2),y-3,X(-3),y,X(-1),y+2,X(2),y+1,X(2),y-1,x,y-1);
      line(4,0,X(-2),y-3,X(-3),y,X(-1),y+2,X(1),y+2);
      pixel(x,y,5);
    }
  }
  function handle(length=23) {
    line(1,1,4,27,length,31-length); line(7,0,3,27,length-1,31-length);
    line(6,0,5,27,length,32-length);
    for(let i=5;i<length-2;i+=3) line(i%2?2:6,0,i-1,30-i,i+1,32-i);
    dot(4,27,2,6);line(7,0,2,27,4,25,6,27);pixel(4,27,8);pixel(3,28,3);
    line(8,0,10,20,12,22);
  }
  function blade() {
    if(tide) {
      poly(2,10,18,15,10,20,8,19,6,29,2,27,10,23,13,22,11,19,17,13,21);
      poly(3,10,18,15,11,21,9,20,7,29,2,22,10,17,14,13,19);
      line(4,0,12,15,15,10,20,8,19,6,28,3);
      line(5,0,16,10,20,8); line(3,0,20,15,22,11,24,12,27,9);
    } else if(sun) {
      poly(2,9,17,24,2,29,2,28,8,25,9,25,12,15,22);
      poly(3,10,17,24,2,29,2,13,19);
      line(4,0,11,16,24,3,28,3); line(6,0,15,20,26,9);
      for(let i=14;i<=23;i+=3) line(4,0,i,30-i,i+1,31-i);
      poly(4,19,7,23,1,23,4);
    } else if(rose) {
      poly(2,10,19,13,12,15,13,19,6,21,8,29,2,24,11,25,12,18,16,19,18,12,21);
      poly(3,10,19,13,12,15,13,19,6,21,8,29,2,11,20);
      line(4,0,12,19,28,3);line(7,0,12,16,16,14,17,11,21,10,22,7);
      line(8,0,17,13,17,11,19,10);
    } else {
      poly(2,10,18,18,10,18,13,12,21);poly(3,20,8,29,2,23,11,20,11);
      line(7,0,12,20,28,3);line(4,0,11,17,18,10);line(5,0,23,6,28,3);
      line(3,0,16,18,23,13,24,12);line(3,0,13,12,18,7);
    }
    line(6,1,5,15,9,16,15,22,16,26); line(8,0,5,14,10,16,15,21,17,26);
    crest(10,21);
  }
  function ranged() {
    const pull=['pulling_0','pulling_1','pulling_2'].indexOf(pose)+1;
    if(family==='bow') {
      const a=28+Math.min(1,pull),b=4+pull,mid=pull?15+3*pull:16;
      line(8,0,a,b,mid,mid,b,a);
      for(const reverse of [false,true]) {
        const arm=(c,r,...p)=>line(c,r,...(reverse?p.map((_,i)=>p[i^1]):p));
        arm(1,1,10,10,16,5,22,4,a,b);
        arm(3,1,10,10,16,5,22,4,a,b);
        arm(4,0,9,9,16,4,22,3,a,b-1);
        arm(2,0,11,11,17,6,23,5,a,b+1);
        arm(7,0,13,9,16,8,20,8,23,6);
        if(sun) arm(3,0,14,6,15,2,17,5,21,1,20,5);
        if(space) arm(7,0,21,1,25,2,27,b-1);
        if(rose) arm(7,1,19,5,22,7,26,6);
        if(tide) arm(3,0,15,5,19,2,22,2,25,4);
        arm(8,1,a-2,b,a,b-1);
      }
      line(6,1,7,13,13,7); line(8,0,6,13,13,6);
      crest(10,10);
      if(pull) {
        const tip=Math.max(2,mid-18);
        line(1,1,mid,mid,tip,tip);line(8,0,mid,mid,tip,tip);
        poly(3,tip,tip,tip+6,tip+1,tip+3,tip+3,tip+1,tip+6);
        line(5,0,tip,tip,tip+5,tip+1);
        line(7,0,mid-3,mid,mid-1,mid,mid,mid-1,mid,mid-3);
      }
    } else {
      const charged=pose==='arrow'||pose==='firework',t=charged?3:pull;
      const mid=12+4*t;
      line(8,0,26,3,mid,mid,3,26);
      line(1,2,9,9,28,28);line(6,2,16,16,28,28);line(7,0,13,10,29,26);
      line(3,1,10,10,25,25);line(4,0,13,13,26,26);
      line(6,1,3,26,4,18,7,12,12,7,18,4,26,3);
      line(3,1,2,24,4,17,8,11,11,8,17,4,24,2);
      line(4,0,2,24,3,17,7,10,10,7,17,3,24,2);
      line(7,0,5,23,7,16,11,11,16,7,23,5);
      line(8,0,3,22,5,24,3,26);line(8,0,22,3,24,5,26,3);
      crest(7,16);crest(16,7,-1);
      jewel(25,25);
      if(charged) {
        line(1,1,5,5,22,22);line(8,0,5,5,22,22);
        if(pose==='arrow') {
          poly(7,2,2,10,3,6,6,3,10);line(5,0,2,2,9,3);
          line(4,0,2,3,3,9);line(3,1,16,19,19,22);line(3,1,19,16,22,19);
        } else {
          poly(5,3,7,7,3,14,10,10,14);
          for(let i=5;i<11;i+=3) line(0,0,i,i+2,i+3,i-1);
          poly(0,1,1,9,2,2,9);poly(4,2,2,7,2,2,7);
          for(let y=1;y<15;y++) for(let x=1;x<15;x++) if(raw[y][x]===colors[0]||raw[y][x]===colors[4]) raw[y][x]=0xff464aff;
          line(5,0,2,2,5,2);
        }
      } else jewel(10,10);
    }
  }
  switch(family) {
    case 'bow': case 'crossbow': ranged();break;
    case 'sword':handle(13);blade();break;
    case 'fishing_rod':
      if(!pose) {
        line(8,0,28,3,28,16,26,21,24,23);
        line(7,0,24,24,24,27,22,29,20,28,20,26);
        dot(24,23,2,3);line(5,0,22,22,26,22);
      }
      handle(17);line(2,1,12,19,21,9,28,3);line(4,0,12,18,21,8,29,2);
      for(let i=15;i<=27;i+=4)line(8,0,i,29-i,i+2,31-i);
      line(7,0,13,20,17,20,18,16,22,14,22,11,26,9,27,6,29,5);
      dot(13,23,4,1);dot(13,23,3,6);crest(13,23);
      line(8,0,15,26,17,28,19,27);break;
    case 'spear':
      if(pose) {
        line(1,1,6,6,29,29);line(7,0,6,5,29,28);
        for(let i=9;i<26;i+=5)line(6,0,i-1,i+1,i+1,i-1);
        line(8,0,20,22,22,20);line(8,0,26,28,28,26);
        poly(2,1,1,10,4,8,6,6,8,4,10);poly(4,1,1,10,4,7,6);line(5,0,2,2,7,5);
        if(tide) {line(3,0,3,10,7,12,11,11,12,7,10,3);line(4,0,3,10,3,6);}
        if(sun) {poly(4,1,1,12,7,8,8,7,12);line(3,0,2,2,9,9);}
        if(rose) {line(7,1,6,10,4,14,10,11);line(7,1,10,6,14,4,11,10);}
        if(space) {line(7,0,2,9,4,13,7,13);line(7,0,9,2,13,4,13,7);}
        crest(9,9); break;
      }
      handle(23);
      poly(2,15,12,20,6,30,1,25,11,19,16,19,12);
      poly(3,15,12,20,6,30,1,19,12);line(5,0,21,7,29,2);line(4,0,15,15,24,6);
      line(7,0,12,12,16,12,19,15,19,19);
      if(tide) line(3,0,14,11,16,5,20,3,18,7,17,10);
      if(sun) {poly(3,14,13,14,6,19,8);poly(4,19,18,24,13,25,17);}
      if(rose) {poly(6,13,11,10,5,16,7,19,11);line(7,0,11,6,16,10);crest(21,10);}
      if(space) {line(7,0,13,9,16,4,21,3);line(7,0,22,18,27,15,28,10);}
      crest(16,15);break;
    case 'axe':
      handle(27);
      poly(2,6,5,14,7,22,6,25,12,24,17,28,24,20,23,12,19,8,13);
      poly(3,6,5,14,7,20,7,17,11,18,16,22,20,28,24,18,22,10,16);
      poly(4,6,5,10,11,16,18,23,22,28,24,19,23,11,18,7,12);
      line(5,0,6,6,8,13,13,19,20,22);
      line(6,1,14,6,25,17);line(8,0,15,5,26,16);crest(20,11);
      if(sun) {
        poly(3,20,4,22,1,29,1,30,11,25,10);line(4,0,22,2,29,2,30,9);
        line(2,0,9,8,15,15,22,19);line(4,0,11,9,15,14,20,17);
      } else if(space) {
        line(7,0,21,3,25,1,29,4,30,10,26,11);
        poly(1,10,9,15,9,20,14,21,19,14,15);
        line(7,0,10,9,14,14,20,18);glint(15,12,phase>2?2:1);
      } else if(rose) {
        line(7,1,11,7,10,4,14,2,18,4,19,7);crest(13,7);
        line(6,0,11,9,15,11,14,14,18,15,19,18,23,20);
      } else {
        line(7,0,10,7,10,4,14,2,16,5,13,5);line(7,0,23,16,27,15,29,17,27,19);
      }
      break;
    case 'pickaxe': case 'hoe': {
      const pick=family==='pickaxe';
      handle(25);
      if(sun) {
        poly(3,7,4,7,10,16,5,16,10,21,6);line(4,0,7,8,11,5,15,5);
        if(pick) poly(4,24,12,21,19,26,17,21,24,28,22);
      }
      if(rose) {
        poly(6,4,5,6,10,11,8,13,4);line(7,0,6,9,8,6,12,5);
        poly(7,13,5,16,10,19,9,21,6);
      }
      if(space) {
        line(7,0,6,7,9,7,13,9);
        if(pick) line(7,0,22,17,24,22,24,25,21,27);
      }
      poly(2,3,4,10,2,17,3,23,7,20,12,14,7,9,5);
      poly(3,3,4,10,2,17,3,23,7,16,5,10,4);
      line(5,0,4,4,10,2,15,3);
      if(pick) {
        poly(2,20,10,24,7,28,13,29,22,27,28,25,19);
        line(3,1,23,10,27,15,28,21,27,26);line(4,0,24,8,28,14,29,21,27,28);
      } else {
        poly(3,17,9,25,9,29,12,24,17,20,13);
        line(5,0,24,17,29,12);line(4,0,23,16,28,11);
      }
      if(space) {line(1,1,12,2,12,4);line(8,0,11,2,11,4);if(pick)line(7,0,26,18,29,18);}
      if(rose && pick) {line(7,0,25,13,22,17,26,19,26,21);dot(26,19,1,4);}
      crest(21,10);break;
    }
    case 'shovel':
      handle(20);poly(2,13,11,19,5,28,3,29,12,23,18,18,18);
      poly(3,13,11,19,5,28,3,19,14);
      line(4,0,14,11,19,6,28,3,29,11,26,15);
      line(5,0,20,5,27,3);line(4,0,18,14,25,7);
      if(tide) {
        line(7,0,17,11,19,7,23,5);line(7,0,20,14,24,12,27,7);dot(21,11,1,5);
      } else if(sun) {
        poly(3,15,9,15,4,20,6,23,1,25,5);poly(3,24,16,30,16,27,12,30,10);
        line(4,0,16,7,20,7,23,4,24,6);line(6,1,20,11,25,6);line(4,0,20,11,25,6);
      } else if(rose) {
        poly(6,15,12,15,4,21,3,26,6,19,12);poly(7,19,14,24,14,30,8,27,17,22,18);
        line(8,0,16,5,21,4,24,6);line(4,1,18,12,25,6);line(5,0,18,12,25,6);
      } else {
        poly(1,17,9,24,5,27,5,25,12,21,14);line(7,0,16,9,24,4,27,4);crest(22,10);
      }
      line(8,1,12,12,19,19);crest(16,15);break;
    case 'mace':
      handle(21);
      if(sun) {
        for(let i=0;i<8;i++) {
          const a=i*Math.PI/4;
          line(3,1,20+Math.round(6*Math.cos(a)),11+Math.round(6*Math.sin(a)),20+Math.round(9*Math.cos(a)),11+Math.round(9*Math.sin(a)));
        }
        dot(20,11,8,6);dot(20,11,7,4);dot(20,11,6,2);crest(20,11);break;
      }
      if(rose) {
        for(const [x,y] of [[19,6],[14,11],[23,7],[25,12],[20,16]]) {
          dot(x,y,5,2);dot(x,y-1,4,3);line(4,0,x-3,y-3,x,y-5,x+2,y-4);
        }
        dot(20,11,5,6);crest(20,11);line(7,1,12,15,9,13,9,10);
        line(8,0,11,15,8,12,9,9);break;
      }
      if(space) {
        dot(20,11,8,2);dot(20,11,7,3);dot(20,11,6,0);crest(20,11);
        line(7,0,11,14,9,18,16,17,26,11,30,6,28,6);
        glint(12+frame*2,17-Math.trunc(frame*frame/6),2);break;
      }
      for(const [x,y] of [[11,9],[21,2],[29,10],[21,19]]) dot(x,y,2,7);
      poly(2,11,10,20,2,29,11,20,21);
      poly(3,11,10,20,2,29,11,20,15);
      line(4,1,13,10,20,4,28,11,20,18,13,10);
      line(5,0,12,10,20,3,22,5);dot(20,11,5,1);crest(20,11);break;
    case 'sugar_die':
      poly(7,4,9,16,3,27,9,27,22,16,29,4,22);
      poly(8,4,9,16,15,16,29,4,22);
      poly(5,4,9,16,3,27,9,16,15);
      line(5,0,4,10,4,22,15,28);line(4,0,16,16,27,10,27,22);
      for(const [x,y] of [[7,15],[13,18],[7,20],[13,23],[19,22],[24,16],[16,9]]) dot(x,y,1,1);
      break;
    case 'sun_coin':
      dot(16,16,13,1);dot(16,15,12,6);dot(16,15,11,8);dot(16,15,10,2);
      for(let i=0;i<8;i++) {
        const a=Math.PI*(i+frame/8)/4;
        line(4,1,16+Math.round(7*Math.cos(a)),15+Math.round(7*Math.sin(a)),16+Math.round(8*Math.cos(a)),15+Math.round(8*Math.sin(a)));
      }
      dot(16,15,6,4);dot(18,13,5,1);line(5,0,14,11,12,13,12,16);glint(19,12,3);break;
    case 'star_prism':
      poly(2,16,3,29,23,15,29,2,23);
      poly(7,16,3,15,25,2,23);poly(3,16,3,15,25,29,23);
      poly(4,16,7,20,21,16,25);line(5,0,15,5,3,23,15,26,28,23);
      line(8,0,2,19,9,18,15,15,22,14,29,8);glint(16,15,phase+1);break;
    case 'wind_chime':
      line(7,0,16,1,16,7,21,8,25,14,26,17,6,17,7,13,11,7,16,6);
      poly(6,6,17,10,9,16,6,22,9,26,17);
      poly(3,9,15,11,9,16,7,21,9,23,15);
      line(5,0,11,13,13,9,16,8);line(8,1,6,17,26,17);dot(16,20,2,7);
      line(8,0,16,21,16,25);poly(7,16,23,12+phase,26,9+phase,30,15+phase,28,17,25);
      line(4,0,17,23,14+phase,27,10+phase,30);break;
    default: throw Error(family);
  }
  // Sweep only the coloured metal, preserving a solid outline during every frame.
  const out=field();
  for(let y=0;y<size;y++) for(let x=0;x<size;x++) {
    const col=raw[y][x], k=colors.indexOf(col);
    const d=((family==='crossbow'||(family==='spear'&&pose))?x+y:x-y+32)-frame*7-8;
    if(col) out[y][x]=(Math.abs(d)<3 && [2,3,4,6,7].includes(k))?colors[Math.abs(d)<=1?5:k+1]:col;
    else if(raw[y-1]?.[x]||raw[y+1]?.[x]||raw[y][x-1]||raw[y][x+1]) out[y][x]=colors[0];
  }
  if(!pose || !['spear','bow','crossbow'].includes(family)) {
    glint(5,6+(sun?-phase:phase),[1,2,3,2,1,0,0,0][frame]);
    glint(25,21-phase,[0,0,0,0,1,2,3,2][frame]);
  }
  return out.map((row,y)=>row.map((v,x)=>light[y][x]||v));
}

// Optional local Blockbench fixture. Java item/generated has no explicit geometry
// in a model JSON. Bake one frame into 1-unit-thick strips for the Display editor.
// This output is never packaged. The vanilla parents supply the inherited transforms.
const vanillaRoot=process.argv.find(a=>a.startsWith('--minecraft='))?.slice(12);
function preview(asset,model,frame) {
  const directory=root+'/code/build/atlas-bb/assets/contribution/';
  const elements=[];
  for(let y=0;y<size;y++) for(let x=0;x<size;) {
    if(!frame[y][x]) { x++; continue; }
    const origin=x;
    while(x<size && frame[y][x]) x++;
    const a=origin/2, b=x/2, v=y/2, w=v+0.5;
    const face=(u,h)=>({uv:[u,v,h,w],texture:'#0'});
    elements.push({from:[a,16-w,7.5],to:[b,16-v,8.5],faces:{
      north:face(b,a),south:face(a,b),east:face(b-0.5,b),west:face(a,a+0.5),up:face(a,b),down:face(a,b)
    }});
  }
  let display={...model.display},parent=model.parent;
  while(parent && !parent.includes('builtin/')) {
    const json=JSON.parse(readFileSync(resolve(vanillaRoot,'models',parent.replace('minecraft:','')+'.json'),'utf8'));
    display={...json.display,...display};
    parent=json.parent;
  }
  save(directory+'textures/'+asset+'.png',png(frame));
  json(directory+'models/'+asset+'.json',{gui_light:'front',textures:{'0':'contribution:'+asset},elements,display});
}

function displayFor(family,pose) {
  const paired=(x,y,z,yaw,roll,scale,pitch=0,leftYaw=-yaw)=>Object.fromEntries([1,-1].map(side=>[
    'firstperson_'+(side===1?'right':'left')+'hand',
    {rotation:[pitch,side===1?yaw:leftYaw,side*roll],translation:[x,y,z],scale:[scale,scale,scale]}
  ]));
  if(['sword','axe','shovel','hoe','pickaxe','mace'].includes(family)) return paired(0.5,3.3,-2.6,-73,30,0.565,0,102);
  if(family==='fun') return paired(0,4.1,-2.1,-58,12,0.45,0,118);
  if(family==='bow') return pose ? paired(0,3.35,-1.3,-83,25,0.56) : paired(0.25,3.45,-2.4,-79,27,0.56,0,104);
  if(family==='crossbow') {
    // The raised charging pose presents the stock edge-on at the vanilla -90°.
    // Keep the string visible above the hotbar without rotating the loaded projectile.
    const pull=pose.startsWith('pulling_');
    const translation=pull ? [0.6,5.65,0.25] : pose ? [1.13,4,1.13] : [0.5,3.5,-2.8];
    const scale=pull?0.60:pose?0.65:0.55;
    const hand=angle=>({rotation:[pull?-59:pose?-87:-77,0,angle],translation,scale:[scale,scale,scale]});
    return {firstperson_righthand:hand(-55),firstperson_lefthand:hand(35)};
  }
  if(family==='spear'&&pose) {
    const hand=side=>({rotation:[-20,90*side,-35*side],translation:[2.9,2,-1.65],scale:[1.21,1.21,0.64]});
    return {firstperson_righthand:hand(1),firstperson_lefthand:hand(-1)};
  }
}

function model(family,theme,name,pose='') {
  const key=family==='fun'?name:family+'/'+theme+(pose?'_'+pose:'');
  const asset='item/atlas/'+key;
  const parent=({bow:'bow',crossbow:'crossbow',fishing_rod:'handheld_rod',spear:pose?'spear_in_hand':'generated',mace:'handheld_mace',fun:'generated'})[family]||'handheld';
  const strips=Array.from({length:frames},(_,f)=>draw(family==='fun'?name.slice(4):family,theme,pose,f));
  save(pack+'textures/'+asset+'.png',png(strips.flat()));
  json(pack+'textures/'+asset+'.png.mcmeta',{animation:{frametime:3,interpolate:false}});
  const model={parent:'minecraft:item/'+parent,textures:{layer0:'contribution:'+asset},display:displayFor(family,pose)};
  json(pack+'models/'+asset+'.json',model);
  if(vanillaRoot) preview(asset,model,strips[1]);
  if(!pose) save(tiles+key+'.png',png(strips[1]));
  return {type:'minecraft:model',model:'contribution:'+asset};
}
function definition(family,theme) {
  const view=pose=>model(family,theme,'',pose);
  const base=view('');
  const condition=(prop,yes)=>({type:'minecraft:condition',property:'minecraft:'+prop,on_true:yes,on_false:base});
  const select=(prop,cases,fallback)=>({type:'minecraft:select',property:'minecraft:'+prop,cases,fallback});
  if(family==='spear') return {model:select('display_context',[
    {when:['gui','ground','fixed','on_shelf'],model:base}],view('in_hand')),swap_animation_scale:1.95};
  if(family==='fishing_rod') return {model:condition('fishing_rod/cast',view('cast'))};
  if(family!=='bow' && family!=='crossbow') return {model:base};
  const bow=family==='bow';
  const pull=condition('using_item',{type:'minecraft:range_dispatch',
    property:bow?'minecraft:use_duration':'minecraft:crossbow/pull',...(bow?{scale:0.05}:{}),
    fallback:view('pulling_0'),entries:[{threshold:bow?0.65:0.58,model:view('pulling_1')},
      {threshold:bow?0.9:1,model:view('pulling_2')}]});
  return {model:bow?pull:select('charge_type',[{when:'arrow',model:view('arrow')},{when:'rocket',model:view('firework')}],pull)};
}

const items=JSON.parse(readFileSync(catalog,'utf8')).filter(entry=>!entry.key.includes('/atlas_'));
for(const [theme,[title,price]] of Object.entries(sets)) {
  Object.entries(families).forEach(([family,category],index)=>{
    const key='skin/'+family+'/atlas_'+theme;
    const material=index<6?'golden_':'';
    const name=title+'·'+sets[theme][3].split(' ')[index]+category;
    items.push({key,name,category,price,description:'动态 · '+category+'外观 · 需配套资源包',icon:'minecraft:'+material+family});
    json(pack+'items/wardrobe/'+key+'.json',definition(family,theme));
  });
}
json(catalog,items);
for(const [key,theme] of Object.entries({sugar_die:'tide',sun_coin:'solar',star_prism:'orbit',wind_chime:'tide'}))
  json(pack+'items/fun/'+key+'.json',{model:model('fun',theme,'fun/'+key)});

// Render the very same drawings at inventory zoom for the desktop contact sheet.
const sheets=[];
for(let frame=0;frame<frames;frame++) {
  const sheet = [];
  function row(icons) {
    for(let y=-2;y<size+2;y++) {
      const pixels=[];
      for(const [i,icon] of icons.entries()) for(let x=-2;x<size+2;x++) {
        const color=icon[y]?.[x]||((i+Math.floor(sheet.length/144))%2?0x283342ff:0x354153ff);
        for(let k=0;k<4;k++) pixels.push(color);
      }
      for(let k=0;k<4;k++) sheet.push(pixels);
    }
  }
  for(const theme of Object.keys(sets)) row(Object.keys(families).map(k=>draw(k,theme,'',frame)));
  row([draw('sugar_die','tide','',frame),draw('sun_coin','solar','',frame),draw('star_prism','orbit','',frame),
    draw('wind_chime','tide','',frame),...['pulling_0','pulling_1','pulling_2'].map(p=>draw('bow','tide',p,frame)),
    draw('crossbow','solar','arrow',frame),draw('crossbow','solar','firework',frame),draw('fishing_rod','briar','cast',frame)]);
  sheets.push(sheet);
}
save(root+'/code/build/atlas-preview.png',png(sheets[0],sheets.slice(1)));
