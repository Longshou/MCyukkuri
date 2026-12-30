"""Measure the draft locks (build.py) at rest and in motion, in the poses the game draws (its hair simulation included).

check.py [today|new ...] [scale], the scale of a young body (.2 a baby); depths are in units of the body itself. Per clip: deepest lock vertex in the skin, in the ribbon and in the other lock, lowest lock vertex and
the share of the temple behind the root that no hair covers, seen from the side, 3/4 and behind. Static: pieces that share a
plane, and hair that leaves the sleeve.
"""
from base64 import b64decode
from concurrent.futures import ThreadPoolExecutor
from itertools import combinations
import json
import math
import subprocess
import sys

import numpy

import build
import locks

# The ordinary life of a lock: clip, world motion, seconds.
PLAYS = (('idle', None, 1), ('hop', 'hop', 2.4), ('rump_dance', None, 2.4), ('side_bend', None, 2.36), ('mood_flutter', None, 2),
         ('waddle', 'walk', 3), ('idle', 'turn', 3.4), ('puff', None, 2.8), ('joy_jump', None, 1.6), ('water_flail', None, 1.6))
FPS = 20   # as the films of the page


def planes():
    """Pairs of pieces with faces on one plane that overlap there, and hair of the brush that comes out of the sleeve above its frill."""
    strands = [(part, locks.dense(rows)) for part, rows, _ in locks.strands()]
    pieces = [(f'{part} {i}', locks.sweep(rows, (0, 0))) for i, (part, rows) in enumerate(strands)]
    pieces += [(part, faces((0, 0))) for part, _, faces in locks.sleeve() if part != 'cuff_hem']
    hem = next(list(faces((0, 0))) for part, _, faces in locks.sleeve() if part == 'cuff_hem')
    pieces += [(f'frill {k//12}', hem[k:k+12]) for k in range(0, len(hem), 12)]
    faces = [(name, numpy.array([[p[:3] for p in tri] for tri in triangles])) for name, triangles in pieces]
    found = []
    for (one, a), (two, b) in combinations(faces, 2):
        if (a.max((0, 1)) < b.min((0, 1))).any() or (b.max((0, 1)) < a.min((0, 1))).any():
            continue
        for tri in a:
            n = numpy.cross(tri[1]-tri[0], tri[2]-tri[0])
            n /= numpy.linalg.norm(n)
            for other in b[(numpy.abs((b-tri[0]) @ n) < .012).all(1)]:
                axes = [numpy.cross(n, e) for t in (tri, other) for e in (t[1]-t[0], t[2]-t[1], t[0]-t[2])]
                if all(min((tri @ x).max(), (other @ x).max())-max((tri @ x).min(), (other @ x).min()) > .02*numpy.linalg.norm(x) for x in axes):
                    found.append(f'{one} and {two} share a plane at '+','.join(f'{v:.2f}' for v in other.mean(0)))
    wide, deep = locks.SLEEVE[0][1:]
    for i, (part, rows) in enumerate(strands):
        for y, x, z, w, d in rows:
            cx, cz = locks.axis(y)
            if part == 'lock_tip' and y > locks.HEM+.2 and (abs(x-cx)+w > wide or abs(z-cz)+d > deep):
                found.append(f'{part} {i} leaves the sleeve at {y}')
    return sorted(set(found))


