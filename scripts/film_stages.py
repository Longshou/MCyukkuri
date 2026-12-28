#!/usr/bin/env python
"""Shot-sheet validation, fixed-tripod planning, stage slicing, and post-film checks.

Usage:
    <py> scripts/film_stages.py <sheet.json> [--out-root PATH] [--dry-run] [--allow-mismatch]
    <py> scripts/film_stages.py check <sheet.json> <topic_dir>
    <py> scripts/film_stages.py plan --scene <id> --log <log_or_subtitles.json> [--out PATH]
                                     [--first-tick 80] [--last-tick N] [--lead-in 40] [--tail 40]

Shot sheet JSON (single format used by demo_record, colab_capture, and film_stages):
    scene        Scene ID (required)
    topic        Optional preview folder name (default: `demo-<scene>`)
    title        Optional page heading
    intro        Optional one-line intro under the heading
    view         Optional `tripod` (default) or `first` (first-person player eyes)
    question     Question to the user (required)
    stages       Non-empty list of stage dicts:
                   title        Stage heading (required, numbered automatically)
                   who          {name, uuid|world|offset, height?, radius?, counterpart?: {...}|null, resolve_re?} (required)
                   cause        Regex matching the log line that causes the stage (required)
                   act          Regex matching the log line that proves the act happened (required)
                   end          Regex matching the log line that ends the stage (required)
                   what         One line describing what happens (required)
                   must_see     Non-empty list of things that must be seen (string or {label, kind, ...})
                   camera_side  front | front_3q | side | side_above | above | first_person (required)
                   camera_note  Optional plain note on framing
                   question     Optional stage-specific question (overrides top-level question)
                   from_tick    Optional start scene tick (else derived from cause - lead_in)
                   to_tick      Optional end scene tick (else derived from end + tail)
                   actor_min_frac Optional minimum actor fraction of picture height (default 0.20)
                   scene        Optional scene ID for multi-scene cards (defaults to top-level scene)
                   note         Optional extra note
                   sketch       Optional relative video filename

Reads `subtitles.json` and `demo-*.mp4` in `<out-root>/<topic>/`, writes
`stage-01.mp4`, `stage-02.mp4`, ... and updates `index.html` idempotently
between `<!--stages-->` and `<!--/stages-->` while preserving the full
recording videos, timeline `<details>`, and `digest.md` link.
"""
import argparse
import html
import json
import math
import os
from pathlib import Path
import re
import secrets
import shutil
import statistics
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
PLAYER_UUID = '2d4c7192-2a6d-4da4-9f94-c82721b9de87'
DEFAULT_FOV_V_DEG = 70.0
DEFAULT_ASPECT = 16.0 / 9.0
DEFAULT_THING_HEIGHT = 0.85
DEFAULT_THING_RADIUS = 0.35
TRIPOD_TARGET_FILL = 0.667
TRIPOD_MIN_ACTOR_FRAC = 0.20
TRIPOD_MAX_ACTOR_ONLY_FRAC = 0.42
TRIPOD_EYE_FACTORS = (1.25, 1.50, 1.00)
TRIPOD_FALLBACK_EYE_FACTORS = (2.00, 2.50)
TRIPOD_SIDE_ABOVE_EYE_FACTORS = (1.80, 2.15, 2.50)
TRIPOD_SIDE_ABOVE_FALLBACK_EYE_FACTORS = (2.90, 3.30)
TRIPOD_ABOVE_EYE_FACTORS = (2.25, 2.65, 3.00)
TRIPOD_ABOVE_FALLBACK_EYE_FACTORS = (3.40, 3.80)
CAMERA_SIDES = frozenset({'front', 'front_3q', 'side', 'side_above', 'above', 'first_person'})
MIN_CAMERA_POS_MOVE = 0.01
MIN_CAMERA_ANG_MOVE = 0.1
TRIPOD_LOG_RE = re.compile(
    r'\[capture\] tripod scene=(\S+) stage=(\d+) tick=(-?\d+) chosen=(\d+) rank=(-?\d+) '
    r'solid=(\d+) foliage=(\d+) body=(\d+) pos=\(([^,]+),([^,]+),([^)]+)\) '
    r'aim=\(([^,]+),([^,]+),([^)]+)\) yaw=([^\s]+) pitch=([^\s]+)'
)
LOG_TIME_RE = re.compile(r'\bt=(\d+)\b')
LOG_UUID_RE = re.compile(r'\buuid=([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\b')
TRIPOD_MIN_SPLIT_TICKS = 35
TRIPOD_MAX_SPLIT_DEPTH = 3
TRIPOD_MAX_CANDIDATES = 36
TRIPOD_MIN_STAGE_TICKS = 20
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
SEED_LOG_RE = re.compile(r'\[seed\]\s+t=(\d+)\b')
END_TICK_RE = re.compile(r'\bMCYSMOKE_END_TICK\s+(\d+)\b')
UUID_RE = re.compile(r'[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}')
_BODY_GEOM_CACHE = None
_HAT_EXTRA_HEIGHT = {
    'marisa': 0.45,
    'remilia': 0.30,
    'flandre': 0.30,
    'patchouli': 0.30,
}
_STAGE_SCALE = {
    'adult': 1.0,
    'subadult': 0.85,
    'juvenile': 0.55,
    'baby': 0.20,
}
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


def _is_valid_vec3(val):
    return isinstance(val, (list, tuple)) and len(val) == 3 and all(isinstance(v, (int, float)) for v in val)


def _is_thing_ref(node):
    return isinstance(node, dict) and ('world' in node or 'offset' in node)


def stage_who_is_thing(stage):
    return _is_thing_ref(stage.get('who'))


def _resolve_thing_target(node, scene_anchor=None, field_base_y=None):
    """Resolve a thing `who`/`counterpart` dict to `(x, y, z, height, radius, name)` or None."""
    if not _is_thing_ref(node):
        return None
    h = float(node.get('height') if node.get('height') is not None else DEFAULT_THING_HEIGHT)
    r = float(node.get('radius') if node.get('radius') is not None else DEFAULT_THING_RADIUS)
    name = str(node.get('name') or 'thing').strip()
    if 'world' in node and _is_valid_vec3(node['world']):
        wp = node['world']
        return (float(wp[0]), float(wp[1]), float(wp[2]), h, r, name)
    if 'offset' in node and _is_valid_vec3(node['offset']) and scene_anchor is not None and field_base_y is not None:
        off = node['offset']
        return (float(scene_anchor[0]) + float(off[0]),
                float(field_base_y) + float(off[1]),
                float(scene_anchor[1]) + float(off[2]),
                h, r, name)
    return None


def _validate_who_node(node, label, errors):
    if not isinstance(node, dict):
        errors.append(f'{label}: required object {{name, uuid|world|offset}}')
        return
    if not str(node.get('name') or '').strip():
        errors.append(f'{label}.name: required non-empty string')
    has_uuid = node.get('uuid') is not None
    has_world = 'world' in node
    has_offset = 'offset' in node
    if has_uuid and (has_world or has_offset):
        errors.append(f'{label}: specify either uuid (body) or world/offset (thing), not both')
    elif has_world or has_offset:
        if has_world and not _is_valid_vec3(node['world']):
            errors.append(f'{label}.world: must be [x, y, z]')
        if has_offset and not _is_valid_vec3(node['offset']):
            errors.append(f'{label}.offset: must be [dx, dy, dz]')
        if 'height' in node and (not isinstance(node['height'], (int, float)) or node['height'] <= 0):
            errors.append(f'{label}.height: must be > 0')
        if 'radius' in node and (not isinstance(node['radius'], (int, float)) or node['radius'] <= 0):
            errors.append(f'{label}.radius: must be > 0')
    elif not _is_valid_who_ref(node.get('uuid')):
        errors.append(f'{label}.uuid: required UUID, "player", "tag:<tag>", "dynamic:<role>", or world/offset for a thing')
    if node.get('resolve_re') is not None:
        _compile_pattern(node['resolve_re'], f'{label}.resolve_re', errors)


def stage_actor_uuid(stage):
    """Return the acting entity's uuid/ref from a shot-sheet stage."""
    who = stage.get('who')
    if isinstance(who, dict) and who.get('uuid'):
        return str(who['uuid']).strip()
    return None


def stage_actor_name(stage):
    who = stage.get('who')
    if isinstance(who, dict) and who.get('name'):
        return str(who['name']).strip()
    return ''


def stage_counterpart_uuid(stage):
    who = stage.get('who')
    if isinstance(who, dict):
        cp = who.get('counterpart')
        if isinstance(cp, dict) and cp.get('uuid'):
            return str(cp['uuid']).strip()
    return None


def _is_valid_who_ref(val):
    if not isinstance(val, str) or not val.strip():
        return False
    s = val.strip()
    return _is_uuid(s) or s == 'player' or s == PLAYER_SELECTOR or s.startswith(('dynamic:', 'tag:'))


def _compile_pattern(pat, label, errors):
    if not isinstance(pat, str) or not pat.strip():
        errors.append(f'{label}: must be a non-empty regex string')
        return
    try:
        re.compile(pat)
    except re.error as exc:
        errors.append(f'{label}: invalid regex ({exc})')


