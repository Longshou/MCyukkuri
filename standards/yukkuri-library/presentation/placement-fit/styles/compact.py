"""The small heads: egg-shaped house yukkuri and the high-set bean faces.

One set of shapes per body; the numbers below are the look of each form. Rings and locks are (y, ...) in model units."""
import kit
import marisa
import reimu

KINDS = {'house_reimu': reimu, 'reimu_bean': reimu, 'house_marisa': marisa, 'marisa_bean': marisa}

# Crown: closed rings around the head. The face stops much higher than the nape, so front, temples and back run apart:
# front (y, half width, z), temple (y, half width, front z, rear z), back (y, half width, z). Marisa's sink into the brim.
CROWN = {
    'house_reimu': (
        (3.22, 1.44, -1.57, 2.00, 2.16, -1.08, 1.05, 1.85, 1.46, 1.56), (3.33, 1.45, -1.59, 2.41, 2.13, -1.13, 1.10, 2.25, 1.47, 1.61),
        (3.44, 1.32, -1.47, 2.92, 1.95, -1.16, 1.02, 2.83, 1.34, 1.53), (3.50, 1.19, -1.31, 3.45, 1.56, -1.01, .89, 3.43, 1.16, 1.27),
        (3.71, 1.04, -1.17, 3.69, 1.36, -.86, .78, 3.67, .99, 1.15), (3.86, .84, -.96, 3.84, 1.07, -.66, .59, 3.82, .77, .94),
        (3.92, .58, -.66, 3.92, .75, -.47, .43, 3.92, .53, .65)),
    'house_marisa': (
        (3.22, 1.44, -1.57, 2.00, 2.16, -1.08, 1.05, 1.85, 1.46, 1.56), (3.33, 1.45, -1.59, 2.41, 2.13, -1.13, 1.10, 2.25, 1.47, 1.61),
        (3.376, 1.32, -1.47, 2.92, 1.95, -1.16, 1.02, 2.83, 1.34, 1.53), (3.421, 1.19, -1.31, 3.421, 1.56, -1.01, .89, 3.43, 1.16, 1.27)),
    'reimu_bean': (
        (12.18, 2.54, -3.91, 10.56, 3.30, -2.60, 2.24, 10.20, 2.28, 3.21), (12.34, 2.56, -3.98, 11.23, 3.28, -2.72, 2.26, 10.78, 2.32, 3.32),
        (12.54, 2.41, -3.80, 12.10, 3.07, -2.75, 2.07, 11.64, 2.23, 3.14), (12.78, 2.04, -3.22, 12.61, 2.72, -2.30, 1.87, 12.46, 1.94, 2.80),
        (13.08, 1.54, -2.51, 13.02, 2.06, -1.82, 1.39, 12.99, 1.43, 2.11), (13.38, 1.00, -1.63, 13.38, 1.33, -1.12, .89, 13.38, .93, 1.34)),
    'marisa_bean': (
        (12.18, 2.54, -3.91, 10.56, 3.30, -2.60, 2.24, 10.20, 2.28, 3.21), (12.34, 2.56, -3.98, 11.23, 3.28, -2.72, 2.26, 10.78, 2.32, 3.32),
        (12.54, 2.41, -3.80, 12.10, 3.07, -2.75, 2.07, 11.64, 2.23, 3.14), (12.65, 2.04, -3.22, 12.61, 2.72, -2.30, 1.87, 12.46, 1.94, 2.80),
        # Keep the crown seated inside the hat base during a stretch.
        (12.98, 1.53, -2.45, 12.98, 1.98, -1.68, 1.32, 12.98, 1.35, 1.85))}
# Fringe: tip heights, sideways lean of each tip (in lock spacings), spacing, root height, front z, thickness, tip width.
REIMU_LEAN = tuple((i-3)*.061 for i in range(7))
MARISA_LEAN = -.2, -.09, -.22, .18, .11, .21, .23
FRINGE = {
    'house_reimu': ((2.73, 3.13, 3.01, 2.89, 3.01, 3.13, 2.73), REIMU_LEAN, .478, 3.48, -1.54, .49, .56),
    'house_marisa': ((2.69, 3.13, 2.98, 2.80, 3.04, 3.15, 2.96), MARISA_LEAN, .478, 3.421, -1.54, .49, .38),
    'reimu_bean': ((11.12, 11.75, 11.51, 11.26, 11.51, 11.75, 11.12), REIMU_LEAN, .815, 12.84, -3.91, 1., .56),
    'marisa_bean': ((10.97, 11.76, 11.46, 11.10, 11.56, 11.81, 11.13), MARISA_LEAN, .815, 12.65, -3.91, 1., .38)}


