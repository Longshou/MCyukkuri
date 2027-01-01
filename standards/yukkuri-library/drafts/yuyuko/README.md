# 幽幽子种成体

以用户选定的 A 版为底稿，保留宽褶蓝帽和圆脸。额发偏分，眉间落下一小绺弯钩。卷度集中在两颊发束中段，发尾错开高低，顺势垂下，只在末端轻轻向外翻。侧发和后发分层散落，摘帽后能看到偏向一侧的发旋。用 Blockbench 打开对应模型，隐藏帽子整组即可摘帽。

| 造型 | 模型 | 帽子组 |
| --- | --- | --- |
| A 蓬松散卷、宽褶软帽和立起的三角巾 | [yuyuko_waves.bbmodel](output/yuyuko_waves/yuyuko_waves.bbmodel) | `yuyuko_waves_cap` |
| B 内收齐颊发、窄褶低帽，保留作对照 | [yuyuko_bob.bbmodel](output/yuyuko_bob/yuyuko_bob.bbmodel) | `yuyuko_bob_cap` |

## 依据与取舍

- [种族目录 F200](../../../../wiki/hakkei-reference/lore/species/README.md)和 [F200 原文](https://yukkuri.fandom.com/wiki/Yukkuri_Yuyuko)提到蓝帽、带红旋纹的三角巾和爱吃的习性。采用[标准圆身](../../body-standard/README.md)和[可摘头饰](../../../../wiki/setting/ornament.md)，用现有的想吃、咀嚼和满足表情展示常态以外的样子。
- [建模参考](../../../../wiki/art-references/README.md)缺幽幽子种的定版多视图。按用户 12-31 的反馈保留蓬松的散卷，收住两颊、侧发和后发向上卷回的发梢。樱粉发色、帽褶、眉眼配色和红旋纹沿用原稿。这里仅收[特殊种](../../../../wiki/setting/species.md)成体造型草稿，未接入玩法或修改共用表情。

- 卷发版在原眼型外侧加弧形樱粉眼影和梅色眼线，瞳孔下缘留一弯浅粉反光。常态、想吃和咀嚼改用与满足表情相同的粉色腮红。闭眼时眼线跟着眼睑落下。B 版保留原脸。

## 制作与导出

在工作树根目录运行，Python 路径见[开发约定](../../../../AGENTS.md)。

```powershell
<py> standards/yukkuri-library/drafts/yuyuko/author.py
<py> standards/yukkuri-library/drafts/adult_sheets.py --before-rev 5e3348175f
<py> standards/yukkuri-library/drafts/yuyuko/render.py
```

[A 版卷发](curls.py)沿每绺头发的走向旋转截面，靠近末端时逐渐收细。像素高光沿弧长铺开，转弯处跟着发束走。[帽型和 B 版齐颊发](shape.py)沿用[发束工具](../../presentation/placement-fit/styles/kit.py)。帽里、褶边、帽带和帽冠沿同一组环线放样，红旋纹直接画入布面。按用户 12-31 补充，A 版三角巾从帽檐前方立起，只有底边折入帽檐，侧面能看见布面和帽冠之间的空隙。

[制作入口](author.py)用[成体装配工具](../adult_study.py)复用标准爱丽丝的圆身、弧面脸、骨架和表情槽。在 `output/<造型名>/` 中，模型内嵌同名常态图集，另有可替换的 `open_drool.png`、`chewing_closed.png` 和 `satisfied.png`。权重和基础片段见同目录的 `animation-rig.json` 与 `runtime.model.json`。

[出图入口](render.py)用[离线对照工具](../adult_sheets.py)输出额发与颊卷、侧背、摘帽和进食表情四张对照图，以及单独的三角巾近景到 `.local/previews/yuyuko-curls/`。加 `--before-rev 5901e3f01b` 看 A 版调整发尾前后的同角度对照，不加则对照 A、B 两版。另用 [adult_sheets.py](../adult_sheets.py) 输出两种成体各四个表情的妆前、妆后对照，见 `.local/previews/special-makeup/`。
