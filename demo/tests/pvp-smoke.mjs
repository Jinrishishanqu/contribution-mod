// 玩家盘（真人 PvP 房）多标签页浏览器端到端测试。
// 运行：node --test demo/tests/pvp-smoke.mjs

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

async function openContext(options) {
    const opts = options || {};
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
    return { context: context, page: page, errors: errors };
}

async function closePage(opened) {
    await opened.context.close();
    assert.deepEqual(opened.errors, [], '页面不应出现控制台错误或未捕获异常');
}

async function cleanShot(page, name, fullPage) {
    await page.evaluate(function () {
        document.querySelectorAll('.toast').forEach(function (node) { node.remove(); });
        // 页面启用了平滑滚动：截图前强制瞬时回到顶部，避免固定定位的跳过链接出现在长截图中间。
        document.documentElement.style.scrollBehavior = 'auto';
        window.scrollTo({ top: 0, left: 0, behavior: 'instant' });
    });
    await page.waitForTimeout(120);
    await page.screenshot({ path: path.join(shotsDir, name), fullPage: fullPage !== false });
}

async function assertNoOverflow(page, label) {
    const info = await page.evaluate(function () {
        return { scrollWidth: document.documentElement.scrollWidth, clientWidth: document.documentElement.clientWidth };
    });
    assert.ok(info.scrollWidth <= info.clientWidth + 1, label + ' 不应横向溢出：' + JSON.stringify(info));
}

async function createRoom(page, name, seed, options) {
    const opts = options || {};
    const simulate = opts.simulate === false ? '&simulate=0' : '';
    await page.goto(baseURL + '?seed=' + encodeURIComponent(seed || '20260601') + simulate, { waitUntil: 'load' });
    await page.waitForSelector('.lobby-title');
    await page.fill('#create-name', name);
    await page.click('[data-action="create-room"]');
    await page.waitForSelector('.game-screen:not([hidden]) .market-row');
    return (await page.textContent('#room-code')).trim();
}

async function joinRoom(page, room, name) {
    await page.goto(baseURL + '?room=' + encodeURIComponent(room), { waitUntil: 'load' });
    await page.waitForSelector('.lobby-title');
    assert.equal(await page.inputValue('#join-code'), room, '房间号应从链接预填');
    await page.fill('#join-name', name);
    await page.click('[data-action="join-room"]');
    await page.waitForSelector('.game-screen:not([hidden]) .market-row');
}

async function submitArena(page, side, stake) {
    await page.click('[data-action="pick-arena-side"][data-side="' + side + '"]');
    await page.fill('#arena-stake', String(stake));
    await page.click('[data-action="submit-arena"]');
    await page.waitForFunction(function (expectedSide) {
        const active = document.querySelector('#arena-panel .order-active');
        return active && active.textContent.indexOf(expectedSide === 'up' ? '看涨' : '看跌') >= 0;
    }, side);
}

async function submitSystem(page, ticker, qty) {
    await page.selectOption('#sys-ticker', ticker);
    await page.fill('#sys-qty', String(qty));
    await page.click('[data-action="submit-system-order"]');
    await page.waitForSelector('#system-panel .order-active');
}

async function submitPeer(page, side, ticker, qty, price) {
    await page.click('[data-action="pick-peer-side"][data-side="' + side + '"]');
    await page.selectOption('#peer-ticker', ticker);
    await page.fill('#peer-qty', String(qty));
    await page.fill('#peer-price', String(price));
    await page.click('[data-action="submit-peer-order"]');
    await page.waitForFunction(function (expected) {
        const active = document.querySelector('#peer-panel .order-active');
        return active && active.textContent.indexOf(expected) >= 0;
    }, side === 'buy' ? '买入' : '卖出');
}

async function ready(page) {
    await page.click('[data-action="ready"][data-ready="1"]');
}

async function waitReport(page, day) {
    await page.waitForFunction(function (expectedDay) {
        const heading = document.querySelector('#last-report h2');
        return heading && heading.textContent.indexOf('第 ' + expectedDay + ' 日收盘结果') >= 0;
    }, day);
}

before(async function () {
    const started = await startServer();
    serverProcess = started.child;
    baseURL = started.url;
    browser = await chromium.launch({
        headless: true,
        executablePath: browserPath,
        args: ['--no-first-run', '--no-default-browser-check']
    });
});

after(async function () {
    if (browser) await browser.close();
    if (serverProcess) {
        serverProcess.kill();
        serverProcess = null;
    }
});

