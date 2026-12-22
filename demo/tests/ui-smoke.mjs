// 方块交易所 Demo 的浏览器端到端冒烟测试（小服 v3）。
// 依赖：Python（起本地静态服务器）与仓库 code/tools 下已安装的 Playwright。
// 运行：node --test demo/tests/ui-smoke.mjs

import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { after, before, test } from 'node:test';

const here = path.dirname(fileURLToPath(import.meta.url));
const projectRoot = path.resolve(here, '..');
const repoRoot = path.resolve(projectRoot, '..');
const shotsDir = path.join(projectRoot, 'docs', 'screenshots');
fs.mkdirSync(shotsDir, { recursive: true });

const requireTool = createRequire(path.join(repoRoot, 'code', 'tools', 'package.json'));
const { chromium } = requireTool('playwright');

const python = process.env.DEMO_PYTHON || 'python';
const browserCandidates = [
    process.env.DEMO_BROWSER,
    'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
    'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe',
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
].filter(Boolean);
const browserPath = browserCandidates.find(function (candidate) {
    return fs.existsSync(candidate);
});
const SEED = '20260601';
const SAVE_KEY = 'block-exchange:long-game:v3';
const SAVE_PREFIX = 'block-exchange:long-game:v';
const PREV_SAVE_KEY = 'block-exchange:long-game:v2';
const LEGACY_SAVE_KEY = 'block-exchange:season:v1';

let serverProcess;
let browser;
let baseURL;

