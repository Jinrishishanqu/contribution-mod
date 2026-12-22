'use strict';

// 方块交易所 Demo · 规则引擎回归测试（小服 v3）
// 运行：node --test demo/tests/engine.test.js

const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const E = require(path.join(__dirname, '..', 'assets', 'engine.js'));

const PLAYER = E.PLAYER_DEF.id;

function clone(value) {
    return JSON.parse(JSON.stringify(value));
}

function playerOrders(state) {
    return state.orders.filter(function (order) {
        return order.owner === PLAYER;
    });
}

function sum(values) {
    return values.reduce(function (total, value) {
        return total + value;
    }, 0);
}

function assertAllOrdersAreToday(state, label) {
    for (const order of state.orders) {
        assert.equal(order.type, 'market', label + '：只应存在今日收盘单');
        assert.equal(order.price, null, label + '：今日收盘单不应携带价格');
        assert.equal(order.expiresAtDay, state.day, label + '：今日单只属于当前交易日');
        assert.equal(order.createdDay, state.day, label + '：不应残留跨日委托');
    }
}

function assertNoSeasonFields(state, label) {
    assert.equal(state.version, 3, label + '：版本应为 v3');
    for (const key of ['seasonDays', 'phase', 'finalStandings']) {
        assert.equal(key in state, false, label + '：不应存在 ' + key);
    }
}

function assertAccounting(state, label) {
    for (const id of Object.keys(state.accounts)) {
        const account = state.accounts[id];
        const mine = state.orders.filter(function (order) {
            return order.owner === id;
        });
        const buyReserve = sum(mine.filter(function (order) {
            return order.side === 'buy';
        }).map(function (order) {
            return order.reserve;
        }));
        assert.equal(account.reservedCash, buyReserve, label + '：' + id + ' 买单冻结贡献值应等于委托冻结之和');
        for (const ticker of E.STOCK_ORDER) {
            const sellQty = sum(mine.filter(function (order) {
                return order.side === 'sell' && order.ticker === ticker;
            }).map(function (order) {
                return order.qty;
            }));
            assert.equal(account.reservedShares[ticker], sellQty, label + '：' + id + ' ' + ticker + ' 冻结股数应等于卖单之和');
            assert.ok(Number.isInteger(account.holdings[ticker]) && account.holdings[ticker] >= 0, label + '：持仓应为非负整数');
            assert.ok(account.reservedShares[ticker] <= account.holdings[ticker], label + '：冻结股数不应超过持仓');
            assert.ok(account.holdings[ticker] <= E.CONFIG.maxPosition, label + '：持仓不应超过单股上限');
        }
        assert.ok(Number.isInteger(account.cash) && account.cash >= 0, label + '：可用贡献值应为非负整数');
        assert.ok(Number.isInteger(account.reservedCash) && account.reservedCash >= 0, label + '：冻结贡献值应为非负整数');
        assert.ok(Number.isFinite(account.realizedPnl), label + '：已实现盈亏应为有限数');
        assert.ok(Number.isInteger(account.feesPaid) && account.feesPaid >= 0, label + '：累计手续费应为非负整数');
        const costBasis = sum(E.STOCK_ORDER.map(function (ticker) {
            return account.costBasis[ticker];
        }));
        assert.equal(
            account.cash + account.reservedCash + costBasis - account.realizedPnl,
            E.CONFIG.startingBalance,
            label + '：' + id + ' 的贡献值守恒（期初 = 可用 + 冻结 + 持仓成本 - 已实现盈亏）'
        );
        for (const ticker of E.STOCK_ORDER) {
            if (account.holdings[ticker] === 0) {
                assert.equal(account.costBasis[ticker], 0, label + '：清仓后成本应为 0');
            }
        }
    }
}

function closeAndPrepare(state) {
    const report = E.closeDay(state);
    assert.equal(report.ok, true, report.message);
    return report;
}

function forceFair(state, ticker, direction) {
    const stock = state.stocks[ticker];
    const ratio = direction === 'up' ? E.CONFIG.fairCeilRatio : E.CONFIG.fairFloorRatio;
    stock.fair = Math.round(stock.initialFair * ratio);
}

function cancelOtherOrders(state) {
    for (const order of state.orders.slice()) {
        if (order.owner === PLAYER) continue;
        assert.equal(E.cancelOrder(state, order.owner, order.id).ok, true);
    }
}

function clearAllReservationsForFixture(state) {
    for (const def of [E.PLAYER_DEF].concat(E.BOT_DEFS)) {
        const account = state.accounts[def.id];
        account.cash += account.reservedCash;
        account.reservedCash = 0;
        for (const ticker of E.STOCK_ORDER) account.reservedShares[ticker] = 0;
    }
}

function expectedStartingHeat() {
    return E.STOCK_ORDER.length * E.CONFIG.heatMean;
}

function totalHeat(state) {
    return sum(E.STOCK_ORDER.map(function (ticker) {
        return state.stocks[ticker].heat;
    }));
}

test('小服开市：5 位参与者、4 位乡邻先共建、同种子可复现', function () {
    const state = E.createGame({ seed: 3030 });
    assertNoSeasonFields(state, '初始状态');
    assert.equal(Object.keys(state.accounts).length, 5);
    assert.equal(E.BOT_DEFS.length, 4);
    assert.equal(1 + E.BOT_DEFS.length, 5);
    assert.equal(state.day, 1);
    assert.equal(state.buildActions, E.CONFIG.buildActionsPerDay);
    assert.equal(E.CONFIG.buildActionsPerDay, 3);
    assert.equal(E.CONFIG.buildHeatGain, 2);
    assert.equal(state.lastReport, null);
    assert.equal(state.accounts[PLAYER].cash, E.CONFIG.startingBalance);
    assert.equal(state.accounts[PLAYER].reservedCash, 0);
    assert.equal(E.CONFIG.currencyName, '贡献值');
    assert.equal(E.createSeason, undefined, '旧赛季工厂不应存在');

    for (const ticker of E.STOCK_ORDER) {
        const stock = state.stocks[ticker];
        assert.equal(stock.price, E.STOCK_DEFS.find(function (def) {
            return def.ticker === ticker;
        }).initialPrice);
        assert.equal(stock.history.length, 1);
        assert.equal(stock.history[0].day, 0);
        assert.equal(state.accounts[PLAYER].holdings[ticker], 0);
        assert.ok(stock.heat >= E.CONFIG.heatMean && stock.heat <= E.CONFIG.heatCap);
    }
    assert.equal(state.indexHistory.length, 1);
    assert.equal(state.indexHistory[0].day, 0);
    assert.equal(state.indexHistory[0].value, 1000);
    assert.equal(state.equityHistory.length, 1);
    assert.equal(state.equityHistory[0].day, 0);
    assert.equal(state.news.length, 2, '开市首日应生成两条快讯');
    assert.equal(state.activity[0].kind, 'start');
    assert.match(state.activity[0].detail, /不设终点/);

    assert.equal(playerOrders(state).length, 0, '开市时玩家不应有委托');
    assert.ok(state.orders.length >= 1, '开市时模拟乡邻应已开始提交今日单');
    assertAllOrdersAreToday(state, '初始状态');
    assert.equal(sum(E.STOCK_ORDER.map(function (ticker) {
        return state.stocks[ticker].heat;
    })), expectedStartingHeat() + 4 * 3 * 2, '4 位乡邻应在开市时完成全服共建，但不消耗玩家行动');
    assert.equal(state.buildActions, 3, '乡邻共建不应消耗玩家的 3 次行动');
    assertAccounting(state, '初始状态');

    const again = E.createGame({ seed: 3030 });
    assert.equal(E.serializeState(again), E.serializeState(state), '相同种子应生成完全一致的初始盘面');
    const other = E.createGame({ seed: 4040 });
    assert.notEqual(E.serializeState(other), E.serializeState(state), '不同种子应生成不同盘面');
    const restored = E.deserializeState(E.serializeState(state));
    assert.deepEqual(restored, state, 'v3 存档应可无损反序列化');
});

