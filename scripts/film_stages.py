#!/usr/bin/env python
"""Slice a demo recording into stacked stage clips, or plan actor-targeted stages from logs.

Usage:
    <py> scripts/film_stages.py <table.json> [--out-root PATH] [--dry-run] [--allow-mismatch]
    <py> scripts/film_stages.py plan --scene <id> --log <log_or_subtitles.json> [--out PATH]
                                     [--first-tick 80] [--last-tick N] [--lead-in 40] [--tail 40]

Table JSON fields:
    scene        Scene ID (required unless `topic` is set)
    topic        Preview folder name (default: `demo-<scene>`)
    title        Page heading
    intro        Optional one-line intro under the heading
    stages       List of stage dicts:
                   title        Stage heading (numbered automatically)
                   from_tick    Start scene tick (inclusive)
                   to_tick      End scene tick (inclusive)
                   what         One line describing what happens
                   question     One question for the user to judge
                   actor        Optional UUID or `@e[...]` selector of who acts
                   counterpart  Optional UUID or `@e[...]` selector of who they interact with
                   event        Optional event/expect label
                   note         Optional extra note (e.g. difference from sketch)
                   sketch       Optional relative video filename; two-column layout is
                                only used when at least one stage provides `sketch`

Reads `subtitles.json` and `demo-*.mp4` in `<out-root>/<topic>/`, writes
`stage-01.mp4`, `stage-02.mp4`, ... and updates `index.html` idempotently
between `<!--stages-->` and `<!--/stages-->` while preserving the full
recording videos, timeline `<details>`, and `digest.md` link.
"""
import argparse
import html
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys

sys.dont_write_bytecode = True
import preview

E = html.escape
STAGES_START = '<!--stages-->'
STAGES_END = '<!--/stages-->'
COMPARE_RE = re.compile(r'<!--(?:stages|compare)-->.*?<!--/(?:stages|compare)-->', re.S)
FULL_HEADER_RE = re.compile(r'(<figure><video[^>]*src="demo(?:-\d+)?\.mp4")', re.I)

PLAYER_SELECTOR = '@e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'
STAGE_LEAD_IN_TICKS = 40
STAGE_TAIL_TICKS = 40
STAGE_MERGE_GAP = 60
NOISE_SEMS = frozenset({
    'joy.skill_shine',
    'fear.no_cover_look',
    'fear.give_way_notice',
    'fear.human_watch',
    'joy.meal_joy',
})
AMBIENT_EVENTS = frozenset({'', 'idle', 'mood_bad', 'mood_good'})
HUMAN_SEMS = frozenset({'sad.beg_plea_keep', 'joy.human_greeting', 'fear.human_retreat'})
HUMAN_EVENTS = frozenset({
    'stray_ask_timid', 'stray_ask_hesitate', 'stray_ask_pester',
    'take_it_easy_angry', 'person_slip_cry', 'greet_shy', 'greet_afraid',
    'greet_angry', 'greet_after_startle',
})
TOPIC_LOG_RE = re.compile(
    r'\[([a-z0-9_-]+)\]\s+(\S+)\s+#(\d+)\s+uuid=([0-9a-fA-F-]{36})\s+t=(\d+)\s+dim=\S+\s+pos=-?\d+,\s*-?\d+,\s*-?\d+\s+(.*)$'
)
UUID_RE = re.compile(r'[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}')
COUNTERPART_KEYS = (
    'target', 'prey', 'child', 'victim', 'bumped', 'touched', 'source',
    'attacker', 'partner', 'parent', 'accuser', 'other', 'who', 'by', 'person',
)
COUNTERPART_RE = re.compile(
    r'\b(' + '|'.join(COUNTERPART_KEYS) + r')=([0-9a-fA-F-]{36}|@[a-z](?:\[[^\]]*\])?|MuseumOperator)\b'
)
CONTACT_MSG_RE = re.compile(
    r'\b(stray ask start|stray ask refused|stray avoid|stray shun|comfort take_it_easy|'
    r'human hesitate|human insult|hungry beg started|greet reflex|heard_shout come=true|'
    r'bumped|touched|give_way_collide|collide|sumo_start|guard strike|guard puff|'
    r'started mode=(?:GUARD|HUNT)|tempt_start|probe_attempt|prey bite|swat impact|'
    r'roof tactic chosen|start id=(?:set_out|board_parent)|care decision kind=FEED|'
    r'feed (?:started|handed)|picked up drop=|stored item=|convoy choice|'
    r'pee|leak_startle|soil)\b'
)
NOISE_MSG_RE = re.compile(r'\b(give_way_notice|no_cover_look|skill_shine|mood_bad|mood_good)\b')
TRACE_LINE_RE = re.compile(r'"t":\s*(\d+)')


