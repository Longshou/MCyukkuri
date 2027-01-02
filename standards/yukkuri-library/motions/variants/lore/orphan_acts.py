"""An orphan and those who may take it in (user 2026-12-30): movement and face carry it, crying and words are few and far apart.

As care_acts.py: every act is a handful of numbers here and becomes a lore row (height, pitch, yaw, roll, reach and sway keys, hops, faces), played by
any body with its whole weight. Hair and braid only follow, except in the first nuzzle (`STRANDS`). Two bodies in contact are a pair of rows on one clock; `near` is the share of the way to
the other's skin, measured in the game on the two as they stand (pose/SkinGap). Marks in a row are the moments the game acts on.

    <py> standards/yukkuri-library/motions/variants/lore/orphan_acts.py --write     # the rows into recipe.json
    <py> standards/yukkuri-library/motions/variants/lore/orphan_acts.py --check     # recipe.json has these rows

Times in seconds, heights as a share of the body, angles in degrees: a negative pitch leans toward the face, a positive yaw turns the face toward
the body's own right (-X), a positive sway goes to its own left (+X).
"""
from pathlib import Path
import argparse, json

from care_acts import EASED, merge, recipe_text, row

HERE = Path(__file__).resolve().parent
FAMILY = 'orphan'
CLIPS = {}
USER = 'User 2026-12-30: taking in an orphan is carried by movement and face, quietly. '
WILD = ['not_house']


def mirrored(clip):
    """The same act to the other side."""
    return {k: [[t, round(-v, 4)] for t, v in clip[k]] for k in ('yaw_keys', 'roll_keys', 'sway_keys') if k in clip}


# ---- alone --------------------------------------------------------------------------------------------------------------------------
# Two sobs that jerk it up from inside, a third one later, a long breath out; then it rises on its toes, looks to one side and the other, and nobody is there.
CLIPS['lone_sob'] = row('缩着小声抽泣，抬头找一圈又低下去', 9.6, [[0, 4.6, 'squeezed_frown'], [4.6, 8.2, 'holding_tears'], [8.2, 9.6, 'forlorn']],
    dict(height_keys=[[0, .95], [.95, .93], [1.08, 1.02], [1.32, .925], [1.46, .995], [1.75, .91], [2.6, .94], [3.1, .92], [3.23, 1.01], [3.55, .905], [4.5, .94], [4.9, .92], [5.45, 1.09], [6.35, 1.06], [6.75, 1.03], [7.2, 1.1], [7.8, 1.07], [8.6, .91], [9.1, .965], [9.6, .95]],
         pitch_keys=[[0, -8], [.95, -8], [1.08, -3], [1.32, -10], [1.46, -5], [1.75, -11], [2.6, -9], [3.1, -10], [3.23, -4], [3.55, -11], [4.9, -9], [5.45, 4], [7.8, 3], [8.6, -11], [9.6, -8]],
         roll_keys=[[.95, 0], [1.08, 2.5], [1.32, -1], [1.46, 1.5], [1.75, 0], [3.1, 0], [3.23, -2.5], [3.55, 1], [4, 0]],
         yaw_keys=[[4.95, 0], [5.55, 40], [6.4, 36], [7.15, -38], [7.85, -34], [8.6, 0]]),
    loop=True, requires=WILD, markers={'sob': 1.05, 'sob_again': 3.2, 'look': 5.45, 'sink': 8.2},
    lore=USER+'wiki/pages/take-it-easy.md: an orphan believes its family comes back. Project design: the sobs jerk it from inside, then it looks about for them.',
    triggers=['orphan: alone, nobody near'])

