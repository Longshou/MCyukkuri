"""Offline tests and negative controls for the Wiki preview workbench and --check link verifier."""
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_wiki_pages as W

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.local/previews'


class WikiWorkbenchTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if not (OUT / 'wiki/index.html').is_file():
            raise RuntimeError('Build the workbench first with scripts/build_preview_hub.py')

    def test_built_wiki_passes_check_cleanly(self):
        errors, summary = W.check_wiki(OUT)
        self.assertEqual(errors, [], f'{summary}\n' + '\n'.join(errors[:20]))

    def test_home_and_six_templates_have_cross_links_and_chrome(self):
        checks = [
            ('index.html', ['id="filters"', 'id="catalog"', 'id="status"', 'wiki/cat/species.html', 'inbox/index.html', 'wiki/assets/wiki.css']),
            ('wiki/index.html', ['id="filters"', 'id="catalog"', 'id="status"', 'cat/species.html', '../inbox/index.html', 'assets/wiki.css']),
            ('wiki/species/reimu.html', ['../cat/species.html', '../motion/', '../expression/', '../item/reimu_ribbon.html', '../scene/', '../sounds/index.html?species=reimu', '../../player.html?entry=model-reimu']),
            ('wiki/item/reimu_ribbon.html', ['../cat/items.html', '../species/reimu.html', '../../player.html?entry=item-reimu_ribbon']),
            ('wiki/expression/happy.html', ['../cat/expressions.html', '../performance/', '../species/reimu.html', '../../player.html?entry=model-']),
            ('wiki/motion/greet.html', ['../cat/motions.html', '../performance/', '../species/reimu.html', '../../player.html?entry=motion-greet-']),
            ('wiki/performance/leak.html', ['../cat/motions.html', '../motion/', '../expression/leak_startle.html', '../species/reimu.html', '../../player.html?entry=leak']),
            ('wiki/scene/den_family.html', ['../cat/ecology.html', '../species/reimu.html', '../species/marisa.html']),
            ('wiki/sounds/index.html', ['id="sounds-browser"', 'data-sound-species="reimu"']),
            ('wiki/archive/index.html', ['专项与历史归档', '../index.html']),
            ('wiki/search.html', ['id="search-page"', 'id="page-search-input"']),
        ]
        for rel, snippets in checks:
            with self.subTest(page=rel):
                text = (OUT / rel).read_text(encoding='utf-8')
                self.assertNotIn('127.0.0.1', text)
                self.assertNotIn('/F:/', text)
                self.assertIn('class="breadcrumbs"', text)
                self.assertIn('id="wiki-sidebar"', text)
                self.assertIn('id="wiki-search-input"', text)
                for needle in snippets:
                    self.assertIn(needle, text, f'{rel} missing {needle!r}')

    def test_search_and_sound_json_are_valid_and_relative(self):
        search = json.loads((OUT / 'wiki/data/search.json').read_text(encoding='utf-8'))
        types = {row['t'] for row in search}
        self.assertTrue({'species', 'expression', 'motion', 'performance', 'item', 'scene', 'event'} <= types)
        for row in search:
            self.assertFalse(row['u'].startswith('/'), row)
            self.assertNotIn('127.0.0.1', row['u'])
        meta = json.loads((OUT / 'wiki/data/sounds-meta.json').read_text(encoding='utf-8'))
        self.assertGreater(meta['total'], 1000)
        reimu = json.loads((OUT / 'wiki/data/sounds-reimu.json').read_text(encoding='utf-8'))
        self.assertGreater(len(reimu), 100)
        self.assertTrue(reimu[0][4].startswith('../../../../src/'))

    def _minimal_copy(self, base):
        """Copy a small valid slice of the built Wiki for fast negative-control mutation tests."""
        dest = base / 'previews'
        (dest / 'wiki/assets').mkdir(parents=True)
        (dest / 'wiki/data').mkdir(parents=True)
        (dest / 'wiki/cat').mkdir(parents=True)
        (dest / 'inbox').mkdir(parents=True)
        shutil.copy2(OUT / 'index.html', dest / 'index.html')
        shutil.copy2(OUT / 'player.html', dest / 'player.html')
        shutil.copy2(OUT / 'inbox/index.html', dest / 'inbox/index.html')
        shutil.copy2(OUT / 'wiki/assets/wiki.css', dest / 'wiki/assets/wiki.css')
        shutil.copy2(OUT / 'wiki/assets/wiki.js', dest / 'wiki/assets/wiki.js')
        # Replace index.html with a tiny self-contained valid page for isolated negative tests
        valid_home = (
            '<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><title>Test</title>'
            '<link rel="stylesheet" href="./wiki/assets/wiki.css">'
            '<script type="module" src="./wiki/assets/wiki.js"></script></head>'
            '<body><header><input type="search" id="wiki-search-input"></header>'
            '<nav class="breadcrumbs"><a href="./index.html">首页</a><a href="./inbox/index.html">待你查看</a></nav>'
            '<main><div id="status">ok</div><div id="filters"></div><div id="catalog"></div></main></body></html>\n'
        )
        (dest / 'index.html').write_text(valid_home, encoding='utf-8')
        (dest / 'wiki/data/search.json').write_text(json.dumps([
            dict(t='species', tl='种族', id='reimu', n='灵梦', s='普通种', u='index.html', i='')
        ], ensure_ascii=False), encoding='utf-8')
        errors, _ = W.check_wiki(dest)
        self.assertEqual(errors, [], f'Baseline minimal copy must pass: {errors}')
        return dest

    def test_negative_controls_catch_broken_links_hosts_html_and_js(self):
        cases = [
            ('broken-relative-link', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="./wiki/missing.html">x</a></div>', 'broken relative link'),
            ('forbidden-127', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="http://127.0.0.1:8766/">x</a></div>', 'forbidden'),
            ('forbidden-drive-path', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="/F:/yukkuri/a.png">x</a></div>', 'forbidden'),
            ('root-absolute-link', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="/preview/hub/style.css">x</a></div>', 'root-absolute link'),
            ('unclosed-tag', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><span>oops</div>', 'mismatched'),
            ('duplicate-id', 'index.html', '<div id="catalog"></div>', '<div id="catalog"></div><div id="catalog"></div>', 'duplicate id'),
            ('broken-js', 'wiki/assets/wiki.js', 'const body', 'const body = {{{', 'JS syntax error'),
            ('broken-search-json', 'wiki/data/search.json', 'index.html', 'wiki/no-such-page.html', 'broken target'),
        ]
        for label, rel, old, new, expected_msg in cases:
            with self.subTest(case=label), tempfile.TemporaryDirectory() as tmp:
                dest = self._minimal_copy(Path(tmp))
                target = dest / rel
                text = target.read_text(encoding='utf-8')
                self.assertIn(old, text)
                target.write_text(text.replace(old, new, 1), encoding='utf-8')
                errors, _ = W.check_wiki(dest)
                self.assertTrue(errors, f'{label} must fail check_wiki')
                self.assertTrue(any(expected_msg in e for e in errors), f'{label}: expected {expected_msg!r} in {errors}')


if __name__ == '__main__':
    unittest.main(verbosity=2)
