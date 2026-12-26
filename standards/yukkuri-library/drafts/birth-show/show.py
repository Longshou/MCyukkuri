"""Draft: stills and films of the ways to show a birth (versions.json), beside the one in the game, by the software rasterizer.

`<py> .../birth-show/show.py still NAME --version present dough --model reimu [--child marisa ...] [--place hat|nest|ground|boat] --at 100 128 ...`
draws moments (ticks from the first pain on, LiveBirthGeometry's delivery clock and then the rest) into .local/tmp/birth-show/NAME.png.
`check` measures that nothing hides the mother's mouth and every child clears the brim; `page` draws the films and strips of the review page
(preview.py collection puts them up)."""
import argparse
import hashlib
import inspect
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts')); sys.path.insert(0, str(HERE))
import preview as P
import author

ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
OUT = author.OUT
PREPARATION, STRAIN, LATER, EMERGENCE, RESTING = 100, 28, 20, 64, 48       # LiveBirthGeometry
TAKEN, LEFT = P.TAKEN, P.LEFT
BIRTH = P.read(ASSETS/'yukkuri_presentation/family.json')['growth']['birth']['live']['scale']
NAMES = {'present': '现在的', **{k: v['name'] for k, v in author.versions()['versions'].items()}}
SEAT = {'hat': (-25.5, [0, -3.0, 3.0]), 'nest': (-17.5, [0, -2.9, 2.9]), 'ground': (-18, [0, -2.9, 2.9]), 'boat': (-7.2, [0, 1.6, -1.6])}


def smooth(q):
    q = min(1, max(0, q)); return q*q*(3-2*q)


def strain(i): return STRAIN if i == 0 else LATER
def starts(i): return PREPARATION+sum(strain(k)+EMERGENCE+RESTING for k in range(i))
def born_at(i): return starts(i)+strain(i)+EMERGENCE


def course(tick, count):
    """Which child is next, the frame of the labour clip and how many are out; past the last birth the rest."""
    last = born_at(count-1)
    if tick >= last: return None, tick-last, count
    if tick < PREPARATION: return 0, author.CYCLE+tick, 0
    i = 0
    while tick >= starts(i+1): i += 1
    phase = tick-starts(i)
    if i: phase = phase*STRAIN/LATER if phase < LATER else phase-LATER+STRAIN
    if phase >= STRAIN+EMERGENCE: return i+1, phase, i+1
    return i, phase, i


def moment(version, row, tick, count, child, aboard):
    """Everything the scene needs of this tick, as the game works it out (LiveBirthGeometry), or as the version's row says."""
    nxt, frame, out = course(tick, count)
    if nxt is None:
        belly = LEFT*max(0, 1-frame/160)+(1-TAKEN-LEFT)*(1-.55*smooth((frame-6)/20)-.45*smooth((frame-30)/20))
        close = smooth((belly/(1-TAKEN)-.87)/.11); clip, time = 'postpartum', frame/20
        birth = dict(extension=close) if version != 'present' else None
        if version == 'present' and close > 0: birth = dict(child=child, scale=BIRTH, progress=0, extension=close)
        press, frame = 0, author.BORN+min(frame, author.CYCLE-author.BORN-1)
    else:
        belly, clip, time = 1-TAKEN*out/count, 'boat_labor' if aboard else 'labor', frame/20
        birth = dict(extension=smooth(tick/5)); under = STRAIN < frame <= STRAIN+EMERGENCE and nxt == out
        press = P.contraction(time)
        if version == 'present':
            q = frame-STRAIN; progress = (.42*smooth(q/24) if q <= 36 else .42+.58*smooth((q-36)/28)) if under else 0
            belly *= 1-TAKEN/count/(1-TAKEN*out/count)*smooth((progress-.42)/.58); birth.update(child=child, scale=BIRTH, progress=progress)
        elif under: birth.update(child=child, scale=BIRTH, take=TAKEN/count/(1-TAKEN*out/count))
    if version != 'present': birth.update(show=row['show'], frame=frame)
    if birth and aboard: birth['aboard'] = True
    return dict(clip=clip, time=time, belly=[belly, press], birth=birth)


