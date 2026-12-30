# 对白缺口清单

68 章对白接入后仍缺的内容，按玩家体感排序；各章触发与事件见[实装场景对白总表](SPEECH_SCENES.md)。条目由代理对照代码核过，动手前仍须先看真实调用链。

## A 类：此刻没有台词，或说错话/顺序反了（0 项）

本轮 A 类已全部清零。

## B 类：台词已经写了，但正常游玩几乎或永远听不到（1 项）

B03–B08 已在本轮修复并移除（`predator_screech` 俯冲威吓与低频静音 `idle`、改名压力随性格 2–3 次递进、玩偶偏好改按喜好与心情全种族开放、短途散步按心情与距离触发 `walk_enjoy`、清理唯一被遮蔽共享句 `sc_gentle_1` 并确认 `welcoming`/`insolent`/`careful` 已发射、补齐 33 个宠物/主人事件的 `owner_bro`/`owner_sis`/`owner_master` 变体）。

| 编号 | 玩家看到或漏掉什么 | 什么时候发生 | 章节 | 证据 | 工作量 |
| --- | --- | --- | --- | --- | --- |
| B01 | 对白事件在代码里均可到达（`check_dialogue_live.py --check` 全通）；`behaviour-1230/{partly,never}.tsv` 中自动实跑 0 次的场景多属需玩家/设施/环境触发（A 类）、极罕见、日志匹配器口径问题（D 类，如 `colony_hunt`/`colony_migrate`/`colony_ration`/`family_migrate`/`thunder_captain`），或行为层门槛（B/C 类，如 `afloat_family_gather`/`shore_capsized`/`predator_boat`/`worn_hat_boat`/`mold` 等），不属于台词缺口。 | 常规游玩与自动化跑图期间 | `pet_* / town_* / social_pile_thief / social_quarrel_makeup / colony_home_forage / water_boat_voyage` | `F:/yukkuri/.local/refactor/records/behaviour-1230/{partly,never}.tsv` | 大 |

## C 类：设定卡要求、但目前缺少的反应（3 项）

| 编号 | 玩家看到或漏掉什么 | 什么时候发生 | 章节 | 证据 | 工作量 |
| --- | --- | --- | --- | --- | --- |
| C01 | 聚落搬家/议事/分粮、筑巢评价挡雨与漏雨、结界堆细枝与挖洞分工、以及家油在室内筑巢等核心生活设定，目前缺少对应台词事件。 | 野生聚落议事分粮、选址筑巢、家油墙角筑窝时 | `colony_home_forage` | `wiki/setting/colony.md; wiki/setting/nest.md` | 大 |
| C03 | 油库里遇到同伴掉水里在岸边追着喊救命、雨停晒干松一口气、以及炎热吐舌找树荫抱怨热等季节天气反应仍缺台词。 | 雨停转晴、天热乘凉、同伴落水时 | `daily_cold_weather` | `wiki/setting/season.md` | 中 |
| C06 | 赤油刚出生分娩、首次辅助排便、嗯嗯操学自己排便、以及新生儿第一声问候没人理的失落感等育儿设定节点缺少专属一问一答台词。 | 分娩接生、赤油首问候无人理、首次辅助排便/嗯嗯操时 | `family_birth_growth / daily_toilet_leak` | `wiki/setting/birth.md; wiki/setting/family.md; wiki/setting/toilet.md` | 中 |

## D 类：小问题 / 细枝末节（简表，8 项）

- **D01**（小｜`town_exam`｜`ExamSession.java:416`）：高阶徽章（银/金/钻）考过时与铜章同句，且代码枚举名仍叫 PLATINUM 与设定「钻石」不统一。
- **D02**（中｜`combat_hurt_flee / social_doll_play / water_boat_voyage`｜`Rescue.java:227; KeepsakeLife.java:588`）：带伤求饶、抢玩偶、留岸等双向互动中，旁观亲族或对方缺少一句简短对答（如「加油/谢谢/别怕」）。
- **D03**（大｜`daily_idle_greet / daily_meal / social_sumo`｜`docs/SPEECH_SCENES.md`）：部分亚种（水生/螺壳/被炉/灵胖/多毛/家油）在日常问候、进食、相扑中仍沿用基础种口吻。
- **D04**（中｜`family_alarm_protect / family_child_lost / family_sever_exile / colony_mold_exile`｜`ThreatReaction.java:573; DialogueStyle.java:17; MoldExile.java:894`）：孩子呼唤亲油的多处调用点（警报应答、走失寻亲、断亲、驱逐）未传入对方性别，台词不能自然喊「麻麻/拔拔」。
- **D05**（中｜`colony_home_forage / colony_hunt_bandit / rare_non_yukkuri / player_insolent_human`｜`art/dialogue/speech-tiers.json`）：幼体/宝宝在聚落惩戒、巢穴恐慌、嚣张讨骂、哀悼、无帽鄙夷、红眼异变等场景仍回退 young/adult 档。
- **D06**（小｜`town_shop`｜`ShopDates.java:65; ShopTrade.java:446`）：相亲告别时玩家的宠物沉默，且不区分是否已怀胎；卖给鬼威惨商店时宠物本身缺少恐惧差分。
- **D08**（小｜`water_left_ashore`｜`LeaveBehind.java:273; WaitAnswer.java:16`）：水生魔理沙的留岸再次提醒对「沉稳」孩子缺少递进句，且对「最后警告」没有专属回应。
- **D09**（中｜`daily_idle_greet / daily_mood_affection / player_pet_requests`｜`GreetingReflex.java:47; WheelWaitMath.java:215; NestComfort.java:57,61`）：宽泛通用事件（`hello`/`heard`/`shy`/`nuzzle`/`puff`/`mood_good`/`mood_bad`/`request_sulk`）仍被多处无关场景共用，台词只能写得泛化。
