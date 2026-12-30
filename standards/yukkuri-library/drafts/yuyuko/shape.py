"""Two adult Yuyuko silhouettes on the seated rounded body. -Z faces the viewer."""
import math

import kit
from patchouli import even_ring, outline

PALETTE = ('963e63', 'bf6386', 'df86a0', 'f5a5b7', 'ffbfc9', 'ffdae0', 'fff2eb')
TONE = 3
FRINGE_TONES = (3, 4, 3, 4, 3, 4, 3)
FACE_INK = ('8c365e', 'da6183', 'ffa4ab', 'b55275', '7e3453')
FACES = ('neutral', 'open_drool', 'chewing_closed', 'satisfied')
CAP_PIVOT = [0, 10.04, .28]
LOCK_PIVOTS = {}


def fringe(h, waves):
    if not waves:
        kit.stepped_fringe(h, [
            (5.86, -6.18, -5.14, -6.54, -4.66, -5.24),
            (7.04, -4.30, -3.12, -4.73, -2.80, -5.33),
            (6.82, -2.48, -1.46, -2.86, -.89, -5.41),
            (6.16, -.42, .69, -.96, .97, -5.53),
            (6.95, 1.43, 2.44, .91, 2.87, -5.38),
            (7.15, 3.24, 4.27, 2.81, 4.76, -5.30),
            (5.97, 5.23, 6.26, 4.67, 6.55, -5.22)])
        return
    # A light parting to one side. A single central wave dips between the brows.
    for i, (x, drift, b) in enumerate(((-5.61, -.40, 5.61), (-3.74, -.55, 7.00), (-1.87, -.39, 6.83),
                                       (0, -.62, 5.67), (1.87, -.31, 6.90), (3.74, .43, 7.09), (5.61, .42, 5.86))):
        z = -4.73 - (.15 if i%2 else 0) - (.17 if i == 3 else 0)
        h.lock(f'bang_wave_{i}', [
            (b, x+drift, z-.07, .42, .43), (b+.36, x+drift*.84, z-.12, .51, .49),
            (b+.42, x+drift*.69, z-.08, .78, .58), (b+.84, x+drift*.46, z-.06, .89, .65),
            (b+.90, x+drift*.28, z, 1.01, .68), (8.36, x-drift*.52, z+.08, 1.07, .69),
            (9.07, x*.91+.24, z+.50, 1.09, .73), (9.68, x*.78+.44, z+1.15, 1.12, .80)],
            corner=(.72, .66))


