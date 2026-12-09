"""Per-family export stamps built on existing ledgers and Git blob OIDs.

Each family writes one small JSON stamp under ``art/registry/stamps/``.
When an exporter already maintains a provenance/manifest ledger, the stamp
references that ledger (its blob OID plus Merkle digests over its input/output
paths) rather than duplicating per-file hashes in a second ledger.
"""
import ast
from bisect import bisect_left, insort
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess

from export_registry import save as write_json
from runtime_model_fingerprint import matches_model_fingerprint

STAMP_DIR = 'art/registry/stamps'
LORE = 'standards/yukkuri-library/motions/variants/lore'
ASSETS = 'src/main/resources/assets/mcyukkuri'
DATA = 'src/main/resources/data/mcyukkuri'
PRESENTATION = ASSETS + '/yukkuri_presentation'
TEXT_FINGERPRINT_EXTS = {'.json', '.py', '.bbmodel'}
CODE_EXTS = {'.py', '.cjs', '.mjs', '.js', '.java'}
BUCKET_LIMIT = 64

READONLY_ROWS = {
    'library-validation', 'prop-mesh-lint', 'face-fit', 'presentation-data',
    'asset-index', 'presentation-literal', 'face-layer-lint',
    'source:art/props/family-life/stem_growth.py',
}

# Rows whose scripts dynamically load modules/scripts that static AST/regex scans miss.
EXTRA_CODE = {
    'human-world': (
        'art/structures/human-world/check_town.py',
        'art/structures/human-world/author_*.py',
        'art/structures/human-world/build.py',
        'art/structures/human-world/palette.py',
        'art/structures/human-world/town_pools.py',
        'art/structures/human-world/check_structure.py',
        'standards/yukkuri-library/tools/author_human_npcs.py',
        'standards/yukkuri-library/tools/author_staff_skins.py',
    ),
    'factory-art': (
        'art/props/factory-machines/build.py',
        'art/props/factory-items/build.py',
        'art/structures/human-world/author_factory.py',
        'art/structures/human-world/build.py',
        'art/structures/human-world/palette.py',
    ),
    'motion-corrections': (
        'standards/yukkuri-library/motions/variants/contact-safe/author.py',
        'standards/yukkuri-library/motions/variants/contact-safe/braid_chain.py',
        'standards/yukkuri-library/motions/variants/lore/author.py',
        'standards/yukkuri-library/motions/variants/lore/hat.py',
        'standards/yukkuri-library/motions/variants/lore/aquatic_tools.py',
        'standards/yukkuri-library/motions/variants/lore/braid_keys.py',
        'standards/yukkuri-library/interactions/braid-water-rescue/author.py',
        'standards/yukkuri-library/body-standard/features/marisa-single-braid/check_runtime_clearance.py',
    ),
}

LORE_EXTRA_CODE = (
    'standards/yukkuri-library/motions/variants/contact-safe/author.py',
    'standards/yukkuri-library/motions/variants/contact-safe/braid_chain.py',
    'standards/yukkuri-library/motions/variants/lore/hat.py',
    'standards/yukkuri-library/motions/variants/lore/aquatic_tools.py',
    'standards/yukkuri-library/motions/variants/lore/braid_keys.py',
    'standards/yukkuri-library/motions/variants/lore/side_profile.py',
    'standards/yukkuri-library/interactions/braid-water-rescue/author.py',
    'standards/yukkuri-library/body-standard/features/marisa-single-braid/check_runtime_clearance.py',
    'scripts/placement_fit.py',
    'scripts/pose_client.py',
)

# Existing authoritative ledgers: (ledger_path, kind). The stamp references them
# instead of copying their per-file hashes.
LEDGER_SPECS = {
    'living-assets': ('art/props/care-facilities/provenance.json', 'provenance'),
    'family-assets': ('art/props/family-life/provenance.json', 'provenance'),
    'house-assets': ('art/props/house-care/provenance.json', 'house_care'),
    'peripheral-assets': ('art/props/runtime-peripheral/provenance.json', 'provenance'),
    'pet-goods-icons': ('art/props/pet-goods/provenance.json', 'provenance'),
    'supply-icons': ('art/props/supply-icons/provenance.json', 'provenance'),
    'item-icons': ('art/props/item-icons/provenance.json', 'provenance'),
    'placement-fit': ('art/source/placement-fit/manifest.json', 'placement_fit'),
    'motion-corrections': ('art/source/motion-corrections/manifest.json', 'motion_corrections'),
    'wound-surfaces': ('art/props/body-wounds/provenance.json', 'body_wounds'),
    'predator-assets': ('art/source/predator-runtime/provenance.json', 'predator'),
    'subspecies': ('art/source/subspecies-runtime/manifest.json', 'subspecies_textures'),
    'ecology-audio': ('art/audio/ecology/manifest.json', 'ecology_audio'),
    'human-world': ('art/structures/human-world/exports.json', 'human_world'),
    'source:art/props/junk-headwear/build.py': ('art/props/junk-headwear/provenance.json', 'provenance'),
    'source:art/props/body-marks/build.py': ('art/props/body-marks/provenance.json', 'single_output'),
    'source:art/props/predators/build.py': ('art/props/predators/provenance.json', 'predator_props'),
    'source:art/props/family-life/export_shed_stem.py': ('art/props/family-life/shed-stem-provenance.json', 'shed_stem'),
    'source:art/props/ui/author_shop_ui.py': ('art/props/ui/manifest.json', 'provenance'),
    'source:standards/yukkuri-library/interactions/marisa-hat-vessel/build.py': (
        'standards/yukkuri-library/interactions/marisa-hat-vessel/manifest.json', 'provenance'),
    'source:standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py': (
        'art/source/aquatic-basin-hat/manifest.json', 'provenance'),
    'source:standards/yukkuri-library/ecology/house-nest/build.py': ('art/source/house-ecology/manifest.json', 'provenance'),
    'source:standards/yukkuri-library/ecology/house-repellent/build.py': ('art/source/house-repellent/manifest.json', 'provenance'),
    'source:standards/yukkuri-library/drafts/playgrounds/build.py': ('art/props/playgrounds/manifest.json', 'manifest_files'),
    'source:standards/yukkuri-library/drafts/cold-storage/build.py': ('art/props/cold-storage/manifest.json', 'provenance'),
    'source:standards/yukkuri-library/drafts/consumables/build.py': ('art/props/consumables/manifest.json', 'manifest_files'),
    'source:standards/yukkuri-library/drafts/care-expansion/build.py': ('art/props/care-expansion/manifest.json', 'manifest_files'),
    'source:standards/yukkuri-library/drafts/operation-tools/build.py': ('art/props/operation-tools/manifest.json', 'manifest_files'),
    'source:standards/yukkuri-library/drafts/care-props/large_nests.py': ('art/props/large-nests/manifest.json', 'manifest_files'),
    'source:standards/yukkuri-library/drafts/remains/export.py': ('art/source/remains/manifest.json', 'remains_export'),
    'source:standards/yukkuri-library/drafts/body-marks/export_wounds.py': ('art/source/body-wound-materials/manifest.json', 'wound_materials'),
    'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/build.py': (
        'standards/yukkuri-library/drafts/body-marks/hair-wounds/assembled/manifest.json', 'hair_wounds'),
    'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/select_runtime.py': (
        'art/source/hair-wounds/manifest.json', 'manifest_files'),
    'source:standards/yukkuri-library/expressions/derived/faces.py': (
        'standards/yukkuri-library/expressions/derived/manifest.json', 'derived_faces'),
}