def scene(version, model, kids, place, ticks, views, size):
    """Frames (tick, view name) -> image."""
    row = author.versions()['versions'].get(version); aboard = place == 'boat'; count = len(kids)
    clips = author.load(model, {version: row})[version] if row else None
    source = lambda name: P.resolved_clip(ROOT, model, name) if clips is None else clips[name]
    faces = {face for name in ('boat_labor' if aboard else 'labor', 'postpartum') for _, _, face in source(name)['expression_spans']} | {'neutral'}
    turns = P.read(ASSETS/'yukkuri_presentation/face_library.json')['animations']
    faces |= {f for face in list(faces) for f in turns.get(face, {}).get('frames', [])}
    pictures = {f'{model}/{f}': ASSETS/f'textures/entity/{model}/{f}.png' for f in faces}
    for kid in kids: pictures.update({f'{kid}/{f}': ASSETS/f'textures/entity/{kid}/{f}.png' for f in ('sleep', 'waking', 'neutral', 'open_smile')})
    images = {k: (Image.open(v).convert('RGBA'), [0, 0]) for k, v in pictures.items()}
    skin = P.read(ASSETS/f'yukkuri/{model}.json'); part = next(p for p in skin['parts'] if 'body_surface' in p['name']); at = skin['vertices'][part['start']*8+3:part['start']*8+5]
    own = images[f'{model}/neutral'][0]; colour = own.getpixel((int(at[0]*own.width), int(at[1]*own.height)))
    tones = Image.new('RGBA', (16, 16))
    for k in range(16): tones.paste(tuple(min(255, round(v*(1-(1-min(k, 14)/14)*w))) for v, w in zip(colour[:3], (.42, .95, 1.2)))+(255,), (k, 0, k+1, 16))
    images['tones'] = (tones, [0, 0])
    specks = Image.new('RGBA', (16, 16))
    for k, c in enumerate([(252, 252, 250), (232, 235, 240), (150, 206, 236), (214, 239, 250), (255, 224, 120), (255, 243, 190), (246, 182, 176), (255, 224, 214)]): specks.paste(c+(255,), (k, 0, k+1, 16))
    images['specks'] = (specks, [0, 0]); images['belly'] = (Image.open(ASSETS/'textures/entity/belly.png').convert('RGBA'), [0, 0])
    props, ground = [], dict(y=0, tile=4, colours=[[176, 190, 148], [168, 182, 141]])
    deep, across = SEAT[place]; low = 0.
    def prop(ident, **where):
        actor, textures = P.actor(None, ident, None, [0, 0, 0]); slots = []
        for k, (path, tint, start, extent) in enumerate(textures):
            image = Image.open(path).convert('RGBA'); image = image.resize((max(image.size),)*2, Image.NEAREST); tiled = Image.new('RGBA', (image.width*extent[0], image.height*extent[1]))
            for a in range(extent[0]):
                for b in range(extent[1]): tiled.paste(image, (a*image.width, b*image.height))
            if tint: tiled = Image.merge('RGBA', [c.point(lambda v, t=t: round(v*t/255)) for c, t in zip(tiled.split()[:3], tint)]+[tiled.split()[3]])
            images[f'{ident}:{k}'] = (tiled, start, image.width); slots.append(f'{ident}:{k}')
        props.append(dict(id=ident, slots=slots, **where))
    if place == 'hat': prop('marisa_hat_turned', at=[0, 3.2, deep], scale=[1, .29, 1], yaw=90); low = 1.2
    if place == 'nest': prop('large_yukkuri_nest', at=[0, -1.75, -9], scale=[1, 1, 1], yaw=0); ground['y'] = -1.75
    if aboard:
        hull = P.read(ASSETS/'yukkuri_presentation/hull_bounds/aquatic_marisa.json') if (ASSETS/'yukkuri_presentation/hull_bounds/aquatic_marisa.json').is_file() else P.read(next((ASSETS/'yukkuri_presentation/hull_bounds').glob('*.json')))
        seat = [16*hull['captain_seat'][a] for a in 'xyz']; k = hull['scale']
        prop(hull['hull'], at=[-v for v in seat], scale=[k, k, k], yaw=0)
        # The water does not stand in the hollow of the hat.
        ground = dict(y=16*hull['waterline_y']-seat[1], tile=2, colours=[[116, 164, 206], [109, 157, 200]], hollow=[-seat[0], -seat[2], 16*hull['brim']['level_radius']]); low = 16*hull['floor']['y']-seat[1]
    side = max(max(i[0].size) for i in images.values()); columns = math.ceil(math.sqrt(len(images))); sheet = Image.new('RGBA', (side*columns,)*2); slots = {}
    for n, (name, (image, start, *tile)) in enumerate(images.items()):
        x, y = n % columns*side, n//columns*side; sheet.paste(image, (x, y)); slots[name] = dict(x=x, y=y, size=tile[0] if tile else image.width, low=start)
    # How it comes down: over the near brim into the hat, otherwise a short slide down; a version may let it bounce and spin like a top.
    fall = (row or {}).get('fall', {}); arc = {'hat': 3.4, 'boat': .15}.get(place, .1)
    children = [dict(id=kid, scale=BIRTH, seat=[across[i], low, deep], flight=6 if place != 'boat' else 3, arc=arc, wake=22, spin=fall.get('spin', False) and place != 'boat', bounce=fall.get('bounce', 0)*(1 if place != 'boat' else .5))
                for i, kid in enumerate(kids)]
    frames = []
    for tick in ticks:
        nxt = course(tick, count)[0]; kid = kids[min(count-1, nxt if nxt is not None else count-1)]
        f = moment(version, row, tick, count, kid, aboard); f['born'] = []
        for i in range(count):
            if tick >= born_at(i):
                end = moment(version, row, born_at(i)-1e-4, count, kids[i], aboard)
                f['born'].append(dict(i=i, since=tick-born_at(i))); f.update(last=end['birth'], lastBelly=end['belly'], lastClip=end['clip'], lastTime=end['time'])
        frames.append(f)
    (ROOT/'.local/tmp').mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT/'.local/tmp') as work:
        work = Path(work); (work/'t.rgba').write_bytes(sheet.tobytes())
        job = dict(root=str(ROOT), work=str(work), texture=str(work/'t.rgba'), textureSize=sheet.width, slots=slots, width=size[0], height=size[1], views=views, aboard=aboard,
                   mother=dict(id=model, clips=clips), children=children, props=props, ground=ground, frames=frames)
        P.write_json(work/'job.json', job)
        subprocess.run([os.environ.get('NODE', 'node'), str(HERE/'scene.cjs'), str(work/'job.json')], check=True)
        return {(t, v['name']): Image.frombytes('RGBA', tuple(size), (work/f"{i}-{v['name']}.rgba").read_bytes()) for i, t in enumerate(ticks) for v in views}


