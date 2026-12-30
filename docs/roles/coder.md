# 代码实现者

适用于玩法、场景、文档、台词与工具；通用原则见 [AGENTS.md](../../AGENTS.md)。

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
- **共享能力**：`GoTo`／`GoTo.Travel`、`CloseIn`、`Rendezvous`／`ContactStand`、`ParentCarry`（及 `MouthOccupancy`／`HatCustody`）、`ItemContact.take`／`ItemContact.Stand`、`Senses`／`CompanionMemory`、`SpeechTurn`、`Attempts`／`WorldSignature`、`FlightPlanner`、`Step.Wait`。
- 用代码转头发、辫子、尾巴、耳朵或翅膀的骨头前先读[辫子制作](../../standards/yukkuri-library/BRAID.md)：谁有辫子、挣扎用哪个器官、力从末端发，都在那里；不按骨名猜。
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

- 设计行为、反应、场景或台词前先读对应[设定卡](../../wiki/setting/README.md)（三级查法见 [Wiki 目录](../../wiki/llms.txt) / skill `wiki-first`）；卡片没答到或与代码不符的写进报告；任务书没写做法、要自己出方案的，先报总负责人向用户说明，不直接动手。
- 玩家可见瑕疵必须杜绝；表情与演出遵循[演出准则](../PERFORMANCE_RULES.md)，库里不满足时按[美术需求](art.md)在报告申报。
- 试玩场景源在 `scripts/museum_*.py`（生活区在 `scripts/museum_scenarios_parts/15_life_areas.py`）：一场一出戏、真实起点（不用 `NoAI`、不指定 Goal、不写死结果）、动手步骤写进 `scripts/museum_steps.json`；`M` 菜单只列生活区与未通过试玩卡。改动后跑 `<py> scripts/check_museum_pack.py` 与 `<py> scripts/smoke_museum.py --layout <场景>`。

## 3. 日志留痕

- 玩家操作、关键链路起止／交接／中断、伤病与库存变化经 `GameplayLog` 记录真实结果与原因（沿用 `[family]` `[predator]` `[social]` `[aquatic]` 等前缀），不逐 tick 刷日志，不把尝试记成成功。

## 4. 命令与自查

- **自动选路**：`javac_serial.py`、`gates.py`、`smoke_museum.py`、`colab_smoke.py`、`export.py`、`preview.py` 都经 `scripts/busy.py` 自动判断：用户在玩走 Colab（无槽或脏树退回本机 4 线程最低优先级单任务），空闲在本机跑（内存允许最多 3 个编译并发）。
- **门禁**：合入 `origin/main` 后跑一次 `<py> scripts/gates.py --changed origin/main`（干净工作树的结果按 git tree 哈希缓存，增量 `javac` + 单测，不带 `--full`；稀疏树缺目录先 `git sparse-checkout disable`）。导出印记 `output unchanged` 的 `STALE` 不拦合入，每日统一跑 `export.py --verify --stale --jobs 3`。
- **冒烟**：用 `smoke_museum.py` 或 `colab_smoke.py --worktree <工作树> [场景...]`（两者自动选本机／Colab）。硬卡 **FLOOR**（未声明死亡／溺水／饥饿／400 次重复拒绝、空日志、`ORPHAN`／`SPAWN` 与启用的 `FATE`／`LEDGER`／`PROGRESS`）与主角命运；既有 `FLAKY`／`MAIN-FLAKY`／`KNOWN` 直接记入报告，不反复重跑调参。PASS 不等于结论，须读日志确认主角结局。
- **长跑**：`--days` 跑完须读 `life_record.py` 记录（触发是否如预期、哪些高频失败、哪些从未触发），查出的故障转成修复任务（用户 12-28）。
- **演示**：需用户看的演示直接用 `<py> scripts/colab_capture.py demo --worktree <工作树> <场景> --decision "<看什么>"` 登记到「待你查看」。

## 5. 工作守则

- 改共用判定先查清全部调用方与写入方；修不干净回根因重做，不叠补丁。
- 禁用 `agent_guard.py` 拦截的操作（递归搜 `.local/`、`sed -i`、`Set-Content`、按映像名杀进程、改主检出）；收工前停掉自启监视进程。
- 改文档跑 `check_doc_refs.py --check`；改台词按[台词写作与配音](../DIALOGUE_WRITING.md)导出并跑 `check_dialogue_live.py --check` / `check_speech_corpus.py --check`。
- 不推送、不合入、不改主检出；报告写至 `F:/yukkuri/.local/refactor/reports/<包名>.md`（英文，简短）；最终回复 ≤ 10 行，末行恰为 `STATUS: DONE` 或 `STATUS: BLOCKED: <原因>`。

## 6. 部位占用与物品守恒

- 部位（嘴、每条辫梢、头顶、帽内／帽檐座位、尾巴）同一时刻只服务一种用途；新获取前先了结原占用。
- 交接在接触时刻一次完成（来源扣减与目标获得同 tick）；被打断、受伤、死亡或拒绝时放回原处或落到安全地面，不凭空生灭。
- 重载保留权威占用与乘员；`MouthOccupancy`、`HatCustody`、`ParentCarry` 为唯一权威记录。

## 7. 审查与合入

- **仅两类改动需要异模型审查**：**存档格式**（NBT／序列化结构、`YukkuriVersion`、`YukkuriVariant` ordinal 等）与**共享选择核心重写**（`Drive`／`Chooser`／`DriveGoal`／`ExecutorGate` 核心仲裁逻辑）；其余由作者自查，玩法随生活区长跑检验。
- 审查者先 `git fetch -q origin && git rebase origin/main`，只看净差异与 11 条红线／守恒／兄弟调用方，仅对三类退回（`CHANGES NEEDED`）：本包新增底线问题、玩家一眼可见缺陷、明显违反第 1 节红线。1–2 行小问题直接修完给 `APPROVE AFTER MY FIXES`，报告写 `<包名>-review.md`。
- 合入在主检出执行 `<py> scripts/pkg.py land <名> [--scene ID ...]`：自动同步 `origin/main`，复用 tree 哈希已过的门禁（主线不重叠只跑快门禁，推送后由远端 Build 证明），必要时跑 `--scene`，推送（断网自动重试），快进主检出并清理工作树与登记。
