# 项目脚本

## 常用命令速查

按任务类别速查最常用的脚本入口，完整参数、判定规则与写入边界见下方各节。

| 类别 | 常用命令 | 用途 | 详述章节 |
| --- | --- | --- | --- |
| 导出（Export） | `<py> scripts/export.py --changed [REV]` / `--family <家族>` / `--check --jobs 3` | 按改动或家族统一导出与全量只读检查，含分片登记与认可指纹 | [统一导出与登记入口](#统一导出与登记入口) |
| 导出（Export） | `<py> scripts/export.py --rebuild-motion` / `motion <片段> --beats beats.txt --model <形态>` | 重建动作族并做倾角门槛、节拍渲染条与姿态核对 | [统一导出与登记入口](#统一导出与登记入口) |
| 检查（Check） | `bash scripts/javac_check.sh [工作树]` / `<py> scripts/pkg.py land <名>` | 纯 javac 编译加单元测试，以及包合入全链路检查 | [静态检查与包生命周期](#静态检查与包生命周期) |
| 检查（Check） | `python scripts/check_doc_refs.py --check` / `check_architecture.py --check` / `check_prop_meshes.py --check` / `check_face_fit.py --check` | 死链、Java 架构守卫、道具网格闪烁与表情时间线只读检查 | [静态检查与包生命周期](#静态检查与包生命周期) · [架构建议检查](#架构建议检查) |
| 试玩场（Museum） | `<py> scripts/smoke_museum.py --worktree <工作树> <场景ID...>` / `--repeat N --compare` / `--layout` | 无头试玩场冒烟、命运检查、基线对比与初态布局校验 | [试玩场冒烟与基线](#试玩场冒烟与基线) · [追踪与冒烟观察](#追踪与冒烟观察) |
| 试玩场（Museum） | `<py> scripts/build_museum_full.py --install` / `check_museum_pack.py` / `playtest_list.py` / `feedback_intake.py` | 重建试玩世界、离线核对数据包、生成待试玩清单与反馈入档 | [试玩场生成与场景登记](#试玩场生成与场景登记) · [试玩清单与反馈入档](#试玩清单与反馈入档) |
| 截图（Capture） | `python scripts/capture_museum.py --worktree <工作树> <场景ID...>` / `capture_review.py` / `demo_record.py` | 隐藏客户端多视角截图、菜单截图、姿态取证、交互自动录像与 AI 可读性审图 | [隐藏客户端截图与审图](#隐藏客户端截图与审图) · [客户端卡顿录制](#客户端卡顿录制) |
| 预览（Preview） | `<py> scripts/preview.py strip` / `video` / `viewer` / `capture` / `moment` / `inbox` / `serve_review.py --port 8766` | 专项渲染条、对比录像、实时查看器、放映室与「待你查看」管理 | [预览与导出](#预览与导出) · [姿态检查与专项预览](#姿态检查与专项预览) |
| 参考库（Wiki） | `<py> scripts/wiki_reference_library.py` / `wiki_ehentai_reference.py` / `wiki_fandom.py` / `wiki_reference_topics.py` / `wiki_image_tags.py` | 漫画原图库、社区 Wiki 缓存、游戏参考交叉索引与全库图片打标 | [Wiki参考库与抓取工具](#wiki参考库与抓取工具) |

## 章节目录

- [统一导出与登记入口](#统一导出与登记入口)（统一导出、动作节拍门槛、分片登记、动作分级、标准库验证与人类世界村庄检查）
- [追踪与冒烟观察](#追踪与冒烟观察)（trace 日志、演出导出、姿态协议、时间线、`smoke_checks.py`、场景观察契约与校准资格）
- [静态检查与包生命周期](#静态检查与包生命周期)（架构检查、死链检查、道具网格与表情适配、`javac_check.sh`／`javac_serial.py`、`safe_edit.py` 与 `pkg.py`）
- [试玩场冒烟与基线](#试玩场冒烟与基线)（`smoke_museum.py`、名额与清理、`smoke_fate.py`、基线对照、`--layout`、[Colab 冒烟](#colab-冒烟)与[Colab 截图与录像](#colab-截图与录像)）
- [隐藏客户端截图与审图](#隐藏客户端截图与审图)（`capture_museum.py`、菜单与望远镜截图、`pose.jsonl` 取证、`capture_review.py` 与 [客户端卡顿录制](#客户端卡顿录制)）
- [架构建议检查](#架构建议检查)（词法检查范围、重构守卫与 `architecture_exceptions.json` 许可规则）
- [试玩清单与反馈入档](#试玩清单与反馈入档)（`playtest_list.py` 与 `feedback_intake.py`）
- [预览与导出](#预览与导出)（[姿态检查与专项预览](#姿态检查与专项预览)、[试玩场生成与场景登记](#试玩场生成与场景登记)、[各模块导出与校验脚本](#各模块导出与校验脚本) 与 [Wiki参考库与抓取工具](#wiki参考库与抓取工具)）

## 统一导出与登记入口

资源统一入口：`<py> scripts/export.py --family weather --family life` 按家族导出；`--changed [REV]` 读取从 REV（默认 HEAD）到工作区的 Git 差异（含暂存、未暂存、未跟踪文件），选择声明的源和下游导出器。`--list` 列出脚本、只读检查参数、依赖与边界；表在 `scripts/export.py`，执行按依赖排序，导出器仍留原目录。已选制作器先于其运行导出；单独导出家族不会自动重做已选模型制作源。来源清单中显式登记的 `inputs` 也参与改动选择；旧七模型入口 `runtime-models` 只允许显式指定。无选择时只接受 `--check`，避免误跑全部历史制作器。每项只打印一行耗时／结果，详细输出在 `.local/reports/export/<报告名>-logs/`，汇总在 `results.json`（`--report` 可改位置）；失败返回非零，独立检查继续，无检查的脚本明确标 `NO CHECK`，不会执行写入。`subspecies` 的检查只覆盖贴图；尚未合入的导出器标 `MISSING`，不略过。表新增项应同时登记制作源路径与依赖。音频检查使用主检出 `.local/python-audio/` 的现有依赖；对白的本地八景原文也从主检出读取，运行导出仍写当前工作树。

动作源合并后用 `export.py --rebuild-motion` 重建完整动作、天气接触轮廓和生活片段。家族在 lore `recipe.json` 的 `export_families` 登记片段及必要派生输出，不再新增命令行开关。`export.py motion call_child wake --beats beats.txt --model reimu` 导出所属家族（捕食种 `predator_*` 片段先运行捕食种制作源再运行 `predator-assets`；读取运行模型的下游导出器不随之重做，须另行导出），检查导出后的身体硬错误，调用 `preview.py strip` 输出节拍渲染条，再通过 `pose_check.py --serve` 把同一组任意秒时刻逐帧送检，输出在 `.local/reports/export/motion/<片段>/<模型>/`。`--check` 不重导出，对当前资源执行同样门槛（仍检查家族同步情况并输出预览与报告）。`--model reimu marisa`（逗号写法 `--model reimu,marisa` 等同）可一次检查多个形态，家族只导出一次，各形态的预览与指标分别保存；单个形态的姿态证据错误会显示具体原因并继续其余形态，整批仍返回非零。

身体门槛按骨骼层级合成 `root` 与 `body_motion` 的整体倾角（整身的俯仰与横滚可能写在其中任一骨骼上）：按游戏相同的 ZYX 合成后，身体上轴与世界上轴的夹角就是俯仰与横滚的合成量，默认上限为[制作约定](../standards/yukkuri-library/AGENTS.md)的 12°，只有片段 `parameters.tilt_max`（必须带一行 `tilt_why`）可另行声明，声明写在片段的创作源处并随导出进入运行数据；未声明的片段仍按 12° 判定。不能直接把轨道里的俯仰、横滚通道相加：偏航较大时这两个通道不是实际俯仰与横滚。导出轨道按线性 Euler 插值，检查全部关键帧并在每个键间再采样，包含循环片段末端，不依赖节拍是否碰巧采到峰值。魔理沙的 `braid_*` 片段另复用 `braid_keys.py` 的连续性检查，检查全部导出辫节旋转键；其他模型或缺辫骨时明确打印 `SKIPPED`。每个失败打印片段、模型、时刻与指标并返回非零，其他片段继续检查。默认节拍指标为 `tilt`，该姿态报告使用共享检查器的判定带，与身体倾角门槛分别输出。`--metrics pass,gap,held --context evidence.json` 将调用者要求的接触指标 `fail` 接入门槛，保留其原阈值，`suspect` 仍只报告；无 `--context` 时这些指标明确跳过，不虚构接触证据。`wet` 需要 `--water` 或 `--context`，否则跳过；其有效判定只报告。已提供但无效的证据或未知输入非零退出。接触指标只检查指定节拍；时序检查直接用 G2 的 `--frames`，不把稀疏节拍伪装成连续采样。不检查玩法交接或游戏中的混合姿态。节拍格式沿用下文预览命令。

登记源拆为 `art/registry/runtime/<登记键>.json`（模型再拆为 `runtime/models/<模型>.json`）、`art/registry/catalog/<类别>/category.json` 与 `families/<家族>.json`。现有 `art/runtime-sources.json`、`art/catalog.json` 是生成的兼容汇总；原有读取方不变。登记文件中的 `_order` 只保留原分类优先顺序，不进入汇总，新项按 ID 稳定排序。独立包只改各自登记源，删除分片即删除登记，合并后 `export.py --registries` 重建汇总，`--registries --check` 只读比较。统一入口在每个旧导出器运行前先从分片重建汇总，运行后仅接收该导出器实际产生的登记变化，再重建汇总；动作节拍入口遵守同一规则。旧导出器须经统一入口运行。`--import-registries` 只供尚无分片的仓库一次性迁移，已有分片时拒绝导入，不能用汇总恢复已删除的登记。

“保存 xx”使用 `export.py --register entry.json`，一条命令登记素材与认可文件的 SHA-256，不改其他包的文件，也不立即改兼容汇总；后续导出／合并重建汇总。加 `--dry-run` 只校验并打印目标文件与认可指纹，不写入；可用于假设性登记演练。实际写入时，`approval` 仅在用户已认可时提供。输入示例（路径相对仓库根）：

```json
{"runtime":{"example":{"source":"standards/yukkuri-library/motions/variants/lore/recipe.json"}},"catalog":[{"category":"motions","family":{"id":"example","prefixes":["art/source/example/"]}}],"approval":{"id":"example","decision":"用户认可的具体内容","files":["standards/yukkuri-library/motions/variants/lore/recipe.json"]}}
```

认可登记写 `standards/yukkuri-library/provenance/selections/<ID>.json`；输入全数校验后才落盘，JSON 写入用同目录临时文件原子替换。工具自查：`<py> scripts/test_export.py`（含真实双分支登记合并、失败传播、只读边界和指纹反例）。

动作三级目录以 `standards/yukkuri-library/motions/tiers.json` 为唯一归属，字段与读法见[动作库分级目录](../standards/yukkuri-library/motions/README.md)。`<py> standards/yukkuri-library/motions/check_tiers.py --check` 只读核对全部动作源与 `YukkuriAction` 覆盖、组合与近似引用、Java／moments 双向调用覆盖、Wiki 来源 ID 和缺口闭合，不导出或运行游戏。

`library-validation` 在全量导出检查中只读验证标准库；圆润角色按各自 `export` 路径检查连续网格、组件导出一致性、骨骼、解剖动作和逐像素图集，旧方块角色仍按共享组件与 UV 绑定检查。`<py> scripts/test_library_validation.py` 注入非有限顶点、错误动作轨道和同尺寸错误贴图作为反例。单独运行 `standards/yukkuri-library/validate.py` 时报告写 `.local/reports/library-validation/`，加 `--check` 只打印结果。

全量只读检查可加 `--jobs 3` 并发执行独立检查，报告仍按声明顺序排列，任一失败仍返回非零；默认顺序执行。并发仅供 `--check`，写入导出保持依赖顺序执行。

`export.py --family human-world` 导出后检查村庄模板；加 `--check` 直接检查现有 NBT 和拼图池。输出记录在该家族的导出日志，包含五类村庄的平地街链长度、街口深度及合成坡面结果。楼间接缝、拼图池引用和已分群系模板的材质与地基是门槛；在 `POOL_ENTRIES` 标明 `new=True` 的模板另须通过照明、步行、风口、垃圾桶与原版床位数检查，且除 `pet_shop`、`yukkuri_shop`、`oni_shop` 保留的店内陈设外不得含原版工作站；旧模板的差异以 `RESTYLE` 输出。镇内地块按仅中心点 8/5 的判定计算合成坡面，边缘埋入量只记录在摘要而不判失败。离线结果使用方块状态和有限的几何近似，原版房屋与床位的种子统计留给游戏生成。

村庄作者模块置于 `art/structures/human-world/author_*.py`，声明设计中的 `POOL_ENTRIES`；每个声明的群系各返回一个名为 `village/<style>/<piece>` 的建筑，新模块的无参 `build()` 返回可迭代的建筑，统一入口写出 NBT 并登记来源；现有街面作者沿用原导出入口。各导出模板所在群系的材质以 `palette.py` 的 `allowed_blocks(style)` 为准，返回带命名空间的方块 ID；已导出模板的群系必须全部提供。纸片会标记相连的低矮风口；可另用 `minecraft:marker` 的 `mcy_wind_gap`、`mcy_carton_spot`、`mcy_awning` 和 `mcy_counter_stand` 标签声明检查位置。单独自查可运行 `<py> art/structures/human-world/check_town.py --self-test`，逐项打印有意破坏的反例。

lore 通用宠物联系表 `pet_motions_preview.py` 已由 `preview.py strip <主题> --model <模型> --clip <片段> --times <秒列表>` 接替；出生兼容入口 `birth_performance_preview.py` 移除，专用剖面直接用 `mamu_birth_preview.py`。保留的专门组合：`aquatic_family_preview.py`／`first_voyage_preview.py`（船上乘员与投喂交接）、`aquatic_paddle_preview.py`／`aquatic_strokes_preview.py`（船体、水线、岸边与辫节弯曲带）、`carry_hold_preview.py`（口中放幼、双尾承托、持物，侧面轮廓导出亦复用其蒙皮）、`birth_catching_preview.py`／`mamu_birth_preview.py`（出生出口剖切与接幼）、`weather_preview.py`（按真实侧面轮廓排列双体；雷雨与晒太阳的单体渲染已委托统一 strip）。这些依赖的 lore `preview.py` 是场景蒙皮辅助库，不是命令入口；`page.py` 的完整设定动作目录也保留。`aquatic_preview.py` 的旧帽船与木棍组合由上述水上专门预览覆盖。

## 追踪与冒烟观察

试玩场默认使用 `/yukkuri status trace light`；`off` 关闭，`dense` 每 tick 输出完整状态及耗时。结构化 `[trace]` 行写入服务端原日志，`st` 中缺失的键表示不变，`null` 表示未知。light 每 tick 观察依附关系、持物、动作身份和危险状态，位置、速度、帽船坐标系及其他连续读数每 40 tick 比较一次，仅写变化；异常跳变保留前后两帧。详细状态表的 `ch` 在 light 每 200 tick 观察一次（dense 为 20 tick），不保留其间的短暂诊断变化，也不重复输出同一次状态变化的文本和 `ev`；普通玩法事件照常记录。场景窗口重置后首帧完整，未加载区块的窒息几何记为未知，不为录制加载区块。

演出数据由 `export_moments.py [--check]` 导出并检查片段、表情、符号引用、家族与语义 ID 行及事实词表，同时导出 `holds.json` 与身体状态覆盖表 `state_overrides.json`。`test_moments.py` 检查错误引用和非法时间。`preview.py moment <ID> [--model NAME] [--paper-cover]` 生成实时[放映室](../preview/README.md)条目链接，`excited_leak` 打开受惊漏尿。`preview.py kit` 收录演出与动作的实时链接及头顶符号目录。`preview.py face-catalog`（`face_catalog_data.py`／`face_catalog_audit.py`／`build_face_catalog.py`）从登记表、预设、演出行、片段自带脸与 Java 文本扫描只读生成“表情与固定演出梳理”页（`.local/previews/face-catalog/`）：按情绪族列全部表情（缩略图、情绪、双帧、各形态可选、用在哪）、列每一行演出的动作／tempo／时长／脸时间线／符号粒子声音与映射并可在页内用放映室播放，以及可筛选的“不一致”清单（Java 写死的脸、时长、动作与配置不符之处，只列不修）；无预设的脸用运行贴图实绘并缓存，`--refresh-renders` 重绘。格式见[演出数据](../standards/yukkuri-library/presentation/README.md)。

姿态 JSON 协议的 `leak` 操作接收 `stage`、`selfControl`、`stimulus`、`seed`、`pressure` 和 `bodyWidth`，返回概率、抽签和命中后的时间点、表情及水流透明度。`floorEffect` 接收 `reason`、`amount`、`sourceId`、`tick`、`scale`、`position` 和 `direction`，返回平地上的贴花、逐 tick 透明度和馅料轨迹。坐标以方块为单位，`position` 和 `direction` 为含 `x/y/z` 的对象。`render` 请求可用 `leakStream: true` 取水流网格，`outlet: [x,y,z]` 取当前姿态下的出口坐标，单位均为模型像素。加入 `vertexFormat: "float32le"` 并使用 JSON 响应时，三角形顶点流以 Base64 返回。

`render` 可附带 `emote` 对象，传入逻辑表情 `face`、是否冒汗 `sweat`、演出已过秒数 `elapsed`、时长 `duration`、当前片段已过秒数 `stepSeconds` 和片段指定的符号 `symbol`。返回的 `emote` 是游戏选中的符号 ID，空串表示隐藏。使用 HTTP 二进制顶点响应时，符号 ID 经 URL 编码放在 `X-Pose-Emote` 响应头。
`<py> scripts/timeline.py <日志或 .log.gz> [pose.jsonl ...] --output <目录>` 合并结构化 `[trace]` 记录，按运行、维度、场景窗口与个体输出 JSONL、世界流和 `index.json`；重复拷贝去重，同名场景再次开启分开登记，窗口开始标记之前的种子与清场行归入该窗口，缺号、冲突与坏记录写进索引。`<py> scripts/smoke_checks.py <日志...> [--scene ID] [--dense] [--seed N] [--evidence H|C|F|R] [--rerun 命令] [--output checks.json]` 独立报告 FATE、LOOP、PROGRESS、JUMP、LEDGER、ORPHAN、END、LAG、SPAWN、VANTAGE，附种子、证据等级、重跑命令和异常前后 100 tick 的记录；`--dense` 仅用于逐 tick 全量记录，启用个体无离场记录却消失的检查。缺数据记 `no-evidence`，报告退出码不因异常改变；既有命运门槛及 `allow_fate` 仍由兼容入口 `smoke_fate.py` 执行。`<py> scripts/fixtures/timeline/test_timeline.py` 运行十项检查各自的故障、干净与缺数据样例，以及移动、库存、日志边界与命运门槛对照；这些离线样例不替代真实日志校准。冒烟每场与截图每个视角显式设为 dense，按场景观察点在第 1、20 tick 与后续每 20 tick 读取几何；原始窗口逐行复制，轮询使用增量游标，既有断言只读非 trace 文本。冒烟可传 --seed N 作会话种子（默认生成）；每轮由会话种子与轮次散列出该轮种子，在场景开始前用 `/yukkuri status seed <n>` 交给服务器，覆盖此后构造／首次加入世界的个体随机数、模组世界随机、模组身份与出生 UUID、台词和考试随机；未设种子时世界级抽样使用原版世界随机源。原版自身的随机、设种子前已生成的世界、tick 与世界生成执行顺序仍不受控，不能完整重放；每场的 checks.json、timelines/index.json 记录该轮种子、重跑命令与 tick 耗时；加 `--jfr` 时另有 jfr.json 与 JFR 文件记录录制器耗时及服务端热点方法（JFR 按场景开启、结束并保留原文件，热点只取一层栈；checks.json 只含本场窗口，上一场窗口的收尾记录在该场自己的结果里）。`<py> scripts/replay_compare.py <左冒烟结果.json或日志> <右冒烟结果.json或日志>` 对比去掉 tick、坐标、原版实体数字 ID（`#N`）与耗时诊断（`elapsedMs=`）后的有序 INFO 玩法行，报告相同前缀长度、首处分歧；结果 JSON 还校验场景顺序与种子一致，并比较场景通过／失败结果。UUID 和业务数值仍参与比较，空日志不能证明可回放。反馈入档自动输出 observations/ 下的时间线、各 trace 窗口的检查结果和摘要；无记录或无场景 END 声明时明确记 no-evidence。

场景观察契约经由门面 `museum_scenarios.py`（实际场景定义拆在 `scripts/museum_scenarios_parts/`）统一暴露：`smoke.end` 的 `final` 保存 `(主体, 谓词)`，按整窗末尾 100 tick 至少 80% 且最后时刻成立判定；`paths`（同 `smoke.milestones`）是互不强加顺序的路径，每条 `steps` 保存有序的 `(事件发出者, seen:类别:正则)`，`each` 要求选中的每个个体走完整条链。正则命名捕获绑定身份，后续 `$变量` 必须匹配同一身份；`$标签名` 引用唯一场景个体，`$subject` 引用 each 当前个体；顺序使用 tick 和记录顺序，支持同 tick 事件。`post` 在链尾事件后的一个物理 tick 检查真实完成状态，允许随后恢复日常行为；`forbid` 禁止窗口内的指定事件。主体支持标签、`actors`、`world`、`child_of:标签`、`newborn_of:标签`（仅本窗 life/birth）、`caught_child_of:标签`（仅本窗实际落入帽内的子油）、`hat_of:标签`。谓词支持状态字段、`carry_empty=true`、`near.主体<=距离`、`aboard.帽主=true`（含帽主承托）、`home_of.主体=true`（相同 homeStand 坐标）、`nest_of.亲油=true`（该亲油对同一孩子真实放下日志的窝内占用，且孩子已解除承托）；homeStand 相等不能代替窝内几何。状态字段 `nest` 是个体对自己窝的实际占用；`carry_home` 的 `autonomous_home` 路径允许无拾取记录且执行过 STAY_HOME 的幼体自行回窝，每只初始幼体须至少一次实际到达受支撑的窝内（搬运者在放下后的物理 tick 核对，自行回窝者在 STAY_HOME 开始后核对），此后允许正常离窝；曾被放到 OUTSIDE 的个体不能借自行走回通过；`carried_min` 要求至少两只不同初始幼体走完整搬运链。未标记聚落成员的事件只从同维度、同窗口、`bounds` 场景范围内的原始 GameplayLog 补读，不补造状态。旧式 END 列表仍供已有调用方使用。`capture.views` 各视角的 `criteria` 保存画面要求。`<py> scripts/fixtures/timeline/test_end.py` 验证顺序、错配、离场、世界事件、初生范围和完成后继续活动；`<py> scripts/fixtures/timeline/replay_end.py 日志目录 --output 目录` 对真实日志和移除阶段事件的故障输入逐场报告 END。检查只报告，不代替用户试玩。

`<py> scripts/fixtures/timeline/test_calibration.py` 用已标注日志的最小复现验证正常行为、故意破坏和缺失证据；`<py> -m unittest discover -s scripts/fixtures/timeline -p 'test_*.py'` 运行全部离线检查。样例不代替真实日志校准，观察检查中 ORPHAN 与 SPAWN 已按校准升为冒烟门槛（见下）。PRESENTATION 按个体统计连续逐 tick 样本中动作或表情短暂切换又返回的次数（中段 1–2 tick，前后各至少 3 tick），只报告。

校准资格：FATE、ORPHAN、LAG、SPAWN、VANTAGE 在主线 `0c830e89b` 的 31 场景各 20 次同输入重放中无已标注误报，并保留故障样例；此资格限于各检查已声明的观察范围。其中 ORPHAN、SPAWN 的 `fail` 判为场景问题：冒烟逐条打印 `FAIL <场景>: <检查> <详情> (actor=… t=…)`，该场记为未通过，失败原因以检查名为键进入 `--repeat` 的失败原因表与 `--compare`；`suspect` 与 `no-evidence` 不参与判定，没有按场景的豁免。门槛集合只有 `smoke_museum.py` 读报告处的 `GATING_CHECKS` 一处。其余检查仍只报告：FATE 已由 `smoke_fate.py` 入门槛，同一死亡不重复计一次；LAG 测的是带观测负载的本机运行（主线 29 次真实告警来自并发的其他服务器），不是改动的性质；VANTAGE 只报固定观察点的近似取景，属场景设计问题。LOOP、PROGRESS 的重复动作与停走仍需区分实际等待、接触和受推；JUMP 的入抱、离抱缺少客户端连续目标轨迹；LEDGER 的旧同步携带物只显示优先项，不能证明库存守恒；END 的路径与瞬时后置条件仍有未解决项。这五项尚未取得门槛资格，不以缺证据或未解决项当作零误报。`test_catalog.py` 为 28 条服务端历史问题提供故障、正常和缺数据样例，并用 SPAWN／VANTAGE 几何样例覆盖摆放行；注入样例不能替代缺失的历史日志或旧版通过率。

PROGRESS 只统计实际停住后的重新移动；持续移动中跨过 0.01 格/tick 不算停止。原地转向只统计超过 1° 的反向，范围按实际体型缩放，半格停滞界限不变。实际阶段、持物、恢复、接触和有期限的等待进度结束对应统计窗口；计数停住、到期、失败或重置仍检查。共享等待计时不能掩盖同一个体正在执行的其他动作。幼体静止时跟随照护者真实方位转头不算独立摆动，但位移与停滞仍检查。LOOP 不把诊断快照、候选过滤、实际前进或已完成的不同交接累计成同一次失败；400 次真实拒绝界限不变。

JUMP 以真实位移、前后 tick 速度、跨步能力和承载者身体朝向检查残差；碰撞前 travel、帽内已执行的局部飞行增量及同个体同 tick 的明确初态放置只解释对应输入。实际碰撞且速度归零的轴允许位移在零到输入速度之间截短；额外或反向位移仍按 0.25／1 格分界报告。LEDGER 分别记录实际持有者，离开观察范围只扣除该持有者的库存，死亡后的展示缓存不重复计入物资；交接解释限定前后 2 tick，明确物品 ID 必须匹配，自然过期须有实际 age/lifespan。嘴部记录从各组件读取真实持物，并带 `hold.mouthAuthority=components`；缺此读数的旧日志库存总量记 no-evidence，仍检查已观察到的嘴部重复占用和实体出入。`test_inventory_authority.py` 验证采叶遮住草的旧显示、真实丢草、捕食者取用残骸的嘴部增量和缺权威读数。双方记录确认的亲油乘员由实时抱持动作定位，缺少动画目标轨迹时 JUMP 记 no-evidence；亲油自身、入抱与离抱仍检查。无采样个体的掉落／拾取日志须明确指向已采样物品 UUID。报告附实际持有者和物品增减量；事件解释不等于逐笔数量配平。乘坐无追踪的原版载具（矿车）的个体，JUMP 用 `st.vp`（载具位置）扣除同一 tick 载具自身的位移，座位上的偏移仍检查，载具单 tick 位移超过原版轨道限速 1.2 格时不扣除；`body meal handed off`、`hunt meal handed off` 与捕食者取用世界残骸（`remains feeding via=… accepted=true`、`remains feeding carried;`）只解释 `body_food:*` 的嘴部增量。PROGRESS 把正在执行的有界情绪进程（`CourseGoal` 运行、`mood.feeling` 的 elapsed 在同一总长内增长）当作推进，与静止等待回执同级；两次采样之间进程冻结、结束或重启（循环重触发）都不算。LAG 把窗口内第一次 `[scenario] hold off`（脚手架解除开场定格）所在的那一 tick 记为 harness warm-up（pass，冷启动的首次 AI 评估），其前后的慢 tick、场景自己后来的解除定格与停顿仍按原档位。

SPAWN 保留 0.0625 格地面支撑容差、碰撞与初始卡墙检查。悬挂实体按原版附着条件判定支撑，两个开场样本都须挂稳且无碰撞。初始化内落稳的普通个体（首个样本尚无支撑、+20 tick 已真实支撑）不算坏起点，两个样本都无支撑或任一时刻穿模仍失败；开场拒绝后在原有 40 tick 内确实开始行动的不算阻塞，缺后续样本记 no-evidence。VANTAGE 在近似主体高度低于画面 3.5%、可见射线少于 5/9 或中心出画时提示；射线依据最近碰撞体，不能证明每个演员、接触点和演出细节可读，仍需画面审查。

## 静态检查与包生命周期

`python scripts/check_architecture.py --check` 是 Python 3.10+ 标准库的只读架构建议工具；默认不带 `--check` 也只读。它只扫描本仓库 `src/main/java/**/*.java`，不扫描 `.worktrees`、`.local`、资源或文档，不调用 Git、Java、Gradle、游戏、网络，也不修改文件。不接入 CI、pre-commit 或合并门槛，不替代远端编译或用户试玩。

`python scripts/check_doc_refs.py --check [文件...]` 是 Python 3.10+ 标准库的只读死链检查：核对 `docs/`、`AGENTS.md`、`scripts/README.md`、`art/CATALOG.md` 与 `wiki/` 中由 Git 跟踪的 Markdown 相对链接及其标题锚点（含中文标题与显式 `<a id>`），反引号里的 Java 类、成员与包路径、仓库路径，`FEATURES`／`TODO` 的场景编号，以及 `playtest_watch.json` 的看点键（场景 ID 或当前待办条目名）；Java 名按文件名或 `src/main/java`、`src/test/java` 中的出现判定，只查单独的类名、类名加成员和包路径加类名三种写法。它只读 `git ls-files` 列出的文件，跳过生成的参考库页面。问题逐条按 `文件:行:` 输出；`--check` 有发现即非零，给出文件时只查这些文件，`--all` 查全部。不查外链与 HTML 链接，散文里的场景 ID 与动作、台词 ID 不作区分，因此场景只按编号核对。`pkg.py land` 在包改动文档或场景登记时用它挡住死链。

`<py> scripts/check_prop_meshes.py --check [--all | --changed [REV] | --model ID ...]` 是道具烘焙网格（`src/main/resources/assets/mcyukkuri/yukkuri_props/*.json`）的只读闪烁与重面检查：逐个检查（1）最近邻采样下 UV 收缩并落在相邻纹素颜色或透明不同的整数纹素边界；（2）同向或反向共面且面积重叠的三角面；（3）放置方块落在地面 `y=0` 或外轮廓邻格平面上的面。历史基线保存在 `scripts/prop_mesh_allow.json`，数量只降不升，新模型或未豁免项超标即非零退出；`export.py`（`prop-mesh-lint`）与 `pkg.py land`（改动道具或模型时）自动调用。反例自测：`<py> scripts/test_prop_mesh_lint.py`。

`<py> scripts/check_face_fit.py --check [--all | --changed REV]` 是片段与演出行表情时间线的只读检查（规则见[表情与动作适配技能](../standards/yukkuri-library/FACE-MOTION.md)）：读 lore `recipe.json` 片段 `faces`、`toilet-contact` 配方、`presentation/moments.json` 步的 `faces` 与 `presentation/expressions.json`，用表情预设的眼部贴图墨迹与几何偏移算眼位，报 `short-span`（一张脸停留不足 0.5 秒）、`switch-rate`（每秒切换超过 1.5 次）、`eye-jump`（相邻两脸眼位位移超过 0.45 模型单位且无闭眼脸过渡）、`eye-size`（眼高变化超过 0.9 且无闭眼脸过渡）；`--changed REV` 只查脸时间线相对 REV 有变的条目，`--list` 列出全部发现（最差在前），`--transitions ID…` 打印某片段或演出行每段停留与相邻脸指标；`--calming` 只查运行时脸（`FaceMood.calming` 与 `mind/CourseFaces` 的相邻脸对，同一眼位规则、无基线，`--check` 一并查）。既有违规的数量保存在 `scripts/face_fit_allow.json`，只降不升（`--write-baseline` 收紧），新做或修改的时间线须为零；`export.py`（`face-fit` 行与 `motion` 命令）与 `pkg.py land`（脸或动作源改动时）自动调用。反例自测：`<py> scripts/test_face_fit.py`。

`<py> scripts/check_face_layers.py --check [--model ID ...]` 是表情贴图与脸部卡片的只读重叠闪烁检查：十个脸部槽位（眼、眉、嘴、腮红、泪、嘴部效果）烘焙在同一曲面上，渲染时按 `Skin.java` 的 `FACE_LAYERS` 每层再抬 `FACE_LAYER_STEP`（家油模型不加 `FACE_CARD_LIFT`，只加层）；检查按运行模型、表情补丁与 `face_library.json` 还原静止姿态的卡片，逐张表情贴图采样墨迹（透明度不低于 0.1），两个槽位在同一点都有墨迹时，同层或无层报 `same-layer`，上层未比下层靠前 0.02 单位报 `too-close`（重叠面积小于 0.01 视为边缘采样噪声）。`--list` 列出全部发现（面积大的在前）；基线 `scripts/face_layer_allow.json` 只降不升（`--write-baseline` 拒绝新增条目）。`export.py`（`face-layer-lint`）与 `pkg.py land`（改动运行模型、表情贴图、`face_library.json` 或 `Skin.java` 时）自动调用。反例自测：`<py> scripts/test_face_layers.py`（不分层时必须报出 `impact_teary` 的眼泪重叠）。

`<py> scripts/check_presentation.py --check [--report]` 是演出原子的只读数据检查（原子与装配规则见[演出数据](../standards/yukkuri-library/presentation/README.md#原子与装配)）：注册表每张脸（B 帧除外）有 `family` 与 `rung`、`situation` 可选且都在注册表词表内，`rung` 与 `FaceMood.VALENCE`、族与 `FaceMood` 的情绪一致（Java 改读注册表前两边必须相等），没有眼、眉、嘴、泪完全相同的脸；`holds.json` 三档上升且不重叠；lore 配方每个片段的 `requires` 解析到已知组、`base` 存在且无环、每个形态恰有标签允许的片段；语义 ID 的选择器可达——每个 ID 都由一个字面量的 `Performances.play` 请求、每个请求都有数据、每个 ID 以无 `when` 的末行收尾；`presentation/coverage.json` 的三级覆盖——完整形态必须能播放自己能请求的每个演出行，家油与缩减体型只计共享基础动作、回退行只报告不算缺口，水生专属动作只查水生形态；身体状态覆盖表 `presentation/state_overrides.json`——每个状态脸与片段回退脸是注册表内、所处覆盖级别形态可选的表情，状态片段在能处于该状态的形态上存在，优先级在文件内严格上升；`--report` 打印各级数字。尚未检查：改读注册表的平静回落梯子。同包 `check_architecture.py --only presentation-literal`（词法扫描，`presentation_literal.py`）按文件计数共享层以外写进反应调用的字面量脸、整数 tick 或常量、`Tier.X`，面孔提供者返回的字面量脸，以及带数字的 `YukkuriAction` 常量；新代码须为零。两者的基线在 `scripts/presentation_unified_allow.json`（Java 按文件计数、数据侧列出仍相同的脸与缺基础动作的预设），只减不增（各自的 `--write-baseline` 拒绝增加）。`export.py`（`presentation-data`、`presentation-literal` 两行）与 `pkg.py land`（演出数据或 Java 改动时）自动调用。反例自测：`<py> scripts/test_presentation.py`。

`bash scripts/javac_check.sh [工作树] [--full] [最大行数]` 用本机 JDK 直接 javac 编译主源码（不带参数时检查脚本所在的检出，在工作树里运行就检查该工作树），并运行脚本所列各包的纯 Java 单元测试；不经 Gradle、不启动游戏。默认增量：按 `.local/javac-cache/<工作树>/` 的类缓存，只编译相对上次成功编译内容有变的源文件，以及提到这些类名的文件；源文件被删除时先删它的类文件，增量编译失败后全量重编一次，所以陈旧缓存不会报假错。`--full` 全量编译，`pkg.py land` 与它的 dry run 始终全量。依赖 `.local/tools/` 下的 JDK 与 JUnit 控制台 jar，以及主检出里已有的 `build/moddev`、`.local/gradle-home` 依赖 jar。只作提交前自查，不替代 CI，也不算试玩验收。

`<py> scripts/javac_serial.py <工作树> [--full] [最大行数]` 是全机 javac 队列：同时最多两个编译；排队者按先来后到取号（`.local/tmp/javac-queue/`），90 秒没更新的号与 15 分钟前的锁视为失效。低于正常优先级运行，存在 `HOLD-NO-BUILD` 时拒绝编译。`javac_check.sh` 不在队列内时会自动经它运行，`pkg.py land` 的编译也走它；旧路径 `.local/tools/javac_serial.py` 只是转发到本脚本的桩。

`python scripts/update_museum_runtime.py --run <run-id>` 为已有试玩配置安装覆盖当前检出的成功 CI 运行包：Build 只在推送范围改动 `build.yml` 的 `on.push.paths` 时触发、跑在推送末端，所以运行的提交可以是检出的祖先（只改文档的推送没有自己的 Build）；所选运行须是 main 的 Build，其提交在检出历史内且与检出在这些路径上完全一致，运行包与配置记录该 Build 提交。不编译、不启动游戏，在实际游玩的机器执行；安装并读回配置后删除旧运行包，仍被运行中的冒烟或截图引用的目录保留到下次更新（规则见[总负责人](../docs/roles/lead.md#合入与运行包)）。

`<py> scripts/safe_edit.py replace <文件> <旧文本> <新文本>`（多行文本用 `--old-from-file`／`--new-from-file`）按精确匹配改文件的一处：旧文本必须恰好出现一次，匹配 0 次或多次都不写入并返回非零；写入时保留原文件的换行风格（CRLF／LF，混合换行与孤立 `\r` 直接拒绝）、UTF-8 编码（原文件有 BOM 才写 BOM）与结尾换行。用于代理改源码与文档，代替 `sed` 和临时脚本：Windows 下它们会丢掉 `\r`、把 UTF-8 写成 ANSI 代码页、吃掉文件结尾换行（曾把待办截成 11 行）。

`<py> scripts/pkg.py <命令>`（`PYTHONUTF8=1`）是总负责人的包生命周期入口，出错即停并给出原因，不静默兜底：`start <名> --title <条目> --files <主要文件> [--art] [--code]` 要求主检出干净，`pull --ff-only`，在待办“进行中”表加行并以 `TODO: register <名>` 推送，基于 `origin/main` 建 `.worktrees/<名>`，缺省时写 `.local/refactor/briefs/<名>.md` 骨架（`--art` 加 `docs/roles/art.md` 指引；`--code` 建不带 `standards/yukkuri-library/` 与 `art/source/` 的稀疏工作树，需要其中文件时在该工作树运行 `git sparse-checkout disable`）；`land <名> [--scene ID ...] [--local-smoke] [--dry-run]` 要求工作树干净，把 `origin/main` 并入（已包含则跳过；分支含合并提交时用 merge，避免逐个重放美术提交在生成文件上冲突；否则 rebase）；并入时冲突文件若全是导出器写的（清单 `OUTPUTS` 与导出器表同在 `scripts/export.py`），取 `origin/main` 版本、重跑所属导出器（`export.py` 的族连同注册表汇总）并 `git add` 后继续，逐个提交重复（稀疏工作树先 `git sparse-checkout disable` 并打印，导出器要读 `standards/` 与 `art/source/`）；冲突含手改源文件，或重跑没改写某个冲突文件、写出了 `OUTPUTS` 未声明的文件，或冲突的 JSON 对象里分支相对合并基新增的顶层键在重跑后丢失（语言文件、`sounds.json` 也有手加的键）时，中止并入并还原分支，点名单文件交人处理；改动含 Java 时跑 `javac_check.sh --full`，列出场景默认调用本工作树的 `colab_smoke.py --worktree` 走远端热池（加 `--local-smoke` 改跑本机 `smoke_museum.py`；Colab 重试分配失败或不可用时大声告警并回退本机 `smoke_museum.py`，真实场景失败直接中止并返回原退出码），`--dry-run` 把上述全部检查移到 `.local/tmp/pkg-dry-<名>` 的临时 detached 副本上（不动该包分支，稀疏包沿用它自己的稀疏模式，检查完删除副本），通过后不推送、不改行、不删工作树；否则以 `TODO: <名> landed` 删除进行中行，`git push origin HEAD:main`（被拒且 `origin/main` 已前进时 fetch、把这些落地提交 rebase 到新的 `origin/main`、重跑 `javac_check.sh` 后再推，不重跑冒烟；失败后重跑 `land <名>` 从已有的落地提交继续，不因进行中行已删而拒绝），快进主检出，移除工作树（占用时 `git worktree prune` 重试，仍失败则报告残留路径）并删除本地分支和 `.local/javac-cache/<名>/`，打印推送提交；`runtime [--commit <sha>] [--dry-run]` 等覆盖该提交（默认 `origin/main`，只改文档的提交不触发 Build，改用最近一次构建路径与检出一致的 Build；等待期间 `origin/main` 前进、或该 Build 被更新的推送取消时，就改等新提交）的 Build 完成，失败打印日志尾部，成功后等试玩客户端关闭（运行中的冒烟与截图不妨碍更新，它们继续用旧包），再快进主检出并运行 `update_museum_runtime.py --run <run-id>`（`--dry-run` 在此之前停止），适合合入后后台运行；`status` 每包一行（工作树、分支、领先 `origin/main` 的提交数、未提交文件数、报告 STATUS 行、待办行是否存在），并列出行无工作树、工作树无行、报告 DONE 但未合入。改动含 Markdown 或场景登记（`museum_scene_numbers.json`、`playtest_watch.json`）时，`land` 先运行 `check_doc_refs.py --check` 只查该包改动的这些文件，有发现即停止；全库检查用其 `--all`。推送成功后把该包的任务说明、报告及两者的 `-review` 副本移到 `.local/archive/refactor/<yyyy-mm>/` 下的 `briefs/`、`reports/`，共享笔记 `_*.md` 不动。

## 试玩场冒烟与基线

`scripts/smoke_museum.py`：用法与自查边界见[命令与自查](../docs/roles/coder.md#4-命令与自查)。与截图共用 `headless_server`：只把游戏目录在 `.local/experimental-map/museum/` 内的客户端、或 `play-museum/process.json` 记录且启动时间吻合的 PID 当作用户客户端；它运行时冒烟与截图排队等待（提示一次后静默轮询），`--no-wait` 改为直接拒绝。冒烟服务器世界与试玩场用同一份平坦预设（`build_museum_full.FLAT_LAYERS`，地面顶 y=63），场地与平原齐平，与用户试玩的世界一致。每个冒烟服务器与截图客户端启动前在主检出 `.local/smoke/slots/` 取一个全机名额（默认名额见[命令与自查](../docs/roles/coder.md#4-命令与自查)，`--slots` 或环境变量 `MCY_SMOKE_SLOTS`；记录 pid 与进程启动时间，进程退出的记录自动回收），名额满时先来先得地等待；`python scripts/smoke_slots.py` 列出占用与排队。取名额前若 F: 空闲低于 50 GB，先删除 24 小时前且未被引用的冒烟实例、pack 与截图运行的大文件（窗口日志、JFR、stdout、mod／run），仍不足就等待并提示一次；`pkg.py land` 合入后同样清理一次。`<py> scripts/smoke_prune.py [--keep-hours N] [--apply]` 完整删除这些目录（默认只列出）。“被引用”指目录名（`instance-<12 位十六进制>` 或截图的 `<日期>-<时间>-<6 位>`）出现在 docs/、AGENTS.md、本文件、`.local/HANDOFF.md` 的文本里，或出现在仍有工作树的包的任务说明与报告里（`.local/refactor/reports|briefs/<包名>*`、`.local/reports/<包名>*`）；包合入后还要保留的证据须在待办或交接文件中写明目录名，工人会话日志、已合入包的报告、结果与基线索引不算引用。重复场景的日志与最终读数按运行顺序编号保存，保留每轮结果。一个场景失败时逐条列出全部问题（每个命中过的 `forbid`、每个缺失的 `expect`、`verify`、个体命运与门槛检查的每个失败发现，后者附个体与 tick），不只报第一条；运行前还用 `git archive` 导出 `origin/main` 的场景源码，对照同一场景的 `expect`／`forbid`／`verify` 与时长，不同就打印 `WARNING` 行点名差异（只警告，不改判定，因曾有工人在自己的树里放宽期望，自测因此通过）。

每轮冒烟另做个体命运检查（`smoke_fate.py`）：窗口内任何油库里死亡或进入濒死、受溺水伤、受 `inWall` 窒息伤、受饥饿伤，或同一个体以同一原因重复同一拒绝 400 次以上（含限频的 `suppressed=N`），都按 FAIL 打印对应日志行。场景真实路径包含的结局在 `smoke['allow_fate']` 声明：`kind`（`death`／`drown`／`in_wall`／`starve`／`loop`）、`who`（该个体自己打印的某行的模式，如 `uuid=…` 或 `pit slave `；省略为任何个体）、`match`（命运行须匹配的模式，如死因）与 `why`。`python scripts/smoke_fate.py [--scene 场景ID] <日志> ...` 复查已存的场景日志。

`--repeat N` 在一个服务器里把每个场景各跑 N 次（每轮各用由会话种子与轮次派生的独立种子，重跑命令带该轮种子），打印“场景 × 通过数 × 各失败原因次数”，并写入主检出 `.local/smoke/results/<commit>-<时间>-<随机后缀>.json`。`--baseline` 改跑本树与 `origin/main` 的合并基点（`--base-commit` 可指定）：用 `git archive` 导出该提交的 `scripts/`、`src/` 与 `gradle.properties` 到 `.local/smoke/baseline/`（用完即删）编译运行，按提交与命运检查版本把各场景的通过数与失败原因累计在 `.local/smoke/baseline/<commit>.json`，只补跑不足 `--repeat` 的次数；同一提交的基线同一时间只有一个在跑。`--compare` 先跑本分支，再补齐基线，逐场景对照并列出只在本分支出现的失败原因。`python scripts/smoke_baseline.py [--repeat N，默认 2] [--seed N] [场景ID ...]` 拉取 `origin/main` 后，仅在机器空闲（无用户客户端、无人占用或等待名额）时补它的基线，一旦有人要用就在下一个场景前停下。

冒烟的固定成本（编译、装载、建馆，约占一次调用的四分之三）按下面几处压缩，只描述当前做法：`--worktree` 组装 mod 时，资源用硬链接而非复制（8 个线程并行；链接失败回退复制，实例里的 mod 树只读不写）；编译好的类按 `src/main/java` 各文件内容（不看 HEAD，未提交改动也计入）、`gradle.properties`、merged jar 的大小与时间及编译器和依赖路径的哈希缓存在主检出 `.local/smoke/mod-cache/<键>/`，命中即用硬链接复用，两小时未被使用的缓存树在组装结束时清除（命中刷新时间，链接前被别的会话清掉就按未命中重编；`smoke_prune.py` 不管这个目录），截图的 `--worktree` 同样走这条路径；服务器起来后建馆用 `tick sprint` 一路冲到 `MCYMUSEUM_BUILD_COMPLETE`，每场清场与 `run_scene` 的场地加载等待的是游戏 tick，同样冲刺，重载场景（`reload`）与 `--layout` 的场地加载仍按墙钟轮询；服务器用 `scripts/smoke-log4j2.xml`（`headless_server.build_java_cmd` 替换运行包的日志配置）：只写 `logs/latest.log`，控制台（`stdout.log`）只留 WARN 及以上，没有 `debug.log`；JFR 默认关闭，`--jfr` 才逐场录制并写 `jfr.json` 与结果 JSON 的 `jfr` 键；每场窗口的日志拷贝与检查在后台线程里（单线程，各场的 PASS／REPORT 按场次顺序；重载场景的 PASS 在主线程打印，可能先于上一场的输出）与下一场的准备并行，退出码仍由全部结果决定。一个包的全部场景放进同一次调用，见[命令与自查](../docs/roles/coder.md#4-命令与自查)。

`--layout` 读取生成初态、40 tick 初始化及场景延迟召唤后的实体包围盒、方块碰撞形状和水面。初始无支撑者须在初始化内落稳；已落稳者随后正常跳跃不算坏起点。覆盖命令生成的聚落、人员、帽船、场景道具及玩家，排除地形施工掉落物；同场地互斥场景共用地块，群系各用所属地块。生成失败、延迟演员缺失、函数加载失败、穿模或越界均返回非零；每场 `*.layout.json` 保留读数。

### Colab 冒烟

`<py> scripts/colab_smoke.py [--worktree <工作树>] [--machine {auto,highmem,l4}] [--repeat N] [--layout] [--seed N] [--jfr] [场景ID ...]` 经共享热池 `scripts/colab_pool.py` 在 Google Colab Linux VM 上运行同一套 `scripts/smoke_museum.py`，不占本机 CPU、内存与本机冒烟名额。工作树须无未提交改动；本机各工作树共用主检出 `.local/colab-pool/` 下的文件锁与状态。每种机型最多保留若干台热机（`MCY_COLAB_MAX_VMS_HIGHMEM` 默认 2、`MCY_COLAB_MAX_VMS_L4` 默认 3）：任务找不到空槽且确有缺口（排在前面的等待者已被现有热机与在建热机占满、没有任务正在收尾）时新开一台（首次由 `colab_pool.py` 经 `D:\uv\colab-yk.cmd`，环境变量 `MCY_COLAB_CLI` 可覆盖，L4 遇 HTTP 503 自动重试 3 次），达到该机型上限才先来先得排队；等待循环只读 `state.json`：一台热机在空闲上限内被验证过（探测成功、任务完成或任务轮询成功）即直接认领，不再逐次启动 CLI 探测，记录过期才探测，且列表、探测与分配这些 CLI 调用经 `state.json` 在本机所有调用者间限速（列表与探测至少间隔 60 秒）；任务失败而结束会把那台热机标为未验证，下一次认领先探测。Colab 拒绝新会话而本机型已有热机时报一条提示并改排现有热机的空槽，两分钟内不再尝试分配。本机 Colab CLI 进程起不来（退出码 0xC0000142 等 NT 状态码）按本机故障处理：每次调用退避重试 4 次，仍失败即明确报“本机 CLI 无法启动”，不算 Colab 拒绝、不能证明热机已死（记录保留）、不触发新的分配循环；分配遇此按 30、60、120、240、300 秒暂停，已有热机时继续排队，没有热机可等且连续 6 次失败则报错结束。本账号同时最多 5 个 Colab 会话（实测第 6 个被拒），两种机型的默认上限相加正好是 5。每台新热机各自完成一次性初始化（稀疏克隆、Gradle 组装 Linux 运行目录，L4 另装 Xvfb＋VirtualGL NVIDIA EGL＋字体），后续任务只上传 `git bundle` 并在 VM 上用独立 git 工作树与实例目录并行执行，复用 VM 侧 `javac` 类缓存（不向 VM 传凭据）。单台热机按核心与内存限制并发名额（`highmem` 8 vCPU / 51 GB 上限 3，`l4` 12 vCPU / 53 GB 上限 4；冒烟占 1 格、截图或录像占 2 格且同机至多 1 个，可通过 `MCY_COLAB_CAP_HIGHMEM`／`MCY_COLAB_CAP_L4` 覆盖），超出名额按先来先得排队。默认 `--machine auto`：已有热 L4 且有空槽时直接复用该 L4，否则走 `highmem`（约 `0.26 CU/hr`，绝不为纯冒烟新开 L4）；实测两场景冷启约 8–9 分钟（含一次性建构），热复用单任务约 3–4 分钟（VM 侧约 88–116 秒、耗费约 `0.02 CU`）。无活动任务时由本机独立看门狗在空闲超时后自动停机（默认 `highmem` 15 分钟、`l4` 12 分钟，可用 `MCY_COLAB_IDLE_MINUTES` 或分机型变量覆盖；即使调用进程全部退出仍生效），每台热机各自计时；手工查看与停机用 `<py> scripts/colab_pool.py status`（逐台列出机型、槽位、截图／录像数与正在跑的任务）与 `<py> scripts/colab_pool.py stop [--all | highmem | l4]`；开发自测用环境变量 `MCY_COLAB_POOL_DIR` 指向另一套状态目录，会话前缀改为 `mcy-tpool-`，与正式热池互不可见。结果下载到主检出 `.local/smoke/colab-<时间戳>-<随机后缀>/`（含 `results.json`、`colab_meta.json`、`checks/*.checks.json` 与 `smoke_stdout.txt`，仅附失败场景去 `[trace]` 的日志，不回传完整 trace），打印与本机一致的通过表并透传退出码。

### Colab 截图与录像

`<py> scripts/colab_capture.py capture [--worktree <工作树>] [--machine {l4,highmem}] [capture_museum 参数...] <场景ID...>` 与 `<py> scripts/colab_capture.py demo [--worktree <工作树>] [--machine {l4,highmem}] [demo_record 参数...] <场景ID...>` 共用 `scripts/colab_pool.py` 的共享热池、打包上传与空闲自动停机流程，在 Colab Linux VM 上通过常驻 Xvfb＋VirtualGL EGL（`NVIDIA L4/PCIe/SSE2`，无 GPU 机型回退 Mesa `llvmpipe`）运行隐藏客户端截图或带中文字幕烧录的交互录像（不传凭据，仅在 VM 首次初始化时上传主检出 `.local/experimental-map/museum-seed/level.dat`）。默认机型为 `l4`（12 vCPU / 53 GB + NVIDIA L4，约 `2.73 CU/hr`），冷启一次性初始化约 10–16 分钟（含分配等待；实测两台：分配 375／523 秒、建构 321／437 秒，L4 容量紧张时分配先遇 HTTP 503）。一台热机同时只接一个截图或录像（占 2 格）：`capture_museum.py` 在整个机器上持有共享 `capture.lock`，第二个录像只能在锁前等待，实测同机两个录像时第二个等了约 6 分钟、总耗时与依次跑相同，所以每台上限为 1，并行录像由池再开热机；两台热 L4 各跑一个录像时两边都在约 8–10 分钟（VM 侧 390–462 秒）内完成。热机单场景（`care_attitude`）可与同机冒烟共用（冒烟不取 `capture.lock`），实测工具耗时约 5–8 分钟、耗费约 `0.37–0.79 CU`。`capture` 下载联系表、`frames.json`、`selected-frames.json`、`geometry.json` 与视角 PNG（不回传 `instance/`、完整 trace 或 `pose-*.json.gz`）到主检出 `.local/captures/<run>/`；`demo` 在 VM 上完成字幕烧录与 ffmpeg MP4 编码，仅下载 MP4、`subtitles.json`、`thumb.jpg`、`index.html` 与 `topic.json` 到主检出 `.local/previews/demo-<场景ID>/`（不回传原始帧），下载完成后再在本机经 `preview.py` 登记「待你查看」（加 `--no-inbox` 跳过）。远端 GL 若有 GPU 却未选中 NVIDIA 即报错，不静默改用 `llvmpipe`。客户端无固定随机种子，且 Colab 2.2 GHz Xeon 单核速度低于本机（`PoseTap` 已将 `pose-*.json.gz` 写盘移至 `Util.ioPool()` 并在 `PoseTap.end()` 汇合，网格解析复用帧内缓存且对 `Double`/`Integer` 顶点免字符串往返、延迟构树；脚本不调速、不补帧），所以两边只在取景、主体可见与无黑帧上可比，帧数与个体行为不逐帧一致；需要更密的采样时降低 `--tick-rate`。

选机按任务取成本与效率最优：只需冒烟用 `highmem`；需要显卡的截图与录像用 `l4`，L4 已在线且有空槽时冒烟直接复用这台 L4，不另开机器，也不为纯冒烟新开 L4；一台 L4 同时只接一个截图或录像，并行需求由池按每机型上限再开热机。

## 隐藏客户端截图与审图

`python scripts/capture_museum.py [--worktree <工作树>] [--smoke-commands] [--vantage] [--follow-at 起点tick 选择器 ...] [--follow-offset 左右 高度 前后] <场景ID> [...]` 复用已装 CI 运行包，在主检出 `.local/captures/<run>/` 的独立世界启动隐藏客户端，按场景的 start 与观察点录制 PNG、带 tick 标签的联系表与 `frames.json`（请求／实际 tick、耗时、窗口状态）；需 Windows（Linux 仅经 [Colab 截图与录像](#colab-截图与录像)）、Pillow、nbtlib，`--worktree` 仅 javac 组装，用户客户端运行时排队等待（`--no-wait` 拒绝）。`--smoke-commands` 按场景 `smoke.commands` 的 tick 执行真实交互（如摇帽），不改行为结果；捕获窗口仍由 `capture` 决定，须覆盖待测事件。`--vantage` 固定使用场景观察点，关闭跟拍和 observe，用于对照服务器 VANTAGE 的取景读数。`--follow-at 起点tick 选择器`（可重复，与 `--vantage`/`--screen` 互斥）按场景 tick 依次切换跟拍目标，并可配合 `--follow-offset` 覆盖实体局部机位偏移（不改动普通捕获的场景观察点）。时序在场景的 `capture=`（`shots` 与含首尾的 `sequences=(起点,终点,步长)`）；捕获开关下另有客户端 `/museumcapture shot <延迟tick>`、`/museumcapture sequence <秒数> <fps>`。捕获与审图命令均支持 `--sample-window 起点tick 终点tick 步长`，仅截取指定窗口，不改场景初态或行为；`--tick-rate 速率` 可将本次独立捕获服务器降至 1–20 tick/秒，默认 20，用于慢速采样，物理仍按游戏 tick 计算。例：`--sample-window 100 650 2 --tick-rate 2`；实际采样间隔以 `frames.json` 为准，错过的帧不补造。只作视觉自查，不算试玩验收，不操作桌面或用户世界。

场景 `vantage=(横向偏移,纵向偏移,朝向[,俯角])` 落在该列地面；五项形式在俯角前指定相对场地基准脚底高度的偏移，以避开屋顶与柱子。俯角默认 20 度。`capture` 的 `observe=False` 仅在截图时关闭头顶状态字，不影响普通场景读数。

用 `capture_museum.py --worktree <工作树> --gui-scale 3 --screen social_identity care "@e[tag=scn_identity_pet,limit=1]"` 可在隐藏客户端打开真实菜单并截图，`--screen 场景ID 界面类型 实体选择器` 可重复，`--help` 列出界面类型。档案窗（`care` 界面类型）打开即是观察页，没有按钮提示可悬停。`--gui-scale` 可选 2、3、4，`--size 宽 高` 默认 1280×720，`--lang` 可选 `zh_cn`、`en_us`、`ja_jp`，默认简体中文。

档案窗（互动轮盘里的「档案」项）的 `care_observe` 与 `care_lineage` 分别截取观察页和谱系页。`care_inspect` 依次截取初始视角、拖动缩放后的视角和重置后的视角。

`--screen nutrition_age magnifier "@e[tag=scn_age_baby,limit=1]" --magnifier-distances 2.5 5 9` 按不同的水平距离拍摄望远镜按下、持续使用和松开的过程。`frames.json` 同时记录镜头视野、实际视线距离、使用键和物品使用状态。

捕获目录中的 `pose.jsonl` 记录已绘制主体的片段、实际片段时刻、根矩阵、跨越标记、混合后的持物矩阵和共享 `PoseChecks` 结果；截图帧另存骨骼与皮肤输入，完整几何证据以 `evidence` 指向同目录的 `.json.gz`，`pose_check.py --frames` 可读取。`frames.json` 的 `gameTime`、`poseFrame` 对应绝对游戏 tick 与姿态帧号；客户端游戏时钟会被服务端校回，`tick` 可能比前一帧小（同一片段延续），读帧按录制顺序。片段／阶段变化、标记跨越与新指标异常会补截图；`capture_readout.py` 按标记、指标和服务端里程碑选择约十帧，写 `selected-frames.json`、`geometry.json` 并生成联系表。实体朝向（制作片段根骨转动之前的 `body_yaw`）与密集服务端样本按主体、维度、绝对 tick 精确对齐；含片段根骨转动的 `yaw` 仍用于跟拍；骨骼角速度在实体绘制坐标系 `pose_basis` 内按相邻渲染帧的实际时间差计算，排除整体转向及片段／阶段切换；旧输入没有该坐标系时仍按原始矩阵计算。原始检查中的缺输入仍保留为 `error`；汇总报告按主体、帧号和指标列为 `no-evidence` 并给出原因，不视作通过，也不使整个视角报 `complete=false`。`complete` 只表示报告处理完整，数值非法等输入错误仍使其为 false；覆盖范围须同时看 `no_evidence`。身体、伤口替换片、破帽与替代帽使用绘制时发出的三角面取证；产出出口与尚未出生的幼体分别归入 body／prop，缺失的道具尖端仍报明确的缺证据；只声明 `power_start..power_end`、未声明入水深度与桨尖的划水片段，在动力段内报缺证据，不再算作无划水动作。时间节拍须用 `0.5s 触碰` 或 `20t 落地`，不接受格序号。

`capture.follow` 可指定跟随的实体选择器；多个观察角度用 `capture.views={名字: {follow: 选择器, offset: (左右, 高度, 前后), criteria: 本机位观察标准}}`，摄影机偏移按上一渲染帧实际画出的身体朝向计算。方块使用 `look_at: (x,y,z)`；可配 `position: (x,y,z)` 固定摄影机，二者均相对场景 anchor 与脚底高度，固定机位不随个体朝向转动。省略 `position` 时保留原观察点的摄影机位置。每个角度重新运行真实场景，跟随只移动旁观者与摄影机；清场会取消跟随。跟随截图关闭观察标签与聊天覆盖，PNG 与联系表按角度名字分目录。

`<py> scripts/capture_review.py --worktree <工作树> <场景> [--criteria <原话或文件>] [--beats <时间节拍文件>]` 一条命令捕获并审图，捕获排队与启动输出即时显示；`--reuse <捕获目录>` 复用已有结果。审图和捕获命令均可用 `--view <完整机位ID>` 复查指定机位（可重复，如 `carry_home_chen`），不改变场景时长与断言。节拍默认按场景时间对齐；审指定片段时加 `--beat-clip wake`，按同一截图帧里各主体实际片段的 `ct` 秒数对齐，不借用邻帧；选帧与节拍说明共用实际片段时钟：每个主体、每次片段出现都必选最接近各节拍的截图，剩余约十帧预算沿用标记／事件规则，必选帧可超出预算；没有该片段截图的节拍逐条记 no-evidence，不借用其他片段。审图目录下各机位的 selected-frames.json 保存本次实际送审集合，复用捕获不改原始选帧。`test_capture_review.py` 离线核对时钟、主体和即时输出。AI 只判断各机位下的动作是否看得懂，几何问题只来自共享指标，均保留为报告项；缺证据或审图服务错误退出 2。`--compare-old <旧审图脚本>` 对同一组图额外运行旧提示词，保存两份判断；旧提示词的报警不自动等于误报，须结合原尺寸画面与指标证据复核。报告在主检出 `.local/reports/capture-review/<场景>-<时间>-<工作树>/`（重名加序号，不覆盖已有审图），不自动登记用户待查看页。

截图运行独占主检出 `.local/captures/capture.lock` 的文件锁；后来的截图命令等待前一次结束后自动运行，冒烟不取此锁。截图同样占一个全机名额，并支持 `--no-wait`、`--slots`。

持物交接的 `held` 检查使用同帧两端握点与平滑插值进度，静止道具使用单点锚点；接口见[姿态检查接口](../src/main/java/io/github/longshou/mcyukkuri/pose/check/README.md)。`<py> scripts/fixtures/capture_readout/replay_held.py <20261108-165057-f8d575 捕获目录> --output <本地结果.json>` 从存档嘴部网格、骨骼、制作轨道与交接日志重建两帧缺失的路径证据，复算旧告警，并检查故意偏离路径的输入仍失败；原始证据不改写。

没有姿态记录的机位仍按游戏时间选帧并完成可读性审图，几何报告注明 `no-evidence` 原因；已记录主体在截图帧缺席也单列缺证据。跟拍目标缺失或未绘制时照常结束捕获窗口，帧记录 `cameraReady=false`，报告保留机位缺证据及原因，该帧不作为当前图或起始参考图送审。任一机位缺证据时整次审图退出 2，其他机位继续处理。未写机位标准时不套用整场“看点”，避免近景机位因画外主体被误报；需要可读性判断时在 `capture.views` 的 `criteria` 写明该机位可见内容。妖梦口中楼观剑的绘制矩阵、原点握点和嘴部锚点接入 `held` 检查；收起木棍时不声明口中持物。

`<py> scripts/demo_record.py [--worktree <工作树>] [--reuse <捕获目录>] [--camera auto|vantage] [--follow-offset -0.45 0.56 1.60] [--step 1] [--tick-rate 5] [--max-seconds 40] [--no-inbox] <场景ID> [...]` 为带脚本交互（`smoke.commands`）的试玩场景自动录制交互演示录像：复用 `capture_museum.py --smoke-commands --sample-window` 在隐藏客户端按场景 `HOLD_TICKS` 与 `smoke.ticks` 按游戏 tick 逐 tick 截帧（默认 `--step 1 --tick-rate 5`：捕获服务器降到 5 tick/秒，客户端每 tick 有约 200 ms 渲染并存盘，不漏 tick；视频时间仍按 tick/20 秒，所以 1 倍速且 20 帧/秒每帧都不同，即游戏 20 tick/秒的上限，脚本不做运动插值——实测 `minterpolate` 会让字幕、标题与名牌重影；全速 `--tick-rate 20` 会漏帧，曾录得 3–7 帧/秒；每次渲染会打印并写入 `subtitles.json` 的 `frame_coverage` 以核对 `gaps_over_step`，需实时更高帧率须客户端按渲染帧截图）（遵守 `capture.lock`、全机名额与低于正常优先级），默认 `--camera auto` 从 `smoke.commands` 自动派生分时段近景跟拍；没有脚本交互时依次跟随 `scn_lead`、场景召唤的第一只油库里或场景用 `tag ... add scn_*` 标出的第一只，仍无对象时保留观察点并告警（`--follow-at` + `--follow-offset`，不改普通场景观察点）；每个演示打印一行 `camera: follow <选择器>` / `camera: vantage (no subject found)`（`--camera vantage` 时为 `camera: vantage (--camera vantage)`）并写入 `topic.json` 的 `inputs.camera`，`--list-cameras <场景ID...>` 只列出各场景将用的镜头、不录像，从服务端 `instance/logs/latest.log`（或 `stdout.log`）读取真实玩家操作、`[speech]` 台词实显文本（`shown=`）以及逐 tick `[trace]` 表情／动作与交互节拍，全部表情、动作与节拍名称均从运行库与预览表（`face_library.json`、`viewer_catalog.json`、`preview/review/app.js`）映射为中文标签且不输出原始 ID，生成 `subtitles.json`、将字幕烧录到帧画面后调用 `preview.py` 的本地 ffmpeg 编码器输出 1 倍速 MP4（超过 `--max-seconds` 默认 40 秒时优先在操作边界切段），写入主检出 `.local/previews/demo-<场景ID>/` 并按场景登记一条 `--kind motion` 的「待你查看」条目（`--no-inbox` 跳过登记）。离线自测：`<py> scripts/test_demo_record.py`。



### 客户端卡顿录制

1. 双击根目录 `启动动作博物馆-录制卡顿.cmd`（等同 `启动动作博物馆.cmd -Profile`，可再带 `-Fresh`／`-Resume`）启动试玩场；窗口停在录制文件路径处，按任意键关闭，不影响游戏。
2. 先在身体场 BD-07「用真实武器和环境造成伤」打出第一道伤口，再到家庭场 FM-13「一家六口同窝，长大再分窝」和商店场 SP-06「店员照料：带伤、长霉和拥挤的食盆」重现掉帧。
3. 正常退出 Minecraft，告诉调度者录完了；录制文件为 `.local/reports/jfr/<时间>.jfr`，路径也记在该场会话的 `session.json`（`jfr` 字段）。

录制保留最近 30 分钟、最多约 256 MB。录制路径取自仓库位置，仓库路径含非 ASCII 字符时 JDK 的 `filename=` 选项写不出录制文件并拒绝启动 JVM，仓库须放在纯 ASCII 路径下。文件内有首次看见伤口时的游戏 tick，以及游戏中每秒的帧间隔摘要。用 `<py> scripts/jfr_summary.py <录制文件>`（`PYTHONUTF8=1`）分别读取服务端线程和其他线程的模组热点、采样分配量以及卡顿标记附近的样本，同时查看长 GC 暂停、类加载，以及录制中已有的服务端 tick 平均耗时。可用 `--window` 调整标记前后的秒数、`--slow-ms` 调整长帧、暂停和 tick 平均耗时的阈值。

## 架构建议检查

检查客户端读取服务端组件、未许可的 `getPersistentData`、原始 `isHouse/isPredator` 和内联全限定类型名；覆盖调用、方法引用、跨空白与显式泛型调用，排除注释、字符串、字符、text block 和 package/import。同步视图与快照不因组件词根而禁止。另有三条重构守卫：`BODY_WRITE`（`motor/` 以外对可确定为 `YukkuriEntity` 的接收者调用 `setPos`、`moveTo`、`teleportTo`、`setDeltaMovement`、`addDeltaMovement`、`move(MoverType…)`、`startRiding`、`stopRiding`、`setYRot`／`setYBodyRot`／`setYHeadRot`，仅转调 `BodyDriver` 的覆写除外）、`BASE_IMPORTS_DLC`（`aquatic/`、`client/aquatic/`、`registry/` 以外 import `aquatic` 包）、`GEOM_PURE`（`motor/geom/` import `net.minecraft`）。现有 `BODY_WRITE` 迁移基线已清零，许可条目为空；新的写入只能出现在 `motor/` 内，或经 `BodyDriver`／`Motor` 门面。

`architecture_exceptions.json` 按精确文件／方法签名、归一化 token SHA-256、出现次数和源码顺序记录许可；每个入口列 receiver、键读写方向与理由。方法代码、字面量、签名或次数变化须复核；注释和字面量外排版不改变 hash。两个方法外键常量 `GroupCards.BAR`、`Cannibalism.HUNT_COOLDOWN` 也按 token 锁定。没有目录／类级豁免或自动刷新基线命令，不能只换 hash 消除诊断。

这是有限词法检查：仅解析确定声明、简单 `var` 别名、`instanceof` 绑定及可确定的字段；复杂工厂、继承、跨方法数据流、动态 NBT 子键和别名逃逸仍需人工复核，尤其是 `Custody.store` 入参。未知 receiver、方法归属不明、Unicode escape、词法／括号错误、包路径不符及读取失败会报告覆盖缺口。全名检查从标准包根和源码 package/import 收集包根，按大写类型段识别；全小写长链报人工核对，非常规外部包根和复杂嵌套／泛型类型不保证完整覆盖。组件 getter 返回类型与 `ComponentKey` 登记交叉核对，但不证明全部 Java 语义成立。

诊断按路径／行／列排序；退出码 `0` 为扫描范围内无发现，`1` 为违规或许可漂移，`2` 为覆盖／读取／配置错误（优先）。`--json` 输出同样诊断；`--root <目录>` 只改扫描根，仍使用本工具旁许可。没有修复模式；报告需由调用者重定向至 `.local/reports/`。

## 试玩清单与反馈入档

`<py> scripts/playtest_list.py [--since <commit>] [--until <commit>]` 将两版之间新增或变化的待试玩条目按场地输出为 Markdown，纯外观条目由预览页判定、不列（规则见[总负责人](../docs/roles/lead.md#待办维护)）。默认从最近一场运行包与已装不同的试玩会话和已装运行包取提交，措辞取主检出的《待办》，用反引号内的场景 ID 或场景编号（`TN-29`、`TN29` 写法均可，紧挨中文或引号也能识别）关联场景。`--menu-json PATH` 改为写出游戏内「待看」清单的 JSON，包含当前所有复测失败与已接入待试玩的玩法条目；同一场景在两种输出中均合为一行，状态取其中最差，只列最近两轮试玩反馈（《待办》里日期最新的两个“反馈”块）提及且已有场景的条目，另加主检出待你查看页（`.local/previews/inbox/items.json`）登记的试玩卡场景（标新，看点缺省取卡片标题）；没有现成场景可展示的条目不写入菜单，运行 Markdown 模式时只在标准错误输出场景提案警告。看点只取 `scripts/playtest_watch.json`（场景 ID 到一句不超过 30 字、不含引号原话的短描述），没写的场景只显示标题。菜单中任一条为新即标「新」，没有旧会话时不标。`--scenes-json PATH` 输出完整的场景目录，按主题、场地组织，含编号、标签和看点。启动器在每次开场前把 `playtest.json` 与 `scenes.json` 写到同一目录。

`<py> scripts/feedback_intake.py [--session <id或前缀>]`：把最近（或指定）会话的 session JSON、该场 stdout／stderr 日志（以及最近一场的 `latest.log`、`debug.log`；更早场次的这两份已被覆盖）复制到 `.local/reports/playtest-<日期>-<时间>/`，原文件不动；按聊天标题 `【<场景标题>】看点：` 识别用户打开过的场景，窗口取到下一次场景启动为止（并排场地的场景会共享窗口），逐场汇总死亡、溺水、`inWall`、饥饿伤害、拒绝（含原因计数）、异常，以及场景 `smoke.expect` 的断言行是否出现（无断言的场景给服务端前缀计数），写成同目录 `summary.md` 并打印。标题已在场景源码里改名的场景标为找不到；日志只含时分秒，日期由会话开始时间逐日推算。

## 预览与导出

### 姿态检查与专项预览

`<py> scripts/check_pose_consumers.py <基线提交> [--lore] [--stow]` 与 `node scripts/check_pose_consumers.cjs <基线提交>` 对照同一批输入的 Python 制作门槛、矩阵、辫链及软件渲染；`--lore` 执行全部 lore 家族的真实门槛，`--stow` 直接复核戴帽／脱帽分别从岸上与船上持棍姿态进入的门槛。`--inject-arc`／`--inject-vertex` 是应非零退出的破坏对照。报告放 `.local/reports/pose-consumers*`；不登记用户收件箱，不代替美术或玩法验收。制作桥接与交互页的核心服务接口见下文的姿态检查接口。

`<py> scripts/pose_check.py --model marisa --clip bank_beckon --t 0:1.6:0.05 --metric tilt,wet,pass [--water 0.5] [--partner child=marisa:baby@0,8,-2] [--care x,y,z]` 用共享 Java 姿态核心输出含单位、判定带和证据位置的 JSON；`--frames <capture>/pose.jsonl` 重算捕获证据，`--serve` 每行接收一个 JSON 请求，`--vertices out.f32` 输出最后一帧皮肤点，`--pose-out pose.jsonl` 保存可回放姿态。玻璃等接触面用 `--metric plane --context <平面证据.json>`，可加 `--actor <UUID> --from-tick <tick> --until-tick <tick>` 限定主体与表面仍存在的区间，`--report <结果.json>` 保存结果。只编译并缓存纯核心及其纯函数依赖，不跑 Gradle、不启动游戏；需要本机 JDK 21 和已有 Gson/JOML jar。检查只报告，缺水面、道具尖端、伙伴或时序证据时报错，不把缺证据算通过；输入/证据错误退出 2，有效报告（含 fail）退出 0。坐标、配对、允许区、假设带、服务协议与覆盖边界见[姿态检查接口](../src/main/java/io/github/longshou/mcyukkuri/pose/check/README.md)。

`<py> scripts/preview.py <子命令>`（`PYTHONUTF8=1`；Pillow、Node.js）生成专项预览，工作树默认共用主检出 `.local/previews/<主题>/`，可用 `MCYUKKURI_PREVIEWS` 指定其他输出。`strip <主题> --model reimu --clip idle --times 0s,5t,10t` 出渲染条和帧图集；`--prop <ID>` 改看道具，`--beats beats.txt` 每行用秒／tick 时刻（如 `0.5s 抬头`、`20t 回落`，不能用格序号），`--view 0 4 --view 35 8 --view 90 4` 在同一渲染条逐行排多个机位，`--wall 1 0 0.6`（从身体轴线指向墙面的水平方向与距离格数，可重复）在每个模型旁立墙并按游戏内的规则让松散部件避墙，同页附“不避让／避让”对比，`--yaw 0 90` 让模型绕竖轴转（两个值时从首帧匀速转到末帧）；`--hat-prop aquatic_basin_hat [--hat-form aquatic_marisa]` 像游戏一样藏起模型自带的帽子、在 `hat_follow` 上按该形态尺寸戴道具帽，`--hull aquatic_basin_hat_turned` 把模型放在该船体（`hull_bounds`）的船长座位上、藏起自带帽子（`strip` 与单片段 `video` 都可用），加 `--hull-rock` 按游戏的帽船摇臀晃动（`aquatic_hull.json` 的 `dance_rock_*`）连人带船一起摇；给 `--before` 时旧的一侧用旧检出自己的道具帽、船体与晃幅；单片段 `video` 也接受 `--partner`／`--partner-offset`／`--partner-scale`／`--partner-clip`；`--partner marisa --partner-offset 20 0 0` 同场放伴侣（默认播同一片段，`--partner-clip <片段>` 让伴侣播另一片段，如成对动作的镜像侧）；未给 `--face`、`--texture`、`--draft-clip` 时，带表情时段的片段在每个时刻显示片段自己的表情（贴图与几何一致）。`video <主题> --model reimu [...] --clip idle [...] [--sequence 片段1,片段2,...] [--before <旧检出或Git ref>] [--fps 20] [--size 宽 高]` 按正对机位和实际速度把每个形态的每个片段渲染成一个可循环播放的 MP4（多形态时按 `<形态>-<片段>.mp4` 命名并自动跳过该形态不含的片段）；片段写成 `片段~世界移动`（`turn` 0.6 秒转身 180° 再转回、`hop` 每跳前进半格、`walk` 每秒 2 格起步与停下，见 `pose/cli/PreviewMotion.java`）时按该预设的时长出片，发束物理感到身体的位移与转身，画面只保留转身；`--camera X Y Z 半径` 改为对准模型空间一点的近景；`--append` 把本次录像接在主题现有页面之后（文件名带形态前缀），用来把不同形态或机位的几次调用拼成一页；传 `--sequence`（可重复，不可与 `--before`／`--draft-clip` 合用；每段可写 `片段=秒` 提前截断，配 `--transition-ticks N` 用 `ClipBlend.applyAll` 过渡，再加 `--compare-snap` 与无过渡直弹并排对比）则把逗号分隔的片段链在同一机位下连续拼成一条实速 MP4，画面左上角标当前片段与表情、视频下方自动列出各阶段与表情时间线，多形态或多序列时同样跳过不含该片段的组合；给 `--before` 时新旧在同一画面并排并标注“旧／新”（两侧都在本检出的姿态核心上渲染，旧侧用旧检出的模型与片段，发束物理同样运行），`--face`／`--draft-clip` 同 `strip`，`--decision` 登记待查看（自动归入 `motion` 类）。`--texture <PNG>` 用指定图集代替表情贴图（几何取 `--face`，默认 neutral；如伤口包的干枯脸），`--face-preset <预设JSON>` 用运行表情库的同一合成代码按草稿预览预设贴图与几何（预设须在某份 `standards/yukkuri-library` 内，部件贴图按该库解析），不改运行库；`--draft-clip <片段JSON>` 让 `--model` 改播草稿片段（运行单位，骨骼按名称，格式同模型 `clips` 条目另加 `id`），伴侣仍播 `--partner-clip`（未指定时播 `--clip`），不能与 `--before` 合用；`--before <旧检出或Git ref>` 出同机位、同时刻新旧对比，同时给 `--face` 与 `--face-preset` 时前者是旧侧运行表情、后者是当前侧草稿。`capture <主题> --source <截图视角目录>` 从 `frames.json` 出 1 倍速 MP4（相邻 tick 差 / 20 秒，客户端时钟回跳处按 1 tick，20 fps 复用静帧保留长间隔，末帧保留 1 tick；使用本机 `.local/tools/video-decode/` 的 ffmpeg）和带帧号／tick 的联系表；登记待查看时页面只嵌入录像，联系表、逐帧裁图与时刻数据留在主题目录供自查，`--ticks 起点 终点 --crop X Y W H --zoom 倍数` 保留逐帧裁图，`--compare <另一视角目录>` 按相同 tick 并排。`motion <主题>` 按分镜、动态分镜、真实片段、截图／录像、审图 JSON 固定排版，自动读取主题已有材料，也可用 `--storyboard/--animatic/--strip/--capture/--review` 提供文件；缺项标注待提供，带 `--decision` 时不嵌入渲染条。`faces <主题> --pair "说明|片段|原表情|现表情[|时刻]" --model reimu marisa remilia` 按节拍出各形态的新旧运行表情对比及游玩距离缩图；`collection <主题> --source <目录>` 整理已有 MP4 与 PNG（如道具新旧对照图，见 `standards/yukkuri-library/drafts/block-props/preview.py`）；`hub` 更新实时放映室目录。生成命令可带 `--title` 与 `--decision <要用户决定什么>`，后者同时登记待查看；给用户看的页面只放直接播放或录像，不含渲染条与联系表，`strip`、`faces` 只作自查、带 `--decision` 报错；待查看命令见下文。缺帧、无效时刻、未知片段等错误非零退出，输入／制作失败保留当前页面；详细参数见各子命令 `--help`。查看服务用 `scripts/serve_review.py --port 8766`，页面效果由用户手工查看。

`python scripts/build_art_catalog.py` 从 Git 跟踪文件、`art/runtime-sources.json`、标准库目录及包内登记生成[素材目录](../art/CATALOG.md)；分类树、路径前缀、运行资源 ID 模式及登记键维护在 `art/catalog.json`。运行 ID 优先，路径前缀取最长匹配，登记输出补齐未指定文件，共用资源另列；伤口目录按路径归类，不随种族 ID 分散。不扫描 Wiki。`--check` 只读检查未归类文件／登记族及目录过期，任一存在返回 1。新增文件先 `git add` 再生成；游戏使用只统计 Java／运行 JSON 的静态资源引用，动态加载不作否定结论，预览只链接工作树内已有文件。

`<py> scripts/preview.py viewer <主题> --model marisa --clip braid_head_set --decision "确认动作节奏与接触"` 输出一个打开即播放的查看器链接，并把同一链接登记待查看；例如 `--model reimu --clip greet` 看灵梦问候。可带 `--expression happy` 固定表情，默认随动作。复用 `preview/review/` 查看器及共享姿态核心，保存当前工作树的实际运行模型、贴图和按游戏加载顺序合并的动作覆盖快照，包含 lore／variant 导出片段，不按玩法引用过滤；需要 JDK 21 和已有核心依赖，生成时只编译纯姿态核心，不用 Gradle。直达地址参数为 `model`、`clip`（兼容 `action`）、`expression`、`autoplay=1`；支持播放／暂停、时间轴、正侧背视角和拖动旋转。主题首页嵌入相同查看器，重复命令刷新快照。预览不代替游戏内道具、AI 与演出验收。

专项预览写到 `.local/previews/<主题>/`，通过生成命令输出的地址打开；需要用户决定的条目用 `--decision` 登记到「待你查看」。截图和检查报告分别写到 `.local/screenshots/`、`.local/reports/`，不入库。

`<py> scripts/build_preview_hub.py` 调用 `build_review_catalog.py`、`build_preview_library.py`、`build_player_entries.py` 与 `build_wiki_pages.py` 生成 Wiki 式工作台首页（`.local/previews/index.html` 与 `.local/previews/wiki/index.html`）、六类条目页（形态／物品／表情／动作／演出／场景）、全站搜索索引、按物种分片的语音索引、`entries.json` 与顶层专项归档；数据直接复用 `preview/hub/categories.json`、`face_catalog_data.py`、`presentation_atoms_data.py` 与 `museum_scenarios.py`，不另维护副本。`--render` 同时重建专项图，`--out` 可指定输出目录，`--check` 只读校验全部生成 HTML／JS 语法、相对链接落盘存在且不含 `127.0.0.1` 或盘符绝对路径（反例自测：`<py> scripts/test_preview_hub.py`）。`build_preview_props.py` 只读当前打包网格和贴图。用 `<py> scripts/serve_review.py --port 8766` 启动本机服务，播放器使用 JDK 21 的纯姿态核心；界面与目录结构见[工作台与放映室说明](../preview/README.md)。

放映室的 `render` 请求可带 `leakAge`（距水洼出现的 tick 数）或 `scratch`（擦伤的等级 `grade` 和射线瞄点 `sites`，依次填写方位弧度和相对身体中枢的高度）。姿态核心读取包内受伤表面和伤口配置，返回与当前骨架同步的三角形、UV、材质路径和透明度。

`build_player_entries.py` 的放映室演出行可设 `held`、`hat` 和 `partner`。`held.mesh` 取运行道具编号，`joint` 取 `mouth`（嘴）或 `item`（当前片段的 `props.item` 握点）。`hat.mesh` 取运行帽子编号，`form` 取 `hat_vessel.json` 中有尺寸倍率的形态，`damage` 为游戏破损等级（0 完整、1 磨损、2 撕裂、3 拼接）。并排蹭的主角播放 `snuggle_left`，`partner` 用 `model`、`clip`（`snuggle_right`）和相对尺寸 `scale` 指定另一侧。两只同高同向，按游戏同一个 tick 取姿态；核心逐帧解析脸颊间距，并让松散部位避开对方的侧面。

双演员演出可在主角和 `partner` 上填写同一组节拍长度与各自的 `steps`。主角每步的 `stance` 指向递喂、蹭脸、绕后或压制的站位规则。播放器把两只当前的片段和站位阶段送给姿态核心，接触距离和前倾使用游戏计算。

`<py> scripts/preview.py inbox add <ID> --title <标题> --decision <决定>` 搭配 `--entry <条目编号>` 登记放映室的纯外观条目，搭配 `--url ../<主题>/index.html` 登记专项页或试玩指引。独立纯外观页面可加 `--look-only` 显示审阅按钮；`--kind motion|art` 指定类别（缺省按链接与编号推断，无法归类的算美术；动作与美术类显示“通过/不通过”，不通过时可勾选原因并写说明）。`--kind decision --questions-json <文件>` 登记“要你决定”卡片（`--url` 可选，供卡片上的“打开预览”）：文件为 `[{"q": "问题", "options": ["选项一", "选项二"], "recommended": 0}]`，每题 2–4 个选项，`recommended` 标出的选项排在最前并注“（推荐）”；卡片列出编号问题、选项按钮与备注框，点击选项即写入 `decision.<ID>.<题号>` 的结论（所选选项文本与备注），页面显示每题最新选择并在全部答完后变灰。`--kind playtest --scene <场景ID> --title <标题> --decision <看点>` 把场景手动列进“试玩”区，与游戏内待看行使用同一套通过／不通过控件，编号同为 `playtest.<场景ID>.<运行包提交前 9 位>`（运行包从页面加载时的 `/playtest` 读取），已在游戏内待看列表中的场景只显示一次。页面顶部的“试玩（游戏内待看）”区不走登记：`playtest.js` 在加载时向 `serve_review.py` 的 `GET /playtest`（即 `playtest_list.menu_payload`，读当前待办与已装运行包）取与游戏内相同的行（按场地分组，顺序同游戏内待看页；“新”以最近一次不同运行包的试玩会话为起点），每行带通过／不通过控件，编号为 `playtest.<场景ID>.<运行包提交前 9 位>`，记录带场景名 `title`；运行包更新后旧版本的结论不再显示为当前状态。审阅页每 5 秒及切回标签页时重读 `/verdicts`，其他标签页的结论自动同步。`inbox remove <ID>` 移除已处理的条目，`verdicts` 先按条目、题号、所选选项与备注列出决定答案，再以 JSON 输出每个条目的最新审阅结果（verdict、reasons、note、ts，试玩区另有 title，决定项为 choice）。

总入口调用 `build_preview_library.py` 生成物品缩略图及物品、模型、试玩场景索引 `library.json`。`preview_block_model.py` 渲染原生方块元素，`preview_inventory.py` 从 Java 注册与运行引用识别当前物品。分类与资源缺口写到 `.local/reports/preview-library.json`。

`asset_export_checks.py` 是各导出器 `--check` 共用的只读比较库（生活、家庭、家油照料与周边）。普通 JSON 仅容忍 LF／CRLF 差异，仍核对字段顺序、空格与结尾换行；PNG 检查按字节比较，生成器仅在格式、模式、尺寸和像素完全一致时复用现有编码。三个道具包的网格生成器仅复用符号零（`-0.0`／`0.0`）等值的既有表示；其 Blockbench 模型按 JSON 内容比较，仅容忍顶点坐标不超过 `1e-15` 的计算尾差和内嵌 PNG 的等价编码。草麦食盆先核对预览图集裁切像素，再复用所选原始调色板字节。生活口部数据从圆润选用网格重新推导并对照选用记录；遗体物品模型从 `art/props/house-care/yukkuri_remains.item.json` 复制当前渲染配置。

跨平台模型指纹通过 `runtime_model_fingerprint.py` 比较原始、LF 和 CRLF 三种字节表示；Java 客户端使用相同的 `ModelFingerprint` 规则。只容忍换行转换，不忽略模型数值、空格、字段顺序或结尾换行的变化。保留已有导出指纹，避免仅因跨平台检出而更换存档中的表面标识。

导出器写入受 Git 跟踪的 JSON、脚本和页面时，按 `.gitattributes` 显式写 UTF-8 和 LF。Python 文本写入用 `newline='\n'`，沿用各导出器已有的序列化格式。

`verify_puff_motion.cjs` 检查整身鼓腮：每种形态鼓腮为只驱动根骨骼的2.8秒循环且首尾回到静止、不再带脸颊形变与包络、鼓起幅度在预算内（豆形不拉高）、俯仰≤4°侧倾≤2°无转向、最低点不离地、表情时间线以 `cheek_puff` 收尾并让位于哭脸、完整体操段脸时间线一致。只读运行资源，离线运行。

整身鼓腮、侧弯、跳跃与体操由 `export_motion_corrections.py` 从动作配方和当前骨架生成动作覆盖资源，并生成各形态的 `cheek_puff.png`。默认按片段缓存编译、辫子跟随与辫节传播；缓存键包含配方项及其 base／镜像依赖、共享参数、所属模型与位置适配、表情文件名和编译代码／外部几何指纹，持物交接校验另含持物尺寸与两种起始持物姿态。缓存位于当前工作树 `.local/cache/motion-compile/`，可直接删除；输入或缓存内容指纹不符即重编。缓存读写被短暂占用（如杀毒软件锁定新文件）时重试几次，仍失败则按未命中处理、跳过写入并在统计行报告写入失败数，不影响导出。`--check` 复用未变片段、重编变化输入，并核对完整输出文件 SHA-256 与贴图，不写运行资源或来源清单（可填充本地缓存）。`--full` 忽略缓存重编全部，也可由 `export.py --full` 传入。`--only id,... --trial 目录` 把试验结果写到指定目录而不碰运行资源。替换基础模型后重新执行；`--update-only id,...` 只重建这些形态并保留其他形态的已选片段，可与 `--check` 合用。工具自查：`<py> scripts/test_motion_compile_cache.py`；加 `--integration` 在 `.local/tmp/` 隔离副本中运行全量基线、单片段／位置适配改动的字节对比、耗时与损坏缓存反例（耗时较长）。`verify_motion_corrections.cjs` 检查地面接触、挂接一致性、跳跃高度及表情时段（鼓腮按2.8秒），并离线生成前后对比与动图，不操作浏览器。见[当前动作适配](../art/source/motion-corrections/README.md)。

根目录 `打开待你查看.cmd` 用同一服务直接打开「待你查看」页（`start_review.ps1 -Page .local/previews/inbox/index.html`）。素材集中检查使用 `build_review_catalog.py` 从当前运行资源生成模型／声音索引，`start_review.ps1` 启动仅监听本机的放映室服务；`-NoOpen` 只启动服务并输出地址，不打开浏览器。`stop_review.ps1` 按进程记录停止该服务。`node scripts/verify_review.cjs` 通过命令行验证动作数据并生成模型缩略图，不操作浏览器或游戏；Python 需有 Pillow，可用 `REVIEW_PYTHON` 指定解释器。检查数据写入 `.local/reports/model-review/`，联系表写入 `.local/previews/model-review/`，缩略图写入 `.local/previews/models/thumbs/`。入口见[演出放映室](../preview/README.md)。

灵梦稀毛／歪脸的定向导出为 `export_reimu_deficient_rounded.py`，复用现有不足形态圆润生成逻辑。当前运行模型统一用 `build_preview_hub.py --render` 离线预览。`preview_reimu_deficient.py`／`preview_marisa_deficient.py` 保留源、快照、运行资源指纹与动作采样检查，使用 Python、Pillow、numpy 与 Node.js，预览写入 `.local/previews/<reimu|marisa>-deficient-rounded/`，报告写入 `.local/reports/` 下同名主题目录；运行后重建预览总入口。通用预览不替代这些专项检查。来源见[制作包](../standards/yukkuri-library/subspecies/deficient/rounded-reimu/README.md)。

`verify_marisa_deficient_browser.cjs`、`verify_rounded_browser.cjs`、`verify_hat_interactions.cjs` 是历史浏览器自动化工具，不是当前 Agent 的检查入口；按根 AGENTS.md，不执行这些脚本。交互页面效果由用户手工查看。

### 试玩场生成与场景登记

人工试玩当前使用[油库里试玩场](../docs/features/museum.md#试玩场与动作博物馆)：`build_museum_full.py --install` 现场生成全新世界（数据包加种子 `level.dat` 的元数据）到 `.local/experimental-map/museum`，整体替换，不做原地修补；各开放场地的地形在 `museum_fields.py`（加工所场地的机械方块与吊臂任务在 `museum_plant_slice.py`），场景定义拆在 `scripts/museum_scenarios_parts/` 并由 `museum_scenarios.py` 作为门面统一导出，生成真实个体的词汇在 `museum_dsl.py`，动作名与查看菜单目录在 `src/main/resources/assets/mcyukkuri/yukkuri_presentation/viewer_catalog.json`（`museum_actions.py` 读取同一份）；需要 Python 3.11+、nbtlib。`--catalog` 另外生成完整动作适配清单。根目录 `启动动作博物馆.cmd`（唯一的试玩启动入口，文件名沿用）调用 `launch_museum.ps1`：世界缺失或生成器改动时先生成，再用已有 CI 运行产物启动，不编译。`-Resume` 保留旧世界，缺少场景菜单函数时须用 `-Fresh` 重建；运行模组比数据包旧时，进图会大字提示“运行模组过旧”。`check_museum_pack.py` 离线核对数据包里的每条命令与函数引用、场地布局、菜单函数与场景观察点，`render_museum_map.py` 画俯视布局图。场景编号登记在 `museum_scene_numbers.json`：场地代码（如 `PD`）加两位序号，菜单、聊天标题、导览书、预览库和试玩清单都显示同一个 `PD-03`；改场景名、增删或重排场景都不改已有编号，登记表只按场地在末尾追加，`museum_scenarios.py` 在缺号、重号或改动已有编号时直接失败。其他输出目录约束见[试玩场景](../docs/roles/coder.md#2-演出与试玩场景)。

### 各模块导出与校验脚本

圆润体型与灵胖发育的资源导出使用 `export_rounded_runtime.py`、`rounded_wound_surface.cjs`、`export_rounded_attachments.py`、`export_badges.py --mounts-only` 和 `export_family_assets.py`；按受影响的资源选择，不要求逐个执行。`export_rounded_attachments.py` 只写自己名下的 `accessory_*` 与 `rounded-index.json` 条目，其他导出器的条目保留；`art/props/family-life/recipe.json` 只在内容变化时按原排版局部改写。束具仍由标准库 `drafts/operation-tools/build.py` 生成。`build_rounded_preview.py` 将专项预览模板写入 `.local/previews/rounded-runtime/`，只服务专项预览依赖，不作为当前通用预览入口。来源见[圆润运行包](../art/source/rounded-runtime/README.md)。

接触器具的制作与导出入口为 `standards/yukkuri-library/drafts/operation-tools/build.py`。它从参数配方及所选角色表面制作器具、固定带、铁箱和培养瓶，同步可编辑模型、接入快照、运行资源、配方与指纹；`--check` 只核对导出。确认状态见制作源登记。

| 脚本 | 输入与用途 | 执行边界 |
| --- | --- | --- |
| `export_predator_assets.py` | 从捕食种配方导出的模型同步两种实体快照、256 图集、19+4 动作与来源登记 | 只导蕾米莉亚、弗兰，不替换现有七种；按元素自带骨骼绑定，骨架分组或顶点数与制作源元素不符即失败；`--check` 只读核对同一批输出，不写文件 |
| `preview_predators.py` | 生成两种运行数据交互预览和八视图拼图 | 使用实际导出网格离线渲染，不启动游戏 |
| `check_render_orientation.cjs` | 用魔理沙的单辫、非对称贴图及遮挡样例核对共用预览相机 | Node 只读检查，不启动浏览器或游戏 |
| `settlement_site_preview.py` | 用本机 JDK 编译模组源码与 `settlement_site_preview/SiteDump.java`，由真实的 `SitePlanner`／`SiteBuilder` 在内存里的合成坡地／平地上建出各适居群系的小群与村，镜像 `NaturalShelter.survey` 逐洞勘测并检查空地到洞口、嗯嗯坑的可达（`--seeds N`），出等轴预览 | 不用 Gradle、不启动游戏；需要主检出的 `.local/tools/java`、`build/moddev/artifacts` 合并 jar 与 `.local/gradle-home`；专项预览写入 `.local/previews/wild-settlements/`，需更新时单独运行此脚本 |
| `export_predator_language.py` | 增量合并捕食种专属语言、生成蛋模型和低权重森林生成规则 | 保留其他任务语言键 |
| `export_wound_surfaces.cjs` | 读取七种当前运行角色与选定 R3.1 源，导出外皮细分、五官挂接、骨架、动作及材质；记录来源指纹；`--check` 只读核对每份伤口的来源指纹与当前运行模型一致，`--ids=` 限定角色，圆润体型由 `rounded_wound_surface.cjs` 管理 | 写 `yukkuri_wounds/` 与伤口适配包，不修改标准角色源，不启动游戏 |
| `verify_wound_runtime.py` | 核对全部伤口与动作骨架；核对伤口源与输出指纹、有限数值及共点权重一致性，可传角色 ID 限定后者范围 | 只读，不启动游戏 |
| `export_human_world.py` | 从制作源同步商店、三类工厂、生成规则、五套服装、原创机台与商品、生成蛋及中英语言；`--check` 核对指纹 | 默认写本模块资源与登记；检查只读，不启动游戏 |
| `catalogue_hakkei_dialogue.py` | 只读原版八景 U 角色 CSV 与 ModLab 翻译／新增 TSV，生成分离的对白检索与来源指纹 | 写 `art/dialogue/native-u/`，不写来源游戏和运行资源 |
| `build_aquestalk_dialogue.py` | 读取选句与配方，调用本机 AquesTalkPlayer，逐条输出 WAV／OGG、发音符号及试听页，并按原版或原创标注 | Windows 本机制作；`--work-directory` 隔离工具副本，匹配文本、参数和指纹时复用录音；`--ids-json` 只做指定条目；不打包程序、字典或 DLL |
| `export_dialogue.py` | 核对原句／原创来源与录音文本，导出台词、语言资源、OGG、时长及声音索引，保留其他任务条目 | 默认写运行资源；`--stage` 先导出到指定待核对目录；`--check` 只读检查，不启动游戏 |
| `check_speech_corpus.py` | 检查分轴语料的 JSON、必填字段、ID、物种与全部现有情境事件映射 | `--check` 只读；语料尚未接入对白生成器，不写现有选句或运行资源 |
| `check_dialogue_live.py` | 找出没有任何 Java 调用处能播的台词事件：生成目录里的事件须在 `src/main/java`（`NativeDialogue` 的优先级表不算）以字符串出现，或由说话行上的拼接前缀、`dialogue` 包里的字符串常量拼出 | `--check` 只读，有死事件即非零；`pkg.py land` 在改了 Java 或台词时自动运行；死事件经台词导出脚本删除台词与配音，或接回调用处 |
| `export_runtime_models.py` | 旧七模型批量接入配方；当前圆润选用存在时拒绝执行，避免覆盖模型 | 当前圆润形态用 `export_rounded_runtime.py`；家油定向导出仍复用其函数，见对应制作包 |
| `runtime_house_interactions.py` | 供模型导出器调用；制作家油俯身夹取、短辫持物、放下与蠕动曲线，登记辫梢挂点 | 无独立启动入口，不改标准造型 |
| `runtime_waddle.py` | 供模型导出器调用；将家油走动适配至实际连续身体截面，增强五种普通角色的油菊摆动 | 不写文件，不改标准造型，保留 1.2 秒周期 |
| `runtime_animation.py` | 供模型导出器调用；按游戏矩阵采样并生成帕秋莉长发接地骨骼与混合绑定 | 无独立启动入口，不改标准造型 |
| `runtime_preview.py` | 供模型导出器调用，也可单独运行；用 `art/source/standard-runtime/` 的快照与贴图生成浏览器预览数据 | 只读快照，只写 `.local/previews/standard-runtime/`，不入库 |
| `export_badges.py` | 从徽章挂点配方及当前饰物几何导出挂接数据、手册配方和语言；稀有形态沿用其基础形态的挂点（被炉魔理沙用自身帽檐），`--check` 核对一致性 | 默认写游戏资源；检查模式只读 |
| `export_living_assets.py` | 从生活设施配方及圆润选用网格导出当前归属的方块状态、材质与嘴部表现数据，更新来源指纹；`--check` 检查现有导出 | 周边模型交给周边导出器；默认写资源与来源登记，检查模式只读，不启动游戏 |
| `export_family_assets.py` | 从生命周期和家庭配方导出共用茎形、挂接与成长参数；`--check` 核对指纹 | 只写游戏适配资源，不覆盖角色标准 |
| `export_house_assets.py` | 从家油照料配方与遗体物品渲染配置选用源导出当前归属的方块状态、物品、合成和来源；`--check` 核对导出 | 默认写资源，检查模式只读 |
| `export_peripheral_assets.py` | 从周边固定快照导出静态网格、贴图、物品／方块调度和合成，记录输入输出指纹；`--check` 核对导出 | 只读取所选快照，不改变标准确认；草麦引用原版贴图资源位置 |
| `export_pet_goods_icons.py` | 把 `art/props/pet-goods/` 的三张 16×16 宠物照料图标（糖粒、布丁、襁褓布）导出到 `textures/item/`，并把 `wear.py` 画的贴身穿戴贴图（襁褓叶片、边缘、布纹与牵引绳绳纹）导出到 `textures/misc/`；写 `art/props/pet-goods/provenance.json`；`--check` 核对 | 只读快照；默认写资源与来源登记，检查模式只读 |
| `export_item_icons.py` | 把 `art/props/item-icons/` 的 16×16 物品栏图标（立体道具类的玩具、设施、药品与照料用品）导出到 `textures/item/`，并写只用于物品栏的 `models/item/icon/<ID>.json`（`client/ItemIcons` 只在物品栏格子里换成它），写 `art/props/item-icons/provenance.json`；`--check` 核对，并拒绝没有快照的图标模型 | 只读快照；默认写资源与来源登记，检查模式只读 |

标准素材包的制作和局部导出脚本保留在 `standards/yukkuri-library/` 内，见其 [目录约定](../standards/yukkuri-library/AGENTS.md)。不要把有相对路径依赖的包内脚本移到这里。

新增脚本须说明输入、输出、是否写文件及适用环境。临时脚本放项目内 `.local/`；可复用后再整理为正式入口。所有脚本遵守根目录 [AGENTS.md](../AGENTS.md) 的本机执行限制。

亚种与先天形态入口，详见[实现说明](../docs/features/species-and-body.md#种族与亚种)：

| 脚本 | 用途与写入边界 |
| --- | --- |
| `export_subspecies.py` | 读取已选螺壳／多毛源与不足形态配方，生成八套模型、快照、口部数据、帽船和螺壳道具；`--stage` 只写源与快照，默认同步自身运行资源；`--textures-only` 只补表情导出，`--check-textures` 只读核对128图覆盖、解码、尺寸和来源指纹；需 Python/Pillow |
| `export_subspecies_wounds.cjs` | 读取八套实际运行几何与既有受伤表面算法，仅重建对应受伤表面和指纹；需 Node.js |
| `preview_subspecies.py` | 从当前运行三角面和贴图生成离线交互页、六角度拼图与40幅生态表情图；需 Python/Pillow 和现有 Node.js，不启动游戏 |

日常生态入口：`export_ecology_expressions.py` 按标准库 `expressions/runtime.json` 导出全部认可表情（共享辅助模块 `runtime_face_library.py`），保留已选贴图来源，补齐其他贴图与几何补丁；已烘焙预设按制作源记录的几何输入指纹复用权威补丁，输入变化的草稿从共享源网格按同一烘焙规则重算，新预设与身体构建器、库导出同步工具共用 `expression_geometry.py` 的偏移规则；模型清单和目录动作清单在该数据中维护，双帧逐帧时长（`frame_ticks`，B 帧为 `frame_of`）与渲染器开口脸（`open_mouth`）在 `expressions/registry.json` 维护，不再有表情别名；`check_face_registry.py`（并入 `--check`）核对登记、预设、贴图与全部发出点。新增标准表情时先 `--bases` 只写基底模型的贴图，重建稀有形态（`export.py --family source:standards/yukkuri-library/subspecies/rare-forms/build.py --family rare-forms`）后再完整导出。`--check` 同时调用 `face_usage.py`／`FaceUsage.java`：使用本机 JDK 的语法树收集表情调用（表情取调用所匹配重载的第一个字符串参数）、字符串返回的表情提供者及其局部变量／参数转发，另读全部运行片段的 `expression_spans`，要求每个发出 ID 在全部模型上均可选或显式映射，并有对应贴图；缺失时报 ID、模型及来源。该检查不推断物种可达性，包含被覆盖片段与条件分支，任意外部输入仍由客户端未知 ID 报错处理。`build_ecology_audio.py` 制作原创短哼唱，二者支持只读 `--check`。`preview.py kit` 生成表情使用统计和运行资源实绘，表情从实时播放器的模型页选择。`preview.py strip --face <ID>` 可指定运行表情并按逐帧时长播放 A/B 帧。说明见[日常生态](../docs/features/care-and-life.md#日常生态)。

头饰与头发位置适配由 `export_placement_fit.cjs` 从[制作源](../standards/yukkuri-library/presentation/placement-fit/README.md)和当前运行模型导出 `yukkuri_presentation/placement_fit.json` 与来源清单；稀有形态沿用其基础形态的适配，部件索引按自身模型重映射。`--check` 只核对，`--only id,... --out 文件` 写试验结果；`--update-only id,...` 只更新这些模型并保留其他适配。基础模型不改写。`placement_fit.py` 是 Python 导出器共用的拼接规则：`export_motion_corrections.py`（鼓腮）与 `export_hat_interactions.py`（脱帽、帽托和幼油尺寸）都读取拼接后的网格。`verify_placement_fit.cjs` 检查头饰透穿、头发进入身体、五官遮挡、蝴蝶结贴合与地面，并输出前后对比、脱帽、动作和未改形态预览；`--checks-only` 不渲染。只做离线计算与渲染，不操作界面或游戏。见[游戏适配](../art/source/placement-fit/README.md)。

### Wiki参考库与抓取工具

Wiki 漫画参考使用 `wiki_reference_library.py`（Python 3.10+、Pillow）：`fetch` 读取 `wiki/art-references/sources.json`，从登记的公开作品正文保存原图与来源清单；缓存、失败记录放 `.local/reference/wiki-manga/`。`check` 离线只读核对解码、尺寸、哈希和文件登记；`catalog` 从已核读 manifest 生成逐作品 Markdown 目录；`sheets` 只在 `.local/` 生成联系表。它不操作浏览器、不登录站点、不绕过证书验证，不写游戏资源。详见[参考库维护](../wiki/art-references/README.md#出处索引)。

E-Hentai 补充库使用 `wiki_ehentai_reference.py`（Python 3.10+、Pillow）：`fetch` 读取 `wiki/art-references/ehentai/sources.json`，按登记上限与实际公开图页链接增量保存图片及 manifest；网页缓存和总览放 `.local/reference/ehentai/`。`check` 离线只读核对登记、解码、尺寸和 SHA-256；`catalog` 生成该子库作品目录；`sheets` 生成临时总览。只保存站点图页提供的版本，不承诺作者母版；不使用登录凭据、浏览器自动化、付费下载或访问限制绕过。选页须在图集首页已经观察到，新页默认未核读。详见[补充库维护](../wiki/art-references/ehentai/README.md#来源登记)。

社区 Wiki 抓取使用 `wiki_fandom.py`（Python 3.10+、标准库）：`fetch` 通过公开 MediaWiki API（`list=categorymembers`、`action=parse&prop=wikitext`）把 Category:Pet Yukkuri、Places、Meta、Memes、Behavior、Biology 的页面源码、图片文件名与说明文字缓存到 `.local/fandom/`（不入库），每请求间隔一秒、已存在页面直接跳过，`--refresh` 强制重取；`list` 列出缓存状态，`show` 打印页面源码（`--page` 指定页名），`check` 离线只读核对缓存与 `wiki/hakkei-reference/sources-fandom.md` 的登记：每个缓存页面恰好登记一次，每个登记过的收录地点文件存在且引用该 F 编号。站点图片在 Cloudflare 质询后面，脚本只从页面源码登记文件名与说明，不请求图片、不绕过质询。见[fandom 条目来源](../wiki/hakkei-reference/sources-fandom.md)。`python scripts/test_wiki_fandom.py` 离线回归 `show` 的跨分类页面归属。

游戏参考分类使用 `wiki_reference_topics.py build/check`：以 `wiki/reference-library/game-annotations.json` 的逐图实体、情景、情绪、制作目标、画格和用途为主，合并图片 manifest 与小说阅读卡。生成四个交叉索引、兼容旧主题的页面、精选清单与离线筛选器；页面模板为 `wiki_reference_gallery.html`。默认显示已写明用途的游戏图片，精选优先，可组合筛选实体／情景／情绪／目标与画风。检查实体范围、所有存图的用途或队列状态、实际文件哈希和生成一致性。`quality-selection.json` 只提供辅助质量标签。两个抓取器均跳过 `collect: false` 来源；E-Hentai 的 `fetch --source` 若显式请求停采来源会在联网前拒绝。见[游戏参考库](../wiki/reference-library/README.md)。

全 Wiki 图片使用 `wiki_image_tags.py run`（Python 3.10+、Pillow、可调用的 pi Kimi 视觉模型）逐图分类：固定提示词沿用四个人工索引轴，并补行为动作与形象细节；结果校验后写回 `classifications.json`，SHA-256 不变即跳过，每图原子保存、无效回答重试一次，并用进程锁阻止并发写入；可用 `--workers`、`--delay`、`--limit` 和 `--path` 控制批次，中断后原命令续跑。`summary` 输出数量与分类汇总，`check` 离线核对全部文件、哈希和标签。人工确认的删除计划用 `apply-deletions --plan <JSON>` 同步清单、注释与精选记录，再运行两个作品目录生成器及 `wiki_reference_topics.py build`；不要用模型候选直接删图。