test('建设行动：景气 +2、每日 3 次、95 封顶、参数校验', function () {
    const state = E.createGame({ seed: 51 });
    const before = state.stocks.REDS.heat;
    const first = E.buildSector(state, 'REDS');
    assert.equal(first.ok, true);
    assert.equal(first.gained, 2);
    assert.equal(first.heat, before + 2);
    assert.equal(first.remaining, 2);
    assert.equal(state.buildActions, 2);
    assert.equal(state.stocks.REDS.heat, before + 2);
    assert.equal(E.buildSector(state, 'NOPE').code, 'BAD_TICKER');
    assert.equal(E.buildSector(null, 'REDS').code, 'NO_STATE');
    assert.equal(E.buildSector(state, 'WHEAT').ok, true);
    assert.equal(E.buildSector(state, 'BREW').ok, true);
    assert.equal(state.buildActions, 0);
    const exhausted = E.buildSector(state, 'ENCH');
    assert.equal(exhausted.ok, false);
    assert.equal(exhausted.code, 'NO_BUILD_ACTIONS');
    assert.equal(state.stocks.ENCH.heat, 50);

    const capped = E.createGame({ seed: 52 });
    capped.buildActions = 1;
    capped.stocks.ANVL.heat = 95;
    const capResult = E.buildSector(capped, 'ANVL');
    assert.equal(capResult.ok, false);
    assert.equal(capResult.code, 'HEAT_CAP');
    assert.equal(capped.buildActions, 1, '景气封顶失败不应消耗行动次数');
    capped.stocks.ANVL.heat = 94;
    const partial = E.buildSector(capped, 'ANVL');
    assert.equal(partial.ok, true);
    assert.equal(partial.gained, 1);
    assert.equal(partial.heat, 95);
});

test('下单校验与定价：只允许今日收盘单，拒绝限价/止损与非法入参', function () {
    const state = E.createGame({ seed: 77 });
    const account = state.accounts[PLAYER];
    const before = E.serializeState(state);
    const invalid = [
        [{ ticker: 'NOPE', side: 'buy', qty: 1 }, 'BAD_TICKER'],
        [{ ticker: 'REDS', side: 'hold', qty: 1 }, 'BAD_SIDE'],
        [{ ticker: 'REDS', side: 'buy', type: 'limit', qty: 1 }, 'BAD_TYPE'],
        [{ ticker: 'REDS', side: 'sell', type: 'stop', qty: 1 }, 'BAD_TYPE'],
        [{ ticker: 'REDS', side: 'buy', type: 'iceberg', qty: 1 }, 'BAD_TYPE'],
        [{ ticker: 'REDS', side: 'buy', qty: 0 }, 'BAD_QTY'],
        [{ ticker: 'REDS', side: 'buy', qty: 1.5 }, 'BAD_QTY'],
        [{ ticker: 'REDS', side: 'buy', qty: 100001 }, 'BAD_QTY'],
        [{ ticker: 'REDS', side: 'sell', qty: 1 }, 'NO_SHARES'],
        [{ ticker: 'REDS', side: 'buy', qty: 2001 }, 'POSITION_LIMIT'],
        [{ ticker: 'REDS', side: 'buy', qty: 1000 }, 'NO_CASH']
    ];
    for (const item of invalid) {
        const result = E.placeOrder(state, PLAYER, item[0]);
        assert.equal(result.ok, false, JSON.stringify(item[0]));
        assert.equal(result.code, item[1], JSON.stringify(item[0]));
    }
    assert.equal(E.placeOrder(null, PLAYER, { ticker: 'REDS', side: 'buy', qty: 1 }).code, 'NO_STATE');
    assert.equal(E.serializeState(state), before, '所有失败的下单都不应修改状态');

    assert.equal(E.feeFor(0), 0);
    assert.equal(E.feeFor(1), 1);
    assert.equal(E.feeFor(1000), 6);
    assert.equal(E.feeFor(1510), 10);
    const quote = E.computeBuyReserve(state.stocks.REDS.price, 10);
    assert.equal(quote.fillBasis, Math.floor(state.stocks.REDS.price * 1.1));
    assert.equal(quote.gross, quote.fillBasis * 10);
    assert.equal(quote.reserve, quote.gross + E.feeFor(quote.gross));
    assert.equal(E.getMaxBuyQty(state, PLAYER, 'REDS'), E.maxBuyQtyWithBudget(state, PLAYER, 'REDS', account.cash));

    const placed = E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'buy', qty: 10 });
    assert.equal(placed.ok, true);
    assert.equal(placed.order.type, 'market');
    assert.equal(placed.order.price, null);
    assert.equal(placed.order.reserve, quote.reserve);
    assert.equal(placed.order.createdDay, 1);
    assert.equal(placed.order.expiresAtDay, 1, '今日收盘单在当日收盘结算');
    assert.equal(E.getOrderConditionText(placed.order), '收盘价成交');
    assert.equal(state.accounts[PLAYER].cash, E.CONFIG.startingBalance - quote.reserve);
    assert.equal(state.accounts[PLAYER].reservedCash, quote.reserve);
    assertAccounting(state, '今日买单冻结后');
});

