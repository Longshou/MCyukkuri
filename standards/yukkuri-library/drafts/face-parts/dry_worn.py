"""Draft for the user's choice (page face-hunger-r3): the one look of malnutrition, grade 2 of the drained face that
body-marks/hair-wounds/dry_face.py draws today, with other eyes in it.

There are no grades any more (user 2026-12-27: 「营养不良就不分档位了」), and nothing else changes (「就在原来的基础上调整一下就行了」) but one
fault: the mark under the eyes takes the colour of the form's own skin (the most frequent colour of a predator's atlas is that of its
wings, so theirs came out violet). The eyes are the `worn_*` drafts of author.py. Once chosen this goes into dry_face._drained.
"""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'body-marks/hair-wounds'))
import dry_face  # noqa: E402


def skin(model, atlas):
    """The colour of the body itself, one texel of the atlas."""
    part = next(part for part in model['parts'] if part['name'].endswith('body_surface'))
    u, v = model['vertices'][part['start']*8+3:part['start']*8+5]
    return atlas.convert('RGBA').getpixel((min(atlas.width-1, int(u*atlas.width)), min(atlas.height-1, int(v*atlas.height))))[:3]


def drained(model, atlas, sibling, eyes=None):
    """The resting face on the body's own skin colour; `eyes` is an atlas of the same form whose eyes it gets."""
    boxes, known, dry_face._skin = dry_face.face_boxes(model), dry_face._skin, lambda _: skin(model, atlas)
    try:
        out = dry_face.apply_style(atlas, boxes, 'neutral', 2, sibling)
    finally:
        dry_face._skin = known
    for name, box in boxes.items():
        if eyes is not None and name.startswith('face_eye_'):
            out.paste(eyes.crop(box), box[:2])
    return out
