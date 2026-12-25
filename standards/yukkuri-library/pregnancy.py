"""The pregnant body offline, as the game draws it: the twin of pose/Belly.java, both on one table.

`<py> standards/yukkuri-library/pregnancy.py --write` reads the modelled body (drafts/pregnant-body/: the ordinary one with the rings and
columns cut into it and the same body at full term, in the same vertex names) and writes yukkuri_presentation/pregnancy.json. The head with
everything on it moves as one piece; the skin under it goes over into the belly, every vertex straight from its ordinary to its full-term
place. Points are model units in the frame of the root bone, an n x 3 array. `layer` says what they belong to: SKIN the body surface, FACE
a face card, WORN hair, locks and headgear, MARK the mark on the rear."""
from pathlib import Path
import argparse
import json
import sys

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
TABLE = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/pregnancy.json'
SOURCE = Path(__file__).resolve().parent/'drafts/pregnant-body'
SKIN, FACE, WORN, MARK = range(4)
COLUMNS = ['f4', 'f5', 'f6', 'f7', 'b0', 'b1', 'b2', 'b3']      # one side, from the front round to the back
RINGS = 11
PAINT = np.array([[176, 128], [80, 80]])                         # that corner: its place and its size in pixels
HEAD = 7                                                         # from this ring up the skin is the head
STANDARD = dict(half=6.4, height=9.6, front=4.83, back=5.9)


# ------------------------------------------------------------------ the export
def _body(path):
    model = json.loads(path.read_text(encoding='utf-8'))
    return next(e for e in model['elements'] if 'body_surface' in e['name'])


def _nearest(ring, point):
    """Where on the full-term skin a point lies over: ring and column as fractions (columns with the middle of front and back)."""
    best = None
    for v in np.arange(0, len(ring)-1+1e-9, .05):
        i = min(int(v), len(ring)-2)
        row = ring[i]+(ring[i+1]-ring[i])*(v-i)
        for c in range(len(row)-1):
            a, b = row[c], row[c+1]
            q = np.clip(np.dot(point-a, b-a)/max(1e-9, np.dot(b-a, b-a)), 0, 1)
            d = np.linalg.norm(point-a-(b-a)*q)
            if best is None or d < best[0]:
                best = d, v, c+q, point-a-(b-a)*q
    return best[1:]


def export():
    recipe = json.loads((SOURCE/'recipe.json').read_text(encoding='utf-8'))
    rest, full = _body(SOURCE/'body_ordinary.bbmodel'), _body(SOURCE/'body_full.bbmodel')
    rnd = lambda values: [round(float(x), 4) for x in values]
    rings = []
    for r in range(RINGS):
        rings.append(dict(rest=[rnd(rest['vertices'][f'r{r}{c}']) for c in COLUMNS], full=[rnd(full['vertices'][f'r{r}{c}']) for c in COLUMNS]))
    uv = {k: v for face in full['faces'].values() for k, v in face['uv'].items() if v[0] > 170}
    # The modelled body has the paint in a free corner of the skin's sheet; the game has it as a texture of its own.
    paint = [[rnd((np.array(uv[f'r{r}{c}'])-PAINT[0])/PAINT[1]) for c in COLUMNS[:4]] for r in range(RINGS) if all(f'r{r}{c}' in uv for c in COLUMNS[:4])]
    grid = np.array([_closed([v for v in ring['full']]) for ring in rings], float)
    holds = {}
    for name, hold in recipe['holds'].items():
        path = []
        for point in hold['path']:
            v, c, off = _nearest(grid, np.array(point, float))
            path.append(dict(ring=round(float(v), 3), column=round(float(c), 3), off=rnd(off)))
        holds[name] = path
    out = dict(format=1, head=recipe['head'], light=recipe['light'], rings=rings, paint=paint, holds=holds, birth=recipe['birth'])
    text = json.dumps(out, separators=(',', ':'), ensure_ascii=False)
    return text.replace('{"rest"', '\n{"rest"').replace('"paint"', '\n"paint"').replace('"holds"', '\n"holds"')+'\n'


