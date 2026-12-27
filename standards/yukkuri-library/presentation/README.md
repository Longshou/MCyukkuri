# 演出数据

`moments.json` 保存演出组装件。`moments` 的每行有 `loop` 与有序 `steps`；每步填写 `clip`、`intensity`、`tempo`、`faces`（`[步内秒数, 表情 ID]`），可选 `emote`、原版简单粒子的 `particle`、原版声音的 `sound`。时长由片段长度除以 `tempo` 得到。幅度作用于平移、原地跳动、偏航及缩放相对默认姿势的变化；整体俯仰与横滚合计限制为 12°。

`behaviors`、`reactions`、`groups` 把现有语义 ID 映射到演出行；`conditions` 是身体状态优先表情，`predator_faces` 保留捕食种的显式表情映射。`face_condition` 支持移动状态与如厕急迫状态，`condition_face` 为条件成立时的表情。空表情序列沿用当前身体状态与片段表情。

`families` 给每个情绪族一个默认脸与默认行（`face`、`default`）；`performances` 把语义 ID 按固定事实词表选到演出行：事实为 `stage`（成长阶段）、`state`（身体状态）、`band`（数值档）、`witnessed`（目击）、`relation`（关系）与 `capability`（能力标签），按 `when` 顺序取第一条匹配，最后一条不带 `when`，任何事实组合都有行。被语义 ID 选中的行可写 `hold`（停留档 `SHORT`／`MEDIUM`／`LONG`）、`lean`（哪几项性格数值、各按什么权重把停留放在档位范围内的哪一点）与 `bound`（覆盖当时正显示的别的脸）；`loop` 行的反应停留取个人档位。`lean` 是“数值名→权重”的映射（`attachment`、`self_control`、`boldness`、`friendliness`，以 50 为中点），不写时按脸的情绪族公式。行的 `lean` 覆盖同一档位下个体自己的停留长短，行选择本身只用 `when`。导出时另写 `clip_bases`：片段的共享回退动作。

运行 `scripts/export_moments.py` 导出（同时导出 `holds.json`），`--check` 只检查引用及导出一致性。表情复用既有全模型覆盖检查。运行 `scripts/preview.py moment wet_relief` 生成实时播放链接，`--decision <问题>` 登记待查看。用 `scripts/preview.py kit` 查看动作、表情、演出行与符号目录。启动服务和查看演出的方法见[放映室说明](../../../preview/README.md)。

