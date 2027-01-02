#!/usr/bin/env python
"""Record everything that happened and never happened in a long life-area run, reusing ``life_census.read()``.

Usage:
    <py> scripts/life_record.py <scene log> [--scene ID] [--run N] [--json OUT] [--md OUT] [--quiet]
    <py> scripts/life_record.py --join <record.json or log...> [--out-json OUT] [--out-md OUT] [--quiet]

Streams one log in the same single pass as ``life_census.py`` (no second log parser, small bounded tables) to produce
``record.json`` and a short Chinese ``record.md`` covering behaviours (intents/drives), actions, motion clips, faces,
presentation rows/semantics, spoken lines/dialogue topics, what never happened against repository catalogues, and which
natural museum scenes came about by themselves.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import re
import sys
import time

sys.dont_write_bytecode = True

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import life_census
from smoke_expect import AnyOf

LIFE_DAY = life_census.LIFE_DAY
MAX_EXAMPLES = 3
MAX_REASONS = 12
MIN_SCENE_WINDOW = 2400
MAX_SCENE_WINDOW = 24000
EPISODE_RADIUS = 24
MAX_EPISODES = 16
MAX_REFUSAL_KEYS = 80
WORLD_SKIP_CATS = {'layout', 'scene', 'seed'}

KV_ID = re.compile(r'\bid=([^\s]+)')
KV_RES = re.compile(r'\bresult=([^\s]+)')
KV_OUT = re.compile(r'\boutcome=([^\s]+)')
KV_WHY = re.compile(r'\bwhy=([^\s]+)')
KV_REASON = re.compile(r'\breason=([^\s]+)')
KV_REASONS_LIST = re.compile(r'\breasons=\[([^\]]*)\]')
KV_DRIVE_TO = re.compile(r'\bdrive evaluated\b[^\n]*\bto=([^\s@]+)')
KV_SEM = re.compile(r'\bsemantic=([^\s]+)')
KV_ROW = re.compile(r'\brow=([^\s]+)')
KV_CLIP = re.compile(r'\bclip=([^\s]+)')
KV_FACE = re.compile(r'\bface=([^\s]+)')
KV_SHOWN = re.compile(r'\bshown=(true|false)')
KV_LINE_KEY = re.compile(r'\bkey=(dialogue\.mcyukkuri\.[^\s]+)')
KV_LINE_ANY = re.compile(r'\bline=([^\s]+)')
KV_EVENT = re.compile(r'\bevent=([^\s]+)')
KV_TARGET = re.compile(r'\btarget=([^\s]+)')
KV_ENFORCED = re.compile(r'\benforced=([^\s]+)')
KV_KEY = re.compile(r'\bkey=([^\s@]+)')
KV_REFUSED_BOOL = re.compile(r'\brefused=(true|false)\b')
KV_VERB_REFUSED = re.compile(r'\b([a-z][a-z0-9_]{1,28})\s+refused\b')
RAW_UUID_PAT = re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}', re.I)
WORLD_POS_PAT = re.compile(r'(?:pos=|at=\()(-?\d+)(?:\.\d+)?[,\s]+(-?\d+)(?:\.\d+)?[,\s]+(-?\d+)')

UUID_PAT = re.compile(
    r'[0-9a-f]{8}(?:\\?-)[0-9a-f]{4}(?:\\?-)[0-9a-f]{4}(?:\\?-)[0-9a-f]{4}(?:\\?-)[0-9a-f]{12}',
    re.I,
)
BLOCKPOS_PAT = re.compile(r'BlockPos\\?\{x=\\?-?\d+,\\?\s*y=\\?-?\d+,\\?\s*z=\\?-?\d+\\?\}')
ACTOR_SPECIES_PAT = re.compile(
    r'(\\\[[\w-]+\\\][^\\\n]*?)\b(reimu|marisa|alice|chen|patchouli|remilia|flandre|myon)\b(?=\s|#)'
)
CAT_PREFIX_PAT = re.compile(r'\\\[([a-z][\w-]*)\\\]')
BACKREF_PAT = re.compile(r'\\[1-9]')
SENTINEL_PAT = re.compile(r'\b(?:MCY[A-Z0-9_]+|Not Secure|layout)\b')
CROSS_LINE_NEG_PREFIX = re.compile(r'^\\A\(\?:\(\?!.*?\[\\s\\S\]\)\*')
CROSS_LINE_NEG_MID = re.compile(r'\(\?:\(\?!.*?\[\\s\\S\]\)\*\??')
EXACT_INT_PAT = re.compile(
    r'\b(attachment|parentAttachment|patience|self_control|fruit|stalks|soak|nuzzleTicks|lookBacks|planned|weather|grace)=\d+(?=\\b|\s|$|\[)'
)
EXACT_TICKS_PAT = re.compile(r'\bticks=(?:\d+|\(\?:[^)]+\))(?=\\b|\s|$|\[)')
EXACT_SIGNED_PAT = re.compile(r'\b(closeness_change)=-?\d+(?=\\b|\s|$|\[)')
EXACT_FLOAT_PAT = re.compile(r'\b(scale|soil|releasedVolume)=\d+(?:\\?\.\d+)?(?=\\b|\s|$|\[)')
EXACT_DAMAGE_PAT = re.compile(r'\bdamage=\d+\s*->\s*\d+')
EXACT_COUNT_PAIR_PAT = re.compile(r'\bcount=\d+/\d+')
EXACT_COME_ASHORE_PAT = re.compile(r'\bcome_ashore:\d+')
EXACT_FACING_PAT = re.compile(r'\bfacing=(?:north|south|east|west)(?=\\b|\s|$)')
CROSS_ACTOR_HINT_PAT = re.compile(
    r'\b(?:child|parent|partner|mother|father|feeder|waker_uuid|sleeper_uuid|caller|callee|opener|owner|prey|target|rider|group|absent|kin|learner|danger|host|by)='
    r'|\b(?:den barrier removed|puddle removed|event=|birth landed|delivery labor|peer rub started|farewell|see off|nest dispute|nest gave space|early fall survival|stunted|stem_nutrition_depletion|thunder clap heard|prey bite)\b'
)
SPECIES_IN_EXPECT_PAT = re.compile(r'\b(reimu|marisa|alice|chen|patchouli|remilia|flandre|myon)\b')
SPEECH_LINE_ID_PAT = re.compile(r'^dialogue\.mcyukkuri\.[^\s]+$')
SHORT_EVENT_PAT = re.compile(r'^[a-z][a-z0-9_]{1,48}$')

DRIVE_EXCLUDED = {
    'pet': '需要玩家饲养、口令或牵引互动',
    'rules': '需要玩家立规、表扬或管教',
    'sanction': '需要城镇或人工规矩制裁流程',
    'shop': '需要宠物店与交易橱窗',
    'house': '需要人类室内屋舍或笼具饲养环境',
    'pit': '需要人类加工厂或收容槽设施',
    'home_claim': '需要玩家宠物窝、房屋玻璃或农田环境',
}

DRIVE_EXCLUDED_ITEMS = {
    'life:tempt': '需要玩家手持食物引诱',
    'life:kotatsu_stew': '需要室内被炉炖菜道具',
    'life:food_notice': '需要流浪油目击手持食物的玩家',
    'social:human': '需要人类 NPC 在场互动',
    'social:keepsake': '需要人类玩偶道具',
    'play:facility': '需要公园游乐设施',
    'daily:doll_nuzzle': '需要人类玩偶道具',
    'found_shelter:inside': '需要城镇纸箱等人类弃置遮蔽',
    'found_shelter:reply': '需要被弃养宠物响应纸箱邀请',
    'emotion:aftermath': '需要玩家管教或斥责宠物',
    'emotion:leg_hug': '需要玩家主人在场',
    'kin:protect': '需要人类或加工厂场景',
    'danger:hook_rescue': '需要玩家/人类吊钩操作',
}

PROBE_RELOCATE_PAT = re.compile(r'^relocate cause=(?:site_check|settlement_probe)\b')
SETUP_STEP_PAT = re.compile(
    r'\bscenario\s+(?:afloat\s+prepared|place|bond|birth|home|burrow|twigs|vary|community|grow|eggs|mate|kin|summon|pending|date|forage_out)\b'
)
GENERIC_STEP_PAT = re.compile(
    r'\bhome chosen\b'
    r'|\bdeath settled into remains\b'
    r'|\bcourse (?:begun|renewed|stage) kind=grief\b'
    r'|\bbereave band='
    r'|-> RECOVER\b'
    r'|\bpuff response='
    r'|\bsnatch_pull\b'
    r'|\bcontest (?:puff )?beat='
)
GENERIC_KW_STOP = {
    'distance', 'count', 'reason', 'outcome', 'result', 'started', 'ended', 'phase', 'chosen',
    'verdict', 'noticed', 'inspected', 'swallowed', 'minecraft', 'mcyukkuri', 'holder', 'value',
    'stage', 'state', 'block', 'BlockPos', 'entity', 'world', 'event', 'target', 'actor',
}

SOCIAL_ITEMS = (
    ('greet', '打招呼（发出）'),
    ('greet_answer', '回应招呼'),
    ('nuzzle', '蹭蹭/贴贴（完成）'),
    ('groom_self', '理毛（自己）'),
    ('groom_peer', '理毛（同伴）'),
    ('play', '玩耍（游具/滚球）'),
    ('sing', '唱歌（完成）'),
    ('dance', '跳舞（完成）'),
    ('exercise', '做操（完成）'),
    ('sumo', '相扑（完成）'),
    ('sumo_start', '相扑（开局）'),
    ('quarrel', '争吵/斗殴/争夺'),
    ('puff', '鼓腮/噗咕（被回应）'),
    ('gift_share', '送礼/分食（不含自食）'),
    ('kin_feed', '亲代喂幼'),
    ('court', '求偶接触（开局）'),
    ('sukkiri', '求偶完成（爽快）'),
    ('mate_formed', '结成伴侣'),
    ('birth', '出生'),
)
SOCIAL_LABELS = dict(SOCIAL_ITEMS)

DRIVE_THEMES = {
    'life': '基础生理',
    'forage': '觅食采集',
    'family': '家庭育儿',
    'care': '照料包叶与抚慰',
    'daily': '日常活动',
    'social': '社交交流',
    'emotion': '情绪表达',
    'danger': '危险逃避',
    'predator': '捕食者',
    'cannibal': '同类相食',
    'agitation': '躁动攻击',
    'weather': '天气应对',
    'winter': '越冬',
    'found_shelter': '寻找遮蔽',
    'habitat': '栖息与筑巢',
    'home': '守家与封门',
    'home_claim': '宣示领地',
    'territory': '领地防卫',
    'settlement': '迁徙与聚落',
    'roam': '漫游',
    'kin': '亲属互动',
    'kindness': '善意互助',
    'contempt': '轻蔑与排斥',
    'headwear': '帽子与头饰',
    'myon': '妖梦专属',
    'event': '野外事件',
    'explore': '探索',
    'bout': '争斗',
    'play': '玩耍',
    'host': '寄宿/承载',
    'aquatic': '水上与帽船',
    'badge': '徽章与乞食',
}

PERF_CAUSE_THEMES = {
    'danger': '危险与躲避', 'affection': '亲近与照料', 'separation': '走散与告别', 'sudden': '惊吓',
    'achievement': '达成与成长', 'refused': '被拒绝', 'confront': '对峙与驱逐', 'loss': '失落与丧亲',
    'theft': '抢食与偷窃', 'worry_other': '担心同伴', 'meal': '进食', 'greeting': '问候',
    'obstacle': '受阻', 'hunger': '饥饿', 'wait': '等待', 'hurt': '受伤', 'birth': '生产与新生',
    'dominate': '强势欺压', 'bad_food': '难吃', 'scolded': '被训斥', 'play': '玩耍',
    'reunion': '重逢', 'praise': '表扬', 'novelty': '好奇', 'provocation': '挑衅', 'treat': '甜点',
    'rest': '休息', 'shame': '羞愧', 'tired': '疲惫', 'illness': '生病', 'rule': '规矩',
    'toilet': '排泄', 'mishap': '失误', 'pairing': '配对', 'yield': '让路', 'dying': '濒死',
    'rival_gain': '嫉妒', 'work': '劳作', 'attention': '求关注', 'cold': '受冷',
    'contest_win': '争斗胜', 'contest_loss': '争斗负', 'storm': '雷雨',
}

PERF_PLAYER_PAT = re.compile(
    r'(?:^|[._])(?:owner|pet|command|training|exam|praise|scold|houseware|house|basket|kotatsu|rule|window|box_calm|chiller|pane|doll)(?:$|[._])'
    r'|released_from_hand|bowl_hand|hand_feed|human_'
)
PERF_TOWN_PAT = re.compile(
    r'(?:^|[._])(?:shop|badge|pit|bin|carton|stall|sanction|street|sold_bow|hat_stores)(?:$|[._])'
)
PERF_EXCLUDED_ITEMS = {
    'joy.food_full': '玩家喂食交互',
    'disgust.food_smells_bad': '玩家喂食交互',
    'joy.food_for_child': '玩家喂食交互',
    'sad.forage_gave_up': '向手持食物玩家乞食失败',
    'anger.jealous_puff': '玩家偏心吃醋交互',
    'anger.wake_grumpy': '玩家斥责叫醒交互',
    'joy.hat_food_stored': '玩家往帽内放粮交互',
    'joy.healed_light': '玩家治疗道具交互',
    'anger.home_claim': '玩家宠物窝/房屋宣示',
    'anger.release_puff': '玩家抓放操作反馈',
    'joy.food_notice': '玩家投喂新鲜遗体切片',
    'joy.meal_content': '需要玩偶（PlacedDollEntity）',
    'joy.invite_play': '需要玩偶（PlacedDollEntity）',
    'joy.offer_bite': '需要玩偶（PlacedDollEntity）',
    'joy.play_together': '需要滚动玩具（RollingToyEntity）',
}

CLIP_EXCLUDED_FAMILIES = {
    '宠物店与表情': '需要宠物店、训练或玩家面对面互动',
    '运输与篮子': '需要玩家篮子与运输道具',
}
CLIP_EXCLUDED_ITEMS = {
    'glass_press': ('城镇或人造玻璃隔断', '需要玻璃隔断（多见于店铺/展示场景）'),
    'braid_eat_bin': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'bin_sniff': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'bin_nose_in': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'bin_nose_in_tail': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'paper_pull': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'paper_cover_under': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'paper_cover_child': ('城镇垃圾箱与纸箱道具', '需要垃圾桶或纸箱等城镇/人为道具'),
    'meal_content': ('玩家抚摸交互', '仅在玩家轻拍/抚摸反馈中播放'),
}

DIALOGUE_EXCLUDED_GROUPS = [
    ('玩家训练与口令', '需要玩家数数、测试、立规或发出口令',
     re.compile(r'^(?:count|rule|exam|cmd)(?:_|$)')),
    ('玩家与人类互动', '需要玩家主人或人类 NPC 在场互动',
     re.compile(r'^(?:owner|addr_human|human|gentle_owner|learned_cue_owner|afraid_owner)(?:_|$)|_owner(?:_|$)')),
    ('宠物店与徽章', '需要宠物店、交易橱窗或城镇徽章广场',
     re.compile(r'^(?:shop|badge)(?:_|$)')),
    ('屋舍篮子与家具', '需要人类屋舍、提篮、被炉或垃圾箱纸箱道具',
     re.compile(r'^(?:house|basket|kotatsu|bin|carton)(?:_|$)')),
    ('加工厂设施', '需要人类加工厂或收容槽设施',
     re.compile(r'^pit(?:_|$)')),
    ('玩偶道具', '需要人类玩偶道具（PlacedDollEntity）',
     re.compile(r'^(?:doll_|contest_won_doll$)')),
]

DIALOGUE_THEMES = {
    'greet': '问候交流', 'addr': '称呼', 'hello': '问候交流', 'peer': '同伴交流', 'known': '同伴交流',
    'food': '饮食与味道', 'meal': '饮食与味道', 'eat': '饮食与味道', 'hungry': '饮食与味道', 'hunger': '饮食与味道',
    'beg': '乞食与请求', 'ask': '乞食与请求', 'offer': '分享与给予', 'sweet': '饮食与味道',
    'pile': '食物堆与争抢', 'forage': '觅食采集', 'graze': '觅食采集',
    'child': '亲子育儿', 'baby': '亲子育儿', 'newborn': '亲子育儿', 'hatch': '亲子育儿',
    'birth': '生产与新生', 'labor': '生产与新生', 'kin': '亲属互动', 'sibling': '亲属互动',
    'family': '家庭生活', 'mother': '家庭生活', 'father': '家庭生活', 'sever': '断绝与驱逐',
    'leave': '告别与独立', 'farewell': '告别与独立', 'indep': '告别与独立', 'lost': '走失与寻找',
    'mold': '霉病与驱逐', 'sick': '伤病与虚弱', 'wound': '伤病与虚弱', 'hurt': '伤病与虚弱',
    'frail': '伤病与虚弱', 'die': '死亡与哀悼', 'dead': '死亡与哀悼', 'corpse': '死亡与哀悼',
    'grief': '死亡与哀悼', 'mourn': '死亡与哀悼',
    'cold': '气温与天气', 'hot': '气温与天气', 'warm': '气温与天气', 'rain': '气温与天气',
    'storm': '气温与天气', 'snow': '气温与天气', 'weather': '气温与天气',
    'sleep': '作息与睡眠', 'wake': '作息与睡眠', 'night': '作息与睡眠', 'rest': '作息与睡眠',
    'pee': '排泄与卫生', 'toilet': '排泄与卫生', 'dirty': '排泄与卫生', 'clean': '排泄与卫生',
    'bath': '排泄与卫生', 'constip': '排泄与卫生',
    'water': '水上与帽船', 'boat': '水上与帽船', 'hat': '帽子与水上', 'hatless': '帽子与水上',
    'swim': '水上与帽船', 'drown': '水上与帽船', 'ashore': '水上与帽船', 'rescue': '水上与帽船',
    'predator': '天敌与危险', 'danger': '天敌与危险', 'flee': '天敌与危险', 'afraid': '天敌与危险',
    'scared': '天敌与危险', 'threat': '天敌与危险', 'panic': '天敌与危险', 'hide': '天敌与危险',
    'contest': '争斗与欺压', 'bully': '争斗与欺压', 'fight': '争斗与危险', 'angry': '情绪表达',
    'yield': '让路与秩序', 'wait': '等待与催促', 'wrap': '包叶与照料', 'swaddle': '包叶与照料',
    'home': '栖息与家园', 'nest': '栖息与家园', 'den': '栖息与家园', 'burrow': '栖息与家园',
    'sukkiri': '繁殖与素鸡立', 'rapem': '繁殖与素鸡立', 'court': '配对与求偶', 'mate': '配对与求偶',
    'lesson': '学习与成长', 'skill': '学习与成长', 'lead': '带领与引导', 'question': '询问与回应',
}

SCENE_EXCLUDED_FIELDS = {
    'town': '城镇场景（需要城镇结构或居民NPC）',
    'shop': '商店场景（需要宠物店与店员）',
    'park': '公园设施场景（需要游乐设施或游客）',
    'plant': '加工厂场景（需要加工厂结构）',
}


def _norm_reason(text):
    if not text:
        return ''
    text = text.strip()
    if text.startswith('drive_switch:'):
        parts = text.split(':')
        return ':'.join(parts[:3]).split('@')[0]
    if ':' in text:
        head = text.split(':', 1)[0]
        if head.isupper() or head in ('infeasible', 'fallback'):
            if head == 'infeasible':
                return text
            return head
    return text.split('@')[0][:64]


def _extract_reasons(raw):
    out = []
    for piece in raw.split(','):
        piece = piece.strip()
        if piece:
            out.append(_norm_reason(piece))
    return out


class _Stat:
    __slots__ = ('starts', 'events', 'done', 'failed', 'interrupted', 'outcomes', 'reasons', 'fail_reasons',
                 'species', 'ages', 'first_tick', 'examples')

    def __init__(self):
        self.starts = 0
        self.events = 0
        self.done = 0
        self.failed = 0
        self.interrupted = 0
        self.outcomes = Counter()
        self.reasons = Counter()
        self.fail_reasons = Counter()
        self.species = Counter()
        self.ages = Counter()
        self.first_tick = None
        self.examples = []

    def add(self, tick, pos, actor_label, species, age, kind='event', outcome=None, reasons=(), start_tick=0):
        self.events += 1
        if kind == 'start':
            self.starts += 1
        elif kind == 'done':
            self.done += 1
        elif kind == 'failed':
            self.failed += 1
        elif kind == 'interrupted':
            self.interrupted += 1
        if outcome:
            self.outcomes[outcome] += 1
        for r in reasons:
            if r:
                self.reasons[r] += 1
                if kind == 'failed':
                    self.fail_reasons[r] += 1
        if species:
            self.species[species] += 1
        self.ages[age or 'unknown'] += 1
        if self.first_tick is None or tick < self.first_tick:
            self.first_tick = tick
        if len(self.examples) < MAX_EXAMPLES:
            # Prefer distinct ticks or bodies, and always keep at least one failure if none stored yet
            if not any(ex['tick'] == tick and ex['body'] == actor_label for ex in self.examples):
                self.examples.append(dict(
                    tick=tick,
                    day=round((tick - start_tick) / LIFE_DAY, 2),
                    pos=pos,
                    body=actor_label,
                    age=age or 'unknown',
                    outcome=outcome or kind,
                    reason=(reasons[0] if reasons else ''),
                ))
        elif kind == 'failed' and all(ex.get('outcome') in ('start', 'event', 'done', 'DONE', 'START', 'INTERRUPTED') for ex in self.examples):
            self.examples[-1] = dict(
                tick=tick,
                day=round((tick - start_tick) / LIFE_DAY, 2),
                pos=pos,
                body=actor_label,
                age=age or 'unknown',
                outcome=outcome or kind,
                reason=(reasons[0] if reasons else ''),
            )

    def to_dict(self):
        count = self.starts or (self.done + self.failed + self.interrupted) or self.events
        return dict(
            count=count,
            events=self.events,
            starts=self.starts,
            done=self.done,
            failed=self.failed,
            interrupted=self.interrupted,
            outcomes=dict(self.outcomes.most_common()),
            reasons=dict(self.reasons.most_common(MAX_REASONS)),
            fail_reasons=dict(self.fail_reasons.most_common(MAX_REASONS)),
            species=dict(self.species.most_common()),
            ages=dict(self.ages.most_common()),
            first_tick=self.first_tick,
            examples=self.examples,
        )


def load_drive_catalogue(root=ROOT):
    """Extract registered Desire(domain, intentId) entries from Java source without hardcoding lists."""
    beh_file = root / 'src/main/java/io/github/longshou/mcyukkuri/entity/Behaviors.java'
    beh_vals = {}
    if beh_file.is_file():
        beh_vals = dict(re.findall(r'\b([A-Z0-9_]+)\s*=\s*"([^"]+)"', beh_file.read_text(encoding='utf-8', errors='replace')))
    java_root = root / 'src/main/java'
    entries = {}
    if not java_root.is_dir():
        return entries
    dom_re = re.compile(r'\b(?:public|private|protected)?\s*static\s+final\s+String\s+DOMAIN\s*=\s*"([^"]+)"')
    call_re = re.compile(
        r'Desire\.(?:of|urgent|offer|aside)\s*\(\s*([^,]+?)\s*,\s*("([a-z0-9_]+)"|Behaviors\.([A-Z0-9_]+))'
    )
    for path in sorted(java_root.rglob('*.java')):
        txt = path.read_text(encoding='utf-8', errors='replace')
        if 'Desire.' not in txt:
            continue
        dm = dom_re.search(txt)
        file_dom = dm[1] if dm else None
        for m in call_re.finditer(txt):
            raw_dom = m[1].strip()
            if raw_dom.startswith('"') and raw_dom.endswith('"'):
                dom = raw_dom[1:-1]
            elif raw_dom == 'DOMAIN' and file_dom:
                dom = file_dom
            elif raw_dom.endswith('.DOMAIN'):
                cls = raw_dom.split('.')[0].lower()
                dom = 'aquatic' if 'aquatic' in cls else cls
            else:
                continue
            iid = m[3] or beh_vals.get(m[4], '')
            if not iid:
                continue
            key = f'{dom}:{iid}'
            entries[key] = dict(domain=dom, intent=iid)
    return entries


def load_presentation_catalogue(root=ROOT):
    """Load moments.json: performance semantics and row -> clip list mapping."""
    path = root / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/moments.json'
    if not path.is_file():
        return {}, {}
    doc = json.loads(path.read_text(encoding='utf-8'))
    row_clips = {}
    for row_id, spec in (doc.get('moments') or {}).items():
        clips = []
        for step in (spec.get('steps') or ()):
            clip = step.get('clip')
            if clip and clip not in clips:
                clips.append(clip)
        if clips:
            row_clips[row_id] = tuple(clips)
    performances = {}
    for sem, spec in (doc.get('performances') or {}).items():
        performances[sem] = dict(
            family=spec.get('family') or sem.split('.', 1)[0],
            cause=spec.get('cause') or 'other',
            tag=spec.get('tag') or '',
        )
    return performances, row_clips


def load_clip_catalogue(root=ROOT):
    """Load viewer_catalog.json clip ids, Chinese names and family titles."""
    path = root / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/viewer_catalog.json'
    if not path.is_file():
        return {}
    doc = json.loads(path.read_text(encoding='utf-8'))
    clips = {}
    for fam in (doc.get('families') or ()):
        title = fam.get('title') or '未分类'
        for pair in (fam.get('clips') or ()):
            if len(pair) >= 2:
                clips[pair[0]] = dict(name=pair[1], family=title)
    return clips


def load_face_catalogue(root=ROOT):
    """Load face_library.json face labels."""
    path = root / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json'
    if not path.is_file():
        return {}
    doc = json.loads(path.read_text(encoding='utf-8'))
    return dict(doc.get('labels') or {})


def load_dialogue_catalogue(root=ROOT):
    """Load dialogue/catalog.json key -> (id, events) and unique topic/event set."""
    path = root / 'src/main/resources/assets/mcyukkuri/dialogue/catalog.json'
    if not path.is_file():
        return {}, set()
    doc = json.loads(path.read_text(encoding='utf-8'))
    key_map = {}
    events = set()
    for row in doc:
        key = row.get('key')
        evs = tuple(row.get('events') or ())
        if key:
            key_map[key] = (row.get('id') or key, evs)
        events.update(evs)
    return key_map, events


def _generalize_pattern(pat):
    """Replace scene-pinned UUIDs, BlockPos coords, actor species and exact museum numbers so a pattern matches the behaviour."""
    pat = UUID_PAT.sub(r'[0-9a-f-]{36}', pat)
    pat = BLOCKPOS_PAT.sub(r'BlockPos\\{x=-?\\d+,\\s*y=-?\\d+,\\s*z=-?\\d+\\}', pat)
    pat = ACTOR_SPECIES_PAT.sub(r'\1\\S+', pat)
    pat = EXACT_DAMAGE_PAT.sub(r'damage=\\d+\\s*->\\s*\\d+', pat)
    pat = EXACT_COUNT_PAIR_PAT.sub(r'count=\\d+/\\d+', pat)
    pat = EXACT_COME_ASHORE_PAT.sub(r'come_ashore:\\d+', pat)
    pat = EXACT_FACING_PAT.sub(r'facing=(?:north|south|east|west)', pat)
    pat = EXACT_SIGNED_PAT.sub(r'\1=-?\\d+', pat)
    pat = EXACT_FLOAT_PAT.sub(r'\1=[\\d.]+', pat)
    pat = EXACT_TICKS_PAT.sub(r'ticks=\\d+', pat)
    pat = EXACT_INT_PAT.sub(r'\1=\\d+', pat)
    return pat


def _split_multiline(pat):
    """Split ``[\\s\\S]*?`` sequences into separate single-line steps, stripping cross-line negative lookaheads and sentinels."""
    pat = CROSS_LINE_NEG_PREFIX.sub('', pat)
    pat = CROSS_LINE_NEG_MID.sub(r'[\\s\\S]*?', pat)
    parts = re.split(r'\[\\s\\S\]\*\??', pat)
    out = []
    for p in parts:
        p = p.strip()
        if not p or SENTINEL_PAT.search(p):
            continue
        if BACKREF_PAT.search(p):
            p = BACKREF_PAT.sub(r'\\S+', p)
        out.append(p)
    return out


def _is_generic_step(raw):
    if GENERIC_STEP_PAT.search(raw):
        return True
    return bool(re.search(r'\bswallowed item=', raw)) and 'feeder=' not in raw and 'prepared=true' not in raw


def _keyword_hint(raw):
    cleaned = _generalize_pattern(raw)
    cleaned = re.sub(r'\[[^\]]*\]|\{[^}]*\}|\(\?:|\b(?:uuid|item|pos|dim|minecraft|mcyukkuri)=\S*', ' ', cleaned)
    cleaned = re.sub(r'\\.', ' ', cleaned)
    words = [w for w in re.findall(r'[a-z_]{5,}', cleaned) if w not in GENERIC_KW_STOP]
    return max(words, key=len) if words else None


def _compile_step(expectation):
    """Compile one scene expect entry (plain regex or AnyOf) into (alts, cats, keyword, generic)."""
    raw_alts = expectation if isinstance(expectation, AnyOf) else (expectation,)
    if all(SETUP_STEP_PAT.search(raw) for raw in raw_alts if not SENTINEL_PAT.search(raw)):
        return None
    compiled = []
    cats = set()
    all_have_cat = True
    kept_raws = []
    for raw in raw_alts:
        if SENTINEL_PAT.search(raw) or SETUP_STEP_PAT.search(raw):
            continue
        kept_raws.append(raw)
        for piece in _split_multiline(_generalize_pattern(raw)):
            try:
                rx = re.compile(piece)
            except re.error:
                continue
            compiled.append(rx)
            cm = CAT_PREFIX_PAT.findall(piece)
            if cm:
                cats.update(cm)
            else:
                all_have_cat = False
    if not compiled:
        return None
    generic = all(_is_generic_step(raw) for raw in kept_raws)
    if all_have_cat and cats:
        return (tuple(compiled), tuple(sorted(cats)), None, generic)
    return (tuple(compiled), (), _keyword_hint(kept_raws[0]), generic)


def _infer_scope(raw_expects, compiled_steps):
    """Infer whether a scene's steps belong to one actor or a multi-actor/world episode."""
    uuids = set()
    species = set()
    cats = set()
    cross_hint = False
    for ex in raw_expects:
        alts = ex if isinstance(ex, AnyOf) else (ex,)
        for raw in alts:
            if SENTINEL_PAT.search(raw) or SETUP_STEP_PAT.search(raw):
                continue
            uuids.update(u.lower() for u in UUID_PAT.findall(raw))
            species.update(m.lower() for m in SPECIES_IN_EXPECT_PAT.findall(raw))
            if CROSS_ACTOR_HINT_PAT.search(raw):
                cross_hint = True
    for _, step_cats, _, _ in compiled_steps:
        cats.update(step_cats)
    if len(uuids) >= 2 or len(species) >= 2 or len(cats) >= 2 or cross_hint:
        return 'episode'
    return 'actor'


