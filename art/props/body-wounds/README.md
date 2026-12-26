# 全身伤口的游戏接入

四类伤情、多处挂接、局部变形和漏馅表现的标准见[伤口制作源](../../../standards/yukkuri-library/ecology/body-wounds/README.md)。本包只接入伤口表面与运行适配。

`selected/wound-surface.js` 固定保存所选变形制作源，`selected/palette.png` 保留原色板。`scripts/export_wound_surfaces.cjs` 从当前[实体接入清单](../../runtime-sources.json)选定的运行模型提取外皮、五官、骨架和动作，并生成 `src/main/resources/assets/mcyukkuri/yukkuri_wounds/*.json.gz`。皮面使用原骨骼权重，统一共边切分；家油保留其连续身体网格。角色表情仍使用 `textures/entity/<角色>/<表情>.png`。四类伤痕和旧疤改用[身体纹样制作源](../../../standards/yukkuri-library/drafts/body-marks/README.md)离线烘焙的 `textures/props/body_wounds/{scratch,dent,tear,scorch,scar}.png`，快照与指纹位于 `art/source/body-wound-materials/`。

[来源清单](provenance.json)逐项记录几何标识、模型来源指纹、骨架数量、动作、贴图和配套输出。标准源与 `art/source/standard-runtime/` 快照没有被伤口变形覆盖。Java 适配器负责运行时命中定位、局部凹陷、逐三角形裁切和动画后的法线；选定 JavaScript 保留美术配方与材质参数的来源。

## 运行约定

伤口种类、漏馅伤害、愈合与治疗的规则见[伤口、遗体与身体状态](../../../docs/features/species-and-body.md#伤口遗体与身体状态)。与本包外观有关的约定：

- 每个实体最多保存八处伤口。每处记录身份、皮面三角形、面内坐标、类型、程度、范围、累计出馅数和最近释放时间。
- 伤口满额时加强最近的已有同类伤处，找不到同类则加强最近伤处；已有挂点和类型不挪走、不改写。
- 近战从攻击者视线定位，投射物按飞行方向定位；视线未命中皮面时向身体中心补查；缺少攻击方向的伤害使用对应环境方向。位置由服务端确定，客户端不提交伤口坐标。
- 漏馅掉落记录 `WoundId`、来源个体与尺寸，出生位置跟随当前皮面、动作、朝向、成长比例及仰躺／受控姿势。与地板的小幅重叠修正到碰撞面上；出口被墙或低顶堵住时暂缓释放。

普通资源重载清理客户端伤口缓存。资源包若更改了角色几何或骨架，使其与本次适配指纹不符，该角色回退到资源包本体渲染，避免用旧权重索引新骨架；服务端伤情仍保留。只替换表情贴图不触发该限制。

更换原运行角色后，从仓库根目录运行 `node scripts/export_wound_surfaces.cjs` 更新适配数据与来源指纹。