def _closed(row):
    """A row of one side with the middle of the front and of the back."""
    a, z = np.array(row[0], float), np.array(row[-1], float)
    return [a*[0, 1, 1], *[np.array(p, float) for p in row], z*[0, 1, 1]]


# ------------------------------------------------------------------ the shape
class Shape:
    """The body of one form; `body` is its entry of body_geometry.json, None the standard body."""

    def __init__(self, table=None, body=None):
        t = table or json.loads(TABLE.read_text(encoding='utf-8'))
        if body is None:
            body = dict(bounds=[[-STANDARD['half'], STANDARD['half']], None, [-STANDARD['front'], STANDARD['back']]], height=STANDARD['height'])
        self.size = np.array([(body['bounds'][0][1]-body['bounds'][0][0])/2/STANDARD['half'], body['height']/STANDARD['height'],
                              -body['bounds'][2][0]/STANDARD['front'], body['bounds'][2][1]/STANDARD['back']])
        self.table = t
        self.rest = self._carried([_closed(r['rest']) for r in t['rings']])
        self.full = self._carried([_closed(r['full']) for r in t['rings']])
        h = t['head']
        self.grow, self.tilt = h['grow'], np.radians(h['tilt'])
        self.lift, self.pivot = h['lift']*self.size[1], np.array([0, h['pivot'][0]*self.size[1], h['pivot'][1]*self.size[3]])
        self.head = self._head()
        high = self.head[:3, :3]@self.rest[HEAD].T+self.head[:3, 3:]
        self.full[HEAD:] = self.rest[HEAD:]@self.head[:3, :3].T+self.head[:3, 3]
        self.share = np.minimum(1, self.full[:, :, 1].mean(axis=1)/high[1].mean())
        self.share[HEAD:] = 1
        self.reach = max(self.full[:, :, 0].max(), -self.full[:, :, 2].min())-self.size[0]*STANDARD['half']

    def _carried(self, rows):
        p = np.array(rows, float)
        return np.stack([p[..., 0]*self.size[0], p[..., 1]*self.size[1], p[..., 2]*np.where(p[..., 2] < 0, self.size[2], self.size[3])], axis=-1)

    def _head(self):
        c, s = np.cos(self.tilt), np.sin(self.tilt)
        turn = np.array([[1, 0, 0], [0, c, -s], [0, s, c]])*self.grow
        m = np.eye(4); m[:3, :3] = turn; m[:3, 3] = np.array([0, self.lift, 0])+self.grow*self.pivot-turn@self.pivot
        return m

    def crown(self, belly, squeeze=0.):
        """Rest place to drawn place of what the head wears."""
        m = np.eye(4)+(self.head-np.eye(4))*np.clip(belly, 0, 1)
        m[1, 3] -= self.press(belly, squeeze)
        return m

    def press(self, belly, squeeze):
        """How far bearing down presses the head into the belly."""
        return PRESS*self.lift*np.clip(belly, 0, 1)*squeeze

    def field(self, points):
        """For rest points: the way to their full-term place, and how much they go with the head."""
        p = np.asarray(points, float); y = p[:, 1]; heights = self.rest[:, 0, 1]
        i = np.clip(np.searchsorted(heights, y, 'right')-1, 0, HEAD-1); s = np.clip((y-heights[i])/(heights[i+1]-heights[i]), 0, 1)[:, None, None]
        rest = self.rest[i]*(1-s)+self.rest[i+1]*s
        move = (self.full-self.rest)[i]*(1-s)+(self.full-self.rest)[i+1]*s
        x, z = np.abs(p[:, 0]), p[:, 2]
        out, found = np.zeros_like(p), np.zeros(len(p), bool)
        inner = move[:, 1:-1].mean(axis=1)*[0, 1, 1]
        for c in range(rest.shape[1]-1):
            a, b = rest[:, c], rest[:, c+1]
            here = ~found & ((x*b[:, 2]-z*b[:, 0] >= 0) | (c == rest.shape[1]-2)); found |= here
            ex, ez = b[:, 0]-a[:, 0], b[:, 2]-a[:, 2]
            cross = x*ez-z*ex
            far = np.where(np.abs(cross) > 1e-9, (a[:, 0]*ez-a[:, 2]*ex)/np.where(np.abs(cross) > 1e-9, cross, 1), np.inf)   # surface = far * point
            q = np.clip(np.where(np.abs(ex) > np.abs(ez), (x*np.where(np.isfinite(far), far, 0)-a[:, 0])/np.where(np.abs(ex) > np.abs(ez), ex, 1),
                                 (z*np.where(np.isfinite(far), far, 0)-a[:, 2])/np.where(np.abs(ex) > np.abs(ez), 1, np.where(ez == 0, 1, ez))), 0, 1)[:, None]
            d = move[:, c]*(1-q)+move[:, c+1]*q
            depth = np.clip(np.where(far > 0, 1/np.maximum(far, 1e-9), 1), 0, 1)[:, None]
            out[here] = (inner*(1-depth)+d*depth)[here]
        out[:, 0] *= np.where(p[:, 0] < 0, -1, 1)
        head = y >= heights[HEAD]
        out[head] = (p@self.head[:3, :3].T+self.head[:3, 3]-p)[head]
        return out, np.where(head, 1, self.share[i]*(1-s[:, 0, 0])+self.share[i+1]*s[:, 0, 0])

    def swell(self, points, belly, squeeze=0., layer=SKIN, rest=None):
        """Points in the frame of the root bone on this belly; `rest` is where they are on the unposed body (default: there)."""
        q = np.asarray(points, float)
        if belly <= 0:
            return q.copy()
        rest = q if rest is None else np.asarray(rest, float)
        t = min(1., belly); layer = np.broadcast_to(layer, len(q)); m = self.crown(t, squeeze)
        worn = q@m[:3, :3].T+m[:3, 3]
        lin = (self.head[:3, :3]-np.eye(3))
        move, share = self.field(rest); share = share[:, None]
        skin = q+t*(move+share*((q-rest)@lin.T))
        skin[:, 1] -= self.press(t, squeeze)*share[:, 0]
        skin[:, [0, 2]] *= 1+ROUND*squeeze*t*(1-share)
        middle, _ = self.field(rest*[0, 1, 1])
        mark = q+t*middle+[0, 0, MARK_OFF*t]
        mark[:, 0] = q[:, 0]*(1+MARK_GROW*t)
        mark[:, 1] -= self.press(t, squeeze)*share[:, 0]
        return np.where((layer == SKIN)[:, None], skin, np.where((layer == MARK)[:, None], mark, worn))

    def swell_posed(self, points, root, belly, squeeze=0., layer=SKIN, rest=None):
        """`swell` for points posed by this root bone matrix (4 x 4); a leaning belly lies flat on the floor."""
        points, root = np.asarray(points, float), np.asarray(root, float)
        if belly <= 0:
            return points
        back = np.linalg.inv(root)
        out = self.swell(points@back[:3, :3].T+back[:3, 3], belly, squeeze, layer, rest)@root[:3, :3].T+root[:3, 3]
        out[:, 1] = np.maximum(out[:, 1], np.minimum(points[:, 1], 0))
        return out


PRESS, ROUND, MARK_OFF, MARK_GROW = .12, .035, .03, .1            # pose/Belly.java has the same


def main():
    ap = argparse.ArgumentParser(description=__doc__); ap.add_argument('--write', action='store_true'); ap.add_argument('--check', action='store_true')
    args = ap.parse_args(); text = export()
    if args.write:
        TABLE.write_text(text, encoding='utf-8', newline='\n'); print(TABLE.relative_to(ROOT), len(text))
    elif args.check and TABLE.read_text(encoding='utf-8') != text:
        sys.exit('pregnancy.json is not what the models give; run --write')


if __name__ == '__main__':
    main()
