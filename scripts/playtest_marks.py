#!/usr/bin/env python
"""List, inspect, and archive playtest marks written by the in-game mark key (记一笔)."""
import argparse
from bisect import bisect_left
from collections import Counter, defaultdict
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
DRAWN_LINE_RE = re.compile(
    r'\[drawn\]\s+(?P<kind>slide|stuck_clip|face_differs|clip_differs|jump|bubble_cut)\s+'
    r'(?P<species>\S+)\s+#(?P<id>\d+)\s+uuid=(?P<uuid>\S+)\s+t=(?P<t>-?\d+)\s+'
    r'pos=(?P<pos>\S+)\s+clip=(?P<clip>\S+)\s+speed=(?P<speed>\S+)\s+stride=(?P<stride>\S+)\s+'
    r'server=(?P<server>\S+)\s+for=(?P<for_ticks>\d+)ticks'
)
MOVING_CLIPS = frozenset({
    'waddle', 'run', 'frail_walk', 'weak_crawl', 'swagger_walk',
    'hop', 'hop_leg', 'hat_hop_up', 'joy_jump', 'lunge_ram',
    'walk_look_back', 'predator_fly', 'predator_pounce', 'predator_leap',
    'boat_paddle', 'boat_paddle_braid', 'boat_drift', 'boat_thrown',
    'water_struggle', 'water_struggle_tail', 'water_flail', 'water_flail_tail',
    'water_bob_lunge', 'water_plunge', 'water_hat_climb', 'water_hat_push',
    'house_carry', 'house_crawl', 'slide_down', 'roll',
    'supine_slide', 'supine_getup', 'stagger', 'stagger_catch', 'stagger_sit',
    'sukkiri_alice_chase', 'hat_slide_over', 'hat_stumble', 'hat_jostle',
})
GAIT_REFS = {
    'waddle': 0.07,
    'swagger_walk': 0.07,
    'frail_walk': 0.035,
    'weak_crawl': 0.01,
    'run': 0.10,
}


def default_client_log():
    local = behaviour_rules.ROOT / '.local/experimental-map/museum/logs/latest.log'
    if local.is_file():
        return local
    import subprocess
    common = subprocess.check_output(
        ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'],
        cwd=behaviour_rules.ROOT, text=True).strip()
    return Path(common).parent / '.local/experimental-map/museum/logs/latest.log'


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
            for name, label in (('shot.png', 'shot'), ('trace.jsonl', 'trace'), ('client.jsonl', 'client'), ('log.txt', 'log')):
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


def _is_moving_clip(clip):
    return bool(clip) and (clip in MOVING_CLIPS or clip.startswith('walk_'))


def read_client(client_path):
    """Read client.jsonl into (head, player_rows, body_rows_by_uuid, issues)."""
    head = {}
    player_rows = []
    by_uuid = defaultdict(list)
    issues = []
    path = Path(client_path)
    for lineno, raw in enumerate(path.read_text(encoding='utf-8').splitlines(), 1):
        line = raw.strip()
        if not line:
            continue
        try:
            row = json.loads(line)
        except json.JSONDecodeError as err:
            issues.append(f'line {lineno}: {err}')
            continue
        kind = row.get('k')
        if kind == 'head':
            head = row
        elif kind == 'pl':
            player_rows.append(row)
        elif kind == 'dr' and row.get('u'):
            by_uuid[row['u']].append(row)
    for rows in by_uuid.values():
        rows.sort(key=lambda r: (r.get('t', 0), r.get('f', 0)))
    player_rows.sort(key=lambda r: (r.get('t', 0), r.get('f', 0)))
    return head, player_rows, by_uuid, issues


def _nearest_server_state(server_states, tick):
    if not server_states:
        return None
    ticks, states = server_states
    idx = bisect_left(ticks, tick)
    if idx <= 0:
        return states[0]
    if idx >= len(ticks):
        return states[-1]
    return states[idx - 1] if tick - ticks[idx - 1] <= ticks[idx] - tick else states[idx]


