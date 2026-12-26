#!/usr/bin/env python
"""Compare scene behaviour fingerprints between two commits, filtering out seed noise.

Usage:
    <py> scripts/behaviour_diff.py record <commit> <log-or-fingerprint.json>... [--store DIR]
    <py> scripts/behaviour_diff.py extract <log> [--scene ID] [--seed N] [--output fp.json]
    <py> scripts/behaviour_diff.py compare <base_commit_or_path> <new_commit_or_path> [--store DIR] [--json] [--output diff.json]
    <py> scripts/behaviour_diff.py list [--store DIR]

Fingerprints are kept per main commit in `<main>/.local/smoke/fingerprints/<commit>.json` so comparing
a branch against main only requires running the new commit. Each scene+role captures:
- performances and their order
- share of time per face and act
- speech events said
- ends of intents
- distances moved / separation
- fates (death/drown/in_wall/starve/loop, survival)

Reuses `timeline.py`, `smoke_checks.py` and `behaviour_rules.py` helpers.
"""
import argparse
from collections import Counter, defaultdict
from difflib import SequenceMatcher
import json
import math
import os
if os.name == 'nt':
    import msvcrt
else:
    import fcntl
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import behaviour_rules as br
import headless_server as server
import smoke_checks
import timeline

DEFAULT_STORE = server.COMMON / '.local/smoke/fingerprints'

# Fallback noise margins when only one seed is available for the baseline commit.
SINGLE_SEED_SHARE = 0.15
SINGLE_SEED_DIST = 2.5
MIN_SHARE_FLOOR = 0.12
MIN_DIST_FLOOR = 2.0


def _assign_roles(records, samples):
    """Assign deterministic cross-seed role keys (preferring `scn_*` tags, else `species/stage#idx`)."""
    tags_by_u = defaultdict(set)
    for r in records:
        if r['k'] == 'geo' and r.get('u'):
            for tag in r.get('tags', ()):
                if tag.startswith('scn_'):
                    tags_by_u[r['u']].add(tag.removeprefix('scn_'))
    for r in samples:
        u = r['u']
        for tag in r['state'].get('tags', ()):
            if tag.startswith('scn_'):
                tags_by_u[u].add(tag.removeprefix('scn_'))

    born_u = {r['u']: r['t'] for r in records if r['k'] == 'ev' and r.get('cat') == 'family'
              and r.get('msg', '').startswith('born ') and r.get('u')}
    first_seen = {}
    profiles = {}
    for r in records:
        u = r.get('u')
        if not u:
            continue
        first_seen.setdefault(u, r['t'])
        if r['k'] == 'pr':
            profiles[u] = (r.get('species') or 'unknown', r.get('stage') or 'unknown')

    s_by_u = smoke_checks.actor_samples(samples)
    yukkuri = [u for u in set(profiles) | set(born_u)
               if not (u in s_by_u and smoke_checks.is_prop(s_by_u[u][0]['state']))]
    yukkuri.sort(key=lambda u: (first_seen.get(u, 0), profiles.get(u, ('', ''))[0], profiles.get(u, ('', ''))[1], u))

    roles = {}
    counts = Counter()
    for u in yukkuri:
        if tags_by_u[u]:
            base = sorted(tags_by_u[u])[0]
        else:
            sp, st = profiles.get(u, ('unknown', 'unknown'))
            base = f'born:{sp}' if u in born_u else f'{sp}/{st}'
        idx = counts[base]
        counts[base] += 1
        roles[u] = base if idx == 0 and base not in ('born:',) else f'{base}#{idx}'
    # Simplify single-instance role names without #0 suffix (already done), and ensure unique keys.
    return roles


def _time_shares(events, win_start, win_end):
    """Compute share of total duration spent in each label from sorted [(t, label)]."""
    total = max(1, win_end - win_start)
    if not events:
        return {}
    events = sorted(events, key=lambda x: x[0])
    dur = Counter()
    for i, (t, label) in enumerate(events):
        nxt = events[i + 1][0] if i + 1 < len(events) else win_end
        span = max(0, min(nxt, win_end) - max(t, win_start))
        if span > 0 and label:
            dur[label] += span
    return {k: round(v / total, 4) for k, v in dur.items() if v > 0}


def _compact_seq(items, limit=60):
    out = []
    for item in items:
        if not out or out[-1] != item:
            out.append(item)
            if len(out) >= limit:
                break
    return out


