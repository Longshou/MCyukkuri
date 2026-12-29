"""Lean voicing and orphan-clip pruning for dialogue sources.

Synthesizes only new or changed Japanese lines using up to 4 parallel shard manifests
(delegating to scripts/build_aquestalk_dialogue.py --manifest), merges results back into
art/audio/aquestalk/manifest.json + clips/*.json, and removes clip records and OGG files
for any id no longer present in the dialogue sources (dropped lines + orphans).

Usage:
  python scripts/voice_chapters.py --check
  python scripts/voice_chapters.py --prune-only
  python scripts/voice_chapters.py --player <AquesTalkPlayer.exe> [--parts 4] [--dry-run]
"""
from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
from aquestalk_manifest import DEFAULT_MANIFEST, load_manifest, save_manifest
from aquestalk_prosody import PROSODY_VERSION, classify_emotion, compile_emotion_clauses

ROOT = Path(__file__).resolve().parents[1]
VOICE_ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri/sounds/voice'
DEFAULT_PLAYER = Path('F:/yukkuri/.local/tools/aquestalk/aquestalkplayer_20250606/aquestalkplayer/AquesTalkPlayer.exe')
DEFAULT_PYTHON_AUDIO = Path('F:/yukkuri/.local/python-audio')
SHARED_SPECIES = ('reimu', 'marisa', 'alice', 'chen', 'patchouli', 'myon', 'remilia', 'flandre')
TIERS = ('baby', 'juvenile', 'young', 'adult')
SPECIAL_SHARED = (
    {'id': 'deficient_babble', 'japanese': 'ゆぴー', 'chinese': '油嗶——', 'english': 'Yupi!', 'events': []},
)


def expand_shared_lines(situation: dict) -> list[dict]:
    rows = []
    for row in situation.get('lines', []):
        if not row.get('shared_runtime'):
            continue
        for species in SHARED_SPECIES:
            for age in TIERS:
                rows.append({
                    'id': f'{row["id"]}.{species}.{age}',
                    'shared_id': row['id'],
                    'species': species,
                    'age': age,
                    'japanese': row['ja'],
                    'events': [row['event']],
                    'variant': row.get('variant', ''),
                    'origin': 'project-original',
                })
    for row in SPECIAL_SHARED:
        for species in SHARED_SPECIES:
            for age in TIERS:
                rows.append({
                    'id': f'{row["id"]}.{species}.{age}',
                    'shared_id': row['id'],
                    'species': species,
                    'age': age,
                    'japanese': row['japanese'],
                    'events': row['events'],
                    'variant': '',
                    'origin': 'project-original',
                })
    return rows


def collect_source_lines() -> dict[str, dict]:
    rt = json.loads((ROOT / 'art/dialogue/runtime-lines.json').read_text(encoding='utf-8'))['lines']
    st = json.loads((ROOT / 'art/dialogue/speech-tiers.json').read_text(encoding='utf-8'))['lines']
    sit = json.loads((ROOT / 'art/dialogue/corpus/situation.json').read_text(encoding='utf-8'))
    all_lines = list(rt) + list(st) + expand_shared_lines(sit)
    return {line['id']: line for line in all_lines}


def sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def compute_diff(by_id: dict[str, dict], clips: dict[str, dict],
                 recipe_profiles: dict[str, dict]) -> tuple[list[str], list[str]]:
    """Return (ids_to_synth, orphan_ids) comparing current sources against the manifest."""
    to_synth = []
    for ident, line in sorted(by_id.items()):
        cached = clips.get(ident)
        if cached is None:
            to_synth.append(ident)
            continue
        if cached.get('japanese') != line['japanese']:
            to_synth.append(ident)
            continue
        ogg = ROOT / cached['ogg']
        if not ogg.is_file() or sha256_file(ogg) != cached.get('sha256'):
            to_synth.append(ident)
            continue
        # Check profile only if present in recipe
        prof_key = f'{line["species"]}.{line["age"]}'
        if prof_key in recipe_profiles and cached.get('profile') != recipe_profiles[prof_key]:
            to_synth.append(ident)
            continue
    orphans = sorted(set(clips) - set(by_id))
    return to_synth, orphans


def prune_orphans(manifest_path: Path, orphan_ids: list[str], dry_run: bool = False) -> tuple[int, int]:
    if not orphan_ids:
        return 0, 0
    manifest = load_manifest(manifest_path)
    clips = manifest['clips']
    removed_clips = 0
    removed_oggs = 0
    for cid in orphan_ids:
        entry = clips.pop(cid, None)
        if entry is not None:
            removed_clips += 1
            ogg = ROOT / entry['ogg']
            if ogg.is_file():
                if not dry_run:
                    ogg.unlink()
                removed_oggs += 1
    if not dry_run and removed_clips:
        save_manifest(manifest_path, manifest)
    return removed_clips, removed_oggs


