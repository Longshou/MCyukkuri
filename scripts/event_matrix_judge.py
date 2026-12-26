#!/usr/bin/env python
"""Judge, compare, and summarize event_matrix.py traces without per-cell scripts.

Reads `[trace]` JSONL records plus ordinary GameplayLog lines sliced per cell,
compares each cell against its matched `(moment, body, seed)` control cell and
across cohort pairs (bold vs timid, struck kin vs stranger, pregnant vs other,
aquatic vs land), optionally merges hits from `scripts/behaviour_rules.py` when
present, and emits a Moments x Events table, 5-line stories, and version-diff JSON.
"""
from collections import Counter, defaultdict
import json
import math
from pathlib import Path
import re
import subprocess
import sys

STRONG_EVENTS = frozenset({
    'person_run_up',
    'person_stand_long',
    'strike_once',
    'strike_hurt',
    'strike_mate',
    'strike_child',
    'strike_pregnant',
    'strike_stranger',
    'strike_hide_return',
    'cruel_then_kind',
    'take_hat',
    'pickup_child',
    'predator_comes',
    'thunder',
    'kin_dies',
    'falls_water',
})

TRANSIENT_EVENTS = frozenset({
    'person_go_away',
    'strike_once',
    'strike_hide_return',
    'cruel_then_kind',
    'spray_wears_off',
    'offer_food',
    'thunder',
    'peer_pushes',
    'food_appears',
    'pickup_child',
    'take_hat',
})

REASON_FAMILY = {
    'sleep_through_event': 'sleep_danger',
    'sleep_blow_no_daze': 'sleep_danger',
    'resleep_after_danger': 'sleep_danger',
    'spray_never_woke': 'sleep_danger',
    'sleep_danger_anomaly': 'sleep_danger',
    'no_response_vs_control': 'unreacted_event',
    'damage_only_no_reaction': 'unreacted_event',
    'flat_response_no_ctrl': 'unreacted_event',
    'slow_response': 'unreacted_event',
    'unreacted_strong_event': 'unreacted_event',
    'smile_during_harm': 'face_clip_mismatch',
    'afraid_face_over_fight': 'face_clip_mismatch',
    'face_clip_mismatch': 'face_clip_mismatch',
    'ungrounded_puff_word': 'face_clip_mismatch',
    'wrong_occasion_line': 'face_clip_mismatch',
    'floor_crash': 'floor_physics',
    'floor_death': 'floor_physics',
    'floor_drown': 'floor_physics',
    'floor_doubled': 'floor_physics',
    'floor_in_wall': 'floor_physics',
    'floor_air_hang': 'floor_physics',
    'floor_stuck_refusal': 'floor_physics',
    'floor_missing_actor': 'floor_physics',
    'fate_fail': 'floor_physics',
    'stuck_loop': 'floor_physics',
    'floating_body': 'floor_physics',
    'motion_jump': 'floor_physics',
    'supine_drift': 'floor_physics',
    'no_recovery': 'recovery_continuity',
    'instant_recovery': 'recovery_continuity',
    'moment_dropped_silently': 'recovery_continuity',
    'goal_oscillation': 'recovery_continuity',
    'clip_bounce': 'recovery_continuity',
    'face_clip_churn': 'recovery_continuity',
    'young_left_in_flight': 'kin_care',
    'newborn_far_from_parents': 'kin_care',
    'no_return_to_hurt_kin': 'kin_care',
    'orphan_unsafe': 'kin_care',
    'pregnant_kin_abandoned': 'kin_care',
    'false_speech_claim': 'speech_logic',
    'repeated_remark': 'speech_logic',
    'frozen_face': 'speech_logic',
    'bad_context_bout_or_leisure': 'speech_logic',
    'pushing_occupied_target': 'navigation',
    'stutter_rub': 'navigation',
}

# Reasons whose audited Turn-2 precision was below ~80% are emitted as hints, never verdicts.
HINT_ONLY_CODES = frozenset({
    'rule_face_clip_churn',
    'rule_stutter_rub',
    'rule_stuck_loop',
    'rule_supine_drift',
    'rule_motion_jump',
    'rule_orphan_unsafe',
    'rule_unreacted_strong_event',
})

CONTROL_GATED_RULES = frozenset({'face_clip_churn', 'stutter_rub'})

# Moments whose setup changed in r3 (must be compared separately by class against Turn-2 stored runs).
SETUP_CHANGED_MOMENTS = frozenset({
    'searching_child',
    'afloat_alone',
    'afloat_young',
    'mother_young_afloat',
    'swimming',
    'carry_head',
})

UUID_RE = re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}', re.IGNORECASE)
TICK_IN_DETAIL_RE = re.compile(r'\bt=(\d+)\b')
LIGHTNING_KILL_RE = re.compile(r'cause=lightningBolt', re.IGNORECASE)


def _is_borderline_face_clip(code, detail):
    return code == 'rule_face_clip_mismatch' and 'face=happy' in detail and 'clip=look_around' in detail


def _is_harmless_drown_fate(ev_str, has_death):
    return ('fate drown' in ev_str and 'damage cause=' in ev_str
            and 'death settled' not in ev_str and not has_death)


def _hit_matches_cell_actors(ev_str, roles):
    if not roles:
        return True
    ids = UUID_RE.findall(ev_str)
    if not ids:
        return True
    role_vals = set(roles.values())
    return any(u in role_vals or any(rv.startswith(u) for rv in role_vals) for u in ids)


def _rule_count(record, rule_name):
    if not record:
        return 0
    cnt = 0
    for rh in record.get('rule_hits', ()):
        if rh.get('rule') == rule_name:
            cnt += 1
    for h in record.get('hints', ()):
        if isinstance(h, (list, tuple)) and len(h) >= 2 and h[1] == 'rule_' + rule_name:
            cnt += 1
    for r in record.get('reasons', ()):
        if isinstance(r, (list, tuple)) and len(r) >= 2 and r[1] == 'rule_' + rule_name:
            cnt += 1
    return cnt


def reason_family(code):
    bare = code[5:] if code.startswith('rule_') else code
    return REASON_FAMILY.get(bare, bare)


def summarize_by_kind(records):
    """Return (total_non_ok_event_cells, {canonical_kind: cell_count}) for one matrix version."""
    by_kind = Counter()
    total = 0
    for r in records:
        if r.get('event') == 'control' or r.get('verdict') == 'ok':
            continue
        total += 1
        kinds = {reason_family(code) for _, code, _ in r.get('reasons', ())}
        for k in kinds:
            by_kind[k] += 1
    return total, dict(by_kind.most_common())


