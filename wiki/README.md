# 贡献值模组维基

双击 [index.html](index.html) 即可离线浏览。分享时复制整个 `wiki` 目录，页面、样式、搜索、贴图和[命令工作簿](commands.xlsx)都在里面。

## 先找答案

- 第一次进服，先读[玩法入门](basics.html)。想查为什么还没到账，读[活跃分与贡献值奖励](rewards.html)或[签到与活动](checkin.html)。
- 按 `/` 或 `Ctrl + K` 搜索。试试「头颅」「胸甲添翼」或 `/stock portfolio`。用方向键切换结果，回车跳转，`Esc` 关闭。
- [合成配方](recipes.html)按工作站与用途分组。进入一类配方后可按产物或材料过滤。[武器皮肤](weapon-skins.html)与[进度条件](advancement-details.html)也能在页内筛选。
- [命令速查](commands.html)可按命令、用途或权限过滤。点击“复制”只把示例写入剪贴板。带尖括号的模板请先替换参数。调整余额、买卖股票或修改商品前先核对目标。
- 禁用脚本后可通过分类导航、章节目录及普通链接浏览。完整数据在可展开的补充资料中。

## 修改内容

[维基内容设计](../design/infrastructure/wiki-content-design.md)说明每页解决的问题。编辑时保留已有页面和章节标识符，避免收藏链接失效。

| 要改什么 | 编辑位置 |
| --- | --- |
| 首页入口、常见问题、正文与章节 | `content/pages/*.json` |
| 导航与页序、主题摘要 | `content/site.json`、`content/editorial.json` |
| 译名和术语 | `content/names.json`、`content/translation-source.json`、`../code/tools/wiki-editorial.mjs` |
| 物品示意、图片来源、外观清单 | `content/visuals.json`、`content/media.json` |
| 配方、进度、皮肤数据的呈现 | `../code/tools/wiki-game-content.mjs`、`../code/tools/wiki-media.mjs` |
| 命令权限、用途、示例、说明 | `../documentation/source/catalog.json` |
| 共享页面结构、离线链接和索引 | `../code/tools/wiki-layout.mjs`、`../code/tools/wiki-site.mjs` |
| 显示和交互 | `assets/wiki.css`、`assets/site.js` |

## 更新贴图

仅在游戏资源或模组外观变化时需要重新导入。从仓库根目录执行 `python code/tools/import-wiki-media.py --assets "<解压后的 assets 目录>"`，目录下应有 `minecraft/items` 和 `minecraft/textures`。导入器使用 Pillow 和 NumPy。

原版和模组文件分别复制到 `assets/images/source/minecraft/` 和 `assets/images/source/contribution/`。可直接展示的贴图逐字节保留，页面引用站内副本。多层上色、动画和只有模型的物品使用 `assets/images/icons/` 内的静态预览。首页风景插图单独存放在 `assets/images/valley.png`。原版美术归原权利人所有。

## 生成和检查

在仓库根目录运行 `code/tools/update-documentation.ps1`。它读取注册命令、正文和站内资源，同时生成多页网站、`documentation/wiki.html` 和命令工作簿。兼容网页使用旁边的 `wiki` 目录加载图片。独立分发时使用本目录的 `index.html`。

`code/run-gradle.ps1 verifyDocumentation --offline` 校验源文件指纹与产物哈希。安装 Playwright 后可运行 `node code/tools/audit-wiki-site.mjs --desktop` 检查独立离线目录和兼容入口。必要时用 `WIKI_BROWSER` 指定本地浏览器程序。
