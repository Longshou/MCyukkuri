"""Social-feeling faces: sneer, envy, hmph and ashamed, drawn or assembled on the standard part grid.

Project design. The library had no face for looking down on someone, for coveting what another has, for turning the
nose up, or for shame, so those beats borrowed angry, teary, neutral or a smile:

sneer    lidded eyes sitting on the pupil (the sukkiri_smug eyes), the smug brows and a lopsided smirk; no flush.
envy     both eyes cut sideways under a flat, half-lowered lid (the white shows on one side), the smug brows knit over
         them and a small sulking frown.
hmph     eyes shut in a firm downward curve, the smug brows and a flat turned-down mouth: the nose turned up.
ashamed  eyes looking away and down in the standard eye style, the worried teary brows, the hatched flush and the
         wavering cold mouth.

Later faces assembled here: frozen, glazed_teary with its B frame (teary with the focus gone,
shown at the breaking edge of the sweetness design), and non_yukkuri_rave (held dull-eyed manic grinning face after onset).

Parts are written as expressions/parts/<sha20>.png and registered in expressions/parts/index.json, like the other
tools. Registration in the standard set (index.json, provenance) is done once by hand.

    python standards/yukkuri-library/tools/author_feeling_faces.py [--check]
"""
from pathlib import Path
import argparse, copy, hashlib, json
from PIL import Image
from author_sukkiri_faces import LIB, PALETTE, encode, read, std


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
    # Wide-open crazed laughing grin for non_yukkuri_rave: upturned corners, full open cavity, tongue inside.
    'mouth_rave_grin': ['..............',
                        '.AA........AA.',
                        '.AMAAAAAAAAMA.',
                        '.AMMMMMMMMMMA.',
                        '.AMMMMMMMMMMA.',
                        '..AMMTTTTMMA..',
                        '..AMTTLTTTMA..',
                        '...ATTTTTTA...',
                        '....AAAAAA....',
                        '..............',
                        '..............',
                        '..............'],
}
# Approved parts reused by hash prefix.
STD = dict(smug_eye_l='4e7eae754f', smug_eye_r='8ea6755ac7', smug_brow_l='4a98859cf9', smug_brow_r='87649084e1',
           worry_brow_l='38cbe6444a', worry_brow_r='72256f4d77', flush='cef8e0a1eb', bridge='78921e8cff',
           waver='ef9406d62e', blank='fd1165af5d',
           squeeze_eye_l='3b9c6d8991', squeeze_eye_r='566eded4a7', skew_mouth='5617664e42',
           plain_tear='d114c9609a', normal_blush='83cd598f7e', no_blush='0fa6d9dedc', soft_brow='fbfe0d80b0',
           dull_eye='6b26a19b89', slack_mouth='dc95ca80dc')
SMUG_BROWS = {'face_brow_left': 'smug_brow_l', 'face_brow_right': 'smug_brow_r'}
GLAZED = {'face_eye_left': 'dull_eye', 'face_eye_right': 'dull_eye', 'face_mouth': 'slack_mouth', 'face_effect_mouth': 'blank'}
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
    'frozen': ('cold', '冻僵', '睡眠 / 生理',
               {'face_eye_left': 'squeeze_eye_l', 'face_eye_right': 'squeeze_eye_r',
                'face_blush_left': 'no_blush', 'face_blush_right': 'no_blush'},
               'existing-part composition (donors: cold, squeezed_frown, pressed_hidden): squeezed > < eyes, worried lowered brows, static glistening lower-eyelid tear sheen, cute wavy shivering mouth (no teeth), pale blushless cheeks'),
    # The edge of breaking: `teary` with the focus gone. Brows, blush and tear pool are teary's own, so alternating the two
    # reads as the eyes glazing over and the mouth going slack, not as a new face. The B frame is teary_b's spilled tear.
    'glazed_teary': ('teary', '失神含泪', '哭泣', {**GLAZED},
                     'existing-part composition (donors: teary, dull, sukkiri_dazed): the unfocused dull eyes with no glint, the worried brows and welling tear pool of teary, a small slack open mouth'),
    'glazed_teary_b': ('teary_b', '失神含泪 · 泪帧 B', '哭泣', {**GLAZED},
                       'existing-part composition (donors: teary_b, dull, sukkiri_dazed): glazed_teary with the spilled tear of teary_b running down'),
    # Held face after non-yukkuri onset: same dull eyes and offsets as glazed_teary (0.00 eye jump), dry pale cheeks,
    # worried brows, and a wide-open upturned-corner manic laughing mouth (user: 失神眼 + 嘴巴张大发疯 + 笑嘴).
    'non_yukkuri_rave': ('neutral', '失神发狂', '特殊状态',
                         {'face_eye_left': 'dull_eye', 'face_eye_right': 'dull_eye',
                          'face_brow_left': 'worry_brow_l', 'face_brow_right': 'worry_brow_r',
                          'face_tear_left': 'plain_tear', 'face_tear_right': 'plain_tear',
                          'face_blush_left': 'no_blush', 'face_blush_right': 'no_blush',
                          'face_mouth': 'mouth_rave_grin', 'face_effect_mouth': 'blank'},
                         'unfocused highlightless dull eyes at glazed_teary offset, worried brows, dry pale blushless cheeks, wide-open upturned-corner manic laughing mouth'),
}
# id: (donor presets, review note)
EXISTING_COMPOSITION = {
    'frozen': (('cold', 'squeezed_frown', 'pressed_hidden'),
               'pipeline slot accepted; r3 existing-part composition pending user look-page review (wp-cold-stiff-r3)'),
    'glazed_teary': (('teary', 'dull', 'sukkiri_dazed'),
                     'pipeline slot accepted; existing-part composition pending user look-page review (wp-sweet-art)'),
    'glazed_teary_b': (('teary_b', 'dull', 'sukkiri_dazed'),
                       'pipeline slot accepted; existing-part composition pending user look-page review (wp-sweet-art)'),
}
# Geometry offsets a face does not take from its base preset. The dull eye is drawn narrower like in dull, and here also
# lower and less tall, so it fills the span of the teary eye: the brows above and the tear pool below keep their places.
OFFSETS = {ident: {slot: {'scale': [0.82, 0.9, 1], 'position': [0, -0.28, 0]} for slot in ('face_eye_left', 'face_eye_right')}
           for ident in ('glazed_teary', 'glazed_teary_b', 'non_yukkuri_rave')}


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
        base_preset = read(LIB/index['presets'][base])
        chosen = dict(base_preset['parts'])
        for slot, value in slots.items():
            chosen[slot] = parts.get(value) or std(STD[value])
        donors, review_note = EXISTING_COMPOSITION.get(ident, (None, None))
        if donors:
            recipe = dict(source='tools/author_feeling_faces.py', base=base, composition='existing-part-composition',
                          donors=list(donors), note=note)
            art_note = f'Project design; existing-part composition (donors: {", ".join(donors)})'
            decision = dict(status='accepted', note=review_note)
        else:
            recipe = dict(source='tools/author_feeling_faces.py', base=base, note=note)
            art_note = 'Project design; drawn on the standard part grid'
            decision = dict(status='accepted', date='2026-11-16')
        preset = dict(id=ident, label=label, group=group, recipe=recipe, parts=chosen, sources=[],
                      status='accepted', art=art_note, aliases=[], origin='project design', review_pair=None,
                      review_decision=decision)
        offsets = {**copy.deepcopy(base_preset.get('geometry_offsets', {})), **copy.deepcopy(OFFSETS.get(ident, {}))}
        if offsets:
            preset['geometry_offsets'] = offsets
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
