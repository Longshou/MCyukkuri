"""Disposable content-addressed motion compilation stages (never runtime authority).

One cache in the main checkout serves every worktree, so a key holds content and repository-relative names only.
Exporters that walk the models compile them in a few processes (map_models).
"""
from concurrent.futures import ProcessPoolExecutor
from contextlib import redirect_stdout
from functools import partial
import hashlib
import io
import json
import os
from pathlib import Path
import tempfile
import time


def encoded(value):
    return json.dumps(value, ensure_ascii=False, separators=(',', ':'), allow_nan=False).encode('utf-8')


def fingerprint(value):
    return hashlib.sha256(encoded(value)).hexdigest()


class MotionCache:
    def __init__(self, directory, scope, full=False):
        self.directory = Path(directory)
        self.scope = fingerprint(scope)
        self.full = full
        self.hits = self.misses = self.write_failures = 0

    def key(self, stage, name, inputs):
        return fingerprint([self.scope, stage, name, inputs])

    def get(self, key):
        path = self.directory/key[:2]/(key+'.json')
        if not self.full and path.exists():
            # Cache files are an external boundary: torn, stale or edited entries
            # must never become trusted compiler results.
            try:
                entry = json.loads(path.read_bytes())
                if entry['input'] == key and entry['sha256'] == fingerprint(entry['value']):
                    self.hits += 1
                    return entry['value']
            except (OSError, ValueError, KeyError, TypeError):
                # A file locked by antivirus is a miss, never a build failure.
                pass
        self.misses += 1
        return None

    def put(self, key, value):
        path = self.directory/key[:2]/(key+'.json')
        path.parent.mkdir(parents=True, exist_ok=True)
        data = encoded(dict(input=key, sha256=fingerprint(value), value=value))
        # Concurrent exporters can publish the same content without partial reads.
        fd, temporary = tempfile.mkstemp(dir=path.parent, suffix='.tmp')
        try:
            with os.fdopen(fd, 'wb') as stream:
                stream.write(data)
            # Antivirus briefly locks fresh files on some machines. Caching is an
            # optimisation: retry briefly, then skip the entry instead of failing.
            for delay in (0.05, 0.1, 0.2, None):
                try:
                    os.replace(temporary, path)
                    break
                except OSError:
                    if delay is None:
                        self.write_failures += 1
                    else:
                        time.sleep(delay)
        finally:
            # A temp file the locks still hold stays behind; it is never read as an entry.
            try:
                Path(temporary).unlink(missing_ok=True)
            except OSError:
                pass

    def memo(self, stage, name, inputs, build):
        key = self.key(stage, name, inputs)
        value = self.get(key)
        if value is None:
            value = build()
            self.put(key, value)
        return value


def compiler_scope(root, aquatic_shared):
    """What every motion compile depends on besides its recipe entries and its model: (the source files, their
    hashes for the cache scope). The lore clip modules are hashed per clip (lore author.fingerprints), so of them
    only `aquatic_shared`, the aquatic_tools helpers every track pass reaches, is in the scope."""
    import pose_check
    library = root/'standards/yukkuri-library'
    contact, lore = library/'motions/variants/contact-safe', library/'motions/variants/lore'
    presentation = root/'src/main/resources/assets/mcyukkuri/yukkuri_presentation'
    per_clip = [lore/name for name in ('author.py', 'hat.py', 'stick.py', 'aquatic_tools.py', 'braid_keys.py')]
    shared = [contact/'author.py', contact/'braid_chain.py', library/'motion_library.py',
              root/'scripts/motion_compile_cache.py', root/'scripts/placement_fit.py',
              library/'body-standard/features/marisa-single-braid/check_runtime_clearance.py',
              library/'interactions/marisa-hat-vessel/geometry.json', presentation/'braid_rescue.json',
              presentation/'hull_bounds/aquatic_basin_hat_turned.json',
              presentation.parent/'yukkuri_props/aquatic_basin_hat.json', presentation/'hat_vessel.json',
              presentation/'living.json',
              # The pose core the braid chains and hulls are measured by, and the model match of the fit.
              *pose_check.preview_sources(), root/'scripts/runtime_model_fingerprint.py']
    hashes = {path.relative_to(root).as_posix(): hashlib.sha256(path.read_bytes()).hexdigest() for path in shared}
    hashes['lore-aquatic-shared'] = aquatic_shared
    return [*shared, *per_clip], hashes


