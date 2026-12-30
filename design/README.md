# 贡献值模组设计

Wiki 的桌面导航、离线搜索、贴图副本及同步校验见[网站设计](infrastructure/wiki-site.md)。

> 当前实现基线为 1.3.1。完整指令与权限见[离线 Wiki](../docs/index.html)和[指令表](../documentation/commands.xlsx)。功能变更须同步代码、本文及统一文档源。

## 项目概述

1.3.1 的[双服升级指南](infrastructure/velocity.md)说明已有生电库如何接入独立搜打撤后端。[工程复盘](../iter/49-跨服与工程维护.md)记录通知交接、物品目录和验收环境清理。

[工程优化与回归](../iter/48-工程优化与回归.md)收录统计、交易、网络、地图装配和安装验证。正式服观测方法见[性能记录](infrastructure/telemetry.md)。

1.3.0 的[命令](basic/commands.md)可统一从 `/contribution` 或 `/ct` 进入，原有写法继续使用。[股票市场](basic/market-interface.md)与持仓页新增可翻页的顶栏公告入口。[设施目录](basic/community-interface.md)保留完整名称、类型与状态。另新增 5 种珊瑚块配方，管、脑纹、气泡、火和鹿角珊瑚各自用同种活珊瑚 2×2 合成 1 块。背包和工作台均可合成。每种配方沿用单独的配方书解锁进度，不接受失活材料和珊瑚扇。

0.12.1 之后的首个版本为 1.0.0。模组、配套外观包、维基和命令表统一采用 [Gradle 中的模组版本号](../code/gradle.properties)。数据库迁移序号独立延续。商店支持从预览图拖动进入[试衣间](extensions/skin-preview.md)，已佩戴的[称号](extensions/titles.md)与玩家名在头顶整行居中。

0.12.1 [原版界面](basic/graphical-interface.md)按款式展示商品贴图。在线与离线维基共用 [docs](../docs/) 和[维护流程](../documentation/README.md)。

0.12.0 [装备皮肤](extensions/weapon-skins.md)重画 40 款动态武器工具，新增 10 套盔甲和 6 顶独立立体头饰。商店与[试穿](extensions/skin-preview.md)都支持查看头部动画。主服按稳定商品键补齐缺项。

0.11.1 [物资导航](extensions/facility-manual.md)优先匹配精确词条，设施迁建后复核点位。[系统日常](extensions/tasks.md)改为六选一，详见[对照实验](../demo/docs/long-economy.md)。共享库停服备份后先由主服迁移到 V53。

0.10.1 新增[待办、搜索与收藏](basic/player-hub.md)、[管理员经济看板](extensions/economy.md)、[个人月报](extensions/monthly.md)、[荣誉与时间轴](extensions/chronicle.md)、[公司行情与投资分析](extensions/stock.md)，并调整[订单和发货](extensions/marketplace.md)。主服应用 V47 至 V50 后再启动其余节点。玩家支持原版客户端，管理员使用模组客户端。

0.10.1 统一[两套界面](basic/graphical-interface.md)、[专用客户端操作](basic/client-interface.md)、[社区与设施](basic/community-interface.md)及[市场与任务](basic/market-interface.md)。首页可以直达商店和股票，周报、邮件等页面支持跨系统返回。

0.10.0 新增[服务器邮局](extensions/mail.md)、[活动中心](extensions/events.md)、[服务器周报](extensions/weekly.md)和[装备皮肤试穿](extensions/skin-preview.md)。群组服使用主服执行 V44 至 V46。

0.9.0 将地标改为[设施管理系统](extensions/landmarks.md)。新增[使用手册和手写记录](extensions/facility-manual.md)、[维修与公告](extensions/facility-work.md)、[方块监控](extensions/facility-monitor.md)。原登记保留，支持归档、恢复和永久删除。

