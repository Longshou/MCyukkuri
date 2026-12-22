"""What a wild yukkuri holds between its lips after biting a plant: a few blades of grass, a leafy sprig, a few stalks of wheat.

Units are 1/16 block. The origin is the middle of the lips (client/HeldItemPresentation.mouth), -Z points away from the face and X runs
along the lips. Everything passes through the origin and leaves the mouth on one side, away from
Marisa's braid (-X; the authors below write that side as +X): a spray to both sides reads as a moustache. The bitten ends stick out
a little on the other side. Colours are flat swatches of the wild_kit ramps, one step per piece, so the
blades read as blades from the front, the side and above; leaves are the wild_kit leaf sprites.
"""
import math
from PIL import Image
from kit import Prop, add, cross, mul, sub, unit
from wild_kit import BARK, GRASS, GREEN, STRAW, hexrgb, leaf_sprite

RAMPS = {'grass': GRASS, 'straw': STRAW, 'bark': BARK, 'green': GREEN}
SWATCH, SIZE = 4, 32
LEAVES = {'broad': (0, 16), 'slim': (16, 16)}


class Mouthful(Prop):
    def __init__(self, name):
        super().__init__(name, noise=False)
        self.W = self.H = SIZE
        self.img = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
        for row, ramp in enumerate(RAMPS.values()):
            for step, value in enumerate(ramp):
                self.img.paste(hexrgb(value) + (255,), (step * SWATCH, row * SWATCH, (step + 1) * SWATCH, (row + 1) * SWATCH))
        for key, at in LEAVES.items():
            self.img.paste(leaf_sprite(GREEN, broad=key == 'broad'), at)

    def swatch_uv(self, ramp, step):
        return ((step + .5) * SWATCH, (list(RAMPS).index(ramp) + .5) * SWATCH)

    def blade(self, part, points, widths, ramp, steps, thick=.45):
        """A bent blade: one flat-sided piece per span, `widths` at each point, `steps` the colour of each span. It is `thick` as deep as wide."""
        points = [[-x, y, z] for x, y, z in points]
        rings = []
        for i, p in enumerate(points):
            along = unit(sub(points[min(i + 1, len(points) - 1)], points[max(i - 1, 0)]))
            flat = unit(cross(along, [0, .35, 1]))       # the broad face looks up and out, so it shows from the front and from above
            deep = cross(along, flat)
            w = widths[i] / 2
            rings.append([add(p, add(mul(flat, a * w), mul(deep, b * w * thick))) for a, b in ((-1, -1), (1, -1), (1, 1), (-1, 1))])
        for a, b, step in zip(rings, rings[1:], steps):
            for k in range(4):
                self.quad(part, [a[k], b[k], b[(k + 1) % 4], a[(k + 1) % 4]], (ramp, step))
        self.quad(part, rings[0], (ramp, steps[0]))
        self.quad(part, rings[-1][::-1], (ramp, steps[-1]))

    def leaf(self, part, key, root, along, face, scale):
        """A leaf sprite standing on its stalk at `root`, its tip toward `along`, its upper side toward `face`; folded a little on the midrib."""
        root, along, face = ([-v[0], v[1], v[2]] for v in (root, unit(along), face))
        side = unit(cross(along, face))
        up = cross(side, along)
        thin = mul(up, -.08)       # the underside lies this far below the upper side
        ox, oy = LEAVES[key]
        foot, tip = (15, 2) if key == 'broad' else (13, 3)
        for x0, x1 in ((3 if key == 'broad' else 4, 7.5), (7.5, 12)):
            quad = [(x0, foot), (x1, foot), (x1, tip), (x0, tip)]
            pts = [add(root, add(mul(side, (px - 7.5) * scale), add(mul(along, (foot - py) * scale), mul(up, abs(px - 7.5) * scale * .3))))
                   for px, py in quad]
            uvs = [(ox + px, oy + py) for px, py in quad]
            self.quad(part, pts, None, uvs=uvs)
            self.quad(part, [add(q, thin) for q in reversed(pts)], None, uvs=uvs[::-1])