def load_scene_catalogue(root=ROOT):
    """Load eligible natural museum scenes and excluded scene groups.

    A scene may carry runner-only ``smoke['life']`` beside its strict ``expect``:
      - a string reason excludes it from natural log matching (e.g. client-only visual deformation)
      - a dict overrides ``steps`` (default: derived from ``expect``), ``scope`` (``'actor'``, ``'episode'``, or ``'run'``),
        ``window``, ``radius``, ``distinct_actors``, ``ordered`` (a step counts only once every earlier one has happened) and
        ``bind`` (episodes are told apart by the value of the ``(?P<bind>...)`` group every step carries: one victim, one thing).
    """
    steps_path = root / 'scripts/museum_steps.json'
    steps_map = json.loads(steps_path.read_text(encoding='utf-8')) if steps_path.is_file() else {}
    import museum_scenarios
    eligible = []
    excluded = defaultdict(list)
    for s in museum_scenarios.S:
        if getattr(s, 'life_area', False):
            excluded['生活区本身（长跑场地）'].append(s.id)
            continue
        if s.hands_on or s.id in steps_map or s.steps or s.step_groups:
            excluded['需要玩家动手操作'].append(s.id)
            continue
        if s.field in SCENE_EXCLUDED_FIELDS:
            excluded[SCENE_EXCLUDED_FIELDS[s.field]].append(s.id)
            continue
        smoke = s.smoke or {}
        life = smoke.get('life')
        if isinstance(life, str):
            excluded[life].append(s.id)
            continue
        life = life if isinstance(life, dict) else {}
        expects = life.get('steps') if 'steps' in life else (smoke.get('expect') or ())
        if not expects:
            excluded['无可匹配期望正则'].append(s.id)
            continue
        steps = []
        raw_labels = []
        for ex in expects:
            cs = _compile_step(ex)
            if cs is not None:
                steps.append(cs)
                raw_labels.append(str(ex)[:120])
        if not steps:
            excluded['仅含场景标记或无有效日志正则'].append(s.id)
            continue
        raw_win = life.get('window') if life.get('window') is not None else (smoke.get('ticks') or MIN_SCENE_WINDOW)
        win = max(MIN_SCENE_WINDOW, min(int(raw_win), MAX_SCENE_WINDOW))
        scope = life.get('scope') or _infer_scope(expects, steps)
        radius = int(life.get('radius') or EPISODE_RADIUS)
        eligible.append(dict(
            id=s.id,
            number=getattr(s, 'number', '') or '',
            title=getattr(s, 'title', '') or s.id,
            field=s.field,
            window=win,
            scope=scope,
            radius=radius,
            distinct_actors=bool(life.get('distinct_actors', False)),
            distinct_group=re.compile(life['distinct_group']) if life.get('distinct_group') else None,
            ordered=bool(life.get('ordered', False)),
            bind=bool(life.get('bind', False)),
            steps=tuple(steps),
            labels=tuple(raw_labels),
        ))
    return eligible, {reason: len(ids) for reason, ids in excluded.items()}


