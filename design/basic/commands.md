# 命令系统

0.5.1 适用于 Minecraft 26.3 的原版客户端、选装客户端和专用服务端。服务端的 Brigadier 命令树负责权限和参数校验。玩家打开页面的三个根命令、原版对话框按钮、已发出的翻页与重试语法均保留。没有增加数据表、协议包或常驻轮询。

## 玩家入口

| 想做什么 | 命令 |
| --- | --- |
| 打开首页、股票、商店 | `/contribution`、`/stock`、`/shop` |
| 查看命令和切换模块 | `/contribution help`、`/stock help`、`/shop help` |
| 查看个人余额和最近流水 | `/contribution query`、`/contribution history` |
| 筛选自己的商店支出 | `/contribution history type=SHOP_BUY` |
| 查看有效活动 | `/contribution checkin events` |
| 进入原版对话框 | 在三个根命令后加 `ui_vanilla` |

命令帮助使用聊天组件。悬停显示完整语法。青色文字运行查看或导航命令，金色文字把命令前缀填入聊天栏。调账、下单、领奖、导出、诊断等需要核对后发送。活动列表内单独的「签到」按钮会直接领取当期奖励。文字订单发送后直接执行，网络中断应查流水并沿用原回执的请求编号重试。控制台使用不带首个斜杠的命令，输入 `contribution` 显示分组帮助。

聊天账户列表与流水一次返回 8 条。账户旁的「流水」按 UUID 查询，避免同名误查。流水悬停显示完整时间、类型和 ID，点击复制流水 ID。流水 ID 用于核对，重试必须使用请求回执。控制台每页 20 条，输出完整编号和翻页指令。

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
- [Wiki](../../wiki/commands.html) 和 [命令表](../../documentation/commands.xlsx) 使用真实导出的可执行路径。兼容路径在 [目录](../../documentation/source/catalog.json) 映射到推荐用法，共享示例和权限说明。界面按钮、游标和重试参数单独标识。

参见[账户](contribution-account.md)、[签到](../extensions/check-in.md)、[股票](../extensions/stock.md)、[商店](../extensions/marketplace.md)、[观测数据](../infrastructure/telemetry.md)。
