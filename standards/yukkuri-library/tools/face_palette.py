"""Single source of truth for MCyukkuri face-part colours, per-species brow palette, and part rules.

All face authoring tools (`author_*.py`, `expressions/derived/faces.py`), character styling
(`character_appearance.py`, predator & rare-form builders), and the automated part checker
(`scripts/check_face_parts.py`) import colours, dimensions, and helpers from this module so
no script copies literal RGBA tuples or drifts off-palette.

Rendering contract:
  - Regular face textures render with Minecraft `RenderType.entityCutoutNoCull` (binary alpha
    cutoff at alpha >= 26, zero blending). Every face-part pixel MUST have alpha in {0, 255}.
  - Brows: 1 px opaque stroke (no 2x2 blocks), bangs-clear band y in [2, 5] on 17x6 tiles,
    compact non-arch calm shape (outer-tapered 5 px stroke, never echoing closed-eye curves) and
    clean monotonic worried slant, two emotional tiers (calm / angry+big-cry). Shared parts store
    canonical sentinel inks (`BROW_CALM_SOURCE` / `BROW_STRONG_SOURCE`); `recolor_brows()` maps
    them per species to hair-hue darkened inks (`SPECIES_BROWS`).
  - Mouth line: authored on 14x12 with 1 px outline (= 2 rt-px on 28x24), zero scale hacks.
    Soft/small mouths use warm brown (`MOUTH_SOFT_INK` #805044); wide-open mouths use deep
    brown (`MOUTH_OPEN_INK` #48352e).
  - Tears: one opaque outlined teal palette (`TEAR_PALETTE`: #97bac7 / #bee0e4 / #fff8e9). The slot also holds the one soft line
    under a tired eye (`TIRED_LINE`; user 2026-12-27).
  - Blush: one 7x3 (17 px) mirrored oval footprint (L=[2,1,9,4], R=[1,1,8,4]), zero
    geometry_offsets, 3 visible tiers + none (normal peach, happy pink, deep two-tone flush). A face gone pale has
    the pallor strokes in the same slot instead (`BLUSH_PALLOR`, footprint `PALLOR_*`; user 2026-12-26).
  - Drool: the colours of the tears, so that no fang is mistaken for it; it wells up inside the open mouth, breaks the lower lip
    and hangs on in the effect slot (user 2026-12-26).
"""
from pathlib import Path
import hashlib
import io
import json
from PIL import Image

LIB = Path(__file__).resolve().parents[1]

# ---------------------------------------------------------------------------
# Canonical RGBA colours (strictly binary alpha: 0 or 255)
# ---------------------------------------------------------------------------

# Primary dark outline & standard open-eye palette (Hakkei style)
INK = (72, 53, 46, 255)             # #48352e — eye outline, wide-open mouth, closed-eye lines, strong brow sentinel
SCLERA = (255, 248, 233, 255)       # #fff8e9 — eye white, highlights, teeth, tear glint
IRIS = (50, 41, 35, 255)            # #322923 — standard open-eye dark iris
EYE_GLOW = (118, 82, 57, 255)       # #765239 — warm brown lower-lid reflection
EYE_MID = (150, 112, 84, 255)       # #967054 — mid warm brown (sparkle / sukkiri_dazed)
EYE_LIGHT = (196, 158, 122, 255)    # #c49e7a — pale tan lower iris (sukkiri_dazed)
EYE_DIM_HI = (234, 212, 173, 255)   # #ead4ad — soft warm cream corner glint (neutral / horrified)
STAR_GOLD = (255, 232, 140, 255)    # #ffe88c — sparkle four-point star arms

# Matte-grey lifeless / dull / dead eye palette (low chroma so Alice/predator recolor skips them)
GREY_PUPIL = (52, 46, 42, 255)      # #342e2a — dark matte pupil
GREY_DARK = (86, 80, 74, 255)       # #56504a — dark matte grey top shadow / ring
GREY_MID = (114, 108, 100, 255)     # #726c64 — mid matte grey iris
GREY_LIGHT = (142, 135, 126, 255)   # #8e877e — light matte grey iris
GREY_PALE = (194, 187, 176, 255)    # #c2bbb0 — pale matte grey outer sclera rim