def _is_uuid(val):
    return bool(val and UUID_RE.fullmatch(str(val).strip()))


def _extract_counterpart(msg, actor_uuid):
    """Extract an explicit interaction counterpart (UUID or player selector) from a log message."""
    for key, raw in COUNTERPART_RE.findall(msg):
        if raw.lower() == (actor_uuid or '').lower():
            continue
        if key == 'person' or raw == 'MuseumOperator':
            return PLAYER_SELECTOR
        if _is_uuid(raw) or raw.startswith('@'):
            return raw
    return None


def _event_label(cat, msg):
    m = CONTACT_MSG_RE.search(msg)
    if m:
        return m.group(1)
    return f'{cat}: {msg[:48].strip()}'


def _parse_expect_events(log_lines, expect, start_gt):
    """Match scene.smoke['expect'] regexes (incl. AnyOf tuples) and return stage candidate events."""
    if not expect:
        return []
    candidates = []
    for entry in expect:
        patterns = list(entry) if isinstance(entry, (tuple, list)) else [entry]
        compiled = [re.compile(p) for p in patterns if isinstance(p, str) and p]
        for line in log_lines:
            if '[trace] ' in line:
                continue
            em = TOPIC_LOG_RE.search(line)
            if not em:
                continue
            matched = next((rx.search(line) for rx in compiled if rx.search(line)), None)
            if not matched:
                continue
            cat, _species, _eid, uid, t_str, msg = em.groups()
            candidates.append({
                'cause_tick': int(t_str) - start_gt,
                'answer_end_tick': int(t_str) - start_gt + 40,
                'actor': uid,
                'counterpart': _extract_counterpart(msg, uid),
                'source': 'expect',
                'event': _event_label(cat, msg),
                'priority': 0,
            })
    return candidates


def _parse_log_topic_events(log_lines, start_gt):
    """Extract topic actions (contact, ask, comfort, chase, bite, feed, sail, etc.) excluding ambient noise."""
    out = []
    for line in log_lines:
        if '[trace] ' in line:
            continue
        em = TOPIC_LOG_RE.search(line)
        if not em:
            continue
        cat, _species, _eid, uid, t_str, msg = em.groups()
        if NOISE_MSG_RE.search(msg) and not CONTACT_MSG_RE.search(msg):
            continue
        if not CONTACT_MSG_RE.search(msg):
            continue
        tick = int(t_str) - start_gt
        cp = _extract_counterpart(msg, uid)
        if cp is None and any(tok in msg for tok in ('stray ask', 'comfort take_it_easy', 'human hesitate', 'human insult', 'hungry beg started', 'greet reflex')):
            cp = PLAYER_SELECTOR
        out.append({
            'cause_tick': tick,
            'answer_end_tick': tick + 40,
            'actor': uid,
            'counterpart': cp,
            'source': 'log',
            'event': _event_label(cat, msg),
            'priority': 1,
        })
    return out


