"""Chen: tousled short hair falling smoothly along the cheek below the ears, and the green mob cap with its pale frill.
Also the long-tailed and round-tailed forms."""
import kit

PALETTE = ('4b302d', '653d34', '78483c', '845344', '96604e', 'ac7259', 'bf8663')
TONE = 3
FRINGE_TONES = (3, 4, 3, 3, 4, 3, 3)

FRINGE_POINTS = (-5.565, -3.715, -1.87, -.025, 1.82, 3.665, 5.51)
FRINGE_BOTTOMS = (6.05, 6.88, 6.21, 5.45, 6.76, 6.16, 5.83)
BACK = (3.51, 3.01, 3.45, 3.15, 3.34, 3.01, 3.56)


def fringe(h):
    kit.pointed_fringe(h, 'chen_bang_', FRINGE_POINTS, FRINGE_BOTTOMS, (.35, .76), .35, .095)


def back_hair(h):
    kit.falling_back(h, BACK, .19, (.36, .68, .73), lambda i: [f'chen_back_{k}_{i}' for k in ('lock', 'point', 'point_tip')])


def side_hair(h):
    """One falling contour from the ear to the nape. The cheek lock is separate because it also serves as a movable hand."""
    for s, side in ((-1, 'left'), (1, 'right')):
        name = 'chen_side_'+side
        h.lock(name, [(3.21, s*6.42, 1.16, .49, 3.38), (3.91, s*6.47, 1.22, .68, 3.92), (5.35, s*6.48, 1.24, .88, 3.94),
                      (6.75, s*6.32, 1.24, 1.02, 3.94), (8.12, s*5.95, 1.25, 1.04, 3.86), (9.51, s*5.18, 1.19, .91, 3.42)],
               texture=kit.weave(side_grain))
        h.split(name, [name, *(f'chen_ragged_side_{side}{i}' for i in range(4)), 'chen_crown_tuft_'+side])
        name = 'chen_side_lock_'+side
        slots = [name, *(f'chen_tuft_{side}{i}' for i in range(3))]
        h.lock(name, [(2.18, s*6.52, -3.18, .35, .45), (2.92, s*6.65, -3.24, .54, .62), (4.31, s*6.67, -3.32, .65, .72),
                      (6.08, s*6.55, -3.31, .79, .73), (7.58, s*6.17, -3.24, .88, .78), (9.11, s*5.42, -2.93, .88, .72)])
        h.split(name, slots)
        h.rigid.update(slots)


def side_grain(x, y):
    """A single low-contrast glint across the bob, broken by the partings."""
    u = (x+(y//6 if x < 8 else -y//7))%16
    shade = -7 if u in (0, 5, 12) else 4 if u in (2, 8, 9, 14) else 0
    if y in (5, 6) and u in (2, 3, 7, 8, 9, 14):
        shade += 14
    if y in (0, 1, 14, 15) or (y >= 11 and u in (4, 11)):
        shade -= 8
    return [c+shade for c in (128, 80, 66)]


# Rows of the cap hem from the inside of the frill up to the dark green edge under the crown.
HEM = ((101, 79, 52), (194, 177, 133), (255, 246, 212), (235, 217, 178), (26, 74, 37), (33, 99, 42), (45, 120, 48),
       (59, 147, 53), (80, 167, 59), (74, 157, 58))
# Outline of the hem and gathers per side. The short squared corners keep the ear bases outside the brim.
HEM_OUTLINE = ((-5.46, -4.05, 9), (5.46, -4.05, 1), (5.83, -3.68, 6), (5.83, 3.68, 1),
               (5.46, 4.05, 9), (-5.46, 4.05, 1), (-5.83, 3.68, 6), (-5.83, -3.68, 1))


def cap_hem(h):
    """The gathered hem, about one unit higher over the forehead than at the temples; the badge face stays clear."""
    u, v = h.swatch()
    for j, base in enumerate(HEM):
        for i in range(16):
            delta = (-23 if j < 4 else -7) if i in (0, 15) else 6 if i in (3, 4) else 0
            h.strip.putpixel((u+i, v+j), tuple(min(255, c+delta) for c in base)+(255,))
    loops = []
    for k, (x, z, count) in enumerate(HEM_OUTLINE):
        X, Z, _ = HEM_OUTLINE[(k+1)%len(HEM_OUTLINE)]
        for i in range(count):
            for t, pleat in ((0, 0), (.23, 1), (.77, 1)):
                r = (i+t)/count
                a, b = x+(X-x)*r, z+(Z-z)*r
                fall = .86*(a/5.83)**2+.07*(b/4.05)**2
                turn = (a/5.83)**4
                loops.append((t, [(a*scale, height, .21+b*scale) for scale, height in (
                    (.81, 9.02), (1.045+.038*pleat, 10.53-fall-.24*pleat), (1.005, 10.92-fall*.96), (1.03, 10.9-fall*.96),
                    (1.035, 11.09-fall*.86), (1.043+.013*pleat, 11.36+.34*turn), (.91, 11.55+.25*turn))]))

    def emit(coords, tex):
        h.parts['gather'].append([(*p, (u+.5+s)/256, (192+v+.5+t)/256) for p, (s, t) in zip(coords, tex)])
    for k, (t, left) in enumerate(loops):
        end, right = loops[(k+1)%len(loops)]
        s, r = 15*t, 15*(end or 1)
        for j, (lo, hi) in enumerate(((0, 0), (1, 3), (4, 4), (5, 6), (7, 9), (9, 9))):
            emit((left[j], left[j+1], right[j+1]), ((s, lo), (s, hi), (r, hi)))
            emit((left[j], right[j+1], right[j]), ((s, lo), (r, hi), (r, lo)))
        emit(((0, 9.02, .21), left[0], right[0]), ((5, 4),)*3)
        emit(((0, 11.55, .21), right[-1], left[-1]), ((5, 9),)*3)
    slots = [f'chen_hat_scallop_{i}' for i in range(9)]
    h.split('gather', slots)
    h.rigid.update(slots)


def cut(h):
    fringe(h)
    back_hair(h)
    side_hair(h)
    cap_hem(h)


def headwear(h, name, rows):
    """The soft crown of the cap swells over its hem."""
    if not kit.is_box(rows):
        return rows
    if name == 'chen_hat_rim':
        # Keep the badge mount on this block; it hides inside the gathers.
        return [(x*.84, y-.4, .21+(z-.21)*.84, *rest) for x, y, z, *rest in rows]
    if name in ('chen_hat_upper', 'chen_hat_top'):
        top = name.endswith('top')
        pad = [(x*(1.35 if top else 1.21)-(.31 if top else 0),
                (12.68 if y > 12.2 else 12.18) if top else (12.24 if y > 11.8 else 11.49),
                .37+(z-.37)*(1.36 if top else 1.175), *rest) for x, y, z, *rest in rows]
        return kit.bevel(pad, 1.28, .78 if top else .87, .8)
    return rows


def fabric(h, name, base):
    return ((86, 176, 66), 'cloth') if name == 'chen_hat_top' else kit.fabric(h.kind, name, base)
