#!/usr/bin/env python
"""Machine digest of a recorded demo for the AI that fixes it (the user only watches the videos).

Every face, clip start, performance, emotion-course step, line and player action of the recording, keyed by video position
(`SEG@SEC`: segment number and seconds into that segment, the way user feedback names a moment), each with repo locators: the
presentation row and semantic id in moments.json, the Java call site, the state override, the CourseFaces row, the clip source,
the face entry and the dialogue key. Automatic problem flags carry the same positions and locators.

    <py> scripts/demo_digest.py <scene|demo-topic> [--at SEG:SEC | --at SEC] [--window SEC]   # locators around a moment, verdict notes
    <py> scripts/demo_digest.py refresh [<scene|demo-topic> ...]   # rewrite digest.json/.md and index.html (default: inbox demos)

Sources: the demo's subtitles.json (written by demo_record.py from the server log); recordings made before the presentation trace
records (fs, pf, pr and the ev call stacks) are marked `old`, and their call sites are grep guesses (`call?`).
"""
import argparse
import bisect
from datetime import datetime, timezone
from functools import cached_property, lru_cache
import json
import math
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / 'scripts') not in sys.path:
    sys.path.insert(0, str(ROOT / 'scripts'))

JAVA = 'src/main/java/io/github/longshou/mcyukkuri/'
LIB = 'standards/yukkuri-library/'
MOMENTS = LIB + 'presentation/moments.json'
NAMES = LIB + 'presentation/names.json'
STATES = LIB + 'presentation/state_overrides.json'
HOLDS = LIB + 'presentation/holds.json'
REGISTRY = LIB + 'expressions/registry.json'
LANG = 'src/main/resources/assets/mcyukkuri/lang/zh_cn.json'
ACTIONS = JAVA + 'entity/YukkuriAction.java'
ARBITER = JAVA + 'entity/presentation/PresentationArbiter.java'
STATE_JAVA = JAVA + 'entity/presentation/StateOverrides.java'
TRANSITIONS = 'standards/yukkuri-library/presentation/transitions.json'
MIND = JAVA + 'mind/MindLife.java'
ECOLOGY = JAVA + 'social/EcologyPresentation.java'
CLIP_SOURCES = (LIB + 'motions/variants/lore/recipe.json', LIB + 'interactions/toilet-contact/recipe.json',
                LIB + 'subspecies/predator/assembled/remilia/animation-rig.json')
SCENES = 'scripts/museum_scenarios_parts'
# Shared frames between a behaviour and what it shows: never the call site a fixer edits.
PLUMBING = ('entity/YukkuriEntity.java', 'entity/presentation/', 'mind/EmotionCourse.java', 'mind/MindLife.java')
# Locomotion, carrying and activity clips: their restarts are the body going about its business, not a repeated gesture.
BASE_CLIPS = frozenset((
    'idle', 'waddle', 'run', 'frail_walk', 'weak_crawl', 'walk_look_back', 'hop', 'hop_leg', 'turn', 'sleep', 'look_around', 'sway',
    'eat', 'drink', 'meal_content', 'mouth_item_pick', 'mouth_item_place', 'nest_place', 'nest_harvest', 'cold_stiff',
    'hat_cradle', 'hat_brim', 'boat_paddle', 'boat_paddle_braid', 'boat_drift', 'boat_steady', 'water_struggle',
    'water_struggle_tail', 'predator_fly', 'predator_dive', 'predator_land', 'predator_bite', 'predator_flap', 'predator_perch',
    'predator_hover', 'sumo_shove', 'struggle'))
POSITIVE, NEGATIVE = frozenset(('joy',)), frozenset(('sad', 'anger'))
STATE_FAMILIES = frozenset(('body', 'vacant'))   # sleep, cold, dying and remains faces: a body state, not an expression
REPEAT_WINDOW = 240   # ticks: a second start of the same gesture within 12 s reads as the gesture repeated (the bowing droop)
STIFF_SECONDS = 8.0   # one face held this long while the situation changes three times reads as a frozen face
STIFF_EVENTS = 2
GUESS_LIMIT = 4       # literal hits beyond this are a common word, not a call site
LINE_DELAY = 40       # ticks: a row's line may follow its face by a delay (moments.json `delay`, at most about 2 s)
MISMATCH_SECONDS = 1.0
FACING_WINDOW = 15    # ticks: a body-yaw turn this quick next to another body reads as a snap
FACING_NEAR = 2.0     # blocks
RULES = {
    'repeat-clip': 'an expressive clip starts again within 12 s (the gesture repeats)',
    'short-face': 'a face is visible under 0.5 s between two other looks (FACE-MOTION rule 1); authored=True: the clip timeline paints it',
    'eye-jump': 'adjacent faces move the eyes over 0.45 or resize them over 0.9 with no closed-eye face between (FACE-MOTION rule 3)',
    'family-jump': 'a joy face directly next to a sad or anger face, nothing between',
    'fallback-row': 'the row clip is missing on this form; the fallback chain played instead',
    'course-mismatch': 'a face of the opposite family to the running emotion course stage, held 1 s or more, not from the course',
    'stiff-face': 'one face (not a sleep or body-state face) held 8 s or more across two or more own lines, player actions or course steps',
}
COURSE_STAGES = ('onset', 'peak', 'easing')
COURSE_FAMILIES = {'grief': 'sad', 'parting': 'sad', 'terror': 'fear', 'rage': 'anger', 'joy': 'joy'}


# ---- repository indexes --------------------------------------------------------------------------------------------------------

