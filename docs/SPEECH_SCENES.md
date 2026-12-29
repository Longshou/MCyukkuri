# 实装场景对白总表

本页由 `<py> scripts/build_speech_scenes.py --write` 从已完成章节自动生成（`--check` 仅作按需核对，不进门禁）。仅含本项目自撰的场景说明、事件列表、台词数量与缺口清单，不含外部原文或路径。

- 已完成章节：26 章

| 章节 | 标题 | 事件数 | 新台词 | 旧句保留/改动/替换/删除 | 缺口 |
| --- | --- | ---: | ---: | --- | ---: |
| `colony_home_forage` | 筑巢、宣示家门与外出觅食 | 14 | 171 | 10 / 1 / 161 / 0 | 8 |
| `combat_hurt_flee` | 受伤、逃跑与求饶 | 17 | 252 | 0 / 43 / 1138 / 407 | 6 |
| `daily_cold_weather` | 寒冷、下雨与打雷 | 7 | 202 | 0 / 0 / 479 / 4 | 5 |
| `daily_greet_states` | 带情绪/状态的招呼反应 | 17 | 236 | 0 / 0 / 1096 / 15 | 5 |
| `daily_hunger_famine` | 饥饿、营养不良与饥荒 | 7 | 152 | 0 / 14 / 176 / 17 | 5 |
| `daily_idle_greet` | 日常打招呼与招呼语 | 9 | 286 | 18 / 41 / 546 / 10 | 8 |
| `daily_lane_yield` | 窄路让路与堵路 | 7 | 147 | 14 / 2 / 306 / 44 | 6 |
| `daily_meal` | 吃东西与口味反应 | 24 | 359 | 3 / 4 / 1146 / 76 | 12 |
| `daily_mood_affection` | 情绪、撒娇与蹭蹭 | 18 | 234 | 4 / 27 / 488 / 10 | 10 |
| `daily_sleep_wake` | 睡觉与睡醒 | 13 | 269 | 5 / 29 / 1818 / 267 | 6 |
| `daily_thing_san` | 对物件与装饰的拟人说话 | 10 | 282 | 0 / 10 / 340 / 0 | 8 |
| `daily_toilet_leak` | 如厕、憋尿与漏尿 | 14 | 331 | 1 / 78 / 110 / 23 | 6 |
| `family_alarm_protect` | 家族警报与护幼 | 15 | 292 | 34 / 52 / 813 / 414 | 8 |
| `family_birth_growth` | 怀孕、分娩与成长 | 13 | 184 | 2 / 5 / 377 / 103 | 6 |
| `family_care_feed` | 亲代喂养与教导 | 8 | 191 | 0 / 0 / 303 / 88 | 6 |
| `family_child_lost` | 孩子走失与重逢 | 28 | 546 | 6 / 168 / 558 / 97 | 6 |
| `family_death_mourn` | 亲友濒死、死亡与哀悼 | 11 | 171 | 1 / 16 / 348 / 147 | 6 |
| `family_heat_courtship` | 发情、求偶与私奔 | 14 | 225 | 0 / 14 / 181 / 51 | 5 |
| `player_gentle_touch` | 玩家抚摸与温柔安抚 | 8 | 323 | 3 / 57 / 1121 / 131 | 11 |
| `player_kin_grip` | 亲人被人类抓走 | 32 | 291 | 0 / 0 / 715 / 1043 | 5 |
| `player_rename_shaken` | 改名、受惊与事后检查 | 7 | 217 | 19 / 0 / 378 / 1 | 9 |
| `player_stranger_human` | 路遇人类：靠近、打招呼与打人 | 22 | 288 | 0 / 0 / 1865 / 117 | 4 |
| `social_contest` | 争夺食物、床位与玩具 | 19 | 261 | 0 / 96 / 1277 / 59 | 6 |
| `social_pile_thief` | 护粮堆与抓偷吃 | 16 | 180 | 0 / 0 / 286 / 40 | 5 |
| `stray_begging` | 乞讨与流浪求生 | 22 | 179 | 2 / 2 / 1195 / 193 | 3 |
| `water_boat_voyage` | 帽船生活、满载与落水自救 | 23 | 239 | 3 / 33 / 256 / 30 | 8 |

## 筑巢、宣示家门与外出觅食（`colony_home_forage`）

本章涵盖三组真实触发情境与一项错归事件。第一组为宣示家门与守家退让：野生家庭或个体占领新窝时由 HomeClaim.java 触发 home_declare（带 speechStyle band，实跑 246 次），无孩子在旁且战意不足时由 HomeTerritoryGoal.java 触发 territory_yield_fear（实跑 0 次），另有 mine 被跨 6 个以上场景重用（BadgeArcs、帮派集结、冬季争吵、开战、护同伴、捡玩偶，实跑 505 次）。第二组为农田偷摘与被抓包：Pilfer.java 在偷拿作物或野餐食物时按性格触发 forage_claim 或 forage_ashamed，见人类在场且克制时触发 forage_ask_field，事后被发现或喝止时触发 forage_caught_sorry 或 forage_caught_defy（目前均实跑 0 次）。第三组为聚落惩戒与排斥：SettlementSociety.java 对被拒 5 次的失饰者判为 UNUN_SLAVE（settlement_assign / settlement_submit）或 OUTCAST（settlement_drive / settlement_hurt），未满 5 次时触发 settlement_shun / settlement_hurt（仅 settlement_submit 实跑 2 次）。第四组 shard_gathered 实际来自 Headwear.java 捡回头饰碎片，错归本章且将喜悦集齐与伤感部分混用同一事件。

**事件与台词数**：`forage_ashamed`（5）、`forage_ask_field`（5）、`forage_caught_defy`（6）、`forage_caught_sorry`（5）、`forage_claim`（6）、`home_declare`（35）、`mine`（33）、`settlement_assign`（11）、`settlement_drive`（11）、`settlement_hurt`（11）、`settlement_shun`（11）、`settlement_submit`（11）、`shard_gathered`（10）、`territory_yield_fear`（11）

**缺口与待补**：
- 聚落搬家/议事/分粮：colony.md 设定了族长召集采食、交公仓、傍晚优先补给赤油/孕母/伤病、以及压力大时决定迁徙，但本章几乎没有对应的发声事件。
- 筑巢选址与挡雨评价：nest.md 强调先看躲雨、干燥、入口与能不能睡下全家，但代码只有占领瞬间的 home_declare，缺乏评价屋顶/漏雨/太挤的台词。
- 结界堆枝条 / 挖洞分工：nest.md 记载野生灵梦堆细枝做结界、挖洞与搬土分工，本章无对应台词触发。
- 实跑 0 次的多个分支：territory_yield_fear、forage_* 五个事件、settlement_assign/hurt/shun/drive、shard_gathered 在现有实跑统计中均为 0 次，需核查自然游玩与冒烟场景是否能真实触达。
- mine 的 6+ 场景混用：BadgeArcs、HabitatHomes(bandit_rally)、HabitatSeasonal(winter_quarrel)、GroupInteractionGoal(bout_opened/protect_peer)、KeepsakeLife(pick up doll) 全部挤在 mine，缺乏贴合各自场景的专属句子。
- 宝宝/幼体对聚落惩戒的反应：目前 settlement_* 只有 adult/young（且旧 young 全用「窝」），缺乏 baby/juvenile 面对被赶走或父母被排斥时的直觉台词。
- 人类回应 forage_ask_field：Pilfer.java 记录了 askedUntil 160 tick 等待回应，但本章只有油库里开口要吃的台词，缺得到允许或被拒绝后的开心/失望收尾。
- 家油在室内筑巢：nest.md 单独定义了家油住墙角用絮尘筑窝、人靠近就躲，但本章 home_declare 无家油专属语气。


## 受伤、逃跑与求饶（`combat_hurt_flee`）

本组对白覆盖油库里从吃痛到受击反应、求饶以及目击/救护的全链路。吃坏食物或撞玻璃触发 hurt，漏馅/摔落/被压/挨打触发 wounded（面对饲主时自动路由 wounded_owner）。受击后按 ReactionSpeech.struck 的姿态分流到 hurt_flee（带伤逃跑）、hurt_defy（带伤反击）、hurt_freeze（吓僵）、hurt_endure（强忍硬撑）、hurt_plea（非信任饲主求饶）与 hurt_tame_plea（被信任饲主打伤求饶）。未流血的被抓/受罚/被驱逐走 plea_spare（对饲主路由 plea_spare_owner）。旁观同类打架走 witnessed_attack，被迫卷入非相扑打斗走 bout_fear，惊慌中拒药走 treatment_panic，剪毛走 hair_cut_fear，去救被钩住的亲族走 hook_rescue_start；plea_sad 实际只在收养请求被拒或商店顾客走开时触发，不属于挨打求饶。

**事件与台词数**：`bout_fear`（9）、`hair_cut_fear`（11）、`hook_rescue_start`（9）、`hurt`（22）、`hurt_defy`（14）、`hurt_endure`（12）、`hurt_flee`（23）、`hurt_freeze`（13）、`hurt_plea`（17）、`hurt_tame_plea`（12）、`plea_sad`（10）、`plea_spare`（17）、`plea_spare_owner`（17）、`treatment_panic`（9）、`witnessed_attack`（12）、`wounded`（28）、`wounded_owner`（17）

**缺口与待补**：
- 带伤求饶时的种族/亲疏应答（plea_spare / hurt_plea）：course 记录显示本组几乎所有事件 other_side_answers 均为「无」，亲族或伴侣目击求饶时缺少安慰/护卫对答。
- 被钩救者（victim）的回应：hook_rescue_start 只有救援方开口，被钩住的亲族没有对应的呼救/安心回应。
- 吃坏/辣食物与撞玻璃共用 hurt：吞咽辣食物（LifeMeal.java:992）与撞玻璃（Bash.java:140）都走 hurt，无法区分「好辣/难吃」和「好硬/撞疼」。
- 伤口持续漏馅与摔落共用 wounded：BodyLife.java:578（漏馅）和 ThreatReaction.java:764（摔落）等 6 处共用 wounded，只能讲通用疼痛，无法按设定区分「馅要漏了」或「摔疼了」。
- 商店橱窗被冷落缺少专属台词：ShopWindow.java:371,572 与收养被拒共用 plea_sad，缺少「橱窗里卖萌没人买」的专属短句。
- hurt_tame_plea 缺少 owner_bro / owner_sis / owner_master 分支：被信任饲主打伤求饶（hurt_tame_plea）目前只有 plain/timid/hurt_bad/again/polite，未对接宠物对主人的固定称呼分支。


