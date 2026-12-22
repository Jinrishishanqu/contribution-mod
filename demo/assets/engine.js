/*
 * 方块交易所 · 纯规则引擎
 * 浏览器与 Node.js 共用；不依赖 DOM、网络或本地存储。
 */
(function (root, factory) {
    if (typeof module === 'object' && module.exports) {
        module.exports = factory();
    } else {
        root.BlockExchange = factory();
    }
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
    'use strict';

    const CONFIG = Object.freeze({
        version: 3,
        seed: 20261217,
        currencyName: '贡献值',
        startingBalance: 10000,
        dailyLimit: 0.10,
        feeRate: 0.006,
        buildActionsPerDay: 3,
        buildHeatGain: 2,
        heatMean: 50,
        heatDecay: 0.5,
        heatNoiseSd: 7,
        heatBaseMin: 20,
        heatBaseMax: 82,
        heatCap: 95,
        fairDrift: 0.002,
        heatImpactBase: 0.022,
        gapWeight: 0.46,
        fairMoveWeight: 0.58,
        maxNewsImpact: 0.12,
        fairFloorRatio: 0.3,
        fairCeilRatio: 3.2,
        minPrice: 5,
        maxPrice: 100000,
        maxPosition: 2000,
        historyLimit: 180,
        guardMinPct: 1,
        guardMaxPct: 50,
        guardMinWindow: 5,
        guardMaxWindow: 60,
        guardCooldownDays: 5,
        guardDefaultWindow: 20,
        guardDefaultPct: 12
    });

    const STOCK_DEFS = Object.freeze([
        {
            ticker: 'ANVL',
            name: '铁砧重工',
            sector: '矿业',
            glyph: '砧',
            color: '#d9a66c',
            initialPrice: 108,
            beta: 1.0,
            vol: 0.024,
            desc: '熔炉不停，订单不断。重工业是服务器的骨架。'
        },
        {
            ticker: 'WHEAT',
            name: '麦浪农庄',
            sector: '农业',
            glyph: '麦',
            color: '#b3d36b',
            initialPrice: 72,
            beta: 0.8,
            vol: 0.019,
            desc: '小麦、胡萝卜和蜜蜂，养活整座主城。'
        },
        {
            ticker: 'REDS',
            name: '红石智造',
            sector: '科技',
            glyph: '红',
            color: '#ff786b',
            initialPrice: 138,
            beta: 1.25,
            vol: 0.032,
            desc: '从比较器到自动农场，科技改变生产效率。'
        },
        {
            ticker: 'BREW',
            name: '深岩酒馆',
            sector: '酿造',
            glyph: '酿',
            color: '#c08cff',
            initialPrice: 92,
            beta: 0.9,
            vol: 0.022,
            desc: '药水、蜂蜜与下界疣，冒险者的补给站。'
        },
        {
            ticker: 'HOPS',
            name: '漏斗物流',
            sector: '流通',
            glyph: '漏',
            color: '#f0c15a',
            initialPrice: 114,
            beta: 1.0,
            vol: 0.025,
            desc: '箱子、矿车与漏斗，把货物送到每个角落。'
        },
        {
            ticker: 'ENCH',
            name: '附魔书坊',
            sector: '文教',
            glyph: '书',
            color: '#65d8d0',
            initialPrice: 126,
            beta: 1.15,
            vol: 0.029,
            desc: '书与青金石，出售每一次变强的机会。'
        }
    ]);

    const STOCK_ORDER = Object.freeze(STOCK_DEFS.map(function (s) {
        return s.ticker;
    }));

    const NEWS_MAGNITUDES = Object.freeze([0.045, 0.055, 0.065, 0.075]);

    const NEWS_TEMPLATES = Object.freeze({
        ANVL: {
            positive: [
                { headline: '深板岩矿脉贯通', body: '主矿道挖到一片富铁矿，铁砧工坊排单到下个游戏日。' },
                { headline: '全服铁砧更新', body: '新一批锻造台投入使用，工具订单量明显上升。' }
            ],
            negative: [
                { headline: '熔炉检修停摆', body: '高炉烟道需要重砌，铁砧重工临时减产。' },
                { headline: '矿车罢工', body: '矿工抱怨深板岩太硬，原矿到货量下降。' }
            ]
        },
        WHEAT: {
            positive: [
                { headline: '丰收节开镰', body: '金色麦田连成海，粮仓库存创下本季新高。' },
                { headline: '蜂箱扩产', body: '新蜂箱群落户，蜂蜜与作物授粉双丰收。' }
            ],
            negative: [
                { headline: '连夜暴雨', body: '农田积水，小麦和胡萝卜的收成被泡了汤。' },
                { headline: '贪吃羊群', body: '羊群冲进菜地，农庄不得不加派围栏。' }
            ]
        },
        REDS: {
            positive: [
                { headline: '自动农场大单', body: '主城订购整套红石收割机，红石元件供不应求。' },
                { headline: '红石灯节', body: '全服点亮红石灯，比较器与中继器销量大增。' }
            ],
            negative: [
                { headline: '红石粉尘受潮', body: '地底仓库进水，一批红石元件只能报废。' },
                { headline: '高频电路跳闸', body: '测试中的红石机器烧毁，自动农场交付延期。' }
            ]
        },
        BREW: {
            positive: [
                { headline: '下界远征补给', body: '远征队整装待发，治疗药水与金苹果被扫货。' },
                { headline: '酿造配方改良', body: '新配方让药水更耐放，酒馆订单排起长队。' }
            ],
            negative: [
                { headline: '发酵桶串味', body: '一批药水混入奇怪蘑菇，只能整桶倒掉。' },
                { headline: '苦力怕炸了仓库', body: '酒馆后墙被炸开，珍贵材料损失不小。' }
            ]
        },
        HOPS: {
            positive: [
                { headline: '矿车干线开通', body: '冰道与矿车直连主城，漏斗物流单量走高。' },
                { headline: '跨服货运节', body: '各地特产集中调运，箱子与漏斗需求飙升。' }
            ],
            negative: [
                { headline: '漏斗卡住绿宝石', body: '分拣线被杂物堵住，一批货物延误交付。' },
                { headline: '箱子整理事故', body: '分类系统抽风，库存盘点被迫停了一天。' }
            ]
        },
        ENCH: {
            positive: [
                { headline: '附魔台灯火通明', body: '大批玩家涌来附魔，书与青金石一度缺货。' },
                { headline: '图书馆扩建', body: '主城图书馆开放新馆，附魔书订单持续增长。' }
            ],
            negative: [
                { headline: '附魔书受潮', body: '雨季湿气太重，一批附魔书字迹模糊。' },
                { headline: '经验修补断货', body: '书商排队进货，书坊只能暂停接单。' }
            ]
        }
    });

    const PLAYER_DEF = Object.freeze({
        id: 'you',
        name: '你',
        style: 'player',
        styleName: '建设者',
        glyph: '你',
        color: '#f3cc66',
        isPlayer: true
    });

    const BOT_DEFS = Object.freeze([
        { id: 'bot_value', name: '阿砾', style: 'value', styleName: '价值派', glyph: '砾', color: '#e0a86e' },
        { id: 'bot_news', name: '小麦面包', style: 'news', styleName: '消息派', glyph: '麦', color: '#b7d36a' },
        { id: 'bot_momentum', name: '红石工坊主', style: 'momentum', styleName: '趋势派', glyph: '红', color: '#ff8071' },
        { id: 'bot_contrarian', name: '苦力怕不苦', style: 'contrarian', styleName: '逆向派', glyph: '苦', color: '#7ad893' }
    ]);

    // 小服样本：玩家 + 4 位模拟乡邻，共 5 位参与者；乡邻只陪玩和共建，不提供流动性。
    const ACCOUNT_DEFS = Object.freeze([PLAYER_DEF].concat(BOT_DEFS));

    /* ---------- 小工具与随机数 ---------- */

    function clamp(value, min, max) {
        return Math.max(min, Math.min(max, value));
    }

    function roundTo(value, digits) {
        const factor = Math.pow(10, digits);
        return Math.round(value * factor) / factor;
    }

    function nextRandom(state) {
        state.rngState = (state.rngState + 0x6D2B79F5) >>> 0;
        let t = state.rngState;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    }

    function randInt(state, min, max) {
        return min + Math.floor(nextRandom(state) * (max - min + 1));
    }

    function randNormal(state) {
        let sum = 0;
        for (let i = 0; i < 12; i += 1) sum += nextRandom(state);
        return sum - 6;
    }

    function emptyTickerMap(fill) {
        const map = {};
        for (const ticker of STOCK_ORDER) map[ticker] = fill;
        return map;
    }

    function fail(code, message) {
        return { ok: false, code: code, message: message };
    }

    function feeFor(gross) {
        return gross > 0 ? Math.ceil((gross * 6) / 1000) : 0;
    }

    function logActivity(state, entry) {
        const item = Object.assign({ id: 'act-' + state.nextActivityId }, entry);
        state.nextActivityId += 1;
        state.activity.unshift(item);
        if (state.activity.length > 80) state.activity.length = 80;
    }

    function validGuardPct(value) {
        return Number.isInteger(value) && value >= CONFIG.guardMinPct && value <= CONFIG.guardMaxPct;
    }

    function validGuardWindow(value) {
        return Number.isInteger(value) && value >= CONFIG.guardMinWindow && value <= CONFIG.guardMaxWindow;
    }

function createOfflineProtection() {
    return {
        enabled: true,
        windowDays: CONFIG.guardDefaultWindow,
        pct: CONFIG.guardDefaultPct
    };
}

    /* ---------- 初始化 ---------- */

    function createAccount(def) {
        return {
            id: def.id,
            name: def.name,
            style: def.style,
            styleName: def.styleName,
            glyph: def.glyph,
            color: def.color,
            isPlayer: !!def.isPlayer,
            cash: CONFIG.startingBalance,
            reservedCash: 0,
            holdings: emptyTickerMap(0),
            reservedShares: emptyTickerMap(0),
            costBasis: emptyTickerMap(0),
            realizedPnl: 0,
            feesPaid: 0,
            tradesCount: 0,
            wins: 0,
            bestTrade: null,
            worstTrade: null,
            guards: {},
            guardCooldown: {},
            offlineProtection: createOfflineProtection()
        };
    }

    function createGame(options) {
        const opts = options || {};
        const rawSeed = Number.isFinite(opts.seed) ? Math.floor(opts.seed) : CONFIG.seed;
        const seed = (rawSeed >>> 0) || 1;
        const state = {
            version: CONFIG.version,
            seed: seed,
            rngState: seed,
            day: 1,
            accounts: {},
            orders: [],
            nextOrderId: 1,
            nextActivityId: 1,
            stocks: {},
            news: [],
            recentNewsKeys: [],
            buildActions: CONFIG.buildActionsPerDay,
            indexHistory: [{ day: 0, value: 1000 }],
            equityHistory: [{ day: 0, equity: CONFIG.startingBalance }],
            activity: [],
            lastReport: null
        };

        state.accounts[PLAYER_DEF.id] = createAccount(PLAYER_DEF);
        for (const def of BOT_DEFS) state.accounts[def.id] = createAccount(def);

        for (const def of STOCK_DEFS) {
            state.stocks[def.ticker] = {
                ticker: def.ticker,
                name: def.name,
                sector: def.sector,
                glyph: def.glyph,
                color: def.color,
                desc: def.desc,
                beta: def.beta,
                vol: def.vol,
                initialPrice: def.initialPrice,
                initialFair: def.initialPrice,
                price: def.initialPrice,
                prevClose: def.initialPrice,
                fair: def.initialPrice,
                heatBase: CONFIG.heatMean,
                heat: CONFIG.heatMean,
                history: [{
                    day: 0,
                    price: def.initialPrice,
                    fair: def.initialPrice,
                    heat: CONFIG.heatMean,
                    newsImpact: 0
                }]
            };
        }

        logActivity(state, {
            day: 1,
            kind: 'start',
            title: '长期经营开市',
            detail: '演示期初余额 10,000 贡献值 · 你与 4 位模拟乡邻 · 交易日持续累计，不设终点'
        });
        generateNews(state);
        runBotBuilds(state);
        prepareBotOrders(state);
        return state;
    }

    /* ---------- 快讯与合理价预估 ---------- */

    function getNewsForDay(state, day) {
        return state.news.filter(function (item) {
            return item.day === day;
        });
    }

    function newsImpactFor(state, ticker, day) {
        let sum = 0;
        for (const item of state.news) {
            if (item.day === day && item.ticker === ticker) sum += item.impact;
        }
        return sum;
    }

    function generateNews(state) {
        const day = state.day;
        const posIndex = randInt(state, 0, STOCK_ORDER.length - 1);
        let negIndex = randInt(state, 0, STOCK_ORDER.length - 2);
        if (negIndex >= posIndex) negIndex += 1;

        const specs = [
            { ticker: STOCK_ORDER[posIndex], tone: 'positive' },
            { ticker: STOCK_ORDER[negIndex], tone: 'negative' }
        ];

        for (const spec of specs) {
            const templates = NEWS_TEMPLATES[spec.ticker][spec.tone];
            let templateIndex = randInt(state, 0, templates.length - 1);
            let key = spec.ticker + '|' + spec.tone + '|' + templateIndex;
            for (let attempt = 0; attempt < templates.length; attempt += 1) {
                if (!state.recentNewsKeys.includes(key)) break;
                templateIndex = (templateIndex + 1) % templates.length;
                key = spec.ticker + '|' + spec.tone + '|' + templateIndex;
            }
            state.recentNewsKeys.push(key);
            while (state.recentNewsKeys.length > 8) state.recentNewsKeys.shift();

            const magnitude = NEWS_MAGNITUDES[randInt(state, 0, NEWS_MAGNITUDES.length - 1)];
            const impact = spec.tone === 'positive' ? magnitude : -magnitude;
            const template = templates[templateIndex];
            state.news.push({
                id: 'news-' + day + '-' + (spec.tone === 'positive' ? 'p' : 'n'),
                day: day,
                ticker: spec.ticker,
                tone: spec.tone,
                impact: impact,
                headline: template.headline,
                body: template.body
            });
        }
    }

    function previewFair(state, ticker) {
        const stock = state.stocks[ticker];
        if (!stock) throw new Error('未知股票代码: ' + ticker);
        const newsImpact = clamp(newsImpactFor(state, ticker, state.day), -CONFIG.maxNewsImpact, CONFIG.maxNewsImpact);
        const heatSignal = clamp((stock.heat - CONFIG.heatMean) / 25, -1, 1);
        const sentiment = heatSignal * CONFIG.heatImpactBase * stock.beta;
        const rawFair = stock.fair * (1 + CONFIG.fairDrift + sentiment + newsImpact);
        const fairNext = clamp(
            Math.round(rawFair),
            Math.round(stock.initialFair * CONFIG.fairFloorRatio),
            Math.round(stock.initialFair * CONFIG.fairCeilRatio)
        );
        return {
            ticker: ticker,
            day: state.day,
            heat: stock.heat,
            heatSignal: heatSignal,
            sentiment: sentiment,
            newsImpact: newsImpact,
            fairNext: fairNext,
            fairMove: stock.fair > 0 ? fairNext / stock.fair - 1 : 0
        };
    }

    function getFairPreview(state, ticker) {
        return previewFair(state, ticker);
    }

    /* ---------- 账户净值与排行 ---------- */

    function getHoldingsValue(state, ownerId) {
        const account = state.accounts[ownerId];
        if (!account) return 0;
        let value = 0;
        for (const ticker of STOCK_ORDER) {
            value += account.holdings[ticker] * state.stocks[ticker].price;
        }
        return value;
    }

    function getEquity(state, ownerId) {
        const account = state.accounts[ownerId];
        if (!account) return 0;
        return account.cash + account.reservedCash + getHoldingsValue(state, ownerId);
    }

    function getStandings(state) {
        const list = ACCOUNT_DEFS.map(function (def) {
            const id = def.id;
            const account = state.accounts[id];
            if (!account) return null;
            const equity = getEquity(state, id);
            return {
                id: account.id,
                name: account.name,
                glyph: account.glyph,
                color: account.color,
                styleName: account.styleName,
                isPlayer: account.isPlayer,
                equity: equity,
                returnPct: equity / CONFIG.startingBalance - 1
            };
        }).filter(Boolean);
        list.sort(function (a, b) {
            if (Math.abs(b.returnPct - a.returnPct) > 1e-9) return b.returnPct - a.returnPct;
            if (b.equity !== a.equity) return b.equity - a.equity;
            return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
        });
        return list;
    }

    function getIndexValue(state) {
        let total = 0;
        for (const ticker of STOCK_ORDER) {
            const stock = state.stocks[ticker];
            total += stock.price / stock.initialPrice;
        }
        return roundTo((total / STOCK_ORDER.length) * 1000, 2);
    }

    /* ---------- 建设行动 ---------- */

    function gainHeat(stock, gain) {
        const before = stock.heat;
        stock.heat = Math.min(CONFIG.heatCap, stock.heat + gain);
        return stock.heat - before;
    }

    function buildSector(state, ticker) {
        if (!state) return fail('NO_STATE', '状态不存在，无法进行建设');
        const stock = state.stocks[ticker];
        if (!stock) return fail('BAD_TICKER', '未知的行业');
        if (state.buildActions <= 0) return fail('NO_BUILD_ACTIONS', '今日建设行动已用完');
        if (stock.heat >= CONFIG.heatCap) return fail('HEAT_CAP', '该行业今日景气已达上限');

        const gained = gainHeat(stock, CONFIG.buildHeatGain);
        state.buildActions -= 1;
        return {
            ok: true,
            ticker: ticker,
            gained: gained,
            heat: stock.heat,
            remaining: state.buildActions,
            message: '投入建设：' + stock.sector + ' 景气 +' + gained + '，今日剩余 ' + state.buildActions + ' 次'
        };
    }

    /* ---------- 订单：报价、提交、撤销 ---------- */

    function worstMarketPrice(currentPrice) {
        return Math.max(1, Math.floor(currentPrice * (1 + CONFIG.dailyLimit)));
    }

    function computeBuyReserve(currentPrice, qty) {
        const fillBasis = worstMarketPrice(currentPrice);
        const gross = fillBasis * qty;
        const fee = feeFor(gross);
        return { reserve: gross + fee, fillBasis: fillBasis, gross: gross, fee: fee };
    }

    function pendingBuyQty(state, ownerId, ticker) {
        let sum = 0;
        for (const order of state.orders) {
            if (order.owner === ownerId && order.side === 'buy' && order.ticker === ticker) sum += order.qty;
        }
        return sum;
    }

    function maxBuyQtyWithBudget(state, ownerId, ticker, budget) {
        const account = state.accounts[ownerId];
        const stock = state.stocks[ticker];
        if (!account || !stock) return 0;
        const room = CONFIG.maxPosition - account.holdings[ticker] - pendingBuyQty(state, ownerId, ticker);
        let high = Math.min(room, 100000);
        if (high <= 0) return 0;
        let low = 0;
        while (low < high) {
            const mid = Math.floor((low + high + 1) / 2);
            const quote = computeBuyReserve(stock.price, mid);
            if (quote.reserve <= budget) low = mid;
            else high = mid - 1;
        }
        return low;
    }

    function getMaxBuyQty(state, ownerId, ticker) {
        const account = state.accounts[ownerId];
        if (!account) return 0;
        return maxBuyQtyWithBudget(state, ownerId, ticker, account.cash);
    }

    function placeOrder(state, ownerId, params) {
        if (!state) return fail('NO_STATE', '状态不存在，无法提交订单');
        const account = state.accounts[ownerId];
        if (!account) return fail('NO_ACCOUNT', '账户不存在');
        const input = params || {};
        const ticker = input.ticker;
        const side = input.side;
        const qty = input.qty;
        const stock = state.stocks[ticker];

        if (!stock) return fail('BAD_TICKER', '请选择股票');
        if (side !== 'buy' && side !== 'sell') return fail('BAD_SIDE', '买卖方向无效');
        if (input.type !== undefined && input.type !== null && input.type !== 'market') {
            return fail('BAD_TYPE', '小服版只有今日收盘单，不再支持限价或止损挂单');
        }
        if (!Number.isInteger(qty) || qty < 1) return fail('BAD_QTY', '数量必须为正整数');
        if (qty > 100000) return fail('BAD_QTY', '单笔数量过大');

        let order;
        if (side === 'buy') {
            if (qty > CONFIG.maxPosition) {
                return fail('POSITION_LIMIT', '单只股票最多持有 ' + CONFIG.maxPosition + ' 股');
            }
            const pending = pendingBuyQty(state, ownerId, ticker);
            if (account.holdings[ticker] + pending + qty > CONFIG.maxPosition) {
                const room = Math.max(0, CONFIG.maxPosition - account.holdings[ticker] - pending);
                return fail('POSITION_LIMIT', '超出单股持仓上限，最多还可买入 ' + room + ' 股');
            }
            const quote = computeBuyReserve(stock.price, qty);
            if (account.cash < quote.reserve) {
                return fail('NO_CASH', '可用贡献值不足：本单需要冻结 ' + quote.reserve + ' 贡献值');
            }
            account.cash -= quote.reserve;
            account.reservedCash += quote.reserve;
            order = {
                id: state.nextOrderId,
                owner: ownerId,
                side: side,
                type: 'market',
                ticker: ticker,
                qty: qty,
                price: null,
                reserve: quote.reserve,
                createdDay: state.day,
                expiresAtDay: state.day
            };
        } else {
            const available = account.holdings[ticker] - account.reservedShares[ticker];
            if (available < qty) {
                return fail('NO_SHARES', '可卖持仓不足，当前可卖 ' + Math.max(0, available) + ' 股');
            }
            account.reservedShares[ticker] += qty;
            order = {
                id: state.nextOrderId,
                owner: ownerId,
                side: side,
                type: 'market',
                ticker: ticker,
                qty: qty,
                price: null,
                reserve: 0,
                createdDay: state.day,
                expiresAtDay: state.day
            };
        }

        state.nextOrderId += 1;
        state.orders.push(order);
        return { ok: true, order: order };
    }

    function releaseReserve(account, order) {
        if (order.side === 'buy') {
            account.reservedCash -= order.reserve;
            account.cash += order.reserve;
        } else {
            account.reservedShares[order.ticker] -= order.qty;
        }
    }

    function cancelOrder(state, ownerId, orderId) {
        if (!state) return fail('NO_STATE', '状态不存在');
        const index = state.orders.findIndex(function (order) {
            return order.id === orderId && order.owner === ownerId;
        });
        if (index < 0) return fail('ORDER_NOT_FOUND', '挂单不存在或已结束');
        const order = state.orders[index];
        state.orders.splice(index, 1);
        releaseReserve(state.accounts[ownerId], order);
        return { ok: true, order: order };
    }

    function getOrderConditionText(order) {
        return '收盘价成交';
    }

    /* ---------- 持仓防守线（独立于委托，收盘后触发） ---------- */

    const GUARD_TYPES = ['price', 'windowHigh', 'sinceHigh'];

    function earliestGuardDay(stock) {
        const history = stock && Array.isArray(stock.history) ? stock.history : [];
        if (!history.length) return 1;
        return Math.max(1, history[0].day);
    }

    function describeGuard(guard) {
        if (!guard || GUARD_TYPES.indexOf(guard.type) < 0) return '防守线';
        if (guard.type === 'price') return '相对设置时现价回撤 ' + guard.pct + '%';
        if (guard.type === 'windowHigh') return '近 ' + guard.windowDays + ' 日高点回撤 ' + guard.pct + '%';
        return '第 ' + guard.startDay + ' 日以来史高回撤 ' + guard.pct + '%';
    }

    function guardWindowHigh(stock, windowDays) {
        const history = stock.history.slice(-windowDays);
        let high = -Infinity;
        for (const item of history) {
            if (item.price > high) high = item.price;
        }
        return high;
    }

    function buildGuard(state, ticker, params) {
        const stock = state.stocks[ticker];
        if (!stock) return fail('BAD_TICKER', '请选择股票');
        const input = params || {};
        const type = input.type;
        if (GUARD_TYPES.indexOf(type) < 0) return fail('BAD_GUARD_TYPE', '请选择防守线类型');
        const pct = Number(input.pct);
        if (!validGuardPct(pct)) {
            return fail('BAD_GUARD_PCT', '回撤比例须为 ' + CONFIG.guardMinPct + '–' + CONFIG.guardMaxPct + ' 的整数');
        }

        let guard;
        if (type === 'price') {
            guard = {
                ticker: ticker,
                type: type,
                pct: pct,
                baseline: stock.price,
                createdAtDay: state.day
            };
        } else if (type === 'windowHigh') {
            const windowDays = Number(input.windowDays);
            if (!validGuardWindow(windowDays)) {
                return fail('BAD_GUARD_WINDOW', '观察窗口须为 ' + CONFIG.guardMinWindow + '–' + CONFIG.guardMaxWindow + ' 个交易日');
            }
            guard = {
                ticker: ticker,
                type: type,
                pct: pct,
                windowDays: windowDays,
                createdAtDay: state.day
            };
        } else {
            const earliest = earliestGuardDay(stock);
            const rawStart = input.startDay === undefined || input.startDay === null || input.startDay === ''
                ? earliest
                : Number(input.startDay);
            if (!Number.isInteger(rawStart) || rawStart < earliest || rawStart > state.day) {
                return fail('BAD_GUARD_START', '起点须在第 ' + earliest + '–' + state.day + ' 个交易日之间');
            }
            const closes = stock.history.filter(function (item) {
                return item.day >= rawStart && item.day <= state.day;
            }).map(function (item) {
                return item.price;
            });
            closes.push(stock.price);
            guard = {
                ticker: ticker,
                type: type,
                pct: pct,
                startDay: rawStart,
                peak: Math.max.apply(null, closes),
                createdAtDay: state.day
            };
        }
        return { ok: true, guard: guard };
    }

    function getGuardQuote(state, ticker, guard) {
        const stock = state && state.stocks ? state.stocks[ticker] : null;
        if (!stock || !guard || GUARD_TYPES.indexOf(guard.type) < 0) return null;
        let base;
        if (guard.type === 'price') base = guard.baseline;
        else if (guard.type === 'windowHigh') base = guardWindowHigh(stock, guard.windowDays);
        else base = guard.peak;
        if (!Number.isFinite(base) || base <= 0) return null;
        return {
            type: guard.type,
            pct: guard.pct,
            base: base,
            trigger: roundTo(base * (100 - guard.pct) / 100, 2),
            windowDays: guard.windowDays || null,
            startDay: guard.startDay || null
        };
    }

    function previewGuard(state, ticker, params) {
        if (!state) return fail('NO_STATE', '状态不存在');
        const built = buildGuard(state, ticker, params);
        if (!built.ok) return built;
        return { ok: true, guard: built.guard, quote: getGuardQuote(state, ticker, built.guard) };
    }

    function setGuard(state, ownerId, ticker, params) {
        if (!state) return fail('NO_STATE', '状态不存在');
        const account = state.accounts[ownerId];
        if (!account) return fail('NO_ACCOUNT', '账户不存在');
        const stock = state.stocks[ticker];
        if (!stock) return fail('BAD_TICKER', '请选择股票');
        if (account.holdings[ticker] <= 0) {
            return fail('NO_HOLDING', '请先持有该股票，再为它设置防守线');
        }
        const built = buildGuard(state, ticker, params);
        if (!built.ok) return built;
        account.guards[ticker] = built.guard;
        return { ok: true, guard: built.guard, quote: getGuardQuote(state, ticker, built.guard) };
    }

    function removeGuard(state, ownerId, ticker) {
        if (!state) return fail('NO_STATE', '状态不存在');
        const account = state.accounts[ownerId];
        if (!account) return fail('NO_ACCOUNT', '账户不存在');
        if (!state.stocks[ticker]) return fail('BAD_TICKER', '请选择股票');
        const existed = !!(account.guards && account.guards[ticker]);
        if (account.guards) delete account.guards[ticker];
        return { ok: true, removed: existed };
    }

    function setOfflineProtection(state, ownerId, params) {
        if (!state) return fail('NO_STATE', '状态不存在');
        const account = state.accounts[ownerId];
        if (!account) return fail('NO_ACCOUNT', '账户不存在');
        const current = account.offlineProtection || createOfflineProtection();
        const input = params || {};
        const enabled = input.enabled === undefined ? current.enabled : !!input.enabled;
        const windowDays = input.windowDays === undefined || input.windowDays === ''
            ? current.windowDays
            : Number(input.windowDays);
        const pct = input.pct === undefined || input.pct === ''
            ? current.pct
            : Number(input.pct);
        if (!validGuardWindow(windowDays)) {
            return fail('BAD_GUARD_WINDOW', '观察窗口须为 ' + CONFIG.guardMinWindow + '–' + CONFIG.guardMaxWindow + ' 个交易日');
        }
        if (!validGuardPct(pct)) {
            return fail('BAD_GUARD_PCT', '回撤比例须为 ' + CONFIG.guardMinPct + '–' + CONFIG.guardMaxPct + ' 的整数');
        }
        account.offlineProtection = { enabled: enabled, windowDays: windowDays, pct: pct };
        return { ok: true, protection: account.offlineProtection };
    }

    function getGuardCooldownUntil(state, ownerId, ticker) {
        const account = state && state.accounts ? state.accounts[ownerId] : null;
        if (!account || !account.guardCooldown) return null;
        const triggerDay = account.guardCooldown[ticker];
        if (!Number.isInteger(triggerDay) || triggerDay < 1) return null;
        const until = triggerDay + CONFIG.guardCooldownDays;
        return state.day <= until ? until : null;
    }

    function logGuardFill(state, fill, source, guard) {
        logActivity(state, {
            day: fill.day,
            kind: 'guard',
            ticker: fill.ticker,
            qty: fill.qty,
            price: fill.price,
            fee: fill.fee,
            side: 'sell',
            title: '防守卖出 ' + state.stocks[fill.ticker].name + ' ' + fill.qty + ' 股',
            detail: '收盘价 ' + fill.price + ' · ' +
                (source === 'offline' ? '离线自动防守' : '个股防守线') +
                '（' + describeGuard(guard) + '） · 已实现盈亏 ' +
                (fill.pnl >= 0 ? '+' : '') + fill.pnl + ' 贡献值',
            amount: fill.net,
            pnl: fill.pnl
        });
    }

    /**
     * 收盘后先成交今日委托，再检查防守规则：
     * 自定义防守线始终生效；options.offline 为 true 时，未设自定义防守的持仓才套用离线默认保护。
     * 触发后按当日收盘价卖出该股全部剩余持仓，不冻结、不占用今日委托，随后自动冷静若干交易日。
     */
    function evaluateGuardsAtClose(state, closes, day, options) {
        const offline = !!(options && options.offline);
        const triggers = [];
        for (const def of ACCOUNT_DEFS) {
            const account = state.accounts[def.id];
            if (!account) continue;
            for (const ticker of STOCK_ORDER) {
                const stock = state.stocks[ticker];
                if (account.holdings[ticker] <= 0) {
                    if (account.guards[ticker]) delete account.guards[ticker];
                    continue;
                }
                let guard = account.guards[ticker] || null;
                let source = guard ? 'custom' : null;
                if (!guard) {
                    if (!offline || !account.offlineProtection || !account.offlineProtection.enabled) continue;
                    guard = {
                        ticker: ticker,
                        type: 'windowHigh',
                        pct: account.offlineProtection.pct,
                        windowDays: account.offlineProtection.windowDays,
                        createdAtDay: day
                    };
                    source = 'offline';
                }
                const close = closes[ticker];
                let working = guard;
                if (guard.type === 'sinceHigh') {
                    working = Object.assign({}, guard, { peak: Math.max(guard.peak, close) });
                }
                let base;
                if (working.type === 'price') base = working.baseline;
                else if (working.type === 'windowHigh') base = guardWindowHigh(stock, working.windowDays);
                else base = working.peak;
                const triggerPrice = roundTo(base * (100 - working.pct) / 100, 2);
                const hit = close * 100 <= base * (100 - working.pct);
                if (!hit) {
                    if (source === 'custom' && guard.type === 'sinceHigh') account.guards[ticker] = working;
                    continue;
                }
                const qty = account.holdings[ticker];
                const placed = placeOrder(state, account.id, { ticker: ticker, side: 'sell', qty: qty });
                if (!placed.ok) continue;
                const order = placed.order;
                const orderIndex = state.orders.indexOf(order);
                if (orderIndex >= 0) state.orders.splice(orderIndex, 1);
                const fill = fillOrder(account, order, close, day);
                fill.type = 'guard';
                fill.guardSource = source;
                fill.guardRule = describeGuard(working);
                fill.triggerBase = base;
                fill.triggerPrice = triggerPrice;
                if (source === 'custom') delete account.guards[ticker];
                account.guardCooldown[ticker] = day;
                triggers.push(fill);
                if (account.id === PLAYER_DEF.id) logGuardFill(state, fill, source, working);
            }
        }
        return triggers;
    }

    /* ---------- 成交与活动记录 ---------- */

    function updateTradeRecord(account, record) {
        if (!account.bestTrade || record.pnl > account.bestTrade.pnl) account.bestTrade = record;
        if (!account.worstTrade || record.pnl < account.worstTrade.pnl) account.worstTrade = record;
    }

    function fillOrder(account, order, price, day) {
        const gross = order.qty * price;
        const fee = feeFor(gross);
        if (order.side === 'buy') {
            const total = gross + fee;
            if (order.reserve < total) {
                throw new Error('冻结的贡献值不足以完成买单 #' + order.id);
            }
            const refund = order.reserve - total;
            account.reservedCash -= order.reserve;
            account.cash += refund;
            account.holdings[order.ticker] += order.qty;
            account.costBasis[order.ticker] += total;
            account.feesPaid += fee;
            account.tradesCount += 1;
            return {
                id: order.id,
                owner: order.owner,
                ticker: order.ticker,
                side: 'buy',
                type: order.type,
                qty: order.qty,
                price: price,
                gross: gross,
                fee: fee,
                total: total,
                net: total,
                pnl: null,
                basisSold: 0,
                refund: refund,
                day: day
            };
        }

        const beforeQty = account.holdings[order.ticker];
        const basisBefore = account.costBasis[order.ticker];
        if (beforeQty < order.qty) throw new Error('冻结持股不足以完成卖单 #' + order.id);
        const basisSold = order.qty === beforeQty
            ? basisBefore
            : Math.round((basisBefore * order.qty) / beforeQty);
        const net = gross - fee;
        const pnl = net - basisSold;

        account.reservedShares[order.ticker] -= order.qty;
        account.holdings[order.ticker] -= order.qty;
        account.costBasis[order.ticker] -= basisSold;
        if (account.holdings[order.ticker] === 0) account.costBasis[order.ticker] = 0;
        account.cash += net;
        account.realizedPnl += pnl;
        account.feesPaid += fee;
        account.tradesCount += 1;
        if (pnl > 0) account.wins += 1;
        updateTradeRecord(account, { ticker: order.ticker, pnl: pnl, qty: order.qty, price: price, day: day });

        return {
            id: order.id,
            owner: order.owner,
            ticker: order.ticker,
            side: 'sell',
            type: order.type,
            qty: order.qty,
            price: price,
            gross: gross,
            fee: fee,
            total: net,
            net: net,
            pnl: pnl,
            basisSold: basisSold,
            refund: 0,
            day: day
        };
    }

    function logPlayerFill(state, fill) {
        const stock = state.stocks[fill.ticker];
        const entry = {
            day: fill.day,
            kind: fill.side,
            ticker: fill.ticker,
            qty: fill.qty,
            price: fill.price,
            fee: fill.fee
        };
        if (fill.side === 'buy') {
            entry.title = '买入 ' + stock.name + ' ' + fill.qty + ' 股';
            entry.detail = '收盘价 ' + fill.price + ' · 手续费 ' + fill.fee +
                (fill.refund > 0 ? ' · 退回冻结 ' + fill.refund + ' 贡献值' : '');
            entry.amount = -fill.total;
        } else {
            entry.title = '卖出 ' + stock.name + ' ' + fill.qty + ' 股';
            entry.detail = '收盘价 ' + fill.price + ' · 手续费 ' + fill.fee +
                ' · 已实现盈亏 ' + (fill.pnl >= 0 ? '+' : '') + fill.pnl + ' 贡献值';
            entry.amount = fill.net;
            entry.pnl = fill.pnl;
        }
        logActivity(state, entry);
    }

    function settleOrders(state, closes, day) {
        const fills = [];

        for (const order of state.orders) {
            const account = state.accounts[order.owner];
            const price = closes[order.ticker];
            const fill = fillOrder(account, order, price, day);
            fills.push(fill);
            if (order.owner === PLAYER_DEF.id) logPlayerFill(state, fill);
        }

        state.orders = [];
        return { fills: fills, expired: [] };
    }

    /* ---------- 模拟玩家 ---------- */

    function availableShares(account, ticker) {
        return account.holdings[ticker] - account.reservedShares[ticker];
    }

    function botSellAll(state, account, ticker) {
        const qty = availableShares(account, ticker);
        if (qty <= 0) return false;
        return placeOrder(state, account.id, { ticker: ticker, side: 'sell', qty: qty }).ok;
    }

    function botBuyWithBudget(state, account, ticker, budget) {
        if (budget <= 0) return false;
        const qty = maxBuyQtyWithBudget(state, account.id, ticker, Math.min(budget, account.cash));
        if (qty <= 0) return false;
        return placeOrder(state, account.id, { ticker: ticker, side: 'buy', qty: qty }).ok;
    }

    function trailingReturn(stock, lookback) {
        const closes = stock.history.map(function (item) {
            return item.price;
        });
        const baseIndex = Math.max(0, closes.length - 1 - lookback);
        return stock.price / closes[baseIndex] - 1;
    }

    /* ---------- 模拟乡邻与全服共建 ---------- */

    function botBuildRanking(state, style, bias) {
        return STOCK_ORDER.map(function (ticker, index) {
            const stock = state.stocks[ticker];
            let score = 0;
            if (style === 'value') score = (stock.fair - stock.price) / stock.price;
            else if (style === 'news') score = clamp(newsImpactFor(state, ticker, state.day), -CONFIG.maxNewsImpact, CONFIG.maxNewsImpact);
            else if (style === 'momentum') score = trailingReturn(stock, 3);
            else if (style === 'contrarian') score = -trailingReturn(stock, 3);
            return {
                ticker: ticker,
                score: score,
                order: (index - bias + STOCK_ORDER.length) % STOCK_ORDER.length
            };
        }).sort(function (a, b) {
            if (b.score !== a.score) return b.score - a.score;
            return a.order - b.order;
        });
    }

    // 乡邻每天和玩家一样有 3 次建设；全部计入同一份全服景气，但不消耗玩家的行动次数。
    function runBotBuilds(state) {
        for (let botIndex = 0; botIndex < BOT_DEFS.length; botIndex += 1) {
            const def = BOT_DEFS[botIndex];
            const ranked = botBuildRanking(state, def.style, botIndex);
            let remaining = CONFIG.buildActionsPerDay;
            while (remaining > 0) {
                const pick = ranked.find(function (item) {
                    return state.stocks[item.ticker].heat < CONFIG.heatCap;
                });
                if (!pick) break;
                if (gainHeat(state.stocks[pick.ticker], CONFIG.buildHeatGain) <= 0) break;
                remaining -= 1;
            }
        }
    }

    function runBotStrategy(state, account) {
        const previews = {};
        for (const ticker of STOCK_ORDER) previews[ticker] = previewFair(state, ticker);

        if (account.style === 'value') {
            for (const ticker of STOCK_ORDER) {
                if (availableShares(account, ticker) <= 0) continue;
                const stock = state.stocks[ticker];
                const discount = (stock.fair - stock.price) / stock.price;
                if (discount < -0.06 || (discount < 0 && previews[ticker].fairMove < -0.02)) {
                    botSellAll(state, account, ticker);
                }
            }
            const ranked = STOCK_ORDER.map(function (ticker) {
                const stock = state.stocks[ticker];
                const discount = (stock.fair - stock.price) / stock.price;
                return { ticker: ticker, score: discount + previews[ticker].fairMove * 1.5 };
            }).sort(function (a, b) {
                return b.score - a.score;
            });
            const cash = account.cash;
            const shares = [0.4, 0.3];
            for (let i = 0; i < 2; i += 1) {
                if (ranked[i].score > 0.02) {
                    botBuyWithBudget(state, account, ranked[i].ticker, Math.floor(cash * shares[i]));
                }
            }
            return;
        }

        if (account.style === 'news') {
            const news = getNewsForDay(state, state.day);
            for (const item of news) {
                if (item.tone === 'negative') botSellAll(state, account, item.ticker);
            }
            for (const item of news) {
                if (item.tone === 'positive') {
                    botBuyWithBudget(state, account, item.ticker, Math.floor(account.cash * 0.35));
                }
            }
            return;
        }

        if (account.style === 'momentum') {
            for (const ticker of STOCK_ORDER) {
                if (availableShares(account, ticker) <= 0) continue;
                if (trailingReturn(state.stocks[ticker], 3) < -0.015) botSellAll(state, account, ticker);
            }
            const ranked = STOCK_ORDER.map(function (ticker) {
                return { ticker: ticker, ret: trailingReturn(state.stocks[ticker], 3) };
            }).sort(function (a, b) {
                return b.ret - a.ret;
            });
            const cash = account.cash;
            for (let i = 0; i < 2; i += 1) {
                const item = ranked[i];
                const discount = (state.stocks[item.ticker].fair - state.stocks[item.ticker].price) / state.stocks[item.ticker].price;
                if (item.ret > 0.015 && discount > -0.08) {
                    botBuyWithBudget(state, account, item.ticker, Math.floor(cash * 0.32));
                }
            }
            return;
        }

        if (account.style === 'contrarian') {
            for (const ticker of STOCK_ORDER) {
                if (availableShares(account, ticker) <= 0) continue;
                const stock = state.stocks[ticker];
                const discount = (stock.fair - stock.price) / stock.price;
                if (trailingReturn(stock, 3) > 0.03 || discount < -0.08) botSellAll(state, account, ticker);
            }
            const ranked = STOCK_ORDER.map(function (ticker) {
                return { ticker: ticker, ret: trailingReturn(state.stocks[ticker], 3) };
            }).sort(function (a, b) {
                return a.ret - b.ret;
            });
            const cash = account.cash;
            for (let i = 0; i < 2; i += 1) {
                const item = ranked[i];
                const stock = state.stocks[item.ticker];
                const discount = (stock.fair - stock.price) / stock.price;
                if (item.ret < -0.02 && discount > -0.05) {
                    botBuyWithBudget(state, account, item.ticker, Math.floor(cash * 0.28));
                }
            }
            return;
        }
    }

    function prepareBotOrders(state) {
        for (const def of BOT_DEFS) {
            runBotStrategy(state, state.accounts[def.id]);
        }
    }

    /* ---------- 自动运行：系统托管玩家账户 ---------- */

    function autoRanking(state) {
        return STOCK_ORDER.map(function (ticker) {
            const stock = state.stocks[ticker];
            const preview = previewFair(state, ticker);
            const discount = (stock.fair - stock.price) / stock.price;
            return {
                ticker: ticker,
                score: discount + preview.fairMove * 0.8
            };
        }).sort(function (a, b) {
            if (b.score !== a.score) return b.score - a.score;
            return STOCK_ORDER.indexOf(a.ticker) - STOCK_ORDER.indexOf(b.ticker);
        });
    }

    /**
     * 自动运行在交易日开始时为玩家账户做准备：
     * 撤销玩家当日旧单 → 把 3 次建设投给评分靠前的行业 → 保留评分前 2 的持仓，
     * 卖出其余持仓 → 用建仓前可用贡献值的 32% 为预算分别提交今日买单加仓前 2。
     * 所有操作复用正常的建设、下单、撤单与收盘结算规则，不额外赠送或冻结资金。
     */
    function prepareAutoDay(state, ownerId) {
        if (!state) return fail('NO_STATE', '状态不存在，无法自动运行');
        const owner = ownerId || PLAYER_DEF.id;
        const account = state.accounts[owner];
        if (!account) return fail('NO_ACCOUNT', '账户不存在');

        let cancelled = 0;
        const pendingIds = state.orders.filter(function (order) {
            return order.owner === owner;
        }).map(function (order) {
            return order.id;
        });
        for (const id of pendingIds) {
            if (cancelOrder(state, owner, id).ok) cancelled += 1;
        }

        const builds = [];
        const eligibleRanking = function () {
            return autoRanking(state).filter(function (item) {
                return getGuardCooldownUntil(state, owner, item.ticker) === null;
            });
        };
        let ranked = eligibleRanking();
        while (state.buildActions > 0) {
            let acted = false;
            for (const item of ranked) {
                if (state.buildActions <= 0) break;
                if (state.stocks[item.ticker].heat >= CONFIG.heatCap) continue;
                const result = buildSector(state, item.ticker);
                if (!result.ok) continue;
                builds.push({ ticker: item.ticker, gained: result.gained, heat: result.heat });
                acted = true;
            }
            if (!acted) break;
            ranked = eligibleRanking();
        }

        const top = ranked.slice(0, 2).map(function (item) {
            return item.ticker;
        });
        for (const ticker of STOCK_ORDER) {
            if (top.indexOf(ticker) < 0) botSellAll(state, account, ticker);
        }

        const cashBefore = account.cash;
        for (const ticker of top) {
            botBuyWithBudget(state, account, ticker, Math.floor(cashBefore * 0.32));
        }

        const orders = state.orders.filter(function (order) {
            return order.owner === owner;
        }).map(function (order) {
            return { id: order.id, ticker: order.ticker, side: order.side, qty: order.qty };
        });
        return {
            ok: true,
            day: state.day,
            cancelled: cancelled,
            builds: builds,
            orders: orders,
            top: top
        };
    }

    /* ---------- 交易日推进 ---------- */

    function startNextDay(state) {
        state.day += 1;
        state.buildActions = CONFIG.buildActionsPerDay;

        for (const ticker of STOCK_ORDER) {
            const stock = state.stocks[ticker];
            const nextBase = clamp(
                Math.round(CONFIG.heatMean + (stock.heat - CONFIG.heatMean) * CONFIG.heatDecay + randNormal(state) * CONFIG.heatNoiseSd),
                CONFIG.heatBaseMin,
                CONFIG.heatBaseMax
            );
            stock.heat = nextBase;
            stock.heatBase = nextBase;
        }

        generateNews(state);
        while (state.news.length > 8) state.news.shift();
        runBotBuilds(state);
        prepareBotOrders(state);
    }

    function trimLongRunHistory(state) {
        const limit = CONFIG.historyLimit;
        for (const ticker of STOCK_ORDER) {
            const history = state.stocks[ticker].history;
            if (history.length > limit) state.stocks[ticker].history = history.slice(-limit);
        }
        if (Array.isArray(state.indexHistory) && state.indexHistory.length > limit) {
            state.indexHistory = state.indexHistory.slice(-limit);
        }
        if (Array.isArray(state.equityHistory) && state.equityHistory.length > limit) {
            state.equityHistory = state.equityHistory.slice(-limit);
        }
    }

    function closeDay(state, options) {
        if (!state) return fail('NO_STATE', '状态不存在，无法收盘');

        const day = state.day;
        const beforeEquity = getEquity(state, PLAYER_DEF.id);
        const indexBefore = state.indexHistory[state.indexHistory.length - 1].value;
        const previews = {};
        for (const ticker of STOCK_ORDER) previews[ticker] = previewFair(state, ticker);

        const closes = {};
        for (const ticker of STOCK_ORDER) {
            const stock = state.stocks[ticker];
            const preview = previews[ticker];
            const noise = randNormal(state) * stock.vol;
            const rawReturn = CONFIG.gapWeight * (preview.fairNext / stock.price - 1) +
                CONFIG.fairMoveWeight * preview.fairMove + noise;
            const low = Math.max(CONFIG.minPrice, Math.ceil(stock.price * (1 - CONFIG.dailyLimit)));
            const high = Math.max(low, Math.floor(stock.price * (1 + CONFIG.dailyLimit)));
            closes[ticker] = clamp(Math.round(stock.price * (1 + rawReturn)), low, high);
        }

        const settlement = settleOrders(state, closes, day);

        const marketMoves = [];
        for (const ticker of STOCK_ORDER) {
            const stock = state.stocks[ticker];
            const prevPrice = stock.price;
            stock.prevClose = prevPrice;
            stock.price = closes[ticker];
            stock.fair = previews[ticker].fairNext;
            stock.history.push({
                day: day,
                price: closes[ticker],
                fair: stock.fair,
                heat: stock.heat,
                newsImpact: previews[ticker].newsImpact
            });
            marketMoves.push({
                ticker: ticker,
                name: stock.name,
                prevPrice: prevPrice,
                close: closes[ticker],
                changePct: closes[ticker] / prevPrice - 1,
                fair: stock.fair,
                fairMovePct: previews[ticker].fairMove,
                newsImpact: previews[ticker].newsImpact
            });
        }

        const guardFills = evaluateGuardsAtClose(state, closes, day, options);

        const indexAfter = getIndexValue(state);
        state.indexHistory.push({ day: day, value: indexAfter });

        const afterEquity = getEquity(state, PLAYER_DEF.id);
        state.equityHistory.push({ day: day, equity: afterEquity });
        trimLongRunHistory(state);

        const playerFills = settlement.fills.filter(function (fill) {
            return fill.owner === PLAYER_DEF.id;
        });
        const playerExpired = settlement.expired.filter(function (order) {
            return order.owner === PLAYER_DEF.id;
        });
        const playerGuardFills = guardFills.filter(function (fill) {
            return fill.owner === PLAYER_DEF.id;
        });
        const report = {
            ok: true,
            day: day,
            beforeEquity: beforeEquity,
            afterEquity: afterEquity,
            equityDelta: afterEquity - beforeEquity,
            indexBefore: indexBefore,
            indexAfter: indexAfter,
            indexChangePct: indexAfter / indexBefore - 1,
            marketMoves: marketMoves,
            fills: playerFills,
            guardFills: playerGuardFills,
            expired: playerExpired,
            botFillCount: settlement.fills.length - playerFills.length,
            news: getNewsForDay(state, day)
        };

        startNextDay(state);

        state.lastReport = report;
        return report;
    }

    /* ---------- 存档校验 ---------- */

    function isGameState(value) {
        if (!value || typeof value !== 'object') return false;
        if (value.version !== CONFIG.version) return false;
        if (!Number.isSafeInteger(value.day) || value.day < 1) return false;
        if (!Number.isFinite(value.rngState)) return false;
        if (!value.accounts || !value.accounts[PLAYER_DEF.id] || !value.stocks) return false;
        for (const def of ACCOUNT_DEFS) {
            if (!value.accounts[def.id]) return false;
        }
        for (const ticker of STOCK_ORDER) {
            if (!value.stocks[ticker] || !Number.isFinite(value.stocks[ticker].price)) return false;
        }
        if (!Array.isArray(value.orders) || !Array.isArray(value.activity) || !Array.isArray(value.news)) return false;
        if (value.orders.some(function (order) { return order.type !== 'market'; })) return false;
        return true;
    }

    function normalizeGuardState(state) {
        for (const def of ACCOUNT_DEFS) {
            const account = state.accounts[def.id];
            if (!account) continue;
            const rawGuards = account.guards && typeof account.guards === 'object' && !Array.isArray(account.guards)
                ? account.guards
                : {};
            const guards = {};
            for (const ticker of STOCK_ORDER) {
                const raw = rawGuards[ticker];
                if (!raw || typeof raw !== 'object') continue;
                const type = raw.type;
                const pct = Number(raw.pct);
                if (GUARD_TYPES.indexOf(type) < 0 || !validGuardPct(pct)) continue;
                let guard = null;
                if (type === 'price') {
                    const baseline = Number(raw.baseline);
                    if (Number.isFinite(baseline) && baseline > 0) {
                        guard = {
                            ticker: ticker,
                            type: type,
                            pct: pct,
                            baseline: baseline,
                            createdAtDay: Number.isInteger(raw.createdAtDay) ? raw.createdAtDay : state.day
                        };
                    }
                } else if (type === 'windowHigh') {
                    const windowDays = Number(raw.windowDays);
                    if (validGuardWindow(windowDays)) {
                        guard = {
                            ticker: ticker,
                            type: type,
                            pct: pct,
                            windowDays: windowDays,
                            createdAtDay: Number.isInteger(raw.createdAtDay) ? raw.createdAtDay : state.day
                        };
                    }
                } else {
                    const startDay = Number(raw.startDay);
                    const peak = Number(raw.peak);
                    if (Number.isInteger(startDay) && startDay >= 1 && Number.isFinite(peak) && peak > 0) {
                        guard = {
                            ticker: ticker,
                            type: type,
                            pct: pct,
                            startDay: startDay,
                            peak: peak,
                            createdAtDay: Number.isInteger(raw.createdAtDay) ? raw.createdAtDay : state.day
                        };
                    }
                }
                if (guard) guards[ticker] = guard;
            }
            account.guards = guards;

            const rawCooldown = account.guardCooldown && typeof account.guardCooldown === 'object' && !Array.isArray(account.guardCooldown)
                ? account.guardCooldown
                : {};
            const cooldown = {};
            for (const ticker of STOCK_ORDER) {
                const triggerDay = rawCooldown[ticker];
                if (Number.isInteger(triggerDay) && triggerDay >= 1) cooldown[ticker] = triggerDay;
            }
            account.guardCooldown = cooldown;

            const rawOffline = account.offlineProtection && typeof account.offlineProtection === 'object'
                ? account.offlineProtection
                : {};
            const offlineWindow = Number(rawOffline.windowDays);
            const offlinePct = Number(rawOffline.pct);
            account.offlineProtection = {
                enabled: rawOffline.enabled === undefined ? true : !!rawOffline.enabled,
                windowDays: validGuardWindow(offlineWindow) ? offlineWindow : CONFIG.guardDefaultWindow,
                pct: validGuardPct(offlinePct) ? offlinePct : CONFIG.guardDefaultPct
            };
        }
        return state;
    }

    function normalizeToV3(state) {
        const allowed = {};
        for (const def of ACCOUNT_DEFS) {
            allowed[def.id] = true;
            if (!state.accounts[def.id]) state.accounts[def.id] = createAccount(def);
        }

        let playerCancelled = 0;
        const oldOrders = Array.isArray(state.orders) ? state.orders : [];
        for (const order of oldOrders) {
            const account = state.accounts[order.owner];
            if (account && order.side === 'buy') {
                account.cash += Number(order.reserve) || 0;
            }
            if (order.owner === PLAYER_DEF.id) playerCancelled += 1;
        }
        state.orders = [];

        for (const id of Object.keys(state.accounts)) {
            if (!allowed[id]) delete state.accounts[id];
        }
        for (const def of ACCOUNT_DEFS) {
            const account = state.accounts[def.id];
            if (!account.holdings) account.holdings = emptyTickerMap(0);
            if (!account.costBasis) account.costBasis = emptyTickerMap(0);
            for (const ticker of STOCK_ORDER) {
                if (!Number.isFinite(account.holdings[ticker])) account.holdings[ticker] = 0;
                if (!Number.isFinite(account.costBasis[ticker])) account.costBasis[ticker] = 0;
            }
            account.reservedCash = 0;
            account.reservedShares = emptyTickerMap(0);
        }

        state.version = CONFIG.version;
        if (playerCancelled > 0) {
            logActivity(state, {
                day: state.day,
                kind: 'expire',
                title: '旧版挂单已结清',
                detail: '切换为小服版：已撤销 ' + playerCancelled + ' 笔旧挂单并解冻',
                amount: 0
            });
        }
        normalizeGuardState(state);
        return state;
    }

    function migrateLegacyState(value) {
        if (!value || typeof value !== 'object' || value.version !== 1) return null;
        if (value.phase !== 'playing' && value.phase !== 'ended') return null;
        if (!value.accounts || !value.stocks || !Number.isSafeInteger(value.day) || value.day < 1) return null;
        const legacyPhase = value.phase;
        const state = Object.assign({}, value);
        delete state.seasonDays;
        delete state.phase;
        delete state.finalStandings;
        normalizeToV3(state);
        if (legacyPhase === 'ended') {
            startNextDay(state);
            logActivity(state, {
                day: state.day,
                kind: 'start',
                title: '转为长期经营',
                detail: '旧演示第 ' + (state.day - 1) + ' 日已收盘，继续第 ' + state.day + ' 个交易日'
            });
        } else {
            logActivity(state, {
                day: state.day,
                kind: 'start',
                title: '转为长期经营',
                detail: '接续旧演示第 ' + state.day + ' 个交易日，不设终点'
            });
        }
        if (Array.isArray(state.news)) state.news = state.news.slice(-8);
        trimLongRunHistory(state);
        return isGameState(state) ? state : null;
    }

    function migrateLongGameState(value) {
        if (!value || typeof value !== 'object' || value.version !== 2) return null;
        if (!value.accounts || !value.stocks || !Number.isSafeInteger(value.day) || value.day < 1) return null;
        const state = Object.assign({}, value);
        normalizeToV3(state);
        logActivity(state, {
            day: state.day,
            kind: 'start',
            title: '切换为小服版',
            detail: '今日收盘单 · 系统商会做市 · 4 位模拟乡邻'
        });
        if (Array.isArray(state.news)) state.news = state.news.slice(-8);
        trimLongRunHistory(state);
        return isGameState(state) ? state : null;
    }

    function serializeState(state) {
        return JSON.stringify(state);
    }

    function deserializeState(text) {
        try {
            const value = JSON.parse(text);
            if (isGameState(value)) return normalizeGuardState(value);
            return migrateLegacyState(value) || migrateLongGameState(value);
        } catch (error) {
            return null;
        }
    }

    return {
        CONFIG: CONFIG,
        STOCK_DEFS: STOCK_DEFS,
        STOCK_ORDER: STOCK_ORDER,
        BOT_DEFS: BOT_DEFS,
        PLAYER_DEF: PLAYER_DEF,
        createGame: createGame,
        previewFair: previewFair,
        getFairPreview: getFairPreview,
        getNewsForDay: getNewsForDay,
        getEquity: getEquity,
        getHoldingsValue: getHoldingsValue,
        getStandings: getStandings,
        getIndexValue: getIndexValue,
        buildSector: buildSector,
        placeOrder: placeOrder,
        cancelOrder: cancelOrder,
        getMaxBuyQty: getMaxBuyQty,
        maxBuyQtyWithBudget: maxBuyQtyWithBudget,
        computeBuyReserve: computeBuyReserve,
        feeFor: feeFor,
        getOrderConditionText: getOrderConditionText,
        getGuardQuote: getGuardQuote,
        previewGuard: previewGuard,
        setGuard: setGuard,
        removeGuard: removeGuard,
        setOfflineProtection: setOfflineProtection,
        getGuardCooldownUntil: getGuardCooldownUntil,
        describeGuard: describeGuard,
        prepareAutoDay: prepareAutoDay,
        closeDay: closeDay,
        serializeState: serializeState,
        deserializeState: deserializeState,
        isGameState: isGameState
    };
});