class Repo:
    """Read-only indexes of the checkout the locators point into; line numbers are those of this checkout."""

    def __init__(self, root=ROOT):
        self.root = Path(root)

    @lru_cache(None)
    def json(self, rel):
        return json.loads((self.root / rel).read_text(encoding='utf-8'))

    @lru_cache(None)
    def lines(self, rel):
        path = self.root / rel
        return path.read_text(encoding='utf-8').splitlines() if path.is_file() else []

    def key_line(self, rel, key, section=None):
        """`rel:N` of the line that opens `"key":` (one level under `"section":` when given), else None."""
        lines = self.lines(rel)
        start, indent = 0, None
        if section is not None:
            head = f'"{section}":'
            for i, line in enumerate(lines):
                if line.strip().startswith(head):
                    start, indent = i + 1, len(line) - len(line.lstrip()) + 2
                    break
            else:
                return None
        needle = f'"{key}":'
        for i in range(start, len(lines)):
            line = lines[i]
            stripped = line.lstrip()
            if stripped.startswith(needle) and (indent is None or len(line) - len(stripped) == indent):
                return f'{rel}:{i + 1}'
        return None

    def text_line(self, rel, needle):
        for i, line in enumerate(self.lines(rel)):
            if needle in line:
                return f'{rel}:{i + 1}'
        return None

    @cached_property
    def literals(self):
        """{string literal: [`path:line`]} over the Java sources."""
        out = {}
        pattern = re.compile(r'"([a-z][a-z0-9_.:-]*)"')
        base = self.root / JAVA
        for path in sorted(base.rglob('*.java')):
            rel = path.relative_to(self.root).as_posix()
            for number, line in enumerate(path.read_text(encoding='utf-8').splitlines(), 1):
                for value in pattern.findall(line):
                    out.setdefault(value, []).append(f'{rel}:{number}')
        return out

    def literal(self, value, within=None, skip=('dialogue/',)):
        hits = self.literals.get(value, [])
        if within:
            return [h for h in hits if h.startswith(tuple(within))]
        return [h for h in hits if not any(part in h for part in skip)]

    def guess(self, value):
        """Call-site guesses for an id: its Java literals outside the dialogue tables, only when few enough to point somewhere."""
        hits = self.literal(value)
        return hits if len(hits) <= GUESS_LIMIT else []

    @cached_property
    def moments(self):
        return self.json(MOMENTS)

    @cached_property
    def names(self):
        return self.json(NAMES)

    @cached_property
    def faces(self):
        return self.json(REGISTRY)['faces']

    @cached_property
    def tiers(self):
        return self.json(HOLDS)['tiers']

    def name(self, kind, ident):
        row = self.names.get(kind, {}).get(ident)
        return row[0] if row else None

    def family(self, face):
        row = self.faces.get(face) or self.faces.get(self.faces.get(face, {}).get('frame_of', ''), {})
        return (row or {}).get('family')

    def row_loc(self, row):
        return self.key_line(MOMENTS, row, 'moments')

    def sem_loc(self, sem):
        return self.key_line(MOMENTS, sem, 'performances')

    def face_loc(self, face):
        return self.key_line(REGISTRY, face, 'faces')

    def clip_loc(self, clip):
        for rel in CLIP_SOURCES:
            hit = self.key_line(rel, clip, 'clips')
            if hit:
                return hit
        return None

    def action_loc(self, clip):
        hits = self.literal(clip, within=(ACTIONS,))
        return hits[0] if hits else None

    @cached_property
    def clip_faces(self):
        """{clip: faces its own authored timeline paints} from the lore recipe (a flash there is the clip's data, not a seam)."""
        from check_face_fit import resolve_clip
        clips = self.json(CLIP_SOURCES[0])['clips']
        return {name: {span[2] for span in resolve_clip(clips, name).get('faces', ())} for name in clips}

    def state_loc(self, state):
        return self.key_line(STATES, state, 'states')

    def course_loc(self, kind, stage):
        """The `course_rows` entry of transitions.json that holds this stage's faces (CourseFaces reads it as data)."""
        stage = 'PEAK' if stage == 'onset' else stage.upper()
        return self.text_line(TRANSITIONS, f'["{kind.upper()}", "{stage}"')

    def key_loc(self, key):
        return self.key_line(LANG, key)

    def behavior_row(self, behavior):
        return self.moments['behaviors'].get(behavior)

    def when(self, sem, row):
        """The `when` that selected `row` for `sem` (None: the unconditional last row)."""
        for spec in self.moments['performances'].get(sem, {}).get('rows', ()):
            if spec['row'] == row:
                return spec.get('when')
        return None

    def candidates(self, clip, face):
        """Rows whose first step plays `clip` with `face` at its start, and the semantic ids that select them."""
        rows = [ident for ident, row in self.moments['moments'].items()
                if row['steps'][0]['clip'] == clip and row['steps'][0]['faces'][:1] and row['steps'][0]['faces'][0][1] == face]
        sems = [sem for sem, spec in self.moments['performances'].items() if any(r['row'] in rows for r in spec['rows'])]
        return rows, sems

    def activity_sites(self, face):
        """Lines that write `face` in a class that declares an activity face (the providers YukkuriEntity.activityFace asks)."""
        out = []
        for hit in self.literals.get(face, []):
            rel = hit.rsplit(':', 1)[0]
            if any('activityFace()' in line or 'urgeFace()' in line for line in self.lines(rel)):
                out.append(hit)
        return out

    @lru_cache(None)
    def scene_loc(self, scene):
        base = self.root / SCENES
        for path in sorted(base.glob('*.py')) + [self.root / 'scripts/museum_scenarios.py']:
            rel = path.relative_to(self.root).as_posix()
            for number, line in enumerate(self.lines(rel), 1):
                if re.search(rf"""[(\[{{,]\s*['"]{re.escape(scene)}['"]\s*,""", line):
                    return f'{rel}:{number}'
        return None

    @cached_property
    def field_titles(self):
        try:
            from museum_fields import FIELDS
        except ImportError:
            return {}
        return {f.id: f.title for f in FIELDS}