test('01 大厅与开房：70/30 说明、默认模拟陪练、房间状态、规则弹层与单人准备不误触发', async function () {
    const a = await openContext();
    const page = a.page;
    await page.goto(baseURL + '?seed=20260601', { waitUntil: 'load' });
    await page.waitForSelector('.lobby-title');
    assert.match(await page.textContent('.lobby-title'), /真人优先，单人也能开局/);
    assert.match(await page.textContent('.lobby-notes'), /模拟陪练/);
    assert.equal(await page.locator('#create-simulate').isChecked(), true);
    assert.equal(await page.locator('#create-autopilot').isChecked(), false);
    assert.equal(await page.locator('.feature-card').count(), 3);
    await assertNoOverflow(page, '大厅桌面');
    await cleanShot(page, 'pvp-lobby.png');

    await page.fill('#create-name', '红石工坊主');
    await page.click('[data-action="create-room"]');
    await page.waitForSelector('.game-screen:not([hidden]) .market-row');
    const room = (await page.textContent('#room-code')).trim();
    assert.match(room, /^[A-Z0-9]{4}$/);
    assert.equal(await page.locator('.player-row').count(), 5);
    assert.equal(await page.locator('#ranking-panel .pill-sim').count(), 4);
    assert.match(await page.textContent('#hero-title, .hero-title'), /第 1 个交易日/);
    assert.match(await page.textContent('.hero-kicker'), /玩家 PvP 房/);
    assert.match(await page.textContent('.hero-kicker'), /1 位真人 \+ 4 位模拟陪练/);
    assert.match(await page.textContent('#ranking-panel .panel-head'), /1 真人 \+ 4 模拟/);
    assert.equal(await page.locator('.market-row').count(), 6);
    assert.equal(await page.locator('.news-item').count(), 2);
    assert.ok(await page.locator('#arena-panel .stake-list .sim-tag').count() >= 1, '陪练应已参加擂台下注');
    assert.ok(await page.locator('#peer-panel .book-grid .sim-tag').count() >= 1, '陪练应已在玩家盘挂单');
    assert.match(await page.textContent('#last-report'), /还没有收盘记录/);
    assert.equal(await page.getAttribute('#topbar-right a[href="offline.html"]', 'href'), 'offline.html');

    // 单人准备：4 位陪练已自动就绪，但只有 1 位真人时仍不触发自动收盘
    await ready(page);
    await page.waitForSelector('.status-box.ready');
    assert.match(await page.textContent('.status-box'), /仅凭 1 位真人不会自动收盘/);
    assert.match(await page.textContent('.status-box'), /当前只有你 1 位真人 \+ 4 位模拟陪练/);
    assert.match(await page.textContent('.day-badge'), /D1/);
    assert.equal(await page.locator('#arena-stake').isDisabled(), true);
    assert.equal(await page.locator('[data-action="toggle-simulated"]').isDisabled(), true);
    assert.match(await page.textContent('#last-report'), /还没有收盘记录/);
    await page.click('[data-action="ready"][data-ready="0"]');
    await page.waitForFunction(function () { return !document.querySelector('.status-box.ready'); });
    assert.equal(await page.locator('#arena-stake').isDisabled(), false);
    assert.equal(await page.locator('[data-action="toggle-simulated"]').isDisabled(), false);

    // 房主一键移除/补入模拟陪练
    page.once('dialog', function (dialog) { dialog.accept(); });
    await page.click('[data-action="toggle-simulated"]');
    await page.waitForFunction(function () { return document.querySelectorAll('.player-row').length === 1; });
    assert.equal(await page.locator('#ranking-panel .pill-sim').count(), 0);
    assert.doesNotMatch(await page.textContent('.hero-kicker'), /模拟陪练/);
    assert.match(await page.textContent('#peer-panel'), /还没有买单/);
    assert.match(await page.textContent('#arena-panel .stake-list'), /还没有人下注/);
    page.once('dialog', function (dialog) { dialog.accept(); });
    await page.click('[data-action="toggle-simulated"]');
    await page.waitForFunction(function () { return document.querySelectorAll('.player-row').length === 5; });
    assert.equal(await page.locator('#ranking-panel .pill-sim').count(), 4);
    assert.match(await page.textContent('.hero-kicker'), /1 位真人 \+ 4 位模拟陪练/);

    // 同一标签页刷新后身份保留
    await page.reload({ waitUntil: 'load' });
    await page.waitForSelector('.game-screen:not([hidden]) .market-row');
    assert.equal((await page.textContent('#room-code')).trim(), room);
    assert.equal(await page.locator('.player-row').count(), 5);
    assert.equal(await page.locator('#ranking-panel .pill-sim').count(), 4);

    // 规则弹层与 Esc 关闭
    await page.click('#topbar-right [data-action="rules"]');
    await page.waitForSelector('.modal');
    const rules = await page.textContent('.modal');
    assert.match(rules, /70% PvP · 40% 多空擂台/);
    assert.match(rules, /30% 系统侧/);
    assert.match(rules, /模拟陪练/);
    assert.match(rules, /托管我自己/);
    assert.match(rules, /真人席位/);
    assert.match(rules, /自动收盘仍只认真人/);
    assert.match(rules, /至少 2 位真人/);
    await page.keyboard.press('Escape');
    await page.waitForFunction(function () { return !document.querySelector('.modal'); });

    await cleanShot(page, 'pvp-desktop-solo.png');
    await assertNoOverflow(page, '单人带模拟陪练房间桌面');
    await closePage(a);
});

test('02 大厅错误提示与离线练习入口仍然可用', async function () {
    const a = await openContext();
    const page = a.page;
    await page.goto(baseURL, { waitUntil: 'load' });
    await page.waitForSelector('.lobby-title');
    await page.click('#topbar-right [data-action="rules"]');
    await page.waitForSelector('.modal');
    await page.keyboard.press('Escape');
    await page.waitForFunction(function () { return !document.querySelector('.modal'); });

    await page.fill('#join-code', 'ZZZZ');
    await page.fill('#join-name', '误入者');
    await page.click('[data-action="join-room"]');
    await page.waitForFunction(function () {
        const node = document.querySelector('#lobby-error');
        return node && node.textContent.trim().length > 0;
    });
    assert.match(await page.textContent('#lobby-error'), /房间不存在/);
    // 故意加入不存在的房间会让浏览器为 fetch 的 404 打一条控制台错误；
    // 业务错误已在上方断言，这里只剔除这条预期内的资源错误，其余仍由 closePage 严格检查。
    await page.waitForTimeout(100);
    a.errors = a.errors.filter(function (item) {
        return item.indexOf('status of 404 (Not Found)') < 0;
    });

    await page.click('#topbar-right a[href="offline.html"]');
    await page.waitForSelector('.stock-row');
    assert.match(await page.textContent('body'), /离线演示 · 你与 4 位模拟乡邻同场/);
    assert.equal(await page.locator('#guard-card').count() > 0, true);
    await closePage(a);
});

