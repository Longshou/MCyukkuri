# 遗体造型制作源

按死因类别区分的遗体形态与水中溶化残渣。规则（类别如何决定、水中阶段及后果）只在[受伤与遗体](../../../../docs/features/species-and-body.md#伤口遗体与身体状态)维护；本目录保存配方、生成器与产物。状态：已选入游戏，用户尚未认可外观。

## 产物

| 文件 | 内容 |
| --- | --- |
| `recipe.json` | 每种形态的死亡脸、整体缩放与侧倾、皮肤／头发／饰物调色、表层与地面贴花；水中两阶段、带茎与献身分体的叠加参数 |
| `build.py` | 生成 `assembled/<模型>/remains_<形态>.png`（含茎上未熟实子 `remains_stem_fruit.png`）、`assembled/shared/overlay_*.png`、`decal_*.png`、`cut_*.png`、`split_seam.png` 与 `assembled/manifest.json` |
| `export.py` | 复制到 `art/source/remains/` 快照和运行资源，写出 `yukkuri_presentation/remains_forms.json`，登记 `art/runtime-sources.json` 的 `remains_art` |
| `render.cjs`、`preview.py` | 用运行网格、表情补丁与库内软件渲染器出预览 |
| `grave_marker.py` | 土冢头端的小石碑：写出 `yukkuri_props/grave_marker.json`、`textures/props/grave_marker.png` 和共享 `yukkuri_props/index.json` 的 `grave_marker` 条目（owner `grave_marker`）；`--preview` 出主仓 `.local/previews/grave-marker/` |
| `leaf_grave.py` | 盖遗体的叶堆与坟前木棍：写出 `yukkuri_props/leaf_grave.json`、`leaf_grave_stick.json` 和共享 `index.json` 的条目（owner `leaf_grave`） |

九种形态：寿终／未知 `natural`、饿死 `starved`、烧死 `burned`、压死 `crushed`、外伤 `violent`、溺死 `drowned`、冻死 `frozen`、病死 `sick`、献身 `offered`（请吃了我：安详闭眼 N070 `dying_closed`、微淡肤色与去腮红，运行时沿中线一分为二）；另有溶化图集 `dissolving`。泡软不换图集，只叠加姿态与 `soaked` 表层。

## 做法

- **死亡脸**以已认可的标准表情（`provenance/standard-expressions.json`）为底：N068 闭眼平嘴（眼改画为灰色凹陷中的平缝，口换用 N069 的松弛小口，避免像熟睡）、N044 干枯失神、N027 白眼哭喊（叠加发面伤口包 `dry_face.py` 的三级干枯并去掉泪）、N045 压扁失神、N026 失神垂舌、N069 白眼喘嘴、N060 寒冷发颤（瞳孔蒙上灰蓝霜色）、N070 虚弱闭眼。改画部分是项目美术调整，不属于已认可表情本身。N068／N044／N026 的原作参照分别为寿命、干物死与キリ死亡脸（见各预设 `sources`）；其余对应关系为项目选择。溶化图集用 N069，五官向肤色褪去 78%，泪与效果层去除。
- **调色**按运行网格 UV 求出皮肤、头发、饰物实际采样的纹素，只改这些纹素；圆润身体的皮肤是单一色块，所以皮肤上的纹样不画进图集。死者腮红按配方淡去。烧死在头发色块上撒少量灰点，黑发也能看出。馅料用偏紫的豆沙褐，不用血红。
- **表层**是 64×16 的环向贴图：u 绕身体一周、正面在 0.5，v 从头顶到足底，运行时贴在实际蒙皮外侧 0.03 单位，受伤补丁处让给伤口美术。纹样为干纹、裂口露馅、焦黑结痂与灰、刀口渗馅、湿斑与滴水下摆、头顶与两侧的霜、黄斑与霉点、泡水大白斑与褶、溶化流痕；眼口区域留空。
- **姿态**只用整体缩放与不超过 12° 的侧倾，绕着地点；与饱腹塌陷、腐败塌陷相乘，高度下限 0.15。压死、外伤和溶化另画地面贴花（馅渍、侧边渗出的馅、面皮残渣），离地 0.02 格避免闪烁。
- **带茎遗体**：母体带着未完成的茎死去时，遗体保留死前已长出的那段茎并枯萎（配方 `stem`，导出到 `remains_forms.json` 的 `stem`）。根点随遗体姿态（缩放、侧倾，游戏内再乘饱腹与腐败塌陷），茎本身不随尸身压扁，半径乘 `thickness`；从根起每段保持长度与朝向，俯角按 `droop_degrees`×胎数茎长系数×弧长比例逐段压低，最陡 `steepest_degrees`，碰地就贴地。短梗松垂、长 `pedicel_slack` 倍，偏离竖直 `pedicel_splay_degrees` 向两侧交替摊开，实子碰地时其余长度把它摊在茎旁；实子停在死前大小、按 `fruit_shrivel` 干瘪，茎与短梗用枯褐 `colour`。未熟实子用 `remains_stem_fruit.png`：睡脸（未睁眼即死）、去腮红、肤色与头发褪向暗淡的干枯色。几何与净空核对见 [stem_growth.py](../../../../art/props/family-life/stem_growth.py)。
- **献身分体与切面**（项目设计）：`offered` 形态配合顶层 `split` 配置导出至 `remains_forms.json`（两半外移 `half_dx`、外翻 `half_roll_deg`、下沉 `half_dy`、随余量连续缩放 `shrink_xz`/`shrink_y`、内陷 `scoop_depth`、空皮阈值 `empty_cutoff`、碰撞宽度倍率 `width_scale`）。五张共享切面／裂缝贴图：`cut_dough_rim.png`（不着色，32×32 馒头皮切缘）、`cut_filling.png`（中性灰 32×32 湿润馅料纹理，运行时按种族馅料色板着色）、`cut_core.png`（中性灰 32×32 对半剖开的中枢馅切面圆盘，运行时按种族深色中枢馅色板着色）、`cut_empty.png`（不着色，32×32 吃空后的扁空面皮内壁）、`split_seam.png`（64×16 环向体表裂纹，`u=0.5` 正中与 `u=0/1` 背正中，用于分体前 1.5–2.2 秒的活体开裂演出）。实际左右半体网格（含头饰一同沿正中平面裁切）与切面中枢馅由客户端运行时对烘焙后的遗体网格生成。
- 色板、形状、比例与纹样均为项目美术设计，不复制外部图片。

- **小石碑**（项目设计）：安葬者做的小标记，方向先由概念图选出石碑与木墓标两款，渲染比较后选石碑（远看最像墓、在草地与土冢上对比清楚）。宽 4、高 6.5（另埋入 1）、厚 2 单位，阶梯圆顶；四个面直接采样原版 `smooth_stone` 贴图内部纹素（每 1/16 格一纹素，不复制原版像素），正面刻字是本项目 32×32 贴图上的四行横线（每 1/16 格两纹素，首行最短像名字），贴在正面前 0.04 单位。摆放与缩放见 `body/GraveBlock`。
- **叶堆与木棍**（项目设计，用户 12-30「使用树叶或者草掩盖尸体，插木棍立坟」）：叶堆由 2×1×2 单位的方块叠成，直接采样原版橡树与白桦树叶，每面里侧 0.25 单位衬一层苔藓，树叶的透空处看不见遗体；插几片原版矮草。分四层累加（`PropModels.render` 的 `units`）：1 堆在遗体右侧，2 围一圈、脸还露着（盖了一半），3 盖住脸，4 封顶（盖好）。尺寸按成体 `natural` 形态量，随遗体大小缩放；帽尖或蝴蝶结露在外面，认得出是谁。木棍就是原版木棍图标挤出一像素厚，与嘴里叼着的画法同图同大，原点在木棍的脚；它立在叶堆顶上、挨着遗体的帽子，或立在叶堆边的地上，两种都用（用户 12-31）。

## 选用范围与边界

图集覆盖九个圆润运行模型（灵梦、魔理沙、橙、爱丽丝、帕秋莉、螺壳魔理沙、和灵梦、灵胖、和灵胖）以及两个捕食种模型（蕾米莉亚、芙兰）。和灵梦与灵胖类按圆润导出器的做法，把灵梦死亡脸的五官框移到各自图集；灵胖类不套成熟脸风格；捕食种以各自当前运行图集为底合成标准死亡脸并对皮肤、头发与饰物／翼分区域调色。家油、豆型、半身、稀有形态等没有专用图集，保留睡脸与既有全身烧伤脸，只换姿态、表层与贴花（`offered` 形态同样沿用该回退与分体参数）。

```sh
python standards/yukkuri-library/drafts/remains/build.py      # --check 只读核对
python standards/yukkuri-library/drafts/remains/export.py     # --check 只读核对
python standards/yukkuri-library/drafts/remains/preview.py    # 输出主仓 .local/previews/remains/
python standards/yukkuri-library/drafts/remains/grave_marker.py  # --check 只读核对，--preview 出预览
python standards/yukkuri-library/drafts/remains/leaf_grave.py    # --check 只读核对
```