def bean(h):
    return h.form.endswith('_bean')


def cap_slots(h):
    return ['bean_hair_cap'] if bean(h) else h.slots('house_temple_', 'house_hair_')


def strands(h, i):
    return kit.strand_tile(h.kind, i)


def crown(h):
    rings, cap = CROWN[h.form], cap_slots(h)
    # Additional loops on the short crown retain every panel of the base model.
    while len(rings)*16 < len(cap):
        rings = [r for a, b in zip(rings, rings[1:]) for r in (a, tuple((u+v)/2 for u, v in zip(a, b)))]+[rings[-1]]

    def dome(x, y, z):
        a, b, c, d, e, f, g, p, q, r = rings[int(y)]
        side = 1 if x > 0 else -1
        if x == 0:
            return 0, (a+p)/2, 0
        return (side*b, a, c) if z == -1 else (side*q, p, r) if z == 1 else (side*e, d, f if z < 0 else g)
    h.sweep(cap, [(i, 0, 0, 1, 1) for i in range(len(rings))], strands(h, 8), warp=dome)


def fringe(h):
    ends, leans, span, root, depth, scale, tip = FRINGE[h.form]
    for i, (y, lean) in enumerate(zip(ends, leans)):
        x, lean = (i-3)*span, span*lean
        w = span*(.63 if i == 3 else .55)
        z = depth-scale*(.16 if i == 3 else .10 if i%2 == 0 else .045)
        rise = root-y
        # The house braid shortens the seventh lock; its slots start at 1.
        h.sweep([f'bean_bang_{i}'] if bean(h) else h.slots(f'house_bang_{i}_'), [
            (y, x+lean, z, w*tip, .125*scale), (y+.22*rise, x+.79*lean, z-.034*scale, w*.79, .212*scale),
            (y+.56*rise, x+.26*lean, z+.015*scale, w, .235*scale), (y+.80*rise, x*.96, z+.16*scale, w*1.03, .255*scale),
            (root, x*.87, depth+.48*scale, w*.95, .24*scale)], strands(h, i), (.76, .57))


def back_hair(h):
    """A short bob around the back, with lifted outer corners."""
    for i in range(-2, 3):
        out = abs(i)
        if bean(h):
            x = i*1.04
            rows = [(9.70+.27*out, x, 3.28-.14*out, .33, .19), (10.39+.16*out, x*1.03, 3.22-.10*out, .55, .33),
                    (11.28, x, 3.04-.08*out, .59, .36), (12.14, x*.91, 2.69, .55, .32), (12.59, x*.81, 2.37, .50, .31)]
        else:
            x = i*.643
            rows = [(1.81+.105*out, x, 1.54-.055*out, .207, .095), (2.15+.05*out, x*1.03, 1.56-.044*out, .34, .173),
                    (2.74, x*.96, 1.45-.03*out, .36, .21), (3.39, x*.79, 1.12, .32, .175)]
        h.lock(cap_slots(h)[0], rows, texture=strands(h, i+10), corner=(.67, .60))


def side_hair(h):
    """Two locks over each temple. House yukkuri also carry their live sideburns here: Reimu's tied pair, Marisa's loose one."""
    for s in (-1, 1):
        for j in (-1, 1):
            rows = [(9.99+.23*j, s*3.36, j*1.46-.26, .18, .67), (10.86, s*3.25, j*1.29-.28, .36, 1.21),
                    (11.96, s*2.98, j*1.23-.32, .39, 1.31), (12.61, s*2.51, j*1.02-.23, .29, 1.07)] if bean(h) else [
                    (1.93+.12*j, s*2.13, j*.62, .098, .32), (2.36, s*2.06, j*.59, .215, .57),
                    (2.95, s*1.83, j*.55, .245, .66), (3.42, s*1.43, j*.47, .145, .53)]
            h.lock(cap_slots(h)[-1], rows, texture=strands(h, 9+j), corner=(.51, .70))
        if bean(h) or (h.kind is marisa and s > 0):
            continue
        burn = 'side_hair_loose' if h.kind is marisa else f'side_hair_{s}'
        h.sweep(h.slots(burn+'_house_fit_'), [
            (2.21 if h.kind is marisa else 1.99, 2*s, -1.51, .132, .138), (2.41, 2.013*s, -1.52, .16, .176),
            (2.81, 1.89*s, -1.51, .195, .194), (3.19, 1.63*s, -1.43, .22, .22), (3.43, 1.34*s, -1.21, .175, .175)],
            strands(h, 9), rigid=True)
        if h.kind is reimu:
            h.sweep(h.slots(f'tied_lock_{s}_house_fit_'), [
                (1.60, 1.99*s, -1.57, .121, .154), (2.18, 2.01*s, -1.58, .127, .149), (2.47, 1.99*s, -1.604, .143, .166),
                (2.77, 1.898*s, -1.56, .143, .145), (2.90, 1.84*s, -1.48, .128, .102)], strands(h, 10), rigid=True)