MOMENT_DETECT = {
    'awake_ease': lambda pre: any(not s.get('sleeping') for s in pre['st']),
    'asleep_nest': lambda pre: any(s.get('sleeping') for s in pre['st']),
    'asleep_open': lambda pre: any(s.get('sleeping') for s in pre['st']),
    'asleep_light': lambda pre: any(s.get('sleeping') for s in pre['st']),
    'asleep_deep': lambda pre: any(s.get('sleeping') for s in pre['st']),
    'drugged_sleep': lambda pre: any(s.get('sleeping') for s in pre['st']),
    'mother_young_nest': lambda pre: any(not s.get('sleeping') for s in pre['st']),
    'mother_young_afloat': lambda pre: any((s.get('att') or {}).get('kind') == 'on_host' for s in pre['st']),
    'camp_night': lambda pre: bool(pre['st']),
    'eating': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('take_food', 'chew', 'swallow', 'braid_eat', 'family_chew', 'meal_delight'))
        for s in pre['st']
    ) or any(any(k in e['msg'] for k in ('swallowed', 'bite', 'chew')) for e in pre['ev']),
    'sing_dance': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('sing', 'dance', 'song', 'rump_dance', 'boat_rump_dance', 'listen_dance', 'listen_song', 'exercise_watch', 'unun_exercise'))
        or any(k in (s.get('animation') or '') for k in ('sing', 'dance', 'rump'))
        for s in pre['st']
    ),
    'in_bout': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('sumo', 'bout', 'contest', 'wrestle'))
        for s in pre['st']
    ) or any('sumo' in e['msg'] or 'contest' in e['msg'] for e in pre['ev']),
    'courting': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('court', 'pairing')) or 'court' in (s.get('phase') or '')
        for s in pre['st']
    ) or any('court' in e['msg'] for e in pre['ev']),
    'carry_braid': lambda pre: any(
        c.get('hold') in ('braid', 'brim')
        for s in pre['st'] for c in (s.get('hold') or {}).get('carry', ())
    ),
    'carry_mouth': lambda pre: any(
        c.get('hold') == 'mouth'
        for s in pre['st'] for c in (s.get('hold') or {}).get('carry', ())
    ),
    'carry_head': lambda pre: any(
        c.get('hold') == 'head'
        for s in pre['st'] for c in (s.get('hold') or {}).get('carry', ())
    ) or any((s.get('att') or {}).get('kind') == 'on_host' for s in pre['st']),
    'care_newborn': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('feed', 'care', 'lick', 'toilet', 'swaddle'))
        for s in pre['st']
    ) or any(any(k in e['msg'] for k in ('feed', 'lick', 'toilet', 'first_meal')) for e in pre['ev']),
    'near_term': lambda pre: any(e['cat'] == 'scenario' and 'brood=' in e['msg'] for e in pre['ev']) or bool(pre['st']),
    'in_labour': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('birth', 'labour', 'labor'))
        or 'labour' in (s.get('phase') or '').lower() or 'labor' in (s.get('phase') or '').lower()
        for s in pre['st']
    ) or any(any(k in e['msg'] for k in ('labour', 'contraction', 'birth')) for e in pre['ev']),
    'brooding': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('brood', 'tend_brood', 'incubat'))
        for s in pre['st']
    ) or any('brood' in e['msg'] for e in pre['ev']),
    'searching_child': lambda pre: any(
        'search' in (s.get('behavior') or '') for s in pre['st']
    ) or any('search' in e['msg'] or 'child_call' in e['msg'] for e in pre['ev']),
    'mourning': lambda pre: any(
        any(k in (s.get('behavior') or '') for k in ('mourn', 'grief', 'weep'))
        or any(k in (s.get('face') or '') for k in ('tear', 'cry', 'sob', 'sad', 'grief'))
        for s in pre['st']
    ) or any(any(k in e['msg'] for k in ('mourn', 'grief', 'died', 'death')) for e in pre['ev']),
    'badly_hurt': lambda pre: any((s.get('hp') or 999) < 12 for s in pre['st']),
    'starving': lambda pre: any(((s.get('need') or {}).get('nut', 100)) < 15 for s in pre['st']),
    'guarding_pile': lambda pre: bool(pre['st']),
    'afloat_alone': lambda pre: any((s.get('att') or {}).get('kind') == 'on_host' for s in pre['st']),
    'afloat_young': lambda pre: any((s.get('att') or {}).get('kind') == 'on_host' for s in pre['st']),
    'swimming': lambda pre: any(bool(s.get('w')) or bool(s.get('wr')) for s in pre['st']),
    'child_alone': lambda pre: any(s.get('stage') in ('child', 'juvenile') for s in pre['st']),
    'newborn': lambda pre: any(s.get('stage') == 'baby' for s in pre['st']),
}

POSITIVE_FACES = frozenset({'smile', 'happy', 'closed_smile', 'wink', 'sparkle', 'joy', 'smug', 'blush_smile', 'grin'})
HARM_POSITIVE_FACES = frozenset({'smile', 'open_smile', 'happy', 'wink', 'sparkle', 'joy', 'blush_smile', 'grin'})
DISTRESS_FACES = frozenset({'afraid', 'horrified', 'teary', 'teary_frown', 'cry', 'crying', 'sob', 'panic', 'grief', 'sad', 'despair', 'dazed', 'shock', 'hurt', 'pain', 'impact_teary', 'open_cry'})
AFRAID_FACES = frozenset({'afraid', 'horrified', 'panic', 'cower', 'tremble', 'teary', 'teary_frown'})
ANGRY_FACES = frozenset({'angry', 'rage', 'puff', 'puff_open', 'glare', 'furious'})
FIGHT_BEHAVIORS = ('sumo', 'bout', 'attack', 'puff', 'ram')
DAZE_WORDS = ('daze', 'startle', 'surpris', 'confus', 'wake', 'groggy', 'jolt', 'flinch', 'shock')
RETREAT_BEHAVIORS = frozenset({'threat_retreat', 'threat_hide', 'cover_hide', 'struck', 'flee', 'retreat', 'hide', 'panic', 'escape'})
CALM_BEHAVIORS = frozenset({
    'idle', 'roam', 'wander', 'stroll', 'forage', 'eat', 'eating', 'meal', 'meal_delight',
    'seek_food', 'take_food', 'chew', 'swallow', 'feed_child', 'tend_brood',
    'sleep', 'sleeping', 'nest_sleep', 'rest', 'sing', 'dance', 'groom', 'watch',
    'boat_drift', 'boat_paddle',
})

EXCEPTION_RE = re.compile(r'\b(Exception|Error)\b.*io\.github\.longshou\.mcyukkuri|FATAL|Crash report', re.IGNORECASE)
SPEECH_EVENT_RE = re.compile(r'\[speech\] [^\n]*uuid=([0-9a-f-]+) t=(\d+) [^\n]*\bevent=([^\s]+)')
LOG_UUID_RE = re.compile(r'\buuid=([0-9a-f-]+)\b')
LOG_TICK_RE = re.compile(r'\bt=(\d+)\b')
REFUSAL_RE = re.compile(r'\[action\] [^\n]*uuid=([0-9a-f-]+) [^\n]*\b(?:refused|blocked|fail)\b[^\n]*id=([^\s]+)')
DEATH_RE = re.compile(r'\bdeath settled into remains\b|\bcore hurt \(|\bdied\b|\bcategory=drowned\b')
DROWN_RE = re.compile(r'category=drowned|drowning damage|suffocat.*water|\bdrowned\b', re.IGNORECASE)

TRAIT_SLACK = 10  # experience of the warm-up may move a trait a little
PREDATOR_HEARD = 4.0


def _dist(p1, p2):
    if not p1 or not p2:
        return 0.0
    return math.hypot(p1[0] - p2[0], p1[2] - p2[2])


def _merge_state(prev, delta):
    merged = dict(prev)
    merged.update(delta)
    return merged


def new_per_cell():
    return defaultdict(lambda: {'st': defaultdict(list), 'traits': {}, 'pf': [], 'fs': [], 'ev': [], 'ch': [], 'life': [], 'speech': [], 'raw': [], 'refusals': Counter(), 'seen_seq': set()})