## 寒冷、下雨与打雷（`daily_cold_weather`）

室外体感温度跌入寒冷分级时，TemperatureLife 按每个 severity 等级触发一次 cold 抱怨（若身旁有能听见的亲油，孩子会提高优先级并在真正开口后触发冷哭回应）。下雨或暴风雨时，WeatherReaction 在进入躲雨阶段时触发 rain_run；若遇到涨水则改为 afraid。雷暴中醒着且未被吓懵的个体听见响度>=0.25 的雷声且未被该雷惊醒时触发 thunder。避雨掩体方块被移除时触发 shelter_removed_fear；闻到超出忍耐的尸体/腐坏馅臭味时触发 stench（非排泄物）；看见曾烫伤己的无持有人火源触发 fire_fear；脚底严重烫伤首次发作触发 sole_burned。

**事件与台词数**：`cold`（44）、`fire_fear`（14）、`rain_run`（54）、`shelter_removed_fear`（14）、`sole_burned`（14）、`stench`（28）、`thunder`（34）

**缺口与待补**：
- 雨停了/天晴松一口气：WeatherReaction 只在下雨启动躲雨时触发 rain_run，缺少雨停安全后走出屋檐的轻快台词（setting/season.md 提到雨停需晒干再出门）。
- 同伴掉进水里岸边喊救命：setting/season.md 写明陆生油掉水里时同伴在岸边追着喊，目前日常天气章节只有自身躲雨 rain_run，无岸边呼救/担忧句。
- 炎热吐舌/摊开找树荫抱怨热：chapter 覆盖了寒冷与烫伤，但 TemperatureLife 的炎热体感与找荫乘凉在本章无对应事件覆盖。
- 避雨处被拆时区分是否淋雨/夜间暴露：FoundShelter.removed 已知 wet 布尔值（wet==true 会增加 12 潮湿），但未传入事件变体或拆分为淋湿暴露，也未传入拆除原因。
- 雷声惊醒后的专有反应：WeatherReaction:1002 在被雷惊醒时静默 thunder，转由 wake_startle_peer/wake_dazed 接管，但后者不提雷声，玩家可能听不清为何惊醒。


## 带情绪/状态的招呼反应（`daily_greet_states`）

玩家右键、呼喊或全院喊话（GreetingReflex.answerPlayer / answerTargetedShout / hailAll）或同伴打招呼（answerPeer）时，只要个体处于能发声状态（未死、未濒死、未冻僵、非昏睡/失智/静音），就会被迫按当前状态执行招呼反射：依次判定 TORMENT_BROKEN、近期被该呼叫者殴打（BEATEN/ANGRY）、TORMENT_PLEAD、嘴满（MOUTH_FULL）、被叫醒（SLEEPY）、疼痛（HURT）、恐惧/逃跑/躲藏（AFRAID）、愤怒（ANGRY）、TORMENT_BOTHERED、TORMENT_PUZZLED、精疲力竭（EXHAUSTED）与胆怯/戒备/哀伤（SHY）。设定上无论多不情愿、害怕、疼痛或嘴满，招呼字眼仍须本能出口，只是破音、含糊或咬牙挤出；其中 SLEEPY/AFRAID/躲藏暴露接 greet_after_startle，HURT/BEATEN/PLEAD/BROKEN 接 greet_after_sob（SOB 与 WAIL 共用），ANGRY/BOTHERED 接 greet_after_resent。另有两个极低频主动安慰事件：善良天真的油库里看见疲惫或生气的玩家时靠近并说慢慢来（PersonGoal.comfortStep）。

**事件与台词数**：`greet_afraid`（12）、`greet_after_resent`（13）、`greet_after_sob`（12）、`greet_after_startle`（13）、`greet_angry`（17）、`greet_beaten`（12）、`greet_bothered`（16）、`greet_broken`（15）、`greet_exhausted`（12）、`greet_hurt`（12）、`greet_mouth_full`（13）、`greet_plead`（15）、`greet_puzzled`（16）、`greet_shy`（17）、`greet_sleepy`（13）、`take_it_easy_angry`（14）、`take_it_easy_tired`（14）

**缺口与待补**：
- 躲藏中被呼唤而暴露（hidden giveaway）后的余韵：代码已把 hiding giveaway 强制转入 After.STARTLE 并静音气泡，但没有区分“醒来嘴瓢”与“躲藏时憋不住暴露位置”的台词语义。
- 嘴满且害怕/逃跑时（mouth_full_worried）的台词：chooseFace 已区分 mouth_full 与 mouth_full_worried，但台词仍共用 greet_mouth_full，缺少紧张版含糊回礼。
- 崩溃哀嚎（After.WAIL）与普通抽泣（After.SOB）的区分：两者目前共用 greet_after_sob，极端折磨后的崩溃哭嚎缺乏独立台词。
- 主动安慰玩家（take_it_easy_tired / take_it_easy_angry）缺乏种族与多档台词：旧库在 speech-tiers.json 中为 0 条，仅在 situation.json 中各留 2 条 * 通用句，难以听出种族个性。
- 哀伤（GRIEF）时的招呼反射：resolveState 把 GRIEF 归入 State.SHY（脸改 forlorn），但台词仍是 greet_shy，缺乏“强忍悲伤仍本能说油库里”的专属台词。


## 饥饿、营养不良与饥荒（`daily_hunger_famine`）

当油库里饥饿度升高（觅食、窝内空粮、幼体求食、成油提示、被亲油拒喂或茎耗尽）时触发 hungry；此外 LifeDoses 面粉成瘾（第 3 次摄入）与 EgressGoal 受困呼救也误用了 hungry。MalnutritionRule 状态激活/解除时通过 speakCueThen 触发 malnutrition_start / malnutrition_recover。聚落每日检查饥荒等级跃迁到 >=2 时仅由族长触发 famine。向持食玩家讨食太久放弃时触发 forage_gave_up。绝境吃嗯嗯时 PitSlave 同 tick 先播 sad.forage_hungry(hungry) 再播 forage_last_resort（或 _young），导致两句撞槽。

**事件与台词数**：`famine`（14）、`forage_gave_up`（19）、`forage_last_resort`（12）、`forage_last_resort_young`（6）、`hungry`（75）、`malnutrition_recover`（13）、`malnutrition_start`（13）

**缺口与待补**：
- 饥荒解除（famine_over）：Rations.java:292 只对成员 mind-3 并记日志，没有任何台词或表情演出。
- 向持食玩家讨食被拒后的普通成员回应：ForageGoal.abandonHolder 触发 forage_gave_up，但旧台词全部写的是「野外草丛找不到食物」，完全不符合实际场景。
- 聚落普通成员在饥荒爆发时的反应：Rations.java:290 只让族长说 famine，其余成员仅 mind+5 无表情或短语回应。
- 幼体饿哭/被亲油拒喂/茎耗尽细分：hungry 被 12 处调用混用，玩家看不出「单纯饿了」「被亲油拒喂委屈」「茎生母油耗尽」「受困呼救」与「粉粉成瘾」的区别。
- Rations.java:292 famine_over 饥荒解除无演出与台词：需确认族长演出与状态表现，留待玩法包处理


## 日常打招呼与招呼语（`daily_idle_greet`）

本章节涵盖油库里在日常中最常出现的打招呼、自报家门、探头看家、听闻动静、忙碌拒绝搭话与排队等待轮次。主要在三种情况下触发：一是与人类或同伴照面、进入橱窗或执行打招呼反射时（hello、peer、known_peer、peer_stranger_greet），设定上油库里被打招呼必须本能回礼，不会因此害羞或脸红；二是从巢口走到外面探头张望（house_peek）、被叫本名或求偶/考试报名字（introduced）、以及听到声音或消息（heard）；三是忙于其他事拒绝温柔搭话（busy）或排队等待巢、食物、床、牵绳与玩耍（wait_turn）。idle 在代码中无直接语音调用点，本批不保留新台词。

**事件与台词数**：`busy`（14）、`heard`（13）、`hello`（85）、`house_peek`（14）、`introduced`（19）、`known_peer`（39）、`peer`（44）、`peer_stranger_greet`（44）、`wait_turn`（14）

**缺口与待补**：
- idle 闲置自言自语（62 条旧台词全部不可听见）：idle 在 Java 代码中没有任何语音调用点（全为动作/状态字符串），玩家永远听不到那 62 条旧闲置台词。若需要日常安静时的轻声哼歌/自言自语，需接入低优先级（0）的闲置语音调用。
- 被打招呼时的『必须回礼但心情不情愿』分级差异（wiki/setting/speech.md 已定）：虽然 GreetingReflex 已区分 GLAD/SHY/SLEEPY/MOUTH_FULL/HURT/AFRAID/BEATEN/ANGRY 等状态，但普通日常被同伴或人类反复打招呼（折磨感）目前缺乏与『正常打招呼』清晰衔接的渐进烦躁语序说明。
- 打招呼『有来有回』后的回应拍（wiki/setting/peer.md）：普通同伴打招呼时对方会回礼，但『对方回了没回』之后缺乏对应的满意/失落收尾（如小说里『不回打招呼，很不油库里！』）。
- heard 拆分后的 5 种专属情绪台词：本包只为 heard 写了中性兼容句，首领死讯悲伤、目击违规怒气、迁徙恐慌、应门开心和轮盘疑惑 5 个细分时刻仍缺各自专属事件与台词。
- wait_turn 的具体等待对象缺失：排队等巢、抢食退让、让床、牵绳转身等待和等玩耍 5 处共用 wait_turn，目前通用句只能不提具体物件；拆开后可让饿肚子的油抱怨等饭、让床的油嘟囔想睡。
- 亚种（灵胖/多毛灵梦/水生魔理沙/螺壳魔理沙/被炉魔理沙/家油）的日常问候差分：本批先以八大基础种族为准，亚种目前多沿用基础种问候；水生说船、螺壳回慢、灵胖催吃、被炉懒得起等特色问候待后续补充。
- 宠物对饲主固定称呼（owner_bro / owner_sis / owner_master）的 hello 差分：DialogueStyle.forRelation 已支持这三种固定称呼，但 hello（含 PetLife 重逢主人）目前缺乏对应的称呼分支台词。
- WheelWaitMath.java:215 heard 语义拆分：WheelWaitMathTest 断言 heard，留待单独同步单测


