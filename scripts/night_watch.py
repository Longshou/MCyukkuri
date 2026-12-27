#!/usr/bin/env python
"""One command that watches over all museum smoke scenes (and event_matrix.py when present).

Usage:
    <py> scripts/night_watch.py [--worktree PATH] [--compare BASE_COMMIT] [--seeds N] [--seed-base S]
                                [--max-slots N] [--scenes S1 S2 ...] [--include-opt-in]
                                [--skip-matrix] [--matrix-preset smoke|full] [--matrix-shards N]
                                [--known PATH] [--store DIR] [--out DIR] [--report-only]
                                [--dry-run] [--no-colour]

Runs all smoke scenes in balanced parallel batches on the shared warm Colab highmem pool, never
holding more than about half of the pool's slots (default dynamic cap from colab-pool/state.json).
Also runs `scripts/event_matrix.py` in parallel when the target worktree contains it.

Every returned `behaviour.json`, `checks.json`, and `fingerprint.json` is stored under
`<store>/<commit>/` (resumable: rerunning skips finished `(scene, seed)` pairs and merges
fingerprints from the coordinator process only, avoiding concurrent write races in
`fingerprints/<commit>.json`).

Outputs:
    <out>/report.json  -- structured report for agents
    <out>/report.html  -- plain-Chinese page for humans (empty sections when nothing is wrong)

Report-only: exits 0 on a completed watch run (exit 1 on bad args / invalid worktree / fatal error).
"""
import argparse
from collections import Counter, defaultdict
from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait
from html import escape
import json
import math
from pathlib import Path
import re
import shutil
import subprocess
import sys
import threading
import time

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import behaviour_diff as bd
import behaviour_rules as br
import colab_pool as pool
import headless_server as server

DEFAULT_STORE = server.COMMON / '.local/smoke/night-watch'
DEFAULT_KNOWN = SCRIPTS / 'behaviour_known_hits.json'
DEFAULT_SEED_BASE = 2026122601
PYTHON_EXE = sys.executable

# Batch packing tuned for Colab highmem (~65-100 TPS effective) and 1800s remote job timeout.
SOLO_TICK_THRESHOLD = 16000
BATCH_MAX_TICKS = 30000
BATCH_MAX_SCENES = 22

SEV_ORDER = {'high': 0, 'med': 1, 'low': 2, 'hint': 3}
SEV_ZH = {'high': '严重', 'med': '中等', 'low': '轻微', 'hint': '提示'}

RULE_ZH = {
    'face_clip_mismatch': '表情与动作矛盾',
    'false_speech_claim': '台词说的和看到的不符',
    'wrong_occasion_line': '场合与台词/表情不搭',
    'sleep_danger_anomaly': '危险或防备时异常睡觉',
    'bad_context_bout_or_leisure': '不该玩闹/相扑的时机',
    'unreacted_strong_event': '受到强烈刺激却没反应',
    'strong_reaction_no_cause': '突然强烈反应但没看到原因',
    'disproportionate_feeling': '情绪过重或跳变太突兀',
    'goal_oscillation': '两个念头原地来回切',
    'pushing_occupied_target': '原地撞阻挡走不通',
    'floating_body': '身体悬空不动',
    'clip_bounce': '两个动作来回抽搐',
    'repeated_remark': '短时间内反复说同一句',
    'frozen_face': '醒着很久一直僵着同一张脸',
    'silent_strong_scene': '大事件全程没说话',
    'excessive_speech_lost': '同一句台词反复被吞掉',
    'young_left_in_flight': '逃跑时把幼崽丢在原地',
    'newborn_far_from_parents': '新生儿独自离父母很远',
    'no_return_to_hurt_kin': '危险过去没人回看受伤亲人',
    'supine_drift': '躺着或睡着时在地上漂移',
    'ungrounded_puff_word': '喊了鼓气却没做鼓气动作',
    'pregnant_kin_abandoned': '怀孕亲人遇险被抛下',
    'sleeping_through_person': '陌生人在旁边动静大却继续睡',
    'no_reaction_to_person': '人就在身边却毫无反应',
    'fate_fail': '意外死亡/溺水/摔伤/卡墙/饿死',
    'stuck_loop': '动作或请求卡在原地重复',
    'stutter_rub': '停停走走/原地来回蹭',
    'motion_jump': '画面单帧瞬移',
    'orphan_unsafe': '幼崽没人看护处于危险',
    'face_clip_churn': '表情或动作反复闪跳',
    'moments_authoring': '演出表配对异常',
}

SPECIES_ZH = {
    'reimu': '灵梦', 'marisa': '魔理沙', 'alice': '爱丽丝', 'chen': '橙',
    'myon': '妖梦', 'patchouli': '帕秋莉', 'remilia': '蕾米莉亚',
    'flandre': '芙兰朵露', 'sakuya': '咲夜', 'cirno': '琪露诺',
    'suwako': '诹访子', 'sanae': '早苗', 'koishi': '恋恋',
    'satori': '觉', 'youmu': '妖梦', 'yuyuko': '幽幽子',
    'reimu_sparse': '秃灵梦', 'marisa_sparse': '秃魔理沙',
    'predator': '捕食种', 'marisa_black': '黑魔理沙', 'dos': '多斯',
}
STAGE_ZH = {
    'newborn': '新生儿', 'baby': '幼崽', 'young': '小油库里',
    'juvenile': '少年', 'adult': '成年', 'old': '年老',
}
FACE_ZH = {
    'open_smile': '张嘴笑', 'happy': '开心', 'smug': '得意', 'closed_smile': '闭眼笑',
    'laugh': '大笑', 'sparkle': '闪闪发亮', 'proud_beam': '骄傲笑',
    'confused_small': '小疑惑', 'teary': '含泪', 'teary_pant': '喘气含泪',
    'open_cry': '张嘴哭', 'blank_cry': '呆哭', 'afraid': '害怕', 'horrified': '惊恐',
    'look_down': '低头害怕', 'ashamed': '羞愧', 'sad': '难过', 'sukkiri_manic': '狂喜',
    'angry': '生气', 'angry_stare': '怒视', 'puff': '鼓气', 'snarl': '呲牙',
    'surprise': '惊讶', 'pursed': '抿嘴', 'dazed': '愣神', 'neutral': '平静', 'sleep': '睡觉',
}
CLIP_ZH = {
    'droop': '低垂', 'look_around': '张望', 'sing': '唱歌', 'song': '唱歌',
    'sumo_shove': '相扑推搡', 'sumo_ready': '相扑架势', 'lunge_ram': '冲撞',
    'bite': '咬人', 'rump_dance': '摇屁股舞', 'sleep': '睡觉', 'supine': '仰躺',
    'doze_off': '打瞌睡', 'idle': '待机', 'walk': '走路', 'run': '奔跑',
}
HTML_REGRESSED_LIMIT = 12
HTML_FIXED_LIMIT = 6
HTML_CHANGED_LIMIT = 5
HTML_GROWN_LIMIT = 10
HTML_SHRUNK_LIMIT = 5
OPEN_LINE_BUDGET = 25


def _git(repo, *args):
    return subprocess.check_output(['git', '-C', str(repo), *args], text=True, encoding='utf-8').strip()


def _write_json_atomic(path, payload):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + '.tmp')
    tmp.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    tmp.replace(path)


def load_known_hits(path):
    p = Path(path)
    if not p.is_file():
        return []
    doc = json.loads(p.read_text(encoding='utf-8'))
    entries = doc.get('entries', [])
    for e in entries:
        if not e.get('rule') or not e.get('reason'):
            raise ValueError(f'Invalid known-hit entry (needs rule + reason): {e}')
    return entries


def is_accepted(hit, known_entries):
    """Return matching accepted entry dict if `hit` is intentionally accepted, else None."""
    joined = ' | '.join(str(x) for x in hit.get('evidence', ())) + ' | ' + str(hit.get('call_site', ''))
    for entry in known_entries:
        if entry['rule'] != hit.get('rule'):
            continue
        sc = entry.get('scene')
        if sc and sc != '*' and sc != hit.get('win'):
            continue
        lbl = entry.get('actor_label')
        if lbl and lbl != hit.get('actor_label'):
            continue
        pat = entry.get('match')
        if pat and not re.search(pat, joined):
            continue
        return entry
    return None


def load_scene_titles(worktree):
    """Read `{scene_id: chinese_title}` from the target worktree's museum_scenarios."""
    scripts_dir = Path(worktree) / 'scripts'
    if not (scripts_dir / 'museum_scenarios.py').is_file():
        return {}
    probe = (
        'import json, sys; sys.dont_write_bytecode=True; sys.path.insert(0, sys.argv[1]); '
        'import museum_scenarios; '
        'print(json.dumps({s.id: s.title for s in museum_scenarios.S}, ensure_ascii=False))'
    )
    try:
        out = subprocess.check_output([PYTHON_EXE, '-c', probe, str(scripts_dir)],
                                      text=True, encoding='utf-8')
        return json.loads(out)
    except Exception:
        return {}


def list_smoke_scenes(worktree, include_opt_in=False, only=None):
    """Read `[(scene_id, ticks, opt_in)]` from the target worktree's museum_scenarios."""
    probe = (
        'import json, sys; sys.dont_write_bytecode=True; sys.path.insert(0, sys.argv[1]); '
        'import museum_scenarios; '
        'print(json.dumps([(s.id, int(s.smoke["ticks"]), bool(s.smoke.get("opt_in"))) '
        'for s in museum_scenarios.S if s.smoke is not None]))'
    )
    out = subprocess.check_output([PYTHON_EXE, '-c', probe, str(Path(worktree) / 'scripts')],
                                  text=True, encoding='utf-8')
    rows = json.loads(out)
    if only:
        wanted = set(only)
        unknown = wanted - {r[0] for r in rows}
        if unknown:
            raise ValueError('Unknown smoke scene(s): ' + ', '.join(sorted(unknown)))
        return [tuple(r) for r in rows if r[0] in wanted]
    if include_opt_in:
        return [tuple(r) for r in rows]
    return [tuple(r) for r in rows if not r[2]]


