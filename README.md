# CSU-YSU 贡献值系统

面向 Minecraft Java Edition 26.3 的 Fabric 服务端模组，为生存服提供**贡献值经济**、**行业建设度统计**和**股票市场**。

**原版客户端可直接进服。** 贡献值、股票和商店共用服务端数据与权限。原版客户端使用 Minecraft 自带的对话框，选装同版模组后可使用专用界面。

| 项目 | 值 |
| --- | --- |
| 当前版本 | `0.3.2`（见 [code/gradle.properties](code/gradle.properties)） |
| 运行环境 | Minecraft 26.3 / Fabric Loader 0.19.5 / Fabric API 0.161.0+26.3 / Java 25 |
| 模组 ID | `contribution` |
| 设计入口 | [design/README.md](design/README.md) |

> Java 25 由项目内 `.jdk/` 提供，Gradle 缓存位于 `.gradle-home/`，`code/run-gradle.ps1` 会自动指向这两处，不会把 JDK 下载到系统盘。

## 功能范围

### 已实现

- **贡献值账户**：整数余额与历史总收入、行锁事务、全局唯一幂等 ID、退款、离线名称/UUID 操作、公共 Java API。
- **流水**：权限控制、游标分页、按类型/来源/子服/日期筛选、按 UTC 自然月归档。
- **服务器建设度**：九个内置行业的合成、放置、挖掘、物品消耗、方块交互、机器生产、实体动作、交易、钓鱼、锻造、附魔、铁砧与酿造；20 tick 同位置去重。
- **每日结算与繁荣度**：主服 8 点关日屏障，长期/近期 EMA 与繁荣度公式。
- **玩家统计**：原始放置/挖掘次数与九行业个人累计建设度。
- **交通**：鞘翅、马、船、矿车、猪、炽足兽六类距离，默认每 16 格 1 点，余数持久化。
- **股票市场**从第三个游戏日起开放。正常股票全天交易。新股上市价 20 到 40，买入免费，卖出收取 2% 且至少 1 点。活跃日按限流后的玩家操作更新股票，平静日沿用昨收。查看[完整规则](design/extensions/stock.md)。
- **冷门扶持**可用 `/stock sectors` 查看。此前六个活跃日累计不足 100 有效分的行业，活跃日每位玩家前 400 有效分额外积累 25% 奖励，不需要持股。
- **个人行为奖励**按玩家实际操作计分，每 1,000 分累计发 1 贡献值。使用 `/contribution activity` 查询进度，见[计分与性能说明](design/basic/activity.md)。
- **外观收藏**支持 91 款皮肤单独解锁、应用与还原，另有 14 款展示小物。
- **签到**：现实日在线满 10 分钟自动每日签到（7 日周期奖励），以及管理员开设的活动签到。
- **系统商店**按款出售外观，支持管理员配置实物商品、重试订单和领取待发物品。
- **图形界面**在首页显示余额与累计收入，提供账户、流水、行业建设度、签到和排行榜入口。管理员另有管理入口。

### 尚未实现

- 商城的**回收、拍卖、抽奖**模块；自定义行业；`TODO.md` 中记录的其他玩法决策项。

打开[离线维基](wiki/index.html)，按 `/` 搜索条目或命令。分发时复制整个 `wiki/` 文件夹，里面包含所需的贴图和[命令工作簿](wiki/commands.xlsx)。架构规则见 [设计文档](design/README.md)。维护规则与本轮审查见 [代码规范](code/docs/CODE_STYLE.md) 和 [审查报告](code/docs/AUDIT-0.1.8.md)。

## 目录结构