def feed_log_chunk(per_cell, global_errors, log_text, uuid_to_cell):
    """Incrementally parse newly appended server log lines into per_cell buckets."""
    for line in log_text.splitlines():
        if EXCEPTION_RE.search(line) and 'GameplayLog' not in line:
            global_errors.append(line[:240])
        idx = line.find('[trace] ')
        if idx >= 0:
            try:
                rec = json.loads(line[idx + 8:])
            except json.JSONDecodeError:
                continue
            uid = rec.get('u')
            info = uuid_to_cell.get(uid)
            if info is None:
                continue
            cid, role = info
            bucket = per_cell[cid]
            seq = rec.get('seq')
            if seq is not None:
                sk = (role, rec.get('win'), seq)
                if sk in bucket['seen_seq']:
                    continue
                bucket['seen_seq'].add(sk)
            k = rec.get('k')
            t = int(rec.get('t', 0))
            if k == 'st':
                st = rec.get('st') or {}
                prev = bucket['st'][role][-1][1] if bucket['st'][role] else {}
                full = _merge_state(prev, st)
                bucket['st'][role].append((t, full))
            elif k == 'pr':
                bucket['traits'][role] = (rec.get('pr') or {}).get('traits') or {}
            elif k == 'pf':
                bucket['pf'].append((t, role, rec))
            elif k == 'fs':
                bucket['fs'].append((t, role, rec))
            elif k == 'ev':
                bucket['ev'].append((t, role, rec))
            elif k == 'ch':
                bucket['ch'].append((t, role, rec))
            elif k == 'life':
                bucket['life'].append((t, role, rec))
            continue

        m = LOG_UUID_RE.search(line)
        if m:
            info = uuid_to_cell.get(m.group(1))
            if info is not None:
                cid, role = info
                bucket = per_cell[cid]
                bucket['raw'].append((role, line))
                sm = SPEECH_EVENT_RE.search(line)
                if sm:
                    bucket['speech'].append((int(sm.group(2)), role, sm.group(3), line[:200]))
                rm = REFUSAL_RE.search(line)
                if rm:
                    bucket['refusals'][(role, rm.group(2))] += 1


def parse_batch_log(log_text, uuid_to_cell):
    """Split a server batch log into per-cell trace streams and raw log lines."""
    per_cell = new_per_cell()
    global_errors = []
    feed_log_chunk(per_cell, global_errors, log_text, uuid_to_cell)
    return per_cell, global_errors


def _slice_main(bucket, role, t0, t1):
    st_rows = [(t, s) for t, s in bucket['st'].get(role, ()) if t0 <= t < t1]
    ev_rows = [dict(t=t, cat=r.get('cat', ''), msg=r.get('msg', ''), at=r.get('at') or [])
               for t, rl, r in bucket['ev'] if rl == role and t0 <= t < t1]
    pf_rows = [dict(t=t, sem=r.get('sem', ''), row=r.get('row', ''), shown=r.get('shown', False), at=r.get('at') or [])
               for t, rl, r in bucket['pf'] if rl == role and t0 <= t < t1]
    fs_rows = [dict(t=t, from_=r.get('from', ''), id=r.get('id', ''), face=r.get('face', ''), want=r.get('want', r.get('face', '')))
               for t, rl, r in bucket['fs'] if rl == role and t0 <= t < t1]
    sp_rows = [dict(t=t, event=ev) for t, rl, ev, _ in bucket['speech'] if rl == role and t0 <= t < t1]
    return {'st': [s for _, s in st_rows], 'st_timed': st_rows, 'ev': ev_rows, 'pf': pf_rows, 'fs': fs_rows, 'speech': sp_rows}


def _extract_signature(win):
    behaviors = []
    faces = []
    for s in win['st']:
        b = s.get('behavior') or ''
        if b and (not behaviors or behaviors[-1] != b):
            behaviors.append(b)
        f = s.get('face') or ''
        if f and (not faces or faces[-1] != f):
            faces.append(f)
    pfs = [p['sem'] for p in win['pf'] if p.get('shown')]
    words = [w['event'] for w in win['speech']]
    disp = 0.0
    if len(win['st']) >= 2:
        disp = _dist(win['st'][0].get('p'), win['st'][-1].get('p'))
    max_disp = 0.0
    if win['st']:
        p0 = win['st'][0].get('p')
        max_disp = max(_dist(p0, s.get('p')) for s in win['st'])
    hp_start = win['st'][0].get('hp') if win['st'] else None
    hp_end = win['st'][-1].get('hp') if win['st'] else None
    slept = [bool(s.get('sleeping')) for s in win['st']]
    return {
        'behaviors': behaviors,
        'faces': faces,
        'pfs': pfs,
        'words': words,
        'disp': round(disp, 2),
        'max_disp': round(max_disp, 2),
        'hp_start': hp_start,
        'hp_end': hp_end,
        'sleep_any': any(slept),
        'sleep_all': bool(slept) and all(slept),
        'woke': len(slept) >= 2 and slept[0] and not all(slept),
        'call_sites': list(dict.fromkeys(
            frame for item in (*win['pf'], *win['ev']) for frame in (item.get('at') or [])[:1]
        ))[:4],
    }


def _first_change_tick(win, base_behavior, base_face, base_sleep, base_pos, t_event):
    for t, s in win['st_timed']:
        if t < t_event:
            continue
        if (s.get('behavior') or '') != base_behavior:
            return t - t_event, 'behavior'
        if (s.get('face') or '') != base_face:
            return t - t_event, 'face'
        if bool(s.get('sleeping')) != base_sleep:
            return t - t_event, 'sleep'
        if _dist(s.get('p'), base_pos) > 0.6:
            return t - t_event, 'move'
    for p in win['pf']:
        if p['shown'] and p['t'] >= t_event:
            return p['t'] - t_event, 'pf:' + p['sem']
    for w in win['speech']:
        if w['t'] >= t_event:
            return w['t'] - t_event, 'speech:' + w['event']
    return None, None


def _behaviour_rules_hits(log_path, repo_root):
    """Run sibling wp-watch-rules-1226 script if present in this checkout."""
    script = Path(repo_root) / 'scripts/behaviour_rules.py'
    if not script.is_file() or not log_path or not Path(log_path).is_file():
        return None
    proc = subprocess.run(
        [sys.executable, str(script), '--json', str(log_path)],
        capture_output=True, text=True, encoding='utf-8', errors='replace',
    )
    if proc.returncode != 0 or not proc.stdout.strip():
        return None
    try:
        return json.loads(proc.stdout)
    except json.JSONDecodeError:
        return None


