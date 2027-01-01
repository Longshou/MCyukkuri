"""Two adult Yuyuko silhouettes on the seated rounded body. -Z faces the viewer."""
import math

from adult_study import shade_eyes
import face_palette
import curls
import kit
from patchouli import even_ring, outline

PALETTE = ('963e63', 'bf6386', 'df86a0', 'f5a5b7', 'ffbfc9', 'ffdae0', 'fff2eb')
TONE = 3
FRINGE_TONES = (3, 4, 3, 4, 3, 4, 3)
FACE_INK = ('8c365e', 'da6183', 'ffa4ab', 'b55275', '7e3453')
FACES = ('neutral', 'open_drool', 'chewing_closed', 'satisfied')
CAP_PIVOT = [0, 10.04, .28]
LOCK_PIVOTS = {}


# From the outer corner inward: thin plum lashes and a soft pink upper lid.
EYE_COLOURS = dict(p='ffc5c0', r='eb8d9d', l='662c48', m='b6496b', g=FACE_INK[2])
OPEN = (
    '...............',
    '...............',
    '...ppr.........',
    '..prl..........',
    '.prl...........',
    '.rll...........',
    '...l...........',
    '...............',
    '....mm...mm....',
    '......mmm......',
    '......gg.......',
    '...............')
CLOSED = (
    '...............',
    '...............',
    '...............',
    '...............',
    '.....pppp......',
    '...prrlll......',
    '..rrll...ll....',
    '.lll.......l...',
    '...............',
    '...............',
    '...............',
    '...............')


def finish_atlas(face, image):
    shade_eyes(image, CLOSED if face == 'satisfied' else OPEN, EYE_COLOURS)
    # Use the shared pink cheek tint without enlarging the blush footprint.
    for x0, y0 in ((88, 11), (58, 12)):
        for y in range(y0, y0+6):
            for x in range(x0, x0+10):
                if image.getpixel((x, y)) == face_palette.BLUSH_NORMAL:
                    image.putpixel((x, y), face_palette.BLUSH_HAPPY)


def bob_fringe(h):
    kit.stepped_fringe(h, [
        (5.86, -6.18, -5.14, -6.54, -4.66, -5.24),
        (7.04, -4.30, -3.12, -4.73, -2.80, -5.33),
        (6.82, -2.48, -1.46, -2.86, -.89, -5.41),
        (6.16, -.42, .69, -.96, .97, -5.53),
        (6.95, 1.43, 2.44, .91, 2.87, -5.38),
        (7.15, 3.24, 4.27, 2.81, 4.76, -5.30),
        (5.97, 5.23, 6.26, 4.67, 6.55, -5.22)])


def bob_cut(h):
    for side, s in (('left', -1), ('right', 1)):
        for i, (z, radius, depth) in enumerate(((-3.62, 6.47, 1.08), (-1.72, 6.51, 1.17),
                                                (.35, 6.61, 1.26), (2.59, 6.37, 1.33), (4.39, 5.74, 1.13))):
            low = (2.45, 2.71, 2.87, 2.76, 2.60)[i]
            rows = [(low, -.62, .39, .50), (low+.42, -.53, .52, .63),
                    (low+.47, -.41, .82, .85), (low+.98, -.18, .94, .91),
                    (low+1.04, -.14, 1.05, .99), (4.67, 0, 1.09, 1),
                    (6.45, .02, 1.04, 1), (7.75, -.14, 1.11, .99),
                    (8.76, -.79, 1.03, .95), (9.58, -1.67, .92, .86)]
            h.lock(f'hair_{side}_{i}', [
                (y, s*(radius+offset), z*(1-.225*max(0, (y-7.62)/1.96)), w, d*depth)
                for y, offset, w, d in rows], corner=(.70, .71))
    kit.falling_back(h, (2.91, 2.63, 2.47, 2.30, 2.51, 2.61, 2.97), -.08,
                     (.59, .85, .93), lambda i: [f'hair_back_{i}'])
    for name, faces in h.parts.items():
        if name.startswith('hair_back_'):
            for tri in faces:
                for i, (x, y, z, u, v) in enumerate(tri):
                    amount = max(0, (y-8.34)/.81)
                    tri[i] = (x*(1-.06*amount), y+.47*amount, z*(1-.14*amount), u, v)


