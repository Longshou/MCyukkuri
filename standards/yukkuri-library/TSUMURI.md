# 螺壳魔理沙标准模型

[可旋转预览](assembled/marisa_tsumuri/index.html) · [BBModel](assembled/marisa_tsumuri/marisa_tsumuri.bbmodel) · [几何 JSON](assembled/marisa_tsumuri/marisa_tsumuri.geo.json) · [动画 JSON](assembled/marisa_tsumuri/marisa_tsumuri.animation.json)

壳矮而圆胖，只有两圈：大的一圈像毛线帽一样套在头上，小的一圈叠在上后方，收成圆钝的尖；九根粗短的角，根部有棱纹，朝外散在两圈上。前沿压到额头，向两侧绕过辫子后面垂到脸颊，后面鼓出、垂近地面，油菊露在外面。壳身高出额头约 8.6，和露出的脸一样高；宽 19.5，算上角全高 18.0、宽 23.6（模型单位）。造型照 [M09](../../wiki/art-references/README.md#建模参考)，颜色沿用原来的浅绿。身体保持标准比例。新壳待用户确认，游戏里仍是旧壳。

壳由 `components/marisa-tsumuri/author.py` 制作：壳形、前沿、角的位置和颜色都在文件开头；它写出同目录的 `shell.json`（网格，直接用圆润身体的坐标），并把壳的像素画到每张表情图集的 y 128–199。`body-standard/build.py` 按配方的 `mesh_component` 用它换下冻结输入里的旧方块壳。改壳后依次运行：

```powershell
python standards/yukkuri-library/components/marisa-tsumuri/author.py
python standards/yukkuri-library/body-standard/build.py --character marisa_tsumuri
```

当前挂接以生成的合并骨架为准，来源指纹见[标准体型来源登记](provenance/standard-body.json)。

编辑入口为 `characters/marisa_tsumuri.json`，制作配方为 `body-standard/recipe.json`，组件与骨架位于该包。魔理沙当前采用[单辫造型](body-standard/features/marisa-single-braid/README.md)。512×512 图集保留原有壳材质与表情，并分配圆润身体肤色和后部标记区域。

麻姆麻姆、佩尼佩尼使用 `body-standard/anatomy.json` 与生成的合并组件、骨架，挂在同一前下方位置。默认缩回，按钮伸出后保持，切换时先缩回当前部位，再伸出另一部位。暂停动作时也可操作。两部位随身体进入壳内，控制接口与普通标准相同，见 [伸缩部件说明](ANATOMY.md)。

模型提供标准待机，以及静止、螺壳轻摆、缩入 / 探出三个形态片段；另外导出四个部件伸缩片段。缩入时身体先缩小压低，壳再往前扣下来，边沿落到地上，把脸、短侧发和辫子都罩在里面；身体随后提离地面。探出时先抬壳，身体再恢复。壳盖严后看不到身体，头发和辫子不需要另外转动。动作源为 `motions/variants/marisa-tsumuri/`，经 `body-standard/features/marisa-single-braid/sync_inputs.py` 写入冻结输入。其他普通种动作尚未作壳体适配，不列入此模型的动作菜单。

从仓库根目录运行 `python standards/yukkuri-library/build.py` 重建标准库。

本目录是后续编辑和复用源；游戏已选用螺壳模型快照，选用源、快照与运行 JSON 见[运行来源登记](../../art/runtime-sources.json)。标准库修改后须重新选用导出，才会更新游戏资源。
