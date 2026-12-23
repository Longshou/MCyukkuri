"""Marisa: a stepped fringe falling in an inverted triangle into the side hair, the witch hat and the plaited braid.

Also shapes the shell, slanted-face and sparse Marisa; the kotatsu one builds on it in kotatsu.py, the house and bean ones
in compact.py."""
import kit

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


def cut(h):
    if not h.form.endswith('_sparse'):  # thin hair keeps its few strands
        fringe(h)
        side_hair(h)
        back_hair(h)


def headwear(h, name, rows):
    """Hat, bows and braid: bevelled felt blocks, loops gathered at their knots, a hanging lock with a narrower end."""
    if name.startswith(('bang_', 'back_lock_')):
        return kit.sparse_strand(name, rows)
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
