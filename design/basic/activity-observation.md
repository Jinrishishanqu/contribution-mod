# 如何核对实服行为奖励

导出的 `events/*.jsonl` 每行是一条观测。按 `kind` 区分记录，按 `player` 假名追踪同一份日志里的玩家。重复导出可能包含相同片段，将同一来源的 `run` 和 `seq` 合起来去重。不同服务器或重新生成密钥后，假名不保证能对应到同一个人。

核对一次奖励时，先按 `activity_score` 看[个人行为](activity.md)产生的进度，再加 `activity_support` 的扶持。整数发放看 `activity_payout`，签到另看 `daily_checkin` 和 `event_checkin`。若要计算账户净变化，只汇总 `wallet` 的 `delta`。这些业务事件和账户流水描述同一次发放，不能相加。

观测只用于分析。应先检查导出清单的 `dropped_this_run`、文件覆盖日期和统计积压。队列满、保留期到期、磁盘上限或观测关闭都会造成缺口。数据不完整时，实际余额、发放和签到以数据库为准。观察到高重复率只能作为核查线索，不能单凭分数判断玩家是否违规。

## 每个计分组实际拿到多少

`activity_score` 来自已通过批次去重的个人账本。数据库线程在计算额度时记录实际增量，不额外查询数据库，不给单次挖掘、放置或机器更新增加日志。统计沿用每 100 游戏刻或 500 个脏键尝试刷批的安排。若事务回滚，该次计分记录也会丢弃。已提交批次重放不会再次产生分数和日志。

同一次统计批次按玩家、采集小时、游戏核算日、行业、计分组、是否勘探附加分和迟到处理方式分开。每组按原始分保留最高三条内置规则，分数相同按原有规则键顺序取舍。其余并入 `other`。仅有一次有效操作也可以单独出现，没有在线时长和分数门槛。规则排名只在批次内有效。某条规则汇总出的具名分数是下界，计算行业或组总量时必须包含 `other`。

| 字段 | 读法 |
| --- | --- |
| `epoch_hour` | 采集时刻的 Unix 秒数整除 3,600。按 `epoch_hour` 整除 24 划分 UTC 日。日志头 `at` 是产生记录的 Unix 秒数，恢复旧批次时可能相差很大。 |
| `game_day` | 主世界游戏核算日，用于行业扶持。旧 CSU6 记录填 -1，不猜测核算日。 |
| `industry` | 九个内置行业之一，例如 `contribution:mining_metallurgy`。 |
| `group` | `interaction` 交互、`bulk` 批量、`engineering` 工程、`exploration` 探索。各行业共享同组额度。 |
| `rule`、`rules` | [内置规则键](activity-rules.md)及合并的规则条数。恢复日志里不在现有索引内的键只计入 `other`。 |
| `prospect` | `true` 表示本次配对兑现的勘探附加分，单独计入采矿冶金行业和探索组。其余为 `false`。 |
| `late` | `true` 表示早于最近保留的 24 个活动小时，按超额比例使用最早留存时段的剩余额度，不新增勘探配对。仍保留原采集小时，按时段分析封顶时应单独列出。 |
| `portions` | 本次完成的整份数量。16 块下界岩或 100 格同类里程各为一份，可能含以前批次的余量。附加分行填 0。`other` 可能混有多种计量单位。 |
| `raw_points` | 本次新增的原始活跃分，单位为整分。 |
| `discounted_units` | 按全额与超额比例折算后、应用上限前的内部单位。20 单位为 1 活跃分，20,000 单位为 1 贡献值。 |
| `hour_lost_units` | 折后量中超过本小时剩余额度的部分。 |
| `day_lost_units` | 先去掉小时损失后，仍超过本 UTC 日剩余额度的部分。两个上限同时生效时不会重复计损失。 |
| `paid_units` | 本次真正进入个人活跃进度的内部单位，含不足一整点贡献值的零头。 |
| `dig_points`、`ore_points` | 普通计分行记录新增的有效掘进额度、矿物潜力，单位为整分。两者各按岩层类别截到每小时 6,000。附加分行两项填 0。 |

同一行应满足 `discounted_units = paid_units + hour_lost_units + day_lost_units`。普通衰减造成的损失为 `raw_points × 20 - discounted_units`。例如一个全新小时内只成功敲钟 6,001 次，原始 6,001 分，折后 30,002 单位，其中 2 单位因小时上限未计入，实际增加 1.5 贡献值进度。若当日交互额度用尽，下一小时首次有效敌对击杀的 40 单位全记为日上限损失。

