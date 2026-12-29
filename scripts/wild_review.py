#!/usr/bin/env python
"""Judge acts, floats, sinks and twitches in real-terrain logs (and demo subtitles).

Usage:
    <py> scripts/wild_review.py <log or folder>... [--out-dir DIR] [--max-strip-kinds N] [--no-strips] [--eval-verdicts]

Reuses `life_census.py`, `life_record.py`, `behaviour_rules.py`, `demo_digest.py`, `film_stages.py`, `timeline.py`,
and `preview.py` + `scripts/render_preview_strip.cjs` for offline 4-8-frame pose strips (no game, no film).
Outputs `index.html`, `summary.md` (<=60 lines), `report.json`, and `strips/*.png` under
`F:/yukkuri/.local/previews/wild-review/` (or `--out-dir`). Report-only: never gates and never registers in inbox.
"""
from __future__ import annotations

import argparse
from bisect import bisect_left, bisect_right
from collections import Counter, defaultdict
import html
import json
import math
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
from typing import Any

from PIL import Image, ImageDraw, ImageOps

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import behaviour_rules as br
import demo_digest as dd
import film_stages as fs
import life_census as lc
import life_record as lr
import preview
import timeline

E = html.escape

SHARED_ROOT = preview.SHARED
DEFAULT_OUT = SHARED_ROOT / '.local/previews/wild-review'
DEFAULT_VERDICTS = SHARED_ROOT / '.local/reports/verdicts.jsonl'
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
PRES_DIR = ASSETS / 'yukkuri_presentation'
PROPS_DIR = ASSETS / 'yukkuri_props'

# New rules filling holes not covered by behaviour_rules.py (all range-based, no exception lists).
NEW_RULES = {
    'missing_partner_answer': dict(
        severity='med',
        summary='Partner within hearing/sight range gave no reaction (face/clip/speech/event/move) to an addressed pair act.',
    ),
    'turned_away': dict(
        severity='med',
        summary='Sustained facing away (100-180 deg) from addressed partner at 0.35-10m, or abrupt snap turn (>=105 deg in <=15t) near another body.',
    ),
    'contact_without_target': dict(
        severity='high',
        summary='Clip contact marker (or offensive strike/ram action) fired with no target within reach and no confirming contact event.',
    ),
    'line_mismatch': dict(
        severity='med',
        summary='Spoken line or selected row contradicts semantic/face polarity, setting rules (greeting-shy, airborne fear), or present referents.',
    ),
    'missing_end': dict(
        severity='med',
        summary='Act (drive/pair/multi-step) never recorded an explicit end, completion, abort, or clean transition before its horizon.',
    ),
    'floats': dict(
        severity='high',
        summary='Standing body (on ground, free, not in water, no hop/seat) whose lowest drawn skin point stays >1/16 block over ground longer than a landing.',
    ),
    'sinks': dict(
        severity='high',
        summary='Standing body whose lowest drawn skin point sinks below ground deeper than squash explains.',
    ),
    'twitches': dict(
        severity='high',
        summary='Look (yaw/head yaw/pitch/lean) or position reverses direction >=4 times within 1s beyond a small threshold while no clip/performance asks for shaking.',
    ),
}

CONTACT_MARKERS = frozenset((
    'contact', 'bite_contact', 'impact', 'grab', 'grip', 'pass', 'bite', 'pick', 'hook_contact', 'tug_peak',
))
OFFENSIVE_ACTIONS = frozenset(('lunge_ram', 'ram', 'bite', 'predator_bite', 'predator_dive', 'swipe', 'sumo_shove', 'swat'))
CONFIRM_EVENT_RE = re.compile(
    r'\b(?:struck|hit|damage|wound|bite|bitten|swat|impact|knock|push(?:ed)?|shove|feed handed|'
    r'picked up|carry pickup|carried|grab(?:bed)?|take(?:n)?|stored|swallowed|nuzzle|groomed|'
    r'courtship contact|sumo completed|contest (?:puff|begin|end)|refused|blocked|contact|hug)\b',
    re.I,
)
CAUSE_EVENT_RE = re.compile(
    r'\b(?:struck|damage|wound|died|dying|death|birth|born|threat|attack|human|person|attitude|'
    r'water|drown|rain|thunder|storm|cold|freeze|hungry|starv|toilet|leak|wet|scold|punish|'
    r'lost|missing|separation|reunion|found|orphan|corpse|stench|greet|puff|contest|sumo|'
    r'courtship|feed|beg|ask|offer|play|toy|pad|notice|saw|heard|shout|alert|alarm|flee|chase|'
    r'drive evaluated|inWall|sleep|woken|home)\b',
    re.I,
)
PARTNER_KV_RE = re.compile(
    r'\b(target|partner|child|mother|father|victim|attacker|prey|from|to|peer|subject|who|by|owner|person|host|mate|other|accuser|bumped|touched)=([0-9a-f-]{36})',
    re.I,
)
_KEY_TOK = r'(?:[^\s{]|\{[^}]*\})+'
DRIVE_EVAL_RE = re.compile(rf'drive evaluated\b[^\n]*?\bfrom=({_KEY_TOK})\s+to=({_KEY_TOK})(?:\s+top=\[(.*?)\])?')
DRIVE_END_RE = re.compile(rf'drive ended\b[^\n]*?\bkey=({_KEY_TOK})\s+reason=(\S+)\s+held=(\d+)')
DRIVE_DECLINED_RE = re.compile(rf'drive declined\b[^\n]*?\bkey=({_KEY_TOK})\s+refused=(\S+)')
SPEECH_LINE_RE = re.compile(
    r'\bline\s+event=(\S+)\s+line=(\S+)\s+key=(\S+)\s+until=(\d+)(?:\s+voiceTier=(\S+))?(?:\s+shown=(.*))?$'
)
PLAY_RE = re.compile(
    r'^play\s+semantic=(\S+)\s+row=(\S+)(?:\s+face=(\S+))?(?:\s+tone=(\S+))?(?:\s+line=(\S*))?\s+shown=(true|false)'
)
DRIVE_WHY_RE = re.compile(r'\bwhy=([^\s]+)')

# Range thresholds (no hardcoded scene exception lists).
CAUSE_LOOKBACK_MIN, CAUSE_LOOKBACK_MAX = 0, 60
ANSWER_LOOKAHEAD_MIN, ANSWER_LOOKAHEAD_MAX = 60, 240
ANSWER_DIST_NORMAL, ANSWER_DIST_CALL = 12.0, 24.0
TURNED_DIST_MIN, TURNED_DIST_MAX = 0.35, 10.0
TURNED_DEG_MIN = 100.0
TURNED_HOLD_TICKS = 20
SNAP_TURN_DEG = 105.0
SNAP_TURN_WINDOW = dd.FACING_WINDOW  # 15 ticks (0.75s)
SNAP_TURN_NEAR = dd.FACING_NEAR      # 2.0 blocks
CONTACT_PRE_TICKS, CONTACT_POST_TICKS = 8, 14
CONTACT_REACH_SLACK = 1.2
CONTACT_REACH_MIN, CONTACT_REACH_MAX = 1.5, 3.2
TAIL_GRACE_TICKS = 100
DRIVE_HORIZON_TICKS = 600
DRIVE_SLICE_MAX_TICKS = 4800
PAIR_HORIZON_SHORT = 160
PAIR_HORIZON_LONG = 600
ROW_HORIZON_MIN, ROW_HORIZON_MAX = 60, 260
BROKEN_OUTCOMES = frozenset({'FAILED', 'REFUSED', 'INTERRUPTED', 'BLOCKED', 'NO_PATH', 'NO_PROGRESS', 'EXHAUSTED', 'NO_ROOM', 'CANCELLED', 'TIMEOUT'})
HARD_FAIL_REASONS = frozenset({
    'FAILED', 'REFUSED', 'BLOCKED', 'NO_PATH', 'NO_PROGRESS', 'EXHAUSTED',
    'NO_ROOM', 'CANCELLED', 'TIMEOUT', 'TOO_FAR', 'NO_NEARER',
})
BENIGN_STOP_PREFIXES = (
    'done', 'switched', 'drive_switch', 'goal_stop', 'social_stop', 'daily_stop',
    'groom_ended', 'tether_ended', 'set_down_stopped', 'family_call_ended',
    'parent_done', 'flight_departing', 'replaced', 'reached', 'owner_inactive',
    'owner_active', 'owner_dropped', 'ineligible', 'approach_ended', 'urgent',
    'danger', 'hurt', 'flee', 'death', 'long_running', 'cleared', 'declined',
)
RESTART_LOOP_WINDOW = 300
RESTART_LOOP_MIN = 3
SEVERE_WEIGHT = {'high': 3.0, 'med': 1.5, 'low': 0.5, 'hint': 0.0}

# Pose-rule thresholds (derived from client YukkuriRenderer / LookUp / OscillationTracker constants).
FLOAT_GAP_BLOCKS = 1.0 / 16.0
SINK_DEPTH_BLOCKS = 1.0 / 16.0
FLOAT_SINK_MIN_TICKS = 16
LOOKUP_MOST_DEG = 26.0
LOOKUP_FROM_DEG = 13.0
LOOKUP_FULL_DEG = 30.0
LOOKUP_EASE = 0.28
TWITCH_WINDOW_TICKS = 20
TWITCH_MIN_REVERSALS = 4
TWITCH_MIN_DEG = 2.0
TWITCH_MIN_POS = 0.03
TWITCH_MAX_GAP_TICKS = 5
TWITCH_DEDUP_TICKS = 40
FLOAT_DEDUP_TICKS = 200
NON_STANDING_CLIPS = frozenset((
    'hop', 'hop_leg', 'hat_hop_up', 'joy_hop', 'predator_fly', 'predator_dive', 'predator_swoop',
    'water_plunge', 'boat_be_carried', 'be_cradled', 'supine', 'supine_struggle', 'supine_dazed',
    'death', 'dying',
))
NON_STANDING_ACTS = frozenset(('hop', 'launch', 'flight', 'pinned'))
SHAKE_CLIP_TOKENS = (
    'tremble', 'shiver', 'chew', 'nod', 'shake', 'seize_tremble', 'struggle', 'flail',
    'cough', 'gasp', 'vibrate', 'peck', 'eat', 'nuzzle', 'cheek_rub', 'lick', 'rump_dance', 'bob_lunge',
)
SHAKE_BEHAVIORS = frozenset(('eat', 'chew', 'family_chew', 'nuzzle', 'groom', 'sing', 'dance', 'slide_down'))


def _reason_head(reason: str) -> str:
    return (reason or '').strip().split('@', 1)[0].split(':', 1)[0].upper()


def _is_hard_fail(reason: str) -> bool:
    return _reason_head(reason) in HARD_FAIL_REASONS


def _is_benign_stop(reason: str) -> bool:
    r = (reason or '').strip().lower()
    if not r:
        return False
    base = r.split('@', 1)[0].split(':', 1)[0]
    return base in BENIGN_STOP_PREFIXES

# Setting-card polarity clues for line_mismatch (compact semantic tags, not scene names).
JOY_LINE_RE = re.compile(r'(?:^|_)(?:glad|happy|joy|love|thanks|thank|grateful|play|fun|won|win|proud|delight|welcome|praise|sukkiri|cheer)(?:_|$)')
NEG_LINE_RE = re.compile(r'(?:^|_)(?:cry|wail|sob|sad|grief|mourn|afraid|fear|scared|terror|hurt|pain|dying|dead|loss|lost|alone|hungry|starv|complain|sulk|angry|rage|flee|panic|help|plea|refuse)(?:_|$)')
AIR_FEAR_ZH_RE = re.compile(r'(?:害怕|好怕|吓死|掉下去|摔死|摔疼|恐高|救命|不敢看|不要掉|好高)')
SHY_GREET_ZH_RE = re.compile(r'(?:害羞|怪不好意思|怪羞)')
CHILD_REFERENT_RE = re.compile(r'(?:^|_)(?:child|baby|newborn|kid|young)(?:_|$)')
CHILD_ABSENT_OK_RE = re.compile(r'(?:lost|missing|search|wait|call|bereave|gone|died|dead|mourn|grief|left|far|alone|empty|born|birth|conceive)')
HUMAN_REFERENT_RE = re.compile(r'(?:^|_)(?:owner|human|stray_ask|addr_human|take_it_easy_angry|person_slip)(?:_|$)')
FOOD_REFERENT_RE = re.compile(r'(?:^|_)(?:eat|food|meal|hungry|taste|yummy|bitter|spicy|sweet|mash|bite|share|bowl|swallow|graze)(?:_|$)')
FOOD_OK_RE = re.compile(r'(?:hungry|starv|want|ask|beg|find|search|where|no_food|empty|gave_up)')

# Item -> nearest prop mesh filename (stem under yukkuri_props/) for mouth-held visualization.
ITEM_PROP_MAP = {
    'apple': 'apple',
    'bread': 'bread',
    'carrot': 'carrot',
    'sweet_berries': 'sweet_berries',
    'brown_mushroom': 'brown_mushroom',
    'red_mushroom': 'red_mushroom',
    'short_grass': 'grass_tuft',
    'fern': 'grass_tuft',
    'wheat': 'grass_tuft',
    'paper': 'newspaper_stack',
    'stick': 'stick',
    'amethyst_shard': 'amethyst_shard',
    'orange_juice': 'orange_juice',
}

_PRES_CACHE: dict[str, Any] | None = None
_MARKERS_CACHE: dict[str, dict[str, float]] | None = None
_MODEL_NAMES_CACHE: tuple[dict[str, str], dict[str, str], dict[str, str]] | None = None
_AVAILABLE_PROPS: set[str] | None = None


def _load_pres():
    global _PRES_CACHE
    if _PRES_CACHE is None:
        _PRES_CACHE = br.presentation_data()
    return _PRES_CACHE


def _load_clip_markers() -> dict[str, dict[str, float]]:
    global _MARKERS_CACHE
    if _MARKERS_CACHE is None:
        out: dict[str, dict[str, float]] = {}
        mc_path = PRES_DIR / 'motion_corrections.json'
        if mc_path.is_file():
            doc = json.loads(mc_path.read_text(encoding='utf-8'))
            for mdata in (doc.get('models') or {}).values():
                if not isinstance(mdata, dict):
                    continue
                for cname, cdata in (mdata.get('clips') or {}).items():
                    if isinstance(cdata, dict) and cdata.get('markers'):
                        out.setdefault(cname, {k: float(v) for k, v in cdata['markers'].items()})
        _MARKERS_CACHE = out
    return _MARKERS_CACHE


def _load_labels():
    global _MODEL_NAMES_CACHE
    if _MODEL_NAMES_CACHE is None:
        try:
            _MODEL_NAMES_CACHE = preview.zh_labels()
        except Exception:
            _MODEL_NAMES_CACHE = ({}, {}, {})
    return _MODEL_NAMES_CACHE


def _available_props() -> set[str]:
    global _AVAILABLE_PROPS
    if _AVAILABLE_PROPS is None:
        _AVAILABLE_PROPS = {p.stem for p in PROPS_DIR.glob('*.json')} if PROPS_DIR.is_dir() else set()
    return _AVAILABLE_PROPS


def _wrap_deg(angle: float) -> float:
    return (angle + 180.0) % 360.0 - 180.0


def _bearing_deg(a, b) -> float:
    """Minecraft yaw bearing from point a to point b (0=+z, -90=+x, 90=-x, 180=-z)."""
    return math.degrees(math.atan2(-(b[0] - a[0]), b[2] - a[2]))


def _dist3(a, b) -> float:
    return math.sqrt((a[0] - b[0]) ** 2 + (a[1] - b[1]) ** 2 + (a[2] - b[2]) ** 2)


def _dist_xz(a, b) -> float:
    return math.hypot(a[0] - b[0], a[2] - b[2])


def _clean_key(raw: str) -> str:
    return (raw or '').split('@', 1)[0].strip()


def _parse_kv(msg: str, key: str) -> str | None:
    m = re.search(rf'\b{re.escape(key)}=([^\s,;)\]]+)', msg)
    return m[1] if m else None


def _fmt_traits(traits: dict | None) -> str:
    if not traits:
        return 'unknown'
    short = [('int', 'intelligence'), ('fri', 'friendliness'), ('bol', 'boldness'), ('att', 'attachment'), ('ctl', 'self_control')]
    parts = [f'{ab}={traits[k]}' for ab, k in short if k in traits]
    return ' '.join(parts) or 'unknown'


def _fmt_needs(need: dict | None, hp: float | None = None) -> str:
    parts = []
    if hp is not None:
        parts.append(f'hp={hp:.1f}')
    if isinstance(need, dict):
        for k in ('nut', 'en', 'wet'):
            if need.get(k) is not None:
                parts.append(f'{k}={float(need[k]):.0f}')
    return ' '.join(parts) or 'unknown'


def _strip_known_models() -> set[str]:
    ydir = ASSETS / 'yukkuri'
    return {p.stem for p in ydir.glob('*.json')} if ydir.is_dir() else set()


# ---- input discovery & loading -------------------------------------------------------------------------------------------------

def discover_inputs(paths: list[Path]) -> list[dict[str, Any]]:
    """Expand files/folders (at most 1 level deep into `failed/`, never recursive across `.local/`)."""
    found: list[dict[str, Any]] = []
    seen: set[Path] = set()

    def add(kind: str, path: Path, checks_dir: Path | None = None, extra_trace: Path | None = None):
        rp = path.resolve()
        if rp in seen:
            return
        seen.add(rp)
        found.append(dict(kind=kind, path=rp, checks_dir=checks_dir,
                          extra_trace=extra_trace.resolve() if extra_trace else None))

    for raw in paths:
        p = Path(raw)
        if not p.exists():
            print(f'WARN: input missing: {p}', file=sys.stderr)
            continue
        if p.is_file():
            if p.name == 'subtitles.json':
                add('subtitles', p)
            else:
                add('log', p)
            continue
        # Directory: preview demo dir?
        if (p / 'subtitles.json').is_file():
            add('subtitles', p / 'subtitles.json')
            continue
        checks = (p / 'checks') if (p / 'checks').is_dir() else None
        # Collect logs in p and p/failed (skip server/latest tails unless they are the only logs).
        candidates = []
        for base in (p, p / 'failed'):
            if not base.is_dir():
                continue
            for item in sorted(base.iterdir()):
                if not item.is_file():
                    continue
                if item.name.endswith(('.log', '.log.gz')) and 'latest_tail' not in item.name and 'server_stdout_tail' not in item.name:
                    candidates.append(item)
        # Prefer full trace logs; otherwise pair `.notrace.log` with sibling `.trace.log.gz` returned by `colab_smoke.py --days`.
        by_stem: dict[str, dict[str, Path]] = {}
        for item in candidates:
            if item.name.endswith('.trace.log.gz'):
                stem = item.name[:-len('.trace.log.gz')]
                by_stem.setdefault(stem, {})['trace_gz'] = item
            elif item.name.endswith('.notrace.log'):
                stem = item.name[:-len('.notrace.log')]
                by_stem.setdefault(stem, {})['notrace'] = item
            else:
                stem = item.name.replace('.log.gz', '').replace('.log', '')
                by_stem.setdefault(stem, {})['full'] = item
        for stem in sorted(by_stem):
            slot = by_stem[stem]
            if 'full' in slot:
                add('log', slot['full'], checks_dir=checks)
            elif 'notrace' in slot:
                add('log', slot['notrace'], checks_dir=checks, extra_trace=slot.get('trace_gz'))
            elif 'trace_gz' in slot:
                add('log', slot['trace_gz'], checks_dir=checks)
    return found


def _load_sibling_checks(log_path: Path, checks_dir: Path | None) -> dict[str, Any]:
    out = dict(record=None, behaviour=None, census=None)
    if not checks_dir or not checks_dir.is_dir():
        return out
    stem = log_path.name.replace('.notrace.log', '').replace('.log.gz', '').replace('.log', '')
    for key in ('record', 'behaviour', 'census'):
        cp = checks_dir / f'{stem}.{key}.json'
        if cp.is_file():
            try:
                out[key] = json.loads(cp.read_text(encoding='utf-8'))
            except (OSError, ValueError):
                pass
    return out


def _open_log(path: Path):
    if path.suffix == '.gz':
        import gzip
        return gzip.open(path, 'rt', encoding='utf-8', errors='replace')
    return open(path, 'rt', encoding='utf-8', errors='replace')


def _empty_actor(uuid: str, t: int = 0) -> dict[str, Any]:
    return dict(
        uuid=uuid, species=None, form=None, stage='unknown', traits=None, name=None,
        first=t, last=t, died=None, out=None, yukkuri=False,
    )


def _merge_state(prev: dict[str, Any], delta: dict[str, Any]) -> dict[str, Any]:
    out = dict(prev)
    out.update(delta)
    return out


def _snapshot_tuple(t: int, st: dict[str, Any]):
    p = st.get('p')
    if not p or len(p) < 3:
        return None
    att = st.get('att')
    int_obj = st.get('int')
    act_obj = st.get('act')
    drv_obj = st.get('drive')
    return dict(
        t=int(t),
        p=(float(p[0]), float(p[1]), float(p[2])),
        by=float(st['by']) if st.get('by') is not None else None,
        hy=float(st['hy']) if st.get('hy') is not None else None,
        yaw=float(st['yaw']) if st.get('yaw') is not None else None,
        rx=float(st['rx']) if st.get('rx') is not None else None,
        gy=float(st['gy']) if st.get('gy') is not None else None,
        g=bool(st['g']) if st.get('g') is not None else None,
        w=bool(st['w']) if st.get('w') is not None else None,
        wr=bool(st['wr']) if st.get('wr') is not None else None,
        scale=float(st['scale']) if st.get('scale') is not None else 1.0,
        hold=st.get('hold'),
        need=st.get('need'),
        hp=float(st['hp']) if st.get('hp') is not None else None,
        max_hp=float(st['maxHp']) if st.get('maxHp') is not None else 20.0,
        acc=bool(st['acc']) if st.get('acc') is not None else True,
        hl=int(st['hl']) if st.get('hl') is not None else 0,
        contact=st.get('contact') or 'NONE',
        sleeping=bool(st.get('sleeping', False)),
        seen=tuple(st.get('seen') or ()),
        person=st.get('person'),
        behavior=st.get('behavior'),
        drive_why=(drv_obj.get('why') if isinstance(drv_obj, dict) else None),
        drive_cur=(drv_obj.get('current') if isinstance(drv_obj, dict) else None),
        intent_id=(int_obj.get('id') if isinstance(int_obj, dict) else None),
        intent_method=(int_obj.get('method') if isinstance(int_obj, dict) else None),
        goals=tuple(st.get('goals') or ()),
        act_id=(act_obj.get('id') if isinstance(act_obj, dict) else None),
        act_owner=(act_obj.get('owner') if isinstance(act_obj, dict) else None),
        att=(att.get('kind') if isinstance(att, dict) else None),
        veh=st.get('veh'),
        animation=st.get('animation'),
        anim_start=int(st['animationStart']) if st.get('animationStart') is not None else None,
        face=st.get('face'),
    )


def _run_digest_flags(records_or_sub: dict[str, Any], tier: str) -> list[dict[str, Any]]:
    """Reuse demo_digest rules (`family-jump`, `eye-jump`, `short-face`, `repeat-clip`, `stiff-face`, `course-mismatch`, `fallback-row`)."""
    hits = []
    if tier == 'demo-subtitles':
        sub = records_or_sub['sub']
        dig_path = records_or_sub.get('digest_path')
        dig = None
        if dig_path and Path(dig_path).is_file():
            try:
                dig = json.loads(Path(dig_path).read_text(encoding='utf-8'))
            except (OSError, ValueError):
                dig = None
        if dig is None:
            try:
                repo = dd.Repo(ROOT)
                dig = dd.Digest(sub, repo, records_or_sub['label']).build()
            except Exception:
                dig = None
        if dig:
            actors_by_letter = {letter: info['uuid'] for letter, info in (dig.get('actors') or {}).items()}
            for f in dig.get('flags') or ():
                rule = f.get('rule', '')
                if rule == 'short-face' and f.get('authored'):
                    continue  # authored clip frames (e.g. chewing) are not jarring flashes
                sev = 'high' if rule in ('family-jump', 'course-mismatch') else 'med' if rule in ('eye-jump', 'stiff-face', 'short-face', 'repeat-clip') else 'low'
                t0 = (f.get('ticks') or [0])[0]
                detail = ' '.join(f'{k}={f[k]}' for k in ('clip', 'face', 'pair', 'count', 'held', 'course', 'sem', 'row') if k in f)
                hits.append(dict(
                    rule=f'digest:{rule}',
                    severity=sev,
                    tier='rule',
                    tick=int(t0),
                    actor=actors_by_letter.get(f.get('actor'), ''),
                    evidence=[f'demo_digest {rule}: {detail}'],
                ))
        return hits
    # For trace logs: run minimal face-run reuse from demo_digest (family-jump / eye-jump / short-face).
    faces_by_u = records_or_sub.get('faces') or {}
    end_t = records_or_sub.get('end_tick') or 0
    if not faces_by_u:
        return hits
    try:
        from check_presentation import MAX_ANCHOR, MAX_SIZE, MIN_SPAN, merged
        from face_catalog_data import anchor_shift, closed
        pres = _load_pres()
    except Exception:
        return hits
    for u, rows in faces_by_u.items():
        if len(rows) < 2:
            continue
        # Only run on fs/st/ch sources (play-only rows miss idle bridges).
        if not any(r['src'] in ('fs', 'st') for r in rows):
            continue
        runs = []
        for r in rows:
            if runs and runs[-1][2] == r['face']:
                continue
            if runs:
                runs[-1][1] = r['t']
            runs.append([r['t'], end_t, r['face']])
        spans = [[a / 20.0, b / 20.0, f] for a, b, f in runs if b >= a]
        if len(spans) < 2:
            continue
        looks, _ = merged(spans, False)
        looks = [(round(a * 20), round(b * 20), f) for a, b, f in looks]
        for i, (a, b, f) in enumerate(looks):
            if 0 < i < len(looks) - 1 and (b - a) / 20.0 < MIN_SPAN - 1e-6:
                hits.append(dict(rule='digest:short-face', severity='med', tier='rule', tick=a, actor=u,
                                 evidence=[f'face={f} held {(b - a) / 20.0:.2f}s']))
            if i + 1 < len(looks):
                nxt = looks[i + 1][2]
                fa, fb = br.face_family(f, pres), br.face_family(nxt, pres)
                if (fa in dd.POSITIVE and fb in dd.NEGATIVE) or (fa in dd.NEGATIVE and fb in dd.POSITIVE):
                    hits.append(dict(rule='digest:family-jump', severity='high', tier='rule', tick=looks[i + 1][0], actor=u,
                                     evidence=[f'mood jump {f}({fa}) -> {nxt}({fb})']))
                elif not (closed(f) or closed(nxt)):
                    try:
                        shift, size = anchor_shift(f, nxt)
                        if shift > MAX_ANCHOR or size > MAX_SIZE:
                            hits.append(dict(rule='digest:eye-jump', severity='med', tier='rule', tick=looks[i + 1][0], actor=u,
                                             evidence=[f'eye jump {f} -> {nxt} shift={shift:.2f} size={size:.2f}']))
                    except Exception:
                        pass
    return hits


