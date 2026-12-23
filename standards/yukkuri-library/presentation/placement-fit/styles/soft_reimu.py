"""The full-bodied Reimu forms: the mature one with its pointed crown and the two fluffy ones with round side puffs.

Every surface is a continuous shell, so the many small parts of their base models no longer read as spikes."""
import kit
import reimu

PALETTE, TONE, FRINGE_TONES = reimu.PALETTE, reimu.TONE, reimu.FRINGE_TONES
finish = reimu.finish
FRINGE_GRAIN = (0, 2, 0, 4, -1, 2, 0)
BACK_GRAIN = {'reimu_deibu': (0, 4, -1, 2, 0), 'reimu_wasa': (4, -1, 2, 0, 0), 'reimu_wasa_deibu': (4, -1, 2, 0, 0)}


def fluffy(h):
    return h.form.startswith('reimu_wasa')


def grain(tone=0, tuft=False):
    """Fine near-black strands under one soft gloss; tufts add short swept glints."""
    def paint(x, y):
        u = (x+(1 if y < 4 else -1 if y > 11 else 0))%16
        g = 40+tone+(3 if u in (2, 3, 9, 13) else -4 if u in (0, 7, 12) else 0)
        if y in (4, 5, 6) and u in (2, 3, 4, 8, 9, 10, 13):
            g += 10 if y == 5 else 5
        if tuft:
            sweep = 8+abs(x-7)//4
            if y in (sweep, sweep+1) and 1 < x < 14 and x not in (6, 11):
                g += 16 if y == sweep else 9
            if y == sweep+3 and x in (3, 4, 5, 9, 10):
                g += 10
        if y > 11:
            g -= (y-11)*2
        return g+3, g, g+5
    return kit.weave(paint)


def tuft(h, rows, tone=0, corner=(.61, .60), swept=False):
    h.lock('tuft', rows, texture=grain(tone, swept), corner=corner)


