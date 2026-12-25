# 水生魔理沙的帽子

水生魔理沙帽的制作源（外观尖锥圆台阶，帽腔圆冠盆）：戴在头上；放下时帽檐朝上，像睡莲叶一样浮在水上当帽船（用户决定 2026-11-01：放下的帽子就是戴着的帽子翻过来，同样大小、圆形 1.0 倍，压低浮着，帽盆在水下但里面是干的，帽檐平铺在水面、没有翘边）。陆生魔理沙的帽子与接生帽不受影响，两种魔理沙不共用帽子模型、物品外观或几何。`export.py` 导出运行资源；游戏接入见[待办](../../../../docs/TODO.md)。

| 文件 | 用途 |
| --- | --- |
| `recipe.json` | 尺寸（1.4 倍）、帽檐、外侧圆台阶、内侧圆盆、放下时的固定水线与帽檐外缘（`set_down`）、储粮分档（`stores`） |
| `build.py` | 生成戴着与放下的网格、剖面，检查圆盆是否在外壳之内，写 `geometry.json` |
| `export.py` | 导出运行网格、储粮贴图与帽船边界，写 `art/source/aquatic-basin-hat/` 快照与指纹 |
| `geometry.json` | 帽檐、帽口、平底、深度、龙骨、水线与圆盆剖面 |
| `food_layer.png` | 复用既有 16×16 储粮贴图，按覆盖面积显示份数 |
| `scene.py` | 摆姿的身体、身体底面贴帽面的支撑、帽船网格、辫兜够距；姿态缓存在 `<MCY_LOCAL 或 .local>/cache/aquatic-marisa-hat/` |
| `layout.py` | 船长座位、帽盆容量（含戴帽测量）、头顶位、帽檐边幼油、救援够距、自帽分娩落点与贴帽动作检查；`--huddle` 只量帽檐依偎座位 |
| `preview.py` | 当前预览 `<MCY_LOCAL 或 .local>/previews/aquatic-hat-seats/current.png`；`--clips` 出帽船动作关键帧 `previews/aquatic-clips/current.png`；`--paddle` 出辫子划船一次划桨的关键帧 `previews/braid-paddle/current.png`；`--places` 出船长座、帽内戴帽赤油、头顶位与辫子搬运路线 `previews/art-a1-places/current.png`；`--birth` 出满孕船长分娩与一、两只新生儿落点 `previews/art-a3-hat-birth/current.png`；`--huddle` 出帽檐依偎自查图 `previews/art-brim-huddle/current.png`，`--huddle-video` 出给用户看的两只同框录像 `previews/brim-huddle-video/` |

```sh
python standards/yukkuri-library/interactions/aquatic-marisa-hat/build.py [--check] [--set key.path=值 ...]
python standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py [--check] [--set key.path=值 ...]
MCY_LOCAL=<主检出>/.local python standards/yukkuri-library/interactions/aquatic-marisa-hat/layout.py [--no-gates | --huddle] [--set ...]
MCY_LOCAL=<主检出>/.local python standards/yukkuri-library/interactions/aquatic-marisa-hat/preview.py
```

依赖 NumPy 和 Pillow。`--set`（如 `--set set_down.waterline=0.3`）只在内存中改配方：`build.py`、`export.py` 打印结果、不写文件，`layout.py` 按改后的帽子重算；脚本里用 `build.override({...})`。身体取当前运行的魔理沙模型（按 placement_fit 拟合），姿态取导出动作（白天 `boat_drift`、划桨 `boat_paddle`）。帽子用魔理沙图集里陆生帽的同一批格子。脚本只读运行资源，不启动游戏。

## 造型

外侧和内侧是两个各自设计的形状，中间的布料厚度由两者之间的空间决定（项目设计）。

**戴着**

