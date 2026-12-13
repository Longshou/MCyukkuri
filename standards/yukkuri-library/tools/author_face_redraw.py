"""Finalized face-redraw presets (wp-face-redraw).

Finalized per user verdicts (2026-12-08 15:20, 18:40 & mouth round):
  - Shared face-part rules: all pixels alpha in {0, 255}; brows 1 px, blocks_2x2=0, y in 2..5, #48352e; mirrored 7x3 #f4bda4
    blush 83cd598f7e/bd95916065 with no geometry_offsets; soft small mouths in warm brown #805044 (matching neutral/puff/angry,
    wide-open mouths remain #48352e).
  - dull (N033): B (呆滞半垂: heavy flat half-lidded blank stare, 1px flat brow y=4 #48352e, soft 14x12 4px warm-brown #805044
    mouth at y=5, standard no_blush).
  - hollow_smile (F16): original N033 dull eyes/brows/mouth preserved per user choice for non-yukkuri syndrome & breakdown,
    with mirrored standard 83cd598f7e/bd95916065 blush.
  - mouth_full (F17): C (含食偏腮: standard neutral eyes, 1px soft arch brow y=3..4 in #48352e, mirrored standard
    83cd598f7e/bd95916065 blush, soft 14x12 1px warm-brown #805044 closed lip with single-side food-bulge cheek arc at y=2..6).
  - puff_open (N019): user-selected A: lowered standard neutral eyes out of bangs, standard angry V-brows 4a98859cf9/87649084e1
    (1px, y=2..5, #48352e, zero offset), mirrored standard 83cd598f7e/bd95916065 blush (zero offset), and the closed-eye puff
    mouth part itself (6f9e17f8ec, #805044) with puff's exact face_mouth geometry_offsets.

    python standards/yukkuri-library/tools/author_face_redraw.py [--check]
"""
from pathlib import Path
import argparse, copy, hashlib, json
from PIL import Image
from face_palette import LIB, PALETTE, draw_grid, encode_part as encode, part_path as std, read_json as read

EXPECTED_SIZES = {
    'eye_': {(15, 12)},
    'brow_': {(17, 6)},
    'mouth_': {(14, 12)},
    'blush_': {(10, 6)},
}


def draw(name, rows):
    h, w = len(rows), len(rows[0])
    assert all(len(r) == w for r in rows), f'{name}: inconsistent row widths'
    for prefix, allowed in EXPECTED_SIZES.items():
        if name.startswith(prefix):
            assert (w, h) in allowed, f'{name}: expected {allowed}, got {(w, h)}'
            break
    return draw_grid(rows, PALETTE)