def _parse_subtitle_events(subtitles):
    """Extract non-ambient performances and speeches from a subtitles.json dict."""
    out = []
    start_gt = int(subtitles.get('start_game_time') or 0)
    speeches = subtitles.get('speeches') or []
    for perf in subtitles.get('performances') or []:
        sem = perf.get('sem') or ''
        facts = perf.get('facts') or {}
        line_ev = facts.get('line') or ''
        if sem in NOISE_SEMS and line_ev in AMBIENT_EVENTS:
            continue
        if not sem and line_ev in AMBIENT_EVENTS:
            continue
        if sem == 'fear.no_cover_look' and line_ev in AMBIENT_EVENTS:
            continue
        uid = perf.get('actor')
        if not uid:
            continue
        tick = int(perf['scene_tick'])
        cp = PLAYER_SELECTOR if (sem in HUMAN_SEMS or line_ev in HUMAN_EVENTS) else None
        out.append({
            'cause_tick': tick,
            'answer_end_tick': tick + 50,
            'actor': uid,
            'counterpart': cp,
            'source': 'performance',
            'event': line_ev or sem,
            'priority': 2,
        })
    for sp in speeches:
        ev = sp.get('event') or ''
        if ev in AMBIENT_EVENTS:
            continue
        uid = sp.get('actor')
        if not uid:
            continue
        tick = int(sp['scene_tick'])
        end_tick = int(sp['end_tick']) - start_gt if sp.get('end_tick') is not None else tick + 60
        cp = PLAYER_SELECTOR if ev in HUMAN_EVENTS else None
        out.append({
            'cause_tick': tick,
            'answer_end_tick': max(tick + 30, end_tick),
            'actor': uid,
            'counterpart': cp,
            'source': 'speech',
            'event': ev,
            'priority': 3,
        })
    return out


def _infer_start_gt(log_lines, first_tick=80):
    """Best-effort scene tick-0 gameTime from the earliest [trace] or entity log line."""
    for line in log_lines:
        if '[trace] ' in line and (tm := TRACE_LINE_RE.search(line)):
            return int(tm.group(1)) - first_tick if first_tick and int(tm.group(1)) >= first_tick else int(tm.group(1))
        if em := TOPIC_LOG_RE.search(line):
            return int(em.group(5))
    return 0


def _merge_stage_events(events, speeches, start_gt, first_tick, last_tick, lead_in, tail):
    """Deduplicate/merge nearby events for the same actor and pad with cause lead-in and answer tail."""
    events = [e for e in events if e.get('actor') and e['cause_tick'] >= first_tick - lead_in]
    if last_tick is not None:
        events = [e for e in events if e['cause_tick'] <= last_tick]
    events.sort(key=lambda e: (e['cause_tick'], e['priority'], e['actor']))
    merged = []
    for ev in events:
        end_t = ev['answer_end_tick']
        for sp in speeches:
            if sp.get('actor') != ev['actor']:
                continue
            sp_start = int(sp['scene_tick'])
            sp_end = int(sp['end_tick']) - start_gt if sp.get('end_tick') is not None else sp_start + 60
            if ev['cause_tick'] - 5 <= sp_start <= ev['cause_tick'] + 80:
                end_t = max(end_t, sp_end)
        prev = next(
            (m for m in reversed(merged)
             if m['actor'] == ev['actor'] and ev['cause_tick'] - m['answer_end_tick'] <= STAGE_MERGE_GAP
             and (ev['event'] == m['event'] or ev['cause_tick'] - m['cause_tick'] <= STAGE_MERGE_GAP)),
            None,
        )
        if prev is not None:
            prev['answer_end_tick'] = max(prev['answer_end_tick'], end_t)
            if not prev['counterpart'] and ev['counterpart']:
                prev['counterpart'] = ev['counterpart']
            if ev['priority'] < prev['priority']:
                prev['source'] = ev['source']
                prev['event'] = ev['event']
                prev['priority'] = ev['priority']
            continue
        merged.append({**ev, 'answer_end_tick': end_t})
    stages = []
    for m in merged:
        lo = max(first_tick, m['cause_tick'] - lead_in)
        hi = m['answer_end_tick'] + tail
        if last_tick is not None:
            hi = min(last_tick, hi)
        stages.append({
            'title': m['event'],
            'from_tick': int(lo),
            'to_tick': int(max(lo, hi)),
            'cause_tick': int(m['cause_tick']),
            'answer_end_tick': int(m['answer_end_tick']),
            'actor': m['actor'],
            'counterpart': m['counterpart'],
            'source': m['source'],
            'event': m['event'],
            'what': m['event'],
            'question': '',
        })
    return stages


