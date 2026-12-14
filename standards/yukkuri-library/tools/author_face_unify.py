"""Unify all kept standard face parts onto the single face_palette.py standard (wp-face-parts-unify).

Applies every finalized user decision across all 109 kept standard presets (leaving `fierce`,
`shattered`, and `shattered_fade` untouched for parallel deletion, and keeping the unfocused grey
eye `6b26a19b89` + its offsets untouched on `flick_dull`, `glazed_teary`, `glazed_teary_b`,
`hollow_smile`, `non_yukkuri_rave`):
  - Brows: 1 px opaque (`blocks_2x2 == 0`), bangs-clear band `y in [2, 5]` on 17x6, strictly L/R
    mirrored, zero `geometry_offsets`, two canonical sentinel tiers (`BROW_CALM_SOURCE` #ba8e53
    and `BROW_STRONG_SOURCE` #48352e) for per-species Option A recoloring.
  - Blush: one 7x3 (17 px) mirrored oval (`L=[2,1,9,4]`, `R=[1,1,8,4]`), zero `geometry_offsets`,
    3 visible tiers (normal peach, happy pink, deep two-tone flush) + empty.
  - Mouths: 14x12 1 px stroke, soft/small warm brown (#805044) vs wide-open deep brown (#48352e),
    canonical cavity/tongue/teeth fills, zero 28x24 half-weight parts, zero @220 AA halos, zero
    A/B mouth swaps, and all 12 per-face user fixes.
  - Tears: single opaque outlined teal palette (#97bac7 / #bee0e4 / #fff8e9, alpha=255), zero
    partial alpha, shrunk proportionate `dying_closed` pool, clean 1:1 A/B tear geometry.
  - Drool: slim teal (#71999d / #d8f5f1, alpha=255) staying within y <= 9, zero dark-brown outline.
  - Eyes: keep mirrored highlights on half-lidded/droopy eyes while normalizing `cold` & `side_teary`
    onto standard Hakkei palette; merge closed-eye smiles onto 1 px thin arc; symmetric `> <`;
    11x11 dramatic tier for `pin_cry*`/`tongue_cry*` (layered matte-grey + crisp pupil + cream
    sclera) & `dry_dead` (opaque concentric matte-grey); rounded bottoms on `look_down`/`distaste`;
    compact `dying_closed` double-fold; standard closed-eye `pressed_hidden`; clean `sleep`/`sleepy`
    /`teary_sleep`/`sukkiri_tender` arcs.

Run this script, then `author_tear_frames.py` to generate tear-flow B frames, then `--cleanup` (or
run directly: main runs unification + tear frames + orphan cleanup + index sync in one pass).

    python standards/yukkuri-library/tools/author_face_unify.py [--check]
"""
from pathlib import Path
import argparse
import copy
import hashlib
import json
import sys
from PIL import Image

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))
import face_palette as fp  # noqa: E402
import author_tear_frames as tear_frames  # noqa: E402

LIB = fp.LIB
EXCLUDED = frozenset({'fierce', 'shattered', 'shattered_fade', 'braced_glare', 'snarl', 'crooked_sneer'})
UNFOCUSED_EYE_FACES = frozenset({'flick_dull', 'glazed_teary', 'glazed_teary_b', 'hollow_smile', 'non_yukkuri_rave'})

# Extended ASCII palette for all unified parts (100% canonical constants from face_palette.py).
DRAW_PAL = {
    **fp.PALETTE,
    'Z': fp.MOUTH_DRY_DARK,
    'X': fp.MOUTH_DRY_MID,
}

# ---------------------------------------------------------------------------
# Authored unified part pixel grids (strictly binary alpha 0 / 255)
# ---------------------------------------------------------------------------

BROW_ART = {
    # Round 4 Variant A calm brow (left, auto-mirrored for R): compact 5 px gentle outer-taper (y=4..5),
    # bangs-clear on all 8 species, never forms a double-dropped closed-eye arch above closed_smile/happy.
    'brow_soft_calm_l': [
        '.................',
        '.................',
        '.................',
        '.................',
        '.......QQQ.......',
        '.....QQ..........',
    ],
    # Slightly wider relaxed non-arch calm brow (6 px gentle outer-taper, NO inner drop; for closed_smile/satisfied/flushed_*)
    'brow_relaxed_calm_l': [
        '.................',
        '.................',
        '.................',
        '.................',
        '.......QQQQ......',
        '.....QQ..........',
    ],
    'brow_flat_calm': [
        '.................',
        '.................',
        '.................',
        '.................',
        '.................',
        '.....QQQQQQQ.....',
    ],
    # Tall-eye calm brow (left, auto-mirrored for R; y=3..4): 1 px clear above 11x11 / unfocused grey eyes
    'brow_soft_tall_calm_l': [
        '.................',
        '.................',
        '.................',
        '.......QQQ.......',
        '.....QQ..........',
        '.................',
    ],
    'brow_flat_tall_calm': [
        '.................',
        '.................',
        '.................',
        '.................',
        '.....QQQQQQQ.....',
        '.................',
    ],
    # Clean monotonic worried brow left (y=3..5, mirrored for R): no U-cup dip so it never echoes eye_sleep
    'brow_worry_calm_l': [
        '.................',
        '.................',
        '.................',
        '.........QQ......',
        '.......QQ........',
        '.....QQ..........',
    ],
    # Steeper, pulled up at the inner end when fleeing with a full mouth.
    'brow_alarm_l': [
        '.................',
        '.................',
        '..........AA.....',
        '........AA.......',
        '......AA.........',
        '....AA...........',
    ],
    # Normal/closed-eye strong worried brow left (big-cry tier, y=3..5; mirrored for R)
    'brow_worry_strong_l': [
        '.................',
        '.................',
        '.................',
        '.........AA......',
        '.......AA........',
        '.....AA..........',
    ],
    # Tall-eye worried/angry brows (y=2..4): 1 full texel clear above 11x11 / lifted eyes (mirrored for R)
    'brow_worry_tall_calm_l': [
        '.................',
        '.................',
        '...........QQ....',
        '........QQQ......',
        '.....QQQ.........',
        '.................',
    ],
    'brow_worry_tall_strong_l': [
        '.................',
        '.................',
        '...........AA....',
        '........AAA......',
        '.....AAA.........',
        '.................',
    ],
    'brow_angry_tall_strong_l': [
        '.................',
        '.................',
        '....AA...........',
        '......AAA........',
        '.........AAA.....',
        '.................',
    ],
}

