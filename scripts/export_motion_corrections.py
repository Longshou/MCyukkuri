"""Compile selected motion overrides, the v10 whole-body puff and the world-setting clips (with Marisa's braid-and-hat clips); base models stay untouched.

Reads the contact-safe recipe and all selected runtime models with the placement
fit spliced in (scripts/placement_fit.py), the meshes the game shows. Writes the motion
resource, copies of the open-eye puff atlases and the source manifest.
--check is read-only. Never launches a game or UI.
"""
from pathlib import Path
import argparse, hashlib, json, runpy
import placement_fit
from motion_compile_cache import MotionCache
import headless_server as server

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT/'standards/yukkuri-library/motions/variants/contact-safe'
LORE = ROOT/'standards/yukkuri-library/motions/variants/lore'
# What the paddle clips are authored and gated against (aquatic_tools: hull_forms, hull_gate, paddle_tracks).
PRESENTATION = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation'
BRAID_RESCUE = ROOT/'standards/yukkuri-library/interactions/braid-water-rescue'
HULL_BOUNDS = PRESENTATION/'hull_bounds/aquatic_basin_hat_turned.json'
AQUATIC_INPUTS = [PRESENTATION/'braid_rescue.json', HULL_BOUNDS, PRESENTATION.parent/'yukkuri_props/aquatic_basin_hat.json']
VESSEL = ROOT/'standards/yukkuri-library/interactions/marisa-hat-vessel/geometry.json'
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
OUTPUT = ASSETS/'yukkuri_presentation/motion_corrections.json'
MANIFEST = ROOT/'art/source/motion-corrections/manifest.json'


def sha(path): return hashlib.sha256(path.read_bytes()).hexdigest()
def rel(path): return path.relative_to(ROOT).as_posix()




