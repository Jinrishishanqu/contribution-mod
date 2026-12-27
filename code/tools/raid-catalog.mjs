/** Reader-facing fields supplement the shipping enum. The wiki and the workbook share this catalog. */
import fs from "node:fs";
import path from "node:path";
import assert from "node:assert/strict";

const effects = {
    pulse: "击退命中目标。目标周围 4 格内有视线的其他敌人也会被震退。",
    spark: "向目标 5 格内另一名可见敌人放电，额外造成 4 点伤害。",
    forge: "点燃目标 3 秒。",
    frost: "施加迟缓 IV，持续 1.75 秒。",
    siphon: "击中守卫回复 2 点生命。攻击玩家不回血。",
    repel: "击退目标并施加迟缓 II，持续 2.5 秒。",
    anchor: "把目标拉近并中断用物品。作为近战武器使用，不能投掷。",
    echo: "箭命中后使目标发光 8 秒。",
    rail: "自带原版穿透 III，一箭可穿过多个目标。",
    bloom: "箭命中后点燃目标 5 秒。",
    scout: "携行上限从 10 件增至 14 件。全局夜视。",
    bulwark: "钻石胸甲防护，持续迟缓 I。净化剂无法消除重装负担。",
    runner: "锁链胸甲防护，持续速度 I。",
    firefighter: "铁胸甲防护，持续防火。",
    bandage: "立即回复 8 点生命。满血时不会消耗。",
    shield: "获得伤害吸收 II，持续 35 秒。",
    flash: "对 8 格内可见敌人施加迟缓 III 和虚弱 II，持续 3.5 秒。",
    flare: "使 24 格内敌人发光 9 秒，允许隔墙标记。",
    sprint: "获得速度 III，持续 14 秒。",
    blast: "对 6 格内可见敌人造成 8 点伤害并击退。",
    decoy: "在使用位置留下 8 秒声源，吸引 16 格内守卫。新声源替换旧声源。",
    mend: "自己和 8 格内合作队友获得生命恢复 II，持续 8 秒。争夺局只治疗自己。",
    coil: "令 8 格内可见敌人失去攻击力并获得虚弱 V，持续 3.5 秒。可打断监工蓄力。",
    veil: "隐身 8 秒，使守卫放弃当前追击。装备仍可能被其他玩家看见。",
    beacon: "回到自己的入场点并取消撤离计时，行动仍在继续。",
    lamp: "获得夜视，持续 3 分钟。",
    jump: "获得跳跃提升 II 和缓降 I，持续 18 秒。",
    antidote: "移除中毒、迟缓、虚弱和强磁干扰。重装甲的迟缓 I 会恢复。",
    ration: "饥饿值补至 20，饱和度设为 6，回复 4 点生命。"
};

const free = {
    knife: ["快捷栏 1", "没有自选近战武器时发放的石剑。"],
    bow: ["快捷栏 2", "没有自选远程武器时发放的弓。"],
    arrows: ["背包", "普通配装发 18 支。自选远程武器发 36 支。射出的箭不能捡回。"],
    first_aid: ["快捷栏 3", "每局 1 次，右键回复 6 点生命。满血时不会消耗。"],
    guide: ["快捷栏 9", "右键打开携行袋，切换最近开放出口、东西配电室或核心导航。"],
    jacket: ["胸甲栏", "没有自选防具时发放的皮革胸甲。"],
    boots: ["靴子栏", "提供皮革靴的基础防护，不附带额外抗性。"]
};

const types = {WEAPON:"武器", ARMOR:"防具", TOOL:"战术道具", SALVAGE:"零件", RELIC:"纪念品"};
const source = {badge:"分拣中心",compass:"霜港冷库",record:"熔芯铸造厂"};
const pools = ["普通箱","设备箱","主控柜"];
const ranged = new Set(["rail","echo","bloom"]);