0.8.0 新增[个人主页和收藏图鉴](extensions/profiles.md)、[服务器地标](extensions/landmarks.md)、[大事记](extensions/chronicle.md)。[全服挑战](extensions/tasks.md)在任务大厅自动累计进度。[市场资讯与模拟赛](extensions/market-news.md)从股票界面进入。
0.7.0 引入[三日拍卖](extensions/auction.md)、[称号与名片](extensions/titles.md)、[抽奖](extensions/lottery.md)和八款新[随身小物](extensions/fun-items.md)。[经济回放](../demo/docs/wallet-scenarios.md)比较任务收入、玩家委托、直接购买和竞拍。

0.11.0 增加[物资导航](extensions/facility-manual.md)、[申报人确认恢复](extensions/facility-work.md)、[分类和价位轮换](extensions/auction.md)、[构建与发货核对](infrastructure/data-consistency.md)及[长期经济模拟](../demo/docs/long-economy.md)。统一停服备份，先由主服应用 V51。旧版已开拍的六件保持原样。

0.10.1 新增[任务大厅](extensions/tasks.md)，提供每日系统任务、玩家发布、奖励托管与自动验收。个人[贡献回执](basic/activity.md)展示小时与日额度、距下一点及勘探进度。[股票交易预览](extensions/stock.md)同时说明持股变化、分红资格或项目清算净额。两端都能使用这些功能。

