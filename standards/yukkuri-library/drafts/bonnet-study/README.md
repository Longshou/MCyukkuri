# 灵梦与魔理沙 · 方块发束精修

本目录只制作成体发型候选。两种刘海都保留宽平的切面和错落的方块发梢，眉毛上方留空。魔理沙按游戏原版的正面轮廓排布七束刘海。中间三束呈阶梯状倒三角，两侧各经一束短发留出额角，再接长鬓发。灵梦保留额前叠层，中束比原版略短。两种的侧发与后发都有长短变化。发色沿用[库内标准角色](../../style-refs/README.md)，用小块高光表现转折。红结、魔女帽、缎带、辫子、可动鬓发、身体与五官不变。

在完整工作树执行 `<py> standards/yukkuri-library/drafts/bonnet-study/author.py --video`。省略 `--video` 只生成静态对照。生成器从已选用的角色模型、贴图和适配数据读取原件，只在本工作树的 `.local/tmp/bonnet-study/` 构建副本。可编辑的 `reimu.bbmodel`、`marisa.bbmodel` 和对照页 `index.html` 写入 `.local/previews/bonnet-study/`。脚本不发布、不替换游戏资源。

[发束脚本](hair.py)根据横截面生成发束，检查退化三角面和每条边的对向连接。保留部件名称、层级与动画，按新顶点高度在原头部相邻切片之间插值。发束贴图只用图集底部空白区。对照页由 `scripts/preview.py` 与 `origin/main` 同机位渲染，覆盖待机、微笑行走和生气伸长。

生成后运行 `node standards/yukkuri-library/drafts/bonnet-study/check_poses.cjs`。检查器在离线姿势引擎中对照原件，核对骨骼、徽章三角面位置以及所有未改部件的顶点、UV 和权重。魔理沙逐束对照原版发梢和上一级切口的高度与左右边界。采样现有动作、表情区间和各待机脸，检查有限数值及相邻发束的三轴投影。投影重叠仍可能有穿插，需另看正面、斜前方和斜后方录像。

需要正面近景和 Blender 大图时，在对照页生成后依次执行以下命令。静态网格来自检查器已核对过的适配结果，与捕食种共用[布光和材质](../predator-redesign/blender_scene.py)。

```powershell
$dir = 'standards/yukkuri-library/drafts'
node "$dir/bonnet-study/check_poses.cjs" --studio
& 'D:/Blender/blender.exe' -b --factory-startup --python-exit-code 1 -P "$dir/predator-redesign/blender_scene.py" -- reimu marisa
<py> "$dir/bonnet-study/author.py" --portraits
```
