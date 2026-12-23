"""Kotatsu Marisa: the hat becomes a wooden table board over a padded quilt draped around the seated opening."""
import kit
import marisa

PALETTE, TONE, FRINGE_TONES = marisa.PALETTE, marisa.TONE, marisa.FRINGE_TONES
fringe, side_hair, back_hair = marisa.fringe, marisa.side_hair, marisa.back_hair
BOARD = 'hat_taper_1', 'hat_taper_2', 'brim_center'
FIXED = *BOARD, 'brim_front', 'hat_base'  # the board and the red sash that carries the badge
# x, z and height of the quilt's lower edge, and the pads up to the next corner. The front sits above the eyes; the sides
# curl down behind the raised braid and pool behind.
QUILT = ((-8.65, -7.06, 7.22, 4), (8.65, -7.06, 7.22, 1), (9.07, -6.55, 7.55, 1), (9.07, -2.05, 7.55, 1),
         (9.07, -1.1, 4.20, 1), (9.07, -.05, .64, 2), (9.07, 7.43, .32, 1), (8.48, 7.96, .32, 4),
         (-8.48, 7.96, .32, 1), (-9.07, 7.43, .32, 2), (-9.07, -.05, .64, 1), (-9.07, -1.1, 4.20, 1),
         (-9.07, -2.05, 7.55, 1), (-9.07, -6.55, 7.55, 1))


def quilt_weave(x, y):
    """A small eight-petal flower in a woven border; the larger red fields above only alternate warp and weft."""
    g = (12 if x%8 < 3 else -4)+(9 if y%7 < 3 else -3)
    color = (161+g, 45+g, 37+g)
    if y == 7:
        color = (104, 33, 32)
    if y in (8, 14):
        color = (225, 155, 78)
    if 9 <= y <= 13:
        a, b = abs(x%8-4), abs(y-11)
        color = (238, 164, 74) if a+b == 0 else (255, 227, 174) if (a, b) in ((1, 1), (2, 0), (0, 2)) else (118, 31, 36)
    return (250, 217, 163) if y == 15 else color


def quilt(h):
    """The fabric turns under the original front face at the lip, leaving the badge and the opening in place."""
    slots = [n for n in h.slots('brim_', 'bow_', 'hat_') if n not in FIXED]
    h.rigid.update(slots)
    u, v = h.swatch(kit.weave(quilt_weave))
    sections = []
    for k, (x, z, y, count) in enumerate(QUILT):
        X, Z, Y, _ = QUILT[(k+1)%len(QUILT)]
        for j in range(count):
            for t in (0, .24, .5, .76):
                r = (j+t)/count
                a, b = x+(X-x)*r, z+(Z-z)*r
                puff = 4*t*(1-t)
                bottom = y+(Y-y)*r-.15*puff
                if k == 0:
                    bottom += .40*(1-(a/8.65)**2)
                # Keep the flower band legible as it turns up at the opening, and tuck the border into the front sash below
                # the lowest point of a worn badge.
                front = b < -7.05
                lip = 1.09 if front else 1.45+1.1*max(0, 1-abs(b+1.1)/2.2)
                lining = -.51 if front else -.17  # thin at the sides, where the raised braid passes
                sections.append((t, [(a*(1+offset/9), height, .45+(b-.45)*(1+offset/7.5)) for height, offset in (
                    (bottom+.20, lining), (bottom, lining/2), (bottom, .31+.13*puff), (bottom+.21, .50+.16*puff),
                    (bottom+.43, .49+.18*puff), (bottom+lip, .43+.19*puff), (bottom+lip+.18, .12 if front else .37+.18*puff),
                    ((bottom+12.5)/2, .1 if front else .21+.24*puff), (10.36, .08+.1*puff), (10.94, .13), (11.03, lining))]))

    def vertex(p, s, t):
        return (*p, (u+.5+s)/256, (192+v+.5+t)/256)
    for k, (t, left) in enumerate(sections):
        end, right = sections[(k+1)%len(sections)]
        a, b = 15*t, 15*(end or 1)
        for j, (lo, hi) in enumerate(((7, 7), (14, 14), (15, 15), (14, 14), (13, 9), (8, 8), (7, 4), (4, 1), (1, 0), (0, 0), (7, 7))):
            n = (j+1)%len(left)
            A, B = vertex(left[j], a, lo), vertex(left[n], a, hi)
            C, D = vertex(right[n], b, hi), vertex(right[j], b, lo)
            h.parts['quilt'] += [A, B, C], [A, C, D]
    h.split('quilt', slots)


def cut(h):
    marisa.cut(h)
    quilt(h)


def headwear(h, name, rows):
    if name == 'brim_center':
        return rows
    if name in BOARD:
        return kit.bevel(rows, .49, .996, .85)
    if name in FIXED:
        # Fold the red padding under the board on all four sides.
        return kit.bevel(rows, .86, .965, .92)
    return marisa.headwear(h, name, rows)


def _walnut(base, x, y):
    edge = min(y, 15-y)
    level = (4, 1, -6, -3, 3, 4)[(y+(x//5 if y < 6 else (15-x)//6))%6]
    if x in (1, 14) or y in (1, 14):
        level = 23
    return [c+(-16 if min(x, 15-x, edge) == 0 else level) for c in base]


def _sash(base, x, y):
    edge = min(y, 15-y)
    level = (13 if x%4 < 2 else -2)+(10 if edge in (2, 3) else 0)-(12 if edge in (1, 5) else 0)
    return [c+level for c in base]


def _binding(base, x, y):
    edge = min(y, 15-y)
    level = 36 if y == 10 and x%3 != 2 else -20 if edge < 2 else 14 if edge == 3 else 0
    return [c+level for c in base]


kit.SWATCHES.update(walnut=_walnut, sash=_sash, binding=_binding,
                    rail=lambda base, x, y: [c+(18 if y < 3 else -11 if y >= 11 else 0) for c in base])


def fabric(h, name, base):
    if name == 'hat_taper_1':
        return (166, 94, 51), 'walnut'
    if name in BOARD:
        return (97, 49, 35), 'rail'
    if name in FIXED:
        return (158, 42, 35), 'binding' if name == 'hat_base' else 'sash'
    return marisa.fabric(h, name, base)
