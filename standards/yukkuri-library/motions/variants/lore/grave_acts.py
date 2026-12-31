"""Farewell to a dead one of their own (user 2026-12-30): either the body is dragged away and the ground licked clean, or it is covered with
leaves, a stick is stood at it, and the family leaves after a last look back.

As care_acts.py: every act is a handful of numbers here and becomes a lore row (height, pitch, yaw, roll, reach and sway keys, hops, faces),
played by any body with its mouth and its weight; hair and braid only follow. Marks in a row are the moments the game acts on.

    <py> standards/yukkuri-library/motions/variants/lore/grave_acts.py --write     # the rows into recipe.json
    <py> standards/yukkuri-library/motions/variants/lore/grave_acts.py --check     # recipe.json has these rows

Times in seconds, heights as a share of the body, angles in degrees: a negative pitch leans toward the face, a positive yaw turns the face
toward the body's own right (-X). `stick` is worked out by stick.py.
"""
from pathlib import Path
import argparse, json, math

from care_acts import EASED, merge, recipe_text, row

HERE = Path(__file__).resolve().parent


# ---- the acts -----------------------------------------------------------------------------------------------------------------------
CLIPS = {}
USER = 'User 2026-12-30: of a dead relative the body and its traces are cleared away sadly, or it is covered with leaves or grass, a stick stands for a grave and the family moves away. '
WILD = ['not_house']
STICK_MOUTH = {'only': ['*'], 'except': ['house_*', '*_bean', 'marisa_kotatsu']}   # a bean's brow and the kotatsu one's hat tip hang out over the stick


def clamped(clip, ahead=5.2, high=2., pivot=1.24, tall=9.6):
    """Reach keys that keep the lips in one place while the rest of her moves: what she holds in them does not slide."""
    from author import keyed
    rows, n = [], round(clip['duration']/.05)
    for i in range(n+1):
        t = clip['duration']*i/n; h = keyed(t, clip['height_keys']); pitch, yaw = (math.radians(keyed(t, clip.get(k, [[0, 0]]))) for k in ('pitch_keys', 'yaw_keys'))
        out = (ahead+pivot)*h**-.5*math.cos(pitch)*math.cos(yaw)+high*h*math.sin(-pitch)*math.cos(yaw)       # how far the lips are before the middle of her turn
        rows.append([round(t, 3), out])
    return [[t, round((rows[0][1]-out)/tall, 4)] for t, out in rows]


# Clearing away. She holds it at its back, where no brim stands out far, and goes backward, upright so that her brow stays off its hat: a long tug, a short one, then a rest over it.
CLIPS['drag_back'] = row('咬住往后拖，拖两下歇一歇', 4.2, [[0, 4.2, 'holding_tears']],
    dict(height_keys=[[0, .94], [.35, .86], [.75, 1.06], [1.2, .98], [1.45, .9], [1.75, 1.03], [2.1, .96], [2.6, .9], [3.0, .95], [3.3, .895], [3.7, .945], [4.2, .94]],
         pitch_keys=[[0, 0], [.35, -2], [.75, 7], [1.2, 4], [1.45, 0], [1.75, 6], [2.1, 2], [2.6, -2], [3.7, -1], [4.2, 0]],
         roll_keys=[[0, 0], [.35, 0], [.75, 3], [1.2, 0], [1.45, 0], [1.75, -3], [2.1, 0], [4.2, 0]],
         yaw_keys=[[0, 0], [.35, 0], [.75, 7], [1.2, 2], [1.45, 0], [1.75, -6], [2.1, 0], [4.2, 0]]),
    loop=True, requires=WILD, markers={'pull': .4, 'pulled': 1.15, 'pull_again': 1.5, 'pulled_again': 2.0}, travel=.3, travel_again=.16, game_parameters=['travel', 'travel_again'],
    lore=USER+'Project design: the mouth keeps its hold, the back is the way she goes. The body moves only between pull and pulled (`travel`, then `travel_again`, body heights) and lies still while she leans on it, breathes and sobs twice.',
    triggers=['farewell: dragging the body of a relative away'])
CLIPS['drag_back']['reach_keys'] = clamped(CLIPS['drag_back'])

