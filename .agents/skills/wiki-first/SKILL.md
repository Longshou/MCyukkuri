---
name: wiki-first
description: >-
  Use BEFORE proposing, designing, implementing, modifying, or reviewing anything tied to yukkuri lore, behavior, reactions, personality splits, species, dialogue, scenarios, models, motion clips, expressions, items, nests, colonies, or world rules (做事前查 wiki / 设定卡 / 百科). Do NOT trigger for pure build/CI scripts, tooling maintenance, doc-link fixes, or unrelated refactoring.
---

# Wiki-First Lookup

Never rely on memory or guess yukkuri lore — never cache lore facts here either. Read the live wiki in three progressive tiers (rules index: `wiki/llms.txt`).

## 1. Progressive 3-tier lookup

1. **Tier 1 — Setting cards (always first, ~1k chars each)**: Open `wiki/setting/README.md`, pick 1–3 cards matching your task, and read `wiki/setting/<card>.md`. Focus on `已定` first, then `常见写法` and `可选素材`.
2. **Tier 2 — Targeted search (when cards don't answer or "why" matters)**:
   - Run `PYTHONUTF8=1 <py> scripts/build_lore_wiki.py --find <word1> <word2>` to locate relevant `wiki/pages/` encyclopedia entries, facts, novels, and reference panels.
   - Check `wiki/hakkei-reference/lore/conflicts.md` if sources seem to differ.
   - For modeling/drawing, check `wiki/art-references/README.md` and flag missing angles instead of inventing them.
   - For dialogue, also check `wiki/setting/speech.md`, `docs/DIALOGUE_WRITING.md`, and `docs/DIALOGUE_STYLE.md`.
3. **Tier 3 — Full topic dump (only when designing a whole feature/scenario or needing quotes & panels)**:
   - Run `PYTHONUTF8=1 <py> scripts/build_lore_wiki.py --topic <card>` (prints the full card, all `facts.json` rows by origin, up to 40 evidence quotes, and panels). Skip this for narrow edits because large topics produce long output.

## 2. Precedence & special checks

- **Conflict order** (`wiki/llms.txt`): user's latest words > setting card `已定` > community encyclopedia (`wiki/pages/`) > game rules (`docs/FEATURES.md`) > L36 lecture > Hakkei > other works. If `已定`, encyclopedia, and game rules disagree, list the conflict for the user instead of silently choosing.
- **No silent lore edits**: if code disagrees with a setting card, report it; do not quietly rewrite `已定`.
- **Direct scene reading for faces/performances**: read the original scenario definition, presentation rows, and smoke logs yourself — do not rely only on secondhand summaries (`docs/roles/art.md`).

## 3. Output contract

- **When proposing a plan based on the wiki**, explain concisely before implementing:
  1. **依据**：which setting card(s), `已定` bullets, or wiki pages apply.
  2. **玩家会看到什么**：visible behavior, reactions, faces/motions/lines across trait ranges.
  3. **自己的取舍与未决项**：any gaps, conflicts, or choices not fixed by the wiki.
- **Exception** (`AGENTS.md` / `docs/roles/lead.md`): a brief that is already approved or marked 「自己定夺」 is carried out at once; record which setting cards you read, decisions, and any gaps or conflicts in your report.
- `.agents/skills/wiki-first/SKILL.md` (Gemini / Codex) and `.claude/skills/wiki-first/SKILL.md` (Claude) are kept identical.
