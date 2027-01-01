# 宠物交互线（Agent 开发索引 · 自动生成）

> 本文件与 [pet-interactions-graph.json](pet-interactions-graph.json) 由 [scripts/pet_interaction_map.py](../../scripts/pet_interaction_map.py) 直接从实时 Java 源码与 `catalog.json` 生成，**不要手工改写数据**。
> 更新与漂移检查：`--build` 重建，`--check` 校验 SHA-256 哈希，`--query <关键词>` 按需查询单个分支。

- 权威源文件数：`18` 个 Java + `catalog.json`（`20338` 行 / `1013` 个事件）
- `CareAction` 动作数：`37`｜`CareWheel` 模式数：`12`｜`HouseRule`：`9`｜`PetRequests`：`10`｜`GreetingReflex` 状态：`13`

## 1. CareWheel 模式与分组

| 模式 | 双环 | 分组 / 选项 |
| --- | --- | --- |
| `PET` | 是 | **warm**: `rub, lift, praise` · **talk**: `ask, ask_good, question, decline_event` · **command**: `cmd_come, cmd_follow, cmd_stay, cmd_point, cmd_nest, allow_eat` · **wear**: `unwrap, remove_raincoat, take_accessory, remove_badge` · **discipline**: `cold, flick, dislike, lay_down` · **play**: `sing, exercise, lie_command, show_rump` |
| `FREE` | 否 | `lift, rub, sing, adopt, decline_event, WheelService.PROFILE, unwrap, take_accessory, remove_badge, lay_down, flick, cold` |
| `OTHER` | 否 | `rub, WheelService.PROFILE` |
| `PENANCE` | 否 | `rub, cold, flick, cmd_nest, FULL_WHEEL` |
| `SUSPECTED` | 否 | `question, cold, flick, rub, FULL_WHEEL` |
| `SERVING` | 否 | `allow_eat, cold, flick, FULL_WHEEL` |
| `BOUND` | 否 | `release, cold, flick, take_accessory` |
| `PINNED` | 否 | 复用 `BOUND`（`release` 显示为 `release.pin`） |
| `CARRIED` | 否 | `praise, WheelService.PROFILE, unwrap, remove_raincoat, take_accessory, flick, cold` |
| `DISTANT` | 否 | `cmd_come, cmd_follow, cmd_nest, cold, cmd_stay, question, WheelService.PROFILE` |
| `YARD` | 否 | `WheelService.HAIL, cmd_come, cmd_follow, cmd_nest, cmd_stay` |
| `ROLLCALL` | 否 | 服务端按听见范围内的自家宠物动态生成 |

- 可点击（个体状态）拒绝原因：`fear, panic, occupied, leisure, throttle, unheard`
- 语境文案重映射：`labelKey`
  - `if (mode == Mode.PENANCE && key.equals("rub")) return "rub.forgive";`
  - `if (mode == Mode.SUSPECTED && key.equals("rub")) return "rub.letgo";`
  - `if (mode == Mode.SUSPECTED && key.equals("question")) return "question.press";`
  - `if (mode == Mode.FREE && key.equals("cold")) return "cold.free";`
  - `if (mode == Mode.YARD && !key.equals(WheelService.HAIL)) return key + ".all";`
  - `if (mode == Mode.PENANCE && key.equals("cmd_nest")) return "cmd_nest.penance";`
  - `if (mode == Mode.PINNED && key.equals("release")) return "release.pin";`

## 2. 物理交互、家规、请求与盘问

- **`HandHold`**：`Act=['STROKE', 'SQUEEZE', 'EASE', 'END', 'BECKON']`｜`Gesture=['NONE', 'POINT', 'BECKON']`｜`Lasting=['NONE', 'HELD', 'PRESSED', 'COME', 'FOLLOW', 'STAY', 'NEST', 'POINT']`
- **`InteractionDispatch.takeStew` 取炖菜模式**：`TAKE_BOWL, TAKE_HAND`（含空手直接取菜，不仅限于持碗）
- **`HouseRule`（默认启用 `NO_SUKKIRI`）**：`NO_SUKKIRI, NO_SINGING, NO_LEAVING_YARD, NO_EATING_UNASKED, NO_BULLYING, NO_TUB_WHEN_HEALTHY, NO_TUB_WHEN_HURT, GIVE_WAY, NO_DANCING`
- **`PetRequests.Kind`**：`FOOD, WARM, NUZZLE, PLAY, SNACK, WALK, WATER, HOME_WATER, TOILET, UNCOAT`
  - 关键常量：`REQUEST_MASK=(1 << Kind.values().length) - 1, INTERVAL=100, COOLDOWN=2400, LIFETIME=1200, PER_DAY=6, PER_OWNER=12, SULK_AT=3, WALK_METERS=40, RANGE=16`
- **`Interrogation`**：`Kind=['ASK', 'ASK_GOOD', 'QUESTION']`｜`Mercy=['GUILT_CONFESS', 'RELIEF']`｜`Outcome=['PLAIN', 'INNOCENT_PROUD', 'INNOCENT_CONFUSED', 'INNOCENT_SAD', 'INNOCENT_SCARED', 'SWEAT', 'STAMMER', 'DEFLECT', 'BLUFF', 'SLIP_UP', 'CONFESS_UNDER_PRESSURE', 'DENY', 'LIE', 'EXPOSED_LIE']`
  - 关键常量：`TENSION_FULL=19, QUESTION_TAU=500, WRONGED_TENSION=.3`
