/** Run from the repository root with the bundled @oai/artifact-tool. A refresh always writes a new file. */
import { FileBlob, SpreadsheetFile, Workbook } from "@oai/artifact-tool";
import fs from "node:fs/promises";
import path from "node:path";
import assert from "node:assert/strict";
import { parseArgs } from "node:util";
import { catalog } from "./raid/raid-catalog.mjs";

const { values: args } = parseArgs({ options:{
    out:{type:"string"}, prior:{type:"string"}, proof:{type:"string"}, test:{type:"boolean"}
}});
if (!args.out || !args.out.endsWith(".xlsx")) throw Error("Supply --out FILE.xlsx");
const target=path.resolve(args.out);
if (await fs.stat(target).catch(()=>null)) throw Error("Output exists. Choose a new destination and use --prior for the working copy.");
const {entries,maps,combatants,cost,value,first}=catalog(process.cwd());
const rules=[
    ["mode","服务器","世界模式","生电保留原版生存。搜打撤采用冒险模式，单一虚空主世界有大厅和四个可复用的行动区。","RaidWorld"],
    ["transfer","服务器","跨服限制","共用贡献账户，不同步玩家背包和末影箱。行动装备和战利品留在搜打撤。","RaidGear"],
    ["exchange","经济","单向兑换",`每周一更新。每个账号每周可用 ${cost} 贡献换 ${value} 战备点一次，不能反向兑换。`,"RaidStore"],
    ["first","经济","首撤奖励",`首次成功撤离额外获得 ${first} 战备点，同一账号只能领一次。`,"RaidStore"],
    ["settle","经济","撤离奖金","每击倒 1 名守卫得 5 点，最多 100 点。每座配电室 25 点，取停机核心 70 点。由操作者撤离时领取。","RaidMission"],
    ["quote","经济","物品报价","购买和回收均以战备点计。空白表示该项交易不可用。拟改栏供评审，实际交易以模组内的版本为准。","Goods"],
    ["risk","结算","失败条件","阵亡、超时、主动离开或出击中掉线，损失带入配装和本局携行物。不会扣除仓库里其余物品。","RaidStore"],
    ["rollback","结算","服务端中断","按出发时的配装退回。中断局不发搜获物和撤离奖励。","RaidStore"],
    ["equipment","配装","出击限制","最多选择 1 件武器、1 件防具和 2 种不同道具。空仓也可以免费领取巡检包出击。","RaidAccount"],
    ["proc","战斗","武器触发","主武器特效在有效伤害后触发，间隔至少 12 游戏刻。远程效果看箭，近战效果核对手持物。磁轨弩另有原版穿透附魔。","RaidCombat"],
    ["effect","战斗","效果单位","按每秒 20 游戏刻换算。2 点生命为 1 颗心。伤害数值为结算护甲和抗性前的基础值。","RaidCombat"],
    ["tools","配装","临用与消耗","道具占第 4、5 格。行动终端可把搜到的道具移到第 6 格临用。成功使用时扣除一次性用品，复用异能则按冷却限制使用。","RaidToolbelt"],
    ["bag","搜索","携行袋","一般 10 件，勘探装 14 件。Shift 快取或点选交换。满袋可放回、交换或丢弃。关闭容器会撤销未完成的拿取。","RaidLootMenu"],
    ["party","集结","多人队伍","2 至 6 人。合作共同入场，争夺分散入场。准备有效 2 分钟，成员变动需重新确认。","RaidParties"],
    ["solo","集结","单人行动","当局上限 30 分钟，免费出击。服务器按本局地图和种子布置物资。物资按格共享，拿走后他人不能再取同一件。","RaidSession"],
    ["refresh","地图","场地重置","八张地图可选或随机。六处入场点、十二处外围聚落和三处出口。每局重置建筑、容器和单位。","FieldPlan"],
    ...maps.map(m=>[m.id,"地图",m.name+"（"+m.size+" 区块）",
        m.advice+"核心条件为"+m.rule+"，固定收获"+m.reward+"。常开出口为"+m.gates[0].replace(" · ","的")+"。","FieldPlan、RaidObjective"]),
    ["exit","撤离","三处出口","绿环常开，站稳 15 秒。西电开启蓝色单柱，东电开启金色双柱，均需站稳 10 秒。离开后重新计时。","RaidMission"],
    ["loot","搜索","物资桶","主格立即揭示，后续格每隔 13 刻揭示一个。普通桶 2～3 件，中级桶 3 件，主控柜 3～4 件。重复开启不会重抽。","RaidCache"],
    ["control","搜索","主控区","按本图条件解锁主控柜和停机核心。取出原件才算完成，左右挪格不能推进。通电、主控柜和核心会引来增援。","RaidMission"],
    ["service","人物","调度站","图书管理员管仓库，制图师管出击，盔甲匠管补给。右键人物或柜台均可使用。","RaidGround"],
    ["guards","敌人","巡检员和哨兵","巡检员 14 点生命，近战追击。高压哨兵 12 点生命，持弓。场内敌人上限为 10 加上初始人数的两倍。","RaidGuards"],
    ["boss","敌人","首领与精英","每图有一名首领和两名精英。西台随首领倒下开启，东台需击败两名精英。每台一份遗物，需自己取走和撤离。","RaidThreat"],
    ["pulse","敌人","蓄力与打断","常规蓄力中，单人需对首领造成 9 点伤害、对精英造成 6 点伤害来打断。每多一人，要求分别增加 2 点和 1 点。","RaidOverseer"],
    ["guide","路线","五种个人指引","最近出口、外围巡检、接通一侧、停机取证、聚落寻珍。队友可分别选择。满袋或时间不足时优先指向出口。","RaidRoute"],
    ["survey","路线","聚落寻珍","取走两处聚落藏匣的原件后转向撤离。副格和重复取放不计进度，不单独发钱。","RaidMission"],
    ["blocks","工事","限点交互","第 8 格短斧只能拆指定封板。每图有 12 处深层铜矿和 20 个铜座，铜座上有其他单位时不能放置。","RaidFieldworks"],
    ["mining","工事","矿藏","每处消耗一把探层镐，生成矿藏和一个副格。矿藏揭开后仍需取出。","RaidCache"],
    ["odds","搜索","概率读法","搜获概率表前 3 列概率只看主格。后 4 列是把无人先取的整桶搜完后，该物品至少出现一次的概率。同一桶可以有多件不同物品。","RaidCache"],
    ["rolls","搜索","副格来源","普通桶、中级桶、主控柜和矿藏的首个副格都有机会出现道具，概率依次为 12%、30%、48% 和 25%。主控柜另有六分之一概率出武器或防具。","RaidCache"],
    ["pack","显示","资源包","纯原版客户端使用同版资源包，按原版箱子操作。安装模组的客户端使用模组面板。两边共用模型、物资、战斗和结算。","RaidArt"]
];
const tabs=[
    {
        name:"物品设计",table:"ExpeditionItems",key:"物品编号",edits:["拟改购入","拟改回收","修改意见","处理状态"],
        headers:["名称","类别","实际作用与数值","获取方式","买入战备点","回收战备点","携带位置","结算规则","物品编号","原版物品 ID","拟改购入","拟改回收","修改意见","处理状态","报价检查","物品外观"],
        widths:[165,109,384,287,120,120,200,186,139,216,110,110,338,119,166,116],
        rows:entries.map(t=>[t.name,t.type,t.effect,t.obtain,t.price,t.sale,t.carry,t.returnRule,t.id,t.icon,null,null,null,null,null,t.art]),
        fixed:2,editsAt:10,nums:[4,5,10,11],status:"N",notes:[0,2,3,6,7,9,12]
    },{
        name:"搜获概率",table:"ExpeditionLoot",key:"物品编号",edits:["修改意见","处理状态"],
        headers:["名称","类别","普通主格","中级主格","主控主格","固定来源","条件与口径","物品编号","修改意见","处理状态","普通全桶","中级全桶","主控全桶","矿藏全桶"],
        widths:[175,112,109,109,109,231,352,139,304,119,112,112,112,112],
        rows:entries.filter(t=>t.sale!==null).map(t=>[t.name,t.type,...t.chances.slice(0,3),t.core || "无",
            t.id==="blueprint"?"主控柜含直接抽取 12% 和纪念品池抽取 3.75%。":
            t.core?"每场该容器固定 1 份，主格概率另计。":
            t.id==="bandage"?"中级桶主格有 6% 概率，首个副格去重。":
            t.type==="战术道具"?"首个副格按道具池抽取，与首件去重。":
            t.type==="纪念品"?"探层镐凿开后从四种矿藏中抽取 1 件。":
            t.type==="零件"?"全桶概率含副格，同一桶物品不重复。":"主控柜有六分之一概率抽出一件武器或防具。",
            t.id,null,null,...t.whole]),
        fixed:2,editsAt:8,nums:[2,3,4,10,11,12,13],status:"J",notes:[0,5,6,8]
    },{
        name:"行动与场地",table:"ExpeditionRules",key:"规则编号",edits:["修改意见","处理状态"],
        headers:["主题","条目","当前规则","实现依据","规则编号","修改意见","处理状态"],
        widths:[104,200,507,190,139,328,116],
        rows:rules.map(([id,type,title,content,source])=>[type,title,content,source,id,null,null]),
        fixed:2,editsAt:5,nums:[],status:"G",notes:[1,2,3,5]
    },{
        name:"首领与精英",table:"ExpeditionGuards",key:"敌人编号",edits:["修改意见","处理状态"],
        headers:["场地","名称","类型","单人生命","每多一人","首个技能","后续技能","应对方法","固定遗物","敌人编号","修改意见","处理状态"],
        widths:[139,165,100,113,116,252,250,310,155,150,305,115],
        rows:combatants.map(t=>[t.map,t.title,t.boss?"首领":"精英",t.hp,t.more,t.first,t.second,t.mechanic,t.reward,t.id,null,null]),
        fixed:2,editsAt:10,nums:[3,4],status:"L",notes:[0,1,5,6,7,8,10]
    }
];