def lean(weights, traits):
    """FaceTier.lean of a row: .5 plus each named trait's weight times its distance from 50 (0-100 traits)."""
    return round(.5 + sum(w * (traits[k] - 50) / 100 for k, w in weights.items()), 3)


def call_frames(frames):
    """Repo paths of the frames that are not shared plumbing, nearest first."""
    return [JAVA + f for f in frames if not f.startswith(PLUMBING)]


# ---- clock ---------------------------------------------------------------------------------------------------------------------

class Clock:
    """Scene ticks to video positions: segment number (1-based), seconds into that segment, seconds into the recording."""

    def __init__(self, videos):
        self.origin = videos[0]['first_tick']
        self.segments = [(i + 1, v['first_tick'], v['last_tick'], v['file']) for i, v in enumerate(videos)]
        self.starts = [s[1] for s in self.segments]

    def at(self, tick):
        index = max(0, bisect.bisect_right(self.starts, tick) - 1)
        seg, first, _, _ = self.segments[index]
        return seg, round((tick - first) / 20, 2), round((tick - self.origin) / 20, 2)

    def pos(self, tick):
        seg, sec, _ = self.at(tick)
        return f'{seg}@{sec:04.1f}'

    def tick(self, seg, sec):
        return self.segments[seg - 1][1] + round(sec * 20)


# ---- digest --------------------------------------------------------------------------------------------------------------------

def face_runs(rows, end):
    """[(start, end, face, clip at its start)] per face change; ticks are scene ticks."""
    runs = []
    for row in rows:
        if runs and runs[-1][2] == row['face']:
            continue
        if runs:
            runs[-1][1] = row['scene_tick']
        runs.append([row['scene_tick'], end, row['face'], row['clip']])
    return [tuple(r) for r in runs]


def clip_starts(rows):
    """[(tick, clip, restarted)] whenever the clip changes or restarts from its first frame."""
    out, prev = [], None
    for row in rows:
        if row['clip'] != prev or row.get('restart'):
            out.append((row['scene_tick'], row['clip'], bool(row.get('restart')) and row['clip'] == prev))
            prev = row['clip']
    return out


def latest(items, tick, key='scene_tick'):
    found = None
    for item in items:
        if item[key] > tick:
            break
        found = item
    return found