def views(place, close=False):
    """The front a little from above and three quarters from above, as a player stands before her."""
    if close: return [dict(name='front', az=0, el=10, center=[0, 4, -8], radius=4.6), dict(name='side', az=42, el=22, center=[0, 4, -8], radius=4.6)]
    far = {'hat': ([0, 5.5, -10], 15.5), 'nest': ([0, 5, -7], 14.5), 'ground': ([0, 6, -5.5], 12.8), 'boat': ([0, 5.5, -3], 14)}[place]
    return [dict(name='front', az=0, el=20 if place == 'ground' else 34, center=far[0], radius=far[1]), dict(name='side', az=40, el=30 if place == 'ground' else 36, center=far[0], radius=far[1])]


def shots(version, model, kids, place, ticks, look, size):
    """`scene`, kept on disk for these very sources, so a film can be laid out again without drawing it again."""
    row = author.versions()['versions'].get(version); key = hashlib.sha256(json.dumps([version, row, model, kids, place, look, size]).encode())
    for path in (HERE/'scene.cjs', ROOT/'src/main/java/io/github/longshou/mcyukkuri/pose/BirthShow.java', ROOT/'src/main/java/io/github/longshou/mcyukkuri/pose/BirthOpening.java',
                 ROOT/'src/main/java/io/github/longshou/mcyukkuri/pose/cli/RenderPose.java'): key.update(path.read_bytes())
    for part in (course, moment, scene): key.update(inspect.getsource(part).encode())
    folder = OUT/'shots'/f'{version}-{model}-{len(kids)}-{place}-{key.hexdigest()[:12]}'; folder.mkdir(parents=True, exist_ok=True)
    name = lambda t, v: folder/f"{t:g}-{v['name']}.png"
    missing = [t for t in ticks if not all(name(t, v).is_file() for v in look)]
    for at in range(0, len(missing), 60):
        for (t, view), image in scene(version, model, kids, place, missing[at:at+60], look, size).items(): background(image).save(folder/f'{t:g}-{view}.png')
    return {(t, v['name']): Image.open(name(t, v)) for t in ticks for v in look}


def film(name, columns, ticks, look, size, fps, shown=None):
    """One film: a column a (title, version, model, kids, place), a row a view; `look` None: each place from its own side only."""
    drawn = []
    for title, version, model, kids, place in columns:
        own = look or [v for v in views(place) if v['name'] == 'side']; pictures = shots(version, model, kids, place, ticks, own, size)
        drawn.append((title, lambda t, r, own=own, pictures=pictures: pictures[t, own[r]['name']]))
    w, h = shown or size; frames = []; rows = len(look or [0])
    for t in ticks:
        sheet = Image.new('RGB', (w*len(columns), h*rows), P.REVIEW_BG); draw = ImageDraw.Draw(sheet)
        for c, (title, picture) in enumerate(drawn):
            for r in range(rows): image = picture(t, r); sheet.paste(image if image.size == (w, h) else image.resize((w, h), Image.LANCZOS), (c*w, r*h))
            draw.text((c*w+8, 6), title, font=P.font(17), fill='#222', stroke_width=2, stroke_fill=P.REVIEW_BG)
        frames.append(sheet)
    folder = OUT/'page'; folder.mkdir(parents=True, exist_ok=True); P.encode_video(frames, folder/f'{name}.mp4', fps); print(folder/f'{name}.mp4', len(frames), flush=True)


