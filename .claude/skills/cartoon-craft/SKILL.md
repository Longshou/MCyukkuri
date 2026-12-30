---
name: cartoon-craft
description: >-
  Use whenever authoring, editing, or reviewing MCyukkuri visual art or animation craft — new faces, expression drafts, emotes, props, hats, model silhouettes, textures, motion clips and acting beats, or Java code that turns hair, braid, tail, ear or wing bones at run time (卡通动画手法、表情绘制、道具建模、动作节奏与演技). Translates classic cartoon animation principles (Disney 12 Principles trimmed, Acting for Animators, Timing for Animation, McCloud, Pixel Logic/Saint11) into yukkuri-safe rules without rubber-hose distortion.
---

# Cartoon Craft for MCyukkuri

Read `standards/yukkuri-library/CARTOON-CRAFT.md` before drawing, editing, or staging any face, emote, prop/accessory silhouette, texture, or motion clip. That page holds the translation table, reference workflow, and 5-question self-check; do not use untracked generic Blender skills (such as `cartoon-style` or `chibi-style`).

Keep this skill a thin pointer (all rules and numbers live in their own pages): `standards/yukkuri-library/AGENTS.md`, `standards/yukkuri-library/EXPRESSION-SYSTEM.md`, `standards/yukkuri-library/BRAID.md`, `standards/yukkuri-library/FACE-MOTION.md` (`face-motion-fit`), `docs/roles/art.md`, `docs/PERFORMANCE_RULES.md`, `wiki/setting/motion.md`, and `wiki/art-references/README.md`.

Key working reminders:
- Hair is hair and a braid is a braid: before anything flails, look up in `standards/yukkuri-library/BRAID.md` which organ the kind has (Marisa's one braid, Reimu's side locks, Patchouli's cheek locks, Chen's tails, wings; others only the body). The tip leads, the root stays nearly still.
- Before drawing a face, place approved faces and style references side by side and measure proportions (tear vs eye, tooth vs mouth); a predator tooth is an inward-tapering canine joined to the upper lip; inspect full size for stray skin-colored pixels around the mouth; compare at game size against today's face — if it does not differ at first sight, it is not finished.
- `.agents/skills/cartoon-craft/SKILL.md` (Gemini / Codex) and `.claude/skills/cartoon-craft/SKILL.md` (Claude) are kept identical.

Relevant checkers (run only what matches what you touched):
```
PYTHONUTF8=1 <py> scripts/face_part_impact.py <part-or-face>
PYTHONUTF8=1 <py> scripts/check_face_parts.py --check
PYTHONUTF8=1 <py> scripts/check_face_layers.py --check
PYTHONUTF8=1 <py> scripts/check_presentation.py --check
```