def plan_stages(scene_id, *, title=None, log_lines=None, subtitles=None, expect=None,
                start_gt=None, first_tick=80, last_tick=None, manual_stages=None,
                lead_in=STAGE_LEAD_IN_TICKS, tail=STAGE_TAIL_TICKS):
    """Build a stage table purely from who acted in expect / topic logs / performances (or manual_stages)."""
    if manual_stages:
        stages = []
        for st in manual_stages:
            stages.append({
                **st,
                'from_tick': int(st['from_tick']),
                'to_tick': int(st['to_tick']),
                'source': st.get('source') or 'manual',
            })
        return {'scene': scene_id, 'title': title or scene_id, 'stages': stages}

    lines = list(log_lines or ())
    if start_gt is None:
        if subtitles and subtitles.get('start_game_time') is not None:
            start_gt = int(subtitles['start_game_time'])
        else:
            start_gt = _infer_start_gt(lines, first_tick=first_tick)
    if subtitles and last_tick is None and subtitles.get('videos'):
        last_tick = int(subtitles['videos'][-1]['last_tick'])
    if subtitles and first_tick is None and subtitles.get('videos'):
        first_tick = int(subtitles['videos'][0]['first_tick'])
    actors_map = dict((subtitles or {}).get('actors') or {})
    for line in lines:
        if '[trace] ' in line:
            continue
        em = TOPIC_LOG_RE.search(line)
        if em and em.group(4) not in actors_map:
            actors_map[em.group(4)] = {'name': em.group(2), 'species': em.group(2)}
    speeches = (subtitles or {}).get('speeches') or []

    events = _parse_expect_events(lines, expect, start_gt)
    log_events = _parse_log_topic_events(lines, start_gt)
    sub_events = _parse_subtitle_events(subtitles) if subtitles else []
    stages = _merge_stage_events(events + log_events + sub_events, speeches, start_gt, int(first_tick), last_tick, lead_in, tail)
    for st in stages:
        actor_info = actors_map.get(st['actor']) or {}
        if actor_info.get('name'):
            st['actor_name'] = actor_info['name']
            st['title'] = f'{actor_info["name"]}：{st["event"]}'
            st['what'] = f'{actor_info["name"]} 触发 {st["event"]}'
        if st.get('counterpart') == PLAYER_SELECTOR:
            st['counterpart_name'] = '玩家'
        elif st.get('counterpart') in actors_map:
            st['counterpart_name'] = actors_map[st['counterpart']]['name']
    return {'scene': scene_id, 'title': title or (subtitles or {}).get('scene', {}).get('label') or scene_id, 'stages': stages}


def schedule_from_stages(stages, *, switch_lead=20):
    """Convert ordered stages into non-overlapping camera schedule entries for demo_record/MuseumCapture.

    Each entry is `{tick, selector, partner?, focus_actor}` where `selector` is the acting entity
    and `partner` (when present) keeps the counterpart in frame too.
    """
    ordered = sorted((st for st in stages if st.get('actor')), key=lambda s: int(s.get('cause_tick', s['from_tick'])))
    schedule = []
    prev_end = -1
    for i, st in enumerate(ordered):
        actor = st['actor']
        partner = st.get('counterpart') or None
        start = 0 if i == 0 else max(
            prev_end + 1 if prev_end < int(st['from_tick']) else int(st.get('cause_tick', st['from_tick'])) - switch_lead,
            schedule[-1]['tick'] + 1,
        )
        if i > 0 and start > int(st['from_tick']):
            start = max(schedule[-1]['tick'] + 1, int(st['from_tick']))
        entry = {'tick': int(max(0, start)), 'selector': actor, 'focus_actor': actor}
        if partner:
            entry['partner'] = partner
        schedule.append(entry)
        prev_end = int(st['to_tick'])
    return schedule


def _actor_matches_camera(stage_actor, camera_info):
    """Return True if topic.json's recorded camera plan covers `stage_actor`."""
    if not camera_info:
        return True
    if camera_info.get('mode') == 'first':
        return True
    sched = camera_info.get('schedule') or ()
    if sched:
        actors_seen = {str(item.get('selector') or item.get('focus_actor') or '') for item in sched if isinstance(item, dict)}
        actors_seen |= {str(item[1]) for item in sched if isinstance(item, (list, tuple)) and len(item) >= 2}
        return stage_actor in actors_seen or any(stage_actor in s for s in actors_seen)
    sel = str(camera_info.get('selector') or '')
    return not sel or stage_actor == sel or stage_actor in sel