# Retained matte-grey / dying shades on existing dead_tongue, squashed, dying eyes
EYE_DEAD_DARK = (94, 88, 80, 255)    # #5e5850
EYE_DEAD_MID = (130, 124, 114, 255)  # #827c72
EYE_DEAD_LIGHT = (158, 152, 140, 255)  # #9e988c
EYE_DYING_DARK = (58, 44, 38, 255)   # #3a2c26
EYE_DYING_MID = (112, 92, 82, 255)   # #705c52
EYE_DYING_LIGHT = (168, 150, 138, 255)  # #a8968a

# Brows — canonical source sentinel inks stored in shared expressions/parts/ PNGs
BROW_CALM_SOURCE = (186, 142, 83, 255)  # #ba8e53 — calm tier sentinel in shared parts
BROW_STRONG_SOURCE = INK                 # #48352e — angry / big-cry tier sentinel in shared parts

# Per-species hair-hue darkened brow table (Round 4 Variant A: slightly softened calm vs crisp angry+big-cry)
SPECIES_BROWS = {
    'reimu':     {'calm': (0x6b, 0x61, 0x60, 255), 'strong': (0x2c, 0x27, 0x27, 255)},
    'marisa':    {'calm': (0xc5, 0x9e, 0x5c, 255), 'strong': (0x7c, 0x56, 0x20, 255)},
    'alice':     {'calm': (0xcb, 0xb1, 0x5e, 255), 'strong': (0x82, 0x69, 0x25, 255)},
    'patchouli': {'calm': (0x86, 0x69, 0xb2, 255), 'strong': (0x44, 0x2b, 0x6e, 255)},
    'chen':      {'calm': (0x9a, 0x6a, 0x5b, 255), 'strong': (0x54, 0x32, 0x28, 255)},
    'myon':      {'calm': (0x95, 0x9f, 0xab, 255), 'strong': (0x4b, 0x55, 0x63, 255)},
    'remilia':   {'calm': (0x7b, 0x96, 0xbf, 255), 'strong': (0x3a, 0x52, 0x7c, 255)},
    'flandre':   {'calm': (0xc9, 0x9f, 0x58, 255), 'strong': (0x7e, 0x55, 0x1d, 255)},
}

# Prior r1-r3 Option A calm inks retained in ALL_CALM_BROW_INKS so recolor_brows() stays idempotent on older atlases
LEGACY_CALM_BROW_INKS = frozenset({
    (0x50, 0x48, 0x48, 255), (0xba, 0x8e, 0x4a, 255), (0xbf, 0xa2, 0x4a, 255), (0x6c, 0x4d, 0x9c, 255),
    (0x84, 0x53, 0x44, 255), (0x81, 0x8b, 0x98, 255), (0x63, 0x80, 0xae, 255), (0xbc, 0x8e, 0x42, 255),
})

# Disjoint sets of all calm and strong brow inks (allows idempotent & transitive recoloring)
ALL_CALM_BROW_INKS = frozenset({BROW_CALM_SOURCE, *(v['calm'] for v in SPECIES_BROWS.values()), *LEGACY_CALM_BROW_INKS})
ALL_STRONG_BROW_INKS = frozenset({BROW_STRONG_SOURCE, *(v['strong'] for v in SPECIES_BROWS.values())})
assert not (ALL_CALM_BROW_INKS & ALL_STRONG_BROW_INKS), 'Calm and strong brow palettes must stay disjoint'

# Brow UV rectangles on all 24 runtime atlases (128 / 256 / 512 px atlases all share exact top-left coords)
BROW_BOXES = ((102, 0, 119, 6), (102, 6, 119, 12))

# Mouth palette
MOUTH_SOFT_INK = (128, 80, 68, 255)   # #805044 — soft/small mouths (neutral, puff, angry, frowns, smirks, small o)
MOUTH_OPEN_INK = INK                  # #48352e — wide-open mouths (cries, laughs, yawns, open_drool, biting)
MOUTH_CAVITY = (166, 84, 72, 255)     # #a65448 — interior mouth cavity
MOUTH_TONGUE = (220, 137, 116, 255)   # #dc8974 — tongue body
MOUTH_TONGUE_HI = (240, 170, 150, 255)  # #f0aa96 — tongue highlight
MOUTH_SOFT_FILL = (217, 122, 114, 255)  # #d97a72 — soft small pink fill (neutral / sleep)
MOUTH_TEETH = SCLERA                  # #fff8e9 — teeth / ivory fangs
MOUTH_DRY_DARK = (62, 46, 40, 255)    # #3e2e28 — desiccated corpse mouth outline (dry_dead)
MOUTH_DRY_MID = (90, 62, 56, 255)     # #5a3e38 — desiccated corpse mouth interior (dry_dead)

