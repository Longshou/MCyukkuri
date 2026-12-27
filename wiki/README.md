# 油库里 Wiki

目录是 [llms.txt](llms.txt)：每页回答什么问题、怎么查。给人看的网页由 `<py> scripts/build_lore_wiki.py` 生成，在 `.local/previews/lore/`。

`pages/` 是外站社区 wiki 的中文全文，按 CC BY-SA 3.0 提供，是设定的蓝本。

## 来源与记录边界

- 条目前的字母：**A** 具体作品，**W** 社区整理，**I** 整理推断，**P** 项目改编或原创。A 只证明该作品；转载、译版和改编不算独立见证。
- `facts.json` 的 `origin`：`L36`、`hakkei`（八景）、`common`（多部作品）、`single`（单部作品）；项目自己的规则不进这里。
- 讲堂用的台湾圈名词按[术语表](glossary.md)换成项目名词。八景原作由用户提供，在本机、不入库。
- 外站与小说原文只缓存在本机 `.local/fandom/`、`.local/novels/`，不提交。图片保留出处、署名和原字节，不直接成为游戏资源。
