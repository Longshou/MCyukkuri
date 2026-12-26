# 捕食种造型草稿

用户已认可本目录做出的蕾米莉亚、芙兰成体造型（2026-12-13），现行制作源是[捕食种包](../../subspecies/predator/README.md)。本目录保留认可时的草稿与脚本，新的修改在捕食种包做。

两种刘海都按原版七束的长度分布制作，中束收窄，两侧在眉上留空。蕾米莉亚和芙兰的中束向相反方向略偏。芙兰把侧马尾收进鬓发，用红白发带标出束口。两种的咬取嘴型在 14×12 的格子里占 8×6 格，动作张到最大时保持原尺寸。张嘴笑、哈欠和哭泣等表情分别画出牙尖和唇线。嘴型按表情分组收在配方的 `mouth_tiles`，不改共用表情。

腮红沿用[公共五官规则](../../../../docs/roles/art.md)和魔理沙的同名表情，咬取沿用生气脸。图集合成后逐像素核对左右腮红，包括鼓腮高光。姿势检查另用灵梦校验腮红网格、UV、权重和变形补丁。

## 造型依据

- [项目图录 EH02 第 3 页](../../../../wiki/art-references/ehentai/works/EH02.md)用来区分两种无胴体飞行轮廓。按[蕾米莉亚](../../../../wiki/hakkei-reference/lore/species/remilia/README.md)的短发和蝙蝠翼、[芙兰](../../../../wiki/hakkei-reference/lore/species/flandre/README.md)的枝状翼制作。背面、发色、后结与侧结、芙兰侧马尾和每翼四枚晶体沿用[项目参考](../../subspecies/predator/REFERENCES-RUNTIME.md)。
- [观察日记种类表](https://w.atwiki.jp/ykansatu/pages/16.html)写到两种的帽子和可动翼，芙兰有尖牙。两种都常显虎牙遵循[演出准则 E10](../../../../docs/PERFORMANCE_RULES.md)。共用身体轮廓、眼位及像素密度取自本库的魔理沙，配色、帽檐褶边、发束与翼面均由本项目制作。

## 重建

在完整工作树根目录依次执行下列命令。`<py>` 见[开发约定](../../../../AGENTS.md)，Blender 使用后台模式。

```powershell
$draft = 'standards/yukkuri-library/drafts/predator-redesign'
<py> "$draft/author_remilia_draft.py"
node "$draft/check_poses.cjs"
& 'D:/Blender/blender.exe' -b --factory-startup --python-exit-code 1 -P "$draft/blender_scene.py"
<py> "$draft/render_preview.py" --selfcheck
<py> "$draft/render_preview.py" --compare --no-inbox
```

- [制作脚本](author_remilia_draft.py)读取[配方](recipe.json)，生成 [蕾米莉亚](output/remilia.bbmodel)、[芙兰](output/flandre.bbmodel)、各自的动作骨架、模型 JSON、清单和四张代表表情图集。Blockbench 文件用于编辑几何，动作与双骨骼权重以同目录的骨架和模型 JSON 为准。
- [Blender 脚本](blender_scene.py)按部件建网格，嵌入贴图，保留帽子、翅根和晶体枢轴。静态场景与渲染图在工作树的 `.local/previews/predator-redesign/`。
- [预览脚本](render_preview.py)在临时目录合成全部可选表情。沿用相同的弧面五官网格，按名称重映射表情和噗咕补丁。发束已经贴合，跳过现用模型的二次适配。正面近景、表情和动作对照由 `scripts/preview.py` 读取 `origin/main` 生成。预演时将 `MCYUKKURI_PREVIEWS` 指向工作树的 `.local/previews`，确认后再登记到共享入口。
- [姿势检查](check_poses.cjs)通过离线渲染器采样每个动作、表情区间和待机脸，检查关节、贴图坐标、有限数值、翼根与发束接触、七束刘海和帽子与发顶的接触、捕食动作的翼尖离地。采样不覆盖所有动作和表情组合，遮挡与穿插还需看画面。