test('03 双真人连续两日：擂台、系统盘、玩家盘交叉成交与自动收盘', async function () {
    const a = await openContext();
    const b = await openContext();
    const pa = a.page;
    const pb = b.page;
    const room = await createRoom(pa, '红石工坊主', '20260601', { simulate: false });
    await joinRoom(pb, room, '小麦面包');
    await pa.waitForFunction(function () { return document.querySelectorAll('.player-row').length === 2; });
    assert.equal(await pb.locator('.player-row').count(), 2);
    assert.equal(await pa.locator('#ranking-panel .pill-sim').count(), 0);
    assert.match(await pb.textContent('.hero-kicker'), /2 位真人/);
    assert.doesNotMatch(await pb.textContent('.hero-kicker'), /模拟陪练/);

    // 第 1 日：两人都走系统盘买 2 股 REDS，同时擂台对赌
    await submitArena(pa, 'up', 100);
    await submitSystem(pa, 'REDS', 2);
    await submitArena(pb, 'down', 100);
    await submitSystem(pb, 'REDS', 2);
    await pa.waitForFunction(function () {
        return document.querySelectorAll('#arena-panel .stake-chip').length === 2;
    });
    assert.match(await pa.textContent('#arena-panel .stake-list'), /红石工坊主/);
    assert.match(await pa.textContent('#arena-panel .stake-list'), /小麦面包/);
    assert.match(await pa.textContent('#arena-pool-up'), /100/);
    assert.match(await pa.textContent('#arena-pool-down'), /100/);

    // 甲先准备：锁定输入；乙未准备时不会自动收盘
    await ready(pa);
    await pa.waitForSelector('.status-box.ready');
    assert.equal(await pa.locator('#arena-stake').isDisabled(), true);
    await pa.waitForTimeout(350);
    assert.match(await pb.textContent('.day-badge'), /D1/);
    await pb.waitForFunction(function () {
        const node = document.querySelector('.status-box');
        return node && node.textContent.indexOf('1 / 2 位真人已准备') >= 0;
    }, null, { timeout: 8000 });
    assert.match(await pb.textContent('.status-box'), /1 \/ 2 位真人已准备/);

    // 乙准备 -> 全员准备，系统自动收盘进入 D2
    await ready(pb);
    await waitReport(pa, 1);
    await waitReport(pb, 1);
    assert.match(await pa.textContent('.day-badge'), /D2/);
    assert.match(await pb.textContent('.day-badge'), /D2/);
    assert.equal(await pa.locator('#arena-panel .order-active').count(), 0);
    assert.equal(await pa.locator('#peer-panel .order-active').count(), 0);
    assert.equal(await pa.locator('#system-panel .order-active').count(), 0);
    const report1 = await pa.textContent('#last-report');
    assert.match(report1, /全员准备 · 系统自动收盘/);
    assert.match(report1, /多空擂台/);
    assert.match(report1, /系统盘成交/);
    assert.equal(await pa.locator('#last-report .trade-row').count(), 2);
    assert.equal(await pa.locator('#portfolio-panel .holding-row').count(), 1);
    assert.match(await pa.textContent('#portfolio-panel'), /持仓 2 股/);
    assert.match(await pb.textContent('#portfolio-panel'), /持仓 2 股/);
    await cleanShot(pa, 'pvp-desktop-day1-closed.png');

    // 第 2 日：甲挂玩家盘买 1 股 @300，乙挂卖 1 股 @100 -> 收盘应 @200 成交，玩家盘零手续费
    await submitPeer(pa, 'buy', 'REDS', 1, 300);
    await pb.waitForFunction(function () {
        const book = document.querySelector('#peer-panel');
        return book && book.textContent.indexOf('红石工坊主') >= 0 && book.textContent.indexOf('@ 300') >= 0;
    });
    await submitPeer(pb, 'sell', 'REDS', 1, 100);
    await pa.waitForFunction(function () {
        const book = document.querySelector('#peer-panel');
        return book && book.textContent.indexOf('小麦面包') >= 0 && book.textContent.indexOf('@ 100') >= 0;
    });
    assert.match(await pa.textContent('#peer-panel'), /红石工坊主（我）/);
    assert.match(await pb.textContent('#peer-panel'), /小麦面包（我）/);
    await cleanShot(pa, 'pvp-desktop-orders.png');

    await ready(pa);
    await ready(pb);
    await waitReport(pa, 2);
    await waitReport(pb, 2);
    assert.match(await pa.textContent('.day-badge'), /D3/);
    const report2 = await pa.textContent('#last-report');
    assert.match(report2, /红石工坊主/);
    assert.match(report2, /小麦面包/);
    assert.match(report2, /@ 200/);
    assert.match(report2, /玩家盘 P2P 成交/);
    assert.equal(await pa.locator('#last-report .trade-row').count(), 1);
    assert.match(await pa.textContent('#portfolio-panel'), /持仓 3 股/);
    assert.match(await pb.textContent('#portfolio-panel'), /持仓 1 股/);
    assert.match(await pa.textContent('#peer-panel'), /红石工坊主/);
    assert.match(await pb.textContent('#peer-panel'), /红石工坊主/);
    await cleanShot(pa, 'pvp-desktop-closed.png');
    await assertNoOverflow(pa, '游戏桌面');
    await closePage(a);
    await closePage(b);
});

test('04 房主权限、立即收盘、重开演示与离开交接', async function () {
    const a = await openContext();
    const b = await openContext();
    const pa = a.page;
    const pb = b.page;
    const room = await createRoom(pa, '房东', '20260601', { simulate: false });
    await joinRoom(pb, room, '房客');
    await pa.waitForFunction(function () { return document.querySelectorAll('.player-row').length === 2; });

    // 只有房主看到立即收盘/重开
    assert.equal(await pa.locator('[data-action="force-close"]').count(), 1);
    assert.equal(await pa.locator('[data-action="reset-room"]').count(), 1);
    assert.equal(await pb.locator('[data-action="force-close"]').count(), 0);
    assert.equal(await pb.locator('[data-action="reset-room"]').count(), 0);

    // 房主立即收盘：按已提交的系统盘买单成交
    await submitSystem(pa, 'ENCH', 1);
    pa.once('dialog', function (dialog) { dialog.accept(); });
    await pa.click('[data-action="force-close"]');
    await waitReport(pa, 1);
    await waitReport(pb, 1);
    assert.match(await pa.textContent('#last-report'), /房主 房东 立即收盘/);
    assert.match(await pa.textContent('#portfolio-panel'), /附魔书坊/);

    // 重开演示：全员回到 D1、10,000，历史与持仓清空
    pa.once('dialog', function (dialog) { dialog.accept(); });
    await pa.click('[data-action="reset-room"]');
    await pa.waitForFunction(function () {
        const badge = document.querySelector('.day-badge');
        const report = document.querySelector('#last-report');
        return badge && badge.textContent.indexOf('D1') >= 0 && report && report.textContent.indexOf('还没有收盘记录') >= 0;
    });
    await pb.waitForFunction(function () {
        const badge = document.querySelector('.day-badge');
        return badge && badge.textContent.indexOf('D1') >= 0;
    });
    assert.match(await pa.textContent('.hero-side'), /10,000/);
    assert.equal(await pa.locator('#portfolio-panel .holding-row').count(), 0);

    // 房主离开：本机回大厅，席位保留，房主自动转给下一位真人
    pa.once('dialog', function (dialog) { dialog.accept(); });
    await pa.click('[data-action="leave-room"]');
    await pa.waitForSelector('.lobby-title');
    await pb.waitForSelector('[data-action="force-close"]', { timeout: 8000 });
    assert.equal(await pb.locator('[data-action="reset-room"]').count(), 1);
    assert.match(await pb.textContent('#ranking-panel'), /房主/);
    await closePage(a);
    await closePage(b);
});

