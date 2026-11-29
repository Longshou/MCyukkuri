"""Social-feeling faces: sneer, envy, hmph and ashamed, drawn or assembled on the standard part grid.

Project design. The library had no face for looking down on someone, for coveting what another has, for turning the
nose up, or for shame, so those beats borrowed angry, teary, neutral or a smile:

sneer    lidded eyes sitting on the pupil (the sukkiri_smug eyes), the smug brows and a lopsided smirk; no flush.
envy     both eyes cut sideways under a flat, half-lowered lid (the white shows on one side), the smug brows knit over
         them and a small sulking frown.
hmph     eyes shut in a firm downward curve, the smug brows and a flat turned-down mouth: the nose turned up.
ashamed  eyes looking away and down in the standard eye style, the worried teary brows, the hatched flush and the
         wavering cold mouth.

Parts are written as expressions/parts/<sha20>.png and registered in expressions/parts/index.json, like the other
tools. Registration in the standard set (index.json, provenance) is done once by hand.

    python standards/yukkuri-library/tools/author_feeling_faces.py [--check]
"""
from pathlib import Path
import argparse, hashlib, json
from PIL import Image
from author_sukkiri_faces import LIB, PALETTE as BASE_PALETTE, encode, read, std

PALETTE = {
    **BASE_PALETTE,
    # Frost / cold-stiff palette (R5 frozen face): frost rime white, glacial ice blue, deep chilled slate outline/lips, pale cheek chill.
    'W': (242, 250, 255, 255),
    'I': (176, 224, 248, 255),
    'Q': (128, 178, 224, 255),
    'P': (78, 108, 156, 255),
    'D': (44, 54, 82, 255),
    'R': (166, 208, 240, 175),
}


def draw(rows):
    im = Image.new('RGBA', (len(rows[0]), len(rows)))
    for y, row in enumerate(rows):
        for x, key in enumerate(row):
            if key != '.':
                im.putpixel((x, y), PALETTE[key])
    return im