def validate_shot_sheet(sheet, *, expected_scene=None):
    """Validate the single shot-sheet JSON schema; raises ValueError listing every missing/bad field."""
    errors = []
    if not isinstance(sheet, dict):
        raise ValueError('Shot sheet must be a JSON object')
    scene = str(sheet.get('scene') or '').strip()
    if not scene:
        errors.append('scene: required non-empty string')
    elif expected_scene and scene != expected_scene:
        # Multi-scene cards (e.g. demo-blows) are valid when at least one stage matches expected_scene.
        stage_scenes = {str(st.get('scene') or scene).strip() for st in (sheet.get('stages') or ()) if isinstance(st, dict)}
        if expected_scene not in stage_scenes:
            errors.append(f'scene: sheet targets {scene!r}, expected {expected_scene!r}')
    if not str(sheet.get('question') or '').strip():
        errors.append('question: required non-empty string for the user')
    view = sheet.get('view')
    if view is not None and view not in ('tripod', 'first'):
        errors.append(f'view: expected "tripod" or "first", got {view!r}')
    stages = sheet.get('stages')
    if not isinstance(stages, list) or not stages:
        errors.append('stages: required non-empty list')
    else:
        for idx, st in enumerate(stages, 1):
            p = f'stages[{idx}]'
            if not isinstance(st, dict):
                errors.append(f'{p}: must be an object')
                continue
            for key in ('title', 'what'):
                if not str(st.get(key) or '').strip():
                    errors.append(f'{p}.{key}: required non-empty string')
            who = st.get('who')
            if not isinstance(who, dict):
                errors.append(f'{p}.who: required object {{name, uuid|world|offset}}')
            else:
                _validate_who_node(who, f'{p}.who', errors)
                cp = who.get('counterpart')
                if cp is not None:
                    _validate_who_node(cp, f'{p}.who.counterpart', errors)
            for key in ('cause', 'act', 'end'):
                _compile_pattern(st.get(key), f'{p}.{key}', errors)
            must_see = st.get('must_see')
            if not isinstance(must_see, list) or not must_see:
                errors.append(f'{p}.must_see: required non-empty list of things that must be seen')
            else:
                for m_idx, item in enumerate(must_see, 1):
                    if isinstance(item, str):
                        if not item.strip():
                            errors.append(f'{p}.must_see[{m_idx}]: empty string')
                    elif isinstance(item, dict):
                        if not str(item.get('label') or '').strip():
                            errors.append(f'{p}.must_see[{m_idx}].label: required non-empty string')
                        if 'offset' in item and not _is_valid_vec3(item['offset']):
                            errors.append(f'{p}.must_see[{m_idx}].offset: must be [dx, dy, dz]')
                        if 'world' in item and not _is_valid_vec3(item['world']):
                            errors.append(f'{p}.must_see[{m_idx}].world: must be [x, y, z]')
                        if 'min_frac' in item and (not isinstance(item['min_frac'], (int, float)) or item['min_frac'] <= 0):
                            errors.append(f'{p}.must_see[{m_idx}].min_frac: must be > 0')
                        if 'height' in item and (not isinstance(item['height'], (int, float)) or item['height'] < 0):
                            errors.append(f'{p}.must_see[{m_idx}].height: must be >= 0')
                    else:
                        errors.append(f'{p}.must_see[{m_idx}]: must be a string or object')
            cam_side = st.get('camera_side')
            if cam_side not in CAMERA_SIDES:
                errors.append(f'{p}.camera_side: expected one of {sorted(CAMERA_SIDES)}, got {cam_side!r}')
            if 'from_tick' in st and st['from_tick'] is not None and not isinstance(st['from_tick'], int):
                errors.append(f'{p}.from_tick: must be an integer')
            if 'to_tick' in st and st['to_tick'] is not None and not isinstance(st['to_tick'], int):
                errors.append(f'{p}.to_tick: must be an integer')
            if (isinstance(st.get('from_tick'), int) and isinstance(st.get('to_tick'), int)
                    and st['to_tick'] < st['from_tick']):
                errors.append(f'{p}: to_tick ({st["to_tick"]}) < from_tick ({st["from_tick"]})')
            if 'actor_min_frac' in st and (not isinstance(st['actor_min_frac'], (int, float)) or st['actor_min_frac'] <= 0):
                errors.append(f'{p}.actor_min_frac: must be > 0')
    if errors:
        raise ValueError('Invalid shot sheet:\n  - ' + '\n  - '.join(errors))
    return sheet


def load_shot_sheet(path, *, expected_scene=None):
    data = json.loads(Path(path).read_text(encoding='utf-8'))
    return validate_shot_sheet(data, expected_scene=expected_scene)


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


def _infer_start_gt(log_lines, first_tick=80, total_ticks=None):
    """Determine scene tick-0 gameTime from smoke markers, seed line, or earliest [trace] tick (never shifting t=0 by -80)."""
    end_gt = None
    seed_gt = None
    first_trace_gt = None
    first_entity_gt = None
    for line in log_lines:
        if end_gt is None and (em := END_TICK_RE.search(line)):
            end_gt = int(em.group(1))
        if seed_gt is None and '[seed]' in line and (sm := SEED_LOG_RE.search(line)):
            seed_gt = int(sm.group(1))
        if first_trace_gt is None and '[trace] ' in line and (tm := TRACE_LINE_RE.search(line)):
            first_trace_gt = int(tm.group(1))
        if first_entity_gt is None and (xm := TOPIC_LOG_RE.search(line)):
            first_entity_gt = int(xm.group(5))
    if end_gt is not None and total_ticks is not None:
        return end_gt - int(total_ticks)
    if seed_gt is not None:
        return seed_gt
    if first_trace_gt is not None:
        return first_trace_gt
    if first_entity_gt is not None:
        return first_entity_gt
    return 0


def _body_geometry():
    global _BODY_GEOM_CACHE
    if _BODY_GEOM_CACHE is not None:
        return _BODY_GEOM_CACHE
    path = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/body_geometry.json'
    if path.is_file():
        _BODY_GEOM_CACHE = json.loads(path.read_text(encoding='utf-8')).get('variants') or {}
    else:
        _BODY_GEOM_CACHE = {}
    return _BODY_GEOM_CACHE


def actor_dimensions(uid, profiles=None, actors=None, player_uuids=None):
    """Return (height_feet_to_hat_tip, horizontal_radius) in blocks using body_geometry.json and life stage."""
    if uid in (player_uuids or ()) or uid == PLAYER_UUID or uid == PLAYER_SELECTOR:
        return 1.80, 0.35
    prof = (profiles or {}).get(uid) or {}
    act = (actors or {}).get(uid) or {}
    species = str(prof.get('species') or act.get('species') or 'reimu')
    if species in ('player', 'human', 'npc'):
        return 1.80, 0.35
    form = str(prof.get('form') or species)
    stage = str(prof.get('stage') or 'adult')
    geom = _body_geometry()
    entry = geom.get(form) or geom.get(species)
    if entry:
        body_h = float(entry.get('height', 9.6)) / 16.0
        bounds = entry.get('bounds') or [[-6.4, 6.4], [0, 9.6], [-4.83, 5.9]]
        body_r = max(abs(float(bounds[0][0])), abs(float(bounds[0][1])), abs(float(bounds[2][0])), abs(float(bounds[2][1]))) / 16.0
        form_scale = float(entry.get('form_scale', 1.0))
    else:
        body_h, body_r, form_scale = 0.60, 0.42, 1.0
    base_species = species.split('_', 1)[0]
    hat_extra = _HAT_EXTRA_HEIGHT.get(base_species, 0.25)
    stage_scale = _STAGE_SCALE.get(stage, 1.0)
    h = max(0.25, (body_h + hat_extra) * form_scale * stage_scale)
    r = max(0.18, body_r * form_scale * stage_scale)
    return round(h, 4), round(r, 4)


def parse_scout_tracks(log_lines, start_gt=None, total_ticks=None):
    """Parse pose rows (including players `k=pl`), profiles, and actor labels from a scout server log."""
    lines = list(log_lines or ())
    if start_gt is None:
        start_gt = _infer_start_gt(lines, total_ticks=total_ticks)
    poses = {}
    profiles = {}
    actors = {}
    player_uuids = set()
    speeches = []
    for line in lines:
        if '[trace] ' in line:
            try:
                row = json.loads(line.split('[trace] ', 1)[1])
            except ValueError:
                continue
            t = row.get('t')
            uid = row.get('u')
            if not isinstance(t, int) or not uid:
                continue
            st_tick = t - start_gt
            kind = row.get('k')
            if kind == 'life' and row.get('species'):
                actors.setdefault(uid, {'name': row['species'], 'species': row['species']})
            elif kind == 'pr':
                profiles[uid] = {
                    'species': row.get('species') or 'yukkuri',
                    'form': row.get('form') or row.get('species') or 'yukkuri',
                    'stage': row.get('stage') or 'adult',
                    'traits': row.get('traits') or {},
                }
                actors[uid] = {'name': row.get('species') or 'yukkuri', 'species': row.get('species') or 'yukkuri'}
            elif kind == 'st':
                st = row.get('st') or {}
                if 'p' in st and 'by' in st:
                    p = st['p']
                    poses.setdefault(uid, []).append([st_tick, float(p[0]), float(p[1]), float(p[2]), float(st['by'])])
            elif kind == 'pl':
                if 'p' in row and not row.get('spec'):
                    p = row['p']
                    player_uuids.add(uid)
                    actors.setdefault(uid, {'name': row.get('name') or '玩家', 'species': 'player'})
                    profiles.setdefault(uid, {'species': 'player', 'form': 'player', 'stage': 'player'})
                    poses.setdefault(uid, []).append([st_tick, float(p[0]), float(p[1]), float(p[2]), None])
            continue
        em = TOPIC_LOG_RE.search(line)
        if em:
            cat, species, _eid, uid, t_str, msg = em.groups()
            actors.setdefault(uid, {'name': species, 'species': species})
            if cat == 'speech':
                sm = re.search(r'\bline event=(\S+)(?:\s+line=\S+)?\s+key=\S+\s+until=(\d+)', msg)
                if sm:
                    t = int(t_str)
                    speeches.append({
                        'actor': uid,
                        'event': sm.group(1),
                        'scene_tick': t - start_gt,
                        'end_tick': int(sm.group(2)),
                    })
    for rows in poses.values():
        rows.sort(key=lambda r: r[0])
    return {
        'start_gt': start_gt,
        'pose': poses,
        'profiles': profiles,
        'actors': actors,
        'player_uuids': player_uuids,
        'speeches': speeches,
    }


