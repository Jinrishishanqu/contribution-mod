# 贡献值账户

## 任务资金

用 `/contribution history source=contribution:task` 查[任务](../extensions/tasks.md)资金。玩家发布时分别扣除托管本金（`TASK_POST`）和手续费（`TASK_FEE`）。撤单或到期未完成时退本金（`TASK_REFUND`），奖励到账记 `TASK_REWARD`，仅系统奖励增加累计收入。领取人账户空间不足时保留整笔待收款，腾出空间后可主动领取。

UUID 迁移会搬移任务及未结款，并保留当日系统任务资格状态。目标存在任务历史时拒绝覆盖。假人清理跳过关联开放、进行中或待收款任务的账号，以免委托资金失去归属。

## 0.4.0 公司交易与账户

成交以逐股合计金额入账。买入记 `SPEND`，卖出净额和每周实际到账的分红记 `STOCK`，旧股赎回和领取余款记 `REFUND`。均只改变余额。周分红或旧股返还超过余额上限的部分留在待领记录中。身份迁移随持仓转移分红资格，并归并未封账的公司小时分。清理机器人持仓要同步减去全服流通股数。切换快照保留原始身份作审计。

## 0.2.3 总建设度排行汇总

总建设度榜从player_development_total读取九内置行业精确总和，V21从旧player_industry_stats一次性回填，后续仅在统计批次事务中更新涉及玩家。原明细保留为权威数据，未知行业不计入；UUID迁移、机器人删除覆盖汇总行。榜单入口、15秒缓存、前100名和原版Dialog兼容不变。详见[性能架构](../infrastructure/runtime-architecture.md)。

> 当前实现基线为 0.5.2。命令和权限见[离线 Wiki](../../docs/index.html)和[命令表](../../documentation/commands.xlsx)。功能变更时同步代码、本文和统一文档源。

## 账户系统

### 账户身份

每名玩家有且仅有一个账户。在代币系统的语境中，“玩家”即指该玩家的账户。

- 当前登录注册只创建新 UUID 的账户，不自动改写已有账户名称；更名或 UUID 变化须由管理员核对身份，不能按名称悄悄重绑余额。
- 支持通过玩家名称或 UUID 查询、操作离线玩家。
- 使用目标选择器的命令只有在选择器恰好选中一名玩家时才会成功。

### 数值规则

| 项目 | 规则 |
| --- | --- |
| 代币类型 | 整数 |
| 账户余额 | 不允许为负数 |
| 账户余额范围 | $0$ 至 $2^{31}-1$ |
| 历史总收入范围 | $0$ 至 $2^{31}-1$ |
| 单次数量变动范围 | $-2^{31}$ 至 $2^{31}-1$ |

默认情况下，历史总收入累计除退款外的正向代币变动，负向变动不影响它。管理员命令或外部 API 可以显式指定本次是否影响历史总收入：指定 `true` 时，正向变动增加、负向变动减少相同数量；指定 `false` 时不改变。退款始终不影响历史总收入。余额和历史总收入都不得低于 $0$ 或高于 $2^{31}-1$。

### 账户表

账户数据存储在 `contribution_account` 表中。下表给出群组服 MySQL 结构；单机 H2 使用同名字段与等价约束。

| 字段 | MySQL 类型 | 约束与说明 |
| --- | --- | --- |
| `player_uuid` | `BINARY(16)` | 主键；账户的唯一玩家标识 |
| `player_name` | `VARCHAR(16)` | 非空；保留玩家名称的原始大小写，使用区分大小写的 ASCII 排序规则 |
| `player_name_normalized` | `VARCHAR(16)` | 非空、唯一；保存名称的小写形式，用于不区分大小写地解析账户 |
| `balance` | `INT` | 非空；约束为 $0\le balance\le 2^{31}-1$ |
| `total_income` | `INT` | 非空；约束为 $0\le total\_income\le 2^{31}-1$ |
| `created_at` | `DATETIME(6)` | 非空；账户创建时间 |
| `updated_at` | `DATETIME(6)` | 非空；账户最后更新时间 |

