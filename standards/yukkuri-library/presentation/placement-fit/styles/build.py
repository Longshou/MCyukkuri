"""Give the seated hair and headwear their final shapes and swatches: the last step of scripts/export_placement_fit.cjs.

Usage: build.py <folder>. Reads <folder>/seated.json (the recipe's result, models by form) and writes <folder>/styled.json
plus <folder>/<form>.png, the swatches every face atlas of the form carries (scripts/hair_swatches.py puts them there).

A kind's module owns its look: fringe, side_hair, back_hair and headwear are the places to change a shape. This file only
binds the surfaces to the body: part names, part order, bones and the badge surface of the base model all stay.
"""
import json
import sys
from pathlib import Path
from PIL import Image

import alice
import chen
import compact
import kit
import kotatsu
import marisa
import myon
import patchouli
import reimu
import soft_reimu

ROOT = Path(__file__).resolve().parents[5]
sys.path.insert(0, str(ROOT/'scripts'))
from placement_fit import BADGE_PARTS

MODELS = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri'
FACES = ROOT/'standards/yukkuri-library/expressions/runtime.json'

STYLES = {
    'reimu': reimu, 'reimu_face': reimu, 'reimu_sparse': reimu,
    'reimu_deibu': soft_reimu, 'reimu_wasa': soft_reimu, 'reimu_wasa_deibu': soft_reimu,
    'marisa': marisa, 'marisa_face': marisa, 'marisa_sparse': marisa, 'marisa_tsumuri': marisa, 'marisa_kotatsu': kotatsu,
    'alice': alice, 'myon': myon, 'myon_redeye': myon, 'chen': chen, 'chen_longtail': chen, 'chen_roundtail': chen,
    'patchouli': patchouli,
    'house_reimu': compact, 'house_marisa': compact, 'reimu_bean': compact, 'marisa_bean': compact,
}
# Existing hair and headwear parts by name. The body, the face, cat ears, earrings and the shell keep their own look.
DRESSED = ('bow_', 'brim_', 'hat_', 'chen_hat_', 'alice_band_', 'alice_lace_', 'patchouli_', 'hair_', 'back_hair', 'side_hair_',
           'rear_side_hair_', 'forehead_root_', 'tied_lock_', 'cuff_', 'lock_tip_', 'braid_lock_', 'alice_hair_', 'chen_cap',
           'chen_crown', 'chen_back', 'wasa_', 'house_hair_', 'house_bang_', 'house_temple_', 'bean_bang_', 'bean_hair_',
           'bean_braid_', 'bang_', 'back_lock_')

def badge_part(h, name):
    """The surface that carries the badge: its triangles stay as they are."""
    return name in BADGE_PARTS or (h.form == 'marisa_kotatsu' and name == 'brim_front')


def dress(h, style, atlas):
    """Shape and weave the remaining hair and headwear parts, each in the colour the plain atlas gives it."""
    new, tiles = set(h.parts)|set(h.stock_uv), {}
    for name in h.names:
        if name in new or not name.startswith(DRESSED) or (hasattr(style, 'keeps') and style.keeps(h, name)):
            continue
        rows = h.rows(name)
        if not rows or len({r[:3] for r in rows}) < 3:
            continue  # a part this form folds away
        centre = tuple(int((min(a)+max(a))*atlas.width/2) for a in list(zip(*rows))[3:5])
        colour = atlas.getpixel(centre)
        assert colour[3] == 255, (h.form, name, centre)
        weave = style.fabric(h, name, colour[:3]) if hasattr(style, 'fabric') else kit.fabric(h.kind, name, colour[:3])
        if weave not in tiles:
            tiles[weave] = h.swatch(kit.swatch(*weave))
        u, v = tiles[weave]
        if hasattr(style, 'headwear') and not badge_part(h, name):
            rows = style.headwear(h, name, rows)
        extent = [(min(a), max(a)-min(a)) for a in kit.axes(rows)]
        extent[1] = (style.grain_range(h, name) if hasattr(style, 'grain_range') else None) or extent[1]

        def along(p, k):
            low, length = extent[k]
            return max(0, min(1, (p[k]-low)/length)) if length else .5
        for j in range(0, len(rows), 3):
            a, b, c = tri = rows[j:j+3]
            ab, ac = [[p[k]-a[k] for k in range(3)] for p in (b, c)]
            normal = [abs(ab[k-2]*ac[k-1]-ab[k-1]*ac[k-2]) for k in range(3)]
            s, t = ((2, 1), (0, 2), (0, 1))[normal.index(max(normal))]
            h.parts[name].append([(*p[:3], (u+.5+15*along(p, s))/256, (192+v+.5+15*(1-along(p, t)))/256, *p[5:]) for p in tri])


