# 贡献值模组 · Velocity 双服升级

适用环境为 Minecraft Java 26.3、Java 25、Fabric Loader 0.19.5 或更高版本。生电服已经使用共享 MySQL，两个后端已经通过 Velocity 连通。请先看本页，再对照包内 `服务端部署/部署指南.html` 的群组服章节。所有模板仅作示例。

## 先看哪些东西要保留

| 节点 | 需要改动 | 需要保留 |
|---|---|---|
| 生电服 | 更换 JAR，先启动迁移 | 原世界、原数据库、原节点编号、奖励规则和本地统计恢复日志 |
| 搜打撤 | 安装同版 JAR，配置为副服，准备独立虚空世界 | 原有代理路由、端口、转发密钥。已在运行的搜打撤世界继续沿用 |
| Velocity | 核对玩家 UUID 转发 | 无需安装本模组，不重建现有代理 |
| 玩家 | 已装模组的更新到同一构建，原版玩家换外观包 | 原版玩家仍可用箱子菜单进入搜打撤 |

1. **核实旧库。** 如果生电服的 `config/contribution/server.json` 仍是 `embedded`，先暂停。修改连接字符串不会把本地 H2 资产带入 MySQL。记下实际库名、一个老账号的 UUID、余额、历史总收入、外观和持仓。
2. **统一停服。** 暂停接人，等玩家撤离和交易结束，正常停止所有写库节点。保留同一时间点的共享库备份、两服世界、配置、旧模组、资源包和代理配置。不要删除或跨服复制 `<世界>/contribution/statistics-journal`。
3. 选择生电旧库，执行 `验收/数据库只读核对.sql`，记录版本、账户和汇总金额。0.12.1 正常为 V53，1.0.0 至 1.3.1 使用 V54。若有失败的迁移记录，先在备份副本查清原因。
4. 两端 `mods/` 各放一份 `共用模组/` 中的 JAR。旧版移到备份目录。已有适配 26.3 的 Fabric API 0.161.0 或更高版本时跳过 `缺少依赖时才装/`。随包的 Fabric API 来自 [FabricMC](https://github.com/FabricMC/fabric)，保留原始发行文件及许可。驱动和迁移工具已内置。

## 首次接入搜打撤

只将原生电服的 `config/contribution/server.json` 安全复制到搜打撤端同一路径。已有配置的按字段合并。不要把真实配置交给玩家。

| 配置项 | 生电服 | 搜打撤服 |
|---|---|---|
| `serverId` | 保持原编号，例 `survival` | 唯一编号，例 `raid` |
| `mainServer` | `true` | `false` |
| `statisticsServers` | `["survival"]` | 同左，排除搜打撤 |
| `database.mode` | `mysql` | `mysql` |
| 数据库与公共规则 | 原库、原设置 | 同一实例同一库，沿用主服奖励与时区 |

生电服原编号如果是 `main`，两份名单都用 `["main"]`。保留其他实际参加结算的服。不要把任何统计恢复目录复制过去。异机或容器要检查 JDBC 地址可达，主服有建表权限，两个节点均有业务读写权限。非空环境变量 `CONTRIBUTION_DB_PASSWORD` 优先于配置密码，记得给两个启动进程分别设置。

**仅首次新建搜打撤世界时**，将以下四行按键合并到搜打撤服的 `server.properties`。示例世界名 `raid_void` 必须尚未生成。已有普通测试世界请另存保留。不要覆盖原有网络设置。

```properties
level-name=raid_void
level-type=minecraft:flat
generate-structures=false
generator-settings={"biome":"minecraft:the_void","layers":[{"block":"minecraft:air","height":1}],"structure_overrides":[]}
```

启动前，将 `服务端部署/common/world/contribution/gameplay.json.example` 复制为搜打撤端的 `raid_void/contribution/gameplay.json`，内容为 `{"mode":"raid"}`。当面板指定其他存档名时改为相应目录。已有搜打撤世界只需核对标记。生电服不要放此标记。两端禁用相互之间的背包、装备、副手、末影箱和玩家存档同步。

## 启动与验收

1. 先开生电主服，等待 `CONTRIBUTION_WORLD mode=survival` 和 `Database is available for server_id=原编号`。从 0.12.1 升级会自动执行 V54，新增四张搜打撤表。无需手工导入 SQL。若原来已经是 V54，不重复迁移。
2. 再开搜打撤副服，检查 `CONTRIBUTION_WORLD mode=raid`、`Raid void dimension count=1`、`Database is available for server_id=raid` 和 `Raid hub ready`。只看 `Done` 不够。运行只读核对 SQL 或 `/contribution admin server diagnose`，两服的构建号与包内 `验收/*-release.json` 一致。登记记录不代表在线。
3. 给原版玩家发 `原版客户端/` 内的 ZIP 并启用，或更新现有资源包直链和 `校验值.txt` 中的 SHA-1。自行合并材质后按最终文件重新计算。不要把部署整包发给玩家。
4. 用老账号从代理切服，核对两边 UUID、`/contribution query` 和原有资产。生电背包放一块石头，到了搜打撤应看到大厅、冒险模式和独立背包，返回生电时石头仍在。
5. 在搜打撤用 `/raid` 选择免费巡检包。开桶拿一件物品，常开出口站稳 15 秒，检查仓库并重登。无需消费贡献值。先撤离再切服。验收通过后开放入口。

遇到新账号、错误世界或迁移异常时先暂停接入，检查原库、UUID、世界路径及启动日志。若必须回退，停全部写入端，保留故障现场，并一起恢复同一时间点的数据库、世界、配置、JAR 和资源包。只换旧 JAR 无法撤销数据库变化。回退会丢失备份之后的变更。