除主键外，`player_name_normalized` 建立唯一索引。写入前由应用层按 ASCII 小写规则生成该字段；显示和流水快照仍使用 `player_name`。余额修改统一使用行锁，因此账户表不增加乐观锁版本字段；`updated_at` 只用于审计和缓存失效，不参与并发控制。

### 流水表

账户流水存储在 `contribution_transaction` 表中。下表给出群组服 MySQL 结构；单机 H2 使用同名字段与等价约束。

| 字段 | MySQL 类型 | 约束与说明 |
| --- | --- | --- |
| `record_no` | `BIGINT` | 自增主键；作为 InnoDB 顺序聚簇键和流水分页游标，不作为对外业务身份 |
| `transaction_id` | `BINARY(16)` | 非空、唯一；对外使用的全局唯一流水 ID |
| `idempotency_id` | `BINARY(16)` | 非空、唯一；全局唯一幂等 ID |
| `request_hash` | `BINARY(32)` | 非空；规范化请求的 SHA-256，用于识别幂等冲突 |
| `player_uuid` | `BINARY(16)` | 非空；目标账户 UUID |
| `player_name` | `VARCHAR(16)` | 非空；操作发生时记录的玩家名称 |
| `amount` | `INT` | 非空且不能为 $0$；本次数量变动 |
| `income_delta` | `INT` | 非空；本次历史总收入变化量，可以为负数或 $0$ |
| `balance_before` | `INT` | 非空；变动前余额 |
| `balance_after` | `INT` | 非空；变动后余额 |
| `type` | `VARCHAR(32)` | 非空；操作类型 |
| `source` | `VARCHAR(128)` | 非空；命令或调用模组提供的来源 ID |
| `reason` | `VARCHAR(64)` | 非空；使用 `utf8mb4` |
| `operator` | `VARCHAR(128)` | 非空；发起操作的玩家、控制台或模组主体 |
| `server_id` | `VARCHAR(64)` | 非空；操作发生的子服 ID |
| `created_at` | `DATETIME(6)` | 非空；流水时间 |
| `note` | `VARCHAR(64)` | 可空；使用 `utf8mb4` |

流水表建立以下查询索引：

- `(player_uuid, created_at DESC, record_no DESC)`：查询指定玩家流水；
- `(created_at DESC, record_no DESC)`：查询全服流水；
- `(type, created_at DESC, record_no DESC)`：按操作类型筛选；
- `(source, created_at DESC, record_no DESC)`：按来源筛选；
- `(server_id, created_at DESC, record_no DESC)`：按子服筛选。

数据库约束要求 `balance_after=balance_before+amount`。`income_delta` 只能是 `0` 或 `amount`；退款必须为 `0`。账户的 `total_income` 与流水写入在同一事务中按 `income_delta` 更新，写入前检查上下限。

所有现实时间在写入数据库前转换为 UTC，统一使用微秒精度的 `DATETIME(6)`。Java 代码使用 `Instant` 表示现实时间。基于游戏日的任务另外保存整数 `game_day`，不能通过现实时间反推游戏日。

数据库结构使用 Flyway 版本化 SQL 管理，迁移文件采用 `V<版本>__<说明>.sql` 命名。单机嵌入式库首次启动自动创建，并在后续启动时迁移；群组服生产环境只允许生存服或独立部署流程执行 MySQL 迁移，其他子服启动时只校验结构版本，发现版本不匹配时拒绝启用数据库功能，避免多个子服并发修改表结构。

账户及现有拓展会产生以下类型；筛选器也识别股票交易类型：

