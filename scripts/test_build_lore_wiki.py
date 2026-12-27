"""The local text wiki builds without dead links and renders the Markdown the wiki uses."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_lore_wiki as wiki


class MarkdownTest(unittest.TestCase):
    def render(self, text):
        return wiki.Markdown(lambda t, label: f'<a href="{t}">{label}</a>', lambda t, alt: f'<img src="{t}">').render(text)

    def test_blocks_and_nested_inline(self):
        page, toc = self.render('## 已定\n\n- 甲 **乙**\n  - [`丙`](a.md)\n- 丁\n\n| 一 | 二 |\n| --- | --- |\n| [x](b_(c).md) | 2 |\n')
        self.assertEqual(toc, [(2, '已定', '已定')])
        self.assertIn('<ul><li>甲 <strong>乙</strong><ul><li><a href="a.md"><code>丙</code></a></li></ul></li><li>丁</li></ul>', page)
        self.assertIn('<td><a href="b_(c).md">x</a></td><td>2</td>', page)

    def test_the_origin_of_a_paragraph_becomes_its_margin(self):
        page, _ = self.render('**W：[F1](f)** 写法\n\n**项目采用：** 规则\n')
        self.assertIn('<p class="outside"><strong><a href="f">F1</a></strong> 写法</p>', page)
        self.assertIn('<p class="ours">规则</p>', page)


class SiteTest(unittest.TestCase):
    def test_every_link_and_registered_picture_exists(self):
        with tempfile.TemporaryDirectory(dir=wiki.MAIN / '.local/tmp', ignore_cleanup_errors=True) as out:
            site = wiki.Site(Path(out))
            site.crop = lambda panel: None
            self.assertEqual(site.build()['broken'], [])
            home = (Path(out) / 'index.html').read_text(encoding='utf-8')
            for card in wiki.CARDS:
                self.assertIn(f'href="setting-{card}.html"', home)

    def test_uses_name_known_behaviours_and_kept_pictures(self):
        uses = json.loads((wiki.ROOT / 'wiki/art-references/uses.json').read_text(encoding='utf-8'))
        known = {b['id'] for b in uses['behaviours']}
        for p in uses['panels']:
            self.assertTrue((wiki.ROOT / p['image']).is_file(), p['image'])
            self.assertTrue(p['kind'] != 'behaviour' or p['id'] in known, p)
            left, top, right, bottom = p['box']
            self.assertTrue(0 <= left < right <= 1 and 0 <= top < bottom <= 1, p)


if __name__ == '__main__':
    unittest.main()