def _check_camera_matches(stages, topic_dir, allow_mismatch=False):
    if allow_mismatch:
        return
    topic_path = topic_dir / 'topic.json'
    if not topic_path.is_file():
        return
    meta = json.loads(topic_path.read_text(encoding='utf-8'))
    camera = (meta.get('inputs') or {}).get('camera')
    if not camera:
        return
    mismatched = []
    for idx, st in enumerate(stages, 1):
        actor = st.get('actor')
        if not actor:
            continue
        if not _actor_matches_camera(str(actor), camera):
            mismatched.append((idx, actor, camera.get('selector') or camera.get('line')))
    if mismatched:
        detail = '; '.join(f'stage {i} wants {a}, camera filmed {c}' for i, a, c in mismatched)
        raise ValueError(f'Recording camera mismatch in {topic_dir.name}: {detail}')


def _segment_spans(subtitles):
    """Return ordered list of segment dicts with video filename, tick bounds, fps, and duration."""
    videos = subtitles.get('videos') or []
    spans = []
    frame_sub = subtitles.get('frame_subtitles') or []
    by_video = {}
    for row in frame_sub:
        v = row.get('video')
        if v:
            by_video.setdefault(v, []).append(row)
    for seg in videos:
        name = seg.get('file')
        if not name:
            continue
        rows = by_video.get(name) or []
        first_tick = seg.get('first_tick')
        last_tick = seg.get('last_tick')
        dur = float(seg.get('duration_seconds') or 0.0)
        frames = int(seg.get('frames') or len(rows) or 0)
        if first_tick is None and rows:
            first_tick = rows[0].get('tick')
        if last_tick is None and rows:
            last_tick = rows[-1].get('tick')
        if first_tick is None or last_tick is None:
            continue
        fps = (frames / dur) if (frames > 0 and dur > 0) else 20.0
        spans.append({
            'file': name,
            'first_tick': int(first_tick),
            'last_tick': int(last_tick),
            'duration': dur,
            'fps': fps,
            'rows': rows,
        })
    return spans


def _time_for_tick(seg, tick, *, is_end=False):
    """Map a scene tick to seconds inside a segment (handles cumulative frame_subtitles seconds)."""
    rows = seg.get('rows') or []
    if rows:
        base_s = float(rows[0]['seconds'])
        if is_end:
            chosen = None
            for row in rows:
                if int(row['tick']) <= tick:
                    chosen = row
                else:
                    break
            if chosen is not None:
                step_s = 1.0 / max(seg['fps'], 1.0)
                rel = float(chosen['seconds']) - base_s + step_s
                return min(seg['duration'], rel) if seg['duration'] > 0 else rel
            return 0.0
        for row in rows:
            if int(row['tick']) >= tick:
                return max(0.0, float(row['seconds']) - base_s)
        return max(0.0, float(rows[-1]['seconds']) - base_s)
    span_ticks = max(1, seg['last_tick'] - seg['first_tick'] + 1)
    step_s = seg['duration'] / span_ticks if seg['duration'] > 0 else 0.05
    if is_end:
        return min(seg['duration'], max(0.0, (tick - seg['first_tick'] + 1) * step_s))
    return max(0.0, (tick - seg['first_tick']) * step_s)


def resolve_stage_slices(spans, from_tick, to_tick):
    """Return [(video_file, start_s, end_s), ...] overlapping [from_tick, to_tick]."""
    if to_tick < from_tick:
        raise ValueError(f'Invalid tick range: {from_tick}..{to_tick}')
    slices = []
    for seg in spans:
        if seg['last_tick'] < from_tick or seg['first_tick'] > to_tick:
            continue
        lo = max(from_tick, seg['first_tick'])
        hi = min(to_tick, seg['last_tick'])
        start_s = _time_for_tick(seg, lo, is_end=False)
        end_s = _time_for_tick(seg, hi, is_end=True)
        if end_s <= start_s:
            continue
        slices.append((seg['file'], round(start_s, 3), round(end_s, 3)))
    if not slices:
        avail = [(s['file'], s['first_tick'], s['last_tick']) for s in spans]
        raise ValueError(f'No frames in tick range {from_tick}..{to_tick}; available segments: {avail}')
    return slices


