"""Splice the placement fit into a runtime model, as YukkuriModel.applyFit and pose.js do.

Exporters that derive data from the shapes the game shows (cheek puff, hat lift and
seat) call fitted(); the base model files themselves are never rewritten. A fit whose
base fingerprint differs from the model file is ignored, matching the game.
"""
from pathlib import Path
import json, math
from runtime_model_fingerprint import matches_model_fingerprint

ROOT = Path(__file__).resolve().parents[1]
RESOURCE = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json'


def load(path=RESOURCE):
    data = json.loads(Path(path).read_text(encoding='utf-8'))
    assert data['format'] == 1, 'Unsupported placement fit format'
    return data['models']


def splice(model, fit):
    """Return a copy of model with the fit's meshes written in place or appended."""
    vertices = list(model['vertices'])
    weights = [list(w) for w in model['weights']]
    parts = [dict(p) for p in model['parts']]
    bones = [dict(b) for b in model['bones']]
    for entry in fit['parts']:
        part = parts[entry['part_index']]
        assert part['name'] == entry['name'], 'Placement fit part mismatch'
        src, bind, idx = entry['vertices'], entry['weights'], entry['indices']
        count = len(idx)
        assert count % 3 == 0 and (not entry['inplace'] or count == part['count']), 'Invalid placement fit mesh'
        start = part['start'] if entry['inplace'] else len(vertices)//8
        if not entry['inplace']:
            vertices.extend([0.0]*(count*8)); weights.extend([None]*count)
        for t in range(0, count, 3):
            c = idx[t:t+3]
            p = [src[k*5:k*5+3] for k in c]
            a = [p[1][i]-p[0][i] for i in range(3)]; b = [p[2][i]-p[0][i] for i in range(3)]
            n = [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]]
            length = math.sqrt(sum(v*v for v in n))
            n = [v/length for v in n] if length > 1e-12 else [0.0, 0.0, -1.0]
            for j, k in enumerate(c):
                o = (start+t+j)*8
                vertices[o:o+8] = src[k*5:k*5+5]+n
                weights[start+t+j] = bind[k*3:k*3+3]
        if not entry['inplace']:
            part['start'], part['count'] = start, count
    for moved in fit['bone_pivots']:
        assert bones[moved['index']]['name'] == moved['name'], 'Placement fit bone mismatch'
        bones[moved['index']]['pivot'] = list(moved['pivot'])
    return {**model, 'vertices': vertices, 'weights': weights, 'parts': parts, 'bones': bones}


def fitted(path, fits=None):
    """Read a runtime model file and apply its placement fit when the fingerprint matches."""
    raw = Path(path).read_bytes(); model = json.loads(raw)
    fits = load() if fits is None else fits
    fit = fits.get(model['id'])
    if fit and matches_model_fingerprint(raw, fit['base_sha256']):
        return splice(model, fit)
    return model


# The part that carries the badge: the fit seats it but keeps its surface (yukkuri/badge_mounts.json counts its triangles).
# Patchouli's is missing: her cap is built on the seat of the base model, with a badge seat of its own (styles/patchouli.py).
BADGE_PARTS = ('bow_outer_1', 'hat_band', 'alice_band_red_2', 'chen_hat_lower')


def detached(path, prefixes, fits=None):
    """(part name, vertices) of the accessory a form wears, set back onto the seat of the base model: the fit moves the
    whole accessory up or back on the head (measured on its badge part), and a prop off the head has no head to follow."""
    base, worn = json.loads(Path(path).read_bytes()), fitted(path, fits)
    def mesh(model, part):
        return model['vertices'][part['start']*8:(part['start']+part['count'])*8]
    def middle(values):
        return (min(values)+max(values))/2
    shift = [0.0, 0.0, 0.0]
    for before, after in zip(base['parts'], worn['parts']):
        # The kotatsu's quilt panels reuse these names on a new surface and are seated where the recipe puts them.
        if before['name'] in BADGE_PARTS and before['name'].startswith(tuple(prefixes)) and before['count'] == after['count']:
            old, new = mesh(base, before), mesh(worn, after)
            shift = [0.0, *(middle(new[k::8])-middle(old[k::8]) for k in (1, 2))]
    result = []
    for part in worn['parts']:
        vertices = mesh(worn, part) if part['name'].startswith(tuple(prefixes)) else []
        if not vertices or max(vertices[0::8])-min(vertices[0::8]) < 1e-6:
            continue  # not an accessory, or folded away by its recipe
        result.append((part['name'], [round(v-shift[i%8], 6) if i%8 < 3 else round(v, 7) for i, v in enumerate(vertices)]))
    return result


def hat_drop(model='marisa'):
    """How far the fit lowers a form's own hat (the recipe's "hat worn lower" translate; model units, positive down). A prop hat
    worn in its place (the aquatic basin hat) takes its seat from this one number."""
    recipe = ROOT/'standards/yukkuri-library/presentation/placement-fit/recipe.json'
    steps = json.loads(recipe.read_text(encoding='utf-8'))['models'][model]['steps']
    return -float(next(s['translate'][1] for s in steps if s.get('note') == 'hat worn lower'))