| 路径 | 内容 |
| --- | --- |
| [code/](code/) | Fabric 模组本体（Gradle 项目，含源码、资源、测试与开发文档） |
| [design/](design/) | 设计文档，唯一设计入口为 [design/README.md](design/README.md) |
| [design/definitions/](design/definitions/) | 中文行业定义审核表（CSV/XLSX），模组运行时不读取 |
| [design/items/](design/items/) | 内置物品功能及旧原型分析，本轮按要求保持不动 |
| [stock-simulation/](stock-simulation/) | 独立的 Python 股票算法可视化程序及其输出 |
| [datapack/](datapack/) | 被模组取代的旧数据包原型，仅作历史参考，不参与模组运行 |
| [TODO.md](TODO.md) | 仍需项目负责人决定的玩法机制与数值 |

## 快速开始

### 使用模组

1. 构建或取得 `code/build/libs/CSU-YSU-contribution-system-<版本>.jar`。
2. 把该 JAR 与匹配版本的 Fabric API 放进服务端 `mods/` 目录。
3. 启动服务器。单人游戏和单服会**自动**在世界目录建立嵌入式数据库，无需安装数据库服务。

进服后输入 `/contribution` 打开贡献值界面，`/stock` 打开股票市场，`/shop` 打开商店。完整安装说明、群组服 MySQL 配置与备份建议见 [code/README.md](code/README.md)。

### 0.3.2 的股票交易

输入 `/stock` 后点选股票，先看可买、可卖股数及受限原因。输入股数，核对单价、手续费和预计余额后再提交，结果见交易回执。核算日或价格已变时请刷新行情。

安装客户端模组后，可按编号、名称、物品 ID 或行业搜索，单击股票行查看近 30 日走势。左侧复选框用于批量交易，改筛选后不再显示的股票会取消勾选。原版对话框支持分页，返回列表时保留筛选和排序。详见[股票操作说明](design/extensions/stock.md)。

### 0.3.2 的两套界面

| 客户端配置 | 界面与图标 |
| --- | --- |
| 原版客户端，无资源包 | 使用原版对话框，入口显示绿宝石、书、时钟等原版物品图标。悬停股票或商品可查看详情。 |
| 原版客户端，加载新版资源包 | 保留原版对话框，增加专用像素图标，并显示配套的装备和皮肤模型。 |
| 客户端安装同版模组和 Fabric API | 使用内置图标和专用界面。首页入口按窗口宽度排列，股票页显示走势与退市风险，商店可按分类筛选并预览商品。 |

客户端模组和资源包都可选。安装客户端模组后，`/contribution ui_vanilla`、`/stock ui_vanilla`、`/shop ui_vanilla` 可分别切换到原版对话框，重新输入主命令恢复自动选择。资源包分发见 [安装说明](code/README.md#安装与使用)。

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

- **单机 / 单服**：默认使用世界目录 `contribution/contribution.mv.db`，统计恢复日志在同一目录的 `statistics-journal/`。备份或回退时先停服，再整体复制 `contribution/` 文件夹；不要在运行时复制数据库文件，也不要手工编辑 `.mv.db`。
- **群组服**：所有子服连接同一个 MySQL 8.4，`config/contribution/server.json` 设置 `database.mode="mysql"`，各服 `serverId` 唯一，仅生存服 `mainServer=true`。权威数据在 MySQL 中，必须单独备份数据库；子服世界里的 `contribution/` 只是本地恢复日志。
- **配置**：`config/contribution/server.json` 保存数据库、服务器身份与 `rewards`（建设权重、时区、签到、商品）。该文件已被 `.gitignore` 排除，不要提交含口令的副本。数据库口令可交由环境变量 `CONTRIBUTION_DB_PASSWORD` 覆盖。
- 奖励配置写入共享数据库指纹，群组服各节点必须保持一致；商店目录首次导入后由共享数据库管理，不再进入奖励配置指纹。

## 第三方与许可

模组遵循 `All-Rights-Reserved`。内嵌的 HikariCP、MySQL Connector/J、H2 与 Flyway 的许可与来源见 [code/THIRD_PARTY_NOTICES.md](code/THIRD_PARTY_NOTICES.md)。

## 其他模组联动

`cn.contribution.api` 提供稳定的余额变更 API，调用示例、幂等与重试规则见 [API 说明](code/docs/API.md)。