def mouths(version, model, kid, ticks):
    """How much of her mouth is missing at each of these ticks (0..1): the same moments drawn with nothing coming out, seen straight from the front.
    What her skin does moves the mouth to and from the eye only, so any other difference is something before it or a hole through it."""
    look, size = [dict(name='m', az=0, el=0, center=[0, 6.4, -6], radius=3.6)], [360, 360]
    global moment
    real = scene(version, model, [kid], 'ground', ticks, look, size); full, whole = author.versions, moment
    def still():
        table = full(); show = table['versions'][version]['show']; show.pop('specks', None); show['skin']['gape'] = 0; return table
    def alone(version, row, tick, *rest):
        f = whole(version, row, tick, *rest); birth = f['birth'] or {}
        if birth.get('child') and tick in ticks:      # the belly goes down as if it came
            f['belly'][0] *= 1-birth['take']*smooth((author.LIBRARY['keyed'](birth['frame'], row['show']['progress'])-.42)/.58)
            for k in ('child', 'scale', 'take'): del birth[k]
        return f
    author.versions, moment = still, alone
    try: plain = scene(version, model, [kid], 'ground', ticks, look, size)
    finally: author.versions, moment = full, whole
    out = {}
    for t in ticks:
        a, b = (np.asarray(background(p[t, 'm']), int)[:, 115:245] for p in (real, plain)); ink = b.sum(axis=2) < 470
        rows = np.flatnonzero(ink.any(axis=1)); end = next((r for r, n in zip(rows, rows[1:]) if n-r > 9), rows[-1])     # the mark comes after a gap
        mask = ink.copy(); mask[end+1:] = False
        out[t] = float((np.abs(a-b).sum(axis=2)[mask] > 90).mean()) if mask.any() else 1.
    return out


def flights(row, kids, place='hat'):
    """How far the lowest of each child stays over the brim of the hat while it is above it (model units), as the server reckons it and as this version spins it round."""
    deep, across = SEAT[place]; near, far = deep+7.2, deep-6.5; out = []
    for i, kid in enumerate(kids):
        mesh = np.array(P.read(ASSETS/f'yukkuri/{kid}.json')['vertices']).reshape(-1, 8)[:, :3]*BIRTH; mid = BIRTH*4.6; body = mesh-[0, mid, 0]
        start, end, arc, flight = np.array([0, .6, -11]), np.array([across[i], 1.2, deep]), 3.4, 6; worst = [9., 9.]
        for q in np.linspace(0, 1, 61):
            at = start+(end-start)*q; at[1] += 4*arc*q*(1-q); a = 3*math.pi*(1-(1-6/18*q)**2)
            for k, turn in enumerate((0, a if row.get('fall', {}).get('spin') else 0)):
                y, z = body[:, 1], body[:, 2]*math.cos(turn)-body[:, 0]*math.sin(turn)
                over = (z+at[2] < near) & (z+at[2] > deep+4.35)          # the near brim, up to the edge of the hollow
                if over.any(): worst[k] = min(worst[k], float((y+at[1]+mid)[over].min()-3.2))
        out.append([round(w, 2) for w in worst])
    return out


