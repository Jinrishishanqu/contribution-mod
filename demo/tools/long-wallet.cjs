// Deterministic wallet replay. Each scenario receives identical accepted actions and random choices.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const Engine = require('../assets/company-engine.js');
const products = require('../../code/src/main/resources/contribution/cosmetics.json');
const [file,...modes] = process.argv.slice(2);
const cfg = JSON.parse(fs.readFileSync(file));
const hash = s => [...s].reduce((a,c)=>(Math.imul(a,31)+c.charCodeAt(0))|0,0);
const old = products.slice().sort((a,b)=>hash(a.key)-hash(b.key) || (a.key<b.key?-1:1));
const total = xs => xs.reduce((a,b)=>a+b,0);
const sum = (xs,f) => total(xs.map(f));
function random(...args) {
    let a = hash([cfg.seed,...args].join('|'));
    a = Math.imul(a^(a>>>16),0x7feb352d);
    a = Math.imul(a^(a>>>15),0x846ca68b);
    return ((a^(a>>>16))>>>0)/4294967296;
}
function rotation(pool) {
    const buckets = Map.groupBy(pool,p=>p.category);
    const groups = [...buckets.values()].map(items=>({items,weight:0,used:0}));
    const ring = pool.map(()=>{
        let best;
        for(const g of groups) {
            g.weight += g.items.length;
            if(!best || g.weight>best.weight) best=g;
        }
        best.weight-=pool.length;
        return best.items[best.used++];
    });
    function cost(i) {
        let n=0;
        for(let s=i-5;s<=i;s++){
            const prices = Array.from({length:6},(_,k)=>ring[(s+k+ring.length)%ring.length].price);
            n+=Number(Math.min(...prices)>70)+Number(Math.max(...prices)<210);
        }
        return n;
    }
    for(let i=0;i<ring.length;i++)for(let j=i+1;j<ring.length;j++){
        if(ring[i].category!==ring[j].category)continue;
        const before=cost(i)+cost(j);
        [ring[i],ring[j]]=[ring[j],ring[i]];
        if(cost(i)+cost(j)>=before)[ring[i],ring[j]]=[ring[j],ring[i]];
    }
    return ring;
}
const mixed=rotation(old);
const pages=mixed.map((_,i)=>Array.from({length:6},(_,s)=>mixed[(6*i+s)%mixed.length]));
if(mixed.length===149){
    assert.equal(sum(pages,page=>new Set(page.map(p=>p.category)).size),749);
    assert.equal(pages.filter(p=>p.every(x=>x.price<210)).length,8);
}
const percentile=(a,q)=>a.length?[...a].sort((x,y)=>x-y)[Math.floor((a.length-1)*q)]:null;

// The order mirrors TaskService. Matching a plan does not award anything by itself.
function dailyOptions(groups, day, mode) {
    const original=groups.map((g,s)=>g[(day+s)%g.length]);
    if(mode==='three')return original;
    if(mode==='half')return original.map(([id,k,n])=>[id,k,Math.ceil(n/2)]);
    const more=groups.map((g,s)=>g[(day+s+Math.floor(g.length/2))%g.length]);
    return original.concat(mode==='four'?[more[day%3]]:more);
}

function taskSession(groups, day, mode, visit, busy, random, stats) {
    const {actions,role,after,plan}=visit;
    const options=dailyOptions(groups,day,mode);
    const suitable=options.some(([,k,n])=>actions[k]>=n);
    stats.visits++;
    if(suitable)stats.matched++;
    else stats.unmatched++;
    if(busy){
        if(suitable)stats.blocked++;
        return;
    }
    // A short visit may already have ended by the planned check. Do not count an
    // impossible sign-up as a failed task, even when the day's work matched.
    if(visit.delay>=visit.minutes){
        stats.left++;
        return;
    }
    // Some visitors never open the board. The second page requires a separate action.
    const chance=mode==='quiet'?.30:mode==='keen'?.85:.62;
    if(random('daily')>=chance)return;
    stats.opened++;
    const visible=mode==='paged'&&random('page')>=.55?options.slice(0,3):options;
    // Estimate planned effort without knowing realized speed or when the player will leave.
    const forecast=Object.keys(plan);
    const choices=visible.filter(([,k,n])=>forecast.includes(k)&&plan[k]>=n*.65);
    choices.sort((a,b)=>plan[b[1]]/b[2]-plan[a[1]]/a[2]);
    if(!choices.length)return;
    const [id,key,n]=choices[0];
    stats.accepted++;
    if((after[key]||0)<n){
        stats.failed++;
        if(actions[key]>=n)stats.late++;
        return;
    }
    stats.done++;
    stats.roles[role]=(stats.roles[role]||0)+1;
    return id;
}

