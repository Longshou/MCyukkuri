"""Emote symbols: twelve 16x16 pixel icons (project design). Six show above a yukkuri's head and tell what happens, the others lie on its
face and tell a mood it keeps; no mood is told in both places (user 2026-12-26).

Each icon is hand-drawn below as 16 rows of 16 characters: `.` is transparent, `k` is an explicit outline pixel and
every other letter is a flat fill from the icon's palette. The 1 px dark outline is added around the fills
(8-neighbour), so the rows only carry the fill shapes. Direction follows the image liaison's concept sheet
(`.local/generated-images/emotes/sheet.png`), redrawn at 16 px rather than downscaled. The user merged overlapping
symbols to keep them easy to read: sparkle and idea are covered by exclaim.

Outputs: `assembled/<id>.png` (one icon; a mark on the face without its place), `assembled/atlas.png` (cells of 16 px, COLUMNS a row, in ICONS order) and
`assembled/emotes.json` (id, meaning, suggested use, atlas cell; of a mark on the face instead `lift` and `pieces`: cell, `eye` and `spot` of each); the atlas and the registry are copied to the runtime
folder `textures/emote/`. Generated files are never edited by hand. `name` is the cue's Chinese name and one-line description for the
asset index and the wiki (presentation/README.md 命名); it is not exported.

    python standards/yukkuri-library/emotes/emotes.py [--check]
"""
from pathlib import Path
import argparse, io, json
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
OUT = HERE/'assembled'
RUNTIME = ROOT/'src/main/resources/assets/mcyukkuri/textures/emote'
SIZE, COLUMNS = 16, 4
OUTLINE = (27, 21, 48)
# A fine drop of a nervous face, as the authors we follow draw it (wiki/art-references EH02/006, EH33/003, M09/002): one thin hooked stroke, open
# above, a glint inside, low on the cheek below the blush; more fear is more of them, never a larger one. One large drop beside the
# head means embarrassed or speechless (user 2026-12-28).
FINE = dict(x=(84, 124, 158), w=(236, 247, 250), y=(178, 214, 228))
HOOK = ('x..', 'x..', 'xw.', 'xyx', '.x.')
SMALL = ('x..', 'xw.', 'xyx', '.x.')


def drops(*placed):
    """The rows of a cell with these drops: (rows, column, row, mirrored)."""
    cell = [['.']*SIZE for _ in range(SIZE)]
    for rows, left, top, mirrored in placed:
        for y, row in enumerate(rows):
            for x, c in enumerate(row[::-1] if mirrored else row):
                if c != '.':
                    cell[top+y][left+x] = c
    return [''.join(row) for row in cell]


LOW_LEFT = dict(eye='left', spot=(-1, 18), rows=drops((HOOK, 0, 0, False)))

