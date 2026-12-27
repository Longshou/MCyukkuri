"""Draft faces waiting for the user's choice (preview.py faces takes their ids like any face).

ART holds the new parts on the standard grids (tools/face_palette.py keys), FACES one recipe per face from part ids: `eye.neutral`
and the like come from expressions/parts/catalog.json, the others from ART. The rules they follow are in EXPRESSION-SYSTEM.md: the
eye keeps the outline of eye.neutral, the mouth and the brows carry the feeling.
A chosen face moves to the standard set, its parts to expressions/parts; what is not chosen is deleted.

    python standards/yukkuri-library/drafts/face-parts/author.py [--check | --pairs PAGE]   # --pairs prints a page's --pair arguments
"""
from pathlib import Path
import argparse, json, sys

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
sys.path.insert(0, str(LIB/'tools'))
from face_palette import PALETTE, draw_grid, encode_part, mirror_lr, read_json  # noqa: E402


def grid(width, height, start, *rows):
    return ['.'*width]*start + list(rows) + ['.'*width]*(height-start-len(rows))


def eye(start, *rows): return grid(15, 12, start, *rows)
def mouth(start, *rows): return grid(14, 12, start, *rows)
def tear(start, *rows): return grid(15, 16, start, *rows)


def stream(empty, bright, first, length):
    """Rows of one even stream; its glints are three rows long, one row apart, and stand two rows lower in the second frame."""
    return [bright if (i+first) % 4 < 3 else empty for i in range(length)]