test('收盘成交：今日单全部按收盘价成交、买单多退少补、卖单与撤单解冻', function () {
    const state = E.createGame({ seed: 20261217 });
    const stock = state.stocks.REDS;
    const order = E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'buy', qty: 10 });
    assert.equal(order.ok, true);
    const reserve = order.order.reserve;

    const day1 = closeAndPrepare(state);
    assert.equal(day1.day, 1);
    assert.equal(day1.fills.length, 1);
    assert.equal(day1.fills[0].ticker, 'REDS');
    assert.equal(day1.fills[0].qty, 10);
    const fill1 = day1.fills[0];
    assert.equal(fill1.price, stock.price);
    assert.notEqual(stock.prevClose, stock.price, '本次用例应产生实际价格变化，才能校验成交价');
    assert.equal(fill1.fee, E.feeFor(fill1.gross));
    assert.equal(fill1.refund, reserve - fill1.total);
    assert.ok(fill1.refund >= 0, '买单按实际成交价退回多冻结的贡献值');
    assert.equal(state.day, 2, '收盘后进入下一交易日，而不是结束');
    assertNoSeasonFields(state, '第 1 日收盘后');
    assert.equal(state.buildActions, 3);
    assert.equal(state.accounts[PLAYER].holdings.REDS, 10);
    assert.equal(state.accounts[PLAYER].costBasis.REDS, fill1.total);
    assert.equal(state.accounts[PLAYER].feesPaid, fill1.fee);
    assert.equal(state.accounts[PLAYER].tradesCount, 1);
    assert.equal(state.accounts[PLAYER].reservedCash, 0);
    assert.equal(playerOrders(state).length, 0, '今日单在收盘后不应保留到下一交易日');
    assertAllOrdersAreToday(state, '第 1 日收盘后');
    assert.equal(state.equityHistory[state.equityHistory.length - 1].day, 1);
    assert.equal(state.equityHistory[state.equityHistory.length - 1].equity, day1.afterEquity);
    assert.equal(E.getEquity(state, PLAYER), day1.afterEquity);
    assert.ok(totalHeat(state) > expectedStartingHeat(), '新交易日应先由 4 位乡邻完成共建');
    assert.ok(totalHeat(state) <= E.STOCK_ORDER.length * E.CONFIG.heatCap);
    assertAccounting(state, '第 1 日收盘后');

    const sell = E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'sell', qty: 4 });
    assert.equal(sell.ok, true);
    assert.equal(sell.order.type, 'market');
    assert.equal(state.accounts[PLAYER].reservedShares.REDS, 4);
    assert.equal(E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'sell', qty: 7 }).code, 'NO_SHARES');
    assertAccounting(state, '第 2 日提交今日卖单后');

    const day2 = closeAndPrepare(state);
    assert.equal(day2.day, 2);
    assert.equal(day2.fills.length, 1);
    assert.equal(day2.fills[0].side, 'sell');
    assert.equal(day2.fills[0].qty, 4);
    assert.equal(state.day, 3);
    assert.equal(state.accounts[PLAYER].holdings.REDS, 6);
    assert.equal(state.accounts[PLAYER].reservedShares.REDS, 0);
    assert.equal(state.accounts[PLAYER].tradesCount, 2);
    assert.equal(playerOrders(state).length, 0);
    assert.match(state.activity[0].title, /卖出 红石智造 4 股/);
    assertAccounting(state, '第 2 日收盘后');

    // 第 3 日：提交后撤单应完整解冻
    const beforeBuyCancel = state.accounts[PLAYER].cash;
    const buy = E.placeOrder(state, PLAYER, { ticker: 'ANVL', side: 'buy', qty: 2 });
    const sellToCancel = E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'sell', qty: 1 });
    assert.equal(buy.ok, true);
    assert.equal(sellToCancel.ok, true);
    assert.equal(state.accounts[PLAYER].reservedCash, buy.order.reserve);
    assert.equal(state.accounts[PLAYER].reservedShares.REDS, 1);
    const cancelBuy = E.cancelOrder(state, PLAYER, buy.order.id);
    const cancelSell = E.cancelOrder(state, PLAYER, sellToCancel.order.id);
    assert.equal(cancelBuy.ok, true);
    assert.equal(cancelSell.ok, true);
    assert.equal(state.accounts[PLAYER].cash, beforeBuyCancel);
    assert.equal(state.accounts[PLAYER].reservedCash, 0);
    assert.equal(state.accounts[PLAYER].reservedShares.REDS, 0);
    assert.equal(playerOrders(state).length, 0);
    assert.equal(E.cancelOrder(state, PLAYER, buy.order.id).code, 'ORDER_NOT_FOUND');
    assertAccounting(state, '第 3 日撤单后');
});

test('模拟乡邻与系统商会：共建不抢玩家行动，单人也能连续成交', function () {
    const state = E.createGame({ seed: 777 });
    assert.equal(E.BOT_DEFS.some(function (bot) {
        return bot.style === 'balanced' || bot.style === 'index' || bot.style === 'wild';
    }), false, '不应保留凑人数的旧 Bot 风格');
    assert.equal(E.getStandings(state).length, 5);
    assert.equal(playerOrders(state).length, 0);

    // 玩家只做一笔今日单，不依赖任何其他真人玩家，也能被系统商会照单成交
    const before = state.accounts[PLAYER].cash;
    const placed = E.placeOrder(state, PLAYER, { ticker: 'WHEAT', side: 'buy', qty: 3 });
    assert.equal(placed.ok, true);
    let fills = 0;
    let previousDay = state.day;
    for (let step = 0; step < 12; step += 1) {
        const report = closeAndPrepare(state);
        assert.equal(report.day, previousDay);
        fills += report.fills.filter(function (fill) {
            return fill.owner === PLAYER;
        }).length;
        previousDay += 1;
        assert.equal(state.day, previousDay);
        assert.equal(playerOrders(state).length, 0);
        assertAllOrdersAreToday(state, '第 ' + report.day + ' 日收盘后');
        assert.ok(totalHeat(state) > expectedStartingHeat(), '每个新交易日乡邻应重新投入 3 次共建');
        assert.ok(totalHeat(state) <= E.STOCK_ORDER.length * E.CONFIG.heatCap);
        assert.equal(state.buildActions, 3);
        assertAccounting(state, '第 ' + report.day + ' 日收盘后');
    }
    assert.equal(fills, 1, '玩家的今日单应恰好在当日收盘成交一次');
    assert.ok(state.accounts[PLAYER].tradesCount >= 1);
    assert.ok(state.accounts[PLAYER].cash !== before);

    // 模拟乡邻也参与交易和共建，但不会产生真实账户或非今日单
    const botTradeCount = E.BOT_DEFS.reduce(function (total, def) {
        return total + state.accounts[def.id].tradesCount;
    }, 0);
    assert.ok(botTradeCount > 0, '模拟乡邻应实际参与交易');
    const standings = E.getStandings(state);
    assert.equal(standings.length, 5);
    assert.equal(standings.filter(function (row) {
        return row.isPlayer;
    }).length, 1);
    for (const row of standings) {
        assert.ok(Number.isFinite(row.equity) && row.equity > 0);
        assert.ok(Number.isFinite(row.returnPct));
        assert.equal(row.returnPct, row.equity / E.CONFIG.startingBalance - 1);
    }
    for (let i = 1; i < standings.length; i += 1) {
        const prev = standings[i - 1];
        const cur = standings[i];
        assert.ok(prev.returnPct > cur.returnPct || (prev.returnPct === cur.returnPct && prev.equity >= cur.equity),
            '排行榜应按累计收益率降序，收益率相同时按总资产降序');
    }
});

