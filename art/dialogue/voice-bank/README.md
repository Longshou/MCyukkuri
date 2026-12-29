# 油库里语气学习语料库（Agent 专用）

供代理在写、译、改、审油库里台词前按需检索（配合技能 [yukkuri-voice](../../../.agents/skills/yukkuri-voice/SKILL.md) 与 [scripts/voice_bank.py](../../../scripts/voice_bank.py)）。**本目录不参与 `export_dialogue.py` 运行时打包**，也不改动 `art/dialogue/corpus/` 的现有检查口径。

## 文件

- `glossary.json`：确定性术语与名词规范表（`canonical_terms` 56 项，含 2026-12-29 用户拍板的多叫法 `allowed_zh`、AquesTalk1 日语发音 `allowed_ja` 与 `user_note` + 六轴 `taxonomy` 枚举：`species` / `identity` / `stage` / `scene` / `emotion` / `register`）。
- `cn_term_evidence.json`：直接目读本地 `wiki/art-references/ehentai/images/EH*.{jpg,webp}` 提取的 25 组中文原生译法实证（中文原生语料为一等公民）。
- `eh_cn_catalog.json`：E-Hentai 中文油库里画廊目录（39 个非机翻人工汉化画廊为一等公民；31 个机翻/错标 `[翻机]/[基翻]`/`[MTL]` 画廊按 12-29 定夺降为 `secondary_fallback` 弱一级备选参考，不作术语权威）。
- `profiles.jsonl`：52 份 `species × identity × stage` 画像（心态、句式节奏、高频锚点词、跑偏禁区、覆盖缺口备注）。
- `quotes.jsonl`：338 条去情节、去重策展台词，均含 `lang`（`zh_native` 优先检索、`ja`、`en_oyp`）、`species`/`identity`/`stage`（通用句标 `*`）、`scene`、`emotion` 与 `register`（按 12-29 定夺，纯词例 `q256` 已归入 `daily`）。
- `contrasts.jsonl`：74 组 `BAD -> GOOD` 对比（全部标 `P` 项目原创，带 `scene_cat`/`emotion` 与 `failure_tags`）。
- `novels_raw.jsonl`（**本机保留，不提交**）：158 篇公开抓取小说经去旁白、去情节、去重后的 **6,471** 条纯日文台词池；仓库为公开仓库，严禁提交原始小说文本。文件保存在主检出 `.local/voice-corpus/raw/novels_raw.jsonl`（可通过环境变量 `MCYUKKURI_VOICE_RAW` 覆盖），`scripts/voice_bank.py` 在存在时自动读取，不存在时也能正常运行与校验。
- `oyp_notes.jsonl`（**本机保留，不提交**）：来自 `yukkuri.shiteitte.net` 的 233 条英文气泡注释池，保存在 `.local/voice-corpus/raw/oyp_notes.jsonl`。
- `skipped_report.json`：仅保留所有跳过项、已恢复项的计数与原因；被过滤原句样本保存在本机 `.local/voice-corpus/raw/skipped_samples.json`（不提交）。
- `conflicts.json`：仓库/百科冲突核实表（`cf_myon_sword` / `cf_myon_redeye` 已按 12-29 定夺修正，`cf_chen_lift` 已确认为 `confirmed_global` 维持全局反射）。
- `source_meta.json`：158 篇公开小说来源 URL、抓取/源站句数与 HTTP 403/404 限制说明。

## 常用命令

```powershell
# 1. 查术语与名词规范
<py> scripts/voice_bank.py --glossary [关键词]

# 2. 按种族×身份×阶段×场景×情绪×语域抽取紧凑语气包（daily 默认屏蔽 repro/abuse_pain）
<py> scripts/voice_bank.py --query --species marisa --identity pet --stage juvenile --scene scold_rules
<py> scripts/voice_bank.py --query --species "*" --scene sukkiri_repro --register repro
<py> scripts/voice_bank.py --query --species "*" --scene pain_hurt --register abuse_pain

# 3. 搜索纯台词池（本机 .local/voice-corpus/raw/ 存在时加 --include-raw 查全部 6,471 条）
<py> scripts/voice_bank.py --search 船桨先森 --include-raw --register all

# 4. 确定性红线与跑偏自检 / 覆盖统计 / 结构校验
<py> scripts/voice_bank.py --lint --species myon --identity pet --stage adult --zh "找到木棍先生了"
<py> scripts/voice_bank.py --stats
<py> scripts/voice_bank.py --check
```

## 维护约定

- 追加新小说或新引文时，保持 JSONL 一行一条、`id` 唯一，严格区分 `source_type`（不把项目自写词条标成 `novel`）。
- 遇到缺少逐字原句的格子（如 `flandre`、`alice.wild.juvenile`、`myon.special.adult`）宁可留空并标 `coverage_note`，绝不编造引文。
- 涉及用户定稿与旧文件冲突时，登记在 `conflicts.json` 并按最新定稿执行。
