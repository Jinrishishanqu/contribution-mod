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
    ["proc","战斗","武器触发","命中特效至少间隔 12 游戏刻。近战核对本局手持武器，远程核对射出这支箭的武器。炽铁斧、锚钩和风痕刃另有右键动作。","RaidCombat"],
    ["effect","战斗","效果单位","按每秒 20 游戏刻换算。2 点生命为 1 颗心。伤害数值为结算护甲和抗性前的基础值。","RaidCombat"],
    ["tools","配装","临用与消耗","道具占第 4、5 格。行动终端可把搜到的道具移到第 6 格临用。成功使用时扣除一次性用品，复用异能则按冷却限制使用。","RaidToolbelt"],
    ["bag","搜索","携行袋","一般 10 件，勘探装 14 件。Shift 快取或点选交换。满袋可放回、交换或丢弃。关闭容器会撤销未完成的拿取。","RaidLootMenu"],
    ["party","集结","多人队伍","2 至 6 人。合作共同入场，争夺分散入场。准备有效 2 分钟，成员变动需重新确认。","RaidParties"],
    ["solo","集结","单人行动","当局上限 30 分钟，免费出击。服务器按本局地图和种子布置物资。物资按格共享，拿走后他人不能再取同一件。","RaidSession"],
    ["refresh","地图","场地重置","八张地图可选或随机。六处入场点、十二处外围聚落和三处出口。每局重置建筑、容器和单位。","FieldPlan"],
    ...maps.map(m=>[m.id,"地图",m.name+"（"+m.size+" 区块）",
        m.advice+"前哨运输箱主格为"+m.kit+"，可用来"+m.use+"。核心条件为"+m.rule+"，固定收获"+m.reward+"。常开出口为"+m.gates[0].replace(" · ","的")+"。","FieldPlan\nRaidPart\nRaidObjective"]),
    ["exit","撤离","三处出口","绿环常开，站稳 15 秒。西电开启蓝色单柱，东电开启金色双柱，均需站稳 10 秒。离开后重新计时。已用撤离存根时，同一绿垫累计可离开 5 秒，离垫期间不增加进度。","RaidMission"],
    ["loot","搜索","物资桶","主格立即揭示，后续格每隔 13 刻揭示一个。普通桶 2～3 件，中级桶 3 件，主控柜 3～4 件。重复开启不会重抽。","RaidCache"],
    ["control","搜索","主控区","按本图条件解锁主控柜和停机核心。取出原件才算完成，左右挪格不能推进。通电、主控柜和核心会引来增援。先用旁路接线，可免去自己下次通电的增援。","RaidMission"],
    ["service","人物","调度站","图书管理员管仓库，制图师管出击，盔甲匠管补给。右键人物或柜台均可使用。","RaidGround"],
    ["guards","敌人","巡检员和哨兵","巡检员 14 点生命，近战追击。高压哨兵 12 点生命，持弓。场内敌人上限为 10 加上初始人数的两倍。","RaidGuards"],
    ["boss","敌人","首领与精英","每局从同图 3 位首领抽 1 位，8 种精英抽 2 种，分别守两处电源。首领决定西台遗物。两名精英均倒下才开东台，同图固定一件。需取走并撤离。","RaidThreat"],
    ["pulse","敌人","蓄力与打断","每次蓄力单独累计伤害。首领单人需 7 至 11 点，精英需 6 至 9 点。按开战人数计算，详见首领与精英表。","RaidOverseer"],
    ["guide","路线","五种个人指引","最近出口、外围巡检、接通一侧、停机取证、聚落寻珍。队友可分别选择。满袋或时间不足时优先指向出口。","RaidRoute"],
    ["survey","路线","聚落寻珍","取走两处聚落藏匣的原件后转向撤离。副格和重复取放不计进度，不单独发钱。","RaidMission"],
    ["blocks","工事","限点交互","第 8 格短斧只能拆指定封板。每图有 12 处深层铜矿和 20 个铜座，铜座上有其他单位时不能放置。","RaidFieldworks"],
    ["mining","工事","矿藏","探层镐可先右键勘察，精采消耗一把，保留副格。液压开矿只出矿物，会发光 6 秒并引来守卫。两种都要打开矿桶取物。","RaidCache"],
    ["odds","搜索","概率读法","搜获概率表前 3 列概率只看主格。后 4 列是把无人先取的整桶搜完后，该物品至少出现一次的概率。不计前哨运输箱。矿藏按探层镐精采计算。","RaidCache"],
    ["rolls","搜索","副格来源","普通桶、中级桶、主控柜和矿藏的首个副格都有机会出现道具，概率依次为 12%、30%、48% 和 25%。主控柜另有六分之一概率出武器或防具。","RaidCache"],
    ["armor","配装","防具动作","潜行右键第 9 格行动终端，发动已装备的防具能力。普通右键开携行袋。重装甲、灯医褂和防火装的支援效果只惠及合作队友。","RaidOutfit"],
    ["parts","搜索","现场改装","打开行动终端，点携行袋里的零件，确认消耗一件。冷却 2 秒。失败保留，没用的可撤离入仓。每种用途对应五种零件。","RaidWorkshop"],
    ["station","地图","前哨运输箱","各图六处前哨的运输箱有固定主格，副格随机。主建筑内的运输箱仍随机抽取。","RaidPart"],
    ["crossing","路线","空中与折页","雨冠、绯灯和熔芯的藏匣中有些在楼上。书库在紫色折页台潜行右键可去配对书廊，冷却 20 秒。","FieldDistricts"],
    ["tactics","敌人","反击时机","基础间隔从收招起算。半血、追缉、撞停等会改变间隔。只有未被打断的招式才会落地。反制次数不另发战备点。","RaidOverseer"],
    ["hit","敌人","命中位置","近战与箭矢对准眼、胸或主壳。角尖、翼尖和尾部只是动作部件。普通近战有短前摇，可横移离开或绕到身后。","RaidBody"],
    ["reply","敌人","提示与动作","危险区先亮起，再按原版操作避伤。雷蛙的低鼓要起跳，花鼓阵要落地潜行。眠蛾看最后一秒是否站稳，提饵鱼看结算时是否背对它。","RaidResponse"],
    ["residue","敌人","地面余波","当心旧火池复燃、墨池削弱与荆棘减速。护身纸符只挡命中的蓄力技，不挡普通近战和地面余波。","RaidRemnant"],
    ["name","显示","行动物品","名称使用物品名组件，保留玩家在铁砧设置的自定义名字。行动终端底材为纸，加载指针模型并追踪导航目标。","RaidGear"],
    ["pack","显示","资源包","纯原版客户端使用同版资源包，按原版箱子操作。安装模组的客户端使用模组面板。两边共用模型、物资、战斗和结算。","RaidArt"]
];
function wrapTactic(text) {
    if (text.length<=21) return text;
    const split=[...text.matchAll(/[，。]/g)].map(m=>m.index+1)
        .filter(i=>i>=5 && i<=text.length-5)
        .sort((a,b)=>Math.abs(text.length/2-a)-Math.abs(text.length/2-b))[0];
    return split ? text.slice(0,split)+"\n"+text.slice(split) : text;
}
const action=text=>text.replace("）。","）\n");
const tabs=[
    {
        name:"物品设计",table:"ExpeditionItems",key:"物品编号",edits:["拟改购入","拟改回收","修改意见","处理状态"],
        headers:["名称","类别","实际作用与数值","获取方式","买入战备点","回收战备点","携带位置","结算规则","物品编号","原版物品 ID","拟改购入","拟改回收","修改意见","处理状态","报价检查","物品外观"],
        widths:[165,109,384,287,120,120,200,186,139,216,110,110,338,119,166,116],
        rows:entries.map(t=>[t.name,t.type,t.effect,t.obtain,t.price,t.sale,t.carry,t.returnRule,t.id,t.id==="guide"?"paper":t.icon,null,null,null,null,null,t.art]),
        fixed:2,editsAt:10,nums:[4,5,10,11],status:"N",notes:[0,2,3,6,7,9,12]
    },{
        name:"搜获概率",table:"ExpeditionLoot",key:"物品编号",edits:["修改意见","处理状态"],
        headers:["名称","类别","普通主格","中级主格","主控主格","固定来源","条件与口径","物品编号","修改意见","处理状态","普通全桶","中级全桶","主控全桶","矿藏全桶"],
        widths:[175,112,109,109,109,231,352,139,304,119,112,112,112,112],
        rows:entries.filter(t=>t.sale!==null).map(t=>[t.name,t.type,...t.chances.slice(0,3),t.core || (t.transport ? t.transport+"前哨运输箱" : "无"),
            t.id==="blueprint"?"主控柜含直接抽取 12% 和纪念品池抽取 3.75%。":
            t.guard?"该首领在本图有三分之一机会出场。击败后西台可取一件。":
            t.core.endsWith("双精英东台")?"击败两名当值精英后，东台可取一件。":
            t.core?"每场该容器固定 1 份，主格概率另计。":
            t.transport?"六处前哨各有一件，所列概率仅适用于其他容器。":
            t.id==="bandage"?"中级桶主格有 6% 概率，首个副格去重。":
            t.type==="战术道具"?"首个副格按道具池抽取，与首件去重。":
            t.type==="纪念品"?"开矿时从四种矿藏中抽取 1 件，液压开矿也保留该格。":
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
        headers:["场地","名称","类型","单人生命","每人增血","第一招","第二招或独守","应对方法","本局遗物","敌人编号","修改意见","处理状态","蓄力秒数","基础间隔秒数","单人打断伤害","每人追加伤害","追击方式","动作部件数"],
        widths:[139,165,100,113,116,252,250,355,155,150,305,115,115,142,145,145,139,131],
        rows:combatants.map(t=>[t.map,t.title,t.boss?"首领":"精英",t.hp,t.more,action(t.first),action(t.second),wrapTactic(t.mechanic),t.reward,t.id,null,null,t.windup/20,t.cooldown/20,t.pressure,t.boss?2:1,t.pace,t.parts]),
        fixed:2,editsAt:10,nums:[3,4,12,13,14,15,17],status:"L",notes:[0,1,5,6,7,8,10]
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
        if(spec.table==="ExpeditionGuards" && (k===12 || k===13)) nums.setNumberFormat('0.00"  "');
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
        const ranges=index===0?["A1:H9","I1:P8","A58:H66","A125:H133","A141:H149"]:index===1?["A1:N7","A96:N101","A131:N141"]:index===2?["A1:G9","A16:G25","A34:G48"]:["A1:L6","A43:L48","H1:R9","H80:R89"];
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
