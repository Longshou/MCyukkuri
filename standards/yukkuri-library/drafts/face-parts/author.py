"""Draft faces waiting for the user's choice (preview.py faces takes their ids like any face).

ART holds the new parts on the standard grids (tools/face_palette.py keys), FACES one recipe per face from part ids: `eye.neutral`
and the like come from expressions/parts/catalog.json, the others from ART. The rules they follow are in EXPRESSION-SYSTEM.md: the
eye keeps the outline of eye.neutral, the mouth and the brows carry the feeling. MARKS are drawn on the head beside the eyes, which
no face slot reaches; in the game they would need a small quad of their own, here preview.py puts them on the still.
A chosen face moves to the standard set, its parts to expressions/parts; what is not chosen is deleted.

    python standards/yukkuri-library/drafts/face-parts/author.py [--check | --pairs PAGE]   # --pairs prints a page's --pair arguments
"""
from pathlib import Path
import argparse, json, sys

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
sys.path.insert(0, str(LIB/'tools'))
from face_palette import PALETTE, draw_grid, encode_part, mirror_lr, read_json  # noqa: E402

# Colours on trial: the shadow under a starved eye, and those of the marks.
TRIAL = dict(PALETTE, **{'5': (176, 138, 108, 255), 'r': (214, 40, 44, 255), 'R': (150, 20, 30, 255), 'x': (70, 132, 176, 255),
                         'y': (140, 200, 226, 255), 'w': (255, 255, 255, 255)})
_ = '...............'
m = '..............'


def grid(width, height, start, *rows):
    return ['.'*width]*start + list(rows) + ['.'*width]*(height-start-len(rows))


def eye(start, *rows): return grid(15, 12, start, *rows)
def mouth(start, *rows): return grid(14, 12, start, *rows)
def drip(start, *rows): return grid(14, 11, start, *rows)   # one row lies two mouth rows lower, one column one mouth column further right


