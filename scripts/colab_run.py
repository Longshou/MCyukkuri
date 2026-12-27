#!/usr/bin/env python
"""Run one repository command of a committed worktree on the shared warm Google Colab pool.

Usage:
    <py> scripts/colab_run.py [--worktree PATH] [--machine auto|highmem|t4|l4]
                              [--get PATH ...] [--put PATH ...] [--timeout SEC] -- <command>

Uses `scripts/colab_pool.py` (default `auto` = `highmem`, never taking a GPU slot unless `--machine l4|t4`
is passed). Extends the VM on demand only for what the command needs (full checkout for exports/gates/previews,
Python packages, Node.js, JUnit jar, ffmpeg/CJK fonts, puppeteer-core + Chrome for `player_video.mjs`).

Returns:
- Changed tracked files (and newly created non-ignored files, including export stamps) via `changes.tar`,
  applied to `--worktree` ONLY when its `HEAD` still equals the submitted commit and the worktree is clean.
- Explicit `--get PATH ...` files (under `.local/previews/` or `.local/cache/` -> main checkout; others -> worktree).
- Preview outputs written via `MCYUKKURI_PREVIEWS` -> main checkout `.local/previews/<topic>/`.
- The exact exit code of the remote command (transport failures print `COLAB_UNAVAILABLE:` and exit 1).
"""
import argparse
import json
import os
from pathlib import Path, PurePosixPath
import secrets
import shutil
import subprocess
import sys
import tarfile
import time

sys.dont_write_bytecode = True
import colab_pool as pool
import headless_server as server

MACHINE_CHOICES = ('auto', *sorted(pool.MACHINES))
DEFAULT_MACHINE = 'auto'
DEFAULT_TIMEOUT = 3600


def normalize_rel_path(raw):
    """Validate and normalize a strictly repo-relative POSIX path (no absolute paths or '..')."""
    text = str(raw).replace('\\', '/').strip()
    while text.startswith('./'):
        text = text[2:]
    text = text.rstrip('/')
    if not text or text.startswith('/') or (len(text) >= 2 and text[1] == ':'):
        raise ValueError(f'Path must be repo-relative: {raw!r}')
    pure = PurePosixPath(text)
    if any(part == '..' for part in pure.parts):
        raise ValueError(f'Path must not contain ..: {raw!r}')
    return pure.as_posix()


def detect_needs(cmd):
    """Infer minimal on-demand VM setup needs from the remote command tokens."""
    joined = ' '.join(cmd).replace('\\', '/').lower()
    needs = {
        'checkout_mode': 'full',
        'py_pkgs': [],
        'node': False,
        'junit': False,
        'gl_deps': False,
        'player_render': False,
        'review_server': False,
    }
    py_pkgs = {}

    def add_pkgs(*pairs):
        for mod, pkg in pairs:
            py_pkgs[mod] = pkg

    is_player_video = 'player_video.mjs' in joined or ('preview.py' in joined and ' inbox ' in f' {joined} ' and ' video ' in f' {joined} ')
    is_gates = 'scripts/gates.py' in joined or any(Path(tok.replace('\\', '/')).name == 'gates.py' for tok in cmd)
    is_export = 'scripts/export.py' in joined or any(Path(tok.replace('\\', '/')).name == 'export.py' for tok in cmd)
    is_preview = 'scripts/preview.py' in joined or any(Path(tok.replace('\\', '/')).name == 'preview.py' for tok in cmd)
    is_javac_only = any(Path(tok.replace('\\', '/')).name in ('javac_check.sh', 'javac_serial.py') for tok in cmd)

    if is_javac_only and not (is_gates or is_export or is_preview or is_player_video):
        needs['checkout_mode'] = 'sparse'
        needs['junit'] = True
    elif is_gates:
        add_pkgs(('PIL', 'Pillow'), ('numpy', 'numpy'), ('nbtlib', 'nbtlib'))
        needs['node'] = True
        needs['junit'] = True
    elif is_export:
        add_pkgs(('PIL', 'Pillow'), ('numpy', 'numpy'))
        needs['node'] = True
    elif is_player_video:
        add_pkgs(('PIL', 'Pillow'), ('numpy', 'numpy'))
        needs['node'] = True
        needs['gl_deps'] = True
        needs['player_render'] = True
        needs['review_server'] = True
    elif is_preview:
        add_pkgs(('PIL', 'Pillow'), ('numpy', 'numpy'))
        needs['node'] = True
        needs['gl_deps'] = True
    else:
        add_pkgs(('PIL', 'Pillow'), ('numpy', 'numpy'))

    needs['py_pkgs'] = [[mod, pkg] for mod, pkg in py_pkgs.items()]
    return needs


