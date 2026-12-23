'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {create, gross, value} = require('../assets/company-engine.js');

const row = (key, first='mill', second='camp') => ({key, name:key, first, second, icon:''});
const market = (...catalog) => create({projects:true, catalog});
const company = (e,id) => e.companies.find(c=>c.id===id);
const active = e => e.companies.filter(c=>c.project);
function ok(result) {
    assert.equal(result.ok,true,result.message);
    return result;
}
function work(e,...ids) {
    for (const id of ids) ok(e.work(0,id,1000));
}
function start(e) {
    work(e,'mill','camp');
    ok(e.advance(48));
    return active(e)[0];
}

test('单人一小时施工 1000 分不会直接抬高两家公司的股价，分红和展示仍按实分',()=>{
    const e=create();
    work(e,'mill','camp','sky');
    ok(e.advance(1));
    for (const [id,factor] of [['mill',8],['camp',3],['sky',1]]) {
        const c=company(e,id);
        assert.deepEqual([c.day,c.week,c.budget,c.factor],[1000,1000,1,factor]);
        assert.equal(c.fair,c.base);
        assert.equal(c.priceDayUnits,20000);
    }
    ok(e.advance(48));
    assert.equal(e.companies.length,10);
    assert.equal(e.preview,null);
});

test('小时内先汇总再放大，只在低产时补足，原始量超过千分不打折，两个窗口分别到期',()=>{
    const e=market(row('workshop'));
    for (const id of ['mill','camp']) {
        ok(e.workUnits(0,id,1001));
        ok(e.workUnits(1,id,1002));
    }
    ok(e.advance(1));
    for (const id of ['mill','camp']) {
        work(e,id);
        ok(e.work(1,id,600));
    }
    ok(e.advance(1));
    for (const id of ['mill','camp']) {
        const c=company(e,id);
        const priced=2003*c.factor+32000;
        assert.deepEqual([c.priceDayUnits,c.priceWeekUnits,c.day,c.week],[priced,priced,1700,1700]);
        assert.equal(c.fair,value(c.base,Math.floor(priced/20),Math.floor(priced/20)));
    }
    ok(e.advance(23));
    for (const id of ['mill','camp']) assert.equal(company(e,id).priceDayUnits,32000);
    ok(e.advance(23));
    assert.equal(active(e)[0].week,1700);
    ok(e.advance(121));
    for (const id of ['mill','camp']) assert.equal(company(e,id).priceWeekUnits,32000);
    ok(e.advance(1));
    for (const id of ['mill','camp']) assert.equal(company(e,id).priceWeekUnits,0);
});

test('两方均须达到 1000 原始整分，预告不可下单，开盘同步最新窗口与首价',()=>{
    const e=market(row('machine'));
    ok(e.workUnits(0,'mill',19999));
    work(e,'camp');
    ok(e.advance(24));
    assert.equal(e.preview,null);
    ok(e.workUnits(0,'mill',1));
    ok(e.advance(24));
    assert.equal(e.preview.opensAt,72);
    const id=e.preview.id;
    assert.equal(e.trade(0,id,true,1).ok,false);
    ok(e.advance(20));
    for (let n=0;n<4;n++) {
        work(e,'mill','camp');
        if(n===0) ok(e.work(1,'mill',1000));
        ok(e.advance(1));
    }
    const c=company(e,id);
    const day=Math.floor(Math.sqrt(5000*4000)), week=Math.floor(Math.sqrt(6000*5000));
    assert.deepEqual([c.day,c.week,c.fair,c.price,c.budget],[day,week,value(32,day,week),c.opening,0]);
    assert.ok(c.opening>32);
    assert.deepEqual(c.history,[c.opening]);
    assert.equal(c.sector,company(e,'mill').sector);
    assert.equal(e.work(0,id,500).ok,false);
    assert.equal(e.workUnits(0,id,20).ok,false);
    ok(e.trade(0,id,true,4));
    assert.equal(e.trade(0,'mill',true,2).ok,false);
    assert.equal(e.trade(0,id,false,1).ok,false);
    ok(e.advance(1));
    ok(e.trade(0,id,false,1));
    ok(e.advance(23));
    assert.equal(c.day,0);
    assert.equal(c.history.length,25);
});

test('预告间隔 168 小时，优先高业绩再按 ASCII 键，只占两个席位',()=>{
    const e=market(row('z'),row('b','sky','deep'),row('a','camp','mill'));
    work(e,'mill','camp','sky','deep');
    ok(e.work(1,'camp',1000));
    ok(e.advance(24));
    assert.equal(e.preview.key,'a');
    ok(e.advance(140));
    work(e,'mill','camp','sky','deep');
    ok(e.work(1,'camp',1000));
    ok(e.advance(27));
    assert.equal(e.preview,null);
    ok(e.advance(1));
    assert.equal(e.preview.key,'z');
    assert.equal(active(e).length,1);
    ok(e.advance(24));
    assert.equal(active(e).length,2);
    work(e,'sky','deep');
    ok(e.advance(144));
    assert.equal(e.preview,null);
    assert.deepEqual(e.projectEvents.filter(r=>r.type==='preview').map(r=>r.hour),[24,192]);
});