# ------------------------------------------------------------ headwear
def hat_bow(h):
    """Marisa's plain bow on the stock block hat. The badge sits on the hat band: the front right quadrant stays exposed."""
    def place(x, y, z):  # drawn on the house hat; the bean one is larger
        return (x*2.165, 13.14+(y-3.64)*2.165, -.393+(z-.196)*2.25) if bean(h) else (x, y, z)

    for s, label in ((-1, 'left'), (1, 'right')):
        prefix = 'bow_'+label+'_'

        def loop(x, y, z):
            return place(-.255+s*y*(.97 if s > 0 else 1), 4.06-s*x+.08*y, z)
        h.sweep([prefix+'inner', prefix+'outer'], [
            (.08, 0, -1.31, .145, .112), (.40, 0, -1.315, .262, .145), (.85, 0, -1.29, .418, .17),
            (1.018, 0, -1.27, .393, .145), (1.07, 0, -1.256, .28, .08)], kit.swatch((255, 243, 216), 'fold'), (.83, .70), loop, True)
        h.sweep([prefix+'fold'], [(.14, 0, -1.432, .044, .039), (.36, 0, -1.46, .071, .047), (.76, 0, -1.458, .022, .026)],
                kit.swatch((226, 192, 139), 'trim'), warp=loop, rigid=True)
        h.sweep([prefix+'tail'], [(3.52, -.23+s*.54, -1.328, .135, .062), (3.69, -.23+s*.46, -1.33, .168, .081),
                                  (4.07, -.23+s*.16, -1.294, .125, .093)], kit.swatch((247, 222, 184), 'satin'), warp=place, rigid=True)
    h.sweep(['bow_knot'], [(3.836, -.255, -1.428, .155, .11), (3.90, -.255, -1.428, .217, .176), (4.25, -.255, -1.428, .217, .176),
                           (4.304, -.255, -1.428, .155, .11)], kit.swatch((249, 240, 222), 'trim'), (.84, .6), place, True)


def hat_lining(h):
    """A small inset under the brim of the house hat, which stays in the hair when the head stretches.

    It belongs to the crown block of its own width: the wide blocks keep their stock boxes, which braids pass under.
    """
    rows, brim = ([r[:5] for r in h.rows(n)] for n in ('hat_taper_1', 'brim_center'))
    assert len(rows) == len(brim) == 36
    low = min(r[1] for r in brim)
    rows += [(.65*x, low+(.06 if y > low else -.175), .62*z, u, v) for x, y, z, u, v in brim]
    h.stock_uv['hat_taper_1'] = [rows[i:i+3] for i in range(0, len(rows), 3)]
    h.rigid.add('hat_taper_1')


