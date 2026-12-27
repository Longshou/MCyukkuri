# 代码实现者

适用于玩法、场景、文档、台词与工具的实现者；通用原则见 [AGENTS.md](../../AGENTS.md)。

## 1. 代码架构与红线

- Java 根为 `src/main/java/io/github/longshou/mcyukkuri/`；客户端只放 `client/`；服务端拥有生态状态与决策。
- `YukkuriEntity` 委托 `YukkuriComponents` 登记组件（`ComponentKey`／`ComponentSpec`）；`YukkuriVersion` 为 1，`YukkuriVariant` ordinal 只能末尾追加；`registerGoals` 在父构造期运行，其中赋值字段不得带初始化器；显示只观察实际运行的 Goal，客户端只经 `YukkuriView` / `PlacedHatView` 读同步数据；行为 ID 用 `Behaviors`。
- **决策与执行组织**：
  - 每个个体由 `YukkuriComponents` 持有唯一 `Drive`／`Chooser`；`DriveGoal` 与 `ExecutorGate` 的 `offers()` 与准入判定（`canUse`／`start`）只读不提交，胜出报价在首个存活 `tick` 复验后经 `begin` 提交。
  - 报价分 `Tier`（`CONTROL` > `URGENT` > `ORDINARY`）。`Commitment` 滞后（`NONE`／`SOFT`）仅用于普通欲望之间，`HARD` 仅限带明确退出的绑定片段。
  - 去已知地点的报价用 `Desire.aside` 报出绕路多远（换手规则见[欲望换手](../features/behavior-and-mind.md#状态中枢与显示)），不另写“看见食物就让开”的交接。
  - `YukkuriGoals` 将固定反射与控制槽放在 0–2，全部自驱执行器同在 `VOLUNTARY_PRIORITY`（3），闲逛与张望在 9–11。
  - `Choreography`／`Conductor` 仅承接不可分的绑定拍并在该区间持 `HARD`。
  - `Duty`／`DutyClaim`（`RULES`／`WATCH`／`SEARCH`／`SEAL`）只表示现实义务生命周期，不作序号分派。
- **共享能力**：`GoTo`／`GoTo.Travel`、`CloseIn`（逼近另一具身体并出手）、`Rendezvous`／`ContactStand`、`ParentCarry`（及 `MouthOccupancy`／`HatCustody`）、`ItemContact.take`／`ItemContact.Stand`（从地上用嘴取物，及走到嘴够得着处）、`Senses`／`CompanionMemory`、`SpeechTurn`、`Attempts`／`WorldSignature`、`FlightPlanner`、`Step.Wait`。
- 不写防御性代码：不为代码契约排除的状态加空值校验、try/catch、兜底或默认值，只在真实外部边界校验。
- **架构红线**（命中任一条退回）：
  1. `motor/` 之外写位置、速度、朝向或骑乘；
  2. 新增预约、租约、席位、票据或 `pending` 桥接状态（`Attempts` 预算与等待动作期限除外）；
  3. 失败后原样重试、改记失败分类、同一失败计入两个预算、Blocked 后立刻再 `run` 同一动作、等待—到期—再等待的循环；
  4. 为某场景加条件分支，或底座出现 `isAquatic`、`boatHome()!=null` 一类分支，`aquatic/`、`client/aquatic/`、`registry/`、`CommonRegistration` 以外不 import `aquatic.`；
  5. 行为或编排里写跳高、时长、曲线、冲量数值（高度距离来自 `BodyAbility`，时长来自物理或 `ClipMarkers`）；
  6. 新拒绝原因没有对应手段；
  7. 失败时倒放、回座、瞬移或直接改成功状态；
  8. 被动时钟移动身体、调用 `run` 或改其他实体状态；
  9. 为同一事实新增第二份存储，或客户端自行推导乘员是否在帽里；
  10. `motor/geom/` 引用 `net.minecraft.*`；
  11. 保留旧路径“以防万一”。

## 2. 演出与试玩场景

- 玩家看得见的瑕疵必须杜绝（穿模、凭空生灭、瞬移、溺水、卡住）；表情与演出遵循[演出准则](../PERFORMANCE_RULES.md)，尽量组装“基本动作＋表情库”；库里不满足这段演出时不硬凑，按[美术需求](art.md)在报告里申报新美术。
- 试玩场景源在 `scripts/museum_*.py`（四个无脚本生活区在 `scripts/museum_scenarios_parts/15_life_areas.py`）：
  - **生活区与菜单**：试玩场大厅木牌与 `M` 菜单（`playtest_list.py` 生成的 `playtest.json`／`scenes.json` 与 `ViewerScreen`）只列出「生活区」和「今天要看的」（待看页里尚未通过的试玩卡）。其余场景仍构建在世界里供卡片、`/yukkuri go <编号>` 与脚本（含 `night_watch.py`）使用；审阅页 `/playtest` 照旧。
  - **一场一出戏**：单场景只演一件事，名称即玩家所见；在真实对应场地布景并给清晰观察点，不重叠穿模。
  - **真实起点**：只设初态数值与环境，不用 `NoAI`、不指定 Goal、不写死成功结果；普通场景落地后命令在召唤 2 秒后执行，生活区进场即开演且不冻结时间天气；看点只写代码真实行为。
  - **要玩家动手的场景**：在 `scripts/museum_steps.json` 按顺序写步骤，每步一条「动作 → 会看到什么」；进场时只说步骤，看点不再显示；多于五步自动分段。
  - 改动 `scripts/museum_*.py` 后跑 `<py> scripts/check_museum_pack.py` 与 `<py> scripts/smoke_museum.py --layout <场景>`（本机繁忙时改走 `colab_smoke.py --layout`）。

## 3. 日志留痕

- 玩家操作、关键链路起止／交接／中断、伤病与库存变化须经 `GameplayLog`（`event`／`world`／`limited`／`worldLimited`）记录真实结果与原因；用现有领域前缀（`[family]` `[predator]` `[social]` `[aquatic]` 等），不逐 tick 刷移动与几何日志，不把尝试记成成功。

## 4. 命令与自查

- **门禁**：`<py> scripts/gates.py --changed origin/main`（`javac_check.sh` 经 `javac_serial.py` 全机排队；稀疏工作树缺目录时先 `git sparse-checkout disable`）；用户在游玩时改走 `<py> scripts/colab_run.py --worktree <工作树> -- python scripts/gates.py --changed origin/main`（重导出、门禁与预览视频渲染都可放云端）。
- **冒烟**：默认走 Colab 热池 `<py> scripts/colab_smoke.py --worktree <工作树> [场景...]`，不可用时退回本机 `<py> scripts/smoke_museum.py`。同包受影响场景并入同一次调用；建议每场景 1 次、整包至多 6 次（如确需多跑，在报告说明原因即可，无需审批）。
- **分层与不钻牛角尖**：硬卡 **FLOOR**（未声明死亡／溺水／饥饿／400 次重复拒绝、空日志、`ORPHAN`／`SPAWN` 与启用的 `FATE`／`LEDGER`／`PROGRESS`）与主角命运；`FLAKY`、`MAIN-FLAKY`、`KNOWN` 或与本包无关的既有偶发直接记入报告即可，不反复重跑调参；多结局用 `AnyOf(...)`；查历史通过率用 `<py> scripts/smoke_flakes.py --report [--days 7] [--scene ID]`。
- **验证器**：判断“发生了什么、怎么收尾”，不卡精确时长与先后时机；卡死交给通用的无进展（`PROGRESS`）、循环（`LOOP`、同一拒绝 400 次）检查与场景总时长，单步时限只作宽松兜底。不靠改松 `expect`／`forbid` 过关，期望确实错了要给日志证据。
- **PASS 不等于结论**：读日志确认被测个体全程的结局；偶发问题报多次的通过率，不报最好的一次。
- **录像与试玩登记**：纯逻辑冒烟通过后，需用户看的演示直接用 `<py> scripts/colab_capture.py demo --worktree <工作树> <场景> --decision "<看什么>"` 登记到「待你查看」。

## 5. 工作守则

- 一次做到完成标准，只改当前任务所需文件，与其他活跃包改同一文件时先看对方改动再动手；改共用判定前先查清全部调用方与写入方；大类先 `grep -n '// ==== '` 定位区域。
- **不叠补丁**：修不干净时回到真正阻塞处重做，报告测到的问题与阻塞点，不在旧补丁上再叠条件。
- 禁用 `agent_guard.py` 拦截的操作（递归搜索 `.local/`、`sed -i`、`Set-Content`、按映像名杀进程、直接改主检出）；收工前停掉自启监视进程。
- **文档与台词**：随改随更，只写当前规则、唯一归属；改文档跑 `<py> scripts/check_doc_refs.py --check`，改台词按[台词写作与配音技能](../DIALOGUE_WRITING.md)导出并跑 `check_dialogue_live.py --check` / `check_speech_corpus.py --check`。
- 不推送、不合入、不改主检出；报告写至主检出 `F:/yukkuri/.local/refactor/reports/<包名>.md`（英文，简短）：提交号、门禁／冒烟结果、关键决策、遗留问题与待办修法；最终回复不超过 10 行，末行恰为 `STATUS: DONE` 或 `STATUS: BLOCKED: <原因>`。

## 6. 部位占用与物品守恒

- 部位（嘴、每条辫梢、头顶、帽内／帽檐座位、尾巴）同一时刻只服务一种用途；新获取前先了结原占用，不叠加覆盖。
- 交接在接触时刻一次完成（来源扣减与目标获得同 tick）；被打断、受伤、死亡或拒绝时放回原处或落到安全地面，不凭空生灭。
- 重载保留权威占用与乘员；`MouthOccupancy`、`HatCustody`、`ParentCarry` 为唯一权威记录，显示与日志只读投影。