ART = {
    # Side glance: a flat half-lowered lid, the white on one side and the iris pushed to the other. Not mirrored: both
    # eyes look the same way.
    'eye_side': ['...............', '...............', '...............', '...............', '..AAAAAAAAAAA..',
                 '...ABBBCCCCA...', '...ABBBCBCCA...', '...ABBBCCCCA...', '...ABBBCCCCA...', '....ABBCCCA....',
                 '.....AEEEA.....', '......AAA......'],
    # Shy / ashamed downcast eye: soft rounded 9x10 neutral-style top curve, looking gently downward (no flat glare).
    'eye_shy_down': ['...............', '...............', '.....AAAAA.....', '....ABBBBBA....', '...ABBBBBBBA...',
                     '...ABCCCCCBA...', '...ACBBCCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...', '....ACCCCBA....',
                     '.....AEEEA.....', '......AAA......'],
    # Mildly put-off eye for food distaste: softly lidded upper lid (curved corners, not an angry glare), neutral iris.
    'eye_distaste': ['...............', '...............', '...............', '....AAAAAAA....', '...AABBBBBAA...',
                     '...ABCCCCCBA...', '...ACBBCCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...', '....ACCCCBA....',
                     '.....AEEEA.....', '......AAA......'],
    # Shut in a firm downward curve, the corners turned up.
    'eye_shut': ['...............', '...............', '...............', '...............', '...............',
                 '...............', '..A.........A..', '..AA.......AA..', '...AAAAAAAAA...', '...............',
                 '...............', '...............'],
    # Lopsided smirk: flat on one side, the other corner pulled up.
    'mouth_smirk': ['..............', '..............', '..............', '..........AA..', '.........AA...',
                    '...A....AA....', '....AAAAA.....', '..............', '..............', '..............',
                    '..............', '..............'],
    # Flat mouth with both corners turned down.
    'mouth_frown': ['..............', '..............', '..............', '.....AAAA.....', '....AA..AA....',
                    '....A....A....', '..............', '..............', '..............', '..............',
                    '..............', '..............'],
    # Small sulking frown.
    'mouth_sulk': ['..............', '..............', '..............', '......AA......', '.....AAAA.....',
                   '....AA..AA....', '..............', '..............', '..............', '..............',
                   '..............', '..............'],
    # Small closed horizontal "hmm" line for quiet thinking (no pout, no frown).
    'mouth_hmm': ['..............', '..............', '..............', '..............', '....AAAAAA....',
                  '..............', '..............', '..............', '..............', '..............',
                  '..............', '..............'],
    # Soft small bashful smile for shy peek.
    'mouth_shy_smile': ['..............', '..............', '..............', '..............', '..............',
                        '....A....A....', '.....AAAA.....', '..............', '..............', '..............',
                        '..............', '..............'],
    # Soft small puckered wavy mouth for spitting out disliked food (no harsh trapezoid).
    'mouth_bleh': ['..............', '..............', '..............', '.....AAAA.....', '....AMTTMA....',
                   '.....AAAA.....', '..............', '..............', '..............', '..............',
                   '..............', '..............'],
    # Gentle tiny downturned mouth for mild distaste after spitting (softer than angry_stare trapezoid).
    'mouth_mild_frown': ['..............', '..............', '..............', '..............', '.....AAAA.....',
                         '....A....A....', '..............', '..............', '..............', '..............',
                         '..............', '..............'],
    # Fierce (凶悍) steep V-brow pressing down inward toward the center bridge (left eye; right is mirrored).
    'brow_fierce_l': ['.AAA.............',
                      '...AAA...........',
                      '.....AAA.........',
                      '.......AAAA......',
                      '..........AAAA...',
                      '.............AAA.'],
    # Fierce (凶悍) slanted glaring eye: taut upper lid dropping inward over a focused dark pupil with sharp glint.
    'eye_fierce_l': ['...............',
                     '...............',
                     '..AAA..........',
                     '..ABAAAA.......',
                     '..ABBCCAAAA....',
                     '..ABCCCCCCCAA..',
                     '...ABCCCBCCCA..',
                     '...ABCCCCCCCA..',
                     '....ABCCCCCA...',
                     '.....AEEEEA....',
                     '......AAAA.....',
                     '...............'],
    # Fierce (凶悍) clenched gritted-teeth snarl, downturned at the corners (tight, not wide-open).
    'mouth_fierce': ['..............',
                     '..............',
                     '..............',
                     '....AAAAAA....',
                     '..AAABBBBAAA..',
                     '..AABBBBBAAA..',
                     '..AA......AA..',
                     '..............',
                     '..............',
                     '..............',
                     '..............',
                     '..............'],
    # Frozen (冻僵) tightly squeezed > < wincing eye with frost-rimmed lashes (5 rows tall -> closed-eye in check_face_fit).
    'eye_frozen_l': ['...............',
                     '...............',
                     '...............',
                     '...............',
                     '...............',
                     '..AAW..........',
                     '....AAAA.......',
                     '.......AAAAW...',
                     '...AAAAAAAAI...',
                     '..AAA..........',
                     '...............',
                     '...............'],
    # Frozen (冻僵) steeply furrowed worried/suffering brow dusted with frost rime, set low enough to clear bangs.
    'brow_frozen_l': ['.............WI..',
                      '............AAA..',
                      '.........WAAA....',
                      '......IAAAA......',
                      '...AAAAA.........',
                      '..AAA............'],
    # Frozen (冻僵) crystalline frost tears welling beneath the squeezed eye with a frozen teardrop caught on the cheek.
    'tear_frozen_l': ['...............',
                      '...............',
                      '...............',
                      '....WW...WW....',
                      '...QIIWWWIIQ...',
                      '...QIIIIIIIQ...',
                      '....QQIIIQQ....',
                      '.....QQ.QQ.....',
                      '.....QI........',
                      '.....QW........',
                      '...............',
                      '...............',
                      '...............',
                      '...............',
                      '...............',
                      '...............'],
    # Frozen (冻僵) tightly clenched, chattering cold-grimace mouth with chilled blue-slate lips and downturned corners.
    'mouth_frozen': ['..............',
                     '..............',
                     '..............',
                     '....DDDDDD....',
                     '...DWIWWWID...',
                     '..PDIQIIQIDP..',
                     '..PDDDDDDDDP..',
                     '..P........P..',
                     '..............',
                     '..............',
                     '..............',
                     '..............'],
    # Frozen (冻僵) pale frost-blue chill tint on cheeks (replaces warm pink blush).
    'blush_frozen': ['..........',
                     '..RRRRRR..',
                     '.RRRRRRRR.',
                     '..RRRRRR..',
                     '..........',
                     '..........'],
}
# Approved parts reused by hash prefix.
STD = dict(smug_eye_l='4e7eae754f', smug_eye_r='8ea6755ac7', smug_brow_l='4a98859cf9', smug_brow_r='87649084e1',
           worry_brow_l='38cbe6444a', worry_brow_r='72256f4d77', flush='cef8e0a1eb', bridge='78921e8cff',
           waver='ef9406d62e', blank='fd1165af5d',
           squeeze_eye_l='3b9c6d8991', squeeze_eye_r='566eded4a7', skew_mouth='5617664e42',
           plain_tear='d114c9609a', normal_blush='83cd598f7e', soft_brow='fbfe0d80b0')
