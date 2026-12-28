# 开发工具入口

下列命令在仓库根目录执行。游戏发布时只需模组和资源包，工具和试验存档都留在开发机。

|工作|入口|实现与说明|
|---|---|---|
|构建|`code/run-gradle.ps1 build --offline`|先生成文档，校验成功后按 [安装脚本](../install-built-mod.ps1) 备份并替换指定位置的模组和资源包|
|发布维基|`code/tools/update-documentation.ps1`|[数据源与维护](../../documentation/README.md)，生成器在 [wiki](wiki/)|
|物品设计表|`node code/tools/build-raid-sheet.mjs --prior <旧表.xlsx> --out <新表.xlsx>`|[raid](raid/) 读取 Java 定义，与图鉴共享物品来源、整桶概率、敌人和场地|
|美术与模型|`node code/tools/art/create-raid-art.mjs`|[art](art/) 存放基础绘图、体素网格和搜打撤美术源。原有 `create-armor.mjs`、`create-wings.mjs` 等命令路径保留|
|图形界面|[ui-smoke](ui-smoke/README.md)|客户端测试用的独立类路径与画面采集|
|搜打撤实机|[raid-lab](raid-lab/README.md)|真实专服、原版客户端、模组客户端、Velocity、配对存档、热更新与性能试验|
|模拟与反馈|[demo](../../demo/README.md)|回放、交易对照和脱敏记录汇总|

行业定义、资源包导入、注册表导出和命令行构建入口保留原路径。应先确认导入源，避免用生成结果覆盖维护中的原始数据。