def hair(h):
    if h.form == 'yuyuko_waves':
        curls.hair(h)
        return
    bob_fringe(h)
    h.lock('hair_crown', [(7.52, 0, .06, 6.55, 4.49), (8.50, 0, .04, 6.38, 4.80),
                          (9.33, 0, .12, 5.99, 4.64), (9.97, 0, .31, 5.06, 4.28),
                          (10.41, 0, .44, 3.42, 3.03), (10.59, 0, .48, 1.75, 1.83)],
           corner=(.75, .72))
    dome = [p for face in h.parts.pop('hair_crown') for p in face]
    h.cover('hair_crown', dome, h.swatch(kit.swatch((244, 164, 181), 'strand')))
    bob_cut(h)


def colour(h, rgb):
    return tuple(v+.5 for v in h.cell(rgb))


def cap(h):
    waves = h.form == 'yuyuko_waves'
    # One hollow mob cap. Follow its underside out to the frill edge, return
    # over the wavy cloth, then cinch the band before inflating the crown.
    # Each row gives height, radii, fold relief, fall at a ridge, shade and light.
    if waves:
        rim = [(10.38, 6.22, 5.31, .00, 0, '857ea9', 'a89ec0'),
               (10.02, 7.59, 6.24, .12, .17, 'b1a6bf', 'dacbd3'),
               (9.40, 8.65, 7.09, .30, .35, 'cdc2d6', 'f5e6e6'),
               (9.43, 8.85, 7.24, .31, .35, 'e2d7df', 'fff5ea'),
               (9.70, 8.84, 7.24, .32, .34, 'c5bed8', 'e8e3ef'),
               (9.82, 8.62, 7.06, .29, .30, 'd5d0e6', 'fff7f1'),
               (10.54, 7.71, 6.43, .18, .10, 'bbc2e1', 'e9eaff'),
               (10.76, 7.05, 5.87, .07, .06, '455e9d', '536fb5')]
        top = [(10.85, 7.16, 5.97, .05, .04, '5478bd', '688dcd'),
               (11.29, 7.10, 5.94, .04, .03, '3e5591', '4e69a8'),
               (11.41, 7.23, 6.02, .06, .03, '628bc6', '7aabdf'),
               (11.79, 8.01, 6.45, .19, .14, '76a7dd', '91c7f1'),
               (12.62, 8.13, 6.47, .24, .16, '88bbe9', 'a7dafa'),
               (13.46, 7.52, 5.96, .22, .14, '95c5eb', 'b0ddfc'),
               (14.20, 5.82, 4.79, .18, .09, 'a1ceef', 'b9e3ff'),
               (14.63, 3.49, 2.82, .09, .02, 'b4ddf4', 'c1e7fb'),
               (14.74, 1.68, 1.38, 0, 0, 'b4ddf4', 'c1e7fb')]
    else:
        rim = [(10.19, 6.13, 5.19, .00, 0, '7079a5', '8895bb'),
               (9.85, 6.96, 5.86, .09, .08, 'aeb8d3', 'c9d5e4'),
               (9.45, 7.68, 6.26, .14, .17, 'ccd4ea', 'eaeffe'),
               (9.50, 7.81, 6.38, .15, .18, 'e1e6f2', 'fff8f0'),
               (9.71, 7.80, 6.35, .15, .17, 'c6d2ef', 'f4f5fe'),
               (10.19, 7.10, 5.83, .07, .03, '354c85', '435f9e')]
        top = [(10.32, 7.19, 5.93, .025, 0, '4e6da6', '5d7fb6'),
               (10.69, 7.13, 5.84, .015, 0, '789cd6', '91b9eb'),
               (10.86, 7.17, 5.88, .025, 0, '5484be', '6597cd'),
               (11.63, 7.24, 5.98, .065, .03, '6397d0', '75aae0'),
               (12.35, 6.69, 5.50, .07, .04, '74a8db', '82b4e2'),
               (12.93, 5.20, 4.27, .06, .02, '8ab9e4', '99c8ed'),
               (13.18, 3.48, 2.87, .02, 0, '98c4ea', 'a6d1f2'),
               (13.28, 1.80, 1.48, .00, 0, 'a6d1f2', 'a6d1f2')]
    profile = [(11.72, 3.57, 2.91, 0, 0, '6f80a5', '829bb8'), *rim, *top]
    n = 80 if waves else 96
    angles = even_ring(n, 8, 6.6, .8)
    rings = []
    for j, (y, rx, rz, fold, drop, *_) in enumerate(profile):
        line = []
        for i, (x, z) in enumerate(outline(angles, rx, rz, .80)):
            k = (1, .55, -1, .55)[i%4] if j <= len(rim) else math.cos(8*angles[i])
            shift = max(0, y-11.6) * (.31 if waves else .09)
            line.append((x*(1+fold*k/rx)-.26*shift, y-k*drop-.29*(x/8)**2,
                         .19+z*(1+fold*k/rz)+shift))
        rings.append(line)
    def paint(j, i):
        in_fold = i%4 in (1, 2) if j <= len(rim) else math.cos(8*angles[i]) < -.25
        return colour(h, profile[j][-2 if in_fold else -1])
    h.parts['hat_bonnet'] = h.loft(rings, paint)
    kerchief(h, waves)