test('05 手机 390px：大厅与房间无横向溢出，核心操作可用', async function () {
    const m = await openContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
    const d = await openContext();
    const pm = m.page;
    const pd = d.page;
    await pm.goto(baseURL + '?seed=20260601', { waitUntil: 'load' });
    await pm.waitForSelector('.lobby-title');
    await assertNoOverflow(pm, '手机大厅');
    await cleanShot(pm, 'pvp-mobile-lobby.png', false);
    await pm.fill('#create-name', '小服玩家');
    await pm.click('[data-action="create-room"]');
    await pm.waitForSelector('.game-screen:not([hidden]) .market-row');
    const room = (await pm.textContent('#room-code')).trim();
    await joinRoom(pd, room, '桌面房友');
    await pm.waitForFunction(function () {
        return document.querySelectorAll('.player-row').length === 5 &&
            document.querySelectorAll('#ranking-panel .pill-sim').length === 3;
    });
    assert.match(await pm.textContent('.hero-kicker'), /2 位真人 \+ 3 位模拟陪练/);
    assert.ok(await pm.locator('#arena-panel .stake-list .sim-tag').count() >= 1, '陪练应已参加擂台下注');
    assert.ok(await pm.locator('#peer-panel .book-grid .sim-tag').count() >= 1, '陪练应已在玩家盘挂单');

    await submitArena(pm, 'up', 100);
    await submitSystem(pm, 'REDS', 1);
    await assertNoOverflow(pm, '手机游戏主界面');
    await cleanShot(pm, 'pvp-mobile-top.png', false);
    await cleanShot(pm, 'pvp-mobile-full.png', true);
    await closePage(m);
    await closePage(d);
});

test('06 单人模拟调试：陪练参与三类市场、立即收盘结算与连续两日', async function () {
    const a = await openContext();
    const page = a.page;
    const room = await createRoom(page, '独行调试者');
    await page.waitForFunction(function () { return document.querySelectorAll('.player-row').length === 5; });
    assert.equal(await page.locator('#ranking-panel .pill-sim').count(), 4);
    assert.match(await page.textContent('.hero-kicker'), /1 位真人 \+ 4 位模拟陪练/);
    assert.ok(await page.locator('#arena-panel .stake-list .sim-tag').count() >= 1, '陪练应已在擂台挂出下注');
    assert.ok(await page.locator('#peer-panel .book-grid .sim-tag').count() >= 1, '陪练应已在玩家盘挂单');
    assert.ok(await page.locator('#peer-panel .book-grid .book-row').count() >= 1, '玩家盘应有可见陪练委托');
    assert.equal(await page.locator('#ranking-panel .player-row .pill-teal').count(), 4, '4 位陪练应全部就绪');

    // 只有 1 位真人：立即收盘由房主手动触发，按陪练已提交的三类操作结算
    page.once('dialog', function (dialog) { dialog.accept(); });
    await page.click('[data-action="force-close"]');
    await waitReport(page, 1);
    assert.match(await page.textContent('.day-badge'), /D2/);
    const report1 = await page.textContent('#last-report');
    assert.match(report1, /房主 独行调试者 立即收盘/);
    assert.match(report1, /多空擂台/);
    assert.match(report1, /玩家盘 P2P 成交/);
    assert.match(report1, /本日没有玩家盘成交/);
    assert.match(report1, /系统盘成交/);
    assert.ok(await page.locator('#last-report .sim-tag').count() >= 4, 'D1 收盘台账应清楚标出模拟陪练');
    assert.match(report1, /4 张/);

    // 第 2 日：陪练在玩家盘互为对手成交
    page.once('dialog', function (dialog) { dialog.accept(); });
    await page.click('[data-action="force-close"]');
    await waitReport(page, 2);
    assert.match(await page.textContent('.day-badge'), /D3/);
    const report2 = await page.textContent('#last-report');
    assert.doesNotMatch(report2, /本日没有玩家盘成交/);
    assert.ok(await page.locator('#last-report .sim-tag').count() >= 2, 'D2 玩家盘成交应显示双方模拟标记');
    assert.ok(await page.locator('#peer-panel #peer-trades .trade-row').count() >= 1, '最近玩家盘成交应出现在 D2');
    assert.ok(await page.locator('#peer-panel #peer-trades .sim-tag').count() >= 2, '最近玩家盘成交应带模拟标记');
    assert.match(await page.textContent('.hero-side'), /10,000/);
    assert.match(await page.textContent('.hero-kicker'), /1 位真人 \+ 4 位模拟陪练/);
    await assertNoOverflow(page, '单人带模拟陪练收盘后');
    await cleanShot(page, 'pvp-desktop-sim-close.png');
    await closePage(a);
});

