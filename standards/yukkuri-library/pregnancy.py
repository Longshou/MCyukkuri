"""The pregnant body offline, as the game draws it: the twin of pose/Belly.java, both on one table.

`<py> standards/yukkuri-library/pregnancy.py --write` reads the modelled body (body-standard/features/pregnant-body/: the ordinary one with the rings and
columns cut into it and the same body at full term, in the same vertex names, and the pose of the head and the locks) and writes yukkuri_presentation/pregnancy.json and textures/entity/belly.png. The head with
everything on it moves as one piece; the skin under it goes over into the belly, every vertex straight from its ordinary to its full-term
place. Points are model units in the frame of the root bone, an n x 3 array. `layer` says what they belong to: SKIN the body surface, FACE
a face card, WORN hair, locks and headgear, MARK the mark on the rear."""
from pathlib import Path
import argparse
import json
import sys

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
TABLE = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/pregnancy.json'
PICTURE = ROOT/'src/main/resources/assets/mcyukkuri/textures/entity/belly.png'
SOURCE = Path(__file__).resolve().parent/'body-standard/features/pregnant-body'
SKIN, FACE, WORN, MARK = range(4)
COLUMNS = ['f4', 'f5', 'f6', 'f7', 'b0', 'b1', 'b2', 'b3']      # one side, from the front round to the back
RINGS = 11
PAINT = np.array([[176, 128], [80, 80]])                         # that corner: its place and its size in pixels
HEAD = 7                                                         # from this ring up the skin is the head
LOCKS = dict(lock='reimu', braid='marisa')                         # the model each kind of lock was posed on, its right one
NAVEL = 200                                                       # the navel is the paint darker than this
HANGING = ['house_marisa', 'patchouli']                          # their locks lie better the way they hang
STANDARD = dict(half=6.4, height=9.6, front=4.83, back=5.9)


# ------------------------------------------------------------------ the export
def _body(name):
    model = json.loads((SOURCE/'body.bbmodel').read_text(encoding='utf-8'))
    return next(e for e in model['elements'] if e['name'] == name)


def export():
    pose = json.loads((SOURCE/'pose.json').read_text(encoding='utf-8'))
    rest, full = _body('body_ordinary'), _body('body_full')
    rnd = lambda values: [round(float(x), 4) for x in values]
    rings = []
    for r in range(RINGS):
        rings.append(dict(rest=[rnd(rest['vertices'][f'r{r}{c}']) for c in COLUMNS], full=[rnd(full['vertices'][f'r{r}{c}']) for c in COLUMNS]))
    uv = {k: v for face in full['faces'].values() for k, v in face['uv'].items() if v[0] > 170}
    # The modelled body has the paint in a free corner of the skin's sheet; the game has it as a texture of its own.
    paint = [[rnd((np.array(uv[f'r{r}{c}'])-PAINT[0])/PAINT[1]) for c in COLUMNS[:4]] for r in range(RINGS) if all(f'r{r}{c}' in uv for c in COLUMNS[:4])]
    # The birth opening is where the navel is painted: the middle of it on the front of the ordinary body.
    picture = np.array(Image.open(SOURCE/'belly.png').convert('RGBA')); dark = np.where((picture[..., 3] > 0) & (picture[..., 0] < NAVEL))[0]
    at = (dark.min()+dark.max()+1)/2/PAINT[1][1]
    up = next(r for r in range(len(paint)-1) if paint[r][0][1] >= at >= paint[r+1][0][1]); s = (paint[up][0][1]-at)/(paint[up][0][1]-paint[up+1][0][1])
    low, high = np.array(rest['vertices'][f'r{up}f4']), np.array(rest['vertices'][f'r{up+1}f4'])
    navel = rnd(((1-s)*low+s*high)*[0, 1, 1])
    head, holds = pose['head'], {}
    for kind, model in LOCKS.items():
        joints = [turns for bone, turns in pose['guard'][model].items() if bone.startswith('hand_right')]
        holds[kind] = {amount: [turns[amount] for turns in joints] for amount in joints[0]}
    out = dict(format=1, head=dict(grow=head['scale'], lift=head['lift'], tilt=head['look_up'], pivot=head['pivot'][1:]), rings=rings, paint=paint, navel=navel,
               holds=holds, hanging=HANGING)
    text = json.dumps(out, separators=(',', ':'), ensure_ascii=False)
    return text.replace('{"rest"', '\n{"rest"').replace('"paint"', '\n"paint"').replace('"navel"', '\n"navel"').replace('"holds"', '\n"holds"')+'\n'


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


    def grown(self, belly):
        """How much the head and what it wears have grown."""
        return 1+(self.grow-1)*np.clip(belly, 0, 1)

    def reaches(self, belly):
        """How far the belly reaches past half the ordinary width at its farthest, in front."""
        return self.reach*np.clip(belly, 0, 1)

    def height(self, belly):
        """How high the head is."""
        top = self.size[1]*STANDARD['height']
        return top+(self.head@[0, top, 0, 1]-[0, top, 0, 0])[1]*np.clip(belly, 0, 1)

    def page(self):
        """The numbers of this form for `swell` in a page (JS)."""
        move = self.full-self.rest; rnd = lambda values: np.round(values, 4).tolist()
        return dict(rest=rnd(self.rest), move=rnd(move), inner=rnd(move[:, 1:-1].mean(axis=1)), share=rnd(self.share), head=rnd(self.head[:3].ravel()), press=rnd(PRESS*self.lift))


