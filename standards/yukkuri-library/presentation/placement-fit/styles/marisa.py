"""Marisa: a stepped fringe falling in an inverted triangle into the side hair, the witch hat and the plaited braid.

Also shapes the shell, slanted-face and sparse Marisa; the kotatsu one builds on it in kotatsu.py, the house and bean ones
in compact.py."""
import kit
import thin

PALETTE = ('ac7131', 'cb943c', 'e4b447', 'efc252', 'ffd46a', 'ffdf84', 'fff0aa')
TONE = 3
FRINGE_TONES = (3, 4, 4, 3, 4, 4, 3)
PLAITED = 'marisa', 'marisa_tsumuri', 'house_marisa', 'marisa_bean'  # forms whose braid shows the crossed strands

# bottom, tip left/right, shoulder left/right, front surface.
FRINGE = (
    (6.005, -6.03, -4.91, -6.40, -4.69, -5.37),
    (7.054, -4.32, -3.09, -4.69, -2.88, -5.26),
    (6.471, -2.51, -1.17, -2.88, -.96, -5.42),
    (5.655, -.59, .96, -.96, 1.17, -5.60),
    (6.705, 1.55, 2.77, 1.17, 2.99, -5.45),
    (7.171, 3.36, 4.48, 2.98, 4.68, -5.28),
    (6.238, 5.07, 6.19, 4.69, 6.40, -5.39))
# z, half depth, bottom, reach. The panels start behind the braid and the loose lock.
SIDE = ((-.34, .81, 2.22, 7.75), (.95, .94, 1.86, 7.94), (2.46, 1.12, 2.29, 7.73), (3.96, 1.04, 1.90, 7.28))
# x, half width, bottom, tip drift, rear surface.
BACK = ((-5.27, 1.56, 2.07, -.8378, 6.15), (-2.75, 1.45, 2.76, -.4686, 6.53), (-.33, 1.51, 2.96, .3976, 6.43),
        (2.27, 1.54, 2.66, .5822, 6.62), (5.08, 1.64, 1.98, .7952, 6.12))


def fringe(h):
    kit.stepped_fringe(h, FRINGE)


def side_hair(h):
    kit.side_panels(h, SIDE, [(z, d, b+(.25 if j in (0, 2) else 0), w) for j, (z, d, b, w) in enumerate(SIDE)])


def back_hair(h):
    kit.back_panels(h, BACK)


def thin_hair(h):
    """A fringe of three locks under the brim, four slim ones at the nape, one behind each ear, a thin short braid and a loose lock."""
    for part, x, bottom, half in (('bang_1', -4.75, 6.2, .9), ('bang_3', -.1, 5.65, 1.05), ('bang_5', 2.0, 6.85, .85)):
        thin.lock(h, part, 'front', x, bottom, half, follow=1)
    thin.cap(h, 'back_lock_2')
    for part, x, bottom, half in (('back_lock_1', -3.75, 4.0, .85), ('back_lock_1', -1.5, 3.1, .95), ('back_lock_3', .85, 3.5, .9),
                                  ('back_lock_3', 3.45, 4.3, .85)):
        thin.lock(h, part, 'back', x, bottom, half, top=9.9)
    for part, s, z, bottom, half in (('back_lock_0', -1, 1.7, 4.2, 1.15), ('back_lock_4', 1, 1.6, 4.6, 1.15),
                                     ('side_hair_loose', -1, -2.6, 3.7, .8)):
        thin.lock(h, part, 'side', z, bottom, half, proud=.4, top=9.8, sign=s)
    thin_braid(h)


def thin_braid(h):
    x, z = 7.0, -3.2
    gold, white = PALETTE[3], (255, 246, 217)
    h.lock('braid_lock_core', [(3.75, x, z, .5, .5), (6.6, x, z, .5, .5), (7.75, 5.8, z+.1, .6, .75), (8.6, 5.0, z+.3, .62, .8),
                               (9.2, 3.9, z+.7, .62, .8)])
    for i in range(5):
        lean = -1 if i%2 else 1
        rows = kit.turn(kit.block((6.35, 6.85, x, x, x)[i]+.1*lean, 7.2-.74*i, z, .92, .42, .80), 24*lean)
        h.cover('braid_lock_core', rows, h.swatch(kit.swatch((239, 187, 83), 'cross' if i%2 else 'plait')))
    tie = h.swatch(kit.swatch(white, 'satin'))
    h.cover('braid_lock_ribbon_band', kit.block(x, 3.62, z, .72, .22, .72), tie)
    for s in (-1, 1):
        h.cover('braid_lock_ribbon_band', kit.block(x+.56*s, 3.66, z-.84, .5, .42, .16), tie)
    h.cover('braid_lock_ribbon_band', kit.block(x, 3.62, z-.86, .24, .30, .24), h.swatch(kit.swatch(white, 'star')))
    h.lock('braid_lock_tuft_0', [(2.35, x, z, .42, .42), (2.75, x, z, .46, .46), (2.78, x, z, .72, .70), (3.6, x, z, .6, .6)])


def cut(h):
    if h.form.endswith('_sparse'):
        thin_hair(h)
        return
    fringe(h)
    side_hair(h)
    back_hair(h)


def headwear(h, name, rows):
    """Hat, bows and braid: bevelled felt blocks, loops gathered at their knots, a hanging lock with a narrower end."""
    if name.startswith('side_hair_loose_tip'):
        return kit.taper_end(rows)
    if kit.is_box(rows):
        if name.startswith('hat_taper_'):
            return kit.seated(kit.bevel(rows, .52, .84, 1))
        if name.startswith(('hat_tip', 'hat_base', 'brim_')):
            return kit.bevel(rows, .48, .98 if name.startswith('hat_tip') else 1, .85)
        if name.startswith(('bow_', 'braid_lock_bow')):
            return kit.bevel(rows, .12, .99, .76)
    if (name.startswith(('bow_left_', 'bow_right_')) or 'bow_loop' in name) and not any(k in name for k in ('tail', 'fold', 'tip')):
        return kit.pinch(rows, 7.71 if 'braid' in name else -1.01)
    return rows


def fabric(h, name, base):
    if h.form in PLAITED:
        part = name.split('_house_fit_')[0]
        if part.startswith('braid_lock_lobe_'):
            return (239, 187, 83), 'plait' if int(part[-1])%2 else 'cross'
        if part.startswith('braid_lock_core'):
            return (211, 149, 57), 'strand'
        if part == 'braid_lock_bow_knot':
            return (255, 246, 217), 'star'
        if part.startswith('braid_lock_bow_loop'):
            return (255, 246, 217), 'satin'
    if name == 'braid_lock_bow_knot':
        return base, 'star'
    if name == 'bow_knot':
        return (249, 240, 222), 'trim'
    if name.startswith(('hat_taper', 'hat_base', 'hat_tip', 'brim_')):
        return base, 'velvet'
    if name.startswith(('hat_band', 'bow_left_tail', 'bow_right_tail', 'braid_lock_bow_tail')):
        return base, 'satin'
    return kit.fabric(h.kind, name, base)
