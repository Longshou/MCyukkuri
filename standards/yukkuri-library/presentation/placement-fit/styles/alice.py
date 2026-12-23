"""Alice: a fringe of fine offset points, a layered bob and the lace-edged red hairband."""
import kit

PALETTE = ('ad9047', 'cfb85d', 'e6d46c', 'f6e67c', 'fff09a', 'fff8ac', 'fffbd0')
TONE = 3
FRINGE_TONES = (3, 4, 3, 4, 3, 4, 3)

# x and y of the seven points; the locks above them keep even spacing.
FRINGE_POINTS = (-5.88, -3.91, -1.745, -.135, 2.055, 3.96, 5.915)
FRINGE_BOTTOMS = (5.73, 6.72, 6.34, 6.01, 6.94, 6.56, 5.73)
FRINGE_TIP, FRINGE_FLARE = .35, .055
BACK = (2.17, 1.62, 1.95, 1.40, 1.95, 1.62, 2.17)
SIDE = ((-1.16, 3.61), (1.01, 3.18), (3.34, 3.51))  # z and bottom of the three curls of the bob


def fringe(h, tip=FRINGE_TIP, flare=FRINGE_FLARE):
    kit.pointed_fringe(h, 'alice_bang_', FRINGE_POINTS, FRINGE_BOTTOMS, (.37, .81), tip, flare, centre_point=True)


def back_hair(h):
    kit.falling_back(h, BACK, .11, (.36, .68, .73), lambda i: [f'alice_hair_back_{k}_{i}' for k in ('lock', 'hem', 'tip')])


def side_hair(h):
    w, depth = 7.93, 1.23
    for s, side in ((-1, 'left'), (1, 'right')):
        for j, (z, b) in enumerate(SIDE):
            h.lock(f'alice_hair_side_swell{j}_{side}', [
                (b, s*(w-.72), z+.12, .54, depth*.55), (b+.39, s*(w-.62), z+.09, .55, depth*.55),
                (b+.44, s*(w-.83), z, .88, depth*.87), (5.70, s*(w-.92), z, 1.05, depth),
                (7.11, s*(w-1.21), z, 1.22, depth), (8.75, s*(w-2.18), z*.9, 1.19, depth*.93)])


def cut(h):
    fringe(h)
    back_hair(h)
    side_hair(h)


def headwear(h, name, rows):
    """The band rests in a recess of the crown and carries two rows of lace; the live side locks narrow at their ends."""
    if name.startswith('alice_hair_cap_'):
        # Leave a recess under the headband as it rolls on the soft head.
        return [(x, y, z+.42*min(1, max(0, (y-8.75)*1.65))*max(0, -z-3.8), *etc) for x, y, z, *etc in rows]
    if name.startswith('alice_band_white_'):
        return [(x, y+.08, z-.13, *etc) for x, y, z, *etc in rows]
    if name.startswith('alice_lace_'):
        # Seat both rows in the band, including the high middle of the arch.
        high = min(kit.axes(rows)[2]) > -4
        offset = .045 if int(name.rsplit('_', 1)[1])%2 else -.025
        return [(x, y+offset-(.26 if high and abs(x) < 4.35 else .06 if high else 0), z-.145 if high else z+.115, *etc)
                for x, y, z, *etc in rows]
    if name.startswith(('alice_hair_front_tip', 'alice_hair_side_curl')):
        return kit.taper_end(rows)
    return rows


def fabric(h, name, base):
    return (base, 'alice') if name.startswith('alice_band_red_') else kit.fabric(h.kind, name, base)
