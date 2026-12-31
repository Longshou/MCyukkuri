"""Nitori's short cut and removable river cap, in the rounded body's seated frame."""
from PIL import Image

import face_palette
import kit

PALETTE = ('204871', '286098', '377fc0', '539fe0', '70bbf1', '95dcff', 'ceffff')
TONE = 3
FRINGE_TONES = (3, 3, 4, 3, 4, 3, 3)
FACES = ('neutral', 'closed_smile', 'angry')
FACE_INK = ('1c599a', '31aed4', '65d3ed', '2f6799', '1d4067')
CAP_PIVOT = [0, 9.66, .17]
LOCK_PIVOTS = {'bunch_left': [-7.36, 7.84, .71], 'bunch_right': [7.36, 7.84, .71]}


# Keep the lip on the library's 14 x 12 grid. The upper teeth use both
# texels in each cell so their roots meet but their tips stay separate.
MOUTHS = {
    'neutral': (2, (5, 6, 5), (
        '..WWWWWWWWWW..',
        '..WMMMMMMMMW..',
        '..WMMMMMMMMW..',
        '...WMTTTTMW...',
        '....WWWWWW....')),
    'closed_smile': (1, (5, 5, 5, 5), (
        '.AA........AA.',
        '.AAAAAAAAAAAA.',
        '.AMMMMMMMMMMA.',
        '.AMMMMMMMMMMA.',
        '..AMMMMMMMMA..',
        '..AMTLLLLTMA..',
        '...ATTTTTTA...',
        '....AAAAAA....')),
    'angry': (2, (5, 6, 5), (
        '...WWWWWWWW...',
        '..WMMMMMMMMW..',
        '..WMMMMMMMMW..',
        '..WMMMMMMMMW..',
        '..WMMWWWWMMW..',
        '...WW....WW...')),
}


def finish_atlas(face, image):
    top, widths, rows = MOUTHS[face]
    tile = face_palette.draw_grid(rows).resize((28, len(rows)*2), Image.Resampling.NEAREST)
    y, row = next((i, line) for i, line in enumerate(rows) if 'M' in line)
    x = row.index('M')*2
    assert sum(widths) == row.count('M')*2
    for w in widths:
        for j, inset in enumerate((0, 1, 1, 2)):
            tile.paste(face_palette.MOUTH_TEETH, (x+inset, y*2+j, x+w-inset, y*2+j+1))
        x += w
    image.paste((0, 0, 0, 0), (0, 0, 28, 24))
    image.paste(tile, (0, top*2))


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
    tuft('outer', [(3.45, 10.06, .91, .31, .43), (3.88, 9.86, .86, .43, .57),
                   (3.95, 9.58, .78, .74, .85), (4.41, 9.39, .74, .84, .99),
                   (4.48, 9.23, .70, 1.04, 1.17), (6.13, 9.08, .66, 1.14, 1.22),
                   (7.09, 8.81, .68, 1.07, 1.14), (7.90, 8.35, .71, .88, .97),
                   (8.35, 8.06, .72, .68, .70)])
    for part, depth, y in (('front', -.45, 3.89), ('back', 1.88, 3.16)):
        tuft(part, [(y, 8.46, depth, .32, .35), (y+.40, 8.62, depth, .44, .42),
                    (y+.46, 8.69, depth, .67, .64), (5.74, 8.61, depth, .87, .81),
                    (6.96, 8.50, depth*.85+.12, .91, .80), (7.85, 8.09, depth*.58+.29, .77, .56)])
    # Turn the ring's axis onto the outward run of the bunch.
    rings = [[(sign*(x+.21*a), 7.84+a*r, .71+b*r) for a, b in OCTAGON]
             for x, r in ((6.82, 1.06), (6.99, 1.27), (7.21, 1.33), (7.65, 1.30), (7.87, 1.08))]
    shell(h, 'hair_tie_'+side, rings, ('b26b21', 'ffd25f', 'faba3b', 'd58b24'))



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
    # Soft shifts in the fabric mark the crown panels. Draw the joining lines
    # on the existing UVs so that the cap remains a single hollow shell.
    cloth = ('165343', '184e39', '123f34', '206341', '2c8753',
             '309758', '36a65f', '47b86f', '5ac67c', '65c980')
    shell(h, 'hat_crown', rings, cloth)
    for layer in range(5, 10):
        def shade(x, y):
            bias = (-15 if x == 0 else 9 if x == 1 else 0) + (4 if x in (5, 6, 12) else 0)
            return [c+bias for c in bytes.fromhex(cloth[layer])]
        u, v = h.swatch(kit.weave(shade))
        for i in (1, 4, 7, 9, 12, 15):
            seam = i if i < 8 else i+1
            start = 2*(layer*len(OUTLINE)+i)
            for k in (start, start+1):
                tri = h.parts['hat_crown'][k]
                h.parts['hat_crown'][k] = [
                    (x, y, z, (u+(.5 if (x, y, z) in (rings[layer][seam%16], rings[layer+1][seam%16])
                                 else 15.5))/256, (192+v+.5)/256) for x, y, z, *_ in tri]
    button = [[(a*r, y, .17+b*r) for a, b in OCTAGON]
              for y, r in ((12.46, .62), (12.66, .63), (12.81, .46))]
    shell(h, 'hat_button', button, ('237b4e', '49b272'))
    # Gold drop suspended over a rippling double arc, placed directly on the front panel.
    symbol = ('.......y.......', '......ywy......', '.....ywwyy.....',
              '.....yyyyy.....', '...oo.ooo.oo...', '.yy.........yy.',
              '..oyyyyyyyyyo..', '.....ooooo.....')
    def panel(x, y):
        base = bytes.fromhex(cloth[7 if y < 4 else 6 if y < 14 else 5])
        p = symbol[y//2][(x-1)//2] if 1 <= x < 31 else '.'
        if p != '.':
            return {'o': (240, 163, 38), 'y': (255, 224, 90), 'w': (255, 250, 202)}[p]
        return base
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
            return 9.95-.80*(x/5.54)**2+.174*(z+5.11)
        sections.append([(x, height(z)+offset*scale, z) for z, offset in (
            (front+.11, -.25), (front, -.12), (front, .04), (front+.12, .15),
            (front+.27, .18), (front+.39, .19),
            (back-.10, .20), (back, .06), (back, -.12), (back-.16, -.22))])
    colours = ('17583c', '87db80', '56c064', '319050', '4ab668', '319b54', '2b8346', '226340', '155639', '174d36')
    h.parts['brim_peak'] = h.loft(sections, lambda j, i: tuple(c+.5 for c in h.cell(colours[i])))