export function catalog(root) {
    const read = name => fs.readFileSync(path.join(root, "code/src/main/java/cn/contribution/raid",name+".java"),"utf8");
    const goods = read("Goods").split("public enum Type")[0];
    const gear = read("RaidGear");
    const mission = read("RaidMission");
    const store = read("RaidStore");
    const scalar = (data,id) => Number(data.match(new RegExp(id+" = (\\d+);"))[1]);
    const entries = [];
    const pattern = /\b([A-Z][A-Z_]*)\(\s*"([^"]+)",\s*"([^"]+)",\s*(?:Type\.([A-Z]+),\s*(\d+),\s*)?(\d+)(?:,\s*"([^"]+)")?\s*\)/g;
    for (const [,key,name,icon,group,cost,value,detail] of goods.matchAll(pattern)) {
        const id=key.toLowerCase();
        const type=types[group ?? "SALVAGE"];
        assert(type && (!cost || !Number(cost) || effects[id]), "物品需要补写设计说明 "+id);
        const item={id,name,type,icon,price:Number(cost)||null,sale:Number(value),chances:[0,0,0]};
        if (type==="零件") {
            item.effect="撤离后可单件回收，也可在仓库批量出售。";
            item.carry="携行袋 1 件";
        } else if (type==="纪念品") {
            item.effect=detail+"。可收藏或单件出售，批量出售会保留。";
            item.carry="携行袋 1 件";
        } else {
            item.effect=effects[id];
            item.carry=type==="防具"?"胸甲栏":type==="战术道具"?"快捷栏 4 或 5":ranged.has(id)?"快捷栏 2":"快捷栏 1";
        }
        item.returnRule=type==="战术道具"?"仅撤离时退回未用件":item.price?"撤离时退回配装":"撤离后入仓";
        item.core=source[id]??"";
        entries.push(item);
    }
    assert.equal(entries.length, (goods.match(/^\s+[A-Z][A-Z_]*\(/gm)??[]).length,"物品字段解析不完整");
    const parts=entries.filter(t=>t.type==="零件");
    const relics=entries.filter(t=>t.type==="纪念品");
    assert.equal(parts.length,30);
    assert.equal(relics.length,4);
    // Fail visibly if the live loot algorithm changes. These are per-cache probabilities.
    const flat=mission.replace(/\s+/g," ");
    for (const token of ["tier == 2 && p < 15","tier == 2 && p < 27","tier == 1 && p < 6",
             "TROPHIES.get(rng.nextInt(4))","rng.nextInt(0, 11)","rng.nextInt(8, 22)","rng.nextInt(20, SALVAGE.size())",
             "Goods.BADGE, Goods.COMPASS, Goods.RECORD, Goods.BLUEPRINT"])
        assert(flat.includes(token),"请核对箱内概率 "+token);
    for (const [i,t] of parts.entries()) {
        if (i<11) t.chances[0]=1/11;
        if (i>=8 && i<22) t.chances[1]=.94/14;
        if (i>=20) t.chances[2]=.73/10;
    }
    for (const t of relics) t.chances[2]=.15/4+(t.id==="blueprint"?.12:0);
    entries.find(t=>t.id==="bandage").chances[1]=.06;
    for (const t of entries) {
        const sources=t.price?["补给商人"]:[];
        if (t.core) sources.push(t.core+"停机核心");
        sources.push(...pools.filter((p,i)=>t.chances[i]>0));
        t.obtain=sources.join("、");
        assert(t.obtain,"无来源 "+t.id);
    }
    for (let i=0; i<3; i++) assert(Math.abs(entries.reduce((s,t)=>s+t.chances[i],0)-1)<1e-10);
    for (const [,id,icon,name] of gear.matchAll(/make\(\s*run,\s*"(\w+)",\s*"([^"]+)",\s*"([^"]+)"/g)) {
        const [carry,effect]=free[id];
        entries.push({id,name,icon,type:"巡检用品",effect,carry,obtain:"出击自动发放",price:null,sale:null,
            returnRule:"仅当局使用",chances:[0,0,0],core:""});
    }
    assert.equal(entries.filter(t=>t.type==="巡检用品").length,Object.keys(free).length);
    assert.equal(new Set(entries.map(t=>t.id)).size,entries.length);
    return {entries,cost:scalar(store,"EXCHANGE_COST"),value:scalar(store,"EXCHANGE_VALUE"),first:scalar(store,"FIRST_EXTRACT")};
}

/** Add field prices, effects and probabilities without copying a second price list to the wiki. */
export function appendRaidTables(root, page) {
    const {entries, cost, value, first} = catalog(root);
    const table = (columns, rows) => ({type: 'table', columns, rows});
    const text = (text) => ({type: 'p', text});
    const percent = probability => probability
        ? (probability * 100).toFixed(2).replace(/\.?0+$/, '') + '%'
        : '—';
    const rows = type => entries.filter(e => e.type === type);
    const section = (id, title, ...blocks) => page.sections.push({id, title, blocks});
    const free = rows('巡检用品');
    section('kit', '免费巡检包',
        text(`每次都可免费出击。首次成功撤离额外获得 ${first} 战备点。每周可单向兑换一次，用 ${cost} 贡献值换 ${value} 战备点。`),
        table(['巡检用品', '发放位置', '使用方法'], free.map(e => [e.name, e.carry, e.effect])));
    for (const [type, id, hint] of [
        ['武器','weapons','每局最多选一把。自选近战武器替换短剑，自选远程武器替换短弓。另一栏仍提供免费武器。'],
        ['防具','armor','防具占一个配装位置。换装时先看移动速度、携行量和场地效果。'],
        ['战术道具','tools','每局最多选两种。同一件使用后消耗，撤离时只退回未使用的道具。']
    ]) {
        const group = rows(type);
        section(id, `${type} · ${group.length} 种`, text(hint),
            table(['名称','购入','回收','携带位置','作用'],
                group.map(e => [e.name, String(e.price), String(e.sale), e.carry, e.effect])));
    }
    const relics = rows('纪念品');
    section('trophies','纪念品',
        text('两侧供电后可进入中央控制室搜索。下表的固定来源指停机核心，主控柜是另外的搜索点。'),
        table(['名称','回收','固定来源','主控柜概率','来历'],
              relics.map(e => [e.name, String(e.sale), e.core || '无', percent(e.chances[2]), e.effect.split('。')[0]])));
    const salvage = rows('零件');
    const other = rows('战术道具').filter(e => e.chances.some(Boolean));
    section('salvage', '零件与补给品的搜获概率',
        text('每个箱子产生一件物资。“—”代表该物品不会从这种箱子里出现。主控柜还有机会搜到上表的纪念品。下表的战术道具不会被批量回收。'),
        table(['名称', '类型', '回收', '普通箱','设备箱','主控柜'],
            [...salvage,...other].map(e => [e.name, e.type, String(e.sale), ...e.chances.map(percent)])));
}