| 类型 | 含义 |
| --- | --- |
| `ADMIN` | 管理员命令 |
| `CHECK_IN` | 签到收益 |
| `EVENT_CHECK_IN` | 活动签到贡献值奖励 |
| `DEVELOP` | 个人行为奖励到账，含已经计入进度的行业扶持。早期建设度奖励沿用同一类型 |
| `SHOP_BUY` | 商店购买扣款；不改变历史总收入 |
| `SPEND` | 股票买入等消费扣款 |
| `STOCK` | 股票卖出净额和周分红到账 |
| `BONUS` | 额外收益 |
| `EXTERNAL` | 外部调用 |
| `REFUND` | 退款、退市返还和领取余款 |
| `TAX` | 收税扣款 |
| `STOCK_BUY`、`STOCK_SELL` | 兼容旧流水的筛选值。核对当前股票买卖请查 `SPEND` 和 `STOCK` |

### 账户查询

安装客户端模组后，`/contribution` 首页左侧集中显示头像、玩家名、可用贡献值和历史总收入，并列出账户、流水、贡献回执和称号。右侧按每日活动、交易市场、服务器分组。管理员入口由服务端按权限发送，位于右上角。纯原版客户端继续使用服务端 Dialog。

账户页先展示余额和累计收入，再列出放置、挖掘、总建设度与各行业明细。流水和排行榜的筛选位于表头上方，选中状态跟随服务端返回的筛选条件。流水类型以中文显示，悬停可查原始代码。金额按列右对齐，截断的值可悬停查看。底部翻页向服务端请求其他记录，滚轮、拖动滚动条、Page Up / Page Down、Home / End 只在当前页内移动。

管理员可输入名称前缀进行筛选，停输 450 毫秒后发起查询，清空输入可恢复列表。输入完整名称或 UUID 后按回车可直接查账。可用 Tab 选择入口或可操作的行，回车执行。Esc 返回上级，在首页按 Esc 关闭。右上角的“关闭”直接退出。

玩家从 `/contribution help` 进入文字帮助。管理员用 `/contribution admin` 切换账户、调账、活动和运维分组。青色操作直接查看，金色操作只填入聊天栏，按回车才会发送。控制台输入 `contribution` 查看帮助，以下示例在控制台使用时去掉开头的 `/`。控制台没有玩家身份，查账要指定目标。

| 命令 | 权限 | 客户端要求 | 功能 |
| --- | --- | --- | --- |
| `/contribution query` | 所有玩家 | 无 | 查询自己的余额和历史总收入 |
| `/contribution query <玩家>` | 管理员 | 无 | 查询指定玩家的余额和历史总收入 |
| `/contribution admin account list` | 管理员 | 无 | 按名称分页查看账户、余额与历史总收入 |
| `/contribution history [筛选条件]` | 所有玩家 | 无 | 分页查看自己的流水 |
| `/contribution history <玩家> [筛选条件]` | 管理员 | 无 | 分页查看指定玩家的流水 |
| `/contribution history * [筛选条件]` | 管理员 | 无 | 分页查看全服流水 |

`<玩家>` 可填名称、完整 UUID 或恰好选中一名玩家的选择器。Tab 补全在线名称，离线账户请手动填写名称或 UUID。账户列表用 `/contribution admin account list`，旧 `/contribution accounts` 仍可用。`/contribution query *` 只提示列表入口。

流水查询默认按 `created_at`、`record_no` 倒序排列，使用二者组成的游标分页，不使用大偏移量分页。对外返回的流水身份仍是 `transaction_id`，不暴露对 `record_no` 的业务依赖。聊天命令每页 8 条，悬停显示完整类型与编号，点击可复制流水 ID。控制台每页 20 条。服务层单次请求最多返回 100 条。允许按玩家、操作类型、来源、子服和时间范围筛选。

在 `history` 后直接写条件查本人。管理员查询指定玩家或全服时，先填玩家或 `*` 再写条件。每个条件都用 `名称=值`，空格分隔，同一名称只能出现一次。支持 `type`、`source`、`server`、`from` 和 `to`。日期按 UTC 的 `YYYY-MM-DD` 输入，包含结束日期当天。Tab 提示尚未使用的条件名、流水类型和常用日期。

