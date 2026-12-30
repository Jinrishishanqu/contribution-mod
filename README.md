# CSU-YSU 贡献值系统

用 `/contribution hub` 查看待办、搜索与收藏，`/monthly` 阅读个人月报，`/chronicle hall` 和 `/chronicle timeline` 回顾服务器历史。股票分析从 `/stock compare` 和 `/stock record detail` 进入。管理员安装匹配版本的模组后可用 `/contribution admin economy` 查账。普通玩家继续支持原版客户端。

面向 Minecraft Java Edition 26.3 的 Fabric 服务端模组，为生存服提供**贡献值经济**、**行业建设度统计**和**股票市场**。

**原版客户端可直接进服。** 贡献值、股票和商店共用服务端数据与权限。生电服使用原版对话框，搜打撤使用箱子菜单和同版资源包，选装同版模组后可使用专用界面。

| 项目 | 值 |
| --- | --- |
| 源码版本 | `1.3.1`（见 [code/gradle.properties](code/gradle.properties)） |
| 运行环境 | Minecraft 26.3 / Fabric Loader 0.19.5 / Fabric API 0.161.0+26.3 / Java 25 |
| 模组 ID | `contribution` |
| 设计入口 | [design/README.md](design/README.md) |

> Java 25 由项目内 `.jdk/` 提供，Gradle 缓存位于 `.gradle-home/`，`code/run-gradle.ps1` 会自动指向这两处，不会把 JDK 下载到系统盘。

## 功能范围

### 已实现

- **[搜打撤](docs/raid.html)** 在独立虚空世界运行，八张场地每边 17 至 23 区块。可从共享木桶取物、用冒险工具开路、挑战首领，撤离后在个人仓库决定是否出售。见[战备图鉴](docs/raid-items.html)与[设计表](outputs/raid-01a29db9-ef8f-7070-911c-72b1c39d1c52/搜打撤物品设计表.xlsx)。
- **服务器社区**包含[个人主页与收藏图鉴](design/extensions/profiles.md)、留言与表态、[设施管理系统](design/extensions/landmarks.md)和[大事记](design/extensions/chronicle.md)。
- **全服挑战**整合在[任务大厅](design/extensions/tasks.md)。[市场资讯](design/extensions/market-news.md)提供自选提醒、公司季报、个人投资档案、股东纪念册和每周模拟赛。
- **贡献值账户**：整数余额与历史总收入、行锁事务、全局唯一幂等 ID、退款、离线名称/UUID 操作、公共 Java API。
- **流水**：权限控制、游标分页、按类型/来源/子服/日期筛选、按 UTC 自然月归档。
- **行业统计**覆盖九个内置行业，原始统计、建设度和个人折后分分别记录。机器产量不参与公司定价。
- **每日结算**在主服核算日边界汇总各节点数据。行业扶持按有效分判断，繁荣度保留用于历史兼容。
- **玩家统计**：原始放置/挖掘次数与九行业个人累计建设度。
- **交通**按八种方式分别累计距离，每满 10 格计一次，余数跨日保留。
- **股票市场**从第三个游戏日起开放。十家公司常驻，另有最多两个项目席位。价格由近期玩家活动和流通股数决定。查看[完整规则](design/extensions/stock.md)。
- **冷门扶持**可用 `/stock sectors` 查看。此前六个活跃日累计不足 100 有效分的行业，活跃日每位玩家前 400 有效分额外积累 25% 奖励，不需要持股。
- **个人行为奖励**按玩家实际操作计分，每 1,000 分累计发 1 贡献值。使用 `/contribution activity` 查询进度，见[计分与性能说明](design/basic/activity.md)。
- **外观收藏**提供 161 款可单独解锁的外观，包括 131 款武器工具皮肤、14 套盔甲、6 顶独立头饰和 10 款鞘翅。另有 14 款小物可放入展柜。
- **签到**：现实日在线满 10 分钟自动每日签到（7 日周期奖励），以及管理员开设的活动签到。
- **[任务](design/extensions/tasks.md)** 提供 33 项自动验收模板，每天六选一，也可以发布委托。
- **[称号](design/extensions/titles.md)** 有 30 款，可在 `/honor` 佩戴，通过名片和展柜展示。
- **[拍卖](design/extensions/auction.md)** 三天一期，六件外观独立竞价，超价退款，离线也可中标。[抽奖](design/extensions/lottery.md)已接入，奖池默认关闭。
- **系统商店**出售卷尺、怀表、短笛等 12 款趣味实物。管理员可配置实物商品，玩家可核对扣款、重试订单和领取待发物品。
- **图形界面**在首页显示余额与累计收入，提供账户、流水、任务、称号、行业建设度、签到和排行榜入口。管理员另有管理入口。

