#!/usr/bin/env python
"""Unit tests for scripts/playtest_marks.py."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import playtest_marks as pm  # noqa: E402

Y_UUID = '00000000-0000-0000-0000-000000000001'
P_UUID = '00000000-0000-0000-0000-000000000099'


def _env(seq, tick, u, kind, win='meet', **body):
    row = {'v': 1, 'run': 'mark-sample', 'seq': seq, 't': tick, 'dim': 'minecraft:overworld', 'win': win, 'u': u, 'k': kind, 'src': 'server'}
    row.update(body)
    return json.dumps(row, ensure_ascii=False)


def _state(tick, pos, beh, face, **extra):
    st = {
        'tc': tick, 'p': pos, 'v': [0, 0, 0], 'yaw': 0, 'by': 0, 'hy': 0, 'g': True,
        'hc': False, 'vc': False, 'step': 0.5, 'w': False, 'wr': False, 'iw': False, 'iwr': False,
        'hp': 20, 'att': {'kind': 'free', 'host': None, 'spot': None, 'place': 'ground'},
        'veh': None, 'vp': None, 'act': None, 'int': None, 'goals': [], 'drive': None,
        'behavior': beh, 'animation': 'idle', 'animationStart': 0, 'face': face,
        'phase': '', 'waitElapsed': None, 'contactProgress': 0, 'careChewTicks': 0,
        'careParent': None, 'socialGreeting': None, 'defenseWait': None,
        'dailyContactTicks': 0, 'dailyGreetingWait': None, 'thermalRestTicks': 0,
        'sleeping': False, 'pitPhase': 'NONE', 'hold': {'mouth': [], 'mouthAuthority': 'components', 'carry': []},
        'dep': False, 'distress': False, 'waterPhase': 'NONE', 'stage': 'adult',
        'parents': {'mother': None, 'father': None}, 'partner': None, 'owner': None,
        'preg': False, 'lab': False, 'seen': [], 'person': None, 'home': None, 'nest': None,
        'need': {'nut': 80, 'en': 80, 'wet': 0}, 'scale': 1.0,
    }
    st.update(extra)
    return st


def _write_mark(root, mark_id, number, ts, sentence, with_trace=True):
    folder = Path(root) / mark_id
    folder.mkdir(parents=True)
    meta = {
        'schema': 1, 'id': mark_id, 'number': number, 'sentence': sentence,
        'time': ts, 'tick': 200, 'dimension': 'minecraft:overworld', 'commit': 'abc123456',
        'player': {'uuid': P_UUID, 'name': 'LabPlayer', 'pos': [0, 64, 10], 'yaw': 180, 'pitch': 0, 'look': [0, 0, -1]},
        'lookedAt': {'uuid': Y_UUID, 'name': 'Reimu', 'species': 'reimu', 'form': 'reimu_adult', 'stage': 'adult', 'distance': 10.0},
        'scene': 'meet', 'sceneNumber': 'MD-02', 'field': 'meadow',
        'nearby': [{
            'uuid': Y_UUID, 'name': 'Reimu', 'species': 'reimu', 'form': 'reimu_adult', 'stage': 'adult',
            'distance': 10.0, 'pos': [0, 64, 0], 'behavior': 'idle', 'face': 'happy', 'animation': 'idle',
            'traits': {'intelligence': 50, 'friendliness': 60, 'boldness': 40, 'attachment': 55, 'self_control': 45},
        }],
        'tailComplete': True,
    }
    (folder / 'mark.json').write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding='utf-8')
    if with_trace:
        rows = [
            _env(1, 160, None, 'win', scene='meet', field='meadow', start=160),
            _env(2, 160, Y_UUID, 'pr', species='reimu', form='reimu_adult', stage='adult', traits={}),
            _env(3, 160, P_UUID, 'pl', p=[0, 64, 10], name='LabPlayer', item=''),
            _env(4, 160, Y_UUID, 'st', st=_state(160, [0, 64, 0], 'idle', 'neutral')),
            _env(5, 180, Y_UUID, 'st', st={'tc': 180, 'p': [0, 64, 4], 'behavior': 'walk', 'face': 'happy'}),
            _env(6, 180, Y_UUID, 'ev', cat='arbiter', msg='speech queued event=hello', pos=[0, 64, 4], at=[]),
            _env(7, 200, Y_UUID, 'st', st={'tc': 200, 'p': [0, 64, 6], 'behavior': 'idle', 'face': 'happy'}),
            _env(8, 220, P_UUID, 'pl', p=[0, 64, 8]),
        ]
        (folder / 'trace.jsonl').write_text('\n'.join(rows) + '\n', encoding='utf-8')
        (folder / 'log.txt').write_text(
            f'[arbiter] reimu #1 uuid={Y_UUID} t=180 dim=minecraft:overworld pos=0, 64, 4 speech queued event=hello\n',
            encoding='utf-8',
        )
    return folder


class PlaytestMarksTest(unittest.TestCase):
    def test_list_newest_first_and_archive_done(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write_mark(root, '20261226-100000', 1, '2026-12-26T10:00:00+08:00', 'older issue', with_trace=False)
            _write_mark(root, '20261226-100500', 2, '2026-12-26T10:05:00+08:00', 'newer issue', with_trace=False)

            listed = pm.list_marks(root)
            self.assertEqual([m['id'] for m in listed], ['20261226-100500', '20261226-100000'])
            text = pm.format_list(listed)
            self.assertLess(text.index('newer issue'), text.index('older issue'))

            dst = pm.archive_mark(root, '20261226-100500')
            self.assertEqual(dst, root / 'done' / '20261226-100500')
            self.assertTrue((dst / 'mark.json').is_file())
            self.assertEqual([m['id'] for m in pm.list_marks(root)], ['20261226-100000'])

            with self.assertRaises(ValueError):
                pm.archive_mark(root, '../escape')

    def test_inspect_prints_story_and_behaviour_rules(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write_mark(root, '20261226-110000', 3, '2026-12-26T11:00:00+08:00', 'looked happy while walking')
            out = pm.inspect_mark(root, '20261226-110000')
            self.assertIn('looked happy while walking', out)
            self.assertIn('MD-02', out)
            self.assertIn('Reimu', out)
            self.assertIn('[lookedAt]', out)
            self.assertIn('beh=walk', out)
            self.assertIn('face=happy', out)
            self.assertIn('say="hello"', out)
            self.assertIn('2.0..10.0m', out)
            self.assertIn('behaviour_rules:', out)

    def test_inspect_shows_client_drawn_and_diffs(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            folder = _write_mark(root, '20261227-150000', 4, '2026-12-27T15:00:00+08:00', 'sliding while idle')
            rows = [
                {'k': 'head', 'schema': 1, 'markId': '20261227-150000', 'tick': 200,
                 'cost': {'samples': 15, 'avgUs': 4.2, 'maxUs': 12.5, 'ringRows': 16, 'faults': 1}},
                {'k': 'pl', 't': 160, 'fps': 58, 'fms': 17.2, 'pos': [0, 64, 10], 'yaw': 180, 'pitch': 0, 'look': [0, 0, -1]},
                {'k': 'pl', 't': 180, 'fps': 60, 'fms': 16.6, 'pos': [0, 64, 10], 'yaw': 180, 'pitch': 0, 'look': [0, 0, -1]},
            ]
            # Slide: moving on ground while playing idle for > 12 ticks, and drawn face != server face for > 20 ticks.
            for i in range(18):
                t = 160 + i * 2
                rows.append({
                    'k': 'dr', 't': t, 'pt': 0, 'ms': t * 50, 'f': i, 'u': Y_UUID, 'id': 7, 'sp': 'reimu',
                    'pos': [round(i * 0.12, 2), 64.0, 0.0], 'yaw': 90.0,
                    'clip': 'idle', 'phase': round(i * 0.1, 3), 'dur': 1.0, 'loop': True,
                    'spd': 0.06, 'str': 0.0, 'face': 'neutral', 'sFace': 'happy', 'sClip': 'idle',
                    'beh': 'walk', 'veh': False, 'op': 'NONE', 'gnd': True, 'hurt': False, 'water': False,
                    'on': True, 'bubble': 'hello', 'bLines': 1, 'bCut': False,
                })
            # Jump at t=196
            rows.append({
                'k': 'dr', 't': 196, 'pt': 0, 'ms': 196 * 50, 'f': 18, 'u': Y_UUID, 'id': 7, 'sp': 'reimu',
                'pos': [6.0, 64.0, 0.0], 'yaw': 90.0,
                'clip': 'idle', 'phase': 0.1, 'dur': 1.0, 'loop': True,
                'spd': 1.98, 'str': 0.0, 'face': 'neutral', 'sFace': 'happy', 'sClip': 'idle',
                'beh': 'walk', 'veh': False, 'op': 'NONE', 'gnd': True, 'hurt': False, 'water': False,
                'on': True, 'bubble': 'too long', 'bLines': 6, 'bCut': True,
            })
            (folder / 'client.jsonl').write_text('\n'.join(json.dumps(r) for r in rows) + '\n', encoding='utf-8')

            listed = pm.format_list(pm.list_marks(root))
            self.assertIn('client', listed)

            out = pm.inspect_mark(root, '20261227-150000')
            self.assertIn('ClientDrawn:', out)
            self.assertIn('fps=58..60', out)
            self.assertIn('[drawn] n=19 on=100.0%', out)
            self.assertIn('slide reimu #7', out)
            self.assertIn('face_differs reimu #7', out)
            self.assertIn('jump reimu #7', out)
            self.assertIn('bubble_cut reimu #7', out)

    def test_drawn_log_summary_worst_first(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / 'latest.log'
            lines = [
                '[14:51:00] [Render thread/WARN]: [drawn] slide reimu #1 uuid=u1 t=100 pos=0,64,0 clip=idle speed=0.060 stride=0.00 server=beh=walk,clip=idle,face=neutral for=14ticks',
                '[14:51:05] [Render thread/WARN]: [drawn] slide reimu #2 uuid=u2 t=200 pos=1,64,0 clip=idle speed=0.055 stride=0.00 server=beh=walk,clip=idle,face=neutral for=16ticks',
                '[14:51:10] [Render thread/WARN]: [drawn] slide marisa #3 uuid=u3 t=300 pos=2,64,0 clip=idle speed=0.050 stride=0.00 server=beh=walk,clip=idle,face=neutral for=12ticks',
                '[14:51:15] [Render thread/WARN]: [drawn] face_differs marisa #3 uuid=u3 t=400 pos=2,64,0 clip=waddle speed=0.040 stride=0.57 server=beh=walk,face=happy,drawn=neutral for=22ticks',
                '[14:51:20] [Server thread/INFO]: unrelated line',
            ]
            log.write_text('\n'.join(lines) + '\n', encoding='utf-8')
            hits = pm.parse_drawn_log(log)
            self.assertEqual(len(hits), 4)
            text = pm.format_drawn_summary(hits, log)
            self.assertIn('Drawn faults: 4', text)
            self.assertLess(text.index('slide'), text.index('face_differs'))
            self.assertLess(text.index('3  idle'), text.index('1  waddle'))


if __name__ == '__main__':
    unittest.main()
