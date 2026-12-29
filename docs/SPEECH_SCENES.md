# 实装场景对白总表

本页由 `<py> scripts/build_speech_scenes.py --write` 从已完成章节自动生成（`--check` 仅作按需核对，不进门禁）。仅含本项目自撰的场景说明、事件列表、台词数量与缺口清单，不含外部原文或路径。

- 已完成章节：9 章

| 章节 | 标题 | 事件数 | 新台词 | 旧句保留/改动/替换/删除 | 缺口 |
| --- | --- | ---: | ---: | --- | ---: |
| `daily_cold_weather` | 寒冷、下雨与打雷 | 7 | 202 | 0 / 0 / 479 / 4 | 5 |
| `daily_lane_yield` | 窄路让路与堵路 | 7 | 147 | 14 / 2 / 306 / 44 | 6 |
| `daily_meal` | 吃东西与口味反应 | 24 | 359 | 3 / 4 / 1146 / 76 | 12 |
| `daily_mood_affection` | 情绪、撒娇与蹭蹭 | 18 | 234 | 4 / 27 / 488 / 10 | 10 |
| `daily_sleep_wake` | 睡觉与睡醒 | 13 | 255 | 5 / 29 / 1818 / 267 | 5 |
| `daily_toilet_leak` | 如厕、憋尿与漏尿 | 14 | 331 | 1 / 78 / 110 / 23 | 6 |
| `family_alarm_protect` | 家族警报与护幼 | 15 | 292 | 34 / 52 / 813 / 414 | 5 |
| `family_child_lost` | 孩子走失与重逢 | 28 | 546 | 6 / 168 / 558 / 97 | 6 |
| `player_gentle_touch` | 玩家抚摸与温柔安抚 | 8 | 323 | 3 / 57 / 1121 / 131 | 11 |

## 寒冷、下雨与打雷（`daily_cold_weather`）

室外体感温度跌入寒冷分级时，TemperatureLife 按每个 severity 等级触发一次 cold 抱怨（若身旁有能听见的亲油，孩子会提高优先级并在真正开口后触发冷哭回应）。下雨或暴风雨时，WeatherReaction 在进入躲雨阶段时触发 rain_run；若遇到涨水则改为 afraid。雷暴中醒着且未被吓懵的个体听见响度>=0.25 的雷声且未被该雷惊醒时触发 thunder。避雨掩体方块被移除时触发 shelter_removed_fear；闻到超出忍耐的尸体/腐坏馅臭味时触发 stench（非排泄物）；看见曾烫伤己的无持有人火源触发 fire_fear；脚底严重烫伤首次发作触发 sole_burned。

**事件与台词数**：`cold`（44）、`fire_fear`（14）、`rain_run`（54）、`shelter_removed_fear`（14）、`sole_burned`（14）、`stench`（28）、`thunder`（34）

**缺口与待补**：
- 雨停了/天晴松一口气：WeatherReaction 只在下雨启动躲雨时触发 rain_run，缺少雨停安全后走出屋檐的轻快台词（setting/season.md 提到雨停需晒干再出门）。
- 同伴掉进水里岸边喊救命：setting/season.md 写明陆生油掉水里时同伴在岸边追着喊，目前日常天气章节只有自身躲雨 rain_run，无岸边呼救/担忧句。
- 炎热吐舌/摊开找树荫抱怨热：chapter 覆盖了寒冷与烫伤，但 TemperatureLife 的炎热体感与找荫乘凉在本章无对应事件覆盖。
- 避雨处被拆时区分是否淋雨/夜间暴露：FoundShelter.removed 已知 wet 布尔值（wet==true 会增加 12 潮湿），但未传入事件变体或拆分为淋湿暴露，也未传入拆除原因。
- 雷声惊醒后的专有反应：WeatherReaction:1002 在被雷惊醒时静默 thunder，转由 wake_startle_peer/wake_dazed 接管，但后者不提雷声，玩家可能听不清为何惊醒。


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

**事件与台词数**：`awake`（32）、`sleep`（40）、`wake_call`（23）、`wake_dazed`（14）、`wake_defy`（18）、`wake_failed`（11）、`wake_grumpy`（15）、`wake_peer_grumpy`（18）、`wake_shout`（18）、`wake_sorry`（20）、`wake_startle`（12）、`wake_startle_peer`（16）、`wake_stay`（18）

**缺口与待补**：
- 刚自然睡醒但很饿或很冷：awake 只判 rested，不区分醒来时是否饥饿/受冷，玩家看到它精神喊醒来下一秒就哭饿。
- 挨打惊醒的痛呼差分：StruckResponse:130 走 wake_dazed，目前没有独立挨打醒来台词，只能说迷糊泛句。
- 轻触/抱起叫醒与警报半醒区分：wakeForContact 与 wakeForAlarm 都走 wake_dazed，玩家温柔抱起睡觉油库里时听不到困倦撒娇或对主人的回应。
- 幼体孤单入睡/醒来不安：mind.md 规定幼体怕孤单，但 sleep/awake 没有 with_young 或落单变体，赤油独睡时无法表达怕孤单。
- 睡醒后被主人温柔抚摸/打招呼的迷糊回应：wakeForGreeting(600) 刻意跳过 wake_dazed 直接静音等待打招呼反射，没有困倦破音的「油库里……」过渡句。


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