function startServer() {
    return new Promise(function (resolve, reject) {
        const child = spawn(python, ['-u', path.join(projectRoot, 'serve.py'), '--port', '0', '--no-open'], {
            cwd: projectRoot,
            env: { ...process.env, PYTHONIOENCODING: 'utf-8' },
            stdio: ['ignore', 'pipe', 'pipe']
        });
        let stdout = '';
        let stderr = '';
        let settled = false;
        const timer = setTimeout(function () {
            if (settled) return;
            settled = true;
            child.kill();
            reject(new Error('serve.py 启动超时：' + stdout + stderr));
        }, 10000);
        timer.unref();
        child.stdout.setEncoding('utf8');
        child.stdout.on('data', function (chunk) {
            stdout += chunk;
            const match = stdout.match(/http:\/\/127\.0\.0\.1:\d+\//);
            if (match && !settled) {
                settled = true;
                clearTimeout(timer);
                resolve({ child: child, url: match[0] });
            }
        });
        child.stderr.setEncoding('utf8');
        child.stderr.on('data', function (chunk) {
            stderr += chunk;
        });
        child.on('exit', function (code) {
            if (settled) return;
            settled = true;
            clearTimeout(timer);
            reject(new Error('serve.py 提前退出（' + code + '）：' + stdout + stderr));
        });
    });
}

async function newPage(options) {
    const opts = options || {};
    const seed = opts.seed || SEED;
    const params = ['seed=' + encodeURIComponent(seed)];
    const auto = opts.auto === undefined ? false : opts.auto;
    if (auto !== null) params.push('auto=' + (auto ? '1' : '0'));
    if (opts.autoMs) params.push('autoMs=' + opts.autoMs);
    const context = await browser.newContext({
        viewport: opts.viewport || { width: 1440, height: 1000 },
        deviceScaleFactor: opts.deviceScaleFactor || 1,
        locale: 'zh-CN'
    });
    const page = await context.newPage();
    const errors = [];
    page.on('pageerror', function (error) {
        errors.push('pageerror: ' + error.message);
    });
    page.on('console', function (message) {
        if (message.type() === 'error') errors.push('console: ' + message.text());
    });
    await page.goto(baseURL + 'offline.html?' + params.join('&'), { waitUntil: 'load' });
    await page.waitForSelector('.stock-row');
    return { context: context, page: page, errors: errors };
}

async function closePage(opened) {
    await opened.context.close();
    assert.deepEqual(opened.errors, [], '页面不应出现控制台错误或未捕获异常');
}

async function readSaved(page) {
    return page.evaluate(function (prefix) {
        const keys = Object.keys(localStorage).filter(function (name) {
            return name.indexOf(prefix) === 0;
        }).sort().reverse();
        return keys.length ? JSON.parse(localStorage.getItem(keys[0])) : null;
    }, SAVE_PREFIX);
}

function playerOrders(state) {
    return state.orders.filter(function (order) {
        return order.owner === 'you';
    });
}

function assertNoSeasonFields(state, label) {
    assert.equal(state.version, 3, label + '：版本应为 v3');
    assert.equal('phase' in state, false, label + '：不应再有赛季阶段');
    assert.equal('seasonDays' in state, false, label + '：不应再有赛季天数');
    assert.equal('finalStandings' in state, false, label + '：不应再有收官榜单');
}

function assertTodayMarketOrders(state, label) {
    for (const order of state.orders) {
        assert.equal(order.type, 'market', label + '：只应存在今日收盘单');
        assert.equal(order.price, null, label + '：今日收盘单不带价格');
        assert.equal(order.expiresAtDay, state.day, label + '：不应残留跨日委托');
    }
}

async function waitDay(page, day) {
    await page.waitForFunction(function (expected) {
        const text = document.getElementById('topbar-day') ? document.getElementById('topbar-day').textContent.trim() : '';
        return text === 'D' + expected;
    }, day);
}

async function waitSaved(page, check, arg) {
    await page.waitForFunction(function (payload) {
        const keys = Object.keys(localStorage).filter(function (name) {
            return name.indexOf(payload.prefix) === 0;
        }).sort().reverse();
        if (!keys.length) return false;
        const state = JSON.parse(localStorage.getItem(keys[0]));
        const mine = state.orders.filter(function (order) {
            return order.owner === 'you';
        });
        switch (payload.check) {
            case 'orders':
                return mine.length === payload.arg;
            case 'day':
                return state.day === payload.arg;
            case 'dayAtLeast':
                return state.day >= payload.arg;
            case 'buildActions':
                return state.buildActions === payload.arg;
            case 'guard': {
                const guard = state.accounts.you.guards && state.accounts.you.guards[payload.arg.ticker];
                return Boolean(guard &&
                    guard.type === payload.arg.type &&
                    guard.pct === payload.arg.pct &&
                    (payload.arg.windowDays === undefined || guard.windowDays === payload.arg.windowDays));
            }
            case 'offline': {
                const off = state.accounts.you.offlineProtection;
                return Boolean(off &&
                    off.enabled === payload.arg.enabled &&
                    off.windowDays === payload.arg.windowDays &&
                    off.pct === payload.arg.pct);
            }
            case 'saved':
                return true;
            default:
                return false;
        }
    }, { prefix: SAVE_PREFIX, check: check, arg: arg === undefined ? null : arg });
}

async function waitAutoPlan(page) {
    await page.waitForFunction(function () {
        const button = document.querySelector('#hero-action [data-action="toggle-auto"]');
        const dot = document.querySelector('#hero-action .auto-dot');
        return Boolean(button && button.getAttribute('aria-pressed') === 'true' && dot);
    });
}

async function autoPreference(page) {
    return page.evaluate(function () {
        return window.localStorage.getItem('block-exchange:auto-run:v1');
    });
}

async function removeToasts(page) {
    await page.evaluate(function () {
        document.querySelectorAll('#toast-region .toast').forEach(function (node) {
            node.remove();
        });
    });
}

async function prepareFullShot(page) {
    await removeToasts(page);
    await page.evaluate(function () {
        const root = document.documentElement;
        const previous = root.style.scrollBehavior;
        root.style.scrollBehavior = 'auto';
        window.scrollTo(0, 0);
        root.style.scrollBehavior = previous;
    });
    await page.waitForFunction(function () {
        return window.scrollY === 0;
    });
}

async function finishModalAnimations(page) {
    await page.evaluate(function () {
        const pending = [];
        document.querySelectorAll('[role="dialog"], .modal-backdrop').forEach(function (node) {
            node.getAnimations().forEach(function (animation) {
                pending.push(animation.finished.catch(function () {}));
            });
        });
        return Promise.all(pending);
    });
}

async function clickFirstBuild(page) {
    const button = page.locator('.btn-build:not([disabled])').first();
    const ticker = await button.getAttribute('data-ticker');
    const itemText = await page.locator('.build-item').filter({
        has: page.locator('.btn-build[data-ticker="' + ticker + '"]')
    }).innerText();
    const heatMatch = itemText.match(/景气\s*(\d+)/);
    assert.ok(heatMatch, '建设列表应显示当前景气值');
    const beforeHeat = Number(heatMatch[1]);
    const expected = Math.min(95, beforeHeat + 2);
    await button.click();
    await page.waitForFunction(function (payload) {
        const keys = Object.keys(localStorage).filter(function (name) {
            return name.indexOf(payload.prefix) === 0;
        }).sort().reverse();
        if (!keys.length) return false;
        const state = JSON.parse(localStorage.getItem(keys[0]));
        return state.stocks[payload.ticker].heat === payload.expected;
    }, { prefix: SAVE_PREFIX, ticker: ticker, expected: expected });
    return { ticker: ticker, before: beforeHeat, expected: expected };
}

async function openTrade(page, ticker) {
    await page.locator('.stock-row[data-ticker="' + ticker + '"]').click();
    await page.waitForFunction(function (value) {
        const row = document.querySelector('.stock-row[data-ticker="' + value + '"]');
        const trade = document.getElementById('trade-card');
        return Boolean(row && row.getAttribute('aria-pressed') === 'true' && trade && trade.textContent.includes(value + ' ·'));
    }, ticker);
}

async function confirmClose(page, day) {
    await page.locator('#hero-action [data-action="request-close"]').click();
    await page.waitForSelector('[role="dialog"]');
    assert.equal((await page.locator('#modal-title').innerText()).trim(), '第 ' + day + ' 日收盘确认');
    await page.locator('[role="dialog"] [data-action="confirm-close"]').click();
    await waitDay(page, day + 1);
}

before(async function () {
    const started = await startServer();
    serverProcess = started.child;
    baseURL = started.url;
    browser = await chromium.launch(browserPath ? { headless: true, executablePath: browserPath } : { headless: true });
});

after(async function () {
    if (browser) await browser.close();
    if (serverProcess) {
        serverProcess.kill();
        await new Promise(function (resolve) {
            if (serverProcess.exitCode !== null) return resolve();
            serverProcess.once('exit', resolve);
            setTimeout(resolve, 2000).unref();
        });
    }
});

test('首屏渲染：小服版行情、图表、建设与今日收盘单就绪，桌面宽度无横向溢出', { timeout: 60000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        assert.match(await page.title(), /方块交易所/);
        assert.equal((await page.locator('#topbar-day').innerText()).trim(), 'D1');
        assert.equal((await page.locator('.topbar [data-action="open-reset"]').innerText()).trim(), '重置演示');
        assert.equal(await page.locator('#hero-stats > *').count(), 4);
        assert.equal(await page.locator('.stock-row').count(), 6);
        const stripText = await page.locator('#long-run-strip').innerText();
        assert.match(stripText, /长期经营/);
        assert.match(stripText, /已推进\s*1\s*个交易日/);
        assert.match(stripText, /不设终点/);
        assert.ok(await page.locator('#chart-card svg').count() >= 1, '应渲染走势图');
        assert.ok(await page.locator('.btn-build:not([disabled])').count() >= 1, '首日应有可用建设按钮');
        const buildText = await page.locator('#build-card').innerText();
        assert.match(buildText, /行动\s*3\s*\/\s*3/);
        assert.match(buildText, /每次景气 \+2/);
        assert.match(buildText, /4 位模拟乡邻也各投入 3 次/);
        const ordersText = await page.locator('#orders-card').innerText();
        assert.match(ordersText, /今天还没有委托/);
        assert.match(ordersText, /0 笔/);
        const tradeText = await page.locator('#trade-card').innerText();
        assert.match(tradeText, /REDS · 科技/);
        assert.match(tradeText, /今日收盘单/);
        assert.match(tradeText, /只在今日收盘成交/);
        assert.equal(await page.locator('[data-action="trade-type"]').count(), 0, '小服版不应再有订单类型切换');
        assert.equal(await page.locator('#price-input').count(), 0, '小服版不应再有价格输入框');
        assert.equal((await page.locator('#trade-submit').innerText()).trim(), '提交今日买入单');
        assert.equal(await page.locator('#trade-submit').isDisabled(), false);
        const guardText = await page.locator('#guard-card').innerText();
        assert.match(guardText, /防守线/);
        assert.match(guardText, /离线默认保护/);
        assert.match(guardText, /先持有股票/);
        assert.match(guardText, /已设 0 \/ 0/);
        assert.equal(await page.locator('#guard-card [data-action="toggle-offline-protection"]').getAttribute('aria-checked'), 'true');
        assert.equal(await page.locator('#offline-window').inputValue(), '20');
        assert.equal(await page.locator('#offline-pct').inputValue(), '12');
        const heroText = await page.locator('#hero-stats').innerText();
        assert.match(heroText, /期初余额 10,000 贡献值/);
        assert.match(heroText, /可用贡献值/);
        const bodyText = await page.locator('body').innerText();
        assert.match(bodyText, /贡献值/);
        assert.match(bodyText, /4 位模拟乡邻/);
        assert.doesNotMatch(bodyText, /金币/);
        assert.doesNotMatch(bodyText, /D1\s*\/\s*14/);
        assert.doesNotMatch(bodyText, /新赛季|赛季收官|赛季收益|7 位模拟玩家/);
        assert.match(bodyText, /演示用贡献值不写入真实账户/);
        assert.doesNotMatch(await page.locator('#hero-action').innerText(), /自动运行中/);
        const overflow = await page.evaluate(function () {
            return document.documentElement.scrollWidth - window.innerWidth;
        });
        assert.ok(overflow <= 1, '桌面端出现横向溢出：' + overflow + 'px');
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-day1.png'), fullPage: true });
    } finally {
        await closePage(opened);
    }
});

