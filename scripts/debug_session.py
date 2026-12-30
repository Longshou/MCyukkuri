#!/usr/bin/env python3
"""Prepare, prune, and locate per-session debug recording folders for the playground launcher.

Debug sessions live under ``.local/experimental-map/play-museum/debug-sessions/<yyyyMMdd-HHmmss>/``
(beside ``play-museum/*.session.json`` so ``build_museum_full.py --install`` never wipes them).
Total size across timestamped session folders inside that directory is capped at 2 GiB (oldest first);
files and directories that do not match this folder's own naming pattern are never deleted.

Usage:
    <py> scripts/debug_session.py prepare --root <repo> --commit <sha> --run <id> --world <name> [--stamp S]
    <py> scripts/debug_session.py latest [--root <repo>]
    <py> scripts/debug_session.py prune [--root <repo>] [--max-bytes N]
"""
import argparse
from datetime import datetime
import json
import os
from pathlib import Path
import re
import shutil
import sys

SESSIONS_REL = Path('.local/experimental-map/play-museum/debug-sessions')
PROCESS_REL = Path('.local/experimental-map/play-museum/process.json')
MAX_TOTAL_BYTES = 2 * 1024 * 1024 * 1024  # 2 GiB
SESSION_NAME_RE = re.compile(r'^\d{8}-\d{6}(?:-\d{3})?$')
FILES_LINE = 'session.txt,stdout.log,stderr.log,trace.jsonl,client.jsonl,client.jfr'


def default_root():
    return Path(__file__).resolve().parents[1]


def sessions_dir(root):
    return Path(root).resolve() / SESSIONS_REL


def dir_size(path):
    total = 0
    for cur, _, files in os.walk(path, followlinks=False):
        for name in files:
            p = Path(cur) / name
            try:
                if not p.is_symlink():
                    total += p.stat().st_size
            except OSError:
                pass
    return total


def list_sessions(base):
    """[(name, mtime, path, size)] sorted oldest first; only own timestamped subdirectories inside base."""
    if not base.is_dir():
        return []
    resolved_base = base.resolve()
    items = []
    for entry in base.iterdir():
        if not SESSION_NAME_RE.fullmatch(entry.name):
            continue
        if entry.is_symlink() or not entry.is_dir():
            continue
        resolved = entry.resolve()
        if resolved.parent != resolved_base:
            continue
        try:
            mtime = entry.stat().st_mtime
        except OSError:
            continue
        items.append((entry.name, mtime, resolved, dir_size(resolved)))
    items.sort(key=lambda row: (row[0], row[1]))
    return items


def active_debug_dir(root):
    """Best-effort lookup of the running playground's debug session dir so pruning never removes it."""
    proc_file = Path(root).resolve() / PROCESS_REL
    if not proc_file.is_file():
        return None
    try:
        data = json.loads(proc_file.read_text(encoding='utf-8-sig'))
        raw = data.get('debugSessionDir')
        pid = data.get('pid')
        if not raw or not isinstance(pid, int) or pid <= 0:
            return None
        candidate = Path(raw).resolve()
        base = sessions_dir(root).resolve()
        if candidate.parent != base:
            return None
        # Check if PID is still alive without pulling in heavy dependencies.
        if os.name == 'nt':
            import ctypes
            handle = ctypes.windll.kernel32.OpenProcess(0x1000, False, pid)
            if not handle:
                return None
            try:
                code = ctypes.c_ulong()
                alive = ctypes.windll.kernel32.GetExitCodeProcess(handle, ctypes.byref(code)) and code.value == 259
            finally:
                ctypes.windll.kernel32.CloseHandle(handle)
            return candidate if alive else None
        os.kill(pid, 0)
        return candidate
    except (OSError, ValueError, json.JSONDecodeError):
        return None