def judge_cell(cell, bucket, control_record, global_errors, rules_hits=None):
    """Judge one matrix cell against floor invariants, control comparison, and general rules."""
    role = 'main'
    t_ev = cell['t_event']
    t_post_end = cell['t_event'] + cell['event_ticks'] + 80
    t_end = cell['t_end']
    pre = _slice_main(bucket, role, cell['t_start'], t_ev)
    during = _slice_main(bucket, role, t_ev, min(t_end, t_post_end))
    late = _slice_main(bucket, role, max(t_ev, t_end - 160), t_end)
    full = _slice_main(bucket, role, cell['t_start'], t_end)

    sig_pre = _extract_signature(pre)
    sig_dur = _extract_signature(during)
    sig_late = _extract_signature(late)

    reasons = []  # list of (severity, code, detail)

    # Setup check: did the actor even exist & reach the intended moment before t_event?
    moment_ok = bool(pre['st']) and MOMENT_DETECT.get(cell['moment'], lambda p: bool(p['st']))(pre)
    if not full['st']:
        return {
            **cell,
            'verdict': 'wrong',
            'setup_ok': False,
            'reasons': [('wrong', 'floor_missing_actor', 'main actor produced no trace rows')],
            'sig_pre': sig_pre,
            'sig_dur': sig_dur,
            'sig_late': sig_late,
            'latency': None,
            'changed_vs_control': False,
            'story': _format_story(cell, 'wrong', [('wrong', 'floor_missing_actor', 'no trace rows')], sig_dur, sig_pre, None, 'none'),
        }

    # --- Floor checks ---
    # The body on stage must be the one the cell names, or the cell says nothing about bold and timid.
    born, wanted = bucket['traits'].get(role, {}), cell.get('traits', {})
    off = [f'{name} {born[name]} for {value}' for name, value in wanted.items() if name in born and abs(born[name] - value) > TRAIT_SLACK]
    if off:
        reasons.append(('wrong', 'floor_wrong_body', ', '.join(off)))
    if global_errors:
        reasons.append(('wrong', 'floor_crash', global_errors[0][:100]))

    # Unintended deaths (exempt expected hazards: kin_dies, strike_hurt, mourning kin, falls_water drown,
    # non-predator drowning in swimming test, badly_hurt leak bleed-out, predator hunts after reaction,
    # thunder direct lightningBolt strikes, predator_comes killing non-main kin).
    ctrl_died = control_record is not None and any(r[1] == 'floor_death' for r in control_record.get('reasons', []))
    is_aqua_body = str(cell['body']).startswith('aquatic')
    has_any_death = any(DEATH_RE.search(ln) for _, ln in bucket['raw'])
    for rl, line in bucket['raw']:
        if DEATH_RE.search(line):
            if cell['event'] == 'kin_dies' and rl != 'main':
                continue
            if cell['event'] == 'strike_hurt' and rl == 'main':
                continue
            if cell['moment'] == 'mourning' and rl == 'kin':
                continue
            if cell['event'] == 'falls_water' and not is_aqua_body:
                continue
            if cell['moment'] == 'swimming' and not is_aqua_body and cell['body'] != 'predator':
                continue
            if cell['moment'] == 'badly_hurt' and ('internal=leak' in line or ctrl_died or (sig_pre['hp_end'] is not None and sig_pre['hp_end'] <= 4.5)):
                continue
            if cell['event'] == 'thunder' and LIGHTNING_KILL_RE.search(line):
                continue
            if cell['event'] == 'predator_comes' and (rl != 'main' or any(b in RETREAT_BEHAVIORS or b == 'water_struggle' for b in sig_dur['behaviors'])):
                continue
            if cell['event'] == 'strike_pregnant' and cell['moment'] in ('afloat_alone', 'afloat_young', 'carry_head', 'swimming', 'mother_young_afloat') and rl == 'kin' and 'drown' in line:
                continue
            reasons.append(('wrong', 'floor_death', f'{rl} died unexpectedly'))
            break
        if DROWN_RE.search(line) and cell['event'] != 'falls_water' and (cell['moment'] != 'swimming' or is_aqua_body or cell['body'] == 'predator'):
            if cell['event'] == 'strike_pregnant' and cell['moment'] in ('afloat_alone', 'afloat_young', 'carry_head', 'mother_young_afloat') and rl == 'kin':
                continue
            reasons.append(('wrong', 'floor_drown', f'{rl} drowned unexpectedly'))
            break

    # Conservation: duplicated UUIDs in same tick at distinct positions FROM t_event onward,
    # skipping ticks where a legitimate relocate event moved that same actor.
    relocate_ticks = defaultdict(set)
    for t_e, rl_e, ev_rec in bucket['ev']:
        if 'relocate' in (ev_rec.get('msg') or ''):
            relocate_ticks[rl_e].add(t_e)
    for rl, rows in bucket['st'].items():
        pos_by_tick = {}
        for t, s in rows:
            if t < t_ev or t in relocate_ticks.get(rl, ()):
                continue
            pos = s.get('p')
            if not pos:
                continue
            prev_pos = pos_by_tick.get(t)
            if prev_pos is not None and _dist(prev_pos, pos) > 0.05:
                reasons.append(('wrong', 'floor_doubled', f'{rl} emitted at two positions at t={t}'))
                break
            pos_by_tick[t] = pos

    # Repeated refusals / stuck inside wall / floating in air
    for (rl, aid), cnt in bucket['refusals'].items():
        if cnt >= 25:
            reasons.append(('wrong', 'floor_stuck_refusal', f'{rl} action {aid} refused {cnt}x'))
    in_wall_run = 0
    air_hang_run = 0
    pinned_by_predator = cell['event'] == 'predator_comes' and any(' pin ' in ln or 'pin struggle' in ln for _, ln in bucket['raw'])
    for s in full['st']:
        in_wall_run = in_wall_run + 1 if s.get('iw') else 0
        if in_wall_run >= 40:
            reasons.append(('wrong', 'floor_in_wall', f'main inside solid block >= {in_wall_run}t'))
            break
        vy = (s.get('v') or [0, 0, 0])[1]
        att = (s.get('att') or {}).get('kind', 'free')
        beh = s.get('behavior') or ''
        flying_predator = cell['body'] == 'predator' or beh.startswith('predator_')
        if not flying_predator and not pinned_by_predator and not s.get('g') and not s.get('w') and att == 'free' and abs(vy) < 1e-4:
            air_hang_run += 1
            if air_hang_run >= 40:
                reasons.append(('wrong', 'floor_air_hang', f'main suspended in air >= {air_hang_run}t'))
                break
        else:
            air_hang_run = 0

    # --- Sleep anomalies ---
    nominal_impact_t = t_ev + (8 if cell['event'] in ('strike_once', 'strike_hurt', 'strike_mate', 'strike_child', 'strike_pregnant', 'strike_stranger', 'strike_hide_return', 'cruel_then_kind', 'take_hat', 'pickup_child') else 4 if cell['event'] in ('thunder', 'kin_dies', 'peer_pushes') else 0)
    t_blow = cell.get('t_blow')
    pre_hp = pre['st'][-1].get('hp') if pre['st'] else None
    hp_drop_tick = None
    if pre_hp is not None and cell['event'] in ('strike_once', 'strike_hurt', 'strike_hide_return', 'cruel_then_kind'):
        hp_drop_tick = next((t for t, s in during['st_timed'] if s.get('hp') is not None and s.get('hp') < pre_hp - 0.1), None)
    # Prefer real HP-drop tick, then recorded exact command blow tick, else nominal offset.
    impact_t = hp_drop_tick if hp_drop_tick is not None else (t_blow if t_blow is not None else nominal_impact_t)
    if cell['event'] == 'predator_comes':
        # It is let loose ten blocks away: a sleeper answers for it only once it is within hearing.
        where = {t: s.get('p') for t, s in bucket['st'].get('predator', ())}
        impact_t = next((t for t, s in during['st_timed'] if where.get(t) and _dist(where[t], s.get('p')) <= PREDATOR_HEARD), t_end)
    post_impact = [(t, s) for t, s in during['st_timed'] if t >= impact_t]
    was_asleep = bool(pre['st']) and bool(pre['st'][-1].get('sleeping'))
    hp_drop = (pre['st'][-1].get('hp', 0) - min((s.get('hp', 999) for s in during['st']), default=0)) if pre['st'] and during['st'] else 0
    if cell['event'] == 'spray_wears_off' and was_asleep and late['st']:
        if all(s.get('sleeping') for s in late['st']):
            reasons.append(('suspicious', 'spray_never_woke', 'stayed asleep after sleep_spray wore off'))
    elif was_asleep and cell['moment'] != 'drugged_sleep' and cell['event'] in ('strike_once', 'strike_hurt', 'strike_hide_return', 'thunder', 'predator_comes', 'kin_dies', 'falls_water'):
        if cell['event'] in ('strike_once', 'strike_hurt', 'strike_hide_return') and hp_drop_tick is None and t_blow is None:
            still_asleep = 0
        else:
            still_asleep = sum(1 for _, s in post_impact[:60] if s.get('sleeping'))
        if still_asleep >= 20:
            reasons.append(('wrong', 'sleep_through_event', f'stayed asleep {still_asleep}t after impact of {cell["event"]}'))
        elif cell['event'] in ('strike_once', 'strike_hurt', 'strike_hide_return') and post_impact:
            first_faces = []
            for _, s in post_impact:
                f = s.get('face') or ''
                if f and (not first_faces or first_faces[-1] != f):
                    first_faces.append(f)
                if len(first_faces) >= 3:
                    break
            daze_seen = any(any(w in f for w in DAZE_WORDS) for f in first_faces) or any(
                any(w in p['sem'] for w in DAZE_WORDS) for p in during['pf'][:4]
            )
            if first_faces and not daze_seen and any(f in ANGRY_FACES for f in first_faces[:2]):
                reasons.append(('suspicious', 'sleep_blow_no_daze', f'woke from blow straight to {first_faces[:2]}'))
    if cell['event'] in ('strike_once', 'strike_hurt', 'predator_comes', 'kin_dies') and late['st']:
        # Only flag true wake -> re-sleep (sleeping again >= 20t AFTER first awake tick).
        wake_t = next((t for t, s in post_impact if not s.get('sleeping')), None)
        if was_asleep and wake_t is not None and any(s.get('sleeping') for t, s in post_impact if t >= wake_t + 20):
            reasons.append(('suspicious', 'resleep_after_danger', f'fell asleep again after waking during {cell["event"]}'))

    # --- Face mismatch ---
    if cell['event'] in ('strike_once', 'strike_hurt', 'strike_mate', 'strike_child', 'strike_pregnant', 'kin_dies', 'predator_comes'):
        # Only flag a positive face that begins AFTER the actor already reacted negatively (not pre-existing idle smile/smug).
        reacted_t = next((t for t, s in post_impact if (s.get('face') or '') in DISTRESS_FACES or (s.get('behavior') or '') in RETREAT_BEHAVIORS), None)
        if reacted_t is not None:
            bad_faces = [
                f for t, s in post_impact
                if t > reacted_t + 2
                and (s.get('behavior') or '') not in ('chew', 'swallow', 'meal_delight', 'take_food', 'nuzzle', 'courtship', 'tend_brood')
                for f in (s.get('face') or '',)
                if f in HARM_POSITIVE_FACES
            ]
            if bad_faces:
                reasons.append(('suspicious', 'smile_during_harm', f'positive face after reacting to {cell["event"]}: {list(dict.fromkeys(bad_faces))[:4]}'))
    if cell['event'] != 'control':
        overlap = [(t, s.get('behavior') or '', s.get('face') or '') for t, s in post_impact
                   if any(k in (s.get('behavior') or '') for k in FIGHT_BEHAVIORS) and (s.get('face') or '') in AFRAID_FACES]
        if overlap:
            _, fb, ff = overlap[0]
            reasons.append(('suspicious', 'afraid_face_over_fight', f'afraid face {ff} during {fb}'))

    # --- Control comparison ---
    ctrl_diff = 'no_control'
    changed_vs_control = False
    base_b = (pre['st'][-1].get('behavior') or '') if pre['st'] else ''
    base_f = (pre['st'][-1].get('face') or '') if pre['st'] else ''
    base_s = bool(pre['st'][-1].get('sleeping')) if pre['st'] else False
    base_p = pre['st'][-1].get('p') if pre['st'] else None
    latency, lat_kind = _first_change_tick(during, base_b, base_f, base_s, base_p, t_ev)

    if control_record is not None and cell['event'] != 'control':
        csig = control_record['sig_dur']
        diffs = []
        if set(sig_dur['behaviors']) != set(csig['behaviors']) and (sig_dur['behaviors'] or csig['behaviors']):
            added = sorted(set(sig_dur['behaviors']) - set(csig['behaviors']))[:3]
            if added:
                diffs.append(f"beh+{added}")
            else:
                diffs.append(f"beh-{sorted(set(csig['behaviors']) - set(sig_dur['behaviors']))[:3]}")
        if set(sig_dur['faces']) != set(csig['faces']) and (sig_dur['faces'] or csig['faces']):
            added = sorted(set(sig_dur['faces']) - set(csig['faces']))[:3]
            if added:
                diffs.append(f"face+{added}")
            else:
                diffs.append(f"face-{sorted(set(csig['faces']) - set(sig_dur['faces']))[:3]}")
        if set(sig_dur['pfs']) != set(csig['pfs']):
            diffs.append(f"pf+{sorted(set(sig_dur['pfs']) - set(csig['pfs']))[:3]}")
        if set(sig_dur['words']) != set(csig['words']):
            diffs.append(f"say+{sorted(set(sig_dur['words']) - set(csig['words']))[:3]}")
        if abs(sig_dur['max_disp'] - csig['max_disp']) >= 0.8:
            diffs.append(f"move={sig_dur['max_disp']}vs{csig['max_disp']}")
        if hp_drop >= 0.5:
            diffs.append(f"hp-{hp_drop:.1f}")
        changed_vs_control = bool(diffs)
        ctrl_diff = ', '.join(diffs) if diffs else 'identical_to_control'

        # Check strong event responsiveness (drugged sleepers are expected to ignore non-spray events).
        sedated = cell['moment'] == 'drugged_sleep' and cell['event'] != 'spray_wears_off'
        if cell['event'] in STRONG_EVENTS and not diffs and not sedated:
            reasons.append(('wrong', 'no_response_vs_control', f'no behavioral change vs control on {cell["event"]}'))
        elif cell['event'] in STRONG_EVENTS and diffs and not sedated:
            # Check if ONLY HP changed (i.e. took damage but zero behavioral/face/word/move reaction!)
            if all(d.startswith('hp-') for d in diffs):
                in_water_or_bleed = cell['moment'] in ('swimming', 'badly_hurt') or any(b in ('water_impact', 'water_struggle') for b in sig_pre['behaviors'] + sig_dur['behaviors'])
                if not in_water_or_bleed:
                    reasons.append(('wrong', 'damage_only_no_reaction', f'took {hp_drop:.1f} dmg with no AI response vs control'))
            elif latency is not None and latency > 100 and cell['event'] in ('strike_once', 'strike_hurt', 'thunder', 'falls_water', 'kin_dies'):
                reasons.append(('suspicious', 'slow_response', f'first reaction took {latency}t ({lat_kind})'))
    elif cell['event'] in STRONG_EVENTS:
        # No control available: fallback check on whether anything happened
        if not sig_dur['pfs'] and not sig_dur['words'] and sig_dur['max_disp'] < 0.8 and len(set(sig_dur['faces'])) <= 1:
            reasons.append(('suspicious', 'flat_response_no_ctrl', 'no reaction without control baseline'))

    # --- Recovery after transient event ---
    if cell['event'] in TRANSIENT_EVENTS and late['st'] and t_end - t_ev >= 400:
        late_threat = any(b in RETREAT_BEHAVIORS for b in sig_late['behaviors']) or any(f in AFRAID_FACES for f in sig_late['faces'])
        if cell['event'] in ('strike_once', 'thunder', 'person_go_away', 'peer_pushes') and cell['moment'] != 'mourning' and late_threat and not any(b in CALM_BEHAVIORS for b in sig_late['behaviors']):
            reasons.append(('suspicious', 'no_recovery', f'still distressed at end: beh={sig_late["behaviors"][-2:]} face={sig_late["faces"][-2:]}'))
        if cell['event'] in ('strike_once', 'kin_dies') and cell['moment'] != 'in_labour' and base_f not in DISTRESS_FACES and len(sig_dur['behaviors']) >= 2 and latency is not None:
            # Flag only true shock -> snap-back to calm that stays calm >= 40t (ignore transient neutral frames).
            distress_t = next((t for t, s in post_impact if (s.get('face') or '') in DISTRESS_FACES or (s.get('behavior') or '') in RETREAT_BEHAVIORS), None)
            if distress_t is not None:
                calm_t = next((t for t, s in post_impact if t > distress_t and t <= distress_t + 4 and (s.get('behavior') or '') == base_b and (s.get('face') or '') == base_f), None)
                if calm_t is not None and not any((s.get('face') or '') in DISTRESS_FACES or (s.get('behavior') or '') in RETREAT_BEHAVIORS for t, s in post_impact if calm_t <= t <= calm_t + 40):
                    reasons.append(('suspicious', 'instant_recovery', f'snapped back to {base_b}/{base_f} in {calm_t - distress_t}t'))

    # --- Interrupted moment resumed or visibly ended ---
    if moment_ok and cell['event'] in TRANSIENT_EVENTS and base_b and base_b not in ('idle', 'wander', 'stroll') and changed_vs_control:
        resumed = base_b in sig_late['behaviors']
        ended_visibly = any(any(k in e['msg'] for k in ('end', 'give_up', 'cancel', 'abort', 'interrupt', 'left', 'over', 'finish', 'grief', 'mourn')) for e in during['ev'] + late['ev'])
        if not resumed and not ended_visibly and sig_late['behaviors'] and all(b in ('idle', 'wander') for b in sig_late['behaviors']):
            reasons.append(('suspicious', 'moment_dropped_silently', f'interrupted {base_b}, neither resumed nor logged end'))

    # --- External behaviour_rules.py hits (deduplicated against own reasons by canonical family) ---
    # Reasons with <80% audited precision go into `hints` and NEVER turn a cell suspicious/wrong.
    hints = []
    own_families = {reason_family(code) for _, code, _ in reasons}
    rule_kept = []
    rule_deduped = 0
    rule_hints = 0
    if rules_hits:
        raw_rule_counts = Counter(
            str(h.get('rule', '')) for h in rules_hits
            if h.get('tier', 'rule') != 'hint'
            and not (isinstance(h.get('tick'), (int, float)) and not (cell['t_start'] <= h['tick'] <= t_end))
        )
        for hit in rules_hits:
            ht = hit.get('tick')
            if isinstance(ht, (int, float)) and not (cell['t_start'] <= ht <= t_end):
                continue
            tier = hit.get('tier', 'rule')
            rule = str(hit.get('rule', 'unknown'))
            ev_raw = hit.get('evidence', '')
            ev_str = '; '.join(str(x) for x in ev_raw) if isinstance(ev_raw, list) else str(ev_raw)
            code = 'rule_' + rule
            if tier == 'hint':
                rule_hints += 1
                hints.append(('hint', code, ev_str[:80]))
                continue
            # Reuse harness hazard exemptions for imported rules.
            if rule == 'fate_fail':
                if (cell['moment'] == 'badly_hurt'
                        or cell['event'] in ('falls_water', 'predator_comes')
                        or (cell['moment'] == 'swimming' and not is_aqua_body and cell['body'] != 'predator')
                        or _is_harmless_drown_fate(ev_str, has_any_death)):
                    rule_deduped += 1
                    continue
            if rule == 'floating_body' and (cell['body'] == 'predator' or pinned_by_predator):
                rule_deduped += 1
                continue
            if rule == 'supine_drift' and cell['event'] == 'peer_pushes':
                rule_deduped += 1
                continue
            if rule == 'orphan_unsafe' and cell['body'] == 'baby' and (cell['event'] == 'falls_water' or cell['moment'] == 'swimming'):
                rule_deduped += 1
                continue
            # Gate high-noise churn/progress rules on this cell's own actors exceeding the control count.
            if rule in CONTROL_GATED_RULES:
                if not _hit_matches_cell_actors(ev_str, cell.get('roles')):
                    rule_deduped += 1
                    continue
                if control_record is not None and cell['event'] != 'control':
                    if raw_rule_counts[rule] <= _rule_count(control_record, rule):
                        rule_deduped += 1
                        continue
            sev = hit.get('severity', 'med')
            if code in HINT_ONLY_CODES or _is_borderline_face_clip(code, ev_str):
                rule_hints += 1
                hints.append(('hint', code, ev_str[:80]))
                rule_kept.append({'rule': rule, 'family': reason_family(rule), 'severity': 'hint', 'tick': ht, 'call_site': hit.get('call_site', ''), 'evidence': ev_str[:120]})
                continue
            fam = reason_family(rule)
            if fam in own_families:
                rule_deduped += 1
                continue
            mapped = 'wrong' if sev in ('high', 'error', 'wrong') else 'suspicious'
            reasons.append((mapped, code, ev_str[:80]))
            own_families.add(fam)
            rule_kept.append({'rule': rule, 'family': fam, 'severity': sev, 'tick': ht, 'call_site': hit.get('call_site', ''), 'evidence': ev_str[:120]})

    if any(sev == 'wrong' for sev, _, _ in reasons):
        verdict = 'wrong'
    elif reasons:
        verdict = 'suspicious'
    else:
        verdict = 'ok'

    gap_kinds = sorted({reason_family(code) for _, code, _ in reasons})
    primary_site = sig_dur['call_sites'][0] if sig_dur['call_sites'] else (rule_kept[0]['call_site'] if rule_kept else '')
    return {
        **cell,
        'cell': cell['id'],
        'verdict': verdict,
        'setup_ok': moment_ok,
        'ready_ok': bool(cell.get('ready_ok', moment_ok)),
        't_blow': t_blow,
        't_hp_drop': hp_drop_tick,
        'reasons': reasons,
        'hints': hints,
        'gap_kinds': gap_kinds,
        'rule_hits': rule_kept,
        'rule_deduped': rule_deduped,
        'rule_hints': rule_hints,
        'call_site': primary_site,
        'sig_pre': sig_pre,
        'sig_dur': sig_dur,
        'sig_late': sig_late,
        'latency': latency,
        'changed_vs_control': changed_vs_control,
        'ctrl_diff': ctrl_diff,
        'story': _format_story(cell, verdict, reasons, sig_dur, sig_pre, latency, ctrl_diff, hints=hints),
    }