test('核心循环：三次建设、今日单、刷新保留、撤单、收盘成交、卖出与不跨日', { timeout: 90000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        // 三次建设行动，每次景气 +2
        const built = [];
        for (let used = 1; used <= 3; used += 1) {
            built.push(await clickFirstBuild(page));
            const remaining = 3 - used;
            await page.waitForFunction(function (value) {
                const counter = document.querySelector('#build-card .build-counter');
                return counter && counter.textContent.includes('行动 ' + value + ' / 3');
            }, remaining);
        }
        assert.equal(await page.locator('.btn-build:not([disabled])').count(), 0, '三次行动后建设按钮应全部禁用');
        let saved = await readSaved(page);
        assert.equal(saved.version, 3);
        assert.equal(saved.buildActions, 0);
        assert.ok(built.every(function (item) {
            return item.expected === item.before + 2 || item.expected === 95;
        }));

        // 红石智造：今日买入单 20 股
        await openTrade(page, 'REDS');
        assert.equal(await page.locator('[data-action="trade-type"]').count(), 0, '不应存在限价/止损类型按钮');
        await page.locator('[data-action="trade-side"][data-value="buy"]').click();
        await page.fill('#qty-input', '20');
        assert.match(await page.locator('#trade-card').innerText(), /冻结贡献值（按明日涨停上限）/);
        await page.click('#trade-submit');
        await waitSaved(page, 'orders', 1);
        saved = await readSaved(page);
        const firstOrder = playerOrders(saved)[0];
        assert.equal(firstOrder.type, 'market');
        assert.equal(firstOrder.price, null);
        assert.equal(firstOrder.side, 'buy');
        assert.equal(firstOrder.ticker, 'REDS');
        assert.equal(firstOrder.qty, 20);
        assert.equal(firstOrder.createdDay, 1);
        assert.equal(firstOrder.expiresAtDay, 1);
        let ordersText = await page.locator('#orders-card').innerText();
        assert.match(ordersText, /今日委托/);
        assert.match(ordersText, /1 笔/);
        assert.match(ordersText, /收盘单/);
        assert.match(ordersText, /今日收盘成交/);
        assert.equal(await page.locator('#orders-card .order-item').count(), 1);

        // 麦浪农庄：再提交今日买入单 5 股
        await openTrade(page, 'WHEAT');
        await page.fill('#qty-input', '5');
        await page.click('#trade-submit');
        await waitSaved(page, 'orders', 2);
        saved = await readSaved(page);
        assert.equal(playerOrders(saved).length, 2);
        assert.ok(playerOrders(saved).every(function (order) {
            return order.type === 'market' && order.price === null && order.expiresAtDay === 1;
        }));
        assert.equal(await page.locator('#orders-card .order-item').count(), 2);
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-orders.png'), fullPage: true });

        // 刷新后状态保留
        const beforeReload = saved;
        await page.reload({ waitUntil: 'load' });
        await page.waitForSelector('.stock-row');
        saved = await readSaved(page);
        assert.equal(saved.version, 3);
        assert.equal(saved.buildActions, 0);
        assert.equal(saved.day, 1);
        assert.equal(playerOrders(saved).length, 2);
        assert.equal(saved.accounts.you.cash, beforeReload.accounts.you.cash);
        assert.equal(await page.locator('#orders-card .order-item').count(), 2);
        assert.match(await page.locator('#build-card .build-counter').innerText(), /行动\s*0\s*\/\s*3/);
        assert.match(await page.locator('#save-state').innerText(), /进度自动保存|已保存到本机/);

        // 撤掉麦浪农庄委托，红石智造委托保留且冻结释放
        const wheatItem = page.locator('#orders-card .order-item').filter({ hasText: '麦浪农庄' });
        const wheatOrder = playerOrders(saved).find(function (order) {
            return order.ticker === 'WHEAT';
        });
        await wheatItem.locator('[data-action="cancel-order"]').click();
        await waitSaved(page, 'orders', 1);
        saved = await readSaved(page);
        assert.equal(playerOrders(saved).length, 1);
        assert.equal(playerOrders(saved)[0].id, firstOrder.id);
        assert.equal(saved.accounts.you.reservedCash, firstOrder.reserve, '撤掉麦浪委托后只应保留红石委托的冻结');
        assert.ok(!playerOrders(saved).some(function (order) {
            return order.id === wheatOrder.id;
        }));
        assert.equal(await page.locator('#orders-card .order-item').count(), 1);

        // 收盘：今日买单成交，进入第 2 日；不设赛季终局
        await confirmClose(page, 1);
        saved = await readSaved(page);
        assertNoSeasonFields(saved, '第 1 日收盘后');
        assert.equal(saved.lastReport.day, 1);
        assert.equal(saved.accounts.you.holdings.REDS, 20, '今日买单应在收盘时成交 20 股');
        assert.equal(saved.accounts.you.holdings.WHEAT, 0);
        assert.equal(saved.accounts.you.reservedCash, 0);
        assert.equal(playerOrders(saved).length, 0);
        assertTodayMarketOrders(saved, '第 1 日收盘后');
        assert.equal(await page.locator('#orders-card .order-item').count(), 0);
        assert.match(await page.locator('#orders-card').innerText(), /今天还没有委托/);
        assert.match(await page.locator('#build-card .build-counter').innerText(), /行动\s*3\s*\/\s*3/);
        assert.equal(await page.locator('.holding-row[data-ticker="REDS"]').count(), 1);
        assert.match(await page.locator('#leaderboard-card').innerText(), /长期排行/);
        assert.match(await page.locator('#leaderboard-card').innerText(), /共 5 位参与者/);

        // 第 2 日：从持仓行切换股票，卖出 8 股今日单
        await page.locator('.holding-row[data-ticker="REDS"]').click();
        await page.waitForFunction(function () {
            const trade = document.getElementById('trade-card');
            return trade && trade.textContent.includes('REDS · 科技');
        });
        await page.locator('[data-action="trade-side"][data-value="sell"]').click();
        await page.fill('#qty-input', '8');
        assert.equal((await page.locator('#trade-submit').innerText()).trim(), '提交今日卖出单');
        await page.click('#trade-submit');
        await waitSaved(page, 'orders', 1);
        saved = await readSaved(page);
        assert.equal(playerOrders(saved)[0].side, 'sell');
        assert.equal(playerOrders(saved)[0].type, 'market');
        assert.equal(playerOrders(saved)[0].qty, 8);
        assert.equal(playerOrders(saved)[0].expiresAtDay, 2);
        assert.equal(saved.accounts.you.reservedShares.REDS, 8);

        await confirmClose(page, 2);
        saved = await readSaved(page);
        assertNoSeasonFields(saved, '第 2 日收盘后');
        assert.equal(saved.accounts.you.holdings.REDS, 12, '卖出 8 股后应剩 12 股');
        assert.equal(saved.accounts.you.reservedShares.REDS, 0);
        assert.equal(saved.accounts.you.tradesCount, 2);
        assert.equal(playerOrders(saved).length, 0, '今日单不应跨日保留');
        assertTodayMarketOrders(saved, '第 2 日收盘后');
        assert.match(await page.locator('#activity-card').innerText(), /卖出 红石智造 8 股/);
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-holdings.png'), fullPage: true });
    } finally {
        await closePage(opened);
    }
});

test('表单校验：非法数量禁用提交，卖出无持仓给出提示，且无订单类型/价格输入', { timeout: 60000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        await page.fill('#qty-input', 'abc');
        assert.equal(await page.locator('#trade-submit').isDisabled(), true);
        assert.match(await page.locator('#trade-card').innerText(), /正整数/);
        await page.fill('#qty-input', '3000');
        assert.equal(await page.locator('#trade-submit').isDisabled(), true);
        assert.match(await page.locator('#trade-card').innerText(), /单只股票最多持有 2,?000 股/);
        await page.fill('#qty-input', '20');
        assert.equal(await page.locator('#trade-submit').isDisabled(), false);

        await page.locator('[data-action="trade-side"][data-value="sell"]').click();
        assert.equal(await page.locator('#trade-submit').isDisabled(), true);
        assert.match(await page.locator('#trade-card').innerText(), /可卖持仓不足|可卖.*0/);
        assert.equal(await page.locator('[data-action="trade-type"]').count(), 0);
        assert.equal(await page.locator('#price-input').count(), 0);
        assert.match(await page.locator('#trade-card').innerText(), /小服版只保留一种订单/);

        await page.locator('[data-action="trade-side"][data-value="buy"]').click();
        await page.fill('#qty-input', '10');
        assert.equal(await page.locator('#trade-submit').isDisabled(), false);
        assert.match(await page.locator('#trade-submit').innerText(), /提交今日买入单/);
        assert.match(await page.locator('#trade-preview').innerText(), /冻结贡献值/);
        assert.match(await page.locator('#trade-preview').innerText(), /手续费上限/);
    } finally {
        await closePage(opened);
    }
});

