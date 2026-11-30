# 加工厂专用效果方块

本包独立生成并导出加工厂的专用功能方块与吊爪模型（不导出 `factory_conveyor`，轨道与矿车运输改由原版铁轨承担）。自包含生成与导出脚本为 [`build.py`](build.py)，源与输出指纹登记在 [`manifest.json`](manifest.json)。

| 方块 ID | 区域与用途 | 方块状态 | 模型与手持 |
| --- | --- | --- | --- |
| `mcyukkuri:brood_restraint` | B 区 `1B` 朝向铁轨的直立产育架，承载系谱育种与上方滴液展示 | `facing=north\|east\|south\|west`, `occupied=false\|true` | `brood_restraint` / `brood_restraint_occupied`；手持复用主模型 |
| `mcyukkuri:stasis_chiller` | D 区 `2D` 冷冻休眠加工台（剃净灵梦／魔理沙子代／幼体转为大小油库里馒头） | `facing=north\|east\|south\|west`, `active=false\|true` | `stasis_chiller` / `stasis_chiller_active`（含 8 帧冷雾）；手持复用主模型 |
| `mcyukkuri:press_vat` | F 区 2×2 铁框玻璃压榨槽，透过玻璃显示 0/1/2 三档压板高度 | `part=nw\|ne\|sw\|se`, `stage=0\|1\|2` | 12 个象限方块模型；手持／物品栏用 `press_vat_item`（0..16 缩微完整 2×2 压榨槽） |
| `mcyukkuri:dry_brush_cleaner` | 2A 干式滚刷除尘机头，跨在停车格上方 | `facing`, `active=false\|true` | `dry_brush_cleaner` / `dry_brush_cleaner_active`；手持复用主模型 |
| `mcyukkuri:auto_shaver` | 2B 自动环形剃毛机头 | `facing`, `active=false\|true` | `auto_shaver` / `auto_shaver_active`；手持复用主模型 |
| `mcyukkuri:trauma_chamber` | 2C 镜音控甜台 | `facing`, `stage=0\|1\|2` | `trauma_chamber_stage0..2`；手持用 `stage0` |
| `mcyukkuri:loading_arm` | 各站坞上方的装载吊臂小车（梁下吊挂，铁件＋黄铜卷筒绞车） | `working=false\|true`（运转时卷筒钢索错位、黄铜齿轮错齿、南北警示灯亮） | `loading_arm` / `loading_arm_working`；手持复用主模型 |

## 吊爪与钢索（实体渲染器绘制）

- `models/block/arm_claw_open.json`、`arm_claw_closed.json`：无方块状态的静态方块式模型，由 `arm_claw` 实体渲染器按模型名绘制（需注册为额外模型）。模型坐标 x/z 以 8 为中心；顶端黄铜吊环中心 `(8, 16, 8)` 接钢索；张开时四爪尖中心相距约 0.86 格（外沿约 0.95 格），合拢时整体约 0.5 格宽、爪尖收拢在 y≈0.7 处，用来扣住个体头顶。
- 钢索 `textures/block/loading_arm_rope.png`：方块图集贴图，钢索只占 u 6..10 四列、其余透明；渲染器从吊爪吊环拉到吊臂方块滑轮底（方块坐标 `(0.5, 4.6/16, 0.5)`），按每 1 格长度切一段四边形、每段 v 取 0..16（图集贴图不能重复采样），建议两张十字交叉的薄面、宽约 0.09 格、cutout 渲染。
- 预览：`<py> art/structures/human-world/preview_factory.py --minecraft-resources <1.21.1 客户端 jar> --out .local/previews/loading-arm --loading-arm`。

## 导出内容与命令

- 快照贴图与动画元数据：`textures/`（含 `stasis_chiller_mist.png.mcmeta`）。
- 运行时资源：`src/main/resources/assets/mcyukkuri/{textures/block,models/block,models/item,blockstates}/`。
- 生存战利品表：`src/main/resources/data/mcyukkuri/loot_table/blocks/<方块>.json`（`pools: []`，工厂专用不可挖掘掉落方块）。
- 语言条目（含 `block.mcyukkuri.loading_arm`、`entity.mcyukkuri.arm_claw`）由 [`scripts/export_factory_art.py`](../../../scripts/export_factory_art.py) 写入。
- 导出与只读校验（从仓库根目录执行）：
  - `<py> art/props/factory-machines/build.py`：写出全部快照、运行时资源、战利品表与 `manifest.json`，并运行网格检查（`export()` 与 `check_meshes()` 供 `scripts/export_factory_art.py` 调用）。
  - `<py> art/props/factory-machines/build.py --check`：只读核对全部输出、LF/CRLF 兼容的 `manifest.json` 指纹与全部方块模型网格规则（含 `press_vat_item` 与吊爪）。