def synth_part(part_idx: int, ids: list[str], player: Path, work_dir: Path,
               manifest_in: dict, tmp_dir: Path) -> Path:
    shard_dir = tmp_dir / f'p{part_idx}'
    shard_dir.mkdir(parents=True, exist_ok=True)
    ids_file = shard_dir / 'ids.json'
    shard_manifest = shard_dir / 'manifest.json'
    ids_file.write_text(json.dumps(ids, ensure_ascii=False), encoding='utf-8')
    # Start shard manifest with only metadata (no existing clips needed; builder appends new clips)
    meta = {k: v for k, v in manifest_in.items() if k != 'clips'}
    meta['clips'] = {}
    save_manifest(shard_manifest, meta)

    env = dict(os.environ)
    env['PYTHONUTF8'] = '1'
    if DEFAULT_PYTHON_AUDIO.is_dir():
        existing = env.get('PYTHONPATH', '')
        env['PYTHONPATH'] = str(DEFAULT_PYTHON_AUDIO) + (os.pathsep + existing if existing else '')
    cmd = [
        sys.executable,
        str(ROOT / 'scripts/build_aquestalk_dialogue.py'),
        '--player', str(player),
        '--work-directory', str(work_dir),
        '--ids-json', str(ids_file),
        '--manifest', str(shard_manifest),
        '--workers', '1',
        '--no-index',
        '--checkpoint-every', '200',
    ]
    res = subprocess.run(cmd, env=env, cwd=str(ROOT), capture_output=True, text=True, encoding='utf-8')
    if res.returncode != 0:
        raise RuntimeError(f'part {part_idx} failed ({res.returncode}): {res.stdout}\n{res.stderr}')
    print(f'part {part_idx}: {res.stdout.strip()}', flush=True)
    return shard_manifest


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--manifest', type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument('--player', type=Path, default=DEFAULT_PLAYER)
    parser.add_argument('--parts', type=int, default=4, help='Max parallel shard processes (1..4)')
    parser.add_argument('--events', help='Comma-separated event ids to limit synthesis to (pruning still removes all orphans)')
    parser.add_argument('--check', action='store_true', help='Report counts without modifying anything')
    parser.add_argument('--prune-only', action='store_true', help='Remove orphan clips and OGGs only')
    parser.add_argument('--dry-run', action='store_true', help='Plan actions without writing or deleting')
    args = parser.parse_args(argv)

    parts = max(1, min(4, args.parts))
    recipe = json.loads((ROOT / 'art/audio/aquestalk/recipe.json').read_text(encoding='utf-8'))
    by_id = collect_source_lines()
    manifest = load_manifest(args.manifest)
    to_synth, orphans = compute_diff(by_id, manifest['clips'], recipe['profiles'])
    if args.events:
        ev_set = {e.strip() for e in args.events.split(',') if e.strip()}
        to_synth = [ident for ident in to_synth if any(e in ev_set for e in (by_id[ident].get('events') or []))]
    print(f'Sources={len(by_id)} clips={len(manifest["clips"])} need_synth={len(to_synth)} orphans={len(orphans)}')

    if args.check:
        return 0

    if args.prune_only:
        rc, ro = prune_orphans(args.manifest, orphans, dry_run=args.dry_run)
        print(f'PRUNED: clips={rc} oggs={ro} dry_run={args.dry_run}')
        return 0

    if args.dry_run:
        print(f'DRY-RUN: would synth {len(to_synth)} line(s) in up to {parts} part(s) and prune {len(orphans)} orphan(s).')
        return 0

    if to_synth:
        n_parts = min(parts, len(to_synth))
        chunks = [to_synth[i::n_parts] for i in range(n_parts)]
        with tempfile.TemporaryDirectory(prefix='voice-ch-') as td:
            tmp_dir = Path(td)
            work_base = ROOT / '.local/tmp/voice-workers'
            work_base.mkdir(parents=True, exist_ok=True)
            shards = []
            with ThreadPoolExecutor(max_workers=n_parts) as pool:
                futs = [
                    pool.submit(synth_part, i, chunk, args.player, work_base / f'p{i}', manifest, tmp_dir)
                    for i, chunk in enumerate(chunks)
                ]
                for fut in futs:
                    shards.append(fut.result())
            # Merge synthesized clips back into main manifest
            merged = load_manifest(args.manifest)
            for shard_path in shards:
                shard_data = load_manifest(shard_path)
                merged['clips'].update(shard_data['clips'])
            merged['prosody_version'] = PROSODY_VERSION
            save_manifest(args.manifest, merged)

    # Prune orphans (dropped lines + stale orphan records)
    manifest_after = load_manifest(args.manifest)
    orphans_after = sorted(set(manifest_after['clips']) - set(by_id))
    rc, ro = prune_orphans(args.manifest, orphans_after, dry_run=False)
    print(f'DONE: synthesized={len(to_synth)} pruned_clips={rc} pruned_oggs={ro}')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
