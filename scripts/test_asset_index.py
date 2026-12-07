"""Offline tests of the asset index (`asset_index.py`): the name checker and the page scan catch their broken inputs, the picture
standard is fixed, and the index built from the real sources is fully named with relations that agree in both directions."""
from pathlib import Path
import sys
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import asset_index as A


def tiny_index(**names):
    """An index with one face, one clip and one row, and the name table the test gives."""
    vocab = {k: {} for k in A.VOCAB}
    ix = dict(faces={'happy': dict(name='', desc='')}, clips={'hop': dict(name='', desc='')}, rows={'r1': dict(name='', desc='')},
              entries={}, showcases={}, vocab=vocab, cues=[])
    table = {k: {i: tuple(v) for i, v in rows.items()} for k, rows in names.items()}
    return ix, table


class NameCheckTests(unittest.TestCase):
    def problems(self, ix, table):
        with mock.patch.object(A, 'names', return_value=table), mock.patch.object(A, 'vocab_ids', return_value=set()):
            for kind, recs in (('face', ix['faces']), ('clip', ix['clips']), ('row', ix['rows'])):
                for i, rec in recs.items():
                    rec['name'], rec['desc'] = table.get(kind, {}).get(i, ('', ''))
            unnamed = [dict(kind=k, id=i) for k, recs in (('face', ix['faces']), ('clip', ix['clips']), ('row', ix['rows']))
                       for i, r in recs.items() if not r['name'] or not r['desc']]
            ix['worklists'] = dict(unnamed=unnamed, dangling=[])
            return A.problems(ix)

    def test_complete_table_passes(self):
        ix, table = tiny_index(face={'happy': ['闭眼大笑', '开怀']}, clip={'hop': ['跳跃', '向上跳']}, row={'r1': ['问候', '笑着打招呼']})
        self.assertEqual(self.problems(ix, table), [])

    def test_missing_name_fails(self):
        ix, table = tiny_index(face={'happy': ['闭眼大笑', '开怀']}, clip={'hop': ['跳跃', '向上跳']}, row={})
        self.assertTrue(any('row r1: no name' in p for p in self.problems(ix, table)))

    def test_missing_description_fails(self):
        ix, table = tiny_index(face={'happy': ['闭眼大笑', '']}, clip={'hop': ['跳跃', '向上跳']}, row={'r1': ['问候', '笑']})
        self.assertTrue(any('face happy: no name' in p for p in self.problems(ix, table)))

    def test_duplicate_name_within_a_kind_fails(self):
        ix, table = tiny_index(face={'happy': ['笑', '一'], 'sad': ['笑', '二']}, clip={'hop': ['跳跃', '跳']}, row={'r1': ['问候', '笑']})
        ix['faces']['sad'] = dict(name='', desc='')
        self.assertTrue(any("share the name '笑'" in p for p in self.problems(ix, table)))

    def test_same_name_in_two_kinds_passes(self):
        ix, table = tiny_index(face={'happy': ['跳跃', '一']}, clip={'hop': ['跳跃', '跳']}, row={'r1': ['跳跃', '笑']})
        self.assertEqual(self.problems(ix, table), [])

    def test_latin_name_fails(self):
        ix, table = tiny_index(face={'happy': ['happy笑', '一']}, clip={'hop': ['跳跃', '跳']}, row={'r1': ['问候', '笑']})
        self.assertTrue(any('Latin letters' in p for p in self.problems(ix, table)))

    def test_latin_description_fails_outside_backquotes_only(self):
        ix, table = tiny_index(face={'happy': ['笑', '用 `neutral` 改出']}, clip={'hop': ['跳跃', '跳']}, row={'r1': ['问候', 'hello']})
        found = self.problems(ix, table)
        self.assertTrue(any('row r1: description has Latin' in p for p in found))
        self.assertFalse(any('face happy: description' in p for p in found))

    def test_stale_id_fails(self):
        ix, table = tiny_index(face={'happy': ['笑', '一'], 'gone': ['走了', '删掉的']}, clip={'hop': ['跳跃', '跳']}, row={'r1': ['问候', '笑']})
        self.assertTrue(any('face gone: named in names.json but no such id' in p for p in self.problems(ix, table)))

    def test_dangling_reference_fails_but_export_fallback_is_reported_only(self):
        ix, table = tiny_index(face={'happy': ['笑', '一']}, clip={'hop': ['跳跃', '跳']}, row={'r1': ['问候', '笑']})
        with mock.patch.object(A, 'names', return_value=table), mock.patch.object(A, 'vocab_ids', return_value=set()):
            for kind, recs in (('face', ix['faces']), ('clip', ix['clips']), ('row', ix['rows'])):
                for i, rec in recs.items():
                    rec['name'], rec['desc'] = table[kind][i]
            ix['worklists'] = dict(unnamed=[], dangling=[dict(where='row r1', missing='clip nope'),
                                                         dict(where='clip x (lore)', missing='face y', export_fallback=True)])
            found = A.problems(ix)
        self.assertEqual(found, ['dangling: row r1 names a missing clip nope'])