def fingerprint_window(records, samples, raw='', win=None, seed=None):
    """Build one compact behaviour fingerprint dict for one scene run."""
    if not records:
        return dict(schema=1, scene=win or '', seed=seed, duration_ticks=0, roles={})
    win = win or records[0].get('win') or ''
    win_start = min(r['t'] for r in records)
    win_end = max(r['t'] for r in records)
    roles = _assign_roles(records, samples)
    deaths = br._extract_deaths(records)
    s_by_u = smoke_checks.actor_samples(samples)
    face_tl = br._extract_face_timeline(records, samples)
    speech = br._extract_speech(records, raw)
    pfs = br._extract_pfs(records)

    # Fates per actor via smoke_checks.fates (reused, no second implementation).
    fates_by_u = defaultdict(set)
    fate_tick = {}
    for reason, text in smoke_checks.fates(raw, ()):
        m = smoke_checks.EVENT.search(text)
        if not m:
            continue
        uid = m['uuid']
        t_m = re.search(r'\bt=(\d+)', text)
        t_val = int(t_m[1]) if t_m else win_start
        tag = reason.split(':', 1)[0].strip()
        fates_by_u[uid].add(tag)
        fate_tick.setdefault((uid, tag), t_val - win_start)
    for uid, dt in deaths.items():
        fates_by_u[uid].add('fate death')
        fate_tick.setdefault((uid, 'fate death'), dt - win_start)

    # Collect per-role action/clip timelines, intent ends, distances.
    role_data = {}
    for u, role in roles.items():
        pf_rows = pfs.get(u, ())
        perf_order = _compact_seq([p.get('sem', '') for p in pf_rows if p.get('sem') and p.get('shown') is not False])
        perf_counts = Counter(p.get('sem', '') for p in pf_rows if p.get('sem') and p.get('shown') is not False)
        first_ticks = {}
        for p in pf_rows:
            sem = p.get('sem', '')
            if sem and p.get('shown') is not False:
                first_ticks.setdefault(f'perf:{sem}', p['t'] - win_start)

        f_events = [(t, f) for t, f, *_ in face_tl.get(u, ())]
        face_share = _time_shares(f_events, win_start, win_end)
        for t, f in f_events:
            first_ticks.setdefault(f'face:{f}', t - win_start)

        # Acts from dense st.animation, ch[behavior.animation], or ev[action] starts.
        act_events = []
        rows_u = s_by_u.get(u, ())
        if rows_u and any('animation' in r['state'] for r in rows_u[:10]):
            last_a = None
            for r in rows_u:
                a = r['state'].get('animation')
                if a and a != last_a:
                    act_events.append((r['t'], a))
                    last_a = a
        else:
            for r in records:
                if r.get('u') != u:
                    continue
                if r['k'] == 'ch' and r.get('key') == 'behavior.animation' and r.get('b'):
                    act_events.append((r['t'], r['b']))
                elif r['k'] == 'ev' and r.get('cat') == 'action' and r.get('msg', '').startswith('start id='):
                    aid = br._parse_kv(r['msg'], 'id')
                    if aid:
                        act_events.append((r['t'], aid))
        act_share = _time_shares(act_events, win_start, win_end)
        for t, a in act_events:
            first_ticks.setdefault(f'act:{a}', t - win_start)

        said_counts = Counter()
        for t, verb, ev, reason, call, cnt in speech.get(u, ()):
            if verb in ('queued', 'spoken'):
                said_counts[ev] += cnt
                first_ticks.setdefault(f'said:{ev}', t - win_start)

        intent_ends = Counter()
        for r in records:
            if r.get('u') == u and r['k'] == 'ev' and r.get('cat') == 'intent' and r.get('msg', '').startswith('end id='):
                iid = br._parse_kv(r['msg'], 'id') or '?'
                res = br._parse_kv(r['msg'], 'result') or '?'
                key = f'{iid}:{res}'
                intent_ends[key] += 1
                first_ticks.setdefault(f'intent:{key}', r['t'] - win_start)

        # Distances moved and min proximity to any other role.
        pts = [r['state']['p'] for r in rows_u if r['state'].get('p') is not None]
        if len(pts) >= 2:
            total_move = sum(math.dist(a, b) for a, b in zip(pts, pts[1:]))
            net_move = math.dist(pts[0], pts[-1])
            max_from_start = max(math.dist(pts[0], p) for p in pts)
        else:
            total_move = net_move = max_from_start = 0.0

        fates = sorted(fates_by_u.get(u, ()))
        for f in fates:
            first_ticks.setdefault(f'fate:{f}', fate_tick.get((u, f), 0))
        final_hp = rows_u[-1]['state'].get('hp') if rows_u else None

        role_data[role] = dict(
            perf_order=perf_order,
            perf_counts=dict(perf_counts),
            face_share=face_share,
            act_share=act_share,
            events_said=dict(said_counts),
            intent_ends=dict(intent_ends),
            distances=dict(total_move=round(total_move, 2), net_move=round(net_move, 2), max_from_start=round(max_from_start, 2)),
            fates=fates,
            survived=u not in deaths,
            final_hp=round(final_hp, 2) if isinstance(final_hp, (int, float)) else None,
            first_ticks=first_ticks,
        )

    return dict(
        schema=1,
        scene=win,
        seed=seed,
        win_start=win_start,
        duration_ticks=win_end - win_start,
        roles=role_data,
    )