## 窄路让路与堵路（`daily_lane_yield`）

两只油库里在窄路会车时由 Encounter.java 判定谁让路（yielder）与谁先过（keeper）。非亲子会车且让路方状态舒适时播 yield_way，大胆的通行方（boldness>=60）回 yield_pass；若通行方占住道路（清醒或睡着），非 gentle/rough 分支分别播 lane_blocked 与 lane_blocked_sleep。等待期间超过个体耐心阈值时，由共享的 WaitImpatience（也用于玩耍等待 PlayLife 与轮盘离开 WheelWaitMath）播 wait_quiet（耐心型）或 wait_impatient（急躁/普通型）。若窄路最终耗尽预算放弃通行，让路方停下并播 lane_giveup（重新开走或到达时 resumeTrip 会取消未说出口的句子）。课程表中另列的 wait_learned 实为宠物等待零食训练（PetLessons.java:252），与窄路让路无关。

**事件与台词数**：`lane_blocked`（23）、`lane_blocked_sleep`（13）、`lane_giveup`（23）、`wait_impatient`（26）、`wait_quiet`（20）、`yield_pass`（22）、`yield_way`（20）

**缺口与待补**：
- 被清醒同伴挡路时，挡路者（keeper）没有回应：Encounter.java:450 只让 yielder 播 lane_blocked，awake 的 keeper 不会顶嘴、装傻或顺手让步，缺少“一问一答”的互动感。
- 亲子会车让路完全静音：Encounter.java:460 跳过亲子双方的 yield_way / yield_pass，但母油催小贝比靠边、或小贝比骄傲让妈妈先过是非常有油库里特色的日常。
- 窄路等待中的 wait_impatient 无法说出具体对象：与 PlayLife / WheelWaitMath 共用同一事件，逼迫台词保持泛化，玩家听不到“前面那只快点挪开”。
- speech-tiers.json 中 wait_quiet（遮蔽 2 键）和 wait_impatient（遮蔽 6 键）存在被遮蔽台词：reach.json 报出重复键遮蔽，部分旧句永远不会被选到。
- wait_impatient（窄路/玩耍/轮盘等待）拆分：涉及玩耍与轮盘两处跨章调用点，留待对应章节再拆。
- wait_learned 归属调整：实际为宠物训练成功事件，本批保持其原台词不动。


## 吃东西与口味反应（`daily_meal`）

当油库里首次看见玩家手持可食食物（FoodNoticeGoal）或宠物发现食盆刚补粮（PetRequests）时触发发现食反应；玩家右键递食时，按是否畏惧对方、是否想留给饥饿幼体、是否满腹/可疑/挑食/嘴满等条件在 YukkuriInteractions 与 FoodAnswer 中决定拒收或开吃。开吃后经 LifeMeal 播放接食（take_food / receive_mash）、嘴满含糊（mouth_muffle）、吐出（food_spit）与拒吃抱怨（food_complain），并在吞咽刻按味道、偷食、勉强、赌气、中毒/垃圾及宠物甜食计数分流到 food_delight、food_delight_bandit、fed、food_reluctant、food_grudge、bitter、snack_eat 与 snack_greedy。原表中的 chew 无语音调用点，uneasy 实为精神不安呻吟或蹦床受惊停下，均已标注移出进食章。

**事件与台词数**：`bitter`（14）、`fed`（22）、`food_complain`（17）、`food_delight`（29）、`food_delight_bandit`（9）、`food_dreaded`（14）、`food_for_child`（11）、`food_found`（56）、`food_full`（20）、`food_greedy_full`（8）、`food_grudge`（7）、`food_later`（8）、`food_proud`（9）、`food_reluctant`（8）、`food_smells_bad`（10）、`food_spit`（16）、`food_spoilt`（11）、`food_suspicious`（15）、`mouth_muffle`（8）、`receive_mash`（14）、`snack_eat`（13）、`snack_greedy`（9）、`snack_refuse`（7）、`take_food`（24）

**缺口与待补**：
- 走投无路吃嗯嗯大声诉苦（waste）：wiki/setting/food.md 已定要求正常油在绝境吃嗯嗯时边吃边大声诉苦；当前 LifeMeal.java:992 仅回落到 bitter，没有独立诉苦台词。
- 吐出食物未区分苦/辣/酸/腐坏原因：wiki/setting/food.md 区分辣的痛口干、腐坏恶心有毒、苦的当场吐；当前 LifeMeal.java:1189 全部走统一 food_spit，玩家听不出到底哪一种难吃。
- 中毒呕吐（sad.poisoned）与微毒受惊（fear.bitter_startle）共用 bitter：BodyLife.java:298-299 两档轻重程度不同，却说同一句 bitter；严重呕吐扣血时应有更短促痛苦的求救/哭叫。
- 捕食者咬食 bodyFood 刻意静音（LifeMeal.java:453）：为免挤掉吞咽时的 relish/fed 刻意不播 take_food；可确认实机中是否需要极短低鸣或保持静默，确保玩家看得懂正在进食。
- 喂食后对具体饲主称呼（大哥哥/大姐姐/主人）未接入普通进食：food_spoilt / snack_eat / snack_greedy / snack_refuse 均为宠物与主人互动，但当前新句为安全兜底避开了具体称呼；后续可按 owner_bro/owner_sis/owner_master 增补少量差分。
- 幼体向亲油讨糊糊时无法说麻麻/拔拔：LifeMeal.java:608（receive_mash）未区分喂食者是亲油还是人类主人（ownerMash），也未传 to_mother/to_father，因此台词不能叫麻麻或拔拔。
- food_found 缺失“被玩家拿食物逗弄后收回”的台词：FoodNoticeGoal.java:118-121 玩家收起食物时只切了 hmph/teary/confused_small 脸，没有任何台词；实际游玩中玩家戏弄油库里时非常期待听到气呼呼的抱怨。
- 口癖冲突备忘：妖梦 kinbao（金寶）：cn/how-they-talk.md 统计指出「金寶」系 ちーんぽ 误译，而 docs/DIALOGUE_STYLE.md、yukkuri-voice 与 characters.md 均要求保留 miyo/kinbao 互斥且用「金寶」。本稿按 characters.md 与 DIALOGUE_STYLE.md 保留「金寶」，请总负责人确认是否需改译。
- 日常口语高频重复：特殊亚种（水生/螺壳/被炉/灵胖/多毛/家油）：当前章节先覆盖 8 基础种族与 * 兜底；灵胖（贪吃发怒噗噗）和家油（把食盆当世界）在进食场景极具喜剧空间，后续可单独补亚种差分。
- 吐食区分人递与独食、食盆发现区分饿极与平静：Facts.band 暂不传进选句 variant；本批保持单一事件。
- 亲油目击友好人类喂幼的专属脸拍与台词：当前仍借用 joy.food_full 脸与 request_thanks 词（警惕与愤怒已拆为 parent_feed_wary / parent_feed_angry）；需补专属脸拍后再拆。
- uneasy 精神不安与蹦床停下：属其他章节的活事件，不在进食批改动。


## 情绪、撒娇与蹭蹭（`daily_mood_affection`）

本章覆盖油库里在日常生活中的情绪起伏、亲昵蹭蹭与鼓脸发火：躺上好床或水盆补满时触发 mood_good，焦虑者进软窝缓口气触发 mood_ok，嫌床差、精神不安回落或找不到遮蔽时触发 mood_bad；EmotionCourse 的喜悦峰值与回落分别播 glow / glow_hum，精神濒临崩溃时每 1.5-3 分钟嘀咕 edge_mutter。主动找同伴、玩偶或主人贴贴走 want_nuzzle / nuzzle / nuzzle_done；鼓脸威慑与发火走 puff / fume（其中 HabitatSeasonal:131 午睡误传 puff），轮盘等烦转身走 sulk_huff，害怕陌生同伴退避走 peer_retreat_fear，六种局促场合共用 shy；面粉戒断发作播 craving，狼吞虎咽呕吐播 gulp_sick，休闲锻炼开始与完成播 exercise / leisure_done。

**事件与台词数**：`craving`（12）、`edge_mutter`（12）、`exercise`（12）、`fume`（13）、`glow`（11）、`glow_hum`（7）、`gulp_sick`（11）、`leisure_done`（11）、`mood_bad`（18）、`mood_good`（20）、`mood_ok`（11）、`nuzzle`（14）、`nuzzle_done`（12）、`peer_retreat_fear`（11）、`puff`（17）、`shy`（12）、`sulk_huff`（12）、`want_nuzzle`（18）

