'use strict';

// node --test demo/tests/company-market.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const {create, gross, premium} = require('../assets/company-engine.js');

function success(result) {
    assert.equal(result.ok, true, result.message);
    return result;
}

function rejected(result, reason) {
    assert.equal(result.ok, false);
    assert.ok(result.message);
    if (reason) assert.match(result.message, reason);
}

function company(e, id) {
    return e.companies.find(c => c.id === id);
}

function snapshot(e) {
    return structuredClone([e.hour, e.players, e.companies, e.news]);
}

function blocked(e, player, id, buy, qty, reason) {
    const before = snapshot(e);
    rejected(e.quote(player, id, buy, qty), reason);
    rejected(e.trade(player, id, buy, qty), reason);
    assert.deepEqual(snapshot(e), before, '拒单不得改变余额、持仓、冷却、行情或买入额度');
}

function deal(e, player, id, buy, qty) {
    const p = e.players[player];
    const c = company(e, id);
    const cash = p.cash;
    const before = e.position(player, id);
    const quote = success(e.quote(player, id, buy, qty));
    const fee = buy ? 0 : Math.max(1, Math.round(quote.gross * 0.02));
    assert.equal(quote.fee, fee);
    assert.equal(quote.total, quote.gross - fee);
    success(e.trade(player, id, buy, qty));
    const after = e.position(player, id);
    assert.equal(p.cash, cash + (buy ? -quote.total : quote.total));
    assert.equal(after.remaining, before.remaining - (buy ? quote.gross : 0));
    assert.equal(after.shares, before.shares + (buy ? qty : -qty));
    if (buy) assert.equal(after.cost, before.cost + quote.total);
    if (!after.shares) assert.equal(after.cost, 0);
    assert.equal(c.supply, e.players.reduce((n, _, i) => n + e.position(i, id).shares, 0));
    assert.equal(c.price, c.fair + Math.min(8, Math.floor(c.supply / 4)));
    assert.equal(c.history.at(-1), c.price);
    return quote;
}

// 每次只用公开操作，分两个玩家逐小时投入，保证最后一个小时也已结算。
function produce(e, id, points) {
    while (points > 0) {
        for (let i = 0; i < 2 && points > 0; i++) {
            const amount = Math.min(1000, points);
            success(e.work(i, id, amount));
            points -= amount;
        }
        success(e.advance(1));
    }
}

test('开市时三名玩家各有 500 点，十家公司独立，无交易和施工时全年价格不动', () => {
    const e = create();
    assert.equal(e.hour, 0);
    assert.deepEqual(e.players.map(p => p.cash), [500, 500, 500]);
    assert.equal(e.companies.length, 10);
    assert.equal(new Set(e.companies.map(c => c.id)).size, 10);
    for (const c of e.companies) {
        for (const key of ['id', 'name', 'icon', 'sector', 'business']) assert.ok(c[key].length);
        assert.deepEqual(c.history, [c.base]);
        for (const i of e.players.keys()) {
            const h = e.position(i, c.id);
            assert.deepEqual([h.shares, h.eligible, h.cost, h.remaining], [0, 0, 0, 300]);
        }
    }
    success(e.advance(8760));
    assert.equal(e.hour, 8760);
    for (const c of e.companies) {
        assert.deepEqual([c.supply, c.day, c.week, c.budget], [0, 0, 0, 0]);
        assert.equal(c.fair, c.base);
        assert.equal(c.price, c.base);
        assert.equal(c.history.length, 169);
        assert.ok(c.history.every(price => price === c.base));
    }
    assert.deepEqual(e.players.map(p => [p.cash, p.dividends]), [[500, 0], [500, 0], [500, 0]]);
});

