# 项目脚本

单脚本参数与细节在各脚本头部 docstring 及 `--help` 维护；本页只保留高频入口、跨脚本规则与自动生成的索引。本机限制见 [AGENTS.md](../AGENTS.md)（`<py>` 为内置 Python 并设 `PYTHONUTF8=1`）。

## 常用命令速查

| 命令 | 用途 |
| --- | --- |
| `<py> scripts/busy.py [--exit-code]` | 查询用户是否在玩、空闲内存与本机编译并发上限（`javac_serial`／`gates`／`smoke`／`export`／`preview` 共用） |
| `<py> scripts/pkg.py start\|land\|runtime\|status` | 包生命周期：建树、合入（复用 tree 哈希门禁缓存）、装运行包（`--local` 秒装／默认 CI）、查重叠 |
| `<py> scripts/gates.py --changed origin/main` | 跑统一门禁（按 git tree 哈希缓存，增量 `javac`；`--no-cache`／`--list`／`--dry-run`／`--keep-going`） |
| `bash scripts/javac_check.sh [树] [--full]` | 纯 javac 编译与单测（经 `javac_serial.py`，游玩转 Colab／空闲最多 3 并发） |
| `<py> scripts/export.py --check` / `--verify --stale --jobs 3` | 全量导出印记检查（`--allow-stale` 放行输出未变的 `STALE`）/ 每日批量刷新过期印记 |
| `<py> scripts/export.py --changed [REV] --write` | 按依赖序导出受影响家族并刷印记 |
| `<py> scripts/export.py motion <片段> --beats F --model M [--contact TOL]` | 导动作族并跑倾角、节拍条与姿态检；`--contact` 另查关键帧之间根骨带动的最低点（游戏逐通道插值会让翻滚的身体离地或入地，`motion_gate.contact_gate`） |
| `<py> scripts/motion_diff.py <REV> [--changed-clips]` | 逐键比对两版 `motion_corrections.json` |
| `<py> scripts/face_part_impact.py <部件\|表情>` | 查改表情部件或脸的影响半径与对比页 |
| `<py> scripts/asset_index.py --check [--pages]` | 核对表情/动作/演出唯一中文名与关系 |
| `<py> scripts/colab_smoke.py [--worktree P] [场景...]` | Colab 热池跑冒烟（默认 `highmem`）；`--as-played` 像玩家那样进场、不执行冒烟自带命令，逐条打印每个期望在第几秒出现；`--script` 把每个场景印成剧本（时刻、谁、脸、动作、台词、转了多少、走了多少，同 `scene_script.py`） |
| `<py> scripts/colab_capture.py capture\|demo <场景...>` | Colab L4 跑截图或带字幕交互录像 |
| `<py> scripts/colab_pool.py status\|stop` | 查看 Colab 热池状态或手动停机 |
| `<py> scripts/event_matrix.py [--colab] [--machine highmem\|l4\|t4] [--preset full\|smoke]` | 多访客成对覆盖矩阵（30 情境 × 25 事件 × 12 体型，冻结逐 tick 步进与真实起始态等待，合并 `behaviour_rules.py` 并去重；精确率 `<80%` 的原因只记为 `hints`）；输出 `total_real_gaps` / `gaps_by_kind` 与 `night_watch` 兼容 JSON，`--rescore` 重评旧结果，`--compare OLD NEW [--compare-out]` 比对两版 |
| `<py> scripts/smoke_museum.py [--worktree P] [场景...]` | 本机冒烟（`--repeat --compare`／`--layout`／`--as-played`／`--script`） |
| `<py> scripts/life_record.py <log> [--json OUT --md OUT]` / `--join <files...>` | 单次流式生成长跑记录（触发／未触发目录与拒绝原因统计／自然场景多主体片段匹配，保留无 `uuid=` 的 `GameplayLog.world` 与 `[settlement] event=` 行，支持 `smoke['life']` 覆盖（含 `ordered` 按序、`bind` 各步同一对象），`--days` 自动落盘并由 Colab 回传；`--join` 汇总多场） |
| `<py> scripts/smoke_baseline.py --lookup <场景>` | 只读查 `origin/main` 缓存冒烟基线 |
| `<py> scripts/smoke_flakes.py --report [--days 7] [--scene ID]` | 偶发台账报告：主线／分支通过率与常见原因（`--backfill` 补录） |
| `<py> scripts/behaviour_rules.py <log> [--explain RULE]` | 通用行为规则扫描（仅报告；复用 `smoke_checks.py`/`demo_digest.py`；`--check-moments` 静态校验 `moments.json`） |
| `<py> scripts/behaviour_diff.py compare <base> <new>` | 对比两版场景行为指纹并过滤种子噪声（存于 `.local/smoke/fingerprints/`） |
| `<py> scripts/night_watch.py [--worktree P] [--compare BASE] [--local-slots N]` | 一条命令巡检全部冒烟场景（及存在时的 `event_matrix.py`），可续跑；`--local-slots N` 让本机并发跑 N 批（`smoke_museum.py`，适合无人用机时段与 Colab 并行加速），产出简短中文 `report.html`（首屏先列退化/修好场景，单种子波动折叠进“可能只是偶然”）与 `report.json` |
| `<py> scripts/preview.py faces\|video <主题> --before-rev REV` | 生成标准改前/改后表情或动作对比页；`video` 给几个 `--view` 时加 `--one-item`，同一片段的几个机位合成一条、只判一次 |
| `<py> scripts/preview.py strip\|video ... --belly 0..1 [--birth <形态>]` | 画怀孕的身体（1 为满孕，与游戏同一套 `pose/Belly`）；配合 `labor`／`boat_labor` 片段画宫缩，`--birth` 画一只新生儿的娩出与落地；`video --sequence labor=7-12,labor=0-4.6,postpartum` 是从阵痛到产后的一整场 |
| `<py> scripts/preview.py inbox video <卡片ID> [--fps 30]` | 重渲染放映室卡片的流畅 MP4（`inbox add --entry`／`moment --decision` 登记时自动渲染，`--no-video` 跳过） |
| `<py> scripts/preview.py inbox add\|remove\|set-by\|prune` / `verdicts` | 管理「待你查看」（prune 移除当前结论为通过的演示／试玩卡片、放映室卡片与全部通过的逐项复审卡；放映室卡片的结论记在卡片自己的编号下；手动试玩卡一律列出，纯观看场景也是（有手动卡的场景按动手场景算，由卡自己的结论验收，不再录演示）；各待审计数在页内随结论每 5 秒自动更新）与读用户裁决 |
| `<py> scripts/demo_record.py` / `demo_digest.py <场景>` | 录交互演示（客户端冻结世界逐 tick 步进，每帧同一时刻渲染，均匀 20 fps）或按 `段:秒` 出诊断摘要 |
| `<py> scripts/film_stages.py <拍摄单.json>` | 按统一拍摄单校验（`check`）、规划固定三脚架、切片并生成「待你查看」页面 |
| `<py> scripts/playtest_list.py` / `feedback_intake.py` | 输出待办试玩清单、生成试玩场「今天要看的」卡片与「生活区」菜单 JSON，及归档试玩日志 |
| `<py> scripts/safe_edit.py replace <文件> <旧> <新>` | 精确单处替换，保换行与 UTF-8 |
| `<py> scripts/check_doc_refs.py --check [文件...]` | 查文档死链、锚点、Java 名与场景号 |
| `<py> scripts/build_museum_full.py --install` / `check_museum_pack.py` | 重建试玩场或离线核对数据包 |
| `<py> scripts/build_script_index.py [--check]` | 重建或校验本页底部脚本索引 |

