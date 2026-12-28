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
    _ev('reimu', 10, U1, 125, 10, 64, 20, 'presentation',
        'lead refused semantic=sad.wrap_stuck row=sad_shake_endure_short_t60 lead=confused_small'),
    _ev('reimu', 10, U1, 130, 10, 64, 20, 'presentation',
        'fit reason=clip rule=M1 face=closed_smile clip=cower fit=cower family=joy intensity=1'),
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
])

SAMPLE_LOG_2 = ''.join([
    _tr({'v': 1, 't': 1000, 'u': U2, 'k': 'pr', 'species': 'marisa', 'stage': 'juvenile'}),
    _tr({'v': 1, 't': 1000, 'u': U2, 'k': 'st', 'st': {'p': [30.0, 64.0, 30.0], 'stage': 'juvenile', 'behavior': 'roam'}}),
    _ev('marisa', 11, U2, 1010, 30, 64, 30, 'intent', 'start id=forage_plant deadline=none commitment=NONE'),
    _ev('marisa', 11, U2, 1050, 31, 64, 30, 'intent', 'end id=forage_plant result=DONE reasons=[]'),
    _ev('marisa', 11, U2, 1060, 31, 64, 30, 'roam', 'drive evaluated gameTime=1060 from=idle to=forage:graze'),
    _ev('marisa', 11, U2, 1070, 31, 64, 30, 'presentation',
        'play semantic=joy.child_found row=joy_idle_fond_look_medium face=fond_look tone=warm line=child_found shown=true'),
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
        },
        performances={
            'joy.meal_joy': dict(family='joy', cause='meal', tag='glad'),
            'joy.child_found': dict(family='joy', cause='reunion', tag='glad'),
            'sad.wrap_stuck': dict(family='sad', cause='obstacle', tag='worry'),
            'fear.danger_alert': dict(family='fear', cause='danger', tag='fright'),
            'joy.shop_chosen': dict(family='joy', cause='achievement', tag='glad'),
        },
        row_clips={
            'joy_idle_open_smile_short': ('joy_hop',),
            'joy_idle_fond_look_medium': ('look_around',),
            'sad_shake_endure_short_t60': ('cower',),
        },
        clips={
            'joy_hop': dict(name='开心跳', family='日常生活'),
            'look_around': dict(name='张望', family='交流与情绪'),
            'cower': dict(name='畏缩', family='交流与情绪'),
            'tremble': dict(name='发抖', family='交流与情绪'),
            'beg': dict(name='乞求', family='宠物店与表情'),
        },
        faces={'happy': '开心', 'open_smile': '张嘴笑', 'fond_look': '慈爱'},
        dialogue_keys={
            'dialogue.mcyukkuri.original.reimu.adult.l2_cold_1': ('reimu.adult.l2_cold_1', ('cold_complaint',)),
            'dialogue.mcyukkuri.original.marisa.juv.h1': ('marisa.juv.h1', ('hunger_cry',)),
        },
        dialogue_events={'cold_complaint', 'hello', 'hunger_cry', 'mold_warn', 'shop_appeal', 'rule_accept'},
        scenes=[
            dict(
                id='dig_pair', number='T-01', title='挖洞测试', field='forage', window=2400,
                steps=(
                    ((re.compile(r'\[habitat\][^\n]* dig begin'),), ('habitat',), None),
                    ((re.compile(r'\[habitat\][^\n]* dig end[^\n]*outcome=claimed'),), ('habitat',), None),
                ),
                labels=('dig begin', 'dig end'),
            ),
            dict(
                id='forage_pair', number='T-02', title='觅食测试', field='forage', window=2400,
                steps=(
                    ((re.compile(r'\[forage\][^\n]* begin role=FAMILY'),), ('forage',), None),
                    ((re.compile(r'\[forage\][^\n]* deposit home='),), ('forage',), None),
                ),
                labels=('forage begin', 'forage deposit'),
            ),
            dict(
                id='never_scene', number='T-03', title='未发生测试', field='meadow', window=2400,
                steps=(((re.compile(r'\[predator\][^\n]* dive'),), ('predator',), None),),
                labels=('predator dive',),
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
            # row -> clip mapping populated joy_hop
            self.assertIn('joy_hop', h['clips'])
            self.assertIn('cower', h['clips'])
            # lead refused recorded as failed
            self.assertEqual(h['presentation_semantics']['sad.wrap_stuck']['failed'], 1)

            # Speech line deduplicated across [speech] line and [temperature] line=
            sl = h['speech_lines']['reimu.adult.l2_cold_1']
            self.assertEqual(sl['events'], 1)
            self.assertIn('cold_complaint', h['speech_events'])
            self.assertIn('hello', h['speech_events'])

            # Never-happened excludes player/pet/shop groups and omits seen items
            nv = rec1['never']
            self.assertEqual(nv['drives']['by_theme'], {'家庭育儿': ['family:call_child'], '觅食采集': ['forage:graze']})
            self.assertTrue(any('pet:' in k for k in nv['drives']['excluded']))
            self.assertEqual(nv['presentations']['by_theme'], {'危险与躲避': ['fear.danger_alert'], '重逢': ['joy.child_found']})
            self.assertTrue(nv['presentations']['excluded'])
            self.assertEqual(nv['clips']['by_theme'], {'交流与情绪': ['look_around(张望)', 'tremble(发抖)']})
            self.assertTrue(any('宠物店与表情' in k for k in nv['clips']['excluded']))
            self.assertEqual(nv['speech_events']['by_theme'], {'饮食与味道': ['hunger_cry'], '霉病与驱逐': ['mold_warn']})

            # Natural scenes
            sc = rec1['scenes']
            self.assertEqual([s['id'] for s in sc['happened']], ['dig_pair'])
            self.assertEqual([s['id'] for s in sc['partly']], ['forage_pair'])
            self.assertEqual(sc['partly'][0]['matched'], [0])
            self.assertEqual(sc['partly'][0]['missing'], [1])
            self.assertEqual([s['id'] for s in sc['never']], ['never_scene'])

            # Join two runs
            _, rec2 = life_record.record_of(p2, catalogues=cats)
            joined = life_record.join_records([rec1, rec2])
            self.assertEqual(joined['never']['drives']['by_theme'], {'家庭育儿': ['family:call_child']})
            self.assertEqual(joined['never']['presentations']['by_theme'], {'危险与躲避': ['fear.danger_alert']})
            self.assertEqual(joined['never']['clips']['by_theme'], {'交流与情绪': ['tremble(发抖)']})
            self.assertEqual(joined['never']['speech_events']['by_theme'], {'霉病与驱逐': ['mold_warn']})
            self.assertEqual([s['id'] for s in joined['scenes']['happened']], ['dig_pair'])
            self.assertEqual([s['id'] for s in joined['scenes']['partly']], ['forage_pair'])

            md = life_record.render_md(rec1)
            for heading in ('## 1. 触发概览', '## 2. 最常失败', '## 4. 从未触发', '## 5. 博物馆自然场景'):
                self.assertIn(heading, md)
            self.assertIn('dig_pair', md)


if __name__ == '__main__':
    unittest.main()
