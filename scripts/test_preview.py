"""Offline CLI boundary checks; no game, browser or capture process."""
import contextlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
from PIL import Image
from preview import ffmpeg_path

ROOT = Path(__file__).resolve().parents[1]


def commit(rev):
    return subprocess.run(['git', '-C', str(ROOT), 'rev-parse', rev], capture_output=True, text=True, check=True).stdout.strip()


JUDGED = commit('e32ffe263')   # the runtime a hands-on verdict was made on
SAME = commit('b325c9d54')     # a docs-only commit after it: identical game content
CHANGED = commit('b81a0af07')  # edits src/: different game content


TEMP = ROOT/'.local/tmp'
TEMP.mkdir(parents=True, exist_ok=True)


class PreviewBoundaryTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(dir=TEMP)  # pages link to the checkout, which needs one drive
        self.addCleanup(self.tmp.cleanup)
        self.base = Path(self.tmp.name)
        self.out = self.base/'previews'
        self.topic = self.out/'boundary'
        self.topic.mkdir(parents=True)
        (self.topic/'index.html').write_text('current page', encoding='utf-8')

    def run_cli(self, *args):
        return subprocess.run([sys.executable, str(ROOT/'scripts/preview.py'), *args],
                              env={**os.environ, 'MCYUKKURI_PREVIEWS': str(self.out), 'PYTHONUTF8': '1'},
                              text=True, encoding='utf-8', capture_output=True)

    def assert_rejected(self, result, message):
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertIn(message, result.stderr)
        self.assertEqual((self.topic/'index.html').read_text(), 'current page')
        self.assertEqual(sorted(p.name for p in self.topic.iterdir()), ['index.html'])
        self.assertFalse((self.out/'library.json').exists())

    def test_moment_opens_live_player_with_paper(self):
        result = self.run_cli('moment', 'excited_leak', '--model', 'marisa', '--paper-cover',
                              '--decision', 'Check the paper cover', '--no-video')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('player.html?entry=leak&paper=1&model=marisa', result.stdout)
        topic = self.out/'excited_leak'
        self.assertIn('player.html?entry=leak&amp;paper=1&amp;model=marisa',
                      (topic/'index.html').read_text(encoding='utf-8'))
        self.assertEqual({p.name for p in topic.iterdir()}, {'index.html', 'topic.json'})
        self.assertTrue((self.out/'player.html').is_file())
        entries = json.loads((self.out/'entries.json').read_text(encoding='utf-8'))['entries']
        self.assertIn('leak', {entry['id'] for entry in entries})
        inbox = json.loads((self.out/'inbox/items.json').read_text(encoding='utf-8'))
        self.assertEqual(inbox[0]['entry'], 'leak')
        self.assertEqual(inbox[0]['url'], '../player.html?entry=leak&paper=1&model=marisa')

        result = self.run_cli('moment', 'behavior_sunbathe')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('player.html?entry=moment-behavior_sunbathe', result.stdout)
        self.assertEqual({p.name for p in (self.out/'behavior_sunbathe').iterdir()}, {'index.html', 'topic.json'})
        self.assertFalse((self.out/'recent.json').exists())
        library = json.loads((self.out/'library.json').read_text(encoding='utf-8'))
        self.assertEqual({entry['kind'] for entry in library['entries']}, {'item', 'model', 'scenario'})

    def test_missing_frame_keeps_current_page(self):
        source = self.base/'capture'
        source.mkdir()
        (source/'frames.json').write_text(json.dumps([{'tick': 1, 'file': 'absent.png'}]))
        self.assert_rejected(self.run_cli('capture', 'boundary', '--source', str(source)), 'Missing frame:')

    def test_bad_beat_time_keeps_current_page(self):
        beats = self.base/'beats.txt'
        beats.write_text('panel-1 lift\n')
        self.assert_rejected(self.run_cli('strip', 'boundary', '--model', 'reimu', '--beats', str(beats)), 'Bad beat time:')

    def test_beat_beyond_clip_duration_is_rejected(self):
        self.assert_rejected(self.run_cli('strip', 'boundary', '--model', 'reimu', '--times', '999999s'), 'Beat time exceeds clip duration')

    def test_unknown_clip_keeps_current_page(self):
        self.assert_rejected(self.run_cli('strip', 'boundary', '--model', 'reimu', '--clip', 'no_such_clip'), 'Unknown clip reimu/no_such_clip')

    def test_viewer_runtime_clips_links_and_refresh(self):
        from pose_client import request
        assets = ROOT/'src/main/resources/assets/mcyukkuri'
        for model_id, clip in [('reimu', 'greet'), ('marisa', 'braid_head_set'), ('marisa', 'nod'), ('house_reimu', 'idle')]:
            with self.subTest(model=model_id, clip=clip):
                result = self.run_cli('viewer', 'boundary', '--model', model_id, '--clip', clip,
                                      '--expression', 'happy', '--decision', 'Check this motion')
                self.assertEqual(result.returncode, 0, result.stderr)
                link = result.stdout.splitlines()[-1]
                self.assertIn(f'viewer.html?model={model_id}&clip={clip}&expression=happy&autoplay=1', link)
                model = json.loads((self.topic/'model.json').read_text(encoding='utf-8'))
                selected = {**model['clips'], **model.get('behavior_clips', {})}
                base = json.loads((assets/'yukkuri'/f'{model_id}.json').read_text(encoding='utf-8'))
                expected = dict(base['clips'])
                bones = [bone['name'] for bone in base['bones']]
                for file in ('motion_corrections', 'house_ecology', 'toilet_contact', 'face_library'):
                    row = json.loads((assets/'yukkuri_presentation'/f'{file}.json').read_text(encoding='utf-8'))['models'].get(model_id, {})
                    if row.get('bone_names') == bones:
                        expected.update(row.get('clips', {}))
                expected.update(base.get('behavior_clips', {}))
                self.assertEqual(selected[clip], expected[clip])
                # The shipped viewer's core accepts and samples this exact generated model.
                registered = request(dict(op='register', model=model))
                try:
                    frame = request(dict(op='render', id=registered['id'], action=clip,
                                         time=selected[clip]['duration']/2, expression='happy', scale=1))
                    self.assertEqual(len(frame['vertices']), len(model['vertices']))
                finally:
                    request(dict(op='release', id=registered['id']))
                document = (self.topic/'viewer.html').read_text(encoding='utf-8')
                for script in ('catalog.js', 'pose.js', 'route.js', 'app.js'):
                    self.assertIn(f'src="{script}"', document)
                items = json.loads((self.out/'inbox/items.json').read_text(encoding='utf-8'))
                self.assertEqual(len(items), 1)
                self.assertTrue(link.endswith(items[0]['url'].removeprefix('../')))
                self.assertFalse((self.out/'library.json').exists())

    def test_viewer_unknown_inputs_keep_current_page(self):
        for options, message in [(['--model', 'missing', '--clip', 'greet'], 'Unknown model:'),
                                 (['--model', 'reimu', '--clip', 'missing'], 'Unknown clip reimu/missing'),
                                 (['--model', 'reimu', '--clip', 'greet', '--expression', 'missing'], 'Unknown expression reimu/missing')]:
            with self.subTest(options=options):
                self.assert_rejected(self.run_cli('viewer', 'boundary', *options), message)

    def test_viewer_url_contract_without_browser(self):
        script = """
const assert=require('node:assert/strict');
const {viewerRoute}=require('./preview/review/route.js');
assert.deepEqual(viewerRoute('?model=marisa&clip=braid_head_set&expression=happy&autoplay=1'),
 {model:'marisa',action:'braid_head_set',expression:'happy',autoplay:true});
assert.equal(viewerRoute('?clip=greet&action=idle').action,'greet');
assert.equal(viewerRoute('?action=nod').action,'nod');
assert.equal(viewerRoute('?clip=greet&autoplay=0').autoplay,false);
assert.deepEqual(viewerRoute(''),{model:null,action:'idle',expression:'auto',autoplay:false});
"""
        result = subprocess.run(['node', '-'], input=script, cwd=ROOT, text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_video_preserves_long_tick_gaps(self):
        source = self.base/'capture'
        source.mkdir()
        rows = []
        for tick, color in [(1, 'red'), (40, 'green'), (200, 'blue'), (2600, 'white')]:
            name = f'{tick}.png'
            Image.new('RGB', (32, 32), color).save(source/name)
            rows.append(dict(tick=tick, file=name))
        (source/'frames.json').write_text(json.dumps(rows))
        result = self.run_cli('capture', 'boundary', '--source', str(source))
        self.assertEqual(result.returncode, 0, result.stderr)
        # Inspect the encoded container, rather than trusting our duration manifest.
        probe = subprocess.run([str(ffmpeg_path()), '-hide_banner', '-i', str(self.topic/'capture.mp4')],
                               capture_output=True, text=True)
        self.assertIn('Duration: 00:02:10.00', probe.stderr)

    def test_repeated_scene_tick_keeps_render_order_and_timing(self):
        source = self.base/'capture'
        source.mkdir()
        rows, ticks = [], [1, 40, 42, 34, 46]
        for i, tick in enumerate(ticks, start=1):
            name = f'{i}.png'
            Image.new('RGB', (32, 32), 'red').save(source/name)
            rows.append(dict(tick=tick, seconds=i/20, file=name))
        (source/'frames.json').write_text(json.dumps(rows))
        result = self.run_cli('capture', 'boundary', '--source', str(source))
        self.assertEqual(result.returncode, 0, result.stderr)
        frames = json.loads((self.topic/'frames.json').read_text(encoding='utf-8'))['frames']
        # The client clock is corrected backwards to the server's; frames keep their render order.
        self.assertEqual([f['tick'] for f in frames], ticks)
        self.assertAlmostEqual(sum(f['duration'] for f in frames), (39+2+1+12+1)/20)

    def test_frames_out_of_render_order_are_rejected(self):
        source = self.base/'capture'
        source.mkdir()
        rows = []
        for i, seconds in ((1, .5), (2, .4)):
            name = f'{i}.png'
            Image.new('RGB', (32, 32), 'red').save(source/name)
            rows.append(dict(tick=i*10, seconds=seconds, file=name))
        (source/'frames.json').write_text(json.dumps(rows))
        self.assert_rejected(self.run_cli('capture', 'boundary', '--source', str(source)), 'Capture frames must be in render order:')

    def test_inbox_import_add_remove_and_hub(self):
        target = self.out/'inbox'
        target.mkdir()
        (target/'index.html').write_text('<ul><li><a href="../life-review/index.html">Existing title</a>'
                                        '<small>要你决定：Existing decision</small></li></ul>', encoding='utf-8')
        result = self.run_cli('inbox', 'add', 'boundary', '--title', 'New title', '--url', '../boundary/index.html', '--decision', 'New decision',
                              '--by', 'Test Model · high')
        self.assertEqual(result.returncode, 0, result.stderr)
        items = json.loads((target/'items.json').read_text(encoding='utf-8'))
        self.assertEqual(items[0], dict(id='life-review', title='Existing title', decision='Existing decision', url='../life-review/index.html', kind='art'))
        self.assertEqual(items[1]['by'], 'Test Model · high')
        markup = (target/'index.html').read_text(encoding='utf-8')
        self.assertIn('<h3>New title</h3><p class="by">负责：Test Model · high</p>', markup)
        self.assertIn('<h3>Existing title</h3><p class="decision">', markup)
        result = self.run_cli('inbox', 'remove', 'boundary')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(len(json.loads((target/'items.json').read_text(encoding='utf-8'))), 1)
        self.assertFalse((self.out/'library.json').exists())

    def test_inbox_look_only_links_and_migration(self):
        from preview import refresh_inbox

        target = self.out/'inbox'
        target.mkdir(parents=True)
        old = dict(id='boundary', title='Old clip', decision='Check motion',
                   url='../boundary/viewer.html?model=reimu&clip=greet&expression=auto&autoplay=1')
        inputs = dict(model='reimu', clip='greet', expression='auto', decision=old['decision'])
        (self.topic/'topic.json').write_text(json.dumps(dict(command='viewer', title=old['title'],
                                                             inputs=inputs)), encoding='utf-8')
        playtest = dict(id='playtest', title='Playtest', decision='Try the behavior',
                        url='C:/Program Files/Git/.local/previews/boundary/index.html')
        other = dict(old, title='Other request', decision='Check the snapshot',
                     url='http://localhost:9000/boundary/viewer.html?model=reimu&clip=greet')
        database = target/'items.json'
        database.write_text(json.dumps([old, other, playtest]), encoding='utf-8')
        original = database.read_bytes()
        entries = [dict(id='motion-greet-reimu', category='performances', model='reimu', clip='greet',
                        tag='look-only')]
        (self.out/'entries.json').write_text(json.dumps(dict(entries=entries)), encoding='utf-8')
        refresh_inbox(self.out, entries)
        self.assertEqual(database.read_bytes(), original)
        markup = (target/'index.html').read_text(encoding='utf-8')
        self.assertIn('entry=motion-greet-reimu&amp;autoplay=1', markup)
        self.assertIn('href="../boundary/index.html"', markup)
        self.assertIn('localhost:9000/boundary/viewer.html', markup)
        self.assertIn(other['decision'], markup)

        for ident, link in [('new-motion', ['--entry', 'motion-greet-reimu', '--no-video']),
                            ('static-art', ['--url', '../boundary/index.html', '--look-only', '--by', 'Test Model · high']),
                            ('invalid', ['--entry', 'unknown'])]:
            result = self.run_cli('inbox', 'add', ident, '--title', ident, '--decision', 'Check', *link)
            self.assertEqual(result.returncode, 1 if ident == 'invalid' else 0, result.stderr)
        markup = (target/'index.html').read_text(encoding='utf-8')
        self.assertIn('../player.html?entry=motion-greet-reimu', markup)
        # A player card is judged under its own card id, never the entry id, so `inbox prune` finds the verdict.
        self.assertEqual(markup.count('data-verdict-id="new-motion"'), 1)
        self.assertNotIn('data-verdict-id="motion-greet-reimu"', markup)
        import preview
        records = {'new-motion': dict(id='new-motion', verdict='pass', ts='2026-12-17T01:00:00.000+00:00')}
        card = next(i for i in json.loads((target/'items.json').read_text(encoding='utf-8')) if i['id'] == 'new-motion')
        self.assertTrue(preview.passed_card(self.out, card, records))
        self.assertFalse(preview.passed_card(self.out, card, {}))
        self.assertIn('data-verdict-id="static-art"', markup)
        self.assertNotIn('data-verdict-id="playtest"', markup)

    def test_inbox_kinds_backfill_and_page(self):
        from preview import infer_kind, refresh_inbox

        target = self.out/'inbox'
        target.mkdir(parents=True)
        (self.out/'art-demo').mkdir()
        (self.out/'art-demo/pic.png').write_bytes(b'x')
        (self.out/'art-demo/index.html').write_text('<img src="pic.png">', encoding='utf-8')
        rows = [dict(id='art-demo', title='Art', url='../art-demo/index.html', decision='Look'),
                dict(id='playtest-1', title='Play', url='../playtest-1/index.html', decision='Try'),
                dict(id='clip', title='Clip', url='../clip/viewer.html?model=reimu', decision='Watch'),
                dict(id='misc', title='Misc <b>', url='../misc/index.html', decision='Choose one')]
        (target/'items.json').write_text(json.dumps(rows), encoding='utf-8')
        self.assertEqual([infer_kind(row) for row in rows], ['art', 'playtest', 'motion', 'art'])
        result = self.run_cli('inbox', 'add', 'forced', '--title', 'F', '--decision', 'D',
                              '--url', '../forced/index.html', '--kind', 'art', '--by', 'Test Model · low')
        self.assertEqual(result.returncode, 0, result.stderr)
        items = json.loads((target/'items.json').read_text(encoding='utf-8'))
        self.assertEqual([item['kind'] for item in items], ['art', 'playtest', 'motion', 'art', 'art'])
        refresh_inbox(self.out, [])
        markup = (target/'index.html').read_text(encoding='utf-8')
        for ident in ('art-demo', 'clip', 'forced', 'misc'):
            self.assertIn(f'data-verdict-id="{ident}"', markup)
        for ident in ('playtest-1',):
            self.assertNotIn(f'data-verdict-id="{ident}"', markup)
        self.assertIn('src="../art-demo/pic.png"', markup)
        self.assertIn('target="_blank"', markup)
        self.assertIn('id="only-pending"', markup)
        self.assertIn('Misc &lt;b&gt;', markup)
        self.assertIn('<h3>F</h3><p class="by">负责：Test Model · low</p>', markup)
        self.assertEqual(markup.count('<p class="by">'), 1)
        self.assertIn('<h3>Art</h3><p class="decision">', markup)
        self.assertIn('待审 <span class="pending-count">3</span> / 共 3', markup)
        self.assertIn('<b id="pending-total">4</b>', markup)
        self.assertIn('<section class="kind" id="playtest-live"', markup)
        self.assertIn('src="/preview/review/playtest.js"', markup)

    def test_inbox_by_is_required_for_art_and_review_and_set_by_backfills(self):
        target = self.out / 'inbox'
        target.mkdir(parents=True)
        (self.out / 'old-art').mkdir()
        (self.out / 'old-art/index.html').write_text('<img src="pic.png">', encoding='utf-8')
        (self.out / 'art-gen').mkdir()
        (self.out / 'art-gen/index.html').write_text(
            '<!doctype html><meta name="generator" content="preview.py faces"><img src="a.png">', encoding='utf-8')
        (target / 'items.json').write_text(json.dumps([dict(
            id='old-art', title='旧美术', decision='看', url='../old-art/index.html', kind='art')], ensure_ascii=False), encoding='utf-8')
        # Art and review cards refuse to register without --by; look-only art and inferred art too.
        for extra in (['--kind', 'art', '--url', '../old-art/index.html'],
                      ['--kind', 'review', '--url', '../art-gen/index.html'],
                      ['--url', '../art-gen/index.html', '--look-only']):
            without = self.run_cli('inbox', 'add', 'no-by', '--title', 'T', '--decision', 'D', *extra)
            self.assertNotEqual(without.returncode, 0, extra)
            self.assertIn('--by', without.stderr)
        # Optional for motion, playtest and decision cards.
        ok = self.run_cli('inbox', 'add', 'motion-ok', '--kind', 'motion', '--title', '动作卡',
                          '--decision', '看动作', '--url', '../art-gen/index.html')
        self.assertEqual(ok.returncode, 0, ok.stderr)
        items = {item['id']: item for item in json.loads((target / 'items.json').read_text(encoding='utf-8'))}
        self.assertNotIn('by', items['old-art'])
        self.assertNotIn('by', items['motion-ok'])
        markup = (target / 'index.html').read_text(encoding='utf-8')
        self.assertNotIn('class="by"', markup)
        # set-by backfills an existing card and renders the line under its title.
        result = self.run_cli('inbox', 'set-by', 'old-art', '用户自己的 GPT 会话')
        self.assertEqual(result.returncode, 0, result.stderr)
        items = {item['id']: item for item in json.loads((target / 'items.json').read_text(encoding='utf-8'))}
        self.assertEqual(items['old-art']['by'], '用户自己的 GPT 会话')
        self.assertNotIn('by', items['motion-ok'])
        markup = (target / 'index.html').read_text(encoding='utf-8')
        self.assertIn('<h3>旧美术</h3><p class="by">负责：用户自己的 GPT 会话</p>', markup)
        missing = self.run_cli('inbox', 'set-by', 'no-such-card', 'X · high')
        self.assertNotEqual(missing.returncode, 0)
        self.assertIn('Unknown inbox item', missing.stderr)
        empty = self.run_cli('inbox', 'set-by', 'old-art', '  ')
        self.assertNotEqual(empty.returncode, 0)
        self.assertIn('不能为空', empty.stderr)

    def test_inbox_decision_and_manual_playtest_cards(self):
        target = self.out/'inbox'
        result = self.run_cli('inbox', 'add', 'motion-row', '--title', '动作条目', '--decision', '看动作',
                              '--kind', 'motion', '--url', '../boundary/index.html')
        self.assertEqual(result.returncode, 0, result.stderr)
        questions = self.base/'questions.json'
        questions.write_text(json.dumps([
            dict(q='先做哪一项？', options=['慢而稳', '快但险'], recommended=1),
            dict(q='要不要保留旧入口？', options=['保留', '删除']),
        ], ensure_ascii=False), encoding='utf-8')
        result = self.run_cli('inbox', 'add', 'plan', '--kind', 'decision', '--title', '下一步方案',
                              '--url', '../boundary/index.html', '--questions-json', str(questions))
        self.assertEqual(result.returncode, 0, result.stderr)
        result = self.run_cli('inbox', 'add', 'scene-row', '--kind', 'playtest', '--scene', 'hat_crowd',
                              '--title', 'PD-13 超载翻船', '--decision', '看翻船后孩子的反应')
        self.assertEqual(result.returncode, 0, result.stderr)
        items = {item['id']: item for item in json.loads((target/'items.json').read_text(encoding='utf-8'))}
        self.assertEqual(items['plan']['kind'], 'decision')
        self.assertEqual(items['plan']['questions'][0]['recommended'], 1)
        self.assertNotIn('url', items['scene-row'])
        self.assertEqual((items['scene-row']['scene'], items['scene-row']['kind']), ('hat_crowd', 'playtest'))
        self.assertIn('看翻船后孩子的反应', items['scene-row']['decision'])
        markup = (target/'index.html').read_text(encoding='utf-8')
        self.assertIn('data-decision-id="plan"', markup)
        self.assertIn('data-question="2"', markup)
        self.assertLess(markup.index('data-option="快但险"'), markup.index('data-option="慢而稳"'))
        self.assertIn('快但险（推荐）', markup)
        self.assertIn('src="/preview/review/decisions.js"', markup)
        self.assertIn('data-manual-scene="hat_crowd"', markup)
        self.assertIn('PD-13 超载翻船', markup)
        self.assertNotIn('data-verdict-id="scene-row"', markup)
        # 要你决定 is listed first after the live 试玩 section.
        self.assertLess(markup.index('id="playtest-live"'), markup.index('要你决定'))
        self.assertLess(markup.index('要你决定'), markup.index('<h2>动作<small>'))

    def test_inbox_decision_and_manual_playtest_reject_missing_inputs(self):
        result = self.run_cli('inbox', 'add', 'no-questions', '--kind', 'decision', '--title', 'T')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('--questions-json', result.stderr)
        bad = self.base/'bad-questions.json'
        bad.write_text(json.dumps([dict(q='Q', options=['only'])]), encoding='utf-8')
        result = self.run_cli('inbox', 'add', 'bad', '--kind', 'decision', '--title', 'T',
                              '--questions-json', str(bad))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('2–4 个选项', result.stderr)
        result = self.run_cli('inbox', 'add', 'scene-row', '--kind', 'playtest', '--scene', 'hat_crowd',
                              '--title', 'T')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('--decision', result.stderr)
        result = self.run_cli('inbox', 'add', 'wrong-kind', '--kind', 'art', '--title', 'T',
                              '--decision', 'D', '--scene', 'hat_crowd')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('--scene 只用于试玩条目', result.stderr)

    def test_verdicts_cli_lists_decision_answers(self):
        import preview
        import review_verdicts

        log = self.out/'verdicts.jsonl'
        review_verdicts.append(dict(id='decision.plan.2', choice='快但险', note='先做最简单的'), log)
        review_verdicts.append(dict(id='playtest.hat_crowd.229582efa', verdict='fail'), log)
        with mock.patch.object(review_verdicts, 'LOG', log), mock.patch.object(sys, 'argv', ['preview.py', 'verdicts']):
            buffer = io.StringIO()
            with contextlib.redirect_stdout(buffer):
                self.assertEqual(preview.main(), 0)
        text = buffer.getvalue()
        self.assertIn('plan 第 2 问：快但险（备注：先做最简单的）', text)
        self.assertIn('"playtest.hat_crowd.229582efa"', text)

    def test_verdict_reasons_round_trip(self):
        import review_verdicts

        log = self.out/'verdicts.jsonl'
        log.write_text(json.dumps(dict(id='old', verdict='fail', note='stiff', ts='t')) + '\n', encoding='utf-8')
        record = review_verdicts.append(dict(id='new', verdict='fail', reasons=['穿模', '看不清'], note='腿'), log)
        review_verdicts.append(dict(id='plain', verdict='pass'), log)
        latest = review_verdicts.latest(log)
        self.assertEqual(latest['new']['reasons'], ['穿模', '看不清'])
        self.assertEqual(latest['new'], record)
        self.assertEqual(latest['old']['reasons'], [])
        self.assertEqual(latest['old']['note'], 'stiff')
        self.assertEqual(latest['plain']['reasons'], [])
        for bad in ('x', ['a'] * 21, [1], ['']):
            with self.assertRaises(ValueError):
                review_verdicts.append(dict(id='bad', verdict='fail', reasons=bad), log)
        titled = review_verdicts.append(dict(id='playtest.hat_crowd.229582efa', verdict='fail', title='PD-13 超载翻船'), log)
        self.assertEqual(review_verdicts.latest(log)['playtest.hat_crowd.229582efa']['title'], 'PD-13 超载翻船')
        self.assertNotIn('title', latest['plain'])
        self.assertEqual(titled['title'], 'PD-13 超载翻船')
        for bad in ('', 'x' * 81, 7):
            with self.assertRaises(ValueError):
                review_verdicts.append(dict(id='bad', verdict='pass', title=bad), log)

    def test_video_sequence_chains_clips_and_labels_faces(self):
        self.assert_rejected(self.run_cli('video', 'boundary', '--model', 'reimu',
                                          '--sequence', 'water_plunge,no_such_clip'),
                             'Unknown clip reimu/no_such_clip')
        result = self.run_cli('video', 'boundary', '--model', 'reimu,chen',
                              '--sequence', 'water_plunge,water_gasp',
                              '--sequence', 'water_plunge,water_flail_tail',
                              '--fps', '10', '--size', '96', '96')
        self.assertEqual(result.returncode, 0, result.stderr)
        page_html = (self.topic/'index.html').read_text(encoding='utf-8')
        for label in ('reimu-seq1.mp4', 'chen-seq1.mp4', 'chen-seq2.mp4', 'water_plunge', 'teary_pant', 'water_flail_tail'):
            self.assertIn(label, page_html)
        self.assertNotIn('reimu-seq2.mp4', page_html)
        probe = subprocess.run([str(ffmpeg_path()), '-hide_banner', '-i', str(self.topic/'reimu-seq1.mp4')],
                               capture_output=True, text=True)
        self.assertIn('Duration: 00:00:02.20', probe.stderr)

    def test_refresh_preserves_handwritten_inbox(self):
        from preview import refresh_inbox

        target = self.out/'inbox'
        target.mkdir()
        page = target/'index.html'
        page.write_bytes(b'<p>Pending decisions and hand-written instructions</p>')
        before = page.read_bytes()
        refresh_inbox(self.out, [])
        self.assertEqual(page.read_bytes(), before)
        self.assertFalse((target/'items.json').exists())

    def before_rev_page(self, command, *args):
        topic = f'test-{command}-rev'
        result = self.run_cli(command, topic, '--before-rev', 'b6df1f19d', '--no-inbox', *args)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(list((ROOT/'.local/tmp').glob(f'{topic}-before-*')))
        output = self.out/topic
        markup = (output/'index.html').read_text(encoding='utf-8')
        self.assertIn(f'<meta name="generator" content="preview.py {command}">', markup)
        for name in ('灵梦', '魔理沙'):
            self.assertIn(f'<td class="n">{name}</td>', markup)
        return output, markup

    def test_faces_review_layout_before_rev_and_cleanup(self):
        from PIL import ImageChops
        out_dir, markup = self.before_rev_page(
            'faces', '--title', '脸部对比自检', '--decision', '第一问：吃惊睁眼可以吗？（通过／不通过）',
            '--decision', '第二问：白眼忍耐可以吗？', '--pair', 'surprise|idle|surprise|surprise',
            '--pair', 'endure|idle|endure|endure')
        self.assertIn('<link rel="stylesheet" href="/preview/review/verdicts.css">', markup)
        self.assertIn('<script type="module" src="/preview/review/verdicts.js"></script>', markup)
        self.assertNotIn('<div class="ask"><ol>', markup)
        self.assertLess(markup.index('<h2>1. 受惊逃跑</h2>'), markup.index('<h2>2. 白眼忍耐</h2>'))
        # The question, usage note and verdict must belong to the same numbered section.
        for i, (title, question) in enumerate([('受惊逃跑', '第一问：吃惊睁眼可以吗？'), ('白眼忍耐', '第二问：白眼忍耐可以吗？')], 1):
            section = markup.split(f'<h2>{i}. {title}</h2>')[1].split('<h2>')[0]
            use = section.index('<p class="use"')
            self.assertIn('>用在：', section[use:use + 120])
            self.assertLess(section.index(question), use)
            self.assertLess(use, section.index(f'data-verdict-id="test-faces-rev.{i}" data-kind="art" data-title="{i}. {title}"'))
        self.assertNotIn('（通过／不通过）', markup)
        self.assertIn('<th>改前</th><th>改后</th>', markup)
        self.assertNotIn('remilia', markup)
        self.assertNotIn('蕾米莉亚', markup)
        # Verify before (b6df1f19d) and after (working tree with face-parts redraw) actually differ in pixels.
        b_img = Image.open(out_dir / 'pair-2-reimu-before.png')
        a_img = Image.open(out_dir / 'pair-2-reimu-after.png')
        self.assertIsNotNone(ImageChops.difference(b_img, a_img).getbbox(alpha_only=False))
        self.assertFalse((self.out / 'inbox').exists())

    def test_faces_single_decision_inbox_and_invalid_before_rev(self):
        result = self.run_cli(
            'faces', 'test-faces-single',
            '--title', '单问表情页',
            '--decision', '这两张看着行不行？',
            '--by', 'Test Model · high',
            '--pair', 'surprise|idle|neutral|surprise',
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        markup = (self.out / 'test-faces-single/index.html').read_text(encoding='utf-8')
        self.assertNotIn('<div class="ask">', markup)
        self.assertIn('<meta name="generator" content="preview.py faces">', markup)
        self.assertLess(markup.index('这两张看着行不行？'),
                        markup.index('data-verdict-id="test-faces-single.1" data-kind="art"'))
        question = markup.index('这两张看着行不行？')
        use = markup.index('<p class="use"')
        control = markup.index('data-verdict-id="test-faces-single.1" data-kind="art"')
        self.assertIn('>用在：', markup[use:use + 120])
        self.assertLess(question, use)
        self.assertLess(use, control)
        items = json.loads((self.out / 'inbox/items.json').read_text(encoding='utf-8'))
        self.assertEqual(items[0]['id'], 'test-faces-single')
        self.assertEqual(items[0]['kind'], 'art')
        self.assertEqual(items[0]['by'], 'Test Model · high')
        self.assertIn('每一项下面单独点', items[0]['decision'])
        inbox_html = (self.out / 'inbox/index.html').read_text(encoding='utf-8')
        self.assertIn('data-card-id="test-faces-single"', inbox_html)
        self.assertIn('data-collection="test-faces-single.1"', inbox_html)
        self.assertIn('（1 项，待审 <span class="collection-pending">1</span>）', inbox_html)
        self.assertIn('<p class="by">负责：Test Model · high</p>', inbox_html)

        no_by = self.run_cli('faces', 'test-faces-no-by', '--decision', '这两张看着行不行？',
                             '--pair', 'surprise|idle|neutral|surprise')
        self.assertNotEqual(no_by.returncode, 0)
        self.assertIn('--by', no_by.stderr)
        self.assertFalse((self.out / 'test-faces-no-by').exists())

        bad = self.run_cli('faces', 'test-faces-badrev', '--before-rev', 'not_a_real_git_rev_000',
                           '--pair', 'surprise|idle|surprise|surprise')
        self.assertNotEqual(bad.returncode, 0)
        self.assertIn('--before-rev is not a valid Git commit', bad.stderr)
        self.assertFalse(list((ROOT/'.local/tmp').glob('test-faces-badrev-before-*')))

    def test_face_usage_line_names_rows_overrides_java_and_replacement(self):
        import face_part_impact as FPI

        registry = {'face_a': {'kind': 'standard'}, 'face_b': {'kind': 'standard'},
                    'face_c': {'kind': 'standard'}, 'frame_a': {'frame_of': 'face_a'}}
        names = {
            'face': {'face_a': ['脸甲', '描述甲'], 'face_b': ['脸乙', '描述乙'], 'face_c': ['脸丙', '描述丙'],
                     'frame_a': ['帧甲', '']},
            'entry': {f'e{i}': [f'条目{n}', ''] for i, n in enumerate('一二三四五六', 1)},
            'row': {'r1': ['条目五', ''], 'r2': ['行二', ''], 'r3': ['行三', ''], 'r4': ['行四', ''], 'r5': ['行五', '']},
            'clip': {'clip_x': ['片段甲', '']},
        }
        usage = {'faces': {
            'face_a': dict(rows=['r1', 'r2', 'r3', 'r4', 'r5'], entries=[f'e{i}' for i in range(1, 7)],
                           states=['state:state_a'], activities=['activity:act_a'],
                           clip_faces=['fallback:clip_x'], java_sites=[['F.java', 1, 'x']] * 3,
                           counts=dict(rows=5, states=1, activities=1, clip_faces=1, java_sites=3)),
            'face_b': dict(rows=[], entries=[], states=['state:operation.fixed'],
                           activities=['activity:toilet.urge(band=mild)'], clip_faces=['fallback:clip_x'],
                           java_sites=[['F.java', 1, 'x']] * 2,
                           counts=dict(rows=0, states=1, activities=1, clip_faces=1, java_sites=2)),
            'face_c': dict(rows=[], entries=[], states=[], activities=[], clip_faces=[], java_sites=[],
                           counts=dict(rows=0, states=0, activities=0, clip_faces=0, java_sites=0)),
        }}
        line = FPI.preview_usage_line('face_a', usage, registry=registry, names=names)
        self.assertEqual(line, '用在：描述甲：条目一、条目二、条目三、条目四、条目五、条目六、行二、行三'
                              '等；共 11 处。')
        self.assertEqual(FPI.preview_usage_line('frame_a', usage, registry=registry, names=names), line)

        replaced = FPI.preview_usage_line('face_a', usage, '旧脸', registry=registry, names=names)
        self.assertTrue(replaced.endswith('；共 11 处（替代原来的“旧脸”）。'), replaced)

        # A face with no rows still gets its description and plain-word state override / Java uses.
        self.assertEqual(FPI.preview_usage_line('face_b', usage, registry=registry, names=names),
                         '用在：描述乙。状态覆盖 operation.fixed；活动覆盖 toilet.urge(band=mild)；'
                         '片段回退 片段甲；Java 直接调用 2 处；共 5 处。')
        self.assertEqual(FPI.preview_usage_line('face_c', usage, registry=registry, names=names),
                         '用在：描述丙。没有演出行、状态覆盖或 Java 直接调用。')

        # Only a before-face gone from the registry is reported as replaced/merged.
        self.assertIsNone(FPI.replacement_name('face_a', 'face_b', registry=registry, names=names))
        self.assertIsNone(FPI.replacement_name('same', 'same', registry={}, names={}))
        self.assertEqual(FPI.replacement_name('merged', 'face_b', registry=registry,
                                              names={'face': {'merged': ['旧名', '']}}), '旧名')
        self.assertEqual(FPI.replacement_name('gone', 'face_b', rev_faces={'gone': ['历史名', '']},
                                              registry=registry, names={}), '历史名')
        self.assertEqual(FPI.replacement_name('ghost_face', 'face_b', registry=registry, names=names), 'ghost_face')

    def test_video_defaults_before_rev_and_generator_meta(self):
        out_dir, markup = self.before_rev_page(
            'video', '--clip', 'idle', '--fps', '6', '--size', '96', '96',
            '--title', '动作改前改后自检', '--decision', '待机动作看着自然吗？')
        self.assertNotIn('<div class="ask">', markup)
        self.assertLess(markup.index('待机动作看着自然吗？'),
                        markup.index('data-verdict-id="test-video-rev.1" data-kind="motion" data-title="1. 待机"'))
        self.assertIn('<th>改前 ｜ 改后</th>', markup)
        for name in ('reimu', 'marisa'):
            self.assertTrue((out_dir/f'{name}-idle.mp4').is_file())

        both = self.run_cli('video', 'test-video-both', '--before', 'b6df1f19d', '--before-rev', 'b6df1f19d')
        self.assertNotEqual(both.returncode, 0)
        self.assertIn('Use either --before or --before-rev', both.stderr)

    def test_video_verdict_items_replace_sections_and_append_numbering(self):
        base = ['video', 'test-video-items', '--model', 'reimu', '--clip', 'idle',
                '--fps', '4', '--size', '64', '64', '--no-inbox']
        result = self.run_cli(*base, '--verdict-item', '灵梦|灵梦待机自然吗？',
                              '--verdict-item', '魔理沙|魔理沙待机自然吗？')
        self.assertEqual(result.returncode, 0, result.stderr)
        markup = (self.out/'test-video-items/index.html').read_text(encoding='utf-8')
        self.assertEqual(markup.count('data-verdict-id="test-video-items.'), 2)
        self.assertLess(markup.index('灵梦待机自然吗？'), markup.index('data-verdict-id="test-video-items.1"'))
        self.assertIn('data-verdict-id="test-video-items.2" data-kind="motion" data-title="魔理沙"', markup)
        self.assertIn('<h2>逐项判定</h2>', markup)

        appended = self.run_cli(*base, '--append', '--verdict-item', '转身|转身顺吗？')
        self.assertEqual(appended.returncode, 0, appended.stderr)
        markup = (self.out/'test-video-items/index.html').read_text(encoding='utf-8')
        self.assertIn('data-verdict-id="test-video-items.1"', markup)
        self.assertIn('data-verdict-id="test-video-items.3"', markup)
        self.assertIn('<h2>3. 待机</h2>', markup)

        both = self.run_cli(*base, '--decision', 'Q', '--verdict-item', 'A|B')
        self.assertNotEqual(both.returncode, 0)
        self.assertIn('--verdict-item replaces the per-section controls', both.stderr)

    def test_video_angles_can_share_one_item(self):
        result = self.run_cli('video', 'test-video-angles', '--model', 'reimu', '--clip', 'idle', '--fps', '4', '--size', '64', '64',
                              '--view', '20', '18', '--view', '75', '20', '--one-item', '--decision', '两个角度都看，自然吗？', '--no-inbox')
        self.assertEqual(result.returncode, 0, result.stderr)
        markup = (self.out/'test-video-angles/index.html').read_text(encoding='utf-8')
        self.assertEqual(markup.count('data-verdict-id='), 1)
        self.assertEqual(markup.count('<video '), 2)
        self.assertIn('<h2>1. 待机</h2>', markup)
        for angle in ('机位 20°', '机位 75°'):
            self.assertIn(angle, markup)

    def test_demo_card_writes_the_playtest_verdict_of_a_watch_only_scene(self):
        import playtest_list
        import preview

        for scene in ('greet_close', 'pile_guard', 'rain_life'):
            demo = self.out / f'demo-{scene}'
            demo.mkdir()
            (demo / 'index.html').write_text('x', encoding='utf-8')
            (demo / 'demo.mp4').write_bytes(b'x')
            (demo / 'digest.json').write_text(json.dumps(
                dict(scene=dict(id=scene, label=f'{scene} 场景')), ensure_ascii=False), encoding='utf-8')
        items = [dict(id='demo-greet_close', title='演示', decision='看录像', kind='motion', url='../demo-greet_close/index.html'),
                 dict(id='demo-pile_guard', title='演示', decision='看录像', kind='motion', url='../demo-pile_guard/index.html'),
                 dict(id='demo-rain_life', title='演示', decision='看录像', kind='motion', url='../demo-rain_life/index.html')]
        target = self.out / 'inbox'
        target.mkdir()
        with (mock.patch.object(playtest_list, 'installed_commit', return_value='abcdef012' + '0' * 31),
              mock.patch.object(playtest_list, 'demo_scenes', return_value=['greet_close'])):
            preview.write_inbox_page(target, items)
        demos = (self.out / 'demos/index.html').read_text(encoding='utf-8')
        # greet_close asks nothing of the player: its demo writes the in-game row's playtest record.
        self.assertIn('data-verdict-id="playtest.greet_close.abcdef012"', demos)
        self.assertNotIn('data-verdict-id="demo-greet_close"', demos)
        # pile_guard needs a right-click: its demo keeps the demo's own record.
        self.assertIn('data-verdict-id="demo-pile_guard"', demos)
        # rain_life is watch-only but not waiting for playtest acceptance: its earlier demo verdict keeps applying.
        self.assertIn('data-verdict-id="demo-rain_life"', demos)
        index = (target / 'index.html').read_text(encoding='utf-8')
        self.assertIn('data-collection="playtest.greet_close.abcdef012 demo-pile_guard demo-rain_life"', index)
        # The page lists the ids it counts as waiting, so verdicts.js can tell a stale record from a new one.
        self.assertIn('data-collection-pending="playtest.greet_close.abcdef012 demo-pile_guard demo-rain_life"', index)
        self.assertIn('待审 <span class="collection-pending">3</span>', index)

    def test_manual_playtest_card_shows_for_a_watch_only_scene(self):
        result = self.run_cli('inbox', 'add', 'pt-watch', '--kind', 'playtest', '--scene', 'greet_close',
                              '--title', '只看', '--decision', '看')
        self.assertEqual(result.returncode, 0, result.stderr)
        index = (self.out/'inbox/index.html').read_text(encoding='utf-8')
        self.assertIn('data-card-id="pt-watch"', index)
        self.assertIn('data-manual-scene="greet_close"', index)

    def test_inbox_verifies_add_remove_and_catches_stale_index(self):
        import argparse
        import preview

        (self.out/'item-page').mkdir()
        (self.out/'item-page/index.html').write_text(
            '<!doctype html><meta name="generator" content="preview.py faces">'
            '<div data-verdict-id="item-page.1" data-kind="art" data-title="一"></div>'
            '<div data-verdict-id="item-page.2" data-kind="art" data-title="二"></div>', encoding='utf-8')
        # Normal add + remove for regular card, playtest card (with --scene), demo-* card and a per-item review page.
        for args, cid in [
            (['add', 'plain-card', '--title', '普通卡', '--decision', '确认', '--url', '../boundary/index.html', '--by', 'Test Model · high'], 'plain-card'),
            (['add', 'scene-card', '--kind', 'playtest', '--scene', 'pile_guard', '--title', '试玩卡', '--decision', '看打招呼'], 'scene-card'),
            (['add', 'demo-greet_close', '--title', '演示卡', '--decision', '看录像', '--url', '../demo-greet_close/index.html', '--kind', 'motion'], 'demo-greet_close'),
            (['add', 'item-page', '--title', '逐项页', '--decision', '逐项看', '--url', '../item-page/index.html', '--kind', 'art', '--by', 'Test Model · high'], 'item-page'),
        ]:
            res = self.run_cli('inbox', *args)
            self.assertEqual(res.returncode, 0, res.stderr)
            index_html = (self.out / 'inbox/index.html').read_text(encoding='utf-8')
            if cid.startswith('demo-'):
                token = preview.demo_verdict(self.out, cid)[0]
                self.assertIn(token, index_html)
                self.assertIn(f'data-card-id="{cid}"', (self.out / 'demos/index.html').read_text(encoding='utf-8'))
            else:
                self.assertIn(f'data-card-id="{cid}"', index_html)
                if cid == 'item-page':
                    self.assertIn('data-collection="item-page.1 item-page.2"', index_html)
                    self.assertIn('（2 项，待审 <span class="collection-pending">2</span>）', index_html)
            rm = self.run_cli('inbox', 'remove', cid)
            self.assertEqual(rm.returncode, 0, rm.stderr)
            index_html = (self.out / 'inbox/index.html').read_text(encoding='utf-8')
            self.assertNotIn(f'data-card-id="{cid}"', index_html)
            if cid.startswith('demo-'):
                self.assertNotIn(token, index_html)
                self.assertFalse((self.out / 'demos/index.html').exists())

        # Deliberately broken writer: write_inbox_page fails to update index.html on add -> raises and rolls back items.json.
        inbox_dir = self.out / 'inbox'
        (inbox_dir / 'index.html').write_text('<html>stale</html>', encoding='utf-8')
        items_before = (inbox_dir / 'items.json').read_bytes()
        with mock.patch.object(preview, 'OUT', self.out), mock.patch.object(preview, 'write_inbox_page', return_value=None):
            with self.assertRaises(RuntimeError) as ctx:
                preview.inbox(argparse.Namespace(
                    action='add', id='stale-add', title='Stale', decision='Check',
                    url='../boundary/index.html', entry=None, look_only=False,
                    kind='art', scene=None, questions_json=None, by='Test Model · high',
                ))
        self.assertIn('stale-add', str(ctx.exception))
        self.assertEqual((inbox_dir / 'items.json').read_bytes(), items_before)

        # Deliberately broken writer on remove: card stays in stale index.html -> raises and rolls back items.json.
        res = self.run_cli('inbox', 'add', 'stay-card', '--title', 'T', '--decision', 'D', '--url', '../boundary/index.html',
                           '--by', 'Test Model · high')
        self.assertEqual(res.returncode, 0, res.stderr)
        items_with_card = (inbox_dir / 'items.json').read_bytes()
        with mock.patch.object(preview, 'OUT', self.out), mock.patch.object(preview, 'write_inbox_page', return_value=None):
            with self.assertRaises(RuntimeError) as ctx:
                preview.inbox(argparse.Namespace(action='remove', id='stay-card'))
        self.assertIn('stay-card', str(ctx.exception))
        self.assertEqual((inbox_dir / 'items.json').read_bytes(), items_with_card)

    def test_inbox_generator_meta_guard_refuses_handbuilt_and_keeps_other_kinds(self):
        # Hand-built face review page (like face-r6 without generator meta).
        hand_face = self.out / 'face-handbuilt'
        hand_face.mkdir(parents=True)
        (hand_face / 'index.html').write_text(
            '<!doctype html><h1>脸部对比</h1><table><tr><td><img src="a.png"></td></tr></table>',
            encoding='utf-8',
        )
        # Hand-built clip review page (with <video> and no generator meta).
        hand_clip = self.out / 'clip-handbuilt'
        hand_clip.mkdir(parents=True)
        (hand_clip / 'index.html').write_text(
            '<!doctype html><h1>动作片段对比</h1><video src="a.mp4"></video>',
            encoding='utf-8',
        )
        # Generated face & video pages with the generator meta tag.
        gen_face = self.out / 'face-gen'
        gen_face.mkdir(parents=True)
        (gen_face / 'index.html').write_text(
            '<!doctype html><meta name="generator" content="preview.py faces"><h1>脸部</h1><img src="a.png">',
            encoding='utf-8',
        )
        gen_video = self.out / 'video-gen'
        gen_video.mkdir(parents=True)
        (gen_video / 'index.html').write_text(
            '<!doctype html><meta name="generator" content="preview.py video"><h1>动作</h1><video src="a.mp4"></video>',
            encoding='utf-8',
        )

        # 1. --kind review refuses hand-built page without generator meta.
        r1 = self.run_cli('inbox', 'add', 'rev-bad', '--kind', 'review', '--title', 'T',
                          '--decision', 'D', '--url', '../face-handbuilt/index.html')
        self.assertNotEqual(r1.returncode, 0)
        self.assertIn('preview.py faces', r1.stderr)
        self.assertIn('preview.py video', r1.stderr)

        # 2. --kind review refuses missing page.
        r2 = self.run_cli('inbox', 'add', 'rev-missing', '--kind', 'review', '--title', 'T',
                          '--decision', 'D', '--url', '../does-not-exist/index.html')
        self.assertNotEqual(r2.returncode, 0)
        self.assertIn('preview.py faces', r2.stderr)

        # 3. Hand-built face review page refused even without --kind review.
        r3 = self.run_cli('inbox', 'add', 'face-handbuilt', '--kind', 'art', '--title', '脸部对比',
                          '--decision', '行不行', '--url', '../face-handbuilt/index.html')
        self.assertNotEqual(r3.returncode, 0)
        self.assertIn('preview.py faces', r3.stderr)

        # 4. Hand-built clip review page refused even without --kind review.
        r4 = self.run_cli('inbox', 'add', 'clip-handbuilt', '--kind', 'motion', '--title', '动作对比',
                          '--decision', '行不行', '--url', '../clip-handbuilt/index.html')
        self.assertNotEqual(r4.returncode, 0)
        self.assertIn('preview.py video', r4.stderr)

        # 5. Generated pages accepted under --kind review and mapped to art / motion.
        ok_face = self.run_cli('inbox', 'add', 'face-gen', '--kind', 'review', '--title', '脸部生成页',
                               '--decision', '行不行', '--url', '../face-gen/index.html', '--by', 'Test Model · high')
        self.assertEqual(ok_face.returncode, 0, ok_face.stderr)
        ok_vid = self.run_cli('inbox', 'add', 'video-gen', '--kind', 'review', '--title', '动作生成页',
                              '--decision', '行不行', '--url', '../video-gen/index.html', '--by', 'Test Model · high')
        self.assertEqual(ok_vid.returncode, 0, ok_vid.stderr)
        items = {item['id']: item for item in json.loads((self.out / 'inbox/items.json').read_text(encoding='utf-8'))}
        self.assertEqual(items['face-gen']['kind'], 'art')
        self.assertEqual(items['video-gen']['kind'], 'motion')
        self.assertEqual((items['face-gen']['by'], items['video-gen']['by']), ('Test Model · high', 'Test Model · high'))

        # 6. Other kinds (decision, playtest, entry) remain unchanged even when linking a hand-built page.
        q_file = self.base / 'q.json'
        q_file.write_text(json.dumps([dict(q='选哪个？', options=['A', 'B'])]), encoding='utf-8')
        ok_dec = self.run_cli('inbox', 'add', 'dec-ok', '--kind', 'decision', '--title', '决定',
                              '--url', '../face-handbuilt/index.html', '--questions-json', str(q_file))
        self.assertEqual(ok_dec.returncode, 0, ok_dec.stderr)
        ok_pt = self.run_cli('inbox', 'add', 'pt-ok', '--kind', 'playtest', '--scene', 'pile_guard',
                             '--title', '试玩', '--decision', '看效果', '--url', '../face-handbuilt/index.html')
        self.assertEqual(ok_pt.returncode, 0, ok_pt.stderr)
        (self.out / 'entries.json').write_text(json.dumps(dict(entries=[
            dict(id='motion-greet-reimu', category='performances', model='reimu', clip='greet', tag='look-only')
        ])), encoding='utf-8')
        ok_entry = self.run_cli('inbox', 'add', 'entry-ok', '--title', '放映室', '--decision', '看动作',
                                '--entry', 'motion-greet-reimu', '--no-video')
        self.assertEqual(ok_entry.returncode, 0, ok_entry.stderr)


class InboxPruneTests(unittest.TestCase):
    """`inbox prune` reads the same verdict ids the pages write and keeps anything that is not a current pass."""

    CLI = """
from pathlib import Path
import sys
import preview
import review_verdicts
review_verdicts.LOG = Path(sys.argv.pop(1))
sys.exit(preview.main())
"""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.base = Path(self.tmp.name)
        self.out = self.base/'previews'
        self.inbox = self.out/'inbox'
        self.inbox.mkdir(parents=True)
        self.log = self.base/'reports/verdicts.jsonl'
        self.items = [
            dict(id='demo-current', title='现在通过', decision='看录像', kind='motion', url='../demo-current/index.html'),
            dict(id='demo-stale', title='旧结论', decision='看录像', kind='motion', url='../demo-stale/index.html'),
            dict(id='demo-fail', title='不通过', decision='看录像', kind='motion', url='../demo-fail/index.html'),
            dict(id='demo-waiting', title='待审', decision='看录像', kind='motion', url='../demo-waiting/index.html'),
        ]
        (self.inbox/'items.json').write_text(json.dumps(self.items, ensure_ascii=False), encoding='utf-8')
        recorded = {'demo-current': '2026-12-01T00:00:00+00:00', 'demo-stale': '2026-12-05T00:00:00+00:00',
                    'demo-fail': '2026-12-01T00:00:00+00:00', 'demo-waiting': '2026-12-01T00:00:00+00:00'}
        for ident, stamp in recorded.items():
            demo = self.out/ident
            demo.mkdir()
            (demo/'digest.json').write_text(json.dumps(
                dict(scene=dict(id=ident[len('demo-'):]), recording=dict(recorded=stamp))), encoding='utf-8')
        self.write_records([
            dict(id='demo-current', verdict='pass', ts='2026-12-08T00:00:00+00:00'),   # newer than its video
            dict(id='demo-stale', verdict='pass', ts='2026-12-01T00:00:00+00:00'),     # older than the re-recorded video
            dict(id='demo-fail', verdict='fail', ts='2026-12-08T00:00:00+00:00'),
        ])

    def write_records(self, records):
        self.log.parent.mkdir(parents=True, exist_ok=True)
        self.log.write_text(''.join(json.dumps(dict(record, reasons=record.get('reasons', []),
                                                    note=record.get('note', '')), ensure_ascii=False) + '\n'
                                    for record in records), encoding='utf-8')

    def run_cli(self, *args, env=None):
        return subprocess.run([sys.executable, '-c', self.CLI, str(self.log), *args], cwd=ROOT/'scripts',
                              env={**os.environ, 'MCYUKKURI_PREVIEWS': str(self.out), 'PYTHONUTF8': '1', **(env or {})},
                              capture_output=True)

    def test_prune_removes_a_current_pass_and_keeps_stale_fail_and_waiting(self):
        before = (self.inbox/'items.json').read_bytes()
        dry = self.run_cli('inbox', 'prune', '--dry-run')
        self.assertEqual(dry.returncode, 0, dry.stderr.decode('utf-8', 'replace'))
        self.assertIn('would remove demo-current', dry.stdout.decode('utf-8'))
        self.assertIn('prune: 1 card(s) would be removed', dry.stdout.decode('utf-8'))
        self.assertEqual((self.inbox/'items.json').read_bytes(), before)

        result = self.run_cli('inbox', 'prune')
        self.assertEqual(result.returncode, 0, result.stderr.decode('utf-8', 'replace'))
        stdout = result.stdout.decode('utf-8')
        self.assertIn('remove demo-current', stdout)
        self.assertIn('prune: 1 card(s) removed', stdout)
        for kept in ('demo-stale', 'demo-fail', 'demo-waiting'):
            self.assertNotIn(f'remove {kept}', stdout)
        remaining = [item['id'] for item in json.loads((self.inbox/'items.json').read_text(encoding='utf-8'))]
        self.assertEqual(remaining, ['demo-stale', 'demo-fail', 'demo-waiting'])
        index = (self.inbox/'index.html').read_text(encoding='utf-8')
        self.assertNotIn('demo-current', index)
        demos = (self.out/'demos/index.html').read_text(encoding='utf-8')
        self.assertNotIn('demo-current', demos)
        for kept in ('demo-stale', 'demo-fail', 'demo-waiting'):
            self.assertIn(f'data-card-id="{kept}"', demos)

    def test_a_hands_on_card_carries_a_pass_between_identical_content_runtimes(self):
        import playtest_list
        import preview

        item = dict(id='pt-pile', title='试玩', decision='看', kind='playtest', scene='pile_guard')
        ident = f'playtest.pile_guard.{JUDGED[:9]}'
        records = {ident: dict(verdict='pass', ts='2026-12-11T12:00:00+00:00')}
        self.assertFalse(playtest_list.watch_only('pile_guard'))
        with mock.patch.object(playtest_list, 'installed_commit', return_value=SAME):
            self.assertTrue(preview.passed_card(self.out, item, records))
            self.assertFalse(preview.passed_card(self.out, item, {
                ident: dict(verdict='fail', ts='2026-12-11T12:00:00+00:00')}))
            self.assertFalse(preview.passed_card(self.out, item, {}))
        with mock.patch.object(playtest_list, 'installed_commit', return_value=CHANGED):
            self.assertFalse(preview.passed_card(self.out, item, records))

    def prune(self, accepting, items, records):
        """Run `inbox prune` in process with a fixed watch-only set and runtime, so the demo/playtest pairing is deterministic."""
        import argparse
        import playtest_list
        import preview

        (self.inbox/'items.json').write_text(json.dumps(items, ensure_ascii=False), encoding='utf-8')
        self.write_records(records)
        stdout = io.StringIO()
        with mock.patch.object(preview, 'OUT', self.out), \
                mock.patch.object(playtest_list, 'demo_scenes', return_value=accepting), \
                mock.patch.object(playtest_list, 'installed_commit', return_value='abcdef012' + '0' * 31), \
                contextlib.redirect_stdout(stdout):
            preview.inbox(argparse.Namespace(action='prune', dry_run=False))
        return stdout.getvalue()

    def write_demo(self, ident, scene, recorded):
        (self.out/ident).mkdir()
        (self.out/ident/'digest.json').write_text(json.dumps(
            dict(scene=dict(id=scene), recording=dict(recorded=recorded))), encoding='utf-8')

    def write_demo_card(self, scene, recorded, accepting):
        """The demo card of a watch-only scene, written under the scene's playtest id, with `accepting` as its list."""
        import playtest_list
        import preview

        self.write_demo(f'demo-{scene}', scene, recorded)
        item = dict(id=f'demo-{scene}', title='录像', decision='看录像', kind='motion', url=f'../demo-{scene}/index.html')
        with mock.patch.object(playtest_list, 'demo_scenes', return_value=accepting), \
                mock.patch.object(playtest_list, 'installed_commit', return_value=JUDGED):
            preview.write_inbox_page(self.inbox, [item])
        return item, (self.out/'demos/index.html').read_text(encoding='utf-8')

    def test_a_demo_card_shows_the_verdict_on_its_video_after_a_runtime_update(self):
        import preview

        ident = 'playtest.pred_range_watch.b81a0af07'
        self.write_records([dict(id=ident, verdict='fail', note='受击要换脸', ts='2026-12-11T12:45:57+00:00')])
        item, page = self.write_demo_card('pred_range_watch', '2026-12-11T04:44:31+00:00', ['pred_range_watch'])
        # The card writes new verdicts under the installed runtime, and shows the one that judged its video.
        self.assertIn(f'data-verdict-id="playtest.pred_range_watch.{JUDGED[:9]}"', page)
        self.assertIn(f'data-verdict-lookup-id="{ident}"', page)
        self.assertFalse(preview.passed_card(self.out, item, preview.verdict_records(self.out)))
        self.assertTrue(preview.passed_card(self.out, item, {ident: dict(verdict='pass', ts='2026-12-11T12:45:57+00:00')}))

    def test_a_replayed_video_waits_for_a_new_verdict(self):
        import preview

        self.write_records([dict(id='playtest.pred_range_watch.b81a0af07', verdict='pass',
                                 ts='2026-12-11T03:00:00+00:00')])
        item, page = self.write_demo_card('pred_range_watch', '2026-12-11T04:44:31+00:00', ['pred_range_watch'])
        self.assertIn('data-verdict-lookup-id=""', page)
        self.assertIn('data-verdict-after="2026-12-11T04:44:31+00:00"', page)
        self.assertFalse(preview.passed_card(self.out, item, preview.verdict_records(self.out)))
        self.assertIn('待审 <b id="pending-total">1</b> / 共 1 段', page)
        inbox_html = (self.inbox/'index.html').read_text(encoding='utf-8')
        self.assertIn(
            f'data-collection-after="{{&quot;playtest.pred_range_watch.{JUDGED[:9]}&quot;:&quot;2026-12-11T04:44:31+00:00&quot;}}"',
            inbox_html,
        )

    def test_verdicts_js_keeps_post_recording_verdict_after_static_page_reload(self):
        # Static demos/index.html and inbox/index.html bake data-verdict-after / data-collection-after at build time,
        # so reloading a page after saving a verdict must still show that verdict while keeping pre-recording ones stale.
        script = r"""
import {readFileSync} from 'node:fs';
const src = readFileSync('preview/review/verdicts.js', 'utf8');
const slice = src.slice(src.indexOf('const recordIn ='), src.indexOf('export async function mountVerdicts'));
const fn = new Function('document', 'recount', slice + '\nreturn {noteFirstSeen, recordFor, updateCollections};');

const makeTarget = (dataset) => ({dataset});
const makeCard = (dataset) => {
    const countNode = {textContent: ''};
    return {
        dataset,
        querySelectorAll: (sel) => sel === '.collection-pending' ? [countNode] : [],
        _countNode: countNode,
    };
};

// Simulate a fresh page reload AFTER the user saved verdicts at 02:05 (recording was 20:15 yesterday),
// while another demo still only has a stale pre-recording verdict from 18:35 yesterday.
const records = {
    'demo-judged': {id: 'demo-judged', verdict: 'fail', note: 'keep me', ts: '2026-12-18T02:05:00+00:00'},
    'demo-stale': {id: 'demo-stale', verdict: 'fail', note: 'old video', ts: '2026-12-17T18:35:00+00:00'},
    'art.1': {id: 'art.1', verdict: 'fail', note: 'tweak mouth', ts: '2026-12-18T02:08:00+00:00'},
    'playtest.live.123456789': {id: 'playtest.live.123456789', verdict: 'fail', note: 'stale runtime', ts: '2026-12-17T10:00:00+00:00'},
};

const demoCollection = makeCard({
    collection: 'demo-judged demo-stale',
    collectionPending: 'demo-judged demo-stale',
    collectionAfter: JSON.stringify({'demo-judged': '2026-12-17T20:15:00+00:00', 'demo-stale': '2026-12-17T19:58:00+00:00'}),
});
const artCollection = makeCard({
    collection: 'art.1',
    collectionPending: 'art.1',
    collectionAfter: JSON.stringify({'art.1': ''}),
});
const doc = {querySelectorAll: (sel) => sel === '[data-collection]' ? [demoCollection, artCollection] : []};
const mod = fn(doc, () => {});
mod.noteFirstSeen(records);

// Reloaded demo card with saved post-recording verdict must show it (not wipe to pending).
const judgedRec = mod.recordFor(records, makeTarget({
    verdictId: 'demo-judged', verdictLookupId: '', verdictAfter: '2026-12-17T20:15:00+00:00',
}));
if (judgedRec?.note !== 'keep me') throw new Error('expected saved post-recording verdict, got ' + JSON.stringify(judgedRec));

// Reloaded demo card with only a pre-recording verdict must stay pending.
const staleRec = mod.recordFor(records, makeTarget({
    verdictId: 'demo-stale', verdictLookupId: '', verdictAfter: '2026-12-17T19:58:00+00:00',
}));
if (staleRec !== undefined) throw new Error('expected stale verdict hidden, got ' + JSON.stringify(staleRec));

// Dynamic /playtest card without verdictAfter still uses firstSeen: stale at mount, updated on cross-tab save.
const liveTarget = makeTarget({verdictId: 'playtest.live.123456789', verdictLookupId: ''});
if (mod.recordFor(records, liveTarget) !== undefined) throw new Error('expected live unresolved card to stay pending');
const laterRecords = {...records, 'playtest.live.123456789': {id: 'playtest.live.123456789', verdict: 'pass', note: '', ts: '2026-12-18T02:10:00+00:00'}};
if (mod.recordFor(laterRecords, liveTarget)?.verdict !== 'pass') throw new Error('expected cross-tab update on live card');

// Collection cards must keep accurate pending counts after reload.
mod.updateCollections(records);
if (demoCollection._countNode.textContent !== 1 || demoCollection.dataset.status !== 'pending') {
    throw new Error('expected demo collection pending=1, got ' + demoCollection._countNode.textContent);
}
if (artCollection._countNode.textContent !== 0 || artCollection.dataset.status !== 'pass') {
    throw new Error('expected art collection pending=0, got ' + artCollection._countNode.textContent);
}
console.log('VERDICTS_JS_OK');
"""
        result = subprocess.run(['node', '--input-type=module', '-e', script], cwd=ROOT,
                                capture_output=True, text=True, encoding='utf-8')
        self.assertEqual(result.returncode, 0, result.stderr or result.stdout)
        self.assertIn('VERDICTS_JS_OK', result.stdout)

    def test_prune_removes_a_demo_whose_video_verdict_is_a_pass(self):
        scene = 'pred_range_watch'
        self.write_demo(f'demo-{scene}', scene, '2026-12-11T04:44:31+00:00')
        item = dict(id=f'demo-{scene}', title='录像', decision='看录像', kind='motion', url=f'../demo-{scene}/index.html')
        stdout = self.prune([scene], [item], [
            dict(id=f'playtest.{scene}.b81a0af07', verdict='pass', ts='2026-12-11T12:45:57+00:00')])
        self.assertIn(f'remove demo-{scene}', stdout)
        self.assertEqual(json.loads((self.inbox/'items.json').read_text(encoding='utf-8')), [])

    def test_prune_handles_a_watch_only_demo_under_its_playtest_id(self):
        items = [dict(id='demo-greet_close', title='打招呼', decision='看录像', kind='motion',
                      url='../demo-greet_close/index.html'),
                 dict(id='demo-rest_aboard', title='歇息', decision='看录像', kind='motion',
                      url='../demo-rest_aboard/index.html')]
        self.write_demo('demo-greet_close', 'greet_close', '2026-12-01T00:00:00+00:00')
        self.write_demo('demo-rest_aboard', 'rest_aboard', '2026-12-05T00:00:00+00:00')
        stdout = self.prune(['greet_close', 'rest_aboard'], items, [
            dict(id='playtest.greet_close.abcdef012', verdict='pass', ts='2026-12-08T00:00:00+00:00'),   # current
            dict(id='playtest.rest_aboard.abcdef012', verdict='pass', ts='2026-12-01T00:00:00+00:00'),  # older than its video
        ])
        self.assertIn('remove demo-greet_close', stdout)
        self.assertNotIn('remove demo-rest_aboard', stdout)
        self.assertEqual([item['id'] for item in json.loads((self.inbox/'items.json').read_text(encoding='utf-8'))],
                         ['demo-rest_aboard'])
        demos = (self.out/'demos/index.html').read_text(encoding='utf-8')
        self.assertIn('data-verdict-id="playtest.rest_aboard.abcdef012"', demos)

    def test_prune_removes_a_watch_only_manual_card_on_its_own_pass(self):
        import playtest_list
        import preview

        items = [dict(id='playtest-rest', title='歇息', decision='看', kind='playtest', scene='rest_aboard'),
                 dict(id='demo-rest_aboard', title='歇息', decision='看录像', kind='motion',
                      url='../demo-rest_aboard/index.html')]
        self.write_demo('demo-rest_aboard', 'rest_aboard', '2026-12-05T00:00:00+00:00')
        # The manual card is judged by its own verdict, whatever the paired demo video's time; the demo keeps waiting.
        stale = [dict(id='playtest.rest_aboard.abcdef012', verdict='pass', ts='2026-12-01T00:00:00+00:00')]
        stdout = self.prune(['rest_aboard'], items, stale)
        self.assertIn('remove playtest-rest', stdout)
        self.assertNotIn('remove demo-rest_aboard', stdout)
        self.assertEqual([item['id'] for item in json.loads((self.inbox/'items.json').read_text(encoding='utf-8'))],
                         ['demo-rest_aboard'])

    def test_prune_resolves_a_scene_number_to_its_scene_id(self):
        items = [dict(id='playtest-wt13', title='WT-13 亲油护崽引开', decision='看', kind='playtest', scene='WT-13')]
        stdout = self.prune(['sacrifice'], items, [
            dict(id='playtest.sacrifice.abcdef012', verdict='pass', ts='2026-12-08T00:00:00+00:00')])
        self.assertIn('remove playtest-wt13', stdout)
        self.assertEqual(json.loads((self.inbox/'items.json').read_text(encoding='utf-8')), [])

    def write_item_page(self, topic, count):
        """A review page with per-item verdict controls, as `preview.py faces|video` writes it."""
        (self.out/topic).mkdir()
        controls = ''.join(f'<div data-verdict-id="{topic}.{i}" data-kind="art" data-title="第 {i} 项"></div>'
                           for i in range(1, count + 1))
        (self.out/topic/'index.html').write_text(
            '<!doctype html><meta name="generator" content="preview.py faces">' + controls, encoding='utf-8')

    def test_prune_removes_a_per_item_card_only_when_every_item_passes(self):
        self.write_item_page('face-review', 2)
        items = [dict(id='face-review', title='表情两项', kind='art', decision='逐项看',
                      url='../face-review/index.html')]
        stamp = '2026-12-08T00:00:00+00:00'
        cases = [
            ([], False),
            ([dict(id='face-review.1', verdict='pass', ts=stamp)], False),
            ([dict(id='face-review.1', verdict='pass', ts=stamp),
              dict(id='face-review.2', verdict='fail', ts=stamp)], False),
            ([dict(id='face-review.1', verdict='pass', ts=stamp),
              dict(id='face-review.2', verdict='pass', ts=stamp)], True),
        ]
        for records, removed in cases:
            with self.subTest(records=records):
                stdout = self.prune([], items, records)
                self.assertEqual('remove face-review' in stdout, removed, stdout)
                remaining = json.loads((self.inbox/'items.json').read_text(encoding='utf-8'))
                self.assertEqual(bool(remaining), not removed)

    def test_verdicts_lists_per_item_records_under_their_card(self):
        self.write_item_page('face-review', 3)
        (self.inbox/'items.json').write_text(json.dumps([dict(
            id='face-review', title='表情三项', kind='art', decision='逐项看',
            url='../face-review/index.html')], ensure_ascii=False), encoding='utf-8')
        stamp = '2026-12-08T00:00:00+00:00'
        self.write_records([
            dict(id='face-review.1', verdict='pass', ts=stamp),
            dict(id='face-review.2', verdict='fail', title='第 2 项', note='眼睛偏了', ts=stamp),
        ])
        result = self.run_cli('verdicts')
        self.assertEqual(result.returncode, 0, result.stderr.decode('utf-8', 'replace'))
        text = result.stdout.decode('utf-8')
        self.assertIn('表情三项（待审 1 项）：', text)
        self.assertIn('face-review.1：通过', text)
        self.assertIn('第 2 项：不通过（备注：眼睛偏了）', text)
        self.assertNotIn('face-review.3：', text)

    def test_verdicts_prints_a_multi_byte_note_as_utf8_with_a_non_utf8_stdout(self):
        # The note ends in 。 (e3 80 82): the printer must emit UTF-8 whatever code page the console or capture layer
        # announces, so a UTF-8 reader never sees replacement bytes at the last character.
        self.write_records([dict(id='demo-multi', verdict='pass', note='完全和表现内容不符。',
                                 ts='2026-12-08T00:00:00+00:00')])
        result = self.run_cli('verdicts', env={'PYTHONIOENCODING': 'cp1252'})
        self.assertEqual(result.returncode, 0, result.stderr.decode('utf-8', 'replace'))
        text = result.stdout.decode('utf-8')
        self.assertEqual(json.loads(text[text.index('{'):])['demo-multi']['note'], '完全和表现内容不符。')


if __name__ == '__main__':
    unittest.main(verbosity=2)