### 尚未实现

- 商店回收、自定义行业和 `TODO.md` 中待定的其他玩法。

打开[在线维基](https://jinrishishanqu.github.io/contribution-mod/)或[离线维基](docs/index.html)，按 `/` 搜索条目或命令。分发时复制整个 `docs/` 文件夹，里面包含所需的贴图和[命令工作簿](docs/commands.xlsx)。站点更新见[发布与维护](documentation/README.md)。架构规则见 [设计文档](design/README.md)。维护规则与本轮审查见 [代码规范](code/docs/CODE_STYLE.md) 和 [审查报告](code/docs/AUDIT-0.1.8.md)。

## 目录结构

| 路径 | 内容 |
| --- | --- |
| [code/](code/) | Fabric 模组本体（Gradle 项目，含源码、资源、测试与开发文档） |
| [design/](design/) | 设计文档，唯一设计入口为 [design/README.md](design/README.md) |
| [design/definitions/](design/definitions/) | 中文行业定义审核表（CSV/XLSX），模组运行时不读取 |
| [design/items/](design/items/) | 内置物品功能及旧原型分析，本轮按要求保持不动 |
| [stock-simulation/](stock-simulation/) | 独立的 Python 股票算法可视化程序及其输出 |
| [demo/](demo/) | 当前公司市场、贡献值模拟、历史方案和本地反馈分析 |
| [iter/](iter/README.md) | 搜打撤调研、设计取舍、实测与定期复盘 |
| [documentation/](documentation/README.md) | 维基维护源、早期版本记录和离线工作簿 |
| [docs/](docs/index.html) | 生成的 GitHub Pages 站点及本地贴图 |
| [code/tools/](code/tools/README.md) | 美术、数据、生成器和独立测试工具 |
| `pack/`（本地） | 保留的原始数据包及资源包文件 |
| [TODO.md](TODO.md) | 下一轮开发清单、验收重点和待定玩法 |

## 快速开始

### 使用模组

1. 构建或取得 `code/build/libs/CSU-YSU-contribution-system-<版本>.jar`。
2. 把该 JAR 与匹配版本的 Fabric API 放进服务端 `mods/` 目录。
3. 启动服务器。单人游戏和单服会**自动**在世界目录建立嵌入式数据库，无需安装数据库服务。

进服后输入 `/contribution` 打开贡献值界面，`/stock` 打开股票市场，`/shop` 打开商店。完整安装说明、群组服 MySQL 配置与备份建议见 [code/README.md](code/README.md)。

### 试用新外观和趣味实物

输入 `/shop`。潮汐、熔日、蔷薇、星轨各有 10 款[动态皮肤](design/extensions/weapon-skins.md)，涵盖剑、斧、镐、锄、铲、矛、弓、弩、钓鱼竿和重锤。选好单款后先预览，再确认永久解锁。武器工具拿在主手，盔甲与头饰先穿上，再用 `/shop equip <商品编号>` 换装。弩中装填的弹药和装备耐久会保留。

[十二种趣味实物](design/extensions/fun-items.md)按份购买，到手后右键使用，潜行右键切换效果。比如方糖骰子平时掷一颗，潜行时掷两颗并求和。结果只有自己能看到。原版客户端可直接操作，查看动态贴图需加载同版资源包。

### 实服反馈

自 0.4.1 起默认在本地记录贡献值、商店、公司市场和界面使用样本。[实服反馈指南](design/infrastructure/telemetry.md)说明了采集范围、关闭方式和日志保留时间。

- 管理员或控制台用 `/contribution admin server telemetry` 查看状态，`/contribution admin server telemetry export` 导出当前服务器的压缩包。
- 安装模组的玩家关闭相关页面后，用 `/contributionexport` 导出自己的界面记录。原版客户端无需配置。
- 默认最多保留 30 天、128 MiB 原始日志。压缩包由你决定是否分享。请只分享检查过的 ZIP，保管好服务端的 `private.key`。

### 1.3.1 跨服维护

已有 Velocity 群组见[生电与搜打撤双服升级](design/infrastructure/velocity.md)。0.12.1 由生电主服自动升级至 V54，已升级的群组沿用 V54。本次修复玩家切服时股票通知提前确认，减少无接收者时的行情读取和搜打撤目录重复遍历。回归结果及后续优先级见[第 49 轮项目检查](iter/49-跨服与工程维护.md)。

### 1.3.0 搜打撤

[开服指南](https://jinrishishanqu.github.io/contribution-mod/raid-server.html) · [部署模板 ZIP](https://jinrishishanqu.github.io/contribution-mod/raid-server-kit.zip) · [地图与 24 段首领实录](https://jinrishishanqu.github.io/contribution-mod/raid-records.html) · [物品设计表](https://jinrishishanqu.github.io/contribution-mod/raid-items.xlsx)

独立试玩可直接使用内置 H2。完整试玩包解压后打开 `服务端部署/部署指南.html`，选独立试玩或群组服路线。配置模板包不含模组和游戏程序，制作自己的试玩包时见[维护说明](documentation/README.md)。

八张图各有 3 位首领和 8 种精英，每局抽一位首领和两名不同精英。要抢攻就趁蓄力打断，遇到雷蛙先跳后蹲，遇到提饵鱼转身断线。看[敌人图鉴](docs/raid-foes.html)对照外形、应对和遗物。24 位首领各有一件纪念品，两侧精英共同守一件。只解锁还不够，记得去核心区开桶。

[物品图鉴](docs/raid-items.html)含 148 件行动物品，按游戏图标索引。弓弩保留拉弦、装填状态，穿戴外观跟随实际装备栏，行动终端指针会转。发放物和箱子菜单用 `minecraft:item_name` 设定本名，默认正体。`minecraft:custom_name` 留给玩家铁砧改名。可查看[本轮验证结果](iter/45-系统复盘-随机敌人与实装.md)和[前期调研](iter/41A-非人形敌人与动作调研.md)。

从[八张图的交通和层高](iter/media/36-districts.svg)挑路线。想试身法就走雨冠树桥，想换区就到书库踩紫砖，潜行右键折页。前哨运输箱给一件当地常用零件，能卖，也能在行动终端改装。普通右键打开终端，穿着主动防具时潜行右键发动能力。首批八名首领可参考[场地应对路线](iter/media/39-arenas.svg)。[玩法调研和最初对照](iter/36A-玩法设计调研与同质化基线.md)记录了改动理由。

原版客户端请启用 `CSU-YSU-items-1.3.1-resource-pack.zip`。本版沿用 1.0.0 的 V54。首局推荐先走外围巡检，Shift 加左键取一件物资，按箭头找常开出口，站稳 15 秒。通电出口只需 10 秒。局内共 30 分钟，出击中途退出会丢失配装和携行物。

单人配对世界中，“生电”保持原有流程，“搜打撤”从单维度虚空大厅开始。使用 `/raid` 或右键出击调度，选择地图、个人路线和免费巡检包。原版客户端启用同版资源包，使用箱子菜单。装本模组的客户端可用专门面板。进入未标记的旧存档不会触发搜打撤。配对账本在游戏实例的 `contribution-pairs/<UUID>`，备份时请连同两个新世界一起保存。

专用服使用独立的生电、搜打撤后端。先停服备份共享 MySQL，再由主服迁移至 V54 并启动同构建的副服。不要共享玩家背包，不要给已有地图添加搜打撤标记。见[新手路线与战备](docs/raid.html)、[物品表](docs/raid-items.html)、[部署与结算细节](design/extensions/raid.md)、[开发工具及热重载](code/tools/raid-lab/README.md)、[搜打撤调研与实测](iter/README.md)。

早期版本的界面改动、商品清单和升级说明见[版本沿革](documentation/版本沿革.md)。

### 命令导航

玩家输入 `/contribution help`、`/stock help` 或 `/shop help`。青色文字直接查看，金色文字填入聊天栏，核对后再发送。例子见[命令速查](docs/commands.html)。输入 `/contribution history type=SHOP_BUY` 即可查自己的购物流水。

管理员从 `/contribution admin` 进入账户、调账、活动和运维帮助，商品管理从 `/shop admin` 进入。旧脚本可继续使用原命令，**假人清理有一处行为变化**。旧 `/contribution bot_check` 现在只统计数量。确需清理时，先核对账户和备份，再用 `/contribution admin account bots clean confirm`。详见[命令设计](design/basic/commands.md)。

### 股票交易

十家常驻公司长期交易，另有 42 个项目共用两个限时席位。在市场消息里查看上市预告、退市和历史清算编号。项目经营 14～42 个现实日，最后 72 小时只可卖，剩余持仓到期自动清算。可先在[离线演示](demo/companies.html)中点击「选择项目施工」再推进至次日，详见[模拟与规则](demo/docs/project-market.md)。

[贡献值与股票模拟](demo/docs/company-market.md)从签到、行为、购肤一路重放到持仓和分红。也可以直接打开[公司交易演示](demo/companies.html)。交互、批量、工程与探索分组递减，各有现实小时和日上限。

输入 `/stock` 后选择公司。业绩取决于最近 24 和 168 个现实小时的玩家活动。全服持股越多，后面的股份越贵，逐股计价。查看可买卖股数、整笔金额和费用，确认后看回执。新买股份下个整点可卖，常驻股持满一个完整结算周才有分红资格，项目股不分红。

安装客户端模组后，可按编号、名称、物品 ID 或行业搜索，单击股票行查看近 30 日走势。左侧复选框用于批量交易，改筛选后不再显示的股票会取消勾选。原版对话框支持分页，返回列表时保留筛选和排序。详见[股票操作说明](design/extensions/stock.md)。

### 两套界面

| 客户端配置 | 界面与图标 |
| --- | --- |
| 原版客户端，无资源包 | 使用原版对话框，入口显示绿宝石、书、时钟等原版物品图标。悬停股票或商品可查看详情。 |
| 原版客户端，加载新版资源包 | 保留原版物品图标和对话框布局，显示配套的装备和皮肤模型。 |
| 客户端安装同版模组和 Fabric API | 专用界面按物品栏方式显示原版物品和立体方块。首页入口按窗口宽度排列，股票页显示走势与公司业绩，商店可按分类筛选并预览商品。 |

普通玩家可自行选择是否安装客户端模组和资源包。管理员均已安装本模组，管理专用界面后续只维护模组客户端版本，现有原版管理入口的清理见[开发清单](TODO.md)。安装客户端模组后，`/contribution ui_vanilla`、`/stock ui_vanilla`、`/shop ui_vanilla` 可分别切换到原版对话框，重新输入主命令恢复自动选择。资源包分发见 [安装说明](code/README.md#安装与使用)。

### 构建与验证

```powershell
cd code
.\run-gradle.ps1 build --offline
```

构建会自动执行资源校验（JSON 可解析、45 个玩家标签互斥、可逆合成排除）、账户查询、距离换算、股票与奖励事务、原生 Dialog 编解码和嵌入式数据库回归。需要真实 MySQL 的测试见 [code/README.md](code/README.md)。

验证范围、结果与**未覆盖的边界**记录在 [Basic 验证记录](code/docs/VALIDATION.md) 与 [股票验证记录](code/docs/STOCK_VALIDATION.md)。其中明确说明：自动化构建与服务端测试不能替代真实客户端的逐项鼠标与视觉验收。

### 运行旧版股票算法可视化

下方独立工具只用于历史设计对照。0.3.0 的定价逻辑与试验见[股票验证记录](code/docs/STOCK_VALIDATION.md)。

```powershell
cd stock-simulation
python stock_visualizer.py
```

依赖 Python 3.10+、NumPy、Matplotlib、PyYAML（见 [requirements.txt](requirements.txt)）。该程序需要从 `stock-simulation/` 目录内运行，结果写入其 `output/` 子目录。详见 [stock-simulation/README.md](stock-simulation/README.md)。

## 数据与部署要点

**升级前先备份数据库和统计恢复日志**。群组服须同步升级。V29 新增项目期次，从 0.4.x 升级保留常驻持仓。更早版本在旧事件完成后首次切换时会按旧股最后价格免手续费全额返还，保留原持仓快照及交易历史，余额溢出可通过 `/stock claim` 领取。

- **单机 / 单服**：默认使用世界目录 `contribution/contribution.mv.db`，统计恢复日志在同一目录的 `statistics-journal/`。备份或回退时先停服，再整体复制 `contribution/` 文件夹；不要在运行时复制数据库文件，也不要手工编辑 `.mv.db`。
- **群组服**：所有子服连接同一个 MySQL 8.4，`config/contribution/server.json` 设置 `database.mode="mysql"`，各服 `serverId` 唯一，仅生存服 `mainServer=true`。权威数据在 MySQL 中，必须单独备份数据库；子服世界里的 `contribution/` 只是本地恢复日志。
- **配置**：`config/contribution/server.json` 保存数据库、服务器身份与 `rewards`（建设权重、时区、签到、商品）。该文件已被 `.gitignore` 排除，不要提交含口令的副本。数据库口令可交由环境变量 `CONTRIBUTION_DB_PASSWORD` 覆盖。
- 奖励配置写入共享数据库指纹，群组服各节点必须保持一致；商店目录首次导入后由共享数据库管理，不再进入奖励配置指纹。

## 第三方与许可

模组遵循 `All-Rights-Reserved`。内嵌的 HikariCP、MySQL Connector/J、H2 与 Flyway 的许可与来源见 [code/THIRD_PARTY_NOTICES.md](code/THIRD_PARTY_NOTICES.md)。

## 其他模组联动

`cn.contribution.api` 提供稳定的余额变更 API，调用示例、幂等与重试规则见 [API 说明](code/docs/API.md)。
