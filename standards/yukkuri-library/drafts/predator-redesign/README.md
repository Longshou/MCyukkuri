# 捕食种代表形态重设计草稿（成体蕾米）

方向先行阶段（2 包之第 1 包）：仅在草稿区重做代表形态**成体蕾米莉亚**，不动 `subspecies/predator/assembled/`、不动运行资源（`src/main/resources/`），也不铺开到芙兰或幼体。待用户在“待你查看”页认可新造型后，由第 2 包统一切换制作源并铺开到芙兰、幼体与全部表情。

## 文件说明

- [recipe.json](recipe.json)：体型、贴体像素体素刘海与波波头、蓬松荷叶边软帽、贴背 3D 曲面蝙蝠翼、红宝石虹膜及原生 `14×12` 虎牙嘴部配方。
- [author_remilia_draft.py](author_remilia_draft.py)：生成草稿输出到本目录 `output/`（`remilia.bbmodel`、`animation-rig.json`、`remilia.json`、`textures/{neutral,open_smile,angry,biting}.png` 与几何自检清单 `manifest.json`）。
- [render_preview.py](render_preview.py)：在不修改运行资源的前提下调用 `scripts/preview.py`（`faces` + `video --before-rev origin/main`）生成旧版/新版同机位对照页并登记到“待你查看”。

## 重建与对照命令

```powershell
$env:PYTHONUTF8="1"
<py> standards/yukkuri-library/drafts/predator-redesign/author_remilia_draft.py
<py> standards/yukkuri-library/drafts/predator-redesign/render_preview.py --selfcheck
<py> standards/yukkuri-library/drafts/predator-redesign/render_preview.py --compare
```