PRESS, ROUND, MARK_OFF, MARK_GROW = .12, .035, .03, .1            # pose/Belly.java has the same

# swell_posed for one point in a page: S is Shape.page(), root and its inverse are 3 x 4 rows.
JS = f'''const clamp01=v=>Math.min(1,Math.max(0,v));
function invert(m){{const [a,b,c,x,d,e,f,y,g,h,i,z]=m,A=e*i-f*h,B=f*g-d*i,C=d*h-e*g,D=a*A+b*B+c*C,
  r=[A,c*h-b*i,b*f-c*e,B,a*i-c*g,c*d-a*f,C,b*g-a*h,a*e-b*d].map(v=>v/D);
  return [r[0],r[1],r[2],-(r[0]*x+r[1]*y+r[2]*z),r[3],r[4],r[5],-(r[3]*x+r[4]*y+r[5]*z),r[6],r[7],r[8],-(r[6]*x+r[7]*y+r[8]*z)];}}
function apply(m,x,y,z){{return [m[0]*x+m[1]*y+m[2]*z+m[3],m[4]*x+m[5]*y+m[6]*z+m[7],m[8]*x+m[9]*y+m[10]*z+m[11]];}}
function bellyWay(S,x,y,z){{const H=S.rest;if(y>=H[{HEAD}][0][1]){{const p=apply(S.head,x,y,z);return [p[0]-x,p[1]-y,p[2]-z,1];}}
  let r=0;while(r<{HEAD-1}&&y>=H[r+1][0][1])r++;const low=H[r][0][1],s=clamp01((y-low)/(H[r+1][0][1]-low)),wide=Math.abs(x),between=(a,b,q)=>a.map((v,k)=>v+(b[k]-v)*q),at=(T,c)=>between(T[r][c],T[r+1][c],s);
  for(let c=1,a=at(H,0);;c++){{const b=at(H,c);if(wide*b[2]-z*b[0]<0&&c<H[r].length-1){{a=b;continue;}}
    const ex=b[0]-a[0],ez=b[2]-a[2],cross=wide*ez-z*ex,far=Math.abs(cross)>1e-9?(a[0]*ez-a[2]*ex)/cross:Infinity;
    const q=isFinite(far)?clamp01(Math.abs(ex)>Math.abs(ez)?(wide*far-a[0])/ex:(z*far-a[2])/ez):0,depth=far>0?Math.min(1,1/far):1;
    const m=between(at(S.move,c-1),at(S.move,c),q),i=between(S.inner[r],S.inner[r+1],s);
    return [(x<0?-1:1)*m[0]*depth,i[1]+(m[1]-i[1])*depth,i[2]+(m[2]-i[2])*depth,S.share[r]+(S.share[r+1]-S.share[r])*s];}}}}
function swell(S,root,back,px,py,pz,rx,ry,rz,b,c,layer){{if(b<=0)return [px,py,pz];
  const [x,y,z]=apply(back,px,py,pz),t=Math.min(1,b),press=S.press*t*c,worn=apply(S.head,x,y,z);let o;
  if(layer==={SKIN}){{const w=bellyWay(S,rx,ry,rz),d=[x-rx,y-ry,z-rz],h=S.head,a=t*w[3],round=1+{ROUND}*c*t*(1-w[3]);
    o=[(x+t*w[0]+a*(h[0]-1)*d[0])*round,y+t*w[1]+a*((h[5]-1)*d[1]+h[6]*d[2])-press*w[3],(z+t*w[2]+a*(h[9]*d[1]+(h[10]-1)*d[2]))*round];}}
  else if(layer==={MARK}){{const w=bellyWay(S,0,ry,rz);o=[x*(1+{MARK_GROW}*t),y+t*w[1]-press*w[3],z+t*(w[2]+{MARK_OFF})];}}
  else o=[x+t*(worn[0]-x),y+t*(worn[1]-y)-press,z+t*(worn[2]-z)];
  const p=apply(root,...o);p[1]=Math.max(p[1],Math.min(py,0));return p;}}'''


def main():
    ap = argparse.ArgumentParser(description=__doc__); ap.add_argument('--write', action='store_true'); ap.add_argument('--check', action='store_true')
    args = ap.parse_args(); text = export()
    paint = Image.new('RGBA', tuple(PAINT[1])); paint.paste(Image.open(SOURCE/'belly.png').convert('RGBA'))
    if args.write:
        paint.save(PICTURE, optimize=True)
        TABLE.write_text(text, encoding='utf-8', newline='\n'); print(TABLE.relative_to(ROOT), len(text))
    elif args.check and (TABLE.read_text(encoding='utf-8') != text or paint.tobytes() != Image.open(PICTURE).convert('RGBA').tobytes()):
        sys.exit('The pregnant body of the game is not the modelled one; run --write')


if __name__ == '__main__':
    main()