# The stain: two long licks, then the cheek rubs over it.
S = [.45, 1.35]
lick = merge(*[dict(pitch_keys=[[t+.12, -10], [t+.55, -4], [t+.8, -8]], height_keys=[[t+.12, .87], [t+.55, .97], [t+.8, .9]], reach_keys=[[t+.12, .02], [t+.55, .1], [t+.8, .04]]) for t in S])
CLIPS['wipe_ground'] = row('把地上舔干净、用脸擦掉', 5.4, [[0, 2.35, 'teary_tongue'], [2.35, 4.7, 'squeezed_frown'], [4.7, EASED, 'teary']], lick,
    dict(pitch_keys=[[2.5, -8], [4.3, -8], [4.9, -2]], height_keys=[[2.5, .84], [2.9, .8], [3.35, .84], [3.8, .8], [4.3, .85], [4.9, 1.02]], yaw_keys=[[2.35, 0], [2.7, 38], [4.3, 38], [4.8, 0]],
         roll_keys=[[2.35, 0], [2.7, 4], [4.3, 4], [4.8, 0]], sway_keys=[[2.35, 0], [2.7, -.12], [3.1, .12], [3.5, -.12], [3.9, .12], [4.3, 0]], reach_keys=[[2.4, .05], [2.7, .14], [4.3, .14], [4.8, 0]]),
    mouth_keys=[[0, .85], *[k for t in S for k in ([t+.1, .8], [t+.55, 1.25], [t+.8, .9])], [2.3, 1], [5.4, 1]], requires=WILD, markers={'lick': .57, 'lick_again': 1.47, 'rub': 2.7, 'clean': 4.2},
    lore=USER+'Project design: what the tongue leaves the cheek rubs off; the stain is a third smaller after each mark and gone at clean.', triggers=['farewell: a stain left where a relative died'])

# Leaves. The heap is higher than her mouth: she gathers herself, springs, lets go at the top and tucks what fell short with her face.
CLIPS['grave_lay'] = row('把叼来的叶子盖上去', 3.4, [[0, 1.3, 'holding_tears'], [1.3, EASED, 'teary']],
    dict(height_keys=[[.45, .87], [.75, 1.16], [1.1, 1.08], [1.35, .92], [1.6, 1.0], [1.85, .9], [2.1, .98], [2.4, .89], [2.7, .98], [3.1, 1.02]],
         pitch_keys=[[.45, -4], [.8, 9], [1.05, 5], [1.35, -5], [1.85, -10], [2.1, -6], [2.4, -10], [2.8, -3]], reach_keys=[[.45, .02], [.85, .2], [1.35, .18], [1.6, .16], [1.85, .3], [2.1, .22], [2.4, .32], [2.8, .16], [3.2, 0]],
         roll_keys=[[1.6, 0], [1.85, 3], [2.1, 0], [2.4, -3], [2.7, 0]], hops=[[.45, .62, 1.05, 1.25, .26, .5], [2.8, 2.88, 3.1, 3.2, .05, .4]]),
    requires=WILD, markers={'release': .85, 'land': 1.2, 'tuck': 1.85, 'tuck_again': 2.4},
    lore=USER+'Project design: the load leaves the lips at the top of the spring (release) and lies on the heap at land, when the heap takes its next layer; two nudges with the closed mouth settle it.',
    triggers=['farewell: each load of leaves or grass laid on the body'])

# A child brings one leaf: too short a throw, it falls at its own feet; it pushes it on with its brow and nearly goes over with it.
CLIPS['grave_lay_small'] = row('孩子也放一片，没扔够，用额头拱过去', 5.0, [[0, 1.45, 'holding_tears'], [1.45, 2.3, 'confused_small'], [2.3, 3.75, 'landing'], [3.75, EASED, 'teary']],
    dict(height_keys=[[.4, 1.06], [.75, .84], [1.0, 1.2], [1.35, .9], [1.7, 1.04], [2.2, .96], [2.45, .86], [2.7, .98], [2.95, .86], [3.2, .98], [3.45, .84], [3.8, 1.1], [4.05, .9], [4.4, 1.02]],
         pitch_keys=[[.4, 6], [.75, -5], [1.0, 9], [1.35, -4], [1.7, -8], [2.2, -8], [2.45, -11], [3.2, -9], [3.5, -20], [3.85, 9], [4.1, -3], [4.5, 5]],
         roll_keys=[[0, 0], [.2, 5], [.45, -5], [.75, 0], [2.3, 0], [2.45, 6], [2.95, -6], [3.45, 7], [3.85, -4], [4.2, 0]],
         reach_keys=[[.75, 0], [1.0, .06], [1.35, 0], [2.2, .04], [2.45, .22], [2.7, .16], [2.95, .4], [3.2, .34], [3.5, .62], [3.9, .3], [4.3, .08]],
         hops=[[.75, .86, 1.12, 1.3, .16, .5], [3.6, 3.68, 3.95, 4.05, .14, .4], [4.1, 4.18, 4.36, 4.46, .08, .4]]),
    requires=WILD, tilt_max=22, tilt_why='a small one pushing with its whole weight tips forward over the leaf and is caught by its own bounce', markers={'release': 1.02, 'land': 1.25, 'push': 2.45, 'push_again': 2.95, 'pushed': 3.5},
    push=.19, game_parameters=['push'], lore=USER+'Project design: the small clumsy part of a child. The leaf goes on by `push` (body heights) each time, at push, push_again and pushed.', triggers=['farewell: a child beside the grave'])