def depth(points, triangles):
    """How deep each point lies in a set of closed surfaces, 0 outside (parity of a ray, nearest triangle by its plane and rim)."""
    a, b, c = (triangles[:, k] for k in range(3))
    ab, ac = b-a, c-a
    ray = numpy.array([1, .371390676354, .52911382])
    h = numpy.cross(ray, ac)
    det = (ab*h).sum(1)
    good = numpy.abs(det) > 1e-12
    a, ab, ac, h, det = a[good], ab[good], ac[good], h[good], det[good]
    s = points[:, None]-a
    u = (s*h).sum(2)/det
    q = numpy.cross(s, ab)
    v = (q*ray).sum(2)/det
    t = (q*ac).sum(2)/det
    inside = ((u >= 0) & (v >= 0) & (u+v <= 1) & (t > 1e-9)).sum(1) % 2 == 1
    if not inside.any():
        return 0., None
    p = points[inside][:, None]
    # distance to every triangle: its plane where the foot falls inside, else its three edges
    n = numpy.cross(ab, ac)
    n /= numpy.linalg.norm(n, axis=1)[:, None]
    s = p-a
    off = (s*n).sum(2)
    foot = s-off[..., None]*n
    d00, d01, d11 = (ab*ab).sum(1), (ab*ac).sum(1), (ac*ac).sum(1)
    d20, d21 = (foot*ab).sum(2), (foot*ac).sum(2)
    base = d00*d11-d01*d01
    v, w = (d11*d20-d01*d21)/base, (d00*d21-d01*d20)/base
    best = numpy.where((v >= 0) & (w >= 0) & (v+w <= 1), numpy.abs(off), numpy.inf)
    for start, edge in ((a, ab), (a, ac), (a+ab, ac-ab)):
        r = p-start
        k = numpy.clip((r*edge).sum(2)/(edge*edge).sum(1), 0, 1)
        best = numpy.minimum(best, numpy.linalg.norm(r-k[..., None]*edge, axis=2))
    near = best.min(1)
    return float(near.max()), points[inside][near.argmax()]


class Poser:
    """One Java pose process with one design in it."""

    def __init__(self, design, scale):
        self.scale = scale
        from pose_check import java_command
        assets = build.OUT/design/build.ASSETS
        self.process = subprocess.Popen(java_command()+['--serve'], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding='utf-8')
        revision = build.read(assets/'yukkuri_presentation/motion_corrections.json')['models'][build.MODEL]
        fit = build.read(assets/'yukkuri_presentation/placement_fit.json')['models'][build.MODEL]
        result = self.ask(op='register', model=build.read(assets/f'yukkuri/{build.MODEL}.json'), revision=revision, fit=fit)
        self.id, self.model = result['id'], result['model']

    def ask(self, **request):
        self.process.stdin.write(json.dumps(request)+'\n')
        self.process.stdin.flush()
        reply = json.loads(self.process.stdout.readline())
        if 'error' in reply:
            raise ValueError(reply['error'])
        return reply

    def rows(self, *prefixes, names=None):
        return numpy.concatenate([numpy.arange(0), *(numpy.arange(p['start'], p['start']+p['count']) for p in self.model['parts']
                                  if p['count'] and (p['name'] in names if names else p['name'].startswith(prefixes)))])

    def pose(self, clip, t, motion, clock):
        duration = self.model['clips'][clip]['duration'] if clip in self.model['clips'] else self.model['behavior_clips'][clip]['duration']
        extra = dict(motion=motion) if motion else {}
        out = self.ask(op='render', id=self.id, action=clip, time=t % duration, expression='neutral', scale=self.scale, clock=clock, adjustment=None, intensity=None, vertexFormat='float32le', **extra)
        return numpy.frombuffer(b64decode(out['vertices']), '<f4').reshape(-1, 8)[:, :3].astype(float)/self.scale

    def close(self):
        self.process.stdin.close()
        self.process.wait()


def temple(poser, rest):
    """Points of the skin behind the root of the lock at x > 0 as (vertex rows, shares), and the hair that can cover them."""
    rows = poser.rows('rounded_body_surface').reshape(-1, 3)
    n = 24
    shares = numpy.array([(i/n, j/n, 1-(i+j)/n) for i in range(n+1) for j in range(n+1-i)])
    points = numpy.einsum('pk,tkc->tpc', shares, rest[rows])
    t, p = numpy.nonzero((points[..., 0] > 3.5) & (points[..., 1] > 6.7) & (points[..., 1] < 8.7) & (points[..., 2] > -4.1) & (points[..., 2] < -2.0))
    pick = numpy.linspace(0, len(t)-1, min(160, len(t))).astype(int)
    hair = poser.rows('hair_', 'forehead_', 'bang_', 'side_hair_', 'rear_side_', 'tied_lock_').reshape(-1, 3)
    middle = rest[hair].mean(1)
    near = (middle[:, 0] > 3) & (middle[:, 1] > 5) & (middle[:, 2] < 1)
    return rows[t[pick]], shares[p[pick]], hair[near]