test('弹层与键盘：小服版规则可读、Esc 可关、取消收盘/重置不改变进度', { timeout: 60000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        await page.keyboard.press('Tab');
        assert.equal(await page.evaluate(function () {
            return document.activeElement && document.activeElement.classList.contains('skip-link');
        }), true, '首个 Tab 应聚焦跳到行情链接');

        await page.locator('.topbar [data-action="open-rules"]').click();
        await page.waitForSelector('[role="dialog"]');
        assert.equal((await page.locator('#modal-title').innerText()).trim(), '玩法说明');
        const rulesText = await page.locator('[role="dialog"]').innerText();
        assert.match(rulesText, /小服玩的长期股市小游戏/);
        assert.match(rulesText, /5 位参与者/);
        assert.match(rulesText, /4 位模拟乡邻/);
        assert.match(rulesText, /系统商会按今日收盘价照单成交/);
        assert.match(rulesText, /只有一种订单/);
        assert.match(rulesText, /今日收盘单/);
        assert.match(rulesText, /景气 \+2/);
        assert.match(rulesText, /不设赛季，也不设最后一个交易日/);
        assert.match(rulesText, /累计收益率/);
        assert.match(rulesText, /不新增奖励/);
        assert.match(rulesText, /每日签到需当天累计在线满 600 秒/);
        assert.match(rulesText, /10\/10\/10\/10\/15\/25\/25/);
        assert.match(rulesText, /约等于连续签到 87 周/);
        assert.match(rulesText, /新账户从 0 开始/);
        assert.match(rulesText, /长期运行、不重置、不补发真实贡献值/);
        assert.match(rulesText, /冻结一笔长期经营预算 B/);
        assert.match(rulesText, /最大回撤/);
        assert.match(rulesText, /系统托管/);
        assert.match(rulesText, /首次打开演示默认自动运行/);
        assert.match(rulesText, /\?auto=0/);
        assert.match(rulesText, /\?autoMs=2000/);
        assert.match(rulesText, /保留最近 180 个交易日/);
        assert.match(rulesText, /不会额外赠送贡献值/);
        assert.match(rulesText, /不设限价单、止损挂单，也没有跨日挂单/);
        assert.match(rulesText, /防守线：只保护，不预测/);
        assert.match(rulesText, /个股防守线（手动 \/ 自动收盘都生效）/);
        assert.match(rulesText, /相对设置时现价回撤/);
        assert.match(rulesText, /近 5–60 个交易日最高收盘价回撤/);
        assert.match(rulesText, /从指定交易日/);
        assert.match(rulesText, /离线默认保护（默认开启，可关闭）/);
        assert.match(rulesText, /近 20 日高点回撤 12% 卖出/);
        assert.match(rulesText, /进入 5 个交易日冷静期/);
        assert.match(rulesText, /自动收盘会启用“离线默认保护”/);
        assert.match(rulesText, /不创建真实贡献值账户/);
        assert.match(rulesText, /旧版存档会先撤销旧挂单并解冻/);
        assert.match(rulesText, /\/stock/);
        assert.doesNotMatch(rulesText, /赛季收益率|新赛季|赛季收官|赛季预算|金币/);
        await finishModalAnimations(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-rules.png') });
        assert.equal(await page.evaluate(function () {
            const dialog = document.querySelector('[role="dialog"]');
            return Boolean(dialog && dialog.contains(document.activeElement));
        }), true, '打开弹层后焦点应进入对话框');
        await page.keyboard.press('Escape');
        await page.waitForSelector('[role="dialog"]', { state: 'detached' });

        await page.locator('#hero-action [data-action="request-close"]').click();
        await page.waitForSelector('[role="dialog"]');
        assert.match((await page.locator('#modal-title').innerText()).trim(), /^第 1 日收盘确认$/);
        const closeText = await page.locator('[role="dialog"]').innerText();
        assert.match(closeText, /今日委托/);
        assert.match(closeText, /收盘价/);
        await page.locator('.modal-actions [data-action="close-modal"]').click();
        await page.waitForSelector('[role="dialog"]', { state: 'detached' });
        await waitDay(page, 1);
        assert.match(await page.locator('#build-card .build-counter').innerText(), /行动\s*3\s*\/\s*3/);

        await page.locator('.topbar [data-action="open-reset"]').click();
        await page.waitForSelector('[role="dialog"]');
        assert.equal((await page.locator('#modal-title').innerText()).trim(), '重置演示并重新开始？');
        const resetText = await page.locator('[role="dialog"]').innerText();
        assert.match(resetText, /长期经营已推进到第 1 个交易日/);
        assert.match(resetText, /真实服务器不会因演示重置而补发或扣除玩家贡献值/);
        await page.locator('.modal-actions [data-action="close-modal"]').click();
        await page.waitForSelector('[role="dialog"]', { state: 'detached' });
        await waitDay(page, 1);
        const saved = await readSaved(page);
        assert.ok(saved === null || (saved.day === 1 && saved.version === 3 && !('phase' in saved) && saved.accounts.you.cash === 10000));
        assert.equal(await page.locator('.order-item').count(), 0);
    } finally {
        await closePage(opened);
    }
});

