"""Draft: stills and films of the ways to show a birth (versions.json), beside the one in the game, by the software rasterizer.

`<py> .../birth-show/show.py still NAME --version present dough --model reimu [--child marisa ...] [--place hat|nest|ground|boat] --at 100 128 ...`
draws moments (ticks from the first pain on, LiveBirthGeometry's delivery clock and then the rest) into .local/tmp/birth-show/NAME.png.
`film NAME ...` draws a run of every tick (or `--fps`) into an mp4 with one column a version; `page` writes the review page."""
import argparse
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile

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
SEAT = {'hat': (-25.5, [0, -3.0, 3.0]), 'nest': (-19.5, [0, -2.9, 2.9]), 'ground': (-18, [0, -2.9, 2.9]), 'boat': (-7.2, [0, 1.6, -1.6])}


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
            image = Image.open(path).convert('RGBA'); tiled = Image.new('RGBA', (image.width*extent[0], image.height*extent[1]))
            for a in range(extent[0]):
                for b in range(extent[1]): tiled.paste(image, (a*image.width, b*image.height))
            if tint: tiled = Image.merge('RGBA', [c.point(lambda v, t=t: round(v*t/255)) for c, t in zip(tiled.split()[:3], tint)]+[tiled.split()[3]])
            images[f'{ident}:{k}'] = (tiled, start, image.width); slots.append(f'{ident}:{k}')
        props.append(dict(id=ident, slots=slots, **where))
    if place == 'hat': prop('marisa_hat_turned', at=[0, 3.2, deep], scale=[1, .29, 1], yaw=90); low = 1.2
    if place == 'nest': prop('large_yukkuri_nest', at=[0, -1, -9], scale=[1, 1, 1], yaw=0); ground['y'] = -1
    if aboard:
        hull = P.read(ASSETS/'yukkuri_presentation/hull_bounds/aquatic_marisa.json') if (ASSETS/'yukkuri_presentation/hull_bounds/aquatic_marisa.json').is_file() else P.read(next((ASSETS/'yukkuri_presentation/hull_bounds').glob('*.json')))
        seat = [16*hull['captain_seat'][a] for a in 'xyz']; k = hull['scale']
        prop(hull['hull'], at=[-v for v in seat], scale=[k, k, k], yaw=0)
        ground = dict(y=16*hull['waterline_y']-seat[1], tile=4, colours=[[116, 164, 206], [109, 157, 200]]); low = 16*hull['floor']['y']-seat[1]
    side = max(max(i[0].size) for i in images.values()); columns = math.ceil(math.sqrt(len(images))); sheet = Image.new('RGBA', (side*columns,)*2); slots = {}
    for n, (name, (image, start, *tile)) in enumerate(images.items()):
        x, y = n % columns*side, n//columns*side; sheet.paste(image, (x, y)); slots[name] = dict(x=x, y=y, size=tile[0] if tile else image.width, low=start)
    # How it comes down: over the near brim into the hat, otherwise a short slide down; a version may let it bounce and turn over.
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
    far = {'hat': ([0, 4.5, -11], 14.5), 'nest': ([0, 5.5, -7], 14), 'ground': ([0, 6, -5.5], 12.8), 'boat': ([0, 6, -3], 14)}[place]
    return [dict(name='front', az=0, el=20 if place != 'hat' else 34, center=far[0], radius=far[1]), dict(name='side', az=40, el=30, center=far[0], radius=far[1])]


def background(image):
    canvas = Image.new('RGB', image.size, P.REVIEW_BG); canvas.paste(image, (0, 0), image); return canvas


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); sub = ap.add_subparsers(dest='do', required=True)
    for name in ('still', 'film'):
        p = sub.add_parser(name); p.add_argument('name'); p.add_argument('--version', nargs='+', default=list(NAMES)); p.add_argument('--model', default='reimu')
        p.add_argument('--child', nargs='+', default=['marisa']); p.add_argument('--place', default='ground', choices=SEAT); p.add_argument('--close', action='store_true')
        p.add_argument('--size', type=int, nargs=2, default=[340, 300]); p.add_argument('--view', nargs='*'); p.add_argument('--at', type=float, nargs='+')
        p.add_argument('--from', dest='start', type=float, default=0); p.add_argument('--to', type=float); p.add_argument('--fps', type=int, default=20)
    args = ap.parse_args(); OUT.mkdir(parents=True, exist_ok=True)
    look = [v for v in views(args.place, args.close) if not args.view or v['name'] in args.view]
    if args.do == 'still':
        rows = [(version, v['name'], scene_) for version in args.version for scene_ in [scene(version, args.model, args.child, args.place, args.at, look, args.size)] for v in look]
        w, h = args.size; sheet = Image.new('RGB', (w*len(args.at), (h+20)*len(rows)), '#fff'); draw = ImageDraw.Draw(sheet)
        for r, (version, v, pictures) in enumerate(rows):
            for c, t in enumerate(args.at):
                sheet.paste(background(pictures[t, v]), (c*w, r*(h+20)+20)); draw.text((c*w+4, r*(h+20)+2), f'{NAMES[version]} {v} · {t:g}', font=P.font(13), fill='#222')
        sheet.save(OUT/f'{args.name}.png'); print(OUT/f'{args.name}.png')


if __name__ == '__main__':
    main()