test('非法股数、玩家、公司、方向、时间与施工分不能改变状态或占用次数', () => {
    const e = create();
    const start = snapshot(e);
    for (const q of [0, -1, 1.5, '1', true, NaN, Infinity, Number.MAX_SAFE_INTEGER + 1]) {
        blocked(e, 0, 'red', true, q);
        rejected(e.work(0, 'red', q));
        rejected(e.advance(q));
    }
    for (const [player, id] of [[-1, 'red'], [3, 'red'], ['0', 'red'], [0, '__proto__']]) {
        blocked(e, player, id, true, 1);
        rejected(e.work(player, id, 1));
    }
    rejected(e.advance(8761));
    blocked(e, 0, 'red', 'false', 1);
    blocked(e, 0, 'red', true, 10001);
    blocked(e, 0, 'red', false, 1);
    for (let i = 0; i < 10; i++) success(e.quote(0, 'red', true, 1));
    assert.deepEqual(snapshot(e), start);
    deal(e, 0, 'red', true, 1);
});

test('逐股计价对照，跨过每个四股台阶及第八档上限后原路卖出不产生毛利', () => {
    // 三人演示账户受行业限额约束，直接校验计价函数以覆盖第 32 股以后的区间。
    for (let supply = 0; supply <= 48; supply++) {
        assert.equal(premium(supply), Math.min(8, Math.floor(supply / 4)));
        let expected = 0;
        for (let qty = 1; qty <= 48; qty++) {
            expected += 32 + Math.min(8, Math.floor((supply + qty - 1) / 4));
            assert.equal(gross(32, supply, true, qty), expected);
            assert.equal(gross(32, supply + qty, false, qty), expected);
        }
    }
});

test('同公司买卖次数分开，新增股份锁到下一小时，旧股仍可卖', () => {
    const e = create();
    deal(e, 0, 'farm', true, 3);
    blocked(e, 0, 'farm', true, 1);
    blocked(e, 0, 'farm', false, 1);
    deal(e, 1, 'farm', true, 1);
    deal(e, 0, 'book', true, 1);
    success(e.advance(1));
    deal(e, 0, 'farm', true, 2);
    blocked(e, 0, 'farm', false, 4);
    deal(e, 0, 'farm', false, 2);
    blocked(e, 0, 'farm', false, 1);
    assert.equal(e.position(0, 'farm').shares, 3);
    success(e.advance(1));
    deal(e, 0, 'farm', false, 3);
    deal(e, 0, 'farm', true, 1);
    blocked(e, 0, 'farm', false, 1);
});

test('跨档拆单买回再卖，毛额相同，静止行情下实际损失恰为手续费', () => {
    const e = create();
    const whole = success(e.quote(0, 'farm', true, 6));
    assert.equal(whole.gross, 170);
    const first = deal(e, 0, 'farm', true, 4);
    success(e.advance(1));
    const second = deal(e, 0, 'farm', true, 2);
    assert.equal(first.gross + second.gross, whole.gross);
    success(e.advance(1));
    const a = deal(e, 0, 'farm', false, 4);
    success(e.advance(1));
    const b = deal(e, 0, 'farm', false, 2);
    assert.equal(a.gross + b.gross, whole.gross);
    assert.equal(e.players[0].cash, 500 - a.fee - b.fee);
    assert.equal(e.position(0, 'farm').remaining, 130);
});

test('卖出手续费按成交毛额四舍五入，124 收 2，125 收 3，单股最低收 1', () => {
    for (const qty of [4, 5]) {
        const e = create();
        deal(e, 0, 'camp', true, qty);
        success(e.advance(1));
        const out = deal(e, 0, 'camp', false, 4);
        assert.deepEqual([out.gross, out.fee], qty === 4 ? [124, 2] : [125, 3]);
        if (qty === 5) {
            success(e.advance(1));
            assert.equal(deal(e, 0, 'camp', false, 1).fee, 1);
        }
    }
});

