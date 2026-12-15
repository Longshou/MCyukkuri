# 代码实现者

适用于玩法、场景、工具与脚本的实现者；审查者按第 1 节红线审。通用规则见 [AGENTS.md](../../AGENTS.md)。

## 1. 代码架构与红线

- Java 根为 `src/main/java/io/github/longshou/mcyukkuri/`。客户端类只放 `client/`；服务端拥有生态状态和决策，成长、饥饿、繁殖不依赖客户端帧率。
- 组件、保存和事件契约：`YukkuriEntity` 委托 `YukkuriComponents` 登记的组件（`ComponentKey`／`ComponentSpec`，分 EARLY／READY 初始化；一个组件可登记多项存读）。新增组件沿用此方式；领域组件拥有权威数据，状态登记不存副本。拆分保持完整 NBT 路径、类型、写入时机和已有读取条件，`YukkuriVersion` 为 1；`YukkuriVariant` ordinal 只能末尾追加；不考虑旧存档（见 AGENTS.md），不加迁移、占位或补偿层。公共／客户端事件分别接入 `CommonRegistration`、`ClientRegistration`，保留顺序、优先级与取消策略，避免重复订阅。
- `registerGoals` 在父构造期运行，其中赋值的字段不得带初始化器（含 `= null`）；早期构造不得读取未就绪的 variant 或组件。
- 显示只观察实际运行的 Goal，不启动或探测业务。客户端经 `YukkuriView` / `PlacedHatView` 读同步展示数据，不调用服务端组件 getter。
- 行为 ID 使用 `Behaviors`，类型使用 import，避免内联全限定名。`scripts/check_architecture.py --check` 仅为按需只读建议，边界见[脚本说明](../../scripts/README.md)。
- 不写防御性代码：不为代码自身契约排除的状态加空值／范围检查、try/catch、兜底、默认值、重试、标志或“以防万一”分支；不可能的状态让它大声失败；只在真实外部边界（玩家输入、文件、网络、可能确实缺失的 Minecraft 查询）校验。

**架构红线**，命中任何一条退回：(1) `motor/` 之外写位置、速度、朝向或骑乘；(2) 新增预约、租约、席位、票据或 `pending` 桥接状态（`Attempts` 预算与等待动作期限除外）；(3) 失败后原样重试、改记失败分类、同一失败计入两个预算、Blocked 后立刻再 `run` 同一动作、等待—到期—再等待的循环；(4) 为某场景加条件分支，或底座出现 `isAquatic`、`boatHome()!=null` 一类分支，`aquatic/`、`client/aquatic/`、`registry/`、`CommonRegistration` 以外不 import `aquatic.`；(5) 行为或编排里写跳高、时长、曲线、冲量数值（高度距离来自 `BodyAbility`，时长来自物理或 `ClipMarkers`）；(6) 新拒绝原因没有对应手段；(7) 失败时倒放、回座、瞬移或直接改成功状态；(8) 被动时钟移动身体、调用 `run` 或改其他实体状态；(9) 为同一事实新增第二份存储，或客户端自行推导乘员是否在帽里；(10) `motor/geom/` 引用 `net.minecraft.*`；(11) 保留旧路径“以防万一”。

## 2. 演出与试玩场景

- 玩家看得见的瑕疵必须杜绝：穿模、物品凭空消失或出现、瞬移、坠落与溺水、遗弃幼体、卡住不动。挡路不动、能自己行动却等人搬、只因链条需要才动，都是缺陷。
- 表情与简单演出用“基本动作＋表情库”组装，要夸张到玩家看得出，不为简单演出新做片段；高频抖动只用于害怕。配音与台词最后统一补，用户明确要求前不单独开工。

