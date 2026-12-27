# 螺壳魔理沙标准模型

[可旋转预览](assembled/marisa_tsumuri/index.html) · [BBModel](assembled/marisa_tsumuri/marisa_tsumuri.bbmodel) · [几何 JSON](assembled/marisa_tsumuri/marisa_tsumuri.geo.json) · [动画 JSON](assembled/marisa_tsumuri/marisa_tsumuri.animation.json)

壳矮而圆胖，只有两圈：大的一圈像毛线帽一样套在头上，小的一圈叠在上后方，收成圆钝的尖；九根粗短的角，根部有棱纹，朝外散在两圈上。前沿压到额头，向两侧绕过辫子后面垂到脸颊，后面鼓出、垂近地面，油菊露在外面。壳身高出额头约 8.6，和露出的脸一样高；宽 19.5，算上角全高 18.0、宽 23.6（模型单位）。造型照 [M09](../../wiki/art-references/README.md#建模参考)，颜色沿用原来的浅绿。身体保持标准比例。用户 12-27 通过，已接入游戏。

壳由 `components/marisa-tsumuri/author.py` 制作：壳形、前沿、角的位置和颜色都在文件开头；它写出同目录的 `shell.json`（网格，直接用圆润身体的坐标），并把壳的像素画到每张表情图集的 y 128–199。`body-standard/build.py` 按配方的 `mesh_component` 用它换下冻结输入里的旧方块壳。改壳后依次运行：

```powershell
python standards/yukkuri-library/components/marisa-tsumuri/author.py
python standards/yukkuri-library/body-standard/build.py --character marisa_tsumuri
```

破损的壳由同目录的 `broken.py` 从完整的壳切出来：1 级磕掉小块、断一个角尖，2 级缺了几大块、裂纹散开，3 级只剩几处还连着。断口露出壳的厚度和里面的浅色层，不用帽子的布料破口。没有“拼回去”的样子，壳的生命值归零就碎掉消失（用户 12-28）。`scripts/export_accessories.py` 写出 `yukkuri_props/accessory_marisa_tsumuri_broken_<级>.json`，戴着和掉在地上都用它；级数取帽饰状态的破损位（`Headwear.visualLevel`，掉落物取 `HatDamage`）。

当前挂接以生成的合并骨架为准，来源指纹见[标准体型来源登记](provenance/standard-body.json)。

编辑入口为 `characters/marisa_tsumuri.json`，制作配方为 `body-standard/recipe.json`，组件与骨架位于该包。魔理沙当前采用[单辫造型](body-standard/features/marisa-single-braid/README.md)。512×512 图集保留原有壳材质与表情，并分配圆润身体肤色和后部标记区域。

麻姆麻姆、佩尼佩尼使用 `body-standard/anatomy.json` 与生成的合并组件、骨架，挂在同一前下方位置。默认缩回，按钮伸出后保持，切换时先缩回当前部位，再伸出另一部位。暂停动作时也可操作。两部位随身体进入壳内，控制接口与普通标准相同，见 [伸缩部件说明](ANATOMY.md)。

模型提供标准待机，以及静止、螺壳轻摆、缩入 / 探出三个形态片段；另外导出四个部件伸缩片段。缩入要快：0.3 秒内身体缩小压低，壳往前扣到地上，把脸、短侧发和辫子都罩在里面。探出要慢：壳先抬起一条缝露出眼睛（焦急等待的脸），整个身子左看右看（四处张望的两张脸），没事才抬壳站起（松口气的脸）。标记 `inside`、`out`、`rise` 由 `subspecies/ShellRetraction.java` 读取：扣住多久由游戏决定，画面停在 `inside`；正在缩时沿用受惊那张脸，从 `out` 起用片段自己的脸。动作源为 `motions/variants/marisa-tsumuri/`，经 `body-standard/features/marisa-single-braid/sync_inputs.py` 写入冻结输入。其他普通种动作尚未作壳体适配，不列入此模型的动作菜单。

从仓库根目录运行 `python standards/yukkuri-library/build.py` 重建标准库。

本目录是后续编辑和复用源；游戏已选用螺壳模型快照，选用源、快照与运行 JSON 见[运行来源登记](../../art/runtime-sources.json)。标准库修改后须重新选用导出，才会更新游戏资源。
