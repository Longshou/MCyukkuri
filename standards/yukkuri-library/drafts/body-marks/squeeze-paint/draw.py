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
        forms = {**read(ASSETS/'yukkuri_presentation/subspecies.json'), **read(ASSETS/'yukkuri_presentation/living.json')['variants']}
        self.anchor = forms[model]['mouth']

    def draw(self, face='neutral', scale=1, squeeze=None, action='idle', time=.5, cheek=0, mode='CLAMP', tears=(), stain=0, pool=0):
        """({part: vertices}, [(picture, vertices)]) in model units; the filling is laid by the game's own body/SkinInk.java."""
        request = dict(op='render', id=self.pose['id'], action=action, time=time, expression=face, scale=scale, cheekFill=cheek,
                       filling=dict(mode=mode, tears=list(tears), stain=stain, pool=pool, mouth=self.anchor))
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
        return parts, [(ASSETS/f'textures/filling/{FILLING[self.id]}/{row["picture"]}.png', np.array(row['vertices']).reshape(-1, 8)) for row in out['filling']]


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
        for picture, v in inks:
            self.add(place(v), picture)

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


def main():
    """<py> draw.py <picture.png> [model ...]: each body squeezed with its splits and its mouth stained."""
    target, models = sys.argv[1], sys.argv[2:] or ['reimu', 'marisa']
    sheet = Image.new('RGB', (520*3, 560*len(models)), (238, 237, 232))
    for row, model in enumerate(models):
        body = Body(model)
        for column, pose in enumerate((dict(face='teary_frown', tears=(1, 1, 0), stain=.4), dict(face='squeezed_frown', squeeze=dict(mode='CLAMP', pressure=1), tears=(2, 3, 1), stain=1),
                                       dict(face='squeezed_sob', squeeze=dict(mode='GRIP', pressure=1, heave=1), mode='GRIP', tears=(3, 2, 2), pool=1))):
            scene = Scene(); scene.body(body, **pose)
            image = scene.render((520, 560), (0, 5), (0, 5, 0), 10)
            sheet.paste(image, (column*520, row*560), image)
    sheet.save(target)


if __name__ == '__main__':
    main()