- 帽冠是四层圆台阶，沿用陆生帽逐层收窄的样子。
- 顶上直接用陆生帽自己的弯尖（`hat_tip_bend`、`hat_tip`、`hat_tip_end`），放在顶层台阶上的位置与陆生帽放在 `hat_taper_3` 上相同。
- 底层台阶有白带，蝴蝶结是陆生帽的那只，移到白带正前方。
- 帽檐是圆形，直径与陆生帽左右宽相同；外缘戴着时向下垂。
- 戴多深：戴着的网格整体下移 `worn_fit` × 陆生帽的位置适配下移量（`presentation/placement-fit` 魔理沙「hat worn lower」1.5，`scripts/placement_fit.py hat_drop`）。`worn_fit` 1.0 与陆生帽按比例一样深，帽檐面正好落在游戏安置帽檐孩子的高度；0.74 时帽檐与陆生帽檐同高。放下的帽船、`geometry.json` 不随之变化；辫子抓帽点（`marisa-hat-vessel` 的水生 `grip_worn` 与 `worn_drop`）和脱戴帽片段（`lore/hat.py`）读同一下移量，改 `worn_fit` 后须重导帽子、帽托与动作。

**放下（睡莲叶）**

- 与戴着同样大小、圆形；底层台阶保持直立围住帽盆，下面三层压成水下的台阶龙骨，弯尖压进龙骨，不单独画。
- 固定演出水线：帽檐面在水面上 `set_down.waterline`（0.36 帽子单位，0.5 模型单位）；帽子不按排水量浮沉。
- 帽檐从帽口到 `droop_from` 保持水平，外侧落到水面，外缘顶面在水线下 `edge_dip`，像睡莲叶贴着水；没有翘边。
- 帽盆在水下、里面是干的。

**帽腔**

- 帽口先沿帽檐厚度直下，再以四分之一椭圆弧弯进平底；中央压扁的帽尖留下浅窝。
- 圆盆必须在直立的底层台阶以内，至少留 `min_wall` 的布料，帽口不到帽檐开始下落处，水线在帽檐布料厚度以内；`build.py` 检查。

尺寸（成体模型单位，16 = 1 格；以 `geometry.json` 为准）：

| 部位 | 数值 |
| --- | --- |
| 帽檐半径（戴着、放下相同） | 14.18；11.48 以内水平 |
| 底层台阶半径 | 10.64 |
| 帽口半径 | 10.15 |
| 平底半径 | 8.26 |
| 平底深度 | 3.99（从帽檐面往下量；中央浅窝 4.2） |
| 龙骨底深度 | 6.55 |
| 水线 | 帽檐面下 0.5；帽檐外缘顶面 -0.57 |

## 座位、容量与够距（layout.py，项目设计）

