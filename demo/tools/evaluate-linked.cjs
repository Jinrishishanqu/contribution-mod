// Replay the exact post-discount units and actual integer grants from the contribution simulation.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const Engine = require('../assets/company-engine.js');
const prices=require('../../code/src/main/resources/contribution/cosmetics.json');
assert.ok(prices.filter(c=>c.price===100 && c.key.startsWith('skin/')).length>=6);
const traces = require('../../code/build/simulation/player-hours.json');
const median=xs=>xs.sort((a,b)=>a-b)[Math.floor(xs.length/2)];
function run(trace,strategy) {
  const game=Engine.create();
  const totals=game.players.map(()=>({income:0,fees:0,buys:0,spent:0,firstBuy:0,skinDay:0,lastSkin:0}));
  const firms=['red','deep','farm'];
  game.players.forEach(p=>p.cash=0);
  let changed=0,ticks=0;
  for (let hour=0;hour<trace.length;hour++) {
    const [income,people]=trace[hour];
    const opening=game.companies.map(c=>c.fair);
    game.players.forEach((p,i)=>{
      const wallet=totals[i];
      wallet.income+=income[i];p.cash+=income[i];
      for(const [key,units] of Object.entries(people[i])) game.workUnits(i,key,units);
      const purchase=(id,buy,n)=>{
        const receipt=game.trade(i,id,buy,n);
        if (!receipt.ok) return;
        wallet.fees+=receipt.fee;
        if(buy){wallet.buys++;wallet.firstBuy ||= 1+Math.floor(hour/24);}
      };
      const day=1+Math.floor(hour/24);
      if(hour%24===12 && income[i]>=10) {
        // Preference for a 100-point skin. After that, reserve the next purchase before investing.
        if(p.cash>=100 && (!wallet.skinDay || day>=wallet.lastSkin+14)) {
          wallet.spent+=100;p.cash-=100;
          wallet.skinDay ||= day;wallet.lastSkin=day;
        }
        if(strategy==='hold' && p.cash>=150 && wallet.skinDay && game.position(i,firms[i]).shares<4) purchase(firms[i],true,1);
        if(strategy==='chase' && p.cash>=150 && wallet.skinDay) {
          const target=game.companies.reduce((a,b)=>a.day>=b.day?a:b);
          purchase(target.id,true,1);
        }
      }
      // A builder knows their own plan. Buy the leading activity before the first
      // close, liquidate at the end of that session (even if the project disappoints).
      if(strategy==='builder' && hour%24===12 && wallet.skinDay && p.cash>=150){
        const key=Object.entries(people[i]).sort((a,b)=>b[1]-a[1])[0]?.[0];
        if(key){
          for(let count=7;count>0;count--){
            const q=game.quote(i,key,true,count);
            if(q.ok && p.cash-q.total>=100){purchase(key,true,count);break;}
          }
        }
      }
      if(strategy==='builder' && hour%24===(i===2?13:14)) {
        for(const c of game.companies) {
          const q=game.position(i,c.id).available;
          if(q) purchase(c.id,false,q);
        }
      }
      if(strategy==='chase' && hour%24===13 && Object.keys(people[i]).length){
        for(const c of game.companies){
          const available=game.position(i,c.id).available;
          if(available) purchase(c.id,false,available);
        }
      }
      assert.ok(p.cash>=0);
    });
    game.advance(1);
    game.companies.forEach((c,i)=>{ticks++;changed+=Number(c.fair!==opening[i]);});
  }
  return totals.map((wallet,i)=>{
    const p=game.players[i];
    let liquidation=0;
    for(const c of game.companies) {
      const q=game.position(i,c.id).shares;
      if (!q) continue;
      const g=Engine.gross(c.fair,c.supply,false,q);
      c.supply-=q; // Each remaining share is sold once, in roster order.
      liquidation+=g-Math.max(1,Math.round(g*.02));
    }
    const gain=p.cash+wallet.spent+liquidation-wallet.income;
    return {...wallet,dividends:p.dividends,gain,changed,ticks};
  });
}
const report={};
for(const strategy of ['none','hold','chase','builder']) {
  const players=traces.flatMap(t=>run(t,strategy));
  const sum=key=>players.reduce((a,p)=>a+p[key],0);
  report[strategy]={players:players.length,investors:players.filter(p=>p.buys).length,
    firstBuy:median(players.filter(p=>p.buys).map(p=>p.firstBuy))||0,
    skinDay:median(players.map(p=>p.skinDay)),income:sum('income'),spent:sum('spent'),fees:sum('fees'),dividends:sum('dividends'),gain:sum('gain'),worst:Math.min(...players.map(p=>p.gain)),best:Math.max(...players.map(p=>p.gain)),changed:sum('changed')/3};
}
console.table(report);
assert.equal(report.none.gain,0);
assert.equal(report.hold.income,report.none.income);
assert.equal(report.hold.skinDay,report.none.skinDay);
assert.ok(report.hold.investors>=80);
assert.ok(report.hold.gain<report.hold.income*.1);
assert.ok(report.chase.gain<report.chase.income*.1);
assert.ok(report.builder.gain<report.builder.income*.1);
for (const row of Object.values(report)) {
  assert.equal(row.skinDay,report.none.skinDay);
  assert.ok(row.spent>=report.none.spent*.95);
}
assert.ok(report.hold.changed>0);
fs.writeFileSync(path.join(__dirname,'../reports/linked-economy.json'),JSON.stringify(report,null,2)+'\n');
// File URLs cannot fetch JSON reliably. Keep a reproducible, network-free viewer dataset.
const activity=require('../reports/contribution-economy.json');
const review={activity,market:report};
fs.writeFileSync(path.join(__dirname,'../reports/economy-data.js'),
  '// Generated by evaluate-linked.cjs\nwindow.economyReport='+JSON.stringify(review)+';\n');
console.log('LINKED_ECONOMY_PASS');
