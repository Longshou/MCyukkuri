"""Worn on-body textures for client/CareWearRenderer and client/LeashLoopRenderer: the single leaf of the leaf swaddle, the
cloth swaddle's fabric tiles and trim sheet, and the lead's rope tile.

Drawn here in the vanilla item style of supplies.py (hue-shifted local ramps, the outline is the darkest step of its own
material, no black, no anti-aliasing, no partial alpha). Nothing is copied from vanilla files.

swaddle_leaf_wear.png, 32x256: one broad leaf at the four stages of a neglected wrap (STAGES, 64 rows each: fresh, soiled,
dry yellow-brown, hard brown), each clean in its first 32 rows and stool-stained in the next 32 (the same pixels mixed towards the
stage's stool tone, outline kept; stage 1 only in one patch round the middle). u runs from the petiole (x 0-4, a two-pixel stalk on rows 15-16) to the pointed tip at
x 31; v runs across the blade, midrib on row 16. The renderer lays it as a diaper: petiole and blade base at the anus on the
back, the broadest part under the body, the tip up over the front outlet below the mouth (CareWearRenderer.leafWrap).

swaddle/<fabric>.png, 16x16 seamless tiles wrapped with GL_REPEAT at two texels per model unit: knit, cotton and fleece are
near-white and take the style's vertex colour; tiger, gingham and floral carry their own colours (tint white).

swaddle_trim.png, 64x64 cutout sheet of the non-repeating parts, each mapped whole onto one quad: lace frill scallop, ribbon
bow, pompom (near-white, tinted per style), rubber sole, strap, pouch, tiger mark (own colours) and a 5x7 capital alphabet
(white) for the letter style. TRIM records each rectangle; the renderer's UV constants follow it.

leash_rope.png, 16x16 tile of the lead's braid in the vanilla lead's look, for the rope loop and back knot that
LeashLoopRenderer draws round a leashed body: a brown ramp rising along the (x + y) diagonal, its crest repeating every
eight texels, with a darker shadow line crossing it every seven texels along x (ROPE_PITCH, LEASH_ROPE_SHADOW). Drawn from
this ramp alone; no vanilla lead pixels.

raincoat_wear.png, 256x256: the hooded raincoat that pose/RaincoatShell wraps round the body, a cell for each kind (raincoat_sheet; the
rectangles of pose/RaincoatTailor follow it).

Run this file to rewrite the snapshots in art/props/pet-goods/; scripts/export_pet_goods_icons.py ships them to
textures/misc/. --check is read-only.
"""
import argparse, io, math, random, sys
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
SNAPSHOT = ROOT / 'art/props/pet-goods'

# ---- ramps (dark -> light) ------------------------------------------------------------------------------------------
LEAF = ['#24481a', '#33661f', '#447f27', '#579a30', '#74b443', '#98cc5e', '#bfe08a']
PETIOLE = ['#5a5a1e', '#7f8a2c', '#a3ad45']
STAIN = (168, 130, 64)    # muted brownish yellow of stool soaked into a leaf
ROPE = ['#534232', '#594736', '#685038', '#6e553c', '#7e6245', '#846749', '#907150', '#967654']
ROPE_PITCH = (1, 1, 3, 5, 7, 7, 5, 3)    # braid crest step at (x + y) % 8
LEASH_ROPE_SHADOW = 7                    # the braid's shadow line crosses the crest every seven texels along x


def rgba(c):
    if isinstance(c, str):
        return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) + (255,)
    if len(c) == 4:
        return tuple(c)
    return tuple(c) + (255,)


def grey(v):
    return (v, v, v, 255)


def png(img):
    out = io.BytesIO()
    img.save(out, 'PNG', optimize=True)
    return out.getvalue()


# ---- leaf -----------------------------------------------------------------------------------------------------------
MID = 16          # midrib row
BLADE0 = 5        # first blade column; columns 0-4 carry the petiole
NICKS = {(12, True): 1.8, (13, True): 1.2, (23, False): 1.5}   # irregular bites in the margin


def half_width(x, top):
    """Blade half width above (top) or below the midrib at column x: a rounded base, broadest a little before the middle (the
    part that lies under the body), tapering to a point at x 31; a tooth standing a pixel proud every fourth column and a few irregular bites."""
    t = (x - BLADE0 + .5) / (32 - BLADE0)
    if t <= 0 or t >= 1:
        return -1
    shape = math.sin(math.pi * t ** .82) ** .7 * (1 - .4 * max(0, t - .66) / .34)
    w = (12.6 if top else 12.2) * shape + (.5 if top else -.4) * (t - .5)
    if (x + (0 if top else 2)) % 4 == 0 and .06 < t < .95:
        w += 1.0                                                # teeth stand one pixel proud of the margin
    return w - NICKS.get((x, top), 0)


