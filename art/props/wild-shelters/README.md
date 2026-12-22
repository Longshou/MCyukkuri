# 野外住所运行选用

制作源为[野外住所包](../../../standards/yukkuri-library/ecology/wild-shelters/README.md)，这里保存当前选用的可编辑模型、静态三角网格与原创图集。各条目的来源和文件指纹见 `manifest.json`。

| ID | 游戏运行文件 | 显示 |
| --- | --- | --- |
| `forest_burrow` | `assets/mcyukkuri/yukkuri_props/forest_burrow.json` | 相邻共巢睡位连成的连续落叶垫；堆压的散干草、细枝和草茎只在整片外缘叠成围沿，无土墙或屋顶 |
| `personal_leaf_nest` | `assets/mcyukkuri/yukkuri_props/personal_leaf_nest.json` | 后期子体在原睡位完成的较小、碗形个人草窝（散叶 → 低草圈 → 草束小窝）；不产生新住所外壳或物理睡位 |
| `bedding_bundle` | `assets/mcyukkuri/yukkuri_props/bedding_bundle.json` | 施工中放在睡位上的一份垫料：叼来的一小撮松散干草，夹着一片叶，草茎四散 |
| `mouth_grass`、`mouth_leaves`、`mouth_wheat` | `assets/mcyukkuri/yukkuri_props/mouth_*.json` | 咬下草、叶或麦后叼在两唇之间的几根草叶、一小枝叶子、几根麦穗：都从嘴的一侧垂出，按各形态的嘴宽缩放（`HeldItemPresentation.mouthful`） |
| `nest_boundary` | `assets/mcyukkuri/yukkuri_props/nest_boundary.json` | 洞口至多三根细枝，靠向现有侧壁，无承重或防御碰撞 |
| `cardboard_shelter` | `assets/mcyukkuri/yukkuri_props/cardboard_shelter.json` | 侧放开口纸板箱，带像素纸板、胶带和运输标签 |
| `cardboard_shelter_damp` | `assets/mcyukkuri/yukkuri_props/cardboard_shelter_damp.json` | 受潮后水渍从顶边往下洇 |
| `cardboard_shelter_soaked` | `assets/mcyukkuri/yukkuri_props/cardboard_shelter_soaked.json` | 泡透后纸板变深，顶面和箱口边向内塌陷 |

以上路径均相对 `src/main/resources/`；各图集在 `assets/mcyukkuri/textures/props/<ID>.png`。住所碰撞在 `data/mcyukkuri/shelters/<ID>.json`。无骨架或独立动作；`ShelterRenderer` 按实际住户的睡位组合共巢外缘，并在个人巢的原睡位显示小叶巢。野外没有便所模型，聚落的嗯嗯坑只是地形浅坑（见[聚落场地](../../../docs/features/wild-ecology.md#聚落族规与迁徙)）。物品缩略模型复用相同导出。

重建通过制作包的 `build.py` 同步，禁止只改本目录或打包资源。指纹见 `manifest.json`；玩法规则见[生活环境说明](../../../docs/features/wild-ecology.md#野外住所)。