SMUG_BROWS = {'face_brow_left': 'smug_brow_l', 'face_brow_right': 'smug_brow_r'}
# id: (base preset, label, group, slots, note)
FACES = {
    'sneer': ('neutral', '嘲讽', '生气 / 鼓脸',
              {'face_eye_left': 'smug_eye_l', 'face_eye_right': 'smug_eye_r', **SMUG_BROWS, 'face_mouth': 'mouth_smirk'},
              'looking down on someone: lidded eyes on the pupil, smug brows, a lopsided smirk'),
    'envy': ('neutral', '眼红', '生气 / 鼓脸',
             {'face_eye_left': 'eye_side', 'face_eye_right': 'eye_side', **SMUG_BROWS, 'face_mouth': 'mouth_sulk'},
             'coveting what another has: a side glance under a flat lid, knit brows, a small sulking frown'),
    'hmph': ('neutral', '撇嘴不理', '生气 / 鼓脸',
             {'face_eye_left': 'eye_shut', 'face_eye_right': 'eye_shut', **SMUG_BROWS, 'face_mouth': 'mouth_frown'},
             'turning the nose up: eyes shut in a firm curve, smug brows, a flat turned-down mouth'),
    'ashamed': ('look_down', '羞愧', '惊吓 / 困惑',
                {'face_eye_left': 'eye_shy_down', 'face_eye_right': 'eye_shy_down',
                 'face_brow_left': 'worry_brow_l', 'face_brow_right': 'worry_brow_r', 'face_blush_left': 'flush',
                 'face_blush_right': 'flush', 'face_mouth': 'waver', 'face_effect_mouth': 'blank'},
                'shame/shyness: soft downcast eyes, worried brows, deep cheek flush, a wavering mouth'),
    'shy_peek': ('neutral', '害羞偷看', '动作表情',
                 {'face_brow_left': 'soft_brow', 'face_brow_right': 'soft_brow',
                  'face_blush_left': 'flush', 'face_blush_right': 'flush',
                  'face_mouth': 'mouth_shy_smile', 'face_effect_mouth': 'blank'},
                 'bashful peek: soft open neutral eyes, relaxed brows, deep cheek flush, small gentle smile'),
    'distaste_grimace': ('neutral', '嫌难吃皱脸', '动作表情',
                         {'face_eye_left': 'squeeze_eye_l', 'face_eye_right': 'squeeze_eye_r',
                          'face_brow_left': 'worry_brow_l', 'face_brow_right': 'worry_brow_r',
                          'face_tear_left': 'plain_tear', 'face_tear_right': 'plain_tear',
                          'face_blush_left': 'normal_blush', 'face_blush_right': 'normal_blush',
                          'face_mouth': 'mouth_bleh', 'face_effect_mouth': 'blank'},
                         'dry food-refusal grimace: squeezed eyes without tears, knit brows, small soft puckered mouth'),
    'distaste_bleh': ('neutral', '嫌难吃摇头', '动作表情',
                      {'face_eye_left': 'squeeze_eye_l', 'face_eye_right': 'squeeze_eye_r',
                       'face_brow_left': 'worry_brow_l', 'face_brow_right': 'worry_brow_r',
                       'face_tear_left': 'plain_tear', 'face_tear_right': 'plain_tear',
                       'face_blush_left': 'normal_blush', 'face_blush_right': 'normal_blush',
                       'face_mouth': 'skew_mouth', 'face_effect_mouth': 'blank'},
                      'dry food-refusal push-away: squeezed eyes without tears, knit brows, skewed closed mouth'),
    'distaste': ('neutral', '轻度嫌弃', '动作表情',
                 {'face_eye_left': 'eye_distaste', 'face_eye_right': 'eye_distaste',
                  'face_brow_left': 'worry_brow_l', 'face_brow_right': 'worry_brow_r',
                  'face_tear_left': 'plain_tear', 'face_tear_right': 'plain_tear',
                  'face_blush_left': 'normal_blush', 'face_blush_right': 'normal_blush',
                  'face_mouth': 'mouth_mild_frown', 'face_effect_mouth': 'blank'},
                 'mild food distaste: softly lidded eyes, mild worried brows, gentle tiny frown with no anger or trapezoid'),
    'thinking': ('neutral', '思考', '动作表情',
                 {'face_mouth': 'mouth_hmm'},
                 'quiet thinking: bright open eyes, relaxed brows, a small closed neutral hmm line with no pout'),
    'fierce': ('neutral', '凶悍', '生气 / 鼓脸',
               {'face_eye_left': 'eye_fierce_l', 'face_eye_right': 'eye_fierce_r',
                'face_brow_left': 'brow_fierce_l', 'face_brow_right': 'brow_fierce_r',
                'face_mouth': 'mouth_fierce', 'face_effect_mouth': 'blank'},
               'fierce/menacing glare: steep heavy V-brows, sharply slanted narrowed glaring eyes, clenched gritted snarl'),
    'frozen': ('neutral', '冻僵', '睡眠 / 生理',
               {'face_eye_left': 'eye_frozen_l', 'face_eye_right': 'eye_frozen_r',
                'face_brow_left': 'brow_frozen_l', 'face_brow_right': 'brow_frozen_r',
                'face_blush_left': 'blush_frozen', 'face_blush_right': 'blush_frozen',
                'face_tear_left': 'tear_frozen_l', 'face_tear_right': 'tear_frozen_r',
                'face_mouth': 'mouth_frozen', 'face_effect_mouth': 'blank'},
               'frozen stiff face (R5): tightly squeezed > < wincing eyes with frost-rimmed lashes and frozen crystalline tears, steeply furrowed frost-dusted brows, clenched chattering blue-lipped grimace, pale frost-blue cheeks'),
}


