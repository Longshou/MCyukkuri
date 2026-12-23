"""The review server's live playtest list and the verdict title field, over a real local socket (no game, no browser)."""
from functools import partial
import gzip
import json
from http.server import ThreadingHTTPServer
import os
from pathlib import Path
import sys
import tempfile
import threading
import unittest
from unittest import mock
from urllib.error import HTTPError
from urllib.request import Request, urlopen

sys.path.insert(0, str(Path(__file__).resolve().parent))
import playtest_list
import review_verdicts
import serve_review

PAYLOAD = dict(format=1, since=None, until='229582efaa93477abca5ea43863391410ad92db2', items=[
    dict(status='复测失败', title='PD-13', watch='看点', fresh=True,
         scenes=[dict(id='hat_crowd', label='PD-13 超载翻船', field='池塘与河湾')])])


class ServerCase(unittest.TestCase):
    patch_menu = True

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        patches = [mock.patch.object(review_verdicts, 'LOG', self.tmp/'verdicts.jsonl')]
        if self.patch_menu:
            patches.append(mock.patch.object(playtest_list, 'menu_payload', return_value=PAYLOAD))
        for patch in patches:
            patch.start()
            self.addCleanup(patch.stop)
        server = ThreadingHTTPServer(('127.0.0.1', 0), serve_review.Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        self.base = f'http://127.0.0.1:{server.server_port}'

    def get(self, path):
        with urlopen(self.base + path) as response:
            return json.load(response)

    def post(self, body):
        request = Request(self.base + '/verdict', json.dumps(body).encode(), {'Content-Type': 'application/json'})
        with urlopen(request) as response:
            return json.load(response)


class ServeReviewTests(ServerCase):
    def test_playtest_serves_the_current_list_and_field_order(self):
        body = self.get('/playtest')
        self.assertEqual({k: v for k, v in body.items() if k != 'fields'}, PAYLOAD)
        self.assertEqual(body['fields'], [title for title, _ in playtest_list.load_museum()[2]])
        self.assertIn('池塘与河湾', body['fields'])

    def test_playtest_answers_bad_manifests_with_json(self):
        for error in (ValueError('bad json'), KeyError('commit')):
            with mock.patch.object(playtest_list, 'menu_payload', side_effect=error):
                with self.assertRaises(HTTPError) as caught:
                    self.get('/playtest')
            self.assertEqual(caught.exception.code, 500)
            self.assertIn('error', json.load(caught.exception))

    def test_playtest_reports_an_unreadable_list(self):
        with mock.patch.object(playtest_list, 'menu_payload', side_effect=FileNotFoundError('museum-runtime.json')):
            with self.assertRaises(HTTPError) as caught:
                self.get('/playtest')
        self.assertEqual(caught.exception.code, 500)
        self.assertIn('museum-runtime.json', json.load(caught.exception)['error'])

    def test_playtest_verdict_keeps_scene_runtime_and_title(self):
        ident = 'playtest.hat_crowd.' + PAYLOAD['until'][:9]
        self.post(dict(id=ident, verdict='fail', reasons=[], note='boat sank', title='PD-13 超载翻船'))
        self.assertEqual(self.get('/verdicts')[ident]['title'], 'PD-13 超载翻船')
        self.assertNotIn('playtest.hat_crowd.deadbeef0', self.get('/verdicts'))
        with self.assertRaises(HTTPError) as caught:
            self.post(dict(id=ident, verdict='pass', title='x' * 81))
        self.assertEqual(caught.exception.code, 400)

    def test_decision_answer_record_round_trip(self):
        ident = 'decision.wp-inbox-decisions.2'
        saved = self.post(dict(id=ident, choice='快但险', note='先做最简单的'))
        self.assertEqual((saved['id'], saved['choice'], saved['note']), (ident, '快但险', '先做最简单的'))
        self.assertIn('ts', saved)
        record = self.get('/verdicts')[ident]
        self.assertEqual((record['choice'], record['note']), ('快但险', '先做最简单的'))
        self.assertNotIn('verdict', record)
        for bad in (dict(id=ident), dict(id=ident, choice=''), dict(id=ident, choice='x' * 81),
                    dict(id=ident, choice='方案 A', note='x' * 501)):
            with self.subTest(bad=bad):
                with self.assertRaises(HTTPError) as caught:
                    self.post(bad)
                self.assertEqual(caught.exception.code, 400)
                self.assertIn('error', json.load(caught.exception))
        # A decision id without a choice is not a pass/fail verdict either.
        with self.assertRaises(HTTPError) as caught:
            self.post(dict(id=ident, verdict='pass'))
        self.assertEqual(caught.exception.code, 400)
        self.post(dict(id='motion-bare', verdict='pass'))
        self.assertEqual(self.get('/verdicts')['motion-bare']['verdict'], 'pass')


class LivePlaytestTests(ServerCase):
    """No menu_payload mock: /playtest reads the checkout's TODO and runtime manifest on every request."""
    patch_menu = False

    def setUp(self):
        super().setUp()
        (self.tmp/'docs').mkdir()
        (self.tmp/'.local/experimental-map').mkdir(parents=True)
        (self.tmp/'.local/experimental-map/museum-runtime.json').write_text(json.dumps(dict(commit=PAYLOAD['until'])))
        for patch in (
            mock.patch.object(playtest_list, 'ROOT', self.tmp),
            mock.patch.object(playtest_list, 'inbox_scenes', return_value=[]),
        ):
            patch.start()
            self.addCleanup(patch.stop)

    def write_todo(self, text):
        (self.tmp/'docs/TODO.md').write_text(text, encoding='utf-8')

    def test_todo_change_shows_on_the_next_request(self):
        self.write_todo('- **2026-11-22 反馈**（x）：\n  - 甲演出：已接入待试玩。DN-11 看孩子顶嘴。\n')
        first = self.get('/playtest')
        self.assertEqual([row['scenes'][0]['label'][:5] for row in first['items']], ['DN-11'])
        self.assertEqual(first['until'], PAYLOAD['until'])
        self.write_todo('- **2026-11-22 反馈**（x）：\n  - 乙演出：复测失败。DN-12 看睡位。\n')
        second = self.get('/playtest')
        self.assertEqual([(row['status'], row['scenes'][0]['label'][:5]) for row in second['items']], [('复测失败', 'DN-12')])


class CatalogReloadTests(ServerCase):
    """Scene catalog changes on disk are picked up by /playtest without restarting the server."""
    patch_menu = False

    def setUp(self):
        super().setUp()
        self.sdir = self.tmp / 'scripts'
        self.pdir = self.sdir / 'museum_scenarios_parts'
        self.pdir.mkdir(parents=True)
        (self.tmp / 'docs').mkdir()
        (self.tmp / '.local/experimental-map').mkdir(parents=True)
        (self.tmp / '.local/experimental-map/museum-runtime.json').write_text(json.dumps(dict(commit=PAYLOAD['until'])))
        (self.tmp / 'watch.json').write_text('{}', encoding='utf-8')
        (self.sdir / 'museum_dsl.py').write_text('MARKER = 1\n', encoding='utf-8')
        self._write_fields([('f1', '场地甲')])
        self._write_numbers({'alpha': 'TS-01'})
        (self.pdir / '01_test.py').write_text('add("alpha", "f1", "场景甲")\n', encoding='utf-8')
        (self.sdir / 'museum_scenarios.py').write_text(
            'import json\nfrom pathlib import Path\nfrom museum_fields import FIELDS, BY_ID\n'
            'NUMBERS = json.loads((Path(__file__).with_name("museum_scene_numbers.json")).read_text(encoding="utf-8"))\n'
            'class Scenario:\n'
            '    def __init__(self, sid, field, title):\n'
            '        self.id, self.field, self.title = sid, field, title\n'
            '        self.give, self.hands_on, self.steps = (), True, []\n'
            '        self.number = NUMBERS["numbers"][sid]\n'
            '        self.label = f"{self.number} {self.title}"\n'
            'S = []\n'
            'def watch_only(scene):\n'
            '    return not scene.give and not scene.hands_on\n'
            'def add(sid, field, title):\n'
            '    s = Scenario(sid, field, title)\n'
            '    S.append(s)\n'
            '    BY_ID[field].scenarios.append(s)\n'
            'for p in sorted((Path(__file__).with_name("museum_scenarios_parts")).glob("*.py")):\n'
            '    exec(compile(p.read_text(encoding="utf-8"), str(p), "exec"), globals())\n',
            encoding='utf-8',
        )

        saved_modules = {name: sys.modules.pop(name, None) for name in serve_review.CATALOG_MODULES}
        saved_stamp = serve_review._CATALOG_STAMP
        serve_review._CATALOG_STAMP = None
        sys.path.insert(0, str(self.sdir))

        def restore():
            if str(self.sdir) in sys.path:
                sys.path.remove(str(self.sdir))
            for name, mod in saved_modules.items():
                if mod is None:
                    sys.modules.pop(name, None)
                else:
                    sys.modules[name] = mod
            serve_review._CATALOG_STAMP = saved_stamp

        self.addCleanup(restore)
        for patch in (
            mock.patch.object(serve_review, 'ROOT', self.tmp),
            mock.patch.object(playtest_list, 'ROOT', self.tmp),
            mock.patch.object(playtest_list, 'WATCH_FILE', self.tmp / 'watch.json'),
            mock.patch.object(playtest_list, 'sessions', return_value=[]),
            mock.patch.object(playtest_list, 'inbox_scenes', return_value=[]),
        ):
            patch.start()
            self.addCleanup(patch.stop)

    def _bump_write(self, path, text):
        old_ns = path.stat().st_mtime_ns if path.exists() else 0
        path.write_text(text, encoding='utf-8')
        new_ns = max(path.stat().st_mtime_ns, old_ns + 1_000_000_000)
        os.utime(path, ns=(new_ns, new_ns))

    def _write_fields(self, rows):
        items = ', '.join(f'Field({fid!r}, {title!r})' for fid, title in rows)
        self._bump_write(
            self.sdir / 'museum_fields.py',
            'class Field:\n'
            '    def __init__(self, fid, title):\n'
            '        self.id, self.title, self.scenarios = fid, title, []\n'
            f'FIELDS = [{items}]\n'
            'BY_ID = {f.id: f for f in FIELDS}\n',
        )

    def _write_numbers(self, mapping):
        self._bump_write(self.sdir / 'museum_scene_numbers.json', json.dumps({'numbers': mapping}))

    def test_new_scene_and_field_reload_without_restart(self):
        (self.tmp / 'docs/TODO.md').write_text('- **2026-12-10 反馈**：\n  - 甲：已接入待试玩。TS-01 看甲。\n', encoding='utf-8')
        first = self.get('/playtest')
        self.assertEqual([row['scenes'][0]['id'] for row in first['items']], ['alpha'])
        self.assertEqual(first['fields'], ['场地甲'])

        # Unchanged files do not trigger a reload.
        with serve_review.CATALOG_LOCK:
            self.assertFalse(serve_review.refresh_scene_catalog())

        # Land a new field and a new scene in a new part file: next request sees both without restarting.
        self._write_fields([('f1', '场地甲'), ('f2', '场地乙')])
        self._write_numbers({'alpha': 'TS-01', 'beta': 'TS-02'})
        self._bump_write(self.pdir / '02_new.py', 'add("beta", "f2", "场景乙")\n')
        (self.tmp / 'docs/TODO.md').write_text('- **2026-12-10 反馈**：\n  - 乙：已接入待试玩。TS-02 看乙。\n', encoding='utf-8')
        second = self.get('/playtest')
        self.assertEqual([row['scenes'][0]['id'] for row in second['items']], ['beta'])
        self.assertEqual(second['fields'], ['场地甲', '场地乙'])

        # Transient syntax error reports 500 JSON and recovers cleanly once fixed.
        self._bump_write(self.pdir / '02_new.py', 'add("beta", \n')
        with self.assertRaises(HTTPError) as caught:
            self.get('/playtest')
        self.assertEqual(caught.exception.code, 500)
        self.assertIn('error', json.load(caught.exception))

        self._bump_write(self.pdir / '02_new.py', 'add("beta", "f2", "场景乙修订")\n')
        third = self.get('/playtest')
        self.assertEqual(third['items'][0]['scenes'][0]['label'], 'TS-02 场景乙修订')


class GzipTests(ServerCase):
    TARGET = '/preview/review/timeline.mjs'

    def setUp(self):
        super().setUp()
        server = ThreadingHTTPServer(('127.0.0.1', 0), partial(serve_review.Handler, directory=str(serve_review.ROOT)))
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        self.base = f'http://127.0.0.1:{server.server_port}'

    def fetch(self, headers):
        try:
            return urlopen(Request(self.base + self.TARGET, headers=headers))
        except HTTPError as error:
            return error

    def test_text_assets_are_gzipped_only_when_accepted(self):
        raw = (serve_review.ROOT / 'preview/review/timeline.mjs').read_bytes()
        with self.fetch({'Accept-Encoding': 'gzip, deflate'}) as response:
            self.assertEqual(response.headers['Content-Encoding'], 'gzip')
            self.assertEqual(gzip.decompress(response.read()), raw)
        for refusal in ({}, {'Accept-Encoding': 'identity'}, {'Accept-Encoding': 'gzip;q=0'}):
            with self.fetch(refusal) as response:
                self.assertIsNone(response.headers['Content-Encoding'])
                self.assertEqual(response.read(), raw)

    def test_range_requests_stay_uncompressed(self):
        with self.fetch({'Accept-Encoding': 'gzip', 'Range': 'bytes=0-9'}) as response:
            self.assertEqual(response.status, 206)
            self.assertIsNone(response.headers['Content-Encoding'])
            self.assertEqual(len(response.read()), 10)

    def test_compressed_bytes_are_cached_by_mtime(self):
        target = serve_review.ROOT / 'preview/review/timeline.mjs'
        self.assertIs(serve_review.gzipped_file(target), serve_review.gzipped_file(target))

    def test_media_is_never_gzipped(self):
        self.assertFalse(serve_review.accepts_gzip(None))
        self.assertTrue(serve_review.accepts_gzip('br, gzip;q=0.8'))
        self.assertNotIn('.mp4', serve_review.GZIP_SUFFIXES)


if __name__ == '__main__':
    unittest.main(verbosity=2)
