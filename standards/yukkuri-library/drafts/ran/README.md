# 八云蓝种成体

按[种族差异](../../../../wiki/setting/species.md)制作的特殊油库里成体。用 Blockbench 打开 [ran.bbmodel](output/ran.bbmodel)。隐藏 `ran_cap` 可以摘下整顶白帽，看到金色狐耳。两张符纸的上端固定在耳套上，下端垂在褶边前方。

## 依据与取舍

- [种族目录 F150](../../../../wiki/hakkei-reference/lore/species/README.md)写有多条绒尾。[建模参考](../../../../wiki/art-references/README.md)缺八云蓝的定版多视图。这一版取九尾，配琥珀眼、金色短发、红边折褶和朱色符纹。九尾、分色和帽型是本稿的设计取舍。
- 沿用[圆身](../../body-standard/README.md)的弧面五官和表情槽。后发向中间收短，让出尾根。外侧两条尾巴从侧面向前拢，白梢朝外翘，其余七条向背后上方错开。两耳和九尾各有独立骨骼，尾根挂在 `rump` 下。此稿没有新增游戏生成、行为或专属动作。

## 制作与导出

在工作树根目录运行，Python 路径见[开发约定](../../../../AGENTS.md)。

```powershell
<py> standards/yukkuri-library/drafts/ran/author.py
<py> standards/yukkuri-library/drafts/ran/render.py
```

[造型](shape.py)中的 `FAN` 给出中尾和四对侧尾的走向。每条尾巴沿曲线铺开截面，在金毛和白梢的交界处交错伸出毛尖。[装配入口](author.py)生成内嵌[常态图集](output/ran.png)的模型、[骨架](output/animation-rig.json)和[网格数据](output/runtime.model.json)。同一套 UV 可换用[闭眼笑](output/closed_smile.png)、[得意](output/smug.png)和[开口笑](output/open_smile.png)。

[出图入口](render.py)输出六视图、摘帽与表情、符纸近景到 `.local/previews/ran-fan/`。
