"""Pictures of the squeezed body with its painted filling: the game's mesh, faces, squeeze curve and textures, drawn offline."""
from collections import OrderedDict
import json
import math
from pathlib import Path
import subprocess
import sys
import tempfile

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[5]
sys.path.insert(0, str(ROOT/'scripts'))
import pose_client

ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
NODE = 'node'
FILLING = {k: v['filling_palette'] for k, v in json.loads(
    (ASSETS/'yukkuri_presentation/hair_wounds.json').read_text(encoding='utf-8'))['models'].items()}


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


class Body:
    def __init__(self, model):
        self.id = model
        data = read(ASSETS/f'yukkuri/{model}.json')
        faces = read(ASSETS/'yukkuri_presentation/face_library.json')
        data['expression_patches'] = {**data['expression_patches'], **faces['models'][model]['expression_patches']}
        fit = read(ASSETS/'yukkuri_presentation/placement_fit.json')['models'].get(model)
        revision = read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models'].get(model)
        self.pose = pose_client.request(dict(op='register', model=data, fit=fit, revision=revision))
        self.parts = [p for p in self.pose['model']['parts']]

    def mouth(self, face):
        """Rest places of the opaque mouth pixels of a face: {(column, row): (x, y, rgb)}, x growing to the seen right."""
        model = self.pose['model']
        index, part = next((i, p) for i, p in enumerate(model['parts']) if p['name'] == 'face_mouth')
        patches = model['expression_patches'].get(face, [])
        rows = next((p['vertices'] for p in patches if p['index'] == index), None)
        v = np.array(rows if rows is not None else model['vertices'][part['start']*8:(part['start']+part['count'])*8]).reshape(-1, 8)
        v = v[v[:, 7] < -.15]
        with Image.open(ASSETS/f'textures/entity/{self.id}/{face}.png') as im:
            im = im.convert('RGBA')
            u, w = v[:, 3]*im.width, v[:, 4]*im.height
            fx, fy = np.polyfit(u, v[:, 0], 1), np.polyfit(w, v[:, 1], 1)
            out = {}
            for row in range(round(w.min()), round(w.max())):
                for column in range(round(u.min()), round(u.max())):
                    colour = im.getpixel((column, row))
                    if colour[3]:
                        out[column-round(u.min()), row-round(w.min())] = (float(np.polyval(fx, column+.5)), float(np.polyval(fy, row+.5)), colour[:3])
        return out

    def draw(self, face='neutral', scale=1, squeeze=None, ink=(), action='idle', time=.5, cheek=0):
        """(body vertices, [ink vertices], part ranges) in model units; `ink` rows as in ReviewMarks.ink plus "picture"."""
        request = dict(op='render', id=self.pose['id'], action=action, time=time, expression=face, scale=scale, cheekFill=cheek,
                       ink=[{k: v for k, v in row.items() if k != 'picture'} for row in ink])
        if squeeze:
            request['squeeze'] = squeeze
        out = pose_client.request(request)
        raw = np.array(out['vertices']).reshape(-1, 8)
        split = {name: np.array(v).reshape(-1, 8) for name, v in out.get('squeeze_parts', {}).items()}
        parts = OrderedDict()
        for p in self.parts:
            if p['anatomy']:
                continue
            parts[p['name']] = split.get(p['name'], raw[p['start']:p['start']+p['count']])
        return parts, [np.array(v).reshape(-1, 8) for v in out['ink']]