# Following somebody at a distance, it is looked at: it stops short, stiff, looks elsewhere as if by chance, peeps, is seen again, and turns back small.
CLIPS['trail_stop'] = row('悄悄跟着，被看见就站住装没事，再偷看一眼', 6.2, [[0, 1.45, 'holding_tears'], [1.45, 4.35, 'confused_small'], [4.35, EASED, 'holding_tears']],
    dict(height_keys=[[.14, .9], [.4, 1.12], [.62, 1.07], [1.25, 1.09], [1.7, .94], [2.2, .97], [2.6, .94], [3.0, .97], [3.4, 1.03], [3.75, 1.02], [3.98, .92], [4.5, .94], [5.4, .97], [5.8, 1.02]],
         pitch_keys=[[.14, -9], [.42, 6], [.65, 3], [1.25, 3], [1.7, -5], [3.1, -4], [3.4, 1], [3.75, 1], [4.0, -7], [4.6, -6], [5.3, 4], [5.9, 3]],
         yaw_keys=[[1.3, 0], [1.8, 74], [3.05, 78], [3.4, 34], [3.72, 32], [3.98, 80], [4.55, 72], [5.3, 0]],
         roll_keys=[[1.75, 0], [2.1, 4], [2.5, -4], [2.9, 3], [3.2, 0]],
         reach_keys=[[0, 0], [.14, .09], [.4, .02], [4.5, 0], [4.62, 0], [4.85, -.09], [5.05, -.09], [5.3, -.16], [5.75, -.16]],
         hops=[[4.55, 4.62, 4.85, 4.95, .06, .4], [5.0, 5.06, 5.28, 5.4, .06, .4]]),
    requires=WILD, markers={'freeze': .4, 'peep': 3.4, 'back': 4.6},
    lore=USER+'Project design: a child that wants to come along and does not dare. Played from its walk, on the spot; the last two small hops carry it back a sixth of its height.',
    triggers=['orphan: following, looked at'])

# ---- the grown one ------------------------------------------------------------------------------------------------------------------
# Half a step to it, and stops; over to her own children; down to the food; back to it; to and fro, a small shake of the head, a long breath.
CLIPS['torn_look'] = row('迈出半步又停下，看看自己的孩子、看看吃的，拿不定主意', 9.8, [[0, 1.8, 'curious'], [1.8, 3.55, 'search_here'], [3.55, 5.2, 'concerned'], [5.2, 8.3, 'anxious_wait'], [8.3, EASED, 'concerned']],
    dict(height_keys=[[.35, 1.09], [.7, 1.03], [1.35, .93], [1.75, .97], [2.35, 1.06], [2.9, 1.04], [3.3, 1.06], [4.1, .92], [4.5, .945], [4.95, .92], [5.5, 1.02], [6.05, .94], [6.6, 1.06], [7.15, .93], [7.55, .98], [8.2, .98], [8.6, 1.09], [9.25, .93]],
         pitch_keys=[[.35, 4], [.75, 0], [1.35, -8], [1.75, -5], [2.35, 2], [3.3, 2], [4.1, -11], [4.95, -10], [5.5, 0], [6.05, -8], [6.6, 6], [7.15, -8], [7.6, -4], [8.2, -4], [8.6, 5], [9.25, -7]],
         yaw_keys=[[1.75, 0], [2.35, 64], [3.3, 60], [4.1, -46], [4.95, -42], [5.5, 0], [7.35, 0], [7.5, 11], [7.7, -11], [7.9, 9], [8.15, 0]],
         roll_keys=[[2.3, 0], [2.8, 3], [3.3, 0], [5.6, 0], [6.05, 3], [6.6, -3], [7.15, 3], [7.5, 0]],
         reach_keys=[[.75, 0], [1.05, .16], [1.75, .16], [2.35, .06], [5.5, .06], [6.05, .19], [6.6, -.06], [7.15, .2], [7.6, .14], [8.6, .02], [9.4, 0]],
         hops=[[.7, .78, 1.05, 1.2, .07, .5]]),
    requires=WILD, markers={'step': 1.05, 'children': 2.35, 'food': 4.1, 'back': 5.5, 'decide': 8.6},
    lore=USER+'wiki/setting/mind.md: the same event parts by the numbers; one with mouths of her own to feed weighs them first. Project design: weight forward is yes, weight back is no; it ends undecided, what comes next is the answer.',
    triggers=['orphan: seen by a grown one that has children or is short of food; children to her right'])
