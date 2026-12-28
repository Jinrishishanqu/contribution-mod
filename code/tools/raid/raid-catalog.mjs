/** Reader-facing fields supplement the shipping enum. The wiki and the workbook share this catalog. */
import fs from "node:fs";
import path from "node:path";
import assert from "node:assert/strict";
import {probabilities} from "./raid-probabilities.mjs";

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
    coil: "令 8 格内可见敌人失去攻击力并获得虚弱 V，持续 3.5 秒。可打断具名敌人蓄力。",
    veil: "隐身 8 秒，使守卫放弃当前追击。装备仍可能被其他玩家看见。",
    beacon: "回到自己的入场点并取消撤离计时，行动仍在继续。",
    lamp: "获得夜视，持续 3 分钟。",
    jump: "获得跳跃提升 II 和缓降 I，持续 18 秒。",
    antidote: "移除中毒、迟缓、虚弱和强磁干扰。重装甲的迟缓 I 会恢复。",
    ration: "饥饿值补至 20，饱和度设为 6，回复 4 点生命。",
    gale: "命中获得速度 II 持续 3 秒，缓降 I 持续 4 秒。",
    chisel: "命中正在蓄力的首领或精英可打断施法，成功后冷却 9 秒。",
    firefly: "命中守卫后，给自己和 8 格内合作队员中血量最低的人回 3 点生命，冷却 3 秒。",
    vigil: "命中首领或精英获得 2 颗吸收心，持续 6 秒，冷却 12 秒。",
    tow: "牵引中箭目标，附加迟缓 II 持续 1.5 秒。",
    silence: "命中施加虚弱 I 持续 3 秒。对守卫另有 1.8 秒缴械和打断。",
    rain: "命中者和周围 7 格内敌人发光 6 秒，可穿墙标记。",
    wasp: "命中后施加中毒 I 和虚弱 I，持续 3 秒。",
    rest: "原地站稳 5 秒后回 1 点生命，之后每 2 秒回 1 点。移动或受伤重新计时。",
    parasol: "获得跳跃提升 II 与缓降 I，适合屋顶与高架。",
    spikes: "受 4 格内的攻击者伤害时，把对方震开。冷却 5 秒。",
    nautilus: "本局首次受伤至半血或以下且仍存活时，获得 12 秒吸收 II 和 5 秒抗性 I。",
    medic: "免费急救包为自己回 10 点生命，同时为 8 格内合作队员各回 5 点。",
    vortex: "把 8 格内可见敌人拉近并施加虚弱 I，持续 3.5 秒。",
    censer: "点燃 6 格内可见敌人 4 秒，自身防火 8 秒。",
    aegis: "10 秒内免疫箭矢伤害。",
    salt: "为自己和 10 格内合作队员灭火、移除迟缓与虚弱。重装甲的迟缓会恢复。",
    horn: "自己和 10 格内合作队员获速度 II，持续 12 秒。携带纪念品者另有 6 秒抗性 I。",
    parry: "1.5 秒内格挡一次敌袭。成功后自己和 8 格内可见队友获得 2 颗吸收心，持续 6 秒。冷却 22 秒。"
};

const free = {
    knife: ["快捷栏 1", "没有自选近战武器时发放的石剑。"],
    bow: ["快捷栏 2", "没有自选远程武器时发放的弓。"],
    arrows: ["背包", "普通配装发 18 支。自选远程武器发 36 支。射出的箭不能捡回。"],
    first_aid: ["快捷栏 3", "每局 1 次，右键回 6 点生命。灯医褂可扩大治疗范围，有人需要治疗时才能使用。"],
    guide: ["快捷栏 9", "右键打开携行袋，切换个人路线，或单独标记电源、核心和出口。"],
    field_axe: ["快捷栏 8", "长按左键拆红树木封板。仅限场地内的指定封板，不掉方块。"],
    jacket: ["胸甲栏", "没有自选防具时发放的皮革胸甲。"],
    boots: ["靴子栏", "提供皮革靴的基础防护，不附带额外抗性。"]
};