## 包生命周期与门禁

- `pkg.py` 维护本机 `.local/pkg/active.json` 防止并行包按声明 `--files` 重叠，并按 `scripts/hot_layers.json` 提示热点共用层冲突：`start` 若发现 `--files` 覆盖了另一个活跃包已声明或其分支已改动的热点文件，点名持有者拒绝，传 `--overlap-ok` 即可并行（见 [lead.md](../docs/roles/lead.md#高效治理原则)）；`land` 须在主检出执行，合入 `origin/main` 时对 `export.OUTPUTS` 冲突自动重导，印记冲突取 `origin/main` 一侧；`land` 复用按 git tree 哈希缓存的门禁结果，主线仅改不相交文件时跳过已过的慢门禁由远端 Build 证明，跑 `export.py --check --allow-stale`（输出未变的 `STALE` 留给每日 `--verify --stale --jobs 3`，`MODIFIED` 或破损项照旧阻断），推送与下载遇到断网自动重试。
- `gates.py` 统一管理 `land`、`ci` 与 `both` 门禁（干净树通过即按 `HEAD^{tree}` 缓存，默认增量 `javac` 无 `--full`）；`export-check` 的触发除手列路径外还取各印记记录的输入文件；`doc-refs` 每次 land 按整棵树跑（约 1.5 秒）；`test_*.py` 按主体触发，仅在 CI 稀疏检出验证过的测试入 `PY_TEST_CI`。
- `busy.py` 统一判断用户是否在玩（LabPlayer、League of Legends／LeagueClient、`.local/tools/game.flag`），`javac_serial.py`、`gates.py`、`smoke_museum.py`、`colab_smoke.py`、`export.py` 与 `preview.py`（`video`／`inbox video`）据此自动在 Colab 与本机之间切换（本机退回为 4 线程最低优先级单任务，空闲时最多 3 编译并发）；`agent_guard.py` 拦违规工具调用；`safe_edit.py` 替 `sed` 避免坏换行/编码；运行包经 `pkg.py runtime --local`（或 CI `pkg.py runtime`）安装，客户端开着先准备好、关游戏即切换。
- `braid-sweep` 门禁在 `yukkuri/marisa.json`、`yukkuri_presentation/motion_corrections.json`、`yukkuri_presentation/placement_fit.json`、`scripts/motion_braid_sweep.py` 或生成的 `src/main/resources/data/mcyukkuri/braid_sweep.json` 变动时跑 `<py> scripts/motion_braid_sweep.py --check`；`export.py` 的 `braid-sweep` 家族同样声明该产物，冲突时自动重导。

## 导出与指纹

- `export.py` 按依赖序导出；独立包只改 `art/registry/{runtime,catalog}/` 分片，`--registries` 重建总表，`--register` 原子写认可指纹到 `standards/yukkuri-library/provenance/selections/`。
- `export.py --check` 按 `art/registry/stamps/` 比对代码、输入、运行时追踪读取集（`scripts/export_trace/`）、上游输出与产物哈希；落地须跑全量 `--check`（`--changed` 漏纯改代码提交），漂移用 `--verify` 刷新。
- `runtime_model_fingerprint.py` 与 `asset_export_checks.py` 容忍 LF/CRLF 而不忽略内容变化；受跟踪文本均写 UTF-8 + LF。标准库制作脚本留 `standards/yukkuri-library/`（[制作约定](../standards/yukkuri-library/AGENTS.md)）。
- 动作编译缓存在主检出 `.local/cache/motion-compile/`，各工作树共用，可随时删除；动作总导出、`lore/author.py --family` 与侧面轮廓按模型分 4 个进程计算（总导出可用 `--jobs` 改）；按片段失效：每个片段的键含配方项及其依赖、模型与位置适配、表情文件名，以及它实际用到的编译代码（该片段的姿态函数源码、共享辅助函数，戴帽片段含 `hat.py`、辫子片段含 `braid_keys.py`、水生片段含 `aquatic_tools.py` 与 `braid_keys.py`），改一个片段只重编它，不符即重编，`--check` 仍核对完整输出哈希。

## 冒烟与已知问题台账

- 冒烟只作自查不算验收；默认走 Colab，本机 `smoke_museum.py` 与截图共用 `headless_server.py`、用户客户端避让、全机名额（`smoke_slots.py`）与 F: <50 GB 清理（`smoke_prune.py` 保留文档/活跃包引用的目录）。
- Colab 冒烟结果下载到主检出 `.local/smoke/colab-<时间戳>-<随机后缀>/`：`results.json`、`colab_meta.json`、`checks/*.checks.json`、`checks/*.behaviour.json`、`checks/*.fingerprint.json`、`smoke_stdout.txt` 与失败场景去 `[trace]` 的日志；服务端退出（崩溃）或有场景失败时另附本任务写入的崩溃报告 `failed/crash-*.txt`，不回传完整 trace。
- 通用行为规则与版本行为对比（均仅报告不拦截合入）：`smoke_checks.report_log` 同场输出 `behaviour.json`（`behaviour_rules.py`，复用 `smoke_checks.py` 与 `demo_digest.py` 规则并读运行副本 `presentation_fit.json`/`moments.json`，`--explain RULE` 查说明）与 `fingerprint.json`（`behaviour_diff.py`，按提交存入主检出 `.local/smoke/fingerprints/<commit>.json`，`compare <base> <new>` 过滤种子噪声后按严重度列出变动场景、一句说明与可见 tick）；冒烟结果表附 `rules=<n>`。全量场景可按场景子集分片并发跑在 Colab 热池 4 台 `highmem` 机器上。
- 每场校验场景期望、命运门槛（`smoke_fate.py`／`smoke_checks.py`、`allow_fate` 例外）与已校准 `GATING_CHECKS`（`ORPHAN`、`SPAWN`；其余与 `smoke.end` 只报告，回归在 `scripts/fixtures/timeline/`），运行前告警相对 `origin/main` 放宽的期望。
- 两层（`smoke_tiers.py`）：FLOOR 包括命运门槛、空日志、`ORPHAN`／`SPAWN` 与场景已启用的 `FATE`／`LEDGER`／`PROGRESS`。PATH 是场景自己的期望（`expect`／`forbid`／`verify`／`END` 路径），`expect` 条目可用 `AnyOf(...)` 表示多种合法结局。PATH 失败才自动换种子重跑，2 次通过标 `FLAKY`，累计 2 次失败且主线同样失败标 `MAIN-FLAKY(过/次)`（见下）。单场景至多 3 次，显式 `--repeat` 与基线补跑不自动重跑。其余按 `scripts/smoke_known.json` 标 `KNOWN(<id>)` 或 `NEW`，FLOOR 失败只会有这两种标签。默认有 `NEW` 才因场景失败退出非零，`--strict` 对任意失败运行退出非零。
- 偶发台账：每次冒烟（本机在写结果时，Colab 在 `colab_smoke.py` 收到结果时，并在本地重判标签）往主检出 `.local/smoke/flake-ledger.jsonl` 追加每个场景一行（时间、场景、提交、来源树、种子、是否通过、失败层、规范化原因、结果路径）。`<py> scripts/smoke_flakes.py --backfill [--days 14]` 补录 `.local/smoke/{colab-*,instance-*}/results.json` 与 `results/*.json`；`--report [--days 7] [--scene ID]` 按场景列主线提交（`origin/main` 的祖先）与分支提交的通过率及最常见原因，最差在前。`MAIN-FLAKY` 的判据：主线近 7 天在同一规范化原因上失败过，通过率低于 90% 且不少于 3 次；以 `origin/main` 的本地引用为准，先 `git fetch`。`smoke_baseline.py --lookup` 仍可只读查缓存基线。
- 事件矩阵三条常用命令（与 `night_watch.py` 共用同口径 `judge_version=3`，`<80%` 精确率原因仅写入 `hints`）：
  - 全量：`<py> scripts/event_matrix.py --colab --machine l4 --shards 4 --preset full --seed 20261226 --out <输出目录>`（可加 `--compare <旧JSON> <新JSON> --compare-out <差异JSON>`）
  - 快速：`<py> scripts/event_matrix.py --colab --machine highmem --shards 1 --preset smoke --seed 20261226 --out <输出目录>`
  - 单格复跑：`<py> scripts/event_matrix.py --cell <格ID> --moment <情境> --event <事件> --body <体型> --seed 20261226 --out <输出目录>`（单格亦可用 `--rescore <旧JSON> --out <目录>` 按新判据重评）

## Colab 热池

- `colab_smoke.py`、`colab_capture.py` 与 `colab_run.py` 共用 `colab_pool.py` 热池（主检出 `.local/colab-pool/`），仅传已提交 `git bundle`（以 `origin/*` 上最新的祖先提交为基准，不上传 GitHub 已有的分支提交）、不传凭据，自动屏蔽 CLI 更新提示刷屏。
- 本机用户正在游玩或资源吃紧时，重活交给 `<py> scripts/colab_run.py --worktree <工作树> [--machine highmem|t4|l4] [--get PATH ...] [--put PATH ...] -- <命令>`（默认 `highmem` 不占 GPU 槽，只按命令所需按需扩展完整检出、Python 包、Node、`junit` jar、`ffmpeg`/CJK 字体或 `puppeteer-core`+Chrome）：统一导出与 `--verify`（含 `motion-corrections` 重算，改动过的受跟踪文件与印记仅在工作树 `HEAD` 未变且干净时回写；`.local/cache/motion-compile` 留在 VM 上复用）、门禁 `gates.py --changed <base>`（含 `javac`、单测、演出检查与 `export-check`），以及预览视频渲染（`preview.py video|collection` 与无窗口 Linux Chrome 驱动的 `player_video.mjs` / `preview.py inbox video`，成片落回主检出 `.local/previews/<主题>/`），退出码原样透传远端命令。
- 演示场景的 `demo_track` 按解除定身后的 tick 和演员标签切换首个跟拍机位，第二机位继续跟随第二主角。捕食场景需要录到脱险后的反应时，可用 `demo_ticks` 指定跨段的录制时长，仍保留击杀收尾和 `demo_stop`。
- 冒烟默认走 `highmem`（约 0.26 CU/hr，从不占 GPU 槽，显式 `--machine l4|t4` 仍可用）；截图默认 `l4`（每机限 1 路并探远端 `capture.lock`，拒退回 `llvmpipe`）；录像默认 `auto`（优先复用热 `l4`/`t4`，被拒按 `l4 -> t4 -> highmem` 指数退避降级；单台 L4 支持 2 路独立 Xvfb `:99`/`:100` 隔离录像）。
- 补录缺失纯演出录像用一条命令 `<py> scripts/colab_capture.py demo --from-demo-needed` 自动分片并发（默认最多 4 路）；录像跳过无用 readout、复用单客户端批次、仅按场景声明的 `demo_stop` 或既有捕食收尾提前停录（其余完整录制窗口）、管道直编码并逐场实时发布（含 `colab_meta.json`、`digest` 与待看页登记），失败场次自动重试一次并按名汇总报错。
- 手上动作、轮盘一类要从玩家眼里看的场景加 `demo --view first`：屏幕前的玩家就是场景里的主人，脚本的转头、走动和点击变成真的转身、按键与轮盘，手臂、手里的个体和屏幕下方的提示都录进去；转身、对准和选轮盘要一秒多，场景脚本里两步之间留够时间。
- 独立看门狗在空闲超时后自动停机（highmem 60 分钟：闲置一小时约 0.26 CU，冷启动让等候的代理多等约 6.5 分钟；T4/L4 12 分钟）；热池按机器类型设并发上限（highmem 4、T4 2、L4 3），池内旧 runner 由 `colab_pool.py` 原地热更新，不误杀在跑会话。
- 远端任务启动前 Colab CLI 失败（建机／装机、runner／job／bundle／种子上传、启动：非零退出、超时、SSL／连接错误），或结果回传在分块重试后仍失败，均按“Colab 不可用”处理，`colab_smoke.py` 打印 `COLAB_UNAVAILABLE:`，`pkg.py land` 据此退回本机冒烟；已跑完且退出非零的远端冒烟、场景失败与本地代码错误仍是普通失败，不会本机重跑掩盖。
- 产物回传按 8 MiB 分块下载并逐块校验 sha256，每块超时由块大小与本次实测吞吐算出、最多重试 3 次；回传期间任务仍占着槽位，看门狗不会闲置停机，并每 4 分钟执行一个空 cell，防止 Colab 按内核空闲回收会话；最终仍失败时任务目录保留在 VM 上直到闲置停机，可用 `colab download` 手工取回。

## 预览与待你查看

- `preview.py` 生成专项页到主检出 `.local/previews/<主题>/`，`build_preview_hub.py` 与 `asset_index.py` 生成百科工作台，`serve_review.py --port 8767`（或 `打开待你查看.cmd` -> `start_review.ps1`／`stop_review.ps1`）提供本机服务（见[预览说明](../preview/README.md)）。
- 放映室视频：`scripts/player_video.mjs` 用无窗口 Chrome（`puppeteer-core` 在共用的 `.local/tools/player-render/`，`npm install puppeteer-core` 装一次，用本机已装 Chrome，不下载 Chromium）加载 `player.html?entry=…&record=1`，按固定帧时刻调 `window.__record.seek(t)`（播放页确定性定格，不靠 rAF 时钟）逐帧截图并经管道交给本地 ffmpeg，编成 30 fps 恒定帧率 H.264 `yuv420p` `+faststart` MP4，并按播放页实际规则混入条目的台词配音。进程均为低于正常优先级，写到 `.local/previews/player-video/<条目>.mp4`；卡片先显示该视频，旁边链接「在 3D 放映室打开」进交互播放页。渲染读 `MCYUKKURI_PLAYER_BASE`（默认 `REVIEW_BASE`）所指服务的播放页，所以该服务须已含这版 `player.js`。`serve_review.py` 对 JSON／JS／HTML／CSS 在客户端接受时 gzip（按 mtime 缓存，媒体 Range 不受影响），`entries.json` 不再每次开页传 21 MB。
- 卡片负责的模型与推理强度：`preview.py inbox add --by "<模型> · <推理强度>"`（如 `"Gemini neon · xhigh"`）存入条目并在卡片标题下渲染 `负责：<by>`；`--kind art`、`--kind review` 及归为美术的 `--look-only` 卡片必填，`motion`／`playtest`／`decision` 可选，旧卡无此字段照旧渲染。`preview.py` 的 `faces|video --by`（登记到收件箱时）与 `face_part_impact.py --preview --by` 透传到卡片；`inbox set-by <id> <by>` 给已有卡片补写或改正这一行。
- 表情/动作对比页须由 `preview.py faces|video` 生成，`inbox add` 拒收缺生成器 `<meta>` 的手写页；每个对照项自带 `<主题>.<编号>` 裁决控件，问题在控件上方（`--append` 续编号，`--verdict-item` 按并列形态逐项列出），收件箱据此把该页折叠为逐项合集卡，全部通过才由 `inbox prune` 移除；`demo-*` 录像折叠为「动作待审合集」卡，纯观看场景通过即按试玩通过处置。
- 实时 3D 与几何检查经 `pose_check.py`／`pose_client.*`／`pose_worker.cjs` 调共享 Java 核心（[姿态检查接口](../src/main/java/io/github/longshou/mcyukkuri/pose/check/README.md)）；`capture_museum.py` 与 `capture_review.py` 仅作自查不进收件箱。

## 试玩场生成

- 根目录 `启动动作博物馆.cmd` 调 `launch_museum.ps1`：缺失或过期时经 `build_museum_full.py --install` 整库重建 `.local/experimental-map/museum`，开场前用 `playtest_list.py` 刷游戏内菜单（`playtest.json` 只留待看页未通过的试玩卡即「今天要看的」，`scenes.json` 只留四个「生活区」；审阅页 `/playtest` 仍走 `menu_payload()` 默认模式；其余场景仍留在世界里，用 `/yukkuri go <编号>` 直达）。
- 根目录 `启动动作博物馆（调试录像）.cmd` 同脚本传 `-DebugRecord`，默认开启调试录像（`trace.jsonl`、`client.jsonl`、`stdout.log`、`stderr.log`、`client.jfr`、`session.txt`），总量限 2 GiB 按最旧清理；代理找上一局用 `<py> scripts/debug_session.py latest`（目录 `.local/experimental-map/play-museum/debug-sessions/<时间>/`）。
- 地形在 `museum_fields.py`（加工所见 `museum_plant_slice.py`），场景拆在 `scripts/museum_scenarios_parts/` 经 `museum_scenarios.py` 暴露，词汇在 `museum_dsl.py`，动作目录读 `viewer_catalog.json`（`museum_actions.py`）。
- 编号记 `museum_scene_numbers.json` 只按场地末尾追加；`museum_scenarios.py` 与 `check_museum_pack.py` 离线核对编号、命令树与观察点。

## 脚本索引

由 `<py> scripts/build_script_index.py` 自动生成（`gates.py` `script-index` 校验）。子目录：`export_trace/`、`fixtures/`、`museum_scenarios_parts/`、`settlement_site_preview/`。

<!-- script-index:begin -->
### 包管理、门禁与工具

|脚本|说明|
|---|---|
|`agent_guard.py`|Tool-call guard for repository agents…|
|`apply_scene_lines.py`|Apply reviewed scene chapter JSON files…|
|`behaviour_diff.py`|Compare scene behaviour fingerprints…|
|`behaviour_rules.py`|General behaviour-rule checker over…|
|`build_script_index.py`|Generate or verify the script index…|
|`busy.py`|One place to ask whether the user is…|
|`debug_session.py`|Prepare, prune, and locate per-session…|
|`event_matrix.py`|Pairwise event x moment x body headless…|
|`event_matrix_judge.py`|Judge, compare, and summarize…|
|`film_stages.py`|Shot-sheet validation, fixed-tripod…|
|`gates.py`|One table of the checks a change must pass…|
|`hair_swatches.py`|The swatches of the fine hair and…|
|`hand_timeline.py`|What a body in the hand shows, tick by…|
|`javac_check.sh`|Compile src/main/java with javac…|
|`javac_serial.py`|Run scripts/javac_check.sh for one…|
|`jfr_summary.py`|Summarize a client JFR profile from the…|
|`life_census.py`|The census of a long life-area run…|
|`life_record.py`|Record everything that happened and…|
|`night_watch.py`|One command that watches over all museum…|
|`package_ci_runtime.py`|Split a built CI jar into small compiled…|
|`pet_interaction_map.py`|Live pet-interaction map extractor…|
|`pkg.py`|Package lifecycle for the lead…|
|`playtest_marks.py`|List, inspect, and archive playtest…|
|`safe_edit.py`|Replace one exact occurrence in a file…|
|`scene_script.py`|Print what a scene shows as a script to…|
|`update_museum_runtime.py`|Install a local or CI runtime for this…|
|`voice_bank.py`|Compact agent-native Yukkuri voice bank…|
|`voice_chapters.py`|Lean voicing and orphan-clip pruning for…|
|`wild_review.py`|Judge acts, floats, sinks and twitches…|

### 统一导出与资源生成

|脚本|说明|
|---|---|
|`aquestalk_manifest.py`|Load and save the per-species AquesTalk…|
|`aquestalk_prosody.py`|Native AquesTalk1 #> emotion prosody…|
|`asset_export_checks.py`|Read-only, newline-compatible checks for…|
|`build_aquestalk_dialogue.py`|Build native Japanese lines through…|
|`build_art_catalog.py`|Build art/CATALOG.md from tracked files…|
|`build_ecology_audio.py`|Build two original, wordless yukkuri…|
|`build_lore_wiki.py`|Build the local text wiki…|
|`build_speech_scenes.py`|Generate docs/SPEECH_SCENES.md from…|
|`build_speech_tiers.py`|Generate art/dialogue/speech-tiers.json…|
|`catalogue_hakkei_dialogue.py`|Read original Hakkei U CSVs, preserve…|
|`daily_diverse_lines.py`|High-frequency daily dialogue lines with…|
|`export.py`|Declared asset export pipeline.|
|`export_accessories.py`|Write every form's detached accessory…|
|`export_adult_states.py`|Export the selected adult-state…|
|`export_alice_appearance.py`|Refresh Alice's selected atlases after…|
|`export_badges.py`|Export posed accessory attachment…|
|`export_bean_assets.py`|Rebuild only the two bean selections…|
|`export_body_geometry.py`|The one table of every body model's shape…|
|`export_dialogue.py`|Export reviewed native lines, locale…|
|`export_ecology_expressions.py`|Export approved runtime faces without…|
|`export_factory_art.py`|Build and verify the automated…|
|`export_family_assets.py`|Export the selected stem/growth recipe…|
|`export_hat_damage.py`|Export the accessory damage presentation…|
|`export_hat_interactions.py`|Derive removable-hat motion scales and…|
|`export_house_assets.py`|Export editable native house/care draft…|
|`export_house_carry_motion.py`|Locally rebake the house grip curves and…|
|`export_house_face_motion.py`|Adapt only the two currently selected…|
|`export_human_world.py`|Build original human-world assets and…|
|`export_item_icons.py`|Ship the inventory icons of the items…|
|`export_living_assets.py`|Export P1/P2 native block/item geometry…|
|`export_marisa_deficient_rounded.py`|Rebuild only sparse/uneven-face Marisa…|
|`export_moments.py`|Export presentation rows, the face hold…|
|`export_motion_corrections.py`|Compile selected motion overrides, the…|
|`export_peripheral_assets.py`|Export the authorized R2.3 integration…|
|`export_pet_goods_icons.py`|Ship the pet-care goods icons…|
|`export_placement_fit.cjs`|Export the placement fit…|
|`export_predator_assets.py`|Export the two selected predator models…|
|`export_predator_language.py`|Merge only predator-owned language keys…|
|`export_rare_forms.py`|Select the rare forms into the game…|
|`export_registry.py`|Per-entry registry sources…|
|`export_reimu_deficient_rounded.py`|Rebuild sparse and uneven-face Reimu…|
|`export_rounded_attachments.py`|Derive badge and stem mounts from the…|
|`export_rounded_runtime.py`|Select the rounded library bodies for…|
|`export_runtime_models.py`|Export static model/rig data and a…|
|`export_stamps.py`|Per-family export stamps built on…|
|`export_subspecies.py`|Refresh the bean forms' face atlases…|
|`export_subspecies_wounds.cjs`|Wound adapter for only the separately…|
|`export_supply_icons.py`|Ship the five care-supply item sprites…|
|`export_wound_surfaces.cjs`|Runtime adapter: selected R3.1 union…|
|`facility_outline.py`|Coarse per-cell selection silhouettes of…|
|`furniture_placement.py`|Shared joined block states for authored…|
|`motion_braid_sweep.py`|Write the captain-relative Marisa braid…|
|`motion_compile_cache.py`|Disposable content-addressed motion…|
|`motion_diff.py`|Exact per-clip diff of the exported…|
|`motion_gate.py`|Hard authored-body checks on exported…|
|`motion_layout.py`|Stable line layout for…|
|`myon_speech_lines.py`|Myon (Youmu) full speech library and the…|
|`placement_fit.py`|Splice the placement fit into a runtime…|
|`rounded_wound_surface.cjs`|Continuous rounded skin adapter.|
|`runtime_animation.py`|Numeric rig sampling and long-hair…|
|`runtime_face_library.py`|Approved face selection, shared by the…|
|`runtime_house_face.py`|Fit house walking facial anchors to…|
|`runtime_house_interactions.py`|Bake house-only bow, short-lock grip and…|
|`runtime_model_fingerprint.py`|Compare recorded model hashes across…|
|`runtime_preview.py`|Write the browser preview data of the…|
|`runtime_waddle.py`|Retarget ordinary walking to the…|
|`social_diverse_lines.py`|Stage-3 multi-axis social, family…|

### 静态检查与资产索引

|脚本|说明|
|---|---|
|`asset_index.py`|The asset index: every face, clip…|
|`check_architecture.py`|Read-only advisory Java architecture…|
|`check_dialogue_live.py`|Find dead dialogue events and verify…|
|`check_doc_refs.py`|Read-only dead-reference checks for the…|
|`check_face_layers.py`|Read-only lint: no two face slots may…|
|`check_face_parts.py`|Read-only lint: enforce the unified…|
|`check_museum_pack.py`|Offline cross-check of the playground…|
|`check_pose_consumers.cjs`|Compare the migrated consumers with a…|
|`check_pose_consumers.py`|Compare authoring pose consumers against…|
|`check_presentation.py`|The one presentation checker…|
|`check_prop_meshes.py`|Read-only lint for baked prop meshes…|
|`check_render_orientation.cjs`|Check the offline camera against a…|
|`check_speech_corpus.py`|Validate the axis-split authoring corpus…|
|`check_todo.py`|Format and hygiene gate for docs/TODO.md.|
|`face_catalog_data.py`|Data side of the presentation scans…|
|`face_part_impact.py`|Usage map and blast radius of a face…|
|`face_usage.py`|Source-level emitted face coverage…|
|`presentation_atoms_data.py`|Forms and capability groups of the…|
|`presentation_fit.py`|The classification layer of assembled…|
|`verify_placement_fit.cjs`|Placement fit regression and previews.|

### 冒烟、时间线与 Colab

|脚本|说明|
|---|---|
|`colab_capture.py`|Run hidden-client museum captures and…|
|`colab_pool.py`|Warm shared Google Colab VM pool for…|
|`colab_run.py`|Run one repository command of a…|
|`colab_smoke.py`|Run headless museum smoke on the shared…|
|`feedback_intake.py`|Feedback intake: copy a museum session's…|
|`headless_server.py`|Headless NeoForge server launcher…|
|`playtest_list.py`|Map current TODO items to museum scenes…|
|`replay_compare.py`|Compare ordered INFO gameplay lines from…|
|`smoke_baseline.py`|Fill the smoke baseline of the current…|
|`smoke_checks.py`|Smoke fate gate and ten-check timeline…|
|`smoke_expect.py`|Expectation entries of a scene's…|
|`smoke_fate.py`|Compatibility entry point for the…|
|`smoke_flakes.py`|The flake ledger: one line per scene run…|
|`smoke_known.py`|The known-issue ledger of the smoke runs…|
|`smoke_museum.py`|Run museum scene smoke expectations and…|
|`smoke_prune.py`|Delete old smoke instances and capture…|
|`smoke_slots.py`|Machine-wide queue for smoke servers and…|
|`smoke_tiers.py`|The two tiers of a smoke run and what…|
|`timeline.py`|Parse [trace] logs and pose JSONL into…|

### 截图、录像、姿态与预览

|脚本|说明|
|---|---|
|`build_player_entries.py`|Build live player entries from packaged…|
|`build_preview_hub.py`|Build the live preview Wiki workbench…|
|`build_preview_library.py`|Index gameplay previews, named item…|
|`build_preview_props.py`|Render current care props from packaged…|
|`build_review_catalog.py`|Index current packaged models and audio…|
|`build_rounded_preview.py`|Build the file-openable view of selected…|
|`build_wiki_pages.py`|Generate the static Wiki-style preview…|
|`capture_museum.py`|Capture museum scenes in a hidden client…|
|`capture_readout.py`|Select capture evidence by game time…|
|`capture_review.py`|One-command capture geometry report plus…|
|`demo_digest.py`|Machine digest of a recorded demo for…|
|`demo_record.py`|Auto-record scripted museum demos with…|
|`pose_check.py`|Compile/cache the pure Java pose checker…|
|`pose_client.cjs`|Synchronous callers share one warm…|
|`pose_client.py`|Warm JSON-lines client for…|
|`pose_worker.cjs`|Worker thread bridging Node pose clients…|
|`preview.py`|Offline preview generator and review…|
|`preview_block_model.py`|Adapt native item/block elements to the…|
|`preview_hat_interactions.py`|Review current game geometry through the…|
|`preview_inventory.py`|Read the repository's registration forms…|
|`preview_marisa_deficient.py`|Render and verify the two current…|
|`preview_predators.py`|Build interactive preview and…|
|`preview_subspecies.py`|Render the selected runtime triangles…|
|`render_preview_models.cjs`|Offline thumbnails from the same pose…|
|`render_preview_strip.cjs`|Command-line adapter.|
|`review_models.py`|Resolve packaged review models in the…|
|`review_verdicts.py`|Store the user's preview decisions and…|
|`serve_review.py`|Serve review media, live poses and…|
|`settlement_site_preview.py`|Previews and geometry checks of wild…|
|`start_review.ps1`|Start the local review server…|
|`stop_review.ps1`|Stop the local review server recorded in…|

### 试玩场生成

|脚本|说明|
|---|---|
|`build_museum_full.py`|Build the MCyukkuri playground…|
|`launch_museum.ps1`|Starts the Yukkuri playground…|
|`museum_actions.py`|Read-only action catalogue shared by the…|
|`museum_dsl.py`|Vocabulary of the playground scenarios…|
|`museum_fields.py`|The fields of the playground…|
|`museum_plant_slice.py`|The processing-plant slice for the…|
|`museum_scenarios.py`|Scenarios of the playground…|
|`render_museum_map.py`|Top-down PNG of the playground layout…|

### Wiki 与参考库

|脚本|说明|
|---|---|
|`wiki_assets.py`|The expression / motion / performance…|
|`wiki_ehentai_reference.py`|Archive selected public E-Hentai…|
|`wiki_fandom.py`|Cache yukkuri.fandom.com wiki pages for…|
|`wiki_reference_library.py`|Maintain the wiki manga reference…|

### 单元测试

|脚本|说明|
|---|---|
|`test_agent_guard.py`|Fixture tables for scripts/agent_guard.py…|
|`test_apply_scene_lines.py`|Unit tests for…|
|`test_asset_index.py`|Offline tests of the asset index…|
|`test_behaviour_diff.py`|Unit tests for scripts/behaviour_diff.py.|
|`test_behaviour_rules.py`|Unit tests for…|
|`test_build_lore_wiki.py`|The local text wiki builds without dead…|
|`test_build_script_index.py`|Unit tests and negative controls for…|
|`test_busy.py`|Unit tests for scripts/busy.py playing…|
|`test_capture_readout.py`|Offline unit tests for capture_readout.py…|
|`test_capture_review.py`|Capture review CLI time alignment and…|
|`test_check_todo.py`|Fixture tests for scripts/check_todo.py.|
|`test_colab_capture.py`|colab_capture.py unit tests…|
|`test_colab_pool.py`|colab_pool.py queueing: waiting jobs…|
|`test_colab_run.py`|Unit tests for colab_run.py and the…|
|`test_debug_session.py`|Unit tests for debug_session.py session…|
|`test_demo_digest.py`|Offline unit tests for demo_digest.py…|
|`test_demo_record.py`|Offline unit tests for demo_record.py…|
|`test_event_matrix.py`|Unit tests for event_matrix.py and…|
|`test_export.py`|Pipeline negative controls and a real…|
|`test_expression_geometry.py`|Expression geometry-offset contract…|
|`test_face_layers.py`|Negative and positive tests for…|
|`test_face_part_impact.py`|Tests for scripts/face_part_impact.py…|
|`test_face_parts.py`|Negative-control unit tests for…|
|`test_film_stages.py`|Unit tests for scripts/film_stages.py.|
|`test_gates.py`|gates.py: trigger matching, land/ci…|
|`test_hand_timeline.py`|Unit tests for scripts/hand_timeline.py…|
|`test_library_validation.py`|Negative controls for the rounded source…|
|`test_life_record.py`|Unit tests for scripts/life_record.py…|
|`test_moments.py`|Negative reference checks…|
|`test_motion_compile_cache.py`|Motion cache negative controls and…|
|`test_motion_diff.py`|Exact motion diff and splice tests…|
|`test_museum_scenarios.py`|Deliberate-break log fixtures for museum…|
|`test_night_watch.py`|Unit tests for scripts/night_watch.py.|
|`test_pkg.py`|pkg.py local package registry and…|
|`test_player.py`|Headless live player checks.|
|`test_player_video.py`|Offline checks of the 放映室 video…|
|`test_playtest_list.py`|The playtest list: appearance items stay…|
|`test_playtest_marks.py`|Unit tests for scripts/playtest_marks.py.|
|`test_presentation.py`|Negative and positive fixture tests for…|
|`test_preview.py`|Offline CLI boundary checks…|
|`test_preview_hub.py`|Offline tests and negative controls for…|
|`test_prop_mesh_lint.py`|Negative and positive fixture tests for…|
|`test_serve_review.py`|The review server's live playtest list…|
|`test_smoke_end_post.py`|Deliberate-break fixtures for the END…|
|`test_smoke_expect.py`|AnyOf: one expectation entry satisfied…|
|`test_smoke_flakes.py`|The flake ledger: reason normalization…|
|`test_smoke_known.py`|Deliberate fixtures for the known-issue…|
|`test_smoke_prune.py`|Unit tests for scripts/smoke_prune.py…|
|`test_smoke_tiers.py`|The two tiers of a smoke run…|
|`test_update_museum_runtime.py`|Unit tests for update_museum_runtime.py…|
|`test_wiki_fandom.py`|Offline regressions for fandom cache…|
|`test_wild_review.py`|Unit tests for scripts/wild_review.py…|
<!-- script-index:end -->