**缺口与待补**：
- 被夸奖或蹭完脸后的回礼/互动对答：DailyLife:1136 的 nuzzle 在 Care:224 幼体侧有回话，但普通同伴互蹭与主人抚摸结束（nuzzle_done）缺少对方回应节拍。
- 找到遮蔽失败与床铺太差专属抱怨：目前都回落到通用 mood_bad，玩家听不出油库里是在愁找不到挡雨处还是在嫌弃窝太硬。
- 午睡放松时的轻声咕哝：HabitatSeasonal:131 误传 puff，缺少真正放松入睡/打盹的轻声台词。
- 面粉戒断被安抚或熬过戒断期：LifeDoses:81 每 30 秒播一次 craving，但熬过两天戒断解除（sinceFlour>48000）没有任何台词与表情回馈。
- 跳舞（Kind.DANCE）刻意静音：DailyLife:1134 跳舞时主体静音，仅靠围观反应；若没有围观者则略显安静，可保持现状或仅偶发哼唱。
- 妖梦 kinbao 口癖在部分低频事件缺独立句：本章在核心事件已拆分 miyo/kinbao，但 mood_ok/glow/edge_mutter/nuzzle/sulk_huff 等低频情绪需注意实装时不可把 miyo 句落到 kinbao 个体。
- mood_good（好床与水盆补满）拆分：涉及水盆/床铺两处语境细分，留待对应设施章节一起拆。
- mood_bad（差床/不安/缺遮蔽）拆分：涉及情绪/栖息多处调用点，留待对应章节一起拆。
- nuzzle 按对象拆分与 shy 六场景拆分：目前依靠通用句与听者关系变体兜底，后续随对象章节再细拆。
- puff 多处领地/嘲讽/反抗语境拆分：午睡误传已在前置提交拆出 siesta；其余十余处鼓脸语境留待对应章节按需拆。


## 睡觉与睡醒（`daily_sleep_wake`）

油库里在屋巢、藏身角落、背负休息、掩体下或床/地面入睡时播放 sleep；只有睡眠因 rested 或 rested_dawn 自然睡饱结束时才播 awake（被饥饿、雨淋、危险或打断叫醒时保持静音）。当同伴睡觉挡路时，PeerWake 根据叫醒者性格决定温柔唤起（wake_call + 轻触）或粗暴吼撞（wake_shout + 撞击），若对方因麻醉或冻僵未醒则播 wake_failed；若醒来则按自身性格给出五种回应之一（wake_sorry / wake_startle_peer / wake_peer_grumpy / wake_stay / wake_defy）。此外，被主人训斥惊醒播 wake_startle 或 wake_grumpy；被警报、靠近者或轻触/挨打弄醒目前共用 wake_startle_peer 或 wake_dazed。

**事件与台词数**：`awake`（39）、`sleep`（47）、`wake_call`（23）、`wake_dazed`（14）、`wake_defy`（18）、`wake_failed`（11）、`wake_grumpy`（15）、`wake_peer_grumpy`（18）、`wake_shout`（18）、`wake_sorry`（20）、`wake_startle`（12）、`wake_startle_peer`（16）、`wake_stay`（18）

**缺口与待补**：
- 刚自然睡醒但很饿或很冷：awake 只判 rested，不区分醒来时是否饥饿/受冷，玩家看到它精神喊醒来下一秒就哭饿。
- 挨打惊醒的痛呼差分：StruckResponse:130 走 wake_dazed，目前没有独立挨打醒来台词，只能说迷糊泛句。
- 轻触/抱起叫醒与警报半醒区分：wakeForContact 与 wakeForAlarm 都走 wake_dazed，玩家温柔抱起睡觉油库里时听不到困倦撒娇或对主人的回应。
- 幼体孤单入睡/醒来不安：mind.md 规定幼体怕孤单，但 sleep/awake 没有 with_young 或落单变体，赤油独睡时无法表达怕孤单。
- 睡醒后被主人温柔抚摸/打招呼的迷糊回应：wakeForGreeting(600) 刻意跳过 wake_dazed 直接静音等待打招呼反射，没有困倦破音的「油库里……」过渡句。
- 自然睡醒未按昼夜区分早午晚变体（awake）：当前台词已去掉早安/太阳/晚安词，暂不改行为与昼夜分支


## 对物件与装饰的拟人说话（`daily_thing_san`）

油库里在日常中会对宝物/纪念物拟人称呼（发现、夜里看守、把玩、放回窝里，以及从同伴手里抢走宝物时触发 thing_san）；幼小孤单的灵梦或魔理沙会在没有清醒同伴时对着玩偶小声倾诉（doll_talk）；看到或推动玩具时触发 toy。身上裹着叶衣或布包巾需要排便时先触发 wrap_ask，排不出卡住后反复触发 wrap_stuck（实跑高频）；刚被裹上时触发 swaddle_on，而成长后的宠物穿布包巾时还会按性格与花边风格分支出得意/炫耀（swaddle_proud / swaddle_show）或害羞/退缩（swaddle_ashamed / swaddle_shrink）。

**事件与台词数**：`doll_talk`（13）、`swaddle_ashamed`（29）、`swaddle_on`（29）、`swaddle_proud`（22）、`swaddle_show`（18）、`swaddle_shrink`（18）、`thing_san`（51）、`toy`（32）、`wrap_ask`（34）、`wrap_stuck`（36）

**缺口与待补**：
- 抢夺宝物时的得意/嚣张台词（TreasureLife:928）：与捡宝、夜里看宝、玩耍、存窝共用 thing_san，无法单独表达“抢到手了”的情绪。
- 其他六种油库里对玩偶说话（doll_talk）：Keepsakes.fond() 硬限定仅 REIMU 与 MARISA，爱丽丝/帕秋莉/橙/妖梦/蕾米/芙兰永远不会触发 doll_talk，实跑 0 次。
- 叶衣/布衣反应实跑覆盖不足（swaddle_proud / swaddle_show / swaddle_ashamed / swaddle_shrink / wrap_ask）：实跑统计均为 0 次，主要因需要成体/亚成宠物穿布包巾且满足性格阈值及周边同伴条件；wrap_ask 则容易直接跳到 wrap_stuck（2236 次）。
- swaddle_on 缺少对“花边款（frill）”羞耻或炫耀的材质区分：SwaddleReaction 已把 frill 风格计入羞耻加分（+0.30），但台词事件未区分花边与普通款。
- toy 事件混用多种语境：同时覆盖发现纪念物、赤油把玩偶放回窝、Task.TOY 玩玩具、第一次推球（RollingToy），旧 runtime-lines 台词却写「我也要玩」，语境错位。
- LeafSwaddle 与 PetCare 共用 swaddle_on：本章台词已保持材质中性
- PetCare.java:217 swaddle_show 未对亲油炫耀：属于触发行为调整，不随台词批改
- KeepsakeLife.java:743 Keepsakes.fond() 仅含灵梦与魔理沙：属于种族限定设计问题，不随台词批改


## 如厕、憋尿与漏尿（`daily_toilet_leak`）

油库里产生排便或尿意后，在 YukkuriLife.planToilet() 与 tickUrge() 中播报 need_toilet 或 need_toilet_urine（胆小者仅扭动不喊）；此外赤油首次辅助排便（ChildhoodLife:217）与叶衣脏污等待清理（LeafSwaddle:166）也共用 need_toilet。若赶不上厕所、受惊/药剂失禁或叶衣脏污溢出，则触发 leak；若在合规设施、坑沿或船边顺利排完，触发 toilet_done（清爽啦）；若排在错的位置，则触发 toilet_accident。受刺激或极度高兴导致的生理漏尿在 ExcitedLeakState 中按性格分流为 pee_leak_joy / pee_leak_ashamed / pee_leak_shrug / pee_leak_cry；嚣张幼体或亚成油（禁用橙与成油）可能在 TauntPee 中故意朝对手喷尿（pee_taunt）。尿渍与漏尿现场还会触发旁观者反应：嫌恶（pee_puddle_disgust）、亲油安慰清理（pee_parent_comfort，目前出发与到达会各播一次）、手足嘲笑（pee_sibling_laugh）、胆小退缩（pee_sibling_shrink），以及误用 scolded 的长辈训斥（ADMONISH）。

**事件与台词数**：`leak`（48）、`need_toilet`（89）、`need_toilet_urine`（35）、`pee_leak_ashamed`（11）、`pee_leak_cry`（8）、`pee_leak_joy`（8）、`pee_leak_shrug`（10）、`pee_parent_comfort`（10）、`pee_puddle_disgust`（14）、`pee_sibling_laugh`（7）、`pee_sibling_shrink`（8）、`pee_taunt`（9）、`toilet_accident`（34）、`toilet_done`（40）

**缺口与待补**：
- 嗯嗯操 / 学会自己排便的演出台词：wiki/setting/toilet.md 常见写法提到「嗯嗯操」（甩屁屁、打滚、唱歌帮幼体学会自己排），当前没有对应事件与台词。
- 长辈训斥漏尿者（ADMONISH）的专用台词：UrinePuddles.java:300 已实现 ADMONISH 动作但误用 scolded，缺专属责备漏尿者的台词。
- 高兴漏尿（pee_leak_joy）与挑衅喷尿（pee_taunt）实跑触发率为 0：两者代码路径均已存在但本次实跑 0 次，需确认阈值或触发条件是否过苛，玩家日常几乎听不到。
- 叶衣脏污与溢出的专属求助/抱怨台词：LeafSwaddle.java:166,197,210 全部复用 need_toilet / leak，玩家听不出幼体是因为叶衣脏了还是普通想上厕所。
- 赤油首次辅助排便的专属求助与完成夸奖：wiki/setting/toilet.md 已定赤油吃完第一餐后由亲油连续舔着帮忙，ChildhoodLife:217 复用 need_toilet，缺少专属“帮帮排便”和亲油夸奖句。
- 发霉/长期脏污不舒服的提示：wiki/setting/toilet.md 已定又湿又脏久了会发霉（要命的病），LeafSwaddle:159 的 sad.soiled_wrap 还是空事件名（Facts.of("")），没有台词反馈。


## 家族警报与护幼（`family_alarm_protect`）

