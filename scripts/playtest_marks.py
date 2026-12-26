#!/usr/bin/env python
"""List, inspect, and archive playtest marks written by the in-game mark key (记一笔)."""
import argparse
from bisect import bisect_left
from collections import defaultdict
import json
import math
from pathlib import Path
import re
import shutil
import sys

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import behaviour_rules  # noqa: E402
import timeline  # noqa: E402

SPEECH_EV_RE = re.compile(r'\bevent=([a-z0-9_]+)\b')


def default_marks_dir():
    return behaviour_rules.ROOT / '.local/experimental-map/museum/mcyukkuri-marks'


def _mark_dirs(marks_dir):
    marks_dir = Path(marks_dir)
    if not marks_dir.is_dir():
        return []
    out = []
    for child in marks_dir.iterdir():
        if child.name == 'done' or not child.is_dir():
            continue
        meta_file = child / 'mark.json'
        if meta_file.is_file():
            out.append(child)
    return out


def list_marks(marks_dir):
    """Return mark metadata dicts, newest first."""
    items = []
    for folder in _mark_dirs(marks_dir):
        meta = json.loads((folder / 'mark.json').read_text(encoding='utf-8'))
        meta.setdefault('id', folder.name)
        meta['_dir'] = folder
        items.append(meta)
    items.sort(key=lambda m: (str(m.get('time', '')), str(m.get('id', ''))), reverse=True)
    return items


def format_list(marks):
    if not marks:
        return 'No playtest marks found.'
    lines = []
    for m in marks:
        num = m.get('number')
        num_s = f'#{num}' if num is not None else '#?'
        where = m.get('sceneNumber') or m.get('scene') or m.get('field') or '-'
        sentence = (m.get('sentence') or '').strip() or '(无说明)'
        flags = []
        folder = m.get('_dir')
        if folder is not None:
            for name, label in (('shot.png', 'shot'), ('trace.jsonl', 'trace'), ('log.txt', 'log')):
                if (folder / name).is_file():
                    flags.append(label)
        if m.get('tailComplete') is False:
            flags.append('partial')
        suffix = f'  [{",".join(flags)}]' if flags else ''
        lines.append(f'{m["id"]}  {num_s:>4}  {m.get("time", "")}  {where}  {sentence}{suffix}')
    return '\n'.join(lines)


def _nearest_player_pos(player_samples, tick, fallback):
    if not player_samples:
        return fallback
    ticks, positions = player_samples
    idx = bisect_left(ticks, tick)
    if idx <= 0:
        return positions[0]
    if idx >= len(ticks):
        return positions[-1]
    before, after = ticks[idx - 1], ticks[idx]
    return positions[idx - 1] if tick - before <= after - tick else positions[idx]


def _spoken_word(row):
    kind = row['k']
    if kind == 'pf':
        line = (row.get('facts') or {}).get('line') or ''
        return f'line:{line}' if line else None
    if kind == 'ev':
        cat = row.get('cat')
        msg = row.get('msg') or ''
        if cat == 'arbiter' and 'speech queued' in msg:
            m = SPEECH_EV_RE.search(msg)
            return m.group(1) if m else msg
        if cat == 'social' and 'speech' in msg and 'spoken=true' in msg:
            m = SPEECH_EV_RE.search(msg)
            return m.group(1) if m else msg
    return None


def _rel_sec(tick, mark_tick):
    return f'{(tick - mark_tick) / 20.0:+.1f}s'