def fringe(h):
    """Reimu's fringe with softened steps; on the mature form its roots follow the pointed scalp."""
    first = h.tiles
    reimu.fringe(h)
    for i in range(first, h.tiles):
        h.strip.paste(grain(FRINGE_GRAIN[(i-first)%7]), (16*(i%16), 16*(i//16)))
    for part, faces in h.parts.items():
        if part.startswith('bang_tip_'):
            bottom = min(p[1] for tri in faces for p in tri)
            for tri in faces:
                tri[:] = [(x, y-.20 if abs(y-bottom-.49) < .001 else y, z, u, v) for x, y, z, u, v in tri]
        if part.startswith('bang_') and not fluffy(h):
            inset = (1, .947, .961, 1, .961, .947, 1)[int(part[-1])]
            for tri in faces:
                rise = [max(0, (p[1]-7.93)/1.45) for p in tri]
                tri[:] = [(x*inset*(1-.12*a), y+.51*a, z+.42*a, u, v) for a, (x, y, z, u, v) in zip(rise, tri)]


def crown(h):
    """One uninterrupted arc beneath the ribbon. The mature form keeps its raised centre, the fluffy ones a wider hairline."""
    if not fluffy(h):
        tuft(h, [(8.39, 0, .13, 6.06, 4.35), (9.12, 0, .13, 5.85, 4.42), (9.92, 0, .17, 4.59, 3.91),
                 (10.55, 0, .22, 2.74, 2.67), (10.84, 0, .26, .91, 1.41)], 1, (.77, .72))
        h.split('tuft', h.slots('hair_deibu_pointed_scalp_'))
        for s, side in ((-1, 'left'), (1, 'right')):
            tuft(h, [(6.31, s*5.66, -3.51, .83, .94), (7.91, s*5.47, -3.31, 1.04, 1.26),
                     (8.72, s*5.06, -3.11, 1.16, 1.27), (9.53, s*4.17, -2.58, 1.26, 1.20)])
            h.split('tuft', ['forehead_root_'+side])
        return
    tuft(h, [(8.38, 0, .14, 6.84, 4.41), (8.99, 0, .14, 7.01, 4.74), (9.86, 0, .16, 6.26, 4.40),
             (10.58, 0, .18, 4.73, 3.60), (11.02, 0, .24, 2.97, 2.60), (11.17, 0, .24, 1.36, 1.55)], 1, (.75, .74))
    h.split('tuft', h.slots('wasa_scalp_'))
    # Low, swept-over tufts instead of individual upright spikes.
    for s in (-1, 1):
        tuft(h, [(9.16, s*4.59, -1.25, 1.82, 2.68), (9.83, s*4.60, -1.4, 1.56, 2.44), (10.42, s*4.05, -1.24, 1.35, 2.13),
                 (10.90, s*3.02, -.75, 1.06, 1.71), (11.12, s*1.73, -.28, .82, 1.33)], -1)
        for j in range(3):
            x = s*(1.61+j*1.68)
            tuft(h, [(8.37-.18*j, x, -4.88+.14*j, .36, .25), (8.91-.15*j, x, -4.51+.12*j, .76, .61),
                     (9.67-.11*j, x*.91, -3.85+.22*j, 1.08, .80), (10.38-.16*j, x*.76, -2.86+.1*j, .94, .88),
                     (10.77-.24*j, x*.61, -1.86, .71, .89)], j-1)
    h.split('tuft', h.slots('wasa_crown_', 'wasa_fringe_'))


def back_hair(h):
    first = h.tiles
    reimu.back_hair(h)
    for i, tone in enumerate(BACK_GRAIN[h.form]):
        h.strip.paste(grain(tone), (16*((first+i)%16), 16*((first+i)//16)))
    tuft(h, [(3.49, 0, 5.48, 6.36, .47), (4.55, 0, 5.24, 6.94, .81), (6.69, 0, 5.10, 6.85, .92),
             (8.40, 0, 4.67, 6.28, 1.11), (9.55, 0, 4.03, 5.31, 1.17), (10.13, 0, 3.04, 3.77, 1.06)], -2)
    # Gather the hair into the knot. The small mature ribbon sits farther forward, but higher, than the full-size one.
    reach = 5.86 if h.form == 'reimu_wasa' else 5.60
    tuft(h, [(8.20, 0, 4.94, 2.64, .64), (9.08, 0, reach-.81, 2.21, .81), (9.84, 0, reach-.77, 1.46, .77),
             (10.21, 0, reach-1.1, .81, .62)], 1)
    h.split('tuft', h.slots('back_hair', 'wasa_rear_spray_'))


def side_hair(h):
    for s, side in ((-1, 'left'), (1, 'right')):
        tuft(h, [(2.94, s*7.01, 1.20, .70, 2.93), (3.74, s*6.98, 1.15, 1.08, 3.64), (5.33, s*6.71, 1.09, 1.21, 3.78),
                 (7.05, s*6.23, 1.05, 1.31, 3.83), (8.47, s*5.77, .91, 1.26, 3.76), (9.59, s*4.89, .59, 1.31, 3.58),
                 (10.04, s*3.79, .58, 1.17, 2.67)], 0, (.73, .79))
        h.split('tuft', h.slots('rear_side_hair_'+side))
        if fluffy(h):
            side_puff(h, s, side)


def side_puff(h, s, side):
    """One round mobile puff per cheek: its layered tips and the bridge to the temple all hang on the same hinge."""
    tuft(h, [(2.02, s*7.91, -2.72, .72, .66), (2.44, s*7.96, -2.73, 1.52, 1.22), (3.43, s*7.95, -2.78, 2.13, 1.81),
             (4.71, s*7.82, -2.72, 2.31, 2.03), (5.89, s*7.55, -2.55, 2.10, 1.93), (6.95, s*7.23, -2.33, 1.69, 1.53),
             (8.30, s*6.66, -2.19, 1.34, 1.22), (8.95, s*6.19, -1.98, .89, 1.08)], 0, (.46, .46))
    for tone, dx, dz, base in ((0, -.84, -4.11, 2.46), (5, .35, -4.17, 1.89), (1, 1.42, -3.43, 2.62)):
        x = 7.74+dx
        tuft(h, [(base, s*(x-.26), dz+.61, .28, .33), (base+.64, s*x, dz+.32, .71, .62), (4.20, s*(x+.15), dz+.03, .88, .84),
                 (5.61, s*x, dz+.13, .92, .79), (6.69, s*(x-.37), dz+.68, .79, .83), (7.51, s*(x-.87), dz+1.48, .56, .7)],
             tone, (.53, .55), swept=True)
    slots = h.slots('wasa_'+side+'_')
    h.split('tuft', slots)
    h.rigid.update(slots)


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
    return rows if name.startswith('wasa_') else reimu.headwear(h, name, rows)


def fabric(h, name, base):
    return ((44, 40, 46), 'lock') if name in h.joins else reimu.fabric(h, name, base)


kit.SWATCHES['lock'] = lambda base, x, y: grain().getpixel((x, y))[:3]


def grain_range(h, name):
    """The joints of one tied sideburn share a swatch, so its strands run through."""
    return (.93, 8.2) if name in h.joins else None
