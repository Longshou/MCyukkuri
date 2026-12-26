"""Draft for the user's choice (page face-hunger-r2): the drained face of dry_face.py with creases round the edge of the face.

A bun that has dried up sags and gathers along its rim: a fold down the hollow of each cheek and others round the jaw, broad and
soft with a lit side, more and deeper with every stage. Thin strokes side by side are whiskers, crossed ones are stitches. Drawn on
the cheek and tear cards like the rest of the dried face. Once chosen this goes into dry_face._drained, with the skin colour taken
from the body (the most frequent colour of a predator's atlas is its wings').
"""
from PIL import Image

import dry_face

# The folds; column 0 is the outer side of the face. d deep, m its soft edge, l the lit skin beside it.
# Cheek card 10x6, tear card 15x16 (rows from its foot).
CHEEK = {
    1: ('', 'm', 'mm', '.mm', '.l'),
    2: ('mm', 'ddm', '.ddm', '.ldd', '..lm', 'mm'),
    3: ('mmm', 'dddm', '.dddm', '.l.ddm', 'mm.ldd', 'ddm..l'),
}
JAW = {
    1: (),
    2: ('m', 'dm', '.ddm', '..ldd'),
    3: ('dm', 'ddm', '.dddm...mm', '..l.ddm.dd', '......l..l'),
}
TONES = {'d': {1: .12, 2: .17, 3: .23}, 'm': {1: .07, 2: .09, 3: .12}, 'l': {1: -.04, 2: -.05, 3: -.06}}


def skin(model, atlas):
    """The colour of the body itself, one texel of the atlas."""
    part = next(part for part in model['parts'] if part['name'].endswith('body_surface'))
    u, v = model['vertices'][part['start']*8+3:part['start']*8+5]
    return atlas.convert('RGBA').getpixel((min(atlas.width-1, int(u*atlas.width)), min(atlas.height-1, int(v*atlas.height))))[:3]


def _tone(colour, stage, amount):
    return tuple(min(255, value) for value in dry_face._shade(colour, stage, amount)[:3])+(255,)


def crease(model, atlas, stage):
    """The folds on an atlas that is dry already, or on any other face of that skin."""
    atlas, colour = atlas.copy(), skin(model, atlas)
    ink = {key: _tone(colour, stage, amount[stage]) for key, amount in TONES.items()}
    for name, box in dry_face.face_boxes(model).items():
        rows, top = (CHEEK[stage], 0) if name.startswith('face_blush_') else (JAW[stage], box[3]-box[1]-len(JAW[stage])) if name.startswith('face_tear_') else ((), 0)
        for y, row in enumerate(rows):
            for x, key in enumerate(row):
                if key in ink:
                    atlas.putpixel((box[0]+x if name.endswith('left') else box[2]-1-x, box[1]+top+y), ink[key])
    return atlas


def drained(model, atlas, expression, stage, sibling):
    """The drained face as dry_face draws it, on the body's own skin colour, and the folds on it."""
    known, dry_face._skin = dry_face._skin, lambda _: skin(model, atlas)
    try:
        return crease(model, dry_face.apply_style(atlas, dry_face.face_boxes(model), expression, stage, sibling), stage)
    finally:
        dry_face._skin = known


def listless(model, atlas, stage):
    """The look of long hunger: a face of its own (drafts/face-parts hungry_listless), pale and creased."""
    atlas = atlas.copy()
    for name, box in dry_face.face_boxes(model).items():
        if name.startswith('face_blush_'):
            atlas.paste(Image.new('RGBA', (box[2]-box[0], box[3]-box[1])), box[:2])
    return crease(model, atlas, stage)
