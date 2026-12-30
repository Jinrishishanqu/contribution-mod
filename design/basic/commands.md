# 命令系统

适用于 Minecraft 26.3 的原版客户端、选装客户端和专用服务端。服务端的 Brigadier 命令树负责权限和参数校验。任务大厅与称号各有独立的 `/task` 和 `/honor` 根命令。玩家保留原版对话框，管理专页要求模组通道。商品管理已移除旧版原生翻页命令。

## 统一前缀

输入 `/contribution` 打开首页，短写 `/ct`。按空格和 Tab 可以看到可用的模块与操作。账户命令直接跟在前缀后面，例如 `/ct history`。其他模块保留名称和参数，例如 `/ct stock portfolio`、`/contribution facility view 1` 和 `/ct shop auction`。下表沿用可直接执行的原命令。

服务端先独立构造本模组的命令树，再把各模块接入统一入口。别名使用相同的权限条件、空参数处理器和 Brigadier 子树。兼容根命令继续服务已有客户端、原版对话框和命令方块。若注册时 `/ct` 已被其他模组占用，则保留已有命令，使用全称。已有同名模块根的第三方分支不会出现在统一入口下。命令表为重定向列出入口，子命令参数参照原模块，不重复展开。

## 玩家入口

| 想做什么 | 命令 |
| --- | --- |
| 查询[待办](player-hub.md)、[月报](../extensions/monthly.md)和时间轴 | `/contribution hub`、`/monthly`、`/chronicle timeline` |
| 购买核对与查单 | `/shop review <编号> <份数>`、`/shop order <订单号>` |
| 投资分析 | `/stock candles <编号>`、`/stock compare`、`/stock record detail`、`/stock events` |
| 打开首页、任务、股票、商店、称号 | `/contribution`、`/task`、`/stock`、`/shop`、`/honor` |
| 查看命令和切换模块 | `/contribution help`、`/task help`、`/stock help`、`/shop help`、`/honor help` |
| 查看个人余额和最近流水 | `/contribution query`、`/contribution history` |
| 核对本小时进度、距下一点的分差、组额度与勘探配对 | `/contribution activity` |
| 查看可接任务、个人任务和发布模板 | `/task list`、`/task mine`、`/task templates`，可在末尾加从 1 开始的页码 |
| 查一份任务的要求、进度和期限 | `/task detail <编号>`，系统候选编号保留负号，接取后按「我的任务」显示的编号查询 |
| 筛选自己的商店支出 | `/contribution history type=SHOP_BUY` |
| 查看有效活动 | `/contribution checkin events` |
| 进入原版对话框 | 在 `/contribution`、`/stock`、`/shop` 后加 `ui_vanilla`。任务、称号、拍卖和抽奖在两端共用原版对话框 |

命令帮助使用聊天组件。悬停显示完整语法。青色文字运行查看或导航命令，金色文字把命令前缀填入聊天栏。调账、下单、领奖、导出、诊断等需要核对后发送。活动列表内单独的「签到」按钮会直接领取当期奖励。文字订单发送后直接执行，网络中断应查流水并沿用原回执的请求编号重试。控制台使用不带首个斜杠的命令，输入 `contribution` 显示分组帮助。

聊天账户列表与流水一次返回 8 条。账户旁的「流水」按 UUID 查询，避免同名误查。流水悬停显示完整时间、类型和 ID，点击复制流水 ID。流水 ID 用于核对，重试必须使用请求回执。控制台每页 20 条，输出完整编号和翻页指令。

## 任务接取与发布

在贡献值首页点「任务大厅」或输入 `/task`。先核对要求和截止时间，再用 `/task accept <编号>` 接一份。接取后从下一个 5 秒边界起算，统计服的有效动作按数量自动验收。`/task abandon <编号>` 会清空进度。`/task cancel <编号>` 只允许发布者撤回当前无人接取的委托。以上文字命令提交后直接执行。

`/task publish <模板>` 打开表单。填入数量和奖励后，用 `/task publish <模板> <数量> <奖励>` 查看费用。例如 `/task publish wiring 128 15` 表示铺设 128 段红石线，奖励 15 点，另收 2 点手续费。只有确认发布才扣款。`/task confirm <确认码>` 由核对页按钮生成，有效期 5 分钟，只对本人本次预览有效。

未完成的委托到期后退回托管本金，发布手续费不退。用 `/task mine` 核对委托和待收款，`/task collect` 尝试收款。若响应中断，先查 `/contribution history source=contribution:task`，避免重复发布。玩法和完整命令见[任务大厅](../../docs/tasks.html)与[任务命令](../../docs/commands-task.html)。

## 管理入口与升级

原版管理员等级 3 或更高可使用 `/contribution admin`。分组本身只显示帮助。创建签到活动还须在主服，账户迁移还须主服控制台且本服无人在线。账户、统计和流水查询用原查询命令指定目标，管理员可用 `/contribution history * type=ADMIN` 核对全服调账。普通玩家只能查自己的流水，服务端在解析目标和访问数据库前检查权限。

