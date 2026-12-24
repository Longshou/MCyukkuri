"""The many-haired Reimu, plain and fat: the standard Reimu's hair, but her sideburns are tied short and burst open to the sides.

After the comic M04 (wiki/art-references), page 5: the hair behind the band is narrow at first, quickly wide and plump, and ends
in five soft points."""
import math

import kit
import reimu

PALETTE, TONE, FRINGE_TONES = reimu.PALETTE, reimu.TONE, reimu.FRINGE_TONES
headwear, fabric, finish = reimu.headwear, reimu.fabric, reimu.finish

# One tuft on the +X side. The lock at the temple runs down into a small tube at the height of the eyes, behind it the hair
# bursts open. Middle of the tube, how far the tuft hangs below the level in degrees, where its strands begin behind that middle.
TUBE, DROOP, ROOT = (7.7, 5.4, -3.2), 14, .45
# Rings of the tube, Reimu's own made small: place along the tuft, half width, half height, colour, weave.
RINGS = (0, .72, .34, (217, 39, 50), 'cuff'), (.44, .84, .14, (255, 245, 223), 'trim'), (-.44, .84, .14, (255, 245, 223), 'trim')
# Its strands: degrees up from the droop, degrees to the front, length, half width. Five make the outline, the last fills the front.
STRANDS = ((58, -6, 2.6, .92), (27, 8, 3.3, 1.05), (-4, -8, 3.7, 1.12), (-35, 8, 3.1, 1.05), (-64, -4, 2.4, .85), (2, 34, 2.7, .9))
# A strand from its tip to its root, as shares of its length and width: a blunt point, plump in the middle, narrow at the tube.
LEAF = (1, .32), (.87, .44), (.52, 1), (.16, .66), (0, .45)
# The lock from the temple into the tube: height, x, z, half width, half depth.
TEMPLE = (4.95, 7.15, -3.1, .45, .6), (6.0, 7.05, -3.0, .6, .8), (7.2, 6.7, -2.8, .75, 1.05), (8.6, 5.6, -2.4, .8, 1.0)
# How far the light on the root reaches along each hair of a strand, in eighths of its length.
LIGHT = 2, 4, 3, 5, 3, 4, 2, 3


def crown(h):
    """The standard Reimu's cap in one shell."""
    h.lock('cap', [(8.62, 0, .1, 6.18, 4.8), (9.4, 0, .1, 5.75, 4.78), (9.85, 0, .06, 5.3, 4.75), (10.2, 0, -.03, 4.3, 4.6),
                   (10.45, 0, -.1, 3.65, 4.3), (10.61, 0, -.3, 2.7, 3.9)], corner=(.9, .86))
    rows = [p for tri in h.parts.pop('cap') for p in tri]
    h.cover('cap', rows, h.swatch(kit.swatch(tuple(bytes.fromhex(PALETTE[2])), 'strand')))
    h.split('cap', h.slots('wasa_scalp_', 'wasa_crown_', 'wasa_fringe_', 'wasa_rear_spray_'))


def hang(h, pitch=0, yaw=0):
    """Take what was built hanging straight down from the origin to the tube: down becomes outwards, turned up by the pitch and
    to the front by the yaw."""
    a, b = math.radians(90-DROOP+pitch), math.radians(yaw)
    for tri in h.parts.pop('loose'):
        turned = []
        for x, y, z, *uv in tri:
            out, up = x*math.cos(a)-y*math.sin(a), x*math.sin(a)+y*math.cos(a)
            turned.append((TUBE[0]+out*math.cos(b)+z*math.sin(b), TUBE[1]+up, TUBE[2]+z*math.cos(b)-out*math.sin(b), *uv))
        h.parts['tuft'].append(turned)


def brush(i):
    """Hair of a strand: a shade lighter than the side hair behind it, with light on its root in streaks of uneven length."""
    def paint(x, y):
        x, y = x//2, y//2
        light = LIGHT[(x+3*i)%8]-y
        return bytes.fromhex(PALETTE[TONE+1+max(0, min(2, light))-(x in (0, 5))-(y == 7)+(x in (2, 3) and y in (4, 5))])
    return kit.weave(paint)


def tufts(h):
    """The tied sideburns: a short lock at the temple, a small red-white tube and behind it a plump brush of thick strands."""
    for i, (pitch, yaw, length, half) in enumerate(STRANDS):
        h.lock('loose', [(-ROOT-length*t, 0, 0, half*w, half*w*.85) for t, w in LEAF], texture=brush(i))
        hang(h, pitch, yaw)
    for y, width, height, colour, weave in RINGS:
        ring = kit.bevel([(*p, 0, 0) for p in kit.block(0, y, 0, width, height, width)], .2, 1, 1)
        h.cover('loose', ring, h.swatch(kit.swatch(colour, weave)))
    hang(h)
    h.lock('tuft', TEMPLE)
    tuft = h.parts.pop('tuft')
    for s, side in ((-1, 'left'), (1, 'right')):
        slots = h.slots('wasa_'+side+'_')
        h.parts['tuft'] = [[(s*p[0], *p[1:]) for p in tri[::s]] for tri in tuft]
        h.split('tuft', slots)
        h.rigid.update(slots)


def cut(h):
    reimu.fringe(h)
    reimu.side_hair(h)
    reimu.back_hair(h)
    crown(h)
    tufts(h)
