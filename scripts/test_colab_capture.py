"""colab_capture.py unit tests: incremental & partial publishing, LPT chunk planning,
--from-demo-needed resolution, and coordinator retry-once with named failure reporting."""
import argparse
import json
import sys
import tempfile
import threading
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import colab_capture


class PublishFinishedDemosTests(unittest.TestCase):
    def setUp(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.extract = self.root / 'extracted'
        self.out = self.root / 'previews'
        self.stack = patch.object(colab_capture.preview, 'OUT', self.out)
        self.stack.start()
        self.addCleanup(self.stack.stop)

    def make_scene(self, topic, video, title='测试场景（交互录像）', label='T-01 测试场景'):
        scene = self.extract / 'previews' / topic
        scene.mkdir(parents=True, exist_ok=True)
        (scene / 'index.html').write_text('<html></html>', encoding='utf-8')
        (scene / 'topic.json').write_text(json.dumps({'title': title}), encoding='utf-8')
        (scene / 'demo-01.mp4').write_bytes(video)

    def test_finished_scenes_are_published_after_a_failure(self):
        self.make_scene('demo-one', b'one')
        colab_capture.publish_finished_demos(self.extract, Path('F:/yukkuri/.worktrees/x'), TimeoutError('timed out'))
        self.assertEqual((self.out / 'demo-one/demo-01.mp4').read_bytes(), b'one')
        meta = json.loads((self.out / 'demo-one/colab_meta.json').read_text(encoding='utf-8'))
        self.assertEqual(meta['mode'], 'demo')
        self.assertTrue(meta['partial'])
        self.assertIn('timed out', meta['error'])

    def test_nothing_downloaded_is_not_an_error(self):
        colab_capture.publish_finished_demos(self.extract, Path('F:/yukkuri/.worktrees/x'), RuntimeError('lost'))
        self.assertFalse(self.out.exists())

    def test_publish_demo_topic_writes_commit_and_registers_inbox(self):
        self.make_scene('demo-live', b'mp4bytes')
        # Without shot_check.json, inbox registration is refused.
        refused_calls = []
        with patch.object(colab_capture.preview, 'inbox', lambda ns: refused_calls.append(ns)):
            info_bad = colab_capture.publish_demo_topic(
                self.extract / 'previews/demo-live', 'demo-live',
                {'mode': 'demo', 'commit': 'abc123456', 'incremental': True},
                no_inbox=False,
            )
        self.assertFalse(info_bad['inbox_added'])
        self.assertEqual(refused_calls, [])

        (self.extract / 'previews/demo-live/shot_check.json').write_text(json.dumps({'ok': True, 'errors': []}), encoding='utf-8')
        published = set()
        inbox_calls = []
        with patch.object(colab_capture.preview, 'inbox', lambda ns: inbox_calls.append(ns)):
            info = colab_capture.publish_demo_topic(
                self.extract / 'previews/demo-live', 'demo-live',
                {'mode': 'demo', 'commit': 'abc123456', 'incremental': True},
                no_inbox=False, published_topics=published, pub_lock=threading.Lock(),
            )
        self.assertIsNotNone(info)
        self.assertIn('demo-live', published)
        meta = json.loads((self.out / 'demo-live/colab_meta.json').read_text(encoding='utf-8'))
        self.assertEqual(meta['commit'], 'abc123456')
        self.assertEqual(len(inbox_calls), 1)
        self.assertEqual(inbox_calls[0].id, 'demo-live')
        self.assertEqual(inbox_calls[0].kind, 'motion')

        # Partial publisher skips topics already published live.
        colab_capture.publish_finished_demos(
            self.extract, Path('F:/yukkuri/.worktrees/x'), TimeoutError('late'),
            commit='abc123456', already_published=published,
        )
        meta_after = json.loads((self.out / 'demo-live/colab_meta.json').read_text(encoding='utf-8'))
        self.assertNotIn('partial', meta_after)

    def test_publish_demo_topic_removes_stale_segments_from_previous_recording(self):
        # Seed a previous 2-segment recording in preview.OUT, then re-publish a 1-segment recording.
        stale_dst = self.out / 'demo-re'
        stale_dst.mkdir(parents=True)
        (stale_dst / 'demo-01.mp4').write_bytes(b'old1')
        (stale_dst / 'demo-02.mp4').write_bytes(b'old2')
        src = self.extract / 'previews/demo-re'
        src.mkdir(parents=True)
        (src / 'index.html').write_text('<html>new</html>', encoding='utf-8')
        (src / 'topic.json').write_text(json.dumps({'title': 'new'}), encoding='utf-8')
        (src / 'demo.mp4').write_bytes(b'new-single')

        colab_capture.publish_demo_topic(src, 'demo-re', {'mode': 'demo', 'commit': 'def456'}, no_inbox=True)
        self.assertTrue((stale_dst / 'demo.mp4').is_file())
        self.assertFalse((stale_dst / 'demo-01.mp4').exists())
        self.assertFalse((stale_dst / 'demo-02.mp4').exists())
        self.assertTrue((stale_dst / 'colab_meta.json').is_file())


class PlanAndOrchestratorTests(unittest.TestCase):
    def setUp(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.out = self.root / 'previews'
        self.p_out = patch.object(colab_capture.preview, 'OUT', self.out)
        self.p_out.start()
        self.addCleanup(self.p_out.stop)

    def test_demo_timeout_grows_with_every_tick_of_every_scene(self):
        one = colab_capture.demo_timeout([100])
        self.assertEqual(one, colab_capture.DEMO_BASE_S + colab_capture.DEMO_SCENE_S + colab_capture.DEMO_TICK_S * 100)
        self.assertGreater(colab_capture.demo_timeout([100, 200]), colab_capture.demo_timeout([100]))
        self.assertGreater(colab_capture.demo_timeout([100], machine='highmem'), one)

    def test_plan_demo_chunks_packs_regular_and_places_demo_stop_at_tail(self):
        meta = {
            'giant': {'ticks': 16000, 'dual': False, 'has_demo_stop': False},
            'med_a': {'ticks': 2400, 'dual': False, 'has_demo_stop': False},
            'med_b': {'ticks': 1800, 'dual': False, 'has_demo_stop': False},
            'stop_short': {'ticks': 400, 'dual': False, 'has_demo_stop': True},
            'short_1': {'ticks': 500, 'dual': False, 'has_demo_stop': False},
        }
        chunks = colab_capture.plan_demo_chunks(['short_1', 'med_b', 'giant', 'stop_short', 'med_a'], meta)
        # Giant runs solo and first (LPT); regular scenes pack together up to BATCH_MAX_COST; demo_stop sits at tail.
        self.assertEqual(chunks[0], ['giant'])
        flat = [sid for ch in chunks for sid in ch]
        self.assertEqual(set(flat), set(meta))
        self.assertLess(len(chunks), len(meta))
        for ch in chunks:
            if 'stop_short' in ch:
                self.assertEqual(ch[-1], 'stop_short')

        # Short-only selection packs into a single chunk.
        short_only = colab_capture.plan_demo_chunks(['short_1', 'stop_short'], meta)
        self.assertEqual(len(short_only), 1)
        self.assertEqual(short_only[0], ['short_1', 'stop_short'])

    def test_orchestrator_publishes_live_retries_crashed_once_and_reports_named_failures(self):
        meta = {
            'ok_scene': {'ticks': 4500, 'dual': False, 'has_demo_stop': False},
            'flaky_scene': {'ticks': 4400, 'dual': False, 'has_demo_stop': False},
            'dead_scene': {'ticks': 4300, 'dual': False, 'has_demo_stop': False},
        }
        calls = {'ok_scene': 0, 'flaky_scene': 0, 'dead_scene': 0}

        def fake_run_pooled_job(source, job_kind, requested_machine, job_payload, stage_dir, *,
                                extract_to=None, seed_path=None, timeout=1800, label='',
                                on_demo_downloaded=None):
            topic = job_payload['topics'][0]
            sid = topic.removeprefix('demo-')
            calls[sid] += 1
            if sid == 'flaky_scene' and calls[sid] == 1:
                raise RuntimeError('transient VM disconnect')
            if sid == 'dead_scene':
                raise TimeoutError('hung client')
            # Simulate incremental download + completion.
            tdir = Path(extract_to) / 'previews' / topic
            tdir.mkdir(parents=True, exist_ok=True)
            (tdir / 'index.html').write_text('<html></html>', encoding='utf-8')
            (tdir / 'topic.json').write_text(json.dumps({'title': sid}), encoding='utf-8')
            (tdir / 'demo.mp4').write_bytes(b'video-' + sid.encode())
            if on_demo_downloaded:
                on_demo_downloaded(topic, Path(extract_to))
            (Path(extract_to) / 'colab_result.json').write_text(json.dumps({
                'exit_code': 0,
                'demos': [{'topic': topic, 'scene': sid, 'title': sid, 'scene_label': sid, 'videos': ['demo.mp4']}],
                'demo_summary': {'succeeded': [sid], 'retried': [], 'failed': {}},
            }), encoding='utf-8')
            return {
                'commit': '1234567890abcdef', 'source': str(source), 'machine': 'l4',
                'session': 'mcy-tpool-l4-a', 'job_id': 'job-1', 'was_cold': False,
                'kept_warm': True, 'idle_stop_min': 12, 'local_timings': {'total_wall_s': 10.0},
                'usage_before': None, 'usage_during': None, 'usage_after': None,
                'cu_spent_delta': None, 'cu_spent_est': None,
            }

        args = argparse.Namespace(
            machine='auto', workers=2, window=None, camera='auto', follow_offset=None,
            step=1, fps=20, max_seconds=40.0, size=[1280, 720],
            topic=None, decision=None, view=None, no_inbox=True, no_early_stop=False,
            scenes=['ok_scene', 'flaky_scene', 'dead_scene'],
        )
        parser = argparse.ArgumentParser()
        seed = self.root / 'level.dat'
        seed.write_bytes(b'seed')
        with patch.object(colab_capture.pool, 'git', lambda src, *a: '1234567890abcdef'), \
                patch.object(colab_capture.pool, 'run_pooled_job', fake_run_pooled_job):
            rc = colab_capture.run_demo_orchestrator(
                ['ok_scene', 'flaky_scene', 'dead_scene'], self.root, args, parser, meta, seed,
            )

        self.assertEqual(rc, 1)
        self.assertEqual(calls, {'ok_scene': 1, 'flaky_scene': 2, 'dead_scene': 2})
        self.assertTrue((self.out / 'demo-ok_scene/demo.mp4').is_file())
        self.assertTrue((self.out / 'demo-flaky_scene/demo.mp4').is_file())
        self.assertFalse((self.out / 'demo-dead_scene').exists())

    def test_from_demo_needed_empty_exits_zero_without_colab(self):
        import playtest_list
        with patch.object(playtest_list, 'demo_needed', lambda until=None: []), \
                patch.object(colab_capture.pool, 'run_pooled_job', side_effect=AssertionError('must not touch Colab')), \
                patch.object(sys, 'argv', ['colab_capture.py', 'demo', '--from-demo-needed']):
            self.assertEqual(colab_capture.main(), 0)

    def test_build_demo_args_passes_stages_and_no_scout(self):
        table_path = self.root / 'stages.json'
        table = {
            'scene': 'street_contact',
            'question': '主角对不对？',
            'stages': [{
                'title': 'ask',
                'who': {'name': '灵梦', 'uuid': 'cfcaf1f4-bd58-6898-ab59-bf062bdadd17'},
                'cause': 'stray ask start',
                'act': 'stray ask start',
                'end': 'stray ask refused',
                'what': 'ask',
                'must_see': ['灵梦脸部'],
                'camera_side': 'front',
                'from_tick': 121,
                'to_tick': 329,
            }],
        }
        table_path.write_text(json.dumps(table), encoding='utf-8')
        args = argparse.Namespace(
            camera='auto', follow_offset=None, step=1, fps=20, max_seconds=40.0, size=[1280, 720],
            window=None, topic='demo-street_contact-r2', decision=None, no_early_stop=False,
            view=None, stages=table_path, from_log=None, no_scout=True, scenes=['street_contact'],
        )
        cmd, scene_list, topics = colab_capture.build_demo_args(args, argparse.ArgumentParser())
        self.assertEqual(scene_list, ['street_contact'])
        self.assertEqual(topics, ['demo-street_contact-r2'])
        self.assertIn('--no-scout', cmd)
        self.assertIn('--stages-json', cmd)
        idx = cmd.index('--stages-json')
        parsed = json.loads(cmd[idx + 1])
        self.assertEqual(parsed['stages'][0]['who']['uuid'], 'cfcaf1f4-bd58-6898-ab59-bf062bdadd17')

    def test_demo_cli_refuses_inbox_without_shot_sheet(self):
        with patch.object(sys, 'argv', ['colab_capture.py', 'demo', 'street_contact']):
            with self.assertRaises(SystemExit) as cm:
                colab_capture.main()
            self.assertEqual(cm.exception.code, 2)


if __name__ == '__main__':
    unittest.main()
