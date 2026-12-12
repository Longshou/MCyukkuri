# 普通种成体发型与头饰候选

灵梦保留两侧露眉的方形缺口，中央一束收在原版宽切口，去掉下方细尖。魔理沙保留七束刘海的两级切口和倒三角轮廓。爱丽丝留细发尖，妖梦的银发末端更宽。橙保留不对称的错落发梢和外翘侧发。帕秋莉帽下按原来五组分束，长后发仍垂到近地处。

[头饰和余发](finish.py)处理灵梦大红结与发筒、魔理沙帽檐帽尖与辫结、爱丽丝花边发箍、妖梦黑发箍与侧结、橙帽沿及耳环、帕秋莉软帽与月饰。头顶和可动发束按原发色分出发丝明暗。爱丽丝和妖梦发箍下的头发内收，给头饰摆动留空。身体、五官、骨架及动作不变。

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

第一步省略 `--video` 只出静态对照。对照由 `scripts/preview.py` 从 `origin/main` 和候选副本同机位渲染。姿势检查器核对骨骼、徽章挂点、未改部件、发梢切口与头饰权重，采样动作、表情和相邻发束三轴投影。投影无法排除穿插，仍需看正面和侧后方录像。

构建副本位于本工作树的 `.local/tmp/ordinary-models/`。对照页、六个可编辑的 Blender 文件和有独立制作源的五个 Blockbench 文件位于 `.local/tmp/ordinary-review/bonnet-study/`。妖梦从爱丽丝派生，使用适配后的独立 Blender 模型。脚本不替换游戏资源。
