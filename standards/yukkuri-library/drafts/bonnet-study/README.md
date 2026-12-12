# 灵梦与魔理沙的头饰候选

仅供外观对照。灵梦的红结从结心向外上扬，白边随结面向后弯。魔理沙的帽冠逐层内收，帽尖下垂，浅色蝴蝶结的折面用明暗区分。保留宽帽檐、结心挂点、发束和脸部。造型以库内[标准角色参考](../../style-refs/README.md)为准。

在完整工作树执行 `<py> standards/yukkuri-library/drafts/bonnet-study/author.py --video`。省略 `--video` 只做静态对照。生成器读取已选用的角色模型、贴图及其适配数据，只在当前工作树的 `.local/tmp/bonnet-study/` 构建副本。可编辑的 `reimu.bbmodel`、`marisa.bbmodel` 与对照页 `index.html` 写入 `.local/previews/bonnet-study/`。脚本不发布、不替换游戏资源。

Blockbench 文件沿用组树、枢轴和原始动画。对照页由 `scripts/preview.py` 与 `origin/main` 同机位渲染，使用游戏的动作修正及头饰适配。只改变原位头饰顶点的位置和 UV，保留顶点顺序、骨骼权重与表情部件。每张图集只写空白底部区域。生成器检查动作轨道索引、表情补丁范围和可选表情贴图。对照覆盖待机、微笑行走和生气伸长。

生成后运行 `node standards/yukkuri-library/drafts/bonnet-study/check_poses.cjs`。检查器用离线姿势引擎采样现有动作、表情区间及各待机脸，检查顶点数值和相邻头饰部件的三轴投影。投影重叠仍可能有穿插，需另看录像。