当油库里亲眼看见捕食者（蕾米莉亚或芙兰）时，若有亲属关系在场则进入家族警报：亲油喊出 `family_alarm_call`，孩子应答 `family_alarm_answer`，逃跑途中各说一次 `family_alarm_flee`，等恐惧峰值退去且四周恢复安静后以 `family_alarm_calm` 解除。遇险护幼时，非捕食种亲油会站出来鼓脸威慑（`protect_taunt`），若成功挑衅引走捕食者则触发 `sacrifice` 与捕食者的 `protect_angered`，被护的孩子按亲密度与性格进入 `protect_child_worry`、`protect_child_selfish` 或 `protect_child_flee`；在宠物罚站/责备场景中，不敢鼓脸的亲油挡在孩子前说 `protect_shield`，敢含泪鼓脸的非捕食种说 `protect_threat`。此外，放哨时远距骤见捕食者会触发 `watch_startle`，面对饲主动作畏惧时触发 `afraid_owner`，而泛用 `afraid` 则被 22 个文件的受惊场景共同调用。

**事件与台词数**：`afraid`（47）、`afraid_owner`（42）、`family_alarm_answer`（23）、`family_alarm_call`（28）、`family_alarm_calm`（29）、`family_alarm_flee`（29）、`protect_angered`（6）、`protect_child_flee`（9）、`protect_child_selfish`（8）、`protect_child_worry`（10）、`protect_shield`（10）、`protect_taunt`（26）、`protect_threat`（8）、`sacrifice`（8）、`watch_startle`（9）

**缺口与待补**：
- 孩子听见亲油警报时喊麻麻/拔拔：当前 `ThreatReaction.java:573` 未传 `to_mother` / `to_father`，台词按红线省去亲属称呼，亲情张力略弱。
- 亲油抛下步行的孩子先逃（低依恋分支）：`ParentCarry.java:2097` 条件恒真导致 `protect_child_flee` 不可达，该戏剧反差实际永远不会出现。
- 引开捕食者时孩子的回应区分：与亲油呼唤落单孩子共用 `protect_child_worry` / `protect_child_flee`，孩子无法明确表达对亲油的担心。
- 多种低频分支长期实跑 0 次：`protect_child_selfish`、`protect_angered`、`protect_shield`、`protect_threat`、`afraid_owner` 在无玩家跑图中均为 0 次（虽有代码挂载），需在玩家试玩场专项验证触发率与观感。
- 通用受惊 `afraid` 跨 22 个系统：不同起因无法点名原因（例如被垃圾帽子吓到、被洪水吓到、被捕食者吓到全说同一池台词）。
- ParentCarry.java:2097 低依恋亲油仍呼叫孩子（|| !followYoung.isEmpty() 为 commit 1527036af0 有意设计）：改动会改变行为，留待单独确认
- ThreatReaction.java:574 afraid 被 22 文件 35 调用点复用：范围过大，需另包按原因拆分
- ThreatReaction.java:573 family_alarm_answer 未传亲油听者，不能用 to_mother/to_father：当前监听对象是捕食者而非发出警报的亲油


## 怀孕、分娩与成长（`family_birth_growth`）

成油通过自然交配爽爽或人类人工辅助后进入孕期，触发期待宝宝（expecting）；穿雨衣的宠物需要脱衣时会向饲主发出 UNCOAT 请求（raincoat_birth_ask，不一定只为分娩）。活产母油进入第一拍用力分娩触发 birth；落地后新生赤油触发 newborn（分继续睡 sleeps_on 与醒来 wakes），家窝蛋槽孵化出的室油赤油触发 hatched。若新生儿落地磕伤，亲油/母油在 greet 或 postpartum beat 触发 newborn_hurt_fear。迟归父油发现宝宝已出生依次触发 late_birth_surprise 及 overjoyed/sorry/boast 之一。成长到子油或成油时触发 grown，变成大肥形态时触发 deibu_developed；caregiver 则被 8 个子系统广泛复用。

**事件与台词数**：`birth`（15）、`caregiver`（29）、`deibu_developed`（12）、`expecting`（23）、`grown`（12）、`hatched`（9）、`late_birth_boast`（8）、`late_birth_overjoyed`（8）、`late_birth_sorry`（8）、`late_birth_surprise`（8）、`newborn`（13）、`newborn_hurt_fear`（22）、`raincoat_birth_ask`（17）

**缺口与待补**：
- 新生儿落地（newborn）与家窝蛋孵化（hatched）实跑 0 次：当前冒烟或运行日志中未触发到这两个事件，无法在实机确认其表现和音色是否贴合。
- 迟归父油道歉（late_birth_sorry）与吹嘘（late_birth_boast）实跑 0 次：实跑仅见 surprise（8次）和 overjoyed（4次），另外两种性格分支从未被验证听到。
- 成长升级（grown）与大肥进化（deibu_developed）实跑 0 次：完整生命周期长跑尚未覆盖自然成长与 deibu 演变瞬间。
- 旧库 newborn/hatched 混入 adult/young 不可达条目，grown 缺 juvenile：年龄档位与真实触发逻辑错位，需要同步清理旧库并补全 juvenile 成长台词。
- 分娩时母油与在场父油的接生/摘帽互动缺少专属对话呼应：设定卡 birth.md 明确提到魔理沙摘帽接孩子及家人围观，目前仅母油第一拍发声 birth，缺少一问一答。
- 出生第一声问候在无人回应时的失落表现：设定卡 family.md 提到「出生第一句是问候，亲油和姐妹要马上回应，不然它会沮丧」，当前未在章节事件中独立覆盖。


## 亲代喂养与教导（`family_care_feed`）

亲代喂养在饿着的孩子求食、亲油决定照料时触发：先播应答 parent_accept_care，随后立即开始找食任务并播 parent_feed_care；父油/伴侣在新生健康宝宝落地的第 0 tick 会播 parent_meet_kin。分享事件 share 共用于七处完全不同的情境（喂完孩子、幼体递食物给玩偶、分食物给饿亲友、被炉分炖菜给玩家或家人、道歉后共享巢、向邻居粮堆运余粮）。教导与训练只在宠物身上触发：开始常规或识数/等零食训练播 lesson_start，习惯或徽章获表扬播 lesson_praised，等零食没忍住提前吃掉播 lesson_refused，有主人的宠物学会新技能并求夸时播 lesson_learned。

**事件与台词数**：`lesson_learned`（16）、`lesson_praised`（18）、`lesson_refused`（15）、`lesson_start`（18）、`parent_accept_care`（38）、`parent_feed_care`（36）、`parent_meet_kin`（24）、`share`（26）

**缺口与待补**：
- 亲油拒绝孩子求食（FamilyFeeding.java:268 anger.care_refused）：当前传的是 Facts.of("")（完全静音），只有转身动作和孩子哭脸，缺乏冷漠/烦躁/嚣张亲油的一句拒喂台词。
- 孩子看到亲油答应求食时的回应（FamilyFeeding.java:266 joy.care_accept_answer）：同样传空 Facts，玩家听不到饿着的小贝比开心地应一声“好耶/快点回来”。
- 等零食训练成功（PetLessons.java:252 wait_learned）：已有独立事件 wait_learned，不在本章节 8 个事件内；后续应单独润色以和 lesson_refused（失败偷吃）形成完整成对演出。
- 宠物拒绝开始训练（PetLessons.java:147）：只有客户端提示文字和短表情，没有宠物自己的拒绝台词（如困了、饿了、不想学）。
- 亲油嚼碎食物准备递进孩子嘴里的瞬间：目前只在动身找食时（parent_feed_care）和已经喂进嘴后（share）说话，缺乏真正的“张嘴、来吃糜”交互时刻。
- 向邻居粮堆运送余粮（HabitatSeasonal.java:148）：此时对面通常没有油库里站着，却播 share（通用分享），容易出现对着空气说“给你”的违和感。


## 孩子走失与重逢（`family_child_lost`）

当幼体离开亲油视野或不在已知同居/窝内超过宽限期时，孩子会哭喊找亲油（胆大者鼓起勇气自己往回找），亲油察觉少了孩子后从轻声呼唤（child_call_ask）一路升级到大喊（child_call_loud）与带哭腔（child_call_tears）。途中遇见熟识同伴会停步打听，久寻不应会按性格自责或嘴硬埋怨；若隔着玻璃看得见孩子却过不去，会安抚等待或尝试撞玻璃。双方重新看见彼此时各自惊呼扑近，随后按分离时长与性格进入短重逢、泪目庆幸、拥抱安抚或嗔怒训斥，并领回家；若搜寻达上限仍无踪影，亲油会绝望放弃。

**事件与台词数**：`addr_child`（18）、`alone_call`（3）、`child_answer_cry`（26）、`child_answer_here`（30）、`child_call_ask`（48）、`child_call_loud`（33）、`child_call_tears`（23）、`child_lost_brave`（19）、`child_search_ask_peer`（21）、`child_search_blame`（12）、`child_search_grumble`（12）、`child_sees_parent`（35）、`child_spotted`（19）、`disowned_alone`（3）、`give_up_search`（14）、`glass_child_answer`（22）、`glass_ram`（12）、`glass_wait`（12）、`kin_returned`（3）、`lost_parent`（54）、`reunion_brief`（21）、`reunion_child`（21）、`reunion_comfort`（14）、`reunion_home`（12）、`reunion_relief`（19）、`reunion_scold`（14）、`search_family`（13）、`wait_family`（13）

**缺口与待补**：
- 亲油刚发现少了孩子的那一拍（worry==20，仅一次）：目前与反复巡搜的呼唤共用 child_call_ask，导致最抓人的一惊（「咦？小贝比呢？」）被埋没在重复呼唤里；建议拆出 child_search_start。
- 隔玻璃告别与彻底放弃断亲的情绪区分：GlassVigil:286 复用 give_up_search，玩家看到亲油明明盯着玻璃对面的孩子却说「找不到、断亲了」。
- 水生魔理沙的独特水上寻子与放弃口吻：AquaticLife.java:286 复用 child_lost_brave，Count.java:203/213 复用 search_family / give_up_search；当前只有陆地口吻，缺水生/螺壳亚种的贴切短句。
- 孩子掉下帽檐/尾巴或落单时的身体部位反应：wiki/setting/family.md 定下搬孩子方式（帽檐/尾巴/嘴含），目前只有魔理沙新写了几句帽檐台词，橙的双尾托娃尚缺专属失落/找回句。
- 其他物种（爱丽丝、帕秋莉、橙、妖梦、蕾米、芙兰）对伴侣走失（wait_family）和归家（kin_returned）的专属台词：这两项偏向伴侣/日常守望而非幼体走失主线，本章只补齐关键短句与 * 兜底，完整差分留待对应伴侣章节补足。
- 实跑中 child_sees_parent 9 次全部丢失、child_lost_brave 重复排队 12 次：前者因 5 个调用点同 tick 撞车；后者对已在游荡中的走失孩子反复触发而非仅初次出发时触发，玩家听感噪杂。


