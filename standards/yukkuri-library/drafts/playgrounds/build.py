"""Playground equipment of the park: meshes, pixel textures, collision and data files.

16 units = one block, +Y up; a facility is entered from -Z and fits its 3 x 2 x 3 (slide 3 x 2 x 5) block footprint. Each toy has its own
module (tunnel.py, slide.py, trampoline.py, tub.py) built on the materials and mesh tools of surface.py. A toy may exist in more than one
style; every style keeps the same collision, heights and moving part, so STYLE below can be changed alone and exported again.
Palettes come solely from item-icons/draw.py, so an item icon and its placed toy share their colours.
--check verifies every export.
"""
import argparse, json, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path[:0] = [str(HERE), str(ROOT / 'scripts')]
from asset_export_checks import check_output, fingerprints, preserve_equivalent_png, preserve_negative_zero_mesh_json, provenance
from facility_outline import facility_outline
import slide, surface, trampoline, tub, tunnel
from surface import KIT, kit

SNAPSHOT = ROOT / 'art/props/playgrounds'
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
DATA = ROOT / 'src/main/resources/data/mcyukkuri'
SOURCES = [Path(m.__file__).resolve() for m in (surface, tunnel, slide, trampoline, tub)]

# The style that ships. ceramic_tunnel: glazed, brick; yukkuri_slide: log, joiner; yukkuri_trampoline: vinyl, timber; yukkuri_pool: enamel, cooper.
STYLE = {'ceramic_tunnel': 'glazed', 'yukkuri_slide': 'log', 'yukkuri_trampoline': 'vinyl', 'yukkuri_pool': 'cooper', 'yukkuri_pool_juice': None}


# ---- exports ----------------------------------------------------------------------------------------------------------
PROPS = {'ceramic_tunnel': tunnel.ceramic_tunnel, 'yukkuri_slide': slide.yukkuri_slide, 'yukkuri_trampoline': trampoline.yukkuri_trampoline,
         'yukkuri_pool': tub.yukkuri_pool, 'yukkuri_pool_juice': tub.yukkuri_pool_juice}
PLACED = ('ceramic_tunnel', 'yukkuri_slide', 'yukkuri_trampoline', 'yukkuri_pool')
# Cells PlayBlock spreads each facility over (x -1..1, y 0..1, z -depth..depth); the data outline uses the same grid.
DEPTHS = {'ceramic_tunnel': 1, 'yukkuri_slide': 2, 'yukkuri_trampoline': 1, 'yukkuri_pool': 1}
LABELS = {'ceramic_tunnel': ['陶管', 'Ceramic tunnel'], 'yukkuri_slide': ['油库里滑梯', 'Yukkuri slide'],
          'yukkuri_trampoline': ['油库里蹦床', 'Yukkuri trampoline'], 'yukkuri_pool': ['橙汁澡盆', 'Orange juice tub']}
INGREDIENTS = {'ceramic_tunnel': ['brick'] * 6, 'yukkuri_slide': ['#logs'] * 4 + ['stick'] * 2,
               'yukkuri_trampoline': ['string'] * 4 + ['slime_ball', 'iron_ingot'], 'yukkuri_pool': ['#planks'] * 4 + ['iron_ingot']}


def build(name, style=None):
    """(mesh, bbmodel, png, collision, parts summary) of one prop."""
    model, collision, extra = PROPS[name](style or STYLE[name])
    mesh, bb, png = model.export(extra.get('origin'))
    summary = [{'name': p['name'], 'unit': p['unit'], 'triangles': len(p['tris'])} for p in model.parts]
    return mesh, bb, png, collision, summary


