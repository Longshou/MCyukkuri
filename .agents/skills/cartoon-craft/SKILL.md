---
name: cartoon-craft
description: >-
  Use whenever authoring, editing, or reviewing MCyukkuri visual art or animation craft — new faces, expression drafts, emotes, props, hats, model silhouettes, textures, or motion clips and acting beats (卡通动画手法、表情绘制、道具建模、动作节奏与演技). Translates classic cartoon animation principles (Disney 12 Principles trimmed, Acting for Animators, Timing for Animation, McCloud, Pixel Logic/Saint11) into yukkuri-safe rules without rubber-hose distortion.
---

# Cartoon Craft for MCyukkuri

Read `standards/yukkuri-library/CARTOON-CRAFT.md` before drawing, editing, or staging any face, emote, prop/accessory silhouette, texture, or motion clip. That page is the single source of truth; do not use untracked generic Blender skills (such as `cartoon-style` or `chibi-style`).

Core reminders (full translation table and checklists live on that page):
- **Translate, don't copy blindly**: keep anticipation, staging/silhouette clarity, arcs, easing, overlapping follow-through, acting beats (thought precedes action), iconic simplification, and low-res readability. **Drop** emotional squash-and-stretch (squash is physical-only), rubber-hose/jelly bounce, smears/speed lines, big tilts (> ~12° combined pitch+roll), jagged mouths, slanted eyes, and redrawn vanilla hair.
- **Keep project rules authoritative**: pair with `standards/yukkuri-library/EXPRESSION-SYSTEM.md` (eyes, parts, bangs, symbols), `standards/yukkuri-library/BRAID.md` (hair chains), `standards/yukkuri-library/FACE-MOTION.md` / `face-motion-fit` (hold times & eye-anchor jumps), `docs/PERFORMANCE_RULES.md`, `wiki/setting/motion.md`, and `wiki/art-references/README.md`.
- **Verify in target view**: test faces at player distance (2–4 m, Reimu bangs + 0.4× child scale), read original scene definitions/rows/logs yourself before drawing faces, keep genuinely distinct visual options side by side for user choice, and finish with the 5 self-check questions in `CARTOON-CRAFT.md`.

Relevant checkers (run only the ones matching what you touched):
```
PYTHONUTF8=1 <py> scripts/face_part_impact.py <part-or-face>
PYTHONUTF8=1 <py> scripts/check_face_parts.py --check
PYTHONUTF8=1 <py> scripts/check_face_layers.py --check
PYTHONUTF8=1 <py> scripts/check_presentation.py --check
```
