"""Draws how hunger shows in the skin (body_wounds/hunger_<step>.png): cheeks that fall in, one picture per step of HungerLook.java.

Each picture hangs from the top of the body and is as wide as it (SurfaceMark.hunger), 52 pixels across, so a pixel is as large as
one of the face. The hollow bites in from both sides between the eyes and the jaw and covers the cheek slot: the game tints the pink
to the colour of the hollow (HungerLook.BLUSH_TINT), so it fades with it. One flat tone with a hard edge and the same on both sides:
dirt is a brown smear with specks, a wound is red.

    python art/props/body-marks/hunger.py [--check]
"""
from pathlib import Path
import io
import re
import sys

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT/'src/main/resources/assets/mcyukkuri/textures/props/body_wounds'
LOOK = ROOT/'src/main/java/io/github/longshou/mcyukkuri/body/HungerLook.java'
SIZE, SKIN, BLUSH = 52, (255, 231, 185), (244, 189, 164)
# Row -> how many pixels the hollow reaches in from the side.
HOLLOW = {22: 3, 23: 6, 24: 10, 25: 13, 26: 14, 27: 15, 28: 15, 29: 15, 30: 14, 31: 14, 32: 12, 33: 10, 34: 7, 35: 4}
FIRST = {row: reach-1 for row, reach in HOLLOW.items() if 23 <= row <= 33}
LAST = {21: 3, 22: 6, 23: 6, 24: 10, 25: 14, 26: 15, 27: 16, 28: 16, 29: 16, 30: 15, 31: 15, 32: 13, 33: 11, 34: 8, 35: 5, 36: 4}
# The hollow against the skin around it, which has lost its shine already.
STEPS = [(FIRST, (.965, .955, .94)), (HOLLOW, (.91, .89, .86)), (LAST, (.86, .835, .80))]


def tints(name):
    row = re.search(name+r'\s*=\s*\{([^}]*)\}', LOOK.read_text(encoding='utf-8'))[1]
    return [[int(colour, 16) >> shift & 255 for shift in (16, 8, 0)] for colour in row.split(',')]


def pictures():
    for step, ((hollow, shade), tint, blush) in enumerate(zip(STEPS, tints('SKIN_TINT'), tints('BLUSH_TINT')), 1):
        colour = tuple(round(skin*over/255*tone) for skin, over, tone in zip(SKIN, tint, shade))
        if step > 1:
            faded = [round(pink*over/255) for pink, over in zip(BLUSH, blush)]
            assert max(abs(a-b) for a, b in zip(faded, colour)) <= 12, f'BLUSH_TINT of step {step} does not meet the hollow {colour}: {faded}'
        image = Image.new('RGBA', (SIZE, SIZE))
        for row, reach in hollow.items():
            for x in range(reach):
                image.putpixel((x, row), colour+(255,))
                image.putpixel((SIZE-1-x, row), colour+(255,))
        data = io.BytesIO()
        image.save(data, 'PNG', optimize=True)
        yield OUT/f'hunger_{step}.png', data.getvalue()


if __name__ == '__main__':
    for path, data in pictures():
        if '--check' in sys.argv[1:]:
            assert path.read_bytes() == data, f'Outdated: {path.name}'
        else:
            path.write_bytes(data)
