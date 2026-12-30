import fs from 'node:fs/promises';
import path from 'node:path';
import { mediaKey } from './wiki-media.mjs';
import { displayName, conditionDescriptions } from './wiki-editorial.mjs';

// Derive catalog details from shipped data, not the historical datapack prototype.
export async function gameContent(root) {
  const media = JSON.parse(await fs.readFile(path.join(root, 'documentation/source/site/media.json'), 'utf8'));
  const resources = path.join(root, 'code/src/main/resources/data/contribution');
  const names = JSON.parse(await fs.readFile(path.join(root, 'documentation/source/site/names.json'), 'utf8'));
  const name = value => {
    if (Array.isArray(value)) return value.map(name).join(' / ');
    if (typeof value === 'object' && value) return name(value.item ?? value.id ?? value.tag ?? JSON.stringify(value));
    if (value === '#minecraft:logs') return '任意原版原木标签物品（含去皮原木、木头及菌柄）';
    return displayName(names[value] ?? String(value ?? '无'));
  };
  const text = value => displayName(typeof value === 'string' ? value : value?.text ?? value?.translate ?? JSON.stringify(value ?? ''));
  const code = value => ({type: 'code', language: 'json', text: JSON.stringify(value, null, 2)});
  const table = (columns, rows) => ({type: 'table', columns, rows});
  const paragraph = text => ({type: 'p', text});
  async function walk(directory) {
    const entries = await fs.readdir(directory, {withFileTypes: true});
    const nested = await Promise.all(entries.map(entry => entry.isDirectory() ? walk(path.join(directory, entry.name)) : [path.join(directory, entry.name)]));
    return nested.flat().filter(file => file.endsWith('.json')).sort();
  }
  const categories = [
    {
      id:'recipes-basics', title:'基础配方', prefix:'',
      intro:'制作珊瑚块、箱子、木棍和红石元件，或用已有的鞘翅、海洋之心再做一件。',
      use:'打开工作台，按图摆放材料，图中的空位要留空。图案可以整体平移或左右翻转。材料表按制作一次计算。'
    },
    {
      id:'recipes-wings', title:'添翼配方', prefix:'wings/',
      intro:'给七种材质的胸甲加上鞘翅，穿在胸部槽就能滑翔。',
      use:'在锻造台从左到右放下界合金升级锻造模板、要穿的胸甲和鞘翅。取走成品会消耗模板和鞘翅。要做带翅膀的马克六型、纳米或量子胸甲，请看[主题盔甲配方](page:recipes-armor)。',
      note:'添翼保留胸甲的附魔、已损耗的耐久、染色和纹饰。起飞前检查剩余耐久。飞行时「耐久」附魔按工具规则生效，受击时按盔甲规则生效。'
    },
    {
      id:'recipes-reinforcement', title:'强化配方', prefix:'reinforcement/',
      intro:'保留原装备的材质、附魔和皮肤，获得下界合金装备的耐久上限和战斗属性。',
      use:'锻造台左格放下界合金升级锻造模板，中格放想保留的装备，右格放同类下界合金成品。强化金镐要消耗一把下界合金镐，只放下界合金锭无法强化。模板也会消耗。',
      note:'成品会标出「下界合金强化」，名称和皮肤沿用中格装备。镐、斧、锹、锄的采集等级升到下界合金级，挖掘速度与修复材料仍由原材质决定。下表中的攻击修正还要加上玩家的基础值。'
    },
    {
      id:'recipes-armor', title:'主题盔甲配方', prefix:'armor/',
      intro:'制作马克六型、纳米或量子盔甲。每套有四件普通部件，胸甲另有能滑翔的翼装款。',
      use:'先选主题材料。马克六型用铁锭，纳米用恶魂之泪，量子用末影珍珠。普通款把材料和下界合金盔甲放入任意两个合成格，翼装款则用锻造台，左格放主题材料。',
      note:'更换主题会保留原装备的战斗属性、附魔和已损耗的耐久。给已添翼的胸甲换成普通主题后仍能滑翔。想让翅膀也显示出来，请选标题带「翼装」的配方。'
    },
    {
      id:'recipes-hats', title:'帽子配方', prefix:'hats/',
      intro:'用皮革帽子和造型物品制作变形帽子，或用下界合金头盔和金锭制作王冠。',
      use:'把线放入锻造台左格，头盔或帽子放中格，造型物品放右格。取走成品会消耗线和造型物品。把成品放进头部槽，防护属性沿用中格装备。',
      note:'王冠列在「金锭外观帽子」下。戴好后如果造型没有显示，请检查[外观资源包](page:resourcepack)。'
    },
    {
      id:'recipes-special', title:'特殊道具配方', prefix:'special',
      intro:'用公示喇叭向全服展示副手物品，或用哑炮播放苦力怕的点燃声。',
      use:'在工作台按图摆放材料。两种道具每次使用都会消耗 1 个，使用方法和冷却时间见下方。展示示例见[特殊道具](page:special-items)。'
    },
  ];

  const craftingTips = {
    chest_from_logs:'用原木围一圈，中间留空，一次取出 4 个箱子。可以混用不同树种的原木。',
    sticks_from_logs:'任意一列上下相邻放两块原木，得到 16 根木棍。背包里的四格合成栏也能放下。',
    dropper_from_cobbled_deepslate:'最下排中间放红石粉，正中央留空。石料要用开采得到的深板岩圆石。',
    dispenser_from_dropper:'把投掷器放在弓形图案中央。三根线排在同一侧，无需先做弓。',
    heart_of_the_sea:'中心的海洋之心也会消耗。取出 2 个后，可以留下 1 个继续复制。',
    elytra:'结果槽里只有新做的鞘翅。取走后再收好中央返还的原件，原件保留名称和附魔。两件都只剩 1 点耐久，先修好再飞。',
    dud:'取走 8 个哑炮后记得收回空桶。手持哑炮使用 0.1 秒会发出点燃声，没有爆炸或方块破坏。冷却 1 秒。',
    speaker:'先把要展示的物品拿在副手，再用主手使用喇叭 0.2 秒。副手空着也会消耗喇叭，下一次使用要等 10 秒。'
  };

  function reinforcementStats(components) {
    const labels = {
      'minecraft:attack_damage':'攻击伤害修正', 'minecraft:attack_speed':'攻击速度修正',
      'minecraft:armor':'护甲', 'minecraft:armor_toughness':'盔甲韧性', 'minecraft:knockback_resistance':'击退抗性'
    };
    const stats = [['耐久上限', String(components['minecraft:max_damage'])]];
    const speed = components['minecraft:tool']?.rules.find(rule => rule.speed !== undefined)?.speed;
    if (speed !== undefined) stats.push(['适用方块挖掘速度', String(speed)]);
    for (const {type, amount} of components['minecraft:attribute_modifiers']) {
      const rounded = Number(amount.toFixed(6));
      const sign = amount > 0 && type.startsWith('minecraft:attack_') ? '+' : '';
      stats.push([labels[type], `${rounded === amount ? '' : '约 '}${sign}${rounded}`]);
    }
    return table(stats.map(([label])=>label), [stats.map(([,value])=>value)]);
  }
  const recipes = [];
  for (const file of await walk(path.join(resources, 'recipe/items'))) {
    const data = JSON.parse(await fs.readFile(file, 'utf8'));
    const local = path.relative(path.join(resources, 'recipe/items'), file).replaceAll('\\', '/').slice(0, -5);
    const id = 'contribution:items/' + local;
    const special = ['speaker','dud'].includes(local);
    const category = special ? categories[5] : categories.find(item => item.prefix && local.startsWith(item.prefix)) ?? categories[0];
    const result = data.result;
    const display = text(result.components?.['minecraft:item_name'] ?? names[result.id] ?? result.id);
    const title = category.id === 'recipes-hats' ? `${name(data.addition)}外观帽子（${name(data.base)}底材）` : display + (local.startsWith('reinforcement/') ? ' · 强化' : local.startsWith('wings/') ? ' · 添翼' : '');
    const blocks = [];
    if (data.type === 'minecraft:crafting_shaped') {
      const pattern = [...data.pattern];
      while (pattern.length < 3) pattern.push('');
      blocks.push({type:'recipe', pattern:pattern.map(row => row.padEnd(3, ' ')), key:Object.fromEntries(Object.entries(data.key).map(([symbol, value]) => [symbol, name(value)])), keyImages:Object.fromEntries(Object.entries(data.key).map(([symbol,value]) => [symbol,mediaKey(value)])), resultIcon:mediaKey(result), count:result.count ?? 1, result:`${display} × ${result.count ?? 1}`});
      const quantities = new Map();
      for (const symbol of data.pattern.join('')) if (symbol !== ' ') quantities.set(symbol, (quantities.get(symbol) ?? 0) + 1);
      blocks.push(table(['材料','数量'], [...quantities].map(([symbol, count]) => [name(data.key[symbol]), String(count)])));
    } else if (data.type === 'minecraft:smithing_transform') {
      blocks.push({type:'recipe',mode:'smithing',inputs:[data.template,data.base,data.addition].map(value => ({key:mediaKey(value),label:name(value)})),resultIcon:mediaKey(result),count:result.count ?? 1,result:display});
      blocks.push(table(['锻造槽','材料','数量'], [['左格 · 模板',name(data.template),'1'],['中格 · 基底',name(data.base),'1'],['右格 · 附加材料',name(data.addition),'1']]));
    } else if (data.type === 'minecraft:crafting_transmute') {
      blocks.push({type:'recipe',mode:'transmute',inputs:[data.input,data.material].map(value => ({key:mediaKey(value),label:name(value)})),resultIcon:mediaKey(result),count:result.count ?? 1,result:display});
      blocks.push(table(['无序合成材料','数量'], [[name(data.input),'1'],[name(data.material),'1']]));
    } else throw new Error(`Undocumented recipe type ${data.type}: ${id}`);
    if (craftingTips[local]) blocks.push(paragraph(craftingTips[local]));
    if (local.endsWith('_coral_block')) blocks.push(paragraph('在背包或工作台的 2×2 格内各放一个同种活珊瑚。珊瑚扇、失活珊瑚和其他种类不能混用。'));
    if (local.startsWith('reinforcement/')) blocks.push(reinforcementStats(result.components));
    if (local.startsWith('wings/')) blocks.push(paragraph(`添翼后耐久上限为 ${result.components['minecraft:max_damage']}。确认物品说明里有「添翼」，再把胸甲穿进胸部槽。`));
    if (local.endsWith('_winged')) blocks.push(paragraph(`左格要放${name(data.template)}。取走成品会消耗这份材料和鞘翅。穿上后可见主题翅膀，也能滑翔。`));
    if (local === 'hats/crown') blocks.push(paragraph('这款帽子的造型是王冠，制作时需要下界合金头盔。'));
    if (result.components) blocks.push({type:'details',title:'查看成品的属性与组件',blocks:[code(result.components)]});
    blocks.push({type:'details',title:'查看配方标识符与原始数据',blocks:[
      table(['配方标识符','成品物品标识符'],[[`\`${id}\``,`\`${result.id}\``]]),code(data)
    ]});
    names[id] = title;
    recipes.push({id,category:category.id,section:{id:'recipe-'+local.replaceAll('/','-'),title:title+(local.endsWith('_winged')?' · 翼装':''),blocks}});
  }
  const pages = categories.map(category => ({
    id:category.id, title:category.title, summary:category.intro,
    sections:[
      {id:'使用说明',title:'制作',blocks:[category.use,category.note].filter(Boolean).map(paragraph)},
      ...recipes.filter(item => item.category === category.id).map(item => item.section)
    ]
  }));
  const categoryImages = {'recipes-basics':'minecraft:elytra','recipes-wings':'model:contribution:winged/diamond','recipes-reinforcement':'minecraft:netherite_pickaxe','recipes-armor':'model:contribution:armor/nano_chestplate','recipes-hats':'model:minecraft:anvil','recipes-special':'model:contribution:speaker'};
  pages.unshift({
    id:'recipes',title:'配方目录',
    summary:`按想做的物品查找 ${recipes.length} 个配方。每张图都标出材料位置，下面列出做一次需要的数量。`,
    sections:[{id:'分类入口',title:'按类别查找',blocks:[
      {type:'cards',columns:2,items:categories.map(category=>({
        page:category.id, title:category.title, image:categoryImages[category.id],
        text:`${recipes.filter(recipe=>recipe.category===category.id).length} 个配方。${category.intro}`
      }))},
      paragraph('配方书里找不到时，先关闭「仅显示可合成」筛选，再按图摆放。工作台要留出图中的空格，锻造台要分清左格的模板和中格要保留的装备。'),
      paragraph('服务器可以用数据包调整配方。如果材料齐全仍没有结果，展开配方下方的数据，把标识符和槽位截图交给管理员核对。装备的使用方法见[物品与装备](page:items)。')
    ]}]
  });
  const triggers = {
    location:'检查玩家所在位置',bred_animals:'动物繁殖并产下幼体',player_killed_entity:'玩家击杀目标',
    player_hurt_entity:'玩家对目标造成伤害',entity_hurt_player:'玩家受到伤害',entity_killed_player:'玩家被击杀',
    lightning_strike:'附近发生雷击',inventory_changed:'背包或装备栏发生变化',item_durability_changed:'物品耐久发生变化',
    placed_block:'玩家放置方块',using_item:'玩家正在使用物品',player_interacted_with_entity:'玩家与生物交互',
    any_block_use:'玩家与方块交互',recipe_crafted:'玩家完成配方并取出结果'
  };
  const advancementTips = {
    root:'进入世界后，游戏会自动检查位置并开启这一页进度。无需先合成物品。',
    'bred/bred_blue_axolotl':'让两只成年美西螈繁殖。进度检查新生幼体的颜色，抓到一只蓝色美西螈不会触发。',
    'bred/bred_cow':'给两头成年牛分别喂小麦，等小牛出生。捡到牛掉落的物品或带回一头小牛都不算繁殖。',
    'combat/come_see_conquer':'最后一击要由你直接打出。用箭或让机关补上最后一击，都不符合近战要求。',
    'combat/glory_of_the_past':'一次直接攻击要让目标实际受到至少 36.5 点伤害。多次攻击不会累加，使用箭等弹射物也不算。',
    'combat/kill_horse':'目标必须是已驯服的马。先确认马的归属，避免误伤其他玩家的坐骑。',
    'combat/odm_kill':'在击杀的一刻同时满足三项要求。保持滑翔，移动速度至少为 30，主手和副手各拿一把剑。用烟花火箭加速后，记得把手里的火箭换回剑。',
    'combat/shoot_offground_mob':'箭命中时，目标需要离开地面。可以瞄准跃起或正在下落的生物，注意箭飞到目标所需的时间。',
    'combat/super_shot':'末影龙需要从同一箭实际受到至少 200 点伤害。连续射中多箭不能合并计算。',
    'danger/evaporation':'熔岩造成伤害时，你所在的方块必须是水。离开熔岩后带着火焰跳进水里，只受到燃烧伤害时不会完成。',
    'danger/hit_wall':'一次滑翔撞墙要实际受到至少 20 点伤害。落地摔伤和连续几次轻微碰撞都不计入这一次。',
    'danger/hurt_in_the_void':'受到虚空伤害时还要达到指定深度。主世界要求 Y ≤ −129，下界和末地要求 Y ≤ −65。尝试前先存好贵重物品。',
    'danger/knockdown_boar':'击败你的最后一下要来自疣猪兽。被撞下高处后摔死，致命伤害来源就变了。',
    'danger/superconduction':'雷击发生时，脚下所在的方块必须是细雪，落雷点离你最多 3 格。站在旁边的普通雪地上无法触发。',
    'danger/warden_sonic':'致命伤害必须来自监守者的音爆。近战攻击或被击退后摔落都不满足条件。',
    'discovery/border':'查看坐标。X、Z 坐标中任意一项的绝对值至少为 29,999,920 即可。服务器若缩小了世界边界，抵达可见边界时可能仍达不到这个坐标。',
    'discovery/robbery':'进入自然生成的村庄结构范围。只有村民、床和工作站的自建村庄无法满足结构条件。',
    'discovery/use_spyglass':'手持望远镜并按住使用键进入望远视野，观察方向和目标不限。',
    'gain/break_pickaxe':'把下界合金镐最后 1 点耐久用完。经过下界合金强化的金镐仍算金镐，无法替代。',
    'gain/csu_server':'把烤马铃薯取到自己的背包。放在熔炉结果槽或箱子里时，游戏还没有检查到你的背包变化。',
    'gain/wear_head':'把玩家头颅戴进头部槽。确认用的是玩家头颅，其他生物的头无法替代。获取办法见[特殊道具](page:special-items)。',
    'operate/arcadia':'在 X 或 Z 的绝对值至少为 100,000 的位置放置一个方块。检查的是新方块所在的位置，两轴距离不会相加。',
    'operate/declaration_of_independence':'在告示牌正面或背面的第一行输入上方引号内的原文，省去引号。主手拿荧光墨囊，对写好文字的那一面使用。',
    'operate/place_comparator':'在能支撑比较器的方块上亲手放置一个红石比较器。放好就算完成，无需接线或通电。',
    'operate/tnt_dupe':'先放黏液块和珊瑚扇，为炸药留出一格。最后放下的炸药必须有两个面分别贴着它们，斜角不算。失活珊瑚扇也可以，无需点燃炸药。',
    'sheep/jeb_':'用铁砧把命名牌改名为 `jeb_`，再拿它对羊使用。检查三个小写字母和末尾下划线，前后不要加空格。',
    'upgrade/add_wing':'把带滑翔能力的胸甲放入背包。可以按[添翼配方](page:recipes-wings)制作，也可做一件[主题翼装](page:recipes-armor)。单独的鞘翅不算胸甲。'
  };
  const conditions = conditionDescriptions(names);
  const conditionRows = conditions.rows;
  const advancements = [];
  let hiddenCount = 0;
  for (const file of await walk(path.join(resources, 'advancement'))) {
    const data = JSON.parse(await fs.readFile(file,'utf8'));
    if (!data.display) {hiddenCount++;continue;}
    const id = 'contribution:' + path.relative(path.join(resources,'advancement'),file).replaceAll('\\','/').slice(0,-5);
    const blocks = [{type:'illustration',key:mediaKey(data.display.icon),label:text(data.display.title),text:text(data.display.description)}];
    const requirements = data.requirements ?? Object.keys(data.criteria).map(key => [key]);
    const local = id.slice('contribution:items/'.length);
    if (advancementTips[local]) blocks.push(paragraph(advancementTips[local]));
    const recipeCriteria = Object.values(data.criteria).every(criterion => criterion.trigger === 'minecraft:recipe_crafted');
    if (recipeCriteria && requirements.length === 1) {
      const example = name(data.criteria[requirements[0][0]].conditions.recipes);
      blocks.push(paragraph(`在 ${requirements[0].length} 个[强化配方](page:recipes-reinforcement)中任选一个，例如「${example}」。在锻造台亲手取走成品才算完成，拿到别人做好的装备不会触发。`));
    } else if (local === 'sheep/sheep_village') {
      const colors = Object.values(data.criteria).map(c => c.conditions.entity.predicate['minecraft:components']?.['minecraft:sheep/color']).filter(Boolean);
      blocks.push(paragraph(`共 ${requirements.length} 项，全部完成才会解锁。分别与每种颜色的羊成功交互一次，另外还要用名为 \`jeb_\` 的命名牌给羊命名。可以分次完成。`));
      blocks.push(table(['逐项核对','需要完成的交互'],[
        ['羊毛颜色', colors.map(conditions.value).join('、')],
        ['命名', '对羊使用 `jeb_` 命名牌，注意末尾的下划线']
      ]));
    } else if (requirements.length !== 1 || requirements[0].length !== 1) {
      blocks.push(paragraph(`共 ${requirements.length} 组，每组完成一项即可。所有组都完成后解锁进度。`));
    }
    const color = Object.values(data.criteria).find(criterion => criterion.conditions?.entity?.predicate?.['minecraft:components']?.['minecraft:sheep/color'] && criterion.conditions?.item);
    if (color) blocks.push(paragraph(`拿${name(color.conditions.item.items)}给羊染色。系统会同时核对羊毛颜色（${conditions.value(color.conditions.entity.predicate['minecraft:components']['minecraft:sheep/color'])}）和使用的染料。`));
    const checks = [];
    for (const [key, criterion] of Object.entries(data.criteria)) {
      const constraint = criterion.conditions ?? {};
      const blocksForCondition = [paragraph(triggers[criterion.trigger.replace('minecraft:','')] ?? `触发事件为 \`${criterion.trigger}\``)];
      if (Object.keys(constraint).length) blocksForCondition.push(table(['要求','条件'],conditionRows(constraint)));
      const memberships = requirements.flatMap((group, i) => group.includes(key) ? [`第 ${i+1} 组 · 选项 ${group.indexOf(key)+1}`] : []);
      checks.push({type:'subsection',title:requirements.length === 1 && requirements[0].length === 1 ? '操作与条件' : memberships.join('、'),blocks:blocksForCondition});
    }
    blocks.push({type:'details',title:'逐项核对判定条件',blocks:checks});
    if (data.rewards) blocks.push(table(['奖励','内容'],conditionRows(data.rewards).map(([label,value])=>[label.replace(/^完成配方/,'解锁配方'),value])));
    blocks.push({type:'details',title:'查看进度标识符与原始数据',blocks:[
      table(['项目','内容'],[
        ['进度标识符',`\`${id}\``],
        ['上级进度',data.parent ? `\`${data.parent}\`` : '无（根节点）'],
        ['显示类型',{task:'普通进度',goal:'目标',challenge:'挑战'}[data.display.frame] ?? '普通进度'],
        ['隐藏',data.display.hidden ? '是' : '否']
      ]),code(data)
    ]});
    advancements.push({title:text(data.display.title),blocks});
  }
  pages.push({
    id:'advancement-details',title:'进度条件',
    summary:`「更多乐趣」有 ${advancements.length - 1} 项挑战和 1 个根节点。按游戏里的进度名称查找，点开判定条件可以逐项排查。`,
    sections:[{id:'如何查看和触发',title:'查看与完成',blocks:[
      paragraph('默认按 `L` 打开进度，选择「更多乐趣」。进度树的连线表示分组，每一项都有自己的触发条件。想按玩法选目标，可以先看[进度分类](page:advancements)。'),
      paragraph('展开判定条件时，「满足任一分支」表示选择其中一种做法即可，「满足全部分支」表示所有要求都要达到。涉及击杀时，要特别留意最后一击的伤害来源。'),
      paragraph(`另有 ${hiddenCount} 个隐藏节点用于解锁配方，无需逐一挑战。材料和摆法见[配方目录](page:recipes)。`)
    ]},...advancements]
  });
  const cosmetics = JSON.parse(await fs.readFile(path.join(root, 'code/src/main/resources/contribution/cosmetics.json'), 'utf8'));
  const skinSections = [];
  const skinCatalog = cosmetics.filter(item => item.key.startsWith('skin/'));
  const tiers = [...new Set(skinCatalog.map(item=>item.price))].sort((a,b)=>a-b);
  const familyPrices = [];
  const armor = skinCatalog.filter(item=>item.key.startsWith('skin/armor/'));
  const hats = skinCatalog.filter(item=>item.key.startsWith('skin/hat/'));
  const wings = skinCatalog.filter(item=>item.key.startsWith('skin/elytra/'));
  skinSections.push({title:'鞘翅',blocks:[
    {type:'gallery',items:wings.map(({key,name,price,description})=>({key,label:name,text:`${description.split('。')[0]} · ${price} 点`}))},
    paragraph('[对照十款鞘翅的展翅与收翅实拍](file:assets/images/dialogs/elytra.png)。模组试衣间从背面展翅开始，点「收翅」看站立时的样子，按 R 回到初始视角。用原版客户端时，加载同版资源包，输入 `/shop try <商品编号>` 看转身人偶。'),
    paragraph('穿好鞘翅或普通添翼胸甲，在商店点「鞘翅换装」。套装和翼面可以分开搭配。比如先给钻石添翼胸甲穿上「深潜者」，再换「黄铜蜂鸟」，会保留潜水服。特殊主题翼装不支持覆盖。'),
    paragraph('只想换回原来的翅膀，穿着装备输入 `/shop restore wings`。这会保留胸甲皮肤和滑翔能力。输入 `/shop restore worn` 会把整身商店外观一起还原。')
  ]});
  skinSections.push({title:'盔甲套装',blocks:[
    {type:'gallery',items:armor.map(({key,name,price,description})=>({key,label:name,text:`${description.split('。')[0]} · 整套 ${price} 点`}))},
    paragraph('选择「永久解锁整套」后，穿好自己的盔甲，点「穿戴栏换装」。所有兼容部位一次换好。想保留某件的外观，先把它脱下，换装后再穿回去。'),
    paragraph('支持皮革、锁链、铜、铁、金、钻石、下界合金，也支持海龟壳和普通添翼胸甲。已有主题外观的装备和特殊帽子无法覆盖。先添翼或先换装都能保留套装和翅膀。还原胸甲外观后依然可以滑翔。'),
    paragraph('龙渊等十套的头盔带局部动画，试穿时转到侧面或背面就能看见角、帽檐和羽饰。立体头部暂时遮住原头盔纹饰，其他部位仍可见。皮甲染色与纹饰数据均保留。输入 `/shop restore worn` 还原整身外观，`/shop restore head` 只还原头部。')
  ]});
  skinSections.push({title:'独立立体头饰',blocks:[
    {type:'gallery',items:hats.map(({key,name,price,description})=>({key,label:name,text:`${description.split('。')[0]} · ${price} 点`}))},
    paragraph('想让橘猫趴在头上，或想试试长草的效果，可以只解锁一顶头饰。先免费试戴，解锁后戴好普通头盔或海龟壳，选「头部换装」。头饰不附送盔甲，其余三件装备不变。')
  ]});
  const groups = {sword:'剑',axe:'斧',pickaxe:'镐',hoe:'锄',shovel:'铲',spear:'矛',bow:'弓',crossbow:'弩',fishing_rod:'钓鱼竿',mace:'重锤'};
  for (const [family, label] of Object.entries(groups)) {
    const inFamily = skinCatalog.filter(item => item.key.startsWith(`skin/${family}/`));
    const animated = inFamily.filter(item => item.key.includes('/atlas_'));
    const legacy = inFamily.filter(item => !item.key.includes('/atlas_'));
    const prices = new Map(inFamily.map(item => [item.name, item.price]));
    const original = media.skins[family] ?? [];
    if (original.length !== legacy.length || legacy.some(item => !original.some(art => art.label === item.name)) ||
        prices.size !== inFamily.length || animated.length !== 4) {
      throw new Error(`Mismatch between cosmetic catalog and artwork for ${family}`);
    }
    familyPrices.push([label,String(inFamily.length),...tiers.map(price=>{
      const count = inFamily.filter(item => item.price === price).length;
      return count ? String(count) : '—';
    })]);
    const blocks = [{type:'gallery',compact:true,items: animated.map(item => ({
      key:'atlas:'+item.key.slice(5).replace('/atlas_', '/'),label:item.name,text:`动态 · ${item.price} 贡献值`
    }))}];
    if (original.length) {
      blocks.push({type:'gallery',compact:true,items:original.map(item => ({
        ...item,label:displayName(item.label),text:`初始售价 ${prices.get(item.label)} 贡献值`
      }))});
    }
    skinSections.push({title:label,blocks});
  }
  familyPrices.push(['鞘翅',String(wings.length),...tiers.map(price=>
    String(wings.filter(item=>item.price===price).length || '—'))]);
  familyPrices.push(['独立立体头饰',String(hats.length),...tiers.map(price=>
    String(hats.filter(item=>item.price===price).length || '—'))]);
  familyPrices.push(['盔甲套装',String(armor.length),...tiers.map(price=>
    String(armor.filter(item=>item.price===price).length || '—'))]);
  pages.push({
    id:'weapon-skins',title:'装备皮肤',
    summary:`默认商店有 ${skinCatalog.length} 款皮肤，含 ${armor.length} 套盔甲、${hats.length} 顶独立头饰和 ${wings.length} 款鞘翅。解锁后可重复使用。换装保留原装备的名称、附魔、耐久和强化属性。`,
    sections:[{id:'获取与定型',title:'获取与使用',blocks:[
      {type:'list',ordered:true,items:[
        '从下方图鉴记下款式名称，到[系统商店](page:shop)查找同名商品。已知编号可以输入 `/shop preview <商品编号>` 预览，核对当前售价后点对应的永久解锁按钮。',
        '武器和工具请拿在主手。分材质的工具支持木、石、铜、铁、金、钻石和下界合金。弓、弩、钓鱼竿和重锤各有自己的款式。盔甲、头饰和鞘翅要先穿在身上。',
        '在已解锁的款式里点「应用到主手」、「穿戴栏换装」、「头部换装」或「鞘翅换装」，也可输入 `/shop equip <商品编号>`。收到提示前保持对应物品不变。',
        '要换另一款，直接应用已解锁的同类皮肤。主手拿着装备输入 `/shop restore`，可恢复这件装备原来的外观。'
      ]},
      paragraph('武器与工具图鉴最上面四款是「潮汐」「熔日」「蔷薇」「星轨」。图鉴展示静帧，游戏内会有流光。弓会随拉力改变弦的位置，弩能辨认装的是箭还是烟花，钓竿抛出后显示真正的钓线，矛在背包和手中有不同的比例。'),
      paragraph('拉弓、装填或蓄力时，请先结束动作再换肤。已装填的弩可以直接换肤，弹药仍保留。'),
      paragraph('转送装备不会转移解锁。每 6000 游戏刻，服务器会还原双手和穿戴栏中未解锁的外观。若已解锁并换装却只能看到原版工具，请检查[外观资源包](page:resourcepack)。'),
      paragraph('按预算选款时，可以先看各初始价位有多少款。表头和图片下的价格单位都是贡献值，实际售价以服务器商店为准。'),
      table(['类别','总款数',...tiers.map(String)],familyPrices)
    ]},...skinSections]
  });
  return {pages, recipeIds:recipes.map(recipe=>recipe.id), displayedAdvancements:advancements.length, hiddenAdvancements:hiddenCount};
}