# Part id -> rows. Both eyes take the same rows, PAIRS says otherwise; a tear is mirrored for the right side. A predator gets the exporter's fangs in an open mouth.
ART = {
    # The last stage of being called again and again: a howl as wide as the mouth goes, narrow above and wide below, its lower edge straight
    # (an edge that arches up reads as a smile) and its corners hanging.
    'mouth.howl': mouth(0, '.....AAAA.....', '....AMMMMA....', '...AMMMMMMA...', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..', '..A........A..'),
    'mouth.howl_low': mouth(2, '....AAAAAA....', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..', '..A........A..'),
    # Tears that run over: a full rim of water on the lower lid, and one fine stream that goes down from it to the chin without a break.
    'tear.run': tear(4, '.....BBBBBBB...', '....OUUBUBUUO..', '.....OUUUUUO...', *stream('......OUUO.....', '......OUBO.....', 0, 8), '.......OO......'),
    'tear.run_b': tear(4, '.....BBBBBBB...', '....OUBUUUBUO..', '.....OUUUUUO...', *stream('......OUUO.....', '......OUBO.....', 2, 8), '.......OO......'),
    # Two streams out of each eye.
    'tear.two': tear(4, '.....BBBBBBB...', '....OUUUUUUUO..', *stream('....OUUO.OUUO..', '....OUBO.OUBO..', 0, 9), '.....OO...OO...'),
    'tear.two_b': tear(4, '.....BBBBBBB...', '....OUUUUUUUO..', *stream('....OUUO.OUUO..', '....OUBO.OUBO..', 2, 9), '.....OO...OO...'),
    # A stiff grin, open by a slit.
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WMMMMMMMMW..', '...WWWWWWWW...'),
    # The words come through a slit; the corners hang from the upper lip, the lower one stays behind it.
    'mouth.jaw_slit': mouth(4, '...WWWWWWWW...', '.WWMMMMMMMMWW.', '.W.WWWWWWWW.W.'),
    'mouth.angry_open': mouth(3, '....WWWWWW....', '...WMMMMMMW...', '..WMMMMMMMMW..', '..WMMWWWWMMW..', '..WWW....WWW..'),
}
# How a predator wears a mouth. A canine is an L: two pixels of root on the line of the upper lip, drawn in towards the middle, and one of tip under the
# outer of the two. It fills the upper corner of the mouth, so that lip and cheek hold it on two sides, and the cavity goes on below the tip: a shallow
# mouth is drawn deeper for it.
FANGS = {
    'mouth.howl': mouth(1, '....AAAAAA....', '...ABBMMBBA...', '...ABMMMMBA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..', '..A........A..'),
    'mouth.howl_low': mouth(2, '....AAAAAA....', '...ABBMMBBA...', '...ABMMMMBA...', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..', '..A........A..'),
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WBBMMMMBBW..', '..WBMMMMMMBW..', '..WMMMMMMMMW..', '...WWWWWWWW...'),
    'mouth.jaw_slit': mouth(3, '...WWWWWWWW...', '..WBBMMMMBBW..', '.WWBMMMMMMBWW.', '.W.WWWWWWWW.W.'),
    'mouth.angry_open': mouth(3, '...WWWWWWWW...', '..WBBMMMMBBW..', '..WBMMMMMMBW..', '..WMMWWWWMMW..', '..WWW....WWW..'),
}
# Pairs of parts that differ from side to side.
PAIRS = {}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect[, the mark it keeps at the temple])
FACES = {
    'broken_howl': ('望着人嚎哭', '抬着眼望着人，泪水漫过眼眶，一道泪直流到下巴，嘴张到最大。', 'look_up', 'worry_tall_strong', 'flush', 'run', 'howl', 'none'),
    'broken_howl_b': ('望着人嚎哭（第二帧）', '泪往下淌，嘴合上一点。', 'look_up', 'worry_tall_strong', 'flush', 'run_b', 'howl_low', 'none'),
    'broken_streams': ('泪如雨下', '眼睛还看着人，每只眼淌下两道泪，嘴张到最大。', 'neutral', 'worry_tall_strong', 'flush', 'two', 'howl', 'none'),
    'broken_streams_b': ('泪如雨下（第二帧）', '泪往下淌，嘴合上一点。', 'neutral', 'worry_tall_strong', 'flush', 'two_b', 'howl_low', 'none'),
    'forced_smile_stiff': ('吓坏了还咧着嘴', '眼睛吓得瞪圆，嘴硬咧开，笑得僵住了，脸发青。', 'wide_pinpoint_white', 'worry_tall_strong', 'pallor', 'none', 'grin_slit', 'none'),
    'jaw_slit': ('瞪着眼，从嘴缝里挤', '眼睛直瞪着对方，脸气红了，嘴角往下，只张开一条缝。', 'neutral', 'angry_strong', 'flush', 'none', 'jaw_slit', 'none', 'vein'),
    'angry_new': ('生气', '张口生气，虎牙长在嘴角里。', 'neutral', 'angry_strong', 'normal', 'none', 'angry_open', 'none', 'vein'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for beats after each other; so is the face shown now.
PAGES = {
    'greet': [
        ('一遍遍被叫，最后哭到崩溃', '最左边是现在用的。1 是泪水漫过眼眶、一道泪直流到下巴；2 是每只眼两道泪。动起来的样子看上面那张动图。', 'squeezed_sob', ['broken_howl', 'broken_streams']),
        ('怕得要命，还得咧嘴笑', '普通种没变。捕食种的牙重画：牙根宽、贴着上唇，往下收成尖。', 'afraid', ['forced_smile_stiff']),
        ('气得咬着牙应', '嘴改了：下唇不再比上唇宽。普通种不露牙，捕食种同一种虎牙。', 'angry', ['jaw_slit']),
        ('平时生气的脸，捕食种的牙', '牙的画法不变，位置挪到嘴角里，上边和侧边都贴着嘴。', 'angry', ['angry_new'], 'remilia'),
    ],
}


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in [*ART.items(), *((name+'/fangs', rows) for name, rows in FANGS.items())]:
        image = draw_grid(rows, PALETTE)
        for side, im in (('l', image), ('r', mirror_lr(image) if ident.startswith('tear.') else image)):
            name, data = encode_part(im)
            path = 'drafts/face-parts/parts/'+Path(name).name
            files[LIB/path] = data
            tiles[ident, side] = path

    def part(ident, side='l'):
        if ident in PAIRS:
            return part(PAIRS[ident][side == 'r'], side)
        if (ident, side) in tiles:
            return tiles[ident, side]
        stems = catalog[ident]['files']
        return f'expressions/parts/{stems[-1 if side == "r" else 0]}.png'

    def opens(ident):
        """New mouths that show the inside: predators get their fangs in them."""
        return ident in ART and any('M' in row for row in ART[ident])

    for ident, (label, about, *names) in FACES.items():
        slots = {slot: f'{slot}.{name}' for slot, name in zip(('eye', 'brow', 'blush', 'tear', 'mouth', 'effect'), names)}
        more = dict(mark=names[6]) if len(names) > 6 else {}
        if slots['mouth'] in FANGS:
            more['fang_mouth'] = part(slots['mouth']+'/fangs')
        parts = {f'face_{slot}_{side}': part(slots[slot], side[0]) for slot in ('eye', 'brow', 'blush', 'tear') for side in ('left', 'right')}
        parts |= dict(face_mouth=part(slots['mouth']), face_effect_mouth=part(slots['effect']))
        preset = dict(id=ident, label=label, about=about, recipe=dict(source='drafts/face-parts/author.py', **slots), parts=parts,
                      open_mouth=opens(slots['mouth']), status='draft', origin='project design', **more)
        files[HERE/'presets'/(ident+'.json')] = (json.dumps(preset, ensure_ascii=False, indent=2)+'\n').encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--pairs', choices=PAGES)
    args = parser.parse_args()
    if args.pairs:
        sys.stdout.reconfigure(encoding='utf-8')
        print('\n'.join(f'{name} / {scene}|idle|{now}|{",".join(proposals)}'+(f'|{own[0]}' if own else '') for name, scene, now, proposals, *own in PAGES[args.pairs]))
        sys.exit()
    files = outputs()
    present = {p for folder in ('parts', 'presets') for p in (HERE/folder).glob('*.*')}
    if args.check:
        assert present == set(files) and all(p.read_bytes() == data for p, data in files.items()), 'Outdated draft faces'
    else:
        for path in present-set(files):
            path.unlink()
        for path, data in files.items():
            path.parent.mkdir(exist_ok=True)
            path.write_bytes(data)
    print(f'{len(FACES)} draft faces', 'verified' if args.check else 'written')
