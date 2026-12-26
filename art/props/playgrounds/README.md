# 大型游具游戏接入

选用[大型游具制作源](../../../standards/yukkuri-library/drafts/playgrounds/README.md)的四件游具和澡盆的橙汁液面网格（每件用哪种做法见制作源的 `build.py`）。`selected/<ID>/` 保存当前 `.bbmodel`、三角网格和贴图图集；`manifest.json` 登记制作输入、选用快照和运行文件指纹。

| ID | 用途与实际过程 |
| --- | --- |
| `ceramic_tunnel` | 从入口走入、穿过内部并从另一端离开 |
| `yukkuri_slide` | 沿台阶登上平台，再顺斜板滑下 |
| `yukkuri_trampoline` | 走上床面连续起跳、落地后离开；床面是 unit 2 独立部件，渲染时整体下压，床下静止的同布斜面随之露出凹陷 |
| `yukkuri_pool` | 橙汁澡盆（物品 ID 沿用 `yukkuri_pool`）：玩家用橙汁逐瓶加满，油库里经木凳、盆沿爬进去泡澡 |
| `yukkuri_pool_juice` | 澡盆液面，不单独放置：unit 1–4 各为一档，画 unit 1..k 即 k 档满 |

运行网格位于 `assets/mcyukkuri/yukkuri_props/<ID>.json`，贴图位于 `textures/props/<ID>.png`，碰撞数据位于 `data/mcyukkuri/playgrounds/<ID>.json`。没有独立角色骨架或预烘焙动画，`PlaygroundRenderer` 绘制设施，`PlayLife` 驱动真实实体位移。物品栏图标是 16×16 像素图，见[物品栏图标](../item-icons/README.md)。

`data/mcyukkuri/playgrounds/yukkuri_pool.json` 的 `tub` 给泡澡玩法用，单位 1/16 格、从设施根格地面量起、朝向同碰撞：`levels` 是 1–4 档液面高度，`floor_top`、`bench_top`（前壁座阶，沿 `bench_edge_z` 以前）、`rim_top`、`stool_top`／`stool`（盆外踏凳的高度与 x0 z0 x1 z1）；`seats` 是成体与小体型的座位（x、y、z），`soak` 是各档液面高出座位的深度。

放置前检查平整支撑和占用空间：滑梯需要 3×5×2 格，其他设施需要 3×3×2 格，朝向随玩家改变。各部分共享一个根设施；拆任一部分移除整套，生存模式只返还一件。澡盆拆除同时清掉其内部水。

跳跃次数、等位、泡澡的回复与消耗等玩法规则见[人类世界](../../../docs/features/human-world.md#人类世界)。