def kerchief(h, waves):
    # Folded white triangle. Keep a solid edge in side view, with the red
    # spiral painted directly onto the front. +X is left in the front view.
    if waves:
        # Just the folded foot catches the brim. Keep daylight between the
        # standing cloth and the widest part of the bonnet, even in profile.
        width = 3.68
        profile = [(9.84, 7.06), (10.06, 7.14), (10.39, 7.18), (11.88, 7.26),
                   (13.51, 7.25), (15.04, 7.14), (16.14, 7.02)]
    else:
        width = 3.05
        profile = [(9.76, 6.30), (9.99, 6.16), (10.28, 5.98), (11.60, 5.99),
                   (12.31, 5.49), (12.91, 4.18), (13.42, 2.62)]
    foot, height = profile[0][0], profile[-1][0]-profile[0][0]
    contour = ((-.95, -.09), (.95, -.09), (1, .01), (1, .22),
               (.93, .33), (-.93, .33), (-1, .22), (-1, .01))
    rings = []
    for j, (y, depth) in enumerate(profile):
        w = width*(.93 if j == 0 else 1-.95*(y-profile[1][0])/(profile[-1][0]-profile[1][0]))
        if waves:
            seat = (.50, .41)[j] if j < 2 else 0
        else:
            seat = .34 if 10.35 < y < 11.75 else .04
        rings.append([(w*x, y-max(0, z)*(.52 if y > 12 else .10), -depth+z+(seat if z > .30 else 0)) for x, z in contour])
    shades = ('fffbf3', 'eee6eb', 'c7bece', '9796b5', 'ddd4e0', '9796b5', 'c7bece', 'eee6eb')
    faces = h.loft(rings, lambda j, i: colour(h, shades[i]))
    spiral = ('.....rrr.....',
              '...rrrrrrr...',
              '..rr.....rr..',
              '.rr...rr..rr.',
              '.rr..rrrr.rr.',
              '.rr..r....rr.',
              '.rr..rrrrrr..',
              '..rr..rrrr...',
              '...rr.......r',
              '....rrrrrrrrr',
              '......rrrrr..')
    def cloth(x, y):
        if 10 <= x < 23 and 10 <= y < 21 and spiral[y-10][x-10] == 'r':
            return (216, 44, 72)
        return (238, 231, 236) if y >= 23 else (255, 251, 243)
    u, v = h.area(2, 2, cloth)
    for j in range(len(rings)-1):
        start = j*len(contour)*2
        for k in (start, start+1):
            faces[k] = [(x, y, z, (u+16.5-15*x/width)/256,
                         (192+v+24.5-24*(y-foot)/height)/256) for x, y, z, *_ in faces[k]]
    h.parts['hat_kerchief'] = faces