# Part id -> rows. Both eyes take the same rows; a tear is mirrored for the right side. `<mouth>_fanged` and `<effect>_fanged` are what
# a predator gets instead (an open mouth without one gets the exporter's fangs).
ART = {
    # A flat lid with the iris turned aside, glint kept: sizing somebody up.
    'eye.side_lidded': eye(4, '..AAAAAAAAAA...', '...ABBCCCCCA...', '...ABBCBBCCA...', '...ABBCBCCCA...', '....ABCCCCA....', '.....EEEEA.....',
                           '......AAA......'),
    # Looking up from below with a small glint and the white showing under the iris: asking, not admiring.
    'eye.up_small': eye(2, '......AAA......', '.....ACBBA.....', '....ACCBBCA....', '...ACCCCCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...',
                        '...ABCCCCCBA...', '....ABEEEBA....', '.....BBBBB.....', '......AAA......'),
    # The standard eye without any glint: it looks and sees nothing else.
    'eye.fixed_stare': eye(2, '......AAA......', '.....ACCCA.....', '....ACCCCCA....', '...ACCCCCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...',
                           '...ACCEEECCA...', '....AEEEEEA....', '.....EFFFE.....', '......AAA......'),
    # The standard eye, the glint down to one pixel.
    'eye.faint_glint': eye(2, '......AAA......', '.....ACCCA.....', '....ACBCCCA....', '...ACCCCCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...',
                           '...ACCCCCCCA...', '....ACCCCDA....', '.....EEEEA.....', '......AAA......'),
    # Lips pushed out, a small 3 lying open to the side; the other one turned away to one side.
    'mouth.pout_three': mouth(3, '......WWW.....', '.....W........', '......WW......', '.....W........', '......WWW.....'),
    'mouth.pout_aside': mouth(4, '...WWW........', '..W...W.......', '......W.......'),
    # "Eh?": a small open triangle; lips just apart.
    'mouth.eh': mouth(3, '......WW......', '.....WMMW.....', '....WMMMMW....', '....WWWWWW....'),
    'mouth.apart': mouth(4, '......WW......', '.....WSSW.....', '......WW......'),
    'mouth.wah': mouth(2, '.....AAAA.....', '....AMMMMA....', '...AMMMMMMA...', '...AMTTTTMA...', '...AATTTTAA...', '.....AAAA.....'),
    'mouth.tiny_flat': mouth(5, '......WWW.....'),
    # Smiles that are only lifted corners.
    'mouth.stiff_smile': mouth(4, '..W........W..', '..WWWWWWWWWW..'),
    'mouth.stiff_open_smile': mouth(3, '..W........W..', '..WWWWWWWWWW..', '...WMMMMMMW...', '....WWWWWW....'),
    'mouth.wavy_smile': mouth(3, '...W......W...', '...W.WW...W...', '....W..WWW....'),
    'mouth.teeth_smile': mouth(3, '...WWWWWWWW...', '..WBBBBBBBBW..', '..WBBBBBBBBW..', '...WWWWWWWW...'),
    'mouth.teeth_smile_fanged': mouth(3, '...WWWWWWWW...', '..WBBBBBBBBW..', '..WBBBBBBBBW..', '...BWWWWWWB...', '...B......B...'),
    'mouth.gag': mouth(3, '.....AAAA.....', '....AMMMMA....', '....AMMMMA....', '....AMAAMA....'),
    # Drool: it wells up on the tongue, breaks the lip and hangs from there, in the colours of the tears.
    'mouth.slack_wet': mouth(3, '.....AAAA.....', '....AMMMMA....', '....AMTTMA....', '....ATTTUA....', '.....AAAUO....'),
    'mouth.slack_wet_fanged': mouth(3, '.....AAAA.....', '....ABMMBA....', '....AMTTMA....', '....ATTTUA....', '.....AAAUO....'),
    'mouth.oval_wet': mouth(2, '...AAAAAAA....', '...AMMMMMMA...', '..AMMMMMMMMA..', '..AMTTTTTTMA..', '..AMTTTTTTA...', '...ATTTTUTA...',
                            '....AAAAUA....'),
    'mouth.oval_wet_fanged': mouth(3, '....WWWWWW....', '...WBBMMBBW...', '...WBMMMMBW...', '...WMTTTTMW...', '....WTTTUW....', '.....WWWUO....'),
    'effect.drop': drip(5, '......OUO.....', '......OUO.....', '......OBO.....', '.......O......'),
    'effect.thread': drip(5, '.......U......', '.......U......', '.......O......', '......OUO.....', '......OBO.....', '.......O......'),
    'effect.drop_oval': drip(7, '......OUO.....', '......OUO.....', '......OBO.....', '.......O......'),
    'effect.drop_oval_fanged': drip(7, '......OUO.....', '......OUO.....', '......OBO.....', '.......O......'),
    'mouth.sleep_wet': mouth(3, '.....WWWW.....', '....WSSSSW....', '....WSSSSW....', '....WSSSUW....', '.....WWWUO....'),
    'mouth.sleep_wet_fanged': mouth(3, '.....WWWW.....', '....WBSSBW....', '....WSSSSW....', '....WSSSUW....', '.....WWWUO....'),
    # The other way: a thin line from the corner of the mouth, one drop at its end.
    'effect.corner': drip(4, '..........U...', '..........U...', '..........O...', '.........OUO..', '.........OBO..', '..........O...'),
    'effect.corner_fanged': drip(5, '.........U....', '.........U....', '........OUO...', '........OBO...', '.........O....'),
    # A predator's fangs, two or three pixels each in a mouth that is wide open; a mouth that is only a small round has none (its one odd
    # pixel keeps the exporter from giving it any).
    'mouth.frown_open_wide_fanged': mouth(3, '.....AAAA.....', '...AAMMMMAA...', '..ABBMMMMBBA..', '..ABMAAAAMBA..', '..AAA....AAA..'),
    'mouth.grin_wide_fanged': mouth(3, '..AA......AA..', '..AMAAAAAAMA..', '..ABBMMMMBBA..', '...ABTTTTBA...', '....AAAAAA....'),
    'mouth.yell_fanged': mouth(2, '.....AAAA.....', '....ABMMBA....', '....ABMMBA....', '...AMMTTMMA...', '...AMTTTTMA...', '....AAAAAA....'),
    'mouth.snarl_fanged': mouth(3, '....AAAAAAA...', '...ABBMMMBBA..', '..AMBAAAAABA..', '..AAA.....A...'),
    'mouth.small_o_pink_fanged': mouth(3, '......WWW.....', '.....WSSSW....', '....WSSSSSW...', '....WSSTSSW...', '.....WSSSW....', '......WWW.....'),
    # Shadows under eyes that have not slept or eaten.
    'tear.shadow': grid(15, 16, 6, '...5.......5...', '....5555555....'),
}
# Mark -> (rows as seen on the viewer's side it stands on, side, columns outwards from the outer corner of the eye, rows upwards from its top).
MARKS = {
    'vein': (['...rr...rr...', '...rr...rr...', '...rR...Rr...', 'rrrrR...Rrrrr', 'rrRR.....RRrr', '.............', '.............', 'rrRR.....RRrr',
              'rrrrR...Rrrrr', '...rR...Rr...', '...rr...rr...', '...rr...rr...'], 'right', -5, 1),
    'sweat': (['...x...', '...x...', '..xyx..', '..xyx..', '.xyyyx.', '.xwyyx.', 'xwwyyyx', 'xwwyyyx', 'xwyyyyx', '.xyyyx.', '..xxx..'], 'left', 1, -6),
    'spray': (['.xxx.........', 'xwyyx........', 'xyyyyx..xxx..', '.xyyyx.xwyyx.', '..xxx..xyyyyx', '........xyyyx', 'xxxx.....xxx.', 'xwyyxx.......',
               '.xyyyyx......', '..xxxx.......'], 'left', 5, 3),
}
# Pairs of parts that differ from side to side.
PAIRS = {'brow.one_up': ('brow.worry_calm', 'brow.perked')}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect[, mark])
FACES = {
    # third round of simple redraws
    'pout_kiss': ('噘着嘴', '嘴往前撅成一个小“3”，眉毛压低。', 'neutral', 'angry_strong', 'normal', 'none', 'pout_three', 'none'),
    'pout_aside': ('扭开眼噘嘴', '眼睛和嘴都扭到一边，脸憋红了，不看你。', 'peek', 'angry_strong', 'flush', 'none', 'pout_aside', 'none'),
    'eh': ('诶？', '眼睛往旁边找，张着三角小嘴“诶？”。', 'peek', 'one_up', 'normal', 'none', 'eh', 'none'),
    'counting_again': ('愣一下', '愣在那里，嘴只张开一点点，心里又数了一遍。', 'neutral', 'one_up', 'normal', 'none', 'apart', 'none'),
    'toppling': ('白眼“哇——”', '换成白眼，嘴改成圆张口，和现在的方嘴尖叫分开。', 'blank', 'worry_tall_calm', 'normal', 'none', 'wah', 'none'),
    # on guard after a fright
    'wary_sweat': ('冒着冷汗盯人', '脸上没了血色，冒一滴冷汗，斜眼盯住，大气不敢出：“你别过来。”', 'peek', 'knit_calm', 'none', 'none', 'tiny_flat', 'none', 'sweat'),
    'wary_squint': ('眯起眼打量', '不怕了，但不信你：眯着眼斜看，嘴抿成一条线。', 'side_lidded', 'angry_strong', 'normal', 'none', 'flat_mid', 'none'),
    'wary_turned': ('侧着身子回头盯', '身子已经转开随时要跑，眼睛还留在你身上。靠动作来说，脸上不加东西。', 'peek', 'knit_calm', 'none', 'none', 'tiny_pout', 'none'),
    # ingratiating
    'fawn_stiff': ('眯眼干笑', '眼睛笑着，嘴角是硬提起来的，太阳穴挂一滴汗：“嘿、嘿嘿……”', 'happy', 'worry_calm', 'flush', 'none', 'stiff_smile', 'none', 'sweat'),
    'fawn_aside': ('嘴在笑，眼睛躲', '嘴上陪着笑，眼睛不敢看你。', 'peek', 'worry_calm', 'flush', 'none', 'stiff_open_smile', 'none', 'sweat'),
    'fawn_teeth': ('咬着牙傻笑', '不知道怎么办，咬着牙咧开嘴，越笑越尴尬。', 'happy', 'worry_calm', 'flush', 'none', 'teeth_smile', 'none', 'sweat'),
    'fawn_begging': ('从下往上看着笑', '亮点缩小，露出下眼白，嘴角发颤：讨好里带着求你。', 'up_small', 'worry_calm', 'flush', 'none', 'wavy_smile', 'none'),
    # disgusted yet drawn
    'drawn_recoil': ('恶心地闭眼', '', 'squeeze', 'worry_calm', 'pallor', 'none', 'gag', 'none'),
    'drawn_peek': ('又偷看', '', 'peek', 'knit_calm', 'pallor', 'none', 'slack_wet', 'drop'),
    'drawn_turned': ('身子扭开，眼睛没走', '身子嫌恶地转开了，眼睛还盯着，口水也流下来。', 'peek', 'knit_calm', 'pallor', 'none', 'slack_wet', 'drop'),
    'drawn_frown': ('皱着眉还是馋', '半垂着眼嫌弃地看着它，嘴却管不住。', 'lidded_narrow', 'knit_calm', 'pallor', 'none', 'slack_wet', 'drop'),
    # starved and staring
    'starved_fixed': ('眼睛发直', '眼睛里一点亮光也没有，叫它也听不见，口水拉成一条线。', 'fixed_stare', 'worry_tall_calm', 'none', 'none', 'slack_wet', 'thread'),
    'starved_worn': ('饿得没精神', '眼睛下面发黑，只剩一点点亮光，嘴合不上。', 'faint_glint', 'worry_tall_calm', 'none', 'shadow', 'slack_wet', 'drop'),
    'starved_white': ('饿翻了白眼', '最重的一档：翻着白眼，脸发青，快要晕过去。', 'blank', 'worry_tall_calm', 'pallor', 'none', 'slack_wet', 'thread'),
    # marks on the head, on faces the user knows
    'mark_vein': ('太阳穴爆青筋', '画在眼角斜上方，压在头发外面，跟着生气的脸一起在。', 'neutral', 'angry_strong', 'normal', 'none', 'open_scowl', 'none', 'vein'),
    'mark_sweat': ('太阳穴一滴汗', '尴尬、心虚、硬撑的时候挂着，表情没过去它就不走。', 'happy', 'worry_calm', 'normal', 'none', 'closed_smile', 'none', 'sweat'),
    'mark_spray': ('甩出几滴汗', '手忙脚乱、慌张的那一下，几滴汗往外飞。', 'blank', 'worry_tall_calm', 'normal', 'none', 'wah', 'none', 'spray'),
    'drool_joined': ('从舌头上漫下来', '从嘴里漫过嘴唇再挂下来，用眼泪那种蓝。', 'neutral', 'soft_calm', 'normal', 'none', 'oval_wet', 'drop_oval'),
    'drool_corner': ('嘴角一道细线', '从嘴角拉一道细线，末尾一滴，也是眼泪那种蓝。', 'neutral', 'soft_calm', 'normal', 'none', 'open_oval_wide', 'corner'),
    'drool_asleep': ('睡着时也一样', '小嘴同样从嘴里漫出来。', 'sleep', 'soft_calm', 'normal', 'none', 'sleep_wet', 'drop'),
    # a predator's fangs
    'fang_snarl': ('怒目低吼', '牙露足三格，匪帮的狠脸才有分量。', 'snarl', 'angry_strong', 'normal', 'none', 'snarl', 'none'),
    'fang_shout': ('吓一跳又火大', '每颗牙两格。', 'neutral', 'angry_tall_strong', 'normal', 'none', 'yell', 'none'),
    'fang_gloat': ('得意忘形', '每颗牙三格。', 'smug_lidded', 'perked', 'happy', 'none', 'grin_wide', 'none'),
    'fang_horrified': ('惊惧', '每颗牙三格。', 'horrified', 'worry_calm', 'normal', 'sheen', 'frown_open_wide', 'none'),
    'fang_none': ('小圆嘴不画牙', '嘴只张开一个小圆，不画牙，嘴里干净。', 'neutral', 'worry_calm', 'normal', 'none', 'small_o_pink', 'none'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'r3': [
        ('噘嘴赌气', '抢床输了、不给它吃，不服气，噘着嘴生闷气。小脾气，不是真发火。', 'down_angry', ['pout_kiss', 'pout_aside']),
        ('咦，人呢', '回头数孩子，发现少了一个：还没着急，只是对不上数。', 'look_down', ['eh', 'counting_again']),
        ('站不稳了', '相扑被顶得往后仰、快要倒的那半秒。只出现一下。', 'surprise', ['toppling']),
    ],
    'complex': [
        ('惊后戒备', '刚受过惊，知道人还在附近：没跑，也不敢靠近。', 'confused_small', ['wary_sweat', 'wary_squint', 'wary_turned@-40']),
        ('赔笑讨好', '想跟人讨口吃的，又怕人生气：心里局促，脸上硬挤出笑。', 'teary', ['fawn_stiff', 'fawn_aside', 'fawn_teeth', 'fawn_begging']),
        ('嫌臭又移不开眼', '饿着肚子碰上同类的遗体：恶心，可是真的饿。', 'bad_taste_small', ['drawn_recoil>drawn_peek', 'drawn_turned@-40', 'drawn_frown']),
        ('饿得眼发直', '饿到极点，盯着吃的什么都听不进去。比嘴馋重得多。', 'open_drool', ['starved_fixed', 'starved_worn', 'starved_white']),
    ],
    'marks': [
        ('生气', '现在：头顶冒一个怒气符号，两秒就没。', 'angry+anger', ['mark_vein']),
        ('尴尬、心虚', '现在：头顶冒一滴冷汗，两秒就没。', 'closed_smile+sweat', ['mark_sweat']),
        ('慌张', '现在：头顶也是同一滴冷汗，和尴尬分不开。', 'surprise+sweat', ['mark_spray']),
    ],
    'drool': [
        ('睁眼流口水', '现在：近白的一条挂在嘴角外面，和牙同色，和嘴没接上。', 'open_drool', ['drool_joined', 'drool_corner']),
        ('睡着流口水', '现在：同一条口水，小嘴更接不上。', 'sleep', ['drool_asleep']),
        ('牙露清楚：怒目低吼', '现在每边只有一格白点，两三米外看不见。', 'snarl', ['fang_snarl'], 'remilia'),
        ('牙露清楚：吓一跳又火大', '同样每边一格。', 'indignant_start', ['fang_shout'], 'remilia'),
        ('牙露清楚：得意忘形', '同样每边一格。', 'gloating', ['fang_gloat'], 'remilia'),
        ('牙露清楚：惊惧', '同样每边一格。', 'horrified', ['fang_horrified'], 'remilia'),
        ('小圆嘴的牙', '困惑、低头、好奇、睡觉这些小圆嘴，现在两格白点像沾了东西。', 'confused', ['fang_none'], 'remilia'),
    ],
}


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in ART.items():
        image = draw_grid(rows, TRIAL)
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

    for ident, (label, about, *names, mark) in ((k, (*v, None) if len(v) == 8 else v) for k, v in FACES.items()):
        slots = {slot: f'{slot}.{name}' for slot, name in zip(('eye', 'brow', 'blush', 'tear', 'mouth', 'effect'), names)}
        parts = {f'face_{slot}_{side}': part(slots[slot], side[0]) for slot in ('eye', 'brow', 'blush', 'tear') for side in ('left', 'right')}
        parts |= dict(face_mouth=part(slots['mouth']), face_effect_mouth=part(slots['effect']))
        fanged = {key: part(slots[slot]+'_fanged') for key, slot in (('face_mouth', 'mouth'), ('face_effect_mouth', 'effect')) if slots[slot]+'_fanged' in ART}
        preset = dict(id=ident, label=label, about=about, recipe=dict(source='drafts/face-parts/author.py', **slots), parts=parts,
                      predator_parts=fanged, open_mouth=opens(slots['mouth']), status='draft', origin='project design')
        if mark:
            rows, side, out, up = MARKS[mark]
            preset['mark'] = dict(rows=rows, side=side, out=out, up=up, colors={c: TRIAL[c][:3] for row in rows for c in row if c != '.'})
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