### 怎样看勘探配对

先挖一块远古残骸，基础分行显示 `portions=1`、`raw_points=1` 和 `ore_points=249`。同一小时再挖两块下界岩，尚未凑满 16 块，但增加 1 分掘进额度，所以会有 `portions=0`、`dig_points=1` 的普通行，以及 `prospect=true`、`raw_points=1` 的附加分行。没有产生成份计分或新掘进额度的零头不单独记录，仍由账本保存。

附加分行的 `rule` 是本次配成一对的触发规则，上例为 `mine/minecraft:netherrack`。同批次内按规则键排序后结算，不能用日志先后推断玩家操作顺序。计算附加分时只加 `prospect=true` 的 `paid_units`，不要再加 `dig_points` 或 `ore_points`。

## 扶持、实际发放与签到

以下记录与业务共用事务。只有提交成功才进入观测队列。`calendar_day` 是[签到配置时区](../extensions/check-in.md)的 `yyyy-MM-dd` 日期，与 UTC 日和游戏核算日分别处理。

| `kind` | 字段和处理方式 |
| --- | --- |
| `activity_support` | `game_day`、`industry`、`work_units`、`bonus_units`。关日时给符合扶持条件且有正奖励的玩家逐行业记录。个人工作量已按每行业每日 20,000 单位截取，奖励等于 `min(work_units, 8000)` 整除 4。只加 `bonus_units`。 |
| `activity_payout` | `amount` 为本次实际发放的整数贡献值。`earned_units` 是包含扶持的行为累计进度。`expected` 是含历史建设度及旧已付下限的累计应发整数，`paid_total` 是本次发放后的累计实付。余额或收入空间不足时可能部分发放。累计量不跨行相加。 |
| `online_time` | `calendar_day`、`seconds`、`total_seconds`、`required_seconds`。约每分钟及停服刷批时记录实际新增秒数，包含已签到后的挂机时间。离线前的不足一分钟部分随下次刷批提交。只汇总 `seconds`。`total_seconds` 是当天已提交累计，上限 86,400。`required_seconds` 是签到门槛。 |
| `daily_checkin` | `calendar_day`、`cycle_day`、`amount`、`total_seconds`。成功领取时记录周期中的第几天、实际贡献值和当时的累计在线秒数。零奖励日也可能签到成功。 |
| `event_checkin` | `calendar_day`、`amount`、`queued_items`、`custom_reward`。记录活动签到直接发放的贡献值、排入领取队列的物品数和是否含扩展奖励。入队不代表已经领取。活动 ID、标题和自定义数据均省略。 |

## 统计队列是否赶得上

`statistics_health` 为主线程每分钟读取的无玩家快照，只读取开关和计数器。判断压力时应比较连续样本。

| 字段 | 排查方法 |
| --- | --- |
| `enabled`、`history_ready` | 节点是否启用统计、历史规则是否就绪。前者不代表当前日期的规则已经同步。 |
| `pending_batches`、`pending_keys`、`journaled_batches` | 待提交批次数及键数、其中已写入恢复日志的批次数。正在提交的批次仍在待处理队列里。 |
| `buffered_keys`、`activity_keys` | 还在内存缓冲中的键数，含其中的个人行为键数，不含待提交键。 |
| `max_keys`、`buffer_full` | `buffered_keys + pending_keys` 达到 50,000 时显示已满。接近上限时，需同时新增多个键的操作也可能暂缓。 |
| `journaling`、`flushing` | 分别表示正在写恢复日志、正在执行数据库提交。若连续多次积压上涨，结合数据库和磁盘状态检查。 |
| `journal_full`、`max_journal_bytes` | 统计恢复日志触及 64 MiB 保护时会暂停新采集。应先排查提交失败并保留恢复文件。这一限制与观测日志的保留空间独立。 |
| `closing_day`、`last_closed_day` | 节点是否正在标记已关日、当前进程已确认的最近游戏核算日。初始值 -1。尚须等待主服结算窗口或旧批次时，关日可能落后。 |

## 验证范围

`verifyActivity` 和 `verifyRewards` 在独立临时目录读取导出的 JSONL，检查批次重放、扶持、配对、两类封顶损失、明细与其余合计、签到回滚、重复发放、在线秒数、积压和脱敏。测试没有测量高负载生电服的 CPU、磁盘吞吐或每刻耗时。