def load_subtitles_run(sub_path: Path) -> dict[str, Any]:
    """Convert a preview demo `subtitles.json` into the unified RunData format (zero loss of pose/face/clip/speech)."""
    sub = json.loads(sub_path.read_text(encoding='utf-8'))
    label = sub_path.parent.name
    start_gt = int(sub.get('start_game_time') or 0)
    end_gt = int(sub.get('end_game_time') or start_gt)
    end_st = max(0, end_gt - start_gt)
    actors: dict[str, dict[str, Any]] = {}
    profiles = sub.get('profiles') or {}
    for uid, info in (sub.get('actors') or {}).items():
        prof = profiles.get(uid) or {}
        sp = prof.get('species') or info.get('species') or 'reimu'
        actors[uid] = dict(
            uuid=uid, species=sp, form=prof.get('form') or sp, stage=prof.get('stage') or 'unknown',
            traits=prof.get('traits'), name=info.get('name') or sp,
            first=0, last=end_st, died=None, out=None, yukkuri=sp not in ('player', 'human', 'npc'),
        )
    # Build unified [trace]-style records so behaviour_rules runs directly on demo data too!
    records = []
    seq = 1
    win_name = (sub.get('scene') or {}).get('id') or label
    for uid, prof in profiles.items():
        records.append(dict(v=1, run=label, seq=seq, t=0, dim='demo', win=win_name, u=uid, k='pr', src='server',
                            species=prof.get('species'), form=prof.get('form'), stage=prof.get('stage'), traits=prof.get('traits')))
        seq += 1

    poses: dict[str, list[dict[str, Any]]] = defaultdict(list)
    clips: dict[str, list[dict[str, Any]]] = defaultdict(list)
    faces: dict[str, list[dict[str, Any]]] = defaultdict(list)
    events: list[dict[str, Any]] = []
    perfs: list[dict[str, Any]] = []
    speeches: list[dict[str, Any]] = []
    courses: dict[str, list[dict[str, Any]]] = defaultdict(list)
    people: dict[str, list[dict[str, Any]]] = defaultdict(list)

    ts_map = sub.get('trace_states') or {}
    fs_map = sub.get('face_sources') or {}
    for uid, rows in ts_map.items():
        last_clip = last_face = None
        for r in rows:
            t = int(r.get('scene_tick', int(r.get('tick', 0)) - start_gt))
            clip, face = r.get('clip'), r.get('face')
            if clip and clip != last_clip:
                clips[uid].append(dict(t=t, clip=clip, src='st'))
                records.append(dict(v=1, run=label, seq=seq, t=t, dim='demo', win=win_name, u=uid, k='ch', src='server',
                                    key='behavior.animation', a=last_clip or 'none', b=clip))
                seq += 1
                last_clip = clip
            if face and face != last_face:
                last_face = face
                if uid not in fs_map:
                    faces[uid].append(dict(t=t, face=face, src='st', id='', want=None))
    for uid, rows in fs_map.items():
        for r in rows:
            t = int(r.get('scene_tick', int(r.get('tick', 0)) - start_gt))
            face = r.get('face') or ''
            if face:
                faces[uid].append(dict(t=t, face=face, src='fs', id=r.get('id', ''), want=r.get('want')))
                records.append(dict(v=1, run=label, seq=seq, t=t, dim='demo', win=win_name, u=uid, k='fs', src='server',
                                    **{'from': r.get('from', ''), 'id': r.get('id', ''), 'face': face, 'want': r.get('want')}))
                seq += 1
    # Merge dense pose + trace_states into pose snapshots.
    pose_map = sub.get('pose') or {}
    for uid, rows in pose_map.items():
        ts_rows = sorted(ts_map.get(uid) or (), key=lambda r: int(r.get('scene_tick', int(r.get('tick', 0)) - start_gt)))
        ts_ticks = [int(r.get('scene_tick', int(r.get('tick', 0)) - start_gt)) for r in ts_rows]
        sp_stage = (actors.get(uid) or {}).get('stage') or 'adult'
        sc_default = fs._STAGE_SCALE.get(sp_stage, 1.0)
        for row in rows:
            t = int(row[0])
            idx = bisect_right(ts_ticks, t) - 1
            cur_ts = ts_rows[idx] if idx >= 0 else {}
            poses[uid].append(dict(
                t=t, p=(float(row[1]), float(row[2]), float(row[3])),
                by=float(row[4]) if len(row) > 4 and row[4] is not None else None,
                hy=float(row[5]) if len(row) > 5 and row[5] is not None else (float(row[4]) if len(row) > 4 and row[4] is not None else None),
                yaw=float(row[4]) if len(row) > 4 and row[4] is not None else None,
                rx=float(row[6]) if len(row) > 6 and row[6] is not None else None,
                gy=None, g=True, w=False, wr=False,
                scale=sc_default, hold=None, need=None, hp=None, max_hp=20.0,
                acc=True, hl=0, contact='NONE', sleeping=False,
                seen=(), person=None, behavior=None, drive_why=None, drive_cur=None,
                intent_id=None, intent_method=None, goals=(), act_id=None, act_owner=None,
                att='free', veh=None, animation=cur_ts.get('clip'), anim_start=None, face=cur_ts.get('face'),
            ))
            # Emit compact 1t st rows into behaviour_rules only every 1t (or keep lightweight for speed).
            records.append(dict(v=1, run=label, seq=seq, t=t, dim='demo', win=win_name, u=uid, k='st', src='server',
                                st=dict(p=[float(row[1]), float(row[2]), float(row[3])],
                                        by=float(row[4]) if len(row) > 4 and row[4] is not None else 0.0,
                                        animation=cur_ts.get('clip'), face=cur_ts.get('face'),
                                        stage=sp_stage, g=True, w=False, att=dict(kind='free'))))
            seq += 1
    for p in sub.get('performances') or ():
        t = int(p.get('scene_tick', int(p.get('tick', 0)) - start_gt))
        uid = p.get('actor') or ''
        facts = p.get('facts') or {}
        perfs.append(dict(
            t=t, u=uid, sem=p.get('sem') or '', row=p.get('row') or '', shown=bool(p.get('shown', True)),
            face='', tone=facts.get('tone') or '', line=facts.get('line') or '', facts=facts, at=p.get('at') or [],
        ))
        records.append(dict(v=1, run=label, seq=seq, t=t, dim='demo', win=win_name, u=uid, k='pf', src='server',
                            sem=p.get('sem') or '', row=p.get('row') or '', shown=bool(p.get('shown', True)),
                            facts=facts, at=p.get('at') or []))
        seq += 1
    for s in sub.get('speeches') or ():
        t = int(s.get('scene_tick', int(s.get('tick', 0)) - start_gt))
        end_t = int(s['end_tick']) - start_gt if s.get('end_tick') is not None else t + 60
        uid = s.get('actor') or ''
        speeches.append(dict(
            t=t, u=uid, end_t=end_t, event=s.get('event') or '', line_id=s.get('line') or '',
            key=s.get('key') or '', shown=s.get('shown') or '', voice_tier=s.get('voice_tier') or '',
        ))
        events.append(dict(t=t, u=uid, cat='speech', pos=None,
                           msg=f'line event={s.get("event","")} line={s.get("line","")} key={s.get("key","")} until={end_t} shown={s.get("shown","")}'))
    for c in sub.get('courses') or ():
        t = int(c.get('scene_tick', int(c.get('tick', 0)) - start_gt))
        uid = c.get('actor') or ''
        courses[uid].append(dict(t=t, verb=c.get('verb', ''), kind=c.get('kind', ''), stage=c.get('stage', ''),
                                 strength=float(c.get('strength') or 0.0), about=c.get('about')))
        msg = f'course {c.get("verb","")} kind={c.get("kind","")} stage={c.get("stage","")} strength={c.get("strength",0)}'
        events.append(dict(t=t, u=uid, cat='emotion', pos=None, msg=msg))
        records.append(dict(v=1, run=label, seq=seq, t=t, dim='demo', win=win_name, u=uid, k='ev', src='server',
                            cat='emotion', msg=msg, pos=[0, 0, 0], at=c.get('at') or []))
        seq += 1
    for pa in sub.get('player_actions') or ():
        t = int(pa.get('scene_tick', int(pa.get('tick', 0)) - start_gt))
        uid = pa.get('actor') or ''
        events.append(dict(t=t, u=uid, cat='interaction', pos=None, msg=f'player {pa.get("action","")} reason={pa.get("reason","")}'))
        people['player'].append(dict(t=t, p=None, name='player', npc=False, spec=False, item=''))
    for f in sub.get('fallbacks') or ():
        t = int(f.get('scene_tick', int(f.get('tick', 0)) - start_gt))
        events.append(dict(t=t, u=f.get('actor') or '', cat='presentation', pos=None,
                           msg=f'presentation_fallback semantic={f.get("sem","")} row={f.get("row","")} target={f.get("target","")}'))
    events.sort(key=lambda e: e['t'])
    for u in poses:
        poses[u].sort(key=lambda r: r['t'])
    for u in clips:
        clips[u].sort(key=lambda r: r['t'])
    for u in faces:
        faces[u].sort(key=lambda r: r['t'])

    # Reuse behaviour_rules directly!
    existing_hits = []
    try:
        br_rep = br.analyze_records(records, raw='', dense=bool(pose_map), pres=_load_pres())
        existing_hits.extend(h for h in br_rep.get('hits', ()) if h.get('tier') != 'hint')
    except Exception:
        pass
    run_data = dict(
        source=str(sub_path), label=label, tier='demo-subtitles',
        start_tick=0, end_tick=end_st, days=max(end_st / lc.LIFE_DAY, 1e-4),
        head_days=max(len(actors) * end_st / lc.LIFE_DAY, 1e-4),
        actors=actors, events=events, poses=poses, clips=clips, faces=faces,
        perfs=perfs, speeches=speeches, people=people, courses=courses,
        existing_hits=[], never_report=None,
        missing_signals=['needs', 'hp', 'hold'] + ([] if any(len(r) > 6 for rs in pose_map.values() for r in rs) else ['pitch_rx']),
        twitches={}, pose_writers={},
        clip_transitions=sum(len(v) for v in clips.values()),
        sub=sub, digest_path=sub_path.parent / 'digest.json',
    )
    existing_hits.extend(_run_digest_flags(run_data, 'demo-subtitles'))
    run_data['existing_hits'] = existing_hits
    run_data.pop('sub', None)
    return run_data


def load_log_run(log_path: Path, checks_dir: Path | None = None, *, run_behaviour: bool = True,
                 extra_trace: Path | None = None) -> dict[str, Any]:
    """Stream one server log (plus optional sibling `.trace.log.gz`) in a single pass."""
    label = log_path.name.replace('.notrace.log', '').replace('.trace.log.gz', '').replace('.log.gz', '').replace('.log', '')
    checks = _load_sibling_checks(log_path, checks_dir)
    actors: dict[str, dict[str, Any]] = {}
    events: list[dict[str, Any]] = []
    poses: dict[str, list[dict[str, Any]]] = defaultdict(list)
    clips: dict[str, list[dict[str, Any]]] = defaultdict(list)
    faces: dict[str, list[dict[str, Any]]] = defaultdict(list)
    perfs: list[dict[str, Any]] = []
    speeches: list[dict[str, Any]] = []
    people: dict[str, list[dict[str, Any]]] = defaultdict(list)
    courses: dict[str, list[dict[str, Any]]] = defaultdict(list)
    twitches: dict[str, list[dict[str, Any]]] = defaultdict(list)
    pose_writers: dict[str, list[dict[str, Any]]] = defaultdict(list)
    last_writer_sig: dict[str, Any] = {}
    st_cache: dict[str, dict[str, Any]] = {}
    last_anim: dict[str, str] = {}
    last_face: dict[str, str] = {}
    last_pos_ev: dict[str, tuple[int, tuple[float, float, float]]] = {}
    probe_uuids: set[str] = set()
    trace_count = 0
    saw_dense_key = False
    saw_rx = False
    saw_tw = False
    clip_transitions = 0
    start_t: int | None = None
    end_t: int | None = None

    # Only keep raw [trace] records for behaviour_rules when small enough (<250k trace rows).
    trace_records: list[dict[str, Any]] = []
    keep_trace_records = run_behaviour and checks['behaviour'] is None
    raw_event_lines_for_br: list[str] = []

    rec_cat = lr.get_catalogues()
    life_obs = lr.Recorder(catalogues=rec_cat) if checks['record'] is None else None
    census_raw_actors: dict[str, lc.Actor] = {}

    def get_actor(u: str, t: int):
        a = actors.get(u)
        if a is None:
            a = actors[u] = _empty_actor(u, t)
        else:
            a['first'] = min(a['first'], t)
            a['last'] = max(a['last'], t)
        return a

    def get_ca(u: str, t: int):
        ca = census_raw_actors.get(u)
        if ca is None:
            ca = census_raw_actors[u] = lc.Actor(u, t)
        ca.last = max(ca.last, t)
        return ca

    def touch_tick(t: int):
        nonlocal start_t, end_t
        if start_t is None or t < start_t:
            start_t = t
        if end_t is None or t > end_t:
            end_t = t

    read_paths = ([extra_trace, log_path] if extra_trace and Path(extra_trace).is_file() else [log_path])
    for rp in read_paths:
        with _open_log(rp) as fh:
            for line in fh:
                if '[trace] ' in line:
                    trace_count += 1
                    try:
                        row = json.loads(line.split('[trace] ', 1)[1])
                    except ValueError:
                        continue
                    k = row.get('k')
                    t = row.get('t')
                    u = row.get('u')
                    if t is None or not u:
                        continue
                    t = int(t)
                    touch_tick(t)
                    if keep_trace_records and len(trace_records) < 250000:
                        row.setdefault('_window', row.get('win') or label)
                        trace_records.append(row)
                    if k == 'pr':
                        a = get_actor(u, t)
                        a['species'] = row.get('species') or a['species']
                        a['form'] = row.get('form') or a['form'] or a['species']
                        a['stage'] = row.get('stage') or a['stage']
                        if row.get('traits'):
                            a['traits'] = row['traits']
                        a['yukkuri'] = True
                        ca = get_ca(u, t)
                        ca.species, ca.stage, ca.yukkuri = a['species'], a['stage'], True
                        if life_obs is not None:
                            life_obs.on_trace(k, row, ca)
                    elif k == 'st':
                        st_delta = row.get('st') or {}
                        if 'animation' in st_delta or 'face' in st_delta:
                            saw_dense_key = True
                        if 'rx' in st_delta:
                            saw_rx = True
                        merged = _merge_state(st_cache.get(u, {}), st_delta)
                        st_cache[u] = merged
                        a = get_actor(u, t)
                        if merged.get('stage'):
                            a['stage'] = merged['stage']
                        snap = _snapshot_tuple(t, merged)
                        if snap is not None:
                            wsig = (snap['intent_id'], snap['intent_method'], snap['goals'], snap['act_id'], snap['act_owner'], snap['drive_cur'])
                            if wsig != last_writer_sig.get(u):
                                last_writer_sig[u] = wsig
                                pose_writers[u].append(dict(
                                    t=t, intent_id=snap['intent_id'], intent_method=snap['intent_method'],
                                    goals=snap['goals'], act_id=snap['act_id'], act_owner=snap['act_owner'],
                                    drive_cur=snap['drive_cur'],
                                ))
                            # Keep snapshots on state/pitch/contact/ground changes (not only p/by/clip/face/hold) or every 10t.
                            prev_p = poses[u][-1] if poses[u] else None
                            if (prev_p is None or t - prev_p['t'] >= 10
                                    or snap['p'] != prev_p['p'] or snap['by'] != prev_p['by']
                                    or snap['hy'] != prev_p['hy'] or snap['rx'] != prev_p['rx']
                                    or snap['g'] != prev_p['g'] or snap['w'] != prev_p['w']
                                    or snap['att'] != prev_p['att'] or snap['veh'] != prev_p['veh']
                                    or snap['acc'] != prev_p['acc'] or snap['hl'] != prev_p['hl']
                                    or snap['contact'] != prev_p['contact'] or snap['gy'] != prev_p['gy']
                                    or snap['animation'] != prev_p['animation'] or snap['face'] != prev_p['face']
                                    or snap['hold'] != prev_p['hold']):
                                poses[u].append(snap)
                        anim = st_delta.get('animation')
                        if anim and anim != 'none' and anim != last_anim.get(u):
                            last_anim[u] = anim
                            clips[u].append(dict(t=t, clip=anim, src='st'))
                            clip_transitions += 1
                        face = st_delta.get('face')
                        if face and face != 'none' and face != last_face.get(u):
                            last_face[u] = face
                            faces[u].append(dict(t=t, face=face, src='st', id='', want=None))
                        ca = get_ca(u, t)
                        if merged.get('p'):
                            ca.pos = merged['p']
                        if life_obs is not None:
                            life_obs.on_trace(k, row, ca)
                    elif k == 'tw':
                        saw_tw = True
                        twitches[u].append(dict(
                            t=t, axis=row.get('axis') or '', revs=int(row.get('revs') or 0),
                            span=float(row.get('span') or 0.0), clip=row.get('clip') or '',
                            pf=row.get('pf') or '', behavior=row.get('behavior') or '',
                            intent=row.get('int'), goals=tuple(row.get('goals') or ()),
                            act=row.get('act'), drive=row.get('drive'), contact=row.get('contact') or 'NONE',
                            samples=row.get('s') or (),
                        ))
                    elif k == 'ch':
                        if row.get('key') == 'behavior.animation':
                            b = row.get('b')
                            if b and b != 'none' and b != last_anim.get(u):
                                last_anim[u] = b
                                clips[u].append(dict(t=t, clip=b, src='ch'))
                                clip_transitions += 1
                        if life_obs is not None:
                            life_obs.on_trace(k, row, census_raw_actors.get(u))
                    elif k == 'fs':
                        face = row.get('face')
                        if face and face != 'none':
                            last_face[u] = face
                            faces[u].append(dict(t=t, face=face, src='fs', id=row.get('id', ''), want=row.get('want')))
                        if life_obs is not None:
                            life_obs.on_trace(k, row, census_raw_actors.get(u))
                    elif k == 'pf':
                        facts = row.get('facts') or {}
                        perfs.append(dict(
                            t=t, u=u, sem=row.get('sem') or '', row=row.get('row') or '',
                            shown=bool(row.get('shown', True)), face='', tone=facts.get('tone') or '',
                            line=facts.get('line') or '', facts=facts, at=row.get('at') or [],
                        ))
                        if life_obs is not None:
                            life_obs.on_trace(k, row, census_raw_actors.get(u))
                    elif k == 'pl':
                        p = row.get('p')
                        people[u].append(dict(
                            t=t, p=(float(p[0]), float(p[1]), float(p[2])) if p else None,
                            name=row.get('name') or 'person', npc=bool(row.get('npc')), spec=bool(row.get('spec')),
                            item=row.get('item') or '',
                        ))
                    elif k == 'life':
                        a = get_actor(u, t)
                        if 'out' in row:
                            a['out'] = (t, row['out'])
                    continue

                if 'uuid=' not in line:
                    continue
                found = lc.EVENT.search(line)
                if found is None:
                    continue
                cat, who, u, t, msg = found['cat'], found['who'], found['uuid'], int(found['t']), found['msg']
                if cat == 'body' and msg.startswith('relocate cause=site_check '):
                    probe_uuids.add(u)
                    continue
                if u in probe_uuids:
                    continue
                touch_tick(t)
                pos = (float(found['x']), float(found['y']), float(found['z']))
                a = get_actor(u, t)
                who_l = who.lower()
                a['name'] = a['name'] or who
                if who_l in lc.SPECIES:
                    a['species'] = a['species'] or who_l
                    a['form'] = a['form'] or who_l
                    a['yukkuri'] = True
                ca = get_ca(u, t)
                ca.name = who
                if who_l in lc.SPECIES:
                    ca.yukkuri = True
                    ca.species = ca.species or who_l
                    ca.pos = list(pos)
                if life_obs is not None:
                    life_obs.on_event(cat, found, ca, line)
                if keep_trace_records and len(raw_event_lines_for_br) < 120000:
                    raw_event_lines_for_br.append(line)

                # Record sparse event position if no trace pose arrived recently (needed for .notrace.log!).
                prev_pe = last_pos_ev.get(u)
                if (prev_pe is None or prev_pe[1] != pos or t - prev_pe[0] >= 40) and (not poses[u] or t - poses[u][-1]['t'] >= 20):
                    last_pos_ev[u] = (t, pos)
                    if not trace_count:
                        poses[u].append(dict(
                            t=t, p=pos, by=None, hy=None, yaw=None, rx=None, gy=None,
                            g=None, w=None, wr=None,
                            scale=fs._STAGE_SCALE.get(a['stage'], 1.0), hold=None, need=None, hp=None, max_hp=20.0,
                            acc=True, hl=0, contact='NONE', sleeping=False, seen=(), person=None,
                            behavior=None, drive_why=None, drive_cur=None, intent_id=None, intent_method=None,
                            goals=(), act_id=None, act_owner=None, att='free', veh=None, animation=None, anim_start=None, face=None,
                        ))

                if cat == 'body':
                    if msg.startswith(('death settled ', 'core hurt (')):
                        a['died'] = a['died'] or t
                elif cat == 'emotion' and msg.startswith('course '):
                    m = re.match(r'course (begun|renewed|stage|ended|resolved)\b(.*)', msg)
                    if m:
                        rest = m[2]
                        s_val = _parse_kv(rest, 'strength')
                        courses[u].append(dict(
                            t=t, verb=m[1], kind=_parse_kv(rest, 'kind') or '', stage=_parse_kv(rest, 'stage') or '',
                            strength=float(s_val) if s_val and re.fullmatch(r'[\d.]+', s_val) else 0.0,
                            about=_parse_kv(rest, 'about'),
                        ))
                elif cat == 'presentation':
                    pm = PLAY_RE.match(msg)
                    if pm:
                        sem, row_id, face, tone, line_ev, shown_s = pm.groups()
                        perfs.append(dict(
                            t=t, u=u, sem=sem, row=row_id, shown=(shown_s == 'true'),
                            face=face if face and face != 'none' else '', tone=tone or '', line=line_ev or '', facts={}, at=[],
                        ))
                        if face and face != 'none' and trace_count == 0:
                            faces[u].append(dict(t=t, face=face, src='play', id=row_id, want=None))
                elif cat == 'speech':
                    sm = SPEECH_LINE_RE.match(msg)
                    if sm:
                        ev_id, lid, lkey, until_s, vt, shown_txt = sm.groups()
                        speeches.append(dict(
                            t=t, u=u, end_t=int(until_s), event=ev_id, line_id=lid, key=lkey,
                            shown=(shown_txt or '').strip(), voice_tier=vt or '',
                        ))
                # Store interesting events (drop ultra-noisy move/status/layout chatter on huge logs).
                if cat not in ('move', 'layout') or ('exit.' in msg or 'hop ' in msg or 'relocate' in msg):
                    events.append(dict(t=t, u=u, cat=cat, pos=pos, msg=msg))

    if start_t is None or end_t is None:
        start_t = end_t = 0
    tier = 'dense-trace' if saw_dense_key else ('light-trace' if trace_count else 'notrace+checks')
    missing = []
    if tier == 'notrace+checks':
        missing = ['traits', 'body_yaw', 'needs', 'clip_trace', 'seen_people', 'pitch_rx', 'twitch_subtick']
    elif tier == 'light-trace':
        if clip_transitions == 0:
            missing.append('clip_trace')
        if not saw_rx:
            missing.append('pitch_rx')
            missing.append('twitch_subtick')
        missing.append('continuous_yaw_1t')
    elif not saw_rx:
        missing.append('pitch_rx')

    # Fill actor stages from census.json if available (improves notrace cards & strip scales!).
    if checks['census']:
        for members in (checks['census'].get('households') or {}).values():
            for m in members:
                uid = m.get('uuid')
                if uid in actors:
                    if m.get('stage') and actors[uid]['stage'] == 'unknown':
                        actors[uid]['stage'] = m['stage']
                    if m.get('species') and not actors[uid]['species']:
                        actors[uid]['species'] = m['species']
                        actors[uid]['form'] = m['species']

    # Existing rule hits: prefer sibling behaviour.json, else call behaviour_rules.analyze_records().
    existing_hits = []
    if checks['behaviour']:
        for h in checks['behaviour'].get('hits') or ():
            if h.get('tier') != 'hint':
                existing_hits.append(dict(
                    rule=h.get('rule', ''), severity=h.get('severity', 'med'), tier=h.get('tier', 'rule'),
                    tick=int(h.get('tick') or 0), actor=h.get('actor') or '',
                    evidence=list(h.get('evidence') or ())[:2],
                ))
    elif trace_records and len(trace_records) < 250000:
        try:
            br_rep = br.analyze_records(trace_records, raw=''.join(raw_event_lines_for_br), dense=saw_dense_key, pres=_load_pres())
            existing_hits.extend(h for h in br_rep.get('hits', ()) if h.get('tier') != 'hint')
        except Exception:
            pass

    # Never-happened report: prefer sibling record.json, else build via life_record.Recorder.
    never_report = None
    if checks['record']:
        never_report = dict(never=checks['record'].get('never'), scenes=checks['record'].get('scenes'),
                            head_days=checks['record'].get('head_days'))
    elif life_obs is not None:
        try:
            rec_dict = life_obs.build(dict(actors=census_raw_actors, start=start_t, end=end_t), scene_id=label, source_log=log_path)
            never_report = dict(never=rec_dict.get('never'), scenes=rec_dict.get('scenes'), head_days=rec_dict.get('head_days'))
        except Exception:
            pass

    bodies = [a for a in actors.values() if a['yukkuri'] and a['uuid'] not in probe_uuids]
    head_days = 0.0
    if never_report and never_report.get('head_days'):
        head_days = float(never_report['head_days'])
    else:
        for a in bodies:
            s0 = max(start_t, a['first'])
            s1 = min(end_t, a['died'] if a['died'] is not None else (a['out'][0] if a['out'] else end_t))
            head_days += max(0, s1 - s0) / lc.LIFE_DAY
    if head_days <= 0:
        head_days = max(1e-4, (end_t - start_t) / lc.LIFE_DAY)

    # Deduplicate pf lines if both trace [trace] pf and [presentation] play logged the same tick.
    seen_pf = set()
    dedup_perfs = []
    for p in perfs:
        dk = (p['t'], p['u'], p['sem'], p['row'])
        if dk not in seen_pf:
            seen_pf.add(dk)
            dedup_perfs.append(p)
    # Sort all timelines.
    for u in poses:
        poses[u].sort(key=lambda r: r['t'])
    for u in clips:
        clips[u].sort(key=lambda r: r['t'])
    for u in faces:
        faces[u].sort(key=lambda r: r['t'])
    events.sort(key=lambda e: e['t'])
    speeches.sort(key=lambda s: s['t'])

    run_data = dict(
        source=str(log_path), label=label, tier=tier,
        start_tick=start_t, end_tick=end_t, days=max((end_t - start_t) / lc.LIFE_DAY, 1e-4),
        head_days=head_days, actors=actors, events=events, poses=poses, clips=clips, faces=faces,
        perfs=dedup_perfs, speeches=speeches, people=people, courses=courses,
        twitches=dict(twitches), pose_writers=dict(pose_writers),
        existing_hits=existing_hits, never_report=never_report, missing_signals=missing,
        clip_transitions=clip_transitions,
    )
    if tier != 'notrace+checks':
        run_data['existing_hits'].extend(_run_digest_flags(run_data, tier))
    return run_data