test('07 托管我自己：创建时开启、策略代操作与托管说明、收盘台账标记、关闭交还手动与手机布局', async function () {
    const a = await openContext();
    const page = a.page;
    await page.goto(baseURL + '?seed=20260601&autopilot=1', { waitUntil: 'load' });
    await page.waitForSelector('.lobby-title');
    assert.equal(await page.locator('#create-simulate').isChecked(), true);
    assert.equal(await page.locator('#create-autopilot').isChecked(), true, '?autopilot=1 应默认勾选托管我自己');
    await page.fill('#create-name', '托管调试员');
    await page.click('[data-action="create-room"]');
    await page.waitForSelector('.game-screen:not([hidden]) .market-row');

    const room = (await page.textContent('#room-code')).trim();
    assert.equal(await page.locator('.player-row').count(), 5);
    assert.equal(await page.locator('.player-row.autopilot').count(), 1, '只有“我”的真人席位带托管标记');
    assert.equal(await page.locator('#ranking-panel .pill-sim').count(), 4);
    assert.equal(await page.locator('#ranking-panel .pill.auto-tag').count(), 1);
    assert.match(await page.textContent('.hero-kicker'), /1 位真人（我托管中） \+ 4 位模拟陪练/);
    assert.match(await page.textContent('.hero-side'), /托管中：模拟真人策略已接管我的席位/);
    assert.match(await page.textContent('.hero-side'), /至少 2 位真人才能自动收盘/);
    const toggle = page.locator('[data-action="toggle-autopilot"]');
    assert.ok(await toggle.evaluate(function (el) { return el.classList.contains('on'); }), '托管开关应处于开启态');
    assert.equal(await toggle.getAttribute('aria-checked'), 'true');
    assert.match(await page.textContent('.auto-ready-pill'), /托管中 · 已代我准备/);
    assert.equal(await page.locator('.hero-actions [data-action="ready"]').count(), 0, '托管时不再显示手动准备按钮');
    assert.equal(await page.locator('.auto-note').count(), 3, '擂台、玩家盘、系统盘都应显示托管说明');
    assert.equal(await page.locator('#arena-panel .order-active').count(), 1);
    assert.equal(await page.locator('#peer-panel .order-active').count(), 1);
    // 系统盘补货按自动席位轮换（每 3 个席位轮到 1–2 位），托管真人首日不一定轮到；
    // 是否轮到都不影响“托管说明 + 控件锁定”，不能假设每天都有系统盘挂单。
    assert.equal(await page.locator('#system-panel .auto-note').count(), 1);
    assert.ok(await page.locator('#system-panel .order-active').count() <= 1);
    assert.equal(await page.locator('#arena-stake').isDisabled(), true);
    assert.equal(await page.locator('#peer-qty').isDisabled(), true);
    assert.equal(await page.locator('#sys-qty').isDisabled(), true);
    assert.ok(await page.locator('#arena-panel .stake-list .auto-tag').count() >= 1, '我的擂台票应带“托管”标记');
    assert.ok(await page.locator('#peer-panel .book-grid .auto-tag').count() >= 1, '我的玩家盘挂单应带“托管”标记');
    const heroMeta = await page.evaluate(function () {
        const el = document.querySelector('#arena-panel .auto-note') || document.querySelector('.auto-note');
        const style = el ? getComputedStyle(el) : null;
        return { tag: document.querySelector('.auto-tag') ? getComputedStyle(document.querySelector('.auto-tag')).color : '', noteBorder: style ? style.borderStyle : '' };
    });
    assert.ok(heroMeta.tag && heroMeta.tag !== 'rgb(0, 0, 0)', '托管标记应有可见样式');
    assert.equal(heroMeta.noteBorder, 'dashed', '托管说明应有自己的样式');

    // 单人托管仍不会触发自动收盘；房主立即收盘按策略的三类操作结算
    assert.match(await page.textContent('.status-box'), /至少 2 位真人才能自动收盘/);
    page.once('dialog', function (dialog) { dialog.accept(); });
    await page.click('[data-action="force-close"]');
    await waitReport(page, 1);
    assert.match(await page.textContent('.day-badge'), /D2/);
    const report1 = await page.textContent('#last-report');
    assert.match(report1, /房主 托管调试员 立即收盘/);
    assert.match(report1, /托管/);
    assert.ok(await page.locator('#last-report .auto-tag').count() >= 1, '收盘台账里我的擂台/系统盘成交应带“托管”标记');
    assert.equal(await page.locator('.auto-note').count(), 3, '进入下一日后托管策略继续代我安排');
    assert.equal(await page.locator('.autopilot-switch.on').count(), 1);
    await assertNoOverflow(page, '桌面托管我自己');
    await cleanShot(page, 'pvp-desktop-autopilot.png');

    // 关闭托管：释放当日自动计划、冻结与准备状态，交还手动
    await page.click('[data-action="toggle-autopilot"]');
    await page.waitForFunction(function () {
        const el = document.querySelector('[data-action="toggle-autopilot"]');
        return el && !el.classList.contains('on') && document.querySelectorAll('#arena-panel .auto-note').length === 0;
    });
    assert.equal(await page.locator('.auto-note').count(), 0);
    assert.equal(await page.locator('.autopilot-switch.on').count(), 0);
    assert.equal(await page.locator('.player-row.autopilot').count(), 0);
    assert.equal(await page.locator('#ranking-panel .pill.auto-tag').count(), 0);
    assert.equal(await page.locator('.hero-actions .pill-teal').count(), 0, '我的“已准备”应随托管一起取消');
    assert.equal(await page.locator('.status-box.ready').count(), 0);
    assert.match(await page.textContent('.status-box'), /还在决策，未准备/);
    assert.equal(await page.locator('#arena-panel .order-active').count(), 0);
    assert.equal(await page.locator('#peer-panel .order-active').count(), 0);
    assert.equal(await page.locator('#system-panel .order-active').count(), 0);
    assert.equal(await page.locator('#arena-stake').isDisabled(), false);
    assert.equal(await page.locator('.hero-actions [data-action="ready"]').count(), 1);
    await submitArena(page, 'up', 20);
    assert.match(await page.textContent('#arena-panel .order-active'), /看涨/);
    // 刷新保留关闭托管的手动结果
    await page.reload({ waitUntil: 'load' });
    await page.waitForSelector('.game-screen:not([hidden]) .market-row');
    assert.equal((await page.textContent('#room-code')).trim(), room);
    assert.equal(await page.locator('.autopilot-switch.on').count(), 0);
    assert.match(await page.textContent('#arena-panel .order-active'), /看涨/);
    assert.equal(await page.locator('.auto-note').count(), 0);

    // 再次开启：接管手动下注，自动安排并代准备；仍可重新关闭
    await page.click('[data-action="toggle-autopilot"]');
    await page.waitForFunction(function () {
        const el = document.querySelector('[data-action="toggle-autopilot"]');
        return el && el.classList.contains('on') && document.querySelectorAll('.auto-note').length === 3;
    });
    assert.equal(await page.locator('.autopilot-switch.on').count(), 1);
    assert.equal(await page.locator('#arena-panel .order-active').count(), 1);
    assert.equal(await page.locator('#peer-panel .order-active').count(), 1);
    assert.equal(await page.locator('#system-panel .auto-note').count(), 1);
    assert.ok(await page.locator('#system-panel .order-active').count() <= 1);
    assert.equal(await page.locator('#arena-stake').isDisabled(), true);
    await closePage(a);

    // 手机宽度单人托管房间
    const m = await openContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
    const mp = m.page;
    await mp.goto(baseURL + '?seed=20260601&autopilot=1', { waitUntil: 'load' });
    await mp.waitForSelector('.lobby-title');
    await assertNoOverflow(mp, '手机大厅托管选项');
    await mp.fill('#create-name', '手机托管员');
    await mp.click('[data-action="create-room"]');
    await mp.waitForSelector('.game-screen:not([hidden]) .market-row');
    assert.equal(await mp.locator('.autopilot-switch.on').count(), 1);
    assert.equal(await mp.locator('.auto-note').count(), 3);
    assert.equal(await mp.locator('.player-row.autopilot').count(), 1);
    await assertNoOverflow(mp, '手机单人托管房间');
    await cleanShot(mp, 'pvp-mobile-autopilot-top.png', false);
    await cleanShot(mp, 'pvp-mobile-autopilot-full.png');
    await closePage(m);
});

