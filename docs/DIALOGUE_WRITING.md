# 台词写作与配音技能

为目标场景新增、改写并配音台词的操作指南。用语红线、八种族口吻与多维标签口径见 [油库里用语与演出台词规范](DIALOGUE_STYLE.md)，不在此重复抄录。

## 1. 按目标场景读 Wiki

1. 先核对 [术语表](../wiki/glossary.md) 与 [设定差异](../wiki/hakkei-reference/lore/conflicts.md)，避开东方原作超自然借词与已被项目否决的设定。
2. 按场景归属读对应专题：[生活专题总表](../wiki/life-settings-coverage.md)（如 [宠物生活与襁褓](../wiki/pet-life.md)、[野外与交互](../wiki/wild-life.md)、[城市边缘生活](../wiki/city-life.md)、[金银章系统参考](../wiki/badges.md)、[人类世界](../wiki/hakkei-reference/world/human-world.md)），并查 [生活情景](../wiki/hakkei-reference/world/events.md) 与 [作品事件](../wiki/hakkei-reference/events/special-events.md) 了解行为起因与反应对象。
3. 再读 [对白总览](../wiki/hakkei-reference/dialogue/README.md) 下的 [通用短语](../wiki/hakkei-reference/dialogue/common-phrases.md)、[种族口吻](../wiki/hakkei-reference/dialogue/species-variants.md)、[成长与语言](../wiki/hakkei-reference/dialogue/growth-stages.md)、[场景例句](../wiki/hakkei-reference/dialogue/scene-lines.md) 与 [作品对白证据](../wiki/hakkei-reference/dialogue/evidence.md)，确定说话者的称呼、拟人词、幼语近音词形和真实意图。
4. 写／改／审台词前配合技能 [yukkuri-voice](../.agents/skills/yukkuri-voice/SKILL.md)，运行 `<py> scripts/voice_bank.py --query --species <种> --identity <身份> --stage <阶段>` 从 [分阶段语气库](../art/dialogue/voice-bank/README.md) 拉取实证原句、反例与对比，完稿后运行 `--lint` 自检。

## 2. 台词文件组织与选句链

- **制作源（`art/dialogue/`）**，详述见 [对白接入说明](../art/dialogue/README.md) 与 [分轴语料库](../art/dialogue/corpus/README.md)：
  - `art/dialogue/runtime-lines.json`：八景原版选用句与早期项目原创句（`species-original.json` 存早期逐种族原创源）。
  - `art/dialogue/speech-tiers.json`：手工维护的多成长阶段、多性格分支、分种族台词；**禁止用 `scripts/build_speech_tiers.py` 覆盖重建**。
  - `art/dialogue/corpus/`：`common.json`、`species/<id>.json`、`stage.json`、`special.json` 与 `situation.json`。`situation.json` 的 `events[]` 登记全部已有事件，`lines[]` 中带 `"shared_runtime": true` 的共享情境句由导出器直接打包（支持 `{self}`、`{mister}` 占位符，由客户端 `SpeechBubble` 按个体名、成长阶段和是否加「先森」填入）。