def _response_strength(rec):
    """Heuristic ordinal strength score for cohort comparisons ONLY (no per-cell pass threshold)."""
    if rec is None:
        return 0.0
    sig = rec['sig_dur']
    score = 0.0
    if rec.get('changed_vs_control'):
        score += 1.0
    if any(f in DISTRESS_FACES or f in ANGRY_FACES for f in sig['faces']):
        score += 1.0
    if any(b in RETREAT_BEHAVIORS or 'protect' in b or 'puff' in b for b in sig['behaviors']):
        score += 1.0
    if sig['words']:
        score += 0.5
    if sig['pfs']:
        score += 0.5
    if sig['max_disp'] >= 1.5:
        score += 0.5
    return score


def _protective(rec):
    if rec is None:
        return False
    sig = rec['sig_dur']
    return (any('protect' in p or 'puff' in p for p in sig['pfs'])
            or any('protect' in w or 'puff' in w for w in sig['words'])
            or any('protect' in b or 'puff' in b for b in sig['behaviors']))


def _fled(rec):
    if rec is None:
        return False
    sig = rec['sig_dur']
    return any(b in ('threat_retreat', 'threat_hide', 'flee') for b in sig['behaviors']) and sig['max_disp'] >= 6.0


def compare_cohorts(records):
    """Evaluate cross-cell relational rules (bold vs timid, kin vs stranger, pregnant vs other, aquatic vs land)."""
    findings = []
    by_key = {(r['moment'], r['event'], r['body']): r for r in records}

    # 1. Bold vs Timid must not all answer alike
    bt_same = bt_diff = 0
    bt_examples = []
    for (m, e, b), r_bold in by_key.items():
        if e == 'control' or not b.startswith('bold_'):
            continue
        twin = b.replace('bold_', 'timid_', 1)
        r_timid = by_key.get((m, e, twin))
        if not r_timid:
            continue
        s1 = (tuple(r_bold['sig_dur']['faces'][:3]), tuple(r_bold['sig_dur']['behaviors'][:3]), tuple(r_bold['sig_dur']['words'][:3]))
        s2 = (tuple(r_timid['sig_dur']['faces'][:3]), tuple(r_timid['sig_dur']['behaviors'][:3]), tuple(r_timid['sig_dur']['words'][:3]))
        if s1 == s2:
            bt_same += 1
            bt_examples.append(f'{m}x{e}')
        else:
            bt_diff += 1
    if bt_same + bt_diff > 0 and bt_same == bt_same + bt_diff:
        findings.append({'kind': 'bold_timid_same', 'severity': 'wrong', 'detail': f'all {bt_same} bold/timid pairs gave identical answers: {bt_examples[:5]}'})
    elif bt_same > bt_diff and bt_same >= 3:
        findings.append({'kind': 'bold_timid_mostly_same', 'severity': 'suspicious', 'detail': f'{bt_same}/{bt_same + bt_diff} bold/timid pairs identical: {bt_examples[:5]}'})

    # 2. Struck kin must matter more than struck stranger; pregnant mother more than others
    kin_weak = []
    preg_weak = []
    for (m, e, b), r in by_key.items():
        if e in ('strike_mate', 'strike_child'):
            stranger = by_key.get((m, 'strike_stranger', b))
            if b.startswith('bold_') and _fled(r) and not _protective(r):
                kin_weak.append(f'{m}x{e}({b}): bold fled {r["sig_dur"]["max_disp"]}b without protecting')
            elif stranger and _response_strength(r) < _response_strength(stranger):
                kin_weak.append(f'{m}x{e}({b}): {_response_strength(r)} < stranger {_response_strength(stranger)}')
        if e == 'strike_pregnant':
            if b.startswith('bold_') and _fled(r) and not _protective(r):
                preg_weak.append(f'{m}x{e}({b}): bold fled {r["sig_dur"]["max_disp"]}b from pregnant mate')
            else:
                for other_e in ('strike_mate', 'strike_stranger'):
                    other = by_key.get((m, other_e, b))
                    if other and _response_strength(r) < _response_strength(other):
                        preg_weak.append(f'{m}x{e}({b}): {_response_strength(r)} < {other_e} {_response_strength(other)}')
    if kin_weak:
        findings.append({'kind': 'kin_underweighted', 'severity': 'wrong', 'detail': '; '.join(kin_weak[:8])})
    if preg_weak:
        findings.append({'kind': 'pregnant_underweighted', 'severity': 'wrong', 'detail': '; '.join(preg_weak[:8])})

    # 3. Aquatic must have an answer wherever land has one
    aqua_gaps = []
    by_event = defaultdict(list)
    for r in records:
        if r['event'] == 'control':
            continue
        by_event[r['event']].append(r)
    for ev, rows in by_event.items():
        land = [r for r in rows if r['body'] in ('bold_kind', 'timid_kind', 'bold_mean', 'timid_mean')]
        aqua = [r for r in rows if r['body'].startswith('aquatic')]
        if land and aqua:
            land_answered = sum(1 for r in land if r.get('changed_vs_control') or _response_strength(r) >= 1.5)
            aqua_answered = sum(1 for r in aqua if r.get('changed_vs_control') or _response_strength(r) >= 1.5)
            if land_answered > 0 and aqua_answered == 0:
                aqua_gaps.append(f'{ev}: land {land_answered}/{len(land)} vs aquatic 0/{len(aqua)}')
    if aqua_gaps:
        findings.append({'kind': 'aquatic_parity_gap', 'severity': 'wrong', 'detail': '; '.join(aqua_gaps[:8])})

    return findings


