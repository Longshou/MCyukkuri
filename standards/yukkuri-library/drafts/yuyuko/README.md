# 幽幽子种成体

用户选定 A 版。卷度集中在发束中段，两侧波峰错开，后发从中间分向两边，发梢只轻微外翻。用 Blockbench 打开对应模型，隐藏帽子整组能看到完整发顶。两版共用圆身和脸，方便同角度看轮廓。

| 造型 | 模型 | 帽子组 |
| --- | --- | --- |
| A 外翻短卷发、宽褶软帽 | [yuyuko_waves.bbmodel](output/yuyuko_waves/yuyuko_waves.bbmodel) | `yuyuko_waves_cap` |
| B 内收齐颊发、窄褶低帽，保留作对照 | [yuyuko_bob.bbmodel](output/yuyuko_bob/yuyuko_bob.bbmodel) | `yuyuko_bob_cap` |

## 依据与取舍

- [种族目录 F200](../../../../wiki/hakkei-reference/lore/species/README.md)和 [F200 原文](https://yukkuri.fandom.com/wiki/Yukkuri_Yuyuko)提到蓝帽、带红旋纹的三角巾和爱吃的习性。采用[标准圆身](../../body-standard/README.md)和[可摘头饰](../../../../wiki/setting/ornament.md)，用现有的想吃、咀嚼和满足表情展示常态以外的样子。
- [建模参考](../../../../wiki/art-references/README.md)缺幽幽子种的定版多视图。樱粉发色、卷度、帽褶、眉眼配色和红旋纹像素稿由本次绘制。这里仅收成体造型草稿，未改动[现行种族](../../../../wiki/setting/species.md)和共用表情。

## 制作与导出

在工作树根目录运行，Python 路径见[开发约定](../../../../AGENTS.md)。

```powershell
<py> standards/yukkuri-library/drafts/yuyuko/author.py
<py> standards/yukkuri-library/drafts/yuyuko/render.py
```

[造型](shape.py)沿用[发束工具](../../presentation/placement-fit/styles/kit.py)的阶梯发梢和色阶。帽里、褶边、帽带和帽冠沿同一组环线放样，三角巾随帽冠弯折，红旋纹直接画入布面。

[制作入口](author.py)用[成体装配工具](../adult_study.py)复用标准爱丽丝的圆身、弧面脸、骨架和表情槽。在 `output/<造型名>/` 中，模型内嵌同名常态图集，另有可替换的 `open_drool.png`、`chewing_closed.png` 和 `satisfied.png`。权重和基础片段见同目录的 `animation-rig.json` 与 `runtime.model.json`。

[出图入口](render.py)用[离线对照工具](../adult_sheets.py)输出成体、侧背与帽冠、摘帽和进食表情四张对照图到 `.local/previews/yuyuko-pair/`。加 `--before-rev d10bb73672` 另出 A 版卷发精修前后对照。