# Blush palette (3 visible levels + L0 empty)
BLUSH_NORMAL = (244, 189, 164, 255)      # #f4bda4 — L1 normal peach
BLUSH_HAPPY = (237, 173, 166, 255)       # #edada6 — L2 happy pink
BLUSH_FLUSH_OUT = (228, 134, 126, 255)   # #e4867e — L3 deep shy/embarrassed outer
BLUSH_FLUSH_CORE = (212, 108, 104, 255)  # #d46c68 — L3 deep shy/embarrassed 3 px core
BLUSH_PALLOR = (118, 124, 168, 255)      # #767ca8 — grey-blue strokes in place of the blush, the blood gone from the face

# Tears — single opaque outlined teal palette
TEAR_OUTLINE = (151, 186, 199, 255)  # #97bac7
TEAR_FILL = (190, 224, 228, 255)     # #bee0e4
TEAR_GLINT = SCLERA                  # #fff8e9
TEAR_PALETTE = (TEAR_OUTLINE, TEAR_FILL, TEAR_GLINT)
TIRED_LINE = EYE_LIGHT                # #c49e7a — the line under the eyes of a mother after a birth

# Sugar-water leak stream (the layers leak_spurt / leak_stream)
LEAK_CORE = (248, 236, 160, 255)     # #f8eca0
LEAK_EDGE = (158, 124, 58, 255)      # #9e7c3a
LEAK_SHINE = (255, 255, 244, 255)    # #fffff4

# ---------------------------------------------------------------------------
# Shared ASCII drawing palette (single-character keys used by author_*.py)
# ---------------------------------------------------------------------------
PALETTE = {
    'A': INK,
    'B': SCLERA,
    'C': IRIS,
    'D': EYE_DIM_HI,
    'E': EYE_GLOW,
    'F': EYE_MID,
    'G': EYE_LIGHT,
    'M': MOUTH_CAVITY,
    'T': MOUTH_TONGUE,
    'L': MOUTH_TONGUE_HI,
    'S': MOUTH_SOFT_FILL,
    'W': MOUTH_SOFT_INK,
    'Y': STAR_GOLD,
    'P': GREY_PUPIL,
    'H': GREY_DARK,
    'I': GREY_MID,
    'J': GREY_LIGHT,
    'K': GREY_PALE,
    'Q': BROW_CALM_SOURCE,
    'O': TEAR_OUTLINE,
    'U': TEAR_FILL,
}

# ---------------------------------------------------------------------------
# Slot dimensions, footprints, and allowed palettes (read by check_face_parts.py)
# ---------------------------------------------------------------------------
SLOT_SIZES = {
    'face_brow_left': (17, 6),
    'face_brow_right': (17, 6),
    'face_eye_left': (15, 12),
    'face_eye_right': (15, 12),
    'face_blush_left': (10, 6),
    'face_blush_right': (10, 6),
    'face_mouth': (14, 12),
    'face_tear_left': (15, 16),
    'face_tear_right': (15, 16),
    'face_effect_mouth': (14, 11),
}

BROW_CLEAR_Y_MIN = 2
BROW_CLEAR_Y_MAX = 5  # inclusive row index on 17x6 brow tile
BLUSH_LEFT_BBOX = (2, 1, 9, 4)
BLUSH_RIGHT_BBOX = (1, 1, 8, 4)
BLUSH_PIXEL_COUNT = 17
PALLOR_LEFT_BBOX = (3, 1, 8, 5)
PALLOR_RIGHT_BBOX = (2, 1, 7, 5)
PALLOR_PIXEL_COUNT = 10
MAX_OPEN_EYE_COLORS = 6
# Emotion large-eye tier: one 11x11 round eye with a full 1 px INK outline (user: special large eyes keep this tier)
LARGE_EYE_SIZE = (11, 11)
LARGE_EYE_FACES = frozenset({'sparkle', 'pin_cry', 'pin_cry_b', 'tongue_cry', 'tongue_cry_b', 'dry_dead'})

