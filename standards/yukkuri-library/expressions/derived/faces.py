"""Derived face atlases for every runtime model but those with faces of their own (project design).

sad: the model's own teary face without the welling tears, with ashamed's slight frown and its own eyes
and blush, so each species keeps its colours and face shapes, with heavy half-lowered lids (the top quarter of each
eye replaced by a flat lid line in the eye's own darkest colour). The teary atlas's tear and mouth-effect cells are
taken from the same model's neutral atlas; geometry is unchanged (teary has no expression patch).

afraid: the teary face's worried brows with the surprise atlas's wide eyes, each given a small dark pupil at its centre
(shrunken pupils), an open gasp that closes to a trembling lip, and no tears.
squeezed_sob: the spilled-tear frown with a downturned open mouth.

The leak is a layer, not a face (the user, 12-31: 漏尿这个贴图单拿出来贴上就行): leak_spurt, the first spurt, and leak_stream, one outlined
sugar-water stream from the mamu-mamu site (wiki F37: the opening lies below the chin) straight down the body's centre line. They
are drawn in the atlas layout of the form's mouth-effect card, which runs from below the mouth over the bottom curve of rounded
bodies, and the game lays them on that card over whatever face the body has (client LeakLayer). The start is the mamu site, which
the body build places measured up from the body's base (so it is low on every form); where that site lies below the card (bean and
house bodies, whose card sits on the face) there is no layer and the wet edge alone carries the leak.
leak_wet (textures/props/body_wounds, the baked sole's continuous projection): the small wet edge at the front base where
  the stream meets the ground.
leak_puddle (textures/effects, 32x32 top-down): the small ground puddle the stream leaves; a world mark, not on the body.

    python standards/yukkuri-library/expressions/derived/faces.py [--check]
"""
from pathlib import Path
import argparse, hashlib, io, json, math, sys
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path[:0] = [str(HERE.parents[1] / 'tools'), str(HERE.parents[1])]
from character_appearance import own_faces  # noqa: E402
from face_palette import (  # noqa: E402
    LEAK_CORE as WET_CORE, LEAK_EDGE as WET_EDGE, LEAK_SHINE as WET_SHINE, MOUTH_TEETH, draw_grid,
)
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
CLEARED = ('face_tear_left', 'face_tear_right', 'face_effect_mouth')
EYES = ('face_eye_left', 'face_eye_right')
MOUTH = 'face_mouth'
BROWS = ('face_brow_left', 'face_brow_right')
BLUSH = ('face_blush_left', 'face_blush_right')
LID = .25
LEAK = ('spurt', 'stream')
LAYERS = ASSETS/'textures/props/leak'
WET = ASSETS/'textures/props/body_wounds/leak_wet.png'
PUDDLE = ASSETS/'textures/effects/leak_puddle.png'
def boxes(model, size, exact=False):
    """Texel boxes of the face decals; exact rounds the UV edges (float noise can push a ceil into the next cell)."""
    V = model['vertices']; out = {}; low, high = (round, round) if exact else (math.floor, math.ceil)
    for p in model['parts']:
        if p['name'] not in CLEARED+EYES+(MOUTH,)+BROWS+BLUSH: continue
        front = [p['start']+i for i in range(p['count']) if V[(p['start']+i)*8+7] < -.2]  # the face-on decal only, not its edges
        us = [V[i*8+3] for i in front]; vs = [V[i*8+4] for i in front]
        out[p['name']] = (low(min(us)*size), low(min(vs)*size), high(max(us)*size), high(max(vs)*size))
    return out


def lower_lid(image, box):
    px = image.load(); x0, y0, x1, y1 = box
    rows = [y for y in range(y0, y1) if any(px[x, y][3] >= 128 for x in range(x0, x1))]
    if len(rows) < 3: return
    cut = max(1, round(len(rows)*LID)); lid = rows[cut]
    opaque = [px[x, y] for y in rows for x in range(x0, x1) if px[x, y][3] >= 128]
    dark = min(opaque, key=lambda c: c[0]+c[1]+c[2])
    for y in rows[:cut]:
        for x in range(x0, x1): px[x, y] = (0, 0, 0, 0)
    for x in range(x0, x1):
        if px[x, lid][3] >= 128: px[x, lid] = dark


