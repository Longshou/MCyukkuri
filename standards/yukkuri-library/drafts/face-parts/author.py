"""Draft faces waiting for the user's choice (preview.py faces takes their ids like any face).

ART holds the new parts on the standard grids (tools/face_palette.py keys), FACES one recipe per face from part ids: `eye.neutral`
and the like come from expressions/parts/catalog.json, the others from ART. Eyes are cut from the neutral eye, so that a draft can
follow any present face. A chosen face moves to the standard set, its parts to expressions/parts; what is not chosen is deleted.

    python standards/yukkuri-library/drafts/face-parts/author.py [--check | --pairs]   # --pairs prints the page's --pair arguments
"""
from pathlib import Path
import argparse, json, sys

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
sys.path.insert(0, str(LIB/'tools'))
from face_palette import draw_grid, encode_part, mirror_lr, read_json  # noqa: E402

_ = '...............'
m = '..............'
# Part id -> rows. Both eyes take the same rows; what ends in _l, and a tear, is mirrored for the right side.
ART = {
    # --- eyes, 15x12, on the outline of eye.neutral ---
    # On guard, passed by the user on 12-17 (face-batch-redo4.1).
    'eye.wary_alert': [_, _, '.....AAAAA.....', '....ABBBBBA....', '...ABCCCCCBA...', '...ABCBCCCBA...', '...ABCBCCCBA...',
                       '...ABCCCCCBA...', '...ABCCCCCBA...', '...ABCCCDCBA...', '....ABEEEBA....', '.....AAAAA.....'],
    # The iris turned up, the white showing below: towards a sound, or a person who stands high above it.
    'eye.look_up': [_, _, '......AAA......', '.....ACCCA.....', '....ACBBCCA....', '...ACCBBCCCA...', '...ACCCCCCCA...',
                    '...ACCCCCCCA...', '...ABCCCCCBA...', '....ABEEEBA....', '.....BBBBB.....', '......AAA......'],
    # A level lid across the iris and no glint: looked at like a thing.
    'eye.cold_lid': [_, _, _, _, '..AAAAAAAAAAA..', '...ABCCCCCBA...', '...ABCCCCCBA...', '...ABCCCCCBA...', '....ABCCCBA....',
                     '.....BBBBB.....', '......AAA......', _],
    # The neutral eye at its full height under a steep lid: anger one can see where the fringe hides the brows.
    'eye.flare_l': [_, _, '..AA...........', '...AAAA........', '...ABBBAA......', '...ABBCCCAA....', '...ABCBCCCCA...',
                    '...ABCBCCCCA...', '...ABCCCCCCA...', '....ABCCCDA....', '.....AEEEA.....', '......AAA......'],
    # The same lid, the iris shrunk with fright.
    'eye.flare_small_l': [_, _, '..AA...........', '...AAAA........', '...ABBBAA......', '...ABBBBBAA....', '...ABBBCCBBA...',
                          '...ABBCCCBBA...', '...ABBCCCBBA...', '....ABBBBBA....', '.....ABBBA.....', '......AAA......'],
    # Both irises low and to one side under a level lid (not mirrored).
    'eye.sulk_aside': [_, _, _, _, '..AAAAAAAAAAA..', '...ABBBBBBBA...', '...ACCCBBBBA...', '...ACBCCBBBA...', '...ACCCCBBBA...',
                       '....ACCCBBA....', '.....AEEAA.....', '......AAA......'],
    # Lid half down over a pale iris without a glint: awake, but nobody at home yet.
    'eye.bleary': [_, _, _, '....AAAAAAA....', '..AAAAAAAAAAA..', '...ABFFFFFBA...', '...ABFCCCFBA...', '...ABFCCCFBA...', '....ABFFFBA....',
                   '.....AAAAA.....', _, _],
    # Iris up and off to one side (not mirrored): the head is still, the eyes go where a sound may come from.
    'eye.listen': [_, _, '......AAA......', '.....ABCCA.....', '....ABBCCCA....', '...ABBCBCCCA...', '...ABBCCCCCA...',
                   '...ABBCCCCCA...', '...ABBBCCCBA...', '....ABEEEBA....', '.....BBBBB.....', '......AAA......'],
    # The round eye wide open, the iris shrunk: it has just understood.
    'eye.shrunk': [_, _, '......AAA......', '.....ABBBA.....', '....ABBBBBA....', '...ABBBBBBBA...', '...ABBCCCBBA...',
                   '...ABBCCCBBA...', '...ABBCCCBBA...', '....ABBBBBA....', '.....ABBBA.....', '......AAA......'],
    # The steep lid of anger sunk half over the eye.
    'eye.worn_glare_l': [_, _, _, _, '..AAA..........', '...AAAAAA......', '...ABBCCAAAA...', '...ABBCCCCCA...', '...ABBCCCCBA...',
                         '....ABEEEBA....', '.....AAAAA.....', _],
    # --- mouths, 14x12 ---
    'mouth.pout_lip': [m, m, m, '.....WWWW.....', '...WW....WW...', '..W........W..', '.....WWWW.....', m, m, m, m, m],
    'mouth.clench': [m, m, m, '..W........W..', '...WWWWWWWW...', '..W........W..', m, m, m, m, m, m],
    'mouth.tremble': [m, m, m, m, '....WW..WW....', '..WW..WW..WW..', m, m, m, m, m, m],
    'mouth.roar': [m, m, '....AAAAAA....', '..AAMMMMMMAA..', '..AMMMMMMMMA..', '..AMMTTTTMMA..', '..AMTTTTTTMA..',
                   '..AAAAAAAAAA..', m, m, m, m],
    'mouth.shout': [m, m, '....AAAAAA....', '....AMMMMA....', '....AMMMMA....', '...AMMMMMMA...', '...AMTTTTMA...', '...AAAAAAAA...',
                    m, m, m, m],
    'mouth.grin_wide': [m, m, m, '..AA......AA..', '..AMAAAAAAMA..', '..AMMMMMMMMA..', '...AMTTTTMA...', '....AAAAAA....',
                        m, m, m, m],
    'mouth.forced_smile': [m, m, m, m, '..W........W..', '...WWWWWWWW...', m, m, m, m, m, m],
    'mouth.stagger': [m, m, m, '....AA..AA....', '...AMMAAMMA...', '...AMMMMMMA...', '...AMTTTTMA...', '....AAAAAA....',
                      m, m, m, m],
    'mouth.pant_weary': [m, m, m, '.....AAAA.....', '...AAMMMMAA...', '...AMMMMMMA...', '...AMTTTTMA...', '....AAAAAA....',
                         m, m, m, m],
    # Two small beads outside the lower outer corners, passed by the user on 12-17 (face-batch-redo2.1).
    'tear.outer_bead': [_, _, _, '...BU..........', '..OUO..........', '...O...........', _, _, _, _, _, _, _, _, _, _],
}
# Pairs of parts that differ from side to side.
PAIRS = {
    'eye.one_open': ('eye.half_awake', 'eye.bleary'),
    'eye.one_shut': ('eye.squeeze', 'eye.look_up'),
    'eye.wild': ('eye.wary_alert', 'eye.squeeze'),
    'eye.one_recoiling': ('eye.squeeze', 'eye.peek'),
    'eye.wink': ('eye.happy', 'eye.neutral'),
}
FEARLESS = 'brow.angry_strong'
# id: (label, eye, brow, blush, tear, mouth, effect)
FACES = {
    # anger
    'indignant_start': ('吓一跳又火大', 'eye.flare', 'brow.angry_tall_strong', 'normal', 'none', 'mouth.shout', 'none'),
    'sulky_loser': ('输了憋着气', 'eye.sulk_aside', 'brow.pinched_calm', 'normal', 'none', 'mouth.pout_lip', 'none'),
    'humiliated': ('又气又羞快哭了', 'eye.sulk_aside', FEARLESS, 'flush', 'sheen', 'mouth.tremble', 'none'),
    'cold_look': ('冷眼看着', 'eye.cold_lid', 'brow.pinched_calm', 'normal', 'none', 'mouth.flat_short', 'none'),
    'guard_roar': ('护亲怒吼', 'eye.snarl', FEARLESS, 'flush', 'none', 'mouth.roar', 'none'),
    'guard_tremble': ('含泪也不退', 'eye.flare', FEARLESS, 'normal', 'sheen', 'mouth.clench', 'none'),
    'bluster': ('嘴硬心虚', 'eye.flare_small', FEARLESS, 'normal', 'none', 'mouth.tremble', 'none'),
    'mock_anger': ('假装生气', 'eye.happy', FEARLESS, 'happy', 'none', 'mouth.puff', 'none'),
    'worn_anger': ('气得没力气了', 'eye.worn_glare', FEARLESS, 'normal', 'none', 'mouth.pant_weary', 'none'),
    # woken by a blow
    'dazed_one_eye': ('打懵了睁一只眼', 'eye.one_open', 'brow.worry_calm', 'normal', 'none', 'mouth.small_slack_open', 'none'),
    'dazed_blink': ('睡眼发懵', 'eye.bleary', 'brow.worry_calm', 'normal', 'none', 'mouth.small_slack_open', 'none'),
    # search and reunion
    'first_unease': ('咦，人呢', 'eye.peek', 'brow.worry_calm', 'normal', 'none', 'mouth.flat_short', 'none'),
    'listening': ('停下细听', 'eye.listen', 'brow.worry_calm', 'normal', 'none', 'mouth.tiny_pout', 'none'),
    'dread_for': ('怕它出事', 'eye.wary_alert', 'brow.worry_tall_calm', 'normal', 'none', 'mouth.frown_open_small', 'none'),
    'holding_tears': ('憋住眼泪', 'eye.look_up', 'brow.worry_strong', 'normal', 'sheen', 'mouth.tremble', 'none'),
    'found_relief': ('眉头还皱着就笑了', 'eye.downcast', 'brow.worry_calm', 'happy', 'none', 'mouth.parted_smile', 'none'),
    'relief_scold': ('松了气才数落', 'eye.flare', 'brow.pinched_calm', 'normal', 'pool', 'mouth.open_scowl', 'none'),
    # contest
    'strain': ('咬牙使劲顶', 'eye.snarl', FEARLESS, 'flush', 'none', 'mouth.clench', 'none'),
    'off_balance': ('站不稳了', 'eye.wild', 'brow.worry_tall_calm', 'normal', 'none', 'mouth.stagger', 'none'),
    'dismayed': ('傻眼了', 'eye.shrunk', 'brow.worry_tall_calm', 'none', 'none', 'mouth.waver', 'none'),
    'good_loser': ('输得服气', 'eye.wink', 'brow.worry_calm', 'flush', 'none', 'mouth.forced_smile', 'none'),
    'gloating': ('得意忘形', 'eye.smug_lidded', 'brow.perked', 'happy', 'none', 'mouth.grin_wide', 'none'),
    # people
    'look_up_curious': ('抬头打量人', 'eye.look_up', 'brow.perked', 'normal', 'none', 'mouth.small_o_pink', 'none'),
    'ingratiating': ('赔笑讨好', 'eye.look_up', 'brow.worry_calm', 'happy', 'none', 'mouth.forced_smile', 'none'),
    'hurt_plea': ('重伤求饶', 'eye.one_shut', 'brow.worry_strong', 'normal', 'pool', 'mouth.frown_open_small', 'none'),
    # corpse eater
    'drawn_disgust': ('嫌臭又移不开眼', 'eye.one_recoiling', 'brow.knit_calm', 'normal', 'none', 'mouth.waver', 'drool_slim'),
    'corpse_craving': ('饿得眼发直', 'eye.wary_alert', 'brow.worry_tall_calm', 'none', 'none', 'mouth.open_oval_wide', 'drool_open'),
    'shame_eating': ('含着肉没脸见人', 'eye.downcast', 'brow.worry_calm', 'flush', 'sheen', 'mouth.cheek_stuffed', 'none'),
    # passed by the user on 12-17, never used since
    'wary': ('惊后戒备', 'eye.wary_alert', 'brow.pinched_calm', 'normal', 'none', 'mouth.pursed', 'none'),
    'disappointed': ('泄气', 'eye.downcast', 'brow.relaxed_calm', 'normal', 'none', 'mouth.mild_frown', 'none'),
    'lonely': ('落寞', 'eye.side_glance_soft', 'brow.worry_calm', 'normal', 'outer_bead', 'mouth.flat_short', 'none'),
}
# id: (face shown at that moment now, the scene it is meant for). The order is that of FACES and of the page.
SCENES = {
    'indignant_start': ('angry', '正忙自己的事，冷不丁挨了一下：先是一惊，火气马上窜上来，瞪过去吼“干什么！”'),
    'sulky_loser': ('down_angry', '抢床、相扑输了又不服气：扭开眼不看赢家，嘴一噘，自己到旁边憋着'),
    'humiliated': ('teary', '没了帽子被一圈同伴笑话，或者当着大家的面输了：又气又臊，不敢看人，眼泪快忍不住'),
    'cold_look': ('angry', '看见长霉的、丢了帽子的同类：打心里看不起，不骂也不赶，就那么冷冷看着'),
    'guard_roar': ('puff_open', '有人伸手打它的伴侣、怀孕的母油或者孩子：胆大的冲到前面，张大嘴吼着不让靠近'),
    'guard_tremble': ('puff_teary', '同样是护家人，但它自己也怕：含着泪、咬着牙，还是挡在前面不退'),
    'bluster': ('angry', '守粮的对着人放狠话，其实心里发虚：眼睛瞪得老大，眼珠却缩小了，嘴唇发颤'),
    'mock_anger': ('smug', '跟要好的同伴相扑，开场装凶吓唬对方：鼓着嘴，眼睛却在笑'),
    'worn_anger': ('teary_pant', '追了小偷好几圈，喘得张着嘴，眼皮都抬不动了，还不肯消气'),
    'dazed_one_eye': ('angry', '睡着觉被人打了一下：一只眼还没睁开，张着嘴，根本不知道出了什么事'),
    'dazed_blink': ('confused_small', '被旁边的动静吵醒：两只眼都只睁开一半，呆呆的，还没回过神'),
    'first_unease': ('look_down', '回头数孩子，发现少了一个：眼睛往旁边找，还没真着急，只是“咦，人呢？”'),
    'listening': ('concerned', '找孩子时喊了一声，停下来不动，眼睛转向一边，听有没有回应'),
    'dread_for': ('anxious_wait', '天黑了还没找到，附近又有捕食种：越想越怕孩子出事，但还没哭'),
    'holding_tears': ('teary', '找了很久，想哭又觉得不能哭：抬着眼、抿着发抖的嘴，把眼泪憋住'),
    'found_relief': ('teary_smile', '走丢没多久就找到了：看着脚边的孩子，一下子松开笑了，不哭'),
    'relief_scold': ('teary_frown', '找了好久总算见到孩子，确认没事以后火气才上来：含着泪骂它乱跑'),
    'strain': ('pursed', '相扑、抢床时两边脸贴脸顶着：瞪眼咬牙，憋红了脸使劲'),
    'off_balance': ('angry', '相扑、抢床时被顶得连退几步、快站不稳的那一下：一只眼瞪大，一只眼挤住，“哇哇哇”'),
    'dismayed': ('surprise', '最后一下被推出圈，或者眼看着位子被抢走：愣在那里，还不敢相信自己输了'),
    'good_loser': ('ashamed', '跟要好的同伴相扑输了：不恼，红着脸眯起一只眼笑着认输'),
    'gloating': ('smug', '赢了还要炫耀：半眯着眼咧开嘴，冲输的那只显摆'),
    'look_up_curious': ('surprise', '胆大又不怕人的，看见人走近：抬头张着小嘴，好奇地打量'),
    'ingratiating': ('teary', '想跟人讨口吃的，又怕人生气：不哭，抬眼看着人，硬挤出笑讨好'),
    'hurt_plea': ('impact_teary', '被人打成重伤，撑不住了：一只眼肿得睁不开，抬头哭着求饶'),
    'drawn_disgust': ('bad_taste_small', '饿着肚子碰上同类的遗体：闻着恶心，挤住一只眼，另一只却移不开，口水也流下来了'),
    'corpse_craving': ('squeezed_frown', '饿到极点，盯着遗体眼睛发直、脸发白，嘴已经张开，什么都听不进去了'),
    'shame_eating': ('teary', '真的吃下去了：嘴里含着肉，红着脸低着头，含泪不敢看人'),
    'wary': ('confused_small', '（你 12-17 通过过）刚受过惊，或知道人就在附近：没有逃，睁大眼盯着动静，抿着嘴提防'),
    'disappointed': ('teary', '（你 12-17 通过过）比输了、没找到吃的：垂下眼泄了气，没到要哭的程度'),
    'lonely': ('blank_frown', '（你 12-17 通过过）家人走了或死了，过了哭的时候，一个人没精打采地待着叹气'),
}
# New mouths that show the inside: predators get their fangs in them.
OPEN = ('mouth.roar', 'mouth.shout', 'mouth.grin_wide', 'mouth.stagger', 'mouth.pant_weary')


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in ART.items():
        image = draw_grid(rows)
        for side, im in (('l', image), ('r', mirror_lr(image) if ident.startswith('tear.') or ident.endswith('_l') else image)):
            name, data = encode_part(im)
            path = 'drafts/face-parts/parts/'+Path(name).name
            files[LIB/path] = data
            tiles[ident.removesuffix('_l'), side] = path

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
        print('\n'.join(f'{FACES[ident][0]} / {scene}|idle|{now}|{ident}' for ident, (now, scene) in SCENES.items()))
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
