/*
 * 方块交易所 · 界面层
 * 纯静态 DOM 渲染：无框架、无外部请求。游戏规则全部在 engine.js。
 */
(function () {
    'use strict';

    const E = window.BlockExchange;
    if (!E) {
        document.body.innerHTML = '<p style="padding:24px;color:#edf5ef">规则引擎加载失败，请确认 assets/engine.js 与 index.html 位于同一目录。</p>';
        return;
    }

    const CONFIG = E.CONFIG;
    const STORAGE_KEY = 'block-exchange:long-game:v' + CONFIG.version;
    const PREV_STORAGE_KEY = 'block-exchange:long-game:v2';
    const LEGACY_STORAGE_KEY = 'block-exchange:season:v1';
    const AUTO_PREF_KEY = 'block-exchange:auto-run:v1';
    const AUTO_DEFAULT_DAY_MS = 2600;
    const AUTO_MIN_DAY_MS = 30;
    const AUTO_MAX_DAY_MS = 60000;
    const CHART_WINDOW_DAYS = 60;
    const MANUAL_PAUSE_ACTIONS = [
        'open-rules', 'open-reset', 'request-close', 'build-sector', 'trade-side',
        'qty-step', 'qty-set', 'submit-order', 'cancel-order', 'guard-select', 'guard-type',
        'guard-save', 'guard-remove', 'toggle-offline-protection', 'save-offline-protection'
    ];

    const ui = {
        selectedTicker: 'REDS',
        trade: { side: 'buy', qty: '10' },
        guard: { ticker: null, type: 'price', pct: '', windowDays: '', startDay: '' },
        offline: { windowDays: null, pct: null },
        auto: {
            on: false,
            timer: null,
            dayMs: AUTO_DEFAULT_DAY_MS,
            plannedDay: null,
            lastPlan: null,
            note: ''
        }
    };

    let state = null;
    let storageWorks = true;
    let modalOpen = false;
    let modalContext = {};
    let lastFocus = null;

    /* ---------- 基础工具 ---------- */

    function byId(id) {
        return document.getElementById(id);
    }

    function esc(value) {
        return String(value).replace(/[&<>"']/g, function (ch) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch];
        });
    }

    function fmtInt(value) {
        const number = Number(value);
        if (!Number.isFinite(number)) return '0';
        return Math.round(number).toLocaleString('en-US');
    }

    function fmtPrice(value) {
        const number = Number(value);
        if (!Number.isFinite(number)) return '0';
        return Number.isInteger(number) ? fmtInt(number) : number.toFixed(2);
    }

    function fmtSigned(value) {
        const number = Number(value) || 0;
        const rounded = Math.round(number);
        if (rounded > 0) return '+' + fmtInt(rounded);
        return fmtInt(rounded);
    }

    function fmtPct(value, digits) {
        const places = digits === undefined ? 2 : digits;
        const pct = Number(value) * 100;
        const shown = Math.abs(pct).toFixed(places);
        if (Number(shown) === 0) return (0).toFixed(places) + '%';
        return (pct > 0 ? '+' : '-') + shown + '%';
    }

    function fmtPctAbs(value, digits) {
        const places = digits === undefined ? 2 : digits;
        return Math.abs(Number(value) * 100).toFixed(places) + '%';
    }

    function dirClass(value, eps) {
        const tolerance = eps === undefined ? 1e-9 : eps;
        if (value > tolerance) return 'up';
        if (value < -tolerance) return 'down';
        return 'flat';
    }

    function parsePositiveInt(raw) {
        const text = String(raw === undefined || raw === null ? '' : raw).trim();
        if (!/^[0-9]+$/.test(text)) return null;
        const number = Number(text);
        return Number.isSafeInteger(number) && number > 0 ? number : null;
    }

    function sideLabel(side) {
        return side === 'buy' ? '买入' : '卖出';
    }

    function totalCostBasis(account) {
        return E.STOCK_ORDER.reduce(function (sum, ticker) {
            return sum + account.costBasis[ticker];
        }, 0);
    }

    /* ---------- 存档 ---------- */

    function setSaveState(text, warning) {
        const el = byId('save-state');
        if (!el) return;
        el.textContent = text;
        el.classList.toggle('is-warning', !!warning);
        el.title = warning ? '当前浏览器环境无法使用本地存储' : '进度只保存在当前浏览器，不会上传';
    }

    function readSavedState() {
        if (typeof window.localStorage === 'undefined') {
            storageWorks = false;
            return null;
        }
        try {
            const keys = [STORAGE_KEY, PREV_STORAGE_KEY, LEGACY_STORAGE_KEY];
            let raw = null;
            let source = null;
            for (const key of keys) {
                raw = window.localStorage.getItem(key);
                if (raw) {
                    source = key;
                    break;
                }
            }
            if (!raw) return null;
            const parsed = E.deserializeState(raw);
            if (!parsed) {
                window.localStorage.removeItem(source);
                return null;
            }
            if (source !== STORAGE_KEY) {
                window.localStorage.setItem(STORAGE_KEY, E.serializeState(parsed));
                window.localStorage.removeItem(source);
            }
            return parsed;
        } catch (error) {
            storageWorks = false;
            return null;
        }
    }

    function seedFromQuery() {
        try {
            const param = new URLSearchParams(window.location.search).get('seed');
            if (param && /^[0-9]+$/.test(param)) {
                const parsed = Number(param) >>> 0;
                if (parsed > 0) return parsed;
            }
        } catch (error) {
            /* file:// 或旧浏览器下忽略查询参数 */
        }
        return CONFIG.seed;
    }

    function queryParam(name) {
        try {
            return new URLSearchParams(window.location.search).get(name);
        } catch (error) {
            return null;
        }
    }

    function autoDayMsFromQuery() {
        const raw = queryParam('autoMs');
        if (raw && /^[0-9]+$/.test(raw)) {
            const parsed = Number(raw);
            if (parsed >= AUTO_MIN_DAY_MS && parsed <= AUTO_MAX_DAY_MS) return parsed;
        }
        return AUTO_DEFAULT_DAY_MS;
    }

    function readAutoPreference() {
        if (typeof window.localStorage === 'undefined') return null;
        try {
            const raw = window.localStorage.getItem(AUTO_PREF_KEY);
            if (raw === '1') return true;
            if (raw === '0') return false;
            return null;
        } catch (error) {
            return null;
        }
    }

    function writeAutoPreference(enabled) {
        try {
            window.localStorage.setItem(AUTO_PREF_KEY, enabled ? '1' : '0');
        } catch (error) {
            /* 本地存储不可用时，自动运行只在本次打开期间有效 */
        }
    }

    function saveState() {
        if (!storageWorks) {
            setSaveState('当前浏览器无法保存存档', true);
            return false;
        }
        try {
            window.localStorage.setItem(STORAGE_KEY, E.serializeState(state));
            setSaveState('已保存到本机', false);
            return true;
        } catch (error) {
            storageWorks = false;
            setSaveState('当前浏览器无法保存存档', true);
            return false;
        }
    }

    /* ---------- 顶部与 Hero ---------- */

    function renderTopbar() {
        const dayChip = byId('topbar-day');
        if (dayChip) {
            dayChip.textContent = 'D' + state.day;
            dayChip.title = '长期经营第 ' + state.day + ' 个交易日（不设终点）';
        }
    }

    function renderHero() {
        const account = state.accounts.you;
        const equity = E.getEquity(state, 'you');
        const returnPct = equity / CONFIG.startingBalance - 1;
        const returnAbs = equity - CONFIG.startingBalance;
        const holdingsValue = E.getHoldingsValue(state, 'you');
        const unrealized = holdingsValue - totalCostBasis(account);
        const standings = E.getStandings(state);
        const rank = standings.findIndex(function (row) {
            return row.id === 'you';
        }) + 1;
        const rankText = '第 ' + rank + ' / ' + standings.length + ' 名';
        const equityDir = dirClass(equity - CONFIG.startingBalance, 0.5);
        const unrealizedDir = dirClass(unrealized, 0.5);

        const stats = byId('hero-stats');
        if (stats) {
            stats.innerHTML =
                '<div class="stat-card"><span class="stat-label">总资产</span><span class="stat-value">' + fmtInt(equity) + '<span class="stat-unit">贡献值</span></span><span class="stat-sub">期初余额 ' + fmtInt(CONFIG.startingBalance) + ' 贡献值</span></div>' +
                '<div class="stat-card"><span class="stat-label">累计收益</span><span class="stat-value ' + equityDir + '">' + fmtPct(returnPct) + '</span><span class="stat-sub">' + fmtSigned(returnAbs) + ' 贡献值 · ' + rankText + '</span></div>' +
                '<div class="stat-card"><span class="stat-label">可用贡献值</span><span class="stat-value">' + fmtInt(account.cash) + '<span class="stat-unit">贡献值</span></span><span class="stat-sub">冻结 ' + fmtInt(account.reservedCash) + ' 贡献值</span></div>' +
                '<div class="stat-card"><span class="stat-label">持仓市值</span><span class="stat-value">' + fmtInt(holdingsValue) + '<span class="stat-unit">贡献值</span></span><span class="stat-sub">浮动盈亏 <span class="' + unrealizedDir + '">' + fmtSigned(unrealized) + '</span> 贡献值</span></div>';
        }

        const myOrders = state.orders.filter(function (order) {
            return order.owner === 'you';
        }).length;
        const action = byId('hero-action');
        if (action) {
            const autoOn = ui.auto.on;
            const note = autoOn
                ? (ui.auto.note || '系统正在自动建设、调仓与收盘…')
                : '你的今日委托 ' + myOrders + ' 笔 · 收盘统一成交 · 长期连续经营';
            const kicker = autoOn
                ? '<span class="auto-dot" aria-hidden="true"></span>自动运行中 · 第 ' + state.day + ' 交易日'
                : '第 ' + state.day + ' 交易日 · 长期经营';
            const closeButton = autoOn
                ? '<button type="button" class="btn btn-primary btn-close" data-action="auto-step-now">立即收盘 <span class="arrow" aria-hidden="true">→</span></button>'
                : '<button type="button" class="btn btn-primary btn-close" data-action="request-close">收盘结算 <span class="arrow" aria-hidden="true">→</span></button>';
            action.innerHTML =
                '<div class="close-info"><span class="close-kicker">' + kicker + '</span><span class="close-note">' + esc(note) + '</span></div>' +
                '<div class="hero-buttons">' +
                '<button type="button" class="btn btn-ghost btn-auto" data-action="toggle-auto" aria-pressed="' + (autoOn ? 'true' : 'false') + '">' + (autoOn ? '暂停自动运行' : '自动运行') + '</button>' +
                closeButton + '</div>';
        }

        const footerMeta = byId('footer-meta');
        if (footerMeta) {
            footerMeta.textContent = '种子 ' + state.seed + ' · ' + (storageWorks ? '进度保存在本机浏览器' : '当前环境无法写入本地存档');
        }
    }

    function renderLongRunStrip() {
        const strip = byId('long-run-strip');
        if (!strip) return;
        const account = state.accounts.you;
        strip.innerHTML =
            '<span class="run-badge"><i class="live-dot" aria-hidden="true"></i>长期经营</span>' +
            '<span class="run-main">已推进 <strong>' + fmtInt(state.day) + '</strong> 个交易日</span>' +
            '<span class="run-stat">累计成交 <strong>' + fmtInt(account.tradesCount) + '</strong> 笔</span>' +
            '<span class="run-stat">累计手续费 <strong>' + fmtInt(account.feesPaid) + '</strong> 贡献值</span>' +
            '<span class="run-note">不设终点 · 自动运行会持续推进，除非你暂停</span>';
    }

    /* ---------- 今日快讯 ---------- */

    function renderNews() {
        const container = byId('news-card');
        if (!container) return;
        const news = E.getNewsForDay(state, state.day);
        let body;
        if (!news.length) {
            body = '<div class="empty-state"><div class="empty-icon">◌</div><strong>今日无快讯</strong><span>没有消息冲击，合理价将主要受行业景气与随机波动影响。</span></div>';
        } else {
            body = news.map(function (item) {
                const stock = state.stocks[item.ticker];
                const sign = item.tone === 'positive' ? '利好' : '利空';
                return '<article class="news-item ' + item.tone + '">' +
                    '<div class="news-top"><span class="news-tag">' + sign + ' ' + fmtPct(item.impact) + '</span>' +
                    '<button type="button" class="news-stock" data-action="select-stock" data-ticker="' + item.ticker + '">' + stock.glyph + ' ' + esc(stock.name) + '<span>' + item.ticker + '</span></button></div>' +
                    '<h3>' + esc(item.headline) + '</h3><p>' + esc(item.body) + '</p>' +
                    '<small>计入合理价影响 ' + fmtPct(item.impact) + ' · 点击股票查看走势</small></article>';
            }).join('');
        }
        container.innerHTML =
            '<div class="card-head"><div><div class="eyebrow small">MARKET WIRE</div><h2 id="news-heading">今日快讯</h2></div><span class="pill">第 ' + state.day + ' 日</span></div>' +
            body +
            '<p class="card-foot">快讯只在当日收盘统一计入合理价；每条影响约为 ±4.5%–7.5%。</p>';
    }

    /* ---------- 行业建设 ---------- */

    function renderBuild() {
        const container = byId('build-card');
        if (!container) return;
        const remaining = state.buildActions;
        const items = E.STOCK_ORDER.map(function (ticker) {
            const stock = state.stocks[ticker];
            const capReached = stock.heat >= CONFIG.heatCap;
            const disabled = remaining <= 0 || capReached;
            let reason = '建设 ' + stock.sector + '：景气 +' + CONFIG.buildHeatGain;
            if (remaining <= 0) reason = '今日建设行动已用完';
            else if (capReached) reason = '该行业景气已达上限';
            const width = Math.max(0, Math.min(100, stock.heat));
            return '<div class="build-item">' +
                '<div class="build-info"><span class="stock-glyph tiny" style="--glyph-color:' + stock.color + '" aria-hidden="true">' + stock.glyph + '</span>' +
                '<span class="build-meta"><strong>' + esc(stock.sector) + '</strong><small>' + esc(stock.name) + ' · 景气 ' + fmtInt(stock.heat) + '</small></span></div>' +
                '<div class="build-action"><span class="heat-bar' + (stock.heat >= 65 ? ' warm' : '') + '" aria-hidden="true"><i style="width:' + width + '%"></i></span>' +
                '<button type="button" class="btn-build" data-action="build-sector" data-ticker="' + ticker + '" aria-label="' + esc(reason) + '" title="' + esc(reason) + '"' + (disabled ? ' disabled' : '') + '>+' + CONFIG.buildHeatGain + '</button></div>' +
                '</div>';
        }).join('');

        container.innerHTML =
            '<div class="card-head"><div><div class="eyebrow small">BUILD &amp; HEAT</div><h2 id="build-heading">行业建设</h2></div>' +
            '<span class="build-counter' + (remaining <= 0 ? ' is-empty' : '') + '">行动 ' + remaining + ' / ' + CONFIG.buildActionsPerDay + '</span></div>' +
            '<p class="card-sub">你每天 3 次、每次景气 +' + CONFIG.buildHeatGain + '；4 位模拟乡邻也各投入 3 次，全服共享景气（上限 95，50 为中性）。</p>' +
            '<div class="build-list">' + items + '</div>';
    }

    /* ---------- 长期排行 ---------- */

    function renderLeaderboard() {
        const container = byId('leaderboard-card');
        if (!container) return;
        const standings = E.getStandings(state);
        const rows = standings.map(function (row, index) {
            const rank = index + 1;
            const rankCls = rank <= 3 ? ' top' + rank : '';
            const dir = dirClass(row.returnPct, 1e-7);
            return '<li class="lb-row' + (row.isPlayer ? ' is-player' : '') + '">' +
                '<span class="lb-rank' + rankCls + '">' + rank + '</span>' +
                '<span class="stock-glyph tiny" style="--glyph-color:' + row.color + '" aria-hidden="true">' + row.glyph + '</span>' +
                '<span class="lb-ident"><strong>' + esc(row.name) + '</strong><small>' + esc(row.styleName) + '</small></span>' +
                '<span class="lb-figures"><strong class="' + dir + '">' + fmtPct(row.returnPct) + '</strong><small>' + fmtInt(row.equity) + ' 贡献值</small></span></li>';
        }).join('');
        container.innerHTML =
            '<div class="card-head"><div><div class="eyebrow small">LEADERBOARD</div><h2 id="leaderboard-heading">长期排行</h2></div>' +
            '<span class="pill">实时排名</span></div>' +
            '<ol class="lb-list">' + rows + '</ol>' +
            '<p class="card-foot">按累计收益率实时排名；收益率 =（总资产 − 期初贡献值）÷ 期初贡献值。不设终局，共 ' + standings.length + ' 位参与者。</p>';
    }

    /* ---------- 行情与走势 ---------- */

    function recentChange(stock) {
        const history = stock.history;
        if (history.length < 2) return 0;
        return history[history.length - 1].price / history[history.length - 2].price - 1;
    }

    function sparklineSvg(stock) {
        const data = stock.history.map(function (item) {
            return item.price;
        }).slice(-6);
        if (!data.length) data.push(stock.price);
        const flat = data.length === 1;
        const series = flat ? [data[0], data[0]] : data;
        const w = 72;
        const h = 28;
        const padX = 2;
        const padY = 4;
        const min = Math.min.apply(null, series);
        const max = Math.max.apply(null, series);
        const span = Math.max(max - min, Math.max(0.01, max * 0.002));
        const points = series.map(function (value, index) {
            const x = padX + (w - padX * 2) * (index / (series.length - 1));
            const y = padY + (h - padY * 2) * (1 - (value - min) / span);
            return [x, y];
        });
        const pointText = points.map(function (point) {
            return point[0].toFixed(1) + ',' + point[1].toFixed(1);
        }).join(' ');
        const delta = flat ? 0 : data[data.length - 1] - data[0];
        const color = Math.abs(delta) < 1e-9 ? 'var(--muted)' : delta > 0 ? 'var(--up)' : 'var(--down)';
        const last = points[points.length - 1];
        return '<svg class="sparkline" viewBox="0 0 ' + w + ' ' + h + '" aria-hidden="true" focusable="false">' +
            '<polyline points="' + pointText + '" fill="none" stroke="' + color + '" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>' +
            '<circle cx="' + last[0].toFixed(1) + '" cy="' + last[1].toFixed(1) + '" r="2.2" fill="' + color + '"/></svg>';
    }

    function renderMarket() {
        const container = byId('market-card');
        if (!container) return;
        const account = state.accounts.you;
        const rows = E.STOCK_ORDER.map(function (ticker) {
            const stock = state.stocks[ticker];
            const selected = ticker === ui.selectedTicker;
            const change = recentChange(stock);
            const changeDir = dirClass(change, 0.00005);
            const arrow = changeDir === 'up' ? '▲' : changeDir === 'down' ? '▼' : '–';
            const gap = (stock.fair - stock.price) / stock.price;
            let valuationClass = 'fair';
            let valuationText = '合理 0.00%';
            if (Math.abs(gap) >= 0.00005) {
                if (gap > 0) {
                    valuationClass = 'discount';
                    valuationText = '折价 ' + fmtPct(gap);
                } else {
                    valuationClass = 'premium';
                    valuationText = '溢价 ' + fmtPctAbs(gap);
                }
            }
            const holding = account.holdings[ticker];
            return '<button type="button" class="stock-row' + (selected ? ' is-selected' : '') + '" data-action="select-stock" data-ticker="' + ticker + '" aria-pressed="' + (selected ? 'true' : 'false') + '" title="' + esc(stock.name + ' · ' + stock.desc) + '">' +
                '<span class="stock-ident"><span class="stock-glyph" style="--glyph-color:' + stock.color + '" aria-hidden="true">' + stock.glyph + '</span>' +
                '<span class="stock-ident-text"><strong>' + esc(stock.name) + '</strong><small>' + ticker + ' · ' + esc(stock.sector) + '</small></span></span>' +
                '<span class="cell-spark">' + sparklineSvg(stock) + '</span>' +
                '<span class="cell-price">' + fmtInt(stock.price) + '</span>' +
                '<span class="cell-change"><span class="change ' + changeDir + '">' + arrow + ' ' + fmtPct(change) + '</span></span>' +
                '<span class="cell-valuation"><span class="valuation ' + valuationClass + '">' + valuationText + '</span></span>' +
                '<span class="cell-hold' + (holding > 0 ? ' has' : '') + '">' + (holding > 0 ? fmtInt(holding) + ' 股' : '—') + '</span>' +
                '</button>';
        }).join('');

        container.innerHTML =
            '<div class="card-head"><div><div class="eyebrow small">MARKET · 6 LISTINGS</div><h2 id="market-heading">行情</h2><p class="card-sub">最新收盘价 · 涨跌幅相对上一交易日 · 点击行切换图表与交易台</p></div><span class="pill">红涨绿跌</span></div>' +
            '<div class="market-head" aria-hidden="true"><span>股票</span><span class="cell-spark">近 5 日</span><span class="num cell-price">现价</span><span class="num cell-change">最近涨跌</span><span class="num cell-valuation">估值差</span><span class="num cell-hold">持有</span></div>' +
            '<div class="market-list" role="group" aria-label="股票行情列表">' + rows + '</div>' +
            '<p class="table-note">估值差 =（合理价 − 现价）÷ 现价。折价表示合理价高于现价，溢价表示合理价低于现价；仅为估值参考，不保证次日涨跌。</p>';
    }

    function buildChartSvg(stock) {
        const W = 720;
        const H = 230;
        const left = 46;
        const right = 14;
        const top = 18;
        const bottom = 28;
        const plotW = W - left - right;
        const plotH = H - top - bottom;
        const endDay = state.day;
        const startDay = Math.max(0, endDay - (CHART_WINDOW_DAYS - 1));
        const history = stock.history.filter(function (item) {
            return item.day >= startDay && item.day <= endDay;
        });
        if (!history.length) history.push(stock.history[stock.history.length - 1]);
        const values = [];
        history.forEach(function (item) {
            values.push(item.price, item.fair);
        });
        values.push(stock.price, stock.fair);
        let lo = Math.min.apply(null, values);
        let hi = Math.max.apply(null, values);
        if (hi - lo < 1) {
            const pad = Math.max(2, hi * 0.03);
            lo -= pad;
            hi += pad;
        } else {
            const pad = (hi - lo) * 0.08;
            lo -= pad;
            hi += pad;
        }
        lo = Math.max(0, Math.floor(lo));
        hi = Math.ceil(hi);
        if (hi <= lo) hi = lo + 1;

        const spanDays = Math.max(1, endDay - startDay);
        const xOf = function (day) {
            return left + ((day - startDay) / spanDays) * plotW;
        };
        const yOf = function (value) {
            return top + (1 - (value - lo) / (hi - lo)) * plotH;
        };

        let grid = '';
        for (let i = 0; i <= 4; i += 1) {
            const value = lo + (hi - lo) * (i / 4);
            const y = yOf(value);
            grid += '<line class="grid-line" x1="' + left + '" y1="' + y.toFixed(1) + '" x2="' + (W - right) + '" y2="' + y.toFixed(1) + '"/>';
            grid += '<text x="' + (left - 8) + '" y="' + (y + 3.5).toFixed(1) + '" text-anchor="end">' + fmtInt(Math.round(value)) + '</text>';
        }
        const tickDays = [startDay];
        const midDay = Math.round((startDay + endDay) / 2);
        if (endDay - startDay >= 2 && midDay > startDay && midDay < endDay) tickDays.push(midDay);
        if (endDay > startDay) tickDays.push(endDay);
        tickDays.forEach(function (day) {
            const anchor = day === startDay ? 'start' : day === endDay ? 'end' : 'middle';
            grid += '<text x="' + xOf(day).toFixed(1) + '" y="' + (H - 8) + '" text-anchor="' + anchor + '">D' + day + '</text>';
        });

        const todayX = xOf(endDay);
        const anchor = 'end';
        const labelX = todayX - 4;
        grid += '<line class="today-line" x1="' + todayX.toFixed(1) + '" y1="' + top + '" x2="' + todayX.toFixed(1) + '" y2="' + (top + plotH) + '"/>';
        grid += '<text x="' + labelX.toFixed(1) + '" y="' + (top - 5) + '" text-anchor="' + anchor + '">今日 D' + endDay + '</text>';

        const pricePoints = history.map(function (item) {
            return xOf(item.day).toFixed(1) + ',' + yOf(item.price).toFixed(1);
        }).join(' ');
        const fairPoints = history.map(function (item) {
            return xOf(item.day).toFixed(1) + ',' + yOf(item.fair).toFixed(1);
        }).join(' ');

        let area = '';
        if (history.length > 1) {
            const baseline = (top + plotH).toFixed(1);
            const linePart = history.map(function (item, index) {
                return (index === 0 ? 'M ' : 'L ') + xOf(item.day).toFixed(1) + ' ' + yOf(item.price).toFixed(1);
            }).join(' ');
            area = '<path d="' + linePart + ' L ' + xOf(history[history.length - 1].day).toFixed(1) + ' ' + baseline + ' L ' + xOf(history[0].day).toFixed(1) + ' ' + baseline + ' Z" fill="url(#priceFill)"/>';
        }

        const latest = history[history.length - 1];
        const dots = latest
            ? '<circle class="fair-dot" cx="' + xOf(latest.day).toFixed(1) + '" cy="' + yOf(latest.fair).toFixed(1) + '" r="3.2"/>' +
              '<circle class="price-dot" cx="' + xOf(latest.day).toFixed(1) + '" cy="' + yOf(latest.price).toFixed(1) + '" r="4"/>'
            : '';

        return '<svg class="chart-svg" viewBox="0 0 ' + W + ' ' + H + '" role="img" aria-label="' + esc(stock.name) + ' 从 D' + startDay + ' 到 D' + endDay + ' 的股价与合理价走势图">' +
            '<defs><linearGradient id="priceFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#69dfd1" stop-opacity="0.22"/><stop offset="100%" stop-color="#69dfd1" stop-opacity="0"/></linearGradient></defs>' +
            grid + area +
            '<polyline class="fair-line" points="' + fairPoints + '"/>' +
            '<polyline class="price-line" points="' + pricePoints + '"/>' +
            dots +
            '</svg>';
    }

    function renderChart() {
        const container = byId('chart-card');
        if (!container) return;
        const stock = state.stocks[ui.selectedTicker];
        const history = stock.history;
        const last = history[history.length - 1];
        const prev = history.length > 1 ? history[history.length - 2] : null;
        const change = prev ? last.price / prev.price - 1 : 0;
        const changeDir = dirClass(change, 0.00005);
        const arrow = changeDir === 'up' ? '▲' : changeDir === 'down' ? '▼' : '–';
        const gap = (stock.fair - stock.price) / stock.price;
        let gapText;
        if (Math.abs(gap) < 0.00005) gapText = '估值持平';
        else if (gap > 0) gapText = '折价 ' + fmtPct(gap);
        else gapText = '溢价 ' + fmtPctAbs(gap);
        const preview = E.getFairPreview(state, stock.ticker);
        const heatWidth = Math.max(0, Math.min(100, stock.heat));
        const newsText = Math.abs(preview.newsImpact) < 1e-9 ? '无' : fmtPct(preview.newsImpact);

        container.innerHTML =
            '<div class="card-head chart-head">' +
            '<div class="chart-title"><span class="stock-glyph small" style="--glyph-color:' + stock.color + '" aria-hidden="true">' + stock.glyph + '</span>' +
            '<div><div class="eyebrow small">' + stock.ticker + ' · ' + esc(stock.sector) + '</div><h2 id="chart-heading">' + esc(stock.name) + '<span class="ticker">' + stock.ticker + '</span></h2>' +
            '<p class="card-sub">' + esc(stock.desc) + '</p></div></div>' +
            '<div class="chart-quote"><span class="price-big">' + fmtInt(stock.price) + '</span><span class="unit">贡献值</span><span class="change ' + changeDir + '">' + arrow + ' ' + fmtPct(change) + '</span></div>' +
            '</div>' +
            '<div class="chart-wrap"><div class="chart-legend">' +
            '<span class="legend-item"><i class="legend-swatch" aria-hidden="true"></i>股价（收盘）</span>' +
            '<span class="legend-item"><i class="legend-swatch fair" aria-hidden="true"></i>合理价</span>' +
            '<span class="legend-item"><i class="legend-swatch today" aria-hidden="true"></i>今日 D' + state.day + ' · 近 ' + CHART_WINDOW_DAYS + ' 日</span>' +
            '</div>' + buildChartSvg(stock) + '</div>' +
            '<div class="chart-stats">' +
            '<div class="mini-stat"><span>合理价锚</span><strong>' + fmtInt(stock.fair) + '</strong><small>' + gapText + '</small></div>' +
            '<div class="mini-stat"><span>今日合理价预估</span><strong class="' + dirClass(preview.fairMove, 0.00005) + '">' + fmtPct(preview.fairMove) + '</strong><small>预估合理价 ' + fmtInt(preview.fairNext) + ' 贡献值</small></div>' +
            '<div class="mini-stat"><span>行业景气</span><strong>' + fmtInt(stock.heat) + ' <span class="muted" style="font-family:var(--sans);font-size:11px;font-weight:400">/ 100</span></strong><span class="heat-bar' + (stock.heat >= 65 ? ' warm' : '') + '" aria-hidden="true"><i style="width:' + heatWidth + '%"></i></span></div>' +
            '<div class="mini-stat"><span>今日快讯影响</span><strong class="' + dirClass(preview.newsImpact, 0.00005) + '">' + newsText + '</strong><small>' + (Math.abs(preview.newsImpact) < 1e-9 ? '今日暂无该股快讯' : '已计入合理价预估') + '</small></div>' +
            '</div>';
    }

    /* ---------- 防守线 ---------- */

    function resetGuardUi() {
        ui.guard = {
            ticker: null,
            type: 'price',
            pct: String(CONFIG.guardDefaultPct),
            windowDays: String(CONFIG.guardDefaultWindow),
            startDay: ''
        };
        ui.offline = { windowDays: null, pct: null };
    }

    function guardStartDay(stock) {
        const history = stock && Array.isArray(stock.history) ? stock.history : [];
        return history.length ? Math.max(1, history[0].day) : 1;
    }

    function loadGuardForm(ticker, useExisting) {
        const account = state.accounts.you;
        const stock = state.stocks[ticker];
        ui.guard.ticker = ticker;
        const guard = useExisting && account.guards ? account.guards[ticker] : null;
        if (guard) {
            ui.guard.type = guard.type;
            ui.guard.pct = String(guard.pct);
            ui.guard.windowDays = String(guard.windowDays || CONFIG.guardDefaultWindow);
            ui.guard.startDay = String(guard.startDay || guardStartDay(stock));
            return;
        }
        ui.guard.type = 'price';
        ui.guard.pct = String(CONFIG.guardDefaultPct);
        ui.guard.windowDays = String(CONFIG.guardDefaultWindow);
        ui.guard.startDay = String(guardStartDay(stock));
    }

    function ensureGuardForm() {
        const account = state.accounts.you;
        const held = E.STOCK_ORDER.filter(function (ticker) {
            return account.holdings[ticker] > 0;
        });
        if (!held.length) {
            ui.guard.ticker = null;
            return;
        }
        if (held.indexOf(ui.guard.ticker) < 0) loadGuardForm(held[0], true);
    }

    function guardParams() {
        const params = { type: ui.guard.type, pct: Number(String(ui.guard.pct).trim() || NaN) };
        if (ui.guard.type === 'windowHigh') params.windowDays = Number(String(ui.guard.windowDays).trim() || NaN);
        if (ui.guard.type === 'sinceHigh') {
            const raw = String(ui.guard.startDay).trim();
            params.startDay = raw === '' ? undefined : Number(raw);
        }
        return params;
    }

    function guardPreviewHtml(result) {
        if (!result || !result.ok) {
            return '<div class="guard-preview is-error">' + esc(result && result.message ? result.message : '防守参数无效') + '</div>';
        }
        const quote = result.quote;
        let baseLabel;
        if (quote.type === 'price') baseLabel = '设置时现价';
        else if (quote.type === 'windowHigh') baseLabel = '近 ' + quote.windowDays + ' 日高点';
        else baseLabel = '第 ' + quote.startDay + ' 日以来史高';
        return '<div class="guard-preview is-ok">' +
            '<span>' + esc(baseLabel) + ' <strong>' + fmtPrice(quote.base) + '</strong> 贡献值</span>' +
            '<span>触发价 <strong>≤ ' + fmtPrice(quote.trigger) + '</strong> 贡献值（按收盘价）</span></div>';
    }

    function updateGuardPreview() {
        if (!ui.guard.ticker) return;
        const result = E.previewGuard(state, ui.guard.ticker, guardParams());
        const preview = byId('guard-preview');
        if (preview) preview.innerHTML = guardPreviewHtml(result);
        const save = byId('guard-save');
        if (save) save.disabled = !result.ok;
    }

    function offlineValues() {
        const off = state.accounts.you.offlineProtection || {
            windowDays: CONFIG.guardDefaultWindow,
            pct: CONFIG.guardDefaultPct
        };
        return {
            windowDays: ui.offline.windowDays === null ? String(off.windowDays) : String(ui.offline.windowDays),
            pct: ui.offline.pct === null ? String(off.pct) : String(ui.offline.pct)
        };
    }

    function offlineGuardHtml(account) {
        const off = account.offlineProtection || {
            enabled: true,
            windowDays: CONFIG.guardDefaultWindow,
            pct: CONFIG.guardDefaultPct
        };
        const values = offlineValues();
        return '<div class="guard-offline">' +
            '<div class="guard-subhead"><div><strong>离线默认保护</strong><small>自动运行 / 离线收盘时兜底</small></div>' +
            '<button type="button" class="guard-switch' + (off.enabled ? ' is-on' : '') + '" role="switch" aria-checked="' + (off.enabled ? 'true' : 'false') + '" data-action="toggle-offline-protection"><i aria-hidden="true"></i><span>' + (off.enabled ? '已启用' : '未启用') + '</span></button></div>' +
            '<div class="guard-params">' +
            '<label for="offline-window">近 <input id="offline-window" type="text" inputmode="numeric" autocomplete="off" maxlength="2" value="' + esc(values.windowDays) + '"> 日高点</label>' +
            '<label for="offline-pct">回撤 <input id="offline-pct" type="text" inputmode="numeric" autocomplete="off" maxlength="2" value="' + esc(values.pct) + '"> % 卖出</label>' +
            '<button type="button" class="btn btn-small btn-ghost guard-save-offline" data-action="save-offline-protection">保存参数</button>' +
            '</div>' +
            '<p class="guard-note">默认开启。只在自动运行或离线收盘时，对没有个股防守线的持仓生效；手动收盘不触发。触发后按收盘价清仓，自动运行冷静 5 个交易日不买回。</p>' +
            '</div>';
    }

    function guardEditorHtml(account, stock) {
        const ticker = stock.ticker;
        const guard = account.guards ? account.guards[ticker] : null;
        const type = ui.guard.type;
        const types = [
            ['price', '相对现价'],
            ['windowHigh', '近 N 日高点'],
            ['sinceHigh', '起点史高']
        ];
        const typeButtons = types.map(function (entry) {
            const active = type === entry[0];
            return '<button type="button" class="guard-type-btn' + (active ? ' is-active' : '') + '" data-action="guard-type" data-value="' + entry[0] + '" aria-pressed="' + (active ? 'true' : 'false') + '">' + entry[1] + '</button>';
        }).join('');

        let fields = '';
        if (type === 'windowHigh') {
            fields += '<label class="guard-field" for="guard-window"><span>观察窗口（交易日）</span><input id="guard-window" type="text" inputmode="numeric" autocomplete="off" maxlength="2" value="' + esc(ui.guard.windowDays) + '"></label>';
        } else if (type === 'sinceHigh') {
            const earliest = guardStartDay(stock);
            fields += '<label class="guard-field" for="guard-start"><span>起点（交易日）</span><input id="guard-start" type="text" inputmode="numeric" autocomplete="off" maxlength="7" value="' + esc(ui.guard.startDay) + '"><em class="guard-range">可设 D' + earliest + '–D' + state.day + '</em></label>';
        }
        fields += '<label class="guard-field" for="guard-pct"><span>回撤幅度（%）</span><input id="guard-pct" type="text" inputmode="numeric" autocomplete="off" maxlength="2" value="' + esc(ui.guard.pct) + '"></label>';

        const result = E.previewGuard(state, ticker, guardParams());
        const cooldown = E.getGuardCooldownUntil(state, 'you', ticker);
        return '<div class="guard-editor">' +
            '<div class="guard-editor-head"><strong>' + stock.glyph + ' ' + esc(stock.name) + ' · 个股线</strong>' +
            (guard ? '<button type="button" class="link-btn danger" data-action="guard-remove" data-ticker="' + ticker + '">移除</button>' : '') + '</div>' +
            '<div class="guard-types" role="group" aria-label="个股防守线类型">' + typeButtons + '</div>' +
            '<div class="guard-fields">' + fields + '</div>' +
            '<div id="guard-preview" aria-live="polite">' + guardPreviewHtml(result) + '</div>' +
            (cooldown ? '<p class="guard-note guard-cooldown">该股处于防守冷静期（至 D' + cooldown + '）：自动运行暂不建设或买回，仍可手动操作。</p>' : '') +
            '<button type="button" class="btn btn-primary btn-block" id="guard-save" data-action="guard-save"' + (result.ok ? '' : ' disabled') + '>' + (guard ? '更新个股防守线' : '保存个股防守线') + '</button>' +
            '</div>';
    }

    function renderGuard() {
        const container = byId('guard-card');
        if (!container) return;
        const account = state.accounts.you;
        const held = E.STOCK_ORDER.filter(function (ticker) {
            return account.holdings[ticker] > 0;
        });
        ensureGuardForm();
        const guardCount = held.filter(function (ticker) {
            return !!(account.guards && account.guards[ticker]);
        }).length;
        const off = account.offlineProtection || { enabled: true };
        const head = '<div class="card-head"><div><div class="eyebrow small">PROTECTION</div><h2 id="guard-heading">防守线</h2>' +
            '<p class="card-sub">只按收盘价保护，不预测涨跌；触发后按当日收盘价清仓该股，不保证不亏。</p></div>' +
            '<span class="pill">已设 ' + guardCount + ' / ' + held.length + '</span></div>';

        let body = '';
        if (!held.length) {
            body = '<div class="guard-section-head"><strong>个股防守线</strong><span>每次收盘生效（手动 / 自动）</span></div>' +
                '<div class="guard-empty">先持有股票，再为它设个股防守线：相对现价回撤，或从近 N 日 / 起点以来高点回撤。关闭上方默认保护后，自动收盘将不再自动卖出未设个股线的持仓。</div>';
        } else {
            const rows = held.map(function (ticker) {
                const stock = state.stocks[ticker];
                const guard = account.guards ? account.guards[ticker] : null;
                let status;
                let statusCls = '';
                if (guard) {
                    const quote = E.getGuardQuote(state, ticker, guard);
                    status = E.describeGuard(guard) + (quote ? ' · ≤ ' + fmtPrice(quote.trigger) : '');
                    statusCls = ' is-on';
                } else if (off.enabled) {
                    status = '自动收盘用离线默认保护';
                    statusCls = ' is-offline';
                } else {
                    const cooldown = E.getGuardCooldownUntil(state, 'you', ticker);
                    status = cooldown ? '防守冷静至 D' + cooldown : '未设个股线';
                    statusCls = cooldown ? ' is-cd' : '';
                }
                const selected = ticker === ui.guard.ticker;
                return '<button type="button" class="guard-stock' + (selected ? ' is-selected' : '') + '" data-action="guard-select" data-ticker="' + ticker + '" aria-pressed="' + (selected ? 'true' : 'false') + '">' +
                    '<span class="stock-glyph tiny" style="--glyph-color:' + stock.color + '" aria-hidden="true">' + stock.glyph + '</span>' +
                    '<span class="guard-stock-text"><strong>' + esc(stock.name) + '<em>持仓 ' + fmtInt(account.holdings[ticker]) + ' 股</em></strong>' +
                    '<small class="' + statusCls.trim() + '">' + esc(status) + '</small></span></button>';
            }).join('');
            body = '<div class="guard-section-head"><strong>个股防守线</strong><span>每次收盘生效（手动 / 自动）</span></div>' +
                '<div class="guard-stock-list">' + rows + '</div>' +
                guardEditorHtml(account, state.stocks[ui.guard.ticker]);
        }

        container.innerHTML = head + offlineGuardHtml(account) + body +
            '<p class="card-foot">收盘顺序：先成交今日普通委托 → 更新收盘价 → 检查防守线。防守卖出按收盘价计 0.6% 手续费；触发后自动运行冷静 5 个交易日。</p>';
    }

    /* ---------- 持仓 ---------- */

    function renderPortfolio() {
        const container = byId('portfolio-card');
        if (!container) return;
        const account = state.accounts.you;
        const held = E.STOCK_ORDER.filter(function (ticker) {
            return account.holdings[ticker] > 0;
        });
        const holdingsValue = E.getHoldingsValue(state, 'you');
        const unrealized = holdingsValue - totalCostBasis(account);
        const realized = account.realizedPnl;

        const head = '<div class="card-head"><div><div class="eyebrow small">PORTFOLIO</div><h2 id="portfolio-heading">我的持仓</h2><p class="card-sub">市值按最新收盘价计算；浮动盈亏未扣未来卖出费用。</p></div>' +
            '<div class="portfolio-head-right">' +
            '<span class="portfolio-fig"><span>持仓市值</span><strong>' + fmtInt(holdingsValue) + '</strong></span>' +
            '<span class="portfolio-fig"><span>浮动盈亏</span><strong class="' + dirClass(unrealized, 0.5) + '">' + fmtSigned(unrealized) + '</strong></span>' +
            '<span class="portfolio-fig"><span>已实现盈亏</span><strong class="' + dirClass(realized, 0.5) + '">' + fmtSigned(realized) + '</strong></span>' +
            '</div></div>';

        if (!held.length) {
            container.innerHTML = head +
                '<div class="empty-state"><div class="empty-icon" aria-hidden="true">▦</div><strong>还没有持仓</strong><span>从行情里选一只股票，先看快讯与合理价，再用交易台下单。</span>' +
                '<button type="button" class="btn btn-small btn-ghost" data-action="select-stock" data-ticker="REDS">看看红石智造</button></div>';
            return;
        }

        const rows = held.map(function (ticker) {
            const stock = state.stocks[ticker];
            const qty = account.holdings[ticker];
            const basis = account.costBasis[ticker];
            const marketValue = qty * stock.price;
            const pnl = marketValue - basis;
            const average = basis / qty;
            const frozen = account.reservedShares[ticker];
            return '<button type="button" class="holding-row" data-action="select-stock" data-ticker="' + ticker + '" title="点击切换至 ' + esc(stock.name) + '">' +
                '<span class="holding-stock"><span class="stock-glyph tiny" style="--glyph-color:' + stock.color + '" aria-hidden="true">' + stock.glyph + '</span>' +
                '<span class="holding-stock-text"><strong>' + esc(stock.name) + '</strong><small>' + ticker + (frozen > 0 ? ' · 冻结 ' + fmtInt(frozen) + ' 股' : '') + '</small></span></span>' +
                '<span class="money">' + fmtInt(qty) + '</span>' +
                '<span class="money">' + average.toFixed(2) + '</span>' +
                '<span class="money">' + fmtInt(stock.price) + '</span>' +
                '<span class="money">' + fmtInt(marketValue) + '</span>' +
                '<span class="money ' + dirClass(pnl, 0.5) + '">' + fmtSigned(pnl) + '</span>' +
                '</button>';
        }).join('');

        container.innerHTML = head +
            '<div class="table-scroll"><div class="portfolio-grid">' +
            '<div class="holding-head"><span>股票</span><span class="num">持仓</span><span class="num">成本/股</span><span class="num">现价</span><span class="num">市值</span><span class="num">浮动盈亏</span></div>' +
            rows +
            '</div></div>' +
            '<p class="table-note">成本/股 = 持仓成本（含买入手续费）÷ 持股数；点击任意持仓可切换图表与交易台，在「防守线」里为持仓设保护。</p>';
    }

    /* ---------- 交易台 ---------- */

    function getTradeView() {
        const stock = state.stocks[ui.selectedTicker];
        const account = state.accounts.you;
        const side = ui.trade.side;
        const qty = parsePositiveInt(ui.trade.qty);
        const available = account.holdings[stock.ticker] - account.reservedShares[stock.ticker];
        const pendingBuy = state.orders.filter(function (order) {
            return order.owner === 'you' && order.side === 'buy' && order.ticker === stock.ticker;
        }).reduce(function (sum, order) {
            return sum + order.qty;
        }, 0);
        const room = CONFIG.maxPosition - account.holdings[stock.ticker] - pendingBuy;
        const view = {
            stock: stock,
            side: side,
            qty: qty,
            quote: null,
            maxQty: 0,
            available: available,
            room: room,
            errors: [],
            canSubmit: false
        };

        if (qty === null) view.errors.push('数量须为正整数');

        if (side === 'buy') {
            view.maxQty = E.getMaxBuyQty(state, 'you', stock.ticker);
            if (qty !== null) {
                if (qty > CONFIG.maxPosition) {
                    view.errors.push('单只股票最多持有 ' + CONFIG.maxPosition + ' 股');
                } else if (qty > room) {
                    view.errors.push('超出单股持仓上限，最多还可买 ' + fmtInt(Math.max(0, room)) + ' 股');
                }
                view.quote = E.computeBuyReserve(stock.price, qty);
                if (view.quote.reserve > account.cash) {
                    view.errors.push('可用贡献值不足：本单需要冻结 ' + fmtInt(view.quote.reserve) + ' 贡献值');
                }
            }
        } else if (qty !== null && qty > available) {
            view.errors.push('可卖持仓不足：当前可卖 ' + fmtInt(Math.max(0, available)) + ' 股');
        }

        view.canSubmit = view.errors.length === 0;
        return view;
    }

    function previewHtml(view) {
        if (view.errors.length) {
            return '<div class="preview-warning">' + esc(view.errors[0]) + '</div>' +
                '<p class="preview-hint">调整数量后再试；完整规则见「玩法说明」。</p>';
        }
        const stock = view.stock;
        const qty = view.qty;
        if (view.side === 'buy') {
            const quote = view.quote;
            return '<div class="preview-top"><span>冻结贡献值（按明日涨停上限）</span><strong>' + fmtInt(quote.reserve) + ' 贡献值</strong></div>' +
                '<div class="preview-line"><span>按涨停上限 ' + fmtInt(quote.fillBasis) + ' 计</span><span>' + fmtInt(quote.gross) + ' 贡献值</span></div>' +
                '<div class="preview-line"><span>手续费上限</span><span>' + fmtInt(quote.fee) + ' 贡献值</span></div>' +
                '<p class="preview-note">今日收盘统一成交，按实际收盘价扣款并退回多冻结部分；最多可买 ' + fmtInt(view.maxQty) + ' 股。</p>';
        }
        return '<div class="preview-top"><span>冻结持仓</span><strong>' + fmtInt(qty) + ' 股</strong></div>' +
            '<div class="preview-line"><span>可卖持仓（含本单）</span><span>' + fmtInt(view.available) + ' 股</span></div>' +
            '<div class="preview-line"><span>今日收盘统一成交</span><span>估算手续费 约 ' + fmtInt(E.feeFor(stock.price * qty)) + ' 贡献值</span></div>' +
            '<p class="preview-note">实际手续费按今日收盘成交额 0.6% 计算；收盘前可撤单。</p>';
    }

    function updateTradePreview() {
        const view = getTradeView();
        const preview = byId('trade-preview');
        if (preview) preview.innerHTML = previewHtml(view);
        const button = byId('trade-submit');
        if (button) {
            button.disabled = !view.canSubmit;
            button.textContent = '提交今日' + sideLabel(view.side) + '单';
        }
        const available = byId('qty-available');
        if (available) {
            if (view.side === 'buy') {
                available.textContent = '最多可买 ' + fmtInt(view.maxQty) + ' 股';
            } else {
                available.textContent = '可卖 ' + fmtInt(Math.max(0, view.available)) + ' 股';
            }
        }
    }

    function renderTrade() {
        const container = byId('trade-card');
        if (!container) return;
        const stock = state.stocks[ui.selectedTicker];
        const disabled = '';
        const side = ui.trade.side;

        container.innerHTML =
            '<div class="trade-head"><div><div class="eyebrow small">TRADE DESK</div><h2 id="trade-heading">交易台</h2>' +
            '<div class="trade-ticker"><span>' + stock.ticker + ' · ' + esc(stock.sector) + '</span><span class="muted">现价</span><strong>' + fmtInt(stock.price) + '</strong></div></div>' +
            '<span class="stock-glyph" style="--glyph-color:' + stock.color + '" aria-hidden="true">' + stock.glyph + '</span></div>' +
            '<div class="segmented side-toggle" role="group" aria-label="买卖方向">' +
            '<button type="button" class="seg-btn side-buy' + (side === 'buy' ? ' is-active' : '') + '" data-action="trade-side" data-value="buy" aria-pressed="' + (side === 'buy' ? 'true' : 'false') + '"' + disabled + '>买入</button>' +
            '<button type="button" class="seg-btn side-sell' + (side === 'sell' ? ' is-active' : '') + '" data-action="trade-side" data-value="sell" aria-pressed="' + (side === 'sell' ? 'true' : 'false') + '"' + disabled + '>卖出</button></div>' +
            '<div class="field-label">订单类型</div>' +
            '<div class="fixed-order-type"><strong>今日收盘单</strong><span>按今日收盘价统一成交，收盘前可撤单</span></div>' +
            '<p class="type-hint">小服版只保留一种订单：今天提交、今天收盘成交；不设限价与止损。</p>' +
            '<div class="qty-field"><div class="field-top"><label for="qty-input">数量</label><span id="qty-available">最多可买 --</span></div>' +
            '<div class="qty-control"><button type="button" data-action="qty-step" data-value="-10" aria-label="数量减少 10 股"' + disabled + '>−</button>' +
            '<input id="qty-input" type="text" inputmode="numeric" autocomplete="off" maxlength="7" value="' + esc(ui.trade.qty) + '"' + disabled + '>' +
            '<button type="button" data-action="qty-step" data-value="10" aria-label="数量增加 10 股"' + disabled + '>+</button></div>' +
            '<div class="quick-row"><button type="button" class="quick-chip" data-action="qty-set" data-value="ten"' + disabled + '>10 股</button>' +
            '<button type="button" class="quick-chip" data-action="qty-set" data-value="half"' + disabled + '>半仓</button>' +
            '<button type="button" class="quick-chip" data-action="qty-set" data-value="max"' + disabled + '>最大</button></div></div>' +
            '<div class="trade-preview" id="trade-preview" aria-live="polite"></div>' +
            '<button type="button" class="btn btn-primary btn-block" id="trade-submit" data-action="submit-order">提交今日买单</button>' +
            '<p class="trade-foot">只在今日收盘成交 · 系统商会照单成交 · 手续费 0.6% · 收盘前可撤单</p>';

        updateTradePreview();
    }

    function renderOrders() {
        const container = byId('orders-card');
        if (!container) return;
        const mine = state.orders.filter(function (order) {
            return order.owner === 'you';
        }).slice().sort(function (a, b) {
            return b.id - a.id;
        });
        let body;
        if (!mine.length) {
            const note = '今天还没有委托。收盘前可随时撤单；今日收盘统一成交后，下一交易日需重新提交。';
            body = '<div class="empty-state"><div class="empty-icon" aria-hidden="true">◇</div><strong>今天还没有委托</strong><span>' + note + '</span></div>';
        } else {
            body = '<div class="order-list">' + mine.map(function (order) {
                const stock = state.stocks[order.ticker];
                const condition = E.getOrderConditionText(order);
                const validText = '今日收盘成交';
                const frozenText = order.side === 'buy'
                    ? '冻结 ' + fmtInt(order.reserve) + ' 贡献值'
                    : '冻结 ' + fmtInt(order.qty) + ' 股';
                return '<article class="order-item">' +
                    '<div class="order-top"><span class="side-tag ' + order.side + '">' + sideLabel(order.side) + '</span>' +
                    '<span class="type-tag">收盘单</span><strong>' + esc(stock.name) + '</strong><span class="order-id">#' + order.id + '</span></div>' +
                    '<div class="order-main"><span>' + fmtInt(order.qty) + ' 股 @ ' + condition + '</span><span>' + fmtInt(stock.price) + ' 现价</span></div>' +
                    '<div class="order-foot"><span>' + validText + ' · ' + frozenText + '</span>' +
                    '<button type="button" class="link-btn danger" data-action="cancel-order" data-id="' + order.id + '">撤单</button></div>' +
                    '</article>';
            }).join('') + '</div>';
        }
        container.innerHTML =
            '<div class="card-head"><div><div class="eyebrow small">TODAY ORDERS</div><h2 id="orders-heading">今日委托</h2></div><span class="pill">' + mine.length + ' 笔</span></div>' +
            body;
    }

    /* ---------- 交易与事件 ---------- */

    function renderActivity() {
        const container = byId('activity-card');
        if (!container) return;
        const iconText = { buy: '买', sell: '卖', guard: '守', expire: '撤', start: '始' };
        const items = state.activity.map(function (entry) {
            const hasAmount = (entry.kind === 'buy' || entry.kind === 'sell' || entry.kind === 'guard') && typeof entry.amount === 'number';
            const amountCls = entry.amount > 0 ? 'in' : 'out';
            return '<div class="activity-row">' +
                '<span class="day-tag">D' + entry.day + '</span>' +
                '<span class="act-icon ' + entry.kind + '" aria-hidden="true">' + (iconText[entry.kind] || '·') + '</span>' +
                '<div class="act-main"><strong>' + esc(entry.title) + '</strong><p>' + esc(entry.detail || '') + '</p></div>' +
                '<span class="act-amount ' + amountCls + '">' + (hasAmount ? fmtSigned(entry.amount) : '') + '</span></div>';
        }).join('');
        container.innerHTML =
            '<div class="card-head"><div><div class="eyebrow small">ACTIVITY</div><h2 id="activity-heading">交易与事件</h2><p class="card-sub">你的成交、防守卖出与开市记录；4 位模拟乡邻的成交与逐日共建不逐条列出。</p></div><span class="pill">' + state.activity.length + ' 条记录</span></div>' +
            '<div class="activity-list">' + items + '</div>';
    }

    function renderAll() {
        renderTopbar();
        renderHero();
        renderLongRunStrip();
        renderNews();
        renderBuild();
        renderLeaderboard();
        renderMarket();
        renderChart();
        renderPortfolio();
        renderTrade();
        renderOrders();
        renderGuard();
        renderActivity();
    }

    /* ---------- 弹层 ---------- */

    function rulesModalHtml() {
        return '<h2 id="modal-title">玩法说明</h2>' +
            '<p class="modal-lead">这是给小服玩的长期股市小游戏：你与 4 位风格不同的模拟乡邻同场，共 <strong>5 位参与者</strong>。不需要足够的真人对手盘——系统商会按今日收盘价照单成交；系统不预测涨跌，风险靠你自己的防守线控制。离线 Demo 无需注册或联网；记账单位是模组里的<strong>贡献值</strong>。</p>' +
            '<h3>为什么这样改</h3>' +
            '<ul>' +
            '<li><strong>不为凑人数造 Bot：</strong>小服活跃玩家可能只有十来人，同时在线更少；真人驱动的订单簿会又薄又假。这里只留 4 位模拟乡邻作风格对照与全服共建，不假装他们代表真实玩家。</li>' +
            '<li><strong>只有一种订单：</strong>每天提交“今日收盘单”，收盘统一成交。限价、跨日挂单、做市深度都去掉，不制造虚假订单簿；保护由收盘后的“防守线”触发（见下），不靠预测挂单。</li>' +
            '<li><strong>乡邻会共建：</strong>4 位模拟乡邻每天各投入 3 次建设（每次 +2 景气），和你的 3 次一起计入同一份全服景气，最高 95；他们的成交与共建不逐条展示。</li>' +
            '</ul>' +
            '<h3>贡献值与账户</h3>' +
            '<ul>' +
            '<li><strong>离线 Demo：</strong>期初 10,000 贡献值只存在本机浏览器，不读写模组账户；模拟乡邻不创建真实贡献值账户。10,000 约等于连续签到 87 周的收入，<strong>不是新人真实余额，也不是正式服默认值</strong>。</li>' +
            '<li><strong>真实贡献值怎么来：</strong>按模组默认值，新账户从 0 开始；每日签到需当天累计在线满 600 秒，7 日奖励 10/10/10/10/15/25/25（合计 115，漏签重开）；活动签到每活动每人一次；行业建设度奖励按默认 1/250 权重、主服每 300 秒、仅正向增量发放，全部走贡献值流水。本玩法不新增奖励，也不发币。</li>' +
            '<li><strong>正式服怎么接（尚未实现）：</strong>长期运行、不重置、不补发真实贡献值。上线前必须先按真实收入重定发行价与交易单位，或让玩家从真实可用余额中自选并<strong>冻结一笔长期经营预算 B</strong>（非赠送，持续使用，退出或结清时退回）；榜单可同时展示总资产与相对期初的累计收益率 (终值 − B) / B，并按累计收益率、最大回撤等长期指标比较。Demo 的 72–138 股价与 10,000 演示期初不能照搬。</li>' +
            '<li><strong>买卖、流水与净增发：</strong>买入支付与 0.6% 手续费消耗贡献值，卖出净额由系统增发入账；委托冻结、成交差额与撤单退款都要记幂等流水，且不计历史总收入（参照 <code>/stock</code>）。系统商会不创造真人对家，所以正式上线须测算并设单日、单玩家及全服累计兑付/预算上限；现有 <code>/stock</code> 的 2% 不叠加。</li>' +
            '<li><strong>共存原则：</strong>现有 <code>/stock</code> 是即时交易。正式上线时建议用本玩法替换其交易入口，而不是让两套不同价格的市场同时消耗同一种贡献值。</li>' +
            '</ul>' +
            '<h3>长期怎么玩</h3>' +
            '<p class="modal-lead">不设赛季，也不设最后一个交易日：交易日持续累计（D1、D2……），没有收官结算，也不会自动重置。排行榜始终按<strong>累计收益率</strong>实时排名；Demo 的「重置演示」只是清空本地存档的入口，不是赛季轮换。</p>' +
            '<h3>每天做什么</h3>' +
            '<div class="rule-grid">' +
            '<div class="rule-box"><strong>1 · 看快讯</strong><span>每天一好一坏两条消息，只在当日收盘计入合理价。</span></div>' +
            '<div class="rule-box"><strong>2 · 共建行业</strong><span>你每天 3 次，每次自选一个行业景气 +2；4 位乡邻也各投入 3 次，全服共享同一份景气（上限 95）。</span></div>' +
            '<div class="rule-box"><strong>3 · 提交今日单</strong><span>选好股票、方向和数量，点“提交今日买单/卖单”；今日收盘前可撤单，不保留到明天。</span></div>' +
            '<div class="rule-box"><strong>4 · 收盘结算</strong><span>所有今日委托按统一收盘价全部成交，系统商会接单；随后更新价格与排名，进入下一交易日。</span></div>' +
            '</div>' +
            '<h3>自动运行</h3>' +
            '<ul>' +
            '<li><strong>系统托管：</strong>点击“自动运行”后，系统接管你的账户：按“估值差 + 当日合理价预估变化 × 0.8”给 6 只股票评分（跳过防守冷静期股票），先把 3 次建设投给评分靠前的行业，卖出不在前 2 的持仓，再用建仓前可用贡献值的 32% 分别提交今日买单加仓前 2 名；随后按固定间隔自动收盘并进入下一交易日，不设终点，直到你暂停或手动接管。自动收盘会启用“离线默认保护”。</li>' +
            '<li><strong>随时接管：</strong>自动运行复用普通的下单、0.6% 手续费、冻结与收盘规则，不会额外赠送贡献值。可随时暂停或点“立即收盘”；进行手动操作（包括调整防守设置）、打开玩法说明或重置弹窗时会自动暂停，可随时恢复。首次打开演示默认自动运行（之后沿用上次选择）；地址加 <code>?auto=0</code> 可手动游玩，加 <code>?autoMs=2000</code> 可调整每个交易日的间隔（30–60000 毫秒）。</li>' +
            '</ul>' +
            '<h3>价格是怎么来的</h3>' +
            '<ul>' +
            '<li><strong>合理价锚：</strong>初始等于发行价；景气 50 为中性，按偏离度与个股 beta 推动合理价移动；今日快讯带来约 ±4.5% 至 ±7.5% 的影响。</li>' +
            '<li><strong>收盘价：</strong>向新的合理价靠拢，并叠加每只股票不同的小幅随机波动；相对昨收单日最多 ±10%，最低 5 贡献值。</li>' +
            '<li><strong>估值差：</strong>折价表示合理价高于现价，溢价表示合理价低于现价。它只是估值参考，不保证次日涨跌。</li>' +
            '<li><strong>系统商会：</strong>只保证今日收盘单按统一收盘价成交，不预测涨跌，也不是无限资金托底；长期指数可能持续上行，不代表真实投资收益。</li>' +
            '</ul>' +
            '<h3>今日收盘单</h3>' +
            '<table class="modal-table"><thead><tr><th>方向</th><th>怎么提交</th><th>成交与冻结</th></tr></thead><tbody>' +
            '<tr><td>买入</td><td>选择股票，填写数量并提交；“半仓/最大”按可用贡献值计算</td><td>今日收盘必成交；按明日涨停上限冻结贡献值（含手续费上限），收盘按实际成交额扣款并退回多冻结部分</td></tr>' +
            '<tr><td>卖出</td><td>选择股票与可卖数量并提交</td><td>今日收盘必成交；提交后立即冻结对应股数，收盘后净额入账</td></tr>' +
            '</tbody></table>' +
            '<h3>防守线：只保护，不预测</h3>' +
            '<ul>' +
            '<li><strong>触发方式：</strong>防守线不猜明天涨跌，也不保证不亏。每个交易日收盘价算出后，只有当收盘价跌到触发价或更低，才按<strong>当日收盘价</strong>卖出该股全部剩余持仓，扣 0.6% 手续费并记入“交易与事件”。可能卖在低点后反弹，但不会因为没看盘而一直扛下去。</li>' +
            '<li><strong>个股防守线（手动 / 自动收盘都生效）：</strong>持仓时可给每只股票设一条，回撤幅度为 1%–50% 的整数。三种基准：① 相对设置时现价回撤；② 近 5–60 个交易日最高收盘价回撤；③ 从指定交易日（限历史窗口内）以来最高收盘价回撤。改设置会换成新的基准/峰值起点。</li>' +
            '<li><strong>离线默认保护（默认开启，可关闭）：</strong>默认“近 20 日高点回撤 12% 卖出”（窗口 5–60 日、回撤 1%–50% 可改）。只在<strong>自动运行或离线收盘</strong>时，对没有自定义个股防守线的持仓生效；<strong>手动点收盘不触发默认保护</strong>，只检查个股防守线。</li>' +
            '<li><strong>触发顺序与冷静期：</strong>先成交今日普通收盘单 → 更新收盘价与历史 → 检查防守线。普通卖单已清仓则不再重复卖；若还有剩余持股，防守线卖出剩余全部。触发后该股进入 5 个交易日冷静期，自动运行期间不建设、不买回，仍可手动操作；冷静期结束后自动运行可再次买入。离线默认保护触发时也会进入冷静期，但不会冻结已有持仓或限制手动交易。</li>' +
            '<li><strong>随时调整：</strong>可随时设置、修改或移除个股防守线；改设置本身不会下单或冻结贡献值。清仓后该股防守线自动移除，离线默认保护与冷静记录随存档保留。</li>' +
            '</ul>' +
            '<h3>费用与限制</h3>' +
            '<ul>' +
            '<li>手续费 0.6%，按成交额计算并向上取整到 1 贡献值；买入成本包含手续费，卖出时按比例结转成本。</li>' +
            '<li>不设限价单、止损挂单，也没有跨日挂单；未撤的今日单在当日收盘一律成交。防守线是收盘后的条件卖出规则，不是止损挂单，不保证成交价优于触发价。</li>' +
            '<li>不做空、不借钱；单只股票最多持有 2,000 股（含未成交买单）；离线 Demo 全员期初 10,000 贡献值，仅供离线验证；正式服不补发真实贡献值，建议让玩家冻结自选长期预算并按累计收益率等长期指标排行，不能照搬 Demo 的 10,000 与 72–138 股价。</li>' +
            '<li>长期滚动保存：本地存档保留最近 180 个交易日的行情、指数与净值历史，活动记录保留最近 80 条，当前快讯保留最近 4 个交易日；账户贡献值、持仓、今日委托、个股防守线、冷静期、离线默认保护、累计成交笔数与累计手续费不会被清理。旧版存档会先撤销旧挂单并解冻，再切换为小服版；缺少防守字段的旧存档按默认保护开启补齐。</li>' +
            '<li>4 位模拟乡邻只提交今日收盘单，不读写真实贡献值账户；他们和你面对同样的价格、费用与交易规则，但不需要真人对手盘。</li>' +
            '</ul>' +
            '<p class="modal-note">颜色沿用 A 股习惯：红涨绿跌。本 Demo 为离线单机模拟，不连接任何 MC 服务器，也不代表真实投资收益。</p>' +
            '<div class="modal-actions"><button type="button" class="btn btn-primary" data-action="close-modal" data-autofocus>知道了</button></div>';
    }

    function closeConfirmHtml() {
        const myOrders = state.orders.filter(function (order) {
            return order.owner === 'you';
        }).length;
        const account = state.accounts.you;
        const guardCount = E.STOCK_ORDER.filter(function (ticker) {
            return account.holdings[ticker] > 0 && account.guards && account.guards[ticker];
        }).length;
        return '<h2 id="modal-title">第 ' + state.day + ' 日收盘确认</h2>' +
            '<p class="modal-lead">收盘后今日价格、订单与排名都会更新，且不能撤回；交易日会继续累计，不设终点。</p>' +
            '<ul class="confirm-list">' +
            '<li><span>01</span><div>合理价按今日景气与快讯更新，收盘价随之波动（单日最多 ±10%）。</div></li>' +
            '<li><span>02</span><div>你当前有 <strong>' + myOrders + ' 笔</strong>今日委托，将在收盘时按统一收盘价全部成交；持仓中有 <strong>' + guardCount + ' 只</strong>设了个股防守线，收盘后会按规则检查。</div></li>' +
            '<li><span>03</span><div>手动收盘只检查个股防守线，离线默认保护不触发；收盘后进入第 ' + (state.day + 1) + ' 个交易日，并重置 3 次建设行动。</div></li>' +
            '</ul>' +
            '<div class="modal-actions"><button type="button" class="btn btn-ghost" data-action="close-modal">再想想</button>' +
            '<button type="button" class="btn btn-primary" data-action="confirm-close" data-autofocus>确认收盘</button></div>';
    }

    function resetConfirmHtml() {
        return '<h2 id="modal-title">重置演示并重新开始？</h2>' +
            '<p class="modal-lead">长期经营已推进到第 ' + state.day + ' 个交易日。重置演示会立即清空当前进度，并从第 1 个交易日重新开始。</p>' +
            '<ul class="confirm-list">' +
            '<li><span>01</span><div>仅 Demo：所有模拟参与者重置为 <strong>10,000 贡献值</strong> 演示期初余额，持仓、今日委托、个股防守线与防守冷静记录全部清空，离线默认保护恢复默认开启。</div></li>' +
            '<li><span>02</span><div>6 只股票回到初始发行价，随机种子与今日快讯重新生成，交易日从 D1 重新计数。</div></li>' +
            '<li><span>03</span><div>真实服务器不会因演示重置而补发或扣除玩家贡献值，本演示也不影响模组账户；当前本地存档会被覆盖，无法恢复。</div></li>' +
            '</ul>' +
            '<div class="modal-actions"><button type="button" class="btn btn-ghost" data-action="close-modal">取消</button>' +
            '<button type="button" class="btn btn-primary" data-action="confirm-reset" data-autofocus>确认重置</button></div>';
    }

    function renderModal() {
        let content = '';
        let wide = false;
        if (modalContext.kind === 'rules') {
            content = rulesModalHtml();
            wide = true;
        } else if (modalContext.kind === 'confirm-close') {
            content = closeConfirmHtml();
        } else if (modalContext.kind === 'confirm-reset') {
            content = resetConfirmHtml();
        }
        const root = byId('modal-root');
        if (!content) {
            closeModal();
            return;
        }
        root.innerHTML = '<div class="modal-backdrop"><div class="modal' + (wide ? ' modal-wide' : '') + '" role="dialog" aria-modal="true" aria-labelledby="modal-title" tabindex="-1">' +
            '<button type="button" class="modal-close" data-action="close-modal" aria-label="关闭弹窗">×</button>' + content + '</div></div>';
        modalOpen = true;
        document.body.classList.add('modal-open');
    }

    function openModal(kind, context) {
        modalContext = Object.assign({}, context || {}, { kind: kind });
        lastFocus = document.activeElement;
        renderModal();
        if (!modalOpen) return;
        const focusTarget = byId('modal-root').querySelector('[data-autofocus]') || byId('modal-root').querySelector('.modal');
        if (focusTarget) focusTarget.focus({ preventScroll: true });
    }

    function closeModal() {
        const root = byId('modal-root');
        if (!modalOpen && root && !root.innerHTML) return;
        if (root) root.innerHTML = '';
        modalOpen = false;
        modalContext = {};
        document.body.classList.remove('modal-open');
        const target = lastFocus;
        lastFocus = null;
        if (target && document.contains(target) && typeof target.focus === 'function') {
            target.focus({ preventScroll: true });
        }
    }

    function trapModalFocus(event) {
        const root = byId('modal-root');
        if (!root || !modalOpen) return;
        const focusables = Array.from(root.querySelectorAll('button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'));
        if (!focusables.length) {
            event.preventDefault();
            return;
        }
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        const active = document.activeElement;
        if (event.shiftKey) {
            if (active === first || !root.contains(active)) {
                event.preventDefault();
                last.focus();
            }
        } else if (active === last || !root.contains(active)) {
            event.preventDefault();
            first.focus();
        }
    }

    /* ---------- Toast ---------- */

    function showToast(message, tone, duration) {
        const region = byId('toast-region');
        if (!region) return;
        const toast = document.createElement('div');
        toast.className = 'toast ' + (tone || 'info');
        const dot = document.createElement('span');
        dot.className = 'toast-dot';
        dot.setAttribute('aria-hidden', 'true');
        const text = document.createElement('span');
        text.textContent = message;
        toast.appendChild(dot);
        toast.appendChild(text);
        region.appendChild(toast);
        while (region.children.length > 4) region.removeChild(region.firstElementChild);
        const life = duration || 3600;
        window.setTimeout(function () {
            toast.classList.add('is-leaving');
            window.setTimeout(function () {
                if (toast.parentNode === region) region.removeChild(toast);
            }, 230);
        }, life);
    }

    /* ---------- 自动运行 ---------- */

    function clearAutoTimer() {
        if (ui.auto.timer !== null) {
            window.clearTimeout(ui.auto.timer);
            ui.auto.timer = null;
        }
    }

    function autoPlanSummary(plan) {
        const sells = plan.orders.filter(function (order) {
            return order.side === 'sell';
        }).length;
        const buys = plan.orders.filter(function (order) {
            return order.side === 'buy';
        }).length;
        const parts = [];
        if (plan.builds.length) parts.push('建设 ' + plan.builds.length + ' 次');
        if (sells) parts.push('卖出 ' + sells + ' 只');
        if (buys) parts.push('买入 ' + buys + ' 只');
        if (plan.cancelled) parts.push('撤单 ' + plan.cancelled + ' 笔');
        return parts.length ? '自动计划：' + parts.join(' · ') : '自动计划：今日观望';
    }

    function scheduleAutoClose(delay) {
        clearAutoTimer();
        if (!ui.auto.on) return;
        ui.auto.timer = window.setTimeout(function () {
            ui.auto.timer = null;
            closeDayAuto();
        }, delay);
    }

    function autoTick() {
        ui.auto.timer = null;
        if (!ui.auto.on) return;
        if (ui.auto.plannedDay !== state.day || !ui.auto.lastPlan) {
            const plan = E.prepareAutoDay(state, 'you');
            if (!plan.ok) {
                pauseAutoRun({ render: true, message: plan.message || '自动运行失败，已暂停', tone: 'error' });
                return;
            }
            ui.auto.plannedDay = plan.day;
            ui.auto.lastPlan = plan;
            ui.auto.note = autoPlanSummary(plan) + ' · 随后自动收盘，进入下一交易日';
            saveState();
            renderAll();
        }
        scheduleAutoClose(ui.auto.dayMs);
    }

    function closeDayAuto() {
        ui.auto.timer = null;
        if (!ui.auto.on) return;
        const report = E.closeDay(state, { offline: true });
        if (!report.ok) {
            pauseAutoRun({ render: true, message: report.message || '自动收盘失败，已暂停', tone: 'error' });
            return;
        }
        ui.auto.plannedDay = null;
        ui.auto.lastPlan = null;
        saveState();
        autoTick();
    }

    function startAutoRun(options) {
        const opts = options || {};
        if (!state) return false;
        clearAutoTimer();
        ui.auto.on = true;
        ui.auto.plannedDay = null;
        ui.auto.lastPlan = null;
        ui.auto.note = '';
        writeAutoPreference(true);
        if (!opts.silent) {
            const seconds = (ui.auto.dayMs / 1000).toFixed(1).replace(/\.0$/, '');
            showToast('自动运行已开启：每 ' + seconds + ' 秒推进一个交易日，长期连续运行，可随时暂停接管', 'info', 3600);
        }
        autoTick();
        return true;
    }

    function pauseAutoRun(options) {
        const opts = options || {};
        const wasOn = ui.auto.on;
        clearAutoTimer();
        ui.auto.on = false;
        ui.auto.plannedDay = null;
        ui.auto.lastPlan = null;
        ui.auto.note = '';
        writeAutoPreference(false);
        if (opts.render !== false) renderAll();
        if (opts.message) showToast(opts.message, opts.tone || 'info', opts.duration || 3400);
        return wasOn;
    }

    function toggleAutoRun() {
        if (ui.auto.on) {
            pauseAutoRun({ render: true, message: '自动运行已暂停，可恢复运行或手动接管' });
        } else {
            startAutoRun();
        }
    }

    function autoStepNow() {
        if (!ui.auto.on) return;
        clearAutoTimer();
        closeDayAuto();
    }

    /* ---------- 交互动作 ---------- */

    function selectStock(ticker) {
        if (!state.stocks[ticker]) return;
        if (ui.selectedTicker !== ticker) {
            ui.selectedTicker = ticker;
            ui.trade = { side: 'buy', qty: '10' };
        }
        renderMarket();
        renderChart();
        renderTrade();
    }

    function setQty(value) {
        const qty = Math.max(1, Math.min(100000, Math.floor(Number(value) || 1)));
        ui.trade.qty = String(qty);
        const input = byId('qty-input');
        if (input) input.value = ui.trade.qty;
        updateTradePreview();
    }

    function applyQuickQty(mode) {
        if (mode === 'ten') {
            setQty(10);
            return;
        }
        const view = getTradeView();
        let max = 0;
        if (view.side === 'buy') {
            max = view.maxQty;
        } else {
            max = Math.max(0, view.available);
        }
        if (max <= 0) {
            showToast(view.side === 'buy' ? '当前没有可买的额度，请检查可用贡献值或持仓上限' : '当前没有可卖的持仓', 'error');
            return;
        }
        setQty(mode === 'half' ? Math.max(1, Math.floor(max / 2)) : max);
    }

    function submitTrade() {
        const view = getTradeView();
        if (!view.canSubmit) {
            showToast(view.errors[0] || '订单暂不可提交', 'error');
            return;
        }
        const params = {
            ticker: ui.selectedTicker,
            side: view.side,
            qty: view.qty
        };
        const result = E.placeOrder(state, 'you', params);
        if (!result.ok) {
            showToast(result.message, 'error');
            return;
        }
        saveState();
        renderAll();
        const stock = state.stocks[ui.selectedTicker];
        showToast('已提交今日' + sideLabel(view.side) + '单 #' + result.order.id + '：' + stock.name + ' ' + fmtInt(view.qty) + ' 股，今日收盘统一成交', 'success');
    }

    function closeDayFlow() {
        if (ui.auto.on) pauseAutoRun({ render: false });
        if (modalOpen) closeModal();
        const report = E.closeDay(state);
        if (!report.ok) {
            showToast(report.message, 'error');
            return;
        }
        saveState();
        renderAll();
        const parts = ['第 ' + report.day + ' 日收盘'];
        if (report.fills.length) parts.push('成交 ' + report.fills.length + ' 笔');
        if (report.guardFills && report.guardFills.length) parts.push('防守卖出 ' + report.guardFills.length + ' 只');
        parts.push('资产 ' + fmtSigned(report.equityDelta) + ' 贡献值');
        parts.push('指数 ' + fmtPct(report.indexChangePct));
        showToast(parts.join(' · '), report.equityDelta >= 0 ? 'success' : 'gold', 5200);
    }

    function restartGame() {
        if (modalOpen) closeModal();
        pauseAutoRun({ render: false });
        const seed = Math.floor(Math.random() * 0x7FFFFFFF) + 1;
        state = E.createGame({ seed: seed });
        ui.selectedTicker = 'REDS';
        ui.trade = { side: 'buy', qty: '10' };
        resetGuardUi();
        saveState();
        renderAll();
        showToast('演示已重置：从第 1 个交易日重新开始，自动运行保持关闭', 'gold', 4200);
    }

    function selectGuardStock(ticker) {
        if (!state.stocks[ticker] || state.accounts.you.holdings[ticker] <= 0) return;
        loadGuardForm(ticker, true);
        renderGuard();
    }

    function saveGuard() {
        ensureGuardForm();
        const ticker = ui.guard.ticker;
        if (!ticker) {
            showToast('请先持有股票，再设置个股防守线', 'error');
            return;
        }
        const result = E.setGuard(state, 'you', ticker, guardParams());
        if (!result.ok) {
            showToast(result.message, 'error');
            return;
        }
        saveState();
        loadGuardForm(ticker, true);
        renderAll();
        showToast(state.stocks[ticker].name + ' 防守线已保存：' + E.describeGuard(result.guard) + '，触发价 ≤ ' + fmtPrice(result.quote.trigger) + '；收盘价触及时按收盘价清仓', 'success', 4600);
    }

    function removeGuard(ticker) {
        const target = ticker || ui.guard.ticker;
        if (!target) return;
        const result = E.removeGuard(state, 'you', target);
        if (!result.ok) {
            showToast(result.message, 'error');
            return;
        }
        saveState();
        loadGuardForm(target, false);
        renderAll();
        showToast(result.removed ? state.stocks[target].name + ' 个股防守线已移除' : '该股票本来没有个股防守线', result.removed ? 'success' : 'info');
    }

    function toggleOfflineProtection() {
        const account = state.accounts.you;
        const current = account.offlineProtection || {
            enabled: true,
            windowDays: CONFIG.guardDefaultWindow,
            pct: CONFIG.guardDefaultPct
        };
        const values = offlineValues();
        const result = E.setOfflineProtection(state, 'you', {
            enabled: !current.enabled,
            windowDays: Number(String(values.windowDays).trim() || NaN),
            pct: Number(String(values.pct).trim() || NaN)
        });
        if (!result.ok) {
            showToast(result.message, 'error');
            return;
        }
        ui.offline = { windowDays: null, pct: null };
        saveState();
        renderAll();
        if (result.protection.enabled) {
            showToast('离线默认保护已开启：自动收盘对未设个股线的持仓按近 ' + result.protection.windowDays + ' 日高点回撤 ' + result.protection.pct + '% 清仓', 'success', 4600);
        } else {
            showToast('离线默认保护已关闭：自动收盘不再自动卖出未设个股线的持仓', 'info', 4600);
        }
    }

    function saveOfflineProtection() {
        const account = state.accounts.you;
        const current = account.offlineProtection || {
            enabled: true,
            windowDays: CONFIG.guardDefaultWindow,
            pct: CONFIG.guardDefaultPct
        };
        const values = offlineValues();
        const result = E.setOfflineProtection(state, 'you', {
            enabled: current.enabled,
            windowDays: Number(String(values.windowDays).trim() || NaN),
            pct: Number(String(values.pct).trim() || NaN)
        });
        if (!result.ok) {
            showToast(result.message, 'error');
            return;
        }
        ui.offline = { windowDays: null, pct: null };
        saveState();
        renderAll();
        showToast('离线默认保护参数已保存：近 ' + result.protection.windowDays + ' 日高点回撤 ' + result.protection.pct + '%' + (result.protection.enabled ? '' : '（当前未启用）'), 'success', 4000);
    }

    function handleClick(event) {
        if (event.target && event.target.classList && event.target.classList.contains('modal-backdrop')) {
            closeModal();
            return;
        }
        const target = event.target instanceof Element ? event.target.closest('[data-action]') : null;
        if (!target || target.disabled) return;
        const action = target.dataset.action;
        if (ui.auto.on && MANUAL_PAUSE_ACTIONS.indexOf(action) !== -1) {
            pauseAutoRun({
                render: true,
                message: '自动运行已暂停，当前为手动操作模式',
                duration: 2600
            });
        }

        if (action === 'select-stock') {
            const ticker = target.dataset.ticker;
            const fromRow = target.classList.contains('stock-row');
            selectStock(ticker);
            if (fromRow) {
                const row = document.querySelector('.stock-row.is-selected');
                if (row) row.focus({ preventScroll: true });
            }
        } else if (action === 'open-rules') {
            openModal('rules');
        } else if (action === 'close-modal') {
            closeModal();
        } else if (action === 'toggle-auto') {
            toggleAutoRun();
        } else if (action === 'auto-step-now') {
            autoStepNow();
        } else if (action === 'open-reset') {
            openModal('confirm-reset');
        } else if (action === 'confirm-reset') {
            restartGame();
        } else if (action === 'request-close') {
            openModal('confirm-close');
        } else if (action === 'confirm-close') {
            closeDayFlow();
        } else if (action === 'build-sector') {
            const ticker = target.dataset.ticker;
            const result = E.buildSector(state, ticker);
            if (!result.ok) {
                showToast(result.message, 'error');
                return;
            }
            saveState();
            renderAll();
            showToast(result.message, 'success', 2800);
        } else if (action === 'trade-side') {
            const value = target.dataset.value;
            if (value !== 'buy' && value !== 'sell') return;
            ui.trade.side = value;
            renderTrade();
        } else if (action === 'qty-step') {
            const step = Number(target.dataset.value) || 0;
            const current = parsePositiveInt(ui.trade.qty) || 0;
            setQty(current + step);
        } else if (action === 'qty-set') {
            applyQuickQty(target.dataset.value);
        } else if (action === 'submit-order') {
            submitTrade();
        } else if (action === 'cancel-order') {
            const id = Number(target.dataset.id);
            const result = E.cancelOrder(state, 'you', id);
            if (!result.ok) {
                showToast(result.message, 'error');
                return;
            }
            saveState();
            renderAll();
            showToast('已撤单 #' + id + '，冻结贡献值或股数已解冻', 'success');
        } else if (action === 'guard-select') {
            selectGuardStock(target.dataset.ticker);
        } else if (action === 'guard-type') {
            const value = target.dataset.value;
            if (value !== 'price' && value !== 'windowHigh' && value !== 'sinceHigh') return;
            ui.guard.type = value;
            if (ui.guard.ticker && String(ui.guard.startDay).trim() === '') {
                ui.guard.startDay = String(guardStartDay(state.stocks[ui.guard.ticker]));
            }
            renderGuard();
        } else if (action === 'guard-save') {
            saveGuard();
        } else if (action === 'guard-remove') {
            removeGuard(target.dataset.ticker);
        } else if (action === 'toggle-offline-protection') {
            toggleOfflineProtection();
        } else if (action === 'save-offline-protection') {
            saveOfflineProtection();
        }
    }

    function handleInput(event) {
        const id = event.target && event.target.id;
        if (id === 'qty-input') {
            if (ui.auto.on) {
                pauseAutoRun({ render: false });
                renderHero();
            }
            ui.trade.qty = event.target.value;
            updateTradePreview();
        } else if (id === 'guard-pct' || id === 'guard-window' || id === 'guard-start') {
            if (ui.auto.on) {
                pauseAutoRun({ render: false });
                renderHero();
            }
            if (id === 'guard-pct') ui.guard.pct = event.target.value;
            else if (id === 'guard-window') ui.guard.windowDays = event.target.value;
            else ui.guard.startDay = event.target.value;
            updateGuardPreview();
        } else if (id === 'offline-window' || id === 'offline-pct') {
            if (ui.auto.on) {
                pauseAutoRun({ render: false });
                renderHero();
            }
            if (id === 'offline-window') ui.offline.windowDays = event.target.value;
            else ui.offline.pct = event.target.value;
        }
    }

    function handleKeydown(event) {
        if (event.key === 'Escape' && modalOpen) {
            event.preventDefault();
            closeModal();
        } else if (event.key === 'Tab' && modalOpen) {
            trapModalFocus(event);
        }
    }

    /* ---------- 启动 ---------- */

    function boot() {
        ui.auto.dayMs = autoDayMsFromQuery();
        const saved = readSavedState();
        if (saved) {
            state = saved;
        } else {
            state = E.createGame({ seed: seedFromQuery() });
        }
        if (!state.accounts.you || !state.stocks[ui.selectedTicker]) ui.selectedTicker = E.STOCK_ORDER[0];
        setSaveState(storageWorks ? '进度自动保存' : '当前浏览器无法保存存档', !storageWorks);
        renderAll();
        document.addEventListener('click', handleClick);
        document.addEventListener('input', handleInput);
        document.addEventListener('keydown', handleKeydown);
        const explicitAuto = queryParam('auto');
        if (explicitAuto === '0') {
            writeAutoPreference(false);
        } else if (explicitAuto === '1') {
            startAutoRun({ silent: true });
        } else {
            const pref = readAutoPreference();
            if (pref === true) {
                startAutoRun({ silent: true });
            } else if (pref === null && !saved) {
                startAutoRun({ silent: true });
            }
        }
    }

    boot();
})();
