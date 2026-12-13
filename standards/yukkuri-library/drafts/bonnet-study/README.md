# 普通种成体发型与头饰候选

灵梦保留两侧露眉的方形缺口，中央一束收在原版宽切口，去掉下方细尖。魔理沙保留七束刘海的两级切口和倒三角轮廓。爱丽丝留细发尖，妖梦的银发末端更宽。橙参考 [Wiki 的短发近景](../../../../wiki/art-references/works/M08.md)，侧发沿耳下贴颊收束，保留可动鬓发、猫耳和耳环。普通橙、长尾橙与圆尾橙的绿帽随发顶弧度向两侧下落，帽沿用深绿压边接浅色褶边，帽体与褶边沿用原佩戴骨骼。帕秋莉帽下按原来五组分束，长后发仍垂到近地处。

[头饰和余发](finish.py)处理灵梦大红结与发筒、魔理沙帽檐帽尖与辫结、爱丽丝花边发箍、妖梦黑发箍与侧结、帕秋莉软帽与月饰。头顶和可动发束按原发色分出发丝明暗。爱丽丝和妖梦发箍下的头发内收，给头饰摆动留空。灵梦的红结和发筒加缝线与滚边，灵梦各形态的红结按发量下移并贴入后发，魔理沙的帽结为素色，辫尾保留绣星，爱丽丝红发带加浅色细线，妖梦侧结用银灰结心，帕秋莉软帽下沿用淡紫织边。身体、五官、骨架及动作不变。

[发束脚本](hair.py)用横截面构造封闭网格，检查退化三角面和反向边。新顶点按高度在相邻头部切片间插值，发丝高光只占候选图集底部空白区。生成器保留部件名称和顺序。帕秋莉原先的密集发片槽位分担五束刘海的表面，灵梦原来的细尖槽位承接中束底面。

在完整工作树执行以下命令。`$py` 指向仓库约定的 Python。工作树与当前主线的动作不同时，给 `author.py` 的构建和正面近景命令加 `--source <主线检出目录>`。单独复查一个形态时，各命令均可附加 `--model <形态>`，Blender 需将该选项放在 `--` 后。

```powershell
$d = 'standards/yukkuri-library/drafts/bonnet-study'
& $py "$d/author.py" --video
node "$d/check_poses.cjs" --studio
& 'D:/Blender/blender.exe' -b --factory-startup --python-exit-code 1 -P "$d/studio.py"
& $py "$d/author.py" --front
& $py "$d/author.py" --portraits
```

第一步省略 `--video` 只出静态对照。对照由 `scripts/preview.py` 从 `origin/main` 和候选副本同机位渲染。姿势检查器核对骨骼、徽章挂点、未改部件、发梢切口与头饰权重，采样动作、表情和相邻发束三轴投影。橙另取头发左右前后四个点，逐姿势检查它们是否仍在帽口内。家灵梦逐姿势检查结心内侧与后发接触。采样无法排除所有穿插，仍需看正面和侧后方录像。

构建副本位于本工作树的 `.local/tmp/ordinary-models/`。对照页、六个可编辑的 Blender 文件和有独立制作源的五个 Blockbench 文件位于 `.local/tmp/ordinary-review/bonnet-study/`。妖梦从爱丽丝派生，使用适配后的独立 Blender 模型。脚本不替换游戏资源。

## 水生魔理沙与其他形态

[变体制作](variants.py)沿用成体的发束和头饰做法，按各自的发际线、发量和图集空位调整。保留家油、豆形与稀毛原有的束数，[灵胖和多毛](soft_hair.py)用连续发面衔接头顶和后发，保留灵胖较高的发顶与小蝴蝶结。多毛两侧发团按 [Wiki 设定](../../../../wiki/hakkei-reference/lore/species/reimu/wasa-reimu.md)做成蓬松的圆形，沿用原鬓发骨骼。[被炉魔理沙](kotatsu.py)在木桌板下围一整圈褶被，脸前提起，向两侧垂下，保留正面的徽章挂点。水生魔理沙戴帽和划水都用原版帽船，壳种保留原壳。[家油与豆形](compact.py)分别沿卵形和高脸重做头顶、刘海、鬓发与后发。家油短发向内收，豆形发尾避开眉眼。灵梦红结从结心向外展开，豆形的结翼抬高。家灵梦发顶略压平。家魔理沙和豆魔理沙沿用原来的方块帽檐、分层帽身和折角帽尖，保留素色帽结。家魔理沙帽檐内侧加一层贴发的衬面。保留发辫夹取点，徽章随原挂面下移，挂点三角形和权重不变。

在工作树根目录依次运行以下命令。若需指定正式素材所在检出，两条 Python 命令都附加相同的 `--source <路径>`。

```powershell
& $py "$d/variants.py"
node "$d/check_poses.cjs" --variants --studio
& 'D:/Blender/blender.exe' -b --factory-startup --python-exit-code 1 -P "$d/studio.py" -- --variants
& $py "$d/variant_review.py" --portraits
```

候选副本在 `.local/tmp/variant-models/`。可编辑模型和对照页分别在 `.local/tmp/variant-review/` 下的 `studio/` 和 `variant-study/`。只在同一批模型和原版均未变化时给最后一条命令加 `--resume` 续渲。