```text
/contribution history type=SHOP_BUY
/contribution history Alex type=ADMIN source=contribution:admin_command
/contribution history * server=survival from=2026-09-01 to=2026-09-28
```

首行可供所有玩家核对购物扣款，后两行需管理员权限。点“下一页”或复制控制台提供的整条命令即可继续，筛选与范围自动保留。旧脚本仍可使用 `/contribution history-search <范围> <条件>`。仅在这一旧语法中，`self` 是本人。新语法 `/contribution history self type=ADMIN` 由管理员查名为 `self` 的账户。

服务端独立校验筛选条件和权限，翻页保留筛选。管理员联合查询在线及归档表，默认最近 365 天；指定历史 from/to 可查询更早记录，单次最多 365 天。仅指定 from 时向后补足 365 天，仅指定 to 时向前补足 365 天。

普通玩家默认最多查询最近 90 天的本人流水；管理员单次查询范围最多为一年。在线表保留至少一年，超过一年且已完整过期的 UTC 自然月搬入同库的 `contribution_transaction_archive`，每次最多 500 条。复制和删除处于同一事务，流水与幂等 ID 永久保留；未完整过期的月份暂留在线表。归档记录仍可由管理员查询，但不参与普通玩家的即时分页。

### 跨表分页与归档

普通玩家的页面和游标只查在线表。管理员查询在同一条 SQL 的两个分支分别应用玩家、类型、来源、子服、时间和游标条件。各分支按相同顺序取前「页大小加一」条，再用 `UNION ALL` 合并、排序并截取。每页 20 条时，最终合并最多处理 42 条候选。额外的一条只用于判断还有没有下一页，游标取最后一条可见流水的 `transaction_id`。

指定玩家时，`player_uuid` 在分支内已固定，排序把它放在时间和流水序号前，与复合索引顺序一致。翻页按流水 ID 从有权访问的表查回时间和序号，重新校验所属玩家及筛选条件。下一页只接收早于游标的流水，或同一微秒内序号更小的流水。即使游标对应的记录刚好在两页之间归档，管理员仍可继续。重试调账时，在线表与归档表分别按 `idempotency_id` 唯一索引查找原结果，核对请求内容后才允许回显。

`DatabaseIntegrationChecks` 在 H2 和 MySQL 共用相同的分页用例，覆盖同一微秒内两表交错、翻页中途归档、相同时间下的序号顺序、日期边界、错误游标和最后一页恰好填满的情况。

原版客户端同时支持聊天分页与原生 Dialog 图形页面。输入 `/contribution` 打开界面，使用相同权限、筛选及游标限制，详见[图形界面](graphical-interface.md)。

### 账户创建与 UUID 迁移

玩家首次进入服务器会自动建账。需提前建账时，管理员从 `/contribution admin account` 查看操作，执行 `/contribution admin account create <UUID> <玩家名称>`。UUID 要填带连字符的完整 36 位，名称为 3 至 16 个英文字母、数字或下划线。UUID 或名称已占用时先核对原身份。成功后用 `/contribution query <UUID>` 确认名称、余额和历史总收入，后两项初始均为零。

迁移身份按以下顺序操作。旧脚本中的 `/contribution account create` 和 `/contribution account migrate` 也走相同检查。

1. 分别查询原 UUID 和新 UUID，核对转移方向并查清所有结果不明的交易。目标可以没有账户，或者只有一个空白账户。余额、历史收入或玩家关联记录已存在时会拒绝覆盖。未结工作量单独按日或小时归并封顶。
2. 群组服先停其他子服，备份数据库。确认主服没有在线玩家，在主服本机控制台执行 `contribution admin account migrate <旧UUID> <新UUID> confirm`。游戏内管理员不能代替主服控制台执行。
3. 等待迁移成功后再用新 UUID 核对余额、流水和统计。账户、在线及归档流水、玩家统计、交通距离余量、持仓、交易、退市返还、签到、商店订单与永久外观等随事务迁移，并写入 `account_uuid_migration` 审计行。目标原有空白账户时沿用目标名，否则保留原名。迁移后停用旧 UUID 的重试回执。