载重规则见[水生魔理沙](../../../../docs/features/aquatic-marisa.md#水生魔理沙)。身体按“身体底面贴帽面”支撑，两只身体只在身体本身（不含帽子、头发、辫子）的柱体重叠时算相撞。

- 船长座位：从中心往船尾挪，直到再挪就会离开平底，或头发（不含辫子）在船长左右转 15° 时碰到帽口；成体停在中心后 0.75，身底 -4.02，后发贴着船尾帽口。
- 帽盆：两只 0.15 或 0.20 赤油并排坐在她身前的平底上，身体顶部在帽口下 2.1 以上（0.20 赤油的帽尖高出帽口约 1.1）；运行容量见[功能说明](../../../../docs/features/aquatic-marisa.md#水生魔理沙)。`layout.py` 的 `BASIN_YOUNG` 来自静止时刘海与辫根绒团不碰帽口的离线测量，运行时作为容量与初航参考；幼体表只用于离线检查，不导出为座位。
- 帽盆（戴帽，项目设计，用户 2026-11-04“赤油的帽子很容易就穿模亲油的脸”）：`cabin_hats` 用整只身体连同戴着的帽子，避开船长在 ±15° 转身范围内的脸和头发、帽壁与彼此（间隙 0.3）：单只至 0.18，左右一对各至 0.15，三只只在约 0.10 时放得下，0.20 放不下。
- 头顶位（摘帽时）：`head_cap` 量船长头发顶在帽檐面上约 6.3，峰下 0.5 以内是平顶；0.15–0.30 幼油整只脚底都有支撑。
- 帽檐边：幼油中心在帽檐外缘内半个自身半身宽（`brim_ring(scale)`；运行边界仍记 0.30 子油的参考环）。可见演出（项目设计，用户 2026-11-04“所有的演出都要玩家可以看到”）由 `brim_acts` 在导出片段上量：拍水 `kid_brim_splash`、学划 `kid_mimic_paddle` 辫子一侧（+x）朝外，0.12–0.20 赤油在 `slap_1`／`slap_2`／`dip` 时辫梢入水 0.15–0.20；探头 `boat_rim_peek`、安静玩 `hat_cradle` 面朝外；受惊 `kid_hide_behind` 沿帽檐朝向亲油；各动作陷进帽檐不超过 0.16（片段按平地落地，帽檐下垂，网格 0.125；运行时孩子的落座面抬高 `HullBounds.SEAT_LIFT` 0.2 抵消，用户 2026-12-01 裁决）。
- 帽檐依偎（`brim_huddle`，项目设计，用户 12-08“在帽檐上依偎亲油瑟瑟发抖”）：子油按片段 `kid_brim_huddle` 坐在她无辫一侧的正横帽檐上（方位 180，按它落座时她的朝向定，之后不再挪动），与她朝同一方向（用户 12-13“和亲油朝向反了”），所以辫子一侧（+x）朝她的轴线、向她靠；最先碰到她的是子油戴着的帽子的帽檐（离它座面约 1）贴她侧发，它的辫子垂在两只之间的帽檐上，离她 0.22 以上、离帽面与水面 0.06 以上（0.25 最近）。她照样划回岸（用户 11-28“发现下雨后应该赶紧躲雨”），所以座位按她依偎期间的每个姿态取每一对“孩子姿态 × 她的姿态”的最近与最远间隙（`huddle_seat`，`HUDDLE_HERS`）：本该漂流时改播 `boat_shelter`（坐正、转向它 12°、低头、只呼吸，它抬眼时再低头，整体向辫侧挪 0.4 与划桨对齐），两种划桨照常播 `boat_paddle`／`boat_paddle_braid`，二者都带 `anchor`：拉桨时她以无辫一侧为铰，座位向那边滑、扭肩减半，那一侧基本不动（无棍时辫梢在离帽再远 1.0 处入水、辫子最多拉长 1.25 倍，入水 0.96，离帽檐 0.19）。子油自己倾斜补不上她侧面的移动（帽檐离座面只约 1，再倾 20° 只近 0.15），所以由她稳住那一侧。间隙（护住／持棍／无棍）：0.12 中心在帽口内 0.55（坐在帽口沿上，`HUDDLE_CLOTH` -0.6）0.03–0.19／0.02–0.20／0.03–0.38；0.15 0.07–0.23／0.06–0.24／0.09–0.37；0.20 0.02–0.22／0.02–0.23／0.05–0.36；0.25 0.02–0.24／0.03–0.26／0.10–0.43；最远值只在无棍拉桨最探身的一刻。0.30 超出 `HullBounds.brimPlaces` 的界限（-0.69），不依偎；一次只一只依偎。子油抬眼时视线离她的轴线 20°，落在她身上。依偎期间她不在座上转身（0.20 时再转 3° 帽檐切进头发 0.12，转 15° 切进 0.88）。游戏给帽上幼油的落座抬高 `HullBounds.SEAT_LIFT` 由片段的 `seat_drop`（1.4）抵消：0.20 落在帽面（陷 0.05），0.12 浮 0.12，0.25 陷 0.16（门槛 0.2）。每个座位挡住的普通帽檐站位见 `--huddle` 输出（含她落座时 ±15° 的朝向）。她的辫子一侧是辫子与木棍划水处，不设座位。
- 头顶位的演出（`head_acts`）：`boat_rim_peek`、`kid_hide_behind`（原地）、`greet`，陷进头发顶不超过 0.07，辫子不过帽檐、不碰水。
- 自帽分娩（`hat_birth`，项目设计，用户 2026-11-04 反馈 8“生一两只直接生到自己帽子里”）：身体按 `pose/Skin.swell`（离线用 `standards/yukkuri-library/pregnancy.py`）鼓起，满孕时比帽底宽，下侧头发先搭到帽壁，于是她在船长座位那条线上（不挪座、不转身）按身体加头发的底面支撑坐高；`boat_labor` 整段取各姿态中最高的一档，按肚子大小导出 `underside_by_belly`（满孕比平时高约 0.22 格，生完逐只回落），身体、头发和搭出帽檐的辫子都不陷进帽子。新生儿的出口取她鼓起的出口再往前半个自身宽（地上那条“离开她整个碰撞箱”的规则会把孩子放到船首帽口沿上），从出口只受重力落下、不高过出口（约 2 刻），落点在她身前帽底：一只在中线，最大 0.185；两只左右对称、先落辫子一侧，各最大 0.13。每只落点整只连帽子都在帽布上，与她此后各姿态（含下一只的用力）保持 0.3 间隙，下落途中不碰她和先出生的兄弟姐妹。满孕时帽盆里没有别的空位，头顶在用力时起伏；她的身体在帽檐面以上伸到离中心 12.1（模型单位）。
- 救援：船长在座位上原地转身，辫根到帽檐外 0.5 处水面最近 8.65（辫长 9.70 的 89%），越过横向帽檐 95%。

## 储粮贴图

`food_layer.png` 复用既有的 16×16 储粮贴图，不重新绘制。覆盖规则（项目设计）由 `recipe.json` 的 `stores` 导出到帽船边界：总份数为 0 时不绘制，1–2、3–5、6–8 份分别覆盖半径为平底半径 R 的 0.45、0.70、1.0 倍的圆面。每档半径比例为 f，圆心在 `(x=0, z=-(1-f)·R)`，与船首侧壁相切，小档在船长身前。贴图固定为每格方块 16 像素，UV 随帽船坐标平铺（+X 向右、+Z 向下），小圆只裁切同一贴图，不拉伸。

## 运行资源

| ID / 文件 | 内容 |
| --- | --- |
| `yukkuri_props/aquatic_basin_hat.json` | 戴着的帽子，也是物品外观：魔理沙模型坐标、帽子单位，与 `accessory_marisa` 同一坐标，按同一 `HatScale` 放大；部件 `crown`、`tip`、`bow` |
| `yukkuri_props/aquatic_basin_hat_turned.json` | 放下的帽船：坐标同 `marisa_hat_turned`（原点在帽檐面中心，+Y 出帽腔，+X 为戴着时的前方）；龙骨已压好，绘制时不再压扁；部件 `hull`、`bow` |
| `textures/props/aquatic_basin_hat_stores.png` | 储粮贴图（即 `food_layer.png`） |
| `yukkuri_presentation/hull_bounds/aquatic_basin_hat_turned.json` | 帽船边界，见下节 |

两个网格登记在 `yukkuri_props/subspecies-index.json`。水生帽的支撑、接触与储粮贴图读取帽船边界；陆地接生帽仍读取自己的 `yukkuri_presentation/hull_profiles/marisa_hat_turned.json`。

## 帽船边界（hull_bounds）

游戏放置与绘制帽船只读这些简单尺寸，不做排水、浮心或横倾计算。单位：格（帽子单位 × 倍率 ÷ 16）；帽船坐标，原点在帽檐面中心，+Y 出帽腔，+X 为戴着时的前方，船首朝 -Z；圆形，半径从中心量。

| 字段 | 含义 |
| --- | --- |
| `hull`、`scale` | 帽船网格 ID、绘制倍率 |
| `waterline_y` | 固定演出水线（帽船停在这里，帽盆是干的） |
| `mouth.radius` | 帽口半径 |
| `floor.radius`、`floor.y` | 平底半径与高度（中央另有浅窝） |
| `brim.level_radius`、`outer_radius`、`y`、`edge_y` | 帽檐从帽口到 level 保持在 `y`，再落到外缘（outer），外缘顶面高 `edge_y` |
| `keel_y` | 帽船最低点 |
| `captain_seat` | 成体船长（`growth` 1）坐在船尾、面朝船首时身底的位置 `x`、`y`、`z` |
| `brim_ring.radius`、`brim_ring.underside_y` | 帽檐边子油的中心半径（辫子一侧朝外），以及各体型 `[生长, 身底高度]` |
| `hat_birth` | 自帽分娩：`clip`（`boat_labor`，标记 `exit`／`land`）、`underside_by_belly`（`[肚子, 船长身底高度]`）、`"1"`／`"2"` 各自的 `growth_max` 与落点 `spots`（`[x, z]`，两只时先辫子一侧 +x） |
| `stores.texture`、`texture_px`、`tiers`、`radius_fractions`、`pixels_per_block`、`note` | 复用贴图与边长、各档份数 `[起, 止]`、半径比例、像素密度及船首相切的覆盖规则（见上节） |

## 采用时

造型、尺寸、边界与贴图都是项目设计。游戏按这份边界读船长偏好位置、真实身体支撑与储粮，不再读旧的帽船剖面；试玩前都不算行为验收。