test('第 11 天任一来源不足即停买，72 小时仍可卖，清算分摊全仓反向毛额后逐人扣费',()=>{
    const e=market(row('one'));
    const c=start(e);
    for (const [player,n] of [5,4,3].entries()) ok(e.trade(player,c.id,true,n));
    ok(e.advance(10*24));
    work(e,'mill');
    ok(e.advance(23));
    assert.equal(c.closesAt,null);
    ok(e.advance(1));
    assert.equal(c.closesAt,e.hour+72);
    assert.match(e.quote(0,c.id,true,1).message,/退市/);
    ok(e.trade(0,c.id,false,1));
    assert.equal(e.position(1,c.id).eligible,0);
    const cash=e.players.map(p=>p.cash);
    ok(e.advance(71));
    assert.equal(c.supply,11);
    const pool=gross(c.fair,11,false,11);
    ok(e.advance(1));
    const close=e.projectEvents.at(-1);
    assert.equal(close.type,'close');
    assert.equal(close.gross,pool);
    assert.equal(close.receipts.length,3);
    let total=0;
    for (const [i,shares] of [4,4,3].entries()) {
        const amount=Math.floor(pool*shares/11), fee=Math.max(1,Math.round(amount*.02));
        assert.deepEqual(close.receipts[i],{player:i,shares,gross:amount,fee,total:amount-fee});
        assert.equal(e.players[i].cash,cash[i]+amount-fee);
        assert.equal(e.players[i].dividends,0);
        assert.equal(e.position(i,c.id),null);
        total+=amount-fee;
    }
    assert.equal(close.total,total);
    assert.ok(close.total+close.fee<pool);
    assert.equal(e.quote(0,c.id,false,1).ok,false);
});

test('第 39 天强制停买，退市满 28 天再预告，新一期不延续上一期的仓位和报价',()=>{
    const e=market(row('one'));
    const c=start(e);
    ok(e.trade(0,c.id,true,4));
    for(let n=0;n<39;n++) {
        assert.equal(c.closesAt,null);
        work(e,'mill','camp');
        ok(e.advance(24));
    }
    assert.equal(c.closesAt,c.listedAt+42*24);
    assert.equal(e.players[0].dividends,0);
    assert.equal(c.budget,0);
    ok(e.advance(72));
    assert.equal(e.candidates()[0].status,'cooldown');
    ok(e.advance(27*24));
    work(e,'mill','camp');
    ok(e.advance(23));
    assert.equal(e.preview,null);
    ok(e.advance(1));
    assert.equal(e.preview.key,c.key);
    ok(e.advance(24));
    const next=active(e)[0];
    assert.notEqual(next.id,c.id);
    assert.equal(next.history.length,1);
    assert.equal(e.position(0,next.id).shares,0);
    assert.equal(e.position(0,c.id),null);
});

test('未上市优先于已退市，已退市按最早清算优先，较高的项目分不能插队',()=>{
    const e=market(row('a'),row('b','sky','deep'),row('c','book','farm'));
    start(e);
    ok(e.advance(6*24));
    work(e,'sky','deep');
    ok(e.advance(44*24));
    assert.deepEqual(e.projectEvents.filter(r=>r.type==='close').map(r=>r.key),['a','b']);
    const produce=()=>{
        work(e,'sky','deep','mill','camp');
        ok(e.work(1,'sky',1000));
        ok(e.work(1,'deep',1000));
    };
    produce();
    work(e,'book','farm');
    ok(e.advance(24));
    assert.equal(e.preview.key,'c');
    ok(e.advance(167));
    produce();
    ok(e.advance(1));
    assert.equal(e.preview.key,'a');
});

test('正式目录键和来源对唯一，常驻公司有效，每个项目可以独立预告并开盘',()=>{
    const {catalog}=create({projects:true});
    assert.ok(catalog.length>=40);
    assert.equal(new Set(catalog.map(c=>c.key)).size,catalog.length);
    assert.equal(new Set(catalog.map(c=>[c.first,c.second].sort().join('/'))).size,catalog.length);
    for (const row of catalog) {
        const e=create({projects:true});
        assert.notEqual(row.first,row.second);
        work(e,row.first,row.second);
        ok(e.advance(48));
        assert.equal(active(e)[0].key,row.key);
        assert.equal(active(e)[0].sector,company(e,row.first).sector);
    }
});

test('空仓退市不产生费用，无施工时整年快进和逐小时推进完全一致',()=>{
    const simulate=step=>{
        const e=market(row('quick'));
        start(e);
        for(let h=0;h<8760;h+=step) ok(e.advance(step));
        return e;
    };
    const fast=simulate(8760), slow=simulate(1);
    assert.deepEqual(fast.projectEvents,slow.projectEvents);
    assert.deepEqual(fast.players,slow.players);
    assert.deepEqual(fast.companies,slow.companies);
    assert.equal(fast.projectEvents.at(-1).fee,0);
    assert.deepEqual(fast.projectEvents.at(-1).receipts,[]);
});
