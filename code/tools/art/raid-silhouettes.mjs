// Compare actual uncoloured voxels and three orthographic silhouettes. Coordinates
// share the floor and the same pixel grid as the in-game carrier. Never infer
// recognition from this alone. Inspect portraits, poses and captured fights too.
import assert from 'node:assert/strict';
import {pathToFileURL} from 'node:url';
import {mkdirSync,writeFileSync} from 'node:fs';
import {roster,assemble} from './raid-creatures.mjs';
import {occupied} from './raid-rotations.mjs';

function shape(rig) {
    const masks = [new Set(),new Set(),new Set(),new Set()];
    for (const part of rig.parts) {
        for(const {x,y,z} of occupied(part)) {
            assert(x>=-32 && x<32 && y>=-32 && y<32 && z>=-32 && z<32);
            masks[0].add(x+64*y+4096*z);
            masks[1].add(x+64*y);
            masks[2].add(z+64*y);
            masks[3].add(x+64*z);
        }
    }
    return {key:rig.key, masks};
}
function jaccard(a,b) {
    if(a.size>b.size)return jaccard(b,a);
    let shared=0;
    for(const cell of a)if(b.has(cell))shared++;
    return shared/(a.size+b.size-shared);
}
export function compareFigures(rigs) {
    const rows=[],items=rigs.map(shape);
    for(const [i,a] of items.entries())for(const b of items.slice(i+1)){
        const [volume,front,side,top]=a.masks.map((s,k)=>jaccard(s,b.masks[k]));
        const mean=(front+side+top)/3;
        rows.push({a:a.key,b:b.key,volume,mean,front,side,top});
    }
    return rows;
}
// Authoring budget, separate from gameplay distance and balance. These bounds
// force a review when the form or major silhouette starts to repeat.
export function checkSilhouettes(pairs=compareFigures(roster.map(assemble))) {
    assert.equal(pairs.length,3828);
    const repeated=pairs.filter(r=>r.volume>=.75 || r.mean>=.84 ||
        Math.max(r.front,r.side,r.top)>=.90);
    assert.equal(repeated.length,0,'Review geometry, not palette: '+repeated.map(format).join(', '));
}

const pct=x=>Math.round(x*100);
const format=r=>[r.a,r.b,pct(r.volume),pct(r.mean),pct(r.front),pct(r.side),pct(r.top)].join(' ');
if (process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href) {
    const pairs=compareFigures(roster.map(assemble));
    assert.equal(pairs.length,3828);
    const folder=new URL('../../build/reports/raid/',import.meta.url);
    mkdirSync(folder,{recursive:true});
    writeFileSync(new URL('silhouettes.json',folder),JSON.stringify(pairs));
    const report={};
    for(const metric of ['volume','mean','front','side','top']){
        const sorted=pairs.slice().sort((a,b)=>b[metric]-a[metric]);
        report[metric]={max:sorted[0][metric],p95:sorted[Math.floor(.05*sorted.length)][metric],
            over90:sorted.filter(r=>r[metric]>.90).length,worst:sorted[0].a+' / '+sorted[0].b};
    }
    console.table(report);
    console.log('Pairs sorted by combined similarity. Volume / mean / front / side / top (%)');
    console.log(pairs.sort((a,b)=>b.volume+b.mean-a.volume-a.mean)
        .slice(0,Number(process.env.RAID_PAIR_LIMIT || 12)).map(format).join('\n'));
    checkSilhouettes(pairs);
}