def leaf_steps():
    """The fresh leaf as ramp steps: blade pixels -> step (0 outline .. 6 midrib), the margin band, and the petiole pixels -> petiole step."""
    inside = set()
    for x in range(32):
        for top in (True, False):
            w = half_width(x, top)
            if w < 0:
                continue
            for d in range(0, 16):
                y = MID - d if top else MID + d
                if 0 <= y < 32 and d <= w + .3:
                    inside.add((x, y))
    rng = random.Random(41)
    colour, margin = {}, set()
    for x, y in inside:
        d = abs(y - MID)
        w = half_width(x, y < MID)
        step = 3
        if w - d < 2.2:
            step = 2                                            # a darker band along the margin rounds the blade
            margin.add((x, y))
        if y < MID and d < 5 and x < 20:
            step = 4                                            # soft sheen on one side of the midrib
        if rng.random() < .05:
            step += rng.choice((-1, 1))
        colour[(x, y)] = max(1, min(4, step))
    # side veins, alternating, angled towards the tip and fading before the margin
    for x0, top in ((8, True), (10, False), (14, True), (16, False), (20, True), (22, False), (25, True), (27, False)):
        for k in range(1, 12):
            x, y = x0 + round(k * 1.4), MID - k if top else MID + k
            if (x, y) not in inside or half_width(x, top) - k < 2:
                break
            colour[(x, y)] = 5
    for x in range(BLADE0 - 1, 31):                             # midrib, lightest, a darker step towards the tip
        if (x, MID) in inside or x < BLADE0:
            colour[(x, MID)] = 6 if x < 22 else 5
    # outline: the darkest step on the outer margin, one lighter where the blade meets the light (upper side)
    outline = set()
    for x, y in inside:
        out = [(x + dx, y + dy) not in inside for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))]
        if any(out):
            colour[(x, y)] = 1 if (out[3] and y < MID and not out[0]) else 0
            outline.add((x, y))
    petiole = {}
    for x in range(0, BLADE0):                                  # the petiole: a two-pixel stalk running into the midrib
        petiole[(x, MID - 1)] = 2 if x < 4 else 1
        petiole[(x, MID)] = 1
    petiole[(0, MID - 1)] = 1; petiole[(0, MID)] = 0
    return inside, colour, margin - outline, outline, petiole


