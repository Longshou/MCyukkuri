"""Pipeline negative controls and a real independent-package Git merge."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import export as pipeline
import export_registry as registry


class ExportTests(unittest.TestCase):
    def setUp(self):
        tmp = pipeline.ROOT/'.local/tmp'
        tmp.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=tmp, prefix='export-test-')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def seed(self):
        pipeline.write(self.root/'art/runtime-sources.json', {'existing': {'source': 'a'}})
        pipeline.write(self.root/'art/catalog.json', {'categories': [dict(id='motions', label='动作', families=[])]})
        registry.import_registries(self.root)

    def test_dependencies_and_cycle(self):
        rows = {'a': dict(id='a', deps=['b']), 'b': dict(id='b', deps=[])}
        self.assertEqual([r['id'] for r in pipeline.ordered(rows, ['a', 'b'])], ['b', 'a'])
        rows['b']['deps'] = ['a']
        with self.assertRaisesRegex(ValueError, 'cycle'):
            pipeline.ordered(rows, ['a'])

    def test_changed_source_and_transitive_consumers(self):
        rows = {'a': dict(sources=['source/'], deps=[]), 'b': dict(sources=[], deps=['a']),
                'c': dict(sources=[], deps=['b']), 'other': dict(sources=['another/'], deps=[])}
        self.assertEqual(pipeline.affected(rows, ['source/deleted.json']), {'a', 'b', 'c'})
        self.assertFalse(pipeline.affected(rows, ['source-other/a']))

    def test_selected_producer_order_without_rebuilding_accepted_sources(self):
        rows = {'source': dict(id='source', sources=['recipe/'], deps=[]),
                'owner': dict(id='owner', sources=[], deps=[], after=['source']),
                'consumer': dict(id='consumer', sources=[], deps=['owner'])}
        self.assertEqual(pipeline.affected(rows, ['recipe/data.json']), set(rows))
        self.assertEqual([r['id'] for r in pipeline.ordered(rows, ['consumer'])], ['owner', 'consumer'])
        self.assertEqual([r['id'] for r in pipeline.ordered(rows, ['consumer', 'source'])], ['source', 'owner', 'consumer'])

    def test_real_source_selection_uses_posix_package_and_declared_inputs(self):
        rows = pipeline.table()
        selected = pipeline.affected(rows, ['standards/yukkuri-library/drafts/cold-storage/recipe.json'])
        self.assertIn('source:standards/yukkuri-library/drafts/cold-storage/build.py', selected)
        self.assertNotIn('source:standards/yukkuri-library/build.py', selected)
        selected = pipeline.affected(rows, ['standards/yukkuri-v1/profiles/growth.json'])
        self.assertIn('family-assets', selected)
        selected = pipeline.affected(rows, ['scripts/export_rounded_runtime.py'])
        self.assertTrue({'rounded', 'placement-fit', 'braid-water-rescue', 'motion-corrections'} <= selected)
        pipeline.ordered(rows, sorted(selected))  # whole declared producer graph must be acyclic

    def test_no_check_never_executes(self):
        row = pipeline.exporter('unsafe', 'missing.py', [], check=None)
        with patch.object(pipeline.subprocess, 'run', side_effect=AssertionError('must not execute')):
            self.assertEqual(pipeline.run(row, True, self.root)['status'], 'NO CHECK')

    def test_failure_is_reported(self):
        row = pipeline.exporter('failure', 'scripts/export.py', [])
        with patch.object(pipeline.subprocess, 'run', return_value=subprocess.CompletedProcess([], 7)):
            self.assertEqual(pipeline.run(row, True, self.root)['status'], 'FAIL')

    def test_failed_check_continues_independent_checks_and_exits_nonzero(self):
        rows = {key: pipeline.exporter(key, 'scripts/export.py', []) for key in ('broken', 'independent')}
        visited = []
        def check(row, *_):
            visited.append(row['id'])
            return dict(id=row['id'], status='FAIL' if row['id']=='broken' else 'PASS', seconds=0, detail='control')
        with patch.object(pipeline, 'table', return_value=rows), patch.object(pipeline, 'run', side_effect=check), \
             patch.object(registry, 'registries'), patch('sys.argv', ['export.py', '--check', '--report', str(self.root/'result.json')]):
            self.assertEqual(pipeline.main(), 1)
        self.assertEqual(visited, ['broken', 'independent'])

    def test_missing_program_is_a_failed_row(self):
        row = pipeline.exporter('node', 'scripts/export_placement_fit.cjs', [])
        with patch.object(pipeline.subprocess, 'run', side_effect=FileNotFoundError('node missing')):
            self.assertEqual(pipeline.run(row, True, self.root)['status'], 'FAIL')

    def test_concurrent_checks_keep_all_failures_and_declared_report_order(self):
        import threading
        rows = {key: pipeline.exporter(key, 'scripts/export.py', []) for key in ('broken', 'independent')}
        together = threading.Barrier(2)
        def check(row, readonly, _):
            self.assertTrue(readonly)
            together.wait(timeout=5)
            return dict(id=row['id'], status='FAIL' if row['id']=='broken' else 'PASS', seconds=0, detail='control')
        with patch.object(pipeline, 'table', return_value=rows), patch.object(pipeline, 'run', side_effect=check), \
             patch.object(registry, 'registries'), patch('sys.argv', ['export.py', '--check', '--jobs', '2', '--report', str(self.root/'result.json')]):
            self.assertEqual(pipeline.main(), 1)
        result = registry.load(self.root/'result.json')
        self.assertEqual([r['id'] for r in result], ['broken', 'independent', 'registries'])
        self.assertEqual([r['status'] for r in result], ['FAIL', 'PASS', 'PASS'])

    def test_concurrency_rejects_writes_and_nonpositive_worker_count(self):
        import contextlib
        import io
        for args in (['--family', 'rare-forms', '--jobs', '2'], ['--check', '--jobs', '0']):
            with self.subTest(args=args), patch('sys.argv', ['export.py', *args]), \
                 contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as error:
                pipeline.main()
            self.assertEqual(error.exception.code, 2)

    def test_declared_audio_dependencies_use_shared_checkout(self):
        row = pipeline.exporter('audio', 'scripts/build_ecology_audio.py', [])
        row['pythonpath'] = '.local/python-audio'
        with patch.object(pipeline, 'shared_checkout', return_value=self.root), \
             patch.object(pipeline.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0)) as execute:
            self.assertEqual(pipeline.run(row, True, self.root)['status'], 'PASS')
        import os
        self.assertEqual(execute.call_args.kwargs['env']['PYTHONPATH'].split(os.pathsep)[0], str(self.root/'.local/python-audio'))

    def test_motion_check_uses_readonly_exporter_mode(self):
        import argparse
        beats = self.root/'beats.txt'
        beats.write_bytes(b'0s start\n0.15s next\n')
        args = argparse.Namespace(beats=beats, clips=['call_child'], check=True, report=self.root/'results.json')
        with patch.object(pipeline, 'run', return_value={'status': 'FAIL'}) as execute:
            self.assertEqual(pipeline.motion(args, pipeline.table()), 1)
        self.assertTrue(execute.call_args.args[1], 'motion --check must not export runtime assets')

    def test_motion_models_keep_separate_evidence_and_export_once(self):
        import argparse
        beats = self.root/'beats.txt'
        beats.write_text('0s start\n20t peak\n', encoding='utf-8')
        args = argparse.Namespace(beats=beats, clips=['wake'], check=False,
            model=['reimu', 'marisa'], metrics='tilt,pass', context=self.root/'context.json', water=None,
            report=self.root/'results.json')
        pipeline.write(args.context, {})
        response = json.dumps({'results': [{'verdict': 'pass'}]})+'\n'
        with patch.object(pipeline, 'run', return_value={'status': 'PASS'}) as export, \
             patch.object(registry, 'prepare_export'), patch.object(registry, 'finish_export'), \
             patch.object(pipeline, '_stamp_after_pass'), \
             patch.object(pipeline.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0,
                 stdout=response*2, stderr='')) as execute:
            self.assertEqual(pipeline.motion(args, pipeline.table()), 0)
        self.assertEqual(export.call_count, 1)
        self.assertEqual(export.call_args.args[0]['id'], 'life')
        calls = execute.call_args_list
        previews = [call.args[0] for call in calls if 'preview.py' in ' '.join(call.args[0])]
        poses = [call for call in calls if 'pose_check.py' in ' '.join(call.args[0])]
        self.assertEqual([command[3] for command in previews],
                         ['motion-wake-reimu', 'motion-wake-marisa'])
        for model, call in zip(args.model, poses):
            requests = [json.loads(line) for line in call.kwargs['input'].splitlines()]
            self.assertEqual([r['model'] for r in requests], [model, model])
            self.assertEqual([r['t'] for r in requests], ['0.0', '1.0'])
            self.assertEqual(requests[0]['metric'], ['tilt', 'pass'])
            self.assertEqual((self.root/'motion/wake'/model/'metrics.jsonl').read_text(), response*2)

    def test_comma_separated_models_are_expanded(self):
        beats = self.root/'beats.txt'
        beats.write_text('0s start\n20t peak\n', encoding='utf-8')
        response = json.dumps({'results': [{'verdict': 'pass'}]})+'\n'
        argv = ['export.py', 'motion', 'wake', '--beats', str(beats), '--model', 'reimu,marisa',
                '--report', str(self.root/'results.json')]
        with patch('sys.argv', argv), patch.object(pipeline, 'run', return_value={'status': 'PASS'}), \
             patch.object(registry, 'prepare_export'), patch.object(registry, 'finish_export'), \
             patch.object(pipeline, '_stamp_after_pass'), \
             patch.object(pipeline.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0,
                 stdout=response*2, stderr='')):
            self.assertEqual(pipeline.main(), 0)
        for model in ('reimu', 'marisa'):
            self.assertEqual((self.root/'motion/wake'/model/'metrics.jsonl').read_text(), response*2)

    def test_motion_model_error_preserves_reason_and_checks_remaining_models(self):
        import argparse
        import contextlib
        import io
        beats = self.root/'beats.txt'
        beats.write_text('0s start\n', encoding='utf-8')
        args = argparse.Namespace(beats=beats, clips=['wake'], check=False,
            model=['house_marisa', 'reimu'], metrics='tilt', context=None, water=None,
            report=self.root/'results.json')
        responses = iter(['{"error":"incompatible house_ecology for house_marisa"}\n',
                          '{"results":[{"verdict":"pass"}]}\n'])
        def run(command, **kwargs):
            return subprocess.CompletedProcess(command, 0,
                stdout=next(responses) if '--serve' in command else '', stderr='')
        output = io.StringIO()
        with patch.object(pipeline, 'run', return_value={'status': 'PASS'}), \
             patch.object(registry, 'prepare_export'), patch.object(registry, 'finish_export'), \
             patch.object(pipeline, '_stamp_after_pass'), \
             patch.object(pipeline.subprocess, 'run', side_effect=run), contextlib.redirect_stdout(output):
            self.assertEqual(pipeline.motion(args, pipeline.table()), 2)
        self.assertIn('wake/house_marisa: pose service error', output.getvalue())
        self.assertIn('incompatible house_ecology for house_marisa', output.getvalue())
        self.assertTrue((self.root/'motion/wake/reimu/metrics.jsonl').exists())

    def test_failed_selected_source_blocks_owner_but_not_independent_export(self):
        self.seed()
        rows = {key: pipeline.exporter(key, 'scripts/export.py', []) for key in ('source', 'owner', 'independent')}
        rows['owner']['after'] = ['source']
        visited = []
        def execute(row, *_):
            visited.append(row['id'])
            return dict(id=row['id'], status='FAIL' if row['id']=='source' else 'PASS', seconds=0, detail='control')
        args = ['export.py', '--family', 'source', '--family', 'owner', '--family', 'independent',
                '--report', str(self.root/'result.json')]
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=execute), patch.object(registry, 'registries'), \
             patch.object(registry, 'import_registries'), patch('sys.argv', args):
            self.assertEqual(pipeline.main(), 1)
        self.assertEqual(visited, ['source', 'independent'])
        self.assertEqual(json.loads((self.root/'result.json').read_text())[1]['status'], 'BLOCKED')

    def test_tilt_gate_measures_composed_lean_across_the_clip(self):
        from motion_gate import check_body
        data = dict(bones=[dict(name='root')])
        idle = dict(tracks=[])
        clip = dict(duration=1, loop=False, tracks=[dict(bone=0, channel='rotation',
                    keys=[[0, 0, 0, 0], [.37, 30, 0, 0], [1, 0, 0, 0]])])
        self.assertTrue(check_body(pipeline.ROOT, 'reimu', 'broken', data, clip, idle))
        clip['tracks'][0]['keys'][1] = [.37, 6, 180, -6]
        self.assertFalse(check_body(pipeline.ROOT, 'reimu', 'yaw_only', data, clip, idle))
        # A yawed clip can carry large Euler channels while leaning under 12 (composed tilt, not channel sum).
        clip['tracks'][0]['keys'] = [[0, -34.99, 74.65, -33.94], [.37, -36.02, 75.04, -34.94], [1, -34.99, 74.65, -33.94]]
        self.assertFalse(check_body(pipeline.ROOT, 'reimu', 'yawed', data, clip, idle))
        # bank_beckon leans sideways 21..24.7 deg over the bank edge (approved tilt_max 26 with tilt_why).
        clip['tracks'][0]['keys'] = [[0, -56.9, 64.9, -56.1], [.37, -60.2, 62.1, -59.7], [1, -56.9, 64.9, -56.1]]
        self.assertTrue(check_body(pipeline.ROOT, 'marisa', 'bank_beckon', data, clip, idle))
        clip['parameters'] = dict(tilt_max=26, tilt_why='approved side lean over bank edge')
        self.assertFalse(check_body(pipeline.ROOT, 'marisa', 'bank_beckon', data, clip, idle))
        clip.pop('parameters')
        clip['tracks'][0]['keys'] = [[0, 0, 0, 0], [.37, 12.1, 0, 0], [1, 0, 0, 0]]
        self.assertTrue(check_body(pipeline.ROOT, 'reimu', 'over', data, clip, idle))
        clip['tracks'][0]['keys'][1] = [.37, 11.9, 0, 0]
        self.assertFalse(check_body(pipeline.ROOT, 'reimu', 'under', data, clip, idle))
        # A clip's written tilt_max (with tilt_why) is the only way past the budget, as in PoseChecks.tilt.
        clip['tracks'][0]['keys'][1] = [.37, 30, 0, 0]
        clip['parameters'] = dict(tilt_max=31, tilt_why='test')
        self.assertFalse(check_body(pipeline.ROOT, 'reimu', 'allowed', data, clip, idle))

    def test_contact_gate_measures_the_lowest_point_between_grounded_keys(self):
        import numpy as np
        from motion_gate import check_contact
        # A 2-unit cube turning about its centre: grounded at 0 and 90 degrees, but the game's per-channel interpolation leaves
        # its corner 1 - sqrt(2) = -0.414 below the floor at 45 degrees.
        cube = np.array([[x, y, z] for x in (-1, 1) for y in (0, 2) for z in (-1, 1)], dtype=float)
        clip = dict(duration=1, loop=False, tracks=[dict(bone=0, channel='rotation', keys=[[0, 0, 0, 0], [1, 90, 0, 0]])])
        self.assertTrue(check_contact('roll', 'cube', cube, [0, 1, 0], clip, 0, .1))
        # Keying the grounded 45-degree pose halves the spans; what is left is the smaller chord inside each.
        clip['tracks'] = [dict(bone=0, channel='rotation', keys=[[0, 0, 0, 0], [.5, 45, 0, 0], [1, 90, 0, 0]]),
                          dict(bone=0, channel='position', keys=[[0, 0, 0, 0], [.5, 0, 2**.5-1, 0], [1, 0, 0, 0]])]
        self.assertFalse(check_contact('keyed', 'cube', cube, [0, 1, 0], clip, 0, .12))
        self.assertTrue(check_contact('keyed', 'cube', cube, [0, 1, 0], clip, 0, .05))
        # An authored hop is keyed, so its lift stays on the line between its keys and is not a contact drift.
        clip['tracks'] = [dict(bone=0, channel='position', keys=[[0, 0, 0, 0], [.5, 0, 2, 0], [1, 0, 0, 0]])]
        self.assertFalse(check_contact('hop', 'cube', cube, [0, 1, 0], clip, 0, .01))

    def test_support_parts_leave_out_decal_cards_and_side_locks(self):
        import runpy
        support = runpy.run_path(str(pipeline.ROOT/'standards/yukkuri-library/motions/variants/contact-safe/author.py'))['support_part']
        # Reimu's side locks lie on the floor and carry nothing. Decal cards reach past the curved skin with transparent corners (rounded_rump_mark: 20 of 32 x 32 texels opaque).
        for name in ('rounded_rump_mark', 'bean_rear_mark', 'face_mouth', 'face_tear_left', 'puff_left', 'tied_lock_1', 'lock_tip_1', 'cuff_hem_1'):
            self.assertFalse(support(dict(name=name, anatomy='')), name)
        self.assertFalse(support(dict(name='mamu', anatomy='mamu')))
        for name in ('rounded_body_surface', 'house_rump_core', 'bow_hem_-1', 'back_lock_0'):
            self.assertTrue(support(dict(name=name, anatomy='')), name)

    def test_support_points_add_only_the_painted_texels_of_marks(self):
        import runpy
        import numpy as np
        from placement_fit import fitted
        author = runpy.run_path(str(pipeline.ROOT/'standards/yukkuri-library/motions/variants/contact-safe/author.py'))
        mesh = fitted(pipeline.ROOT/'src/main/resources/assets/mcyukkuri/yukkuri/reimu.json')
        mark = next(p for p in mesh['parts'] if p['name'] == 'rounded_rump_mark')
        inked = author['painted_points'](mesh, mark)
        raw = np.array(mesh['vertices'][mark['start']*8:(mark['start']+mark['count'])*8]).reshape(-1, 8)
        self.assertTrue(inked)
        self.assertGreater(len(raw), 0)
        # The card's rectangle is not all ink: fewer painted corners than a full 33 x 33 lattice, all within its box.
        self.assertLess(len(inked), 33*33)
        self.assertGreaterEqual(min(p[1] for p in inked), raw[:, 1].min()-1e-6)
        self.assertLessEqual(max(p[1] for p in inked), raw[:, 1].max()+1e-6)

    def test_tilt_gate_composes_root_and_body_motion(self):
        from motion_gate import check_body
        data = dict(bones=[dict(name='root'), dict(name='body_motion')])
        idle = dict(tracks=[])
        clip = dict(duration=1, loop=False, tracks=[dict(bone=1, channel='rotation', keys=[[0, -18, 0, 0]])])
        self.assertTrue(check_body(pipeline.ROOT, 'remilia', 'dive', data, clip, idle))
        # Each bone is under the budget alone; the visible body lean is their composition.
        clip['tracks'] = [dict(bone=0, channel='rotation', keys=[[0, 10, 0, 0]]),
                          dict(bone=1, channel='rotation', keys=[[0, 10, 0, 0]])]
        self.assertTrue(check_body(pipeline.ROOT, 'remilia', 'composed', data, clip, idle))
        clip['tracks'][1]['keys'] = [[0, 1, 0, 0]]
        self.assertFalse(check_body(pipeline.ROOT, 'remilia', 'small', data, clip, idle))
        clip['tracks'][1]['keys'] = [[0, 2, 0, 0]]
        self.assertFalse(check_body(pipeline.ROOT, 'remilia', 'at_limit', data, clip, idle))
        clip['tracks'][0]['keys'] = [[0, 0, 90, 10]]
        clip['tracks'][1]['keys'] = [[0, 10, 0, 0]]
        self.assertFalse(check_body(pipeline.ROOT, 'remilia', 'root_yaw', data, clip, idle))

    def test_contact_gate_reports_all_failures_and_skips_missing_context(self):
        import argparse
        import contextlib
        import io
        pipeline.write(self.root/'context.json', {})
        beats = self.root/'beats.txt'
        beats.write_text('0s start\n', encoding='utf-8')
        args = argparse.Namespace(beats=beats, clips=['wake'], check=True,
            model=['reimu', 'marisa'], metrics='pass,gap,held', context=self.root/'context.json',
            water=None, report=self.root/'results.json')
        response = json.dumps({'results': [dict(metric=m, verdict='fail', value=9)
                                          for m in ('pass', 'gap', 'held')]})+'\n'
        for context in (args.context, None):
            args.context = context
            output = io.StringIO()
            with patch.object(pipeline, 'run', return_value={'status': 'PASS'}), \
                 patch('motion_gate.body_gate', return_value=False), \
                 patch.object(pipeline.subprocess, 'run', return_value=subprocess.CompletedProcess(
                     [], 0, stdout=response if context else '{"results":[]}\n', stderr='')) as execute, \
                 contextlib.redirect_stdout(output):
                self.assertEqual(pipeline.motion(args, pipeline.table()), 1 if context else 0)
            requests = [json.loads(call.kwargs['input']) for call in execute.call_args_list if 'input' in call.kwargs]
            self.assertEqual([r['metric'] for r in requests], [['pass', 'gap', 'held']]*2 if context else [[], []])
            self.assertEqual(output.getvalue().count('FAIL wake/'), 6 if context else 0)
            if not context:
                self.assertIn('held SKIPPED (no --context)', output.getvalue())

    def test_continuity_gate_reuses_joint_step_and_whole_turn_rules(self):
        from motion_gate import check_body
        data = dict(bones=[dict(name=n) for n in
                          ('root', 'hand_right', 'hand_right_braid_1', 'hand_right_tip')], id='marisa')
        clip = dict(duration=1, loop=False, tracks=[dict(bone=3, channel='rotation',
                    keys=[[0, 0, 0, 0], [.04, 89, 0, 0], [1, 0, 0, 0]])])
        idle = dict(tracks=[])
        self.assertTrue(check_body(pipeline.ROOT, 'marisa', 'braid_broken', data, clip, idle))
        clip['tracks'][0]['keys'][1][1] = 1
        self.assertFalse(check_body(pipeline.ROOT, 'marisa', 'braid_valid', data, clip, idle))
        clip['tracks'][0]['keys'] = [[0, 181, 0, 0], [1, 181, 0, 0]]
        self.assertTrue(check_body(pipeline.ROOT, 'marisa', 'braid_turn', data, clip, idle))

    def test_body_failure_gates_export_and_readonly_even_without_tilt_metric(self):
        import argparse
        beats = self.root/'beats.txt'
        beats.write_text('0s start\n', encoding='utf-8')
        args = argparse.Namespace(beats=beats, clips=['wake'], check=False,
            model=['reimu'], metrics='held', context=None, water=None,
            report=self.root/'results.json')
        for check in (False, True):
            args.check = check
            with patch.object(pipeline, 'run', return_value={'status': 'PASS'}), \
                 patch.object(registry, 'prepare_export'), patch.object(registry, 'finish_export'), \
                 patch.object(pipeline, '_stamp_after_pass'), \
                 patch('motion_gate.body_gate', return_value=True) as gate, \
                 patch.object(pipeline.subprocess, 'run', return_value=subprocess.CompletedProcess(
                     [], 0, stdout='{"results":[]}\n', stderr='')):
                self.assertEqual(pipeline.motion(args, pipeline.table()), 1)
            gate.assert_called_once_with(pipeline.ROOT, 'reimu', 'wake')

    def test_atomic_serialization(self):
        path = self.root/'current.json'
        path.write_bytes(b'original')
        with self.assertRaises(TypeError):
            pipeline.write(path, {'broken': object()})
        self.assertEqual(path.read_bytes(), b'original')

    def test_approval_fingerprint_and_validation_before_write(self):
        self.seed()
        source = self.root/'source.txt'
        source.write_bytes(b'accepted source')
        registry.register(self.root, {'approval': dict(id='clip', decision='认可当前版本', files=['source.txt'])})
        value = registry.load(self.root/'standards/yukkuri-library/provenance/selections/clip.json')
        self.assertEqual(value['files']['source.txt'], hashlib.sha256(source.read_bytes()).hexdigest())
        with self.assertRaises(FileNotFoundError):
            registry.register(self.root, {'runtime': {'not-written': {}},
                'approval': dict(id='missing', decision='save', files=['missing.txt'])})
        self.assertFalse((self.root/'art/registry/runtime/not-written.json').exists())
        with self.assertRaises(ValueError):
            registry.register(self.root, {'runtime': {'../escape': {}}})

    def test_registration_dry_run_matches_writes_without_creating_entries(self):
        import contextlib
        import io
        self.seed()
        (self.root/'source.txt').write_bytes(b'accepted source')
        entry = {'runtime': {'new-entry': {'source': 'source.txt'}},
                 'approval': dict(id='wake', decision='save wake', files=['source.txt'])}
        pipeline.write(self.root/'entry.json', entry)
        before = {p.relative_to(self.root): p.read_bytes() for p in self.root.rglob('*') if p.is_file()}
        output = io.StringIO()
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value={}), \
             patch('sys.argv', ['export.py', '--register', str(self.root/'entry.json'), '--dry-run']), \
             contextlib.redirect_stdout(output):
            self.assertEqual(pipeline.main(), 0)
        after = {p.relative_to(self.root): p.read_bytes() for p in self.root.rglob('*') if p.is_file()}
        self.assertEqual(before, after)
        planned = json.loads(output.getvalue())
        self.assertEqual(planned[1]['value']['files']['source.txt'], hashlib.sha256(b'accepted source').hexdigest())
        registry.register(self.root, entry)
        for row in planned:
            self.assertEqual(registry.load(self.root/row['path']), row['value'])
        with self.assertRaises(FileNotFoundError):
            registry.register(self.root, {'approval': dict(id='missing', decision='save', files=['absent'])}, dry_run=True)

    def test_registration_dry_run_rejects_export_mode(self):
        import contextlib
        import io
        with patch('sys.argv', ['export.py', '--family', 'life', '--dry-run']), \
             contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as error:
            pipeline.main()
        self.assertEqual(error.exception.code, 2)

    def test_readonly_check_detects_stale_aggregate(self):
        self.seed()
        registry.registries(self.root, True)
        registry.register(self.root, {'runtime': {'new': {}}})
        with self.assertRaisesRegex(ValueError, 'Stale'):
            registry.registries(self.root, True)
        self.assertNotIn('new', registry.load(self.root/'art/runtime-sources.json'))
        registry.registries(self.root)
        registry.registries(self.root, True)

    def test_migration_preserves_existing_reader_data_and_priority(self):
        original = {'categories': [dict(id='z-first', label='优先', families=[
            dict(id='z-specific', prefixes=['specific/']), dict(id='a-general', prefixes=['general/'])]),
            dict(id='a-last', label='其后', families=[])]}
        pipeline.write(self.root/'art/runtime-sources.json', {'existing': {'source': 'a'}})
        pipeline.write(self.root/'art/catalog.json', original)
        # Start with this fixture's source, including a deliberately nonalphabetic order.
        registry.import_registries(self.root)
        result = registry.assembled(self.root)
        self.assertEqual(result['catalog'], original)
        self.assertEqual(result['runtime-sources'], {'existing': {'source': 'a'}})

    def test_deletions_survive_rebuild_and_managed_legacy_export(self):
        self.seed()
        registry.register(self.root, {'runtime': {'models': {'removed': {'source': 'model'}}},
            'catalog': [dict(category='motions', family=dict(id='removed', prefixes=['gone/']))]})
        registry.registries(self.root)
        paths = ['runtime/existing.json', 'runtime/models/removed.json', 'catalog/motions/families/removed.json']
        for path in paths:
            (self.root/'art/registry'/path).unlink()
        # Stale aggregates deliberately still contain every deleted entry.
        with self.assertRaisesRegex(ValueError, 'shards already exist'):
            registry.import_registries(self.root)
        registry.registries(self.root)
        for path in paths:
            self.assertFalse((self.root/'art/registry'/path).exists())
        before = registry.prepare_export(self.root)
        data = registry.load(self.root/'art/runtime-sources.json')
        data['another-export'] = {'source': 'new'}
        registry.save(self.root/'art/runtime-sources.json', data)
        registry.finish_export(self.root, before)
        registry.registries(self.root, True)
        self.assertEqual(registry.load(self.root/'art/runtime-sources.json'), {'another-export': {'source': 'new'}})
        self.assertEqual(registry.load(self.root/'art/catalog.json')['categories'][0]['families'], [])
        for path in paths:
            self.assertFalse((self.root/'art/registry'/path).exists())
        print('Delete runtime key + last model + catalog family -> rebuild -> export -> still deleted: PASS')

    def test_legacy_export_keeps_pending_registration(self):
        self.seed()
        registry.register(self.root, {'runtime': {'pending-entry': {'source': 'b'}}})
        before = {str(p.relative_to(self.root)).replace('\\', '/'): p.read_bytes()
                  for p in (self.root/'art/runtime-sources.json', self.root/'art/catalog.json')}
        pipeline.write(self.root/'art/runtime-sources.json', {'existing': {'source': 'changed'}})
        registry.import_registries(self.root, before)
        registry.registries(self.root)
        result = registry.load(self.root/'art/runtime-sources.json')
        self.assertIn('pending-entry', result)
        self.assertEqual(result['existing']['source'], 'changed')

    def test_two_package_git_merge(self):
        self.seed()
        def git(*args):
            return subprocess.check_output(['git', '-c', 'user.name=Export test', '-c',
                'user.email=export@test.invalid', *args], cwd=self.root, stderr=subprocess.STDOUT).decode()
        git('init', '-b', 'base')
        git('add', '.')
        git('commit', '-m', 'Base registries')
        for branch in ('package-a', 'package-b'):
            git('checkout', '-b', branch, 'base')
            registry.register(self.root, {'runtime': {branch: {'source': branch}, 'models': {branch: {'source': branch}}}, 'catalog': [
                dict(category='motions', family=dict(id=branch, prefixes=[branch+'/']))]})
            git('add', '.')
            git('commit', '-m', branch)
        git('checkout', 'package-a')
        result = git('merge', '--no-edit', 'package-b')
        self.assertNotIn('CONFLICT', result)
        registry.registries(self.root)
        runtime = registry.load(self.root/'art/runtime-sources.json')
        self.assertTrue({'package-a', 'package-b'} <= runtime.keys())
        self.assertEqual(set(runtime['models']), {'package-a', 'package-b'})
        families = registry.load(self.root/'art/catalog.json')['categories'][0]['families']
        self.assertEqual([f['id'] for f in families], ['package-a', 'package-b'])
        print('Two-package runtime + catalog Git merge: PASS (no shared aggregate edits)')

    def _make_mini_exporter(self, name, script_rel, input_rel, output_rel, helper_rel=None):
        """Create a tiny real Python exporter inside self.root that copies input -> output."""
        if helper_rel:
            helper = self.root/helper_rel
            helper.parent.mkdir(parents=True, exist_ok=True)
            helper.write_text('TAG = "v1"\n', encoding='utf-8', newline='\n')
        inp = self.root/input_rel
        inp.parent.mkdir(parents=True, exist_ok=True)
        inp.write_text('hello\n', encoding='utf-8', newline='\n')
        script = self.root/script_rel
        script.parent.mkdir(parents=True, exist_ok=True)
        imp = f'import sys; sys.path.insert(0, str(Path(__file__).resolve().parent)); import {Path(helper_rel).stem} as H\nTAG = H.TAG\n' if helper_rel else 'TAG = "v0"\n'
        script.write_text(
            'import sys\nfrom pathlib import Path\n'
            f'{imp}'
            f'inp = Path({input_rel!r})\nout = Path({output_rel!r})\n'
            'want = (TAG + ":" + inp.read_text(encoding="utf-8")).encode("utf-8")\n'
            'if "--check" in sys.argv:\n'
            '    if not out.is_file() or out.read_bytes() != want:\n'
            '        raise SystemExit(f"stale: {out}")\n'
            'else:\n'
            '    out.parent.mkdir(parents=True, exist_ok=True)\n'
            '    out.write_bytes(want)\n',
            encoding='utf-8', newline='\n',
        )
        row = pipeline.exporter(name, script_rel, [input_rel])
        row['outputs'] = (output_rel,)
        return row

    def test_stamp_fast_path_stale_modified_and_missing_fallback(self):
        import export_stamps as stamps
        self.seed()
        row_a = self._make_mini_exporter('fam-a', 'scripts/exp_a.py', 'src/a.txt', 'out/a.txt', helper_rel='scripts/helper_a.py')
        row_b = self._make_mini_exporter('fam-b', 'scripts/exp_b.py', 'src/b.txt', 'out/b.txt')
        rows = {'fam-a': row_a, 'fam-b': row_b}
        report = self.root/'report.json'

        # 1. Missing stamp falls back to full check (--verify), stays read-only (no stamp written).
        (self.root/'out').mkdir(parents=True, exist_ok=True)
        (self.root/'out/b.txt').write_text('v0:hello\n', encoding='utf-8', newline='\n')
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch('sys.argv', ['export.py', '--family', 'fam-b', '--check', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 0)
        res = registry.load(report)[0]
        self.assertEqual(res['status'], 'PASS')
        self.assertIn('no stamp', res['detail'])
        self.assertFalse((self.root/stamps.stamp_path('fam-b')).exists())

        # 2. Write mode runs both exporters and writes stamps.
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch('sys.argv', ['export.py', '--family', 'fam-a', '--family', 'fam-b', '--write', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 0)
        self.assertTrue((self.root/stamps.stamp_path('fam-a')).is_file())
        self.assertTrue((self.root/stamps.stamp_path('fam-b')).is_file())

        # 3. Untouched families PASS without invoking their exporters.
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=AssertionError('must not invoke exporter')), \
             patch('sys.argv', ['export.py', '--check', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 0)
        self.assertEqual([r['status'] for r in registry.load(report)[:2]], ['PASS', 'PASS'])

        # 4. Input change -> fam-a STALE naming the file, fam-b PASS; neither exporter invoked.
        (self.root/'src/a.txt').write_text('changed\n', encoding='utf-8', newline='\n')
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=AssertionError('must not invoke exporter')), \
             patch('sys.argv', ['export.py', '--check', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 1)
        by_id = {r['id']: r for r in registry.load(report)}
        self.assertEqual(by_id['fam-a']['status'], 'STALE')
        self.assertIn('src/a.txt', by_id['fam-a']['detail'])
        self.assertEqual(by_id['fam-b']['status'], 'PASS')

        # 5. --verify runs the real exporter and catches the same stale output (does not overwrite stamp).
        old_stamp = (self.root/stamps.stamp_path('fam-a')).read_bytes()
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch('sys.argv', ['export.py', '--family', 'fam-a', '--verify', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 1)
        self.assertEqual(registry.load(report)[0]['status'], 'FAIL')
        self.assertEqual((self.root/stamps.stamp_path('fam-a')).read_bytes(), old_stamp)

        # Restore input, change imported helper module -> STALE naming scripts/helper_a.py.
        (self.root/'src/a.txt').write_text('hello\n', encoding='utf-8', newline='\n')
        (self.root/'scripts/helper_a.py').write_text('TAG = "v2"\n', encoding='utf-8', newline='\n')
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=AssertionError('must not invoke exporter')), \
             patch('sys.argv', ['export.py', '--family', 'fam-a', '--check', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 1)
        res = registry.load(report)[0]
        self.assertEqual(res['status'], 'STALE')
        self.assertIn('scripts/helper_a.py', res['detail'])

        # Restore helper, hand-edit output -> MODIFIED naming out/a.txt without invoking exporter.
        (self.root/'scripts/helper_a.py').write_text('TAG = "v1"\n', encoding='utf-8', newline='\n')
        (self.root/'out/a.txt').write_text('hand edited\n', encoding='utf-8', newline='\n')
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=AssertionError('must not invoke exporter')), \
             patch('sys.argv', ['export.py', '--family', 'fam-a', '--check', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 1)
        res = registry.load(report)[0]
        self.assertEqual(res['status'], 'MODIFIED')
        self.assertIn('out/a.txt', res['detail'])

    def test_changed_write_runs_in_dependency_order_and_refreshes_stamps(self):
        self.seed()
        def git(*args):
            return subprocess.check_output(['git', '-c', 'user.name=Export test', '-c',
                'user.email=export@test.invalid', *args], cwd=self.root, stderr=subprocess.STDOUT).decode()
        row_first = self._make_mini_exporter('producer', 'scripts/prod.py', 'src/raw.txt', 'mid/step1.txt')
        row_mid = self._make_mini_exporter('middle', 'scripts/mid.py', 'mid/step1.txt', 'mid/step2.txt')
        row_mid['after'] = ['producer']
        row_last = self._make_mini_exporter('consumer', 'scripts/cons.py', 'mid/step2.txt', 'out/final.txt')
        row_last['deps'] = ['middle']
        rows = {'consumer': row_last, 'middle': row_mid, 'producer': row_first}
        report = self.root/'report.json'

        # Initial build + git commit.
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch('sys.argv', ['export.py', '--family', 'producer', '--family', 'middle', '--family', 'consumer',
                                '--write', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 0)
        git('init', '-b', 'main')
        git('add', '.')
        git('commit', '-m', 'Initial')

        # Edit raw input -> --changed HEAD --write runs producer -> middle -> consumer in order!
        (self.root/'src/raw.txt').write_text('updated\n', encoding='utf-8', newline='\n')
        ran = []
        real_run = pipeline.run
        def spy_run(row, check, logs):
            ran.append(row['id'])
            return real_run(row, check, logs)
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=spy_run), \
             patch('sys.argv', ['export.py', '--changed', 'HEAD', '--write', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 0)
        self.assertEqual(ran, ['producer', 'middle', 'consumer'])
        self.assertEqual((self.root/'out/final.txt').read_text(encoding='utf-8'), 'v0:v0:v0:updated\n')

        # Follow-up --check passes immediately without invoking any exporter.
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch.object(pipeline, 'run', side_effect=AssertionError('must not invoke exporter')), \
             patch('sys.argv', ['export.py', '--check', '--report', str(report)]):
            self.assertEqual(pipeline.main(), 0)

    def test_existing_ledger_stamp_avoids_duplication_and_catches_edits(self):
        import export_stamps as stamps
        (self.root/'scripts').mkdir(parents=True, exist_ok=True)
        (self.root/'scripts/exp.py').write_text('# exporter\n', encoding='utf-8', newline='\n')
        (self.root/'src/in.json').parent.mkdir(parents=True, exist_ok=True)
        (self.root/'src/in.json').write_text('{"x":1}\n', encoding='utf-8', newline='\n')
        (self.root/'out/res.json').parent.mkdir(parents=True, exist_ok=True)
        (self.root/'out/res.json').write_text('{"y":2}\n', encoding='utf-8', newline='\n')
        prov = {
            'inputs': {'src/in.json': hashlib.sha256((self.root/'src/in.json').read_bytes()).hexdigest()},
            'outputs': {'out/res.json': hashlib.sha256((self.root/'out/res.json').read_bytes()).hexdigest()},
        }
        pipeline.write(self.root/'art/props/demo/provenance.json', prov)
        row = pipeline.exporter('demo-ledger', 'scripts/exp.py', ['art/props/demo/', 'src/in.json'])
        row['input_ledger'] = 'art/props/demo/provenance.json'

        snap = stamps.RepoSnapshot(self.root)
        stamp_file = stamps.write_stamp(self.root, row, snap)
        recorded = registry.load(stamp_file)
        # Stamp references provenance.json instead of duplicating src/in.json and out/res.json hashes.
        self.assertEqual(recorded['ledger']['path'], 'art/props/demo/provenance.json')
        self.assertNotIn('src/in.json', recorded['inputs'].get('files', {}))
        self.assertNotIn('out/res.json', recorded['outputs'].get('files', {}))
        self.assertEqual(stamps.check_stamp(self.root, row, snap)[0], 'PASS')

        # Changing a ledger input -> STALE naming src/in.json.
        (self.root/'src/in.json').write_text('{"x":2}\n', encoding='utf-8', newline='\n')
        snap.refresh()
        status, detail = stamps.check_stamp(self.root, row, snap)
        self.assertEqual(status, 'STALE')
        self.assertIn('src/in.json', detail)

        # Restoring input and hand-editing a ledger output -> MODIFIED naming out/res.json.
        (self.root/'src/in.json').write_text('{"x":1}\n', encoding='utf-8', newline='\n')
        (self.root/'out/res.json').write_text('{"y":99}\n', encoding='utf-8', newline='\n')
        snap.refresh()
        status, detail = stamps.check_stamp(self.root, row, snap)
        self.assertEqual(status, 'MODIFIED')
        self.assertIn('out/res.json', detail)

    def test_stamp_files_registered_as_exporter_written_for_resolve_generated(self):
        import export_stamps as stamps
        main_stamp = stamps.stamp_path('living-assets')
        src_stamp = stamps.stamp_path(pipeline.HAIR_WOUNDS_BUILD)
        lore_stamp = stamps.stamp_path('life')
        self.assertEqual(pipeline.output_owners([main_stamp]), {'living-assets': [main_stamp]})
        self.assertEqual(pipeline.output_owners([src_stamp]), {pipeline.HAIR_WOUNDS_BUILD: [src_stamp]})
        self.assertTrue(pipeline.declared(main_stamp, ['living-assets']))
        self.assertTrue(pipeline.declared(src_stamp, [pipeline.HAIR_WOUNDS_BUILD]))
        self.assertTrue(pipeline.declared(lore_stamp, ['motion-corrections']))
        self.assertFalse(pipeline.declared(main_stamp, ['badges']))

    def test_exporter_written_snapshot_manifests_have_an_owner(self):
        # land resolves a conflict on a snapshot manifest by re-running the builder that writes it.
        for path, ident in (
            ('art/source/aquatic-basin-hat/manifest.json', 'source:standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py'),
            ('art/source/body-wound-materials/manifest.json', 'source:standards/yukkuri-library/drafts/body-marks/export_wounds.py'),
            ('art/source/hair-wounds/manifest.json', 'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/select_runtime.py'),
            ('art/source/house-ecology/manifest.json', 'source:standards/yukkuri-library/ecology/house-nest/build.py'),
            ('art/source/house-repellent/manifest.json', 'source:standards/yukkuri-library/ecology/house-repellent/build.py'),
            ('art/source/den-barrier/manifest.json', 'source:standards/yukkuri-library/ecology/wild-shelters/den_barrier.py'),
            ('art/source/remains/manifest.json', 'source:standards/yukkuri-library/drafts/remains/export.py'),
            ('art/source/toilet-contact/manifest.json', 'source:standards/yukkuri-library/interactions/toilet-contact/build.py'),
        ):
            self.assertEqual(pipeline.output_owners([path]), {ident: [path]}, path)
            self.assertTrue(pipeline.declared(path, [ident]), path)

    def _traced_exporter(self, name, script_rel, out_rel, language='py', reads='data/hidden.txt', listing='pool', after=()):
        """A tiny exporter that declares nothing: it reads `reads` (path built at run time, so no static scan sees it)
        and lists `listing`, then writes out_rel. Stamps must learn both from the trace."""
        (self.root/reads).parent.mkdir(parents=True, exist_ok=True)
        (self.root/reads).write_text('h0\n', encoding='utf-8', newline='\n')
        (self.root/listing).mkdir(parents=True, exist_ok=True)
        (self.root/listing/'one.txt').write_text('1\n', encoding='utf-8', newline='\n')
        (self.root/'libmods').mkdir(exist_ok=True)
        (self.root/'libmods/helper.cjs').write_text("module.exports = {X: 'x0'};\n", encoding='utf-8', newline='\n')
        if not (self.root/'libmods/helper.py').exists():
            import py_compile
            (self.root/'libmods/helper.py').write_text("X = 'x0'\n", encoding='utf-8', newline='\n')
            py_compile.compile(str(self.root/'libmods/helper.py'), doraise=True)  # the run imports from this cache
        folder, leaf = reads.rsplit('/', 1)
        script = self.root/script_rel
        script.parent.mkdir(parents=True, exist_ok=True)
        if language == 'py':
            script.write_text(
                'import sys\nfrom pathlib import Path\n'
                f'hidden = (Path({folder!r})/({leaf[:3]!r}+{leaf[3:]!r})).read_text(encoding="utf-8")\n'
                f'names = ",".join(sorted(p.name for p in Path({listing!r}).iterdir()))\n'
                # A helper on a computed sys.path entry (no static scan resolves it) loaded from a warm bytecode
                # cache, and a probe of an absent file.
                'sys.path.insert(0, str(Path("lib" + "mods").resolve()))\nimport helper\n'
                'extra = Path("data/opt" + "ional.txt").exists()\n'
                'want = (hidden + "|" + names + "|" + helper.X + "|" + str(extra)).encode("utf-8")\n'
                f'out = Path({out_rel!r})\n'
                'if "--check" in sys.argv:\n    raise SystemExit(0 if out.is_file() and out.read_bytes() == want else "stale")\n'
                'out.parent.mkdir(parents=True, exist_ok=True)\nout.write_bytes(want)\n',
                encoding='utf-8', newline='\n')
        else:
            script.write_text(
                "'use strict';\nconst fs = require('fs'), path = require('path');\n"
                f"const hidden = fs.readFileSync(path.join({folder!r}, {leaf[:3]!r} + {leaf[3:]!r}), 'utf8');\n"
                f"const names = fs.readdirSync({listing!r}).sort().join(',');\n"
                "const helper = require(path.resolve(path.join('lib' + 'mods', 'helper.cjs')));\n"
                "const extra = fs.existsSync(path.join('data', 'opt' + 'ional.txt'));\n"
                f"const want = hidden + '|' + names + '|' + helper.X + '|' + extra;\nconst out = {out_rel!r};\n"
                "if (process.argv.includes('--check')) process.exit(fs.existsSync(out) && fs.readFileSync(out, 'utf8') === want ? 0 : 1);\n"
                "fs.mkdirSync(path.dirname(out), {recursive: true});\nfs.writeFileSync(out, want);\n",
                encoding='utf-8', newline='\n')
        row = pipeline.exporter(name, script_rel, [])
        row['outputs'] = (out_rel,)
        row['after'] = list(after)
        return row

    def _export_main(self, rows, *argv, runner=None):
        report = self.root/'report.json'
        with patch.object(pipeline, 'ROOT', self.root), patch.object(pipeline, 'table', return_value=rows), \
             patch('sys.argv', ['export.py', *argv, '--report', str(report)]):
            if runner is None:
                code = pipeline.main()
            else:
                with patch.object(pipeline, 'run', side_effect=runner):
                    code = pipeline.main()
        return code, {r['id']: r for r in registry.load(report)}

    def _assert_trace_stamps(self, language, script_rel):
        import export_stamps as stamps
        self.seed()
        row = self._traced_exporter('traced', script_rel, 'out/traced.txt', language=language)
        rows = {'traced': row}
        self.assertEqual(self._export_main(rows, '--family', 'traced', '--write')[0], 0)
        recorded = registry.load(self.root/stamps.stamp_path('traced'))
        self.assertIn('data/hidden.txt', recorded['read_patterns'])
        self.assertIn('pool', recorded['listed'])
        boom = AssertionError('must not invoke exporter')
        self.assertEqual(self._export_main(rows, '--check', runner=boom)[0], 0)

        # An undeclared read changes: STALE naming it, without running the exporter.
        (self.root/'data/hidden.txt').write_text('h1\n', encoding='utf-8', newline='\n')
        code, by_id = self._export_main(rows, '--check', runner=boom)
        self.assertEqual((code, by_id['traced']['status']), (1, 'STALE'))
        self.assertIn('data/hidden.txt', by_id['traced']['detail'])
        (self.root/'data/hidden.txt').write_text('h0\n', encoding='utf-8', newline='\n')
        self.assertEqual(self._export_main(rows, '--check', runner=boom)[0], 0)

        # A file appears in a directory the exporter listed: STALE naming the listing.
        (self.root/'pool/two.txt').write_text('2\n', encoding='utf-8', newline='\n')
        code, by_id = self._export_main(rows, '--check', runner=boom)
        self.assertEqual((code, by_id['traced']['status']), (1, 'STALE'))
        self.assertIn('pool/ (listing)', by_id['traced']['detail'])
        (self.root/'pool/two.txt').unlink()
        self.assertEqual(self._export_main(rows, '--check', runner=boom)[0], 0)

        # A file appears next to the script: the import system's listing of that folder is not an input.
        (self.root/'scripts/unrelated.py').write_text('', encoding='utf-8', newline='\n')
        self.assertEqual(self._export_main(rows, '--check', runner=boom)[0], 0)

        # A helper loaded through a computed path (Python: from its bytecode cache) and an absent probed file.
        helper = 'libmods/helper.py' if language == 'py' else 'libmods/helper.cjs'
        self.assertIn(helper, recorded['read_patterns'])
        self.assertIn('data/optional.txt', recorded['read_patterns'])
        for rel in (helper, 'data/optional.txt'):
            target = self.root/rel
            before = target.read_bytes() if target.exists() else None
            target.write_text("X = 'x1'\n" if rel.endswith('.py') else "module.exports = {X: 'x1'};\n", encoding='utf-8', newline='\n')
            code, by_id = self._export_main(rows, '--check', runner=boom)
            self.assertEqual((code, by_id['traced']['status']), (1, 'STALE'), rel)
            self.assertIn(rel, by_id['traced']['detail'])
            if before is None:
                target.unlink()
            else:
                target.write_bytes(before)

    def test_python_trace_records_undeclared_reads_and_listings(self):
        self._assert_trace_stamps('py', 'scripts/traced.py')

    def test_node_trace_records_undeclared_reads_and_listings(self):
        import shutil
        if shutil.which('node') is None:
            self.skipTest('node is not installed')
        self._assert_trace_stamps('node', 'scripts/traced.cjs')

    def test_consumer_goes_stale_when_its_producer_is_re_exported(self):
        import export_stamps as stamps
        self.seed()
        producer = self._traced_exporter('producer', 'scripts/producer.py', 'out/producer.txt', reads='prod/hidden.txt', listing='prod_pool')
        consumer = self._traced_exporter('consumer', 'scripts/consumer.py', 'out/consumer.txt', after=['producer'])
        rows = {'producer': producer, 'consumer': consumer}
        self.assertEqual(self._export_main(rows, '--family', 'producer', '--family', 'consumer', '--write')[0], 0)
        self.assertEqual(registry.load(self.root/stamps.stamp_path('consumer'))['producers'].keys(), {'producer'})
        boom = AssertionError('must not invoke exporter')
        self.assertEqual(self._export_main(rows, '--check', runner=boom)[0], 0)

        # The producer's code changes but its outputs do not: its own stamp moves, the consumer stays valid.
        script = self.root/'scripts/producer.py'
        script.write_text(script.read_text(encoding='utf-8') + '# touched\n', encoding='utf-8', newline='\n')
        self.assertEqual(self._export_main(rows, '--family', 'producer', '--write')[0], 0)
        code, by_id = self._export_main(rows, '--check', runner=boom)
        self.assertEqual((code, by_id['producer']['status'], by_id['consumer']['status']), (0, 'PASS', 'PASS'))

        # An input only the producer reads changes and it is re-exported: its outputs differ, so the consumer
        # (which opens neither that input nor the producer's output) goes stale naming the producer.
        (self.root/'prod/hidden.txt').write_text('h9\n', encoding='utf-8', newline='\n')
        self.assertEqual(self._export_main(rows, '--family', 'producer', '--write')[0], 0)
        code, by_id = self._export_main(rows, '--check', runner=boom)
        self.assertEqual(by_id['producer']['status'], 'PASS')
        self.assertEqual((code, by_id['consumer']['status']), (1, 'STALE'))
        self.assertIn('producer (re-exported)', by_id['consumer']['detail'])
        # Re-exporting the consumer records the new producer outputs and clears it.
        self.assertEqual(self._export_main(rows, '--family', 'consumer', '--write')[0], 0)
        self.assertEqual(self._export_main(rows, '--check', runner=boom)[0], 0)

    def test_rows_without_a_check_are_not_stamped(self):
        import export_stamps as stamps
        self.seed()
        row = self._traced_exporter('legacy', 'scripts/legacy.py', 'out/legacy.txt')
        row['check'] = None
        self.assertEqual(self._export_main({'legacy': row}, '--family', 'legacy', '--write')[0], 0)
        self.assertFalse((self.root/stamps.stamp_path('legacy')).exists())

    def test_pose_check_java_sources_are_hashed_from_its_own_list(self):
        import export_stamps as stamps
        base = 'src/main/java/io/github/longshou/mcyukkuri/'
        for rel in ('pose/Rig.java', 'pose/cli/PoseCli.java', 'body/BodyWound.java', 'mind/Other.java'):
            (self.root/(base+rel)).parent.mkdir(parents=True, exist_ok=True)
            (self.root/(base+rel)).write_text('class X {}\n', encoding='utf-8', newline='\n')
        text = "base/'pose'; names = ('body/BodyWound.java', 'body/Missing.java')\n"
        found = stamps._java_sources(text, stamps.RepoSnapshot(self.root))
        self.assertEqual(found, [base+'body/BodyWound.java', base+'pose/Rig.java', base+'pose/cli/PoseCli.java'])

    def test_hair_wounds_declares_java_and_pose_js_inputs(self):
        rows = pipeline.table()
        for path in (
            'src/main/java/io/github/longshou/mcyukkuri/interaction/OperationLife.java',
            'src/main/java/io/github/longshou/mcyukkuri/body/BodyWound.java',
            'preview/review/pose.js',
            'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json',
            'src/main/resources/assets/mcyukkuri/textures/entity/reimu/neutral.png',
        ):
            self.assertIn(pipeline.HAIR_WOUNDS_BUILD, pipeline.affected(rows, [path]), path)

    def test_pose_client_restarts_killed_worker_and_reports_stderr_on_second_death(self):
        import pose_client
        import sys
        # Mini Python echo worker supporting --serve; dies on {"die": true} with a stderr marker.
        worker = self.root/'fake_pose.py'
        worker.write_text(
            'import json, sys\n'
            'for line in sys.stdin:\n'
            '    req = json.loads(line)\n'
            '    if req.get("die"):\n'
            '        sys.stdout.close()\n'
            '        sys.stderr.write("FATAL: simulated worker crash\\n")\n'
            '        sys.stderr.write("detail: trailing stack frame\\n")\n'
            '        sys.stderr.flush()\n'
            '        sys.exit(9)\n'
            '    if req.get("bad"):\n'
            '        print(json.dumps({"error": "bad request"}), flush=True)\n'
            '        continue\n'
            '    print(json.dumps({"ok": True, "pid": __import__("os").getpid()}), flush=True)\n',
            encoding='utf-8', newline='\n',
        )
        pose_client._stop()
        self.addCleanup(pose_client._stop)
        with patch.object(pose_client, 'java_command', return_value=[sys.executable, str(worker)]):
            first = pose_client.request({'ping': 1})
            pid1 = first['pid']
            # Kill worker between calls -> detected before write, restarted once, succeeds.
            pose_client._server.kill()
            pose_client._server.wait()
            second = pose_client.request({'ping': 2})
            self.assertNotEqual(second['pid'], pid1)
            # Simulate OSError [Errno 22] at write while poll() still looks alive -> restarted once, succeeds.
            pid2 = second['pid']
            with patch.object(pose_client._server.stdin, 'write', side_effect=OSError(22, 'Invalid argument')):
                third = pose_client.request({'ping': 3})
            self.assertNotEqual(third['pid'], pid2)
            # Application-level error does NOT kill or restart the worker.
            pid3 = third['pid']
            with self.assertRaisesRegex(ValueError, 'bad request'):
                pose_client.request({'bad': True})
            self.assertEqual(pose_client.request({'ping': 4})['pid'], pid3)
            # Worker that dies twice raises RuntimeError with its stderr tail (never bare OSError).
            with self.assertRaises(RuntimeError) as err:
                pose_client.request({'die': True})
            self.assertIn('simulated worker crash', str(err.exception))
            self.assertIn('trailing stack frame', str(err.exception))


if __name__ == '__main__':
    unittest.main()
