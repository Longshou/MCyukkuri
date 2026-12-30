"""Pixel textures of filling: skin split by a squeeze with its irregular edge, filling at and in the mouth, on a hand, splats on the ground.

One index drawing per picture, coloured with every filling palette of hair_wounds.json, written to
textures/filling/<palette>/<name>.png. Colours are opaque or absent, as on the faces. Run: <py> author.py
"""
import json
from pathlib import Path
import random

from PIL import Image

ROOT = Path(__file__).resolve().parents[5]
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
OUT = ASSETS/'textures/filling'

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
            length, peak = rng.randint(4, 8)+reach, rng.randint(min(2, reach-1), reach)
            for k, (x, y) in enumerate(points[i:i+length]):
                swell = min(k, length-1-k)
                wide = min(peak, 1+swell)-(rng.random() < .3 and swell > 1)
                for step in range(1, wide+1):
                    put(cells, x+side*step, y, 'l' if step < wide else 'm', over=False)
            i += length+rng.randint(*bare)


def split(cells, rng, x, top, bottom, lean, reach, gape=0):
    points = path(rng, x, top, bottom, lean)
    fringe(cells, rng, points, reach, (1, 3))
    for i, (px, py) in enumerate(points):
        middle = min(i, len(points)-1-i)/max(1, len(points)*.5)
        open_ = round(gape*min(1, middle*1.6))
        put(cells, px, py, 'k')
        for k in range(1, open_+1):
            put(cells, px+k, py, 'b' if k == 1 else 'l')
        put(cells, px+open_+1, py, 't', over=False)
    return points


def crumbs(cells, rng, points, count, far):
    """Loose specks a little off the split."""
    for _ in range(count):
        x, y = rng.choice(points)
        x += rng.choice((-1, 1))*rng.randint(3, far); y += rng.randint(-1, 1)
        put(cells, x, y, 'l', over=False)
        put(cells, x+rng.choice((0, 1)), y+1, 'm', over=False)


def crack(grade, seed):
    """One fine split with an edge of filling, longer and with a short side split from the second grade, opening a little at the third."""
    rng = random.Random(f'1-{grade}-{seed}')
    width, height = 26, 46
    cells = grid(width, height)
    length = (12, 20, 30)[grade-1]
    top = (height-length)//2
    lean = rng.uniform(.08, .2)*(1 if seed == 'a' else -1)
    points = split(cells, rng, width//2, top, top+length, lean, 1+grade, (0, 0, 2)[grade-1])
    if grade > 1:
        x, y = points[len(points)*2//5]
        side = rng.choice((-1, 1))
        for k in range(3+grade):
            px, py = x+side*(1+k), y+1+k*2//3
            put(cells, px, py, 'k'); put(cells, px, py+1, 'l' if px % 3 else 'm', over=False)
    crumbs(cells, rng, points, grade, 5+grade)
    return cells


PICTURES = {
    # Filling at the other corner of the mouth (seen right).
    'mouth_right': blob('''
.....m.
..llm..
.llllm.
.bllll.
..bblm.
...m...
'''),
    # One corner smeared out over the cheek, a dab at the other, specks on the chin.
    # Filling that has risen into the open mouth and comes over the lower lip.
    'pool': blob('''
....ll...lll..
..llgglllllll.
.lllllllgglll.
lllglllllllllb
bllllllblllllb
.bb.lllb.lbbb.
.....llb..b...
.....glb......
......b.......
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
}


def splat(size, seed, arms):
    """Seen from above: a soft uneven blot of paste with a darker rim and a wet glint."""
    import math
    rng = random.Random(f'splat-{seed}')
    cells, centre = grid(size, size), (size-1)/2
    waves = [(rng.uniform(.03, .06), rng.choice((2, 3, 5)), rng.uniform(0, 6.3)) for _ in range(3)]
    spikes = [(rng.uniform(0, 6.283), rng.uniform(.08, .18)) for _ in range(arms)]
    def edge(angle):
        r = .68+sum(a*math.sin(n*angle+p) for a, n, p in waves)
        for at, far in spikes:
            away = abs((angle-at+math.pi) % (2*math.pi)-math.pi)
            r += far*max(0, 1-(away/.6)**2)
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
    return cells


def smear(seed):
    """Paste wiped and run on a hand, the fingers down: a thick patch, thin places that show the skin, short runs of uneven length."""
    rng = random.Random(f'hand-{seed}')
    width, height = 16, 16
    cells = grid(width, height)
    low = [9+rng.randint(-1, 1) for _ in range(width)]
    for at in rng.sample(range(3, 13), 4):
        long = rng.randint(2, 5)
        for x, less in ((at, 0), (at+1, rng.randint(1, 2))):
            low[x] = max(low[x], min(height-1, 10+long-less))
    for x in range(width):
        side = abs(x-7.5)/7.5
        top = round(2+5*side**2.2+rng.uniform(-.7, .7))
        end = round(low[x]-4*side**3)
        for y in range(top, end+1):
            rim = y == top or y == end or side > .86
            cells[y][x] = CLEAR if rim and rng.random() < .25 else 'd' if rim else 'b' if y > end-3 or rng.random() < .12 else 'l'
    for _ in range(3):                      # wiped thin
        x, y = rng.randint(3, 11), rng.randint(4, 8)
        for k in range(rng.randint(2, 4)):
            put(cells, x+k, y-k//2, CLEAR if k else 'b')
    x, y = rng.randint(4, 8), rng.randint(4, 6)
    for k in range(3):
        put(cells, x+k, y-k//2, 'g')
    return cells


def pictures():
    out = dict(PICTURES)
    for n, (size, arms) in enumerate(((13, 2), (17, 3), (23, 4), (29, 5)), 1):
        for seed in 'ab':
            out[f'splat_{n}{seed}'] = splat(size, f'{n}{seed}', arms)
    for seed in 'ab':
        out[f'hand_{seed}'] = smear(seed)
    for grade in (1, 2, 3):
        for seed in 'ab':
            out[f'crack_{grade}{seed}'] = crack(grade, seed)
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