def pack_batches(scene_rows, max_ticks=BATCH_MAX_TICKS, max_scenes=BATCH_MAX_SCENES, solo_ticks=SOLO_TICK_THRESHOLD, priority_re=None):
    """Pack `(scene_id, ticks)` into balanced Colab smoke batches under remote timeout.

    When `priority_re` is given, matching scenes are packed into the earliest batches and
    the remaining scenes follow without a barrier.
    """
    if priority_re is not None:
        pat = re.compile(priority_re) if isinstance(priority_re, str) else priority_re
        prio = [r for r in scene_rows if pat.search(r[0])]
        rest = [r for r in scene_rows if not pat.search(r[0])]
        return (pack_batches(prio, max_ticks, max_scenes, solo_ticks)
                + pack_batches(rest, max_ticks, max_scenes, solo_ticks))
    solo = []
    regular = []
    for sid, ticks in scene_rows:
        if ticks >= solo_ticks:
            solo.append([(sid, ticks)])
        else:
            regular.append((sid, ticks))
    regular.sort(key=lambda x: (-x[1], x[0]))
    batches = []
    for sid, ticks in regular:
        placed = False
        for b in batches:
            b_ticks = sum(t for _, t in b)
            if len(b) < max_scenes and b_ticks + ticks <= max_ticks:
                b.append((sid, ticks))
                placed = True
                break
        if not placed:
            batches.append([(sid, ticks)])
    # Interleave solo long batches early so they don't become a lone straggler at the tail.
    result = sorted(solo, key=lambda b: -b[0][1]) + batches
    return [[sid for sid, _ in b] for b in result]


def pick_machine(machines, pending_by_machine=None, local_free=0):
    """Pick the allowed machine kind with the most currently free ready slots (ties prefer order given).
    ``local`` (this computer, see ``--local-slots``) takes a batch whenever one of its own slots is free."""
    if local_free > 0:
        return 'local'
    machines = [m for m in machines if m != 'local']
    if not machines:
        return 'auto'
    if len(machines) == 1:
        return machines[0]
    pending_by_machine = pending_by_machine or {}
    free = {m: 0 for m in machines}
    state_path = server.COMMON / '.local/colab-pool/state.json'
    if state_path.is_file():
        try:
            st = json.loads(state_path.read_text(encoding='utf-8'))
            sessions = st.get('sessions', {})
            active = st.get('active_jobs', {})
            ready_vms = Counter(s.get('kind') for s in sessions.values() if s.get('ready'))
            used_slots = Counter()
            for j in active.values():
                used_slots[j.get('kind')] += int(j.get('weight') or 1)
            for m in machines:
                cap = ready_vms.get(m, 0) * pool.DEFAULT_CAPS.get(m, 1)
                free[m] = cap - used_slots.get(m, 0) - pending_by_machine.get(m, 0)
        except Exception:
            pass
    # Prefer machines with positive free slots (cheaper/earlier in `machines` wins ties).
    pos = [m for m in machines if free.get(m, 0) > 0]
    if pos:
        return pos[0]
    return max(machines, key=lambda m: (free.get(m, 0), -machines.index(m)))


