"""Sukkiri faces: new face components drawn on the standard part grid, their presets, and the short tongue.

Project design (user-approved proposal, sukkiri-plan page): the release peak shout, the blank-confused after-face, Marisa's
smug afterglow, Alice's rolled-eye grin and her manic grin, and the mother's tender closing face. The long hanging
tongue (part 37ac1b...) is replaced by a short rounded tongue tip in every preset that used it (flushed_tongue,
teary_tongue and its B frame). Style references (wiki/art-references): EH27-007 lower panel (flat lid over the pupil,
small soft mouth), EH17-002 top panel (the ":3" smug mouth and blush), M02-003 (lidded smug Marisa), EH16-002 and
EH06-002 (mating drawn with flushed faces and body contact, no explicit detail).

Parts are written as expressions/parts/<sha20>.png and registered in expressions/parts/index.json, like the other
tools. Registration in the standard set (index.json, provenance) is done once by hand.

    python standards/yukkuri-library/tools/author_sukkiri_faces.py [--check]
"""
from pathlib import Path
import argparse, hashlib, json
from PIL import Image
from face_palette import LIB, PALETTE, draw_grid as draw, encode_part as encode, mirror_lr, part_path as std, read_json as read

LONG_TONGUE = 'expressions/parts/37ac1b379663c1f0195e.png'
ART = {
    # Eyes rolled up: only the lower edge of the iris left under the upper lid.
    'eye_rolled': ['...............', '.....AAAAA.....', '....ACCCCCA....', '...ABCCCCCBA...', '..ABBEEEEEBBA..',
                   '..ABBBBBBBBBA..', '..ABBBBBBBBBA..', '..ABBBBBBBBBA..', '..ABBBBBBBBBA..', '...ABBBBBBBA...',
                   '....ABBBBBA....', '.....AAAAA.....'],
    # Manic: wide white eye with a shrunken pupil.
    'eye_manic': ['...............', '.....AAAAA.....', '....ABBBBBA....', '...ABBBBBBBA...', '..ABBBBBBBBBA..',
                  '..ABBBBCCBBBA..', '..ABBBBCCBBBA..', '..ABBBBBBBBBA..', '..ABBBBBBBBBA..', '...ABBBBBBBA...',
                  '....ABBBBBA....', '.....AAAAA.....'],
    # Smug: a flat, slightly flicked upper lid sitting on the pupil, the shine kept (EH27-007, M02-003).
    'eye_smug': ['...............', '...............', '...............', '...............', '..AAAAAAAAAA...',
                 '...ACCCCCCCA...', '...ACBBCCCCA...', '...ACBCCCCCA...', '....ACCCCBA....', '.....EEEEA.....',
                 '......AAA......', '...............'],
    # Dazed: heavy lids, the pupil drifted up under the lid, a lighter lower iris and a small low shine.
    'eye_dazed': ['...............', '...............', '...............', '...............', '...............',
                  '...AAAAAAAAA...', '...AFFCCCFFA...', '...AGGGGGGGA...', '...AGGGGGBGA...', '....AGGGGGA....',
                  '.....AAAAA.....', '...............'],
    # Short round tongue tip poking just past the lip of a small rounded mouth (no outline under the tip).
    'mouth_tongue': ['..............', '..............', '..............', '....AAAAAA....', '...AMMMMMMA...',
                     '...AMMMMMMA...', '....AATTAA....', '....ATTLTA....', '.....TTTT.....', '..............',
                     '..............', '..............'],
    # Slack, softly open small mouth.
    'mouth_slack': ['..............', '..............', '..............', '.....AAAA.....', '....AMMMMA....',
                    '....AMMMMA....', '....AMTTMA....', '.....AAAA.....', '..............', '..............',
                    '..............', '..............'],
    # The yukkuri ":3" smug mouth (EH17-002), closed, warm brown #805044.
    'mouth_cat': ['..............', '..............', '..............', '..............', '..W...WW...W..',
                  '..W..W..W..W..', '...WW....WW...', '..............', '..............', '..............',
                  '..............', '..............'],
    # Wide, round-bottomed laughing mouth; the tongue stays inside.
    'mouth_grin': ['..............', '.AAAAAAAAAAAA.', '.AMMMMMMMMMMA.', '.AMMMMMMMMMMA.', '.AMMMMMMMMMMA.',
                   '..AMMTTTTMMA..', '..AMTTLTTTMA..', '...ATTTTTTA...', '....AAAAAA....', '..............',
                   '..............', '..............'],
    # A small soft closed smile, warm brown #805044.
    'mouth_soft': ['..............', '..............', '..............', '..............', '..............',
                   '....W....W....', '.....WWWW.....', '..............', '..............', '..............',
                   '..............', '..............'],
    # Ecstatic rounded open shout mouth with visible pink tongue (sukkiri_squeeze, open_mouth=True).
    'mouth_sukkiri_shout': ['..............', '..............', '....AAAAAA....', '...AMMMMMMA...',
                            '..AMMMMMMMMA..', '..AMMMMMMMMA..', '..AMTTTTTTMA..', '...ATTLTTTA...',
                            '....AAAAAA....', '..............', '..............', '..............'],
}
STD = dict(
    flush_l='cef8e0a1eb', flush_r='088dd556db',
    blank='fd1165af5d',
    blush_l='4f872d58d2', blush_r='1890bec72e',
    soft_calm_l='9130e65ac1', soft_calm_r='7b11ed6965',
    worry_calm_l='e77797ddf6', worry_calm_r='2209438ee6',
    sleep_eye='5977a2811d',
)
# id: (base preset, label, slots, note). Eye names get a mirrored right part.
FACES = {
    'sukkiri_squeeze': ('impact', '潮红挤眼喊', {'face_brow_left': 'worry_calm_l', 'face_brow_right': 'worry_calm_r',
                                               'face_blush_left': 'flush_l', 'face_blush_right': 'flush_r',
                                               'face_mouth': 'mouth_sukkiri_shout', 'face_effect_mouth': 'blank'},
                        'release peak: lifted ecstatic brows, even-weight squeezed eyes, joyful open shout mouth with tongue on deep flushed cheeks'),
    'sukkiri_dazed': ('open_smile', '失神', {'eye': 'eye_dazed', 'face_blush_left': 'flush_l', 'face_blush_right': 'flush_r',
                                           'face_mouth': 'mouth_slack', 'face_effect_mouth': 'blank'},
                      'after release: heavy lids, the pupil drifted up, slack small mouth, flushed; no drool'),
    'sukkiri_smug': ('smug', '潮红得意', {'eye': 'eye_smug', 'face_blush_left': 'flush_l', 'face_blush_right': 'flush_r',
                                       'face_mouth': 'mouth_cat', 'face_effect_mouth': 'blank'},
                     'Marisa afterglow: flat lid on the pupil, the yukkuri :3 mouth, flushed'),
    'sukkiri_grin': ('blank_happy', '翻白眼咧嘴笑', {'eye': 'eye_rolled', 'face_blush_left': 'flush_l', 'face_blush_right': 'flush_r',
                                                  'face_mouth': 'mouth_grin', 'face_effect_mouth': 'blank'},
                     'Alice in the act: eyes rolled up, wide laughing mouth, flushed (manic, evil)'),
    'sukkiri_manic': ('blank_happy', '癫狂咧嘴笑', {'eye': 'eye_manic', 'face_blush_left': 'flush_l', 'face_blush_right': 'flush_r',
                                                 'face_mouth': 'mouth_grin', 'face_effect_mouth': 'blank'},
                      'Alice hunting and sated afterwards: wide eyes with shrunken pupils, the same wide grin'),
    'sukkiri_tender': ('satisfied', '温柔满足', {'face_eye_left': 'sleep_eye', 'face_eye_right': 'sleep_eye',
                                               'face_blush_left': 'blush_l', 'face_blush_right': 'blush_r',
                                               'face_brow_left': 'soft_calm_l', 'face_brow_right': 'soft_calm_r',
                                               'face_mouth': 'mouth_soft', 'face_effect_mouth': 'blank'},
                       'mother closing: softly closed eyes, a small soft smile, a light blush'),
}