_CACHE = {}


def get_catalogues(root=ROOT):
    """Load and cache all repository catalogues once per process."""
    key = str(Path(root).resolve())
    if key not in _CACHE:
        performances, row_clips = load_presentation_catalogue(root)
        dlg_keys, dlg_events = load_dialogue_catalogue(root)
        scenes, scenes_excluded = load_scene_catalogue(root)
        _CACHE[key] = dict(
            drives=load_drive_catalogue(root),
            performances=performances,
            row_clips=row_clips,
            clips=load_clip_catalogue(root),
            faces=load_face_catalogue(root),
            dialogue_keys=dlg_keys,
            dialogue_events=dlg_events,
            scenes=scenes,
            scenes_excluded=scenes_excluded,
        )
    return _CACHE[key]


class Recorder:
    """Single-pass observer attached to ``life_census.read(..., observer=rec)``."""

    def __init__(self, catalogues=None):
        self.cats = catalogues if catalogues is not None else get_catalogues()
        self.intents = defaultdict(_Stat)
        self.drives = defaultdict(_Stat)
        self.actions = defaultdict(_Stat)
        self.clips = defaultdict(_Stat)
        self.faces = defaultdict(_Stat)
        self.rows = defaultdict(_Stat)
        self.semantics = defaultdict(_Stat)
        self.speech_lines = defaultdict(_Stat)
        self.speech_events = defaultdict(_Stat)
        self.social = defaultdict(_Stat)
        self.refusals = defaultdict(Counter)
        self.probe_uuids = set()
        self.start_tick = None
        self.end_tick = None
        self._dedup_tick = None
        self._seen_pf = set()
        self._seen_sp = set()
        self._seen_share = set()
        self._lead_notes = {}  # (uuid, sem, row) -> (note, t, pos, label, species, age)
        self._saw_speech_line = False

        # Index scene steps by [cat] or keyword for fast streaming match
        self._scenes = self.cats['scenes']
        self._by_cat = defaultdict(list)
        self._by_kw = []
        self._unindexed = []
        for si, sc in enumerate(self._scenes):
            for st_i, (rxs, cats, kw, _) in enumerate(sc['steps']):
                entry = (si, st_i, rxs)
                if cats:
                    for c in cats:
                        self._by_cat[c].append(entry)
                elif kw:
                    self._by_kw.append((kw, entry))
                else:
                    self._unindexed.append(entry)
        self._scene_hits = {}       # (si, uuid) -> {st_i: (t, pos)}
        self._scene_episodes = defaultdict(list)  # si -> [dict(actors, pos, hits, last_t)]
        self._scene_best = {}       # si -> dict(steps=set, tick, pos, body, species, age)
        self._scene_done = defaultdict(list)  # si -> up to 3 full hit dicts
        self._scene_done_count = Counter()
        self._scene_last_done = {}  # (si, key) -> t

    def _flush_lead_notes(self):
        """Record any lead refused line from the previous tick that had no matching pf/play event."""
        if not self._lead_notes:
            return
        for (uuid, sem, row_id), (note, t, pos, label, species, age) in list(self._lead_notes.items()):
            if note == 'lead_refused' and (uuid, sem, row_id) not in self._seen_pf:
                self._record_row(t, pos, label, species, age, sem, row_id, False, ('lead_refused',))
        self._lead_notes.clear()

    def _tick_bounds(self, t):
        if self.start_tick is None or t < self.start_tick:
            self.start_tick = t
        if self.end_tick is None or t > self.end_tick:
            self.end_tick = t
        if self._dedup_tick != t:
            self._flush_lead_notes()
            self._dedup_tick = t
            self._seen_pf.clear()
            self._seen_sp.clear()
            self._seen_share.clear()

    def _add_social(self, key, t, pos, label, species, age, outcome='EVENT'):
        self.social[key].add(t, pos, label, species, age, kind='done', outcome=outcome, start_tick=self.start_tick or 0)

    def _record_row(self, t, pos, label, species, age, sem, row, shown, reasons=()):
        kind = 'done' if shown else 'failed'
        out = 'SHOWN' if shown else 'NOT_SHOWN'
        if row:
            self.rows[row].add(t, pos, label, species, age, kind=kind, outcome=out, reasons=reasons, start_tick=self.start_tick or 0)
        if sem:
            self.semantics[sem].add(t, pos, label, species, age, kind=kind, outcome=out, reasons=reasons, start_tick=self.start_tick or 0)

    def on_trace(self, kind, row, actor):
        t = row.get('t')
        who = row.get('u')
        if t is None or not who:
            return
        self._tick_bounds(t)
        species = (actor.species if actor else None) or ''
        age = (actor.stage if actor else None) or 'unknown'
        pos = [round(v) for v in actor.pos] if actor and actor.pos else None
        label = f'{species or "body"} {who[:8]}'
        if kind == 'fs':
            face = row.get('face')
            if face and face != 'none':
                src = row.get('from') or ''
                self.faces[face].add(t, pos, label, species, age, kind='event',
                                     outcome=f'trace:{src}' if src else 'trace', start_tick=self.start_tick or 0)
        elif kind == 'ch':
            if row.get('key') == 'behavior.animation':
                clip = row.get('b')
                if clip and clip != 'none':
                    self.clips[clip].add(t, pos, label, species, age, kind='event', outcome='ch', start_tick=self.start_tick or 0)
        elif kind == 'pf':
            sem = row.get('sem') or ''
            row_id = row.get('row') or ''
            dk = (who, sem, row_id)
            if dk in self._seen_pf:
                return
            self._seen_pf.add(dk)
            note = self._lead_notes.pop(dk, None)
            shown = bool(row.get('shown', True))
            if shown:
                reasons = (note[0],) if note else ()
            else:
                reasons = (note[0],) if note and note[0] == 'lead_refused' else ('not_shown',)
            self._record_row(t, pos, label, species, age, sem, row_id, shown, reasons)
            if sem == 'joy.meal_share' and (who, sem) not in self._seen_share:
                self._seen_share.add((who, sem))
                self._add_social('gift_share', t, pos, label, species, age, 'meal_share')
        elif kind == 'st':
            st = row.get('st') or {}
            face = st.get('face')
            if face and face != 'none':
                self.faces[face].add(t, pos, label, species, age, kind='event', outcome='trace:st', start_tick=self.start_tick or 0)

    def on_event(self, cat, found, actor, line):
        t = int(found['t'])
        self._tick_bounds(t)
        uuid = found['uuid']
        msg = found['msg']
        if cat == 'body' and PROBE_RELOCATE_PAT.match(msg):
            self.probe_uuids.add(uuid)
            return
        if uuid in self.probe_uuids:
            return
        who = found['who']
        eid = found['id']
        pos = [int(found['x']), int(found['y']), int(found['z'])]
        species = actor.species or who.lower()
        age = actor.stage or 'unknown'
        label = f'{who}#{eid} {uuid[:8]}'
        st0 = self.start_tick or 0

        if cat == 'intent':
            im = KV_ID.search(msg)
            iid = im[1] if im else None
            if iid:
                if msg.startswith('start '):
                    self.intents[iid].add(t, pos, label, species, age, kind='start', outcome='START', start_tick=st0)
                elif msg.startswith('end '):
                    rm = KV_RES.search(msg)
                    res = rm[1] if rm else 'END'
                    lrm = KV_REASONS_LIST.search(msg)
                    reasons = _extract_reasons(lrm[1]) if lrm and lrm[1].strip() else ()
                    k = 'done' if res == 'DONE' else 'interrupted' if res == 'INTERRUPTED' else 'failed'
                    self.intents[iid].add(t, pos, label, species, age, kind=k, outcome=res, reasons=reasons, start_tick=st0)
                elif msg.startswith('no nearer'):
                    self.intents[iid].add(t, pos, label, species, age, kind='failed', outcome='NO_NEARER',
                                          reasons=('no_nearer',), start_tick=st0)
        elif cat == 'action':
            im = KV_ID.search(msg)
            aid = im[1] if im else None
            if aid:
                if msg.startswith('start '):
                    self.actions[aid].add(t, pos, label, species, age, kind='start', outcome='START', start_tick=st0)
                elif msg.startswith('end '):
                    om = KV_OUT.search(msg)
                    out = om[1] if om else 'END'
                    wm = KV_WHY.search(msg)
                    reasons = (_norm_reason(wm[1]),) if wm else ()
                    k = 'done' if out == 'DONE' else 'interrupted' if out == 'INTERRUPTED' else 'failed'
                    self.actions[aid].add(t, pos, label, species, age, kind=k, outcome=out, reasons=reasons, start_tick=st0)
                elif msg.startswith('refused '):
                    rm = KV_REASON.search(msg)
                    reasons = (_norm_reason(rm[1]),) if rm else ()
                    self.actions[aid].add(t, pos, label, species, age, kind='failed', outcome='REFUSED', reasons=reasons, start_tick=st0)
                    self._record_refusal(f'action:{aid}', reasons[0] if reasons else 'refused')
                elif msg.startswith('paused '):
                    self.actions[aid].add(t, pos, label, species, age, kind='interrupted', outcome='PAUSED', start_tick=st0)
                elif msg.startswith('completed '):
                    self.actions[aid].add(t, pos, label, species, age, kind='done', outcome='COMPLETED', start_tick=st0)
        elif cat == 'presentation':
            if msg.startswith('play '):
                sm, rm, sh = KV_SEM.search(msg), KV_ROW.search(msg), KV_SHOWN.search(msg)
                sem, row_id = (sm[1] if sm else ''), (rm[1] if rm else '')
                dk = (uuid, sem, row_id)
                if dk not in self._seen_pf:
                    self._seen_pf.add(dk)
                    note = self._lead_notes.pop(dk, None)
                    shown = (sh[1] == 'true') if sh else True
                    if shown:
                        reasons = (note[0],) if note else ()
                    else:
                        reasons = (note[0],) if note and note[0] == 'lead_refused' else ('not_shown',)
                    self._record_row(t, pos, label, species, age, sem, row_id, shown, reasons)
                if sem == 'joy.meal_share' and (uuid, sem) not in self._seen_share:
                    self._seen_share.add((uuid, sem))
                    self._add_social('gift_share', t, pos, label, species, age, 'meal_share')
                fm = KV_FACE.search(msg)
                if fm and fm[1] != 'none':
                    self.faces[fm[1]].add(t, pos, label, species, age, kind='event', outcome='play', start_tick=st0)
            elif msg.startswith('lead refused '):
                sm, rm = KV_SEM.search(msg), KV_ROW.search(msg)
                dk = (uuid, sm[1] if sm else '', rm[1] if rm else '')
                # Defer recording: Performances emits pf(shown=false) on the same tick; flush only if absent.
                self._lead_notes[dk] = ('lead_refused', t, pos, label, species, age)
            elif msg.startswith('lead '):
                sm, rm = KV_SEM.search(msg), KV_ROW.search(msg)
                if sm or rm:
                    dk = (uuid, sm[1] if sm else '', rm[1] if rm else '')
                    # Performances logs lead BEFORE showPerformance; wait for play/pf so ~-row failures are never dropped.
                    self._lead_notes.setdefault(dk, ('lead_in', t, pos, label, species, age))
                fm = KV_FACE.search(msg)
                if fm and fm[1] != 'none':
                    self.faces[fm[1]].add(t, pos, label, species, age, kind='event', outcome='lead', start_tick=st0)
            elif msg.startswith('fit '):
                # fit lines are diagnostic warnings, never played clips (clips come from trace k=ch behavior.animation).
                fm = KV_FACE.search(msg)
                if fm and fm[1] != 'none':
                    self.faces[fm[1]].add(t, pos, label, species, age, kind='event', outcome='fit', start_tick=st0)
                em = KV_ENFORCED.search(msg)
                if em and em[1] != 'none':
                    self.faces[em[1]].add(t, pos, label, species, age, kind='event', outcome='fit:enforced', start_tick=st0)
                sm, rw = KV_SEM.search(msg), KV_ROW.search(msg)
                if sm and rw:
                    dk = (uuid, sm[1], rw[1])
                    if dk not in self._seen_pf:
                        self._seen_pf.add(dk)
                        self._record_row(t, pos, label, species, age, sm[1], rw[1], True, ('fit',))
            elif msg.startswith('presentation_fallback '):
                sm, rm, tm = KV_SEM.search(msg), KV_ROW.search(msg), KV_TARGET.search(msg)
                reasons = (f'fallback:{tm[1]}',) if tm else ('fallback',)
                self._record_row(t, pos, label, species, age, sm[1] if sm else '', rm[1] if rm else '', False, reasons)
        elif cat == 'speech':
            if msg.startswith('line cut'):
                self.speech_lines['(cut)'].add(t, pos, label, species, age, kind='interrupted', outcome='CUT', start_tick=st0)
            elif msg.startswith('line '):
                self._saw_speech_line = True
                km = KV_LINE_KEY.search(msg)
                em = KV_EVENT.search(msg)
                key = km[1] if km else ''
                ev = em[1] if em else ''
                if key:
                    self._seen_sp.add((uuid, key))
                    info = self.cats['dialogue_keys'].get(key)
                    lid = info[0] if info else key
                    self.speech_lines[lid].add(t, pos, label, species, age, kind='done', outcome='SPOKEN', start_tick=st0)
                    if ev:
                        self.speech_events[ev].add(t, pos, label, species, age, kind='done', outcome='SPOKEN', start_tick=st0)
                    elif info:
                        for tev in info[1]:
                            self.speech_events[tev].add(t, pos, label, species, age, kind='done', outcome='CATALOG', start_tick=st0)
                elif ev:
                    self.speech_events[ev].add(t, pos, label, species, age, kind='done', outcome='SPOKEN', start_tick=st0)
        else:
            if 'drive evaluated ' in msg:
                dm = KV_DRIVE_TO.search(msg)
                if dm and dm[1] != 'null':
                    self.drives[dm[1]].add(t, pos, label, species, age, kind='event', outcome='CHOSEN', start_tick=st0)
            elif 'drive declined ' in msg:
                km = KV_KEY.search(msg)
                rfm = KV_REFUSED_BOOL.search(msg)
                if km and rfm and rfm[1] == 'true':
                    rm = KV_REASON.search(msg)
                    self._record_refusal(km[1], _norm_reason(rm[1]) if rm else 'declined_refused')
            elif ' refused' in msg:
                self._extract_refusal(cat, msg)
            if 'face=' in msg:
                fm = KV_FACE.search(msg)
                if fm and fm[1] not in ('none', ''):
                    self.faces[fm[1]].add(t, pos, label, species, age, kind='event', outcome=cat, start_tick=st0)
            if 'line=' in msg:
                lm = KV_LINE_ANY.search(msg)
                if lm:
                    lv = lm[1]
                    if SPEECH_LINE_ID_PAT.match(lv):
                        if (uuid, lv) not in self._seen_sp:
                            self._seen_sp.add((uuid, lv))
                            info = self.cats['dialogue_keys'].get(lv)
                            lid = info[0] if info else lv
                            self.speech_lines[lid].add(t, pos, label, species, age, kind='event', outcome=cat, start_tick=st0)
                            if info:
                                for tev in info[1]:
                                    self.speech_events[tev].add(t, pos, label, species, age, kind='event', outcome=cat, start_tick=st0)
                    elif lv != 'none' and SHORT_EVENT_PAT.match(lv):
                        self.speech_events[lv].add(t, pos, label, species, age, kind='event', outcome=cat, start_tick=st0)

        # Social life counters (no self-eating as sharing, no greet reflex double-count, no snatch_pull as quarrel)
        if cat == 'social':
            if msg.startswith('greet from='):
                self._add_social('greet', t, pos, label, species, age, 'greet')
            elif msg.startswith('greet answer from='):
                self._add_social('greet_answer', t, pos, label, species, age, 'answer')
            elif msg.startswith('groomed subject=self '):
                self._add_social('groom_self', t, pos, label, species, age, 'self')
            elif msg.startswith('groomed subject='):
                self._add_social('groom_peer', t, pos, label, species, age, 'peer')
            elif msg.startswith('bout reserved kind=SUMO '):
                self._add_social('sumo_start', t, pos, label, species, age, 'sumo_start')
            elif msg.startswith('bout reserved kind='):
                self._add_social('quarrel', t, pos, label, species, age, 'bout')
            elif msg.startswith('sumo completed '):
                self._add_social('sumo', t, pos, label, species, age, 'sumo')
            elif msg.startswith('contest begin '):
                self._add_social('quarrel', t, pos, label, species, age, 'contest')
            elif msg.startswith('puff response='):
                self._add_social('puff', t, pos, label, species, age, 'puff')
        elif cat == 'quarrel' and msg.startswith('owner verdict='):
            self._add_social('quarrel', t, pos, label, species, age, 'quarrel')
        elif cat == 'daily' and msg.startswith('session result kind='):
            if 'kind=NUZZLE ' in msg:
                self._add_social('nuzzle', t, pos, label, species, age, 'nuzzle')
            elif 'kind=SING ' in msg:
                self._add_social('sing', t, pos, label, species, age, 'sing')
            elif 'kind=DANCE ' in msg:
                self._add_social('dance', t, pos, label, species, age, 'dance')
            elif 'kind=EXERCISE ' in msg:
                self._add_social('exercise', t, pos, label, species, age, 'exercise')
        elif cat == 'play':
            if msg.startswith('facility session started '):
                self._add_social('play', t, pos, label, species, age, 'facility')
            elif msg.startswith('rolling toy pushed ') and 'by=player ' not in msg:
                self._add_social('play', t, pos, label, species, age, 'toy')
        elif cat == 'kindness' and msg.startswith('bite handed peer='):
            self._add_social('gift_share', t, pos, label, species, age, 'bite_handed')
        elif cat == 'offering' and msg.startswith('phase=GIVE '):
            self._add_social('gift_share', t, pos, label, species, age, 'offering')
        elif cat == 'family':
            if msg.startswith('feed handed to meal '):
                self._add_social('kin_feed', t, pos, label, species, age, 'kin_feed')
            elif msg.startswith('courtship contact started '):
                self._add_social('court', t, pos, label, species, age, 'contact')
            elif msg.startswith('courtship release ') and not msg.startswith('courtship release tail '):
                self._add_social('sukkiri', t, pos, label, species, age, 'sukkiri')
            elif msg.startswith('partnership formed '):
                self._add_social('mate_formed', t, pos, label, species, age, 'mate')
            elif msg.startswith('born '):
                self._add_social('birth', t, pos, label, species, age, 'born')

        # Match natural museum scenes (one log line fills at most one step per scene)
        refs = self._actor_refs(actor, msg)
        self._match_scene_line(cat, uuid, refs, t, pos, label, species, age, line)

    def on_world(self, cat, found, line):
        """Observe a GameplayLog.world line (no entity uuid=) for world-level scene marks and refusals."""
        if cat in WORLD_SKIP_CATS:
            return
        t = int(found['t'])
        self._tick_bounds(t)
        msg = found['msg']
        if ' refused' in msg:
            self._extract_refusal(cat, msg)
        pm = WORLD_POS_PAT.search(msg)
        pos = [int(pm[1]), int(pm[2]), int(pm[3])] if pm else None
        refs = set(u.lower() for u in RAW_UUID_PAT.findall(msg)) if len(msg) >= 36 and '-' in msg else set()
        self._match_scene_line(cat, None, refs, t, pos, f'world:{cat}', '', 'world', line)

    def _record_refusal(self, key, reason):
        if not key:
            return
        bucket = self.refusals[key]
        if reason in bucket or len(bucket) < MAX_REASONS * 2:
            bucket[reason] += 1

    def _extract_refusal(self, cat, msg):
        if 'refused(' in msg:
            return
        vm = KV_VERB_REFUSED.search(msg)
        verb = vm[1] if vm else 'event'
        rm = KV_REASON.search(msg)
        reason = _norm_reason(rm[1]) if rm else 'refused'
        self._record_refusal(f'{cat}:{verb}', reason)

    @staticmethod
    def _actor_refs(actor, msg):
        refs = set(u.lower() for u in RAW_UUID_PAT.findall(msg)) if len(msg) >= 36 and '-' in msg else set()
        if actor is not None:
            for p in actor.parents:
                refs.add(p.lower())
            if actor.partner:
                refs.add(actor.partner.lower())
        return refs

    def _match_scene_line(self, cat, uuid, refs, t, pos, label, species, age, line):
        matched_line = set()
        candidates = self._by_cat.get(cat)
        if candidates:
            for si, st_i, rxs in candidates:
                if si in matched_line:
                    continue
                for rx in rxs:
                    m = rx.search(line)
                    if m:
                        matched_line.add(si)
                        self._scene_hit(si, st_i, uuid, refs, t, pos, label, species, age, line, m.groupdict().get('bind'))
                        break
        for kw, (si, st_i, rxs) in self._by_kw:
            if kw in line and si not in matched_line:
                for rx in rxs:
                    if rx.search(line):
                        matched_line.add(si)
                        self._scene_hit(si, st_i, uuid, refs, t, pos, label, species, age, line)
                        break
        for si, st_i, rxs in self._unindexed:
            if si not in matched_line:
                for rx in rxs:
                    if rx.search(line):
                        matched_line.add(si)
                        self._scene_hit(si, st_i, uuid, refs, t, pos, label, species, age, line)
                        break

    def _pick_step_slot(self, sc, hits, st_i, uuid, distinct_actors, group_val=None):
        if st_i in hits and len(hits) < len(sc['steps']):
            same_rxs = sc['steps'][st_i][0]
            existing_uuids = {info[2] for idx, info in hits.items() if sc['steps'][idx][0] == same_rxs and info[2]}
            existing_vals = {info[3] for idx, info in hits.items() if sc['steps'][idx][0] == same_rxs and len(info) > 3 and info[3] is not None}
            for alt_i, (rxs, _, _, _) in enumerate(sc['steps']):
                if alt_i not in hits and alt_i != st_i and rxs == same_rxs:
                    if distinct_actors and uuid and uuid.lower() in existing_uuids:
                        return None
                    if group_val is not None and group_val in existing_vals:
                        return None
                    return alt_i
        if distinct_actors and uuid and st_i in hits:
            return None
        if group_val is not None and st_i in hits:
            return None
        return st_i

    def _out_of_order(self, sc, hits, slot, t):
        """An ordered scene's step counts only with every earlier step already hit inside the window."""
        return sc.get('ordered', False) and any(i not in hits or t - hits[i][0] > sc['window'] for i in range(slot))

    def _finish_scene_hits(self, si, sc, active, done_key, t, pos, label, species, age, win):
        if len(active) == len(sc['steps']):
            last_done = self._scene_last_done.get(done_key, -10**9)
            if t - last_done > win:
                self._scene_last_done[done_key] = t
                self._scene_done_count[si] += 1
                if len(self._scene_done[si]) < MAX_EXAMPLES:
                    t0 = min(info[0] for info in active.values())
                    self._scene_done[si].append(dict(
                        tick=t0, end_tick=t, day=round((t0 - (self.start_tick or 0)) / LIFE_DAY, 2),
                        pos=pos, body=label, species=species, age=age,
                    ))
            return True
        if any(not sc['steps'][idx][3] for idx in active):
            prev = self._scene_best.get(si)
            if prev is None or len(active) > len(prev['steps']):
                t0 = min(info[0] for info in active.values())
                self._scene_best[si] = dict(
                    steps=set(active.keys()), tick=t0, end_tick=t,
                    day=round((t0 - (self.start_tick or 0)) / LIFE_DAY, 2),
                    pos=pos, body=label, species=species, age=age,
                )
        return False

    def _scene_hit(self, si, st_i, uuid, refs, t, pos, label, species, age, line='', bound=None):
        sc = self._scenes[si]
        win = sc['window']
        scope = sc.get('scope', 'actor')
        distinct = sc.get('distinct_actors', False)
        dg = sc.get('distinct_group')
        group_val = None
        if dg is not None:
            gm = dg.search(line)
            group_val = gm[1] if gm else None
        u_low = uuid.lower() if uuid else None
        if scope == 'actor':
            if u_low is None:
                return
            key = (si, u_low)
            hits = self._scene_hits.get(key)
            if hits is None:
                hits = self._scene_hits[key] = {}
            slot = self._pick_step_slot(sc, hits, st_i, u_low, distinct, group_val)
            if slot is None or self._out_of_order(sc, hits, slot, t):
                return
            hits[slot] = (t, pos, u_low, group_val)
            active = {idx: info for idx, info in hits.items() if t - info[0] <= win}
            hits.clear()
            hits.update(active)
            if self._finish_scene_hits(si, sc, active, key, t, pos, label, species, age, win):
                hits.clear()
            return

        ids = set(refs)
        if u_low:
            ids.add(u_low)
        eps = self._scene_episodes[si]
        # Prune stale episodes/steps first
        kept = []
        for ep in eps:
            if t - ep['last_t'] <= win:
                ep['hits'] = {idx: info for idx, info in ep['hits'].items() if t - info[0] <= win}
                if ep['hits']:
                    kept.append(ep)
        eps[:] = kept

        chosen = None
        if sc.get('bind'):
            chosen = next((ep for ep in eps if ep['bind'] == bound), None)
        elif scope == 'run':
            chosen = eps[0] if eps else None
        else:
            radius = sc.get('radius', EPISODE_RADIUS)
            r2 = radius * radius
            if ids:
                for ep in eps:
                    if ids & ep['actors']:
                        chosen = ep
                        break
            if chosen is None and pos is not None:
                best_d2 = r2 + 1
                for ep in eps:
                    epos = ep['pos']
                    if epos is None:
                        continue
                    dx = pos[0] - epos[0]
                    dz = pos[2] - epos[2]
                    d2 = dx * dx + dz * dz
                    if d2 <= r2 and d2 < best_d2:
                        best_d2 = d2
                        chosen = ep
            if chosen is None and not ids and pos is None and eps:
                chosen = eps[-1]
        if chosen is None:
            if len(eps) >= MAX_EPISODES:
                eps.sort(key=lambda e: (len(e['hits']), e['last_t']))
                eps.pop(0)
            chosen = dict(actors=set(), pos=pos, hits={}, last_t=t, bind=bound,
                          anchor=bound or u_low or (sorted(ids)[0] if ids else 'world'))
            eps.append(chosen)

        slot = self._pick_step_slot(sc, chosen['hits'], st_i, u_low, distinct, group_val)
        if slot is None or self._out_of_order(sc, chosen['hits'], slot, t):
            return
        chosen['actors'].update(ids)
        if pos is not None:
            chosen['pos'] = pos
        chosen['last_t'] = t
        chosen['hits'][slot] = (t, pos, u_low, group_val)
        done_key = (si, 'run' if scope == 'run' else chosen['anchor'])
        if self._finish_scene_hits(si, sc, chosen['hits'], done_key, t, pos, label, species, age, win):
            eps.remove(chosen)

    def _never_drives(self):
        seen_drives = set(self.drives.keys())
        seen_intents = set(self.intents.keys())
        grouped = defaultdict(list)
        excluded = defaultdict(list)
        never_refusals = {}
        for key, meta in sorted(self.cats['drives'].items()):
            dom, iid = meta['domain'], meta['intent']
            if dom in DRIVE_EXCLUDED:
                excluded[f'{dom}: {DRIVE_EXCLUDED[dom]}'].append(key)
                continue
            if key in DRIVE_EXCLUDED_ITEMS:
                excluded[f'玩家/室内/道具: {DRIVE_EXCLUDED_ITEMS[key]}'].append(key)
                continue
            if key in seen_drives or iid in seen_intents:
                continue
            theme = DRIVE_THEMES.get(dom, dom)
            grouped[theme].append(key)
            if key in self.refusals:
                never_refusals[key] = dict(self.refusals[key].most_common(MAX_REASONS))
        return dict(
            catalogue_size=len(self.cats['drives']),
            never_count=sum(len(v) for v in grouped.values()),
            by_theme={k: v for k, v in sorted(grouped.items())},
            refusals=never_refusals,
            excluded={k: len(v) for k, v in sorted(excluded.items())},
        )

    def _never_presentations(self):
        seen_sems = set(self.semantics.keys())
        grouped = defaultdict(list)
        excluded = defaultdict(list)
        for sem, meta in sorted(self.cats['performances'].items()):
            cause = meta['cause']
            if sem in PERF_EXCLUDED_ITEMS:
                excluded[f'玩家/玩偶/玩具演出: {PERF_EXCLUDED_ITEMS[sem]}'].append(sem)
                continue
            if PERF_TOWN_PAT.search(sem):
                excluded['城镇/商店/加工厂演出（需要宠物店、徽章或加工厂）'].append(sem)
                continue
            if PERF_PLAYER_PAT.search(sem) or cause in ('praise', 'scolded', 'rule'):
                excluded['玩家/宠物/室内演出（需要玩家、训练、人类屋舍或道具）'].append(sem)
                continue
            if sem in seen_sems:
                continue
            theme = PERF_CAUSE_THEMES.get(cause, cause)
            grouped[theme].append(sem)
        return dict(
            catalogue_size=len(self.cats['performances']),
            never_count=sum(len(v) for v in grouped.values()),
            by_theme={k: v for k, v in sorted(grouped.items())},
            excluded={k: len(v) for k, v in sorted(excluded.items())},
        )

    def _never_clips(self):
        seen_clips = set(self.clips.keys())
        grouped = defaultdict(list)
        excluded = defaultdict(list)
        for cid, meta in sorted(self.cats['clips'].items()):
            fam = meta['family']
            if fam in CLIP_EXCLUDED_FAMILIES:
                excluded[f'{fam}: {CLIP_EXCLUDED_FAMILIES[fam]}'].append(cid)
                continue
            if cid in CLIP_EXCLUDED_ITEMS:
                gname, reason = CLIP_EXCLUDED_ITEMS[cid]
                excluded[f'{gname}: {reason}'].append(cid)
                continue
            if cid in seen_clips:
                continue
            grouped[fam].append(f'{cid}({meta["name"]})')
        return dict(
            catalogue_size=len(self.cats['clips']),
            never_count=sum(len(v) for v in grouped.values()),
            by_theme={k: v for k, v in sorted(grouped.items())},
            excluded={k: len(v) for k, v in sorted(excluded.items())},
        )

    def _never_dialogue(self):
        seen_evs = set(self.speech_events.keys())
        grouped = defaultdict(list)
        excluded = defaultdict(list)
        for ev in sorted(self.cats['dialogue_events']):
            skip = False
            for gname, reason, rx in DIALOGUE_EXCLUDED_GROUPS:
                if rx.search(ev):
                    excluded[f'{gname}: {reason}'].append(ev)
                    skip = True
                    break
            if skip or not self._saw_speech_line or ev in seen_evs:
                continue
            pfx = ev.split('_', 1)[0]
            theme = DIALOGUE_THEMES.get(pfx, '其他日常话题')
            grouped[theme].append(ev)
        return dict(
            catalogue_size=len(self.cats['dialogue_events']),
            logged=self._saw_speech_line,
            never_count=sum(len(v) for v in grouped.values()) if self._saw_speech_line else 0,
            by_theme={k: v for k, v in sorted(grouped.items())} if self._saw_speech_line else {},
            excluded={k: len(v) for k, v in sorted(excluded.items())},
        )

    def _scene_results(self):
        happened, partly, never = [], [], []
        for si, sc in enumerate(self._scenes):
            base = dict(id=sc['id'], number=sc['number'], title=sc['title'], field=sc['field'], total_steps=len(sc['steps']))
            if self._scene_done_count[si]:
                happened.append(dict(**base, count=self._scene_done_count[si], examples=self._scene_done[si]))
            elif si in self._scene_best:
                best = self._scene_best[si]
                matched = sorted(best['steps'])
                missing = [i for i in range(len(sc['steps'])) if i not in best['steps']]
                partly.append(dict(
                    **base,
                    matched=matched,
                    missing=missing,
                    missing_labels=[sc['labels'][i] for i in missing[:3]],
                    example=dict(tick=best['tick'], end_tick=best['end_tick'], day=best['day'],
                                 pos=best['pos'], body=best['body'], species=best['species'], age=best['age']),
                ))
            else:
                never.append(base)
        return dict(
            eligible=len(self._scenes),
            happened=happened,
            partly=partly,
            never=never,
            excluded=self.cats['scenes_excluded'],
        )

    def build(self, raw, scene_id=None, run_index=None, source_log=None):
        self._flush_lead_notes()
        start = raw.get('start') or self.start_tick or 0
        end = raw.get('end') or self.end_tick or start
        all_bodies = [a for a in raw.get('actors', {}).values() if a.yukkuri]
        bodies = [a for a in all_bodies if a.uuid not in self.probe_uuids]
        probes_excluded = len(self.probe_uuids)  # the census leaves them out by itself
        head_days = 0.0
        for a in bodies:
            a_start = max(start, a.first)
            a_end_raw = a.died if a.died is not None else (a.out[0] if a.out else end)
            a_end = min(end, max(a_start, a_end_raw))
            head_days += (a_end - a_start) / LIFE_DAY
        sp_counts = Counter(a.species or 'unknown' for a in bodies)
        age_counts = Counter(a.stage or 'unknown' for a in bodies)
        happened = dict(
            intents={k: v.to_dict() for k, v in sorted(self.intents.items())},
            drives={k: v.to_dict() for k, v in sorted(self.drives.items())},
            actions={k: v.to_dict() for k, v in sorted(self.actions.items())},
            clips={k: v.to_dict() for k, v in sorted(self.clips.items())},
            faces={k: v.to_dict() for k, v in sorted(self.faces.items())},
            presentation_rows={k: v.to_dict() for k, v in sorted(self.rows.items())},
            presentation_semantics={k: v.to_dict() for k, v in sorted(self.semantics.items())},
            speech_lines={k: v.to_dict() for k, v in sorted(self.speech_lines.items())},
            speech_events={k: v.to_dict() for k, v in sorted(self.speech_events.items())},
        )
        social = {}
        for key, label in SOCIAL_ITEMS:
            st = self.social.get(key)
            cnt = st.events if st else 0
            social[key] = dict(
                label=label,
                count=cnt,
                per_hd=round(cnt / head_days, 2) if head_days > 0 else 0.0,
                examples=st.examples if st else [],
            )
        return dict(
            format=2,
            scene=scene_id,
            run=run_index,
            source=str(source_log) if source_log else None,
            start_tick=start,
            end_tick=end,
            ticks=end - start,
            days=round((end - start) / LIFE_DAY, 2),
            actors=len(bodies),
            probes_excluded=probes_excluded,
            head_days=round(head_days, 4),
            species=dict(sp_counts.most_common()),
            ages=dict(age_counts.most_common()),
            happened=happened,
            social=social,
            refusals={k: dict(v.most_common(MAX_REASONS))
                      for k, v in sorted(self.refusals.items(), key=lambda kv: (-sum(kv[1].values()), kv[0]))[:MAX_REFUSAL_KEYS]},
            never=dict(
                drives=self._never_drives(),
                presentations=self._never_presentations(),
                clips=self._never_clips(),
                speech_events=self._never_dialogue(),
            ),
            scenes=self._scene_results(),
        )