class Digest:
    def __init__(self, timeline, repo, topic, verdict=None, recorded=None, commit=None):
        self.t, self.repo, self.topic = timeline, repo, topic
        self.clock = Clock(timeline['videos'])
        self.start_gt = timeline['start_game_time']
        self.end = timeline['end_game_time'] - self.start_gt
        self.first = timeline['videos'][0]['first_tick']
        self.sourced = 'face_sources' in timeline
        self.letters = {uid: chr(ord('A') + i) for i, uid in enumerate(timeline['actors'])}
        self.verdict, self.recorded, self.commit = verdict, recorded, commit

    # -- per-actor views --
    def rows(self, uid):
        return self.t['trace_states'].get(uid, [])

    def source_at(self, uid, tick):
        return latest(self.t.get('face_sources', {}).get(uid, []), tick)

    def course_at(self, uid, tick):
        state = None
        for c in self.t.get('courses', ()):
            if c['actor'] != uid or c['scene_tick'] > tick or c['verb'] == 'face_step':
                continue
            state = None if c['verb'] in ('ended', 'resolved') else c
        return state

    def performance(self, uid, row, tick):
        found = None
        for p in self.t.get('performances', ()):
            if p['actor'] == uid and p['row'] == row and p['scene_tick'] <= tick:
                found = p
        return found

    def speech_near(self, uid, tick):
        """The line this actor starts with a face change: at the same tick, or up to two seconds later (a row's delayed line)."""
        return next((s for s in self.t['speeches'] if s['actor'] == uid and -2 <= s['scene_tick'] - tick <= LINE_DELAY), None)

    def course_begun(self, uid, tick):
        found = None
        for c in self.t.get('courses', ()):
            if c['actor'] == uid and c['verb'] in ('begun', 'renewed') and c['scene_tick'] <= tick:
                found = c
        return found

    # -- locators --
    def source_fields(self, uid, tick, face, clip):
        """What picked this face and where to change it: {from, id, sem, when, facts, lean, hold, course, event, loc, guess}."""
        repo, out, loc = self.repo, {}, {}
        if clip:
            loc['clip'] = repo.clip_loc(clip) or repo.action_loc(clip)
        loc['face'] = repo.face_loc(face)
        course = self.course_at(uid, tick)
        if course:
            out['course'] = f'{course["kind"]}.{course["stage"]}'
        src = self.source_at(uid, tick) if self.sourced else None
        speech = self.speech_near(uid, tick)
        if speech:
            out['event'] = speech['event']
        if src:
            kind, ident = src['from'], src['id']
            out.update({'from': kind, 'id': ident})
            if src.get('want'):
                out['want'] = src['want']
            if kind == 'row':
                loc['row'] = repo.row_loc(ident)
                perf = self.performance(uid, ident, tick)
                if perf:
                    out['sem'] = perf['sem']
                    loc['sem'] = repo.sem_loc(perf['sem'])
                    out['when'] = repo.when(perf['sem'], ident)
                    out['facts'] = {k: v for k, v in perf['facts'].items() if v not in ('', None, [])}
                    loc['call'] = call_frames(perf['at'])[:2]
                row = repo.moments['moments'].get(ident, {})
                if row.get('hold'):
                    tier = repo.tiers[row['hold']]
                    out['hold'] = dict(tier=row['hold'], range=[tier['lo'], tier['hi']])
                    profile = self.t.get('profiles', {}).get(uid)
                    if profile and row.get('lean'):
                        value = lean(row['lean'], profile['traits'])
                        # FaceTier.hold before its +-10% per-individual jitter.
                        out['hold'].update(lean=value, ticks=round(tier['lo'] + (tier['hi'] - tier['lo']) * min(max(value, 0), 1)))
            elif kind in ('reaction', 'linger'):
                # The reaction's own line carries the stack of the code that showed it; else the event id's literals.
                own = speech if speech and speech['event'] == ident else None
                calls = call_frames(own.get('at', []))[:2] if own else []
                if calls:
                    loc['call'] = calls
                elif ident:
                    loc['call'], out['guess'] = repo.guess(ident), True
            elif kind == 'state':
                loc['state'] = repo.state_loc(ident)
                loc['call'] = repo.literal(ident, within=(ARBITER, STATE_JAVA))[:2]
            elif kind == 'course':
                c_kind, _, c_stage = ident.partition('.')
                loc['course'] = repo.course_loc(c_kind, c_stage)
                begun = self.course_begun(uid, tick)
                if begun and begun.get('at'):
                    loc['call'] = call_frames(begun['at'])[:2]
            elif kind == 'mind':
                loc['call'] = [repo.text_line(MIND, 'public String face(String fallback)')]
            elif kind == 'activity':
                loc['call'], out['guess'] = repo.activity_sites(face)[:3], True
            elif kind == 'moment':
                loc['row'] = repo.row_loc(ident)
            elif kind == 'presenter':
                row = repo.behavior_row(ident) or 'fallback_idle'
                out['row'] = row
                loc['row'] = repo.row_loc(row)
                loc['call'] = [repo.text_line(ECOLOGY, 'public static String expression(')]
        elif not self.sourced:
            # Old recording: what the face and the line at that tick suggest.
            out['guess'] = True
            if speech:
                loc['call'] = repo.guess(speech['event'])
            rows, sems = repo.candidates(clip, face) if face != 'neutral' else ((), ())
            if rows:
                out['rows?'] = rows[:3]
                out['sems?'] = sems[:3]
        out['loc'] = {k: v for k, v in loc.items() if v}
        return out

    # -- moments --
    def moments(self):
        out = []
        names = self.repo.name
        for uid, letter in self.letters.items():
            rows = self.rows(uid)
            runs = face_runs(rows, self.end)
            starts = {tick: restarted for tick, _, restarted in clip_starts(rows)}
            held = {r[0]: round((r[1] - r[0]) / 20, 2) for r in runs}
            sources = {s['scene_tick'] for s in self.t.get('face_sources', {}).get(uid, ())}
            for tick in sorted(set(held) | set(starts) | sources):
                row = latest(rows, tick)
                if row is None:
                    continue
                entry = dict(pos=self.clock.pos(tick), s=self.clock.at(tick)[2], tick=tick, actor=letter, kind='face',
                             face=row['face'], face_zh=names('face', row['face']), clip=row['clip'],
                             clip_zh=names('clip', row['clip']))
                if tick in held:
                    entry['held'] = held[tick]
                if tick in starts:
                    entry['clip_start'] = 'restart' if starts[tick] else 'start'
                entry.update(self.source_fields(uid, tick, row['face'], row['clip']))
                out.append(entry)
        for s in self.t['speeches']:
            letter = self.letters.get(s['actor'])
            calls = call_frames(s.get('at', []))[:2]
            loc = {'key': self.repo.key_loc(s['key']), 'call': calls or self.repo.guess(s['event'])}
            out.append(dict(pos=self.clock.pos(s['scene_tick']), s=self.clock.at(s['scene_tick'])[2], tick=s['scene_tick'],
                            actor=letter, kind='say', event=s['event'], line=s['line'], text=s['shown'],
                            guess=not calls, loc={k: v for k, v in loc.items() if v}))
        for a in self.t['player_actions']:
            out.append(dict(pos=self.clock.pos(a['scene_tick']), s=self.clock.at(a['scene_tick'])[2], tick=a['scene_tick'],
                            actor=self.letters.get(a['actor']), kind='player', action=a['action'],
                            **({'reason': a['reason']} if a.get('reason') else {})))
        for c in self.t.get('courses', ()):
            tick = c['scene_tick']
            entry = dict(pos=self.clock.pos(tick), s=self.clock.at(tick)[2], tick=tick, actor=self.letters.get(c['actor']),
                         kind='course', verb=c['verb'], course=c['kind'])
            for key in ('stage', 'strength', 'length', 'cause', 'by', 'from', 'to'):
                if c.get(key) is not None:
                    entry[key] = c[key]
            loc = {}
            if c.get('stage') and c['kind'] in COURSE_FAMILIES:
                loc['course'] = self.repo.course_loc(c['kind'], c['stage'])
            if c.get('at'):
                loc['call'] = call_frames(c['at'])[:3]
            entry['loc'] = {k: v for k, v in loc.items() if v}
            out.append(entry)
        for p in self.t.get('performances', ()):
            tick = p['scene_tick']
            out.append(dict(pos=self.clock.pos(tick), s=self.clock.at(tick)[2], tick=tick, actor=self.letters.get(p['actor']),
                            kind='perform', sem=p['sem'], row=p['row'], shown=p['shown'], when=self.repo.when(p['sem'], p['row']),
                            loc={k: v for k, v in dict(sem=self.repo.sem_loc(p['sem']), row=self.repo.row_loc(p['row']),
                                                       call=call_frames(p['at'])[:2]).items() if v}))
        for c in self.t.get('choreo', ()):
            if c['face'] == c['declared']:
                continue
            tick = c['scene_tick']
            out.append(dict(pos=self.clock.pos(tick), s=self.clock.at(tick)[2], tick=tick, actor=self.letters.get(c['actor']),
                            kind='beat', beat=c['beat'], face=c['face'], declared=c['declared'], line=c['line'],
                            loc={'call': call_frames(c.get('at', []))[:2]} if c.get('at') else {}))
        order = {'player': 0, 'perform': 1, 'course': 2, 'face': 3, 'beat': 4, 'say': 5}
        out.sort(key=lambda e: (e['tick'], order[e['kind']], e['actor'] or ''))
        return out

    # -- flags --
    def flags(self, moments):
        from check_face_fit import MAX_ANCHOR, MAX_SIZE, MIN_SPAN, anchor_shift, closed, merged
        repo, out = self.repo, []
        by_tick = {(m['actor'], m['tick']): m for m in moments if m['kind'] == 'face'}

        def loc_of(letter, ticks):
            merged_loc = {}
            for tick in ticks:
                entry = by_tick.get((letter, tick))
                for key, value in (entry or {}).get('loc', {}).items():
                    values = value if isinstance(value, list) else [value]
                    bucket = merged_loc.setdefault(key, [])
                    bucket.extend(v for v in values if v not in bucket)
            return {k: v[:3] for k, v in merged_loc.items()}

        def flag(rule, letter, ticks, **detail):
            ticks = sorted(ticks)
            guess = any(by_tick.get((letter, tick), {}).get('guess') for tick in ticks)
            out.append(dict(rule=rule, actor=letter, pos=self.clock.pos(ticks[0]), until=self.clock.pos(ticks[-1]),
                            ticks=ticks[:8], **detail, loc=loc_of(letter, ticks), **({'guess': True} if guess else {})))

        for uid, letter in self.letters.items():
            rows = self.rows(uid)
            # repeat-clip
            starts = {}
            for tick, clip, _ in clip_starts(rows):
                if clip not in BASE_CLIPS and tick >= self.first - 20:
                    starts.setdefault(clip, []).append(tick)
            for clip, ticks in starts.items():
                cluster = [ticks[0]]
                for tick in ticks[1:] + [None]:
                    if tick is not None and tick - cluster[-1] <= REPEAT_WINDOW:
                        cluster.append(tick)
                        continue
                    if len(cluster) >= 2:
                        flag('repeat-clip', letter, cluster, clip=clip, clip_zh=repo.name('clip', clip), count=len(cluster))
                    if tick is not None:
                        cluster = [tick]
            # face runs as looks (FACE-MOTION: same look merged, a closed-eye blink inside one look ignored)
            runs = face_runs(rows, self.end)
            spans = [[a / 20, b / 20, face] for a, b, face, _ in runs]
            looks, _ = merged(spans, False) if len(spans) > 1 else (spans, False)
            looks = [(round(a * 20), round(b * 20), face) for a, b, face in looks]
            clip_at = {a: clip for a, _, _, clip in runs}
            groups = {}
            for i, (a, b, face) in enumerate(looks):
                if b <= self.first:
                    continue
                if 0 < i < len(looks) - 1 and (b - a) / 20 < MIN_SPAN - 1e-6:
                    groups.setdefault(('short-face', face, clip_at.get(a, '')), []).append(a)
                if i + 1 < len(looks):
                    nxt = looks[i + 1][2]
                    if not (closed(face) or closed(nxt)):
                        shift, size = anchor_shift(face, nxt)
                        if shift > MAX_ANCHOR or size > MAX_SIZE:
                            groups.setdefault(('eye-jump', face, nxt), []).append(looks[i + 1][0])
                    fa, fb = repo.family(face), repo.family(nxt)
                    if fa in POSITIVE and fb in NEGATIVE or fa in NEGATIVE and fb in POSITIVE:
                        groups.setdefault(('family-jump', face, nxt), []).append(looks[i + 1][0])
            for (rule, x, y), ticks in groups.items():
                if rule == 'short-face':
                    flag(rule, letter, ticks, face=x, clip=y, count=len(ticks), authored=x in repo.clip_faces.get(y, ()))
                else:
                    flag(rule, letter, ticks, pair=f'{x}>{y}', count=len(ticks))
            # stiff-face
            events = sorted({s['scene_tick'] for s in self.t['speeches'] if s['actor'] == uid}
                            | {a['scene_tick'] for a in self.t['player_actions'] if a['actor'] == uid}
                            | {c['scene_tick'] for c in self.t.get('courses', ()) if c['actor'] == uid})
            for a, b, face in looks:
                if (b - a) / 20 >= STIFF_SECONDS and b > self.first and repo.family(face) not in STATE_FAMILIES:
                    inside = [e for e in events if a < e < b]
                    if len(inside) >= STIFF_EVENTS:
                        flag('stiff-face', letter, [a], face=face, held=round((b - a) / 20, 1), changes=len(inside),
                             until_pos=self.clock.pos(b))
            # course-mismatch (needs face sources: a face the course itself picked always matches it)
            if self.sourced:
                for a, b, face in looks:
                    if (b - a) / 20 < MISMATCH_SECONDS or b <= self.first:
                        continue
                    course = self.course_at(uid, a)
                    src = self.source_at(uid, a)
                    if not course or course['stage'] not in COURSE_STAGES or (src and src['from'] in ('course', 'state')):
                        continue
                    want = COURSE_FAMILIES.get(course['kind'])
                    fam = repo.family(face)
                    if want != 'joy' and fam == 'joy' or want == 'joy' and fam in ('sad', 'anger', 'fear'):
                        flag('course-mismatch', letter, [a], face=face, course=f'{course["kind"]}.{course["stage"]}',
                             held=round((b - a) / 20, 1))
        for f in self.t.get('fallbacks', ()):
            letter = self.letters.get(f['actor'])
            out.append(dict(rule='fallback-row', actor=letter, pos=self.clock.pos(f['scene_tick']), until=self.clock.pos(f['scene_tick']),
                            ticks=[f['scene_tick']], sem=f['sem'], row=f['row'], form=f['form'], target=f['target'],
                            loc={k: v for k, v in dict(sem=repo.sem_loc(f['sem']), row=repo.row_loc(f['row'])).items() if v}))
        out.sort(key=lambda f: (f['ticks'][0], f['rule']))
        return out

    def facing(self):
        """Per flying predator: the largest body-yaw turn inside any FACING_WINDOW ticks while within FACING_NEAR blocks of
        another actor (the user's "立马一百八十度回头" test), with where and when; from the dense pose rows of the recording."""
        pose = self.t.get('pose') or {}
        out = []
        for uid, letter in self.letters.items():
            rows = pose.get(uid, [])
            if not any(r['clip'].startswith('predator_') for r in self.rows(uid)):
                continue
            others = {self.letters[o]: {r[0]: r for r in pose.get(o, [])} for o in self.letters if o != uid}
            best = widest = None
            for i, row in enumerate(rows):
                if row[0] < self.first:
                    continue
                near = [(math.dist(row[1:4], at[row[0]][1:4]), name) for name, at in others.items() if row[0] in at]
                if not near:
                    continue
                for later in rows[i + 1:]:
                    if later[0] - row[0] > FACING_WINDOW:
                        break
                    turn = abs((later[4] - row[4] + 180) % 360 - 180)
                    found = dict(actor=letter, turn=round(turn), from_tick=row[0], to_tick=later[0],
                                 near=round(min(near)[0], 1), of=min(near)[1], pos=self.clock.pos(row[0]))
                    if widest is None or turn > widest['turn']:
                        widest = found
                    if min(near)[0] < FACING_NEAR and (best is None or turn > best['turn']):
                        best = found
            if widest:
                out.append(dict(widest, within=best))
        return out

    def build(self):
        moments = self.moments()
        flags = self.flags(moments)
        scene = self.t['scene']
        missing = [] if self.sourced else ['face_source', 'performance', 'profile', 'call_sites']
        if 'courses' not in self.t:
            missing.append('course')
        actors = {}
        for uid, letter in self.letters.items():
            info = dict(uuid=uid, name=self.t['actors'][uid]['name'], species=self.t['actors'][uid]['species'])
            profile = self.t.get('profiles', {}).get(uid)
            if profile:
                info.update(form=profile['form'], stage=profile['stage'], traits=profile['traits'])
            actors[letter] = info
        return dict(
            demo=self.topic,
            scene=dict(id=scene.get('id'), number=scene.get('number'), label=scene.get('label'), field=scene.get('field'),
                       field_title=self.repo.field_titles.get(scene.get('field')), watch=scene.get('watch'),
                       loc=self.repo.scene_loc(scene.get('id', ''))),
            recording=dict(kind='sourced' if self.sourced else 'old', missing=missing, commit=self.commit,
                           recorded=self.recorded, start_game_time=self.start_gt),
            verdict=self.verdict,
            segments=[dict(seg=seg, file=file, start_s=round((first - self.first) / 20, 2), end_s=round((last - self.first) / 20, 2),
                           first_tick=first, last_tick=last) for seg, first, last, file in self.clock.segments],
            actors=actors,
            rules=RULES,
            flags=flags,
            facing=self.facing(),
            moments=moments,
        )