def cut_stage_video(topic_dir, slices, out_path, ffmpeg_exe):
    """Trim and (if spanning segments) concatenate slices into one H.264 yuv420p MP4."""
    tmp_dir = topic_dir / f'.stage-tmp-{secrets.token_hex(4)}'
    tmp_dir.mkdir(parents=True, exist_ok=False)
    try:
        out_tmp = tmp_dir / 'stage.mp4'
        if len(slices) == 1:
            name, start_s, end_s = slices[0]
            dur = max(0.05, end_s - start_s)
            cmd = [
                ffmpeg_exe, '-hide_banner', '-loglevel', 'error', '-y',
                '-ss', f'{start_s:.3f}', '-t', f'{dur:.3f}',
                '-i', str(topic_dir / name),
                '-c:v', 'libx264', '-preset', 'medium', '-crf', '20',
                '-pix_fmt', 'yuv420p', '-movflags', '+faststart', '-an',
                str(out_tmp),
            ]
        else:
            inputs = []
            parts = []
            for idx, (name, start_s, end_s) in enumerate(slices):
                dur = max(0.05, end_s - start_s)
                inputs += ['-ss', f'{start_s:.3f}', '-t', f'{dur:.3f}', '-i', str(topic_dir / name)]
                parts.append(f'[{idx}:v]')
            filt = ''.join(parts) + f'concat=n={len(slices)}:v=1:a=0[v]'
            cmd = [
                ffmpeg_exe, '-hide_banner', '-loglevel', 'error', '-y',
                *inputs,
                '-filter_complex', filt, '-map', '[v]',
                '-c:v', 'libx264', '-preset', 'medium', '-crf', '20',
                '-pix_fmt', 'yuv420p', '-movflags', '+faststart', '-an',
                str(out_tmp),
            ]
        subprocess.run(cmd, check=True)
        os.replace(out_tmp, out_path)
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)


def render_stages_block(table, stage_files):
    """Build the HTML block inserted into index.html (no sketch column unless a stage has one)."""
    has_sketch = any((st.get('sketch') or '').strip() for st in table['stages'])
    style = (
        '<style>'
        'body{max-width:1180px;margin:24px auto;padding:0 16px}'
        '.stage{margin:28px 0 36px}'
        '.stage h2{margin:0 0 6px}'
        '.stage .what{margin:4px 0 10px;color:#eee}'
        '.stage figure{margin:0}'
        '.stage video{width:100%;max-width:1080px;border-radius:6px;background:#111}'
        '.stage .question{margin:8px 0 0;color:#d8e8ff}'
        '.stage .note{margin:4px 0 0;color:#bbb;font-size:.95rem}'
        '.stage .ticks{color:#9aa;font-size:.85rem;font-weight:normal;margin-left:8px}'
        '.pair{display:grid;grid-template-columns:1fr 1fr;gap:12px}'
        '.pair figure{margin:0}'
        '.pair .none{display:grid;place-items:center;background:#1a1a1a;min-height:160px;border-radius:6px}'
        '@media(max-width:800px){.pair{grid-template-columns:1fr}}'
        '</style>'
    )
    chunks = [STAGES_START, style]
    if table.get('intro'):
        chunks.append(f'<p>{E(table["intro"])}</p>')
    for idx, (st, fname) in enumerate(zip(table['stages'], stage_files), 1):
        ticks_label = f'tick {int(st["from_tick"])}–{int(st["to_tick"])}'
        head = f'<h2>{idx}. {E(st["title"])}<span class="ticks">{E(ticks_label)}</span></h2>'
        what = f'<p class="what">{E(st["what"])}</p>'
        if has_sketch:
            sketch = (st.get('sketch') or '').strip()
            left = (f'<figure><video autoplay loop muted controls playsinline src="{E(sketch, quote=True)}"></video>'
                    '<figcaption>示意</figcaption></figure>'
                    if sketch else '<figure class="none"><figcaption>示意里没有这一段</figcaption></figure>')
            right = (f'<figure><video autoplay loop muted controls playsinline src="{E(fname, quote=True)}"></video>'
                     '<figcaption>游戏里</figcaption></figure>')
            media = f'<div class="pair">{left}{right}</div>'
        else:
            media = f'<figure><video autoplay loop muted controls playsinline src="{E(fname, quote=True)}"></video></figure>'
        question = f'<p class="question"><b>看这里：</b>{E(st["question"])}</p>' if st.get('question') else ''
        note = f'<p class="note">{E(st["note"])}</p>' if st.get('note') else ''
        attrs = ''
        if st.get('actor'):
            attrs += f' data-actor="{E(str(st["actor"]), quote=True)}"'
        if st.get('counterpart'):
            attrs += f' data-counterpart="{E(str(st["counterpart"]), quote=True)}"'
        chunks.append(f'<section class="stage"{attrs}>{head}{what}{media}{question}{note}</section>')
    chunks.append('<h2>整段录像</h2>')
    chunks.append(STAGES_END)
    return '\n'.join(chunks)