def pupil(image, box, scale):
    px = image.load(); x0, y0, x1, y1 = box
    cells = [(x, y) for y in range(y0, y1) for x in range(x0, x1) if px[x, y][3] >= 128]
    if not cells: return
    opaque = [px[c] for c in cells]; dark = min(opaque, key=lambda c: c[0]+c[1]+c[2])
    cx = (min(x for x, _ in cells)+max(x for x, _ in cells)+1)/2; cy = (min(y for _, y in cells)+max(y for _, y in cells)+1)/2
    size = max(1, round(2*scale))
    for y in range(round(cy-size/2), round(cy-size/2)+size):
        for x in range(round(cx-size/2), round(cx-size/2)+size):
            if px[x, y][3] >= 128: px[x, y] = dark


# The tongue meets the lower lip, leaving a dark gap below each canine.
FEAR = draw_grid([
    '..............',
    '..............',
    '....WWWWWW....',
    '...WMMMMMMW...',
    '..WMMMMMMMMW..',
    '..WMMTTTTMMW..',
    '..WMTTTTTTMW..',
    '...WWWWWWWW...',
    '..............',
    '..............',
    '..............',
    '..............',
])
SOB = draw_grid([
    '..............',
    '..............',
    '..............',
    '.....AAAA.....',
    '...AAMMMMAA...',
    '..AMMMMMMMMA..',
    '..AMMTTTTMMA..',
    '..ATTLTTTTTA..',
    '..ATAAAAAATA..',
    '...A......A...',
    '..............',
    '..............',
])


def with_fangs(grid, x, y):
    mouth = grid.copy()
    for tip, step in ((x, 1), (grid.width-1-x, -1)):
        mouth.putpixel((tip, y), MOUTH_TEETH)
        mouth.putpixel((tip+step, y), MOUTH_TEETH)
        mouth.putpixel((tip, y+1), MOUTH_TEETH)
    return mouth


FANGED_FEAR = with_fangs(FEAR, 4, 3)
FANGED_SOB = with_fangs(SOB, 3, 5)


def streak(px, x, top, bottom, width=2):
    """One outlined stream in the tear-flow language (light fill, darker edge) ending in a drop one texel wider, with a
    bright highlight at its top."""
    span = bottom-top+1
    for y in range(top, bottom+1):
        grow = 1 if y >= bottom-1 and span > 3 else 0
        left, right = x-grow, x+width-1+grow
        for cx in range(left, right+1): px[cx, y] = WET_CORE
        if y in (top, top+1): px[x+width-1, y] = WET_SHINE
        px[left-1, y] = WET_EDGE; px[right+1, y] = WET_EDGE


def leak_layer(size, found, anchor, part):
    """The leak alone on an empty atlas of the form. anchor = (u of body x = 0, v of the mamu line's centre): the mouth-effect
    card is not centred on the body (it spans x -2.04..1.53 on rounded bodies), so the cell centre is one texel off."""
    image = Image.new('RGBA', (size, size)); ex, ey, ex1, ey1 = found['face_effect_mouth']
    c = round(anchor[0])-1  # the two core texels straddle x = 0
    top, bottom = max(ey, round(anchor[1])), ey1-1
    streak(image.load(), c, top, top+2 if part == 'spurt' else bottom)  # the first spurt, then the full stream
    return image


def anchor(model, size):
    """(u at body x = 0, v at the mamu line's centre) on the mouth-effect decal, from the model's own vertices; v is None
    when the mamu centre lies below the decal (or too close to its bottom edge for a stream), so the form has no layer."""
    V = model['vertices']; parts = {p['name']: p for p in model['parts']}
    def front(name): return [V[(parts[name]['start']+i)*8:(parts[name]['start']+i)*8+8] for i in range(parts[name]['count'])]
    face = [v for v in front('face_effect_mouth') if v[7] < -.2]
    a, b = min(face, key=lambda v: v[0]), max(face, key=lambda v: v[0]); lo, hi = min(face, key=lambda v: v[1]), max(face, key=lambda v: v[1])
    u = (a[3]+(0-a[0])*(b[3]-a[3])/(b[0]-a[0]))*size
    ys = [v[1] for v in front('mamu_mark')] if 'mamu_mark' in parts else [(lo[1]+hi[1])/2]
    y = (min(ys)+max(ys))/2
    v = (lo[4]+(y-lo[1])*(hi[4]-lo[4])/(hi[1]-lo[1]))*size
    return u, v if y >= lo[1] and abs(v-lo[4]*size) >= 4 else None


