/*
 * 方块交易所 · 玩家盘（真人 PvP 房）前端。
 * 浏览器只负责大厅、房间界面与操作提交；撮合、结算与鉴权都在 serve.py / pvp_engine.py。
 */
(function () {
    'use strict';

    const STORAGE_KEY = 'blockExchangePvpCreds';
    const POLL_MS = 1200;
    const START_BALANCE = 10000;
    const AUTOPLAY_BASE_MS = 5000;
    const AUTOPLAY_MIN_SPEED = 1;
    const AUTOPLAY_MAX_SPEED = 20;
    const AUTOPLAY_PRESETS = [1, 2, 4, 8, 16];
    const AUTOPLAY_SPEED_KEY = 'blockExchangePvpAutoSpeed';

    const $ = function (selector, root) {
        return (root || document).querySelector(selector);
    };

    const state = {
        creds: null,
        view: null,
        sig: '',
        busy: false,
        lastReportSeq: 0,
        lastErrorToastAt: 0,
        modalTrigger: null,
        lobbyInFlight: false,
        lastLobbyPoll: 0,
        pollTimer: null,
        autoplay: {
            enabled: false,
            speed: loadAutoSpeed(),
            lastDay: null,
            nextAt: 0,
            timer: null,
            waiting: false
        },
        ui: {
            arenaSide: 'up',
            arenaStake: '100',
            peerSide: 'buy',
            peerTicker: 'REDS',
            peerQty: '10',
            peerPrice: '',
            sysSide: 'buy',
            sysTicker: 'REDS',
            sysQty: '10'
        }
    };

    /* ---------- 小工具 ---------- */

    function esc(value) {
        return String(value === null || value === undefined ? '' : value).replace(/[&<>"']/g, function (ch) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch];
        });
    }

    function fmtInt(value) {
        const number = Math.round(Number(value) || 0);
        return number.toLocaleString('en-US');
    }

    function fmtSigned(value) {
        const number = Math.round(Number(value) || 0);
        if (number > 0) return '+' + fmtInt(number);
        if (number < 0) return '-' + fmtInt(Math.abs(number));
        return '0';
    }

    function fmtPct(value) {
        const number = Number(value) || 0;
        return (number > 0 ? '+' : '') + number.toFixed(2) + '%';
    }

    function tone(value) {
        const number = Number(value) || 0;
        if (number > 0) return 'up';
        if (number < 0) return 'down';
        return 'flat';
    }

    function dis(flag) {
        return flag ? ' disabled' : '';
    }

    function toInt(value) {
        const text = String(value === null || value === undefined ? '' : value).trim();
        if (!/^-?[0-9]+$/.test(text)) return NaN;
        return parseInt(text, 10);
    }

    function sideLabel(side) {
        return side === 'up' ? '看涨' : side === 'down' ? '看跌' : side;
    }

    function orderSideLabel(side) {
        return side === 'buy' ? '买入' : '卖出';
    }

    function simTag(flag) {
        return flag ? '<span class="sim-tag">模拟</span>' : '';
    }

    function actorTag(simulated, autopilot) {
        if (simulated) return '<span class="sim-tag">模拟</span>';
        return autopilot ? '<span class="auto-tag">托管</span>' : '';
    }

    function autoNoteHtml(me) {
        if (!me.autopilot) return '';
        return '<div class="auto-note"><span class="auto-tag">托管</span><span>今日操作由“托管我自己”按模拟真人策略自动生成；关闭托管后可手动修改。</span></div>';
    }

    function avatarBox(glyph, color, extraClass) {
        const safeColor = esc(color || '#62d7c2');
        return '<span class="' + (extraClass || 'stock-avatar') + '" style="background:' + safeColor + '1f;color:' + safeColor + ';border-color:' + safeColor + '40">' + esc(glyph) + '</span>';
    }

    function stockName(view, ticker) {
        const stock = view.stocks[ticker];
        return stock ? stock.name : ticker;
    }

    function stockLabel(view, ticker) {
        return ticker + ' ' + stockName(view, ticker);
    }

    function holdingAvailable(view, ticker) {
        const hit = view.me.holdings.find(function (item) {
            return item.ticker === ticker;
        });
        return hit ? Number(hit.availableQty) || 0 : 0;
    }

    function viewSignature(view) {
        const copy = Object.assign({}, view);
        delete copy.serverTime;
        return JSON.stringify(copy);
    }

    /* ---------- 身份存储（sessionStorage：每个标签页可以扮演不同真人） ---------- */

    function saveCreds(creds) {
        state.creds = creds;
        try {
            sessionStorage.setItem(STORAGE_KEY, JSON.stringify(creds));
        } catch (error) {
            /* 个别隐私模式下无法写入，仍可用当前标签页继续 */
        }
    }

    function loadCreds() {
        try {
            const raw = sessionStorage.getItem(STORAGE_KEY);
            if (!raw) return null;
            const parsed = JSON.parse(raw);
            if (parsed && parsed.room && parsed.playerId && parsed.token) return parsed;
        } catch (error) {
            /* 忽略损坏的身份缓存 */
        }
        return null;
    }

    function clearCreds() {
        state.creds = null;
        try {
            sessionStorage.removeItem(STORAGE_KEY);
        } catch (error) {
            /* 忽略 */
        }
    }

    /* ---------- 网络 ---------- */

    async function api(path, method, body) {
        const options = { method: method || 'GET', headers: { Accept: 'application/json' } };
        if (body !== undefined) {
            options.headers['Content-Type'] = 'application/json';
            options.body = JSON.stringify(body);
        }
        let response;
        try {
            response = await fetch(path, options);
        } catch (error) {
            const networkError = new Error('无法连接本地服务器。请用 start-demo.ps1 或 serve.py 启动后，再打开 http://127.0.0.1:8765/');
            networkError.code = 'NETWORK';
            throw networkError;
        }
        let data = null;
        try {
            data = await response.json();
        } catch (error) {
            /* 非 JSON 响应 */
        }
        if (!response.ok || !data || data.ok !== true) {
            const info = data && data.error ? data.error : { code: 'HTTP_' + response.status, message: '请求失败（HTTP ' + response.status + '）' };
            const requestError = new Error(info.message || '请求失败');
            requestError.code = info.code || 'ERROR';
            requestError.status = response.status;
            throw requestError;
        }
        return data;
    }

    function toast(message, kind) {
        const region = $('#toast-region');
        if (!region) return;
        while (region.children.length >= 3) region.removeChild(region.firstChild);
        const item = document.createElement('div');
        item.className = 'toast' + (kind ? ' ' + kind : '');
        item.textContent = message;
        region.appendChild(item);
        window.setTimeout(function () {
            if (item.parentNode === region) region.removeChild(item);
        }, 4600);
    }

    function announce(message) {
        const region = $('#live-status');
        if (!region || !message) return;
        /* 先清空再写入，确保相同文案也会被读屏重新播报。 */
        region.textContent = '';
        window.setTimeout(function () {
            region.textContent = message;
        }, 30);
    }

    /* ---------- 自动播放与倍速 ---------- */

    function formatSpeed(value) {
        return String(Math.round((Number(value) || 1) * 100) / 100);
    }

    function formatSeconds(ms) {
        return (Math.max(0, Number(ms) || 0) / 1000).toFixed(3).replace(/0+$/, '').replace(/\.$/, '');
    }

    function autoplayIntervalMs() {
        const speed = Math.min(AUTOPLAY_MAX_SPEED, Math.max(AUTOPLAY_MIN_SPEED, Number(state.autoplay.speed) || 1));
        return Math.max(100, Math.round(AUTOPLAY_BASE_MS / speed));
    }

    function autoplayIntervalText() {
        return formatSeconds(autoplayIntervalMs());
    }

    function loadAutoSpeed() {
        try {
            const raw = window.localStorage.getItem(AUTOPLAY_SPEED_KEY);
            const value = Number(raw);
            if (raw !== null && Number.isFinite(value) && value >= AUTOPLAY_MIN_SPEED && value <= AUTOPLAY_MAX_SPEED) {
                return Math.round(value * 100) / 100;
            }
        } catch (error) {
            /* 隐私模式或本地存储被禁用时使用 1× */
        }
        return 1;
    }

    function saveAutoSpeed() {
        try {
            window.localStorage.setItem(AUTOPLAY_SPEED_KEY, String(state.autoplay.speed));
        } catch (error) {
            /* 忽略无法写入的倍速偏好 */
        }
    }

    function stopAutoplayClock() {
        if (state.autoplay.timer !== null) {
            window.clearTimeout(state.autoplay.timer);
            state.autoplay.timer = null;
        }
        state.autoplay.enabled = false;
        state.autoplay.waiting = false;
        state.autoplay.nextAt = 0;
    }

    function autoplayActive() {
        const view = state.view;
        return !!(state.autoplay.enabled && view && view.me.isHost && view.me.autopilot);
    }

    function scheduleAutoplayTick(delay) {
        if (state.autoplay.timer !== null) {
            window.clearTimeout(state.autoplay.timer);
            state.autoplay.timer = null;
        }
        if (!state.autoplay.enabled) return;
        const wait = typeof delay === 'number' ? Math.max(0, delay) : Math.max(0, state.autoplay.nextAt - Date.now());
        state.autoplay.timer = window.setTimeout(function () {
            state.autoplay.timer = null;
            autoplayTick();
        }, wait);
    }

    async function autoplayTick() {
        if (!state.autoplay.enabled || !state.creds || !state.view) return;
        if (document.hidden || modalOpen() || state.busy) {
            scheduleAutoplayTick(150);
            return;
        }
        const view = state.view;
        if (!view.me.isHost || !view.me.autopilot) {
            const message = '房主或托管状态已变化，自动播放已暂停。';
            stopAutoplayClock();
            if (state.view && state.view.me.isHost) refreshAutoplayPanel();
            toast(message, 'error');
            announce(message);
            return;
        }
        const humans = view.players.filter(function (p) { return !p.isSimulated; });
        const unready = humans.filter(function (p) { return !p.ready; }).length;
        if (unready > 0) {
            if (!state.autoplay.waiting) {
                state.autoplay.waiting = true;
                refreshAutoplayPanel();
                announce('自动播放等待其他真人准备；不会替其他真人跳过决策。');
            }
            scheduleAutoplayTick(200);
            return;
        }
        if (state.autoplay.waiting) {
            state.autoplay.waiting = false;
            state.autoplay.nextAt = Date.now() + autoplayIntervalMs();
            refreshAutoplayPanel();
        }
        const remaining = state.autoplay.nextAt - Date.now();
        if (remaining > 0) {
            scheduleAutoplayTick(remaining);
            return;
        }
        const ok = await doAction({ action: 'close' }, { silent: true, quiet: true });
        if (!state.autoplay.enabled) return;
        if (!ok) state.autoplay.nextAt = Date.now() + Math.max(1000, autoplayIntervalMs());
        scheduleAutoplayTick();
    }

    function syncAutoplaySpeedUI(forceInput) {
        const panel = $('#autoplay-panel');
        if (!panel) return;
        panel.querySelectorAll('[data-action="set-speed"]').forEach(function (button) {
            const active = Math.abs(Number(button.dataset.speed) - Number(state.autoplay.speed)) < 0.001;
            button.classList.toggle('active', active);
            button.setAttribute('aria-pressed', active ? 'true' : 'false');
        });
        const input = $('#autoplay-speed', panel);
        if (input) {
            if (forceInput || document.activeElement !== input) input.value = formatSpeed(state.autoplay.speed);
            input.removeAttribute('aria-invalid');
        }
        panel.querySelectorAll('[data-autoplay-interval]').forEach(function (node) {
            node.textContent = autoplayIntervalText();
        });
    }

    function refreshAutoplayPanel() {
        if (!state.view || !state.view.me.isHost) return;
        const panel = $('#autoplay-panel');
        if (!panel) return;
        const focus = captureFocus();
        panel.outerHTML = renderAutoplayPanel(state.view);
        if (focus) restoreFocus(focus);
    }

    function setAutoplaySpeed(value, options) {
        const opts = options || {};
        const raw = Number(value);
        if (!Number.isFinite(raw)) return false;
        const clamped = Math.min(AUTOPLAY_MAX_SPEED, Math.max(AUTOPLAY_MIN_SPEED, raw));
        const speed = Math.round(clamped * 100) / 100;
        const changed = Math.abs(speed - state.autoplay.speed) > 0.0001;
        state.autoplay.speed = speed;
        if (changed) saveAutoSpeed();
        if (state.autoplay.enabled) {
            state.autoplay.nextAt = Date.now() + autoplayIntervalMs();
            scheduleAutoplayTick();
        }
        syncAutoplaySpeedUI(opts.forceInput === true);
        if (opts.announce) {
            announce('倍速已设为 ' + formatSpeed(speed) + '×，每个交易日约 ' + autoplayIntervalText() + ' 秒。');
        }
        return changed || clamped !== raw;
    }

    function handleAutoplaySpeedInput(target) {
        const raw = String(target.value).trim();
        if (raw === '') return;
        const value = Number(raw);
        if (!Number.isFinite(value) || value < AUTOPLAY_MIN_SPEED || value > AUTOPLAY_MAX_SPEED) {
            target.setAttribute('aria-invalid', 'true');
            return;
        }
        target.removeAttribute('aria-invalid');
        setAutoplaySpeed(value);
    }

    function commitAutoplaySpeedInput(target) {
        const raw = String(target.value).trim();
        const value = Number(raw);
        if (raw === '' || !Number.isFinite(value)) {
            target.value = formatSpeed(state.autoplay.speed);
            target.removeAttribute('aria-invalid');
            toast('倍速请输入 ' + AUTOPLAY_MIN_SPEED + '–' + AUTOPLAY_MAX_SPEED + ' 之间的数字。', 'error');
            return;
        }
        const clamped = Math.min(AUTOPLAY_MAX_SPEED, Math.max(AUTOPLAY_MIN_SPEED, value));
        setAutoplaySpeed(clamped);
        target.value = formatSpeed(state.autoplay.speed);
        target.removeAttribute('aria-invalid');
        if (clamped !== value) {
            toast('倍速范围是 ' + AUTOPLAY_MIN_SPEED + '–' + AUTOPLAY_MAX_SPEED + '，已调整为 ' + formatSpeed(state.autoplay.speed) + '×。', 'error');
        }
        announce('倍速已设为 ' + formatSpeed(state.autoplay.speed) + '×，每个交易日约 ' + autoplayIntervalText() + ' 秒。');
    }

    async function startAutoplay() {
        if (!state.view || state.busy) return;
        if (!state.view.me.isHost) {
            toast('只有房主可以开启自动播放。', 'error');
            return;
        }
        if (state.autoplay.enabled) return;
        if (!state.view.me.autopilot) {
            const ok = await doAction({ action: 'autopilot', enabled: true }, { silent: true, quiet: true });
            if (!ok || !state.view || !state.view.me.autopilot || !state.view.me.isHost) return;
        }
        state.autoplay.enabled = true;
        state.autoplay.waiting = false;
        state.autoplay.lastDay = state.view.day;
        state.autoplay.nextAt = Date.now() + autoplayIntervalMs();
        refreshAutoplayPanel();
        scheduleAutoplayTick();
        const message = '自动播放已开启：' + formatSpeed(state.autoplay.speed) + '×，约每 ' + autoplayIntervalText() + ' 秒自动收盘进入下一交易日；暂停只停推进，不关闭托管。';
        toast(message, 'success');
        announce(message);
    }

    function pauseAutoplay(message) {
        const wasEnabled = state.autoplay.enabled;
        stopAutoplayClock();
        if (state.view && state.view.me.isHost) refreshAutoplayPanel();
        if (wasEnabled) {
            const text = message || '自动播放已暂停；“托管我自己”保持原状，不会自动关闭。';
            toast(text);
            announce(text);
        }
    }

    /* ---------- 草稿初始化 ---------- */

    function initDrafts(view, keepTickers) {
        const ui = state.ui;
        ui.arenaSide = 'up';
        ui.arenaStake = '100';
        ui.peerSide = 'buy';
        ui.peerQty = '10';
        ui.sysSide = 'buy';
        ui.sysQty = '10';
        if (!keepTickers || !view.stocks[ui.peerTicker]) ui.peerTicker = view.featured;
        if (!keepTickers || !view.stocks[ui.sysTicker]) ui.sysTicker = view.featured;
        ui.peerPrice = String(view.stocks[ui.peerTicker].price);
    }

    /* ---------- 大厅与顶栏 ---------- */

    function renderTopbar() {
        const root = $('#topbar-right');
        if (!root) return;
        if (state.view) {
            root.innerHTML =
                '<span class="room-chip"><span class="room-label">房间</span><strong id="room-code">' + esc(state.view.room) + '</strong></span>' +
                '<span class="day-badge">D' + esc(state.view.day) + ' · 长期</span>' +
                '<button class="btn btn-sm btn-ghost" type="button" data-action="rules">规则</button>' +
                '<a class="btn btn-sm btn-ghost" href="offline.html">离线练习</a>' +
                '<button class="btn btn-sm btn-ghost" type="button" data-action="leave-room">离开</button>';
        } else {
            root.innerHTML =
                '<button class="btn btn-sm btn-ghost" type="button" data-action="rules">规则</button>' +
                '<a class="btn btn-sm btn-ghost" href="offline.html">离线练习场 v4</a>';
        }
    }

    function renderLobby(errorMessage) {
        const lobby = $('#lobby-screen');
        const game = $('#game-screen');
        if (game) {
            game.hidden = true;
            game.innerHTML = '';
        }
        lobby.hidden = false;
        const fileWarning = window.location.protocol === 'file:'
            ? '<p class="lobby-error">当前是 file:// 直接打开：PvP 房需要先运行 start-demo.ps1 或 serve.py，再访问 http://127.0.0.1:8765/ 。离线练习可直接打开 <a href="offline.html">offline.html</a>。</p>'
            : '';
        const fieldError = errorMessage ? '<p class="lobby-error" id="lobby-error">' + esc(errorMessage) + '</p>' : '<p class="lobby-error" id="lobby-error"></p>';
        const query = new URLSearchParams(window.location.search);
        const simulateDefault = query.get('simulate') !== '0';
        const autopilotDefault = query.get('autopilot') === '1';
        lobby.innerHTML =
            '<div class="lobby-hero">' +
                '<div class="lobby-kicker">小服玩家股市 · 2–5 人房间 · 长期经营</div>' +
                '<h1 class="lobby-title">真人优先，<em>单人也能开局。</em></h1>' +
                '<p class="lobby-sub">你和房友在<strong>多空擂台</strong>里零和对赌，在<strong>玩家盘</strong>里互相挂限价单；真人不够时，房主可补入带“模拟”标记的陪练补位，单人打开第二个标签页或直接一个人也能调试。系统盘只负责兜底成交与行情。没有赛季，也没有最终交易日。</p>' +
                '<div class="ratio-banner">' +
                    '<div class="ratio-bar" aria-hidden="true"><span class="ratio-fill ratio-fill-pvp"></span><span class="ratio-fill ratio-fill-pve"></span></div>' +
                    '<div class="ratio-labels"><span class="pvp"><strong>70% 玩家对玩家</strong>：多空擂台 40% + 玩家盘限价撮合 30%</span><span class="pve"><strong>30% 系统与规则</strong>：系统盘今日单 + 行情 + 自动收盘</span></div>' +
                '</div>' +
            '</div>' +
            fileWarning +
            '<div class="lobby-grid">' +
                '<section class="lobby-card card">' +
                    '<h2>创建房间</h2>' +
                    '<p>你先坐进 1 号位，把 4 位房间号发给房友；他们用第二个标签页、另一台电脑或手机加入。默认补入 4 位模拟陪练，一个人也能马上开局；真人在满座时加入会自动请走 1 位模拟陪练。至少 2 位真人全部准备才会自动收盘。</p>' +
                    '<label class="field"><span>你的昵称（1–12 个字符）</span><input type="text" id="create-name" maxlength="12" autocomplete="off" placeholder="例如：红石工坊主"></label>' +
                    '<label class="check-row"><input type="checkbox" id="create-simulate"' + (simulateDefault ? ' checked' : '') + '><span><strong>自动补入 4 位模拟陪练</strong><small>单人调试推荐。陪练按与真人相同的规则参与三类玩法，界面始终带“模拟”标记，不冒充真人；有真人加入时会自动让座。</small></span></label>' +
                    '<label class="check-row"><input type="checkbox" id="create-autopilot"' + (autopilotDefault ? ' checked' : '') + '><span><strong>创建后由模拟真人策略托管我</strong><small>“我”仍是你本人的真人席位；托管开关开启时，我的三类操作由同一套策略自动安排并代我准备。进房后可随时开关。</small></span></label>' +
                    '<button class="btn btn-primary btn-block" type="button" data-action="create-room">创建房间并进入</button>' +
                '</section>' +
                '<section class="lobby-card card">' +
                    '<h2>加入房间</h2>' +
                    '<p>输入房友发来的 4 位房间号。中途加入也会拿到 10,000 贡献值，从当前交易日开始；若房间满座，会自动请走 1 位模拟陪练给你让座，不影响其他真人。</p>' +
                    '<div class="field"><span>房间号</span><input type="text" class="lobby-code-input" id="join-code" maxlength="4" autocomplete="off" spellcheck="false" placeholder="ABCD"></div>' +
                    '<label class="field"><span>你的昵称（不能和房内重复）</span><input type="text" id="join-name" maxlength="12" autocomplete="off" placeholder="例如：小麦面包"></label>' +
                    '<button class="btn btn-teal btn-block" type="button" data-action="join-room">加入这个房间</button>' +
                '</section>' +
            '</div>' +
            '<section class="lobby-rooms card" aria-labelledby="room-list-title">' +
                '<div class="lobby-rooms-head">' +
                    '<div><div class="kicker">OPEN ROOMS</div><h2 id="room-list-title">公开房间</h2><p>本机已创建的房间，点一下把房间号填进右侧“加入房间”；不会显示任何身份凭据或持仓明细。</p></div>' +
                    '<button class="btn btn-sm btn-ghost" type="button" data-action="refresh-rooms">刷新房间</button>' +
                '</div>' +
                '<div class="room-list" id="room-list"><div class="empty">正在读取房间…</div></div>' +
            '</section>' +
            '<div class="feature-grid">' +
                '<section class="feature-card card"><div class="feature-top"><span class="feature-icon pvp">赌</span><span class="share-badge pvp">PvP · 40%</span></div><h3>多空擂台</h3><p>每天一只擂台标的。参与者选择看涨或看跌并押上贡献值，赢家按下注比例分走全部奖池；系统不坐庄、不抽成。单边下注或平局，全额退回。</p></section>' +
                '<section class="feature-card card"><div class="feature-top"><span class="feature-icon pvp">盘</span><span class="share-badge pvp">PvP · 30%</span></div><h3>玩家盘 · 限价撮合</h3><p>每人每天一张限价单。收盘统一按价格优先、时间优先撮合玩家席位对手盘（真人，或带“模拟”标记的陪练），成交价取双方限价中点，零手续费；未成交部分收盘解冻失效。</p></section>' +
                '<section class="feature-card card"><div class="feature-top"><span class="feature-icon pve">市</span><span class="share-badge pve">PvE · 30%</span></div><h3>系统盘与行情</h3><p>想要保证成交可以走系统盘今日单：按收盘价成交，收 0.6% 手续费。系统还提供每日快讯、±10% 涨跌停与合理价。它是兜底，不是主战场。</p></section>' +
            '</div>' +
            '<div class="lobby-notes">' +
                '<section class="notice-card card"><h3>先知道这几件事</h3><ul>' +
                    '<li><strong>真人优先、模拟明示：</strong>模拟陪练在排行榜、擂台和玩家盘里都带“模拟”标记，只用于补位与单人调试；真人加入满座时自动让座，最后一位真人离开房间即删除（不会留下纯模拟房）。</li>' +
                    '<li><strong>收盘会自动推进：</strong>至少 2 位真人且所有真人都点“准备就绪”，系统立即收盘并进入下一交易日；模拟陪练的就绪不代替真人条件，房主也可以随时立即收盘。</li>' +
                    '<li><strong>钱从对手来：</strong>玩家盘成交是股份和贡献值在真人之间转移，平台不收手续费；系统盘才是和系统做交易。</li>' +
                    '<li><strong>是 Demo：</strong>每个座位 10,000 期初贡献值只存在本机服务器内存里，不写入模组真实账户；重启服务房间即清空。</li>' +
                '</ul>' + fieldError + '</section>' +
                '<section class="notice-card card practice-card"><div><h3>想单人先摸清规则？</h3><p>旧版“离线练习场 v4”保留在这里：和 4 位模拟乡邻、系统商会、自动运行与防守线练手，不需要服务器，但不是本主模式。</p></div><a class="btn btn-ghost btn-block" href="offline.html">打开离线练习场 v4</a></section>' +
            '</div>';
        const roomFromQuery = new URLSearchParams(window.location.search).get('room');
        if (roomFromQuery) {
            const codeInput = $('#join-code');
            if (codeInput) codeInput.value = String(roomFromQuery).toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 4);
        }
        refreshLobbyRooms(false);
    }

    function showLobby(errorMessage) {
        if (modalOpen()) closeModal();
        stopAutoplayClock();
        document.body.classList.remove('in-room');
        state.view = null;
        state.sig = '';
        state.lastReportSeq = 0;
        renderTopbar();
        renderLobby(errorMessage || '');
    }

    function setLobbyError(message) {
        const node = $('#lobby-error');
        if (node) node.textContent = message || '';
    }

    async function refreshLobbyRooms(forceAnnounce) {
        if (state.view || state.lobbyInFlight) return;
        const list = $('#room-list');
        if (!list) return;
        state.lobbyInFlight = true;
        state.lastLobbyPoll = Date.now();
        try {
            const data = await api('/api/rooms', 'GET');
            if (state.view) return;
            const listNow = $('#room-list');
            if (!listNow) return;
            const rooms = Array.isArray(data.rooms) ? data.rooms : [];
            let markup;
            if (!rooms.length) {
                markup = '<div class="empty">还没有公开房间。创建房间即可单人带 4 位模拟陪练试玩。</div>';
            } else {
                markup = rooms.map(function (room) {
                    const humans = Number(room.humans) || 0;
                    const sims = Number(room.simulated) || 0;
                    const autos = Number(room.autopilot) || 0;
                    return (
                        '<button class="room-item" type="button" data-action="pick-room" data-code="' + esc(room.code) + '">' +
                            '<span class="room-code">' + esc(room.code) + '</span>' +
                            '<span class="room-meta"><strong>第 ' + esc(room.day) + ' 个交易日 · ' + esc(humans) + ' 位真人' + (sims > 0 ? ' + ' + esc(sims) + ' 位模拟' : '') + '</strong>' +
                            '<small>房主 ' + esc(room.hostName || '—') + ' · 真人已准备 ' + esc(Number(room.readyHumans) || 0) + ' / ' + esc(humans) + (autos > 0 ? ' · 托管 ' + esc(autos) + ' 位' : '') + '</small></span>' +
                            '<span class="room-enter">填入房间号</span>' +
                        '</button>'
                    );
                }).join('');
            }
            if (listNow.dataset.signature !== markup) {
                listNow.innerHTML = markup;
                listNow.dataset.signature = markup;
            }
            if (forceAnnounce) announce('公开房间已刷新，共 ' + rooms.length + ' 间。');
        } catch (error) {
            const listNow = $('#room-list');
            if (listNow) {
                const markup = '<div class="empty">暂时读不到房间列表；仍可直接创建或输入房间号加入。</div>';
                if (listNow.dataset.signature !== markup) {
                    listNow.innerHTML = markup;
                    listNow.dataset.signature = markup;
                }
            }
            if (forceAnnounce) toast('暂时读不到公开房间，请检查本地服务。', 'error');
        } finally {
            state.lobbyInFlight = false;
        }
    }

    async function createRoom() {
        if (state.busy) return;
        const input = $('#create-name');
        const name = input ? input.value.trim() : '';
        if (!name) {
            setLobbyError('先填一个昵称（1–12 个字符）。');
            if (input) input.focus();
            return;
        }
        state.busy = true;
        setLobbyError('');
        const simulateInput = $('#create-simulate');
        const autopilotInput = $('#create-autopilot');
        const body = {
            name: name,
            simulate: simulateInput ? simulateInput.checked : true,
            autopilot: !!(autopilotInput && autopilotInput.checked)
        };
        const seedParam = new URLSearchParams(window.location.search).get('seed');
        if (seedParam && /^[0-9]+$/.test(seedParam)) body.seed = parseInt(seedParam, 10);
        try {
            const data = await api('/api/rooms', 'POST', body);
            saveCreds({ room: data.room, playerId: data.playerId, token: data.token });
            state.busy = false;
            applyState(data.state, { initial: true, focusGame: true });
            let createdToast = body.simulate
                ? '房间已创建：' + data.room + '，已补入 4 位模拟陪练，可直接开始；有真人房友加入时会自动让座。'
                : '房间已创建：' + data.room + '。把房间号发给房友，至少 2 位真人就位后就能开始。';
            if (body.autopilot) createdToast += '“托管我自己”已开启，策略会代你安排操作并准备。';
            toast(createdToast, 'success');
        } catch (error) {
            state.busy = false;
            setLobbyError(error.message || '创建房间失败');
        }
    }

    async function joinRoom() {
        if (state.busy) return;
        const codeInput = $('#join-code');
        const nameInput = $('#join-name');
        const code = (codeInput ? codeInput.value : '').trim().toUpperCase();
        const name = nameInput ? nameInput.value.trim() : '';
        if (!/^[A-Z0-9]{4}$/.test(code)) {
            setLobbyError('房间号是 4 位字母或数字。');
            if (codeInput) codeInput.focus();
            return;
        }
        if (!name) {
            setLobbyError('先填一个昵称（1–12 个字符）。');
            if (nameInput) nameInput.focus();
            return;
        }
        state.busy = true;
        setLobbyError('');
        try {
            const data = await api('/api/rooms/' + encodeURIComponent(code) + '/join', 'POST', { name: name });
            saveCreds({ room: data.room, playerId: data.playerId, token: data.token });
            state.busy = false;
            applyState(data.state, { initial: true, focusGame: true });
            toast('已加入房间 ' + data.room + '，第 ' + data.state.day + ' 个交易日。', 'success');
        } catch (error) {
            state.busy = false;
            setLobbyError(error.message || '加入房间失败');
        }
    }

    async function leaveRoom() {
        if (!window.confirm('离开会撤掉你今日三类未结算操作并释放冻结、退出当前席位；房主离开时会把房主转给下一位真人，最后一位真人离开时房间关闭（模拟陪练不会留房）。确定离开？')) return;
        stopAutoplayClock();
        const creds = state.creds;
        if (creds) {
            try {
                await api('/api/rooms/' + encodeURIComponent(creds.room) + '/action', 'POST', {
                    playerId: creds.playerId, token: creds.token, action: 'leave'
                });
            } catch (error) {
                /* 房间或身份已失效时仍然清除本机身份 */
            }
        }
        clearCreds();
        showLobby('');
        toast('已离开房间并清除本机身份。');
    }

    /* ---------- 状态同步 ---------- */

    async function refresh() {
        if (!state.creds) return;
        const creds = state.creds;
        try {
            const query = '?playerId=' + encodeURIComponent(creds.playerId) + '&token=' + encodeURIComponent(creds.token);
            const data = await api('/api/rooms/' + encodeURIComponent(creds.room) + query);
            if (!state.creds || state.creds.playerId !== creds.playerId) return;
            const nextSig = viewSignature(data.state);
            if (nextSig === state.sig) return;
            applyState(data.state);
        } catch (error) {
            if (error.status === 401 || error.status === 404) {
                clearCreds();
                showLobby('房间身份已失效：' + (error.message || '请重新创建或加入房间'));
                toast('房间不可用，已回到大厅。', 'error');
            } else if (Date.now() - state.lastErrorToastAt > 8000) {
                state.lastErrorToastAt = Date.now();
                toast('暂时连不上本地服务器，正在重试…', 'error');
            }
        }
    }

    function applyState(view, options) {
        const opts = options || {};
        const previous = state.view;
        const initial = !previous || opts.initial === true;
        const payload = opts.payload || null;
        const dayChanged = !!previous && previous.day !== view.day;
        const prevReportSeq = state.lastReportSeq;

        if (state.autoplay.enabled) {
            if (!view.me.isHost || !view.me.autopilot) {
                stopAutoplayClock();
            } else if (state.autoplay.lastDay !== view.day) {
                state.autoplay.lastDay = view.day;
                state.autoplay.waiting = false;
                state.autoplay.nextAt = Date.now() + autoplayIntervalMs();
            }
        }
        state.view = view;
        state.sig = viewSignature(view);
        const resetDrafts = initial || dayChanged || (payload && payload.action === 'reset');
        if (resetDrafts) {
            initDrafts(view, !initial);
        }
        if (payload && payload.action === 'reset') state.lastReportSeq = 0;

        const newSeq = view.lastReport ? view.lastReport.seq : 0;
        if (!initial && dayChanged && newSeq > prevReportSeq && !(payload && payload.action === 'reset') && !opts.quiet) {
            toast('第 ' + view.lastReport.day + ' 日已收盘，结果已更新到“最近收盘”。', 'success');
        }
        state.lastReportSeq = newSeq;

        const lobby = $('#lobby-screen');
        const game = $('#game-screen');
        if (lobby) lobby.hidden = true;
        if (game) game.hidden = false;
        document.body.classList.add('in-room');
        renderTopbar();
        renderGame();
        if (opts.focusGame && game) {
            game.focus({ preventScroll: true });
        }
        if (initial) {
            announce('已进入房间 ' + view.room + '，第 ' + view.day + ' 个交易日。');
        } else if (dayChanged && newSeq > prevReportSeq && !(payload && payload.action === 'reset') && !opts.quiet) {
            announce('第 ' + view.lastReport.day + ' 日已收盘，进入第 ' + view.day + ' 个交易日。');
        } else if (payload && payload.action === 'reset') {
            announce('演示已重开，回到第 1 个交易日。');
        }
    }

    async function doAction(payload, options) {
        const opts = options || {};
        if (!state.creds || state.busy) return false;
        state.busy = true;
        const creds = state.creds;
        try {
            const data = await api('/api/rooms/' + encodeURIComponent(creds.room) + '/action', 'POST', Object.assign({
                playerId: creds.playerId,
                token: creds.token
            }, payload));
            const wasAutoplay = state.autoplay.enabled;
            if (payload.action === 'autopilot' && payload.enabled === false && wasAutoplay) {
                stopAutoplayClock();
            }
            if (!opts.silent) {
                if (payload.action === 'arena') {
                    state.ui.arenaSide = payload.side;
                    state.ui.arenaStake = String(payload.stake);
                    toast(payload.side === 'up' ? '擂台票已更新：看涨。' : '擂台票已更新：看跌。');
                } else if (payload.action === 'clear_arena') {
                    toast('已撤回擂台票，冻结的贡献值已退回。');
                } else if (payload.action === 'peer_order') {
                    state.ui.peerSide = payload.side;
                    state.ui.peerTicker = payload.ticker;
                    state.ui.peerQty = String(payload.qty);
                    state.ui.peerPrice = String(payload.price);
                    toast('玩家盘限价单已挂出，等待收盘撮合。');
                } else if (payload.action === 'clear_peer_order') {
                    toast('玩家盘委托已撤销，冻结资金/股份已释放。');
                } else if (payload.action === 'system_order') {
                    state.ui.sysSide = payload.side;
                    state.ui.sysTicker = payload.ticker;
                    state.ui.sysQty = String(payload.qty);
                    toast('系统盘今日单已提交，收盘按收盘价成交。');
                } else if (payload.action === 'clear_system_order') {
                    toast('系统盘今日单已撤销，冻结资金/股份已释放。');
                } else if (payload.action === 'ready') {
                    if (payload.ready && !data.triggered) {
                        const humans = state.view.players.filter(function (p) { return !p.isSimulated; });
                        toast(humans.length < 2
                            ? '你已准备。现在只有 1 位真人，模拟陪练不会代替真人触发自动收盘；可点“房主立即收盘”，或等真人房友加入。'
                            : '你已准备。等所有真人就绪后，系统会自动收盘。');
                    } else if (payload.ready === false) {
                        toast('已取消准备，可以继续修改今日操作。');
                    }
                } else if (payload.action === 'force-close') {
                    toast('房主已立即收盘。');
                } else if (payload.action === 'reset') {
                    toast('演示已重开：全员回到第 1 日、10,000 初始贡献值。');
                } else if (payload.action === 'simulate') {
                    if (payload.enabled) {
                        toast('已补入模拟陪练，当前 ' + data.state.simulatedCount + ' 位；它们带“模拟”标记，真人加入满座时会自动让座。', 'success');
                    } else {
                        toast('已移除全部模拟陪练，仅保留真人席位。');
                    }
                } else if (payload.action === 'autopilot') {
                    if (payload.enabled) {
                        toast(data.triggered
                            ? '已开启“托管我自己”并代你准备；所有真人都已就绪，系统已自动收盘进入下一日。'
                            : '已开启“托管我自己”：模拟真人策略已接管我的席位，三类操作已自动安排并代我准备。', 'success');
                    } else {
                        toast('已关闭“托管我自己”：今日自动计划已清空并释放冻结与准备状态，现在可以手动操作。' + (wasAutoplay ? ' 自动播放已暂停。' : ''));
                    }
                }
            }
            state.busy = false;
            applyState(data.state, { payload: payload, quiet: !!opts.quiet });
            return true;
        } catch (error) {
            state.busy = false;
            toast(error.message || '操作失败，请重试', 'error');
            return false;
        }
    }

    /* ---------- 只更新草稿提示，避免输入时丢失焦点 ---------- */

    function peerHintHtml() {
        const view = state.view;
        if (!view) return '';
        const ui = state.ui;
        const stock = view.stocks[ui.peerTicker] || view.stocks[view.featured];
        const qty = toInt(ui.peerQty);
        const price = toInt(ui.peerPrice);
        let reserveText = '';
        if (ui.peerSide === 'buy') {
            if (Number.isInteger(qty) && Number.isInteger(price) && qty > 0 && price > 0) {
                reserveText = '按限价冻结 ' + fmtInt(qty * price) + ' 贡献值';
            } else {
                reserveText = '输入数量和限价后冻结资金';
            }
        } else {
            const avail = holdingAvailable(view, stock.ticker);
            reserveText = Number.isInteger(qty) && qty > 0
                ? '冻结 ' + fmtInt(qty) + ' 股（当前可卖 ' + fmtInt(avail) + ' 股）'
                : '当前可卖 ' + fmtInt(avail) + ' 股';
        }
        return '选中 <strong>' + esc(stockLabel(view, stock.ticker)) + '</strong> · 现价 ' + fmtInt(stock.price) +
            ' · 你可用 ' + fmtInt(view.me.cash) + ' 贡献值 · ' + esc(reserveText);
    }

    function sysHintHtml() {
        const view = state.view;
        if (!view) return '';
        const ui = state.ui;
        const stock = view.stocks[ui.sysTicker] || view.stocks[view.featured];
        const qty = toInt(ui.sysQty);
        if (ui.sysSide === 'buy') {
            if (Number.isInteger(qty) && qty > 0) {
                const worst = Math.ceil(stock.price * 1.10);
                const worstGross = qty * worst;
                const reserve = worstGross + Math.ceil(worstGross * 0.006);
                return '按今日涨停价 ' + fmtInt(worst) + ' 预冻结约 ' + fmtInt(reserve) + ' 贡献值（含 0.6% 手续费上限）；收盘按实际成交价结算，多冻结部分退回。';
            }
            return '当前价 ' + fmtInt(stock.price) + '；买入按涨停价预冻结，收盘按收盘价 + 0.6% 手续费成交。';
        }
        return '当前可卖 ' + fmtInt(holdingAvailable(view, stock.ticker)) + ' 股；收盘按收盘价成交，扣除 0.6% 手续费后到账。';
    }

    function updateDraftHints() {
        const view = state.view;
        if (!view) return;
        const peer = $('#peer-hint');
        if (peer) peer.innerHTML = peerHintHtml();
        const sys = $('#sys-hint');
        if (sys) sys.innerHTML = sysHintHtml();
    }

    /* ---------- 游戏界面 ---------- */

    function captureFocus() {
        const active = document.activeElement;
        const game = $('#game-screen');
        if (!active || !game || !game.contains(active) || !active.id) return null;
        const info = { id: active.id, start: null, end: null };
        try {
            if (typeof active.selectionStart === 'number') {
                info.start = active.selectionStart;
                info.end = active.selectionEnd;
            }
        } catch (error) {
            /* number/select 不支持选区 */
        }
        return info;
    }

    function restoreFocus(info) {
        if (!info) return;
        const node = document.getElementById(info.id);
        if (!node) return;
        try {
            node.focus({ preventScroll: true });
            if (info.start !== null && typeof node.setSelectionRange === 'function') {
                node.setSelectionRange(info.start, info.end);
            }
        } catch (error) {
            /* 忽略无法恢复的焦点 */
        }
    }

    function renderHero(view) {
        const me = view.me;
        const total = view.players.length;
        const humans = view.players.filter(function (p) { return !p.isSimulated; });
        const humanCount = humans.length;
        const readyHumans = humans.filter(function (p) { return p.ready; }).length;
        const simCount = Number(view.simulatedCount) || 0;
        const autoOn = !!me.autopilot;
        const pnl = me.equity - START_BALANCE;
        const soloHumansText = '当前只有你 1 位真人' + (simCount > 0 ? ' + ' + simCount + ' 位模拟陪练' : '');
        let statusMain;
        let statusSub;
        if (autoOn) {
            statusMain = '托管中：模拟真人策略已接管我的席位';
            statusSub = humanCount >= 2
                ? readyHumans + ' / ' + humanCount + ' 位真人已就绪 · 托管已代我准备；全部真人就绪后系统自动收盘'
                : soloHumansText + '；至少 2 位真人才能自动收盘，可点“房主立即收盘”继续演示';
        } else if (me.ready) {
            statusMain = humanCount >= 2 ? '你已准备，等待其他真人' : '你已准备；仅凭 1 位真人不会自动收盘';
            statusSub = humanCount >= 2
                ? readyHumans + ' / ' + humanCount + ' 位真人已准备 · 所有真人准备后系统自动收盘'
                : soloHumansText + '；陪练不会代替真人条件，可随时点“房主立即收盘”';
        } else if (humanCount >= 2) {
            statusMain = '还在决策，未准备';
            statusSub = readyHumans + ' / ' + humanCount + ' 位真人已准备 · 所有真人就绪后系统自动收盘，期间可随时取消准备修改';
        } else {
            statusMain = '还在决策，未准备';
            statusSub = soloHumansText + '；至少 2 位真人全部准备才会自动收盘，房主可立即收盘';
        }
        const autoButton =
            '<button class="autopilot-switch' + (autoOn ? ' on' : '') + '" type="button" role="switch" aria-checked="' + (autoOn ? 'true' : 'false') + '" data-action="toggle-autopilot" data-enabled="' + (autoOn ? '0' : '1') + '"' + dis(state.busy) + '>' +
                '<span class="switch-track" aria-hidden="true"><span class="switch-dot"></span></span>' +
                '<span class="switch-text"><strong>' + (autoOn ? '托管我自己 · 已开启' : '托管我自己') + '</strong><small>' + (autoOn ? '模拟真人策略接管我的席位；关闭后手动接管' : '用模拟真人策略自动安排我的三类操作') + '</small></span>' +
            '</button>';
        const readyButton = autoOn
            ? '<span class="pill pill-teal auto-ready-pill">托管中 · 已代我准备</span>'
            : (me.ready
            ? '<button class="btn btn-ghost" type="button" data-action="ready" data-ready="0"' + dis(state.busy) + '>取消准备</button>'
            : '<button class="btn btn-primary" type="button" data-action="ready" data-ready="1"' + dis(state.busy) + '>准备就绪</button>');
        const simLockedHint = autoOn ? '先关闭“托管我自己”，再调整模拟陪练' : '先取消准备，再调整模拟陪练';
        const simButton = me.isHost
            ? '<button class="btn btn-ghost" type="button" data-action="toggle-simulated" data-enabled="' + (simCount > 0 ? '0' : '1') + '"' +
              dis(state.busy || me.ready) + ' title="' + (me.ready ? simLockedHint : '模拟陪练按同一套规则参与三类玩法；真人加入满座时自动让座') + '">' +
              (simCount > 0 ? '移除模拟陪练' : '补入模拟陪练') + '</button>'
            : '';
        const hostButtons = me.isHost
            ? '<button class="btn" type="button" data-action="force-close"' + dis(state.busy) + '>房主立即收盘</button>' +
              simButton +
              '<button class="btn btn-danger-soft" type="button" data-action="reset-room"' + dis(state.busy) + '>重开演示</button>'
            : '';
        const participantText = humanCount + ' 位真人' + (autoOn ? '（我托管中）' : '') + (simCount > 0 ? ' + ' + simCount + ' 位模拟陪练' : '');
        return (
            '<section class="hero-card card">' +
                '<div class="hero-copy">' +
                    '<div class="hero-kicker"><span class="dot"></span>玩家 PvP 房 · 房间 <span class="num">' + esc(view.room) + '</span> · ' + esc(participantText) + '</div>' +
                    '<h1 class="hero-title">第 ' + esc(view.day) + ' 个交易日，<em>牌桌上见真章。</em></h1>' +
                    '<p class="hero-sub">70% 的博弈发生在参与者和房友之间：多空擂台直接对赌，玩家盘互相挂限价单；系统盘与行情只占 30%。' +
                        (simCount > 0 ? '当前有 ' + simCount + ' 位带“模拟”标记的陪练补位。' : '') + '不设赛季，长期经营。</p>' +
                    '<div class="hero-actions">' + autoButton + readyButton + hostButtons + '</div>' +
                '</div>' +
                '<div class="hero-side">' +
                    '<div class="stat-grid">' +
                        '<div class="stat-card"><div class="stat-label">总资产</div><div class="stat-value">' + fmtInt(me.equity) + '<small>贡献值</small></div><div class="stat-sub">期初 ' + fmtInt(START_BALANCE) + '</div></div>' +
                        '<div class="stat-card"><div class="stat-label">累计收益</div><div class="stat-value ' + tone(me.returnPct) + '">' + fmtPct(me.returnPct) + '</div><div class="stat-sub ' + tone(pnl) + '">' + fmtSigned(pnl) + ' 贡献值</div></div>' +
                        '<div class="stat-card"><div class="stat-label">可用贡献值</div><div class="stat-value">' + fmtInt(me.cash) + '</div><div class="stat-sub">冻结 ' + fmtInt(me.reservedCash) + '</div></div>' +
                        '<div class="stat-card"><div class="stat-label">当前排名</div><div class="stat-value">#' + esc(me.rank) + '<small>/ ' + total + ' 位</small></div><div class="stat-sub">真人就绪 ' + readyHumans + ' / ' + humanCount + '</div></div>' +
                    '</div>' +
                    '<div class="status-box ' + (me.ready ? 'ready' : '') + '">' +
                        '<div class="status-main"><span class="status-dot"></span><span>' + esc(statusMain) + '</span></div>' +
                        '<div class="status-sub">' + esc(statusSub) + '</div>' +
                    '</div>' +
                '</div>' +
            '</section>'
        );
    }

    function renderAutoplayPanel(view) {
        const me = view.me;
        if (!me.isHost) return '';
        const active = autoplayActive();
        const humans = view.players.filter(function (p) { return !p.isSimulated; });
        const unready = humans.filter(function (p) { return !p.ready; }).length;
        const waiting = active && unready > 0;
        const speed = state.autoplay.speed;
        let title;
        let statusText;
        let toneClass = 'idle';
        if (waiting) {
            title = '自动播放 · 等待其他真人准备';
            statusText = '还有 ' + unready + ' 位真人未准备；不会替其他真人跳过决策。所有真人就绪后继续自动推进。';
            toneClass = 'waiting';
        } else if (active) {
            title = '自动播放中';
            statusText = '已自动托管我的席位，按定时收盘进入下一交易日；暂停只停推进，不关闭“托管我自己”。';
            toneClass = 'active';
        } else {
            title = '自动播放已暂停';
            statusText = me.autopilot
                ? '“托管我自己”仍开启；开启自动播放后会按所选倍速连续收盘进入下一交易日。'
                : '开启后会自动打开“托管我自己”，代我安排三类操作并准备，再按所选倍速连续收盘进入下一交易日。';
        }
        const toggleLabel = active ? '暂停自动播放' : '开启自动播放';
        const chips = AUTOPLAY_PRESETS.map(function (preset) {
            const selected = Math.abs(Number(preset) - Number(speed)) < 0.001;
            return '<button class="speed-chip' + (selected ? ' active' : '') + '" type="button" data-action="set-speed" data-speed="' + preset + '" aria-pressed="' + (selected ? 'true' : 'false') + '">' + preset + '×</button>';
        }).join('');
        return (
            '<section class="autoplay-card card ' + toneClass + '" id="autoplay-panel" aria-labelledby="autoplay-title">' +
                '<div class="autoplay-head">' +
                    '<div class="autoplay-copy">' +
                        '<div class="autoplay-kicker"><span class="autoplay-dot" aria-hidden="true"></span><span>AUTO PLAY · 仅房主可控</span></div>' +
                        '<h2 id="autoplay-title">' + esc(title) + '</h2>' +
                        '<p class="autoplay-status" role="status" id="autoplay-status">' + esc(statusText) + '</p>' +
                    '</div>' +
                    '<button class="btn ' + (active ? 'btn-ghost autoplay-on' : 'btn-primary') + ' autoplay-toggle-btn" id="autoplay-toggle" type="button" data-action="toggle-autoplay" aria-pressed="' + (active ? 'true' : 'false') + '"' + dis(state.busy && !active) + '>' + esc(toggleLabel) + '</button>' +
                '</div>' +
                '<div class="autoplay-speed-row">' +
                    '<span class="autoplay-speed-label" id="autoplay-speed-label">加速倍数</span>' +
                    '<div class="speed-chips" role="group" aria-labelledby="autoplay-speed-label">' + chips + '</div>' +
                    '<label class="speed-custom" for="autoplay-speed"><span>自定义</span><span class="speed-input-wrap"><input id="autoplay-speed" type="number" inputmode="decimal" min="' + AUTOPLAY_MIN_SPEED + '" max="' + AUTOPLAY_MAX_SPEED + '" step="0.5" value="' + formatSpeed(speed) + '" aria-describedby="autoplay-speed-hint"><span class="speed-unit" aria-hidden="true">×</span></span></label>' +
                    '<span class="autoplay-interval">每个交易日约 <strong data-autoplay-interval>' + autoplayIntervalText() + '</strong> 秒</span>' +
                '</div>' +
                '<p class="autoplay-hint" id="autoplay-speed-hint">可设 ' + AUTOPLAY_MIN_SPEED + '–' + AUTOPLAY_MAX_SPEED + ' 倍（1× 基准 5 秒/交易日，20× 约 0.25 秒/交易日），倍速会记住。自动播放只在房主页面推进；暂停或刷新不会关闭“托管我自己”，也不会替未准备的其他真人强制收盘。</p>' +
            '</section>'
        );
    }

    function renderRatioCard(view) {
        const stats = view && view.moduleStats ? view.moduleStats : null;
        const shares = stats && stats.shares ? stats.shares : { arena: 0.4, peer: 0.3, system: 0.3 };
        const pvpShare = stats && typeof stats.pvpShare === 'number' ? stats.pvpShare : 0.7;
        const pct = function (fraction) {
            return (Math.max(0, Number(fraction) || 0) * 100).toFixed(1) + '%';
        };
        const width = function (fraction) {
            return (Math.max(0, Number(fraction) || 0) * 100).toFixed(2) + '%';
        };
        return (
            '<section class="ratio-card card" aria-label="玩法配比">' +
                '<div class="ratio-bar" aria-hidden="true">' +
                    '<span class="ratio-fill ratio-fill-arena" style="width:' + width(shares.arena) + '"></span>' +
                    '<span class="ratio-fill ratio-fill-peer" style="width:' + width(shares.peer) + '"></span>' +
                    '<span class="ratio-fill ratio-fill-system" style="width:' + width(shares.system) + '"></span>' +
                '</div>' +
                '<div class="ratio-labels">' +
                    '<span class="pvp"><strong>' + pct(pvpShare) + ' 玩家对玩家</strong>：多空擂台 ' + pct(shares.arena) + ' + 玩家盘 ' + pct(shares.peer) + '</span>' +
                    '<span class="pve"><strong>' + pct(shares.system) + ' 系统与规则</strong>：系统盘今日单 + 行情 + 自动收盘</span>' +
                '</div>' +
                '<p class="ratio-target-note">' + (stats ? '本房实测口径：已结算的擂台下注额、玩家盘成交额与系统盘成交额（手续费前）；结构目标 70% PvP / 30% 系统。' : '结构目标 70% PvP / 30% 系统；首日收盘后显示本房实测配比。') + '</p>' +
            '</section>'
        );
    }

    function renderMarketPanel(view) {
        const newsHtml = view.news.map(function (item) {
            const positive = item.direction === '利好';
            return (
                '<article class="news-item ' + (positive ? 'positive' : 'negative') + '">' +
                    '<div class="news-top"><span class="news-tagline ' + (positive ? 'up' : 'down') + '">' + esc(item.direction) + ' ' + fmtPct(item.impactPct) + '</span>' +
                    '<span class="news-stock">' + esc(item.glyph) + ' ' + esc(item.name) + ' · ' + esc(item.ticker) + '</span></div>' +
                    '<h3 class="news-headline">' + esc(item.headline) + '</h3>' +
                    '<p class="news-body">' + esc(item.body) + '</p>' +
                '</article>'
            );
        }).join('') || '<div class="empty">今日暂无快讯，收盘价仍会按景气与市场噪声波动。</div>';
        const rows = view.stockOrder.map(function (ticker) {
            const stock = view.stocks[ticker];
            const featured = ticker === view.featured;
            const deltaClass = tone(stock.lastChangePct);
            return (
                '<div class="market-row ' + (featured ? 'featured' : '') + '">' +
                    avatarBox(stock.glyph, stock.color, 'stock-avatar') +
                    '<div class="stock-main"><div class="stock-name">' + esc(stock.name) + (featured ? '<span class="target-badge">擂台</span>' : '') + '</div>' +
                    '<div class="stock-meta">' + esc(stock.ticker) + ' · ' + esc(stock.sector) + ' · 合理 ' + Math.round(stock.fair) + '</div></div>' +
                    '<div class="stock-price">' + fmtInt(stock.price) + '</div>' +
                    '<div class="stock-change ' + deltaClass + '">' + fmtPct(stock.lastChangePct) + '</div>' +
                '</div>'
            );
        }).join('');
        return (
            '<section class="panel card" id="market-panel">' +
                '<div class="panel-head"><div><div class="kicker">MARKET &amp; NEWS</div><h2>今日快讯与行情</h2></div><span class="pill pill-gold">指数 ' + Number(view.index.value).toFixed(1) + '</span></div>' +
                '<div class="news-list">' + newsHtml + '</div>' +
                '<div class="market-list">' + rows + '</div>' +
                '<p class="form-hint">现价为最近一次收盘价；涨跌幅为最近一次收盘变动；金框“擂台”是今日多空擂台标的。所有行情只属于本 Demo。</p>' +
            '</section>'
        );
    }

    function renderArenaPanel(view) {
        const ui = state.ui;
        const me = view.me;
        const locked = me.ready;
        const stock = view.stocks[view.featured];
        const pool = view.arenaPool;
        const total = Number(pool.total) || 0;
        const upWidth = total > 0 ? Math.round((Number(pool.up) / total) * 100) : 50;
        const downWidth = total > 0 ? 100 - upWidth : 50;
        const stack = view.players.filter(function (p) { return p.arena; }).map(function (p) {
            const side = p.arena.side;
            return '<span class="stake-chip ' + side + '"><strong>' + esc(p.name) + (p.id === me.id ? '（你）' : '') + actorTag(p.isSimulated, p.autopilot) + '</strong><span class="' + side + '">' + sideLabel(side) + '</span><span class="num">' + fmtInt(p.arena.stake) + '</span></span>';
        }).join('');
        const mine = autoNoteHtml(me) + (me.arena
            ? '<div class="order-active"><span>我的擂台票：<strong>' + sideLabel(me.arena.side) + '</strong> <span class="num">' + fmtInt(me.arena.stake) + '</span> 贡献值（已冻结）</span>' +
              '<button class="btn btn-sm btn-danger-soft" type="button" data-action="clear-arena"' + dis(locked || state.busy) + '>撤回下注</button></div>'
            : '');
        return (
            '<section class="panel card" id="arena-panel">' +
                '<div class="panel-head"><div><div class="kicker">DAILY ARENA · ZERO-SUM PVP</div><h2>玩家多空擂台</h2><p class="panel-sub">' + (Number(view.simulatedCount) > 0 ? '带“模拟”标记的陪练与真人同池对赌，按同一套下注与分账规则；它们不是真人玩家。' : '用真金白银表达观点，对手是同一房间里的其他真人。') + '</p></div><span class="share-badge pvp">PvP · 40%</span></div>' +
                '<div class="arena-featured">' +
                    '<div class="featured-stock">' + avatarBox(stock.glyph, stock.color, 'stock-avatar') +
                        '<div><div class="featured-name">' + esc(stock.name) + ' <span class="dim small">' + esc(stock.ticker) + '</span></div>' +
                        '<div class="featured-meta">今日擂台标的 · 期初基准价 ' + fmtInt(stock.openPrice) + ' 贡献值</div></div>' +
                    '</div>' +
                    '<div class="featured-price"><strong>' + fmtInt(stock.price) + '</strong><span>当前价 / 期初 ' + fmtInt(stock.openPrice) + '</span></div>' +
                '</div>' +
                '<div class="pool-bars" aria-label="今日奖池分布">' +
                    '<div class="pool-bar"><span class="pool-up" style="width:' + upWidth + '%"></span><span class="pool-down" style="width:' + downWidth + '%"></span></div>' +
                    '<div class="pool-stats"><span class="up">看涨 <strong id="arena-pool-up">' + fmtInt(pool.up) + '</strong>（' + pool.countUp + ' 人）</span><span class="down">看跌 <strong id="arena-pool-down">' + fmtInt(pool.down) + '</strong>（' + pool.countDown + ' 人）</span></div>' +
                '</div>' +
                '<div class="stake-list">' + (stack || '<span class="dim small">还没有人下注。先下注的人，要承担被后手针对的风险。</span>') + '</div>' +
                mine +
                '<div class="segmented" role="group" aria-label="选择擂台方向">' +
                    '<button class="seg-btn up ' + (ui.arenaSide === 'up' ? 'active' : '') + '" type="button" data-action="pick-arena-side" data-side="up"' + dis(locked) + '>看涨 · 收盘价更高</button>' +
                    '<button class="seg-btn down ' + (ui.arenaSide === 'down' ? 'active' : '') + '" type="button" data-action="pick-arena-side" data-side="down"' + dis(locked) + '>看跌 · 收盘价更低</button>' +
                '</div>' +
                '<div class="form-grid">' +
                    '<label class="field"><span>下注额（贡献值，至少 ' + esc(view.rules.arenaMinStake) + '）</span><input type="number" id="arena-stake" min="' + esc(view.rules.arenaMinStake) + '" step="10" inputmode="numeric" value="' + esc(ui.arenaStake) + '"' + dis(locked) + '></label>' +
                    '<button class="btn btn-primary" type="button" data-action="submit-arena"' + dis(locked || state.busy) + '>' + (me.arena ? '更新下注' : '确认下注') + '</button>' +
                '</div>' +
                '<p class="form-hint">今日以 <strong>' + esc(stock.ticker) + '</strong> 期初价 ' + fmtInt(stock.openPrice) + ' 为基准：收盘价更高 = 看涨胜，更低 = 看跌胜，持平 = 走平。赢家按下注占比平分全部奖池；只有单边下注或平局时全额退回。系统不坐庄、不抽成、不补钱。</p>' +
            '</section>'
        );
    }

    function renderPeerPanel(view) {
        const ui = state.ui;
        const me = view.me;
        const locked = me.ready;
        const options = view.stockOrder.map(function (ticker) {
            const stock = view.stocks[ticker];
            return '<option value="' + esc(ticker) + '"' + (ui.peerTicker === ticker ? ' selected' : '') + '>' + esc(ticker + ' ' + stock.name) + ' · ' + fmtInt(stock.price) + '</option>';
        }).join('');
        const mine = autoNoteHtml(me) + (me.peerOrder
            ? '<div class="order-active"><span>我在玩家盘：<strong>' + orderSideLabel(me.peerOrder.side) + '</strong> ' + esc(stockLabel(view, me.peerOrder.ticker)) + ' <span class="num">' + fmtInt(me.peerOrder.qty) + '</span> 股 @ 限价 <span class="num">' + fmtInt(me.peerOrder.price) + '</span></span>' +
              '<button class="btn btn-sm btn-danger-soft" type="button" data-action="clear-peer-order"' + dis(locked || state.busy) + '>撤单</button></div>'
            : '');
        const buys = view.openPeerOrders.filter(function (o) { return o.side === 'buy'; }).sort(function (a, b) { return b.price - a.price || a.seq - b.seq; });
        const sells = view.openPeerOrders.filter(function (o) { return o.side === 'sell'; }).sort(function (a, b) { return a.price - b.price || a.seq - b.seq; });
        function bookRows(list, emptyText) {
            if (!list.length) return '<div class="empty">' + emptyText + '</div>';
            return list.map(function (order) {
                return '<div class="book-row"><span><strong>' + esc(order.name) + (order.playerId === me.id ? '（我）' : '') + actorTag(order.isSimulated, order.autopilot) + '</strong> · ' + esc(order.ticker) + ' ' + fmtInt(order.qty) + ' 股</span><span class="num ' + (order.side === 'buy' ? 'up' : 'down') + '">@ ' + fmtInt(order.price) + '</span></div>';
            }).join('');
        }
        const trades = view.peerTrades.slice().reverse().slice(0, 6).map(function (trade) {
            return '<div class="trade-row"><span><strong>' + esc(trade.buyerName) + '</strong>' + actorTag(trade.buyerSimulated, trade.buyerAutopilot) + ' 从 <strong>' + esc(trade.sellerName) + '</strong>' + actorTag(trade.sellerSimulated, trade.sellerAutopilot) + ' 买入 ' + esc(trade.ticker) + ' <span class="num">' + fmtInt(trade.qty) + '</span> 股</span><span class="num">D' + esc(trade.day) + ' · @ ' + fmtInt(trade.price) + '</span></div>';
        }).join('');
        return (
            '<section class="panel card" id="peer-panel">' +
                '<div class="panel-head"><div><div class="kicker">PLAYER MARKET · PEER-TO-PEER</div><h2>玩家盘 · 限价撮合</h2><p class="panel-sub">' + (Number(view.simulatedCount) > 0 ? '挂给其他玩家席位的限价单；带“模拟”标记的陪练也按同一撮合规则参与，成交对手不是系统。' : '挂给其他真人看的限价单；成交对手是玩家，不是系统。') + '</p></div><span class="share-badge pvp">PvP · 30%</span></div>' +
                mine +
                '<div class="segmented" role="group" aria-label="玩家盘方向">' +
                    '<button class="seg-btn ' + (ui.peerSide === 'buy' ? 'active' : '') + '" type="button" data-action="pick-peer-side" data-side="buy"' + dis(locked) + '>买入</button>' +
                    '<button class="seg-btn ' + (ui.peerSide === 'sell' ? 'active' : '') + '" type="button" data-action="pick-peer-side" data-side="sell"' + dis(locked) + '>卖出</button>' +
                '</div>' +
                '<div class="form-grid">' +
                    '<label class="field"><span>股票</span><select id="peer-ticker"' + dis(locked) + '>' + options + '</select></label>' +
                    '<label class="field"><span>数量（股）</span><input type="number" id="peer-qty" min="1" step="1" inputmode="numeric" value="' + esc(ui.peerQty) + '"' + dis(locked) + '></label>' +
                    '<label class="field"><span>限价（贡献值/股）</span><input type="number" id="peer-price" min="1" step="1" inputmode="numeric" value="' + esc(ui.peerPrice) + '"' + dis(locked) + '></label>' +
                '</div>' +
                '<div class="form-actions"><button class="btn btn-teal" type="button" data-action="submit-peer-order"' + dis(locked || state.busy) + '>' + (me.peerOrder ? '先撤单后才能挂新单' : '挂上玩家盘') + '</button></div>' +
                '<p class="form-hint" id="peer-hint">' + peerHintHtml() + '</p>' +
                '<p class="form-hint">当日有效，收盘只撮合一次：<strong>价格优先、同价时间优先</strong>；买单限价 ≥ 卖单限价才成交，成交价取双方限价中点（向下取整）。买卖双方都零手续费；收盘未成交的部分自动解冻失效。带“模拟”标记的陪练同规则参与撮合；关闭陪练且只有 1 位真人时没有对手盘。</p>' +
                '<div class="book-grid">' +
                    '<div class="book-col"><h4>玩家盘 · 买单墙</h4>' + bookRows(buys, '还没有买单') + '</div>' +
                    '<div class="book-col"><h4>玩家盘 · 卖单墙</h4>' + bookRows(sells, '还没有卖单') + '</div>' +
                '</div>' +
                '<div class="trade-block"><h4>最近玩家盘成交</h4><div class="trade-list" id="peer-trades">' + (trades || '<div class="empty">还没有玩家盘成交：双方限价重叠后才会成交。</div>') + '</div></div>' +
            '</section>'
        );
    }

    function renderSystemPanel(view) {
        const ui = state.ui;
        const me = view.me;
        const locked = me.ready;
        const options = view.stockOrder.map(function (ticker) {
            const stock = view.stocks[ticker];
            return '<option value="' + esc(ticker) + '"' + (ui.sysTicker === ticker ? ' selected' : '') + '>' + esc(ticker + ' ' + stock.name) + ' · ' + fmtInt(stock.price) + '</option>';
        }).join('');
        const mine = autoNoteHtml(me) + (me.systemOrder
            ? '<div class="order-active"><span>我的系统盘今日单：<strong>' + orderSideLabel(me.systemOrder.side) + '</strong> ' + esc(stockLabel(view, me.systemOrder.ticker)) + ' <span class="num">' + fmtInt(me.systemOrder.qty) + '</span> 股' + (me.systemOrder.side === 'buy' ? '（冻结 ' + fmtInt(me.systemOrder.reserve) + '）' : '') + '</span>' +
              '<button class="btn btn-sm btn-danger-soft" type="button" data-action="clear-system-order"' + dis(locked || state.busy) + '>撤单</button></div>'
            : '');
        return (
            '<section class="panel card" id="system-panel">' +
                '<div class="panel-head"><div><div class="kicker">SYSTEM DESK · FALLBACK LIQUIDITY</div><h2>系统盘 · 今日收盘单</h2><p class="panel-sub">没有对手盘时的兜底通道：保证成交，但要付 0.6% 手续费。</p></div><span class="share-badge pve">PvE · 30%</span></div>' +
                mine +
                '<div class="segmented" role="group" aria-label="系统盘方向">' +
                    '<button class="seg-btn ' + (ui.sysSide === 'buy' ? 'active' : '') + '" type="button" data-action="pick-system-side" data-side="buy"' + dis(locked) + '>买入</button>' +
                    '<button class="seg-btn ' + (ui.sysSide === 'sell' ? 'active' : '') + '" type="button" data-action="pick-system-side" data-side="sell"' + dis(locked) + '>卖出</button>' +
                '</div>' +
                '<div class="form-grid">' +
                    '<label class="field"><span>股票</span><select id="sys-ticker"' + dis(locked) + '>' + options + '</select></label>' +
                    '<label class="field"><span>数量（股）</span><input type="number" id="sys-qty" min="1" step="1" inputmode="numeric" value="' + esc(ui.sysQty) + '"' + dis(locked) + '></label>' +
                '</div>' +
                '<div class="form-actions"><button class="btn" type="button" data-action="submit-system-order"' + dis(locked || state.busy) + '>提交今日系统单</button></div>' +
                '<p class="form-hint" id="sys-hint">' + sysHintHtml() + '</p>' +
                '<p class="form-hint">系统盘今日单按今日收盘价成交，买入手续费 0.6%（向上取整到贡献值），卖出从到账中扣除；不能撤到明天，收盘前可撤单。买入按今日涨停价预冻结，成交后退回多冻结的部分。</p>' +
            '</section>'
        );
    }

    function arenaResultText(arena) {
        const winners = arena.winners.map(function (w) {
            return '<span class="up">' + esc(w.name) + actorTag(w.simulated, w.autopilot) + ' +' + fmtInt(w.net) + '</span>（下注 ' + fmtInt(w.stake) + '，分得 ' + fmtInt(w.payout) + '）';
        });
        const losers = arena.losers.map(function (l) {
            return '<span class="down">' + esc(l.name) + actorTag(l.simulated, l.autopilot) + ' ' + fmtSigned(l.net) + '</span>';
        });
        const refunds = arena.refunds.map(function (r) {
            return esc(r.name) + actorTag(r.simulated, r.autopilot) + ' 退回 ' + fmtInt(r.payout);
        });
        const parts = [];
        if (winners.length) parts.push('赢家：' + winners.join('；'));
        if (losers.length) parts.push('输家：' + losers.join('；'));
        if (refunds.length) parts.push('退回：' + refunds.join('；'));
        return parts.join('<br>') || esc(arena.note || '本日无人下注');
    }

    function renderReportPanel(view) {
        const report = view.lastReport;
        if (!report) {
            return (
                '<section class="panel card report-panel" id="last-report">' +
                    '<div class="panel-head"><div><div class="kicker">LAST CLOSE</div><h2>最近收盘</h2></div><span class="pill">尚无记录</span></div>' +
                    '<div class="empty">还没有收盘记录。至少 2 位真人全部点“准备就绪”后系统会自动收盘；单人调试时，房主可以直接点“房主立即收盘”。</div>' +
                '</section>'
            );
        }
        const reason = report.reason === 'all_ready'
            ? '全员准备 · 系统自动收盘'
            : (report.reason === 'host_force' ? '房主 ' + esc(report.closedBy) + ' 立即收盘' : '收盘结算');
        const closeChips = view.stockOrder.map(function (ticker) {
            const c = report.closes[ticker];
            return '<span class="stake-chip"><strong>' + esc(ticker) + '</strong> ' + fmtInt(c.prevPrice) + ' → ' + fmtInt(c.closePrice) + ' <span class="' + tone(c.changePct) + ' num">' + fmtPct(c.changePct) + '</span></span>';
        }).join('');
        const arena = report.arena;
        const peerRows = report.peerTrades.map(function (trade) {
            return '<div class="trade-row"><span><strong>' + esc(trade.buyerName) + '</strong>' + actorTag(trade.buyerSimulated, trade.buyerAutopilot) + ' 从 <strong>' + esc(trade.sellerName) + '</strong>' + actorTag(trade.sellerSimulated, trade.sellerAutopilot) + ' 买入 ' + esc(trade.ticker) + ' <span class="num">' + fmtInt(trade.qty) + '</span> 股</span><span class="num">@ ' + fmtInt(trade.price) + '</span></div>';
        }).join('');
        const sysRows = report.systemFills.map(function (fill) {
            return '<div class="trade-row"><span><strong>' + esc(fill.name) + '</strong>' + actorTag(fill.simulated, fill.autopilot) + ' ' + orderSideLabel(fill.side) + ' ' + esc(fill.ticker) + ' <span class="num">' + fmtInt(fill.qty) + '</span> 股</span><span class="num">@ ' + fmtInt(fill.price) + ' · 费 ' + fmtInt(fill.fee) + '</span></div>';
        }).join('');
        return (
            '<section class="panel card report-panel" id="last-report" data-seq="' + esc(report.seq) + '">' +
                '<div class="panel-head"><div><div class="kicker">DAY ' + esc(report.day) + ' CLOSED · ' + esc(reason) + '</div><h2>第 ' + esc(report.day) + ' 日收盘结果</h2></div><span class="pill pill-gold">指数 ' + Number(report.index.value).toFixed(1) + ' · ' + fmtPct(report.index.changePct) + '</span></div>' +
                '<div class="report-grid">' +
                    '<div class="report-block report-wide"><h4>六只股票收盘价</h4><div class="stake-list">' + closeChips + '</div></div>' +
                    '<div class="report-block"><h4>多空擂台 · ' + esc(arena.ticker) + ' ' + esc(arena.name) + '</h4>' +
                        '<p>期初基准 <span class="num">' + fmtInt(arena.prevPrice) + '</span> → 收盘 <span class="num">' + fmtInt(arena.closePrice) + '</span>，结果 <strong class="' + (arena.outcome === 'up' ? 'up' : arena.outcome === 'down' ? 'down' : 'flat') + '">' + esc(arena.outcomeLabel) + '</strong>；总奖池 <span class="num">' + fmtInt(arena.pool) + '</span> 贡献值。</p>' +
                        '<p>' + arenaResultText(arena) + '</p>' +
                        '<p class="dim">' + esc(arena.note || '') + '</p>' +
                    '</div>' +
                    '<div class="report-block"><h4>玩家盘 P2P 成交</h4>' +
                        (peerRows ? '<div class="trade-list">' + peerRows + '</div>' : '<p class="dim">本日没有玩家盘成交。</p>') +
                        '<p class="dim">收盘未成交失效的玩家盘委托：' + fmtInt(report.peerExpired) + ' 张（冻结已释放）。</p>' +
                    '</div>' +
                    '<div class="report-block report-wide"><h4>系统盘成交（PvE · 0.6% 手续费）</h4>' +
                        (sysRows ? '<div class="trade-list">' + sysRows + '</div>' : '<p class="dim">本日无系统盘成交。</p>') +
                    '</div>' +
                '</div>' +
            '</section>'
        );
    }

    function renderPortfolioPanel(view) {
        const me = view.me;
        const holdingsHtml = me.holdings.map(function (item) {
            return (
                '<div class="holding-row">' +
                    avatarBox(item.glyph, item.color, 'stock-avatar') +
                    '<div class="holding-main"><div class="holding-name">' + esc(item.name) + ' <span class="dim">' + esc(item.ticker) + '</span></div>' +
                    '<div class="holding-meta">持仓 ' + fmtInt(item.qty) + ' 股 · 可卖 ' + fmtInt(item.availableQty) + ' 股 · 现价 ' + fmtInt(item.price) + '</div>' +
                    '<div class="holding-meta">摊薄成本 ' + Number(item.avgCost).toFixed(2) + ' · 成本 ' + fmtInt(item.cost) + '</div></div>' +
                    '<div class="holding-num"><strong>' + fmtInt(item.value) + '</strong><span class="' + tone(item.pnl) + '">' + fmtSigned(item.pnl) + '</span></div>' +
                '</div>'
            );
        }).join('') || '<div class="empty">还没有持仓。想当卖家，先在系统盘买入，或等玩家盘有人愿意卖给你；空仓也能参加多空擂台。</div>';
        const floating = me.holdings.reduce(function (total, item) { return total + (Number(item.pnl) || 0); }, 0);
        return (
            '<section class="panel card" id="portfolio-panel">' +
                '<div class="panel-head"><div><div class="kicker">MY PORTFOLIO</div><h2>我的持仓</h2></div><span class="pill pill-gold"># ' + esc(me.rank) + '</span></div>' +
                '<div class="summary-strip">' +
                    '<div class="summary-item"><span>持仓市值</span><strong>' + fmtInt(me.holdingsValue) + '</strong></div>' +
                    '<div class="summary-item"><span>浮动盈亏</span><strong class="' + tone(floating) + '">' + fmtSigned(floating) + '</strong></div>' +
                    '<div class="summary-item"><span>已实现盈亏</span><strong class="' + tone(me.realized) + '">' + fmtSigned(me.realized) + '</strong></div>' +
                '</div>' +
                '<div class="holding-list">' + holdingsHtml + '</div>' +
                '<p class="form-hint">冻结明细：擂台 ' + fmtInt(me.frozen.arena) + ' · 玩家盘 ' + fmtInt(me.frozen.peer) + ' · 系统盘 ' + fmtInt(me.frozen.system) + ' · 合计 ' + fmtInt(me.frozen.total) + ' 贡献值。成本含系统盘手续费。</p>' +
            '</section>'
        );
    }

    function renderRankingPanel(view) {
        const me = view.me;
        const humanCount = view.players.filter(function (p) { return !p.isSimulated; }).length;
        const simCount = Number(view.simulatedCount) || 0;
        const rows = view.players.map(function (player) {
            const positions = Object.keys(player.positions).length
                ? Object.keys(player.positions).map(function (ticker) { return ticker + '×' + fmtInt(player.positions[ticker]); }).join(' · ')
                : '空仓';
            return (
                '<div class="player-row ' + (player.id === me.id ? 'me-row' : '') + (player.autopilot && !player.isSimulated ? ' autopilot' : '') + '" data-player-id="' + esc(player.id) + '">' +
                    '<div class="player-rank">' + esc(player.rank) + '</div>' +
                    avatarBox(player.glyph, player.color, 'player-avatar') +
                    '<div class="player-main"><div class="player-name">' + esc(player.name) +
                        (player.id === me.id ? '<span class="pill pill-gold">你</span>' : '') +
                        (player.isSimulated ? '<span class="pill pill-sim">模拟</span>' : '') +
                        (!player.isSimulated && player.autopilot ? '<span class="pill auto-tag">托管</span>' : '') +
                        (player.isHost ? '<span class="pill">房主</span>' : '') +
                        (player.ready ? '<span class="pill pill-teal">已准备</span>' : '') +
                        (player.arena ? '<span class="pill ' + (player.arena.side === 'up' ? 'pill-up' : 'pill-down') + '">' + sideLabel(player.arena.side) + ' ' + fmtInt(player.arena.stake) + '</span>' : '') +
                    '</div>' +
                    '<div class="player-side">持仓 ' + esc(positions) + (player.isSimulated ? ' · 陪练风格：' + esc(player.style || '均衡') : (player.autopilot ? ' · 托管策略：' + esc(player.style || '均衡') : '')) + '<br>擂台 ' + fmtSigned(player.arenaNet) + ' · 玩家盘 ' + fmtInt(player.peerTrades) + ' 笔 · 系统盘 ' + fmtInt(player.systemTrades) + ' 笔</div></div>' +
                    '<div class="player-value"><strong>' + fmtInt(player.equity) + '</strong><span class="' + tone(player.returnPct) + '">' + fmtPct(player.returnPct) + '</span></div>' +
                '</div>'
            );
        }).join('');
        return (
            '<section class="panel card" id="ranking-panel">' +
                '<div class="panel-head"><div><div class="kicker">ROOM RANKING</div><h2>长期排行</h2></div><span class="pill pill-teal">' + humanCount + ' 真人' + (simCount > 0 ? ' + ' + simCount + ' 模拟' : '') + '</span></div>' +
                '<div class="player-list">' + rows + '</div>' +
                '<p class="form-hint">按当前总资产实时排名，不设终局。带“模拟”标记的是系统补位的陪练，与真人同池、使用同一套规则和 10,000 期初贡献值；带“托管”标记的是开启模拟策略的真人在席。真人加入满座时会移除 1 位陪练让座，陪练不会阻止最后一位真人离开。</p>' +
            '</section>'
        );
    }

    function isMobileViewport() {
        return !!(window.matchMedia && window.matchMedia('(max-width: 720px)').matches);
    }

    function renderMobileBar(view) {
        if (!isMobileViewport()) return '';
        const me = view.me;
        const autoOn = !!me.autopilot;
        let readyHtml;
        if (autoOn) {
            readyHtml = '<span class="mobile-auto-pill">托管中 · 已代准备</span>';
        } else if (me.ready) {
            readyHtml = '<button class="btn btn-ghost btn-sm" type="button" data-action="ready" data-ready="0"' + dis(state.busy) + '>取消准备</button>';
        } else {
            readyHtml = '<button class="btn btn-primary btn-sm" type="button" data-action="ready" data-ready="1"' + dis(state.busy) + '>准备就绪</button>';
        }
        const closeHtml = me.isHost
            ? '<button class="btn btn-primary btn-sm" type="button" data-action="force-close"' + dis(state.busy) + '>房主立即收盘</button>'
            : '';
        return (
            '<div class="mobile-action-bar" role="region" aria-label="今日快捷操作">' +
                '<div class="mobile-bar-meta"><strong>D' + esc(view.day) + ' · 第 ' + esc(me.rank) + ' 名</strong><small>' + fmtInt(me.equity) + ' 贡献值 · ' + fmtPct(me.returnPct) + '</small></div>' +
                '<div class="mobile-bar-actions">' + readyHtml + closeHtml + '</div>' +
            '</div>'
        );
    }

    function renderGame() {
        const view = state.view;
        if (!view) return;
        const game = $('#game-screen');
        const focus = captureFocus();
        const scrollY = window.scrollY;
        game.hidden = false;
        game.innerHTML =
            '<div class="game-wrap">' +
                renderHero(view) +
                renderAutoplayPanel(view) +
                renderRatioCard(view) +
                '<div class="game-grid">' +
                    '<div class="col-left">' + renderMarketPanel(view) + '</div>' +
                    '<div class="col-main">' + renderArenaPanel(view) + renderPeerPanel(view) + renderSystemPanel(view) + renderReportPanel(view) + '</div>' +
                    '<aside class="col-side">' + renderPortfolioPanel(view) + renderRankingPanel(view) + '</aside>' +
                '</div>' +
                renderMobileBar(view) +
            '</div>';
        restoreFocus(focus);
        window.scrollTo(0, scrollY);
    }

    /* ---------- 弹层：规则 ---------- */

    function openRules() {
        const active = document.activeElement;
        state.modalTrigger = active && active !== document.body && typeof active.focus === 'function' ? active : null;
        const shell = $('.app-shell');
        if (shell) {
            shell.inert = true;
            shell.setAttribute('aria-hidden', 'true');
        }
        const root = $('#modal-root');
        root.innerHTML =
            '<div class="modal-backdrop" data-action="close-modal">' +
                '<div class="modal" role="dialog" aria-modal="true" aria-labelledby="rules-title">' +
                    '<div class="modal-head"><h2 id="rules-title">玩家盘 · 玩法说明</h2><button class="modal-close" type="button" data-action="close-modal" aria-label="关闭规则">×</button></div>' +
                    '<p>这是给约 5 人同时在线的小服设计的长期股票博弈：每间房最多 5 个玩家席位，真人优先；单人调试时房主可以补入带“模拟”标记的模拟陪练凑桌或随时移除。目标不是把系统当提款机，而是<strong>猜中其他参与者、把贡献值从对手那里赢过来</strong>。</p>' +
                    '<h3>模拟陪练 · 补位与单人调试</h3><ul>' +
                        '<li>房间默认由房主带入 4 位模拟陪练（共 5 席）。模拟陪练与真人使用同样的 10,000 期初贡献值、三类玩法、冻结、手续费与收盘规则；在排行榜、擂台票、玩家盘挂单与成交记录中始终带<strong>“模拟”</strong>标记，不冒充真人。</li>' +
                        '<li>真人加入时若已满座，会自动移除最后入座的 1 位模拟陪练让出席位；真人离开不会自动补回陪练。房主在未准备时可以“补入模拟陪练”填满空位，或“移除模拟陪练”只保留真人席位；最后一位真人离开时房间关闭（陪练不会留房）。</li>' +
                        '<li><strong>自动收盘仍只认真人：</strong>至少 2 位真人、且所有真人都准备后，系统才会自动收盘。只有 1 位真人时，哪怕陪练都已就绪也不会自动触发；单人调试可点“房主立即收盘”推进。陪练总是就绪，并会参与多空擂台、玩家盘限价撮合与系统盘今日单。</li>' +
                    '</ul>' +
                    '<h3>70% PvP · 40% 多空擂台</h3><ul>' +
                        '<li>每个交易日有一只擂台标的（六只股票轮换）。你可以押<strong>看涨</strong>或<strong>看跌</strong>，下注额至少 10 贡献值，下注即冻结；准备前可更新或撤回。</li>' +
                        '<li>收盘时比较<strong>今日收盘价</strong>与<strong>今日期初基准价</strong>。押对的一方按下注占比平分全部奖池（先按比例向下取整，余数从下注额更大的玩家起逐枚补足）；押错的一方失去下注。</li>' +
                        '<li>若收盘价持平、无人下注，或只有单边下注（没有对手方），全部下注原额退回。系统不抽成、不补钱、不坐庄；模拟陪练与真人在同一个奖池里按相同规则下注、分账。</li>' +
                    '</ul>' +
                    '<h3>70% PvP · 30% 玩家盘限价撮合</h3><ul>' +
                        '<li>每人每天最多挂一张玩家盘限价单：股票、买入/卖出、数量、限价。买单按限价冻结贡献值；卖单冻结相应股份，不能裸卖空。</li>' +
                        '<li>收盘统一撮合玩家席位对手盘（真人或带“模拟”标记的陪练）：<strong>价格优先、同价按挂单时间优先</strong>；买单限价 ≥ 卖单限价才成交，成交价 = 双方限价中点向下取整（不会差于任何一方的限价）。</li>' +
                        '<li>PvP 成交零手续费，贡献值和股份直接在两位玩家席位之间转移（陪练的持仓、可用资金和盈亏同样真实记账）；未成交部分收盘即解冻失效。挂牌公开可见，其他席位可以针对你的报价提前应对。</li>' +
                    '</ul>' +
                    '<h3>30% 系统侧 · 系统盘、行情与自动收盘</h3><ul>' +
                        '<li>每人每天最多一张系统盘“今日收盘单”。它保证按今日收盘价成交：买入冻结按今日涨停价（期初价上浮 10% 向上取整）计算并加 0.6% 手续费上限，成交后多冻结部分退回；卖出从到账中扣 0.6% 手续费。手续费向上取整到贡献值。</li>' +
                        '<li>六只股票每日收盘价由系统按景气、当日两只快讯、合理价回归与噪声生成，单日涨跌幅限制 ±10%，最低 5 贡献值。玩家盘成交价是双方协商结果，不直接决定收盘价。</li>' +
                        '<li><strong>自动收盘：</strong>至少 2 位真人，且房间内所有真人都点“准备就绪”后，系统立即自动收盘并进入下一交易日。房主也可以在任何时候“立即收盘”（按已提交操作结算）。</li>' +
                    '</ul>' +
                    '<h3>托管我自己 · 单人自动调试</h3><ul>' +
                        '<li>房间顶部的<strong>“托管我自己”开关</strong>打开后，会立即清空你当天的手动操作，由同一套“模拟真人”策略替你安排擂台、玩家盘、系统盘三类操作，并自动代你准备。你的席位仍然是<strong>真人席位</strong>（不是模拟陪练），房主权限不变，也依然计入“至少 2 位真人”的自动收盘条件；排行榜与成交记录中会带紫色的<strong>“托管”</strong>标记。</li>' +
                        '<li>托管期间你仍是房主、仍可点“房主立即收盘”“重开演示”或离开；但当天不能手动下单、准备、撤单或调整模拟陪练。需要接管时先关闭开关：当天由策略生成的操作与冻结会被清空，准备状态也会取消，之后可以照常手动操作。</li>' +
                        '<li>托管只替你操作，不会让系统替你出钱或改变任何结算规则：仍然承担同样的输赢、手续费与撮合结果。单人想完整看“系统自己跑”，可以同时开启模拟陪练与“托管我自己”，再用房主立即收盘或用第二个标签页补一位真人触发自动收盘。</li>' +
                    '</ul>' +
                    '<h3>自动播放与加速倍速 · 仅房主</h3><ul>' +
                        '<li>房间顶部新增<strong>“自动播放”</strong>面板（仅房主可见）：点击“开启自动播放”后，如果“托管我自己”尚未开启，会先自动为你开启并代准备，再由房主页面按所选倍速连续收盘并进入下一交易日。单人调试不需要再手动点“房主立即收盘”；暂停只停止自动推进，不会关闭“托管我自己”。</li>' +
                        '<li><strong>倍速：</strong>可点预设 1× / 2× / 4× / 8× / 16×，也可在“自定义”输入 1–20 之间的任意倍数；1× 基准约 5 秒/交易日，20× 约 0.25 秒/交易日（实际节奏还受本机渲染与网络影响）。倍速会保存在当前浏览器；自动播放开关不跨刷新保留，刷新或重新进房后默认暂停，需要时再点开启。</li>' +
                        '<li><strong>真人门槛不变：</strong>自动播放只会由房主页面定时替你点“房主立即收盘”，不会替其他未准备真人跳过决策。只要有其他真人未准备，面板会显示“等待其他真人准备”并暂停推进；当至少 2 位真人全员准备时，仍由既有规则自动收盘。暂时切走标签页或打开规则弹层时自动推进也会等待，回到房间后继续。</li>' +
                    '</ul>' +
                    '<h3>收盘顺序与每日限制</h3>' +
                    '<div class="rule-table">' +
                        '<strong>顺序</strong><span>生成新收盘价 → 玩家盘限价撮合 → 系统盘今日单成交 → 多空擂台结算 → 更新历史、快讯并进入下一日</span>' +
                        '<strong>每日上限</strong><span>擂台 1 张 · 玩家盘限价单 1 张 · 系统盘今日单 1 张；三类资金/股份分别冻结，可同时使用，但同一笔钱或同一股不能重复冻结</span>' +
                        '<strong>准备</strong><span>点准备后锁定今日操作；取消准备即可修改。开启“托管我自己”会由策略直接代你准备，关闭托管后恢复手动准备。全员真人准备触发系统自动收盘后，今日操作全部结算并清空。</span>' +
                        '<strong>长期</strong><span>交易日持续累计，没有赛季收官与自动重置；只有房主可以“重开演示”，清空本房间持仓与历史并回到第 1 日。</span>' +
                    '</div>' +
                    '<h3>贡献值与 Demo 边界</h3>' +
                    '<ul>' +
                        '<li>每个座位（包括模拟陪练）的 10,000 期初贡献值只存在于本机服务器的房间内存；<strong>不是你的模组真实余额，也不是正式服默认值</strong>，不会写入模组账户。</li>' +
                        '<li>正式接上模组贡献值时，至少要重新定价并设置每局/每日上限、真实余额校验与流水记录，防止系统盘和擂台被当成印钞机；当前 Demo 未实现这些。</li>' +
                        '<li>玩家盘是玩家之间转移与零和擂台，不创造贡献值；系统盘仍是系统对手方（PvE 30%）。房间重启、刷新页面或换浏览器可能丢失房间；本模式没有持久化数据库、跨服匹配与防多开。</li>' +
                    '</ul>' +
                    '<div class="modal-actions"><button class="btn btn-primary" type="button" data-action="close-modal">知道了</button></div>' +
                '</div>' +
            '</div>';
        const close = $('.modal-close', root);
        if (close) close.focus();
        announce('已打开玩法说明。');
    }

    function closeModal() {
        const root = $('#modal-root');
        if (root) root.innerHTML = '';
        const shell = $('.app-shell');
        if (shell) {
            shell.inert = false;
            shell.removeAttribute('aria-hidden');
        }
        if (state.modalTrigger && document.contains(state.modalTrigger)) {
            state.modalTrigger.focus({ preventScroll: true });
        }
        state.modalTrigger = null;
    }

    function modalOpen() {
        return !!$('#modal-root .modal-backdrop');
    }

    /* ---------- 事件 ---------- */

    function handleClick(event) {
        const target = event.target.closest ? event.target.closest('[data-action]') : null;
        if (!target) return;
        const action = target.dataset.action;
        if (action === 'close-modal') {
            if (target.classList.contains('modal-backdrop') && event.target !== target) return;
            closeModal();
            return;
        }
        if (action === 'rules') {
            openRules();
            return;
        }
        if (action === 'leave-room') {
            leaveRoom();
            return;
        }
        if (action === 'create-room') {
            createRoom();
            return;
        }
        if (action === 'join-room') {
            joinRoom();
            return;
        }
        if (action === 'refresh-rooms') {
            refreshLobbyRooms(true);
            return;
        }
        if (action === 'pick-room') {
            const code = String(target.dataset.code || '').toUpperCase();
            const codeInput = $('#join-code');
            if (codeInput) codeInput.value = code;
            const nameInput = $('#join-name');
            if (nameInput) nameInput.focus();
            setLobbyError('');
            announce('已填入房间号 ' + code + '，填好昵称后即可加入。');
            return;
        }
        if (!state.view) return;
        const ui = state.ui;
        if (action === 'toggle-simulated') {
            const enabled = target.dataset.enabled === '1';
            const message = enabled
                ? '补入模拟陪练会填满剩余空位；它们带“模拟”标记，按同一套规则参加擂台、玩家盘与系统盘。真人加入满座时会自动移除 1 位模拟陪练让座。确定补入？'
                : '移除全部模拟陪练后只剩真人席位；单人时仍可操作三类玩法，但自动收盘至少需要 2 位真人全部准备。确定移除？';
            if (window.confirm(message)) doAction({ action: 'simulate', enabled: enabled });
            return;
        }
        if (action === 'toggle-autopilot') {
            const enabled = target.dataset.enabled === '1';
            doAction({ action: 'autopilot', enabled: enabled });
            return;
        }
        if (action === 'toggle-autoplay') {
            if (state.autoplay.enabled) pauseAutoplay();
            else startAutoplay();
            return;
        }
        if (action === 'set-speed') {
            if (!state.view || !state.view.me.isHost) return;
            setAutoplaySpeed(target.dataset.speed, { announce: true });
            return;
        }
        if (action === 'pick-arena-side') {
            ui.arenaSide = target.dataset.side === 'down' ? 'down' : 'up';
            renderGame();
        } else if (action === 'submit-arena') {
            const stake = toInt(ui.arenaStake);
            if (!Number.isInteger(stake) || stake < 10) {
                toast('下注额必须是至少 10 的整数贡献值。', 'error');
                return;
            }
            doAction({ action: 'arena', side: ui.arenaSide, stake: stake });
        } else if (action === 'clear-arena') {
            doAction({ action: 'clear_arena' });
        } else if (action === 'pick-peer-side') {
            ui.peerSide = target.dataset.side === 'sell' ? 'sell' : 'buy';
            renderGame();
        } else if (action === 'submit-peer-order') {
            if (state.view.me.peerOrder) {
                toast('你已有一张玩家盘委托，先撤单再挂新单。', 'error');
                return;
            }
            const qty = toInt(ui.peerQty);
            const price = toInt(ui.peerPrice);
            if (!Number.isInteger(qty) || qty < 1) {
                toast('玩家盘数量必须是至少 1 的整数股。', 'error');
                return;
            }
            if (!Number.isInteger(price) || price < 1) {
                toast('玩家盘限价必须是至少 1 的整数贡献值。', 'error');
                return;
            }
            doAction({ action: 'peer_order', side: ui.peerSide, ticker: ui.peerTicker, qty: qty, price: price });
        } else if (action === 'clear-peer-order') {
            doAction({ action: 'clear_peer_order' });
        } else if (action === 'pick-system-side') {
            ui.sysSide = target.dataset.side === 'sell' ? 'sell' : 'buy';
            renderGame();
        } else if (action === 'submit-system-order') {
            if (state.view.me.systemOrder) {
                toast('你已有一张系统盘今日单，先撤单再提交新单。', 'error');
                return;
            }
            const qty = toInt(ui.sysQty);
            if (!Number.isInteger(qty) || qty < 1) {
                toast('系统盘数量必须是至少 1 的整数股。', 'error');
                return;
            }
            doAction({ action: 'system_order', side: ui.sysSide, ticker: ui.sysTicker, qty: qty });
        } else if (action === 'clear-system-order') {
            doAction({ action: 'clear_system_order' });
        } else if (action === 'ready') {
            const ready = target.dataset.ready === '1';
            doAction({ action: 'ready', ready: ready });
        } else if (action === 'force-close') {
            if (!window.confirm('立即收盘会按目前已经提交的操作直接结算（未准备玩家的操作也会生效），确定继续？')) return;
            doAction({ action: 'close' });
        } else if (action === 'reset-room') {
            if (!window.confirm('重开演示会清空本房间所有席位的持仓、擂台、玩家盘和收盘历史，并回到第 1 日；模拟陪练按当前设置保留或重新补入。确定继续？')) return;
            stopAutoplayClock();
            doAction({ action: 'reset' });
        }
    }

    function handleInput(event) {
        const target = event.target;
        if (!target || !target.id) return;
        const ui = state.ui;
        if (target.id === 'arena-stake') {
            ui.arenaStake = target.value;
        } else if (target.id === 'peer-qty') {
            ui.peerQty = target.value;
            updateDraftHints();
        } else if (target.id === 'peer-price') {
            ui.peerPrice = target.value;
            updateDraftHints();
        } else if (target.id === 'peer-ticker') {
            ui.peerTicker = target.value;
            if (state.view && state.view.stocks[ui.peerTicker]) {
                ui.peerPrice = String(state.view.stocks[ui.peerTicker].price);
                const priceInput = $('#peer-price');
                if (priceInput) priceInput.value = ui.peerPrice;
            }
            updateDraftHints();
        } else if (target.id === 'sys-qty') {
            ui.sysQty = target.value;
            updateDraftHints();
        } else if (target.id === 'sys-ticker') {
            ui.sysTicker = target.value;
            updateDraftHints();
        } else if (target.id === 'autoplay-speed') {
            handleAutoplaySpeedInput(target);
        }
    }

    function handleChange(event) {
        const target = event.target;
        if (target && target.id === 'autoplay-speed') {
            commitAutoplaySpeedInput(target);
            return;
        }
        handleInput(event);
    }

    function modalFocusable() {
        const modal = $('#modal-root .modal');
        if (!modal) return [];
        const nodes = modal.querySelectorAll('button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])');
        return Array.prototype.slice.call(nodes).filter(function (node) {
            return !!(node.getClientRects().length);
        });
    }

    function handleKeydown(event) {
        if (!modalOpen()) return;
        if (event.key === 'Escape') {
            event.preventDefault();
            closeModal();
            return;
        }
        if (event.key === 'Tab') {
            const modal = $('#modal-root .modal');
            const focusable = modalFocusable();
            if (!modal || !focusable.length) {
                event.preventDefault();
                return;
            }
            const first = focusable[0];
            const last = focusable[focusable.length - 1];
            const active = document.activeElement;
            if (event.shiftKey) {
                if (active === first || !modal.contains(active)) {
                    event.preventDefault();
                    last.focus();
                }
            } else if (active === last || !modal.contains(active)) {
                event.preventDefault();
                first.focus();
            }
        }
    }

    function boot() {
        document.addEventListener('click', handleClick);
        document.addEventListener('input', handleInput);
        document.addEventListener('change', handleChange);
        document.addEventListener('keydown', handleKeydown);

        state.creds = loadCreds();
        if (state.creds) {
            renderTopbar();
            /* 先保持大厅空白以免闪烁：连上后直接进房；失败则回大厅并显示原因 */
            const lobby = $('#lobby-screen');
            if (lobby) lobby.innerHTML = '<div class="empty">正在连接本地房间…</div>';
            refresh().then(function () {
                if (!state.view && state.creds) {
                    /* 首次刷新命中相同签名不会渲染（正常不会发生）；兜底进入大厅 */
                    refresh();
                }
            });
        } else {
            showLobby('');
        }
        state.pollTimer = window.setInterval(function () {
            if (document.hidden) return;
            if (state.creds && state.view) refresh();
            else if (!state.creds && $('#room-list') && Date.now() - state.lastLobbyPoll >= 4000) refreshLobbyRooms(false);
        }, POLL_MS);
        document.addEventListener('visibilitychange', function () {
            if (document.hidden) return;
            if (state.creds && state.view) refresh();
            else if (!state.creds && $('#room-list')) refreshLobbyRooms(false);
        });
        if (window.matchMedia) {
            const narrow = window.matchMedia('(max-width: 720px)');
            const onViewportChange = function () {
                if (state.view) renderGame();
            };
            if (narrow.addEventListener) narrow.addEventListener('change', onViewportChange);
            else if (narrow.addListener) narrow.addListener(onViewportChange);
        }
    }

    boot();
})();