def pack_puts(source, put_paths, out_tar):
    """Bundle local --put files/dirs into an uncompressed tar and return the VM manifest list."""
    if not put_paths:
        return []
    manifest = []
    with tarfile.open(out_tar, 'w') as tar:
        for idx, raw in enumerate(put_paths):
            rel = normalize_rel_path(raw)
            is_shared_local = rel.startswith('.local/previews/') or rel.startswith('.local/cache/') or rel in ('.local/previews', '.local/cache')
            candidates = [source / rel]
            if is_shared_local:
                candidates.append(server.COMMON / rel)
            src = next((c for c in candidates if c.exists()), None)
            if src is None:
                raise FileNotFoundError(f'--put path not found: {raw} (checked {", ".join(str(c) for c in candidates)})')
            arc = f'p{idx:03d}/{PurePosixPath(rel).name}'
            if src.is_file():
                tar.add(src, arcname=arc, recursive=False)
            else:
                for item in sorted(src.rglob('*')):
                    if item.is_file():
                        tar.add(item, arcname=f'{arc}/{item.relative_to(src).as_posix()}', recursive=False)
            target = 'common' if rel.startswith('.local/cache/') or rel == '.local/cache' else 'tree'
            manifest.append({'rel': rel, 'arc': arc, 'target': target})
    return manifest


def _safe_extract_into(tar_path, dest_root, *, atomic=True):
    """Extract tar members safely under ``dest_root``, rejecting escapes and links."""
    dest_root = Path(dest_root).resolve()
    dest_root.mkdir(parents=True, exist_ok=True)
    extracted = []
    with tarfile.open(tar_path, 'r:*') as tar:
        members = tar.getmembers()
        for member in members:
            if member.islnk() or member.issym():
                raise RuntimeError(f'Refusing link member in returned archive: {member.name}')
            rel = normalize_rel_path(member.name)
            target = (dest_root / rel).resolve()
            target.relative_to(dest_root)
        for member in members:
            if not member.isfile():
                continue
            rel = normalize_rel_path(member.name)
            target = dest_root / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            src_fh = tar.extractfile(member)
            if src_fh is None:
                continue
            data = src_fh.read()
            if atomic:
                tmp = target.with_name(f'{target.name}.{secrets.token_hex(3)}.tmp')
                tmp.write_bytes(data)
                os.replace(tmp, target)
            else:
                target.write_bytes(data)
            extracted.append(rel)
    return extracted


def apply_changes_to_worktree(source, expected_commit, manifest_path, changes_tar_path):
    """Apply returned tracked changes + new non-ignored files to ``source`` only if HEAD is unchanged and clean."""
    if not manifest_path.is_file():
        return {'applied': False, 'reason': 'no changes manifest', 'modified': [], 'added': [], 'deleted': []}
    manifest = json.loads(manifest_path.read_text(encoding='utf-8'))
    modified = manifest.get('modified') or []
    added = manifest.get('added') or []
    deleted = manifest.get('deleted') or []
    if not (modified or added or deleted):
        return {'applied': True, 'modified': [], 'added': [], 'deleted': []}

    head_now = pool.git(source, 'rev-parse', 'HEAD')
    if head_now != expected_commit:
        raise RuntimeError(
            f'Refusing to apply remote changes: worktree HEAD changed from {expected_commit[:9]} to {head_now[:9]}.'
        )
    if pool.git(source, 'status', '--porcelain'):
        raise RuntimeError(
            f'Refusing to apply remote changes: worktree {source} now has uncommitted local edits.'
        )

    if changes_tar_path.is_file():
        _safe_extract_into(changes_tar_path, source, atomic=True)
    for rel in deleted:
        norm = normalize_rel_path(rel)
        target = (source / norm).resolve()
        target.relative_to(source.resolve())
        if target.is_file() or target.is_symlink():
            target.unlink()
    return {'applied': True, 'modified': modified, 'added': added, 'deleted': deleted}


