// The simulation clock moves only on request. Render from the engine after each action.
'use strict';
let e = window.CompanyEngine.create({projects:true});
(() => {
    const $ = id => document.getElementById(id);
    const set = (id, value) => { $(id).textContent = value; };
    const fmt = n => n.toLocaleString('zh-CN', {maximumFractionDigits: 2});
    const signed = n => (n > 0 ? '+' : '') + fmt(n);
    const tint = n => n > 0 ? 'up' : n < 0 ? 'down' : 'flat';
    const company = id => e.companies.find(c => c.id === id);
    const icon = c => {
        const file = c.project && !e.companies.some(f => !f.project && f.icon === c.icon)
            ? company(c.first).icon : c.icon;
        return 'assets/company-icons/' + file + '.png';
    };
    const time = hour => `周${'一二三四五六日'[Math.floor(hour / 24) % 7]} ${String(hour % 24).padStart(2, '0')}:00`;
    const opening = c => c.history.length <= 24 ? c.opening : c.history.at(-25);
    const change = c => (c.price / opening(c) - 1) * 100;
    const percent = c => `${change(c) > 0 ? '+' : ''}${change(c).toFixed(1)}%`;
    const current = () => company(selected);
    const pos = c => e.position(player, c.id);
    let player = 0, selected = e.companies[0].id, held = false, buy = true, range = 24;
    let rows = new Map(), chart;
    const status = {ready:'业绩达标',waiting:'待施工',preview:'已预告',active:'交易中',retiring:'只卖不买',cooldown:'冷却中'};
    const date = hour => `第 ${Math.floor(hour/168)+1} 周 · ${time(hour)}`;
    const duration = hours => (hours>=24 ? Math.floor(hours/24)+' 天' : '') +
        (hours%24 ? (hours>=24 ? ' ' : '')+hours%24+' 小时' : '');
    const sourceNames = row => company(row.first).name+' × '+company(row.second).name;
    const retiring = c => c.project && c.closesAt !== null;
    function element(tag, title, className) {
        const el=document.createElement(tag);
        el.textContent=title;
        if (className) el.className=className;
        return el;
    }

    function selectCompany(id) {
        if (!company(id)) return;
        if ($('projectBook').open) $('projectBook').close();
        selected = id;
        if (!pos(current()).shares) held = false;
        buy = !retiring(current());
        $('quantity').value = '1';
        paint();
        if (matchMedia('(max-width: 760px)').matches) $('name').scrollIntoView({block:'start'});
    }

    function notify(result, actor = '') {
        const node = $('receipt');
        node.className = result.ok ? 'success' : 'error';
        node.textContent = (actor ? actor + ' · ' : '') + result.message;
    }

    function initialize() {
        for (const select of [$('player'), $('worker'), $('projectWorker')]) {
            select.replaceChildren(...e.players.map((p, i) => new Option(p.name, i)));
        }
        rows = new Map();
        $('list').replaceChildren();
        $('filterProject').value='all';
        paint();
    }

    function syncRows() {
        for (const [id,node] of rows) {
            if (company(id)) continue;
            node.remove();
            rows.delete(id);
        }
        if (!current()) {
            selected=e.companies[0].id;
            buy=true;
            $('quantity').value='1';
        }
        for (const c of e.companies) {
            if (rows.has(c.id)) continue;
            const button = document.createElement('button');
            button.className = 'row stock';
            button.dataset.company = c.id;
            button.innerHTML = `<span class="company"><img alt=""><span><strong></strong><small></small></span></span>
                <b></b><span class="delta"></span>`;
            button.querySelector('img').src = icon(c);
            button.querySelector('strong').textContent = c.name;
            button.onclick = () => selectCompany(c.id);
            rows.set(c.id, button);
            $('list').append(button);
        }
    }

    function overview() {
        const p = e.players[player];
        const owned = e.companies.filter(c => pos(c).shares > 0);
        if (held && !owned.length) held = false;
        if (held && !owned.includes(current())) selected = owned[0].id;
        $('held').setAttribute('aria-pressed', held);
        set('held', held ? '全部公司' : '只看持仓');
        set('count', held ? owned.length : e.companies.length);
        let total = 0, profit = 0;
        for (const c of e.companies) {
            const h = pos(c);
            total += h.shares * c.price;
            profit += h.shares * c.price - h.cost;
            const row = rows.get(c.id);
            row.hidden = held && !h.shares;
            row.setAttribute('aria-pressed', selected === c.id);
            row.classList.toggle('temporary',c.project);
            row.classList.toggle('retiring',retiring(c));
            row.querySelector('small').textContent = (retiring(c)?'仅卖 · ':c.project?'项目 · ':'') +
                c.sector + (h.shares ? ` · ${h.shares} 股` : '');
            row.querySelector('b').textContent = c.price;
            const delta = row.querySelector('.delta');
            delta.className = 'delta ' + tint(change(c));
            delta.textContent = percent(c);
        }
        set('accountName', p.name);
        set('cash', fmt(p.cash));
        set('value', fmt(total) + ' / 600');
        set('profit', signed(profit));
        $('profit').className = tint(profit);
        set('remaining', fmt(pos(current()).remaining) + ' / 300');
        set('earned', fmt(p.dividends));
    }

    function clock() {
        const next = 168 - e.hour % 168;
        set('now', date(e.hour));
        set('countdown', `距分红 ${Math.floor(next / 24)} 天 ${next % 24} 小时`);
    }

    function advance(hours) {
        const start=e.projectEvents.length;
        const result=e.advance(hours);
        const changes=e.projectEvents.slice(start);
        if ($('projectBook').open) $('projectBook').close();
        const opened=changes.find(event=>event.type==='open' && company(event.id));
        if (opened && !held && !current()?.project) selectCompany(opened.id);
        else paint();
        const summary=changes.map(event=>projectMessage(event, player));
        notify({...result,message:[result.message,...summary].join('。')});
    }

    function projectMessage(event, actor) {
        if (event.type==='close') {
            const h=event.receipts.find(item=>item.player===actor);
            return h ? `${event.name} 清算 ${h.shares} 股，毛额 ${h.gross}，手续费 ${h.fee}，${e.players[actor].name} 到账 ${h.total} 点`
                : event.name+' 已退市';
        }
        if (event.type==='preview') return event.name+' 已预告，'+date(event.opensAt)+' 开盘';
        if (event.type==='open') return event.name+' 已上市，首价 '+event.fair+' 点';
        return event.name+' 已停买，'+date(event.closesAt)+' 清算';
    }

    function projectBar() {
        const live=e.companies.filter(c=>c.project);
        const scheduled=live.concat(e.preview?[e.preview]:[]);
        set('occupied',scheduled.length+' / 2');
        const last=e.projectEvents.findLast(event=>event.type==='preview');
        const nextReview = e.hour + 24 - e.hour%24;
        set('review',duration(nextReview-e.hour)+'后评审');
        const nextPreview=Math.max(nextReview,(last?.hour??-168)+168);
        const ready=e.candidates().filter(c=>c.status==='ready').length;
        const tip=scheduled.length===2?'当前席位已满，需等待项目清算。'
            : `有 ${ready} 个组合业绩达标，最早在${date(nextPreview)} 评选。`;
        set('reviewHint',tip+' 优先选未上市或最早退市的组合，再比较近 7 天项目分数。');
        const cards=scheduled.map(c=>{
            const pending=c===e.preview, closing=retiring(c);
            const label=pending?'预告':closing?'仅卖':'在市';
            const note=pending?duration(c.opensAt-e.hour)+'后开盘':closing?duration(c.closesAt-e.hour)+'后清算':c.price+' 点 / 股';
            const btn=element('button','',closing?'ending':pending?'coming':'');
            btn.append(element('span',label),element('strong',c.name),element('small',note));
            btn.title=sourceNames(c);
            btn.onclick=()=>pending?showDirectory('live'):selectCompany(c.id);
            return btn;
        });
        const next=$('nextProject');
        if (!cards.length) {
            const message=element('div','','empty-project');
            message.append(element('strong',ready?'等待评选':'两家合作，解锁新项目'),
                element('small',ready ? tip : '两家来源近 7 天各满 1,000 分，可获上市预告。'));
            cards.push(message);
        }
        $('seats').replaceChildren(...cards);
        if (e.preview) {
            next.textContent='推进至开盘';
            next.onclick=()=>advance(e.preview.opensAt-e.hour);
        } else if (!scheduled.length && !ready && !e.companies.some(c=>c.pending?.some(Boolean))) {
            next.textContent='选择项目施工';
            next.onclick=()=>showDirectory('waiting');
        } else {
            next.textContent='推进至次日';
            next.onclick=()=>advance(nextReview-e.hour);
        }
    }

    function showDirectory(filter) {
        $('projectWorker').value=$('worker').value;
        $('filterProject').value=filter;
        set('seedHint','“双边施工”给两家来源各提交 1,000 分，仍受本小时额度限制。提交后可推进至次日。');
        drawDirectory();
        $('candidateList').scrollTop=0;
        $('projectBook').showModal();
    }

    function seed(row) {
        const i=Number($('projectWorker').value);
        const result=[row.first,row.second].map(id=>company(id).name+' '+(
            e.work(i,id,1000).ok?'已提交，待结算':'本小时已满'));
        $('worker').value=String(i);
        set('seedHint',e.players[i].name+' · '+result.join('，'));
        paint();
        drawDirectory();
    }

    function drawDirectory() {
        const filter=$('filterProject').value;
        const list=e.candidates().filter(c=>filter==='all' || filter===c.status ||
            (filter==='live' && ['active','preview','retiring'].includes(c.status)));
        const holder=$('candidateList');
        const entries=list.map(c=>{
            const row=element('div','','candidate');
            const head=element('div','');
            head.append(element('strong',c.name),element('small',c.status==='cooldown'
                ?duration(c.closed+28*24-e.hour)+'后可选':status[c.status],c.status));
            row.append(head);
            for (const id of [c.first,c.second]) {
                const source=company(id), pending=source.pending.reduce((a,b)=>a+b,0);
                const btn=element('button','','source-link');
                const im=document.createElement('img');
                im.src=icon(source); im.alt='';
                const group=element('span','');
                group.append(element('strong',source.name),
                    element('small',fmt(source.week)+' 分'+(pending?' · 待结 '+fmt(pending):''),source.week>=1000?'up':''));
                btn.append(im,group);
                btn.onclick=()=>selectCompany(id);
                row.append(btn);
            }
            const live=e.companies.find(f=>f.project && f.key===c.key);
            const btn=element('button',live?'查看行情':c.status==='preview'?'推进至开盘':'双边施工','accent');
            btn.onclick=()=> live?selectCompany(live.id):c.status==='preview'?advance(e.preview.opensAt-e.hour):seed(c);
            row.append(btn);
            return row;
        });
        holder.replaceChildren(...(entries.length?entries:[element('p','当前没有符合条件的项目。')]));
        const log=e.projectEvents.slice().reverse().map(event=>element('li',date(event.hour)+' · '+projectMessage(event,player)));
        $('projectLog').replaceChildren(...(log.length?log:[element('li','暂无记录')]));
    }

    function plot(c) {
        const history = c.history.slice(-range - 1);
        const lower = Math.min(c.fair, ...history) - 1;
        const upper = Math.max(c.fair, ...history) + 1;
        const x = i => history.length === 1 ? 500 : i * 500 / (history.length - 1);
        const y = p => (upper - p) / (upper - lower) * 148;
        const color = history.at(-1) < history[0] ? 'var(--red)' : 'var(--jade)';
        const path = history.map((p,i) => i ? `H${x(i)}V${y(p)}` : `M${x(i)} ${y(p)}`).join('');
        const lastY = y(c.price);
        const middle = Math.round((upper + lower) / 2);
        $('plot').innerHTML = `
            <defs><linearGradient id="area" x1="0" y1="0" x2="0" y2="1">
                <stop stop-color="${color}" stop-opacity=".24"/><stop offset="100%" stop-color="${color}" stop-opacity=".015"/>
            </linearGradient></defs>
            <path d="M0 0H500M0 ${y(middle)}H500M0 148H500M125 0V148M250 0V148M375 0V148" stroke="var(--edge)" fill="none" stroke-dasharray="3 4"/>
            <path d="M0 ${y(c.fair)}H500" stroke="var(--gold)" stroke-dasharray="4 4" opacity=".68"/>
            <path d="${path}V148H${x(0)}Z" fill="url(#area)"/>
            <path d="${path}" fill="none" stroke="${color}" stroke-width="2" vector-effect="non-scaling-stroke"/>
            <rect x="496" y="${lastY-3.5}" width="7" height="7" fill="${color}"/>`;
        $('axis').innerHTML = [upper,middle,lower].map(n => `<span style="top:${y(n)/1.48}%">${n}</span>`).join('') +
            `<small>${history.length === 1 ? '开盘' : (history.length - 1) + ' 小时前'}</small><small>当前</small>`;
        set('hint', history.length === 1 ? '首笔报价已记录，推进 1 小时查看走势' : '');
        $('chart').setAttribute('aria-label', `${c.name}最近 ${history.length-1} 小时报价，最低 ${lower+1}，最高 ${upper-1}。用左右键查看各时点。`);
        chart = {history, index:history.length-1};
        hidePoint();
    }

    function showPoint(i) {
        const n = chart.history.length;
        chart.index = Math.max(0, Math.min(i, n-1));
        const at = chart.index;
        const fraction = n === 1 ? 1 : at / (n-1);
        $('cursor').style.left = 100*fraction + '%';
        $('tooltip').style.left = 100*Math.max(.25, Math.min(fraction,.75)) + '%';
        set('tooltip', time(e.hour - n + 1 + at) + ' · ' + chart.history[at] + ' 点');
        $('cursor').hidden = $('tooltip').hidden = false;
    }

    function hidePoint() { $('cursor').hidden = $('tooltip').hidden = true; }

    function detail(c) {
        const h = pos(c);
        $('logo').src = icon(c);
        set('name', c.name);
        set('business', c.sector + ' · ' + c.business);
        set('price', c.price);
        set('change', signed(c.price-opening(c)) + '  ' + percent(c));
        $('change').className = tint(change(c));
        set('reference', '基本价值 ' + c.fair);
        set('day', fmt(c.day));
        set('week', fmt(c.week));
        set('budgetLabel', c.project ? '项目状态' : '本周分红预算');
        set('eligibleLabel', c.project ? (retiring(c)?'距清算':'已上市') : '我的合格持股');
        set('workTitle', c.project ? '来源公司 · 近 7 天' : '模拟施工');
        $('project').hidden = c.project;
        $('sources').hidden = !c.project;
        if (c.project) {
            set('budget', retiring(c)?'仅卖出':'无分红');
            $('budget').title = '业绩取两家来源原始整分的几何平均数，向下取整';
            set('eligible', retiring(c)?duration(c.closesAt-e.hour):Math.floor((e.hour-c.listedAt)/24)+' 天');
            set('target', '点击前往施工');
            $('sources').replaceChildren(...[c.first,c.second].map(id=>{
                const f=company(id);
                const btn=element('button','',f.week>=1000?'up':'warning');
                btn.append(element('span',f.name),element('strong',fmt(f.week)+' 分 →'));
                btn.onclick=()=>selectCompany(id);
                return btn;
            }));
        } else {
            set('budget', fmt(c.budget) + ' / 12');
            const next = c.budget === 0 ? 1000 : (c.budget + 1) * 2000;
            $('budget').title = c.budget >= 12 ? '本周预算已达上限' :
                '本周累计满 ' + fmt(next) + ' 有效分，预算增至 ' + (c.budget + 1) + ' 点';
            set('eligible', h.eligible + ' 股');
            set('target', c.factor>1 ? '低产时段计价补至最多 1,000 分 / 小时' : c.name);
        }
        set('orderName', c.name);
        set('owned', `持有 ${h.shares} 股 · 可卖 ${h.available} 股`);
        plot(c);
        workHint();
    }

    function workHint() {
        const c = current();
        if (c.project) {
            set('workHint',retiring(c) ? date(c.closesAt)+' 自动清算，按全服持股反向卖出后分摊。' :
                `上市满 11 天后任一来源不足 1,000 分即停买，最晚${date(c.listedAt+39*24)} 停买。`);
            $('workHint').classList.toggle('warning',retiring(c));
            return;
        }
        $('workHint').classList.remove('warning');
        const sum = c.pending.reduce((a,b) => a+b,0);
        const cap = Math.min(1000 - c.pending[Number($('worker').value)], 2000 - sum);
        set('workHint', `本小时待结算 ${sum} 分 · 该玩家还可计 ${cap} 分 · 下小时生效`);
    }

    function maximum() {
        let low = 0, high = buy ? pos(current()).remaining : pos(current()).shares;
        while (low < high) {
            const mid = Math.ceil((low+high)/2);
            if (e.quote(player, selected, buy, mid).ok) low = mid;
            else high = mid-1;
        }
        return low;
    }

    function preview() {
        const n = $('quantity').valueAsNumber;
        const h = pos(current());
        const q = e.quote(player, selected, buy, n);
        const max = maximum();
        $('buy').disabled = retiring(current());
        const verb = buy ? '买入' : '卖出';
        set('capacity', '最多可' + verb + ' ' + max + ' 股');
        $('buy').setAttribute('aria-pressed', buy);
        $('sell').setAttribute('aria-pressed', !buy);
        $('minus').disabled = !(n > 1);
        $('plus').disabled = n >= max;
        for (const button of document.querySelectorAll('[data-qty]')) {
            button.disabled = button.dataset.qty === 'max' ? max === 0 : Number(button.dataset.qty) > max;
        }
        set('gross', q.ok ? fmt(q.gross) : '—');
        set('fee', q.ok ? fmt(q.fee) : '—');
        set('totalLabel', buy ? '合计支付' : '净得贡献值');
        set('total', q.ok ? fmt(q.total) : '—');
        set('after', q.ok ? fmt(e.players[player].cash + (buy ? -q.total : q.total)) : '—');
        let hint = buy ? '本小时买入的股份，下一小时可卖。' : '卖出收取 2% 手续费，四舍五入，至少 1 点。';
        if (!q.ok) hint = !buy && !h.shares ? '还没有这家公司的股票。' : q.message;
        if (retiring(current())) hint = '停买中，'+duration(current().closesAt-e.hour)+'后清算。'+hint;
        set('reason', hint);
        $('reason').className = q.ok ? '' : 'warning';
        $('trade').disabled = !q.ok;
        $('trade').classList.toggle('selling', !buy);
        set('trade', '确认' + verb + (q.ok ? ` ${n} 股` : ''));
    }

    function paint() {
        syncRows();
        clock();
        overview();
        if (retiring(current()) && buy) {
            buy=false;
            $('quantity').value='1';
        }
        projectBar();
        detail(current());
        preview();
        $('news').replaceChildren(...e.news.map(message => {
            const li = document.createElement('li');
            li.textContent = message;
            return li;
        }));
        $('news').scrollTop = 0;
    }

    $('player').onchange = () => {
        player = Number($('player').value);
        $('worker').value = String(player);
        $('quantity').value = 1;
        set('receipt', '');
        paint();
    };
    $('worker').onchange = workHint;
    $('held').onclick = () => {
        if (!held && !e.companies.some(c => pos(c).shares)) {
            notify({ok:false,message:'当前玩家暂无持仓，请先选择公司买入。'});
            return;
        }
        held = !held;
        paint();
    };
    $('list').onkeydown = event => {
        if (!['ArrowUp','ArrowDown'].includes(event.key)) return;
        event.preventDefault();
        const items = [...rows.values()].filter(b => !b.hidden);
        const i = items.indexOf(event.target);
        const next = items[(i + (event.key === 'ArrowDown' ? 1 : -1) + items.length) % items.length];
        next.focus();
        next.click();
    };
    $('chart').onpointermove = event => {
        const r = $('chart').getBoundingClientRect();
        showPoint(Math.round((event.clientX-r.left)/r.width * (chart.history.length-1)));
    };
    $('chart').onkeydown = event => {
        if (event.key === 'Escape') hidePoint();
        if (!['ArrowLeft','ArrowRight'].includes(event.key)) return;
        event.preventDefault();
        showPoint(chart.index + (event.key === 'ArrowLeft' ? -1 : 1));
    };
    $('chart').onpointerleave = $('chart').onblur = hidePoint;
    for (const button of document.querySelectorAll('[data-range]')) button.onclick = () => {
        range = Number(button.dataset.range);
        for (const b of document.querySelectorAll('[data-range]')) b.setAttribute('aria-pressed', b === button);
        plot(current());
    };
    for (const button of document.querySelectorAll('[data-hours]')) button.onclick = () => advance(Number(button.dataset.hours));
    $('directory').onclick=()=>showDirectory('all');
    $('advanceReview').onclick=()=>advance(24-e.hour%24);
    $('filterProject').onchange=()=>{drawDirectory();$('candidateList').scrollTop=0;};
    for (const button of document.querySelectorAll('[data-qty]')) button.onclick = () => {
        $('quantity').value = button.dataset.qty === 'max' ? maximum() : button.dataset.qty;
        preview();
    };
    for (const id of ['buy','sell']) $(id).onclick = () => {
        buy = id === 'buy';
        $('quantity').value = '1';
        preview();
    };
    for (const id of ['minus','plus']) $(id).onclick = () => {
        const n = $('quantity').valueAsNumber;
        $('quantity').value = Number.isSafeInteger(n) ? Math.max(1,n+(id==='plus'?1:-1)) : 1;
        preview();
    };
    $('quantity').oninput = preview;
    $('project').onsubmit = event => {
        event.preventDefault();
        const i = Number($('worker').value);
        const result = e.work(i,selected,$('points').valueAsNumber);
        workHint();
        notify(result,e.players[i].name);
    };
    $('order').onsubmit = event => {
        event.preventDefault();
        const result = e.trade(player, selected, buy, $('quantity').valueAsNumber);
        paint();
        notify(result,e.players[player].name);
    };
    $('help').onclick = () => $('rules').showModal();
    $('reset').onclick = () => $('confirmReset').showModal();
    for (const button of document.querySelectorAll('[data-close]')) button.onclick = () => button.closest('dialog').close();
    $('restart').onclick = () => {
        $('confirmReset').close();
        e = window.CompanyEngine.create({projects:true});
        player = 0;
        selected = e.companies[0].id;
        held = false;
        buy = true;
        $('quantity').value = '1';
        $('points').value = '100';
        document.querySelector('[data-range="24"]').click();
        initialize();
        notify({ok:true,message:'已重置所有玩家和公司。'});
    };
    initialize();
})();