test('长期自动运行：系统连续跨过第 14 日不重置，可暂停/恢复/手动接管/被弹层暂停', { timeout: 90000 }, async function () {
    const opened = await newPage({ auto: true, autoMs: 150 });
    const page = opened.page;
    try {
        await waitAutoPlan(page);
        const first = await readSaved(page);
        assert.ok(first, '自动运行应立即生成计划存档');
        assertNoSeasonFields(first, '自动运行首日');
        assert.equal(first.buildActions, 0, '自动计划应先用完 3 次建设行动');
        assert.ok(playerOrders(first).length >= 1, '自动计划应提交今日买单');
        assert.ok(playerOrders(first).length <= 4, '自动计划最多卖出两个非目标持仓并买入两个目标');
        assert.ok(playerOrders(first).every(function (order) {
            return order.type === 'market' && order.price === null && order.expiresAtDay === first.day && order.qty > 0;
        }), '自动计划只使用今日收盘单');
        assertTodayMarketOrders(first, '自动运行首日');
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'true');
        assert.equal((await page.locator('#hero-action [data-action="toggle-auto"]').innerText()).trim(), '暂停自动运行');
        const heroText = await page.locator('#hero-action').innerText();
        assert.match(heroText, /自动运行中/);
        assert.match(heroText, /自动计划/);
        await waitSaved(page, 'dayAtLeast', 10);
        const crossed = await readSaved(page);
        assert.ok(crossed.day >= 10, '自动运行应连续跨过第 14 个交易日');
        assert.equal(crossed.seed, Number(SEED), '跨过第 14 日不应悄悄开启新局');
        assert.equal(await page.locator('[role="dialog"]').count(), 0, '长期经营不应在固定天数弹出收官界面');
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'true');
        assertNoSeasonFields(crossed, '自动运行跨日后');
        assert.ok(crossed.accounts.you.tradesCount > 0, '跨多日后系统应完成过交易');
        assert.ok(crossed.accounts.you.feesPaid > 0, '自动交易应实际产生手续费');
        assert.ok(crossed.buildActions <= 3);
        assertTodayMarketOrders(crossed, '自动运行跨日后');

        await page.locator('#hero-action [data-action="toggle-auto"]').click();
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'false');
        assert.equal(await page.locator('#hero-action .auto-dot').count(), 0, '暂停后应移除自动运行指示点');
        assert.equal(await autoPreference(page), '0');
        const paused = await readSaved(page);
        await page.waitForTimeout(600);
        const stillPaused = await readSaved(page);
        assert.equal(stillPaused.day, paused.day, '暂停后不应继续推进交易日');
        assert.equal(stillPaused.accounts.you.tradesCount, paused.accounts.you.tradesCount, '暂停后不应发生自动成交');

        await page.locator('#hero-action [data-action="toggle-auto"]').click();
        await waitAutoPlan(page);
        await waitSaved(page, 'dayAtLeast', paused.day + 1);

        // 手动改数量：自动运行暂停并保留输入
        await page.locator('#qty-input').fill('7');
        await page.waitForFunction(function () {
            const button = document.querySelector('#hero-action [data-action="toggle-auto"]');
            return button && button.getAttribute('aria-pressed') === 'false';
        });
        assert.equal(await page.locator('#qty-input').inputValue(), '7', '手动输入数量后应保留输入内容');
        assert.equal(await autoPreference(page), '0');
        const takeover = await readSaved(page);
        await page.waitForTimeout(600);
        assert.equal((await readSaved(page)).day, takeover.day, '手动接管后自动计时不应继续收盘');

        // 打开玩法说明应暂停，再恢复
        await page.locator('#hero-action [data-action="toggle-auto"]').click();
        await waitAutoPlan(page);
        await page.locator('.topbar [data-action="open-rules"]').click();
        await page.waitForSelector('[role="dialog"]');
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'false', '打开玩法说明应暂停自动运行');
        await page.keyboard.press('Escape');
        await page.waitForSelector('[role="dialog"]', { state: 'detached' });

        await page.locator('#hero-action [data-action="toggle-auto"]').click();
        await waitAutoPlan(page);
        const resumeDay = (await readSaved(page)).day;
        await waitSaved(page, 'dayAtLeast', resumeDay + 4);
        const longRun = await readSaved(page);
        assert.ok(longRun.day >= resumeDay + 4, '恢复后应继续自动推进');
        assert.equal(longRun.seed, Number(SEED), '自动运行不应自行重置');
        assert.equal(await page.locator('[role="dialog"]').count(), 0);
        assert.equal(await page.locator('.modal-actions [data-action="start-new-season-auto"]').count(), 0);
        assert.equal(await autoPreference(page), '1');
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'true');
        assert.match(await page.locator('#hero-action').innerText(), /自动运行中/);
        assertNoSeasonFields(longRun, '长期自动运行');
        assert.equal(longRun.lastReport.day, longRun.day - 1);
        assert.ok(longRun.accounts.you.tradesCount > crossed.accounts.you.tradesCount, '跨日后应继续发生交易');
        assert.match(await page.locator('#long-run-strip').innerText(), /不设终点/);
        assert.match(await page.locator('#long-run-strip').innerText(), /自动运行会持续推进|自动运行中/);
        await page.locator('#hero-action [data-action="toggle-auto"]').click();
    } finally {
        await closePage(opened);
    }
});

test('自动运行：首次访问默认启动，暂停/运行偏好跨刷新保留，?auto=0 保持手动', { timeout: 60000 }, async function () {
    const opened = await newPage({ auto: null, autoMs: 220 });
    const page = opened.page;
    try {
        await waitAutoPlan(page);
        assert.match(await page.locator('#hero-action').innerText(), /自动运行中/);
        await waitSaved(page, 'dayAtLeast', 2);
        await page.locator('#hero-action [data-action="toggle-auto"]').click();
        const paused = await readSaved(page);
        assert.equal(await autoPreference(page), '0');
        await page.waitForTimeout(650);
        assert.equal((await readSaved(page)).day, paused.day, '暂停后不应继续推进');

        await page.reload({ waitUntil: 'load' });
        await page.waitForSelector('.stock-row');
        assert.equal(await page.locator('#hero-action .auto-dot').count(), 0, '保存暂停偏好后刷新不应自动启动');
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'false');
        await page.waitForTimeout(650);
        assert.equal((await readSaved(page)).day, paused.day, '刷新后应保持暂停');

        await page.locator('#hero-action [data-action="toggle-auto"]').click();
        await waitAutoPlan(page);
        const resumedDay = (await readSaved(page)).day;
        await waitSaved(page, 'dayAtLeast', resumedDay + 1);
        assert.equal(await autoPreference(page), '1');
        await page.reload({ waitUntil: 'load' });
        await page.waitForSelector('.stock-row');
        await waitAutoPlan(page);
        assert.match(await page.locator('#hero-action').innerText(), /自动运行中/, '保存运行偏好后刷新应自动恢复运行');
        const reloadDay = (await readSaved(page)).day;
        await waitSaved(page, 'dayAtLeast', reloadDay + 1);

    await page.goto(baseURL + 'offline.html?seed=' + SEED + '&auto=0&autoMs=220', { waitUntil: 'load' });
        await page.waitForSelector('.stock-row');
        assert.equal(await page.locator('#hero-action .auto-dot').count(), 0, 'URL 带 auto=0 时不应自动启动');
        assert.equal(await page.locator('#hero-action [data-action="toggle-auto"]').getAttribute('aria-pressed'), 'false');
        assert.equal(await autoPreference(page), '0');
        const manual = await readSaved(page);
        await page.waitForTimeout(650);
        assert.equal((await readSaved(page)).day, manual.day, '?auto=0 时应保持手动，不自动收盘');
    } finally {
        await closePage(opened);
    }
});

test('自动运行首屏：桌面与手机布局无横向溢出并更新截图', { timeout: 60000 }, async function () {
    const desktop = await newPage({ auto: true, autoMs: 30000 });
    try {
        const page = desktop.page;
        await waitAutoPlan(page);
        assert.match(await page.locator('#hero-action').innerText(), /自动运行中/);
        assert.match(await page.locator('#long-run-strip').innerText(), /自动运行会持续推进|自动运行中/);
        const overflow = await page.evaluate(function () {
            return document.documentElement.scrollWidth - window.innerWidth;
        });
        assert.ok(overflow <= 1, '自动运行桌面端出现横向溢出：' + overflow + 'px');
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-auto-running.png'), fullPage: true });
        await page.locator('#hero-action [data-action="toggle-auto"]').click();
    } finally {
        await closePage(desktop);
    }

    const mobile = await newPage({
        viewport: { width: 390, height: 844 },
        deviceScaleFactor: 2,
        auto: true,
        autoMs: 30000
    });
    try {
        const page = mobile.page;
        await waitAutoPlan(page);
        const layout = await page.evaluate(function () {
            const action = document.getElementById('hero-action');
            const rect = action.getBoundingClientRect();
            const buttons = Array.from(action.querySelectorAll('.hero-buttons .btn')).map(function (button) {
                const box = button.getBoundingClientRect();
                return { left: box.left, right: box.right, width: box.width };
            });
            return {
                overflow: document.documentElement.scrollWidth - window.innerWidth,
                actionRight: rect.right,
                width: window.innerWidth,
                buttons: buttons
            };
        });
        assert.ok(layout.overflow <= 1, '自动运行手机端出现横向溢出：' + layout.overflow + 'px');
        assert.equal(layout.buttons.length, 2, '手机端自动运行应显示暂停与立即收盘两个按钮');
        layout.buttons.forEach(function (box) {
            assert.ok(box.width > 0 && box.left >= 0 && box.right <= layout.width + 1, '手机端自动按钮不应超出视口');
        });
        assert.ok(layout.actionRight <= layout.width + 1, '手机端自动运行控制区不应超出视口');
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'mobile-auto-top.png') });
        await page.locator('#hero-action [data-action="toggle-auto"]').click();
    } finally {
        await closePage(mobile);
    }
});