### 检查与清理假人

名称以 `bot_` 开头的假人不创建贡献值账户，也不累计每日在线签到时间。前缀匹配忽略大小写，管理员也无法手工创建此类账户。

1. 用 `/contribution admin account bots` 读取匹配账户数。**旧 `/contribution bot_check` 也只计数，不再删除。** 检查命中时，点击提示仅把清理命令填入聊天栏。
2. 用账户列表核对名称，确认没有误用前缀的真人，备份数据库。清理按执行时库中保存的名称重新匹配，检查结果不会锁定名单。
3. 确需删除时，管理员才发送 `/contribution admin account bots clean confirm`。同一事务删除匹配账户及其流水、统计、持仓、交易、返还、签到、订单、外观、奖励和未结工作量，同时扣减相应公司流通股数。历史全服建设度汇总保留。模组内无法撤销。
4. 核对返回的删除数量，再运行检查。若期间没有新增匹配账户，应返回 0。

## 余额变更

### API

模组通过 `cn.contribution.api` 包提供稳定的公共 API。其他模组只能依赖该包，不应直接访问账户仓库、数据库连接、流水服务或其他内部实现。

公共入口为 `ContributionApi`，余额变更函数命名为：

```java
CompletableFuture<BalanceChangeResult> changeBalance(
        BalanceChangeRequest request
);
```

API 不分别提供 `add` 和 `remove` 函数。所有余额变更统一通过 `changeBalance` 提交，使数值校验、余额检查、历史总收入更新、幂等检查和流水写入无法被调用方绕过。

#### 余额变更请求

`BalanceChangeRequest` 至少包含以下字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `idempotencyId` | `UUID` | 调用方为一次业务操作生成的全局唯一幂等 ID |
| `target` | `AccountTarget` | 通过玩家 UUID 或玩家名称指定的单个账户 |
| `amount` | `int` | 带符号的余额变动量；正数增加余额，负数减少余额，不能为 `0` |
| `type` | `BalanceChangeType` | 余额变更类型，目前支持 `EXTERNAL` 和 `REFUND` |
| `source` | `Identifier` | 调用来源，例如 `quest_mod:quest_reward`；字符串形式最多 128 个字符。调用方应使用自己的模组 ID 作为命名空间，但当前服务端不以此字段验证真实调用者身份 |
| `reason` | `String` | 流水原因，最多 64 个 Unicode 字符 |
| `note` | `String` | 可选备注，空字符串表示无备注，最多 64 个 Unicode 字符 |
| `affectTotalIncome` | `boolean` | 是否将带符号的 `amount` 同步作用于历史总收入；退款必须为 `false` |

`AccountTarget` 提供以下工厂函数：

```java
AccountTarget.byUuid(UUID playerUuid);
AccountTarget.byName(String playerName);
```

API 不接受目标选择器。每次请求只能对应一个明确的账户，并且支持操作离线玩家。

`EXTERNAL` 允许正向或负向变动。旧的七参数构造器保留原默认规则：正向 `EXTERNAL` 计入历史总收入，负向 `EXTERNAL` 不影响历史总收入；新的八参数构造器可明确传入 `affectTotalIncome`。`REFUND` 的 `amount` 必须为正数，且 `affectTotalIncome` 必须为 `false`。

#### 余额变更结果

`BalanceChangeResult` 至少提供以下信息：