0.6.2 新增[四套盔甲皮肤](extensions/weapon-skins.md#盔甲套装)，按套永久解锁，四个部位可独立换装。两套商店界面都能查看整套外观。

0.6.1 重新制作了[中指手套](extensions/fun-items.md#中指手套)。几何和纹理对齐 16 格，左右手、举手和头戴显示随原版客户端切换。该道具由管理员发放。

0.6.0 加入潮汐、熔日、蔷薇、星轨四个系列的 [40 款动态皮肤](extensions/weapon-skins.md)，覆盖十类装备。原 91 款皮肤和 14 个展柜小物继续保留。新增的[四种趣味实物](extensions/fun-items.md)按份交付，手持右键使用。目录升级、实物订单和重试见[系统商店](extensions/marketplace.md)，分类入口、预览和超大目录处理见[图形界面](basic/graphical-interface.md)。

0.5.2 修复[签到日历](extensions/check-in.md)和[待发物品](extensions/marketplace.md)的边界问题。优化[运行时](infrastructure/runtime-architecture.md)、[统计合并](basic/activity.md)、[流水分页](basic/contribution-account.md)、[股票](extensions/stock.md)与[两套界面](basic/graphical-interface.md)。升级注意事项见[数据一致性](infrastructure/data-consistency.md)。

0.5.1 统一[命令入口与管理操作](basic/commands.md)。玩家在三个入口下使用 `help`，管理命令按职责分组。旧的假人检查改成只读，删除要显式确认。

0.5.0 为[公司市场](extensions/stock.md)增加 42 个限时项目和最多两个轮换席位，支持预告、停买、[到期清算](extensions/project-redemption.md)、两套界面和[反馈汇总](extensions/market-observation.md)。[重放结果](../demo/docs/project-market.md)记录价格灵敏度与外观消费对照。

0.4.1 增加[本地实服记录与导出](infrastructure/telemetry.md)。分开记录[个人计分与签到](basic/activity-observation.md)、[市场和商店](extensions/market-observation.md)以及[两套界面](basic/interface-observation.md)。各端独立保存，手动导出，不自动上传。

0.4.0 先用[贡献值和公司联动模拟](../demo/docs/company-market.md)校准签到、行为上限与外观购买周期，再接入[公司股票](extensions/stock.md)。十家公司按玩家近期工作更新业绩，持股影响逐股报价，整周持有参与分红。下列版本段落用于历史对照。

0.3.2 更新[股票市场](extensions/stock.md)。专用客户端可单击股票行查看近 30 日走势，左侧勾选多只股票后核对批量订单。原版对话框按页浏览，保留排序和筛选。两端均显示可交易股数和受限原因，核对股数、手续费与预计余额后再提交。服务端逐只检查核算日、股价和额度，返回成交回执。

0.3.1 更新[贡献值界面](basic/graphical-interface.md)、[股票市场](extensions/stock.md)、[系统商店](extensions/marketplace.md)和[武器选款](extensions/weapon-skins.md)。贡献值首页展示玩家名、余额和累计收入。原版对话框支持彩色文字、入口图标和悬停说明。可选客户端采用墨青底、青玉高亮和淡金标题，首页与商品网格按逻辑宽度调整列数。

0.3.0 复用[个人行为奖励](basic/activity.md)的限流结果，按游戏日汇总[股票信号和行业扶持](extensions/stock.md)。保留旧行业统计、在线签到与按款解锁的外观商店。计分对象见[规则索引](basic/activity-rules.md)和[采集范围](basic/activity-capture.md)。

本项目是面向 Minecraft Java Edition 26.3、基于 Fabric 的贡献值模组。贡献值与建设度命令以 `/contribution` 开头，股票命令独立以 `/stock` 开头。

当前实现 Basic、股票、建设度奖励、每日/活动签到、可管理的系统商店，以及内置合成、添翼/强化/主题盔甲、变形帽子、公示喇叭、哑炮、头颅采集与纯 JSON 进度。股票观察时钟与结算独立调度，旧日统计按日期关账与追赶；股票客户端屏幕不暂停单人世界，刷新与推送有序接收。管理员可用 `/contribution admin server diagnose` 检查时钟、规则、缓冲和核算，触发安全恢复并接收聊天报告。回收和自定义行业尚未实现。

模组需要满足以下基础要求：

贡献首页新增公开排行榜，默认“富豪榜”；另有历史总收入、总建设度及九行业建设度排行，两套界面均可用。

- 普通玩家使用原版客户端可以直接进入服务器并完成玩家操作，包括有编辑权限的设施维护和玩家委托发布。
- 本服管理员均已安装本模组。新增管理专用界面只需支持模组客户端。现有原版管理入口按[开发清单](../TODO.md)逐项清理，保留服务端授权、控制台命令及普通玩家共用的功能。
- 原版客户端使用 26.3 原生 Dialog，导航图标直接使用原版物品贴图。加载外观包后，导航和原版控件保持不变。
- 安装同版客户端模组和 Fabric API 后，`/contribution`、`/stock`、`/shop` 自动选择专用界面。专用页面使用原版物品栏模型。对应的 `ui_vanilla` 子命令切换为原版对话框，保留当前已加载的装备外观。
- 单人游戏和单服默认在世界文件夹中自动创建嵌入式数据库，无需安装数据库服务；群组服显式使用共享 MySQL 数据库，以配置指定统计服务器。
- 单服的账户、流水、建设度和统计恢复日志集中在世界目录的 `contribution/` 中；群组服的权威数据在共享 MySQL 中，本地目录只存恢复日志。运行配置另存于 `config/contribution/server.json`。
- 仅交付一份通用 JAR，经济和统计在逻辑服务端运行。普通玩家可选装客户端模组。

## 功能划分

### 基本功能

- [命令系统](basic/commands.md)涵盖玩家入口、管理权限、旧脚本和危险操作。
- [贡献值账户](basic/contribution-account.md)：账户、余额、流水、查询、余额变更 API、管理员命令、权限和反馈文本。
- [服务器建设度统计](basic/server-development.md)：行业建设度、每日统计、总建设度、繁荣度、来源规则和持久化。当前实现阶段只覆盖九个内置行业；自定义行业保留为后续设计。
- [玩家统计数据](basic/player-statistics.md)：玩家总放置、总挖掘以及各行业累计建设度。
- [图形界面](basic/graphical-interface.md)涵盖账户、流水、统计、行业总览和管理员操作。玩家页面保留原版客户端支持。

### 拓展功能

- [搜打撤](extensions/raid.md)按存档启用。生电与行动服共享贡献账户，战备与战利品独立。八张场地在单维度虚空世界轮换，物资从共享容器取出。零件可在局内改装，保留物资成功撤离后入个人仓库。每图从三名首领中抽一名，在八种精英中抽两种。原版客户端加资源包和可选客户端共用[敌人图鉴](../docs/raid-foes.html)与[物品图鉴](../docs/raid-items.html)中的图像。前哨、立体通路、装备能力和首领反制详见[玩法验证](../iter/README.md)。

- [任务大厅](extensions/tasks.md)通过 `/task` 开放，系统和玩家只能从固定模板中选择。两端共用原版对话框。玩家委托允许基于已验收行为转移托管奖励，手续费由系统收取。

- [装备皮肤](extensions/weapon-skins.md)支持 161 款直接解锁、装备和还原。每 6000 游戏刻[检查双手与穿戴栏](extensions/weapon-skins.md#转送与定期检查)，还原当前账号未解锁的外观。14 个展柜小物仅供展示。武器与工具作用于主手，套装、头饰和鞘翅直接作用于穿戴栏。10 款鞘翅可以独立搭配普通添翼胸甲。
- [趣味实物](extensions/fun-items.md)共十二种，提供测量、音乐、粒子和小游戏等效果。所有小物共用 30 游戏刻冷却，结果和特效只发给使用者。

- [股票系统](extensions/stock.md)：已实现个人有效分驱动的公司业绩、行业扶持、逐股交易与周分红；可选客户端提供真正的像素曲线，原版对话框提供行情按钮、悬停详情与点阵曲线。
- [离线 Wiki](../docs/index.html)与[指令 XLSX](../documentation/commands.xlsx)：从实际命令树导出贡献、签到、股票、商店的全部玩家及管理员用法。
- [每日与活动签到](extensions/check-in.md)：现实日在线时长、周期奖励和活动领取。
- [系统商城](extensions/marketplace.md)为 187 款内置商品和 256 个自定义商品预留位置。商店内可进入拍卖、抽奖和称号。

### 公共技术设计

- [跨服与数据一致性](infrastructure/data-consistency.md)：主服务器、数据库事务、行锁、幂等、定时任务和数据库故障处理。
- [运行时与性能架构](infrastructure/runtime-architecture.md)：依赖选择、线程模型、连接池、迁移、配置、日志、缓存和兼容策略。
- [其他模组调用 API](../code/docs/API.md)：面向其他 Fabric 模组作者的贡献值 API 调用说明。

### Datapack 原型盘点

- [Datapack 内容索引](items/README.md)：拆解 `datapack/` 中的贡献统计、属性、技能、装备、特殊物品、附魔、扩展成就与资源包实现。该目录记录旧数据包原型的实际行为和已知风险，不表示当前 Fabric 模组已实现同等功能。
- [已迁入的内置数据功能](items/builtin-content.md)：0.1.7 的 128 个配方、35 个可见进度、三套主题盔甲、特殊物品事件、组件保留规则及原版客户端外观资源包分发。

### 中文定义表

- [中文行业定义表](definitions/README.md)：游戏事件、玩家合成物品、放置方块、挖掘方块以及可逆合成排除项的中文审核表。

## 系统关系

贡献值账户、服务器建设度统计和玩家统计数据是模组的基本功能。玩家统计数据与服务器建设度统计共享已经确认成功的玩家操作事件和建设度去重结果。繁荣度是服务器建设度统计内部根据行业建设度计算的指标；仅供历史对照。股票与扶持共同参考已关日的九行业个人有效分。股票买卖、签到、建设度奖励和商店扣款都与账户、流水及各自业务记录在同一数据库事务中完成。

跨服事务、幂等和全服定时任务属于各功能共同遵守的技术约束，不单独构成玩家功能。

- [维基内容设计](infrastructure/wiki-content-design.md)：阅读路径、页面职责、条目模板、统一术语与图片安排。