def extract_from_logs(paths, only=None, seed=None):
    records, issues = timeline.read(paths)
    raw = ''.join(line for line in timeline.lines(paths) if '[trace]' not in line)
    if seed is None:
        seeds = set(re.findall(r'\[seed\].*?\brun=(-?\d+)\b', raw))
        seed = int(next(iter(seeds))) if len(seeds) == 1 else None
    fps = []
    by_scope = defaultdict(list)
    for r in records:
        by_scope[timeline.scope(r)].append(r)
    for key, scoped in by_scope.items():
        win = scoped[0]['win']
        if only is not None and win != only:
            continue
        samples = timeline.states(scoped)
        t0, t1 = min(r['t'] for r in scoped), max(r['t'] for r in scoped)
        actors = {r['u'] for r in scoped if r.get('u') is not None}
        legacy = ''.join(
            line for line in raw.splitlines(keepends=True)
            if (ev := smoke_checks.EVENT.search(line))
            and ev['uuid'] in actors
            and t0 <= int(re.search(r'\bt=(\d+)', line)[1]) <= t1
            and f'dim={key[1]} ' in line
        )
        fps.append(fingerprint_window(scoped, samples, legacy, win=win, seed=seed))
    return fps


def _store_path(store, commit):
    return Path(store) / f'{commit}.json'


def load_commit_store(commit_or_path, store=DEFAULT_STORE):
    """Load `{scene_id: [fp, ...]}` from either a commit name in `store` or a direct JSON file/dir."""
    p = Path(commit_or_path)
    if p.is_file():
        data = json.loads(p.read_text(encoding='utf-8'))
        if 'scenes' in data:
            return data['scenes']
        return {data['scene']: [data]}
    if p.is_dir():
        scenes = defaultdict(list)
        for jf in sorted(p.rglob('*.json')):
            data = json.loads(jf.read_text(encoding='utf-8'))
            if 'scenes' in data:
                for sid, runs in data['scenes'].items():
                    scenes[sid].extend(runs)
            elif 'roles' in data and 'scene' in data:
                scenes[data['scene']].append(data)
        return dict(scenes)
    sp = _store_path(store, commit_or_path)
    if not sp.is_file():
        raise FileNotFoundError(f'No fingerprint store for {commit_or_path!r} at {sp}')
    return json.loads(sp.read_text(encoding='utf-8'))['scenes']