def waves_cut(h):
    """Stagger the high and low bends, leaving just a short flick at the cut."""
    # Each guide gives height, displacement away from the head and sideways
    # drift. Local neighbours travel together but crest at different heights.
    sides = [
        (-3.61, 6.44, 1.18, 1.98, 1.34, [
            (3.43, .14, -.40), (4.08, -.26, -.46), (4.56, -.32, -.39), (5.04, -.12, -.17),
            (5.64, .46, .24), (6.20, .79, .41), (6.73, .83, .42), (7.28, .58, .23), (7.94, -.13, -.18)]),
        (-1.73, 6.47, 1.33, 2.63, .59, [
            (4.12, -.07, -.52), (4.74, .14, -.23), (5.47, .67, .33),
            (6.12, .58, .59), (7.14, -.02, .35), (7.91, -.24, -.09)]),
        (.31, 6.59, 1.43, 2.04, 1.16, [
            (3.52, .14, -.37), (4.33, -.23, -.50), (5.09, .12, -.18),
            (6.42, .82, .69), (7.06, .62, .67), (7.69, .03, .39)]),
        (2.54, 6.31, 1.44, 2.44, .50, [
            (3.89, -.11, -.33), (4.59, .24, -.21), (5.39, .79, .29),
            (6.12, .86, .70), (7.11, .15, .58), (7.94, -.29, .06)]),
        (4.39, 5.86, 1.32, 1.90, 1.01, [
            (3.40, .25, -.19), (4.13, -.16, -.34), (4.81, -.08, -.19),
            (5.77, .60, .46), (6.53, .61, .57), (7.50, -.04, .22)])]
    for side, s in (('left', -1), ('right', 1)):
        for i, (z, x, depth, low, flick, guide) in enumerate(sides):
            # Break the mirror at the sideburns while preserving the cheek line.
            shift = (.26, -.15, .17, -.23, .13)[i] * s
            low += shift*.56
            rows = [(low, flick, .04, .36, .46), (low+.33, flick-.20, -.05, .49, .60),
                    (low+.39, flick-.39, -.10, .75, .78), (low+.82, flick*.48, -.17, .86, .90),
                    (low+.89, flick*.40, -.22, 1.01, .97)]
            rows.extend((y+shift, dr, dz, 1.06, 1.02) for y, dr, dz in guide)
            rows.extend([(8.78, -.77, -.10*z, 1.05, .97), (9.58, -1.64, -.22*z, .94, .86)])
            h.lock(f'hair_{side}_{i}', [
                (y, s*(x+dr), z+dz, w, depth*d) for y, dr, dz, w, d in rows], corner=(.67, .66))

    # Fan away from the part, with an early, shallow wave at the centre.
    # The broad inner sections stay overlapped as the two flows separate.
    for i, (low, flick, trough, crest, swing, swell) in enumerate((
            (2.40, .72, 4.11, 6.21, -.52, .33), (1.89, 1.20, 4.64, 7.02, -.90, .52),
            (2.34, .61, 4.77, 6.55, -.56, .19), (1.72, 1.02, 3.68, 5.55, .15, .61),
            (2.16, .83, 4.16, 6.32, .74, .34), (2.03, 1.26, 4.81, 7.14, .82, .56),
            (2.47, .56, 4.38, 6.50, .53, .31))):
        x = (i-3)*1.86
        z = 5.78-.113*(i-3)**2
        tip = x*1.09+.39*swing
        rows = [(low, tip, z+flick, .42, .38), (low+.33, tip-.19*swing, z+flick-.14, .56, .47),
                (low+.40, tip-.32*swing, z+flick-.24, .82, .70),
                (low+.86, x-.14*swing, z+flick*.42, 1.01, .89),
                (low+.93, x-.22*swing, z+flick*.35, 1.14, 1.02),
                (trough-.42, x-swing*.76, z-.04, 1.25, 1.08),
                (trough, x-swing, z-.16, 1.27, 1.09)]
        for t in (.22, .5, .78, 1):
            phase = -.5*math.cos(math.pi*t)+.5
            rows.append((trough+t*(crest-trough), x+swing*(1.87*phase-1),
                         z-.16+(swell+.16)*phase, 1.34, 1.13))
        rows.extend([(crest+.39, x+swing*.78, z+swell-.08, 1.33, 1.12),
                     (7.97, x*.96, z-.20, 1.17, 1.11),
                     (8.79, x*.91, z-.71, 1.09, 1.03), (9.61, x*.76, z-1.93, 1, .99)])
        h.lock(f'hair_back_wave_{i}', rows, corner=(.75, .73))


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
    waves = h.form == 'yuyuko_waves'
    fringe(h, waves)
    h.lock('hair_crown', [(7.52, 0, .06, 6.55, 4.49), (8.50, 0, .04, 6.38, 4.80),
                          (9.33, 0, .12, 5.99, 4.64), (9.97, 0, .31, 5.06, 4.28),
                          (10.41, 0, .44, 3.42, 3.03), (10.59, 0, .48, 1.75, 1.83)],
           corner=(.75, .72))
    dome = [p for face in h.parts.pop('hair_crown') for p in face]
    h.cover('hair_crown', dome, h.swatch(kit.swatch((244, 164, 181), 'strand')))
    if waves:
        waves_cut(h)
    else:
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
    # The kerchief turns back onto the crown. A single inclined plane would
    # hang free of the forehead above the band, especially on the fuller cap.
    if waves:
        width = 3.40
        profile = [(9.99, 7.04), (10.24, 6.88), (10.68, 6.61), (11.66, 6.53),
                   (12.46, 6.38), (13.32, 5.61), (14.11, 4.26), (14.63, 2.61)]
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
        # Seat the back seam in the recessed band and the tip in the crown.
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