ICONS = [
    dict(id='zzz', name=('睡意', '入睡、打盹、冬眠'), meaning='睡觉、困倦', use='入睡、打盹、冬眠',
         palette=dict(W=(255, 255, 255), P=(160, 206, 255)),
         rows=['................',
               '................',
               '........WWWWWW..',
               '...........WW...',
               '..........WW....',
               '.........WW.....',
               '........WW......',
               '........WWWWWW..',
               '................',
               '................',
               '..PPPP..........',
               '....P...........',
               '...P............',
               '..PPPP..........',
               '................',
               '................']),
    dict(id='exclaim', name=('感叹号', '吃惊、发现了什么'), meaning='吃惊、发现', use='看见小偷、天敌或走失的孩子，发现霉斑',
         palette=dict(Y=(255, 214, 58), O=(240, 90, 30)),
         rows=['................',
               '................',
               '......YYYO......',
               '......YYYO......',
               '......YYYO......',
               '......YYYO......',
               '......YYYO......',
               '.......YO.......',
               '.......YO.......',
               '................',
               '................',
               '......YYYO......',
               '......YYYO......',
               '......OOOO......',
               '................',
               '................']),
    dict(id='question', name=('问号', '疑惑、找不到、看不懂'), meaning='疑惑、不明白', use='找不到东西、目标消失、看见陌生物品',
         palette=dict(C=(64, 214, 240), D=(30, 128, 214)),
         rows=['................',
               '................',
               '......CCCC......',
               '.....CCCCCD.....',
               '....CC....CD....',
               '....CC....CD....',
               '..........CD....',
               '.........CD.....',
               '........CD......',
               '.......CD.......',
               '................',
               '................',
               '.......CD.......',
               '.......DD.......',
               '................',
               '................']),
    dict(id='note', name=('音符', '开心、哼歌、玩耍'), meaning='开心、哼歌', use='吃饱、玩耍、散步、唱歌',
         palette=dict(P=(255, 92, 138), O=(255, 140, 42), M=(96, 62, 128)),
         rows=['................',
               '................',
               '.........OOOO...',
               '.....OOOOOOOO...',
               '.....OOOO...M...',
               '.....M......M...',
               '.....M......M...',
               '.....M......M...',
               '.....M....PPM...',
               '.....M...PPPP...',
               '...PPM...PPPP...',
               '..PPPP....PP....',
               '..PPPP..........',
               '...PP...........',
               '................',
               '................']),
    dict(id='heart', name=('爱心', '喜欢、亲近、求偶、亲子相聚'), meaning='喜欢、亲近、恋爱', use='贴贴、求偶、亲子相聚、收到礼物',
         palette=dict(R=(238, 43, 59), W=(255, 255, 255), D=(168, 18, 42)),
         rows=['................',
               '................',
               '................',
               '...RRR....RRR...',
               '..RRWRR..RRRRR..',
               '..RWRRRRRRRRRR..',
               '..RRRRRRRRRRRR..',
               '..RRRRRRRRRRRD..',
               '...RRRRRRRRRD...',
               '....RRRRRRRD....',
               '.....RRRRRD.....',
               '......RRRD......',
               '.......RD.......',
               '................',
               '................',
               '................']),
    dict(id='shiver', name=('发抖线', '冷得发抖'), meaning='发冷', use='受冻、淋雨',
         palette=dict(L=(143, 212, 255), B=(61, 143, 224)),
         rows=['................',
               '................',
               '.....LB....LB...',
               '....LB....LB....',
               '...LB....LB.....',
               '..LB....LB......',
               '...LB....LB.....',
               '....LB....LB....',
               '.....LB....LB...',
               '....LB....LB....',
               '...LB....LB.....',
               '..LB....LB......',
               '...LB....LB.....',
               '....LB....LB....',
               '................',
               '................']),
    # On the face, beside the eyes: drawn on the head in the face's own pixels, without an outline, as long as the face lasts that keeps it
    # (registry `mark`) or for the step that names it. `lift`: pixels before the skin (6 clears the fringe of every form and most brims);
    # `pieces`: whose card (`eye`, as the viewer sees it), column and row on that card (`spot`) and what is drawn there.
    dict(id='vein', name=('青筋', '太阳穴上爆起的青筋，生气的脸一直带着'), meaning='生气', use='生气的脸，跟着脸一起在', lift=6,
         palette=dict(r=(214, 40, 44), R=(150, 20, 30)),
         pieces=[dict(eye='right', spot=(8, -12), rows=['...rr...rr......',
               '...rr...rr......',
               '...rR...Rr......',
               'rrrrR...Rrrrr...',
               'rrRR.....RRrr...',
               '................',
               '................',
               'rrRR.....RRrr...',
               'rrrrR...Rrrrr...',
               '...rR...Rr......',
               '...rr...rr......',
               '...rr...rr......',
               '................',
               '................',
               '................',
               '................'])]),
    dict(id='sweat', name=('太阳穴的汗', '太阳穴挂着一滴汗，尴尬、心虚、硬撑的脸一直带着'), meaning='尴尬、心虚、硬撑', use='赔笑、嘴硬、羞愧的脸，跟着脸一起在', lift=6,
         palette=dict(x=(70, 132, 176), y=(140, 200, 226), w=(255, 255, 255)),
         pieces=[dict(eye='left', spot=(-6, -4), rows=['...x............',
               '...x............',
               '..xyx...........',
               '..xyx...........',
               '.xyyyx..........',
               '.xwyyx..........',
               'xwwyyyx.........',
               'xwwyyyx.........',
               'xwyyyyx.........',
               '.xyyyx..........',
               '..xxx...........',
               '................',
               '................',
               '................',
               '................',
               '................'])]),
    dict(id='spray', name=('甩出的汗', '头侧甩出几滴汗，慌张的那一下'), meaning='慌张', use='手忙脚乱、站不稳、被当场抓住的那一下', lift=6,
         palette=dict(x=(70, 132, 176), y=(140, 200, 226), w=(255, 255, 255)),
         pieces=[dict(eye='left', spot=(-16, -12), rows=['.xxx............',
               'xwyyx...........',
               'xyyyyx..xxx.....',
               '.xyyyx.xwyyx....',
               '..xxx..xyyyyx...',
               '........xyyyx...',
               'xxxx.....xxx....',
               'xwyyxx..........',
               '.xyyyyx.........',
               '..xxxx..........',
               '................',
               '................',
               '................',
               '................',
               '................',
               '................'])]),
    dict(id='tense', name=('紧张的细汗', '腮红下面细细一滴，紧张、焦急的脸一直带着'), meaning='紧张、焦急', use='等着、找人的焦急脸，跟着脸一起在', lift=.5,
         palette=FINE, pieces=[LOW_LEFT]),
    dict(id='tense_two', name=('紧张的细汗，两滴', '腮红下面一滴，另一边眼角外一小滴，更紧张'), meaning='更紧张', use='含着孩子或食物逃跑的脸，跟着脸一起在', lift=.5,
         palette=FINE, pieces=[LOW_LEFT, dict(eye='right', spot=(16, 5), rows=drops((SMALL, 0, 0, True)))]),
    dict(id='tense_three', name=('紧张的细汗，三滴', '两边脸颊都有汗，吓得直冒汗'), meaning='害怕、紧张极了', use='害怕的脸，跟着脸一起在', lift=.5,
         palette=FINE, pieces=[dict(eye='left', spot=(-5, 11), rows=drops((SMALL, 0, 0, False), (HOOK, 4, 7, False))),
                               dict(eye='right', spot=(14, 16), rows=drops((HOOK, 0, 0, True)))]),
]


