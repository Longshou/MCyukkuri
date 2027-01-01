# 表情与动作适配技能

凡新做或修改动作片段（`faces`）、演出行（`moments.json`）、`presentation/expressions.json` 里的表情时间线，或给某段动作选脸的包，开工前读本页，收工前跑[检查器](#3-检查)，把新经验补进[已踩过的坑](#已踩过的坑)。选哪张脸、心情之间怎么分开见[表情体系](EXPRESSION-SYSTEM.md)；脸的含义标签与强度、动作的情绪适配类、专属范围和过渡规则（极端情绪之间须经桥接脸、强度不可越级跳入极端）的唯一归属是[组装模型](presentation/README.md#组装模型)；选脸时先查脸的标签是否适合片段的适配类与个体遇到的起因，`check_presentation.py --check` 会拦下新的不符。表情本身的造型与认可见 [STANDARD-EXPRESSIONS.md](STANDARD-EXPRESSIONS.md)，通用约束见[制作约定](AGENTS.md)，流程见[美术与动作制作者](../../docs/roles/art.md)。游戏里反应脸的保持、降级与过渡由 `FaceRules`（Java）管，本页只管制作源里写进片段的脸。数值以 `scripts/check_presentation.py` 顶部常量为准，本页与源冲突时以源为准并当场改正本页。

## 1. 规则

1. **一张脸至少停留 0.5 秒（10 tick）。** 观众读不出更短的脸，只觉得闪。表情按“看起来”算：眼、眉、嘴的图和几何都相同的相邻脸是同一张脸（腮红、泪、效果层不算）；循环片段首尾相接的同一张脸算一段。0.25 秒内的闭眼脸夹在同一张脸中间是眨眼，不算切换（咀嚼循环里的闭眼帧同理）。
2. **一拍至多一次情绪变化。** 一个片段或一个演出步内每秒切换不超过 1.5 次（循环含首尾衔接）；起因变了（新的事件、新的接触）才是新的一拍，按新的一拍写。
3. **相邻两张脸眼睛不跳。** 两只眼的墨迹中心位移不超过 0.45 模型单位、墨迹高度变化不超过 0.9，除非两张脸之间有闭眼脸（眨眼、闭眼；一只眼还闭着的 `waking`、`sleepy` 也算，接睁大眼就是醒来睁眼）当过渡，或是有意的转视线（视线脸本身位移小，不用靠跳）。闭眼噗咕 `puff` 的眼睛整体上移约 1.2 单位，`puff_open`、`puff_teary` 用普通眼位，含泪帧的泪池随眼下移。
4. **重复动作整段只用一张脸。** 推、撞、挣、跺这类循环让节奏由身体表达，脸整段保持；要变就最多变一次，并落在一个身体节点上（出力的顶点、结束后的回正）。
5. **脸与身体阶段、真实状态相符。** 脸跟着身体的这一拍（预备、发力、收尾）走，不超前也不拖尾；脸只表达个体此刻真实的状态，受伤、窒息、尿急等身体状态脸由服务端优先（片段的 `expression_yield`），片段不假装没事。玩闹类动作（相扑、追逐）用得意、笑，不用凶脸。这一条没有自动检查，由作者对着片段逐拍核对，审图时重点看。
6. **脸只在亲眼看到的片段里写。** 看不到的拍不写脸；段与段之间的衔接靠上一段的结束脸与下一段的起始脸眼位相近。
7. **新反应走数据装配。** 新增或改版一段反应表情，先把脸、片段、停留档做成原子，再写演出行（`moments.json`）、语义 ID（`performances`），由 `Performances.play(身体, 语义 ID, 事实)` 请求；Java 只传语义 ID 与事实，不写脸、片段、时长或档位字面量（检查器只拦 Java 写专属形态的脸或片段）。

## 2. 阈值从哪来

- 停留 0.5 秒：现有约 600 段脸停留的中位数 0.75 秒，30% 分位正是 0.5 秒；表情层的反应脸 `SHORT` 档为 30 tick（1.5 秒），片段内的拍可以更短，但不短过 10 tick。
- 眼位 0.45：除 `puff` 一族外，54 张睁眼脸两两共 1431 对里 98% 的眼位差不超过 0.45（超过的都涉及 `sleepy`、`dull` 这类眼位本就偏低或偏高的脸）。
- 眼位按预设表情的眼部贴图墨迹中心加几何偏移算，与 `test_expression_geometry.py` 和导出器读的是同一批预设与脸元素盒子。

## 3. 检查

```
<py> scripts/check_presentation.py --check                       # 任何发现即非零退出（没有基线）
<py> scripts/check_presentation.py --transitions sumo_shove      # 某片段或演出行的每段停留与相邻脸眼位指标
```

- 读的来源：lore `recipe.json` 的片段 `faces`（`base` 预设已展开）、`interactions/toilet-contact/recipe.json`、捕食种 `expression_spans`、`presentation/moments.json` 步的 `faces`（步长按游戏的片段时长）、`presentation/expressions.json`。演出行里与片段自带脸完全相同的步不重复报，改片段时同提交改这些行。
- 运行时脸不在时间线里，也按同一眼位规则检查：`presentation/transitions.json` 的 `ladders`（Java 经运行时 `presentation_fit.json` 读取）里每个情绪过程相邻阶段（高峰→缓和→淡去→收尾）所有性格可选的脸，恢复梯子与饥饿梯子的相邻两级，以及导出生成的每个跨极引入（`cross.leads`）从第一张引入脸到它到达的脸。新增或改这些梯子要保证每对相邻脸眼位位移≤0.45、眼高变化≤0.9，或经一张闭眼脸（如鼓腮闭眼的 `puff`、闭眼含泪的 `impact_teary`）过渡。
- 每条规则都在零：发现就改数据，规则错了就改检查器，不记基线。
- 改动某张脸用的部件或注册表 `tags`／`intensity` 属[美术与动作制作者](../../docs/roles/art.md)的工作：先跑 `scripts/face_part_impact.py` 看影响范围，交接前跑 `scripts/check_face_parts.py --check`。
- 铺开时按[交付与检查](../../docs/roles/art.md#交付与检查)登记通过版本。用 `<py> scripts/face_part_impact.py --restore <表情帧 ID>` 恢复该帧上次通过的制作源并重新导出各形态贴图。
- `scripts/export.py motion` 与门禁 `presentation`（`scripts/gates.py`，脸、动作源或 Java 改动时）自动调用。
- 改了 `faces` 要重新导出：`<py> scripts/export.py --family motion-corrections --family moments --family ecology-expressions`（动作导出约 8～30 分钟，放后台）。

## 已踩过的坑

- [荷取种](drafts/nitori/README.md)的鲨鱼牙随着嘴型一起换。常态和闭眼笑的嘴宽不同，按每张上唇的宽度排牙，牙根相连、牙尖之间露出口腔。只在荷取图集上画，避免同名表情的其他种族跟着露牙。

- 新脸的眼睛从现用眼部件拼，眼型与允许的变法见[表情体系](EXPRESSION-SYSTEM.md#2-眼睛固定的一家)，不另画风格不同的小瞳孔；原版已有的脸读得够清楚就不再单做（期待直接用现有星星眼 `sparkle`，恳求、害羞偷看沿用原版）。焦急等待 `anxious_wait` 用普通眼配颤唇，担心 `concerned` 与好奇打量 `curious` 共用低头困惑的下视眼，分别配八字眉和短挑眉。通过的十张脸已入库，等用户挑选的草稿在 [drafts/face-parts](drafts/face-parts/author.py)。
- 刘海会挡住眉毛，灵梦和小孩身上几乎看不见：生气、心虚这类区别靠嘴型、脸色和视线分开，不能只换眉毛，也不靠斜切眼皮或缩小瞳孔（用户 12-26；次序见[表情体系](EXPRESSION-SYSTEM.md#6-刘海挡住眉毛时)）。
- 同样是低头看，张圆嘴像在疑惑，长嘴角下垂更像泄气。核对草稿是否重复时，把眼、眉、嘴放在一起比，先不算腮红、泪和效果层。比如轻声恳求若只去掉含泪哭丧的泪光，切换时仍算同一张脸，草稿另用向内蹙起的眉毛。

- 噗咕沿用身体整体膨胀的动作。单独鼓起的腮部在回缩时容易下移，斜侧面能看到它与身体分离。核对 `puff`、`puff_open`、`puff_teary` 时要看完整的吸气、保持和回落过程。

- 受惊 `afraid` 先张嘴 10 tick，再停在闭嘴发颤的 `afraid_b`。[派生配方](expressions/derived/faces.py)里，张嘴帧的舌面贴着下唇，捕食种的两颗虎牙各在一个上唇峰下，牙尖与舌面之间留出深色口腔。闭嘴帧沿用 `endure` 的嘴。这类只在起始张嘴的脸用注册表的 `hold_last`，按本次连续显示的时间换帧，不能按世界时钟循环。缩身 `behavior_cower` 用 `cower` 片段，先挤眼抿嘴 `squeezed_frown`，再张嘴抽泣 `squeezed_sob`，不改原来的落泪帧。

- 歪嘴冷笑 `crooked_sneer`、怒目低吼 `snarl`、强撑凶相 `braced_glare` 用斜眼睑压出凶相，保留至少 8 像素眼高，直接接 `surprise` 的眼高差至多 0.795。平时冷笑 `sneer` 的眼高只有 7 像素，直切会跳。口持时不用张嘴的 `snarl`，否则渲染器会换成含泪脸。
- 从含泪脸切到强撑凶相时，圆眼配双弯嘴仍像在委屈。压厚上眼睑、收窄瞳孔，嘴抿平，只在一侧嘴角留一像素的折点表现紧张。

- 被抢后生闷气用的 `down_angry` 属于 `sulk`。选脸时连同起因一起查，动作能配这张脸也可能过不了事件入口的检查。

- 相扑出力循环曾写成 `smug / puff_open / endure / puff_open / smug`，每 0.18 秒换一次，且 `puff_open` 的眼睛比 `smug` 高 1.36 单位：眼睛上下跳、闪烁。改为整段 `smug`。
- 推挤（`push`）、挣扎（`struggle`）同样把 `angry` 与 `puff` 交替，每次跳 1.32 单位：改为整段 `angry`。
- 演出行与片段各存一份相同的脸：只改一处会让另一处继续闪；检查器把它们当同一份，改时一起改。
- 脸时间线可以长于运动循环（表演时钟长于 1 秒循环，末段常写到 63 秒当“直到结束”）：检查器对这种片段不做首尾衔接，也不拿尾段长度算切换率。
- A/`_b` 帧是同一张脸的逐帧动画（`registry.json` 的 `frame_ticks`），不当切换；片段里只写 A 帧 ID。
- 缺素材的脸会按片段的 `face_fallback` 退到别的脸（如 `puff`→`pursed`/`cry`/`angry`）：检查器按预设本身算，新增回退链时核对退到的脸眼位是否相近。
- 如厕片段换入 `impact_teary` 后眼部出现线段式闪烁，不是时间线问题：它的泪卡纵向拉长盖住眯眼，各槽位烘焙在同一深度，眼与泪墨迹互相 z-fighting（`teary` 等含泪脸同样存在，只是重叠小）。现由渲染按 `Skin.java` 的 `FACE_LAYERS` 给每个槽位分层，`scripts/check_face_layers.py` 把关；选脸时片段帧里看到细线闪动，先跑它。
- 制裁接近与宣告都用 `puff_open`，不在一拍里从生气切到闭眼噗咕再切到睁眼噗咕。闭眼噗咕回落时先睁眼，已睁眼时直接转 `down_angry`。
- 低温冻僵解冻（`cold_thaw`）时抖霜段保持闭眼 `frozen`，睁眼愣神用 `confused_small` 再回 `cold`（眼位差 0.02、眼高差 0.795）。若用 `blank_confused`，转到 `cold` 时眼高差 1.06，超出 0.9。
- 成批修如厕（`toilet*`）、`labor`、`puff_teary`、`behavior_mold_sorrow`、`behavior_window_envy`、`doze_off`、`wake` 与各演出行时，不删减表达情绪的表情：进出 `puff` 族插真正闭眼的 `impact`／`impact_teary`／`hmph`（`puff_open` 是睁眼脸，不能当闭眼过渡），`surprise` 与眯眼哭喊 `cry` 眼高差 1.06 超限时，不拿睁眼哭喊 `open_cry` 顶替 `cry`（眼型不同、力度不同），而是 `surprise → open_cry → cry` 逐级收眼，原脸全留；循环首尾衔接做不到逐级时让脸钟长于循环、末段停在 `teary`；`waking`／`sleepy` 接 `surprise` 的一次性睁眼是醒来本身，保留原脸（检查器把一只眼闭着的脸算作过渡），不换成 `confused_small`，1 秒重复循环的演出行拆成两步循环给足每张脸 ≥0.5 秒停留。
- 片段、演出行自带的笑脸（划桨 `closed_smile`、进食的 `happy` 等）不知道个体刚经历过什么：运行时由个体的好受程度（`MindMood`，见[过渡规则](presentation/README.md#组装模型)）决定——作者时间线在开场时判断，开场的笑脸够不着时先落到最近的静息脸（`response.faces`），开场脸一露出其余原样播放；片段和演出行的时间线一概不改、不删脸。某脸要参与这一判断，须先在注册表给它 `family` 与 `rung`。
- `eat` 每轮 1.2 秒，`mouth_full`（睁眼含食）与 `chewing`（闭眼张嘴）每 0.2 秒交替一次，闭眼拍跨循环边界也要完整。非进食用力时用 `pursed`。
- 干活／划水／拨水类循环片段不用微笑或咀嚼脸：`bank_beckon`、`water_beckon`、`boat_paddle`、`boat_paddle_braid` 曾套用 `closed_smile / mouth_full / closed_smile`，观感像在笑或嚼东西而非干活；按第 4 条改为整段保持一张脸。用户 12-11 定规（演出准则 E3）：真正的划船／划水平时用普通脸，`boat_paddle`、`boat_paddle_braid` 用 `neutral`（遇险时由发布处换成险境脸，见补充规则）；干活与拨水片段（`bank_beckon`、`water_beckon`）用抿嘴专注脸 `pursed`，学的仿划（`kid_mimic_paddle`）保留 `pursed`。
- 帽船如厕（`boat_toilet`）原整段 `mouth_full`，在帽船摇臀舞里像在咀嚼（用户 12-11，PD-46）；改用陆地如厕片段两次用力时的闭眼鼓腮 `puff`（`interactions/toilet-contact/recipe.json` 的 `toilet`），不再用咀嚼脸。

- 受击瞬间的脸不写进任何片段或演出行：`YukkuriDamage` 唯一入口经 `PresentationArbiter.struck` 起一段 12～24 tick 的受击脸（状态 `struck.wound` 含泪 `impact_teary`、`struck.knock` 只挤眼 `impact`，数据在 `state_overrides.json` 与 `holds.json` 的 `struck`），排在喘气 `breathless` 之上，之后才轮到逃跑、僵住等反应脸。自主摇臀舞整段只用 `behavior_rump_dance` 的 `happy`：舞前由 `RumpDance.Facts.gloomy` 问舞脸此刻能否原样开场（`YukkuriEntity.canShowFace`：不跨极、在心情可及范围内），刚哭、刚吓、刚挨打的低谷没回升前个体不起舞，不在片段里替它换成 `pursed` 或低一级的笑脸（用户 12-11，E11）。
- 帽船摇臀舞（`boat_rump_dance`）前扑把脸埋进帽里，正面几乎看不见脸：仍整段只用一张 `open_smile`（与 `rump_dance` 同一张，第 4 条），不为“看不见”改成闭眼或省掉脸；一次性片段（倾入、三次甩、坐回）也不在坐回那拍换脸，收尾的满足脸由会话结束时的 `satisfied` 反应给出。
- 喘气与静息脸不抿嘴（E3）：`breathless` 是背景身体状态，脸由当时情绪决定——惊慌逃跑保留恐慌／恐惧脸，有情绪过程时保留该阶段的脸，平静时嘴若叼着东西保留 `mouth.grip`，否则用注册表 `exhausted` 标签的 `teary_pant`；喘气与叼物都不是心情的起因（`MindLife` 的拉力里没有它们），不吃掉之后的笑容与起舞。够不着的笑容落到最近的静息脸（`response.faces`：普通脸 `neutral` 总可达，低谷时还有该情绪的 `side_teary`、`hmph`、`confused_small`）；悲伤过程的淡去档也用 `side_teary`，不用抿嘴。只有换成带自带脸的新演出行片段才算新拍，舞脸从第一刻就是 `happy`；没有自带脸的待机片段续上时不算新拍，不截断还在保持的情绪脸。

## 补充规则

每个碰脸时间线的包在此补一条新经验。

- 用现成部件拼要与某张脸交替的新脸时，让新眼睛落在那张脸的眼睛范围内：`glazed_teary`（濒溃时与 `teary` 交替）借 `dull` 的失焦眼，原偏移（0.82×1.04）比 `teary` 的眼顶高 0.57 并压住担心眉；改为 0.82×0.9、下移 0.28 后，与 `teary`、`blank_confused` 的眼位差 0.06～0.10、眼高差 0.03～0.29，交替时只有瞳孔失焦与嘴的变化。离线预览要带表情库的几何补丁（`face_library.json` 的 `expression_patches`），否则看到的是未缩放的眼睛。
- 螺壳魔理沙缩壳（`shell_retract`）：看得见的脸只有探出那一段，按“先看、再左右看、松口气”三拍写；`search_here`、`search_there` 的瞳孔朝哪边，身子就往哪边转，反了就像在斜眼。缩进去的 0.3 秒太短，不换脸，留着受惊的那张。
- 非油症发作保持脸 `non_yukkuri_rave` 沿用 `glazed_teary` 相同的失神眼与几何偏移（0.82×0.9、下移 0.28），从濒溃转发作眼位跳变为 0；不设 `open_mouth: true`（避免渲染器在口持等路径替换成 `teary_frown`），`seize_tremble` 与 `seize_rigid` 两段循环整段只保持这一张脸。
- 寻食与饥饿行（`behavior_forage_seek`、`behavior_seek_food`、`condition_hungry`）清空写死的闭眼流口水 `drool`，改由 `social/HungerFace` 在运行时按状态选睁眼序列（`look_down`/`neutral`/`thinking` → `confused_small` → `teary_frown` → `teary`，真见食物切 `open_drool`），相邻睁眼脸眼位位移 ≤0.08、眼高差 0，渐进换段保持 ≥10 tick。
- 献身演出（`offer_split`／`behavior_self_offer_*`）按亲油的镇定度数值分流表情（`CannibalDrive.offerComposure`，由对孩子的依恋／好感、自制、胆量三条重叠区间合成）：镇定深爱者从哀求起即用 `teary_smile`（含泪笑），中等镇定者在坚持后半段略微落回 `teary` 再于递上时稳回 `teary_smile`，胆小或绝望者全程保持哭脸（`teary → cry`）。`behavior_self_offer_ask`／`insist` 清空写死时间线由 `SelfOffering` 运行时选脸并经 `activityFace()` 保持；非循环片段 `offer_split` 在 `lore/recipe.json` 留空 `faces: []`，由 `behavior_self_offer_give`（`teary_smile → impact_teary → dying_closed`）与 `behavior_self_offer_give_cry`（`cry → impact_teary → dying_closed`）两条演出行独占三拍时间线，所有相邻脸眼位位移 ≤0.036、眼高差 ≤0.795，进出闭眼零跳变。
- 捕食种戏弄片段（`predator_tease_drop`／`swat`／`pin`）弃用歪嘴冷笑 `sneer` 与闭嘴 `smug`，整段各持一张天真残忍风格的宽眼张嘴笑脸（三段都用 `open_smile`；拍打不用星星眼 `sparkle`，过犹不及）并统一带 `expression_yield: ["cry"]`（由 `export_predator_assets.py` 写入运行模型、`check_presentation.py` 一并检查捕食种 `expression_spans`）；同时 `character_appearance.apply_style` 为捕食种的合成表情补上红瞳，仅给有可见口腔的张嘴部件（`expressions/parts/catalog.json` 的 `open`）添虎牙，使 `open_smile` 等非内置贴图在 1× 下也能清晰看见双虎牙与红瞳；`YukkuriModel` 读取 `expression_yield` 为字符串数组而非布尔值。
- 捕食种覆翼压制（`predator_mantle_pounce`／`predator_mantle`／`predator_mantle_lift`）延续戏弄口径，三段全程保持红瞳双虎牙的天真残忍笑脸 `open_smile` 并带 `expression_yield: ["cry"]`，衔接处眼位跳变为 0；猎物被压挣扎循环（`pinned_struggle`，2.4 秒）整段保持 `pin_cry`（自带 A/`_b` 帧动画，全 24 形态贴图齐备，与 `PresentationArbiter.pinnedFace()` 一致），不夹插闭眼或短切。
- 通用日常片段按盲看与状态口径收口：巡视／守望（`look_around`、`crouch_watch` 及同步演出行）改整段 `thinking` 代替 `neutral/confused/surprise` 交替；帽船休憩（`hat_cradle`、`boat_drift`）统一整段 `closed_smile`、`hat_brim` 留空交还本体状态、非进食干活／筑巢／搬运／扶帽／登船／仿划统一整段 `pursed` 禁用 `mouth_full` 与无因泪脸；`sing` 整段 `satisfied`、`sway` 整段 `closed_smile`；非哀伤的 `droop`、温和受挫与 `nervous` 改无泪 `confused_small`（`sulk` 改 `hmph`、`beg` 改 `ashamed`）；找暖／烤火／受寒演出行用 `cold` 衔接 `cold_thaw`（`frozen 0.6s → confused_small 1.2s → cold 1.8s`）；救援收尾 `braid_rescue_settle` 在 `release` 节点转 `teary_smile`。
- 捕食种轻咬（`predator_tease_nip`）与新版侧掠拍打（`predator_tease_swat`，1.2 秒）同其他戏弄片段一样整段一张 `open_smile` 并带 `expression_yield: ["cry"]`，弹开后的左右歪头靠身体偏航与横滚表达，不换脸。片段里的笑脸在游戏里曾被脸闸压成 `pursed`：戏弄要到第一口咬中才定，之前的起飞与俯冲是狩猎怒视 `angry_stare`（valence -0.5）把低谷钉住。修法不动梯子与片段，改在行为源头：是否玩耍在起飞时就定，整场戏弄追猎从起飞就是同一张笑脸，不经过怒视，低谷不再出现。玩耍时限用尽后的收尾俯冲同样保持笑脸到咬杀那一口（`biting` 属任务族，不算跨族跳变），不再从 `open_smile` 直跳狩猎怒视（录像摘要曾标 family-jump，且怒视低谷又把之后进食的开心脸压成 `pursed`）；只有被反击或被护崽挑衅转入真战斗才用怒视。
- 片段的 `faces` 只有仲裁器读这段片段时才显示：帽船取货（`boat_cargo_fetch`）原先没有仲裁分支，写进片段的脸从未出现，玩家看到的是活动脸。补分支并登记 `clip_faces` 后，咬取前用张嘴 `chewing`、咬取后抿嘴 `pursed`（各 0.5 秒，眼位差 0.16）；脸须随真实状态变化的拍（口含 2 份起改 `mouth_full`）由仲裁器在 `ClipMarkers` 的咬取标记后按口部记录选，不写进时间线。
- 写脸时先对片段的适配类：运行时不按脸换片段，演出行写的片段与脸原样播放，脸不合片段适配类的行由 `scripts/check_presentation.py` 拦下（噗咕配生闷气或眼红的脸要直接写甩头 `sulk`）。`puff_open` 表达威吓和愤懑，保留 `threat`、`indignant` 标签；`threat_display` 收 `indignant` 与 `contempt`，噗咕可带生气或嘲讽的脸；`behavior_window_envy` 的噗咕段按第 4 条整段一张 `puff_open`，眼红留给后面的 `ignore` 步。
- 帽檐依偎发抖（`kid_brim_huddle`）的呼吸与吸气时的轻抖是同一个重复动作，按第 4 条整段只用受冻脸 `cold`（自带 A/`_b` 帧，适配类 `affection` 收 `chilled`）；每圈一次转过脸抬眼看亲油只靠身体偏航（70°）与抬头表达，不为这一瞥换脸，循环首尾同脸、眼位零跳变；亲油的另一半 `boat_shelter` 同样整段一张担心脸 `confused_small`（适配类 `care` 收 `worry`），回应那一瞥只靠低头。
- 仰面倒地（`supine_slide`／`supine_struggle`／`supine_getup`）的脸只跟三拍走：撞地与被拖滑整段闭眼含泪 `impact_teary`，减速末段睁眼慌张 `afraid` 并带进挣扎片段（片段交接不换脸），挣扎每圈保持 `afraid`（第 4 条），起身段开头也保留 0.55 秒，跳过挣扎时仍能衔接滑行末帧，最后一次翻身与落回底面闭眼用力 `landing`，站稳后 `teary`，水生魔理沙随后用辫子扶帽（`hat_straighten`）整段保持这张 `teary`，两次拉帽是同一个重复动作（第 4 条）；每段 ≥0.55 秒，进出睁眼脸都经闭眼脸。初稿在静止后才睁眼，`afraid` 只剩 0.45 秒被检查器拦下，改为减速末段（0.85 秒）睁眼。
- 探险的张望、欢跳与招伴分别用 `look_around`、`joy_hop`、`call_child`。语义演出行每行只收一个片段，同一件事的连续两拍按事实分别选行。检查器会逐行核对首张脸与起因的适配，期待玩乐时的 `open_smile` 和 `sparkle` 都适合 `play`，家人目送时胆小的用担心 `concerned`（适合 `wait`），其余用闭口微笑 `closed_smile`（张望类片段 `look` 收 `joy.affection`）。
- 凶悍个体交手时（`fightsOn`）按胆量取更短的受击节拍（`FEAR` lean，胆大者 12 tick），受击脸用不含泪的挤眼 `impact`（`struck.knock`），之后回到它的凶脸/怒容；只有非交手或撑不住的才用含泪的 `struck.wound`（`impact_teary`）。受击脸与本方攻击拍同属怒族时不再补 30 tick 最短停留，不会把两轮冲撞间的 `down_angry` 吞掉。
- 惊惧过程的起始脸按胆量分流：`course_rows` 的 `TERROR` `ONSET` 行用 `horrified` / `surprise`（cut `-BOLD`），胆大者先吃惊睁眼（`surprise`），胆小的才从 `horrified` 起步，与躲雷 `ThunderFear.hideFace` 一致。躲雷的 `thunder_calm` 只在惊惧不再压人（`subduedLeft()==0`，即进入 `FADING`）后才给，不能盖在 onset/peak 上；躲雷脸随躲藏结束而取消，不拖出迟到的 `startle` 片。
- 因生气所争之事获胜的得意（`smug`/`gloat`/`pride`）是 `cross.resolves` 列出的解决脸：不算跨极，不在 `proud` 前插引入或 `neutral`。
- 情绪过程没有台词可念时不另起一次只有脸的反应：`EmotionCourse.voice` 遇空 `event` 直接结束这一拍，不起一次弹回原脸的同脸反应。雷后戒备（`behavior_shaken_wary`）整段只用张望 `look_around`，不再夹 `nervous`；`EmotionCourse.idle()` 的惊惧缓和姿态同用 `look_around`。
- `work` 类片段（`boat_paddle`、`boat_paddle_braid` 等，E3）自带 neutral/pursed 脸：仲裁器在 work 片段上不发布 `joy` 族脸，课程结束的 `satisfied` 余韵退回片段自己的 neutral，划船时不笑，也就不会和随后的哭脸形成跨极跳。雨中划船仍显得从容的根因是险境换脸只换笑脸、且豁免干活片段，`neutral`／`pursed` 原样留下；现 `comfort()` 在湿过耐受或受惊时把笑脸、普通脸与抿嘴干活脸都换成险境脸（`BodyStateRules.calm`），不豁免干活片段，单纯受冷仍只换笑脸；见补充规则。
- `Await.holding` 按 `holdTick` 时刻定格（`Await.pose()` 的刻偏移），`kid_hide_behind` 的 `tucked`(0.6s) 停在 `teary` 段而非 `surprise` 最后一刻；帽檐依偎 `body.brim_huddle` 条目强度为 3，与 `cold`(强度 3) 相符。
- 意图交接（`Drive.start`）当刻推进新意图的第一步，不在两段意图之间空一拍让 `hatRiderAction` 把成年船长/乘员画成 `hat_cradle`/`hat_brim`；`ChildCall` 的回应跳落地当刻结束回答，`hop` 后不再重播一帧 `boat_answer_call`。叼起布偶前先等待说的台词说完（`hasDelayedLine()`／`speechBusyUntil()`），不在满嘴布偶时念长句。
- 抿嘴 `pursed` 是干活、专注的脸，不在甩头、扭开、垂头这类生气或赌气片段里当闷气脸：饭后闹别扭 `behavior_meal_grudge`、抱怨饭菜 `reaction_food_complain` 整段 `hmph`，橱窗前赌气 `behavior_window_sulk` 的垂头延续前一拍的 `teary`，橱窗前神气 `behavior_window_proud` 扭开那拍用 `hmph`（闭眼笑不配扭开）。用力时的闭眼鼓腮 `puff` 与抽报纸那一拽的 `squeezed_cry_tears` 在注册表里另记 `strain` 标签，能配分娩、干活片段。
- 表情发布处的优先级（`PresentationArbiter`、`PresentationFit.Watch`、`BodyStateRules`）：①身体状态压过舒适脸：淋雨超过耐受、真冷或受惊时，任何来源的笑脸都换成 `state_overrides.json` 的 `exposure.damp` 状态脸（胆大成年 `endure`、受冷 `cold`、幼体/胆小/受惊 `afraid`、其余 `confused_small`），湿过耐受或受惊时普通脸与抿嘴干活脸也换（不豁免干活片段），受伤、搏斗与受击照旧，雨冷中不起需全程笑脸的摇臀舞；②起势脸只停短开段：`transitions.json` 的 `onset` 标签（`surprise`、`leak_startle`）由反应或演出行显示 `ticks`（15 tick），随后交还当前情绪过程的阶段脸或之前的脸，让路用 `confused_small`/`neutral` 不用 `surprise`；③眼泪要有起因：虚弱基线 `BodyStateRules.weaknessState` 低精力 `tired.sleepy`、真受伤（生命 <85%）`tired.teary`、其余无泪 `tired.dry`（`confused_small`），首次淋雨的 `RainShelter.face` 不落泪；④台词占脸：脸自己的台词还在播时，纯表情反应被丢弃不排队，演出行、带片段的反应和等开口空位的延迟台词照常，`sad.cold_complaint` 由 `sad_idle_cold_medium`（强度 3、脸 `cold`）自说台词并保留对父母说话的优先级 2，`behavior_sleep_enter` 整段 `sleepy`；⑤一拍开场前定、背景脸发布处守：演出行与反应在开始前按上一张显示的脸与心情定下是否用引入变体，开始后原样播放、不受 10 tick 下限与桥接替换（物理覆盖：受击、冻僵、抽搐、被按住、死亡、操作与接管同样立即顶替）；背景脸（活动、情绪过程阶段、片段与组演出行开场）每张至少停 10 tick，跨极先经 `neutral` 20 tick，历史窗口按脸最后可见的 tick 计，`cross.resolves` 按离开的脸的情绪族判定；⑥长持脸不随阶段改写：反应、演出行与状态覆盖要求的脸就是显示的脸，情绪过程的阶段脸只在没有别的来源时作背景；威弱的无对象惊恐（雷声、输掉的噗咕）起始脸按胆量取 `horrified`/`surprise`，高峰一律 `afraid`，缓和为无泪 `confused_small`；⑦幼体专用片段（`hat_cradle`、帽檐玩耍）在发布处对成年个体一律替换（帽上歇息用 `boat_drift`，其余 `idle`），不依赖调用方；⑧胜者注视：让路后到判决前双方保持对视（`Contest.watchEyes`），判决到胜利宣言片段与台词期间胜者持续看向对手（不超过宣言本身时长），宣言片段完整播完才移开视线走向奖品，进攻赛败者的蓄力 Beat 保持其对峙脸不在命中前闪出短脸。
- 寻常呼唤不含泪（用户 12-16）：`behavior_call_child` 与 `call_child` 片段整段 `confused_small`（`call` 适配类的担心 `worry`），回应 `behavior_answer_call`／`boat_answer_call` 是 `surprise` 后转 `confused_small`，开始寻子的 `sad.child_search_start` 改 `worry` 标签、行 `fear_idle_confused_small_medium`；眼泪不写在呼唤里，只由个体自己的悲伤过程、真受伤（`tired.teary`）或久寻不得的 `sad.search_*` 给出。备选：张口 `confused`（圆嘴、无泪，读来最像喊话，但标签是 `confusion` 不在 `call` 适配类内）、`open_smile`（只配招呼孩子的笑呼）。雨中干活的险境脸见 E3：`RainShelter.face` 与发布处 `comfort()` 共用 `exposure.damp` 的胆量分档，不另写雨天分支。
- 突发由事件本身定，不看脸的次要标签（`FaceRules.sudden`：演出条目自己的标签，没有条目才看脸的首个标签；`cry` 带 `pain` 不让悲痛直接跳到哭脸）。过程收尾只在有收尾含义时才演（`joy.mood_turn` 需要真实的 `closing`，计时到点什么也不演）。无因轻微惊吓（`weakFright`）用无泪的 `behavior_shaken_weak`／`behavior_shaken_wary_weak`；眼位跳不过去的两张脸之间的桥接脸不再手写 `cross.pairs`，由导出按几何生成。
- 分娩围圈里等宝宝（`fear.birth_wait`，用户 12-17）：亲属到位后按自己的数值与亲疏显出一种等待的心情，不固定分配：越牵挂（`FamilyTableau.pull`）等待越折磨人，沉不住气的焦急（`anxious_wait`），胆小而柔软的担心（`concerned`，伴侣比孩子更担心），大胆友善沉得住气的、年幼的期待（`sparkle`）；`BirthAttendance.Rules.waiting` 一次定下，每拍 `LONG` 停留放完再续。新生儿落地要打招呼时先收掉这一拍，免得长停留盖住问候；好奇的招呼用 `curious`（`neutral.newborn_curious`）。
- 被安慰的脸只往好处走一次：拢抱（`kin_hug_*`／`kin_nestle_*`，用户 F 6.2.10）的脸写在片段里，压过仍在进行的余波（亲油 `side_teary`→`teary_smile`→`closed_smile`，小油 `teary`→`closed_smile`），整段只演一遍，不循环。片段结束时情绪过程多半还没完，只换片段的脸就会一松开又跌回哭脸；要同时把恢复台阶抬到含泪的微笑（`EmotionCourse.heldByKin`），台阶只升不降，抽泣声和掉泪也一起停。
- 脸被外物压住的一拍归接触，不归心情：贴玻璃（`glass_press`）曾把 `open_smile`／`flushed_smile` 写满全程，隔着玻璃想孩子的个体心情够不到笑，被换成普通脸和一闪的笑。片段的脸只写压住的那一段（0.5–1.4 秒），前后留空，由个体自己当时的脸（含泪、担心）接上；这一段由仲裁器当身体接触直接显示，脸按心情从 `state_overrides.json` 的 `glass.press` 选：想亲人、想要够不着的东西用 >< 挤眼，高兴不用（用户 12-24「高兴不一定用><」）。
- 贴脸蹭（`snuggle_*`）的脸只换两次：凑近时 `open_smile`，蹭和中间停下时都是 `closed_smile`，最后贴着歇和分开时 `satisfied`。`satisfied` 张着嘴，不用在脸颊相贴着蹭的那几下。
- 一件事分几拍演时，拍与拍之间的空档也要有脸：护粮、寻子、奔向家人（`pile.*`、`search.*`、`reunion.*`，`state_overrides.json`）的活动脸按当拍的胆量或已找了多久选，演出行只管每拍的开头；否则片段一停就弹回普通脸，看着像没事人（用户 12-24「情绪这么淡定吗」）。
- 顶推与被推得仰过去是身体受力，脸由片段自己的时间线决定，不经情绪过渡脸（否则过渡脸占掉使劲的那一下）：贴上那一刻挤眼使劲（`landing`，到推开为止至少半秒），推开后被推的换失衡的脸、推赢的换回起势脸；`landing` 闭着眼，接哪张都不跳眼位。被推得仰着的整段只用一张失衡的脸，到身体重新立直（片段标记 `level`）才许换；跌坐坐正后先愣着（`blank_confused`，用户 12-26 对打懵的脸：「直接用懵白眼就行了」）。心情脸、台词和下一件事都等两只站稳、喘过气之后（用户 12-26：「我观察到仰起状态进行后续表情和行为变化了，很奇怪」「完成动作后再加喘气等缓和态吧」）；新做的后仰片段照样标 `level`，动作实现 `Action.tipped`。
- 嘴对嘴喂（用户 12-26）：递的和接的都是小张嘴（`feeding` 眼睛往下看、`suckling` 眯着眼，圆圆一小口），一递完就合上，换成笑或嚼；吃完不伸舌头。张大嘴 `open_smile` 读成喊，`satisfied` 里露着舌头，都不放在喂的时候。
- 舌头只画一条（用户 12-26）：舔的动作用脸上画着的那条，由片段的 `mouth_keys` 从上唇往下拉长、收短，不再另加一片舌头网格；脸里没有舌头的表情（`closed_smile`、`pursed`）就是没在舔。嘴收小的片段加 `lips_on_skin`，下唇才不会陷进往后收的下巴、只剩半张嘴。
- 亲油照顾刚出生的孩子时，孩子只有它的七分之一大，面对面时脸被亲油挡住，玩家哪边都看不清：孩子的反应靠身体演（被舔得翘起、跟着滚、伸长身子要、嚼得一鼓一鼓、蹦一下），脸只补一张；亲油的脸从头到尾看得见，用低头看、舔、抿嘴陪着使劲、放心笑四拍讲清在做什么。
- 找人时动作先说话，脸跟着动作走（用户 2026-12-27）：左右张望时眼睛不能一直斜向同一边，不然转到另一边就和头相反。要么用看正前方的脸（焦急等待 `anxious_wait`），要么两张左右相反的脸交替（`search_here` `search_there`，更担心时用），眼睛比头先转，换脸落在头开始转的那一刻；时间线写在 `behavior_search_worried`，由 `FamilyLife.lookingRound` 按片段的时间取。
- 运行时情绪跳变与最短停留（用户 2026-12-28，复盘 `demo-food_table-r2`）：①非紧急演出行／反应在当前脸还没读够 `min_hold` 前不得跨极切到正↔负对立情绪（`FaceRules.blocksCrossPolarityUnderHold`，由 `YukkuriEntity.displaces` 拦下，保护 `hurt`／难吃等刚起拍的脸不被 0.1 秒后到来的喜悦行顶掉）；②`PresentationArbiter` 的反应脸与余韵脸同样不得在疼痛（非交战／捕猎）或 `spicyTicks > 0` 上覆盖 `joy` 笑容（`joyOnDiscomfort`），`FamilyFeeding` 也不在亲油疼痛或受辣时发 `joy.care_accept`／`joy.kin_feed`／`joy.family_share`（免得幼体跟着笑）；③吞咽停留 `LifeMeal.SWALLOW_TICKS` 原为 8 tick（0.4 秒，短于第 1 条的 0.5 秒下限），改为 10 tick。
- 灵胖只有几张关键脸，两张相邻的通用脸在它身上可能是同一张：连着的一段看着就是不换脸，不用为它另写时间线。会连着显示很久的脸（赌气、嘟囔、憋火）取闭嘴的那张，张大嘴的只给喊出来的那一下；两拍交替的 `chewing`／`mouth_full` 取同一双眼睛，只动嘴。
- 小的面对大的靠上去时，正对着贴会把小的脸整个埋住。两只朝同一侧转：小的转四十多度，用脸颊贴脸颊，大的转二十多度，同一边看过去两张脸都在（`shy_lean`，2027-01-01）。拒绝之后接的走路、回头片段没有自己的脸，不带上被拒绝时的脸，它会笑着走开。刚失去亲油的孩子被看见时也不用带笑的 `shy_peek`：前后都含着泪，中间笑一下就断了，用 `confused_small`。
