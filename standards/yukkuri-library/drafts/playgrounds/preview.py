"""Pictures and short films of the park's toys, old beside new from the same place (local preview only; nothing here is shipped).

A perspective camera stands where a player stands: on grass, eyes 1.62 blocks up, the game's own entity light. The old models come from a
Git ref, the new ones are built here in every style, so nothing has to be exported first. The balls roll as client/RollingToyRenderer turns
them, the bed sinks as PlayBlockEntity.bedDepression does.

Usage: preview.py <out dir> [--before origin/main] [--only NAME ...]      names: park and the keys of SHOTS and FILMS
"""
import argparse, importlib.util, json, math, sys, tempfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path[:0] = [str(HERE), str(HERE.parent / 'care-props'), str(HERE.parent / 'block-props')]
import render_preview as R                    # care-props: mesh loading, textures, the entity light

FOV = 70                                      # the game's default, vertical
SKY = np.array([.52, .69, .94], np.float32)
GRASS = np.array([145, 189, 89], np.float32) / 255
ADULT, YOUNG = 'yuk:reimu:neutral', 'yuk:marisa:neutral'


# ---- camera -----------------------------------------------------------------------------------------------------------
def shoot(items, eye, target, size=(760, 480), fov=FOV, smooth=2, ground=True):
    """Perspective picture. items: (source, name, units, turn 3x3 or degrees, position, scale[, shifted part, by])."""
    w, h = size[0] * smooth, size[1] * smooth
    eye, target = np.array(eye, float), np.array(target, float)
    forward = target - eye
    forward /= np.linalg.norm(forward)
    right = np.cross(forward, [0, 1, 0])
    right /= np.linalg.norm(right)
    up = np.cross(right, forward)
    focal = h / 2 / math.tan(math.radians(fov) / 2)
    image = np.empty((h, w, 3), np.float32)
    image[:] = SKY
    depth = np.zeros((h, w), np.float32)      # 1 / distance
    if ground:
        lawn(image, depth, eye, forward, right, up, focal)
    solid, clear = [], []
    for src, name, units, turn, at, scale, *shift in items:
        data, verts = src.load(name)
        m = R.rot_y(turn) if np.isscalar(turn) else np.asarray(turn)
        for part in data['parts']:
            if part.get('unit', 0) > units:
                continue
            tex = R.tex(src.tex_of(name, part))
            low = shift[1] if shift and part['name'] == shift[0] else 0
            v = verts[part['start']:part['start'] + part['count']]
            pos = (v[:, :3] + [0, low, 0]) @ m.T * scale + at - eye
            view = np.stack([pos @ right, pos @ up, pos @ forward], 1).reshape(-1, 3, 3)
            tone = R.light(v[:, 5:8] @ m.T).reshape(-1, 3)
            (clear if part.get('translucent') else solid).extend((a, b, c, tex) for a, b, c in zip(view, v[:, 3:5].reshape(-1, 3, 2), tone))
    for group, blend in ((solid, False), (sorted(clear, key=lambda t: -t[0][:, 2].mean()), True)):
        for tri in group:
            fill(image, depth, *tri, focal, blend)
    out = Image.fromarray((np.clip(image, 0, 1) * 255).astype(np.uint8))
    return out.resize(size, Image.BOX) if smooth > 1 else out