def inject_stages_html(existing_html, title, block, full_videos=()):
    """Replace or insert the stages block inside a demo index.html without losing timeline/digest."""
    if not existing_html:
        vids = ''.join(
            f'<figure><video autoplay loop muted controls preload="metadata" poster="thumb.jpg" src="{E(v, quote=True)}"></video>'
            f'<figcaption>{E(v)}</figcaption></figure>\n'
            for v in full_videos
        )
        return (
            f'<!doctype html><html lang="zh-CN"><meta charset="utf-8">'
            f'<meta name="viewport" content="width=device-width,initial-scale=1">'
            f'<title>{E(title)}</title>'
            '<style>body{font:16px/1.6 sans-serif;margin:24px;background:#222;color:#eee}'
            'a{color:#8cf}img,video{max-width:100%}figure{margin:16px 0}'
            'pre{white-space:pre-wrap}small{color:#bbb}</style>'
            f'<body><a href="../index.html">预览总入口</a><h1>{E(title)}</h1>\n'
            f'{block}\n{vids}</body></html>\n'
        )
    text = existing_html
    if COMPARE_RE.search(text):
        stripped = COMPARE_RE.sub('', text, count=1)
        m_full = FULL_HEADER_RE.search(stripped)
        if m_full and COMPARE_RE.search(text).start() > m_full.start():
            text = FULL_HEADER_RE.sub(lambda m: block + '\n' + m.group(1), stripped, count=1)
        else:
            text = COMPARE_RE.sub(lambda _: block, text, count=1)
    elif FULL_HEADER_RE.search(text):
        text = FULL_HEADER_RE.sub(lambda m: block + '\n' + m.group(1), text, count=1)
    else:
        text = text.replace('</body>', block + '\n</body>', 1) if '</body>' in text else text + '\n' + block + '\n'
    text = re.sub(r'<h1>.*?</h1>', lambda _: f'<h1>{E(title)}</h1>', text, count=1, flags=re.S)
    text = re.sub(r'<title>.*?</title>', lambda _: f'<title>{E(title)}</title>', text, count=1, flags=re.S)
    return text


