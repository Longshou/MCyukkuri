#!/usr/bin/env python
"""Auto-record scripted museum demos with burned-in subtitles and inbox publishing.

Usage:
    <py> scripts/demo_record.py [--worktree PATH] [--reuse DIR] [--camera auto|vantage]
        [--follow-offset L U F] [--step 1] [--max-seconds 40]
        [--from-demo-needed] [--no-early-stop] [--list-cameras] [--no-inbox]
        [--view VIEW_ID ...] [scene ...]

When `--worktree` is omitted and HEAD differs from `.local/experimental-map/museum-runtime.json`, reuses or creates
a detached worktree `.worktrees/demo-<sha9>`. Launches the hidden capture client directly (sharing `capture_museum`'s
scene-plan builder while skipping its unused pose readout/contact sheet), packs compatible scenes into shared client
sessions to amortize startup and museum build, stops early ONLY on a scene's authored `demo_stop` signal or the
existing predator kill/cap rule (matching `trim_to_story`; opt out with `--no-early-stop` or `--window`, every other
scene records its full demo window), and retries any failed/crashed scene once before reporting it by name.
Default `--step 1` records every game tick at an even 1x 20 fps: the client freezes the world and steps one tick per
frame, drawing each at the same moment of its tick (dual-protagonist scenes composite side-by-side). `--camera auto` derives close-up follow targets from `protagonists` / `smoke.commands` /
`scn_lead` / first tagged yukkuri. `demo_tracks` schedules world-axis eye and aim offsets per view by scene tick.
Otherwise it honors `demo_track`, `demo_ticks` and `demo_offset`, and shifts within a ±65° front arc when
occluded. Burns Chinese-only subtitles with cached bands and pipes raw RGB frames directly into `ffmpeg` (no temp
PNG round-trip), writes `.local/previews/demo-<scene>/` (`subtitles.json`, `frame_coverage`, `digest.json`/`.md`),
and registers `--kind motion` in the review inbox unless `--no-inbox`. `--from-demo-needed` records every
watch-only scene currently listed by `playtest_list.py --demo-needed`. Offline tests: `<py> scripts/test_demo_record.py`.
"""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import nullcontext
import html
import importlib
import json
import math
import os
from pathlib import Path
import re
import secrets
import shlex
import shutil
import signal
import subprocess
import sys
import threading
import time

from PIL import Image, ImageDraw

sys.dont_write_bytecode = True
import demo_digest
import film_stages
import headless_server as server
import preview

ROOT = Path(__file__).resolve().parents[1]
E = html.escape
# One screenshot per game tick: the client freezes the world and steps it one tick per frame (MuseumCapture lockstep).
CAPTURE_STEP = 1

ENTITY_LOG_RE = re.compile(
    r'\[([a-z0-9_-]+)\]\s+(\S+)\s+#(\d+)\s+uuid=([0-9a-fA-F-]+)\s+t=(\d+)\s+dim=\S+\s+'
    r'pos=-?\d+,\s*-?\d+,\s*-?\d+\s+(.*)$'
)
WORLD_LOG_RE = re.compile(r'\[([a-z0-9_-]+)\]\s+t=(\d+)\s+dim=\S+\s+(.*)$')
SPEECH_RE = re.compile(
    r'line event=(\S+)(?:\s+line=(\S+))?\s+key=(\S+)\s+until=(\d+)\s+voiceTier=(\S+)(?:\s+shown=(.*))?$'
)
ACK_RE = re.compile(
    r'ack action=(\w+)\s+latency=(\d+)\s+variant=(\w+)\s+face=(\S+)\s+shown=(\w+)\s+escalated=(\w+)'
)
ANSWERED_RE = re.compile(r'interaction answered by the pet;\s+player=\S+\s+action=(\w+)\s+reason=(\w+)')
EVENT_RE = re.compile(
    r'event (\w+)(?:\s+reason=(\w+))?(?:\s+action=(\w+))?\s+variant=(\w+)\s+face=(\S+)'
    r'(?:\s+shown=(\w+))?(?:\s+escalated=(\w+))?'
)
CARE_RESULT_RE = re.compile(r'care result;\s+actor=\S+\s+action=(\w+)\s+success=(\w+)')
REFUSED_RE = re.compile(r'interaction refused;\s+player=\S+\s+action=(\w+)\s+reason=(\w+)')
PROFILE_RE = re.compile(r'profile opened readonly=(\w+)')
YARD_CALL_RE = re.compile(r'yard call;\s+player=\S+\s+action=(\w+)\s+pets_in_reach=(\d+)\s+answered=(\d+)')
OP_STARTED_RE = re.compile(r'operation started;\s+actor=\S+\s+pose=(\w+)')
INTERROGATION_RE = re.compile(r'answer latency=(\d+)\s+beat=(\w+)\s+shown=(\w+)')
SCENARIO_ACTION_RE = re.compile(r'action=(leash|unleash|blow|confiscate_badge)\b')
COURSE_RE = re.compile(r'course (begun|renewed|stage|ended|resolved) kind=(\w+)(?: stage=(\w+))?')
COURSE_FIELD_RE = re.compile(r'\b(strength|length|cause|by)=(\S+)')
LADDER_RE = re.compile(r'face_step from=(\S+) to=(\S+) by=(\S+)')
FALLBACK_RE = re.compile(r'presentation_fallback semantic=(\S+) row=(\S+) form=(\S+) target=(\S+)')
CHOREO_RE = re.compile(r'beat=(\S+) face=(\S+) line=(\S+)')

EXTRA_ACTIONS = {
    'leash': '拴绳',
    'unleash': '解绳',
    'blow': '重击',
    'confiscate_badge': '摘下徽章',
    'profile': '查看档案',
}
BEAT_LABELS = {
    'ack': '回应',
    'invite_refuse': '拒绝邀请',
    'pet_praised': '受夸反应',
    'interrogation': '盘问回答',
    'afraid': '害怕',
    'busy': '正忙',
    'question_confused': '盘问困惑',
    'question_wronged': '盘问委屈',
    'question_scared': '盘问害怕',
    'question_deny': '盘问否认',
    'question_lie': '盘问找借口',
    'ask_good_proud': '问候得意',
    'ask_good_sweat': '问候心虚',
    'ask_good_bluff': '问候硬撑',
    'ask_stammer': '问候结巴',
    'ask_deflect': '问候岔开话题',
}
VARIANT_LABELS = {
    # AnswerBeat.ack
    'stiffen': '僵住',
    'half_wake': '迷糊转醒',
    'look_up': '抬头注视',
    'perk_up': '精神一振',
    'attend': '注意倾听',
    # AnswerBeat.refusal
    'tremble_apology': '发抖道歉',
    'defiant': '不服顶嘴',
    'flinch': '退缩害怕',
    'slow_turn': '困倦慢转',
    'needy': '难受求助',
    'polite_decline': '委婉推辞',
    'cool_decline': '冷淡拒绝',
    'pushback': '鼓腮抗拒',
    'busy': '正忙推辞',
    # AnswerBeat.praised
    'relieved': '松口气',
    'proud': '得意',
    'glad': '开心',
    'shy': '害羞',
    # Conscience.replyOf
    'confused': '困惑',
    'wronged': '委屈',
    'scared': '害怕',
    'sweat': '心虚冒汗',
    'bluff': '硬撑装傻',
    'stammer': '结巴掩饰',
    'deflect': '岔开话题',
    'deny': '嘴硬否认',
    'excuse': '找借口',
}
REASON_LABELS = {
    'leisure': '冷却中',
    'fear': '害怕',
    'occupied': '正忙',
    'throttle': '连点节流',
    'unheard': '未听见',
    'failed': '未生效',
}
EXTRA_FACES = {
    'alice_agitated': '躁动',
    'biting': '啃咬',
    'breeding_period': '发情躁动',
    'leak_flow': '漏尿',
    'leak_startle': '受惊漏尿',
    'state_recover': '恢复平静',
}
TOKEN_GLOSS = {
    'angry': '生气', 'afraid': '害怕', 'ashamed': '羞愧', 'bad': '难受', 'bite': '啃咬',
    'blank': '白眼', 'boat': '帽船', 'braid': '辫子', 'calm': '平静', 'cheek': '鼓腮',
    'closed': '闭眼', 'cold': '寒冷', 'confused': '困惑', 'cry': '哭喊', 'decline': '推辞',
    'defiant': '抗拒', 'down': '低头', 'drool': '流口水', 'droop': '低落', 'dull': '失神',
    'eat': '进食', 'fed': '投喂', 'feed': '喂食', 'flee': '逃跑', 'frown': '哭丧', 'glad': '开心', 'greet': '问候', 'peck': '啄食',
    'happy': '开心', 'hat': '帽子', 'hide': '躲藏', 'hop': '跳跃', 'idle': '待机',
    'look': '张望', 'mouth': '张嘴', 'neutral': '普通', 'open': '睁眼', 'pant': '喘气',
    'peek': '偷看', 'polite': '委婉', 'praise': '夸奖', 'proud': '得意', 'puff': '噗咕',
    'push': '推挤', 'question': '盘问', 'recover': '恢复', 'refuse': '拒绝', 'sad': '难过',
    'scared': '害怕', 'shake': '甩动', 'shuffle': '挪动', 'shy': '害羞', 'sing': '唱歌',
    'sleep': '睡眠', 'sleepy': '困倦', 'small': '小嘴', 'smile': '微笑', 'smug': '得意',
    'startle': '受惊', 'sulk': '闹别扭', 'surprise': '惊讶', 'sway': '摇摆', 'teary': '含泪',
    'think': '思考', 'thinking': '思考', 'tremble': '发抖', 'turn': '转身', 'up': '抬头',
    'waddle': '行走', 'wake': '醒来', 'walk': '行走', 'water': '水中', 'yawn': '打哈欠',
}
SETUP_CARE_CLICKS = frozenset({'trust_owner', 'distrust_owner', 'fear_owner'})
DEFAULT_FOLLOW_OFFSET = (-0.45, 0.56, 1.60)
OWNER_AT_RE = re.compile(r'\byukkuri\s+scenario\s+owner_at\s+(@[a-z](?:\[[^\]]*\])?)')
CARE_CLICK_RE = re.compile(r'\byukkuri\s+scenario\s+care_click\s+(@[a-z](?:\[[^\]]*\])?)\s+(\S+)')
SCENARIO_TARGET_RE = re.compile(
    r'\byukkuri\s+scenario\s+(?:blow|leash|unleash|flick|scold|praise|feed|pat|brush|wash|dry|grip|lift)\s+(@[a-z](?:\[[^\]]*\])?)'
)
SPAWN_TAG_RE = re.compile(r'Tags:\["scn","(scn_[^"]+)"')
TAG_ADD_RE = re.compile(r'\btag\s+@[a-z]\[[^\]]*\]\s+add\s+(scn_[a-z0-9_]+)')
CIRCLED = '①②③④⑤⑥⑦⑧⑨⑩'
ACTION_HOLD_TICKS = 30
BEAT_HOLD_TICKS = 32


def _parse_js_string_map(js_text, var_name):
    """Extract string key/value pairs from `const <var>={...}`, `Object.assign(<var>,{...})` and `<var>.k='v'`."""
    out = {}
    pair_re = re.compile(r"""(?:['"]([^'"]+)['"]|([A-Za-z0-9_]+))\s*:\s*'([^']*)'""")
    for block_re in (
        re.compile(rf'\b{re.escape(var_name)}\s*=\s*\{{([^}}]*)\}}'),
        re.compile(rf'Object\.assign\(\s*{re.escape(var_name)}\s*,\s*\{{([^}}]*)\}}\s*\)'),
    ):
        for match in block_re.finditer(js_text):
            for quoted, bare, val in pair_re.findall(match.group(1)):
                out[quoted or bare] = val
    for key, val in re.findall(rf"\b{re.escape(var_name)}\.([A-Za-z0-9_]+)\s*=\s*'([^']*)'", js_text):
        out[key] = val
    return out


def _humanize_id(raw, extra_lookup=None):
    """Turn an unknown snake_case identifier into a readable non-raw label without underscores."""
    if not raw:
        return ''
    parts = [p for p in re.split(r'[_./:-]+', str(raw).strip()) if p]
    if not parts:
        return ''
    translated = []
    for part in parts:
        low = part.lower()
        if extra_lookup and low in extra_lookup:
            translated.append(extra_lookup[low])
        elif low in TOKEN_GLOSS:
            translated.append(TOKEN_GLOSS[low])
        else:
            translated.append(part.capitalize())
    if all(any('\u4e00' <= ch <= '\u9fff' for ch in t) for t in translated):
        return ''.join(translated)
    return ' '.join(translated)