def mouth_grass():
    p = Mouthful('mouth_grass')
    part = p.part('blades')
    # (bitten end, where it crosses the lips, two bends, tip, width, lightest step)
    for cut, lips, a, b, tip, width, step in (
            ((-1.8, -.2, -.6), (0, .12, -.4), (2.2, .7, -.9), (4.1, .8, -1.5), (5.8, .1, -1.9), .60, 4),
            ((-1.4, .4, -.8), (0, .2, -.65), (1.8, 1.2, -1.5), (3.1, 1.75, -2.2), (4.4, 1.6, -2.9), .52, 3),
            ((-2.1, .1, -.95), (0, -.1, -.75), (2.2, -.2, -1.6), (3.9, -.8, -2.4), (5.1, -1.9, -2.9), .60, 4),
            ((-1.3, -.5, -.6), (0, -.2, -.45), (1.9, -.7, -.9), (3.4, -1.5, -1.3), (4.2, -2.5, -1.6), .54, 3),
            ((-1.0, -.3, -1.1), (0, .05, -.9), (1.3, .6, -2.0), (2.3, .7, -3.1), (3.1, .1, -4.1), .50, 4)):
        p.blade(part, [cut, lips, a, b, tip], [width * .7, width * .85, width, width * .75, width * .12], 'grass',
                [step - 1, step - 1, step, min(5, step + 1)])
    return p


def mouth_leaves():
    p = Mouthful('mouth_leaves')
    twig, leaves = p.part('twig'), p.part('leaves')
    line = [(-2.0, -.1, -.6), (0, 0, -.45), (2.4, .4, -1.1), (4.5, .5, -1.7)]
    p.blade(twig, line, [.75, .7, .6, .45], 'bark', [3, 2, 3], thick=1)
    for key, root, along, face, scale in (
            ('broad', (4.4, .6, -1.65), (1, -.05, -.3), (-.1, .55, -1), .30),
            ('broad', (2.9, .5, -1.2), (.9, .6, -.35), (-.3, .3, -1), .28),
            ('broad', (2.5, .5, -1.1), (.75, -.8, -.45), (.2, .5, -1), .30),
            ('slim', (1.7, .3, -.9), (.35, .25, -1), (0, 1, -.2), .36)):
        p.leaf(leaves, key, root, along, face, scale)
    return p


def mouth_wheat():
    p = Mouthful('mouth_wheat')
    stalks, ears = p.part('stalks'), p.part('ears')
    for cut, lips, a, neck, tip, step in (
            ((-2.3, -.15, -.7), (0, .1, -.5), (2.2, .8, -1.1), (3.9, 1.1, -1.6), (6.7, .9, -2.3), 4),
            ((-1.7, .4, -1.0), (0, .15, -.8), (1.8, 1.3, -1.9), (2.9, 2.0, -2.7), (4.8, 2.9, -4.0), 3),
            ((-1.9, -.45, -.8), (0, -.15, -.6), (2.1, -.5, -1.4), (3.6, -1.2, -2.0), (5.6, -2.8, -2.8), 4)):
        p.blade(stalks, [cut, lips, a, neck], [.42, .42, .4, .36], 'straw', [step - 1, step - 1, step], thick=1)
        line = sub(tip, neck)
        at = lambda q: add(neck, mul(line, q))
        # The ear: grains in steps, broad at the neck, two awns past the last grain.
        for k in range(4):
            w = (1.15, 1.25, 1.05, .8)[k]
            p.blade(ears, [at(k * .19), at(k * .19 + .15)], [w, w * .8], 'straw', [5 if k % 2 else 4], thick=.9)
        side = unit(cross(line, [0, 1, 0]))
        for sign in (-1, 1):
            p.blade(ears, [at(.68), add(at(1.0), mul(side, sign * .45))], [.24, .08], 'straw', [5], thick=1)
    return p


MOUTHFULS = {f.__name__: f for f in (mouth_grass, mouth_leaves, mouth_wheat)}
