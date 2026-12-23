"""Myon: Alice's cut with blunter silver ends, and the black silk band with its side bow. Also the red-eyed form."""
import alice
import kit

PALETTE = ('94a0b1', 'b1bdce', 'cbd3df', 'dfe6ed', 'e9f0f6', 'f6fdff', 'ffffff')
TONE = 3
FRINGE_TONES = (3, 4, 3, 4, 3, 4, 3)


def fringe(h):
    alice.fringe(h, tip=.48, flare=.03)


back_hair, side_hair = alice.back_hair, alice.side_hair


def cut(h):
    fringe(h)
    back_hair(h)
    side_hair(h)


def headwear(h, name, rows):
    if name.startswith('alice_band_myon_bow_loop'):
        if name.endswith('_tip'):
            return [(x-.065, y-.26, z, *etc) for x, y, z, *etc in rows]
        return kit.pinch(rows, 4.56)
    return alice.headwear(h, name, rows)


def fabric(h, name, base):
    if name == 'alice_band_myon_bow_knot':
        return (85, 95, 109), 'silvery'
    if name.startswith(('alice_band_red', 'alice_band_myon_bow')):
        return base, 'silk'
    return kit.fabric(h.kind, name, base)