CLIPS['torn_look_left'] = dict(base='torn_look', label='同上，自己的孩子在左边', faces=[[a, b, 'search_there' if f == 'search_here' else f] for a, b, f in CLIPS['torn_look']['faces']],
                               **mirrored(CLIPS['torn_look']), lore='torn_look with the children to her left and the food to her right.', triggers=['orphan: as torn_look, children to her left'])

# ---- the first nuzzle, one clock -----------------------------------------------------------------------------------------------------
D = 12.4
TOUCH, LEAN, LET = 5.35, 7.7, 11.3
# The strands that can act (Marisa's braid, Reimu's side locks, Patchouli's cheek locks) say the same as the body, from the tip, in acts the
# library has (`curl_limb`): the feeling tip of a child in her arm (kin_nestle), the strand drawn up small (kin_hug `sink`), the lock laid behind the
# head where two cheeks meet (snuggle), the limb laid round a young (kin_hug), here round one that stands before her and not at her side.
CARE = json.loads((HERE/'recipe.json').read_text(encoding='utf-8'))['clips']
NESTLE, HUG, SNUGGLE = (CARE[n]['curl_limb']['poses'] for n in ('kin_nestle_left', 'kin_hug_right', 'snuggle_right'))
STRANDS = {
    'feel': dict(NESTLE['touch'], front=[70, 72, 74, 76, 78, 80, 80]), 'slack': NESTLE['loose'], 'rest_on': NESTLE['snug'],
    'stretch': dict(curl=[2, 6, 14, 28, 46, 62, 72], front=[70, 72, 74, 76, 78, 80, 80]), 'drawn_in': HUG['sink'],
    'behind': SNUGGLE['back'], 'aside': SNUGGLE['out'],
}
# The limb she lays round it, for a partner of her own size (wide of it) and for a tiny one (its tip right behind it): the game mixes the two by the
# sizes of the two as they stand (pose/SkinGap.part: half and half for a child two thirds of her, three quarters for one of .45), so it lies along every child.
WIDE = {
    'open': dict(curl=[6, 20, 42, 66, 84, 92, 94], front=[42, 42, 42, 43, 44, 46, 48]),
    'round': dict(curl=[9, 24, 47, 68, 80, 80, 74], front=[42, 37, 36, 36, 38, 46, 60]),
    'stroke': dict(curl=[9, 24, 47, 68, 78, 72, 62], front=[42, 36, 34, 34, 35, 40, 50]),
}
TIGHT = {
    'open': dict(curl=[6, 20, 42, 66, 84, 92, 94], front=[56, 58, 60, 62, 65, 67, 69]),
    'round': dict(curl=[8, 21, 44, 65, 80, 83, 77], front=[81, 86, 88, 94, 106, 127, 142]),
    'stroke': dict(curl=[8, 21, 44, 65, 75, 67, 53], front=[81, 86, 88, 94, 108, 133, 152]),
}
UNDER_CLOTH = dict(curl=[2, 8, 22, 42, 60, 70, 72], front=[72, 73, 74, 75, 76, 78, 80])
limb = lambda *names, **own: dict(poses={**{n: STRANDS[n] for n in names}, **own})
# Patchouli's cheek locks are thick and lie before her cheeks: they draw in half as far and a little outward, or they would hide her mouth.
HEAVY = dict(feel=dict(curl=[0, 1, 4, 10, 20, 32, 42], front=[40, 44, 48, 52, 54, 56, 56]), stretch=dict(curl=[1, 4, 10, 20, 32, 42, 50], front=[40, 44, 48, 52, 54, 56, 56]),
             drawn_in=dict(curl=[0, 2, 7, 16, 30, 46, 58], front=[40, 42, 44, 46, 46, 46, 46]))