test('三人接力抬价，以六种顺序清仓，合计余额只减少手续费', () => {
    for (const order of [[0, 1, 2], [0, 2, 1], [1, 0, 2], [1, 2, 0], [2, 0, 1], [2, 1, 0]]) {
        const e = create();
        for (const i of [0, 1, 2]) deal(e, i, 'farm', true, 6);
        success(e.advance(1));
        let fees = 0;
        for (const i of order) fees += deal(e, i, 'farm', false, 6).fee;
        assert.equal(e.players.reduce((n, p) => n + p.cash, 0), 1500 - fees);
        assert.equal(company(e, 'farm').price, company(e, 'farm').base);
        assert.ok(e.players.every((_, i) => e.position(i, 'farm').shares === 0));
    }
});

test('跨周一仍共用滚动 24 小时 300 点额度，每笔单独到期，卖出不返还', () => {
    const e = create();
    success(e.advance(150));
    assert.equal(deal(e, 0, 'rail', true, 5).gross, 176);
    success(e.advance(17));
    deal(e, 0, 'rail', false, 5);
    assert.equal(deal(e, 0, 'camp', true, 4).gross, 124);
    assert.equal(e.position(0, 'sky').remaining, 0);
    assert.equal(e.position(1, 'sky').remaining, 300);
    success(e.advance(1));
    assert.equal(e.hour, 168);
    blocked(e, 0, 'sky', true, 1, /24/);
    success(e.advance(5));
    assert.equal(e.position(0, 'sky').remaining, 0);
    success(e.advance(1));
    assert.equal(e.position(0, 'sky').remaining, 176);
    success(e.advance(16));
    assert.equal(e.position(0, 'sky').remaining, 176);
    success(e.advance(1));
    assert.equal(e.position(0, 'sky').remaining, 300);
});

test('同行业按买后市价合并，恰好 200 可买，市值超过 200 禁买但能减仓', () => {
    const e = create();
    assert.equal(company(e, 'deep').sector, company(e, 'rare').sector);
    deal(e, 0, 'deep', true, 4); // 付 120，买后市值 124
    blocked(e, 0, 'rare', true, 3, /行业/);
    deal(e, 0, 'rare', true, 2); // 加 76 恰好达到行业上限
    success(e.advance(1));
    blocked(e, 0, 'deep', true, 1, /行业/);
    deal(e, 1, 'rare', true, 2); // 他人抬价使持仓被动超限
    assert.equal(company(e, 'rare').price, 39);
    deal(e, 0, 'rare', false, 2);
});

test('计入自己的买入冲击后行业超限，即使实际付款恰好 200 也要拒绝', () => {
    const e = create();
    // 先持有 2 股远古资源，另一个人买走 3 股深岩矿业。
    deal(e, 0, 'rare', true, 2);
    deal(e, 1, 'deep', true, 3);
    success(e.advance(1));
    deal(e, 1, 'deep', true, 1);
    // 深岩矿业新增 4 股需 124 点，成交后报价 32，合计市值 76 + 128 = 204。
    blocked(e, 0, 'deep', true, 4, /行业/);
    deal(e, 0, 'deep', true, 3);
});

test('真实投入后买入恰好 600 成功，超过 600 拒绝，减仓或市价回落后可再买入', () => {
    for (const skyWork of [10000, 18000]) {
        const e = create();
        deal(e, 0, 'sky', true, 5);
        success(e.advance(24));
        deal(e, 0, 'farm', true, 5);
        deal(e, 0, 'book', true, 4);
        // 同一段 18 小时内，三个行业分别投入 10000 或 18000、36000、24000 分。
        for (let hour = 0; hour < 18; hour++) {
            for (const i of [0, 1]) {
                if (hour < skyWork / 2000) success(e.work(i, 'sky', 1000));
                if (hour < 12) success(e.work(i, 'book', 1000));
                success(e.work(i, 'farm', 1000));
            }
            success(e.advance(1));
        }
        assert.equal(company(e, 'sky').price, skyWork === 10000 ? 40 : 42);
        assert.equal(company(e, 'farm').price, 40);
        assert.equal(company(e, 'book').price, 40);
        assert.ok(e.position(0, 'book').remaining >= 40);
        assert.ok(e.players[0].cash >= 40);
        if (skyWork === 10000) {
            deal(e, 0, 'book', true, 1);
            success(e.advance(24));
            // 旧业绩退出日窗口后先确认市价降低，不能按历史最高市值限购。
            assert.ok(company(e, 'farm').price < 40);
            deal(e, 0, 'deep', true, 1);
        } else {
            blocked(e, 0, 'book', true, 1, /600/);
            deal(e, 0, 'sky', false, 1);
            deal(e, 0, 'book', true, 1);
        }
    }
});

