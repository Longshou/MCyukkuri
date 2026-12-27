"""The 32 pictures of the compass that finds yukkuri (yukkuri_compass_00 .. _31), 16x16, turning as the vanilla compass does.

Picture 16 points up, 24 to the right, 0 down and 8 to the left. The case is a steamed bun with a round hole in its top, seen a little from above
like the vanilla one, in the ramps and the light of the other item icons (draw.py): light from the top left, the outline is the darkest step of what
it bounds, no half-transparent pixel. `STYLES` holds the cases that were drawn; `CHOSEN` is the one the game gets.

draw.py writes the snapshots to art/props/item-icons/compass/, scripts/export_item_icons.py ships them.
"""
import io
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
SNAPSHOT = ROOT / 'art/props/item-icons/compass'
FRAMES = 32
CHOSEN = 'face'

BUN = ['#7c5636', '#c39a6b', '#e2c596', '#f4e1bb', '#fff6df']       # steamed dough: outline, shade, middle, light, shine
PASTE = ['#2a1712', '#3b221a', '#4c2d22', '#5f3a2b']                # the bean paste one sees in the hole
HAIR = ['#17131a', '#2a242e', '#3f3744', '#5b5162']
RED = ['#7d1512', '#c3211b', '#ee3a2c', '#ff8566']                  # the needle and the ribbon
EYE, BLUSH, MOUTH, TAIL = '#2a1a18', '#ee9a8c', '#9c4a3a', '#d9cbb2'


def ellipse(cx, cy, rx, ry): return {(x, y) for x in range(16) for y in range(16) if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1}


def edge(area): return {(x, y) for x, y in area if any((x + i, y + j) not in area for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1)))}


def bun(put, area, light):
    """The dough: outline round it, light from the top left."""
    for x, y in area:
        k = (x - light[0]) * .55 + (y - light[1]) * .8
        put(x, y, BUN[4] if k < 1.6 else BUN[3] if k < 7.4 else BUN[2] if k < 11 else BUN[1])
    for p in edge(area): put(*p, BUN[0])


def hole(put, area, colours):
    """The dial, sunk into the top: dark under its upper lip, lighter toward the lower one."""
    low, high = min(y for _, y in area), max(y for _, y in area)
    for x, y in area: put(x, y, colours[1] if y <= low + 1 else colours[3] if y >= high else colours[2])
    for x, y in edge(area): put(x, y, colours[0] if y < (low + high) / 2 + 1 else colours[1])


def line(a, b):
    n = max(abs(b[0] - a[0]), abs(b[1] - a[1]), 1)
    return [(math.floor(a[0] + (b[0] - a[0]) * i / n + .5), math.floor(a[1] + (b[1] - a[1]) * i / n + .5)) for i in range(n + 1)]


def needle(put, middle, reach, frame, tail=TAIL, back=.5):
    """The red half shows the way, a short pale half behind it."""
    turn = (frame - 16) / FRAMES * math.tau
    way = math.sin(turn) * reach[0], -math.cos(turn) * reach[1]
    end = lambda s: (math.floor(middle[0] + way[0] * s + .5), math.floor(middle[1] + way[1] * s + .5))
    for p in line(middle, end(-back)): put(*p, tail)
    points = line(middle, end(1))
    for i, p in enumerate(points): put(*p, RED[3] if i == len(points) - 1 else RED[2])
    put(*middle, RED[1])


def face(put, y):
    for x in (4, 10): put(x, y, EYE); put(x, y + 1, EYE)
    for x in (2, 12): put(x, y + 1, BLUSH)
    put(7, y + 1, MOUTH)


def draw(style, frame):
    image = Image.new('RGBA', (16, 16))
    def put(x, y, colour): image.putpixel((x, y), tuple(int(colour[i:i + 2], 16) for i in (1, 3, 5)) + (255,))
    if style == 'face':            # a bun with a face, the dial in the top of its head
        bun(put, ellipse(7, 5.6, 7.4, 5.2) | {p for p in ellipse(7, 8.6, 7.4, 6.6) if p[1] < 15}, (2, 2))
        hole(put, ellipse(7, 5, 5.5, 3.4), PASTE)
        face(put, 11)
        needle(put, (7, 5), (4.4, 2.5), frame)
    elif style == 'reimu':         # hair round the dial, fringe over the face, the ribbon behind
        area = ellipse(7, 6.6, 7.4, 5.2) | {p for p in ellipse(7, 9.4, 7.4, 6.4) if p[1] < 16}
        bun(put, area, (3, 4))
        for x, y in area:
            if y < 10 or y == 10 and x % 3 != 1 or y == 11 and x in (0, 1, 13, 14): put(x, y, HAIR[2] if x + y < 9 else HAIR[1])
        for p in edge(area):
            if p[1] < 11: put(*p, HAIR[0])
        for x, y in ((3, 0), (4, 0), (10, 0), (11, 0), (3, 1), (4, 1), (5, 1), (6, 1), (7, 1), (8, 1), (9, 1), (10, 1), (11, 1), (4, 2), (10, 2)):
            put(x, y, RED[0] if y == 2 or x in (3, 11) else RED[2] if x in (4, 5) else RED[1])
        hole(put, ellipse(7, 6, 5.5, 3.4), [BUN[0], BUN[2], BUN[3], BUN[4]])
        face(put, 12)
        needle(put, (7, 6), (4.4, 2.5), frame, tail=HAIR[3])
    elif style == 'flat':          # the bun seen straight on: a round dial, the longest needle
        bun(put, ellipse(7, 8, 7.4, 7.4), (2, 3))
        for x in (1, 13): put(x, 10, BLUSH); put(x, 11, BLUSH)
        for x, y in ((4, 0), (5, 0), (9, 0), (10, 0), (4, 1), (5, 1), (6, 1), (7, 1), (8, 1), (9, 1), (10, 1), (5, 2), (9, 2)):
            put(x, y, RED[0] if x in (4, 10) or y == 2 else RED[2] if x in (5, 6) else RED[1])
        hole(put, ellipse(7, 8, 5.4, 5.4), PASTE)
        needle(put, (7, 8), (4.3, 4.3), frame)
    return image


STYLES = ('face', 'reimu', 'flat')


def snapshots(style=CHOSEN):
    result = {}
    for frame in range(FRAMES):
        data = io.BytesIO(); draw(style, frame).save(data, 'PNG'); result[SNAPSHOT / f'yukkuri_compass_{frame:02d}.png'] = data.getvalue()
    return result

