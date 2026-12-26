"""Draft: the ripe stalk and its fruit from the last seconds until it has sprung back, on the geometry the game draws (art/props/family-life/stem_growth.py).

`present` is today's: a stiff stalk, still fruit, the twig gone with the fruit. `heavy` is the new acting (acting.json, "stem"): the fruit weigh the stalk
down, sway, one after the other trembles, slips and lets go, and the stalk springs up. Model units, she at growth 1, ticks from the first release on."""
import math
from pathlib import Path
import sys

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'art/props/family-life'))
from fit_stem import hang_offset  # noqa: E402
import stem_growth as G  # noqa: E402

SEGMENTS = 10       # FamilyRenderer.PEDICEL_SEGMENTS
DROP = math.radians(float(G.read(ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/family.json')['pedicelDropDegrees']))


def smooth(q): q = min(1., max(0., q)); return q*q*(3-2*q)


class Stalk:
    def __init__(self, mother, kids, sizes, acting):
        self.g, self.mother, self.kids, self.sizes, self.a, self.n = G.Growth(), mother, kids, sizes, acting, len(kids)
        self.line, self.radii, self.along = self.g.line(self.n, mother); self.total = float(self.along[-1])
        self.sockets = self.g.sockets(self.n, mother); self.share = [G.fraction(self.line, self.along, s) for s in self.sockets]
        self.off = [np.asarray(hang_offset(self.g.recipe, self.n, i), float) for i in range(self.n)]
        self.let_go = [i*acting['apart'] for i in range(self.n)]; self.bends = self._bends()

    def heavy(self, t): return smooth((t-self.a['from'])/(self.a['ripe']-self.a['from']))

    def _bends(self):
        """How far the stalk hangs down (degrees at its tip) at every quarter tick: a spring under the weight of what still hangs on it."""
        a = self.a; w = 2*math.pi*a['spring_hz']/20; angle = speed = 0.; out = {}; step = .25; t = a['from']
        whole = sum(u*u for u in self.share)
        while t < a['until']+1:
            load = a['bend']*self.heavy(t)*sum(u*u for u, end in zip(self.share, self.let_go) if t < end)/whole
            speed += (-w*w*(angle-load)-2*a['damping']*w*speed)*step; angle += speed*step; out[round(t/step)] = angle; t += step
        return out

    def bend(self, t): return self.bends.get(round(max(t, self.a['from'])/.25), 0.)

    def bent(self, degrees):
        root = self.line[0]; return G.wilt(root, self.line-root, self.along, self.total, self.radii, math.radians(degrees), math.radians(80))

    def twig(self, socket, i, down, length, grown=1.):
        """Path of a pedicel and the point it ends in (FamilyRenderer.renderStem): outward and a little down, then into the drop."""
        off = self.off[i]*grown; hang = socket+off; head = hang+down*length; reach = float(np.hypot(off[0], off[2])); way = off/max(1e-9, reach)
        leave = way*math.cos(DROP)-np.array([0, math.sin(DROP), 0]); p1, p2 = socket+leave*reach*.75, head-down*length*.6
        t = np.linspace(0, 1, SEGMENTS+1)[:, None]; return (1-t)**3*socket+3*(1-t)**2*t*p1+3*(1-t)*t*t*p2+t**3*head, head

    def width(self, i, socket):
        """Radii of a pedicel at its two ends (FamilyRenderer.pedicelRadii)."""
        r = min(.0075*16, self.g.radius(self.n, (i+.5)/self.n)*.6); s = self.g.radius(self.n, self.share[i]); return max(r*1.15, s*.55), max(r*.72, s/3)

    def fruit(self, i, p, t, new):
        """Where this one hangs: size, the direction of its twig, and how long that is."""
        size = self.g.fruit(p, self.n, i, self.sizes[i]); length = self.g.pendant()+self.g.hang_clear(self.kids[i], size)-self.g.anchor(self.kids[i], size)[1]
        if not new: return size, np.array([0., -1, 0]), length
        a, end = self.a, self.let_go[i]; shake = smooth((t-end+a['tremble'])/4) if t >= end-a['tremble'] else 0.
        swing = a['sway']*smooth((t-a['from'])/30)*(1-.8*shake); turn = 2*math.pi*(t/a['sway_ticks']+.07*i)
        fore, side = swing*math.sin(turn), .55*swing*math.sin(turn*.63+.4*i)
        for k, gone in enumerate(self.let_go):       # the others bob when one has let go
            if k != i and t > gone: fore += a['bob']*math.exp(-(t-gone)/14)*math.sin(2*math.pi*(t-gone)/13)
        side += a['shake']*shake*math.sin(2*math.pi*a['shake_hz']*t/20)
        d = np.array([math.radians(side), -1, -math.radians(fore)]); slip = smooth((t-end+a['slip'])/a['slip']) if t > end-a['slip'] else 0.
        return size, d/np.linalg.norm(d), length*(1+a['stretch']*self.heavy(t)+a['slip_far']*slip*slip)

    def at(self, t, new, end):
        """Tubes and hanging fruit at this tick; `end`: when the stalk itself is gone."""
        if t >= end: return [], []
        p = min(1, 1+t/self.a['term']); tubes, fruit = [], []; green = 6
        shiver = self.a['shiver']*sum(math.sin(2*math.pi*self.a['shake_hz']*t/20) for g in self.let_go if new and g-self.a['tremble'] < t < g)
        line = self.bent(self.bend(t)+shiver) if new else self.line
        tubes.append(dict(points=line.tolist(), radii=self.radii.tolist(), colour=green))
        for i in range(self.n):
            socket = G.point_at(line, self.along, self.share[i]*self.total); wide = self.width(i, socket)
            gone = t-(self.let_go[i] if new else i*8)
            if gone >= 0:
                if not new: continue
                # The twig stays: it jumps up and curls in a little.
                q = 1-math.exp(-gone/3)*math.cos(gone*.9); down = np.array([0., -1, 0]); path, _ = self.twig(socket, i, down, self.g.pendant()*(1.1-.62*q)); thin = .8
            else:
                size, down, length = self.fruit(i, p, t, new); path, head = self.twig(socket, i, down, length); thin = 1
                anchor = self.g.anchor(self.kids[i], size); turn = [math.degrees(math.atan2(-down[2], -down[1])), math.degrees(math.atan2(down[0], -down[1]))]
                fruit.append(dict(i=i, size=size, head=head, anchor=anchor, turn=turn, heavy=self.heavy(t) if new else 0.))
            tubes.append(dict(points=path.tolist(), radii=np.linspace(wide[0], wide[1]*thin, SEGMENTS+1).tolist(), colour=green))
        return tubes, fruit
