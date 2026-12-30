"""The one table of every body model's shape (body_geometry.json), measured on its runtime mesh, the locks as the game draws them.

Usage:
    <py> scripts/export_body_geometry.py [--check]

Model units, feet at zero, the face toward -z. Each model gets its body's bounds and height, the sides a lock hangs on
(the parts weighted to that side's reaching chain) and the outlet: the standard body's own site at the same place on this
shape. Java reads it through motor/geom/BodyShape; no other exporter writes it.
"""
import argparse
import json
import re
from pathlib import Path
import placement_fit

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
TARGET = ASSETS/'yukkuri_presentation/body_geometry.json'
STANDARD = 'reimu'
LIMB = re.compile(r'(?:hand|sideburn)_(left|right)')


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def bounds(model):
    part = next(p for p in model['parts'] if p['name'].endswith('_body_surface'))
    v = model['vertices'][part['start']*8:(part['start']+part['count'])*8]
    return [[min(v[k::8]), max(v[k::8])] for k in range(3)]


def locks(model):
    """The sides on which something hangs from the reaching chain: a lock bound to the body only is none to reach with."""
    side = [found.group(1) if (found := LIMB.match(b['name'])) else None for b in model['bones']]
    drawn = [w for p in model['parts'] for w in model['weights'][p['start']:p['start']+p['count']]]
    return sorted({side[int(b if share >= .5 else a)] for a, b, share in drawn}-{None})


def table():
    models = {path.stem: read(path) for path in sorted((ASSETS/'yukkuri').glob('*.json'))}
    models = {ident: model for ident, model in models.items() if 'parts' in model}
    site = read(ROOT/'standards/yukkuri-library/body-standard/anatomy.json')['surface_site']
    standard = bounds(models[STANDARD])
    result, fits = {}, placement_fit.load()
    for ident, model in models.items():
        box = bounds(model)
        # The same place on another shape: each half of an axis by its own reach from the origin.
        outlet = [v*(box[k][v > 0]/standard[k][v > 0]) if v else v for k, v in enumerate(site)]
        result[ident] = {'bounds': box, 'height': box[1][1]-box[1][0], 'outlet': outlet, 'locks': locks(placement_fit.splice(model, fits[ident]) if ident in fits else model),
                         'form_scale': model.get('form_scale', 1)}
    return json.dumps({'format': 1, 'variants': result}, ensure_ascii=False, indent=2)+'\n'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    text = table()
    if parser.parse_args().check:
        assert TARGET.read_text(encoding='utf-8') == text, 'Outdated body geometry'
    else:
        TARGET.write_text(text, encoding='utf-8', newline='\n')


if __name__ == '__main__':
    main()
