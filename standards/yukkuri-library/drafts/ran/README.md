# 八云蓝种成体

按[种族差异](../../../../wiki/setting/species.md)制作的特殊油库里成体。用 Blockbench 打开 [ran.bbmodel](output/ran.bbmodel)。隐藏 `ran_cap` 可以摘下整顶白帽，看到金色狐耳。帽冠前方和侧后方各贴两张短符，纸尾在褶边上方轻轻翘起。

## 依据与取舍

- [种族目录 F150](../../../../wiki/hakkei-reference/lore/species/README.md)写有多条绒尾。[建模参考](../../../../wiki/art-references/README.md)缺八云蓝的定版多视图。本稿取九尾，配琥珀眼和金色短发。
- 按用户 12-31 的反馈，把长符从耳套移到帽冠。参考 [THBWiki 的外貌特征](https://thwiki.cc/八云蓝#外貌特征)中的白帽、黄纸朱纹和浅蓝穗子，以及[で～たむ的插画](https://twiman.net/user/1444264891502587905/illust/1770390739861811256)中短符错落的角度。四张符纸的位置和像素纹样由本稿设计。耳套尖端只留绒球和穗子。
- 沿用[圆身](../../body-standard/README.md)的弧面五官和表情槽。后发向中间收短，让出尾根。外侧两条尾巴从侧面向前拢，白梢朝外翘，其余七条向背后上方错开。狐耳可以分别转动。此稿没有新增游戏生成、行为或专属动作。
- 眼影取琥珀色，外眼角用朱色向两侧收尖，眼底露出金色反光。闭眼笑时沿弯起的眼睑重画眼尾，保留原有的腮红和嘴型。

## 九尾关节

在 Blockbench 里展开 `rump`。中尾为 `tail_0`，左右各四条从上到下编号为 `tail_left_1` 至 `tail_left_4`、`tail_right_1` 至 `tail_right_4`。每条尾巴有七节，依次是原尾根、`_seg_1` 至 `_seg_5`、`_tip`。轻翘白梢只转 `_tip`，卷起整段白毛时带上 `_seg_5`，需要更大的弧度再带动中段。

Blockbench 中按节分组编辑网格。接缝的双骨权重保存在下方的骨架和网格数据中，弯曲效果看 `--tails` 导出的对照视频。视频先单独试弯中尾，再从背后看九尾，试摆轨道只用于预览。

## 制作与导出

在工作树根目录运行，Python 路径见[开发约定](../../../../AGENTS.md)。

```powershell
<py> standards/yukkuri-library/drafts/ran/author.py
<py> standards/yukkuri-library/drafts/adult_sheets.py --before-rev 5e3348175f
<py> standards/yukkuri-library/drafts/ran/render.py --before-rev 5901e3f01b
<py> standards/yukkuri-library/drafts/ran/render.py --tails --before-rev b11c70da9c
```

[造型](shape.py)中的 `FAN` 给出中尾和四对侧尾的走向。每条尾巴沿曲线铺开截面，在金毛和白梢的交界处交错伸出毛尖。[装配入口](author.py)生成内嵌[常态图集](output/ran.png)的模型、[骨架](output/animation-rig.json)和[网格数据](output/runtime.model.json)。同一套 UV 可换用[闭眼笑](output/closed_smile.png)、[得意](output/smug.png)和[开口笑](output/open_smile.png)。

[出图入口](render.py)输出同角度帽饰对照、六视图、摘帽与表情、符纸近景到 `.local/previews/ran-seals/`，九尾关节对照输出到 `.local/previews/ran-tail/`。另用 [adult_sheets.py](../adult_sheets.py) 输出两种成体各四个表情的妆前、妆后对照，见 `.local/previews/special-makeup/`。
