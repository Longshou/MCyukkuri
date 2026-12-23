"""The swatches of the fine hair and headwear on every face atlas of a form.

The placement fit draws hair and headwear from its own 16 px swatches (standards/yukkuri-library/presentation/placement-fit,
styles/). A body has one atlas per face, so each of them carries the same sheet. Source atlases stay plain; whoever writes
textures/entity/<form>/ passes its atlas through stamped(), whoever reads one back as a source passes it through plain().
The remains (remains_*.png) carry the sheet in the colours of the death, painted by drafts/remains/build.py: they stay as they are.
Run as a script it puts changed sheets on the atlases that are already there (scripts/export_placement_fit.cjs does so);
--check only compares.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
from functools import cache
import io
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SHEETS = ROOT/'art/source/placement-fit/swatches'
ATLASES = ROOT/'src/main/resources/assets/mcyukkuri/textures/entity'
GRADED = 'remains_'


@cache
def sheet(form):
    """The form's sheet at atlas size, transparent where the plain atlas shows; None for a form without one."""
    path = SHEETS/(form+'.png')
    return Image.open(path).convert('RGBA') if path.is_file() else None


def region(form):
    """Mask of the atlas area the sheet owns: the bottom quarter, or the single cells of a 128 px atlas."""
    own = sheet(form)
    if own.width > 128:
        mask = Image.new('L', own.size)
        mask.paste(255, (0, 3*own.height//4, own.width, own.height))
        return mask
    return own.getchannel('A')


def starts_swatch(form, y):
    """Whether atlas row y is the top row of a swatch, for painters that follow a strand from top to bottom."""
    own = sheet(form)
    if own is None or own.width <= 128:
        return False
    down = y-3*own.height//4
    return down >= 0 and down%(own.height//16) == 0


def stamp(form, atlas):
    """atlas with the form's swatches."""
    own = sheet(form)
    if own is None:
        return atlas
    assert atlas.size == own.size, f'{form}: atlas {atlas.size}, swatches {own.size}'
    atlas = atlas.convert('RGBA')
    atlas.paste(own, mask=region(form))
    return atlas


def plain(form, atlas):
    """atlas without the form's swatches."""
    if sheet(form) is None:
        return atlas
    atlas = atlas.convert('RGBA')
    atlas.paste((0, 0, 0, 0), mask=region(form))
    return atlas


def stamped(form, data):
    """PNG bytes with the form's swatches; bytes that already carry them come back unchanged."""
    if sheet(form) is None:
        return data
    atlas = Image.open(io.BytesIO(data)).convert('RGBA')
    result = stamp(form, atlas.copy())
    if result.tobytes() == atlas.tobytes():
        return data
    buffer = io.BytesIO()
    result.save(buffer, format='PNG')
    return buffer.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    def refresh(path):
        old = path.read_bytes()
        new = stamped(path.parent.name, old)
        if new is not old and not args.check:
            path.write_bytes(new)
        return new is not old
    atlases = [path for own in sorted(SHEETS.glob('*.png')) for path in sorted((ATLASES/own.stem).glob('*.png'))
               if not path.name.startswith(GRADED)]
    for path in atlases:
        sheet(path.parent.name)  # load once, before the threads
    with ThreadPoolExecutor() as pool:
        stale = [path for path, changed in zip(atlases, pool.map(refresh, atlases)) if changed]
    if args.check and stale:
        raise SystemExit(f'{len(stale)} face atlases carry other swatches, first {stale[0].relative_to(ROOT).as_posix()}')
    print(f'{len(atlases)} face atlases '+('carry their swatches.' if args.check else f'({len(stale)} refreshed).'))


if __name__ == '__main__':
    main()