def outputs():
    files, registry_path = {}, LIB/'expressions/parts/index.json'
    registry = read(registry_path)
    parts = {}
    for name, rows in ART.items():
        im = draw(rows)
        variants = {name: im}
        if name.startswith('eye_'):
            variants[name+'_r'] = im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        for key, image in variants.items():
            path, data = encode(image)
            files[LIB/path] = data
            registry[Path(path).stem] = dict(path=path, size=list(image.size), sha256=hashlib.sha256(data).hexdigest())
            parts[key] = path
    index = read(LIB/'expressions/index.json')
    for ident, (base, label, slots, note) in FACES.items():
        source = read(LIB/index['presets'][base])
        chosen = dict(source['parts'])
        for slot, value in slots.items():
            path = parts.get(value) or std(STD[value])
            if slot in ('eye', 'blush', 'brow'):
                right = parts.get(value+'_r', path)
                chosen[f'face_{slot}_left'], chosen[f'face_{slot}_right'] = path, right
            else:
                chosen[slot] = path
        preset = dict(id=ident, label=label, group='特殊状态',
                      recipe=dict(source='tools/author_sukkiri_faces.py', base=base, note=note),
                      parts=chosen, sources=[], status='accepted', art='Project design; drawn on the standard part grid',
                      aliases=[], origin='project design', review_pair=None,
                      review_decision=dict(status='accepted', date='2026-11-12',
                                           note='用户认可素鸡立表情方案（sukkiri-plan 第二稿与修改意见）'))
        if base == 'impact' and source.get('geometry_offsets'):
            preset['geometry_offsets'] = source['geometry_offsets']
        files[LIB/'expressions/presets'/(ident+'.json')] = (json.dumps(preset, ensure_ascii=False, indent=2)+'\n').encode()
    # The short tongue replaces the long hanging tongue wherever it was used.
    for ident in ('flushed_tongue', 'teary_tongue', 'teary_tongue_b'):
        path = LIB/index['presets'][ident]
        preset = read(path)
        if preset['parts']['face_mouth'] in (LONG_TONGUE, parts['mouth_tongue']):
            preset['parts']['face_mouth'] = parts['mouth_tongue']
        files[path] = (json.dumps(preset, ensure_ascii=False, indent=2) + '\n').encode()
    registry.pop(Path(LONG_TONGUE).stem, None)  # no preset uses the long tongue any more
    files[registry_path] = (json.dumps(registry, indent=2) + '\n').encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__); parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    for path, data in outputs().items():
        if args.check:
            assert path.is_file() and path.read_bytes() == data, 'Outdated sukkiri face: '+str(path)
        else:
            path.write_bytes(data)
    print(f'{len(FACES)} sukkiri faces and the short tongue ' + ('verified' if args.check else 'written'))
