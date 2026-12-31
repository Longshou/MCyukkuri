"""Reimu: a flat fringe with two square brow openings, a bob stepping down to the nape and the big shrine ribbon.

Her side locks are in side_locks.py. Also shapes the slanted-face and the sparse Reimu; the many-haired ones build on it in
wasa.py, the fat one in soft_reimu.py, the house and bean ones in compact.py."""
import kit
import side_locks
import thin

PALETTE = side_locks.PALETTE
TONE = 2
FRINGE_TONES = (2, 3, 2, 3, 2, 3, 2)

# bottom, tip left/right, shoulder left/right, front surface. The third and fifth lock leave the two square brow openings;
# the middle one ends at its broad cut.
FRINGE = (
    (6.00, -6.03, -4.96, -6.40, -4.45, -5.31),
    (7.00, -4.32, -3.14, -4.53, -2.77, -5.21),
    (6.70, -2.51, -1.33, -2.88, -1.07, -5.37),
    (5.77, -.69, .80, -1.07, 1.07, -5.54),
    (6.70, 1.44, 2.61, 1.07, 2.88, -5.37),
    (7.00, 3.25, 4.43, 2.77, 4.53, -5.21),
    (6.00, 5.07, 6.13, 4.45, 6.40, -5.31))
# z, half depth, bottom, reach: from the sideburn back to the nape.
SIDE = ((-1.47, .86, 2.55, 7.58), (.11, .97, 2.88, 7.82), (1.87, 1.06, 2.11, 7.77), (3.64, 1.28, 2.55, 7.36))
# x, half width, bottom, tip drift, rear surface. The ribbon streamers rest on the hair at x 2..4.
BACK = ((-5.27, 1.56, 2.38, -.59, 6.07), (-2.75, 1.45, 3.07, -.33, 6.08), (-.33, 1.51, 3.27, .28, 6.06),
        (2.27, 1.54, 2.97, .41, 6.06), (5.08, 1.64, 2.29, .56, 6.08))
# How each form's ribbon sits in its hair: drop, knot height, allowance into the crown, root half width, tail length.
RIBBON_SEAT = {
    'reimu': (.36, 9.42, .31, 3.0, 3.6), 'reimu_face': (.36, 9.42, .31, 3.0, 3.6), 'reimu_sparse': (.53, 9.23, .58, 3.0, 3.6),
    'reimu_deibu': (.43, 10.22, .44, 2.2, 2.6), 'reimu_wasa': (.36, 9.42, .31, 3.0, 3.6),
    'reimu_wasa_deibu': (.42, 10.22, .41, 2.2, 2.6), 'house_reimu': (.175, 3.73, .224, .96, 1.03),
    'reimu_bean': (.34, 13.1, .32, 1.98, 2.1)}


def fringe(h):
    kit.stepped_fringe(h, FRINGE)
    h.parts['centre_bang_tip'] = h.parts['bang_tip_3'][-8:]
    del h.parts['bang_tip_3'][-8:]


def side_hair(h):
    kit.side_panels(h, SIDE, [(z, d, b+(.25 if j in (0, 2) else 0), w) for j, (z, d, b, w) in enumerate(SIDE)])


def back_hair(h):
    kit.back_panels(h, BACK)


def thin_hair(h):
    """A fringe of three locks, a few at the sides and the nape."""
    for part, x, bottom, half in (('bang_1', -3.75, 7.0, .8), ('bang_3', -.45, 5.95, 1.0), ('bang_5', 1.45, 6.95, .8)):
        thin.lock(h, part, 'front', x, bottom, half)
    thin.cap(h, 'back_lock_2')
    for part, x, bottom, half in (('back_lock_1', -3.7, 4.5, .85), ('back_lock_1', -.15, 3.7, 1.0), ('back_lock_3', 3.5, 3.3, .85)):
        thin.lock(h, part, 'back', x, bottom, half, top=9.9)
    for part, s, z, bottom, half in (('back_lock_0', -1, 1.9, 5.2, 1.2), ('back_lock_4', 1, .9, 4.3, 1.1)):
        thin.lock(h, part, 'side', z, bottom, half, proud=.4, top=9.8, sign=s)


def cut(h):
    if h.form.endswith('_sparse'):
        thin_hair(h)
    else:
        fringe(h)
        side_hair(h)
        back_hair(h)
    side_locks.cut(h)     # after the fringe, whose paint goes by the first tiles


def headwear(h, name, rows):
    """The ribbon: bevelled plates with folded frills."""
    if kit.is_box(rows):
        if 'frill' in name:
            rows = kit.bevel(rows, .13, .88, .78)
        elif name.startswith('bow_'):
            rows = kit.bevel(rows, .12, .99, .76)
    return rows


def fabric(h, name, base):
    if name.startswith('bow_outer_'):
        return base, 'shrine'
    return kit.fabric(h.kind, name, base)


def finish(h):
    if h.form in ('reimu', 'reimu_face', 'reimu_deibu'):
        side_locks.bed(h)
    lower_ribbon(h)


def lower_ribbon(h):
    """Lower the ribbon as one piece: the inside of the knot follows the receding crown and the loose ends ease back out."""
    drop, level, inset, width, length = RIBBON_SEAT[h.form]
    for name in h.parts:
        if not name.startswith('bow_'):
            continue
        for tri in h.parts[name]:
            for i, (x, y, z, *rest) in enumerate(tri):
                root = max(0, 1-abs(x)/width)
                fold = min(1, max(0, (y-level)/length+.45))
                tail = min(1, max(0, (level-y)/length)) if name.startswith('bow_tail_') else 0
                tri[i] = (x, y-drop*(1-.82*tail), z-inset*root*fold*1.55, *rest)