def _resolve_actor_uuid(ref, player_uuids=None):
    if not ref:
        return None
    s = str(ref).strip()
    if s == PLAYER_SELECTOR or 'type=minecraft:player' in s or s == 'MuseumOperator':
        if PLAYER_UUID in (player_uuids or ()):
            return PLAYER_UUID
        return next(iter(player_uuids), PLAYER_UUID) if player_uuids else PLAYER_UUID
    if _is_uuid(s):
        return s.lower()
    return None


def _sample_track(rows, t0, t1, step=2):
    """Sample/interpolate `[tick, x, y, z, yaw_or_None]` across `[t0, t1]` inclusive."""
    if not rows:
        return []
    ordered = sorted(rows, key=lambda r: r[0])
    in_span = [r for r in ordered if t0 <= r[0] <= t1]
    if in_span and len(in_span) >= max(2, (t1 - t0) // 4):
        return in_span[::step] if len(in_span) > 40 else in_span
    samples = []
    stride = max(1, (t1 - t0) // 20) if t1 > t0 else 1
    ticks = list(range(t0, t1 + 1, stride))
    if not ticks or ticks[-1] != t1:
        ticks.append(t1)
    idx = 0
    n = len(ordered)
    for t in ticks:
        while idx + 1 < n and ordered[idx + 1][0] <= t:
            idx += 1
        a = ordered[idx]
        if idx + 1 < n and a[0] < t < ordered[idx + 1][0]:
            b = ordered[idx + 1]
            alpha = (t - a[0]) / max(1, b[0] - a[0])
            yaw = a[4] if alpha < 0.5 else b[4]
            samples.append([t, a[1] + (b[1] - a[1]) * alpha, a[2] + (b[2] - a[2]) * alpha, a[3] + (b[3] - a[3]) * alpha, yaw])
        else:
            samples.append([t, a[1], a[2], a[3], a[4]])
    return samples


def _forward_xz(yaw_deg):
    rad = math.radians(float(yaw_deg))
    return -math.sin(rad), math.cos(rad)


def _v_sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def _v_cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def _v_dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def _v_norm(v):
    ln = math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
    if ln < 1e-9:
        return (0.0, 0.0, 1.0)
    return (v[0] / ln, v[1] / ln, v[2] / ln)


def tripod_yaw_pitch(pos, aim):
    dx, dy, dz = aim[0] - pos[0], aim[1] - pos[1], aim[2] - pos[2]
    yaw = math.degrees(math.atan2(-dx, dz))
    pitch = -math.degrees(math.atan2(dy, math.hypot(dx, dz)))
    return yaw, pitch


def _camera_basis_from_yaw_pitch(yaw_deg, pitch_deg):
    """Exact Minecraft camera basis (fwd, right, up) from yaw/pitch degrees."""
    yr = math.radians(float(yaw_deg))
    pr = math.radians(float(pitch_deg))
    cp = math.cos(pr)
    fwd = (-math.sin(yr) * cp, -math.sin(pr), math.cos(yr) * cp)
    raw_right = _v_cross(fwd, (0.0, 1.0, 0.0))
    if math.sqrt(_v_dot(raw_right, raw_right)) < 1e-6:
        right = (-math.cos(yr), 0.0, -math.sin(yr))
    else:
        right = _v_norm(raw_right)
    up = _v_cross(right, fwd)
    return fwd, right, up


def _project_point_basis(cam_pos, fwd, right, up, pt, fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT):
    """Project a 3D world point onto NDC `(u, v, zc)` where visible screen is `[-1, 1] x [-1, 1]`, `zc > 0.05`."""
    d = _v_sub(pt, cam_pos)
    zc = _v_dot(d, fwd)
    if zc <= 0.05:
        return 0.0, 0.0, zc
    tan_v = math.tan(math.radians(fov_v_deg) * 0.5)
    tan_h = tan_v * aspect
    u = _v_dot(d, right) / (zc * tan_h)
    v = _v_dot(d, up) / (zc * tan_v)
    return u, v, zc


def _ray_intersects_aabb(origin, target, box_min, box_max, t_lo=0.02, t_hi=0.98):
    """Slab-method 3D segment vs AABB intersection test."""
    tmin, tmax = t_lo, t_hi
    for i in range(3):
        d = target[i] - origin[i]
        if abs(d) < 1e-9:
            if origin[i] < box_min[i] or origin[i] > box_max[i]:
                return False
        else:
            inv = 1.0 / d
            t1 = (box_min[i] - origin[i]) * inv
            t2 = (box_max[i] - origin[i]) * inv
            if t1 > t2:
                t1, t2 = t2, t1
            tmin = max(tmin, t1)
            tmax = min(tmax, t2)
            if tmin > tmax:
                return False
    return True


def _height_frac_basis(cam_pos, fwd, up, base_pos, height, fov_v_deg=DEFAULT_FOV_V_DEG):
    """Fraction of vertical frame height covered by a vertical segment from `base_pos` to `base_pos + height`."""
    tan_v = math.tan(math.radians(fov_v_deg) * 0.5)
    d0 = _v_sub((base_pos[0], base_pos[1], base_pos[2]), cam_pos)
    d1 = _v_sub((base_pos[0], base_pos[1] + height, base_pos[2]), cam_pos)
    z0, z1 = _v_dot(d0, fwd), _v_dot(d1, fwd)
    if z0 <= 0.05 or z1 <= 0.05:
        return 0.0
    v0 = _v_dot(d0, up) / (z0 * tan_v)
    v1 = _v_dot(d1, up) / (z1 * tan_v)
    return abs(v1 - v0) * 0.5


def _stage_bbox(samples_a, h_a, r_a, samples_b=(), h_b=0.0, r_b=0.0, extra_points=()):
    xs, ys, zs = [], [], []
    for s in samples_a:
        xs += [s[1] - r_a, s[1] + r_a]
        ys += [s[2], s[2] + h_a]
        zs += [s[3] - r_a, s[3] + r_a]
    for s in samples_b:
        xs += [s[1] - r_b, s[1] + r_b]
        ys += [s[2], s[2] + h_b]
        zs += [s[3] - r_b, s[3] + r_b]
    for pt in extra_points:
        px, py, pz = pt[0], pt[1], pt[2]
        ph = pt[3] if len(pt) > 3 else 0.0
        pr = 0.35
        xs += [px - pr, px + pr]
        ys += [py, py + ph]
        zs += [pz - pr, pz + pr]
    return (min(xs), min(ys), min(zs), max(xs), max(ys), max(zs))


def _bbox_corners(bbox):
    x0, y0, z0, x1, y1, z1 = bbox
    return (
        (x0, y0, z0), (x1, y0, z0), (x0, y1, z0), (x1, y1, z0),
        (x0, y0, z1), (x1, y0, z1), (x0, y1, z1), (x1, y1, z1),
    )


def project_bbox_fill(cam_pos, aim, bbox, fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT):
    """Project an axis-aligned 3D box onto the camera frame; returns (span_x, span_y, fill, behind)."""
    fwd = _v_norm(_v_sub(aim, cam_pos))
    right = _v_norm(_v_cross(fwd, (0.0, 1.0, 0.0)))
    up = _v_cross(right, fwd)
    tan_v = math.tan(math.radians(fov_v_deg) * 0.5)
    tan_h = tan_v * aspect
    us, vs = [], []
    for c in _bbox_corners(bbox):
        d = _v_sub(c, cam_pos)
        zc = _v_dot(d, fwd)
        if zc <= 0.05:
            return 9.9, 9.9, 9.9, True
        us.append(_v_dot(d, right) / (zc * tan_h))
        vs.append(_v_dot(d, up) / (zc * tan_v))
    span_x = (max(us) - min(us)) * 0.5
    span_y = (max(vs) - min(vs)) * 0.5
    return span_x, span_y, max(span_x, span_y), False


def project_actor_height_frac(cam_pos, aim, pos, h_a, fov_v_deg=DEFAULT_FOV_V_DEG):
    """Return fraction of vertical frame height covered by a vertical segment from feet to hat tip."""
    fwd = _v_norm(_v_sub(aim, cam_pos))
    right = _v_norm(_v_cross(fwd, (0.0, 1.0, 0.0)))
    up = _v_cross(right, fwd)
    tan_v = math.tan(math.radians(fov_v_deg) * 0.5)
    d0 = _v_sub((pos[0], pos[1], pos[2]), cam_pos)
    d1 = _v_sub((pos[0], pos[1] + h_a, pos[2]), cam_pos)
    z0, z1 = _v_dot(d0, fwd), _v_dot(d1, fwd)
    if z0 <= 0.05 or z1 <= 0.05:
        return 0.0
    v0 = _v_dot(d0, up) / (z0 * tan_v)
    v1 = _v_dot(d1, up) / (z1 * tan_v)
    return abs(v1 - v0) * 0.5


def _solve_tripod_pose(bbox, actor_samples, h_a, azimuth_rad, eye_factor, *,
                       fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT,
                       target_fill=TRIPOD_TARGET_FILL, actor_only=False):
    x0, y0, z0, x1, y1, z1 = bbox
    cx, cz = (x0 + x1) * 0.5, (z0 + z1) * 0.5
    bbox_h = max(0.2, y1 - y0)
    # Shift aim slightly below bbox center so subjects sit cleanly above the bottom subtitle strip (~15%).
    aim_y = y0 + bbox_h * (0.44 if not actor_only else 0.48)
    aim = (cx, aim_y, cz)
    ground_y = statistics.median(s[2] for s in actor_samples)
    eye_y = ground_y + eye_factor * h_a
    ox, oz = math.cos(azimuth_rad), math.sin(azimuth_rad)
    half_ext = max(0.35, 0.5 * math.hypot(x1 - x0, z1 - z0))
    min_d = max(0.85, 1.15 * h_a, half_ext + 0.35)
    max_d = 28.0
    if actor_only:
        tan_v = math.tan(math.radians(fov_v_deg) * 0.5)
        goal_d = max(min_d, h_a / (TRIPOD_MAX_ACTOR_ONLY_FRAC * 2.0 * tan_v))
        pos = (cx + ox * goal_d, eye_y, cz + oz * goal_d)
        _, _, fill, behind = project_bbox_fill(pos, aim, bbox, fov_v_deg, aspect)
        if not behind and fill <= target_fill + 0.03:
            fracs = [project_actor_height_frac(pos, aim, (s[1], s[2], s[3]), h_a, fov_v_deg) for s in actor_samples]
            return pos, aim, fill, (min(fracs) if fracs else 0.0), (statistics.median(fracs) if fracs else 0.0)
        # Actor walked far enough that a close-up clips the movement: pull back to fit bbox at target_fill.
    lo, hi = min_d, max_d
    for _ in range(22):
        mid = (lo + hi) * 0.5
        cand = (cx + ox * mid, eye_y, cz + oz * mid)
        _, _, fill, behind = project_bbox_fill(cand, aim, bbox, fov_v_deg, aspect)
        if behind or fill > target_fill:
            lo = mid
        else:
            hi = mid
    pos = (cx + ox * hi, eye_y, cz + oz * hi)
    _, _, fill, _ = project_bbox_fill(pos, aim, bbox, fov_v_deg, aspect)
    fracs = [project_actor_height_frac(pos, aim, (s[1], s[2], s[3]), h_a, fov_v_deg) for s in actor_samples]
    return pos, aim, fill, (min(fracs) if fracs else 0.0), (statistics.median(fracs) if fracs else 0.0)


def _segment_blocked_2d(cam_pos, target_pos, other_pos, clearance):
    vx, vz = target_pos[0] - cam_pos[0], target_pos[2] - cam_pos[2]
    ln_sq = vx * vx + vz * vz
    if ln_sq < 1e-6:
        return False
    t = ((other_pos[0] - cam_pos[0]) * vx + (other_pos[2] - cam_pos[2]) * vz) / ln_sq
    if t <= 0.02 or t >= 0.96:
        return False
    qx, qz = cam_pos[0] + vx * t, cam_pos[2] + vz * t
    return math.hypot(other_pos[0] - qx, other_pos[2] - qz) < clearance


def _third_body_hits(cam_pos, actor_samples, cp_samples, t0, t1, actor_uid, cp_uid, poses, profiles, actors, player_uuids):
    hits = 0
    a_by_t = {s[0]: s for s in actor_samples}
    b_by_t = {s[0]: s for s in cp_samples}
    for uid, rows in (poses or {}).items():
        if uid in (actor_uid, cp_uid) or uid in (player_uuids or ()) or uid == PLAYER_UUID:
            continue
        _, r_other = actor_dimensions(uid, profiles, actors, player_uuids)
        clearance = r_other + 0.35
        other_samples = _sample_track(rows, t0, t1, step=4)
        for o in other_samples:
            a = a_by_t.get(o[0]) or min(actor_samples, key=lambda s: abs(s[0] - o[0]))
            if _segment_blocked_2d(cam_pos, (a[1], a[2], a[3]), (o[1], o[2], o[3]), clearance):
                hits += 1
                continue
            if cp_samples:
                b = b_by_t.get(o[0]) or min(cp_samples, key=lambda s: abs(s[0] - o[0]))
                if _segment_blocked_2d(cam_pos, (b[1], b[2], b[3]), (o[1], o[2], o[3]), clearance):
                    hits += 1
    return hits


def _eye_factors_for_side(camera_side):
    if camera_side == 'above':
        return TRIPOD_ABOVE_EYE_FACTORS, TRIPOD_ABOVE_FALLBACK_EYE_FACTORS
    if camera_side == 'side_above':
        return TRIPOD_SIDE_ABOVE_EYE_FACTORS, TRIPOD_SIDE_ABOVE_FALLBACK_EYE_FACTORS
    return TRIPOD_EYE_FACTORS, TRIPOD_FALLBACK_EYE_FACTORS


def _best_azimuth_candidates(bbox, actor_samples, h_a, cp_samples, cp_is_player, t0, t1, cause_tick, answer_end_tick,
                             actor_uid, cp_uid, poses, profiles, actors, player_uuids, *,
                             fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT, actor_only=False,
                             camera_side='front'):
    eye_factors, fallback_eye_factors = _eye_factors_for_side(camera_side)
    has_actor_yaw = any(s[4] is not None for s in actor_samples)
    # Precompute pair axis when camera_side prefers a side-on view of actor and counterpart.
    axis_perp = None
    if camera_side in ('side', 'side_above') and cp_samples:
        ax = statistics.median(s[1] for s in actor_samples)
        az_a = statistics.median(s[3] for s in actor_samples)
        bx = statistics.median(s[1] for s in cp_samples)
        bz = statistics.median(s[3] for s in cp_samples)
        ln = math.hypot(bx - ax, bz - az_a)
        if ln > 0.25:
            axis_perp = (-(bz - az_a) / ln, (bx - ax) / ln)
    scored = []
    for deg in range(0, 360, 15):
        az = math.radians(deg)
        ox, oz = math.cos(az), math.sin(az)
        w_sum = 0.0
        dot_a = 0.0
        for s in actor_samples:
            if s[4] is None:
                continue
            fx, fz = _forward_xz(s[4])
            w = 2.0 if cause_tick <= s[0] <= answer_end_tick else 1.0
            dot_a += w * (ox * fx + oz * fz)
            w_sum += w
        face_a = dot_a / w_sum if w_sum > 0 else 0.0
        face_b = 0.0
        if cp_samples and not cp_is_player and not actor_only:
            wb_sum = 0.0
            dot_b = 0.0
            for s in cp_samples:
                if s[4] is None:
                    continue
                fx, fz = _forward_xz(s[4])
                w = 2.0 if cause_tick <= s[0] <= answer_end_tick else 1.0
                dot_b += w * (ox * fx + oz * fz)
                wb_sum += w
            face_b = dot_b / wb_sum if wb_sum > 0 else 0.0
        if camera_side in ('side', 'side_above'):
            if axis_perp is not None:
                side_align = abs(ox * axis_perp[0] + oz * axis_perp[1])
                angle_score = side_align + 0.25 * (face_a + face_b)
            else:
                angle_score = (1.0 - abs(face_a)) + 0.15 * face_a
        elif camera_side == 'front_3q':
            angle_score = (1.0 - abs(face_a - 0.82)) + 0.30 * face_b
        else:
            angle_score = face_a + 0.35 * face_b
        pos, aim, fill, min_frac, med_frac = _solve_tripod_pose(
            bbox, actor_samples, h_a, az, eye_factors[0],
            fov_v_deg=fov_v_deg, aspect=aspect, actor_only=actor_only,
        )
        hits = _third_body_hits(pos, actor_samples, () if actor_only else cp_samples, t0, t1,
                                actor_uid, cp_uid, poses, profiles, actors, player_uuids)
        bucket = 0 if hits == 0 else (1 if hits <= 3 else 2)
        face_ok = (not has_actor_yaw) or (face_a > (-0.2 if camera_side in ('side', 'side_above') else 0.15))
        too_small = (
            0 if (med_frac >= TRIPOD_MIN_ACTOR_FRAC and face_ok)
            else 1 if face_ok
            else 2 if (med_frac >= TRIPOD_MIN_ACTOR_FRAC)
            else 3
        )
        scored.append((bucket, hits if hits > 0 else 0, too_small, -angle_score, az, face_a, pos, aim, fill, min_frac, med_frac))
    scored.sort(key=lambda item: (item[0], item[1], item[2], item[3]))
    candidates = []
    top_az = scored[:10]
    for ef in eye_factors:
        for _, hits, _, _, az, face_score, _, _, _, _, _ in top_az:
            pos, aim, fill, min_frac, med_frac = _solve_tripod_pose(
                bbox, actor_samples, h_a, az, ef,
                fov_v_deg=fov_v_deg, aspect=aspect, actor_only=actor_only,
            )
            yaw, pitch = tripod_yaw_pitch(pos, aim)
            candidates.append({
                'pos': [round(c, 3) for c in pos],
                'aim': [round(c, 3) for c in aim],
                'yaw': round(yaw, 2),
                'pitch': round(pitch, 2),
                'eye_factor': ef,
                'face_dot': round(face_score, 3),
                'bbox_fill': round(fill, 3),
                'actor_min_frac': round(min_frac, 3),
                'actor_med_frac': round(med_frac, 3),
                'third_body_hits': hits,
            })
            if len(candidates) >= TRIPOD_MAX_CANDIDATES - 6:
                break
        if len(candidates) >= TRIPOD_MAX_CANDIDATES - 6:
            break
    for ef in fallback_eye_factors:
        for _, _, _, _, az, face_score, _, _, _, _, _ in scored[:3]:
            pos, aim, fill, min_frac, med_frac = _solve_tripod_pose(
                bbox, actor_samples, h_a, az, ef,
                fov_v_deg=fov_v_deg, aspect=aspect, actor_only=actor_only,
            )
            yaw, pitch = tripod_yaw_pitch(pos, aim)
            candidates.append({
                'pos': [round(c, 3) for c in pos],
                'aim': [round(c, 3) for c in aim],
                'yaw': round(yaw, 2),
                'pitch': round(pitch, 2),
                'eye_factor': ef,
                'face_dot': round(face_score, 3),
                'bbox_fill': round(fill, 3),
                'actor_min_frac': round(min_frac, 3),
                'actor_med_frac': round(med_frac, 3),
                'fallback': True,
            })
    return candidates, scored[0][9], scored[0][10]


def _pick_split_tick(actor_samples, cp_samples, h_a, r_a, h_b, r_b, t0, t1):
    best_mid = (t0 + t1) // 2
    best_diag = float('inf')
    lo_t, hi_t = t0 + TRIPOD_MIN_SPLIT_TICKS, t1 - TRIPOD_MIN_SPLIT_TICKS
    if hi_t < lo_t:
        return best_mid
    step = max(1, (hi_t - lo_t) // 16)
    for mid in range(lo_t, hi_t + 1, step):
        la = [s for s in actor_samples if s[0] <= mid]
        ra = [s for s in actor_samples if s[0] > mid]
        if not la or not ra:
            continue
        lb = [s for s in cp_samples if s[0] <= mid]
        rb = [s for s in cp_samples if s[0] > mid]
        bl = _stage_bbox(la, h_a, r_a, lb, h_b, r_b)
        br = _stage_bbox(ra, h_a, r_a, rb, h_b, r_b)
        dl = math.sqrt((bl[3] - bl[0]) ** 2 + (bl[4] - bl[1]) ** 2 + (bl[5] - bl[2]) ** 2)
        dr = math.sqrt((br[3] - br[0]) ** 2 + (br[4] - br[1]) ** 2 + (br[5] - br[2]) ** 2)
        score = max(dl, dr)
        if score < best_diag:
            best_diag = score
            best_mid = mid
    return best_mid


def _must_see_world_points(stage, scene_anchor=None, field_base_y=None):
    """Extract explicit 3D points `[x, y, z, height]` from a stage's `must_see` items."""
    pts = []
    for item in stage.get('must_see') or ():
        if not isinstance(item, dict):
            continue
        h = float(item.get('height') or 0.0)
        if 'world' in item:
            wp = item['world']
            pts.append((float(wp[0]), float(wp[1]), float(wp[2]), h, item.get('label') or 'thing', item.get('min_frac')))
        elif 'offset' in item and scene_anchor is not None and field_base_y is not None:
            off = item['offset']
            pts.append((float(scene_anchor[0]) + float(off[0]),
                        float(field_base_y) + float(off[1]),
                        float(scene_anchor[1]) + float(off[2]),
                        h, item.get('label') or 'thing', item.get('min_frac')))
    return pts


def _stage_check_points(actor_samples, h_a, cp_samples, h_b, actor_only, extra_points=()):
    pts = []
    idxs = sorted({0, len(actor_samples) // 2, len(actor_samples) - 1})
    for i in idxs:
        s = actor_samples[i]
        pts.append([round(s[1], 3), round(s[2] + h_a * 0.55, 3), round(s[3], 3)])
    if not actor_only and cp_samples:
        for i in sorted({0, len(cp_samples) - 1}):
            s = cp_samples[i]
            pts.append([round(s[1], 3), round(s[2] + h_b * 0.55, 3), round(s[3], 3)])
    for ep in extra_points:
        pts.append([round(ep[0], 3), round(ep[1] + ep[3] * 0.5, 3), round(ep[2], 3)])
    return pts


def _merge_stationary_actor_only(stages, poses, profiles, actors, player_uuids, fov_v_deg, aspect):
    """Merge adjacent actor_only sub-stages of the same actor when one still shot keeps bbox <= 0.70 and actor >= 0.20."""
    if len(stages) < 2:
        return stages
    merged = [stages[0]]
    for st in stages[1:]:
        prev = merged[-1]
        prev_actor = stage_actor_uuid(prev)
        cur_actor = stage_actor_uuid(st)
        if (prev_actor and prev_actor == cur_actor
                and prev['framing'] == 'actor_only' and st['framing'] == 'actor_only'
                and prev.get('camera_side', 'front') == st.get('camera_side', 'front')
                and int(st['from_tick']) <= int(prev['to_tick']) + 2):
            comb_t0, comb_t1 = int(prev['from_tick']), int(st['to_tick'])
            actor_uid = prev_actor
            samples = _sample_track(poses[actor_uid], comb_t0, comb_t1, step=2)
            h_a, r_a = actor_dimensions(actor_uid, profiles, actors, player_uuids)
            bbox = _stage_bbox(samples, h_a, r_a)
            cp_uid = _resolve_actor_uuid(stage_counterpart_uuid(prev), player_uuids)
            cp_is_player = cp_uid in (player_uuids or ()) or cp_uid == PLAYER_UUID
            cp_samples = _sample_track(poses[cp_uid], comb_t0, comb_t1, step=2) if (cp_uid and cp_uid in poses and cp_uid != actor_uid) else []
            cands, min_frac, med_frac = _best_azimuth_candidates(
                bbox, samples, h_a, cp_samples, cp_is_player, comb_t0, comb_t1,
                int(prev.get('cause_tick', comb_t0)), int(st.get('answer_end_tick', comb_t1)),
                actor_uid, cp_uid, poses, profiles, actors, player_uuids,
                fov_v_deg=fov_v_deg, aspect=aspect, actor_only=True,
                camera_side=prev.get('camera_side', 'front'),
            )
            if cands and cands[0]['bbox_fill'] <= TRIPOD_TARGET_FILL + 0.05 and med_frac >= TRIPOD_MIN_ACTOR_FRAC:
                merged[-1] = {
                    **prev,
                    'to_tick': comb_t1,
                    'answer_end_tick': max(int(prev.get('answer_end_tick', prev['to_tick'])), int(st.get('answer_end_tick', st['to_tick']))),
                    'bbox': [round(c, 3) for c in bbox],
                    'actor_min_frac': round(min_frac, 3),
                    'actor_med_frac': round(med_frac, 3),
                    'check_points': _stage_check_points(samples, h_a, (), 0.0, True),
                    'candidates': cands,
                }
                continue
        merged.append(st)
    return merged


def plan_tripods_for_stage(stage, poses, profiles=None, actors=None, player_uuids=None, *,
                           fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT,
                           scene_anchor=None, field_base_y=None, _depth=0):
    """Compute one or more fixed-tripod stages for `stage` so actor stays >= 20% tall and bbox fits ~2/3 of frame."""
    t0 = int(stage['from_tick'])
    t1 = int(stage['to_tick'])
    cause_t = int(stage.get('cause_tick', t0))
    ans_end_t = int(stage.get('answer_end_tick', t1))
    camera_side = stage.get('camera_side') or 'front'
    if camera_side == 'first_person':
        return []
    min_frac = float(stage.get('actor_min_frac') or TRIPOD_MIN_ACTOR_FRAC)
    who_spec = stage.get('who') or {}
    if _is_thing_ref(who_spec):
        thing = _resolve_thing_target(who_spec, scene_anchor=scene_anchor, field_base_y=field_base_y)
        if thing is None:
            return []
        tx, ty, tz, h_a, r_a, _ = thing
        actor_uid = None
        actor_samples = [[t0, tx, ty, tz, None], [t1, tx, ty, tz, None]]
    else:
        actor_uid = _resolve_actor_uuid(stage.get('resolved_actor') or stage_actor_uuid(stage), player_uuids)
        if not actor_uid or actor_uid not in (poses or {}):
            return []
        actor_samples = _sample_track(poses[actor_uid], t0, t1, step=2)
        if not actor_samples:
            return []
        h_a, r_a = actor_dimensions(actor_uid, profiles, actors, player_uuids)
    cp_spec = who_spec.get('counterpart')
    if _is_thing_ref(cp_spec):
        cp_thing = _resolve_thing_target(cp_spec, scene_anchor=scene_anchor, field_base_y=field_base_y)
        cp_uid = None
        cp_is_player = False
        if cp_thing is not None:
            cx, cy, cz, h_b, r_b, _ = cp_thing
            cp_samples = [[t0, cx, cy, cz, None], [t1, cx, cy, cz, None]]
        else:
            cp_samples, h_b, r_b = [], 0.0, 0.0
    else:
        cp_uid = _resolve_actor_uuid(stage.get('resolved_counterpart') or stage_counterpart_uuid(stage), player_uuids)
        cp_is_player = cp_uid in (player_uuids or ()) or cp_uid == PLAYER_UUID
        cp_samples = _sample_track(poses[cp_uid], t0, t1, step=2) if (cp_uid and cp_uid in poses and cp_uid != actor_uid) else []
        h_b, r_b = actor_dimensions(cp_uid, profiles, actors, player_uuids) if cp_samples else (0.0, 0.0)
    extra_pts = _must_see_world_points(stage, scene_anchor=scene_anchor, field_base_y=field_base_y)

    solo_start = not cp_samples
    bbox = _stage_bbox(actor_samples, h_a, r_a, cp_samples, h_b, r_b, extra_points=extra_pts)
    candidates, min_frac_out, med_frac = _best_azimuth_candidates(
        bbox, actor_samples, h_a, cp_samples, cp_is_player, t0, t1, cause_t, ans_end_t,
        actor_uid, cp_uid, poses, profiles, actors, player_uuids,
        fov_v_deg=fov_v_deg, aspect=aspect, actor_only=solo_start, camera_side=camera_side,
    )
    framing = 'pair' if cp_samples else 'actor'
    if med_frac < min_frac:
        if _depth < TRIPOD_MAX_SPLIT_DEPTH and (t1 - t0) >= TRIPOD_MIN_SPLIT_TICKS * 2:
            mid = _pick_split_tick(actor_samples, cp_samples, h_a, r_a, h_b, r_b, t0, t1)
            if t0 + TRIPOD_MIN_SPLIT_TICKS <= mid <= t1 - TRIPOD_MIN_SPLIT_TICKS:
                left = {**stage, 'to_tick': mid, 'answer_end_tick': min(ans_end_t, mid)}
                right = {**stage, 'from_tick': mid + 1, 'cause_tick': max(cause_t, mid + 1)}
                parts = (
                    plan_tripods_for_stage(left, poses, profiles, actors, player_uuids,
                                           fov_v_deg=fov_v_deg, aspect=aspect,
                                           scene_anchor=scene_anchor, field_base_y=field_base_y, _depth=_depth + 1)
                    + plan_tripods_for_stage(right, poses, profiles, actors, player_uuids,
                                             fov_v_deg=fov_v_deg, aspect=aspect,
                                             scene_anchor=scene_anchor, field_base_y=field_base_y, _depth=_depth + 1)
                )
                return _merge_stationary_actor_only(parts, poses, profiles, actors, player_uuids, fov_v_deg, aspect)
        bbox_solo = _stage_bbox(actor_samples, h_a, r_a, extra_points=extra_pts)
        candidates, min_frac_out, med_frac = _best_azimuth_candidates(
            bbox_solo, actor_samples, h_a, cp_samples, cp_is_player, t0, t1, cause_t, ans_end_t,
            actor_uid, cp_uid, poses, profiles, actors, player_uuids,
            fov_v_deg=fov_v_deg, aspect=aspect, actor_only=True, camera_side=camera_side,
        )
        bbox = bbox_solo
        framing = 'actor_only'

    who_out = dict(stage.get('who') or {'name': ''})
    if actor_uid is not None:
        who_out['uuid'] = actor_uid
    if cp_uid:
        cp_out = dict(who_out.get('counterpart') or {'name': ''})
        cp_out['uuid'] = cp_uid
        who_out['counterpart'] = cp_out
    return [{
        **stage,
        'from_tick': t0,
        'to_tick': t1,
        'who': who_out,
        'resolved_actor': actor_uid,
        'resolved_counterpart': cp_uid,
        'framing': framing,
        'bbox': [round(c, 3) for c in bbox],
        'actor_height': h_a,
        'actor_min_frac': round(min_frac_out, 3),
        'actor_med_frac': round(med_frac, 3),
        'check_points': _stage_check_points(actor_samples, h_a, cp_samples, h_b, framing == 'actor_only', extra_points=extra_pts),
        'candidates': candidates,
    }]


def build_tripod_schedule(stage_plan, scout_data, *, first_tick=80, last_tick=None,
                          fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT,
                          scene_anchor=None, field_base_y=None):
    """Turn a shot sheet + scouted tracks into non-overlapping fixed tripod stages for MuseumCapture."""
    poses = (scout_data or {}).get('pose') or {}
    profiles = (scout_data or {}).get('profiles') or {}
    actors = (scout_data or {}).get('actors') or {}
    player_uuids = (scout_data or {}).get('player_uuids') or set()
    ordered = sorted((stage_plan or {}).get('stages') or (), key=lambda s: int(s['from_tick']))
    expanded = []
    for st in ordered:
        expanded.extend(plan_tripods_for_stage(
            st, poses, profiles, actors, player_uuids, fov_v_deg=fov_v_deg, aspect=aspect,
            scene_anchor=scene_anchor, field_base_y=field_base_y,
        ))
    if not expanded:
        return [], []
    expanded.sort(key=lambda s: (int(s['from_tick']), int(s['to_tick'])))
    # Drop sliver sub-stages that overlap heavily with an adjacent stage rather than emitting rapid flash cuts.
    cleaned = []
    for st in expanded:
        if not cleaned:
            cleaned.append(st)
            continue
        prev = cleaned[-1]
        prev_end = int(prev['to_tick'])
        cur_start = int(st['from_tick'])
        cur_end = int(st['to_tick'])
        if cur_start <= prev_end:
            rem_prev = cur_start - int(prev['from_tick'])
            rem_cur = cur_end - prev_end
            if rem_prev < TRIPOD_MIN_STAGE_TICKS and len(cleaned) >= 1 and cur_end - cur_start >= TRIPOD_MIN_STAGE_TICKS:
                cleaned[-1] = {**st, 'from_tick': int(prev['from_tick'])}
                continue
            if rem_cur < TRIPOD_MIN_STAGE_TICKS:
                continue
            cut = max(int(prev['from_tick']) + TRIPOD_MIN_STAGE_TICKS, cur_start)
            if cur_end - cut + 1 < TRIPOD_MIN_STAGE_TICKS:
                continue
            prev['to_tick'] = cut - 1
            st['from_tick'] = cut
        cleaned.append(st)
    cleaned = _merge_stationary_actor_only(cleaned, poses, profiles, actors, player_uuids, fov_v_deg, aspect)
    tripods = []
    for i, st in enumerate(cleaned):
        start_t = int(first_tick) if i == 0 and int(st['from_tick']) > int(first_tick) else int(st['from_tick'])
        end_t = max(start_t, int(st['to_tick']))
        if i == len(cleaned) - 1 and last_tick is not None and end_t < int(last_tick):
            end_t = int(last_tick)
        tripods.append({
            'tick': start_t,
            'end_tick': end_t,
            'actor': st['resolved_actor'] or '',
            'counterpart': st.get('resolved_counterpart') or '',
            'framing': st['framing'],
            'bbox': st['bbox'],
            'actor_height': st['actor_height'],
            'actor_min_frac': st['actor_min_frac'],
            'actor_med_frac': st['actor_med_frac'],
            'check_points': st['check_points'],
            'candidates': st['candidates'],
        })
    return cleaned, tripods


def _log_line_tick(line, start_gt):
    if '[trace] ' in line:
        return None
    m = LOG_TIME_RE.search(line)
    return (int(m.group(1)) - start_gt) if m else None


def _match_log_event(log_lines, pattern, start_gt, *, actor_uid=None, min_tick=None, max_tick=None):
    """Find matching non-trace log lines `(scene_tick, line)` within `[min_tick, max_tick]`, preferring `actor_uid`."""
    rx = re.compile(pattern)
    exact = []
    general = []
    for line in log_lines:
        if '[trace] ' in line:
            continue
        if not rx.search(line):
            continue
        t = _log_line_tick(line, start_gt)
        if t is None:
            continue
        if min_tick is not None and t < min_tick:
            continue
        if max_tick is not None and t > max_tick:
            continue
        em = LOG_UUID_RE.search(line)
        line_uid = em.group(1).lower() if em else None
        if actor_uid and _is_uuid(actor_uid):
            au = actor_uid.lower()
            if au in line.lower():
                exact.append((t, line))
            elif line_uid is None:
                general.append((t, line))
        else:
            general.append((t, line))
    return exact or general


def _resolve_dynamic_uuid(who_ref, resolve_re, log_lines, start_gt, act_pattern, player_uuids=None):
    if not who_ref:
        return None
    s = str(who_ref).strip()
    if s == 'player' or s == PLAYER_SELECTOR or 'type=minecraft:player' in s:
        return _resolve_actor_uuid(s, player_uuids)
    if _is_uuid(s):
        return s.lower()
    if resolve_re:
        rx = re.compile(resolve_re)
        for line in log_lines:
            if '[trace] ' in line:
                continue
            m = rx.search(line)
            if m:
                cand = (m.groupdict().get('uuid') or (m.group(1) if m.lastindex else '')).strip()
                if _is_uuid(cand):
                    return cand.lower()
    if act_pattern:
        rx = re.compile(act_pattern)
        for line in log_lines:
            if '[trace] ' in line:
                continue
            if rx.search(line):
                for key in ('child', 'foster', 'target', 'uuid'):
                    km = re.search(rf'\b{key}=([0-9a-fA-F-]{{36}})\b', line)
                    if km:
                        return km.group(1).lower()
    return None


def resolve_sheet_from_log(sheet, log_lines, start_gt, *, first_tick=80, last_tick=None,
                           lead_in=STAGE_LEAD_IN_TICKS, tail=STAGE_TAIL_TICKS, player_uuids=None):
    """Resolve a shot sheet's dynamic UUIDs and cause/act/end ticks against a server log."""
    lines = list(log_lines or ())
    resolved_stages = []
    for st in sheet.get('stages') or ():
        who = st.get('who') or {}
        if _is_thing_ref(who):
            actor_uid = None
        else:
            actor_uid = _resolve_dynamic_uuid(who.get('uuid'), who.get('resolve_re'), lines, start_gt, st.get('act'), player_uuids)
        cp_spec = who.get('counterpart') or {}
        if cp_spec and not _is_thing_ref(cp_spec):
            cp_uid = _resolve_dynamic_uuid(cp_spec.get('uuid'), cp_spec.get('resolve_re'), lines, start_gt, st.get('act'), player_uuids)
        else:
            cp_uid = None

        lo_bound = int(st['from_tick']) if isinstance(st.get('from_tick'), int) else None
        hi_bound = int(st['to_tick']) if isinstance(st.get('to_tick'), int) else None
        cause_hits = _match_log_event(lines, st['cause'], start_gt, actor_uid=actor_uid, min_tick=lo_bound, max_tick=hi_bound) if st.get('cause') else []
        act_hits = _match_log_event(lines, st['act'], start_gt, actor_uid=actor_uid, min_tick=lo_bound, max_tick=hi_bound) if st.get('act') else []
        end_hits = _match_log_event(lines, st['end'], start_gt, actor_uid=actor_uid, min_tick=lo_bound, max_tick=hi_bound) if st.get('end') else []

        cause_t = cause_hits[0][0] if cause_hits else (act_hits[0][0] if act_hits else lo_bound)
        act_t = act_hits[0][0] if act_hits else cause_t
        end_t = next((t for t, _ in end_hits if act_t is None or t >= act_t), end_hits[-1][0] if end_hits else act_t)

        if lo_bound is not None:
            f_tick = lo_bound
        elif cause_t is not None:
            f_tick = max(int(first_tick), int(cause_t) - lead_in)
        else:
            f_tick = int(first_tick)
        if hi_bound is not None:
            t_tick = hi_bound
        elif end_t is not None:
            t_tick = int(end_t) + tail
            if last_tick is not None:
                t_tick = min(int(last_tick), t_tick)
        else:
            t_tick = int(last_tick) if last_tick is not None else f_tick
        t_tick = max(f_tick, t_tick)

        resolved_stages.append({
            **st,
            'from_tick': f_tick,
            'to_tick': t_tick,
            'cause_tick': int(cause_t) if cause_t is not None else f_tick,
            'act_tick': int(act_t) if act_t is not None else f_tick,
            'answer_end_tick': int(end_t) if end_t is not None else t_tick,
            'resolved_actor': actor_uid,
            'resolved_counterpart': cp_uid,
        })
    return {**sheet, 'stages': resolved_stages}


def _parse_tripod_logs(log_lines):
    out = []
    for line in log_lines:
        m = TRIPOD_LOG_RE.search(line)
        if not m:
            continue
        scene, stage, tick, chosen, rank, solid, foliage, body, px, py, pz, ax, ay, az, yaw, pitch = m.groups()
        out.append({
            'scene': scene, 'stage': int(stage), 'tick': int(tick), 'chosen': int(chosen),
            'rank': int(rank), 'solid': int(solid), 'foliage': int(foliage), 'body': int(body),
            'pos': (float(px), float(py), float(pz)),
            'aim': (float(ax), float(ay), float(az)),
            'yaw': float(yaw), 'pitch': float(pitch),
        })
    return out


def _interp_pose(rows, tick):
    if not rows:
        return None
    if tick <= rows[0][0]:
        return rows[0]
    if tick >= rows[-1][0]:
        return rows[-1]
    for i in range(len(rows) - 1):
        a, b = rows[i], rows[i + 1]
        if a[0] <= tick <= b[0]:
            alpha = (tick - a[0]) / max(1, b[0] - a[0])
            return [tick, a[1] + (b[1] - a[1]) * alpha, a[2] + (b[2] - a[2]) * alpha, a[3] + (b[3] - a[3]) * alpha, a[4]]
    return rows[-1]


def _angle_delta(a, b):
    return abs(((float(a) - float(b) + 180.0) % 360.0) - 180.0)


def check_filmed_shot(sheet, *, log_lines, frames, poses, profiles=None, actors=None, player_uuids=None,
                      start_gt=0, camera=None, scene_anchor=None, field_base_y=None,
                      fov_v_deg=DEFAULT_FOV_V_DEG, aspect=DEFAULT_ASPECT):
    """Verify a filmed demo against its shot sheet; returns `{'ok': bool, 'errors': [...], 'stages': [...]}`.

    Refuses the card when any stage fails:
      1. act (or cause/end) log line did not occur inside the stage tick window;
      2. camera moved inside a non-first-person stage (or stillness is unproven);
      3. actor or any measurable `must_see` thing is out of picture, hidden, or smaller than min_frac (default 1/5 height);
      4. another visible body is both larger in projected height and nearer the frame centre than the actor.
    """
    validate_shot_sheet(sheet)
    lines = list(log_lines or ())
    poses = poses or {}
    profiles = profiles or {}
    actors = actors or {}
    player_uuids = set(player_uuids or ())
    resolved = resolve_sheet_from_log(sheet, lines, start_gt, player_uuids=player_uuids)
    tripod_logs = _parse_tripod_logs(lines)
    sheet_first_person = sheet.get('view') == 'first'
    errors = []
    stage_reports = []
    frames_sorted = sorted((f for f in (frames or ()) if isinstance(f.get('tick'), int)), key=lambda f: f['tick'])

    for idx, st in enumerate(resolved['stages'], 1):
        label = f'stage {idx} ({st["title"]})'
        st_errors = []
        f_tick, t_tick = int(st['from_tick']), int(st['to_tick'])
        actor_uid = st.get('resolved_actor')
        cp_uid = st.get('resolved_counterpart')
        min_frac = float(st.get('actor_min_frac') or TRIPOD_MIN_ACTOR_FRAC)
        is_fp = sheet_first_person or st.get('camera_side') == 'first_person'

        # 1. Act, cause, and end must occur inside [from_tick, to_tick].
        cause_hits = _match_log_event(lines, st['cause'], start_gt, actor_uid=actor_uid, min_tick=f_tick, max_tick=t_tick)
        act_hits = _match_log_event(lines, st['act'], start_gt, actor_uid=actor_uid, min_tick=f_tick, max_tick=t_tick)
        end_hits = _match_log_event(lines, st['end'], start_gt, actor_uid=actor_uid, min_tick=f_tick, max_tick=t_tick)
        if not act_hits:
            st_errors.append(f'{label}: act pattern did not occur inside ticks {f_tick}..{t_tick}')
        if not cause_hits:
            st_errors.append(f'{label}: cause pattern did not occur inside ticks {f_tick}..{t_tick}')
        if not end_hits:
            st_errors.append(f'{label}: end pattern did not occur inside ticks {f_tick}..{t_tick}')

        stage_frames = [f for f in frames_sorted if f_tick <= f['tick'] <= t_tick]
        if not stage_frames:
            st_errors.append(f'{label}: no captured frames in ticks {f_tick}..{t_tick}')

        # 2. Camera must stand still inside a non-first-person stage.
        cam_frames = [f for f in stage_frames if isinstance(f.get('cam'), (list, tuple)) and len(f['cam']) >= 5]
        if not is_fp:
            if cam_frames:
                groups = {}
                for fr in cam_frames:
                    key = fr.get('tripodStage', -1)
                    groups.setdefault(key, []).append(fr)
                for gkey, gframes in groups.items():
                    p0 = gframes[0]['cam']
                    for fr in gframes[1:]:
                        p = fr['cam']
                        dp = math.sqrt((p[0] - p0[0]) ** 2 + (p[1] - p0[1]) ** 2 + (p[2] - p0[2]) ** 2)
                        dyaw = _angle_delta(p[3], p0[3])
                        dpitch = abs(float(p[4]) - float(p0[4]))
                        if dp > MIN_CAMERA_POS_MOVE or dyaw > MIN_CAMERA_ANG_MOVE or dpitch > MIN_CAMERA_ANG_MOVE:
                            st_errors.append(
                                f'{label}: camera moved inside stage (group={gkey} tick={fr["tick"]} '
                                f'dp={dp:.3f}m dyaw={dyaw:.2f}d dpitch={dpitch:.2f}d)'
                            )
                            break
            else:
                if (camera or {}).get('mode') != 'tripod':
                    st_errors.append(f'{label}: camera stillness unproven (no per-frame cam and mode!=\'tripod\')')
                elif not tripod_logs:
                    st_errors.append(f'{label}: camera stillness unproven (missing [capture] tripod log)')

        # Check tripod occlusion log lines covering this stage.
        stage_tripods = [tl for tl in tripod_logs if f_tick <= tl['tick'] <= t_tick]
        if not stage_tripods and tripod_logs:
            prior = [tl for tl in tripod_logs if tl['tick'] <= f_tick]
            if prior:
                stage_tripods = [prior[-1]]
        for tl in stage_tripods:
            if tl['rank'] < 0 or tl['solid'] > 0 or tl['foliage'] > 0 or tl['body'] > 0:
                st_errors.append(
                    f'{label}: tripod view hidden/blocked at tick {tl["tick"]} '
                    f'(rank={tl["rank"]} solid={tl["solid"]} foliage={tl["foliage"]} body={tl["body"]})'
                )

        # 3 & 4. Projection, height (>= 1/5), occlusion, and no larger/more-centered intruder during the act.
        if act_hits:
            a_t0 = act_hits[0][0]
            a_t1 = max(a_t0, next((t for t, _ in end_hits if t >= a_t0), a_t0))
            if a_t1 == a_t0:
                a_t1 = min(t_tick, a_t0 + 20)
            check_frames = [f for f in stage_frames if a_t0 <= f['tick'] <= a_t1]
            if not check_frames and stage_frames:
                check_frames = [min(stage_frames, key=lambda f: abs(f['tick'] - a_t0))]
            stride = max(1, len(check_frames) // 20)
            sampled = check_frames[::stride]
            who_is_thing = stage_who_is_thing(st)
            thing_target = _resolve_thing_target(st.get('who'), scene_anchor=scene_anchor, field_base_y=field_base_y) if who_is_thing else None
            cp_spec = (st.get('who') or {}).get('counterpart')
            cp_thing = _resolve_thing_target(cp_spec, scene_anchor=scene_anchor, field_base_y=field_base_y) if _is_thing_ref(cp_spec) else None
            if who_is_thing and thing_target is None:
                st_errors.append(f'{label}: thing target {st["who"].get("name")!r} has no world coordinates')
            elif not who_is_thing and actor_uid and actor_uid not in poses:
                st_errors.append(f'{label}: actor {actor_uid} has no recorded pose track')
            elif sampled and (who_is_thing or actor_uid):
                if who_is_thing:
                    h_a = thing_target[3]
                else:
                    h_a, _ = actor_dimensions(actor_uid, profiles, actors, player_uuids)
                extra_pts = _must_see_world_points(st, scene_anchor=scene_anchor, field_base_y=field_base_y)
                cp_is_player = cp_uid in player_uuids or cp_uid == PLAYER_UUID
                out_reason = small_reason = hidden_reason = intruder_reason = None
                for fr in sampled:
                    tk = fr['tick']
                    if isinstance(fr.get('cam'), (list, tuple)) and len(fr['cam']) >= 5:
                        cam_pos = (float(fr['cam'][0]), float(fr['cam'][1]), float(fr['cam'][2]))
                        fwd, right, up = _camera_basis_from_yaw_pitch(fr['cam'][3], fr['cam'][4])
                    elif tripod_logs:
                        tl = next((x for x in reversed(tripod_logs) if x['tick'] <= tk), tripod_logs[0])
                        cam_pos = tl['pos']
                        fwd, right, up = _camera_basis_from_yaw_pitch(tl['yaw'], tl['pitch'])
                    else:
                        continue
                    if who_is_thing:
                        a_base = (thing_target[0], thing_target[1], thing_target[2])
                    else:
                        a_row = _interp_pose(poses[actor_uid], tk)
                        if not a_row:
                            continue
                        a_base = (a_row[1], a_row[2], a_row[3])
                    a_center = (a_base[0], a_base[1] + h_a * 0.5, a_base[2])
                    u_a, v_a, zc_a = _project_point_basis(cam_pos, fwd, right, up, a_center, fov_v_deg, aspect)
                    frac_a = _height_frac_basis(cam_pos, fwd, up, a_base, h_a, fov_v_deg)
                    if out_reason is None and (zc_a <= 0.05 or abs(u_a) > 1.0 or abs(v_a) > 1.0):
                        out_reason = f'{label}: actor out of picture at tick {tk} (u={u_a:.2f} v={v_a:.2f} zc={zc_a:.2f})'
                    if small_reason is None and zc_a > 0.05 and frac_a < min_frac:
                        small_reason = f'{label}: actor too small at tick {tk} (height={frac_a:.3f} < {min_frac:.2f})'
                    # Check measurable must_see things.
                    for ep_x, ep_y, ep_z, ep_h, ep_label, ep_min in extra_pts:
                        ec = (ep_x, ep_y + ep_h * 0.5, ep_z)
                        ue, ve, ze = _project_point_basis(cam_pos, fwd, right, up, ec, fov_v_deg, aspect)
                        if out_reason is None and (ze <= 0.05 or abs(ue) > 1.0 or abs(ve) > 1.0):
                            out_reason = f'{label}: must_see {ep_label!r} out of picture at tick {tk}'
                        if small_reason is None and ze > 0.05 and ep_h > 0.0:
                            req_frac = float(ep_min) if ep_min is not None else min_frac
                            efrac = _height_frac_basis(cam_pos, fwd, up, (ep_x, ep_y, ep_z), ep_h, fov_v_deg)
                            if efrac < req_frac:
                                small_reason = f'{label}: must_see {ep_label!r} too small at tick {tk} (height={efrac:.3f} < {req_frac:.2f})'
                    if cp_thing is not None:
                        cc = (cp_thing[0], cp_thing[1] + cp_thing[3] * 0.5, cp_thing[2])
                        ub, vb, zb = _project_point_basis(cam_pos, fwd, right, up, cc, fov_v_deg, aspect)
                        if out_reason is None and (zb <= 0.05 or abs(ub) > 1.0 or abs(vb) > 1.0):
                            out_reason = f'{label}: counterpart out of picture at tick {tk}'
                    elif cp_uid and cp_uid in poses and cp_uid != actor_uid:
                        h_b, _ = actor_dimensions(cp_uid, profiles, actors, player_uuids)
                        b_row = _interp_pose(poses[cp_uid], tk)
                        if b_row:
                            bc = (b_row[1], b_row[2] + h_b * 0.5, b_row[3])
                            ub, vb, zb = _project_point_basis(cam_pos, fwd, right, up, bc, fov_v_deg, aspect)
                            if out_reason is None and (zb <= 0.05 or abs(ub) > 1.0 or abs(vb) > 1.0):
                                out_reason = f'{label}: counterpart out of picture at tick {tk}'
                    # Occlusion and intruder checks against third living bodies.
                    d_a = math.hypot(u_a, v_a) if zc_a > 0.05 else 999.0
                    for o_uid, o_rows in poses.items():
                        if o_uid == actor_uid or o_uid == cp_uid:
                            continue
                        if not cp_is_player and (o_uid in player_uuids or o_uid == PLAYER_UUID):
                            continue
                        o_row = _interp_pose(o_rows, tk)
                        if not o_row:
                            continue
                        h_o, r_o = actor_dimensions(o_uid, profiles, actors, player_uuids)
                        bmin = (o_row[1] - r_o, o_row[2], o_row[3] - r_o)
                        bmax = (o_row[1] + r_o, o_row[2] + h_o, o_row[3] + r_o)
                        o_name = (actors.get(o_uid) or {}).get('name') or o_uid[:8]
                        if hidden_reason is None and _ray_intersects_aabb(cam_pos, a_center, bmin, bmax):
                            hidden_reason = f'{label}: actor hidden behind {o_name} at tick {tk}'
                        if hidden_reason is None:
                            for ep_x, ep_y, ep_z, ep_h, ep_label, _ in extra_pts:
                                if _ray_intersects_aabb(cam_pos, (ep_x, ep_y + ep_h * 0.5, ep_z), bmin, bmax):
                                    hidden_reason = f'{label}: must_see {ep_label!r} hidden behind {o_name} at tick {tk}'
                                    break
                        o_center = (o_row[1], o_row[2] + h_o * 0.5, o_row[3])
                        u_o, v_o, zc_o = _project_point_basis(cam_pos, fwd, right, up, o_center, fov_v_deg, aspect)
                        if zc_o > 0.05 and abs(u_o) <= 1.0 and abs(v_o) <= 1.0:
                            frac_o = _height_frac_basis(cam_pos, fwd, up, (o_row[1], o_row[2], o_row[3]), h_o, fov_v_deg)
                            d_o = math.hypot(u_o, v_o)
                            if intruder_reason is None and frac_o > frac_a and d_o < d_a:
                                intruder_reason = (
                                    f'{label}: body {o_name} is larger ({frac_o:.3f}>{frac_a:.3f}) '
                                    f'and nearer centre ({d_o:.2f}<{d_a:.2f}) than actor at tick {tk}'
                                )
                for reason in (out_reason, small_reason, hidden_reason, intruder_reason):
                    if reason:
                        st_errors.append(reason)

        errors.extend(st_errors)
        stage_reports.append({
            'stage': idx,
            'title': st['title'],
            'from_tick': f_tick,
            'to_tick': t_tick,
            'actor': actor_uid,
            'act_ticks': [t for t, _ in act_hits],
            'ok': not st_errors,
            'errors': st_errors,
        })
    return {'ok': not errors, 'errors': errors, 'stages': stage_reports}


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
            'who': {
                'name': '',
                'uuid': m['actor'],
                **({'counterpart': {'name': '', 'uuid': m['counterpart']}} if m['counterpart'] else {}),
            },
            'source': m['source'],
            'event': m['event'],
            'what': m['event'],
            'question': '',
        })
    return stages


def plan_stages(scene_id, *, title=None, log_lines=None, subtitles=None, expect=None,
                start_gt=None, first_tick=80, last_tick=None, manual_stages=None,
                lead_in=STAGE_LEAD_IN_TICKS, tail=STAGE_TAIL_TICKS, total_ticks=None):
    """Build a draft shot sheet purely from who acted in expect / topic logs / performances (or manual_stages)."""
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
            start_gt = _infer_start_gt(lines, first_tick=first_tick, total_ticks=total_ticks)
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
        actor_uid = stage_actor_uuid(st)
        actor_info = actors_map.get(actor_uid) or {}
        if actor_info.get('name'):
            st['who']['name'] = actor_info['name']
            st['title'] = f'{actor_info["name"]}：{st["event"]}'
            st['what'] = f'{actor_info["name"]} 触发 {st["event"]}'
        cp_uid = stage_counterpart_uuid(st)
        if cp_uid == PLAYER_SELECTOR:
            st['who']['counterpart']['name'] = '玩家'
        elif cp_uid in actors_map:
            st['who']['counterpart']['name'] = actors_map[cp_uid]['name']
    return {'scene': scene_id, 'title': title or (subtitles or {}).get('scene', {}).get('label') or scene_id, 'stages': stages}


def _actor_matches_camera(stage_actor, camera_info):
    """Return True if topic.json's recorded camera plan covers `stage_actor`."""
    if not camera_info:
        return True
    if camera_info.get('mode') == 'first':
        return True
    tripods = camera_info.get('tripods') or ()
    if tripods:
        actors_seen = {str(item.get('actor') or '') for item in tripods if isinstance(item, dict)}
        return stage_actor in actors_seen or any(stage_actor in s for s in actors_seen)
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
        actor = st.get('resolved_actor') or stage_actor_uuid(st)
        if not actor or actor.startswith(('dynamic:', 'tag:')):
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
        q_text = st.get('question') or table.get('question') or ''
        question = f'<p class="question"><b>看这里：</b>{E(q_text)}</p>' if q_text else ''
        note = f'<p class="note">{E(st["note"])}</p>' if st.get('note') else ''
        attrs = ''
        actor_ref = st.get('resolved_actor') or stage_actor_uuid(st)
        cp_ref = st.get('resolved_counterpart') or stage_counterpart_uuid(st)
        if actor_ref:
            attrs += f' data-actor="{E(str(actor_ref), quote=True)}"'
        if cp_ref:
            attrs += f' data-counterpart="{E(str(cp_ref), quote=True)}"'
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
    """Validate shot sheet, cut stage MP4s, and update `<out_root>/<topic>/index.html`."""
    validate_shot_sheet(table)
    topic = table.get('topic') or (f'demo-{table["scene"]}' if table.get('scene') else '')
    if not topic:
        raise ValueError('Shot sheet requires `scene` or `topic`')
    preview.valid_topic(topic)
    stages = table.get('stages') or []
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


def _main_check(argv):
    ap = argparse.ArgumentParser(prog='film_stages.py check', description='Check a filmed demo topic against its shot sheet')
    ap.add_argument('sheet', type=Path, help='Shot sheet JSON path')
    ap.add_argument('topic_dir', type=Path, help='Recorded demo preview directory')
    args = ap.parse_args(argv)
    sheet = load_shot_sheet(args.sheet)
    topic_dir = args.topic_dir
    sub = json.loads((topic_dir / 'subtitles.json').read_text(encoding='utf-8'))
    log_path = Path(sub['log_file']) if sub.get('log_file') else None
    log_lines = log_path.read_text(encoding='utf-8', errors='replace').splitlines() if (log_path and log_path.is_file()) else []
    cap_dir = Path(sub['capture_dir']) if sub.get('capture_dir') else None
    frames_path = (cap_dir / 'frames.json') if cap_dir else (topic_dir / 'frames.json')
    frames = json.loads(frames_path.read_text(encoding='utf-8')) if frames_path.is_file() else []
    topic_meta = json.loads((topic_dir / 'topic.json').read_text(encoding='utf-8')) if (topic_dir / 'topic.json').is_file() else {}
    camera = (topic_meta.get('inputs') or {}).get('camera')
    player_uuids = {u for u, p in (sub.get('profiles') or {}).items() if p.get('species') == 'player'}
    result = check_filmed_shot(
        sheet, log_lines=log_lines, frames=frames, poses=sub.get('pose') or {},
        profiles=sub.get('profiles') or {}, actors=sub.get('actors') or {},
        player_uuids=player_uuids, start_gt=int(sub.get('start_game_time') or 0),
        camera=camera,
    )
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result['ok'] else 1


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    if argv and argv[0] == 'plan':
        return _main_plan(argv[1:])
    if argv and argv[0] == 'check':
        return _main_check(argv[1:])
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