def prune(base, max_bytes=MAX_TOTAL_BYTES, keep=()):
    """Remove oldest matching session dirs in base until total size <= max_bytes."""
    keep_resolved = {Path(p).resolve() for p in keep if p}
    entries = list_sessions(base)
    total = sum(row[3] for row in entries)
    removed = []
    freed = 0
    for name, _, path, size in entries:
        if total <= max_bytes:
            break
        if path in keep_resolved:
            continue
        shutil.rmtree(path)
        removed.append(name)
        freed += size
        total -= size
    return removed, freed, total


def unique_dir(base, stamp):
    name = stamp if stamp and SESSION_NAME_RE.fullmatch(stamp) else datetime.now().strftime('%Y%m%d-%H%M%S')
    target = base / name
    if not target.exists():
        return target
    stem = name[:15]
    for i in range(1, 1000):
        candidate = base / f'{stem}-{i:03d}'
        if not candidate.exists():
            return candidate
    raise RuntimeError(f'Too many debug sessions created for timestamp {stem}')


def write_initial_session(target, *, commit, run, world, max_bytes):
    now = datetime.now().astimezone()
    lines = [
        f'commit={commit}',
        f'run={run}',
        f'world={world}',
        f'startedAt={now.isoformat(timespec="seconds")}',
        f'timezone={now.tzname() or ""}',
        f'sessionDir={target}',
        f'maxTotalBytes={max_bytes}',
        f'files={FILES_LINE}',
        'areas:',
    ]
    (target / 'session.txt').write_text('\n'.join(lines) + '\n', encoding='utf-8')


def prepare(root, *, commit, run, world, stamp=None, max_bytes=MAX_TOTAL_BYTES):
    base = sessions_dir(root)
    base.mkdir(parents=True, exist_ok=True)
    target = unique_dir(base, stamp)
    target.mkdir(parents=True, exist_ok=False)
    write_initial_session(target, commit=commit, run=run, world=world, max_bytes=max_bytes)
    active = active_debug_dir(root)
    removed, freed, remaining = prune(base, max_bytes=max_bytes, keep=(target, active))
    return target, removed, freed, remaining


def latest(root):
    entries = list_sessions(sessions_dir(root))
    return entries[-1][2] if entries else None


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest='cmd', required=True)

    p_prep = sub.add_parser('prepare', help='Create a new session folder, write session.txt, and prune old sessions')
    p_prep.add_argument('--root', type=Path, default=default_root())
    p_prep.add_argument('--commit', required=True)
    p_prep.add_argument('--run', default='unknown')
    p_prep.add_argument('--world', default='MCyukkuri-Museum')
    p_prep.add_argument('--stamp')
    p_prep.add_argument('--max-bytes', type=int, default=MAX_TOTAL_BYTES)

    p_latest = sub.add_parser('latest', help='Print the newest debug session folder path')
    p_latest.add_argument('--root', type=Path, default=default_root())

    p_prune = sub.add_parser('prune', help='Prune old debug sessions to stay within max total bytes')
    p_prune.add_argument('--root', type=Path, default=default_root())
    p_prune.add_argument('--max-bytes', type=int, default=MAX_TOTAL_BYTES)

    args = parser.parse_args()
    if args.cmd == 'prepare':
        if args.max_bytes < 0:
            parser.error('--max-bytes must be non-negative')
        target, removed, freed, _ = prepare(
            args.root, commit=args.commit, run=args.run, world=args.world,
            stamp=args.stamp, max_bytes=args.max_bytes,
        )
        if removed:
            print(f'pruned {len(removed)} old debug session(s) ({freed} bytes): {", ".join(removed)}', file=sys.stderr)
        print(str(target))
        return 0
    if args.cmd == 'latest':
        found = latest(args.root)
        if found is None:
            print('no debug sessions found', file=sys.stderr)
            return 1
        print(str(found))
        return 0
    if args.cmd == 'prune':
        if args.max_bytes < 0:
            parser.error('--max-bytes must be non-negative')
        removed, freed, remaining = prune(sessions_dir(args.root), max_bytes=args.max_bytes, keep=(active_debug_dir(args.root),))
        print(f'removed={len(removed)} freed={freed} remaining={remaining}')
        return 0
    return 1


if __name__ == '__main__':
    raise SystemExit(main())