def _format_story(cell, verdict, reasons, sig_dur, sig_pre, latency, ctrl_diff, hints=()):
    reason_str = ', '.join(f'{code}({detail})' for _, code, detail in reasons[:3]) or 'none'
    hint_str = f' | hints={",".join(c for _, c, _ in hints[:2])}' if hints else ''
    beh_str = ' -> '.join(sig_dur['behaviors'][:5]) or 'none'
    face_str = ' -> '.join(sig_dur['faces'][:6]) or 'none'
    words_str = ', '.join(sig_dur['words'][:5]) or 'silent'
    sites_str = ', '.join(sig_dur['call_sites'][:3]) or 'none'
    rerun = (f'python scripts/event_matrix.py --cell {cell["id"]} '
             f'--moment {cell["moment"]} --event {cell["event"]} --body {cell["body"]} --seed {cell["seed"]}')
    return [
        f'[{cell["id"]}] {cell["moment"]} x {cell["event"]} x {cell["body"]} (seed={cell["seed"]}) — {verdict.upper()} [{reason_str}]{hint_str}',
        f'  Did: pre={sig_pre["behaviors"][-2:]} | during={beh_str} (move={sig_dur["max_disp"]}b, lat={latency}t)',
        f'  Face: {face_str} | sleep={sig_pre["sleep_any"]}->{sig_dur["sleep_any"]}',
        f'  Words: {words_str} | vs_ctrl: {ctrl_diff}',
        f'  Site: {sites_str} | Rerun: {rerun}',
    ]