def bare(pose, rows, shares, hair):
    """The largest share of those points that a camera sees, of three cameras."""
    points = numpy.einsum('nk,nkc->nc', shares, pose[rows])
    a, b, c = (pose[hair][:, k] for k in range(3))
    ab, ac = b-a, c-a
    skin = pose[rows]
    outward = numpy.cross(skin[:, 1]-skin[:, 0], skin[:, 2]-skin[:, 0])
    seen = []
    for azimuth in (60, 90, 115):
        ray = numpy.array([math.sin(math.radians(azimuth)), .08, -math.cos(math.radians(azimuth))])
        h = numpy.cross(ray, ac)
        det = (ab*h).sum(1)
        good = numpy.abs(det) > 1e-9
        s = points[:, None]-a[good]
        u = (s*h[good]).sum(2)/det[good]
        q = numpy.cross(s, ab[good])
        v, t = (q*ray).sum(2)/det[good], (q*ac[good]).sum(2)/det[good]
        covered = ((u >= 0) & (v >= 0) & (u+v <= 1) & (t > 1e-6)).any(1)
        seen.append((~covered & (outward @ ray > 0)).mean())
    return max(seen)


def moving(design, plays, scale):
    poser = Poser(design, scale)
    behind = temple(poser, poser.pose('idle', 0, None, 0))
    sides = [poser.rows(names=[f'{part}_{s}' for part in locks.REPLACED]) for s in (-1, 1)]
    body, bow = poser.rows('rounded_body_surface'), poser.rows('bow_')
    report = []
    for clip, motion, seconds in plays:
        worst = dict(skin=(0, ''), ribbon=(0, ''), other=(0, ''), low=(9, ''), bare=(0, ''))
        for frame in range(round(seconds*FPS)):
            at = frame/FPS
            pose = poser.pose(clip, at, motion, at)
            if frame % 2 == 0 and (shown := float(bare(pose, *behind))) > worst['bare'][0]:
                worst['bare'] = shown, f'{at:.2f}s'
            corners = [numpy.unique(pose[rows].round(5), axis=0) for rows in sides]
            for k, points in enumerate(corners):
                for name, solid in (('skin', body), ('ribbon', bow), ('other', sides[1-k])):
                    triangles = pose[solid].reshape(-1, 3, 3)
                    low, high = triangles.min((0, 1)), triangles.max((0, 1))
                    near = points[((points > low) & (points < high)).all(1)]
                    if len(near):
                        d, where = depth(near, triangles)
                        if d > worst[name][0]:
                            worst[name] = d, f'{at:.2f}s '+','.join(f'{v:.1f}' for v in where)
                if points[:, 1].min() < worst['low'][0]:
                    worst['low'] = float(points[:, 1].min()), f'{at:.2f}s'
        report.append((clip+('~'+motion if motion else ''), worst))
    poser.close()
    return report


def main():
    scale = next((float(a) for a in sys.argv[1:] if a[0] in '.0123456789'), 1)
    designs = [a for a in sys.argv[1:] if a[0] not in '.0123456789'] or ['today', 'new']
    with ThreadPoolExecutor(4) as pool:
        moves = {(d, half): pool.submit(moving, d, PLAYS[half::2], scale) for d in designs for half in (0, 1)}
        for design in designs:
            if design == 'new':
                print('static:', *(planes() or ['clean']), sep='\n  ')
            print(design)
            for clip, worst in moves[design, 0].result()+moves[design, 1].result():
                print(f'  {clip:18}', '  '.join(f'{k} {v:.3f} {where}' for k, (v, where) in worst.items()))


if __name__ == '__main__':
    main()
