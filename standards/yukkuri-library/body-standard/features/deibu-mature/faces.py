"""灵胖's own faces: a few key ones, drawn in the manner of her passed face (author.py), and the one table that gives every face id one of them.

Her soul is her eyes and her wrinkles (user 2026-12-28): the heavy upper lid, the narrow strip of eye with a small iris, the bag under it,
the fold at the corner and the fold in the cheek are in every face and move with it. `rest` is the passed face itself, taken pixel by pixel
from the selected atlas. Only the left tile of a pair is drawn (column 0 is the outer corner on screen); the right one is its mirror.
A key may have a second frame `<key>_b`; the second frame of an animated face id wears it. Colours are those of recipe.json.
"""
import json
from functools import lru_cache
from pathlib import Path
from PIL import Image

HERE = Path(__file__).resolve().parent
RECIPE = json.loads((HERE/'recipe.json').read_text(encoding='utf-8'))
TABLE = json.loads((HERE/'faces.json').read_text(encoding='utf-8'))
WEARS = {face: key for key, faces in TABLE['wears'].items() for face in faces}
INK = {'E': RECIPE['eye'], 'I': RECIPE['iris'], 'S': RECIPE['sclera'], 'C': RECIPE['crease'], 'R': RECIPE['lip'], 'L': RECIPE['lower_lip'],
       'G': (255, 248, 233, 255), 'K': (72, 53, 46, 255), 'M': (166, 84, 72, 255), 'T': (220, 137, 116, 255),
       'O': (151, 186, 199, 255), 'U': (190, 224, 228, 255),  # tears and drool
       'g': (112, 104, 94, 255), 'd': (142, 135, 126, 255), 's': (196, 184, 160, 255)}  # an eye without light
SIZE = {'eye': (15, 12), 'brow': (17, 6), 'cheek': (10, 6), 'tear': (15, 16), 'mouth': (14, 12)}
SLOTS = {'face_eye_left': 'eye', 'face_eye_right': 'eye', 'face_brow_left': 'brow', 'face_brow_right': 'brow', 'face_blush_left': 'cheek',
         'face_blush_right': 'cheek', 'face_tear_left': 'tear', 'face_tear_right': 'tear', 'face_mouth': 'mouth', 'face_effect_mouth': None}

