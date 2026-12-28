"""The drawn green parts of a stalk (client/FamilyRenderer draws the same from the same data): flat facets in the tones of
stem.json `material.tones`, light above and dark below, thicker lighter knots, two leaves, a tendril, a green cap on each child."""
import math
import numpy as np

SIDES = 6
TONES = ['deep', 'shadow', 'base', 'light', 'gleam', 'knot']
DEEP, SHADOW, BASE, LIGHT, GLEAM, KNOT = range(6)
BAND = [BASE, SHADOW, BASE, LIGHT, GLEAM, LIGHT]  # the facets from her right round below (1) and over the top (4)
LEAF = [(0, .1), (.14, .16), (.4, 1), (.7, .78), (1, 0)]  # how wide a leaf is along its rib


def grain(ring, facet):
    return ((ring*73856093) ^ (facet*19349663)) >> 3


def tone(ring, facet, knot):
    band = BAND[facet]
    if knot:
        return BASE if band == SHADOW else KNOT
    if band == GLEAM:
        return GLEAM if grain(ring, 11) % 3 else LIGHT
    r = grain(ring, facet) % 7
    return band-1 if r == 0 else min(LIGHT, band+1) if r == 1 else band


class Mesh:
    """Triangles as the previews' rasterizer takes them; the tone is a place in a palette texture."""
    def __init__(self):
        self.v = []

    def tri(self, a, b, c, col, n):
        flat = np.cross(b-a, c-a)
        if np.linalg.norm(flat) < 1e-9:
            return
        flat = flat/np.linalg.norm(flat)
        if np.dot(flat, n) < 0:
            b, c, flat = c, b, -flat
        for p in (a, b, c):
            self.v.extend([*p, (col+.5)/len(TONES), .5, *flat])

    def quad(self, a, b, c, d, col, n):
        self.tri(a, b, c, col, n); self.tri(a, c, d, col, n)

    def sheet(self, a, b, c, d, col):
        """Seen from both sides."""
        n = np.cross(c-a, d-b)
        self.quad(a, b, c, d, col, n); self.quad(a, b, c, d, max(DEEP, col-1), -n)


def tube(m, points, radii, knots=()):
    P = np.asarray(points, float); n = len(P)
    T = np.array([P[min(n-1, i+1)]-P[max(0, i-1)] for i in range(n)]); T /= np.maximum(1e-9, np.linalg.norm(T, axis=1))[:, None]
    u = np.array([1., 0, 0]) if abs(T[0][0]) < .9 else np.array([0, 0, 1.])
    rings, dirs = [], []
    for i in range(n):
        u = u-T[i]*np.dot(u, T[i]); u /= np.linalg.norm(u); v = np.cross(T[i], u)
        d = [u*math.cos(x)+v*math.sin(x) for x in np.arange(SIDES)*2*math.pi/SIDES]
        dirs.append(d); rings.append([P[i]+radii[i]*q for q in d])
    for i in range(1, n):
        for j in range(SIDES):
            k = (j+1) % SIDES
            m.quad(rings[i-1][j], rings[i][j], rings[i][k], rings[i-1][k], tone(i, j, i in knots), dirs[i][j]+dirs[i][k])
    for e, r, d in ((P[-1], rings[-1], T[-1]), (P[0], rings[0], -T[0])):
        for j in range(SIDES):
            m.tri(e, r[j], r[(j+1) % SIDES], LIGHT, d)


def bezier(p0, p1, p2, p3, n):
    t = np.linspace(0, 1, n+1)[:, None]; s = 1-t
    return s**3*p0+3*s*s*t*p1+3*s*t*t*p2+t**3*p3


def leaf(m, at, data, grown):
    out = np.array([data['side']*data['out'][0], 0, -data['out'][1]], float); out /= np.linalg.norm(out)
    up = np.array([0, 1., 0]); across = np.cross(out, up); size = grown*data['length']; wide = grown*data['width']/2
    p, last, rib = np.array(at, float), 0, []
    for t, w in LEAF:
        a = math.radians(data['rise']-data['droop']*t); p = p+(t-last)*size*(math.cos(a)*out+math.sin(a)*up); last = t
        rib.append((p, p-across*w*wide+up*w*wide*.35, p+across*w*wide+up*w*wide*.35))
    for k in range(1, len(rib)):
        (a, a0, a1), (b, b0, b1) = rib[k-1], rib[k]
        m.sheet(a, b, b0, a0, LIGHT if k == 2 else BASE); m.sheet(a, a1, b1, b, GLEAM if k == 2 else LIGHT)


def tendril(m, at, data, grown):
    out = np.array([data['side']*data['out'][0], 0, -data['out'][1]], float); out /= np.linalg.norm(out)
    p, a, path = np.array(at, float), math.radians(data['rise']), []
    path.append(p.copy())
    for k in range(12):
        p = p+grown*data['size']*(.36 if k < 4 else .3*.86**(k-4))*(math.cos(a)*out+np.array([0, math.sin(a), 0])); path.append(p.copy())
        a += .05 if k < 4 else -.85
    tube(m, path, np.linspace(*data['radius'], len(path)))


def cap(m, top, wide, turn, sepals):
    """Leaflets lying on the child's crown, their points hanging over it."""
    for k in range(sepals):
        a = turn+k*2*math.pi/sepals; out = np.array([math.cos(a), 0, math.sin(a)]); across = np.array([-out[2], 0, out[0]])
        mid = top+out*wide*.5+[0, .03, 0]
        m.sheet(top+np.array([0, .05, 0]), mid+across*wide*.3, top+out*wide-np.array([0, wide*.45, 0]), mid-across*wide*.3, LIGHT if k % 2 else BASE)
