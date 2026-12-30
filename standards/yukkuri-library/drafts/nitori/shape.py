"""Nitori's short cut and removable river cap, in the rounded body's seated frame."""
import kit

PALETTE = ('204871', '286098', '377fc0', '539fe0', '70bbf1', '95dcff', 'ceffff')
TONE = 3
FRINGE_TONES = (3, 3, 4, 3, 4, 3, 3)


def hair(h):
    kit.pointed_fringe(h, 'bang_', (-5.74, -3.99, -1.70, .26, 1.51, 3.95, 5.69),
                       (5.82, 7.17, 6.85, 5.55, 6.72, 7.13, 5.95), (.40, .81), .37, .067)
    # A complete dome under the cap, with no recess for the visor.
    h.lock('hair_crown', [(7.74, 0, .08, 6.48, 4.55), (8.51, 0, .18, 6.35, 4.69),
                          (9.32, 0, .26, 6.06, 4.65), (9.84, 0, .32, 5.24, 4.17),
                          (10.27, 0, .35, 4.02, 3.27), (10.54, 0, .36, 2.32, 2.02)],
           corner=(.74, .71))
    dome = [p for tri in h.parts.pop('hair_crown') for p in tri]
    h.cover('hair_crown', dome, h.swatch(kit.swatch((80, 157, 220), 'strand')))
    # The nape tucks back into the round body at the ends. Keep a short,
    # uneven hem above the rump instead of a square curtain at the back.
    for i, bottom in enumerate((3.52, 3.04, 2.83, 2.51, 2.97, 3.12, 3.50)):
        x = (i-3)*1.88
        z = 6.64 - .106*(i-3)**2 + .10*(i%2)
        h.lock(f'hair_nape_{i}', [
            (bottom, x*.99, z-.91, .39, .47), (bottom+.37, x, z-.83, .41, .49),
            (bottom+.43, x, z-.87, .74, .64), (bottom+.90, x, z-.85, .80, .73),
            (bottom+.96, x, z-.91, 1.02, .90), (5.72, x, z-.83, 1.05, .95),
            (7.30, x*.99, z-1, 1.08, 1.02), (8.51, x*.96, z-1.58, 1.06, 1.04),
            (9.32, x*.79, z-2.83, 1.01, .95)])
    for sign, side in ((-1, 'left'), (1, 'right')):
        def lock(name, rows):
            h.lock('hair_'+name+'_'+side, [(y, sign*x, z, w, d) for y, x, z, w, d in rows])
        for i, (z, y, w) in enumerate(((-1.50, 3.82, 6.33), (.69, 3.36, 6.48),
                                        (2.80, 3.59, 6.25), (4.36, 3.19, 5.92))):
            lock(f'side_{i}', [
                (y, w-.12, z+.22, .46, .50), (y+.50, w, z+.18, .54, .63),
                (y+.56, w, z+.11, .81, .99), (5.92, w, z, 1.01, 1.22),
                (7.35, w-.22, z, 1.05, 1.26), (8.56, w-.67, z*.94, 1.01, 1.18),
                (9.39, w-1.69, z*.74, .89, .88)])
        lock('temple', [
            (3.04, 6.43, -3.51, .36, .44), (3.55, 6.49, -3.52, .41, .54),
            (3.61, 6.51, -3.42, .62, .80), (4.66, 6.58, -3.40, .74, .89),
            (6.47, 6.45, -3.41, .85, .94), (7.94, 6.12, -3.26, .94, .99),
            (9.18, 5.47, -3.02, .93, .93)])
        bunch(h, sign, side)
    # Tuck the top corners of the fringe and nape into the dome. Hair is
    # continuous at the temples, even with the cap lifted off.
    for name, faces in h.parts.items():
        if name.startswith(('hair_bunch_', 'hair_tie_', 'hair_crown')):
            continue
        for tri in faces:
            for i, (x, y, z, u, v) in enumerate(tri):
                side = max(0, (abs(x)-3.2)/3.1)
                top = max(0, (y-7.55)/1.91)
                fold = side*top*max(0, (abs(z)-1.8)/3.1)
                tri[i] = (x*(1-.135*fold), y-.38*fold, z*(1-.13*fold), u, v)


def bunch(h, sign, side):
    # Short tied bunches, with a light outward flick at the tips. Not braids.
    def tuft(part, rows):
        h.lock('hair_bunch_'+side+'_'+part, [(y, sign*x, z, w, d) for y, x, z, w, d in rows],
               corner=(.70, .68))
    tuft('root', [(6.77, 6.86, .71, .77, .85), (7.79, 7.26, .71, .96, 1.04),
                  (8.36, 7.16, .73, .88, .90), (8.79, 6.63, .73, .80, .64)])
    tuft('outer', [(3.28, 9.72, .64, .35, .42), (3.77, 9.60, .62, .43, .55),
                   (3.84, 9.40, .68, .81, .92), (4.39, 9.27, .67, .90, 1.03),
                   (4.46, 9.16, .65, 1.09, 1.24), (6.13, 9.02, .66, 1.10, 1.22),
                   (7.09, 8.77, .68, 1.06, 1.14), (7.90, 8.34, .71, .93, .97),
                   (8.35, 8.06, .72, .68, .70)])
    for part, depth, y in (('front', -.45, 4.12), ('back', 1.88, 3.59)):
        tuft(part, [(y, 8.65, depth, .38, .37), (y+.40, 8.72, depth, .40, .42),
                    (y+.46, 8.69, depth, .67, .64), (5.74, 8.61, depth, .87, .81),
                    (6.96, 8.50, depth*.85+.12, .91, .80), (7.85, 8.09, depth*.58+.29, .77, .56)])
    # Turn the ring's axis onto the outward run of the bunch.
    rings = [[(sign*x, 7.84+a*r, .71+b*r) for a, b in OCTAGON]
             for x, r in ((6.80, 1.03), (7.02, 1.18), (7.56, 1.21), (7.74, 1.08))]
    shell(h, 'hair_tie_'+side, rings, ('b26b21', 'f3b842', 'ffe38a'))


