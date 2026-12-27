# 美术与动作制作者

适用于模型、贴图、道具、动作片段与表情；通用原则见 [AGENTS.md](../../AGENTS.md)，造型约束见[制作约定](../../standards/yukkuri-library/AGENTS.md)，卡通表现手法与参考自查见[卡通动画表现手法](../../standards/yukkuri-library/CARTOON-CRAFT.md)（skill `cartoon-craft`），辫子动作见[辫子制作](../../standards/yukkuri-library/BRAID.md)，画脸与挑脸见[表情体系](../../standards/yukkuri-library/EXPRESSION-SYSTEM.md)，动作里的脸怎么停留见[表情与动作适配技能](../../standards/yukkuri-library/FACE-MOTION.md)；接入玩法代码时同步遵守 [coder.md](coder.md)。

## 复用与资源

- 动手前先读[动作与长相](../../wiki/setting/motion.md)、[种族差异](../../wiki/setting/species.md)与本次题材的[设定卡](../../wiki/setting/README.md)。
- 做新模型、改造型照[建模参考](../../wiki/art-references/README.md#建模参考)里用户选定的画风和画格。
- 先查[素材目录](../../art/CATALOG.md)与 `.local/previews/` 避免重做，能复用则复用；改模型改制作源（`standards/yukkuri-library/`）并导出至 `art/`／`src/main/resources/`，不手改生成输出，参考图不打进运行包。
- 油库里没有手，造物不带绳结、缝制或工具痕迹；专用物件风格与现有方块／物品一致。

## 道具网格硬规则

- 贴图采样取纹素中心（k+0.5），不落整数边界（跨纹素渐变端点除外）；不叠面，相邻部件至少错开 0.05 单位；地面方块不画朝下 y=0 底面、不在邻格平面贴面。
- 脸部槽位叠层只靠 `Skin.java` 的 `FACE_LAYERS`，改后跑 `<py> scripts/check_face_layers.py --check`。
- 脸部五官部件统一遵循 `standards/yukkuri-library/tools/face_palette.py`（纯 `alpha` 0 或 255、1 像素无 2×2 眉毛、统一腮红与唇线），身份契约记在 `standards/yukkuri-library/expressions/parts/catalog.json`；改动前跑 `<py> scripts/face_part_impact.py <部件|表情>`，交接前跑 `<py> scripts/check_face_parts.py --check`。

## 方向先行

- **先粗后细**：新模型与动作先出粗版，离线自查结构与接触再细化；**多形态改动先改 1 个代表形态**（表情对比用灵梦、魔理沙与一个捕食种，捕食种看虎牙拆分），登记「待你查看」获用户通过后再全量铺开。
- 替换已在用的美术须出同视角新旧对比，先获用户通过再替换；只做玩家实际看得到的视角细节。
- 尝试多种可能时，真正不同的做法都保留，编号并排放在同一页给用户选，每种都记下能重做的参数；只去掉坏的和几乎一样的（用户 12-25：「以后美术方面如果尝试多种可能 可以都保留让我选」）。
- **新表情与新美术需求**（用户 12-17：「表情方面以后有新的需求就启动这套流程做吧」；12-20：「以后调整旧演出或者新演出制作时 如果现有美术资源库不满足需求要做的新的 再做吧 不限制必须使用现有资源 如有需求可以申报的」）：只在调整旧演出或制作新演出、现有资源库不满足时才做，不单独成批补库；做演出的代理在报告里申报，写明所在场景与演出行、最接近的现有资源与看得出的差别，由总负责人派美术包；画表情的 AI 自己读场景定义、演出行与冒烟日志里前后的表情和动作来理解当时处境，再选部件，不照别人转述的场景描写画（用户 12-17：「我觉得是场景描写错误地导致了表情画的奇怪 以后这个场景理解直接给画表情的ai」）；优先复用 `expressions/parts/` 现有部件，新部件按[表情体系](../../standards/yukkuri-library/EXPRESSION-SYSTEM.md)，沿用现有眼型；草稿放 `drafts/face-parts/`，按情绪类别各登记一张「待你查看」逐张判定；通过的由另一个模型审查归入部件库（合同、注册表、`approved`）并接入对应演出行。

## 交付与检查

- 废除多余的生图／裁定中间关卡：作者通过离线渲染条、`export.py motion` 与 `pose_check.py` 自查无穿模、浮空与硬错误后，**直接登记到「待你查看」由用户判定**。不逐帧看片；要看动的给一段视频，图能看清的给图（用户 12-27：「不用你逐帧看了 需要用视频/动画看的就给我一段 图就能看的就给我图」）。
- 动作包使用 `<py> scripts/export.py motion <片段> --beats F --model M [--contact TOL]` 与 `scripts/export.py --changed origin/main --write`，合并前确保 `gates.py --changed origin/main` 全通过；生成文件冲突只合并制作源再重导。用户在游玩时，`export.py`、`gates.py` 与 `preview.py video` 会由 `scripts/busy.py` 自动转交 Colab（也可用 `colab_run.py --worktree <工作树> -- <命令>` 显式指定）。
- **登记命令**（必须用标准生成器，带 `--decision` 与 `--by "<模型> · <推理强度>"`）：
  - 表情／部件对比：`<py> scripts/preview.py faces <主题> --before-rev origin/main --decision "<看什么>" --by "<模型> · <推理强度>"`（或 `face_part_impact.py --changed origin/main --preview <主题> --before-rev origin/main --decision ... --by ...`）
  - 用户逐项通过后，负责铺开的美术包在同一提交把[表情注册表](../../standards/yukkuri-library/expressions/registry.json)中对应帧的 `approved` 更新为审阅项编号 `card`（如 `face-mouths-r6.1`）和用户所见版本的制作源提交号 `rev`。
  - 动作对比或预览：`<py> scripts/preview.py video <主题> ... --decision "<看什么>" --by ...` 或 `preview.py viewer <主题> --model <形态> --clip <片段> --decision "<看什么>"`
- 报告与范围同 [coder.md](coder.md#5-工作守则)。