def build_stories(meta, records):
    """Build one short chronological story per nearby yukkuri (lookedAt first, then closest)."""
    mark_tick = meta.get('tick') or 0
    player = meta.get('player') or {}
    player_uuid = player.get('uuid')
    player_fallback = player.get('pos')

    pl_by_tick = []
    if player_uuid:
        for r in records:
            if r['k'] == 'pl' and r.get('u') == player_uuid and isinstance(r.get('p'), list) and len(r['p']) == 3:
                pl_by_tick.append((r['t'], r['p']))
    pl_by_tick.sort(key=lambda pair: pair[0])
    player_samples = ([t for t, _ in pl_by_tick], [p for _, p in pl_by_tick]) if pl_by_tick else None

    states_by_u = defaultdict(list)
    for row in timeline.states(records):
        if row.get('u') is not None:
            states_by_u[row['u']].append(row)

    events_by_u = defaultdict(list)
    for r in records:
        if r.get('u') is not None and r['k'] in ('ev', 'pf', 'fs'):
            events_by_u[r['u']].append(r)

    nearby = list(meta.get('nearby') or [])
    looked_uuid = (meta.get('lookedAt') or {}).get('uuid')
    known_u = {n['uuid']: n for n in nearby if n.get('uuid')}
    order = []
    if looked_uuid:
        order.append(looked_uuid)
    for n in nearby:
        u = n.get('uuid')
        if u and u not in order:
            order.append(u)
    for u in sorted(set(states_by_u) | set(events_by_u)):
        if u != player_uuid and u not in order:
            order.append(u)

    stories = []
    for u in order:
        info = known_u.get(u, {})
        st_rows = states_by_u.get(u, [])
        ev_rows = events_by_u.get(u, [])
        if not info and not st_rows:
            continue
        if st_rows and 'item' in st_rows[0]['state']:
            continue

        dists = []
        beats = []
        prev_beh = prev_face = None
        for row in st_rows:
            s = row['state']
            t = row['t']
            beh = s.get('behavior') or ((s.get('drive') or {}).get('current') or '')
            face = s.get('face') or ''
            p = s.get('p')
            pl_pos = _nearest_player_pos(player_samples, t, player_fallback)
            dist = math.dist(p, pl_pos) if isinstance(p, list) and len(p) == 3 and isinstance(pl_pos, list) and len(pl_pos) == 3 else None
            if dist is not None:
                dists.append((t, dist))
            if beh != prev_beh or face != prev_face:
                d_txt = f' {dist:.1f}m' if dist is not None else ''
                beats.append((t, f'{_rel_sec(t, mark_tick)} beh={beh or "-"} face={face or "-"}{d_txt}'))
                prev_beh, prev_face = beh, face

        words = []
        for ev in ev_rows:
            w = _spoken_word(ev)
            if w:
                t = ev['t']
                words.append((t, f'{_rel_sec(t, mark_tick)} say="{w}"'))
                beats.append((t, f'{_rel_sec(t, mark_tick)} say="{w}"'))
        beats.sort(key=lambda item: item[0])

        # Keep the story compact: deduplicate adjacent identical entries and cap beat count.
        compact = []
        for _, line in beats:
            if not compact or compact[-1] != line:
                compact.append(line)
        if len(compact) > 20:
            compact = compact[:10] + [f'... ({len(compact) - 18} more) ...'] + compact[-8:]

        dist_summary = ''
        if dists:
            vals = [d for _, d in dists]
            at_mark = min(dists, key=lambda pair: abs(pair[0] - mark_tick))[1]
            dist_summary = f'dist {min(vals):.1f}..{max(vals):.1f}m (at mark {at_mark:.1f}m)'
        elif info.get('distance') is not None:
            dist_summary = f'dist {info["distance"]:.1f}m'

        stories.append(dict(
            uuid=u,
            name=info.get('name') or u[:8],
            form=info.get('form') or '',
            stage=info.get('stage') or '',
            looked_at=(u == looked_uuid),
            traits=info.get('traits') or {},
            distance=dist_summary,
            words=[line for _, line in words],
            beats=compact,
        ))
    return stories


