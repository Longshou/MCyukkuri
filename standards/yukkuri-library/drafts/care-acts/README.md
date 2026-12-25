# 亲油照顾新生儿的动作草稿

舔屁股帮排便（1A–1D）、擦擦脸（2A–2C）、嘴对嘴喂食（3A–3C）各几种做法，等用户在「待你查看」的 `wp-care-acts-1226` 页选定，选定前不进游戏。代表形态是成年灵梦配新生灵梦、魔理沙配新生灵梦。

- `takes.py`：每种做法的全部参数（时长、两边身体的关键帧、贴近程度、退后距离、辫梢目标、表情）和页面文字。
- `author.py`：按参数逐帧解出亲油往前凑多少才刚好碰到孩子，编译成片段并检查互相穿入、倾角、辫子和表情停留，写进 `.local/drafts/care-acts/`。选定的做法照 `rows.json` 搬进 `motions/variants/lore/recipe.json`。

```
<py> standards/yukkuri-library/drafts/care-acts/author.py [做法名…]
<py> scripts/preview.py video <主题> --scene .local/drafts/care-acts/scenes.json --size 380 380 --fps 20 --decision "<看什么>" --by "<模型> · <推理强度>"
```