# The cheek strokes the heap smooth.
CLIPS['grave_smooth'] = row('用脸颊慢慢抚平', 3.6, [[0, 3.6, 'squeezed_frown']],
    dict(yaw_keys=[[0, 58], [.9, 66], [1.8, 58], [2.7, 66], [3.6, 58]], roll_keys=[[0, 5], [.9, 7], [1.8, 5], [2.7, 7], [3.6, 5]], pitch_keys=[[0, -2], [.9, 2], [1.8, -2], [2.7, 2], [3.6, -2]],
         height_keys=[[0, .93], [.9, 1.07], [1.8, .93], [2.7, 1.05], [3.6, .93]], sway_keys=[[0, -.1], [.9, .1], [1.8, -.1], [2.7, .1], [3.6, -.1]], reach_keys=[[0, .14], [.9, .18], [1.8, .14], [2.7, .18], [3.6, .14]]),
    loop=True, requires=WILD, lore=USER+'Project design: her cheek on the leaves, up along them and down again, the way cheeks are rubbed among the living.', triggers=['farewell: after the last load'])

# The stick. A small swing of the head to one side, a deeper one to the other, and up it goes; she watches it come down, then lowers her head.
CLIPS['grave_stick'] = row('把木棍抛上去，插在叶堆上立住', 4.4, [[0, 1.15, 'holding_tears'], [1.15, 3.0, 'teary'], [3.0, EASED, 'squeezed_frown']],
    dict(height_keys=[[.35, .95], [.6, 1.0], [.95, .84], [1.15, 1.17], [1.45, .97], [1.75, 1.08], [2.0, 1.05], [2.15, .97], [2.45, 1.04], [2.9, 1.03], [3.4, .92], [3.9, .92]],
         pitch_keys=[[.35, -2], [.6, 0], [.95, -5], [1.15, 7], [1.45, 5], [1.75, 8], [2.0, 5], [2.15, 2], [2.45, 5], [2.9, 4], [3.4, -8], [3.9, -8]],
         roll_keys=[[.4, 7], [.95, -9], [1.15, 5], [1.5, 0]], yaw_keys=[[.4, -8], [.95, 10], [1.15, 0]], sway_keys=[[.4, .05], [.95, -.06], [1.15, 0]], reach_keys=[[.6, 0], [.95, -.04], [1.15, .1], [1.45, -.05], [2.0, 0]],
         hops=[[.95, 1.06, 1.34, 1.5, .1, .3]]),
    requires=['stick_mouth'], markers={'release': 1.15, 'land': 2.0, 'free': 2.7},
    stick=dict(length=13., grip=1.5, thick=.35, release=1.15, land=2.0, free=2.7, held=[[0, 1.15]], fall=110., turns=1, depth=3.2, quiver=7., calm=5.5, touch=.6, deep=.5),
    side=.1, hole=1.655, sunk=-.6, lean=6., game_parameters=['side', 'hole', 'sunk', 'lean'],
    lore=USER+'User 2026-12-31: nobody steps on the grave, the stick is tossed up and stands in the top of the leaves. In her lips until `release`, in the air until `land`, quivering in the leaves until `free`, the heap\'s from then on. It stands `side` to her side (+X) and `hole` before her middle, its foot `sunk` under the ground: negative, so that much above it, inside the leaves (heights of a standard adult); it leans `lean` degrees away from her. The middle of the heap lies .78 heights behind the stick.',
    triggers=['farewell: the stick in the leaves over the covered body'])