def used_texels(model, atlas):
    """Texels of a small atlas that are spoken for: every triangle of the body or of a face change, and all paint."""
    size = atlas.width
    used = atlas.getchannel('A').point(lambda a: 255 if a else 0)
    used.paste(255, (0, 0, size, 25))      # the face cells
    used.paste(255, (126, 46, 128, 48))    # where the folded-away triangles are parked
    meshes = [model['vertices'], *(patch['vertices'] for face in model.get('expression_patches', {}).values() for patch in face)]
    for vertices in meshes:
        for i in range(0, len(vertices), 24):
            box = [round(f(vertices[i+k+8*j]*size for j in range(3))) for f in (min, max) for k in (3, 4)]
            if box[2] > box[0] and box[3] > box[1]:
                used.paste(255, box)
    return used


def place(h, atlas):
    """Put the swatches where no face paints: the empty bottom quarter of a large atlas, free cells of a 128 px one."""
    size = atlas.width
    sheet = Image.new('RGBA', atlas.size)
    if size > 128:
        assert atlas.crop((0, 3*size//4, size, size)).getbbox() is None, h.form
        sheet.paste(h.strip.resize((size, size//4), Image.Resampling.NEAREST), (0, 3*size//4))
        return sheet
    used = used_texels(h.model, atlas)
    for side in (8, 6, 4):
        cells = [(x, y) for x in range(0, size-side+1, side) for y in range(0, size-side+1, side)
                 if not used.crop((x, y, x+side, y+side)).getbbox()]
        if len(cells) >= h.tiles:
            break
    assert len(cells) >= h.tiles, h.form+': no room for the swatches'
    for i, cell in enumerate(cells[:h.tiles]):
        a, b = 16*(i%16), 16*(i//16)
        sheet.paste(h.strip.crop((a, b, a+16, b+16)).resize((side, side), Image.Resampling.NEAREST), cell)
    for faces in h.parts.values():
        for tri in faces:
            for k, (x, y, z, u, v, *weights) in enumerate(tri):
                s, t = u*256, v*256-192
                i, j = cells[int(s//16)+16*int(t//16)]
                tri[k] = (x, y, z, (i+.5+(s%16-.5)*(side-1)/15)/size, (j+.5+(t%16-.5)*(side-1)/15)/size, *weights)
    return sheet


def bind(h, fit):
    """Write the surfaces back into their parts. New hair follows the head slices as the seated hair does."""
    slices = sorted((b['pivot'][1], i) for i, b in enumerate(h.model['bones']) if b['name'].startswith('soft_head_slice_'))

    def follow(y):
        i = max(0, min(len(slices)-2, sum(height <= y for height, _ in slices)-1))
        (low, a), (high, b) = slices[i:i+2]
        return a, b, round(max(0, min(1, (y-low)/(high-low))), 6)
    entries = {p['part_index']: p for p in fit['parts']}
    for index, raw in enumerate(h.model['parts']):
        name = raw['name']
        faces = h.stock_uv.get(name) or h.parts.get(name)
        if not faces:
            continue
        hinge = {r[5:] for r in h.rows(name)} if name in h.rigid else None
        assert hinge is None or len(hinge) == 1, (h.form, name)
        # A one-sided haircut reads a part's side from the sum of its x (HairParts.lossMask): a centred part keeps its side.
        total, base = (sum(p[0] for p in rows) for rows in ([p for tri in faces for p in tri], h.rows(name)))
        nudge = 2e-5 if abs(total) < .01 and total < 0 <= base else 0
        mesh, indices = {}, []
        for tri in faces:
            for p in tri:
                weight = p[5:] or (next(iter(hinge)) if hinge else follow(round(p[1], 5)))
                row = (round(p[0]+nudge, 5), *(round(c, 5) for c in p[1:3]), *(round(c, 7) for c in p[3:5]), weight[0], weight[1], round(weight[2], 6))
                indices.append(mesh.setdefault(row, len(mesh)))
        entries[index] = dict(part_index=index, name=name, inplace=len(indices) == raw['count'], vertices=[c for r in mesh for c in r[:5]],
                              weights=[c for r in mesh for c in r[5:]], indices=indices)
    fit['parts'] = [entries[i] for i in sorted(entries)]


def restyle(form, model, fit, atlas):
    style = STYLES[form]
    h = kit.Hair(form, compact.KINDS[form] if style is compact else style, model, {p['name']: p for p in fit['parts']})
    style.cut(h)
    h.check_closed()
    dress(h, style, atlas)
    if hasattr(style, 'finish'):
        style.finish(h)
    sheet = place(h, atlas)
    bind(h, fit)
    return sheet


def main():
    folder = Path(sys.argv[1])
    models = json.loads((folder/'seated.json').read_text(encoding='utf-8'))
    faces = json.loads(FACES.read_text(encoding='utf-8'))['models']
    for form, fit in models.items():
        if form in STYLES:
            model = json.loads((MODELS/(form+'.json')).read_text(encoding='utf-8'))
            atlas = Image.open(ROOT/faces[form]['neutral_source']).convert('RGBA')
            restyle(form, model, fit, atlas).save(folder/(form+'.png'))
    (folder/'styled.json').write_text(json.dumps(models, separators=(',', ':')), encoding='utf-8')


if __name__ == '__main__':
    main()
