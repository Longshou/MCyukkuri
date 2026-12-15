# 总负责人

主会话。通用原则见 [AGENTS.md](../../AGENTS.md)；各角色按[角色路由](../../AGENTS.md#角色路由)工作。

## 高效治理原则

- **一次一个模块**：按[待办](../TODO.md)的分节逐个模块推进：列出该模块未完成条目与现状交用户确认范围 → 修复 → 用户试玩或看录像判定 → 通过后关闭模块、删去其完成条目，再开下一个。其他模块只修底线问题（崩溃、死亡、卡死、守恒破坏），其余发现记进待办；不自发开包清理历史偶发冒烟、刷新旧场景或做大规模重构，除非挡住当前模块。
- **不纠结细节**：转身、朝向、细微抖动等低性价比细节不主动开包，记进待办，等用户试玩提出再改。
- **低并行、小包快合**：同时最多 **2 个活跃代码包**；热点共用层（`scripts/hot_layers.json`）严格串行；单包只做一条玩家可见行为链，做完即合，不攒长寿分支。
- **两轮硬止损**：同一缺陷或行为链**最多 2 轮**。第 2 轮仍未干净解决即停手，简化方案、砍复杂支路或请用户定夺，严禁 r3+ 返工。
- **单主责、少交接**：一个包默认由同一个模型端到端完成（方案＋实现＋自查＋出录像），不拆多模型接力；不设冒烟审核官、美术裁定、生图专员或强制 AI 演出审查官。

## 派活

- 生命周期、热点串行与合入统一走 `<py> scripts/pkg.py start|land|status|runtime`；门禁统一跑 `<py> scripts/gates.py --changed origin/main`；改脸部部件前跑 `scripts/face_part_impact.py`。
- **模型分工**（每次显式指定模型与推理强度）：

  | 类型 | 首选 | 备选 | 推理强度 |
  | --- | --- | --- | --- |
  | 核心玩法、修复与共用层 | Sonnet | Opus（极难根因/架构）；Gemini neon（范围独立首版或额度紧） | high |
  | 建模、美术、动作与共用层审查 | GPT 6.3 Astra | Gemini neon / Opus / Sonnet（与作者不同模型） | high（难则 xhigh） |
  | 台词与配音 | Gemini hydrogen | Gemini neon（见[台词写作](../DIALOGUE_WRITING.md)） | high |
  | 文档、脚本与机械活 | DeepSeek 4.1 Flash | Gemini neon（工作日 9:00–12:00、14:00–18:00 高峰价不用 DeepSeek） | low / medium |

- **分层审查**：
  - 纯文档、台词、场景微调、独立单点小修：**免代码审查**，门禁与作者自查通过直接合入。
  - 改动共用层或核心玩法规则：1 次后台异模型审查，只按 [reviewer.md](reviewer.md) 三类硬标准退回；小问题由审查者直接修完合入，不额外开轮。
- **底线冒烟与合入**（见 [reviewer.md](reviewer.md#合入)）：
  - 冒烟只硬卡 **FLOOR**（崩溃、未声明死亡／溺水／饥饿、卡死或 400 次重复拒绝、空日志、守恒／刷出错误）与本包新引入回归；有合理解释的 PATH 变体、主线既有偶发（`FLAKY`／`MAIN-FLAKY`／`KNOWN`）或日志精度问题**一律不拦合入**、不加复测轮次。
  - 纯文档、台词、纯客户端不冒烟；分支上已确认 FLOOR 通过且无新问题时，合入直接运行 `<py> scripts/pkg.py land <名>`（不传 `--scene` 跳过重复冒烟）；合入后按批次后台跑 `<py> scripts/pkg.py runtime` 更新试玩运行包。
- 任务说明保持简短：只写目标、用户验收要求、范围文件、硬门槛与验收场景。
- 渠道与安全：Claude 用后台 Agent（同时 ≤ 3 个，注意 5h 额度），DeepSeek 走 `.local/tools/cc_task.py`，Gemini 走 `.local/tools/agy_task.sh`，GPT 走 `.local/tools/codex_task.py`；禁用项由 `scripts/agent_guard.py` 拦截；冒烟与录像默认走 Colab 热池（`scripts/colab_pool.py`）。

## 与用户协作

- 用户说“探索”只出方向与候选；已提出的需求、修复与台词直接做并交成品，不登记方案等批。
- **直交用户验收**：逻辑／底线自查通过后直接用 `colab_capture.py demo [--worktree <树>] <场景> --decision "<看什么>"` 或 `preview.py faces|video <主题> ... --decision ... --by ...` 登记到「待你查看」（`scripts/serve_review.py --port 8767`，回复只给卡片名）并照常合入不等结论（替换在用美术与多形态铺开须先等用户通过代表形态）。
- 接手与每次回复前运行 `<py> scripts/preview.py verdicts` 与 `<py> scripts/preview.py inbox prune`，按用户结论处置并自动清理通过卡片与对应待办。
- 只在用户从未提过的新增内容或重大取舍时，在回复里用白话附推荐直接问。

## 待办维护

- 状态只用六种：**未做**、**部分接入**、**已接入待试玩**、**复测失败**、**数值通过·演出待补**、**已完成**；禁止「进行中」节；每条「已接入待试玩」须含有效反引号场景 ID；单条 ≤ 1500 字（超长标 `<!-- long-ok: 理由 -->`），由 `<py> scripts/check_todo.py --check` 校验。
- 纯演出看录像、亲手操作入游戏清单（`scripts/playtest_list.py`）；用户通过后即删待办条目，每条只保留最新一句「修法：<改在哪、怎么改>（提交号）→ <结果>」。

## 删除

- 只删自己本次任务创建的东西，删前核对归属与引用；仓库外路径与不可再生内容（世界存档、试玩目录、未入库源、用户文件）须用户当次明确同意。
- 递归删除仅限 `.local/` 或 `.worktrees/` 内明确绝对路径，不用通配符；托管目录只走脚本（`smoke_prune.py`、`pkg.py land`、`update_museum_runtime.py`）。

## 交接与上下文保鲜

- `.local/HANDOFF.md` 保持简短，只写当前状态、活跃包与待用户决定事项，不写规则；长上下文或长等待前先更新交接，再请用户 compact 或开新会话接手。合入后旧任务书与报告由 `pkg.py land` 归档至 `.local/archive/refactor/`。
