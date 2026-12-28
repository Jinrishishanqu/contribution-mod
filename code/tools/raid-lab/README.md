# 搜打撤开发和验证

适用于 Windows、Minecraft Java 26.3、Fabric Loader 0.19.5、项目自带 Java 25、Python 3.11 或更高版本。只在仓库根目录操作。测试服只监听回环地址，临时身份与真实存档分开。开发脚本、热替换组件和测试模组不进入发布 JAR。

## 保持游戏打开，修改后按回车

先编译一次 JAR 并导出开发类路径。`$env:TEST_SERVER_EULA` 指向维护者已经接受条款的本地测试服 `eula.txt`。使用 `-B` 可以避免在工具源码目录生成 Python 缓存。

```powershell
code/run-gradle.ps1 -I tools/ui-smoke/paths.gradle jar uiSmokePaths --offline
python -B -X utf8 code/tools/raid-lab/live.py --eula $env:TEST_SERVER_EULA
```

自动启动一个专用服和一份装本模组的客户端，进入虚空大厅。使用 `/raid` 开始。编辑 `code/src/main/java/cn/contribution/` 内的普通方法，保存后在启动终端按回车。看到两端 `OK` 后重新打开相关页面，或让游戏再次调用该方法。`menu` 打开行动界面，`status` 显示当前角色与屏幕，`quit` 保存并退出。需要还原就撤销源码修改，保存并再按回车。无需反复打开 PCL，也不会改启动器配置。

想保存后自动应用，可加 `--watch`。当前 Python 环境需有 `watchdog`，没有时省略该参数仍可按回车。只在这次启动的进程存活期间监听项目 Java 和客户端资源目录的系统变更事件。连续写入结束约 350 毫秒后合并处理，按 `Ctrl+C` 保存并退出。避免在此时运行全仓格式化。应用失败时看终端提示，回到源文件修正并再次保存。

```powershell
python -B -X utf8 code/tools/raid-lab/live.py --watch --eula $env:TEST_SERVER_EULA
```