test('长期经营：手动推进到第 14 日之后仍可继续交易与建设，重置演示回到 D1', { timeout: 180000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        for (let day = 1; day <= 16; day += 1) {
            await waitDay(page, day);
            const available = page.locator('.btn-build:not([disabled])');
            const count = await available.count();
            if (count > 0) {
                await available.nth((day - 1) % count).click();
                await page.waitForFunction(function () {
                    const counter = document.querySelector('#build-card .build-counter');
                    return counter && counter.textContent.includes('行动 2 / 3');
                });
            }
            if (day === 1) {
                await openTrade(page, 'REDS');
                await page.fill('#qty-input', '50');
                await page.click('#trade-submit');
                await waitSaved(page, 'orders', 1);
            }
            if (day === 5) {
                await prepareFullShot(page);
                await page.screenshot({ path: path.join(shotsDir, 'desktop-day5.png'), fullPage: true });
            }
            await confirmClose(page, day);
            if (day === 14) {
                assert.equal(await page.locator('[role="dialog"]').count(), 0, '第 14 日收盘后不应出现收官弹窗');
                assert.equal(await page.locator('.modal-actions [data-action="start-new-season-auto"]').count(), 0);
                assert.match(await page.locator('#topbar-day').innerText(), /^D15$/);
                assert.doesNotMatch(await page.locator('#hero-action').innerText(), /赛季收官|开启新赛季/);
                await page.fill('#qty-input', '1');
                assert.equal(await page.locator('#trade-submit').isDisabled(), false, '第 15 日仍应能继续下单');
                assert.ok(await page.locator('.btn-build:not([disabled])').count() >= 1, '第 15 日仍应有建设行动');
                assert.match(await page.locator('#long-run-strip').innerText(), /已推进\s*15\s*个交易日/);
            }
        }

        await waitDay(page, 17);
        let saved = await readSaved(page);
        assert.equal(saved.day, 17);
        assertNoSeasonFields(saved, '手动长期经营第 17 日');
        assert.equal(saved.accounts.you.reservedCash, 0);
        assert.equal(saved.accounts.you.reservedShares.REDS, 0);
        assert.equal(saved.accounts.you.holdings.REDS, 50);
        assert.equal(playerOrders(saved).length, 0);
        assert.ok(saved.accounts.you.tradesCount >= 1, '长期经营应保留历史成交');
        assertTodayMarketOrders(saved, '手动长期经营第 17 日');
        assert.equal(await page.locator('[role="dialog"]').count(), 0);
        assert.match(await page.locator('#long-run-strip').innerText(), /已推进\s*17\s*个交易日/);
        assert.match(await page.locator('#long-run-strip').innerText(), /不设终点/);
        assert.match(await page.locator('#build-card .build-counter').innerText(), /行动\s*3\s*\/\s*3/);
        await page.fill('#qty-input', '1');
        assert.equal(await page.locator('#trade-submit').isDisabled(), false);
        assert.match(await page.locator('#trade-submit').innerText(), /提交今日买入单/);
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-longrun.png'), fullPage: true });

        // 重置演示：只清空本地 Demo，回到 D1 初始状态
        const oldSeed = saved.seed;
        await page.locator('.topbar [data-action="open-reset"]').click();
        await page.waitForSelector('[role="dialog"]');
        assert.equal((await page.locator('#modal-title').innerText()).trim(), '重置演示并重新开始？');
        assert.match(await page.locator('[role="dialog"]').innerText(), /长期经营已推进到第 17 个交易日/);
        await page.locator('.modal-actions [data-action="confirm-reset"]').click();
        await page.waitForSelector('[role="dialog"]', { state: 'detached' });
        await waitDay(page, 1);
        saved = await readSaved(page);
        assertNoSeasonFields(saved, '重置演示后');
        assert.equal(saved.day, 1);
        assert.equal(saved.accounts.you.cash, 10000);
        assert.equal(saved.accounts.you.reservedCash, 0);
        assert.equal(playerOrders(saved).length, 0);
        assert.equal(Object.values(saved.accounts.you.holdings).reduce(function (a, b) {
            return a + b;
        }, 0), 0);
        assert.notEqual(saved.seed, oldSeed, '重新开始应使用新的随机种子');
        assert.equal(saved.buildActions, 3);
        assert.equal(await autoPreference(page), '0', '手动重置后自动运行应保持关闭');
        await page.waitForFunction(function () {
            const button = document.getElementById('trade-submit');
            return button && !button.disabled && button.textContent.trim() === '提交今日买入单';
        });
    } finally {
        await closePage(opened);
    }
});

