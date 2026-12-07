# 捕食种 2×2 树冠大巢（美术草案源）

本目录保存 `wp-pred-nest-family` 产出的 **2×2 树冠大巢与四阶段搭建模型**制作源（完工模型已由 `drafts/care-props/wild.py` 的 `predator_nest_large` 提升进素材管线，运行资源 `yukkuri_props/predator_nest.json` 由 `care-props` 导出；四阶段搭建模型仅作制作源）。

## 结构与风格

- 沿用现有捕食种枝巢（`standards/yukkuri-library/drafts/care-props/wild.py` `predator_nest`）的制作方式：全部贴图直接引用原版 Minecraft 方块／物品贴图（橡木原木、云杉原木、干草顶面〔无打包红绳〕、苔藓、灰化土、橡树／白桦枯绿树叶、白羽、枯萎灌木），不复制原版文件，不含绳结或工具痕迹。
- 坐标系对齐 `LargeNestBlock` 与 `CareRenderer`：16 单位 = 1 格，占地 2×2 格（`[-16, +16]`），原点位于四格公共角，地面 `y = 0`。
- 倒锥底厚枝碗：底部收窄至半径约 13.5–15.2 单位承托于树干分叉或叶冠上，五圈交错橡木／云杉枝条向上展宽至内径 32.5–35.3 单位（斜挑外枝收束在半径 ≤ 19.2 单位内，不刺穿邻格栖枝）；内部软垫平底高 `y = 3.0`（0.1875 格），圆垫半径 15.5 单位，可同时容纳双亲（0.80 格宽，收翅切向贴沿）与 2 只幼体（至 0.65× 跳枝子油）零穿模同睡，也可单独居中容纳足月孕母（1.17 格宽）无伤胎生。
- 严格增量四阶段：每阶段均为下一阶段的严格几何子集（零回退／零位移三角形），全部 5 份网格通过 `scripts/check_prop_meshes.py`（`uv_boundary=0, coplanar_overlap=0, boundary_plane=0`）。

## 建造阶段映射（共 12 根木棍）

| 模型文件 | 对应枝数 | 外观阶段 |
| --- | --- | --- |
| `assembled/frames/predator_nest_large_stage_1.mesh.json` | 1–3 根 | 交叉底枝（确立 2×2 枝叉承托） |
| `assembled/frames/predator_nest_large_stage_2.mesh.json` | 4–6 根 | 外围底圈与中空横撑 |
| `assembled/frames/predator_nest_large_stage_3.mesh.json` | 7–9 根 | 垒高枝壁与首批外伸枝条 |
| `assembled/frames/predator_nest_large_stage_4.mesh.json` | 10–11 根 | 接近完工高度与初铺底垫 |
| `assembled/predator_nest_large/predator_nest_large.mesh.json` | 第 12 根完工 | 完整 2×2 树冠大巢（含干草苔藓垫、枯叶、鲜绿装饰枝与白羽） |

## 命令

- 重建或校验导出：`<py> standards/yukkuri-library/drafts/pred-nest-family/build.py [--check]`
- 离线渲染实际比例预览页：`<py> standards/yukkuri-library/drafts/pred-nest-family/preview.py`（输出至主检出 `F:/yukkuri/.local/previews/pred-nest-family/`）