# ---- occurrence indexing & cutting ---------------------------------------------------------------------------------------------

class _RunIndex:
    """Binary-search indexes over one RunData so cutting & checking scale cleanly to 10-day logs."""

    def __init__(self, run: dict[str, Any]):
        self.run = run
        self.evs_by_u: dict[str, list[dict[str, Any]]] = defaultdict(list)
        for ev in run['events']:
            self.evs_by_u[ev['u']].append(ev)
        self.ev_t = {u: [e['t'] for e in rows] for u, rows in self.evs_by_u.items()}
        self.pose_t = {u: [p['t'] for p in rows] for u, rows in run['poses'].items()}
        self.clip_t = {u: [c['t'] for c in rows] for u, rows in run['clips'].items()}
        self.face_t = {u: [f['t'] for f in rows] for u, rows in run['faces'].items()}
        self.sp_by_u: dict[str, list[dict[str, Any]]] = defaultdict(list)
        for sp in run['speeches']:
            self.sp_by_u[sp['u']].append(sp)
        self.sp_t = {u: [s['t'] for s in rows] for u, rows in self.sp_by_u.items()}
        self.pf_by_u: dict[str, list[dict[str, Any]]] = defaultdict(list)
        for pf in run['perfs']:
            self.pf_by_u[pf['u']].append(pf)
        self.pf_t = {u: [p['t'] for p in rows] for u, rows in self.pf_by_u.items()}
        self.hits_by_u: dict[str, list[dict[str, Any]]] = defaultdict(list)
        for h in run['existing_hits']:
            self.hits_by_u[h.get('actor') or ''].append(h)
        for rows in self.hits_by_u.values():
            rows.sort(key=lambda h: h.get('tick', 0))
        self.hit_t = {u: [h.get('tick', 0) for h in rows] for u, rows in self.hits_by_u.items()}
        self.course_t = {u: [c['t'] for c in rows] for u, rows in run['courses'].items()}
        self.people_t = {u: [p['t'] for p in rows] for u, rows in run['people'].items()}

    def evs(self, u: str, lo: int, hi: int) -> list[dict[str, Any]]:
        ts = self.ev_t.get(u)
        if not ts:
            return []
        return self.evs_by_u[u][bisect_left(ts, lo):bisect_right(ts, hi)]

    def pose_at(self, u: str, t: int):
        ts = self.pose_t.get(u)
        if not ts:
            return None
        i = bisect_right(ts, t) - 1
        return self.run['poses'][u][i] if i >= 0 else None

    def poses_in(self, u: str, lo: int, hi: int) -> list[dict[str, Any]]:
        ts = self.pose_t.get(u)
        if not ts:
            return []
        return self.run['poses'][u][bisect_left(ts, lo):bisect_right(ts, hi)]

    def clip_at(self, u: str, t: int):
        ts = self.clip_t.get(u)
        if not ts:
            return None
        i = bisect_right(ts, t) - 1
        return self.run['clips'][u][i] if i >= 0 else None

    def clips_in(self, u: str, lo: int, hi: int) -> list[dict[str, Any]]:
        ts = self.clip_t.get(u)
        if not ts:
            return []
        return self.run['clips'][u][bisect_left(ts, lo):bisect_right(ts, hi)]

    def face_at(self, u: str, t: int):
        ts = self.face_t.get(u)
        if not ts:
            return None
        i = bisect_right(ts, t) - 1
        return self.run['faces'][u][i] if i >= 0 else None

    def faces_in(self, u: str, lo: int, hi: int) -> list[dict[str, Any]]:
        ts = self.face_t.get(u)
        if not ts:
            return []
        return self.run['faces'][u][bisect_left(ts, lo):bisect_right(ts, hi)]

    def speeches_in(self, u: str, lo: int, hi: int) -> list[dict[str, Any]]:
        ts = self.sp_t.get(u)
        if not ts:
            return []
        return self.sp_by_u[u][bisect_left(ts, lo):bisect_right(ts, hi)]

    def perfs_in(self, u: str, lo: int, hi: int) -> list[dict[str, Any]]:
        ts = self.pf_t.get(u)
        if not ts:
            return []
        return self.pf_by_u[u][bisect_left(ts, lo):bisect_right(ts, hi)]

    def course_at(self, u: str, t: int):
        rows = self.run['courses'].get(u)
        if not rows:
            return None
        active = None
        for c in rows:
            if c['t'] > t:
                break
            if c['verb'] in ('ended', 'resolved'):
                if active is None or not c['kind'] or active['kind'] == c['kind']:
                    active = None
            else:
                active = c
        return active

    def hits_in(self, participants: list[str], lo: int, hi: int) -> list[dict[str, Any]]:
        out = []
        seen = set()
        for u in participants:
            ts = self.hit_t.get(u)
            if not ts:
                continue
            for h in self.hits_by_u[u][bisect_left(ts, lo):bisect_right(ts, hi)]:
                sig = (h['rule'], h['tick'], h['actor'], (h.get('evidence') or [''])[0][:40])
                if sig not in seen:
                    seen.add(sig)
                    out.append(h)
        return out

    def person_near(self, pos, t: int, max_dist: float = 16.0) -> tuple[str, float] | None:
        if pos is None:
            return None
        best = None
        for pu, rows in self.run['people'].items():
            ts = self.people_t[pu]
            i = bisect_right(ts, t) - 1
            if i < 0:
                continue
            pr = rows[i]
            if pr.get('spec') or t - pr['t'] > 120:
                continue
            if pr['p'] is None:
                return (pu, 0.0)
            d = _dist3(pos, pr['p'])
            if d <= max_dist and (best is None or d < best[1]):
                best = (pu, d)
        return best

    def actor_label(self, u: str) -> str:
        a = self.run['actors'].get(u)
        if not a:
            return u[:8]
        return f'{a.get("species") or a.get("name") or "body"}({a.get("stage") or "?"})#{u[:6]}'

    def alive_at(self, u: str, t: int) -> bool:
        a = self.run['actors'].get(u)
        if not a:
            return False
        if a['died'] is not None and a['died'] <= t:
            return False
        if a['out'] is not None and a['out'][0] <= t:
            return False
        return True


def _row_duration_ticks(row_id: str, pres: dict[str, Any]) -> int:
    """Estimate natural performance row duration in ticks from moments.json steps and markers."""
    spec = (pres.get('moments') or {}).get(row_id) or (pres.get('moments') or {}).get(row_id.split('~', 1)[0])
    if not spec:
        return 80
    total = 0.0
    for step in spec.get('steps') or ():
        clip = step.get('clip') or ''
        tempo = float(step.get('tempo') or 1.0) or 1.0
        # Use max marker or 2.0s default.
        mk = _load_clip_markers().get(clip) or {}
        dur = max(mk.values()) if mk else 2.0
        total += dur / tempo
    ticks = round(total * 20)
    return max(ROW_HORIZON_MIN, min(ticks, ROW_HORIZON_MAX))


def _extract_partners(msg: str, actor_u: str) -> list[str]:
    out = []
    for _, uid in PARTNER_KV_RE.findall(msg):
        if uid != actor_u and uid not in out:
            out.append(uid)
    return out


def _pair_act_kind(cat: str, msg: str) -> tuple[str, bool, int] | None:
    """Classify a GameplayLog event as a pair act start -> `(kind, requires_answer, horizon_ticks)` or None."""
    if cat == 'social':
        if msg.startswith('greet from='):
            return ('pair:greet', True, PAIR_HORIZON_SHORT)
        if msg.startswith('bout reserved kind='):
            kind = (_parse_kv(msg, 'kind') or 'bout').lower()
            return (f'pair:bout:{kind}', True, PAIR_HORIZON_LONG)
        if msg.startswith('contest begin '):
            return ('pair:contest', True, PAIR_HORIZON_LONG)
        if msg.startswith('puff ') and not msg.startswith('puff response='):
            return ('pair:puff', True, PAIR_HORIZON_SHORT)
        if msg.startswith('groomed subject=') and 'subject=self' not in msg:
            return ('pair:groom', False, PAIR_HORIZON_SHORT)
    elif cat == 'family':
        if msg.startswith('courtship contact started '):
            return ('pair:courtship', True, PAIR_HORIZON_LONG)
        if msg.startswith('feed handed to meal '):
            return ('pair:feed', False, PAIR_HORIZON_SHORT)
        if msg.startswith('carry pickup '):
            return ('pair:carry', False, PAIR_HORIZON_LONG)
    elif cat == 'daily' and msg.startswith('session result kind='):
        kind = (_parse_kv(msg, 'kind') or 'session').lower()
        return (f'pair:{kind}', False, PAIR_HORIZON_SHORT)
    elif cat == 'kindness' and msg.startswith('bite handed peer='):
        return ('pair:offer', True, PAIR_HORIZON_SHORT)
    elif cat == 'offering' and msg.startswith('phase=GIVE '):
        return ('pair:offer', True, PAIR_HORIZON_SHORT)
    elif cat == 'threat' and msg.startswith('struck '):
        return ('pair:attack', False, PAIR_HORIZON_SHORT)
    elif cat == 'play' and msg.startswith('rolling toy pushed ') and 'by=player ' not in msg:
        return ('pair:play', False, PAIR_HORIZON_SHORT)
    elif cat in ('person', 'social') and re.search(r'\b(?:stray ask start|comfort take_it_easy|human hesitate|human insult)\b', msg):
        return ('pair:person', True, PAIR_HORIZON_SHORT)
    return None


def _row_expects_answer(sem: str, pres: dict[str, Any]) -> bool:
    if not sem:
        return False
    if sem.endswith(('_ask', '_call', '_invite', '_greet', '_greet_call', '_beg')):
        return True
    return f'{sem}_answer' in (pres.get('performances') or {})


def _find_cause(idx: _RunIndex, u: str, start_t: int, fallback_text: str = '') -> tuple[int, str]:
    """Look back [0, 60t] for the initiating trigger event for actor `u`."""
    evs = idx.evs(u, start_t - CAUSE_LOOKBACK_MAX, start_t)
    best = None
    for ev in reversed(evs):
        if ev['cat'] == 'presentation' or ev['msg'].startswith('drive ended '):
            continue
        if ev['t'] == start_t and ev['msg'].startswith('drive evaluated '):
            continue
        if CAUSE_EVENT_RE.search(ev['msg']) or ev['cat'] in ('threat', 'weather', 'water', 'body', 'person', 'punishment'):
            best = ev
            break
    if best is not None:
        return best['t'], f'[{best["cat"]}] {best["msg"][:120]}'
    p_at = idx.pose_at(u, start_t)
    if p_at and p_at.get('drive_why'):
        return start_t, f'drive.why={p_at["drive_why"]}'
    return start_t, fallback_text or 'implicit'


def _nearest_counterpart(idx: _RunIndex, u: str, t: int, max_dist: float = 12.0) -> str | None:
    pu = idx.pose_at(u, t)
    if not pu:
        return None
    best = None
    for other, a in idx.run['actors'].items():
        if other == u or not idx.alive_at(other, t):
            continue
        po = idx.pose_at(other, t)
        if not po or abs(po['t'] - t) > 80:
            continue
        d = _dist3(pu['p'], po['p'])
        if d <= max_dist and (best is None or d < best[0]):
            best = (d, other)
    return best[1] if best else None


def _check_partner_answer(idx: _RunIndex, actor_u: str, partners: list[str], start_t: int, end_t: int,
                          is_call: bool) -> tuple[bool, str]:
    """Check whether any awake, nearby counterpart reacted during [start_t, end_t + 60t]."""
    if not partners:
        return False, 'no_partner_known'
    reach = ANSWER_DIST_CALL if is_call else ANSWER_DIST_NORMAL
    lo, hi = start_t, min(end_t + ANSWER_LOOKAHEAD_MIN, start_t + ANSWER_LOOKAHEAD_MAX)
    ap = idx.pose_at(actor_u, start_t)
    eligible = []
    for cp in partners:
        if cp == actor_u or not idx.alive_at(cp, start_t):
            continue
        cp_pose = idx.pose_at(cp, start_t)
        if cp_pose and cp_pose.get('sleeping'):
            continue
        if ap and cp_pose and _dist3(ap['p'], cp_pose['p']) > reach:
            continue
        eligible.append(cp)
    if not eligible:
        return True, 'no_awake_partner_in_range'
    for cp in eligible:
        if idx.perfs_in(cp, lo, hi) or idx.speeches_in(cp, lo, hi) or idx.faces_in(cp, lo, hi) or idx.clips_in(cp, lo, hi):
            return True, f'{idx.actor_label(cp)} reacted'
        cp_evs = [e for e in idx.evs(cp, lo, hi) if e['cat'] not in ('move', 'status')]
        if cp_evs:
            return True, f'{idx.actor_label(cp)} [{cp_evs[0]["cat"]}] {cp_evs[0]["msg"][:60]}'
        p0, p1 = idx.pose_at(cp, start_t), idx.pose_at(cp, hi)
        if p0 and p1 and _dist3(p0['p'], p1['p']) >= 0.3:
            return True, f'{idx.actor_label(cp)} moved {_dist3(p0["p"], p1["p"]):.1f}m'
    return False, f'{idx.actor_label(eligible[0])} silent ({hi - lo}t)'