## 亲友濒死、死亡与哀悼（`family_death_mourn`）

当油库里的中枢馅受损进入濒死倒计时时，会触发 dying；若身边有能认出它的亲友目击（至多 4 名），则改播临终遗言 dying_kin，非冷漠亲友在 50+ tick 后延迟触发 kin_dying。对象确认死亡时，按羁绊亲疏分成三档：深厚羁绊播 family_died 并进入哀悼（母茎离体与人类饲主死亡也共用了同一事件）；浅交情播 kin_died_brief 并短暂低落；冷漠关系播 kin_died_cold（按友善度分 sour / plain 两档）且不进哀悼。哀悼期间非峰值播 mourn_miss，峰值按是否受寒分 mourn_sob 与 mourn_sob_cold，安静时回想一次 mourn_recall；走完确认死亡的深重哀悼后播 mourn_over 收尾。

**事件与台词数**：`dying`（13）、`dying_kin`（25）、`family_died`（24）、`kin_died_brief`（17）、`kin_died_cold`（15）、`kin_dying`（17）、`mourn_miss`（12）、`mourn_over`（12）、`mourn_recall`（11）、`mourn_sob`（13）、`mourn_sob_cold`（12）

**缺口与待补**：
- 母茎被切离（DetachedStemBlockEntity:115）没有专属台词：目前借用 family_died，母亲不能明确喊「宝宝们」或乞求别剪茎干，情绪和因果不够具体。
- 人类饲主死亡（Custody:210）没有专属台词：宠物面对饲主倒下理应喊出固定的主人称呼（饲主先生/大哥哥/大姐姐/主人），目前借用泛用 family_died 缺少这层羁绊。
- dying 独自濒死实跑 0 次：玩家可能从未听到过无亲友陪伴的油库里的临终话语，需确认触发条件是否被过快处决或 dying_kin 完全盖掉。
- 哀悼期 5 个事件缺乏种族与年龄差分：mourn_miss / mourn_sob / mourn_sob_cold / mourn_recall / mourn_over 在 speech-tiers.json 里原本为 0 条，赤油与子油只能念成油的共享句。
- 临终亲友回应（kin_dying）缺少双人接话感：dying_kin 与 kin_dying 有 50+ tick 延迟，虽然不会撞车，但目前台词多为单向哭喊，缺乏「别走」回应「先睡了」的对答感。
- 妖梦 kinbao 在悲伤/临终场景的专用短句：按 characters.md，kinbao 偏战斗喊声，目前需要确认红眼或 kinbao 妖梦在亲友死去时是只发短音还是保留克制的哀音。


## 发情、求偶与私奔（`family_heat_courtship`）

成年油库里在健康且压抑值上升时进入发情期（heat_start），待机发情观察拍偶尔抱怨渴望（heat_want）。若发情期结束仍未满足或长期压抑，会反复触发抱怨（heat_unmet，高频）；若遇上合适对象并完成爽爽节拍，则依次播报起拍（heat_relief_1）、中段（heat_relief_2）与释放（heat_relief_3）。爱丽丝的强制追逐若被外部打断，会触发发火（heat_refuse）；被强制的一方在事后发现异常会触发受惊（aftermath_shock），或在茎干开始抽取营养时才突然觉察（aftermath_realize）。单身成油求偶或回应求偶会触发示好（courtship），宠物求偶时会先害羞迟疑（courtship_held），被伴侣转身拒绝时只有追求者发言（courtship_refused）；野生外来油在院外招呼宠物（elope_invite）后，宠物若决定跟走会回头望向院子告别（elope_leave）。

**事件与台词数**：`aftermath_realize`（12）、`aftermath_shock`（12）、`courtship`（31）、`courtship_held`（12）、`courtship_refused`（6）、`elope_invite`（8）、`elope_leave`（10）、`heat_refuse`（4）、`heat_relief_1`（17）、`heat_relief_2`（17）、`heat_relief_3`（17）、`heat_start`（30）、`heat_unmet`（33）、`heat_want`（16）

**缺口与待补**：
- 发情/爽爽全套台词缺少妖梦、蕾米莉亚、芙兰朵露：旧 runtime-lines.json 的 heat_start/heat_want/heat_relief_1-3/heat_unmet/aftermath_realize 仅覆盖主三族与帕秋莉/橙，三只特殊种族完全没台词。
- 求偶被拒（courtship_refused）实装静默：Courtship.java:874 已调用该事件，但 speech-tiers.json 与 runtime-lines.json 均无对应台词。
- 配对双方缺乏一问一答的呼应：SukkiriTimeline 与 beginCourt/receiveCourt 均各自独立抽句，没有按“发出者→接受者”做区分或呼应。
- 拒绝求偶的一方（有伴侣者）转身拒绝时全程无声：Courtship.java:878-885 的 tickDeclinedAnswer 只做转头背对动作，没有配对的拒绝对白，玩家可能误判为卡住或没看见。
- 私奔（elope_invite / elope_leave）与 heat_refuse / courtship_refused 实跑 0 次：长期跑测中未触发过这些低频分支，需确认触发门槛与演示场景是否覆盖。


## 玩家抚摸与温柔安抚（`player_gentle_touch`）

玩家对油库里温柔说话或轻抚时触发 gentle（若宠物对主人处于 TORN 则转 gentle_owner_torn、处于 BROKEN 则转 gentle_owner_flinch）；但 gentle 目前还被离家告别、抱起幼体、打猎与采食归来、挖洞建巢完工等 6 处非玩家场合共用。饲主通过轮盘夸奖生效后触发 pet_praised，按数值与重复疲劳分为 relieved/aloof/proud/glad/shy 五拍并带上主人称呼变体。用湿布擦身抗拒（DEFIANT）触发 anger.wash_refuse（GUARDED 沉默），擦干净进入 FRESH_CHEER 触发 washed（游戏内无清水浴缸与肥皂）。使用橘汁、面粉膏或除霉剂治疗时触发 treated（施治者为主人则路由至 treated_owner）；除霉剂仅部分缓解重霉时仍复用 treated。

**事件与台词数**：`gentle`（83）、`gentle_owner_flinch`（23）、`gentle_owner_torn`（26）、`pet_praised`（74）、`treated`（23）、`treated_owner`（42）、`wash_refuse`（25）、`washed`（27）

**缺口与待补**：
- 湿布擦身 GUARDED 拒擦（sad.wash_refused_guarded）：YukkuriLife.java:2014 传空事件名，玩家擦身被戒备拒绝时没有任何台词。
- 湿布擦身 FLINCH 与 EASE 中间阶段：WashProgression.java:93,95 仅播放动作表情，台词为空；缺少「好凉别碰」「慢慢习惯了」的过渡短声。
- 除霉剂部分缓解（sad.mold_partial_relief）：BodyLife.java:268 与彻底治愈共用 treated，缺少既表示「没那么糟了」又承认「还没完全好」的专用事件。
- 6 处非玩家抚摸场合从 gentle 拆分：离家告别（IndependenceLife:226）、抱起幼体（ParentCarry:2717）、狩猎/采食归来（ForageTrip:1170,1183）、建洞/扩洞/认领（HabitatHomes:1085-1100）、建巢完工（HabitatLife:975）均缺专属台词事件。
- pet_praised 的 aloof 与敌意/其余拍主人称呼变体：代码明确请求 aloof，但旧库 0 条；owner_bro/sis/master 仅覆盖 glad 拍，relieved/proud/shy/aloof 拍仍缺少固定主人称呼差分；也未设 hostile 拍。
- 幼体轻抚舔啃/印记反应（pet.md 设定）：wiki/setting/pet.md 提到常用指尖蹭幼体会形成如亲油般依恋、幼体爱嚼指尖表示感激，当前仅靠通用 gentle 表达，无专属反馈。
- 清水浴与湿布擦身的设定差异（toilet.md 设定）：设定可选素材有温水浴（N120），游戏内仅实装湿布擦身（wash）与橘汁盆；需保持台词不提洗澡/肥皂/融化。
- 妖梦 kinbao 口癖词形备注（glossary vs how-they-talk）：docs/DIALOGUE_STYLE.md 与 glossary（12-29 定稿）锁定 miyo/kinbao = 咪呦/金寶；how-they-talk.md 提醒旧库部分 金寶 为 ちーんぽ 误译且原义偏向战吼。本稿已按现行规范保持 金寶 并彻底去除与 miyo 的机械镜像，后续若总负责人统一词形可一并替换。
- treated 无 healer 时的非人类施治场景与 juvenile 档位补齐：TreatmentItem.apply() 支持 healer=null，旧语料大量直呼人类先生；pet_praised / wash_refuse / treated_owner 旧库缺 juvenile 或 young 档（依赖跨档回退）。
- 擦身戒备拒擦与初擦/渐松中间拍：wash_refused_guarded 与 WashProgression FLINCH/EASE 当前静音，涉及节奏取舍，暂留空。
- gentle 拆出 gentle_owner 专用事件：目前 gentle 内已含主人关系分支（非抚摸的 6 个误用调用点已静音）；是否彻底拆事件属取舍。


## 亲人被人类抓走（`player_kin_grip`）