# ---- text ----------------------------------------------------------------------------------------------------------------------

def loc_text(loc, guess=False):
    parts = []
    for key in ('call', 'sem', 'row', 'state', 'course', 'clip', 'key'):
        value = loc.get(key)
        if not value:
            continue
        values = value if isinstance(value, list) else [value]
        label = f'{key}?' if key == 'call' and guess else key
        parts.append(f'{label}=' + ','.join(values))
    return ' '.join(parts)


def named(ident, zh):
    return f'{ident}({zh})' if zh else ident


def moment_line(m):
    head = f'{m["pos"]} {m["actor"] or "-"}'
    if m['kind'] == 'face':
        bits = [f'face={named(m["face"], m.get("face_zh"))}', f'clip={named(m["clip"], m.get("clip_zh"))}'
                + {'start': '+', 'restart': '+again'}.get(m.get('clip_start'), '')]
        if 'held' in m:
            bits.append(f'held={m["held"]}s')
        if m.get('from'):
            bits.append(f'src={m["from"]}:{m.get("id") or "-"}')
        if m.get('want'):
            bits.append(f'gated_from={m["want"]}')
        for key in ('sem', 'course', 'event'):
            if m.get(key):
                bits.append(f'{key}={m[key]}')
        if m.get('when'):
            bits.append('when=' + ','.join(f'{k}:{v}' for k, v in m['when'].items()))
        if m.get('hold'):
            hold = m['hold']
            bits.append(f'hold={hold["tier"]}[{hold["range"][0]},{hold["range"][1]}]'
                        + (f' lean={hold["lean"]} ~{hold["ticks"]}t' if 'lean' in hold else ''))
        if m.get('rows?'):
            bits.append('rows?=' + ','.join(m['rows?']))
        if m.get('sems?'):
            bits.append('sems?=' + ','.join(m['sems?']))
    elif m['kind'] == 'say':
        bits = [f'say {m["event"]} {m["line"]} 「{m["text"]}」']
    elif m['kind'] == 'player':
        bits = [f'player {m["action"]}' + (f' reason={m["reason"]}' if m.get('reason') else '')]
    elif m['kind'] == 'course':
        bits = [f'course {m["verb"]} {m["course"]}' + (f'.{m["stage"]}' if m.get('stage') else '')]
        bits += [f'{k}={m[k]}' for k in ('strength', 'length', 'cause', 'by', 'from', 'to') if m.get(k) is not None]
    elif m['kind'] == 'perform':
        bits = [f'perform {m["sem"]} -> {m["row"]} shown={str(m["shown"]).lower()}']
        if m.get('when'):
            bits.append('when=' + ','.join(f'{k}:{v}' for k, v in m['when'].items()))
    else:
        bits = [f'beat {m["beat"]} face={m["face"]} declared={m["declared"]} line={m["line"]}']
    loc = {k: v for k, v in m.get('loc', {}).items() if not (k == 'clip' and m.get('clip') in BASE_CLIPS)}
    loc = loc_text(loc, m.get('guess'))
    return f'{head} ' + ' '.join(bits) + (f' | {loc}' if loc else '')