def apply_gets(source, gets_tar_path):
    """Extract returned --get files: `.local/previews/` and `.local/cache/` go to main checkout, others to worktree."""
    if not gets_tar_path.is_file():
        return []
    extracted = []
    with tarfile.open(gets_tar_path, 'r:*') as tar:
        for member in tar.getmembers():
            if member.islnk() or member.issym():
                raise RuntimeError(f'Refusing link member in gets archive: {member.name}')
            if not member.isfile():
                continue
            rel = normalize_rel_path(member.name)
            base = server.COMMON if (rel.startswith('.local/previews/') or rel.startswith('.local/cache/')) else source
            target = (base / rel).resolve()
            target.relative_to(base.resolve())
            target.parent.mkdir(parents=True, exist_ok=True)
            src_fh = tar.extractfile(member)
            if src_fh is None:
                continue
            tmp = target.with_name(f'{target.name}.{secrets.token_hex(3)}.tmp')
            tmp.write_bytes(src_fh.read())
            os.replace(tmp, target)
            extracted.append(str(target))
    return extracted


def apply_previews(previews_tar_path):
    """Extract preview topic outputs into the main checkout's `.local/previews/`."""
    if not previews_tar_path.is_file():
        return []
    previews_root = server.COMMON / '.local/previews'
    with pool.file_lock(previews_root / '.publish.lock'):
        return _safe_extract_into(previews_tar_path, previews_root, atomic=True)