当人类抱起、持续握住或击打油库里的幼体或成年亲人时，目击或听见呼救的亲油与家人按亲疏、勇气和自身身份触发不同反应：信任饲主的幼体被抱起或放下时安心或紧张守望（kin_lift_calm/tense）；非饲主抱走或击打时按反应分为跟随、抗议、哀求、不敢动、冲撞与盾挡（kin_lift_* / kin_stand / kin_beg）；非父母家人走近握持者时触发害怕、悄悄靠近、跟随、求情、斥责、冲撞或无助哭泣（kin_held_*），而被抓住的油库里同时哭喊求救（kin_grip_cry）；父母持续面对握持者时从初轮蹭腿/磕头/大哭/冲撞升级到 _more 阶段；放开后触发获释啜泣（kin_released_sob）、重逢（kin_reunion）、回窝抱团（kin_huddle）、贴身安慰（kin_comfort_*）与留守陪伴（kin_beside）。

**事件与台词数**：`kin_beg`（13）、`kin_beside`（14）、`kin_charge`（5）、`kin_charge_more`（4）、`kin_comfort_come`（7）、`kin_comfort_pressed`（5）、`kin_comfort_received`（7）、`kin_grip_cry`（16）、`kin_held_creep`（5）、`kin_held_fear`（6）、`kin_held_follow`（5）、`kin_held_plead`（6）、`kin_held_ram`（6）、`kin_held_scold`（6）、`kin_held_weep`（6）、`kin_huddle`（16）、`kin_lift_attack`（12）、`kin_lift_calm`（14）、`kin_lift_dare_not`（12）、`kin_lift_follow`（13）、`kin_lift_plead`（13）、`kin_lift_protest`（14）、`kin_lift_tense`（13）、`kin_plea_cry`（12）、`kin_plea_cry_more`（4）、`kin_plea_kowtow`（5）、`kin_plea_kowtow_more`（4）、`kin_plea_nuzzle`（6）、`kin_plea_nuzzle_more`（4）、`kin_released_sob`（7）、`kin_reunion`（13）、`kin_stand`（18）

**缺口与待补**：
- 非父母家人看到幼体被安全放下后的松一口气：KinWitness.java:751 对非父母传空事件名 ""，伴侣/手足全程紧张却在放下后毫无反馈。
- 被抓住的油库里（kin_grip_cry）与亲油抗议/求情（kin_lift_protest / kin_lift_plead）的直接一问一答：目前双方各自独立触发事件，没有针对彼此台词的回应链（如孩子喊「救命」后父母接「马上就来」）。
- 实跑中多数抓握升级事件几乎未触发：kin_plea_nuzzle* / kowtow* / kin_charge* / kin_held_* 实跑多为 0–1 次，玩家很难看到完整升级演出链路。
- 父母安抚幼体 vs 幼体安抚受惊父母的角色区分：WoundComfort.java 中 kin_comfort_come 由幼体说出，而 kin_comfort_pressed/received 双向共用，缺少明确区分。
- 亲油在被持续握住期间看到同类刚被放开时，缺乏针对不同亲属关系（伴侣/手足）的专属重逢句：kin_reunion 目前同时覆盖父母和亲油，不能放开写死「妈妈」或「小贝比」。


## 改名、受惊与事后检查（`player_rename_shaken`）

本章涵盖三组实际触发：(1) 玩家或命令对油库里使用非种名命名牌时，Naming.java 按 ForcedCall 压力阶段依次触发 renamed_upset（FRESH/PUZZLED）→ renamed_protest（BOTHERED）→ renamed_despair（PLEADING）→ renamed_broken（BROKEN）；若叫的是它自己的种名则走 joy.name_intro 开心接受。(2) 当油库里曾因某个人类（玩家或 HumanNpc）受惊且失去其视线时，PersonGoal.java:693 先触发 shaken_check 四处张望确认，待恐惧消退且不再敌视时在 712 行触发 shaken_over 松口气并 beliefGone。(3) PeerDefense.java:179 的 jeerFlinch(tearful=true) 调用 fear.taunt_flinch 并以 shaken_after 为台词键，实际表现的是被同伴嘲弄吓哭的瞬间退缩，而非一般危险后的余悸。unrecognized 则属头饰缺失认不出同伴，已标为越界移出。

**事件与台词数**：`renamed_broken`（22）、`renamed_despair`（28）、`renamed_protest`（30）、`renamed_upset`（28）、`shaken_after`（45）、`shaken_check`（37）、`shaken_over`（27）

**缺口与待补**：
- shaken_after（3,765 次）、shaken_check（1,566 次）、shaken_over（202 次）缺少八种族专属台词：三个高频事件此前只落在 situation.json 的 species='*' 泛用池里，所有种族听起来一模一样且偏人类口吻。
- renamed_upset 缺少宠物称呼与性格变体：speech-tiers.json 中 renamed_protest/despair/broken 各有 108 条（含 owner_bro/sis/master），但 renamed_upset 仅 27 条且无 owner_* 或 cocky/timid 分支。
- renamed_* 缺少 young（亚成油）声线档：speech-tiers.json 仅提供 baby、juvenile、adult 三档，亚成油改名时被迫回退其他档位。
- 改名压力阈值偏高导致后两阶难见：ForcedCall.NAME_WEIGHT=1.95、BROKEN_AT=6.80（连击窗口 25 秒），正常游玩极少连改 4 次以上，renamed_despair/broken 几乎听不到。
- 设定卡提及『幼体被取名会吐馅』：wiki/setting/ornament.md 写有幼体吐馅，但 Naming.java:33 按用户 10-18 裁定不致死并封顶于 breakpoint-5，因此当前只表现哭泣与不安涨值，不会吐馅。
- 被叫到本种名时的肯定回应（joy.name_intro）：Naming.java:106 在种名命中时播放 joy.name_intro，属于同一改名流程但未列入本章 course，后续应在对应喜悦/命名章补齐。
- Naming.java:95 员工使用名牌跳过 renamed_* 台词：属于行为与演出设计决定
- Naming.java:159 FRESH/BOTHERED/PLEADING/BROKEN 与 PUZZLED 演出入口不统一：需跨入口统一重构，超出台词批范围
- YukkuriSocial.java:1253 unrecognized 仍被调用且归属失饰识别章：已保留旧句，待失饰识别章重写


## 路遇人类：靠近、打招呼与打人（`player_stranger_human`）

玩家或街头 NPC 靠近油库里时，按关系、性格与处境依次判定 GREET、WATCH、AVOID、INSULT 或护幼；流浪油看见人类手持食物会进入 person_food_in_hand 观望。人类持续尾随、驱赶、冲跑、挥动操作工具或动手打人/踢人时，触发对应的退避、惊叫、控诉与目击反应；受惊或挨打后触发习得恐惧与逃回窝门口喘息。

**事件与台词数**：`learned_cue_fear`（3）、`learned_cue_owner`（10）、`learned_nest_safe`（10）、`learned_witness_fear`（5）、`person_came_running`（10）、`person_curious_watch`（19）、`person_food_in_hand`（17）、`person_keeps_following`（15）、`person_known_near`（31）、`person_sent_off`（11）、`person_slip_cry`（9）、`person_stranger_near`（52）、`person_struck_friend`（4）、`person_struck_kin`（9）、`person_struck_known`（3）、`person_struck_me`（12）、`person_struck_peer`（3）、`person_tool_in_hand`（14）、`person_young_beside`（13）、`street_kicked`（10）、`tool_appease`（12）、`tool_appease_owner`（16）

**缺口与待补**：
- 被迫回礼后露出真实情绪（setting/human.md）：设定要求刚挨打、害怕、生气时被招呼也要先回礼再露真情；当前 PersonGoal.GREET 只有单句且一律走 joy.human_greeting，没有“咬牙回礼+变脸”的第二拍。
- 打人/护崽时不同年龄与种属的差异台词：旧库里 person_struck_* 与 street_kicked 全物种共用同一句 2-3 字短词；本次补齐了八种属分化，但代码里尚无专门针对幼体被打的 parent_struck_young 事件区分。
- 对熟人/陌生人手持食物时的非流浪油反应：person_food_in_hand 仅在 STRAY 分支触发；野生油或极饿普通油目前走别的路径，玩家拿食物走近时可能沉默。
- street_kicked 缺少关系/性格分化路由：HumanStreet.kick 未传 .to(npc) / .tone(...)，导致嚣张与胆小台词无法自动区分。


## 争夺食物、床位与玩具（`social_contest`）

当两只油库里同时看中同一份食物、床位（或窝位）、玩具、玩偶或粮堆时，系统发起争夺（Contest），按双方体型、健康、胆量、需求与后援决定走和平礼让（POLITE_YIELD）、抱怨退让（COMPLAIN_YIELD）、相扑推搡（SUMO_DECIDE）、鼓脸比拼（PUFF_DECIDE）还是直接撞击（ATTACK_DECIDE）。相扑开场双方分别说 contest_faceoff 与 contest_tussle；鼓脸赛在开场时由胜方喊 contest_puff 或掠夺/恶霸版的 contest_puff_raid，弱方气势垮掉时说 contest_puff_fold；撞击前占优方说 contest_threat，败方逃离时说 contest_lost；胜方按奖品说 contest_won_food/bed/toy/doll。夺窝驱逐（DenTakeover）复用 contest_yield_complain 与 contest_yield_polite；食盆/水盆排队由 YukkuriLife 触发 dish_guard_claim/release 与 dish_wait_timid/giveup；避雨处挤占由 FoundShelter 触发 shelter_contest_puff。

**事件与台词数**：`contest_faceoff`（17）、`contest_lost`（13）、`contest_puff`（16）、`contest_puff_fold`（15）、`contest_puff_raid`（14）、`contest_thanks`（15）、`contest_threat`（14）、`contest_tussle`（16）、`contest_won_bed`（12）、`contest_won_doll`（10）、`contest_won_food`（12）、`contest_won_toy`（11）、`contest_yield_complain`（15）、`contest_yield_polite`（16）、`dish_guard_claim`（14）、`dish_guard_release`（13）、`dish_wait_giveup`（12）、`dish_wait_timid`（13）、`shelter_contest_puff`（13）