test('现金不足时即使行业、总持仓、滚动额度都没触顶也不能透支', () => {
    const e = create();
    deal(e, 0, 'rail', true, 5);
    deal(e, 0, 'camp', true, 4);
    success(e.advance(24));
    deal(e, 0, 'deep', true, 6);
    assert.equal(e.players[0].cash, 18);
    blocked(e, 0, 'sky', true, 1, /不足/);
});

test('施工按玩家与公司独立截断，个人每小时 1000，全服每小时 2000，次小时生效', () => {
    const e = create();
    const c = company(e, 'red');
    success(e.work(0, 'red', 750));
    success(e.work(0, 'red', Number.MAX_SAFE_INTEGER));
    rejected(e.work(0, 'red', 1));
    success(e.work(1, 'red', 999));
    success(e.work(2, 'red', 10));
    rejected(e.work(1, 'red', 1));
    success(e.work(0, 'sky', 1000));
    assert.deepEqual([c.day, c.week, c.price, c.budget], [0, 0, c.base, 0]);
    success(e.advance(1));
    assert.deepEqual([c.day, c.week, c.price, c.budget], [2000, 2000, c.base + 1, 1]);
    assert.equal(company(e, 'sky').day, 1000);
    success(e.work(0, 'red', 1000));
    success(e.advance(1));
    assert.deepEqual([c.day, c.week, c.budget], [3000, 3000, 1]);
});

test('最近 24 / 168 小时逐笔过期，周一清除分红预算但不清除滚动业绩', () => {
    const e = create();
    const c = company(e, 'red');
    produce(e, 'red', 2000);
    success(e.advance(23));
    assert.deepEqual([e.hour, c.day, c.week, c.fair], [24, 2000, 2000, c.base + 1]);
    success(e.advance(1));
    assert.deepEqual([c.day, c.week, c.fair], [0, 2000, c.base]);
    success(e.advance(142));
    assert.equal(c.budget, 1);
    produce(e, 'red', 700);
    assert.deepEqual([e.hour, c.day, c.week, c.budget], [168, 700, 2700, 0]);
    success(e.advance(1));
    assert.deepEqual([c.day, c.week], [700, 700]);
    success(e.advance(167));
    assert.deepEqual([c.day, c.week, c.price], [0, 0, c.base]);
});

test('连续高产的周业绩加成有上限，停工后价格退回初始值', () => {
    const e = create();
    const c = company(e, 'farm');
    produce(e, 'farm', 336000);
    assert.deepEqual([e.hour, c.day, c.week], [168, 48000, 336000]);
    assert.equal(c.fair, c.base + 14);
    for (let hour = 1; hour <= 168; hour++) {
        const before = c.fair;
        success(e.advance(1));
        assert.ok(c.fair <= before && c.fair >= c.base, '旧业绩到期不能抬价或跌穿基价');
        if (hour === 24) assert.deepEqual([c.day, c.week, c.fair], [0, 288000, c.base + 8]);
    }
    assert.deepEqual([c.day, c.week, c.fair], [0, 0, c.base]);
});