def shared_cache(root, scope, full=False):
    """The cache every worktree of this repository reads and fills."""
    from headless_server import git_common_root
    return MotionCache(git_common_root(root)/'.local/cache/motion-compile', scope, full=full)


def model_cache(root, ident, model_hash, fit, scope, full=False):
    """One model's cache: `scope` plus its file, its placement fit and the face textures it has."""
    textures = root/'src/main/resources/assets/mcyukkuri/textures/entity'/ident
    return shared_cache(root, [*scope, model_hash, fit, sorted(p.name for p in textures.glob('*.png'))], full)


def _captured(work, args):
    log = io.StringIO()
    try:
        with redirect_stdout(log):
            value, cache = work(*args)
    except BaseException:
        print(log.getvalue(), end='', flush=True)
        raise
    return value, log.getvalue(), (cache.hits, cache.misses, cache.write_failures)


def map_models(work, models, jobs=4):
    """Run work(*models[ident]) -> (value, its cache) for every model in `jobs` processes. Yields (ident, value) in
    the order of `models`, each after the lines that model printed, then prints what the cache saved. `work` is a
    module-level function of an importable module or of the script itself."""
    import pose_check
    # Compiled once here, so the workers never build the pose core into the same folder together.
    pose_check.java_command()
    totals = [0, 0, 0]
    with ProcessPoolExecutor(max_workers=jobs) as pool:
        for ident, (value, log, counts) in zip(models, pool.map(partial(_captured, work), models.values())):
            totals = [a+b for a, b in zip(totals, counts)]
            print(log, end='')
            yield ident, value
    hits, misses, skipped = totals
    print(f'motion cache: {misses} recompiled, {hits} reused'
          + (f', {skipped} skipped (write refused)' if skipped else ''), flush=True)


def lore_inputs(cfg, name):
    """Recipe dependencies read by base inheritance, mirrors and aquatic stowing."""
    dependencies = {}
    def visit(ident):
        if ident in dependencies:
            return
        clip = cfg['clips'][ident]
        dependencies[ident] = clip
        if 'base' in clip:
            visit(clip['base'])
        if 'mirror' in clip:
            visit(clip['mirror']['of'])
        for variant in clip.get('variants', {}).values():
            if 'mirror' in variant:
                visit(variant['mirror']['of'])
    visit(name)
    # aquatic_tools.HOLD is used by stow_tracks; these are also the two
    # starting poses replayed by stow_gate. Track their recipes transitively.
    if any('hat' in c for c in dependencies.values()):
        visit('braid_item_hold')
        visit('boat_paddle')
    if name in ('braid_item_hold', 'boat_paddle'):
        visit('braid_item_hold')
    # These fields describe publication, not the sampled motion. In particular,
    # motion packages bump runtime_revision (and sometimes revision) alongside
    # their one-clip edits; neither is read by the compiler.
    metadata = ('clips', 'export_families', 'version', 'runtime_revision', 'revision', 'status', 'note')
    # A clip built on a toilet-contact pose (author.toilet_pose: the boat rump dance on boat_toilet) also depends on that clip's keys.
    # (base_pose alone also names a lore pose in other clips; base_tick marks the toilet-contact one.)
    shared = {c['base_pose']: toilet_contact_clip(c['base_pose']) for c in dependencies.values() if 'base_tick' in c}
    return [{k: v for k, v in cfg.items() if k not in metadata}, dependencies] + ([shared] if shared else [])


def toilet_contact_clip(name):
    path = Path(__file__).resolve().parents[1]/'standards/yukkuri-library/interactions/toilet-contact/recipe.json'
    return json.loads(path.read_text(encoding='utf-8'))['clips'][name]