class PageScanTests(unittest.TestCase):
    def test_id_outside_markers_is_caught(self):
        page = '<main><h1>happy_face</h1><p>普通 run</p></main><footer></footer>'
        hits = A.TextScan().untranslated(page)
        self.assertEqual(len(hits), 2, hits)

    def test_ids_in_markers_code_and_scene_cards_pass(self):
        page = ('<main><h1>闭眼大笑<small class="aid">happy</small></h1><p><code>scripts/asset_index.py</code></p>'
                '<a class="vcard vcard-scene"><p>needs.temperature=cold</p></a><img alt="x"><p>第 1 步 0.5 秒</p></main><footer>x</footer>')
        self.assertEqual(A.TextScan().untranslated(page), [])


class PictureStandardTests(unittest.TestCase):
    def test_key_frames(self):
        self.assertEqual(A.clip_times(2.0, True), [0.0, 0.5, 1.0, 1.5])
        self.assertEqual(A.clip_times(3.0, False), [0.0, 1.0, 2.0, 3.0])

    def test_reference_form_order(self):
        self.assertEqual(A.picture_form(['marisa', 'reimu']), 'reimu')
        self.assertEqual(A.picture_form(['house_reimu', 'flandre']), 'flandre')
        self.assertEqual(A.picture_form(['house_reimu', 'house_marisa']), 'house_marisa')
        self.assertIsNone(A.picture_form([]))

    def test_scene_field_scan(self):
        text = r'\[lead\][^\n]*beat=lead_hurry face=(?:surprise|afraid|teary_pant) line=x clip=mood_flick shown=happy'
        found = {m.group(2) for m in A.SCENE_FIELDS.finditer(text)}
        self.assertIn('surprise|afraid|teary_pant', found)
        self.assertIn('mood_flick', found)
        self.assertIn('happy', found)


class RealIndexTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ix = A.build()

    def test_checker_is_clean(self):
        self.assertEqual(A.problems(self.ix), [])

    def test_every_asset_named_in_chinese(self):
        for table in ('faces', 'clips', 'rows', 'entries'):
            for i, rec in self.ix[table].items():
                with self.subTest(table=table, id=i):
                    self.assertTrue(rec['name'] and rec['desc'])
                    self.assertIsNone(A.LATIN.search(rec['name']))

    def test_relations_agree_both_ways(self):
        ix = self.ix
        for rid, r in ix['rows'].items():
            for c in r['clips']:
                self.assertIn(rid, ix['clips'][c]['rows'])
            for f in r['faces']:
                base = f[:-2] if f.endswith('_b') and f[:-2] in ix['faces'] else f
                self.assertIn(rid, ix['faces'][base]['rows'], (rid, f))
        for fid, f in ix['faces'].items():
            for rid in f['rows']:
                self.assertTrue(set(f['frames']) & set(ix['rows'][rid]['faces']))
            for c in f['clips']:
                self.assertTrue(any(s['face'] in f['frames'] for s in ix['clips'][c]['faces']))

    def test_every_form_plays_or_never_asks_every_row(self):
        for rid, r in self.ix['rows'].items():
            self.assertEqual(set(r['play']), {f['id'] for f in self.ix['forms']})
            self.assertTrue(set(r['play'].values()) <= {'direct', 'fallback', 'gap', 'never'})


if __name__ == '__main__':
    unittest.main(verbosity=2)
