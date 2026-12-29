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
|八图零件与实物争用|`parts.py`、`parts.py --modded`、`rivals.py`|传送定位，实点箱子与菜单，核对改装、折页、门、边走边撤和同矿竞争。`--maps archive` 可单测书库|
|武器与穿戴|`armory.py --weapons forge anchor gale --plate parasol`、`formation.py`|真实购买与配装，在测试场控制守卫、生命与站位，比较合作、争夺和遮挡|
|首领主动反制|`counters.py`、`counters.py --modded`|默认资源包端。`--maps grove grove grove` 重复同一首领。传送到起点，实际按键移动或射箭，再核对个人回执|
|八图精英和首领|`encounters.py`、`encounters.py --pack`、`duel.py`|前两项含调血与定位，后者用客户端按键躲避和打断。可加 `--maps forge` 单独测铸造厂|
|组队、友伤、争夺、未入场断线|`party.py`|本机两名客户端，检查分开指路、单人再战核对、合作撤离通知和两份中断记录|
|服端停机、重连和托管返还|`restart.py`|带入已购买的气动镐，正常停服后两次登录，再出售核账|
|干净世界及配对|`worlds.py` 后运行 `integrated.py`|新世界暂存于 build 内，单人测试使用额外副本|
|群组登录、实物隔离与账本|`cluster.py`，再加 `--modded` 跑另一种客户端|独立 MySQL、Velocity、两台后端和一次性离线身份|

### 一个客户端内连续检查

修改战斗或物品后，可运行 `python -B -X utf8 code/tools/raid-lab/cluster.py --eula $env:TEST_SERVER_EULA --modded --recheck angler stinger`。同一个客户端先在生电后端登录，完成转服、兑换和实物隔离检查，在出击中逐件检查 148 个物品名、样式与模型编号，再中途转服并回到搜打撤完成指定首领的对战。跨服阶段采用正常随机名单，固定对手只在后续指定的场次中使用。每场独立核对回执。`--recheck` 后不填名字时只追加物品检查。省略 `--modded` 可走箱子菜单和独立包。切换已加载的模组集合才需要单独启动另一种客户端。录制的 `--showcase` 也支持同次运行中换机位和出场名单。打包、离线动图编码和文档生成不会启动游戏。

在测试服用 `responses.py` 复测单项时，先在索敌范围外等待 5 秒，让初次区块加载与短暂的输入提示错开。仍需客户端实际看到提示并完成操作。记录超时及失败，不要只汇总重试结果。

如需纯原版人工验收，在 `cluster.py` 参数里加入 `--vanilla <本机的26.3版本目录>`，不要同时加 `--modded`。启用发布版资源包，只读本机游戏文件并核对客户端与官方依赖摘要，走 `net.minecraft.client.main.Main`，不加载 Fabric、贡献值模组或输入探针。独立临时身份经 Velocity 直达测试大厅。由玩家输入 `/raid`，在箱子菜单选地图，返回大厅核对地图图标，最大化后按 F2，再正常退出本次测试窗口。脚本只证明进服且存在截图，交互结果还要查看原图。测试后端、代理和临时库随客户端退出。

以上 Python 脚本在 `code/tools/raid-lab/` 下。用法例如 `python -B -X utf8 code/tools/raid-lab/gametest.py --eula $env:TEST_SERVER_EULA`。`integrated.py --mods <目录>` 只复制所指定可信版本的其他模组 JAR。存档复制与正式安装分开。`cluster.py` 使用本地 `.test-tools/mysql-8.4.6-winx64`、`code/build/raid-lab/deps/velocity-4.4.1.jar` 与 `FabricProxy-Lite-2.12.0.jar`，运行前核对两份代理组件的文件摘要。允许通过 `--seed` 复用正常停服且零账号的实验库副本。严禁填写正式库。详见[跨服试验](../../../iter/14-Velocity真实换服.md)。

`lab.py` 复用 [ui-smoke](../ui-smoke/README.md) 的启动和类路径工具。每次创建独立运行目录，保留屏幕、日志及测试世界。不要分发测试目录，尤其是测试服转发密钥、日志与本地路径。只有正常退出和断言完成后才认定通过。`party.py`、`maps.py`、`integrated.py`、`live.py --check` 与 `cluster.py` 的自动玩家场景还会在关服后独立检查本地反馈中结算和订单条数、金额或结果，避免界面显示成功却出现重复到账、漏记或记错后端。GameTest 的模拟刻会加速，耗时不要外推到线上。

## 敌人与装备回归