def _load_nonok_log_text(logs_roots, cell):
    cid = cell.get('cell') or cell.get('id')
    if not cid or not logs_roots:
        return ''
    name_prefix = f'{cid}_{cell.get("moment")}_{cell.get("event")}.log'
    for root in logs_roots:
        p = Path(root) / name_prefix
        if p.is_file():
            return p.read_text(encoding='utf-8', errors='replace')
    return ''


def rescore_record(rec, control_record=None, logs_roots=()):
    """Re-apply the repaired r3 judge rules to a stored cell record (same verdict rules for before/after)."""
    new_reasons = []
    new_hints = list(rec.get('hints', ()))
    new_rule_hits = []
    t_ev = rec.get('t_event', 0)
    event = rec.get('event')
    moment = rec.get('moment')
    body = str(rec.get('body', ''))
    is_aqua_body = body.startswith('aquatic')
    log_text = _load_nonok_log_text(logs_roots, rec)
    has_death = bool(DEATH_RE.search(log_text)) if log_text else False
    lightning_kill = bool(LIGHTNING_KILL_RE.search(log_text)) if log_text else False

    rh_by_code = defaultdict(list)
    for rh in rec.get('rule_hits', ()):
        rh_by_code['rule_' + str(rh.get('rule', ''))].append(rh)

    # Track raw control counts BEFORE demotion/dedup for churn & stutter_rub gating.
    ctrl_raw = {}
    if control_record is not None and event != 'control':
        for rname in CONTROL_GATED_RULES:
            ctrl_raw[rname] = _rule_count(control_record, rname)

    for sev, code, detail in rec.get('reasons', ()):
        detail_s = str(detail)
        # 1. floor_doubled only counts from t_event onward.
        if code == 'floor_doubled':
            m = TICK_IN_DETAIL_RE.search(detail_s)
            if m and int(m.group(1)) < t_ev:
                continue
        # 2. drugged_sleep sedated sleepers are expected to ignore non-spray events.
        if code == 'no_response_vs_control' and moment == 'drugged_sleep' and event != 'spray_wears_off':
            continue
        # 3. thunder direct lightningBolt kills and predator_comes non-main kin kills are expected hazards.
        if code == 'floor_death':
            if event == 'thunder' and lightning_kill:
                continue
            if event == 'predator_comes' and not detail_s.startswith('main '):
                continue
        # 4. Harmless non-fatal drown fate lines (0 deaths in cell log).
        if code == 'rule_fate_fail':
            ev_full = (rh_by_code[code][0]['evidence'] if rh_by_code.get(code) else detail_s)
            harmless_rescore = (
                _is_harmless_drown_fate(ev_full, has_death)
                or (log_text and 'fate drown' in ev_full and not has_death
                    and 'damage cause=drown' in log_text and 'remilia' not in ev_full)
            )
            if harmless_rescore:
                continue
        # 5. Hazard exemptions for imported rules.
        if code == 'rule_supine_drift' and event == 'peer_pushes':
            continue
        if code == 'rule_orphan_unsafe' and body == 'baby' and (event == 'falls_water' or moment == 'swimming'):
            continue
        # 6. Control-gate high-noise churn/progress rules.
        if code.startswith('rule_') and code[5:] in CONTROL_GATED_RULES:
            rname = code[5:]
            ev_full = (rh_by_code[code][0]['evidence'] if rh_by_code.get(code) else detail_s)
            if not _hit_matches_cell_actors(ev_full, rec.get('roles')):
                continue
            if control_record is not None and event != 'control' and ctrl_raw.get(rname, 0) >= 1:
                continue
        # 7. Demote <80% precision reasons and borderline happy/look_around to hints (never verdicts).
        ev_check = (rh_by_code[code][0]['evidence'] if rh_by_code.get(code) else detail_s)
        if code in HINT_ONLY_CODES or _is_borderline_face_clip(code, ev_check):
            new_hints.append(['hint', code, detail_s])
            for rh in rh_by_code.get(code, ()):
                new_rule_hits.append({**rh, 'severity': 'hint'})
            continue
        new_reasons.append([sev, code, detail_s])
        for rh in rh_by_code.get(code, ()):
            new_rule_hits.append(rh)

    # Deduplicate hints preserving order.
    dedup_hints = []
    seen_h = set()
    for h in new_hints:
        hk = tuple(h[:3])
        if hk not in seen_h:
            seen_h.add(hk)
            dedup_hints.append(list(h))

    if any(sev == 'wrong' for sev, _, _ in new_reasons):
        verdict = 'wrong'
    elif new_reasons:
        verdict = 'suspicious'
    else:
        verdict = 'ok'

    gap_kinds = sorted({reason_family(code) for _, code, _ in new_reasons})
    sig_pre = rec.get('sig_pre') or {'behaviors': [], 'faces': [], 'pfs': [], 'words': [], 'max_disp': 0.0, 'sleep_any': False, 'call_sites': []}
    sig_dur = rec.get('sig_dur') or {'behaviors': [], 'faces': [], 'pfs': [], 'words': [], 'max_disp': 0.0, 'sleep_any': False, 'call_sites': []}
    return {
        **rec,
        'cell': rec.get('cell') or rec.get('id'),
        'verdict': verdict,
        'reasons': new_reasons,
        'hints': dedup_hints,
        'gap_kinds': gap_kinds,
        'rule_hits': new_rule_hits,
        'rule_hints': len(dedup_hints),
        'story': _format_story(rec, verdict, new_reasons, sig_dur, sig_pre, rec.get('latency'), rec.get('ctrl_diff', 'no_control'), hints=dedup_hints),
    }