def _merge_stat(dst, src):
    dst['count'] += src.get('count', 0)
    dst['events'] += src.get('events', 0)
    dst['starts'] += src.get('starts', 0)
    dst['done'] += src.get('done', 0)
    dst['failed'] += src.get('failed', 0)
    dst['interrupted'] += src.get('interrupted', 0)
    for field in ('outcomes', 'reasons', 'fail_reasons', 'species', 'ages'):
        dst[field].update(src.get(field) or {})
    ft = src.get('first_tick')
    if ft is not None and (dst['first_tick'] is None or ft < dst['first_tick']):
        dst['first_tick'] = ft
    for ex in (src.get('examples') or ()):
        if len(dst['examples']) < MAX_EXAMPLES:
            dst['examples'].append(ex)


def _blank_stat():
    return dict(count=0, events=0, starts=0, done=0, failed=0, interrupted=0,
                outcomes=Counter(), reasons=Counter(), fail_reasons=Counter(), species=Counter(), ages=Counter(),
                first_tick=None, examples=[])


def join_records(records):
    """Merge several record dicts: what never happened in ANY run, and what fails most often."""
    runs = [dict(scene=r.get('scene'), run=r.get('run'), source=r.get('source'),
                 ticks=r.get('ticks', 0), days=r.get('days', 0), actors=r.get('actors', 0)) for r in records]
    merged_happened = {}
    for cat in ('intents', 'drives', 'actions', 'clips', 'faces', 'presentation_rows',
                'presentation_semantics', 'speech_lines', 'speech_events'):
        acc = defaultdict(_blank_stat)
        for r in records:
            for k, v in (r.get('happened', {}).get(cat) or {}).items():
                _merge_stat(acc[k], v)
        merged_happened[cat] = {
            k: dict(
                count=v['count'], events=v['events'], starts=v['starts'],
                done=v['done'], failed=v['failed'], interrupted=v['interrupted'],
                outcomes=dict(v['outcomes'].most_common()),
                reasons=dict(v['reasons'].most_common(MAX_REASONS)),
                fail_reasons=dict(v['fail_reasons'].most_common(MAX_REASONS)),
                species=dict(v['species'].most_common()),
                ages=dict(v['ages'].most_common()),
                first_tick=v['first_tick'],
                examples=v['examples'],
            )
            for k, v in sorted(acc.items())
        }

    # Never in ANY run = intersection of each run's never-by-theme sets (skip unlogged speech runs)
    never = {}
    for cat in ('drives', 'presentations', 'clips', 'speech_events'):
        eligible = [r['never'][cat] for r in records if cat != 'speech_events' or r['never'][cat].get('logged', True)]
        if not eligible:
            sample = records[0]['never'][cat]
            never[cat] = dict(
                catalogue_size=sample.get('catalogue_size', 0),
                logged=False,
                never_count=0,
                by_theme={},
                excluded=sample.get('excluded', {}),
            )
            continue
        first = eligible[0]
        themes = {}
        for theme, items in (first.get('by_theme') or {}).items():
            common = set(items)
            for sec in eligible[1:]:
                common &= set((sec.get('by_theme') or {}).get(theme, ()))
            if common:
                themes[theme] = sorted(common)
        never[cat] = dict(
            catalogue_size=first.get('catalogue_size', 0),
            **({'logged': True} if cat == 'speech_events' else {}),
            never_count=sum(len(v) for v in themes.values()),
            by_theme=themes,
            excluded=first.get('excluded', {}),
        )

    # Scenes across runs
    sc_map = {}
    for idx, r in enumerate(records):
        tag = f'{r.get("scene") or "run"}-{r.get("run") or idx + 1}'
        sc_sec = r.get('scenes') or {}
        for s in sc_sec.get('happened', ()):
            ent = sc_map.setdefault(s['id'], dict(id=s['id'], number=s['number'], title=s['title'],
                                                 field=s['field'], total_steps=s['total_steps'],
                                                 status='never', happened_in=[], partly_in=[], examples=[]))
            ent['status'] = 'happened'
            ent['happened_in'].append(tag)
            for ex in s.get('examples', ()):
                if len(ent['examples']) < MAX_EXAMPLES:
                    ent['examples'].append(dict(**ex, run=tag))
        for s in sc_sec.get('partly', ()):
            ent = sc_map.setdefault(s['id'], dict(id=s['id'], number=s['number'], title=s['title'],
                                                 field=s['field'], total_steps=s['total_steps'],
                                                 status='never', happened_in=[], partly_in=[], examples=[]))
            if ent['status'] != 'happened':
                ent['status'] = 'partly'
            ent['partly_in'].append(f'{tag}({len(s["matched"])}/{s["total_steps"]})')
        for s in sc_sec.get('never', ()):
            sc_map.setdefault(s['id'], dict(id=s['id'], number=s['number'], title=s['title'],
                                            field=s['field'], total_steps=s['total_steps'],
                                            status='never', happened_in=[], partly_in=[], examples=[]))
    happened_sc = sorted((v for v in sc_map.values() if v['status'] == 'happened'), key=lambda x: x['id'])
    partly_sc = sorted((v for v in sc_map.values() if v['status'] == 'partly'), key=lambda x: x['id'])
    never_sc = sorted((v for v in sc_map.values() if v['status'] == 'never'), key=lambda x: x['id'])

    total_hd = sum(r.get('head_days', r.get('actors', 0) * r.get('days', 0)) for r in records)
    social = {}
    for key, label in SOCIAL_ITEMS:
        cnt = 0
        examples = []
        for r in records:
            ent = (r.get('social') or {}).get(key) or {}
            cnt += ent.get('count', 0)
            for ex in (ent.get('examples') or ()):
                if len(examples) < MAX_EXAMPLES:
                    examples.append(ex)
        social[key] = dict(
            label=label,
            count=cnt,
            per_hd=round(cnt / total_hd, 2) if total_hd > 0 else 0.0,
            examples=examples,
        )

    refusals_acc = defaultdict(Counter)
    for r in records:
        for k, reasons in (r.get('refusals') or {}).items():
            refusals_acc[k].update(reasons)
    merged_refusals = {
        k: dict(v.most_common(MAX_REASONS))
        for k, v in sorted(refusals_acc.items(), key=lambda kv: (-sum(kv[1].values()), kv[0]))[:MAX_REFUSAL_KEYS]
    }
    never_drive_keys = {k for items in (never['drives'].get('by_theme') or {}).values() for k in items}
    never['drives']['refusals'] = {k: merged_refusals[k] for k in sorted(never_drive_keys) if k in merged_refusals}

    return dict(
        format=2,
        joined=True,
        runs=runs,
        ticks=sum(r['ticks'] for r in runs),
        days=round(sum(r['days'] for r in runs), 2),
        actors=sum(r['actors'] for r in runs),
        probes_excluded=sum(r.get('probes_excluded', 0) for r in records),
        head_days=round(total_hd, 4),
        happened=merged_happened,
        social=social,
        refusals=merged_refusals,
        never=never,
        scenes=dict(
            eligible=len(sc_map),
            happened=happened_sc,
            partly=partly_sc,
            never=never_sc,
            excluded=(records[0].get('scenes') or {}).get('excluded', {}),
        ),
    )