ALLOWED_BROW_COLORS = frozenset({BROW_CALM_SOURCE, BROW_STRONG_SOURCE})
ALLOWED_BLUSH_COLORS = frozenset({BLUSH_NORMAL, BLUSH_HAPPY, BLUSH_FLUSH_OUT, BLUSH_FLUSH_CORE, BLUSH_PALLOR})
ALLOWED_MOUTH_COLORS = frozenset({
    MOUTH_SOFT_INK, MOUTH_OPEN_INK, MOUTH_CAVITY, MOUTH_TONGUE, MOUTH_TONGUE_HI,
    MOUTH_SOFT_FILL, MOUTH_TEETH, MOUTH_DRY_DARK, MOUTH_DRY_MID, TEAR_OUTLINE, TEAR_FILL,  # the last two: drool on the lip
})
ALLOWED_EYE_COLORS = frozenset({
    INK, SCLERA, IRIS, EYE_GLOW, EYE_MID, EYE_LIGHT, EYE_DIM_HI, STAR_GOLD,
    GREY_PUPIL, GREY_DARK, GREY_MID, GREY_LIGHT, GREY_PALE,
    EYE_DEAD_DARK, EYE_DEAD_MID, EYE_DEAD_LIGHT,
    EYE_DYING_DARK, EYE_DYING_MID, EYE_DYING_LIGHT,
})
ALLOWED_TEAR_COLORS = frozenset({*TEAR_PALETTE, TIRED_LINE})
ALLOWED_EFFECT_COLORS = frozenset({*TEAR_PALETTE, LEAK_CORE, LEAK_EDGE, LEAK_SHINE})

ALLOWED_SLOT_COLORS = {
    'face_brow_left': ALLOWED_BROW_COLORS,
    'face_brow_right': ALLOWED_BROW_COLORS,
    'face_blush_left': ALLOWED_BLUSH_COLORS,
    'face_blush_right': ALLOWED_BLUSH_COLORS,
    'face_mouth': ALLOWED_MOUTH_COLORS,
    'face_eye_left': ALLOWED_EYE_COLORS,
    'face_eye_right': ALLOWED_EYE_COLORS,
    'face_tear_left': ALLOWED_TEAR_COLORS,
    'face_tear_right': ALLOWED_TEAR_COLORS,
    'face_effect_mouth': ALLOWED_EFFECT_COLORS,
}

# Standard reusable part hash prefixes (expressions/parts/<sha20>.png)
STD_PARTS = {
    'no_tear': 'd114c9609a',
    'no_effect': 'fd1165af5d',
    'no_blush': '0fa6d9dedc',
    'blush_normal_l': '83cd598f7e',
    'blush_normal_r': 'bd95916065',
    'blush_happy_l': '4f872d58d2',
    'blush_happy_r': '1890bec72e',
    'blush_flush_l': 'cef8e0a1eb',
    'blush_flush_r': '088dd556db',
    'eye_neutral': 'd126c585f0',
    'eye_blank': '8b678087ea',
    'eye_happy': '2a7e89ac7d',
    'eye_sleep': '5977a2811d',
    'eye_horrified': '6662f16214',
    'eye_dull_orig': '6b26a19b89',
    'eye_squeeze_l': 'f0a73afebc',
    'eye_squeeze_r': '2fe4bd43ff',
    'brow_soft_calm_l': '9130e65ac1',
    'brow_soft_calm_r': '7b11ed6965',
    'brow_relaxed_calm_l': '4fad638936',
    'brow_relaxed_calm_r': '392d690175',
    'brow_flat_calm': 'f79412805b',
    'brow_soft_tall_calm_l': 'ace1a83a25',
    'brow_soft_tall_calm_r': 'e422dc0686',
    'brow_flat_tall_calm': '2ed8519c2f',
    'brow_worry_calm_l': 'e77797ddf6',
    'brow_worry_calm_r': '2209438ee6',
    'brow_worry_strong_l': '5419c05d5a',
    'brow_worry_strong_r': 'a9426c8b40',
    'brow_angry_strong_l': '4a98859cf9',
    'brow_angry_strong_r': 'b264b54ca9',
    'brow_worry_tall_calm_l': '4d217992a9',
    'brow_worry_tall_calm_r': '92ada608be',
    'brow_worry_tall_strong_l': '76defdc561',
    'brow_worry_tall_strong_r': 'b75685439f',
    'brow_angry_tall_strong_l': 'b75685439f',
    'brow_angry_tall_strong_r': '76defdc561',
    'mouth_puff': '79524c304e',
    'mouth_pursed': '1defe93861',
    'mouth_neutral': 'a7b8b23ed0',
    'mouth_angry': '57a99722f1',
    'mouth_open_scowl': 'd92c4a641d',
    'mouth_open_smile': '288585a94c',
}

