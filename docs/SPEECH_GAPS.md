# 对白缺口清单

68 章对白接入后仍缺的内容，按玩家体感排序；各章触发与事件见[实装场景对白总表](SPEECH_SCENES.md)。条目由代理对照代码核过，动手前仍须先看真实调用链。

## A 类：此刻没有台词，或说错话/顺序反了（9 项）

| 编号 | 玩家看到或漏掉什么 | 什么时候发生 | 章节 | 证据 | 工作量 |
| --- | --- | --- | --- | --- | --- |
| A01 | 亲油发现少了孩子时，只播放普通报数句而不是先惊呼「小贝比呢？」，玩家看不出它发现了走失。 | 宠物数完孩子发现数量不对时 | `count_children / family_child_lost` | `PetStudy.java:86` | 小 |
| A08 | 嗯嗯奴隶被喝令去清理嗯嗯坑时只有委屈动作没有声音；聚落饥荒解除、以及配给不公时成员也全程无声。 | 嗯嗯奴隶被指派清坑、饥荒解除或配给不公时 | `colony_migrate_explore / daily_hunger_famine` | `SettlementSociety.java:232; Rations.java:292-294,360` | 中 |
| A11 | 亲油看见友好人类喂自家孩子时，顶着「吃饱」脸拍并借用通用致谢词；而不知情的亲人看见亲属发霉时也全程沉默。 | 友好人类喂幼体、或不知情亲人目击发霉时 | `daily_meal / colony_mold_exile` | `YukkuriInteractions.java:191; MoldExile.java:773` | 小 |
| A13 | 油库里把食物递给玩偶/朋友、分炖菜、给邻居粮堆送余粮、以及家油搬蛋与存粮等多处共用泛化事件，台词不能准确点名眼前对象。 | 搬蛋、存粮、送余粮、拒收食物等场景 | `house_egg_nest_life / family_care_feed` | `HouseLife.java:791,1198,1244; FoodAnswer.java:14-18` | 中 |
| A14 | 垃圾头饰被嘲笑后畏缩与怯懦拒戴共用同一批词；头饰被剪/被摘/被抢/够不到、以及碎片拼合与玩家归还也全共用同一批词。 | 头饰破损、被抢被剪、戴垃圾帽被笑、碎片拼合时 | `stray_junk_headwear` | `JunkHeadwear.java:159,194; OperationLife.java:1507; Headwear.java:690` | 中 |
| A16 | 宠物口令「过来」在开心冲过来和吓得发抖过来时说同一批词；手势引导时「故意抗命」和「没看懂困惑」也共用同一批词。 | 玩家用口令喊宠物过来、或用手势引导时 | `player_voice_cmd` | `PetCommandGoal.java:239-242; PointingAct.java:241,250` | 中 |
| A19 | 爱丽丝强迫发情行为结束后，评价好坏是抛硬币随机决定的，完全不管是否成功结算或体力耗尽；若结算成功，受害者脱身后反而沉默跑开。 | 爱丽丝强迫行为结束、或受害者被结算放开时 | `family_forced_mating` | `AgitationLife.java:627,689-693` | 小 |
| A25 | 非油库里进入萎缩期奄奄一息时仍走和狂暴期一样的嘶吼事件；两栖水下所有低优先级台词也全被替换成同一批气泡音，听不出开心还是受惊。 | 非油库里萎缩期、或两栖油库里水下发声时 | `rare_non_yukkuri / special_kanroken_shell` | `MindLife.java:1066; YukkuriEntity.java:2679-2681` | 中 |
| A26 | 重伤持续漏馅时只播通用 `wounded` 不带重伤程度；吃辣/撞玻璃、以及各种不同起因的受惊（35处）也全挤在 `hurt` / `afraid` 里，玩家听不出原因。 | 漏馅扣血、吃辣撞玻璃、遇各类惊吓时 | `combat_hurt_flee / family_alarm_protect` | `BodyLife.java:578; ThreatReaction.java:574` | 大 |

