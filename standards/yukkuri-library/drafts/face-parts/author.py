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
    # Worn eyes, cartoon and pitiful: for the one look of malnutrition, on the dried face (dry_worn.py).
    # 1 the eye of every day under a heavy soft lid that hangs to the outside, a small glint.
    'eye.lid_l': eye(4, '.......AAAA....', '....AAACCCA....', '...ACCCCCCCA...', '...ACBBCCCCA...', '...ACBCCCCCA...', '....ACCCCDA....', '.....EEEEA.....', '......AAA......'),
    'eye.lid_r': eye(4, '....AAAA.......', '....ACCCAAA....', '...ACCCCCCCA...', '...ACBBCCCCA...', '...ACBCCCCCA...', '....ACCCCDA....', '.....EEEEA.....', '......AAA......'),
    # 2 round and soft: brown wells up from below, one weak glint.
    'eye.soft': eye(3, '.....AAAAA.....', '....ACCCCCA....', '...ACBCCCCCA...', '...ACBCCCCCA...', '...ACCCCCCCA...', '...AECCCCCEA...', '...AFEEEEEFA...', '....AFFFFFA....', '.....AAAAA.....'),
    # 3 half closed and gentle: an arched lid, the lower half of an eye hanging from it.
    'eye.half': eye(5, '...AAAAAAAAA...', '..A.CCBCCCC.A..', '....CCCCCCC....', '....CEEEEEC....', '.....EEEEE.....'),
    # 4 small tired button eyes.
    'eye.button': eye(5, '.....CCCC......', '....CCCCCC.....', '....CBCCCC.....', '....CCCCCC.....', '....CCCCCC.....', '.....EEEE......'),
    # 5 lids that fell shut, hanging to the outside.
    'eye.shut_l': eye(7, '.........AA....', '......AAA......', '...AAA.........', '..A............'),
    'eye.shut_r': eye(7, '....AA.........', '......AAA......', '.........AAA...', '............A..'),
    # The one soft line under a tired eye, in the colour of the skin.
    'tear.tired_high': tear(4, '.....GGGGG.....'),
    # Food at last. The cheeks push the lower lid up: a beaming half moon, open and beside itself.
    'eye.glee': eye(3, '.....AAAAA.....', '...AABBCCCAA...', '..ACBBBBCCCCA..', '..ACBBBCCCCCA..', '..ACCCCCCCBCA..', '..ACCCAAACCCA..', '..AAAA...AAAA..'),
    'mouth.squeal_wet': mouth(2, '..AAAAAAAAAA..', '..AMMMMMMMMA..', '..AMMMMMMMMA..', '..AMTTTTTTMA..', '...ATTTTUTA...', '....ATTTUA....', '.....AAAUA....'),
    'mouth.grin_wet': mouth(2, '..AA......AA..', '..AMAAAAAAMA..', '..AMMMMMMMMA..', '..UAMTTTTMAU..', '..U.ATTTTA.U..', '..U..AAAA..U..', '..OU......UO..', '..OO......OO..'),
    'mouth.gape_wet': mouth(1, '....AAAAAA....', '...AMMMMMMA...', '...AMMMMMMA...', '...AMMMMMMA...', '...AMTTTTMA...', '...AMTTTTMA...', '...ATTTTUTA...', '....ATTTUA....', '.....AAAUA....'),
    # After a birth: the eye that is open is tired as well.
    'eye.down_soft': eye(4, '.....AAAAA.....', '...AABBBBBAA...', '..A.ACCCCCA.A..', '...ACBBCCCCA...', '...ACCCCCCCA...', '....AEEEEEA....', '.....AAAAA.....'),
    'eye.up_soft': eye(3, '.....AAAAA.....', '....ACBBBCA....', '...ACBBBBCCA...', '...ACCBBCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...', '....AEEEEEA....', '.....FFFFF.....', '......AAA......'),
    'tear.tired_open': tear(6, '......GGGGG....'),
    'mouth.breath_smile': mouth(3, '...W......W...', '...WWWWWWWW...', '....WMMMMW....', '....WTTTTW....', '.....WWWW.....'),
}
# Pairs of parts that differ from side to side.
PAIRS = {'eye.'+name: (f'eye.{name}_l', f'eye.{name}_r') for name in ('lid', 'shut')}
PAIRS |= {'eye.one_soft': ('eye.sleep', 'eye.lid_r'), 'eye.one_glad': ('eye.happy', 'eye.lid_r')}
WORN = {'lid': '眼皮沉', 'soft': '圆圆的，没什么亮光', 'half': '半睁着', 'button': '小小的豆豆眼', 'shut': '睁不开了'}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect)
FACES = {
    **{f'worn_{eye}': (label, '营养不良，没有力气；只用它的眼睛。', eye, 'worry_calm', 'none', 'none', 'neutral', 'none') for eye, label in WORN.items()},
    'food_squeal': ('馋得直叫', '两眼挤成一团，张嘴叫起来，口水直流。', 'squeeze', 'perked', 'happy', 'none', 'squeal_wet', 'drop_low'),
    'food_glee': ('乐疯了', '眼睛笑成半个月亮，咧开嘴，两边嘴角都淌口水。', 'glee', 'perked', 'flush', 'none', 'grin_wet', 'none'),
    'food_gape': ('看呆了', '眼睛变成两颗小豆豆，下巴掉下来，口水往下滴。', 'button', 'perked', 'normal', 'none', 'gape_wet', 'drop_low'),
    'birth_worn': ('累坏了，安心', '闭着眼，眼下有一道累出来的印子，嘴角带笑。', 'sleep', 'worry_calm', 'normal', 'tired_high', 'closed_smile', 'none'),
    'birth_worn_glad': ('累坏了，高兴', '笑眯着眼，眼下有一道累出来的印子。', 'happy', 'worry_calm', 'normal', 'tired_high', 'closed_smile', 'none'),
    'birth_open_down': ('低头看孩子', '睁着眼往下看孩子，抿嘴笑。', 'down_soft', 'worry_calm', 'normal', 'tired_open', 'closed_smile', 'none'),
    'birth_open_up': ('抬头松一口气', '抬着眼，嘴微微张开，长出一口气。', 'up_soft', 'worry_calm', 'normal', 'tired_open', 'breath_smile', 'none'),
    'birth_open_heavy': ('眼皮发沉，还在笑', '眼皮快撑不住了，看着前面轻轻笑。', 'lid', 'worry_calm', 'normal', 'tired_open', 'closed_smile', 'none'),
    'birth_one_soft': ('睁一只眼看一看', '一只眼闭着歇气，一只眼勉强睁开，抿嘴笑。', 'one_soft', 'worry_calm', 'normal', 'tired_open', 'closed_smile', 'none'),
    'birth_one_glad': ('眯一只眼笑开', '一只眼笑眯了，一只眼看着，张嘴喘着气笑。', 'one_glad', 'worry_calm', 'normal', 'tired_open', 'breath_smile', 'none'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'food': [('饿极了，看见吃的', '饿了很久，忽然看见吃的。', 'open_drool', ['food_squeal', 'food_glee', 'food_gape'])],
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
