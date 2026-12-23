// Deterministic acceptance gates. Fails on an invariant violation; no synthetic "fun" score.
'use strict';
const assert = require('node:assert/strict');
const engine = require('../assets/company-engine.js');
const fs = require('node:fs');
const path = require('node:path');
let checks=0;
for(let before=0;before<=80;before++) for(let amount=1;amount<=100;amount++) {
  const price=engine.gross(32,before,true,amount);
  const partial=engine.gross(32,before,true,1)+(amount===1?0:engine.gross(32,before+1,true,amount-1));
  assert.equal(price,partial);
  assert.equal(price,engine.gross(32,before+amount,false,amount));
  checks++;
}
for(const {base} of engine.create().companies) {
  assert.equal(engine.value(base,1000,1000),base);
  assert.ok(engine.value(base,6000,6000)>=base+3);
  for(let week=0;week<=336000;week+=100) {
    const day=Math.min(week,48000);
    const fair=engine.value(base,day,week);
    assert.ok(fair>=base && fair<=base+14);
    assert.ok(engine.value(base,Math.max(0,day-100),week)<=fair);
    assert.ok(engine.value(base,Math.max(0,day-100),Math.max(0,week-100))<=fair);
  }
}
function cycle(work) {
  const game=engine.create();
  const company=game.companies[0];
  assert.ok(game.trade(0,company.id,true,6).ok);
  for(let i=0;i<work;i++) {
    game.work(0,company.id,1000);
    game.advance(1);
  }
  const peak=company.fair;
  const sale=game.trade(0,company.id,false,6);
  assert.ok(sale.ok);
  game.advance(170);
  assert.equal(company.price,company.base);
  return {hours:work,peak,profit:game.players[0].cash-500};
}
const solo=cycle(1), project=cycle(6);
assert.ok(solo.profit<=0);
assert.ok(project.profit>0);
let trades=0,denied=0,paid=0,volume=0,fees=0,emission=0,highest=0,lowest=Infinity;
const seeds=32,weeks=12;
for(let seed=1;seed<=seeds;seed++) {
  let state=seed, random=()=>((state=(Math.imul(1664525,state)+1013904223)>>>0)/4294967296);
  const e=engine.create();
  const people=1+(seed%3);
  let cash=1500;
  for(let h=0;h<weeks*168;h++) {
    const oldDividend=e.players.reduce((a,p)=>a+p.dividends,0);
    const oldPrices=e.companies.map(c=>c.fair);
    const empty=h%336>=240;
    if (!empty) for(let player=0;player<people;player++) {
      const focus=e.companies[Math.floor(h/36+seed)%10];
      if(random()<.5)e.work(player,focus.id,Math.floor(random()*2400)+1);
      if(random()>.45)continue;
      const c=random()>.65?focus:e.companies[Math.floor(random()*10)];
      const shares=e.position(player,c.id).shares;
      const buy=!shares||random()>.6;
      const quantity=1+Math.floor(random()*(buy?6:shares));
      const quote=e.quote(player,c.id,buy,quantity);
      const before=e.players[player].cash;
      const receipt=e.trade(player,c.id,buy,quantity);
      assert.deepEqual(quote,receipt);
      if(!receipt.ok) {denied++;assert.equal(before,e.players[player].cash);continue;}
      cash+=buy?-receipt.total:receipt.total;
      trades++;volume+=receipt.gross;fees+=receipt.fee;
      const pos=e.position(player,c.id);
      assert.ok(pos.remaining>=0 && pos.remaining<=300);
      if(buy) {
        let total=0,sector=0;
        for(const f of e.companies) {
          const marked=e.position(player,f.id).shares*f.price;
          total+=marked;if(f.sector===c.sector)sector+=marked;
        }
        assert.ok(total<=600 && sector<=200);
      }
    }
    e.advance(1);
    const payout=e.players.reduce((a,p)=>a+p.dividends,0)-oldDividend;
    assert.ok(payout>=0 && payout<=(e.hour%168===0?120:0));
    cash+=payout; paid+=payout;
    assert.equal(cash,e.players.reduce((a,p)=>a+p.cash,0));
    for (const p of e.players) assert.ok(Number.isSafeInteger(p.cash) && p.cash>=0);
    e.companies.forEach((c,i)=>{
      if(empty) assert.ok(c.fair<=oldPrices[i]);
      assert.equal(c.supply,e.players.reduce((a,p,i)=>a+e.position(i,c.id).shares,0));
      assert.ok(c.supply>=0 && c.price>=c.base && c.price<=c.base+22);
      highest=Math.max(highest,c.price);lowest=Math.min(lowest,c.price);
    });
  }
  const liquidation=e.companies.reduce((v,c)=>v+engine.gross(c.fair,c.supply,false,c.supply),0);
  emission+=cash+liquidation-1500;
}
const report={seeds,weeks,hours:seeds*weeks*168,checks,solo,project,trades,denied,volume,fees,paid,lowest,highest,netChangeAtLiquidationBeforeFinalFee:emission};
fs.writeFileSync(path.join(__dirname,'../reports/company-market.json'),JSON.stringify(report,null,2)+'\n');
console.log('COMPANY_SIM_PASS',report);