| 字段 | 说明 |
| --- | --- |
| `status` | 操作状态 |
| `idempotencyId` | 本次请求的幂等 ID |
| `transactionId` | 成功时的流水 ID；失败或处理中时为空 |
| `balanceBefore` | 成功时的变动前余额；其他状态为空 |
| `balanceAfter` | 成功时的变动后余额；其他状态为空 |
| `replayed` | 是否为幂等重试返回的既有结果 |
| `message` | 可直接记录或反馈的结果说明 |

余额等可选数值使用 `OptionalInt` 表示，流水 ID 使用 `Optional<UUID>` 表示，不使用 `0` 或负数作为缺失值。

`BalanceChangeStatus` 至少包含：

| 状态 | 含义 |
| --- | --- |
| `SUCCESS` | 操作成功，或幂等重试取得了原成功结果 |
| `ACCOUNT_NOT_FOUND` | 玩家名称或 UUID 对应的账户不存在 |
| `INVALID_AMOUNT` | 数量为 `0`、超出范围，或不符合操作类型要求 |
| `INVALID_TEXT` | 原因、备注或来源标识不符合要求 |
| `INSUFFICIENT_BALANCE` | 扣款后的余额将小于 `0`，或历史总收入将小于 `0`；后者反馈“历史总收入不足” |
| `BALANCE_OVERFLOW` | 操作后的余额或历史总收入将超过 $2^{31}-1$ |
| `DATABASE_UNAVAILABLE` | 数据服务不可用或结果暂时无法确认；必须沿用原幂等 ID 重试 |
| `IN_PROGRESS` | 为兼容保留；当前实现不会主动返回该状态，异步调用等待事务结果，连接故障时返回 `DATABASE_UNAVAILABLE` |
| `IDEMPOTENCY_CONFLICT` | 相同幂等 ID 被用于内容不同的请求 |

参数错误、余额或历史总收入不足等可预期的业务失败通过 `BalanceChangeResult` 返回，不使用异常表示。数据库异常先按原幂等 ID 尝试查询已提交流水，仍无法确认时返回 `DATABASE_UNAVAILABLE`；其他未恢复的内部错误才可能使 `CompletableFuture` 异常完成。

#### 事务与幂等规则

余额、变动前后数值、时间、子服和流水 ID 等信息由代币系统计算。幂等检查、账户行锁、余额校验、账户更新和流水写入必须在同一个数据库事务中完成。

调用方必须为一次业务操作生成并保存一个幂等 ID。网络超时、`IN_PROGRESS` 或返回结果丢失后，只能使用完全相同的请求和原幂等 ID 重试。系统返回原操作结果，不重复修改账户。同一幂等 ID 对应的目标、数量、类型、来源、原因、备注或 `affectTotalIncome` 发生变化时，返回 `IDEMPOTENCY_CONFLICT`。升级前流水的原幂等哈希在旧默认规则下仍可重试。

#### 异步与线程规则

`changeBalance` 异步执行数据库操作。调用方不得在服务器主线程使用 `join()`、`get()` 或其他阻塞方式等待结果。

`CompletableFuture` 的完成回调不保证位于服务器线程。调用方需要修改世界、访问实体或向玩家发送消息时，必须通过 `MinecraftServer.execute` 返回服务器线程。

API 只能在逻辑服务端调用。客户端界面需要修改余额时，必须先向服务端发送经过校验的请求，再由服务端调用 API。

其他模组的完整依赖配置、调用示例、退款示例和重试方式记录在 `../../code/docs/API.md`。

#### 调用方信任与兼容性

Java 模组 API 的调用方与 Contribution 运行在同一个 JVM 中，属于服务器管理员主动安装的受信任代码。`source` 用于审计、统计、日志和可选的来源白名单，不作为无法伪造的安全身份凭证。API 仍会独立执行全部参数、数值和余额校验，任何调用方都不能通过公共接口绕过这些规则。

公共 API 遵循语义化版本。`cn.contribution.api` 中的类型在同一主版本内保持源代码和二进制兼容；删除类型、修改函数签名或改变既有状态语义时必须增加主版本。兼容版本可以增加新的结果状态，因此调用方处理 `BalanceChangeStatus` 时必须保留未知状态分支，不能只编写无 `default` 的穷举逻辑。