def fill(image, depth, p, uv, tone, tex, focal, blend):
    if p[:, 2].min() < 1:
        return
    h, w = depth.shape
    x, y, q = p[:, 0] / p[:, 2] * focal + w / 2, h / 2 - p[:, 1] / p[:, 2] * focal, 1 / p[:, 2]
    x0, x1 = max(int(x.min()), 0), min(int(x.max()) + 1, w - 1)
    y0, y1 = max(int(y.min()), 0), min(int(y.max()) + 1, h - 1)
    area = (y[1] - y[2]) * (x[0] - x[2]) + (x[2] - x[1]) * (y[0] - y[2])
    if x1 < x0 or y1 < y0 or abs(area) < 1e-9:
        return
    gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + .5, np.arange(y0, y1 + 1) + .5)
    a = ((y[1] - y[2]) * (gx - x[2]) + (x[2] - x[1]) * (gy - y[2])) / area
    b = ((y[2] - y[0]) * (gx - x[2]) + (x[0] - x[2]) * (gy - y[2])) / area
    c = 1 - a - b
    z = a * q[0] + b * q[1] + c * q[2]
    box = np.s_[y0:y1 + 1, x0:x1 + 1]
    on = (a >= -1e-6) & (b >= -1e-6) & (c >= -1e-6) & (z > depth[box] * (1 + 1e-6))
    if not on.any():
        return
    a, b, c, z = a[on], b[on], c[on], z[on]
    mix = lambda k: (a * q[0] * k[0] + b * q[1] * k[1] + c * q[2] * k[2]) / z
    th, tw = tex.shape[:2]
    texel = tex[np.floor(mix(uv[:, 1]) * th).astype(int) % th, np.floor(mix(uv[:, 0]) * tw).astype(int) % tw].astype(np.float32) / 255
    colour = texel[:, :3] * mix(tone)[:, None]
    seen = texel[:, 3] > (.01 if blend else .5)
    rows, cols = np.nonzero(on)
    rows, cols = rows[seen] + y0, cols[seen] + x0
    if blend:
        k = texel[seen, 3:4]
        image[rows, cols] = colour[seen] * k + image[rows, cols] * (1 - k)
    else:
        image[rows, cols] = colour[seen]
        depth[rows, cols] = z[seen]


def lawn(image, depth, eye, forward, right, up, focal):
    """An endless plane of vanilla grass; far away it runs into its mean colour."""
    h, w = depth.shape
    gx, gy = np.meshgrid((np.arange(w) + .5 - w / 2) / focal, (h / 2 - np.arange(h) - .5) / focal)
    ray = forward + gx[..., None] * right + gy[..., None] * up
    on = ray[..., 1] < -1e-3
    t = -eye[1] / ray[on][:, 1]
    tex = R.tex(R.VANILLA / 'textures/block/grass_block_top.png')[..., :3].astype(np.float32) / 255
    u, v = eye[0] + ray[on][:, 0] * t, eye[2] + ray[on][:, 2] * t
    colour = tex[np.floor(v).astype(int) % 16, np.floor(u).astype(int) % 16]
    fade = np.clip((t - 300) / 500, 0, 1)[:, None]
    image[on] = (colour * (1 - fade) + tex.mean((0, 1)) * fade) * GRASS * .95
    depth[on] = 1 / t