def dynamic_max_slots(explicit=None):
    """Compute polite slot cap: at most about half of the Colab highmem pool slots."""
    if explicit is not None:
        return max(1, int(explicit))
    state_path = server.COMMON / '.local/colab-pool/state.json'
    cap_per_vm = pool.DEFAULT_CAPS.get('highmem', 3)
    max_vms = pool.DEFAULT_MAX_VMS.get('highmem', 4)
    if state_path.is_file():
        try:
            st = json.loads(state_path.read_text(encoding='utf-8'))
            sessions = st.get('sessions', {})
            live_hm = sum(1 for s in sessions.values() if s.get('kind') == 'highmem' and s.get('ready'))
            # Use at least 2 VMs as reference so a cold/starting pool still allows 3 parallel batches,
            # while never holding more than half of the live (or max) highmem slots.
            ref_vms = max(2, min(max_vms, live_hm)) if live_hm > 0 else 2
            total_slots = ref_vms * cap_per_vm
            return max(1, total_slots // 2)
        except Exception:
            pass
    return max(1, (2 * cap_per_vm) // 2)


def seed_for(seed_base, seed_idx):
    return int(seed_base) + int(seed_idx)


def rerun_smoke_cmd(worktree, scene_id, seed):
    py = 'python' if ' ' in PYTHON_EXE else PYTHON_EXE
    return subprocess.list2cmdline([py, 'scripts/colab_smoke.py', '--worktree', str(worktree), '--seed', str(seed), scene_id])


def short_rerun_cmd(scene_id, seed):
    return f'python scripts/colab_smoke.py --seed {seed or DEFAULT_SEED_BASE} {scene_id}'


def _actor_zh(label):
    if not label:
        return '油库里'
    if '/' not in label:
        return SPECIES_ZH.get(label, label)
    sp, st = label.split('/', 1)
    sp_zh = SPECIES_ZH.get(sp, sp)
    st_zh = STAGE_ZH.get(st, st)
    return f'{sp_zh}（{st_zh}）'


def _hit_sentence_zh(g):
    """One short, plain-Chinese sentence telling a player what they see on screen."""
    rule = g.get('rule', '')
    ev0 = str((g.get('evidence') or ('',))[0])
    who = _actor_zh(g.get('actor_label', ''))
    if rule == 'face_clip_mismatch':
        mf = re.search(r'face=([a-z0-9_]+)', ev0)
        mc = re.search(r'clip=([a-z0-9_]+)', ev0)
        md = re.search(r'during\s+(grief|terror|parting|rage)(?:\.([a-z]+))?', ev0)
        if mf and mc:
            fz = FACE_ZH.get(mf[1], mf[1])
            cz = CLIP_ZH.get(mc[1], mc[1])
            return f'{who}摆出“{fz}”的脸，却在做“{cz}”动作'
        if mf and md:
            mood_zh = {'grief': '悲伤', 'terror': '恐惧', 'parting': '离别', 'rage': '愤怒'}.get(md[1], md[1])
            fz = FACE_ZH.get(mf[1], mf[1])
            return f'{who}正处于{mood_zh}情绪，却摆出“{fz}”的脸'
        return f'{who}的表情和动作打架'
    if rule == 'false_speech_claim':
        if 'shaken_check' in ev0:
            return f'{who}还看得到/刚遇到人，却问“走了吗”'
        if 'count_children' in ev0:
            return f'{who}嘴上数的孩子比活着的还多'
        return f'{who}没收到东西或照顾就道了谢'
    if rule == 'wrong_occasion_line':
        if 'stench' in ev0:
            return f'{who}在吃腐肉时还说“好臭”'
        if 'everyday' in ev0:
            return f'{who}正受惊或难过，却说了平时闲聊的话'
        if 'loser' in ev0:
            return f'{who}比试输了被推走，却摆出一脸生气'
        if 'winner' in ev0:
            return f'{who}比试赢了，却一脸害怕或伤心'
        return f'{who}说话或表情和当前场合不搭'
    if rule == 'sleep_danger_anomaly':
        if 'KEEP_OFF' in ev0:
            return f'{who}正防备眼前的人，却直接睡着了'
        if 'sleep bounce' in ev0:
            return f'{who}精力还很足，刚醒就又立刻睡下'
        if 'woken by damage' in ev0:
            return f'{who}挨打醒来没先愣神，直接发火或开心'
        if 'while sleeping' in ev0:
            return f'{who}睡着挨打了却没醒'
        return f'{who}刚受惊或挨打，转眼就又睡着了'
    if rule == 'bad_context_bout_or_leisure':
        if 'mates entered SUMO' in ev0:
            return f'{who}和伴侣玩起了相扑'
        if 'KEEP_OFF' in ev0:
            return f'{who}正防备眼前的人，却开始玩耍/相扑'
        if 'newborn/postpartum' in ev0:
            return f'{who}刚生完孩子就去玩相扑'
        return f'{who}正难过、受惊或刚挨打，却去玩闹/唱歌/晒太阳'
    if rule == 'unreacted_strong_event':
        return f'{who}遇到挨打或亲人出事，却一点反应没有'
    if rule == 'strong_reaction_no_cause':
        return f'{who}突然大惊或大哭，周围没看到原因'
    if rule == 'disproportionate_feeling':
        return f'{who}因为小事或刚分开一会就大哭，或表情骤变'
    if rule == 'goal_oscillation':
        return f'{who}在两个念头之间原地来回切换'
    if rule == 'pushing_occupied_target':
        return f'{who}在同一位置反复撞到阻挡走不通'
    if rule == 'floating_body':
        return f'{who}身体悬在空中不动'
    if rule == 'clip_bounce':
        return f'{who}在两个动作之间来回抽搐'
    if rule == 'repeated_remark':
        return f'{who}短时间内反复说同一句话'
    if rule == 'frozen_face':
        return f'{who}醒着很久一直僵着同一张脸'
    if rule == 'silent_strong_scene':
        return '大事件全程没有油库里说话'
    if rule == 'excessive_speech_lost':
        return f'{who}想说的话被反复吞掉了'
    if rule == 'young_left_in_flight':
        return f'{who}逃跑时把幼崽丢在原地'
    if rule == 'newborn_far_from_parents':
        return f'{who}刚出生却独自离父母很远'
    if rule == 'no_return_to_hurt_kin':
        return f'{who}挨打受伤后，危险过去了也没家人回来看'
    if rule == 'supine_drift':
        return f'{who}躺着或睡着时在地上漂移'
    if rule == 'ungrounded_puff_word':
        return f'{who}喊了“鼓起来”，身体却没做鼓气动作'
    if rule == 'pregnant_kin_abandoned':
        return f'怀孕或分娩中的{who}遇险，旁边家人抛下了它'
    if rule == 'no_reaction_to_person':
        return f'人就在眼前待了一会，{who}毫无反应'
    if rule == 'sleeping_through_person':
        return f'陌生人在旁边挥动或快走，{who}继续睡'
    if rule == 'fate_fail':
        for key, zh in (('soaking', '泡水过久掉血'), ('drown', '意外溺水掉血'),
                        ('fall', '摔伤掉血'), ('inWall', '卡墙掉血'),
                        ('starv', '饿伤或饿死'), ('death', '意外死亡')):
            if key in ev0:
                return f'{who}{zh}'
        return f'{who}发生意外伤害或死循环'
    if rule == 'stuck_loop':
        return f'{who}的动作或请求卡在原地重复'
    if rule == 'stutter_rub':
        return f'{who}停停走走、原地来回蹭没进展'
    if rule == 'motion_jump':
        return f'{who}在画面里突然瞬移了一下'
    if rule == 'orphan_unsafe':
        return f'{who}没人看护、处在危险位置'
    if rule == 'face_clip_churn':
        return f'{who}的表情或动作反复闪跳'
    return f'{who}：{RULE_ZH.get(rule, rule)}'


def _floor_sentence_zh(f):
    txt = f'{f.get("reason", "")} {f.get("text", "")}'
    for key, zh in (('soaking', '泡水过久掉血'), ('drown', '意外溺水'),
                    ('fall', '摔伤'), ('inWall', '卡进墙里'),
                    ('starv', '饿死/饿伤'), ('death', '意外死亡'),
                    ('orphan', '幼崽无人看护处于危险'), ('spawn', '异常出生'),
                    ('400', '同一拒绝重复 400 次')):
        if key in txt.lower():
            return f'发生{zh}'
    return f'触发底线失败（{f.get("reason", "未知")}）'


def _clean_fail_token(text):
    """Strip regex wrappers, log prefixes, and UUIDs from a smoke check message."""
    s = re.sub(r'\[[^\]]*Server thread/INFO\][^:]*:\s*', '', text)
    s = re.sub(r'\[[0-9a-f-]{36}\]', '', s)
    s = re.sub(r'\buuid=[0-9a-f-]{8,}\b', '', s)
    s = re.sub(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}', '', s)
    s = re.sub(r'\\[bdsSwWnrt()+*?\[\]{}|^$.]', ' ', s)
    s = s.replace('\\', ' ')
    return re.sub(r'\s+', ' ', s).strip()


def _scene_fail_sentence_zh(problems, reasons=()):
    """One short plain-Chinese sentence telling a player what failed in a scene."""
    raw = str((problems or reasons or ('',))[0]).strip()
    if not raw:
        return '未通过场景检查'
    low = raw.lower()
    if raw.startswith('fate ') or 'death settled' in low:
        return _floor_sentence_zh({'reason': raw, 'text': raw})
    if 'missing /' in low:
        m_tag = re.search(r'\[([a-z-]+)\\?\]', raw)
        m_id = re.search(r'\b(?:beat|id|event|card|rule|route|line|action)=([A-Za-z0-9_.:-]+)', raw)
        if m_id:
            return f'没出现预期的“{m_id[1]}”过程'
        if m_tag:
            key = m_tag[1]
            tag_zh = {
                'family': '亲人/育儿', 'aquatic': '水上/航行', 'choreo': '演出',
                'intent': '意图', 'kin': '护亲', 'rules': '规矩', 'temperature': '冷暖',
                'carrier': '提笼', 'interaction': '互动', 'incident': '遇险',
                'punishment': '管教', 'meal': '进食', 'sleep': '睡觉', 'social': '社交',
                'treasure': '抢宝', 'wild-event': '野外事件', 'habitat': '筑巢选址',
                'pet': '宠物', 'speech': '台词', 'emotion': '情绪', 'approach': '接近',
            }.get(key, key)
            return f'缺少预期的{tag_zh}环节'
        return '缺少预期的演出或事件'
    if raw.startswith('forbidden '):
        if 'grief' in low:
            return '出现了不该出现的悲伤反应'
        if 'route stalled' in low or 'session ended' in low:
            return '走去设施途中卡住中断'
        if 'death' in low or 'drown' in low:
            return '出现了意外死亡或溺水'
        return '出现了不该发生的行为'
    known = (
        ('courtship acceptance started', '没有开始求偶接受'),
        ('expected the reunion once, found', '团聚判定重复触发'),
        ('did not sleep inside the nest', '亲油没有睡进窝里'),
        ('searched for a young that was with its mother', '孩子在母油身边，父油却仍四处找'),
        ('must show the run clip', '受袭后没播逃跑动作并拉开距离'),
        ('did not steer the baby after it landed', '幼崽落地后逃跑没被引导'),
        ('dirt snub missing', '脏了的油库里旁边有同伴却没被嫌弃'),
        ('did not approach and try this hook', '亲油没上前尝试救下挂钩上的亲人'),
        ('showed pursed', '跳舞时脸上闪出“抿嘴”'),
        ('out of sight grieved', '没看见死亡却开始悲伤'),
        ('never froze stiff', '受冻后一直没僵硬'),
        ('surface route was reported unavailable', '地面寻路报错找不到路线'),
        ('departure must settle once', '出航点名重复触发'),
        ('stalled', '途中卡住没走到目标'),
        ('ate ', '提前吃掉了预留的食物'),
    )
    for needle, zh in known:
        if needle in low:
            return zh
    cleaned = _clean_fail_token(raw)
    if re.search(r'[\u4e00-\u9fff]', cleaned):
        return cleaned[:50]
    return f'未通过检查：{cleaned[:40]}' if cleaned else '未通过场景检查'


def _load_scene_outcomes(run_dir):
    """Read `{scene: {seed_tag: {passed, seed, problems, reasons}}}` from `runs/*/*.result.json`."""
    outcomes = defaultdict(dict)
    runs_root = Path(run_dir) / 'runs'
    if not runs_root.is_dir():
        return outcomes
    for seed_dir in sorted(runs_root.iterdir()):
        if not seed_dir.is_dir():
            continue
        stag = seed_dir.name
        for res_path in sorted(seed_dir.glob('*.result.json')):
            sid = res_path.name.removesuffix('.result.json')
            try:
                res = json.loads(res_path.read_text(encoding='utf-8'))
            except Exception:
                continue
            outcomes[sid][stag] = dict(
                passed=bool(res.get('passed')),
                seed=res.get('seed'),
                problems=list(res.get('problems') or ()),
                reasons=list(res.get('reasons') or ()),
            )
    return outcomes


def _poisson_noise_margin(expected_count, empirical=0):
    """Plain seed-variance margin: max(3, ceil(2*sqrt(max(base, 1))), empirical same-version delta)."""
    return max(3, math.ceil(2.0 * math.sqrt(max(float(expected_count), 1.0))), int(empirical or 0))


def _empirical_rule_noise(base_hits, base_outcomes):
    """Compute max |count(s2) - count(s1)| per rule on baseline scenes that ran >=2 seeds."""
    multi_scenes = {s for s, sd in base_outcomes.items() if len(sd) >= 2}
    if not multi_scenes:
        return {}
    per_rs = defaultdict(Counter)
    for h in base_hits:
        sc = h.get('win', '')
        if sc in multi_scenes:
            per_rs[(h.get('rule', ''), sc)][h.get('seed_tag', 's1')] += 1
    noise = Counter()
    for (rule, _sc), by_seed in per_rs.items():
        vals = list(by_seed.values())
        if len(vals) == 1:
            diff = vals[0]
        else:
            diff = max(vals) - min(vals)
        if diff > noise[rule]:
            noise[rule] = diff
    return dict(noise)


def _run_dir(store, commit):
    return Path(store) / commit


def _scene_files(run_dir, seed_tag, scene_id):
    base = run_dir / 'runs' / seed_tag
    return {
        'result': base / f'{scene_id}.result.json',
        'behaviour': base / f'{scene_id}.behaviour.json',
        'checks': base / f'{scene_id}.checks.json',
        'fingerprint': base / f'{scene_id}.fingerprint.json',
    }


def _scene_done(run_dir, seed_tag, scene_id):
    files = _scene_files(run_dir, seed_tag, scene_id)
    return files['result'].is_file() and files['behaviour'].is_file()


def _load_latest_colab_dir(stdout_text):
    m = re.search(r'Colab output saved to (.+?)\s*$', stdout_text, re.M)
    return Path(m[1].strip()) if m else None


def _load_local_results(stdout_text):
    m = re.search(r'Results written to (.+?)\s*$', stdout_text, re.M)
    return Path(m[1].strip()) if m else None


def _run_smoke_batch(worktree, run_dir, batch_id, seed_tag, seed, scenes, log_lock, machine='auto', local_slots=0):
    batch_dir = run_dir / 'batches' / batch_id
    batch_dir.mkdir(parents=True, exist_ok=True)
    local = machine == 'local'
    cmd = [
        PYTHON_EXE, str(SCRIPTS / ('smoke_museum.py' if local else 'colab_smoke.py')),
        '--worktree', str(worktree),
        *(('--slots', str(local_slots)) if local else ('--machine', str(machine))),
        '--seed', str(seed),
        '--repeat', '1',
        *scenes,
    ]
    t0 = time.monotonic()
    with log_lock:
        print(f'[night_watch] START {batch_id} machine={machine} seed={seed} scenes={len(scenes)}: {" ".join(scenes[:4])}{"..." if len(scenes) > 4 else ""}', flush=True)
    proc = subprocess.run(cmd, cwd=str(worktree), capture_output=True, text=True, encoding='utf-8', errors='replace')
    wall_s = round(time.monotonic() - t0, 1)
    combined = (proc.stdout or '') + ('\n--- STDERR ---\n' + proc.stderr if proc.stderr else '')
    (batch_dir / 'stdout.txt').write_text(combined, encoding='utf-8')

    colab_dir = None if local else _load_latest_colab_dir(proc.stdout or '')
    results_file = _load_local_results(proc.stdout or '') if local else colab_dir and colab_dir / 'results.json'
    saved_scenes = []
    missing_scenes = list(scenes)
    aborted = None
    if results_file and results_file.is_file():
        res_doc = json.loads(results_file.read_text(encoding='utf-8'))
        aborted = res_doc.get('aborted')
        by_scene = {r['scene']: r for r in res_doc.get('runs', ())}
        missing_scenes = []
        for sid in scenes:
            run_entry = by_scene.get(sid)
            if not run_entry:
                missing_scenes.append(sid)
                continue
            idx = run_entry.get('index', 1)
            dst = _scene_files(run_dir, seed_tag, sid)
            dst['result'].parent.mkdir(parents=True, exist_ok=True)
            # A local run keeps the three files beside each other; the Colab download prefixes them with scene and run.
            src_checks = Path(run_entry['observations']).parent if local else colab_dir / 'checks'
            prefix = '' if local else f'{sid}-{idx}.'
            beh_src = src_checks / f'{prefix}behaviour.json'
            chk_src = src_checks / f'{prefix}checks.json'
            fp_src = src_checks / f'{prefix}fingerprint.json'
            if beh_src.is_file():
                shutil.copy2(beh_src, dst['behaviour'])
            else:
                missing_scenes.append(sid)
                continue
            if chk_src.is_file():
                shutil.copy2(chk_src, dst['checks'])
            if fp_src.is_file():
                shutil.copy2(fp_src, dst['fingerprint'])
            enriched = dict(run_entry, colab_dir=str(colab_dir or src_checks), batch_id=batch_id, seed_tag=seed_tag)
            _write_json_atomic(dst['result'], enriched)
            saved_scenes.append(sid)

    summary = dict(
        batch_id=batch_id, seed_tag=seed_tag, seed=seed, scenes=scenes,
        exit_code=proc.returncode, wall_s=wall_s,
        colab_dir=str(colab_dir) if colab_dir else None,
        saved=saved_scenes, missing=missing_scenes, aborted=aborted,
        unavailable=('COLAB_UNAVAILABLE:' in combined),
    )
    _write_json_atomic(batch_dir / 'summary.json', summary)
    with log_lock:
        print(f'[night_watch] END   {batch_id} rc={proc.returncode} wall={wall_s}s saved={len(saved_scenes)}/{len(scenes)}'
              + (f' missing={len(missing_scenes)}' if missing_scenes else '')
              + (f' aborted={aborted}' if aborted else ''), flush=True)
    return summary


def _run_matrix_job(worktree, run_dir, preset, shards, seed, log_lock):
    script = Path(worktree) / 'scripts/event_matrix.py'
    if not script.is_file():
        return dict(ran=False, reason='event_matrix.py not present in worktree', cells=0)
    out_dir = run_dir / 'matrix'
    out_dir.mkdir(parents=True, exist_ok=True)
    cmd = [
        PYTHON_EXE, str(script),
        '--worktree', str(worktree),
        '--preset', preset,
        '--seed', str(seed),
        '--colab',
        '--shards', str(shards),
        '--out', str(out_dir),
    ]
    with log_lock:
        print(f'[night_watch] START event_matrix preset={preset} shards={shards} seed={seed}', flush=True)
    t0 = time.monotonic()
    proc = subprocess.run(cmd, cwd=str(worktree), capture_output=True, text=True, encoding='utf-8', errors='replace')
    wall_s = round(time.monotonic() - t0, 1)
    combined = (proc.stdout or '') + ('\n--- STDERR ---\n' + proc.stderr if proc.stderr else '')
    (out_dir / 'stdout.txt').write_text(combined, encoding='utf-8')
    res_path = out_dir / 'matrix_results.json'
    summary = dict(ran=res_path.is_file(), exit_code=proc.returncode, wall_s=wall_s, preset=preset,
                   shards=shards, out_dir=str(out_dir), results_path=str(res_path) if res_path.is_file() else None)
    if res_path.is_file():
        doc = json.loads(res_path.read_text(encoding='utf-8'))
        cells = doc.get('cells', [])
        counts = Counter(c.get('verdict', 'unknown') for c in cells)
        summary['cells'] = len(cells)
        summary['verdicts'] = dict(counts)
    else:
        summary['reason'] = f'event_matrix exited {proc.returncode} without writing matrix_results.json'
    with log_lock:
        print(f'[night_watch] END   event_matrix rc={proc.returncode} wall={wall_s}s ran={summary["ran"]}', flush=True)
    return summary


def collect_commit_artifacts(run_dir, commit, fp_store=bd.DEFAULT_STORE):
    """Aggregate all saved scene behaviour hits, floor failures, and fingerprints under `run_dir`."""
    hits = []
    floor_fails = []
    scene_runs = defaultdict(list)
    metrics_by_scene = defaultdict(list)
    fps = []
    runs_root = run_dir / 'runs'
    if runs_root.is_dir():
        for seed_dir in sorted(runs_root.iterdir()):
            if not seed_dir.is_dir():
                continue
            seed_tag = seed_dir.name
            for beh_path in sorted(seed_dir.glob('*.behaviour.json')):
                sid = beh_path.name.removesuffix('.behaviour.json')
                res_path = seed_dir / f'{sid}.result.json'
                fp_path = seed_dir / f'{sid}.fingerprint.json'
                res = json.loads(res_path.read_text(encoding='utf-8')) if res_path.is_file() else {}
                seed = res.get('seed')
                beh = json.loads(beh_path.read_text(encoding='utf-8'))
                if isinstance(beh.get('metrics'), dict):
                    metrics_by_scene[sid].append(beh['metrics'])
                for h in beh.get('hits', ()):
                    enriched = dict(h, seed=seed, seed_tag=seed_tag, win=h.get('win') or sid)
                    hits.append(enriched)
                for failure in res.get('failures', ()):
                    if isinstance(failure, list) and len(failure) >= 3 and failure[2] == 'FLOOR':
                        floor_fails.append(dict(
                            scene=sid, seed=seed, seed_tag=seed_tag,
                            reason=str(failure[0]), text=str(failure[1]),
                            call_site=_extract_call_from_text(str(failure[1])),
                        ))
                if fp_path.is_file():
                    fp_doc = json.loads(fp_path.read_text(encoding='utf-8'))
                    if 'scenes' in fp_doc:
                        for sc_runs in fp_doc['scenes'].values():
                            fps.extend(sc_runs)
                            scene_runs[sid].extend(sc_runs)
                    else:
                        fps.append(fp_doc)
                        scene_runs[sid].append(fp_doc)
                elif res:
                    scene_runs[sid].append({'scene': sid, 'seed': seed})
    # Record fingerprints centrally (single coordinator writer: zero race!).
    fp_path = None
    if fps:
        fp_path = bd.record_fingerprints(commit, fps, store=fp_store)
    all_metrics = [m for items in metrics_by_scene.values() for m in items]
    hits_doc = dict(
        schema=1, commit=commit,
        scenes_covered=sorted(scene_runs.keys()),
        total_runs=sum(len(v) for v in scene_runs.values()),
        hits=hits,
        floor_failures=floor_fails,
        metrics=br.merge_persistence_metrics(all_metrics) if all_metrics else None,
        metrics_by_scene={sid: br.merge_persistence_metrics(items) for sid, items in sorted(metrics_by_scene.items())},
    )
    _write_json_atomic(run_dir / 'hits.json', hits_doc)
    return hits_doc, fp_path


def _extract_call_from_text(text):
    m = re.search(r'\b([a-z][a-z0-9_]*/[A-Z][A-Za-z0-9_]*\.java:\d+)\b', text)
    return m[1] if m else ''


def _hit_signature(h):
    """Cross-seed, cross-commit signature grouping identical kinds of hit."""
    return (h.get('rule', ''), h.get('win', ''), h.get('actor_label') or '', _short_pattern(h))


def _short_pattern(h):
    ev = h.get('evidence', ())
    first = str(ev[0]) if ev else ''
    # Strip volatile ticks, UUIDs, exact floats, and coordinates so same bug merges across seeds/commits.
    s = re.sub(r'\bt=\d+\b', 't=N', first)
    s = re.sub(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}', 'U', s)
    s = re.sub(r'\b[0-9a-f]{8}\b', 'U', s)
    s = re.sub(r'-?\d+\.\d+', 'X', s)
    s = re.sub(r'\b\d+\b', 'N', s)
    return s[:80]


def _group_hits(hits, known_entries, worktree, include_hints=False, scene_titles=None):
    scene_titles = scene_titles or {}
    groups = {}
    accepted = []
    for h in hits:
        if not include_hints and h.get('tier') == 'hint':
            continue
        acc = is_accepted(h, known_entries)
        if acc is not None:
            accepted.append((h, acc['reason']))
            continue
        sig = _hit_signature(h)
        g = groups.get(sig)
        if g is None:
            sc = h.get('win', '')
            seed = h.get('seed') or DEFAULT_SEED_BASE
            g = dict(
                signature=list(sig),
                rule=h.get('rule', ''),
                rule_zh=RULE_ZH.get(h.get('rule', ''), h.get('rule', '')),
                severity=h.get('severity', 'med'),
                tier=h.get('tier', 'rule'),
                scene=sc,
                scene_title=scene_titles.get(sc, sc),
                actor_label=h.get('actor_label', ''),
                count=0,
                seeds=[],
                sample_tick=h.get('tick'),
                call_site=h.get('call_site', ''),
                evidence=list(h.get('evidence', ())),
                rerun=rerun_smoke_cmd(worktree, sc, seed),
                rerun_short=short_rerun_cmd(sc, seed),
            )
            g['sentence_zh'] = _hit_sentence_zh(g)
            groups[sig] = g
        g['count'] += 1
        if h.get('seed') is not None and h['seed'] not in g['seeds']:
            g['seeds'].append(h['seed'])
        if not g['call_site'] and h.get('call_site'):
            g['call_site'] = h['call_site']
        if SEV_ORDER.get(h.get('severity', 'med'), 9) < SEV_ORDER.get(g['severity'], 9):
            g['severity'] = h['severity']
    return groups, accepted


def _role_zh(token):
    base = token.split('#', 1)[0]
    if base.startswith('born:'):
        sp = base.split(':', 1)[1]
        return f'新生{SPECIES_ZH.get(sp, sp)}'
    return {
        'baby': '幼崽', 'father': '父油', 'mother': '母油', 'parent': '亲油',
        'child': '孩子', 'young': '小油库里', 'mate': '伴侣', 'crew': '船员',
    }.get(base, '有角色')


def _scene_change_zh(diff):
    text = diff.get('sentence', '').strip()
    if not text:
        return '表现有变化'
    parts = text.split(' ', 1)
    if len(parts) == 2 and re.fullmatch(r'[A-Za-z0-9_:#-]+', parts[0]):
        text = _role_zh(parts[0]) + parts[1]
    replacements = [
        ('now has ', '新增结局 '),
        ('no longer has ', '不再出现 '),
        ('gained performance ', '多了演出 '),
        ('lost performance ', '少了演出 '),
        ('performance sequence reordered', '演出顺序变了'),
        ('started saying ', '开始说 '),
        ('stopped saying ', '不再说 '),
        ('now ends intent ', '意图结局变为 '),
        ('no longer ends intent ', '意图不再这样结束 '),
        ('fate death', '意外死亡'),
        ('fate drown', '意外溺水'),
        ('fate fall', '摔伤'),
        ('face ', '表情 '),
        ('act ', '动作 '),
        (' share ', ' 占比 '),
        ('newly appeared', '新出现'),
        ('disappeared', '消失'),
        ('total_move ', '总移动 '),
        ('net_move ', '净位移 '),
    ]
    out = text
    for src, dst in replacements:
        out = out.replace(src, dst)
    for k, v in FACE_ZH.items():
        out = re.sub(rf'(?<=表情 ){re.escape(k)}\b', f'“{v}”', out)
    for k, v in CLIP_ZH.items():
        out = re.sub(rf'(?<=动作 ){re.escape(k)}\b', f'“{v}”', out)
    out = re.sub(r'\s*\(\+(\d+)\s+more\)', r'（另 \1 处）', out)
    # Trim overly long technical tails.
    out = re.sub(r'\s*\([0-9.]+%?\s*->\s*[0-9.]+%?\)', '', out)
    return out[:120]


def build_report(new_commit, new_worktree, new_run_dir, known_entries, base_commit=None,
                 store=DEFAULT_STORE, fp_store=bd.DEFAULT_STORE, skipped_info=None,
                 matrix_summary=None, moments_issues=None, include_hints=False, scene_titles=None):
    scene_titles = scene_titles if scene_titles is not None else load_scene_titles(new_worktree)
    new_hits_doc = json.loads((new_run_dir / 'hits.json').read_text(encoding='utf-8'))
    new_groups, accepted_new = _group_hits(new_hits_doc['hits'], known_entries, new_worktree,
                                           include_hints=include_hints, scene_titles=scene_titles)
    new_scenes = set(new_hits_doc.get('scenes_covered', ()))

    # Floor failures (filtered by accepted entries matching rule='fate_fail' or exact check name)
    floor_rows = []
    for ff in new_hits_doc.get('floor_failures', ()):
        fake = dict(rule='fate_fail', win=ff['scene'], actor_label='', evidence=[ff['reason'], ff['text']], call_site=ff['call_site'])
        if is_accepted(fake, known_entries) is not None:
            continue
        sc = ff['scene']
        seed = ff['seed'] or DEFAULT_SEED_BASE
        row = dict(
            scene=sc,
            scene_title=scene_titles.get(sc, sc),
            seed=ff['seed'],
            reason=ff['reason'],
            text=ff['text'],
            call_site=ff['call_site'],
            rerun=rerun_smoke_cmd(new_worktree, sc, seed),
            rerun_short=short_rerun_cmd(sc, seed),
        )
        row['sentence_zh'] = _floor_sentence_zh(row)
        floor_rows.append(row)
    floor_rows.sort(key=lambda r: (r['scene'], r['reason']))

    # Comparison against baseline commit (scene pass/fail + rule-level noise gate + hits + fingerprints)
    gone_hits = []
    same_hits = []
    resolved_floors = []
    changed_scenes = []
    regressed_scenes = []
    fixed_scenes = []
    new_fail_scenes = []
    both_fail_scenes = []
    rule_growth = {}
    grown_rules = set()
    shrunk_rules = set()
    likely_noise_hits = []
    common_fp_scenes = 0
    base_hits_loaded = False
    new_outcomes = _load_scene_outcomes(new_run_dir)
    if base_commit:
        base_dir = Path(store) / base_commit
        base_hits_path = base_dir / 'hits.json'
        base_outcomes = _load_scene_outcomes(base_dir)
        common_outcome_scenes = sorted(set(new_outcomes) & set(base_outcomes))
        for sc in common_outcome_scenes:
            b_tags = base_outcomes[sc]
            n_tags = new_outcomes[sc]
            b_pass = any(v['passed'] for v in b_tags.values())
            n_pass = all(v['passed'] for v in n_tags.values())
            n_any_pass = any(v['passed'] for v in n_tags.values())
            n_first = next(iter(n_tags.values()))
            b_first = next(iter(b_tags.values()))
            if b_pass and not n_pass:
                regressed_scenes.append(dict(
                    scene=sc,
                    scene_title=scene_titles.get(sc, sc),
                    seed=n_first.get('seed'),
                    sentence_zh=_scene_fail_sentence_zh(n_first.get('problems'), n_first.get('reasons')),
                    rerun_short=short_rerun_cmd(sc, n_first.get('seed')),
                    seeds_failed=sum(1 for v in n_tags.values() if not v['passed']),
                    seeds_total=len(n_tags),
                ))
            elif not b_pass and n_any_pass:
                fixed_scenes.append(dict(
                    scene=sc,
                    scene_title=scene_titles.get(sc, sc),
                    seed=n_first.get('seed'),
                    sentence_zh='已通过（基线未通过）',
                    was_zh=_scene_fail_sentence_zh(b_first.get('problems'), b_first.get('reasons')),
                    rerun_short=short_rerun_cmd(sc, n_first.get('seed')),
                ))
            elif not b_pass and not n_pass:
                both_fail_scenes.append(dict(
                    scene=sc,
                    scene_title=scene_titles.get(sc, sc),
                    seed=n_first.get('seed'),
                    sentence_zh=_scene_fail_sentence_zh(n_first.get('problems'), n_first.get('reasons')),
                    rerun_short=short_rerun_cmd(sc, n_first.get('seed')),
                ))
        for sc in sorted(set(new_outcomes) - set(base_outcomes)):
            n_tags = new_outcomes[sc]
            if not all(v['passed'] for v in n_tags.values()):
                n_first = next(iter(n_tags.values()))
                new_fail_scenes.append(dict(
                    scene=sc,
                    scene_title=scene_titles.get(sc, sc),
                    seed=n_first.get('seed'),
                    sentence_zh=_scene_fail_sentence_zh(n_first.get('problems'), n_first.get('reasons')),
                    rerun_short=short_rerun_cmd(sc, n_first.get('seed')),
                ))

        if base_hits_path.is_file():
            base_hits_loaded = True
            base_doc = json.loads(base_hits_path.read_text(encoding='utf-8'))
            # Only compare scenes that actually ran in BOTH commits (never falsely claim an unrun scene is fixed!).
            both_scenes = new_scenes & set(base_doc.get('scenes_covered', ()))
            base_filtered = [h for h in base_doc['hits'] if h.get('win') in both_scenes and (include_hints or h.get('tier') != 'hint')]
            new_filtered = [h for h in new_hits_doc['hits'] if h.get('win') in both_scenes and (include_hints or h.get('tier') != 'hint')]
            base_filtered = [h for h in base_filtered if is_accepted(h, known_entries) is None]
            new_filtered = [h for h in new_filtered if is_accepted(h, known_entries) is None]
            emp_noise = _empirical_rule_noise(base_filtered, base_outcomes)
            base_sc_seeds = {s: max(1, len(base_outcomes.get(s, ()))) for s in both_scenes}
            new_sc_seeds = {s: max(1, len(new_outcomes.get(s, ()))) for s in both_scenes}
            base_rs = Counter((h.get('rule', ''), h.get('win', '')) for h in base_filtered)
            new_rs = Counter((h.get('rule', ''), h.get('win', '')) for h in new_filtered)
            all_rules = sorted({r for r, _ in base_rs} | {r for r, _ in new_rs})
            for rule in all_rules:
                base_exp = sum(base_rs[(rule, s)] * (new_sc_seeds[s] / base_sc_seeds[s]) for s in both_scenes)
                new_tot = sum(new_rs[(rule, s)] for s in both_scenes)
                margin = _poisson_noise_margin(base_exp, emp_noise.get(rule, 0))
                delta = new_tot - base_exp
                if delta > margin:
                    status = 'grown'
                    grown_rules.add(rule)
                elif delta < -margin:
                    status = 'shrunk'
                    shrunk_rules.add(rule)
                else:
                    status = 'noise'
                base_sc_n = sum(1 for s in both_scenes if base_rs[(rule, s)] > 0)
                new_sc_n = sum(1 for s in both_scenes if new_rs[(rule, s)] > 0)
                rule_growth[rule] = dict(
                    rule=rule, rule_zh=RULE_ZH.get(rule, rule),
                    base_expected=round(base_exp, 1), new_total=new_tot,
                    delta=round(delta, 1), margin=margin,
                    base_scenes=base_sc_n, new_scenes=new_sc_n,
                    status=status,
                )

            base_groups, _ = _group_hits(base_doc['hits'], known_entries, new_worktree,
                                         include_hints=include_hints, scene_titles=scene_titles)
            base_groups = {k: v for k, v in base_groups.items() if k[1] in both_scenes}
            new_sigs = {k for k in new_groups if k[1] in both_scenes}
            new_only = [g for k, g in new_groups.items() if k not in base_groups or k[1] not in both_scenes]
            gone_only = [g for k, g in base_groups.items() if k not in new_sigs]
            same_only = [g for k, g in new_groups.items() if k in base_groups and k[1] in both_scenes]
            for g in new_only:
                if g['scene'] not in both_scenes:
                    g['status'] = 'no_baseline'
                elif g['rule'] in grown_rules or len(g.get('seeds') or ()) >= 2:
                    g['status'] = 'new'
                else:
                    g['status'] = 'likely_noise'
                    likely_noise_hits.append(g)
            for g in gone_only:
                g['status'] = 'gone'
            for g in same_only:
                g['status'] = 'same'
            new_hit_rows = new_only
            gone_hits = gone_only
            same_hits = same_only

            new_floor_keys = {(f['scene'], f['reason']) for f in floor_rows}
            for bf in base_doc.get('floor_failures', ()):
                if bf['scene'] in both_scenes and (bf['scene'], bf['reason']) not in new_floor_keys:
                    sc = bf['scene']
                    resolved_floors.append(dict(
                        scene=sc,
                        scene_title=scene_titles.get(sc, sc),
                        reason=bf['reason'],
                        sentence_zh=_floor_sentence_zh(bf),
                        rerun_short=short_rerun_cmd(sc, bf.get('seed') or DEFAULT_SEED_BASE),
                    ))
        else:
            new_hit_rows = [dict(g, status='no_baseline') for g in new_groups.values()]

        fail_or_grown_scenes = (
            {r['scene'] for r in regressed_scenes}
            | {r['scene'] for r in new_fail_scenes}
            | {r['scene'] for r in both_fail_scenes}
            | {f['scene'] for f in floor_rows}
            | {g['scene'] for g in new_hit_rows if g.get('status') == 'new' and g['rule'] in grown_rules}
        )
        try:
            base_fps = bd.load_commit_store(base_commit, fp_store)
            new_fps = bd.load_commit_store(new_commit, fp_store)
            common_fp_scenes = len(set(base_fps) & set(new_fps))
            raw_diffs = bd.compare_stores(base_fps, new_fps)
            for d in raw_diffs:
                sc = d['scene']
                sc_runs = new_fps.get(sc, ())
                sc_seed = sc_runs[0].get('seed') if sc_runs else DEFAULT_SEED_BASE
                changed_scenes.append(dict(
                    scene=sc,
                    scene_title=scene_titles.get(sc, sc),
                    score=d['score'],
                    tick=d['tick'],
                    sentence=d['sentence'],
                    sentence_zh=_scene_change_zh(d),
                    details=d['details'][:5],
                    call_site='',
                    important=(sc in fail_or_grown_scenes),
                    rerun=rerun_smoke_cmd(new_worktree, sc, sc_seed or DEFAULT_SEED_BASE),
                    rerun_short=short_rerun_cmd(sc, sc_seed or DEFAULT_SEED_BASE),
                ))
        except FileNotFoundError:
            pass
    else:
        new_hit_rows = [dict(g, status='all') for g in new_groups.values()]

    new_hit_rows.sort(key=lambda g: (SEV_ORDER.get(g['severity'], 9), -g['count'], g['rule'], g['scene']))
    gone_hits.sort(key=lambda g: (SEV_ORDER.get(g['severity'], 9), -g['count'], g['rule'], g['scene']))
    same_hits.sort(key=lambda g: (SEV_ORDER.get(g['severity'], 9), -g['count'], g['rule'], g['scene']))

    # Matrix failures (when event_matrix.py ran)
    matrix_rows = []
    if matrix_summary and matrix_summary.get('results_path'):
        mdoc = json.loads(Path(matrix_summary['results_path']).read_text(encoding='utf-8'))
        for c in mdoc.get('cells', ()):
            if c.get('verdict') in ('wrong', 'suspicious'):
                cell_rerun = subprocess.list2cmdline([
                    PYTHON_EXE if ' ' not in PYTHON_EXE else 'python',
                    'scripts/event_matrix.py', '--worktree', str(new_worktree),
                    '--cell', str(c.get('cell', '')),
                    '--moment', str(c.get('moment', '')),
                    '--event', str(c.get('event', '')),
                    '--body', str(c.get('body', '')),
                    '--seed', str(c.get('seed', DEFAULT_SEED_BASE)),
                ])
                matrix_rows.append(dict(
                    cell=c.get('cell'), verdict=c.get('verdict'),
                    moment=c.get('moment'), event=c.get('event'), body=c.get('body'),
                    reason='; '.join(str(x) for x in c.get('reasons', ())[:2]),
                    call_site='', rerun=cell_rerun,
                ))

    # Persistence & speech-repetition metrics (compared on scenes run in both commits when available).
    metrics_summary = new_hits_doc.get('metrics')
    metrics_by_scene = new_hits_doc.get('metrics_by_scene') or {}
    metrics_compare = None
    if base_commit and base_hits_loaded:
        base_m_by_sc = base_doc.get('metrics_by_scene') or {}
        shared_m = sorted(set(metrics_by_scene) & set(base_m_by_sc))
        if shared_m:
            b_agg = br.merge_persistence_metrics([base_m_by_sc[s] for s in shared_m])
            n_agg = br.merge_persistence_metrics([metrics_by_scene[s] for s in shared_m])
            def _slim(m):
                return {k: v for k, v in m.items() if k != 'same_line_gap_ticks'}
            metrics_compare = dict(
                scenes=shared_m,
                base=_slim(b_agg),
                new=_slim(n_agg),
                delta={
                    k: n_agg[k] - b_agg[k]
                    for k in ('drive_switches', 'drive_switches_under_3s', 'drive_switches_under_3s_valid',
                              'drive_switches_under_3s_fault', 'drive_back_and_forth_10s',
                              'drive_null_graze', 'intent_interrupted_total', 'lines_shown', 'same_line_within_30s',
                              'spoken_lines', 'spoken_same_line_within_30s')
                },
            )
    report_metrics = None
    if isinstance(metrics_summary, dict):
        report_metrics = {k: v for k, v in metrics_summary.items() if k != 'same_line_gap_ticks'}

    report = dict(
        schema=3,
        generated_at=time.strftime('%Y-%m-%d %H:%M:%S'),
        commit=new_commit,
        base_commit=base_commit,
        base_hits_compared=base_hits_loaded,
        common_fp_scenes=common_fp_scenes,
        scenes_covered=len(new_scenes),
        total_runs=new_hits_doc.get('total_runs', 0),
        accepted_suppressed=len(accepted_new),
        regressed_scenes=regressed_scenes,
        fixed_scenes=fixed_scenes,
        new_fail_scenes=new_fail_scenes,
        both_fail_scenes=both_fail_scenes,
        rule_growth=rule_growth,
        grown_rules=sorted(grown_rules),
        shrunk_rules=sorted(shrunk_rules),
        likely_noise_hits=likely_noise_hits,
        new_hits=new_hit_rows,
        changed_scenes=changed_scenes,
        gone_hits=gone_hits,
        same_hits=same_hits,
        floor_failures=floor_rows,
        resolved_floor_failures=resolved_floors,
        moments_authoring=list(moments_issues or ()),
        matrix_summary=matrix_summary or {'ran': False, 'reason': 'skipped or unavailable'},
        matrix_findings=matrix_rows,
        metrics=report_metrics,
        metrics_compare=metrics_compare,
        not_run=list(skipped_info or ()),
    )
    return report


def _group_hits_by_rule(rows, scene_titles=None):
    """Collapse hit rows to one line per rule, keeping the affected scenes behind it."""
    scene_titles = scene_titles or {}
    by_rule = {}
    for g in rows:
        rule = g.get('rule', '')
        sc = g.get('scene', '')
        cur = by_rule.get(rule)
        if cur is None:
            cur = dict(
                rule=rule,
                rule_zh=g.get('rule_zh') or RULE_ZH.get(rule, rule),
                severity=g.get('severity', 'med'),
                count=0,
                scenes={},
                rerun_short=g.get('rerun_short') or short_rerun_cmd(sc, (g.get('seeds') or [DEFAULT_SEED_BASE])[0]),
            )
            by_rule[rule] = cur
        cur['count'] += int(g.get('count', 1))
        if SEV_ORDER.get(g.get('severity', 'med'), 9) < SEV_ORDER.get(cur['severity'], 9):
            cur['severity'] = g.get('severity', 'med')
        sc_title = g.get('scene_title') or scene_titles.get(sc, sc)
        cur['scenes'][sc] = (sc_title, cur['scenes'].get(sc, (sc_title, 0))[1] + int(g.get('count', 1)))
    out = []
    for cur in by_rule.values():
        ordered = sorted(cur['scenes'].items(), key=lambda kv: (-kv[1][1], kv[1][0]))
        cur['scene_list'] = [t for _, (t, _) in ordered]
        cur['scene_count'] = len(ordered)
        out.append(cur)
    out.sort(key=lambda r: (SEV_ORDER.get(r['severity'], 9), -r['count'], r['rule']))
    return out


def _scenes_brief(names, limit=4):
    if not names:
        return ''
    shown = '、'.join(names[:limit])
    return shown + (f' 等 {len(names)} 个场景' if len(names) > limit else '')


def render_html(report):
    """Render a two-minute plain-Chinese page: pass/fail changes first, one line per fault kind, <=~25 open lines."""
    regressed = report.get('regressed_scenes', ())
    fixed = report.get('fixed_scenes', ())
    new_fails = report.get('new_fail_scenes', ())
    both_fails = report.get('both_fail_scenes', ())
    floor_rows = report['floor_failures']
    resolved_floors = report.get('resolved_floor_failures', ())
    rule_growth = report.get('rule_growth', {})
    grown_set = set(report.get('grown_rules', ()))
    shrunk_set = set(report.get('shrunk_rules', ()))
    base_compared = bool(report.get('base_hits_compared'))

    all_new = report.get('new_hits', ())
    if base_compared:
        real_new = [g for g in all_new if g.get('status') in ('new', 'all')]
        noise_new = [g for g in all_new if g.get('status') == 'likely_noise']
        uncomp_new = [g for g in all_new if g.get('status') == 'no_baseline']
    else:
        real_new = [g for g in all_new if g.get('status') != 'no_baseline']
        noise_new = []
        uncomp_new = [g for g in all_new if g.get('status') == 'no_baseline']

    real_new_by_rule = _group_hits_by_rule(real_new)
    noise_by_rule = _group_hits_by_rule(noise_new)
    gone_by_rule = _group_hits_by_rule(report.get('gone_hits', ()))
    same_by_rule = _group_hits_by_rule(report.get('same_hits', ()))
    shrunk_by_rule = [r for r in gone_by_rule if r['rule'] in shrunk_set] if base_compared else gone_by_rule
    noise_gone = [r for r in gone_by_rule if r['rule'] not in shrunk_set] if base_compared else []

    changed_all = report.get('changed_scenes', ())
    changed_open = [d for d in changed_all if d.get('important')]
    changed_folded = [d for d in changed_all if not d.get('important')]

    real_fault_kinds = len(floor_rows) + len(regressed) + len(new_fails) + len(real_new_by_rule)
    real_better_kinds = len(resolved_floors) + len(fixed) + len(shrunk_by_rule)
    clean = (real_fault_kinds == 0 and not uncomp_new and not report['moments_authoring']
             and not report['matrix_findings'])

    title = f'夜间巡检 · {report["commit"][:9]}'
    base_txt = report['base_commit'][:9] if report['base_commit'] else '无基线'
    banner_cls = 'ok' if clean else 'warn'
    if clean:
        banner_txt = '一切正常：没有退化场景，也没有超出种子波动的新问题。'
    else:
        parts = []
        if floor_rows:
            parts.append(f'底线 {len(floor_rows)}')
        if regressed:
            parts.append(f'退化 {len(regressed)} 场景')
        if new_fails:
            parts.append(f'新场景未过 {len(new_fails)}')
        if real_new_by_rule:
            parts.append(f'新增/增多 {len(real_new_by_rule)} 类问题')
        if fixed or resolved_floors:
            parts.append(f'修好 {len(fixed) + len(resolved_floors)} 项')
        if shrunk_by_rule:
            parts.append(f'明显变少 {len(shrunk_by_rule)} 类')
        banner_txt = ' · '.join(parts)

    def _item(cls, head, sentence, rerun_short='', badge=''):
        b = f'<span class="badge">{escape(badge)}</span>' if badge else ''
        cmd = f'<div class="cmd">复现：<code>{escape(rerun_short)}</code></div>' if rerun_short else ''
        return f'<li class="row {cls}">{b}<b>{escape(head)}</b>：{escape(sentence)}{cmd}</li>'

    def _fold(label, items):
        if not items:
            return ''
        return f'<details class="fold"><summary>{escape(label)}</summary><ul>{"".join(items)}</ul></details>'

    def _sec(heading, count, items, empty_text='', extra=''):
        head = f'<h2>{escape(heading)}（{count}）</h2>' if count is not None else f'<h2>{escape(heading)}</h2>'
        body = f'<ul>{"".join(items)}</ul>' if items else (f'<p class="empty">{escape(empty_text)}</p>' if empty_text else '')
        return f'<section>{head}{body}{extra}</section>'

    # Track total open lines so the page stays readable in two minutes (<= ~25 open lines).
    open_left = OPEN_LINE_BUDGET

    # 1. Always first: pass/fail regressions (+ floor) and fixes.
    sec1_open = []
    sec1_fold = []
    for f in floor_rows:
        sec1_open.append(_item('bad', f.get('scene_title') or f['scene'],
                               f.get('sentence_zh') or _floor_sentence_zh(f),
                               f.get('rerun_short') or short_rerun_cmd(f['scene'], f.get('seed')),
                               badge='底线'))
        open_left -= 1
    for r in regressed:
        badge = '退化' if r.get('seeds_total', 1) <= 1 else f'退化 {r["seeds_failed"]}/{r["seeds_total"]}'
        li = _item('bad', r['scene_title'], r['sentence_zh'], r['rerun_short'], badge=badge)
        if open_left > 0 and len(sec1_open) < len(floor_rows) + HTML_REGRESSED_LIMIT:
            sec1_open.append(li)
            open_left -= 1
        else:
            sec1_fold.append(li)
    for r in new_fails:
        li = _item('med', r['scene_title'], r['sentence_zh'], r['rerun_short'], badge='新场景未过')
        if open_left > 0 and len(sec1_open) < len(floor_rows) + HTML_REGRESSED_LIMIT + 2:
            sec1_open.append(li)
            open_left -= 1
        else:
            sec1_fold.append(li)

    # Fixed scenes (compact, always right after regressions inside the top section).
    fix_open = []
    fix_fold = []
    for f in resolved_floors:
        fix_open.append(_item('good', f.get('scene_title') or f['scene'],
                              f'不再{f["sentence_zh"]}', f['rerun_short'], badge='底线修好'))
        open_left -= 1
    for r in fixed:
        li = _item('good', r['scene_title'], f'基线失败，本次通过（原：{r["was_zh"]}）',
                   r['rerun_short'], badge='修好')
        if open_left > 0 and len(fix_open) < len(resolved_floors) + HTML_FIXED_LIMIT:
            fix_open.append(li)
            open_left -= 1
        else:
            fix_fold.append(li)

    # 2. One line per grown/multi-seed rule kind (never one line per scene!).
    sec2_open = []
    sec2_fold = []
    for r in real_new_by_rule:
        rg = rule_growth.get(r['rule'])
        if rg and r['rule'] in grown_set:
            stat = f'基线约 {rg["base_expected"]:g} → 本次 {rg["new_total"]} 次，涉及 {_scenes_brief(r["scene_list"])}'
        elif base_compared:
            stat = f'多种子稳定出现 {r["count"]} 次，涉及 {_scenes_brief(r["scene_list"])}'
        else:
            stat = f'{r["count"]} 次，涉及 {_scenes_brief(r["scene_list"])}'
        li = _item('bad' if r['severity'] == 'high' else 'med', r['rule_zh'], stat,
                   r['rerun_short'], badge=SEV_ZH.get(r['severity'], ''))
        if open_left > 0 and len(sec2_open) < HTML_GROWN_LIMIT:
            sec2_open.append(li)
            open_left -= 1
        else:
            sec2_fold.append(li)

    # 3. Movement/face changes ONLY for failing or grown-rule scenes; rest folded.
    chg_open_li = []
    chg_extra_fold = []
    for d in changed_open:
        li = _item('chg', d.get('scene_title') or d['scene'], d['sentence_zh'],
                   d.get('rerun_short') or short_rerun_cmd(d['scene'], None), badge='变化')
        if open_left > 0 and len(chg_open_li) < HTML_CHANGED_LIMIT:
            chg_open_li.append(li)
            open_left -= 1
        else:
            chg_extra_fold.append(li)
    chg_folded_li = [_item('chg', d.get('scene_title') or d['scene'], d['sentence_zh'],
                           d.get('rerun_short') or short_rerun_cmd(d['scene'], None), badge='变化')
                     for d in changed_folded[:50]]

    # 4. Clearly improved rules (one line per rule).
    better_open = []
    better_fold = []
    for r in shrunk_by_rule:
        rg = rule_growth.get(r['rule'])
        if rg:
            stat = f'基线约 {rg["base_expected"]:g} → 本次 {rg["new_total"]} 次（原在 {_scenes_brief(r["scene_list"])}）'
        else:
            stat = f'不再出现 {r["count"]} 次（原在 {_scenes_brief(r["scene_list"])}）'
        li = _item('good', r['rule_zh'], stat, '', badge='变少')
        if open_left > 0 and len(better_open) < HTML_SHRUNK_LIMIT:
            better_open.append(li)
            open_left -= 1
        else:
            better_fold.append(li)

    # Closed details: likely noise, unchanged, extra changes, both-fail, misc.
    folds = []
    if noise_new:
        noise_items = [_item('same', r['rule_zh'],
                             f'{r["count"]} 次，涉及 {_scenes_brief(r["scene_list"])}', r['rerun_short'])
                       for r in noise_by_rule]
        folds.append(_fold(f'可能只是偶然（{len(noise_new)} 项单种子波动，点开看）', noise_items))
    if noise_gone:
        ng_items = [_item('same', r['rule_zh'],
                          f'少见了 {r["count"]} 次（原在 {_scenes_brief(r["scene_list"])}）')
                    for r in noise_gone]
        folds.append(_fold(f'可能只是偶然消失（{len(noise_gone)} 类，点开看）', ng_items))
    if chg_folded_li or chg_extra_fold:
        folds.append(_fold(f'其他表现变化（{len(changed_folded) + len(chg_extra_fold)} 个场景，点开看）',
                           chg_extra_fold + chg_folded_li))
    if same_by_rule:
        same_items = [_item('same', r['rule_zh'], f'{r["count"]} 次，涉及 {_scenes_brief(r["scene_list"])}')
                      for r in same_by_rule]
        folds.append(_fold(f'照旧（{len(same_by_rule)} 类，点开看）', same_items))
    if both_fails:
        bf_items = [_item('same', r['scene_title'], r['sentence_zh'], r['rerun_short'], badge='一直未过')
                    for r in both_fails]
        folds.append(_fold(f'双方都未过（{len(both_fails)} 个场景，点开看）', bf_items))

    extras = []
    if uncomp_new:
        extras.append(f'<li>无基线可比：{len(uncomp_new)} 项（详见 report.json）。</li>')
    for m in report.get('moments_authoring', ()):
        extras.append(f'<li>演出表矛盾：{escape(m["row"])}（{escape(m["reason"])}）</li>')
    matrix_info = report.get('matrix_summary', {})
    if matrix_info.get('ran'):
        extras.append(f'<li>事件矩阵：{matrix_info.get("cells", 0)} 格，异常 {len(report.get("matrix_findings", ()))} 条。</li>')
    for item in report.get('not_run', ()):
        extras.append(f'<li>未运行：{escape(str(item))}</li>')
    if extras:
        folds.append(_fold(f'其他说明（{len(extras)} 条，点开看）', extras))

    reg_extra = _fold(f'其余 {len(sec1_fold)} 个未通过场景（点开看）', sec1_fold)
    fix_extra = _fold(f'其余 {len(fix_fold)} 个已修好场景（点开看）', fix_fold)
    sec2_extra = _fold(f'其余 {len(sec2_fold)} 类问题（点开看）', sec2_fold)
    bet_extra = _fold(f'其余 {len(better_fold)} 类变少的问题（点开看）', better_fold)

    sec1_html = _sec('一、变差了：原来通过，现在失败', len(floor_rows) + len(regressed) + len(new_fails),
                     sec1_open, '没有新增失败的场景。', reg_extra)
    fix_html = _sec('原来失败，现在通过', len(resolved_floors) + len(fixed),
                    fix_open, '没有新修好的场景。', fix_extra) if (resolved_floors or fixed) else ''
    sec2_html = _sec('二、明显变多的新问题（超过种子噪声）', len(real_new_by_rule),
                     sec2_open, '没有超出种子噪声的新问题。', sec2_extra) if (real_new_by_rule or not clean) else ''
    chg_html = _sec('三、失败或问题增多场景的表现变化', len(changed_open),
                    chg_open_li, '', '') if chg_open_li else ''
    bet_html = _sec('四、明显变少的问题', len(shrunk_by_rule),
                    better_open, '', bet_extra) if shrunk_by_rule else ''
    metrics_html = ''
    ms = report.get('metrics')
    if isinstance(ms, dict):
        mc = report.get('metrics_compare')
        d = (mc or {}).get('delta') or {}
        def _fmt_d(key):
            if key not in d:
                return ''
            val = d[key]
            return f'（{val:+d}）'
        int_parts = [f'{k}={v}' for k, v in list((ms.get('intent_interrupted_by_kind') or {}).items())[:8]]
        rep_parts = [f'{k}={v}' for k, v in list((ms.get('same_line_within_30s_by_line') or {}).items())[:8]]
        m_items = [
            _item('chg', '欲望切换', f'共 {ms["drive_switches"]} 次{_fmt_d("drive_switches")}，不足 3 秒 {ms["drive_switches_under_3s"]} 次{_fmt_d("drive_switches_under_3s")}（合理 {ms.get("drive_switches_under_3s_valid", 0)}，问题 {ms.get("drive_switches_under_3s_fault", 0)}），10 秒往返 {ms["drive_back_and_forth_10s"]} 次{_fmt_d("drive_back_and_forth_10s")}，null↔graze {ms["drive_null_graze"]} 次{_fmt_d("drive_null_graze")}'),
            _item('chg', '意图被中断', f'共 {ms["intent_interrupted_total"]} 次{_fmt_d("intent_interrupted_total")}' + (f'：{"、".join(int_parts)}' if int_parts else '')),
            _item('chg', '台词重复', f'显示 {ms["lines_shown"]} 句（{ms["lines_per_minute"]:g}/分），同体 30 秒重复 {ms["same_line_within_30s"]} 次{_fmt_d("same_line_within_30s")}'
                  + (f'，中位间隔 {ms["same_line_median_gap_s"]:g} 秒' if ms.get('same_line_median_gap_s') is not None else '')
                  + (f'：{"、".join(rep_parts)}' if rep_parts else '')),
        ]
        metrics_html = _sec('行为持续与台词重复统计', None, m_items)

    return f'''<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>{escape(title)}</title>
<style>
  body {{ font-family: "Microsoft YaHei", "PingFang SC", sans-serif; max-width: 900px; margin: 20px auto; padding: 0 16px; color: #1f2937; background: #f8fafc; line-height: 1.5; }}
  h1 {{ font-size: 20px; margin: 0 0 6px; }}
  h2 {{ font-size: 15px; margin: 18px 0 8px; border-bottom: 1px solid #cbd5e1; padding-bottom: 4px; }}
  .sub, .empty {{ color: #64748b; font-size: 13px; }}
  .banner {{ padding: 10px 14px; border-radius: 6px; font-weight: 600; margin: 12px 0 14px; }}
  .banner.ok {{ background: #dcfce7; color: #166534; }}
  .banner.warn {{ background: #fef3c7; color: #92400e; }}
  ul {{ list-style: none; padding: 0; margin: 0; }}
  .row {{ background: #fff; border: 1px solid #e2e8f0; border-left: 4px solid #94a3b8; border-radius: 4px; padding: 6px 10px; margin-bottom: 5px; font-size: 14px; }}
  .row.bad {{ border-left-color: #dc2626; }}
  .row.med {{ border-left-color: #d97706; }}
  .row.chg {{ border-left-color: #0284c7; }}
  .row.good {{ border-left-color: #16a34a; }}
  .badge {{ display: inline-block; background: #e2e8f0; border-radius: 3px; padding: 0 5px; font-size: 12px; margin-right: 6px; }}
  .cmd {{ font-size: 12px; color: #64748b; margin-top: 2px; }}
  code {{ background: #f1f5f9; padding: 0 4px; border-radius: 3px; font-size: 12px; }}
  details.fold {{ margin: 8px 0; background: #fff; border: 1px solid #e2e8f0; border-radius: 4px; padding: 6px 10px; font-size: 13px; color: #475569; }}
  details.fold > summary {{ cursor: pointer; font-weight: 500; }}
  details.fold > ul {{ margin-top: 6px; }}
</style>
</head>
<body>
<h1>{escape(title)}</h1>
<div class="sub">对比 {escape(base_txt)} · 跑了 {report["scenes_covered"]} 个场景（{report["total_runs"]} 次） · {escape(report["generated_at"])}</div>
<div class="banner {banner_cls}">{escape(banner_txt)}</div>
{sec1_html}
{fix_html}
{sec2_html}
{chg_html}
{bet_html}
{metrics_html}
<div class="folds">{"".join(folds)}</div>
</body>
</html>
'''


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--worktree', type=Path, default=Path.cwd())
    ap.add_argument('--compare', metavar='BASE_COMMIT', help='Earlier commit to compare hits and fingerprints against.')
    ap.add_argument('--seeds', type=int, default=2, help='Seeds per scene (default 2).')
    ap.add_argument('--seed-base', type=int, default=DEFAULT_SEED_BASE)
    ap.add_argument('--max-slots', type=int, help='Max concurrent Colab slots (default: ~half of pool highmem slots).')
    ap.add_argument('--local-slots', type=int, default=0,
                    help='Batches run on this computer beside the Colab ones (headless servers; for hours when nobody works here).')
    ap.add_argument('--machines', default='auto', help='Comma-separated Colab machine kinds to use (e.g. highmem,l4).')
    ap.add_argument('--priority-regex', help='Regex matching scene IDs to pack into the earliest batches.')
    ap.add_argument('--scenes', nargs='*', help='Optional scene subset.')
    ap.add_argument('--include-opt-in', action='store_true', help='Also include opt_in perf benchmark scenes.')
    ap.add_argument('--skip-matrix', action='store_true')
    ap.add_argument('--matrix-preset', choices=('smoke', 'full'), default='smoke')
    ap.add_argument('--matrix-shards', type=int, default=2)
    ap.add_argument('--known', type=Path, default=DEFAULT_KNOWN)
    ap.add_argument('--store', type=Path, default=DEFAULT_STORE)
    ap.add_argument('--fp-store', type=Path, default=bd.DEFAULT_STORE)
    ap.add_argument('--out', type=Path, help='Output dir for report.json and report.html (default: <store>/<commit>/report).')
    ap.add_argument('--report-only', action='store_true', help='Skip Colab execution; rebuild reports from stored runs.')
    ap.add_argument('--include-hints', action='store_true')
    ap.add_argument('--dry-run', action='store_true', help='Print batch plan without starting any Colab job.')
    args = ap.parse_args(argv)

    worktree = args.worktree.resolve(strict=True)
    if not args.report_only and not args.dry_run:
        pool.require_clean_worktree(worktree, purpose='night_watch')
    commit = _git(worktree, 'rev-parse', 'HEAD')
    base_commit = _git(worktree, 'rev-parse', args.compare) if args.compare else None
    run_dir = _run_dir(args.store, commit)
    out_dir = args.out or (run_dir / 'report')
    out_dir.mkdir(parents=True, exist_ok=True)
    known_entries = load_known_hits(args.known)

    scene_rows = list_smoke_scenes(worktree, include_opt_in=args.include_opt_in, only=args.scenes)
    skipped_info = []
    if not args.include_opt_in and not args.scenes:
        all_rows = list_smoke_scenes(worktree, include_opt_in=True)
        opt_in = sorted(r[0] for r in all_rows if r[2])
        if opt_in:
            skipped_info.append(f'opt_in 性能基准场景默认跳过：{", ".join(opt_in)}')

    has_matrix = (worktree / 'scripts/event_matrix.py').is_file()
    if not has_matrix:
        skipped_info.append('当前提交不含 scripts/event_matrix.py，事件矩阵未运行。')
    elif args.skip_matrix:
        skipped_info.append('通过 --skip-matrix 跳过了事件矩阵。')

    machines = [m.strip() for m in args.machines.split(',') if m.strip()] or ['auto']
    plan_batches = []
    for seed_idx in range(args.seeds):
        seed_tag = f's{seed_idx + 1}'
        seed = seed_for(args.seed_base, seed_idx)
        todo = [(sid, ticks) for sid, ticks, _ in scene_rows
                if args.dry_run or not _scene_done(run_dir, seed_tag, sid)]
        for bi, b_scenes in enumerate(pack_batches(todo, priority_re=args.priority_regex), 1):
            plan_batches.append((f'{seed_tag}-b{bi:02d}', seed_tag, seed, b_scenes))

    max_slots = dynamic_max_slots(args.max_slots)
    print(f'[night_watch] commit={commit[:9]} base={base_commit[:9] if base_commit else "none"} '
          f'scenes={len(scene_rows)} seeds={args.seeds} pending_batches={len(plan_batches)} max_slots={max_slots}', flush=True)
    if args.dry_run:
        for bid, stag, seed, bsc in plan_batches:
            t_sum = sum(t for sid, t, _ in scene_rows if sid in bsc)
            print(f'  {bid}  seed={seed}  scenes={len(bsc):>2}  ticks={t_sum:>6}  {bsc[:4]}{"..." if len(bsc) > 4 else ""}')
        return 0

    log_lock = threading.Lock()
    matrix_summary = None
    failed_batches = []
    if not args.report_only:
        run_dir.mkdir(parents=True, exist_ok=True)
        _write_json_atomic(run_dir / 'manifest.json', dict(
            schema=1, commit=commit, worktree=str(worktree),
            seeds=[seed_for(args.seed_base, i) for i in range(args.seeds)],
            scenes=[r[0] for r in scene_rows],
            batches=[dict(id=b[0], seed_tag=b[1], seed=b[2], scenes=b[3]) for b in plan_batches],
        ))
        pending = list(plan_batches)
        matrix_todo = (has_matrix and not args.skip_matrix and not (run_dir / 'matrix/matrix_results.json').is_file())
        with ThreadPoolExecutor(max_workers=max(1, max_slots + args.local_slots)) as ex:
            running = {}
            while pending or running or matrix_todo:
                cap = dynamic_max_slots(args.max_slots) + args.local_slots
                used = sum(cost for cost, _ in running.values())
                if matrix_todo and (used + args.matrix_shards <= cap or not running):
                    fut = ex.submit(_run_matrix_job, worktree, run_dir, args.matrix_preset,
                                    args.matrix_shards, args.seed_base, log_lock)
                    running[fut] = (args.matrix_shards, ('matrix', 'event_matrix'))
                    matrix_todo = False
                    used += args.matrix_shards
                while pending and used < cap:
                    # Stagger batch launches on the same machine so simultaneous CLI uploads do not time out.
                    now_m = time.monotonic()
                    recently = Counter(
                        kind_info[2] for _, kind_info in running.values()
                        if kind_info[0] == 'smoke' and len(kind_info) >= 4 and (now_m - kind_info[3]) < 20.0
                    )
                    here = sum(1 for _, info in running.values() if info[0] == 'smoke' and info[2] == 'local')
                    if used - here >= cap - args.local_slots and here >= args.local_slots:
                        break
                    mach = pick_machine(machines, recently, args.local_slots - here)
                    if mach != 'local' and recently.get(mach, 0) > 0:
                        time.sleep(5)
                    bid, stag, seed, bsc = pending.pop(0)
                    fut = ex.submit(_run_smoke_batch, worktree, run_dir, bid, stag, seed, bsc, log_lock, mach, args.local_slots)
                    running[fut] = (1, ('smoke', bid, mach, time.monotonic()))
                    used += 1
                if not running:
                    break
                done, _ = wait(running.keys(), return_when=FIRST_COMPLETED)
                for fut in done:
                    _, meta = running.pop(fut)
                    kind = meta[0]
                    res = fut.result()
                    if kind == 'matrix':
                        matrix_summary = res
                    elif res.get('missing') or res.get('unavailable'):
                        failed_batches.append(res)
                # Refresh consolidated hits & fingerprints incrementally after each completion!
                collect_commit_artifacts(run_dir, commit, fp_store=args.fp_store)

    if matrix_summary is None and (run_dir / 'matrix/matrix_results.json').is_file():
        mdoc = json.loads((run_dir / 'matrix/matrix_results.json').read_text(encoding='utf-8'))
        cells = mdoc.get('cells', [])
        matrix_summary = dict(
            ran=True, cells=len(cells),
            verdicts=dict(Counter(c.get('verdict', 'unknown') for c in cells)),
            results_path=str(run_dir / 'matrix/matrix_results.json'),
        )
    elif matrix_summary is None:
        matrix_summary = dict(ran=False, reason=('event_matrix.py not present' if not has_matrix else 'not run'))

    # Report any failed or missing (scene, seed) honestly.
    for fb in failed_batches:
        skipped_info.append(f'批次 {fb["batch_id"]} 未完全成功（exit={fb["exit_code"]}，缺失 {len(fb["missing"])} 个场景：{", ".join(fb["missing"][:6])}）')
    missing_pairs = []
    for seed_idx in range(args.seeds):
        stag = f's{seed_idx + 1}'
        for sid, _, _ in scene_rows:
            if not _scene_done(run_dir, stag, sid):
                missing_pairs.append(f'{sid}({stag})')
    if missing_pairs:
        skipped_info.append(f'仍有 {len(missing_pairs)} 个场景×种子未完成（重跑本命令可续跑）：{", ".join(missing_pairs[:12])}{"..." if len(missing_pairs) > 12 else ""}')

    hits_doc, fp_path = collect_commit_artifacts(run_dir, commit, fp_store=args.fp_store)
    moments_issues = br.check_moments() if hasattr(br, 'check_moments') else []
    report = build_report(
        new_commit=commit, new_worktree=worktree, new_run_dir=run_dir,
        known_entries=known_entries, base_commit=base_commit,
        store=args.store, fp_store=args.fp_store,
        skipped_info=skipped_info, matrix_summary=matrix_summary,
        moments_issues=moments_issues, include_hints=args.include_hints,
    )
    _write_json_atomic(out_dir / 'report.json', report)
    (out_dir / 'report.html').write_text(render_html(report), encoding='utf-8')
    print(f'[night_watch] DONE commit={commit[:9]} covered={report["scenes_covered"]} runs={report["total_runs"]} '
          f'new_hits={len(report["new_hits"])} changed={len(report["changed_scenes"])} '
          f'gone={len(report["gone_hits"])} floor={len(report["floor_failures"])} '
          f'fp_store={fp_path}', flush=True)
    print(f'[night_watch] Report: {out_dir / "report.html"} and {out_dir / "report.json"}', flush=True)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