def _top_failures(record, limit=15):
    rows = []
    for cat, label in (('intents', '意图'), ('actions', '动作'), ('presentation_semantics', '演出')):
        for k, v in (record['happened'].get(cat) or {}).items():
            bad = v['failed']
            total = max(v['done'] + v['failed'] + v['interrupted'], v['count'], 1)
            if bad > 0:
                rows.append((bad, round(bad / total * 100, 1), label, k, v))
    rows.sort(key=lambda r: (-r[0], -r[1], r[3]))
    return rows[:limit]


def _fmt_examples(examples, limit=2):
    out = []
    for ex in examples[:limit]:
        pos = ex.get('pos')
        pos_s = f'{pos[0]},{pos[1]},{pos[2]}' if pos else '?'
        rsn = f' {ex["reason"]}' if ex.get('reason') else ''
        out.append(f't={ex["tick"]}({ex["day"]}d) [{pos_s}] {ex["body"]}{rsn}')
    return '; '.join(out)


def _fmt_kv(d, limit=4):
    return ', '.join(f'{k}:{v}' for k, v in list(d.items())[:limit]) or '-'


def _fmt_hd(count, hd):
    return f'{count / hd:.2f}' if hd and hd > 0 else '-'


def render_md(record):
    """Short Chinese Markdown report of one record or joined records."""
    lines = []
    hd = record.get('head_days') or 0.0
    probes = record.get('probes_excluded') or 0
    if record.get('joined'):
        lines.append(f'# 生活区多场汇总（{len(record["runs"])} 场，共 {record["days"]} 天，活跃 {hd:.2f} 头·天，排除探针 {probes}）')
        lines.append('')
        for r in record['runs']:
            lines.append(f'- {r["scene"] or r["source"]}：run={r["run"] or "-"}，{r["days"]} 天，个体 {r["actors"]}')
    else:
        lines.append(f'# 生活区运行记录：{record.get("scene") or record.get("source") or "run"}')
        lines.append('')
        lines.append(f'- 运行时长：{record["days"]} 天（{record["ticks"]} ticks，t={record["start_tick"]}..{record["end_tick"]}）')
        lines.append(f'- 个体：{record["actors"]} 只真实个体（活跃 {hd:.2f} 头·天，排除探针 {probes}；物种：{_fmt_kv(record["species"], 10)}；年龄：{_fmt_kv(record["ages"], 6)}）')
    h = record['happened']
    nv = record['never']
    sc = record['scenes']
    lines.append('')
    lines.append('## 1. 触发概览')
    lines.append('')
    lines.append('| 类别 | 已触发 | 从未触发（可自然发生） | 目录下总计 |')
    lines.append('| --- | ---: | ---: | ---: |')
    lines.append(f'| 意图/行为 | {len(h["intents"])}（驱动选择 {len(h["drives"])}） | {nv["drives"]["never_count"]} | {nv["drives"]["catalogue_size"]} |')
    lines.append(f'| 动作 | {len(h["actions"])} | - | - |')
    lines.append(f'| 动作片段 | {len(h["clips"])} | {nv["clips"]["never_count"]} | {nv["clips"]["catalogue_size"]} |')
    lines.append(f'| 表情 | {len(h["faces"])} | - | - |')
    lines.append(f'| 演出语义/行 | {len(h["presentation_semantics"])} / {len(h["presentation_rows"])} | {nv["presentations"]["never_count"]} | {nv["presentations"]["catalogue_size"]} |')
    speech_never = '-' if nv['speech_events'].get('logged') is False else str(nv['speech_events']['never_count'])
    lines.append(f'| 台词话题/句 | {len(h["speech_events"])} / {len(h["speech_lines"])} | {speech_never} | {nv["speech_events"]["catalogue_size"]} |')
    lines.append(f'| 博物馆自然场景 | 发生 {len(sc["happened"])} / 部分 {len(sc["partly"])} | {len(sc["never"])} | {sc["eligible"]} |')

    fails = _top_failures(record)
    lines.append('')
    lines.append('## 2. 最常失败')
    lines.append('')
    if fails:
        lines.append('| 类型 | 名称 | 失败 | 失败/头·天 | 失败率 | 常见原因 | 样例 |')
        lines.append('| --- | --- | ---: | ---: | ---: | --- | --- |')
        for bad, pct, label, k, v in fails:
            fr = v.get('fail_reasons') or {}
            lines.append(f'| {label} | `{k}` | {bad} | {_fmt_hd(bad, hd)} | {pct}% | {_fmt_kv(fr, 3)} | {_fmt_examples(v["examples"], 1)} |')
    else:
        lines.append('- 未记录到失败。')

    for title, cat, limit in (('意图', 'intents', 20), ('动作', 'actions', 20), ('动作片段（前20）', 'clips', 20),
                              ('表情（前20）', 'faces', 20), ('演出语义（前20）', 'presentation_semantics', 20),
                              ('台词话题（前20）', 'speech_events', 20)):
        items = sorted(h[cat].items(), key=lambda kv: (-kv[1]['count'], kv[0]))[:limit]
        lines.append('')
        lines.append(f'## 3.{title}（共 {len(h[cat])}）')
        lines.append('')
        if not items:
            lines.append('- 无记录（旧日志可能未开启对应输出）。')
            continue
        lines.append('| 名称 | 次数 | 次/头·天 | 成/败/断 | 物种 | 年龄 | 首次 | 样例 |')
        lines.append('| --- | ---: | ---: | --- | --- | --- | ---: | --- |')
        for k, v in items:
            lines.append(
                f'| `{k}` | {v["count"]} | {_fmt_hd(v["count"], hd)} | {v["done"]}/{v["failed"]}/{v["interrupted"]} | '
                f'{_fmt_kv(v["species"], 3)} | {_fmt_kv(v["ages"], 3)} | {v["first_tick"]} | {_fmt_examples(v["examples"], 1)} |'
            )

    lines.append('')
    lines.append('## 4. 从未触发（按主题，已排除非野生项）')
    lines.append('')
    for label, key in (('驱动/目标', 'drives'), ('演出语义', 'presentations'), ('动作片段', 'clips'), ('台词话题', 'speech_events')):
        sec = nv[key]
        if key == 'speech_events' and sec.get('logged') is False:
            lines.append(f'### {label}（未记录 / {sec["catalogue_size"]}）')
            lines.append('- 本次日志未输出 `[speech] line`（旧版 light 模式），不统计未触发话题。')
        else:
            lines.append(f'### {label}（{sec["never_count"]} / {sec["catalogue_size"]}）')
            if sec['by_theme']:
                ref_map = sec.get('refusals') or {}
                for theme, items in sorted(sec['by_theme'].items(), key=lambda kv: (-len(kv[1]), kv[0])):
                    def _fmt_item(x):
                        if x in ref_map:
                            total = sum(ref_map[x].values())
                            return f'`{x}`(拒{total}:{_fmt_kv(ref_map[x], 2)})'
                        return f'`{x}`'
                    shown = ', '.join(_fmt_item(x) for x in items[:8])
                    more = f' 等共 {len(items)} 项' if len(items) > 8 else f'（{len(items)}）'
                    lines.append(f'- **{theme}**：{shown}{more}')
            else:
                lines.append('- 全部可自然触发项均已出现。')
        if sec['excluded']:
            lines.append('- 已排除：' + '；'.join(f'{k}（{v}）' for k, v in sec['excluded'].items()))
        lines.append('')

    refs = record.get('refusals') or {}
    if refs:
        lines.append('### 高频拒绝（前15）')
        for k, reasons in list(refs.items())[:15]:
            lines.append(f'- `{k}`：{sum(reasons.values())} 次（{_fmt_kv(reasons, 3)}）')
        lines.append('')

    lines.append('## 5. 博物馆自然场景')
    lines.append('')
    lines.append(f'- 已排除：' + '；'.join(f'{k}（{v}）' for k, v in (sc.get('excluded') or {}).items()))
    lines.append(f'- **已完整发生（{len(sc["happened"])}）**：')
    for s in sc['happened'][:30]:
        ex = s['examples'][0] if s.get('examples') else {}
        where = f't={ex.get("tick")}({ex.get("day")}d) {ex.get("pos")} {ex.get("body")}' if ex else ','.join(s.get('happened_in', ()))
        note = '（仅1步期望）' if s.get('total_steps') == 1 else ''
        lines.append(f'  - `{s["id"]}` {s["number"]} {s["title"]}{note}：{where}')
    if len(sc['happened']) > 30:
        lines.append(f'  - ……共 {len(sc["happened"])} 项（详单见 JSON）')
    lines.append(f'- **部分发生（{len(sc["partly"])}）**：')
    for s in sc['partly'][:25]:
        if 'matched' in s:
            lines.append(f'  - `{s["id"]}` {s["number"]} {s["title"]}：已命中 {len(s["matched"])}/{s["total_steps"]}（缺 {s["missing"]}）')
        else:
            lines.append(f'  - `{s["id"]}` {s["number"]} {s["title"]}：{", ".join(s.get("partly_in", ()))}')
    if len(sc['partly']) > 25:
        lines.append(f'  - ……共 {len(sc["partly"])} 项（详单见 JSON）')
    lines.append(f'- **从未发生（{len(sc["never"])}）**：' + ', '.join(f'`{s["id"]}`' for s in sc['never'][:40])
                 + (f' 等共 {len(sc["never"])} 项' if len(sc['never']) > 40 else ''))
    lines.append('')
    lines.append(f'## 6. 社交生活（按活跃 {hd:.2f} 头·天折算，不含探针与自食）')
    lines.append('')
    soc = record.get('social') or {}
    lines.append('| 项目 | 次数 | 次/头·天 | 样例 |')
    lines.append('| --- | ---: | ---: | --- |')
    for key, label in SOCIAL_ITEMS:
        ent = soc.get(key) or {}
        cnt = ent.get('count', 0)
        lines.append(f'| {label} (`{key}`) | {cnt} | {_fmt_hd(cnt, hd)} | {_fmt_examples(ent.get("examples") or (), 1)} |')
    lines.append('')
    return '\n'.join(lines)