EYE_ART = {
    # Urgent mouth carry: keep the iris colour, but expose white around the pupil.
    'eye_alarm': [
        '...............',
        '...............',
        '.....AAAAA.....',
        '....ABBBBBA....',
        '...ABBBBBBBA...',
        '...ABBCCCBBA...',
        '...ABBCBCBBA...',
        '...ABBCCCBBA...',
        '...ABBEEEBBA...',
        '...ABBBBBBBA...',
        '....ABBBBBA....',
        '.....AAAAA.....',
    ],
    # Fix #2: downcast eye (look_down / down_angry / drink_lap / ashamed) with rounded lower contour matching neutral
    'eye_down': [
        '...............',
        '...............',
        '.....AAAAA.....',
        '....ABBBBBA....',
        '...ABBBBBBBA...',
        '...ABCCCCCBA...',
        '...ACBBCCCCA...',
        '...ACCCCCCCA...',
        '...ACCCCCCCA...',
        '...ACCCCCCDA...',
        '....AEEEEEA....',
        '.....AAAAA.....',
    ],
    # Fix #2: mild distaste eye with softly lidded top + rounded lower contour matching neutral
    'eye_distaste': [
        '...............',
        '...............',
        '...............',
        '....AAAAAAA....',
        '...AABBBBBAA...',
        '...ABCCCCCBA...',
        '...ACBBCCCCA...',
        '...ACCCCCCCA...',
        '...ACCCCCCCA...',
        '...ACCCCCCDA...',
        '....AEEEEEA....',
        '.....AAAAA.....',
    ],
    # Q2 Option B (approved r3): cold half-lidded eye normalized onto 1 px Hakkei palette, mirrored L/R
    'eye_cold_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '..AAAAAAAAAAA..',
        '..ABBCCCCCCCA..',
        '..ABBCCCCCCCA..',
        '..ACCCCCCCCCA..',
        '...ACEEEEECA...',
        '....AAEEEAA....',
        '......AAA......',
        '...............',
    ],
    # Q2 Option B (approved r3): side_teary eye normalized onto 1 px Hakkei palette, mirrored L/R
    'eye_side_teary_l': [
        '...............',
        '...............',
        '...............',
        '......AAAAA....',
        '....AACCCCCA...',
        '...ABBCCCCCCA..',
        '...ABBCCCCCCA..',
        '...ACCCCCCCCA..',
        '....ACEEEECA...',
        '.....AEEEEA....',
        '......AAAA.....',
        '...............',
    ],
    # Round 4 Item 2: strictly even 1 px vertically symmetric > < squeezed eye left (5 px tall y=5..9,
    # height 1.325 < 1.4 CLOSED_HEIGHT, zero 2x2 blocks, mirrored for R; unified across all 16 squeezed-eye faces).
    'eye_squeeze_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...AAA.........',
        '......AAA......',
        '.........AA....',
        '......AAA......',
        '...AAA.........',
        '...............',
        '...............',
    ],
    # Fix #9: compact ~9 px 1 px mirrored double-fold dying_closed eye left (y=5..8 so tear pool sits cleanly below)
    'eye_dying_closed_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...AA..........',
        '.....AAA.......',
        '........AAA....',
        '....AAAA.......',
        '...............',
        '...............',
        '...............',
    ],
    # Fix #10: pressed_hidden redrawn in standard clean 1 px closed-eye style (flat tightly-shut bar; replaces >- -< fork)
    'eye_pressed': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...AAAAAAAAA...',
        '...............',
        '...............',
        '...............',
        '...............',
    ],
    # Fix #12 + Q4 Opt A: 11x11 dramatic-tier pin_cry / tongue_cry eye with full #48352e circular outline,
    # layered matte-grey shading + crisp dark pupil + bright cream lower sclera (dull + dead_tongue craft)
    'eye_pin_cry': [
        '...............',
        '.....AAAAA.....',
        '....AHHHHHA....',
        '...AHIIIIIHA...',
        '..AIIIPPPIIIA..',
        '..AIIIPPPIIIA..',
        '..AIJJJJJJJIA..',
        '..ABJJJJJJJBA..',
        '..ABBBBBBBBBA..',
        '...ABBBBBBBA...',
        '....ABBBBBA....',
        '.....AAAAA.....',
    ],
    # Q4 Opt A: 11x11 large-eye tier dry_dead eye (same round silhouette as sparkle / pin_cry) with a full 1 px #48352e
    # outline; the rings inside run pale to dark toward the pupil (no dark thick rim), 6 colours, all opaque
    'eye_dry_dead': [
        '...............',
        '.....AAAAA.....',
        '....AKKKKKA....',
        '...AKJJJJJKA...',
        '..AKJIIIIIJKA..',
        '..AKJIHHHIJKA..',
        '..AKJIHPHIJKA..',
        '..AKJIHHHIJKA..',
        '..AKJIIIIIJKA..',
        '...AKJJJJJKA...',
        '....AKKKKKA....',
        '.....AAAAA.....',
    ],
}

