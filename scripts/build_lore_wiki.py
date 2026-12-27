"""Build the local text wiki (setting cards, lore, novels, community pages, picture references) as static HTML.

    <py> scripts/build_lore_wiki.py [--out DIR]     # default: main checkout `.local/previews/lore/`
    <py> scripts/build_lore_wiki.py --topic human   # one subject as plain text: card, works, original lines, panels
    <py> scripts/build_lore_wiki.py --find 词 词     # the pages, facts and panels that hold every word

Reads `wiki/**/*.md`, `docs/features/`, `wiki/facts.json`, `wiki/novel-reading/cards.json` and
`wiki/art-references/uses.json`. Originals kept for offline reading (`.local/novels/html/`, `.local/fandom/pages/`) are
shown when this machine has them. Works from the review server and from disk; nothing is fetched or published.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
from collections import defaultdict
import html
from html.parser import HTMLParser
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[1]
MAIN = Path(subprocess.run(['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=ROOT, check=True,
                           capture_output=True, text=True).stdout.strip()).parent
E = html.escape
H = 'wiki/hakkei-reference/'
CARDS = 'human peer family birth food nest colony toilet body predator ornament species season mind speech pet town motion'.split()
SPECIES = [H + 'lore/species/' + p for p in (
    'reimu/README', 'marisa/README', 'alice/README', 'patchouli/README', 'chen/README', 'myon/README', 'remilia/README',
    'flandre/README', 'reimu/wasa-reimu', 'marisa/aquatic-marisa', 'marisa/tsumuri', 'marisa/kotatsu-marisa',
    'marisa/dos-marisa', 'forms')] + ['wiki/reimu-deibu-development']
PAGES = [
    ('百科：生活', 'yukkuri theories take-it-easy young strays clan home-declaration foraging food-and-diet hibernation mister-treasure humans'),
    ('百科：举动', 'puff-puff rub-rub lick-lick stretch-stretch high-high eat-up locomotion suii u-packs speech vocabulary shithead'),
    ('百科：身体', 'accessory piko-piko injuries paste-core anti-yukkuritis insanity poo-poo pee-pee reproduction stalk water-yukkuri'),
    ('百科：宠物', 'pets badges yukkurarium clothes care-manual pet-shop factory house-yukkuri'),
    ('百科：种族', 'types reimu marisa alice patchouli chen myon remilia flandre'),
]
NAV = [
    ('设定卡', ['wiki/setting/' + c for c in CARDS]),
    *((name, ['wiki/pages/' + p for p in pages.split()]) for name, pages in PAGES),
    ('种族', SPECIES),
    ('图鉴', ['@behaviours', '@models', '@faces']),
    ('身体与成长', [H + p for p in ('lore/entities-sources', 'world/health-care', 'lore/ecology', 'lore/juvenile-rearing',
                               'world/individuals')] + ['wiki/leaf-swaddle']),
    ('行为与社会', [H + p for p in ('lore/behavior-actions', 'lore/learning-social', 'world/personality-social', 'world/events',
                               'events/special-events', 'events/traditional-motifs')]
     + ['wiki/yukkuri-communities', 'wiki/ecology-daily-life']),
    ('野外与住所', ['wiki/wild-life', H + 'world/resources-ecology', H + 'lore/habitat-seasonal-life', H + 'lore/house-nest-sources']),
    ('人类世界', [H + 'world/human-world', 'wiki/pet-life', 'wiki/badges', 'wiki/city-life', 'wiki/shops-factory-npcs',
              'wiki/factory-production-review']),
    ('说话', [H + 'dialogue/' + p for p in ('README', 'common-phrases', 'species-variants', 'growth-stages', 'scene-lines')] + ['@lines']),
    ('世界观', [H + 'world/rules', H + 'lore/conflicts', 'wiki/glossary', H + 'world/extended-worldbuilding-notes', 'wiki/fandom-history']),
    ('资料', ['@facts', '@novels', '@community', '@works', H + 'sources-lore', H + 'sources-events']),
    ('游戏规则', ['docs/features/' + p for p in ('species-and-body', 'care-and-life', 'behavior-and-mind', 'family-and-breeding',
                                          'wild-ecology', 'identity', 'pets-and-shop', 'human-world', 'aquatic-marisa')]
     + ['docs/DIALOGUE_STYLE', 'docs/PERFORMANCE_RULES']),
]
SPECIAL = {'@behaviours': ('behaviours', '行为'), '@models': ('models', '造型'), '@faces': ('faces', '表情'),
           '@facts': ('facts', '设定条目'), '@lines': ('lines', '作品对白'), '@novels': ('novels', '小说与设定文'), '@community': ('community', '外站条目'),
           '@works': ('works', '漫画')}
EMOTIONS = '喜悦 安心 得意 期待 惊讶 困惑 困倦 嫌弃 委屈 愤怒 害怕 大哭 痛苦'.split()


def read(path):
    return Path(path).read_text(encoding='utf-8')


def load(path, default):
    return json.loads(read(path)) if Path(path).is_file() else default


def slug_of(rel):
    if rel.startswith('wiki/pages/'):       # a page of the community wiki in Chinese keeps the number of its source
        return re.search(r'（(F\d+)，修订', read(ROOT / f'{rel.removesuffix(".md")}.md'))[1]
    """`wiki/hakkei-reference/lore/ecology` -> `lore-ecology`, the flat page name."""
    name = rel.removeprefix('wiki/').removeprefix('hakkei-reference/').removeprefix('novel-reading/cards/')
    name = re.sub(r'^art-references/(ehentai/)?works/', '', name)
    return re.sub(r'[/_]', '-', name.removesuffix('/README') or 'index').lower() if not re.fullmatch(r'(N|EH|M)\d+', name) else name


def anchor(text, used):
    base = re.sub(r'[^\w\- ]', '', re.sub(r'<[^>]+>', '', text).lower()).strip().replace(' ', '-')
    used[base] += 1
    return base if used[base] == 1 else f'{base}-{used[base] - 1}'


class Markdown:
    """The subset of Markdown the wiki uses: headings, lists, tables, fences, quotes, raw blocks, links and images."""

    def __init__(self, link, image):
        self.link, self.image = link, image

    def inline(self, text):
        keep = []
        text = re.sub(r'\[(?:[AWIPH](?:／[AWIPH])*)，(?=[^\]]+\]\()', '[', text)       # origin letters; the margin rule shows them
        text = re.sub(r'(?<![\w*])(?:W|A|I|H)：(?=\[)', '', text)

        def hold(value):
            keep.append(value)
            return f'\x00{len(keep) - 1}\x00'
        text = re.sub(r'`([^`]+)`', lambda m: hold(f'<code>{E(m[1])}</code>'), text)
        text = re.sub(r'<(/?(?:a|br|sub|sup|b|i|summary|kbd)\b[^>]*)>', lambda m: hold(f'<{m[1]}>'), text)
        text = re.sub(r'<(https?://[^>\s]+)>', lambda m: hold(self.link(m[1], E(m[1]))), text)
        target = r'\(((?:[^()\s]|\([^()\s]*\))+)(?:\s+"[^"]*")?\)'
        text = re.sub(r'!\[([^\]]*)\]' + target, lambda m: hold(self.image(m[2], m[1])), text)
        text = re.sub(r'\[((?:[^\[\]]|\[[^\]]*\])*)\]' + target, lambda m: hold(self.link(m[2], self.style(m[1]))), text)
        text = self.style(text)
        while '\x00' in text:
            text = re.sub('\x00(\\d+)\x00', lambda m: keep[int(m[1])], text)
        return text

    @staticmethod
    def style(text):
        text = re.sub(r'\*\*(.+?)\*\*', r'<strong>\1</strong>', E(text, quote=False))
        return re.sub(r'(?<![\w*])\*([^*\s][^*]*)\*(?![\w*])', r'<em>\1</em>', text)

    def render(self, source):
        """HTML plus the outline [(level, id, text)]."""
        lines, out, toc, used, i = source.replace('\r\n', '\n').split('\n'), [], [], defaultdict(int), 0
        while i < len(lines):
            line = lines[i]
            if not line.strip():
                i += 1
            elif line.startswith('```'):
                j = next((k for k in range(i + 1, len(lines)) if lines[k].startswith('```')), len(lines))
                out.append(f'<pre>{E(chr(10).join(lines[i + 1:j]))}</pre>')
                i = j + 1
            elif m := re.match(r'(#{1,6})\s+(.*?)\s*#*$', line):
                text = self.inline(m[2])
                ident = anchor(text, used)
                toc.append((len(m[1]), ident, re.sub(r'<[^>]+>', '', text)))
                out.append(f'<h{len(m[1])} id="{E(ident)}">{text}</h{len(m[1])}>')
                i += 1
            elif line.lstrip().startswith('|') and i + 1 < len(lines) and re.match(r'\s*\|?[\s:|-]+\|[\s:|-]*$', lines[i + 1]):
                j = i + 2
                while j < len(lines) and lines[j].lstrip().startswith('|'):
                    j += 1
                cells = [[self.inline(c.strip()) for c in re.split(r'(?<!\\)\|', row.strip().strip('|'))]
                         for row in [lines[i], *lines[i + 2:j]]]
                head = ''.join(f'<th>{c}</th>' for c in cells[0])
                body = ''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in row) + '</tr>' for row in cells[1:])
                out.append(f'<div class="table"><table><thead><tr>{head}</tr></thead><tbody>{body}</tbody></table></div>')
                i = j
            elif re.match(r'\s*([-*+]|\d+\.)\s', line):
                j = i
                while j < len(lines) and (re.match(r'\s*([-*+]|\d+\.)\s', lines[j]) or lines[j].startswith('  ') and lines[j].strip()):
                    j += 1
                out.append(self.items(lines[i:j]))
                i = j
            elif line.startswith('>'):
                j = i
                while j < len(lines) and lines[j].startswith('>'):
                    j += 1
                out.append('<blockquote>' + self.render('\n'.join(x.lstrip('> ') for x in lines[i:j]))[0] + '</blockquote>')
                i = j
            elif re.match(r'\s*</?(details|summary|div|p|table|br|hr)\b|\s*<a id=|---+\s*$', line):
                out.append('<hr>' if line.startswith('---') else self.inline(line) if '<summary' in line or '<a id' in line else line)
                i += 1
            else:
                j = i
                while j < len(lines) and lines[j].strip() and not re.match(r'#{1,6}\s|```|>|\s*\||\s*([-*+]|\d+\.)\s|\s*</?(details|summary|div)\b', lines[j]):
                    j += 1
                j = max(j, i + 1)
                out.append(self.paragraph(' '.join(x.strip() for x in lines[i:j])))
                i = j
        return '\n'.join(out), toc

    def paragraph(self, text):
        """The origin letter of a paragraph becomes its margin rule: community pages, or what the project took over."""
        kind = ''
        if m := re.match(r'\*\*(W|A|I|H)：\s*', text):
            text, kind = '**' + text[m.end():], ' class="outside"'
            text = re.sub(r'^\*\*\s*\*\*', '', text)
        elif re.match(r'\*\*(P：|项目采用)', text):
            text, kind = re.sub(r'^\*\*(P：|项目采用[：:]?)\s*\**\s*', '', text), ' class="ours"'
            text = text if text.count('**') % 2 == 0 else '**' + text
        return f'<p{kind}>{self.inline(text)}</p>'

    def items(self, lines):
        rows = []
        for line in lines:
            if m := re.match(r'(\s*)([-*+]|\d+\.)\s+(.*)', line):
                rows.append([len(m[1]), m[2][0].isdigit(), m[3]])
            else:
                rows[-1][2] += ' ' + line.strip()
        out, stack = [], []
        for depth, ordered, text in rows:
            while stack and depth < stack[-1][0]:
                out.append(f'</li></{stack.pop()[1]}>')
            if stack and depth == stack[-1][0]:
                out.append('</li>')
            elif not stack or depth > stack[-1][0]:
                tag = 'ol' if ordered else 'ul'
                stack.append((depth, tag))
                out.append(f'<{tag}>')
            out.append('<li>' + self.inline(text))
        while stack:
            out.append(f'</li></{stack.pop()[1]}>')
        return ''.join(out)


class TextOf(HTMLParser):
    """Readable paragraphs inside the first element whose id or class matches; the whole body when none does."""
    BREAK = {'p', 'div', 'br', 'li', 'h1', 'h2', 'h3', 'h4', 'tr', 'hr', 'blockquote'}
    VOID = {'br', 'hr', 'img', 'input', 'meta', 'link', 'wbr', 'area', 'col', 'source', 'embed'}

    def __init__(self, keys):
        super().__init__()
        self.keys, self.depth, self.skip, self.out, self.done = keys, 0, 0, [], False

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag in ('script', 'style', 'noscript', 'form', 'select'):
            self.skip += 1
        if self.depth and tag not in self.VOID:
            self.depth += 1
        elif not self.done and not self.depth and {a.get('id'), *(a.get('class') or '').split()} & self.keys:
            self.depth = 1
        if self.depth and tag in self.BREAK:
            self.out.append('\n')

    def handle_endtag(self, tag):
        if tag in ('script', 'style', 'noscript', 'form', 'select'):
            self.skip = max(0, self.skip - 1)
        if self.depth and tag not in self.VOID:
            self.depth -= 1
            self.done = self.depth == 0
        if self.depth and tag in self.BREAK:
            self.out.append('\n')

    def handle_data(self, data):
        if self.depth and not self.skip:
            self.out.append(data)

    def lines(self):
        return [x for x in (re.sub(r'[ \t\u3000]+', ' ', x).strip() for x in ''.join(self.out).split('\n')) if x]


def original_text(path):
    data = path.read_bytes()
    charset = (re.search(rb'charset=["\']?([\w-]+)', data[:3000]) or [None, b'utf-8'])[1].decode()
    text = data.decode(charset, errors='replace')
    for keys in ({'wikibody'}, {'text', 'article-body', 'entry-content', 'blogbody', 'article-body-inner', 'note-common-styles__textnote-body'},
                 {'main', 'content', 'container'}):
        parser = TextOf(keys)
        parser.feed(text)
        if sum(map(len, parser.lines())) > 300:
            return parser.lines()
    return []


def wikitext(source, known):
    """Community page source as simple HTML; templates, files and references are dropped."""
    s = re.sub(r'<!--.*?-->|<ref[^>/]*/>|<ref.*?</ref>|<gallery.*?</gallery>|\{\|.*?\|\}', '', source, flags=re.S)
    while (t := re.sub(r'\{\{[^{}]*\}\}', '', s)) != s:
        s = t
    s = re.sub(r'\[\[(?:File|Image|Category):(?:[^\[\]]|\[\[[^\]]*\]\])*\]\]|__\w+__', '', s, flags=re.I)
    s = E(re.sub(r'<(?!/?(?:br)\b)[^>]*>', '', s), quote=False).replace('&lt;br&gt;', '<br>').replace('&lt;br /&gt;', '<br>')

    def page(m):
        target, _, label = m[1].partition('|')
        href = known.get(target.split('#')[0].strip().replace('_', ' ').lower())
        return f'<a href="{href}">{label or target}</a>' if href else label or target
    s = re.sub(r'\[\[([^\]]+)\]\]', page, s)
    s = re.sub(r'\[(https?://\S+)\s+([^\]]+)\]', r'<a href="\1">\2</a>', s)
    s = re.sub(r"'''''(.+?)'''''", r'<strong><em>\1</em></strong>', s)
    s = re.sub(r"'''(.+?)'''", r'<strong>\1</strong>', s)
    s = re.sub(r"''(.+?)''", r'<em>\1</em>', s)
    out, bullets = [], []
    for line in [*s.split('\n'), '']:
        if m := re.match(r'[*#:;]+\s*(.*)', line):
            bullets.append(f'<li>{m[1]}</li>')
            continue
        if bullets:
            out.append('<ul>' + ''.join(bullets) + '</ul>')
            bullets = []
        if m := re.match(r'(=+)\s*(.*?)\s*=+\s*$', line):
            out.append(f'<h3>{m[2]}</h3>')
        elif line.strip():
            out.append(f'<p>{line.strip()}</p>')
    return '\n'.join(out)


def strip(markup):
    return html.unescape(re.sub(r'\s+', ' ', re.sub(r'<[^>]+>', ' ', markup))).strip()


class Site:
    def __init__(self, out):
        self.out = out
        self.up = os.path.relpath(MAIN, out).replace('\\', '/')
        self.uses = load(ROOT / 'wiki/art-references/uses.json', {'behaviours': [], 'panels': []})
        self.facts = load(ROOT / 'wiki/facts.json', [])
        self.evidence = load(ROOT / 'wiki/novel-reading/evidence.json', {'passages': [], 'speech': []})
        self.novels = {c['id']: c for c in load(ROOT / 'wiki/novel-reading/cards.json', {'cards': []})['cards']}
        self.pages, self.search, self.raw = {}, [], []
        self.back = defaultdict(dict)
        self.community = self.community_rows()
        self.sources = {}
        for path in sorted([*(ROOT / 'wiki').rglob('*.md'), *(ROOT / 'docs/features').glob('*.md'), ROOT / 'docs/DIALOGUE_STYLE.md',
                            ROOT / 'docs/PERFORMANCE_RULES.md']):
            rel = path.relative_to(ROOT).as_posix()
            if rel != 'wiki/README.md':
                self.sources[rel] = slug_of(rel.removesuffix('.md'))
        self.sources |= {'wiki/README.md': 'index', 'wiki/setting/README.md': 'index', 'docs/FEATURES.md': 'index',
                         'wiki/novel-reading/README.md': 'novels', 'wiki/novel-reading/evidence.md': 'novels',
                         H + 'dialogue/evidence.md': 'lines', H + 'sources-fandom.md': 'community',
                         'wiki/art-references/README.md': 'works', 'wiki/art-references/ehentai/README.md': 'works'}
        self.panels = self.panel_rows()

    def community_rows(self):
        rows = {}
        for line in read(ROOT / (H + 'sources-fandom.md')).split('\n'):
            if m := re.match(r'\| (F\d+) \| \[((?:[^\[\]]|\[[^\]]*\])*)\]\((\S+)\) \|', line):
                rows[m[1]] = dict(id=m[1], title=m[2].strip('"'), url=m[3])
        cache = {}
        for path in (MAIN / '.local/fandom/pages').glob('*.json'):
            page = json.loads(read(path))
            cache[page['title'].replace('_', ' ').lower()] = page
        for row in rows.values():
            name = unquote(row['url'].split('/wiki/')[-1]).replace('_', ' ')
            row['page'] = cache.get(name.lower()) or cache.get(row['title'].lower())
        for m in re.finditer(r'\| \[(F\d+)\][^|]*\|[^|]*\|[^|]*\|[^|]*\| ([^|]+) \|', read(ROOT / (H + 'events/fandom-stories.md'))):
            if m[1] in rows:
                rows[m[1]]['zh'] = m[2]
        return rows

    def panel_rows(self):
        rows = []
        for n, p in enumerate(self.uses['panels']):
            source = ROOT / p['image']
            work = re.match(r'(EH\d+|M\d+)', source.parent.name)
            rows.append(p | dict(n=n, work=work[1] if work else '', thumb=f"media/{source.parent.name}-{source.stem}-{'-'.join(str(round(v * 100)) for v in p['box'])}.webp"))
        return rows

    def crop(self, p):
        from PIL import Image
        target = self.out / p['thumb']
        if target.is_file():
            return
        with Image.open(ROOT / p['image']) as im:
            im = im.convert('RGBA')
            back = Image.new('RGBA', im.size, 'white')
            back.alpha_composite(im)
            l, t, r, b = (v * s for v, s in zip(p['box'], im.size * 2))
            cut = back.convert('RGB').crop((int(l), int(t), int(r), int(b)))
            cut.thumbnail((720, 720))
            cut.save(target, quality=86)

    # ---- links -------------------------------------------------------------------------------------------------------

    def linker(self, rel, slug):
        base = PurePosixPath(rel).parent

        def resolve(target):
            path, _, frag = target.partition('#')
            full = os.path.normpath(base / unquote(path)).replace('\\', '/') if path else rel
            return full, frag

        def link(target, label):
            if re.match(r'https?:', target):
                if '/wiki/' in target and 'yukkuri.fandom.com' in target:
                    ident = next((k for k, v in self.community.items() if v['url'] == target), None)
                    if ident:
                        self.back[ident][slug] = 1
                        return f'<a href="{ident}.html">{label}</a>'
                return f'<a class="ext" href="{E(target)}">{label}</a>'
            full, frag = resolve(target)
            if full + '.md' in self.sources or full in self.sources or full + '/README.md' in self.sources:
                name = self.sources.get(full) or self.sources.get(full + '/README.md') or self.sources[full + '.md']
                if name != slug:
                    self.back[name][slug] = 1
                return f'<a href="{name}.html{"#" + E(frag) if frag else ""}">{label}</a>' if name != slug or frag else label
            if re.search(r'\.(png|jpe?g|webp)$', full, re.I):
                return f'<a href="{self.up}/{E(full)}" data-full="{self.up}/{E(full)}">{label}</a>'
            return f'<a href="{self.up}/{E(full)}">{label}</a>' if full.startswith('wiki/') and (ROOT / full).exists() else label

        def image(target, alt):
            full, _ = resolve(target)
            src = f'{self.up}/{E(full)}'
            return f'<a data-full="{src}" href="{src}"><img loading="lazy" src="{src}" alt="{E(alt, quote=True)}"></a>'
        return link, image

    # ---- pages -------------------------------------------------------------------------------------------------------

    def add(self, slug, title, body, toc=(), kind='wiki', group='', wide=False):
        self.pages[slug] = dict(title=title, body=body, toc=[t for t in toc if t[0] in (2, 3)], kind=kind, group=group, wide=wide)

    def index_text(self, slug, title, body, kind):
        parts = re.split(r'<h[23] id="([^"]+)">(.*?)</h[23]>', body)
        rows = [('', '', parts[0])] + list(zip(parts[1::3], (strip(x) for x in parts[2::3]), parts[3::3]))
        for ident, head, text in rows:
            if text := strip(text):
                self.search.append([title, head, slug + '.html' + ('#' + ident if ident else ''), kind, text])

    def gallery(self, panels):
        if not panels:
            return ''
        return '<div class="shots">' + ''.join(
            f'<a href="{self.up}/{E(p["image"])}" data-full="{self.up}/{E(p["image"])}" data-box="{",".join(map(str, p["box"]))}" '
            f'data-text="{E(p.get("what", ""), quote=True)}" data-work="{p["work"]}"><img loading="lazy" src="{p["thumb"]}" alt="{E(p.get("what", ""), quote=True)}"></a>'
            for p in panels) + '</div>'

    def fact_list(self, facts):
        out = []
        for f in facts:
            name = self.sources.get(f['page'])
            who = '' if f['who'] in ('全部', '油库里', '') else f'<b>{E(f["who"])}</b>'
            out.append(f'<li>{who}<a href="{name}.html" title="{E(f["quote"], quote=True)}">{E(f["fact"])}</a></li>')
        return '<ul class="facts">' + ''.join(out) + '</ul>'

    def quotes(self, rows):
        return '<dl class="quotes">' + ''.join(f'<dt lang="{r["language"]}">{E(r["text"])}</dt><dd>{E(r.get("zh_gloss") or "")}</dd>' for r in rows) + '</dl>' if rows else ''

    def articles(self):
        for rel, slug in self.sources.items():
            if slug in ('index', 'novels', 'community', 'works', 'lines'):
                continue
            link, image = self.linker(rel, slug)
            text = read(ROOT / rel)
            title = (re.search(r'^#\s+(.+)$', text, re.M) or [None, slug])[1].strip()
            text = re.sub(r'^#\s+.+\n', '', text, count=1, flags=re.M)
            text = re.sub(r'\A\s*(?:\*\*)?\[[^\n]*\]\([^\n]*\)[^\n。]*\n', '', text)   # the breadcrumb line of the source file
            novel = re.fullmatch(r'N\d+', slug)
            if novel:
                text = re.sub(r'^(原文：|回查短语|本页未确认署名|证据 ).*$', '', text, flags=re.M)
            body, toc = Markdown(link, image).render(text)
            kind = 'card' if rel.startswith('wiki/setting/') else 'page' if rel.startswith('wiki/pages/') else 'novel' if novel else 'game' if rel.startswith('docs/') else 'wiki'
            if kind == 'card':
                name = PurePosixPath(rel).stem
                shots = [p for p in self.panels if p['kind'] == 'behaviour' and p.get('card') == name][:12]
                facts = [f for f in self.facts if f['topic'] == name]
                if shots:
                    body = self.gallery(shots) + body
                if facts:
                    body += f'<h2 id="more">更多</h2>{self.fact_list(facts)}'
                    toc.append((2, 'more', '更多'))
            elif novel:
                card = self.novels.get(slug, {})
                title = re.sub(r'^N\d+\s*·\s*', '', title)
                body = f'<p><a class="ext" href="{E(card.get("url", ""))}">{E(card.get("title", title))}</a></p>' + body
                quotes = [p for p in self.evidence['passages'] if p['source'] == slug] + [p for p in self.evidence['speech'] if p['source'] == slug]
                body += self.quotes(quotes)
                path = MAIN / f'.local/novels/html/{slug}.html'
                lines = original_text(path) if path.is_file() else []
                if lines:
                    body += '<h2 id="original">原文</h2><div class="original" lang="ja">' + ''.join(f'<p>{E(x)}</p>' for x in lines) + '</div>'
                    toc.append((2, 'original', '原文'))
                    self.raw.append([title, '', f'{slug}.html#original', 'novel', ' '.join(lines)])
            elif kind == 'page':
                row = self.community[slug]
                if row['page']:
                    body += f'<h2 id="original">原文</h2><div class="original" lang="en">{wikitext(row["page"]["wikitext"], self.known())}</div>'
                    toc.append((2, 'original', '原文'))
            elif re.fullmatch(r'EH\d+|M\d+', slug):
                body = self.gallery([p for p in self.panels if p['work'] == slug]) + body
                kind = 'work'
            elif rel.startswith(H + 'lore/species/'):
                name = title.split('（')[0]
                body = re.sub(r'\A\s*<div class="table">.*?</div>', '', body, flags=re.S)            # catalogue fields, not reading
                body = self.gallery([p for p in self.panels if p['kind'] == 'model' and name in p['who'].split('、')][:10]) + body
            self.add(slug, title, body, toc, kind)
            self.index_text(slug, title, re.sub(r'<div class="original".*', '', body, flags=re.S), kind)

    def known(self):
        return {(v['page'] or {'title': v['title']})['title'].lower(): k + '.html' for k, v in self.community.items()}

    def community_pages(self):
        known = self.known()
        for ident, row in self.community.items():
            if ident in self.pages:
                self.raw.append([self.pages[ident]['title'], '', f'{ident}.html#original', 'community', strip(wikitext(row['page']['wikitext'], known))] if row['page'] else [])
                self.raw = [r for r in self.raw if r]
                continue
            cited = []
            for slug in self.back[ident]:
                body = self.pages[slug]['body']
                for part in re.findall(r'<(?:p|li|tr)\b[^>]*>(?:(?!<(?:p|li|tr)\b).)*?href="' + ident + r'\.html".*?</(?:p|li|tr)>', body, re.S):
                    inner = re.sub(r'^<\w+[^>]*>|</\w+>$', '', part)
                    cited.append(f'<div class="cited"><a href="{slug}.html">{E(self.pages[slug]["title"])}</a><div>{re.sub("</?t[dh]>", " ", inner)}</div></div>')
            body = f'<p><a class="ext" href="{E(row["url"])}">{E(row["title"])}</a></p>' + (f'<p>{E(row["zh"])}</p>' if row.get('zh') else '') + ''.join(cited)
            toc = []
            if row['page']:
                text = wikitext(row['page']['wikitext'], known)
                body += f'<h2 id="original">原文</h2><div class="original" lang="en">{text}</div>'
                self.raw.append([row['title'], '', f'{ident}.html#original', 'community', strip(text)])
            self.add(ident, row['title'], body, toc, 'community')
            self.index_text(ident, row['title'], re.sub(r'<div class="original".*', '', body, flags=re.S), 'community')

    def catalogues(self):
        """Index pages. An entry without a picture or an original stays an empty tile or a dim name: that is the gap."""
        by = defaultdict(list)
        for p in self.panels:
            if p['kind'] == 'behaviour':
                by[p['id']].append(p)
        body, toc = '', []
        for card in CARDS:
            rows = [b for b in self.uses['behaviours'] if b['card'] == card]
            if not rows:
                continue
            title = self.pages[f'setting-{card}']['title']
            tiles = ''
            for b in sorted(rows, key=lambda b: -len(by[b['id']])):
                shots = by[b['id']]
                tiles += (f'<a class="tile" href="do-{b["id"]}.html"><img loading="lazy" src="{shots[0]["thumb"]}" alt=""><span>{E(b["name"])}</span></a>'
                          if shots else f'<span class="tile empty"><i></i><span>{E(b["name"])}</span></span>')
                if shots:
                    self.add(f'do-{b["id"]}', b['name'], self.gallery(shots) + f'<p><a href="setting-{card}.html">{E(title)}</a></p>', kind='picture', wide=True)
                    self.search.append([b['name'], '', f'do-{b["id"]}.html', 'picture', ' '.join(p['what'] for p in shots)])
            body += f'<h2 id="{card}">{E(title)}</h2><div class="tiles">{tiles}</div>'
            toc.append((2, card, title))
        self.add('behaviours', '行为', body, toc, 'picture')
        for slug, title, kind, key, order in (('models', '造型', 'model', 'who', None), ('faces', '表情', 'face', 'emotion', EMOTIONS)):
            groups = defaultdict(list)
            for p in self.panels:
                if p['kind'] == kind:
                    groups[p[key].split('、')[0]].append(p)
            names = order or sorted(groups, key=lambda k: -len(groups[k]))
            body = ''.join(f'<h2 id="{E(k)}">{E(k)}</h2>' + self.gallery(sorted(groups[k], key=lambda p: -p.get('quality', 0))) for k in names if groups[k])
            self.add(slug, title, body, [(2, k, k) for k in names if groups[k]], 'picture')
        body = ''.join(f'<h2 id="{c}">{E(self.pages["setting-" + c]["title"])}</h2>' + self.fact_list([f for f in self.facts if f['topic'] == c]) for c in CARDS)
        self.add('facts', '设定条目', body, [(2, c, self.pages[f'setting-{c}']['title']) for c in CARDS], 'fact')
        for f in self.facts:
            self.search.append([f['fact'], '', self.sources[f['page']] + '.html', 'fact', f['who'] + ' ' + f['quote']])
        kinds, seen = [slug_of(s) for s in SPECIES[:8]], set()
        body, toc = '', []
        for name in [self.pages[k]['title'].split('（')[0] for k in kinds] + ['']:
            rows = [s for s in self.evidence['speech'] if s['id'] not in seen and (not name or name in ((s['speaker'] or {}).get('species') or ''))]
            seen |= {s['id'] for s in rows}
            if rows:
                toc.append((2, name or 'rest', name or '其他'))
                body += f'<h2 id="{name or "rest"}">{name or "其他"}</h2>{self.quotes(rows)}'
        self.add('lines', '作品对白', body, toc)
        for s in self.evidence['speech']:
            self.search.append([s['text'], '', (s['source'] if s['source'] in self.pages else 'lines') + '.html', 'fact', (s.get('zh_gloss') or '') + ' ' + s['situation']])
        have = {r[2].split('.')[0] for r in self.raw}
        rows = ''.join(f'<li{"" if k in have else " class=dim"}><a href="{k}.html"><b>{E(self.pages[k]["title"])}</b>{E(c["summary"])}</a></li>'
                       for k, c in self.novels.items() if k in self.pages)
        self.add('novels', '小说与设定文', f'<ul class="works">{rows}</ul>', kind='novel')
        groups = defaultdict(list)
        for k, row in self.community.items():
            groups[(row['page'] or {}).get('category', '其他')].append((k, row))
        names = {'Yukkuri': '种族与类型', 'Behavior': '行为', 'Biology': '身体', 'Pet Yukkuri': '宠物', 'Places': '地点', 'Memes': '迷因', 'Meta': '社区',
                 'Characters': '人物', 'Other Characters': '其他人物', 'Text Stories': '小说', 'Cartoon Stories': '漫画'}
        order = [k for k in ('Behavior', 'Biology', 'Pet Yukkuri', 'Places', 'Yukkuri', 'Text Stories', 'Cartoon Stories', 'Characters', 'Other Characters', 'Memes', 'Meta', '其他') if groups[k]]
        body = ''.join(f'<h2 id="{E(slug_of(k))}">{names.get(k, k)}</h2><ul class="names">' + ''.join(
            f'<li{"" if r["page"] else " class=dim"}><a href="{i}.html">{E(self.pages[i]["title"])}</a></li>' for i, r in groups[k]) + '</ul>' for k in order)
        self.add('community', '外站条目', body, [(2, slug_of(k), names.get(k, k)) for k in order], 'community')
        works = defaultdict(list)
        for p in self.panels:
            works[p['work']].append(p)
        tiles = ''.join(f'<a class="tile" href="{k}.html"><img loading="lazy" src="{max(v, key=lambda p: p.get("quality", 0))["thumb"]}" alt=""><span>{E(re.sub(r"^\w+ · ", "", self.pages[k]["title"]))}</span></a>'
                        for k, v in works.items() if k in self.pages)
        self.add('works', '漫画', f'<div class="tiles">{tiles}</div>', kind='picture')

    def home(self):
        cards = ''.join(f'<a href="setting-{c}.html">{E(self.pages["setting-" + c]["title"])}</a>' for c in CARDS)
        kinds = ''
        for rel in SPECIES[:8]:
            page = self.pages[slug_of(rel)]
            name = page['title'].split('（')[0]
            best = max((p for p in self.panels if p['kind'] == 'model' and p['who'] == name), key=lambda p: p.get('quality', 0), default=None)
            picture = f'<img loading="lazy" src="{best["thumb"]}" alt="">' if best else '<i></i>'
            kinds += f'<a class="tile" href="{slug_of(rel)}.html">{picture}<span>{E(name)}</span></a>'
        rest = ''.join('<section><h2>' + E(group) + '</h2>' + ''.join(f'<a href="{s}.html">{E(self.name(s))}</a>' for s in self.nav(entries)) + '</section>'
                       for group, entries in NAV if group not in ('设定卡', '种族'))
        self.add('index', '油库里', f'<div class="cards">{cards}</div><div class="tiles kinds">{kinds}</div><div class="shelves">{rest}</div>', kind='home')

    def nav(self, entries):
        return [SPECIAL[e][0] if e in SPECIAL else slug_of(e) for e in entries]

    def name(self, slug):
        return dict(SPECIAL.values()).get(slug) or self.pages[slug]['title']

    def write(self):
        shell = read(ROOT / 'preview/lore/page.html')
        groups = [(g, self.nav(e)) for g, e in NAV]
        for slug, page in self.pages.items():
            home = {'novel': 'novels', 'community': 'community', 'work': 'works', 'picture': 'behaviours'}.get(page['kind'], slug)
            here = slug if any(slug in s for _, s in groups) else home
            side = ''.join(f'<details{" open" if here in slugs else ""}><summary>{E(g)}</summary>' + ''.join(
                f'<a{" aria-current=page" if s == here else ""} href="{s}.html">{E(self.name(s))}</a>' for s in slugs) + '</details>' for g, slugs in groups)
            toc = ''.join(f'<a class="l{l}" href="#{E(i)}">{E(t)}</a>' for l, i, t in page['toc']) if len(page['toc']) > 1 else ''
            back = [b for b in self.back[slug] if b in self.pages and b != slug and page['kind'] != 'community']
            links = '<nav class="back">' + ''.join(f'<a href="{b}.html">{E(self.pages[b]["title"])}</a>' for b in back[:40]) + '</nav>' if back else ''
            fill = dict(title=E(page['title']), side=side, toc=toc, body=page['body'], back=links, kind=page['kind'])
            (self.out / f'{slug}.html').write_text(re.sub(r'\{\{(\w+)\}\}', lambda m: fill[m[1]], shell), encoding='utf-8', newline='\n')
        for name, rows in (('search', self.search), ('originals', self.raw)):
            (self.out / f'{name}.js').write_text(f'window.{name}={json.dumps(rows, ensure_ascii=False, separators=(",", ":"))}', encoding='utf-8', newline='\n')
        for name in ('style.css', 'app.js'):
            shutil.copyfile(ROOT / 'preview/lore' / name, self.out / name)

    def topic(self, card):
        print(read(ROOT / f'wiki/setting/{card}.md').strip())
        facts = [f for f in self.facts if f['topic'] == card]
        for origin, head in (('L36', 'L36 讲堂'), ('hakkei', '八景'), ('common', '多部作品'), ('single', '单部作品')):
            rows = [f for f in facts if f['origin'] == origin]
            if rows:
                print(f'\n## {head}\n')
            for f in rows:
                who = '' if f['who'] in ('全部', '油库里', '') else f['who'] + '：'
                print(f"- {who}{f['fact']}（{f['page'].removeprefix('wiki/')}）")
        works = {PurePosixPath(f['page']).stem for f in facts}
        lines = [r for r in self.evidence['passages'] + self.evidence['speech'] if r['source'] in works]
        if lines:
            print('\n## 原句\n')
        for r in lines[:40]:
            print(f"- {r['source']} {r['situation']}：{r['text']}（{r.get('zh_gloss') or ''}）")
        names = {b['id']: b['name'] for b in self.uses['behaviours']}
        shots = [p for p in self.panels if p.get('card') == card]
        if shots:
            print('\n## 画格\n')
        for p in shots:
            print(f"- {names[p['id']]}：{p['what']}（{p['image']} box={p['box']} {p['status']}）")

    def find(self, words):
        self.articles()
        self.community_pages()
        self.catalogues()
        files = {slug: rel for rel, slug in self.sources.items()}
        weight = {'card': 9, 'page': 7, 'wiki': 5, 'fact': 4, 'novel': 3, 'game': 2, 'community': 1}
        rows = []
        for title, head, url, kind, text in self.search:
            if kind != 'picture' and all(w in title + head + text for w in words):
                at = max(0, min(text.find(w) for w in words if w in text) - 20) if any(w in text for w in words) else 0
                name = url.split('.')[0]
                rows.append((weight.get(kind, 1) + 9 * sum(w in title + head for w in words), f'{files.get(name, name)}  {title} {head}\n    {text[at:at + 160]}'))
        names = {b['id']: b['name'] for b in self.uses['behaviours']}
        for p in self.panels:
            line = ' '.join(str(p.get(k, '')) for k in ('who', 'stage', 'emotion', 'view', 'part', 'what')) + ' ' + names.get(p.get('id'), '')
            if all(w in line for w in words):
                rows.append((6 + p.get('quality', 0), f"{p['image']}  box={p['box']}\n    {line}"))
        for _, line in sorted(rows, key=lambda r: -r[0])[:20]:
            print(line)

    def build(self):
        (self.out / 'media').mkdir(parents=True, exist_ok=True)
        with ThreadPoolExecutor(6) as pool:
            list(pool.map(self.crop, self.panels))
        self.articles()
        self.community_pages()
        self.catalogues()
        self.home()
        for old in self.out.glob('*.html'):
            if old.stem not in self.pages:
                old.unlink()
        self.write()
        missing = sorted({(s, t) for s, p in self.pages.items() for t in re.findall(r'href="([\w-]+)\.html', p['body']) if t not in self.pages})
        return dict(pages=len(self.pages), pictures=len(self.panels), facts=len(self.facts), originals=len(self.raw), broken=missing[:20])


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--topic', choices=CARDS, help='print everything on one setting card as plain text')
    ap.add_argument('--find', nargs='+', metavar='WORD', help='print the entries that hold every word, best first, instead of building')
    ap.add_argument('--out', type=Path, default=MAIN / '.local/previews/lore')
    args = ap.parse_args()
    site = Site(args.out.resolve())
    if args.topic:
        site.topic(args.topic)
    elif args.find:
        site.find(args.find)
    else:
        print(json.dumps(site.build(), ensure_ascii=False))