def _store_lock(path):
    from contextlib import contextmanager
    @contextmanager
    def _ctx():
        lock_path = path.with_suffix('.lock')
        with lock_path.open('a+b') as fh:
            fh.seek(0)
            while True:
                try:
                    if os.name == 'nt':
                        msvcrt.locking(fh.fileno(), msvcrt.LK_NBLCK, 1)
                    else:
                        fcntl.flock(fh.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
                    break
                except (PermissionError, BlockingIOError, OSError):
                    import time
                    time.sleep(0.05)
            try:
                yield
            finally:
                try:
                    fh.seek(0)
                    if os.name == 'nt':
                        msvcrt.locking(fh.fileno(), msvcrt.LK_UNLCK, 1)
                    else:
                        fcntl.flock(fh.fileno(), fcntl.LOCK_UN)
                except OSError:
                    pass
    return _ctx()


def record_fingerprints(commit, fps, store=DEFAULT_STORE):
    """Append fingerprint runs for `commit` into `<store>/<commit>.json` (deduping identical seed+scene+duration)."""
    store = Path(store)
    store.mkdir(parents=True, exist_ok=True)
    path = _store_path(store, commit)
    with _store_lock(path):
        doc = json.loads(path.read_text(encoding='utf-8')) if path.is_file() else dict(schema=1, commit=commit, scenes={})
        for fp in fps:
            sid = fp['scene']
            runs = doc['scenes'].setdefault(sid, [])
            key = (fp.get('seed'), fp.get('duration_ticks'), fp.get('win_start'))
            if any((r.get('seed'), r.get('duration_ticks'), r.get('win_start')) == key for r in runs):
                continue
            runs.append(fp)
        tmp = path.with_name(f'{path.name}.{os.getpid()}.tmp')
        tmp.write_text(json.dumps(doc, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        tmp.replace(path)
    return path


def _spread(values):
    if len(values) < 2:
        return None
    return max(values) - min(values)


def _mean(values):
    return sum(values) / len(values) if values else 0.0


def _order_diff(seqs_a, seqs_b):
    if not seqs_a or not seqs_b:
        return 0.0
    pairs_ab = [1.0 - SequenceMatcher(None, a, b).ratio() for a in seqs_a for b in seqs_b]
    between = _mean(pairs_ab)
    if len(seqs_a) >= 2:
        within = [1.0 - SequenceMatcher(None, seqs_a[i], seqs_a[j]).ratio()
                  for i in range(len(seqs_a)) for j in range(i + 1, len(seqs_a))]
        noise = max(within)
        return max(0.0, between - max(0.25, noise * 1.25))
    return between if between >= 0.4 else 0.0


def _freq_shift(runs_a, runs_b, getter):
    """Find keys whose presence rate shifted beyond the baseline's seed noise. Returns [(key, rate_a, rate_b, tick)]."""
    keys = set()
    for r in runs_a + runs_b:
        keys.update(getter(r))
    out = []
    na, nb = len(runs_a), len(runs_b)
    for k in sorted(keys):
        in_a = [1 if k in getter(r) else 0 for r in runs_a]
        in_b = [1 if k in getter(r) else 0 for r in runs_b]
        ra, rb = _mean(in_a), _mean(in_b)
        diff = abs(ra - rb)
        if na == 1 and nb == 1:
            changed = ra != rb
        elif na >= 2:
            # Stable in baseline (all 0 or all 1) -> shifted cleanly in new; or large rate jump >= 0.5.
            baseline_stable = (ra == 0.0 or ra == 1.0)
            changed = (baseline_stable and diff >= 0.5) or diff >= 0.6
        else:
            changed = diff >= 0.6
        if changed:
            # Prefer tick from the run(s) where k appeared.
            ticks = [r['first_ticks'].get(k) for r in (runs_b if rb > ra else runs_a) if k in r.get('first_ticks', {})]
            t = int(min(ticks)) if ticks else None
            out.append((k, ra, rb, t))
    return out


def _share_shift(runs_a, runs_b, field):
    keys = set()
    for r in runs_a + runs_b:
        keys.update(r.get(field, {}).keys())
    out = []
    for k in sorted(keys):
        va = [r.get(field, {}).get(k, 0.0) for r in runs_a]
        vb = [r.get(field, {}).get(k, 0.0) for r in runs_b]
        ma, mb = _mean(va), _mean(vb)
        sp = _spread(va)
        thresh = max(MIN_SHARE_FLOOR, 1.5 * sp) if sp is not None else SINGLE_SEED_SHARE
        delta = mb - ma
        if abs(delta) >= thresh:
            ticks = [r.get('first_ticks', {}).get(f'{field.split("_")[0]}:{k}') for r in (runs_b if delta > 0 else runs_a)]
            ticks = [t for t in ticks if t is not None]
            out.append((k, ma, mb, int(min(ticks)) if ticks else None))
    out.sort(key=lambda x: -abs(x[2] - x[1]))
    return out


def compare_scene(scene_id, base_runs, new_runs):
    """Compare one scene's base vs new run lists. Returns a change dict or None if within seed noise."""
    roles = sorted({r for run in base_runs + new_runs for r in run.get('roles', {})})
    changes = []  # (weight, tick, plain_text)
    for role in roles:
        ra = [run['roles'][role] for run in base_runs if role in run.get('roles', {})]
        rb = [run['roles'][role] for run in new_runs if role in run.get('roles', {})]
        if not ra and rb:
            changes.append((2.0, 0, f'{role} newly appeared ({len(rb)}/{len(new_runs)} runs)'))
            continue
        if ra and not rb:
            changes.append((2.0, 0, f'{role} disappeared (was in {len(ra)}/{len(base_runs)} runs)'))
            continue

        # 1. Fates
        for k, fa, fb, t in _freq_shift(ra, rb, lambda r: set(r.get('fates', ()))):
            verb = 'now has' if fb > fa else 'no longer has'
            tick = next((r.get('first_ticks', {}).get(f'fate:{k}') for r in (rb if fb > fa else ra)
                         if f'fate:{k}' in r.get('first_ticks', {})), t)
            changes.append((15.0, tick, f'{role} {verb} {k} ({fa:.0%} -> {fb:.0%})'))

        # 2. Performances (presence & order)
        for k, fa, fb, _ in _freq_shift(ra, rb, lambda r: set(r.get('perf_counts', ()))):
            verb = 'gained' if fb > fa else 'lost'
            tick = next((r.get('first_ticks', {}).get(f'perf:{k}') for r in (rb if fb > fa else ra)
                         if f'perf:{k}' in r.get('first_ticks', {})), None)
            changes.append((3.0, tick, f'{role} {verb} performance {k} ({fa:.0%} -> {fb:.0%})'))
        ord_d = _order_diff([r.get('perf_order', []) for r in ra], [r.get('perf_order', []) for r in rb])
        if ord_d > 0.0:
            changes.append((1.5 + ord_d, 0, f'{role} performance sequence reordered (shift={ord_d:.2f})'))

        # 3. Face share
        for k, ma, mb, tick in _share_shift(ra, rb, 'face_share')[:2]:
            changes.append((min(4.0, 2.5 * abs(mb - ma) / 0.25), tick, f'{role} face {k} share {ma:.0%} -> {mb:.0%}'))

        # 4. Act share
        for k, ma, mb, tick in _share_shift(ra, rb, 'act_share')[:2]:
            changes.append((min(4.0, 2.5 * abs(mb - ma) / 0.25), tick, f'{role} act {k} share {ma:.0%} -> {mb:.0%}'))

        # 5. Speech events
        for k, fa, fb, _ in _freq_shift(ra, rb, lambda r: set(r.get('events_said', ()))):
            verb = 'started saying' if fb > fa else 'stopped saying'
            tick = next((r.get('first_ticks', {}).get(f'said:{k}') for r in (rb if fb > fa else ra)
                         if f'said:{k}' in r.get('first_ticks', {})), None)
            changes.append((2.0, tick, f'{role} {verb} {k} ({fa:.0%} -> {fb:.0%})'))

        # 6. Intent ends
        for k, fa, fb, _ in _freq_shift(ra, rb, lambda r: set(r.get('intent_ends', ()))):
            verb = 'now ends' if fb > fa else 'no longer ends'
            tick = next((r.get('first_ticks', {}).get(f'intent:{k}') for r in (rb if fb > fa else ra)
                         if f'intent:{k}' in r.get('first_ticks', {})), None)
            changes.append((2.0, tick, f'{role} {verb} intent {k} ({fa:.0%} -> {fb:.0%})'))

        # 7. Distances
        for dkey in ('net_move', 'total_move'):
            va = [r.get('distances', {}).get(dkey, 0.0) for r in ra]
            vb = [r.get('distances', {}).get(dkey, 0.0) for r in rb]
            ma, mb = _mean(va), _mean(vb)
            sp = _spread(va)
            thresh = max(MIN_DIST_FLOOR, 1.5 * sp) if sp is not None else SINGLE_SEED_DIST
            if abs(mb - ma) >= thresh:
                changes.append((1.0 + min(3.0, abs(mb - ma) / 5.0), None,
                                f'{role} {dkey} {ma:.1f}m -> {mb:.1f}m'))

    if not changes:
        return None
    changes.sort(key=lambda x: -x[0])
    score = round(sum(c[0] for c in changes), 2)
    top = changes[0]
    summary = top[2] + (f' (+{len(changes) - 1} more)' if len(changes) > 1 else '')
    return dict(
        scene=scene_id,
        score=score,
        tick=top[1],
        sentence=summary,
        base_runs=len(base_runs),
        new_runs=len(new_runs),
        details=[dict(weight=round(w, 2), tick=t, text=txt) for w, t, txt in changes[:10]],
    )


def compare_stores(base_scenes, new_scenes):
    """Compare two `{scene: [fp, ...]}` dicts; returns sorted list of changed scenes (worst first)."""
    changed = []
    for sid in sorted(set(base_scenes) & set(new_scenes)):
        diff = compare_scene(sid, base_scenes[sid], new_scenes[sid])
        if diff is not None:
            changed.append(diff)
    changed.sort(key=lambda d: (-d['score'], d['scene']))
    return changed


def format_diff(base_label, new_label, diffs, total_common):
    lines = [f'behaviour_diff: {len(diffs)}/{total_common} scene(s) changed ({base_label} -> {new_label})']
    if not diffs:
        lines.append('  (no changes beyond seed noise)')
        return '\n'.join(lines)
    width = max(len(d['scene']) for d in diffs)
    for d in diffs:
        at = f't+{d["tick"]}' if d['tick'] is not None else '-'
        lines.append(f'  {d["scene"]:<{width}}  score={d["score"]:>5.1f}  {at:>7}  {d["sentence"]}')
    return '\n'.join(lines)


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest='cmd', required=True)

    p_ext = sub.add_parser('extract', help='Extract fingerprint(s) from a trace log.')
    p_ext.add_argument('log', type=Path)
    p_ext.add_argument('--scene')
    p_ext.add_argument('--seed', type=int)
    p_ext.add_argument('--output', type=Path)

    p_rec = sub.add_parser('record', help='Record log or fingerprint JSON into per-commit store.')
    p_rec.add_argument('commit')
    p_rec.add_argument('inputs', nargs='+', type=Path)
    p_rec.add_argument('--store', type=Path, default=DEFAULT_STORE)

    p_cmp = sub.add_parser('compare', help='Compare two commits or fingerprint JSON paths.')
    p_cmp.add_argument('base')
    p_cmp.add_argument('new')
    p_cmp.add_argument('--store', type=Path, default=DEFAULT_STORE)
    p_cmp.add_argument('--json', action='store_true')
    p_cmp.add_argument('--output', type=Path)

    p_ls = sub.add_parser('list', help='List stored commit fingerprints.')
    p_ls.add_argument('--store', type=Path, default=DEFAULT_STORE)

    args = ap.parse_args(argv)
    if args.cmd == 'extract':
        fps = extract_from_logs([args.log], only=args.scene, seed=args.seed)
        payload = fps[0] if len(fps) == 1 else dict(schema=1, scenes={fp['scene']: [fp] for fp in fps})
        text = json.dumps(payload, ensure_ascii=False, indent=2) + '\n'
        if args.output:
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(text, encoding='utf-8')
        else:
            print(text, end='')
        return 0
    if args.cmd == 'record':
        fps = []
        for inp in args.inputs:
            if inp.suffix == '.json':
                data = json.loads(inp.read_text(encoding='utf-8'))
                if 'scenes' in data:
                    for runs in data['scenes'].values():
                        fps.extend(runs)
                else:
                    fps.append(data)
            else:
                fps.extend(extract_from_logs([inp]))
        path = record_fingerprints(args.commit, fps, store=args.store)
        print(f'Recorded {len(fps)} fingerprint(s) for {args.commit} -> {path}')
        return 0
    if args.cmd == 'list':
        if not args.store.is_dir():
            print('(no stored commits)')
            return 0
        for jf in sorted(args.store.glob('*.json')):
            doc = json.loads(jf.read_text(encoding='utf-8'))
            n_runs = sum(len(v) for v in doc.get('scenes', {}).values())
            print(f'{jf.stem}  scenes={len(doc.get("scenes", {}))}  runs={n_runs}')
        return 0
    if args.cmd == 'compare':
        base_s = load_commit_store(args.base, args.store)
        new_s = load_commit_store(args.new, args.store)
        diffs = compare_stores(base_s, new_s)
        total = len(set(base_s) & set(new_s))
        payload = dict(schema=1, base=args.base, new=args.new, common_scenes=total, changed=diffs)
        if args.output:
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        if args.json:
            print(json.dumps(payload, ensure_ascii=False, indent=2))
        else:
            print(format_diff(args.base, args.new, diffs, total))
        return 0
    return 1


if __name__ == '__main__':
    raise SystemExit(main())