def analyze_client(by_uuid, server_records=None):
    """Compare drawn client samples against themselves and server trace states.
    Returns (summary_by_uuid, diffs_list)."""
    srv_by_u = {}
    if server_records:
        grouped = defaultdict(list)
        for row in timeline.states(server_records):
            u = row.get('u')
            if u:
                grouped[u].append((row['t'], row['state']))
        for u, pairs in grouped.items():
            pairs.sort(key=lambda p: p[0])
            srv_by_u[u] = ([t for t, _ in pairs], [s for _, s in pairs])

    summaries = {}
    diffs = []
    for u, rows in by_uuid.items():
        if not rows:
            continue
        on_count = sum(1 for r in rows if r.get('on'))
        clips = Counter(r.get('clip') or '' for r in rows if r.get('clip'))
        faces = Counter(r.get('face') or '' for r in rows if r.get('face'))
        bubbles = []
        seen_b = set()
        for r in rows:
            b = r.get('bubble')
            if b and b not in seen_b:
                seen_b.add(b)
                bubbles.append(b)
        summaries[u] = dict(
            samples=len(rows),
            on_pct=round(100.0 * on_count / len(rows), 1),
            clips=[f'{c}({n})' for c, n in clips.most_common(3)],
            faces=[f'{f}({n})' for f, n in faces.most_common(3)],
            bubbles=bubbles[:3],
            species=rows[0].get('sp') or '',
            entity_id=rows[0].get('id'),
        )

        srv_series = srv_by_u.get(u)
        prev = None
        slide_start = fast_start = stuck_start = frozen_start = face_start = clip_start = None
        slide_origin = stuck_origin = None
        emitted = {}

        def _emit(kind, r, detail, for_ticks):
            t = r.get('t', 0)
            last = emitted.get(kind)
            if last is not None and t - last < 100:
                return
            emitted[kind] = t
            diffs.append(dict(
                kind=kind,
                uuid=u,
                species=r.get('sp') or '',
                entity_id=r.get('id'),
                tick=t,
                clip=r.get('clip') or '',
                detail=detail,
                for_ticks=for_ticks,
            ))

        for r in rows:
            t = r.get('t', 0)
            pos = r.get('pos')
            clip = r.get('clip') or ''
            face = r.get('face') or ''
            s_face = r.get('sFace') or ''
            s_clip = r.get('sClip') or ''
            beh = r.get('beh') or ''
            op = r.get('op') or 'NONE'
            veh = bool(r.get('veh'))
            gnd = r.get('gnd', True)
            hurt = bool(r.get('hurt'))
            water = bool(r.get('water'))
            phase = r.get('phase', 0.0)
            dur = r.get('dur', 0.0)
            loop = bool(r.get('loop'))

            if r.get('bCut'):
                _emit('bubble_cut', r, f'lines={r.get("bLines", "?")}/4', 0)

            srv_st = _nearest_server_state(srv_series, t)
            if srv_st is not None:
                if srv_st.get('face'):
                    s_face = srv_st['face']
                if srv_st.get('animation'):
                    s_clip = srv_st['animation']
                if srv_st.get('behavior'):
                    beh = srv_st['behavior']

            if prev is not None and prev.get('t', 0) < t and t - prev.get('t', 0) <= 10:
                dt = t - prev['t']
                pp = prev.get('pos')
                if isinstance(pos, list) and len(pos) == 3 and isinstance(pp, list) and len(pp) == 3:
                    dx, dy, dz = pos[0] - pp[0], pos[1] - pp[1], pos[2] - pp[2]
                    horiz = math.hypot(dx, dz)
                    dist3 = math.sqrt(dx * dx + dy * dy + dz * dz)
                    speed = horiz / dt
                    ref = GAIT_REFS.get(clip, 0.0)
                    stride = (speed / ref) if ref > 0 else 0.0
                    self_ground = (not veh) and op == 'NONE' and gnd and (not hurt) and (not water)

                    if veh == bool(prev.get('veh')) and op == 'NONE' and dist3 >= 1.5 and dist3 / dt >= 0.6:
                        _emit('jump', r, f'd={dist3:.2f} speed={dist3/dt:.2f}', dt)
                        slide_start = fast_start = stuck_start = frozen_start = face_start = clip_start = None
                        prev = r
                        continue

                    if self_ground and not _is_moving_clip(clip) and speed >= 0.035:
                        if slide_start is None:
                            slide_start = prev['t']
                            slide_origin = pp
                        span = t - slide_start
                        disp = math.hypot(pos[0] - slide_origin[0], pos[2] - slide_origin[2])
                        if span >= 12 and disp >= 0.40:
                            _emit('slide', r, f'speed={speed:.3f} beh={beh}', span)
                    else:
                        slide_start = None

                    if self_ground and ref > 0 and stride >= 2.2:
                        if fast_start is None:
                            fast_start = prev['t']
                        span = t - fast_start
                        if span >= 20:
                            _emit('slide', r, f'stride={stride:.2f} speed={speed:.3f}', span)
                    else:
                        fast_start = None

                    if self_ground and ref > 0 and speed < 0.008:
                        if stuck_start is None:
                            stuck_start = prev['t']
                            stuck_origin = pp
                        span = t - stuck_start
                        disp = math.hypot(pos[0] - stuck_origin[0], pos[2] - stuck_origin[2])
                        if span >= 30 and disp <= 0.15:
                            _emit('stuck_clip', r, f'walk_in_place speed={speed:.3f}', span)
                    else:
                        stuck_start = None

                    if loop and prev.get('loop') and clip == prev.get('clip') and dur > 0.05 and abs(phase - prev.get('phase', 0.0)) < 0.001:
                        if frozen_start is None:
                            frozen_start = prev['t']
                        span = t - frozen_start
                        if span >= 20:
                            _emit('stuck_clip', r, f'phase_frozen@{phase:.3f}', span)
                    else:
                        frozen_start = None

                if face and s_face and face != s_face:
                    if face_start is None:
                        face_start = prev['t']
                    span = t - face_start
                    if span >= 20:
                        _emit('face_differs', r, f'drawn={face} server={s_face}', span)
                else:
                    face_start = None

                clip_remap = veh or op != 'NONE' or beh == 'slide_down' or (clip == 'house_carry' and s_clip in ('idle', 'waddle'))
                if not clip_remap and clip and s_clip and clip != s_clip:
                    if clip_start is None:
                        clip_start = prev['t']
                    span = t - clip_start
                    if span >= 20:
                        _emit('clip_differs', r, f'drawn={clip} server={s_clip}', span)
                else:
                    clip_start = None

            if prev is None or prev.get('t', 0) != t:
                prev = r
    return summaries, diffs


