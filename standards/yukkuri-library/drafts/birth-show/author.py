"""Draft: ways to show a live birth (user 2026-12-26: 「产道分娩现在感觉有点简陋 如果可以的话支持做几个版本我来选」).

`versions.json` holds one row a version, all on the birth clock the game already has (LiveBirthGeometry): frames 0..139 are one child's
cycle (it is born at 92), 140..239 the lead-in. A row has how the child comes and what the skin does (`show`, read by pose/BirthShow.java)
and how the mother moves and looks (`body`, compiled here with the exporter of the ordinary clips, so wings, braids and hair follow as they
do in the game). Keys are [frame, value], softly from key to key. The rows can be mixed: every group of keys stands for itself.
Nothing here is read by the game; the chosen row replaces the `labor`, `boat_labor` and `postpartum` clips and goes to the runtime table.

`<py> standards/yukkuri-library/drafts/birth-show/author.py [--version V ...] [--model M ...]` checks and compiles into .local/tmp/birth-show/.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import runpy
import sys

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts'))
OUT = ROOT/'.local/tmp/birth-show'
LORE = ROOT/'standards/yukkuri-library/motions/variants/lore'
BORN, CYCLE, FRAMES = 92, 140, 240          # LiveBirthGeometry: STRAIN+EMERGENCE, INTERVAL, the whole twelve-second clip
REST = 160                                  # LiveBirthGeometry.RECOVERY


def versions():
    return json.loads((HERE/'versions.json').read_text(encoding='utf-8'))


def tools():
    global LIBRARY
    LIBRARY = runpy.run_path(str(LORE/'author.py'))
    LIBRARY['CLIP_STATES'].update(labor=labour, boat_labor=labour, postpartum=after)
    return LIBRARY


def body(frame, c, height):
    """Root scale, turn (degrees), lift and shift (x, z) of the mother at this frame."""
    k = lambda name: LIBRARY['keyed'](frame, c[name]) if name in c else 0.
    press, rise, puff = c['brace']*k('press'), k('rise'), k('puff')
    # Pressing makes her lower and wider, a breath taller and slimmer, a held breath bigger all over.
    s = [1+.5*press-.45*rise+puff, 1-press+rise+puff*.8, 1+.5*press-.45*rise+puff]
    since = (frame-c['jelly_from'])/20
    if since > 0 and 'jelly' in c:      # she shakes like jelly when it is out, and it dies away
        shake = c['jelly']*math.sin(2*math.pi*c['jelly_hz']*since)*math.exp(-since*c['jelly_fade'])
        s = [s[0]-.6*shake, s[1]+shake, s[2]-.6*shake]
    breath = k('pant')*(1-math.cos(2*math.pi*c.get('pant_hz', 1.25)*frame/20))/2
    s = [s[0]-.4*breath, s[1]+breath, s[2]-.4*breath]
    tremble = k('tremble')*math.sin(2*math.pi*9*frame/20)
    r = [k('pitch'), k('yaw'), k('roll')+1.1*tremble]
    return s, r, k('hop')*height, [height*(k('aside')+.006*tremble), height*k('ahead')]


def labour(action, t, c, height):
    s, r, lift, shift = body(t*20, c, height)
    if action == 'boat_labor':          # she sits low in the hat and has less room to move
        base, less = LIBRARY['curled'](c), c['afloat']
        s = [b*(1+less*(x-1)) for b, x in zip(base, s)]
        r, lift, shift = [less*x for x in r], less*lift, [less*x for x in shift]
    return s, r, lift, shift


def after(action, t, c, height):
    """The rest after the last child: the first breaths of the cycle's own end, then the nuzzle and the lick of the present clip."""
    s, r, lift, shift = body(BORN+min(t*20, CYCLE-BORN), c, height)
    q = LIBRARY['smooth']((t-1.6)/1.2)
    if q <= 0: return s, r, lift, shift
    s2, r2, lift2, shift2 = POSTPARTUM(action, t, c['resting'], height)
    mix = lambda a, b: a+(b-a)*q
    return [mix(a, b) for a, b in zip(s, s2)], [mix(a, b) for a, b in zip(r, r2)], mix(lift, lift2), [mix(a, b) for a, b in zip(shift, shift2)]


def spans(faces, end):
    """[frame, face] rows as the exporter's [start, end, face] in seconds."""
    return [[a/20, (faces[i+1][0] if i+1 < len(faces) else end)/20, face] for i, (a, face) in enumerate(faces)]