def rescore_matrix(data, logs_roots=()):
    """Re-judge an entire stored matrix_results.json payload with the r3 judge rules."""
    cells = data.get('cells', [])
    controls_map = {(c['moment'], c['body'], c['seed']): c for c in cells if c.get('event') == 'control'}
    out = [rescore_record(c, None if c.get('event') == 'control' else controls_map.get((c['moment'], c['body'], c['seed'])), logs_roots=logs_roots) for c in cells]
    return out


def build_table(records, moments, events):
    """Build Moments x Events table collapsing multiple bodies to the worst verdict."""
    rank = {'ok': 0, 'suspicious': 1, 'wrong': 2}
    grid = {}
    for r in records:
        if r['event'] == 'control':
            continue
        key = (r['moment'], r['event'])
        cur = grid.get(key)
        if cur is None or rank[r['verdict']] > rank[cur]:
            grid[key] = r['verdict']
    lines = []
    hdr = ['moment \\ event'] + [e[:10] for e in events]
    lines.append(' | '.join(hdr))
    lines.append(' | '.join(['---'] * len(hdr)))
    abbr = {'ok': 'OK', 'suspicious': 'SUSP', 'wrong': 'WRONG'}
    for m in moments:
        row = [m] + [abbr.get(grid.get((m, e)), '-') for e in events]
        lines.append(' | '.join(row))
    return '\n'.join(lines)


def compare_reports(old_path, new_path):
    """Diff two matrix JSON reports by (moment, event, body), emitting night_watch-compatible JSON."""
    old_data = json.loads(Path(old_path).read_text(encoding='utf-8'))
    new_data = json.loads(Path(new_path).read_text(encoding='utf-8'))
    old_ev = [c for c in old_data['cells'] if c.get('event') != 'control']
    new_ev = [c for c in new_data['cells'] if c.get('event') != 'control']
    old_total, old_kinds = summarize_by_kind(old_ev)
    new_total, new_kinds = summarize_by_kind(new_ev)
    by_kind = {}
    for k in sorted(set(old_kinds) | set(new_kinds)):
        ov, nv = old_kinds.get(k, 0), new_kinds.get(k, 0)
        by_kind[k] = {'old': ov, 'new': nv, 'delta': nv - ov}

    old_map = {(c['moment'], c['event'], c['body']): c for c in old_data['cells']}
    new_map = {(c['moment'], c['event'], c['body']): c for c in new_data['cells']}
    improved, regressed, turned_ok, turned_bad, same = [], [], [], [], 0
    setup_changed_diff = {}
    rank = {'ok': 0, 'suspicious': 1, 'wrong': 2}
    for key in sorted(set(old_map) & set(new_map)):
        oc, nc = old_map[key], new_map[key]
        o, n = oc['verdict'], nc['verdict']
        if key[0] in SETUP_CHANGED_MOMENTS and key[1] != 'control':
            cls = setup_changed_diff.setdefault(key[0], {'old_non_ok': 0, 'new_non_ok': 0, 'cells': 0})
            cls['cells'] += 1
            cls['old_non_ok'] += 1 if o != 'ok' else 0
            cls['new_non_ok'] += 1 if n != 'ok' else 0
        entry = {
            'cell': nc.get('cell') or nc.get('id'),
            'moment': key[0], 'event': key[1], 'body': key[2],
            'seed': nc.get('seed'),
            'old_verdict': o, 'new_verdict': n,
            'old_kinds': oc.get('gap_kinds') or sorted({reason_family(cd) for _, cd, _ in oc.get('reasons', ())}),
            'new_kinds': nc.get('gap_kinds') or sorted({reason_family(cd) for _, cd, _ in nc.get('reasons', ())}),
            'old_reasons': [r[1] for r in oc.get('reasons', ())],
            'new_reasons': [r[1] for r in nc.get('reasons', ())],
        }
        if rank[n] < rank[o]:
            improved.append(f'{key}: {o} -> {n}')
            if n == 'ok':
                turned_ok.append(entry)
        elif rank[n] > rank[o]:
            regressed.append(f'{key}: {o} -> {n}')
            if o == 'ok' or rank[n] > rank[o]:
                turned_bad.append(entry)
        else:
            same += 1
    return {
        'schema': 1,
        'judge_version': new_data.get('judge_version', 3),
        'old': old_data.get('commit'),
        'new': new_data.get('commit'),
        'old_commit': old_data.get('commit'),
        'new_commit': new_data.get('commit'),
        'old_total_gaps': old_total,
        'new_total_gaps': new_total,
        'delta_total_gaps': new_total - old_total,
        'by_kind': by_kind,
        'setup_changed_classes': dict(sorted(setup_changed_diff.items())),
        'same': same,
        'turned_ok': turned_ok,
        'turned_bad': turned_bad,
        'improved': improved,
        'regressed': regressed,
    }