test('自动运行：每日 3 次建设、前二目标今日单，连续 60 日不越界', function () {
    const state = E.createGame({ seed: 8080 });
    const plan = E.prepareAutoDay(state);
    assert.equal(plan.ok, true);
    assert.equal(plan.builds.length, 3, '自动计划应先用完 3 次建设行动');
    assert.equal(state.buildActions, 0);
    assert.equal(plan.orders.length, 2, '首日应买入评分前二的股票');
    assert.equal(plan.top.length, 2);
    assert.deepEqual(plan.orders.map(function (order) {
        return order.ticker;
    }), plan.top);
    assert.ok(plan.orders.every(function (order) {
        return order.side === 'buy' && order.qty > 0;
    }));
    assert.equal(playerOrders(state).length, 2);
    assertAllOrdersAreToday(state, '首日自动计划后');
    assert.equal(E.prepareAutoDay(null).code, 'NO_STATE');
    assertAccounting(state, '首日自动计划后');

    for (let step = 0; step < 60; step += 1) {
        const beforeDay = state.day;
        const report = closeAndPrepare(state);
        assert.equal(report.day, beforeDay);
        assert.equal(report.afterEquity, E.getEquity(state, PLAYER));
        assert.ok(Number.isFinite(report.afterEquity) && report.afterEquity > 0);
        for (const move of report.marketMoves) {
            assert.ok(move.close >= E.CONFIG.minPrice);
            assert.ok(move.close <= E.CONFIG.maxPrice);
            assert.ok(Math.abs(move.close / move.prevPrice - 1) <= E.CONFIG.dailyLimit + 0.021,
                '单日涨跌幅应服从 ±10% 附近的价格限制（整数取整误差内）');
        }
        assert.equal(state.day, beforeDay + 1);
        assertNoSeasonFields(state, '自动循环第 ' + beforeDay + ' 日收盘后');
        assert.equal(state.buildActions, 3);
        assert.equal(playerOrders(state).length, 0);
        assertAccounting(state, '自动循环第 ' + beforeDay + ' 日收盘后');

        const nextPlan = E.prepareAutoDay(state);
        assert.equal(nextPlan.ok, true, '第 ' + state.day + ' 日自动计划失败：' + nextPlan.message);
        assert.ok(nextPlan.builds.length <= 3);
        assert.ok(nextPlan.orders.length <= 4, '最多卖出两个非目标持仓并买入两个目标持仓');
        assert.ok(nextPlan.orders.every(function (order) {
            return order.side === 'buy' || order.side === 'sell';
        }));
        if (nextPlan.orders.length > 0) {
            assert.equal(playerOrders(state).length, nextPlan.orders.length);
            assertAllOrdersAreToday(state, '自动循环第 ' + state.day + ' 日计划后');
        }
        assertAccounting(state, '自动循环第 ' + state.day + ' 日计划后');
    }
    assert.equal(state.day, 61);
    assert.ok(state.accounts[PLAYER].tradesCount > 0, '60 日自动运行应产生真实成交');
    assert.ok(state.accounts[PLAYER].feesPaid > 0);
    const standings = E.getStandings(state);
    assert.equal(standings.length, 5);
    for (let i = 1; i < standings.length; i += 1) {
        assert.ok(standings[i - 1].returnPct >= standings[i].returnPct, '排行榜应按累计收益率降序');
    }
    assert.equal(E.getHoldingsValue(state, PLAYER), sum(E.STOCK_ORDER.map(function (ticker) {
        return state.accounts[PLAYER].holdings[ticker] * state.stocks[ticker].price;
    })));
});

test('长期运行 260 个交易日：无终局、历史滚动 180 日、活动 80 条、快讯 8 条、存档可继续运行', function () {
    const state = E.createGame({ seed: 13579 });
    let midReport = null;
    for (let closed = 0; closed < 260; closed += 1) {
        const plan = E.prepareAutoDay(state);
        assert.equal(plan.ok, true, '第 ' + state.day + ' 日自动计划失败：' + plan.message);
        const report = closeAndPrepare(state);
        if (closed === 0) assert.equal(report.day, 1);
        if (closed === 199) midReport = report;
        assert.equal(state.day, closed + 2);
        assertNoSeasonFields(state, '长期第 ' + report.day + ' 日收盘后');
        assertAccounting(state, '长期第 ' + report.day + ' 日收盘后');
    }
    assert.ok(midReport, '应记录第 200 个交易日的报告');
    assert.equal(state.day, 261);
    assert.equal(state.lastReport.day, 260);
    assertNoSeasonFields(state, '连续 260 日之后');

    const limit = E.CONFIG.historyLimit;
    assert.equal(limit, 180);
    for (const ticker of E.STOCK_ORDER) {
        const history = state.stocks[ticker].history;
        assert.equal(history.length, limit, ticker + ' 历史应被截到 ' + limit + ' 条');
        assert.equal(history[0].day, 260 - limit + 1);
        assert.equal(history[history.length - 1].day, 260);
        for (let i = 1; i < history.length; i += 1) {
            assert.equal(history[i].day, history[i - 1].day + 1, ticker + ' 历史日期应连续');
        }
    }
    assert.equal(state.indexHistory.length, limit);
    assert.equal(state.indexHistory[0].day, 260 - limit + 1);
    assert.equal(state.indexHistory[state.indexHistory.length - 1].day, 260);
    assert.equal(state.equityHistory.length, limit);
    assert.equal(state.equityHistory[state.equityHistory.length - 1].equity, state.lastReport.afterEquity);
    assert.equal(state.equityHistory[state.equityHistory.length - 1].day, 260);
    assert.ok(state.activity.length <= 80);
    assert.equal(state.activity.length, 80, '活动日志应限制在最近 80 条');
    assert.ok(state.news.length <= 8);
    assert.equal(state.news.length, 8, '快讯应限制在最近 4 个交易日共 8 条');
    const newsDays = Array.from(new Set(state.news.map(function (item) {
        return item.day;
    }))).sort(function (a, b) {
        return a - b;
    });
    assert.deepEqual(newsDays, [258, 259, 260, 261], '当前应保留最近 4 天快讯');
    const finalSize = E.serializeState(state).length;
    assert.ok(finalSize < 250000, '长期存档不应无限膨胀（当前 ' + finalSize + ' 字节）');
    assert.ok(state.accounts[PLAYER].tradesCount > 100, '长期自动运行应积累大量成交');
    assert.ok(state.accounts[PLAYER].feesPaid > 0);
    assert.ok(Number.isFinite(E.getIndexValue(state)) && E.getIndexValue(state) > 0);

    const restored = E.deserializeState(E.serializeState(state));
    assert.deepEqual(restored, state, '长期存档应可无损恢复并继续运行');
    const plan = E.prepareAutoDay(restored);
    assert.equal(plan.ok, true);
    const next = closeAndPrepare(restored);
    assert.equal(next.day, 261);
    assert.equal(restored.day, 262);
    assertNoSeasonFields(restored, '恢复后继续第 261 日收盘');
    assertAccounting(restored, '恢复后继续第 261 日收盘');
});