- **`OperationRules`（全局举起反射）**：`UNTIL_LET_GO=Integer.MAX_VALUE, SKY_TICKS=40, SKY_SPREAD=6, SKY_KNOWN=.35`
- **`OwnerFear`**：`Stance=['LOVING', 'TORN', 'WARY', 'BROKEN']`｜`REFUGE_DREAD=.30, SHRINK_DREAD=.12, PLEAD_DREAD=.60`

## 3. 反应节拍与关系/称呼

- **`AnswerBeat.rub` 分支（E01）**：`cold_enough, cold_polite, fear_crouch_peek, fear_extreme_ease, fear_extreme_stiff, fear_flinch, fear_warm, mild_gentle, mild_warm, trust_nuzzle, trust_warm`
- **`OwnerHandReaction` 时刻与变体**：`PICKED_UP→owner_picked_up`, `PUT_DOWN→owner_put_down`, `GRIP_RELEASE→owner_grip_release`, `ABANDONED→owner_abandoned`；变体：`beg, chase, confused, hostile, melt, more, plain, polite, relieved, run, shaken, shy, stiff, tremble`（`GRIP_RELEASE` 只有 `run`、`shaken`、`tremble`）
- **`SpeechAddress`**：关系 `OWNER_FOND, OWNER_WARY, OWNER_HOSTILE, FRIEND, STRANGER, HOSTILE`；主人固定称呼 `OWNER(默认饲主), MASTER(owner_master), BROTHER(owner_bro), SISTER(owner_sis)`

### `GreetingReflex`（打招呼必回礼，13 状态）

| State | Event | Face | Clip | After |
| --- | --- | --- | --- | --- |
| `GLAD` | `hello` | `open_smile` | `GREET` | `null` |
| `SHY` | `greet_shy` | `confused_small` | `GREET` | `null` |
| `SLEEPY` | `greet_sleepy` | `waking` | `GREET` | `After.STARTLE` |
| `MOUTH_FULL` | `greet_mouth_full` | `mouth_full` | `GREET` | `null` |
| `HURT` | `greet_hurt` | `squeezed_frown` | `BRACE` | `After.SOB` |
| `AFRAID` | `greet_afraid` | `forced_smile_teary` | `TREMBLE` | `After.STARTLE` |
| `BEATEN` | `greet_beaten` | `teary_frown` | `TREMBLE` | `After.SOB` |
| `ANGRY` | `greet_angry` | `jaw_drag` | `PUFF` | `After.RESENT` |
| `EXHAUSTED` | `greet_exhausted` | `winded_heavy` | `DROOP` | `null` |
| `TORMENT_PUZZLED` | `greet_puzzled` | `confused_small` | `GREET` | `null` |
| `TORMENT_BOTHERED` | `greet_bothered` | `annoyed` | `MOOD_FLICK` | `After.RESENT` |
| `TORMENT_PLEAD` | `greet_plead` | `teary` | `BEG` | `After.SOB` |
| `TORMENT_BROKEN` | `greet_broken` | `broken_howl` | `TREMBLE` | `After.WAIL` |

## 4. 核心入口方法索引（实时行号）

- **`YukkuriInteractions`**（`235` 行）：`mobInteract:41`、`declines:145`、`hungryYoungForOffer:175`、`hungryYoungNear:183`、`notifyParentsOfFeed:187`、`canBeLeashed:225`、`getLeashOffset:226`、`shouldStayCloseToLeashHolder:227`、`dropLeash:230`
- **`InteractionDispatch`**（`464` 行）：`rangeRefusal:54`、`reachRefusal:58`、`requireReach:63`、`gentleOwnerContact:70`、`refuse:75`、`ownsPet:80`、`takeStew:84`、`leashRefusal:128`、`fitWear:135`、`hangAccessory:145`、`allowCapture:159`、`assist:167`、`spyglassScoping:175`、`tendsStiffBody:185`、`interact:189`、`chisel:219`、`openCare:230`、`openCutter:237` 等
- **`WheelService`**（`397` 行）：`role:59`、`mode:66`、`situationMatter:76`、`situation:80`、`applies:100`、`action:120`、`actsAs:125`、`effective:129`、`reachable:134`、`open:143`、`close:164`、`beginWait:173`、`endWait:182`、`playerLeft:188`、`playerChangedDimension:194`、`stopped:200`、`snapshot:206`、`refusal:216` 等
- **`WheelAnswers`**（`127` 行）：`verbal:32`、`stats:34`、`mouthOccupied:45`、`lineFor:53`、`show:62`、`turnTo:84`、`acknowledge:98`、`refused:108`、`praised:118`

## 5. 按需查询示例

```powershell
<py> scripts/pet_interaction_map.py --query takeStew
<py> scripts/pet_interaction_map.py --query owner_picked_up
<py> scripts/pet_interaction_map.py --query PENANCE
<py> scripts/pet_interaction_map.py --check
```