- 所有源文件以启动时的版本为基准，改过源文件但旧 JAR 尚未包含这些改动时，请先执行上面的 `jar` 任务。工具只编译本次修改的 Java 文件。若编译报错，原有运行代码继续生效。
- `OK 0` 表示当前端尚未加载被改的类，首次使用时从新的编译结果读取。已有类通过 Java HotSwap 更新。客户端资源目录中已存在的文件变动会请求资源重载。修改某项常量时要考虑其他类已经内联的值。
- 方法执行到一半、已构建的房间、已创建的页面和静态初始化不会重跑。修改地图生成算法后再开一局。涉及数据库结构、窗口协议、注册表、Mixin、入口点、依赖、访问权限、新文件、类层次和持久状态时重新打包启动。若有一端报 `RESTART`，两端都退出再试，避免混用。
- 可选增强模式用 [JetBrains Runtime 25](https://github.com/JetBrains/JetBrainsRuntime/releases/tag/jbr-release-25.0.4.1b635.79)，允许部分结构变化（已实测新增与删除一个普通静态方法）。首次单独下载到 `code/build/raid-lab/deps/`，按发布页的 SHA-512 校验。无需更改系统 Java。

```powershell
python -B -X utf8 code/tools/raid-lab/live.py --setup-jbr
python -B -X utf8 code/tools/raid-lab/live.py --enhanced --eula $env:TEST_SERVER_EULA
```

[Fabric 开发文档](https://docs.fabricmc.net/26.3/develop/getting-started/launching-the-game)介绍了调试运行时的热替换。同样的思路也可使用 [IntelliJ HotSwap](https://support.jetbrains.com/hc/en-us/articles/40251995302034-HotSwap-in-IntelliJ-IDEA)。[Fabric Hot Reload](https://github.com/JHVIW/fabric-hot-reload) 适合单独开发客户端，其说明列明不支持服务端。本项目需要同一局中的两个进程同步更新，因此使用本地 `LabHotSwap` 与 [Java Instrumentation](https://docs.oracle.com/en/java/javase/25/docs/api/java.instrument/java/lang/instrument/Instrumentation.html)，仅在自己启动的两个临时 JVM 加载。不会连接已运行的进程、打开调试端口或向所有 Gradle 构建注入远程脚本。日常发布继续使用普通 JAR。`--check` 会在暂存副本切换标题并恢复，不修改工作区源码；`--check --watch` 额外验证临时中文语言文件与两端 Java 文件的保存、应用和回滚。`--check --walk` 进一步尝试外圈搜索、抵抗追兵和步行撤离。按输出分别判断热更与行动结果。

## 选择最快的验证方式

|想验证的内容|入口|边界|
|---|---|---|
|交易、匿名结算、托管、掉落、多人指引、布局、数据包|`code/run-gradle.ps1 verifyRaidWorld verifyRaidStore verifyRaidParty verifyRaidMission verifyRaidLayout verifyRaidFrame verifyRaidScreen --offline`|无需启动客户端|
|并行场地与重置|`gametest.py`|[Fabric GameTest](https://docs.fabricmc.net/26.3/develop/automatic-testing) 无窗口真实区块和实体，输出 `arena.xml`，加 `--all-slots` 同时装配四场并验证轮转。`pauses.log` 可与慢批次时间戳对照|
|原版箱子、专用界面|`chest.py`、`native.py`|普通客户端仍加载 Fabric API 与测试探针|
|装备损耗、场地机关、首领|`gear.py`、`maps.py`、`guard.py`|部分环节由测试服定位或施伤|
|冒险工具和异能|`workshop.py`、`powers.py`、`toolbelt.py`|拆障、铜座、属性、挖矿、异能冷却和临时道具|
|双聚落与返程|`survey.py`、`live.py --check --walk`|先取副格再取两个原件、实走一次返程|
|八图精英和首领|`encounters.py`、`encounters.py --pack`、`duel.py`|前两项含调血与定位，后者用客户端按键躲避和打断。可加 `--maps forge` 单独测铸造厂|
|组队、友伤、争夺、未入场断线|`party.py`|本机两名客户端，检查分开指路、单人再战核对、合作撤离通知和两份中断记录|
|服端停机、重连和托管返还|`restart.py`|带入已购买的气动镐，正常停服后两次登录，再出售核账|
|干净世界及配对|`worlds.py` 后运行 `integrated.py`|新世界暂存于 build 内，单人测试使用额外副本|
|群组登录、实物隔离与账本|`cluster.py`，再加 `--modded` 跑另一种客户端|独立 MySQL、Velocity、两台后端和一次性离线身份|

如需纯原版人工验收，在 `cluster.py` 参数里加入 `--vanilla <本机的26.3版本目录>`，不要同时加 `--modded`。启用发布版资源包，只读本机游戏文件并核对客户端与官方依赖摘要，走 `net.minecraft.client.main.Main`，不加载 Fabric、贡献值模组或输入探针。独立临时身份经 Velocity 直达测试大厅。由玩家输入 `/raid`，在箱子菜单选地图，返回大厅核对地图图标，最大化后按 F2，再正常退出本次测试窗口。脚本只证明进服且存在截图，交互结果还要查看原图。测试后端、代理和临时库随客户端退出。

以上 Python 脚本在 `code/tools/raid-lab/` 下。用法例如 `python -B -X utf8 code/tools/raid-lab/gametest.py --eula $env:TEST_SERVER_EULA`。`integrated.py --mods <目录>` 只复制所指定可信版本的其他模组 JAR。存档复制与正式安装分开。`cluster.py` 使用本地 `.test-tools/mysql-8.4.6-winx64`、`code/build/raid-lab/deps/velocity-4.4.1.jar` 与 `FabricProxy-Lite-2.12.0.jar`，运行前核对两份代理组件的文件摘要。允许通过 `--seed` 复用正常停服且零账号的实验库副本。严禁填写正式库。详见[跨服试验](../../../iter/14-Velocity真实换服.md)。

`lab.py` 复用 [ui-smoke](../ui-smoke/README.md) 的启动和类路径工具。每次创建独立运行目录，保留屏幕、日志及测试世界。不要分发测试目录，尤其是测试服转发密钥、日志与本地路径。只有正常退出和断言完成后才认定通过。`party.py`、`maps.py`、`integrated.py`、`live.py --check` 与 `cluster.py` 的自动玩家场景还会在关服后独立检查本地反馈中结算和订单条数、金额或结果，避免界面显示成功却出现重复到账、漏记或记错后端。GameTest 的模拟刻会加速，耗时不要外推到线上。

## 分开读装配与蓝图开销

`gametest.py --all-slots` 检查四场地轮转、场地缩小和残留清理。`pauses.py` 关联记录与 JVM 暂停。要单独比较生成器的分配量，先执行 `code/run-gradle.ps1 classes --offline`，再以 Java 25 运行 `java -cp code/build/classes/java/main code/tools/raid-lab/BlueprintProbe.java 32`。它按地图统计当前线程，输出每组的中位分配量和材料、出口距离校验值，不启动游戏。
