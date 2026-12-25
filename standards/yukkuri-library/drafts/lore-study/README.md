# 头饰考据草稿

本目录保留按 Wiki 与八景 U 考据制作的头饰草稿，叠在现行[细部造型](../../presentation/placement-fit/README.md#细部造型)的原版方块头发上，只做离线试build与姿态对比，不直接导出运行资源。

## 状态

- **帕秋莉软帽与侧发结**（`art-lore-round4.1`）：用户已通过，已并入正式造型模块 [`presentation/placement-fit/styles/patchouli.py`](../../presentation/placement-fit/styles/patchouli.py) 并导出脱落软帽与物品；本目录的 `bonnet` 保留供后续软帽草稿复用。
- **灵梦外展蝴蝶结**（`forms.py` `reimu`）：在不动头发与发筒的前提下，将背后红结改为从结心向外展开并带白褶边的两翼与宽尾带，尚未送审。
- **橙软帽、猫耳与深色白尖尾**（`forms.py` `chen`）：圆枕形绿帽、深色立体猫耳与白尖深色尾草稿；帽体最初按圆顶草稿裁剪，送审前须先贴合现行原版发顶四角（可改走 `bonnet`）。

## 离线构建与姿态核对

在工作树根目录运行，输出只写进 `.local/tmp/lore/`：

```powershell
<py> standards/yukkuri-library/drafts/lore-study/build.py --model reimu chen
node standards/yukkuri-library/drafts/lore-study/compare_poses.cjs . .local/tmp/lore reimu chen
```