OCTAGON = ((-.49, -1), (.49, -1), (1, -.49), (1, .49), (.49, 1), (-.49, 1), (-1, .49), (-1, -.49))


def shell(h, name, rings, colours):
    def paint(j, i):
        return tuple(c+.5 for c in h.cell(colours[j]))
    h.parts[name] = h.loft(rings, paint)


# Broad central front panel, cut corners at the temples, slightly fuller at the rear.
OUTLINE = ((-.44, -1), (.44, -1), (.78, -.89), (.96, -.61), (1, -.26),
           (1, .30), (.92, .66), (.67, .92), (.34, 1), (-.34, 1), (-.67, .92),
           (-.92, .66), (-1, .30), (-1, -.26), (-.96, -.61), (-.78, -.89))


def cap(h):
    # From the inner roof down to the open lower lip, then back over the outer crown.
    # Fall over the temples, leaving room above the fringe for the peak.
    profile = (
        (11.57, 3.71, 3.20, .14), (10.90, 5.38, 4.42, .40), (9.48, 6.07, 4.99, .75),
        (9.40, 6.36, 5.17, .74), (9.61, 6.49, 5.29, .72), (9.87, 6.53, 5.35, .68),
        (10.16, 6.74, 5.51, .64), (11.31, 6.55, 5.35, .51), (11.92, 5.86, 4.83, .34),
        (12.37, 4.40, 3.64, .17), (12.56, 2.49, 2.02, .08))
    rings = [[(a*w, y-fall*(a*a+.31*b), b*d+.17) for a, b in OUTLINE] for y, w, d, fall in profile]
    shell(h, 'hat_crown', rings, ('165343', '184e39', '123f34', '206341', '2c8753',
                                  '309758', '36a65f', '47b86f', '5ac67c', '6bcf86'))
    # One ripple rising out of a pond: a small three-colour pixel mark in the
    # centre panel's own UVs. No decal geometry, coincident faces or floating badge.
    symbol = ('.....oo....', '....oyyo...', '...oyywyo..', '...oyyyyo..',
              'ooo.oyyo...', '.yyoooooyyo', '..oyyyyyo..', '....ooo....')
    def panel(x, y):
        base = (54, 166, 95)
        adjust = -9 if x in (0, 31) else -5 if y >= 14 else 4 if y <= 2 else 0
        if 5 <= x < 27 and 0 <= y < 16:
            p = symbol[y//2][(x-5)//2]
            if p != '.':
                return {'o': (22, 108, 72), 'y': (255, 221, 98), 'w': (255, 250, 190)}[p]
        return [c+adjust for c in base]
    u, v = h.area(2, 1, panel)
    for layer, low, high in ((5, 15.5, 13.5), (6, 13.5, 4.5), (7, 4.5, .5)):
        # Fixed image orientation in front view (+X appears on screen left).
        for t in range(2):
            index = 2*layer*len(OUTLINE)+t
            tri = h.parts['hat_crown'][index]
            h.parts['hat_crown'][index] = [
                (x, y, z, (u+(31.5 if x < 0 else .5))/256,
                 (192+v+(low if y < rings[layer+1][0][1] else high))/256) for x, y, z, *_ in tri]
    # A wide, curved bill with a pale green edge. Its back edge enters the cap band.
    # Cross-sections from left to right preserve the sag of the two corners.
    sections = []
    cuts = [(0, -7.68, -4.53, 1), (2.12, -7.64, -4.24, 1), (3.64, -7.29, -3.86, 1),
            (4.76, -6.68, -3.64, .95), (5.38, -5.70, -3.40, .80), (5.54, -4.74, -3.43, .56)]
    for x, front, back, scale in [(-x, *rest) for x, *rest in cuts[:0:-1]]+cuts:
        def height(z):
            return 9.91-.78*(x/5.54)**2+.135*(z+5.11)
        sections.append([(x, height(z)+offset*scale, z) for z, offset in (
            (front+.11, -.22), (front, -.09), (front, .05), (front+.13, .16),
            (back-.10, .20), (back, .06), (back, -.12), (back-.16, -.22))])
    colours = ('17583c', '84d77a', '5ac468', '349c54', '2b8346', '226340', '155639', '174d36')
    h.parts['brim_peak'] = h.loft(sections, lambda j, i: tuple(c+.5 for c in h.cell(colours[i])))