def summary_line(record):
    h = record['happened']
    nv = record['never']
    sc = record['scenes']
    top_fail = _top_failures(record, 3)
    fail_s = ', '.join(f'{k}:{bad}' for bad, _, _, k, _ in top_fail) or 'none'
    return (f'hd={record.get("head_days", 0):.2f} probes={record.get("probes_excluded", 0)} '
            f'intents={len(h["intents"])} drives={len(h["drives"])} actions={len(h["actions"])} '
            f'clips={len(h["clips"])} faces={len(h["faces"])} pres={len(h["presentation_semantics"])} '
            f'speech={len(h["speech_events"])}/{len(h["speech_lines"])} '
            f'never(d/p/c/s)={nv["drives"]["never_count"]}/{nv["presentations"]["never_count"]}/{nv["clips"]["never_count"]}/{nv["speech_events"]["never_count"]} '
            f'scenes={len(sc["happened"])}h/{len(sc["partly"])}p/{len(sc["never"])}n top_fail=[{fail_s}]')


def record_of(path, scene_id=None, run_index=None, idle_limit=life_census.IDLE_LIMIT, catalogues=None):
    """Single-pass census + record from a log file."""
    rec = Recorder(catalogues=catalogues)
    raw = life_census.read(path, idle_limit=idle_limit, observer=rec)
    census = life_census.build(raw)
    if scene_id is None:
        m = re.match(r'^(.+?)-(\d+)$', Path(path).stem)
        if m:
            scene_id, run_index = m[1], run_index or int(m[2])
    record = rec.build(raw, scene_id=scene_id, run_index=run_index, source_log=path)
    return census, record


