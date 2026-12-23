'use strict';
(() => {
    const {activity,market} = window.economyReport;
    const select = s => document.querySelector(s);
    const format = n => n.toLocaleString('zh-CN');
    const signed = n => n === 0 ? '0' : (n > 0 ? '+' : '−') + format(Math.abs(n));
    const profiles = activity.profiles;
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