def ribbon(h):
    """Reimu's ribbon around the two existing outer plates, whose fronts stay clear for the badge."""
    small = not bean(h)

    def place(x, y, z):  # drawn on the house head; the bean ribbon is larger and flares up higher
        return (x, y, z) if small else (x*2.16, 13.24+(y-3.80)*2.16, 2.92+(z-1.68)*3.44)
    red, ivory = kit.swatch((207, 35, 57), 'fold'), kit.swatch((255, 242, 218), 'trim')
    for s in (-1, 1):
        def wing(x, y, z):
            return place(s*y, 3.73-s*x+(.127 if small else .174)*y, z)
        h.sweep([f'bow_inner_{s}', f'bow_middle_{s}'], [
            (.09, 0, 1.679, .16, .118), (.37, 0, 1.673, .307, .19), (.94, 0, 1.695, .548, .176), (1.10, 0, 1.72, .597, .15),
            (1.59, 0, 1.737, .708, .153), (1.886, 0, 1.737, .648, .15)], red, (.80, .53), wing, True)
        for k, face in enumerate((1.507, 1.854)):
            h.sweep([f'bow_fold_{k}_{s}'], [(.15, 0, face, .023, .045), (.48, 0, face, .089, .053), (.99, 0, face, .025, .039)],
                    kit.swatch((164, 22, 42), 'fold'), warp=wing, rigid=True)

        # A continuous turned edge with a scalloped white underlay.
        def edge(x, y, z):
            return place(s*1.869+x+s*.067*y, (3.96 if small else 4.04)+y, z)
        h.sweep([f'bow_hem_{s}'], [(-.665, 0, 1.685, .047, .118), (-.542, 0, 1.685, .068, .168), (.585, 0, 1.685, .068, .168),
                                   (.69, 0, 1.685, .05, .103)], ivory, warp=edge, rigid=True)
        h.sweep([f'bow_edge_{s}'], [(-.66, s*.081, 1.69, .053, .118), (.683, s*.081, 1.69, .053, .145)], red, warp=edge, rigid=True)
        for j in range(4):
            y = (j-1.5)*.344
            h.sweep([f'bow_frill_{j}_{s}'], [(y-.171, s*.134, 1.685, .046, .107), (y-.104, s*.159, 1.69, .083, .13),
                                             (y+.086, s*.159, 1.69, .083, .13), (y+.166, s*.128, 1.69, .05, .11)],
                    ivory, warp=edge, rigid=True)
        for k, y in (('top', .665), ('bottom', -.665)):
            h.sweep([f'bow_frill_{k}_{s}'], [(y-.052, -s*.029, 1.699, .165, .116), (y+.052, -s*.029, 1.699, .158, .113)],
                    ivory, warp=edge, rigid=True)

        def tail(x, y, z):  # clears the rounded nape before folding back towards the knot
            return place(x, y, z+(0 if small else .142)*min(1, (3.78-y)/.74))
        ends = {f'bow_tail_{k}_{s}' for k in ('top', 'mid', 'end', 'hem')}
        h.sweep([n for n in h.names if n.split('_house_fit_')[0] in ends], [
            (2.44, s*.836, 1.855, .186, .056), (2.56, s*.816, 1.823, .241, .062), (2.83, s*.701, 1.78, .212, .078),
            (3.13, s*.49, 1.69, .183, .081), (3.43, s*.328, 1.64, .18, .135), (3.75, s*.147, 1.661, .134, .136)],
            kit.swatch((211, 34, 54), 'cuff'), warp=tail, rigid=True)

    def knot(x, y, z):  # deepen only the hidden face against the short house crown
        return place(x, y, z-1.28*max(0, 1.68-z) if small else z)
    h.sweep(['bow_knot', 'bow_knot_fold'], [(3.456, 0, 1.676, .168, .164), (3.53, 0, 1.676, .245, .241),
                                            (3.96, 0, 1.676, .245, .241), (4.026, 0, 1.676, .184, .177)],
            kit.swatch((223, 44, 65), 'fold'), warp=knot, rigid=True)


def cut(h):
    crown(h)
    fringe(h)
    back_hair(h)
    side_hair(h)
    if h.kind is marisa:
        hat_bow(h)
        if not bean(h):
            hat_lining(h)
    else:
        ribbon(h)


def keeps(h, name):
    """Marisa's small hats keep the stock blocks."""
    return h.kind is marisa and name.startswith(('hat_', 'brim_', 'bow_'))


def headwear(h, name, rows):
    if h.kind is reimu and name.startswith('bow_') and kit.is_box(rows):
        return kit.bevel(rows, .065, 1, .55)
    return rows


def finish(h):
    if h.kind is reimu:
        reimu.finish(h)


def fabric(h, name, base):
    if h.kind is reimu and name.startswith('bow_outer_'):
        return (205, 34, 55), 'fold'
    if name.startswith('bean_braid_rim'):
        return base, 'trim'
    return h.kind.fabric(h, name, base)


def grain_range(h, name):
    if name.startswith('house_bang'):
        return 2.65, 1.35
    if name.startswith('house_') or ('_house_fit_' in name and not name.startswith('braid_lock_')):
        return 1.45, 2.6
    return None