def _check_new_rules(idx: _RunIndex, occ: dict[str, Any], pres: dict[str, Any]) -> list[dict[str, Any]]:
    """Run ONLY the 5 gap rules over one cut occurrence."""
    hits = []
    u = occ['actor']
    partners = occ['partners']
    t0, t1 = occ['start_tick'], occ['end_tick']
    tier = idx.run['tier']

    # 1. missing_partner_answer
    if occ.get('expects_answer') and partners and not occ.get('partner_answered', True):
        hits.append(dict(
            rule='missing_partner_answer', severity='med', tier='rule', tick=t0, actor=u,
            evidence=[occ.get('partner_detail') or 'partner gave no reaction'],
        ))

        # 2. turned_away (requires yaw data — never guess on .notrace.log — and genuinely addressed partner!)
    if tier != 'notrace+checks' and partners and occ.get('addressed', False):
        a_poses = idx.poses_in(u, t0, t1)
        # Sustained facing away check.
        for cp in partners[:2]:
            away_samples = []
            total_samples = 0
            for ap in a_poses:
                if ap.get('by') is None:
                    continue
                op = idx.pose_at(cp, ap['t'])
                if not op or abs(op['t'] - ap['t']) > 60:
                    continue
                d = _dist_xz(ap['p'], op['p'])
                if not (TURNED_DIST_MIN <= d <= TURNED_DIST_MAX):
                    continue
                total_samples += 1
                err = abs(_wrap_deg(ap['by'] - _bearing_deg(ap['p'], op['p'])))
                if err >= TURNED_DEG_MIN:
                    away_samples.append((ap['t'], err, d))
            if away_samples and (
                (away_samples[-1][0] - away_samples[0][0] >= TURNED_HOLD_TICKS)
                or (total_samples >= 4 and len(away_samples) / total_samples >= 0.5)
            ):
                hits.append(dict(
                    rule='turned_away', severity='med', tier='rule', tick=away_samples[0][0], actor=u,
                    evidence=[f'facing {away_samples[0][1]:.0f} deg away from {idx.actor_label(cp)} at {away_samples[0][2]:.1f}m ({len(away_samples)}/{total_samples} samples)'],
                ))
                break
        # Abrupt snap-turn check (reuses demo_digest FACING_WINDOW / FACING_NEAR across ALL actors).
        yaw_rows = [ap for ap in a_poses if ap.get('by') is not None]
        snapped = False
        for i, a in enumerate(yaw_rows):
            if snapped:
                break
            near_cp = None
            for cp in partners:
                op = idx.pose_at(cp, a['t'])
                if op and _dist3(a['p'], op['p']) <= SNAP_TURN_NEAR:
                    near_cp = cp
                    break
            if near_cp is None:
                continue
            for b in yaw_rows[i + 1:]:
                if b['t'] - a['t'] > SNAP_TURN_WINDOW:
                    break
                turn = abs(_wrap_deg(b['by'] - a['by']))
                if turn >= SNAP_TURN_DEG:
                    hits.append(dict(
                        rule='turned_away', severity='med', tier='rule', tick=a['t'], actor=u,
                        evidence=[f'snap turn {turn:.0f} deg in {b["t"] - a["t"]}t near {idx.actor_label(near_cp)}'],
                    ))
                    snapped = True
                    break

    # 3. contact_without_target (uses real ClipMarkers from motion_corrections.json)
    markers = _load_clip_markers()
    clip_ev_checked = set()
    for c in idx.clips_in(u, t0, t1):
        if c['src'] not in ('ch', 'st'):
            continue
        cname = c['clip']
        cmk = markers.get(cname)
        if not cmk:
            continue
        for mname, msec in cmk.items():
            if mname not in CONTACT_MARKERS:
                continue
            mt = c['t'] + round(msec * 20)
            if mt < t0 - 5 or mt > idx.run['end_tick']:
                continue
            lo, hi = mt - CONTACT_PRE_TICKS, mt + CONTACT_POST_TICKS
            if (cname, mname, mt // 10) in clip_ev_checked:
                continue
            clip_ev_checked.add((cname, mname, mt // 10))
            if any(CONFIRM_EVENT_RE.search(e['msg']) for e in idx.evs(u, lo, hi)):
                continue
            # Check geometric reach to any other actor/person in the window.
            ap = idx.pose_at(u, mt)
            in_reach = False
            if ap:
                r_a = max(0.25, 0.42 * (ap.get('scale') or 1.0))
                for other in idx.run['actors']:
                    if other == u or not idx.alive_at(other, mt):
                        continue
                    op = idx.pose_at(other, mt)
                    if not op or abs(op['t'] - mt) > 60:
                        continue
                    r_o = max(0.25, 0.42 * (op.get('scale') or 1.0))
                    reach = max(CONTACT_REACH_MIN, min(CONTACT_REACH_MAX, r_a + r_o + CONTACT_REACH_SLACK))
                    if _dist3(ap['p'], op['p']) <= reach:
                        in_reach = True
                        break
                if not in_reach and idx.person_near(ap['p'], mt, CONTACT_REACH_MAX):
                    in_reach = True
            if not in_reach and (cname in OFFENSIVE_ACTIONS or not ap or not idx.run['actors']):
                hits.append(dict(
                    rule='contact_without_target', severity='high', tier='rule', tick=mt, actor=u,
                    evidence=[f'clip={cname} marker={mname}@{msec:.2f}s fired without target in reach or contact event'],
                ))
            elif not in_reach and cname in ('offer_bite', 'mouth_feed_pat', 'mouth_feed_peck', 'mouth_feed_press', 'boat_mouth_feed_peck', 'boat_mouth_feed_press', 'braid_rescue_reach'):
                hits.append(dict(
                    rule='contact_without_target', severity='high', tier='rule', tick=mt, actor=u,
                    evidence=[f'clip={cname} marker={mname}@{msec:.2f}s fired with no partner in reach'],
                ))
    # Also catch explicit offensive attack/ram actions with zero hit event (works on .notrace.log too!).
    for ev in idx.evs(u, t0, t1):
        if ev['cat'] == 'action' and ev['msg'].startswith('start '):
            aid = _parse_kv(ev['msg'], 'id') or ''
            if aid in OFFENSIVE_ACTIONS:
                if not any(CONFIRM_EVENT_RE.search(e['msg']) for e in idx.evs(u, ev['t'], ev['t'] + 35)):
                    if not any(h['rule'] == 'contact_without_target' and abs(h['tick'] - ev['t']) < 30 for h in hits):
                        hits.append(dict(
                            rule='contact_without_target', severity='high', tier='rule', tick=ev['t'], actor=u,
                            evidence=[f'offensive action={aid} started with no hit/contact event within 35t'],
                        ))

    # 4. line_mismatch
    # 4a. Selected moment row family vs semantic family (e.g. sad.wait_child -> joy_idle_fond_look_medium).
    if occ['key'].startswith('row:'):
        sem = occ.get('sem') or ''
        row_id = occ['key'][4:]
        sem_fam = sem.split('.', 1)[0] if '.' in sem else ''
        row_fam = row_id.split('_', 1)[0] if '_' in row_id else ''
        if (sem_fam in dd.POSITIVE and row_fam in dd.NEGATIVE | {'fear'}) or (sem_fam in dd.NEGATIVE | {'fear'} and row_fam in dd.POSITIVE):
            hits.append(dict(
                rule='line_mismatch', severity='med', tier='rule', tick=t0, actor=u,
                evidence=[f'semantic={sem} ({sem_fam}) selected opposite row={row_id} ({row_fam})'],
            ))
    # 4b. Spoken line vs face/course/setting invariants.
    for sp in idx.speeches_in(u, t0, t1):
        ev_id = sp.get('event') or ''
        shown = sp.get('shown') or ''
        f_at = idx.face_at(u, sp['t'])
        f_fam = br.face_family(f_at['face'], pres) if f_at else None
        c_at = idx.course_at(u, sp['t'])
        c_fam = dd.COURSE_FAMILIES.get(c_at['kind']) if c_at else None
        # Setting rule: never shy about greeting (run-common-1228.md line 35).
        if ev_id == 'greet_shy' or ('greet' in ev_id and SHY_GREET_ZH_RE.search(shown)):
            hits.append(dict(
                rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                evidence=[f'greeting-shy line violates setting: {ev_id} 「{shown[:36]}」'],
            ))
            continue
        # Setting rule: never fear heights/falling (airborne / lifted / any line fearing a drop).
        if AIR_FEAR_ZH_RE.search(shown) and (ev_id == 'airborne' or ev_id.startswith('lifted') or '掉下去' in shown or '恐高' in shown):
            hits.append(dict(
                rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                evidence=[f'line={ev_id} expresses height/fall fear: 「{shown[:36]}」'],
            ))
            continue
        # Polarity mismatch against active face / course.
        if JOY_LINE_RE.search(ev_id) and (f_fam in dd.NEGATIVE | {'fear'} or c_fam in dd.NEGATIVE | {'fear'}):
            hits.append(dict(
                rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                evidence=[f'joy line={ev_id} while face={f_at["face"] if f_at else "-"}({f_fam}) course={c_at["kind"] if c_at else "-"}'],
            ))
        elif NEG_LINE_RE.search(ev_id) and f_fam in dd.POSITIVE:
            # Exclude benign tearful/bitter-smile tags if authored.
            ftags = set(br.face_tags(f_at['face'], pres)) if f_at else set()
            if not (ftags & {'bittersweet', 'brave'}):
                hits.append(dict(
                    rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                    evidence=[f'negative line={ev_id} while joyful face={f_at["face"]}'],
                ))
        # Referent presence checks (only when run actually contains relevant actors/events).
        if HUMAN_REFERENT_RE.search(ev_id) and idx.run['people']:
            ap = idx.pose_at(u, sp['t'])
            has_person = (ap and idx.person_near(ap['p'], sp['t'], 16.0)) or any(
                re.search(r'human|person|owner|player|attitude', e['msg'], re.I) for e in idx.evs(u, sp['t'] - 100, sp['t'] + 40)
            )
            if not has_person:
                hits.append(dict(
                    rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                    evidence=[f'human/owner line={ev_id} with no person nearby or perceived'],
                ))
        elif CHILD_REFERENT_RE.search(ev_id) and not CHILD_ABSENT_OK_RE.search(ev_id):
            young_stages = lc.YOUNG | {'juvenile'}
            has_child = any((a.get('stage') in young_stages) for aid, a in idx.run['actors'].items() if aid != u)
            if not has_child and any(a.get('stage') not in ('unknown', None) for a in idx.run['actors'].values()):
                hits.append(dict(
                    rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                    evidence=[f'child line={ev_id} with no young actor present in run'],
                ))
        elif FOOD_REFERENT_RE.search(ev_id) and not FOOD_OK_RE.search(ev_id):
            has_food_ev = any(
                e['cat'] in ('meal', 'forage') or re.search(r'eat|food|meal|swallow|feed|bite|apple|bread|grass|carrot|mushroom', e['msg'], re.I)
                for e in idx.evs(u, sp['t'] - 100, sp['t'] + 40)
            )
            if not has_food_ev and idx.run['events']:
                if not any(c['clip'] in ('eat', 'boat_eat', 'braid_eat', 'mouth_item_pick') for c in idx.clips_in(u, sp['t'] - 100, sp['t'] + 40)):
                    hits.append(dict(
                        rule='line_mismatch', severity='med', tier='rule', tick=sp['t'], actor=u,
                        evidence=[f'food line={ev_id} with no meal/forage/eat clip in [t-100, t+40]'],
                    ))

    # 5. missing_end
    if occ.get('broken_reason') == 'missing_end':
        sev = 'med' if occ['key'].startswith(('drive:', 'pair:')) else 'low'
        hits.append(dict(
            rule='missing_end', severity=sev, tier='rule', tick=t1, actor=u,
            evidence=[f'{occ["key"]} reached horizon/exit ({t1 - t0}t) without end/completion event'],
        ))

    return hits


# ---- pose rules: floats, sinks, twitches ---------------------------------------------------------------------------------------

def _lookup_room(clip: str) -> float:
    """Exact match to client LookUp.room(clip)."""
    if clip == 'idle':
        return 1.0
    if clip == 'think':
        return 0.9
    if clip in ('bin_sniff', 'nod'):
        return 0.8
    if clip == 'look_around':
        return 0.7
    return 0.0


def _lookup_goal_deg(rx: float | None, clip: str, grounded: bool, attached: bool) -> float:
    """Target LookUp.lean degrees for the given server pitch, clip and support state."""
    if rx is None or not grounded or attached:
        return 0.0
    u = max(0.0, min(1.0, (-rx - LOOKUP_FROM_DEG) / (LOOKUP_FULL_DEG - LOOKUP_FROM_DEG)))
    return LOOKUP_MOST_DEG * _lookup_room(clip) * u * u * (3.0 - 2.0 * u)


def _lookup_step(lean: float, goal: float, dt: int) -> float:
    """Exact closed-form match to client LookUp.lean exponential easing over dt ticks."""
    ticks = max(0, min(dt, 40))
    if ticks <= 0:
        return lean
    next_lean = lean + (goal - lean) * (1.0 - (1.0 - LOOKUP_EASE) ** ticks)
    return 0.0 if (goal == 0.0 and next_lean < 0.05) else next_lean


def _is_body_surface_part(name: str) -> bool:
    """Exact match to Java LeashRing.bodySurface(name)."""
    return name.startswith('soft_head_slice_') or name.endswith('_body_surface')


def _is_shake_exempt(clip: str | None, behavior: str | None = None, pf: str | None = None,
                     contact: str | None = None) -> bool:
    """True when the active clip, performance, behavior or contact explicitly asks for shaking/chewing/nodding."""
    if contact == 'VIBRATE':
        return True
    cl = (clip or '').lower()
    if cl and any(tok in cl for tok in SHAKE_CLIP_TOKENS):
        return True
    bl = (behavior or '').lower()
    if bl in SHAKE_BEHAVIORS:
        return True
    pl = (pf or '').lower()
    if pl and any(tok in pl for tok in ('tremble', 'shiver', 'chew', 'nod', 'shake', 'vibrate', 'seize')):
        return True
    return False


def _detect_zigzag_reversals(series: list[tuple[int, float]], *, angle: bool, min_swing: float,
                             window: int = TWITCH_WINDOW_TICKS, min_revs: int = TWITCH_MIN_REVERSALS,
                             max_gap: int = TWITCH_MAX_GAP_TICKS, max_jump: float = 2.0) -> list[dict[str, Any]]:
    """Run the same hysteresis peak/trough reversal detector as Java OscillationTracker on a dense series."""
    if len(series) < 5:
        return []
    hits = []
    init = False
    last_t = 0
    last_raw = 0.0
    unwrapped = 0.0
    ext_val = 0.0
    ext_t = 0
    direction = 0
    hist: list[tuple[int, float]] = []
    revs: list[int] = []
    last_emit = -10**9
    for t, raw in series:
        if raw is None or not math.isfinite(raw):
            continue
        if not init or t <= last_t or t - last_t > max_gap:
            init = True
            last_t = t
            last_raw = raw
            unwrapped = raw
            ext_val = raw
            ext_t = t
            direction = 0
            hist = [(t, unwrapped)]
            revs = []
            continue
        delta = _wrap_deg(raw - last_raw) if angle else (raw - last_raw)
        if not angle and abs(delta) > max_jump:
            last_t = t
            last_raw = raw
            unwrapped = raw
            ext_val = raw
            ext_t = t
            direction = 0
            hist = [(t, unwrapped)]
            revs = []
            continue
        last_t = t
        last_raw = raw
        unwrapped += delta
        hist.append((t, unwrapped))
        hist = [item for item in hist if t - item[0] <= window]
        if direction == 0:
            d = unwrapped - ext_val
            if abs(d) >= min_swing:
                direction = 1 if d > 0 else -1
                ext_val, ext_t = unwrapped, t
        elif direction > 0:
            if unwrapped > ext_val:
                ext_val, ext_t = unwrapped, t
            elif ext_val - unwrapped >= min_swing:
                revs.append(ext_t)
                direction = -1
                ext_val, ext_t = unwrapped, t
        else:
            if unwrapped < ext_val:
                ext_val, ext_t = unwrapped, t
            elif unwrapped - ext_val >= min_swing:
                revs.append(ext_t)
                direction = 1
                ext_val, ext_t = unwrapped, t
        revs = [rt for rt in revs if t - rt <= window]
        if len(revs) >= min_revs and t - last_emit >= window:
            vals = [v for _, v in hist]
            span = max(vals) - min(vals) if vals else 0.0
            if span >= min_swing:
                last_emit = t
                hits.append(dict(t=t, revs=len(revs), span=round(span, 3 if not angle else 1)))
    return hits


class PoseSurfaceOracle:
    """Lazy offline pose-worker adapter computing exact client lowest drawn skin Y (incl. clip, lean, hat offsets)."""

    def __init__(self, root: Path = ROOT):
        self.root = root
        self.assets = root / 'src/main/resources/assets/mcyukkuri'
        self.pres_dir = self.assets / 'yukkuri_presentation'
        self._loaded = False
        self._models_meta: dict[str, dict[str, Any]] = {}
        self._pose_cache: dict[tuple[str, str, float], list[tuple[float, float, str]]] = {}
        self._revisions: dict[str, Any] = {}
        self._later: list[dict[str, Any]] = []
        self._fits: dict[str, Any] = {}
        self._living: dict[str, Any] = {}
        self._client = None

    def _ensure_tables(self):
        if self._loaded:
            return
        self._loaded = True
        mc_p = self.pres_dir / 'motion_corrections.json'
        if mc_p.is_file():
            self._revisions = json.loads(mc_p.read_text(encoding='utf-8')).get('models') or {}
        for fname in ('house_ecology.json', 'toilet_contact.json'):
            lp = self.pres_dir / fname
            if lp.is_file():
                self._later.append(json.loads(lp.read_text(encoding='utf-8')).get('models') or {})
        pf_p = self.pres_dir / 'placement_fit.json'
        if pf_p.is_file():
            self._fits = json.loads(pf_p.read_text(encoding='utf-8')).get('models') or {}
        sub_p = self.pres_dir / 'subspecies.json'
        liv_p = self.pres_dir / 'living.json'
        merged = dict(json.loads(sub_p.read_text(encoding='utf-8'))) if sub_p.is_file() else {}
        if liv_p.is_file():
            merged.update(json.loads(liv_p.read_text(encoding='utf-8')).get('variants') or {})
        self._living = merged

    def _client_req(self, payload: dict[str, Any]) -> dict[str, Any]:
        if self._client is None:
            import pose_client
            self._client = pose_client
        return self._client.request(payload)

    def _ensure_model(self, form: str) -> dict[str, Any] | None:
        self._ensure_tables()
        if form in self._models_meta:
            return self._models_meta[form]
        model_path = self.assets / 'yukkuri' / f'{form}.json'
        if not model_path.is_file():
            self._models_meta[form] = None
            return None
        model = json.loads(model_path.read_text(encoding='utf-8'))
        names = [b['name'] for b in model.get('bones') or ()]
        rev = self._revisions.get(form)
        for later in self._later:
            entry = later.get(form)
            if rev and entry and entry.get('bone_names') == names:
                rev = {**rev, 'clips': {**(rev.get('clips') or {}), **(entry.get('clips') or {})}}
        reg = self._client_req({'op': 'register', 'model': model, 'revision': rev, 'fit': self._fits.get(form)})
        spliced = reg['model']
        clips_meta = {}
        for src_key in ('clips', 'behavior_clips'):
            for cname, cdata in (spliced.get(src_key) or {}).items():
                clips_meta[cname] = (bool(cdata.get('loop', False)), max(0.05, float(cdata.get('duration') or 1.0)))
        parts = spliced.get('parts') or []
        rest_verts = spliced.get('vertices') or []
        acc_prefixes = tuple((self._living.get(form) or {}).get('accessory_prefixes') or ())
        info = dict(
            reg_id=reg['id'],
            parts=parts,
            rest_verts=rest_verts,
            acc_prefixes=acc_prefixes,
            clips_meta=clips_meta,
            has_sleep_clip=('sleep' in clips_meta),
            lean_lift_cache={},
        )
        self._models_meta[form] = info
        return info

    def has_sleep_clip(self, form: str) -> bool:
        info = self._ensure_model(form)
        return bool(info and info['has_sleep_clip'])

    def _lean_lift_full(self, info: dict[str, Any], acc: bool) -> float:
        """Exact match to YukkuriModel.contactLift(LookUp.MOST, acc, 0) - contactLift(0, acc, 0)."""
        key = bool(acc)
        if key in info['lean_lift_cache']:
            return info['lean_lift_cache'][key]
        verts = info['rest_verts']
        prefixes = info['acc_prefixes']
        c26, s26 = math.cos(math.radians(LOOKUP_MOST_DEG)), math.sin(math.radians(LOOKUP_MOST_DEG))
        min0 = float('inf')
        min26 = float('inf')
        for p in info['parts']:
            name = p['name']
            if p.get('anatomy') or 'puff' in name:
                continue
            if not acc and prefixes and any(name.startswith(px) for px in prefixes):
                continue
            st, cnt = p['start'], p['count']
            for i in range(st, st + cnt):
                y = verts[i * 8 + 1]
                z = verts[i * 8 + 2]
                y0 = y / 16.0
                y26 = (y * c26 - z * s26) / 16.0
                if y0 < min0:
                    min0 = y0
                if y26 < min26:
                    min26 = y26
        full = 0.0 if (min0 == float('inf') or min26 == float('inf')) else (min0 - min26)
        info['lean_lift_cache'][key] = full
        return full

    def _body_yz(self, info: dict[str, Any], form: str, clip: str, t_sec: float) -> list[tuple[float, float, str]]:
        import base64
        import struct
        cname = clip if clip in info['clips_meta'] else 'idle'
        if cname not in info['clips_meta']:
            return []
        loop, dur = info['clips_meta'][cname]
        tq = (t_sec % dur) if loop else max(0.0, min(t_sec, dur - 1e-4))
        tq = round(tq, 1)
        if loop and tq >= dur:
            tq = 0.0
        elif not loop and tq >= dur:
            tq = max(0.0, dur - 1e-4)
        ckey = (form, cname, tq)
        if ckey in self._pose_cache:
            return self._pose_cache[ckey]
        res = self._client_req({
            'op': 'render', 'id': info['reg_id'], 'action': cname, 'time': tq,
            'expression': 'neutral', 'scale': 1.0, 'vertexFormat': 'float32le',
        })
        raw = base64.b64decode(res['vertices'])
        arr = struct.unpack(f'<{len(raw) // 4}f', raw)
        pts: list[tuple[float, float, str]] = []
        for p in info['parts']:
            name = p['name']
            if p.get('anatomy') or 'puff' in name or not _is_body_surface_part(name):
                continue
            st, cnt = p['start'], p['count']
            # Keep exact vertices (rounded_body_surface is 576 verts; sub-millimetre dedup speeds Python scans).
            seen = set()
            for i in range(st, st + cnt):
                y = arr[i * 8 + 1]
                z = arr[i * 8 + 2]
                bk = (round(y, 2), round(z, 2))
                if bk not in seen:
                    seen.add(bk)
                    pts.append((y, z, name))
        self._pose_cache[ckey] = pts
        return pts

    def lowest_body_y(self, form: str, clip: str, t_sec: float, *, scale: float = 1.0,
                      lean_deg: float = 0.0, acc: bool = True, hl: int = 0,
                      sag_w: float = 1.0, sag_h: float = 1.0, sleep_y: float = 1.0,
                      span_ticks: int = 0) -> tuple[float, str, float] | None:
        info = self._ensure_model(form)
        if info is None:
            return None
        cname = clip if clip in info['clips_meta'] else 'idle'
        if cname not in info['clips_meta']:
            return None
        loop, dur = info['clips_meta'][cname]
        lean_lift = 0.0
        if abs(lean_deg) > 1e-4:
            lean_lift = self._lean_lift_full(info, acc) * (math.sin(math.radians(lean_deg)) / math.sin(math.radians(LOOKUP_MOST_DEG)))
        cl, sl = math.cos(math.radians(lean_deg)), math.sin(math.radians(lean_deg))
        sy_total = sag_h * sleep_y

        def sample_at(ts: float) -> tuple[float, str] | None:
            pts = self._body_yz(info, form, cname, ts)
            if not pts:
                return None
            best_y = float('inf')
            best_part = ''
            for y, z, name in pts:
                yr = scale * (lean_lift + (sy_total * (y / 16.0)) * cl - (sag_w * (z / 16.0)) * sl)
                if yr < best_y:
                    best_y = yr
                    best_part = name
            return None if best_y == float('inf') else (best_y, best_part)

        cur = sample_at(t_sec)
        if cur is None:
            return None
        # Over sparse intervals on a looping clip (e.g. `run` bouncing 0.00 -> 0.07 -> 0.00 in 0.64s),
        # check the cycle's lowest contact height so stride peaks never alias into fake sustained floats.
        if loop and span_ticks > 4 and dur > 0.15:
            dt_s = span_ticks / 20.0
            if dt_s >= dur * 0.5:
                step = max(0.1, dur / 8.0)
                lo_y, lo_part = cur
                hi_y, hi_part = cur
                tt = 0.0
                while tt < dur:
                    alt = sample_at(tt)
                    if alt is not None:
                        if alt[0] < lo_y:
                            lo_y, lo_part = alt
                        if alt[0] > hi_y:
                            hi_y, hi_part = alt
                    tt += step
                # Return the height closest to ground (0) across the cycle: only flags sustained float/sink!
                if lo_y > 0.0:
                    return lo_y, lo_part, lean_lift * scale
                if hi_y < 0.0:
                    return hi_y, hi_part, lean_lift * scale
                return 0.0, lo_part, lean_lift * scale
        return cur[0], cur[1], lean_lift * scale

    def close(self):
        if self._client is None:
            return
        for info in self._models_meta.values():
            if info:
                try:
                    self._client.request({'op': 'release', 'id': info['reg_id']})
                except Exception:
                    pass
        self._models_meta.clear()


def _format_writers(writers_list: list[dict[str, Any]]) -> str:
    ints, goals, acts, drvs = [], [], [], []
    for w in writers_list:
        iid = w.get('intent_id') or (w.get('intent') or {}).get('id') if isinstance(w.get('intent'), dict) else w.get('intent_id')
        imeth = w.get('intent_method') or (w.get('intent') or {}).get('method') if isinstance(w.get('intent'), dict) else w.get('intent_method')
        if iid:
            tok = f'{iid}/{imeth}' if imeth else str(iid)
            if tok not in ints:
                ints.append(tok)
        for g in w.get('goals') or ():
            if g and g not in goals:
                goals.append(str(g))
        act_obj = w.get('act') if isinstance(w.get('act'), dict) else None
        aid = w.get('act_id') or (act_obj.get('id') if act_obj else None)
        aown = w.get('act_owner') or (act_obj.get('owner') if act_obj else None)
        if aid:
            tok = f'{aid}@{aown}' if aown else str(aid)
            if tok not in acts:
                acts.append(tok)
        dv = w.get('drive_cur') or w.get('drive')
        if dv and dv not in drvs:
            drvs.append(str(dv))
    parts = []
    if ints:
        parts.append('int=' + ','.join(ints[:4]))
    if goals:
        parts.append('goals=[' + ','.join(goals[:6]) + ']')
    if acts:
        parts.append('act=' + ','.join(acts[:4]))
    if drvs:
        parts.append('drive=' + ','.join(drvs[:3]))
    return ' '.join(parts) or 'unknown'


def _writers_in(run: dict[str, Any], u: str, lo: int, hi: int, extra: dict[str, Any] | None = None) -> list[dict[str, Any]]:
    rows = (run.get('pose_writers') or {}).get(u) or []
    out = []
    if rows:
        ts = [r['t'] for r in rows]
        i0 = max(0, bisect_right(ts, lo) - 1)
        for r in rows[i0:bisect_right(ts, hi)]:
            if r['t'] <= hi:
                out.append(r)
    if extra:
        out.append(extra)
    return out


def _standing_eligible(snap: dict[str, Any], clip: str) -> bool:
    if snap.get('g') is not True:
        return False
    if snap.get('w') is True or snap.get('wr') is True:
        return False
    if (snap.get('att') or 'free') != 'free' or snap.get('veh'):
        return False
    if (snap.get('contact') or 'NONE') not in ('NONE', ''):
        return False
    hp = snap.get('hp')
    if hp is not None and hp <= 0:
        return False
    cl = (clip or '').lower()
    if cl in NON_STANDING_CLIPS or cl.startswith('predator_'):
        return False
    if (snap.get('act_id') or '') in NON_STANDING_ACTS:
        return False
    if (snap.get('behavior') or '') == 'slide_down':
        return False
    return True


def check_pose_rules(run: dict[str, Any], idx: _RunIndex, *, oracle: PoseSurfaceOracle | None = None) -> list[dict[str, Any]]:
    """Evaluate `floats`, `sinks`, and `twitches` over one RunData."""
    hits: list[dict[str, Any]] = []
    known_models = _strip_known_models()
    own_oracle = False
    if oracle is None:
        oracle = PoseSurfaceOracle(ROOT)
        own_oracle = True
    try:
        for u, actor in run['actors'].items():
            if not actor.get('yukkuri'):
                continue
            form = _resolve_model_id(actor, known_models)
            poses = run['poses'].get(u) or []
            clips_tl = run['clips'].get(u) or []
            clip_ts = [c['t'] for c in clips_tl]

            def clip_info_at(tick: int, snap_anim: str | None = None) -> tuple[str, int]:
                i = bisect_right(clip_ts, tick) - 1
                if i >= 0:
                    return clips_tl[i]['clip'], clips_tl[i]['t']
                return (snap_anim or 'idle'), tick

            # --- 1. twitches (from TraceRecorder k='tw' rows) ---
            tw_seen_buckets: set[tuple[str, int]] = set()
            for tw in (run.get('twitches') or {}).get(u) or ():
                t = int(tw['t'])
                axis = tw.get('axis') or ''
                revs = int(tw.get('revs') or 0)
                span = float(tw.get('span') or 0.0)
                min_sw = TWITCH_MIN_POS if axis.startswith('p') else TWITCH_MIN_DEG
                if revs < TWITCH_MIN_REVERSALS or span < min_sw:
                    continue
                clip_name = tw.get('clip') or clip_info_at(t)[0]
                pf_near = idx.perfs_in(u, t - TWITCH_WINDOW_TICKS, t)
                pf_id = tw.get('pf') or (pf_near[-1]['sem'] if pf_near else '')
                if _is_shake_exempt(clip_name, tw.get('behavior'), pf_id, tw.get('contact')):
                    continue
                bkey = (axis, t // TWITCH_DEDUP_TICKS)
                if bkey in tw_seen_buckets:
                    continue
                tw_seen_buckets.add(bkey)
                writers_str = _format_writers(_writers_in(run, u, t - TWITCH_WINDOW_TICKS, t, tw))
                unit = 'm' if axis.startswith('p') else '°'
                hits.append(dict(
                    rule='twitches', severity='high', tier='rule', tick=t, end_tick=t, actor=u,
                    cause=f'twitch:{axis}:{clip_name}',
                    evidence=[f'axis={axis} revs={revs} span={span}{unit} in <=20t | clip={clip_name} | writers: {writers_str}'],
                ))

            # --- 2. Build merged pose + clip-change timeline for LookUp lean & floats/sinks ---
            if not poses:
                continue
            pose_ts = [p['t'] for p in poses]
            merged_pts: list[tuple[int, dict[str, Any], str, int]] = []
            for p in poses:
                cname, cstart = clip_info_at(p['t'], p.get('animation'))
                merged_pts.append((p['t'], p, cname, cstart))
            # Insert clip-change ticks so fast look-up/clip oscillations are never missed between 40t st samples.
            for c in clips_tl:
                ct = c['t']
                if ct < poses[0]['t'] or ct > poses[-1]['t']:
                    continue
                pi = bisect_right(pose_ts, ct) - 1
                if pi >= 0 and poses[pi]['t'] != ct:
                    merged_pts.append((ct, poses[pi], c['clip'], ct))
            merged_pts.sort(key=lambda x: x[0])

            # Step LookUp lean and evaluate dense zigzag twitches + floats/sinks.
            lean = 0.0
            prev_t: int | None = None
            has_sleep_clip: bool | None = None
            float_run: list[tuple[int, float, str, str, float | None, float, float, bool]] = []
            sink_run: list[tuple[int, float, str, str, float | None, float, float, bool]] = []
            lean_series: list[tuple[int, float]] = []
            axis_series: dict[str, list[tuple[int, float]]] = defaultdict(list)

            def flush_run(buf: list, rule_name: str, is_float: bool):
                if len(buf) < 2:
                    buf.clear()
                    return
                t0, t1 = buf[0][0], buf[-1][0]
                if t1 - t0 < FLOAT_SINK_MIN_TICKS:
                    buf.clear()
                    return
                peak = max(buf, key=lambda x: x[1]) if is_float else min(buf, key=lambda x: x[1])
                _, pgap, pclip, ppart, prx, plean, plift, pacc = peak
                writers_str = _format_writers(_writers_in(run, u, t0, t1))
                cause_tag = (
                    f'lookup_lean:{form}' if (is_float and plean > 1.0 and plift > FLOAT_GAP_BLOCKS)
                    else f'clip:{pclip}:{form}'
                )
                rx_s = f'{prx:.1f}°' if prx is not None else 'n/a'
                hits.append(dict(
                    rule=rule_name, severity='high', tier='rule', tick=t0, end_tick=t1, actor=u,
                    cause=cause_tag,
                    evidence=[
                        f'gap={pgap:+.3f}b ({pgap * 16:+.1f}/16) {(t1 - t0) / 20.0:.2f}s ({t1 - t0}t) '
                        f'{form}/{pclip} rx={rx_s} lean={plean:.1f}° lift={plift:.3f}b acc={int(pacc)} | {writers_str}'
                    ],
                ))
                buf.clear()

            for pt_i, (t, snap, cname, cstart) in enumerate(merged_pts):
                if not idx.alive_at(u, t):
                    flush_run(float_run, 'floats', True)
                    flush_run(sink_run, 'sinks', False)
                    prev_t = t
                    continue
                grounded = (snap.get('g') is True)
                attached = ((snap.get('att') or 'free') != 'free' or bool(snap.get('veh')) or (snap.get('contact') or 'NONE') not in ('NONE', ''))
                rx = snap.get('rx')
                goal = _lookup_goal_deg(rx, cname, grounded, attached)
                if prev_t is None:
                    lean = goal
                else:
                    lean = _lookup_step(lean, goal, t - prev_t)
                prev_t = t
                lean_series.append((t, lean))
                # Track raw dense axes (for DENSE logs, demo subtitles, and clip-lean bounce).
                if snap.get('hy') is not None:
                    axis_series['hy'].append((t, snap['hy']))
                if snap.get('by') is not None:
                    axis_series['by'].append((t, snap['by']))
                if snap.get('yaw') is not None:
                    axis_series['yaw'].append((t, snap['yaw']))
                if rx is not None:
                    axis_series['rx'].append((t, rx))
                axis_series['px'].append((t, snap['p'][0]))
                axis_series['py'].append((t, snap['p'][1]))
                axis_series['pz'].append((t, snap['p'][2]))

                if len(merged_pts) < 2 or not _standing_eligible(snap, cname):
                    flush_run(float_run, 'floats', True)
                    flush_run(sink_run, 'sinks', False)
                    continue
                if has_sleep_clip is None:
                    has_sleep_clip = oracle.has_sleep_clip(form)
                t_sec = max(0.0, (t - (snap['anim_start'] if snap.get('anim_start') is not None else cstart)) / 20.0)
                sleep_y = 0.96 if (not has_sleep_clip and (snap.get('behavior') or '') == 'sleep') else 1.0
                # Pass held span length for this clip so looping stride bounces never alias into fake sustained floats.
                next_same = (merged_pts[pt_i + 1][0] - t) if (pt_i + 1 < len(merged_pts) and merged_pts[pt_i + 1][2] == cname) else 0
                span_t = max(0, t - cstart, next_same)
                res = oracle.lowest_body_y(
                    form, cname, t_sec,
                    scale=float(snap.get('scale') or 1.0),
                    lean_deg=lean, acc=bool(snap.get('acc', True)), hl=int(snap.get('hl', 0)),
                    sleep_y=sleep_y, span_ticks=span_t,
                )
                if res is None:
                    flush_run(float_run, 'floats', True)
                    flush_run(sink_run, 'sinks', False)
                    continue
                min_y_rel, worst_part, lean_lift = res
                gy_off = (snap['p'][1] - snap['gy']) if snap.get('gy') is not None else 0.0
                gap = gy_off + min_y_rel
                if gap > FLOAT_GAP_BLOCKS:
                    float_run.append((t, gap, cname, worst_part, rx, lean, lean_lift, bool(snap.get('acc', True))))
                    flush_run(sink_run, 'sinks', False)
                elif gap < -SINK_DEPTH_BLOCKS:
                    sink_run.append((t, gap, cname, worst_part, rx, lean, lean_lift, bool(snap.get('acc', True))))
                    flush_run(float_run, 'floats', True)
                else:
                    flush_run(float_run, 'floats', True)
                    flush_run(sink_run, 'sinks', False)
            flush_run(float_run, 'floats', True)
            flush_run(sink_run, 'sinks', False)

            # --- 3. Dense-series zigzag twitches (handles DENSE logs, demo subtitles, and LookUp lean bounce) ---
            check_axes = [('lean', False, TWITCH_MIN_DEG)] + [
                (ax, ax in ('hy', 'by', 'yaw'), TWITCH_MIN_POS if ax.startswith('p') else TWITCH_MIN_DEG)
                for ax in ('hy', 'rx', 'by', 'yaw', 'px', 'py', 'pz')
            ]
            for ax, is_ang, min_sw in check_axes:
                pts = lean_series if ax == 'lean' else axis_series.get(ax) or []
                if len(pts) < 5:
                    continue
                # Deduplicate same tick keeping latest value.
                dedup: dict[int, float] = {}
                for pt_t, pt_v in pts:
                    dedup[pt_t] = pt_v
                ordered = sorted(dedup.items())
                for zh in _detect_zigzag_reversals(ordered, angle=is_ang, min_swing=min_sw,
                                                   max_jump=(2.0 if ax.startswith('p') else float('inf'))):
                    t = zh['t']
                    bkey = (ax, t // TWITCH_DEDUP_TICKS)
                    if bkey in tw_seen_buckets:
                        continue
                    clip_name = clip_info_at(t)[0]
                    pf_near = idx.perfs_in(u, t - TWITCH_WINDOW_TICKS, t)
                    pf_id = pf_near[-1]['sem'] if pf_near else ''
                    p_at = idx.pose_at(u, t)
                    if _is_shake_exempt(clip_name, (p_at or {}).get('behavior'), pf_id, (p_at or {}).get('contact')):
                        continue
                    tw_seen_buckets.add(bkey)
                    writers_str = _format_writers(_writers_in(run, u, t - TWITCH_WINDOW_TICKS, t))
                    unit = 'm' if ax.startswith('p') else '°'
                    hits.append(dict(
                        rule='twitches', severity='high', tier='rule', tick=t, end_tick=t, actor=u,
                        cause=f'twitch:{ax}:{clip_name}',
                        evidence=[f'axis={ax} revs={zh["revs"]} span={zh["span"]}{unit} in <=20t | clip={clip_name} | writers: {writers_str}'],
                    ))
    finally:
        if own_oracle:
            oracle.close()
    return hits


def cut_occurrences(run: dict[str, Any], *, pose_oracle: PoseSurfaceOracle | None = None) -> list[dict[str, Any]]:
    """Cut a RunData into occurrences keyed by `row:<row>`, `drive:<domain:intent>`, and `pair:<kind>`."""
    pres = _load_pres()
    idx = _RunIndex(run)
    occs: list[dict[str, Any]] = []
    run_end = run['end_tick']

    # 1. Performance rows (`row:<row_id>`).
    for pf in run['perfs']:
        u, t = pf['u'], pf['t']
        row_id = pf['row'] or pf['sem'] or 'unknown'
        sem = pf['sem']
        dur = _row_duration_ticks(row_id, pres)
        end_t = min(run_end, t + dur)
        # Extend through any speech spoken by the actor on this performance.
        sp_near = idx.speeches_in(u, t - 2, t + 40)
        for sp in sp_near:
            if sp['end_t'] > end_t:
                end_t = min(run_end, sp['end_t'])
        # Stop early if actor dies or unloads.
        actor = run['actors'].get(u) or {}
        if actor.get('died') is not None and t < actor['died'] < end_t:
            end_t = actor['died']
        cause_t, cause_txt = _find_cause(idx, u, t, f'perform {sem}')
        # Partners from explicit event references; only fall back to nearest for genuinely addressed interpersonal rows.
        partners = []
        addressed = False
        for ev in idx.evs(u, t - 20, end_t):
            for pu in _extract_partners(ev['msg'], u):
                if pu not in partners:
                    partners.append(pu)
                    addressed = True
        if not partners and sem and any(k in sem for k in ('greet', 'call', 'care_accept', 'kin_feed', 'contest', 'sumo', 'puff', 'offer', 'beg')):
            nc = _nearest_counterpart(idx, u, t)
            if nc:
                partners.append(nc)
                addressed = True
        expects_ans = _row_expects_answer(sem, pres)
        answered, ans_detail = (_check_partner_answer(idx, u, partners, t, end_t, 'call' in sem or 'hail' in sem)
                                if expects_ans else (True, ''))
        broken_reason = ''
        if not pf['shown']:
            broken_reason = 'not_shown'
        elif actor.get('died') is not None and t <= actor['died'] <= end_t:
            broken_reason = 'actor_died'
        elif expects_ans and partners and not answered:
            broken_reason = 'missing_partner_answer'
        occs.append(dict(
            key=f'row:{row_id}', kind='row', sem=sem, row=row_id,
            actor=u, partners=partners, addressed=addressed, cause_tick=cause_t, start_tick=t, end_tick=max(t, end_t),
            cause_text=cause_txt, end_text=f'shown={pf["shown"]}' + (f' ({broken_reason})' if broken_reason else ' clip_end'),
            broken_reason=broken_reason, expects_answer=expects_ans, partner_answered=answered, partner_detail=ans_detail,
            line_hint=pf.get('line') or '', face_hint=pf.get('face') or '',
        ))

    # 2. Drives (`drive:<domain:intent>`).
    drive_starts_by_u: dict[str, list[tuple[int, str, str, str, str]]] = defaultdict(list)
    drive_clears_by_u: dict[str, list[tuple[int, str]]] = defaultdict(list)
    drive_ends_by_u: dict[str, list[tuple[int, str, str, int]]] = defaultdict(list)
    drive_declines_by_u: dict[str, list[tuple[int, str, str]]] = defaultdict(list)
    for ev in run['events']:
        msg = ev['msg']
        if 'drive evaluated ' in msg:
            m = DRIVE_EVAL_RE.search(msg)
            if m:
                from_k = _clean_key(m[1])
                to_k = _clean_key(m[2])
                if to_k == 'null' and from_k and from_k != 'null':
                    drive_clears_by_u[ev['u']].append((ev['t'], from_k))
                elif to_k and to_k != 'null':
                    wm = DRIVE_WHY_RE.search(msg)
                    drive_starts_by_u[ev['u']].append((ev['t'], to_k, wm[1] if wm else (m[3] or '')[:80], msg[:120], from_k))
        elif 'drive ended ' in msg:
            m = DRIVE_END_RE.search(msg)
            if m:
                drive_ends_by_u[ev['u']].append((ev['t'], _clean_key(m[1]), m[2], int(m[3])))
        elif 'drive declined ' in msg:
            m = DRIVE_DECLINED_RE.search(msg)
            if m:
                drive_declines_by_u[ev['u']].append((ev['t'], _clean_key(m[1]), m[2]))

    for u, starts in drive_starts_by_u.items():
        starts.sort(key=lambda x: x[0])
        ends = sorted(drive_ends_by_u.get(u, ()), key=lambda x: x[0])
        end_ts = [e[0] for e in ends]
        clears = sorted(drive_clears_by_u.get(u, ()), key=lambda x: x[0])
        clear_ts = [c[0] for c in clears]
        declines = sorted(drive_declines_by_u.get(u, ()), key=lambda x: x[0])
        decl_ts = [d[0] for d in declines]
        actor = run['actors'].get(u) or {}
        # Track recent non-done starts per drive key to detect rapid restart loops.
        recent_starts: dict[str, list[tuple[int, bool]]] = defaultdict(list)
        for i, (t, key, why, raw_msg, _from_k) in enumerate(starts):
            next_start = starts[i + 1][0] if i + 1 < len(starts) else run_end
            next_from = starts[i + 1][4] if i + 1 < len(starts) else ''
            horizon = min(run_end, next_start, t + DRIVE_SLICE_MAX_TICKS)
            end_t, end_reason, explicit = horizon, '', False
            j = bisect_left(end_ts, t)
            while j < len(ends) and ends[j][0] <= horizon:
                if ends[j][1] == key:
                    end_t, end_reason, explicit = ends[j][0], ends[j][2], True
                    break
                j += 1
            if not explicit:
                jc = bisect_left(clear_ts, t)
                while jc < len(clears) and clears[jc][0] <= horizon:
                    if clears[jc][1] == key:
                        end_t, end_reason, explicit = clears[jc][0], 'cleared', True
                        break
                    jc += 1
            if not explicit:
                jd = bisect_left(decl_ts, t)
                while jd < len(declines) and declines[jd][0] <= min(horizon, t + 10):
                    if declines[jd][1] == key:
                        end_t, end_reason, explicit = declines[jd][0], 'declined', True
                        break
                    jd += 1
            if not explicit and i + 1 < len(starts) and next_start <= t + DRIVE_SLICE_MAX_TICKS and next_from == key:
                end_t, end_reason, explicit = next_start, 'switched', True
            elif not explicit and horizon == t + DRIVE_SLICE_MAX_TICKS and horizon < run_end:
                end_t, end_reason, explicit = horizon, 'long_running', True
            # Collect ONLY real hard failures belonging to this drive slice (skip normal preemption / approach_ended,
            # and skip events on the boundary tick `end_t` belonging to the next drive that just replaced this one).
            fail_why = ''
            made_progress = end_reason.lower() == 'done'
            slice_hi = end_t - 1 if (end_t > t and end_reason.startswith(('drive_invalid', 'switched', 'cleared', 'drive_switch'))) else end_t
            for ev in idx.evs(u, t, slice_hi):
                if ev['cat'] == 'meal' and ev['msg'].startswith(('swallowed ', 'received ', 'full ')):
                    made_progress = True
                elif ev['cat'] == 'family' and ev['msg'].startswith(('feed mash ', 'feed handed ', 'housed by ')):
                    made_progress = True
                elif ev['cat'] == 'intent' and ev['msg'].startswith('end '):
                    res = _parse_kv(ev['msg'], 'result') or ''
                    if _is_hard_fail(res):
                        rs = re.search(r'reasons=\[([^\]]*)\]', ev['msg'])
                        cand = rs[1].split(',')[0].strip() if rs and rs[1].strip() else res
                        if not _is_benign_stop(cand):
                            fail_why = cand
                elif ev['cat'] == 'action' and (
                    ev['msg'].startswith('refused ')
                    or (ev['msg'].startswith('end ') and _is_hard_fail(_parse_kv(ev['msg'], 'outcome') or ''))
                ):
                    r = _parse_kv(ev['msg'], 'reason') or _parse_kv(ev['msg'], 'why') or _parse_kv(ev['msg'], 'outcome') or ''
                    if r and _is_hard_fail(r) and not _is_benign_stop(r) and not fail_why:
                        fail_why = r
            # A graze/feed step often finishes via `goal_stop` right before `life:resume` swallows the grass.
            if not made_progress and end_reason.lower() == 'goal_stop' and key.startswith(('forage:', 'habitat:')):
                if any(e['cat'] == 'meal' and e['msg'].startswith('swallowed ') for e in idx.evs(u, end_t, end_t + 60)):
                    made_progress = True
            hist = [h for h in recent_starts[key] if t - h[0] <= RESTART_LOOP_WINDOW]
            completed = made_progress
            hist.append((t, completed))
            recent_starts[key] = hist
            non_done_restarts = sum(1 for _, ok in hist if not ok)
            if actor.get('died') is not None and t <= actor['died'] <= end_t:
                broken_reason = 'actor_died'
            elif _is_hard_fail(end_reason):
                broken_reason = end_reason
            elif non_done_restarts >= RESTART_LOOP_MIN and not completed:
                broken_reason = 'restart_loop'
            elif fail_why and not _is_benign_stop(end_reason):
                broken_reason = fail_why
            elif not explicit and (run_end - t) > TAIL_GRACE_TICKS:
                broken_reason = 'missing_end'
            else:
                broken_reason = ''
            partners = []
            for ev in idx.evs(u, t, end_t):
                for pu in _extract_partners(ev['msg'], u):
                    if pu not in partners:
                        partners.append(pu)
            cause_t, cause_txt = _find_cause(idx, u, t, f'drive {key} why={why}')
            occs.append(dict(
                key=f'drive:{key}', kind='drive', sem='', row='',
                actor=u, partners=partners, addressed=bool(partners), cause_tick=cause_t, start_tick=t, end_tick=max(t, end_t),
                cause_text=cause_txt, end_text=end_reason or ('missing_end' if broken_reason == 'missing_end' else 'open_at_tail'),
                broken_reason=broken_reason, expects_answer=False, partner_answered=True, partner_detail='',
            ))

    # 3. Pair acts (`pair:<kind>`).
    for ev in run['events']:
        pa = _pair_act_kind(ev['cat'], ev['msg'])
        if pa is None:
            continue
        pkind, req_ans, horizon = pa
        u, t = ev['u'], ev['t']
        partners = _extract_partners(ev['msg'], u)
        if not partners:
            nc = _nearest_counterpart(idx, u, t, ANSWER_DIST_CALL if pkind == 'pair:greet' else ANSWER_DIST_NORMAL)
            if nc:
                partners.append(nc)
        end_t = min(run_end, t + horizon)
        explicit, end_txt = False, ''
        watch_evs = sorted((e for wu in [u] + partners for e in idx.evs(wu, t + 1, end_t)), key=lambda e: e['t'])
        for later in watch_evs:
            lm = later['msg']
            if pkind == 'pair:greet' and (
                'greet answer' in lm
                or ('greet reflex' in lm and u in lm)
                or (f'drive ended key=social:answer@{u}' in lm and 'reason=done' in lm)
                or (later['u'] == u and 'greeted=true' in lm)
            ):
                end_t, explicit, end_txt = later['t'], True, 'greet_answered'
                break
            if pkind.startswith('pair:bout:') and ('sumo completed' in lm or 'bout ended' in lm or 'contest end' in lm):
                end_t, explicit, end_txt = later['t'], True, lm[:48]
                break
            if pkind == 'pair:contest' and ('contest end' in lm or 'contest puff' in lm or 'gave_up' in lm):
                end_t, explicit, end_txt = later['t'], True, lm[:48]
                break
            if pkind == 'pair:courtship' and ('courtship release' in lm or 'conceive' in lm or 'aborted' in lm or 'refused' in lm):
                end_t, explicit, end_txt = later['t'], True, lm[:48]
                break
            if pkind == 'pair:carry' and ('set down' in lm or 'release' in lm or 'dropped' in lm):
                end_t, explicit, end_txt = later['t'], True, lm[:48]
                break
            if pkind == 'pair:puff' and 'puff response=' in lm:
                end_t, explicit, end_txt = later['t'], True, lm[:48]
                break
        if not explicit and pkind in ('pair:feed', 'pair:groom', 'pair:nuzzle', 'pair:sing', 'pair:dance', 'pair:exercise', 'pair:attack', 'pair:play', 'pair:offer'):
            explicit, end_txt = True, 'event_logged'
        answered, ans_detail = (_check_partner_answer(idx, u, partners, t, end_t, pkind == 'pair:greet')
                                if req_ans else (True, ''))
        broken_reason = ''
        if 'refused' in ev['msg'] or 'aborted' in end_txt:
            broken_reason = _parse_kv(end_txt or ev['msg'], 'reason') or 'refused'
        elif not explicit and (run_end - t) > TAIL_GRACE_TICKS:
            broken_reason = 'missing_end'
        elif req_ans and partners and not answered:
            broken_reason = 'missing_partner_answer'
        cause_t, cause_txt = _find_cause(idx, u, t, f'[{ev["cat"]}] {ev["msg"][:100]}')
        occs.append(dict(
            key=pkind, kind='pair', sem='', row='',
            actor=u, partners=partners, addressed=True, cause_tick=cause_t, start_tick=t, end_tick=max(t, end_t),
            cause_text=cause_txt, end_text=end_txt or ('missing_end' if broken_reason == 'missing_end' else 'open_at_tail'),
            broken_reason=broken_reason, expects_answer=req_ans, partner_answered=answered, partner_detail=ans_detail,
        ))

    # Evaluate pose rules (floats, sinks, twitches) as dedicated occurrences so nothing is double-counted or dropped.
    pose_hits = check_pose_rules(run, idx, oracle=pose_oracle)
    for ph in pose_hits:
        u = ph['actor']
        t0 = int(ph['tick'])
        t1 = int(ph.get('end_tick', t0))
        occs.append(dict(
            key=f'pose:{ph["rule"]}', kind='pose', sem='', row='',
            actor=u, partners=[], addressed=False, cause_tick=t0, start_tick=t0, end_tick=max(t0, t1),
            cause_text=ph.get('cause') or ph['rule'], end_text=f'{ph["rule"]} ({t1 - t0}t)',
            broken_reason=ph.get('cause') or ph['rule'], expects_answer=False, partner_answered=True, partner_detail='',
            _pose_hit=ph,
        ))

    # Evaluate existing + 5 new rules on every occurrence, compute wholeness & badness score.
    pres_data = _load_pres()
    for occ in occs:
        parts = [occ['actor']] + occ['partners']
        if occ['kind'] == 'pose':
            all_hits = [occ.pop('_pose_hit')]
        else:
            existing = idx.hits_in(parts, occ['cause_tick'] - 10, occ['end_tick'] + 10)
            new_hits = _check_new_rules(idx, occ, pres_data)
            all_hits = existing + new_hits
        occ['hits'] = all_hits
        sev_sum = sum(SEVERE_WEIGHT.get(h.get('severity', 'low'), 0.5) for h in all_hits)
        if occ['broken_reason']:
            occ['status'] = 'broken'
            sev_sum += 1.5 if occ['broken_reason'] == 'not_shown' else (1.0 if occ['broken_reason'] == 'missing_end' else 2.0)
        elif any(h.get('tier', 'rule') != 'hint' for h in all_hits):
            occ['status'] = 'suspicious'
        else:
            occ['status'] = 'whole'
        occ['badness'] = round(sev_sum, 2)
        occ['duration_s'] = round(max(0, occ['end_tick'] - occ['start_tick']) / 20.0, 2)
        occ['card'] = build_card(idx, occ)
    return occs


# ---- text cards ----------------------------------------------------------------------------------------------------------------

def build_card(idx: _RunIndex, occ: dict[str, Any]) -> dict[str, Any]:
    """Self-contained card readable by a person or judging model without opening any log."""
    run = idx.run
    u = occ['actor']
    a = run['actors'].get(u) or {}
    t0, t1 = occ['cause_tick'], occ['end_tick']
    p0 = idx.pose_at(u, occ['start_tick'])
    who = f'{a.get("form") or a.get("species") or "?"} {a.get("stage") or "?"} #{u[:6]} | traits: {_fmt_traits(a.get("traits"))} | {_fmt_needs(p0["need"] if p0 else None, p0["hp"] if p0 else None)}'
    others = []
    for cp in occ['partners'][:3]:
        ca = run['actors'].get(cp) or {}
        cp0 = idx.pose_at(cp, occ['start_tick'])
        others.append(f'{ca.get("form") or ca.get("species") or "?"} {ca.get("stage") or "?"} #{cp[:6]} | traits: {_fmt_traits(ca.get("traits"))} | {_fmt_needs(cp0["need"] if cp0 else None, cp0["hp"] if cp0 else None)}')

    # Before context: course, seen people, last face/clip, cause.
    c_prev = idx.course_at(u, max(0, occ['start_tick'] - 1))
    f_prev = idx.face_at(u, max(0, occ['start_tick'] - 1))
    cl_prev = idx.clip_at(u, max(0, occ['start_tick'] - 1))
    seen = list((p0 or {}).get('seen') or ())
    if not seen and p0:
        pn = idx.person_near(p0['p'], occ['start_tick'])
        if pn:
            seen.append(f'person:{pn[0][:6]}@{pn[1]:.1f}m')
    before = f'cause={occ["cause_text"]}; prev_clip={(cl_prev or {}).get("clip", "-")}; prev_face={(f_prev or {}).get("face", "-")}; course={(c_prev or {}).get("kind", "-")}' + (f'; seen={",".join(s[:8] for s in seen)}' if seen else '')

    # Second-by-second timeline (up to 16 steps so cards stay concise).
    dur = max(1, t1 - t0)
    step = 20 if dur <= 320 else max(20, (dur // 14) // 20 * 20)
    lines = []
    main_cp = occ['partners'][0] if occ['partners'] else None
    t = t0
    while t <= t1:
        cl = idx.clip_at(u, t)
        fc = idx.face_at(u, t)
        sp = idx.speeches_in(u, max(t0, t - step + 1), t) if t > t0 else idx.speeches_in(u, t - 2, t)
        ap = idx.pose_at(u, t)
        parts = [f't{(t - occ["start_tick"]) / 20.0:+.1f}s: clip={(cl or {}).get("clip", "-")} face={(fc or {}).get("face", "-")}']
        if sp:
            txt = (sp[-1].get('shown') or sp[-1].get('event') or '')[:36]
            parts.append(f'line=「{txt}」')
        if main_cp:
            op = idx.pose_at(main_cp, t)
            if ap and op:
                d = _dist_xz(ap['p'], op['p'])
                b = _bearing_deg(ap['p'], op['p'])
                yaw_s = f' yaw_err={abs(_wrap_deg(ap["by"] - b)):.0f}°' if ap.get('by') is not None else ''
                parts.append(f'| partner: {d:.1f}m dir={b:.0f}°{yaw_s}')
            cp_sp = idx.speeches_in(main_cp, max(t0, t - step + 1), t)
            cp_fc = idx.face_at(main_cp, t)
            cp_cl = idx.clip_at(main_cp, t)
            if cp_sp or cp_cl or cp_fc:
                parts.append(f'did={((cp_cl or {}).get("clip", "-"))}/{((cp_fc or {}).get("face", "-"))}' + (f'「{cp_sp[-1]["shown"][:20]}」' if cp_sp and cp_sp[-1].get('shown') else ''))
        lines.append(' '.join(parts))
        if t == t1:
            break
        t = min(t1, t + step)

    return dict(
        run=run['label'], tier=run['tier'], key=occ['key'], sem=occ.get('sem', ''),
        status=occ['status'], broken_reason=occ['broken_reason'],
        span=f't={t0}..{t1} ({occ["duration_s"]}s)',
        who=who, others=others, before=before, timeline=lines,
        end=occ['end_text'], badness=occ['badness'],
        hits=[f'[{h["severity"]}] {h["rule"]}: {(h.get("evidence") or [""])[0][:200]}' for h in occ['hits'][:8]],
        missing_signals=run['missing_signals'],
    )


# ---- offline 4-8 frame strip rendering -----------------------------------------------------------------------------------------

def _pick_frame_ticks(occ: dict[str, Any], idx: _RunIndex) -> list[int]:
    """Choose 4 (short), 6 (medium), or 8 (long) representative ticks across the occurrence."""
    t0, t1 = occ['cause_tick'], occ['end_tick']
    dur_s = max(0.0, (t1 - t0) / 20.0)
    n = 4 if dur_s <= 3.0 else (6 if dur_s <= 8.0 else 8)
    if t1 <= t0:
        return [t0] * 4
    # Seed with cause, start, end, and rule-hit/speech ticks, then fill evenly.
    anchors = {t0, occ['start_tick'], t1}
    for h in occ['hits'][:2]:
        if t0 <= h.get('tick', -1) <= t1:
            anchors.add(int(h['tick']))
    for sp in idx.speeches_in(occ['actor'], t0, t1)[:2]:
        anchors.add(int(sp['t']))
    ticks = sorted(anchors)
    while len(ticks) < n:
        # Insert midpoint of widest gap.
        gaps = [(ticks[i + 1] - ticks[i], i) for i in range(len(ticks) - 1)]
        if not gaps:
            break
        _, bi = max(gaps)
        mid = (ticks[bi] + ticks[bi + 1]) // 2
        if mid in anchors:
            break
        anchors.add(mid)
        ticks = sorted(anchors)
    if len(ticks) > n:
        # Evenly pick n keeping first and last.
        sel = [ticks[round(i * (len(ticks) - 1) / (n - 1))] for i in range(n)]
        ticks = sorted(set(sel))
        while len(ticks) < 4:
            ticks.append(t1)
    return ticks


def _resolve_model_id(actor: dict[str, Any], known_models: set[str]) -> str:
    for cand in (actor.get('form'), actor.get('species')):
        if cand and cand in known_models:
            return cand
    return 'reimu'


def _safe_face(model_id: str, face: str | None) -> str:
    if not face or face == 'none':
        return 'neutral'
    tex_dir = ASSETS / 'textures/entity' / model_id
    if (tex_dir / f'{face}.png').is_file():
        return face
    return 'neutral'


def _safe_clip(model_id: str, clip: str | None) -> str:
    if not clip or clip == 'none':
        return 'idle'
    try:
        preview.resolved_clip(ROOT, model_id, clip)
        return clip
    except Exception:
        return 'idle'


def _item_to_prop(hold: dict | None) -> str | None:
    if not isinstance(hold, dict):
        return None
    mouth = hold.get('mouth') or ()
    avail = _available_props()
    for entry in mouth:
        raw = ''
        if isinstance(entry, dict):
            raw = str(entry.get('item') or '')
        elif isinstance(entry, list) and entry and isinstance(entry[0], dict):
            raw = str(entry[0].get('item') or '')
        name = raw.split(':', 1)[-1]
        prop = ITEM_PROP_MAP.get(name) or (name if name in avail else None)
        if prop and prop in avail:
            return prop
    return None


class _StripServer:
    """Persistent `render_preview_strip.cjs --serve` child keeping the warm Java pose worker alive across all strips."""

    def __init__(self, node: str):
        self.node = node
        self.proc: subprocess.Popen | None = None

    def __enter__(self) -> '_StripServer':
        return self

    def _ensure(self):
        if self.proc is not None and self.proc.poll() is None:
            return
        self.proc = subprocess.Popen(
            [self.node, str(ROOT / 'scripts/render_preview_strip.cjs'), '--serve'],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            text=True, encoding='utf-8', bufsize=1,
        )

    def __call__(self, job_path: Path):
        self._ensure()
        assert self.proc is not None and self.proc.stdin is not None and self.proc.stdout is not None
        self.proc.stdin.write(str(job_path) + '\n')
        self.proc.stdin.flush()
        reply = self.proc.stdout.readline()
        if not reply:
            err = self.proc.stderr.read() if self.proc.stderr else ''
            raise RuntimeError(f'render_preview_strip --serve exited unexpectedly: {err[:400]}')
        data = json.loads(reply)
        if not data.get('ok'):
            raise RuntimeError(data.get('error') or 'render_preview_strip --serve failed')

    def __exit__(self, *_exc):
        if self.proc is None:
            return
        try:
            if self.proc.stdin:
                self.proc.stdin.close()
            self.proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        finally:
            self.proc = None


def render_occurrence_strip(idx: _RunIndex, occ: dict[str, Any], out_png: Path, work_root: Path,
                            node: str, known_models: set[str], runner=None) -> bool:
    """Render an offline 4-8 frame strip via preview.raster + render_preview_strip.cjs (no game, no film)."""
    run = idx.run
    ticks = _pick_frame_ticks(occ, idx)
    part_ids = [occ['actor']] + [p for p in occ['partners'] if p != occ['actor']][:3]
    # Filter to yukkuri actors we actually have models for.
    part_ids = [u for u in part_ids if (run['actors'].get(u) or {}).get('yukkuri', True)]
    if not part_ids:
        return False

    # Center coordinates around average position of frame 0 so floats stay small.
    origin = None
    for u in part_ids:
        p = idx.pose_at(u, ticks[0])
        if p and p.get('p'):
            origin = p['p']
            break
    if origin is None:
        origin = (0.0, 0.0, 0.0)

    pres = _load_pres()
    row_clips = []
    if occ.get('row'):
        spec = (pres.get('moments') or {}).get(occ['row']) or (pres.get('moments') or {}).get(occ['row'].split('~', 1)[0])
        if spec:
            row_clips = [st.get('clip') for st in (spec.get('steps') or ()) if st.get('clip')]
    estimated = (run['tier'] == 'notrace+checks')
    library = json.loads((PRES_DIR / 'face_library.json').read_text(encoding='utf-8'))
    selectable_cache: dict[str, set[str]] = {}
    for u in part_ids:
        mid = _resolve_model_id(run['actors'].get(u) or {}, known_models)
        if mid not in selectable_cache:
            selectable_cache[mid] = set((library.get('models') or {}).get(mid, {}).get('selectable') or ('neutral',))

    actors_spec = []
    textures = []
    min_x = min_z = 1e9
    max_x = max_z = -1e9
    main_yaw_sum = 0.0
    main_yaw_n = 0
    captions = []
    for k, u in enumerate(part_ids):
        info = run['actors'].get(u) or {}
        mid = _resolve_model_id(info, known_models)
        stage_scale = fs._STAGE_SCALE.get(info.get('stage') or 'adult', 1.0)
        p_first = idx.pose_at(u, ticks[0])
        scale = float((p_first or {}).get('scale') or stage_scale)
        a_obj, images = preview.actor(mid, None, 'idle', [0, 0, 0], ROOT)
        a_obj['scale'] = scale
        track, c_sched, c_times, f_track = [], [], [], []
        used_faces = {'neutral'}
        for fi, t in enumerate(ticks):
            p = idx.pose_at(u, t)
            if p and p.get('p'):
                rx = (p['p'][0] - origin[0]) * 16.0
                ry = (p['p'][1] - origin[1]) * 16.0
                rz = (p['p'][2] - origin[2]) * 16.0
            else:
                rx, ry, rz = k * 18.0, 0.0, 0.0
            min_x, max_x = min(min_x, rx - 10), max(max_x, rx + 10)
            min_z, max_z = min(min_z, rz - 10), max(max_z, rz + 10)
            if p and p.get('by') is not None:
                model_yaw = 180.0 - float(p['by'])
            elif k == 0 and len(part_ids) > 1:
                op = idx.pose_at(part_ids[1], t)
                if p and op and _dist_xz(p['p'], op['p']) > 0.1:
                    model_yaw = 180.0 - _bearing_deg(p['p'], op['p'])
                else:
                    model_yaw = 0.0
            elif k > 0 and p_first and p:
                ap = idx.pose_at(part_ids[0], t)
                if ap and _dist_xz(p['p'], ap['p']) > 0.1:
                    model_yaw = 180.0 - _bearing_deg(p['p'], ap['p'])
                else:
                    model_yaw = 180.0
            else:
                model_yaw = 0.0
            if k == 0:
                main_yaw_sum += model_yaw
                main_yaw_n += 1
            track.append([round(rx, 2), round(ry, 2), round(rz, 2), round(model_yaw, 2)])
            cl = idx.clip_at(u, t)
            raw_clip = cl['clip'] if cl else ((row_clips[min(fi, len(row_clips) - 1)] if k == 0 and row_clips else 'idle'))
            clip_id = _safe_clip(mid, raw_clip)
            c_sched.append(clip_id)
            cdur = max(0.05, float(preview.resolved_clip(ROOT, mid, clip_id).get('duration') or 1.0))
            elapsed = ((t - cl['t']) / 20.0) if cl else (fi * 0.45)
            c_times.append(round(min(elapsed % cdur, cdur - 1e-3), 3))
            fc = idx.face_at(u, t)
            raw_face = fc['face'] if fc else 'neutral'
            if raw_face not in selectable_cache[mid]:
                raw_face = 'neutral'
            face_id = _safe_face(mid, raw_face)
            f_track.append(face_id)
            used_faces.add(face_id)
            if k == 0:
                captions.append(f't{(t - occ["start_tick"]) / 20.0:+.1f}s {clip_id} / {face_id}')
        # Load face textures for every face used on this actor.
        face_names = sorted(used_faces | {ph for f in list(used_faces) for ph in (library.get('animations') or {}).get(f, {}).get('frames', ())})
        tex_dir = ASSETS / 'textures/entity' / mid
        face_names = [fn for fn in face_names if (tex_dir / f'{fn}.png').is_file()] or ['neutral']
        a_obj['faceSlots'] = {fn: len(textures) + i for i, fn in enumerate(face_names)}
        images = [(tex_dir / f'{fn}.png', None, [0, 0], [1, 1]) for fn in face_names]
        a_obj['slots'] = list(range(len(textures), len(textures) + len(images)))
        textures.extend(images)
        a_obj.update(clip=c_sched[0], clipSchedule=c_sched, clipTimes=c_times, faceTrack=f_track, track=track)
        # Attach mouth-held prop if traced.
        prop_id = _item_to_prop((p_first or {}).get('hold'))
        if prop_id:
            pa, pimgs = preview.actor(None, prop_id, None, [0, 0, 0], ROOT)
            a_obj['held'] = dict(path=pa['path'], slots=list(range(len(textures), len(textures) + len(pimgs))))
            textures.extend(pimgs)
        actors_spec.append(a_obj)

    avg_yaw = (main_yaw_sum / main_yaw_n) if main_yaw_n else 0.0
    az_deg = -avg_yaw + 26.0
    el_deg = 18.0
    # Frame camera tightly on actor poses (not the floor slab!), clamping outlier teleports.
    all_pts = [pt[:3] for a_spec in actors_spec for pt in a_spec['track']]
    xs = sorted(p[0] for p in all_pts)
    ys = sorted(p[1] for p in all_pts)
    zs = sorted(p[2] for p in all_pts)
    cx = (xs[0] + xs[-1]) / 2.0 if xs else 0.0
    cy = ((ys[0] + ys[-1]) / 2.0 if ys else 0.0) + 6.0
    cz = (zs[0] + zs[-1]) / 2.0 if zs else 0.0
    half_x = (xs[-1] - xs[0]) / 2.0 + 10.0 if xs else 14.0
    half_y = (ys[-1] - ys[0]) / 2.0 + 10.0 if ys else 12.0
    half_z = (zs[-1] - zs[0]) / 2.0 + 10.0 if zs else 14.0
    radius = max(14.0, min(68.0, math.hypot(half_x, half_y, half_z)))
    # If actors walked apart across the scene, frame the primary actor's own path so faces stay legible and inside every frame.
    if actors_spec and math.hypot(half_x, half_z) > 60.0:
        mpts = actors_spec[0]['track']
        mxs = sorted(p[0] for p in mpts)
        mys = sorted(p[1] for p in mpts)
        mzs = sorted(p[2] for p in mpts)
        cx = (mxs[0] + mxs[-1]) / 2.0
        cy = (mys[0] + mys[-1]) / 2.0 + 6.0
        cz = (mzs[0] + mzs[-1]) / 2.0
        radius = max(18.0, min(68.0, math.hypot((mxs[-1] - mxs[0]) / 2.0 + 10.0, (mys[-1] - mys[0]) / 2.0 + 10.0, (mzs[-1] - mzs[0]) / 2.0 + 10.0)))
    floor = [math.floor((cx - 32) / 16) * 16, math.ceil((cx + 32) / 16) * 16,
             math.floor((cz - 32) / 16) * 16, math.ceil((cz + 32) / 16) * 16]
    floor_y = round((ys[0] - 0.02) if ys else -0.02, 2)
    size = (240, 190)
    try:
        with tempfile.TemporaryDirectory(dir=work_root) as stage_s:
            stage = Path(stage_s)
            imgs = preview.raster(ROOT, actors_spec, textures, [float(i) for i in range(len(ticks))],
                                  stage, size, (az_deg, el_deg), node,
                                  dict(floor=floor, floorY=floor_y, camera=dict(center=[cx, cy, cz], radius=radius)),
                                  runner=runner)
        rgb_imgs = []
        for im in imgs:
            bg = Image.new('RGB', size, preview.REVIEW_BG)
            bg.paste(im, (0, 0), im)
            rgb_imgs.append(bg)
        out_png.parent.mkdir(parents=True, exist_ok=True)
        cols = min(len(rgb_imgs), 4)
        rows_n = math.ceil(len(rgb_imgs) / cols)
        banner_h = 24 if estimated else 0
        cell_h = size[1] + 24
        canvas = Image.new('RGB', (cols * size[0], banner_h + rows_n * cell_h), '#eee8dd')
        draw = ImageDraw.Draw(canvas)
        fnt = preview.font(12)
        if estimated:
            draw.rectangle([0, 0, canvas.width, banner_h], fill='#f5d9a8')
            draw.text((8, 4), 'ESTIMATED from .notrace.log (no yaw/clip trace; row clip shown)', font=fnt, fill='#5a3600')
        for i, (im, cap) in enumerate(zip(rgb_imgs, captions)):
            cx, cy = (i % cols) * size[0], banner_h + (i // cols) * cell_h
            canvas.paste(ImageOps.contain(im, size), (cx, cy))
            draw.text((cx + 4, cy + size[1] + 4), cap[:34], font=fnt, fill='#222')
        canvas.save(out_png)
        return True
    except Exception as exc:
        print(f'WARN: strip render failed for {occ["key"]}: {exc}', file=sys.stderr)
        return False


# ---- aggregation, ranking, HTML & markdown -------------------------------------------------------------------------------------

def _kind_label(key: str, cats: dict[str, Any]) -> str:
    if key.startswith('row:'):
        rid = key[4:]
        return rid
    if key.startswith('drive:'):
        dom = key[6:].split(':', 1)[0]
        return f'{lr.DRIVE_THEMES.get(dom, dom)} · {key[6:]}'
    if key.startswith('pair:'):
        p = key[5:]
        return lr.SOCIAL_LABELS.get(p, p)
    return key


def pick_three(occs: list[dict[str, Any]]) -> list[tuple[str, dict[str, Any]]]:
    """Pick 1 typical + up to 2 worst distinct occurrences per kind."""
    if not occs:
        return []
    ordered_bad = sorted(occs, key=lambda o: (-o['badness'], 0 if o['status'] == 'broken' else 1, o['start_tick']))
    if len(occs) <= 3:
        out = []
        for i, o in enumerate(ordered_bad):
            tag = 'typical' if i == len(ordered_bad) - 1 and o['status'] == 'whole' else f'worst_{i + 1}'
            out.append((tag, o))
        return out
    # Typical: median duration, preferring whole if available.
    whole = [o for o in occs if o['status'] == 'whole']
    pool = whole or occs
    pool_sorted = sorted(pool, key=lambda o: (len(o['hits']), o['duration_s']))
    typical = pool_sorted[len(pool_sorted) // 2]
    chosen = [('typical', typical)]
    used = {id(typical)}
    used_actors_ticks = {(typical['actor'], typical['start_tick'] // 200)}
    for o in ordered_bad:
        if len(chosen) >= 3:
            break
        if id(o) in used:
            continue
        bucket = (o['actor'], o['start_tick'] // 200)
        if bucket in used_actors_ticks and len(ordered_bad) > 6:
            continue
        chosen.append((f'worst_{len(chosen)}', o))
        used.add(id(o))
        used_actors_ticks.add(bucket)
    if len(chosen) < 3:
        for o in ordered_bad:
            if len(chosen) >= 3:
                break
            if id(o) not in used:
                chosen.append((f'worst_{len(chosen)}', o))
                used.add(id(o))
    return chosen


_JAVA_SITES_CACHE: dict[str, list[str]] | None = None
_SEASON_NEVER_RE = re.compile(r'(?:winter|snow|frost|freeze|thaw|ice|blizzard|hibernat|autumn|summer|heat|sunstroke|sakura|solstice)', re.I)
_RARE_SP_NEVER_RE = re.compile(r'(?:flandre|kotatsu|scarlet|dos_)', re.I)
_WORLD_MISS_RE = re.compile(
    r'(?:point_|hook_|spray_|dose_|doll_|toy_|jewel_|old_jewel|shard|junk_|garbage_|carton|bin_|bowl|ration|medicine|paper_cover|glass_)',
    re.I,
)
_PLAYER_EXTRA_RE = re.compile(
    r'(?:dish_guard|dish_wait|dish_gave_up|wash_refuse|wash_joy|thank_help|look_beg|serving_wait_drool|bed_yielded|'
    r'study_confused|tool_seen|reconcile_unmade|jealous_gave_up|toy_joy|food_spoilt|food_greedy_full|food_later|'
    r'food_untouched|food_proud|food_dreaded|food_suspicious|boxed_cry|boxed_shock|flick_stunned|rotor_plea|'
    r'sterilized|await_caress|accessory_cut|cut_too_early|treatment_refused|flour_craving|dose_refuse|fear\.lifted|'
    r'hook_rescue|glass_farewell)',
    re.I,
)
_PARTNER_NEVER_RE = re.compile(
    r'(?:corpse_guard|farewell|comfort_child|comfort_nuzzle|family_nuzzle|care_answer|care_nuzzle|greet_newborn|'
    r'newborn_jealous|puff_answer|migrant_hello|mood_answer|name_intro|match_intro|pairing_decline|'
    r'quarrel_bystander|pile_call_others|pile_friend_took|pee_sibling|bystander|lead_relief|lead_taunt|seal_heard|'
    r'kin_died_cold|dying_last_words|late_birth_sorry)',
    re.I,
)


def _index_java_play_sites(root: Path = ROOT) -> dict[str, list[str]]:
    global _JAVA_SITES_CACHE
    if _JAVA_SITES_CACHE is not None and root == ROOT:
        return _JAVA_SITES_CACHE
    sites: dict[str, list[str]] = defaultdict(list)
    play_re = re.compile(r'Performances\.play(?:Noticed)?\s*\([^;]{0,120}?"([a-z]+\.[a-z0-9_]+)"')
    dyn_re = re.compile(r'"((?:anger|bittersweet|body|disgust|fear|joy|neutral|sad|shy|task|vacant)\.[a-z0-9_]+)"')
    dyn_ctx_re = re.compile(r'(?:case\s+|->|\?|:|semantic\s*=|return\s+|Performances\.play)')
    jroot = root / 'src/main/java'
    if jroot.is_dir():
        for jp in sorted(jroot.rglob('*.java')):
            rel = jp.relative_to(root).as_posix()
            txt = jp.read_text(encoding='utf-8', errors='replace')
            has_play = 'Performances.play' in txt
            for i, ln in enumerate(txt.splitlines(), 1):
                matched_line: set[str] = set()
                for m in play_re.finditer(ln):
                    sites[m[1]].append(f'{rel}:{i}')
                    matched_line.add(m[1])
                if has_play and dyn_ctx_re.search(ln):
                    for m in dyn_re.finditer(ln):
                        if m[1] not in matched_line:
                            sites[m[1]].append(f'{rel}:{i}')
    out = dict(sites)
    if root == ROOT:
        _JAVA_SITES_CACHE = out
    return out


def _classify_never_sem(sem: str, meta: dict[str, Any], sites: list[str],
                        shown_false: Counter, ev_counts: Counter) -> tuple[str, str]:
    """Classify one never-shown performance semantic into excluded:* or one of the 5 survival reasons."""
    paths_s = ' '.join(sites).lower()
    if shown_false.get(sem, 0) > 0:
        return 'true but always beaten by another wish', f'shown=false x{shown_false[sem]}, shown=true x0'
    if sem in lr.PERF_EXCLUDED_ITEMS:
        return 'excluded:player_or_prop', f'life_record.PERF_EXCLUDED_ITEMS ({lr.PERF_EXCLUDED_ITEMS[sem]})'
    if lr.PERF_TOWN_PAT.search(sem) or any(k in paths_s for k in ('/shop/', '/town/', '/badge/', '/pit/', '/sanction/', '/park/')):
        return 'excluded:shop_or_town', 'town/shop/badge/park caller'
    if (lr.PERF_PLAYER_PAT.search(sem) or _PLAYER_EXTRA_RE.search(sem) or meta.get('cause') in ('praise', 'scolded', 'rule')
            or any(k in paths_s for k in ('/pet/', '/house/', '/command/', '/training/', '/interaction/',
                                          'homeclaim.java', 'persongoal.java', 'lifedoses.java', 'consumables.java',
                                          'hookrescuegoal.java', 'treatmentitem.java', 'loadingarmblockentity.java',
                                          'yukkuriinteractions.java'))):
        return 'excluded:player_or_house', 'player/pet/house/operation caller'
    if _RARE_SP_NEVER_RE.search(sem + ' ' + paths_s):
        return 'excluded:absent_rare_species', 'rare species/prop absent from wild runs'
    if _SEASON_NEVER_RE.search(sem) or '/winter/' in paths_s:
        return 'excluded:other_season', 'seasonal condition not reached'
    if _WORLD_MISS_RE.search(sem) or any(k in paths_s for k in ('kotatsulife.java', 'medicine', 'doses', 'spray', 'rollingtoy', 'placeddoll')):
        return 'no such thing in the world', 'required world prop/item absent in wild areas'
    if _PARTNER_NEVER_RE.search(sem):
        return 'no partner', 'requires eligible kin/mate/peer/bystander interaction'
    # Empirical check: only label "begun and broken off" when the prerequisite event actually occurred in the logs.
    prereq_hits = 0
    if 'wrap_soiled' in sem or 'wrap_overflow' in sem:
        prereq_hits = ev_counts.get('wrap_soiled', 0)
    elif 'food_spit' in sem:
        prereq_hits = ev_counts.get('food_spit', 0)
    elif 'mold_' in sem:
        prereq_hits = ev_counts.get('body_mold', 0)
    elif 'den_raid' in sem:
        prereq_hits = ev_counts.get('pile_theft', 0)
    elif 'dying_last_words' in sem or 'corpse_guard' in sem:
        prereq_hits = ev_counts.get('death_settled', 0)
    elif 'meal_swallow' in sem or 'bitter_swallow' in sem:
        prereq_hits = ev_counts.get('swallowed', 0)
    elif 'carrion_' in sem:
        prereq_hits = ev_counts.get('death_settled', 0)
    elif 'contest_' in sem:
        prereq_hits = ev_counts.get('contest_begin', 0)
    elif 'thunder' in sem:
        prereq_hits = ev_counts.get('thunder', 0)
    if prereq_hits > 0:
        return 'begun and broken off', f'prerequisite event occurred {prereq_hits}x without performance shown'
    if not sites:
        return 'no such thing in the world', 'no live Performances.play caller in src/main/java'
    return 'condition never true', 'trigger condition never held during run'


def analyze_never_reasons(runs: list[dict[str, Any]], cats: dict[str, Any]) -> dict[str, Any]:
    """Full catalogue totals, exclusions, 5-reason counts, and prioritized top-20 items with Java file:line."""
    sites_map = _index_java_play_sites(ROOT)
    seen_sems: set[str] = set()
    seen_rows: set[str] = set()
    seen_clips: set[str] = set()
    seen_drives: set[str] = set()
    shown_false: Counter = Counter()
    shown_true: Counter = Counter()
    play_logged_days = 0.0
    ev_counts: Counter = Counter()
    for r in runs:
        if r.get('perfs'):
            play_logged_days += float(r.get('days') or 0.0)
        for pf in r.get('perfs') or ():
            sem = pf.get('sem') or ''
            row = pf.get('row') or ''
            if sem:
                seen_sems.add(sem)
                (shown_true if pf.get('shown') else shown_false)[sem] += 1
            if row:
                seen_rows.add(row)
        for rows in (r.get('clips') or {}).values():
            for c in rows:
                if c.get('clip'):
                    seen_clips.add(c['clip'])
        for ev in r.get('events') or ():
            msg = ev.get('msg') or ''
            if 'drive evaluated ' in msg:
                m = DRIVE_EVAL_RE.search(msg)
                if m:
                    tk = _clean_key(m[2])
                    if tk and tk != 'null':
                        seen_drives.add(tk)
            if 'death settled ' in msg:
                ev_counts['death_settled'] += 1
            elif 'leaf swaddle soiled ' in msg:
                ev_counts['wrap_soiled'] += 1
            elif 'spat item=' in msg:
                ev_counts['food_spit'] += 1
            elif 'kanroken acquired' in msg:
                ev_counts['myon_kanroken'] += 1
            elif 'mold' in msg and ev.get('cat') == 'body':
                ev_counts['body_mold'] += 1
            elif 'pile theft noticed ' in msg:
                ev_counts['pile_theft'] += 1
            elif 'contest begin ' in msg:
                ev_counts['contest_begin'] += 1
            elif 'thunder' in msg.lower():
                ev_counts['thunder'] += 1
            elif 'courtship contact started' in msg:
                ev_counts['court_start'] += 1
            elif 'swallowed item=' in msg:
                ev_counts['swallowed'] += 1
    excl_counts: Counter = Counter()
    reason_counts: Counter = Counter()
    candidates = []
    # Keep per-item observed counts when we have direct log evidence.
    obs_by_sem = {
        'sad.wrap_soiled': f'wrap_soiled={ev_counts["wrap_soiled"]}',
        'disgust.food_spit': f'food_spit={ev_counts["food_spit"]}',
        'sad.mold_itch': f'body_mold={ev_counts["body_mold"]}',
        'fear.own_mold_known': f'body_mold={ev_counts["body_mold"]}',
        'anger.mold_drive_puff': f'body_mold={ev_counts["body_mold"]}',
        'anger.mold_scorn': f'body_mold={ev_counts["body_mold"]}',
        'joy.meal_swallow': f'swallowed={ev_counts["swallowed"]}',
        'sad.bitter_swallow': f'swallowed={ev_counts["swallowed"]}',
        'anger.den_raid_defend': f'pile_theft={ev_counts["pile_theft"]}',
        'fear.den_raided': f'pile_theft={ev_counts["pile_theft"]}',
        'sad.dying_last_words': f'death_settled={ev_counts["death_settled"]}',
        'anger.corpse_guard_seen': f'death_settled={ev_counts["death_settled"]}',
        'fear.thunder_clap': f'thunder={ev_counts["thunder"]}',
        'anger.contest_puff_raid_size': f'contest_begin={ev_counts["contest_begin"]}',
    }
    for sem, meta in sorted(cats['performances'].items()):
        if sem in seen_sems and shown_true[sem] > 0:
            continue
        sites = sites_map.get(sem) or []
        bucket, note = _classify_never_sem(sem, meta, sites, shown_false, ev_counts)
        if bucket.startswith('excluded:'):
            excl_counts[bucket[9:]] += 1
            continue
        reason_counts[bucket] += 1
        # Prioritize player-visible everyday survival beats first (beaten/broken > partner > core causes).
        cause = meta.get('cause') or ''
        rank = (
            0 if bucket == 'true but always beaten by another wish' else
            1 if bucket == 'begun and broken off' else
            2 if bucket == 'no partner' and cause in ('loss', 'affection', 'birth', 'separation', 'worry_other') else
            3 if cause in ('meal', 'hunger', 'danger', 'hurt', 'theft', 'bad_food', 'illness', 'storm', 'dying', 'mishap', 'tired') else
            4
        )
        obs = obs_by_sem.get(sem) or (f'shown_false={shown_false[sem]} shown_true=0' if shown_false[sem] else f'play_logged_days={play_logged_days:.1f}d seen=0')
        candidates.append(dict(
            id=sem, kind='performance', cause=cause, reason=bucket,
            site=sites[0] if sites else 'NO_CALLER', note=note, observed=obs, _rank=rank,
        ))
    candidates.sort(key=lambda x: (x['_rank'], x['id']))
    top_20 = [{k: v for k, v in c.items() if k != '_rank'} for c in candidates[:20]]
    return dict(
        totals=dict(
            performances=len(cats['performances']),
            rows=len(cats['row_clips']),
            clips=len(cats['clips']),
            drives=len(cats['drives']),
            scenes=len(cats['scenes']),
            seen_performances=len([s for s in seen_sems if shown_true[s] > 0]),
            seen_rows=len(seen_rows),
            seen_clips=len(seen_clips),
            seen_drives=len(seen_drives),
            play_logged_days=round(play_logged_days, 2),
        ),
        excluded_breakdown=dict(excl_counts.most_common()),
        reason_counts=dict(reason_counts.most_common()),
        event_counts=dict(ev_counts.most_common()),
        top_20=top_20,
    )


def aggregate_never(runs: list[dict[str, Any]]) -> dict[str, Any]:
    """Combine never-happened catalogues across all runs with exclusions, 5 nearest reasons, and top-20 file:line list."""
    items = []
    excluded_summary: Counter = Counter()
    cats = lr.get_catalogues()
    for r in runs:
        nr = r.get('never_report')
        if not nr:
            continue
        sc = nr.get('scenes') or {}
        for s in sc.get('partly') or ():
            miss = ', '.join(s.get('missing_labels') or ())[:120]
            items.append(dict(kind='scene-partly', id=f'{s.get("number","")} {s.get("id","")}'.strip(),
                              title=s.get('title', ''), reason=f'部分触发 {len(s.get("matched",()))}/{s.get("total_steps",0)}（缺：{miss or "后续步骤"}）'))
        for k, v in (sc.get('excluded') or {}).items():
            excluded_summary[k] = max(excluded_summary[k], int(v))
    # Never in ANY run for drives / presentations / clips / scenes.
    present_reports = [r['never_report'] for r in runs if r.get('never_report') and r['never_report'].get('never')]
    never_drives = never_pres = never_clips = never_scenes = []
    if present_reports:
        def _common(cat_name: str) -> list[tuple[str, str]]:
            first = (present_reports[0]['never'].get(cat_name) or {}).get('by_theme') or {}
            out = []
            for theme, lst in sorted(first.items()):
                common = set(lst)
                for rep in present_reports[1:]:
                    common &= set(((rep['never'].get(cat_name) or {}).get('by_theme') or {}).get(theme, ()))
                for x in sorted(common):
                    out.append((x, f'未自然触发（主题：{theme}）'))
            return out
        never_drives = _common('drives')
        never_pres = _common('presentations')
        never_clips = _common('clips')
        sc_sets = [{s['id'] for s in (rep.get('scenes') or {}).get('never') or ()} for rep in present_reports if rep.get('scenes')]
        if sc_sets:
            common_sc = set.intersection(*sc_sets)
            sc_meta = {s['id']: s for s in (present_reports[0].get('scenes') or {}).get('never') or ()}
            never_scenes = [(sid, f'{sc_meta[sid].get("number","")} {sc_meta[sid].get("title","")} — 无前置事件/条件'.strip()) for sid in sorted(common_sc) if sid in sc_meta]
    # Deduplicate partly items keeping highest progress.
    partly_by_id = {}
    for it in items:
        if it['id'] not in partly_by_id or it['reason'] > partly_by_id[it['id']]['reason']:
            partly_by_id[it['id']] = it
    deep = analyze_never_reasons(runs, cats)
    return dict(
        drives_count=len(never_drives),
        pres_count=len(never_pres),
        clips_count=len(never_clips),
        scenes_never_count=len(never_scenes),
        partly_scenes=sorted(partly_by_id.values(), key=lambda x: x['id'])[:40],
        drives=never_drives[:40],
        presentations=never_pres[:40],
        clips=never_clips[:40],
        scenes_never=never_scenes[:40],
        excluded=dict(excluded_summary.most_common()),
        catalogue_drives=len(cats['drives']),
        totals=deep['totals'],
        perf_excluded=deep['excluded_breakdown'],
        reason_counts=deep['reason_counts'],
        event_counts=deep['event_counts'],
        top_20=deep['top_20'],
    )


def summarize_kinds(runs: list[dict[str, Any]], all_occs: list[tuple[int, dict[str, Any]]]) -> list[dict[str, Any]]:
    total_days = sum(r['days'] for r in runs) or 1.0
    cats = lr.get_catalogues()
    grouped: dict[str, list[tuple[int, dict[str, Any]]]] = defaultdict(list)
    for ri, occ in all_occs:
        grouped[occ['key']].append((ri, occ))

    rows = []
    for key, pairs in grouped.items():
        occs = [o for _, o in pairs]
        n = len(occs)
        whole = sum(1 for o in occs if o['status'] == 'whole')
        broken = sum(1 for o in occs if o['status'] == 'broken')
        suspicious = sum(1 for o in occs if o['status'] == 'suspicious')
        freq = n / total_days
        avg_bad = sum(o['badness'] for o in occs) / n
        broken_reasons = Counter(o['broken_reason'] for o in occs if o['broken_reason'])
        rule_counts = Counter(h['rule'] for o in occs for h in o['hits'] if h.get('tier', 'rule') != 'hint')
        # Priority = (how often seen by a player per day) x (how bad per occurrence).
        priority = freq * avg_bad
        picked_raw = pick_three(occs)
        # Map back to run index for strip rendering.
        id_to_ri = {id(o): ri for ri, o in pairs}
        picked = [(tag, id_to_ri[id(o)], o) for tag, o in picked_raw]
        rows.append(dict(
            key=key, label=_kind_label(key, cats), kind=occs[0]['kind'],
            count=n, freq_per_day=round(freq, 2), whole=whole, broken=broken, suspicious=suspicious,
            avg_badness=round(avg_bad, 2), priority=round(priority, 2),
            broken_reasons=dict(broken_reasons.most_common(6)),
            rule_counts=dict(rule_counts.most_common(8)),
            samples=picked,
        ))
    # Split performances (`row:*`, `pair:*`, `pose:*`) first, drives (`drive:*`) in their own list.
    perf_rows = [r for r in rows if r['kind'] in ('row', 'pair', 'pose')]
    drive_rows = [r for r in rows if r['kind'] == 'drive']
    perf_rows.sort(key=lambda r: (-r['priority'], -r['avg_badness'], -r['count'], r['key']))
    drive_rows.sort(key=lambda r: (-r['priority'], -r['avg_badness'], -r['count'], r['key']))
    return perf_rows + drive_rows


def render_summary_md(report: dict[str, Any]) -> str:
    """Strictly <= 60 lines concise markdown for a judging model (performances first, drives separate)."""
    perf_kinds = report.get('performances')
    drive_kinds = report.get('drives')
    if perf_kinds is None or drive_kinds is None:
        perf_kinds = [k for k in report['kinds'] if k['kind'] in ('row', 'pair', 'pose')]
        drive_kinds = [k for k in report['kinds'] if k['kind'] == 'drive']
    lines = [
        f'# wild_review summary ({report["elapsed_s"]:.1f}s)',
        f'Runs: {len(report["runs"])} | days={report["total_days"]:.2f} | head_days={report["total_head_days"]:.2f} | tiers={report["tiers"]}',
        f'Occurrences: {report["total_occs"]} (whole={report["whole"]} broken={report["broken"]} suspicious={report["suspicious"]})',
        f'Missing signals across runs: {", ".join(report["missing_signals"]) or "none"}',
        'Top 10 PERFORMANCES & PAIR ACTS (row/pair first; priority = freq/day x avg_badness):',
        '| # | key | /d | w/b/s | prio | top reason/rules |',
        '|---|---|---|---|---|---|',
    ]
    for i, k in enumerate(perf_kinds[:10], 1):
        rr = ', '.join(f'{a}:{b}' for a, b in list({**k['broken_reasons'], **k['rule_counts']}.items())[:3]) or '-'
        lines.append(f'| {i} | `{k["key"]}` | {k["freq_per_day"]} | {k["whole"]}/{k["broken"]}/{k["suspicious"]} | {k["priority"]} | {rr[:54]} |')
    lines.append('Top 5 DRIVES (separate list):')
    for i, k in enumerate(drive_kinds[:5], 1):
        rr = ', '.join(f'{a}:{b}' for a, b in list({**k['broken_reasons'], **k['rule_counts']}.items())[:3]) or '-'
        lines.append(f'- {i}. `{k["key"]}` {k["freq_per_day"]}/d w/b/s={k["whole"]}/{k["broken"]}/{k["suspicious"]} prio={k["priority"]} ({rr[:50]})')
    lines.append('Rule hit totals:')
    top_rules = list(report['rule_totals'].items())[:12]
    lines.append('- ' + (', '.join(f'{r}={c}' for r, c in top_rules) or 'none'))
    nv = report['never']
    rc = nv.get('reason_counts') or {}
    if rc:
        lines.append('Never-perf 5 reasons: ' + ', '.join(f'{k}={v}' for k, v in rc.items())[:130])
    lines.append(f'Never happened: drives={nv["drives_count"]} pres={nv["pres_count"]} clips={nv["clips_count"]} scenes={nv["scenes_never_count"]} partly_scenes={len(nv["partly_scenes"])}')
    for it in nv['partly_scenes'][:4]:
        lines.append(f'- partly {it["id"]}: {it["reason"][:90]}')
    for k in (perf_kinds[:4] or drive_kinds[:4]):
        s = next((x for x in k['samples'] if x['tag'] != 'typical'), k['samples'][0]) if k['samples'] else None
        if s:
            c = s['card']
            h0 = (c['hits'][0] if c['hits'] else c['broken_reason'] or 'ok')[:70]
            lines.append(f'Sample `{k["key"]}` ({s["tag"]}): {c["who"][:45]} | {c["span"]} | {h0}')
    # Hard cap at 60 lines.
    return '\n'.join(lines[:60]) + '\n'


def render_html(report: dict[str, Any], out_dir: Path) -> str:
    """Warm review-style HTML page matching preview.py REVIEW_STYLE with filters, strips, and never-happened list."""
    extra_css = (
        '.kpis{display:flex;flex-wrap:wrap;gap:10px;margin:12px 0 16px}'
        '.kpi{background:#fff;border:1px solid #d9d1c2;border-radius:8px;padding:8px 14px;min-width:110px}'
        '.kpi b{display:block;font-size:20px;color:#222}.kpi small{color:#666}'
        '.bar{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin:12px 0 18px}'
        '.btn{border:1px solid #b9ae98;background:#fff;border-radius:6px;padding:5px 12px;cursor:pointer;font-size:14px}'
        '.btn.on{background:#2f5a47;color:#fff;border-color:#2f5a47}'
        '.srch{padding:5px 10px;border:1px solid #b9ae98;border-radius:6px;min-width:220px}'
        '.kind{background:#fff;border:1px solid #d9d1c2;border-radius:10px;margin:12px 0;padding:12px 14px}'
        '.kind-head{display:flex;flex-wrap:wrap;gap:8px;align-items:baseline;justify-content:space-between;cursor:pointer}'
        '.pill{font-size:12px;border-radius:99px;padding:2px 8px;background:#ece6d8;color:#333}'
        '.pill.b{background:#f5d0cc;color:#7a1f16}.pill.s{background:#f7e5b7;color:#6e4b00}.pill.w{background:#d4ebd9;color:#1d542d}'
        '.samples{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:12px;margin-top:10px}'
        '.sample{background:#faf8f3;border:1px solid #e4dccb;border-radius:8px;padding:8px}'
        '.sample img{width:100%;height:auto;border-radius:4px;margin-top:6px}'
        '.card-pre{white-space:pre-wrap;font:12px/1.45 ui-monospace,monospace;background:#f4f0e6;padding:8px;border-radius:6px;max-height:240px;overflow:auto;margin:6px 0}'
        '.never-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(280px,1fr));gap:12px}'
        '.never-box{background:#fff;border:1px solid #d9d1c2;border-radius:8px;padding:10px 14px}'
        '.muted{color:#666;font-size:13px}'
        'table.sum{width:100%;background:#fff;border:1px solid #d9d1c2;margin:10px 0}'
        'table.sum td,table.sum th{border-bottom:1px solid #ece6d8;text-align:left;padding:6px 8px;font-size:13px}'
    )
    run_rows = ''.join(
        f'<tr><td>{E(r["label"])}</td><td>{E(r["tier"])}</td><td>{r["days"]:.2f}d</td>'
        f'<td>{r["head_days"]:.2f}</td><td>{r["occs"]}</td><td>{E(", ".join(r["missing_signals"]) or "-")}</td></tr>'
        for r in report['runs']
    )
    def _kind_cards_html(items: list[dict[str, Any]], auto_open_n: int) -> str:
        out = []
        for idx_k, k in enumerate(items):
            status_tags = []
            if k['broken']:
                status_tags.append('broken')
            if k['suspicious']:
                status_tags.append('suspicious')
            if k['whole']:
                status_tags.append('whole')
            has_strip = any(s.get('strip') for s in k['samples'])
            reason_s = ' · '.join(f'{a}×{b}' for a, b in list({**k['broken_reasons'], **k['rule_counts']}.items())[:5]) or '无异常'
            sample_blocks = []
            for s in k['samples']:
                c = s['card']
                st_cls = 'b' if c['status'] == 'broken' else ('s' if c['status'] == 'suspicious' else 'w')
                strip_html = (f'<img loading="lazy" src="{E(s["strip"], quote=True)}" alt="{E(k["key"])} {E(s["tag"])}">'
                              if s.get('strip') else '<p class="muted">（未渲染离线序列图）</p>')
                text_lines = [
                    f'WHO: {c["who"]}',
                    *(f'WITH: {o}' for o in c['others']),
                    f'BEFORE: {c["before"]}',
                    *c['timeline'],
                    f'END: {c["end"]}',
                    *([f'HITS:'] + [f'  {h}' for h in c['hits']] if c['hits'] else ['HITS: none']),
                ]
                sample_blocks.append(
                    f'<div class="sample"><div><b>{E(s["tag"])}</b> <span class="pill {st_cls}">{E(c["status"])}</span> '
                    f'<span class="muted">{E(c["run"])} · {E(c["tier"])} · {E(c["span"])} · bad={c["badness"]}</span></div>'
                    f'{strip_html}'
                    f'<pre class="card-pre">{E(chr(10).join(text_lines))}</pre></div>'
                )
            open_attr = ' open' if idx_k < auto_open_n and (idx_k == 0 or k['broken'] + k['suspicious']) else ''
            jinfo = k.get('judge')
            jpill = ''
            if isinstance(jinfo, dict):
                jv = jinfo.get('verdict', '')
                jcls = 'w' if jv == 'whole' else ('b' if jv == 'wrong' else 's')
                jpill = f' <span class="pill {jcls}">AI:{E(jv)}</span>'
            out.append(
                f'<details class="kind" data-status="{E(" ".join(status_tags))}" data-strip="{1 if has_strip else 0}" '
                f'data-prio="{k["priority"]}" data-freq="{k["freq_per_day"]}" data-bad="{k["avg_badness"]}" '
                f'data-text="{E((k["key"] + " " + k["label"] + " " + reason_s).lower(), quote=True)}"{open_attr}>'
                f'<summary class="kind-head"><div><b>{E(k["key"])}</b> <span class="muted">{E(k["label"])}</span></div>'
                f'<div><span class="pill">prio={k["priority"]}</span> <span class="pill">{k["freq_per_day"]}/天 (n={k["count"]})</span> '
                f'<span class="pill w">完 {k["whole"]}</span> <span class="pill b">断 {k["broken"]}</span> '
                f'<span class="pill s">疑 {k["suspicious"]}</span>{jpill}</div></summary>'
                f'<p class="muted" style="margin:6px 0 0">主要问题：{E(reason_s)}</p>'
                f'<div class="samples">{"".join(sample_blocks)}</div></details>'
            )
        return ''.join(out)

    perf_kinds = report.get('performances')
    drive_kinds = report.get('drives')
    if perf_kinds is None or drive_kinds is None:
        perf_kinds = [k for k in report['kinds'] if k['kind'] in ('row', 'pair', 'pose')]
        drive_kinds = [k for k in report['kinds'] if k['kind'] == 'drive']
    perf_cards_html = _kind_cards_html(perf_kinds, 5)
    drive_cards_html = _kind_cards_html(drive_kinds, 2)
    perf_occs = sum(k['count'] for k in perf_kinds)
    perf_brk = sum(k['broken'] for k in perf_kinds)
    perf_susp = sum(k['suspicious'] for k in perf_kinds)
    drv_occs = sum(k['count'] for k in drive_kinds)
    drv_brk = sum(k['broken'] for k in drive_kinds)
    drv_susp = sum(k['suspicious'] for k in drive_kinds)

    nv = report['never']
    def _nv_list(pairs):
        return ''.join(f'<li><code>{E(a)}</code> <span class="muted">{E(b)}</span></li>' for a, b in pairs[:25]) or '<li class="muted">无</li>'
    partly_li = ''.join(f'<li><b>{E(x["id"])}</b> {E(x["title"])} — <span class="muted">{E(x["reason"])}</span></li>' for x in nv['partly_scenes'][:25]) or '<li class="muted">无</li>'
    excl_li = ''.join(f'<li>{E(k)}（{v}）</li>' for k, v in (nv.get('excluded') or {}).items()) or '<li class="muted">无</li>'
    rc_li = ''.join(f'<li><b>{E(k)}</b>：{v}</li>' for k, v in (nv.get('reason_counts') or {}).items()) or '<li class="muted">无</li>'
    pexcl_li = ''.join(f'<li>{E(k)}（{v}）</li>' for k, v in (nv.get('perf_excluded') or {}).items()) or '<li class="muted">无</li>'
    top20_rows = ''.join(
        f'<tr><td>{i}</td><td><code>{E(x["id"])}</code></td><td>{E(x["reason"])}</td>'
        f'<td><code>{E(x["site"])}</code></td><td>{E(x["observed"])}</td></tr>'
        for i, x in enumerate(nv.get('top_20') or (), 1)
    )
    tot = nv.get('totals') or {}
    tot_line = (f'总目录：演出语义 {tot.get("performances","-")}（实见 {tot.get("seen_performances","-")}）· '
                f'演出行 {tot.get("rows","-")}（实见 {tot.get("seen_rows","-")}）· '
                f'动作片段 {tot.get("clips","-")}（实见 {tot.get("seen_clips","-")}）· '
                f'驱动 {tot.get("drives","-")}（实见 {tot.get("seen_drives","-")}）· '
                f'含 play 日志天数 {tot.get("play_logged_days","-")}d')

    return (
        f'<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
        f'<title>Wild Review · 生存行为审校</title>'
        f'<style>{preview.REVIEW_STYLE}{extra_css}</style><body>'
        f'<h1>生存行为审校（wild_review）</h1>'
        f'<p class="muted">报告仅用于定位与人工/模型审校，不阻断运行；序列图由离线 pose renderer 生成。'
        f' <a href="summary.md">summary.md (≤60行)</a> · <a href="report.json">report.json</a></p>'
        f'<div class="kpis">'
        f'<div class="kpi"><b>{len(report["runs"])}</b><small>日志场次</small></div>'
        f'<div class="kpi"><b>{report["total_days"]:.1f}d</b><small>总时长（{report["total_head_days"]:.1f} 头·天）</small></div>'
        f'<div class="kpi"><b>{report["total_occs"]}</b><small>切出演出次数</small></div>'
        f'<div class="kpi"><b>{report["whole"]}</b><small>完整</small></div>'
        f'<div class="kpi"><b>{report["broken"]}</b><small>中断/失败</small></div>'
        f'<div class="kpi"><b>{report["suspicious"]}</b><small>可疑</small></div>'
        f'<div class="kpi"><b>{len(report["kinds"])}</b><small>演出种类</small></div>'
        f'<div class="kpi"><b>{report["elapsed_s"]:.1f}s</b><small>耗时</small></div>'
        f'</div>'
        f'<table class="sum"><tr><th>场次</th><th>数据级别</th><th>天数</th><th>头·天</th><th>次数</th><th>缺失信号（如实标注）</th></tr>{run_rows}</table>'
        f'<div class="bar">'
        f'<button class="btn on" data-flt="all">全部</button>'
        f'<button class="btn" data-flt="whole">完整</button>'
        f'<button class="btn" data-flt="broken">中断/失败</button>'
        f'<button class="btn" data-flt="suspicious">可疑</button>'
        f'<button class="btn" data-flt="strip">仅有图</button>'
        f'<select id="sort" class="btn"><option value="prio">按优先级（频次×严重度）</option><option value="freq">按频次/天</option><option value="bad">按单次严重度</option></select>'
        f'<input id="q" class="srch" type="search" placeholder="筛选 key / 规则 / 原因…">'
        f'</div>'
        f'<h2>演出与双油互动（row / pair — 优先审校，{len(perf_kinds)} 种 / {perf_occs} 次，断 {perf_brk}，疑 {perf_susp}）</h2>'
        f'<div id="perf-kinds" class="kind-list">{perf_cards_html}</div>'
        f'<h2>驱动（drive — 独立列表，{len(drive_kinds)} 种 / {drv_occs} 次，断 {drv_brk}，疑 {drv_susp}）</h2>'
        f'<div id="drive-kinds" class="kind-list">{drive_cards_html}</div>'
        + (
            f'<h2>待拍片（to be filmed — 两级模型仍 unsure，{len(report.get("to_be_filmed") or ())} 项）</h2>'
            f'<div class="never-box"><ul>'
            + ''.join(
                f'<li><code>{E(x.get("key",""))}</code> <span class="muted">{E(x.get("model",""))} · {E(x.get("reason",""))}</span></li>'
                for x in (report.get('to_be_filmed') or ())
            )
            + '</ul></div>'
            if report.get('to_be_filmed') else ''
        )
        + f'<h2>从未自然发生（含总数、排除与 5 类最近原因）</h2>'
        f'<p class="muted">{E(tot_line)}</p>'
        f'<div class="never-grid">'
        f'<div class="never-box"><b>生存应出现却未出现的演出（按 5 类原因）</b><ul>{rc_li}</ul></div>'
        f'<div class="never-box"><b>演出排除项（玩家/商店/屋舍/稀有种/季节）</b><ul>{pexcl_li}</ul></div>'
        f'</div>'
        + (f'<table class="sum"><tr><th>#</th><th>未发生演出</th><th>最近原因</th><th>代码位置</th><th>实测数据</th></tr>{top20_rows}</table>' if top20_rows else '')
        + f'<div class="never-grid">'
        f'<div class="never-box"><b>部分触发的自然场景（{len(nv["partly_scenes"])}）</b><ul>{partly_li}</ul></div>'
        f'<div class="never-box"><b>未触发驱动（{nv["drives_count"]} / {nv["catalogue_drives"]}）</b><ul>{_nv_list(nv["drives"])}</ul></div>'
        f'<div class="never-box"><b>未触发演出（{nv["pres_count"]}）</b><ul>{_nv_list(nv["presentations"])}</ul></div>'
        f'<div class="never-box"><b>未触发动作片段（{nv["clips_count"]}）</b><ul>{_nv_list(nv["clips"])}</ul></div>'
        f'<div class="never-box"><b>未触发自然场景（{nv["scenes_never_count"]}）</b><ul>{_nv_list(nv["scenes_never"])}</ul></div>'
        f'<div class="never-box"><b>按条件排除的场景类别</b><ul>{excl_li}</ul></div>'
        f'</div>'
        f'<script>'
        f'const boxes=[...document.querySelectorAll(".kind-list")],q=document.getElementById("q"),sel=document.getElementById("sort");'
        f'let flt="all";'
        f'function apply(){{const kw=q.value.trim().toLowerCase();'
        f'boxes.forEach(box=>{{const items=[...box.querySelectorAll(".kind")];'
        f'items.sort((a,b)=>parseFloat(b.dataset[sel.value])-parseFloat(a.dataset[sel.value]));'
        f'items.forEach(el=>{{box.appendChild(el);'
        f'const ok=(flt==="all")||(flt==="strip"?el.dataset.strip==="1":el.dataset.status.split(" ").includes(flt));'
        f'el.hidden=!(ok&&(!kw||el.dataset.text.includes(kw)));}});}});}}'
        f'document.querySelectorAll("[data-flt]").forEach(b=>b.onclick=()=>{{document.querySelectorAll("[data-flt]").forEach(x=>x.classList.remove("on"));b.classList.add("on");flt=b.dataset.flt;apply();}});'
        f'q.oninput=apply;sel.onchange=apply;'
        f'</script></body></html>'
    )


# ---- verdict benchmark (10 refused + 10 passed) --------------------------------------------------------------------------------

DEFAULT_BENCH_FAIL = [
    'demo-food_table',         # lingering smile + no feeding + snap turn
    'demo-food_table-r2',      # mood jumps
    'demo-carrion_guard',      # ramming air after attack
    'demo-hail_shout',         # shy greeting line
    'demo-lifted',             # height/fall fear / non-joy airborne
    'demo-toy_contest',        # loser says happy while unhappy face
    'demo-bed_contest_even',   # contest line mismatch
    'demo-street_dead_end',    # crying on yield
    'demo-rule_change_other',  # exaggerated mood jump / bystander emotion
    'demo-yield_lock_lane',    # angry flick -> brief droop / eye jump
]

DEFAULT_BENCH_PASS = [
    'demo-carrion_guard-r2',
    'demo-lifted-r2',
    'demo-pee_reactions',
    'demo-pet_strays',
    'demo-pred_roof_shed',
    'demo-raincoat-r4',
    'demo-shell_life',
    'demo-point-first',
    'demo-den_raid',
    'demo-den_raid_stand',
]


def eval_verdicts(verdicts_path: Path = DEFAULT_VERDICTS, previews_root: Path | None = None) -> dict[str, Any]:
    """Run wild_review on 10 refused and 10 passed demos from verdicts.jsonl and report detection & false-alarm rates honestly."""
    proot = previews_root or (SHARED_ROOT / '.local/previews')
    # Ambient/style digest flags fire on almost every recording; separate actionable behavioral faults from any-flag.
    ambient_rules = {'digest:repeat-clip', 'digest:short-face', 'digest:eye-jump', 'digest:stiff-face'}
    verdicts = {}
    if verdicts_path.is_file():
        for line in verdicts_path.read_text(encoding='utf-8').splitlines():
            if line.strip():
                row = json.loads(line)
                verdicts[row.get('id', '')] = row
    fail_rows, pass_rows = [], []
    for bucket, names in (('fail', DEFAULT_BENCH_FAIL), ('pass', DEFAULT_BENCH_PASS)):
        for name in names:
            sub = proot / name / 'subtitles.json'
            if not sub.is_file():
                continue
            v = verdicts.get(name) or {}
            run = load_subtitles_run(sub)
            occs = cut_occurrences(run)
            rule_counts = Counter(h['rule'] for o in occs for h in o['hits'] if h.get('tier', 'rule') != 'hint')
            for h in run['existing_hits']:
                if h.get('tier', 'rule') != 'hint' and h['rule'] not in rule_counts:
                    rule_counts[h['rule']] += 1
            actionable = {r: c for r, c in rule_counts.items() if r not in ambient_rules}
            broken_n = sum(1 for o in occs if o['status'] == 'broken')
            susp_n = sum(1 for o in occs if o['status'] == 'suspicious')
            rec = dict(
                demo=name, verdict=v.get('verdict', bucket), note=(v.get('note') or '').strip()[:90],
                occs=len(occs), broken=broken_n, suspicious=susp_n,
                any_flagged=bool(rule_counts) or broken_n > 0,
                actionable_flagged=bool(actionable),
                actionable_rules=actionable,
                top_rules=dict(rule_counts.most_common(6)),
            )
            (fail_rows if bucket == 'fail' else pass_rows).append(rec)
    return dict(
        fail_total=len(fail_rows),
        fail_actionable=sum(1 for r in fail_rows if r['actionable_flagged']),
        fail_any_flag=sum(1 for r in fail_rows if r['any_flagged']),
        pass_total=len(pass_rows),
        pass_actionable_fp=sum(1 for r in pass_rows if r['actionable_flagged']),
        pass_any_flag_fp=sum(1 for r in pass_rows if r['any_flagged']),
        fail_results=fail_rows, pass_results=pass_rows,
    )


# ---- CLI -----------------------------------------------------------------------------------------------------------------------

# ---- staircase Gemini judge, verdict cache & benchmark (points 5-7) ------------------------------------------------------------

GEMINI_GRADES = ('gemini-helium-low', 'gemini-helium-medium', 'gemini-4-neon-low')
DEFAULT_HAKIMI_CMD = 'D:/AntigravityCLI/bin/hakimi.cmd'
_NON_GEMINI_RE = re.compile(r'(?:claude|sonnet|opus|haiku|gpt|codex|openai|o1|o3|llama|qwen|deepseek)', re.I)
_JUDGE_LINE_RE = re.compile(r'^\s*(?:\*{0,2})?([A-Za-z0-9_.:-]+)(?:\*{0,2})?\s*[:：]\s*(whole|unsure|wrong\s*[:：]?.+)$', re.I)
_CLIP_TOK_RE = re.compile(r'\bclip=([A-Za-z0-9_-]+)')
_FACE_TOK_RE = re.compile(r'\bface=([A-Za-z0-9_+-]+)')
_LINE_TOK_RE = re.compile(r'line=「([^」]+)」')


def validate_judge_model(name: str) -> str:
    """Enforce Gemini-only judging per wp-wild-review-1229 point 5 (never Claude or other providers)."""
    n = (name or '').strip()
    if not n or _NON_GEMINI_RE.search(n) or not n.lower().startswith('gemini'):
        raise ValueError(f'Only Gemini judge models are allowed (got {name!r}); Claude/other providers refused.')
    return n


def _sha256_file(path: Path) -> str:
    import hashlib
    if not path.is_file():
        return 'missing'
    h = hashlib.sha256()
    with path.open('rb') as fh:
        for chunk in iter(lambda: fh.read(65536), b''):
            h.update(chunk)
    return h.hexdigest()[:16]


def verdict_fingerprint(kind_key: str, samples: list[dict[str, Any]], root: Path = ROOT) -> str:
    """Fingerprint a kind of act by its rows, clips, faces, lines, and deciding code/data files (point 7)."""
    import hashlib
    rows, clips, faces, lines, sems = set(), set(), set(), set(), set()
    if kind_key.startswith('row:'):
        rows.add(kind_key[4:])
    for s in samples:
        c = s.get('card') if isinstance(s, dict) and 'card' in s else s
        if not isinstance(c, dict):
            continue
        if c.get('sem'):
            sems.add(c['sem'])
        if c.get('key', '').startswith('row:'):
            rows.add(c['key'][4:])
        for tl in c.get('timeline') or ():
            clips.update(_CLIP_TOK_RE.findall(tl))
            faces.update(_FACE_TOK_RE.findall(tl))
            lines.update(_LINE_TOK_RE.findall(tl))
    data_files = [
        root / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/moments.json',
        root / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
        root / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json',
        root / 'scripts/wild_review.py',
    ]
    if sems:
        sites = _index_java_play_sites(root)
        for sem in sorted(sems):
            for loc in (sites.get(sem) or ())[:2]:
                data_files.append(root / loc.split(':', 1)[0])
    payload = dict(
        key=kind_key,
        rows=sorted(rows),
        clips=sorted(clips),
        faces=sorted(faces),
        lines=sorted(lines),
        files={str(p.relative_to(root)).replace('\\', '/'): _sha256_file(p) for p in sorted(set(data_files)) if p.exists()},
    )
    return hashlib.sha256(json.dumps(payload, sort_keys=True, ensure_ascii=False).encode('utf-8')).hexdigest()[:16]


class VerdictCache:
    """Persistent verdict cache keyed by act fingerprint so nothing unchanged is judged twice."""

    def __init__(self, path: Path):
        self.path = path
        self.entries: dict[str, dict[str, Any]] = {}
        if path.is_file():
            try:
                raw = json.loads(path.read_text(encoding='utf-8'))
                if isinstance(raw, dict):
                    self.entries = raw
            except (OSError, ValueError):
                self.entries = {}

    def get(self, fp: str) -> dict[str, Any] | None:
        return self.entries.get(fp)

    def put(self, fp: str, *, key: str, verdict: str, detail: str, model: str):
        self.entries[fp] = dict(key=key, verdict=verdict, detail=detail, model=model, ts=int(time.time()))

    def save(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.path.write_text(json.dumps(self.entries, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')


def build_judge_card_text(card: dict[str, Any], item_id: str, *, max_chars: int = 2400, include_hits: bool = True) -> str:
    """Compact <=~1500-token self-contained text card for the judging model (never a log, never a film)."""
    parts = [
        f'[{item_id}] span={card.get("span","")}',
        f'WHO: {card.get("who","")}',
        *(f'WITH: {o}' for o in (card.get('others') or ())[:2]),
        f'BEFORE: {card.get("before","")}',
        *list(card.get('timeline') or ())[:14],
        f'END: {card.get("end","")}',
    ]
    if include_hits:
        parts.append('RULE_HITS: ' + ('; '.join(card.get('hits') or ())[:320] or 'none'))
    text = '\n'.join(parts)
    return text[:max_chars]


def parse_judge_answer(text: str) -> dict[str, dict[str, str]]:
    """Parse batched short replies (`<id>: whole` / `<id>: wrong: what, second, why` / `<id>: unsure`)."""
    out: dict[str, dict[str, str]] = {}
    for line in (text or '').splitlines():
        m = _JUDGE_LINE_RE.match(line)
        if not m:
            continue
        item_id, body = m[1].strip(), m[2].strip()
        low = body.lower()
        if low.startswith('whole'):
            out[item_id] = dict(verdict='whole', detail='')
        elif low.startswith('unsure'):
            out[item_id] = dict(verdict='unsure', detail='')
        elif low.startswith('wrong'):
            detail = re.sub(r'^wrong\s*[:：]?\s*', '', body, flags=re.I).strip()
            out[item_id] = dict(verdict='wrong', detail=detail)
    return out


def _call_hakimi_batch(items: list[dict[str, Any]], model: str, judge_cmd: str) -> tuple[dict[str, dict[str, str]], float, dict[str, Any]]:
    """Invoke hakimi CLI (Gemini-only) on one small batch of cards+strips."""
    validate_judge_model(model)
    lines = [
        'Judge each MCyukkuri act occurrence from ONLY its text card and strip image (read each PNG path listed).',
        'MCyukkuri rules: yukkuris never fear heights/falling, are never shy about greeting, must keep line/face/course mood coherent, must face the addressed partner, and must not strike empty air.',
        'For EVERY item reply on ONE line only: `<id>: whole` or `<id>: wrong: <what>, <second>, <why>` or `<id>: unsure`.',
        '',
    ]
    for it in items:
        lines.append(it['text'])
        if it.get('strip_path'):
            lines.append(f'STRIP: {it["strip_path"]}')
        lines.append('')
    prompt = '\n'.join(lines)
    t0 = time.monotonic()
    proc = subprocess.run(
        [judge_cmd, '--model', model, '--dangerously-skip-permissions', '--output-format', 'json', f'-p={prompt}'],
        capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=300,
    )
    secs = round(time.monotonic() - t0, 2)
    usage: dict[str, Any] = {}
    resp_text = proc.stdout or ''
    if proc.returncode == 0 and resp_text.strip().startswith('{'):
        try:
            doc = json.loads(resp_text)
            resp_text = doc.get('response') or ''
            usage = doc.get('usage') or {}
        except ValueError:
            pass
    return parse_judge_answer(resp_text), secs, usage


def run_staircase_judge(kinds: list[dict[str, Any]], out_dir: Path, *,
                        model: str = GEMINI_GRADES[0],
                        escalate_model: str = GEMINI_GRADES[1],
                        judge_cmd: str = DEFAULT_HAKIMI_CMD,
                        cache_path: Path | None = None,
                        batch_size: int = 5,
                        external_results: dict[str, dict[str, Any]] | None = None,
                        include_rule_flagged: bool = True) -> dict[str, Any]:
    """(a) rules decide hard breaks; (b) cheap Gemini judges remaining/ambiguous cards+strips; (c) unsure escalates 1 grade -> to_be_filmed."""
    validate_judge_model(model)
    validate_judge_model(escalate_model)
    cache = VerdictCache(cache_path or (out_dir / 'verdict_cache.json'))
    cache_hits = 0
    to_judge: list[dict[str, Any]] = []
    verdicts: dict[str, dict[str, Any]] = {}
    for k in kinds:
        if not k.get('samples'):
            continue
        fp = verdict_fingerprint(k['key'], k['samples'])
        cached = cache.get(fp)
        if cached and not external_results:
            cache_hits += 1
            verdicts[k['key']] = {**cached, 'cached': True, 'fp': fp}
            continue
        # Step (a): hard broken acts (e.g. actor_died / NO_PATH / failed) stay rule-decided without calling a model.
        has_hard_rule = k.get('broken', 0) > 0 and not include_rule_flagged
        if has_hard_rule:
            verdicts[k['key']] = dict(verdict='wrong', detail='rule:broken', model='rules', fp=fp)
            continue
        s = next((x for x in k['samples'] if x.get('tag') != 'typical'), k['samples'][0])
        strip_p = str((out_dir / s['strip']).resolve()) if s.get('strip') else ''
        item_id = re.sub(r'[^a-zA-Z0-9_.-]+', '_', k['key'])[:48]
        to_judge.append(dict(
            item_id=item_id, key=k['key'], fp=fp,
            text=build_judge_card_text(s['card'], item_id),
            strip_path=strip_p,
        ))
    stats = dict(calls=0, seconds=0.0, tokens=0, cache_hits=cache_hits, judged=0, escalated=0)
    if external_results is not None:
        for it in to_judge:
            res = external_results.get(it['key']) or external_results.get(it['item_id'])
            if res:
                v = res.get('verdict', 'unsure')
                d = res.get('detail', '')
                m = res.get('model', model)
                verdicts[it['key']] = dict(verdict=v, detail=d, model=m, fp=it['fp'])
                cache.put(it['fp'], key=it['key'], verdict=v, detail=d, model=m)
                stats['judged'] += 1
    elif to_judge:
        unsure_items = []
        for i in range(0, len(to_judge), max(1, batch_size)):
            chunk = to_judge[i:i + batch_size]
            ans, secs, usage = _call_hakimi_batch(chunk, model, judge_cmd)
            stats['calls'] += 1
            stats['seconds'] += secs
            stats['tokens'] += int(usage.get('total_tokens') or usage.get('input_tokens') or 0)
            for it in chunk:
                res = ans.get(it['item_id']) or dict(verdict='unsure', detail='no_reply')
                stats['judged'] += 1
                if res['verdict'] == 'unsure':
                    unsure_items.append(it)
                else:
                    verdicts[it['key']] = dict(verdict=res['verdict'], detail=res['detail'], model=model, fp=it['fp'])
                    cache.put(it['fp'], key=it['key'], verdict=res['verdict'], detail=res['detail'], model=model)
        # Step (c): unsure escalates 1 grade up.
        for i in range(0, len(unsure_items), max(1, batch_size)):
            chunk = unsure_items[i:i + batch_size]
            ans, secs, usage = _call_hakimi_batch(chunk, escalate_model, judge_cmd)
            stats['calls'] += 1
            stats['seconds'] += secs
            stats['tokens'] += int(usage.get('total_tokens') or usage.get('input_tokens') or 0)
            stats['escalated'] += len(chunk)
            for it in chunk:
                res = ans.get(it['item_id']) or dict(verdict='unsure', detail='no_reply_after_escalate')
                verdicts[it['key']] = dict(verdict=res['verdict'], detail=res['detail'], model=escalate_model, fp=it['fp'])
                cache.put(it['fp'], key=it['key'], verdict=res['verdict'], detail=res['detail'], model=escalate_model)
    cache.save()
    to_be_filmed = [
        dict(key=k, model=v['model'], reason=v.get('detail') or 'still unsure after escalation')
        for k, v in verdicts.items() if v.get('verdict') == 'unsure'
    ]
    return dict(verdicts=verdicts, to_be_filmed=to_be_filmed, stats=stats)


def dump_bench_cards(out_dir: Path, verdicts_path: Path = DEFAULT_VERDICTS, previews_root: Path | None = None) -> dict[str, Any]:
    """Export 20 blinded cards (1 compact text card <=~1500 tok + 1 PNG strip per act) for apples-to-apples grade benchmarking."""
    proot = previews_root or (SHARED_ROOT / '.local/previews')
    out_dir.mkdir(parents=True, exist_ok=True)
    strips_dir = out_dir / 'strips'
    strips_dir.mkdir(parents=True, exist_ok=True)
    ambient_rules = {'digest:repeat-clip', 'digest:short-face', 'digest:eye-jump', 'digest:stiff-face'}
    verdicts = {}
    if verdicts_path.is_file():
        for line in verdicts_path.read_text(encoding='utf-8').splitlines():
            if line.strip():
                row = json.loads(line)
                verdicts[row.get('id', '')] = row
    entries = [(bucket, name) for bucket, names in (('fail', DEFAULT_BENCH_FAIL), ('pass', DEFAULT_BENCH_PASS)) for name in names]
    # Interleave fail/pass deterministically so item numbers do not reveal labels.
    interleaved = [entries[i] for i in range(0, len(entries), 2)] + [entries[i] for i in range(1, len(entries), 2)]
    node = shutil.which('node')
    known_models = _strip_known_models()
    tmp_base = ROOT / '.local/tmp'
    tmp_base.mkdir(parents=True, exist_ok=True)
    mapping = []
    cards_md = []
    with _StripServer(node) if node else tempfile.TemporaryDirectory() as srv:
        runner = srv if isinstance(srv, _StripServer) else None
        for idx_n, (bucket, name) in enumerate(interleaved, 1):
            sub = proot / name / 'subtitles.json'
            if not sub.is_file():
                continue
            item_id = f'act_{idx_n:02d}'
            run = load_subtitles_run(sub)
            occs = cut_occurrences(run)
            if not occs:
                continue
            # Pick the worst occurrence (so the known fault shows up in the single card+strip!).
            actionable_hits = [
                h for o in occs for h in o['hits']
                if h.get('tier', 'rule') != 'hint' and h['rule'] not in ambient_rules
            ]
            worst = sorted(occs, key=lambda o: (
                -sum(1 for h in o['hits'] if h.get('tier', 'rule') != 'hint' and h['rule'] not in ambient_rules),
                -o['badness'], o['start_tick'],
            ))[0]
            # Build one compact card centered around the worst occurrence (capped at <=12s so strips stay framed and fast!).
            whole_occ = dict(worst)
            span_lo = max(min(o['cause_tick'] for o in occs), worst['cause_tick'] - 40)
            span_hi = min(max(o['end_tick'] for o in occs), span_lo + 240)
            whole_occ['cause_tick'] = span_lo
            whole_occ['start_tick'] = max(span_lo, worst['start_tick'])
            whole_occ['end_tick'] = max(whole_occ['start_tick'] + 40, span_hi)
            whole_occ['duration_s'] = round((whole_occ['end_tick'] - whole_occ['start_tick']) / 20.0, 2)
            all_acts = []
            for o in occs:
                if o['actor'] not in all_acts:
                    all_acts.append(o['actor'])
                for p in o['partners']:
                    if p not in all_acts:
                        all_acts.append(p)
            whole_occ['partners'] = [u for u in all_acts if u != whole_occ['actor']][:3]
            ridx = _RunIndex(run)
            # Collect concise actionable rule hits without revealing demo name.
            card = build_card(ridx, whole_occ)
            card['hits'] = [f'[{h["severity"]}] {h["rule"]}: {(h.get("evidence") or [""])[0][:100]}' for h in actionable_hits[:6]]
            # Also include ALL spoken lines from the demo (concise) so judges catch line/mood mismatches!
            sp_lines = [
                f't{sp["t"] / 20.0:.1f}s {ridx.actor_label(sp["u"]).split("#")[0]} {sp["event"]}:「{(sp.get("shown") or "")[:36]}」'
                for sp in run['speeches'][:12]
            ]
            # Blind demo name inside card text.
            blind_text = build_judge_card_text(card, item_id, max_chars=2100, include_hits=True)
            blind_text = blind_text.replace(name, item_id)
            if sp_lines:
                blind_text += '\nSPEECHES:\n' + '\n'.join(sp_lines[:10])
            blind_text = blind_text[:2500]
            strip_png = strips_dir / f'{item_id}.png'
            ok = False
            ts = time.monotonic()
            if runner is not None:
                ok = render_occurrence_strip(ridx, whole_occ, strip_png, tmp_base, node, known_models, runner=runner)
            print(f'bench {item_id} ({name}): strip={ok} {time.monotonic()-ts:.1f}s', flush=True)
            v = verdicts.get(name) or {}
            mapping.append(dict(
                item_id=item_id, demo=name, truth=bucket, note=(v.get('note') or '').strip()[:120],
                rule_actionable=bool(actionable_hits),
                actionable_rules=dict(Counter(h['rule'] for h in actionable_hits)),
                strip=str(strip_png.resolve()) if ok else '',
                chars=len(blind_text),
            ))
            cards_md.append(f'{blind_text}\nSTRIP: {strip_png.resolve() if ok else "none"}\n')
    (out_dir / 'cards_blind.txt').write_text('\n---\n'.join(cards_md), encoding='utf-8')
    (out_dir / 'mapping_secret.json').write_text(json.dumps(mapping, ensure_ascii=False, indent=1), encoding='utf-8')
    return dict(count=len(mapping), out_dir=str(out_dir), avg_chars=round(sum(m['chars'] for m in mapping) / max(1, len(mapping))))


def run_review(inputs: list[Path], out_dir: Path, *, max_strip_kinds: int = 25,
               no_strips: bool = False, run_behaviour: bool = True,
               judge: bool = False, judge_model: str = GEMINI_GRADES[0],
               judge_escalate: str = GEMINI_GRADES[1], judge_cmd: str = DEFAULT_HAKIMI_CMD,
               judge_results: Path | None = None, verdict_cache: Path | None = None) -> dict[str, Any]:
    t0 = time.monotonic()
    discovered = discover_inputs(inputs)
    if not discovered:
        raise ValueError(f'No log or subtitles.json found under: {[str(p) for p in inputs]}')
    runs = []
    idxs = []
    all_occs = []
    pose_oracle = PoseSurfaceOracle(ROOT)
    try:
        for ri, item in enumerate(discovered):
            run = (load_subtitles_run(item['path']) if item['kind'] == 'subtitles'
                   else load_log_run(item['path'], item['checks_dir'], run_behaviour=run_behaviour, extra_trace=item.get('extra_trace')))
            idx = _RunIndex(run)
            occs = cut_occurrences(run, pose_oracle=pose_oracle)
            runs.append(run)
            idxs.append(idx)
            for o in occs:
                all_occs.append((ri, o))
    finally:
        pose_oracle.close()

    kinds = summarize_kinds(runs, all_occs)
    out_dir.mkdir(parents=True, exist_ok=True)
    strips_dir = out_dir / 'strips'
    node = shutil.which('node') if not no_strips else None
    known_models = _strip_known_models()
    rendered_strips = 0
    if node and not no_strips:
        limit = len(kinds) if max_strip_kinds <= 0 else min(max_strip_kinds, len(kinds))
        tmp_base = ROOT / '.local/tmp'
        tmp_base.mkdir(parents=True, exist_ok=True)
        with _StripServer(node) as strip_server:
            for ki, k in enumerate(kinds[:limit]):
                safe_k = re.sub(r'[^a-zA-Z0-9_-]+', '_', k['key'])[:60]
                new_samples = []
                for tag, ri, o in k['samples']:
                    rel = f'strips/{safe_k}-{tag}.png'
                    ok = render_occurrence_strip(idxs[ri], o, out_dir / rel, tmp_base, node, known_models, runner=strip_server)
                    if ok:
                        rendered_strips += 1
                    new_samples.append(dict(tag=tag, strip=rel if ok else None, card=o['card']))
                k['samples'] = new_samples
        for k in kinds[limit:]:
            k['samples'] = [dict(tag=tag, strip=None, card=o['card']) for tag, _, o in k['samples']]
    else:
        for k in kinds:
            k['samples'] = [dict(tag=tag, strip=None, card=o['card']) for tag, _, o in k['samples']]

    to_be_filmed: list[dict[str, Any]] = []
    judge_stats: dict[str, Any] | None = None
    if judge or judge_results is not None:
        ext = json.loads(judge_results.read_text(encoding='utf-8')) if judge_results and judge_results.is_file() else None
        jres = run_staircase_judge(
            kinds, out_dir, model=judge_model, escalate_model=judge_escalate,
            judge_cmd=judge_cmd, cache_path=verdict_cache, external_results=ext,
        )
        for k in kinds:
            if k['key'] in jres['verdicts']:
                k['judge'] = jres['verdicts'][k['key']]
        to_be_filmed = jres['to_be_filmed']
        judge_stats = jres['stats']

    rule_totals = Counter()
    for _, o in all_occs:
        for h in o['hits']:
            if h.get('tier', 'rule') != 'hint':
                rule_totals[h['rule']] += 1
    tiers = dict(Counter(r['tier'] for r in runs))
    missing_all = sorted({m for r in runs for m in r['missing_signals']})
    elapsed = time.monotonic() - t0
    report = dict(
        schema=1,
        elapsed_s=round(elapsed, 2),
        runs=[dict(label=r['label'], source=r['source'], tier=r['tier'], days=round(r['days'], 2),
                   head_days=round(r['head_days'], 2), occs=sum(1 for ri, _ in all_occs if ri == i),
                   missing_signals=r['missing_signals'], clip_transitions=r['clip_transitions'])
              for i, r in enumerate(runs)],
        tiers=tiers,
        total_days=round(sum(r['days'] for r in runs), 2),
        total_head_days=round(sum(r['head_days'] for r in runs), 2),
        total_occs=len(all_occs),
        whole=sum(1 for _, o in all_occs if o['status'] == 'whole'),
        broken=sum(1 for _, o in all_occs if o['status'] == 'broken'),
        suspicious=sum(1 for _, o in all_occs if o['status'] == 'suspicious'),
        strips_rendered=rendered_strips,
        missing_signals=missing_all,
        rule_totals=dict(rule_totals.most_common()),
        performances=[k for k in kinds if k['kind'] in ('row', 'pair', 'pose')],
        drives=[k for k in kinds if k['kind'] == 'drive'],
        kinds=kinds,
        to_be_filmed=to_be_filmed,
        judge_stats=judge_stats,
        never=aggregate_never(runs),
    )
    (out_dir / 'report.json').write_text(json.dumps(report, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    md = render_summary_md(report)
    (out_dir / 'summary.md').write_text(md, encoding='utf-8')
    (out_dir / 'index.html').write_text(render_html(report, out_dir), encoding='utf-8')
    return report


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('inputs', nargs='*', type=Path, help='Log file(s), `.notrace.log`, demo dir(s), or smoke run dir(s).')
    ap.add_argument('--out-dir', type=Path, default=DEFAULT_OUT)
    ap.add_argument('--max-strip-kinds', type=int, default=25, help='Render strips for top N kinds (0 = all).')
    ap.add_argument('--no-strips', action='store_true', help='Skip offline PNG strip rendering.')
    ap.add_argument('--no-behaviour', action='store_true', help='Skip running behaviour_rules on raw trace logs.')
    ap.add_argument('--eval-verdicts', action='store_true', help='Benchmark detection & false alarms on 10 refused + 10 passed verdicts.')
    ap.add_argument('--dump-bench-cards', type=Path, default=None, help='Export 20 blinded card+strip bundles for multi-grade Gemini benchmark.')
    ap.add_argument('--judge', action='store_true', help='Enable staircase Gemini judge (rules -> cheap Gemini -> escalate -> to_be_filmed).')
    ap.add_argument('--judge-model', default=GEMINI_GRADES[0], help='Cheap Gemini model grade (Gemini only; Claude rejected).')
    ap.add_argument('--judge-escalate', default=GEMINI_GRADES[1], help='Escalation Gemini grade for `unsure` items.')
    ap.add_argument('--judge-cmd', default=DEFAULT_HAKIMI_CMD, help='CLI command for hakimi Gemini judge.')
    ap.add_argument('--judge-results', type=Path, default=None, help='Import pre-computed judge verdict JSON into report & cache.')
    ap.add_argument('--verdict-cache', type=Path, default=None, help='Path to persistent verdict_cache.json.')
    args = ap.parse_args(argv)

    if args.dump_bench_cards is not None:
        print(json.dumps(dump_bench_cards(args.dump_bench_cards), ensure_ascii=False, indent=2))
        return 0
    if args.eval_verdicts:
        res = eval_verdicts()
        print(json.dumps(res, ensure_ascii=False, indent=2))
        return 0
    if not args.inputs:
        ap.error('Provide at least one log or folder (or use --eval-verdicts).')
    rep = run_review(args.inputs, args.out_dir, max_strip_kinds=args.max_strip_kinds,
                     no_strips=args.no_strips, run_behaviour=not args.no_behaviour,
                     judge=args.judge, judge_model=args.judge_model, judge_escalate=args.judge_escalate,
                     judge_cmd=args.judge_cmd, judge_results=args.judge_results, verdict_cache=args.verdict_cache)
    print(f'wild_review: {len(rep["runs"])} run(s) {rep["total_days"]:.1f}d | {rep["total_occs"]} occs '
          f'(whole={rep["whole"]} broken={rep["broken"]} suspicious={rep["suspicious"]}) | '
          f'{len(rep["kinds"])} kinds | {rep["strips_rendered"]} strips | {rep["elapsed_s"]:.1f}s -> {args.out_dir}')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