def parse_args(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--worktree', type=Path, help='Run this committed worktree HEAD on Colab (must be clean)')
    parser.add_argument('--machine', choices=MACHINE_CHOICES, default=DEFAULT_MACHINE,
                        help=f'Colab machine shape (default: {DEFAULT_MACHINE} = highmem; gpu only when named)')
    parser.add_argument('--get', dest='gets', action='append', default=[], metavar='PATH',
                        help='Extra repo-relative file or dir to fetch back (repeatable)')
    parser.add_argument('--put', dest='puts', action='append', default=[], metavar='PATH',
                        help='Extra repo-relative file or dir to upload before running (repeatable)')
    parser.add_argument('--timeout', type=float, default=DEFAULT_TIMEOUT,
                        help=f'Remote execution timeout in seconds (default: {DEFAULT_TIMEOUT})')
    parser.add_argument('command', nargs=argparse.REMAINDER, help='Command to run on the VM after `--`')
    args = parser.parse_args(argv)
    cmd = list(args.command)
    if cmd and cmd[0] == '--':
        cmd = cmd[1:]
    if not cmd:
        parser.error('Specify the command to run after `--`')
    args.command = cmd
    args.gets = [normalize_rel_path(p) for p in args.gets]
    args.puts = [normalize_rel_path(p) for p in args.puts]
    if args.timeout <= 0:
        parser.error('--timeout must be > 0')
    return args


def main(argv=None):
    args = parse_args(argv)
    source = pool.require_clean_worktree(args.worktree, purpose='Colab run')
    needs = detect_needs(args.command)
    commit = pool.git(source, 'rev-parse', 'HEAD')

    run_tag = f'colab-run-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}'
    tmp_stage = server.COMMON / '.local/tmp' / run_tag
    extract_dir = tmp_stage / 'extracted'
    tmp_stage.mkdir(parents=True, exist_ok=False)
    keep_stage = False

    try:
        puts_tar = tmp_stage / '_puts.tar'
        put_manifest = pack_puts(source, args.puts, puts_tar)
        extra_uploads = {puts_tar: 'puts.tar'} if put_manifest else None

        short_cmd = ' '.join(Path(tok.replace('\\', '/')).name if idx < 2 else tok for idx, tok in enumerate(args.command[:4]))
        label = f'Colab run ({short_cmd[:48]})'
        run_info = pool.run_pooled_job(
            source=source,
            job_kind='run',
            requested_machine=args.machine,
            job_payload={
                'cmd': args.command,
                'checkout_mode': needs['checkout_mode'],
                'needs': needs,
                'gets': args.gets,
                'puts': put_manifest,
            },
            stage_dir=tmp_stage,
            extract_to=extract_dir,
            timeout=args.timeout,
            label=label,
            extra_uploads=extra_uploads,
        )

        result_file = extract_dir / 'colab_result.json'
        summary = json.loads(result_file.read_text(encoding='utf-8')) if result_file.is_file() else {}
        cmd_rc = int(summary.get('exit_code', run_info['exec_rc']))
        timings = run_info['local_timings']
        remote_t = summary.get('timing') or {}
        usage_during = run_info['usage_during']

        try:
            change_res = apply_changes_to_worktree(
                source, commit, extract_dir / 'changes_manifest.json', extract_dir / 'changes.tar',
            )
        except RuntimeError as exc:
            keep_stage = True
            saved = server.COMMON / '.local/tmp' / f'{run_tag}-saved'
            saved.mkdir(parents=True, exist_ok=True)
            for name in ('changes_manifest.json', 'changes.tar', 'colab_result.json'):
                src_f = extract_dir / name
                if src_f.is_file():
                    shutil.copy2(src_f, saved / name)
            print(f'ERROR: {exc}\nReturned changes saved to {saved}', file=sys.stderr, flush=True)
            return 1

        got_files = apply_gets(source, extract_dir / 'gets.tar')
        preview_files = apply_previews(extract_dir / 'previews.tar')

        changed_total = len(change_res['modified']) + len(change_res['added']) + len(change_res['deleted'])
        if changed_total:
            print(
                f'Applied to {source}: {len(change_res["modified"])} modified, '
                f'{len(change_res["added"])} added, {len(change_res["deleted"])} deleted',
                flush=True,
            )
        if got_files:
            print(f'Fetched --get files: {len(got_files)} file(s)', flush=True)
        for missing in summary.get('gets_missing') or ():
            print(f'WARNING: --get path not found on VM: {missing}', file=sys.stderr, flush=True)
        if preview_files:
            topics = ', '.join(summary.get('previews_collected') or ())
            print(f'Previews saved to {server.COMMON / ".local/previews"} ({len(preview_files)} file(s); topics: {topics})', flush=True)
        if summary.get('chrome'):
            ch = summary['chrome']
            print(f'Colab Chrome: backend={ch.get("backend")} chrome={ch.get("chrome")}', flush=True)

        print(
            f'Colab run wall={timings["total_wall_s"]:.1f}s ({("cold" if run_info["was_cold"] else "warm")}) '
            f'machine={run_info["machine"]} ensure={timings.get("ensure_s", 0):.1f}s '
            f'up={timings.get("upload_and_launch_s", 0):.1f}s checkout={remote_t.get("checkout_s", 0):.1f}s '
            f'setup_extra={remote_t.get("setup_extra_s", 0):.1f}s cmd={remote_t.get("cmd_s", 0):.1f}s '
            f'pack={remote_t.get("pack_s", 0):.1f}s dl={timings.get("download_s", 0):.1f}s '
            f'rc={cmd_rc} cu_rate={usage_during["rate_per_hr"] if usage_during else None}/hr '
            f'cu_delta={run_info["cu_spent_delta"]} cu_est={run_info["cu_spent_est"]}',
            flush=True,
        )
        return cmd_rc
    finally:
        if not keep_stage:
            shutil.rmtree(tmp_stage, ignore_errors=True)


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print('Interrupted; remote job stopped (warm pool session kept for idle auto-stop).', file=sys.stderr)
        raise SystemExit(130)
    except pool.ColabUnavailableError as error:
        print(f'COLAB_UNAVAILABLE: {error}', file=sys.stderr)
        raise SystemExit(1)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