# Each slot: (first row, rows). What a frame leaves out it takes from its A frame.
KEYS = {
    'pleased': {
        'brow': (2, '....EEEEEEE......', '..EE.......EEE...'),
        'eye': (4, '....EEEEEEE....',
                   '.EEEEEEEEEEEE..',
                   'CE.SSIEEISSEE..',
                   '.CCCCSIISCCC...',
                   'C...CCCCCC.....'),
        'cheek': (0, '..CC......', '.C........', '.C........', '..C.......', '...CC.....'),
        'mouth': (4, '.R..........R.', '..RR......RR..', '....RRRRRR....', '.....LLLL.....')},
    'greedy': {
        'brow': (0, '.....EEEEEEE.....', '...EE.......EE...'),
        'eye': (3, '.E..EEEEEE.....',
                   '.EEEEEEEEEEEE..',
                   '.ESSSIEEISSSE..',
                   '..SSSIEGISSSS..',
                   '..SSSIEEISSSS..',
                   'C..SSSIISSSS...',
                   '.C.CC.....CC...',
                   '.....CCCCC.....'),
        'cheek': (0, '...C......', '..C.......', '..C.......', '...C......', '....CC....'),
        'mouth': (3, '.KKKKKKKKKKKK.', '.KMMMMMMMMMMK.', '.KMMTTTTTTMMK.', '..KTTTTTTTOK..', '...KKTTTTKUO..', '.....KKKK.GO..', '.....LLL..UO..', '..........O...')},
    'eat': {
        'brow': (2, '....EEEEEEE......', '..EE.......EE....'),
        'eye': (4, '.E..EEEEEE.....',
                   '.EEEEEEEEEEEE..',
                   '.EEEEEEEEEEEE..',
                   'C.SSSIEEISSSS..',
                   '...SSSIISSSS...',
                   '...CCCCCCCC....',
                   '.....CCCC......'),
        'cheek': (0, '..CCC.....', '.C........', 'C.........', 'C.........', '.C........', '..CCC.....'),
        'mouth': (3, '....KKKKKK....', '..KKMMMMMMKK..', '..KMMMMMMMMK..', '..KMTTTTTTMK..', '...KTTTTTTK...', '....KKKKKK....', '.....LLLL.....')},
    'eat_b': {
        'mouth': (5, '...R......R...', '....RRRRRR....', '.....LLLL.....')},
    'demand': {
        'brow': (0, '...EEEE..........', '.......EEEE.....C', '...........EEE..C', '..............E..'),
        'eye': (4, '.EEEEEEE.......',
                   '.EEEEEEEEEEEE..',
                   '.ESSIEEIEEEEE..',
                   'C.SSIEEISSSSE..',
                   '.C.SSIEISSSS...',
                   '...CCCCCCCC..C.',
                   '.....CCCC...C..'),
        'cheek': (0, '.C........', '..C.......', '...CC.....', '.....C....', '.....C....', '......C...'),
        'mouth': (3, '...KKKKKKKK...', '..KMMMMMMMMK..', '..KMMMMMMMMK..', '.KMMTTTTTTMMK.', '.KMTTTTTTTTMK.', '.KKKKKKKKKKKK.', '....LLLLLL....')},
    'demand_b': {
        'mouth': (5, '....RRRRRR....', '..RR......RR..', '..R........R..', '....LLLLLL....')},
    'beg': {
        'brow': (1, '............EEE..', '........EEEE.....', '....EEEE.........', '..EE.............'),
        'eye': (3, '......EEEEEE...',
                   '..EEEEEEEEEEE..',
                   '.EEESIEGEISSE..',
                   '.E.SSIEEEISSS..',
                   'C.SSSSIEISSSS..',
                   '..SSSSSSSSSS...',
                   '...............',
                   '....CCCCCC.....'),
        'cheek': (0, '..C.......', '...C......', '....C.....', '....C.....', '...C......'),
        'tear': (2, '..GUUUUUUUUG...', '..OOUUUGUUOO...', '.OU.OOOOOO.....', '.OUO...........', '..O............'),
        'mouth': (3, '.....KKKK.....', '...KKMMMMKK...', '..KMMMMMMMMK..', '..KMMTTTTMMK..', '..KMTTTTTTMK..', '..KKKKKKKKKK..', '....LLLLLL....')},
    'beg_b': {
        'tear': (2, '..GUUUUUUUUG...', '..OOUUUUUUOO...', '....OOOOOO.....', '...............', '..O............', '.OUO...........', '.OGUO..........', '..OO...........')},
    'hurt': {
        'brow': (0, '..........EEEE...', '......EEEE....C..', '...EEE...........', '..E..............'),
        'eye': (2, '....EEEEEE.....',
                   '..EEEEEEEEEE...',
                   '.EESSSSSSSSEE..',
                   '.ESSSSIISSSSE..',
                   '..SSSSEESSSS...',
                   'C.SSSSIISSSS...',
                   '.C..SSSSSSS....',
                   '...CC.....CC...',
                   '.....CCCCC.....'),
        'cheek': (0, '..C.......', '...C......', '....C.....', '....C.....', '...C......'),
        'mouth': (3, '....KKKKKK....', '...KMMMMMMK...', '..KMMMMMMMMK..', '..KMMTTTTMMK..', '..KMTTTTTTMK..', '...KKKKKKKK...', '.....LLLL.....')},
    'hurt_b': {
        'mouth': (5, '...RR..RR.....', '..R..RR..RR...', '...........R..', '....LLLLL.....')},
    'asleep': {
        'brow': (2, '....EEEEEEE......', '..EE.......EE....'),
        'eye': (5, '.....CCCC......',
                   '.E..........E..',
                   '.EEE......EEE..',
                   '...EEEEEEEE....',
                   'C..............',
                   '....CC..CC.....',
                   '......CC.......'),
        'cheek': (1, '..C.......', '...C......', '....C.....', '....C.....'),
        'mouth': (5, '.....KKKK.....', '....KMMMMK....', '....KTTTTUO...', '.....KKKKGO...', '......LL.O....')},
    'asleep_b': {
        'mouth': (5, '..............', '.....KKKK.....', '....KTTTTUO...', '.....KKKKUO...', '......LL.GO...', '.........UO...', '..........O...')},
    'gone': {
        'brow': (2, '....EEEEEEE......', '...E.......EE....'),
        'eye': (4, '.E..EEEEEE.....',
                   '.EEEEEEEEEEEE..',
                   '.EsssgddgsssE..',
                   'C.sssgddgssss..',
                   '...CCssssss....',
                   '.....CCCCCC....'),
        'cheek': (1, '..C.......', '...C......', '....C.....', '....C.....'),
        'mouth': (5, '....KKKKKK....', '...KMMMMMMK...', '...KMMMMMMK...', '....KKKKKK....', '.....LLLL.....')},
}
FRAMES = ['rest', *KEYS]


def key_of(face):
    """The key face an id wears; the second frame of an animated id has the second frame of its key, where that has one."""
    base = face.removesuffix('_b')
    key = WEARS[base]
    return key+'_b' if base != face and key+'_b' in KEYS else key


def tile(slot, drawn):
    """One drawn slot as a picture; an empty one for None."""
    out = Image.new('RGBA', SIZE[slot])
    if drawn:
        first, *rows = drawn
        for y, row in enumerate(rows, first):
            assert len(row) == SIZE[slot][0] and y < SIZE[slot][1], (slot, row)
            for x, ink in enumerate(row):
                if ink != '.':
                    out.putpixel((x, y), tuple(INK[ink]))
    return out


@lru_cache(None)
def tiles(key):
    drawn = KEYS[key] if not key.endswith('_b') else KEYS[key[:-2]] | KEYS[key]
    return {slot: tile(slot, drawn.get(slot)) for slot in SIZE}


def paint(rest, boxes, key):
    """The passed atlas with the face cells of one key."""
    out = rest.copy()
    if key == 'rest':
        return out
    for name, box in boxes.items():
        slot, size = SLOTS[name], (box[2]-box[0], box[3]-box[1])
        part = tiles(key)[slot] if slot else Image.new('RGBA', size)
        if name.endswith('_right'):
            part = part.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        out.paste(part.resize(size, Image.Resampling.NEAREST), box[:2])
    return out