# Exact dedicated output paths/dirs for checkable rows that do not have a complete
# output-listing ledger (avoids hashing shared multi-writer directories).
EXACT_OUTPUTS = {
    'badges': (
        ASSETS + '/yukkuri/badge_mounts.json',
        ASSETS + '/textures/item/badge_handbook.png',
        ASSETS + '/models/item/badge_handbook.json',
        DATA + '/recipe/badge_handbook.json',
        'art/props/badges/badge_handbook.png',
    ),
    'hat-damage': (
        PRESENTATION + '/hat_damage.json',
        ASSETS + '/yukkuri_props/accessory_shard.json',
        ASSETS + '/yukkuri_props/hat-damage-index.json',
        ASSETS + '/models/item/accessory_shard.json',
        ASSETS + '/textures/props/accessory_shard.png',
        ASSETS + '/textures/props/hat_damage_inner.png',
    ),
    'moments': (
        PRESENTATION + '/moments.json',
        PRESENTATION + '/holds.json',
        PRESENTATION + '/state_overrides.json',
        PRESENTATION + '/presentation_fit.json',
    ),
    'house-ecology': (PRESENTATION + '/house_ecology.json',),
    'adult-states': (
        'art/source/adult-states/',
        PRESENTATION + '/adult_states.json',
        ASSETS + '/textures/effects/hatujyou_rot.png',
        ASSETS + '/textures/entity/alice/state_recover.png',
        ASSETS + '/textures/entity/alice/open_drool.png',
        ASSETS + '/textures/entity/alice/squeezed_cry_tears.png',
        ASSETS + '/textures/entity/reimu/squeezed_cry_tears.png',
        ASSETS + '/textures/entity/marisa/squeezed_cry_tears.png',
        ASSETS + '/textures/entity/chen/squeezed_cry_tears.png',
        ASSETS + '/textures/entity/patchouli/squeezed_cry_tears.png',
        ASSETS + '/textures/entity/marisa_tsumuri/squeezed_cry_tears.png',
    ),
    'alice-appearance': (
        'standards/yukkuri-library/assembled/alice/',
        'art/source/rounded-runtime/alice/',
        'standards/yukkuri-library/drafts/rapem-alice/variant/breeding_period.png',
        'standards/yukkuri-library/drafts/rapem-alice/variant/state_recover.png',
        ASSETS + '/textures/entity/alice/',
    ),
    'dialogue': (
        ASSETS + '/dialogue/',
        ASSETS + '/sounds/voice/',
    ),
    'source:standards/yukkuri-library/interactions/toilet-contact/build.py': (
        PRESENTATION + '/toilet_contact.json',
        ASSETS + '/textures/entity/care_tongue.png',
        'art/source/toilet-contact/recipe.json',
        'art/source/toilet-contact/manifest.json',
    ),
    'source:standards/yukkuri-library/interactions/aquatic-marisa-hat/build.py': (
        'standards/yukkuri-library/interactions/aquatic-marisa-hat/geometry.json',
    ),
    'source:standards/yukkuri-library/subspecies/rare-forms/build.py': (
        'standards/yukkuri-library/subspecies/rare-forms/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/remains/build.py': (
        'standards/yukkuri-library/drafts/remains/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/care-props/build.py': (
        'art/props/runtime-peripheral/selected/',
        'art/props/runtime-peripheral/selection.json',
        'art/props/pet-goods/candy.png',
        'art/props/pet-goods/pudding.png',
        'art/props/pet-goods/swaddle_cloth.png',
        PRESENTATION + '/care_collision.json',
    ),
    'source:art/props/cold-storage/export_guide.py': (
        DATA + '/advancement/survival/',
        DATA + '/advancement/recipes/cold_storage.json',
    ),
    'source:art/props/body-marks/core_filling.py': (
        ASSETS + '/yukkuri_props/core_filling.json',
        ASSETS + '/yukkuri_props/body-index.json',
        ASSETS + '/textures/effects/leak_splat.png',
        ASSETS + '/textures/props/core_filling*.png',
    ),
    'source:standards/yukkuri-library/emotes/emotes.py': (
        'standards/yukkuri-library/emotes/assembled/',
        ASSETS + '/textures/emote/atlas.png',
        ASSETS + '/textures/emote/emotes.json',
    ),
    'source:standards/yukkuri-library/drafts/care-props/wear.py': (
        'art/props/pet-goods/swaddle_leaf_wear.png',
        'art/props/pet-goods/swaddle_trim.png',
        'art/props/pet-goods/leash_rope.png',
        'art/props/pet-goods/cold_stiff_ice.png',
        'art/props/pet-goods/swaddle/',
    ),
    'source:standards/yukkuri-library/drafts/care-props/supplies.py': (
        'art/props/supply-icons/*.png',
    ),
    'source:standards/yukkuri-library/drafts/item-icons/draw.py': (
        'art/props/item-icons/*.png',
    ),
    'source:art/props/family-life/fit_stem.py': (),
}

# Subdirectories under a row's source dir that are generated by other tools or
# are this row's own output tree (not inputs).
INPUT_EXCLUDES = {
    'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/build.py': (
        'standards/yukkuri-library/drafts/body-marks/hair-wounds/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/remains/build.py': (
        'standards/yukkuri-library/drafts/remains/assembled/',
    ),
    'source:standards/yukkuri-library/subspecies/rare-forms/build.py': (
        'standards/yukkuri-library/subspecies/rare-forms/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/care-props/build.py': (
        'art/props/runtime-peripheral/selected/',
    ),
    'source:art/props/family-life/fit_stem.py': (
        'art/props/family-life/recipe.json',
        'standards/yukkuri-v1/components/common/stem.json',
    ),
    'source:standards/yukkuri-library/drafts/playgrounds/build.py': (
        'standards/yukkuri-library/drafts/playgrounds/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/consumables/build.py': (
        'standards/yukkuri-library/drafts/consumables/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/care-expansion/build.py': (
        'standards/yukkuri-library/drafts/care-expansion/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/operation-tools/build.py': (
        'standards/yukkuri-library/drafts/operation-tools/assembled/',
    ),
    'source:standards/yukkuri-library/drafts/cold-storage/build.py': (
        'standards/yukkuri-library/drafts/cold-storage/assembled/',
    ),
    'source:standards/yukkuri-library/ecology/house-nest/build.py': (
        'standards/yukkuri-library/ecology/house-nest/assembled/',
    ),
    'source:art/props/predators/build.py': (
        'art/props/predators/assembled/',
    ),
    'source:art/props/junk-headwear/build.py': (
        'art/props/junk-headwear/assembled/',
    ),
    'source:standards/yukkuri-library/emotes/emotes.py': (
        'standards/yukkuri-library/emotes/assembled/',
    ),
    'factory-art': (
        'art/props/factory-machines/textures/',
        'art/props/factory-items/snapshots/',
        'art/props/factory-machines/manifest.json',
        'art/props/factory-items/manifest.json',
    ),
    'human-world': (
        'art/structures/human-world/products/',
        'art/structures/human-world/exports.json',
        'art/structures/human-world/manifest.json',
        'art/structures/human-world/factory-exports.json',
    ),
    'dialogue': (
        ASSETS + '/sounds/voice/',
    ),
    'motion-corrections': (
        ASSETS + '/textures/entity/',
    ),
    'source:standards/yukkuri-library/expressions/derived/faces.py': (
        'standards/yukkuri-library/expressions/derived/manifest.json',
        ASSETS + '/textures/entity/',
    ),
}


TRACE_TOOLS = Path(__file__).resolve().parent / 'export_trace'
TRACE_SKIP = ('.git/', '.local/', '.worktrees/')


def trace_environment(env, folder):
    """Environment that makes every Python and Node process of one exporter run log its reads into folder."""
    folder = Path(folder)
    shutil.rmtree(folder, ignore_errors=True)
    folder.mkdir(parents=True, exist_ok=True)
    env = dict(env)
    env['EXPORT_TRACE_DIR'] = str(folder)
    env['PYTHONPATH'] = os.pathsep.join(p for p in (env.get('PYTHONPATH', ''), str(TRACE_TOOLS)) if p)
    preload = '--require=' + (TRACE_TOOLS / 'preload.cjs').as_posix()
    env['NODE_OPTIONS'] = ' '.join(p for p in (env.get('NODE_OPTIONS', ''), preload) if p)
    return env


def trace_folder(logs, ident):
    return Path(logs) / (re.sub(r'[^a-zA-Z0-9_-]', '_', ident) + '.trace')


def load_trace(folder, root):
    """Repo-relative view of one traced run: {'reads', 'writes', 'listed', 'untraced'} sets, or None when absent.

    A path outside the repository, under .git/.local/.worktrees or a bytecode cache is not an input."""
    folder = Path(folder)
    files = sorted(folder.glob('*.txt')) if folder.is_dir() else []
    if not files:
        return None
    base = Path(root).resolve().as_posix().rstrip('/') + '/'
    fold = (lambda s: s.lower()) if os.name == 'nt' else (lambda s: s)
    out = {'reads': set(), 'writes': set(), 'listed': set(), 'untraced': set()}
    kinds = {'R': 'reads', 'W': 'writes', 'L': 'listed', 'P': 'untraced'}
    for file in files:
        for line in file.read_text(encoding='utf-8', errors='replace').splitlines():
            kind, _, text = line.partition('\t')
            if kind not in kinds or not text:
                continue
            if kind == 'P':
                name = text.lower().removesuffix('.exe')
                if re.fullmatch(r'[a-z0-9_+-]+', name) and name not in ('python', 'python3', 'node', 'git', 'cmd', 'conhost'):
                    out['untraced'].add(name)
                continue
            if not fold(text).startswith(fold(base)):
                continue
            rel = text[len(base):].rstrip('/')
            if kind == 'R' and rel.endswith('.pyc') and '__pycache__/' in rel:
                # A valid bytecode cache means the import never opens the .py: the module read is its source.
                folder, _, name = rel.rpartition('__pycache__/')
                rel = folder + name.split('.', 1)[0] + '.py'
            if not rel or rel.startswith(TRACE_SKIP) or '__pycache__' in rel or rel.endswith('.pyc'):
                continue
            out[kinds[kind]].add(rel)
    return out


def stamp_path(ident):
    """Repository-relative POSIX path of one family's stamp file."""
    if ident.startswith('source:'):
        return f'{STAMP_DIR}/source/{ident.removeprefix("source:")}.json'
    return f'{STAMP_DIR}/{ident}.json'


def blob_hash(data):
    """Git-compatible blob OID for raw bytes."""
    h = hashlib.sha1()
    h.update(f'blob {len(data)}\0'.encode('ascii'))
    h.update(data)
    return h.hexdigest()


def canonical_hash(value):
    raw = json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode('utf-8')
    return hashlib.sha256(raw).hexdigest()


def tree_digest(pairs):
    h = hashlib.sha256()
    for path, oid in sorted(pairs):
        h.update(path.encode('utf-8'))
        h.update(b'\0')
        h.update((oid or '').encode('ascii'))
        h.update(b'\n')
    return h.hexdigest()


class RepoSnapshot:
    """Fast content-hash view of a repository or temp test root."""

    def __init__(self, root):
        self.root = Path(root).resolve()
        self.blobs = {}
        self.dirty = set()
        self._sorted_paths = []
        self._json_cache = {}
        self._code_cache = {}
        self._lore_clips_cache = {}
        self._listing_cache = {}
        self._is_git = False
        self.refresh()

    def refresh(self):
        self.blobs = {}
        self.dirty = set()
        self._json_cache = {}
        self._code_cache = {}
        self._lore_clips_cache = {}
        self._listing_cache = {}
        top = subprocess.run(
            ['git', 'rev-parse', '--show-toplevel'], cwd=self.root,
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
        )
        if top.returncode == 0 and Path(top.stdout.strip()).resolve() == self.root:
            self._is_git = True
            self._load_git()
        else:
            self._is_git = False
            self._load_walk()
        self._sorted_paths = sorted(self.blobs)

    def _load_git(self):
        stage = subprocess.check_output(
            ['git', '-c', 'core.quotepath=false', 'ls-files', '--stage', '-z'],
            cwd=self.root,
        ).decode('utf-8')
        for entry in stage.split('\0'):
            if not entry:
                continue
            meta, rel = entry.split('\t', 1)
            parts = meta.split()
            if len(parts) >= 2:
                self.blobs[rel] = parts[1]

        status = subprocess.check_output(
            ['git', '-c', 'core.quotepath=false', 'status', '--porcelain=v1', '-uall', '-z'],
            cwd=self.root,
        ).decode('utf-8')
        tokens = status.split('\0')
        need_hash = []
        i = 0
        while i < len(tokens):
            tok = tokens[i]
            i += 1
            if not tok:
                continue
            x, y, rel = tok[0], tok[1], tok[3:]
            if x in ('R', 'C') and i < len(tokens):
                i += 1  # skip source path of rename/copy
            if y == 'D':
                self.blobs.pop(rel, None)
                self.dirty.add(rel)
            elif x == '?' or y in ('M', 'T', 'U') or x == 'U':
                self.dirty.add(rel)
                if (self.root / rel).is_file():
                    need_hash.append(rel)
                else:
                    self.blobs.pop(rel, None)

        if need_hash:
            # Batch-hash working-tree modified/untracked files with git's own filters.
            joined = '\n'.join(need_hash) + '\n'
            done = subprocess.run(
                ['git', '-c', 'core.quotepath=false', 'hash-object', '--stdin-paths'],
                cwd=self.root, input=joined.encode('utf-8'),
                stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            )
            if done.returncode == 0:
                oids = done.stdout.decode('ascii').splitlines()
                if len(oids) == len(need_hash):
                    for rel, oid in zip(need_hash, oids):
                        self.blobs[rel] = oid
                    return
            for rel in need_hash:
                path = self.root / rel
                if path.is_file():
                    self.blobs[rel] = blob_hash(path.read_bytes())

    def _load_walk(self):
        skip = {'.git', '.local', '__pycache__'}
        for path in self.root.rglob('*'):
            if not path.is_file():
                continue
            rel = path.relative_to(self.root).as_posix()
            if any(part in skip for part in rel.split('/')):
                continue
            self.blobs[rel] = blob_hash(path.read_bytes())

    def blob(self, rel):
        return self.blobs.get(rel)

    def note_written(self, rel):
        """Re-read one file this process just wrote (a stamp) so later records see its current blob."""
        path = self.root / rel
        if not path.is_file():
            return
        oid = None
        if self._is_git:  # same filters as the snapshot's own hashing
            done = subprocess.run(['git', 'hash-object', '--', rel], cwd=self.root,
                                  stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
            if done.returncode == 0:
                oid = done.stdout.decode('ascii').strip()
        if rel not in self.blobs:
            insort(self._sorted_paths, rel)
        self.blobs[rel] = oid or blob_hash(path.read_bytes())
        self.dirty.add(rel)
        self._json_cache.pop(rel, None)
        self._listing_cache.clear()

    def files_under(self, prefix):
        idx = bisect_left(self._sorted_paths, prefix)
        out = []
        n = len(self._sorted_paths)
        while idx < n and self._sorted_paths[idx].startswith(prefix):
            out.append(self._sorted_paths[idx])
            idx += 1
        return out

    def match_pattern(self, pattern):
        if pattern.endswith('/'):
            return self.files_under(pattern)
        if '*' in pattern:
            from fnmatch import fnmatch
            base = pattern.split('*', 1)[0]
            prefix = base[:base.rfind('/') + 1] if '/' in base else ''
            return [p for p in (self.files_under(prefix) if prefix else self._sorted_paths)
                    if fnmatch(p, pattern)]
        return [pattern] if pattern in self.blobs else []

    def read_bytes(self, rel):
        path = self.root / rel
        if path.is_file():
            return path.read_bytes()
        if self._is_git and rel in self.blobs:
            done = subprocess.run(
                ['git', 'show', f':{rel}'], cwd=self.root,
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
            )
            if done.returncode == 0:
                return done.stdout
        return None

    def read_json(self, rel):
        if rel not in self._json_cache:
            raw = self.read_bytes(rel)
            self._json_cache[rel] = json.loads(raw.decode('utf-8')) if raw is not None else None
        return self._json_cache[rel]


# ------------------------------------------------------------ code dependency discovery

_JS_REF_RE = re.compile(r"""(?:require\(\s*['"]([^'"]+)['"]\s*\)|from\s+['"]([^'"]+)['"]|['"]([^'"]+\.(?:cjs|mjs|js))['"])""")


def _resolve_code_candidate(rel_dir, name, snap, extra_dirs=()):
    """Resolve a module/script string relative to current dir, source dirs, parent, scripts/, or repo root."""
    candidates = []
    cleaned = name.replace('\\', '/').lstrip('./') if name.startswith('./') else name.replace('\\', '/')
    if cleaned.startswith('../'):
        candidates.append((Path(rel_dir) / cleaned).as_posix())
    else:
        if rel_dir:
            candidates.append(f'{rel_dir}/{cleaned}')
            parent = str(Path(rel_dir).parent).replace('\\', '/')
            if parent and parent != '.':
                candidates.append(f'{parent}/{cleaned}')
        for d in extra_dirs:
            candidates.append(f'{d.rstrip("/")}/{cleaned}')
        candidates.append(f'scripts/{cleaned}')
        candidates.append(cleaned)
    for cand in candidates:
        norm = Path(cand).as_posix()
        # Normalize any '..' segments without leaving repo root.
        parts = []
        escaped = False
        for seg in norm.split('/'):
            if seg in ('', '.'):
                continue
            if seg == '..':
                if not parts:
                    escaped = True
                    break
                parts.pop()
            else:
                parts.append(seg)
        if escaped or not parts:
            continue
        joined = '/'.join(parts)
        if snap.blob(joined) is not None:
            return joined
    return None


def _docstring_nodes(tree):
    docs = set()
    for node in ast.walk(tree):
        if isinstance(node, (ast.Module, ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef)):
            if node.body and isinstance(node.body[0], ast.Expr) and isinstance(node.body[0].value, ast.Constant):
                docs.add(node.body[0].value)
    return docs


def _extract_sys_path_dirs(tree, rel_dir, snap):
    """Collect repo-relative directory strings mentioned in sys.path edits in this module."""
    dirs = []
    for node in ast.walk(tree):
        if not isinstance(node, (ast.Call, ast.Assign, ast.AugAssign)):
            continue
        # Only inspect statements touching sys.path.
        src_has_sys_path = any(
            isinstance(n, ast.Attribute) and n.attr == 'path'
            and isinstance(n.value, ast.Name) and n.value.id == 'sys'
            for n in ast.walk(node)
        )
        if not src_has_sys_path:
            continue
        for sub in ast.walk(node):
            if isinstance(sub, ast.Constant) and isinstance(sub.value, str):
                cand = sub.value.strip('/').replace('\\', '/')
                if cand and snap.files_under(cand + '/'):
                    dirs.append(cand)
    return tuple(dict.fromkeys(dirs))


def _scan_py_refs(rel_path, raw_text, snap, extra_dirs=()):
    refs = set()
    rel_dir = str(Path(rel_path).parent).replace('\\', '/')
    if rel_dir == '.':
        rel_dir = ''
    try:
        tree = ast.parse(raw_text, filename=rel_path)
    except SyntaxError:
        return refs
    docstrings = _docstring_nodes(tree)
    search_dirs = _extract_sys_path_dirs(tree, rel_dir, snap) + tuple(extra_dirs)
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for alias in node.names:
                mod = alias.name.replace('.', '/')
                for suffix in ('.py', '/__init__.py'):
                    hit = _resolve_code_candidate(rel_dir, mod + suffix, snap, search_dirs)
                    if hit:
                        refs.add(hit)
                        break
        elif isinstance(node, ast.ImportFrom):
            base_dir = rel_dir
            if node.level > 1:
                p = Path(rel_dir)
                for _ in range(node.level - 1):
                    p = p.parent
                base_dir = '' if str(p) == '.' else p.as_posix()
            if node.module:
                mod = node.module.replace('.', '/')
                for suffix in ('.py', '/__init__.py'):
                    hit = _resolve_code_candidate(base_dir, mod + suffix, snap, search_dirs)
                    if hit:
                        refs.add(hit)
                        break
            else:
                for alias in node.names:
                    for suffix in ('.py', '/__init__.py'):
                        hit = _resolve_code_candidate(base_dir, alias.name + suffix, snap, search_dirs)
                        if hit:
                            refs.add(hit)
                            break
        elif isinstance(node, ast.Constant) and isinstance(node.value, str) and node not in docstrings:
            val = node.value
            if '\n' in val or len(val) > 160:
                continue
            ext = Path(val).suffix.lower()
            if ext in CODE_EXTS and not val.startswith(('http://', 'https://', 'mcyukkuri:')):
                hit = _resolve_code_candidate(rel_dir, val, snap, search_dirs)
                if hit:
                    refs.add(hit)
    return refs


def _scan_js_refs(rel_path, raw_text, snap, extra_dirs=()):
    refs = set()
    rel_dir = str(Path(rel_path).parent).replace('\\', '/')
    if rel_dir == '.':
        rel_dir = ''
    for match in _JS_REF_RE.finditer(raw_text):
        token = match.group(1) or match.group(2) or match.group(3)
        if not token or token.startswith(('node:', 'http://', 'https://')):
            continue
        for cand in (token, token + '.js', token + '.cjs', token + '.mjs'):
            hit = _resolve_code_candidate(rel_dir, cand, snap, extra_dirs)
            if hit:
                refs.add(hit)
                break
    return refs


JAVA_PACKAGE = 'src/main/java/io/github/longshou/mcyukkuri/'


def _java_sources(pose_check_text, snap):
    named = {JAVA_PACKAGE + m for m in re.findall(r"""['"]([\w/]+\.java)['"]""", pose_check_text)}
    tree = [p for p in snap.files_under(JAVA_PACKAGE + 'pose/') if p.endswith('.java')]
    return sorted({p for p in named if snap.blob(p) is not None} | set(tree))


def code_files(root, row, snap):
    """Return sorted {rel_path: blob} for the exporter script and repo-local code it runs."""
    ident = row['id']
    script = row['path']
    extras = tuple(EXTRA_CODE.get(ident, ())) + (LORE_EXTRA_CODE if script == LORE + '/author.py' else ())
    extra_dirs = tuple(dict.fromkeys(
        (s.rstrip('/') if s.endswith('/') else str(Path(s).parent).replace('\\', '/'))
        for s in row.get('sources', ())
        if s and not s.startswith(('src/', 'art/source/', 'art/registry/'))
    ))
    cache_key = (script, extras, extra_dirs)
    cached = snap._code_cache.get(cache_key)
    if cached is not None:
        return cached
    seeds = [script]
    for pat in extras:
        seeds.extend(snap.match_pattern(pat))

    visited = {}
    queue = list(dict.fromkeys(seeds))
    while queue:
        cur = queue.pop(0)
        if cur in visited:
            continue
        oid = snap.blob(cur)
        if oid is None:
            continue
        visited[cur] = oid
        ext = Path(cur).suffix.lower()
        if ext not in ('.py', '.js', '.cjs', '.mjs'):
            continue
        raw = snap.read_bytes(cur)
        if raw is None:
            continue
        text = raw.decode('utf-8', errors='replace')
        refs = _scan_py_refs(cur, text, snap, extra_dirs) if ext == '.py' else _scan_js_refs(cur, text, snap, extra_dirs)
        for ref in sorted(refs):
            # Exclude runner/priority plumbing that never affects exporter output bytes.
            if ref == 'scripts/headless_server.py':
                continue
            if ref == 'scripts/export.py' and script != 'scripts/export.py':
                continue
            if ref not in visited:
                queue.append(ref)
        if cur == 'scripts/pose_check.py':
            # pose_check.py compiles and runs the Java pose engine; javac cannot be traced, so hash the exact sources
            # its java_sources() names (every .java path string in it, relative to the mod package) plus the pose/ tree.
            for p in _java_sources(text, snap):
                if p not in visited:
                    queue.append(p)
    result = dict(sorted(visited.items()))
    snap._code_cache[cache_key] = result
    return result


# ------------------------------------------------------------ existing ledger extraction

def _is_sha256(value):
    return isinstance(value, str) and len(value) == 64 and all(c in '0123456789abcdef' for c in value.lower())


def _extract_ledger(snap, ledger_path, kind):
    """Extract (inputs_sha256, outputs_sha256) dicts from an existing repo ledger."""
    data = snap.read_json(ledger_path)
    if not isinstance(data, dict):
        return {}, {}
    inputs, outputs = {}, {}

    if kind == 'provenance':
        for k, v in data.get('inputs', {}).items():
            if _is_sha256(v):
                inputs[k] = v
        for k, v in data.get('outputs', {}).items():
            if _is_sha256(v):
                outputs[k] = v
    elif kind == 'house_care':
        for k, v in data.get('outputs', {}).items():
            if _is_sha256(v):
                outputs[k] = v
        for k, v in data.get('selected_models', {}).items():
            if _is_sha256(v):
                outputs[k] = v
    elif kind == 'manifest_files':
        for sec in ('inputs', 'source_inputs', 'input_meshes', 'body_sources'):
            for k, v in data.get(sec, {}).items():
                if _is_sha256(v):
                    inputs[k] = v
        for k, v in data.get('files', {}).items():
            if _is_sha256(v):
                outputs[k] = v
    elif kind == 'shed_stem':
        for k, v in data.get('source', {}).items():
            if _is_sha256(v):
                inputs[k] = v
        for k, v in data.get('outputs', {}).items():
            if _is_sha256(v):
                outputs[k] = v
    elif kind == 'single_output':
        if 'output' in data and _is_sha256(data.get('output_sha256')):
            outputs[data['output']] = data['output_sha256']
    elif kind == 'predator_props':
        for rec in data.get('outputs', {}).values():
            if isinstance(rec, dict) and 'mesh' in rec and _is_sha256(rec.get('sha256')):
                outputs[rec['mesh']] = rec['sha256']
    elif kind == 'hair_wounds':
        base = str(Path(ledger_path).parent).replace('\\', '/')
        for sec in ('source_sha256', 'texture_input_sha256'):
            for k, v in data.get(sec, {}).items():
                if _is_sha256(v):
                    inputs[k] = v
        for name, v in data.get('outputs', {}).items():
            if _is_sha256(v):
                outputs[f'{base}/{name}'] = v
    elif kind == 'placement_fit':
        if 'runtime' in data and _is_sha256(data.get('runtime_sha256')):
            outputs[data['runtime']] = data['runtime_sha256']
        for rec in data.get('models', {}).values():
            if isinstance(rec, dict) and 'base' in rec and _is_sha256(rec.get('base_sha256')):
                inputs[rec['base']] = rec['base_sha256']
    elif kind == 'motion_corrections':
        if 'runtime' in data and _is_sha256(data.get('runtime_sha256')):
            outputs[data['runtime']] = data['runtime_sha256']
        for field in ('recipe', 'author', 'braid_chain', 'lore_recipe', 'lore_author', 'lore_hat',
                      'hat_vessel', 'aquatic_hull_bounds', 'lore_aquatic_tools', 'braid_rescue_recipe',
                      'braid_rescue_author', 'braid_rescue_geometry', 'exporter', 'placement_fit'):
            if field in data and _is_sha256(data.get(field + '_sha256')):
                inputs[data[field]] = data[field + '_sha256']
        for rec in data.get('models', {}).values():
            if not isinstance(rec, dict):
                continue
            if 'model' in rec and _is_sha256(rec.get('sha256')):
                inputs[rec['model']] = rec['sha256']
            if 'texture' in rec and _is_sha256(rec.get('texture_sha256')):
                outputs[rec['texture']] = rec['texture_sha256']
    elif kind == 'body_wounds':
        if 'source' in data and _is_sha256(data.get('source_sha256')):
            inputs[data['source']] = data['source_sha256']
        pal = data.get('palette', {})
        if 'source' in pal and _is_sha256(pal.get('source_sha256')):
            inputs[pal['source']] = pal['source_sha256']
        if 'output' in pal and _is_sha256(pal.get('output_sha256')):
            outputs[pal['output']] = pal['output_sha256']
        for rec in data.get('models', {}).values():
            if not isinstance(rec, dict):
                continue
            if 'runtime_source' in rec and _is_sha256(rec.get('source_sha256')):
                inputs[rec['runtime_source']] = rec['source_sha256']
            if 'output' in rec and _is_sha256(rec.get('output_sha256')):
                outputs[rec['output']] = rec['output_sha256']
    elif kind == 'predator':
        for rec in data.get('entities', {}).values():
            if not isinstance(rec, dict):
                continue
            if 'selected_model' in rec and _is_sha256(rec.get('selected_model_sha256')):
                inputs[rec['selected_model']] = rec['selected_model_sha256']
            if 'selected_rig' in rec and _is_sha256(rec.get('selected_rig_sha256')):
                inputs[rec['selected_rig']] = rec['selected_rig_sha256']
            if 'runtime' in rec and _is_sha256(rec.get('runtime_sha256')):
                outputs[rec['runtime']] = rec['runtime_sha256']
            for tex in rec.get('textures', {}).values():
                if isinstance(tex, dict) and 'runtime' in tex and _is_sha256(tex.get('sha256')):
                    outputs[tex['runtime']] = tex['sha256']
                    if 'source' in tex and snap.blob(tex['source']) is not None:
                        inputs[tex['source']] = tex['sha256']
    elif kind == 'subspecies_textures':
        for rec in data.get('models', {}).values():
            if not isinstance(rec, dict):
                continue
            for tex in rec.get('textures', {}).values():
                if isinstance(tex, dict) and 'runtime' in tex and _is_sha256(tex.get('sha256')):
                    outputs[tex['runtime']] = tex['sha256']
    elif kind == 'ecology_audio':
        for rec in data.get('clips', {}).values():
            if not isinstance(rec, dict):
                continue
            if 'runtime' in rec and _is_sha256(rec.get('runtime_sha256')):
                outputs[rec['runtime']] = rec['runtime_sha256']
            if 'master' in rec and _is_sha256(rec.get('master_sha256')):
                outputs[rec['master']] = rec['master_sha256']
    elif kind == 'human_world':
        out_prefixes = (
            'src/main/resources/',
            'art/source/human-runtime/',
            'art/structures/human-world/products/',
            'standards/yukkuri-library/textures/human/',
            'standards/yukkuri-library/assembled/humans/',
            'standards/yukkuri-library/provenance/human-npcs.json',
        )
        for k, v in data.get('files', {}).items():
            if not _is_sha256(v):
                continue
            if k.startswith(out_prefixes):
                outputs[k] = v
            else:
                inputs[k] = v
    elif kind == 'remains_export':
        if 'runtime_profile' in data and _is_sha256(data.get('runtime_profile_sha256')):
            outputs[data['runtime_profile']] = data['runtime_profile_sha256']
        for k, rec in data.get('files', {}).items():
            if isinstance(rec, dict) and _is_sha256(rec.get('sha256')):
                outputs[k] = rec['sha256']
    elif kind == 'wound_materials':
        for rec in data.get('materials', {}).values():
            if not isinstance(rec, dict):
                continue
            h = rec.get('sha256', '')
            if 'snapshot' in rec:
                outputs[rec['snapshot']] = h
            if 'runtime' in rec:
                outputs[rec['runtime']] = h
    elif kind == 'derived_faces':
        for ident, rec in data.get('models', {}).items():
            if not isinstance(rec, dict):
                continue
            for face, info in rec.items():
                if face == 'from' and isinstance(info, dict):
                    for k, v in info.items():
                        if _is_sha256(v):
                            inputs[k] = v
                elif isinstance(info, dict) and _is_sha256(info.get('sha256')):
                    outputs[f'{ASSETS}/textures/entity/{ident}/{face}.png'] = info['sha256']
        for rec in data.get('marks', {}).values():
            if isinstance(rec, dict) and 'path' in rec and _is_sha256(rec.get('sha256')):
                outputs[rec['path']] = rec['sha256']
    return inputs, outputs


def _ledger_for_row(row, snap):
    spec = LEDGER_SPECS.get(row['id'])
    if spec is None and row.get('input_ledger'):
        spec = (row['input_ledger'], 'provenance')
    if spec is None:
        return None
    ledger_path, kind = spec
    if snap.blob(ledger_path) is None:
        return None
    return ledger_path, kind


# ------------------------------------------------------------ lore & shared JSON slices

def _lore_family_clips(root, snap, family):
    if family in snap._lore_clips_cache:
        return snap._lore_clips_cache[family]
    cfg = snap.read_json(LORE + '/recipe.json')
    sel = cfg['export_families'][family]
    if 'clips' in sel:
        clips = tuple(sel['clips'])
    else:
        import runpy
        clips = tuple(runpy.run_path(str(Path(root) / LORE / sel['clip_source']))[sel['clip_field']])
    snap._lore_clips_cache[family] = clips
    return clips


def _lore_input_slice(root, row, snap):
    """Per-family slice of lore/recipe.json built on motion_compile_cache.lore_inputs."""
    from motion_compile_cache import fingerprint as cache_fp, lore_inputs
    family = row['id']
    cfg = snap.read_json(LORE + '/recipe.json')
    if cfg is None:
        return None
    sel = cfg['export_families'][family]
    clips = _lore_family_clips(root, snap, family)
    per_clip = {name: lore_inputs(cfg, name) for name in clips if name in cfg['clips']}
    follow = [name for name in cfg.get('braid_follow', []) if name in clips] if sel.get('braid_follow') else []
    # Lore compilation only checks texture filename presence for face fallback, not PNG pixels.
    tex_hash = snap._lore_clips_cache.get('__tex_names__')
    if tex_hash is None:
        tex_names = [p for p in snap.files_under(ASSETS + '/textures/entity/') if p.endswith('.png')]
        tex_hash = cache_fp(tex_names)
        snap._lore_clips_cache['__tex_names__'] = tex_hash
    return {
        'lore_recipe_slice': cache_fp([sel, follow, per_clip]),
        'texture_names': tex_hash,
    }


def _lore_output_slice(root, row, snap):
    """Hash ONLY this family's clips inside the shared motion_corrections.json."""
    family = row['id']
    mc_path = PRESENTATION + '/motion_corrections.json'
    mc = snap.read_json(mc_path)
    if mc is None:
        return {mc_path: None}
    clips = _lore_family_clips(root, snap, family)
    models_out = {}
    for ident, rec in sorted(mc.get('models', {}).items()):
        c = rec.get('clips', {})
        models_out[ident] = {name: c[name] for name in clips if name in c}
    return {mc_path: canonical_hash(models_out)}


def _json_keys_slice(snap, rel_path, *, keys=None, prefixes=None):
    data = snap.read_json(rel_path)
    if not isinstance(data, dict):
        return None
    picked = {}
    if keys:
        for k in keys:
            if k in data:
                picked[k] = data[k]
    if prefixes:
        for k, v in data.items():
            if k.startswith(prefixes):
                picked[k] = v
    return canonical_hash(picked)


def _row_slices(root, row, snap):
    """Return (input_slices, output_slices) for shared multi-writer JSON files."""
    ident = row['id']
    in_slices, out_slices = {}, {}
    if row['path'] == LORE + '/author.py':
        lore_in = _lore_input_slice(root, row, snap)
        if lore_in:
            in_slices.update(lore_in)
        out_slices.update(_lore_output_slice(root, row, snap))
        return in_slices, out_slices

    if ident == 'motion-corrections':
        # export_motion_corrections.py reads pixels only for neutral/angry/puff, plus the list of expression PNG names.
        from motion_compile_cache import fingerprint as cache_fp
        tex_names = [p for p in snap.files_under(ASSETS + '/textures/entity/') if p.endswith('.png')]
        in_slices['texture_names'] = cache_fp(tex_names)
        return in_slices, out_slices

    if ident == 'dialogue':
        prefixes = ('dialogue.mcyukkuri.native.', 'dialogue.mcyukkuri.native112.', 'dialogue.mcyukkuri.original.')
        extra_by_loc = {'zh_cn': set(), 'ja_jp': set(), 'en_us': set()}
        leg = snap.read_json('art/dialogue/legacy-zh-cn.json')
        if isinstance(leg, dict):
            extra_by_loc['zh_cn'].update(leg)
        for name in ('self-names.json', 'training-interface.json', 'exam-interface.json'):
            doc = snap.read_json('art/dialogue/' + name)
            if isinstance(doc, dict):
                for loc, entries in doc.items():
                    if loc in extra_by_loc and isinstance(entries, dict):
                        extra_by_loc[loc].update(entries)
        for loc in ('zh_cn', 'ja_jp', 'en_us'):
            p = f'{ASSETS}/lang/{loc}.json'
            out_slices[p] = _json_keys_slice(snap, p, keys=sorted(extra_by_loc[loc]), prefixes=prefixes)
        sounds = ASSETS + '/sounds.json'
        out_slices[sounds] = _json_keys_slice(snap, sounds, prefixes=('voice.',))
    elif ident == 'ecology-audio':
        sounds = ASSETS + '/sounds.json'
        out_slices[sounds] = _json_keys_slice(snap, sounds, prefixes=('ecology.',))
    elif ident == 'badges':
        for loc in ('zh_cn', 'en_us'):
            p = f'{ASSETS}/lang/{loc}.json'
            out_slices[p] = _json_keys_slice(snap, p, keys=['item.mcyukkuri.badge_handbook'],
                                             prefixes=('screen.mcyukkuri.badge.', 'badge.mcyukkuri.'))
    elif ident == 'source:art/props/family-life/fit_stem.py':
        rec = snap.read_json('art/props/family-life/recipe.json') or {}
        stem = snap.read_json('standards/yukkuri-v1/components/common/stem.json') or {}
        out_slices['art/props/family-life/recipe.json#count_length_scale'] = canonical_hash(rec.get('count_length_scale'))
        out_slices['standards/yukkuri-v1/components/common/stem.json#fit'] = canonical_hash(
            [stem.get('socket_layouts'), stem.get('capacity_scale')])
        # Hash the non-output fields of recipe.json and stem.json as inputs.
        in_slices['art/props/family-life/recipe.json#inputs'] = canonical_hash(
            {k: v for k, v in rec.items() if k != 'count_length_scale'})
        in_slices['standards/yukkuri-v1/components/common/stem.json#inputs'] = canonical_hash(
            {k: v for k, v in stem.items() if k not in ('socket_layouts', 'capacity_scale')})
    elif ident == 'source:art/props/cold-storage/export_guide.py':
        for loc in ('zh_cn', 'en_us', 'ja_jp'):
            p = f'{ASSETS}/lang/{loc}.json'
            out_slices[p] = _json_keys_slice(snap, p, prefixes=('advancement.mcyukkuri.survival.',))
    return in_slices, out_slices


# ------------------------------------------------------------ exact output & input collection

def _extra_outputs(root, row, snap, outputs_map):
    """Non-ledger output file paths owned by this row."""
    ident = row['id']
    if ident in READONLY_ROWS:
        return []
    if row['path'] == LORE + '/author.py':
        cfg = snap.read_json(LORE + '/recipe.json') or {}
        sel = cfg.get('export_families', {}).get(ident, {})
        out = []
        if sel.get('birth_pose'):
            out.append(PRESENTATION + '/live_birth_pose.json')
        if sel.get('side_profile'):
            out.append(PRESENTATION + '/side_profile.json')
        return out
    if ident == 'ecology-expressions':
        fl = snap.read_json('art/registry/runtime/face_library.json') or {}
        return sorted(p for p in fl.get('runtime', ())
                      if p != 'art/runtime-sources.json' and snap.blob(p) is not None)
    if ident == 'predator-assets':
        prov = snap.read_json('art/source/predator-runtime/provenance.json') or {}
        out = []
        for rec in prov.get('entities', {}).values():
            if isinstance(rec, dict):
                for k in ('snapshot', 'rig'):
                    if k in rec and snap.blob(rec[k]) is not None:
                        out.append(rec[k])
        return sorted(set(out))
    if ident == 'rare-forms':
        recipe = snap.read_json('standards/yukkuri-library/subspecies/rare-forms/recipe.json') or {}
        forms = list(recipe.get('forms', ()))
        out = list(snap.files_under('art/source/rare-forms-runtime/'))
        out += [PRESENTATION + '/hat_seat.json', ASSETS + '/yukkuri_props/kanroken.json',
                ASSETS + '/textures/props/kanroken.png',
                ASSETS + '/models/item/myon_hairband.json', ASSETS + '/models/item/marisa_kotatsu.json',
                ASSETS + '/yukkuri_props/myon_hairband.json', ASSETS + '/yukkuri_props/marisa_kotatsu.json']
        for form in forms:
            out += [f'{ASSETS}/yukkuri/{form}.json', f'{ASSETS}/yukkuri_wounds/{form}.json.gz',
                    f'{ASSETS}/yukkuri_props/accessory_{form}.json']
            for p in snap.files_under(f'{ASSETS}/textures/entity/{form}/'):
                stem = Path(p).stem
                if stem not in ('sad', 'afraid', 'cheek_puff', 'leak_startle', 'leak_flow') and not stem.startswith('remains_'):
                    out.append(p)
        return sorted({p for p in out if snap.blob(p) is not None})
    if ident == 'factory-art':
        out = ['art/structures/human-world/factory-exports.json', DATA + '/structure/factory_plant.nbt',
               'art/props/factory-machines/manifest.json', 'art/props/factory-items/manifest.json']
        fm = snap.read_json('art/props/factory-machines/manifest.json') or {}
        fi = snap.read_json('art/props/factory-items/manifest.json') or {}
        out += list(fm.get('outputs', ()))
        out += list(fi.get('exports', ()))
        return sorted({p for p in out if snap.blob(p) is not None})
    if ident == 'alice-appearance':
        # Owned subset of textures/entity/alice/ plus snapshots (matches export_alice_appearance.py).
        out = []
        for pat in EXACT_OUTPUTS['alice-appearance'][:-1]:
            out.extend(snap.match_pattern(pat))
        rt = snap.read_json('standards/yukkuri-library/expressions/runtime.json') or {}
        std = snap.read_json('standards/yukkuri-library/provenance/standard-expressions.json') or {}
        existing = set(rt.get('models', {}).get('alice', {}).get('existing_textures', ()))
        legacy = set(rt.get('models', {}).get('alice', {}).get('legacy_faces', ()))
        std_ids = {e['id'] for e in std.get('entries', ())}
        for p in snap.files_under(ASSETS + '/textures/entity/alice/'):
            stem = Path(p).stem
            if (stem in std_ids and stem not in existing) or stem in legacy or stem.startswith('remains_'):
                continue
            out.append(p)
        return sorted(set(out))
    if ident in EXACT_OUTPUTS:
        out = []
        for pat in EXACT_OUTPUTS[ident]:
            out.extend(snap.match_pattern(pat))
        return sorted(set(out))
    if ident in LEDGER_SPECS or row.get('input_ledger'):
        # Ledger already lists outputs; also include non-ledger outputs for rows that write extra files.
        extra = []
        if ident == 'source:art/props/predators/build.py':
            for p in snap.match_pattern('art/props/predators/assembled/'):
                extra.append(p)
            extra.extend(snap.match_pattern(ASSETS + '/yukkuri_props/predator*.json'))
            extra.extend(snap.match_pattern(ASSETS + '/yukkuri_props/*_bonnet.json'))
            extra.extend(snap.match_pattern(ASSETS + '/models/block/predator_nest*.json'))
            extra.extend(snap.match_pattern(ASSETS + '/models/item/predator_nest*.json'))
            extra.extend(snap.match_pattern(ASSETS + '/models/item/*_bonnet.json'))
            extra.extend(snap.match_pattern(ASSETS + '/blockstates/predator_nest*.json'))
            extra.extend(snap.match_pattern(ASSETS + '/textures/props/predator_*.png'))
            extra.extend(snap.match_pattern(ASSETS + '/textures/props/*_bonnet.png'))
            extra.extend(snap.match_pattern(DATA + '/loot_table/blocks/predator_nest*.json'))
            extra.extend(snap.match_pattern(DATA + '/recipe/predator_nest.json'))
        return sorted(set(extra))
    # Fallback for generic / mock / unchecked rows: use declared row['outputs'] or export.OUTPUTS.
    patterns = row.get('outputs')
    if patterns is None and outputs_map is not None:
        patterns = outputs_map.get(ident, ())
    out = []
    own_stamp = stamp_path(ident)
    for pat in patterns or ():
        for p in snap.match_pattern(pat):
            if p != own_stamp and p not in ('art/runtime-sources.json', 'art/catalog.json'):
                out.append(p)
    return sorted(set(out))


def _bucket_for(path, depth=4):
    parts = path.split('/')
    if len(parts) <= 1:
        return ''
    return '/'.join(parts[:-1]) + '/' if len(parts) - 1 <= depth else '/'.join(parts[:depth]) + '/'


def _pack_files(paths, snap):
    """Store {path: blob} for small sets (<= BUCKET_LIMIT) or bucket digests for large trees."""
    unique = sorted(set(paths))
    if len(unique) <= BUCKET_LIMIT:
        return {'files': {p: snap.blob(p) for p in unique}}
    grouped = {}
    for p in unique:
        grouped.setdefault(_bucket_for(p, depth=6), []).append((p, snap.blob(p)))
    if len(grouped) > BUCKET_LIMIT:
        grouped = {}
        for p in unique:
            grouped.setdefault(_bucket_for(p, depth=4), []).append((p, snap.blob(p)))
    return {'buckets': {k: tree_digest(v) for k, v in sorted(grouped.items())}}


def _diff_packed(recorded, current, snap, member_paths=None):
    """Return sorted list of changed paths/buckets between recorded and current packed maps."""
    if recorded == current:
        return []
    if 'files' in recorded and 'files' in current:
        rf, cf = recorded['files'], current['files']
        return sorted(k for k in set(rf) | set(cf) if rf.get(k) != cf.get(k))
    if 'buckets' in recorded and 'buckets' in current:
        rb, cb = recorded['buckets'], current['buckets']
        changed_buckets = sorted(k for k in set(rb) | set(cb) if rb.get(k) != cb.get(k))
        allowed = set(member_paths) if member_paths is not None else None
        detailed = []
        for bucket in changed_buckets:
            dirty_hits = sorted(p for p in snap.dirty
                                if p.startswith(bucket) and (allowed is None or p in allowed))
            detailed.extend(dirty_hits if dirty_hits else [bucket])
        return detailed
    # Switched between files and buckets (large file-count change).
    return ['(file set changed)']


def _pinpoint_ledger_diff(snap, ledger_map, exclude=()):
    """Verify SHA-256 against an existing ledger's recorded hashes to name exact changed files."""
    excluded = set(exclude)
    changed = []
    for rel, expected in sorted(ledger_map.items()):
        if rel in excluded:
            continue
        raw = snap.read_bytes(rel)
        if raw is None:
            changed.append(rel)
            continue
        if not expected:
            if rel in snap.dirty:
                changed.append(rel)
            continue
        if hashlib.sha256(raw).hexdigest() == expected:
            continue
        if Path(rel).suffix.lower() in TEXT_FINGERPRINT_EXTS and matches_model_fingerprint(raw, expected):
            continue
        changed.append(rel)
    if not changed:
        # Fallback if a file changed bytes without tripping SHA-256 (e.g., CRLF/LF rewrite).
        changed = sorted(p for p in ledger_map if p in snap.dirty and p not in excluded)
    return changed


# ------------------------------------------------------------ traced reads and listings

# Runner plumbing every traced run touches; it never decides an exporter's output bytes.
PLUMBING = ('scripts/export.py', 'scripts/export_stamps.py', 'scripts/headless_server.py', 'scripts/export_trace/')
COLLAPSE_MIN = 8
FORMAT = 2
ASSET_REGISTRIES = ('art/runtime-sources.json', 'art/catalog.json')


def _count_under(snap, prefix):
    paths = snap._sorted_paths
    return bisect_left(paths, prefix + '\U0010ffff') - bisect_left(paths, prefix)


def _collapse(paths, snap):
    """Patterns for a set of read files: a directory when at least half of its tracked files were read (and it is
    big enough to be worth naming), otherwise the exact files. The directory form may cover files the run never opened,
    which only makes the stamp stricter; it bounds the stamp size without losing a file."""
    counts = {}
    for p in paths:
        parts = p.split('/')
        for i in range(1, len(parts)):
            d = '/'.join(parts[:i]) + '/'
            counts[d] = counts.get(d, 0) + 1
    chosen = []
    for d in sorted(counts, key=lambda s: s.count('/')):
        if counts[d] >= COLLAPSE_MIN and not any(d.startswith(c) for c in chosen) and 2 * counts[d] >= _count_under(snap, d):
            chosen.append(d)
    rest = [p for p in paths if not any(p.startswith(c) for c in chosen)]
    return sorted(chosen + rest)


def _expand(patterns, snap):
    out = []
    for pat in patterns:
        out.extend(snap.files_under(pat) if pat.endswith('/') else [pat])
    return sorted(set(out))


def _listing_digest(snap, directory):
    cached = snap._listing_cache.get(directory)
    if cached is None:
        prefix = directory + '/'
        names = {p[len(prefix):].split('/', 1)[0] for p in snap.files_under(prefix)}
        cached = snap._listing_cache[directory] = hashlib.sha256('\n'.join(sorted(names)).encode('utf-8')).hexdigest()[:12]
    return cached


def _is_excluded(rel, exact, prefixes):
    return rel in exact or rel.startswith(PLUMBING) or any(rel.startswith(p) for p in prefixes)


def _observe(trace, snap, exact, prefixes):
    """(read patterns, listed directories) of a traced run, minus what the row owns or never reads as an input.

    A file the run also wrote is its output. A path the run opened that does not exist is kept when its folder is
    tracked: the file appearing later changes the run."""
    reads = set()
    for p in trace['reads'] - trace['writes']:
        if _is_excluded(p, exact, prefixes):
            continue
        if snap.blob(p) is not None:
            reads.add(p)
        elif '/' in p and not (snap.root / p).exists() and snap.files_under(p.rsplit('/', 1)[0] + '/'):
            reads.add(p)
    listed = sorted(d for d in trace['listed']
                    if not _is_excluded(d + '/', exact, prefixes) and snap.files_under(d + '/'))
    return _collapse(reads, snap), listed


def _producer_digest(snap, dep):
    """What a consumer must see unchanged of a family it requires or follows: that family's recorded outputs.

    The producer's code, reads and ledger inputs are its own business (it reports them as STALE itself); a consumer
    goes stale when the outputs the producer stamped differ from the ones it stamped against."""
    rec = snap.read_json(stamp_path(dep))
    if not isinstance(rec, dict):
        return None
    return canonical_hash([rec.get('outputs'), (rec.get('ledger') or {}).get('outputs_digest'), rec.get('output_slices')])[:16]


def _compute_stamp(root, row, snap, outputs_map=None, trace=None, recorded=None):
    ident = row['id']
    code = code_files(root, row, snap)
    ledger_spec = _ledger_for_row(row, snap)
    ledger_inputs, ledger_outputs = {}, {}
    ledger_rec = None
    if ledger_spec is not None:
        ledger_path, kind = ledger_spec
        ledger_inputs, ledger_outputs = _extract_ledger(snap, ledger_path, kind)
        ledger_rec = {
            'path': ledger_path,
            'kind': kind,
            'blob': snap.blob(ledger_path),
            'inputs_digest': tree_digest((p, snap.blob(p)) for p in ledger_inputs),
            'outputs_digest': tree_digest((p, snap.blob(p)) for p in ledger_outputs),
        }

    raw_outputs = _extra_outputs(root, row, snap, outputs_map)
    ledger_out_set = set(ledger_outputs)
    extra_outputs = [p for p in raw_outputs if p not in ledger_out_set and (ledger_rec is None or p != ledger_rec['path'])]

    # Build the exclusion set so an exporter's own outputs/code/ledger are never hashed as inputs.
    own_stamp = stamp_path(ident)
    excluded_exact = set(code) | set(extra_outputs) | ledger_out_set | set(ledger_inputs) | {own_stamp}
    if ledger_rec is not None:
        excluded_exact.add(ledger_rec['path'])
    excluded_prefixes = [p for p in INPUT_EXCLUDES.get(ident, ()) if p.endswith('/')]
    excluded_exact.update(p for p in INPUT_EXCLUDES.get(ident, ()) if not p.endswith('/'))

    # Lore families use lore_inputs() slice for lore/recipe.json, so skip the monolithic recipe file itself.
    if row['path'] == LORE + '/author.py':
        excluded_exact.add(LORE + '/recipe.json')

    input_paths = []
    for src in row['sources']:
        for p in snap.match_pattern(src):
            if p in excluded_exact or any(p.startswith(pref) for pref in excluded_prefixes):
                continue
            input_paths.append(p)
    if ident == 'motion-corrections':
        # Explicit pixel inputs for cheek_puff derivation and eye ink sampling.
        for name in ('neutral.png', 'angry.png', 'puff.png'):
            for p in snap.match_pattern(f'{ASSETS}/textures/entity/*/{name}'):
                if p not in excluded_exact:
                    input_paths.append(p)

    in_slices, out_slices = _row_slices(root, row, snap)

    # Traced reads: what the exporter really opened (fresh trace when stamping, the recorded pattern list when checking).
    read_exact = excluded_exact | set(ASSET_REGISTRIES) | {p.split('#')[0] for p in out_slices}
    # A file several exporters merge into (lang, sounds, motion corrections) is read by each to keep the others' keys;
    # what it owns there is hashed by its slice, so another exporter's edit must not stale it.
    for pat in (outputs_map or {}).get(ident, ()):
        if not pat.endswith('/') and any(pat in other for key, other in (outputs_map or {}).items() if key != ident):
            read_exact.add(pat)
    if trace is not None:
        read_patterns, listed = _observe(trace, snap, read_exact, excluded_prefixes)
        untraced = sorted(trace['untraced'])
    else:
        read_patterns = list((recorded or {}).get('read_patterns', ()))
        listed = sorted((recorded or {}).get('listed', {}))
        untraced = list((recorded or {}).get('untraced', ()))
    read_paths = [p for p in _expand(read_patterns, snap) if not _is_excluded(p, read_exact, excluded_prefixes)]

    stamp = {
        'format': FORMAT,
        'id': ident,
        'path': row['path'],
        'args': list(row.get('args', ())),
        'code': code,
        'inputs': _pack_files(input_paths, snap),
        'outputs': _pack_files(extra_outputs, snap),
        'read_patterns': read_patterns,
        'reads': _pack_files(read_paths, snap),
        'listed': {d: _listing_digest(snap, d) for d in listed},
        'producers': {dep: _producer_digest(snap, dep) for dep in sorted({*row.get('deps', ()), *row.get('after', ())})
                      if snap.blob(stamp_path(dep)) is not None},
    }
    if untraced:
        stamp['untraced'] = untraced
    if ledger_rec is not None:
        stamp['ledger'] = ledger_rec
    if in_slices:
        stamp['input_slices'] = in_slices
    if out_slices:
        stamp['output_slices'] = out_slices
    return stamp, ledger_inputs, ledger_outputs, input_paths, extra_outputs, read_paths


def write_stamp(root, row, snap, outputs_map=None, trace=None):
    """Compute and atomically write this row's stamp file.

    trace is the load_trace() view of the run that just produced or verified the outputs: the stamp records exactly
    the repository files that run read. The snapshot learns the new stamp so a consumer stamped next records it."""
    stamp = _compute_stamp(root, row, snap, outputs_map, trace=trace)[0]
    rel = stamp_path(row['id'])
    target = Path(root) / rel
    write_json(target, stamp)
    snap.note_written(rel)
    return target


def _format_list(items, limit=8):
    if len(items) <= limit:
        return ', '.join(items)
    return ', '.join(items[:limit]) + f' (+{len(items) - limit} more)'


def check_stamp(root, row, snap, outputs_map=None):
    """Verify a row against its stamp without running the exporter.

    Returns ``None`` when no stamp exists yet, or ``(status, detail)`` where
    status is one of ``PASS``, ``STALE``, or ``MODIFIED``.
    """
    target = Path(root) / stamp_path(row['id'])
    if not target.is_file():
        return None
    recorded = json.loads(target.read_text(encoding='utf-8'))
    if recorded.get('format') != FORMAT or recorded.get('id') != row['id']:
        return None

    current, ledger_inputs, ledger_outputs, input_paths, extra_outputs, read_paths = _compute_stamp(
        root, row, snap, outputs_map, recorded=recorded)

    stale = []
    if recorded.get('path') != current['path'] or recorded.get('args') != current['args']:
        stale.append(current['path'] + ' (args)')
    rc, cc = recorded.get('code', {}), current['code']
    stale.extend(sorted(k for k in set(rc) | set(cc) if rc.get(k) != cc.get(k)))
    stale.extend(_diff_packed(recorded.get('inputs', {'files': {}}), current['inputs'], snap, input_paths))
    stale.extend(_diff_packed(recorded.get('reads', {'files': {}}), current['reads'], snap, read_paths))
    r_list, c_list = recorded.get('listed', {}), current['listed']
    stale.extend(d + '/ (listing)' for d in sorted(set(r_list) | set(c_list)) if r_list.get(d) != c_list.get(d))
    r_prod, c_prod = recorded.get('producers', {}), current['producers']
    stale.extend(f'{d} (re-exported)' for d in sorted(set(r_prod) | set(c_prod)) if r_prod.get(d) != c_prod.get(d))

    r_in_s, c_in_s = recorded.get('input_slices', {}), current.get('input_slices', {})
    for k in sorted(set(r_in_s) | set(c_in_s)):
        if r_in_s.get(k) != c_in_s.get(k):
            stale.append(LORE + '/recipe.json' if k == 'lore_recipe_slice' else k)

    r_led, c_led = recorded.get('ledger'), current.get('ledger')
    if r_led and c_led and r_led.get('path') == c_led.get('path'):
        if r_led.get('inputs_digest') != c_led.get('inputs_digest'):
            hits = _pinpoint_ledger_diff(snap, ledger_inputs)
            stale.extend(hits if hits else [r_led['path'] + ' (inputs)'])
    elif r_led != c_led:
        if r_led and not c_led:
            return 'MODIFIED', 'missing ledger: ' + r_led['path']
        stale.append((c_led or r_led)['path'])

    if stale:
        return 'STALE', 'changed: ' + _format_list(list(dict.fromkeys(stale)))

    modified = []
    if r_led and c_led:
        if r_led.get('blob') != c_led.get('blob'):
            modified.append(r_led['path'])
        if r_led.get('outputs_digest') != c_led.get('outputs_digest'):
            hits = _pinpoint_ledger_diff(snap, ledger_outputs)
            modified.extend(hits if hits else [r_led['path'] + ' (outputs)'])
    modified.extend(_diff_packed(recorded.get('outputs', {'files': {}}), current['outputs'], snap, extra_outputs))

    r_out_s, c_out_s = recorded.get('output_slices', {}), current.get('output_slices', {})
    for k in sorted(set(r_out_s) | set(c_out_s)):
        if r_out_s.get(k) != c_out_s.get(k):
            modified.append(k)

    if modified:
        return 'MODIFIED', 'hand-edited output: ' + _format_list(list(dict.fromkeys(modified)))

    return 'PASS', 'stamp matches'