先导出上文的开发类路径。默认写入 `code/build/raid-lab`。如果区块同步写入明显变慢，可把环境变量 `CONTRIBUTION_RAID_LAB_WORK` 设为另一块本机磁盘上的独立临时目录，录像转码时也使用同一个目录。依赖、已接受的 EULA、正式包和空白数据库模板仍取原路径。请为批量采样预留足够空间。`verifyRaidMission` 检查随机分布、配对、反制与击倒解锁，`verifyRaidArt` 检查原版物品回退、装备层、警示图、关节与头像，`verifyRaidFrame` 检查卡片、手中物品本名及铁砧覆盖，`verifyRaidStore` 检查离场快照和并发结算。运行场景前先在同一份 JAR 上通过这些检查。所有命令默认用不带本模组、装独立包和测试输入驱动的客户端。可选 `--modded` 切换到装有本模组的客户端。`observers.py` 自带两端。

```powershell
code/run-gradle.ps1 -I tools/ui-smoke/paths.gradle jar uiSmokePaths verifyRaidMission verifyRaidArt verifyRaidFrame verifyRaidStore verifyRaidScreen --offline
$lab = "code/tools/raid-lab"
python -B -X utf8 "$lab/beasts.py" --eula $env:TEST_SERVER_EULA --maps depot grove reef --draw 1
python -B -X utf8 "$lab/eliteplay.py" --eula $env:TEST_SERVER_EULA --paired --export
python -B -X utf8 "$lab/bestiary.py" --eula $env:TEST_SERVER_EULA --pictures all --export
python -B -X utf8 "$lab/observers.py" --eula $env:TEST_SERVER_EULA --map depot
python -B -X utf8 "$lab/responses.py" --eula $env:TEST_SERVER_EULA --modded --export
python -B -X utf8 "$lab/responses.py" --eula $env:TEST_SERVER_EULA --cases crucible --cross-pool
python -B -X utf8 "$lab/protection.py" --eula $env:TEST_SERVER_EULA
python -B -X utf8 "$lab/counters.py" --eula $env:TEST_SERVER_EULA --modded --timings
python -B -X utf8 "$lab/wardrobe.py" --eula $env:TEST_SERVER_EULA
python -B -X utf8 "$lab/wardrobe.py" --eula $env:TEST_SERVER_EULA --modded --fast
python -B -X utf8 "$lab/armory.py" --eula $env:TEST_SERVER_EULA --weapons rail echo silence wasp bloom tow rain
python -B -X utf8 "$lab/guide.py" --eula $env:TEST_SERVER_EULA --modded --map forge --draw 0
python -B -X utf8 "$lab/guide.py" --eula $env:TEST_SERVER_EULA --map depot --draw 1
python -B -X utf8 "$lab/motion.py" --eula $env:TEST_SERVER_EULA --bosses gantry taiko --phase-two --seconds 5.6
python -B -X utf8 "$lab/motion.py" --eula $env:TEST_SERVER_EULA --bosses gantry --view 2.6 2.1 -3.5 --phase-two --seconds 5.6
```

