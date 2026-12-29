---
name: yukkuri-voice
description: >-
  Use BEFORE writing, translating, rewriting, polishing, or auditing ANY Yukkuri dialogue (台词/对白/语音/语气/审查台词/speech-tiers/situation.json). Pulls canonical glossary terms, zero-plot dialogue-only (species x identity x stage x scene x emotion x register) voice samples, universal '*' entries, anti-patterns, and BAD->GOOD contrasts from art/dialogue/voice-bank/ via scripts/voice_bank.py, then runs deterministic red-line linting.
---

# Yukkuri Voice Reference

This corpus is built for **agent reading & conditioning** (not ML training): zero plot narration, deduplicated spoken utterances only, canonical terms locked in `glossary.json`, and universal (`*`) lines separated from species-specific lines.

## 1. 4-step workflow

1. **Check live `已定` rules & glossary** (pair with `wiki-first`):
   ```powershell
   PYTHONUTF8=1 <py> scripts/voice_bank.py --glossary
   ```
   - Follow `user latest > wiki/setting/*.md 已定 > docs/DIALOGUE_STYLE.md > wiki/pages/ > raw novel phrasing`.
   - Native Chinese `human_zh` galleries are primary term authority; `mtl_zh` galleries in `eh_cn_catalog.json` are `secondary_fallback` only (weak backup reference, never term authority).
2. **Pull only the voice slice you need**:
   ```powershell
   PYTHONUTF8=1 <py> scripts/voice_bank.py --query --species <sp|*> --identity <pet|wild|stray|house|special|*> --stage <baby|juvenile|young|adult|*> [--scene <scene>] [--emotion <emotion>] [--register daily|repro|abuse_pain|all]
   ```
   - `daily` (default) hides `repro` / `abuse_pain` / `anti_pattern` lines so everyday pet talk stays uncontaminated.
   - Use `--register repro` for `sukkiri` / breeding / birth-pressure lines, `--register abuse_pain` for pain / plea / defiance / torment-cry lines, or `--register all` when auditing mixed cases.
   - Need extra real Japanese utterances? Run `--search <kw> --include-raw --register <daily|repro|abuse_pain|all>`.
   - Respect `## CONFLICTS` and `## ANTI-PATTERN` (`N21` overly polite Reimu).
3. **Draft strictly inside the voice**:
   - Occasional self-narration is allowed, but do NOT keep narrating own actions (`不要一直白描/报幕`); no human body parts (`腮帮/胸口/喉咙/ほっぺ/むね/のど`), `油` not `让人/人家`, `都会派` not `都市派`, `楼观剑` (`ろうかんけん` only, per 12-29 later card) not wood stick on `myon`, `魔导书` allowed on `patchouli`, `懂了喵/不懂喵` on `chen` (no `瓦卡…` transliteration), `蓝大人` allowed as easter egg, `油库里普雷斯` (no baby lisp in `zh` or `ja`), `住家宣言` (still say `家`), `帽/蝴蝶结先森` (never say `饰物`/`头饰` in speech), `非油症`/`实子`/`茎果`/`家油` are doc terms (never self-spoken), `佩尼佩尼`/`玛姆玛姆` allowed in daily learning, `攻击素鸡立` banned, `油库里地去死吧` (not `慢慢去死`), `miyo`/`kinbao` exclusive, red-eye `myon` short sounds only, `remilia` `咚`, `flandre` `哦/呢` (`うー`/`じょ`/`じょー`), `嚼嚼` (no `吧唧`), `不要` (no `不要哒`), `幸福/幸胡` (no `粉幸福/幸乎`), `彭彭/彭彭先森` (no `肚子`/`肚肚`), `ぷくー`=`噗咕` / `ぷんすか`=`气呼呼/哼`, `くそにんげん`=`粪人类`, `素鸡立/素鸡力/清爽啦` allowed, `嗯嗯奴隶` = bottom waste slave, fixed owner address (`饲主/大哥哥/大姐姐/主人`), baby/juvenile self-name `灵缪` (Reimu) / `麻里恰` (Marisa) in Chinese (young/adult keep `灵梦`/`魔理沙`; `{self}` unchanged).
   - Do not invent citations for sparse cells; fall back to universal `*` entries.
4. **Lint drafts**:
   ```powershell
   PYTHONUTF8=1 <py> scripts/voice_bank.py --lint --species <sp> --identity <id> --stage <st> --zh "<zh>" --ja "<ja>"
   ```
   Fix all `[ERROR]`; check every `[WARN]`. When editing live dialogue files, also follow `docs/DIALOGUE_WRITING.md`.

## 2. Sync & boundaries

- `quotes.jsonl` contains **curated dialogue utterances only** (no story plot summaries); `contrasts.jsonl` entries are `P` (project-original).
- **Public repository rule**: `novels_raw.jsonl`, `oyp_notes.jsonl`, and filtered-out line samples (`skipped_samples.json`) are NEVER committed. Keep them locally under `<main>/.local/voice-corpus/raw/` (override with `MCYUKKURI_VOICE_RAW`); `scripts/voice_bank.py` reads them automatically when present and works cleanly without them.