test('08 体验与可访问性：公开房间列表、真实配比条、规则弹层焦点与手机快捷栏', async function () {
    const a = await openContext();
    const page = a.page;
    const room = await createRoom(page, '公开房主');
    await page.waitForFunction(function () { return document.querySelectorAll('.player-row').length === 5; });

    // 收盘前没有成交额，不显示目标配比冒充实测配比。
    assert.equal((await page.textContent('.ratio-card .ratio-labels .pvp strong')).trim(), '0.0% 玩家对玩家');
    assert.equal(await page.locator('.ratio-fill-arena').count(), 1);
    assert.equal(await page.locator('.ratio-fill-peer').count(), 1);
    assert.equal(await page.locator('.ratio-fill-system').count(), 1);

    // 玩法说明：dialog 语义、背景 inert、初始焦点、Tab 循环、Escape 关闭并还原焦点、读屏播报。
    const rulesTrigger = page.locator('#topbar-right [data-action="rules"]');
    await rulesTrigger.focus();
    await page.keyboard.press('Enter');
    await page.waitForSelector('#modal-root .modal');
    assert.equal(await page.getAttribute('#modal-root .modal', 'role'), 'dialog');
    assert.equal(await page.getAttribute('#modal-root .modal', 'aria-modal'), 'true');
    assert.equal(await page.evaluate(function () { return document.querySelector('.app-shell').inert; }), true);
    assert.equal(await page.evaluate(function () { return document.activeElement.classList.contains('modal-close'); }), true);
    await page.waitForFunction(function () {
        return document.querySelector('#live-status').textContent.indexOf('已打开玩法说明') >= 0;
    });
    await page.keyboard.press('Shift+Tab');
    assert.match(await page.evaluate(function () { return document.activeElement.textContent.trim(); }), /知道了/);
    await page.keyboard.press('Tab');
    assert.equal(await page.evaluate(function () { return document.activeElement.classList.contains('modal-close'); }), true);
    await page.keyboard.press('Tab');
    assert.equal(await page.evaluate(function () { return !!document.activeElement.closest('#modal-root'); }), true);
    await page.keyboard.press('Escape');
    await page.waitForSelector('#modal-root .modal', { state: 'detached' });
    assert.equal(await page.evaluate(function () { return document.querySelector('.app-shell').inert; }), false);
    assert.equal(await page.evaluate(function () { return document.activeElement && document.activeElement.dataset.action; }), 'rules');

    // 收盘后显示本房实测配比；三项金额口径合计为 100%。
    page.once('dialog', function (dialog) { dialog.accept(); });
    await page.click('[data-action="force-close"]');
    await waitReport(page, 1);
    const ratioAfter = (await page.textContent('.ratio-card .ratio-labels .pvp strong')).trim();
    assert.notEqual(ratioAfter, '0.0% 玩家对玩家');
    const ratioNote = await page.textContent('.ratio-card .ratio-target-note');
    assert.match(ratioNote, /本房实测口径/);
    assert.match(ratioNote, /手续费前/);
    assert.match(ratioNote, /结构目标 70% PvP \/ 30% 系统/);
    const widths = await page.evaluate(function () {
        return Array.prototype.map.call(document.querySelectorAll('.ratio-card .ratio-fill'), function (el) {
            return parseFloat(el.style.width);
        });
    });
    assert.ok(widths.every(function (value) { return Number.isFinite(value) && value >= 0; }));
    assert.ok(Math.abs(widths.reduce(function (sum, value) { return sum + value; }, 0) - 100) < 0.2);

    // 另一个无身份窗口在大厅看到公开房间；点一下只填房间号，不泄露任何凭据。
    const b = await openContext();
    const bp = b.page;
    await bp.goto(baseURL, { waitUntil: 'load' });
    await bp.waitForSelector('.lobby-title');
    const roomItem = bp.locator('#room-list .room-item[data-code="' + room + '"]');
    await roomItem.waitFor({ state: 'visible', timeout: 5000 });
    assert.match(await roomItem.textContent(), new RegExp(room));
    assert.match(await roomItem.textContent(), /1 位真人 \+ 4 位模拟/);
    assert.ok(!/token|credential|secret/i.test(await bp.locator('#room-list').innerHTML()), '公开房间列表不应包含任何身份凭据');
    await bp.evaluate(function () {
        document.querySelectorAll('.toast').forEach(function (node) { node.remove(); });
    });
    await bp.locator('.lobby-rooms').scrollIntoViewIfNeeded();
    await bp.waitForTimeout(150);
    await bp.locator('.lobby-rooms').screenshot({ path: path.join(shotsDir, 'pvp-lobby-rooms.png') });
    await roomItem.click();
    assert.equal(await bp.inputValue('#join-code'), room);
    await bp.waitForFunction(function () {
        return document.querySelector('#live-status').textContent.indexOf('已填入房间号') >= 0;
    });
    await assertNoOverflow(bp, '大厅公开房间列表');
    await closePage(b);

    // 手机宽度：底部固定快捷栏可见，准备按钮可用，不横向溢出。
    const m = await openContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
    const mp = m.page;
    await mp.goto(baseURL + '?seed=20260601', { waitUntil: 'load' });
    await mp.waitForSelector('.lobby-title');
    await mp.fill('#create-name', '手机快捷操作');
    await mp.click('[data-action="create-room"]');
    await mp.waitForSelector('.game-screen:not([hidden]) .market-row');
    const bar = mp.locator('.mobile-action-bar');
    assert.equal(await bar.count(), 1);
    assert.equal(await bar.isVisible(), true);
    assert.equal(await bar.getAttribute('role'), 'region');
    const barStyle = await bar.evaluate(function (el) {
        const style = getComputedStyle(el);
        return { position: style.position, display: style.display };
    });
    assert.equal(barStyle.position, 'fixed');
    assert.equal(barStyle.display, 'flex');
    assert.equal(await bar.locator('[data-action="ready"]').count(), 1);
    assert.equal(await bar.locator('[data-action="force-close"]').count(), 1);
    await bar.locator('[data-action="ready"]').click();
    await mp.waitForFunction(function () {
        const node = document.querySelector('.mobile-action-bar');
        return node && node.textContent.indexOf('取消准备') >= 0;
    });
    await assertNoOverflow(mp, '手机底部快捷操作栏');
    await cleanShot(mp, 'pvp-mobile-sticky-bar.png', false);
    await closePage(m);
    await closePage(a);
});

