"""Emote symbols: nine 16x16 pixel icons (project design). Six show above a yukkuri's head and tell what happens, three stand at its
temple and tell a mood it keeps; no mood is told in both places (user 2026-12-26).

Each icon is hand-drawn below as 16 rows of 16 characters: `.` is transparent, `k` is an explicit outline pixel and
every other letter is a flat fill from the icon's palette. The 1 px dark outline is added around the fills
(8-neighbour), so the rows only carry the fill shapes. Direction follows the image liaison's concept sheet
(`.local/generated-images/emotes/sheet.png`), redrawn at 16 px rather than downscaled. The user merged overlapping
symbols to keep them easy to read: sparkle and idea are covered by exclaim.

Outputs: `assembled/<id>.png` (one icon), `assembled/atlas.png` (3x3 cells of 16 px, row-major in ICONS order) and
`assembled/emotes.json` (id, meaning, suggested use, atlas cell; `eye` and `spot` of a symbol at the temple); the atlas and the registry are copied to the runtime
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
SIZE, COLUMNS = 16, 3
OUTLINE = (27, 21, 48)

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
    # At the temple, beside the eyes: drawn on the head in the face's own pixels, without an outline, as long as the face lasts that keeps
    # it (registry `mark`) or for the step that names it. `eye`: whose card (as the viewer sees it), `spot`: column and row on that card.
    dict(id='vein', name=('青筋', '太阳穴上爆起的青筋，生气的脸一直带着'), meaning='生气', use='生气的脸，跟着脸一起在', eye='right', spot=(8, -12),
         palette=dict(r=(214, 40, 44), R=(150, 20, 30)),
         rows=['...rr...rr......',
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
               '................']),
    dict(id='sweat', name=('太阳穴的汗', '太阳穴挂着一滴汗，尴尬、心虚、硬撑的脸一直带着'), meaning='尴尬、心虚、硬撑', use='赔笑、嘴硬、羞愧的脸，跟着脸一起在', eye='left', spot=(-6, -4),
         palette=dict(x=(70, 132, 176), y=(140, 200, 226), w=(255, 255, 255)),
         rows=['...x............',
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
               '................']),
    dict(id='spray', name=('甩出的汗', '头侧甩出几滴汗，慌张的那一下'), meaning='慌张', use='手忙脚乱、站不稳、被当场抓住的那一下', eye='left', spot=(-16, -12),
         palette=dict(x=(70, 132, 176), y=(140, 200, 226), w=(255, 255, 255)),
         rows=['.xxx............',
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
               '................']),
]


def draw(icon):
    rows, palette = icon['rows'], icon['palette']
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
                for dy in () if 'eye' in icon else (-1, 0, 1):
                    for dx in (-1, 0, 1):
                        nx, ny = x+dx, y+dy
                        assert 0 <= nx < SIZE and 0 <= ny < SIZE, (icon['id'], 'outline leaves the cell', x, y)
                        if rows[ny][nx] == '.':
                            px[nx, ny] = OUTLINE+(255,)
    return image


def outputs():
    files = {}
    atlas = Image.new('RGBA', (SIZE*COLUMNS, SIZE*((len(ICONS)+COLUMNS-1)//COLUMNS)), (0, 0, 0, 0))
    registry = dict(format=1, cell_size=SIZE, columns=COLUMNS, rows=atlas.height//SIZE, emotes=[])
    for i, icon in enumerate(ICONS):
        image = draw(icon)
        col, row = i % COLUMNS, i//COLUMNS
        atlas.paste(image, (col*SIZE, row*SIZE))
        files[OUT/f"{icon['id']}.png"] = png(image)
        registry['emotes'].append(dict(id=icon['id'], meaning=icon['meaning'], use=icon['use'], cell=[col, row])
                                  | (dict(eye=icon['eye'], spot=list(icon['spot'])) if 'eye' in icon else {}))
    text = (json.dumps(registry, ensure_ascii=False, indent=2)+'\n').encode('utf-8')
    for folder in (OUT, RUNTIME):
        files[folder/'atlas.png'] = png(atlas)
        files[folder/'emotes.json'] = text
    return files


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