def build_stage_page(table, out_root, *, dry_run=False, allow_mismatch=False):
    """Validate table, cut stage MP4s, and update `<out_root>/<topic>/index.html`."""
    topic = table.get('topic') or (f'demo-{table["scene"]}' if table.get('scene') else '')
    if not topic:
        raise ValueError('Table requires `scene` or `topic`')
    preview.valid_topic(topic)
    stages = table.get('stages') or []
    if not stages:
        raise ValueError('Table requires at least one entry in `stages`')
    topic_dir = Path(out_root) / topic
    sub_path = topic_dir / 'subtitles.json'
    if not sub_path.is_file():
        raise FileNotFoundError(f'Missing subtitles.json: {sub_path}')
    _check_camera_matches(stages, topic_dir, allow_mismatch=allow_mismatch)
    subtitles = json.loads(sub_path.read_text(encoding='utf-8'))
    spans = _segment_spans(subtitles)
    if not spans:
        raise ValueError(f'No video segments found in {sub_path}')

    title = table.get('title') or (subtitles.get('scene') or {}).get('label') or topic
    ffmpeg_exe = None if dry_run else str(preview.ffmpeg_path())
    stage_files = []
    report = []
    for idx, st in enumerate(stages, 1):
        for key in ('title', 'from_tick', 'to_tick', 'what'):
            if key not in st:
                raise ValueError(f'Stage {idx} missing required field `{key}`')
        from_t, to_t = int(st['from_tick']), int(st['to_tick'])
        slices = resolve_stage_slices(spans, from_t, to_t)
        total_s = round(sum(end - start for _, start, end in slices), 2)
        fname = f'stage-{idx:02d}.mp4'
        stage_files.append(fname)
        report.append((idx, fname, from_t, to_t, total_s, slices))
        if not dry_run:
            cut_stage_video(topic_dir, slices, topic_dir / fname, ffmpeg_exe)
        if total_s < 0.5:
            print(f'WARN: {topic} {fname} is very short ({total_s:.2f}s for ticks {from_t}..{to_t})', file=sys.stderr)

    block = render_stages_block(table, stage_files)
    index_path = topic_dir / 'index.html'
    existing = index_path.read_text(encoding='utf-8') if index_path.is_file() else ''
    new_html = inject_stages_html(existing, title, block, full_videos=[s['file'] for s in spans])
    if not dry_run:
        tmp = index_path.with_name(f'index.html.{secrets.token_hex(3)}.tmp')
        tmp.write_text(new_html, encoding='utf-8', newline='\n')
        os.replace(tmp, index_path)
    return topic_dir, report


def _main_plan(argv):
    ap = argparse.ArgumentParser(prog='film_stages.py plan', description='Plan stages from server log or subtitles.json')
    ap.add_argument('--scene', required=True, help='Scene ID')
    ap.add_argument('--log', type=Path, required=True, help='Server log or subtitles.json')
    ap.add_argument('--out', type=Path, help='Output table JSON path (stdout if omitted)')
    ap.add_argument('--first-tick', type=int, default=80)
    ap.add_argument('--last-tick', type=int, default=None)
    ap.add_argument('--lead-in', type=int, default=STAGE_LEAD_IN_TICKS)
    ap.add_argument('--tail', type=int, default=STAGE_TAIL_TICKS)
    args = ap.parse_args(argv)

    log_lines = []
    subtitles = None
    if args.log.suffix.lower() == '.json':
        subtitles = json.loads(args.log.read_text(encoding='utf-8'))
    else:
        log_lines = args.log.read_text(encoding='utf-8', errors='replace').splitlines()
    expect = None
    try:
        import build_museum_full as bmf
        scene = next((s for s in bmf.museum_scenarios.S if s.id == args.scene), None)
        if scene and scene.smoke:
            expect = scene.smoke.get('expect')
    except Exception:
        pass
    table = plan_stages(
        args.scene, log_lines=log_lines, subtitles=subtitles, expect=expect,
        first_tick=args.first_tick, last_tick=args.last_tick,
        lead_in=args.lead_in, tail=args.tail,
    )
    text = json.dumps(table, ensure_ascii=False, indent=2) + '\n'
    if args.out:
        args.out.write_text(text, encoding='utf-8', newline='\n')
        print(f'WROTE {args.out} ({len(table["stages"])} stages)')
    else:
        print(text, end='')
    return 0


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    if argv and argv[0] == 'plan':
        return _main_plan(argv[1:])
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('table', type=Path, help='JSON table describing scene and stages')
    ap.add_argument('--out-root', type=Path, default=preview.OUT, help='Previews root (default: main .local/previews)')
    ap.add_argument('--dry-run', action='store_true', help='Validate tick ranges without invoking ffmpeg or writing files')
    ap.add_argument('--allow-mismatch', action='store_true', help='Allow slicing even when topic.json camera followed a different actor')
    args = ap.parse_args(argv)
    table = json.loads(args.table.read_text(encoding='utf-8'))
    topic_dir, report = build_stage_page(table, args.out_root, dry_run=args.dry_run, allow_mismatch=args.allow_mismatch)
    for idx, fname, from_t, to_t, total_s, slices in report:
        print(f'stage {idx}: {fname} ticks={from_t}..{to_t} dur={total_s:.2f}s slices={slices}')
    print(f'{"DRY-RUN" if args.dry_run else "WROTE"} {topic_dir / "index.html"} ({len(report)} stages)')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