# The other way: the stick planted at the foot of the heap.
P = [[6.6, 6.9], [7.35, 7.65], [8.1, 8.4]]
CLIPS['grave_stick_plant'] = row('用嘴把木棍立起来、压进土里', 11.2, [[0, 6.35, 'holding_tears'], [6.35, 8.7, 'squeezed_frown'], [8.7, EASED, 'teary']],
    dict(height_keys=[[.55, .84], [.75, .95], [1.25, .97], [1.5, .84], [1.7, .86], [2.2, 1.12], [2.75, 1.06], [3.2, 1.0], [3.65, .84], [3.9, .86], [4.2, .93], [4.5, .86], [4.8, .94], [5.1, .85], [5.4, .93], [5.7, .85], [6.05, .98], [6.35, 1.05],
                      *[k for a, b in P for k in ([a, 1.06], [b, .83])], [7.1, .86], [7.85, .86], [8.6, .9], [8.85, 1.08], [9.45, 1.12], [9.75, 1.1], [10.1, .97], [10.6, 1.0]],
         pitch_keys=[[.55, -10], [.8, -3], [1.2, -3], [1.5, -10], [1.75, -8], [2.2, 7], [2.8, 4], [3.2, 0], [3.65, -10], [3.9, -9], [5.75, -9], [6.1, -5], [6.45, -3], *[k for a, b in P for k in ([a, -3], [b, -6])], [8.65, -3], [9.1, 5], [9.7, 4], [10.2, -5], [10.6, -4]],
         yaw_keys=[[1.75, 0], [2.4, 36], [3.2, 0]], roll_keys=[[.75, 0], [.95, 4], [1.2, 0], [4.15, 0], [4.5, 3], [4.8, 0], [5.1, -3], [5.4, 0], [5.7, 3], [6.05, 0], [8.65, 0], [8.95, 2], [9.25, 0]],
         sway_keys=[[.75, 0], [1.2, -.6], [1.75, -.6], [2.4, -.3], [3.2, -.6], [9.45, -.6], [10.2, 0]],
         reach_keys=[[.55, .04], [.8, 0], [1.5, .04], [1.8, 0], [2.4, -.2], [3.2, -.46], [3.95, -.46], [4.15, -.44], [4.5, -.18], [4.8, -.18], [5.1, .09], [5.4, .09], [5.7, .36], [5.95, .34], [6.4, .495], [6.6, .5], [6.9, .39], [7.1, .4], [7.35, .5], [7.65, .39], [7.85, .4], [8.1, .5], [8.4, .385], [8.6, .415], [8.85, .44], [9.1, .468], [9.42, .468], [10.2, 0]],
         hops=[[.72, .8, 1.05, 1.18, .08, .4], [2.42, 2.5, 2.72, 2.8, .05, .4], [2.84, 2.9, 3.1, 3.18, .04, .4], [9.45, 9.55, 9.8, 9.88, .08, .4], [9.88, 9.94, 10.12, 10.2, .05, .4]]),
    requires=['stick_mouth'], markers={'set_down': .6, 'take': 1.55, 'swing': 1.8, 'swung': 2.8, 'down': 3.7, 'hole': 5.7, 'bite': 6.45, 'press': 6.9, 'press_again': 7.65, 'pressed': 8.4, 'release': 9.4, 'land': 9.4, 'free': 9.4},
    stick=dict(length=13., grip=1.5, thick=.35, heap=[[2.0, 2.6], [4.0, 5.0], [6.0, 7.0]], bite_end=.7, set_down=.6, take=1.55, swing=1.8, swung=2.8, down=3.7, bite=6.45, presses=P, sunk=5.2, straight=8.6, lean=6., free=9.4, held=[[0, .6], [1.55, 3.7], [6.45, 9.4]], touch=.6, deep=.5),
    sunk=round(5.2/9.6, 4), game_parameters=['side', 'hole', 'sunk', 'lean'],
    lore=USER+'Project design: a mouth two units over the ground cannot lift a stick upright, so she lays it down, bites it again at its end, swings the far end onto the heap, shoves the near end in until it leans steep, bites it, bears down three times with all her weight and draws it straight. It stands `side` to her side (+X) and `hole` before her middle, `sunk` deep (body heights, the first two measured on each build by stick.py), and still leans `lean` degrees to the heap. The other way beside grave_stick (user 2026-12-31: keep both). Release, land and free are one moment here: she holds it until it stands.',
    triggers=['farewell: the stick beside the covered body, planted'])