def flag_line(f):
    keys = [k for k in ('clip', 'face', 'pair', 'count', 'authored', 'held', 'changes', 'course', 'sem', 'row', 'form', 'target') if k in f]
    detail = ' '.join(f'{k}={f[k]}' for k in keys)
    span = f['pos'] if f['pos'] == f['until'] else f'{f["pos"]}..{f["until"]}'
    loc = loc_text(f.get('loc', {}), f.get('guess'))
    return f'{span} {f["actor"] or "-"} [{f["rule"]}] {detail}' + (f' | {loc}' if loc else '')


def verdict_line(v):
    if not v:
        return 'verdict: none'
    reasons = ','.join(v.get('reasons') or []) or '-'
    note = v.get('note') or ''
    return f'verdict: {v["verdict"]} {v["ts"][:16]} reasons={reasons}' + (f' note=「{note}」' if note else '')


def header(d):
    s, r = d['scene'], d['recording']
    lines = [f'# {d["demo"]} | {s["label"]} | scene={s["id"]} {s.get("loc") or ""}'.rstrip(),
             f'recording: {r["kind"]}' + (f' missing={",".join(r["missing"])}' if r['missing'] else '')
             + (f' commit={r["commit"][:9]}' if r.get('commit') else '') + (f' recorded={r["recorded"]}' if r.get('recorded') else ''),
             verdict_line(d['verdict']),
             'segments: ' + ' | '.join(f'{g["seg"]}={g["file"]} {g["start_s"]}-{g["end_s"]}s' for g in d['segments']),
             'actors: ' + ' | '.join(f'{k}={a["name"]} {a.get("form") or a["species"]}'
                                     + (f' {a["stage"]}' if a.get('stage') else '')
                                     + (' ' + ' '.join(f'{t}={v}' for t, v in a['traits'].items()) if a.get('traits') else '')
                                     for k, a in d['actors'].items()),
             'legend: pos=SEG@SEC (video segment, seconds into it); src=what picked the face; call?=grep guess; paths repo-relative']
    return lines