def outputs():
    files, registry_path = {}, LIB/'expressions/parts/index.json'
    registry = read(registry_path)
    parts = {}
    for name, rows in ART.items():
        image = draw(rows)
        variants = {name: image}
        if name.endswith('_l'):
            variants[name[:-2] + '_r'] = image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        for vname, vim in variants.items():
            path, data = encode(vim)
            files[LIB/path] = data
            registry[Path(path).stem] = dict(path=path, size=list(vim.size), sha256=hashlib.sha256(data).hexdigest())
            parts[vname] = path
    index = read(LIB/'expressions/index.json')
    for ident, (base, label, group, slots, note) in FACES.items():
        chosen = dict(read(LIB/index['presets'][base])['parts'])
        for slot, value in slots.items():
            chosen[slot] = parts.get(value) or std(STD[value])
        preset = dict(id=ident, label=label, group=group,
                      recipe=dict(source='tools/author_feeling_faces.py', base=base, note=note),
                      parts=chosen, sources=[], status='accepted', art='Project design; drawn on the standard part grid',
                      aliases=[], origin='project design', review_pair=None,
                      review_decision=dict(status='accepted', date='2026-11-16'))
        files[LIB/'expressions/presets'/(ident+'.json')] = (json.dumps(preset, ensure_ascii=False, indent=2)+'\n').encode()
    files[registry_path] = json.dumps(registry, indent=2).encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__); parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    for path, data in outputs().items():
        if args.check:
            assert path.is_file() and path.read_bytes() == data, 'Outdated feeling face: '+str(path)
        else:
            path.write_bytes(data)
    print(f'{len(FACES)} feeling faces ' + ('verified' if args.check else 'written'))