ART = {
    # ---- DULL (user-selected B: 呆滞半垂) ----
    'eye_dull_lidded': [
        '...............',
        '...............',
        '...............',
        '..AAAAAAAAAAA..',
        '..AAHHHHHHHAA..',
        '...AKHPPPHKA...',
        '...AKIPPPIKA...',
        '...AKIIIIIKA...',
        '...AKJJJJJKA...',
        '....AKJJJKA....',
        '.....AAAAA.....',
        '...............',
    ],
    # 1-texel stroke, blocks_2x2=0, y=5 (bangs-clear across all 8 species), calm brow sentinel Q (#ba8e53).
    'brow_dull_flat': [
        '.................',
        '.................',
        '.................',
        '.................',
        '.................',
        '.....QQQQQQQ.....',
    ],
    # Soft small 14x12 warm-brown (#805044) deadpan mouth sitting cleanly above the lower cheek crease (y=5).
    'mouth_dull_tiny': [
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '.....WWWW.....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],

    # ---- MOUTH_FULL (user-selected C: 含食偏腮, E13 continuous 4-connected stroke) ----
    # Soft small 14x12 warm-brown (#805044) closed lip + cheek-bulge arc (x=4..10, y=2..6 matching neutral/angry/puff band).
    'mouth_full_bulge': [
        '..............',
        '..............',
        '.........WW...',
        '.........W....',
        '....WWWWWW....',
        '.........W....',
        '.........WW...',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ],
}

STD = dict(
    plain_tear='d114c9609a',
    blank='fd1165af5d',
    no_blush='0fa6d9dedc',
    normal_blush_l='83cd598f7e',
    normal_blush_r='bd95916065',
    neutral_eye='d126c585f0',
    soft_calm_brow_l='9130e65ac1',
    soft_calm_brow_r='7b11ed6965',
    soft_tall_calm_brow_l='ace1a83a25',
    soft_tall_calm_brow_r='e422dc0686',
    angry_brow_l='4a98859cf9',
    angry_brow_r='b264b54ca9',
    puff_mouth='2ac0998b07',
    orig_dull_eye='6b26a19b89',
    open_smile_mouth='288585a94c',
)

ORIGINAL_DULL_SOURCES = [
    {'field': '基本非ゆっくり症グラベース', 'index': 0, 'sprite_id': 7788, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
    {'field': '左右非ゆっくり症顔グラベース', 'index': 0, 'sprite_id': 5294, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
    {'field': '握り１非ゆっくり顔面グラベース', 'index': 0, 'sprite_id': 6463, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
    {'field': '握り２非ゆっくり顔面グラベース', 'index': 0, 'sprite_id': 7114, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
    {'field': '握り３非ゆっくり顔面グラベース', 'index': 0, 'sprite_id': 6048, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
    {'field': '寝非ゆっくり症顔グラベース', 'index': 0, 'sprite_id': 5400, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
]

ORIGINAL_PUFF_OPEN_SOURCES = [
    {'field': '基本ぷくー２顔グラベース', 'index': 0, 'sprite_id': 5600, 'file_id': 2, 'scope': 'expression; perspective handled by 3D camera'},
]

# id: dict(base, label, group, slots, offsets, note, art, decision, review_code?, sources?, requires?)
FACES = {
    'dull': dict(
        base='neutral', label='呆滞半垂', group='特殊状态',
        slots={'face_eye_left': 'eye_dull_lidded', 'face_eye_right': 'eye_dull_lidded',
               'face_brow_left': 'brow_dull_flat', 'face_brow_right': 'brow_dull_flat',
               'face_blush_left': 'no_blush', 'face_blush_right': 'no_blush',
               'face_mouth': 'mouth_dull_tiny', 'face_effect_mouth': 'blank'},
        offsets={},
        note='user-selected B (呆滞半垂, 2026-12-08) with warm-brown soft small mouth: heavy flat half-lidded highlightless blank stare, 1px #48352e flat brows y=4, 14x12 4px warm-brown #805044 mouth at y=5, standard no_blush',
        art='Project design; user-approved dull redraw (B, warm-brown soft mouth, 2026-12-09)',
        decision=dict(status='accepted', date='2026-12-09', note='用户选用 B 呆滞半垂替换 dull，按嘴线定案改用柔和暖褐 #805044 小嘴；原版 dull 另存为 hollow_smile'),
        review_code='N033',
    ),
    'hollow_smile': dict(
        base='neutral', label='失神微笑', group='特殊状态',
        slots={'face_eye_left': 'orig_dull_eye', 'face_eye_right': 'orig_dull_eye',
               'face_brow_left': 'soft_tall_calm_brow_l', 'face_brow_right': 'soft_tall_calm_brow_r',
               'face_blush_left': 'normal_blush_l', 'face_blush_right': 'normal_blush_r',
               'face_mouth': 'open_smile_mouth', 'face_effect_mouth': 'blank'},
        offsets={'face_eye_left': {'scale': [0.82, 1.04, 1]}, 'face_eye_right': {'scale': [0.82, 1.04, 1]}},
        note='original N033 dull face preserved per user choice (2026-12-08) for non-yukkuri syndrome and heavy-shock madness/breakdown, with mirrored standard blush',
        art='Preserved original N033 dull preset for madness/breakdown states (2026-12-08)',
        decision=dict(status='accepted', date='2026-12-08', note='用户要求保留原版 dull 用于非油症等受大冲击精神失常癫狂情形，腮红补齐左右镜像'),
        sources=ORIGINAL_DULL_SOURCES,
    ),
    'mouth_full': dict(
        base='neutral', label='含食鼓腮', group='动作表情',
        slots={'face_eye_left': 'neutral_eye', 'face_eye_right': 'neutral_eye',
               'face_brow_left': 'soft_calm_brow_l', 'face_brow_right': 'soft_calm_brow_r',
               'face_blush_left': 'normal_blush_l', 'face_blush_right': 'normal_blush_r',
               'face_mouth': 'mouth_full_bulge', 'face_effect_mouth': 'blank'},
        offsets={},
        note='user-selected C (含食偏腮, 2026-12-08) with warm-brown soft small mouth: standard neutral eyes, 1px #48352e soft arch brows y=3..4, mirrored standard #f4bda4 blushes, 14x12 1px warm-brown #805044 food-bulge lip at y=2..6',
        art='Project design; user-approved neutral mouth-full cheek-bulge face with warm-brown soft mouth (C, 2026-12-09)',
        decision=dict(status='accepted', date='2026-12-09', note='用户选用 C 含食偏腮定型为 mouth_full，按嘴线定案改用柔和暖褐 #805044 小嘴'),
    ),
    'puff_open': dict(
        base='neutral', label='睁眼噗咕', group='生气 / 鼓脸',
        slots={'face_eye_left': 'neutral_eye', 'face_eye_right': 'neutral_eye',
               'face_brow_left': 'angry_brow_l', 'face_brow_right': 'angry_brow_r',
               'face_blush_left': 'normal_blush_l', 'face_blush_right': 'normal_blush_r',
               'face_mouth': 'puff_mouth', 'face_effect_mouth': 'blank'},
        offsets={'face_eye_left': {'position': [0, -0.06, 0]},
                 'face_eye_right': {'position': [0, -0.06, 0]},
                 'face_mouth': {'position': [0, -0.053, 0], 'scale': [0.75, 0.85, 1]}},
        note='user-selected A (2026-12-08) with closed-eye puff mouth part itself: lowered standard neutral eyes out of bangs, standard angry V-brows 4a98859cf9/87649084e1 (1px #48352e y=2..5), mirrored standard #f4bda4 blushes 83cd598f7e/bd95916065, reused puff mouth 6f9e17f8ec (#805044) with puff face_mouth geometry_offsets',
        art='Project design; user-approved puff_open redraw reusing closed-eye puff mouth part (A, 2026-12-09)',
        decision=dict(status='accepted', date='2026-12-09', note='用户选用 A 并按嘴线定案直接复用闭眼噗咕（puff）同款暖褐嘴零件与偏移'),
        review_code='N019',
        sources=ORIGINAL_PUFF_OPEN_SOURCES,
        requires=['puff-cheeks'],
    ),
}


def outputs():
    files, registry_path = {}, LIB / 'expressions/parts/index.json'
    registry = read(registry_path)
    parts = {}
    for name, rows in ART.items():
        image = draw(name, rows)
        variants = {name: image}
        if name.endswith('_l') and (name[:-2] + '_r') not in ART:
            variants[name[:-2] + '_r'] = image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        for vname, vim in variants.items():
            path, data = encode(vim)
            files[LIB / path] = data
            registry[Path(path).stem] = dict(path=path, size=list(vim.size), sha256=hashlib.sha256(data).hexdigest())
            parts[vname] = path
    index = read(LIB / 'expressions/index.json')
    for ident, spec in FACES.items():
        base_preset = read(LIB / index['presets'][spec['base']])
        chosen = dict(base_preset['parts'])
        for slot, value in spec['slots'].items():
            chosen[slot] = parts.get(value) or std(STD[value])
        recipe = dict(source='tools/author_face_redraw.py', base=spec['base'], note=spec['note'])
        preset = dict(
            id=ident,
            label=spec['label'],
            group=spec['group'],
            recipe=recipe,
            parts=chosen,
            sources=copy.deepcopy(spec.get('sources', [])),
            status='accepted',
            art=spec['art'],
            aliases=[],
            origin='project design',
            review_pair=None,
            review_decision=spec['decision'],
        )
        if spec.get('requires'):
            preset['requires'] = list(spec['requires'])
        if spec.get('review_code'):
            preset['review_code'] = spec['review_code']
        merged_offsets = {**copy.deepcopy(base_preset.get('geometry_offsets', {})), **copy.deepcopy(spec['offsets'])}
        if merged_offsets:
            preset['geometry_offsets'] = merged_offsets
        files[LIB / 'expressions/presets' / (ident + '.json')] = (json.dumps(preset, ensure_ascii=False, indent=2) + '\n').encode()
    files[LIB / 'expressions/parts/index.json'] = (json.dumps(registry, indent=2) + '\n').encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    for path, data in outputs().items():
        if args.check:
            assert path.is_file() and path.read_bytes() == data, 'Outdated face redraw file: ' + str(path)
        else:
            path.write_bytes(data)
    print(f'{len(FACES)} face redraw presets ' + ('verified' if args.check else 'written'))
