# 加工厂专用效果方块

本包独立生成并导出加工厂保留的 3 个唯一功能方块（不导出 `factory_conveyor`，轨道与矿车运输改由原版铁轨承担）。自包含生成与导出脚本为 [`build.py`](build.py)，源与输出指纹登记在 [`manifest.json`](manifest.json)。

| 方块 ID | 区域与用途 | 方块状态 | 模型与手持 |
| --- | --- | --- | --- |
| `mcyukkuri:brood_restraint` | B 区 `1B` 朝向铁轨的直立产育架，承载系谱育种与上方滴液展示 | `facing=north\|east\|south\|west`, `occupied=false\|true` | `brood_restraint` / `brood_restraint_occupied`；手持复用主模型 |
| `mcyukkuri:stasis_chiller` | D 区 `2D` 冷冻休眠加工台（剃净灵梦／魔理沙子代／幼体转为大小油库里馒头） | `facing=north\|east\|south\|west`, `active=false\|true` | `stasis_chiller` / `stasis_chiller_active`（含 8 帧冷雾）；手持复用主模型 |
| `mcyukkuri:press_vat` | F 区 2×2 铁框玻璃压榨槽，透过玻璃显示 0/1/2 三档压板高度 | `part=nw\|ne\|sw\|se`, `stage=0\|1\|2` | 12 个象限方块模型；手持／物品栏用 `press_vat_item`（0..16 缩微完整 2×2 压榨槽） |

## 导出内容与命令

- 快照贴图与动画元数据：`textures/`（15 张贴图及 `stasis_chiller_mist.png.mcmeta`）。
- 运行时资源：`src/main/resources/assets/mcyukkuri/{textures/block,models/block,models/item,blockstates}/`（共 15 张贴图、1 份 `.mcmeta`、17 份方块模型、3 份物品模型、3 份方块状态）。
- 生存战利品表：`src/main/resources/data/mcyukkuri/loot_table/blocks/{brood_restraint,stasis_chiller,press_vat}.json`（`pools: []`，工厂专用不可挖掘掉落方块）。
- 导出与只读校验（从仓库根目录执行）：
  - `<py> art/props/factory-machines/build.py`：写出全部快照、运行时资源、战利品表与 `manifest.json`，并运行网格检查（`export()` 与 `check_meshes()` 供 `scripts/export_factory_art.py` 调用）。
  - `<py> art/props/factory-machines/build.py --check`：只读核对全部输出、LF/CRLF 兼容的 `manifest.json` 指纹与 17 份方块模型网格规则（含 `press_vat_item`）。
