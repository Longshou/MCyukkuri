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


# Part id -> rows. Both eyes take the same rows, PAIRS says otherwise; a tear is mirrored for the right side. A predator gets the exporter's fangs in an open mouth.
ART = {
    # The last stage of being called again and again: a wail narrow above and wide below, its lower edge straight (an edge that arches up reads as a smile).
    'mouth.wail': mouth(2, '.....AAAA.....', '....AMMMMA....', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..'),
    'mouth.sob': mouth(3, '.....AAAA.....', '...AAMMMMAA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..'),
    # A brimming pool and drops that have left it, apart from each other: never one long band.
    'tear.pool_drops': tear(4, '...BBBBBBB.....', '..OOUUUUUUOO...', '.OUUUUUUUUUUO..', '..OOUUUUUUOO...', '....OOOOOO.....', '..OO...........', '.OUUO..........', '.OUBO..OUUO....', '..OO...OUBO....', '........OO.....'),
    # A stiff grin, open by a slit.
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WMMMMMMMMW..', '..WWWWWWWWWW..'),
    # The words come through a slit of the mouth.
    'mouth.jaw_slit': mouth(3, '...WWWWWWWW...', '..WMMMMMMMMW..', '.WWWWWWWWWWWW.', '.W..........W.'),
    'mouth.angry_open': mouth(3, '....WWWWWW....', '...WMMMMMMW...', '..WMMMMMMMMW..', '..WMMWWWWMMW..', '..WWW....WWW..'),
}
# How a predator wears a mouth. A canine is one pixel wide and two long, hangs from the line of the upper lip itself, stands one pixel in from the
# corner and ends above the lower lip; a shallow mouth is drawn a row deeper for it.
FANGS = {
    'mouth.wail': mouth(2, '.....AAAA.....', '....AMMMMA....', '...ABMMMMBA...', '..AMBMMMMBMA..', '..AMMTTTTMMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..'),
    'mouth.sob': mouth(3, '.....AAAA.....', '...AAMMMMAA...', '..AMBMMMMBMA..', '..AMBTTTTBMA..', '..AMTTTTTTMA..', '..AAAAAAAAAA..'),
    'mouth.grin_slit': mouth(3, '.AA........AA.', '..AAAAAAAAAA..', '..AMBMMMMBMA..', '..AMBMMMMBMA..', '..AMMMMMMMMA..', '...AAAAAAAA...'),
    'mouth.jaw_slit': mouth(3, '...AAAAAAAA...', '..AMBMMMMBMA..', '..AMBMMMMBMA..', '..AMMMMMMMMA..', '.AAAAAAAAAAAA.', '.A..........A.'),
    'mouth.angry_open': mouth(3, '....AAAAAA....', '...ABMMMMBA...', '..AMBMMMMBMA..', '..AMMMMMMMMA..', '..AMMAAAAMMA..', '..AAA....AAA..'),
}
# Pairs of parts that differ from side to side.
PAIRS = {}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect[, the mark it keeps at the temple])
FACES = {
    'broken_beg': ('望着人嚎哭', '抬着眼望着人，眼里全是泪，大颗往下掉，脸哭得通红，张着嘴嚎。', 'look_up', 'worry_tall_strong', 'flush', 'pool_drops', 'wail', 'none'),
    'broken_terror': ('吓坏了嚎哭', '眼睛瞪圆缩成小点，满眼是泪，张着嘴嚎。', 'wide_pinpoint_white', 'worry_tall_strong', 'normal', 'pool_drops', 'wail', 'none'),
    'broken_open': ('睁着眼大哭', '眼睛还看着人，眼泪一颗颗掉，嘴咧开哭。', 'neutral', 'worry_tall_strong', 'normal', 'pool_drops', 'sob', 'none'),
    'forced_smile_stiff': ('吓坏了还咧着嘴', '眼睛吓得瞪圆，嘴硬咧开一条缝，笑得僵住了，脸发青。', 'wide_pinpoint_white', 'worry_tall_strong', 'pallor', 'none', 'grin_slit', 'none'),
    'jaw_slit': ('瞪着眼，从嘴缝里挤', '眼睛直瞪着对方，脸气红了，嘴角往下，只张开一条缝。', 'neutral', 'angry_strong', 'flush', 'none', 'jaw_slit', 'none', 'vein'),
    'angry_new': ('生气', '张口生气，捕食种的牙重画。', 'neutral', 'angry_strong', 'normal', 'none', 'angry_open', 'none', 'vein'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for beats after each other; so is the face shown now.
PAGES = {
    'greet': [
        ('一遍遍被叫，最后哭到崩溃', '左边四张是现在的四个阶段，最后一张要换。眼泪和嘴重画了：嘴上窄下宽，下沿是平的；眼泪是一颗颗掉的。', 'confused_small>annoyed>teary>squeezed_sob', ['broken_beg', 'broken_terror', 'broken_open']),
        ('怕得要命，还得咧嘴笑', '普通种没变，捕食种的牙重画：细小的尖牙，从上唇长出来。', 'afraid', ['forced_smile_stiff']),
        ('气得咬着牙应', '普通种不露牙，捕食种的牙重画。', 'angry', ['jaw_slit']),
        ('平时生气的脸，捕食种的牙', '现在这张的牙和嘴没接上，照新画法改。', 'angry', ['angry_new'], 'remilia'),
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
