"""Thin hair: a few whole locks of the kind's own hair on a bare head. Shared by the sparse Reimu and the sparse Marisa.

Each lock is as thick and as stepped as those of the full hair; most of them are missing. They hang from a thin cap on the
crown, so skin shows between them all round while the headwear still sits on hair."""
import kit

# The bare head: its outline at the height of the eyes from the front round to the back, and height, half width, front and
# back of the other heights.
OUTLINE = ((0, -4.83), (5.27, -4.83), (5.89, -3.28), (6.2, 0), (5.83, 3.42), (4.34, 5.19), (2.17, 5.7), (0, 5.7))
HEAD = ((0, 3.8, 3.7, 4.1), (2.0, 6.1, 4.83, 5.75), (4.0, 6.4, 4.83, 5.9), (6.4, 6.2, 4.83, 5.7), (8.0, 5.5, 4.6, 5.0),
        (9.2, 3.9, 3.4, 3.7), (9.6, 1.8, 1.65, 1.8), (10.2, -.6, -.6, -.6))


def skin(y, way, across=0):
    """How far the bare head goes out at a height: to the front or the back at this x, to the side at this z."""
    low, high = next(pair for pair in zip(HEAD, HEAD[1:]) if y <= pair[1][0])
    wide, front, back = [a+(b-a)*(y-low[0])/(high[0]-low[0]) for a, b in zip(low[1:], high[1:])]
    if way == 'side':
        ends = [(z/(4.83/front if z < 0 else 5.7/back), x*wide/6.2) for x, z in OUTLINE[1:-1]] if wide > 0 else []
        at = across
    else:
        ends = [(x*wide/6.2, abs(z)/(4.83/front if z < 0 else 5.7/back)) for x, z in OUTLINE if (z <= 0) == (way == 'front') or z == 0]
        ends, at = sorted(ends), abs(across)
    for (a, p), (b, q) in zip(ends, ends[1:]):
        if a <= at <= b and b > a:
            return p+(q-p)*(at-a)/(b-a)
    return {'side': wide, 'front': front, 'back': back}[way] if not ends or at < ends[0][0] else ends[-1][1]


def lock(h, part, way, across, bottom, half, proud=.5, top=10.0, sign=1, follow=.4):
    """One lock from the cap down to its cut end. across is its place on the head (x, or z on a side), half its half width,
    proud how far it stands off the skin, follow how much it leans in with the head towards the crown."""
    levels = [(bottom, .6), (bottom+.49, .6), (bottom+.525, 1)]
    levels += [(y, 1) for y in (6.6, 7.9) if y > bottom+1]+[(8.7, 1.05), (9.3, 1.1), (9.72, 1.1), (top, 1)]
    rows = []
    for y, share in levels:
        a = across*(1-follow*(1-max(.3, skin(y, 'side'))/5.5) if y > 8 else 1)
        out = skin(y, way, a)+proud if y < 9.2 else skin(y, way)+proud
        inner = out-1.04 if y < 8.8 else min(out-1.04, -.3)
        r, w, d = (out+inner)/2, half*share, (out-inner)/2
        rows.append((y, sign*r, a, d, w) if way == 'side' else (y, a, -r if way == 'front' else r, w, d))
    h.lock(part, rows)


def cap(h, part):
    """The thin cap the locks grow from: it covers the crown only and is woven like the top of the full hair."""
    h.lock('cap', [(8.45, 0, .15, 5.2, 4.55), (9.0, 0, .15, 5.0, 4.45), (9.6, 0, .15, 4.35, 3.95), (10.0, 0, .15, 3.4, 3.15),
                   (10.2, 0, .15, 2.4, 2.25)], corner=(.84, .8))
    rows = [p for tri in h.parts.pop('cap') for p in tri]
    h.cover(part, rows, h.swatch(kit.swatch(tuple(bytes.fromhex(h.kind.PALETTE[h.kind.TONE])), 'strand')))
