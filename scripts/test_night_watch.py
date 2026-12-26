"""Unit tests for scripts/night_watch.py."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import behaviour_diff as bd
import behaviour_rules as br
import night_watch as nw


class NightWatchTest(unittest.TestCase):
    def test_pack_batches_isolates_long_and_caps_size(self):
        rows = [('huge', 72000), ('big', 28800), ('med1', 10000), ('med2', 10000), ('med3', 10000), ('med4', 10000)]
        rows += [(f'tiny_{i}', 1000) for i in range(30)]
        batches = nw.pack_batches(rows, max_ticks=36000, max_scenes=12, solo_ticks=18000)
        self.assertEqual(batches[0], ['huge'])
        self.assertEqual(batches[1], ['big'])
        flat = [s for b in batches for s in b]
        self.assertEqual(len(flat), len(rows))
        self.assertEqual(set(flat), {r[0] for r in rows})
        ticks = dict(rows)
        for b in batches[2:]:
            self.assertLessEqual(len(b), 12)
            self.assertLessEqual(sum(ticks[s] for s in b), 36000)

    def test_known_hits_acceptance_filter(self):
        known = [
            {'rule': 'face_clip_mismatch', 'scene': 'demo_a', 'match': 'sumo_shove', 'reason': 'intentional comedic face'},
            {'rule': 'repeated_remark', 'scene': '*', 'reason': 'global test waiver'},
        ]
        self.assertIsNotNone(nw.is_accepted({
            'rule': 'face_clip_mismatch', 'win': 'demo_a', 'actor_label': 'marisa/adult',
            'evidence': ['face=ashamed over clip=sumo_shove', 'x'], 'call_site': 'a.java:1',
        }, known))
        self.assertIsNone(nw.is_accepted({
            'rule': 'face_clip_mismatch', 'win': 'demo_b', 'actor_label': 'marisa/adult',
            'evidence': ['face=ashamed over clip=sumo_shove', 'x'], 'call_site': 'a.java:1',
        }, known))
        self.assertIsNotNone(nw.is_accepted({
            'rule': 'repeated_remark', 'win': 'any_scene', 'evidence': ['x'], 'call_site': '',
        }, known))
        with tempfile.TemporaryDirectory() as tmp:
            bad = Path(tmp) / 'bad.json'
            bad.write_text(json.dumps({'entries': [{'rule': 'x'}]}), encoding='utf-8')
            with self.assertRaises(ValueError):
                nw.load_known_hits(bad)

    def test_report_diff_and_empty_when_clean(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp) / 'nw'
            fp_store = Path(tmp) / 'fps'
            base_c, new_c = 'a' * 40, 'b' * 40
            base_dir = store / base_c
            new_dir = store / new_c
            (base_dir / 'runs/s1').mkdir(parents=True)
            (new_dir / 'runs/s1').mkdir(parents=True)

            hit_gone = {
                'rule': 'wrong_occasion_line', 'severity': 'high', 'tier': 'rule',
                'win': 'sc_a', 'tick': 100, 'actor': 'u1', 'actor_label': 'reimu/adult',
                'evidence': ['stench during CARRION at t=100', 'detail'], 'call_site': 'social/Cannibalism.java:932',
            }
            hit_new = {
                'rule': 'face_clip_mismatch', 'severity': 'high', 'tier': 'rule',
                'win': 'sc_a', 'tick': 220, 'actor': 'u2', 'actor_label': 'marisa/adult',
                'evidence': ['afraid during lunge_ram at t=220', 'detail'], 'call_site': 'intent/Drive.java:10',
            }
            hit_accepted = {
                'rule': 'repeated_remark', 'severity': 'med', 'tier': 'rule',
                'win': 'sc_a', 'tick': 300, 'actor': 'u2', 'actor_label': 'marisa/adult',
                'evidence': ['count_children_many 3x', 'detail'], 'call_site': '',
            }
            # Base run has hit_gone only; new run has hit_new (single seed -> likely_noise) + hit_accepted + one FLOOR fail.
            (base_dir / 'runs/s1/sc_a.behaviour.json').write_text(json.dumps({'hits': [hit_gone]}), encoding='utf-8')
            (base_dir / 'runs/s1/sc_a.result.json').write_text(json.dumps({'seed': 11, 'passed': True, 'failures': []}), encoding='utf-8')
            (new_dir / 'runs/s1/sc_a.behaviour.json').write_text(json.dumps({'hits': [hit_new, hit_accepted]}), encoding='utf-8')
            (new_dir / 'runs/s1/sc_a.result.json').write_text(
                json.dumps({'seed': 22, 'passed': False, 'problems': ['missing /\\[family\\][^\\n]* beat id=live_birth\\b/'],
                            'failures': [['fate drown: marisa', 'fate drown: [water] marisa t=500', 'FLOOR']]}),
                encoding='utf-8',
            )
            # Add a second scene that failed on base and passes now, plus a rule that repeats across 2 seeds.
            (base_dir / 'runs/s1/sc_b.behaviour.json').write_text(json.dumps({'hits': []}), encoding='utf-8')
            (base_dir / 'runs/s1/sc_b.result.json').write_text(json.dumps({'seed': 11, 'passed': False, 'problems': ['old fail']}), encoding='utf-8')
            (new_dir / 'runs/s1/sc_b.behaviour.json').write_text(json.dumps({'hits': []}), encoding='utf-8')
            (new_dir / 'runs/s1/sc_b.result.json').write_text(json.dumps({'seed': 22, 'passed': True, 'failures': []}), encoding='utf-8')
            (new_dir / 'runs/s2').mkdir(parents=True)
            (new_dir / 'runs/s2/sc_a.behaviour.json').write_text(json.dumps({'hits': [hit_new]}), encoding='utf-8')
            (new_dir / 'runs/s2/sc_a.result.json').write_text(json.dumps({'seed': 23, 'passed': False, 'problems': ['missing /\\[family\\][^\\n]* beat id=live_birth\\b/'], 'failures': []}), encoding='utf-8')
            # Identical fingerprints so changed_scenes is empty.
            fp = {'schema': 1, 'scene': 'sc_a', 'seed': 11, 'win_start': 0, 'duration_ticks': 500, 'roles': {}}
            (base_dir / 'runs/s1/sc_a.fingerprint.json').write_text(json.dumps(fp), encoding='utf-8')
            (new_dir / 'runs/s1/sc_a.fingerprint.json').write_text(json.dumps(dict(fp, seed=22)), encoding='utf-8')

            nw.collect_commit_artifacts(base_dir, base_c, fp_store=fp_store)
            nw.collect_commit_artifacts(new_dir, new_c, fp_store=fp_store)
            known = [{'rule': 'repeated_remark', 'scene': 'sc_a', 'reason': 'reviewed'}]
            report = nw.build_report(
                new_commit=new_c, new_worktree=Path(tmp), new_run_dir=new_dir,
                known_entries=known, base_commit=base_c, store=store, fp_store=fp_store,
                scene_titles={'sc_a': '测试场景甲', 'sc_b': '测试场景乙'},
            )
            self.assertEqual(len(report['regressed_scenes']), 1)
            self.assertEqual(report['regressed_scenes'][0]['scene'], 'sc_a')
            self.assertEqual(len(report['fixed_scenes']), 1)
            self.assertEqual(report['fixed_scenes'][0]['scene'], 'sc_b')
            self.assertEqual(len(report['new_hits']), 1)
            self.assertEqual(report['new_hits'][0]['rule'], 'face_clip_mismatch')
            self.assertEqual(report['new_hits'][0]['status'], 'new')  # 2 seeds beat noise gate!
            self.assertEqual(report['new_hits'][0]['call_site'], 'intent/Drive.java:10')
            self.assertIn('sc_a', report['new_hits'][0]['rerun'])
            self.assertEqual(len(report['gone_hits']), 1)
            self.assertEqual(report['gone_hits'][0]['rule'], 'wrong_occasion_line')
            self.assertEqual(report['same_hits'], [])
            self.assertEqual(len(report['floor_failures']), 1)
            self.assertEqual(report['accepted_suppressed'], 1)
            html = nw.render_html(report)
            self.assertIn('夜间巡检', html)
            self.assertIn('测试场景甲', html)
            self.assertIn('测试场景乙', html)
            self.assertIn('一、变差了：原来通过，现在失败', html)
            self.assertIn('原来失败，现在通过', html)
            self.assertLess(html.index('一、变差了：原来通过，现在失败'), html.index('二、明显变多的新问题'))
            self.assertIn('底线', html)
            self.assertIn('python scripts/colab_smoke.py --seed', html)
            self.assertNotIn('intent/Drive.java', html)

            # Single-seed hit without rule growth goes to closed "可能只是偶然".
            single_dir = store / ('d' * 40)
            (single_dir / 'runs/s1').mkdir(parents=True)
            (single_dir / 'runs/s1/sc_a.behaviour.json').write_text(json.dumps({'hits': [hit_new]}), encoding='utf-8')
            (single_dir / 'runs/s1/sc_a.result.json').write_text(json.dumps({'seed': 44, 'passed': True, 'failures': []}), encoding='utf-8')
            (single_dir / 'runs/s1/sc_a.fingerprint.json').write_text(json.dumps(dict(fp, seed=44)), encoding='utf-8')
            nw.collect_commit_artifacts(single_dir, 'd' * 40, fp_store=fp_store)
            single_rep = nw.build_report(
                new_commit='d' * 40, new_worktree=Path(tmp), new_run_dir=single_dir,
                known_entries=known, base_commit=base_c, store=store, fp_store=fp_store,
                scene_titles={'sc_a': '测试场景甲'},
            )
            self.assertEqual(single_rep['new_hits'][0]['status'], 'likely_noise')
            single_html = nw.render_html(single_rep)
            self.assertIn('可能只是偶然（1 项', single_html)
            self.assertIn('一切正常', single_html)

            # Empty/clean report produces the all-clear banner.
            clean_dir = store / ('c' * 40)
            (clean_dir / 'runs/s1').mkdir(parents=True)
            (clean_dir / 'runs/s1/sc_a.behaviour.json').write_text(json.dumps({'hits': [hit_accepted]}), encoding='utf-8')
            (clean_dir / 'runs/s1/sc_a.result.json').write_text(json.dumps({'seed': 33, 'passed': True, 'failures': []}), encoding='utf-8')
            (clean_dir / 'runs/s1/sc_a.fingerprint.json').write_text(json.dumps(dict(fp, seed=33)), encoding='utf-8')
            nw.collect_commit_artifacts(clean_dir, 'c' * 40, fp_store=fp_store)
            clean_report = nw.build_report(
                new_commit='c' * 40, new_worktree=Path(tmp), new_run_dir=clean_dir,
                known_entries=known, base_commit='c' * 40, store=store, fp_store=fp_store,
                scene_titles={'sc_a': '测试场景甲'},
            )
            self.assertEqual(clean_report['new_hits'], [])
            self.assertEqual(clean_report['changed_scenes'], [])
            self.assertEqual(clean_report['floor_failures'], [])
            self.assertIn('一切正常', nw.render_html(clean_report))

    def test_uncompared_scene_not_falsely_marked_gone(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp) / 'nw'
            fp_store = Path(tmp) / 'fps'
            base_c, new_c = '1' * 40, '2' * 40
            for c, sc in ((base_c, 'only_base'), (new_c, 'only_new')):
                d = store / c / 'runs/s1'
                d.mkdir(parents=True)
                (d / f'{sc}.behaviour.json').write_text(json.dumps({
                    'hits': [{'rule': 'clip_bounce', 'severity': 'med', 'tier': 'rule', 'win': sc, 'tick': 10, 'actor': 'u', 'actor_label': '', 'evidence': ['a', 'b'], 'call_site': ''}]
                }), encoding='utf-8')
                (d / f'{sc}.result.json').write_text(json.dumps({'seed': 1, 'failures': []}), encoding='utf-8')
                nw.collect_commit_artifacts(store / c, c, fp_store=fp_store)
            rep = nw.build_report(new_c, Path(tmp), store / new_c, [], base_commit=base_c, store=store, fp_store=fp_store)
            self.assertEqual(rep['gone_hits'], [])
            self.assertEqual(rep['new_hits'][0]['status'], 'no_baseline')

    def test_scene_change_zh_plain_chinese(self):
        self.assertEqual(
            nw._scene_change_zh({'sentence': 'hold face closed_smile share 21% -> 100% (+153 more)'}),
            '有角色表情 “闭眼笑” 占比 21% -> 100%（另 153 处）',
        )
        self.assertEqual(
            nw._scene_change_zh({'sentence': 'born:marisa total_move 81.2m -> 8.0m (+115 more)'}),
            '新生魔理沙总移动 81.2m -> 8.0m（另 115 处）',
        )
        self.assertEqual(
            nw._scene_change_zh({'sentence': 'hold no longer has fate death (100% -> 0%) (+95 more)'}),
            '有角色不再出现 意外死亡（另 95 处）',
        )
        self.assertEqual(
            nw._scene_fail_sentence_zh(['missing /\\[social\\][^\\n]*uuid=3e4fea5a-d639-265d-7038-3f0803f06b7d [^\\n]*bully strike/']),
            '缺少预期的社交环节',
        )
        self.assertEqual(
            nw._scene_fail_sentence_zh(['missing /\\[choreo\\][^\\n]* beat id=live_birth\\b/']),
            '没出现预期的“live_birth”过程',
        )

    def test_dynamic_max_slots_safe_default(self):
        self.assertEqual(nw.dynamic_max_slots(4), 4)
        self.assertGreaterEqual(nw.dynamic_max_slots(None), 1)
        # Ensure parallel fingerprint store locking works without dropping entries.
        with tempfile.TemporaryDirectory() as tmp:
            fp_store = Path(tmp)
            for i in range(5):
                bd.record_fingerprints('c', [{'schema': 1, 'scene': f's{i}', 'seed': i, 'win_start': 0, 'duration_ticks': 10, 'roles': {}}], store=fp_store)
            loaded = bd.load_commit_store('c', store=fp_store)
            self.assertEqual(len(loaded), 5)

    def test_persistence_metrics_and_compare_delta(self):
        records = [
            {'k': 'ev', 't': 100, 'u': 'u1', 'cat': 'family', 'msg': 'drive evaluated gameTime=100 from=null to=family:land_search top=[land_search:80]'},
            {'k': 'ev', 't': 120, 'u': 'u1', 'cat': 'person', 'msg': 'drive evaluated gameTime=120 from=family:land_search to=person:keep_off@p1 top=[keep_off@p1:85!urgent]'},
            {'k': 'ev', 't': 139, 'u': 'u1', 'cat': 'person', 'msg': 'drive ended key=person:keep_off@p1 reason=ineligible held=19'},
            {'k': 'ev', 't': 140, 'u': 'u1', 'cat': 'family', 'msg': 'drive evaluated gameTime=140 from=person:keep_off@p1 to=family:land_search top=[land_search:80]'},
            {'k': 'ev', 't': 155, 'u': 'u1', 'cat': 'care', 'msg': 'drive declined key=care:gather_leaves refused=true'},
            {'k': 'ev', 't': 200, 'u': 'u1', 'cat': 'forage', 'msg': 'drive evaluated gameTime=200 from=null to=forage:graze top=[graze:12]'},
            {'k': 'ev', 't': 202, 'u': 'u1', 'cat': 'forage', 'msg': 'drive evaluated gameTime=202 from=forage:graze to=null top=[]'},
            {'k': 'ev', 't': 120, 'u': 'u1', 'cat': 'intent', 'msg': 'end id=child_search result=INTERRUPTED reasons=[]'},
            {'k': 'ev', 't': 150, 'u': 'u1', 'cat': 'intent', 'msg': 'end id=forage_plant outcome=EXHAUSTED reasons=[]'},
            {'k': 'pf', 't': 100, 'u': 'u1', 'shown': True, 'facts': {'line': 'cold'}},
            {'k': 'pf', 't': 240, 'u': 'u1', 'shown': True, 'facts': {'line': 'cold'}},
            {'k': 'pf', 't': 1300, 'u': 'u1', 'shown': True, 'facts': {'line': 'cold'}},
        ]
        raw = (
            '[speech] marisa #1 uuid=11111111-1111-1111-1111-111111111111 t=100 dim=minecraft:overworld pos=0, 64, 0 line event=cold line=a key=k until=140 voiceTier=adult shown=x\n'
            '[speech] marisa #1 uuid=11111111-1111-1111-1111-111111111111 t=260 dim=minecraft:overworld pos=0, 64, 0 line event=cold line=a key=k until=300 voiceTier=adult shown=x\n'
            '[speech] marisa #1 uuid=11111111-1111-1111-1111-111111111111 t=1200 dim=minecraft:overworld pos=0, 64, 0 line event=cold line=a key=k until=1240 voiceTier=adult shown=x\n'
        )
        m = br.compute_persistence_metrics(records, raw)
        self.assertEqual(m['window_ticks'], 1201)
        self.assertEqual(m['drive_switches'], 2)
        self.assertEqual(m['drive_switches_under_3s'], 2)
        self.assertEqual(m['drive_switches_under_3s_valid'], 1)
        self.assertEqual(m['drive_switches_under_3s_fault'], 1)
        self.assertEqual(m['drive_fault_pairs'], [['person:keep_off', 'family:land_search', 'ineligible', 1]])
        self.assertEqual(m['drive_declined_total'], 1)
        self.assertEqual(m['drive_declined_by_key'], {'care:gather_leaves': 1})
        self.assertEqual(m['drive_back_and_forth_10s'], 1)
        self.assertEqual(m['drive_null_graze'], 2)
        self.assertEqual(m['intent_interrupted_by_kind'], {'child_search': 1})
        self.assertEqual(m['lines_shown'], 3)
        self.assertEqual(m['same_line_within_30s'], 1)
        self.assertEqual(m['same_line_median_gap_s'], 7.0)
        self.assertEqual(m['spoken_lines'], 3)
        self.assertEqual(m['spoken_same_line_within_30s'], 1)
        self.assertEqual(m['spoken_same_line_median_gap_s'], 8.0)

        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp) / 'nw'
            fp_store = Path(tmp) / 'fps'
            base_c, new_c = '1' * 40, '2' * 40
            for c, metric in ((base_c, m), (new_c, br.compute_persistence_metrics(records[:1] + records[9:]))):
                d = store / c / 'runs/s1'
                d.mkdir(parents=True)
                (d / 'sc_a.behaviour.json').write_text(json.dumps({'hits': [], 'metrics': metric}), encoding='utf-8')
                (d / 'sc_a.result.json').write_text(json.dumps({'seed': 1, 'passed': True, 'failures': []}), encoding='utf-8')
                nw.collect_commit_artifacts(store / c, c, fp_store=fp_store)
            rep = nw.build_report(new_c, Path(tmp), store / new_c, [], base_commit=base_c, store=store, fp_store=fp_store)
            self.assertEqual(rep['metrics_compare']['delta']['drive_switches_under_3s'], -2)
            self.assertEqual(rep['metrics_compare']['delta']['drive_switches_under_3s_fault'], -1)
            self.assertEqual(rep['metrics_compare']['delta']['intent_interrupted_total'], -1)
            html = nw.render_html(rep)
            self.assertIn('行为持续与台词重复统计', html)
            self.assertIn('（-2）', html)


if __name__ == '__main__':
    unittest.main()