class Labels:
    """Chinese display names loaded from the repo's own lang, face_library, viewer catalog and preview tables."""

    def __init__(self, actions, models, clips, faces, events, self_names, dialogue):
        self.actions = actions
        self.models = models
        self.clips = clips
        self.faces = faces
        self.events = events
        self.self_names = self_names
        self.dialogue = dialogue

    @classmethod
    def load(cls, root=ROOT):
        root = Path(root)
        assets = root / 'src/main/resources/assets/mcyukkuri'
        lang = json.loads((assets / 'lang/zh_cn.json').read_text(encoding='utf-8'))
        actions = dict(EXTRA_ACTIONS)
        self_names = {}
        dialogue = {}
        for key, value in lang.items():
            if not isinstance(value, str):
                continue
            if key.startswith('operation.mcyukkuri.') and key.count('.') == 2:
                actions[key.split('.', 2)[2]] = value
            elif key.startswith('dialogue.self.mcyukkuri.'):
                self_names[key.split('.', 3)[3]] = value
            elif key.startswith('dialogue.'):
                dialogue[key] = value

        # Load preview/review/app.js tables first as baseline (includes puff_open, sad, scared, afraid, legacy clips).
        clips = {}
        faces = dict(EXTRA_FACES)
        events = {}
        app_js_path = root / 'preview/review/app.js'
        if app_js_path.is_file():
            app_js = app_js_path.read_text(encoding='utf-8')
            clips.update(_parse_js_string_map(app_js, 'labels'))
            expr_js = _parse_js_string_map(app_js, 'expressionNames')
            expr_js.pop('auto', None)
            faces.update(expr_js)
            events.update(_parse_js_string_map(app_js, 'eventNames'))
            if 'afraid' in events and 'afraid' not in faces:
                faces['afraid'] = events['afraid']

        # Overlay canonical runtime viewer_catalog.json (all 194 YukkuriAction clips and model names).
        catalog = json.loads((assets / 'yukkuri_presentation/viewer_catalog.json').read_text(encoding='utf-8'))
        models = dict(catalog.get('models', {}))
        for family in catalog.get('families', ()):
            for clip, name in family.get('clips', ()):
                clips[clip] = name

        # Overlay canonical runtime face_library.json labels (and provenance fallback if needed).
        expr_path = root / 'standards/yukkuri-library/provenance/standard-expressions.json'
        if expr_path.is_file():
            expr_data = json.loads(expr_path.read_text(encoding='utf-8'))
            for row in expr_data.get('entries', ()):
                if 'id' in row and 'label' in row:
                    faces[row['id']] = row['label']
        face_lib_path = assets / 'yukkuri_presentation/face_library.json'
        if face_lib_path.is_file():
            face_lib = json.loads(face_lib_path.read_text(encoding='utf-8'))
            for face_id, pair in face_lib.get('labels', {}).items():
                if isinstance(pair, list) and len(pair) >= 2 and isinstance(pair[1], str):
                    faces[face_id] = pair[1]

        return cls(actions, models, clips, faces, events, self_names, dialogue)

    def action_name(self, key):
        low = key.lower()
        return self.actions.get(low) or _humanize_id(low, self.actions)

    def species_name(self, species):
        return self.models.get(species, self.self_names.get(species, _humanize_id(species, self.models)))

    def clip_name(self, clip):
        if not clip:
            return ''
        if clip in self.clips:
            return self.clips[clip]
        return _humanize_id(clip, self.clips)

    def face_name(self, face):
        if not face:
            return ''
        if face in self.faces:
            return self.faces[face]
        if face.endswith('_b') and face[:-2] in self.faces:
            return f'{self.faces[face[:-2]]} · 泪帧 B'
        return _humanize_id(face, self.faces)

    def variant_name(self, variant):
        if not variant:
            return ''
        low = variant.lower()
        return (VARIANT_LABELS.get(low) or self.faces.get(low) or self.clips.get(low)
                or self.events.get(low) or _humanize_id(low, VARIANT_LABELS))

    def kind_name(self, kind):
        if not kind:
            return ''
        if kind.startswith('pose:'):
            pose = kind.split(':', 1)[1]
            return f'姿势·{self.action_name(pose)}'
        return BEAT_LABELS.get(kind) or self.events.get(kind) or _humanize_id(kind, BEAT_LABELS)

    def reason_name(self, reason):
        if not reason:
            return ''
        low = reason.lower()
        return REASON_LABELS.get(low) or self.events.get(low) or _humanize_id(low, REASON_LABELS)

    def event_name(self, event):
        if not event:
            return ''
        return BEAT_LABELS.get(event) or self.events.get(event) or _humanize_id(event, self.events)

    def resolve_dialogue(self, key, species, voice_tier='adult'):
        """Fallback resolution matching SpeechBubble.layout when parsing older logs without shown=."""
        raw = self.dialogue.get(key, key)
        baby = voice_tier == 'baby'
        small = voice_tier in ('baby', 'juvenile', 'young')
        text = raw.replace('先生', '先森') if baby else raw
        if '{mister}' in raw:
            text = text.replace('{mister}', '先森' if baby else '先生')
        if '{self}' in raw:
            base = species.split('_', 1)[0]
            self_label = self.self_names.get('small', '窝') if small else self.self_names.get(base, self.species_name(species))
            text = text.replace('{self}', self_label)
        return text


def scene_capture_window(scene, hold_ticks):
    """Compute the [first, last] scene-tick capture window covering the scene's smoke interaction chain."""
    smoke = scene.smoke or {}
    commands = smoke.get('commands', ())
    first = hold_ticks
    if 'ticks' in smoke:
        last = hold_ticks + min(int(smoke['ticks']), getattr(scene, 'demo_ticks', None) or int(smoke['ticks']))
    elif commands:
        last = hold_ticks + max(int(t) for t, _ in commands) + 120
    else:
        raise ValueError(f'Scene {scene.id} has no smoke ticks or smoke commands; specify --window FIRST LAST')
    return first, last


def follow_selector(name):
    return f'@e[tag=scn_{name},distance=..48,limit=1]'


def _expect_actor_selectors(scene):
    """Return ordered unique actor selectors named via `uuid=<uuid>` in scene.smoke['expect']."""
    smoke = getattr(scene, 'smoke', None) or {}
    seen = []
    uuid_pat = re.compile(r'uuid=([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})')
    for entry in smoke.get('expect') or ():
        patterns = entry if isinstance(entry, (tuple, list)) else (entry,)
        for pat in patterns:
            if not isinstance(pat, str):
                continue
            for m in uuid_pat.finditer(pat):
                val = m.group(1)
                if val not in seen:
                    seen.append(val)
    return seen


def scene_needs_scout(scene):
    """True for every scene with smoke ticks so the recorder captures real tracks for fixed-tripod framing."""
    smoke = getattr(scene, 'smoke', None) or {}
    return 'ticks' in smoke


def demo_follow_schedule(scene, hold_ticks, lead_in=10):
    """Derive timed close-up follow switches [(scene_tick, selector), ...] for a demo scene.

    Authored cuts take precedence. Otherwise only interactions on the named protagonists move the camera."""
    protagonists = [follow_selector(name) for name in getattr(scene, 'protagonists', ())]
    if track := getattr(scene, 'demo_track', ()):
        return [(0, protagonists[0]), *((hold_ticks + tick, follow_selector(actor)) for tick, actor in track)]
    smoke = scene.smoke or {}
    commands = sorted(((int(t), cmd) for t, cmd in smoke.get('commands', ())), key=lambda pair: pair[0])
    owner_moves = []
    interactions = []
    for cmd_tick, cmd in commands:
        scene_tick = hold_ticks + cmd_tick
        if m := OWNER_AT_RE.search(cmd):
            owner_moves.append((scene_tick, m.group(1)))
            continue
        if m := CARE_CLICK_RE.search(cmd):
            sel, item = m.group(1), m.group(2)
            if item not in SETUP_CARE_CLICKS:
                interactions.append((scene_tick, sel))
            continue
        if m := SCENARIO_TARGET_RE.search(cmd):
            interactions.append((scene_tick, m.group(1)))

    if protagonists:
        interactions = [(tick, sel) for tick, sel in interactions if sel in protagonists]
    schedule = []
    prev_act_tick = -1
    for act_tick, sel in interactions:
        if schedule and schedule[-1][1] == sel:
            prev_act_tick = act_tick
            continue
        if not schedule:
            schedule.append((0, sel))
        else:
            lead_candidates = [
                mt for mt, msel in owner_moves
                if msel == sel and prev_act_tick < mt <= act_tick and act_tick - mt <= 25
            ]
            switch_tick = lead_candidates[-1] if lead_candidates else max(prev_act_tick + 1, act_tick - lead_in)
            schedule.append((max(1, switch_tick), sel))
        prev_act_tick = act_tick

    if schedule:
        return schedule
    if protagonists:
        return [(0, protagonists[0])]

    # Fallback for scenes without per-pet scripted commands: existing follow view, then the scene's own protagonist.
    capture = getattr(scene, 'capture', None) or {}
    if capture.get('follow'):
        return [(0, capture['follow'])]
    for view in capture.get('views', {}).values():
        if isinstance(view, dict) and view.get('follow'):
            return [(0, view['follow'])]
    # Autonomous scenes: prefer actors explicitly named in smoke.expect over a blind scn_lead tag.
    expect_uuids = _expect_actor_selectors(scene)
    if expect_uuids:
        return [(0, expect_uuids[0])]
    body = scene.body() if callable(getattr(scene, 'body', None)) else ()
    if any('scn_lead' in line for line in body):
        return [(0, '@e[tag=scn_lead,distance=..48,limit=1]')]
    # Autonomous scene without a lead: the first yukkuri it summons is the individual it plays out around.
    for line in body:
        if 'summon ' in line and 'YukkuriLife:{' in line:
            if m := SPAWN_TAG_RE.search(line):
                return [(0, f'@e[tag={m.group(1)},distance=..48,limit=1]')]
    # A scene that stages pets the shop template already placed tags them instead of summoning them.
    for line in body:
        if m := TAG_ADD_RE.search(line):
            return [(0, f'@e[tag={m.group(1)},distance=..48,limit=1]')]
    return []


FIRST_PERSON = 'first'


def first_person(args):
    """`--view first`: the player at the screen is the scene's scripted owner; its own eyes are the camera, hands and screen lines included."""
    views = args.view or []
    if FIRST_PERSON in views and (len(views) > 1 or args.camera == 'vantage' or args.follow_offset is not None):
        raise ValueError('--view first stands alone: the scripted owner is the camera')
    return FIRST_PERSON in views


def demo_camera(scene, hold_ticks, forced_vantage=False, stage_plan=None):
    """The capture camera for one demo: the follow schedule plus the mode/selector a batch can audit in topic.json."""
    if forced_vantage:
        return (), dict(mode='vantage', selector=None, line='vantage (--camera vantage)')
    if stage_plan and stage_plan.get('stages'):
        first_actor = film_stages.stage_actor_uuid(stage_plan['stages'][0]) or ''
        return (), dict(mode='tripod', selector=first_actor,
                        line=f'tripod {first_actor} ({len(stage_plan["stages"])} stage(s), shot_sheet)',
                        source='shot_sheet')
    schedule = demo_follow_schedule(scene, hold_ticks)
    if schedule:
        selector = schedule[0][1]
        line = f'follow {selector}'
        camera = dict(mode='follow', selector=selector, line=line)
        # An authored first track can cut away while the second protagonist stays on screen.
        protagonists = [follow_selector(name) for name in getattr(scene, 'protagonists', ())]
        if (len(schedule) == 1 or getattr(scene, 'demo_track', ())) and len(protagonists) > 1 and schedule[0][1] == protagonists[0]:
            camera.update(extra=protagonists[1], line=f'{line} + {protagonists[1]}')
        return schedule, camera
    return (), dict(mode='vantage', selector=None, line='vantage (no subject found)')


def find_capture_log(capture_dir):
    """Prefer the Log4j2 UTF-8 latest.log inside the capture instance; fall back to stdout.log."""
    capture_dir = Path(capture_dir)
    for candidate in (capture_dir / 'instance/logs/latest.log', capture_dir / 'stdout.log'):
        if candidate.is_file():
            return candidate
    raise FileNotFoundError(f'No server log found under {capture_dir} (checked instance/logs/latest.log and stdout.log)')


def build_actor_names(actor_order, labels):
    """Assign readable Chinese labels; append ①②… when multiple individuals share a species."""
    counts = {}
    for _, species in actor_order:
        counts[species] = counts.get(species, 0) + 1
    seen = {}
    names = {}
    for uid, species in actor_order:
        base = labels.species_name(species)
        if counts[species] > 1:
            idx = seen.get(species, 0)
            seen[species] = idx + 1
            suffix = CIRCLED[idx] if idx < len(CIRCLED) else f'#{idx + 1}'
            names[uid] = f'{base}{suffix}'
        else:
            names[uid] = base
    return names