test('旧存档迁移：v1 旧赛季与 v2 长期存档接入小服 v3，旧挂单结清并解冻', { timeout: 60000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        await clickFirstBuild(page);
        const base = await readSaved(page);
        async function installLegacy(legacyKey, legacy) {
            await page.evaluate(function (payload) {
                Object.keys(localStorage).filter(function (key) {
                    return key.indexOf(payload.prefix) === 0 || key === payload.legacyKey || key === payload.legacyKey2;
                }).forEach(function (key) {
                    localStorage.removeItem(key);
                });
                localStorage.setItem(payload.legacyKey, JSON.stringify(payload.legacy));
            }, { prefix: SAVE_PREFIX, legacyKey: legacyKey, legacyKey2: LEGACY_SAVE_KEY, legacy: legacy });
            await page.reload({ waitUntil: 'load' });
            await page.waitForSelector('.stock-row');
        }
        async function savedKeyExists(key) {
            return page.evaluate(function (name) {
                return localStorage.getItem(name);
            }, key);
        }

        // 1) 进行中的 v1 旧赛季：第 8 日打开，用过的建设次数与交易日保留，旧挂单结清
        const playingLegacy = Object.assign({}, JSON.parse(JSON.stringify(base)), {
            version: 1,
            day: 8,
            buildActions: 1,
            seasonDays: 14,
            phase: 'playing',
            finalStandings: null
        });
        await installLegacy(LEGACY_SAVE_KEY, playingLegacy);
        assert.equal((await page.locator('#topbar-day').innerText()).trim(), 'D8');
        let saved = await readSaved(page);
        assertNoSeasonFields(saved, 'v1 playing 迁移后');
        assert.equal(saved.day, 8);
        assert.equal(saved.buildActions, 1);
        assert.equal(saved.seed, playingLegacy.seed);
        assert.equal(await savedKeyExists(LEGACY_SAVE_KEY), null, '迁移后应清理旧赛季键');
        const activityAfterPlaying = await page.locator('#activity-card').innerText();
        assert.match(activityAfterPlaying, /转为长期经营/);
        assert.match(activityAfterPlaying, /接续旧演示第 8 个交易日/);
        assert.match(await page.locator('#build-card .build-counter').innerText(), /行动\s*1\s*\/\s*3/);
        await confirmClose(page, 8);
        saved = await readSaved(page);
        assertNoSeasonFields(saved, 'v1 playing 迁移后收盘');
        assert.equal(saved.day, 9);
        assert.equal(saved.buildActions, 3);

        // 2) 已收官的 v1 旧赛季：解冻旧挂单后从 D15 继续
        const endedLegacy = JSON.parse(JSON.stringify(saved));
        endedLegacy.version = 1;
        endedLegacy.day = 14;
        endedLegacy.seasonDays = 14;
        endedLegacy.phase = 'ended';
        endedLegacy.finalStandings = [];
        endedLegacy.buildActions = 0;
        await installLegacy(LEGACY_SAVE_KEY, endedLegacy);
        assert.equal((await page.locator('#topbar-day').innerText()).trim(), 'D15');
        saved = await readSaved(page);
        assertNoSeasonFields(saved, 'v1 ended 迁移后');
        assert.equal(saved.day, 15);
        assert.equal(saved.buildActions, 3);
        assert.equal(playerOrders(saved).length, 0);
        assert.equal(saved.accounts.you.reservedCash, 0);
        assertTodayMarketOrders(saved, 'v1 ended 迁移后');
        const activityAfterEnded = await page.locator('#activity-card').innerText();
        assert.match(activityAfterEnded, /转为长期经营/);
        assert.match(activityAfterEnded, /旧演示第 14 日已收盘，继续第 15 个交易日/);
        assert.match(await page.locator('#long-run-strip').innerText(), /已推进\s*15\s*个交易日/);
        assert.equal(await page.locator('[role="dialog"]').count(), 0);
        assert.ok(await page.locator('.btn-build:not([disabled])').count() >= 1, '迁移后的 D15 应能继续建设');
        await confirmClose(page, 15);
        saved = await readSaved(page);
        assertNoSeasonFields(saved, 'v1 ended 迁移后收盘');
        assert.equal(saved.day, 16);

        // 3) v2 长期存档：同样清理旧键并提示切换为小服版
        const v2Legacy = JSON.parse(JSON.stringify(saved));
        v2Legacy.version = 2;
        await installLegacy(PREV_SAVE_KEY, v2Legacy);
        saved = await readSaved(page);
        assertNoSeasonFields(saved, 'v2 迁移后');
        assert.equal(saved.day, 16);
        assert.equal(saved.buildActions, 3);
        assert.equal(await savedKeyExists(PREV_SAVE_KEY), null, '迁移后应清理 v2 长期存档键');
        assert.equal(await savedKeyExists(LEGACY_SAVE_KEY), null);
        const activityAfterV2 = await page.locator('#activity-card').innerText();
        assert.match(activityAfterV2, /切换为小服版/);
        assert.match(activityAfterV2, /今日收盘单 · 系统商会做市 · 4 位模拟乡邻/);
        assertTodayMarketOrders(saved, 'v2 迁移后');
        await page.locator('#hero-action [data-action="request-close"]').click();
        await page.waitForSelector('[role="dialog"]');
        await page.locator('[role="dialog"] [data-action="confirm-close"]').click();
        await waitDay(page, 17);
    } finally {
        await closePage(opened);
    }
});