test('周末最后一小时计入本周，首周不分红，刚到周一买入要再等一整周', () => {
    const e = create();
    success(e.advance(167));
    deal(e, 0, 'sky', true, 1);
    produce(e, 'sky', 2000);
    assert.equal(e.hour, 168);
    assert.equal(e.players[0].dividends, 0);
    assert.equal(e.position(0, 'sky').eligible, 1);
    deal(e, 1, 'sky', true, 1);
    assert.equal(e.position(1, 'sky').eligible, 0);
    success(e.advance(167));
    const cash = e.players.map(p => p.cash);
    assert.equal(company(e, 'sky').budget, 0);
    produce(e, 'sky', 2000);
    assert.equal(e.hour, 336);
    assert.deepEqual(e.players.map(p => p.dividends), [1, 0, 0]);
    assert.deepEqual(e.players.map((p, i) => p.cash - cash[i]), [1, 0, 0]);
    produce(e, 'sky', 4000);
    success(e.advance(166));
    assert.deepEqual(e.players.map(p => p.dividends), [2, 1, 0]);
    success(e.advance(168));
    assert.deepEqual(e.players.map(p => p.dividends), [2, 1, 0]);
});

test('卖出再买不能恢复连续持股资格，未卖的旧股最多每股 1 点', () => {
    const e = create();
    deal(e, 0, 'sky', true, 4);
    deal(e, 1, 'sky', true, 2);
    success(e.advance(168));
    deal(e, 0, 'sky', false, 2);
    deal(e, 0, 'sky', true, 2);
    deal(e, 1, 'sky', false, 2);
    deal(e, 1, 'sky', true, 2);
    assert.deepEqual([0, 1].map(i => e.position(i, 'sky').eligible), [2, 0]);
    produce(e, 'sky', 24000);
    success(e.advance(156));
    assert.deepEqual(e.players.map(p => p.dividends), [2, 0, 0]);
    assert.deepEqual([0, 1].map(i => e.position(i, 'sky').eligible), [4, 2]);
});

test('每家公司每周分红最多 12 点，按连续持股比例分配，不足一整点的尾数不补发', () => {
    const e = create();
    for (const i of [0, 1, 2]) {
        deal(e, i, 'farm', true, 5);
        deal(e, i, 'sky', true, 3 - i);
    }
    success(e.advance(168));
    const before = e.players.map(p => p.cash);
    produce(e, 'farm', 26000); // 15 股平分 12 点
    produce(e, 'sky', 8000);   // 3、2、1 股按比例分 4 点，实际分出 2、1、0 点
    assert.equal(company(e, 'farm').budget, 12);
    assert.equal(company(e, 'sky').budget, 4);
    success(e.advance(151));
    assert.deepEqual(e.players.map(p => p.dividends), [6, 5, 4]);
    assert.deepEqual(e.players.map((p, i) => p.cash - before[i]), [6, 5, 4]);
    assert.equal(company(e, 'farm').budget, 0);
    assert.equal(company(e, 'sky').budget, 0);
});

test('首档、第二档与封顶按二十分之一分精确累计，不会提前跨档', () => {
    const game = create();
    const sky = game.companies.find(c => c.id === 'sky');
    const earn = (units, expected) => {
        while (units > 0) {
            const part = Math.min(units, 20000);
            success(game.workUnits(0, 'sky', part));
            success(game.advance(1));
            units -= part;
        }
        assert.equal(sky.budget, expected);
    };
    earn(19999, 0);
    earn(1, 1);
    earn(59999, 1);
    earn(1, 2);
    earn(40000, 3);
    earn(360000, 12);
    earn(20000, 12);
});

test('多人平分不足一点的预算时，尾数作废且不挪到下一周', () => {
    const game = create();
    for (let i = 0; i < 2; i++) success(game.trade(i, 'sky', true, 1));
    success(game.advance(168));
    success(game.work(0, 'sky', 1000));
    success(game.advance(168));
    assert.deepEqual(game.players.map(p => p.dividends), [0, 0, 0]);
    assert.equal(game.companies.find(c => c.id === 'sky').budget, 0);
});