def parse_drawn_log(log_path):
    """Parse every [drawn] fault line from a client log file."""
    path = Path(log_path)
    hits = []
    for raw in path.read_text(encoding='utf-8', errors='replace').splitlines():
        m = DRAWN_LINE_RE.search(raw)
        if m:
            hits.append(m.groupdict())
    return hits


def format_drawn_summary(hits, log_path=None):
    """Sum [drawn] fault lines by kind, species, and clip, worst first."""
    header = f'Drawn faults: {len(hits)}'
    if log_path is not None:
        header += f' ({log_path})'
    if not hits:
        return header + '\n  none'
    by_kind = Counter(h['kind'] for h in hits)
    by_species = Counter(h['species'] for h in hits)
    by_clip = Counter(h['clip'] for h in hits)
    by_combo = Counter((h['kind'], h['species'], h['clip']) for h in hits)

    lines = [header, 'By kind:']
    for k, n in by_kind.most_common():
        lines.append(f'  {n:>5}  {k}')
    lines.append('By species:')
    for sp, n in by_species.most_common():
        lines.append(f'  {n:>5}  {sp}')
    lines.append('By clip:')
    for cl, n in by_clip.most_common():
        lines.append(f'  {n:>5}  {cl}')
    lines.append('Worst (kind / species / clip):')
    for (k, sp, cl), n in by_combo.most_common(15):
        lines.append(f'  {n:>5}  {k}  {sp}  {cl}')
    return '\n'.join(lines)


def inspect_mark(marks_dir, mark_id, include_hints=False):
    folder = _resolve_mark(marks_dir, mark_id)
    meta = json.loads((folder / 'mark.json').read_text(encoding='utf-8'))
    trace_path = folder / 'trace.jsonl'
    client_path = folder / 'client.jsonl'
    log_path = folder / 'log.txt'
    records, issues = timeline.read([trace_path]) if trace_path.is_file() else ([], [])
    client_head, client_pl, client_by_u, client_issues = read_client(client_path) if client_path.is_file() else ({}, [], {}, [])
    client_summaries, client_diffs = analyze_client(client_by_u, records) if client_by_u else ({}, [])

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
    if client_path.is_file():
        c_cost = client_head.get('cost') or {}
        fps_vals = [r.get('fps') for r in client_pl if isinstance(r.get('fps'), (int, float))]
        fps_s = f' fps={min(fps_vals)}..{max(fps_vals)}' if fps_vals else ''
        lines.append(
            f'ClientDrawn: actors={len(client_by_u)} rows={sum(len(v) for v in client_by_u.values()) + len(client_pl)}'
            f'{fps_s} avgUs={c_cost.get("avgUs", "-")} maxUs={c_cost.get("maxUs", "-")} faults={c_cost.get("faults", 0)}'
        )
        if client_issues:
            lines.append(f'ClientIssues: {len(client_issues)} ({client_issues[0]})')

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
        cs = client_summaries.get(s['uuid'])
        if cs:
            b_txt = f' bubble="{cs["bubbles"][0]}"' if cs['bubbles'] else ''
            lines.append(
                f'    [drawn] n={cs["samples"]} on={cs["on_pct"]}% clips={",".join(cs["clips"])} faces={",".join(cs["faces"])}{b_txt}'
            )
        for beat in s['beats']:
            lines.append(f'    {beat}')

    if client_path.is_file():
        lines.append('')
        lines.append(f'ClientDiffs ({len(client_diffs)}):')
        if client_diffs:
            for d in client_diffs:
                lines.append(
                    f'  [drawn] {d["kind"]} {d["species"]} #{d["entity_id"]} uuid={d["uuid"][:8]} '
                    f't={d["tick"]} clip={d["clip"]} {d["detail"]} for={d["for_ticks"]}ticks'
                )
        else:
            lines.append('  none')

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
    ap.add_argument('--drawn', nargs='?', const='', metavar='LOG',
                    help='Sum [drawn] fault lines from a client log (default: playground latest.log)')
    ap.add_argument('--include-hints', action='store_true', help='Include hint-tier behaviour_rules hits')
    args = ap.parse_args(argv)
    try:
        if args.drawn is not None:
            log_path = Path(args.drawn) if args.drawn else default_client_log()
            if not log_path.is_file():
                raise FileNotFoundError(f'Client log not found: {log_path}')
            print(format_drawn_summary(parse_drawn_log(log_path), log_path))
        elif args.done:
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