def compact(moments):
    """Rapid alternation of faces inside one clip and source (a mouth or blink loop) as one line per run."""
    out, i = [], 0
    while i < len(moments):
        m = moments[i]
        if m['kind'] != 'face':
            out.append(moment_line(m))
            i += 1
            continue
        j = i
        faces = {m['face']}
        while (j + 1 < len(moments) and moments[j + 1]['kind'] == 'face' and moments[j + 1]['actor'] == m['actor']
               and moments[j + 1]['clip'] == m['clip'] and moments[j + 1].get('id') == m.get('id')
               and 'clip_start' not in moments[j + 1] and moments[j].get('held', 99) < 1.0
               and len(faces | {moments[j + 1]['face']}) <= 2):
            j += 1
            faces.add(moments[j]['face'])
        if j - i >= 3:
            line = moment_line(m)
            out.append(line.replace(f'face={named(m["face"], m.get("face_zh"))}',
                                    f'faces={"/".join(sorted(faces))} x{j - i + 1} until={moments[j]["pos"]}', 1))
            i = j + 1
        else:
            out.append(moment_line(m))
            i += 1
    return out


def markdown(d):
    lines = header(d)
    lines.append('rules: ' + ' | '.join(f'{k}: {v}' for k, v in d['rules'].items()))
    lines.append(f'flags ({len(d["flags"])}):')
    lines += ['  ' + flag_line(f) for f in d['flags']] or ['  none']
    if d.get('facing'):
        lines.append(f'facing (largest body-yaw turn within {FACING_WINDOW} ticks: under {FACING_NEAR} blocks from another actor / anywhere):')
        for f in d['facing']:
            w = f['within']
            lines.append(f'  {f["actor"]} near: ' + (f'{w["turn"]} deg ticks {w["from_tick"]}-{w["to_tick"]} {w["near"]} blocks from {w["of"]} at {w["pos"]}' if w else 'none')
                         + f' | any: {f["turn"]} deg ticks {f["from_tick"]}-{f["to_tick"]} {f["near"]} blocks from {f["of"]} at {f["pos"]}')
    lines.append('timeline:')
    lines += ['  ' + line for line in compact(d['moments'])]
    return '\n'.join(lines) + '\n'


