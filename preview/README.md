# 油库里工作台与演出放映室

工作台以 Wiki 结构整合游戏的图鉴、演出放映室、交互录像、「待你查看」与专项页，所有页面共用顶部全局检索、左侧（手机端抽屉）目录、面包屑与返回「待你查看」入口，并全部使用相对链接，适合在电脑或手机上远程查看。

## 结构与页面

首页（`.local/previews/index.html` 与 `.local/previews/wiki/index.html`）按游戏系统与图鉴分为 12 个板块：

- **核心图鉴与演出**：种族与形态（24 个模型）、情绪与表情（11 情绪族与 9 头顶符号）、动作与演出（动作片段库与精选／数据演出行）、物品与方块（76 项）、声音与台词（按物种懒加载试听）。
- **玩法与生态专题**：身体、伤病与头饰；日常生活与饲养；家庭、繁殖与成长；野外、家油与水上；宠物、商店与人类世界。
- **录像与归档**：完整交互录像库（汇总 `demo-*` 带字幕视频）与专项与历史归档（自动收录 `.local/previews/` 顶层全部独立专题页并标注日期与分类）。

六类条目页各自使用统一模板并自动双向互链：形态页列出同源变体、可执行动作、可用表情、相关物品与出场场景；物品页反链关联种族与场景；表情页列出 A/B 双帧、使用该表情的演出行与自带脸片段；动作页与演出页内嵌可切换形态的实时 3D 放映室；场景页置顶播放对应交互录像并列出出场形态与涉及物品。专门梳理工具页（`face-catalog`、`presentation-atoms`、`kit`、`emotes`、`models`）在目录中直接链接，不重复生成。

## 生成、检查与查看

在仓库根目录执行：

```sh
python scripts/build_preview_hub.py
python scripts/build_preview_hub.py --check
python scripts/serve_review.py --port 8766
```

生成目录为 `.local/previews/`（可通过 `--out` 或 `MCYUKKURI_PREVIEWS` 指定）。手机查看时加 `--host 0.0.0.0`，通过局域网或 Tailscale 地址加端口打开。`--check` 只读校验全部生成 HTML 的标签闭合与 ID 唯一性、每个相对链接指向实际文件、JS 语法，以及输出中不含 `127.0.0.1` 或绝对路径。

实时 3D 放映室条目地址为 `player.html?entry=<编号>`（可带 `model`、`paper=1`、`autoplay=1`、`embed=1`）。可用 `python scripts/preview.py moment <ID>` 生成直达链接。模型姿态、受惊漏尿水洼、受击擦伤、持物与双演员演出均由本机 `/pose` 实时采样；详细字段见[脚本说明](../scripts/README.md#预览与导出)。

## 外观审阅

「待你查看」（`.local/previews/inbox/index.html`）列出游戏内待试玩场景、「要你决定」问题卡以及待审动作与美术条目，支持「通过／不通过」与备注，审阅记录写入当前服务检出目录的 `.local/reports/verdicts.jsonl`，各标签页每 5 秒自动同步。工作台顶栏与侧栏同步显示当前待审数量。读取结果运行 `python scripts/preview.py verdicts`，登记命令见[脚本说明](../scripts/README.md#预览与导出)，验收边界见[总负责人](../docs/roles/lead.md#待办维护)。
