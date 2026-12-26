# 待办

只放未完成项，完成即删。状态只用[约定](roles/lead.md#待办维护)六种；规则在所属专题，这里登记现象、运行版本与完成标准。维护规则见[总负责人](roles/lead.md#待办维护)。

## 计划与优先级

12-05：「先把非加工所和非宠物互动的修了」。12-04：「我没提到的场景通过。本次提到的问题和之前提到的问题合并都要处理。如果冲突，以最新的feedback为准」。12-13 起先修共同源头（嘴型部件、选脸、争抢噗咕），再铺换模，最后补上轮剩余 P1。 12-16 第一模块（演出管线＋表情与演出）完成：争抢噗咕比拼、水上躲雨通过。

| 优先级 | 分类 | 条目 |
| --- | --- | --- |
| P0 | 嘴型连贯（E13） | 「嘴型连贯」条目 |
| 当前模块 | 宠物互动 | F16/F18、G10/G11；12-05：「宠物油库里相关互动需要完善」 |
| 等待验收 | 情绪管理 | 「情绪管理」条目（等用户试玩卡 `pt-birth-family-ring`） |
| P2 | 加工所 | 加工所重做 |
| 暂缓 | 宠物家规与唱歌 | TN-48 `rule_song_sneak` |

## 玩法待办

### 水生魔理沙

- 抱幼返船（PD-29 `hat_load_warning`、取舍 `hat_crowd`）：已接入待试玩。完成标准：带幼登船完成、无非冷淡溺水、船边呼唤与划船表情自然。修法（wp-hat-load-warning-fix）：`AquaticLife.overloadCapsized` 补计 `LoadSense.nearMiss(parent)` 令低智亲油翻船后收窄读数误差不再连翻不上岸；`Rescue.bankStand` 复用 `BankStand.alongFace`/`nearest` 沿岸面滑移对齐落水幼体消除约 8cm 岸边救援差距。11-28 [54c7e3aac](https://github.com/Longshou/MCyukkuri/commit/54c7e3aac)（CI 46063269427）：「PD29 我提过的油库里靠近导致亲油帽子边缘形变 纹理出错问题存在  卡在召唤；戴了帽子卡在boat call 问题多多 之前说的好像也没修复」，11-28 待看：「boat_thrown 这个我怎么没见触发过 而且错误地把魔理沙非辫子的一边也视作辫子了」。
  - `hat_load_warning`：已接入待试玩（PD-29 无 12-11 失败；wp-hat-load-warning-fix 已补翻船学习与沿岸救援滑移）。

- 抱幼返船场景（`afloat_family`、`afloat_family_gather`、`carry_home`）：已接入待试玩。bf63d3dc63 将前两场幼体改为壳形态，`carry_home` 亲油改为标准体型并接受幼体自行跳下帽檐。主线 c46a10bc76 三场冒烟各通过 1/1，已删 `smoke_known.json` #41–#43。`carry_home` 的附加检查仍报进展、跳跃和收尾问题，两只魔理沙幼体的返巢路径证据不完整，试玩时核对落点。`carry_home` 自 P0（dcb33d77e8）起 0/3：修法：`ParentCarry.purposeFor` 对正在为其搜寻的幼体不再因走近被算作“陪伴”而取消取回，`FamilySearchPolicy.assess` 让最后在自家（巢）内见到的幼体保持“已知在家”，不因保留期或空看旧位而转为失踪（本包最后一次提交）→ 取回已能抬起并放回巢；仍 0/3；`Release` 帽檐跳转失败回落放下时，跳转阶段的进度度量压低了最佳值导致放下被 80 刻看门狗误终止（改为高于放下各阶段）；末次所见点在巢沿、她的身体站不下时，`tickLandChildSearch` 改走到其旁的站位再看（原为 `supported(destination)` 失败而 `no_complete_surface_route`）→ 最近一次 carry_home 2/3、1/3、0/2 波动，余下为幼体在巢内外反复进出造成 `nest_not_inside` 及亲体在巢后侧看不见巢内幼体而搜寻失败（见本包报告 Session 2），待修。第三次：`CompanionMemory.sample` 与 `FamilySeparation.near` 让同巢（家）内数格内的家人视同听见/感到（9ff70a92de 及前一提交）→ 亲体“末次所见点到达后搜寻失败”由基线 6 次中 3 次降到约 6 次中 0–1 次；`carry_home` 仍 2–4/6（基线同为 2/6），余下为幼体在巢内（座位无路 `no_complete_surface_route solid=1` 后绕行 600 刻）`nest_not_inside`/踏垫超 4 次，及魔理沙幼体先于亲体自行回巢致无帽檐跳转。第四次：站在巢内地面但被侧壁挤成 PARTIAL 的幼体不再先绕出门口，直接走向座位（`NestDoorway.over`，且不记为越沿），末次所见点须可路由否则改站其旁，同巢 3 格内视同听见（含 `KinAbsence` 的 `near`）→ 最近两批 carry_home 6/6 与 5/6；余下偶发为门口两幼体互相卡住 600 刻。

- 断亲演出（`hat_sever_cold`、`hat_sever_freeze`、`hat_sever_sulk`、`hat_left_ashore_sever`、`kid_sails_family`、`kid_sails_independent`）：已接入待试玩。11-29 [53a546f55](https://github.com/Longshou/MCyukkuri/commit/53a546f55)（CI 46258528973）：「自己的姐妹走时 没有被舍弃的孩子的台词有“家油” 应该根据亲缘关系是姐姐/妹妹 如果口齿不清也要调整点口音」「送别完后亲油和没被舍弃的孩子反复重复叼着走/亲油上船呼唤孩子，孩子到帽檐上又回岸上，亲油也回去」「亲油呼唤出航违反了解耦原则，亲油自己肯定不知道是否有孩子能够响应的，这个处理有“先知”嫌疑。在会数数的范围内发现孩子少了有演出，决定等待或者放弃，类似的逻辑都要考虑好」「被赶走的孩子不应该在无人的时候噗咕 噗咕不会作为生闷气的手段 在油库里世界中是用来表达强烈不满的或者威吓的」「部分油库里噗咕的时候也会甩动辫子，这个要实装」「如果刚刚经历了翻船，那后面一段时间表情应该比较难过，或者惊悸」「表情组合需要有适合情绪评估，不准无端发生极端表情跳跃，比如上一秒哭泣下一秒开心……丧亲之后进食，吃到好吃的应该是比较平淡或者比较开心（自制等数值相关），不应该欣喜若狂（没心没肺的油库里可以有，数值判断，食物太好吃也可以发生），中间有个过度」。11-28 [54c7e3aac](https://github.com/Longshou/MCyukkuri/commit/54c7e3aac)（CI 46063269427）：「PD32 31和32本身演出没问题；指出需要补充的，兄弟/姐妹的反应也要补好，我观察到偶尔直接露出笑脸。根据自身数值有适当的台词和演出」「PD33 这几个演出里 可以多表现孩子的震惊 比如 诶...真的吗？ 这种类似表现 还可以补诸如 xxx（自己名字）什么都没做错，为什么要这样对可爱的xxx 这种 根据自身数值组织对话。以后这种台词演出设计让gemini做」「PD34 流泪和哼气不应该前后衔接。这里孩子感情淡薄 不应该中途出现流泪 而且台词演出太短了 就一个哼表现不了」「PD31 孩子一直roam符合预期吗？你是不是写死的逻辑代码 应该走正常流浪油标准吧」「之前做了挺多水生种因为超载断亲的演出，但是这个触发条件比较苛刻。有没有合理的改法？」「之前还有考虑过子油出航的问题，初航后默认可以自主生活了，好像也会和设定矛盾？」「PD31 之前做过动作夸张化的 一个抖动一直持续 我不喜欢 把这个过于夸张的抖动移除替换可以不 简直像抽搐」「PD32 伤口多了 还是尸体多了之后帧数下降了 不过这个演出本身没问题」「尸体同一死因直接切换成一个固定的，不再渲染实际伤口」「孩子没上船 排查原因 对于无法自由行动的孩子来说 不应该如此干脆的放弃 后续行为应该按正常逻辑来 不管是上岸寻找 用嘴叼还是其他行为。我看 pd07 是对的。这里依恋或者其他数值低的是不是改成找子油并训斥比较好，而不是直接放弃？ 另外这里应该也应用上表情的修改 即不要在非伤心情绪用哭脸」。 <!-- long-ok: 断亲链 17 条用户原话 -->
  - `hat_sever_cold`：已接入待试玩（12-11 未失败）。
  - `hat_sever_dim`：已接入待试玩（12-11 未失败）。
  - `hat_sever_freeze`：已接入待试玩（12-11 未失败）。
  - `hat_sever_sulk`：已接入待试玩（12-11 未失败）。
  - `hat_left_ashore_sever`：已接入待试玩（12-11 未失败）。
  - `kid_sails_family`：已接入待试玩（12-11 未失败）。
  - `kid_sails_independent`：已接入待试玩（PD-45 12-07、12-24 不通过：「没离巢的放下帽子后没有跟随亲油 说到底不应该是初航后才能独自行船吗 应该上亲油帽子吧」。修法 wp-lost-rules-1224：场景里没离巢的子油改为尚未初航、坐亲帽；并行的子油不再因没看着亲油而丢下她返岸）。

- 摇臀舞（`rump_dance_shy`、`rump_dance_loose`、`rule_dance_sneak`、`boat_toilet`）：已接入待试玩。修法（da6c2e9ce）：`RumpDance.Facts.gloomy`，情绪低谷时 脸闸 `FaceRules` 会把舞脸压成抿嘴则不起舞、新低谷即停 → 帽船 91/91、陆地 262/262 刻 `happy`。修法（00162685f）：`boat_toilet` 改陆上排便同款发力脸 `puff`、`boat_paddle` 改 `neutral` → 冒烟 1/1。11-30：「增加一种动作，摇臀舞 全种族通用」「自制低的油库里会在摇臀舞时拉大便。家谱里这个是可以禁止的」；12-01：「甩臀舞导致头饰卡进臀部中」「如果动作相似可以考虑合并」。

### 捕食种

- 树冠住处与初飞（PT-02／PT-05 `pred_birth`、`pred_family_night`、`pred_spawn_nest`、`pred_build_nest`）：复测失败（`pred_fledging` 12-16、`pred_fall_tend` 12-17 录像通过）。12-08 美术遗留：「主角这个种族的刘海和身体好像不搭，主要是刘海边缘像是没有贴合身体好像」。修法（wp-pred-nest-care，e26685159）：飞不回巢的幼体安抚平复后由亲油经共享 `Grab`/`ParentCarry.HOLDS` 叼回枝巢，`CanopySite` 留出帽檐高度 → `pred_fall_tend` 录像通过。修法（wp-pred-nest-deliver）：`CanopySite` 与 `NestDoorway.openPerimeter2x2`/`LifeHome.entrance` 统一 2×2 枝巢选址与入口，`PredatorLife` 带回猎物放下/贴尸取材/拒绝回落与 `CanopyMeeting`/`CareApproach`/`FamilyFeedingContact` 育雏喂食站位改按 2×2 巢台几何计算，补齐林地场地与 `pred_build_nest` 双格树棚与体力节奏 → `pred_spawn_nest` 3/3、`pred_build_nest` 3/3、`pred_nest_feeding` 3/3、`pred_birth`/`pred_family_night`/`pred_fall_tend` 全通过。

- 栖枝选址不算帽子净空（`pred_family_night`、`pred_build_nest`）：已接入待试玩。12-16 审查发现：选址 `CanopySite.java:52–53` 只按身体高度找空间，最终占用 `BedContainer.java:98` 连帽子一起算，树冠低一格盖满巢台时，捕食种选中的栖枝会被拒（`no_supported_body_space`）。场景已留出净空，自然世界仍可能发生；修法应让选址与占用用同一高度。修法（wp-pred-nest-care，521b2c2944）：`CanopySite.inspect` 与 `clearBody` 改用与 `BedContainer` 同源的 `HeadTop.height(body)`（经 `CanopySite.headroomBox`），选址、初生清叶与净空检查均计入帽子高度。

- 戏弄猎物（WT-19 `pred_play_contrast`、WT-20 `pred_tease_moves`、`pred_tease_nip`）：部分接入（`pred_tease_swat`、`pred_tease_drop`、`pred_tease_pin` 已通过；余三场待试玩）。12-07：「WT19演示里两只的行为没区别啊 没看到玩弄」「WT20 首先表现上来说没有看到像描述一样的演出……每个动作和反应单独设一个场景吧」。

### 社会与争抢

- 争抢分级（FM-30 `bed_contest_even`、PK-24 `toy_contest`、PK-20 `doll_snatch`）：已接入待试玩。12-16 `food_contest`、`doll_contest` 录像通过（同一套噗咕顺序），其余三场随之待试玩。修法（wp-contest-r5）：噗咕比拼合成一条顺序（窝、食物、游具、布偶、劫粮共用）：每只先转向、再面朝对方只退一步拉开间距，到位即站定（修 `Motor.step` 保持朝向时移动控制仍把身体转向后退点、到位后余速来回挪）；双方同档同时鼓起→赢家在同一口气上鼓大→败方按意愿撑 1～2 秒后露怯（泄腮、`braced_glare` 冒汗、后挪半步）→受惊一弹、缩起让步；共享姿势过渡补上整体缩放与同片段换大小的渐变（`ClipBlend`、`PoseBridge`），噗咕片段慢放、不再逐轮重启；删去不安累积、回嘴、喘气让步与精力崩溃分支。
- 相扑推搡（FM-30 `bed_contest_even`、SC-09 `marisa_sumo`、SC-10 `sumo_edge`）：第二版已做，待用户看 `shove-r2`。用户 12-26 看第一版：「头顶着穿模了 而且这个踉跄太夸张了，应该最后决出胜负的一下幅度最大」「不该左右晃」「仰起的保持状态不能太久」「结算太急了……完成动作后再加喘气等缓和态吧」「灵梦这个辫子的果冻效果太夸张了」。现在脸颊贴脸颊、按真实轮廓顶住，头两下只小小一晃，最后一下才推远，站稳并喘过气才有胜负表情。规则见[顶推与踉跄](features/care-and-life.md#顶推与踉跄)；缺一张不带泪的喘气脸（现用 `confused`），使劲、傻眼、输得服气几张等 `wp-faces-1226` 选定再换。

- 街道等待与牵绳（TN-08 `lead_walk`、TN-71 `street_dead_end`）：已接入待试玩（待配音；`street_dead_end` 已于 12-11 通过）。11-29 `53a546f55`：「栓绳攻击胆大灵梦 为什么也是原地发抖不逃跑」「“没有退路”判定是油库里自己去判定的，不是预知后才决定自己动作。油库里的智商使得它们被拴住也尝试逃跑的操作很合理」；11-28 `54c7e3aac`：「TN74 台词不对 对方是挡道的  另外抱怨说了不能只是一句哼」「TN08 演出和台词依然不足。 gemini调整演出和台词」。12-08：「胆大又不稳重的流浪灵梦为什么是霸凌表情。并且表情切换突兀。那个霸凌脸规定以后只给灵胖用。这个动作我记得用在了霸凌无头饰个体和这里，要换掉。情绪表现也要修复」。修法（daca6d16a、2bf401f33）：按起因降档、呼唤打断歌舞；`StruckResponse` 先逃被拽住记 400 tick，胆大恐惧 57 起硬撑（f210e9479）。

- 佩章者聚集（TN-69 `badge_plaza_stray`）：已接入待试玩。缺口：坐着喝止无修后冒烟、院主外出 1/4 未启动、P5 回嘴与字卡未出现。修法（e5eb37725）：TN-69 重排、`scoldFromPlaza`/`pet_help` 接通 → 12-05 main 2/2。`wp-red-regress-1223`：闲逛途中看上广场、游具、街心或同伴会真的转去（原先闲逛一停，新去处也跟着作废）。

### 商店与宠物

- 相亲改由中介简化处理：已接入待试玩（`date`，wp-shop-date）：付费后一个游戏日中介刷出归店的约会油，自然求偶，约会期满收篮离场；12-20 用户定：约会油从不受孕，「总由自家宠物怀」；旧的店方种油、预检退费、篮子瞬移已删（规则见 [宠物与宠物店](features/pets-and-shop.md)）。12-19：「宠物约会这里不做具体流程 只要付了绿宝石 游戏日过了一天 中介就会刷新一只用于约会的宠物油库里 主人归属中介 完成约会后由中介收入篮中消失 就算结束了 这种演出背后的处理从简，不要做没必要的工作」。完成标准：付费后次日中介刷出约会油（归属中介），约会完成后被中介收篮离场（旧 `shop/ShopDate.java` 已删，现为 `shop/ShopDates.java`）。

- 饮水后去食盆途中会车（SP-13 `shop_kin_room`）：已接入待试玩。种子 `2569652315908740333`，场景第 805–955 刻让路者已停下，先行者仍原地踏步，直到 `keeper_stalled` 才重新前进。修法（wp-sp13-yield-pass）：`YukkuriGroundNavigation.planned`／`aim` 经 `YieldRule.exemptFromDetour` 仅在让路者仍在清让（`Encounter` 尚未停稳在让路点）时将其排除出绕行障碍，停稳后恢复按静止同伴绕行，同时保留让路期间的等待。


- 宠物交互整体（F16／F17／F18、G10/G11）：复测失败（F18 12-03 整体不通过）。12-05 `1c0a6f8d7`：「宠物油库里相关互动需要完善 其他目前在游戏里待办的都没问题」；12-04 `7f00c253d`：「互动还是不够，宠物油库里列todo 需要有大量互动 还有多样化的语音台词」「宠物交互类，下次写清楚一个个动作顺序……这次先全部判定不通过，整体设计上还需要调整。因为这种交互主要是堆量，一个个试不太现实，后面可以自动录像演示。实际演示你给我一个标准场景我自由发挥就行」。F16 抱起／轻放／抓后松手／弃养已按关系与数值接入反应与配音（`OwnerHandReaction`、`pet_owner_hand`）；已补湿布擦洗递进链路（`wp-pet-wetcloth`、`WashProgression`、`pet_wetcloth`：怕凉缩头躲闪→眯眼放松→清爽欢呼晃饰，按胆量/恐惧/依恋/爱美区间分流）、新领养适应阶梯（`wp-pet-newcomer`、`NewcomerSettling`、`pet_newcomer`：由亲密/畏惧/胆量/依恋/友善主线数值实时推算强笑→探看→含泪微笑→安心，无平行计数，粗暴对待自然回退）、如厕失误/挑食余波链路（`wp-pet-aftermath`、`PetAftermath`、`pet_aftermath`：失误/挑食共用 `EmotionCourse.petAftermath` 退避余波，低自制浑不在意短退，挨训泪嚼普通粮，湿布清理或轻抚安抚后回来贴腿）、手持甜食逗喂链路（`wp-pet-tease-feed`、`PetSweetTease`、`pet_tease_feed`：按等待技能/自制/服从区间分出流口水等待与急切蹦跳扑空，扑空后走共享 `TEASE_MISS` 余波，真喂甜食含泪咀嚼并在咽下后慢慢转微笑）与连摸顺毛/傍晚抱睡链路（`wp-pet-evening-sleep`、`PetBedtime`、`pet_evening_sleep`：连续顺毛升温融化并温顺抱起，傍晚/困倦喊回窝去打哈欠交接真实入睡，醒后余波大幅消散）；验收涵盖「2026-11-29 试玩反馈」注明「随 F18」各条与禁唱、没收徽章，按自动录像＋标准场景验收。

- 按住交互键等待（G10 HS-11 `pet_answers`）：已接入待试玩（12-13 录像通过；亲手试玩卡 `hs11-pet-answers` 待测）。12-04：「宠物油库里在被按住交互键时应该看着玩家等待与玩家的交互。这是基本礼貌，铜章应该具备。等久了会有疑问，根据数值 亲密度决定是否擅自离开。不是自己的宠物油也会等待。」；12-06：「偶尔不停，且走开的表现也不完整。如果是正常结束需要有更明显的结束行为让玩家感知到」；12-08：「主角切换是不是不对。后面根据台词推测灵梦是主角，但是镜头跟着魔理沙。魔理沙撅着嘴唱歌，情绪表达不对，如果担心主人应该是担心神色，如果是不高兴那不应该唱歌。被叫住应该打断当前行为」。11-29 点轮盘回应一拍「听见了」。修法（daca6d16a、2bf401f33）：呼唤打断歌舞、旁观错开注意。

- 管教余波（G11 `discipline_course`）：已接入待试玩（用户通过「现在可以了，通过」；本包补齐取饰顺延升级且保阶段、全餐路慢嚼含泪与挨打回窝等落稳／近门寻路与阻塞诊断）。

- 亲子相依（MD-35 `kin_comfort`）：已接入待试玩（`wp-pet-kin-1222`：小油贴到亲油身侧同放一段 10 秒的 `kin_hug_*`／`kin_nestle_*`，亲油用侧发、辫子、颊发或翅膀绕过小油把它拢在脸边，没有这类部位的一侧用脸和身体倚住；两侧都站不下才回到正面舔脸；训斥即时 `noticeNow()` 且被抱走时不重置犹豫计时；犹豫完看不见亲油时到最后看见处找，找不到含泪放弃）。修法（26dd5d212、72577d713）：幼体目击贴脸安慰并补 `kin_comfort_*`。

- 迎接、吃醋与道歉（MD-32 `return_jealousy`）：已接入待试玩（`wp-pet-kin-1222` 修：争宠惹事者在饲主发落前不再立刻自行和好、道歉脸改 `side_teary` 不再 `smug`、修正验证器 `reconcile answered` 方向）。修法（72577d713）：补 `owner_welcome_*`/`jealous_*`/`quarrel_apology*`。

- 当着亲油抓孩子（MD-33 `grip_kin`、MD-34 `grip_kin_wild`）：已接入待试玩（`wp-pet-kin-1222`：24 种形态的头饰都有摘下／戴回动作，`WornHatGeometry.applyMotion`；蝴蝶结先松开再抽出头发，完全离开头顶后到主人手里）。12-01：亲见摘饰仍认得，「不是亲眼看见的不认得」；修法（33188b2df、72577d713）：补求情/冲撞/重逢与台词。

- 三问施压（HS-12／HS-13 `pet_ladder`、`pet_ladder_innocent`）：已接入待试玩（wp-pet-rules-1222 复测并拆出 `question_deny_puff`、修正 `question_deny` 不噗咕，待用户自由试玩院验收）。修法（4f444f531、a2bbc9179）：经 `MindLife.unease` 压低抗压并补 `ask_stammer`/`ask_deflect`。

- 宠物轮盘（TN-95～98）：复测失败（随 F18）。12-01：「油库里交互菜单UI不美观；且使用起来很奇怪，判定应该是持续按住某键打开轮盘，松开某键时关闭，鼠标指针当时所处的地方 即执行那个动作 不需要点击」。待手测松手与放倒滚动时窗；已完成抓握取饰分段演出与物品守恒、档案窗统一轮盘样式（观察／谱系／家规双列并补齐同步按钮文案）与轮盘输入竞态修复。修法（17ac134f4）：按住 R 半透明轮盘、删潜行右键、空手摸 5 格、合并开关。

- 训斥吵醒睡着宠物（TN-99）：复测失败（随 F18）。已补醒后迷糊放慢（`CommandMath.wakeGroggy`，胆大／浅睡者直接清醒，疲劳深睡／胆小／幼体清神后才落下训斥）。修法（2e7f77846）：经感知听 `Cue.OWNER_SCOLD` 按数值醒来挨训。

- 睡梦惊扰、受击迷糊与重新入睡（FM34 `nest_overflow`）：已接入待试玩（`wp-sleep-wake-1226`：统一唤醒入口 `wakeUnified`＋`life/SleepWakeMath`；靠近按深度／胆量／习惯化／戒备分继续睡／轻颤／半醒／惊跳；挨第一下先迷糊张望踉跄 `StruckStance.DAZED` 再转常规反应，重击或第二下缩短迷糊；`Cue.BLOW` 改响亮且 `ThreatReaction.heard` 叫醒睡着亲友；`HomeTerritoryGoal` 对人类走 `Senses.sees` 且不再抢断睡者或迷糊者；`NeedDesire.rest` 权衡激动度与已知危险，不再因 `rest_time` 立刻睡回；二轮补齐审计 A-7/8/9/10/23（雷声按深度距离惊醒、雷暴抑制入睡、安眠喷雾到期 `drug_ended`、统一 `inSleepTask()` 覆盖伸懒腰醒段、落水／抱出帽／长椅遇人不再说早安计 `rested`）并收口 `Sneeze` 重复睡眠判断；`StruckResponse.startFlight` 已接入 `ParentCarry.startFlight`，`wp-seams-a-1226` 补齐近身挨打时若嘴／辫够得着幼体先带上再逃，只跳过远处的寻抱）。

- 隔空喊话（TN-91～94）：复测失败（随 F18）。修法：`PetCommands`/`PetCommandGoal` 16 格与全院盘经感知执行（需手测）。

- 家规盘问（TN-85 `rule_question_lie`、TN-83 `rule_ask_innocent`、HS-18 `rule_behind_sneak`）：已接入待试玩（wp-pet-rules-1222：非捕食种低素质才噗咕 `question_deny_puff`、全规则支持天真自辩 `rule_boast*`、`HEARD_MUTTER` 仅在说出后记录、潜行绕后不被察觉，待试玩验收）。修法（c39f5953e、057b1260b）：`Conscience`/`Interrogation` 按感知与证据分认错/嘴硬/撒谎。

- 对饲主专属害怕（`discipline_course`、`pet_sandbox_yard`）：已接入待试玩（wp-pet-discipline-1222）。11-29：「对于饲主的害怕相关反应似乎没有经过优化，有时候就像陌生人一样……宠物油作为相对独立的存在，有很多地方都要特别设计」。修法（f210e9479）：`SocialDisposition` 共读主人恐惧依恋，抱/打不触发领地；本包补全 `OwnerFear` 连续关系（亲昵／矛盾想近不敢近／疏离／崩坏），并将迎接、轻抚、抱起、退避、牵绳、教学、目击工具、护崽统一接到 `OwnerFear` 畏惧度，补 `owner_welcome_torn`／`gentle_owner_torn`／`gentle_owner_flinch` 台词配音。

- 12-01 新演出台词（`pet_sandbox_yard`、`discipline_course`）：已接入待试玩（wp-pet-voices-1222、wp-pet-lines2-1223）。12-04：「需要有大量互动 还有多样化的语音台词」。修法：宠物日常、照料、家规、盘问、护短、迎接、怕主、讨食（`beg_*`）、私奔（`elope_*`）、徽章广场（`badge_plaza_*`）、向路人讨食（`human_food_*`）与小便尿急（`need_toilet_urine`）均已按种族、年龄、性格各写台词并全部配音。

- 共用目击与感知（HS-04 `pet_water`、HS-07 `pet_water_away`、HS-08 `pet_food_walled`、HS-09 `pet_food_empty`）：已接入待试玩（11-24 [8b5466941](https://github.com/Longshou/MCyukkuri/commit/8b5466941)）。11-24：「这个目击才有相应反应的设定，能不能写一个共用的逻辑，避免到处写特判代码。」（听见等同看见）。修法（042a1c58c）：`Senses.witnesses(..., initiator)`、`Senses.sees` 人类观察者、删护崽/窝被袭/哀伤/偷窃私有视线。

- 家规与言行（TN-72 `rule_eat_caught`、TN-73 `rule_eat_struck`、TN-78 `rule_breed_allowed`、TN-80 `rule_change_other`）：已接入待试玩（`arc_confess` 12-16 录像通过；wp-pet-rules-1222 合并统一说话等待器、取消 `CLOSE_SQ` 背后盲区直抓改为共享视野＋未潜行脚步、拆出 `protect_shield`/`protect_threat`/`question_deny_puff` 并全规则支持天真自辩、去除 `rule_sulk` 鼓腮与 `puff_open`、栅栏门不挡声，待试玩验收；第 5 步全种族逐句重写另包）。12-08：「旁观反应失真。不应该有哭脸反应啊。不管是嫉妒还是道喜还是也想要被允许，咋会哭脸，情绪理解不到位」「旁观者情绪也不太对。过于夸张或者不合适」「完全和表现内容不符。」「宠物需要素质比较低劣才会对主人噗咕，噗咕不是表达生气的惯用动作，是油库里世界观里程度很高的威胁。并且这些宠物反应需要根据数值 种族等做出差异化表现」「噗咕不是素质低劣专用，是威胁行为，只是嚣张者更惯常使用，对饲主使用的多是素质非常低劣之辈。」「动作里面用了“雷暴缩身”这种描述。如果这个动作并非某些场景特有 就不要用这种指代性过强的名字，能通用就通用。」。11-28：「TN78 79 家规对每只独立生效才对。 gemini调整演出和台词| 不仅是家规更改的反应 还是遵守的话术和演出也得改 现在像人在说遵命一样 很奇怪」「家规：顶嘴分支需要调整，这个前提有问题。如果是称呼人类为粪人类/奴隶的水平，根本不会听家规 如果能正常交流 还算是普通宠物油 那就不会顶嘴。台词大概肯恩是这样的：为什么捏，小贝比酱很能油库里捏，饲主先生要油库气地理解哟/ 饲主先森！小贝比酱很能油库里哟，饲主先生也很油库里吧？  这种类似的表述（没认识到自己错误 或者觉得饲主有错）」。
  - `rule_eat_caught`：已接入待试玩（wp-pet-rules-1222 修正食盆视线与预期）。
  - `rule_eat_struck`：已接入待试玩（wp-pet-rules-1222 修正食盆视线与预期）。
  - `rule_breed_allowed`：已接入待试玩（wp-pet-rules-1222 修复旁观说话等待器）。
  - `rule_change_other`：已接入待试玩（wp-pet-rules-1222 修复旁观说话等待器）。

### 生态与生活

- 含食存粮（P2a，PD-04 `cargo`）：已接入待试玩。嘴里食物存腮（`mouth_full`）说话改闷声，遇险/挨打/悲痛/警告前先吐出；出航咬住前张嘴、咬住后含满脸。12-08：「动作是对的表情是错的」「含得满发出含糊不清的语气词」「船上含食要记得低头有动作」。修法（4f1d62539）：咬住前张嘴、咬住后换 `mouth_full`。只有含满（两份起）才闷声，叼一份食物或物品照常说话；遇险先把嘴里的东西放到干地再喊（M5）。12-24：「给两只油库里都说不需要 这个台词太僵硬 而且人类给的应该根据实际情况有不同台词」。修法（`wp-acting-1224`）：不接食物的回答归 `FoodAnswer`，按嘴里有东西、饱、戒备、骄傲、让给孩子等分开台词与动作 → 待验收。

- 有人靠近、挨打与亲属出头（FM-37 `kin_stand`、PD-50 `kin_stand_afloat`，另看 `pile_guard`、`birth_family_ring`）：已接入待试玩。原来怕人、还手、求饶和家人的反应各说各话：好好的突然喊「人类好可怕」，人还站在面前就问「走掉了吧」，还手时满脸惊恐，重伤也从不求饶，伴侣挨打全家只会跑且不回来。修法（`wp-human-event-1226`）：[有人靠近是一件事](features/identity.md#person-near)、感受跟着选定的反应走、[亲属替挨打的出头](features/behavior-and-mind.md#kin-stand)并在人走后回来。完成标准：走近、停住、走开、动手时各只反应不同且前后连贯；还手的是怒脸，伤重时有的求饶有的撑到底；家人有的出头有的逃，逃走的在人离开后回来照顾。遗留：新台词（`kin_stand`、`kin_beg`、`kin_beside`）暂无语音，待台词包。

- 粮堆归属与护堆（P3，MD-38 `pile_guard`）：已接入待试玩。窝内偷粮由 `PileTheft` 按目击驱赶或含泪发抖；野外粮堆走 `HomeTerritoryGoal`；看守按数值驱赶或让步再逃。12-08：「先分食 不饿就新建粮堆。粮堆可以拆分。粮堆有基本的归属，油库里会守护自己的粮堆，跟守卫自己的领地一样，走通用逻辑」。修法（a67538f85）：`HomeTerritoryGoal` 补粮堆冒犯 → 通过。12-24：「相关台词 反应顺畅度都有很大提升空间」「胆小的一靠近就躲开 感觉缺少适合场景的反应和台词」。修法（`wp-acting-1224`）：窝外粮堆改由 `PileStand` 一段段演（一愣、转身、喝止或求情、逼近或后让、数落或难过、回去看粮），人与同类台词分开 → 待验收。

- 叫醒（`yield_wake_gentle`、`yield_wake_rough`、`yield_lock_lane`）：已接入待试玩（`yield_wake_gentle`／`yield_wake_rough` 由 9b6eac6f3 接入；`yield_wake_rough` 12-11 通过，温柔档待看）。12-08：「生气甩发后，低落表情仅维持一瞬，不合理。这里增加一个可选的叫醒动作吧，根据数值温柔或者粗暴」「被叫醒也有衔接演出」。

- 情绪管理（CL-06，FM-32 `birth_family_ring`、FM-33 `birth_family_ring_near`）：已接入待试玩（数值通过；用户在游戏里看 `birth_family_ring`，场景长不录像；12-17 `cross_showcase`、`meal_mood_showcase` 通过）。12-17 `demo-birth_family_ring`：「本身场景没问题 就是这个表情我觉得可以细化 加入期待 焦急等待 担心等情绪 你让 neon 做下」；同日：「可以 swarm neon 做更多表情？ 丰富下组件库可选项 再让 gemini 自己审查归入 在这之前可以先放待我查看让我判断下 每个表情给我看的时候给个预期场景」。修法（wp-face-filing）：十张通过的脸入库，分娩围圈里等宝宝时亲属按自己的数值与亲疏显出期待闪亮眼 `sparkle`、焦急等待 `anxious_wait` 或担心 `concerned`，新生儿落地后好奇的打量 `curious`；`lead_relief` 用松一口气 `relieved`、`wait_impatient` 用等得不耐烦 `impatient`、探险队长归来按个体用自豪地笑 `proud_beam`、稳重成体吃饱用淡淡的满足 `quiet_content`、家人目送用担心／不舍地微笑 `fond_look`、拒绝照料用不乐意 `annoyed`、被骂醒用起床气 `grumpy_wake`。修法（wp-emotion-meal，3a81f5d822）：每个个体存好受与激动程度（`MindMood`），演出开始前按上一张脸与心情选导出的引入变体，低落时吃到好吃的按心情降级为小笑或含泪小笑 → 两段放映通过。12-24：「怀孕油库里的模型太丑」；12-25：「跟个胖子似的 没有可爱的感觉」，选定「丙 抱着肚子」。修法（`wp-pregnant-game-1225`）：孕体换成手工造型，辫子与鬓发护着肚子，分娩时孩子贴地滑出、肚子随呼气慢慢收 → 孕体 12-25 通过，分娩两处修改待看。

- 产道在肚脐（FM-01 `birth_land_caught`、FM-32 `birth_family_ring`）：已接入待试玩。12-26：「我发现怀孕的油库里，皮肤前面、嘴巴下方有一块像素点。我觉得产道放到那里就行了，不需要放到很下面，反而比较难演绎场景」。完成标准：孩子从肚脐处向前向下出来，不遮嘴、不向上飞，落进帽里或垫上；肚子上只有一个印。

- 走散寻亲（绕墙重逢 `family_search`、隔玻璃 `family_search_glass`）：已接入待试玩。12-16 录像 `demo-family_search`：「根本没有与玻璃的交互。除此之外 这个咬草后嘴里的模型是什么 怎么看起来这么奇怪」；`family_search_pane` 12-16 通过。亲油按自己的目击与记忆决定寻找（有目击宽限，幼体在别家照看下不算走失）。修法（`wp-art-tail-1223`）：玻璃一段拆成独立场景，子油每次应答后把脸贴上玻璃，亲油看见就从自己这边贴上来，平时含泪蹲望（`GlassVigil`、`ChildCall`）；咬下的草、叶、麦改成夹在两唇之间的几根（`mouthfuls.py`）→ 三场冒烟通过，待看 `art-tail-glass`、`art-tail-mouth-grass`。12-24 `demo-family_search_glass`：「贴玻璃这个动作的情绪也不固定笑脸吧 这个动作可以用><这种眼？ 再换个悲伤适用的嘴」。修法（`wp-press-nuzzle-1224`）：脸压住玻璃的一拍按心情取脸，想亲人和想吃够不着的用 >< 眼，高兴仍是原来的笑 → `press-glass-faces` 两张脸通过，待试玩。12-24（`family_search`）：「这个寻找的过程没有台词吗？而且表情有点僵硬 也没有一些焦急的变化」「碰到了之后也没有演出和台词 就是孩子还发了让路的语音」。修法（`wp-acting-1224`）：呼唤与表情按 `SearchWorry` 三段加急，望见后互相跑去、相拥、责备或安慰、一起回家；朝彼此走的亲属不再互相让路 → 待验收。

- 严寒低温僵直与复温（FG-22 `cold_stiff_negative`、FG-23 `cold_stiff_mined`、FG-24 `cold_stiff_witness`）：已接入待试玩（11-27 裁决[设定差异](../wiki/hakkei-reference/lore/conflicts.md#用户已裁决的边界2026-11-27) R5；设计 `.local/refactor/designs/cold-stiff.md`）。严寒致死前短时方块化僵直（挖碎无遗体，拾起温暖复温）。12-08：「缺乏过度，衔接突兀。明明有受冻的表情和发抖动作等不使用。从挨冻到冻僵冰封中间应该有递进关系，跳跃过大。」「没看出伴侣悲痛的演出，直接逃跑了。」「没看出来暖处不冻僵在哪 演示没有看出」。修法（ea7544824）：受冻递进、目击先悲痛再逃；`ColdStiffness` 并入 `inert()`、冰壳与三段片段（84b2d26cf、e7674be43、74f20ea26）。

- 坑奴场景（BM-10 `settle_pit_slave`）：已接入待试玩（11-23 [2b5622357](https://github.com/Longshou/MCyukkuri/commit/2b5622357)（CI 45051306198）；坑链内 8 局零饿伤；链外 3 败另开包：窝丘顶抱幼 `NO_PATH`/`NO_ROOM`、forage 受阻（携带货物）、塘边落水）。修法（49b93ebf4、0d3984d45）：排泄物 +40 营养、两成体留坑奴、去坑自控降 20、坑空吃 14 格内地面粪堆、坑奴舌肥取 0。

- 魔理沙探险队走散与丧友（`marisa_explore`、`marisa_explore_danger`、`marisa_explore_lost`、`marisa_explore_loss`）：已接入待试玩。修法（wp-marisa-party2-1223）：饿的队员路上停下吃东西；队长按依恋、关怀、聪明回头看、原地等、走回去找；招呼听见一次就算听见；临死惨叫传 32 格；给别人让路时不再站进它要过的门洞，也不因让路被判走不动；远路搜索的余量改为直线距离再加 64 格，走得出去就走得回来；想从站着的油身边过去时先看两侧转角都通不通，不在洞口打转；同一个洞的家人三格内隔墙也听得见，不再对着站在洞口拐角的亲油哭喊；走散的队员站到最后看见队长的那个点上才张望 → 四场冒烟各 3/3，不再是可选。

- 流浪匪帮歇脚与路上吃东西（`bandit_night`、`bandit_roam`、`bandit_melon`）：已接入待试玩。修法（wp-marisa-party2-1223）：棚口被占时改落同棚空位，走不到空位的就地歇；走进棚的时限按路程算；结队赶路时看见比赶路更要紧的吃的就停下来吃；被雨打断的旧时限不再沿用 → 三场冒烟各 3/3，不再是可选。被打断搬运（`den_raid_struck`）与读档（`den_raid_reload`）已布景并通过。

- 魔理沙戴回帽子时辫子塌缩（FM-01 `birth_land_caught`）：已接入待试玩。用户 12-26：「戴上帽子的动作 伸辫子的一瞬间辫子建模坍塌了」。游戏画面逐刻复现到两处：辫子一刻之间从垂着变成檐边一小团（片段首帧就已搭在帽檐上）；帽子戴好的那一刻整段又闪回首帧。现在辫子从垂着伸出去、平贴帽檐、发梢绕檐边勾起，播完停住；水生魔理沙的取戴帽同样改过，做法见[辫子制作](../standards/yukkuri-library/BRAID.md)第 4 节 → 待看 `hat-braid-keep`。

- 魔理沙帽檐只在贴脸蹭与抱着时让开（`marisa_sumo`、`marisa_explore`）：已接入待试玩。原先挨近任何同伴帽子都会被顶起来，相扑里看得见、还穿模；用户 12-26：「我不需要这个功能那么泛用，反正在一些场景我希望保持固定」。现在平时帽子照动作戴着不动、允许略微穿过，规则见[功能说明](features/species-and-body.md)（`BrimTip.embrace`）。贴脸蹭的穿模另见 `nuzzle-calm`。

- 抿嘴兜底（E3、T1）：已接入待试玩。惊吓逃跑中喘气时 `breathless` 把恐惧的脸画成 `pursed`（`pred_range_watch` 灵梦 t=7266、9950）；脸闸 `FaceRules` 最低档在情绪低谷后把 `closed_smile` 等压成 `pursed`（`rump_dance_boat` t=7251、7312、7390）。修法（944ba1ce3、420fbf92b）：演出层 `PresentationArbiter.breathless` 惊慌时保留 `panicFace`、有情绪过程时保留该阶段脸，平静才用 `teary_pant`（注册表 `exhausted` 标签）；`gate_upper` 最低一级改 `neutral`，低谷后的笑容落 `neutral`／`satisfied`／族最低档（`side_teary`、`hmph`、`confused_small`）；新演出行片段自成新拍，舞脸首刻即 `happy` → `pred_range_watch` 1/1（逃跑 887 刻无 `pursed`）、`rump_dance_boat` 1/1（舞 91/91 `happy`，脸闸 6 次替换均无 `pursed`）。

- 护尸（BD-17 `carrion`、BD-37 `carrion_guard`）：已接入待试玩。12-07 `f5b85409e`：「BD17 这些场景触发条件太苛刻了 这里留个todo 其他生物来食用尸体的时候也有类似护尸反应」。12-24：「这个场景原来设置是非捕食种啃食吧 橙哪有胆子反抗捕食种 捕食种哪会被猎物吓跑」——对捕食种不再护尸，BD-37 改由非捕食种啃食（规则见[身体与遗体](features/species-and-body.md)）。12-26（`wp-carrion-1226`）：饿油在张口前按可看清的顺序闻臭被拉回（`carrion_drawn`）、张望嗅探（`carrion_look`＋`SNIFF`）、等上一句说完按性格说动念词（`corpse_eater_tempt_*`）并留出阅读停顿，护尸者按怀疑权重（距离／逗留／嗅探／张嘴／下口／好感与既往记录）先盯着、先警告（`corpse_guard_warn`）、再行动。

- 大家庭窝位溢出（FM-34 `nest_overflow`、`night_sleep`）：已接入待试玩。1.2 倍亲油与伴侣及多只幼油共用大窝时，放不下的那只曾无家游荡、误触发归家守望或驱赶。现在已有居民的大窝照样收下它的住址（日志 `overflow=true`），它在窝边睡（`NestOverflow`：优先棚下、窝沿外、避开同伴）；窝里不留位子，困了的各挑走得到的空处躺下（wp-bed-place-1224，`BedSpot`、`NestLayout`）。

- 哺乳期离巢相扑（`marisa_sumo`、`marisa_explore`）：已接入待试玩。`marisa_explore` 布景曾出现哺乳母油丢下幼油去和邻居相扑。修法（wp-nursing-sumo-guard）：`ContestOdds.sumoEligible` 与 `GroupInteractionGoal.challenge` 排除照料未断奶幼油（`FamilyLife.tendsUnweaned`）或孕期（`FamilyLife.pregnant`，不含已产入窝的蛋）的成体，进行中 `Kind.SUMO` 也复核双方的照料与孕期状态，体力仍按原有局中规则判断，资源争抢 `Kind.CONTEST` 不受影响。

### 加工所

- 加工所重做：复测失败（12-01 19d0b3a70，FA-10 factory_bun_line、FA-12 factory_press_line）。12-01：「1.机械爪的绳索向下延长时，顶部固定在导轨上的装置跟着抖动 2.去毛没有去除辫子。辫子被去除的油库里无法执行需要用到辫子的动作 3.爪子抓油库里，油库里落在握紧的爪子下方而不是内里 4.导轨上移动不够丝滑，像是一帧帧瞬移 5.处理节点没有动画与过程，都是瞬间完成工艺 6.群处室设计失败 意义不明 没有落实指导思想 7.压榨槽线，放进压榨槽的时候直接穿模经过上方的板子」「这轮重点问题是：为什么不参照已有的设计执行，遵循率太低」「加工厂设计碰到了实际问题 我建议头脑风暴想好的解决办法」「一次成型 先做好甜度内容 再做加工厂 加工厂优先度低 不急 不然返工很麻烦」。方案 `.local/refactor/designs/factory-brainstorm-1201.md`；甜度 `.local/refactor/designs/sweetness.md` 未做，12-01 答能否吃遗体「能」；11-30：「在群处室内刷甜度要好好操作」。边界（11-29）：「目前的实现我不喜欢 不要复用 要重做 那个机器设计不好」「可以用原版替代的地方尽量用原版功能 比如轨道运输等。尽可能不做功能单一的方块等」「滚刷和剃毛机分开吧 更有流水线感」「笼子在我看不到的时候可以刷新野生油，根据原版的刷新机制走」「加工厂里 有些地方起驼峰是必要的，因为要在不干扰机器运行的情况下让人通过」「上车不应该是自主上的 怎么可能是自愿的呢 实在不行你弄个机械臂」「没有导轨吗，不然怎么运行？这个不用做的那么严谨闭环 在加工厂能正常运行就行 玩家不能造出来，挖掉不掉落」；11-30：「也不用真的实现，先给出示意，切确保能跑，细节考虑清楚」「你自己决定，只要能正确运行达到目的」「如何可控地让油库里上下矿车」「加工厂 你能做出实际的机械方块并试跑吗 先跑通流水线流程」。红砖厂房 M7 通过；只收灵梦/魔理沙、中枢馅非食物、亲代产子保留、4 瓣抓斗＋行车＋双车环线＋滑盖压榨＋窗下食盆。11-29：流水线平时自己运转，玩家找工人沟通、像接任务一样参与，可不参与；不做缺口补料、浓甜精压单、高台观丑与一杆制裁，不模拟工厂实际运转；假死定型只在加工所，大馒头原料双来源，摘下的饰物直接销毁，厂房大小不限，先构思场景演出再按需做物品；馒头是假死个体，不放在地上就是食物、放置后经程序转活体。修法：拆旧厂与切片合入（e803d97e6、1c299d0d4），待甜度后重做。 <!-- long-ok: 加工所重做含 11-29/11-30/12-01 用户原话与边界 -->

### 美术与表情

- 发束垂坠（第 6 轮，SC-01 `species_fatigue`）：已接入待试玩。11-29：「辫子动作方面，最满意的是魔理沙的辫子建模，其他的需要重做的可以参考做物理效果」「发根发力而不是末梢发力」「还是没有垂坠感，应该有弧形。不要把辫子弄成几节刚体」；11-30：「不要完全照抄。灵梦的弯曲感需要更明显，因为更细。帕秋莉的不要往两边打开，原始版本就是粗辫子，在地上自然往前弯曲而不是往两边。帕秋莉的动作幅度更小」「问题在于末梢没有弧度，我以灵梦为例，灵梦发辫上有红色的系带，在那之下的黑发末梢垂到地上应该有一绺弯曲 现在的没体现 挥舞的时候整体仍然僵硬，没有头发的柔软质感 但也不能太柔软像触手 总之做好头发模拟类似感觉」；12-01：「辫子物理效果过于Q弹像果冻了，不符合头发质感」「辫子的做法需要考虑好，现在魔理沙是独立的实现，等这个辫子物理效果调好了可以统一物理效果」「辫子物理我想和头饰一起考虑，如何体现更好的物理效果而不是写死穿模」；12-02：「手感重更好。但是灵梦种的末端比其他两种要细，是唯一一个末端变细呈现类似三角的，头发在运动时末端视觉效果有细碎变动。你看是不是调整下建模优化这一块？」「手感选轻的」。修法（d8ce0dfaf、8762ace9f）：`HairSim` 轻手感＋多边形体环防穿皮、灵梦平头两节发梢与 `HairLod`。 <!-- long-ok: 发束垂坠 10 条用户原话 -->

- 普通种发束与头饰精修（卡片 `models-now`；场景 `species_fatigue`、`worn_hat_boat`）：已接入待试玩。用户通过了单看模型的候选，12-23 问：「实装不会影响已有的动作吧？」。12-12：「所有的改动只为了提高美术表现，如果改动不会让视觉效果变好，不如不改动」；「你是不是把部分魔理沙种的帽子方块质感改没了？改回去 其他的不用改」。修法（wp-art-models-1223）：外形写进[细部造型](../standards/yukkuri-library/presentation/placement-fit/README.md#细部造型)的各种族模块，遗体、伤口、焦干脸、帽座与动作修订按新模型重导出。12-24：「这种小穿模可以接受」；「精细头发头饰太多了看不过来算通过，除此之外你把现在已决定的模型放到待我查看上我看看有什么需要改的」。帕秋莉的帽子按同日通过的蕾米莉亚同款做法重建，头发不动（`art-lore-round4.1`，软帽与掉落头饰已导出实装，灵梦与橙头饰草稿留存 [`drafts/lore-study`](../standards/yukkuri-library/drafts/lore-study/README.md)）。完成标准：用户看过全部模型的总览，指出的地方改完。

- 嘴型连贯（E13，`supine-knockdown`）：部分接入。12-16 第六轮裁决（`face-mouths-r6`）：睁眼抿嘴、焦急含食、害羞偷看通过（`wp-art-e13-r7` 已铺开 24 形态）；受惊瞬间「以后除了这两之外再加个捕食种的吧 主要是看虎牙拆分」，灵梦、魔理沙与蕾米莉亚对比 `face-afraid-r7` 12-16 通过，`wp-art-afraid-rollout` 已铺开 24 形态（蕾米莉亚、芙兰带虎牙；闭嘴 B 帧不变）。噗咕恢复整体膨胀（`cheek-off`）12-16 通过；鼓腮由用户另行探索，「方块鼓腮不需要了」，等用户给出成果后再列后续。12-14 第三轮逐脸裁决：睁眼噗咕、羞愧、咀嚼闭嘴、难吃闭嘴、嫌难吃摇头、生气、低头困惑、含泪噗咕、挤眼哭丧泪帧和伤心通过。抿嘴差异太小，鼓腮憋气与睁眼噗咕、含食与咀嚼闭嘴重复，固定台可用已有脸。害怕张嘴只宜一瞬，嘴里缺细节和虎牙；焦急含食的眼睛不协调，冻死太夸张，偷看眼睛偏小，挤眼哭丧可搭配张嘴。
  修法（`wp-art-e13-r6` 6629bfcf8，灵梦魔理沙试点）：抿嘴改双折短缝，受惊改单块阶梯舌贴下唇，焦急含食复用含食嘴，害羞偷看保留常规眼轮廓与侧向眼白。鼓腮历次：铺开版「像蚊子叮咬的包」、r2 棱面、r3「太圆润」、r6 阶梯「脱离身体」。
  12-13 逐脸裁决（卡片 `art-mouths-continuous`）：1 闭眼噗咕「不好看改回来，且捕食种噗咕动作的牙齿太丑了」「捕食种没有噗咕动作」；2 睁眼噗咕「这个更像是普通的不满 噗咕因为是鼓起腮帮，所以还是抿嘴好」；3 睁眼抿嘴「这个更像是不满嘴不是抿嘴，而且这版抿嘴的嘴巴说实话我也不太满意，后续再调整」；4 cheek_puff「这个不就是噗咕吗 腮红没必要不一样吧 要么移除掉」；5 afraid「换嘴巴，依然不太好看。且捕食种虎牙完全不搭」；6、7 受击挤眼（含泪）「改后更好，但眼睛和嘴巴其实我觉得都要分别优化 后续等我命令 先用着改后的」；8 寒冷发颤「用改前的 捕食种这种不张嘴场景不用画虎牙很奇怪」；9 冻僵、10 白眼忍耐、11 羞愧、13 咀嚼闭嘴：用原来的，且捕食种不要虎牙；12 被压遮挡「用改后的，且捕食种不要虎牙」；13「这个可以和14合并」；14 含食鼓腮：捕食种不要虎牙；15 焦急含食「这个和14根本看不出来区别啊 改前更好」。
  仰面起身（`supine-rollout-video` 第 3 项）「起身后帽子没戴好 要么加个自己调整戴好的动作呢」。12-20（`eval-helium-hat-reseat` 不通过）：「需要有辫子把帽子扶正的过程没展示」。修法（`wp-art-tail-1223`）：起身后帽子仍歪在脑后，水生魔理沙接着播 `hat_straighten`，辫梢扣住帽檐分两下拉正再松开 → 待看 `art-tail-hat`。

- 岸上淋雨奔跑含泪（`rain_shelter`）：已接入待试玩。12-16 审查发现 `behavior_rain_run` 写死 `teary`，雨中奔跑未必伤心；修法（11b8bc38b7）：`behavior_rain_run` 改为 `pursed`（平静基线），淋湿超耐受后由 `PresentationArbiter` 经淋雨档位（胆大硬撑 `endure`、普通担心 `confused_small`、寒颤 `cold`、幼小胆小害怕 `afraid`）覆盖，与船上一致。


### 暂缓

- TN-48 禁止唱歌（`rule_song_sneak`）：已接入待试玩（wp-pet-rules-1222 实装方案 B，保留方案 A：隔墙低音量闷唱 `ecology.song.muffled`＋字幕「压低的哼唱声」＋仅向听见的主人在靠墙一侧升起不规则间隔的极淡半透明音符 `muffled_note`，并对该主人压制原歌声、歌唱台词气泡与原版音符，其余听众不变；抓获同刻停歌、栅栏门不挡声、高智力开唱前张望、潜行绕后不被发现，待自由试玩院验收）。12-10：「宠物交互部分等我统一测 先列为todo 这个太多了 得想好合适的表现方式」；11-29：「唱歌油库里自己不知道当然不会认识到自己被发现了」（方案 `.local/refactor/designs/pet-interaction-final.md`）；11-28：「TN48 遵守表情需要优化 不好看 而且没什么感情体现 待办中家规这一块（包括抓包偷生等）全部让gemini重新审阅调整演出设计和台词」。

## 冒烟发现的既有问题

已知的既有冒烟失败按场景、失败签名与条目号登记在 [scripts/smoke_known.json](../scripts/smoke_known.json)；冒烟据此把失败标为 `KNOWN(<条目号>)` 或 `NEW`，修好即删条目。

- 和好、目击与陪伴（`quarrel_makeup`、`learned_holder`、`company_visit`）：已接入待试玩。和好与普通问候共用一次掷骰，优先在向外扩展 10 格的范围内寻找看得见的和好对象，普通问候跳过仍记得的吵架对象。陪伴按同伴当前位置找站位，到位后相向，已起步的访问可继续通过会车处，会车外连续受阻 40 刻放弃。`quarrel_makeup`、`company_visit` 在 b6e3b1a208 各通过 1/1，已删 `smoke_known.json` #31、#33；`learned_holder` 补齐两轮点击前旁观者朝向（原布景在 46 刻自由游荡后背向持用者，仅听见未看见），在 `wp-learned-holder-widow` 通过 1/1。`wp-red-regress-1223`：闲着的一方见对方走来问候就停下，停得太近先退开一点再回礼。

- 争抢后的物品与游玩（`doll_contest`、`toy_contest`）：已接入待试玩。叼取和放下布偶、宝物时，普通分心等动作结束，危险和急需仍可打断，家规抓包仍可打断布偶动作。水中放不下的宝物仍留在嘴里，移到新的干地后再放下。叼布偶途中不开始游玩。游具进场受阻时按走路让路的规则处理，持续受阻则放弃。`toy_contest` 配带顶窝棚，避免流浪搭窝挡路。验证器核对两名胜者叼起各自争到的布偶并在床边实际落位，以及滑梯胜者在赢得的首场游玩中滑完一轮。

- 出航清点（`hat_headcount`）：已接入待试玩。第三家的亲油与两只幼油已上船并划走，却因未感知的远处幼油仍被计入等待而超时；现在只等她看见或听见正在过来的孩子（[规则](features/aquatic-marisa.md#aquatic-coming)），三家均按感知清点且恰好结算一次出航（已删 `smoke_known.json` #49）。

- 帽檐起跳与船上休息（`kid_sails_family`、`hat_sever_cold`、`hat_sever_tearful`、`rest_aboard`）：已接入待试玩。`542b69ddb` 幼油起跳前随船反复转向，体力耗尽后仍在船上找陆地床位。成体请求船上休息后巡航抢先恢复。修法（`wp-boat-rest-cruise-fix`）：`AquaticGoal` 在 `carrierRestOpen()` 期间停步让权、可中断且压零 `cruise`，使 `FatigueGoal` 立即接手真实船上睡眠；`YukkuriLife` 拦住乘员态对陆地床位/认床/回窝的规划与续行，`RestAboard`/`AquaticGoal.young` 补齐白天力竭幼体在停泊帽船上的船上休息；`Hop`/`Face` 把所有离开 `SurfaceHost` 的跨船/离船起跳都纳入支撑转身，蓄力期间持续跟船微调朝向且平滑重定目标不重置停滞计数。

- 大窝门口折返（`family_tether`）：已接入待试玩。`542b69ddb` 第 40122–40574 刻在门边来回移动约 0.025 格，附近无同伴挡路。修法（`wp-nest-doorstep-fix`）：`NestApproach.onDoorstep`／`NestDoorway.doorstep` 将门沿退出区收紧到外壳与路线排除箱外沿以内（且严格早于 `stand` 到达容差），保留垫内与低门沿过门辅助，一旦走出外壳即释放，不再把已出门的个体重新拉回对中。

- 选脸遗留（`hat_sever_cold`、`hat_sever_freeze`）：已接入待试玩。`doll_snatch`、`family_flight_*`、`need_tell` 已修；此前 `hat_sever_cold` 与 `hat_sever_freeze` 反复出现求情手足仍留在母油头顶（`driven out sibling stepin skipped reason=aboard`），根因是母油上岸走位 `waddle` 时头顶落座瞬间压低到静态碰撞箱顶（`64.582 < 64.60`），`ParentCarry.clearHeadLowering` 放人轨迹未抬离 `BODY_HIGH` 导致全部落点 `lowering_route_blocked`、`come_ashore` 耗尽。修法（wp-head-release-lift）：`CarryGeometry.transferHeight` 对头顶放人（`braid_head_take`／`FromHold=HEAD`）抬离载体顶面，放人轨迹清离碰撞箱、手足顺利落岸求情。

- 台词仲裁（`lead_walk`、`toy_contest`）：部分接入。第一片已接入（wp-speech-outcome-1223）：每只油库里同时只留一句待说的台词，每句要么说出，要么把没说成的原因告诉提出它的一方并记 `[arbiter] speech lost`（冒烟报告以 `LOST=n` 计数），对人说的话不等同伴闲聊；规则见[台词编写](DIALOGUE_WRITING.md)。第二片已接入（wp-one-line-queue-1224）：油霉驱逐、断亲、摆渡叮嘱、探险招呼、孩子喊妈妈都先做动作，台词轮到了再说，不再为等说话干站着。待试听：`lead_walk` 牵绳各拍的台词都说全，`toy_contest` 赢家宣告说出口就去拿奖品、败方等它说完再抱怨。余下：旁观家规的台词（`Conscience.tryBeat`，见 `wheel_verdict`）仍自己等空当，人多时等不到就只露表情；其余各片（表情拍排队、带着决定等待）见本机 `.local/refactor/designs/arbitration-1215.md`，挡住当前模块时再接。

- 聚落与驱逐场景（`den_mold_keep`、`den_mold_exile`、`den_mold_child_exile`、`colony_mold_exile`、`colony_migrate`、`settle_pit`、`settle_pit_drive`）：已接入待试玩。修法（wp-red-settle3-1223）：油霉见闻与驱逐令改为每只病者一份记录，说到哪一步、谁来赶都不会被打断忘掉（`MoldExile`）；大窝里躺哪儿由一处决定（`BedSpot`、`NestLayout`），窝里绕着睡着的同窝和窝沿走；行军逐站走、走不通换办法，亲油先接幼体再上路（`March`）；走路的进度、绕人、让路各归一处判断（`Walk`、`RouteProgress`）。完成标准：试玩场里各场演出自然、没有成员停在半路或站在窝沿过夜。遗留：`colony_mold_exile` 偶发失败，被赶者第二次离开时因油霉变虚弱、在场景时限内走不出范围。

- 12-26 夜巡遗留：部分接入。完成标准：下列各场两颗种子都过，或规则改定后场景同步。
  - `stray_paper_young`：部分接入。盖纸已稳定；点火后孩子偶尔挤不到妈妈身边的火前，只喊冷。平时少见，按用户 12-26「修了两轮还不稳、平时难碰到的先列给我判」不再单独修。
  - `pocket_park_rest`：已接入待试玩。成体能钻：原先按错的地面高度（0.125，实为 3/16）和同伴碰肩误判成台沿，在口上原地跳；特别大的钻不进去时改为有反应（`wp-react-1226`）。
  - `punishment`（`a3_freeze`）：部分接入。已改为确认无逃路后才僵住（先试逃、失败再僵），待冒烟确认。
  - `hat_sever_tearful`：已接入待试玩。改为仅在存在可认领的窝时才提出 `bed_claim`（`LifeHome.claimableBed` 只读查询）。
  - `kin_stand_afloat`：已接入待试玩。除此前上岸寻偶呼唤外，`AquaticGoal` 的 `breed` 需求现要求伴侣在感知内（看见或 `COMPANION_MEMORY.current`），不再被远处看不见的伴侣拖住不出航，待冒烟确认。
  - `hat_left_ashore_sever`、`sacrifice_hide`、`carry_home`、`marisa_explore`、`alice_hunt`、`settle_desert`、`rescue_child`：已接入待试玩。`Headcount.company()` 保留刚移出视线点的可走动幼体；`ParentCarry.runToRefuge()` 落地后再选避难点；`SurfaceApproach` 换目标时重置 `doorwayWatch` 且 `Detour.open` 不让绕行角切进负 ID 实墙、`NestApproach.rim` 补上大窝圆角；`ExpeditionDrive` 开场让路时不抢朝向且 `idleForPassage` 不打断正在播反应的个体；`Hop.withinReach()` 与 `ArcSolver.running` 对齐；`ShelterPlacement.canPlace()` 放行 `DEAD_BUSH`；`Motor.groundTravel` 不拦截爬行幼体被外力推过岸沿的惯性，待冒烟确认。
  - 云端冒烟打包：未做。`colab_pool.py` 每个任务都上传整条分支，应以 GitHub 上已有的提交为基准。
  - `sweet_lure_box` 掉落表引用了不存在的物品，启动时报一条解析错误（加工所道具，旧有）：未做。
  - `boat_toilet`：部分接入。`Gait.hop` 恢复 `.24+.60*size`，另设 `Gait.leap`/`leapSpeed`（`.48+.36*size`）供单次落点跳跃使用。
  - `yard_owner_return`：部分接入。饲主回屋途中见 3 格内自家迎接宠物停步注视（`HumanNpc`、`YukkuriSocial.welcoming`）。
  - `rump_dance`：部分接入。开跳释放日常让路提示，旁观者改为同主家养。
  - `nutrition_age`、`wall_tuck`、`oni_shop`、`home_greedy`、`care_attitude`：部分接入。分别适配台词队列、精力 45、静止橱窗顾客、屋内站位与初始朝向。
  - `kid_boat_play`、`rain_shelter_full`（约四到六成且少见，交用户看；`excited_leak`、`return_jealousy` 为掷骰）：未做。

## 流程与工具

提效类改动；状态与玩法条目相同，完成即删。以真实提效衡量，不追数据指标。