**缺口与待补**：
- 被夺窝后耸肩认栽（DenTakeover:238）：目前复用 contest_yield_polite，没有“家被占了只能认栽走人”的专属台词。
- 掠夺战的抢夺方 vs 守窝方（contest_puff_raid）：同一事件同时给恶霸抢劫者和守家者使用，双方立场相反，导致台词必须两边兼容。
- ATTACK_DECIDE 开场对峙：Contest.java:304 仅在 PUFF_DECIDE 时说开场挑衅，直接开打的对峙阶段全程静音。
- 争夺中途奖品消失（Contest.java:725）：gone() 传了空台词，两只油库里只会困惑脸沉默收场。
- 水盆与食盆专属语气：dish_guard_* 与 dish_wait_* 共用食盆和水盆，无法分别说出“口渴”或“好香”。
- 实跑覆盖极低（9/19 事件实跑 0 次）：contest_puff_raid、contest_won_bed/toy/doll、contest_lost、dish_guard_release、dish_wait_timid/giveup、shelter_contest_puff 在采样实跑中均为 0 次，后续改完需要专门安排试玩/冒烟确认演出可见。


## 护粮堆与抓偷吃（`social_pile_thief`）

当油库里守着自家或聚落公仓粮堆（ForagePile）时，若亲眼看见或听见有同类或人类来偷拿，就会进入护粮对峙（PileStand / PileTheft）：先惊觉（pile_thief_seen），再视情况呼叫同伴（pile_call_others）。胆量与血量够的个体会吐出嘴里食物、怒吼警告（pile_shout_*）、逼近施压（pile_press_*）、赶跑后斥责（pile_scold_away），保住余粮后安心（pile_look_after）；认出是熟人偷拿则抱怨对方（pile_friend_took）；胆小或打不过的个体则会哀求（pile_plead_*）、边退边呜咽（pile_whimper），事后对着变少的粮堆伤心（pile_mourn）。偷粮者若大胆且被目击，会得意自语（narrate_steal_bold）；宝物或非玩偶纪念物被拿走时触发 treasure_stolen。注意 narrate_hide 实际只在 ParentCarry 带幼体躲入掩体时触发，与偷粮无关。

**事件与台词数**：`narrate_hide`（8）、`narrate_steal_bold`（13）、`pile_call_others`（12）、`pile_friend_took`（7）、`pile_look_after`（11）、`pile_mourn`（12）、`pile_plead_human`（8）、`pile_plead_yukkuri`（8）、`pile_press_human`（11）、`pile_press_yukkuri`（9）、`pile_scold_away`（14）、`pile_shout_human`（15）、`pile_shout_yukkuri`（16）、`pile_thief_seen`（16）、`pile_whimper`（7）、`treasure_stolen`（13）

**缺口与待补**：
- 聚落守粮者隔墙听见动静但未目击（den_raided_fear）：PileTheft.java:164 实际调用了 den_raided_fear，但课程表漏列，现有旧台词又只有“小偷！”“别抢！”。
- 护粮全套事件实跑 0 次：pile_thief_seen 至 pile_friend_took 共 13 个事件实跑均为 0 次，目前缺乏实机触发验证，玩家很难在日常游玩中看到护粮对峙完整演出。
- 偷粮者被当场喝止/追赶时的回应：目前只有大胆偷粮者得意自语（narrate_steal_bold），缺少被抓包吓一跳吐粮求饶或边跑边回嘴的对称台词。
- 熟人拿粮被抱怨后（pile_friend_took）的回话：目前只有护粮者单向抱怨，被点名的熟人没有“借一下嘛/下次补给你”之类的回应，双人对话不闭环。
- 赤油/子油在护粮事件的覆盖：大部分护粮事件只在成年档触发（PileTheft.java:187 要求 adult()），若未来幼体守在粮堆旁受惊哭喊，目前没有幼语专属反应。


## 乞讨与流浪求生（`stray_begging`）

本章合并了三条独立的乞食与求收养路径。第一条（beg_*）在 BegBite.java：饥饿的流浪油主动靠近嘴里叼着食物的宠物油，经过犹豫、哀求（beg_ask）后，宠物按性格与饥饱选择分食（beg_offer → beg_thanks）、求助饲主（beg_help → beg_curse）或拒绝（beg_refuse）；被拒的流浪油可能再次哀求（beg_plead_again）、绕圈跺脚（beg_pester）、哭泣（beg_cry），或在满足体型与敌意条件时直接抢食（beg_robbed → beg_chase / beg_grudge）。其中 beg_refuse 还被 KotatsuStewGoal.java:204 的暖桌看守者拒绝分炖菜共用。第二条（stray_ask_* / stray_refuse_*）在 PersonGoal.java：流浪油向人类求收养、想被带回家（并非讨食！），分胆小、犹豫、缠人三种开场，以及被拒后的垂头、溜走、咒骂三种反应。第三条（forage_beg_*）在 YukkuriLife.java + HungryBeg.java：空手饥饿的油库里向玩家讨食，按体力与警惕分为空手、胆小、疲惫三种姿态和放弃离开（forage_beg_giveup）。

**事件与台词数**：`beg_ask`（35）、`beg_chase`（5）、`beg_cry`（6）、`beg_curse`（4）、`beg_grudge`（4）、`beg_help`（4）、`beg_offer`（22）、`beg_pester`（6）、`beg_plead_again`（9）、`beg_refuse`（25）、`beg_robbed`（5）、`beg_thanks`（12）、`forage_beg_empty`（6）、`forage_beg_giveup`（4）、`forage_beg_timid`（4）、`forage_beg_weary`（4）、`stray_ask_hesitate`（4）、`stray_ask_pester`（6）、`stray_ask_timid`（5）、`stray_refuse_curse`（3）、`stray_refuse_droop`（3）、`stray_refuse_slink`（3）

**缺口与待补**：
- 流浪油求收养（stray_ask_*）被人类接受后缺乏本章节收尾台词：PersonGoal.java 只覆盖了求收养和被拒，没有对应的开心跟回家应答（需确认是否归入 pet_adoption 章节）。
- 实跑 0 次的低频分支（beg_pester、beg_robbed、beg_help、beg_curse、stray_ask_*、stray_refuse_*、forage_beg_*）：冒烟测试或常规游玩中极少触发，需要专项场景确认触发条件是否过严。
- 分食成功后的宠物收尾回应：BegBite:201 流浪油道谢（beg_thanks）后宠物只有 joy.beg_shared 动作，没有一句得意或温厚的回话。


## 帽船生活、满载与落水自救（`water_boat_voyage`）

水生魔理沙在岸上找不到水边时想回水边（want_water_home），靠岸时会招呼岸上的幼体上帽船（call_aboard），幼体划着自己的小帽并排随行时呼应（convoy_call）。帽船摇晃时乘员受惊（boat_rock_startle），超载险情后亲油按依恋与苛刻分别叹重或抱怨（hull_feels_heavy_warm / cold）；往帽内粮仓存粮及装满时反馈（hat_food_stored / hat_food_full）。任何非水生油落水或水生油体力耗尽时呼救（water_help），帽子/蝴蝶结漂远、够不到或找回时依次出声（hat_drifting / hat_out_of_reach / hat_recovered）。落水者会放帽当浮板、游向浮帽、抓缘拉升、滑落或成功上岸（self_rescue_*）；水生亲油或同伴会主动发起辫子或嘴部救援并在救上帽船或救上岸时收尾（braid_rescue_*）。

**事件与台词数**：`boat_rock_startle`（23）、`braid_rescue_grip`（4）、`braid_rescue_mouth_grip`（18）、`braid_rescue_offer`（11）、`braid_rescue_safe`（11）、`braid_rescue_safe_ashore`（4）、`call_aboard`（9）、`convoy_call`（16）、`hat_drifting`（10）、`hat_food_full`（3）、`hat_food_stored`（4）、`hat_out_of_reach`（10）、`hat_recovered`（8）、`hull_feels_heavy_cold`（5）、`hull_feels_heavy_warm`（5）、`self_rescue_climb`（4）、`self_rescue_grip`（8）、`self_rescue_hat`（6）、`self_rescue_hat_seek`（8）、`self_rescue_safe`（21）、`self_rescue_slip`（4）、`want_water_home`（16）、`water_help`（31）

**缺口与待补**：
- 帽船储粮（hat_food_stored / hat_food_full）实跑 0 次：实跑统计中从未触发玩家/个体往水生魔理沙帽船存粮；建议核查交互入口是否显眼、帽内粮仓教程/提示是否清晰。
- 编队随行时领队亲油没有回应：Convoy.java:156 幼体喊 convoy_call 后，仅更新亲油的 companion memory，没有对称的亲油回应台词（如「跟紧啦贼！」「慢点划！」）。
- 攀爬发力（self_rescue_climb）与滑落（self_rescue_slip）实跑 0 次：可能是抓缘时已播放 self_rescue_grip 占用了发声窗口（!gripped 条件过严），或测试场景很少触发 SLIPPED。
- 嘴部救援（braid_rescue_mouth_grip）与救上岸（braid_rescue_safe_ashore）实跑 0 次：实际水中救援几乎全走辫子并直接救上帽船；如果玩家期待非魔理沙种族用嘴救孩子上岸，需补场景验证。
- 获救者没有感谢/惊魂未定回应：Rescue.java:227 仅由救援者说 braid_rescue_safe / braid_rescue_safe_ashore，获救的幼体或同伴获救后没有对答台词。
- 帽船靠岸呼唤（call_aboard）触发极少（实跑 4 次）：实跑中很少看见亲油主动把岸上孩子叫上帽船，多半是直接走过去抱起。
- 其余 6 种油库里在帽船生活/落水后的个性差异覆盖：旧词库中仅 boat_rock_startle 和 water_help 给了全 8 种的占位句，self_rescue_safe 没有任何非魔理沙/妖梦的专属台词；本次已补齐。
- Rescue.java:65 恐惧脸下回退 speakCue 仅发声不换脸：需保证落水者听见救援呼喊，保持现状
