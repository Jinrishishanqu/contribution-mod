'use strict';
(() => {
    const {activity,market} = window.economyReport;
    const select = s => document.querySelector(s);
    const format = n => n.toLocaleString('zh-CN');
    const signed = n => n === 0 ? '0' : (n > 0 ? '+' : '−') + format(Math.abs(n));
    const profiles = activity.profiles;
    const cases = activity.scenarios.serverMean;
    const labels = {shop:'仅商店', daily:'加系统任务', jobs:'再加玩家委托', replace:'半价起拍 · 替代直购',
        extra:'半价起拍 · 额外收藏', floor65:'65% 起拍 · 替代直购', stocks:'半价替代 + 股票周转'};
    const money = n => (n || 0).toLocaleString('zh-CN', {minimumFractionDigits:2,maximumFractionDigits:2});
    const spent = p => p.shop + (p.won || 0);
    const wallet = select('#wallet tbody');
    wallet.innerHTML = Object.entries(labels).map(([key, label]) => {
        const p = cases[key];
        const values = [p.daily,p.fee,p.shop,p.won,p.fun,spent(p),p.unlocks,p.cash];
        return '<tr><td><button data-scenario="'+key+'">'+label+'</button></td>'+
            values.map(v => '<td>'+money(v)+'</td>').join('')+'</tr>';
    }).join('');
    const buttons = document.querySelectorAll('[data-scenario]');
    function scenario(key) {
        buttons.forEach(btn => {
            const active = btn.dataset.scenario === key;
            btn.setAttribute('aria-pressed',String(active));
            btn.closest('tr').classList.toggle('active',active);
        });
        const p = cases[key];
        const change = 100 * (spent(p) / spent(cases.jobs) - 1);
        const detail = p.lots ? '六件一期共 '+p.lots+' 席，平均成交 '+money(p.wins)+' 席。出价扣款 '+money(p.bid)+'，退款 '+money(p.refund)+'，成交 '+money(p.won)+'。'
            : '签到与行为共 '+money(p.base)+' 点，系统单增发 '+money(p.daily)+' 点。委托转移 '+money(p.transfer)+' 点，只有手续费从全服余额中扣除。';
        select('#scenario-result').innerHTML = '<strong>'+labels[key]+'</strong>　'+detail+' 与两类任务均开放、不开拍卖相比，外观消费'+
            (change === 0 ? '持平' : (change > 0 ? '增加 ' : '减少 ')+Math.abs(change).toFixed(1)+'%')+'。';
    }
    buttons.forEach(btn => btn.onclick = () => scenario(btn.dataset.scenario));
    scenario('replace');
    const notes = [
        '每小时的全额分用完后，仍可一直按折扣累积。持续敲钟、刷怪和批量生产，都可能超过参与建设的周收入。',
        '只加小时上限能压低高频放置和制作。刷怪仍算批量行为，没有达到这组的小时上限，收入几乎不受影响。',
        '再加每日上限，普通击杀和敌对击杀与敲钟共用交互额度。这里的日常玩法保持原收益。压力测试每周仍含 105 点签到。'
    ];
    const controls = document.querySelectorAll('[data-phase]');
    function compare(phase) {
        controls.forEach(el => el.setAttribute('aria-pressed', String(el.dataset.phase === phase)));
        select('#note').textContent = notes[phase];
        const rows = Object.entries(profiles[phase]);
        const max = Math.max(...rows.filter(([,p]) => p.hours < 24).map(([,p]) => p.total));
        for (const stress of [true,false]) {
            const target = select(stress ? '#stress' : '#ordinary');
            target.replaceChildren();
            for (const [role, p] of rows) {
                if ((p.hours === 24) !== stress) continue;
                const old = profiles[0][role].total;
                const width = 100 * p.total / (stress ? old : max);
                const line = document.createElement('div');
                line.className = 'measure';
                line.title = role + ' · 原有计分 ' + format(old) + ' 点 · 当前 ' + format(p.total) + ' 点';
                line.innerHTML = `<span>${role}</span><span class="track"><b class="${stress?'pressure':''}" style="width:${width}%"></b></span>
                    <span>${format(p.total)}</span><span class="${old === p.total?'delta':'minus'}">${old===p.total?'持平':signed(p.total-old)}</span>`;
                target.append(line);
            }
        }
    }
    controls.forEach(el => el.onclick = () => compare(el.dataset.phase));
    compare('2');
    const odds = {'施工':84,'采掘':65,'轻量':92};
    function price() {
        const key = select('#price').value;
        select('#afford tbody').innerHTML = Object.entries(activity.median).map(([role,p]) =>
            `<tr><td>${role}</td><td>${odds[role]}%</td><td>${format(p.signin)}</td><td>${format(p.paid)}</td><td>${p.afford[key]} 天</td></tr>`
        ).join('');
    }
    select('#price').onchange = price;
    price();
    const strategy = {none:'不交易',hold:'持有对应行业',chase:'追涨',builder:'开工买，收工卖'};
    select('#market tbody').innerHTML = Object.entries(market).map(([id,p]) =>
        `<tr><td>${strategy[id]}</td><td>${p.firstBuy?'第 '+p.firstBuy+' 天':'—'}</td>
        <td>${format(p.spent)}</td><td>${format(p.dividends)}</td>
        <td class="${p.gain>0?'plus':p.gain<0?'minus':''}">${signed(p.gain)}</td></tr>`
    ).join('');
    const hold = market.hold;
    select('#insight').textContent = `持有组首购皮肤的中位时间是第 ${hold.skinDay} 天。股票合计净收益相当于非股票收入的 ${(100*hold.gain/hold.income).toFixed(2)}%。${hold.players} 人中个人最低 ${signed(hold.worst)} 点，最高 ${signed(hold.best)} 点。`;
})();