- **维度与匹配（`NativeDialogue`、`DialogueStyle`、`YukkuriEntity`）**：
  - 维度：`events`（事件 id）、`species`（8 个基础种族或 `*`）、`age`（`baby` / `juvenile` / `young` / `adult` 或 `*`；`young` 为幼语兼容档，见 [配音说明](../art/audio/aquestalk/README.md)）、`quirk`（妖梦互斥口癖 `miyo` / `kinbao`）、`variant`（性格/情绪/身份分支）。
  - 回退链：`NativeDialogue.choices` 先查 `species/tier/event[/quirk]`；`baby`/`juvenile` 缺句回退 `young`，`young` 缺句回退 `juvenile`，再无则落到 `*/*/event`。`select` 先避开 8 格内邻居刚说过的话和自身最近 16 句，再按 `YukkuriEntity.speechStyleOrder` 生成的偏好链匹配 `variant`。
  - 优先级与插话：`NativeDialogue.priority`（`3–4` 伤痛/惊恐/失去、`2` 演出关键拍、`1` 日常、`0` 闲聊；默认 `1`），由 `SpeechTiming`（自己两句之间的间隔）与 `SpeechTurn`（附近轮流说话）裁定，每只油库里同时最多留一句待说的台词。`3–4` 更高档立刻打断在说的句，不同事件的紧急喊叫无视上一句结束后的间隔当场说出（正在说的另一句紧急喊叫非同刻刚起且只剩 `CRY_WAIT`＝40 刻以内时排在其尾紧接说出；同一紧急事件的重复呼喊仍守完整间隔防刷屏），其余作罢；`2` 等自己的间隔和附近的话说完（附近同时在等的按先问先说；已经排上队的，或调用方自己给了 `2` 的下限的，比原定开口晚了 `MAX_WAIT`、或到所属反应保持期满仍轮不上，就盖过附近的闲谈说出，但不盖过对人说的回答；其余的作罢），对人说的只等自己的间隔（与另一句对人的回答错开）；调用方自己给了 `2` 的下限又不取结果的（当场读返回值的演出拍）不等，当场说或作罢；`0–1` 没有空当就不说。演出拍最多等 110 刻，且随所属反应结束而作废，不补说（排队的紧急喊叫不受普通反应更替、入睡、濒死或逃跑作废）；个体入睡、濒死或拔腿逃跑时，当时在等的普通待说台词作废（逃跑途中才问的照说），因此惊恐/警报拍应标 `3` 以上。要用到结果的调用方经 `speakCueTo(…, outcome)`、`speakResolved` 或 `showWithDeferredLine` 收一次「说了／没说」；对人说的要传听者。没说成与排队都记 `[arbiter] speech lost|queued event= class= by= reason=`（同一事件与原因 200 刻一条），冒烟 `REPORT` 行的 `LOST=` 是没说成的句数。

## 3. 端到端新增或修改台词

1. **对齐代码调用处**：查目标调用点（`YukkuriEntity.speak` / `speakCue` / `showReaction`、`ReactionSpeech`），确认说话者身份、年龄、感知范围（目击或听见才反应）、触发时机与 `NativeDialogue.priority` 档位。
2. **选定写入文件与 ID**：
   - 分种族口吻、妖梦双口癖或成长阶段（`baby`/`juvenile`/`young`/`adult`）差异明显的台词，写进 `art/dialogue/speech-tiers.json`，覆盖对应 7 个普通/8 个基础种族（妖梦 `miyo` 与 `kinbao` 分开写）。ID 形如 `<species>[.<quirk>].<age>.<prefix>_<event>[_<variant>_<n>]`，全局唯一。
   - 通用短句且只靠 `{self}`/`{mister}` 即可区分的，写进 `art/dialogue/corpus/situation.json` 的 `lines[]`（标 `"shared_runtime": true`，`variant` 按需要填），ID 形如 `<event>.<variant>_<tag>`。
   - **所有新增事件都必须在 `situation.json` 的 `events[]` 登记**（`status` 为 `"ready"` 或 `"rule"`，并附有效 `axis_refs`）。**保持目标 JSON 原有缩进和风格，严禁全文件重排格式**。
   - 每句须补齐 `japanese`（`ja`）、`chinese`（`zh`）、`english`（`en`）、`origin: "project-original"` 与 `basis`。
3. **按数值区分 `variant`**：结合 `DialogueStyle.preferences`，为同一事件的不同性格与情绪写有真实差异的台词：`timid`（胆怯/不安/低落）、`cocky`（嚣张自利）、`polite`（敬畏礼貌，高智/耐心宠物或帕秋莉）、`warm`（温厚关爱）、`proud`（喜悦/大胆）、`plain`（缺省平常，在 `speech-tiers.json` 对应 `"plain"`、在 `situation.json` 可省略 `variant`）；必要时加 `pet_` / `stray_` / `wild_` 身份前缀。
4. **AquesTalk1 配音**：
   - 日文台词优先使用平假名与空格断句；若含新汉字，先确认 `scripts/aquestalk_prosody.py` 的 `KANJI_READINGS` 已收录读音（否则补录），并在 `classify_emotion` 核对情绪归类。
   - 将本次新增或改动句子的 ID 列表写入临时文件 `.local/tmp/ids.json`（JSON 字符串数组；若为 `shared_runtime` 行，ID 须展开为 `<line_id>.<species>.<age>`），从工作树根目录带音频依赖路径运行：
     `PYTHONUTF8=1 PYTHONPATH=F:/yukkuri/.local/python-audio <py> scripts/build_aquestalk_dialogue.py --player F:/yukkuri/.local/tools/aquestalk/aquestalkplayer_20250606/aquestalkplayer/AquesTalkPlayer.exe --ids-json .local/tmp/ids.json`
   - 只提交生成的 OGG（`src/main/resources/assets/mcyukkuri/sounds/voice/original/`）、`art/audio/aquestalk/manifest.json` 与 `art/audio/aquestalk/clips/`；WAV 母带留在 `.local/aquestalk-masters/`，不提交。
