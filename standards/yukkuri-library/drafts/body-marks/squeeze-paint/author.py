"""Pixel textures of the squeeze: split skin with an irregular edge of filling, filling at the mouth, drops, lumps and splats.

One index drawing per picture, coloured with every filling palette of hair_wounds.json, written to
textures/squeeze/<palette>/<name>.png. Colours are opaque or absent, as on the faces. Run: <py> author.py
"""
import json
from pathlib import Path
import random

from PIL import Image

ROOT = Path(__file__).resolve().parents[5]
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
OUT = ASSETS/'textures/squeeze'

# Index colours: k split, t torn dough (as on the existing cuts), m skin soaked by filling, d/b/l/g filling from dark to wet.
CLEAR = '.'
SKIN = (255, 228, 182)


def blob(rows):
    return [list(row) for row in rows.strip('\n').split('\n')]


def grid(width, height):
    return [[CLEAR]*width for _ in range(height)]


def put(cells, x, y, tone, over=True):
    if 0 <= y < len(cells) and 0 <= x < len(cells[0]) and (over or cells[y][x] == CLEAR):
        cells[y][x] = tone


def path(rng, x, top, bottom, lean):
    """A split that runs down in short straight stretches and single steps aside, the way the drawn cuts do; `lean` is its slant."""
    points, y, at = [], top, float(x)
    while y < bottom:
        for _ in range(rng.randint(2, 4)):
            if y < bottom:
                points.append((x, y)); y += 1; at += lean
        x += rng.choice((-1, 1)) if abs(at-x) < .8 else (1 if at > x else -1)
    return points


def fringe(cells, rng, points, reach, bare=(1, 4)):
    """Filling pushed out along the split: rounded patches of uneven width, bare stretches between, a soaked outer edge."""
    for side in (-1, 1):
        i = rng.randint(0, 4)
        while i < len(points):
            length, peak = rng.randint(4, 8), rng.randint(1, reach)
            for k, (x, y) in enumerate(points[i:i+length]):
                swell = min(k, length-1-k)
                wide = min(peak, 1+swell-(rng.random() < .3 and swell > 1))
                for step in range(1, wide+1):
                    put(cells, x+side*step, y, 'l' if step < wide else 'm', over=False)
            i += length+rng.randint(*bare)


def split(cells, rng, x, top, bottom, lean, reach, gape=0):
    points = path(rng, x, top, bottom, lean)
    fringe(cells, rng, points, reach)
    for i, (px, py) in enumerate(points):
        middle = min(i, len(points)-1-i)/max(1, len(points)*.5)
        open_ = round(gape*min(1, middle*1.6))
        put(cells, px, py, 'k')
        for k in range(1, open_+1):
            put(cells, px+k, py, 'k' if k == open_ else 'd')
        put(cells, px+open_+1, py, 't', over=False)
    return points


def crumbs(cells, rng, points, count, far):
    """Loose specks a little off the split."""
    for _ in range(count):
        x, y = rng.choice(points)
        x += rng.choice((-1, 1))*rng.randint(3, far); y += rng.randint(-1, 1)
        put(cells, x, y, 'l', over=False)
        put(cells, x+rng.choice((0, 1)), y+1, 'm', over=False)


