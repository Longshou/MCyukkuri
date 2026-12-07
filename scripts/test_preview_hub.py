"""Offline tests and negative controls for the Wiki preview workbench and --check link verifier."""
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_wiki_pages as W

ROOT = Path(__file__).resolve().parents[1]
OUT = Path(os.environ.get('MCYUKKURI_PREVIEWS', ROOT / '.local/previews')).resolve()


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
            ('index.html', ['id="filters"', 'id="catalog"', 'id="status"', 'wiki/cat/species.html', 'wiki/cat/demos.html', 'inbox/index.html', 'wiki/assets/wiki.css', 'id="sidebar-close"']),
            ('wiki/index.html', ['id="filters"', 'id="catalog"', 'id="status"', 'cat/species.html', 'cat/demos.html', '../inbox/index.html', 'assets/wiki.css', 'id="sidebar-close"']),
            ('wiki/species/reimu.html', ['../cat/species.html', '../cat/species.html#grp-normal', '← 返回种族与形态', '../motion/', '../expression/', '../item/reimu_ribbon.html', '../scene/', '../sounds/index.html?species=reimu', '../../player.html?entry=model-reimu', 'data-lazy-species="reimu"']),
            ('wiki/item/reimu_ribbon.html', ['../cat/items.html', '../cat/items.html#sub-headwear', '← 返回物品与方块', '../species/reimu.html', '../../player.html?entry=item-reimu_ribbon']),
            ('wiki/expression/happy.html', ['../cat/expressions.html', '← 返回情绪与表情', '../performance/', '../species/reimu.html', '../../player.html?entry=model-']),
            ('wiki/motion/greet.html', ['../cat/motions.html', '← 返回动作与演出', '../performance/', '../species/reimu.html', '../../player.html?entry=motion-greet-']),
            ('wiki/performance/leak.html', ['../cat/motions.html', '← 返回动作与演出', '../motion/', '../expression/leak_startle.html', '../species/reimu.html', '../../player.html?entry=leak']),
            ('wiki/cat/asset-index.html', ['asset-worklists.html', 'expressions.html#fam-joy', 'motions.html#mf-emotion', 'class="aid"']),
            ('wiki/cat/asset-worklists.html', ['id="w-gaps"', 'id="w-dangling"', 'id="w-copies"', '../expression/', '../motion/']),
            ('wiki/scene/den_family.html', ['../cat/ecology.html', '../cat/ecology.html#field-den', '← 返回野外、家油与水上', '../species/reimu.html', '../species/marisa.html', 'class="entity-pager"']),
            ('wiki/sounds/index.html', ['id="sounds-browser"', 'data-sound-species="reimu"', 'id="sound-species-link"']),
            ('wiki/archive/index.html', ['id="archive-browser"', '专项与历史归档', '../index.html']),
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
                self.assertIn('id="sidebar-toggle"', text)
                self.assertIn('id="sidebar-close"', text)
                for needle in snippets:
                    self.assertIn(needle, text, f'{rel} missing {needle!r}')

    def test_information_architecture_order_and_no_duplicate_nav(self):
        home = (OUT / 'index.html').read_text(encoding='utf-8')
        sidebar_m = re.search(r'<aside id="wiki-sidebar".*?</aside>', home, re.S)
        self.assertIsNotNone(sidebar_m)
        sidebar = sidebar_m.group(0)
        # Priority order: 待你查看 -> 种族与形态 -> 场景与录像 -> 动作与演出 -> 情绪与表情 -> 物品与方块 -> 声音与台词 -> 玩法专题 -> 专项与历史归档
        ordered = ['待你查看', '种族与形态', '场景与录像', '动作与演出', '情绪与表情', '物品与方块', '声音与台词', '身体、伤病与头饰', '专项与历史归档']
        positions = [sidebar.index(label) for label in ordered]
        self.assertEqual(positions, sorted(positions), f'Sidebar order mismatch: {list(zip(ordered, positions))}')
        # Duplicate legacy tool block must not appear in sidebar
        self.assertNotIn('梳理与专门工具', sidebar)
        self.assertNotIn('3D 模型旧版总览', sidebar)
        # Home must not show English "Wiki" in visible headings/footer or repeat idle Reimu portrait across perf cards
        self.assertNotIn('油库里工作台 Wiki', home)
        self.assertLessEqual(home.count('./models/thumbs/reimu.png'), 3, 'Home repeats static Reimu thumb too many times')
        self.assertIn('perf-face-strip', home)
        self.assertIn('portal-audio', home)

    def test_page_weight_budgets_and_lazy_data_payloads(self):
        reimu_kb = (OUT / 'wiki/species/reimu.html').stat().st_size / 1024
        marisa_kb = (OUT / 'wiki/species/marisa.html').stat().st_size / 1024
        species_total_kb = sum(p.stat().st_size for p in (OUT / 'wiki/species').glob('*.html')) / 1024
        nest_kb = (OUT / 'wiki/item/yukkuri_nest.html').stat().st_size / 1024
        archive_kb = (OUT / 'wiki/archive/index.html').stat().st_size / 1024
        self.assertLess(reimu_kb, 50, f'reimu.html too heavy: {reimu_kb:.1f} KB')
        self.assertLess(marisa_kb, 50, f'marisa.html too heavy: {marisa_kb:.1f} KB')
        self.assertLess(species_total_kb, 800, f'All 24 species HTML too heavy: {species_total_kb:.1f} KB')
        self.assertLess(nest_kb, 40, f'yukkuri_nest.html too heavy: {nest_kb:.1f} KB')
        self.assertLess(archive_kb, 50, f'archive/index.html too heavy: {archive_kb:.1f} KB')

        reimu_data = json.loads((OUT / 'wiki/data/species/reimu.json').read_text(encoding='utf-8'))
        self.assertGreater(len(reimu_data['motions']), 100)
        self.assertGreater(len(reimu_data['faces']), 80)
        self.assertGreater(len(reimu_data['scenes']), 100)
        item_scenes = json.loads((OUT / 'wiki/data/item-scenes.json').read_text(encoding='utf-8'))
        self.assertIn('yukkuri_nest', item_scenes)
        self.assertGreater(len(item_scenes['yukkuri_nest']), 50)
        archive = json.loads((OUT / 'wiki/data/archive.json').read_text(encoding='utf-8'))
        self.assertIsInstance(archive, list)

    def test_no_video_scenes_and_no_dead_ends(self):
        den = (OUT / 'wiki/scene/den_family.html').read_text(encoding='utf-8')
        self.assertIn('暂无实录视频', den)
        self.assertIn('/function mcylab:scn/den_family', den)
        self.assertIn('data-copy="/function mcylab:scn/den_family"', den)
        self.assertIn('出场形态（点进看三维模型）', den)
        # Prev/next pager in sorted label order: DN-01 next should be DN-02
        self.assertIn('DN-02', den)

        settle = (OUT / 'wiki/scene/settle_forest.html').read_text(encoding='utf-8')
        self.assertIn('暂无实录视频', settle)
        self.assertIn('群落生成说明', settle)

        # No-image item avoids dead-end player link and guides to real scenario/category
        nb = (OUT / 'wiki/item/field_notebook.html').read_text(encoding='utf-8')
        self.assertIn('暂缺离线外观', nb)
        self.assertNotIn('在放映室放大查看', nb)
        self.assertIn('../cat/expressions.html', nb)

        # Species with no siblings / no scenes still have outgoing related links
        alice = (OUT / 'wiki/species/alice.html').read_text(encoding='utf-8')
        self.assertIn('同分类其他形态', alice)
        reimu_face = (OUT / 'wiki/species/reimu_face.html').read_text(encoding='utf-8')
        self.assertIn('查看同源「灵梦」出场场景', reimu_face)

    def test_search_and_sound_json_chinese_and_id_matching(self):
        search = json.loads((OUT / 'wiki/data/search.json').read_text(encoding='utf-8'))
        types = {row['t'] for row in search}
        self.assertTrue({'species', 'expression', 'motion', 'performance', 'item', 'scene', 'event'} <= types)
        for row in search:
            self.assertFalse(row['u'].startswith('/'), row)
            self.assertNotIn('127.0.0.1', row['u'])
        events = [row for row in search if row['t'] == 'event']
        self.assertTrue(events)
        untranslated_events = [row['id'] for row in events if not re.search(r'[\u4e00-\u9fff]', row['n'])]
        self.assertEqual(untranslated_events, [], f'Untranslated sound events: {untranslated_events[:10]}')

        meta = json.loads((OUT / 'wiki/data/sounds-meta.json').read_text(encoding='utf-8'))
        self.assertGreater(meta['total'], 1000)
        self.assertEqual(len(meta['eventLabels']), len(events))
        reimu = json.loads((OUT / 'wiki/data/sounds-reimu.json').read_text(encoding='utf-8'))
        self.assertGreater(len(reimu), 100)
        self.assertTrue(reimu[0][4].startswith('../../../../src/'))

        # Execute real JS search engine (preview/hub/app.js) in Node against built search.json
        node_script = """
import {readFileSync} from 'node:fs';
import {queryRecords} from './preview/hub/app.js';
const records = JSON.parse(readFileSync(process.argv[1], 'utf-8'));
const cases = [
    ['灵梦', 'species', 'reimu'],
    ['reimu_ribbon', 'item', 'reimu_ribbon'],
    ['reimu ribbon', 'item', 'reimu_ribbon'],
    ['PD08', 'scene', 'shore_family'],
    ['DN-01', 'scene', 'den_family'],
    ['隔玻璃', 'event', 'glass_wait'],
    ['afraid', 'event', 'afraid'],
    ['害怕', 'event', 'afraid'],
];
for (const [q, type, expectId] of cases) {
    const hits = queryRecords(records, q, type);
    if (!hits.some(r => r.id === expectId)) {
        console.error(`FAIL query=${q} type=${type}: expected ${expectId}, got ${hits.slice(0,5).map(r=>r.id)}`);
        process.exit(1);
    }
}
console.log('SEARCH_OK');
"""
        res = subprocess.run(
            ['node', '--input-type=module', '-e', node_script, str(OUT / 'wiki/data/search.json')],
            cwd=ROOT, capture_output=True, text=True, encoding='utf-8',
        )
        self.assertEqual(res.returncode, 0, res.stderr + res.stdout)
        self.assertIn('SEARCH_OK', res.stdout)

    def test_mobile_390px_css_rules_present(self):
        css = (OUT / 'wiki/assets/wiki.css').read_text(encoding='utf-8')
        self.assertIn('@media (max-width: 960px)', css)
        self.assertIn('@media (max-width: 640px)', css)
        self.assertIn('height: 100dvh;', css)
        self.assertIn('.sidebar-drawer-head { display: flex; }', css)
        self.assertIn('body.sidebar-open { overflow: hidden; }', css)
        self.assertIn('.top-secondary { display: none; }', css)
        self.assertIn('overflow-x: auto;', css)
        self.assertIn('position: sticky;', css)

    def _minimal_copy(self, base):
        """Copy a small valid slice of the built Wiki for fast negative-control mutation tests."""
        dest = base / 'previews'
        (dest / 'wiki/assets').mkdir(parents=True)
        (dest / 'wiki/data/species').mkdir(parents=True)
        (dest / 'wiki/cat').mkdir(parents=True)
        (dest / 'inbox').mkdir(parents=True)
        shutil.copy2(OUT / 'player.html', dest / 'player.html')
        shutil.copy2(OUT / 'inbox/index.html', dest / 'inbox/index.html')
        shutil.copy2(OUT / 'wiki/assets/wiki.css', dest / 'wiki/assets/wiki.css')
        shutil.copy2(OUT / 'wiki/assets/wiki.js', dest / 'wiki/assets/wiki.js')
        valid_home = (
            '<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><title>Test</title>'
            '<link rel="stylesheet" href="./wiki/assets/wiki.css">'
            '<script type="module" src="./wiki/assets/wiki.js"></script></head>'
            '<body><header><button id="sidebar-toggle">☰</button><input type="search" id="wiki-search-input"></header>'
            '<div id="sidebar-backdrop" hidden=""></div>'
            '<aside id="wiki-sidebar"><button id="sidebar-close">✕</button></aside>'
            '<nav class="breadcrumbs"><span aria-current="page">首页</span><a href="./inbox/index.html">待你查看</a></nav>'
            '<main><div id="status">ok</div><div id="filters"></div><div id="catalog"></div></main></body></html>\n'
        )
        (dest / 'index.html').write_text(valid_home, encoding='utf-8')
        (dest / 'wiki/data/search.json').write_text(json.dumps([
            dict(t='species', tl='种族', id='reimu', n='灵梦', s='普通种', u='index.html', i='')
        ], ensure_ascii=False), encoding='utf-8')
        (dest / 'wiki/data/archive.json').write_text(json.dumps([
            dict(id='a', n='测试', u='index.html', i='', c='archive', cl='归档', cmd='static', cmdl='专题页', d='2026-12-07', vc=0, ic=0)
        ], ensure_ascii=False), encoding='utf-8')
        (dest / 'wiki/data/species/reimu.json').write_text(json.dumps(
            dict(motions=[dict(id='idle', n='静止', u='index.html')], faces=[], scenes=[]), ensure_ascii=False), encoding='utf-8')
        errors, _ = W.check_wiki(dest)
        self.assertEqual(errors, [], f'Baseline minimal copy must pass: {errors}')
        return dest

    def test_negative_controls_catch_broken_links_anchors_hosts_html_and_js(self):
        cases = [
            ('broken-relative-link', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="./wiki/missing.html">x</a></div>', 'broken relative link'),
            ('broken-anchor', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="./index.html#no-such-anchor">x</a></div>', 'broken anchor'),
            ('duplicate-crumb-current', 'index.html', '<span aria-current="page">首页</span>', '<span aria-current="page">A</span><span aria-current="page">B</span>', 'multiple aria-current="page"'),
            ('missing-drawer-close', 'index.html', '<button id="sidebar-close">✕</button>', '', 'missing mobile drawer controls'),
            ('forbidden-127', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="http://127.0.0.1:8766/">x</a></div>', 'forbidden'),
            ('forbidden-drive-path', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="/F:/yukkuri/a.png">x</a></div>', 'forbidden'),
            ('root-absolute-link', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><a href="/preview/hub/style.css">x</a></div>', 'root-absolute link'),
            ('unclosed-tag', 'index.html', '<div id="catalog"></div>', '<div id="catalog"><span>oops</div>', 'mismatched'),
            ('duplicate-id', 'index.html', '<div id="catalog"></div>', '<div id="catalog"></div><div id="catalog"></div>', 'duplicate id'),
            ('broken-js', 'wiki/assets/wiki.js', 'const isBrowser', 'const isBrowser = {{{', 'JS syntax error'),
            ('broken-search-json', 'wiki/data/search.json', 'index.html', 'wiki/no-such-page.html', 'broken target'),
            ('broken-archive-json', 'wiki/data/archive.json', 'index.html', 'wiki/no-such-archive.html', 'broken target'),
            ('broken-species-json', 'wiki/data/species/reimu.json', 'index.html', 'wiki/no-such-motion.html', 'broken target'),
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