- 每项修复注明场景及应观察的状态／数值；新增或改名的试玩场景在交付时写明所在场地与按钮名。“清空本场地”后重开须恢复实体、账本和地形初态，提供合适群系、真实有限物资和链路阶段读数；场景出错先修场景。清场与场景边界见[功能说明](../features/museum.md#试玩场与动作博物馆)。
- 场景只提供被测行为所需的真实起点，不指定 Goal 或直接完成被测环节，不绕过碰撞、护幼或性格条件。后半段行为可用已有帽船、库存和乘员作为初态，但准备成功不算行为成功；一个场景一条真实路径，按钮名就是玩家看到的内容；参数不同的重复按钮合并，真实路径不同的边界保留。
- 场景、读数和按钮源在 `scripts/museum_*.py`。场景准备命令依赖落地的须在召唤后 2 秒执行（`Scenario(at_spawn=...)` 在召唤同一 tick 执行，只给不需落地的命令，如家）；`/tick` 需等级 3，函数和命令方块仅等级 2；直接 `/function mcylab:scn/<id>` 不清场；每个场景启动先清自己的场地、设声明的时间与天气（未声明为正午、晴），并取消任一场地预定的时间／天气切换，延时改时间或天气只在所属场景窗口内生效；`build_museum_full.py --pack-only --output` 须为 `.local/experimental-map/` 或 `.local/smoke/` 下不存在的新目录。

## 3. 日志留痕

- 改功能同时检查日志：玩家操作、关键链路开始／交接／完成／中断，以及伤病、亲缘、归属、库存的真实变化须有服务端记录；拒绝给实际原因。日志只观察已执行结果，不额外判断、抽签或改变业务。
- 通过统一入口记录品种／类型、实体 ID、UUID、tick、维度和位置；涉及目标、资源、概率时记录身份、前后值、失败条件或已算出的概率，不把尝试写成成功。客户端不重复记服务端业务。
- 关键事件默认 INFO；扫描无候选、持续寻路、每 tick 数值和几何采样不逐次 INFO。重复等待／拒绝按实体与原因限频，连续消耗记阈值、阶段或汇总；详尽采样需显式开关。缓存有界、不进存档，不转储完整 NBT、背包或长路径。
- 公共入口 `status/GameplayLog`：`event(entity, category, message, values...)`（附品种、实体 ID、UUID、tick、维度、位置）、`world(level, ...)`（无存活实体的事务）、`limited`／`worldLimited`（按主体、类别、稳定原因键限频，缓存每桶最多 64 键、不入存档；下次输出带 `suppressed=N`，键不含动态坐标或时间）。跨重载关联用 UUID。
- 稳定前缀按领域划分，如 `[species]` `[body]` `[remains]` `[family]` `[duty]` `[childhood]` `[choreo]` `[approach]` `[care]` `[offering]` `[incident]` `[water]` `[settlement]` `[habitat]` `[meal]` `[needs]` `[interaction]` `[shop]` `[exam]` `[custody]` `[badge]` `[intent]` `[method]` `[action]` `[aquatic]` `[hat]` `[headwear]` `[winter]` `[move]` `[social]` `[wild-event]` `[mind]` `[predator]` `[plant]` `[command]`；新增前缀沿用此命名。默认省略每 tick 的移动、朝向、几何、动画、台词、代谢和寻路节点；接近、预留、获准路线不代表业务完成，初态准备成功不是玩法成功；读档与场景直接写初态不重放历史事务。
- 调试开关默认关闭，用完关闭：`/yukkuri status trace true|false`（细密状态日志）、`debug.entitySaveViews`（完整实体保存视图）、客户端 `render.woundPerfLog`（`[render]` 伤口渲染耗时）、客户端参数 `-Dmcyukkuri.aqdiag=true`（`[hat-input]` 右键输入候选）。
- 排查结合实际运行版本和现场读数；没有日志不等于行为未发生，限频后的沉默或缺日志不能单独证明行为没有发生。实时日志问题统一登记到待办的对应模块。

## 4. 命令与自查

- 自查：`<py> scripts/gates.py --changed origin/main` 按改动路径运行闸门表里的全部适用检查，逐行 `PASS`／`FAIL`，第一个失败即停（`--list` 看整张表，`--dry-run` 只打印命令）；`pkg.py land` 用同一张表。Java 闸门跑 `javac_check.sh`（javac 与纯函数测试，不经 Gradle，不算验收）并走全机队列（`scripts/javac_serial.py`）。纯代码包的稀疏工作树不含 `standards/yukkuri-library/` 的大目录（`body-standard`、`subspecies`、`art/source` 等），用到它们的检查（`face-fit`、部分 python 测试）先运行 `git sparse-checkout disable`。
- 冒烟（默认走 Colab 共享热池）：`<py> scripts/colab_smoke.py [--worktree F:/yukkuri/.worktrees/<分支>] [场景ID ...]` 在远端热机（默认 `auto` 即 `highmem`，不占 GPU 槽；显式 `--machine l4|t4` 仍可用）上运行同一套 `smoke_museum.py`，工作树须已提交，产物落回主检出 `.local/smoke/colab-*/`，热机空闲后自动停机（查看／停机用 `scripts/colab_pool.py status|stop`），细节与费用见[Colab 热池](../../scripts/README.md#colab-热池)。仅在 Colab 不可用（含上传、启动或回传的传输失败，`colab_smoke.py` 打印 `COLAB_UNAVAILABLE:`）或需要 `--compare` 主线基线时退回本机 `<py> scripts/smoke_museum.py [--worktree F:/yukkuri/.worktrees/<分支>] [场景ID ...]`：读主检出已装 CI 运行包，缺失即报错，不跑 Gradle；用户试玩客户端运行时或全机名额（默认 4）占满时排队等待（`--no-wait` 改为拒绝）；不带 `--worktree` 时运行包提交须与当前检出提交一致；产物在主检出 `.local/smoke/`，只查场景初态、链路读数与个体命运（死亡、溺水、窒息、饥饿、同一拒绝反复 400 次以上即失败，场景真实路径内的结局以 `allow_fate` 声明）。`--repeat N` 出各场景通过数，`--compare` 对照主线基线（缓存，只补跑缺的次数），`--layout [场景ID ...]` 改查生成后的世界：每个场景的实体和玩家落点须站在空位与实地上、在本场地内，违例即失败（默认全部场景），细节见[脚本说明](../../scripts/README.md)。
- 截图与录像（默认走 Colab L4 热池）：`<py> scripts/colab_capture.py {capture|demo} [--worktree <工作树>] [--machine {l4,highmem}] ...` 在 Colab L4 上跑隐藏客户端截图与交互录像并落回主检出 `.local/captures/` 或 `.local/previews/`（工作树须已提交、空闲自动停机），细节见[Colab 热池](../../scripts/README.md#colab-热池)。仅在 Colab 不可用时退回本机 `<py> scripts/capture_museum.py --worktree <工作树> <场景>`（同样受本机名额与试玩客户端排队约束）。资源导出脚本多支持 `--check`（按需使用，不作合并门槛）；`scripts/check_museum_pack.py` 只读核对试玩场数据包。
- 冒烟只作试玩前自查，不算验收。次数按[冒烟预算](smoke-approver.md)：默认每场景 1 次、失败过或偶发的链路至多 3 次、整包至多 6 次，超出先申请、经冒烟审核官批准。每次调用要付 3–7 分钟的固定启动（编译、装载、建馆），所以一个包的全部场景（含主线基线补跑）列进同一次调用，不要逐场景分开跑；同一提交的重跑复用已编译的类。冒烟没有固定随机种子，少量次数的差异不作结论；偶发问题的修复是否有效需要与主线同批对照时，申请批准后再跑（`--repeat N --compare`，逐场记录）。
- 冒烟每场景分两层：FLOOR 包括未声明的死亡、溺水、窒息、饥饿，同一拒绝反复至少 400 次，空日志，`ORPHAN`／`SPAWN`，以及由场景启用的 `FATE`／`LEDGER`／`PROGRESS` 门槛。PATH 是场景自己的期望（`expect`、`forbid`、`verify`、有序路径）。每次运行记下失败层，`LAG`、`VANTAGE` 等仍只报告。仅 PATH 失败时，`smoke_museum.py` 自动换新种子重跑（Colab、本机、`pkg.py land` 都一样，复用同一服务器与编译产物），直到 2 次通过或 2 次失败，至多 3 次。自动重跑含在默认预算里。2 次通过标 `FLAKY`，打印失败原因，继续合入。显式 `--repeat N`（含 `--repeat 1`）与基线补跑均按测量执行，不自动重跑。场景有多种合法结局时，用 `AnyOf(模式甲, 模式乙)` 写成一条 `expect`。
- 自动重跑累计 2 次 PATH 失败后，若主线近 7 天内每个规范化失败原因都出现过，且通过率低于 90%、不少于 3 次，标 `MAIN-FLAKY(过/次)`，继续合入并在报告“既有问题”里列出交总负责人。其余按 `scripts/smoke_known.json` 的签名标 `KNOWN(<条目号>)` 或 `NEW`。FLOOR 失败只会是 KNOWN 或 NEW。默认有 NEW 才因场景失败退出非零，`--strict` 对任意失败运行退出非零。KNOWN 修好即删条目，签名与打印的失败行不符时以实际失败行为准。NEW 必须查明，属本包的修好，包外原因清楚且改动小的顺手修好并单列，超出本包的在报告“既有问题”里写场景、现象、日志行、`smoke_flakes.py --report --scene <场景>` 的结果与疑似原因，交总负责人处理。
- 日志与排查：读 `.local/experimental-map/play-museum/process.json` 与同场 `.session.json` 得启动时间、PID、世界；原生日志 `.local/experimental-map/museum/logs/latest.log`、`debug.log`（旧场次查日期归档 `.log.gz`）。版本取 `.session.json` 的 `runtimeConfig.commit/run`，无证据写“版本待核实”；原日志保留。
- SERVER 配置在世界 `serverconfig/`：`mcyukkuri-server.toml`（生活、生态、聚落）、`mcyukkuri-family.toml`（家庭繁殖）、`mcyukkuri-human-world.toml`（人类、商贸、工厂）；分组是键路径的一部分，如 `seasons.biomeSeasons`。

## 5. 工作守则

- 开工前读任务说明。一次做到任务说明的完成标准，不停下提问、确认或给选项；需要选择时取与 AGENTS.md 一致的最简单方案，记在报告的 Decisions 下继续。只在硬阻塞时停（文件或工具缺失、任务说明自相矛盾、范围内修不好的检查失败）；工具或路径问题先用明显的本地变通。
- 范围：只改当前任务需要的内容，不顺手重构、改名或改写文档；完成步骤确实需要的文件都在范围内（记入 Decisions）；要改的文件属于另一个在跑的包（`pkg.py status`）或点名的并行工人时不改，把这一项记为阻塞报告，其余照做。复用最近的实现，保留他人未提交改动，不替别人暂存、提交或丢弃改动；移动文件时更新引用。
- 大类的类注释带 `MAP:` 段、各类内区域前有 `// ==== 区域名 ====` 横幅：先 `grep -n '// ==== '`，只读所需区域；新增或移动区域时同步更新横幅与 MAP。
- 修整类问题：列出到达该行为的所有入口、出口与中断路径（含搬运、自救道具等），说明每条都用上修复；不用改变所有生物的全局绕法（如给方块加路径代价）。写新的选位、选脸、寻路、感知、呼唤、计时一类规则前，先搜同一职责的已有共享能力，在它上面扩展，不在旁边另起一套；报告的 Decisions 写明复用了什么、新增了什么，认为现有能力不行先说明理由。
- 改共用判定（如“是否走失”“是否受保护”“能否打断”）前列出它的全部调用方与写入方，在报告里逐个说明改后含义；只为其中一种用途改语义时，为这一用途拆出新判定，不改变其他调用方的含义，也不往已有判定里叠场景条件。
- 素材：只引用任务说明指定的或当前在用的模型、动作片段、贴图与音频；被替代的旧素材不再引用，不拿旧素材或相近素材顶替缺的素材，缺素材报告阻塞，由调度者开美术包。
- 新常数写明依据，并确认它定义的区间在正常情况下确实关闭。同一问题需要第三次提交时停下，报告测到的问题，不叠补丁。
- 验证方式：先用日志行、个体命运与时间线检查（`observations/checks.json`、timelines）和几何读数（`pose.jsonl`、readout）证明行为，截图受机位限制，只在数据答不了的视觉问题上才录；录下的帧交 Claude Haiku 识图，不自己逐张看；任务说明为白天模式时不识图、不为看画面反复录，把录像或对比页按 [lead.md](lead.md#派活) 演出把关的命令登记给用户。
- 冒烟与验证：冒烟是完成的一部分，只有脚本自己拒绝才算跑不了，并原样报告它的消息。冒烟或截图前先提交并 `git fetch -q origin && git rebase origin/main`。PASS 行不是结论：冒烟已对死亡、溺水、窒息、饥饿与同一拒绝的反复自动判失败，受伤、卡住不动和错配仍要读日志确认被测个体全程的命运。验证器在目标死亡或行为没发生时仍打印 PASS 就是缺陷，在范围内修好。不放宽验证器（`expect`、`forbid`、阈值、时长）；期望确实错了要给证据。`expect`／`forbid` 模式必须匹配代码真实打印的行；改场景保留仍存在行为的全部断言；用场景已提交的期望判定，不用本地包装放宽。检查器要逐项给出被它抓住的故意破坏输入，并写明哪些没查。
- 偶发问题报告通过率而非最好的一次，贴出各次结果；KNOWN 失败仍要按这一条核对，不把偶发当既知。不手工翻基线、不用 20 次对照来判断“是不是我的”：先看 `<py> scripts/smoke_flakes.py --report [--days 7] [--scene ID]`（每次冒烟自动记入主检出 `.local/smoke/flake-ledger.jsonl`，Colab 在回传时入账，`--backfill` 补录旧结果；按场景列主线提交与分支提交的通过率和最常见原因，最差在前），报告仍不能判定时才申请对症的 `--repeat N`（`--compare` 的合并基点基线仍按提交缓存，只补跑缺的次数）。机器空闲时 `smoke_baseline.py` 为当前 `origin/main` 预先补基线；`smoke_baseline.py --lookup <场景> [--rev origin/main]` 只读该提交的缓存基线、不跑。
- 资源：不递归搜索 `.local/`（尤其 `.local/smoke`：几千个实例、几十 GB 日志，一次搜索会跑上一小时拖垮前台）；查日志按结果文件给出的路径读单个文件。后台监视（`tail -f`、轮询循环）收工前必须停掉。同一时间只开一个冒烟或截图服务器；用户的试玩客户端开着或全机名额占满时冒烟与截图自动排队等待，先提交再启动，不必手动重试。长批次前先提交并写好报告，批次逐条命令运行。
- 只报告本次复现的结果：命令、PASS／FAIL 行和证明结果的日志行；没跑的写明。
- 不推送、不合入、不更新运行包、不移动主检出。报告写到 `.local/refactor/reports/<包名>.md`（英文）：提交、检查与结果、Decisions、遗留问题、需要改的待办文字（修复包含一句修法：改在哪一层、怎么改、结果）；修复的提交信息正文同样写明修法；开工前先读待办条目里已记的修法，不重复已失败的做法；最终消息不超过 15 行，最后一行恰为 `STATUS: DONE` 或 `STATUS: BLOCKED: <原因>`。

## 6. 部位占用与物品守恒

- 部位：嘴、每条辫子的辫梢、头顶、帽内与帽檐座位、尾巴（有尾种族）。每个部位同一时刻只用于一种用途，容量由原有的体积、净空和实际负载决定。同一用途可包含多只真实乘员或混合物料。显示、日志与读数只读权威记录的投影。
- 获取前先看部位：已被占用时，新动作先了结原占用（吞下、交给对方、放到地上或放回来源），不叠加、不覆盖。嘴里叼着东西就不能进食或叼另一件，辫子在抓物、托子或划桨时不能接新任务。
- 交接在接触时刻一次完成：来源扣减与目标获得在同一 tick；中间态只能是“在某个部位上”或“在地上、容器里”，玩家能看到物品从哪里到哪里。
- 中断与退路：玩家打断、受伤、死亡或实际拒绝时，放回真实来源，或从接触点放到有承托且无液体的地方。世界拒绝时保持持有并让交接失败。帽船翻覆、搁浅和移除的强制洒落沿用原规则。
- 保存与重载：区块卸载保留占用和乘员，动作回到最后一次已提交的交接点。混合用途优先保留活体乘员，冲突物品在载体身边生成真实掉落物，生成被拒绝时仍保留原物。运输篮等容器沿用同一个体。
- 改动写明占用：涉及这些部位的改动，在报告里列出每个动作前后各部位的占用与权威记录；新增持有状态先用已有的权威，不新开第二份记录。
- 现状：`motor/MouthOccupancy` 持有进食、亲代喂食、清扫、采叶、采粮、迁徙备粮、筑巢和家油搬运的嘴部负载。工具随 `HatCustody`／`PlacedHatEntity` 交接，活体占用来自实际骑乘关系及 `ParentCarry`／`Riders` 的接触记录。