def main():
    server.below_normal_priority()
    parser = argparse.ArgumentParser(description=__doc__); parser.add_argument('--check', action='store_true')
    parser.add_argument('--only', help='comma-separated model ids; alone it writes nothing, use with --trial')
    parser.add_argument('--update-only', help='Rebuild these changed models in place, preserving all other selected clips')
    parser.add_argument('--trial', help='write a trial resource and textures to this directory, never the runtime')
    parser.add_argument('--fit', help='placement fit resource to author against (default: the runtime one)')
    parser.add_argument('--full', action='store_true', help='Recompile every stage, ignoring cached results')
    args = parser.parse_args()
    source_files = [SOURCE/'recipe.json', SOURCE/'author.py', SOURCE/'braid_chain.py', LORE/'recipe.json', LORE/'author.py', LORE/'aquatic_tools.py', LORE/'hat.py', VESSEL, Path(__file__), *AQUATIC_INPUTS]
    source_hashes = {path: sha(path) for path in source_files}
    cfg = json.loads((SOURCE/'recipe.json').read_text(encoding='utf-8'))
    compile_revision = runpy.run_path(str(SOURCE/'author.py'))['compile_revision']
    lore_author = runpy.run_path(str(LORE/'author.py'))
    resource_revision = lore_author['RUNTIME_REVISION']
    if args.update_only and (args.only or args.trial):
        parser.error('--update-only cannot be combined with --only or --trial')
    only = set((args.update_only or args.only).split(',')) if args.update_only or args.only else None
    models, inputs, textures = {}, {}, {}
    # Cheeks, side-lock swings and obstacles are authored on the placement-fitted meshes the game shows.
    fit_path = Path(args.fit) if args.fit else placement_fit.RESOURCE
    source_hashes[fit_path] = sha(fit_path)
    fits = placement_fit.load(fit_path)
    # Hash compiler modules and external geometry, not the monolithic lore recipe:
    # lore_inputs records each clip and its actual recipe dependencies separately. The lore clip modules
    # are hashed per clip in lore_author.fingerprints (author.py clip functions, hat.py, braid_keys.py and
    # the aquatic clip poses); only the aquatic_tools helpers every track pass reaches stay in this scope.
    per_clip = {LORE/name for name in ('author.py', 'hat.py', 'aquatic_tools.py', 'braid_keys.py')}
    compiler_inputs = [SOURCE/'author.py', SOURCE/'braid_chain.py', *per_clip,
                       Path(__file__), ROOT/'scripts/motion_compile_cache.py', Path(placement_fit.__file__),
                       ROOT/'standards/yukkuri-library/body-standard/features/marisa-single-braid/check_runtime_clearance.py',
                       VESSEL, *AQUATIC_INPUTS, PRESENTATION/'hat_vessel.json', PRESENTATION/'living.json']
    compiler_hashes = {rel(path): sha(path) for path in compiler_inputs if path not in per_clip}
    compiler_hashes['lore-aquatic-shared'] = lore_author['fingerprints']()['aquatic_shared']
    source_hashes.update({path: sha(path) for path in compiler_inputs})
    caches = []
    for path in sorted((ASSETS/'yukkuri').glob('*.json')):
        model_hash = sha(path)
        source_hashes[path] = model_hash
        model = json.loads(path.read_text(encoding='utf-8'))
        if not all(k in model for k in ['bones', 'clips', 'weights']):
            continue
        model = placement_fit.fitted(path, fits)
        ident = model['id']
        if only and ident not in only:
            continue
        tex = ASSETS/'textures/entity'/ident
        source = tex/'puff_open.png'
        source_hashes[source] = sha(source)
        png = source.read_bytes()
        cache = MotionCache(ROOT/'.local/cache/motion-compile',
                            [compiler_hashes, cfg, model_hash, fits.get(ident),
                             sorted(p.name for p in tex.glob('*.png'))], full=args.full)
        caches.append(cache)
        models[ident] = compile_revision(model, cfg, cache=cache)
        textures[ident] = png
        inputs[ident] = {'model': rel(path), 'sha256': model_hash, 'placement_fit': ident in fits,
                         'expression_sources': {'cheek_puff': rel(source)},
                         'expression_source_sha256': {'puff_open': source_hashes[source]},
                         'texture': rel(tex/'cheek_puff.png'), 'texture_sha256': hashlib.sha256(png).hexdigest()}
        print(ident, 'puff', models[ident]['clips']['puff']['expression_spans'], flush=True)
    skipped = sum(c.write_failures for c in caches)
    print(f'motion cache: {sum(c.misses for c in caches)} recompiled, {sum(c.hits for c in caches)} reused'
          + (f', {skipped} skipped (write refused)' if skipped else ''), flush=True)
    assert all(sha(path) == fingerprint for path, fingerprint in source_hashes.items()), 'Motion source changed during export; rerun from the current source'
    payload = json.dumps({'format': 2, 'revision': resource_revision, 'models': models}, separators=(',', ':'), ensure_ascii=False)+'\n'
    if args.trial:
        trial = Path(args.trial); (trial/'textures').mkdir(parents=True, exist_ok=True)
        (trial/'motion_corrections.json').write_text(payload, encoding='utf-8', newline='\n')
        for ident, png in textures.items():
            (trial/'textures'/ident).mkdir(parents=True, exist_ok=True); (trial/'textures'/ident/'cheek_puff.png').write_bytes(png)
        return
    if only and not args.update_only:
        return
    manifest = {'status': 'pending_user_review', 'geometry_modified': False, 'runtime_morph_geometry_modified': False,
                'geometry_note': 'The whole-body puff is a root transform clip. cheek_puff shares the puff_open atlas and geometry.',
                'recipe': rel(SOURCE/'recipe.json'), 'recipe_sha256': sha(SOURCE/'recipe.json'),
                'author': rel(SOURCE/'author.py'), 'author_sha256': sha(SOURCE/'author.py'),
                'braid_chain': rel(SOURCE/'braid_chain.py'), 'braid_chain_sha256': sha(SOURCE/'braid_chain.py'),
                'lore_recipe': rel(LORE/'recipe.json'), 'lore_recipe_sha256': sha(LORE/'recipe.json'),
                'lore_author': rel(LORE/'author.py'), 'lore_author_sha256': sha(LORE/'author.py'),
                'lore_hat': rel(LORE/'hat.py'), 'lore_hat_sha256': sha(LORE/'hat.py'),
                'hat_vessel': rel(VESSEL), 'hat_vessel_sha256': sha(VESSEL),
                'aquatic_hull_bounds': rel(HULL_BOUNDS), 'aquatic_hull_bounds_sha256': sha(HULL_BOUNDS),
                'lore_aquatic_tools': rel(LORE/'aquatic_tools.py'), 'lore_aquatic_tools_sha256': sha(LORE/'aquatic_tools.py'),
                'braid_rescue_recipe': rel(BRAID_RESCUE/'recipe.json'), 'braid_rescue_recipe_sha256': sha(BRAID_RESCUE/'recipe.json'),
                'braid_rescue_author': rel(BRAID_RESCUE/'author.py'), 'braid_rescue_author_sha256': sha(BRAID_RESCUE/'author.py'),
                'braid_rescue_geometry': rel(AQUATIC_INPUTS[0]), 'braid_rescue_geometry_sha256': sha(AQUATIC_INPUTS[0]),
                'exporter': rel(Path(__file__)), 'exporter_sha256': sha(Path(__file__)),
                'placement_fit': rel(fit_path), 'placement_fit_sha256': sha(fit_path),
                'runtime': rel(OUTPUT), 'runtime_sha256': hashlib.sha256(payload.encode()).hexdigest(), 'models': inputs}
    for field, filename in (('birth_pose', 'live_birth_pose.json'), ('side_profile', 'side_profile.json')):
        derived = PRESENTATION/filename
        manifest[field] = rel(derived)
        manifest[field+'_sha256'] = sha(derived)
    if args.update_only:
        previous = json.loads(OUTPUT.read_text(encoding='utf-8'))
        previous['models'].update(models)
        payload = json.dumps(previous, separators=(',', ':'), ensure_ascii=False)+'\n'
        preserved = json.loads(MANIFEST.read_text(encoding='utf-8'))
        preserved['models'].update(inputs)
        preserved.update(exporter=manifest['exporter'], exporter_sha256=manifest['exporter_sha256'],
                         runtime_sha256=hashlib.sha256(payload.encode()).hexdigest())
        manifest = preserved
    records = [(OUTPUT, payload), (MANIFEST, json.dumps(manifest, ensure_ascii=False, indent=2)+'\n')]
    for ident, png in textures.items():
        target = ASSETS/'textures/entity'/ident/'cheek_puff.png'
        if args.check:
            assert target.read_bytes() == png, f'Stale cheek texture: {ident}'
        else:
            target.write_bytes(png)
    for path, text in records:
        if args.check:
            assert sha(path) == hashlib.sha256(text.encode('utf-8')).hexdigest(), f'Stale export: {rel(path)}'
        else:
            path.parent.mkdir(parents=True, exist_ok=True); path.write_text(text, encoding='utf-8', newline='\n')


if __name__ == '__main__':
    main()
