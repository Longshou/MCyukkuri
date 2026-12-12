# 灵梦与魔理沙的头饰候选

本目录只制作成体外观对照。灵梦的红结从结心向外展开，结面带两道立体褶，外侧有浅色窄边和六瓣花边，身后垂下两条燕尾飘带。魔理沙的帽檐两侧向上卷，帽冠从贴合头发的圆角底座逐渐收成弯尖，正面有偏向一侧的浅色大结。造型参考[库内标准角色](../../style-refs/README.md)。

在完整工作树执行 `<py> standards/yukkuri-library/drafts/bonnet-study/author.py --video`。省略 `--video` 只做静态对照。生成器读取已选用的角色模型、贴图及其适配数据，只在当前工作树的 `.local/tmp/bonnet-study/` 构建副本。可编辑的 `reimu.bbmodel`、`marisa.bbmodel` 与对照页 `index.html` 写入 `.local/previews/bonnet-study/`。脚本不发布、不替换游戏资源。

[头饰制作脚本](millinery.py)用连续的截面重建头饰，检查退化三角面和每条边的对向连接。沿用原部件名称、挂点、骨骼和动画，按头饰的刚性绑定输出替换网格，保留发束与表情部件。色板只占用图集底部的空白区。头饰三角编号已改变，徽章挂点和脱落道具未纳入候选，采用前需按新网格重新适配。

生成后运行 `node standards/yukkuri-library/drafts/bonnet-study/check_poses.cjs`。检查器用离线姿势引擎采样现有动作、表情区间及各待机脸，检查顶点数值和相邻头饰部件的三轴投影。投影重叠仍可能有穿插。对照页由 `scripts/preview.py` 与 `origin/main` 同机位渲染，可从正面、斜前方和斜后方查看微笑行走和生气伸长时的轮廓与贴合度。
