// Replay the same 32 synthetic three-player servers. No game files are read.
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const E = require('../assets/company-engine.js');
const catalog = require('../assets/project-catalog.js');
const traces = require('../../code/build/simulation/player-hours.json');
assert.deepEqual(catalog,require('../../code/src/main/resources/contribution/project-companies.json'));
assert.equal(new Set(catalog.map(c=>[c.first,c.second].sort().join('/'))).size,catalog.length);
const fresh=()=>E.create({projects:true});
const symbols=[...fresh().companies,...catalog];
assert.equal(new Set(symbols.map(c=>c.icon)).size,symbols.length);
assert.equal(new Set(symbols.map(c=>c.name)).size,symbols.length);
for(const id of ['mill','camp']) {
  const game=fresh();
  const firm=game.companies.find(c=>c.id===id);
  assert.ok(game.trade(0,id,true,5).ok);
  game.work(0,id,1000);
  game.advance(1);
  assert.equal(firm.fair,firm.base);
  assert.ok(game.trade(0,id,false,5).ok);
  assert.ok(game.players[0].cash<=500);
}
const idle=fresh();
idle.advance(24*180);
assert.equal(idle.projectEvents.length,0);
function run(strategy) {
  let buy=0,paid=0,skin=0,investors=0,fees=0,net=0,worst=0,best=0;
  let opens=0,closes=0,variety=0,original=0,tuned=0,extra=0,days=0,projectDays=0;
  const first=[],names=new Set();
  for(const trace of traces) {
    const game=fresh(), seen=new Set();
    const wallets=game.players.map(p=>{p.cash=0;return {income:0,spent:0,last:-100,buys:0};});
    let changed;
    for(let h=0;h<trace.length;h++) {
      const [income,people]=trace[h];
      const day=Math.floor(h/24)+1;
      if(h%24===0)changed=[new Set(),new Set(),new Set()];
      const prev=new Map(game.companies.map(c=>[c.id,[c.fair,E.value(c.base,c.day,c.week)]]));
      game.players.forEach((p,i)=>{
        const wallet=wallets[i];
        p.cash+=income[i];wallet.income+=income[i];paid+=income[i];
        for(const [id,u] of Object.entries(people[i]))game.workUnits(i,id,u);
        if(h%24===12&&income[i]>=10&&p.cash>=100&&day-wallet.last>=14) {
          if(!wallet.spent)first.push(day);
          p.cash-=100;wallet.spent+=100;skin+=100;wallet.last=day;
        }
        if(!wallet.spent||!Object.keys(people[i]).length)return;
        for(const c of game.companies.filter(c=>c.project)) {
          const pos=game.position(i,c.id);
          const follow=strategy==='follow';
          if(follow && pos.available && (c.closesAt!==null||h%24===13)) {
            const sale=game.trade(i,c.id,false,pos.available);
            if(sale.ok)fees+=sale.fee;
          } else if(strategy!=='none' && c.closesAt===null && h%24===12 && pos.shares<3 && p.cash>=150) {
            const receipt=game.trade(i,c.id,true,1);
            if(receipt.ok){buy++;wallet.buys++;}
          }
        }
        assert.ok(p.cash>=0);
      });
      game.advance(1);
      assert.ok(game.companies.length+Number(!!game.preview)<=12);
      for(const c of game.companies) {
        const p=prev.get(c.id);if(!p)continue;
        if(!c.project&&E.value(c.base,c.day,c.week)!==p[1])changed[0].add(c.id);
        if(c.fair!==p[0])changed[c.project?2:1].add(c.id);
        if(c.project) {
          assert.equal(c.budget,0);
          if(c.closesAt!==null)assert.equal(game.quote(0,c.id,true,1).ok,false);
          assert.equal(c.supply,wallets.reduce((s,_,i)=>s+game.position(i,c.id).shares,0));
        }
      }
      if(h%24===23){
        days++; original+=changed[0].size;tuned+=changed[1].size;extra+=changed[2].size;
        projectDays+=game.companies.filter(c=>c.project).length;
      }
    }
    for(const event of game.projectEvents) {
      if(event.type==='open'){opens++;seen.add(event.key);names.add(event.key);}
      if(event.type==='close'){
        closes++;fees+=event.fee;
        assert.ok(event.total+event.fee<=event.gross);
        for(const r of event.receipts)assert.equal(r.total+r.fee,r.gross);
      }
    }
    variety+=seen.size;
    game.players.forEach((p,i)=>{
      const wallet=wallets[i];investors+=Number(wallet.buys>0);
      let value=p.cash+wallet.spent-wallet.income;
      for(const c of game.companies){
        const qty=game.position(i,c.id).shares;
        if(!qty)continue;
        const gross=E.gross(c.fair,c.supply,false,qty);
        c.supply-=qty;
        value+=gross-Math.max(1,Math.round(gross*.02));
      }
      net+=value;worst=Math.min(worst,value);best=Math.max(best,value);
    });
  }
  return {strategy,buy,investors,paid,skin,median:first.sort((a,b)=>a-b)[Math.floor(first.length/2)],fees,net,worst,best,
    opens,closes,distinct:names.size,perServer:variety/traces.length,slots:projectDays/days,
    motionBefore:original/days,motionTuned:tuned/days,motionAfter:(tuned+extra)/days};
}

// One compact, deterministic daily trace shared with the JDBC integration test.
// Updating the checked-in contract is always explicit.
function fixture(trace) {
  const game=fresh(),rows=[];
  let input=[];
  for(const [income,people] of trace){
    for(const [player,work] of people.entries())for(const [id,units] of Object.entries(work)){
      game.workUnits(player,id,units);
      input.push([game.hour%24,player,id,units]);
    }
    game.advance(1);
    if(game.hour%24===0){
      const market=game.companies.map(c=>[c.project?c.key:c.id,c.day,c.week,c.fair,
        c.project&&c.closesAt!==null?'RETIRING':'ACTIVE',c.budget]);
      rows.push({input,market,notice:game.preview?.key||''});
      input=[];
    }
  }
  return '[\n'+rows.map(d=>JSON.stringify(d)).join(',\n')+'\n]\n';
}
const contract=path.join(__dirname,'../../code/src/test/resources/projects-replay.json');
const expected=fixture(traces[0]);
if(process.argv.includes('--write-fixture')){
  fs.mkdirSync(path.dirname(contract),{recursive:true});
  fs.writeFileSync(contract,expected);
}
assert.equal(fs.readFileSync(contract,'utf8').replaceAll('\r\n','\n'),expected,'daily project snapshots do not match the checked-in contract');
const result=['none','hold','follow'].map(run);
console.table(result);
assert.equal(result[0].net,0);
for(const r of result){
  assert.ok(r.motionAfter>r.motionBefore&&r.perServer>=3&&r.closes>0);
  assert.ok(r.skin>=result[0].skin*.95&&r.median===result[0].median);
  assert.ok(Math.abs(r.net)<r.paid*.1);
  if(r.strategy!=='none')assert.ok(r.investors>=80);
}
fs.writeFileSync(path.join(__dirname,'../reports/projects.json'),JSON.stringify(result,null,2)+'\n');
console.log('PROJECT_REPLAY_PASS');
