# 演出数据

`moments.json` 保存演出组装件。`moments` 的每行有 `loop` 与有序 `steps`；每步填写 `clip`、`intensity`、`tempo`、`faces`（`[步内秒数, 表情 ID]`），可选 `emote`、原版简单粒子的 `particle`、原版声音的 `sound`。时长由片段长度除以 `tempo` 得到。幅度作用于平移、原地跳动、偏航及缩放相对默认姿势的变化；整体俯仰与横滚合计限制为 12°。

`behaviors`、`reactions`、`groups` 把现有语义 ID 映射到演出行；`conditions` 是身体状态优先表情，`predator_faces` 保留捕食种的显式表情映射。`face_condition` 支持移动状态与如厕急迫状态，`condition_face` 为条件成立时的表情。空表情序列沿用当前身体状态与片段表情。

`families` 给每个情绪族一个默认脸与默认行（`face`、`default`）；`performances` 把语义 ID 按固定事实词表选到演出行：事实为 `stage`（成长阶段）、`state`（身体状态）、`band`（数值档）、`witnessed`（目击）、`relation`（关系）与 `capability`（能力标签），按 `when` 顺序取第一条匹配，最后一条不带 `when`，任何事实组合都有行。被语义 ID 选中的行可写 `hold`（停留档 `SHORT`／`MEDIUM`／`LONG`）、`lean`（哪几项性格数值、各按什么权重把停留放在档位范围内的哪一点）与 `bound`（覆盖当时正显示的别的脸）；`loop` 行的反应停留取个人档位。`lean` 是“数值名→权重”的映射（`attachment`、`self_control`、`boldness`、`friendliness`，以 50 为中点），不写时按脸的情绪族公式。行的 `lean` 覆盖同一档位下个体自己的停留长短，行选择本身只用 `when`。导出时另写 `clip_bases`：片段的共享回退动作。

运行 `scripts/export_moments.py` 导出（同时导出 `holds.json`），`--check` 只检查引用及导出一致性。表情复用既有全模型覆盖检查。运行 `scripts/preview.py moment wet_relief` 生成实时播放链接，`--decision <问题>` 登记待查看。用 `scripts/preview.py kit` 查看动作、表情、演出行与符号目录。启动服务和查看演出的方法见[放映室说明](../../../preview/README.md)。

符号显示规则见[日常生态](../../../docs/features/care-and-life.md#日常生态)。粒子与声音在服务端步开始时触发。演出只观察既有行为，不决定实际移动或行为成功。

## 原子与装配

演出由几种原子装配而成，每种只在一处定义：脸在 `../expressions/registry.json`（`family` 情绪族、`situation` 身体情境、`rung` 梯子档位；B 帧跟随 A 帧、不另写），动作片段的长度、循环与标记点只由片段数据给出（`YukkuriAction` 不存时长与循环，读 `ClipMarkers`），片段能力门 `requires` 与回退 `base` 在 lore 配方里（见[世界观动作](../motions/variants/lore/README.md#制作与导出)），脸的停留三档范围与平静回落窗口在 `holds.json`（`FaceTier` 读它，Java 不写档位数字），覆盖级别在 `coverage.json`。装配（演出行）把片段、tempo、幅度、脸时间线与提示排成步骤，并写停留档、`lean` 与覆盖；代码只表达“什么情绪族、什么情境”和当时的事实，不写脸、片段、时长或档位的字面量。统一入口 `Performances.play(身体, 语义 ID, 事实)` 按事实词表选行并播放；事实可附一个可选的台词结果回调，演出自己的台词真正说出（或确定说不出）时报告一次；形态缺少片段时依次退到片段的 `base`、族的默认行、idle 与族默认脸，目前只记一条 `presentation_fallback` 日志，不改变可见表现。

覆盖按形态分级（用户 12-07 裁决）：完整形态要能播放自己能请求的每一行；家油与缩减体型（稀毛、歪脸、豆形）只要求共享基础动作与情绪族默认行，其余走回退链、不算缺口；水生专属动作只要求水生形态，其他形态不请求（由行为层判定）。`scripts/check_presentation.py --check` 检查脸的 family／rung 与 Java 情绪表一致、无完全相同的脸、`requires`／`base`、各形态片段与标签一致、语义 ID 的选择器可达（每个 ID 都有字面量调用、每个调用都有数据、每个 ID 以无 `when` 的末行收尾）、这三级覆盖和身体状态覆盖表，`--report` 打印各级数字；Java 侧 `check_architecture.py --only presentation-literal` 阻止共享层以外新增脸、tick、档位字面量，基线都在 `scripts/presentation_unified_allow.json`，只减不增。

身体状态覆盖表 `state_overrides.json` 是整段替换层（僵硬、发作、被按住、溺水、疼痛等）的唯一归属：每个状态写 `face`（水生形态可另写 `aquatic_face`）、可选的 `clip`、在仲裁器链条中的 `priority`（文件内严格上升）与 `bypass`（是否豁免 `FaceGate`），可选 `forms` 写能处于该状态的覆盖级别；`clip_faces` 是没有自带脸时间线的片段在回退帧使用的脸。运行副本是 `/assets/mcyukkuri/yukkuri_presentation/state_overrides.json`，由 `StateOverrides` 读取；`PresentationArbiter` 只写状态 ID，不写这些状态的脸或片段字面量。`scripts/check_presentation.py --check` 校验每个状态脸与回退脸在注册表内且是所处级别形态的可选表情，每个状态片段在能处于该状态的形态上存在。

## 命名

每个表情、动作片段、演出行、演出入口、放映室组合，以及情绪族、身体情境、表情来源、动作族、动作分级、演出行类别、停留档、提示符号、能力标签、覆盖级，都只有一个中文名和一句中文说明，只写在 `names.json`（`类型 -> 编号 -> [名称, 说明]`）。素材关系目录、Wiki 与放映室条目标题都从这里取名；内部编号只作灰色小字，改名不改编号。表情预设、世界观配方与游戏内查看菜单里的旧标签与这里不同时，以这里为准，差异列在素材关系目录的待办里。

- 名称只用中文（不含拉丁字母），同类不重名；说明一句话，必须写到的编号放进反引号。
- 表情：写脸本身（眼、嘴、泪、腮红），二至六字，不写情绪族名（族由页面上的颜色与族字段给出）；双帧脸的第二帧随第一帧，不另起名。
- 动作片段：动词开头，写身体做什么，二至八字；情绪类片段也要写出身体动作（如“受惊后缩”“垂头低落”），只给某种身体的片段才加主体前缀（家油、捕食种、帽船）。
- 演出行：写玩家看到的情境与反应，三至十字；身体状态行以“状态：”开头，兜底行以“兜底：”开头，情绪族默认行写“某族默认”，同一族按停留档分出的行在括号里注短、中、长。
- 演出入口：写“情绪族：情境”（如“惊吓：船身摇晃”）。
- 小原子（族、情境、档、符号、标签、覆盖级）用二至六字的名词。

新增编号时同一提交在 `names.json` 补上名称与说明；`scripts/asset_index.py --check` 在缺名、重名、名称带字母、表里有已删编号或悬空引用时失败，用法见[脚本说明](../../../scripts/README.md#追踪与冒烟观察)。
