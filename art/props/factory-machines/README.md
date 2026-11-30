# 加工厂专用效果方块

本包独立生成并导出加工厂的专用功能方块与吊臂小车、吊爪模型（不导出 `factory_conveyor`，轨道与矿车运输改由原版铁轨承担）。自包含生成与导出脚本为 [`build.py`](build.py)，源与输出指纹登记在 [`manifest.json`](manifest.json)。

| 方块 ID | 区域与用途 | 方块状态 | 模型与手持 |
| --- | --- | --- | --- |
| `mcyukkuri:brood_restraint` | B 区 `1B` 朝向铁轨的直立产育架，承载系谱育种与上方滴液展示 | `facing=north\|east\|south\|west`, `occupied=false\|true` | `brood_restraint` / `brood_restraint_occupied`；手持复用主模型 |
| `mcyukkuri:stasis_chiller` | D 区 `2D` 冷冻休眠加工台（剃净灵梦／魔理沙子代／幼体转为大小油库里馒头） | `facing=north\|east\|south\|west`, `active=false\|true` | `stasis_chiller` / `stasis_chiller_active`（含 8 帧冷雾）；手持复用主模型 |
| `mcyukkuri:press_vat` | F 区 2×2 铁框玻璃压榨槽，透过玻璃显示 0/1/2 三档压板高度 | `part=nw\|ne\|sw\|se`, `stage=0\|1\|2` | 12 个象限方块模型；手持／物品栏用 `press_vat_item`（0..16 缩微完整 2×2 压榨槽） |
| `mcyukkuri:dry_brush_cleaner` | 2A 干式滚刷除尘机头，跨在停车格上方 | `facing`, `active=false\|true` | `dry_brush_cleaner` / `dry_brush_cleaner_active`；手持复用主模型 |
| `mcyukkuri:auto_shaver` | 2B 自动环形剃毛机头 | `facing`, `active=false\|true` | `auto_shaver` / `auto_shaver_active`；手持复用主模型 |
| `mcyukkuri:trauma_chamber` | 2C 镜音控甜台 | `facing`, `stage=0\|1\|2` | `trauma_chamber_stage0..2`；手持用 `stage0` |
| `mcyukkuri:loading_arm` | 装载吊臂的端头驱动箱，吊在导轨一端的顶棚下（铁件＋黄铜行走卷筒、电机、齿轮，不出钢索；四面各有一块导轨承接板，导轨从任一侧接入都贴板收口） | `working=false\|true`（运转时卷筒错位、黄铜齿轮错齿、南北警示灯亮） | `loading_arm` / `loading_arm_working`；手持复用主模型 |
| `mcyukkuri:loading_arm_rail` | 顶棚下的工字钢导轨，像原版铁轨一样按相邻导轨自动成形：直段、转角、三通、十字与止挡 | `shape`（见下表） | `loading_arm_rail`（直段）、`_end`、`_corner`、`_tee`、`_cross`；手持用直段 |

## 导轨、小车、吊爪与钢索（实体渲染器绘制）

- 导轨 `shape` 取值（连接方向＝相邻格是导轨或驱动箱 `loading_arm` 的方向；模型均按基准形制作，方块状态绕 y 顺时针转）：

  | 连接数 | `shape` | 连接方向 | 模型 / y |
  | --- | --- | --- | --- |
  | 0 | `east_west` | 孤立放置的默认 | `loading_arm_rail` / 0 |
  | 1 | `end_north`、`end_east`、`end_south`、`end_west` | 只连所写方向，对侧是止挡板与两只黄铜缓冲 | `loading_arm_rail_end` / 0、90、180、270 |
  | 2 对边 | `east_west`、`north_south` | 直段 | `loading_arm_rail` / 0、90 |
  | 2 邻边 | `north_east`、`south_east`、`south_west`、`north_west` | 转角，连所写两向 | `loading_arm_rail_corner` / 0、90、180、270 |
  | 3 | `tee_north`、`tee_east`、`tee_south`、`tee_west` | 三通，后缀为支线方向（连支线与两侧，缺支线对侧） | `loading_arm_rail_tee` / 0、90、180、270 |
  | 4 | `cross` | 十字 | `loading_arm_rail_cross` / 0 |