def draw(icon, rows):
    palette, on_face = icon['palette'], 'pieces' in icon
    assert len(rows) == SIZE and all(len(r) == SIZE for r in rows), icon['id']
    used = {c for r in rows for c in r} - {'.', 'k'}
    assert used == set(palette), (icon['id'], used, set(palette))
    assert 2 <= len(palette)+1 <= 4, icon['id']
    image = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    px = image.load()
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c == 'k':
                px[x, y] = OUTLINE+(255,)
            elif c != '.':
                px[x, y] = palette[c]+(255,)
                for dy in () if on_face else (-1, 0, 1):
                    for dx in (-1, 0, 1):
                        nx, ny = x+dx, y+dy
                        assert 0 <= nx < SIZE and 0 <= ny < SIZE, (icon['id'], 'outline leaves the cell', x, y)
                        if rows[ny][nx] == '.':
                            px[nx, ny] = OUTLINE+(255,)
    return image


def outputs():
    files, cells, emotes = {}, [], []
    def cell(image):
        cells.append(image)
        return [(len(cells)-1) % COLUMNS, (len(cells)-1)//COLUMNS]
    for icon in ICONS:
        images = [draw(icon, piece['rows']) for piece in icon.get('pieces', [icon])]
        files[OUT/f"{icon['id']}.png"] = png(images[0] if len(images) == 1 else beside(images))
        row = dict(id=icon['id'], meaning=icon['meaning'], use=icon['use'])
        emotes.append(row | (dict(lift=icon['lift'], pieces=[dict(cell=cell(image), eye=piece['eye'], spot=list(piece['spot']))
                                                             for image, piece in zip(images, icon['pieces'])])
                             if 'pieces' in icon else dict(cell=cell(images[0]))))
    rows = (len(cells)+COLUMNS-1)//COLUMNS
    atlas = Image.new('RGBA', (SIZE*COLUMNS, SIZE*rows), (0, 0, 0, 0))
    for i, image in enumerate(cells):
        atlas.paste(image, (i % COLUMNS*SIZE, i//COLUMNS*SIZE))
    registry = dict(format=2, cell_size=SIZE, columns=COLUMNS, rows=rows, emotes=emotes)
    text = (json.dumps(registry, ensure_ascii=False, indent=2)+'\n').encode('utf-8')
    for folder in (OUT, RUNTIME):
        files[folder/'atlas.png'] = png(atlas)
        files[folder/'emotes.json'] = text
    return files


def beside(images):
    sheet = Image.new('RGBA', (SIZE*len(images), SIZE))
    for i, image in enumerate(images):
        sheet.paste(image, (SIZE*i, 0))
    return sheet


def png(image):
    buffer = io.BytesIO()
    image.save(buffer, 'PNG', optimize=True)
    return buffer.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--check', action='store_true', help='fail if any output differs from the drawn rows')
    args = parser.parse_args()
    stale = []
    for path, data in outputs().items():
        if args.check:
            if not path.exists() or path.read_bytes() != data:
                stale.append(path)
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        raise SystemExit('stale emote outputs:\n'+'\n'.join(str(p.relative_to(ROOT)) for p in stale))


if __name__ == '__main__':
    main()