test('防守线：三类设置、离线默认保护、手动收盘触发清仓与冷静期、刷新保留', { timeout: 120000 }, async function () {
    const opened = await newPage();
    const page = opened.page;
    try {
        // 第 1 日买入三只股票，收盘后进入第 2 日持仓状态
        for (const item of [['REDS', 1], ['WHEAT', 2], ['BREW', 3]]) {
            await openTrade(page, item[0]);
            await page.fill('#qty-input', '20');
            await page.click('#trade-submit');
            await waitSaved(page, 'orders', item[1]);
        }
        await confirmClose(page, 1);
        await waitSaved(page, 'day', 2);
        await page.waitForFunction(function () {
            return document.querySelectorAll('#guard-card .guard-stock').length === 3;
        });

        // 初始：默认保护开启，3 只持仓尚未设个股线
        let guardText = await page.locator('#guard-card').innerText();
        assert.match(guardText, /已设 0 \/ 3/);
        assert.match(guardText, /离线默认保护/);
        assert.match(guardText, /自动收盘用离线默认保护/);
        let saved = await readSaved(page);
        assert.deepEqual(saved.accounts.you.offlineProtection, { enabled: true, windowDays: 20, pct: 12 });

        // 修改并保存离线默认参数
        await page.fill('#offline-window', '25');
        await page.fill('#offline-pct', '10');
        await page.locator('[data-action="save-offline-protection"]').click();
        await waitSaved(page, 'offline', { enabled: true, windowDays: 25, pct: 10 });
        assert.equal(await page.locator('#offline-window').inputValue(), '25');
        assert.equal(await page.locator('#offline-pct').inputValue(), '10');

        // 关闭默认保护 → 无自定义线的持仓显示未设个股线；再开启恢复兜底
        await page.locator('#guard-card [data-action="toggle-offline-protection"]').click();
        await waitSaved(page, 'offline', { enabled: false, windowDays: 25, pct: 10 });
        const switchOff = page.locator('#guard-card [data-action="toggle-offline-protection"]');
        assert.equal(await switchOff.getAttribute('aria-checked'), 'false');
        assert.match(await switchOff.innerText(), /未启用/);
        assert.match(await page.locator('.guard-stock[data-ticker="REDS"] small').innerText(), /未设个股线/);
        await switchOff.click();
        await waitSaved(page, 'offline', { enabled: true, windowDays: 25, pct: 10 });
        assert.match(await page.locator('.guard-stock[data-ticker="REDS"] small').innerText(), /自动收盘用离线默认保护/);

        // 红石智造：近 5 日高点回撤 15%
        await page.locator('.guard-stock[data-ticker="REDS"]').click();
        await page.waitForFunction(function () {
            const head = document.querySelector('.guard-editor-head');
            return Boolean(head && head.textContent.includes('红石智造'));
        });
        await page.locator('[data-action="guard-type"][data-value="windowHigh"]').click();
        await page.waitForSelector('#guard-window');
        await page.fill('#guard-window', '5');
        await page.fill('#guard-pct', '15');
        let previewText = await page.locator('#guard-preview').innerText();
        assert.match(previewText, /近 5 日高点/);
        assert.match(previewText, /触发价/);
        assert.equal(await page.locator('#guard-save').isDisabled(), false);
        await page.locator('#guard-save').click();
        await waitSaved(page, 'guard', { ticker: 'REDS', type: 'windowHigh', windowDays: 5, pct: 15 });
        assert.match(await page.locator('.guard-stock[data-ticker="REDS"] small').innerText(), /近 5 日高点回撤 15%/);

        // 麦浪农庄：相对现价回撤 1%
        await page.locator('.guard-stock[data-ticker="WHEAT"]').click();
        await page.waitForFunction(function () {
            const head = document.querySelector('.guard-editor-head');
            return Boolean(head && head.textContent.includes('麦浪农庄'));
        });
        await page.locator('[data-action="guard-type"][data-value="price"]').click();
        await page.fill('#guard-pct', '1');
        await page.locator('#guard-save').click();
        await waitSaved(page, 'guard', { ticker: 'WHEAT', type: 'price', pct: 1 });

        // 深岩酒馆：非法回撤禁用保存并显示错误，修正后保存相对现价回撤 1%
        await page.locator('.guard-stock[data-ticker="BREW"]').click();
        await page.waitForFunction(function () {
            const head = document.querySelector('.guard-editor-head');
            return Boolean(head && head.textContent.includes('深岩酒馆'));
        });
        await page.locator('[data-action="guard-type"][data-value="price"]').click();
        await page.fill('#guard-pct', '99');
        await page.waitForSelector('#guard-preview .guard-preview.is-error');
        assert.equal(await page.locator('#guard-save').isDisabled(), true);
        assert.match(await page.locator('#guard-preview').innerText(), /回撤比例须为 1–50 的整数/);
        await page.fill('#guard-pct', '1');
        await page.waitForSelector('#guard-preview .guard-preview.is-ok');
        assert.equal(await page.locator('#guard-save').isDisabled(), false);
        await page.locator('#guard-save').click();
        await waitSaved(page, 'guard', { ticker: 'BREW', type: 'price', pct: 1 });
        assert.match(await page.locator('#guard-card').innerText(), /已设 3 \/ 3/);

        // 截图：选中有自定义线的红石智造
        await page.locator('.guard-stock[data-ticker="REDS"]').click();
        await page.waitForFunction(function () {
            const head = document.querySelector('.guard-editor-head');
            return Boolean(head && head.textContent.includes('红石智造'));
        });
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-guard.png'), fullPage: true });

        // 手机宽度：同一存档进入 390px 视口，检查防守卡不溢出并截图
        const mobileContext = await browser.newContext({
            viewport: { width: 390, height: 844 },
            deviceScaleFactor: 2,
            locale: 'zh-CN',
            storageState: await page.context().storageState()
        });
        const mobilePage = await mobileContext.newPage();
        const mobileErrors = [];
        mobilePage.on('pageerror', function (error) {
            mobileErrors.push('pageerror: ' + error.message);
        });
        mobilePage.on('console', function (message) {
            if (message.type() === 'error') mobileErrors.push('console: ' + message.text());
        });
        try {
    await mobilePage.goto(baseURL + 'offline.html?seed=' + SEED + '&auto=0', { waitUntil: 'load' });
            await mobilePage.waitForSelector('.stock-row');
            const mobileOverflow = await mobilePage.evaluate(function () {
                return document.documentElement.scrollWidth - window.innerWidth;
            });
            assert.ok(mobileOverflow <= 1, '手机端防守卡出现横向溢出：' + mobileOverflow + 'px');
            const guardBox = await mobilePage.locator('#guard-card').boundingBox();
            assert.ok(guardBox && guardBox.width <= 390, '防守卡不应超出手机视口');
            assert.match(await mobilePage.locator('#guard-card').innerText(), /近 5 日高点回撤 15%/);
            await mobilePage.locator('#guard-card').screenshot({ path: path.join(shotsDir, 'mobile-guard.png') });
            assert.deepEqual(mobileErrors, [], '手机端页面不应出现控制台错误或未捕获异常');
        } finally {
            await mobileContext.close();
        }

        // 第 2 日手动收盘：麦浪农庄触发个股线，按收盘价清仓并进入冷静期；深岩/红石继续持有
        await confirmClose(page, 2);
        await waitSaved(page, 'day', 3);
        saved = await readSaved(page);
        assert.equal(saved.accounts.you.holdings.WHEAT, 0, '触发防守线的股票应按收盘价全部卖出');
        assert.equal(saved.accounts.you.guardCooldown.WHEAT, 2, '触发后应记录冷静期起始日');
        assert.equal(saved.accounts.you.guards.WHEAT, undefined, '触发后该股防守线应被移除');
        assert.equal(saved.accounts.you.holdings.BREW, 20, '未触发防守线的股票应继续持有');
        assert.equal(saved.accounts.you.guards.REDS.type, 'windowHigh');
        assert.equal(saved.accounts.you.guards.BREW.type, 'price');
        assert.equal(saved.accounts.you.offlineProtection.enabled, true);
        assert.equal(saved.accounts.you.offlineProtection.windowDays, 25);
        assert.equal(saved.accounts.you.offlineProtection.pct, 10);
        assert.equal(await page.locator('.guard-stock[data-ticker="WHEAT"]').count(), 0);
        assert.match(await page.locator('#guard-card').innerText(), /已设 2 \/ 2/);
        const activityText = await page.locator('#activity-card').innerText();
        assert.match(activityText, /防守卖出 麦浪农庄 20 股/);
        assert.match(activityText, /个股防守线/);
        assert.match(activityText, /相对设置时现价回撤 1%/);
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'desktop-guard-after.png'), fullPage: true });

        // 刷新：防守线、默认保护参数与冷静记录仍在
        await page.reload({ waitUntil: 'load' });
        await page.waitForSelector('.stock-row');
        assert.equal((await page.locator('#topbar-day').innerText()).trim(), 'D3');
        saved = await readSaved(page);
        assert.equal(saved.accounts.you.guardCooldown.WHEAT, 2);
        assert.match(await page.locator('#guard-card').innerText(), /已设 2 \/ 2/);
        assert.equal(await page.locator('#offline-window').inputValue(), '25');
        assert.equal(await page.locator('#offline-pct').inputValue(), '10');
        assert.equal(await page.locator('#guard-card [data-action="toggle-offline-protection"]').getAttribute('aria-checked'), 'true');
        assert.match(await page.locator('.guard-editor-head').innerText(), /红石智造/);
        assert.equal(await page.locator('.guard-type-btn[data-value="windowHigh"]').getAttribute('aria-pressed'), 'true');
        assert.equal(await page.locator('#guard-window').inputValue(), '5');
        assert.equal(await page.locator('#guard-pct').inputValue(), '15');
    } finally {
        await closePage(opened);
    }
});

test('手机宽度手动模式：390px 无横向溢出，今日收盘单与切换行情可用', { timeout: 60000 }, async function () {
    const opened = await newPage({
        viewport: { width: 390, height: 844 },
        deviceScaleFactor: 2
    });
    const page = opened.page;
    try {
        const overflow = await page.evaluate(function () {
            return document.documentElement.scrollWidth - window.innerWidth;
        });
        assert.ok(overflow <= 1, '手机端出现横向溢出：' + overflow + 'px');
        const tradeBox = await page.locator('#trade-card').boundingBox();
        assert.ok(tradeBox && tradeBox.width <= 390, '交易卡不应超出手机视口');
        assert.equal(await page.locator('[data-action="trade-type"]').count(), 0);
        assert.equal(await page.locator('#price-input').count(), 0);
        assert.match(await page.locator('#trade-card').innerText(), /今日收盘单/);
        await prepareFullShot(page);
        await page.screenshot({ path: path.join(shotsDir, 'mobile-top.png') });
        await page.screenshot({ path: path.join(shotsDir, 'mobile-day1.png'), fullPage: true });

        await page.locator('.stock-row[data-ticker="WHEAT"]').click();
        await page.waitForFunction(function () {
            const row = document.querySelector('.stock-row[data-ticker="WHEAT"]');
            const trade = document.getElementById('trade-card');
            return row && row.getAttribute('aria-pressed') === 'true' && trade && trade.textContent.includes('WHEAT · 农业');
        });
        assert.match(await page.locator('#chart-card').innerText(), /麦浪农庄/);
        assert.match(await page.locator('#trade-card').innerText(), /WHEAT · 农业/);
        const overflowAfter = await page.evaluate(function () {
            return document.documentElement.scrollWidth - window.innerWidth;
        });
        assert.ok(overflowAfter <= 1, '切换股票后手机端出现横向溢出：' + overflowAfter + 'px');
    } finally {
        await closePage(opened);
    }
});