# ---- models -----------------------------------------------------------------------------------------------------------
def before_tree(ref, work):
    spec = importlib.util.spec_from_file_location('block_props_preview', HERE.parent / 'block-props/preview.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.before_tree(ref, work)


def build_styles(root):
    """Every style of every toy written out as <name>.<style>, for one source tree."""
    import slide, toys, trampoline, tub, tunnel
    assets = Path(root) / 'src/main/resources/assets/mcyukkuri'
    for folder in ('yukkuri_props', 'textures/props'):
        (assets / folder).mkdir(parents=True, exist_ok=True)

    def emit(name, mesh, png):
        (assets / f'yukkuri_props/{name}.json').write_text(json.dumps(mesh), encoding='utf-8')
        (assets / f'textures/props/{name}.png').write_bytes(png)
    for name, module in (('ceramic_tunnel', tunnel), ('yukkuri_slide', slide), ('yukkuri_trampoline', trampoline), ('yukkuri_pool', tub)):
        for style, make in module.STYLES.items():
            mesh, _, png = make().export()
            emit(f'{name}.{style}', mesh, png)
    mesh, _, png = tub.yukkuri_pool_juice(None)[0].export()
    emit('yukkuri_pool_juice', mesh, png)
    for name, make in [('yarn_ball.wound', toys.yarn_ball)] + [(f'glass_marble.{k}', f) for k, f in toys.MARBLES.items()]:
        prop = make()
        emit(name, prop.mesh(), prop.png())


LOOKS = {   # toy -> [(label, style or None for the old one)]
    'ceramic_tunnel': [('现在', None), ('新 1', 'glazed'), ('新 2', 'brick')],
    'yukkuri_slide': [('现在', None), ('新 1', 'steel'), ('新 2', 'timber')],
    'yukkuri_trampoline': [('现在', None), ('新 1', 'vinyl'), ('新 2', 'timber')],
    'yukkuri_pool': [('现在', None), ('新 1', 'enamel'), ('新 2', 'cooper')],
    'yarn_ball': [('现在', None), ('新', 'wound')],
    'glass_marble': [('现在', None), ('新 1', 'cats_eye'), ('新 2', 'swirl')],
}


def model(old, new, toy, style):
    return (new, f'{toy}.{style}') if style else (old, toy)


def body(who, x, y, z, yaw, scale=1.0):
    return (R.Source(ROOT), who, 0, yaw, (x, y, z), scale)


# ---- pictures ---------------------------------------------------------------------------------------------------------
# toy -> views (name, eye, target, fov); a player's eyes are 26 units up. `far` is four to five blocks off, `near` bends down to it.
SHOTS = {
    'ceramic_tunnel': [('far', (52, 26, 66), (0, 9, 0), 50), ('near', (28, 24, 44), (2, 12, 8), 60)],
    'yukkuri_slide': [('far', (74, 26, 52), (0, 9, 0), 52), ('steps', (30, 27, -66), (0, 9, -14), 52), ('near', (26, 27, 50), (0, 6, 12), 60)],
    'yukkuri_trampoline': [('far', (34, 26, 66), (0, 6, 0), 45), ('near', (20, 26, 30), (3, 7, 2), 60)],
    'yukkuri_pool': [('far', (-40, 26, -64), (0, 4, 0), 45), ('full', (30, 28, 36), (0, 4, -1), 58)],
    'yarn_ball': [('far', (10, 20, 34), (0, 3, 0), 26), ('near', (5, 11, 13), (0, 3.1, 0), 34)],
    'glass_marble': [('far', (10, 20, 34), (0, 2, 0), 26), ('near', (4, 8, 10), (0, 2.1, 0), 34)],
}


def picture(old, new, toy, style, view):
    label, eye, target, fov = next(v for v in SHOTS[toy] if v[0] == view)
    src, name = model(old, new, toy, style)
    items = [(src, name, 99, 0, (0, 0, 0), 1)]
    if toy == 'yukkuri_trampoline' and view == 'far':
        items += [body(ADULT, -4, 8, 0, 200), body(YOUNG, 24, 0, 20, 150, .42)]
    elif toy == 'yukkuri_pool' and view == 'full':
        items += [(old if style is None else new, 'yukkuri_pool_juice', 4, 0, (0, 0, 0), 1), body(ADULT, -9, 1, 3, 160)]
    elif toy == 'yukkuri_slide' and view == 'far':
        items += [body(ADULT, 0, 16.3, -2, 180)]
    elif toy == 'ceramic_tunnel' and view == 'far':
        items += [body(YOUNG, 0, 3, 16, 190, .42)]
    elif toy in ('yarn_ball', 'glass_marble') and view == 'far':
        items += [body(YOUNG, -7, 0, -2, 160, .42)]
    return shoot(items, eye, target, (620, 420), fov)


# The park: the four large toys as they stand in PK-26, seen from the lawn in front of them, and the two balls on the grass.
PARK = {'yukkuri_trampoline': (-128, 0, 0), 'yukkuri_slide': (-32, 0, -16), 'ceramic_tunnel': (64, 0, 0), 'yukkuri_pool': (144, 0, 0),
        'yarn_ball': (-66, 0, 60), 'glass_marble': (22, 0, 64)}


def park(old, new, styles):
    items = [(*model(old, new, toy, styles[toy] if styles else None), 99, 0, at, 1) for toy, at in PARK.items()]
    items += [(new if styles else old, 'yukkuri_pool_juice', 3, 0, PARK['yukkuri_pool'], 1), body(ADULT, -128, 8, 0, 200),
              body(YOUNG, 34, 0, 62, 230, .42), body(ADULT, 104, 0, 26, 200)]
    return shoot(items, (8, 40, 172), (8, 4, 0), (1240, 400), 34)


# ---- films ------------------------------------------------------------------------------------------------------------
FPS = 20


def bounce(old, new, style, seconds=3.2):
    """An adult bounces three times; every landing presses the bed (PlayBlockEntity: two units, back in four ticks)."""
    src, name = model(old, new, 'yukkuri_trampoline', style)
    height, speed, landed = 0.0, .42, -99
    for tick in range(int(seconds * FPS)):
        press = -2 * max(0, 1 - (tick - landed) / 4) ** 2
        y = 8 + height * 16 if height > 0 else 8 + press
        yield shoot([(src, name, 99, 0, (0, 0, 0), 1, 'bed', press), body(ADULT, 0, y, 0, 25 + tick * 2)], (18, 27, 40), (0, 11, 0), (400, 360), 56, 1)
        height += speed
        speed = (speed - .08) * .98
        if height <= 0:
            height, speed, landed = 0.0, .42, tick


def roll(old, new, toy, style, seconds=3.2):
    """The ball rolls across and slows down, turning by the ground it covers about its own middle."""
    src, name = model(old, new, toy, style)
    data, _ = src.load(name)
    (x0, x1), (y0, y1), (z0, z1) = data['bounds']
    r, middle = (y1 - y0) / 2, np.array([(x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2])
    span = 26 if toy == 'yarn_ball' else 20
    for frame in range(int(seconds * FPS)):
        t = min(1, frame / (seconds * FPS - 12))
        x = -span / 2 + span * (1 - (1 - t) ** 2)
        a = -x / r
        m = np.array([[math.cos(a), -math.sin(a), 0], [math.sin(a), math.cos(a), 0], [0, 0, 1]])
        yield shoot([(src, name, 99, m, (x, r, 0) - m @ middle, 1)], (3, 15, 24), (0, 2.5, 0), (400, 280), 44, 2)


FILMS = {'yukkuri_trampoline': bounce, 'yarn_ball': roll, 'glass_marble': roll}


def frames(job):
    old, new, toy, style, tmp = job
    make = FILMS[toy](old, new, style) if toy == 'yukkuri_trampoline' else FILMS[toy](old, new, toy, style)
    return [np.asarray(f) for f in make]


def work(job):
    kind, *rest, old, new, out = job
    old, new = R.Source(old), R.Source(new)
    if kind == 'park':
        label, styles = rest
        park(old, new, styles).save(Path(out) / f'park-{label}.png')
    elif kind == 'shot':
        toy, style, view = rest
        picture(old, new, toy, style, view).save(Path(out) / f'{toy}-{view}-{style or "old"}.png')
    else:
        toy, style = rest
        spec = importlib.util.spec_from_file_location('preview_tool', ROOT / 'scripts/preview.py')
        tool = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(tool)
        tool.encode_video([Image.fromarray(f) for f in frames((old, new, toy, style, None))], (Path(out) / f'{toy}-film-{style or "old"}.mp4').resolve(), FPS)
    return ' '.join(str(r) for r in rest)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('out')
    parser.add_argument('--before', default='origin/main')
    parser.add_argument('--only', nargs='*', help='park, a toy, or film')
    args = parser.parse_args()
    out = Path(args.out).resolve()
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
        before, now = Path(tmp) / 'before', Path(tmp) / 'now'
        before_tree(args.before, before)
        build_styles(now)
        first = {toy: looks[1][1] for toy, looks in LOOKS.items()}
        second = {toy: looks[-1][1] for toy, looks in LOOKS.items()}
        jobs = [('park', 'old', None), ('park', '1', first), ('park', '2', second)]
        jobs += [('shot', toy, style, view[0]) for toy, looks in LOOKS.items() for _, style in looks for view in SHOTS[toy]]
        jobs += [('film', toy, style) for toy in FILMS for _, style in LOOKS[toy]]
        if args.only:
            jobs = [j for j in jobs if {j[0], str(j[1])} & set(args.only)]
        with ProcessPoolExecutor(6) as pool:
            for done in pool.map(work, [(*j, before, now, out) for j in jobs]):
                print(done, flush=True)


if __name__ == '__main__':
    main()