def wet_edge():
    """The small wet edge at the front base under the stream, in the continuous sole projection the baked sole uses
    (WoundRenderer.soleTexture: 1024x256, u around the body with the face front at the centre column, v = (2 - y)/2.5 for
    y = height x 9.6, rows below v 0.8 unused), drawn on a 64x16 grid of 16 px cells (about one face texel each) in the
    stream's line language: an outlined pale wet mound about +-14 degrees wide at the front centre, with a highlight."""
    grid = Image.new('RGBA', (64, 16)); px = grid.load(); w, t = 2.5, 8
    def inside(c, r):  # a rounded mound whose top edge runs up in a short wet tongue
        d = abs(c+.5-32)
        return d <= w and r <= 12 and r >= t+(d/w)**2*(12-t)*.75-(1 if round(d-.5) % 3 == 1 and d < w-1 else 0)
    core = WET_CORE[:3]+(205,)
    for r in range(16):
        for c in range(64):
            if inside(c, r):
                rim = not all(inside(c+dc, r+dr) for dc, dr in ((1, 0), (-1, 0), (0, -1)))
                px[c, r] = WET_EDGE if rim else core
    for c, r in ((29, t+3), (30, t+2)): px[c, r] = WET_SHINE
    return grid.resize((1024, 256), Image.NEAREST)


def puddle():
    """The ground puddle (top-down, 32x32, drawn as a round pool: the ground quad is 1 body-width-fraction wide and 0.68 of
    that deep, so it lies as a flat ellipse; everything stays inside radius 12 so the lobed splat fan never cuts it): an
    outlined pale sugar-water pool with a slightly lobed edge, a thin inner shallow ring and two highlight strokes."""
    image = Image.new('RGBA', (32, 32)); px = image.load(); cx = cy = 15.5; r0 = 11
    def edge(a): return r0*(1+.07*math.sin(3*a+.6)+.04*math.sin(5*a+2.1))
    def inside(x, y, grow=0.): return math.hypot(x+.5-cx, y+.5-cy) <= edge(math.atan2(y+.5-cy, x+.5-cx))+grow
    for y in range(32):
        for x in range(32):
            if not inside(x, y): continue
            rim = not inside(x, y, -1)
            px[x, y] = WET_EDGE if rim else WET_CORE[:3]+((170,) if not inside(x, y, -2.5) else (215,))
    for x, y in ((10, 11), (11, 10), (12, 10), (13, 9), (19, 21), (20, 20)): px[x, y] = WET_SHINE
    return image