def outputs():
    previous = provenance(SNAPSHOT / 'manifest.json')
    result, index, recipe = {}, {}, {}

    def emit(path, data):
        result[path] = (json.dumps(data, ensure_ascii=False, separators=(',', ':')) + '\n').encode()

    def emit_mesh(path, data):
        result[path] = preserve_negative_zero_mesh_json(path, (json.dumps(data, ensure_ascii=False, separators=(',', ':')) + '\n').encode())
    for name in PROPS:
        mesh, bb, png, collision, summary = build(name)
        recipe[name] = ({'style': STYLE[name]} if STYLE[name] else {}) | {'parts': summary} | ({'collision': collision} if collision is not None else {})
        texture = preserve_equivalent_png(ASSETS / f'textures/props/{name}.png', png)
        for folder in (HERE / 'assembled' / name, SNAPSHOT / 'selected' / name):
            emit(folder / f'{name}.bbmodel', bb)
            emit_mesh(folder / f'{name}.mesh.json', mesh)
            result[folder / 'texture.png'] = texture
        emit_mesh(ASSETS / f'yukkuri_props/{name}.json', mesh)
        result[ASSETS / f'textures/props/{name}.png'] = texture
        index[name] = {'bounds': mesh['bounds'], 'triangles': len(mesh['vertices']) // 24}
        if name not in PLACED:
            continue
        emit(ASSETS / f'models/item/{name}.json', {'parent': 'minecraft:builtin/entity', 'gui_light': 'front', 'textures': {'particle': f'mcyukkuri:props/{name}'}, 'display': {'gui': {'rotation': [25, 225, 0], 'scale': [.85, .85, .85]}}})
        emit(ASSETS / f'blockstates/{name}.json', {'variants': {'': {'model': f'mcyukkuri:block/{name}'}}})
        emit(ASSETS / f'models/block/{name}.json', {'textures': {'particle': f'mcyukkuri:props/{name}'}, 'elements': []})
        emit(DATA / f'loot_table/blocks/{name}.json', {'type': 'minecraft:block', 'pools': []})
        emit(DATA / f'playgrounds/{name}.json', {'outline': facility_outline(collision, DEPTHS[name]), 'collision': collision} | ({'tub': tub.tub_data()} if name == 'yukkuri_pool' else {}))
        emit(DATA / f'recipe/{name}.json', {'type': 'minecraft:crafting_shapeless', 'category': 'misc', 'ingredients': [{'tag': 'minecraft:' + x[1:]} if x[0] == '#' else {'item': 'minecraft:' + x} for x in INGREDIENTS[name]], 'result': {'id': 'mcyukkuri:' + name, 'count': 1}})
    emit(HERE / 'recipe.json', {'status': 'pending-review', 'units_per_block': 16, 'props': recipe})
    emit(ASSETS / 'yukkuri_props/playgrounds-index.json', index)
    for i, locale in enumerate(('zh_cn', 'en_us')):
        path = ASSETS / f'lang/{locale}.json'
        existing = json.loads(path.read_text(encoding='utf8'))
        strings = {'item.mcyukkuri.' + name: labels[i] for name, labels in LABELS.items()}
        strings.update({'block.mcyukkuri.' + name: labels[i] for name, labels in LABELS.items()})
        strings.update({'activity.mcyukkuri.' + key: values[i] for key, values in {'tunnel': ['穿过管道', 'Passing through a tunnel'], 'slide_climb': ['登上滑梯', 'Climbing the slide'],
            'slide_down': ['顺坡滑下', 'Sliding down'], 'trampoline': ['玩蹦床', 'Bouncing on a trampoline'], 'tub_climb': ['爬进澡盆', 'Climbing into the tub'], 'juice_soak': ['泡橙汁澡', 'Soaking in orange juice']}.items()})
        strings.update({'play.mcyukkuri.no_space': ['需要平坦、空旷的 %s×%s×%s 空间', 'Needs a clear, supported %s×%s×%s space'][i],
                        'play.mcyukkuri.pool': ['橙汁澡盆：%s／%s 份橙汁。右键用橙汁一瓶补一份；油库会自己爬进去泡澡。', 'Orange juice tub: %s/%s portions of juice. Use orange juice on it, one bottle per portion; yukkuri climb in to soak on their own.'][i],
                        'play.mcyukkuri.pool_full': ['澡盆已经满了', 'The tub is full'][i]})
        changed = any(existing.get(k) != v for k, v in strings.items())
        existing.update(strings)
        if changed:
            result[path] = (json.dumps(existing, ensure_ascii=False, indent=2) + '\n').encode()
    emit(SNAPSHOT / 'manifest.json', {'status': 'pending-review-game-adaptation', 'source': HERE.relative_to(ROOT).as_posix() + '/build.py',
        'inputs': fingerprints(ROOT, {p: p.read_bytes() for p in (Path(__file__).resolve(), *SOURCES, KIT, kit.DRAW)}, previous.get('inputs', {})),
        'files': fingerprints(ROOT, {p: v for p, v in result.items() if p.parent.name != 'lang'}, previous.get('files', {}))})
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    changed = []
    for path, data in outputs().items():
        if not check_output(path, data):
            changed.append(path.relative_to(ROOT).as_posix())
            if not args.check:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
    if args.check and changed:
        raise SystemExit('Stale exports: ' + ', '.join(changed))
    print(f'Playgrounds: {len(PROPS)} models; {len(changed)} files ' + ('differ' if args.check else 'written'))