- 梁截面（直段 `east_west` 时梁沿 x）：工字梁 x 占 0.05..15.95（相邻导轨之间留一道接缝，两端各自封口），z 占 4..12；梁顶 y=15.9（贴顶棚），下翼缘顶面（车轮踏面）y=12.4，下翼缘底面 y=11.4，腹板 z 7.2..8.8。
- 行走路径（模型坐标，x/z 以 8 为中心）：直段是穿过格中心 `(8, 8)` 的轴线；止挡格从连接边到格中心，小车中心最远到格中心（前轮离缓冲 0.5）；转角、三通、十字格内没有固定梁，只有顶棚轴承（y 15.25..15.9）和通向各连接边的顶棚吊带，中间由转盘段承接：小车沿进入方向的轴线走到格中心 `(8, 8)`，与转盘段一起绕竖直轴 `(8, *, 8)` 转 90°（取最短方向），再沿出口轴线驶出。路径上只在格中心转向，不走弧线。
- 转盘段 `models/block/loading_arm_rail_turntable.json`：无方块状态的静态模型，由渲染器画在每个转角、三通、十字格（建议用该形状的方块实体渲染器常驻绘制），模型沿 x、半长 6.8、绕 `(8, *, 8)` 旋转；静置时沿 x（东西向，所有转角、三通、十字都含东或西连接），小车在格中心转向时与小车同角度。踏面与直段相同 y=12.4，上翼缘减薄到 y 15.2，旋转扫过半径 7.89 < 8.05（相邻梁端），与相邻梁和顶棚轴承都不相碰；静置时与相邻梁端留约 1.25 的缝。
- 驱动箱接入：驱动箱四面都有承接板（离格边 0.1），相邻导轨按连接规则把驱动箱当作连接方向，梁端封口离承接板 0.15；小车在驱动箱旁那格最远到格中心。
- 小车 `models/block/loading_arm_trolley.json`：无方块状态的静态模型，按导轨方块坐标绘制（与所在导轨同一 y 格，x/z 以 8 为中心，模型沿 x 向；沿 z 行走时绕 y 转 90°，在转盘上按转盘角度转），沿路径平移即可行走。车轮骑在下翼缘上（离踏面 0.05），侧板在翼缘外侧（z 3..3.9 / 12.1..13），卷筒、齿轮、电机都在小车上，整体占 y 3..14.3，不伸出导轨格。钢索起点为滑轮底 `(8, 3, 8)`，即方块坐标 `(0.5, 3/16, 0.5)` 加小车平移，垂直向下接吊爪。
- `models/block/arm_claw_open.json`、`arm_claw_closed.json`：无方块状态的静态方块式模型，由 `arm_claw` 实体渲染器按模型名绘制（需注册为额外模型）。模型坐标 x/z 以 8 为中心；顶端黄铜吊环中心 `(8, 16, 8)` 接钢索；张开时四爪尖中心相距约 0.86 格（外沿约 0.95 格），合拢时整体约 0.5 格宽、爪尖收拢在 y≈0.7 处，用来扣住个体头顶。
- 钢索 `textures/block/loading_arm_rope.png`：方块图集贴图，钢索只占 u 6..10 四列、其余透明；渲染器从吊爪吊环垂直拉到小车滑轮底，按每 1 格长度切一段四边形、每段 v 取 0..16（图集贴图不能重复采样），建议两张十字交叉的薄面、宽约 0.09 格、cutout 渲染。
- 预览：`<py> art/structures/human-world/preview_factory.py --minecraft-resources <1.21.1 客户端 jar> --out .local/previews/loading-arm --loading-arm`。

## 导出内容与命令

- 快照贴图与动画元数据：`textures/`（含 `stasis_chiller_mist.png.mcmeta`）。
- 运行时资源：`src/main/resources/assets/mcyukkuri/{textures/block,models/block,models/item,blockstates}/`。
- 生存战利品表：`src/main/resources/data/mcyukkuri/loot_table/blocks/<方块>.json`（`pools: []`，工厂专用不可挖掘掉落方块）。
- 语言条目（含 `block.mcyukkuri.loading_arm`、`block.mcyukkuri.loading_arm_rail`、`entity.mcyukkuri.arm_claw`）由 [`scripts/export_factory_art.py`](../../../scripts/export_factory_art.py) 写入。
- 导出与只读校验（从仓库根目录执行）：
  - `<py> art/props/factory-machines/build.py`：写出全部快照、运行时资源、战利品表与 `manifest.json`，并运行网格检查（`export()` 与 `check_meshes()` 供 `scripts/export_factory_art.py` 调用）。
  - `<py> art/props/factory-machines/build.py --check`：只读核对全部输出、LF/CRLF 兼容的 `manifest.json` 指纹与全部方块模型网格规则（含 `press_vat_item`、小车与吊爪）。
