# 草稿素材

本目录保存尚未并入正式标准源的制作草稿，以及已选用道具、伤口与遗体的现行制作源（导出脚本和 `art/props/*`、`art/source/*` 清单直接读取这里的路径，不要改名）。正式表情源以 [`expressions/index.json`](../expressions/index.json) 及其配方为准；标准集合与指纹见[标准表情](../STANDARD-EXPRESSIONS.md)。

| 入口 | 用途 |
| --- | --- |
| [待选表情](face-parts/author.py) | 等用户挑选的表情草稿。`author.py` 是唯一制作源，写着新部件、每张脸的组合、用在什么场景和那里现在用的脸，以及画在头上的符号，`parts/`、`presets/` 由它生成（`--check` 核对）；`--pairs <页>` 输出 `scripts/preview.py faces` 的参数。选中的归入正式表情，没选中的删去。 |
| [鼓腮试模](cheek-model/README.md) | 已暂停 |
| [身体纹样](body-marks/README.md) | 伤口与身体标记制作源 |
| [照料扩展](care-expansion/README.md) | 照料设施与物品草稿 |
| [冷冻收容柜](cold-storage/README.md) | 冷冻收容设施草稿 |
| [照料道具](care-props/README.md) | 食盆、窝、厕所等照料道具共用制作源 |
| [操作器具](operation-tools/README.md) | 接触操作器具模型 |
| `block-props/` | 原版风格世界道具共用工具：`kit.py`（体素长方体、八角平面与内缩、阶梯球、贴图、`.bbmodel`、网格、图标挤出，色阶取自 `item-icons/draw.py`；选用规则写在其说明中）与道具物品模型模板；`devices.py`（放置设备：饮水器、沙厕与脏态、便堆）、`forage.py`（储粮堆）；窝不在此，见[照料道具](care-props/README.md)；`preview.py <输出目录> <道具 ID>… [--before [<标签>=]<Git 引用> …] [--label <本树标签>] [--fill <道具>:<填充>:<份数>]` 出新旧对照（图标与 1×／4×、两个视角、与成体幼体同尺度；`--before` 可重复，按顺序排出多个旧版本），再用 `scripts/preview.py collection` 发布 |
| [大型游具](playgrounds/README.md) | 陶管、滑梯、蹦床、水池 |
| `consumables/` | 消耗品模型制作源（`build.py`、`recipe.json`） |
| [物品栏图标](../../../art/props/item-icons/README.md) | `item-icons/`：立体道具类物品的 16×16 物品栏图标（`draw.py`、`preview.py`） |
| [成体流程适配](rapem-alice/README.md) | 成体外形适配与离线查看工具 |
| [荷取种](nitori/README.md) | 无背包成体、可摘绿短檐帽和两侧短束 |
| [幽幽子种](yuyuko/README.md) | 外翻短卷发与宽褶软帽，另存齐颊发与低帽供对照 |
| [头饰考据草稿](lore-study/README.md) | 灵梦外展红结与橙软帽／猫耳／深色尾候选草稿（帕秋莉软帽已并入正式细部造型） |
| [灵梦鬓发](reimu-locks/README.md) | 照用户选的画做的细关节鬓发草稿，第三轮，页面 `reimu-locks-r3`（第一轮三种做法在提交 `8d6af06f11`，第二轮在 `85b11ef868`，都没采用）。`locks.py` 是形状、关节与笔触，`build.py` 在 `.local/tmp/` 造出试看用的资源目录（不改游戏模型），`beside.py` 把模型摆到画旁边同角度对照，`gate.py` 在草稿上跑姿态测试，`check.py` 量露皮、穿插与重合面，`shots.py`／`struggle.py` 出图与挣扎片，`page.py` 出对比页和总览图 |
| [遗体造型](remains/README.md) | 按死因的遗体形态与水中溶化 |
| `rounded-standard-body/` | 已推广到[圆润标准体型](../body-standard/README.md)；保留的批准时快照供 `body-standard/verify_sources.py` 比对 |

新增草稿按主题建目录；正式采用后更新对应标准源和来源登记。
