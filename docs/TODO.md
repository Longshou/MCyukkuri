# 待办

只放未完成项，完成即删。状态只用[约定](roles/lead.md#待办维护)六种；规则在所属专题，这里登记现象、现状与完成标准。

## 计划与优先级

| 顺序 | 内容 | 现状 |
| --- | --- | --- |
| 美术返工（claude-vps） | 胎生与茎生的游戏录像、饿极了看见吃的、营养不良的脸 | 在「待你查看」，见「美术与表情」各条 |
| 等用户试玩 | 「已接入待试玩」各条与「待你查看」里的试玩卡 | 结论以用户的话为准 |
| 可开工 | 夜巡矩阵遗留、云端执行、夜巡场景遗留、帽檐幼体护理 | 见各条 |
| 暂缓 | 宠物与宠物店、加工所 | 用户 12-27：「宠物庭院和加工厂我暂停了」 |

## 玩法待办

### 水生魔理沙

- 抱幼返船（PD-29 `hat_load_warning`、取舍 `hat_crowd`）：已接入待试玩。完成标准：带幼登船完成、无非冷淡个体溺水、船边呼唤与划船表情自然；用户此前报过帽檐边缘形变与纹理出错、卡在召唤，以及把魔理沙没有辫子的一侧也当成辫子。修法：超载翻船计入学习，岸边沿岸面滑移去接落水幼体。

- 抱幼返船场景（`afloat_family`、`afloat_family_gather`、`carry_home`）：已接入待试玩。`carry_home` 冒烟仍有偶发失败（两只幼体在门口互卡、进展与收尾检查报错），幼体返巢路径证据不全，试玩时核对落点。

- 断亲演出（`hat_sever_cold`、`hat_sever_dim`、`hat_sever_freeze`、`hat_sever_sulk`、`hat_left_ashore_sever`、`kid_sails_family`）：已接入待试玩。完成标准：手足反应与称呼按亲缘和数值分开、表情不无端跳变、亲油不反复叼回送出的孩子、只对自己看得见或听得见的孩子呼唤和清点。

- 独立子油出航（PD-45 `kid_sails_independent`，试玩卡 `pt-kid-sails-independent`）：已接入待试玩。用户上次不通过：「没离巢的放下帽子后没有跟随亲油 说到底不应该是初航后才能独自行船吗 应该上亲油帽子吧」。修法：场景里没离巢的子油改为尚未初航、坐亲帽。

- 帽檐幼体护理（水生帽船上的亲子相依）：未做。帽檐上的幼油找不到与亲油会面的站位，安抚以 `no_reachable_meeting` 结束；船上的蹭脸也没在游戏里看过。接通时半大的孩子用并排蹭脸颊，面对面蹭只给刚出生的（用户 12-27）。

- 摇臀舞（`rump_dance_shy`、`rump_dance_loose`、`rule_dance_sneak`、`boat_toilet`）：已接入待试玩。完成标准：情绪低谷不起舞、舞脸不被压成抿嘴、低自制跳舞时会拉大便且家规可禁、甩臀时头饰不陷进身体。

### 捕食种

- 树冠住处与初飞（PT-02／PT-05 `pred_birth`、`pred_family_night`、`pred_spawn_nest`、`pred_build_nest`、`pred_nest_feeding`）：复测失败（`pred_fledging`、`pred_fall_tend` 录像已通过）。用户提过：「主角这个种族的刘海和身体好像不搭」。修法：2×2 枝巢的选址、入口与喂食站位统一，飞不回的幼体由亲油叼回，相关场景冒烟通过，待用户复看。

- 栖枝选址的帽子净空（`pred_family_night`、`pred_build_nest`）：已接入待试玩。修法：选址与占用同用带帽的身高。

- 戏弄猎物（WT-19 `pred_play_contrast`、WT-20 `pred_tease_moves`、`pred_tease_nip`）：部分接入（`pred_tease_swat`、`pred_tease_drop`、`pred_tease_pin` 已通过）。用户此前看不出两只的行为区别、看不到玩弄，要求每个动作和反应单独设场景。

### 社会与争抢

- 争抢分级（FM-30 `bed_contest_even`、PK-24 `toy_contest`、PK-20 `doll_snatch`）：已接入待试玩。12-16 `food_contest`、`doll_contest` 录像通过（同一套噗咕顺序），其余三场随之待试玩。修法（wp-contest-r5）：噗咕比拼合成一条顺序（窝、食物、游具、布偶、劫粮共用）：每只先转向、再面朝对方只退一步拉开间距，到位即站定（修 `Motor.step` 保持朝向时移动控制仍把身体转向后退点、到位后余速来回挪）；双方同档同时鼓起→赢家在同一口气上鼓大→败方按意愿撑 1～2 秒后露怯（泄腮、`braced_glare` 冒汗、后挪半步）→受惊一弹、缩起让步；共享姿势过渡补上整体缩放与同片段换大小的渐变（`ClipBlend`、`PoseBridge`），噗咕片段慢放、不再逐轮重启；删去不安累积、回嘴、喘气让步与精力崩溃分支。
- 相扑推搡（FM-30 `bed_contest_even`、SC-09 `marisa_sumo`、SC-10 `sumo_edge`）：已接入待试玩，第二版已看录像通过（`shove-r2`）。用户 12-26 看第一版：「头顶着穿模了 而且这个踉跄太夸张了，应该最后决出胜负的一下幅度最大」「不该左右晃」「仰起的保持状态不能太久」「结算太急了……完成动作后再加喘气等缓和态吧」「灵梦这个辫子的果冻效果太夸张了」。现在脸颊贴脸颊、按真实轮廓顶住，头两下只小小一晃，最后一下才推远，站稳并喘过气才有胜负表情。规则见[顶推与踉跄](features/care-and-life.md#顶推与踉跄)；缺一张不带泪的喘气脸（现用 `confused`），使劲、傻眼、输得服气几张等 `wp-faces-1226` 选定再换。

- 街道等待与牵绳（TN-08 `lead_walk`、TN-71 `street_dead_end`）：已接入待试玩（`street_dead_end` 已通过）。完成标准：拴住的油库里按自己的判断尝试逃跑、台词和演出够足、霸凌脸只给灵胖。

- 佩章者聚集（TN-69 `badge_plaza_stray`）：已接入待试玩。完成标准：坐着喝止、院主外出、回嘴与字卡都看得到。

### 生态与生活

- 剪茎水培：未做。用户 12-27：「剪枝橙汁水培」，把带实子的茎剪下来插在橙汁里养，参考 `wiki/art-references/ehentai/images/EH31/007.webp`；先出方案给用户。

- 营养不良的判定与脸：已接入待试玩（`wp-malnutrition-1227`，试玩 `malnutrition_care`）。按用户 12-27 决定不分档位，长期饥饿、事后茎生与胎生统一计入[营养不良](features/species-and-body.md#长期状态与营养不良)并共用干皱脸 2 级贴图。完成标准：用户在试玩场对比并看它恢复到饱满。

- 含食存粮（PD-04 `cargo`，试玩卡 `pt-gifts`）：已接入待试玩。完成标准：嘴里含满时表情与含糊声对得上、船上含食有低头动作、不接食物的回答按原因不同。

- 有人靠近、挨打与亲属出头（FM-37 `kin_stand`、PD-50 `kin_stand_afloat`，另看 `pile_guard`、`birth_family_ring`；试玩卡 `pt-kin-stand`）：已接入待试玩。完成标准：走近、停住、走开、动手时各只反应不同且前后连贯；还手的是怒脸，伤重时有的求饶有的撑到底；家人有的出头有的逃，逃走的在人离开后回来照顾（规则见[有人靠近是一件事](features/identity.md#person-near)、[亲属出头](features/behavior-and-mind.md#kin-stand)）。

- 粮堆归属与护堆（MD-38 `pile_guard`，试玩卡 `pt-pile-guard`）：已接入待试玩。完成标准：胆小和胆大的看守各有适合场景的反应与台词，人和同类的台词分开。

- 叫醒（`yield_wake_gentle`、`yield_wake_rough`、`yield_lock_lane`）：已接入待试玩（`yield_wake_rough` 已通过，温柔档待看）。完成标准：按数值温柔或粗暴地叫、被叫醒有衔接演出、生气后的低落不只闪一下。

- 分娩围圈的情绪（CL-06，FM-32 `birth_family_ring`、FM-33 `birth_family_ring_near`，试玩卡 `pt-walk-birth`）：已接入待试玩。完成标准：等宝宝时亲属按数值与亲疏分出期待、焦急与担心，低落时吃到好吃的只是小笑。

- 产道在肚脐（FM-01 `birth_land_caught`、FM-32 `birth_family_ring`，试玩卡 `pt-birth-hat`）：已接入待试玩。完成标准：孩子从肚脐处向前向下出来，不遮嘴、不向上飞，落进帽里或垫上；肚子上只有一个印。分娩演出本身的返工见「美术返工」条目。

- 走散寻亲（绕墙重逢 `family_search`、隔玻璃 `family_search_glass`，试玩卡 `pt-family-search`）：已接入待试玩。完成标准：呼唤与表情随担心加急、望见后跑向对方并有台词、隔玻璃时两边贴脸且表情随心情。

- 严寒低温僵直与复温（FG-22 `cold_stiff_negative`、FG-23 `cold_stiff_mined`、FG-24 `cold_stiff_witness`）：已接入待试玩。完成标准：受冻到冰封逐级递进、伴侣目击先悲痛、看得出暖处不冻僵。

- 坑奴场景（BM-10 `settle_pit_slave`）：已接入待试玩。

- 魔理沙探险队走散与丧友（`marisa_explore`、`marisa_explore_danger`、`marisa_explore_lost`、`marisa_explore_loss`）：已接入待试玩。用户提过：「我希望探险队限制到子油阶段发生 你给的演示的油库里看着都太大了」。

- 流浪匪帮歇脚与路上吃东西（`bandit_night`、`bandit_roam`、`bandit_melon`，打断与读档 `den_raid_struck`、`den_raid_reload`）：已接入待试玩（`bandit_roam` 录像已通过）。

- 魔理沙戴回帽子时辫子塌缩、辫子不弯（FM-01 `birth_land_caught`）：已接入待试玩，用户 12-27 看录像通过（`hat-braid-r3` 陆生、水生、抛帽）。用户 12-26：「戴上帽子的动作 伸辫子的一瞬间辫子建模坍塌了」。游戏画面逐刻复现到两处：辫子一刻之间从垂着变成檐边一小团（片段首帧就已搭在帽檐上）；帽子戴好的那一刻整段又闪回首帧。塌缩已修。用户同日 18:14 再看：「这个辫子似乎没有弯曲效果，导致辫子末端穿模了。记得弯曲是要从末端开始发力的，而不是发根哦。水生的也一起改了」。第二版发梢勾住帽檐，21:14：「起手辫子歪了一下没有意义啊，而且动作有段落感太机械不生物」「水生一样的」，抛帽「这个创意可以 同样问题是开头歪了一圈没必要」。现在从垂着直接伸向帽檐，伸、勾、提、扣、松是一口气，身体、辫子、帽子互相搭着走，放手后发梢荡一下；陆生、水生的摘、扶、戴十个片段与理帽都走这一套，做法见[辫子制作](../standards/yukkuri-library/BRAID.md)第 4 节。抛着戴（`hat_on_toss`）已接上（`HatToss`、`HatProp.takeClip`）。

- 魔理沙帽檐只在贴脸蹭与抱着时让开（`marisa_sumo`、`marisa_explore`）：已接入待试玩。平时帽子照动作戴着不动、允许略微穿过（规则见[身体](features/species-and-body.md)）。

- 抿嘴兜底（E3、T1，`pred_range_watch`、`rump_dance_boat`）：已接入待试玩。完成标准：逃跑喘气与低谷后的笑不被压成抿嘴。

- 护尸（BD-17 `carrion`、BD-37 `carrion_guard`，试玩卡 `pt-carrion-guard`）：已接入待试玩。完成标准：饿油先闻、张望、说出想吃的话才张嘴，护尸者先盯、先警告再动手；捕食种面前没人护尸（规则见[身体与遗体](features/species-and-body.md)）。

- 大家庭窝位溢出与睡梦惊扰（FM-34 `nest_overflow`、`night_sleep`，试玩卡 `pt-walk-nest`）：已接入待试玩。完成标准：放不下的也算有家、在窝边睡；睡着的按深浅和性子醒，挨打先迷糊再反应，不立刻倒头睡回。

- 哺乳期离巢相扑（`marisa_sumo`、`marisa_explore`）：已接入待试玩。完成标准：照料未断奶幼油或怀孕的成体不参与相扑。

### 美术与表情

- 胎生两种样子与茎生脱落（FM-01 `birth_land_caught`、FM-11 `birth_nest_safe`、`birth_nest_stem`、PD-20 `birth_hat_own`、`pred_birth`）：已接入待试玩，等用户看游戏录像（卡片 `birth-game`）。用户 12-27：「我希望原版和新版都保留，随机出现。但是都需要调整」；生完的脸七张「都留 随机出」。完成标准：两种样子、七张脸都随机出现，动作与通过的录像一致，孩子落下时不跳位。规则见[胎生的两种样子](features/family-and-breeding.md#胎生的两种样子)。

- 螺壳魔理沙换外形：未做。用户 12-27：现在游戏里的改成キリライターあき画的那种（`wiki/art-references/images/M09/011-40c3c222.png` 及 M09 同篇）；参考画格见[建模参考](../wiki/art-references/README.md#建模参考)，方案等用户定。
- 脸侧汗滴：未做。用户 12-27：「在脸颊一侧画汗滴，表示紧张等情绪。这种我之前没有看到在表情中应用过」，参考 `wiki/art-references/ehentai/images/EH01/008.jpg`。

- 发束垂坠（SC-01 `species_fatigue`）：已接入待试玩。用户要求：发根发力、有垂坠弧形、末梢自然弯曲、手感重且轻柔，不像刚体、果冻或触手；帕秋莉动作幅度更小；「最满意的是魔理沙的辫子建模」。

- 饿的样子、四处找人与凶油疼孩子的脸（`stray_strange_food`、`temper_parents`、`family_search`）：已接入待试玩。张望找人用焦急的脸、更担心时眼睛先转（用户 12-27 两种都通过）。饿极了看见吃的：「1号」，挤着眼叫、蹦两下就过去吃（`body.food_notice_drool` 的 `starved`；手里、地上、盆里的都算，同一份食物只演一次）。凶油疼孩子（`gruff_care`）：喂食、去安抚哭着的孩子、刚找回孩子、带它回家，只给粗鲁的亲油；教训仍用 `admonish`。完成标准：用户在游戏里看见找人时脸和头转的方向一致，饿极了看见吃的一眼看得出激动、只激动一下就过去吃，凶油的脸看得出是疼孩子。

- 太阳穴标记与混合心情的脸（`carrion`、`rule_question_lie`、`rule_ask_innocent`）：已接入待试玩。用户 12-26：标记的四种分工全部通过；戒备「23通过 1情绪不对 戒备是“眉头紧皱”焦急 担心 警惕的近似表情」；赔笑「45是对的」；又恶心又馋三种都通过；「11 12有点恐怖了优化下 13可以」；小圆嘴「可以仿照之前的处理画稍微明显点的白像素牙齿」。修法（`wp-art2-1226`）：青筋和一滴汗由脸自己带着（登记表 `mark`），慌张的汗珠由演出步给出，贴片在 `client/MomentEmote.mark`；头顶的汗滴、怒气、阴云和重复的粒子删除。完成标准：用户在游戏里看到标记贴着太阳穴、不被头发和帽子吃掉，侧身提防时眼睛正看着人。12-27 用户给 `face-moods-r4` 的头两张指了别的用处：「可以用于阻止某行为 告诫孩子等稍微严肃 但又不过分严肃的场景」已用作 `admonish`（找回孩子后数落、叮嘱孩子留在岸上），「像傲娇害羞，可以用在别的地方」已用作 `pleased_aside`（被饲主夸时嘴硬）。

- 嘴型连贯（E13，`supine-knockdown`）：部分接入。12-16 第六轮裁决（`face-mouths-r6`）：睁眼抿嘴、焦急含食、害羞偷看通过（`wp-art-e13-r7` 已铺开 24 形态）；受惊瞬间「以后除了这两之外再加个捕食种的吧 主要是看虎牙拆分」，灵梦、魔理沙与蕾米莉亚对比 `face-afraid-r7` 12-16 通过，`wp-art-afraid-rollout` 已铺开 24 形态（蕾米莉亚、芙兰带虎牙；闭嘴 B 帧不变）。噗咕恢复整体膨胀（`cheek-off`）12-16 通过；鼓腮由用户另行探索，「方块鼓腮不需要了」，等用户给出成果后再列后续。12-14 第三轮逐脸裁决：睁眼噗咕、羞愧、咀嚼闭嘴、难吃闭嘴、嫌难吃摇头、生气、低头困惑、含泪噗咕、挤眼哭丧泪帧和伤心通过。抿嘴差异太小，鼓腮憋气与睁眼噗咕、含食与咀嚼闭嘴重复，固定台可用已有脸。害怕张嘴只宜一瞬，嘴里缺细节和虎牙；焦急含食的眼睛不协调，冻死太夸张，偷看眼睛偏小，挤眼哭丧可搭配张嘴。
  仍等用户：鼓腮由用户另行探索（「方块鼓腮不需要了」）；受击挤眼（含泪）的眼和嘴分别优化，「后续等我命令 先用着改后的」。

- 岸上淋雨奔跑含泪（`rain_shelter`）：已接入待试玩。完成标准：雨中奔跑不写死哭脸，淋湿超耐受后按性格换险境脸。

## 冒烟发现的既有问题

已知的既有冒烟失败按场景、失败签名与条目号登记在 [scripts/smoke_known.json](../scripts/smoke_known.json)；冒烟据此把失败标为 `KNOWN(<条目号>)` 或 `NEW`，修好即删条目。

- 和好、目击与陪伴（`quarrel_makeup`、`learned_holder`、`company_visit`）：已接入待试玩。

- 争抢后的物品与游玩（`toy_contest`、`doll_contest`）：已接入待试玩（`doll_contest` 已通过）。完成标准：叼取放下布偶和宝物不被分心打断、胜者在床边放下、游具持续受阻会放弃。

- 出航清点（`hat_headcount`）：已接入待试玩。亲油只等看得见或听得见正在过来的孩子。

- 帽檐起跳与船上休息（`kid_sails_family`、`hat_sever_cold`、`rest_aboard`）：已接入待试玩。完成标准：幼油起跳前不随船反复转向、乘员能在船上休息。

- 大窝门口折返（`family_tether`）：已接入待试玩。完成标准：出了门的个体不再被拉回门沿来回挪。

- 选脸与求情落岸（`hat_sever_cold`、`hat_sever_freeze`）：已接入待试玩。完成标准：求情的手足从母油头顶放得下来、落岸求情。

- 台词仲裁（`lead_walk`、`toy_contest`）：部分接入。待试听牵绳各拍说全、赢家说完再拿奖品；旁观家规的台词仍自己等空当（`wheel_verdict`，人多时只露表情），其余各片见 `.local/refactor/designs/arbitration-1215.md`，挡住当前模块时再接。说不成的台词记 `[arbiter] speech lost`。

- 聚落与驱逐场景（`den_mold_keep`、`den_mold_exile`、`den_mold_child_exile`、`colony_mold_exile`、`colony_migrate`、`settle_pit`、`settle_pit_drive`）：已接入待试玩。完成标准：各场演出自然，没有成员停在半路或站在窝沿过夜。`colony_mold_exile` 偶发失败（被赶者变虚弱，时限内走不出范围）。

- 夜巡场景遗留：部分接入。完成标准：下列各场两颗种子都过，或规则改定后场景同步。
  - `stray_paper_young`：部分接入。点火后孩子偶尔挤不到妈妈身边的火前，平时少见，按用户「修了两轮还不稳、平时难碰到的先列给我判」不单独修。
  - `punishment`（`a3_freeze`）：部分接入。确认无逃路后才僵住，待冒烟确认。
  - `kin_stand_afloat`：已接入待试玩。伴侣不在感知内时不再拖住出航，待冒烟确认。
  - `hat_sever_tearful`、`pocket_park_rest`、`sacrifice_hide`、`alice_hunt`、`settle_desert`、`rescue_child`：已接入待试玩。
  - `boat_toilet`、`yard_owner_return`、`rump_dance`：部分接入。
  - `nutrition_age`、`wall_tuck`、`oni_shop`、`home_greedy`、`care_attitude`：部分接入。`wall_tuck`、`home_greedy` 仍偶发失败。
  - `life_woodland`：未做。冒烟连续失败。
  - `rain_shelter_full`、`kid_boat_play`：未做。偶发（约四到六成且少见），交用户看；`excited_leak`、`return_jealousy` 为掷骰。
  - `sweet_lure_box` 掉落表指向未注册的物品，启动时报一条解析错误（加工所道具，旧有）：未做。

- 夜巡矩阵遗留（分支 `wp-gaps2-1226`）：部分接入。分支上修了出头时步态来回切、缩身时仍挂怒脸、背身退开的人反应来回切、强烈情绪中睡下、捕食种不理站着的人、捕食种不重试逃离；另有三个文件的修改未提交。还缺：提交、其余门禁、云端复验、合入、整套矩阵对比（上次的真实缺口里「恢复衔接」最多，另有贴地物理、无反应、险中入睡、脸与动作不符）。

## 流程与工具

提效类改动；状态与玩法条目相同，完成即删。以真实提效衡量，不追数据指标。

- 云端执行与打包（分支 `wp-colab-run-1226`）：部分接入。分支上有 `colab_run.py`（导出、门禁、录像放到云端跑）和只传增量提交的冒烟打包，主线仍整条分支上传。还缺：查 `placement-fit` 云端失败、核对 `motion-corrections` 云端与本机哈希、云端跑门禁与录像、合入；Windows 与 Linux 的 PNG 压缩字节不同，按字节比对的检查在云端会误报。

## 暂缓

用户 12-27 暂停宠物与宠物店、加工所。条目保留现状，重启前不开工。

### 宠物与宠物店

- 相亲由中介处理（`date`）：已接入待试玩。付费后次日中介刷出归店的约会油，约会期满收篮离场（规则见[宠物与宠物店](features/pets-and-shop.md)）。

- 饮水后去食盆途中会车（SP-13 `shop_kin_room`）：已接入待试玩。完成标准：让路者停稳后先行者绕过去，不原地踏步。

- 宠物交互整体（F16／F17／F18、G10/G11，`pet_owner_hand`、`pet_wetcloth`、`pet_newcomer`、`pet_aftermath`、`pet_tease_feed`、`pet_evening_sleep`，试玩卡 `pt-pet-module`）：复测失败（随 F18）。用户要求大量互动和多样化语音，写清一个个动作顺序，按自动录像加标准场景验收；「宠物油库里相关互动需要完善」。

- 按住交互键等待（G10 HS-11 `pet_answers`）：已接入待试玩（录像已通过，亲手试玩待测）。要求：被按住时看着玩家等；等久了按数值与亲密度决定是否离开，结束要让玩家看得出；被叫住打断当前行为。

- 宠物轮盘（TN-95～98）：复测失败（随 F18）。按住某键开轮盘、松开即执行指针所指的动作；待手测松手与放倒滚动时窗。

- 训斥吵醒睡着宠物（TN-99）：复测失败（随 F18）。修法：经感知听到训斥后按数值迷糊醒来再挨训。

- 隔空喊话（TN-91～94）：复测失败（随 F18）。修法：16 格与全院轮盘经感知执行，需手测。

- 管教余波（G11 `discipline_course`）：已接入待试玩（原版已通过，后补的取饰升级与含泪慢嚼待看）。

- 亲子相依（MD-35 `kin_comfort`）：已接入待试玩。

- 迎接、吃醋与道歉（MD-32 `return_jealousy`）：已接入待试玩。

- 当着亲油抓孩子（MD-33 `grip_kin`、MD-34 `grip_kin_wild`）：已接入待试玩。要求：亲眼见摘饰仍认得，没看见的不认得。

- 三问施压（HS-12／HS-13 `pet_ladder`、`pet_ladder_innocent`）：已接入待试玩。

- 对饲主专属害怕（`discipline_course`、`pet_sandbox_yard`）：已接入待试玩。要求：宠物对饲主的害怕不能像对陌生人。

- 宠物新台词（`pet_sandbox_yard`、`discipline_course`）：已接入待试玩。日常、照料、家规、盘问、护短、迎接、怕主、讨食、私奔、徽章广场等均已写句配音。

- 共用目击与感知（HS-04 `pet_water`、HS-07 `pet_water_away`、HS-08 `pet_food_walled`、HS-09 `pet_food_empty`）：已接入待试玩。

- 家规盘问（TN-85 `rule_question_lie`、TN-83 `rule_ask_innocent`、HS-18 `rule_behind_sneak`）：已接入待试玩。

- 家规与言行（TN-72 `rule_eat_caught`、TN-73 `rule_eat_struck`、TN-78 `rule_breed_allowed`、TN-80 `rule_change_other`）：已接入待试玩。要求：家规对每只单独生效；旁观者不无故哭、反应不过头；对饲主噗咕只限素质很低的；回话不像人类说「遵命」；会顶嘴的话应是自认没错或觉得饲主有错。全种族逐句重写另开包。

- TN-48 禁止唱歌（`rule_song_sneak`）：已接入待试玩。油库里不知道自己被发现；隔墙闷唱只让听见的主人看到极淡的音符。用户 12-10：「宠物交互部分等我统一测」「得想好合适的表现方式」。

### 加工所

- 加工所重做（FA-10 `factory_bun_line`、FA-12 `factory_press_line`）：复测失败（旧版已移除）。上次问题：机械爪抖动、爪子抓空、移动一帧帧瞬移、工序没有过程、去毛没去辫子、压榨穿模、群处室意义不明、没照已有设计做。方案见 `.local/refactor/designs/factory-brainstorm-1201.md`。重启时仍有效的边界：
  重做不复用旧机器；能用原版（轨道运输等）就用原版，尽量不做单一功能方块；滚刷与剃毛机分开；油库里不会自己上车（用机械臂等）；导轨不必做成严谨闭环，玩家造不出、挖掉不掉落；加工厂里该有的起驼峰保留；看不到时笼子按原版刷新机制刷野生油；平时自己运转，玩家像接任务一样找工人参与，可不参与；不做缺口补料、浓甜精压单、高台观丑与制裁，不模拟工厂实际运转；假死定型只在加工所，大馒头原料双来源，摘下的饰物直接销毁，厂房大小不限，先构思场景演出再按需做物品；馒头是假死个体，不放地上是食物、放置后转活体；「可以先给出示意，确保能跑，细节考虑清楚」。 <!-- long-ok: 暂缓期间保存的用户边界 -->
