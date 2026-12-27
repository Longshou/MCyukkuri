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
    # The last stage of being called again and again. A wail whose lower lip shakes; one gone slack, no voice left; one gasping with the tongue out.
    'mouth.wail_shake': mouth(2, '....AAAAAA....', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTAATTMA..', '..AMAA..AAMA..', '..AA......AA..'),
    'mouth.wail_slack': mouth(2, '.....AAAA.....', '...AAMMMMAA...', '..AMMMMMMMMA..', '..AMMMMMMMMA..', '..AMTTTTTTMA..', '..ATTAATTAAA..', '...AA..AA.....'),
    'mouth.wail_tongue': mouth(2, '....AAAAAA....', '..AAMMMMMMAA..', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AAATLLTAAA..', '....ATTTTA....', '.....AAAA.....'),
    # A stiff grin, open by a slit.
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WMMMMMMMMW..', '..WWWWWWWWWW..'),
    # The jaw stays shut: the words come through a slit, or behind lips pressed flat.
    'mouth.jaw_slit': mouth(3, '...WWWWWWWW...', '..WMMMMMMMMW..', '.WWWWWWWWWWWW.', '.W..........W.'),
    'mouth.jaw_press': mouth(4, '..WWWWWWWWWW..', '.WW.WWWWWW.WW.', '.W..........W.'),
}
# A slit has no room for the exporter's fangs: how a predator wears it, the canines two pixels long in a mouth one row deeper.
FANGS = {
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WMBBMMBBMW..', '..WMBMMMMBMW..', '...WWWWWWWW...'),
    'mouth.jaw_slit': mouth(3, '...WWWWWWWW...', '..WMBBMMBBMW..', '..WMBMMMMBMW..', '.WWWWWWWWWWWW.', '.W..........W.'),
}
# Pairs of parts that differ from side to side.
PAIRS = {}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect[, the mark it keeps at the temple])
FACES = {
    'broken_wail': ('仰着脸嚎哭', '抬着眼望着人，眼泪哗哗流，脸哭得通红，嘴张得大大的，下嘴唇一直抖。', 'look_up', 'worry_tall_strong', 'flush', 'pool_stream_b', 'wail_shake', 'none'),
    'broken_drained': ('垂着眼，哭到没劲', '眼睛垂下去不敢看人，脸哭得发青，眼泪还在流，嘴瘪着合不上。', 'downcast', 'worry_tall_strong', 'pallor', 'pool_stream_b', 'wail_slack', 'none'),
    'broken_gasp': ('哭到喘不上气', '睁着眼直直看着人，眼泪哗哗流，舌头都伸出来了。', 'neutral', 'worry_tall_strong', 'flush', 'pool_stream_b', 'wail_tongue', 'none'),
    'forced_smile_stiff': ('吓坏了还咧着嘴', '眼睛吓得瞪圆，嘴硬咧开一条缝，笑得僵住了，脸发青。', 'wide_pinpoint_white', 'worry_tall_strong', 'pallor', 'none', 'grin_slit', 'none'),
    'jaw_slit': ('瞪着眼，从嘴缝里挤', '眼睛直瞪着对方，脸气红了，嘴角往下，只张开一条缝。', 'neutral', 'angry_strong', 'flush', 'none', 'jaw_slit', 'none', 'vein'),
    'jaw_press': ('瞪着眼，嘴绷得紧紧的', '眼睛直瞪着对方，脸气红了，嘴唇用力绷平，不肯张开。', 'neutral', 'angry_strong', 'flush', 'none', 'jaw_press', 'none', 'vein'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for beats after each other; so is the face shown now.
PAGES = {
    'greet': [
        ('一遍遍被叫，最后哭到崩溃', '左边四张是现在的：第一次纳闷，第二次嫌烦，第三次求饶，最后一次崩溃。最后一张要换，应该是最惨的。', 'confused_small>annoyed>teary>squeezed_sob', ['broken_wail', 'broken_drained', 'broken_gasp']),
        ('怕得要命，还得咧嘴笑', '上次那张，普通种不露牙了，捕食种的牙重新画。', 'afraid', ['forced_smile_stiff']),
        ('气得咬着牙应', '在上次那张上改：普通种不露牙，捕食种的牙照别的脸画。', 'angry', ['jaw_slit', 'jaw_press']),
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