def outputs():
    files, records = {}, {}
    for folder in sorted((ASSETS/'textures/entity').iterdir()):
        model_path = ASSETS/'yukkuri'/(folder.name+'.json')
        if not folder.is_dir() or not model_path.is_file() or not (folder/'teary.png').is_file() or own_faces(folder.name): continue
        model = json.loads(model_path.read_text(encoding='utf-8'))
        teary = Image.open(folder/'teary.png').convert('RGBA'); neutral = Image.open(folder/'neutral.png').convert('RGBA')
        assert teary.size == neutral.size, folder.name
        found = boxes(model, teary.width); assert set(found) == set(CLEARED+EYES+(MOUTH,)+BROWS+BLUSH), folder.name
        surprise = Image.open(folder/'surprise.png').convert('RGBA'); assert surprise.size == teary.size, folder.name
        faces = {}
        box = found[MOUTH]
        sad = teary.copy()
        sad.paste(Image.open(folder/'ashamed.png').crop(box), box[:2])
        for name in CLEARED: sad.paste(neutral.crop(found[name]), found[name][:2])
        for name in EYES: lower_lid(sad, found[name])
        faces['sad'] = sad
        afraid = teary.copy()
        for name in CLEARED: afraid.paste(neutral.crop(found[name]), found[name][:2])
        for name in EYES: afraid.paste(surprise.crop(found[name]), found[name][:2]); pupil(afraid, found[name], teary.width/256)
        held = afraid.copy()
        held.paste(Image.open(folder/'endure.png').crop(box), box[:2])
        faces['afraid_b'] = held
        predator = folder.name in ('remilia', 'flandre')
        size = box[2]-box[0], box[3]-box[1]
        afraid.paste((FANGED_FEAR if predator else FEAR).resize(size, Image.Resampling.NEAREST), box[:2])
        faces['afraid'] = afraid
        sob = Image.open(folder/'squeezed_frown_b.png').convert('RGBA')
        sob.paste((FANGED_SOB if predator else SOB).resize(size, Image.Resampling.NEAREST), box[:2])
        faces['squeezed_sob'] = sob
        records[folder.name] = {}
        for face, out in faces.items():
            data = io.BytesIO(); out.save(data, format='PNG'); data = data.getvalue()
            target = folder/f'{face}.png'; files[target] = data
            records[folder.name][face] = {'runtime': target.relative_to(ROOT).as_posix(), 'sha256': hashlib.sha256(data).hexdigest()}
        spot = anchor(model, teary.width)
        if spot[1] is not None:
            cells = boxes(model, teary.width, True)
            for part in LEAK:
                data = io.BytesIO(); leak_layer(teary.width, cells, spot, part).save(data, format='PNG'); data = data.getvalue()
                target = LAYERS/f'{folder.name}_{part}.png'; files[target] = data
                records[folder.name][f'leak_{part}'] = {'runtime': target.relative_to(ROOT).as_posix(), 'sha256': hashlib.sha256(data).hexdigest()}
        records[folder.name]['from'] = {n: hashlib.sha256((folder/f'{n}.png').read_bytes()).hexdigest() for n in ('teary', 'neutral', 'surprise', 'ashamed', 'endure', 'squeezed_frown_b')
                                         if (folder/f'{n}.png').is_file()}
    marks = {}
    for path, image in ((WET, wet_edge()), (PUDDLE, puddle())):
        data = io.BytesIO(); image.save(data, format='PNG'); files[path] = data.getvalue()
        marks[path.stem] = {'runtime': path.relative_to(ROOT).as_posix(), 'sha256': hashlib.sha256(data.getvalue()).hexdigest()}
    manifest = {'status': 'pending_user_review', 'origin': 'project design', 'recipe': {'sad': 'teary atlas, tear and mouth-effect cells from neutral, slight frown from ashamed, top quarter of each eye under a flat lid line',
                           'afraid': 'teary atlas, tear and mouth-effect cells from neutral, eyes from surprise with a small dark pupil, tongue against the lower lip and one predator canine under each upper lip peak (face-afraid-r7, approved 2026-12-16)',
                           'afraid_b': 'same startled eyes, trembling closed mouth from endure',
                           'squeezed_sob': 'squeezed_frown_b with a downturned open mouth',
                           'leak_spurt': 'textures/props/leak, the form\'s atlas layout, empty but for the first spurt from the mamu site on the centre line of the mouth-effect card',
                           'leak_stream': 'the same card, one stream to its lower edge (none where the mamu site lies below the card: bean, house)',
                           'leak_wet': 'textures/props/body_wounds, sole projection: a small outlined pale wet edge at the front base under the stream, there from the moment it runs until it dries',
                           'leak_puddle': 'textures/effects, 32x32 top-down: a small outlined pale ground puddle left where the stream ends'},
                'builder': Path(__file__).relative_to(ROOT).as_posix(), 'builder_sha256': hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                'models': records, 'marks': marks}
    files[HERE/'manifest.json'] = (json.dumps(manifest, indent=2)+'\n').encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__); parser.add_argument('--check', action='store_true'); args = parser.parse_args()
    files = outputs()
    for path, data in files.items():
        if args.check: assert path.is_file() and path.read_bytes() == data, 'Outdated: '+str(path)
        else: path.parent.mkdir(exist_ok=True); path.write_bytes(data)
    print(f'sad, afraid and sob faces and leak layers, {len(files)-3} pictures, the wet edge and the puddle '+('verified' if args.check else 'written'))