def inspect_mark(marks_dir, mark_id, include_hints=False):
    folder = _resolve_mark(marks_dir, mark_id)
    meta = json.loads((folder / 'mark.json').read_text(encoding='utf-8'))
    trace_path = folder / 'trace.jsonl'
    log_path = folder / 'log.txt'
    records, issues = timeline.read([trace_path]) if trace_path.is_file() else ([], [])

    lines = [
        f'Mark {meta.get("id", folder.name)} (#{meta.get("number", "?")})',
        f'Time: {meta.get("time", "-")}  Tick: {meta.get("tick", "-")}  Commit: {meta.get("commit", "-")}',
        f'Sentence: {(meta.get("sentence") or "").strip() or "(无说明)"}',
    ]
    scene_parts = [p for p in (meta.get('sceneNumber'), meta.get('scene'), meta.get('field')) if p]
    lines.append(f'Where: {" / ".join(scene_parts) if scene_parts else "-"}')
    player = meta.get('player')
    if isinstance(player, dict):
        lines.append(f'Player: {player.get("name", "?")} pos={player.get("pos")} yaw={player.get("yaw")} pitch={player.get("pitch")}')
    looked = meta.get('lookedAt')
    if isinstance(looked, dict):
        lines.append(f'LookedAt: {looked.get("name")} ({looked.get("uuid")}) {looked.get("form")} {looked.get("distance")}m')
    cost = meta.get('ringCost')
    if isinstance(cost, dict) and cost.get('ticks'):
        lines.append(f'RingCost: avg={cost.get("avgMs")}ms max={cost.get("maxMs")}ms actors={cost.get("actors")} ticks={cost.get("ticks")}')
    shot_path = folder / 'shot.png'
    if shot_path.is_file():
        lines.append(f'Shot: {shot_path}')
    if issues:
        lines.append(f'TraceIssues: {len(issues)} ({issues[0]})')

    stories = build_stories(meta, records)
    lines.append('')
    lines.append(f'Stories ({len(stories)} yukkuri):')
    for s in stories:
        tag = ' [lookedAt]' if s['looked_at'] else ''
        traits = s['traits']
        trait_s = ' '.join(f'{k[:3]}={traits[k]}' for k in ('intelligence', 'friendliness', 'boldness', 'attachment', 'self_control') if k in traits)
        head = f'- {s["name"]} ({s["uuid"][:8]}){tag} {s["form"]} {s["stage"]}  {s["distance"]}'
        if trait_s:
            head += f'  [{trait_s}]'
        lines.append(head)
        for beat in s['beats']:
            lines.append(f'    {beat}')

    lines.append('')
    if trace_path.is_file():
        paths = [trace_path, log_path] if log_path.is_file() else [trace_path]
        report = behaviour_rules.analyze_logs(paths)
        lines.append(behaviour_rules.format_table(report, include_hints=include_hints))
    else:
        lines.append('behaviour_rules: no trace.jsonl')
    return '\n'.join(lines)


def _resolve_mark(marks_dir, mark_id):
    if not mark_id or '/' in mark_id or '\\' in mark_id or mark_id in ('.', '..', 'done'):
        raise ValueError(f'Invalid mark id: {mark_id!r}')
    folder = Path(marks_dir) / mark_id
    if not (folder / 'mark.json').is_file():
        raise FileNotFoundError(f'Mark not found: {folder}')
    return folder


def archive_mark(marks_dir, mark_id):
    src = _resolve_mark(marks_dir, mark_id)
    done_dir = Path(marks_dir) / 'done'
    done_dir.mkdir(parents=True, exist_ok=True)
    dst = done_dir / src.name
    if dst.exists():
        raise FileExistsError(f'Archive destination already exists: {dst}')
    shutil.move(str(src), str(dst))
    return dst


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('id', nargs='?', help='Mark id to inspect (default: list all marks, newest first)')
    ap.add_argument('--dir', type=Path, default=default_marks_dir(), help='Marks directory (default: playground mcyukkuri-marks)')
    ap.add_argument('--done', metavar='ID', help='Move mark ID into <dir>/done/')
    ap.add_argument('--include-hints', action='store_true', help='Include hint-tier behaviour_rules hits')
    args = ap.parse_args(argv)
    try:
        if args.done:
            dst = archive_mark(args.dir, args.done)
            print(f'Archived {args.done} -> {dst}')
        elif args.id:
            print(inspect_mark(args.dir, args.id, include_hints=args.include_hints))
        else:
            print(format_list(list_marks(args.dir)))
        return 0
    except (OSError, ValueError, json.JSONDecodeError) as err:
        print(f'ERROR: {err}', file=sys.stderr)
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