def page(only=None):
    """What the user looks at: all five side by side, then for every version old beside new, a strip of its moments, the other mothers, and three into the hat, on the cushion and afloat."""
    table = author.versions(); wanted = lambda name: not only or name in only; near = [dict(name=v['name'], az=v['az'], el=v['el'], center=[0, 5.4, -6.5], radius=9.6) for v in views('ground')]
    size, ticks = [400, 350], list(range(66, 312)); new = table['order']
    if wanted('all'):
        film('0 五种并排（上正面，下斜上方）', [('现在的', 'present', 'reimu', ['marisa'], 'ground'), *[(f'{k} {NAMES[n]}', n, 'reimu', ['marisa'], 'ground') for k, n in enumerate(new, 1)]], ticks, near, size, 20, shown=(320, 280))
    for number, name in enumerate(new, 1):
        if not wanted(name): continue
        row = table['versions'][name]
        film(f'{number} {row["name"]}（左旧右新，上正面下斜上方）', [('现在的', 'present', 'reimu', ['marisa'], 'ground'), (f'{number} {row["name"]}', name, 'reimu', ['marisa'], 'ground')], ticks, near, size, 20)
        moments = [124, 140, 158, 178, 188, 193, 206, 228]; close = views('ground', True); pictures = shots(name, 'reimu', ['marisa'], 'ground', moments, close, [330, 290])
        strip = Image.new('RGB', (330*len(moments), 580), P.REVIEW_BG)
        for c, t in enumerate(moments):
            for r, v in enumerate(close): strip.paste(pictures[t, v['name']], (c*330, r*290))
        strip.save(OUT/'page'/f'{number}b {row["name"]} 近看：使劲、探头、缩回、再使劲、出来、收口、喘气、看孩子.png')
        film(f'{number}c {row["name"]} 别的妈妈', [('魔理沙', name, 'marisa', ['reimu'], 'ground'), ('蕾米莉亚', name, 'remilia', ['flandre'], 'ground'), ('帕秋莉', name, 'patchouli', ['reimu'], 'ground'), ('胖灵梦', name, 'reimu_deibu', ['reimu'], 'ground')],
             list(range(116, 240, 2)), [near[1]], [300, 260], 10)
        film(f'{number}d {row["name"]} 三只生进帽子、两只生在软垫上、两只生在帽船里', [('帽子', name, 'reimu', ['marisa', 'reimu', 'marisa'], 'hat'), ('软垫', name, 'reimu', ['reimu', 'marisa'], 'nest'), ('帽船', name, 'marisa', ['marisa', 'reimu'], 'boat')],
             list(range(124, 502, 3)), None, [340, 290], 20/3)
    return 0


def background(image):
    canvas = Image.new('RGB', image.size, P.REVIEW_BG); canvas.paste(image, (0, 0), image); return canvas


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); sub = ap.add_subparsers(dest='do', required=True)
    p = sub.add_parser('page'); p.add_argument('--only', nargs='*')
    for name in ('still',):
        p = sub.add_parser(name); p.add_argument('name'); p.add_argument('--version', nargs='+', default=list(NAMES)); p.add_argument('--model', default='reimu')
        p.add_argument('--child', nargs='+', default=['marisa']); p.add_argument('--place', default='ground', choices=SEAT); p.add_argument('--close', action='store_true')
        p.add_argument('--size', type=int, nargs=2, default=[340, 300]); p.add_argument('--view', nargs='*'); p.add_argument('--at', type=float, nargs='+')
    p = sub.add_parser('check'); p.add_argument('--model', nargs='+', default=['reimu', 'marisa', 'remilia', 'patchouli', 'reimu_deibu']); p.add_argument('--version', nargs='+', default=list(NAMES)[1:])
    args = ap.parse_args(); OUT.mkdir(parents=True, exist_ok=True)
    if args.do == 'page': return page(args.only)
    if args.do == 'still':
        look = [v for v in views(args.place, args.close) if not args.view or v['name'] in args.view]
        rows = [(version, v['name'], scene_) for version in args.version for scene_ in [scene(version, args.model, args.child, args.place, args.at, look, args.size)] for v in look]
        w, h = args.size; sheet = Image.new('RGB', (w*len(args.at), (h+20)*len(rows)), '#fff'); draw = ImageDraw.Draw(sheet)
        for r, (version, v, pictures) in enumerate(rows):
            for c, t in enumerate(args.at):
                sheet.paste(background(pictures[t, v]), (c*w, r*(h+20)+20)); draw.text((c*w+4, r*(h+20)+2), f'{NAMES[version]} {v} · {t:g}', font=P.font(13), fill='#222')
        sheet.save(OUT/f'{args.name}.png'); print(OUT/f'{args.name}.png')


    if args.do == 'check':
        rows = author.versions()['versions']; bad = 0
        for version in args.version:
            author.check(version, rows[version]); print(version, 'over the brim, upright and as drawn', flights(rows[version], ['marisa', 'reimu', 'flandre']), flush=True)
            for model in args.model:
                missing = mouths(version, model, 'flandre' if model == 'remilia' else 'marisa', [*range(130, 208, 4), 220, 236]); worst = max(missing, key=missing.get); bad += missing[worst] > .06
                print(f'{version} {model}: at most {missing[worst]:.0%} of her mouth hidden, at {worst}', flush=True)
        return bad


if __name__ == '__main__':
    sys.exit(main())
