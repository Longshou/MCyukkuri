"""Patchouli: a fan of five fringe groups with an off-centre part, long back hair and the frilled bonnet."""
import kit

PALETTE = ('402963', '553c85', '644793', '7051a1', '805fb0', '9474c3', 'ab8dd2')
TONE = 3
FRINGE_TONES = (3, 3, 4, 3, 3)

# left and right edge at the root, x and y of the tip, half width of the tip, front surface, columns of old hair panels.
FRINGE = ((-6.91, -4.52, -6.14, 6.24, .53, -5.19, 8), (-4.52, -.77, -2.94, 7.02, .89, -5.47, 13),
          (-.77, 1.73, .29, 7.18, .57, -5.70, 9), (1.73, 4.65, 3.26, 7.08, .76, -5.53, 10),
          (4.65, 6.93, 6.19, 6.28, .53, -5.23, 8))
BACK = (1.21, .71, 1.16, .85, 1.04, .71, 1.26)


def fringe(h):
    for i, (left, right, x, y, w, z, n) in enumerate(FRINGE):
        mid, width = (left+right)/2, (right-left)/2
        h.lock('fan', [(y, x, z+.56, w, .44), (y+.34, x, z+.54, w, .46), (y+.38, (x+mid)/2, z+.54, width*.76, .50),
                       (y+.68, (x+mid)/2, z+.55, width*.76, .52), (y+.72, mid, z+.58, width+.03, .58),
                       (8.86, mid, z+.63, width+.05, .59), (9.59, mid*.95, z+.87, width+.04, .63),
                       (10.19, mid*.89, z+1.19, width, .66)])
        slots = [f'patchouli_soft_fringe_{i}_{col}_{k}' for col in range(n) for k in range(3)]
        if 1 <= i <= 3:
            slots.append(f'patchouli_fringe_soft_sheen_{i-1}')
        h.split('fan', slots)


def back_hair(h):
    """The seven locks reach almost to the ground; the cheek curtains in front of them stay the live side hair."""
    kit.falling_back(h, BACK, .03, (.67, .85, .88), lambda i: [f'patchouli_{k}_{i}' for k in ('back_lock', 'long_back_hem')])


def cut(h):
    fringe(h)
    back_hair(h)


def headwear(h, name, rows):
    if kit.is_box(rows):
        if name.startswith('patchouli_bonnet_'):
            return kit.bevel(rows, .42, 1, 1)
        if 'frill' in name:
            return kit.bevel(rows, .13, .88, .78)
        if name.startswith(('patchouli_hat_ribbon', 'patchouli_terminal_')):
            return kit.bevel(rows, .12, .99, .76)
    return rows


def fabric(h, name, base):
    if name.startswith(('patchouli_bonnet_rim', 'patchouli_bonnet_corner_rim', 'patchouli_hat_ribbon')):
        return base, 'lavender'
    return kit.fabric(h.kind, name, base)


def grain_range(h, name):
    """Height range one swatch covers. The fine cheek pieces form one long lock: they share a phase instead of repeating
    the shine at every joint."""
    if name.startswith(('patchouli_cheek_', 'patchouli_lock_sheen')):
        return 0, 10
    if name.startswith('patchouli_crescent_'):
        return 10.35, 3.2
    return None