CLIPS['shy_lean'] = row('怯怯靠上去：挪一步停一停，缩回来，碰一下，再整个贴上', D, [[0, 3.35, 'confused_small'], [3.35, 7.45, 'holding_tears'], [7.45, 9.5, 'teary_smile'], [9.5, EASED, 'closed_smile']],
    dict(height_keys=[[.5, .95], [.9, .97], [1.5, .94], [2.0, 1.03], [2.6, .97], [3.1, 1.07], [3.5, .9], [4.3, .95], [4.8, 1.0], [TOUCH, 1.13], [5.6, 1.1], [5.9, .9], [6.7, .96], [7.1, 1.0], [LEAN, 1.1], [8.4, 1.03], [8.9, 1.13], [9.4, 1.03], [9.9, 1.12], [10.5, 1.05], [LET, 1.05], [11.9, 1.0]],
         pitch_keys=[[.5, -7], [1.1, -6], [2.0, 5], [2.4, 0], [3.1, 8], [3.5, -9], [4.4, -5], [4.9, 2], [TOUCH, 7], [5.6, 6], [5.9, -8], [6.8, 4], [LEAN, 6], [10.9, 4], [11.9, 0]],
         yaw_keys=[[.3, 0], [.6, -26], [1.1, -14], [1.6, 0], [3.2, 0], [3.5, -34], [4.4, -26], [4.9, -6], [5.6, -6], [5.9, -20], [6.8, -8], [LEAN, -46], [8.4, -36], [8.9, -50], [9.4, -36], [9.9, -50], [10.5, -45], [LET, -45], [11.9, 0]],
         roll_keys=[[7.1, 0], [LEAN, -7], [8.4, -3], [8.9, -8], [9.4, -3], [9.9, -8], [10.5, -7], [LET, -7], [11.9, 0]],
         reach_keys=[[3.3, 0], [3.52, -.2], [4.6, -.2], [5.2, 0], [5.6, 0], [5.92, -.1], [6.9, -.1], [7.6, 0]],
         hops=[[1.05, 1.15, 1.4, 1.5, .09, .5], [2.2, 2.3, 2.52, 2.62, .09, .5], [3.28, 3.34, 3.52, 3.62, .05, .4], [5.64, 5.7, 5.9, 6.0, .06, .4]]),
    near=[[4.6, 0], [TOUCH, 1], [5.62, 1], [5.92, 0], [6.9, 0], [LEAN, 1], [LET, 1], [12.1, 0]], press=[[0, .02], [6.9, .02], [LEAN, .12]],
    requires=WILD, tilt_max=16, tilt_why='a child looks up into the face of one more than twice its size', markers={'step': 1.15, 'stepped': 1.4, 'step_again': 2.3, 'stepped_again': 2.52, 'touch': TOUCH, 'lean': LEAN, 'let': LET},
    travel=.5, game_parameters=['travel'],
    # Its tip asks before each step and sinks again; stretched out on tiptoe, snatched in when the courage is gone; first at her cheek, a moment before the
    # brow. Then the lock between the two cheeks goes behind, and the free one hangs loose and gives with every rub.
    side=-1, curl_limb=limb('feel', 'slack', 'rest_on', 'stretch', 'drawn_in', 'behind', 'aside'),
    variants={'patchouli': dict(match=['patchouli'], curl_limb=limb('slack', 'rest_on', 'behind', 'aside', **HEAVY))},
    curl_keys=[[0, 'rest'], [.5, 'rest'], [1.0, 'feel', .2], [1.6, 'slack', -.1], [2.1, 'feel', .2], [2.65, 'slack', -.1], [3.15, 'feel', .2], [3.6, 'drawn_in', .1], [4.5, 'drawn_in', .1],
               [5.2, 'stretch', .2], [5.55, 'feel', .1], [5.95, 'drawn_in', .1], [6.5, 'slack', -.1], [6.95, 'aside', .1], [7.5, 'behind', .15], [11.1, 'behind'], [11.75, 'aside'], [12.3, 'rest', -.1]],
    curl_keys_far=[[0, 'rest'], [.35, 'rest'], [.85, 'feel', .25], [1.45, 'slack', -.1], [1.95, 'feel', .25], [2.5, 'slack', -.1], [3.05, 'stretch', .25], [3.5, 'drawn_in', .1], [4.0, 'rest_on', .1], [4.4, 'drawn_in', .1],
                   [5.15, 'stretch', .25], [5.5, 'feel', .1], [5.9, 'drawn_in', .1], [6.45, 'slack', -.1], [7.0, 'feel', .2], [7.55, 'stretch', .2], [8.35, 'slack', -.15], [8.95, 'rest_on', .2], [9.45, 'slack', .1], [9.95, 'rest_on', .2],
                   [10.6, 'feel', .2], [11.4, 'slack', -.1], [12.1, 'rest', -.2]],
    lore=USER+'Project design: two small steps, courage lost, one quick touch of the brow, back to see whether that was allowed, and only then its whole weight on her cheek. The body itself moves only between step and stepped and between step_again and stepped_again, by `travel` (its own heights) each time.', triggers=['orphan: the first nuzzle, the child'])