function replay(mode) {
    const game=Engine.create({projects:true,names:cfg.players.map((_,i)=>'P'+i)});
    const users=game.players;
    const detailed=cfg.seed===61001 && cfg.band==='mid' && mode==='base';
    const ledger=[], daily=[], auctions=[], flows={}, opens=new Set(), projectIds=new Set();
    let jobs=[],lots=[],next=0,issued=0,sunk=0,market=0,today=0,turnover=0,won=0,contested=0;
    const dailyStats={visits:0,matched:0,unmatched:0,blocked:0,left:0,opened:0,accepted:0,failed:0,late:0,done:0,roles:{}};
    let closed=0,fee=0,taken=0,completed=0,projSlots=0,elapsed=0;
    const order=mode==='old'?old:mixed;
    const jobKeys=cfg.goals.flat().filter(([id])=>['wiring','stone','wheat','trade','hopper','observer'].includes(id));
    const saving=mode==='save', eager=mode==='collect';
    const bidChance=saving?.18:eager?.85:.52;
    for(const [i,p] of users.entries()) {
        Object.assign(p,cfg.players[i],{cash:0,last:-2,streak:0,visits:0,minutes:0,owned:new Set(),
            income:0,paid:0,first:-1,first100:null,bids:0,wins:0,spentShop:0,stock:0,
            wish:products.filter(x=>random('wish',i,x.key)<(p.collector?.55:.27))
                .sort((x,y)=>random('like',i,x.key)-random('like',i,y.key))});
    }
    let initial=0, inherited=0;
    if(mode==='mature')for(const [i,p] of users.entries()) {
        p.cash=Math.floor(random('funds',i)*((i%7===0)?2200:200));
        initial+=p.cash;
        for(const x of p.wish.slice(0,i%7===0?16:3)){p.owned.add(x.key); inherited++;}
    }
    function log(i,type,delta,ref='',alreadyApplied=false) {
        const p=users[i];
        if(!alreadyApplied)p.cash+=delta;
        assert.ok(Number.isSafeInteger(p.cash)&&p.cash>=0,type);
        flows[type]=(flows[type]||0)+delta;
        if(['checkin','activity','daily','event'].includes(type)){issued+=delta;p.income+=delta;}
        if(['shop','fun','postFee','auctionWin'].includes(type)) {
            const cost=type==='auctionWin'?Number(ref.split(':')[0]):-delta;
            sunk+=cost;p.paid+=cost;
            if(type!=='postFee')p.spentShop+=cost;
        }
        if(type.startsWith('stock')){market+=delta;p.stock+=delta;}
        if(p.first>=0 && p.first100===null && p.cash>=100)p.first100=today-p.first+1;
        if(detailed)ledger.push([today+1,game.hour,i,type,delta,p.cash,ref]);
    }
    const balance=()=>sum(users,p=>p.cash);
    const escrow=()=>sum(lots,l=>l.bid)+sum(jobs,j=>j.reward);
    function verify(){
        assert.equal(balance()+escrow(),initial+issued-sunk+market,'wallet + escrow');
        for(const c of game.companies)
            assert.equal(sum(users,p=>p.holdings.get(c.id).shares),c.supply,'shares');
    }
    function settle() {
        for(const l of lots) {
            closed++;
            if(l.bid){
                const buyer=users[l.i];
                assert.ok(!buyer.owned.has(l.key));
                buyer.owned.add(l.key);buyer.wins++;
                won++;turnover+=l.bid;contested+=Number(l.people.size>=2);
                log(l.i,'auctionWin',0,l.bid+':'+l.key);
            }
            if(detailed)auctions.push([today+1,l.key,l.price,l.people.size,l.i,l.bid]);
        }
        lots=[];
    }
    function work(r) {
        const i=r.i,p=users[i];
        p.visits++;p.minutes+=r.minutes;
        if(p.first<0)p.first=today;
        if(r.minutes>=cfg.minimum/60){
            p.streak=p.last===today-1?p.streak+1:1;p.last=today;
            log(i,'checkin',cfg.cycle[(p.streak-1)%cfg.cycle.length]);
        }
        if(r.payout)log(i,'activity',r.payout);
        if(mode==='event' && today%28===26)log(i,'event',20);
        let job=jobs.find(j=>j.worker===i);
        if(!job) {
            job=jobs.find(j=>j.owner!==i && j.worker===null && r.actions[j.key] && random('take',today,i,j.id)<.68);
            if(job){job.worker=i;taken++;}
        }
        const dailyId=taskSession(cfg.goals,cfg.epoch+today,mode,r,!!job,
            k=>random(k,i,today),dailyStats);
        if(job){
            job.done+=r.actions[job.key]||0;
            if(job.done>=job.target){
                log(i,'commission',job.reward,job.id);
                jobs.splice(jobs.indexOf(job),1);
                completed++;
            }
        }else if(dailyId)log(i,'daily',5,dailyId);
        if(random('post',today,i)<.042 && jobs.filter(j=>j.owner===i).length<3){
            const [,key,target]=jobKeys[Math.floor(random('job',today,i)*jobKeys.length)];
            const reward=[5,11,20,35][Math.floor(random('reward',today,i)*4)];
            const cost=Math.ceil(reward/10);
            if(p.cash>=reward+cost){
                const id=++next;
                jobs.push({id,key,target,owner:i,worker:null,reward,done:0,end:game.hour+72});
                log(i,'post',-reward,id);log(i,'postFee',-cost,id);
            }
        }
    }
    function consume(i){
        const p=users[i], pick=(k)=>random(k,i,today);
        if(mode!=='noAuction' && !lots.some(l=>l.i===i) && pick('bid')<bidChance){
            const options=lots.filter(l=>!p.owned.has(l.key)&&p.wish.includes(l.item))
                .sort((a,b)=>p.wish.indexOf(a.item)-p.wish.indexOf(b.item));
            for(const l of options){
                const bid=l.bid?Math.ceil(l.bid*101/100):Math.ceil(l.price/2);
                if(bid>=l.price||bid>p.cash)continue;
                if(l.bid)log(l.i,'overbid',l.bid,l.key);
                log(i,'bid',-bid,l.key);p.bids++;
                l.people.add(i); l.i=i;l.bid=bid;break;
            }
        }
        if(pick('buy')<(saving?.035:eager?.35:p.collector?.24:.13)){
            const wanted=p.wish.filter(x=>!p.owned.has(x.key)&&!lots.some(l=>l.key===x.key&&l.i===i));
            const chosen=wanted.slice(0,4).find(x=>x.price<=p.cash);
            if(chosen){log(i,'shop',-chosen.price,chosen.key);p.owned.add(chosen.key);}
        }
        if(pick('fun')<(saving?.012:eager?.12:.046)){
            const price=cfg.fun[Math.floor(pick('toy')*cfg.fun.length)];
            if(p.cash>=price)log(i,'fun',-price);
        }
        if(mode==='noStock'||!p.invest||pick('invest')>.32)return;
        const positions=game.companies.filter(c=>game.position(i,c.id).available>0);
        const buy=!positions.length||pick('side')<.58;
        const pool=buy?game.companies:positions;
        const c=pool[Math.floor(pick('company')*pool.length)];
        const q=buy?(pick('lots')<.4?2:1):game.position(i,c.id).available;
        if(buy&&p.cash<70)return;
        const res=game.trade(i,c.id,buy,q);
        if(res.ok){
            fee+=res.fee;p.traded=(p.traded||0)+1;
            log(i,buy?'stockBuy':'stockSell',(buy?-1:1)*res.total,c.id+':'+q,true);
        }
    }
    for(today=0;today<cfg.days.length;today++){
        if(today%3===0 && mode!=='noAuction'){
            const idx=(cfg.epoch+today)/3*6;
            lots=Array.from({length:6},(_,k)=>({item:order[(idx+k)%order.length],i:-1,bid:0,people:new Set()}));
            for(const l of lots){l.key=l.item.key;l.price=l.item.price;}
        }
        const rows=cfg.days[today];
        for(let h=0;h<24;h++){
            for(const job of jobs.filter(j=>j.end===game.hour)){
                log(job.owner,'jobReturn',job.reward,job.id);
                jobs.splice(jobs.indexOf(job),1);
            }
            for(const r of rows){
                const batch=r.sessions[h-r.start];
                if(!batch)continue;
                for(const [id,units] of Object.entries(batch))game.workUnits(r.i,id,units);
                if(h===r.start){work(r);consume(r.i);}
            }
            const prev=(h===23)?users.map(p=>p.dividends):null;
            const step=game.advance(1);assert.ok(step.ok);
            if(h===23){
                for(const [i,p] of users.entries())if(p.dividends>prev[i])log(i,'stockDividend',p.dividends-prev[i],'',true);
                while(elapsed<game.projectEvents.length){
                    const e=game.projectEvents[elapsed++];
                    if(e.type==='open'){opens.add(e.id);projectIds.add(e.key);}
                    if(e.type==='close')for(const a of e.receipts){
                        log(a.player,'stockExit',a.total,e.id+':'+a.shares,true);
                        fee+=a.fee;
                    }
                }
                projSlots+=game.companies.filter(c=>c.project).length;
            }
        }
        if(today%3===2)settle();
        verify();
        daily.push([today+1,rows.length,issued,sunk,market,balance(),escrow(),won,turnover,closed,contested,
            flows.checkin||0,flows.activity||0,flows.daily||0,flows.shop||0,flows.fun||0]);
    }
    const value=p=>sum(game.companies,c=>p.holdings.get(c.id).shares*c.price);
    const active=users.filter(p=>p.visits);
    const write=(name,head,rows)=>fs.writeFileSync(path.join(path.dirname(file),name+'.csv'),
        head+'\n'+rows.map(row=>row.join(',')).join('\n')+'\n');
    if(detailed){
        write('ledger','day,hour,player,type,delta,cash,ref',ledger);
        write('daily','day,dau,issued,sinks,stockNet,cash,escrow,wins,turnover,lots,competitive,checkin,activity,daily,shop,fun',daily);
        write('auction','day,item,retail,bidders,winner,price',auctions);
        write('players','player,days,minutes,issued,spent,cash,owned,bids,wins,daysTo100,stockNet,markedValue',
            users.map((p,i)=>[i,p.visits,p.minutes,p.income,p.paid,p.cash,p.owned.size,p.bids,p.wins,p.first100,p.stock,value(p)]));
    }
    const cash=balance();
    assert.equal(dailyStats.visits,dailyStats.matched+dailyStats.unmatched);
    assert.equal(dailyStats.accepted,dailyStats.done+dailyStats.failed);
    assert.equal(dailyStats.done*5,flows.daily||0);
    return {mode,seed:cfg.seed,band:cfg.band,days:today,activity:cfg.activity,users:active.length,initial,inherited,
        observations:sum(active,p=>p.visits),issued,sunk,market,marked:sum(users,value),fee,cash,locked:escrow(),flows,
        cash50:percentile(active.map(p=>p.cash),.5),cash90:percentile(active.map(p=>p.cash),.9),
        top5:sum([...users].sort((a,b)=>b.cash-a.cash).slice(0,5),p=>p.cash)/Math.max(1,cash),
        owned:sum(users,p=>p.owned.size)-inherited,buyers:active.filter(p=>p.spentShop>0 && p.owned.size>(mode==='mature'?(users.indexOf(p)%7===0?16:3):0)).length,
        stockTrades:sum(users,p=>p.traded||0),winBuyers:users.filter(p=>p.wins).length,
        lowVisits:active.filter(p=>p.visits<=20&&p.first100===null).length,
        groupCash:sum(active.filter(p=>p.visits>100),p=>p.cash),
        groupDays:sum(active.filter(p=>p.visits>100),p=>p.visits),
        groupSize:active.filter(p=>p.visits>100).length,
        groupIncome:sum(active.filter(p=>p.visits>100),p=>p.income),
        occasional:active.filter(p=>p.visits<=20).length,under100:active.filter(p=>p.first100===null).length,
        investors:users.filter(p=>p.traded).length,projectOpen:opens.size,projectKinds:projectIds.size,
        slots:projSlots/(2*today),orders:next,taken,completed,taskBlocked:dailyStats.blocked,unmatched:dailyStats.unmatched,dailyStats,closed,won,turnover,contested,
        winTop5:sum([...users].sort((a,b)=>b.wins-a.wins).slice(0,5),p=>p.wins)/Math.max(1,won),
        checkpoints:daily.filter(r=>[28,91,182,364,546,728].includes(r[0]))};
}
process.stdout.write(JSON.stringify(modes.map(replay)));