test('存档迁移：v2 长期存档与 v1 旧赛季存档切换到小服 v3，旧挂单撤销并解冻', function () {
    // 1) v2 长期存档：含限价买单、止损卖单与旧 bot 单
    const current = E.createGame({ seed: 606 });
    const v2 = clone(current);
    v2.version = 2;
    clearAllReservationsForFixture(v2);
    v2.accounts[PLAYER].cash = E.CONFIG.startingBalance - 650 - 110;
    v2.accounts[PLAYER].holdings.REDS = 5;
    v2.accounts[PLAYER].costBasis.REDS = 650;
    v2.accounts[PLAYER].reservedCash = 110;
    v2.accounts[PLAYER].reservedShares.REDS = 3;
    v2.accounts.bot_value.cash -= 100;
    v2.accounts.bot_value.reservedCash += 100;
    v2.orders = [
        { id: 901, owner: PLAYER, side: 'buy', type: 'limit', ticker: 'REDS', qty: 2, price: 50, reserve: 110, createdDay: 1, expiresAtDay: 5 },
        { id: 902, owner: PLAYER, side: 'sell', type: 'stop', ticker: 'REDS', qty: 3, price: 30, reserve: 0, createdDay: 1, expiresAtDay: 5 },
        { id: 903, owner: 'bot_value', side: 'buy', type: 'limit', ticker: 'WHEAT', qty: 1, price: 50, reserve: 100, createdDay: 1, expiresAtDay: 5 }
    ];
    const v2Cash = v2.accounts[PLAYER].cash;
    const v2BotCash = v2.accounts.bot_value.cash;
    assert.equal(E.isGameState(v2), false, 'v2 不应通过 v3 校验');
    const migratedV2 = E.deserializeState(JSON.stringify(v2));
    assert.ok(migratedV2, 'v2 长期存档应迁移成功');
    assertNoSeasonFields(migratedV2, 'v2 迁移后');
    assert.equal(migratedV2.day, 1);
    assert.equal(migratedV2.orders.length, 0, '旧挂单应全部撤销');
    assert.equal(migratedV2.accounts[PLAYER].cash, v2Cash + 110, '玩家旧买单冻结贡献值应退回');
    assert.equal(migratedV2.accounts[PLAYER].reservedCash, 0);
    assert.equal(migratedV2.accounts[PLAYER].reservedShares.REDS, 0);
    assert.equal(migratedV2.accounts[PLAYER].holdings.REDS, 5, '旧持仓应保留');
    assert.equal(migratedV2.accounts.bot_value.cash, v2BotCash + 100, '乡邻旧买单冻结贡献值也应退回');
    assert.equal(migratedV2.activity[0].title, '切换为小服版');
    assert.equal(migratedV2.activity.some(function (entry) {
        return entry.title === '旧版挂单已结清' && /2 笔/.test(entry.detail);
    }), true, '迁移日志应记录撤销的 2 笔玩家旧挂单');
    assert.equal(E.isGameState(migratedV2), true);
    const v2Report = closeAndPrepare(migratedV2);
    assert.equal(v2Report.day, 1);
    assert.equal(migratedV2.day, 2);
    assertAccounting(migratedV2, 'v2 迁移后继续收盘');

    // 2) v1 进行中的旧赛季：保留交易日，截断超长历史与快讯，旧单撤销
    const playingLegacy = clone(current);
    clearAllReservationsForFixture(playingLegacy);
    playingLegacy.version = 1;
    playingLegacy.day = 9;
    playingLegacy.seasonDays = 14;
    playingLegacy.phase = 'playing';
    playingLegacy.finalStandings = null;
    playingLegacy.buildActions = 2;
    playingLegacy.news = Array.from({ length: 11 }, function (_, index) {
        return { id: 'old-news-' + index, day: 9 - Math.floor(index / 2), ticker: 'REDS', positive: true, headline: '旧快讯 ' + index, body: '旧正文', impact: 0.05, appliedDay: 9 };
    });
    for (const ticker of E.STOCK_ORDER) {
        const base = playingLegacy.stocks[ticker].history[0];
        playingLegacy.stocks[ticker].history = Array.from({ length: 190 }, function (_, index) {
            return Object.assign({}, base, { day: index + 1 });
        });
    }
    playingLegacy.indexHistory = Array.from({ length: 190 }, function (_, index) {
        return { day: index + 1, value: 1000 };
    });
    playingLegacy.equityHistory = Array.from({ length: 190 }, function (_, index) {
        return { day: index + 1, equity: 10000 };
    });
    playingLegacy.orders = [
        { id: 1, owner: PLAYER, side: 'buy', type: 'limit', ticker: 'ANVL', qty: 1, price: 10, reserve: 20, createdDay: 9, expiresAtDay: 13 }
    ];
    playingLegacy.accounts[PLAYER].cash -= 20;
    playingLegacy.accounts[PLAYER].reservedCash += 20;
    const playingCashBefore = playingLegacy.accounts[PLAYER].cash;
    const migratedPlaying = E.deserializeState(JSON.stringify(playingLegacy));
    assert.ok(migratedPlaying, '进行中的 v1 存档应迁移成功');
    assertNoSeasonFields(migratedPlaying, 'v1 playing 迁移后');
    assert.equal(migratedPlaying.day, 9, '进行中的旧存档应接续原交易日');
    assert.equal(migratedPlaying.buildActions, 2);
    assert.equal(migratedPlaying.accounts[PLAYER].cash, playingCashBefore + 20);
    assert.equal(migratedPlaying.orders.length, 0);
    assert.equal(migratedPlaying.activity[0].kind, 'start');
    assert.equal(migratedPlaying.activity[0].title, '转为长期经营');
    assert.match(migratedPlaying.activity[0].detail, /第 9 个交易日/);
    assert.equal(migratedPlaying.activity.some(function (entry) {
        return entry.title === '旧版挂单已结清';
    }), true);
    assert.ok(migratedPlaying.news.length <= 8, '旧快讯应裁剪到最近 8 条');
    for (const ticker of E.STOCK_ORDER) {
        const history = migratedPlaying.stocks[ticker].history;
        assert.equal(history.length, 180);
        assert.equal(history[history.length - 1].day, 190, '截断应保留最近历史');
        assert.equal(history[0].day, 11);
    }
    assert.equal(migratedPlaying.indexHistory.length, 180);
    assert.equal(migratedPlaying.equityHistory.length, 180);
    assert.equal(E.isGameState(migratedPlaying), true);
    const playingReport = closeAndPrepare(migratedPlaying);
    assert.equal(playingReport.day, 9);
    assert.equal(migratedPlaying.day, 10);
    assertNoSeasonFields(migratedPlaying, 'v1 playing 迁移后收盘');
    assertAccounting(migratedPlaying, 'v1 playing 迁移后继续收盘');

    // 3) v1 已收官的旧赛季：从下一个交易日继续
    const endedLegacy = clone(current);
    endedLegacy.version = 1;
    endedLegacy.day = 14;
    endedLegacy.seasonDays = 14;
    endedLegacy.phase = 'ended';
    endedLegacy.finalStandings = [];
    endedLegacy.buildActions = 0;
    endedLegacy.orders = [];
    for (const id of Object.keys(endedLegacy.accounts)) {
        const account = endedLegacy.accounts[id];
        account.cash += account.reservedCash;
        account.reservedCash = 0;
        for (const ticker of E.STOCK_ORDER) account.reservedShares[ticker] = 0;
    }
    const migratedEnded = E.deserializeState(JSON.stringify(endedLegacy));
    assert.ok(migratedEnded, '已收官的旧存档应迁移成功');
    assertNoSeasonFields(migratedEnded, 'v1 ended 迁移后');
    assert.equal(migratedEnded.day, 15, '已收官的旧存档应从下一交易日继续');
    assert.equal(migratedEnded.buildActions, E.CONFIG.buildActionsPerDay);
    assert.equal(migratedEnded.activity[0].kind, 'start');
    assert.equal(migratedEnded.activity[0].title, '转为长期经营');
    assert.match(migratedEnded.activity[0].detail, /第 14 日已收盘，继续第 15 个交易日/);
    const endedReport = closeAndPrepare(migratedEnded);
    assert.equal(endedReport.day, 15);
    assert.equal(migratedEnded.day, 16);
    assertAccounting(migratedEnded, 'v1 ended 迁移后继续收盘');

    // 4) 不合法存档一律拒绝
    assert.equal(E.deserializeState('{not json'), null);
    assert.equal(E.deserializeState('null'), null);
    assert.equal(E.deserializeState('{}'), null);
    const badVersion = clone(current);
    badVersion.version = 99;
    assert.equal(E.deserializeState(JSON.stringify(badVersion)), null);
    const missingStock = clone(current);
    delete missingStock.stocks.REDS;
    assert.equal(E.isGameState(missingStock), false);
    const missingAccount = clone(current);
    delete missingAccount.accounts.bot_news;
    assert.equal(E.isGameState(missingAccount), false, 'v3 存档必须包含 4 位乡邻账户');
    const badDay = clone(current);
    badDay.day = 0;
    assert.equal(E.isGameState(badDay), false);
    const legacyOrderInV3 = clone(current);
    legacyOrderInV3.orders.push({ id: 77, owner: PLAYER, side: 'buy', type: 'limit', ticker: 'REDS', qty: 1, price: 10, reserve: 11, createdDay: 1, expiresAtDay: 5 });
    assert.equal(E.isGameState(legacyOrderInV3), false, 'v3 存档不允许残留限价单');
    assert.equal(E.deserializeState(JSON.stringify(legacyOrderInV3)), null);
});

