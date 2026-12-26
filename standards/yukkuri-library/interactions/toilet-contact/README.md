# 排便动作

制作源为 `recipe.json`，选用快照为 `art/source/toilet-contact/recipe.json`。身体收缩、节拍与表情切换属于本项目演出。

独立输出 `yukkuri_presentation/toilet_contact.json`，格式 1，包含 24 种当前骨架的五段片段与 `stool` 参数；不重写基础模型或共享 `motion_corrections.json`。客户端在其他演出修订后通过现有 `applyRevision` 接入 `models[id]`。每种骨架的 `outlet` 只记油菊（臀后标记中心）`site_px` 与根骨枢轴 `pivot_px`；`stool` 记排泄物起点相对油菊的偏移、静止时的离体方向、全长与半径。`life/ToiletContact.stool` 用正在播放片段的根姿态把它们摆到当前姿势：客户端在 12..34 tick 把落地后同一个排泄物模型（`yukkuri_waste`，掉落物的地面大小）从油菊处逐渐挤出、立在这根排泄物中段的底点上，服务端 `ToiletContact.release` 在 34 tick 从同一点放出真实掉落物，交接时形状、大小、位置不变。

- `ground_toilet`、`toilet`、`toilet_accident`：40 tick 单次，两次明显挤压收缩后舒缓；失禁使用惊慌和含泪结尾。位置和真实排泄物由服务器决定。
- `boat_toilet`（水上，项目设计；用户 2026-11-05 反馈 7“撅起屁股朝帽外”）：46 tick，13 与 26 tick 两次用力，从坐姿（旋转 0、缩放 1，与 `hat_cradle` 起点相同）前扑到身体前端着地，俯仰 −33..−37°（仅此片段放宽 12° 预算，以不穿入帽体和自身为限；配方 `tilt_max`／`tilt_why` 导出为片段 `parameters`，姿态倾斜检查按它判定），向左侧滚 4.5..6° 让辫子一侧离开帽檐，两次用力时屁股左右各摆 2°，前后拉长并向后平移 1.2..1.5 模型单位，屁股抬到帽沿平面以上约 0.25 格、朝向水面；34 tick 排出，34..46 tick 坐回。舱内亲油与帽檐上面朝帽心的赤油共用。离线核对：船长在座位上各朝向下身体不比坐姿多入帽体 0.1 模型单位以上，辫子离帽体 ≥0.6 模型单位，持棍离帽体 ≥2.8 且不入水；0.18–0.38 体型的赤油在帽檐上不压入帽檐。
- `first_toilet_wait`：安静低伏等待，不播放受刺激反应。
- `first_toilet_stimulated`：10 tick 循环，惊讶、收缩、含泪；仅真实后侧接触时进入。

亲油舔孩子、孩子被舔时的样子和排完蹦开的一步不在这里，见 `motions/variants/lore/care_acts.py`（`family/CareAct`）：亲油舔到片段的 `done` 那一拍，孩子换成 `first_toilet_stimulated` 使劲，34 tick 后松快地蹦开。

每 tick 在已适配的实际几何上求最低点，修正根部垂直偏移以保持支撑；前后或左右位移只来自配方键的第 8、9 项（根部 x、z 平移，模型单位，缺省为 0）。复用已有五官几何与贴图；缺少细分类表情的形态按配方回退，哭泣状态保留优先级。

```powershell
python standards/yukkuri-library/interactions/toilet-contact/build.py
python standards/yukkuri-library/interactions/toilet-contact/build.py --check
```

## 照护形态边界与静态可达性

成年都能照护首便：圆身材前倾，嘴在高处的豆形弯下身子够到后侧（`pose/TrunkBow`，与喂食同一层，不为首便另做动作），站位按弯下后脸伸出的距离退开（`FamilyFeedingContact.overhang`）。

够不够得着由 `scripts/pose_check.py --model 亲代 --clip rear_lick_long --care 孩子:体型比:rear_licked_long:away --metric touch` 量，两只都按摆好的姿势算皮肤到皮肤的距离；不证明游戏中的碰撞、寻路与 AI。
