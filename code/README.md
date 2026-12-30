# CSU-YSU Contribution System 1.3.1

## 双服部署包

从仓库根目录完成构建和校验后执行 `python -B code/tools/raid/package-preview.py --velocity outputs/1.3.1-Velocity双服部署`。脚本只读取发布清单列出的 JAR 和外观包、仓库缓存中的指定 Fabric API、公开模板和[双服部署说明](../design/infrastructure/velocity.md)。输出包含构建号的 ZIP，校验完毕后打印 SHA-256，不会覆盖已有包。需要服务器安装的玩家无需下载战斗录像或整站。

离线回归任务在 `build/tmp/<任务名>/run-…` 内运行临时库，成功后清理本次目录，失败保留现场。测试世界与业务库不参与清理。独立运行测试类时，Java 会使用进程的临时目录。

## 搜打撤开发入口

[敌人图鉴](../docs/raid-foes.html)和[物品图鉴](../docs/raid-items.html)与工作簿共用 `tools/raid/raid-catalog.mjs`。每次改动 `RaidThreat`、`Goods` 或造型时，在仓库根目录运行 `node code/tools/art/create-raid-art.mjs --bestiary`。同一批源图产出资源包、图鉴精灵图和 `code/build/reports/raid/` 中的验收图。再执行 `code/run-gradle.ps1 formatJava --offline`、`code/run-gradle.ps1 build --offline`。额外验证步骤见[敌人与装备回归](tools/raid-lab/README.md#敌人与装备回归)。

[八图落点](../iter/36-八种聚落交通与立体搜寻.md)、[现场改装](../iter/37-零件取舍与现场改装.md)、[武器与护甲](../iter/38-武器出招与护甲站位.md)、[首领与场地](../iter/39-首领反制与场地窗口.md)按实验顺序记录。用 `code/run-gradle.ps1 exportRaidFieldSurvey exportRaidWorkshop exportRaidCounterplay --offline` 重采布局、开桶与首领范围数据，输出在 `code/build/reports/raid`。这些任务只用生成器，不启动本地存档。

[开发工具](tools/raid-lab/README.md)复用已有的 `ui-smoke`。用 `live.py --watch` 在保存后保持客户端和服务端同时热替换，新增方法可用独立 JBR 25 实验环境验证。场地并发回归用 `gametest.py`。群组服、真实客户进程、无本模组箱子界面和本地配对世界仍需独立测试。发布模组不依赖这些调试组件。

[世界模式和接入要求](../design/extensions/raid.md)由每份存档独立控制。本版沿用 V54，先由主服升级并校验共享库，副服不迁移。搜打撤不接收普通实物，服务器之间不能共享玩家 NBT。未标记的存档维持原模式。


Minecraft Java Edition 26.3 / Fabric Loader 0.19.5 / Fabric API 0.161.0+26.3 / Java 25。

当前玩法、指令和参数见[离线 Wiki](../docs/index.html)与[指令 XLSX](../documentation/commands.xlsx)。本轮的风格、生命周期与性能整理见[审查报告](docs/AUDIT-0.1.8.md)，文档同步与格式化工作流见[维护规范](docs/CODE_STYLE.md)。构建前会自动更新 Wiki/XLSX，直接 Gradle check 会拒绝过期输出。

## 安装与使用

将 `build/libs/CSU-YSU-contribution-system-1.3.1.jar` 和匹配版本的 Fabric API 放进服务端 `mods/` 目录。进服后输入 `/contribution`、`/stock`、`/shop`、`/task` 或 `/honor` 打开对应界面。两套界面共用服务端数据和权限校验。

- **原版客户端**可直接使用 Minecraft 26.3 原生对话框。搜打撤另用箱子菜单，输入 `/raid` 打开。导航入口始终使用原版物品图标。加载 1.3.1 外观包后可见盔甲套装、动态皮肤和趣味实物贴图，也可见搜打撤柜员、88 种具名敌人的关节动作、技能范围与全部行动物品的专属外观。
- **可选客户端模组**与服务端使用同一份 JAR 和匹配的 Fabric API，专用界面的导航直接显示原版物品和立体方块模型。贡献值首页用两列或三列入口卡片展示功能，账户、流水、签到和排行沿用统一样式。专用股票页提供行情图、筛选和交易预估，商店与管理员目录按窗口宽度调整商品列数。武器工具只换主手，套装、头饰和鞘翅按穿戴栏换装。`node code/tools/create-wings.mjs` 生成十款鞘翅的翼面、物品模型和 Wiki 图标，更新后重建对话框精灵索引。Gradle 的 `generateWingLayers` 在打包时生成翼面与胸甲组合，`verifyWeaponSkins` 验证锻造和还原。

服务端首次启动该版本时导出 `<世界>/contribution/resource-packs/CSU-YSU-items-1.3.1.zip`。同名导出文件会保留。自行构建时也可直接取 `build/libs/CSU-YSU-items-1.3.1-resource-pack.zip`。管理员可把新版包上传到下载地址或并入已有资源包，再按实际分发的文件更新 `server.properties` 的 `resource-pack` 和 `resource-pack-sha1`。

合并资源包时保留 `assets/contribution/` 下的物品定义、模型、贴图和对应的 `.png.mcmeta` 动画文件。保留 `assets/minecraft/items/` 同名物品的模型选择器。若另一资源包改过同个物品定义，请合并选择条件与原版分支。导航图标无需额外文件。在原版客户端输入 `/shop ui_vanilla`，打开动态皮肤预览，检查模型是否缺失、贴图是否循环播放。超大目录自动回退至原版分页，详见[两套界面说明](../design/basic/graphical-interface.md)。

使用 `/contribution ui_vanilla`、`/stock ui_vanilla`、`/shop ui_vanilla` 可分别打开原版对话框。重新输入对应主命令恢复自动选择。切换到原版对话框后，按钮使用原版物品贴图，已经加载的装备外观仍可正常显示。文字查询和管理员命令继续可用，完整列表见[命令速查](docs/COMMANDS.md)。

单人游戏和单服开箱即用：首次启动自动在当前世界的 `contribution/contribution.mv.db` 建立本地数据库和业务表，不用安装 MySQL，也不需填写数据库配置。旧版生成的 `database.enabled=false` 配置会自动按新的本地模式读取；无需手动改开关。

本地运行数据集中在该世界的 `contribution/` 文件夹：数据库文件保存账户、流水和建设度，`statistics-journal/` 保存尚待入库的建设度恢复日志。旧版放在 `config/contribution/statistics-journal/` 的日志会在启动时自动迁入。备份或回退时先退出世界/停止服务器，再完整复制或替换整个 `contribution/` 文件夹；不要在游戏运行时复制数据库文件，也不要用文本编辑器直接修改 `.mv.db`。配置文件 `config/contribution/server.json` 单独保存。群组服的权威数据在共享 MySQL 中，必须做 MySQL 备份；子服世界里的 `contribution/` 只包含本地恢复日志，不能代替数据库备份。

玩家输入 `/contribution help`、`/stock help`、`/shop help` 查命令。管理员输入 `/contribution admin` 分组查看，商品管理使用 `/shop admin`。服务端控制台省略开头的斜杠。支持旧命令，原 `bot_check` 仅预览，删除步骤见[命令设计](../design/basic/commands.md)。

管理员调账使用 `/contribution admin balance add|remove <玩家> <数量> <原因> <影响历史总收入:true|false> [备注]`。`true` 会让历史总收入与余额同向增减，`false` 只变更余额；任一数值越界则整笔操作拒绝，不写流水。

群组服必须将每台服务器的 `config/contribution/server.json` 设为 `database.mode="mysql"`，填写同一个 MySQL 8.4 数据库地址和凭据，并为各服设置唯一 `serverId`。MySQL 服务需要由运维环境提供；主服务器在账号有建库权限时可自动创建指定数据库及业务表，其他子服只校验结构。旧版 `database.enabled=true` 且没有 `mode` 的配置继续按 MySQL 读取。两种模式的数据不会自动互相导入，切换前应备份。口令可由 `CONTRIBUTION_DB_PASSWORD` 覆盖。正式部署应使用独立数据库用户，不要照搬开发测试目录的 root 连接。

生存服 `mainServer=true`，负责迁移和每日结算；其他子服设为 false。各服 serverId 唯一，并共享数据库与 statisticsServers 列表。默认只有 survival 采集统计。

## 手势道具

管理员在游戏中执行 `/loot give @s loot contribution:items/middle_finger`。手套支持染色、按住使用键和手动头戴。可用 `node tools/create-gesture.mjs` 生成两只手及共用贴图，运行 `verifyWeaponSkins` 校验方块网格和各个面的纹理尺寸。详见[手势模型](../design/extensions/fun-items.md#中指手套)。

## 0.10.1 界面更新

首页新增商店与股票入口，社区、活动、任务和市场共用导航与操作配色。选装客户端会给本模组的原版多按钮页面加上深色切角主题。服务端保留纯原版客户端兼容，数据结构继续使用 V46。

## 0.10.0 社区与试穿

`/mail` 收发信件，`/event` 报名活动，`/weekly` 读周报。管理员用 `/event admin new` 发布活动，`/mail admin new` 寄全服信。使用 `/shop try <编号>` 预览皮肤。群组服正常停服并备份，主服完成 V46 后启动同版本副服。

## 0.9.0 设施管理

`/facility` 管理公共设施，按产物反查、记录交接、查验按钮操作、指派维修与发布公告。群组服统一升级至 V43，使用[设施管理说明](../design/extensions/landmarks.md)和[监控边界](../design/extensions/facility-monitor.md)。

## 0.8.0 社区与市场

从首页进入服务器社区，或使用 `/profile`、`/landmark`、`/chronicle`。任务大厅的 `/task challenge` 自动记录符合条件的操作。`/stock news` 打开快讯、自选提醒、季报、投资档案和每周模拟赛。群组服按[升级说明](../design/infrastructure/data-consistency.md)先备份，再由唯一主服迁移至 V40，其他节点使用相同版本。

## 0.7.0 商品目录

新服默认 161 件商品。开服时主服发布抽奖配置并维护拍卖，旧配置默认关闭抽奖。运行 `verifyTasks verifyAuction verifyMarket verifyTitles` 可验证任务、托管、抽奖与称号。

包含[盔甲套装](../design/extensions/weapon-skins.md#盔甲套装)，分别为深潜者、赤鬼、白蔷薇、逐星者。每套默认 270 贡献值。穿好盔甲后，点「穿戴栏换装」或输入 `/shop equip <编号>`，一次更换所有兼容部位的外观。空位和不兼容的装备保持原样。想混搭时，先脱下需要保留外观的部位。用 `/shop restore worn` 还原全部穿戴部位，`/shop restore head` 只还原头部，`/shop restore` 还原主手。

原有 91 款皮肤和 14 款展柜小物保留。潮汐、熔日、蔷薇、星轨各增加 10 款[动态皮肤](../design/extensions/weapon-skins.md)。剑、斧、镐、锄、铲、矛保留原有材质要求，新增弓、弩、钓鱼竿和重锤四类。玩家按款购买，持有对应装备时可重复装备和还原，权益随账号保存。

方糖骰子、日月硬币、星屑棱镜、青羽风铃和八件新玩具均为[可重复使用的实物](../design/extensions/fun-items.md)。购买后自动尝试交付，需要补领时使用 `/shop claim`。主服启动时按稳定键补齐缺项，已有编号、管理员改价、下架状态和已付订单保留。内置商品与 256 个自定义商品名额分开计算。群组服升级后用 `/shop admin` 核对新商品和原目录，详见[商店设计](../design/extensions/marketplace.md)。

## Basic 实现范围

- 贡献值账户：整数余额、总收入、退款、事务行锁、离线名称/UUID、唯一幂等请求和跨服共享。
- 流水：权限控制、游标分页、类型/来源/服务器/日期筛选、按过期自然月归档及归档后查询、重试。
- 玩家统计：原始放置/挖掘次数及九行业个人累计建设度，20 tick 同位置同动作去重。
- 行业统计：合成、放置、挖掘、实际物品消耗/耐久、有效方块交互、机器生产、实体动作、交易、钓鱼、锻造、附魔、铁砧修复和酿造。
- 交通按八种方式累计，每满 10 格计一次，余数随事务持久化。
- 每日结算：主服 8 点关日屏障、九行业快照、总量、EMA 和繁荣度；首个不完整日不进入 EMA 初始化。
- 运行保护：有界异步队列、查询限流、统计日志、批次重放、容量与数值溢出保护。
- 规则：主服数据包重载，次日 8 点统一切换；规则快照按哈希存储，旧批次按历史规则恢复。

股票系统从第三个游戏日起开放，十家常驻公司覆盖九行业，另有最多两个限时项目从 42 个候选中轮换。项目按两家来源的真实窗口业绩定价，无分红，到期自动清算。每个现实整点用玩家的折后分更新公司业绩，每笔交易按全服持股量逐股计价，常驻股每周一 UTC 零点按整周持仓分红。行业扶持与公司业绩分别结算。个人计分新增加分组的小时上限与 UTC 日上限，签到与外观价格沿用原值。[股票设计](../design/extensions/stock.md)和[模拟评测](../demo/docs/company-market.md)可查公式与边界。

**升级**  停服后备份数据库和统计恢复日志，群组服统一更新。0.5.2 的嵌入式库单独增加 V30，首次升级请保持原 JVM 时区，详见[签到日历兼容](../design/infrastructure/data-consistency.md)。V29 新增 `stock_project`，从 0.4.x 升级不更换常驻股。V26 至 V28 保留历史，旧事件完成后第一次切换把旧股持仓存入 `stock_conversion`，按最后股价全额返还，未能到账的部分通过 `/stock claim` 领取。恢复旧版须同时恢复升级前的库和日志。

**界面交易**  打开 `/stock`，选中一只股票查看可买、可卖数量或受限原因。填写股数，可按当前上限填入。核对股数、成交额、手续费和预计余额后再提交。服务器在成交时再次检查成交总额和现实小时。若两者之一已变，请刷新后重新核对。两套界面都有交易回执。

- **可选客户端**支持按股票编号、物品 ID、名称或行业搜索，可多选行业、只看持仓或在下拉菜单排序。单击股票行打开近 30 日走势，区间可切换为 7 日、30 日、360 日或全部。详情曲线置顶，交易控件固定在底部，可用滚轮或拖动滚动条浏览。
- **批量交易**使用股票行左侧的方框勾选。筛选后隐藏的股票会自动取消勾选。每只股票使用相同股数，先核对合计金额和所需额度。提交后逐只校验、逐只成交，部分失败时以回执和聊天记录为准。
- **原版客户端**使用分页行情列表，打开个股后可查看走势、输入股数并进入核对页，返回时保留筛选和排序。
- **文字命令**仍可直接交易。例如 `/stock buy 54 2` 会直接尝试买入 2 股。查询 `/stock check 54` 默认使用 360 日，`/stock check 54 month` 查看近 30 日。`/stock ui` 和 `/stock order` 由界面按钮带参数调用。

### 实服反馈

服务端默认在本地记录贡献值、商店、公司市场和界面使用样本，选装客户端也在本机记录界面体验。[实服反馈指南](../design/infrastructure/telemetry.md)说明了采集范围、关闭方式和日志保留时间。

- 管理员或控制台用 `/contribution admin server telemetry` 查看状态，`/contribution admin server telemetry export` 导出当前服务器的压缩包。
- 安装模组的玩家关闭相关页面后，用 `/contributionexport` 导出自己的界面记录。原版客户端无需配置。
- 默认最多保留 30 天、128 MiB 原始日志。压缩包由你决定是否分享。请只分享检查过的 ZIP，保管好服务端的 `private.key`。

### 历史版本变更

0.0.10 客户端界面中，详情页和个人页按 Esc 返回市场，市场页按 Esc 才退出；返回后勾选和详情仍可点击。刷新保留当前筛选和勾选，退出后重新打开会重置。当日价格持平时沿用最近一次涨跌颜色；市场小图的横轴固定为 30 个游戏日。

### 历史版本记录

以下为早期设计沿革，当前规则见[设计入口](../design/README.md)。

0.0.11 为股票市场、持仓列表和详情页增加可拖动滚动条，并把详情“股数”标签放在输入框左侧。贡献值专用客户端页使用固定像素列绘制账户、流水、统计和行业建设度；原版 Dialog 后备页也有标题行，流水每笔仅占一行。玩家统计的原版页压缩为放置/挖掘一行、每行三个行业。流水保存时间仍为 UTC，界面按 `rewards.timeZone` 显示到分钟（默认北京时间），筛选日期暂仍按 UTC 日界线计算。股票原版页增加涨跌、退市风险和持仓信息，以及更多排序；商店客户端页压缩布局，避免控件互相遮挡。

本版实现建设度贡献值定期发放、现实日自动签到、活动签到和系统商店。默认建设权重均为 1/1000，每 300 秒核算；每日累计在线满 10 分钟自动签到，7 日奖励为 10/10/10/10/15/25/25。`/shop` 提供商品购买，新服默认提供外观和趣味实物。商品改为共享数据库目录，通过 `/shop admin` 或上架/下架/修改命令维护；配置中的 `rewards.shopOffers` 仅作第一次导入。其他奖励和时区仍在 `config/contribution/server.json` 的 `rewards` 部分配置，各服须同步，模组会校验奖励配置指纹。三日拍卖自动运行，商店抽奖默认关闭。完整行为见 [design](../design/README.md)。

0.1.0 统一贡献值客户端的管理员、签到、账户列表、变动确认和错误页导航；商店商品行可直接点选。股票滚动条只显示位置，继续使用滚轮滚动，不再响应点击或拖动。商店原版 Dialog 也可通过调试命令直接打开。

0.1.1 将股票页显示的主世界实时钟与股价核算日分离保存。刷新和实时推送使用同一主服务器世界时钟，核算落后时显示“核算中”并暂停交易，而不是在旧时间与当前时间之间跳动。群组服须确保仅生存服配置 `mainServer=true`、各服 `serverId` 唯一、`statisticsServers` 在各服一致；缺少任一指定服的关日记录会延后股票日结，服务器日志会提示等待的核算日。

0.1.2 将九行业默认建设度发放权重改为 1/1000；旧配置只有九项仍全是旧默认值时才自动升级。新增主服务器黑天鹅事件：随机在线玩家和三个行业，等待两个游戏小时后判定建设贡献。新一轮间隔随机 6—80 游戏日。客户端股票页中间滚动三游戏日事件消息，原版客户端 Dialog 显示文字消息。

0.1.3 将坏天鹅改为每个坏事件行业仅随机一只股票下跌 40%；好天鹅仍对该行业所有股票上涨 40%，均受价格上限约束。商店改用真实可点击控件、宽面板与双列目录，增加商品编号、描述和管理员表单（当前仅模组端提供），以及 `put_on`、`take_off`、`modify` 命令。V17 自动导入旧商品配置一次；目录由共享数据库统一管理，编辑与购买校验版本，避免旧价格成交或并发覆盖。升级群组服时全部节点应更新同一版本，主服执行迁移；先备份数据库。

## 规则资源

0.1.6 将六类装备/数据内容标准化迁入 JAR：鞘翅与海洋之心、四类便利配方、六材质胸甲添翼、31 项下界合金强化、三套主题盔甲和 37 个纯 JSON 可见进度。无需 `/reload`。外观已内置给安装模组的客户端；原版客户端需要服务器发送附带的资源包 ZIP。ZIP 启动时导出到世界的 `contribution/resource-packs/`，不会自动开启下载端口或替换现有服务器资源包。详见 [内置装备设计](../design/items/builtin-content.md)与[0.1.6 验证记录](docs/VALIDATION-0.1.6.md)。

27 个 `craft/place/mine_<行业>.json` 只处理玩家操作，另有 18 个 use/interact 标签。相同动作下一个对象不能重复归类。熔炉产物标签、游戏事件映射与自动化独立。无损可逆合成物品禁止放入 craft 标签。

完整物品和方块来自本机 26.3 注册表，见 all_items/all_blocks；placement_map 保留物品与实际方块的一对多关系。中文设计审核表在 `design/definitions`，不由模组直接读取。

## 构建与验证

```powershell
.\run-gradle.ps1 build --offline
```

脚本使用项目内 Java 25 和 Gradle 缓存，不把 JDK 下载到 C 盘。build 自动检查全部 JSON、45 个玩家标签、查询条件、距离换算、账户 UUID 迁移、股票结算、奖励交易及原生 Dialog 的 JSON/网络编码。客户端股票和商店界面会编译进入同一 JAR；正式发布前仍应在实际客户端中检查不同 GUI 缩放下的布局。

日常 `build` 已包含嵌入式数据库首次建表、账户交易、统计、股票交易、签到与商店事务和重启持久化测试。项目专用测试 MySQL 使用 127.0.0.1:23306；仅在测试实例运行时额外执行：

```powershell
.\run-gradle.ps1 verifyDatabaseIntegration verifyStatisticsIntegration verifyMySqlStocks verifyMySqlRewards --offline
```

数据库测试使用 contribution_test_v2 和 contribution_stats_test 独立数据库，股票测试使用自动清理的随机测试库，正常测试服使用 contribution_server_test。测试工具保存在项目的 .test-tools/.test-mysql，不安装 Windows 全局服务。验证范围、结果与局限见 [Basic 验证记录](docs/VALIDATION.md)和[股票验证记录](docs/STOCK_VALIDATION.md)。

JAR 已内嵌 H2、MySQL 驱动、连接池及迁移依赖；不要安装 sources.jar。第三方许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 开发入口

- [贡献值 API](docs/API.md)
- [运行架构](../design/infrastructure/runtime-architecture.md)
- [图形界面设计](../design/basic/graphical-interface.md)

## 本机自动替换与版本检查

`run-gradle.ps1 build --offline` 成功后自动执行 `install-built-mod.ps1`，更新 PCL2 的 26.3-Fabric 0.19.5 模组与资源包，以及 `F:/server/server263/mods` 内本模组的 JAR。已是同一份文件会跳过。暂存校验通过后按目录备份到 `mod-backups/<时间>/`。发布出错时按逆序恢复，若遇到并发改写或断电须核对备份与发布清单。脚本不会终止游戏或服务器。重启后加载新文件。直接调用 Gradle 时安装步骤需另行执行。

入服时客户端比对贡献模组版本及 Minecraft 版本，不匹配会显示更新提示，不强制断开原版客户端。旧版客户端不支持版本通信时，服务端给出更新至当前版本的聊天提示。

0.2.4：稳定和零建设繁荣度归零；幅度按β=0.05的绝对繁荣度EMA维护，尺度0.5—1.5，普通行情为6%双曲正切趋势加3%独立正态噪声，不设日涨跌幅限制。黑天鹅两名非机器人、四候选行业、四小时窗口，最高合计增量行业全部股票涨40%；坏事件两个行业各1—2只股票跌25%，等待6—60日。V22保留旧历史及在途事件。

0.2.5：修复满额市场、最近退市排除和14:00退市补位造成的行业缺失；保留每行业可买股票，退市全额返还。普通行情改为5%双曲正切趋势加4%独立正态噪声，EMA与尺度范围不变。

0.2.6：从确认的股票专用XLSX导入1,535个候选，忽略序号，以物品ID对应行业。内置分组映射与中文名一次加载，上市先选行业再抽物品，保留已有上市及持仓历史。更新定义在仓库根目录运行 `python code/tools/import-stock-candidates.py "outputs/stock-map-26.3-20261006/股票候选物品-行业映射表.xlsx"`。

0.3.0 引入 V25，新增玩家有效分日汇总和行业扶持，取消按繁荣度定价、行业末位退市及新黑天鹅。历史版本的参数仅作变更记录。升级前备份数据库及统计日志，群组服同步升级后再恢复写入。

0.3.1 更新原版对话框和可选客户端界面。原版对话框增加首页摘要、入口图标和股票、商品悬停说明。专用界面统一采用墨青底、青玉高亮和淡金标题。自动化布局与对话框编解码检查的范围不包含真实客户端的渲染、缩放和鼠标操作。

0.3.2 更新股票市场、持仓与个股页。两套界面都增加交易可用量、订单核对和结果回执。专用股票界面恢复可拖动滚动条，原版股票界面按页浏览。

## 本轮回归

`verifyHub` 覆盖 30 日经济统计、收藏和搜索，`verifyMonthly` 覆盖个人月报和荣誉记录。V47 至 V50 由群组主服执行。普通玩家不需要模组，管理员使用匹配的客户端。界面测试使用[隔离实机驱动](tools/ui-smoke/README.md)。命令由服务端真实命令树导出，入口见[待办与收藏](../design/basic/player-hub.md)。

## 工程检查

- `code/run-gradle.ps1 engineeringBenchmark --offline` 在独立 JVM 中检查熔炉事件、八张地图规划和逐格读取。每次预热 4 轮、采样 9 轮，观察中位耗时、线程分配量和校验值。耗时受机器负载影响，不作为构建门槛。
- `verifyDatabaseLifecycle`、`verifyMeasuredStatistics`、`verifyObservations`、`verifyDialogs` 和 `verifyRaidLayout` 覆盖事务故障、机器事件、采样、包长和装配掩码。Windows 上 `verifyLocalInstaller` 仅用临时文件模拟占用、错误校验、部分发布失败和重复安装。
- `verifyMySqlCreation`、`verifyMySqlMeasurements`、`verifyDatabaseIntegration`、`verifyStatisticsIntegration`、`verifyMySqlRewards`、`verifyMySqlStocks` 只对隔离的本地测试实例运行。现有测试使用 `127.0.0.1:23306`，会建库写入和清理测试数据，不要将此端口转发到工作库。独立的 `verifyMySqlMeasurements` 还校验主副两个服务共享同一数据库时的余数和批次重放。
- [游戏内回归](tools/ui-smoke/README.md)支持单独选择商店与股票场景。
