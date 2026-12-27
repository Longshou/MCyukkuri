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
    # The last stage of being called again and again: a howl as wide as the mouth goes, narrow above and wide below, its lower edge straight
    # (an edge that arches up reads as a smile).
    'mouth.howl': mouth(0, '.....AAAA.....', '....AMMMMA....', '...AMMMMMMA...', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '...AAAAAAAA...'),
    'mouth.howl_low': mouth(2, '....AAAAAA....', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '...AAAAAAAA...'),
    # Tears measured on the references (EH07/003, EH37/003, EH37/008, EH25/005) and on the passed tear.sheen and tear.pool: they hang on the eye, a
    # rim of water on the lower lid and a bead at its outer corner, half the eye wide and a third of it high. The rim is that of tear.pool.
    'tear.corner': tear(3, '....BBBBBB.....', '..OOUBUUBUOO...', '.OUUUUUUUUUO...', '.OUBUOOOOO.....', '..OOO..........'),
    'tear.corner_b': tear(3, '....BBBBBB.....', '..OOUUBUUBOO...', '..OUUUUUUUUO...', '.OUUUOOOOO.....', '.OUBUO.........', '..OOO..........'),
    # The eye of eye.look_up with its light broken by the water, after EH25/005 and M04/003.
    'eye.swimming': eye(2, '......AAA......', '.....ABBCA.....', '....ABBBBCA....', '...ACBBBCCCA...', '...ACCBCCBBA...', '...ACCCCCBBA...', '...ACBBCCCCA...', '....ABBCCCA....', '.....EFFFE.....', '......AAA......'),
    'eye.swimming_b': eye(2, '......AAA......', '.....ACBBA.....', '....ACBBBBA....', '...ACCBBBCCA...', '...ACCCBCCCA...', '...ABBCCCCCA...', '...ABBCCCBCA...', '....ACCCBBA....', '.....EFFFE.....', '......AAA......'),
    # A stiff grin, open by a slit.
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WMMMMMMMMW..', '...WWWWWWWW...'),
    # Clenched: the lips of the first draft the user wanted to go on from, shut on each other, a line across; no teeth on the ordinary kinds.
    'mouth.jaw_shut': mouth(3, '....AAAAAA....', '...AMMMMMMA...', '..AAAAAAAAAA..', '..AMMMMMMMMA..', '...AAAAAAAA...'),
    # After EH30/006: a slanting slit, one corner dragged up.
    'mouth.jaw_drag': mouth(3, '.......AAAA...', '...AAAAMMMA...', '..AMMMMMMMA...', '..AMMMAAAA....', '...AAA........'),
    # Swallowed anger: the lips pressed to a wave.
    'mouth.jaw_wave': mouth(5, '...AA....AA...', '..A..A..A..A..', '..A...AA...A..'),
}
# How a predator wears a mouth. A canine is an L: two pixels of root on the line of the upper lip, drawn in towards the middle, and one of tip under the
# outer of the two. It fills the upper corner of the mouth, so that lip and cheek hold it on two sides, and the cavity goes on below the tip: a shallow
# mouth is drawn deeper for it.
FANGS = {
    'mouth.howl': mouth(1, '....AAAAAA....', '...ABBMMBBA...', '...ABMMMMBA...', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '...AAAAAAAA...'),
    'mouth.howl_low': mouth(2, '....AAAAAA....', '...ABBMMBBA...', '...ABMMMMBA...', '..AMMTTTTMMA..', '..AMTTLLTTMA..', '..AMTTTTTTMA..', '...AAAAAAAA...'),
    'mouth.grin_slit': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WBBMMMMBBW..', '..WBMMMMMMBW..', '..WMMMMMMMMW..', '...WWWWWWWW...'),
    'mouth.jaw_shut': mouth(3, '....AAAAAA....', '...ABBMMBBA...', '..AABAAAABAA..', '..AMMMMMMMMA..', '...AAAAAAAA...'),
    'mouth.jaw_drag': mouth(3, '.......AAAA...', '..AAAAAMBBA...', '..ABBMMMMBA...', '..ABMMMMAAA...', '..AMMAAA......', '...AA.........'),
}
# Pairs of parts that differ from side to side.
PAIRS = {'eye.twitch': ('eye.neutral', 'eye.smug_lidded')}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect[, the mark it keeps at the temple])
FACES = {
    'broken_howl': ('外眼角坠着泪嚎哭', '泪水漫过下眼皮，在外眼角坠成一小颗，嘴张到最大。', 'look_up', 'worry_tall_strong', 'flush', 'corner', 'howl', 'none'),
    'broken_howl_b': ('第二帧', '', 'look_up', 'worry_tall_strong', 'flush', 'corner_b', 'howl_low', 'none'),
    'broken_swim': ('泪光把眼睛晃花了', '眼里几块水光直晃，眼下汪着泪，一滴一滴往下掉。', 'swimming', 'worry_tall_strong', 'flush', 'pool', 'howl', 'none'),
    'broken_swim_b': ('第二帧', '', 'swimming_b', 'worry_tall_strong', 'flush', 'pool_drop_near_b', 'howl_low', 'none'),
    'forced_smile_stiff': ('吓坏了还咧着嘴', '眼睛吓得瞪圆，嘴硬咧开，笑得僵住了，脸发青。', 'wide_pinpoint_white', 'worry_tall_strong', 'pallor', 'none', 'grin_slit', 'none'),
    'jaw_drag': ('扯着一边嘴角，斜瞪着应', '眼睛斜过去瞪人，一边嘴角扯起来，咬着牙从那边挤出话。', 'peek', 'angry_strong', 'flush', 'none', 'jaw_drag', 'none', 'vein'),
    'jaw_twitch': ('一只眼直抽，咬紧了应', '一只眼睛瞪着，另一只气得直抽，嘴上下咬死。', 'twitch', 'angry_strong', 'flush', 'none', 'jaw_shut', 'none', 'vein'),
    'jaw_wave': ('憋着火，嘴抿成波浪', '压着眼皮瞪上来，嘴抿得直抖，一个字一个字往外挤。', 'downcast_lidded', 'angry_strong', 'flush', 'none', 'jaw_wave', 'none', 'vein'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for beats after each other; so is the face shown now.
PAGES = {
    'greet': [
        ('一遍遍被叫，最后哭到崩溃', '泪按你通过过的哭脸和参考图量了比例：贴着下眼皮，不再有大泪珠。上面的动图是动起来的样子。', 'squeezed_sob', ['broken_howl', 'broken_swim']),
        ('气得咬着牙应', '眼睛、嘴都和平时生气的脸不一样，三种选一种或都留。普通种不露牙。', 'angry', ['jaw_drag', 'jaw_twitch', 'jaw_wave']),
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
