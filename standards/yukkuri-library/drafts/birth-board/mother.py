"""Draft: the mother of the live birth, compiled with the exporter of the ordinary clips, so her hair, braids and wings follow as they do in the game.

`acting.json` holds her keys on the birth clock the game already has. The compiled `labor` and `postpartum` stand for what the game would play.
Nothing here is read by the game."""
import hashlib
import json
import math
from pathlib import Path
import runpy

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUT = ROOT/'.local/tmp/birth-board'
LORE = ROOT/'standards/yukkuri-library/motions/variants/lore'
BORN, CYCLE, FRAMES, REST = 92, 140, 240, 160       # LiveBirthGeometry: STRAIN+EMERGENCE, INTERVAL, the whole labour clip, RECOVERY
LIBRARY = runpy.run_path(str(LORE/'author.py'))


def keyed(keys, frame): return LIBRARY['keyed'](frame, keys)


def body(frame, c, height):
    """Root scale, turn (degrees), lift and shift (x, z) of the mother at this frame."""
    k = lambda name: keyed(c[name], frame) if name in c else 0.
    press, rise = c['brace']*k('press'), k('rise')
    s = [1+.5*press-.45*rise, 1-press+rise, 1+.5*press-.45*rise]        # pressing: lower and wider; a breath: taller and slimmer
    # Each time something comes free she lets go: soft as she is, she shakes, and it dies away.
    shake = c['jelly']*sum(much*math.sin(2*math.pi*c['jelly_hz']*since)*math.exp(-since*c['jelly_fade']) for at, much in c['jelly_at'] if (since := (frame-at)/20) > 0)
    s = [s[0]-.6*shake, s[1]+shake, s[2]-.6*shake]
    breath = k('pant')*(1-math.cos(2*math.pi*c['pant_hz']*frame/20))/2; s = [s[0]-.4*breath, s[1]+breath, s[2]-.4*breath]
    tremble = k('tremble')*math.sin(2*math.pi*9*frame/20)
    return s, [k('pitch'), 0., k('roll')+tremble], 0., [height*.005*tremble, 0.]


def labour(action, t, c, height): return body(t*20, c, height)


def rest(action, t, c, height):
    """She gets her breath back, and nothing else: deep breaths that grow calm, sunk a little and up again."""
    f = min(t*20, REST); s, r, lift, shift = body(BORN+min(f, CYCLE-BORN), {**c, 'pant': [[0, 0]], 'pitch': [[0, 0]]}, height)
    phase = (1.4*f-.35*f*f/80)/20 if f < 80 else 4.2+.7*(f-80)/20       # from quick breaths to breaths half as quick
    breath = keyed(c['rest_pant'], f)*(1-math.cos(2*math.pi*phase))/2; low = .03*LIBRARY['smooth']((f-8)/16)*(1-LIBRARY['smooth']((f-60)/60))
    return [s[0]+.5*low-.4*breath, s[1]-low+breath, s[2]+.5*low-.4*breath], [keyed(c['rest_pitch'], f), r[1], r[2]], lift, shift


STAND_IN = 'relieved'       # what the exporter knows in place of the draft's own face


def spans(faces, end): return [[a/20, (faces[i+1][0] if i+1 < len(faces) else end)/20, STAND_IN if face == 'birth_worn' else face] for i, (a, face) in enumerate(faces)]


def check(row):
    """What the clock and the rules ask: no leaning over twelve degrees, faces long enough, no jump where one child's cycle meets the next."""
    for key, keys in row.items():
        if isinstance(keys, list) and not isinstance(keys[0][1], str): assert [f for f, _ in keys] == sorted(f for f, _ in keys), key
    for key in ('press', 'rise', 'pitch', 'pant', 'tremble'):
        assert abs(keyed(row[key], 0)-keyed(row[key], FRAMES)) < 1e-6 and abs(keyed(row[key], 0)-keyed(row[key], CYCLE-1e-6)) < 1e-3, f'{key} jumps between children'
    for f in range(FRAMES):
        s, r, *_ = body(f, row, 9.6); assert abs(r[0])+abs(r[2]) <= 12 and .82 <= s[1] <= 1.12, f'{f}: {s} {r}'
    for faces, end in ((row['faces'], FRAMES), (row['rest_faces'], REST)):
        on = faces[1][0] if end == FRAMES and faces[-1][1] == faces[0][1] else 0       # the last face of the lead-in goes on into the first cycle
        for (a, face), (b, _) in zip(faces, faces[1:]+[[end+on, '']]): assert b-a >= 10, f'{face} is only there for {b-a} ticks'


def clips(ident, row):
    """Her `labor` and `postpartum` for this model, compiled once for these sources."""
    check(row); path = OUT/'clips'; path.mkdir(parents=True, exist_ok=True); key = hashlib.sha256(json.dumps(row, sort_keys=True).encode())
    for source in (Path(__file__), LORE/'author.py', LORE/'recipe.json', ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json'): key.update(source.read_bytes())
    path = path/f'{ident}-{key.hexdigest()[:16]}.json'
    if path.is_file(): return json.loads(path.read_text(encoding='utf-8'))
    import placement_fit
    LIBRARY['CLIP_STATES'].update(labor=labour, postpartum=rest)
    cfg = json.loads((LORE/'recipe.json').read_text(encoding='utf-8')); own = {name: LIBRARY['resolve'](cfg['clips'], name) for name in ('labor', 'postpartum')}
    own['labor'] = {**own['labor'], **row, 'faces': spans(row['faces'], FRAMES), 'effort_keys': [[a/20, v] for a, v in row['press']]}
    own['postpartum'] = {**own['postpartum'], **{k: v for k, v in row.items() if k != 'faces'}, 'faces': spans(row['rest_faces'], 65*20)}
    model = placement_fit.fitted(ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json', placement_fit.load())
    points = runpy.run_path(str(LORE.parent/'contact-safe/author.py'))['support_points'](model); floor = float(points[:, 1].min())
    root = next(i for i, bone in enumerate(model['bones']) if bone['name'] == 'root'); pivot = np.array(model['bones'][root]['pivot'])
    ground = lambda scale, rot: float(floor-((points-pivot)@(LIBRARY['TOOLS']['euler'](rot)[1]*np.array(scale))+pivot[1]).min())
    out = LIBRARY['compile_clips'](model, dict(cfg, clips=own), root, ground, LIBRARY['height_of'](model), recipe=cfg)
    for clip in ('labor', 'postpartum'): out[clip]['expression_spans'] = [[a, b, 'birth_worn' if face == STAND_IN else face] for a, b, face in out[clip]['expression_spans']]
    path.write_text(json.dumps(out), encoding='utf-8'); return out