def build_timeline(log_lines, frames, labels, scene_meta=None):
    """Parse server log + dense [trace] records over the captured frames' gameTime window into a subtitle timeline."""
    if not frames:
        raise ValueError('frames.json is empty')
    start_gt = int(frames[0]['gameTime']) - int(frames[0]['tick'])
    first_gt = int(frames[0]['gameTime'])
    end_gt = int(frames[-1]['gameTime'])

    actor_species = {}
    actor_order = []
    trace_states = {}  # uuid -> list of (t, face, animation, restarted)
    poses = {}         # uuid -> [[scene tick, x, y, z, body yaw]] one row per dense trace tick
    cur_trace = {}     # uuid -> {'face': ..., 'animation': ..., 'start': ...}
    speeches = []
    raw_actions = []   # list of dicts before same-tick deduplication
    beats = []
    # Presentation sources (trace records fs/pf/pr and the ev call stacks): what picked each face, which row a performance
    # selected, who the actors are, and the code frames behind every logged event. Absent in recordings made before them.
    face_sources = {}  # uuid -> [{tick, from, id, face, want?}]
    performances = []
    profiles = {}
    behaviors = {}     # uuid -> [{tick, behavior}] on change
    courses = []
    fallbacks = []
    choreo = []
    call_sites = {}    # (uuid, t, cat, msg) -> [frame, ...]
    sourced = False

    def register_actor(uid, species=None):
        if uid not in actor_species:
            actor_species[uid] = species or 'yukkuri'
            actor_order.append((uid, actor_species[uid]))
        elif species and actor_species[uid] == 'yukkuri':
            actor_species[uid] = species
            for i, (u, _) in enumerate(actor_order):
                if u == uid:
                    actor_order[i] = (uid, species)
                    break

    for line in log_lines:
        if '[trace] ' in line:
            try:
                row = json.loads(line.split('[trace] ', 1)[1])
            except ValueError:
                continue
            t = row.get('t')
            if not isinstance(t, int) or t < start_gt or t > end_gt:
                continue
            uid = row.get('u')
            if not uid:
                continue
            kind = row.get('k')
            if kind == 'life' and row.get('species'):
                register_actor(uid, row['species'])
            elif kind == 'pr':
                sourced = True
                register_actor(uid, row['species'])
                profiles[uid] = dict(tick=t, species=row['species'], form=row['form'], stage=row['stage'], traits=row['traits'])
            elif kind == 'fs':
                sourced = True
                item = dict(tick=t, scene_tick=t - start_gt, **{'from': row['from']}, id=row['id'], face=row['face'])
                if 'want' in row:
                    item['want'] = row['want']
                face_sources.setdefault(uid, []).append(item)
            elif kind == 'pf':
                sourced = True
                performances.append(dict(tick=t, scene_tick=t - start_gt, actor=uid, sem=row['sem'], row=row['row'],
                                         shown=row['shown'], facts=row['facts'], at=row['at']))
            elif kind == 'ev' and 'at' in row:
                call_sites[(uid, t, row.get('cat'), row.get('msg'))] = row['at']
            elif kind == 'pl':
                if 'p' in row and not row.get('spec'):
                    p = row['p']
                    register_actor(uid, 'player')
                    actor_species[uid] = 'player'
                    for i, (u, _) in enumerate(actor_order):
                        if u == uid:
                            actor_order[i] = (uid, 'player')
                            break
                    poses.setdefault(uid, []).append([t - start_gt, *(round(c, 2) for c in p), None])
                    profiles.setdefault(uid, dict(tick=t, species='player', form='player', stage='player', traits={}))
            elif kind == 'st':
                st = row.get('st') or {}
                if 'p' in st and 'by' in st:
                    poses.setdefault(uid, []).append([t - start_gt, *(round(c, 2) for c in st['p']), round(st['by'], 1)])
                if st.get('behavior') is not None:
                    track = behaviors.setdefault(uid, [])
                    if not track or track[-1]['behavior'] != st['behavior']:
                        track.append(dict(tick=t, scene_tick=t - start_gt, behavior=st['behavior']))
                if 'face' in st or 'animation' in st:
                    register_actor(uid)
                    state = cur_trace.setdefault(uid, {'face': '', 'animation': '', 'start': None})
                    prev = (state['face'], state['animation'])
                    if st.get('face') is not None:
                        state['face'] = st['face']
                    if st.get('animation') is not None:
                        state['animation'] = st['animation']
                    # A clip restarted from its first frame (not a phase resync of the same clip) is a new start of it.
                    start = st.get('animationStart')
                    restarted = (start is not None and state['start'] is not None and start != state['start']
                                 and start >= t - 1 and (state['face'], state['animation']) == prev)
                    if start is not None:
                        state['start'] = start
                    nxt = (state['face'], state['animation'])
                    if nxt != prev or restarted or uid not in trace_states:
                        trace_states.setdefault(uid, []).append((t, nxt[0], nxt[1], restarted))
            continue

        em = ENTITY_LOG_RE.search(line)
        if em:
            cat, species, _eid, uid, t_str, msg = em.groups()
            t = int(t_str)
            if t < start_gt or t > end_gt:
                continue
            register_actor(uid, species)

            if cat == 'speech':
                if msg.strip().startswith('line cut '):
                    # The body's running line was interrupted (YukkuriEntity#interruptSpeech): its subtitle ends here.
                    for prev in reversed(speeches):
                        if prev['actor'] == uid:
                            if prev['end_tick'] > t:
                                prev['end_tick'] = max(prev['tick'] + 1, t)
                            break
                    continue
                sm = SPEECH_RE.match(msg.strip())
                if sm:
                    event, line_id, key, until_str, tier, shown = sm.groups()
                    until = int(until_str)
                    shown_text = shown.strip() if shown is not None and shown.strip() else labels.resolve_dialogue(key, species, tier)
                    for prev in reversed(speeches):
                        if prev['actor'] == uid:
                            if prev['end_tick'] > t:
                                prev['end_tick'] = max(prev['tick'] + 1, t)
                            break
                    speeches.append(dict(
                        tick=t, scene_tick=t - start_gt, end_tick=max(t + 1, until),
                        actor=uid, species=species, event=event,
                        line=line_id or key, key=key, voice_tier=tier, shown=shown_text,
                        _key=(uid, t, cat, msg),
                    ))
                continue

            if cat in ('emotion', 'course'):
                if m := COURSE_RE.match(msg):
                    verb, kind, stage = m.groups()
                    fields = dict(COURSE_FIELD_RE.findall(msg))
                    courses.append(dict(tick=t, scene_tick=t - start_gt, actor=uid, verb=verb, kind=kind,
                                        stage=stage or ('onset' if verb == 'begun' else None), **fields, _key=(uid, t, cat, msg)))
                elif m := LADDER_RE.match(msg):
                    courses.append(dict(tick=t, scene_tick=t - start_gt, actor=uid, verb='face_step', kind='discipline',
                                        stage=None, **{'from': m[1]}, to=m[2], by=m[3], _key=(uid, t, cat, msg)))
                continue

            if cat == 'presentation':
                if m := FALLBACK_RE.search(msg):
                    fallbacks.append(dict(tick=t, scene_tick=t - start_gt, actor=uid, sem=m[1], row=m[2], form=m[3], target=m[4]))
                continue

            if cat == 'choreo':
                if m := CHOREO_RE.match(msg):
                    choreo.append(dict(tick=t, scene_tick=t - start_gt, actor=uid, beat=m[1], face=m[2], line=m[3],
                                       _key=(uid, t, cat, msg)))
                continue

            if cat == 'interaction':
                if m := ACK_RE.search(msg):
                    action, latency, variant, face, shown, escalated = m.groups()
                    esc = escalated == 'true'
                    raw_actions.append(dict(tick=t, actor=uid, action=action.lower(), escalated=esc, reason=None, source='ack'))
                    if shown == 'true':
                        beats.append(dict(
                            tick=t, scene_tick=t - start_gt, actor=uid, kind='ack',
                            action=action.lower(), variant=variant, face=face, escalated=esc,
                        ))
                elif m := ANSWERED_RE.search(msg):
                    action, reason = m.groups()
                    raw_actions.append(dict(tick=t, actor=uid, action=action.lower(), escalated=False, reason=reason, source='answered'))
                elif m := EVENT_RE.match(msg.strip()):
                    ev, reason, action, variant, face, shown, escalated = m.groups()
                    esc = escalated == 'true'
                    if shown != 'false':
                        beats.append(dict(
                            tick=t, scene_tick=t - start_gt, actor=uid, kind=ev,
                            action=action.lower() if action else None, reason=reason,
                            variant=variant, face=face, escalated=esc,
                        ))
                    if action:
                        raw_actions.append(dict(tick=t, actor=uid, action=action.lower(), escalated=esc, reason=reason, source='event'))
                elif m := CARE_RESULT_RE.search(msg):
                    action, success = m.groups()
                    raw_actions.append(dict(
                        tick=t, actor=uid, action=action.lower(), escalated=False,
                        reason=None if success == 'true' else 'failed', source='care_result',
                    ))
                elif m := REFUSED_RE.search(msg):
                    action, reason = m.groups()
                    raw_actions.append(dict(tick=t, actor=uid, action=action.lower(), escalated=False, reason=reason, source='refused'))
                elif PROFILE_RE.search(msg):
                    raw_actions.append(dict(tick=t, actor=uid, action='profile', escalated=False, reason=None, source='profile'))
                elif m := OP_STARTED_RE.search(msg):
                    beats.append(dict(tick=t, scene_tick=t - start_gt, actor=uid, kind=f'pose:{m[1].lower()}', face=None, escalated=False))
                continue

            if cat == 'interrogation':
                if m := INTERROGATION_RE.search(msg):
                    latency, beat_name, shown = m.groups()
                    if shown == 'true':
                        beats.append(dict(
                            tick=t, scene_tick=t - start_gt, actor=uid, kind='interrogation',
                            variant=beat_name, latency=int(latency), face=None, escalated=False,
                        ))
                continue

            if cat == 'scenario':
                if m := SCENARIO_ACTION_RE.search(msg):
                    raw_actions.append(dict(tick=t, actor=uid, action=m[1], escalated=False, reason=None, source='scenario'))
            continue

        wm = WORLD_LOG_RE.search(line)
        if wm:
            cat, t_str, msg = wm.groups()
            t = int(t_str)
            if t < start_gt or t > end_gt:
                continue
            if cat == 'interaction':
                if m := YARD_CALL_RE.search(msg):
                    raw_actions.append(dict(tick=t, actor=None, action=m[1].lower(), escalated=False, reason=None, source='yard'))

    actor_names = build_actor_names(actor_order, labels)

    # Deduplicate same-tick player actions targeting the same actor and verb.
    merged_actions = {}
    action_order = []
    for item in raw_actions:
        key = (item['tick'], item['actor'], item['action'])
        if key not in merged_actions:
            merged_actions[key] = dict(item)
            action_order.append(key)
        else:
            existing = merged_actions[key]
            existing['escalated'] = existing['escalated'] or item['escalated']
            if not existing['reason'] and item['reason']:
                existing['reason'] = item['reason']
    player_actions = [merged_actions[k] for k in action_order]
    player_actions.sort(key=lambda a: a['tick'])

    for i, act in enumerate(player_actions):
        next_tick = player_actions[i + 1]['tick'] if i + 1 < len(player_actions) else end_gt + 1
        act['scene_tick'] = act['tick'] - start_gt
        act['end_tick'] = max(act['tick'] + 1, min(act['tick'] + ACTION_HOLD_TICKS, next_tick))
        act['target_name'] = actor_names.get(act['actor']) if act['actor'] else None
        verb = labels.action_name(act['action'])
        prefix = '玩家：再次点击 ' if act['escalated'] else '玩家：'
        suffix = f'（{act["target_name"]}）' if act['target_name'] and len(actor_names) > 1 else ''
        act['text'] = f'{prefix}{verb}{suffix}'

    for sp in speeches:
        sp['speaker'] = actor_names.get(sp['actor'], labels.species_name(sp['species']))
        sp['text'] = f'{sp["speaker"]}：「{sp["shown"]}」'

    # Enrich beats with current trace animation and hold intervals.
    for i, beat in enumerate(beats):
        uid = beat['actor']
        face, anim = trace_state_at(trace_states, uid, beat['tick'])
        beat['speaker'] = actor_names.get(uid, uid)
        beat['face'] = beat.get('face') or face or ''
        beat['clip'] = anim or ''
        next_same = next((b['tick'] for b in beats[i + 1:] if b['actor'] == uid), end_gt + 1)
        beat['end_tick'] = max(beat['tick'] + 1, min(beat['tick'] + BEAT_HOLD_TICKS, next_same))
        tag = labels.kind_name(beat['kind'])
        if beat.get('variant'):
            tag = f'{tag}·{labels.variant_name(beat["variant"])}'
        if beat.get('reason'):
            tag = f'{tag}·{labels.reason_name(beat["reason"])}'
        beat['label'] = tag
        beat['face_label'] = labels.face_name(beat['face'])
        beat['clip_label'] = labels.clip_name(beat['clip'])

    # Keep only events overlapping the captured video window [first_gt, end_gt] (excluding hold-phase setup chatter).
    player_actions = [a for a in player_actions if a['end_tick'] > first_gt]
    speeches = [s for s in speeches if s['end_tick'] > first_gt]
    beats = [b for b in beats if b['end_tick'] > first_gt]

    # The code frames of each logged event arrive on its trace record, a line after the plain log line.
    for item in (*speeches, *courses, *choreo):
        at = call_sites.get(item.pop('_key'))
        if at is not None:
            item['at'] = at

    out = dict(
        scene=scene_meta or {},
        start_game_time=start_gt,
        first_game_time=first_gt,
        end_game_time=end_gt,
        actors={uid: dict(name=actor_names[uid], species=actor_species[uid]) for uid, _ in actor_order},
        player_actions=player_actions,
        speeches=speeches,
        beats=beats,
        trace_states={uid: [dict(tick=t, scene_tick=t - start_gt, face=f, clip=a, **({'restart': True} if r else {}))
                            for t, f, a, r in rows]
                      for uid, rows in trace_states.items()},
        behaviors=behaviors, courses=courses, fallbacks=fallbacks, choreo=choreo,
    )
    out['pose'] = poses
    if sourced:
        out.update(face_sources=face_sources, performances=performances, profiles=profiles)
    return out


def trace_state_at(trace_states, uid, tick):
    """Return the latest (face, animation) for actor uid at or before gameTime tick."""
    rows = trace_states.get(uid, ())
    face, anim = '', ''
    for item in rows:
        if isinstance(item, dict):
            t, f, a = item['tick'], item['face'], item['clip']
        else:
            t, f, a = item[:3]
        if t > tick:
            break
        face, anim = f, a
    return face, anim


def camera_actor_at(camera, scene_tick, timeline):
    """Return the actor UUID the camera is following at `scene_tick`, if uniquely known."""
    if not camera or camera.get('mode') == 'first':
        return None
    tripods = camera.get('tripods') or ()
    if tripods:
        chosen = None
        for item in tripods:
            t = int(item['tick'])
            if chosen is None or scene_tick >= t:
                chosen = item.get('actor')
            else:
                break
        return str(chosen) if chosen else None
    sched = camera.get('schedule') or ()
    chosen = None
    for item in sched:
        t = int(item['tick']) if isinstance(item, dict) else int(item[0])
        if chosen is None or scene_tick >= t:
            chosen = item.get('focus_actor') or item.get('selector') if isinstance(item, dict) else item[1]
        else:
            break
    if chosen is None:
        chosen = camera.get('selector')
    if not chosen:
        return None
    actors = timeline.get('actors') or {}
    if chosen in actors:
        return chosen
    for uid in actors:
        if uid in str(chosen):
            return uid
    return None


def subtitle_at(timeline, game_time, labels, camera_actor=None):
    """Compute the active subtitle lines (action, speeches, face/clip beat) at one frame's gameTime."""
    active_action = None
    for act in timeline['player_actions']:
        if act['tick'] <= game_time < act['end_tick']:
            active_action = act
    active_speeches = [sp for sp in timeline['speeches'] if sp['tick'] <= game_time < sp['end_tick']]
    active_speeches.sort(key=lambda sp: sp['tick'], reverse=True)
    if camera_actor:
        active_speeches.sort(key=lambda sp: 0 if sp['actor'] == camera_actor else 1)
    active_speeches = active_speeches[:2]

    active_beats = [b for b in timeline['beats'] if b['tick'] <= game_time < b['end_tick']]
    active_beats.sort(key=lambda b: b['tick'], reverse=True)

    # Pick focus actor for the blue status bar: filmed camera actor > latest speaker > latest beat > action target > first actor.
    focus = None
    if camera_actor and (camera_actor in timeline['actors'] or camera_actor in timeline['trace_states']):
        focus = camera_actor
    elif active_speeches:
        focus = active_speeches[0]['actor']
    elif active_beats:
        focus = active_beats[0]['actor']
    elif active_action and active_action.get('actor'):
        focus = active_action['actor']
    else:
        prior = [a for a in timeline['player_actions'] if a['tick'] <= game_time and a.get('actor')]
        if prior:
            focus = prior[-1]['actor']
        elif timeline['actors']:
            focus = next(iter(timeline['actors']))

    beat_text = ''
    beat_info = None
    if focus:
        actor_info = timeline['actors'].get(focus, {})
        name = actor_info.get('name', focus)
        face, clip = trace_state_at(timeline['trace_states'], focus, game_time)
        focus_beat = next((b for b in active_beats if b['actor'] == focus), None)
        if focus_beat:
            face = face or focus_beat.get('face', '')
            clip = clip or focus_beat.get('clip', '')
        parts = [name]
        if focus_beat:
            parts.append(f'[{focus_beat["label"]}]')
        if face:
            parts.append(f'表情：{labels.face_name(face)}')
        if clip:
            parts.append(f'动作：{labels.clip_name(clip)}')
        if len(parts) > 1:
            beat_text = ' · '.join(parts)
            beat_info = dict(actor=focus, name=name, face=face, clip=clip,
                             beat=focus_beat['label'] if focus_beat else None)

    return dict(
        action=active_action['text'] if active_action else '',
        speeches=[sp['text'] for sp in active_speeches],
        beat=beat_text,
        beat_info=beat_info,
    )


PREDATOR_LOG_RE = re.compile(r'\[predator\]\s+\S+\s+#\d+\s+uuid=\S+\s+t=(\d+)\b')
DEATH_LOG_RE = re.compile(r'\[body\]\s+\S+\s+#\d+\s+uuid=\S+\s+t=(\d+)\s+.*death settled')
STORY_TAIL_TICKS = 80
EARLY_STOP_FLUSH_TICKS = 4
PNG_FRAME_RE = re.compile(r'^tick-(\d+)-at-(\d+)-frame-(\d+)\.png$')
TRACE_T_RE = re.compile(r'"t":\s*(\d+)')
LOG_T_RE = re.compile(r'\bt=(\d+)\b')
_INBOX_LOCK = threading.Lock()
BATCH_MAX_COST = 4200
BATCH_MAX_SCENES = 4
BATCH_SOLO_TICKS = 4000
BATCH_MAX_PREFIX_COST = 1200