class Scene:
    """Triangles with a picture each, drawn by the shared rasterizer."""
    def __init__(self):
        self.rows, self.images = [], OrderedDict()

    def add(self, vertices, picture):
        if len(vertices):
            self.images.setdefault(str(picture), len(self.images))
            self.rows.append((np.array(vertices, dtype=float), str(picture)))

    def body(self, body, offset=(0, 0, 0), yaw=0, **pose):
        parts, inks = body.draw(**pose)
        def place(v):
            v = v.copy()
            if yaw:
                c, s = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
                for k in (0, 5):
                    x, z = v[:, k].copy(), v[:, k+2].copy()
                    v[:, k], v[:, k+2] = x*c+z*s, -x*s+z*c
            v[:, :3] += offset
            return v
        for v in parts.values():
            self.add(place(v), ASSETS/f'textures/entity/{body.id}/{pose.get("face", "neutral")}.png')
        for row, v in zip(pose.get('ink', ()), inks):
            self.add(place(v), row['picture'])
        return {k: place(v) for k, v in parts.items()}, [place(v) for v in inks]

    def card(self, at, picture, texel, view, stretch=1, anchor=.5):
        """A picture that faces the camera, as the game draws its drops; `anchor` is the height of `at` in it."""
        with Image.open(picture) as im:
            w, h = im.width*texel/2, im.height*texel*stretch
        az, el = map(math.radians, view)
        right = np.array([-math.cos(az), 0, -math.sin(az)])
        up = np.array([-math.sin(az)*math.sin(el), math.cos(el), math.cos(az)*math.sin(el)])
        eye = np.array([math.sin(az)*math.cos(el), math.sin(el), -math.cos(az)*math.cos(el)])
        low = np.array(at)-up*h*anchor
        a, b, c, d = low-right*w, low+right*w, low+right*w+up*h, low-right*w+up*h
        self.quad([a, b, c, d], [(0, 1), (1, 1), (1, 0), (0, 0)], eye, picture)

    def flat(self, at, picture, size, turn, depth=1.0):
        """A splat on the ground: `size` wide, turned by `turn` degrees, at its own height `at[1]`."""
        c, s = math.cos(math.radians(turn)), math.sin(math.radians(turn))
        def p(x, z):
            return np.array([at[0]+(x*c+z*s)*size/2, at[1], at[2]+(-x*s+z*c)*size/2*depth])
        self.quad([p(-1, 1), p(1, 1), p(1, -1), p(-1, -1)], [(0, 1), (1, 1), (1, 0), (0, 0)], (0, 1, 0), picture)

    def quad(self, corners, uv, normal, picture):
        n = np.cross(corners[1]-corners[0], corners[2]-corners[0])
        order = (0, 1, 2, 0, 2, 3) if n @ np.array(normal) > 0 else (0, 2, 1, 0, 3, 2)
        self.add([[*corners[i], *uv[i], *normal] for i in order], picture)

    def floor(self, x0, x1, z0, z1, y=-.02, tile=16):
        rows = []
        for i, x in enumerate(range(x0, x1, tile)):
            for j, z in enumerate(range(z0, z1, tile)):
                colour = -1-((x//tile+z//tile) & 1)
                for px, pz in ((x, z), (x, z+tile), (x+tile, z+tile), (x, z), (x+tile, z+tile), (x+tile, z)):
                    rows.append([px, y, pz, colour, 0, 0, 1, 0])
        self.rows.append((np.array(rows, dtype=float), None))

    def render(self, size, view, centre, span, fine=2, colours=((168, 168, 166), (158, 158, 156))):
        """`span`: model units shown from the middle to the upper edge."""
        images = [Image.open(p).convert('RGBA') for p in self.images]
        side = max(256, max(max(im.size) for im in images))
        columns = math.ceil(math.sqrt(len(images)))
        atlas = Image.new('RGBA', (side*columns, side*columns))
        spots = {}
        for (name, i), im in zip(self.images.items(), images):
            spots[name] = (i % columns*side, i//columns*side, im.width, im.height)
            atlas.paste(im, spots[name][:2])
        out = []
        for v, name in self.rows:
            v = v.copy()
            v[:, :3] -= centre
            if name:
                x, y, w, h = spots[name]
                v[:, 3] = (x+np.clip(v[:, 3], 1e-5, 1-1e-5)*w)/atlas.width
                v[:, 4] = (y+np.clip(v[:, 4], 1e-5, 1-1e-5)*h)/atlas.width
            out.append(v)
        with tempfile.TemporaryDirectory() as work:
            work = Path(work)
            np.concatenate(out).astype('<f8').tofile(work/'v'); (work/'t').write_bytes(atlas.tobytes())
            w, h = size[0]*fine, size[1]*fine
            code = ("const fs=require('fs'),r=require(process.argv[1]),j=JSON.parse(process.argv[2]);const b=fs.readFileSync(j.v);"
                    "const v=new Float64Array(b.buffer.slice(b.byteOffset,b.byteOffset+b.length));"
                    "fs.writeFileSync(j.o,Buffer.from(r.renderModel(v,fs.readFileSync(j.t),j.w,j.h,j.az,j.el,j.span,{centerY:0,textureSize:j.side,colors:j.colours}).buffer))")
            job = dict(v=str(work/'v'), t=str(work/'t'), o=str(work/'o'), w=w, h=h, az=math.radians(view[0]), el=math.radians(view[1]),
                       span=span, side=atlas.width, colours=colours)
            subprocess.run([NODE, '-e', code, str(ROOT/'standards/yukkuri-library/runtime/render.js'), json.dumps(job)], check=True)
            return Image.frombytes('RGBA', (w, h), (work/'o').read_bytes()).resize(size, Image.BOX)


# How the pieces are laid: sizes in model units, one entry per picture made.
MOUTH_TEXEL = (.1275, .143)
CRACK_TEXEL = .1
LIFT = .02


def picture(model, name):
    return ASSETS/f'textures/squeeze/{FILLING[model]}/{name}.png'


def decal(model, name, x, y, texel=MOUTH_TEXEL, lift=LIFT):
    with Image.open(picture(model, name)) as im:
        return dict(at=[x, y], radius=[im.width*texel[0]/2, im.height*texel[1]/2], lift=lift, picture=picture(model, name))


def corners(body, face):
    """The lower outer end of the mouth on the seen left (+x) and right (-x)."""
    q = body.mouth(face)
    out = []
    for side in (1, -1):
        x = max(side*c[0] for c in q.values())
        out.append((side*x, min(c[1] for c in q.values() if side*c[0] > x-.2)))
    return out


def stain(body, face, way, amount=1):
    """Filling at the mouth. 1: dabs at both corners; 2: one corner smeared out over the cheek; 3: a run from one corner over the chin."""
    (lx, ly), (rx, ry) = corners(body, face)
    w, h = MOUTH_TEXEL[0]*amount, MOUTH_TEXEL[1]*amount
    m, texel = body.id, (w, h)
    if way == 2:
        return [decal(m, 'smear', rx-w*3, ry-h*.5, texel), decal(m, 'mouth_left', lx+w*.5, ly-h, (w*.8, h*.8))]
    right = decal(m, 'mouth_right', rx-w*1.2, ry-h*.2, texel)
    if way == 1:
        return [right, decal(m, 'mouth_left', lx+w*.8, ly-h*.8, texel)]
    return [right, decal(m, 'chin', lx+w*.5, ly-h*8.5, texel)]


def cracks(body, mode, way, grades, seeds='ab'):
    """Split skin where the squeeze opens it in the game (SqueezeMarks.pickTearSites), one grade per site."""
    out = []
    for i, grade in enumerate(grades):
        if grade:
            name = f'crack_{way}_{grade}{seeds[i % 2]}'
            with Image.open(picture(body.id, name)) as im:
                size = [im.width*CRACK_TEXEL/2, im.height*CRACK_TEXEL/2]
            out.append(dict(tear=i, mode=mode, radius=size, lift=LIFT, picture=picture(body.id, name)))
    return out