### 管理员命令

管理员（通常为 OP 3）或服务器控制台可用 `/contribution admin server diagnose` 异步检查数据库、主服市场时钟、规则和核算进度。诊断会触发正常连接与后台任务重试，约 100 tick 后复查。每实例最多一个会话，冷却 15 秒。详见[运行时与性能架构](../infrastructure/runtime-architecture.md)。

用 `/contribution admin balance` 查看调账帮助。先用 `/contribution query <玩家>` 核对账户和余额，再从以下两条命令中选一条。文字命令发送后直接提交，没有第二次确认。

```text
/contribution admin balance add <玩家> <数量> "原因" <true|false> [备注]
/contribution admin balance remove <玩家> <数量> "原因" <true|false> [备注]
```

`add` 增加余额，`remove` 扣减余额，两者的数量都填正整数。中文或含空格的原因用英文双引号括起，末尾备注可省略。`true` 使历史总收入与余额同增同减，`false` 只改余额。例如 `/contribution admin balance add Alex 20 "活动补发" true 春季联建` 会给 Alex 增加 20 点余额和 20 点历史总收入。管理员同样受账户数值上下限约束。

成功后，账户和流水在同一事务内更新。用 `/contribution history Alex type=ADMIN` 核对变动。`operator` 记录为 `command-<执行者>`，`source` 记录为 `contribution:admin_command`。旧图形操作的 `contribution:admin_dialog` 来源保留供审计。

提交前服务端先返回请求 ID。若网络中断或结果不明，先查流水。仍需重试时，点击原回执的“填入原请求重试”，或复制控制台输出的整条命令，核对后原样发送。

```text
/contribution admin balance retry <请求UUID> <原目标> <带符号变动量> "原因" <true|false> [备注]
```

重试保留原请求 ID 和目标表示方式，扣减对应负数。原因、备注或布尔值变化也会导致幂等冲突。再次执行 `add` 或 `remove` 会生成全新请求，可能造成重复调账。旧脚本的 `/contribution add`、`/contribution remove` 和 `/contribution retry` 仍沿用相同权限与处理逻辑。

## 命令与权限

### 权限

- 所有玩家都可以查询自己的账户和流水。
- 管理员可以查询其他玩家、查询全服流水以及增减代币。
- 管理员不能绕过余额和数量限制。

### 字符限制

命令中的原因和备注最多包含 64 个 Unicode 字符。MySQL 使用 `utf8mb4` 字符集时，相应字段使用 `VARCHAR(64)`。

### 反馈文本

文字命令使用 `[贡献值]` 前缀，图形页面用标题和正文反馈。参数语法错误及权限拒绝也可能由原版命令框架直接显示。

| 场景 | 当前业务反馈 |
| --- | --- |
| 选择多个目标 | 目标选择器必须恰好选择一名玩家 |
| 账户不存在 | 未找到该玩家账户 |
| 余额不足 | 余额不足 |
| 历史总收入不足 | 历史总收入不足 |
| 数值溢出 | 余额或历史总收入超过上限 |
| 文本无效 | 来源、原因或备注无效 |
| 数据库异常 | 数据服务暂时不可用，请稍后重试 |
| 幂等冲突 | 幂等 ID 已用于不同请求 |
| 请求过快 | 操作过快，请稍后重试 |
| 查询成功 | <玩家>：余额 <余额>，历史总收入 <历史总收入> |
| 操作成功 | 操作成功，余额 <之前> → <之后>，流水 ID <流水ID> |

失败请求不创建成功流水。提交状态不确定时，“稍后重试”指沿用原请求与幂等 ID，不代表可以重复创建新交易。股票功能的反馈与重试规则见[股票系统](../extensions/stock.md)；其他拓展功能在实现时单独约定。
