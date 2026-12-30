/** Reader-facing fields supplement the shipping enum. The wiki and the workbook share this catalog. */
import fs from "node:fs";
import path from "node:path";
import assert from "node:assert/strict";
import {grid} from "./raid-atlas.mjs";
import {probabilities} from "./raid-probabilities.mjs";

const effects = {
    pulse: "击退命中目标。目标周围 4 格内有视线的其他敌人也会被震退。",
    spark: "命中守卫显形 4 秒。期间换打另一名守卫，两者相隔不超过 6 格且互相可见时，向上一个目标回跳 5 点伤害。",
    forge: "命中点燃 2 秒。6 秒内击中守卫两次蓄满，随后 6 秒内右键向前喷焰，伤害 5 点并点燃可见守卫 4 秒。射程 6 格，冷却 6 秒。",
    frost: "命中迟缓 IV 持续 1.75 秒。3 秒内再中同一普通守卫可将其冻住 2 秒，冷却 6 秒。",
    siphon: "3 秒内两次命中同一守卫回 3 点生命。每两击结算一次，攻击玩家不回血。",
    repel: "击退并迟缓 II 持续 2.5 秒。背后 1.65 格内有墙时，定住普通守卫 1.75 秒，遇到具名敌人则追加 4 点打断进度。冷却 5 秒。",
    anchor: "近战牵引并中止目标使用物品。对准 10 格内可见普通守卫右键钩回并缴械 1 秒，冷却 7 秒，不能投掷。",
    echo: "中箭显形 8 秒。期间再射中同一守卫，补回 1 支巡检箭。两次命中只结算一组。",
    rail: "自带原版穿透 III，一箭可穿过多个目标。",
    bloom: "箭命中后点燃 4 秒。命中时相隔至少 12 格，还会引燃该守卫 4 格内可见的其他守卫。",
    scout: "携行上限从 10 件增至 14 件。全局夜视。",
    bulwark: "钻石胸甲、迟缓 I。潜行右键终端，保持着地潜行可格挡正面 120° 的守卫攻击 4 秒，兼顾身后 3 格内一条窄带里的可见合作队友，冷却 20 秒。",
    runner: "持续速度 I。地面行进积足 30 格后潜行右键终端，清除迟缓并获得 4 秒速度 III，结束后重新累计。",
    firefighter: "自身持续防火。潜行右键终端，为自己和 6 格内可见合作队友灭火、防火 6 秒，并各抵一次火系蓄力。冷却 22 秒。",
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
    gale: "命中后 3 秒内站稳右键，朝后跃出并缓降 1.5 秒，冷却 5 秒。",
    chisel: "命中正在蓄力的首领或精英可打断施法，成功后冷却 9 秒。",
    firefly: "击中守卫时，为自己和 8 格内可见合作队友中生命最低者恢复 3 点生命。冷却 3 秒。",
    vigil: "命中正在蓄力的首领或精英，获得 2 颗吸收心，持续 6 秒，冷却 12 秒。",
    tow: "把目标拉近，迟缓 II 持续 1.5 秒。箭命中时若站稳潜行，且守卫可见、相距至少 4 格，改为把自己拉向守卫。",
    silence: "施加虚弱 I 持续 3 秒。普通守卫另缴械 1.8 秒。命中具名敌人可打断其蓄力，打断成功冷却 12 秒。",
    rain: "命中者和周围 7 格内敌人发光 6 秒，可穿墙标记。",
    wasp: "命中后施加中毒 I 和虚弱 I，持续 3 秒。",
    rest: "原地站稳 5 秒后回 1 点生命，随后每 2 秒回 1 点。潜行还会治疗 3 格内可见合作队友。移动或受伤重新计时。",
    parasol: "跳跃提升 II。潜行右键终端开关自带缓降，切换间隔 1.5 秒，收伞后仍可能受到其他缓降来源影响。",
    spikes: "受 4 格内的攻击者伤害时，把对方震开。冷却 5 秒。",
    nautilus: "本局首次受伤至半血或以下且仍存活时，获得 12 秒吸收 II 和 5 秒抗性 I。",
    medic: "免费急救包为自己回 10 点生命，同时为 8 格内合作队员各回 5 点。潜行右键终端可转给 6 格内可见的受伤合作队友至多 4 点生命，自留至少 6 点，冷却 8 秒。",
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
    guide: ["快捷栏 9", "右键打开携行袋、切换路线。潜行右键可发动重装甲、信使装、防火装、灯医褂和登阁衣的能力。"],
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
    assert.equal(Object.keys(effects).length, 10);
    assert.equal(Object.keys(dodges).length, 14);
    const skills = byKey(strikes.replace(/\s+/g," ").matchAll(/\b(\w+)\( *"([^"]+)", Shape\.(\w+), Effect\.(\w+), (\d+)(?:, "([^"]+)")?\)/gm),m=>{
        assert(dodges[m[3]] && effects[m[4]]);
        const gesture=m[6]?" · "+m[6]:"";
        return m[2]+gesture+"（"+m[5]+" 点，"+effects[m[4]]+"）。"+dodges[m[3]]+"。";
    });
    const pursuit=read("RaidPursuit");
    const movement=byKey(pursuit.matchAll(/^\s+(\w+)\("([^"]+)", \d+, [\d.]+\)/gm),m=>m[2]);
    assert.equal(Object.keys(movement).length, 8);
    const paces={};
    for(const [,habits,pace] of pursuit.matchAll(/case ([A-Z_,\s]+) -> Pace\.(\w+);/g)) {
        assert(movement[pace]);
        for(const habit of habits.split(/,\s*/)) paces[habit]=movement[pace];
    }
    assert(pursuit.includes("default -> Pace.CHASE;"));
    const used=new Set(), combatants=[];
    const enemyRows = /\b(\w+)\( *(\w+), "([^"]+)", Body\.(\w+), Habit\.(\w+), (\d+), (\w+), (\w+), Goods\.(\w+), (\d+), (\d+), (\d+), "([^"]+)", "([^"]+)"\)/g;
    assert(threats.includes("health + (boss() ? 18 : 6) + (boss() ? 9 : 4) * (players - 1)"));
    for (const [,key,theme,name,body,habit,health,one,two,relic,windup,cooldown,pressure,tip,how] of threats.replace(/\s+/g," ").matchAll(enemyRows)) {
        const boss=two!=="null";
        for (const code of boss ? [one,two]:[one]) {
            assert(skills[code]&&!used.has(code),key+" "+code);
            used.add(code);
        }
        assert(names[theme] && tip && tip.length <= 11 && how);
        combatants.push({
            id:key.toLowerCase(), map:names[theme], title:name, boss, body, pace:paces[habit]??movement.CHASE,
            hp:Number(health)+(boss?18:6), more:boss?9:4,
            first:skills[one], second:boss?skills[two]:"同伴倒下后加快施法。",
            mechanic:clean(tip+"，"+how)+"。",
            tempo:`蓄力 ${windup/20} 秒，常规间隔 ${cooldown/20} 秒。打断 ${pressure} 点，每多一人加 ${boss?2:1} 点。`,
            windup:Number(windup), cooldown:Number(cooldown), pressure:Number(pressure),
            loot:relic.toLowerCase()
        });
    }
    assert.equal(combatants.length,88);
    assert.equal(used.size,112);
    assert.equal(Object.keys(skills).length,used.size);
    for(const field of maps) {
        const group=combatants.filter(c=>c.map===field.name);
        assert.equal(group.filter(c=>c.boss).length,3,field.name);
        assert.equal(group.filter(c=>!c.boss).length,8,field.name);
        assert.equal(new Set(group.filter(c=>!c.boss).map(c=>c.loot)).size,1,field.name);
        assert.equal(new Set(group.map(c=>c.loot)).size,4,field.name);
    }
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
    const parts=read("RaidPart");
    const recipes=byKey(parts.matchAll(/^\s+(\w+)\(\s*"([^"]+)",\s*"([^"]+)"\)/gm),m=>({label:m[2],use:m[3]}));
    const transport=byKey(parts.matchAll(/case (\w+) -> Goods\.(\w+);/g),m=>m[2].toLowerCase());
    assert.equal(Object.keys(recipes).length,6);
    for(const field of maps) {
        field.transport=transport[field.id.toUpperCase()];
        assert(field.transport,field.name);
    }
    const entries=[];
    const pattern=/\b([A-Z][A-Z_]*)\(\s*"([^"]+)",\s*"([^"]+)",\s*(?:Type\.([A-Z]+),\s*(\d+),\s*)?(\d+)(?:,\s*RaidPart\.([A-Z_]+))?(?:,\s*"([^"]+)")?\s*\)/g;
    for (const [,key,name,icon,group,cost,value,recipe,detail] of goods.matchAll(pattern)) {
        const id=key.toLowerCase();
        const type=types[group ?? "SALVAGE"];
        assert(type && (!cost || !Number(cost) || detail), "缺物品说明 "+id);
        const item={id,name,type,icon,price:Number(cost)||null,sale:Number(value),cooldown:cooldown[key] || 0};
        if (type==="零件") {
            assert(recipes[recipe],"缺改装用途 "+id);
            item.recipe=recipes[recipe].label;
            item.effect=item.recipe+"。"+recipes[recipe].use+"。";
            item.transport=maps.filter(m=>m.transport===id).map(m=>m.name).join("、");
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
        item.returnRule=item.recipe?"使用消耗一件，保留可撤离入仓":item.cooldown?"可复用，撤离时保留":type==="战术道具"?"仅撤离时退回未用件":item.price?"撤离时退回配装":"撤离后入仓";
        entries.push(item);
    }
    assert.equal(entries.length,(goods.match(/^\s+[A-Z][A-Z_]*\(/gm)??[]).length,"物品字段解析不完整");
    assert.equal(entries.length,140);
    assert.equal(entries.filter(e=>e.price).length,65);
    for(const {label} of Object.values(recipes)) assert.equal(entries.filter(e=>e.recipe===label).length,5,label);
    for(const field of maps) {
        const kit=entries.find(e=>e.id===field.transport && e.recipe);
        assert(kit,field.name);
        field.kit=kit.name;
        field.use=kit.recipe;
    }
    probabilities(entries,mission,read("RaidCache"));
    for(const item of entries) {
        const field=maps.find(m=>m.core===item.id);
        const tied=combatants.filter(c=>c.loot===item.id);
        const enemy=tied[0];
        if(field) field.reward=item.name;
        if(enemy) {
            assert.equal(tied.length,enemy.boss?1:8);
            for (const actor of tied) actor.reward=item.name;
            item.guard=enemy.boss ? enemy.title : "";
        }
        item.core=field ? field.name+"停机核心" :
            enemy ? enemy.map+(enemy.boss?"西台（"+enemy.title+"）":"双精英东台") : "";
        const origin=[];
        if(item.price) origin.push("战备补给");
        if(item.core) origin.push(item.core);
        if(item.transport) origin.push(item.transport+"前哨运输箱");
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
    const rigs=JSON.parse(fs.readFileSync(path.join(assets,"raid-rigs.json"),"utf8"));
    for(const c of combatants) {
        const rig=rigs.find(row=>row.key===c.id);
        assert.equal(rig.body,c.body);
        c.parts=rig.bones.length;
    }
    for(const e of entries) {
        const marked=artwork.find(t=>t.key===e.id);
        assert.equal(marked.base,e.icon);
        e.art=marked.worn?"原创穿戴":e.icon==="bow"||e.icon==="crossbow"?"原创拉弦":
            e.id==="guide"?"原创指针":fs.existsSync(path.join(assets,"textures/item/raid/"+e.id+".png.mcmeta"))?"原创动画":"原创静态";
    }
    return {entries,maps,combatants,cost:scalar(store,"EXCHANGE_COST"),value:scalar(store,"EXCHANGE_VALUE"),first:scalar(store,"FIRST_EXTRACT")};
}

/** Add field prices, effects and probabilities without copying a second price list to the wiki. */
export function appendRaidTables(root, page) {
    const {entries, maps, cost, value, first} = catalog(root);
    const table = (columns, rows) => ({type: 'table', columns, rows});
    const text = (text) => ({type: 'p', text});
    const percent = probability => probability
        ? (probability * 100).toFixed(2).replace(/\.?0+$/, '') + '%'
        : '—';
    const rows = type => entries.filter(e => e.type === type);
    const icons = grid("items", entries.map(e => e.id));
    const illustrated = (head, group, cells) => ({
        ...table(head, group.map(cells)), ...tiles(icons, group)
    });
    const section = (id, title, ...blocks) => page.sections.push({id, title, blocks});
    const free = rows('巡检用品');
    section('kit', '免费巡检包',
        text(`每次都可免费出击。首次成功撤离额外获得 ${first} 战备点。每周可单向兑换一次，用 ${cost} 贡献值换 ${value} 战备点。`),
        illustrated(['巡检用品', '发放位置', '使用方法'], free, e => [e.name, e.carry, e.effect]));
    for (const [type, id, hint] of [
        ['武器','weapons','每局最多选一把。自选近战武器替换短剑，自选远程武器替换短弓。另一栏仍提供免费武器。'],
        ['防具','armor','潜行右键第 9 格行动终端发动护甲能力，普通右键仍开携行袋。压舱甲等被动防具直接按说明使用。合作加成不施加给争夺对手。'],
        ['战术道具','tools','每局最多带两种。大多数道具使用后消耗，有冷却的五种异能可反复使用。搜到道具后在行动终端选择临用，放到第 6 格。']
    ]) {
        const group = rows(type);
        section(id, `${type} · ${group.length} 种`, text(hint),
            illustrated(['名称','购入','回收','位置','作用'], group,
                e => [e.name, String(e.price), String(e.sale), type==='战术道具'?'第 4、5 格':e.carry, e.effect]));
    }
    const relics = rows('纪念品');
    section('trophies','纪念品与矿藏',
        text('停机核心的纪念品固定。西台按本局首领出一件对应遗物，东台要击败本局两名不同的精英才开启。到对应位置开桶取物，全队不会自动分到一份。'),
        illustrated(['名称','回收','获取地点','主控柜','矿藏','来历'], relics,
              e => [e.name, String(e.sale), e.obtain, percent(e.whole[2]),
                  percent(e.whole[3]), e.effect.split('。')[0]]));
    section('workshop','现场改装',
        text('打开行动终端，点携行袋里的零件，确认消耗一件。成功后间隔 2 秒才能再次改装，失败保留原件。没用掉的零件撤离后入库，可以批量卖出。'),
        table(['用途','效果','可用零件（任选一件）'],
              [...new Set(rows('零件').map(e=>e.recipe))].map(key=>{
                  const parts=rows('零件').filter(e=>e.recipe===key);
                  return [key,parts[0].effect.split('。')[1],parts.map(e=>e.name).join('、')];
              })),
        text('每张地图有六处前哨。前哨运输箱的主格固定放下表中的零件，副格照常抽取。主建筑里的同名运输箱仍按原有规则掉落。'),
        table(['地图','前哨运输箱主格','用途'],maps.map(m=>[m.name,m.kit,m.use])));
    section('salvage','零件出现率',
        text('下表不含前哨运输箱。矿藏按探层镐精采计算，液压开矿只有矿物。按完整搜完一次、无人先取计算，包含主格和副格。一个桶能同时出现几种物品，所以整列之和会超过 100%。数字四舍五入到小数点后两位，横线表示不会出现。'),
        illustrated(['名称','回收','普通桶','中级桶','主控柜','矿藏'], rows('零件'),
            e => [e.name, String(e.sale), ...e.whole.map(percent)]));
    section('extra','副格会出现什么',
        text('普通桶、中级桶、主控柜的第一个副格分别有 12%、30%、48% 的机会出道具。矿藏为 25%。主控柜另有 1/6 的机会出现武器或防具，均匀抽取。急救绷带还能出现在中级桶主格和主控柜的其他副格。'),
        table(['可搜物资','普通桶','中级桶','主控柜','矿藏'],
            ['bandage','shield','pulse'].map((id,i) => [[
                '急救绷带','其余每种道具','每种武器或防具'][i],
                ...entries.find(e=>e.id===id).whole.map(percent)])));
}

/** Add gameplay information next to the guide, retaining one source for numbers and names. */
export function appendRaidFields(root, page, bestiary, records) {
    const {maps, combatants} = catalog(root);
    const table = (columns,rows)=>({type:"table",columns,rows});
    const fill = (id,block) => {
        const target=page.sections.find(s=>s.id===id);
        assert(target,"缺少搜打撤章节 "+id);
        target.blocks.push(block);
    };
    fill("fields",table(["场地","区块","怎么走","停机核心条件","固定纪念品"],
           maps.map(m=>[m.name,m.size,m.advice,m.rule,m.reward])));
    const portraits = grid("foes", combatants.map(c => c.id));
    const films = recordedClips(root);
    const clips = records.sections.find(s => s.id === 'clips');
    const camera = {first_person:'第一人称', third_person:'第三人称', fixed:'固定机位'};
    const link = (id, text) => `[${text}](file:assets/images/raid/${id}.webp)`;
    for (const field of maps) {
        const local = combatants.filter(c => c.map === field.name);
        const bosses = local.filter(c => c.boss), elites = local.filter(c => !c.boss);
        assert.equal(bosses.length, 3);
        assert.equal(elites.length, 8);
        clips.blocks.push({type:'subsection', title:field.name, blocks:[
            table(['首领','观察到的动作','机位与起始阶段'], bosses.map(c => {
                const f = films.get(c.id);
                assert(f && camera[f.view] && f.map === field.id, c.id);
                return [link(c.id,c.title), f.observed, `${camera[f.view]} · ${f.client==='pack'?'独立包':'模组'} · 第 ${f.phase} 阶段`];
            }))
        ]});
        const panel = (title, group) => ({
            type:"subsection", title, blocks:[{
                ...tiles(portraits, group),
                ...table(["敌人","招式","应对","生命与打断"], group.map(c => [
                    c.title,
                    c.first + (c.boss ? c.second : ""),
                    c.mechanic + (c.boss ? "西台可取**"+c.reward+"**。" : ""),
                    c.hp+" 点生命，每多一人加 "+c.more+" 点。"+c.tempo
                ])),
                subtitles:group.map(c => c.boss ? c.pace + ' · ' + link(c.id,'看实录') : c.pace)
            }]
        });
        assert(elites.every(c => c.reward === elites[0].reward), field.name);
        bestiary.sections.push({id:field.id, title:field.name, blocks:[
            panel("首领 · 每局一位", bosses),
            {type:"p", text:"击败本局两名精英后，东台可取**"+elites[0].reward+"**。"},
            panel("精英 · 西电和东电各一位", elites)
        ]});
    }
    return {maps, combatants, portraits, films, camera};
}

function tiles({kind, unit, width, height, slots}, group) {
    return {sheet:{kind,unit,width,height}, icons:group.map(({id}) => {
        assert(slots.has(id), id);
        return slots.get(id);
    })};
}

// The fixed recording log has no quoted or multiline fields. Refuse a changed schema.
function recordedClips(root) {
    const [header,...lines] = fs.readFileSync(path.join(root,'iter/data/45-film.csv'),'utf8').trim().split(/\r?\n/);
    assert.equal(header,'map,enemy,client,view,start_hp,phase,frames,duration_ms,median_gap_ms,max_gap_ms,observed');
    const clips = new Map();
    const assets = path.join(root,'docs/assets/images/raid');
    let frames = 0;
    for (const line of lines) {
        const fields = line.split(',');
        assert.equal(fields.length,11,line);
        const row = Object.fromEntries(header.split(',').map((key,i)=>[key,fields[i]]));
        assert(/^[a-z]+$/.test(row.enemy) && !clips.has(row.enemy));
        assert(['pack','mod'].includes(row.client) && ['1','2'].includes(row.phase));
        const image = fs.readFileSync(path.join(assets,row.enemy+'.webp'));
        assert(image.subarray(0,128).includes('ANIM'),row.enemy);
        frames += Number(row.frames);
        clips.set(row.enemy,row);
    }
    assert.equal(clips.size,24);
    assert.equal(frames,1900);
    for (const file of ['36-districts.svg','39-arenas.svg']) {
        const svg = fs.readFileSync(path.join(assets,file),'utf8');
        assert.equal(svg,fs.readFileSync(path.join(root,'iter/media',file),'utf8'));
        assert(!/script|foreignObject|href|onload/i.test(svg));
    }
    return clips;
}