const types = {WEAPON:"武器", ARMOR:"防具", TOOL:"战术道具", SALVAGE:"零件", RELIC:"纪念品"};
const pools = ["普通桶", "中级桶", "主控柜", "矿藏"];

const byKey = (matches, parse) => Object.fromEntries(Array.from(matches, m=>[m[1],parse(m)]));
const clean = s=>s.replaceAll(" · ", "，");

function fieldInfo(read) {
    const layouts = read("world/RaidLayout");
    const plans = read("world/FieldPlan");
    const mission = read("RaidMission");
    const threats = read("RaidThreat");
    const strikes = read("RaidStrike");
    const names = byKey(layouts.matchAll(/^\s+(\w+)\(\s*"([^"]+)"/gm), m=>m[2]);
    const plansById = byKey(plans.matchAll(/FieldPlan (\w+) =\s*new FieldPlan\(\s*(\d+),\s*(\d+),([\s\S]*?)"([^"]+)"\);/g), m=>({
        size:m[2]+" × "+m[3],
        advice:m[5],
        gates:Array.from(m[4].matchAll(/gate\([^\n"]*"(.+?)"/g), g=>g[1])
    }));
    const keys = byKey(plans.matchAll(/case (\w+) -> (\w+);/g), m=>m[2]);
    const rules = byKey(read("RaidObjective").matchAll(/case (\w+) -> "([^"]+)";/g), m=>m[2]);
    const core = byKey(mission.matchAll(/case (\w+) -> Goods\.(\w+);/g), m=>m[2].toLowerCase());
    const maps = Object.entries(keys).map(([id,plan])=>({
        ...plansById[plan], id:id.toLowerCase(), name:names[id], rule:rules[id], core:core[id]
    }));
    assert.equal(maps.length,8);
    for (const m of maps) assert(m.name && m.rule && m.core && m.size && m.gates.length===3,m.id);

    // Shape.MARK and Effect.MARK share an ID but have different meanings.
    const effects = byKey(strikes.matchAll(/^\s+(\w+)\("([^"]+)"\)/gm),m=>m[2]);
    const dodges = byKey(strikes.matchAll(/^\s+(\w+)\("([^"]+)", \d+\)/gm),m=>m[2]);
    assert.equal(Object.keys(effects).length, 8);
    assert.equal(Object.keys(dodges).length, 7);
    const skills = byKey(strikes.matchAll(/^\s+(\w+)\("([^"]+)", Shape\.(\w+), Effect\.(\w+), (\d+)\)/gm),m=>{
        assert(dodges[m[3]] && effects[m[4]]);
        return m[2]+"（"+m[5]+" 点，"+effects[m[4]]+"）。"+dodges[m[3]]+"。";
    });
    const mechanics = byKey(threats.matchAll(/case (\w+) -> "([^"]+)";/g),m=>clean(m[2])+"。");
    const combatants = [];
    const enemyRows = /(\w+)\((\w+), "([^"]+)", "\w+", 0x\w+, (\d+), (\w+), (\w+), Goods\.(\w+)\)/g;
    assert(threats.includes("health + (boss() ? 18 : 6) + (boss() ? 9 : 4) * (players - 1)"));
    for (const [,key,theme,name,health,one,two,relic] of threats.matchAll(enemyRows)) {
        const boss=two!=="null";
        assert(skills[one] && names[theme] && (!boss || (skills[two] && mechanics[key])));
        combatants.push({
            id:key.toLowerCase(), map:names[theme], title:name, boss,
            hp:Number(health)+(boss?18:6), more:boss?9:4,
            first:skills[one], second:boss?skills[two]:"同伴倒下后加快施法。",
            mechanic:boss?mechanics[key]:"与队友集中攻击打断蓄力。击败两名精英后可开启东台。",
            loot:relic.toLowerCase()
        });
    }
    assert.equal(combatants.length,16);
    assert.equal(Object.keys(skills).length,24);
    return {maps,combatants};
}

export function catalog(root) {
    const read = name => fs.readFileSync(path.join(root,"code/src/main/java/cn/contribution/raid",name+".java"),"utf8");
    const goods=read("Goods").split("public int cooldownSeconds")[0];
    const store=read("RaidStore");
    const mission=read("RaidMission");
    const scalar=(data,id)=>Number(data.match(new RegExp(id+" = (\\d+);"))[1]);
    const {maps,combatants}=fieldInfo(read);
    const cooldown=byKey(read("Goods").matchAll(/case (\w+) -> (\d+);/g),m=>Number(m[2]));
    assert.equal(Object.keys(cooldown).length,5);
    const entries=[];
    const pattern=/\b([A-Z][A-Z_]*)\(\s*"([^"]+)",\s*"([^"]+)",\s*(?:Type\.([A-Z]+),\s*(\d+),\s*)?(\d+)(?:,\s*"([^"]+)")?\s*\)/g;
    for (const [,key,name,icon,group,cost,value,detail] of goods.matchAll(pattern)) {
        const id=key.toLowerCase();
        const type=types[group ?? "SALVAGE"];
        assert(type && (!cost || !Number(cost) || detail), "缺物品说明 "+id);
        const item={id,name,type,icon,price:Number(cost)||null,sale:Number(value),cooldown:cooldown[key] || 0};
        if (type==="零件") {
            item.effect="撤离后可单件回收，也可在仓库批量出售。";
            item.carry="携行袋 1 件";
        } else if (type==="纪念品") {
            item.effect=detail+"。可收藏或单件出售，批量出售会保留。";
            item.carry="携行袋 1 件";
        } else {
            item.effect=effects[id]??(clean(detail)+"。");
            if(item.cooldown) assert(item.effect.includes("冷却 "+item.cooldown+" 秒"));
            const ranged = icon==="bow" || icon==="crossbow";
            item.carry=type==="防具"?"胸甲栏":type==="战术道具"?"第 4、5 格，可临用第 6 格":ranged?"快捷栏 2":"快捷栏 1";
        }
        item.returnRule=item.cooldown?"可复用，撤离时保留":type==="战术道具"?"仅撤离时退回未用件":item.price?"撤离时退回配装":"撤离后入仓";
        entries.push(item);
    }
    assert.equal(entries.length,(goods.match(/^\s+[A-Z][A-Z_]*\(/gm)??[]).length,"物品字段解析不完整");
    assert.equal(entries.length,124);
    assert.equal(entries.filter(e=>e.price).length,65);
    probabilities(entries,mission,read("RaidCache"));
    for(const item of entries) {
        const field=maps.find(m=>m.core===item.id);
        const enemy=combatants.find(c=>c.loot===item.id);
        if(field) field.reward=item.name;
        if(enemy) enemy.reward=item.name;
        item.core=field ? field.name+"停机核心" :
            enemy ? enemy.map+(enemy.boss?"首领西台":"双精英东台") : "";
        const origin=[];
        if(item.price) origin.push("战备补给");
        if(item.core) origin.push(item.core);
        origin.push(...pools.filter((_,i)=>item.whole[i]>0));
        item.obtain=origin.join("、");
        assert(item.obtain,"无来源 "+item.id);
    }
    for(const row of [...maps,...combatants]) assert(row.reward,row.id);
    const issued=read("RaidGear")+"\n"+read("RaidEquipment").replace("make(run, AXE,", 'make(run, "field_axe",');
    for (const [,id,icon,name] of issued.matchAll(/make\(\s*run,\s*"(\w+)",\s*"([^"]+)",\s*"([^"]+)"/g)) {
        const [carry,effect]=free[id];
        entries.push({id,name,icon,type:"巡检用品",effect,carry,obtain:"出击按配装发放",price:null,sale:null,
            returnRule:"仅当局使用",chances:[0,0,0,0],whole:[0,0,0,0],core:""});
    }
    assert.equal(entries.filter(t=>t.type==="巡检用品").length,Object.keys(free).length);
    assert.equal(new Set(entries.map(t=>t.id)).size,entries.length);
    const assets=path.join(root,"code/src/main/resources/assets/contribution");
    const artwork=JSON.parse(fs.readFileSync(path.join(assets,"raid-art.json"),"utf8"));
    for(const e of entries) {
        const marked=artwork.find(t=>t.key===e.id);
        if(marked) assert.equal(marked.base,e.icon);
        e.art=!marked?"原版":fs.existsSync(path.join(assets,"textures/item/raid/"+e.id+".png.mcmeta"))?"原创动画":"原创静态";
    }
    return {entries,maps,combatants,cost:scalar(store,"EXCHANGE_COST"),value:scalar(store,"EXCHANGE_VALUE"),first:scalar(store,"FIRST_EXTRACT")};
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
        ['战术道具','tools','每局最多带两种。大多数道具使用后消耗，有冷却的五种异能可反复使用。搜到道具后在行动终端选择临用，放到第 6 格。']
    ]) {
        const group = rows(type);
        section(id, `${type} · ${group.length} 种`, text(hint),
            table(['名称','购入','回收','位置','作用'],
                group.map(e => [e.name, String(e.price), String(e.sale), type==='战术道具'?'第 4、5 格':e.carry, e.effect])));
    }
    const relics = rows('纪念品');
    section('trophies','纪念品与矿藏',
        text('停机核心、西台和东台每局各有一份固定遗物。击败首领开启西台，两名精英均倒下后开启东台。到对应位置开桶取物，全队不会自动分到一份。'),
        table(['名称','回收','获取地点','主控柜','矿藏','来历'],
              relics.map(e => [e.name, String(e.sale), e.obtain, percent(e.whole[2]),
                  percent(e.whole[3]), e.effect.split('。')[0]])));
    section('salvage','零件出现率',
        text('下表按完整搜完一次、无人先取计算，包含主格和副格。一个桶能同时出现几种物品，所以整列之和会超过 100%。数字四舍五入到小数点后两位，横线表示不会出现。'),
        table(['名称','回收','普通桶','中级桶','主控柜','矿藏'],
            rows('零件').map(e => [e.name, String(e.sale), ...e.whole.map(percent)])));
    section('extra','副格会出现什么',
        text('普通桶、中级桶、主控柜的第一个副格分别有 12%、30%、48% 的机会出道具。矿藏为 25%。主控柜另有 1/6 的机会出现武器或防具，均匀抽取。急救绷带还能出现在中级桶主格和主控柜的其他副格。'),
        table(['可搜物资','普通桶','中级桶','主控柜','矿藏'],
            ['bandage','shield','pulse'].map((id,i) => [[
                '急救绷带','其余每种道具','每种武器或防具'][i],
                ...entries.find(e=>e.id===id).whole.map(percent)])));
}

/** Add gameplay information next to the guide, retaining one source for numbers and names. */
export function appendRaidFields(root, page) {
    const {maps, combatants} = catalog(root);
    const table = (columns,rows)=>({type:"table",columns,rows});
    const fill = (id,block) => {
        const target=page.sections.find(s=>s.id===id);
        assert(target,"缺少搜打撤章节 "+id);
        target.blocks.push(block);
    };
    fill("fields",table(["场地","区块","怎么走","停机核心条件","固定纪念品"],
           maps.map(m=>[m.name,m.size,m.advice,m.rule,m.reward])));
    fill("encounters",table(["场地","首领或精英","双人起每人增加","第一个技能","第二个技能","应对与奖励"],
           combatants.map(c=>[c.map,c.title+"（"+c.hp+" 生命）","+"+c.more+" 生命",
               c.first,c.second,c.mechanic+"遗物为"+c.reward+"。"])));
}
