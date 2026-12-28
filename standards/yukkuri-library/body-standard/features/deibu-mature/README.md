# 灵胖的脸

灵胖保留 1.5 倍圆润体型，脸是中年大妈：厚眼皮、窄眼缝、小虹膜、眼袋、眼角纹、脸颊纹，没有大块高光和粉腮红（用户 2026-12-28 通过，卡 `fat-reimu-face-r1`）。颜色在 `recipe.json`。

- `author.py`：原脸（平常的那张，用户认可），按既有 UV 画在选用图集上；几何、骨架和动作不变，`candidate.json` 记录指纹。重建：`python standards/yukkuri-library/body-standard/build.py --character reimu_deibu`（需先完整构建一次以生成 `.local/previews/body-standard/preview-data.json`）。
- `faces.py`：照这双眼睛的画法画的关键脸。原脸一个像素不动作为 `rest`；`<名>_b` 是同一张的第二拍（嚼、憋火、泪珠滑下、惊住、呼噜）。
- `faces.json`：每张脸用在什么时候（`moments`），以及游戏里每个表情取哪一张（`wears`）。新增标准脸时在这里补一行，漏了导出报错。

普通与多毛灵胖共用（`expressions/runtime.json` 的 `own_faces`）。活着的脸由 `scripts/export_ecology_expressions.py` 写出，遗体由 `drafts/remains/build.py` 用 `gone` 上死因的颜色；干皱脸不给灵胖画。嘴里含着东西遇到张口表情时取闭口吃脸（`mouth_full` → `eat_b`）。

画法：

- 皱纹跟着表情走：得意时脸颊往上堆、笑纹成弧，嚼东西时撑圆，发火时眉心竖起两道、脸颊纹拉长，哭时泪珠顺着脸颊纹滑下。
- 眼睛开合只在窄缝里变：最多比原脸多睁一两格，虹膜一直是两三格宽的小条；看见吃的和求饶才点一格亮。
- 刘海挡住眉毛，方向靠眼皮的高低、嘴和脸颊纹说；下唇那一道影子每张都在。

改完：`python scripts/export.py --family source:standards/yukkuri-library/drafts/remains/build.py --family source:standards/yukkuri-library/drafts/remains/export.py --family ecology-expressions --write`。