# ---------------------------------------------------------------------------
# Species brow mapping & atlas helpers
# ---------------------------------------------------------------------------

def brow_species_for(model_id):
    """Map any runtime model or character ID to its base hair-palette species in SPECIES_BROWS."""
    if not model_id:
        return None
    ident = model_id.lower()
    if ident in SPECIES_BROWS:
        return ident
    for prefix, species in (
        ('house_reimu', 'reimu'),
        ('house_marisa', 'marisa'),
        ('reimu_', 'reimu'),
        ('marisa_', 'marisa'),
        ('chen_', 'chen'),
        ('myon_', 'myon'),
    ):
        if ident == prefix or ident.startswith(prefix):
            return species
    return None


def recolor_brows(atlas, model_id):
    """Idempotently repaint opaque calm/strong brow pixels to model_id's Option A species brow inks.

    Leaves fade/corpse/deibu-mature brow colours untouched and never alters transparent pixels.
    """
    species = brow_species_for(model_id)
    if species is None:
        return atlas
    target = SPECIES_BROWS[species]
    calm_rgba = target['calm']
    strong_rgba = target['strong']
    out = atlas.convert('RGBA')
    px = out.load()
    w, h = out.size
    for x0, y0, x1, y1 in BROW_BOXES:
        if x1 > w or y1 > h:
            continue
        for y in range(y0, y1):
            for x in range(x0, x1):
                c = px[x, y]
                if c[3] == 0:
                    continue
                if c in ALL_CALM_BROW_INKS:
                    if c != calm_rgba:
                        px[x, y] = calm_rgba
                elif c in ALL_STRONG_BROW_INKS:
                    if c != strong_rgba:
                        px[x, y] = strong_rgba
    return out


# ---------------------------------------------------------------------------
# Part authoring helpers (shared by author_*.py)
# ---------------------------------------------------------------------------

def read_json(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def encode_part(im):
    """Hash raw RGBA bytes to expressions/parts/<sha20>.png and return (rel_path, png_bytes)."""
    rgba = im.convert('RGBA')
    name = 'expressions/parts/' + hashlib.sha256(rgba.tobytes()).hexdigest()[:20] + '.png'
    buf = io.BytesIO()
    rgba.save(buf, format='PNG')
    return name, buf.getvalue()


def draw_grid(rows, palette=None):
    """Draw an RGBA Image from an ASCII grid using `palette` (defaults to shared PALETTE)."""
    pal = PALETTE if palette is None else palette
    h, w = len(rows), len(rows[0])
    assert all(len(r) == w for r in rows), 'Inconsistent ASCII grid row widths'
    im = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, key in enumerate(row):
            if key != '.':
                rgba = pal[key]
                assert rgba[3] in (0, 255), f'Partial alpha disallowed in face parts: {rgba}'
                im.putpixel((x, y), rgba)
    return im


def mirror_lr(im):
    return im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)


def mirror_pair(im):
    """Return (left_im, horizontally_mirrored_right_im) so paired slots never copy an un-mirrored tile."""
    return im, mirror_lr(im)


def recolor_opaque(im, rgba):
    """Repaint every opaque pixel of `im` to `rgba` (asserting binary alpha)."""
    assert rgba[3] in (0, 255), f'Partial alpha disallowed: {rgba}'
    src = im.convert('RGBA')
    out = Image.new('RGBA', src.size, (0, 0, 0, 0))
    spx, opx = src.load(), out.load()
    for y in range(src.height):
        for x in range(src.width):
            if spx[x, y][3] > 0:
                opx[x, y] = rgba
    return out


def replace_colors(im, mapping):
    """Replace exact RGBA (or RGB) keys in `im` according to `mapping`, preserving transparency."""
    out = im.convert('RGBA').copy()
    px = out.load()
    for y in range(out.height):
        for x in range(out.width):
            c = px[x, y]
            if c[3] == 0:
                continue
            if c in mapping:
                px[x, y] = mapping[c]
            elif c[:3] in mapping:
                px[x, y] = mapping[c[:3]]
    return out


def part_path(prefix):
    """Resolve a hash prefix in expressions/parts/ to its library-relative path."""
    matches = sorted((LIB / 'expressions/parts').glob(prefix + '*.png'))
    assert len(matches) == 1, f'Expected unique part matching {prefix}, found {len(matches)}'
    return 'expressions/parts/' + matches[0].name
