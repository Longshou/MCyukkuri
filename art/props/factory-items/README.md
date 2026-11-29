# 加工厂 §9 物品与道具（`factory-items`）

为改造后的油库里加工厂提供 §9 所需的 5 类物品、头戴点滴 3D 道具模型与地面诱饵碗方块资源。

## 生成与校验

```powershell
$py = "C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/python.exe"
$env:PYTHONUTF8 = "1"
& $py art/props/factory-items/build.py
& $py art/props/factory-items/build.py --check
& $py scripts/check_prop_meshes.py --check --model orange_juice_drip
```

- `build.py` 暴露 `export(check=False)` 供 `scripts/export_factory_art.py` 调用。
- `--check` 为只读校验，比对全部输出文件、16×16 贴图规范（无纯黑、无半透明）、方块网格无 `y=0` 底面与共面重叠，以及导出指纹清单 `manifest.json`。

## 包含内容

1. **`small_yukkuri_manju`（4 甜度等级）**：
   - `small_yukkuri_manju` / `_sweetened` / `_rich` / `_supreme`
   - 约 10×9 px 无毛静态幼体馒头配浅折纸托与安静闭眼 `- ◡ -` 表情；基础物品模型按 `mcyukkuri:sweetness_tier`（`0.25 / 0.5 / 0.75`）覆写对应甜度外观。
2. **`large_yukkuri_manju`（4 甜度等级）**：
   - `large_yukkuri_manju` / `_sweetened` / `_rich` / `_supreme`
   - 约 14×12 px 无毛静态子体馒头，随甜度呈现淡面团 → 烘烤金奶黄+腮红 → 焦糖蜜釉+奶油高光 → 鎏金蜜釉+`GOLD` 闪光点。
3. **`orange_juice_drip`（16×16 物品贴图 + 3D 头戴点滴模型）**：
   - 物品贴图：铁环悬吊倒置木塞橙汁玻璃瓶、琥珀色滴管与钢制针尖。
   - 3D 道具：`yukkuri_props/orange_juice_drip.json`（原点 `(0,0,0)` 为针尖入皮处，32×32 RGBA 4×4 纯色块图集，所有部件按 `>= 0.1` 像素阶梯错开，半透明玻璃与实心橙汁/铁架分部导出）。
4. **`anti_non_yukkuri_medicine`（16×16 药瓶贴图）**：
   - 沿用 `item-icons/draw.py` 的 `TALL` 药瓶轮廓：蓝钴玻璃（`SKY`）、黄铜瓶盖（`BRASS`）、白纸标签配平静青绿十字。
5. **`sweet_lure_box`（16×16 物品贴图 + 4 阶段方块与掉落表）**：
   - 方块状态 `bites=0..3` 对应满糖堆+4 颗糖果到碗底稀疏糖粒，木碗 `x=3..13, z=3..13, y=0..4`（无 `y=0` 朝下面，无共面重叠），破坏掉落 `minecraft:bowl`。