test('09 自动播放与调速：仅房主、等待未准备真人、单人连续推进、自定义倍速持久化与暂停', async function () {
    // 两位真人：房主拥有自动播放控制，房客看不到；自动播放只按倍速推进，但绝不替未准备的真人跳过决定。
    const a = await openContext();
    const b = await openContext();
    const pa = a.page;
    const pb = b.page;
    const room = await createRoom(pa, '调速房主', '20260601');
    await joinRoom(pb, room, '手动房客');
    await pa.waitForFunction(function () {
        return document.querySelectorAll('.player-row').length === 5 &&
            document.querySelectorAll('#ranking-panel .pill-sim').length === 3;
    });
    assert.equal(await pa.locator('.autoplay-card').count(), 1, '房主应看到自动播放面板');
    assert.equal(await pb.locator('.autoplay-card').count(), 0, '房客不应看到自动播放面板');

    const speedInput = pa.locator('#autoplay-speed');
    const interval = pa.locator('.autoplay-card [data-autoplay-interval]');
    assert.equal(await pa.textContent('#autoplay-toggle'), '开启自动播放');
    assert.equal(await pa.getAttribute('#autoplay-toggle', 'aria-pressed'), 'false');
    assert.equal(await speedInput.inputValue(), '1');
    assert.equal(await speedInput.getAttribute('min'), '1');
    assert.equal(await speedInput.getAttribute('max'), '20');
    assert.equal((await interval.textContent()).trim(), '5');

    // 自定义任意倍速（非预设）：12.5× → 400ms，写入 localStorage。
    await speedInput.fill('12.5');
    await pa.keyboard.press('Tab');
    assert.equal(await speedInput.inputValue(), '12.5');
    assert.equal((await interval.textContent()).trim(), '0.4');
    assert.equal(await pa.evaluate(function () { return window.localStorage.getItem('blockExchangePvpAutoSpeed'); }), '12.5');

    // 越界即时标记、失焦夹取；预设与空值恢复；低于下限夹到 1×。
    await speedInput.fill('99');
    assert.equal(await speedInput.getAttribute('aria-invalid'), 'true');
    await pa.keyboard.press('Tab');
    assert.equal(await speedInput.inputValue(), '20');
    assert.equal(await speedInput.getAttribute('aria-invalid'), null);
    assert.equal((await interval.textContent()).trim(), '0.25');
    await pa.click('[data-action="set-speed"][data-speed="4"]');
    assert.equal(await speedInput.inputValue(), '4');
    assert.equal(await pa.getAttribute('[data-action="set-speed"][data-speed="4"]', 'aria-pressed'), 'true');
    assert.equal((await interval.textContent()).trim(), '1.25');
    await speedInput.fill('');
    await pa.keyboard.press('Tab');
    assert.equal(await speedInput.inputValue(), '4', '清空后失焦应恢复上一个倍速');
    await speedInput.fill('0.2');
    await pa.keyboard.press('Tab');
    assert.equal(await speedInput.inputValue(), '1');
    await speedInput.fill('12.5');
    await pa.keyboard.press('Tab');

    // 开启自动播放：自动启用“托管我自己”，但第二位真人未准备时只等待、不收盘。
    assert.equal(await pa.locator('.autopilot-switch.on').count(), 0);
    await pa.click('#autoplay-toggle');
    await pa.waitForFunction(function () {
        const button = document.querySelector('#autoplay-toggle');
        return button && button.getAttribute('aria-pressed') === 'true';
    });
    assert.equal(await pa.locator('.autopilot-switch.on').count(), 1, '自动播放应自动启用托管');
    assert.match(await pa.textContent('#autoplay-toggle'), /暂停自动播放/);
    assert.match(await pa.textContent('.hero-kicker'), /托管中/);
    await pa.waitForSelector('.autoplay-card.waiting');
    assert.match(await pa.textContent('#autoplay-title'), /等待其他真人准备/);
    await pa.waitForTimeout(650);
    assert.match(await pa.textContent('.day-badge'), /D1/);
    assert.match(await pb.textContent('.day-badge'), /D1/);

    // 房客准备 → 两真人全就绪，由既有规则自动收盘到 D2；进入下一日后再次等待。
    await ready(pb);
    await waitReport(pa, 1);
    await waitReport(pb, 1);
    assert.match(await pa.textContent('.day-badge'), /D2/);
    await pa.waitForSelector('.autoplay-card.waiting');
    await pa.waitForTimeout(650);
    assert.match(await pa.textContent('.day-badge'), /D2/);
    assert.match(await pb.textContent('.day-badge'), /D2/);
    assert.equal(await pa.locator('#autoplay-toggle').getAttribute('aria-pressed'), 'true', '等待期间自动播放保持开启');
    await ready(pb);
    await waitReport(pa, 2);
    assert.match(await pa.textContent('.day-badge'), /D3/);
    await closePage(a);
    await closePage(b);

    // 单人 + 4 位模拟陪练：自动播放自动托管并连续收盘，无需手点“房主立即收盘”。
    const c = await openContext();
    const pc = c.page;
    await pc.goto(baseURL + '?seed=20260601', { waitUntil: 'load' });
    await pc.waitForSelector('.lobby-title');
    await pc.fill('#create-name', '自动播放单人');
    await pc.click('[data-action="create-room"]');
    await pc.waitForSelector('.game-screen:not([hidden]) .market-row');
    assert.equal(await pc.locator('.autoplay-card').count(), 1);
    await pc.fill('#autoplay-speed', '20');
    await pc.keyboard.press('Tab');
    await pc.click('#autoplay-toggle');
    await pc.waitForFunction(function () {
        const button = document.querySelector('#autoplay-toggle');
        return button && button.getAttribute('aria-pressed') === 'true';
    });
    await pc.waitForFunction(function () {
        const badge = document.querySelector('.day-badge');
        return badge && /D(4|5|6)/.test(badge.textContent);
    }, null, { timeout: 8000 });
    assert.equal(await pc.locator('.autopilot-switch.on').count(), 1);
    assert.equal(await pc.locator('.autoplay-card.active').count(), 1);
    const reportHeading = await pc.textContent('#last-report h2');
    assert.match(reportHeading, /第 \d+ 日收盘结果/, '连续推进后应有最近一日的收盘报告');
    assert.ok(await pc.locator('#last-report .auto-tag').count() >= 1, '托管成交记录仍带托管标记');

    // 降速到 2× 后截图（面板保持运行中），再暂停：只停推进、不关闭托管。
    await pc.click('[data-action="set-speed"][data-speed="2"]');
    await assertNoOverflow(pc, '桌面自动播放房间');
    await cleanShot(pc, 'pvp-desktop-autoplay.png');
    await pc.click('#autoplay-toggle');
    await pc.waitForFunction(function () {
        const button = document.querySelector('#autoplay-toggle');
        return button && button.getAttribute('aria-pressed') === 'false';
    });
    assert.match(await pc.textContent('#autoplay-title'), /自动播放已暂停/);
    assert.equal(await pc.locator('.autopilot-switch.on').count(), 1, '暂停自动播放不应关闭托管');
    const pausedDay = (await pc.textContent('.day-badge')).match(/D(\d+)/)[1];
    await pc.waitForTimeout(1200);
    assert.equal((await pc.textContent('.day-badge')).match(/D(\d+)/)[1], pausedDay, '暂停后不应继续推进交易日');

    // 自定义倍速跨刷新保留；自动播放开关与每日推进不跨刷新自动继续。
    await pc.fill('#autoplay-speed', '12.5');
    await pc.keyboard.press('Tab');
    const roomCode = (await pc.textContent('#room-code')).trim();
    await pc.reload({ waitUntil: 'load' });
    await pc.waitForSelector('.game-screen:not([hidden]) .market-row');
    assert.equal((await pc.textContent('#room-code')).trim(), roomCode);
    assert.equal(await pc.locator('#autoplay-toggle').getAttribute('aria-pressed'), 'false');
    assert.equal(await pc.inputValue('#autoplay-speed'), '12.5');
    assert.equal((await pc.textContent('.autoplay-card [data-autoplay-interval]')).trim(), '0.4');
    assert.equal(await pc.locator('.autopilot-switch.on').count(), 1, '刷新后托管状态仍由房间保留');

    // 再次开启自动播放后关闭托管：两者互锁，自动播放随之暂停。
    await pc.click('#autoplay-toggle');
    await pc.waitForFunction(function () {
        const button = document.querySelector('#autoplay-toggle');
        return button && button.getAttribute('aria-pressed') === 'true';
    });
    await pc.waitForTimeout(700);
    await pc.click('[data-action="toggle-autopilot"]');
    await pc.waitForFunction(function () {
        const button = document.querySelector('#autoplay-toggle');
        return button && button.getAttribute('aria-pressed') === 'false' && !document.querySelector('.autopilot-switch.on');
    });
    assert.match(await pc.textContent('#autoplay-title'), /自动播放已暂停/);
    const stoppedDay = (await pc.textContent('.day-badge')).match(/D(\d+)/)[1];
    await pc.waitForTimeout(700);
    assert.equal((await pc.textContent('.day-badge')).match(/D(\d+)/)[1], stoppedDay);
    await closePage(c);

    // 手机 390px：自动播放面板完整可用、无横向溢出。
    const m = await openContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
    const pm = m.page;
    await pm.goto(baseURL + '?seed=20260601', { waitUntil: 'load' });
    await pm.waitForSelector('.lobby-title');
    await pm.fill('#create-name', '手机自动播放');
    await pm.click('[data-action="create-room"]');
    await pm.waitForSelector('.game-screen:not([hidden]) .market-row');
    await pm.fill('#autoplay-speed', '8');
    await pm.keyboard.press('Tab');
    await pm.click('#autoplay-toggle');
    await pm.waitForFunction(function () {
        const button = document.querySelector('#autoplay-toggle');
        return button && button.getAttribute('aria-pressed') === 'true';
    });
    await pm.waitForFunction(function () {
        const badge = document.querySelector('.day-badge');
        return badge && /D([2-9])/.test(badge.textContent);
    }, null, { timeout: 5000 });
    await pm.fill('#autoplay-speed', '1');
    await pm.keyboard.press('Tab');
    await assertNoOverflow(pm, '手机自动播放房间');
    await cleanShot(pm, 'pvp-mobile-autoplay-top.png', false);
    await cleanShot(pm, 'pvp-mobile-autoplay-full.png');
    await closePage(m);
});