def _load_or_record(path, catalogues=None):
    p = Path(path)
    if p.suffix.lower() == '.json':
        return json.loads(p.read_text(encoding='utf-8'))
    _, rec = record_of(p, catalogues=catalogues)
    return rec


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('inputs', type=Path, nargs='+', help='a smoke log (or record.json/logs with --join)')
    parser.add_argument('--join', action='store_true', help='summarize several record.json or old log files together')
    parser.add_argument('--scene', help='override scene id')
    parser.add_argument('--run', type=int, help='override run index')
    parser.add_argument('--json', type=Path, dest='out_json')
    parser.add_argument('--md', type=Path, dest='out_md')
    parser.add_argument('--out-json', type=Path, dest='join_json')
    parser.add_argument('--out-md', type=Path, dest='join_md')
    parser.add_argument('--quiet', action='store_true')
    args = parser.parse_args()

    t0 = time.monotonic()
    out_json = args.out_json or args.join_json
    out_md = args.out_md or args.join_md
    if args.join:
        cats = get_catalogues()
        recs = [_load_or_record(p, catalogues=cats) for p in args.inputs]
        record = join_records(recs)
    else:
        _, record = record_of(args.inputs[0], scene_id=args.scene, run_index=args.run)

    if out_json:
        out_json.parent.mkdir(parents=True, exist_ok=True)
        out_json.write_text(json.dumps(record, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    md = render_md(record)
    if out_md:
        out_md.parent.mkdir(parents=True, exist_ok=True)
        out_md.write_text(md, encoding='utf-8')
    if not args.quiet:
        print(f'{summary_line(record)} ({time.monotonic() - t0:.2f}s)')


if __name__ == '__main__':
    main()