MOUTH_ART = {
    # Fix #3: smug symmetric slightly rounded 1 px warm-brown V-mouth (replaces 28x24 + 2.25x scale hack)
    'mouth_smug_v': [
        '..............',
        '..............',
        '..............',
        '...W......W...',
        '....W....W....',
        '.....W..W.....',
        '......WW......',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Fix #3 / Round 5 (user chose r3 sneer): slightly lopsided rounded 1 px warm-brown V smirk
    'mouth_sneer_v': [
        '..............',
        '..............',
        '..............',
        '..........W...',
        '...W.....W....',
        '....W...W.....',
        '.....WWW......',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # E13 pain grimace (Candidate A, recommended): tense downturned dark-outlined pain mouth (no white box)
    'mouth_impact': [
        '..............',
        '..............',
        '..............',
        '....AAAAAA....',
        '...AMMMMMMA...',
        '..AMMAAAAMMA..',
        '..AAA....AAA..',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_puff': [
        '..............',
        '..............',
        '......W.W.....',
        '.....WW.WW....',
        '....W..W..W...',
        '.......W...W..',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # The predator's open scowl, before the species pass insets the two canines.
    'mouth_open_scowl': [
        '..............',
        '..............',
        '..............',
        '....WWWWWW....',
        '...WMMMMMMW...',
        '..WMMMMMMMMW..',
        '..WMMWWWWMMW..',
        '..WWW....WWW..',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_pursed': [
        '..............',
        '..............',
        '..............',
        '..............',
        '...WWWWWWWW...',
        '...W..SS..W...',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_grieving': [
        '..............',
        '..............',
        '..............',
        '.....WWWW.....',
        '...WW....WW...',
        '..W........W..',
        '..W........W..',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_cheek_stuffed': [
        '..............',
        '..............',
        '..........W...',
        '.........W....',
        '....WWWWWW....',
        '.........W....',
        '..........W...',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Fix #4: envy slim 1 px warm-brown sulking chevron (replaces 2 px thick ceba918af7)
    'mouth_envy': [
        '..............',
        '..............',
        '..............',
        '..............',
        '......WW......',
        '.....W..W.....',
        '....W....W....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Fix #5: closed_smile shortened 8 px 1 px warm-brown smile (shortened from 11 px 89d0b82329)
    'mouth_closed_smile': [
        '..............',
        '..............',
        '..............',
        '..............',
        '...W......W...',
        '....W....W....',
        '.....WWWW.....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Fix #6: yawn A (opening yawn, 14x12 1 px deep brown #48352e + canonical cavity & tongue)
    'mouth_yawn_a': [
        '..............',
        '..............',
        '..............',
        '.....AAAA.....',
        '....AMMMMA....',
        '....AMMMMA....',
        '....AMMMMA....',
        '....AMTTMA....',
        '....ATTTTA....',
        '.....AAAA.....',
        '..............',
        '..............',
    ],
    # Fix #6: yawn B (wide peak yawn, 14x12 1 px deep brown #48352e + smooth maroon cavity & tongue; replaces 28x24)
    'mouth_yawn_b': [
        '..............',
        '..............',
        '.....AAAA.....',
        '....AMMMMA....',
        '...AMMMMMMA...',
        '...AMMMMMMA...',
        '...AMMMMMMA...',
        '...AMTTTTMA...',
        '...AMTLTTMA...',
        '....ATTTTA....',
        '.....AAAA.....',
        '..............',
    ],
    # Fix #7: hmph smooth 1 px warm-brown arc frown (eliminates jagged double-stepped elbows)
    'mouth_hmph': [
        '..............',
        '..............',
        '..............',
        '..............',
        '.....WWWW.....',
        '....W....W....',
        '...W......W...',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Clean 1 px warm-brown angry_stare firm scowl (eliminates L=6 corner thickening)
    'mouth_angry_stare': [
        '..............',
        '..............',
        '..............',
        '..............',
        '....WWWWWW....',
        '...W......W...',
        '..W........W..',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Fix #8: teary_sleep / teary_sleep_b clean symmetric 1 px warm-brown small oval (replaces jagged 1.3x scaled triangle)
    'mouth_teary_sleep': [
        '..............',
        '..............',
        '..............',
        '..............',
        '.....WWWW.....',
        '....WSSSSW....',
        '....WSSSSW....',
        '.....WWWW.....',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Fix #11: sleep / sleep_b / sleepy clean symmetric 1 px warm-brown sleeping 'o' (replaces clumsy thick 312577fa8d)
    'mouth_sleep': [
        '..............',
        '..............',
        '..............',
        '.....WWWW.....',
        '....WSSSSW....',
        '....WSSSSW....',
        '....WSSSSW....',
        '.....WWWW.....',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Replaces 28x24 + @220 halo 351094a83d (blank_confused / confused_small / landing): crisp 6 px warm-brown pout
    'mouth_tiny_pout': [
        '..............',
        '..............',
        '..............',
        '......WW......',
        '.....W..W.....',
        '....W....W....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Replaces 28x24 c7733b57ea (side_teary / side_teary_b / squashed / teary_frown / teary_frown_b): 14x12 open wailing frown
    'mouth_frown_open_sm': [
        '..............',
        '..............',
        '..............',
        '..............',
        '.....AAAA.....',
        '....AMMMMA....',
        '...AMAAAAMA...',
        '...AA....AA...',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Replaces 28x24 c65e88644f (blank_frown / horrified / horrified_b): 14x12 wider open grimace/wail
    'mouth_frown_open_wide': [
        '..............',
        '..............',
        '..............',
        '.....AAAA.....',
        '...AAMMMMAA...',
        '..AMMMMMMMMA..',
        '..AMMAAAAMMA..',
        '..AAA....AAA..',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Replaces 28x24 dc295ad406 (dead_tongue): 14x12 hanging corpse tongue on canonical palette
    'mouth_dead_tongue': [
        '..............',
        '..............',
        '.....AAAA.....',
        '....AMMMMA....',
        '...AMMMMMMA...',
        '...AMTTTTMA...',
        '....ATTLTA....',
        '....ATTTTA....',
        '.....ATTA.....',
        '.....ATTA.....',
        '......AA......',
        '..............',
    ],
    # Native 14x12 compact open wince mouth for bad_taste_small (replaces scale=[0.7, 0.65, 1] on cry mouth)
    'mouth_bad_taste_small': [
        '..............',
        '..............',
        '..............',
        '.....AAAA.....',
        '....AMMMMA....',
        '....AMMMMA....',
        '....AMAAAM....',
        '....AA..AA....',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Cleaned open_drool / open_drool_b mouth (canonical #48352e, stray bottom-center spike removed)
    'mouth_open_drool': [
        '..............',
        '..............',
        '...AAAAAAA....',
        '...AMMMMMMA...',
        '..AMMMMMMMMA..',
        '..AMTTTTTTMA..',
        '..AMTTTTTTA...',
        '...ATTTTTTA...',
        '....AAAAAA....',
        '..............',
        '..............',
        '..............',
    ],
    # Cleaned dry_dead mouth (4 partial-alpha #806856@210 corner specks removed; pure opaque Z/X)
    'mouth_dry_dead': [
        '..............',
        '..............',
        '..............',
        '..............',
        '....ZZZZZZ....',
        '...ZZXXXXZZ...',
        '...ZZXXXXZZ...',
        '.....ZZZZ.....',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    # Canonical deep-brown (#48352e) versions of existing wide-open mouths
    'mouth_cry': [
        '..............',
        '...A......A...',
        '...AAAAAAAA...',
        '...AAMMMMMA...',
        '...AAMMMMMA...',
        '...AAMMMMMA...',
        '...AMMMMMMMA..',
        '...AMAAAAAMA..',
        '...AA.....AA..',
        '...A.......A..',
        '..............',
        '..............',
    ],
    'mouth_open_smile': [
        '..............',
        '..............',
        '..AAAAAAAAAA..',
        '..AMMMMMMMMA..',
        '..AMMMMMMMMA..',
        '..AMTTTTTTMA..',
        '...ATTTTTTA...',
        '....TTTTTTA...',
        '.....AAAAA....',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_chew': [
        '..............',
        '..............',
        '..............',
        '....AAAAAA....',
        '...AMMMMMMA...',
        '..AMMMMMMMMA..',
        '..AMTTTTTTMA..',
        '...ATTTTTTA...',
        '....ATTTTA....',
        '.....AAAA.....',
        '..............',
        '..............',
    ],
    # Round 4 Item 4: shrunk symmetric 8x8 (y=2..9) open cry mouth with proportionate 4 px tongue
    # matching teary_tongue (8x6), dead_tongue (8x9), and pin_cry mouth_cry (9x9)
    'mouth_tongue_cry': [
        '..............',
        '..............',
        '....AAAAAA....',
        '...AMMMMMMA...',
        '...AMMMMMMA...',
        '...AMTTTTMA...',
        '...AMTLTTMA...',
        '....ATTTTA....',
        '.....ATTA.....',
        '......AA......',
        '..............',
        '..............',
    ],
    'mouth_teary_pant': [
        '..............',
        '..............',
        '..............',
        '..............',
        '.....AAAA.....',
        '.....AMMA.....',
        '.....AMMMA....',
        '.....AAAAA....',
        '..............',
        '.....A..A.....',
        '.....A...A....',
        '..............',
    ],
    'mouth_drink_lap': [
        '..............',
        '..............',
        '..............',
        '...AAAAAAAA...',
        '...AMTTTTTA...',
        '....ATTMTT....',
        '....ATTMTT....',
        '.....ATMTA....',
        '......TMT.....',
        '......TTT.....',
        '..............',
        '..............',
    ],
    'mouth_waver': [
        '..............',
        '..............',
        '..............',
        '..............',
        '....WWW...WW..',
        '..WW...WWW....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_cheek_worried': [
        '..............',
        '..........W...',
        '.........W....',
        '.........W....',
        '....WWWWWW....',
        '..WW.....W....',
        '.W.......W....',
        '..........W...',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_soft_smile': [
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '....W....W....',
        '.....WWWW.....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_pressed_hidden': [
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '...WWW..WWW...',
        '..W...WW...W..',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_thinking': [
        '..............',
        '..............',
        '..............',
        '..............',
        '....WWWWWW....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_cat': [
        '..............',
        '..............',
        '..............',
        '..............',
        '..W...WW...W..',
        '..W..W..W..W..',
        '...WW....WW...',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
    'mouth_mild_frown': [
        '..............',
        '..............',
        '..............',
        '..............',
        '.....WWWW.....',
        '....W....W....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
}

TEAR_ART = {
    # Approved r2 slim outlined teal welling pool (replaces 70d38ef30d/dc96140aab partial-alpha wet line)
    'tear_sheen_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...OBBBBBBO....',
        '...OUUUUUUO....',
        '....OOOOOO.....',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
    ],
    # Lowered slim outlined teal sheen (y=6..8) for +0.656 lifted squeezed-eye tears (zero occlusion of '>' eye)
    'tear_sheen_low_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...OBBBBBBO....',
        '...OUUUUUUO....',
        '....OOOOOO.....',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
    ],
    # Approved r2 medium outlined teal welling pool (teary, glazed_teary, yawn_b, dead_tongue,
    # side_teary, tongue_cry, teary_tongue, teary_pant)
    'tear_pool_l': [
        '...............',
        '...............',
        '...............',
        '....BBBBBB.....',
        '..OOUBUUBUOO...',
        '..OUUUUUUUUO...',
        '....OOOOOO.....',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
    ],
    # Fix #9: medium outlined teal pool lowered 1 row (y=4..7) so dying_closed eye fold stays 100% uncovered
    'tear_pool_low_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '....BBBBBB.....',
        '..OOUBUUBUOO...',
        '..OUUUUUUUUO...',
        '....OOOOOO.....',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
    ],
    # Approved r2 outlined teal streaming tear for cry A frame (starts at y=4..6 pool so 1 px > < eye stays 100% unbroken)
    'tear_cry_a_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...OBBBBBBO....',
        '..OOUUUUUUOO...',
        '....OOOOOO.....',
        '.....OUO.......',
        '.....OBO.......',
        '.....OUO.......',
        '....OUUO.......',
        '....OUBO.......',
        '.....OO........',
        '...............',
        '...............',
        '...............',
    ],
    # Opaque outlined teal puff_teary pool at y=10..12, below the squeezed eye.
    'tear_puff_l': [
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '....UBBBBBB....',
        '....OUUUUUUO...',
        '.....OOOOOOO...',
        '...............',
        '...............',
        '...............',
    ],
    # Opaque outlined teal long stream + drop for side_teary_b / tongue_cry_b (replaces partial-alpha 8ff9316def/a2d92d0aa0)
    'tear_stream_b_l': [
        '...............',
        '...............',
        '...............',
        '..O.........O..',
        '..OUBBBBBUUUO..',
        '...OUUUUUUUO...',
        '....OOUUUUO....',
        '......OUUO.....',
        '......OBUO.....',
        '......OBUO.....',
        '......OBUO.....',
        '.....OUBUUO....',
        '.....OUUUUO....',
        '......OUUO.....',
        '.......OO......',
        '...............',
    ],
}

DROOL_ART = {
    # Approved r2 slim teal drool sprites (y <= 9, zero dark-brown outline; drool_slim_b reuses existing 48de96a6e0)
    'drool_open_a': [
        '..............',
        '..............',
        '.........NN...',
        '.........VN...',
        '.........VNN..',
        '.........VNN..',
        '.........VN...',
        '.........NN...',
        '..............',
        '..............',
        '..............',
    ],
    'drool_slim_a': [
        '..............',
        '..............',
        '..............',
        '.........NN...',
        '.........VN...',
        '.........VNN..',
        '.........VNN..',
        '.........VN...',
        '.........NN...',
        '..............',
        '..............',
    ],
}

# ---------------------------------------------------------------------------
# Per-face slot classification across all 109 kept standard presets
# ---------------------------------------------------------------------------

BROW_ASSIGN = {}
for _kind, _fids in (
    # Normal / closed-eye brows (y=3..5 / y=4..5 / y=5 — bangs-clear on all 8 species, non-arch calm brow)
    ('brow_soft_calm', (
        'neutral', 'open_smile', 'happy', 'chewing',
        'drool', 'drool_b', 'open_drool', 'open_drool_b', 'sleep', 'sleep_b', 'sleepy',
        'yawn', 'yawn_b', 'pursed', 'shy_peek', 'sukkiri_dazed', 'sukkiri_tender',
        'thinking', 'drink_lap', 'licking', 'teary_smile', 'teary_smile_b',
    )),
    ('brow_relaxed_calm', (
        'closed_smile', 'satisfied', 'waking', 'flushed_smile', 'flushed_tongue',
    )),
    ('brow_flat_calm', (
        'dull', 'old_dead', 'dead_tongue', 'squashed',
    )),
    ('brow_worry_calm', (
        'ashamed', 'bad_taste_closed', 'bad_taste_small',
        'cold', 'cold_b', 'confused', 'confused_small', 'distaste', 'distaste_bleh',
        'distaste_grimace', 'dying', 'dying_b', 'dying_closed', 'dying_closed_b',
        'frozen', 'horrified', 'horrified_b', 'landing',
        'look_down', 'side_teary', 'side_teary_b',
        'squeezed_frown', 'squeezed_frown_b', 'teary', 'teary_b',
        'teary_frown', 'teary_frown_b', 'teary_pant', 'teary_pant_b',
        'teary_sleep', 'teary_sleep_b', 'teary_tongue', 'teary_tongue_b',
        'mouth_full', 'pressed_hidden',
    )),
    ('brow_worry_strong', (
        'cry', 'cry_b', 'open_cry', 'open_cry_b',
    )),
    ('brow_alarm', ('mouth_full_worried',)),
    ('brow_angry_strong', (
        'angry', 'angry_stare', 'down_angry', 'envy', 'hmph', 'impact', 'impact_teary',
        'puff_open',
        'smug', 'sneer', 'squeezed_cry_tears', 'sukkiri_smug', 'sukkiri_squeeze',
    )),
    # Tall-eye / lifted-eye brows (y=2..4 / y=3..4 — 1 full texel clear above 11x11 & lifted eyes)
    ('brow_soft_tall_calm', (
        'sparkle', 'endure',
        'blank_happy', 'sukkiri_grin', 'sukkiri_manic', 'flick_dull', 'hollow_smile',
    )),
    ('brow_flat_tall_calm', (
        'dry_dead',
    )),
    ('brow_worry_tall_calm', (
        'blank_confused', 'blank_frown', 'dying_blank', 'glazed_teary', 'glazed_teary_b',
        'non_yukkuri_rave', 'pressed_teary', 'surprise',
    )),
    ('brow_worry_tall_strong', (
        'blank_cry', 'blank_cry_b', 'pin_cry', 'pin_cry_b', 'tongue_cry', 'tongue_cry_b',
    )),
    ('brow_angry_tall_strong', (
        'pressed_cry', 'puff', 'puff_teary',
    )),
):
    for _fid in _fids:
        assert _fid not in BROW_ASSIGN, f'Duplicate brow assignment: {_fid}'
        BROW_ASSIGN[_fid] = _kind

BLUSH_NONE = frozenset({
    'dry_dead', 'dull', 'dying_closed', 'dying_closed_b', 'frozen',
    'non_yukkuri_rave', 'pressed_hidden', 'squashed', 'dead_tongue',
})
BLUSH_HAPPY = frozenset({
    'happy', 'open_smile', 'closed_smile', 'satisfied', 'smug', 'sparkle', 'sukkiri_tender',
})
BLUSH_FLUSH = frozenset({
    'angry_stare', 'ashamed', 'flushed_smile', 'flushed_tongue', 'licking', 'puff_open', 'shy_peek',
    'sukkiri_dazed', 'sukkiri_grin', 'sukkiri_manic', 'sukkiri_smug', 'sukkiri_squeeze',
    'teary_tongue', 'teary_tongue_b',
})

# Explicit eye overrides (left, right); faces not listed keep their existing canonical eye parts.
EYE_OVERRIDES = {
    'mouth_full_worried': ('eye_alarm', 'eye_alarm'),
    # Fix #2: rounded lower eye contour
    'look_down': ('eye_down', 'eye_down'),
    'down_angry': ('eye_down', 'eye_down'),
    'drink_lap': ('eye_down', 'eye_down'),
    'ashamed': ('eye_down', 'eye_down'),
    'distaste': ('eye_distaste', 'eye_distaste'),
    # Q2 Option B: clean 1 px Hakkei mirrored eyes
    'cold': ('eye_cold_l', 'eye_cold_r'),
    'cold_b': ('eye_cold_l', 'eye_cold_r'),
    'side_teary': ('eye_side_teary_l', 'eye_side_teary_r'),
    'side_teary_b': ('eye_side_teary_l', 'eye_side_teary_r'),
    # Closed-eye smile merge onto 1 px thin arc (2a7e89ac7d) + Fix #6 yawn
    'closed_smile': ('eye_happy', 'eye_happy'),
    'satisfied': ('eye_happy', 'eye_happy'),
    'yawn': ('eye_happy', 'eye_happy'),
    'yawn_b': ('eye_happy', 'eye_happy'),
    # Clean 1 px sleep arc merge (5977a2811d): Fix #8 teary_sleep, Fix #11 sleepy L, sukkiri_tender
    'teary_sleep': ('eye_sleep', 'eye_sleep'),
    'teary_sleep_b': ('eye_sleep', 'eye_sleep'),
    'sukkiri_tender': ('eye_sleep', 'eye_sleep'),
    'sleepy': ('eye_sleep', 'eye_neutral'),
    # Round 5: sneer reverted to r3 lidded eyes (shared with sukkiri_smug)
    'sneer': ('eye_smug_l', 'eye_smug_r'),
    # Round 4 Item 2: unified even-weight 1 px > < squeezed eye pair across all 16 squeezed-eye faces
    'cry': ('eye_squeeze_l', 'eye_squeeze_r'),
    'cry_b': ('eye_squeeze_l', 'eye_squeeze_r'),
    'puff': ('eye_squeeze_l', 'eye_squeeze_r'),
    'puff_teary': ('eye_squeeze_l', 'eye_squeeze_r'),
    'squeezed_cry_tears': ('eye_squeeze_l', 'eye_squeeze_r'),
    'squeezed_frown': ('eye_squeeze_l', 'eye_squeeze_r'),
    'squeezed_frown_b': ('eye_squeeze_l', 'eye_squeeze_r'),
    'landing': ('eye_squeeze_l', 'eye_squeeze_r'),
    'distaste_grimace': ('eye_squeeze_l', 'eye_squeeze_r'),
    'distaste_bleh': ('eye_squeeze_l', 'eye_squeeze_r'),
    'frozen': ('eye_squeeze_l', 'eye_squeeze_r'),
    'bad_taste_closed': ('eye_squeeze_l', 'eye_squeeze_r'),
    'bad_taste_small': ('eye_squeeze_l', 'eye_squeeze_r'),
    'impact': ('eye_squeeze_l', 'eye_squeeze_r'),
    'impact_teary': ('eye_squeeze_l', 'eye_squeeze_r'),
    'sukkiri_squeeze': ('eye_squeeze_l', 'eye_squeeze_r'),
    # Fix #9: compact dying_closed double-fold
    'dying_closed': ('eye_dying_closed_l', 'eye_dying_closed_r'),
    'dying_closed_b': ('eye_dying_closed_l', 'eye_dying_closed_r'),
    # Fix #10: standard closed-eye pressed_hidden
    'pressed_hidden': ('eye_pressed', 'eye_pressed'),
    # Fix #12 + Q4 Opt A: 11x11 matte-grey pin_cry/tongue_cry + opaque dry_dead
    'pin_cry': ('eye_pin_cry', 'eye_pin_cry'),
    'pin_cry_b': ('eye_pin_cry', 'eye_pin_cry'),
    'tongue_cry': ('eye_pin_cry', 'eye_pin_cry'),
    'tongue_cry_b': ('eye_pin_cry', 'eye_pin_cry'),
    'dry_dead': ('eye_dry_dead', 'eye_dry_dead'),
}

# Explicit mouth overrides; faces not listed keep their already-canonical mouth part.
MOUTH_OVERRIDES = {
    'look_down': 'mouth_confused',
    # Fix #3 / Round 5: smug V-mouth + r3 sneer V-smirk
    'smug': 'mouth_smug_v',
    'sneer': 'mouth_sneer_v',
    # Fix #4: slim 1 px envy sulk
    'envy': 'mouth_envy',
    # Fix #5: shortened closed_smile
    'closed_smile': 'mouth_closed_smile',
    # Fix #6: unified 14x12 yawn A/B
    'yawn': 'mouth_yawn_a',
    'yawn_b': 'mouth_yawn_b',
    # Fix #7: smooth hmph frown
    'hmph': 'mouth_hmph',
    # Clean 1 px angry_stare scowl
    'angry_stare': 'mouth_angry_stare',
    # Fix #8: clean symmetric teary_sleep A/B mouth (zero scale hack)
    'teary_sleep': 'mouth_teary_sleep',
    'teary_sleep_b': 'mouth_teary_sleep',
    # Fix #11 + A/B swap fix: clean symmetric sleep / sleep_b / sleepy mouth
    'sleep': 'mouth_sleep',
    'sleep_b': 'mouth_sleep',
    'sleepy': 'mouth_sleep',
    # Replace 28x24 + @220 halo 351094a83d
    'blank_confused': 'mouth_tiny_pout',
    'confused_small': 'mouth_tiny_pout',
    'landing': 'mouth_tiny_pout',
    'puff_teary': 'mouth_puff',
    'angry': 'mouth_open_scowl',
    'down_angry': 'mouth_angry',
    'pressed_teary': 'mouth_angry',
    'squeezed_frown': 'mouth_grieving',
    'squeezed_frown_b': 'mouth_grieving',
    # Replace 28x24 c7733b57ea (and fix teary_frown_b A/B swap)
    'side_teary': 'mouth_frown_open_sm',
    'side_teary_b': 'mouth_frown_open_sm',
    'squashed': 'mouth_frown_open_sm',
    'teary_frown': 'mouth_frown_open_sm',
    'teary_frown_b': 'mouth_frown_open_sm',
    # Replace 28x24 c65e88644f (and fix horrified_b A/B swap)
    'blank_frown': 'mouth_frown_open_wide',
    'horrified': 'mouth_frown_open_wide',
    'horrified_b': 'mouth_frown_open_wide',
    # Replace 28x24 dc295ad406
    'dead_tongue': 'mouth_dead_tongue',
    # Native small open wince mouth (replaces scale=[0.7, 0.65, 1] on cry mouth)
    'bad_taste_small': 'mouth_bad_taste_small',
    # Deep-brown wide-open cry mouth (replaces warm-brown 89d9d82b75 on wide shouts/cries)
    'blank_cry': 'mouth_cry',
    'blank_cry_b': 'mouth_cry',
    'cry': 'mouth_cry',
    'cry_b': 'mouth_cry',
    'impact': 'mouth_impact',
    'impact_teary': 'mouth_impact',
    'open_cry': 'mouth_cry',
    'open_cry_b': 'mouth_cry',
    'pin_cry': 'mouth_cry',
    'pin_cry_b': 'mouth_cry',
    'pressed_cry': 'mouth_cry',
    'squeezed_cry_tears': 'mouth_cry',
    'sukkiri_squeeze': 'mouth_cry',
    'surprise': 'mouth_cry',
    # Canonical #48352e open_smile mouth (replaces #49362d b8bb63ec30)
    'open_smile': 'mouth_open_smile',
    'happy': 'mouth_open_smile',
    'sparkle': 'mouth_open_smile',
    'blank_happy': 'mouth_open_smile',
    'flushed_smile': 'mouth_open_smile',
    'teary_smile': 'mouth_open_smile',
    'teary_smile_b': 'mouth_open_smile',
    'flick_dull': 'mouth_open_smile',
    'hollow_smile': 'mouth_open_smile',
    'non_yukkuri_rave': 'mouth_open_smile',
    # Canonical #a65448/#dc8974 chew/drool mouth (replaces #a05044/#d37f73 8023c0288f)
    'chewing': 'mouth_chew',
    'drool': 'mouth_chew',
    'drool_b': 'mouth_chew',
    'satisfied': 'mouth_chew',
    'waking': 'mouth_chew',
    # Cleaned open_drool mouth (canonical #48352e, bottom spike trimmed)
    'open_drool': 'mouth_open_drool',
    'open_drool_b': 'mouth_open_drool',
    # Canonical #48352e on other wide/open mouths
    'tongue_cry': 'mouth_tongue_cry',
    'tongue_cry_b': 'mouth_tongue_cry',
    'teary_pant': 'mouth_teary_pant',
    'teary_pant_b': 'mouth_teary_pant',
    'drink_lap': 'mouth_drink_lap',
    'licking': 'mouth_drink_lap',
    # Cleaned opaque dry_dead mouth
    'dry_dead': 'mouth_dry_dead',
    # Warm-brown #805044 on soft/small closed mouths
    'puff': 'mouth_puff',
    'puff_open': 'mouth_puff',
    'pursed': 'mouth_pursed',
    'mouth_full': 'mouth_cheek_stuffed',
    'mouth_full_worried': 'mouth_cheek_worried',
    'ashamed': 'mouth_mild_frown',
    'cold': 'mouth_waver',
    'cold_b': 'mouth_waver',
    'endure': 'mouth_waver',
    'frozen': 'mouth_waver',
    'old_dead': 'mouth_waver',
    'bad_taste_closed': 'mouth_cheek_stuffed',
    'distaste_bleh': 'mouth_cheek_stuffed',
    'shy_peek': 'mouth_soft_smile',
    'sukkiri_tender': 'mouth_soft_smile',
    'pressed_hidden': 'mouth_pressed_hidden',
    'thinking': 'mouth_thinking',
    'sukkiri_smug': 'mouth_cat',
    'distaste': 'mouth_mild_frown',
}

# Opaque outlined teal tear assignments (B frames in author_tear_frames.PAIRS are then derived from A).
TEAR_ASSIGN = {
    # Slim outlined teal welling pool (replaces 70d38ef30d/dc96140aab)
    'blank_cry': 'tear_sheen',
    'blank_frown': 'tear_sheen',
    'cold': 'tear_sheen',
    'dying': 'tear_sheen',
    'dying_blank': 'tear_sheen',
    'frozen': 'tear_sheen',
    'horrified': 'tear_sheen',
    'open_cry': 'tear_sheen',
    'pressed_cry': 'tear_sheen',
    'pressed_teary': 'tear_sheen',
    'squeezed_cry_tears': 'tear_sheen',
    'squeezed_frown': 'tear_sheen',
    'teary_frown': 'tear_sheen',
    'teary_sleep': 'tear_sheen',
    'teary_smile': 'tear_sheen',
    'yawn': 'tear_sheen',
    # Lowered slim outlined teal sheen (y=6..8) for +0.656 lifted squeezed-eye tears (zero occlusion)
    'bad_taste_closed': 'tear_sheen_low',
    'bad_taste_small': 'tear_sheen_low',
    'impact_teary': 'tear_sheen_low',
    # Medium outlined teal welling pool
    'teary': 'tear_pool',
    'glazed_teary': 'tear_pool',
    'yawn_b': 'tear_pool',
    'dead_tongue': 'tear_pool',
    'side_teary': 'tear_pool',
    'tongue_cry': 'tear_pool',
    'teary_tongue': 'tear_pool',
    'teary_pant': 'tear_pool',
    # Fix #9: lowered medium outlined teal pool for dying_closed (clears eye_dying_closed_l y=5..8)
    'dying_closed': 'tear_pool_low',
    # Streaming cry A tear
    'cry': 'tear_cry_a',
    # Puff-lifted welling tear
    'puff_teary': 'tear_puff',
    # Long stream + drop B tear for side_teary_b / tongue_cry_b
    'side_teary_b': 'tear_stream_b',
    'tongue_cry_b': 'tear_stream_b',
    # Note: pin_cry keeps its existing opaque outlined teal pool (97ba504385/0c07c0e278).
}

DROOL_ASSIGN = {
    'drool': 'drool_slim_a',
    'drool_b': 'drool_slim_b',
    'open_drool': 'drool_open_a',
    'open_drool_b': 'drool_slim_b',
    'sleep': 'drool_slim_a',
    'sleep_b': 'drool_slim_b',
    'sleepy': 'drool_slim_b',
    'waking': 'drool_slim_b',
}

# Clean per-face geometry_offsets (zero brow/blush offsets, zero 28x24 mouth scale hacks,
# zero eye scale hacks except untouched unfocused grey eye; 1:1 A/B tear offsets).
CLEAN_TEAR_DOWN = {'face_tear_left': {'position': [0, -0.145, 0]}, 'face_tear_right': {'position': [0, -0.145, 0]}}
CLEAN_TEAR_UP_SQUEEZE = {'face_tear_left': {'position': [0, 0.656, 0]}, 'face_tear_right': {'position': [0, 0.656, 0]}}
CLEAN_PUFF_MOUTH = {'face_mouth': {'position': [0, -0.053, 0], 'scale': [0.75, 0.85, 1]}}
CLEAN_PUFF_EYES = {'face_eye_left': {'position': [0, 1.219, 0]}, 'face_eye_right': {'position': [0, 1.219, 0]}}

OFFSET_OVERRIDES = {
    'bad_taste_closed': copy.deepcopy(CLEAN_TEAR_UP_SQUEEZE),
    'bad_taste_small': copy.deepcopy(CLEAN_TEAR_UP_SQUEEZE),
    'blank_confused': {},
    'blank_frown': copy.deepcopy(CLEAN_TEAR_DOWN),
    'cold': copy.deepcopy(CLEAN_TEAR_DOWN),
    'cold_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'confused_small': {},
    'cry_b': {},
    'dead_tongue': {'face_tear_left': {'position': [0, 0.385, 0]}, 'face_tear_right': {'position': [0, 0.385, 0]}},
    'down_angry': {},
    'dry_dead': {},
    'dying': copy.deepcopy(CLEAN_TEAR_DOWN),
    'dying_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'dying_blank': copy.deepcopy(CLEAN_TEAR_DOWN),
    'frozen': copy.deepcopy(CLEAN_TEAR_DOWN),
    'horrified': {},
    'horrified_b': {},
    'impact': {},
    'impact_teary': copy.deepcopy(CLEAN_TEAR_UP_SQUEEZE),
    'landing': {},
    'open_cry': copy.deepcopy(CLEAN_TEAR_DOWN),
    'open_cry_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'pressed_cry': copy.deepcopy(CLEAN_TEAR_DOWN),
    'pressed_teary': copy.deepcopy(CLEAN_TEAR_DOWN),
    'puff': {**copy.deepcopy(CLEAN_PUFF_EYES), **copy.deepcopy(CLEAN_PUFF_MOUTH)},
    'puff_open': {'face_eye_left': {'position': [0, -0.06, 0]}, 'face_eye_right': {'position': [0, -0.06, 0]}, **copy.deepcopy(CLEAN_PUFF_MOUTH)},
    'puff_teary': {'face_tear_left': {'position': [0, 1.59, 0]}, 'face_tear_right': {'position': [0, 1.59, 0]}},
    'pursed': copy.deepcopy(CLEAN_PUFF_MOUTH),
    'side_teary': {
        'face_tear_left': {'scale': [0.85, 0.85, 1], 'position': [0.3, -0.21125, 0]},
        'face_tear_right': {'scale': [0.85, 0.85, 1], 'position': [-0.3, -0.21125, 0]},
    },
    'side_teary_b': {
        'face_tear_left': {'scale': [0.85, 0.85, 1], 'position': [0.3, -0.21125, 0]},
        'face_tear_right': {'scale': [0.85, 0.85, 1], 'position': [-0.3, -0.21125, 0]},
    },
    'smug': {},
    'squashed': {},
    'squeezed_frown': {},
    'squeezed_frown_b': {},
    'sukkiri_squeeze': {},
    'teary_b': {},
    'teary_frown': copy.deepcopy(CLEAN_TEAR_DOWN),
    'teary_frown_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'teary_pant': copy.deepcopy(CLEAN_TEAR_DOWN),
    'teary_pant_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'teary_sleep': {},
    'teary_sleep_b': {},
    'teary_smile': copy.deepcopy(CLEAN_TEAR_DOWN),
    'teary_smile_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'tongue_cry': copy.deepcopy(CLEAN_TEAR_DOWN),
    'tongue_cry_b': copy.deepcopy(CLEAN_TEAR_DOWN),
    'yawn_b': {},
}


def build_parts():
    """Return ({part_key: (rel_path, png_bytes, size)}, {part_key: rel_path})."""
    built = {}

    def register(key, im):
        rel, data = fp.encode_part(im)
        built[key] = (rel, data, list(im.size))
        if key.endswith('_l'):
            rkey = key[:-2] + '_r'
            rim = fp.mirror_lr(im)
            rrel, rdata = fp.encode_part(rim)
            built[rkey] = (rrel, rdata, list(rim.size))

    for group in (BROW_ART, EYE_ART, MOUTH_ART, TEAR_ART, DROOL_ART):
        for key, rows in group.items():
            register(key, fp.draw_grid(rows, DRAW_PAL))

    # Mirrored right partners (keeping existing canonical L files untouched, fixing legacy 1-2 px R asymmetry)
    flush_l = Image.open(LIB / fp.part_path(fp.STD_PARTS['blush_flush_l'])).convert('RGBA')
    register('blush_flush_r', fp.mirror_lr(flush_l))
    angry_l = Image.open(LIB / fp.part_path(fp.STD_PARTS['brow_angry_strong_l'])).convert('RGBA')
    register('brow_angry_strong_r', fp.mirror_lr(angry_l))

    paths = {k: v[0] for k, v in built.items()}
    # Standard unchanged reusable parts (reused directly so legacy hash filenames stay untouched)
    for key, prefix in (
        ('no_blush', fp.STD_PARTS['no_blush']),
        ('blush_normal_l', fp.STD_PARTS['blush_normal_l']),
        ('blush_normal_r', fp.STD_PARTS['blush_normal_r']),
        ('blush_happy_l', fp.STD_PARTS['blush_happy_l']),
        ('blush_happy_r', fp.STD_PARTS['blush_happy_r']),
        ('blush_flush_l', fp.STD_PARTS['blush_flush_l']),
        ('brow_angry_strong_l', fp.STD_PARTS['brow_angry_strong_l']),
        ('eye_neutral', fp.STD_PARTS['eye_neutral']),
        ('eye_happy', fp.STD_PARTS['eye_happy']),
        ('eye_sleep', fp.STD_PARTS['eye_sleep']),
        ('eye_smug_l', '4e7eae754f'),
        ('eye_smug_r', '8ea6755ac7'),
        ('mouth_angry', fp.STD_PARTS['mouth_angry']),
        ('mouth_confused', 'd9daf979e2'),
        ('drool_slim_b', fp.STD_PARTS['drool_slim']),
    ):
        paths[key] = fp.part_path(prefix)
    return built, paths


def pair_paths(paths, base_key):
    if base_key + '_l' in paths:
        return paths[base_key + '_l'], paths[base_key + '_r']
    return paths[base_key], paths[base_key]


def compute_all():
    """Return (files_to_write, orphan_pngs_to_delete)."""
    built, paths = build_parts()
    files = {}
    part_meta = {}
    for rel, data, size in built.values():
        files[LIB / rel] = data
        part_meta[Path(rel).stem] = dict(path=rel, size=size, sha256=hashlib.sha256(data).hexdigest())

    index = fp.read_json(LIB / 'expressions/index.json')
    presets = {fid: fp.read_json(LIB / ref) for fid, ref in sorted(index['presets'].items())}
    kept_ids = sorted(fid for fid in presets if fid not in EXCLUDED)
    assert set(BROW_ASSIGN) == set(kept_ids), (
        f'BROW_ASSIGN mismatch: missing={set(kept_ids)-set(BROW_ASSIGN)}, extra={set(BROW_ASSIGN)-set(kept_ids)}'
    )

    # Pass 1: apply all unified non-derived slots + offsets to kept presets
    updated = {}
    for fid in kept_ids:
        preset = copy.deepcopy(presets[fid])
        p = preset['parts']

        # Brows
        p['face_brow_left'], p['face_brow_right'] = pair_paths(paths, BROW_ASSIGN[fid])

        # Blush
        if fid in BLUSH_NONE:
            p['face_blush_left'] = p['face_blush_right'] = paths['no_blush']
        elif fid in BLUSH_HAPPY:
            p['face_blush_left'], p['face_blush_right'] = paths['blush_happy_l'], paths['blush_happy_r']
        elif fid in BLUSH_FLUSH:
            p['face_blush_left'], p['face_blush_right'] = paths['blush_flush_l'], paths['blush_flush_r']
        else:
            p['face_blush_left'], p['face_blush_right'] = paths['blush_normal_l'], paths['blush_normal_r']

        # Eyes (NEVER touch unfocused grey eye on its 5 faces)
        if fid in EYE_OVERRIDES:
            assert fid not in UNFOCUSED_EYE_FACES
            el, er = EYE_OVERRIDES[fid]
            p['face_eye_left'], p['face_eye_right'] = paths[el], paths[er]

        # Mouth
        if fid in MOUTH_OVERRIDES:
            p['face_mouth'] = paths[MOUTH_OVERRIDES[fid]]

        # Tears
        if fid in TEAR_ASSIGN:
            p['face_tear_left'], p['face_tear_right'] = pair_paths(paths, TEAR_ASSIGN[fid])

        # Drool
        if fid in DROOL_ASSIGN:
            p['face_effect_mouth'] = paths[DROOL_ASSIGN[fid]]

        # Geometry offsets
        if fid in UNFOCUSED_EYE_FACES:
            # Preserve unfocused grey eye offsets verbatim; drop brow/blush/tear stretch offsets
            old_off = preset.get('geometry_offsets', {})
            new_off = {k: copy.deepcopy(v) for k, v in old_off.items() if k in ('face_eye_left', 'face_eye_right')}
            if new_off:
                preset['geometry_offsets'] = new_off
            else:
                preset.pop('geometry_offsets', None)
        elif fid in OFFSET_OVERRIDES:
            new_off = copy.deepcopy(OFFSET_OVERRIDES[fid])
            if new_off:
                preset['geometry_offsets'] = new_off
            else:
                preset.pop('geometry_offsets', None)

        updated[fid] = preset

    # Pass 2: derive tear-flow B frames using the exact same logic as author_tear_frames.py
    reg = fp.read_json(LIB / 'expressions/registry.json')['faces']
    animations = {a: dict(frames=[a, a + '_b'], frame_ticks=row['frame_ticks']) for a, row in reg.items() if 'frame_ticks' in row}
    for ident in tear_frames.PAIRS:
        a_id, b_id = animations[ident]['frames']
        a = updated[a_id]
        b = updated[b_id]
        for slot in tear_frames.SLOTS:
            name, data = tear_frames.flow(a, b, slot, ident == 'cry', pending=files)
            files[LIB / name] = data
            part_meta[Path(name).stem] = dict(path=name, size=list(tear_frames.SIZE), sha256=hashlib.sha256(data).hexdigest())
            b['parts'][slot] = name
            if 'donors' in b.get('recipe', {}):
                b['recipe']['donors'][slot] = a.get('review_code', a_id)
        if 'recipe' in b:
            b['recipe']['tears'] = f"tear flow from {a.get('review_code', a_id)} pool (tools/author_tear_frames.py)"

    # glazed_teary_b inherits teary_b's newly generated outlined-teal spilled tear
    updated['glazed_teary_b']['parts']['face_tear_left'] = updated['teary_b']['parts']['face_tear_left']
    updated['glazed_teary_b']['parts']['face_tear_right'] = updated['teary_b']['parts']['face_tear_right']

    # Serialize updated presets
    for fid, preset in updated.items():
        files[LIB / index['presets'][fid]] = (json.dumps(preset, ensure_ascii=False, indent=2) + '\n').encode('utf-8')

    # Pass 3: compute full referenced part set (including untouched EXCLUDED presets!) and sync parts/index.json
    referenced = set()
    for fid, preset in presets.items():
        cur = updated.get(fid, preset)
        referenced.update(cur['parts'].values())

    parts_dir = LIB / 'expressions/parts'
    old_index = fp.read_json(parts_dir / 'index.json')
    new_index = {}
    for rel in sorted(referenced):
        stem = Path(rel).stem
        if stem in part_meta:
            new_index[stem] = part_meta[stem]
        elif stem in old_index:
            new_index[stem] = old_index[stem]
        else:
            p = LIB / rel
            data = p.read_bytes()
            with Image.open(p) as im:
                size = list(im.size)
            new_index[stem] = dict(path=rel, size=size, sha256=hashlib.sha256(data).hexdigest())
    files[parts_dir / 'index.json'] = (json.dumps(new_index, indent=2) + '\n').encode('utf-8')

    # Drop only PNGs in files that are unreferenced (none expected), and collect on-disk orphans to delete
    files = {k: v for k, v in files.items()
             if not str(k.relative_to(LIB).as_posix()).startswith('expressions/parts/')
             or k.name == 'index.json'
             or k.relative_to(LIB).as_posix() in referenced}
    orphans = sorted(p for p in parts_dir.glob('*.png') if ('expressions/parts/' + p.name) not in referenced)
    return files, orphans


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--check', action='store_true')
    args = ap.parse_args(argv)
    files, orphans = compute_all()
    if args.check:
        for path, data in sorted(files.items()):
            assert path.is_file() and path.read_bytes() == data, f'Outdated unified face file: {path}'
        assert not orphans, f'Unremoved orphan face parts: {[p.name for p in orphans]}'
        print(f'face parts unify verified ({len(files)} files, 0 orphans)')
        return 0
    for path, data in sorted(files.items()):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    for orphan in orphans:
        orphan.unlink()
    print(f'face parts unify written ({len(files)} files, {len(orphans)} orphan part(s) removed)')
    return 0


if __name__ == '__main__':
    sys.exit(main())
