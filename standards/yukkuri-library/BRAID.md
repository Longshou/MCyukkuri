# 辫子动作制作技能

凡新做或修改辫子（及其他种族相应发束）动作、接触、持物或选片的包，开工前读本页，按本页选做法与检查，收工时把新经验补进[补充规则](#补充规则)。造型来源见[魔理沙单辫](body-standard/features/marisa-single-braid/README.md)，通用约束见[制作约定](AGENTS.md)，制作流程见[美术与动作制作者](../../docs/roles/art.md)。数值以下列源文件为准，本页与源冲突时以源为准并当场改正本页。

## 1. 骨架与几何

- 辫子在魔理沙自身左侧（模型 `+X`），挂在 `hand_right` 骨上；另一侧 `hand_left` 是不编织的短侧发。离线预览方位角 0 时辫子在画面左侧。
- 骨链：`hand_right`（辫根与第一节）→ `hand_right_braid_1`～`_5`（各带一节编织段，关节在相邻两节重叠中点）→ `hand_right_tip`（散开发尾）；`_5` 同时带发结与蝴蝶结。网格部件都以 `braid_lock_` 开头，发尾是 `braid_lock_tuft*`。静止时各骨不变换。全部带辫魔理沙形态（`marisa`、`marisa_face`、`marisa_tsumuri`、`marisa_kotatsu`、`marisa_bean`、`house_marisa`）的上段辫根（`braid_lock_lobe_0`／`braid_lock_root_outer`／`braid_lock_root` 与内芯 `braid_lock_core`）统一取自 `body-standard/features/hair-contact/recipe.json` 的 `braid_plait_root.marisa`，按与下段同规格的交错体素编织瓣沿帽檐／螺壳下直接接入头侧头发；圆润体系列（`marisa`、`marisa_face`、`marisa_tsumuri`、`marisa_kotatsu`）并配与发帽齐平的 `hair_temple_left/right`（骨 `hair`、`body_follow`）填补刘海与后侧发间的露头皮空隙，且 `presentation/placement-fit/recipe.json` 仅对下段 `braid_lock_lobe_1+`／`core_1+` 做 `taper` 与 `drape`，不再把辫根剪成细楔；`marisa_bean`（`subspecies/deficient/bean_hair.py`）与 `house_marisa`（`ecology/house-yukkuri/reference_design.py`）将同一辫根配方按各自头部变换接入。
- 接触点是发尾网格离辫根最远的顶点（游戏 `BraidPose.resolve`、制作 `braid_keys.Chain.end` 同法），不是 `hand_right_tip` 骨的枢轴；导出的 `tip` 轨道就是这一点，幼油、食物、木棍都按它画。
- 标准体辫长约 9.7 模型单位、粗约 2.5，辫根在帽檐下。辫长从辫根到静止辫梢量（`braid_rescue.json` 的 `braid_root`／`braid_tip`），服务端按 `growthScale × scale / 16` 换算成格；各节长度固定，任何解算都不拉长辫子。唯一例外是片段显式声明的拉长（无棍划水的 `lean_stretch`、取戴帽），发梢保持原大。
- **辫根与发根长在原处**：片段只转关节，不给 `hand_*`／`sideburn_*` 根骨写位移；宁可有一点穿模，也不让发束连根平移，那样像被斩断后挪走（用户 12-27）。摇臀（`rump_dance*`）里太阳穴的皮肤自己扭开，辫根跟着皮肤走。单元测试 `StrandRootTest` 查全部片段与形态。
- 辫根随身体动：身体侧倾、压扁会移动辫根，`reach_lean_root` 是低位俯身时的辫根；够取判定按片段实际所处的姿态取辫根。
- **只有魔理沙的单辫、灵梦的鬓发（吊着纸筒的垂发，当手用）与帕秋莉的两束长脸颊发算辫状附肢**；爱丽丝、妖梦、蕾米莉亚、芙兰朵露等只有两侧垂发、没有明显发辫的是侧发，不是辫子，不做骨链、行波与辫式动作，只随头身体摆动并靠共享跟随避脸、避地。橙的双尾是尾巴，不是头发。
- 非魔理沙多骨发束／尾链（保持静止外廓与旧骨索引不变，新骨追加到 `rig.bones` 末尾）：
  - 灵梦（`reimu`、`reimu_face`、`reimu_deibu`）：`body-standard/features/hair-chains/author.py` 导出，左右鬓发各 6 骨链 `hand_{side}` → `hand_{side}_lock_1`（`y=7.80`）→ `lock_2`（`6.55`）→ `lock_3`（`5.25`）→ `lock_4`（`4.00`，刚性携带纸筒与筒内发束防穿筒）→ `hand_{side}_tip`（`1.75`，纸筒下沿）→ 纸筒下黑发梢 `hand_{side}_tip_2`（`1.13`）（发梢长约 1.2、分两段各约 0.6，细分成横向切片，按 `hair-chains/author.py` 的 `TUFTS` 逐段过渡蒙皮，可沿长度弯曲；发梢末段 `lock_tip_*` 沿用上方发束的截面宽度、从发束底端接着往下，是一个平头发尾，不做更细的末节；新骨追加在两侧发链之后）；各关节采用以枢轴为中心的分段 smoothstep 蒙皮（`y ≥ 8.42` 刚性归根骨，`y ≤ 4.00` 刚性归纸筒骨），防止大角度弯曲时发根内拉变细。
  - 帕秋莉（`patchouli`）：`body-standard/features/hair-chains/author.py` 导出，左右长脸颊发束各 6 骨链 `hand_{side}` → `hand_{side}_lock_1..4`（`y=7.45/5.50/3.55/1.90`）→ `hand_{side}_tip`（`y=0.80`，携带发结）→ `hand_{side}_tip_2`（`y=0.39`，携带贴地发尾簇，在 `0.25–0.55` 间过渡蒙皮）。
  - 橙与长尾橙（`chen`、`chen_longtail`）：`body-standard/features/hair-chains/author.py` 导出，左右双尾各 7 骨链 `chen_tail_{side}` → `chen_tail_{side}_seg_1..5`（相邻尾段重心连线中点）→ `chen_tail_{side}_tip`；`rare-forms/build.py:build_tail` 按根尾骨枢轴变形并同步变换 `chen_longtail` 追加子骨枢轴，`chen_roundtail` 保持单骨刚性；客户端 `CarryTailCurl.java` 按部件绑定骨求逆以兼容子骨动画。尾段按沿尾长度的位置在关节处平滑过渡（`TAIL_BLEND`），弯曲时不脱节。
  - 橙的耳朵：`body-standard/features/chen-ear/author.py` 建模与绑骨。整只是一张带耳窝的壳，最下两圈跟着头发走（不受耳骨影响），往上过渡到 `chen_ear_{side}`（转轴在头里面）→ `seg_1` → `seg_2` → `tip`，外缘另有 `rim`；耳环挂在自己的骨 `chen_earring` 上，随耳朵走并按自重摆。

| 形态 | 辫子 | 能做的辫子动作 |
| --- | --- | --- |
| `marisa` | 标准骨链 | 全部（托幼、水生、帽船、取戴帽等组 `marisa_braid`／`aquatic_marisa`／`marisa_hat` 只编到这一形态） |
| `marisa_face` | 标准骨链 | 跟随、送嘴进食（`braid_feeders`）、翻垃圾桶（`bin_nose_in`）、水中扑腾（`water_flail`／`water_struggle`） |
| `marisa_tsumuri` | 标准骨链，无帽 | 跟随、送嘴进食、接生片段、翻垃圾桶、水中扑腾；缩入时随身体缩小，壳扣下来罩住 |
| `marisa_kotatsu` | 标准骨链 | 只跟随；被炉围裙（`x=8.90..9.75`、`y=0.17..11.03`，`z=-2.05` 之前下沿在 `y=7.55`，给侧抱时抬起的辫子留空）挡住辫根前摆与外摆，送嘴进食、翻垃圾桶与水中扑腾门槛不过 |
| `marisa_sparse` | 一撮贴在头皮上的短辫，不挂骨链 | 无，随皮肤变形，只用嘴 |
| `marisa_bean` | 按头部比例缩小的骨链（同源编织瓣辫根，`y_top=12.46 <` 帽檐底 `12.54`，静止 `braid_hat=-0.127`） | 只跟随与打招呼；细长豆形头部比例使主动送嘴、翻桶与扑腾留在嘴／纯身体路线 |
| `house_marisa` | 自身缩小骨链，夹点都在发尾骨 | 家油专用夹取、搬运、放下（`scripts/runtime_house_interactions.py`）与水中扑腾（`water_flail`／`water_struggle`） |
| 捕食种 | 无辫（只有侧发），`hand_right_tip` 直接挂在 `hand_right` | 无 |

## 2. 制作方式与垂坠手感

发力从末端展现，像动物的尾巴、人的手，不从发根抡起来（用户 12-24）：发根安静贴着头，发梢先动、领着整条过去，发力和收住都在末端。

所有主动摆辫与长发束动作必须遵守**垂坠感 + 自然弯曲 + 末端发力**：发根受重力制约只作小幅偏转（一般 `root_max ≤ 18°`），弯曲沿中下段逐节展开并带行波滞后，发力集中在发梢末端（拍水、勾檐、掏翻、拨扫），禁止从发根整根僵硬直抬成触角。

一个片段的辫子／发束只有一个制作者；同一片段不叠两种做法。先按下表选，组装做不到才用更定制的一种。

| 做法 | 用在 | 入口 |
| --- | --- | --- |
| 跟随 | 辫子不干活，只随身体摆动 | `contact-safe/braid_chain.follow`；clip 列在 `contact-safe/recipe.json` 与 lore `recipe.json` 的 `braid_follow`，或家族 `braid_follow: true` |
| 垂坠发链（`hair_chain_keys`） | 魔理沙辫与橙双尾的拍水扑腾、翻正推帽、推出帽檐等动态甩拍与软弯 | lore `author.py:hair_chain_tracks`，配方 `hair_chain_keys`（小根角 `root_keys` + 按节递增权重与行波滞后 `lag` 的 `drive_keys` + 重力下垂 `sag` + 末端 `tip_keys` 发力） |
| 鬓发／脸颊长发弧（`lock_arc`） | 灵梦鬓发与帕秋莉脸颊长发的扑腾、翻桶（`hair_chain_keys.guide`）与全部情绪展示（`display.sideburn`／`cheek_lock`） | `braid_keys.lock_tracks`，见下节「鬓发与脸颊长发」 |
| 关键姿态（`braid_keys`） | 魔理沙辫梢在身旁的地面、帽檐、食物、幼油、桶口上做精确接触 | lore `braid_keys.py`，配方 `braid_keys`（配合 `root_weight` 非对称根手柄保持上段垂坠，及逐键 `tip_curl` 末端勾卷） |
| 目标点轨迹（`braid_path`）／整辫拨水（`braid_stroke`） | 辫梢按时间走到给定点（船上姿态、托幼上头、持物、拍水 `kid_brim_splash` 可配非水上 `braid_drape`）；岸边与水上拨水（`bank_beckon`、`water_beckon`）走整辫 7 骨 FK 划水 `braid_stroke` | lore `aquatic_tools.py`，配方 `braid_path`／`braid_stroke` |
| 手骨手势 | 仅限小幅根部姿态与情绪展示：落水冲击、喘息、情绪垂发、挥手 | lore `author.py` 的 `flourish_tracks`、`display`、`flourishes.braid_wave` |

另有两类专用解算：取帽、戴帽、扶帽由 `lore/hat.py` 求解（取戴帽见第 4 节「帽子」；握哪里由片段的 `edge` 指定，从她实际戴着的帽子网格上量，不用 `grip_worn`；放下位置与压帽以帽檐面实际所在的 `brim_seat` 为准，缩放仍绕 `anchor_worn`）；持棍划桨由 `paddle_shared`（`curl`、`aim`、`braid_raise`）铺辫。

### 跟随

- 根骨的摆动作为行波沿骨链传下：每节比上一节晚 `lag_seconds`，相对上一节弯曲不超过 `max_bend_degrees`，两者按 [根, 尾] 渐变（根硬滞后短、尾软滞后长，魔理沙发尾共晚约 0.32 秒）；偏离竖直时每节下垂 `sag_degrees`（支持逐节数组）。魔理沙参数在 `contact-safe/recipe.json` 的 `braid_chain`（保持逐字节基准不变）；其余多骨链由 `braid_chain.all_chains` 自动发现，按 `hair_chain_profiles`（`front_lock`、`ponytail`、`tail`）在 `contact-safe/author.py:finish_chain` 中统一跑行波滞后与重力下垂（含 `be_cradled`、`mouth_bite_hold` 等）；灵梦鬓发与帕秋莉长脸颊发不在片段里做滞后，跟随由游戏内发束物理补上（见「客户端绘制」）。
- 受力窗口 `load`（`start`／`end`／`ramp`／`tension`）让辫子在拉水时收直，出水后放开。
- 一次性片段在最后 `settle_seconds` 内收回滞后，静止与保持姿势不产生滞后。循环片段按周期采样滞后，整条骨链生成后由[动作编译器](motions/variants/contact-safe/README.md#鼓腮与体操)统一闭合首尾。
- `braid_follow`（`contact-safe`）另求最小外摆角：魔理沙辫子不比静止多进皮肤 0.02 以上、辫梢离地至少 0.03，外摆上限 30°；非魔理沙垂发走同一入口内的 `_hair_follow`（参数在 `hair_follow`），跳过片段已手写旋转轨道的骨头以防覆盖情绪／手势；对贴地低帽檐的帕秋莉通过 `model_caps` 把根骨上限压在 `12°` 并通过 `floor_drape_axis: "x"` 把蹲压（`brace`／`press`）避地弯折沿前向（`+X`）下放到 `lock_1..4`（总顺弯上限 `86°`），保持原地向前自然弯曲、不向两侧外张；对蕾米／芙兰把根骨上限压在 `14°` 防穿荷叶帽边。
- 片段自己已摆了中间节的，跟随保留原样；带 `braid_keys` 或 `braid_path` 的片段不进跟随。
- 帽檐依偎（`kid_brim_huddle`）的子油与亲油朝同一方向，坐在她无辫一侧，于是自己的辫子一侧（`+X`）朝她、向她靠；辫子只跟随，垂在两只之间的帽檐上，不被夹住：最先碰到她的是它戴着的帽檐，辫子离她至少 0.22、离帽面与水面至少 0.06（`layout.py --huddle`）。

### 鬓发与脸颊长发（`lock_arc`）

- 灵梦鬓发与帕秋莉长脸颊发各按发质与静止造型区分，不照抄魔理沙或彼此：片段只给发梢弦线（发根到发梢的连线）离开静止的摆角 `[out, forward]`（度，`out` 朝离开头的一侧、`forward` 朝前），由 `braid_keys.Chain.swing` 把整条链弯成一条连续垂坠弧加末端回垂：全链各骨绕同一根轴转，转角按 `flourishes.lock_arc.<组>.weights`（根到尖的曲率份额）分布，根几乎不动，再按 `sag` 让下段回落向竖直，`droop` 让最末一段向竖直回垂；展示的摆角关键帧在峰值处做一次小过冲再落回，总转角解到弦线恰好摆到给定角，单关节不超 40°。静止／待机外廓不变，弯曲只在主动／展示片段里体现。
  - **灵梦（`sideburn`，细鬓发）**：曲率明显上移到纸筒上方的细黑发段（`weights [0.01, 0.10, 0.22, 0.28, 0.24, 0.15]`、`sag 0.35`、`droop 0.42`），柔和过渡进刚性纸筒再由黑发梢自然垂下；湿发扑腾同样保留 `droop 0.36`（不设为 0，避免斜直硬杆），摆幅较粗辫更舒展。
  - **帕秋莉（`cheek_lock`，粗颊发）**：保持原始粗辫贴颊、落地自然向前弯曲的形态，**不往两边打开**（展示与翻桶 `out` 仅 `0°–2°`，摇臀 `≤ 5°`，水中 `3°–7°`），以 `forward_keys` 与 `forward_wags` 驱动前向轻弯，配合较重 `sag 0.52`、`droop 0.52` 让粗发尾在保持段贴近地面不悬空翘尖，整体幅度明显小于灵梦；`be_cradled`／`mouth_bite_hold` 在 `aquatic_tools.braid_tracks` 对帕秋莉单独收紧根骨外摆（`≤ 6°`）并改以前向轻垂。
- 片段里的弧只是目标姿态，各关节同时到位、不做滞后；甩动的跟随、柔软与垂坠由游戏内发束物理（`pose/HairSim.java`）在发根驱动下补出。
- 数据：`flourishes.lock_arc` 里的 `clips` 列出走这一做法的展示片段（其余片段如 `cold_*` 仍只转根骨），`sideburn`／`cheek_lock` 给 `weights`、`sag`、`droop`；`display` 支持 `wags`（外摆轴）与 `forward_wags`（前向轴，帕秋莉用）；扑腾、翻桶与摇臀在 `hair_chain_keys.<骨>` 里写 `group` 与 `guide.keys`（`[秒, [out, forward]]`），可在 `guide` 里覆盖弧参数。种族差别写在这些数据里。
- 水中：灵梦鬓发与帕秋莉长脸颊发是湿发，不受发梢 `y ≥ 1.8` 的水线门槛限制（`appendage_gate` 的 `app_water` 只量非前发的附肢），可以甩出后垂下、发梢入水；强行抬出水面会把弧卷成向上的角。身体、帽子的水线与地面门槛不变。
- 门槛 `author.py:lock_arc_gate`（硬错误）：发梢弦线离静止超过 15° 的每个采样，根骨转角不超总转角 12%，最后三节不少于 40%，单节不超 40%，至少 4 个关节转过 2°，各节同向（最后一节的重力回落除外）。

### 关键姿态（`braid_keys`）

- 每个键 `[t, "rest"]` 或 `[t, {"tip", "root", "arrive", "tip_curl"?}]`：`tip` 是接触点位置，`root` 是辫子离开辫根的方向（保持接近竖直向下、略向外展让开脸颊，如 `[0.24, -1.0, -0.14]`），`arrive` 是到达辫梢的方向，`tip_curl` 是加在 `hand_right_tip` 上的末端勾卷欧拉角，模型坐标。整条辫沿贝塞尔引导线铺下，各节保持原长；片段级 `root_weight`（约 `1.2–1.45`）加长根部手柄使上段自然下垂、弯曲集中在中下段，引导线根控制点下限锁在地面 `y=0.2` 防止下冲折返。
- 键间的 `tip`、`root`、`arrive`、`tip_curl` 走 C1 三次曲线，只在标 `stop` 的键（保持与首尾）速度为零；不标 `stop` 的键辫子连续经过、不停顿不回折。
- 从垂直静止抬起或落回静止时，引导线会折回自身导致关节翻转：这一段的键标 `turn`，改为各骨从上一键的铺放姿态逐骨转到本键（最短弧），离开静止时辫梢先动、辫根后动，回到静止时相反；`swap_lead` 交换先后（贴身低伸而不是先在脸旁卷起时用）。
- `braid_frame: "body"` 让键写在身体自身坐标里，随根骨转身与侧倾；身体在辫子干活时转身的片段用它。
- `rest_frame: "head"` 让静止键之间的发束照原样挂在头上，头转到哪跟到哪；身体在毛发静止时就转头、侧倾的片段用它，否则发束会留在原处扎进脸颊。
- 配方 `mirror` 只是倒放另一个片段的键与身体；需要不同路线（如放下不能原路退回）时另写一段键。
- 片段导出 `tip` 轨道（每个采样的接触点），游戏按它放幼油或画食物。

### 从发梢起力的卷与搂（`curl_limb`）

- 亲子相依（`kin_hug_*`／`kin_nestle_*`）的发束走这一做法（`braid_keys.curl_tracks`）：姿态表 `poses` 按发束长度的七个固定份额（`CURL_STATIONS`）给两个角，`curl` 是离开下垂的角度（0 垂着、90 平伸、更大向上卷），`front` 是朝前的角度；每一节按自己中点在全长里的份额取值，所以一张表供灵梦鬓发、魔理沙单辫、帕秋莉颊发共用，节数、节长与发网改变后只需重新导出。
- 键 `[秒, 姿态名, lead]` 的时间是发梢的：想做的动作 `lead` 为正，发根晚这么多秒跟上；松开落下时为负，发根先落、发梢拖在后面。伙伴一侧用 `curl_keys`，另一侧用 `curl_keys_far`；没有辫状附肢的一侧不动。
- 随孩子大小变的姿态写 `small`／`normal`／`big` 三份，按 `partner_at`（发根到孩子头中心的距离除以发束长）取中间值。身体逼出来的差别各只有一个数：`partner_farther`（帽檐把孩子隔远）、`curl_inward`（发束比绕过去的路长，`round` 里的姿态朝身体收回来）。
- 会碰地时由中下段多卷一点让开，发根不转。被搂的孩子发根不动，只有发梢轻轻搭着、随呼吸收放。
- 贴脸蹭（`snuggle_*`）相贴前把伙伴一侧的发束甩到脑后（`back`，一张表；`any` 让弯不了的单骨侧发也晃一点；被炉形、豆形与家油身体没有空间，沿用收得少的姿态），贴完再落回：辫根不离开原处、只转几度，越往发梢弯得越多，发梢先动。不许上段弯过去、下段仍然垂直——那样露出来的一截像被斩断后整条往后平移，比穿模更不能接受（用户 12-27）；这样甩过之后仍有一点穿模可以接受。单元测试 `CheekToCheekTest` 守着这一条。帽子不在片段里歪，只由 `pose/BrimTip` 推开。大小不同的两只也走这一套：小的往后仰（`lean`）把脸抬到大的脸上，大的压低一点（`sink`），蹭的快慢与同体型一样。静止时朝前斜着垂到地面的发束（帕秋莉颊发）不能直接往后转：发梢先沉进地里，会一下卷起二十度；先朝身侧抬（`out`）再转到后面，收回时原路返回。

### 目标点轨迹（`braid_path`）

- 按时间给辫梢末端在座位坐标里的目标点（模型单位，随身体偏航、平移转动），`braid_chain.arc` 用游戏同一套圆弧解算铺整条辫。
- `"stroke"` 让辫梢走片段 `stroke` 块的划水轨迹（与木棍桨叶同一条）；`[t, "rest"]` 取 `boat_braid.rest`（船上把辫子搭出帽檐、辫梢在檐外水面上方）；`braid_curve: "loop"` 让循环片段的目标走闭合曲线，接缝不折；键后加 `"turn"` 与关键姿态同义。

### 手骨手势

- 只给真正带 `braid_lock_*` 的手骨加手势（`braid_carried`）；同一骨在别的形态上带侧发、前发、马尾，不做手势，只随身体（种族适配见第 5 节）。
- 情绪类用配方 `display`：`braid`（`forward_keys`、`out_keys`、`wags`、`whip`、`lag`，摆动按 `lag` 沿各节延后）、`sideburn`（灵梦鬓发）、`cheek_lock`（帕秋莉长脸颊发束；两者在 `flourishes.lock_arc.clips` 里的片段，`out_keys`／`forward_keys`／`wags` 是发梢弦线的摆角而不是根骨转角，见「鬓发与脸颊长发」）、`tail`（橙的两尾）。`greet` 的 `flourishes.braid_wave` 不平移辫根（无 `root_offset`），把上抬份额拆到 `hand_right`（`root_share: 0.42`）与 `hand_right_braid_1` 并同步绕按各形态 `brim_center` 包围盒自适应缩放的 `hat_hinge` 轻掀帽檐 `hat_tilt: 5.5°`（跳过 `brim_center` 宽度 `≤ 2.0` 的非帽形态如 `marisa_kotatsu`），保留原版干脆直挥的同时消除浮根与穿帽。
- 整体只转辫根时辫子是一根僵直的杆：需要弯曲、卷起或真接触的动作不要用这一做法。

## 3. 运行时

### 能力与占用（服务端）

- `ContactGeometry.braided` 决定谁有辫子可用（魔理沙变种）；某个片段在某形态上可用另看 `ClipMarkers.tipped(资产ID, 片段)`（只有导出了 `tip` 的形态为真），不可用时走嘴的路线。
- 够取：`braidGap`／`braidGrip` 取辫根（直立或低位俯身）到目标包围盒最近点的直线距离减辫长，并要求视线通畅；站位按转向目标后的真实辫根和真实支撑面量。准入与执行用同一个函数和同一个站位，不各算一份。
- `motor/Braid.use` 是辫子此刻拿着什么的唯一权威：`YOUNG`（夹着幼油）、`FOOD`（送嘴途中）、`HAT`（取戴帽）、`STICK`（持棍）、`FREE`、`NONE`。新动作要占用辫子，先在这里登记新的占用来源，不在行为里另设标志。
- 辫子拨水 `motor/action/Beckon`：够取 3 格，拉帽速度是木棍的 0.35，只在片段 `contact` 与 `stroke` 两个标记之间推帽。
- 服务端日志里 `reach=braid hold=brim` 表示辫子托到帽檐；排查辫子没动先看服务端是否请求了该片段，再看客户端收到的动画 ID。

### 选片（`PresentationArbiter`）

- 身体正在执行的动作（Grab、Release、Pick 等）自带片段时，惊慌、溺水、焦躁等接管分支都要先发布该动作的片段与起点（`actionPose`），只换表情与行为，不用通用步态盖掉；只有水中挣扎保留挣扎片段。
- 进食的辫子片段由 `braidMealClip` 指定，表情按片段时间线取样。

### 客户端绘制

- 渲染器播服务端同步的动画 ID；魔理沙辫子的动作完全来自片段时，客户端没有别处能动它。
- 发束物理（`pose/HairSim.java`，游戏 `YukkuriModel.simulateHair` 与离线预览 `RenderPose`／`HairReplay` 跑同一份代码）：只接灵梦（`reimu`、`reimu_face`、`reimu_deibu`）鬓发与帕秋莉长脸颊发；魔理沙辫子仍完全由片段驱动。
  - 链：每条发束一根粒子链，点在 `hand_{side}` 枢轴（发根，播片段姿态，发根发力）、`lock_1..4`、`tip`、发梢骨 `tip_2..` 的枢轴，以及末骨所带顶点沿中心线的最远端（发尾）。
  - 解算：每 1/120 秒一子步。粒子有惯性、真实重力（`9.81×16` 单位／秒²）与空气阻力；各关节相对已解算的上一节按片段弯曲回弹（每节频率 `hz`，发根硬），只阻尼“相对上一节的弯曲速度”（`zeta`），整条发束随头一起动时不受阻尼；各节取片段姿态当时的节长（身体压扁时发束随之变短，解出的就是画出的那条）且只移动子节点；超出片段弯曲 `cone` 度后软推回；`pinned` 个发根粒子（灵梦两节：发根与第一节，藏在额前发根块下）整个跟随片段姿态，既不摆动也不被挤出；`hold` 为一阶拉向片段位置（不存能量）；帕秋莉侧向弯曲刚 `sideBend` 倍（不往两边张）；灵梦纸筒下发梢两节各内建 `10°` 前弯、`8°` 内弯；身体按静止身体表面的水平环（取网格的各角点，各随其相邻两切片骨的混合）挤出，每个粒子和每段的中点各有一个接触距离：静止时它周围发丝顶点实测的内伸量加 `HairSim.SKIN_MARGIN`（0.13 单位，约十分之一像素；余量不超过该处发丝静止时离身体的间隙，静止时贴着或陷进身体的发束不会被推得比片段姿态更远），中点被推开时只动子节点；地面托住（关节的贴地高度是半粗乘所在节的倾斜量，发尾端面可落到地面），二者都按位置法库仑摩擦。
  - 手感：只有用户选定的“轻”一档（灵梦各节阻尼比 `1–1.2`，临界阻尼，只留一点柔软、不回弹），参数在 `HairSim.SIDEBURN`／`CHEEK_LOCK`。身体自己的移动、转身与跳动（根骨的整体运动，含片段里的）发束只感到 `HairSim.FELT`（`0.3`）份，其余随身体一起走；片段给发束自身摆的姿态不打折。关节转角对身体加速度的响应与段长成反比，短的发梢段要比上方发束更硬（灵梦发梢两节 `7 Hz`，帕秋莉末节 `8 Hz`），不能更软。
  - 个体与距离：`State.size`（成长比例 × 形态比例）让小个体更快（频率 ×`1/√size`、重力 ×`1/size`）；`pose/HairLod` 按相机距离分档：16 格内全精度，16–32 格改 1/60 秒子步，32 格外或不在最近 24 只之内不解算、显示片段姿态；暂停时保持，间隔超过 0.5 秒或一帧位移超过 24 单位从片段姿态重开。
  - 解出的点把各发束骨绕片段枢轴转过去，蒙皮、避墙与读骨的代码都看到同一姿态。单元测试 `HairSimTest`／`HairLodTest` 锁定过冲、稳定时间、发根先动、冲击衰减、世界移动、帧率无关、确定性、压扁时节长、贴地弯曲与“发梢不比上方发束转得更急”；`pose/cli/HairPenetrationGateTest` 用四个真实形态的运行时模型播片段（默认走、摇摆、跳、转身、逃跑，`-Dhairgate.full=true` 播全部），给发束蒙皮并量发丝顶点陷进身体网格的最大深度，要求不超过 0.05 单位，并要求灵梦各形态固定发根（静止高度 7.1 以上的发丝顶点）离开片段姿态不超过 0.005 单位。
  - 离线看效果：`preview.py video … --clip 片段~turn`（或 `~hop`、`~walk`，见[脚本说明](../../scripts/README.md)）让发束感到身体的位移与转身；`--before` 的旧侧用旧检出的模型跑同一份解算。
- 托到帽檐 `braid_brim_lift`／`braid_brim_lower` 是制作片段，`ParentCarryPresentation.liftClip` 对帽檐返回空，不再程序弯辫。
- 程序弯辫只剩 `BraidPose.reach`：救援取幼（`BraidFetch` 的 `REACH`／`HOLD`）、低位俯身、`braid_head_take` 与辫子夹着的幼油。解算是 `motor/geom/BraidChain`：圆弧、各节保长、相邻两节转角不超过 40°，过近继续折叠、过远伸直，弯向模型前方并略向下；权重按片段 `contact` 标记缓入。
- 取戴帽时帽子与辫子都照片段画，游戏不再另把帽子挪到辫梢上；地上的真帽子在片段 `grip` 时刻收走，之前画它自己、之后画片段里的帽子，不同时出现在两处。`setHatInBraid` 只在 `grip`～`release` 之间让孕肚抬高辫子时帽子一起抬高。
- 持物：`braid_item_hold` 是陆上持物叠加姿态（船上用 `boat_paddle` 首帧）；配方 `braid_use` 列出辫子自己在干活的片段，这些片段不叠持物，物品若片段没有自己的 `props.item` 就收在帽里不画；一次性片段用 `braid_busy`／`braid_free` 标记与持物姿态交接。没有持物片段的形态把物品画在嘴上（`braidKeepsStack`）。
- 避墙：`WallYield` 让空闲的辫子绕辫根转到贴脸颊为止（硬帽子不参与，见 `WallCut`、`BrimTip`）；正在干活（夹取、够取、持物、托帽、`braid_use` 片段）的辫子不转也不压。压平只用于垂着的发束：姿势把发束摆离静止方向 20–50° 时逐渐不再压（`WallYield.whole`，与 `BellyHold` 同一区间），伸出去的辫子保持形状，像硬帽子一样在方块墙面处截止，碰到同伴时允许略微穿过；把伸出去的整条辫子压到墙面或同伴的分界面上会塌成一团贴在脸边的碎片。
- 身体朝向用服务端同步的 `BODY_YAW`，辫侧放下点才画在真实的辫侧。

## 4. 接触与入水

- 帽檐：辫子短而粗，只够发梢绕过自己的帽檐把它勾住（见下条「帽子」），带不动幼油翻过去。托幼油上帽檐时辫梢从辫侧地面兜起、在身体与帽子外侧走弧线、停在帽檐外沿与帽檐齐平，幼油自己迈上帽檐；放下另走一条路线（先在脸颊外侧卷起，再向外向下一大弧），不原路退回。
- 头顶：辫子在辫侧头外上方的中途点（`braid_head_take`／`braid_head_set` 的过头键）转向，再落到头顶；从静止直接转到头顶会扫过额头与帽子。头顶座位只在没戴帽时提供。
- 帽子：取帽、放帽、扶着、戴帽、理帽都由发梢卷起来**勾住帽檐外沿**（`hat.py:hooked`）。勾法在帽子自己的坐标里固定不变（`GRIP`，按陆生帽与水生圆盆帽各配一组）：辫子沿帽檐朝头的一面出去，隔半个辫粗绕过檐边，发梢折回压在帽顶那一面；帽子翻到哪里，发梢都勾着同一段檐边，上面几节走一条从发根到檐边的弧，余长由弧的深浅吃掉，各节长度不变；陆生帽放在身旁时檐边比发根低、又近，发根要朝着发梢的方向离开（`GRIP` 末项），硬让它先垂直往下会在第二节折出一个死弯。
  - 一个动作从头到尾是一口气，没有站点（用户 12-26：「动作有段落感太机械不生物」「开头歪了一圈没必要」）：从垂着直接伸向帽檐，不先往别处卷一下；每个关节只有一条从头到尾连续的曲线（`hat.py:Braid`），不给中间姿态，不在任何一处停。`phases.braid.holds` 写每次勾住的时间：`reach` `[起, 到, lead]` 发梢先动、发根晚 `lead` 秒；`close` 勾紧的时段可以拖到帽子已经在走；`open` 与 `until` 松开、放手。放手时发根先松、发梢最后（`TRAIL`），各关节按当时的速度做阻尼摆动落回去（`FALL`、`DAMP`，发根几乎不晃、发梢最慢最长），发梢自己会荡过一点再停。
  - 各部分互相搭着走：身体转向帽子时辫子已经在伸，帽子翘起来时发梢还在收紧，提起来身体沉一下，帽子过顶时她伸直，落到头上再让一下（`phases.body` `[秒, 俯仰, 转, 侧倾, 下蹲, 向辫侧, 向后]`）。只有最开头和最末尾是慢的。
  - 帽子的路 `way`（`[进度, 翻转角, "down"／"worn", 偏移]`）跟着勾住的檐边走，开口始终朝着她，像盖子一样扣到头上；离发根太近时辫子要折得很紧，路要往外让。路比辫子长出两成以上时发梢少勾一点，再不够才把各节均匀拉开。
  - 水生圆盆帽戴正后檐边离辫根太远：帽子从高处过来，近侧檐边先翘着、一路落平，发梢在它还没落下时就放手；摘下时发梢伸过去的同时帽子近侧已经被顶起来。
  - 抛着戴（`hat_on_toss`，胆大或正高兴的偶尔这样，帽里有孩子时不抛，规则在 `HatToss`）：`throw` 写离手与落头的时刻、离手时的翻转角和檐边位置，之前从静止加速到离手速度，之后按重力和匀速翻转飞，落头轻轻晃一下；发梢往上一带、不停顿地回来勾正（`via`）。
  - 持棍时木棍跟着发梢、随帽转（配方 `hat.stick` 按时间给方向，不穿身体和帽子、不入水）。
- 嘴：辫长只够到辫侧嘴角外约 2.6 单位处，再近就切过脸角；送嘴的交接是食物从辫梢滑进嘴里，不把辫梢硬塞到唇上。
- 地面：拾取点是片段 `pick` 时刻的 `tip`，比嘴能叼到的位置远；站位按辫梢倒推，不按嘴的够取。辫子不低于地面（`braid_floor`）。
- 碟：饮水与食盆的碟前倾（`DishFit.press`）只压身体、头与头饰，鬓发、脸颊长发与辫子只随头的 reach 前移、不被抬到碟沿；否则前垂的 `tied_lock`／`lock_tip` 在碟沿高度被削平（SP-13 `shop_kin_room`）。
- 水：拨水片段的整个拉水半程辫梢在 `stroke.water` 水面下（`"hull"` 取帽船水线），`contact`／`stroke` 两标记就是实际入水与出水时刻（误差不超过一个采样）；岸边拨水的身体最低点落在岸顶（`root_support: "bank"`，不算辫子），辫子不进岸。帽船里坐着够不到檐外的水，靠向辫侧侧倾、略挪、绷过帽檐并有限拉长。
- 帽船：`hull_gate` 用蒙皮后的辫子和木棍轴核对每种帽船形态与船长偏转取样，任一采样穿入船体即失败；持棍划桨的辫子从辫根垂下、各节向外弯，辫梢伸出帽檐，不从头顶僵直抬起成倒 U。
- 穿插容差：制作门槛 `TOUCH` 为 0.1 单位；辫子进身体按超出静止接触的量算，帽子按各帽件的凸体深度算，托着的幼油用最小与最大两种帽檐幼油圆柱核对身体与帽子。

## 5. 种族适配

- 仰面滑行、挣扎与起身（`supine_slide`、`supine_struggle`、`supine_getup`）时世界向下对应身体局部 `+Z`。魔理沙单辫由 `lore/author.py:supine_braid` 从原处的辫根沿头侧垂下，只转关节，倒地时甩一下，翻身时发梢最后跟上；够不到地就悬着，轻微碰脸可以接受。被炉形的辫子被围裙前缘挡住，只能小幅后弯。挣扎每圈首尾都用滑行末帧的俯仰和压缩量，使发梢在换段时保持原位。灵梦鬓发与帕秋莉长颊发仍随发束物理解算，单骨侧发随身体转动。
- 水生魔理沙共用魔理沙的身体和辫子片段。核对仰面动作时用 `--model marisa --hat-prop aquatic_basin_hat --hat-form aquatic_marisa`，低机位正面看泪脸，侧面看辫根与帽檐的间隙。游戏与离线预览共用 `Overlays.basinHat`，仰躺时后檐贴地，起身后帽子仍被推在脑后。
- 辫子扶帽（`hat_straighten`，`lore/hat.py:compile_straighten`）：帽子只在辫梢扣住帽檐期间移动，辫梢每个采样都钉在帽檐同一点上，看上去才是辫子推的。帽檐是大平板，够到帽檐上方时走弧线求解会从板中穿过；辫链改沿贝塞尔曲线从檐下绕过檐边，发梢折在檐上；伸出去时发梢先动、发根后跟，收回时发根先落。伸长靠把各节分开（`position` 轨道，最多 1.30 倍），发束大小不变。歪帽的起始姿态与 `basinHat` 的收尾同一公式，换段不跳。

- 按用户 2026-11-27 验收口径，**翻垃圾桶与水中扑腾的发束／尾部适配严格按种族分工**：
  - **魔理沙**（`marisa`、`marisa_face`、`marisa_tsumuri`；`house_marisa` 仅水中扑腾）：7 骨单辫链（`braid_chain`），`bin_nose_in` 用 `braid_keys`（`root_weight` + `tip_curl`），`water_flail`／`water_struggle` 用 `hair_chain_keys`。被炉／稀发／豆形魔理沙留在嘴／纯身体路线。
  - **灵梦**（`reimu`、`reimu_face`、`reimu_deibu`）：6 骨纸筒鬓发链（`sideburn`），`bin_nose_in` 与 `water_flail`／`water_struggle` 均用 `hair_chain_keys`（小根角 `root_max ≤ 10°`、上段逐节缓弯、纸筒节刚性、发尾发力）。`house_reimu`、`reimu_bean`、`reimu_sparse`、`reimu_wasa*` 留在嘴／纯身体路线。
  - **帕秋莉**（`patchouli`）：6 骨长脸颊发束链（`cheek_lock`），`bin_nose_in` 与 `water_flail`／`water_struggle` 均用 `hair_chain_keys`（根部贴帽檐下方几乎不动 `root_max ≤ 10°`，中下段下移权重并加重力下垂 `sag` 与向下末端 `tip_keys`），情绪片段配克制的 `display.cheek_lock`。
  - **橙**（`chen`、`chen_longtail`、`chen_roundtail`）：默认翻桶用嘴（`bin_nose_in`）、扑腾用纯身体（`water_flail`／`water_struggle`）；**偶尔**按胆量随机（25%–40%）改播双尾专用片段 `bin_nose_in_tail`／`water_flail_tail`／`water_struggle_tail`（仅驱动 `chen_tail_left`／`chen_tail_right`，侧发 `loose_hair` 保持自然不乱动）；其中 `chen` 与 `chen_longtail` 使用 7 骨 `hair_chain_keys`（`hair_chain_bones` 支持 `seg` 前缀），`chen_roundtail` 保持单骨 `appendage_keys`。
  - **其余全部种族**（爱丽丝 `alice`、妖梦 `myon`／`myon_redeye`、蕾米莉亚 `remilia`、芙兰朵露 `flandre` 等）：翻垃圾桶只用嘴，水中扑腾只用纯身体，不做发束或翅膀主动扑腾／翻桶适配；侧发是单骨，只通过共享 `contact-safe` 的 `_hair_follow` 获得被动避脸与避地（不做骨链与行波）。
- 部位分类器 `author.py:appendage_group(model, bone)` 只将上述四类真正参与动作的部位归为 `braid_chain`、`sideburn`、`cheek_lock`、`chen_tail`，其余发束与翅膀一律归为 `loose_hair`（不参与主动驱动）。`hair_chain_keys` 与 `appendage_keys` 编译时统一过 `appendage_gate`（身体、头饰、地面、扑腾入水深度、身体局部系眼部不遮挡、单步转角 ≤ 40°、循环闭合，并打印 `root_max` 与 `distal_max`）；灵梦鬓发与帕秋莉长脸颊发在整条链都有轨道的片段上另过 `lock_arc_gate`（见「鬓发与脸颊长发」）；魔理沙的 `hair_chain_keys` 片段同步过 `braid_keys.continuity` 并导出 `tip` 轨道。
- 魔理沙各形态的取舍见第 1 节的表；把片段推广到新形态前在该形态上跑门槛，过不了就留在嘴或纯身体路线并写明原因。

## 6. 已踩过的坑

- 接管分支盖掉动作片段：惊慌步态盖住了托幼片段，辫子不动。任何新增或修改的接管分支都要先发布身体动作自己的片段。
- 删掉程序路线后片段成为唯一来源：之后任何选片遮挡都会让辫子完全不动；改选片要用托幼、接生等辫子场景冒烟确认日志里片段实际切换。
- 引导线折回自身：从垂直静止抬起时关节每采样翻转上百度、末端多转一整圈。用 `turn` 键；导出按游戏的逐通道欧拉插值核对，单节一个采样转动不超过 40°、通道不跨半圈。
- 直线转向穿脸：静止直接转到头顶扫过额头。转向先到辫侧头外上方的中途点。
- 倒 U 与单铰链：持棍辫根抬得太高成倒 U；辫梢瞄准只转末两节像一个铰链。辫根下垂、逐节外弯，瞄准份额铺到全部关节并逐节延后。
- 均匀滞后像一根弧：滞后与弯曲上限必须从根到尾渐变。
- 跟随叠到已铺好的辫子上：关键姿态与目标点片段排除在跟随之外。
- 交接时物品跟着辫梢扫过脸：持物交接要么整段收着，要么片段有自己的 `props.item` 并过 `stow_gate`。`stow_gate` 对水生形态量的是实际戴着的圆盆帽道具（不是模型自带的帽子）；辫梢毛团自身长度以内的帽檐穿越算作握持本身，不计。
- 岸上持棍碰最宽的帽檐：岸上持棍姿态（`braid_item_hold` 及拾起、放下两端的 `held_item.dir`）的木棍要从水生圆盆帽放大后的帽檐外缘之外经过；帽子戴深后檐缘更低，木棍倾角不够就会从檐缘穿出。
- 帽子翻过来后木棍入水：木棍方向按时间分段给出，并核对最低点高于水面。
- 无辫形态物品消失：判断“辫子收着物品”只用一个函数（`braidKeepsStack`），无辫形态画在嘴上。
- 客户端朝向落后：用服务端同步的身体朝向，否则辫侧放下点画到身后。
- 共用骨架带进辫链：重新制作其他种族时剥掉辫链，否则编译崩溃或侧发被当辫子弯。
- 垂发前摆过大盖住眼睛：情绪前摆先看正面渲染条。
- 送嘴贴脸：嘴边键离开脸颊，`pose_check` 辫子与身体为 0；帽子净空在门槛边缘的片段要在报告里写明。
- 片段尾段压住下一表情：辫子进食片段结束前清掉进食状态，后续表情才能出来。
- 分家族导出与全量导出字节不一致：改完用 `export.py --rebuild-motion` 重建，再 `--check`。
- 够取量错站位：辫梢够取在转身后、从实际站位量；准入与执行同一几何。
- `braid_path` 目标离辫根过近时向内鼓进脸颊：`braid_chain.arc` 始终向前略下拱出余长，前探勾檐（如 `water_hat_climb`）时若目标离辫根明显短于辫长，中段会鼓进 `+X` 脸颊；把前探与勾檐关键点保持在外侧且距辫根约 8.5–9.8 模型单位（近绷直），即可避开脸颊并通过 `pose_check` 0 穿插。
- 引导线两头切向对向折成发卡：`braid_keys` 的 `root` 与 `arrive` 反平行或对向会让中段单步翻转上百度；高抬与拍水保持两头均偏下（`root.y < 0`、`arrive.y < 0`）且 `P0→P1→P2→P3` 沿外展轴单调递增，单步可压在 10° 内。
- 变体 `braid_keys` 被旧分支抢走或叠手势：`author.py` 的 `state()` 只把 `braid_brim_lift`／`braid_brim_lower` 交给 `BRAID_KEYS['state']`，有自写身体的新 `braid_keys` 片段要自己处理身体且从 `flourish_tracks` 移出，避免双写 `hand_right`。
- 推广到非标准形态漏查静止帽檐深度：`braid_keys.gate` 按含 `body_surface` 的部件找身体皮肤；先量静止 `braid_hat` 确认辫根严格低于帽檐底，再跑主动片段门槛，过不了就留在身体路线。
- `RamContact`（`Shove`）把辫子顶点算进最前伸 `-Z`：用 `Shove` 的辫子片段（如 `bin_nose_in`）把辫梢世界 `-Z` 控制在站位到目标面距离内，否则电机反推身体后退。
- `braid_path` 不约束辫根出射方向导致辫根穿帽：`braid_chain.arc` 抬高或前探目标时会直接转动 `hand_right` 根骨，使 `braid_lock_root` 穿入自身帽檐与帽座（`brim_center`／`hat_base`，`water_hat_climb` 曾达 +0.52 单位）；且 `braid_path` 片段不走 `braid_keys.gate`。需要高位前探勾檐的动作改用 `braid_keys`（`braid_frame: "body"`），把 `root` 方向保持向下略外展（如 `[0.55, -1.0, -0.1]`），让辫根先从帽檐下垂出再向前弯曲，并用 `braid_keys.gate` 核对 `braid_hat <= 0.1`。
- 单骨长发束水中扑腾下沉超深与帽檐冲突：灵梦、爱丽丝／妖梦、帕秋莉与捕食种的静止侧发／鬓发下沿低至 `y=0.00..1.90`，叠加扑腾时身体下沉（`-0.4`）与侧倾（`-6.5°`），发梢会压进水线 `1.8` 以下（灵梦与帕秋莉的湿发不受这条限制，见「鬓发与脸颊长发」；爱丽丝、妖梦等单骨侧发不做扑腾适配）；捕食种侧发向后延伸至 `z=+4.1`，负 `Rx` 会把后段抬进帽边，须保持 `Rx ≥ 0`。
- 橙的长尾与圆尾几何差异：`chen_longtail` 尾长至 `z=21.38`，扑腾时身体抬头（`+7°`）会把尾部大幅下压，必须全程抬尾（`Rx ≤ -6°..-16°`）并在翻桶时减小转体偏航（`96°`）以控制 `RamContact` 最前 `-Z` 在 `11.6` 内；`chen_roundtail` 球尾前缘伸到骨枢轴前方（`z=4.50 < 6.27`），过度负 `Rx` 反而压低前缘，且埋在臀窝内的根塞（`rest_z < pivot_z`）与露在体外的尾身须分开核对。
- 非凸／开口头饰穿插误报：蕾米莉亚／芙兰朵露的圆形帽边（`predator_cap_ruffle`）与灵梦后垂丝带（`bow_tail_mid_*`）不是单盒体，直接用三角有符号距离会在开口面背侧产生十余单位误报，用世界轴 AABB 又会在身体偏航／侧倾时膨胀并吞进圆边外的空角；`appendage_gate` 在身体根骨局部系内做 AABB 预筛并核对实际表面顶点距离（`< 0.45`），杜绝误报同时抓住真实穿帽。
- 头饰部件并进不相邻的面会误报或真挡辫子：`appendage_gate` 对超过 36 个顶点的头饰部件用整件包围盒加邻近顶点判断，家魔理沙帽檐内衬并进 `brim_center` 后，辫根从衬里外侧经过也算碰到，改挂在同宽的 `hat_taper_1` 上；被炉垂被的侧前沿低于辫根时，`kin_hug_right*` 抬起的辫子会从布里穿出，下沿抬到 `y=7.55` 后全部片段通过。改头饰外形见[位置适配](presentation/placement-fit/README.md#细部造型)。
- 辫根直抬成触角与单骨硬转：旧版 `water_flail`／`water_struggle` 的 `arrive.y < 0` 令辫梢上翘、根部斜抬 > 30°，灵梦与帕秋莉旧单骨更是从根部硬转 60–80°；改用多骨链 `hair_chain_keys`（根角 ≤ 20°、弯曲集中在中下段并带行波 `lag` 与重力 `sag`、末端 `tip_keys` 甩拍）和 `braid_keys` 的 `root_weight`（`1.2–1.45`）+ `tip_curl`，彻底消除触角感。
- 贝塞尔根手柄下冲与反平行折返：`braid_keys.Chain.lay` 若 `root_weight` 过大（`1.8–2.0`），低位目标会让第一控制点钻到地面下形成折返，而把该控制点的 y 下限错误锁到 `min(r.y, tip.y)` 又会把高位托举（`braid_brim_lift`）顶进帽檐；下限只锁在地面 `y=0.2`，同时保持 `root` 与 `arrive` 朝同侧外展（`root.x > 0, arrive.x > 0`，绝不反平行）、出入 `rest` 加 `turn`，单步角即可稳定在 30° 以内。
- 新加发束子骨必须追加到 `rig.bones` 末尾：在 `hair-chains/author.py` 切分灵梦／帕秋莉发束时，把新增骨全部追加在骨架末尾，不移动既有骨索引，避免破坏 `reimu_face` 等共享权重供体的索引映射。
- 跨整段线性蒙皮叠加单关节大弯角导致发束根部内拉变细：旧版灵梦 4 骨鬓发在 `[6.65, 9.328]` 整段线性混入 `lock_1` 权重，且扑腾时 `hand` 转 `21°`、`lock_1` 单节转 `45–47°`，把 `lock_1` 枢轴上方顶点反向拉向头内，令根部截面缩至 `0.78–0.83x`、内侧拉伸 `+49%` 并在太阳穴露缝；改为灵梦 6 骨链（`lock_1..4` 分布在 `7.80/6.55/5.25/4.00`）配以关节枢轴为中心的分段 smoothstep 蒙皮（`hair-chains/author.py:_joint_intervals`，灵梦与帕秋莉共用，根骨顶部刚性不反向受拉、纸筒段 `y ≤ 4.00` 刚性防穿筒）并把扑腾根角压至 `≤ 10°`、单节弯角压至 `≤ 27°`，根部截面恢复 `0.94–1.00x` 且静止轮廓零变化。
- `aquatic_tools.braid_rotation` 对左右 `hand_*` 对称套用大幅甩动会把魔理沙非辫子侧短鬓发（`hand_left`）当成第二条辫子乱甩，且只转根骨会把 7 骨单辫举成硬杆（如旧 `boat_thrown` 的 `side*(64+...)`）；魔理沙主动甩辫片段须把 `hand_right` 交给 `hair_chain_keys`（小根角垂坠、行波滞后与末端发力，经 `appendage_gate` 与 `braid_keys` 连续性核对），`hand_left` 仅保留小幅重力／惯性跟随。
- 共享跟随旧版只认魔理沙单辫：`braid_chain.follow` 与 `braid_follow` 原本只查找 `hand_right_braid_*`，导致灵梦、帕秋莉、橙的多骨链在通用步态／蹲压／怀抱里退化成单骨硬杆或穿脸钻地；改为 `all_chains` + `hair_chain_profiles` 与 `_hair_follow` 统一处理，且 `_hair_follow` 必须跳过片段已手写旋转轨道的骨头，防止覆盖 `display` 或手势。
- 侧发不是辫子：只有魔理沙单辫、灵梦鬓发（当手用）与帕秋莉长脸颊发算辫状附肢；爱丽丝、妖梦、蕾米莉亚、芙兰朵露的两侧垂发加骨链与行波是误判，已撤回，新种族先问“有没有明显发辫／当手用的发束”再决定是否做骨链。
- 鬓发与长脸颊发像手、像几节刚体：只转根骨整条发束像大臂；逐节同号份额乘一个信号再叫根先动（旧 `distal` 加根先行滞后）也只是弯成弧前一节节转的杆，末梢最后才动。改为按「鬓发与脸颊长发」一节的弧形解算（发梢弦线摆角、根几乎不动、曲率向发梢递增、下段受重力回落），展示与扑腾／翻桶都走这一条；`cold_*` 幅度 ≤ 6° 且首末帧须与彼此相等，仍只转根骨。
- 片段里手写跟随做不出头发的柔软：末梢先动的逐节滞后、行波滞后与下垂在五轮里仍被看成僵硬、末梢没有弧度；跟随、垂坠与落地弯曲改由游戏内发束物理按发根驱动实时解出，片段只给目标姿态。
- 贴地长发束加低帽檐不能靠外摆避地：帕秋莉脸颊长发静止已贴地（`y=0.00`）且自然向前弯曲，蹲压（`brace`／`press`）或展示时往两边打开（Z 轴外摆）会顶帽檐或张成宽翼；通过 `hair_follow.model_caps.patchouli` 的 `floor_drape_axis: "x"` 把蹲压避地弯折沿前向（`+X`）铺到 `lock_1..4`，情绪与主动片段以 `forward_keys`／`forward_wags` 贴地前弯且保持幅度小于灵梦，水中扑腾把受侧倾下沉一侧（`water_flail` `t=1.28s` 负横滚下沉 `hand_right`）的前向高拍提前 0.06–0.10 s 抵消行波滞后即可不外张而过 `app_floor`；蕾米／芙兰根骨仍锁在 `14°` 避荷叶帽边。
- 情绪内摆扎脸与扑腾上段过重：灵梦 `display.sideburn` 负 `out_keys` 与大 `wags` 会把纸筒与发尾扫进脸颊（`mood_flutter` 曾达 `+0.39`、`cold_thaw` `+0.15`），须保持外让并压低根角，且保持 `cold_curl` 末帧、`cold_stiff` 与 `cold_thaw` 首帧同值衔接；帕秋莉 `water_flail`／`water_struggle` 旧做法把发束抬成水平象耳；强行把湿发抬出水线（发梢 `y ≥ 1.8`）还会把弧卷成向上的角（弦线 70° 以上，像两只角），所以水线门槛不再约束前发，弦线摆角留在 `24°..58°`、发梢可入水，只受地面（`app_floor`）限制。
- 切分双尾多骨链须同步改变体构建与客户端卷尾：橙与长尾橙的 7 骨双尾追加在 `rig.bones` 末尾，`rare-forms/build.py:build_tail` 须按根尾骨枢轴做缩放并同步变换追加子骨枢轴（圆尾保持单骨）；客户端 `CarryTailCurl.java` 须按每个尾部件自身绑定骨求逆，避免子骨运动时尾段错位。
- 情绪甩辫用被动跟随会无力下垂：`puff` 与 `puff_teary` 初版用 `display.braid`（`whip: 0`）只动根骨 `30°`、靠 `braid_chain.follow` 被动拖曳，导致发梢始终指向水平以下（`-31°`）且末端无发力；改为魔理沙专用 `hair_chain_keys`（快速行波 `lag=0.018s`、小根角 `root_max ≤ 18°`、强中下段与 `tip_keys` 末端双甩发力，并按模型缩放 `house_marisa` 保持 `app_hat ≤ 0.08`、`exclude` 跳过 `marisa_bean`/`marisa_kotatsu`），双甩峰值发梢越过水平线、角速度接近 `greet`，且因中段已写轨，`finish_chain` 自动跳过、不叠加第二层滞后。
- 岸边与水上拨水（`bank_beckon`、`water_beckon`）禁用 `chain[1:]` 锁根 + 水上 `braid_drape`：原做法把 `hand_right` 冻死并把身体局部系 `arrive_pull`/`arrive_recover` 塞进短距回程，导致 `hand_right_tip` 在末端反向扭转甚至整圈旋转（`bank_beckon` `rx` 跨 `130°`、`water_beckon` `418°`）；现已删除水上 `braid_drape` 支路（保留非水上 `kid_brim_splash`），改由 `aquatic_tools.braid_stroke_tracks` 驱动全部 7 骨在避帽区整根划水（`bank_beckon` 保留 21–24.5° 侧倾、`tilt_max=26` 与单条 `braid_length_scale=1.08` 抵消 0.86–0.90 压缩还原 9.7 单位原长，`water_beckon` 不加缩放），同时过 `stroke_gate` 与 `aquatic_tools.py --audit`（根骨幅、末端转幅、单步、戴帽净空与不遮脸）。
- 循环节拍动作（如 `rump_dance`）不用 `display.wags`（`bump` 在首末帧收零会造成循环接缝死点且无重力下垂与门槛），改用多骨链 `hair_chain_keys`（圆尾橙仍用 `appendage_keys`）做无缝循环行波、重力垂坠与 `appendage_gate` 校验；同时，绕面部旋转 `soft_head_slice_*_bend` 摇臀时须在脸部高度区间保持旋转角无梯度（标准体 `h ≤ 0.80`、家油 `≤ 0.86`、豆形 `≥ 0.62`），否则负偏航半程时粗糙脸颊三角会切到嘴／眼贴片前方。摇臀舞的发束与尾巴不手写逐拍键：键表写成 `{"rest", "plus", "minus"}` 三个姿态，由 `author.py:dance_pose_keys` 按身体同一套节拍（`DANCE_BEATS`，左甩甩右甩甩）展开，改节奏只改一处；身体前倾时垂坠发束仍朝世界竖直，脸颊会前压进发束，且脸部区（`slice_amp_low`）与头顶（`slice_amp_top`）的扭转差越大，脸颊越会挤进鬓发根部：带鬓发／长颊发的形态把两者拉近（灵梦 `11/9`、Deibu `10/9`、帕秋莉 `6`），甩臀幅度交给 `rump_sway`／`rump_roll` 承担。
- 前倾加深会让甩到外侧的辫子扫进身体：水生戴帽摇臀 `rump_dance_aq` 前倾 −20° 时照搬魔理沙 `rump_dance` 的辫子三姿态，`app_body` 到 `+0.16`（0.6 s，屁股甩到 +X 侧）；把 `root_keys` 的静止／外甩根角加到 `7°／19°`、`drive_keys` 外甩加到 `38°` 后降到 `+0.03`。辫子贴身的余量随前倾缩小，加深前倾先重跑 `appendage_gate` 再看画面。
- 发束像果冻：拉向片段世界位置的弹簧（`follow`）只有一个小阻尼时阻尼比约 0.35–0.4，过冲 25–30% 并弹两三下；保长投影与角度硬夹不清速度，修正变成抽打。改为只拉向“相对已解算上一节”的片段弯曲、只阻尼相对上一节的弯曲速度（接近临界），整条随头动不受阻尼，惯性给滞后、重力给垂坠；保长只移动子节点。Mueller 的跟随修正速度回减（DFTL）在重力下会沿下一节斜向持续推上一节，把魔理沙斜出的发尾段带着整条辫子静止外漂约 0.2 单位，所以不用；测试必须量过冲与回弹次数（只量滞后与静止会放过果冻）。关节都近临界时，整条发束随转身甩出、停下时仍会甩过头：转 90 度，灵梦鬓发拖后 8 度、停下后甩过头 5 度，用户 12-26「特别是转身的时候总会弹一下」。只调关节软硬治不了（那是整条发束对身体加速度的响应），减小发束感到的身体运动份额（`FELT`）后拖后 2 度、过头 1 度（`HairSimTest.aTurnLeavesAHintOfSoftnessNotABounce`）。
- 发梢细碎抖动、末端像三角尖：粒子链每节的转角对身体加速度的响应与段长成反比。灵梦纸筒下 1.2 单位的发梢曾排三节（段长 `0.6`／`0.4`／`0.1`，而发束宽 `1.07`），频率又给得全链最软，跳跃、转身、甩发时这几节每帧转 `16–85°`（上方发束不到 `4°`），关掉地面、身体接触、内建弯曲与角度软限都不变；末节又比发束细一圈（`0.74` 对 `1.07`）套在发束里，轮廓成台阶，抖起来就是一个细碎变动的三角尖。发梢骨的段长不短于发束宽度（现为两节各约 `0.6`），发尾与发束同宽做成平头，短段的频率不低于上方发束；`HairSimTest.tuftTurnsNoFasterThanTheLock` 以旧的三节软发梢作对照卡住这一条。
- 落地时发梢凭空横甩：解算的节长必须取片段姿态当时的节长，不能取静止节长。跳跃落地与蓄力时身体压扁，片段里的发束各节随之缩到约 `0.89` 倍（灵梦整条短约 `0.9` 单位）；解算按静止节长保长时，算出的发束比画出的长，发尾在解算里砸到地面、发梢整节被放平，画面上却是悬在离地 `0.5` 处的发梢突然横甩，末骨一帧转 `34°`。改为每子步取片段节长后同一段每帧不超过 `3°`（`HairSimTest.squashedBodyShortensTheLock`）。查这类问题先把解算粒子高度与画出的骨枢轴高度并排打出来，二者不一致就是解算与绘制用的几何不同。
- 压制持续压扁（`pinned_struggle`，`sy=0.640..0.683`）下的接地、压帽与贴地发束：`lore/author.py` 新增 `root_support: "body"` 仅按 `body_surface` 落地，避免帕秋莉长脸颊发或魔理沙辫子在未变形前压低整体包围盒把身体顶离地面；`placement_fit.json` 把魔理沙 `hat_follow` 枢轴下移至 `y=8.994`（低于头皮发盖顶 `10.61`），经 `headwear_press_tracks` 同步抬升 `position.y`（`+0.90..0.96`）、水平柔展（`1.07..1.09`）并保持水平柔压 `scale.y=0.41`（避免前倾压低帽墙导致头皮从帽带上方穿出）既保留尖帽轮廓又零穿头皮，同时在 `appendage_gate` 前编译以按实时压帽核对辫子净空；深压下魔理沙辫子、灵梦鬓发与帕秋莉长颊发须兼顾 `HairSim` 实时重力不沉地，橙双尾则锁住根骨零偏转（`root_keys=[0,0,0]`）并由 `seg_1..5` 外展摆动以杜绝尾根互穿与穿体。
- 魔理沙辫根变细、露空与摇臀穿体：旧版 `placement-fit` 对 `braid_lock_root*`/`lobe_0` 做了 `taper`/`drape` 剪切，把辫根拉成细楔；另造外凸发包或圆管套既显异物又易在大摆角穿帽或露缝，而双骨线性蒙皮在 `boat_paddle_braid`／`hat_on` 大抬角下会把横向编织瓣拉薄成丝带。现直接保留刚性交错体素编织瓣（不另加发包／管套，跳过上段 `taper`/`drape`）配齐平鬓角贴片 `hair_temple_left/right`；并因 `rump_dance`／`rump_dance_aq` 的头片 `soft_head_slice_26..28_bend` 绕面心横摆 `+1.32` 单位而原版 `hand_right` 未随行，在 `lore/author.py:apply_rump_braid_follow` 为 `braid_root_follow: true` 的摇臀片段给 `hand_right` 补齐同高度头片平动与偏航跟随，令入发辫根随头片同摆而不被头部扫穿。
- 侧发拢住孩子（`kin_hug_*`）时从发根抬起整条，看起来像从肩膀抡起一根棍；孩子的鬓发由跟随避地时发根转 20° 以上也是同一毛病。改用 `curl_limb`：亲油先侧倾靠过去、孩子贴紧，发梢先卷起、领着绕过孩子头顶落到外侧，发根转角最小。落点给孩子的眼睛留空；帽檐、软帽挡住上举的发束时用 `hat_tip` 抬帽，不压低发束；被炉的垂被落到地面，孩子贴紧时只能微抬（`gain` 0.3），再抬另一侧就压进地面与自己的辫子。
- 伸辫子的一瞬间辫子塌成一团（用户 12-26，`hat_on`）：发束不参与片段交接的混合（`pose/ClipBlend` 把发束固定在新片段上，免得穿脸），所以新片段首帧摆成什么样，游戏里下一帧就是什么样。旧 `hat_on` 只是 `hat_off` 倒放，首帧辫梢已经搭在地上的帽檐上，画面里就是垂着的辫子一帧变成檐边一小团。一次性辫子片段的首尾帧都要是垂着的样子（接着握住不放的除外，如 `hat_off` 接 `hat_hold`），伸出去的过程写在片段里。
- 片段播完那一刻倒回首帧：一次性片段配了 `loop: true` 的演出行（`presentation/moments.json` 的 `behavior_hat_*`），演出行的时钟在片段结束那一刻绕回 0，帽子已经戴好又闪回地上一下。一次性片段的演出行写 `loop: false`。
- 辫子没有弯、发梢扎进帽檐（用户 12-26，`hat_on` 第一次返工）：「弯曲是要从末端开始发力的，而不是发根哦」。原来让每一节都指向帽檐上的同一点（余量只留 1.5%），得到的就是一根从发根甩起来的直棍：中间各节只弯 4–8 度，发根转 108 度；发梢错开 0.35 的时间也看不出来，因为混合的是各节的朝向，不是关节的弯。要看得见弯，目标姿态本身就得是弯的，并且按关节自己的转角从发梢往发根依次到位。
- 握点高度过期：陆生帽被 `placement-fit` 调低 1.5 之后，`grip_worn` 还是旧高度，发梢整段路都穿在帽檐板里。握点从适配后的网格上量；量的时候只取 `parts` 引用的顶点，适配换下来的旧顶点还留在顶点表里。
- 方发梢在檐边打滚：发梢截面是方的，帽子翻身时它相对檐边转到 45 度，棱角就会陷进帽檐 0.3–0.5。勾住时发梢不转，这段扭转由上面几节平摊。
- 帽子跟着身体一起被压扁：帽骨挂在身体下面，她一蹲，地上的帽子也跟着变形，辫子瞄准的却是没变形的帽子，两者能差半个单位。帽骨用自身缩放抵消蹲压，辫子只认画出来的那顶帽子（`hat.py:bone_track`）。
- 只盯着发梢量：从身前放完帽子收辫、或发梢往前伸到帽檐底下时，发梢离脸很远，中间第二节却切过脸颊（`pose_check` 量到 1.09 和 0.98）。整条辫子用 `pose_check --metric pass` 量，不只量末几节；持棍的片段改了去路要重跑 `stow_gate`。
- 段落感（用户 12-26，`hat-braid-r2`）：每个姿态键之间各用一段缓入缓出，等于命令所有关节在每个键上同时停下来。量出来是整条辫子、帽子、身体的速度在 0.57、1.04、2.0 秒一起掉到峰值的 5%。改动作先量速度曲线：每个关节、发梢末端、帽子、身体各一条，中段不许有停顿，全体合计不许一起掉下去；缓入缓出只放在整段的头尾，中间的转折由重叠的曲线带过去。身体的键也一样，靠到位以后不许停在那里等辫子。
- 辫子忽然折一下：同样长度的弧不止一条，弯得更深、绕圈的那条也够长，解在两条之间跳就是一刻之间折过去几十度。`hat.py:laid` 从最浅的弧往深里找，取第一条够长的。
- 弯曲处透出背景：发束自身的网格要闭合，同一位置的顶点必须绑同样的权重。`placement-fit` 细分边时曾只取一端的权重，灵梦鬓发发根附近两侧三角形取到不同的值，一弯就裂开；中点现在取两端的平均（`author.cjs:between`），任何弯曲都不裂。
- 怀孕：头连同所有发束作为一个整体抬高并略微长大（`pose/Belly` 的 `WORN` 层），自身形状不变，不许按离地高度去拉伸头发；发束物理在头的坐标里让开肚子，并按抬高量放低地面（`HairSim`）。鬓发和辫子护着肚子是叠加在片段姿态上的骨骼角度（`pose/BellyHold`，角度在[怀孕身体](body-standard/features/pregnant-body/README.md)的 `pose.json`）：片段把整条链累计转过约 20–50 度时逐渐让出，收回时平顺放回，所以新片段不用为怀孕另做一份。改孕体或辫发后用 `scripts/preview.py strip ... --belly 1` 看魔理沙、灵梦、帕秋莉。

- 辫梢在贴身近处做事会把整条辫挤成一团：各节长度固定，辫根到辫梢的距离只有辫长的七成时，中段鼓成一坨，看着像塌缩，`braid_keys.gate` 照样通过。近处的幼油、食物靠身体退后让出距离，使伸直率保持在八成半以上（`motions/variants/lore/care_acts.py` 的 `step`：扫退 0.08–0.3 个身高，拍背退 0.36）；抬起时宁可抬低一点也不收短。
- 动手前等待很久的 `braid_keys` 片段，辫子会在等待里慢慢漂走：`"rest"` 键只按它后面那一段的长度收回到真正的静止，等待段比起手段长时两头接不上。把等待切成不长于起手段的几段 `"rest"`（`care_acts.py` 的 `braid_rows`）。

## 7. 检查方法

命令在仓库根目录运行，`<py>` 见根目录约定，用法详见[脚本说明](../../scripts/README.md)。

- 导出与门槛：`<py> scripts/export.py motion <片段> --beats <节拍文件> --model marisa,reimu,patchouli,chen,alice` 导出所属家族，检查整身倾角、`braid_*` 片段的辫节连续性、节拍姿态报告并出渲染条；`--check` 不重导出。带辫子的家族：`brim-carry`、`braid-eat`、`dig`、`distress`、`aquatic`、`badge`、`paper`、`braid-water-rescue`、`bin-rummage`、`predator-pin`，跟随类在 `motion-corrections`。
- 辫子与发束专项：`<py> standards/yukkuri-library/motions/variants/lore/braid_keys.py --check` 对魔理沙关键姿态片段跑辫子、幼油与身体、帽子、地面的穿插门槛，对全部 `braid_*` 与 `hair_chain_keys` 辫子片段跑连续性；含 `hair_chain_keys`／`appendage_keys` 的变体在 `lore/author.py` 编译时自动跑 `appendage_gate`（核对 `app_body`、`app_hat`、`app_floor`、扑腾 `app_water`、`eye_hits`、单步转角、循环闭合与 `root_max`/`distal_max`；鬓发与长脸颊发片段再跑 `lock_arc_gate`）；`<py> scripts/export_motion_corrections.py --check` 核对整份动作覆盖；`aquatic_tools` 的 `stroke_gate`、`held_gate`、`stow_gate`、`hull_gate` 在水上家族导出时自动跑，`<py> scripts/check_pose_consumers.py <基线> --lore --stow` 复核持物交接。
- 离线看图：`<py> scripts/preview.py strip <主题> --model marisa --clip <片段> --times ... --view 0 4 --view 90 4`，至少看正面（辫子在画面左）和辫侧；`--wall` 看避墙；`--before <ref>` 出新旧对比。划桨与拨水看 `lore/aquatic_paddle_preview.py`（`--form`、`--against`）与 `lore/aquatic_strokes_preview.py`。逐帧数值用 `<py> scripts/pose_check.py --model marisa --clip <片段> --t 0:<时长>:0.05 --metric tilt,pass[,wet]`。
- 读哪些帧：每个标记时刻（`contact`、`lift_start`、`place`、`release`、`pick`、`mouth`、`power_start`、`power_end`、`grip`）；每段 `turn` 的起点、中点、终点；门槛报告打印的最差时刻；首帧与末帧（与前后片段的衔接）；跨水面扑腾另核最低点高于 `1.8`（水线 `4.0` 下最多入水 `2.2`）且不低于地面。
- 交给用户：`<py> scripts/preview.py video <主题> --model marisa reimu patchouli chen alice --clip ... --before <基线> --decision <要用户决定什么>` 出单页 MP4 对比视频登记到待你查看页（动作验收优先视频，不再堆多帧静态图条）。

## 补充规则

每个碰辫子或发束的包（动作、接触、持物、选片、种族适配），在同一提交里把本次学到的做法或踩到的坑补进上面对应小节；与现有条目冲突时改写原条目，不追加矛盾的新条。改了骨架、参数、门槛或命令的，同时改本页对应数值。