CLIPS['shy_lean_met'] = row('等它靠过来：放低身子、侧过脸，贴上后轻轻回压', D, [[0, LEAN, 'quiet_content'], [LEAN, EASED, 'closed_smile']],
    dict(height_keys=[[.6, 1.03], [1.3, .99], [2.6, 1.02], [3.6, 1.0], [4.7, .9], [TOUCH, .905], [5.6, .89], [6.4, .905], [7.2, .9], [8.1, .885], [9.0, .91], [9.9, .89], [10.8, .915], [LET, .92], [12.0, 1.02]],
         pitch_keys=[[.6, -3], [3.6, -4], [4.7, -9], [LEAN, -9], [LET, -8], [12.0, 0]], yaw_keys=[[3.6, 0], [4.7, 24], [7.2, 24], [LEAN, 22], [8.9, 28], [9.9, 21], [10.8, 26], [LET, 24], [12.0, 0]],
         roll_keys=[[7.3, 0], [8.1, -5], [LET, -5], [12.0, 0]]),
    # Her limb stays down until the child has come all the way by itself; then it opens, goes round it from the tip, strokes twice with its rubs and lets go first.
    # The kotatsu's cloth hangs beside her braid, so that one goes round closer and lower; the bean's short braid does not reach and only follows.
    side=1, curl_limb=limb('feel', 'slack', **WIDE),
    variants={'kotatsu': dict(match=['marisa_kotatsu'], curl_limb=limb('feel', 'slack', open=UNDER_CLOTH, round=dict(UNDER_CLOTH, front=WIDE['round']['front']), stroke=dict(UNDER_CLOTH, front=WIDE['stroke']['front']))),
              'bean': dict(match=['marisa_bean'], curl_keys=[], curl_keys_far=[])},
    curl_keys=[[0, 'rest'], [4.3, 'rest'], [4.95, 'slack', .2], [7.3, 'slack'], [7.85, 'feel', .2], [8.3, 'open', .2], [8.8, 'round', .1], [9.25, 'stroke', .1], [9.7, 'round', .1], [10.15, 'stroke', .1], [10.65, 'round', .1],
               [11.1, 'open', .15], [11.65, 'feel', -.1], [12.3, 'rest', -.2]],
    curl_keys_far=[[0, 'rest'], [4.4, 'rest'], [5.1, 'slack', .2], [11.2, 'slack'], [12.0, 'rest', -.2]],
    still='shy_lean_met_still', requires=WILD, markers={'offer': 4.7}, lore=USER+'The grown one under shy_lean, on the same clock: she does nothing to it, only comes down, turns her cheek and keeps still, so that the step is its own.', triggers=['orphan: the first nuzzle, the grown one'])

