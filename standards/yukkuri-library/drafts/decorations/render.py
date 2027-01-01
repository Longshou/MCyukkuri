"""用已适配的灵梦网格和真实挂点，离线绘制佩戴前后的同机位对比。"""
from itertools import combinations, product
from math import radians
from pathlib import Path
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFont
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT / "scripts"))
import placement_fit
import preview

SIZE = 540, 390
SHEET = preview.OUT / "decorations-work/reimu.png"


def frame(mesh, mount):
    i, weights = mount["triangle"], mount["weights"]
    part = next(p for p in mesh["parts"] if p["name"] == mount["part"])
    assert i % 3 == 0 and part["start"] <= i < part["start"] + part["count"]
    assert min(weights) >= 0 and abs(sum(weights) - 1) < 1e-6
    tri = np.array(mesh["vertices"][8*i:8*(i+3)]).reshape(3, 8)[:, :3]
    n = np.cross(tri[1] - tri[0], tri[2] - tri[0])
    n /= np.linalg.norm(n)
    assert np.allclose(n, mount["rest_normal"])
    right = np.cross([0, 1, 0], n)
    right /= np.linalg.norm(right)
    return weights @ tri, np.array([right, np.cross(n, right), n])


def check_boxes(boxes):
    for a, b in combinations(boxes, 2):
        for k in range(3):
            other = [(k+1) % 3, (k+2) % 3]
            if any(min(a[j]+a[j+3], b[j]+b[j+3]) <= max(a[j], b[j]) + 1e-7 for j in other):
                continue
            for s, t in product((0, 1), repeat=2):
                if abs(a[k] + s*a[k+3] - b[k] - t*b[k+3]) < .05 - 1e-7:
                    raise ValueError(f"Overlapping faces: {a}, {b}, axis {k}")


def placed(mesh, design, folder):
    """Each box is [x, y, z, width, height, depth, color] in model units.

    The small corner is relative to the weighted point on the fitted triangle.
    Local axes are viewer right, up and out of the surface, as in BadgeDraw.
    """
    boxes = design["boxes"]
    check_boxes(boxes)
    center, axes = frame(mesh, design["mounts"]["reimu"])
    # One texel per box, sampled in its centre.
    size = len(boxes)
    palette = Image.new("RGB", (size, size))
    vertices = []
    for i, box in enumerate(boxes):
        palette.paste(box[-1], (i, 0, i+1, 1))
        base = center + np.array(box[:3]) @ axes
        dx, dy, dz = axes * np.array(box[3:6])[:, None]
        corners = [base + x*dx + y*dy + z*dz for z in range(2) for y in range(2) for x in range(2)]
        faces = [(0, 4, 6, 2), (0, 1, 5, 4), (0, 2, 3, 1),
                 (1, 3, 7, 5), (2, 6, 7, 3), (4, 5, 7, 6)]
        for face, normal in zip(faces, np.vstack((-axes, axes)), strict=True):
            for j in (0, 1, 2, 0, 2, 3):
                vertices.extend([*corners[face[j]], (i+.5)/size, .5/size, *normal])
    palette.save(folder/"palette.png")
    return vertices


def views(mesh, design, folder):
    parts = [p for p in mesh["parts"] if not p.get("anatomy")]
    vertices = mesh["vertices"].copy()
    slots = [0] * len(parts)
    actor, textures = preview.actor("reimu", None, "idle", [0, 0, 0])
    if design:
        extra = placed(mesh, design, folder)
        parts.append(dict(start=len(vertices)//8, count=len(extra)//8))
        vertices.extend(extra)
        textures.append((folder/"palette.png", None, [0, 0], [1, 1]))
        slots.append(1)
    preview.write_json(folder/"rest.json", dict(parts=parts, vertices=vertices))
    actor.update(prop=True, path=str(folder/"rest.json"), slots=slots)
    cameras = [dict(az=radians(az), el=radians(el), center=[-1, 6.65, 0], radius=r)
               for az, el, r in [(0, 4, 7.55), (-36, 11, 7.55), (0, 4, 24)]]
    frames = preview.raster(ROOT, [actor], textures, [0], folder, SIZE, (0, 4), "node", dict(views=cameras))
    for images in frames:
        x, y, x2, y2 = images[0].getbbox()
        assert x > 0 and y > 0 and x2 < SIZE[0] and y2 < SIZE[1], (x, y, x2, y2)
    return [images[0] for images in frames]


def sheet(columns):
    w, h = SIZE
    paper = Image.new("RGB", (3*w + 72, 1110), "#eaf1ef")
    draw = ImageDraw.Draw(paper)
    ink, accent = "#22393b", "#13665c"

    def label(x, y, text, size, color=ink, anchor="lm"):
        font = ImageFont.truetype("C:/Windows/Fonts/msyhbd.ttc", size)
        draw.text((x, y), text, fill=color, font=font, anchor=anchor)

    label(58, 57, "灵梦  /  佩戴装饰", 38)
    label(paper.width-56, 58, "正面　·　斜前　·　小尺寸", 24, accent, "rm")
    draw.line((56, 104, paper.width-56, 104), fill=accent, width=2)
    draw.rectangle((0, 944, paper.width, paper.height), fill="#d7e6e4")
    titles = ["原样", "A　通用 · 滨菊", "B　灵梦专属 · 金铃"]
    for i, (title, group) in enumerate(zip(titles, columns, strict=True)):
        x = 36 + i*w
        label(x+w//2, 156, title, 28, accent if i else ink, "mm")
        for img, cy in zip(group, (371, 731, 1025), strict=True):
            paper.paste(img, (x, cy-h//2), img)
    SHEET.parent.mkdir(exist_ok=True, parents=True)
    paper.save(SHEET)
    print(SHEET)


if __name__ == "__main__":
    mesh = placement_fit.fitted(preview.ASSETS / "yukkuri/reimu.json")
    designs = preview.read(HERE / "decorations.json")
    with tempfile.TemporaryDirectory(dir=preview.SHARED/".local/tmp", prefix="decorations-") as tmp:
        sheet([views(mesh, design, Path(tmp)) for design in (None, designs["daisy"], designs["bell"])])