# ---- files ---------------------------------------------------------------------------------------------------------------------

def topic_of(arg):
    return arg if arg.startswith('demo-') else f'demo-{arg}'


def available(root=ROOT):
    """Whether this checkout carries the presentation library the digest reads (a code-only sparse worktree and the Colab job
    tree do not: there subtitles.json is written alone and the digest is built where the library is, e.g. after download)."""
    return (Path(root) / LIB).is_dir()


def require_library():
    if not available():
        raise SystemExit(f'demo_digest needs {LIB} in {ROOT}: run `git sparse-checkout disable` there or use the main checkout')


def verdicts():
    import preview
    return preview.verdict_records()


def recorded_at(directory, videos):
    path = directory / videos[0]['file']
    if not path.is_file():
        return None
    return datetime.fromtimestamp(path.stat().st_mtime, timezone.utc).isoformat(timespec='seconds')


def digest_of(directory, repo=None, records=None, recorded=None):
    timeline = json.loads((directory / 'subtitles.json').read_text(encoding='utf-8'))
    meta = directory / 'colab_meta.json'
    commit = json.loads(meta.read_text(encoding='utf-8')).get('commit') if meta.is_file() else None
    records = verdicts() if records is None else records
    return Digest(timeline, repo or Repo(), directory.name, verdict=records.get(directory.name),
                  recorded=recorded or recorded_at(directory, timeline['videos']), commit=commit).build()


def write(directory, digest):
    (directory / 'digest.json').write_text(json.dumps(digest, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    (directory / 'digest.md').write_text(markdown(digest), encoding='utf-8')


def parse_at(value, clock):
    if ':' in value:
        seg, sec = value.split(':', 1)
        return clock.tick(int(seg), float(sec))
    return clock.origin + round(float(value.rstrip('s')) * 20)


def show(args):
    import preview
    directory = preview.OUT / topic_of(args.demo)
    digest = digest_of(directory)
    if args.at is None:
        sys.stdout.write(markdown(digest))
        return 0
    clock = Clock([dict(first_tick=g['first_tick'], last_tick=g['last_tick'], file=g['file']) for g in digest['segments']])
    tick = parse_at(args.at, clock)
    lo, hi = tick - round(args.window * 20), tick + round(args.window * 20)
    lines = header(digest)
    lines.append(f'window: {clock.pos(lo)}..{clock.pos(hi)} (ticks {lo}..{hi})')
    near = [f for f in digest['flags'] if f['ticks'][0] <= hi and f['ticks'][-1] >= lo]
    lines.append(f'flags ({len(near)}):')
    lines += ['  ' + flag_line(f) for f in near] or ['  none']
    lines.append('timeline:')
    lines += ['  ' + moment_line(m) for m in digest['moments'] if lo <= m['tick'] <= hi]
    print('\n'.join(lines))
    return 0


def inbox_demos():
    import preview
    return [item['id'] for item in preview.read_inbox(preview.OUT / 'inbox') if item['id'].startswith('demo-')]


def refresh(args):
    """Rewrite digest.json, digest.md and index.html of recorded demos from their subtitles.json (no capture, no encoding)."""
    import demo_record
    import preview
    repo, records = Repo(), verdicts()
    labels = demo_record.Labels.load(ROOT)
    topics = [topic_of(t) for t in args.demos] or inbox_demos()
    for topic in topics:
        directory = preview.OUT / topic
        if not (directory / 'subtitles.json').is_file():
            print(f'{topic}: no subtitles.json, skipped')
            continue
        digest = digest_of(directory, repo, records)
        write(directory, digest)
        timeline = json.loads((directory / 'subtitles.json').read_text(encoding='utf-8'))
        (directory / 'index.html').write_text(demo_record.demo_page(timeline, labels), encoding='utf-8')
        print(f'{topic}: {digest["recording"]["kind"]}, {len(digest["moments"])} moments, {len(digest["flags"])} flags')
    catalog = preview.OUT / 'entries.json'
    preview.refresh_inbox(preview.OUT, preview.read(catalog)['entries'] if catalog.is_file() else [])
    return 0


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    require_library()
    argv = sys.argv[1:] if argv is None else argv
    if argv[:1] == ['refresh']:
        ap = argparse.ArgumentParser(prog='demo_digest.py refresh', description=refresh.__doc__)
        ap.add_argument('demos', nargs='*', help='scene ids or demo topics (default: every demo on the review inbox)')
        return refresh(ap.parse_args(argv[1:]))
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('demo', help='scene id or demo-<scene> topic')
    ap.add_argument('--at', help='SEG:SEC (segment and seconds into it, as the user names a moment) or SEC (whole recording)')
    ap.add_argument('--window', type=float, default=3.0, help='seconds either side of --at (default 3)')
    return show(ap.parse_args(argv))


if __name__ == '__main__':
    raise SystemExit(main())