# Standing before it.
CLIPS['grave_vigil'] = row('站在坟前不动', 7.2, [[0, 3.0, 'teary'], [3.0, 5.6, 'squeezed_frown'], [5.6, 7.2, 'teary']],
    dict(height_keys=[[0, .96], [.9, .98], [1.8, .955], [2.7, .975], [3.3, .92], [4.0, .905], [4.15, .925], [4.35, .9], [4.55, .92], [4.8, .9], [5.5, .925], [6.3, .97], [7.2, .96]],
         pitch_keys=[[0, -3], [2.7, -3], [3.4, -9], [5.2, -9], [6.0, -3], [7.2, -3]]), loop=True, requires=WILD,
    lore=USER+'Project design: nearly still, one breath after the other; once in a round the head sinks, the eyes shut and two sobs shake her.', triggers=['farewell: before the grave, everyone who stayed'])

# The last look: she stands turned away, sets out, stops, comes round over her shoulder, cannot go on, goes.
CLIPS['grave_last_look'] = row('走出两步，停下回头看最后一眼', 6.0, [[0, 1.5, 'holding_tears'], [1.5, 3.7, 'teary_frown'], [3.7, EASED, 'squeezed_frown']],
    dict(height_keys=[[.3, .97], [.6, 1.0], [.9, .96], [1.3, .95], [1.9, 1.07], [2.4, 1.05], [2.9, 1.08], [3.5, 1.04], [4.0, .9], [4.6, .9], [4.75, .93], [4.95, .9], [5.4, .97]],
         yaw_keys=[[1.2, 0], [1.9, 142], [3.6, 136], [4.4, 0]], pitch_keys=[[1.2, -3], [1.9, 3], [3.5, 2], [4.1, -8], [5.0, -8], [5.6, -2]], roll_keys=[[.3, 2.5], [.6, 0], [.9, -2.5], [1.2, 0], [4.2, 0], [5.4, 0], [5.7, 2]],
         reach_keys=[[1.9, 0], [2.4, -.03], [3.5, -.03], [4.2, 0]]),
    requires=WILD, markers={'turn': 1.3, 'look': 1.9, 'away': 3.7}, lore=USER+'Project design, after walk_look_back and farewell: played with her back to the grave, the travel before and after it belongs to the motor.',
    triggers=['farewell: leaving the grave behind, the elder one'])


def listed(text):
    """The export family of these clips; their hair only follows the body."""
    if 'stick_mouth' not in json.loads(text)['groups']: text = text.replace('\n  "groups": {', '\n  "groups": {\n    "stick_mouth": '+json.dumps(STICK_MOUTH)+',', 1)
    recipe = json.loads(text); family = dict(clips=list(CLIPS), braid_follow=True)
    if 'grave' in recipe['export_families']:
        old = recipe['export_families']['grave']; text = text.replace(f'"grave": {json.dumps(old)}', f'"grave": {json.dumps(family)}')
    else: text = text.replace('    "care-acts": {', f'    "grave": {json.dumps(family)},\n    "care-acts": {{', 1)
    follow = [n for n in CLIPS if n not in recipe['braid_follow']]
    text = text.replace('\n  "braid_follow": [', '\n  "braid_follow": ['+''.join(f'\n    {json.dumps(n)},' for n in follow))
    recipe = json.loads(text)
    assert recipe['export_families']['grave'] == family and set(CLIPS) <= set(recipe['braid_follow'])
    return text


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--write', action='store_true'); parser.add_argument('--check', action='store_true')
    args = parser.parse_args(); recipe = HERE/'recipe.json'
    text = listed(recipe_text(json.loads(json.dumps(CLIPS))))
    if args.write: recipe.write_text(text, encoding='utf-8', newline='\n'); print('wrote', len(CLIPS), 'clips')
    if args.check:
        if text != recipe.read_text(encoding='utf-8'): raise SystemExit('recipe.json differs from grave_acts.py: run --write')
        print('PASS', len(CLIPS), 'grave clips')