test('公允价值预览与长期指数口径：返回有限预估、快讯影响与涨跌停约束', function () {
    const state = E.createGame({ seed: 2468 });
    for (const ticker of E.STOCK_ORDER) {
        const preview = E.previewFair(state, ticker);
        assert.ok(Number.isFinite(preview.fairNext) && preview.fairNext > 0);
        assert.ok(Number.isFinite(preview.fairMove));
        assert.ok(Number.isFinite(preview.newsImpact));
        assert.ok(Math.abs(preview.newsImpact) <= E.CONFIG.maxNewsImpact + 1e-9);
        const listed = E.getFairPreview(state, ticker);
        assert.equal(listed.fairNext, preview.fairNext);
        assert.ok(Number.isFinite(listed.fairMove));
    }
    assert.equal(E.getNewsForDay(state, 1).length, 2);
    assert.equal(E.getNewsForDay(state, 99).length, 0);
    const report = closeAndPrepare(state);
    assert.equal(report.marketMoves.length, E.STOCK_ORDER.length);
    assert.equal(report.news.length, 2, '收盘报告应携带当日结算所依据的快讯');
    assert.equal(state.news.length, 4, '进入下个交易日后新增两条快讯');
    assert.ok(Number.isFinite(report.indexChangePct));
    assert.ok(Number.isFinite(E.getIndexValue(state)) && E.getIndexValue(state) > 0);
    assert.equal(state.indexHistory[state.indexHistory.length - 1].day, report.day);
    assert.ok(Number.isFinite(state.indexHistory[state.indexHistory.length - 1].value));
});

test('防守线 API：持仓前提、参数校验、三类预览、保存移除与旧存档补默认字段', function () {
    const state = E.createGame({ seed: 404 });
    const player = state.accounts[PLAYER];
    assert.deepEqual(player.guards, {});
    assert.deepEqual(player.guardCooldown, {});
    assert.deepEqual(player.offlineProtection, { enabled: true, windowDays: 20, pct: 12 });
    assert.equal(E.setGuard(state, PLAYER, 'REDS', { type: 'price', pct: 5 }).code, 'NO_HOLDING');
    assert.equal(E.setGuard(null, PLAYER, 'REDS', { type: 'price', pct: 5 }).code, 'NO_STATE');
    assert.equal(E.removeGuard(null, PLAYER, 'REDS').code, 'NO_STATE');
    assert.equal(E.removeGuard(state, 'nobody', 'REDS').code, 'NO_ACCOUNT');
    assert.equal(E.removeGuard(state, PLAYER, 'NOPE').code, 'BAD_TICKER');

    assert.equal(E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'buy', qty: 20 }).ok, true);
    assert.equal(E.closeDay(state).ok, true);
    const stock = state.stocks.REDS;
    const price = stock.price;

    assert.equal(E.previewGuard(state, 'NOPE', { type: 'price', pct: 5 }).code, 'BAD_TICKER');
    assert.equal(E.previewGuard(state, 'REDS', { type: 'trailing', pct: 5 }).code, 'BAD_GUARD_TYPE');
    for (const pct of [0, 51, 2.5, '5%', NaN]) {
        assert.equal(E.previewGuard(state, 'REDS', { type: 'price', pct: pct }).code, 'BAD_GUARD_PCT');
    }
    for (const windowDays of [4, 61, 10.5]) {
        assert.equal(E.previewGuard(state, 'REDS', { type: 'windowHigh', windowDays: windowDays, pct: 5 }).code, 'BAD_GUARD_WINDOW');
    }
    for (const startDay of [0, state.day + 1, 1.5, 'abc']) {
        assert.equal(E.previewGuard(state, 'REDS', { type: 'sinceHigh', startDay: startDay, pct: 5 }).code, 'BAD_GUARD_START');
    }
    assert.equal(E.setOfflineProtection(state, PLAYER, { enabled: true, windowDays: 4, pct: 5 }).code, 'BAD_GUARD_WINDOW');
    assert.equal(E.setOfflineProtection(state, PLAYER, { enabled: true, windowDays: 5, pct: 51 }).code, 'BAD_GUARD_PCT');
    assert.equal(E.setOfflineProtection(state, 'nobody', { enabled: true }).code, 'NO_ACCOUNT');

    const pricePreview = E.previewGuard(state, 'REDS', { type: 'price', pct: 5 });
    assert.equal(pricePreview.ok, true);
    assert.equal(pricePreview.guard.baseline, price);
    assert.equal(pricePreview.quote.base, price);
    assert.equal(pricePreview.quote.trigger, Math.round(price * 95) / 100);
    assert.equal(E.setGuard(state, PLAYER, 'REDS', { type: 'price', pct: 5 }).ok, true);
    assert.equal(E.describeGuard(player.guards.REDS), '相对设置时现价回撤 5%');
    assert.equal(E.setGuard(state, PLAYER, 'REDS', { type: 'price', pct: 0 }).code, 'BAD_GUARD_PCT');
    assert.equal(player.guards.REDS.pct, 5, '非法重设不应覆盖已有防守线');

    const windowBase = Math.max.apply(null, stock.history.slice(-5).map(function (item) {
        return item.price;
    }));
    const windowPreview = E.previewGuard(state, 'REDS', { type: 'windowHigh', windowDays: 5, pct: 8 });
    assert.equal(windowPreview.ok, true);
    assert.equal(windowPreview.quote.base, windowBase);
    assert.equal(windowPreview.quote.trigger, Math.round(windowBase * 92) / 100);
    assert.equal(E.setGuard(state, PLAYER, 'REDS', windowPreview.guard ? {
        type: 'windowHigh',
        windowDays: 5,
        pct: 8
    } : {}).ok, true);
    assert.equal(E.describeGuard(player.guards.REDS), '近 5 日高点回撤 8%');
    assert.equal(E.removeGuard(state, PLAYER, 'REDS').removed, true);
    assert.equal(E.removeGuard(state, PLAYER, 'REDS').removed, false);
    assert.equal(player.guards.REDS, undefined);

    const sinceBase = Math.max.apply(null, stock.history.filter(function (item) {
        return item.day >= 1 && item.day <= state.day;
    }).map(function (item) {
        return item.price;
    }).concat([stock.price]));
    const sincePreview = E.previewGuard(state, 'REDS', { type: 'sinceHigh', startDay: 1, pct: 10 });
    assert.equal(sincePreview.ok, true);
    assert.equal(sincePreview.quote.base, sinceBase);
    assert.equal(sincePreview.quote.trigger, Math.round(sinceBase * 90) / 100);
    assert.equal(E.setGuard(state, PLAYER, 'REDS', { type: 'sinceHigh', startDay: 1, pct: 10 }).ok, true);
    assert.equal(E.describeGuard(player.guards.REDS), '第 1 日以来史高回撤 10%');

    const offline = E.setOfflineProtection(state, PLAYER, { enabled: true, windowDays: 30, pct: 15 });
    assert.equal(offline.ok, true);
    assert.deepEqual(player.offlineProtection, { enabled: true, windowDays: 30, pct: 15 });
    assert.deepEqual(E.setOfflineProtection(state, PLAYER, { enabled: false }).protection, {
        enabled: false,
        windowDays: 30,
        pct: 15
    });

    const restored = E.deserializeState(E.serializeState(state));
    assert.ok(restored);
    assert.deepEqual(restored.accounts[PLAYER].guards, player.guards, '防守线应可随存档恢复');
    assert.deepEqual(restored.accounts[PLAYER].offlineProtection, player.offlineProtection);
    assert.equal(restored.version, 3);

    // 旧 v3 存档没有防守字段：读档时自动补齐，不丢持仓和既定设置
    const legacyV3 = clone(state);
    for (const id of Object.keys(legacyV3.accounts)) {
        delete legacyV3.accounts[id].guards;
        delete legacyV3.accounts[id].guardCooldown;
        delete legacyV3.accounts[id].offlineProtection;
    }
    assert.equal(E.isGameState(legacyV3), true);
    const upgraded = E.deserializeState(JSON.stringify(legacyV3));
    assert.ok(upgraded);
    assert.equal(upgraded.version, 3);
    assert.equal(upgraded.accounts[PLAYER].holdings.REDS, 20);
    assert.deepEqual(upgraded.accounts[PLAYER].guards, {});
    assert.deepEqual(upgraded.accounts[PLAYER].guardCooldown, {});
    assert.deepEqual(upgraded.accounts[PLAYER].offlineProtection, { enabled: true, windowDays: 20, pct: 12 });
    assertAccounting(upgraded, '旧 v3 存档补齐防守字段');
});