def story_seconds(scene, max_seconds):
    """An authored recovery can run beyond the normal one-segment predator cutoff."""
    return max(max_seconds, (getattr(scene, 'demo_ticks', None) or 0) / 20)


def trim_to_story(frames, log_lines, max_seconds, stop=None):
    """A predator's attack is filmed only up to its first kill (or the scene's own first-attack stop beat) plus a short
    tail. The supplied limit normally covers one segment, longer for an authored recovery."""
    if not frames:
        return frames
    start_gt = int(frames[0]['gameTime']) - int(frames[0]['tick'])
    first_gt = int(frames[0]['gameTime'])
    end_bound_gt = int(frames[-1]['gameTime'])
    predator = False
    deaths = []
    stops = []
    stop_re, stop_tail = (re.compile(stop[0]), int(stop[1])) if stop else (None, 0)
    for line in log_lines:
        if not predator and '[predator]' in line and (pm := PREDATOR_LOG_RE.search(line)):
            if start_gt <= int(pm[1]) <= end_bound_gt:
                predator = True
        if 'death settled' in line and (m := DEATH_LOG_RE.search(line)):
            dt = int(m[1])
            if first_gt <= dt <= end_bound_gt:
                deaths.append(dt)
        if stop_re is not None and (m := stop_re.search(line)):
            st = int(m[1])
            if first_gt <= st <= end_bound_gt:
                stops.append(st)
    if not predator and not stops:
        return frames
    limit_tick = frames[0]['tick'] + max(20, int(round(max_seconds * 20)))
    end_gt = None
    if stops:
        end_gt = min(stops) + stop_tail
    if deaths:
        kill_end = min(deaths) + STORY_TAIL_TICKS
        end_gt = kill_end if end_gt is None else min(end_gt, kill_end)
    kept = [row for row in frames if row['tick'] <= limit_tick and (end_gt is None or int(row['gameTime']) <= end_gt)]
    return kept or frames[:1]


def load_second_view(view_dir, frames):
    """The second protagonist's frames (<view>/b/, written when the capture filmed two at once) by requested tick, or {} when
    they are missing or too few to play."""
    path = Path(view_dir) / 'b' / 'frames.json'
    if not path.is_file():
        return {}
    second = {row['requested']: Path(view_dir) / 'b' / row['file']
              for row in json.loads(path.read_text(encoding='utf-8')) if (Path(view_dir) / 'b' / row['file']).is_file()}
    wanted = [row for row in frames if row['requested'] in second]
    return second if len(wanted) * 2 >= len(frames) else {}


def side_by_side(first, second_path):
    """The first protagonist's frame on the left, the second one's on the right."""
    with Image.open(second_path) as other:
        other = other.convert('RGB')
        canvas = Image.new('RGB', (first.width + other.width, max(first.height, other.height)))
        canvas.paste(first.convert('RGB'), (0, 0))
        canvas.paste(other, (first.width, 0))
    return canvas


def frame_coverage(frames, step=1):
    """Tick spacing of the captured frames: a gap above ``step`` is a tick the client failed to screenshot (a visible jump)."""
    ticks = [row['tick'] for row in frames]
    gaps = [b - a for a, b in zip(ticks, ticks[1:])]
    span = (ticks[-1] - ticks[0]) if len(ticks) > 1 else 0
    return dict(frames=len(ticks), span_ticks=span, max_gap=max(gaps, default=0),
                gaps_over_step=sum(1 for g in gaps if g > step),
                fps=round(len(ticks) * 20 / max(span, 1), 1))


def split_segments(frames, player_actions, max_seconds=40.0):
    """Partition frames into consecutive segments each <= max_seconds, preferring cuts before player actions."""
    max_ticks = max(20, int(round(max_seconds * 20)))
    if not frames or frames[-1]['tick'] - frames[0]['tick'] <= max_ticks:
        return [frames]
    action_ticks = [a['scene_tick'] for a in player_actions]
    segments = []
    start_idx = 0
    while start_idx < len(frames):
        t0 = frames[start_idx]['tick']
        limit_tick = t0 + max_ticks
        end_idx = start_idx
        while end_idx + 1 < len(frames) and frames[end_idx + 1]['tick'] <= limit_tick:
            end_idx += 1
        if end_idx == len(frames) - 1:
            segments.append(frames[start_idx:])
            break
        # Prefer cutting just before a player action in the second half of this window.
        half_tick = t0 + max_ticks * 0.5
        cut_candidates = [t for t in action_ticks if half_tick <= t <= frames[end_idx]['tick']]
        cut_idx = end_idx + 1
        if cut_candidates:
            target_tick = cut_candidates[-1]
            idx = next((j for j in range(start_idx + 1, end_idx + 1) if frames[j]['tick'] >= target_tick), None)
            if idx is not None and idx > start_idx:
                cut_idx = idx
        if cut_idx <= start_idx:
            cut_idx = start_idx + 1
        segments.append(frames[start_idx:cut_idx])
        start_idx = cut_idx
    return segments


def wrap_text(draw, text, fnt, max_width):
    """Wrap CJK/ASCII text to fit within max_width pixels."""
    if not text:
        return []
    lines = []
    current = ''
    for ch in text:
        candidate = current + ch
        box = draw.textbbox((0, 0), candidate, font=fnt)
        if current and (box[2] - box[0]) > max_width:
            lines.append(current)
            current = ch
        else:
            current = candidate
    if current:
        lines.append(current)
    return lines


def _composite_region(rgb, box, overlay):
    x0, y0, x1, y1 = box
    if x1 <= x0 or y1 <= y0:
        return
    patch = rgb.crop(box).convert('RGBA')
    merged = Image.alpha_composite(patch, overlay).convert('RGB')
    rgb.paste(merged, (x0, y0))