def crease(colour, inside, outline, rng, count):
    """Dry crinkles: short dark folds running across the blade, each with a lit pixel on its tip side, kept off the outline and midrib."""
    blade = sorted(p for p in inside if p not in outline and p[1] != MID and p[0] > BLADE0 + 1)
    for _ in range(count):
        x, y = rng.choice(blade)
        dy = 1 if y > MID else -1
        for k in range(rng.choice((2, 3, 3, 4))):
            p, lit = (x + (k // 2) * rng.choice((0, 1)), y + dy * k), None
            if p not in inside or p in outline or p[1] == MID:
                break
            colour[p] = 1
            lit = (p[0] + 1, p[1])
            if lit in inside and lit not in outline and lit[1] != MID:
                colour[lit] = min(6, colour[lit] + 1)


# Leaf stages of a neglected wrap (FEATURES 树叶襁褓; art decision swaddle-neglect, palette A): 0 fresh, 1 soiled (yellowing margin, the
# stool soaked in as one patch), 2 dry yellow-brown with a darker dry edge and crinkles, 3 hard brown, crinkled, a taut sheen under the body.
DRY = ['#3e2c10', '#5a4318', '#77601f', '#94802a', '#ac9a36', '#c4b24c', '#dacb76']
HARD = ['#2a170a', '#3f2410', '#563217', '#6c401d', '#835226', '#9a6634', '#b4834c']
PETIOLE_DRY = ['#4a3c16', '#6b5a22', '#8c7a34']
PETIOLE_HARD = ['#563217', '#6c401d', '#835226']           # not darker than the blade: the stalk stands off the back under the hair
# A drying leaf curls back from its edge (art decision wp-eu full pass): from stage 2 the front blade, which CareWearRenderer.leafWrap lays
# from x 16 (u .5) up the front, ends in a level edge at CURL_TOP of the body height, below the mouth, with a pale curled rim and no midrib
# on the front. Its height at row share s and margin e is the renderer's RISE e^2 (1 - s) + CUP_BASE + (LEAF_FRONT - CUP_BASE) s^2.
CURL_STAGE, CURL_TOP, FRONT_X, RISE, CUP_BASE, LEAF_FRONT = 2, .13, 16, .22, .015, .22


def front_height(x, y):
    s, e = (x + .5 - FRONT_X) / (32 - FRONT_X), (y + .5) / 32 * 2 - 1
    return RISE * e * e * (1 - s) + CUP_BASE + (LEAF_FRONT - CUP_BASE) * s * s


def curl(colour):
    """Cut the front blade to a level edge, give the cut edge a pale rim and drop the midrib's light line on the front face."""
    front = [p for p in colour if p[0] >= FRONT_X]
    for p in front:
        if front_height(*p) > CURL_TOP:
            del colour[p]
    for x, y in [p for p in colour if p[0] >= FRONT_X]:
        if y == MID:
            colour[(x, y)] = 3
        if any((x + dx, y + dy) not in colour and x + dx >= FRONT_X and front_height(x + dx, y + dy) > CURL_TOP
               for dx, dy in ((1, 0), (0, 1), (0, -1))):
            colour[(x, y)] = 6
STAGES = (  # ramp, petiole ramp, margin mix towards DRY, crinkles, margin darker by, sheen, stain colour, stain amount, patch only
    (LEAF, PETIOLE, 0, 0, 0, False, STAIN, (.6, .75), False),
    (LEAF, PETIOLE, .45, 0, 0, False, STAIN, (.78, .9), True),
    (DRY, PETIOLE_DRY, 0, 9, 1, False, (128, 92, 40), (.4, .5), False),
    (HARD, PETIOLE_HARD, 0, 15, 1, True, (74, 46, 24), (.12, .18), False),
)


def mix(a, b, k):
    return tuple(round(x * (1 - k) + y * k) for x, y in zip(a[:3], b[:3])) + (255,)


def leaf_cell(stage):
    ramp, petiole_ramp, yellow, creases, edge, sheen = STAGES[stage][:6]
    inside, colour, margin, outline, petiole = leaf_steps()
    rng = random.Random(70 + stage)
    if creases:
        crease(colour, inside, outline, rng, creases)
    for p in margin:
        colour[p] = max(1, colour[p] - edge)                    # the drying edge goes first
    if sheen:                                                   # stretched taut over the swollen bottom: one step lighter under the body
        for x, y in inside:
            if 11 <= x <= 17 and 2 <= abs(y - MID) <= 7 and (x, y) not in outline and colour[(x, y)] != 1:
                colour[(x, y)] = min(5, colour[(x, y)] + 1)
    if stage >= CURL_STAGE:
        curl(colour)
    cell = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    for xy, step in colour.items():
        c = rgba(ramp[step])
        if yellow and (xy in margin or xy in outline):
            c = mix(c, rgba(DRY[step]), yellow)
        cell.putpixel(xy, c)
    for xy, step in petiole.items():
        cell.putpixel(xy, rgba(petiole_ramp[step]))
    return cell


def stained(cell, stage):
    """The same leaf with the stool soaked in, keeping its own light and dark steps: through the whole blade, or (stage 1) one patch round
    the middle of the blade, so the first soiling reads as a stain rather than a different leaf."""
    tone, (lo, hi), patch = STAGES[stage][6:9]
    out = cell.copy()
    rng = random.Random(5 + stage)
    for x in range(cell.width):
        for y in range(cell.height):
            r, g, b, a = cell.getpixel((x, y))
            if a == 0:
                continue
            if patch:
                reach = 7 + 1.5 * math.sin(x * 1.3) + rng.random()
                if abs(y - MID) > reach or x < BLADE0 + 3:
                    continue
            k = lo + (hi - lo) * rng.random()
            lum = (r + g + b) / 3 / 105
            out.putpixel((x, y), tuple(min(255, round((c * (1 - k) + s * k * lum))) for c, s in zip((r, g, b), tone)) + (255,))
    return out


def leaf_sheet():
    sheet = Image.new('RGBA', (32, 64 * len(STAGES)), (0, 0, 0, 0))
    for stage in range(len(STAGES)):
        leaf = leaf_cell(stage)
        sheet.paste(leaf, (0, 64 * stage)); sheet.paste(stained(leaf, stage), (0, 64 * stage + 32))
    return sheet


# ---- fabric tiles (16x16, seamless) ----------------------------------------------------------------------------------
def tile(draw):
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            img.putpixel((x, y), rgba(draw(x, y)))
    return img


KNIT = ["3434", "2323", "4343", "1212"]           # fine garter knit: soft horizontal ridges with small offset stitch bumps


def knit(x, y):
    return grey((226, 236, 244, 250, 255)[int(KNIT[y % 4][x % 4])])


def cotton(x, y):
    """Plain fine weave: a faint diagonal twill."""
    return grey(240 if (x + y) % 4 == 0 else 248 if (x - y) % 8 == 3 else 253)


def fleece(x, y):
    """Soft pile: two-texel tufts, mostly light, a few shaded ones."""
    rng = random.Random((x // 2) * 31 + (y // 2) * 7 + 3)
    tuft = rng.randrange(6)
    return grey((236, 244, 248, 252, 255, 255)[tuft] - (4 if (x + y) % 2 else 0))


TIGER = ['#7a3a12', '#b0561a', '#e08a2a', '#f2aa3c', '#fbc865']
TIGER_STRIPES = [  # two broad tapered stripes per tile, slanting; '.' fur
    ".......aAa......",
    "......aAAa......",
    "......AAAa......",
    ".....aAAa.......",
    ".....AAAa.......",
    ".....AAa........",
    ".....AAa........",
    ".....Aa.........",
    ".....a.....aAa..",
    "..........aAAa..",
    "..........AAAa..",
    ".........aAAa...",
    ".........AAAa...",
    ".........AAa....",
    ".........Aa.....",
    "........aAa.....",
]


def tiger(x, y):
    ch = TIGER_STRIPES[y][x]
    if ch == 'A':
        return TIGER[0]
    if ch == 'a':
        return TIGER[1]
    return TIGER[3] if (x * 3 + y * 5) % 11 else TIGER[4] if y % 2 else TIGER[2]


GINGHAM = {'none': '#f8f8f4', 'one': '#a9c1e6', 'both': '#5f82c6'}


def gingham(x, y):
    a, b = (x // 4) % 2 == 0, (y // 4) % 2 == 0
    c = GINGHAM['both'] if a and b else GINGHAM['one'] if a or b else GINGHAM['none']
    if c == GINGHAM['none'] and (x + y) % 2 == 0:
        return '#f0f0ea'
    return c


FLORAL_BASE = ['#f2ebd8', '#fbf6e8']
FLORAL = [  # small scattered flowers: pink and blue five-petal heads with a yellow centre, a few green leaves
    "................",
    "..p.............",
    ".pyp.........g..",
    "..p.........gg..",
    "...g............",
    "..........b.....",
    ".........byb....",
    "..........b.....",
    ".....gg...g.....",
    "................",
    "..............p.",
    ".b...........pyp",
    "byb...........p.",
    ".b....p.........",
    "...g.pyp........",
    "......p.........",
]
FLORAL_COLOURS = {'p': '#e889a6', 'b': '#7fa6e0', 'y': '#f4cc4a', 'g': '#78ae5a'}


def floral(x, y):
    ch = FLORAL[y][x]
    return FLORAL_COLOURS[ch] if ch in FLORAL_COLOURS else FLORAL_BASE[(x + y * 3) % 5 != 0]


FABRICS = {'knit': knit, 'cotton': cotton, 'fleece': fleece, 'tiger': tiger, 'gingham': gingham, 'floral': floral}


# ---- trim sheet (64x64 cutout) ---------------------------------------------------------------------------------------
# name: (x, y, w, h). The renderer's TRIM constants are these rectangles divided by 64.
TRIM = {'frill': (0, 0, 16, 8), 'bow': (16, 0, 16, 12), 'mark': (32, 0, 16, 16), 'pouch': (48, 0, 16, 16),
        'pompom': (0, 8, 8, 8), 'sole': (8, 8, 8, 8), 'strap': (0, 16, 8, 8), 'letters': (0, 32, 64, 32)}

FRILL = [  # gathered band on top, lace body with eyelets, a scalloped lower edge ('.' transparent)
    "2222222222222222",
    "4343434343434343",
    "4444444444444444",
    "44.4444.4444.444",
    "4444444444444444",
    "3444444434444443",
    ".34444443344443.",
    "..333333..3333..",
]
BOW = [  # ribbon bow: two loops, a knot, two tails
    ".11..........11.",
    "1441........1441",
    "14431......13441",
    "144331....133441",
    "1443321111233441",
    "1443332442333441",
    "1433332442333341",
    ".133321441233331",
    "..11113443111111",
    "......14331.....",
    ".....1431.131...",
    ".....11.....11..",
]
POMPOM = [
    "..1221..",
    ".134431.",
    "13444431",
    "24444442",
    "23444432",
    "13344331",
    ".123321.",
    "..1111..",
]
GREYS = {'1': 150, '2': 190, '3': 222, '4': 250}
SOLE = ['#2e3036', '#41444b', '#575b63']
STRAP = ['#6a4a2a', '#94693c', '#b68a54']
POUCH = [  # a canvas pouch with a rounded flap and a button
    "................",
    "................",
    "..oooooooooooo..",
    ".oLLLLLLLLLLLLo.",
    ".oLmmmmmmmmmmdo.",
    ".oLmmmmmmmmmmdo.",
    ".ooddmmmmmmddoo.",
    ".oLooddbbddoodo.",
    ".oLmmmooBoommdo.",
    ".oLmmmmmmmmmmdo.",
    ".oLmmmmmmmmmmdo.",
    ".oLmmmmmmmmmmdo.",
    ".oLmmmmmmmmmmdo.",
    ".oddmmmmmmmmddo.",
    "..oooooooooooo..",
    "................",
]
POUCH_COLOURS = {'o': '#6b5232', 'd': '#9a7a4c', 'm': '#c8a874', 'L': '#e0c696', 'b': '#e85a4a', 'B': '#a8322a'}
MARK = [  # the tiger's forehead mark of EH34 (a vertical stroke crossed by three bars), dark brown on transparent
    "................",
    ".......aa.......",
    ".......AA.......",
    "..aAAAAAAAAAAa..",
    "...aaaaAAaaaa...",
    ".......AA.......",
    "...aAAAAAAAAa...",
    "....aaaAAaaa....",
    ".......AA.......",
    "..aAAAAAAAAAAa..",
    "...aaaaAAaaaa...",
    ".......AA.......",
    ".......Aa.......",
    ".......a........",
    "................",
    "................",
]
FONT = {  # 5x7 bold capitals for the letter style (EH34's initial-lettered clothes); one glyph per 8x8 cell, A..Z
    'A': ["01110", "11011", "11011", "11111", "11011", "11011", "11011"],
    'B': ["11110", "11011", "11011", "11110", "11011", "11011", "11110"],
    'C': ["01111", "11000", "11000", "11000", "11000", "11000", "01111"],
    'D': ["11110", "11011", "11011", "11011", "11011", "11011", "11110"],
    'E': ["11111", "11000", "11000", "11110", "11000", "11000", "11111"],
    'F': ["11111", "11000", "11000", "11110", "11000", "11000", "11000"],
    'G': ["01111", "11000", "11000", "11011", "11011", "11011", "01111"],
    'H': ["11011", "11011", "11011", "11111", "11011", "11011", "11011"],
    'I': ["11111", "01110", "01110", "01110", "01110", "01110", "11111"],
    'J': ["00111", "00011", "00011", "00011", "11011", "11011", "01110"],
    'K': ["11011", "11011", "11110", "11100", "11110", "11011", "11011"],
    'L': ["11000", "11000", "11000", "11000", "11000", "11000", "11111"],
    'M': ["10001", "11011", "11111", "10101", "10001", "10001", "10001"],
    'N': ["10001", "11001", "11101", "10111", "10011", "10001", "10001"],
    'O': ["01110", "11011", "11011", "11011", "11011", "11011", "01110"],
    'P': ["11110", "11011", "11011", "11110", "11000", "11000", "11000"],
    'Q': ["01110", "11011", "11011", "11011", "11011", "11110", "01111"],
    'R': ["11110", "11011", "11011", "11110", "11100", "11110", "11011"],
    'S': ["01111", "11000", "11000", "01110", "00011", "00011", "11110"],
    'T': ["11111", "01110", "01110", "01110", "01110", "01110", "01110"],
    'U': ["11011", "11011", "11011", "11011", "11011", "11011", "01110"],
    'V': ["11011", "11011", "11011", "11011", "11011", "01110", "00100"],
    'W': ["10001", "10001", "10001", "10101", "11111", "11011", "10001"],
    'X': ["11011", "11011", "01110", "00100", "01110", "11011", "11011"],
    'Y': ["11011", "11011", "11011", "01110", "01110", "01110", "01110"],
    'Z': ["11111", "00011", "00110", "01100", "11000", "11000", "11111"],
}


def trim_sheet():
    sheet = Image.new('RGBA', (64, 64), (0, 0, 0, 0))

    def put(name, rows, colour):
        x0, y0, _, _ = TRIM[name]
        for y, line in enumerate(rows):
            for x, ch in enumerate(line):
                c = colour(ch, x, y)
                if c is not None:
                    sheet.putpixel((x0 + x, y0 + y), rgba(c))
    put('frill', FRILL, lambda ch, x, y: grey({'2': 205, '3': 228, '4': 252}[ch]) if ch != '.' else None)
    put('bow', BOW, lambda ch, x, y: grey(GREYS[ch]) if ch != '.' else None)
    put('pompom', POMPOM, lambda ch, x, y: grey(GREYS[ch]) if ch != '.' else None)
    put('sole', ["0" * 8] + ["2" * 8] + ["1" * 8] + ["11011011"] * 2 + ["1" * 8] * 2 + ["0" * 8],
        lambda ch, x, y: SOLE[int(ch)])
    put('strap', ["01111110"] * 8, lambda ch, x, y: STRAP[0] if ch == '0' else STRAP[2] if y % 3 == 0 else STRAP[1])
    put('pouch', POUCH, lambda ch, x, y: POUCH_COLOURS.get(ch))
    put('mark', MARK, lambda ch, x, y: TIGER[0] if ch == 'A' else TIGER[1] if ch == 'a' else None)
    mx, my, _, _ = TRIM['mark']                                 # a cream rim keeps the mark readable over the striped fur
    for y in range(16):
        for x in range(16):
            if MARK[y][x] == '.' and any(0 <= x + dx < 16 and 0 <= y + dy < 16 and MARK[y + dy][x + dx] != '.'
                                         for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                sheet.putpixel((mx + x, my + y), rgba('#fbe3b8'))
    x0, y0, _, _ = TRIM['letters']
    for n, (letter, rows) in enumerate(sorted(FONT.items())):
        cx, cy = x0 + n % 8 * 8 + 1, y0 + n // 8 * 8
        for y, line in enumerate(rows):
            for x, ch in enumerate(line):
                if ch == '1':
                    sheet.putpixel((cx + x, cy + y), grey(255))
                    for dx, dy in ((1, 0), (0, 1)):     # a shaded rim on the lower right gives the stitched letter some depth
                        nx, ny = x + dx, y + dy
                        inside = 0 <= ny < 7 and 0 <= nx < 5 and rows[ny][nx] == '1'
                        if not inside and cx + nx < x0 + 64 and cy + ny < y0 + 32 and sheet.getpixel((cx + nx, cy + ny))[3] == 0:
                            sheet.putpixel((cx + nx, cy + ny), grey(178))
    return sheet


def leash_rope():
    """The braid tile: each texel takes the crest step of its diagonal, one step darker on the shadow line."""
    image = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            step = ROPE_PITCH[(x + y) % 8] - ((x + 4 * y) % LEASH_ROPE_SHADOW == 0)
            image.putpixel((x, y), rgba(ROPE[step]))
    return image


def cold_stiff_ice():
    """64x64 translucent bevelled ice-shell atlas (2x2 tiles of 32x32): clean ice (0,0) and chisel crack stages 1..3."""
    sheet = Image.new('RGBA', (64, 64))
    # Base frosted translucent ice tile (32x32): clearer oval center so the frozen face reads cleanly, frosted rim + diagonal ice glints.
    base = Image.new('RGBA', (32, 32))
    for y in range(32):
        for x in range(32):
            edge = min(x, y, 31 - x, 31 - y)
            # Subtle deterministic crystalline variation (no external RNG)
            h = ((x * 73 ^ y * 151 ^ (x + y) * 37) & 15) - 7
            # Distance from center face window
            dx = (x - 15.5) / 11.0
            dy = (y - 16.0) / 10.5
            r2 = dx * dx + dy * dy
            if edge == 0:
                r, g, b, a = 242, 251, 255, 212
            elif edge == 1:
                r, g, b, a = 218, 241, 253, 182
            elif edge == 2:
                r, g, b, a = 198, 232, 249, 146
            else:
                # Clearer face window in the center, subtly frostier toward the outer frame
                a = 84 if r2 < 0.72 else (98 if r2 < 1.15 else 118)
                r = 186 + h // 2
                g = 228 + h // 2
                b = 248 + (h // 3)
                # Crisp Minecraft-style diagonal ice specular streaks (avoiding the center face oval)
                d1 = x + y
                if (d1 in (12, 13) and 4 <= x <= 10) or (d1 in (16,) and 5 <= x <= 11):
                    r, g, b, a = 242, 252, 255, 178
                elif (d1 in (46, 47) and 21 <= x <= 27) or (d1 in (42,) and 20 <= x <= 26):
                    r, g, b, a = 236, 250, 255, 162
                elif (x - y) in (17, 18) and 21 <= x <= 27 and 3 <= y <= 9:
                    r, g, b, a = 232, 248, 255, 152
            base.putpixel((x, y), (max(0, min(255, r)), max(0, min(255, g)), max(0, min(255, b)), a))

    # Jagged chisel fracture polylines in 32x32 tile space for stages 1, 2, 3 (cumulative, high-contrast fissure + bright frost stress edge).
    cracks_1 = [
        [(28, 4), (24, 7), (21, 9), (18, 12), (16, 13)],
        [(24, 7), (23, 11), (25, 14)],
        [(4, 26), (8, 23), (11, 22), (13, 19)],
    ]
    cracks_2 = cracks_1 + [
        [(16, 13), (12, 15), (9, 14), (5, 16), (3, 18)],
        [(18, 12), (19, 17), (22, 20), (26, 24), (28, 27)],
        [(13, 19), (16, 21), (15, 25), (17, 29)],
        [(12, 4), (13, 8), (15, 11), (16, 13)],
    ]
    cracks_3 = cracks_2 + [
        [(3, 6), (7, 9), (10, 11), (12, 15)],
        [(29, 16), (25, 17), (22, 20)],
        [(21, 9), (26, 11), (29, 10)],
        [(9, 14), (8, 19), (8, 23)],
        [(19, 17), (16, 21), (21, 24), (20, 29)],
        [(11, 22), (14, 26), (10, 29)],
    ]

    def bresenham(p0, p1):
        x0, y0 = p0
        x1, y1 = p1
        dx, dy = abs(x1 - x0), -abs(y1 - y0)
        sx, sy = (1 if x0 < x1 else -1), (1 if y0 < y1 else -1)
        err = dx + dy
        pts = []
        while True:
            pts.append((x0, y0))
            if x0 == x1 and y0 == y1:
                break
            e2 = 2 * err
            if e2 >= dy:
                err += dy; x0 += sx
            if e2 <= dx:
                err += dx; y0 += sy
        return pts

    def apply_cracks(tile_im, lines, stage):
        out = tile_im.copy()
        core = set()
        for poly in lines:
            for a, b in zip(poly, poly[1:]):
                core.update(bresenham(a, b))
        # Subtle cloudy frost stress halo around fractures at stages 2..3
        if stage >= 2:
            for cx, cy in core:
                for ox in (-2, -1, 0, 1, 2):
                    for oy in (-2, -1, 0, 1, 2):
                        if ox * ox + oy * oy > 2:
                            continue
                        nx, ny = cx + ox, cy + oy
                        if 1 <= nx < 31 and 1 <= ny < 31 and (nx, ny) not in core:
                            pr, pg, pb, pa = out.getpixel((nx, ny))
                            boost = 22 if stage == 2 else 42
                            out.putpixel((nx, ny), (min(255, pr + 22), min(255, pg + 14), min(255, pb + 6), min(220, pa + boost)))
        # Bright frost-white splinter highlight offset by (+1, +1)
        glint = (248, 254, 255, 225 if stage == 1 else (238 if stage == 2 else 248))
        for cx, cy in core:
            nx, ny = cx + 1, cy + 1
            if 1 <= nx < 31 and 1 <= ny < 31 and (nx, ny) not in core:
                out.putpixel((nx, ny), glint)
        # Deep crisp glacial fissure core
        fissure = (54, 96, 136, 228) if stage == 1 else ((42, 80, 118, 240) if stage == 2 else (32, 66, 104, 250))
        for cx, cy in core:
            if 0 <= cx < 32 and 0 <= cy < 32:
                out.putpixel((cx, cy), fissure)
        return out

    sheet.paste(base, (0, 0))
    sheet.paste(apply_cracks(base, cracks_1, 1), (32, 0))
    sheet.paste(apply_cracks(base, cracks_2, 2), (0, 32))
    sheet.paste(apply_cracks(base, cracks_3, 3), (32, 32))
    return sheet


OILCLOTH = ['#b8860c', '#dcaa14', '#f0c81e', '#fcdc30', '#ffe95c', '#fff4a4']   # beeswaxed leather, dyed yellow: lemon, not the gold of blond hair
BINDING = ['#6e3a14', '#8e5020', '#ac682e', '#c8843e']                             # the undyed leather of its bound edges
COAT_LINING = ['#5e3c14', '#7a5220', '#946a2e']
PEG = ['#3c2414', '#5c3a1e', '#7c5430', '#a0744a']
# Each kind's own colour (dark -> light) on its bound openings, buttons, piping and gusset, in the order of RaincoatTailor.KINDS.
COAT_KINDS = {'reimu': ['#7e1620', '#b8242e', '#dc4a4c', '#f4a49a'], 'marisa': ['#22222e', '#34344a', '#50506e', '#a4a4c0'],
              'alice': ['#24408c', '#3a62bc', '#6490dc', '#b4d0f4'], 'chen': ['#1e6428', '#2f8a38', '#58b454', '#b0e09c'],
              'patchouli': ['#4c2c7c', '#6f48a8', '#9874cc', '#d4bcec'], 'myon': ['#1c5c58', '#2e8478', '#5cb09c', '#bce4d4'],
              'remilia': ['#9c3460', '#cc5484', '#ec88ac', '#fcccdc'], 'flandre': ['#8c1c20', '#c43028', '#ec6a3c', '#fcc08c']}
CELL_W, CELL_H = 128, 64
# charts and small parts of a cell {x, y, w, h}, as in RaincoatTailor
WALL, SKIRT, CROWN, FRONT = (0, 0, 108, 24), (0, 24, 120, 10), (0, 34, 42, 28), (42, 34, 44, 14)
EDGE_ROW = 21                                              # the row of the wall chart at the hood's lower edge

PRINT = {  # the print's own colours: soft enough to stay quiet from afar
    'g': '#5ea044', 'G': '#7cc058', 'h': '#a4dc78', 'd': '#3c7434', 'w': '#fbfbee', 'k': '#2c3424', 'p': '#f09a7c',        # frog, leaves
    's': '#b4582c', 'S': '#e08a4c', 'r': '#f8c284', 'b': '#fbeec4', 'c': '#d4a860',                                       # snail
    'o': '#5c9cc4', 'O': '#90cbe4', 'W': '#e4f6fa', 'y': '#dcaa14'}                                                        # drops, stitches
FROG = [
    '..ddd...ddd..',
    '.dhhhd.dhhhd.',
    '.dhwkdddwkhd.',
    '.dGwkGGGwkGd.',
    'dGGGGGGGGGGGd',
    'dGpGdGGGdGpGd',
    'dGGGGdddGGGGd',
    '.dGGGGGGGGGd.',
    '.gdhhhhhhhdg.',
    'dGGdddddddGGd',
    '.dd.......dd.']
SNAIL = [
    '...sssss....k.k',
    '..sSSSSSs...b.b',
    '.sSSrrrSSs..b.b',
    '.sSrrSSrSs.cbbc',
    '.sSrSSrrSs.bbkb',
    '.sSrrrrSSs.bbbb',
    '.sSSSSSSss.bbb.',
    '..ssssssssbbbb.',
    'cbbbbbbbbbbbb..',
    '.cccccccccc....']
LILY = [
    '..ddd..dd..',
    '.dGGGd.dGd.',
    'dGhGGGdGhGd',
    'dGGGhGGGGGd',
    'dGGGGGhGGGd',
    '.dGGGGGGGd.',
    '..ddddddd..']
LEAFLET = ['..dd', '.dGd', 'dGd.', 'gd..']
DROP = ['..o..', '.oOo.', 'oWOOo', 'oOOOo', '.ooo.']
DROPLET = ['.o.', 'oWo', 'oOo', '.o.']


def taiji(size=11):
    """The yin-yang orb in Reimu's colour and white."""
    half, rows = size / 2, []
    for y in range(size):
        line = ''
        for x in range(size):
            dx, dy = x + .5 - half, y + .5 - half
            far, up, down = math.hypot(dx, dy), math.hypot(dx, dy + half / 2), math.hypot(dx, dy - half / 2)
            red = up < half / 2 or dx > 0 and down >= half / 2
            line += '.' if far > half else '0' if far > half - 1 else 'w' if up < .9 else '1' if down < .9 or red else 'w'
        rows.append(line)
    return rows


# Each kind's badge; digits are steps of its own colour (0 dark .. 3 pale).
BADGES = {
    'reimu': taiji(),
    'marisa': ['.....0.....', '....0w0....', '....0w0....', '00000w00000', '0wwwwwwwww0', '.0wwwwwww0.', '..0wwwww0..', '..0ww0ww0..', '.0ww0.0ww0.', '.000...000.'],
    'alice': ['.000.....000.', '02220...02220', '0232200022320', '0223221222220', '0222201022220', '0222001002220', '.000.010.000.', '....02220....', '...0220220...', '...000.000...'],
    'chen': ['...00...00...', '..0110.0110..', '..0110.0110..', '00.00...00.00', '0110.....0110', '0110.000.0110', '.00.01110.00.', '...0112110...', '..011111110..', '..011111110..', '...0000000...'],
    'patchouli': ['...0000....', '.00wwr0....', '.0wwr0.....', '0wwr0...0..', '0wwr0..0w0.', '0wwr0...0..', '0wwwr0...0.', '.0wwwr000w0', '.00wwwwww0.', '...000000..'],
    'myon': ['....111....', '..11www1...', '.1wwwwww1..', '1wwkwwkww1.', '1wwwwwwww1.', '1wpwwwwpw11', '.1wwwwwwww1', '..11wwww11.', '....1111...'],
    'remilia': ['.0.........0.', '010..0.0..010', '0110010100110', '0111011101110', '0111w111w1110', '0110111110110', '010.01110.010', '.0...010...0.', '......0......'],
    'flandre': ['..0.....0.....0..', '.0r0...0O0...0h0.', '0rwr0.0OWO0.0hwh0', '0rrr0.0OOO0.0hhh0', '.0r0...0O0...0h0.', '..0.....0.....0..']}
BADGE_ROW = {'marisa': 14, 'patchouli': 14, 'remilia': 16, 'flandre': 16, 'chen': 8}     # the middle row of the badge on the back; the ribbon hides Reimu's back, hers is on the crown
PATCH = ['yoyoyoyoyoyoy', 'oWOOWOOWOOWOo', 'yOooOooOooOoy', 'oOooOooOooOoo', 'yWOOWOOWOOWOy', 'oOooOooOooOoo', 'yOooOooOooOoy', 'oWOOWOOWOOWOo', 'yOooOooOooOoy',
         'oOooOooOooOoo', 'yoyoyoyoyoyoy']
COAT_PRINTS = ('pond', 'lily', 'patches')                  # three tries (card demo-raincoat-r3): frog, snail and drops, lily leaves, checked patches; the first is worn


def coat_cell(kind, style):
    """One kind's cell: the cloth with its print, then the small parts. The print keeps clear of what comes out of this kind: the ribbon,
    the wings and tails and the cap's frill; the animals sit on the sides, the badge on the back."""
    cell = Image.new('RGBA', (CELL_W, CELL_H), rgba(OILCLOTH[3]))
    own = COAT_KINDS[kind]
    winged = kind in ('remilia', 'flandre')

    def put(x, y, colour):
        if 0 <= x < CELL_W and 0 <= y < CELL_H:
            cell.putpixel((x, y), rgba(colour))

    def stamp(rows, cx, cy, flip=False):
        wide, high = len(rows[0]), len(rows)
        for y, line in enumerate(rows):
            for x, ch in enumerate(line[::-1] if flip else line):
                if ch != '.':
                    put(cx - wide // 2 + x, cy - high // 2 + y, own[int(ch)] if ch.isdigit() else PRINT[ch])

    def fill(x0, y0, w, h, colour):
        for y in range(h):
            for x in range(w):
                put(x0 + x, y0 + y, colour(x, y))
    middle, turn = WALL[2] // 2, SKIRT[1] + SKIRT[3]
    # the seam over the crown and down the back, and the stitches over the cape's edge
    for y in range(CROWN[3]):
        put(CROWN[2] // 2, CROWN[1] + y, OILCLOTH[1 if y % 3 else 3])
    for y in range(EDGE_ROW):
        put(middle, y, OILCLOTH[1 if y % 3 else 3])
    for x in range(WALL[2]):
        if x % 4 < 2:
            put(x, EDGE_ROW - 2, OILCLOTH[1])
    side, low = 36, 15 if kind in ('marisa', 'patchouli', 'remilia', 'flandre') else 12     # lower under a brim or a frill
    if style == 'pond':
        stamp(FROG, middle + side, low); stamp(SNAIL, middle - side, low, True)
        if not winged:
            stamp(LEAFLET, middle + 20, 15); stamp(LEAFLET, middle - 20, 15, True)
        if low == 12:
            stamp(DROPLET, middle + 25, 8); stamp(DROPLET, middle - 25, 8)
        for x in range(4, SKIRT[2], 8):
            stamp(DROP if x // 8 % 2 else DROPLET, x, turn - 5)
    elif style == 'lily':
        stamp(LILY, middle + side - 5, 14); stamp(LILY, middle + side + 6, 8, True); stamp(LILY, middle - side + 5, 14, True); stamp(LILY, middle - side - 6, 8)
        for x in range(3, SKIRT[2], 6):
            stamp(LEAFLET, x, turn - 4, x // 6 % 2 == 1)
    else:
        stamp(PATCH, middle + side, low); stamp(PATCH, middle - side, low)
        for x in range(SKIRT[2]):
            put(x, turn - 6 + (1, 0, 0, 1, 2, 2)[x % 6], PRINT['o'])
    badge = BADGES[kind]
    if kind == 'reimu':
        stamp(badge, CROWN[2] // 2, CROWN[1] + 11)
    else:
        stamp(badge, middle, BADGE_ROW.get(kind, 11))
    # the crown between the badge and the border: two drops
    if style == 'pond' and kind in ('reimu', 'alice', 'myon'):
        for x, y in ((-12, 8), (12, 8), (-9, 19), (9, 19)):
            stamp(DROPLET, CROWN[2] // 2 + x, CROWN[1] + y)
    # borders: the leather with the kind's piping, the hem, the collar, the binding of the openings
    fill(42, 48, 44, 4, lambda x, y: own[2] if y == 0 else BINDING[(3, 3, 2, 1)[y]] if not (y == 2 and x % 4 == 1) else BINDING[1])
    fill(42, 52, 44, 4, lambda x, y: BINDING[(3, 2, 2, 1)[y] if not (y == 1 and x % 4 == 3) else 1])
    fill(42, 56, 44, 4, lambda x, y: OILCLOTH[(4, 3, 3, 1 if x % 4 < 2 else 3)[y]])
    fill(42, 60, 44, 4, lambda x, y: own[(1, 2, 2 if x % 4 else 0, 0)[y]])
    fill(86, 34, 20, 16, lambda x, y: own[3] if x % 7 in (2, 3, 4) else own[2])
    fill(106, 34, 8, 8, lambda x, y: COAT_LINING[1 if (x + y) % 5 else 2])
    fill(114, 34, 8, 8, lambda x, y: PEG[3 if y == 1 else 0 if y in (0, 7) else 1 if x in (2, 5) else 2])
    fill(122, 34, 6, 8, lambda x, y: PEG[1 if y % 4 else 2])
    fill(106, 42, 8, 8, lambda x, y: own[0] if y > 4 or x > 4 else own[3] if (x, y) == (1, 1) else own[0] if (x, y) in ((1, 3), (3, 1), (3, 3)) else own[2] if y < 2 or x == 0 else own[1])
    fill(114, 42, 8, 8, lambda x, y: COAT_LINING[0] if (x + 2 * y) % 5 else '#4a2e10')
    fill(86, 50, 24, 12, lambda x, y: OILCLOTH[1] if y == 9 and x % 4 < 2 else OILCLOTH[4] if x in (7, 8) and 2 < y < 8 else OILCLOTH[3])
    fill(110, 50, 16, 8, lambda x, y: own[1] if y == 7 else own[2] if y == 6 or x in (0, 15) else OILCLOTH[1] if y == 4 and x % 4 < 2 else OILCLOTH[4])
    return cell


def raincoat_sheet(style=COAT_PRINTS[0]):
    """The raincoat of pose/RaincoatShell and pose/RaincoatTailor, 256x256: one cell of 128x64 for each kind (two a row), all with one
    layout. The charts are the resting cloth unrolled at three texels a unit: the hood's walls (the middle of the back in the middle, the
    cape's edge at EDGE_ROW), the sides and back of the skirt down to the hem, the crown seen from above, the front of the skirt."""
    sheet = Image.new('RGBA', (2 * CELL_W, 4 * CELL_H))
    for n, kind in enumerate(COAT_KINDS):
        sheet.paste(coat_cell(kind, style), (n % 2 * CELL_W, n // 2 * CELL_H))
    return sheet


def outputs():
    out = {SNAPSHOT / 'swaddle_leaf_wear.png': png(leaf_sheet()), SNAPSHOT / 'swaddle_trim.png': png(trim_sheet()),
           SNAPSHOT / 'leash_rope.png': png(leash_rope()), SNAPSHOT / 'cold_stiff_ice.png': png(cold_stiff_ice()),
           SNAPSHOT / 'raincoat_wear.png': png(raincoat_sheet())}
    for name, draw in FABRICS.items():
        out[SNAPSHOT / 'swaddle' / f'{name}.png'] = png(tile(draw))
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    sys.path.insert(0, str(ROOT / 'scripts'))
    from asset_export_checks import check_output, preserve_equivalent_png
    changed = []
    files = outputs()
    for path, content in files.items():
        content = preserve_equivalent_png(path, content)
        if not check_output(path, content):
            changed.append(path.relative_to(ROOT).as_posix())
            if not args.check:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(content)
    if args.check and changed:
        raise SystemExit('Wear texture snapshot differs: ' + ', '.join(changed))
    print(f'Wear textures: {len(files)}; ' + ('match.' if args.check else f'{len(changed)} files written.'))


if __name__ == '__main__':
    main()