test('价格防守线：不触发保留；收盘触发时按收盘价卖出剩余持仓并冷静 5 日', function () {
    const state = E.createGame({ seed: 7 });
    assert.equal(E.placeOrder(state, PLAYER, { ticker: 'REDS', side: 'buy', qty: 20 }).ok, true);
    assert.equal(E.closeDay(state).ok, true);
    const account = state.accounts[PLAYER];
    const stock = state.stocks.REDS;
    const baseline = stock.price;
    assert.equal(account.holdings.REDS, 20);
    assert.equal(E.setGuard(state, PLAYER, 'REDS', { type: 'price', pct: 3 }).ok, true);

    // 先验证不触发：把防守阈值放到远低于价格的 1%，再让盘面反弹
    const keep = clone(state);
    forceFair(keep, 'REDS', 'up');
    const keepReport = E.closeDay(keep);
    assert.equal(keepReport.guardFills.length, 0);
    assert.equal(keep.accounts[PLAYER].holdings.REDS, 20);
    assert.ok(keep.accounts[PLAYER].guards.REDS, '未触发时应有防守线保留');
    assertAccounting(keep, '价格防守未触发');

    const cashBefore = account.cash;
    const pnlBefore = account.realizedPnl;
    const tradesBefore = account.tradesCount;
    const feesBefore = account.feesPaid;
    forceFair(state, 'REDS', 'down');
    const report = E.closeDay(state);
    const close = stock.price;
    assert.ok(close < baseline);
    assert.equal(report.fills.length, 0, '今日单集合不应混入防守卖出');
    assert.equal(report.guardFills.length, 1);
    const fill = report.guardFills[0];
    assert.equal(fill.type, 'guard');
    assert.equal(fill.side, 'sell');
    assert.equal(fill.qty, 20);
    assert.equal(fill.price, close, '防守卖出应按当日收盘价成交');
    assert.equal(fill.fee, E.feeFor(20 * close));
    assert.equal(fill.net, 20 * close - E.feeFor(20 * close));
    assert.equal(fill.triggerBase, baseline);
    assert.equal(fill.triggerPrice, Math.round(baseline * 97) / 100);
    assert.equal(fill.guardSource, 'custom');
    assert.equal(fill.guardRule, '相对设置时现价回撤 3%');
    assert.equal(account.holdings.REDS, 0);
    assert.equal(account.reservedShares.REDS, 0);
    assert.equal(account.cash, cashBefore + fill.net);
    assert.equal(account.realizedPnl, pnlBefore + fill.pnl);
    assert.equal(account.tradesCount, tradesBefore + 1);
    assert.equal(account.feesPaid, feesBefore + fill.fee);
    assert.equal(account.guards.REDS, undefined, '触发后应移除防守线');
    assert.equal(report.afterEquity, E.getEquity(state, PLAYER));
    assert.equal(state.day, 3);
    assert.equal(E.getGuardCooldownUntil(state, PLAYER, 'REDS'), 7, '触发日 2 + 5 个交易日');
    assert.equal(E.getGuardCooldownUntil(state, 'bot_value', 'REDS'), null);

    const activity = state.activity[0];
    assert.equal(activity.kind, 'guard');
    assert.equal(activity.title, '防守卖出 红石智造 20 股');
    assert.match(activity.detail, /个股防守线/);
    assert.match(activity.detail, /相对设置时现价回撤 3%/);
    assert.equal(activity.amount, fill.net);
    assert.equal(activity.pnl, fill.pnl);
    assertAccounting(state, '价格防守触发后');

    const nextPlan = E.prepareAutoDay(state);
    assert.equal(nextPlan.ok, true);
    assert.equal(nextPlan.top.indexOf('REDS'), -1, '冷静期内自动计划不应买入刚触发防守的股票');
    assert.equal(nextPlan.builds.some(function (item) {
        return item.ticker === 'REDS';
    }), false, '冷静期内自动建设不应投给刚触发防守的股票');
    assert.equal(nextPlan.orders.some(function (order) {
        return order.ticker === 'REDS';
    }), false);
    assertAccounting(state, '冷却期首日自动计划后');

    while (state.day <= 7) {
        const plan = E.prepareAutoDay(state);
        assert.equal(plan.ok, true);
        assert.equal(plan.top.indexOf('REDS'), -1, '第 ' + state.day + ' 日仍在冷静期');
        const closed = E.closeDay(state, { offline: true });
        assert.equal(closed.ok, true);
        assert.equal(E.getGuardCooldownUntil(state, PLAYER, 'REDS'), state.day <= 7 ? 7 : null);
        assertAccounting(state, '冷却期第 ' + state.day + ' 日');
    }
    assert.equal(state.day, 8);
    assert.equal(E.getGuardCooldownUntil(state, PLAYER, 'REDS'), null, '第 7 日收盘后冷静期结束');
});

