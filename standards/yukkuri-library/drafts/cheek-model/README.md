# 灵梦噗咕鼓腮试模

两种草稿都沿用 `puff` 的身体节奏、闭眼噗咕嘴和原腮红。闭眼吸气时两腮用 8 刻鼓起，睁眼前收回。只试灵梦的普通噗咕，不接入游戏。

| 方案 | 做法 |
| --- | --- |
| A · 两边鼓起 | 保留原身体的 192 个三角面。两侧各用 38 个三角面做带倒角的圆腮，随原鼓腮骨从脸内鼓出，腮红贴着前端移动。 |
| B · 下脸撑开 | 身体在腮红处加一圈，嘴两旁留出折面，共 248 个三角面。两颊向前、向外撑开，嘴留在原位。 |

用户已认可 A 的方向；游戏里的腮帮由 [contact-safe/author.py](../../motions/variants/contact-safe/author.py) 做成光滑半椭球，先在灵梦、魔理沙上待认可（见该目录 README）。优先试 A。小尺寸下两腮更清楚，也能保留原身体的蒙皮。推广时，18 个非捕食种形态共用圆润身体，其中面部不足和灵胖要另对腮红。两种家油和两种豆形要另配尺寸。逐形态复查鬓发、发束、饰物和帽檐，捕食种不做噗咕。比拼沿用原有四档大小，让两腮跟随身体一起放大，局部鼓起幅度单独控制，避免高档把圆腮撑进头发。

在仓库根目录运行 `<py> standards/yukkuri-library/drafts/cheek-model/study.py`。试模写入工作树的 `.local/tmp/cheek-model/`，脚本调用 `scripts/preview.py video cheek-model --before-rev main --no-inbox` 生成正面和斜侧面同步对比，输出到共享的 `.local/previews/cheek-model/index.html`。