## B 类：台词已经写了，但正常游玩几乎或永远听不到（7 项）

| 编号 | 玩家看到或漏掉什么 | 什么时候发生 | 章节 | 证据 | 工作量 |
| --- | --- | --- | --- | --- | --- |
| B01 | 一大批社交/宠物/聚落/广场场景在自动实跑里为 0 次（如宠物吹嘘、盘问、立家规/认错、护粮、商店、考试、徽章广场、帽船储粮、吵架和好、农田偷摘等），玩家日常很难撞见或需专项试玩确认门槛。 | 常规游玩与自动化跑图期间 | `pet_* / town_* / social_pile_thief / social_quarrel_makeup / colony_home_forage / water_boat_voyage` | `docs/SPEECH_SCENES.md (全表实跑统计)` | 大 |
| B03 | 捕食种俯冲威吓尖啸（`predator_screech`）和日常闲置自言自语（`idle`）在代码里根本没有调用语音，写了台词玩家也永远听不到。 | 捕食种扑猎、或油库里安静发呆时 | `predator_life / daily_idle_greet` | `Behaviors.java:191; NativeDialogue.java:341` | 小 |
| B04 | 改名压力阈值偏高（连击窗口 25 秒、需连改 4 次以上），正常游玩几乎永远听不到崩溃绝望那两档改名台词。 | 玩家连续反复给同一只油库里改名时 | `player_rename_shaken` | `Naming.java / ForcedCall (语料记录)` | 小 |
| B05 | 非魔理沙种族永远不会触发对玩偶说话（`doll_talk`），因为代码把喜欢玩偶的种族硬限定在灵梦与魔理沙。 | 爱丽丝、帕秋莉、橙、妖梦、蕾米、芙兰接触玩偶时 | `daily_thing_san` | `KeepsakeLife.java:743 (Keepsakes.fond)` | 小 |
| B06 | 散步要连续走满整整 192 格才触发一次享受散步（`walk_enjoy`），短途遛弯的宠物几乎永远说不出开心散步的话。 | 玩家牵绳带宠物短途散步时 | `player_leash_walk` | `PetWalk.java:123` | 小 |
| B07 | 部分旧台词库存在严重「键遮蔽」或不可达标签（如 `player_scold_soothe` 47 键、`player_leash_walk` 21 键、`player_voice_cmd` 17 键、`daily_lane_yield` 8 键、以及 `welcoming`/`insolent`/`careful` 等未发射标签），写了也不会被选中。 | 选句阶段 | `player_scold_soothe / player_leash_walk / player_voice_cmd / family_care_feed` | `art/dialogue/speech-tiers.json & situation.json` | 中 |
| B08 | 多章宠物互动（被骂/安抚、改名、立家规、吹嘘、盘问、请求、放下/遗弃、被打伤求饶等）虽有固定主人称呼机制，但仍大量缺 `owner_bro`/`owner_sis`/`owner_master` 变体，玩家选好称呼后很多瞬间会退回泛称。 | 选定大哥哥/大姐姐/主人后日常互动时 | `player_* / pet_* / combat_hurt_flee` | `DialogueStyle.java; PetRequests.java:196; Conscience.java` | 大 |

## C 类：设定卡要求、但目前缺少的反应（4 项）

