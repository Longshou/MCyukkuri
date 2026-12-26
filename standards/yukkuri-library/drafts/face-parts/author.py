"""Draft faces waiting for the user's choice (preview.py faces takes their ids like any face).

ART holds the new parts on the standard grids (tools/face_palette.py keys), FACES one recipe per face from part ids: `eye.neutral`
and the like come from expressions/parts/catalog.json, the others from ART. The rules they follow are in EXPRESSION-SYSTEM.md: the
eye keeps the outline of eye.neutral, the mouth and the brows carry the feeling. A chosen face moves to the standard set, its parts
to expressions/parts; what is not chosen is deleted.

    python standards/yukkuri-library/drafts/face-parts/author.py [--check | --pairs]   # --pairs prints the page's --pair arguments
"""
from pathlib import Path
import argparse, json, sys

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
sys.path.insert(0, str(LIB/'tools'))
from face_palette import PALETTE, draw_grid, encode_part, mirror_lr, read_json  # noqa: E402

# Colours on trial: a watery blue for drool and sweat that no fang can be mistaken for, the pallor strokes, the anger mark.
TRIAL = dict(PALETTE, **{'1': (84, 150, 184, 255), '2': (143, 208, 232, 255), '3': (118, 124, 168, 255), '4': (214, 44, 44, 255)})
_ = '...............'
m = '..............'
b = '..........'
# Part id -> rows. Both eyes take the same rows; what ends in _l, and a tear, is mirrored for the right side.
ART = {
    # --- eyes, 15x12, on the outline of eye.neutral ---
    # The standard eye with a larger glint and a second small one: wide awake, moved.
    # The same eye looking up: the glint rises to the top, the warm light below grows; no white strip under it.
    # First round, drawings the user accepted: iris up and aside (item 13), upper eye of item 25, the "dead fish" eye of item 4,
    # and for the chubby reimu only the sulking eye of item 2 (both not mirrored).
    # --- mouths, 14x12 ---
    # Anger, one mouth each: a small yell, a broad roar, lips pressed, lips about to cry, lips stuck out.
    'mouth.stuck_out': [m, m, m, '.....WWWW.....', '....WSSSSW....', '...WWWWWWWW...', '.....WWWW.....', m, m, m, m, m],
    # Puzzled: a line askew.
    'mouth.askew': [m, m, m, '.........WW...', '.......WW.....', '.....WW.......', m, m, m, m, m, m],
    # Smiles put on for somebody: a wavering line between raised corners, a broad open one.
    'mouth.wavy_smile': [m, m, m, '...W......W...', '...W.WW...W...', '....W..WWW....', m, m, m, m, m, m],
    'mouth.broad_smile': [m, m, m, '..W........W..', '..WWWWWWWWWW..', '...WMMMMMMW...', '....WTTTTW....', '.....WWWW.....', m, m, m, m],
    # Retching with the tongue out.
    'mouth.retch': [m, m, m, '....AAAAAA....', '...AMMMMMMA...', '...AATTTTAA...', '.....TTTT.....', '......TT......', m, m, m, m],
    # --- effects, 14x11: one row lies two mouth rows lower, one column one mouth column further left ---
    'effect.drip': [m, m, m, m, m, '........1.....', '........12....', '.......1221...', '.......1221...', '........11....', m],
    'effect.drip_tongue': [m, m, m, m, m, '.......1......', '......121.....', '......121.....', '......121.....', '.......1......', m],
    # --- marks on the face; they use slots a face already has ---
    'tear.sweat_l': ['.1.............', '.1.............', '121............', '1221...........', '1221...........', '.11............']+[_]*10,
    'blush.vein_l': ['...4..4...', '.444..444.', b, b, '.444..444.', '...4..4...'],
}
# Pairs of parts that differ from side to side.
PAIRS = {
    'brow.one_up': ('brow.worry_calm', 'brow.perked'),
    'tear.sweat': ('tear.sweat_l', 'tear.none'),
    'blush.vein': ('blush.vein_l', 'blush.normal'),
}
ANGRY = 'brow.angry_strong'
# id: (label, eye, brow, blush, tear, mouth, effect)
FACES = {
    # anger: the standard eye, a mouth each
    'pouting': ('噘嘴赌气', 'eye.neutral', ANGRY, 'normal', 'none', 'mouth.stuck_out', 'none'),
    # search
    'first_unease': ('咦，人呢', 'eye.peek', 'brow.one_up', 'normal', 'none', 'mouth.askew', 'none'),
    # contest
    'off_balance': ('站不稳了', 'eye.look_up', 'brow.worry_tall_calm', 'normal', 'none', 'mouth.gasp_oval_wide', 'none'),
    # people
    'wary': ('惊后戒备', 'eye.peek', ANGRY, 'none', 'none', 'mouth.press', 'none'),
    'ingratiating': ('赔笑讨好（眯眼）', 'eye.happy', 'brow.worry_calm', 'flush', 'none', 'mouth.wavy_smile', 'none'),
    'fawning': ('赔笑讨好（仰头）', 'eye.look_up', 'brow.worry_calm', 'flush', 'none', 'mouth.broad_smile', 'none'),
    # corpse eater
    'drawn_disgust': ('嫌臭又移不开眼', 'eye.peek', 'brow.knit_calm', 'none', 'none', 'mouth.retch', 'drip_tongue'),
    'corpse_craving': ('饿得眼发直', 'eye.bright', 'brow.worry_tall_calm', 'none', 'none', 'mouth.chew', 'drip'),
    # drawings accepted in the first round, for a use of their own
    # drool and marks on trial, on a face the user knows
    'open_drool_blue': ('口水换成水蓝色', 'eye.neutral', 'brow.soft_calm', 'normal', 'none', 'mouth.open_oval_wide', 'drip'),
    'ingratiating_sweat': ('脸上的小汗珠', 'eye.happy', 'brow.worry_calm', 'flush', 'sweat', 'mouth.wavy_smile', 'none'),
    'pouting_vein': ('脸上的小怒气', 'eye.neutral', ANGRY, 'vein', 'none', 'mouth.stuck_out', 'none'),
}
# id: (face shown at that moment now, the scene it is meant for). The order is that of FACES and of the page.
SCENES = {
    'pouting': ('down_angry', '抢床输了、不给它吃：不服气，噘着嘴生闷气。小脾气，不是真发火。'),
    'first_unease': ('look_down', '回头数孩子发现少了一个：眼睛往旁边找，嘴撇成一条斜线，“嗯……不对啊”。'),
    'off_balance': ('surprise', '相扑被顶得往后仰、快要倒的那半秒：头往后，眼睛跟着往上，“哇——”。只出现一下。'),
    'wary': ('confused_small', '刚受过惊、知道人就在附近：脸还白着，斜眼盯住对方，抿嘴皱眉不靠近。'),
    'ingratiating': ('teary', '想跟人讨口吃的又怕人生气：眯着眼、红着脸，嘴角硬往上提，“嘿嘿……”。'),
    'fawning': ('teary', '同一个场景的另一种画法：仰头望着人，咧开嘴使劲笑。'),
    'drawn_disgust': ('bad_taste_small', '饿着肚子碰上同类的遗体：恶心得吐舌头，眼睛却一直瞟过去，口水从舌头上滴下来。'),
    'corpse_craving': ('squeezed_frown', '饿到极点，盯着遗体什么都听不进去：脸发白，眼睛瞪得又圆又亮，张着嘴流口水。'),
    'open_drool_blue': ('open_drool', '所有流口水的脸都换这种：原来的白口水和蕾米的牙分不清，改成水蓝色的一滴，挂在张开的嘴边。'),
    'ingratiating_sweat': ('ingratiating', '现在的汗滴符号飘在头顶，两秒就没了。这种小汗珠画在脸上，跟表情一起在：一看就知道笑得心虚。上面一行是没有汗珠的。'),
    'pouting_vein': ('pouting', '灵梦和小孩的眉毛被刘海挡住，生气不容易看出来。这种小怒气画在脸颊上补上这一点。上面一行是没有符号的。'),
}
# Faces shown on a body of their own instead of the page's forms.
BODIES = {}
# New mouths that show the inside: predators get their fangs in them.
OPEN = ('mouth.broad_smile', 'mouth.retch')


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in ART.items():
        image = draw_grid(rows, TRIAL)
        for side, im in (('l', image), ('r', mirror_lr(image) if ident.startswith(('tear.', 'blush.')) or ident.endswith('_l') else image)):
            name, data = encode_part(im)
            path = 'drafts/face-parts/parts/'+Path(name).name
            files[LIB/path] = data
            tiles[ident, side] = path

    def part(ident, side):
        if ident in PAIRS:
            return part(PAIRS[ident][side == 'r'], side)
        if (ident, side) in tiles:
            return tiles[ident, side]
        stems = catalog[ident]['files']
        return f'expressions/parts/{stems[-1 if side == "r" else 0]}.png'

    for ident, (label, eye, brow, blush, tear, mouth, effect) in FACES.items():
        slots = dict(eye=eye, brow=brow, blush='blush.'+blush, tear='tear.'+tear)
        parts = {f'face_{slot}_{name}': part(value, name[0]) for slot, value in slots.items() for name in ('left', 'right')}
        parts['face_mouth'] = part(mouth, 'l')
        parts['face_effect_mouth'] = part('effect.'+effect, 'l')
        preset = dict(id=ident, label=label, recipe=dict(source='drafts/face-parts/author.py', **slots, mouth=mouth, effect='effect.'+effect),
                      parts=parts, open_mouth=mouth in OPEN, status='draft', origin='project design')
        files[HERE/'presets'/(ident+'.json')] = (json.dumps(preset, ensure_ascii=False, indent=2)+'\n').encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--pairs', action='store_true')
    args = parser.parse_args()
    if args.pairs:
        assert list(SCENES) == list(FACES)
        sys.stdout.reconfigure(encoding='utf-8')
        print('\n'.join(f'{FACES[ident][0]} / {scene}|idle|{now}|{ident}'+('|'+BODIES[ident] if ident in BODIES else '')
                        for ident, (now, scene) in SCENES.items()))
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
