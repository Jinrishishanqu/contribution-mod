// Plain JS so the exact same engine drives the offline desktop demo and the Node tests.
(function (root) {
  'use strict';
  const companies = [
    ['sky','天际建筑','brick','土建园林','建筑施工、园林布置与装饰',32],
    ['deep','深岩矿业','iron_ingot','采矿冶金','掘进与一般采矿的基础工作量',30],
    ['rare','远古资源','netherite_scrap','采矿冶金','矿物采集与真实掘进配对产生的勘探奖励',38],
    ['fire','烈焰能源','blaze_powder','能源化工','燃料与化工生产',33],
    ['mill','精工制造','iron_pickaxe','加工制造','加工、锻造与工具制造',34],
    ['red','红石智造','redstone','科技魔法','红石元件、设备调试与附魔',36],
    ['farm','麦浪农业','wheat','农林牧渔','农林采集、繁育与钓鱼',28],
    ['camp','远征补给','golden_apple','军工食药','武器、食物与药品',31],
    ['rail','星轨物流','minecart','流通服务','交通出行与交易',35],
    ['book','典藏书社','book','文教民生','教育、文化与生活互动',29],
  ];
  const fail = message => ({ok:false,message,gross:0,fee:0,total:0});
  const ok = message => ({ok:true,message});
  const premium = count => Math.min(8, Math.floor(count / 4));
  // Integral of each successive marginal quote. Reversing a trade retraces the same steps.
  function curve(count) {
    const steps = premium(count);
    return steps * (count - 2 * (steps + 1));
  }
  function gross(fair, count, buy, qty) {
    return fair * qty + (buy ? curve(count + qty) - curve(count) : curve(count) - curve(count - qty));
  }
  function value(base, day, week) {
    // Two saturating windows. Expiring work alone can never raise the value.
    return base + Math.floor(7*day/(day+7000)) + Math.floor(9*week/(week+18000));
  }

  const sellFee = amount => Math.max(1,Math.floor((amount+25)/50));
  const geometric = (left,right) => Math.floor(Math.sqrt(left*right));
  const emptyHolding = () => ({shares:0,cost:0,eligible:0,bought:-1,sold:-1,locked:0});
  function create(options={}) {
    const names = options.names ?? ['阿青','小麦','北辰'];
    const firms = companies.map(([id,name,icon,sector,business,base])=>({
      id,name,icon,sector,business,base,fair:base,price:base,supply:0,day:0,week:0,
      project:false,factor:id==='mill'?8:id==='camp'?3:1,opening:base,
      priceDayUnits:0,priceWeekUnits:0,
      earned:0,budget:0,history:[base],work:new Array(168).fill(0),pending:new Array(names.length).fill(0)
    }));
    const permanent = new Map(firms.map(c=>[c.id,c]));
    const projects = options.projects === true;
    const catalog = projects ? options.catalog ?? (typeof module==='object'
      ? require('./project-catalog.js') : root.ProjectCatalog) : [];
    const projectEvents=[], closedAt=new Map();
    let preview=null, lastNotice=-Infinity;
    const players = names.map(name=>({
      name,cash:500,dividends:0,spent:[],
      holdings:new Map(firms.map(c=>[c.id,emptyHolding()]))
    }));
    const news = ['公司开市。完成施工后推进一小时，查看业绩如何影响报价。'];
    let hour = 0;
    const announce = message => {
      news.unshift(`第 ${hour} 小时 · ${message}`);
      if (news.length>24) news.pop();
    };
    const firm = id=>firms.find(c=>c.id===id);
    const player = i=>Number.isInteger(i) ? players[i] : undefined;
    const remaining = p=>300-p.spent.reduce((total,purchase)=>total+purchase.amount,0);
    function position(i,id) {
      const p=player(i), h=p?.holdings.get(id);
      if (!h) return null;
      return {...h,remaining:remaining(p),available:h.shares-(h.bought===hour?h.locked:0)};
    }
    function quote(i,id,buy,q) {
      const p=player(i), c=firm(id), h=p?.holdings.get(id);
      if (!p||!c||typeof buy!=='boolean'||!Number.isInteger(q)||q<1||q>10000) return fail('请选择有效公司、玩家和正整数股数');
      if (buy && c.project && c.closesAt!==null) return fail('项目已进入退市倒计时，只能卖出');
      if ((buy?h.bought:h.sold)===hour) return fail('每小时每家公司只能各买、卖一次');
      if (!buy && q>position(i,id).available) return fail('可卖股数不足，本小时新购下小时可卖');
      const amount=gross(c.fair,c.supply,buy,q);
      const fee=buy?0:sellFee(amount);
      const total=amount-fee;
      if (buy) {
        const projected=c.fair+premium(c.supply+q);
        let all=0, sector=0;
        for (const f of firms) {
          const market=f===c ? (h.shares+q)*projected : p.holdings.get(f.id).shares*f.price;
          all+=market;
          if (f.sector===c.sector) sector+=market;
        }
        if (amount>p.cash) return fail('可用贡献值不足');
        if (amount>remaining(p)) return fail('过去 24 小时买入额上限为 300 点');
        if (all>600) return fail('买入后总持仓市值超过 600 点');
        if (sector>200) return fail('买入后同行业持仓市值超过 200 点');
      }
      return {...ok(`${buy?'买入':'卖出'} ${c.name} ${q} 股，${buy?'支付':'到账'} ${total} 点`),gross:amount,fee,total};
    }
    function trade(i,id,buy,q) {
      const receipt=quote(i,id,buy,q);
      if (!receipt.ok) return receipt;
      const c=firm(id),p=player(i),h=p.holdings.get(id);
      if (buy) {
        h.bought=hour;
        h.locked=q;
        h.cost+=receipt.total;
        p.spent.push({hour,amount:receipt.total});
      } else {
        h.sold=hour;
        h.cost-=Math.floor(h.cost*q/h.shares);
        h.eligible=Math.max(0,h.eligible-q);
      }
      const delta=buy?q:-q;
      p.cash+=buy?-receipt.total:receipt.total;
      h.shares+=delta;
      c.supply+=delta;
      c.price=c.fair+premium(c.supply);
      c.history[c.history.length-1]=c.price;
      announce(`${p.name}${receipt.message}，现价 ${c.price}`);
      return receipt;
    }
    function work(i,id,points) {
      const c=firm(id);
      if (!player(i)||!c||!Number.isSafeInteger(points)||points<1) return fail('施工需要正整数有效分');
      return workUnits(i,id,Math.min(1000,points)*20);
    }
    function workUnits(i,id,units) {
      const c=firm(id);
      if (!player(i)||!c||!Number.isSafeInteger(units)||units<1) return fail('有效分单位错误');
      if (c.project) return fail('项目不能直接施工，请选择任一来源公司');
      const grant=Math.min(units,20000-Math.round(c.pending[i]*20),40000-c.pending.reduce((a,b)=>a+Math.round(b*20),0))/20;
      if (!grant) return fail('本小时的公司有效分已达到上限');
      c.pending[i]=Math.round((c.pending[i]+grant)*20)/20;
      return ok(`${c.name} 已记入 ${grant} 分，下小时计入业绩`);
    }
    // Adjust each hourly bucket independently. The stored work series stays unmodified.
    function pricingUnits(units,factor) {
      return Math.min(units*factor,Math.max(units,20000));
    }
    function settle(c) {
      const units=c.pending.reduce((a,b)=>a+Math.round(b*20),0);
      const points=units/20;
      c.pending.fill(0);
      const slot=(hour-1)%168;
      c.dayUnits=(c.dayUnits||0)+units-c.work[(slot+144)%168];
      c.weekUnits=(c.weekUnits||0)+units-c.work[slot];
      const weighted=pricingUnits(units,c.factor);
      c.priceDayUnits+=weighted-pricingUnits(c.work[(slot+144)%168],c.factor);
      c.priceWeekUnits+=weighted-pricingUnits(c.work[slot],c.factor);
      c.day=Math.floor(c.dayUnits/20);
      c.week=Math.floor(c.weekUnits/20);
      c.work[slot]=units;
      c.earned+=units;
      c.budget=c.earned<20000 ? 0 : Math.min(12,Math.max(1,Math.floor(c.earned/40000)));
      const previous=c.fair;
      c.fair=value(c.base,Math.floor(c.priceDayUnits/20),Math.floor(c.priceWeekUnits/20));
      c.price=c.fair+premium(c.supply);
      if (points||previous!==c.fair) announce(`${c.name} 本小时 ${points} 分，近 24 小时 ${c.day} 分，基本价值 ${previous} → ${c.fair}`);
      c.history.push(c.price);
      if (c.history.length>169) c.history.shift();
      if (hour%168===0) {
        const shares=players.reduce((n,p)=>n+p.holdings.get(c.id).eligible,0);
        let paid=0;
        for (const p of players) {
          const h=p.holdings.get(c.id);
          const dividend=shares?Math.min(h.eligible,Math.floor(c.budget*h.eligible/shares)):0;
          p.dividends+=dividend;
          p.cash+=dividend;
          paid+=dividend;
          h.eligible=h.shares;
        }
        if (c.budget||paid) announce(`${c.name} 周报 · ${Math.floor(c.earned/20)} 分，分红预算 ${c.budget}，实发 ${paid} 点`);
        c.earned=0;
        c.budget=0;
      }
    }
    function projectEvent(c,type,details={}) {
      const {id,key,name,first,second}=c;
      projectEvents.push({hour,type,id,key,name,first,second,...details});
    }
    // Both sources must be settled before sampling. Multipliers never affect project scores.
    function priceProject(c) {
      const a=permanent.get(c.first), b=permanent.get(c.second);
      c.day=geometric(a.day,b.day);
      c.week=geometric(a.week,b.week);
      c.fair=value(c.base,c.day,c.week);
      c.price=c.fair+premium(c.supply);
      c.history.push(c.price);
      if (c.history.length>169) c.history.shift();
    }
    function openProject() {
      const a=permanent.get(preview.first), b=permanent.get(preview.second);
      const c={...preview,project:true,base:32,sector:a.sector,listedAt:hour,closesAt:null,
        business:`${a.name} × ${b.name}`,history:[],supply:0,budget:0};
      priceProject(c);
      c.opening=c.price;
      for(const p of players) p.holdings.set(c.id,emptyHolding());
      firms.push(c);
      preview=null;
      projectEvent(c,'open',{fair:c.fair,day:c.day,week:c.week});
      announce(`${c.name} 上市 · ${c.business}，首价 ${c.price} 点，项目不分红`);
    }
    function closeProject(c) {
      // Reverse the whole supply once, then floor each allocation independently.
      const pool=gross(c.fair,c.supply,false,c.supply);
      let fee=0, total=0;
      const receipts=[];
      players.forEach((p,player)=>{
        const {shares}=p.holdings.get(c.id);
        p.holdings.delete(c.id);
        if(!shares) return;
        const amount=Math.floor(pool*shares/c.supply);
        const charge=sellFee(amount), paid=amount-charge;
        p.cash+=paid;
        fee+=charge;
        total+=paid;
        receipts.push({player,shares,gross:amount,fee:charge,total:paid});
      });
      projectEvent(c,'close',{supply:c.supply,fair:c.fair,gross:pool,fee,total,receipts});
      firms.splice(firms.indexOf(c),1);
      closedAt.set(c.key,hour);
      announce(`${c.name} 退市 · 清算 ${c.supply} 股，扣费后共到账 ${total} 点`);
    }
    function candidates() {
      return catalog.map(row=>{
        const a=permanent.get(row.first), b=permanent.get(row.second);
        const closed=closedAt.get(row.key) ?? null;
        const live=firms.find(c=>c.project && c.key===row.key);
        const status=live ? live.closesAt===null?'active':'retiring'
          : preview?.key===row.key?'preview'
          : closed!==null && hour-closed<28*24?'cooldown'
          : a.week<1000 || b.week<1000?'waiting':'ready';
        return {...row,status,closed,week:geometric(a.week,b.week),day:geometric(a.day,b.day)};
      });
    }
    function dailyProjects() {
      for (const c of firms.slice(permanent.size)) {
        if (c.closesAt===hour) closeProject(c);
      }
      if (preview?.opensAt===hour) openProject();
      for (const c of firms.slice(permanent.size)) {
        if (c.closesAt!==null || hour-c.listedAt<11*24) continue;
        const expired=hour-c.listedAt>=39*24;
        if (!expired && permanent.get(c.first).week>=1000 && permanent.get(c.second).week>=1000) continue;
        c.closesAt=hour+72;
        projectEvent(c,'retire',{closesAt:c.closesAt});
        announce(`${c.name} ${expired?'已满 39 天':'来源业绩不足'}，只可卖出，72 小时后自动清算`);
      }
      if (preview || firms.length-permanent.size>=2 || hour-lastNotice<168) return;
      const [pick]=candidates().filter(c=>c.status==='ready').sort((a,b)=>
        (a.closed??-1)-(b.closed??-1) || b.week-a.week || (a.key<b.key?-1:a.key>b.key?1:0));
      if (!pick) return;
      const {key,name,first,second}=pick;
      const opensAt=hour+24, id=`project_${key}_${opensAt}`;
      preview={key,name,first,second,id,opensAt,icon:pick.icon||permanent.get(first).icon};
      lastNotice=hour;
      projectEvent(preview,'preview',{opensAt});
      announce(`上市预告 · ${name} 将于 24 小时后开盘，来源为 ${permanent.get(first).name} 和 ${permanent.get(second).name}`);
    }
    function advance(hours) {
      if (!Number.isInteger(hours)||hours<1||hours>8760) return fail('每次可推进 1 至 8760 小时');
      for(let k=0;k<hours;k++) {
        hour++;
        for(const p of players) p.spent=p.spent.filter(r=>hour-r.hour<24);
        for(const c of permanent.values()) settle(c);
        if (projects) {
          for(let i=permanent.size;i<firms.length;i++) priceProject(firms[i]);
          if (hour%24===0) dailyProjects();
        }
      }
      return ok(`已结算 ${hours} 个现实小时`);
    }
    return {get hour(){return hour;},players,companies:firms,news,work,workUnits,trade,quote,position,advance,
      catalog,candidates,get preview(){return preview;},projectEvents};
  }
  const api={create,gross,premium,value};
  if(typeof module==='object') module.exports=api;
  else root.CompanyEngine=api;
})(globalThis);
