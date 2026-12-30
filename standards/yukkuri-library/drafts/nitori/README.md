# 荷取种成体

无背包代表造型，待用户确认。用 Blockbench 打开 [nitori.bbmodel](output/nitori.bbmodel)，隐藏 `nitori_cap` 整组即可摘帽。两侧短束各自挂在 `bunch_left`、`bunch_right` 上，发圈随发束保留。模型内嵌 [常态图集](output/nitori.png)，同一套 UV 可换用[闭眼笑](output/closed_smile.png)或[生气](output/angry.png)。

## 依据与取舍

- [百科「种类」](../../../../wiki/pages/types.md)和[种族目录 F142](../../../../wiki/hakkei-reference/lore/species/README.md)记载荷取能游水、从嘴里射水。[F142 原文](https://yukkuri.fandom.com/wiki/Yukkuri_Nitori)列绿帽，只有部分画法配绿包。用户本轮选定绿短檐帽、水蓝短发、两侧短束、后发贴背和无背包。
- [种族差异](../../../../wiki/setting/species.md)原收八种。这份草稿按用户点名新增，沿用[动作与长相](../../../../wiki/setting/motion.md)的无躯干圆身和[可摘头饰](../../../../wiki/setting/ornament.md)的做法。项目[建模参考](../../../../wiki/art-references/README.md)缺荷取多视图，金色水滴涟漪、发圈、发色明暗和发梢轮廓是本次设计。
- 这一版只交造型。模型和骨架在草稿目录内，不登记为游戏种族，不改变其他形态或共享表情。

## 制作与导出

在工作树根目录运行，Python 路径见[开发约定](../../../../AGENTS.md)。

```powershell
<py> standards/yukkuri-library/drafts/nitori/author.py
<py> standards/yukkuri-library/drafts/nitori/render.py
```

[shape.py](shape.py) 用[发束与色块工具](../../presentation/placement-fit/styles/kit.py)构造发顶、刘海、后发、两侧短束和中空帽冠。短檐单独绕弧线放样，帽面图案画在正面板的 UV 内。

[author.py](author.py) 通过[成体装配工具](../adult_study.py)从[标准体型](../../body-standard/README.md)的爱丽丝组件和配套装配文件取圆身、弧面五官、基础骨架和表情槽。头发随身体高度切片，短束挂在发圈高度，帽子整组刚性绑定。图集为 256 × 256，最后 64 行留给新发色和头饰。表情只在本种图集上调整眉毛和虹膜颜色。可编辑几何在 Blockbench 文件里，双骨骼权重、基础片段在[动作骨架](output/animation-rig.json)和[模型数据](output/runtime.model.json)里。

[render.py](render.py) 调用库内离线渲染器，输出到当前工作树的 `.local/previews/nitori-refined/`。两张图分别展示成体六视图、摘帽与表情。加 `--before-rev 8ace075d6d` 另出同角度初版对照，可看帽顶分片、短檐包边、水滴涟漪和双束发梢的变化。
