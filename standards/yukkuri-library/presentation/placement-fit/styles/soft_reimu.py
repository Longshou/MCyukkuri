"""The fat Reimu with her pointed crown. The many-haired ones are in wasa.py.

Every surface is a continuous shell, so the many small parts of their base models no longer read as spikes."""
import kit
import reimu

PALETTE, TONE, FRINGE_TONES = reimu.PALETTE, reimu.TONE, reimu.FRINGE_TONES
finish = reimu.finish
FRINGE_GRAIN = (0, 2, 0, 4, -1, 2, 0)
BACK_GRAIN = 0, 4, -1, 2, 0


def grain(tone=0):
    """Fine near-black strands under one soft gloss."""
    def paint(x, y):
        u = (x+(1 if y < 4 else -1 if y > 11 else 0))%16
        g = 40+tone+(3 if u in (2, 3, 9, 13) else -4 if u in (0, 7, 12) else 0)
        if y in (4, 5, 6) and u in (2, 3, 4, 8, 9, 10, 13):
            g += 10 if y == 5 else 5
        if y > 11:
            g -= (y-11)*2
        return g+3, g, g+5
    return kit.weave(paint)


def tuft(h, rows, tone=0, corner=(.61, .60)):
    h.lock('tuft', rows, texture=grain(tone), corner=corner)


def fringe(h):
    """Reimu's fringe with softened steps; its roots follow the pointed scalp."""
    first = h.tiles
    reimu.fringe(h)
    for i in range(first, h.tiles):
        h.strip.paste(grain(FRINGE_GRAIN[(i-first)%7]), (16*(i%16), 16*(i//16)))
    for part, faces in h.parts.items():
        if part.startswith('bang_tip_'):
            bottom = min(p[1] for tri in faces for p in tri)
            for tri in faces:
                tri[:] = [(x, y-.20 if abs(y-bottom-.49) < .001 else y, z, u, v) for x, y, z, u, v in tri]
        if part.startswith('bang_'):
            inset = (1, .947, .961, 1, .961, .947, 1)[int(part[-1])]
            for tri in faces:
                rise = [max(0, (p[1]-7.93)/1.45) for p in tri]
                tri[:] = [(x*inset*(1-.12*a), y+.51*a, z+.42*a, u, v) for a, (x, y, z, u, v) in zip(rise, tri)]


def crown(h):
    """One uninterrupted arc beneath the ribbon, raised in the middle."""
    tuft(h, [(8.39, 0, .13, 6.06, 4.35), (9.12, 0, .13, 5.85, 4.42), (9.92, 0, .17, 4.59, 3.91),
             (10.55, 0, .22, 2.74, 2.67), (10.84, 0, .26, .91, 1.41)], 1, (.77, .72))
    h.split('tuft', h.slots('hair_deibu_pointed_scalp_'))
    for s, side in ((-1, 'left'), (1, 'right')):
        tuft(h, [(6.31, s*5.66, -3.51, .83, .94), (7.91, s*5.47, -3.31, 1.04, 1.26),
                 (8.72, s*5.06, -3.11, 1.16, 1.27), (9.53, s*4.17, -2.58, 1.26, 1.20)])
        h.split('tuft', ['forehead_root_'+side])


def back_hair(h):
    first = h.tiles
    reimu.back_hair(h)
    for i, tone in enumerate(BACK_GRAIN):
        h.strip.paste(grain(tone), (16*((first+i)%16), 16*((first+i)//16)))
    tuft(h, [(3.49, 0, 5.48, 6.36, .47), (4.55, 0, 5.24, 6.94, .81), (6.69, 0, 5.10, 6.85, .92),
             (8.40, 0, 4.67, 6.28, 1.11), (9.55, 0, 4.03, 5.31, 1.17), (10.13, 0, 3.04, 3.77, 1.06)], -2)
    # Gather the hair into the knot of the small ribbon.
    tuft(h, [(8.20, 0, 4.94, 2.64, .64), (9.08, 0, 4.79, 2.21, .81), (9.84, 0, 4.83, 1.46, .77),
             (10.21, 0, 4.5, .81, .62)], 1)
    h.split('tuft', h.slots('back_hair'))


def side_hair(h):
    for s, side in ((-1, 'left'), (1, 'right')):
        tuft(h, [(2.94, s*7.01, 1.20, .70, 2.93), (3.74, s*6.98, 1.15, 1.08, 3.64), (5.33, s*6.71, 1.09, 1.21, 3.78),
                 (7.05, s*6.23, 1.05, 1.31, 3.83), (8.47, s*5.77, .91, 1.26, 3.76), (9.59, s*4.89, .59, 1.31, 3.58),
                 (10.04, s*3.79, .58, 1.17, 2.67)], 0, (.73, .79))
        h.split('tuft', h.slots('rear_side_hair_'+side))


def cut(h):
    fringe(h)
    back_hair(h)
    crown(h)
    side_hair(h)
    # The tied sideburns bend between differently blended joints: neighbours share one cross-section at each joint.
    h.joins = {}
    for prefix in ('side_hair_', 'tied_lock_'):
        for sign in ('-1', '1'):
            chain = h.slots(f'{prefix}{sign}_taper_')
            spans = [(min(xs), max(xs)) for xs in (kit.axes(h.rows(n))[0] for n in chain)]
            joint = [*spans[:1], *(tuple((a+b)/2 for a, b in zip(*pair)) for pair in zip(spans, spans[1:])), *spans[-1:]]
            if chain and prefix == 'tied_lock_':
                joint[1] = spans[1]  # its lower corner is the lock's farthest point, from which the clips measure the lock's reach
            for i, name in enumerate(chain):
                h.joins[name] = joint[i:i+2]


def headwear(h, name, rows):
    if name in h.joins:
        xs, ys, _ = kit.axes(rows)
        mid, level = (min(xs)+max(xs))/2, (min(ys)+max(ys))/2
        return [(h.joins[name][y > level][x > mid], y, z, *rest) for x, y, z, *rest in rows]
    return reimu.headwear(h, name, rows)


def fabric(h, name, base):
    return ((44, 40, 46), 'lock') if name in h.joins else reimu.fabric(h, name, base)


kit.SWATCHES['lock'] = lambda base, x, y: grain().getpixel((x, y))[:3]


def grain_range(h, name):
    """The joints of one tied sideburn share a swatch, so its strands run through."""
    return (.93, 8.2) if name in h.joins else None