CLIPS['shy_lean_met_still'] = dict(base='shy_lean_met', label='等它靠过来（对方小得多）', still=None, curl_limb=limb('feel', 'slack', **TIGHT),
    variants={**CLIPS['shy_lean_met']['variants'], 'kotatsu': dict(match=['marisa_kotatsu'], curl_limb=limb('feel', 'slack', open=dict(UNDER_CLOTH, front=TIGHT['open']['front']), round=dict(UNDER_CLOTH, front=TIGHT['round']['front']), stroke=dict(UNDER_CLOTH, front=TIGHT['stroke']['front'])))},
    lore='shy_lean_met for a child much smaller than her: only her limb goes closer round it.', triggers=['orphan: as shy_lean_met, mixed in by the sizes'])

# ---- shown to the other children, one clock ------------------------------------------------------------------------------------------
D = 7.8


def sniffs(start, base, deep, n=3, gap=.26):
    """`n` quick drawings of breath from `start`: the face dips to it and off again."""
    return dict(pitch_keys=[k for i in range(n) for k in ([start+gap*i, base], [start+gap*(i+.45), base-deep])]+[[start+gap*n, base]],
                height_keys=[k for i in range(n) for k in ([start+gap*i, 1.0], [start+gap*(i+.45), .93])]+[[start+gap*n, 1.0]])


CLIPS['sniff_over'] = row('围着新来的闻一圈，歪头想想', D, [[0, 5.5, 'curious'], [5.5, EASED, 'thinking']],
    sniffs(1.1, 0, 7), sniffs(2.85, 0, 7), dict(height_keys=[[3.8, .95], [4.15, 1.19], [4.3, 1.13], [4.45, 1.19], [4.6, 1.13], [4.75, 1.18], [5.3, .95], [5.8, 1.03], [7.1, 1.02]],
         pitch_keys=[[.5, 3], [3.8, -4], [4.15, 6], [4.75, 6], [5.3, -2], [5.8, 2], [7.2, 2]],
         yaw_keys=[[.45, 0], [1.0, 30], [1.95, 30], [2.75, -30], [3.65, -30], [4.1, 0]], sway_keys=[[.45, 0], [1.0, .42], [1.95, .42], [2.75, -.42], [3.65, -.42], [4.1, 0]],
         roll_keys=[[5.4, 0], [5.9, 9], [6.5, 9], [6.95, -8], [7.3, -8]],
         hops=[[.4, .5, .85, 1.0, .07, .5], [1.98, 2.06, 2.36, 2.44, .07, .5], [2.44, 2.5, 2.72, 2.8, .05, .4], [4.85, 4.93, 5.2, 5.32, .06, .5]]),
    near=[[.45, 0], [1.0, .55], [1.98, .55], [2.36, .25], [2.75, .55], [3.7, .55], [4.1, .45], [4.85, .45], [5.25, 0]], requires=WILD, markers={'sniff': 1.1, 'sniff_again': 2.85, 'top': 4.15, 'judge': 5.5},
    lore=USER+'wiki/setting/ornament.md: they know each other by the ornament, so the last sniff goes up to it. Project design; what it thinks of the newcomer is the next act, not this one.', triggers=['orphan: brought home, a child of the house'])
CLIPS['sniffed_over'] = row('被闻的那只：缩着躲来躲去，最后抬头看看', D, [[0, 5.3, 'confused_small'], [5.3, EASED, 'look_up_curious']],
    dict(height_keys=[[.8, .94], [1.9, .92], [2.3, .98], [2.75, .92], [3.65, .92], [4.1, .885], [4.8, .885], [5.4, 1.08], [6.0, 1.03], [6.5, 1.08], [7.2, 1.02]],
         pitch_keys=[[.8, 4], [1.9, 3], [2.75, 4], [3.65, 3], [4.1, -8], [4.8, -8], [5.4, 6], [7.2, 4]], yaw_keys=[[.6, 0], [1.1, 24], [1.95, 24], [2.75, -24], [3.65, -24], [4.1, 0]],
         roll_keys=[[.6, 0], [1.1, -7], [1.95, -7], [2.75, 7], [3.65, 7], [4.1, 0], [5.7, 0], [6.0, 4], [6.4, -4], [6.8, 0]], sway_keys=[[.6, 0], [1.1, .1], [1.95, .1], [2.75, -.1], [3.65, -.1], [4.1, 0]]),
    requires=WILD, lore=USER+'The newcomer under sniff_over, on the same clock: it leans from the nose on either side, ducks under it and comes up to see what they say.', triggers=['orphan: brought home, the orphan'])