| 编号 | 玩家看到或漏掉什么 | 什么时候发生 | 章节 | 证据 | 工作量 |
| --- | --- | --- | --- | --- | --- |
| C01 | 聚落搬家/议事/分粮、筑巢评价挡雨与漏雨、结界堆细枝与挖洞分工、以及家油在室内筑巢等核心生活设定，目前缺少对应台词事件。 | 野生聚落议事分粮、选址筑巢、家油墙角筑窝时 | `colony_home_forage` | `wiki/setting/colony.md; wiki/setting/nest.md` | 大 |
| C02 | 【已知待办】油库里吃面粉成瘾后的戒断安抚或熬过两天戒断解除时，目前没有任何松一口气或安抚的台词反馈（已知 TODO，只列此一条）。 | 油库里吃面粉成瘾、以及熬过戒断期解除时 | `daily_mood_affection / daily_hunger_famine` | `LifeDoses.java:70,81-82` | 小 |
| C03 | 油库里遇到同伴掉水里在岸边追着喊救命、雨停晒干松一口气、以及炎热吐舌找树荫抱怨热等季节天气反应仍缺台词。 | 雨停转晴、天热乘凉、同伴落水时 | `daily_cold_weather` | `wiki/setting/season.md` | 中 |
| C06 | 赤油刚出生分娩、首次辅助排便、嗯嗯操学自己排便、以及新生儿第一声问候没人理的失落感等育儿设定节点缺少专属一问一答台词。 | 分娩接生、赤油首问候无人理、首次辅助排便/嗯嗯操时 | `family_birth_growth / daily_toilet_leak` | `wiki/setting/birth.md; wiki/setting/family.md; wiki/setting/toilet.md` | 中 |

## D 类：小问题 / 细枝末节（简表，9 项）

- **D01**（小｜`town_exam`｜`ExamSession.java:416`）：高阶徽章（银/金/钻）考过时与铜章同句，且代码枚举名仍叫 PLATINUM 与设定「钻石」不统一。
- **D02**（中｜`combat_hurt_flee / social_doll_play / water_boat_voyage`｜`Rescue.java:227; KeepsakeLife.java:588`）：带伤求饶、抢玩偶、留岸等双向互动中，旁观亲族或对方缺少一句简短对答（如「加油/谢谢/别怕」）。
- **D03**（大｜`daily_idle_greet / daily_meal / social_sumo`｜`docs/SPEECH_SCENES.md`）：部分亚种（水生/螺壳/被炉/灵胖/多毛/家油）在日常问候、进食、相扑中仍沿用基础种口吻。
- **D04**（中｜`family_alarm_protect / family_child_lost / family_sever_exile / colony_mold_exile`｜`ThreatReaction.java:573; DialogueStyle.java:17; MoldExile.java:894`）：孩子呼唤亲油的多处调用点（警报应答、走失寻亲、断亲、驱逐）未传入对方性别，台词不能自然喊「麻麻/拔拔」。
- **D05**（中｜`colony_home_forage / colony_hunt_bandit / rare_non_yukkuri / player_insolent_human`｜`art/dialogue/speech-tiers.json`）：幼体/宝宝在聚落惩戒、巢穴恐慌、嚣张讨骂、哀悼、无帽鄙夷、红眼异变等场景仍回退 young/adult 档。
- **D06**（小｜`town_shop`｜`ShopDates.java:65; ShopTrade.java:446`）：相亲告别时玩家的宠物沉默，且不区分是否已怀胎；卖给鬼威惨商店时宠物本身缺少恐惧差分。
- **D07**（小｜`daily_meal / daily_mood_affection / family_death_mourn / player_gentle_touch`｜`docs/DIALOGUE_STYLE.md`）：妖梦口癖「金寶」与「咪呦」在历史文档与部分低频事件里口径不一，需负责人拍板是否统一改译。
- **D08**（小｜`water_left_ashore`｜`LeaveBehind.java:273; WaitAnswer.java:16`）：水生魔理沙的留岸再次提醒对「沉稳」孩子缺少递进句，且对「最后警告」没有专属回应。
- **D09**（中｜`daily_idle_greet / daily_mood_affection / player_pet_requests`｜`GreetingReflex.java:47; WheelWaitMath.java:215; NestComfort.java:57,61`）：宽泛通用事件（`hello`/`heard`/`shy`/`nuzzle`/`puff`/`mood_good`/`mood_bad`/`request_sulk`）仍被多处无关场景共用，台词只能写得泛化。