def recipe(row):
    """The ordinary recipe with this version's mother in the three birth clips."""
    cfg = json.loads((LORE/'recipe.json').read_text(encoding='utf-8'))
    clips = {name: LIBRARY['resolve'](cfg['clips'], name) for name in ('labor', 'boat_labor', 'postpartum')}
    mother = row['body']
    for name in ('labor', 'boat_labor'):
        clips[name] = {**clips[name], **mother, 'faces': spans(mother['faces'], FRAMES), 'effort_keys': [[a/20, v] for a, v in mother['press']]}
    # A predator never puffs her cheeks (docs/PERFORMANCE_RULES.md E10): she presses her lips together instead.
    for clip in (clips['labor'], clips['boat_labor']):
        clip['variants'] = dict(clip.get('variants', {}), predator=dict(match=['remilia', 'flandre'], faces=[[a, b, 'landing' if face == 'puff' else face] for a, b, face in clip['faces']]))
    clips['boat_labor']['afloat'] = mother.get('afloat', .5)
    clips['postpartum'] = {**clips['postpartum'], **{k: v for k, v in mother.items() if k != 'faces'}, 'resting': cfg['clips']['postpartum'], 'faces': spans(mother['rest_faces'], 65*20)}
    return dict(cfg, clips=clips), cfg


def check(name, row):
    """What every version owes the clock and the rules: born at its frame, never before the server lets it show, no leaning over twelve degrees, faces long enough."""
    show, mother = row['show'], row['body']
    at = lambda keys, f: LIBRARY['keyed'](f, keys)
    assert at(show['progress'], 28) == 0 and at(show['progress'], BORN) == 1, f'{name}: the child must start at 28 and be born at {BORN}'
    for group in (show, show.get('skin', {}), mother):
        for key, keys in group.items():
            if isinstance(keys, list) and keys and isinstance(keys[0], list) and not isinstance(keys[0][1], str):
                frames = [f for f, _ in keys]
                assert frames == sorted(frames), f'{name}: {key} is not in order'
    loops = [k for k in mother if isinstance(mother[k], list) and k not in ('faces', 'rest_faces')]
    for key in loops:
        # The cycle goes on into the next child's, and the lead-in into the first.
        assert abs(at(mother[key], 0)-at(mother[key], FRAMES)) < 1e-6 and abs(at(mother[key], 0)-at(mother[key], CYCLE-1e-6)) < 1e-3, f'{name}: {key} jumps between children'
    for f in range(FRAMES):
        s, r, *_ = body(f, mother, 9.6)
        assert abs(r[0])+abs(r[2]) <= 12, f'{name}: leans {r} at {f}'
        assert .82 <= s[1] <= 1.15, f'{name}: {s} at {f}'
    for faces, end in ((mother['faces'], FRAMES), (mother['rest_faces'], REST)):
        for (a, face), (b, _) in zip(faces, faces[1:]+[[end, '']]):
            assert b-a >= 10, f'{name}: {face} is only there for {b-a} ticks'


def compile_model(ident, rows, names=('labor', 'boat_labor', 'postpartum')):
    """The three clips of every version for this model, as the runtime has them."""
    import placement_fit
    fits = placement_fit.load()
    model = placement_fit.fitted(ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json', fits)
    contact = runpy.run_path(str(LORE.parent/'contact-safe/author.py'))
    root = next(i for i, bone in enumerate(model['bones']) if bone['name'] == 'root'); pivot = np.array(model['bones'][root]['pivot'])
    points = contact['support_points'](model); floor = float(points[:, 1].min())
    def ground(scale, rot):
        row = LIBRARY['TOOLS']['euler'](rot)[1]*np.array(scale)
        return float(floor-((points-pivot)@row+pivot[1]).min())
    out = {}
    for name, row in rows.items():
        cfg, ordinary = recipe(row)
        cfg['clips'] = {k: v for k, v in cfg['clips'].items() if k in names}
        out[name] = LIBRARY['compile_clips'](model, cfg, root, ground, LIBRARY['height_of'](model), recipe=ordinary)
    return out


def load(ident, rows):
    """The clips of these versions for one model, compiled once for these sources."""
    folder = OUT/'clips'; folder.mkdir(parents=True, exist_ok=True)
    key = hashlib.sha256()
    for path in (Path(__file__), LORE/'author.py', LORE/'recipe.json', ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json'):
        key.update(path.read_bytes())
    out, missing = {}, {}
    for name, row in rows.items():
        k = key.copy(); k.update(json.dumps(row['body'], sort_keys=True).encode())
        path = folder/f'{ident}-{name}-{k.hexdigest()[:16]}.json'
        if path.is_file(): out[name] = json.loads(path.read_text(encoding='utf-8'))
        else: missing[name] = path
    if missing:
        for name, clips in compile_model(ident, {name: rows[name] for name in missing}).items():
            missing[name].write_text(json.dumps(clips), encoding='utf-8'); out[name] = clips
    return out


LIBRARY = None
tools(); POSTPARTUM = None


def _postpartum():
    """The present clip's own motion, kept for the later part of the rest."""
    global POSTPARTUM
    POSTPARTUM = runpy.run_path(str(LORE/'author.py'))['CLIP_STATES']['postpartum']


_postpartum()


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--version', nargs='*'); ap.add_argument('--model', nargs='*', default=['reimu', 'marisa', 'remilia', 'patchouli', 'reimu_deibu'])
    args = ap.parse_args(); rows = {k: v for k, v in versions()['versions'].items() if not args.version or k in args.version}
    for name, row in rows.items(): check(name, row); print('ok', name)
    for ident in args.model: print(ident, {name: sorted(clips) for name, clips in load(ident, rows).items()})
