"""Load and save the per-species AquesTalk voice manifest."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_MANIFEST = ROOT / 'art/audio/aquestalk/manifest.json'
CLIPS_DIR = 'clips'
TOP_FIELDS = ('engine', 'prosody_version', 'player_sha256', 'preset_sha256', 'recipe_sha256')
META_ONLY_KEYS = ('clips_dir', 'species', 'clips')
VOICE_ASSET_PREFIX = 'src/main/resources/assets/mcyukkuri/sounds/voice'
MASTER_PREFIX = '.local/aquestalk-masters'


def voice_namespace(origin):
    """Map a clip or line origin to its runtime voice directory name."""
    value = origin or 'native'
    return 'native' if value == 'native' else 'native112' if value == 'hakkei112' else 'original'


def default_ogg(cid, origin):
    return f'{VOICE_ASSET_PREFIX}/{voice_namespace(origin)}/{cid}.ogg'


def default_master(cid):
    return f'{MASTER_PREFIX}/{cid}.wav'


def clip_species(cid, clip):
    return clip.get('species') or cid.split('.', 1)[0]


def compact_clip(cid, clip, top):
    """Drop fields equal to top-level metadata or derived from clip id and origin."""
    out = dict(clip)
    for field in TOP_FIELDS:
        if field in out and field in top and out[field] == top[field]:
            del out[field]
    voice = out.get('profile', {}).get('voice')
    engine_map = top.get('engine_sha256', {})
    if voice in engine_map and out.get('engine_sha256') == engine_map[voice]:
        del out['engine_sha256']
    if out.get('ogg') == default_ogg(cid, out.get('origin')):
        del out['ogg']
    if out.get('master') == default_master(cid):
        del out['master']
    return out


def expand_clip(cid, clip, top):
    """Restore fields omitted by compact_clip so readers see the complete clip record."""
    out = dict(clip)
    for field in TOP_FIELDS:
        if field not in out and field in top:
            out[field] = top[field]
    if 'engine_sha256' not in out:
        voice = out.get('profile', {}).get('voice')
        engine_map = top.get('engine_sha256', {})
        if voice in engine_map:
            out['engine_sha256'] = engine_map[voice]
    if 'ogg' not in out:
        out['ogg'] = default_ogg(cid, out.get('origin'))
    if 'master' not in out:
        out['master'] = default_master(cid)
    return out


def _format_clips(clips):
    if not clips:
        return '{}\n'
    items = sorted(clips.items())
    lines = ['{']
    last = len(items) - 1
    for i, (cid, data) in enumerate(items):
        comma = ',' if i < last else ''
        key = json.dumps(cid, ensure_ascii=False)
        val = json.dumps(data, ensure_ascii=False, separators=(',', ':'), sort_keys=True)
        lines.append(f'{key}:{val}{comma}')
    lines.append('}')
    return '\n'.join(lines) + '\n'


def _write_if_changed(path, payload):
    if not path.is_file() or path.read_bytes() != payload:
        path.write_bytes(payload)


def load_manifest(path=DEFAULT_MANIFEST):
    """Load the top-level metadata and all per-species clip shards with defaults restored."""
    path = Path(path)
    meta = json.loads(path.read_text(encoding='utf-8'))
    clips_dir = path.parent / meta['clips_dir']
    clips = {}
    for species in meta['species']:
        raw = json.loads((clips_dir / f'{species}.json').read_text(encoding='utf-8'))
        for cid, entry in raw.items():
            clips[cid] = expand_clip(cid, entry, meta)
    result = {k: v for k, v in meta.items() if k not in META_ONLY_KEYS}
    result['clips'] = clips
    return result


def save_manifest(path, data):
    """Write top-level metadata and one compact sorted-key JSON shard per species."""
    path = Path(path)
    old_species = ()
    old_dir = path.parent / CLIPS_DIR
    if path.exists():
        old_meta = json.loads(path.read_text(encoding='utf-8'))
        old_species = tuple(old_meta['species'])
        old_dir = path.parent / old_meta['clips_dir']

    top = {k: v for k, v in data.items() if k not in META_ONLY_KEYS}
    by_species = {}
    for cid, clip in data['clips'].items():
        sp = clip_species(cid, clip)
        by_species.setdefault(sp, {})[cid] = compact_clip(cid, clip, top)

    clips_dir = path.parent / CLIPS_DIR
    clips_dir.mkdir(parents=True, exist_ok=True)
    for sp, shard_clips in sorted(by_species.items()):
        _write_if_changed(clips_dir / f'{sp}.json', _format_clips(shard_clips).encode('utf-8'))

    active = set(by_species)
    for sp in old_species:
        stale = old_dir / f'{sp}.json'
        if sp not in active or old_dir != clips_dir:
            stale.unlink(missing_ok=True)

    meta = top | {'clips_dir': CLIPS_DIR, 'species': sorted(by_species)}
    _write_if_changed(path, (json.dumps(meta, ensure_ascii=False, indent=2, sort_keys=True) + '\n').encode('utf-8'))