def _render_subtitle_band(w, h, sub, fonts):
    """Render the bottom subtitle band into a tightly bounded RGBA patch (cacheable across identical subtitle ticks)."""
    _, action_font, speech_font, beat_font = fonts
    probe = ImageDraw.Draw(Image.new('RGBA', (1, 1)))
    margin_x = max(20, w // 32)
    max_text_w = w - 2 * margin_x - 32
    rows = []
    if sub['action']:
        for ln in wrap_text(probe, sub['action'], action_font, max_text_w):
            rows.append((ln, action_font, (255, 214, 102, 255)))
    for sp in sub['speeches']:
        for ln in wrap_text(probe, sp, speech_font, max_text_w):
            rows.append((ln, speech_font, (255, 255, 255, 255)))
    if sub['beat']:
        for ln in wrap_text(probe, sub['beat'], beat_font, max_text_w):
            rows.append((ln, beat_font, (158, 214, 255, 255)))
    if not rows:
        return None
    gap = max(4, h // 120)
    pad_y = max(10, h // 64)
    metrics = []
    total_h = 2 * pad_y - gap
    for text, fnt, color in rows:
        bb = probe.textbbox((0, 0), text, font=fnt)
        lh = max(bb[3] - bb[1], fnt.size)
        lw = bb[2] - bb[0]
        metrics.append((text, fnt, color, lw, lh, bb[1]))
        total_h += lh + gap
    box_y1 = h - max(14, h // 48)
    box_y0 = max(60, box_y1 - total_h)
    rx0, ry0 = max(0, margin_x - 2), max(0, box_y0 - 2)
    rx1, ry1 = min(w, w - margin_x + 2), min(h, box_y1 + 2)
    overlay = Image.new('RGBA', (rx1 - rx0, ry1 - ry0), (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)
    draw.rounded_rectangle((margin_x - rx0, box_y0 - ry0, w - margin_x - rx0, box_y1 - ry0),
                           radius=10, fill=(12, 14, 20, 205))
    y = box_y0 + pad_y - ry0
    for text, fnt, color, lw, lh, top_off in metrics:
        tx = (w - lw) // 2 - rx0
        draw.text((tx, y - top_off), text, font=fnt, fill=color, stroke_width=2, stroke_fill=(8, 10, 14, 230))
        y += lh + gap
    return (rx0, ry0, rx1, ry1), overlay


def burn_subtitles(image, header_text, sub, fonts, _cache=None):
    """Overlay top-left timestamp header and bottom cinema-style subtitle band onto a PIL image."""
    rgb = image.copy() if image.mode == 'RGB' else image.convert('RGB')
    w, h = rgb.size
    header_font = fonts[0]

    # Top-left scene & time pill: composite only its small bounding box instead of the whole frame.
    if header_text:
        probe = ImageDraw.Draw(Image.new('RGBA', (1, 1)))
        hb = probe.textbbox((0, 0), header_text, font=header_font)
        tw, th = hb[2] - hb[0], hb[3] - hb[1]
        pad_x, pad_y = 12, 6
        x0, y0 = 14, 12
        x1, y1 = min(w, x0 + tw + 2 * pad_x + 2), min(h, y0 + th + 2 * pad_y + 2)
        if x1 > x0 and y1 > y0:
            pill = Image.new('RGBA', (x1 - x0, y1 - y0), (0, 0, 0, 0))
            pdraw = ImageDraw.Draw(pill)
            pdraw.rounded_rectangle((0, 0, tw + 2 * pad_x, th + 2 * pad_y), radius=8, fill=(14, 16, 22, 185))
            pdraw.text((pad_x, pad_y - hb[1]), header_text, font=header_font, fill=(235, 240, 248, 255))
            _composite_region(rgb, (x0, y0, x1, y1), pill)

    # Bottom subtitle band: reuse the rendered RGBA patch whenever the subtitle text did not change.
    key = (w, h, sub['action'], tuple(sub['speeches']), sub['beat'])
    if _cache is not None and key in _cache:
        band = _cache[key]
    else:
        band = _render_subtitle_band(w, h, sub, fonts)
        if _cache is not None:
            if len(_cache) >= 64:
                _cache.clear()
            _cache[key] = band
    if band is not None:
        _composite_region(rgb, band[0], band[1])
    return rgb


def demo_page(timeline, labels):
    """The demo's page: one line of what to watch, the videos, the timeline appendix collapsed and the AI digest link."""
    scene = timeline['scene']
    t_origin = timeline['videos'][0]['first_tick']
    parts = [f'<p>{E(scene["watch"])}</p>']
    for entry in timeline['videos']:
        name = E(entry['file'], quote=True)
        parts.append(
            f'<figure><video autoplay loop muted controls preload="metadata" poster="thumb.jpg" src="{name}"></video>'
            f'<figcaption>{E(entry["caption"])}</figcaption></figure>'
        )
    events_rows = []
    for a in timeline['player_actions']:
        events_rows.append((a['tick'], a['scene_tick'], '操作', a['text']))
    for s in timeline['speeches']:
        events_rows.append((s['tick'], s['scene_tick'], '台词', f'{s["text"]}（{labels.event_name(s["event"])}）'))
    for b in timeline['beats']:
        face_part = f'表情={labels.face_name(b["face"])}' if b.get('face') else ''
        clip_part = f'动作={labels.clip_name(b["clip"])}' if b.get('clip') else ''
        detail = ' '.join(p for p in (b['speaker'], b['label'], face_part, clip_part) if p)
        events_rows.append((b['tick'], b['scene_tick'], '节拍', detail))
    events_rows.sort(key=lambda r: (r[0], {'操作': 0, '节拍': 1, '台词': 2}[r[2]]))
    li_html = ''.join(
        f'<li><code>t={gt}</code> (scene +{st}, {max(0.0, (st - t_origin)/20.0):.1f}s) '
        f'<b>[{E(kind)}]</b> {E(text)}</li>'
        for gt, st, kind, text in events_rows
    )
    parts.append(
        f'<details><summary>动作、台词与节拍时间线（共 {len(events_rows)} 条）</summary>'
        f'<p><a href="subtitles.json">下载 subtitles.json</a></p><ul>{li_html}</ul></details>'
    )
    parts.append('<p><small>AI 定位：<a href="digest.md">digest.md</a> · <a href="digest.json">digest.json</a>'
                 '（<code>scripts/demo_digest.py</code>）</small></p>')
    return preview.page(f'{scene["label"]}（交互录像）', '\n'.join(parts))


def render_demo_page(scene, view_dir, log_path, topic, labels, decision=None,
                     max_seconds=40.0, fps=20, add_inbox=True, step=1, camera=None, source_root=None,
                     stage_plan=None, field_base_y=None):
    """Build burned-in MP4(s), subtitles.json, video-first HTML page and optional inbox entry."""
    if add_inbox and stage_plan is None:
        raise ValueError('Refusing to register a demo card without a shot sheet (--stages <sheet.json>)')
    if stage_plan is not None:
        film_stages.validate_shot_sheet(stage_plan, expected_scene=scene.id)
    view_dir = Path(view_dir).resolve()
    frames = json.loads((view_dir / 'frames.json').read_text(encoding='utf-8'))
    if not frames:
        raise ValueError(f'No frames in {view_dir / "frames.json"}')
    scene_meta = dict(id=scene.id, number=getattr(scene, 'number', ''), title=scene.title,
                      label=scene.label, field=scene.field, watch=scene.watch)
    log_lines = Path(log_path).read_text(encoding='utf-8', errors='replace').splitlines()
    frames = trim_to_story(frames, log_lines, story_seconds(scene, max_seconds), stop=getattr(scene, 'demo_stop', None))
    timeline = build_timeline(log_lines, frames, labels, scene_meta=scene_meta)
    second_view = load_second_view(view_dir, frames)
    last_second = second_view[min(second_view)] if second_view else None   # every video frame has the same width

    segments = split_segments(frames, timeline['player_actions'], max_seconds=max_seconds)
    t_origin = frames[0]['tick']
    coverage = frame_coverage(frames, step)
    print('Frame coverage:', json.dumps(coverage), flush=True)

    # Determine video frame size from first frame for scaled CJK fonts.
    first_path = view_dir / frames[0]['file']
    if not first_path.is_file():
        raise ValueError(f'Missing captured frame: {first_path}')
    with Image.open(first_path) as probe:
        height = probe.height
    fonts = (
        preview.font(max(14, round(height * 0.025))),
        preview.font(max(18, round(height * 0.032))),
        preview.font(max(20, round(height * 0.036))),
        preview.font(max(15, round(height * 0.026))),
    )

    page_title = f'{scene.label}（交互录像）'
    sheet_question = stage_plan.get('question') if stage_plan is not None else None
    final_decision = decision or sheet_question or f'看 {scene.label} 的自动交互录像（玩家操作、台词与表情动作字幕），确认表现是否满意'
    shot_check = None
    if stage_plan is not None:
        player_uuids = {u for u, p in (timeline.get('profiles') or {}).items() if p.get('species') == 'player'}
        shot_check = film_stages.check_filmed_shot(
            stage_plan,
            log_lines=log_lines,
            frames=frames,
            poses=timeline.get('pose') or {},
            profiles=timeline.get('profiles') or {},
            actors=timeline.get('actors') or {},
            player_uuids=player_uuids,
            start_gt=int(timeline['start_game_time']),
            camera=camera,
            scene_anchor=getattr(scene, 'anchor', None),
            field_base_y=field_base_y,
        )
    publish_inbox = bool(add_inbox and shot_check is not None and shot_check['ok'])
    if add_inbox and not publish_inbox:
        detail = '; '.join(shot_check['errors']) if shot_check else 'missing shot sheet'
        print(f'SHOT_CHECK_FAILED {topic}: {detail}', file=sys.stderr, flush=True)
    video_entries = []
    frame_subtitles = []
    thumb_saved = False

    with preview.staging(topic) as stage:
        sub_cache = {}
        ffmpeg_exe = str(preview.ffmpeg_path())
        for seg_idx, seg_frames in enumerate(segments, 1):
            video_name = 'demo.mp4' if len(segments) == 1 else f'demo-{seg_idx:02d}.mp4'
            durations = []
            seg_t0 = seg_frames[0]['tick']
            proc = None
            first_burned = None
            cum_dur = 0.0
            frames_written = 0
            try:
                for i, row in enumerate(seg_frames):
                    src_img = view_dir / row['file']
                    if not src_img.is_file():
                        raise ValueError(f'Missing captured frame: {src_img}')
                    elapsed = max(0.0, (row['tick'] - t_origin) / 20.0)
                    mm, ss = divmod(elapsed, 60)
                    # The scene's name and premise stay on the page, never in the picture (an auditor reads the frames cold).
                    header = f'{int(mm):02d}:{ss:04.1f} (t={row["tick"]})'
                    cam_actor = camera_actor_at(camera, int(row['tick']), timeline)
                    sub = subtitle_at(timeline, int(row['gameTime']), labels, camera_actor=cam_actor)
                    frame_subtitles.append(dict(
                        video=video_name, frame=row['file'], tick=row['tick'],
                        gameTime=row['gameTime'], seconds=round(elapsed, 3),
                        action=sub['action'], speeches=sub['speeches'], beat=sub['beat'],
                    ))
                    with Image.open(src_img) as img:
                        if second_view:
                            last_second = second_view.get(row['requested'], last_second)
                            if last_second is not None:
                                img = side_by_side(img, last_second)
                        burned = burn_subtitles(img, header, sub, fonts, _cache=sub_cache)
                    if first_burned is None:
                        first_burned = burned.copy()
                    if not thumb_saved and (sub['speeches'] or sub['action'] or i == len(seg_frames) // 2):
                        thumb = burned.copy()
                        thumb.thumbnail((640, 360))
                        thumb.save(stage / 'thumb.jpg', quality=88)
                        thumb_saved = True
                    if proc is None:
                        fw, fh = burned.size
                        proc = subprocess.Popen(
                            [ffmpeg_exe, '-hide_banner', '-loglevel', 'error', '-y',
                             '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{fw}x{fh}', '-r', str(fps), '-i', '-',
                             '-vf', 'pad=ceil(iw/2)*2:ceil(ih/2)*2',
                             '-c:v', 'libx264', '-preset', 'fast', '-crf', '23',
                             '-pix_fmt', 'yuv420p', '-movflags', '+faststart', str(stage / video_name)],
                            stdin=subprocess.PIPE, stderr=subprocess.PIPE,
                        )
                    dur = max(seg_frames[i + 1]['tick'] - row['tick'], 1) / 20.0 if i + 1 < len(seg_frames) else 1 / 20.0
                    durations.append(dur)
                    cum_dur += dur
                    target_out = max(frames_written + 1, round(cum_dur * fps))
                    raw_rgb = burned.tobytes()
                    for _ in range(target_out - frames_written):
                        proc.stdin.write(raw_rgb)
                    frames_written = target_out
                if not thumb_saved and first_burned is not None:
                    thumb = first_burned
                    thumb.thumbnail((640, 360))
                    thumb.save(stage / 'thumb.jpg', quality=88)
                    thumb_saved = True
                if proc is not None:
                    proc.stdin.close()
                    err = proc.stderr.read().decode('utf-8', errors='replace')
                    proc.stderr.close()
                    rc = proc.wait()
                    if rc != 0:
                        raise RuntimeError(f'ffmpeg failed for {video_name} (exit {rc}): {err.strip()}')
            except BaseException:
                if proc is not None:
                    for pipe in (proc.stdin, proc.stderr):
                        try:
                            if pipe is not None:
                                pipe.close()
                        except OSError:
                            pass
                    if proc.poll() is None:
                        proc.kill()
                        proc.wait()
                raise
            seg_dur = round(sum(durations), 2)
            seg_actions = [a['text'] for a in timeline['player_actions']
                           if seg_frames[0]['gameTime'] <= a['tick'] <= seg_frames[-1]['gameTime']]
            caption = (f'第 {seg_idx}/{len(segments)} 段 · {seg_dur:.1f}s（tick {seg_t0}–{seg_frames[-1]["tick"]}）'
                       if len(segments) > 1 else f'1 倍速 · {seg_dur:.1f}s（tick {seg_t0}–{seg_frames[-1]["tick"]}）')
            video_entries.append(dict(
                file=video_name, duration_seconds=seg_dur, frames=len(seg_frames),
                first_tick=seg_t0, last_tick=seg_frames[-1]['tick'],
                first_game_time=seg_frames[0]['gameTime'], last_game_time=seg_frames[-1]['gameTime'],
                actions=seg_actions, caption=caption,
            ))

        timeline_out = dict(
            **timeline,
            capture_dir=str(view_dir),
            log_file=str(Path(log_path).resolve()),
            videos=video_entries,
            frame_coverage=coverage,
            frame_subtitles=frame_subtitles,
        )
        preview.write_json(stage / 'subtitles.json', timeline_out)
        (stage / 'index.html').write_text(demo_page(timeline_out, labels), encoding='utf-8')
        # The machine digest the fixing AI reads (positions, locators, flags); the user only watches the videos. A checkout without
        # the presentation library (the Colab job tree) leaves it to colab_capture, which builds it after download.
        digest_root = Path(source_root) if source_root is not None else ROOT
        if demo_digest.available(digest_root):
            recorded = time.strftime('%Y-%m-%dT%H:%M:%S+00:00', time.gmtime())
            demo_digest.write(stage, demo_digest.Digest(timeline_out, demo_digest.Repo(digest_root), topic, recorded=recorded).build())
        inputs = dict(scene=scene.id, view_dir=str(view_dir), log_file=str(log_path))
        if camera is not None:
            inputs['camera'] = camera
        if stage_plan is not None:
            preview.write_json(stage / 'stage_plan.json', stage_plan)
            inputs['stage_plan'] = 'stage_plan.json'
        if shot_check is not None:
            preview.write_json(stage / 'shot_check.json', shot_check)
            inputs['shot_check'] = 'shot_check.json'
        preview.write_json(stage / 'topic.json', dict(title=page_title, command='demo_record', inputs=inputs))

    if publish_inbox:
        with _INBOX_LOCK:
            preview.inbox(argparse.Namespace(
                action='add', id=topic, title=page_title,
                url=f'../{topic}/index.html', decision=final_decision,
                entry=None, look_only=False, kind='motion', scene=None, questions_json=None,
            ))

    out_dir = preview.OUT / topic
    return dict(
        scene=scene.id, topic=topic, title=page_title,
        preview_dir=str(out_dir),
        url=f'{preview.REVIEW_BASE}/.local/previews/{topic}/index.html',
        videos=[str(out_dir / v['file']) for v in video_entries],
        subtitles=str(out_dir / 'subtitles.json'),
        inbox_id=topic if publish_inbox else None,
        inbox_kind='motion' if publish_inbox else None,
        shot_check=shot_check,
        counts=dict(actions=len(timeline['player_actions']), speeches=len(timeline['speeches']),
                    beats=len(timeline['beats']), videos=len(video_entries)),
    )


def resolve_demo_source(args, root=ROOT, common=None):
    """Select the checkout to record from: explicit --worktree, checkout when HEAD matches installed runtime,
    or a detached worktree at .worktrees/demo-<sha9> created/reused at the runtime commit."""
    if args.worktree is not None:
        return args.worktree.resolve(strict=True), 'explicit --worktree'
    root = Path(root).resolve()
    if args.reuse or args.list_cameras:
        return root, 'checkout'
    common = Path(common).resolve() if common is not None else server.COMMON
    cfg_path = common / '.local/experimental-map/museum-runtime.json'
    if not cfg_path.is_file():
        raise FileNotFoundError(f'Installed CI runtime required: {cfg_path}')
    runtime_commit = json.loads(cfg_path.read_text(encoding='utf-8-sig'))['commit'].strip()
    current_head = subprocess.check_output(
        ['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True, encoding='utf-8',
    ).strip()
    if current_head == runtime_commit:
        return root, f'checkout (HEAD matches runtime {runtime_commit[:9]})'
    wt = common / '.worktrees' / f'demo-{runtime_commit[:9]}'
    if wt.exists():
        probe = subprocess.run(
            ['git', '-C', str(wt), 'rev-parse', 'HEAD'],
            capture_output=True, text=True, encoding='utf-8',
        )
        if probe.returncode != 0 or probe.stdout.strip() != runtime_commit:
            got = probe.stdout.strip()[:9] if probe.returncode == 0 else 'not a git worktree'
            raise RuntimeError(
                f'Existing demo worktree {wt} is at {got}, expected runtime commit {runtime_commit[:9]}; '
                f'remove it (git worktree remove --force {wt}) and retry'
            )
        return wt, f'reused detached worktree at runtime {runtime_commit[:9]} (leave cleanup to lead)'
    wt.parent.mkdir(parents=True, exist_ok=True)
    done = subprocess.run(
        ['git', '-C', str(common), 'worktree', 'add', '--detach', str(wt), runtime_commit],
        capture_output=True, text=True, encoding='utf-8',
    )
    if done.returncode != 0:
        detail = (done.stderr or done.stdout).strip()
        raise RuntimeError(f'Failed to create detached worktree {wt} at runtime {runtime_commit[:9]}: {detail}')
    return wt, f'created detached worktree at runtime {runtime_commit[:9]} (leave cleanup to lead)'


class StoryStopWatcher:
    """Live mirror of `trim_to_story`: stops early ONLY on an authored `scene.demo_stop` signal or the
    existing predator kill/cap rule. Never stops on smoke expect/milestones/commands; every other scene
    records its full demo window. Scans each log line once in O(1) memory and derives stop ticks solely
    from in-log event timestamps so results are identical regardless of log chunking or poll timing."""

    def __init__(self, scene, first_tick, last_tick, max_seconds=40.0):
        self.scene_id = scene.id
        self.first_tick = int(first_tick)
        self.last_tick = int(last_tick)
        self.max_seconds = story_seconds(scene, max_seconds)
        stop = getattr(scene, 'demo_stop', None)
        self.demo_stop_re = re.compile(stop[0]) if stop else None
        self.demo_stop_tail = int(stop[1]) if stop else 0
        self.start_gt = None
        self.latest_gt = None
        self._predator_gts = []
        self._kill_gts = []
        self._stop_gts = []

    def set_start_gt(self, start_gt):
        if self.start_gt is None and start_gt is not None:
            self.start_gt = int(start_gt)

    def feed_lines(self, lines):
        for line in lines:
            if '[trace] ' in line:
                if tm := TRACE_T_RE.search(line):
                    t = int(tm[1])
                    if self.latest_gt is None or t > self.latest_gt:
                        self.latest_gt = t
                continue
            if lm := LOG_T_RE.search(line):
                t = int(lm[1])
                if self.latest_gt is None or t > self.latest_gt:
                    self.latest_gt = t
            if '[predator]' in line and (pm := PREDATOR_LOG_RE.search(line)):
                self._predator_gts.append(int(pm[1]))
            if 'death settled' in line and (dm := DEATH_LOG_RE.search(line)):
                self._kill_gts.append(int(dm[1]))
            if self.demo_stop_re is not None and (sm := self.demo_stop_re.search(line)):
                self._stop_gts.append(int(sm[1]))

    def target_stop_tick(self):
        """Return (target_scene_tick, reason) matching `trim_to_story`, or (None, None)."""
        if self.start_gt is None or self.latest_gt is None:
            return None, None
        first_gt = self.start_gt + self.first_tick
        last_gt = self.start_gt + self.last_tick
        if self.latest_gt < first_gt:
            return None, None
        limit_gt = min(last_gt, first_gt + max(20, int(round(self.max_seconds * 20))))

        has_predator = any(self.start_gt <= t <= last_gt for t in self._predator_gts)
        hits_stop = [t for t in self._stop_gts if first_gt <= t <= limit_gt]
        hits_kill = [t for t in self._kill_gts if first_gt <= t <= limit_gt]
        if not has_predator and not hits_stop:
            return None, None

        end_gt = None
        reason = None
        if hits_stop:
            end_gt = min(hits_stop) + self.demo_stop_tail
            reason = 'demo_stop'
        if hits_kill:
            kill_end = min(hits_kill) + STORY_TAIL_TICKS
            if end_gt is None or kill_end < end_gt:
                end_gt = kill_end
                reason = 'predator_kill'
        if end_gt is not None:
            return min(limit_gt, end_gt) - self.start_gt, reason
        if self.latest_gt >= limit_gt:
            return limit_gt - self.start_gt, 'predator_cap'
        return None, None


def _scan_png_frames(directory):
    """Return sorted [(pose_frame, tick, requested, filename)] for screenshot PNGs in ``directory``."""
    if not Path(directory).is_dir():
        return []
    found = []
    for entry in os.scandir(directory):
        if entry.is_file() and (m := PNG_FRAME_RE.match(entry.name)):
            req, tick, pf = int(m[1]), int(m[2]), int(m[3])
            found.append((pf, tick, req, entry.name))
    found.sort()
    return found


def resolve_start_gt(view_dir, png_rows=None, log_path=None):
    """Determine the exact gameTime of scene tick 0 from pose.jsonl + saved PNGs (fallback: first trace in log)."""
    view_dir = Path(view_dir)
    if png_rows is None:
        png_rows = _scan_png_frames(view_dir)
    pose_path = view_dir / 'pose.jsonl'
    if png_rows and pose_path.is_file():
        wanted = {pf: tick for pf, tick, _, _ in png_rows}
        votes = Counter()
        with pose_path.open(encoding='utf-8', errors='replace') as fh:
            for line in fh:
                if not line.strip():
                    continue
                try:
                    row = json.loads(line)
                except ValueError:
                    continue
                if row.get('k') != 'pose':
                    continue
                pf = row.get('f')
                gt = row.get('t')
                if isinstance(pf, int) and isinstance(gt, int) and pf in wanted:
                    votes[gt - wanted[pf]] += 1
                    if len(votes) == 1 and votes[gt - wanted[pf]] >= 10:
                        return gt - wanted[pf]
        if votes:
            return votes.most_common(1)[0][0]
    if log_path is not None and Path(log_path).is_file():
        with Path(log_path).open(encoding='utf-8', errors='replace') as fh:
            for line in fh:
                if '[trace] ' in line and (tm := TRACE_T_RE.search(line)):
                    return int(tm[1])
    return None


def _drop_corrupt_tail_pngs(directory, rows):
    """Verify trailing PNGs open cleanly after an early stop; drop any partial async tail write."""
    kept = list(rows)
    verified = 0
    while kept and verified < 3:
        path = Path(directory) / kept[-1][3]
        try:
            with Image.open(path) as img:
                img.load()
            verified += 1
        except Exception:
            kept.pop()
            verified = 0
    return kept


def synthesize_frames_json(view_dir, log_path=None, max_tick=None):
    """Build frames.json (and b/frames.json for dual cameras) from saved PNGs after an early client stop.

    Visibility/focus flags are written as None because MuseumCapture only writes them when a scene finishes
    normally; callers report them as unverified rather than claiming hidden/unfocused.
    """
    view_dir = Path(view_dir)
    rows = _scan_png_frames(view_dir)
    if max_tick is not None:
        rows = [r for r in rows if r[1] <= max_tick]
    rows = _drop_corrupt_tail_pngs(view_dir, rows)
    if len(rows) < 2:
        raise RuntimeError(f'Early-stopped capture in {view_dir} has fewer than 2 complete PNG frames ({len(rows)})')
    start_gt = resolve_start_gt(view_dir, rows, log_path=log_path)
    if start_gt is None:
        raise RuntimeError(f'Could not determine start gameTime for early-stopped capture in {view_dir}')
    first_tick = rows[0][1]
    frames = [
        dict(
            requested=req, tick=tick, gameTime=start_gt + tick, poseFrame=pf,
            seconds=round((tick - first_tick) / 20.0, 3), file=fname,
            visible=None, focused=None, cameraReady=True,
        )
        for pf, tick, req, fname in rows
    ]
    preview.write_json(view_dir / 'frames.json', frames)

    second_dir = view_dir / 'b'
    if second_dir.is_dir() and not (second_dir / 'frames.json').is_file():
        b_rows = _scan_png_frames(second_dir)
        if max_tick is not None:
            b_rows = [r for r in b_rows if r[1] <= max_tick]
        b_rows = _drop_corrupt_tail_pngs(second_dir, b_rows)
        if b_rows:
            b_frames = [
                dict(
                    requested=req, tick=tick, gameTime=start_gt + tick, poseFrame=pf,
                    seconds=round((tick - first_tick) / 20.0, 3), file=fname,
                    visible=None, focused=None, cameraReady=True,
                )
                for pf, tick, req, fname in b_rows
            ]
            preview.write_json(second_dir / 'frames.json', b_frames)
    return frames


def scene_demo_metadata(scene, hold_ticks):
    """Single source of truth for a scene's demo window length, dual-camera mode, and authored demo_stop."""
    smoke = getattr(scene, 'smoke', None) or {}
    has_smoke = bool(smoke and ('ticks' in smoke or smoke.get('commands')))
    ticks = None
    if has_smoke:
        first, last = scene_capture_window(scene, hold_ticks)
        ticks = last - first
    _, camera = demo_camera(scene, hold_ticks)
    return dict(
        has_smoke=has_smoke,
        ticks=ticks,
        dual=bool(camera.get('extra')),
        has_demo_stop=bool(getattr(scene, 'demo_stop', None)),
    )


def pack_demo_batches(items, *, max_batch_cost=BATCH_MAX_COST, max_batch_scenes=BATCH_MAX_SCENES,
                      solo_ticks=BATCH_SOLO_TICKS, max_prefix_cost=BATCH_MAX_PREFIX_COST, sort_lpt=False):
    """Single packing helper shared by `demo_record.group_client_batches` and `colab_capture.plan_demo_chunks`.

    Each item is ``(obj, ticks, dual, wants_early_stop)``. Giant scenes (>= ``solo_ticks`` or cost >=
    ``max_batch_cost``) run solo so critical-path scenes start first; authored `demo_stop` scenes sit at the
    tail of a batch (at most one per batch) so live early stop never aborts later scenes; other scenes pack up
    to ``max_batch_scenes`` / ``max_batch_cost`` weighted ticks (dual-camera scenes weight 2.5x) to amortize
    client+museum boot.
    """
    if not items:
        return []
    if len(items) == 1:
        return [[items[0][0]]]

    if not sort_lpt:
        batches = []
        cur = []
        cur_cost = 0.0
        for obj, ticks, dual, wants_early_stop in items:
            span = max(1, int(ticks))
            cost = span * (2.5 if dual else 1.0)
            is_giant = span >= solo_ticks or cost >= max_batch_cost
            if is_giant:
                if cur:
                    batches.append(cur)
                    cur, cur_cost = [], 0.0
                batches.append([obj])
                continue
            if wants_early_stop:
                if cur and len(cur) < max_batch_scenes and cur_cost + cost <= max_batch_cost and (
                    span <= 1000 or cur_cost <= max_prefix_cost
                ):
                    cur.append(obj)
                    batches.append(cur)
                    cur, cur_cost = [], 0.0
                else:
                    if cur:
                        batches.append(cur)
                        cur, cur_cost = [], 0.0
                    batches.append([obj])
                continue
            if cur and (len(cur) >= max_batch_scenes or cur_cost + cost > max_batch_cost):
                batches.append(cur)
                cur, cur_cost = [], 0.0
            cur.append(obj)
            cur_cost += cost
        if cur:
            batches.append(cur)
        return batches

    solo_chunks = []
    long_stops = []   # [(cost, obj), ...]: long demo_stop scenes run solo, after the giant scenes
    short_stops = []  # [(cost, obj), ...]
    regular = []      # [(cost, obj), ...]
    for obj, ticks, dual, wants_early_stop in items:
        span = max(1, int(ticks))
        cost = span * (2.5 if dual else 1.0)
        if span >= solo_ticks or cost >= max_batch_cost:
            solo_chunks.append((cost, [obj]))
        elif wants_early_stop and span > 1000:
            long_stops.append((cost, obj))
        elif wants_early_stop:
            short_stops.append((cost, obj))
        else:
            regular.append((cost, obj))

    # Pack regular non-demo_stop scenes via First-Fit Decreasing into shared client batches.
    regular.sort(key=lambda item: -item[0])
    bins = []  # [[cost_sum, [obj, ...], has_tail_stop], ...]
    for cost, obj in regular:
        placed = False
        for b in bins:
            if len(b[1]) < max_batch_scenes and b[0] + cost <= max_batch_cost:
                b[0] += cost
                b[1].append(obj)
                placed = True
                break
        if not placed:
            bins.append([cost, [obj], False])

    # Place each short demo_stop scene at the tail of an existing bin that has room (at most one per bin), else new bin.
    short_stops.sort(key=lambda item: -item[0])
    for cost, obj in short_stops:
        placed = False
        for b in bins:
            if not b[2] and len(b[1]) < max_batch_scenes and b[0] + cost <= max_batch_cost:
                b[0] += cost
                b[1].append(obj)
                b[2] = True
                placed = True
                break
        if not placed:
            bins.append([cost, [obj], True])

    all_chunks = (
        solo_chunks
        + [(cost, [obj]) for cost, obj in long_stops]
        + [(b[0], b[1]) for b in bins]
    )
    all_chunks.sort(key=lambda item: -item[0])
    return [chunk for _, chunk in all_chunks]


def group_client_batches(specs, max_batch_cost=BATCH_MAX_COST, max_batch_scenes=BATCH_MAX_SCENES):
    """Pack scene specs into shared client sessions via `pack_demo_batches`."""
    items = [
        (
            spec,
            max(1, spec['last'] - spec['first']),
            bool(spec.get('follow_extra')),
            bool(spec.get('allow_early_stop') and getattr(spec.get('scene'), 'demo_stop', None)),
        )
        for spec in specs
    ]
    return pack_demo_batches(items, max_batch_cost=max_batch_cost, max_batch_scenes=max_batch_scenes, sort_lpt=False)


def _terminate_client(proc, wait_s=10.0):
    """Gracefully terminate the hidden client process (process group on POSIX) with a hard-kill fallback."""
    if proc.poll() is not None:
        return
    try:
        if os.name != 'nt':
            os.killpg(proc.pid, signal.SIGTERM)
        else:
            proc.terminate()
    except OSError:
        pass
    try:
        proc.wait(timeout=wait_s)
    except subprocess.TimeoutExpired:
        try:
            if os.name != 'nt':
                os.killpg(proc.pid, signal.SIGKILL)
            else:
                proc.kill()
        except OSError:
            pass
        proc.wait()


def _snapshot_log_slice(log_path, start_offset, dst_path):
    """Copy log_path[start_offset:end] into dst_path so background encoding reads a static per-scene slice."""
    dst_path = Path(dst_path)
    dst_path.parent.mkdir(parents=True, exist_ok=True)
    with Path(log_path).open('rb') as src, dst_path.open('wb') as dst:
        src.seek(start_offset)
        shutil.copyfileobj(src, dst)
        end_offset = src.tell()
    return end_offset


SCOUT_SEED = 2026


def _apply_tripods_to_spec(spec, stage_plan, scout_data, hold_ticks, *, scene_anchor=None, field_base_y=None):
    """Compute immutable tripod stages from `stage_plan` + `scout_data`; returns True if tripods were built."""
    expanded, tripods = film_stages.build_tripod_schedule(
        stage_plan, scout_data, first_tick=spec['first'], last_tick=spec['last'],
        scene_anchor=scene_anchor, field_base_y=field_base_y,
    )
    if not tripods:
        return False
    first_actor = tripods[0]['actor']
    first_cp = tripods[0].get('counterpart') or ''
    summary = (
        f'tripod {first_actor}'
        + (f' +pair {first_cp}' if first_cp else '')
        + f' ({len(tripods)} still stage(s), seed={SCOUT_SEED})'
    )
    spec['stage_plan'] = {
        **stage_plan,
        'scene': spec['scene'].id,
        'title': stage_plan.get('title') or spec['scene'].label,
        'stages': expanded,
    }
    spec['tripods'] = tripods
    spec['seed'] = SCOUT_SEED
    spec['schedule'] = ()
    spec['follow_extra'] = None
    spec['camera'] = dict(
        mode='tripod',
        selector=first_actor,
        line=summary,
        tripods=[
            {
                'tick': t['tick'],
                'end_tick': t['end_tick'],
                'actor': t['actor'],
                'counterpart': t['counterpart'],
                'framing': t['framing'],
                'actor_med_frac': t['actor_med_frac'],
                'actor_min_frac': t['actor_min_frac'],
                'bbox': t['bbox'],
            }
            for t in tripods
        ],
        seed=SCOUT_SEED,
        source='stage_plan',
    )
    return True


def _fallback_stage_from_scout(scene, spec, scout_data):
    """Single full-window stage targeting scene's expect/protagonist/lead UUID when no event stage matched."""
    poses = (scout_data or {}).get('pose') or {}
    players = (scout_data or {}).get('player_uuids') or set()
    actor = None
    for cand in _expect_actor_selectors(scene):
        if cand in poses and cand not in players:
            actor = cand
            break
    if not actor:
        actor = next((u for u in poses if u not in players), None)
    if not actor:
        return None
    return {
        'scene': scene.id,
        'title': scene.label,
        'stages': [{
            'title': scene.label,
            'from_tick': spec['first'],
            'to_tick': spec['last'],
            'cause_tick': spec['first'],
            'answer_end_tick': spec['last'],
            'who': {'name': ((scout_data or {}).get('actors') or {}).get(actor, {}).get('name', actor), 'uuid': actor},
            'event': 'scene',
            'what': scene.watch or scene.label,
            'question': '',
            'source': 'fallback',
        }],
    }


def _scout_stage_plans(builder, specs, runtime, java, mod, scout_root, hold_ticks):
    """Run a headless scout on the exact same seed to gather real tracks and build fixed tripod stages."""
    pending = [s for s in specs if s.get('needs_scout')]
    if not pending:
        return
    import smoke_museum as smoke
    scout_root = Path(scout_root)
    scout_root.mkdir(parents=True, exist_ok=True)
    datapack = smoke.build_pack(builder, scout_root / 'pack', False)
    st = server.start(runtime, java, datapack, 'scout', mod, scout_root)
    try:
        smoke.sprint_build(st)
        server.wait_log(st, r'MCYMUSEUM_BUILD_COMPLETE')
        with ThreadPoolExecutor(max_workers=1) as pool:
            for spec in pending:
                scene = spec['scene']
                try:
                    fut = smoke.run_scene(st, scene, builder, 0, SCOUT_SEED, pool)
                    fut.result()
                    log_file = Path(st['rundir']).parent / f'{scene.id}-0.log'
                    if not log_file.is_file():
                        continue
                    lines = log_file.read_text(encoding='utf-8', errors='replace').splitlines()
                    total_ticks = (int(scene.smoke['ticks']) + hold_ticks) if (scene.smoke and 'ticks' in scene.smoke) else None
                    scout_data = film_stages.parse_scout_tracks(lines, total_ticks=total_ticks)
                    plan = spec.get('stage_plan')
                    if plan and plan.get('stages') and plan.get('question'):
                        plan = film_stages.resolve_sheet_from_log(
                            plan, lines, scout_data['start_gt'],
                            first_tick=spec['first'], last_tick=spec['last'],
                            player_uuids=scout_data['player_uuids'],
                        )
                    elif not (plan and plan.get('stages')):
                        plan = film_stages.plan_stages(
                            scene.id,
                            title=scene.label,
                            log_lines=lines,
                            expect=(scene.smoke or {}).get('expect'),
                            start_gt=scout_data['start_gt'],
                            first_tick=spec['first'],
                            last_tick=spec['last'],
                            total_ticks=total_ticks,
                        )
                    if not (plan and plan.get('stages')):
                        plan = _fallback_stage_from_scout(scene, spec, scout_data)
                    field = getattr(builder, 'BY_ID', {}).get(scene.field)
                    base_y = getattr(field, 'base_y', None) if field is not None else None
                    if plan and _apply_tripods_to_spec(spec, plan, scout_data, hold_ticks,
                                                       scene_anchor=getattr(scene, 'anchor', None),
                                                       field_base_y=base_y):
                        print(f'{scene.id}: scout camera: {spec["camera"]["line"]}', flush=True)
                    else:
                        print(f'WARNING: {scene.id}: scout found no trackable actor for tripod', file=sys.stderr, flush=True)
                except Exception as exc:
                    print(f'WARNING: scout failed for {scene.id} ({exc}); falling back to static vantage', file=sys.stderr, flush=True)
    finally:
        server.stop(st)
        shutil.rmtree(scout_root, ignore_errors=True)


def _apply_schedule_to_settings(settings, spec, args):
    settings.pop('look_at', None)
    settings.pop('position', None)
    if spec.get('tripods'):
        for key in ('follow', 'follow_schedule', 'follow_extra', 'offset', 'tracks'):
            settings.pop(key, None)
        settings['tripods'] = spec['tripods']
        settings['seed'] = int(spec.get('seed', SCOUT_SEED))
        return
    settings['follow'] = spec['schedule'][0][1]
    settings['follow_schedule'] = [[int(tick), str(sel)] for tick, sel in spec['schedule']]
    if spec['follow_extra']:
        settings['follow_extra'] = spec['follow_extra']
    else:
        settings.pop('follow_extra', None)
    settings['offset'] = list(spec['offset'])
    if spec['scene'].demo_tracks and args.follow_offset is None and not spec.get('stage_plan'):
        settings['tracks'] = spec['scene'].demo_tracks
    else:
        settings.pop('tracks', None)


def record_client_batch(source, builder, batch_specs, args,
                        capture_root=None, on_scene_ready=None):
    """Launch ONE hidden Minecraft client for ``batch_specs`` without running capture_museum's unused pose
    readout/contact sheet. Calls ``on_scene_ready(spec, view_dir, scene_log_path)`` as each scene finishes
    and supports early stop on the final scene's completion signal.

    Returns ``(output_dir, errors_by_scene, batch_timings)``.
    """
    import capture_museum as cap
    import smoke_museum as smoke
    import smoke_slots as slots

    scene_names = ' '.join(spec['sid'] for spec in batch_specs)
    lock_ctx = nullcontext() if args.no_capture_lock else cap.capture_lock()
    with lock_ctx, slots.slot('capture', scene_names, args.slots):
        if not args.no_capture_lock:
            server.wait_closed(not args.no_wait)
        runtime, java = server.installed_runtime()
        if args.worktree is None:
            smoke.require_runtime_commit(runtime)

        base_dir = Path(capture_root) if capture_root is not None else (server.COMMON / '.local/captures')
        output = base_dir / (time.strftime('%Y%m%d-%H%M%S') + '-' + secrets.token_hex(3))
        t_pack = time.monotonic()
        t_compile = time.monotonic()
        output.mkdir(parents=True, exist_ok=True)
        mod = runtime / 'mod' if args.worktree is None else smoke.assemble_mod(source, runtime, java, output / 'mod-stage')
        compile_s = round(time.monotonic() - t_compile, 2)

        if any(spec.get('needs_scout') for spec in batch_specs):
            hold_ticks = getattr(builder, 'HOLD_TICKS', 80)
            _scout_stage_plans(builder, batch_specs, runtime, java, mod, output / 'scout', hold_ticks)

        entries = []
        for spec in batch_specs:
            settings = {k: v for k, v in spec['view_settings'].items() if v is not None}
            if spec.get('tripods') or spec['schedule']:
                _apply_schedule_to_settings(settings, spec, args)
            elif settings.get('follow') and args.follow_offset is not None:
                settings['offset'] = list(spec['offset'])
            settings['sample_window'] = True
            settings['pose_rows_only'] = True   # a demo reads game time from pose rows, never mesh evidence
            ticks = list(range(spec['first'], spec['last'] + 1, spec['step']))
            entries.append((spec['scene'], spec['view_id'], settings, ticks))
        instance, _ = cap.prepare_capture_run(
            builder, output, entries, hide_names=True, smoke_commands=True, vantage=(args.camera == 'vantage'),
        )
        pack_s = round(time.monotonic() - t_pack, 2)

        command = cap.client_command(runtime, java, instance, mod, output, args.size,
                                     first_person=any(spec['view_settings'].get('first_person') for spec in batch_specs))
        if os.name != 'nt' and os.environ.get('MCY_CLIENT_WRAPPER'):
            command = shlex.split(os.environ['MCY_CLIENT_WRAPPER']) + command
        if not args.no_capture_lock:
            server.wait_closed(not args.no_wait)
        spawn = {}
        if os.name == 'nt':
            startup = subprocess.STARTUPINFO()
            startup.dwFlags |= subprocess.STARTF_USESHOWWINDOW
            startup.wShowWindow = 0
            spawn = dict(startupinfo=startup, creationflags=subprocess.CREATE_NO_WINDOW)
        else:
            spawn = dict(start_new_session=True)

        print(f'Capture output: {output}', flush=True)
        t_client = time.monotonic()
        completed = set()
        errors = {}
        early_stopped = None
        live_log = instance / 'logs/latest.log'
        scene_log_offset = 0
        tail_offset = 0
        active_idx = 0
        watcher = None
        last_spec = batch_specs[-1]
        if last_spec.get('allow_early_stop'):
            watcher = StoryStopWatcher(
                last_spec['scene'], last_spec['first'], last_spec['last'], max_seconds=args.max_seconds,
            )

        def _check_frames_hidden(view_dir, view_id):
            frames = json.loads((view_dir / 'frames.json').read_text(encoding='utf-8'))
            if any(f.get('visible') is True or f.get('focused') is True for f in frames):
                raise RuntimeError(f'{view_id}: capture window was visible or focused')
            verified = bool(frames) and all(f.get('visible') is False and f.get('focused') is False for f in frames)
            return frames, verified

        def _notify_scene(spec, view_dir, log_slice_path):
            sid = spec['sid']
            if sid in completed:
                return
            frames, verified = _check_frames_hidden(view_dir, spec['view_id'])
            vis_note = ('hidden/unfocused (no readout)' if verified
                        else 'window visibility/focus unverified (early-stopped before client wrote frames.json; no readout)')
            print(f'{spec["view_id"]}: {len(frames)} frames, {frames[-1]["seconds"]:.2f}s; {vis_note}', flush=True)
            completed.add(sid)
            if on_scene_ready is not None:
                on_scene_ready(spec, view_dir, log_slice_path)

        with (output / 'stdout.log').open('wb') as log_fh:
            proc = subprocess.Popen(command, cwd=instance, stdin=subprocess.DEVNULL,
                                    stdout=log_fh, stderr=subprocess.STDOUT, **spawn)
            try:
                watchdog = cap.Watchdog(output, 600 + sum(spec['last'] * cap.CAP_TICK_S for spec in batch_specs))
                while proc.poll() is None:
                    if list((instance / 'crash-reports').glob('*.txt')):
                        raise RuntimeError(f'Client crash report: {instance / "crash-reports"}')
                    watchdog.check()

                    # Drain new log bytes to detect completed scenes and drive story early stop on the tail scene.
                    new_lines = []
                    if live_log.is_file():
                        with live_log.open('rb') as lfh:
                            lfh.seek(tail_offset)
                            chunk = lfh.read()
                            tail_offset = lfh.tell()
                        if chunk:
                            new_lines = chunk.decode('utf-8', errors='replace').splitlines(keepends=True)
                            for line in new_lines:
                                if '[capture-profile]' in line:
                                    print(line.split('[capture-profile]', 1)[1].strip(), flush=True)

                    # Advance through any scenes whose frames.json and [capture] completion line are on disk.
                    while active_idx < len(batch_specs):
                        spec = batch_specs[active_idx]
                        view_dir = output / spec['view_id']
                        frames_file = view_dir / 'frames.json'
                        marker = f'[capture] scene={spec["view_id"]} '
                        marker_idx = next((i for i, ln in enumerate(new_lines) if marker in ln), None)
                        if frames_file.is_file() and (
                            marker_idx is not None
                            or (active_idx + 1 < len(batch_specs) and (output / batch_specs[active_idx + 1]['view_id']).is_dir())
                        ):
                            slice_path = output / f'{spec["view_id"]}.scene.log'
                            scene_log_offset = _snapshot_log_slice(live_log, scene_log_offset, slice_path) if live_log.is_file() else 0
                            _notify_scene(spec, view_dir, slice_path if slice_path.is_file() else find_capture_log(output))
                            if marker_idx is not None:
                                new_lines = new_lines[marker_idx + 1:]
                            else:
                                new_lines = []
                            active_idx += 1
                            continue
                        break

                    # Live story-stop watch on the last scene of the batch (demo_stop / predator kill/cap only).
                    if watcher is not None and active_idx == len(batch_specs) - 1:
                        view_dir = output / last_spec['view_id']
                        if new_lines:
                            watcher.feed_lines(new_lines)
                        if watcher.start_gt is None and view_dir.is_dir():
                            pngs = _scan_png_frames(view_dir)
                            if pngs:
                                watcher.set_start_gt(resolve_start_gt(view_dir, pngs[:10]))
                        target_tick, reason = watcher.target_stop_tick()
                        if target_tick is not None and target_tick + EARLY_STOP_FLUSH_TICKS < last_spec['last']:
                            pngs = _scan_png_frames(view_dir)
                            if pngs and pngs[-1][1] >= target_tick + EARLY_STOP_FLUSH_TICKS:
                                saved = last_spec['last'] - target_tick
                                print(f'Early stop {last_spec["sid"]}: {reason} at scene tick {target_tick} '
                                      f'(budget {last_spec["last"]}, saved {saved} ticks)', flush=True)
                                _terminate_client(proc)
                                early_stopped = (last_spec, target_tick, reason)
                                break
                    time.sleep(1.0)
            except KeyboardInterrupt:
                _terminate_client(proc, wait_s=3.0)
                raise
            except Exception as exc:
                _terminate_client(proc, wait_s=3.0)
                if active_idx < len(batch_specs):
                    errors[batch_specs[active_idx]['sid']] = str(exc)
                for rem in batch_specs[active_idx + 1:]:
                    errors.setdefault(rem['sid'], f'aborted after {batch_specs[active_idx]["sid"]} failed: {exc}')
                return output, errors, dict(pack_s=pack_s, compile_s=compile_s,
                                            client_s=round(time.monotonic() - t_client, 2))
            finally:
                if proc.poll() is None:
                    _terminate_client(proc, wait_s=3.0)

        client_s = round(time.monotonic() - t_client, 2)
        crashes = list((instance / 'crash-reports').glob('*.txt'))

        if early_stopped is not None:
            spec, target_tick, _ = early_stopped
            view_dir = output / spec['view_id']
            slice_path = output / f'{spec["view_id"]}.scene.log'
            try:
                if live_log.is_file():
                    scene_log_offset = _snapshot_log_slice(live_log, scene_log_offset, slice_path)
                else:
                    slice_path = find_capture_log(output)
                if not (view_dir / 'frames.json').is_file():
                    synthesize_frames_json(view_dir, log_path=slice_path, max_tick=target_tick)
                _notify_scene(spec, view_dir, slice_path)
            except Exception as exc:
                errors[spec['sid']] = str(exc)
        else:
            # Harvest every view that wrote frames.json (even if a later scene failed or VirtualGL exited -6/-11 on shutdown).
            all_views_ready = all((output / s['view_id'] / 'frames.json').is_file() for s in batch_specs)
            if proc.returncode and not (os.name != 'nt' and proc.returncode in (-6, -11)
                                        and (output / 'complete.json').is_file() and not crashes and all_views_ready):
                if all_views_ready and not crashes:
                    print(f'Note: client exited with code {proc.returncode} after completing all views; continuing.',
                          flush=True)
                else:
                    fail_msg = f'Client exited with code {proc.returncode}' + (f' (crash reports: {len(crashes)})' if crashes else '')
                    for spec in batch_specs:
                        if spec['sid'] not in completed and not (output / spec['view_id'] / 'frames.json').is_file():
                            errors[spec['sid']] = fail_msg
            elif proc.returncode in (-6, -11) and os.name != 'nt':
                print(f'Note: client exited with signal {proc.returncode} during shutdown after completing all views; continuing.',
                      flush=True)
            for spec in batch_specs:
                if spec['sid'] in completed:
                    continue
                view_dir = output / spec['view_id']
                if (view_dir / 'frames.json').is_file():
                    slice_path = output / f'{spec["view_id"]}.scene.log'
                    try:
                        if live_log.is_file():
                            _snapshot_log_slice(live_log, scene_log_offset, slice_path)
                        else:
                            slice_path = find_capture_log(output)
                        _notify_scene(spec, view_dir, slice_path)
                    except Exception as exc:
                        errors[spec['sid']] = str(exc)
                else:
                    errors.setdefault(spec['sid'], f'Missing frames.json in {view_dir}')

        return output, errors, dict(pack_s=pack_s, compile_s=compile_s, client_s=client_s)


def _resolve_scene_spec(scene, args, hold_ticks, stage_plan=None):
    """Build capture settings and camera plan for one scene."""
    first, last = tuple(args.window) if args.window else scene_capture_window(scene, hold_ticks)
    if first_person(args):
        return dict(
            scene=scene, sid=scene.id, view_id=f'{scene.id}_{FIRST_PERSON}', view_settings=dict(first_person=True),
            first=first, last=last, step=args.step, schedule=(),
            camera=dict(mode=FIRST_PERSON, selector=None, line='first person (the scripted owner is the player at the screen)'),
            follow_extra=None, offset=None, allow_early_stop=not args.no_early_stop and not args.window,
            stage_plan=stage_plan, needs_scout=False,
        )
    schedule, camera = demo_camera(scene, hold_ticks, forced_vantage=args.camera == 'vantage', stage_plan=stage_plan)
    offset = (getattr(scene, 'demo_offset', None) if args.follow_offset is None else args.follow_offset) \
        or (getattr(scene, 'capture', None) or {}).get('offset', DEFAULT_FOLLOW_OFFSET)
    follow_extra = camera.get('extra')
    needs_scout = (
        args.camera == 'auto'
        and not getattr(args, 'no_scout', False)
        and not args.view
        and scene_needs_scout(scene)
    )

    views = ({'': {}} if args.camera == 'vantage' or (schedule and not args.view)
             else scene.capture.get('views', {'': dict(follow=scene.capture.get('follow'))}))
    view_entries = [(f'{scene.id}_{name}' if name else scene.id, dict(settings)) for name, settings in views.items()]
    if args.view:
        matched = [entry for entry in view_entries if entry[0] in args.view]
        if not matched:
            raise ValueError(f'Unknown --view for {scene.id}: {", ".join(args.view)}')
        view_id, view_settings = matched[0]
    else:
        view_id, view_settings = view_entries[0]
    return dict(
        scene=scene, sid=scene.id, view_id=view_id, view_settings=view_settings,
        first=first, last=last, step=args.step,
        schedule=schedule, camera=camera, follow_extra=follow_extra,
        offset=offset, tripods=None, seed=SCOUT_SEED,
        allow_early_stop=not args.no_early_stop and not args.window,
        stage_plan=stage_plan, needs_scout=needs_scout,
    )


def main(argv=None):
    server.below_normal_priority()
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('scenes', nargs='*', help='Museum scene IDs (or pass --from-demo-needed)')
    ap.add_argument('--from-demo-needed', action='store_true',
                    help='Record every watch-only scene listed by scripts/playtest_list.py --demo-needed')
    ap.add_argument('--worktree', type=Path, help='Assemble and read scene metadata from this worktree')
    ap.add_argument('--reuse', type=Path, help='Reuse an existing capture run directory (single scene)')
    ap.add_argument('--topic', help='Override preview topic ID (single scene; default demo-<scene>)')
    ap.add_argument('--step', type=int, default=CAPTURE_STEP,
                    help='Capture tick step (default 1 = every game tick, 20 distinct fps at real speed)')
    ap.add_argument('--fps', type=int, default=20, help='Output MP4 frame rate (default 20)')
    ap.add_argument('--window', type=int, nargs=2, metavar=('FIRST', 'LAST'),
                    help='Override capture scene-tick window (disables early stop)')
    ap.add_argument('--no-early-stop', action='store_true',
                    help='Disable live early stop on authored demo_stop / predator rules and record the full window')
    ap.add_argument('--max-seconds', type=float, default=40.0,
                    help='Maximum duration per video clip in seconds (default 40)')
    ap.add_argument('--decision', help='Override inbox decision prompt')
    ap.add_argument('--no-inbox', action='store_true', help='Do not register in the review inbox')
    ap.add_argument('--complete-dir', type=Path,
                    help='Write <topic>.json here once a topic is fully written (colab uploads finished scenes early)')
    ap.add_argument('--capture-dir', type=Path,
                    help='Root directory for temporary capture outputs (default: main .local/captures)')
    ap.add_argument('--no-capture-lock', action='store_true',
                    help='Skip the machine-wide capture.lock (used by colab_pool when isolating parallel demos per VM)')
    ap.add_argument('--no-wait', action='store_true', help='Refuse instead of waiting while the user client runs')
    ap.add_argument('--slots', type=int, help='Machine-wide slot limit for smoke_slots')
    ap.add_argument('--size', type=int, nargs=2, default=[1280, 720], metavar=('WIDTH', 'HEIGHT'))
    ap.add_argument('--view', action='append', help='Specific declared capture view ID, repeatable; `first` records through the eyes of the scripted owner')
    ap.add_argument('--camera', choices=('auto', 'vantage'), default='auto',
                    help='Camera mode: auto follows the acting pet up close; vantage keeps the fixed scene camera')
    ap.add_argument('--list-cameras', action='store_true',
                    help='Print the camera mode each named scene would record with, then exit (no capture)')
    ap.add_argument('--follow-offset', type=float, nargs=3, default=None,
                    metavar=('LEFT', 'UP', 'FRONT'),
                    help='Entity-local close-up follow camera offset in blocks (default scene capture.offset or -0.45 0.56 1.60)')
    ap.add_argument('--stages', type=Path, help='Stage table JSON driving camera actors/counterparts (single scene)')
    ap.add_argument('--stages-json', help='Inline stage table JSON string driving camera actors/counterparts (single scene)')
    ap.add_argument('--from-log', type=Path, help='Plan stage camera actors/counterparts from an existing log or subtitles.json (single scene)')
    ap.add_argument('--no-scout', action='store_true', help='Disable automatic headless scout pass for autonomous scenes')
    args = ap.parse_args(argv)

    if args.from_demo_needed:
        if args.reuse or args.topic:
            ap.error('--from-demo-needed cannot be combined with --reuse or --topic')
        import playtest_list
        needed = playtest_list.demo_needed()
        if not needed and not args.scenes:
            print('All watch-only scenes already have a current demo.', flush=True)
            return 0
        args.scenes = list(dict.fromkeys([*needed, *args.scenes]))
    if not args.scenes:
        ap.error('Specify at least one scene or pass --from-demo-needed')
    if args.step < 1 or args.fps < 1 or not math.isfinite(args.max_seconds) or args.max_seconds <= 0:
        ap.error('--step, --fps and --max-seconds must be positive')
    if args.follow_offset is not None and any(not math.isfinite(v) for v in args.follow_offset):
        ap.error('--follow-offset requires finite numbers')
    if args.reuse and len(args.scenes) != 1:
        ap.error('--reuse accepts exactly one scene')
    if args.topic and len(args.scenes) != 1:
        ap.error('--topic accepts exactly one scene')
    if (args.stages or args.stages_json or args.from_log) and len(args.scenes) != 1:
        ap.error('--stages, --stages-json and --from-log accept exactly one scene')
    if sum(bool(x) for x in (args.stages, args.stages_json, args.from_log)) > 1:
        ap.error('Specify at most one of --stages, --stages-json, or --from-log')
    if args.topic:
        preview.valid_topic(args.topic)

    source, source_note = resolve_demo_source(args)
    if not args.list_cameras:
        print(f'Demo source tree: {source} [{source_note}]', flush=True)
    scripts_path = str(source / 'scripts')
    if scripts_path in sys.path:
        sys.path.remove(scripts_path)
    sys.path.insert(0, scripts_path)
    builder = importlib.import_module('build_museum_full')
    scenes = {s.id: s for s in builder.museum_scenarios.S}
    ordered_ids = list(dict.fromkeys(args.scenes))
    unknown = [sid for sid in ordered_ids if sid not in scenes]
    if unknown:
        ap.error('Unknown scenes: ' + ', '.join(unknown))

    hold_ticks = getattr(builder, 'HOLD_TICKS', 80)
    stage_plan_override = None
    if args.stages:
        stage_plan_override = film_stages.load_shot_sheet(args.stages, expected_scene=ordered_ids[0])
    elif args.stages_json:
        stage_plan_override = film_stages.validate_shot_sheet(json.loads(args.stages_json), expected_scene=ordered_ids[0])
    elif args.from_log:
        sc = scenes[ordered_ids[0]]
        if args.from_log.suffix.lower() == '.json':
            stage_plan_override = film_stages.plan_stages(
                sc.id, title=sc.label, subtitles=json.loads(args.from_log.read_text(encoding='utf-8')),
                expect=(sc.smoke or {}).get('expect'),
            )
        else:
            stage_plan_override = film_stages.plan_stages(
                sc.id, title=sc.label, log_lines=args.from_log.read_text(encoding='utf-8', errors='replace').splitlines(),
                expect=(sc.smoke or {}).get('expect'),
            )
    if not args.list_cameras and not args.no_inbox and not (args.stages or args.stages_json):
        ap.error('Refusing to register a demo card without a shot sheet (--stages <sheet.json>)')

    if args.list_cameras:
        for sid in ordered_ids:
            _, camera = demo_camera(scenes[sid], hold_ticks, forced_vantage=args.camera == 'vantage',
                                    stage_plan=stage_plan_override if len(ordered_ids) == 1 else None)
            print(f'{sid}: camera: {camera["line"]}', flush=True)
        return 0

    labels = Labels.load(source)
    if args.complete_dir:
        args.complete_dir.mkdir(parents=True, exist_ok=True)

    # --reuse: single existing capture directory (no client launch).
    if args.reuse:
        sid = ordered_ids[0]
        scene = scenes[sid]
        cap_dir = args.reuse.resolve(strict=True)
        candidates = [cap_dir / sid] if (cap_dir / sid / 'frames.json').is_file() else sorted(
            p for p in cap_dir.iterdir() if p.is_dir() and (p / 'frames.json').is_file()
            and (p.name == sid or p.name.startswith(sid + '_'))
        )
        if not candidates:
            raise FileNotFoundError(f'No view directory with frames.json for {sid} in {cap_dir}')
        log_path = find_capture_log(cap_dir)
        topic = args.topic or f'demo-{sid}'
        field = getattr(builder, 'BY_ID', {}).get(scene.field)
        base_y = getattr(field, 'base_y', None) if field is not None else None
        result = render_demo_page(
            scene, candidates[0], log_path, topic, labels,
            decision=args.decision, max_seconds=args.max_seconds,
            fps=args.fps, add_inbox=not args.no_inbox, step=args.step, camera=None,
            source_root=source, stage_plan=stage_plan_override, field_base_y=base_y,
        )
        if args.complete_dir:
            preview.write_json(args.complete_dir / f'{topic}.json', result)
        print(json.dumps(result, ensure_ascii=False, indent=2), flush=True)
        return 0

    specs = []
    from_log_scout = None
    if args.from_log:
        sc0 = scenes[ordered_ids[0]]
        if args.from_log.suffix.lower() == '.json':
            sub_data = json.loads(args.from_log.read_text(encoding='utf-8'))
            from_log_scout = dict(
                start_gt=int(sub_data.get('start_game_time') or 0),
                pose=sub_data.get('pose') or {},
                profiles=sub_data.get('profiles') or {},
                actors=sub_data.get('actors') or {},
                player_uuids={u for u, p in (sub_data.get('profiles') or {}).items() if p.get('species') == 'player'},
                speeches=sub_data.get('speeches') or [],
            )
        else:
            total_t = (int(sc0.smoke['ticks']) + hold_ticks) if (sc0.smoke and 'ticks' in sc0.smoke) else None
            from_log_scout = film_stages.parse_scout_tracks(
                args.from_log.read_text(encoding='utf-8', errors='replace').splitlines(),
                total_ticks=total_t,
            )
    for sid in ordered_ids:
        spec = _resolve_scene_spec(scenes[sid], args, hold_ticks, stage_plan=stage_plan_override)
        if from_log_scout and stage_plan_override and len(ordered_ids) == 1:
            if _apply_tripods_to_spec(spec, stage_plan_override, from_log_scout, hold_ticks):
                spec['needs_scout'] = False
        print(f'{sid}: camera: {spec["camera"]["line"]}'
              + (' (will scout)' if spec.get('needs_scout') else ''), flush=True)
        if spec['camera']['mode'] == 'vantage' and args.camera != 'vantage':
            print(f'WARNING: {sid} has no followable subject; the static vantage camera may miss the action', flush=True)
        specs.append(spec)

    succeeded = []
    retried = []
    failed = {}
    scene_timings = {}
    encode_errors = {}
    encode_lock = threading.Lock()
    cleanup_dirs = []

    def _encode_one(spec, view_dir, log_path, cleanup_view=True):
        sid = spec['sid']
        topic = args.topic or f'demo-{sid}'
        t_enc = time.monotonic()
        try:
            field = getattr(builder, 'BY_ID', {}).get(spec['scene'].field)
            base_y = getattr(field, 'base_y', None) if field is not None else None
            result = render_demo_page(
                spec['scene'], view_dir, log_path, topic, labels,
                decision=args.decision, max_seconds=args.max_seconds,
                fps=args.fps, add_inbox=not args.no_inbox, step=args.step, camera=spec['camera'],
                source_root=source, stage_plan=spec.get('stage_plan'), field_base_y=base_y,
            )
            enc_s = round(time.monotonic() - t_enc, 2)
            with encode_lock:
                succeeded.append(sid)
                scene_timings.setdefault(sid, {})['encode_s'] = enc_s
            if args.complete_dir:
                preview.write_json(args.complete_dir / f'{topic}.json', result)
            print(json.dumps(result, ensure_ascii=False, indent=2), flush=True)
        except Exception as exc:
            with encode_lock:
                encode_errors[sid] = str(exc)
            print(f'DEMO_ENCODE_FAILED {sid}: {exc}', file=sys.stderr, flush=True)
        finally:
            if cleanup_view and view_dir.is_dir():
                shutil.rmtree(view_dir, ignore_errors=True)
            if cleanup_view and Path(log_path).name.endswith('.scene.log'):
                Path(log_path).unlink(missing_ok=True)

    def _run_batch_and_encode(batch):
        encode_futures = []
        with ThreadPoolExecutor(max_workers=2) as enc_pool:
            def _on_ready(spec, view_dir, log_path):
                encode_futures.append(enc_pool.submit(_encode_one, spec, view_dir, log_path, True))

            out_dir, batch_errs, timings = record_client_batch(
                source, builder, batch, args,
                capture_root=args.capture_dir, on_scene_ready=_on_ready,
            )
            cleanup_dirs.append(out_dir)
            for fut in encode_futures:
                fut.result()
        for spec in batch:
            scene_timings.setdefault(spec['sid'], {}).update(timings)
        return batch_errs

    # Pass 1: run grouped batches, collecting any scenes that failed capture or encoding.
    retry_specs = []
    spec_by_id = {s['sid']: s for s in specs}
    for batch in group_client_batches(specs):
        batch_errs = _run_batch_and_encode(batch)
        for spec in batch:
            sid = spec['sid']
            if sid in succeeded:
                continue
            reason = batch_errs.get(sid) or encode_errors.pop(sid, None) or 'scene did not complete'
            print(f'Scene {sid} failed on first attempt ({reason}); queuing single-scene retry...',
                  file=sys.stderr, flush=True)
            retry_specs.append((spec_by_id[sid], reason))

    # Pass 2: retry each failed scene ONCE in an isolated single-scene client session.
    for spec, first_reason in retry_specs:
        sid = spec['sid']
        print(f'Retrying {sid} (attempt 2/2)...', flush=True)
        batch_errs = _run_batch_and_encode([spec])
        if sid in succeeded:
            retried.append(sid)
        else:
            final_reason = batch_errs.get(sid) or encode_errors.pop(sid, None) or first_reason
            failed[sid] = final_reason
            print(f'DEMO_SCENE_FAILED {sid}: {final_reason}', file=sys.stderr, flush=True)

    # Clean up temporary capture instance dirs on success (keep failed ones for diagnostics if any failed).
    if not failed:
        for d in cleanup_dirs:
            if d.is_dir():
                shutil.rmtree(d, ignore_errors=True)

    summary = dict(
        requested=ordered_ids,
        succeeded=succeeded,
        retried=retried,
        failed=failed,
        timings=scene_timings,
    )
    if args.complete_dir:
        preview.write_json(args.complete_dir / 'summary.json', summary)
    print(f'Demo batch summary: succeeded={len(succeeded)}/{len(ordered_ids)} '
          f'retried={len(retried)} failed={len(failed)}'
          + (f' ({", ".join(sorted(failed))})' if failed else ''), flush=True)
    return 1 if failed else 0


if __name__ == '__main__':
    started = time.monotonic()
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
    finally:
        print(f'Wall time: {time.monotonic() - started:.1f}s', flush=True)