test('窗口高点与起点史高防守线：sinceHigh 随收盘更新峰值，两类规则均可在收盘触发', function () {
    // 1) 近 N 日高点：把最近 5 条历史改成已知序列，验证历史高点口径与未触发保留
    const windowState = E.createGame({ seed: 111 });
    assert.equal(E.placeOrder(windowState, PLAYER, { ticker: 'REDS', side: 'buy', qty: 20 }).ok, true);
    assert.equal(E.closeDay(windowState).ok, true);
    while (windowState.day <= 6) assert.equal(E.closeDay(windowState).ok, true);
    const windowStock = windowState.stocks.REDS;
    const tail = [128, 132, 126, 129, 120];
    const history = windowStock.history;
    assert.ok(history.length >= 5);
    cancelOtherOrders(windowState);
    for (let i = 0; i < 5; i += 1) history[history.length - 5 + i].price = tail[i];
    windowStock.price = 120;
    forceFair(windowState, 'REDS', 'up');
    const windowPreview = E.previewGuard(windowState, 'REDS', { type: 'windowHigh', windowDays: 5, pct: 10 });
    assert.equal(windowPreview.ok, true);
    assert.equal(windowPreview.quote.base, 132);
    assert.equal(windowPreview.quote.trigger, 118.8);
    assert.equal(E.setGuard(windowState, PLAYER, 'REDS', { type: 'windowHigh', windowDays: 5, pct: 10 }).ok, true);
    const rally = E.closeDay(windowState);
    assert.equal(rally.guardFills.length, 0, '反弹未触及 132 × 90% 的防守线');
    assert.equal(windowState.accounts[PLAYER].holdings.REDS, 20);
    assert.ok(windowState.accounts[PLAYER].guards.REDS);
    assert.ok(E.getGuardQuote(windowState, 'REDS', windowState.accounts[PLAYER].guards.REDS).base >= 132);
    assertAccounting(windowState, '窗口高点防守未触发');

    // 2) 指定起点以来史高：反弹创出收盘新高时峰值自动抬高，随后下跌 3% 触发
    const sinceState = E.createGame({ seed: 222 });
    assert.equal(E.placeOrder(sinceState, PLAYER, { ticker: 'REDS', side: 'buy', qty: 20 }).ok, true);
    assert.equal(E.closeDay(sinceState).ok, true);
    const sinceStock = sinceState.stocks.REDS;
    cancelOtherOrders(sinceState);
    sinceStock.price = 150;
    forceFair(sinceState, 'REDS', 'up');
    const sincePreview = E.previewGuard(sinceState, 'REDS', { type: 'sinceHigh', startDay: 1, pct: 3 });
    assert.equal(sincePreview.ok, true);
    assert.equal(sincePreview.quote.base, 150, '起点第 1 日以来，今日现价 150 刷新了史高');
    assert.equal(sincePreview.quote.trigger, 145.5);
    assert.equal(E.setGuard(sinceState, PLAYER, 'REDS', { type: 'sinceHigh', startDay: 1, pct: 3 }).ok, true);
    const rallyReport = E.closeDay(sinceState, { offline: true });
    const peak = sinceStock.price;
    assert.equal(rallyReport.guardFills.length, 0);
    assert.ok(peak > 150);
    assert.equal(sinceState.accounts[PLAYER].guards.REDS.peak, peak, '历史高点应更新为今日收盘新高');
    assert.equal(E.getGuardQuote(sinceState, 'REDS', sinceState.accounts[PLAYER].guards.REDS).base, peak);

    forceFair(sinceState, 'REDS', 'down');
    const crashReport = E.closeDay(sinceState, { offline: true });
    assert.equal(crashReport.guardFills.length, 1);
    const crashFill = crashReport.guardFills[0];
    assert.equal(crashFill.guardSource, 'custom');
    assert.equal(crashFill.triggerBase, peak);
    assert.equal(crashFill.triggerPrice, Math.round(peak * 97) / 100);
    assert.equal(crashFill.price, sinceStock.price);
    assert.match(crashFill.guardRule, /第 1 日以来史高回撤 3%/);
    assert.equal(sinceState.accounts[PLAYER].holdings.REDS, 0);
    assert.equal(sinceState.accounts[PLAYER].guards.REDS, undefined);
    assert.ok(E.getGuardCooldownUntil(sinceState, PLAYER, 'REDS') !== null);
    assertAccounting(sinceState, '起点史高防守触发后');
});

test('离线默认保护：手动收盘不触发，托管收盘对未自定义持仓生效；自定义防守优先', function () {
    // 1) 启用离线保护，但手动在线收盘不套用；只有 offline: true 才触发
    const offlineState = E.createGame({ seed: 303 });
    assert.equal(E.placeOrder(offlineState, PLAYER, { ticker: 'REDS', side: 'buy', qty: 20 }).ok, true);
    assert.equal(E.closeDay(offlineState).ok, true);
    const offlineAccount = offlineState.accounts[PLAYER];
    const offlineStock = offlineState.stocks.REDS;
    assert.equal(E.setOfflineProtection(offlineState, PLAYER, { enabled: true, windowDays: 5, pct: 5 }).ok, true);
    offlineStock.history.forEach(function (item) {
        item.price = 200;
    });
    offlineStock.price = 100;
    forceFair(offlineState, 'REDS', 'down');
    const manual = E.closeDay(offlineState);
    assert.equal(manual.guardFills.length, 0, '玩家在线手动收盘不应被套用离线默认保护');
    assert.equal(offlineAccount.holdings.REDS, 20);
    assert.equal(offlineAccount.offlineProtection.enabled, true);
    assert.equal(offlineState.activity.some(function (entry) {
        return entry.kind === 'guard';
    }), false);
    assertAccounting(offlineState, '手动收盘未套用离线保护');

    forceFair(offlineState, 'REDS', 'down');
    const managed = E.closeDay(offlineState, { offline: true });
    assert.equal(managed.guardFills.length, 1, '托管收盘时离线默认保护应触发');
    const offlineFill = managed.guardFills[0];
    assert.equal(offlineFill.guardSource, 'offline');
    assert.equal(offlineFill.qty, 20);
    assert.equal(offlineFill.price, offlineStock.price);
    assert.equal(offlineFill.triggerBase, 200);
    assert.equal(offlineFill.guardRule, '近 5 日高点回撤 5%');
    assert.equal(offlineAccount.holdings.REDS, 0);
    assert.equal(offlineAccount.guards.REDS, undefined);
    assert.equal(E.getGuardCooldownUntil(offlineState, PLAYER, 'REDS'), 8);
    assert.match(offlineState.activity[0].detail, /离线自动防守/);
    assert.match(offlineState.activity[0].detail, /近 5 日高点回撤 5%/);
    assert.equal(offlineState.activity[0].amount, offlineFill.net);
    assertAccounting(offlineState, '离线默认保护触发后');

    // 2) 自定义防守线优先：离线规则本会触发，但自定义 40% 尚未到时不出售
    const customState = E.createGame({ seed: 303 });
    assert.equal(E.placeOrder(customState, PLAYER, { ticker: 'REDS', side: 'buy', qty: 20 }).ok, true);
    assert.equal(E.closeDay(customState).ok, true);
    assert.equal(E.setOfflineProtection(customState, PLAYER, { enabled: true, windowDays: 5, pct: 5 }).ok, true);
    const customAccount = customState.accounts[PLAYER];
    const customStock = customState.stocks.REDS;
    const customBase = customStock.price;
    customStock.history.forEach(function (item) {
        item.price = 200;
    });
    assert.equal(E.setGuard(customState, PLAYER, 'REDS', { type: 'price', pct: 40 }).ok, true);
    forceFair(customState, 'REDS', 'down');
    const held = E.closeDay(customState, { offline: true });
    assert.equal(held.guardFills.length, 0, '自定义阈值未到时不应改用更紧的离线默认规则');
    assert.equal(customAccount.holdings.REDS, 20);
    assert.equal(customAccount.guards.REDS.pct, 40);

    customStock.price = Math.floor(customBase * 0.5);
    forceFair(customState, 'REDS', 'down');
    const customClose = E.closeDay(customState, { offline: true });
    assert.equal(customClose.guardFills.length, 1);
    const customFill = customClose.guardFills[0];
    assert.equal(customFill.guardSource, 'custom');
    assert.equal(customFill.triggerBase, customBase);
    assert.equal(customFill.guardRule, '相对设置时现价回撤 40%');
    assert.equal(customAccount.holdings.REDS, 0);
    assert.equal(customAccount.guards.REDS, undefined);
    assert.match(customState.activity[0].detail, /个股防守线/);
    assertAccounting(customState, '自定义防守优先触发后');
});
