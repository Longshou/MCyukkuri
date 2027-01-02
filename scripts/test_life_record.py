#!/usr/bin/env python3
"""Unit tests for scripts/life_record.py and the life_census.py observer hook."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import life_census
import life_record

U1 = '11111111-1111-1111-1111-111111111111'
U2 = '22222222-2222-2222-2222-222222222222'
UP = '99999999-9999-9999-9999-999999999999'
PREFIX = '[2812月2026 12:00:00.000] [Server thread/INFO] [io.github.longshou.mcyukkuri.MCYukkuri/]: '


def _ev(species, eid, uuid, t, x, y, z, cat, msg):
    return f'{PREFIX}[{cat}] {species} #{eid} uuid={uuid} t={t} dim=mcylab:wild pos={x}, {y}, {z} {msg}\n'


def _tr(obj):
    return f'{PREFIX}[trace] {json.dumps(obj, separators=(",", ":"))}\n'


SAMPLE_LOG_1 = ''.join([
    _tr({'v': 1, 't': 100, 'u': U1, 'k': 'pr', 'species': 'reimu', 'stage': 'adult'}),
    _tr({'v': 1, 't': 100, 'u': U1, 'k': 'st', 'st': {'p': [10.0, 64.0, 20.0], 'stage': 'adult', 'behavior': 'idle'}}),
    _tr({'v': 1, 't': 100, 'u': U1, 'k': 'fs', 'from': 'presenter', 'id': 'idle', 'face': 'happy'}),
    _tr({'v': 1, 't': 120, 'u': U1, 'k': 'pf', 'sem': 'joy.meal_joy', 'row': 'joy_idle_open_smile_short', 'shown': True}),
    _ev('reimu', 10, U1, 120, 10, 64, 20, 'presentation',
        'play semantic=joy.meal_joy row=joy_idle_open_smile_short face=open_smile tone=warm line=meal_joy shown=true'),
    # Refused lead followed by pf(shown=false) on same tick: must count as ONE failure (lead_refused), not two.
    _ev('reimu', 10, U1, 125, 10, 64, 20, 'presentation',
        'lead refused semantic=sad.wrap_stuck row=sad_shake_endure_short_t60 lead=confused_small'),
    _tr({'v': 1, 't': 125, 'u': U1, 'k': 'pf', 'sem': 'sad.wrap_stuck', 'row': 'sad_shake_endure_short_t60', 'shown': False}),
    # Lead variant (~ row) followed by pf(shown=false): must NOT be dropped or counted as done.
    _ev('reimu', 10, U1, 127, 10, 64, 20, 'presentation',
        'lead semantic=joy.parent_lift row=joy_lift_short~lead lead=neutral'),
    _tr({'v': 1, 't': 127, 'u': U1, 'k': 'pf', 'sem': 'joy.parent_lift', 'row': 'joy_lift_short~lead', 'shown': False}),
    # fit warning must NOT populate clips; real clips come from k=ch behavior.animation.
    _ev('reimu', 10, U1, 130, 10, 64, 20, 'presentation',
        'fit reason=clip rule=M1 face=closed_smile clip=cower fit=cower family=joy intensity=1'),
    _tr({'v': 1, 't': 131, 'u': U1, 'k': 'ch', 'src': 'server', 'key': 'behavior.animation', 'a': 'idle', 'b': 'joy_hop'}),
    _ev('reimu', 10, U1, 140, 10, 64, 20, 'intent', 'start id=temperature_refuge deadline=none commitment=NONE'),
    _ev('reimu', 10, U1, 200, 10, 64, 20, 'intent', 'end id=temperature_refuge result=EXHAUSTED reasons=[NO_PATH:1.25]'),
    _ev('reimu', 10, U1, 140, 10, 64, 20, 'action', 'start id=walk owner=temperature_refuge'),
    _ev('reimu', 10, U1, 199, 10, 64, 20, 'action', 'end id=walk outcome=BLOCKED why=no_path'),
    _ev('reimu', 10, U1, 210, 10, 64, 20, 'action', 'refused id=face owner=daily current=walk reason=owner_active'),
    _ev('reimu', 10, U1, 220, 10, 64, 20, 'roam', 'drive evaluated gameTime=220 from=idle to=life:warmth@none top=[warmth:60]'),
    _ev('reimu', 10, U1, 230, 10, 64, 20, 'speech',
        'line event=cold_complaint line=reimu.adult.l2_cold_1 key=dialogue.mcyukkuri.original.reimu.adult.l2_cold_1 until=270 voiceTier=adult shown=好冷'),
    _ev('reimu', 10, U1, 230, 10, 64, 20, 'temperature',
        'cold complaint felt=0.1 severity=1 line=dialogue.mcyukkuri.original.reimu.adult.l2_cold_1 parent=null shown=true'),
    _ev('reimu', 10, U1, 240, 10, 64, 20, 'social', 'greet reflex face=happy line=hello'),
    # Two-step natural scene fixture (both hit U1 inside window)
    _ev('reimu', 10, U1, 300, 12, 64, 22, 'habitat', f'dig begin mouth=full'),
    _ev('reimu', 10, U1, 400, 12, 64, 22, 'habitat', f'dig end doorway=BlockPos{{x=12, y=64, z=22}} outcome=claimed'),
    # Single-step partial hit on U2
    _ev('marisa', 11, U2, 500, 30, 64, 30, 'forage', 'begin role=FAMILY phase=OUT'),
    # Probe body that must be excluded from actors, head-days, and events
    _ev('reimu', 99, UP, 600, 0, 64, 0, 'body', 'relocate cause=site_check from=0,64,0 to=1,64,0'),
    _ev('reimu', 99, UP, 600, 1, 64, 0, 'social', 'greet from=x to=y why=probe spacing=1.0 minimum=0.8'),
    # Social table events (plus decoys: joy.food_received, greet reflex, snatch_pull, player toy push)
    _ev('reimu', 10, U1, 700, 10, 64, 20, 'social', f'greet from={U1} to={U2} why=near spacing=1.5 minimum=0.8'),
    _ev('marisa', 11, U2, 705, 11, 64, 20, 'social', f'greet answer from={U2} to={U1} why=near answer=nod'),
    _ev('reimu', 10, U1, 710, 10, 64, 20, 'social', 'groomed subject=self hygiene=50 -> 70'),
    _ev('reimu', 10, U1, 715, 10, 64, 20, 'social', f'groomed subject={U2} hygiene=50 -> 70'),
    _ev('reimu', 10, U1, 720, 10, 64, 20, 'daily', 'session result kind=NUZZLE performed=true affectionNeed=50 -> 10'),
    _ev('reimu', 10, U1, 725, 10, 64, 20, 'daily', 'session result kind=SING performed=true boredom=60 -> 30'),
    _ev('reimu', 10, U1, 730, 10, 64, 20, 'daily', 'session result kind=DANCE performed=true boredom=60 -> 30'),
    _ev('reimu', 10, U1, 735, 10, 64, 20, 'play', 'facility session started kind=slide at=10,64,20 energy=90 boredom=70'),
    _ev('reimu', 10, U1, 740, 10, 64, 20, 'play', 'rolling toy pushed item=yarn_ball by=player pusher=p1 speed=0.2'),
    _ev('reimu', 10, U1, 745, 10, 64, 20, 'social', f'bout reserved kind=SUMO peer={U2}'),
    _ev('reimu', 10, U1, 750, 10, 64, 20, 'social', f'sumo completed winner={U1} loser={U2}'),
    _ev('reimu', 10, U1, 755, 10, 64, 20, 'action', 'start id=snatch_pull owner=myon'),
    _ev('reimu', 10, U1, 760, 10, 64, 20, 'presentation', 'play semantic=joy.food_received row=joy_eat face=happy shown=true'),
    _ev('reimu', 10, U1, 765, 10, 64, 20, 'presentation', 'play semantic=joy.meal_share row=joy_nod face=happy shown=true'),
    _tr({'v': 1, 't': 765, 'u': U1, 'k': 'pf', 'sem': 'joy.meal_share', 'row': 'joy_nod', 'shown': True}),
    _ev('reimu', 10, U1, 770, 10, 64, 20, 'family', f'feed handed to meal child={U2} item=apple mealTicks=1 nutrition=50'),
    _ev('reimu', 10, U1, 775, 10, 64, 20, 'family', f'courtship contact started partner={U2} loopTicks=1 requiredTicks=40'),
    _ev('reimu', 10, U1, 780, 10, 64, 20, 'family', f'courtship release partner={U2} tick=40 requiredTicks=40'),
    _ev('reimu', 10, U1, 785, 10, 64, 20, 'family', f'courtship release tail partner={U2} tick=44 requiredTicks=40'),
    _ev('reimu', 10, U1, 790, 10, 64, 20, 'family', f'born brood=1 index=0 kind=reimu mother={U1} father={U2}'),
    # Generic lines that must NOT create false partial hits for unrelated scenes
    _ev('reimu', 10, U1, 800, 10, 64, 20, 'habitat', 'home chosen home=BlockPos{x=10, y=64, z=20} bed=BlockPos{x=10, y=64, z=20}'),
    _ev('reimu', 10, U1, 810, 10, 64, 20, 'meal', 'swallowed item=minecraft:apple count=1 nutrition=50 -> 70'),
    _ev('reimu', 10, U1, 820, 10, 64, 20, 'water', 'phase=STRUGGLE -> RECOVER'),
    _ev('reimu', 10, U1, 830, 10, 64, 20, 'emotion', 'course begun kind=grief about=x'),
    _ev('reimu', 10, U1, 24100, 10, 64, 20, 'social', 'greet reflex face=happy line=hello'),
])

SAMPLE_LOG_2 = ''.join([
    _tr({'v': 1, 't': 1000, 'u': U2, 'k': 'pr', 'species': 'marisa', 'stage': 'juvenile'}),
    _tr({'v': 1, 't': 1000, 'u': U2, 'k': 'st', 'st': {'p': [30.0, 64.0, 30.0], 'stage': 'juvenile', 'behavior': 'roam'}}),
    _ev('marisa', 11, U2, 1010, 30, 64, 30, 'intent', 'start id=forage_plant deadline=none commitment=NONE'),
    _ev('marisa', 11, U2, 1050, 31, 64, 30, 'intent', 'end id=forage_plant result=DONE reasons=[]'),
    _ev('marisa', 11, U2, 1060, 31, 64, 30, 'roam', 'drive evaluated gameTime=1060 from=idle to=forage:graze'),
    _ev('marisa', 11, U2, 1070, 31, 64, 30, 'presentation',
        'play semantic=joy.child_found row=joy_idle_closed_smile_medium face=closed_smile tone=warm line=child_found shown=true'),
    _ev('marisa', 11, U2, 1080, 31, 64, 30, 'speech',
        'line event=hunger_cry line=marisa.juv.h1 key=dialogue.mcyukkuri.original.marisa.juv.h1 until=1120 voiceTier=juv shown=饿'),
    _ev('marisa', 11, U2, 1100, 31, 64, 30, 'habitat', 'dig begin mouth=full'),
])


def _fake_catalogues():
    import re
    return dict(
        drives={
            'life:warmth': dict(domain='life', intent='warmth'),
            'forage:graze': dict(domain='forage', intent='graze'),
            'family:call_child': dict(domain='family', intent='call_child'),
            'pet:command': dict(domain='pet', intent='command'),
            'home_claim:occupy': dict(domain='home_claim', intent='occupy'),
            'found_shelter:inside': dict(domain='found_shelter', intent='inside'),
            'found_shelter:reply': dict(domain='found_shelter', intent='reply'),
            'emotion:aftermath': dict(domain='emotion', intent='aftermath'),
            'emotion:leg_hug': dict(domain='emotion', intent='leg_hug'),
            'social:keepsake': dict(domain='social', intent='keepsake'),
            'kin:protect': dict(domain='kin', intent='protect'),
            'danger:hook_rescue': dict(domain='danger', intent='hook_rescue'),
            'life:food_notice': dict(domain='life', intent='food_notice'),
        },
        performances={
            'joy.meal_joy': dict(family='joy', cause='meal', tag='glad'),
            'joy.child_found': dict(family='joy', cause='reunion', tag='glad'),
            'sad.wrap_stuck': dict(family='sad', cause='obstacle', tag='worry'),
            'joy.parent_lift': dict(family='joy', cause='affection', tag='glad'),
            'fear.danger_alert': dict(family='fear', cause='danger', tag='fright'),
            'joy.shop_chosen': dict(family='joy', cause='achievement', tag='glad'),
            'joy.food_full': dict(family='joy', cause='meal', tag='glad'),
            'joy.meal_content': dict(family='joy', cause='meal', tag='glad'),
            'joy.play_together': dict(family='joy', cause='play', tag='glad'),
            'joy.food_notice': dict(family='joy', cause='meal', tag='glad'),
        },
        row_clips={
            'joy_idle_open_smile_short': ('joy_hop',),
            'joy_idle_closed_smile_medium': ('look_around',),
            'sad_shake_endure_short_t60': ('cower',),
        },
        clips={
            'joy_hop': dict(name='开心跳', family='日常生活'),
            'look_around': dict(name='张望', family='交流与情绪'),
            'cower': dict(name='畏缩', family='交流与情绪'),
            'tremble': dict(name='发抖', family='交流与情绪'),
            'beg': dict(name='乞求', family='宠物店与表情'),
            'meal_content': dict(name='满足晃身', family='日常生活'),
        },
        faces={'happy': '开心', 'open_smile': '张嘴笑', 'closed_smile': '闭口微笑'},
        dialogue_keys={
            'dialogue.mcyukkuri.original.reimu.adult.l2_cold_1': ('reimu.adult.l2_cold_1', ('cold_complaint',)),
            'dialogue.mcyukkuri.original.marisa.juv.h1': ('marisa.juv.h1', ('hunger_cry',)),
        },
        dialogue_events={'cold_complaint', 'hello', 'hunger_cry', 'mold_warn', 'shop_appeal', 'rule_accept', 'doll_talk'},
        scenes=[
            dict(
                id='dig_pair', number='T-01', title='挖洞测试', field='forage', window=2400,
                steps=(
                    ((re.compile(r'\[habitat\][^\n]* dig begin'),), ('habitat',), None, False),
                    ((re.compile(r'\[habitat\][^\n]* dig end[^\n]*outcome=claimed'),), ('habitat',), None, False),
                ),
                labels=('dig begin', 'dig end'),
            ),
            dict(
                id='forage_pair', number='T-02', title='觅食测试', field='forage', window=2400,
                steps=(
                    ((re.compile(r'\[forage\][^\n]* begin role=FAMILY'),), ('forage',), None, False),
                    ((re.compile(r'\[forage\][^\n]* deposit home='),), ('forage',), None, False),
                ),
                labels=('forage begin', 'forage deposit'),
            ),
            dict(
                id='never_scene', number='T-03', title='未发生测试', field='meadow', window=2400,
                steps=(((re.compile(r'\[predator\][^\n]* dive'),), ('predator',), None, False),),
                labels=('predator dive',),
            ),
            dict(
                id='mold_generic', number='T-04', title='油霉误命中测试', field='den', window=2400,
                steps=(
                    ((re.compile(r'\[habitat\][^\n]* home chosen'),), ('habitat',), None, True),
                    ((re.compile(r'\[settlement\][^\n]* mold child verdict'),), ('settlement',), None, False),
                ),
                labels=('home chosen', 'mold child verdict'),
            ),
        ],
        scenes_excluded={'需要玩家动手操作': 2},
    )


class LifeRecordTest(unittest.TestCase):
    def test_observer_preserves_census_and_dedups(self):
        cats = _fake_catalogues()
        with tempfile.TemporaryDirectory() as td:
            p1 = Path(td) / 'life_test-1.log'
            p2 = Path(td) / 'life_test-2.log'
            p1.write_text(SAMPLE_LOG_1, encoding='utf-8')
            p2.write_text(SAMPLE_LOG_2, encoding='utf-8')

            plain = life_census.build(life_census.read(p1))
            census1, rec1 = life_record.record_of(p1, catalogues=cats)
            self.assertEqual(plain, census1)

            h = rec1['happened']
            # Intent failure + reason normalized
            tr = h['intents']['temperature_refuge']
            self.assertEqual((tr['starts'], tr['failed']), (1, 1))
            self.assertEqual(tr['reasons'], {'NO_PATH': 1})
            self.assertEqual(tr['species'], {'reimu': 2})
            self.assertEqual(tr['ages'], {'adult': 2})
            self.assertEqual(tr['first_tick'], 140)
            self.assertTrue(len(tr['examples']) >= 1)

            # Action blocked & refused
            self.assertEqual(h['actions']['walk']['failed'], 1)
            self.assertEqual(h['actions']['face']['failed'], 1)
            self.assertEqual(h['actions']['face']['reasons'], {'owner_active': 1})

            # pf + play on same tick/actor/row deduplicated to 1 done event
            mj = h['presentation_semantics']['joy.meal_joy']
            self.assertEqual((mj['done'], mj['failed']), (1, 0))
            # Real clips come ONLY from k=ch behavior.animation (fit warning cower and row_clips must not pollute).
            self.assertIn('joy_hop', h['clips'])
            self.assertNotIn('cower', h['clips'])
            # Refused lead + pf(shown=false) counts ONCE with reason=lead_refused.
            ws = h['presentation_semantics']['sad.wrap_stuck']
            self.assertEqual((ws['done'], ws['failed']), (0, 1))
            self.assertEqual(ws['fail_reasons'], {'lead_refused': 1})
            # ~ lead variant followed by pf(shown=false) is recorded as failure, never dropped as done.
            pl = h['presentation_semantics']['joy.parent_lift']
            self.assertEqual((pl['done'], pl['failed']), (0, 1))
            self.assertEqual(pl['fail_reasons'], {'not_shown': 1})

            # Speech line deduplicated across [speech] line and [temperature] line=
            sl = h['speech_lines']['reimu.adult.l2_cold_1']
            self.assertEqual(sl['events'], 1)
            self.assertIn('cold_complaint', h['speech_events'])
            self.assertIn('hello', h['speech_events'])

            # Never-happened excludes player/pet/shop/doll/toy groups and omits seen items
            nv = rec1['never']
            self.assertEqual(nv['drives']['by_theme'], {'家庭育儿': ['family:call_child'], '觅食采集': ['forage:graze']})
            self.assertTrue(any('pet:' in k for k in nv['drives']['excluded']))
            self.assertTrue(any('home_claim:' in k for k in nv['drives']['excluded']))
            self.assertEqual(nv['presentations']['by_theme'], {'危险与躲避': ['fear.danger_alert'], '重逢': ['joy.child_found']})
            self.assertTrue(any('玩偶' in k for k in nv['presentations']['excluded']))
            self.assertEqual(nv['clips']['by_theme'], {'交流与情绪': ['cower(畏缩)', 'look_around(张望)', 'tremble(发抖)']})
            self.assertTrue(any('宠物店与表情' in k for k in nv['clips']['excluded']))
            self.assertTrue(any('玩家抚摸交互' in k for k in nv['clips']['excluded']))
            self.assertTrue(nv['speech_events']['logged'])
            self.assertEqual(nv['speech_events']['by_theme'], {'饮食与味道': ['hunger_cry'], '霉病与驱逐': ['mold_warn']})
            self.assertTrue(any('玩偶' in k for k in nv['speech_events']['excluded']))

            # Probe excluded from actors and head-days
            self.assertEqual(rec1['probes_excluded'], 1)
            self.assertEqual(rec1['actors'], 2)
            self.assertGreater(rec1['head_days'], 1.9)

            # Social table (no self-eat, no greet reflex double-count, no snatch_pull quarrel, no player toy push, no probe greet)
            soc = rec1['social']
            self.assertEqual(soc['greet']['count'], 1)
            self.assertEqual(soc['greet_answer']['count'], 1)
            self.assertEqual(soc['groom_self']['count'], 1)
            self.assertEqual(soc['groom_peer']['count'], 1)
            self.assertEqual(soc['nuzzle']['count'], 1)
            self.assertEqual(soc['sing']['count'], 1)
            self.assertEqual(soc['dance']['count'], 1)
            self.assertEqual(soc['play']['count'], 1)
            self.assertEqual(soc['sumo_start']['count'], 1)
            self.assertEqual(soc['sumo']['count'], 1)
            self.assertEqual(soc['quarrel']['count'], 0)
            self.assertEqual(soc['gift_share']['count'], 1)
            self.assertEqual(soc['kin_feed']['count'], 1)
            self.assertEqual(soc['court']['count'], 1)
            self.assertEqual(soc['sukkiri']['count'], 1)
            self.assertEqual(soc['birth']['count'], 1)
            self.assertGreater(soc['greet']['per_hd'], 0.0)

            # Natural scenes: generic home chosen does NOT count as a partial hit for mold_generic
            sc = rec1['scenes']
            self.assertEqual([s['id'] for s in sc['happened']], ['dig_pair'])
            self.assertEqual([s['id'] for s in sc['partly']], ['forage_pair'])
            self.assertEqual(sc['partly'][0]['matched'], [0])
            self.assertEqual(sc['partly'][0]['missing'], [1])
            self.assertEqual([s['id'] for s in sc['never']], ['never_scene', 'mold_generic'])

            # Join two runs
            _, rec2 = life_record.record_of(p2, catalogues=cats)
            joined = life_record.join_records([rec1, rec2])
            self.assertEqual(joined['never']['drives']['by_theme'], {'家庭育儿': ['family:call_child']})
            self.assertEqual(joined['never']['presentations']['by_theme'], {'危险与躲避': ['fear.danger_alert']})
            self.assertEqual(joined['never']['clips']['by_theme'], {'交流与情绪': ['cower(畏缩)', 'look_around(张望)', 'tremble(发抖)']})
            self.assertEqual(joined['never']['speech_events']['by_theme'], {'霉病与驱逐': ['mold_warn']})
            self.assertEqual([s['id'] for s in joined['scenes']['happened']], ['dig_pair'])
            self.assertEqual([s['id'] for s in joined['scenes']['partly']], ['forage_pair'])
            self.assertEqual(joined['probes_excluded'], 1)
            self.assertEqual(joined['social']['gift_share']['count'], 1)

            md = life_record.render_md(rec1)
            for heading in ('## 1. 触发概览', '## 2. 最常失败', '## 4. 从未触发', '## 5. 博物馆自然场景', '## 6. 社交生活'):
                self.assertIn(heading, md)
            self.assertIn('dig_pair', md)

    def test_compile_step_drops_setup_and_marks_generic(self):
        self.assertIsNone(life_record._compile_step(r'\[hat\][^\n]* scenario afloat prepared [^\n]*young=2'))
        generic = life_record._compile_step(r'\[habitat\][^\n]* home chosen [^\n]*bed=BlockPos\{x=1, y=2, z=3\}')
        self.assertTrue(generic[3])
        apple = life_record._compile_step(r'uuid=123eb92d-3d05-9e55-652e-d5a3c83ce67c [^\n]*swallowed item=minecraft:apple count=1')
        self.assertTrue(apple[3])
        fed = life_record._compile_step(r'\[meal\][^\n]*swallowed item=[^\n]*feeder=[0-9a-f-]{36}\b')
        self.assertFalse(fed[3])
        crew = life_record._compile_step(r'uuid=acfea756-ee93-694e-c41e-868bd51d4025 [^\n]*den raid crew wait')
        self.assertNotEqual(crew[2], 'acfea')
        self.assertFalse(crew[3])

    def test_unlogged_speech_and_orphan_lead_refused(self):
        cats = _fake_catalogues()
        log = ''.join([
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'pr', 'species': 'reimu', 'stage': 'adult'}),
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'st', 'st': {'p': [1.0, 64.0, 1.0], 'stage': 'adult', 'animation': 'droop'}}),
            _ev('reimu', 10, U1, 110, 1, 64, 1, 'presentation',
                'lead refused semantic=sad.wrap_stuck row=sad_shake_endure_short_t60 lead=confused_small'),
        ])
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / 'old_light-1.log'
            p.write_text(log, encoding='utf-8')
            _, rec = life_record.record_of(p, catalogues=cats)
            self.assertFalse(rec['never']['speech_events']['logged'])
            self.assertEqual(rec['never']['speech_events']['never_count'], 0)
            self.assertEqual(rec['never']['speech_events']['by_theme'], {})
            self.assertEqual(rec['happened']['clips'], {})
            self.assertEqual(rec['happened']['presentation_semantics']['sad.wrap_stuck']['failed'], 1)
            self.assertIn('未输出 `[speech] line`', life_record.render_md(rec))

    def test_census_keeps_scope_exit_survivors_and_geo_only_actors(self):
        # U1 leaves the trace window with scope_exit at t=5000 yet keeps emitting st/geo through t=30000.
        # U2 has no st rows after t=1000 yet keeps emitting geo rows through t=30000.
        # A non-yukkuri item geo row (U3) must never be counted as a yukkuri.
        u3 = '33333333-3333-3333-3333-333333333333'
        log = ''.join([
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'pr', 'species': 'reimu', 'stage': 'baby'}),
            _tr({'v': 1, 't': 100, 'u': U2, 'k': 'pr', 'species': 'marisa', 'stage': 'adult'}),
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'st', 'st': {'p': [1.0, 64.0, 1.0], 'stage': 'baby'}}),
            _tr({'v': 1, 't': 100, 'u': U2, 'k': 'st', 'st': {'p': [5.0, 64.0, 5.0], 'stage': 'adult'}}),
            _tr({'v': 1, 't': 5000, 'u': U1, 'k': 'life', 'out': 'scope_exit'}),
            _tr({'v': 1, 't': 29900, 'u': U1, 'k': 'geo', 'type': 'mcyukkuri:reimu', 'box': [2.0, 64.0, 2.0, 2.4, 64.3, 2.4]}),
            _tr({'v': 1, 't': 29920, 'u': U2, 'k': 'geo', 'type': 'mcyukkuri:marisa', 'box': [9.0, 64.0, 9.0, 9.8, 64.6, 9.8]}),
            _tr({'v': 1, 't': 29940, 'u': u3, 'k': 'geo', 'type': 'minecraft:item', 'box': [0.0, 64.0, 0.0, 0.2, 64.2, 0.2]}),
        ])
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / 'census_test.log'
            p.write_text(log, encoding='utf-8')
            census = life_census.census_of(p)
            self.assertEqual(census['actors'], 2)
            self.assertEqual(census['timeline'][0]['total'], 2)
            self.assertEqual(census['timeline'][-1]['total'], 2)

    def test_world_lines_episode_linking_and_refusals(self):
        import re
        def _w(t, cat, msg):
            return f'{PREFIX}[{cat}] t={t} dim=mcylab:wild {msg}\n'

        log = ''.join([
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'pr', 'species': 'reimu', 'stage': 'adult'}),
            _tr({'v': 1, 't': 100, 'u': U2, 'k': 'pr', 'species': 'marisa', 'stage': 'baby'}),
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'st', 'st': {'p': [10.0, 64.0, 20.0], 'stage': 'adult'}}),
            _tr({'v': 1, 't': 100, 'u': U2, 'k': 'st', 'st': {'p': [11.0, 64.0, 20.0], 'stage': 'baby'}}),
            # World lines without uuid=
            _w(150, 'settlement', f'group={U1} event=migrate_decided dest=east'),
            _w(200, 'settlement', f'group={U1} event=migrate_done dest=east'),
            _w(210, 'layout', 'MCYGEOMETRY {"ignored":true}'),
            # Multi-actor episode linked by child=/feeder= UUIDs
            _ev('reimu', 10, U1, 300, 10, 64, 20, 'family', f'feed handed to meal child={U2} item=apple'),
            _ev('marisa', 11, U2, 320, 11, 64, 20, 'meal', f'swallowed item=minecraft:apple feeder={U1}'),
            # Refusal lines: one on a never-triggered drive, one verb refusal with reason
            _ev('reimu', 10, U1, 400, 10, 64, 20, 'family', 'drive declined key=family:call_child refused=true'),
            _ev('reimu', 10, U1, 410, 10, 64, 20, 'family', f'swaddle refused child={U2} reason=no_reachable_leaf_block'),
        ])
        cats = _fake_catalogues()
        cats['scenes'] = [
            dict(
                id='mig_world', number='W-1', title='迁徙', field='colony', window=2400, scope='episode',
                steps=(
                    ((re.compile(r'\[settlement\][^\n]* event=migrate_decided\b'),), ('settlement',), None, False),
                    ((re.compile(r'\[settlement\][^\n]* event=migrate_done\b'),), ('settlement',), None, False),
                ),
                labels=('decided', 'done'),
            ),
            dict(
                id='feed_pair', number='W-2', title='喂食', field='family', window=2400, scope='episode',
                steps=(
                    ((re.compile(r'\[family\][^\n]* feed handed to meal child='),), ('family',), None, False),
                    ((re.compile(r'\[meal\][^\n]* swallowed item=[^\n]*feeder=[0-9a-f-]{36}\b'),), ('meal',), None, False),
                ),
                labels=('handed', 'swallowed'),
            ),
        ]
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / 'world_test-1.log'
            p.write_text(log, encoding='utf-8')
            plain = life_census.build(life_census.read(p))
            census, rec = life_record.record_of(p, catalogues=cats)
            self.assertEqual(plain, census)
            self.assertEqual(sorted(s['id'] for s in rec['scenes']['happened']), ['feed_pair', 'mig_world'])
            self.assertEqual(rec['never']['drives']['refusals'], {'family:call_child': {'declined_refused': 1}})
            self.assertEqual(rec['refusals']['family:swaddle'], {'no_reachable_leaf_block': 1})
            md = life_record.render_md(rec)
            self.assertIn('family:call_child`(拒1:', md)
            self.assertIn('高频拒绝', md)

    def test_generalize_numbers_and_negative_lookahead(self):
        gen = life_record._generalize_pattern(
            r'\[headwear\][^\n]* scale=0\.48999998 attachment=85 damage=2 -> 1 soil=2 ticks=(?:[7-9]\d|80) facing=north'
        )
        self.assertIn(r'scale=[\d.]+', gen)
        self.assertIn(r'attachment=\d+', gen)
        self.assertIn(r'damage=\d+\s*->\s*\d+', gen)
        self.assertIn(r'soil=[\d.]+', gen)
        self.assertIn(r'ticks=\d+', gen)
        self.assertIn(r'facing=(?:north|south|east|west)', gen)
        parts = life_record._split_multiline(
            r'\A(?:(?!\[hat\][^\n]* capsized [^\n]*form=cone_basin\b)[\s\S])*\[intent\][^\n]* start id=cruise\b'
        )
        self.assertEqual(parts, [r'\[intent\][^\n]* start id=cruise\b'])
        mid = life_record._split_multiline(
            r'\[intent\][^\n]* end id=come_ashore result=DONE\b(?:(?!\[action\][^\n]* id=take_prop)[\s\S])*?\[meal\][^\n]* swallowed item=minecraft:apple\b'
        )
        self.assertEqual(len(mid), 2)

    def test_scene_marks_accept_what_their_scene_claims(self):
        """The real marks of three scenes: one way out of the pit and then a meal, a night wake and the same parent's feed,
        one fallen young grabbed by the braid and saved."""
        scenes = {s['id']: s for s in life_record.get_catalogues()['scenes']}

        def happened(sid, *lines):
            cats = _fake_catalogues()
            cats['scenes'] = [scenes[sid]]
            with tempfile.TemporaryDirectory() as td:
                p = Path(td) / 'mark-1.log'
                p.write_text(''.join(_ev('marisa', 10, u, 100 + 10 * i, 0, 64, 0, cat, msg)
                                     for i, (u, cat, msg) in enumerate(lines)), encoding='utf-8')
                return bool(life_record.record_of(p, catalogues=cats)[1]['scenes']['happened'])

        jump = (U1, 'move', 'charged jump from=(0,62,0) to=(0,64,1)')
        earth = (U1, 'move', 'place earth item=minecraft:dirt at=BlockPos{x=0, y=64, z=0}')
        meal = (U1, 'meal', 'swallowed item=minecraft:bread')
        self.assertTrue(happened('egress_over', jump, meal))
        self.assertTrue(happened('egress_over', earth, meal))
        self.assertFalse(happened('egress_over', meal, earth))
        self.assertFalse(happened('egress_over', earth, (U2, 'meal', 'swallowed item=minecraft:bread')))
        self.assertFalse(happened('egress_over', earth, (U1, 'meal', 'food approach refused')))

        wake = (U1, 'sleep', 'end source=life cause=child_hungry night=true ticks=380')
        tired = (U1, 'sleep', 'end source=fatigue full=true cause=child_hungry night=true ticks=380')
        feed = (U1, 'family', f'feed started child={U2} carrying=0')
        self.assertTrue(happened('night_hungry_child', wake, feed))
        self.assertTrue(happened('night_hungry_child', tired, feed))
        self.assertFalse(happened('night_hungry_child', feed, wake))
        self.assertFalse(happened('night_hungry_child', wake, (U2, 'family', f'feed started child={U1}')))
        self.assertFalse(happened('night_hungry_child', (U1, 'sleep', 'end source=life cause=rested night=true'), feed))

        fell = (U2, 'incident', f'open id=water#2@100 cause=water subject={U2}')
        grab = (U1, 'action', f'start id=grab owner=drive:aquatic reach=braid hold=braid target={U2}')
        saved = (U1, 'aquatic', f'rescue end result=DONE outcome=set_down faller={U2} incident=water#2@100')
        self.assertTrue(happened('rescue_child', fell, grab, saved))
        self.assertFalse(happened('rescue_child', fell, (U1, 'action', f'start id=grab reach=mouth target={U2}'), saved))
        self.assertFalse(happened('rescue_child', fell, (U1, 'action', f'start id=grab reach=braid target={UP}'), saved))
        self.assertFalse(happened('rescue_child', fell, grab,
                                  (U1, 'aquatic', f'rescue end result=EXHAUSTED outcome=EXHAUSTED faller={U2}')))

    def test_distinct_actors_and_run_scope(self):
        import re
        log = ''.join([
            _tr({'v': 1, 't': 100, 'u': U1, 'k': 'pr', 'species': 'reimu', 'stage': 'adult'}),
            _tr({'v': 1, 't': 100, 'u': U2, 'k': 'pr', 'species': 'marisa', 'stage': 'adult'}),
            _ev('reimu', 10, U1, 110, 0, 64, 0, 'habitat', 'home chosen home=BlockPos{x=0, y=64, z=0}'),
            _ev('reimu', 10, U1, 120, 0, 64, 0, 'habitat', 'home chosen home=BlockPos{x=1, y=64, z=0}'),
        ])
        cats = _fake_catalogues()
        cats['scenes'] = [
            dict(
                id='two_homes', number='W-3', title='两户', field='biomes', window=2400, scope='run', distinct_actors=True,
                steps=(
                    ((re.compile(r'\[habitat\][^\n]* home chosen'),), ('habitat',), None, False),
                    ((re.compile(r'\[habitat\][^\n]* home chosen'),), ('habitat',), None, False),
                ),
                labels=('home1', 'home2'),
            ),
        ]
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / 'distinct-1.log'
            p.write_text(log, encoding='utf-8')
            _, rec = life_record.record_of(p, catalogues=cats)
            # Same actor U1 twice must NOT satisfy distinct_actors=True.
            self.assertEqual(rec['scenes']['happened'], [])
            # Adding U2 completes it across the run.
            p.write_text(log + _ev('marisa', 11, U2, 130, 80, 64, 80, 'habitat', 'home chosen home=BlockPos{x=80, y=64, z=80}'), encoding='utf-8')
            _, rec2 = life_record.record_of(p, catalogues=cats)
            self.assertEqual([s['id'] for s in rec2['scenes']['happened']], ['two_homes'])


if __name__ == '__main__':
    unittest.main()
