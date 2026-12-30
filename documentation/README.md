# 贡献值模组维基

访问[项目维基](https://jinrishishanqu.github.io/contribution-mod/)，或双击 [index.html](../docs/index.html) 即可离线浏览。分享时复制整个 `docs` 目录，页面、样式、搜索、贴图和[命令工作簿](../docs/commands.xlsx)都在里面。

## 先找答案

- [搜打撤首局](../docs/raid.html) · [物资](../docs/raid-items.html) · [敌人](../docs/raid-foes.html) · [战斗实录](../docs/raid-film.html) · [地图与实测记录](../docs/raid-records.html) · [开服指南](../docs/raid-server.html) · [模板 ZIP](../docs/raid-server-kit.zip)。

- 第一次进服，先读[玩法入门](../docs/basics.html)。想查为什么还没到账，读[活跃分与贡献值奖励](../docs/rewards.html)或[签到与活动](../docs/checkin.html)。
- 按 `/` 或 `Ctrl + K` 搜索。试试「头颅」「胸甲添翼」或 `/stock portfolio`。用方向键切换结果，回车跳转，`Esc` 关闭。
- [合成配方](../docs/recipes.html)按工作站与用途分组。进入一类配方后可按产物或材料过滤。[武器皮肤](../docs/weapon-skins.html)与[进度条件](../docs/advancement-details.html)也能在页内筛选。
- [命令速查](../docs/commands.html)可按命令、用途或权限过滤。点击“复制”只把示例写入剪贴板。带尖括号的模板请先替换参数。调整余额、买卖股票或修改商品前先核对目标。
- 禁用脚本后可通过分类导航、章节目录及普通链接浏览。完整数据在可展开的补充资料中。

## 修改内容

[维基内容设计](../design/infrastructure/wiki-content-design.md)说明每页解决的问题。编辑时保留已有页面和章节标识符，避免收藏链接失效。

| 要改什么 | 编辑位置 |
| --- | --- |
| 首页入口、常见问题、正文与章节 | `source/site/pages/*.json` |
| 导航与页序、主题摘要 | `source/site/site.json`、`source/site/editorial.json` |
| 译名和术语 | `source/site/names.json`、`source/site/translation-source.json`、`../code/tools/wiki/wiki-editorial.mjs` |
| 物品示意、图片来源、外观清单 | `source/site/visuals.json`、`source/site/media.json` |
| 配方、进度、皮肤数据的呈现 | `../code/tools/wiki/wiki-game-content.mjs`、`../code/tools/wiki/wiki-media.mjs` |
| 命令权限、用途、示例、说明 | `source/catalog.json` |
| 共享页面结构、离线链接和索引 | `../code/tools/wiki/wiki-layout.mjs`、`../code/tools/wiki/wiki-site.mjs` |
| 显示和交互 | `../docs/assets/wiki.css`、`../docs/assets/site.js` |

## 更新贴图

仅在游戏资源或模组外观变化时需要重新导入。从仓库根目录执行 `python code/tools/import-wiki-media.py --assets "<解压后的 assets 目录>"`，目录下应有 `minecraft/items` 和 `minecraft/textures`。导入器使用 Pillow 和 NumPy。

直接显示的贴图保留原字节，位于 `docs/assets/images/source/`。模型、动画描述和生成缩略图所需的源图存入 `documentation/source/media/`。`source/site/media.json` 用相对标识和哈希管理两处文件。合成的静态图位于 `docs/assets/images/icons/`。普通构建和浏览无需本机游戏资源目录。原版美术归原权利人所有。

原版对话框预览使用游戏图集，与网站缩略图分开维护。更新游戏版本或皮肤时，在完成 Loom 依赖准备后运行 `python code/tools/index-dialog-sprites.py`。可用 `--jar` 指定同版本客户端 JAR。将生成的 `code/src/main/resources/contribution/dialog-sprites.json` 与资源一起提交。`verifyDialogs` 检查图片、语言选择和原版回退。

## 生成和检查

在仓库根目录执行以下命令。项目环境见[开发说明](../code/README.md)。生成器需要 Node.js 和 `@oai/artifact-tool`。开发机默认使用桌面运行时，也可将 `CONTRIBUTION_DOC_NODE` 指向 Node 可执行文件，将 `CONTRIBUTION_DOC_MODULES` 指向含该依赖的 `node_modules` 目录。Pages 直接使用生成文件，无需这些工具。

```powershell
./code/tools/update-documentation.ps1
./code/run-gradle.ps1 verifyDocumentation --offline
node code/tools/audit-wiki-site.mjs --desktop
```

前两步同步导出命令、生成页面、搜索索引、[单文件入口](wiki.html)和[命令工作簿](commands.xlsx)，并核对源码、设计、文档源与发布文件的指纹。修改命令表前请保留手工改动，把需要持续维护的内容写回 `source/catalog.json`。常规 `build` 已包含生成和校验。最后一步需要 Playwright 与 Edge 或 Chromium，可设置 `WIKI_BROWSER`。离线分发请复制整个 `docs/`。兼容入口 `documentation/wiki.html` 通过 `../docs/assets/` 加载图片。

首页会自动嵌入当前样式、交互脚本和首页原图。修改这些资源后要重新生成站点。保留完整的 `assets/` 目录，专题页仍从这里加载资源，首次使用全站搜索时也要读取索引。浏览器校验会检查首页的额外请求、图标原始字节、索引加载失败后的重试和取消搜索。排查首访缓慢时，分别记录 HTML 首字节、主图出现、交互就绪和复访命中缓存的时间。

桌面验收先复制站点以测试脱离仓库的链接和资源。无论复制、启动浏览器还是校验过程中出现异常，脚本都会尝试关闭浏览器并回收本次临时副本。验收截图继续放在 `code/build/documentation/site-previews/`。

## 发布到 GitHub Pages

仓库 [Settings → Pages](https://github.com/Jinrishishanqu/contribution-mod/settings/pages) 使用 `Deploy from a branch`，选择 `main` 的 `/docs`。这个设置只需做一次。`docs/.nojekyll` 让 Pages 原样发布静态文件，所有站内路径都相对于当前页面，站点可在 `/contribution-mod/` 子路径和本地运行。

1. 保持页面名、章节锚点和历史链接稳定。修改正文或代码后运行上面的命令。生成的 HTML、搜索索引、工作簿和清单请从源文件更新。
2. 检查 `git status`，同一次提交包含源文件、`documentation/manifest.json`、两份兼容产物和完整 `docs/`。只把公开阅读需要的文件放在 `docs/`。删除页面时清理对应旧文件，校验会报告多余文件。
3. 推送到 `main` 后查看 [Pages 部署记录](https://github.com/Jinrishishanqu/contribution-mod/deployments)。在[线上首页](https://jinrishishanqu.github.io/contribution-mod/)核对版本，搜索 `/shop`，打开 [资源包说明](https://jinrishishanqu.github.io/contribution-mod/resourcepack.html) 和 [工作簿](https://jinrishishanqu.github.io/contribution-mod/commands.xlsx)。若首页仍是旧版，先对照部署的提交编号，再排查浏览器缓存。

## 搜打撤内容维护

`source/site/pages/raid.json` 记录首局流程，`commands-raid.json` 解释两套操作，`raid-items.json` 只维护图鉴导语。`code/tools/raid/raid-catalog.mjs` 同时生成网页表格和物品设计表的数据。地图表追加在 `raid` 的 `fields`，敌人表按地图追加在 `raid-foes`，录像按敌人编号与 `raid-records` 关联，`raid-probabilities.mjs` 区分主格与整桶出现率。价格和掉落要先改服务端，再用旧表作为 `--prior` 向**新文件**迁移意见，原有表格不覆盖。普通文档刷新不会写玩家设计表。

新截图放在 `docs/assets/images/game/`，在 `source/site/atlas/captures.json` 记录版本、说明、模式和原图 SHA-256，同时添加到总览和相应文章。`raid-lobby` 和 `raid-vanilla` 来自纯原版 Java 26.3 启用资源包后经 Velocity 进入本地群组服，1.3.0 的实拍使用隔离的 26.3 测试客户端和输入探针，模组面板和原版资源包端按图标注。新显示器下先在 `sessions` 登记实测最大化尺寸和版本，再给图像加 `session`。未指定场次的旧图使用图集的原始尺寸。每张原图核对尺寸和 SHA-256。物资和敌人图鉴精灵图与资源包由同一脚本 `node code/tools/art/create-raid-art.mjs --bestiary` 生成，不单改网站一侧。`node code/tools/audit-wiki-site.mjs --desktop` 在临时副本验证桌面端。

## 搜打撤资料和试玩包

`source/site/pages/raid-server.json` 是在线开服指南和试玩包内离线说明的共同来源。带 `template` 的代码块生成 8 份 `.example` 文件，保持纯示例，勿填真实服配置。`code/tools/wiki/raid-server-kit.mjs` 使用构建环境的 `jszip` 3.10.1，将这些模板和不依赖脚本的 `部署指南.html` 打成 `docs/raid-server-kit.zip`。命令工作簿与 `raid-items.xlsx` 分开，后者直接复制仓库中维护的物品设计表，保留已填的建议。

[战斗实录](../docs/raid-film.html)可用 `#raid-film-gantry` 指向悬吊蟹，或用 `#raid-film-gantry-step` 打开第一帧。`source/site/raid-frames.json` 按敌人编号保存试玩包的原始采样毫秒数和每张拼图的 SHA-256。`docs/assets/images/raid/frames/` 内的文件与试玩包同名同内容，独立站点无需读取本地试玩包。每行 4 帧、每张最多 4 行。更新时按拍摄工具输出的 `clips.json` 同步 `samples` 和对应的 `sheets` 文件校验值。动图编码会合并相同画面，不能按动图页数重建采样时间。

`iter/data/45-film.csv` 记录 24 段实机录像，文件名由敌人编号决定。`docs/assets/images/raid/` 存只在点击时加载的 WebP 和 `iter/media/` 下第 36、39 轮的两张场地示意图副本。原始数据和实验条件见[系统复盘](../iter/45-系统复盘-随机敌人与实装.md)。更新录像时须同时核对索引、地图归属、帧数、录像和试玩包。所有新增文件随站点清单校验。

完整构建通过后，从仓库根目录运行 `python code/tools/raid/package-preview.py outputs/1.3.0-raid-preview code/build/preview-export`。第一个目录是同一玩法构建已解压的实录包，保留完整的 `SHA256SUMS.txt`。第二个目录放置两个新 ZIP。工具会检查原始文件、正式构建号、清单、录像和物品表，替换打包副本里的正式产物，加入部署目录，同时导出离线维基。目标文件已存在时换空目录，源包与工作簿不会被覆盖。部署模板可以单独分享，玩家试玩请使用完整试玩包。