5. **导出运行资源**：运行 `PYTHONUTF8=1 <py> scripts/export_dialogue.py`，更新 `catalog.json`、`lang/{zh_cn,ja_jp,en_us}.json` 与 `sounds.json`。
6. **只读检查**：
   - `PYTHONUTF8=1 <py> scripts/export_dialogue.py --check`
   - `PYTHONUTF8=1 <py> scripts/check_dialogue_live.py --check`（确认 Java 除 `NativeDialogue` 优先级表外确实能触发所有事件）
   - `PYTHONUTF8=1 <py> scripts/check_speech_corpus.py --check`
   - `PYTHONUTF8=1 <py> scripts/check_doc_refs.py --check <改动过的文档>`
   - 若改动 Java，再跑 `bash scripts/javac_check.sh <工作树>` 与对应场景冒烟。
7. **试听与预览**：
   - 语音试听：不加 `--no-index` 运行 `build_aquestalk_dialogue.py` 后，打开 `art/audio/aquestalk/` 目录下的生成试听页 `index.html` 按事件、种族、档位搜索试听。
   - 演出与节奏预览：见 [演出放映室](../preview/README.md)，运行 `<py> scripts/build_preview_hub.py` 与 `<py> scripts/serve_review.py --port 8767` 后访问 `http://127.0.0.1:8767/.local/previews/`（单项演出用 `preview.py moment <id>`，其中含对白节奏演示）。

## 4. 常见错误

- **称呼与敬语**：指代油库里用「油」、幼体不用书面敬语等红线见[用语规范](DIALOGUE_STYLE.md#2-红线与情境约束)；幼体对人类不用「您」，对人统一称「人类」（口癖可加「先森／先生」），宠物对主人还可用「饲主（先森）」或固定选用的「大哥哥／大姐姐／主人」；敌意称呼分辱骂（`addr_human_hostile_rude`，「粪人类」）与戒备（`addr_human_hostile_wary`）两个事件。
- **赌气／抱怨／拒绝台词过短**：赌气（`sulk`）或抱怨不能只有一个「哼」或单字拟声，要写出符合当下处境与性格的完整心情。
- **自述动作／脸部或乱用人体部位词**：油库里不说自己或同类的动作表情（「鼓腮帮子」「嘟着嘴」「眯起眼」「把脸靠过去」等旁白式描写），也不用它没有的部位词（腮帮、手、胳膊、膝盖、脸颊、胸口、脖子、腿等）；改写为当下的叫声、愿望、斥责或自夸（如「噗咕——」「才不理你」），保留百科既有词（噗咕、小脚脚、彭彭、辫子、帽子、饰品、屁屁、擦擦脸，「盯——」可作拟声保留）。界面旁白提示（如「%s 被野生油库里惹毛了，鼓起了腮帮子。」）不在此限（用户 12-28）。
- **改了日文未重录或漏改映射**：改动 `japanese` 后必须用 `--ids-json` 重跑 `build_aquestalk_dialogue.py` 再导出；新增事件忘记在 `situation.json.events[]` 登记或忘记从 `status/Reactions` 等调用点接回，会导致 `check_speech_corpus.py` 或 `check_dialogue_live.py` 报错。
- **不写恐高或怕坠落（12-28）**：油库里不怕坠落、不恐高；写被举高、悬空、高处台词时改写当下真正介意的事（陌生人抓着、想回亲人身边、爱美矜持、痒等），真实摔落后仍可喊疼。
- **核对从代码出发、不硬借错句**：梳理或修改台词时从代码调用点追到语料，不从台词表反推；缺合适台词保持安静，不硬借语境不符的现成句；映射问题修在共用层，不在单个场景打补丁。
- **打招呼不害羞（用户 12-28）**：没有油库里会因打招呼或被招呼而害羞、难为情或脸红，招呼语本身一定出口；胆怯、戒备、受伤、忙碌或嚣张只体现在音量、距离与句尾态度上，提到小贝比／伴侣／食物须按真实在场条件限定（如 `with_young`）。
