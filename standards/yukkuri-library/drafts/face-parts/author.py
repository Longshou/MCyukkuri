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
    # Out of breath: the open beat, taller than it is wide (wide at the top it reads as a laugh); the other beat is mouth.small_slack_open.
    'mouth.pant': mouth(3, '.....AAAA.....', '....AMMMMA....', '....AMMMMA....', '....AMMMMA....', '....AMTTMA....', '....ATTTTA....', '.....AAAA.....'),
}
# Pairs of parts that differ from side to side.
PAIRS = {}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect)
FACES = {
    'teary_pant_new': ('含泪喘嘴（嘴重画）', '喘不过气、被拖累、过热时的脸，只换了嘴。', 'horrified', 'worry_calm', 'normal', 'pool', 'pant', 'none'),
    'winded_heavy': ('眼皮发沉，张嘴喘', '累得眼皮往下耷，张着嘴一口一口喘。', 'lid_heavy', 'worry_calm', 'flush', 'none', 'pant', 'none'),
    'winded_heavy_b': ('眼皮发沉，张嘴喘（合上一点）', '累得眼皮往下耷，张着嘴一口一口喘。', 'lid_heavy', 'worry_calm', 'flush', 'none', 'small_slack_open', 'none'),
    'winded_squeeze': ('挤着眼喘', '两眼使劲挤着，张着嘴大口喘。', 'squeeze', 'worry_calm', 'flush', 'none', 'pant', 'none'),
    'winded_squeeze_b': ('挤着眼喘（合上一点）', '两眼使劲挤着，张着嘴大口喘。', 'squeeze', 'worry_calm', 'flush', 'none', 'small_slack_open', 'none'),
    'winded_open': ('睁着眼喘', '眼睛还亮着，张着嘴喘，像刚玩完。', 'neutral', 'worry_calm', 'flush', 'none', 'pant', 'none'),
    'winded_open_b': ('睁着眼喘（合上一点）', '眼睛还亮着，张着嘴喘，像刚玩完。', 'neutral', 'worry_calm', 'flush', 'none', 'small_slack_open', 'none'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'winded': [('推完喘气', '相扑刚分出胜负，两只都站着喘，还没露出输赢。', 'confused', ['winded_heavy>winded_heavy_b', 'winded_squeeze>winded_squeeze_b', 'winded_open>winded_open_b'])],
    'mouth': [('含泪喘气', '跑不动、被牵绳拖累、热坏了、被按住时。', 'teary_pant', ['teary_pant_new'])],
}


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in ART.items():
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
        parts = {f'face_{slot}_{side}': part(slots[slot], side[0]) for slot in ('eye', 'brow', 'blush', 'tear') for side in ('left', 'right')}
        parts |= dict(face_mouth=part(slots['mouth']), face_effect_mouth=part(slots['effect']))
        preset = dict(id=ident, label=label, about=about, recipe=dict(source='drafts/face-parts/author.py', **slots), parts=parts,
                      open_mouth=opens(slots['mouth']), status='draft', origin='project design')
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
