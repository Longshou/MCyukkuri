"""Write every form's detached accessory (yukkuri_props/accessory_<form>.json and rounded-index.json).

A hat, ribbon or headband that is taken off, dropped or set down is the same mesh the form wears: the accessory parts
with the placement fit applied, set back by the fit's seat shift so the prop keeps the frame of the base model (the badge
mounts, the worn clearance and the put-down hat measure it there). The inventory items take their meshes from these files
(scripts/export_peripheral_assets.py, species_accessories).
"""
import argparse
import json
from pathlib import Path

import placement_fit

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
PROPS = ASSETS/'yukkuri_props'


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def forms():
    """Accessory prefixes by form, for every runtime model that has a presentation."""
    living = read(ASSETS/'yukkuri_presentation/living.json')['variants']
    rows = {**living, **read(ASSETS/'yukkuri_presentation/subspecies.json')}
    return {form: tuple(row['accessory_prefixes']) for form, row in rows.items()
            if row.get('accessory_prefixes') and (ASSETS/'yukkuri'/f'{form}.json').is_file()}


def accessory(form, prefixes, fits):
    """The detached accessory prop of a form, or None for one that wears nothing removable."""
    vertices, parts = [], []
    for name, mesh in placement_fit.detached(ASSETS/'yukkuri'/f'{form}.json', prefixes, fits):
        parts.append({'name': name, 'start': len(vertices)//8, 'count': len(mesh)//8,
                      'texture': f'mcyukkuri:textures/entity/{form}/neutral.png'})
        vertices += mesh
    if not vertices:
        return None
    bounds = [[min(vertices[k::8]), max(vertices[k::8])] for k in range(3)]
    return {'format': 1, 'units_per_block': 16, 'vertices': vertices, 'parts': parts, 'bounds': bounds}


def outputs():
    fits, index, files = placement_fit.load(), {}, {}
    for form, prefixes in forms().items():
        # A house body's hat is part of its body mesh and never comes off as an item.
        if form.startswith('house_'):
            continue
        prop = accessory(form, prefixes, fits)
        if prop:
            files[PROPS/f'accessory_{form}.json'] = json.dumps(prop, separators=(',', ':'), allow_nan=False)+'\n'
            index[f'accessory_{form}'] = {'source_model': form}
    files[PROPS/'rounded-index.json'] = json.dumps(dict(sorted(index.items())), indent=2)+'\n'
    return files


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    files = outputs()
    stale = [path.name for path, text in files.items()
             if not path.is_file() or path.read_text(encoding='utf-8') != text]
    if args.check:
        if stale:
            raise SystemExit('Detached accessories differ; re-export: '+', '.join(stale))
    else:
        for path, text in files.items():
            path.write_text(text, encoding='utf-8', newline='\n')
    print(f'{len(files)-1} detached accessories '+('match.' if args.check else f'written ({len(stale)} changed).'))


if __name__ == '__main__':
    main()