- `beasts.py` 复核近战、描边与挂载回收。`bestiary.py` 用仅在临时服务器加载的夹具遍历 8 图、4 个选取编号。编号 0～3 依序测试首领 1、2、3、1 和四对精英，固定名单只服务于覆盖测试。默认共 32 局 96 次接触。可以按 `--draw 3 --maps forge` 补测。它在各自出生锚点上方搭平地，校验实际挂载、发招、破绽和销毁，控制台收尾。分布要看正式 `RaidCast` 的种子测试。
- `observers.py` 保留正式随机抽选，两台客户端先后靠近。先加入的人撤离后，另一人仍能看到与击杀首领。核对两个结算时刻的状态和乘客顺序警告。`responses.py` 用原版输入复现新增 16 位首领的反制，选择 `--cases pollen angler taiko` 也可单测。`--cross-pool` 让沸釉第二段折返，预期会受伤。`protection.py` 对照护身纸符与无保护时的近身和蓄力判定。
- `eliteplay.py --paired` 在同一出生锚点条件下分别检验角印夹道、压盖、借浪、疾跑、箭射五项。触发前只用真实按键、近战或箭矢，不给抗性。清场在记录结果以后。`--cases wax skate` 可单测。`prepare_post` 在 17 格索敌范围外短暂停留，等客户端完成初次区块加载，再移到固定起点。
- `check_receipts` 用停服后的事件文件核对个人回执、交易、三名敌人的反制数和总数。`--export` 由 `bestiary.py`、`eliteplay.py` 和 `responses.py` 提供，在隔离服用管理员控制台导出一次，交给摘要脚本读入两遍并校验去重。只分享筛选过的统计，勿复制测试身份、临时转发凭据、世界或数据库目录。
- `wardrobe.py` 用测试服务端的物品柜逐个核对 148 件，包含本名、悬停文案、斜体、模型编号、穿戴槽与指向。`--fast` 跳过部分拍摄。`armory.py` 的交易、装填和命中均走真实玩法路径。`guide.py` 在最大化窗口操作八张图的图鉴、单体资料、局内名单与导航。在受控界面内把悬停点移出卡片以免遮挡画面，不挪动桌面鼠标。追踪西电后轮流选中短剑和行动终端，读取组件并分别截取物品名。
- `motion.py` 等待区块加载后在最大化窗口隐藏 HUD、固定取景。`--showcase` 按首领自动决定机位、站位、阶段和长度，允许同一批内混用多种镜头，优先于手动取景参数。手动指定时，`--phase-two` 先打到半血以下，用客户端收到的当前生命与最大生命核对阶段。默认第一人称，保留命中、击退和视角变化。`--view X Y Z` 用仅在测试客户端创建、不加入世界的 Marker 固定相机，坐标以首领起点为原点。`--focus-z` 可沿冲锋路径移动取景中心。铸造厂等会点燃玩家的场地可给 `--view` 加 `--third-person`。相机沿观察方向前移四格，再用原版第三人称后视退回，保留场地和角色身上的火焰。障碍物可能使原版相机拉近，应让视线畅通。镜头复位后才撤离。`film` 让仅用于测试的客户端在刻末请求原版截图，`take` 返回每帧的单调时钟时间。这样磁盘请求轮询不会卡住每张截图。最终录制工具每段最多 95 帧，按窗口分辨率再限制为不超过 704 MiB 的原始像素。目标每秒 15 帧，掉帧不追补。截图回调交付原版图像，结束后工作线程逐张编码 PNG 并释放。只有录制专用的临时客户端使用最大 2304 MiB 的 Java 堆和额外 GC 日志。截图请求时刻和用户屏幕实际刷新时刻可能相差一帧以上。截图、抗性、姿态指定和最后的清场指令应与实战难度测量分开。
- `node code/tools/raid-lab/clips.mjs motion-目录后缀` 使用本机可选的 `sharp` 0.35.5 等比缩小并编码静音 WebP。可跟多个目录名，`motion-目录后缀:gantry,smith` 表示只用这个目录内列出的镜头，不允许同名重复。若配置了临时工作盘，找不到指定批次的 `motion.json` 时，按同一目录名去 `code/build/raid-lab` 查找。整批使用同一个来源。采样间隔按原记录播放。旧记录含不足 12 毫秒的间隔时从下一帧调剂，总时长不变。最后一帧停留 550 毫秒。逐帧图每张最多 4 行 4 列，按原时间排序，没有插入计算生成的中间帧。
- 更新维基后执行 `node code/tools/raid-lab/showcase.mjs` 生成离线选片页，`node code/tools/raid-lab/check-showcase.mjs` 用本地 Playwright 检查两种桌面窗口、选片和各张逐帧图的边界。输出在 `code/build/reports/raid/film/`。如要分发，按 `clips.json` 的 `id`、`sheets` 选取动图和分帧文件，保留 `战斗实录.html` 和 `raid-foes.png`。单个 WebP 可单独查看。录制和回放工具均不进入模组或资源包。
- 非交互探针在客户端主线程调用 [SDL_SetWindowFocusable](https://wiki.libsdl.org/SDL3/SDL_SetWindowFocusable) 并记录实际窗口标志，降低桌面输入干扰。点槽前核对容器、菜单实例、槽号与期望名称。遇到 `stale` 时检查原界面，避免点击另一个容器。`live.py` 的人工输入模式和纯原版启动不走这项窗口设置。
- 窗口客户端按单个场景串行运行。生成工作簿、浏览器渲染或全量 Gradle 校验时避免并行记录实时动作。探针等待上限按现实时间算，主机卡顿时先查服务端慢刻、自动保存和客户端日志，再单独复现。原有落点、逃离和伤害断言保持启用。

## 按阶段复核慢刻

给 `counters.py` 加 `--timings`，一次性测试服会加载额外计时探针。按正常流程退出后，用 `python -B -X utf8 code/tools/raid-lab/timings.py <本次测试目录>/server` 重新汇总。`tick-samples.csv` 仅在结束时写出，原始时间单位为纳秒，报告换算为毫秒。`interval` 表示相邻刻开始时间的间隔，包含等待。`tick` 从处理网络包开始，包含 Fabric 末尾事件。`engine` 覆盖搜打撤主循环，其中含 `print` 与 `guards`。不能把这些嵌套项相加。地形写入引发的照明、区块加载和自动存档等异步或后续开销仍可能落在主循环以外。

计时上限 36,000 刻。超过上限、没有出招或测不到内部阶段时，分析器直接报错。建议一次覆盖全部八张图。`--maps grove grove grove dune frost bloom reef archive depot forge` 通常可以覆盖第 6,000 刻自动保存。不同进程、暖机和磁盘状况会影响结果。只在隔离实验目录加载计时模组。

## 分开读装配与蓝图开销

`gametest.py --all-slots` 检查四场地轮转、场地缩小和残留清理。`pauses.py` 关联记录与 JVM 暂停。要单独比较生成器的分配量，先执行 `code/run-gradle.ps1 classes --offline`，再以 Java 25 运行 `java -cp code/build/classes/java/main code/tools/raid-lab/BlueprintProbe.java 32`。它按地图统计当前线程，输出每组的中位分配量和材料、出口距离校验值，不启动游戏。