# ---- refused ------------------------------------------------------------------------------------------------------------------------
# On its toes with hope; still; one hop after her, stretched out; then it comes down by steps, lower than it was.
CLIPS['hope_falls'] = row('踮着脚盼着，跟上一小步，然后一截一截地矮下去', 9.4, [[0, 1.5, 'look_up_curious'], [1.5, 3.7, 'confused_small'], [3.7, 5.6, 'disappointed'], [5.6, EASED, 'holding_tears']],
    dict(height_keys=[[.3, 1.1], [.55, 1.05], [.8, 1.12], [1.05, 1.06], [1.35, 1.12], [2.1, 1.09], [2.3, .95], [2.75, 1.12], [3.6, 1.1], [4.1, 1.01], [4.5, 1.015], [5.0, .925], [5.9, .94], [6.02, 1.0], [6.3, .905], [7.0, .92], [7.6, 1.03], [8.2, 1.02], [8.9, .93]],
         pitch_keys=[[.3, 6], [1.35, 6], [2.1, 5], [2.3, -4], [2.75, 3], [3.6, 2], [4.1, -4], [4.5, -4], [5.0, -11], [5.9, -10], [6.02, -5], [6.3, -11], [7.0, -10], [7.6, 3], [8.2, 3], [8.9, -8]],
         roll_keys=[[.15, 0], [.4, 4], [.65, -4], [.9, 4], [1.15, -3], [1.4, 0], [5.9, 0], [6.02, 2], [6.3, 0]],
         reach_keys=[[2.3, 0], [2.62, .2], [3.6, .22], [4.1, .14], [5.0, .1], [8.9, 0]], hops=[[2.2, 2.32, 2.62, 2.75, .1, .5]]),
    requires=WILD, markers={'after': 2.62, 'fall': 3.7, 'sob': 6.0, 'last_look': 7.6},
    lore=USER+'wiki/pages/young.md: a young one takes a rejection harder than a grown one. Project design: the fall shows as height lost in steps, one sob, one more look up; no wailing.', triggers=['orphan: turned away'])


def listed(text):
    """The export family of these clips; their hair only follows the body."""
    recipe = json.loads(text); family = dict(clips=list(CLIPS), braid_follow=True)
    if FAMILY in recipe['export_families']: text = text.replace(f'"{FAMILY}": {json.dumps(recipe["export_families"][FAMILY])}', f'"{FAMILY}": {json.dumps(family)}')
    else: text = text.replace('    "care-acts": {', f'    "{FAMILY}": {json.dumps(family)},\n    "care-acts": {{', 1)
    follow = [n for n in CLIPS if n not in recipe['braid_follow']]
    if follow: text = text.replace('\n  "braid_follow": [', '\n  "braid_follow": ['+''.join(f'\n    {json.dumps(n)},' for n in follow), 1)
    recipe = json.loads(text)
    assert recipe['export_families'][FAMILY] == family and set(CLIPS) <= set(recipe['braid_follow'])
    return text


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--write', action='store_true'); parser.add_argument('--check', action='store_true')
    args = parser.parse_args(); recipe = HERE/'recipe.json'
    text = listed(recipe_text(json.loads(json.dumps(CLIPS))))
    if args.write: recipe.write_text(text, encoding='utf-8', newline='\n'); print('wrote', len(CLIPS), 'clips')
    if args.check:
        if text != recipe.read_text(encoding='utf-8'): raise SystemExit('recipe.json differs from orphan_acts.py: run --write')
        print('PASS', len(CLIPS), 'orphan clips')
