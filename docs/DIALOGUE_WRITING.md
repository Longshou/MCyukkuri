# 台词写作与配音指南

按**实装场景（章节）**润色、替换、入库并配音台词的流程。用语、红线与八种族口吻见 [用语规范](DIALOGUE_STYLE.md)。

## 1. 文件与选句链

- 制作源：`art/dialogue/speech-tiers.json`（分种族／阶段／口癖，**禁覆盖重建**）、`art/dialogue/runtime-lines.json`（八景原版与早期原创）、`art/dialogue/corpus/situation.json`（`events[]` 登记全部事件，`lines[]` 含 `shared_runtime: true` 共享句，支持 `{self}`、`{mister}`）。
- 维度：`events`、`species`（8 种或 `*`）、`age`（`baby`/`juvenile`/`young`/`adult` 或 `*`）、`quirk`（妖梦 `miyo`/`kinbao`）、`variant`。
- 回退：`NativeDialogue.choices` 先查 `species/tier/event[/quirk]`；`baby`/`juvenile` ⇄ `young`，再落 `*/*/event`。同 `variant` 本种少于 3 句时补入 `*/*/event` 共享句，达到 3 句不再补；同档都新鲜时本种句权重为共享句 2 倍。`select` 避开 8 格内邻居与自身最近 16 句，再按 `speechStyleOrder` 选 `variant`；合脾气的句子不足 3 句时，后面的口吻直到通用句一起参选（合脾气的权重为 3 倍），放肆、戒备、敌视的语气、当下处境（`hurt_bad`、`again`、`to_*`）与演出已定拍的句子不混。
- 优先级（`NativeDialogue.priority`）：`3–4` 伤痛/惊恐/失去（可打断低档；`child_spotted` 可打断 `child_call_tears`）、`2` 演出拍、`1` 日常、`0` 闲聊。每只最多排 1 句待说台词；`LOST=` 统计未说出的句数。

## 2. 按章节重写与入库

1. **查设定与语料**：先读对应[设定卡](../wiki/setting/README.md)、[术语表](../wiki/glossary.md)与 [用语规范](DIALOGUE_STYLE.md)，再运行 `<py> scripts/voice_bank.py --query ...` 查例句；参考 `F:/yukkuri/.local/voice-corpus/scenes/course/<chapter>.json` 与同章旧句。
2. **产出章节 JSON**（一章一文件，存本机 `.local/voice-corpus/scenes/lines/<chapter>.json`，不入库）：含 `chapter`、`title_zh`、`trigger_zh`、`lines[]`、`old[]`（逐条标 `keep|change|replace|drop`）、`code[]`、`gaps[]`。
   - 新句只写此刻必然为真的短句（5–12 字、约 1/3 语尾），`ja` 用带空格假名方便 AquesTalk，补齐 `en` 与 `source_id`。
   - 盲审一遍再通读去重；同一章节里每个可达种族／阶段／口癖须仍能选到合适台词。
3. **检查并写入源表**：
   - 先 `<py> scripts/apply_scene_lines.py --check <chapter.json>...`
   - 通过后去掉 `--check` 写入。新句自动命名 `<species>[.<quirk>].<age>.sc_<event>[_<variant>]_<n>`（共享句入 `situation.json`），`basis` **只写 source id**（严禁把原文、`source_zh` 或本机路径写入公开仓库）；非 `keep` 旧句自动删除；缺裁决、丢覆盖、未知 `variant`、触禁词时整批拒收且不改文件。
   - **严禁全文件重排 `situation.json`**。

## 3. 精简配音、导出与自检

1. **配音与清理废音**（只合成新增或改动了日文的句子，最多 4 路并行分片，并同步删除废句与孤立配音记录／OGG）：
   ```powershell
   <py> scripts/voice_chapters.py --check
   <py> scripts/voice_chapters.py --player F:/yukkuri/.local/tools/aquestalk/aquestalkplayer_20250606/aquestalkplayer/AquesTalkPlayer.exe --parts 4 [--events ev1,ev2]
   ```
   只提交 OGG、`art/audio/aquestalk/manifest.json` 与 `clips/*.json`；WAV 母带留在 `.local/aquestalk-masters/`。若有新汉字先补 `scripts/aquestalk_prosody.py` 的 `KANJI_READINGS`。
2. **导出运行资源**：`<py> scripts/export_dialogue.py`
3. **更新场景总表**：`<py> scripts/build_speech_scenes.py --write`（生成 [实装场景对白总表](SPEECH_SCENES.md)，`--check` 不进门禁）
4. **只读自检**：
   - `<py> scripts/export_dialogue.py --check`
   - `<py> scripts/check_dialogue_live.py --check`
   - `<py> scripts/check_speech_corpus.py --check`
   - `<py> scripts/check_doc_refs.py --check docs/DIALOGUE_STYLE.md docs/DIALOGUE_WRITING.md docs/SPEECH_SCENES.md`
   - 若改 Java：跑 `gates.py --changed origin/main` 与对应场景冒烟 `--script` 核对实际台词。

## 4. 常见坑

- 改了日文未重录，或新事件漏登 `situation.json.events[]` / 漏写 `NativeDialogue.priority`。
- 错借事件名表达别的意思（如旁观训斥用 `scolded`、亲油怒斥喂食者用 `scorn_hurt`、午睡用 `puff`）：无贴切事件就单开并补共享句。
- 写进 `basis` 或 `docs/SPEECH_SCENES.md` 了外部原文或本机路径。