符号显示规则见[日常生态](../../../docs/features/care-and-life.md#日常生态)。粒子与声音在服务端步开始时触发。演出只观察既有行为，不决定实际移动或行为成功。

## 原子与装配

演出由几种原子装配而成，每种只在一处定义（四层模型与分类见[组装模型](#组装模型)）：脸在 `../expressions/registry.json`（`family` 情绪族、`tags` 含义标签、`intensity` 强度、`situation` 身体情境、`rung` 梯子档位；B 帧跟随 A 帧、不另写），动作片段的长度、循环与标记点只由片段数据给出（`YukkuriAction` 不存时长与循环，读 `ClipMarkers`），片段能力门 `requires` 与回退 `base` 在 lore 配方里（见[世界观动作](../motions/variants/lore/README.md#制作与导出)），脸的停留三档范围、受击脸与受惊一哆嗦的时长在 `holds.json`（`FaceRules` 读它，Java 不写档位数字），覆盖级别在 `coverage.json`。装配（演出行）把片段、tempo、幅度、脸时间线与提示排成步骤，并写停留档、`lean` 与覆盖；代码只表达“什么情绪族、什么情境”和当时的事实，不写脸、片段、时长或档位的字面量。统一入口 `Performances.play(身体, 语义 ID, 事实)` 按事实词表选行并播放；事实可附一个可选的台词结果回调，演出自己的台词真正说出（或确定说不出）时报告一次；形态缺少片段时依次退到片段的 `base`、族的默认行、idle 与族默认脸，目前只记一条 `presentation_fallback` 日志，不改变可见表现。

覆盖按形态分级（用户 12-07 裁决）：完整形态要能播放自己能请求的每一行；家油与缩减体型（稀毛、歪脸、豆形）只要求共享基础动作与情绪族默认行，其余走回退链、不算缺口；水生专属动作只要求水生形态，其他形态不请求（由行为层判定）。

- `scripts/check_presentation.py --check` 是唯一的演出检查（门禁 `presentation`，没有基线，每条规则都在零）：表情注册表与预设、认可记录、各形态贴图及全部发出点一致，脸的 family／rung 与 Java 情绪表一致，`requires`／`base`、各形态片段与标签一致，语义 ID 的选择器可达（每个 ID 都有字面量调用、每个调用都有数据、每个 ID 以无 `when` 的末行收尾），这三级覆盖和身体状态覆盖表，下文的分类闸门，以及[表情与动作适配](../FACE-MOTION.md#3-检查)的停留与眼位规则；`--report` 打印各级数字。

身体状态覆盖表 `state_overrides.json` 是整段替换层（僵硬、发作、被按住、溺水、疼痛等）的唯一归属：每个状态写 `face`（水生形态可另写 `aquatic_face`）、可选的 `clip`、在仲裁器链条中的 `priority`（文件内严格上升）与 `bypass`（是否不受心情可及范围的约束，见过渡规则），可选 `forms` 写能处于该状态的覆盖级别；`clip_faces` 是没有自带脸时间线的片段在回退帧使用的脸。

- 同一张表的 `activities` 是活动脸表：各系统声明“正在做什么”的活动 ID（`hunt.stare`、`toilet.urge`、`keepsake.carry`…）与自己的数值档 `band`（个体差异的档名），脸按 `rows` 顺序取第一条 `when.band` 相符的行，末行不带 `when`，`forms` 可写 `predator`（捕食种）；Java 经 `StateOverrides.activity(id, band)` 取脸，不写脸字面量。
- 运行副本是 `/assets/mcyukkuri/yukkuri_presentation/state_overrides.json`，由 `StateOverrides` 读取；`PresentationArbiter` 只写状态 ID，不写这些状态的脸或片段字面量。
- `scripts/check_presentation.py --check` 校验每个状态脸与回退脸在注册表内且是所处级别形态的可选表情，每个状态片段在能处于该状态的形态上存在。

## 组装模型

演出按四层组装，每层只在一处定义，下一层只引用上一层：

1. **原子动作**：不可再拆的单段身体动作（伸展、发抖、跳）。长度、循环与标记点由片段数据给出（`ClipMarkers`）；能力门 `requires` 与回退 `base` 在 lore 配方；分级、情绪适配 `fit`、专属范围 `scope`、可换脸的身体节点 `nodes`（片段自己的标记点或 `start`／`end`，循环片段只在 `start`）与可变时长 `time`（`fixed` 或 `[最短, 最长]` 秒）在 `../motions/tiers.json`。演出行写的片段与脸就是玩家看到的片段与脸，运行时不按脸换片段；脸不合片段适配类的写法由导出检查拦下（见下文分类闸门）。动作天生有适配范围（有无辫子、翅膀由 `requires` 管）。
2. **组装动作**：原子按序列或混合拼成（`../motions/composite/`，如做操）；时长由各段推出，`requires` 取各段交集，脸时间线挂在原子的节点上。
3. **脸**：`../expressions/registry.json` 一张脸一项（B 帧随 A 帧，`frame_ticks` 给出短时变化的动态效果），写 `family`、含义标签 `tags`、强度 `intensity`、可选 `situation` 与专属范围 `scope`；盲读与登记族不同的脸另记 `reads_as`（`blind` 盲读结果、读到的 `family`／`tag`／`intensity`、`verdict` 裁定与一句 `why`）：用户 12-08 定则——成系列的脸（醒来、冻僵、濒死、被按住、配对等）联系片段与情境判断，盲读错只因单张缺上下文的记 `series` 不改族；看着像多种情绪、但各处使用都说得过去的记 `acceptable` 不改族；其余按读到的情绪改登记的族／标签（同提交改 Java 情绪表与调用处，改过的不再留 `reads_as`），画面本身画坏的记 `redraw` 交美术重画（`check_presentation.py --report` 只列 `redraw`）。
4. **个体行为**＝演出行（`moments.json` 的 `moments`）：组装动作＋脸时间线＋提示，由语义 ID 按事实选中（`performances`）；每个语义 ID 写 `cause`（个体遇到了什么）、`tag`、`intensity`。一个场景由环境与一只或多只个体的行为交互构成。

分类依据各在一处：11 个情绪族与族内含义标签（每个写明含义与适合的起因 `fits` 及强度范围）在 `../expressions/registry.json` 的 `families`，与带这些标签的脸在同一文件；情绪词表 `emotions.json` 写其余的：起因 `causes`、0–4 强度刻度（与好受程度的梯子档位 `rung` 分开）、专属范围（形态如灵胖、捕食种，成长阶段，行为，性格惯用 `habitual` 与对主人 `toward_owner`）与动作情绪适配类 `motion_fit`（一段动作能承载哪些族、标签与强度；`carry` 是其他情绪可附着的最高强度，`repeat` 是单次姿势再次播放的最短间隔秒数）。专属范围是排他：形态专属的脸或片段只能出现在只有这些形态能播放的行里，Java 不写它们的字面量（范围的 `java` 列出只为这些形态运行的包）。`habitual`／`toward_owner` 是使用倾向，不是排他。

过渡规则 `transitions.json`（用户 12-16「做情绪管理的 即不会从极端情绪变成另一个极端情绪 … 用特定的数值控制」）：每个个体有两个数，好受程度 C（−1～1，与脸的 `rung` 同一刻度）与激动程度 A（0～4，与脸的 `intensity` 同一刻度），归 `mind/MindMood` 所有、由 `MindLife` 每个活跃 tick 推进一次并存档，身体冻住（`inert`）时不动。

- 每 tick 现场读一次起因（不另存副本）：正在进行的情绪过程（`EmotionCourse` 的一份拉力，起势与高峰满强度、之后均匀减到结束为零）、濒死与疼痛、逃跑与眼前的威胁、受冷、淋雨过耐受、饥饿、不安为负面拉力 N，被安抚、睡着、好吃的一餐为正面拉力 P 并加快回升；眼前有危险或疼痛时 C 朝 −N 去，否则朝 P − N（加上个体的静息点）去，A 朝四倍最强拉力去。
- 速度都是 `response` 里的区间，按个体数值连续取点（胆小、冲动、幼体跌得快，胆大走出惊吓快，没心没肺回升快，被安抚、睡着、吃到好吃的快几倍）：下跌约一两秒，自己从深低谷（−0.9）回到 0 约 30～90 秒；新的惊吓、受击、漏尿让 A 立刻升高，C 仍按自己的速度走。
- 脸的去留由 `FaceRules` 定：一拍（语义 ID 选中的演出行、反应）在开始前定一次——开场脸若要从上一张实际显示的脸跨到另一侧（`cross.exits`：笑转哭或惊、哭或惊转笑、任一侧转空洞 `vacant` 呆滞脸），或超出心情可及的范围（`response.reach`：rung 为 r 的脸要 sign(r)·C + 余量 ≥ |r|·斜率，负面脸另加 A 的份额，所以真受惊时强烈的惊惧可以立刻出现而 C 不必先变），就换用同一行由导出生成的引入变体（`行~引入`，按派生事实 `lead` 选中）：它的第一步在 idle 上按 `cross.routes` 依次显示中间脸（笑到哭：担心 `confused_small`、含泪 `teary`；哭到笑：含泪笑 `teary_smile`、小笑 `closed_smile`；到呆滞：茫然 `blank_confused`），每张 `bridge_hold` 刻，眼位跳不过去的两张之间插导出生成的眼位桥接脸，然后原样播放这一行；台词、片段、效果都从这一行开始时起，行一旦开始就不再换脸、不另存任何等待中的目标。
- 起势脸（`onset`，受惊）本身就是中间一步，直接开场；得意（`cross.resolves`：因生气所争之事赢了）不算跨极；濒死、冻僵、发作、被按住、受击时的一拍按原样播放，身体状态优先。
- 没有行的反应同样在开始时定下引入脸，作为这次反应自己的前几张脸；装饰性小表情要引入时直接不演。
- 其余背景脸（活动、情绪过程阶段、片段与组演出行的脸）在发布处：正面脸超出范围时落到最近的静息脸（`response.faces`，平常脸总可达）；要跨极时先显示 `bridge`（中性脸）直到平和的中间脸停满 `bridge_hold` 刻；已开始的脸撑满 `min_hold`（10 刻下限）；眼位跳不过去时显示导出按几何生成的眼位桥接脸（`presentation_fit.json` 的 `cross.eye`，前后两段都须通过眼位检查，例如从发颤 `cold` 转到受惊 `surprise` 时先显示平常脸 `neutral` 10 刻）；片段或组演出行的作者时间线只在开场时判断，开场脸露出后其余原样播放。
- `cross.unmeasured` 列出缺少墨迹数据的脸，`cross.unbridged` 列出找不到桥接脸的方向，`check_presentation.py --report` 可查看两份清单。
- `ladders` 是情绪过程各阶段、恢复梯子、训斥与饥饿的脸表，Java 经 `presentation_fit.json` 读取（`CourseFaces`、`HungerFace` 不写脸表），检查器要求其中的脸都在注册表里、每对相邻脸与每个引入变体都守眼位规则。
- 脸的情绪与 rung 读注册表的 `family` 与 `rung`：不在平常档（`rung` 非 0）的脸按族得情绪，平常档的脸没有情绪（混合脸除外）。

运行时：`scripts/export_moments.py` 把分类与规则导出为 `/assets/mcyukkuri/yukkuri_presentation/presentation_fit.json`（含 `response` 与按到达脸、离开族生成的 `cross.leads`），并在运行副本 `moments.json` 里给每条演出行加上它可能需要的引入变体（`lead`：开头一步为引入）。

- 作者写的即显示的：被接纳的演出行（开场脸、行时间线与其余韵）与片段原样播放。
- 片段自带的表情（如宣告新家的冷笑）跟随该步的动作时钟，先播完引入脸再从片段开头取样。
- `PresentationFit` 不按条目强度降脸、也不按脸换片段（`YukkuriSync` 的片段关口只按身体能力换：捕食种不噗咕，跳不起来的身体不播跳跃片段）。
- 引入记 `[presentation] lead semantic=… row=… lead=… comfort=… activation=…`（反应记 `lead reaction face=…`），心情跨档记 `[mind] mood band=…`，背景脸被替换记 `[presentation] fit enforced reason=<reach|cross|hold|pair> …`，单次姿势在 `repeat` 内再起则停在收尾姿势；状态读数 `mood.comfort` 显示两个数与低谷的情绪。
- 演出拍子的 `[choreo] beat= face= line=` 行（与玩具、玩耍、遭遇、天气等各自的拍子行同一做法）只记真正显示的脸：背景过渡规则替它撑着时最多等 60 刻，等脸落定再记；验证器只判显示的脸，没有“声明的脸”。
- 发布处的顺序是固定的：身体暴露状态（`exposure.damp`）压过任何笑脸；`transitions.json` 的 `onset` 起势脸只显示 `ticks`；虚弱基线无泪档 `tired.dry`（`BodyStateRules`）；台词播放中纯表情反应让位。
- 不符的照旧记 `[presentation] fit reason=<scope|cause|clip|repeat> …`，按个体与原因限频。

分类闸门：`scripts/check_presentation.py --check` 要求每张 A 帧脸、每个片段、每个语义 ID 都已分类且合乎词表，行里的脸适合所在片段的适配类，语义 ID 的开场脸有适合其起因的标签，专属的脸与片段不出现在范围外；语义 ID 选中的每条演出行的每张脸都守 `transitions.json` 的 `entry`：默认行（无 `when`）的脸不强于条目强度（按事实选中的行是该个体自己的感受，不限强度），哭脸（`entry.tears`）只给标签合起因的事，违者直接失败，由作者改数据一次修好。

- 开场脸只要求语义 ID 的某一行合起因：同一事件按个体分行（不在乎的平常脸、胆大的瞪视），其余行是该个体自己的感受。
- `--report` 打印盲读不一致的脸。

## 命名

每个表情、动作片段、演出行、演出入口、放映室组合，以及情绪族、含义标签、身体情境、表情来源、动作族、动作分级、演出行类别、停留档、提示符号、能力标签、覆盖级、起因、强度、专属范围与动作情绪适配类，都只有一个中文名和一句中文说明，写在定义这个编号的那一项的 `name` 字段（`[名称, 说明]`）：表情、情绪族与含义标签、身体情境、表情来源在 `../expressions/registry.json`（`faces`、`families` 及各族的 `tags`、`situations`、`kinds`），演出行与演出入口在 `moments.json`，动作片段、动作族、动作分级与能力标签在 `../motions/tiers.json`（`clips`、`families`、`tier_rule`、`groups`；运行模型里有、动作库不制作的片段登记在 `runtime_clips`），停留档在 `holds.json`，覆盖级在 `coverage.json`，起因、强度、专属范围与适配类在 `emotions.json`，提示符号在 `../emotes/emotes.py`，放映室组合在 `scripts/build_player_entries.py` 的 `SHOWCASES`，类型本身、演出行类别与素材关系目录自己的回退类在 `scripts/asset_index.py`；导出到游戏的运行副本不带名称。素材关系目录、Wiki 与放映室条目标题都从这里取名；内部编号只作灰色小字，改名不改编号。表情预设、世界观配方与游戏内查看菜单里的旧标签与这里不同时，以这里为准，差异列在素材关系目录的待办里。

- 名称只用中文（不含拉丁字母），同类不重名；说明一句话，必须写到的编号放进反引号。
- 表情：写脸本身（眼、嘴、泪、腮红），二至六字，不写情绪族名（族由页面上的颜色与族字段给出）；双帧脸的第二帧随第一帧，不另起名。
- 动作片段：动词开头，写身体做什么，二至八字；情绪类片段也要写出身体动作（如“受惊后缩”“垂头低落”），只给某种身体的片段才加主体前缀（家油、捕食种、帽船）。
- 演出行：写玩家看到的情境与反应，三至十字；身体状态行以“状态：”开头，兜底行以“兜底：”开头，情绪族默认行写“某族默认”，同一族按停留档分出的行在括号里注短、中、长。
- 演出入口：写“情绪族：情境”（如“惊吓：船身摇晃”）。
- 小原子（族、情境、档、符号、标签、覆盖级）用二至六字的名词。

新增编号时在它的那一项写上 `name`；`scripts/asset_index.py --check` 在缺名、重名、名称带字母或悬空引用时失败，用法见[脚本说明](../../../scripts/README.md#静态检查与资产索引)。