| 推荐前缀 | 适用场景 | 兼容写法 |
| --- | --- | --- |
| `/contribution admin account` | `list`、`create`、`migrate`、`bots` | `accounts`、`accounts-next`、`account create`、`account migrate` |
| `/contribution admin balance` | `add`、`remove`、`retry` | 根命令下原有的同名调账命令 |
| `/contribution admin event` | `create`、`create-extension` | `checkin event` |
| `/contribution admin server` | `diagnose`、`telemetry`、`telemetry export` | 根命令下原有的同名诊断和观测命令 |
| `/shop admin` | `put item`、`put hand_item`、`modify`、`unlist` 与原有的编辑表单 | `/shop put_on`、`/shop modify`、`/shop take_off` |

**假人清理的行为已更改。** `/contribution bot_check` 和 `/contribution admin account bots` 只统计当前名称以 `bot_` 开头的账户，忽略大小写。核对账户列表并备份后，确需清理时手动发送 `/contribution admin account bots clean confirm`。执行时重新匹配名单，在事务中删除这些账户和关联记录。预览不锁定名单。升级前请检查自动清理脚本。

旧 `history-search self`、`history-search-next`、`history-next` 继续可用。新版筛选省略本人目标。管理员在新版中写 `history self type=ADMIN` 会查询名称为 self 的账户，翻页时保留同一目标。筛选日期按 UTC，展示按配置时区。目标选择器必须恰好选中一名玩家。

## 性能与验收

- 补全使用在线玩家名、内置公司清单、注册时生成的物品索引和近期活动缓存。输入时不查询数据库，不扫描区块或背包。库存、报价、权限和活动有效性由提交时的服务端检查决定。
- 兼容别名复用业务处理逻辑。命令和对话框沿用共享请求限额，账户和流水查询继续使用异步数据库与游标分页。
- `verifyCommands` 用实际注册树检查权限、参数、补全、帮助点击类型、回执和旧语法。`verifyAccountIdentity` 检查假人预览只读及删除边界。测试不代替真实生电负载下的性能测量。
- [Wiki](../../docs/commands.html) 和 [命令表](../../documentation/commands.xlsx) 使用真实导出的可执行路径。兼容路径在 [目录](../../documentation/source/catalog.json) 映射到推荐用法，共享示例和权限说明。界面按钮、游标和重试参数单独标识。

参见[账户](contribution-account.md)、[签到](../extensions/check-in.md)、[股票](../extensions/stock.md)、[商店](../extensions/marketplace.md)、[观测数据](../infrastructure/telemetry.md)。

## 0.7.0 新入口

- [任务大厅](../extensions/tasks.md)通过 `/task templates` 浏览三组共 33 项模板。旧委托键继续有效。
- [称号](../extensions/titles.md)通过 `/honor`、`/honor list`、`/honor card` 查看、佩戴和展示。只有管理员可执行 `/honor admin grant` 与 `revoke`，原版 `/title` 不变。
- [拍卖](../extensions/auction.md)通过 `/shop auction` 查看、核价，再提交确认。`mine` 查个人状态，`claim` 领取超出余额空间的退款。
- [抽奖](../extensions/lottery.md)通过 `/shop lottery` 核对概率，`mine` 查看结果。竞拍和抽奖的确认凭据互不通用，操作超时或换服请重新核对。

## 0.8.0 新入口

`/contribution ui community` 打开服务器社区。可直接访问 [`/profile`](../extensions/profiles.md)、[`/facility`](../extensions/landmarks.md) 和 [`/chronicle`](../extensions/chronicle.md)。[`/task challenge`](../extensions/tasks.md) 查看本周全服进度。[`/stock news`](../extensions/market-news.md) 打开资讯与自选，`/stock contest` 查看模拟赛。

## 0.9.0 设施入口

`/facility` 打开[设施管理系统](../extensions/landmarks.md)。旧 `/landmark` 仍兼容。使用 `/facility lookup` 按产物查询。详情可查看手册、记录、监控或维修，主目录另有公告栏、待办及设施历史。归档公开可查，删除须单独确认。

## 0.10.0

玩家从 `/mail` 寄信、`/event` 报名、`/weekly` 读周报。管理组可用 `/mail admin new` 与 `/event admin new`，活动编辑和取消也要求原版管理员权限。旧 `/contribution admin event` 用于签到奖励。商店提供 `/shop try <编号>` 与 `/shop try stop`。

## 0.10.1 界面导航

`/contribution ui shop` 和 `/contribution ui stock` 由首页按钮打开。普通玩家可以在 `/contribution ui community` 进入社区。跨系统按钮的 `visit` 编号由当前页面生成，限本人使用一次，不能填写任意命令。发布、调账、购买等操作仍由原命令校验权限和业务状态。

## 0.11.0 导航与核对

玩家使用 `/facility held` 按主手完整物品 ID 精确查找生产设施和仓库，编辑人用 `/facility manual 7 storage` 维护仓储与别名。原有 lookup 继续生效，关键词检索优先展示完整词条。设施迁建后用 /facility manual 7 places 核对位置。/task list 首页展示六选一日常，有玩家委托时可从大厅直达。管理员可用 `/shop admin pending [页码]` 查异常交付，`/shop admin receipt <交接号>` 查回执，resolve 保持原有参数和权限。