def crack(way, grade, seed):
    """way 1: one fine split with an edge of filling; 2: several fine scratches; 3: a split that wells up and runs."""
    rng = random.Random(f'{way}-{grade}-{seed}')
    width, height = 26, 46
    cells = grid(width, height)
    length = (12, 20, 30)[grade-1]
    top = 2 if way == 3 else (height-length)//2
    lean = rng.uniform(.08, .2)*(1 if seed == 'a' else -1)
    if way == 2:
        lines = (2, 3, 5)[grade-1]
        for n in range(lines):
            size = rng.randint(6, 8)+grade*2
            start = height//2+round((n-(lines-1)/2)*(7-grade))-size//2+rng.randint(-1, 1)
            x = width//2+((n % 3)-1)*(4+(grade == 3))
            points = split(cells, rng, x, max(2, start), min(height-3, start+size), lean*2.4, 2)
        return cells
    points = split(cells, rng, width//2, top, top+length, lean, 1+grade, (0, 0, 2)[grade-1])
    if grade > 1:   # a short side split leaves the main one
        x, y = points[len(points)*2//5]
        side = rng.choice((-1, 1))
        branch = [(x+side*(1+k), y+1+k*2//3) for k in range(3+grade)]
        for px, py in branch:
            put(cells, px, py, 'k'); put(cells, px, py+1, 'l' if px % 3 else 'm', over=False)
    crumbs(cells, rng, points, grade, 5+grade)
    if way == 3:    # filling gathers at the lower end and runs a little way down the skin
        x, y = points[-1]
        for k in range((2, 5, 8)[grade-1]):
            x += k == 4
            put(cells, x, y+k, 'l'); put(cells, x+1, y+k, 'b' if grade > 1 else 'm')
        end = blob('.ll.\nlglb\nlllb\n.bb.' if grade > 1 else 'll\nlb')
        for j, row in enumerate(end):
            for i, tone in enumerate(row):
                if tone != CLEAR:
                    put(cells, x-(grade > 1)+i, y+k+j, tone)
    return cells


PICTURES = {
    # Filling at the corners of the mouth, one picture for each corner (left and right as seen).
    'mouth_left': blob('''
...m....
.mlll...
.llllb..
mlgllb..
.lllbb..
.mlbb...
...lm...
........
.m......
'''),
    'mouth_right': blob('''
.....m.
..llm..
.llllm.
.bllll.
..bblm.
...m...
'''),
    # One corner smeared out over the cheek, a dab at the other, specks on the chin.
    'smear': blob('''
..m...........
.mllm.mm......
mllllllllm....
.lllgglllllm..
..mllllllllbb.
m..mlllllbbbb.
.....mllbbbb..
.......mbbm...
..m.......m...
.lm...........
........m.....
.......ml.....
'''),
    # Filling that has risen into the open mouth and comes over the lower lip.
    'pool': blob('''
....bb....bbb...
..blllbbblllbbb.
.blllllblllllbbb
bbllgglllllbblbb
bblllllllbbllbbd
dbbllbbllllllbbd
.dbbbbblllllbbd.
..d.bbbbllbbd...
.....bbbbbd.....
......bbb.......
......dbb.......
.......d........
'''),
    # Runs from one corner down over the chin: thin, uneven, with beads on the way.
    'chin': blob('''
..mll...
.mllll..
.llgllb.
.lllllb.
.mlllbb.
..mllb..
...llm..
...lb...
...lb...
...lm...
..mlb...
..llb...
..llbm..
...lb...
...lb...
...ml...
....l...
....lm..
...mlb..
...llb..
..mlllb.
..lgllb.
..llllb.
...lbb..
'''),
    # The drops: gathering on the lip, letting go, falling, and the small crown where one lands.
    'bead': blob('''
.ll.
llll
lglb
.bb.
'''),
    'hang': blob('''
.l..
.ll.
.ll.
llll
lglb
lllb
.bb.
'''),
    'drop': blob('''
..l..
..l..
.ll..
.lll.
llllb
lgllb
llllb
.llb.
'''),
    'drop_small': blob('''
.l.
.l.
lll
lgb
.b.
'''),
    'lump': blob('''
...bbb...
.bblbbbb.
bblgbbdbb
bbbbbbbbd
bdbbblbbd
bbbbbbbdd
.dbbdbdd.
...ddd...
'''),
    'lump_small': blob('''
..bb..
blgbb.
bbbbdb
bbdbbd
.dbdd.
'''),
    'crown': blob('''
b.....b.....b
....b...l....
..b.bb.bb.b..
.bb.bbbbb.bb.
.dbbbblbbbbd.
...ddbbbdd...
'''),
}


def splat(size, seed, arms):
    """Seen from above: an uneven blot with a darker rim, a wet glint and thrown specks."""
    import math
    rng = random.Random(f'splat-{seed}')
    cells, centre = grid(size, size), (size-1)/2
    waves = [(rng.uniform(.03, .08), rng.randint(2, 5), rng.uniform(0, 6.3)) for _ in range(3)]
    spikes = [(rng.uniform(0, 6.283), rng.uniform(.1, .26)) for _ in range(arms)]
    def edge(angle):
        r = .68+sum(a*math.sin(n*angle+p) for a, n, p in waves)
        for at, far in spikes:
            away = abs((angle-at+math.pi) % (2*math.pi)-math.pi)
            r += far*max(0, 1-away/.34)
        return min(.98, r)*centre
    for y in range(size):
        for x in range(size):
            dx, dy = x-centre, y-centre
            far, rim = math.hypot(dx, dy), edge(math.atan2(dy, dx))
            if far <= rim:
                cells[y][x] = 'd' if far > rim-1.15 else 'b' if far > rim-2.6 and dx+dy > 0 else 'l' if size < 20 or far < rim-3 else 'b'
    lit = round(size*.16)
    for k in range(lit):
        put(cells, round(centre-size*.17)+k, round(centre-size*.16)-k//2, 'g' if 0 < k < lit-1 else 'l')
        put(cells, round(centre-size*.17)+k, round(centre-size*.16)-k//2+1, 'g')
    for _ in range(size//3):
        a = rng.uniform(0, 6.283); r = rng.uniform(.8, .97)*centre
        put(cells, round(centre+math.cos(a)*r), round(centre+math.sin(a)*r), 'd', over=False)
    for _ in range(size//4):    # bits of bean in it
        a = rng.uniform(0, 6.283); r = rng.uniform(.1, .45)*centre
        x, y = round(centre+math.cos(a)*r), round(centre+math.sin(a)*r)
        if cells[y][x] in 'bl':
            cells[y][x] = rng.choice('db')
    return cells


def pictures():
    out = dict(PICTURES)
    for n, (size, arms) in enumerate(((13, 2), (17, 3), (23, 4), (29, 5)), 1):
        for seed in 'ab':
            out[f'splat_{n}{seed}'] = splat(size, f'{n}{seed}', arms)
    for way in (1, 2, 3):
        for grade in (1, 2, 3):
            for seed in 'ab':
                out[f'crack_{way}_{grade}{seed}'] = crack(way, grade, seed)
    return out


def palettes():
    rows = json.loads((ASSETS/'yukkuri_presentation/hair_wounds.json').read_text(encoding='utf-8'))
    out = {}
    for name, row in rows['filling_palettes'].items():
        leak, wall = row['leak'], row['cavity_controls']
        dark = min(wall, key=lambda c: sum(c[3:6]))[3:6]
        out[name] = dict(k=dark, d=leak['deep'], b=leak['base'], l=leak['lit'], g=leak['gloss'], t=wall[0][3:6],
                         m=[round(a*.45+b*.55) for a, b in zip(leak['lit'], SKIN)])
    return out


def main():
    drawn = pictures()
    for name, tones in palettes().items():
        folder = OUT/name
        folder.mkdir(parents=True, exist_ok=True)
        for picture, cells in drawn.items():
            image = Image.new('RGBA', (len(cells[0]), len(cells)))
            for y, row in enumerate(cells):
                assert len(row) == image.width, (picture, y)
                for x, tone in enumerate(row):
                    if tone != CLEAR:
                        image.putpixel((x, y), (*tones[tone], 255))
            image.save(folder/f'{picture}.png', optimize=True)
    print(f'{len(drawn)} pictures in {len(palettes())} fillings')


if __name__ == '__main__':
    main()