const col=i=>String.fromCharCode(65+i);
const prior=new Map();
if(args.prior) {
    const old=await SpreadsheetFile.importXlsx(await FileBlob.load(path.resolve(args.prior)));
    const summary=await old.inspect({kind:"sheet",include:"id,name",maxChars:1200});
    console.log(summary.ndjson);
    const previous=new Set(old.worksheets.items.map(s=>s.name));
    assert([...previous].every(name=>tabs.some(spec=>spec.name===name)),"额外工作表需人工合并，旧文件未修改");
    for(const spec of tabs) {
        if(spec.table==="ExpeditionGuards"&&!previous.has(spec.name)) continue;
        const src=old.worksheets.getItem(spec.name).getUsedRange(true);
        const [head,...body]=src.values;
        const ids=new Set(spec.rows.map(row=>row[spec.headers.indexOf(spec.key)]));
        const key=head.indexOf(spec.key);
        const seen=new Set();
        assert(key>=0 && spec.edits.every(name=>head.includes(name)),"旧表缺少编号或意见字段");
        for(const row of body) {
            const marker=spec.name+"/"+row[key];
            assert(!seen.has(marker),"旧表存在重复编号 "+marker+"，旧文件未修改");
            seen.add(marker);
            const feedback=spec.edits.map(name=>row[head.indexOf(name)]??null);
            if(!feedback.some(x=>x!==null && x!==""))continue;
            assert(ids.has(row[key])&&!prior.has(marker),"反馈不能匹配唯一编号 "+marker+"，旧文件未修改");
            prior.set(marker,feedback);
        }
    }
}
const workbook=Workbook.create({defaultFont:"Helvetica Neue"});
const family="Helvetica Neue";
const choices=["待讨论","拟采用","已实现","暂缓"];
const fillError={fill:"#FEE2E2",font:{bold:true,color:"#991B1B"}};
const formula = n=>`=IF(COUNTA(K${n}:L${n})=0,"",IF(COUNT(K${n}:L${n})<>COUNTA(K${n}:L${n}),"请输入数字",IF(OR(K${n}<0,L${n}<0,MOD(SUM(K${n}),1)<>0,MOD(SUM(L${n}),1)<>0),"请输入非负整数",IF(OR(AND(E${n}="",K${n}<>""),AND(F${n}="",L${n}<>"")),"核对交易方式",IF(AND(E${n}<>"",IF(L${n}="",F${n},L${n})>=IF(K${n}="",E${n},K${n})),"回收不低于购入","可评审")))))`;
const length=s=>Array.from(String(s??"")).reduce((w,c)=>w+(c.charCodeAt(0)<128?7.6:14.6),0);
function populate(spec) {
    const {name,headers,rows,widths,edits,editsAt:keyStart}=spec;
    const keys=rows.map(r=>r[headers.indexOf(spec.key)]);
    assert.equal(new Set(keys).size,keys.length,name+" 存在重复编号");
    assert.equal(widths.length,headers.length);
    assert(rows.every(row=>row.length===headers.length));
    const sheet=workbook.worksheets.add(name);
    sheet.showGridLines=true;
    const end=rows.length+1,last=col(headers.length-1);
    for(const row of rows) {
        const key=name+"/"+row[headers.indexOf(spec.key)];
        const values=prior.get(key);
        if(values) values.forEach((v,i)=>row[headers.indexOf(edits[i])]=v);
    }
    const area=sheet.getRange("A1:"+last+end);
    area.values=[headers,...rows];
    const table=sheet.tables.add("A1:"+last+end,true,spec.table);
    table.style="TableStyleLight1";
    table.showFilterButton=true;
    area.format.font={name:family,size:10,color:"#20353D"};
    area.format.verticalAlignment="center";
    area.format.horizontalAlignment="left";
    for(const [i,w] of widths.entries()) sheet.getRange(`${col(i)}1:${col(i)}${end}`).format.columnWidthPx=w;
    for (const i of spec.notes) sheet.getRange(`${col(i)}2:${col(i)}${end}`).format.wrapText=true;
    for(const [i,item] of rows.entries()) {
        const num=i+2, row=sheet.getRange(`A${num}:${last}${num}`);
        const lines=Math.max(1,...spec.notes.map(k=>String(item[k]??"").split("\n").reduce((s,t)=>s+Math.max(1,Math.ceil(length(t)/(widths[k]-22))),0)));
        row.format.rowHeightPx=Math.max(36,lines*21+12);
        row.format.fill=i%2?"#F2F7F7":"#FFFFFF";
    }
    const top=sheet.getRange("A1:"+last+"1");
    top.format.fill="#D7EDE8";
    top.format.font={name:family,size:10,bold:true,color:"#124E49"};
    top.format.rowHeightPx=38;
    top.format.horizontalAlignment="center";
    top.format.borders={bottom:{style:"thin",color:"#69A99F"}};
    const entry=sheet.getRange(`${col(keyStart)}2:${spec.status}${end}`);
    entry.format.fill="#FFF8E2";
    entry.format.font={name:family,size:10,color:"#6B4B0B"};
    sheet.getRange(`${col(keyStart)}1:${spec.status}1`).format.fill="#F8E3AC";
    sheet.getRange(`A2:A${end}`).format.font={name:family,size:10,bold:true,color:"#155855"};
    for(const k of spec.nums) {
        const nums=sheet.getRange(`${col(k)}2:${col(k)}${end}`);
        nums.format.horizontalAlignment="right";
        nums.setNumberFormat(spec.table==="ExpeditionLoot"?'0.00%"  ";-0.00%"  ";"—  "':'#,##0"  "');
        nums.format.borders={right:{style:"thin",color:"#D5E4E4"}};
    }
    const status=sheet.getRange(`${spec.status}2:${spec.status}${end}`);
    status.dataValidation={rule:{type:"list",values:choices}};
    status.format.horizontalAlignment="center";
    for(const [i,paint] of ["#FFF1CC","#DEEBFD","#DDF3E4","#E8E9EC"].entries()){
        status.conditionalFormats.addCustom(`=${spec.status}2="${choices[i]}"`,{fill:paint});
    }
    if(spec.table==="ExpeditionItems"){
        sheet.getRange("K2:L"+end).dataValidation={rule:{type:"whole",operator:"greaterThanOrEqual",formula1:0}};
        const check=sheet.getRange("O2:O"+end);
        check.formulas=rows.map((_,i)=>[formula(i+2)]);
        check.conditionalFormats.addCustom('=AND(O2<>"",O2<>"可评审")',fillError);
    }
    sheet.freezePanes.freezeRows(1);
    sheet.freezePanes.freezeColumns(spec.fixed);
}
for(const tab of tabs)populate(tab);
workbook.worksheets.setActiveWorksheet(tabs[0].name);
workbook.recalculate();
await fs.mkdir(path.dirname(target),{recursive:true});
const exportFile=await SpreadsheetFile.exportXlsx(workbook);
await exportFile.save(target);
const saved=await SpreadsheetFile.importXlsx(await FileBlob.load(target));
const scan=await saved.inspect({kind:"match",searchTerm:"#REF!|#DIV/0!|#VALUE!|#NAME\\?|#N/A|#NUM!|#NULL!|#SPILL!|#CALC!",options:{useRegex:true,maxResults:30},summary:"formula error scan"});
console.log(scan.ndjson.slice(0,300));
for (const [index,spec] of tabs.entries()){
    const sheet=saved.worksheets.getItemAt(index);
    assert.equal(sheet.name,spec.name);
    const last=col(spec.headers.length-1),end=spec.rows.length+1;
    const block=sheet.getRange("A1:"+last+end);
    const [header,...rows]=block.values;
    assert.deepEqual(header,spec.headers);
    for(const [i,row] of spec.rows.entries()){
        for(const [k,v] of row.entries()){
            if(index===0 && k===14) continue;
            const actual=rows[i][k]??null;
            if(typeof v==="number")assert(Math.abs(actual-v)<1e-9);
            else assert.equal(actual,v);
        }
    }
    if(!index){
        const formulas=sheet.getRange("O2:O"+end).formulas.flat();
        formulas.forEach((f,i)=>assert.equal(f,formula(i+2)));
    }
    const check=await saved.inspect({kind:"table",range:sheet.name+"!A1:"+last+"4",include:"values,formulas",tableMaxRows:4,tableMaxCols:8,maxChars:850});
    console.log(sheet.name,end-1,check.ndjson.slice(0,130));
    if(args.proof) {
        await fs.mkdir(args.proof,{recursive:true});
        const ranges=index===0?["A1:H9","I1:P8","A58:H66","A125:H133"]:index===1?["A1:N7","A96:N101"]:index===2?["A1:G9","A16:G25"]:["A1:L6","A13:L17"];
        for(const [j,range] of ranges.entries()) {
            const blob=await saved.render({sheetName:sheet.name,range,scale:1,format:"png"});
            await fs.writeFile(path.join(args.proof,`sheet-${index}-${j}.png`),new Uint8Array(await blob.arrayBuffer()));
        }
    }
}
const firstSheet=saved.worksheets.getItemAt(0);
if(args.test){
    for(const [cell,pair,want] of [[2,[100,150],"回收不低于购入"],[2,[450,0],"可评审"],[2,[null,null],""],[2,[0,null],"回收不低于购入"],[entries.length+1,[null,12],"核对交易方式"]]){
        firstSheet.getRange(`K${cell}:L${cell}`).values=[pair];
        saved.recalculate();
        assert.equal(firstSheet.getRange("O"+cell).values[0][0]??"",want);
    }
    if(args.proof && !args.prior) {
        const initial=firstSheet.getRange("A2:N3");
        const entries=initial.values;
        entries[0].splice(10,4,420,0,"保留意见","待讨论");
        initial.values=entries.reverse();
        saved.worksheets.getItemAt(1).getRange("I5:J5").values=[["核对概率","暂缓"]];
        saved.worksheets.getItemAt(2).getRange("F5:G5").values=[["核对首撤","拟采用"]];
        saved.worksheets.getItemAt(3).getRange("K5:L5").values=[["核对蓄力","待讨论"]];
        saved.recalculate();
        const fixture=await SpreadsheetFile.exportXlsx(saved);
        await fixture.save(path.join(args.proof,"feedback-test.xlsx"));
    }
}
console.log("Reopened",target,"feedback rows",prior.size);
