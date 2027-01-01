"""Offline preview generator and review inbox CLI; run `<subcommand> --help` for options.

Outputs go to main `.local/previews/<topic>/` (override via `MCYUKKURI_PREVIEWS`; requires Pillow + Node.js,
plus local ffmpeg under `.local/tools/video-decode/` for video/capture). Run `scripts/serve_review.py` (default port
8767) to view locally. Subcommands:
    strip <topic> --model M --clip C --times 0s,5t,... [--beats FILE] [--view AZ EL] [--wall X Z DIST]
        [--yaw DEG...] [--hat-prop ID --hat-form F] [--hull ID [--hull-rock]] [--partner M [--partner-yaw DEG]
        [--partner-to X Y Z] [--step S]] [--face/--face-preset/--texture/--draft-clip] [--before REF]   # self-check only;
        # refuses --decision; --step plays the --times as consecutive frames, so a hat follows its neighbour as in the game
    video <topic> [--model reimu marisa] --clip C [--sequence A,B,... [--transition-ticks N --compare-snap]]
        [--before REF | --before-rev REV] [--camera X Y Z R] [--append] [--decision Q | --verdict-item "label|question"]
        [--no-inbox] [--by "MODEL · EFFORT"]   # one verdict control per section under its question; --verdict-item replaces
        # them with one per listed form; --append continues the numbering; supports world-motion suffixes
        # `clip~turn|hop|walk` (pose/cli/PreviewMotion.java); writes generator meta
        # --scene FILE: staged takes side by side with their own draft clips, bodies and props; an actor may carry `faces`
        # ([[second, face], ...], drafts included), a section `one_film` (all cameras in one)
    faces <topic> --pair "label|clip|old_face|new_face[|time]" [--model reimu marisa] [--before-rev REV]
                    [--child SCALE] [--cover "image|caption"]   # new faces may be ids of drafts/face-parts: shown beside the face used there now
        [--decision Q] [--no-inbox] [--by "MODEL · EFFORT"]   # one verdict control per pair under its question; standard
        # before/after expression page with generator meta
    capture <topic> --source <view-dir> [--ticks A B --crop X Y W H --zoom Z] [--compare <dir>] [--decision Q]
    motion <topic> [--storyboard/--animatic/--strip/--capture/--review] [--decision Q]
    collection <topic> --source <dir> [--decision Q | --verdict-item "label|question"... --by "MODEL · EFFORT"]
        # --verdict-item: one per file in name order, each under its video with its own verdict control
    viewer <topic> --model M --clip C [--expression E] [--decision Q]   # live 3D snapshot link
    moment <ID> [--model M] [--paper-cover]   # direct live player.html?entry=<ID> link
    kit | hub   # expression/symbol usage kit or refresh live player catalog
    inbox add <ID> --title T --decision Q [--entry E [--no-video] | --url U] [--kind review|motion|art|decision|playtest]
        [--by "MODEL · EFFORT"] [--look-only] [--questions-json FILE] [--scene ID]   # --by is required for art/review
        # cards and shown under the title; enforces preview.py faces|video generator meta on comparison pages, rolls
        # `demo-*` into the demos rollup card, atomically updates & verifies index.html
    inbox video <ID> [--fps N]   # (re)render a player card's smooth MP4 (scripts/player_video.mjs; add --entry does it too)
    inbox set-by <ID> <BY> | inbox remove <ID> | inbox prune [--dry-run] | verdicts
        # remove an entry, remove every demo/playtest card whose current verdict is a pass (a demo's verdict stays with its
        # video; a hands-on card's carries over between identical-content runtimes) plus a per-item review card whose items
        # all pass, or dump decision choices, per-item review records, the current playtest verdicts & the latest records JSON
"""
import argparse
import base64
from contextlib import contextmanager, nullcontext
from functools import cache
import html
from html.parser import HTMLParser
import json
import math
import os
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from urllib.parse import urlencode

from PIL import Image, ImageDraw, ImageFont, ImageOps

import busy
import headless_server as server
from serve_review import REVIEW_BASE

ROOT = Path(__file__).resolve().parents[1]
SHARED = Path(subprocess.check_output(
    ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=ROOT,
    text=True).strip()).parent
OUT = Path(os.environ.get('MCYUKKURI_PREVIEWS', SHARED / '.local/previews')).resolve()
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
STYLE = 'body{font:16px/1.6 sans-serif;margin:24px;background:#222;color:#eee}a{color:#8cf}img,video{max-width:100%}figure{margin:16px 0}pre{white-space:pre-wrap}iframe{width:100%;height:80vh}small{color:#bbb}'
REVIEW_STYLE = (
    'body{font-family:sans-serif;background:#f4f1ea;margin:24px;color:#222}'
    'h1{font-size:22px}h2{margin:36px 0 6px;font-size:20px}p{margin:4px 0 12px}'
    'table{border-collapse:collapse}td,th{padding:6px 14px;text-align:center}'
    'th{font-weight:normal;color:#555}td.n{font-weight:bold;text-align:right}'
    'img{image-rendering:pixelated;display:block}video{display:block;max-width:100%}'
    '.item-q{font-size:17px;margin:12px 0 4px;white-space:pre-line}'
    '.timeline{margin:8px 0 0;padding-left:20px;color:#555;font-size:14px;text-align:left}'
    # On a phone a table turns into one column and its videos and pictures shrink to it.
    '@media(max-width:700px){body{margin:12px}table,tbody,tr,td,th{display:block}tr:first-child th:empty{display:none}'
    'td,th{padding:4px 0}td.n{text-align:left}video,img{width:100%;height:auto}}'
)
REVIEW_BG = '#f2ede4'
ALLOWED_REVIEW_GENERATORS = {'preview.py faces': 'art', 'preview.py video': 'motion'}
E = html.escape


def font(size):
    """Shared CJK lookup for preview layouts."""
    for name in ('C:/Windows/Fonts/msyh.ttc', '/System/Library/Fonts/STHeiti Medium.ttc',
                 '/Library/Fonts/Arial Unicode.ttf', '/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc'):
        if Path(name).is_file():
            return ImageFont.truetype(name, size)
    raise RuntimeError('Install a CJK font for preview labels')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def atomic_write_text(path, text):
    path = Path(path)
    tmp = path.with_name(path.name + '.tmp')
    tmp.write_text(text, encoding='utf-8')
    os.replace(tmp, path)


def write_json(path, value):
    atomic_write_text(path, json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def page(title, body):
    return (f'<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>{E(title)}</title>'
            f'<style>{STYLE}</style><body><a href="../index.html">预览总入口</a><h1>{E(title)}</h1>{body}</body></html>')


def decision_questions(value):
    if not value:
        return []
    raw = [value] if isinstance(value, str) else list(value)
    return [item.strip() for item in raw if item and item.strip()]


def decision_summary(questions):
    if not questions:
        return None
    if len(questions) == 1:
        return questions[0]
    return ' '.join(f'{i}. {q}' for i, q in enumerate(questions, 1))


ITEM_DECISION = '每一项下面单独点“通过／不通过”，不通过时写一句备注即可；没意见的可以不点，回头再看。'


def item_questions(value):
    """Per-item questions of a faces/video page, without the old “（通过／不通过）” suffix."""
    return [q.replace('（通过／不通过）', '').strip() for q in decision_questions(value)]


def verdict_item_questions(value):
    """`--verdict-item "label|question"` rows that replace a video page's per-section controls."""
    items = []
    for raw in value or ():
        label, sep, question = raw.partition('|')
        label, question = label.strip(), question.replace('（通过／不通过）', '').strip()
        if not sep or not label or not question:
            raise ValueError(f'--verdict-item is "label|question": {raw}')
        items.append((label, question))
    return items


def question_at(questions, index):
    """The question above item `index`: one per item, or the single page-wide question for every item."""
    if not questions:
        return ''
    return questions[0] if len(questions) == 1 else questions[index] if index < len(questions) else ''


def verdict_control(topic, number, kind, title, question):
    above = f'<p class="item-q"><b>{E(question)}</b></p>\n' if question else ''
    return (above + f'<div data-verdict-id="{E(topic, quote=True)}.{number}" data-kind="{kind}" '
            f'data-title="{E(title[:80], quote=True)}"></div>\n')


def verdict_item_block(topic, items, first):
    """The `--verdict-item` rows of a video page: one control per form shown, in place of per-section controls."""
    if not items:
        return ''
    block = '<h2>逐项判定</h2>' if len(items) > 1 else ''
    return block + ''.join(verdict_control(topic, number, 'motion', label, question)
                           for number, (label, question) in enumerate(items, first))


def review_page(title, body, generator):
    return (f'<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
            f'<meta name="generator" content="{E(generator, quote=True)}">'
            f'<title>{E(title)}</title><link rel="stylesheet" href="/preview/review/verdicts.css">'
            f'<style>{REVIEW_STYLE}</style>'
            f'<body><h1>{E(title)}</h1>{body}'
            f'<script type="module" src="/preview/review/verdicts.js"></script></body></html>')


def zh_labels():
    """Chinese names for models, clips and faces from the packaged runtime metadata."""
    model_names, clip_names, face_names = {}, {}, {}
    vc_path = ASSETS / 'yukkuri_presentation/viewer_catalog.json'
    if vc_path.is_file():
        vc = read(vc_path)
        model_names.update(vc.get('models', {}))
        for fam in vc.get('families', ()):
            for cid, label in fam.get('clips', ()):
                clip_names[cid] = label
    # A clip kept in the library only (a second version shown for comparison) has its name in the recipe.
    for cid, clip in read(ROOT / 'standards/yukkuri-library/motions/variants/lore/recipe.json')['clips'].items():
        if 'library_only' in clip:
            clip_names.setdefault(cid, clip.get('label', cid))
    fl_path = ASSETS / 'yukkuri_presentation/face_library.json'
    if fl_path.is_file():
        fl = read(fl_path)
        for fid, entry in fl.get('labels', {}).items():
            if isinstance(entry, list) and len(entry) >= 2:
                face_names[fid] = entry[1]
            elif isinstance(entry, str):
                face_names[fid] = entry
    return model_names, clip_names, face_names


def media(path, caption='', loop=False):
    name = E(path, quote=True)
    tag = (f'<video{" autoplay loop muted" if loop else ""} controls preload="metadata" src="{name}"></video>'
           if Path(path).suffix.lower() in ('.mp4', '.webm')
           else f'<img loading="lazy" src="{name}" alt="{E(caption)}">')
    return f'<figure>{tag}<figcaption>{E(caption)}</figcaption></figure>'


def valid_topic(value):
    if not re.fullmatch(r'[a-zA-Z0-9][a-zA-Z0-9_-]*', value) or value in ('models', 'library', 'scenes', 'inbox', 'playtest'):
        raise argparse.ArgumentTypeError('topic must be a non-reserved English ID')
    return value


@contextmanager
def staging(topic):
    """Keep the current topic intact on any input/render/encode failure."""
    tmp = ROOT / '.local/tmp'
    tmp.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='preview-', dir=tmp) as directory:
        stage = Path(directory)
        yield stage
        target = OUT / topic
        target.mkdir(parents=True, exist_ok=True)
        # Keep authoring inputs and original references; replace only this invocation's outputs.
        for source in stage.iterdir():
            if source.is_file():
                temporary = target / (source.name + '.tmp')
                shutil.copy2(source, temporary)
                os.replace(temporary, target / source.name)


def sheet(images, labels, target, columns=4, cell=(360, 260)):
    w, h = cell
    result = Image.new('RGB', (w * min(columns, len(images)), (h + 32) * math.ceil(len(images) / columns)), '#eee8dd')
    draw = ImageDraw.Draw(result)
    label_font = font(17)
    for i, (image, label) in enumerate(zip(images, labels)):
        x, y = i % columns * w, i // columns * (h + 32)
        thumb = ImageOps.contain(image, cell)
        result.paste(thumb, (x + (w-thumb.width)//2, y), thumb if thumb.mode == 'RGBA' else None)
        draw.text((x+6, y+h+4), label, font=label_font, fill='#222')
    result.save(target)


def timed(value):
    match = re.fullmatch(r'(\d+(?:\.\d+)?)(s|t|ticks?)?', value.strip())
    if not match:
        raise ValueError(f'Bad beat time: {value!r}; use seconds (0.5s) or ticks (10t)')
    number = float(match[1])
    return number / 20 if match[2] and match[2] != 's' else number


def beat_times(args):
    if args.beats:
        rows = [line.split('#', 1)[0].strip() for line in Path(args.beats).read_text(encoding='utf-8').splitlines()]
        values = [row.split(maxsplit=1)[0] for row in rows if row]
    else:
        values = args.times.split(',')
    times = [timed(v) for v in values]
    if not times or any(b <= a for a, b in zip(times, times[1:])):
        raise ValueError('Bad beat time: times must be nonempty and strictly increasing')
    return times


def actor(model, prop, clip, offset, root=ROOT):
    assets = root/'src/main/resources/assets/mcyukkuri'
    path = Path(prop) if prop and prop.endswith('.json') else assets / ('yukkuri_props' if prop else 'yukkuri') / f'{prop or model}.json'
    data = read(path)
    if prop:
        textures = []
        for part in data['parts']:
            ref = part.get('texture', f'mcyukkuri:textures/props/{prop}.png')
            namespace, relative = ref.split(':', 1)
            base = assets if namespace == 'mcyukkuri' else Path(os.environ.get(
                'MCYUKKURI_VANILLA', SHARED / '.local/vanilla-ref/tex/assets/minecraft'))
            uv = [data['vertices'][i*8+3:i*8+5] for i in range(part['start'], part['start']+part['count'])]
            low = [math.floor(min(v[c] for v in uv)) for c in range(2)]
            extent = [max(1, math.ceil(max(v[c] for v in uv))-low[c]) for c in range(2)]
            textures.append((base / relative, part.get('tint'), low, extent))
    else:
        textures = [(assets / 'textures/entity' / model / 'neutral.png', None, [0, 0], [1, 1])]
    return dict(id=prop or model, prop=bool(prop), path=str(path), clip=clip, offset=offset,
                scale=1.5 if model in ('reimu_deibu', 'reimu_wasa_deibu') and not prop else 1), textures


def _archive_git_rev(rev, work_dir, models=None, flag='--before'):
    """Archive only the renderer inputs (skipping 47k+ sounds) at a Git commit into work_dir/checkout."""
    result = subprocess.run(['git', 'rev-parse', '--verify', rev + '^{commit}'], cwd=ROOT,
                            text=True, capture_output=True)
    if result.returncode:
        raise ValueError(f'{flag} is not a valid Git commit: {rev}')
    commit = result.stdout.strip()
    assets_prefix = 'src/main/resources/assets/mcyukkuri'
    folders = ['yukkuri', 'yukkuri_presentation', 'yukkuri_props', 'textures/block', 'textures/misc', 'textures/props']
    if models:
        folders.extend(f'textures/entity/{m}' for m in dict.fromkeys(models) if m)
    else:
        folders.append('textures/entity')
    candidates = [f'{assets_prefix}/{folder}' for folder in folders] + ['standards/yukkuri-library/runtime/render.js']
    existing = subprocess.check_output(['git', 'ls-tree', '--name-only', commit, '--', *candidates],
                                       cwd=ROOT, text=True).splitlines()
    if not existing:
        raise ValueError(f'{flag} {rev} contains no renderer assets')
    archive = work_dir / 'source.tar'
    subprocess.run(['git', 'archive', '--format=tar', '--output', str(archive), commit, '--', *existing],
                   cwd=ROOT, check=True)
    root = work_dir / 'checkout'
    root.mkdir()
    with tarfile.open(archive) as source:
        source.extractall(root, filter='data')
    archive.unlink()
    return root


@contextmanager
def before_rev_checkout(rev, topic, models=None):
    """Keep each comparison's renderer inputs local to its worktree."""
    tmp = ROOT/'.local/tmp'
    tmp.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=tmp, prefix=f'{topic}-before-') as work:
        yield _archive_git_rev(rev, Path(work), models=models, flag='--before-rev')


def before_checkout(value, stage, models=None):
    """Resolve a before checkout, or archive just the renderer inputs from a Git ref."""
    path = Path(value).resolve()
    if path.is_dir():
        return path
    work = stage / 'before-source'
    work.mkdir()
    return _archive_git_rev(value, work, models=models, flag='--before')


# The two sides of the game's nuzzle. The strip renderer stands the pair as the game does.
# What each of a nuzzling pair plays beside the other: a small one looks up, a big one down.
NUZZLE = {f'snuggle_{a}{own}': f'snuggle_{b}{other}' for a, b in (('left', 'right'), ('right', 'left'))
          for own, other in (('', ''), ('_small', '_big'), ('_big', '_small'))}


LABOUR = ('labor', 'boat_labor', 'labor_squeezed', 'boat_labor_squeezed')
TAKEN, LEFT = .22, .22    # what the only child takes of the belly, and what is left when it has sunk (pose/BirthClock)


def contraction(seconds):
    """LiveBirthGeometry.contraction over the twelve-second labour clips: the first child's cycle, then the lead-in's growing pains."""
    def smooth(q):
        q = min(1, max(0, q))
        return q*q*(3-2*q)
    phase = seconds*20
    if phase >= 140:
        pain, part = divmod((phase-140)*3/100, 1)
        return (.12, .22, .32)[min(2, int(pain))]*math.sin(part*math.pi)**2
    if phase < 28:
        return .7*smooth(phase/28)
    phase -= 28
    if phase < 24:
        return .7+.3*math.sin(phase/24*math.pi)
    if phase < 36:
        return .7-.5*smooth((phase-24)/12)
    if phase < 56:
        return .2+.8*smooth((phase-36)/20)
    if phase < 64:
        return 1-smooth((phase-56)/8)
    return .08*math.sin((phase-64)/48*math.pi*2)**2


def birth(clip, seconds):
    """The only child's birth at this time of a labour clip or of the postpartum rest: how much of the belly there still is, the frame of the labour
    or on from it, for how many ticks the child is on its way since and how far the mark is out of her skin (pose/BirthClock, LiveBirthRenderer)."""
    def smooth(q):
        q = min(1, max(0, q))
        return q*q*(3-2*q)
    ticks, soft = seconds*20, clip.endswith('_squeezed')
    if clip not in LABOUR:
        left = LEFT*max(0, 1-ticks/160)+(1-TAKEN-LEFT)*(1-.55*smooth((ticks-6)/20)-.45*smooth((ticks-30)/20))
        return left, 92+min(ticks, 47.9), ticks+1e-6, (ticks < 8) if soft else smooth((left/(1-TAKEN)-.87)/.11)
    if 28 < ticks < 92:
        phase = ticks-28
        out = .42*smooth(phase/24) if phase <= 36 else .42+.58*smooth((phase-36)/28)
        return 1-TAKEN*smooth((out-.42)/.58), ticks, 0, 1
    return 1-TAKEN if 92 <= ticks < 140 else 1, ticks, ticks-92+1e-6 if 92 <= ticks < 140 else 0, 1 if not soft or not 100 < ticks < 140 else 0


def partner_spec(args):
    """The clip and the offset of --partner: a mirrored nuzzle has no offset of its own."""
    clip = getattr(args, 'partner_clip', None) or NUZZLE.get(args.clip, args.clip)
    if NUZZLE.get(args.clip) == clip:
        if args.partner_offset or getattr(args, 'partner_to', None) or getattr(args, 'partner_yaw', 0):
            raise ValueError('The game places a nuzzling pair: drop --partner-offset, --partner-to and --partner-yaw')
    elif args.clip in NUZZLE:
        raise ValueError(f'The partner of {args.clip} plays {NUZZLE[args.clip]}, not {clip}')
    return clip, args.partner_offset or [20, 0, 0]


DRAFT_FACES = ROOT/'standards/yukkuri-library/drafts/face-parts/presets'


def draft_face(model, data, path):
    """(atlas, geometry patches) of a preset not in the face library, as the exporter would file it: with the form's hair
    swatches, and on a predator with fangs in an open mouth of its own."""
    import hair_swatches
    from runtime_face_library import compose_preset
    preset, library = read(path), next(p for p in path.parents if (p/'components').is_dir())
    row = read(library/'expressions/runtime.json')['models'][model]
    common = {e['name']: e for e in read(library/'components/common/face.json')['elements']}
    source = library/'subspecies/predator'
    predator = model in read(source/'species.json')['variants']
    if predator and 'fang_mouth' in preset:
        preset['parts']['face_mouth'] = preset['fang_mouth']
    atlas, patches = compose_preset(data, preset, ROOT/row['neutral_source'], common, library=library)
    if preset.get('open_mouth') and predator and 'fang_mouth' not in preset:  # its own fangs are drawn, none are set on top
        import runpy
        author = runpy.run_path(str(source/'author_species.py'))
        shared = read(source/'species.json')
        with Image.open(library/preset['parts']['face_mouth']) as mouth:
            recipe = dict(author['variant_recipe'](shared, model), open_parts={mouth.convert('RGBA').tobytes()})
        atlas = author['style_mouth_box'](atlas, tuple(shared['fangs']['uv']), recipe)
    return hair_swatches.stamp(model, atlas), patches


def face_stills(model, faces, args, stage, scale=None, camera=None, turn=0):
    """({face: image}, camera) of one resting body with every face in turn, drafts included, in a single render job. `face+symbol`
    draws the overhead symbol above it, the mark a face keeps (registry `mark`) stands at its temple; the body is turned `turn` degrees."""
    a, _ = actor(model, None, 'idle', [0, 0, 0])
    if scale:
        a['scale'] = scale
    data, atlases = read(a['path']), []
    textures = ROOT/'src/main/resources/assets/mcyukkuri/textures/entity'/model
    drawn = {face: composed_preset(face.partition('+')[0], textures) for face in faces}
    kept = read(ROOT/'standards/yukkuri-library/expressions/registry.json')['faces']
    marks = {face: (read(drawn[face]) if drawn[face] else kept.get(face.partition('+')[0], {})).get('mark') for face in faces}
    # The two faces between which only the eyes turn white give the place and the pixel size of the eyes on the still.
    gauge = ['neutral', 'blank_confused'] if any(marks.values()) or any('+' in face for face in faces) else []
    shown = [*faces, *gauge]
    for face in shown:
        draft = drawn.get(face)
        with Image.open(textures/('neutral.png' if draft else face.partition('+')[0]+'.png')) as known:
            atlases.append(draft_face(model, data, draft)[0] if draft else known.convert('RGBA'))
    a.update(clip='draft:faces', draftFace={}, faceSlots={f'{i}': i for i in range(len(shown))}, slots=[0],
             draftClip=dict(duration=len(shown), loop=False, tracks=[], expression_spans=[[i, i+1, f'{i}'] for i in range(len(shown))]))
    tile, columns = atlases[0].width, math.ceil(math.sqrt(len(shown)))
    sheet_image = Image.new('RGBA', (tile*columns, tile*columns))
    slots = [dict(x=i % columns*tile, y=i//columns*tile, size=tile, low=[0, 0]) for i in range(len(shown))]
    for atlas, slot in zip(atlases, slots):
        sheet_image.paste(atlas, (slot['x'], slot['y']))
    with tempfile.TemporaryDirectory(dir=stage) as directory:
        work = Path(directory)
        (work/'texture.rgba').write_bytes(sheet_image.tobytes())
        job = dict(root=str(ROOT), actors=[a], times=[i+.5 for i in range(len(shown))], slots=slots, textureSize=tile*columns,
                   texture=str(work/'texture.rgba'), width=args.size[0], height=args.size[1], work=str(work),
                   az=math.radians(args.view[0]+turn), el=math.radians(args.view[1]))
        if camera:
            job['camera'] = camera
        write_json(work/'job.json', job)
        subprocess.run([args.node, str(ROOT/'scripts/render_preview_strip.cjs'), str(work/'job.json')], check=True)
        stills = []
        for i in range(len(shown)):
            still = Image.frombytes('RGBA', tuple(args.size), (work/f'{i}.rgba').read_bytes())
            stills.append(Image.new('RGB', still.size, REVIEW_BG))
            stills[-1].paste(still, (0, 0), still)
        eyes = eye_boxes(*stills[-2:]) if gauge else None
        for i, face in enumerate(faces):
            if marks.get(face):
                stills[i] = with_mark(stills[i], marks[face], eyes)
            if '+' in face:
                stills[i] = with_symbol(stills[i], face.partition('+')[2], eyes, overhead(model))
        return dict(zip(faces, stills)), read(work/'camera.json')


def eye_boxes(open_eyes, white_eyes):
    """(left, top, right, bottom) of both eyes on a still, 11x11 face pixels each: where the dark eye turned white."""
    from PIL import ImageChops
    bands = [band.point(lambda v: 255 if v > 145 else 0) for band in ImageChops.difference(open_eyes, white_eyes).split()]
    changed, half = ImageChops.multiply(ImageChops.multiply(*bands[:2]), bands[2]), open_eyes.width//2
    left, right = changed.crop((0, 0, half, changed.height)).getbbox(), changed.crop((half, 0, changed.width, changed.height)).getbbox()
    return left, (right[0]+half, right[1], right[2]+half, right[3])


def with_mark(still, mark, eyes):
    """A mark on the face in its own pixel size, as the game lays it on the plane of the eye cards (client/MomentEmote.java)."""
    folder = ROOT/'standards/yukkuri-library/emotes/assembled'
    row = next(icon for icon in read(folder/'emotes.json')['emotes'] if icon['id'] == mark)
    pixel = sum(e[2]-e[0] for e in eyes)/22
    with Image.open(folder/'atlas.png') as atlas:
        atlas = atlas.convert('RGBA')
    for piece in row['pieces']:
        eye, (x, y) = eyes[piece['eye'] == 'right'], piece['cell']
        icon = atlas.crop((16*x, 16*y, 16*x+16, 16*y+16)).resize((round(16*pixel),)*2, Image.Resampling.NEAREST)
        # The white of the eye that turned white starts two columns and one row inside its card.
        still.paste(icon, (round(eye[0]+(piece['spot'][0]-2)*pixel), round(eye[1]+(piece['spot'][1]-1)*pixel)), icon)
    return still


def overhead(model):
    """Where the overhead symbol stands on a grown body and how large it is, in model units (pose/EmoteCue.java)."""
    return (20 if model == 'marisa' else 13.92)+1.92, 6.4


def with_symbol(still, symbol, eyes, place):
    pixel, (foot, size) = (eyes[0][2]-eyes[0][0])/11, place
    with Image.open(ROOT/f'standards/yukkuri-library/emotes/assembled/{symbol}.png') as icon:
        icon = icon.convert('RGBA').resize((round(size*4*pixel),)*2, Image.Resampling.NEAREST)
    # The top of a white eye is 5.83 units above the ground, a face pixel a quarter of a unit.
    still.paste(icon, ((eyes[0][0]+eyes[1][2])//2-icon.width//2, round(eyes[0][1]-(foot-5.83)*4*pixel-icon.height)), icon)
    return still


def composed_preset(face, textures):
    """The preset to compose a face from when there is no exported texture yet: a draft, or a face filed since the last export."""
    draft, filed = DRAFT_FACES/(face+'.json'), ROOT/f'standards/yukkuri-library/expressions/presets/{face}.json'
    return draft if draft.is_file() else filed if not (textures/(face+'.png')).is_file() and filed.is_file() else None


def draft_spec(proposal):
    """`face`, `face@degrees` (the body turned) or `face>face` (two beats) -> [(face, degrees)]."""
    return [(face, float(turn or 0)) for face, _, turn in (beat.partition('@') for beat in proposal.split('>'))]


def drafts(args, stage):
    """Faces waiting for a choice. A row for every moment, in the order in which they come (label `name / what happens`): the face shown
    there now, then the proposals (`draft_spec`) as cards side by side, the first form large, the others (with --child, also the first
    form as a young one of that body scale) small under it. A draft is numbered through the page and has its verdict in its own card, and
    so has a library face written `face?`, proposed for a moment new to it; one without the mark is in use, or passed in an earlier round.
    --table is a text file, a line per row and `|` between cells, the first line its head, shown on top. A draft with a second frame `<id>_b` moves. A fifth field names the one form
    a moment is meant for. --cover puts a picture above the rows, with a title after its caption it is an item to judge itself."""
    rows = [([field.strip() for field in pair.split('|')]+[''])[:5] for pair in args.pair]
    model_names, _, face_names = zh_labels()
    symbol_names = {icon['id']: icon['meaning'] for icon in read(ROOT/'standards/yukkuri-library/emotes/assembled/emotes.json')['emotes']}
    second = lambda face: face+'_b' if (DRAFT_FACES/(face+'_b.json')).is_file() else None  # a draft of two frames moves on the page
    cells = [(own, beat) for _, _, old, new, own in rows for proposal in (old, *filter(None, new.split(','))) for face, turn in draft_spec(proposal.rstrip('?'))
             for beat in ((face, turn), (second(face), turn)) if beat[0]]
    stills, cameras = {}, {}
    for own in dict.fromkeys(own for own, _ in cells):
        forms = [(own, None)] if own else [*((model, None) for model in args.model), *([(args.model[0], args.child)] if args.child else [])]
        for model, scale in forms:
            camera = cameras.get(model) if scale else None
            if args.close:
                camera = dict(center=[0, 4.6, .5], radius=6.4)
            elif not camera and any('+' in face for face, _ in (beat for _, beat in cells)):
                foot, size = overhead(model)
                camera = dict(center=[0, (foot+size-1)/2, .5], radius=(foot+size+2)/2/1.05)
            for turn in dict.fromkeys(turn for of, (_, turn) in cells if of == own):
                faces = list(dict.fromkeys(face for of, (face, at) in cells if of == own and at == turn))
                images, seen = face_stills(model, faces, args, stage, scale, camera, turn)
                camera = camera or seen
                stills |= {(own, model, scale, face, turn): image for face, image in images.items()}
            cameras.setdefault(model, camera)
    questions, body, number = item_questions(args.decision), '', 0
    if args.table:
        lines = [line.split('|') for line in Path(args.table).read_text(encoding='utf-8').splitlines() if line.strip()]
        body += '<table style="border-collapse:collapse;font-size:16px;margin:10px 0 24px">' + ''.join(
            '<tr>'+''.join(f'<{tag} style="border:1px solid #bbb;padding:5px 10px;text-align:left">{E(cell.strip())}</{tag}>' for cell in line)+'</tr>'
            for tag, line in zip(['th']+['td']*len(lines), lines)) + '</table>\n'
    for index, spec in enumerate(args.cover or [], 1):
        picture, caption, title = (spec.split('|')+['', ''])[:3]
        file = f'cover-{index}{Path(picture).suffix}'
        shutil.copyfile(picture, stage/file)
        if title:
            number += 1
            body += f'<h2>{number}. {E(title)}</h2>'
        body += f'<p style="font-size:17px">{E(caption)}</p><img src="{file}" alt="{E(caption[:20])}" style="max-width:100%">\n'
        body += verdict_control(args.topic, number, 'art', f'{number}. {title}', question_at(questions, number-1)) if title else ''
    kept = read(ROOT/'standards/yukkuri-library/expressions/registry.json')['faces']

    def told(face):
        """(name, what it says, is a draft) of a face with its symbol."""
        face, _, symbol = face.partition('+')
        path = DRAFT_FACES/(face+'.json')
        name, says = (lambda d: (d['label'], d['about']))(read(path)) if path.is_file() else (kept[face]['name']+[''])[:2]
        return name+(f'＋头顶“{symbol_names[symbol]}”' if symbol else ''), says, path.is_file()

    for scene, (label, _, old, new, own) in enumerate(rows, 1):
        name, _, about = label.partition(' / ')
        body += (f'<h2 style="margin:34px 0 2px;border-top:3px solid #998;padding-top:14px">{E(name)}</h2><p style="font-size:18px;margin:0 0 10px">{E(about)}</p>\n'
                 '<div style="display:flex;flex-wrap:wrap;gap:16px;align-items:flex-start;width:94vw;position:relative;left:50%;transform:translateX(-50%)">\n')
        forms = [(own, None)] if own else [*((model, None) for model in args.model), *([(args.model[0], args.child)] if args.child else [])]
        for proposal in (old, *filter(None, new.split(','))):
            asked, proposal = proposal.endswith('?'), proposal.rstrip('?')
            beats, control = draft_spec(proposal), ''
            faces = [told(face) for face, _ in beats]
            title, says = ' → '.join(face[0] for face in faces), faces[0][1]
            if asked or any(draft for *_, draft in faces):
                number += 1
                key, state, colour = str(number), f'{number} 号 · 请判断', '#ffe9a8'
                control = verdict_control(args.topic, number, 'art', f'{number}. {name}：{title}', question_at(questions, number-1))
            else:
                # Passed in an earlier round of this topic, or simply in use.
                card = kept[beats[0][0].partition('+')[0]].get('approved', {}).get('card', '')
                passed = card.startswith(re.sub(r'-r\d+$', '', args.topic)+'-r')
                now = proposal == old
                key = 'now' if now else 'kept-'+re.sub(r'[^a-z_]+', '-', proposal)
                state, colour = '已通过，不用判' if passed else '现在用的' if now else '也在用，不用判', '#cfe8cf' if passed else '#e4e0d6'
            body += (f'<section style="width:{args.size[0]*len(beats)}px;border:2px solid #aaa;border-radius:10px;overflow:hidden;background:#fff">'
                     f'<p style="margin:0;padding:6px 12px;background:{colour};font-size:18px"><b>{state}</b></p>')
            for row in (forms[:1], *(forms[at:at+2] for at in range(1, len(forms), 2))):  # the first form large, the others two in a line under it
                body += '<div style="display:flex">'
                for form, scale in row:
                    form_name = ('小孩 ' if scale else '')+model_names.get(form, form)
                    for beat, (face, turn) in enumerate(beats, 1):
                        file = f'scene-{scene}-{key}-{form}{"-child" if scale else ""}-{beat}.{"gif" if second(face) else "png"}'
                        still, more = stills[own, form, scale, face, turn], {}
                        if second(face):
                            still = still.convert('RGB').quantize(255, dither=0)
                            other = stills[own, form, scale, second(face), turn].convert('RGB').quantize(palette=still, dither=0)
                            more = dict(save_all=True, append_images=[other], duration=[420, 300], loop=0)
                        still.save(stage/file, **more)
                        body += f'<img src="{file}" alt="{E(form_name)}" title="{E(form_name)}" style="display:block;width:{100/(1 if row == forms[:1] else 2)/len(beats):.3f}%">'
                body += '</div>'
            body += f'<div style="padding:8px 12px"><b style="font-size:19px">{E(title)}</b><p style="margin:2px 0 6px">{E(says)}</p>{control}</div></section>\n'
        body += '</div>\n'
    return body


def render_strip(args, stage, times, before=False, unyielded=False):
    source_root = Path(args.before).resolve() if before else ROOT
    # A before reference is another checkout's actual model, fit and motion inputs.
    actors, textures, paper_slots, leash_slot, ice_slot = [], [], None, None, None
    specs = [(args.model, args.prop, [0, 0, 0], getattr(args, 'scale', None))]
    if args.partner:
        partner_clip, partner_offset = partner_spec(args)
        specs.append((args.partner, None, partner_offset, getattr(args, 'partner_scale', None)))
    for index, (model, prop, offset, custom_scale) in enumerate(specs):
        clip_id = partner_clip if index else before and getattr(args, 'before_clip', None) or args.clip
        a, images = actor(model, prop, clip_id, offset, source_root)
        if custom_scale is not None:
            a['scale'] = custom_scale
        if index:
            a['yaw'] = getattr(args, 'partner_yaw', 0)
            if getattr(args, 'partner_to', None):
                a['to'] = args.partner_to
        if getattr(args, 'motion', None) and not prop:
            # A world-motion preset on the video clock: the hair feels the body's travel and turning.
            a['motion'] = args.motion
        if getattr(args, 'draft_clip', None) and index == 0:
            # A draft clip in runtime units, bones by name; only the main actor plays it.
            draft = read(Path(args.draft_clip))
            bones = {b['name']: i for i, b in enumerate(read(a['path'])['bones'])}
            missing = sorted({t['bone'] for t in draft['tracks']} - bones.keys())
            if missing:
                raise ValueError(f'Draft clip bones missing on {model}: {", ".join(missing)}')
            a['clip'] = 'draft:'+draft['id']
            a['draftClip'] = dict(duration=draft['duration'], loop=draft.get('loop', False),
                                  tracks=[dict(t, bone=bones[t['bone']]) for t in draft['tracks']])
        if getattr(args, 'face_preset', None) and not before and not prop:
            preset_path = Path(args.face_preset).resolve()
            atlas, patches = draft_face(model, read(a['path']), preset_path)
            a['face'] = preset_path.stem
            a['draftFace'] = patches
            draft_textures = stage/'draft-textures'
            draft_textures.mkdir(exist_ok=True)
            images = [(draft_textures/f'{model}.png',None,[0,0],[1,1])]
            atlas.save(images[0][0])
        elif ((getattr(args, 'before_face', None) or getattr(args, 'face', None)) if before else getattr(args, 'face', None)) and not prop:
            library = read(source_root/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json')
            face = (getattr(args, 'before_face', None) or args.face) if before else args.face
            a['face'] = face
            images = [(source_root/'src/main/resources/assets/mcyukkuri/textures/entity'/model/(face+'.png'),None,[0,0],[1,1])]
            animation = library['animations'].get(face)
            if animation:
                images.append((images[0][0].with_name(animation['frames'][1]+'.png'),None,[0,0],[1,1]))
        if getattr(args, 'texture', None) and not before and not prop:
            # An atlas outside the face library (e.g. a wound-pipeline dry face) on the face id's geometry.
            a.setdefault('face', 'neutral')
            images = [(Path(args.texture).resolve(),None,[0,0],[1,1])]
        # A partner goes through the same sequence, in a nuzzle on its own side of it.
        own = (lambda c: NUZZLE.get(c, c)) if index else (lambda c: c)
        schedule = [own(c) for c in getattr(args, 'clip_schedule', None) or []]
        if schedule:
            a['clipSchedule'] = schedule
        if getattr(args, 'blend_schedule', None):
            a['blendSchedule'] = [b and dict(b, action=own(b['action'])) for b in args.blend_schedule]
        if not prop and not a.get('face') and not getattr(args, 'texture', None) and 'draftClip' not in a:
            # A clip with authored face spans shows its own face at every sampled time (atlas and geometry together).
            src_assets = source_root/'src/main/resources/assets/mcyukkuri'
            library = read(src_assets/'yukkuri_presentation/face_library.json')
            data = read(a['path'])
            all_clips = {**data.get('clips', {}), **data.get('behavior_clips', {}),
                         **read(src_assets/'yukkuri_presentation/motion_corrections.json')['models'].get(model, {}).get('clips', {}),
                         **read(src_assets/'yukkuri_presentation/toilet_contact.json')['models'].get(model, {}).get('clips', {})}
            clip_ids = list(dict.fromkeys(schedule)) if schedule else [clip_id]
            spans = [span for cid in clip_ids for span in all_clips.get(cid, {}).get('expression_spans', [])]
            if spans:
                names = {'neutral'} | {face for _, _, face in spans}
                names |= {phase for face in list(names) for phase in library['animations'].get(face, {}).get('frames', [])}
                names = sorted(n for n in names if (src_assets/'textures/entity'/model/(n+'.png')).is_file())
                a['faceSlots'] = {face: len(textures)+i for i, face in enumerate(names)}
                images = [(src_assets/'textures/entity'/model/(face+'.png'),None,[0,0],[1,1]) for face in names]
        a['slots'] = list(range(len(textures), len(textures)+len(images)))
        textures.extend(images)
        if getattr(args, 'bow', False) and index == 0 and not prop:
            a['bow'] = True
        if getattr(args, 'belly', None) is not None and index == 0 and not prop:
            # A pregnant body (0 none, 1 full term), pressing as in the game while a labour clip plays.
            playing = schedule or [clip_id]*len(times)
            a['belly'] = [[args.belly, contraction(t) if c in LABOUR else 0] for c, t in zip(playing, times)]
            a['bellySlot'] = len(textures)
            textures.append((source_root/'src/main/resources/assets/mcyukkuri/textures/entity/belly.png', None, [0, 0], [1, 1]))
            if getattr(args, 'birth', None):
                # Her one child comes out, and the belly goes down with it and after it.
                course = [birth(c, t) for c, t in zip(playing, times)]
                a['belly'] = [[belly*left, press] for (belly, press), (left, *_) in zip(a['belly'], course)]
                child, _ = actor(args.birth, None, 'idle', [0, 0, 0], source_root)
                newborn = getattr(args, 'birth_scale', None) or read(source_root/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/family.json')['growth']['birth']['live']['scale']
                a['birth'] = dict(id=args.birth, path=child['path'], scale=newborn, way='squeezed' if clip_id.endswith('_squeezed') else 'parted', frame=[f for _, f, _, _ in course],
                                  air=[air for _, _, air, _ in course], shown=[float(shown) for *_, shown in course], slot=len(textures), mark=len(textures)+1)
                textures.append((source_root/'src/main/resources/assets/mcyukkuri/textures/entity'/args.birth/'sleep.png', None, [0, 0], [1, 1]))
                textures.append((source_root/'src/main/resources/assets/mcyukkuri/textures/entity/birth.png', None, [0, 0], [1, 1]))
        # The main actor's worn prop hat (--hat-prop, at its --hat-form size), the prop between its lips (--mouth-prop) or the hull it
        # sits in (--hull): prop meshes posed by the render job, each part on its own atlas slot. A --before side wears and sits in
        # its own checkout's props.
        if index == 0 and not prop:
            props = []
            if getattr(args, 'hat_prop', None):
                props.append(('hat', args.hat_prop, dict(mesh=args.hat_prop, form=args.hat_form)))
            if getattr(args, 'mouth_prop', None):
                props.append(('held', args.mouth_prop, {}))
            if getattr(args, 'hull', None):
                presentation = source_root/'src/main/resources/assets/mcyukkuri/yukkuri_presentation'
                bounds = read(presentation/f'hull_bounds/{args.hull}.json')
                spec = dict(form=args.hull)
                if getattr(args, 'hull_rock', False):
                    # The hull's rump-dance rock as the game draws it, from that checkout's own numbers (HullPresentation.danceRock).
                    motion = read(presentation/'aquatic_hull.json')
                    spec['rock'] = {key: motion['dance_rock_'+key] for key in ('degrees', 'from', 'period', 'cycles')}
                props.append(('hull', bounds['hull'], spec))
            for key, mesh, spec in props:
                p, prop_images = actor(None, mesh, None, [0, 0, 0], source_root)
                a[key] = dict(spec, path=p['path'], slots=list(range(len(textures), len(textures)+len(prop_images))))
                textures.extend(prop_images)
        if getattr(args, 'paper_cover', False) and not prop:
            if paper_slots is None:
                paper_assets = source_root/'src/main/resources/assets/mcyukkuri/textures/block'
                paper_slots = [len(textures), len(textures)+1]
                textures.extend([
                    (paper_assets/'newspaper_stack_top.png', None, [0, 0], [1, 1]),
                    (paper_assets/'newspaper_stack_fold.png', (216, 212, 202), [0, 0], [1, 1]),
                ])
            a['paperSlots'] = paper_slots
        if getattr(args, 'leash_loop', False) and not prop:
            if leash_slot is None:
                leash_slot = len(textures)
                textures.append((source_root/'src/main/resources/assets/mcyukkuri/textures/misc/leash_rope.png', None, [0, 0], [1, 1]))
            a['leashSlot'] = leash_slot
        if getattr(args, 'ice_shell', False) and not prop and not before:
            if ice_slot is None:
                ice_slot = len(textures)
                textures.append((source_root/'src/main/resources/assets/mcyukkuri/textures/misc/cold_stiff_ice.png', None, [0, 0], [1, 1]))
            a['iceSlot'] = ice_slot
            a['iceSpec'] = dict(growth=getattr(args, 'ice_growth', 1.0), crack=getattr(args, 'ice_crack', 0))
            if getattr(args, 'ice_schedule', None):
                a['iceSchedule'] = args.ice_schedule
        actors.append(a)
    fields = {}
    if getattr(args, 'wall', None):
        # Faces span the floor to 1.25 blocks; the unyielded pass shows the same wall with the model as authored.
        turn = args.yaw + args.yaw[-1:]
        fields['wall'] = dict(yaws=[turn[0]+(turn[1]-turn[0])*i/max(1, len(times)-1) for i in range(len(times))], faces=[[x/math.hypot(x, z), z/math.hypot(x, z), d, 0, 1.25] for x, z, d in args.wall],
                              **{'yield': not unyielded})
    if getattr(args, 'clocks', None):
        fields['clocks'] = args.clocks
    if getattr(args, 'step', None):
        fields['step'] = args.step
    if before or unyielded:
        fields['camera'] = read(stage/'camera.json')
    elif getattr(args, 'camera', None):
        fields['camera'] = dict(center=args.camera[:3], radius=args.camera[3])
    return raster(source_root, actors, textures, times, stage, args.size, args.view, args.node, fields, keep_camera=not before)


def raster(source_root, actors, textures, times, stage, size, view, node, fields, keep_camera=False, runner=None):
    """Pack the textures and draw every frame of these actors through render_preview_strip.cjs; with `views` in the fields, a list of
    frames per camera."""
    loaded = []
    for path, tint, low, extent in textures:
        with Image.open(path) as image:
            image = image.convert('RGBA')
            if image.width != image.height:   # UVs run 0..1 on both axes: whole texels stretch to a square tile
                side = max(image.size)
                if side % min(image.size):
                    raise ValueError(f'Texture sides are no multiple of each other: {path}')
                image = image.resize((side, side), Image.NEAREST)
            if tint:
                channels = image.split()
                image = Image.merge('RGBA', tuple(channels[i].point(lambda v, c=tint[i]: round(v*c/255)) for i in range(3)) + (channels[3],))
            repeated = Image.new('RGBA', (image.width*extent[0], image.height*extent[1]))
            for x in range(extent[0]):
                for y in range(extent[1]):
                    repeated.paste(image, (x*image.width, y*image.height))
            loaded.append((repeated, image.width, low))
    tile = max(max(im.size) for im, _, _ in loaded)
    side = math.ceil(math.sqrt(len(loaded))) * tile
    atlas = Image.new('RGBA', (side, side))
    slots = []
    for i, (image, texture_size, low) in enumerate(loaded):
        x, y = i % (side//tile)*tile, i // (side//tile)*tile
        atlas.paste(image, (x, y))
        slots.append(dict(x=x, y=y, size=texture_size, low=low))
    with tempfile.TemporaryDirectory(dir=stage) as directory:
        work = Path(directory)
        texture = work/'texture.rgba'
        texture.write_bytes(atlas.tobytes())
        write_json(work/'job.json', dict(root=str(source_root), actors=actors, times=times, slots=slots, textureSize=side,
                   texture=str(texture), width=size[0], height=size[1], work=str(work),
                   az=math.radians(view[0]), el=math.radians(view[1]), **fields))
        if runner is not None:
            runner(work/'job.json')
        else:
            subprocess.run([node, str(ROOT/'scripts/render_preview_strip.cjs'), str(work/'job.json')], check=True)
        if keep_camera:
            shutil.copy2(work/'camera.json', stage/'camera.json')
        def frames(prefix=''):
            return [Image.frombytes('RGBA', tuple(size), (work/f'{prefix}{i}.rgba').read_bytes()) for i in range(len(times))]
        return [frames(f'{n}-') for n in range(len(fields['views']))] if 'views' in fields else frames()


def linear(t, keys):
    """A value (number or list) between [seconds, value] keys."""
    if t <= keys[0][0]:
        return keys[0][1]
    for (a, x), (b, y) in zip(keys, keys[1:]):
        if t < b:
            q = (t-a)/(b-a)
            return [u+(v-u)*q for u, v in zip(x, y)] if isinstance(x, list) else x+(y-x)*q
    return keys[-1][1]


def turned(degrees):
    """Rows of the turn Rz Ry Rx."""
    (sx, cx), (sy, cy), (sz, cz) = ((math.sin(math.radians(d)), math.cos(math.radians(d))) for d in degrees)
    return [[cz*cy, cz*sy*sx-sz*cx, cz*sy*cx+sz*sx], [sz*cy, sz*sy*sx+cz*cx, sz*sy*cx-cz*sx], [-sy, cy*sx, cy*cx]]


def scene_take(take, clips, times, args, views, stage):
    """The frames of one take of a staged scene, a list per camera: several bodies, each through its own chain of clips on its own clock (`steps`:
    [clip, seconds] or [clip, seconds, from]), and the props they carry or that lie on the ground. An actor with `remains` (a form of
    remains_forms.json) lies dead in that form. A prop with `poses` ([seconds, [x, y, z, pitch, yaw, roll, size]], turned in the game's ZYX
    order) moves by them; `unit` draws only the parts of that one unit."""
    assets = ROOT/'src/main/resources/assets/mcyukkuri'
    library = read(assets/'yukkuri_presentation/face_library.json')
    actors, textures = [], []
    def prop_images(mesh):
        prop, images = actor(None, mesh, None, [0, 0, 0])
        first = len(textures)
        textures.extend(images)
        return prop['path'], list(range(first, len(textures)))
    for spec in take['actors']:
        model = spec['model']
        a, _ = actor(model, None, spec['steps'][0][0], spec.get('offset', [0, 0, 0]))
        a.update(scale=spec.get('scale', 1), yaw=spec.get('yaw', 0))
        own = {name: per_model[model] for name, per_model in clips.items() if model in per_model}
        bones = {b['name']: i for i, b in enumerate(read(a['path'])['bones'])}
        played = {step[0] for step in spec['steps']}
        played |= {own[name]['pair'][way] for name in played & own.keys() if 'pair' in own[name] for way in ('still', 'lively') if way in own[name]['pair']}   # mixed in by the two sizes
        a['draftClips'] = {name: dict(clip, tracks=[dict(t, bone=bones[t['bone']]) for t in clip['tracks']]) for name, clip in own.items() if name in played}
        schedule, clocks, blends, faces = [], [], [], {'neutral'}
        shipped = {name: own.get(name) or resolved_clip(ROOT, model, name) for name in played}
        for t in times:
            at = 0.
            for index, (name, seconds, *start) in enumerate(spec['steps']):
                if t < at+seconds or index == len(spec['steps'])-1:
                    break
                at += seconds
            clip = shipped[name]
            clock = (start[0] if start else 0)+t-at
            schedule.append(name)
            clocks.append(clock % clip['duration'] if clip.get('loop') else min(clock, clip['duration']))
            if 'faces' not in spec:
                faces |= {face for _, _, face in clip.get('expression_spans', [])}
            weight = (t-at)*20/spec.get('blend', 4)
            if index and weight < 1:
                before_name, before_seconds, *before_start = spec['steps'][index-1]
                before = shipped[before_name]
                last = (before_start[0] if before_start else 0)+before_seconds
                blends.append(dict(action=before_name, time=last % before['duration'] if before.get('loop') else min(last, before['duration']),
                                   weight=weight))
            else:
                blends.append(None)
        a.update(clip=schedule[0], clipSchedule=schedule, clipTimes=clocks)
        if any(blends):
            a['blendSchedule'] = blends
        if 'remains' in spec:
            form = read(assets/'yukkuri_presentation/remains_forms.json')['forms'][spec['remains']]
            a.update(face=form['face'], slots=[len(textures)], form=[*form['scale'], form.get('roll', 0)])
            textures.append((assets/'textures/entity'/model/f'remains_{spec["remains"]}.png', None, [0, 0], [1, 1]))
            if 'track' in spec:
                a['track'] = [linear(t, spec['track']) for t in times]
            actors.append(a)
            continue
        if 'faces' in spec:   # [seconds, face], drafts included, on the clock of the scene
            a['faceTrack'] = [[face for at, face in spec['faces'] if at <= t][-1] for t in times]
            faces |= set(a['faceTrack'])
        faces |= {frame for face in list(faces) for frame in library['animations'].get(face, {}).get('frames', [])}
        folder = assets/'textures/entity'/model
        a['draftFaces'] = {}
        a['faceSlots'] = {face: len(textures)+i for i, face in enumerate(sorted(faces))}
        a['slots'] = list(a['faceSlots'].values())
        for face in sorted(faces):
            path, draft = folder/f'{face}.png', composed_preset(face, folder)
            if draft:
                atlas, a['draftFaces'][face] = draft_face(model, read(a['path']), draft)
                (stage/'draft-textures').mkdir(exist_ok=True)   # a folder of its own: what lies in the stage goes to the page
                handle, name = tempfile.mkstemp(suffix='.png', dir=stage/'draft-textures')
                os.close(handle)
                path = Path(name)
                atlas.save(path)
            textures.append((path, None, [0, 0], [1, 1]))
        if 'track' in spec:
            a['track'] = [linear(t, spec['track']) for t in times]
        if 'tends' in spec:   # the other body of a care pair (its index in the take)
            a['tends'] = spec['tends']
        for prop in spec.get('carried', []):
            path, slots = prop_images(prop['mesh'])
            a.setdefault('carried', []).append(dict(path=path, slots=slots, point=prop['point'], upright=prop.get('upright', False),
                sizes=[linear(t, prop['sizes']) if prop['sizes'][0][0] <= t < prop['sizes'][-1][0] else [0, 0, 0] for t in times]))
        actors.append(a)
    for prop in take.get('props', []):
        path, slots = prop_images(prop['mesh'])
        shown = lambda t: prop.get('from', 0) <= t < prop.get('until', math.inf)
        if 'poses' in prop:
            rows = []
            for t in times:
                x, y, z, *turn, size = linear(t, prop['poses'])
                rows.append([[*(size*v for v in line), at] for line, at in zip(turned(turn), (x, y, z))] if size and shown(t) else None)
            actors.append(dict(id=prop['mesh'], prop=True, path=path, clip=None, offset=[0, 0, 0], slots=slots, scale=1, yaw=0, rows=rows, unit=prop.get('unit')))
            continue
        actors.append(dict(id=prop['mesh'], prop=True, path=path, clip=None, offset=prop['at'], slots=slots, scale=1, yaw=prop.get('yaw', 0),
                           sizes=[prop.get('size', 1) if shown(t) else 0 for t in times]))
    cameras = [dict(az=math.radians(v['angle'][0]), el=math.radians(v['angle'][1]), center=v['center'], radius=v['radius']) for v in views]
    return raster(ROOT, actors, textures, times, stage, args.size, [0, 0], args.node,
                  dict(camera=cameras[0], views=cameras, floor=take.get('floor', [-48, 48, -48, 48]), step=1/args.fps, clocks=times))   # one clock through all its clips, so the hair swings on from one into the next


def filmed_take(take, times, args, views):
    """A take of an earlier page beside the new ones: column `column` of its videos, `{view}` in the path counting the cameras from 1."""
    w, h = args.size
    columns = []
    for view in range(1, len(views)+1):
        raw = subprocess.run([str(ffmpeg_path()), '-hide_banner', '-loglevel', 'error', '-i', take['video'].format(view=view),
                              '-vf', f'fps={args.fps},crop={w}:{h}:{w*take["column"]}:0', '-f', 'rawvideo', '-pix_fmt', 'rgba', '-'],
                             check=True, stdout=subprocess.PIPE).stdout
        frames = [Image.frombytes('RGBA', (w, h), raw[k:k+w*h*4]) for k in range(0, len(raw), w*h*4)]
        for image in frames:   # its own label goes
            ImageDraw.Draw(image).rectangle((0, 0, w, h//13), fill=REVIEW_BG)
        columns.append([frames[min(i, len(frames)-1)] for i in range(len(times))])
    return columns


def scene(args, stage):
    """Staged scenes side by side (preview.py video --scene): a file holds the drafts' compiled clips and sections, each section
    its takes in one picture, one film per camera (with `one_film` all in one), and one verdict control for every take that carries a question."""
    body, number = '', getattr(args, 'verdict_start', 0)
    label_font = font(max(14, args.size[1]//22))
    for index, path in enumerate(args.scene, 1):
        data = read(Path(path))
        clips = read(Path(path).parent/data['clips'])
        for order, section in enumerate(data['sections'], 1):
            seconds = max(take['seconds'] for take in section['takes'])
            times = [i/args.fps for i in range(round(seconds*args.fps))]
            films = []
            with ThreadPoolExecutor(4) as pool:   # each take is a renderer process of its own
                taken = list(pool.map(lambda take: filmed_take(take, times, args, section['views']) if 'video' in take
                                      else scene_take(take, clips, times, args, section['views'], stage), section['takes']))
            for view, columns in zip(section['views'], zip(*taken)):
                w, h = args.size
                frames = []
                for shown in zip(*columns):
                    frame = Image.new('RGB', (w*len(shown), h), REVIEW_BG)
                    for i, (image, take) in enumerate(zip(shown, section['takes'])):
                        frame.paste(image, (i*w, 0), image)
                        ImageDraw.Draw(frame).text((i*w+8, 6), take['label'], font=label_font, fill='#222', stroke_width=2, stroke_fill=REVIEW_BG)
                    frames.append(frame)
                films.append((view['label'], frames))
            if section.get('one_film'):   # the cameras under each other
                stacked = []
                for shown in zip(*(frames for _, frames in films)):
                    frame = Image.new('RGB', (shown[0].width, sum(image.height for image in shown)))
                    for i, image in enumerate(shown):
                        frame.paste(image, (0, i*image.height))
                    stacked.append(frame)
                films = [('，'.join(label for label, _ in films), stacked)]
            rows = []
            for label, frames in films:
                name = f'{section["id"]}-{len(rows)+1}.mp4'
                encode_video(frames, stage/name, args.fps)
                rows.append(f'<p>{E(label)}</p><video autoplay loop muted controls preload="metadata" src="{E(name, quote=True)}"></video>')
            body += f'<h2>{E(section["title"])}</h2>' + ''.join(f'<p>{E(line)}</p>' for line in section.get('text', [])) + ''.join(rows)
            for take in section['takes']:
                if 'question' in take:
                    number += 1
                    body += verdict_control(args.topic, number, 'motion', take['label'], take['question'])
    return body


def strip(args, stage):
    times = beat_times(args)
    views = args.view or [[26, 10]]
    before_models = [m for m in (args.model, args.partner) if m]
    before_root = before_checkout(args.before, stage, before_models or None) if args.before else None
    frames, labels, pairs, comparison_labels = [], [], [], []
    for view in views:
        view_args = argparse.Namespace(**{**vars(args), 'view': view,
                                       'before': str(before_root) if before_root else None})
        current = render_strip(view_args, stage, times)
        view_labels = [f'{t:g}s / {t*20:g} tick' for t in times]
        if len(views) > 1:
            view_labels = [f'AZ {view[0]:g}° EL {view[1]:g}° · {label}' for label in view_labels]
        frames.extend(current)
        labels.extend(view_labels)
        if args.wall and not before_root:
            old = render_strip(view_args, stage, times, unyielded=True)
            pairs.extend(im for pair in zip(old, current) for im in pair)
            comparison_labels.extend(f'{label} {version}' for label in view_labels for version in ('不避让', '避让'))
        if before_root:
            old = render_strip(view_args, stage, times, before=True)
            pairs.extend(im for pair in zip(old, current) for im in pair)
            comparison_labels.extend(f'{label} {version}' for label in view_labels for version in ('原版本', '当前'))
    columns = len(times) if len(views) > 1 else args.columns
    sheet(frames, labels, stage/'strip.png', columns, tuple(args.size))
    atlas = Image.new('RGBA', (args.size[0]*len(frames), args.size[1]))
    for i, image in enumerate(frames):
        atlas.paste(image, (i*args.size[0], 0))
    atlas.save(stage/'atlas.png')
    write_json(stage/'atlas.json', dict(image='atlas.png', width=args.size[0], height=args.size[1], times=times,
               views=[dict(az=v[0], el=v[1]) for v in views]))
    body = f'<p>{E(args.model or args.prop)} / {E(args.clip)}；离线片段，行为效果由试玩确认。</p>' + media('strip.png')
    if pairs:
        sheet(pairs, comparison_labels, stage/'compare.png', 2*len(times) if len(views) > 1 else 2, tuple(args.size))
        body += media('compare.png', '相同视角与时刻：' + ('原版本 / 当前' if before_root else '不避让 / 避让'))
    body += '<a href="atlas.png">帧图集</a> · <a href="atlas.json">时刻数据</a>'
    return body


@cache   # a staged scene asks for every frame of every body
def resolved_clip(root, model, clip):
    """Runtime clip payload after the loader's clip revisions."""
    assets = root/'src/main/resources/assets/mcyukkuri'
    data = read(assets/'yukkuri'/f'{model}.json')
    bones = [bone['name'] for bone in data['bones']]
    clips = dict(data.get('clips', {}))
    revision = read(assets/'yukkuri_presentation/motion_corrections.json')['models'].get(model)
    if revision and revision['bone_names'] == bones:
        clips.update(revision.get('clips', {}))
        for name in ('house_ecology', 'toilet_contact'):
            path = assets/'yukkuri_presentation'/f'{name}.json'
            later = read(path)['models'].get(model) if path.is_file() else None
            if later and later['bone_names'] == bones:
                clips.update(later.get('clips', {}))
    clips.update(data.get('behavior_clips', {}))
    if clip not in clips:
        raise ValueError(f'Unknown clip {model}/{clip}')
    return clips[clip]


def clip_seconds(root, model, clip):
    """Runtime clip duration in seconds, after the loader's clip revisions."""
    return resolved_clip(root, model, clip)['duration']


def encode_video(frames, target, fps):
    """Encode one-per-frame images at their real speed with the local ffmpeg."""
    with tempfile.TemporaryDirectory(dir=target.parent) as directory:
        work = Path(directory)
        for i, image in enumerate(frames, 1):
            image.save(work/f'{i:04d}.png')
        subprocess.run([str(ffmpeg_path()), '-hide_banner', '-loglevel', 'error', '-y',
                        '-framerate', str(fps), '-i', str(work/'%04d.png'),
                        '-vf', 'pad=ceil(iw/2)*2:ceil(ih/2)*2', '-c:v', 'libx264', '-pix_fmt', 'yuv420p',
                        '-movflags', '+faststart', str(target)], check=True)


# World-motion presets of pose/cli/PreviewMotion.java: label and the seconds one run of the preset takes.
WORLD_MOTIONS = {'turn': ('转身', 3.6), 'hop': ('跳跃前进', 3.2), 'walk': ('行走起停', 3.4)}


def video(args, stage):
    """Every frame of each clip at its real speed from the front, as one loopable MP4."""
    if args.scene:
        return scene(args, stage)
    questions = item_questions(getattr(args, 'decision', None))
    items = verdict_item_questions(getattr(args, 'verdict_item', None))
    start = getattr(args, 'verdict_start', 0)
    models = [name for group in args.model for name in group.split(',')]
    multi = len(models) > 1
    views = getattr(args, 'view', None) or [[0, 10]]
    sequences = getattr(args, 'sequence', None)
    partner = getattr(args, 'partner', None)
    before_models = [*models, *([partner] if partner else [])]
    before_rev = getattr(args, 'before_rev', None)
    before_ctx = (before_rev_checkout(before_rev, args.topic, before_models) if before_rev
                  else nullcontext(before_checkout(args.before, stage, before_models) if args.before else None))
    model_names, clip_names_zh, face_names_zh = zh_labels()
    background = REVIEW_BG
    label_font = font(max(14, args.size[1]//22))

    def compose(image, label=''):
        canvas = Image.new('RGB', tuple(args.size), background)
        canvas.paste(image, (0, 0), image)
        if label:
            ImageDraw.Draw(canvas).text((8, 6), label, font=label_font, fill='#222',
                                        stroke_width=2, stroke_fill=background)
        return canvas

    def video_tag(path):
        return f'<video autoplay loop muted controls preload="metadata" src="{E(path, quote=True)}"></video>'

    def options(model, clip, view, **overrides):
        return argparse.Namespace(**dict(vars(args), model=model, clip=clip, view=view, prop=None,
                                         face_preset=None, texture=None, paper_cover=False, **overrides))

    def comparison(old, new, labels=None, titles=('改前', '改后')):
        frames = []
        for i, (left, right) in enumerate(zip(old, new)):
            suffix = f' · {labels[i]}' if labels else ''
            pair = Image.new('RGB', (args.size[0]*2, args.size[1]))
            pair.paste(compose(left, titles[0]+suffix), (0, 0))
            pair.paste(compose(right, titles[1]+suffix), (args.size[0], 0))
            frames.append(pair)
        return frames

    with before_ctx as before_root:
        body = ''
        section_no = start
        if sequences:
            parsed = [[c.strip() for c in seq.split(',') if c.strip()] for seq in sequences]
            if any(not seq for seq in parsed):
                raise ValueError('Empty clip sequence in --sequence')
            rendered = 0
            for seq_idx, clip_specs in enumerate(parsed):
                for view in views:
                    row_html, col_before, chain_label_zh = [], False, None
                    for model in models:
                        try:
                            steps = []
                            for spec in clip_specs:
                                cid, sep, dur_txt = spec.partition('=')
                                cdata = resolved_clip(ROOT, model, cid)
                                first, dash, last = dur_txt.partition('-')
                                start_at = float(first) if dash else 0.
                                seg_sec = float(last or first) if sep else cdata['duration']
                                steps.append((cid, cdata, start_at, min(seg_sec, cdata['duration'])-start_at))
                        except ValueError:
                            if multi or len(parsed) > 1:
                                continue
                            raise
                        clip_names = [cid for cid, *_ in steps]
                        chain_label_zh = ' → '.join(clip_names_zh.get(cid, cid) for cid in clip_names)
                        transition_ticks = getattr(args, 'transition_ticks', 0) or 0
                        compare_snap = getattr(args, 'compare_snap', False) and transition_ticks > 0
                        times, clip_schedule, blend_schedule, frame_labels, timeline_rows = [], [], [], [], []
                        offset = 0.0
                        prev_end = None
                        for cid, cdata, start_at, seconds in steps:
                            count = round(seconds * args.fps)
                            if count < 1:
                                raise ValueError(f'Clip too short for {args.fps} fps: {model}/{cid}')
                            spans = cdata.get('expression_spans', [])
                            win_sec = transition_ticks / 20.0
                            for i in range(count):
                                t = start_at + i / args.fps
                                fallback = spans[-1][2] if spans and t >= spans[-1][0] else 'neutral'
                                face = args.face or next((f for a, b, f in spans if a <= t < b), fallback)
                                times.append(t)
                                clip_schedule.append(cid)
                                if prev_end and win_sec > 0 and t - start_at < win_sec:
                                    blend_schedule.append(dict(action=prev_end[0], time=prev_end[1], weight=(t - start_at) / win_sec))
                                else:
                                    blend_schedule.append(None)
                                frame_labels.append(f'{cid} · {face}')
                            prev_end = (cid, start_at + (count - 1) / args.fps)
                            parts = [f'{offset+max(0.0, a-start_at):.2f}–{offset+min(seconds, b-start_at):.2f}s {f}'
                                     for a, b, f in spans if min(seconds, b-start_at) > max(0.0, a-start_at) + 1e-6]
                            span_text = (f'{offset:.2f}–{offset+seconds:.2f}s {args.face or "neutral"}'
                                         if args.face or not parts else ' → '.join(parts))
                            timeline_rows.append(f'<li><strong>{E(cid)}</strong> ({offset:.2f}–{offset+seconds:.2f}s, {seconds:g}s)：{E(span_text)}</li>')
                            offset += seconds
                        ice_schedule = None
                        if getattr(args, 'ice_shell', False):
                            stiff_seen, stiff_total = 0, sum(1 for c in clip_schedule if c == 'cold_stiff')
                            ramp_frames = max(1, min(round(2.0 * args.fps), stiff_total))
                            ice_schedule = []
                            for c in clip_schedule:
                                if c == 'cold_stiff':
                                    stiff_seen += 1
                                    g = min(1.0, stiff_seen / ramp_frames)
                                    ice_schedule.append(dict(growth=g, crack=getattr(args, 'ice_crack', 0)))
                                else:
                                    ice_schedule.append(None)
                        opts = options(model, clip_names[0], view, clip_schedule=clip_schedule,
                                       blend_schedule=blend_schedule if any(blend_schedule) else None,
                                       ice_schedule=ice_schedule, draft_clip=None, before_clip=None, before_face=None,
                                       **dict(step=1/args.fps, clocks=[i/args.fps for i in range(len(times))]) if partner else {})
                        raw_frames = render_strip(opts, stage, times)
                        before_steps = None
                        if before_root and not compare_snap:
                            try:
                                before_steps = {cid: resolved_clip(before_root, model, cid) for cid in clip_names}
                            except ValueError:
                                pass
                        if compare_snap:
                            snap_frames = render_strip(argparse.Namespace(**{**vars(opts), 'blend_schedule': None}), stage, times, unyielded=True)
                            frames = comparison(snap_frames, raw_frames, frame_labels, ('改前（直弹）', f'改后（{transition_ticks}t过渡）'))
                            col_before = True
                        elif before_steps:
                            old_times = [
                                (t % before_steps[cid]['duration'] if before_steps[cid].get('loop') else min(t, before_steps[cid]['duration']))
                                for t, cid in zip(times, clip_schedule)
                            ]
                            old_frames = render_strip(argparse.Namespace(**{**vars(opts), 'before': str(before_root)}),
                                                      stage, old_times, before=True)
                            frames = comparison(old_frames, raw_frames, frame_labels)
                            col_before = True
                        else:
                            frames = [compose(frame, '' if partner or args.birth else label) for frame, label in zip(raw_frames, frame_labels)]
                        angle = f'-{view[0]:g}' if len(views) > 1 else ''
                        suffix = (f'-with-{partner}-s{args.partner_scale or 1:g}' if partner else '') + (f'-seq{seq_idx+1}' if len(parsed) > 1 else '-seq')
                        name = ((f'{model}-{clip_names[0]}{suffix}' if getattr(args, 'append', False) else f'{model}{suffix}') if multi or getattr(args, 'append', False) else suffix.lstrip('-')) + angle + '.mp4'
                        encode_video(frames, stage/name, args.fps)
                        m_zh = model_names.get(model, model)
                        row_html.append(f'<tr><td class="n">{E(m_zh)}</td><td>{video_tag(name)}<ul class="timeline">{"".join(timeline_rows)}</ul></td></tr>')
                        rendered += 1
                    if row_html:
                        section_no += 1
                        heading = f'{section_no}. {chain_label_zh}' + (f' + {model_names.get(partner, partner)}' if partner else '') + (f' · 机位 {view[0]:g}°' if len(views) > 1 else '')
                        col_hdr = '改前 ｜ 改后' if col_before else '预览'
                        body += f'<h2>{E(heading)}</h2><table><tr><th></th><th>{col_hdr}</th></tr>' + ''.join(row_html) + '</table>\n'
                        if not items:
                            body += verdict_control(args.topic, section_no, 'motion', heading,
                                                    question_at(questions, section_no - start - 1))
            if not rendered:
                raise ValueError('No matching model/clip sequence rendered')
            if len(questions) > section_no - start:
                raise ValueError('--decision has more questions than items; give one per item or a single page-wide question')
            return body + verdict_item_block(args.topic, items, start + 1)
        rendered = 0
        for raw_spec in args.clip:
            spec, _, motion = raw_spec.partition('~')
            if motion and motion not in WORLD_MOTIONS:
                raise ValueError(f'Unknown world motion {motion!r}; use one of {", ".join(WORLD_MOTIONS)}')
            clip, face_override = spec.split('@', 1) if '@' in spec else (spec, args.face)
            one_item, angles = getattr(args, 'one_item', False) and len(views) > 1, []
            for view in views:
                row_html, col_before = [], False
                for model in models:
                    try:
                        cur_clip = read(Path(args.draft_clip)) if args.draft_clip else resolved_clip(ROOT, model, clip)
                    except ValueError:
                        if multi:
                            continue
                        raise
                    seconds = cur_clip['duration']
                    has_before = False
                    before_clip_id = getattr(args, 'before_clip', None) or clip
                    if before_root:
                        try:
                            before_clip = resolved_clip(before_root, model, before_clip_id)
                            seconds = max(seconds, before_clip['duration'])
                            has_before = True
                        except ValueError:
                            has_before = False
                    if motion:
                        seconds = WORLD_MOTIONS[motion][1]
                    seconds += args.after
                    count = round(seconds*args.fps)
                    if count < 1:
                        raise ValueError(f'Clip too short for {args.fps} fps: {model}/{clip}')
                    times = [i/args.fps for i in range(count)]
                    nd = cur_clip['duration']
                    new_times = [t % nd if cur_clip.get('loop') else min(t, nd) for t in times]
                    opts = options(model, clip, view, face=face_override, before_clip=before_clip_id,
                                   motion=motion or None, clocks=times if motion or args.after else None, step=1/args.fps)
                    frames = render_strip(opts, stage, new_times)
                    if has_before:
                        bd = before_clip['duration']
                        old_times = [t % bd if before_clip.get('loop') else min(t, bd) for t in times]
                        old = render_strip(argparse.Namespace(**{**vars(opts), 'before': str(before_root)}), stage, old_times, before=True)
                        frames = comparison(old, frames)
                        col_before = True
                    else:
                        frames = [compose(frame, '改后' if before_root else '') for frame in frames]
                    angle = f'-{view[0]:g}' if len(views) > 1 else ''
                    partner_tag = f'-with-{args.partner}' + (f'-s{args.partner_scale:g}' if getattr(args, 'partner_scale', None) else '') if getattr(args, 'partner', None) else ''
                    scale_tag = f'-sc{args.scale:g}' if getattr(args, 'scale', None) else ''
                    slug = (f'{clip}-{face_override}' if '@' in spec else clip) + scale_tag + partner_tag + (f'-{motion}' if motion else '') + ('-close' if args.camera else '')
                    name = (f'{model}-{slug}' if multi or args.append else slug) + angle + '.mp4'
                    encode_video(frames, stage/name, args.fps)
                    m_zh = model_names.get(model, model) + (f'（{args.scale:g}×）' if getattr(args, 'scale', None) else '')
                    row_html.append(f'<tr><td class="n">{E(m_zh)}{f"<br>机位 {view[0]:g}°" if one_item else ""}</td><td>{video_tag(name)}</td></tr>')
                    rendered += 1
                if one_item:  # every angle of the clip under one heading and one verdict
                    angles += row_html
                    row_html = angles if view is views[-1] else []
                if row_html:
                    section_no += 1
                    clip_zh = clip_names_zh.get(clip, clip)
                    face_zh = face_names_zh.get(face_override, face_override) if '@' in spec else None
                    partner_zh = model_names.get(args.partner, args.partner) if getattr(args, 'partner', None) else None
                    label = (clip_zh
                             + (f'（{face_zh}）' if face_zh else '')
                             + (f' + {partner_zh}' if partner_zh else '')
                             + (f' · {WORLD_MOTIONS[motion][0]}' if motion else '')
                             + (' · 近景' if args.camera else '')
                             + (f' · 机位 {view[0]:g}°' if len(views) > 1 and not one_item else ''))
                    col_hdr = '改前 ｜ 改后' if col_before else '预览'
                    caption = f'{"%d 个机位" % len(views) if one_item else "机位 %g°" % view[0] if view[0] else "正对机位"} · {args.fps} fps'
                    body += f'<h2>{section_no}. {E(label)}</h2><p>{E(caption)}</p><table><tr><th></th><th>{col_hdr}</th></tr>' + ''.join(row_html) + '</table>\n'
                    if not items:
                        body += verdict_control(args.topic, section_no, 'motion', f'{section_no}. {label}',
                                                question_at(questions, section_no - start - 1))
        if not rendered:
            raise ValueError('No matching model/clip rendered')
        if len(questions) > section_no - start:
            raise ValueError('--decision has more questions than items; give one per item or a single page-wide question')
        return body + verdict_item_block(args.topic, items, start + 1)


def faces(args, stage):
    """Before/after runtime faces in the standard face-r6 layout: Reimu and Marisa rows, 改前 | 改后 columns.
    Pairs with a draft among their new faces, and a page of pictures only (--cover), are laid out by `drafts`."""
    if not args.pair and not args.cover:
        raise ValueError('faces needs a --pair or a --cover')
    if not args.pair or any(len(fields := pair.split('|')) in (4, 5) and any(face.endswith('?') or (DRAFT_FACES/(face.partition('@')[0]+'.json')).is_file()
                            for face in re.split('[,>]', fields[3].strip())) for pair in args.pair):
        return drafts(args, stage)
    rows = []
    for pair in args.pair:
        fields = [field.strip() for field in pair.split('|')]
        if len(fields) not in (4, 5):
            raise ValueError(f'--pair is "label|clip|before face|after face[|time]": {pair}')
        rows.append((*fields[:4], timed(fields[4]) if len(fields) == 5 else .5))
    questions = item_questions(getattr(args, 'decision', None))
    if len(questions) > len(rows):
        raise ValueError('--decision has more questions than pairs; give one per pair or a single page-wide question')
    model_names, clip_names_zh, face_names_zh = zh_labels()
    before_rev = getattr(args, 'before_rev', None)
    import face_part_impact as FPI
    usage = FPI.build_usage_map(ROOT)
    before_ctx = before_rev_checkout(before_rev, args.topic, args.model) if before_rev else nullcontext(None)

    def flatten(image):
        canvas = Image.new('RGB', image.size, REVIEW_BG)
        canvas.paste(image, (0, 0), image)
        return canvas

    rendered, body = {}, ''
    with before_ctx as before_root:
        for number, (label, clip, old, new, at) in enumerate(rows, 1):
            label_zh = face_names_zh.get(label, label)
            clip_zh = clip_names_zh.get(clip, clip)
            old_zh = face_names_zh.get(old, old)
            new_zh = face_names_zh.get(new, new)
            if old != new:
                caption = f'{clip_zh}：{old_zh} → {new_zh}'
            elif new_zh != label_zh:
                caption = f'{clip_zh} · {new_zh}'
            else:
                caption = clip_zh
            if at != .5:
                caption += f'（{at:g} 秒）'
            table_rows = []
            for model in args.model:
                after_key = ('after', model, clip, new, at)
                if after_key not in rendered:
                    after_img = render_strip(
                        argparse.Namespace(model=model, prop=None, clip=clip, face=new, partner=None,
                                           before=None, size=args.size, view=args.view, node=args.node),
                        stage, [at])[0]
                    cam = read(stage / 'camera.json')
                    rendered[after_key] = (flatten(after_img), cam)
                after_flat, cam = rendered[after_key]
                before_key = ('before', model, clip, old, at, before_rev)
                if before_key not in rendered:
                    if before_root is not None:
                        write_json(stage / 'camera.json', cam)
                        before_img = render_strip(
                            argparse.Namespace(model=model, prop=None, clip=clip, face=old, before_face=old,
                                               partner=None, before=str(before_root), size=args.size,
                                               view=args.view, node=args.node),
                            stage, [at], before=True)[0]
                    else:
                        before_img = render_strip(
                            argparse.Namespace(model=model, prop=None, clip=clip, face=old, partner=None,
                                               before=None, camera=[*cam['center'], cam['radius']],
                                               size=args.size, view=args.view, node=args.node),
                            stage, [at])[0]
                    rendered[before_key] = flatten(before_img)
                before_flat = rendered[before_key]
                before_name = f'pair-{number}-{model}-before.png'
                after_name = f'pair-{number}-{model}-after.png'
                before_flat.save(stage / before_name)
                after_flat.save(stage / after_name)
                m_zh = model_names.get(model, model)
                table_rows.append(
                    f'<tr><td class="n">{E(m_zh)}</td>'
                    f'<td><img src="{E(before_name, quote=True)}" alt="{E(m_zh)} 改前"></td>'
                    f'<td><img src="{E(after_name, quote=True)}" alt="{E(m_zh)} 改后"></td></tr>'
                )
            body += (f'<h2>{number}. {E(label_zh)}</h2><p>{E(caption)}</p>'
                     f'<table><tr><th></th><th>改前</th><th>改后</th></tr>\n'
                     + '\n'.join(table_rows) + '\n</table>\n')
            question = question_at(questions, number - 1)
            if question:
                body += f'<p class="item-q"><b>{E(question)}</b></p>\n'
            replaced = FPI.replacement_name(old, new, before_rev)
            use_text = FPI.preview_usage_line(new, usage, replaced)
            if use_text:
                body += (f'<p class="use" style="font-size:16px;color:#444;margin:4px 0 6px">'
                         f'{E(use_text)}</p>')
            body += verdict_control(args.topic, number, 'art', f'{number}. {label_zh}', '')
    return body


def capture_rows(directory, bounds):
    rows = read(directory/'frames.json')
    if not rows:
        raise ValueError(f'No capture frames: {directory}')
    if any(not isinstance(r['tick'], int) for r in rows):
        raise ValueError(f'Capture ticks must be integers: {directory}')
    # The client clock is corrected backwards to the server's mid-scene, so a scene tick can repeat (same animation
    # occurrence, later render). The frames stay in the recorded render order and the timing follows that order.
    if all('seconds' in r for r in rows) and any(b['seconds'] <= a['seconds'] for a, b in zip(rows, rows[1:])):
        raise ValueError(f'Capture frames must be in render order: {directory}')
    for row in rows:
        path = directory/row['file']
        if not path.is_file():
            raise ValueError(f'Missing frame: {path}')
        with Image.open(path) as image:
            image.verify()
    selected = [r for r in rows if not bounds or bounds[0] <= r['tick'] <= bounds[1]]
    if len(selected) < 2:
        raise ValueError(f'Tick range needs at least two frames: {directory}')
    return selected


def crop_frame(directory, row, crop, zoom):
    with Image.open(directory/row['file']) as original:
        image = original.convert('RGB')
    if crop:
        x, y, w, h = crop
        if min(x, y) < 0 or min(w, h) <= 0 or x+w > image.width or y+h > image.height:
            raise ValueError(f'Crop outside frame: {row["file"]}')
        image = image.crop((x, y, x+w, y+h))
    if zoom != 1:
        image = image.resize((round(image.width*zoom), round(image.height*zoom)))
    return image


def ffmpeg_path():
    matches = sorted(p for p in (SHARED/'.local/tools/video-decode/imageio_ffmpeg/binaries').glob('ffmpeg*') if p.is_file())
    if not matches:
        raise ValueError('ffmpeg missing in .local/tools/video-decode/imageio_ffmpeg/binaries/')
    return matches[0]


def encode_timed_video(frames, durations, target, fps=20):
    """Encode variable-duration frames (PIL Images or file paths) at real speed via the local ffmpeg."""
    if not frames or len(frames) != len(durations):
        raise ValueError('encode_timed_video requires matching non-empty frames and durations')
    exe = ffmpeg_path()
    with tempfile.TemporaryDirectory(dir=target.parent) as directory_name:
        work = Path(directory_name)
        lines = ['ffconcat version 1.0']
        last_name = None
        for i, (frame, duration) in enumerate(zip(frames, durations)):
            if isinstance(frame, (str, Path)):
                name = Path(frame).resolve().as_posix()
            else:
                name = f'{i}.png'
                frame.save(work/name)
            last_name = name
            lines += [f"file '{name}'", f'option framerate {fps}', f'duration {duration:.9f}']
        lines += [f"file '{last_name}'", f'option framerate {fps}']
        (work/'frames.txt').write_text('\n'.join(lines)+'\n', encoding='utf-8')
        subprocess.run([str(exe), '-hide_banner', '-loglevel', 'error', '-y', '-f', 'concat', '-safe', '0',
                        '-i', str(work/'frames.txt'), '-vf', 'pad=ceil(iw/2)*2:ceil(ih/2)*2',
                        '-r', str(fps), '-fps_mode', 'cfr', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-movflags', '+faststart',
                        '-t', str(sum(durations)), str(target)], check=True)


def capture(args, stage):
    directory = Path(args.source).resolve()
    rows = capture_rows(directory, args.ticks)
    other = Path(args.compare).resolve() if args.compare else None
    other_rows = capture_rows(other, None) if other else []
    # Tick identity is necessary for an honest side-by-side comparison.
    by_tick = {r['tick']: r for r in other_rows}
    if other and any(r['tick'] not in by_tick for r in rows):
        raise ValueError('Comparison run is missing a selected tick')
    samples, labels, durations = [], [], []
    # Contact sheets sample evenly; the video and full-size crops retain every selected frame.
    indices = set(round(i*(len(rows)-1)/max(1, min(args.count, len(rows))-1)) for i in range(min(args.count, len(rows))))
    with tempfile.TemporaryDirectory(dir=stage) as directory_name:
        work = Path(directory_name)
        frame_paths = []
        for i, row in enumerate(rows):
            image = crop_frame(directory, row, args.crop, args.zoom)
            if other:
                right = crop_frame(other, by_tick[row['tick']], args.crop, args.zoom)
                joined = Image.new('RGB', (image.width+right.width, max(image.height, right.height)))
                joined.paste(image, (0, 0)); joined.paste(right, (image.width, 0)); image = joined
            frame_file = work/f'{i}.png'
            image.save(frame_file)
            frame_paths.append(frame_file)
            # A repeated scene tick still shows for one tick instead of a zero or negative frame duration.
            duration = max(rows[i+1]['tick']-row['tick'], 1)/20 if i+1 < len(rows) else 1/20
            durations.append(duration)
            if i in indices:
                samples.append(image)
                labels.append(f'#{i+1} · tick {row["tick"]}')
            if args.crop or args.zoom != 1:
                shutil.copy2(frame_file, stage/f'frame-{i+1:03d}-tick-{row["tick"]:06d}.png')
        encode_timed_video(frame_paths, durations, stage/'capture.mp4', fps=20)
    sheet(samples, labels, stage/'contact.png', args.columns)
    write_json(stage/'frames.json', dict(source=str(directory), compare=str(other) if other else None,
               frames=[dict(tick=r['tick'], duration=d) for r, d in zip(rows, durations)]))
    video = media('capture.mp4', '左：当前输入；右：对比输入' if other else '1 倍速', loop=True)
    if args.decision:
        # A user preview plays the real-speed video only; the contact sheet and crops stay for self-checks.
        return video
    body = f'<p>{len(rows)} 帧；tick {rows[0]["tick"]}–{rows[-1]["tick"]}；按 tick 间隔 / 20 秒播放，末帧 1 tick。</p>'
    body += video + media('contact.png', '帧号与实际 tick')
    body += '<a href="frames.json">帧与时长数据</a>'
    if args.crop or args.zoom != 1:
        body += '<p>原尺寸裁切／缩放帧：</p>' + ' '.join(f'<a href="frame-{i:03d}-tick-{r["tick"]:06d}.png">{r["tick"]}</a>' for i, r in enumerate(rows, start=1))
    return body


def copy_media(source, stage, prefix):
    path = Path(source).resolve()
    if not path.is_file():
        raise ValueError(f'Missing media: {path}')
    name = prefix+path.suffix
    shutil.copy2(path, stage/name)
    return name


def motion(args, stage):
    existing = OUT/args.topic
    body = ''
    for key, title, pattern in [('storyboard', '分镜', 'storyboard*.png'), ('animatic', '动态分镜', 'animatic.gif'),
                                ('strip', '真实片段渲染条', 'strip.png'), ('capture', '游戏截图／录像', 'capture*.png')]:
        if args.decision and key == 'strip':
            # A registered user preview shows playback only; the strip stays in the topic folder for self-checks.
            continue
        value = getattr(args, key)
        paths = [Path(v) for v in value] if value else sorted(existing.glob(pattern))
        body += f'<h2>{title}</h2>'
        body += ''.join(media(copy_media(p, stage, f'{key}-{i}'), p.stem) for i, p in enumerate(paths)) if paths else '<p>待提供</p>'
    review = Path(args.review) if args.review else existing/'review.json'
    body += '<h2>审图结果</h2>'
    if review.is_file():
        result = read(review)
        write_json(stage/'review.json', result)
        body += '<pre>'+E(json.dumps(result, ensure_ascii=False, indent=2))+'</pre>'
    else:
        body += '<p>待提供</p>'
    return body


def viewer_query(args):
    return urlencode(dict(model=args.model, clip=args.clip, expression=args.expression, autoplay='1'))


def viewer(args, stage):
    """Snapshot the game resources into the existing core-backed review viewer."""
    from pose_client import request
    from build_review_catalog import current_roles
    from review_models import register_runtime
    roles = {ident: (name, group) for ident, name, group in current_roles()}
    if args.model not in roles:
        raise ValueError(f'Unknown model: {args.model}')
    result = register_runtime(args.model)
    model = result['model']
    request(dict(op='release', id=result['id']))
    clips = {**model['clips'], **model.get('behavior_clips', {})}
    if args.clip not in clips:
        raise ValueError(f'Unknown clip {args.model}/{args.clip}')
    textures = {p.stem: 'data:image/png;base64,' + base64.b64encode(p.read_bytes()).decode('ascii')
                for p in sorted((ASSETS/'textures/entity'/args.model).glob('*.png'))}
    if args.expression != 'auto' and args.expression not in textures:
        raise ValueError(f'Unknown expression {args.model}/{args.expression}')
    write_json(stage/'model.json', model)
    # Already spliced above: the viewer must not apply these a second time.
    write_json(stage/'motions.json', dict(models={}))
    write_json(stage/'fit.json', dict(models={}))
    name, group = roles[args.model]
    entry = dict(id=args.model, name=name, group=group, url='model.json', textures=textures,
                 formScale=1.5 if args.model in ('reimu_deibu', 'reimu_wasa_deibu') else 1,
                 actions=list(clips), textureSize=model.get('texture_size', 128))
    catalog = dict(models=[entry], audio=[], motions='motions.json', fit='fit.json')
    (stage/'catalog.js').write_text('window.REVIEW_CATALOG='+json.dumps(catalog, ensure_ascii=False)+';\n', encoding='utf-8')
    for source, target in [('index.html', 'viewer.html'), ('style.css', 'style.css'),
                           ('app.js', 'app.js'), ('pose.js', 'pose.js'), ('route.js', 'route.js')]:
        shutil.copy2(ROOT/'preview/review'/source, stage/target)
    url = 'viewer.html?' + viewer_query(args)
    return f'<p><a href="{E(url, quote=True)}">打开动作查看器：{E(name)} · {E(args.clip)}</a></p><iframe title="动作查看器" src="{E(url, quote=True)}"></iframe>'


def collection(args, stage):
    """Page for an existing set of videos or still sheets, e.g. the life-review batch or an old/new prop comparison."""
    source = Path(args.source).resolve()
    videos = sorted(p for p in source.iterdir() if p.suffix.lower() in ('.mp4', '.png'))
    if not videos:
        raise ValueError(f'No mp4 or png files: {source}')
    items = verdict_item_questions(args.verdict_item)
    if items:
        if len(items) != len(videos):
            raise ValueError(f'--verdict-item needs one per file: {len(items)} for {len(videos)}')
        return ''.join(f'<h2>{n}. {E(label)}</h2>' + media(copy_media(p, stage, p.stem), '', loop=p.suffix.lower() == '.mp4')
                       + verdict_control(args.topic, n, 'motion', f'{n}. {label}', question)
                       for n, (p, (label, question)) in enumerate(zip(videos, items), 1))
    # Videos open straight into looping playback, as every page shown to the user (docs/roles/art.md).
    return ''.join(media(copy_media(p, stage, p.stem), p.stem, loop=p.suffix.lower() == '.mp4') for p in videos)


def moment_url(args):
    from build_player_entries import moment_entry_id

    selection = {'entry': moment_entry_id(args.topic)}
    if args.paper_cover:
        selection['paper'] = 1
    if args.model:
        selection['model'] = args.model
    return '../player.html?' + urlencode(selection)


def moment(args, stage):
    from build_player_entries import ATTACHMENT_MOMENTS, MOMENTS, moment_entry_id
    from build_preview_hub import build
    from build_review_catalog import current_roles

    if args.model and args.model not in {ident for ident, _, _ in current_roles()}:
        raise ValueError(f'Unknown runtime model: {args.model}')
    authored = read(ASSETS/'yukkuri_presentation/moments.json')['moments']
    if args.topic not in (*MOMENTS, *ATTACHMENT_MOMENTS, 'excited_leak') and args.topic not in authored:
        raise ValueError(f'Unknown moment: {args.topic}')
    ident = moment_entry_id(args.topic)
    catalog = OUT/'entries.json'
    entries = read(catalog)['entries'] if catalog.is_file() else []
    if not (OUT/'player.html').is_file() or not any(entry['id'] == ident for entry in entries):
        entries = build(OUT)['entries']
    entry = next(entry for entry in entries if entry['id'] == ident)
    if args.model and args.model not in ([entry['model']] if 'model' in entry else entry['variants']):
        raise ValueError(f'Model {args.model} cannot play moment {args.topic}')
    return f'<a href="{E(moment_url(args), quote=True)}">在放映室打开</a>'


def kit(args, stage):
    from build_player_entries import moment_entry_id

    library = ROOT/'standards/yukkuri-library'
    entries = read(library/'provenance/standard-expressions.json')['entries']
    selection = read(library/'expressions/runtime.json')
    java = '\n'.join(p.read_text(encoding='utf-8') for p in (ROOT/'src/main/java').rglob('*.java'))
    model = read(ASSETS/'yukkuri/reimu.json')
    clips = {**model['clips'], **read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models']['reimu']['clips']}
    revisions = read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models']
    spans = set()
    for species in selection['models']:
        runtime = read(ASSETS/'yukkuri'/(species+'.json'))
        selected = {**runtime['clips'], **runtime.get('behavior_clips',{}), **revisions.get(species,{}).get('clips',{})}
        spans.update((clip,a,b,face) for clip,row in selected.items() for a,b,face in row.get('expression_spans',[]))
    moments = read(ROOT/'standards/yukkuri-library/presentation/moments.json')['moments']
    usage = {}
    usage_rows = []
    for row in entries:
        ident = row['id']
        count = len(re.findall(r'"'+re.escape(ident)+r'"',java))
        span_count = sum(s[3]==ident for s in spans)
        moment_count = sum(any(face==ident for step in row['steps'] for _,face in step['faces'])
                           or row.get('condition_face')==ident for row in moments.values())
        usage[ident] = dict(java=count,face_spans=span_count,moments=moment_count)
        usage_rows.append(f'<li>{E(row["label"])} · {ident} · Java {count} / 片段表情段 {span_count} / 演出行 {moment_count}'
                          + (' · <strong>未使用</strong>' if count+span_count+moment_count==0 else '')+'</li>')
    write_json(stage/'usage.json',usage)
    body = ('<p>在放映室打开<a href="../player.html?entry=model-reimu">灵梦模型</a>，用表情菜单查看。'
            '引用数按 Java 字符串、片段表情段和演出行统计，片段表情段跨模型去重。A/B 相位单列。</p>'
            '<ul>'+''.join(usage_rows)+'</ul>')
    proof = [r['id'] for r in entries if sum(usage[r['id']].values())==0 and not r['id'].endswith('_b')][:6]
    body += '<h2>运行资源实绘：灵梦／魔理沙</h2>'
    for species in ('reimu','marisa'):
        images=[]
        for face in proof:
            opts=argparse.Namespace(model=species,prop=None,clip='idle',face=face,partner=None,before=None,
                                    size=[240,220],view=[0,5],node=args.node)
            images.append(render_strip(opts,stage,[0])[0])
        sheet(images,proof,stage/(species+'-faces.png'),6,(240,220))
        body += media(species+'-faces.png',species+' / 六种此前未使用表情（真实运行贴图与补丁）')
    body += '<h2>基本／通用动作</h2>'
    for ident in selection['kit_clips']:
        clip = clips[ident]
        count=len(re.findall(r'"'+re.escape(ident)+r'"|\b'+re.escape(ident.upper())+r'\b',java))
        body += f'<p><a href="../player.html?entry=motion-{ident}-reimu">{ident}</a> · {clip["duration"]:g} 秒 · Java {count}</p>'
    body += '<h2>演出数据行</h2><ul>'+''.join(
        f'<li><a href="../player.html?entry={moment_entry_id(ident)}">{E(ident)}</a> · '
        + E(' → '.join(step['clip'] for step in row['steps']))+'</li>' for ident, row in moments.items())+'</ul>'
    emotes = read(ASSETS/'textures/emote/emotes.json')
    shutil.copy2(ASSETS/'textures/emote/atlas.png',stage/'emotes.png')
    body += '<h2>头顶符号与太阳穴标记</h2>'+media('emotes.png')+'<ul>'+''.join('<li>'+E(row['id']+'：'+row['meaning'])+'</li>' for row in emotes['emotes'])+'</ul>'
    return body


class InboxReader(HTMLParser):
    """Import existing human-written inbox links once, keeping their decision text."""
    def __init__(self):
        super().__init__()
        self.items, self.item, self.field = [], None, None

    def handle_starttag(self, tag, attrs):
        if tag == 'li':
            self.item = dict(title='', decision='')
        if self.item is not None:
            if tag == 'a':
                self.item['url'] = dict(attrs)['href']
                self.field = 'title'
            elif tag == 'small':
                self.field = 'decision'

    def handle_data(self, data):
        if self.item is not None and self.field:
            self.item[self.field] += data

    def handle_endtag(self, tag):
        if tag in ('a', 'small'):
            self.field = None
        if tag == 'li' and self.item is not None:
            if 'url' not in self.item:
                raise ValueError('Existing inbox item has no link; cannot import it')
            self.item['id'] = Path(self.item['url']).parent.name
            self.item['decision'] = self.item['decision'].strip().removeprefix('要你决定：')
            self.items.append(self.item)
            self.item = None


def read_questions(path):
    """The numbered questions of a decision item: text, 2–4 options and an optional recommended index."""
    rows = read(Path(path))
    if not isinstance(rows, list) or not rows:
        raise ValueError('问题文件须为非空 JSON 数组。')
    questions = []
    for row in rows:
        text, options = (row.get('q'), row.get('options')) if isinstance(row, dict) else (None, None)
        if not isinstance(text, str) or not 0 < len(text) <= 300:
            raise ValueError('每题须有 1–300 字的问题文本。')
        if (not isinstance(options, list) or not 2 <= len(options) <= 4
                or not all(isinstance(option, str) and 0 < len(option) <= 80 for option in options)):
            raise ValueError('每题须有 2–4 个选项，每个 1–80 字。')
        recommended = row.get('recommended')
        if recommended is not None and (type(recommended) is not int or not 0 <= recommended < len(options)):
            raise ValueError('推荐项编号须在选项范围内。')
        questions.append(dict(q=text, options=options, **({'recommended': recommended} if recommended is not None else {})))
    return questions


class MetaGeneratorParser(HTMLParser):
    """Read <meta name="generator" content="..."> from a preview HTML file."""
    def __init__(self):
        super().__init__()
        self.generator = None

    def handle_starttag(self, tag, attrs):
        if tag.lower() != 'meta' or self.generator is not None:
            return
        mapping = {k.lower(): (v or '') for k, v in attrs}
        if mapping.get('name', '').strip().lower() == 'generator':
            self.generator = mapping.get('content', '').strip()


def html_generator(path):
    reader = MetaGeneratorParser()
    reader.feed(Path(path).read_text(encoding='utf-8', errors='replace'))
    return reader.generator


def resolve_preview_page(out, url):
    """Resolve an inbox URL pointing to an HTML file under `out` (.local/previews/)."""
    if not url:
        return None
    clean = url.split('#', 1)[0].split('?', 1)[0]
    if re.match(r'[a-zA-Z]+:', clean):
        return None
    out_resolved = Path(out).resolve()
    if clean.startswith('../'):
        candidate = (out_resolved / clean[3:]).resolve()
    elif clean.startswith('/.local/previews/'):
        candidate = (out_resolved / clean[len('/.local/previews/'):]).resolve()
    else:
        return None
    if not candidate.is_relative_to(out_resolved):
        return None
    if candidate.is_dir():
        candidate = candidate / 'index.html'
    return candidate if candidate.suffix.lower() == '.html' else None


def page_item_ids(out, item):
    """The per-item verdict ids of a card's review page, in page order (empty for a whole-card page)."""
    if is_demo(item):
        return []
    page = resolve_preview_page(out, item.get('url') or '')
    if not page or not page.is_file():
        return []
    markup = page.read_text(encoding='utf-8', errors='replace')
    return list(dict.fromkeys(html.unescape(ident) for ident in re.findall(r'data-verdict-id="([^"]+)"', markup)))


_FACE_TOPIC_RE = re.compile(r'(?:^|[-_/])(faces?|expr(?:ession)?s?|brows?|eyes?|mouth|blush)(?:[-_/.]|$)', re.I)
_FACE_TEXT_RE = re.compile(r'(表情|脸部|五官|眉毛|嘴型|腮红|换脸|吃惊|白眼|眯眼|受惊)')
_CLIP_TOPIC_RE = re.compile(r'(?:^|[-_/])(clips?|video)(?:[-_/.]|$)', re.I)
_CLIP_TEXT_RE = re.compile(r'(动作片段|片段对比|改前.*改后|动作对比)')


def validate_review_page(out, args, kind):
    """Refuse hand-built review pages lacking `<meta name="generator" content="preview.py faces|video">`."""
    if kind in ('decision', 'playtest') or getattr(args, 'entry', None) or args.id.startswith('demo-'):
        return kind
    url = getattr(args, 'url', None) or ''
    clean_url = url.split('#', 1)[0].split('?', 1)[0]
    if re.search(r'(?:^|/)(player|viewer)\.html$', clean_url):
        if kind == 'review':
            raise ValueError(
                'Refusing --kind review pointing to player/viewer: '
                'build face reviews with `preview.py faces` or clip reviews with `preview.py video`.'
            )
        return kind
    page_path = resolve_preview_page(out, url)
    if kind == 'review':
        if not page_path or not page_path.is_file():
            raise ValueError(
                f'Refusing --kind review ({url or "missing --url"}): page not found under .local/previews/. '
                'Build face reviews with `preview.py faces` or clip reviews with `preview.py video`.'
            )
        gen = html_generator(page_path)
        if gen not in ALLOWED_REVIEW_GENERATORS:
            raise ValueError(
                f'Refusing review page without generator meta tag ({url}): '
                'build face reviews with `preview.py faces` or clip reviews with `preview.py video`.'
            )
        return ALLOWED_REVIEW_GENERATORS[gen]
    if page_path and page_path.is_file():
        gen = html_generator(page_path)
        if gen in ALLOWED_REVIEW_GENERATORS:
            return kind
        topic_meta = page_path.parent / 'topic.json'
        if topic_meta.is_file():
            try:
                if read(topic_meta).get('command') in ('capture', 'collection', 'motion', 'kit'):
                    return kind
            except (OSError, ValueError):
                pass
        markup = page_path.read_text(encoding='utf-8', errors='replace')
        has_img = bool(re.search(r'<img\b', markup, re.I))
        has_video = bool(re.search(r'<video\b', markup, re.I))
        ident_and_url = f'{args.id} {clean_url}'
        title_and_html = f'{args.title or ""} {markup}'
        if has_img and (_FACE_TOPIC_RE.search(ident_and_url) or _FACE_TEXT_RE.search(title_and_html)):
            raise ValueError(
                f'Refusing face review page without generator meta tag ({url}): '
                'build it with `preview.py faces` (adds <meta name="generator" content="preview.py faces">).'
            )
        if has_video or (has_img and (_CLIP_TOPIC_RE.search(ident_and_url) or _CLIP_TEXT_RE.search(title_and_html))):
            raise ValueError(
                f'Refusing clip review page without generator meta tag ({url}): '
                'build it with `preview.py video` (adds <meta name="generator" content="preview.py video">).'
            )
    return kind


def _collection_ids(markup):
    ids = set()
    for match in re.finditer(r'data-collection="([^"]*)"', markup):
        ids.update(html.unescape(match.group(1)).split())
    return ids


def verify_inbox_card(target, card_id, expect_present, items):
    """Read back inbox/index.html (and demos/index.html for demos) and verify the card id state."""
    index_path = target / 'index.html'
    if not index_path.is_file():
        raise RuntimeError(f'Inbox index verification failed: {index_path} was not written.')
    markup = index_path.read_text(encoding='utf-8')
    marker = f'data-card-id="{E(card_id, quote=True)}"'
    import playtest_list

    accepting = playtest_list.demo_scenes()
    records = verdict_records(target.parent)
    if is_demo({'id': card_id}):
        # A demo card rides in the collection as the verdict id that judges its video.
        token = demo_token(target.parent, card_id, records, accepting)
        in_index = token in _collection_ids(markup)
        demos_path = target.parent / COLLECTION / 'index.html'
        in_demos = demos_path.is_file() and marker in demos_path.read_text(encoding='utf-8')
        if expect_present and not (in_index and in_demos):
            raise RuntimeError(f'Inbox index verification failed: added demo card {card_id!r} missing from {index_path} or {demos_path}.')
        if not expect_present and (in_index or in_demos):
            raise RuntimeError(f'Inbox index verification failed: removed demo card {card_id!r} still present in {index_path} or {demos_path}.')
    else:
        present = marker in markup
        if expect_present and not present:
            raise RuntimeError(f'Inbox index verification failed: added card {card_id!r} not found in {index_path}.')
        if not expect_present and present:
            raise RuntimeError(f'Inbox index verification failed: removed card {card_id!r} still present in {index_path}.')
    collection_tokens = _collection_ids(markup)
    missing = [
        item['id'] for item in items
        if (demo_token(target.parent, item['id'], records, accepting) not in collection_tokens if is_demo(item)
            else f'data-card-id="{E(item["id"], quote=True)}"' not in markup)
    ]
    if missing:
        raise RuntimeError(f'Inbox index verification failed: items.json cards missing from {index_path}: {", ".join(missing)}')


def render_player_video(entry, fps=30):
    """Render a player entry to OUT/player-video/<entry>.mp4 with scripts/player_video.mjs (headless Chrome driving the live
    player page of the review server, frames piped to ffmpeg) and return its inbox-relative URL."""
    node = shutil.which('node')
    if not node:
        raise ValueError('node not found on PATH')
    target = OUT/'player-video'/f'{entry}.mp4'
    scratch = ROOT/'.local/tmp'
    scratch.mkdir(parents=True, exist_ok=True)
    below_normal = getattr(subprocess, 'BELOW_NORMAL_PRIORITY_CLASS', 0)
    cmd = [node, str(ROOT/'scripts/player_video.mjs'), '--base', os.environ.get('MCYUKKURI_PLAYER_BASE', REVIEW_BASE),
           '--entry', entry, '--out', str(target), '--ffmpeg', str(ffmpeg_path()), '--fps', str(fps),
           '--tools', str(SHARED/'.local/tools/player-render'), '--tmp', str(scratch)]
    if os.environ.get('MCYUKKURI_CHROME'):
        cmd += ['--chrome', os.environ['MCYUKKURI_CHROME']]
    if os.environ.get('MCYUKKURI_CHROME_ARGS'):
        cmd += ['--chrome-args', os.environ['MCYUKKURI_CHROME_ARGS']]
    result = subprocess.run(cmd, text=True, encoding='utf-8', capture_output=True, creationflags=below_normal)
    if result.returncode:
        raise ValueError(f'player video for {entry} failed: {result.stderr.strip()[-600:]}')
    print(result.stdout.strip())
    return f'../player-video/{entry}.mp4'


def inbox(args):
    target = OUT/'inbox'
    target.mkdir(parents=True, exist_ok=True)
    items_path = target/'items.json'
    previous_items = items_path.read_bytes() if items_path.is_file() else None
    items = read_inbox(target)
    if args.action == 'add':
        from review_verdicts import validate_id

        validate_id(args.id)
        item = dict(id=args.id, title=args.title)
        if args.decision is not None:
            item['decision'] = args.decision
        if args.url is not None:
            item['url'] = args.url
        kind = args.kind
        if entry := args.entry:
            validate_id(entry)
            if args.scene or args.questions_json:
                raise ValueError('--entry 不能与 --scene 或 --questions-json 合用。')
            if not any(row['id'] == entry and row['tag'] == 'look-only'
                       for row in read(OUT/'entries.json')['entries']):
                raise ValueError(f'Unknown look-only player entry: {entry}')
            item.update(url=args.url or '../player.html?'+urlencode({'entry': entry}), entry=entry)
            if not getattr(args, 'no_video', False):
                item['video'] = render_player_video(entry, getattr(args, 'fps', 30))
        if args.scene is not None:
            if kind not in (None, 'playtest'):
                raise ValueError('--scene 只用于试玩条目。')
            validate_id(args.scene)
            kind = 'playtest'
            item['scene'] = args.scene
        if args.questions_json is not None:
            if kind not in (None, 'decision'):
                raise ValueError('--questions-json 只用于决定条目。')
            kind = 'decision'
            item['questions'] = read_questions(args.questions_json)
        if kind == 'decision':
            if 'questions' not in item:
                raise ValueError('决定条目须用 --questions-json 提供问题。')
        else:
            if not item.get('decision'):
                raise ValueError('条目须用 --decision 写明要用户决定什么。')
            if not item.get('url') and not item.get('entry') and not item.get('scene'):
                raise ValueError('条目须用 --url、--entry 或 --scene 提供链接。')
        kind = validate_review_page(OUT, args, kind)
        kind = kind or infer_kind(item)
        by = (getattr(args, 'by', None) or '').strip()
        if not by and (kind == 'art' or args.kind == 'review'):
            raise ValueError('美术与审阅条目须用 --by "<模型> · <推理强度>" 写明负责的模型与推理强度。')
        if by:
            item['by'] = by
        if args.look_only or entry:
            item['tag'] = 'look-only'
        item['kind'] = kind
        items = [old for old in items if old['id'] != args.id] + [item]
        verify = [(args.id, True)]
    elif args.action == 'video':
        matches = [item for item in items if item['id'] == args.id and item.get('entry')]
        if not matches:
            raise ValueError(f'Unknown player card: {args.id}')
        matches[0]['video'] = render_player_video(matches[0]['entry'], args.fps)
        verify = [(args.id, True)]
    elif args.action == 'set-by':
        by = (args.by or '').strip()
        if not by:
            raise ValueError('--by 不能为空。')
        matches = [item for item in items if item['id'] == args.id]
        if not matches:
            raise ValueError(f'Unknown inbox item: {args.id}')
        matches[0]['by'] = by
        verify = [(args.id, True)]
    elif args.action == 'prune':
        records = verdict_records(OUT)
        removed = [item for item in items if passed_card(OUT, item, records)]
        for item in removed:
            print(f'{"would remove" if args.dry_run else "remove"} {item["id"]}')
        print(f'prune: {len(removed)} card(s) {"would be " if args.dry_run else ""}removed')
        if args.dry_run or not removed:
            return
        gone = {item['id'] for item in removed}
        items = [item for item in items if item['id'] not in gone]
        verify = [(ident, False) for ident in gone]
    else:
        items = [item for item in items if item['id'] != args.id]
        verify = [(args.id, False)]
    for item in items:
        if item.get('kind') not in KINDS:
            item['kind'] = infer_kind(item)
    write_json(items_path, items)
    catalog = OUT/'entries.json'
    try:
        refresh_inbox(OUT, read(catalog)['entries'] if catalog.is_file() else [], force=True)
        for ident, present in verify:
            verify_inbox_card(target, ident, expect_present=present, items=items)
    except Exception:
        if previous_items is None:
            items_path.unlink(missing_ok=True)
        else:
            tmp = items_path.with_name(items_path.name + '.tmp')
            tmp.write_bytes(previous_items)
            os.replace(tmp, items_path)
        raise


def read_inbox(target):
    database = target/'items.json'
    if database.is_file():
        items = read(database)
        for item in items:
            if item.get('kind') not in KINDS:
                item['kind'] = infer_kind(dict(item, kind=None))
        return items
    if (target/'index.html').is_file():
        reader = InboxReader()
        reader.feed((target/'index.html').read_text(encoding='utf-8'))
        return reader.items
    return []


KINDS = {'decision': '要你决定', 'motion': '动作', 'art': '美术', 'playtest': '试玩'}
REVIEWABLE = ('motion', 'art')


def infer_kind(item):
    """Best guess of an inbox item's kind from its entry, url, id and text."""
    if item.get('questions'):
        return 'decision'
    url, ident = item.get('url') or '', item['id']
    if item.get('scene') or 'playtest' in ident or 'playtest' in url:
        return 'playtest'
    if item.get('entry') or re.search(r'(player|viewer)\.html', url) or 'motion' in ident + url:
        return 'motion'
    if re.search(r'(^|[-_])art([-_]|$)|props|models', ident + ' ' + url) or item.get('tag') == 'look-only':
        return 'art'
    if '试玩' in item.get('title', ''):
        return 'playtest'
    return 'art'


def thumbnail(out, item, entries):
    """Relative image URL for an inbox card: the player entry image or the first image of the topic page."""
    entry = next((row for row in entries if row['id'] == item.get('entry')), None)
    if entry and entry.get('image'):
        image = entry['image']
        return image if image.startswith('/') else '../'+image
    url = item.get('url') or ''
    if not url:
        return None
    match = re.fullmatch(r'\.\./([\w-]+)/[^?#]*', url.split('?')[0])
    page_file = out/match[1]/(match[0].rsplit('/', 1)[1] or 'index.html') if match else None
    if page_file and page_file.suffix == '.html' and page_file.is_file():
        text = page_file.read_text(encoding='utf-8', errors='replace')
        src = (re.search(r'<img[^>]+src="([^"]+)"', text)
               or re.search(r'<video[^>]+poster="([^"]+)"', text))
        if src and not re.match(r'[a-z]+:|/', src[1]) and (page_file.parent/src[1]).is_file():
            return f'../{match[1]}/{src[1]}'
    return None


def inbox_card(item, image):
    kind = item['kind']
    card_id = E(item['id'], quote=True)
    ident = card_id
    thumb = f'<img class="thumb" loading="lazy" src="{E(image, quote=True)}" alt="">' if image else ''
    if item.get('video'):
        thumb = f'<video class="thumb" controls preload="metadata" src="{E(item["video"], quote=True)}"></video>'
    reviewable = kind in REVIEWABLE
    status = ' data-reviewable data-status="pending"' if reviewable else ''
    badge = '<span class="badge">待审</span>' if reviewable else ''
    verdict = f'<div data-verdict-id="{ident}" data-kind="{kind}"></div>' if reviewable else ''
    link = (f'<a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">'
            f'{"在 3D 放映室打开" if item.get("video") else "打开预览"}</a>' if item.get('url') else '')
    by = f'<p class="by">负责：{E(item["by"])}</p>' if item.get('by') else ''
    return (f'<article class="card" data-card-id="{card_id}"{status}>{thumb}<h3>{E(item["title"])}</h3>{by}'
            f'<p class="decision">要你决定：{E(item.get("decision", ""))}</p>'
            f'<div class="meta">{link}{badge}</div>'
            f'{verdict}</article>')


def decision_card(item):
    """A question set: numbered options (recommended first) and a free note per question, answered through /verdict."""
    link = (f'<a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">打开预览</a>'
            if item.get('url') else '')
    questions = []
    for number, question in enumerate(item['questions'], 1):
        options = list(enumerate(question['options']))
        if 'recommended' in question:
            options.sort(key=lambda pair: pair[0] != question['recommended'])
        buttons = ''.join(
            f'<button type="button" class="option" data-option="{E(text, quote=True)}" aria-pressed="false">'
            f'{E(text)}{"（推荐）" if index == question.get("recommended") else ""}</button>'
            for index, text in options)
        questions.append(
            f'<div class="question" data-question="{number}"><p class="q">{number}. {E(question["q"])}</p>'
            f'<div class="options">{buttons}</div>'
            f'<textarea class="note" rows="2" maxlength="500" placeholder="备注（可选，最多 500 字）"'
            f' aria-label="第 {number} 问备注"></textarea><output class="choice" role="status"></output></div>')
    card_id = E(item['id'], quote=True)
    by = f'<p class="by">负责：{E(item["by"])}</p>' if item.get('by') else ''
    return (f'<article class="card" data-card-id="{card_id}" data-decision-id="{card_id}"><h3>{E(item["title"])}</h3>{by}'
            f'<div class="meta">{link}</div>{"".join(questions)}</article>')


def playtest_card(item):
    """A manually listed playtest scene; playtest.js resolves its runtime commit and verdict id with the live rows."""
    link = (f'<a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">打开预览</a>'
            if item.get('url') else '')
    watch = f'<p class="decision">看点：{E(item.get("decision", ""))}</p>' if item.get('decision') else ''
    by = f'<p class="by">负责：{E(item["by"])}</p>' if item.get('by') else ''
    return (f'<article class="card" data-card-id="{E(item["id"], quote=True)}" data-manual-scene="{E(item["scene"], quote=True)}"'
            f' data-title="{E(item["title"], quote=True)}"><h3>{E(item["title"])}</h3>{by}'
            f'<div class="meta"><span class="chip-new">手动登记</span>{link}</div>{watch}'
            '<div class="manual-verdict"></div></article>')


COLLECTION = 'demos'


def is_demo(item):
    """An auto-recorded interaction demo (the `demo-<scene>` ids demo_record and colab_capture publish): one card each in the collection."""
    return item['id'].startswith('demo-')


def demo_scene(out, card_id, digest=None):
    """The museum scene a demo card shows: its digest's scene, else its own `demo-<scene>` id."""
    if digest is None:
        path = Path(out)/card_id/'digest.json'
        digest = read(path) if path.is_file() else {}
    return (digest.get('scene') or {}).get('id') or card_id[len('demo-'):]


def demo_verdict(out, card_id, accepting=None, digest=None):
    """(verdict id, kind) of a demo card. The demo of a watch-only scene still waiting for playtest acceptance (`accepting`,
    default playtest_list.demo_scenes()) writes the same `playtest.<scene>.<runtime>` record as the in-game 待看 row, so
    passing it frees the scene; every other demo keeps its own `demo-<scene>` record, so earlier verdicts stay."""
    import playtest_list

    if accepting is None:
        accepting = playtest_list.demo_scenes()
    scene = demo_scene(out, card_id, digest)
    if scene not in accepting:
        return card_id, 'motion'
    return playtest_list.playtest_verdict(scene), 'playtest'


def demo_recorded(out, scene):
    """When the scene's current demo video was recorded, else '' (no video or no capture time)."""
    path = Path(out)/f'demo-{scene}'/'digest.json'
    digest = read(path) if path.is_file() else {}
    return (digest.get('recording') or {}).get('recorded') or ''


def demo_record(out, card_id, records, digest=None):
    """The record that judges the demo's current video, else None while it waits (playtest_list.resolve_verdict)."""
    import playtest_list

    if digest is None:
        path = Path(out)/card_id/'digest.json'
        digest = read(path) if path.is_file() else {}
    return playtest_list.resolve_verdict(demo_scene(out, card_id, digest), records,
                                         recorded=(digest.get('recording') or {}).get('recorded') or '')


def demo_token(out, card_id, records, accepting=None):
    """The verdict id the inbox's collection card counts a demo under: the record that judges its current video, else its
    canonical id (where its next verdict is written)."""
    path = Path(out)/card_id/'digest.json'
    digest = read(path) if path.is_file() else {}
    record = demo_record(out, card_id, records, digest)
    return record['id'] if record else demo_verdict(out, card_id, accepting, digest)[0]


def passed_card(out, item, records):
    """Whether a demo or playtest inbox card carries a current pass, so `inbox prune` removes it. Every card reads the one
    record playtest_list.resolve_verdict gives it: a demo card's is the verdict on its current video, a manual playtest
    card's the runtime's (a number like `WT-13` names the same scene as the live row). A scene with a manual card counts as
    hands-on (playtest_list.watch_only), so a watch-only body is accepted by that card's own verdict."""
    import playtest_list

    if not is_demo(item) and not item.get('scene') and (item.get('kind') or infer_kind(item)) in REVIEWABLE:
        ids = page_item_ids(out, item)
        if ids or item.get('entry'):  # a player card is judged under its own card id
            return all(records.get(ident) and records[ident]['verdict'] == 'pass' for ident in ids or [item['id']])
    if is_demo(item):
        record = demo_record(out, item['id'], records)
    else:
        scene = playtest_list.scene_named(item.get('scene') or '')
        if scene is None:
            return False
        record = playtest_list.resolve_verdict(scene.id, records)
    return bool(record and record['verdict'] == 'pass')


def verdict_records(out=None):
    from review_verdicts import latest

    return latest((out or OUT).parent/'reports/verdicts.jsonl')


def collection_card(item):
    """The inbox card of a collection (the demo collection or a page with per-item verdicts): no verdict of its own;
    verdicts.js keeps its pending count live using each waiting item's server-baked cutoff (`data-collection-after`)."""
    ids = ' '.join(item['ids'])
    after = json.dumps(item.get('after') or {}, ensure_ascii=False, separators=(',', ':'))
    thumb = f'<img class="thumb" loading="lazy" src="{E(item["thumb"], quote=True)}" alt="">' if item.get('thumb') else ''
    status = 'pending' if item['pending'] else 'pass'
    by = f'<p class="by">负责：{E(item["by"])}</p>' if item.get('by') else ''
    return (f'<article class="card" data-card-id="{E(item["id"], quote=True)}" data-reviewable data-status="{status}" '
            f'data-collection="{E(ids, quote=True)}" data-collection-pending="{E(" ".join(item["waiting"]), quote=True)}" '
            f'data-collection-after="{E(after, quote=True)}">{thumb}'
            f'<h3>{E(item["title"])}（{len(item["ids"])} {item.get("unit", "段")}，待审 '
            f'<span class="collection-pending">{item["pending"]}</span>）</h3>{by}'
            f'<p class="decision">要你决定：{E(item["decision"])}</p>'
            f'<div class="meta"><a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">打开预览</a></div></article>')


def demo_card(item, digest, records, out, accepting=None):
    """One demo in the collection: its videos, the scene line, and the verdict on its current video, shown under the row's
    own `demo-<scene>` id or the scene's playtest id (the page follows `data-verdict-lookup-id`, empty while it waits)."""
    ident = item['id']
    verdict, kind = demo_verdict(out, ident, accepting, digest)
    record = demo_record(out, ident, records, digest)
    base = f'../{ident}/'
    videos = [segment['file'] for segment in digest.get('segments', ())] or sorted(
        path.name for path in (Path(out)/ident).glob('demo*.mp4'))
    clips = ''.join(
        f'<figure><video controls preload="none" poster="{E(base, quote=True)}thumb.jpg" src="{E(base + name, quote=True)}"></video>'
        f'<figcaption>第 {number}/{len(videos)} 段</figcaption></figure>' for number, name in enumerate(videos, 1))
    recorded = digest.get('recording', {}).get('recorded') or ''
    chips = f'<span class="badge">待审</span><span class="chip-status">录像 {E(recorded[5:16].replace("T", " "))}</span>'
    if digest.get('flags'):
        chips += f'<span class="chip-status">自动标记 {len(digest["flags"])}</span>'
    title = item['title']
    if kind == 'playtest':
        title = (digest.get('scene') or {}).get('label') or title
    return (f'<article class="card demo" data-card-id="{E(ident, quote=True)}" data-reviewable data-status="pending">'
            f'<h3><a target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">{E(title)}</a></h3>'
            f'<p class="decision">{E(item.get("decision", ""))}</p><div class="clips">{clips}</div>'
            f'<div class="meta">{chips}</div>'
            f'<div data-verdict-id="{E(verdict, quote=True)}" data-verdict-lookup-id="{E(record["id"] if record else "", quote=True)}" '
            f'data-verdict-after="{E(recorded, quote=True)}" '
            f'data-kind="{kind}" data-title="{E(title[:80], quote=True)}"></div></article>')


def write_demo_collection(out, demos, records, accepting=None):
    """The collection page of every registered demo, grouped by museum field, newest first (field groups by their newest demo)."""
    cards = []
    for item in demos:
        path = out/item['id']/'digest.json'
        digest = read(path) if path.is_file() else {}
        scene = digest.get('scene', {})
        recorded = digest.get('recording', {}).get('recorded') or ''
        cards.append((recorded, scene.get('field_title') or scene.get('field') or '未分组', item, digest))
    groups = {}
    for card in sorted(cards, key=lambda c: c[0], reverse=True):
        groups.setdefault(card[1], []).append(card)
    waits = {item['id']: demo_record(out, item['id'], records) is None for item in demos}
    pending = sum(waits.values())
    sections = []
    for field, rows in groups.items():
        waiting = sum(1 for _, _, item, _ in rows if waits[item['id']])
        sections.append(f'<section class="kind" data-kind="motion"><h2>{E(field)}<small>待审 <span class="pending-count">{waiting}</span>'
                        f' / 共 {len(rows)}</small></h2><div class="cards demos">'
                        + ''.join(demo_card(item, digest, records, out, accepting) for _, _, item, digest in rows) + '</div></section>')
    head = (f'<header><h1>动作待审合集</h1><span>待审 <b id="pending-total">{pending}</b> / 共 {len(demos)} 段</span>'
            '<label class="filter"><input type="checkbox" id="only-pending"> 只看待审</label>'
            '<a href="../inbox/index.html">待你查看</a></header>')
    style = ('.inbox .demos{grid-template-columns:repeat(auto-fill,minmax(min(100%,34rem),1fr))}'
             '.inbox .demo .clips{display:grid;grid-template-columns:repeat(auto-fit,minmax(15rem,1fr));gap:.5rem}'
             '.inbox .demo figure{margin:0}.inbox .demo video{width:100%;border-radius:6px;background:#15171a}'
             '.inbox .demo figcaption{color:#99a;font-size:.85rem}')
    doc = ('<!doctype html><html lang="zh-CN"><meta charset="utf-8">'
           '<meta name="viewport" content="width=device-width,initial-scale=1"><title>动作待审合集</title>'
           f'<link rel="stylesheet" href="/preview/review/verdicts.css"><style>{style}</style>'
           f'<body class="inbox">{head}<main>{"".join(sections)}</main>'
           '<script type="module" src="/preview/review/verdicts.js"></script></body></html>')
    target = out/COLLECTION
    target.mkdir(parents=True, exist_ok=True)
    atomic_write_text(target/'index.html', doc)
    newest = cards and max(cards, key=lambda c: c[0])[2]
    return pending, (f'../{newest["id"]}/thumb.jpg' if newest and (out/newest['id']/'thumb.jpg').is_file() else None)


def write_inbox_page(target, items, entries=()):
    out = target.parent
    sections = []
    # The demos fold into one collection card (with its own page); it rides at the newest end of the motion cards.
    demos = [item for item in items if is_demo(item)]
    items = [item for item in items if not is_demo(item)]
    records = verdict_records(out)
    if demos:
        import playtest_list

        accepting = playtest_list.demo_scenes()
        pending, thumb = write_demo_collection(out, demos, records, accepting)
        tokens = {item['id']: demo_token(out, item['id'], records, accepting) for item in demos}
        waiting, after = [], {}
        for item in demos:
            path = out/item['id']/'digest.json'
            digest = read(path) if path.is_file() else {}
            if demo_record(out, item['id'], records, digest) is None:
                token = tokens[item['id']]
                waiting.append(token)
                after[token] = (digest.get('recording') or {}).get('recorded') or ''
        items.append(dict(id=COLLECTION, kind='motion', collection=True, pending=pending, thumb=thumb,
                          ids=list(tokens.values()), waiting=waiting, after=after,
                          url=f'../{COLLECTION}/index.html', title='动作待审合集',
                          decision='逐段看录像，每段点通过或不通过（不通过时写哪里不对）'))
    else:
        (out / COLLECTION / 'index.html').unlink(missing_ok=True)
    # `inbox add` appends (re-adding moves an item to the end), so reversing puts the newest cards first.
    items = list(reversed(items))
    for kind, name in KINDS.items():
        # Manually listed scenes ride along with the live 试玩 section; their runtime-commit verdict ids are filled in
        # by playtest.js along with the live rows.
        group = [item for item in items if (item.get('kind') or infer_kind(item)) == kind
                 and not (kind == 'playtest' and item.get('scene'))]
        if not group:
            continue
        count = (f'待审 <span class="pending-count">{len(group)}</span> / 共 {len(group)}'
                 if kind in REVIEWABLE else f'共 {len(group)}')
        def card(item):
            # A review page with per-item controls counts its items, not one whole-card verdict.
            ids = page_item_ids(out, item)
            if ids:
                waiting = [ident for ident in ids if ident not in records]
                return collection_card(dict(item, ids=ids, pending=len(waiting), waiting=waiting,
                                            after={ident: '' for ident in waiting}, unit='项'))
            return inbox_card(dict(item, kind=kind), thumbnail(out, item, entries))

        cards = (''.join(decision_card(item) for item in group) if kind == 'decision'
                 else ''.join(collection_card(item) if item.get('collection') else card(item) for item in group))
        sections.append(f'<section class="kind" data-kind="{kind}"><h2>{name}<small>{count}</small></h2>'
                        f'<div class="cards">{cards}</div></section>')
    pending = sum(1 for item in items if (item.get('kind') or infer_kind(item)) in REVIEWABLE)
    # The in-game 待看 rows and the manually listed scenes are filled in by playtest.js from the server's /playtest. Every
    # manually listed scene shows, a watch-only one too: the card's own verdict accepts it and no demo is recorded.
    manuals = ''.join(playtest_card(item) for item in items
                      if (item.get('kind') or infer_kind(item)) == 'playtest' and item.get('scene'))
    sections.insert(0, '<section class="kind" id="playtest-live" data-kind="playtest"><h2>试玩（游戏内待看）<small>读取中…</small></h2>'
                       f'<div class="cards">{manuals}</div></section>')
    body = ''.join(sections)
    head = (f'<header><h1>待你查看</h1><span>待审 <b id="pending-total">{pending}</b> 项</span>'
            '<label class="filter"><input type="checkbox" id="only-pending"> 只看待审</label>'
            '<a href="../index.html">工作台首页</a></header>')
    doc = ('<!doctype html><html lang="zh-CN"><meta charset="utf-8">'
           '<meta name="viewport" content="width=device-width,initial-scale=1"><title>待你查看</title>'
           f'<link rel="stylesheet" href="/preview/review/verdicts.css"><body class="inbox loading">{head}<main>{body}</main>'
           '<script type="module" src="/preview/review/verdicts.js"></script>'
           '<script type="module" src="/preview/review/playtest.js"></script>'
           '<script type="module" src="/preview/review/decisions.js"></script></body></html>')
    atomic_write_text(target/'index.html', doc)


def refresh_inbox(out, entries, force=False):
    target = out/'inbox'
    target.mkdir(parents=True, exist_ok=True)
    if not force and not (target/'items.json').exists() and (target/'index.html').exists():
        return  # A hand-written inbox is imported only on an explicit add/remove.
    live_clips = {(entry['model'], entry['clip']): entry['id'] for entry in entries
                  if entry['category'] == 'performances' and 'clip' in entry}
    items = read_inbox(target)
    for item in items:
        url = item.get('url') or ''
        viewer = re.fullmatch(r'\.\./([\w-]+)/viewer\.html\?(.+)', url)
        if viewer and viewer[1] == item['id']:
            source = out/viewer[1]/'topic.json'
            topic = read(source) if source.is_file() else {}
            if topic.get('command') == 'viewer':
                inputs = argparse.Namespace(**topic['inputs'])
                entry = live_clips.get((inputs.model, inputs.clip))
                if (entry and inputs.expression == 'auto' and viewer[2] == viewer_query(inputs)
                        and item.get('decision') == inputs.decision and item['title'] == topic['title']):
                    item.update(url='../player.html?'+urlencode({'entry': entry, 'autoplay': 1}),
                                entry=entry, tag='look-only')
        legacy = re.fullmatch(r'C:/Program Files/Git/\.local/previews/([\w-]+/index\.html)', url)
        if legacy and (out/legacy[1]).is_file():
            item['url'] = '../'+legacy[1]
    for item in items:
        item.setdefault('kind', infer_kind(item))
    write_inbox_page(target, items, entries)


def parser():
    ap = argparse.ArgumentParser(description=__doc__)
    commands = ap.add_subparsers(dest='command', required=True)
    for name in ('strip', 'capture', 'motion', 'collection'):
        p = commands.add_parser(name)
        p.add_argument('topic', type=valid_topic)
        p.add_argument('--title')
        p.add_argument('--decision', help='also add to the review inbox with this decision')
        if name in ('strip', 'capture'):
            p.add_argument('--columns', type=int, default=4)
        if name == 'strip':
            group = p.add_mutually_exclusive_group(required=True)
            group.add_argument('--model'); group.add_argument('--prop')
            p.add_argument('--clip', default='idle')
            p.add_argument('--face', help='runtime expression id; with --before and --face-preset, the before-side face')
            p.add_argument('--face-preset', help='preset JSON composed as a draft with the runtime face library')
            p.add_argument('--texture', help='atlas PNG drawn instead of the face texture (geometry of --face, default neutral)')
            p.add_argument('--draft-clip', help='draft clip JSON (runtime units, bones by name) played by --model instead of --clip')
            time = p.add_mutually_exclusive_group()
            time.add_argument('--times', default='0s,0.25s,0.5s,0.75s')
            time.add_argument('--beats', help='one time (seconds or ticks), then optional label per line')
            p.add_argument('--partner'); p.add_argument('--partner-offset', type=float, nargs=3, help='model units, default 20 0 0; the game places a nuzzling pair itself')
            p.add_argument('--partner-clip', help='clip the partner plays on the same clock (default: --clip, or the other side of a nuzzle)')
            p.add_argument('--scale', type=float, help='growth/body scale of --model (e.g. 0.42 for a baby)')
            p.add_argument('--partner-scale', type=float, help='growth/body scale of --partner')
            p.add_argument('--belly', type=float, help='pregnant belly of --model, 0..1 (full term); labour clips press as in the game')
            p.add_argument('--birth', help='with --belly in a labour clip and the postpartum rest after it: the form of the one child born')
            p.add_argument('--birth-scale', type=float, help='size of that child (default: the ordinary live birth size)')
            p.add_argument('--bow', action='store_true', help='the mouth goes to food on the ground: a tall body, or one with a --belly, bows as in the game')
            p.add_argument('--partner-yaw', type=float, default=0, help='degrees the --partner is turned against --model')
            p.add_argument('--partner-to', type=float, nargs=3, help='offset the --partner has moved to by the last time, at an even pace')
            p.add_argument('--step', type=float, help='seconds between the --times: a hat then follows its neighbour as in the game instead of standing settled')
            p.add_argument('--paper-cover', action='store_true', help='drape the live-fitted newspaper tent over each model')
            p.add_argument('--leash-loop', action='store_true', help='wrap the live-fitted vanilla lead rope loop around each model')
            p.add_argument('--ice-shell', action='store_true', help='wrap the live-fitted bevelled cold-stiff ice shell around each model')
            p.add_argument('--ice-crack', type=int, default=0, choices=(0, 1, 2, 3), help='chisel crack stage 0..3 on --ice-shell')
            p.add_argument('--ice-growth', type=float, default=1.0, help='ice shell growth fraction 0..1 on --ice-shell')
            p.add_argument('--mouth-prop', help='prop mesh held between the lips, mouth closed on it (e.g. mouth_grass)')
            p.add_argument('--hat-prop', help='worn prop hat drawn on hat_follow in place of the model hat (e.g. aquatic_basin_hat)')
            p.add_argument('--hat-form', default='aquatic_marisa', help='hat_vessel.json scale form of --hat-prop')
            p.add_argument('--hull', help='seat the model on the captain seat of this hull_bounds form (e.g. aquatic_basin_hat_turned), own hat hidden')
            p.add_argument('--hull-rock', action='store_true', help='rock the --hull and its rider as the game does for a rump dance aboard (aquatic_hull.json dance_rock_*)')
            p.add_argument('--before', help='before checkout path or Git ref, using the same camera and times')
            p.add_argument('--before-clip', help='clip id to play on --before when replacing a placeholder clip')
            p.add_argument('--before-face', help='face id to show on --before when replacing a placeholder face')
            p.add_argument('--wall', type=float, nargs=3, action='append', metavar=('X', 'Z', 'BLOCKS'),
                           help='wall face beside each model: horizontal direction from the body axis and distance in blocks; '
                                'repeat for more faces. Loose parts give way as in the game and an unyielded comparison is added')
            p.add_argument('--yaw', type=float, nargs='+', default=[0], metavar='DEGREES',
                           help='turn each model about its vertical axis (with --wall); two values turn it evenly from the first frame to the last')
            p.add_argument('--size', type=int, nargs=2, default=[360, 300])
            p.add_argument('--view', type=float, nargs=2, action='append', metavar=('AZ', 'EL'),
                           help='camera azimuth/elevation; repeat for one row per view')
            p.add_argument('--camera', type=float, nargs=4, metavar=('X', 'Y', 'Z', 'RADIUS'),
                           help='close-up: look at this model-space point with this half extent (model units) instead of framing the whole model')
            p.add_argument('--node', default='node')
        elif name == 'capture':
            p.add_argument('--source', required=True, help='.local/captures/<run>/<view>')
            p.add_argument('--compare', help='second view directory, matched by actual tick')
            p.add_argument('--ticks', type=int, nargs=2)
            p.add_argument('--crop', type=int, nargs=4, metavar=('X', 'Y', 'W', 'H'))
            p.add_argument('--zoom', type=float, default=1)
            p.add_argument('--count', type=int, default=16, help='contact sheet samples; video retains all frames')
        elif name == 'motion':
            for key in ('storyboard', 'animatic', 'strip', 'capture'):
                p.add_argument('--'+key, nargs='+')
            p.add_argument('--review', help='capture-review JSON; displayed without interpreting verdicts')
        else:
            p.add_argument('--source', required=True)
            p.add_argument('--verdict-item', action='append', metavar='LABEL|QUESTION',
                           help='one per file in name order: its heading, its question and its own verdict control')
            p.add_argument('--by', help='model · effort responsible, shown on the inbox card (required with --verdict-item)')
            p.add_argument('--no-inbox', action='store_true', help='keep the page out of the review inbox')
    ib = commands.add_parser('inbox').add_subparsers(dest='action', required=True)
    for action in ('add', 'remove'):
        p = ib.add_parser(action)
        p.add_argument('id')
        if action == 'add':
            p.add_argument('--title', required=True)
            p.add_argument('--decision', help='what the user must decide (not needed for --kind decision)')
            link = p.add_mutually_exclusive_group()
            link.add_argument('--url')
            link.add_argument('--entry', help='live player entry id for look-only review')
            p.add_argument('--look-only', action='store_true', help='mark a static page as an art item with verdict buttons')
            p.add_argument('--kind', choices=sorted([*KINDS, 'review']), help='review requires a preview.py faces|video page; motion/art get pass/fail buttons; decision asks numbered questions; default inferred from url and entry')
            p.add_argument('--no-video', action='store_true', help='with --entry, skip rendering the smooth MP4')
            p.add_argument('--fps', type=int, default=30, help='with --entry, frame rate of the rendered MP4')
            p.add_argument('--scene', help='with --kind playtest, list this museum scene beside the live rows')
            p.add_argument('--questions-json', help='with --kind decision, JSON file [{"q": "...", "options": [...], "recommended": 0}]')
            p.add_argument('--by', help='model · effort responsible for the work (e.g. "GPT 6.3 Astra · high"); required for '
                                        '--kind art and --kind review, shown on the card as 负责：<by>')
    rv = ib.add_parser('video', help='(re)render the smooth MP4 of an existing player card')
    rv.add_argument('id')
    rv.add_argument('--fps', type=int, default=30)
    set_by = ib.add_parser('set-by', help='set the responsible model · effort line on an existing card')
    set_by.add_argument('id')
    set_by.add_argument('by', metavar='BY', help='model · effort responsible (shown under the title)')
    ib.add_parser('prune').add_argument('--dry-run', action='store_true',
                                        help='print the cards whose current verdict is a pass, change nothing')
    commands.add_parser('verdicts', help='print the latest verdict per id as JSON')
    fp = commands.add_parser('faces', help='before/after runtime faces in the standard review layout (Reimu + Marisa)')
    fp.add_argument('topic', type=valid_topic)
    fp.add_argument('--pair', action='append', default=[], metavar='LABEL|CLIP|BEFORE|AFTER[|TIME]')
    fp.add_argument('--model', nargs='+', default=['reimu', 'marisa'])
    fp.add_argument('--child', type=float, metavar='SCALE', help='draft faces: add the first model as a young one of this body scale')
    fp.add_argument('--close', action='store_true', help='draft faces: fill the picture with the face, every form at one scale')
    fp.add_argument('--table', metavar='FILE', help='draft faces: a table on top, one line per row, cells split by |')
    fp.add_argument('--cover', action='append', metavar='IMAGE|CAPTION[|TITLE]', help='draft faces: a picture above the tables; with a title it gets a verdict')
    fp.add_argument('--before-rev', help='Git revision for the 改前 column')
    fp.add_argument('--size', type=int, nargs=2, default=[180, 180])
    fp.add_argument('--view', type=float, nargs=2, default=[0, 5], metavar=('AZ', 'EL'))
    fp.add_argument('--node', default='node')
    fp.add_argument('--title')
    fp.add_argument('--decision', action='append',
                    help='one question per pair (or one page-wide question), shown above that pair\'s verdict control; '
                         'also adds to the inbox unless --no-inbox')
    fp.add_argument('--no-inbox', action='store_true', help='keep the verdict controls on the page without adding to the review inbox')
    fp.add_argument('--by', help='model · effort responsible, shown on the inbox card (required when registering)')
    commands.add_parser('hub', help='refresh the live player and preview home')
    mp = commands.add_parser('moment',help='open a presentation data row in the live player')
    mp.add_argument('topic',type=valid_topic)
    mp.add_argument('--model')
    mp.add_argument('--paper-cover', action='store_true')
    mp.add_argument('--title')
    mp.add_argument('--decision')
    mp.add_argument('--no-video', action='store_true', help='with --decision, skip rendering the smooth MP4')
    kp = commands.add_parser('kit',help='approved faces and base/generic runtime clips')
    kp.set_defaults(topic='kit',title='表情与基本动作目录',decision=None)
    kp.add_argument('--node',default='node')
    vp = commands.add_parser('viewer', help='one autoplaying link to an exported runtime clip')
    vp.add_argument('topic', type=valid_topic)
    vp.add_argument('--model', required=True)
    vp.add_argument('--clip', required=True)
    vp.add_argument('--expression', default='auto')
    vp.add_argument('--title')
    vp.add_argument('--decision')
    vd = commands.add_parser('video', help='front-view clip video at real speed, old and new side by side')
    vd.add_argument('topic', type=valid_topic)
    vd.add_argument('--title')
    vd.add_argument('--decision', action='append',
                    help='one question per section (or one page-wide question), shown above that section\'s verdict '
                         'control; also adds to the inbox unless --no-inbox')
    vd.add_argument('--verdict-item', action='append', metavar='LABEL|QUESTION',
                    help='one verdict control per listed form instead of one per section (repeat; a video with several '
                         'forms side by side)')
    vd.add_argument('--no-inbox', action='store_true', help='keep the verdict controls on the page without adding to the review inbox')
    vd.add_argument('--by', help='model · effort responsible, shown on the inbox card (required when registering)')
    vd.add_argument('--model', nargs='+', default=['reimu', 'marisa'], help='runtime models separated by spaces or commas (default: reimu marisa)')
    vd.add_argument('--clip', nargs='+', default=['idle'],
                    help='one video per clip; CLIP@FACE shows that face, CLIP~MOTION adds a world-motion preset the hair feels '
                         '(turn, hop, walk)')
    vd.add_argument('--scene', nargs='+', metavar='FILE',
                    help='staged scenes with their own draft clips, several bodies on their own clocks and props (JSON written by a draft '
                         'package); takes stand side by side, a take may be a column of an earlier page\'s video, each take with a question gets a verdict control')
    vd.add_argument('--sequence', action='append', metavar='CLIP[=SEC],CLIP[=FROM-TO],...',
                    help='comma-separated clip chain rendered as one continuous video per model (optional =SEC cuts a clip early, =FROM-TO plays that part of it), with phase and face timeline under each video; repeat for variants')
    vd.add_argument('--transition-ticks', type=int, default=0,
                    help='blend across clip switches in --sequence over N game ticks via ClipBlend.applyAll')
    vd.add_argument('--compare-snap', action='store_true',
                    help='with --sequence and --transition-ticks, place the unblended snap beside the blended release')
    vd.add_argument('--before', help='before checkout path or Git ref, played beside the current clip')
    vd.add_argument('--before-rev', help='Git revision for the 改前 side')
    vd.add_argument('--before-clip', help='clip id to play on --before when replacing a placeholder clip')
    vd.add_argument('--before-face', help='face id to show on --before when replacing a placeholder face')
    vd.add_argument('--face', help='runtime expression id')
    vd.add_argument('--draft-clip', help='draft clip JSON (runtime units, bones by name) played by --model')
    vd.add_argument('--fps', type=int, default=20)
    vd.add_argument('--after', type=float, default=0, metavar='SEC',
                    help='go on for so long after a one-shot clip has ended, in its last pose while the hair settles')
    vd.add_argument('--size', type=int, nargs=2, default=[360, 360])
    vd.add_argument('--scale', type=float, help='growth/body scale of --model (e.g. 0.45 for a child)')
    vd.add_argument('--view', type=float, nargs=2, action='append', metavar=('AZ', 'EL'),
                    help='camera azimuth/elevation (default 0 10); repeat for several camera angles of each clip')
    vd.add_argument('--one-item', action='store_true',
                    help='all --view angles of a --clip make one item with one verdict (without it, one item per angle)')
    vd.add_argument('--leash-loop', action='store_true', help='wrap the live-fitted vanilla lead rope loop around each model')
    vd.add_argument('--ice-shell', action='store_true', help='wrap the live-fitted bevelled cold-stiff ice shell around each model')
    vd.add_argument('--ice-crack', type=int, default=0, choices=(0, 1, 2, 3), help='chisel crack stage 0..3 on --ice-shell')
    vd.add_argument('--ice-growth', type=float, default=1.0, help='ice shell growth fraction 0..1 on --ice-shell')
    vd.add_argument('--mouth-prop', help='prop mesh held between the lips, mouth closed on it (e.g. mouth_grass)')
    vd.add_argument('--hat-prop', help='worn prop hat drawn on hat_follow in place of the model hat (e.g. aquatic_basin_hat)')
    vd.add_argument('--hat-form', default='aquatic_marisa', help='hat_vessel.json scale form of --hat-prop')
    vd.add_argument('--hull', help='seat the model on the captain seat of this hull_bounds form (e.g. aquatic_basin_hat_turned), own hat hidden')
    vd.add_argument('--hull-rock', action='store_true', help='rock the --hull and its rider as the game does for a rump dance aboard (aquatic_hull.json dance_rock_*)')
    vd.add_argument('--partner', help='second model in the same frame; in a --sequence it goes through the same clips, in a nuzzle on its own side')
    vd.add_argument('--partner-offset', type=float, nargs=3, help='model units, default 20 0 0; the game places a nuzzling pair itself')
    vd.add_argument('--partner-clip', help='clip the partner plays on the same clock (default: the clip, or the other side of a nuzzle)')
    vd.add_argument('--partner-scale', type=float, help='growth/body scale of --partner')
    vd.add_argument('--belly', type=float, help='pregnant belly of --model, 0..1 (full term); labour clips press as in the game')
    vd.add_argument('--birth', help='with --belly in a labour clip and the postpartum rest after it: the form of the one child born')
    vd.add_argument('--birth-scale', type=float, help='size of that child (default: the ordinary live birth size)')
    vd.add_argument('--bow', action='store_true', help='the mouth goes to food on the ground: a tall body, or one with a --belly, bows as in the game')
    vd.add_argument('--partner-yaw', type=float, default=0, help='degrees the --partner is turned against --model')
    vd.add_argument('--partner-to', type=float, nargs=3, help='offset the --partner has moved to by the end, at an even pace')
    vd.add_argument('--camera', type=float, nargs=4, metavar=('X', 'Y', 'Z', 'RADIUS'),
                    help='close-up: look at this model-space point with this half extent (model units) instead of framing the whole model')
    vd.add_argument('--append', action='store_true', help="add this invocation's videos below the topic's current page instead of replacing it")
    vd.add_argument('--node', default='node')
    return ap


def main():
    # The inbox, verdict and error lines carry Chinese notes: write UTF-8 whatever the console code page or capture layer
    # would otherwise choose, and never die on a record that already holds a lone surrogate (same guarantee as
    # check_doc_refs.py and check_todo.py).
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, 'reconfigure'):
            stream.reconfigure(encoding='utf-8', errors='replace')
    server.below_normal_priority()
    args = parser().parse_args()
    try:
        if args.command == 'verdicts':
            from review_verdicts import latest, LOG
            import playtest_list

            records = latest(LOG)
            for ident, record in sorted(records.items()):
                if not ident.startswith('decision.'):
                    continue
                item, _, number = ident[len('decision.'):].rpartition('.')
                note = f'（备注：{record["note"]}）' if record['note'] else ''
                print(f'{item} 第 {number} 问：{record["choice"]}{note}')
            # A review card with per-item controls lists its judged items under the card, in page order.
            for item in read_inbox(OUT/'inbox'):
                ids = page_item_ids(OUT, item)
                if not ids:
                    continue
                pending = sum(1 for ident in ids if ident not in records)
                print(f'{item["title"]}{f"（待审 {pending} 项）" if pending else ""}：')
                for ident in ids:
                    record = records.get(ident)
                    if not record:
                        continue
                    note = f'（备注：{record["note"]}）' if record['note'] else ''
                    label = record.get('title') or ident
                    print(f'  {label}：{"通过" if record["verdict"] == "pass" else "不通过"}{note}')
            # Only the verdict that still judges its card counts: a video's own verdict, or a hands-on card's runtime
            # verdict carried over between identical-content runtimes (playtest_list.resolve_verdict).
            scenes = sorted({ident[len('playtest.'):].rsplit('.', 1)[0]
                             for ident in records if ident.startswith('playtest.')})
            for scene in scenes:
                recorded = demo_recorded(OUT, scene) if playtest_list.watch_only(scene) else None
                record = playtest_list.resolve_verdict(scene, records, recorded=recorded)
                if not record:
                    continue
                named = playtest_list.scene_named(scene)
                note = f'（备注：{record["note"]}）' if record['note'] else ''
                print(f'试玩 {named.label if named else scene}：{"通过" if record["verdict"] == "pass" else "不通过"}{note}')
            print(json.dumps(records, ensure_ascii=False, sort_keys=True, indent=2))
            return 0
        if args.command == 'video' or (args.command == 'inbox' and args.action == 'video'):
            playing = busy.is_playing()
            if playing and busy.should_route_colab(playing=playing):
                no_external = (args.command == 'inbox' or (
                    not getattr(args, 'scene', None) and not getattr(args, 'before', None)))
                if no_external:
                    reasons = ', '.join(busy.playing_reasons()) or 'forced'
                    print(f'busy: user is playing ({reasons}); routing preview video to Colab', flush=True)
                    ran, rc = busy.run_colab_command(ROOT, ['python3', 'scripts/preview.py', *sys.argv[1:]],
                                                     machine='highmem', label='preview', timeout=2400)
                    if ran:
                        return rc
            busy.apply_low_limits(playing=playing)
        if args.command not in ('inbox', 'hub'):
            if hasattr(args, 'columns') and args.columns < 1:
                raise ValueError('columns must be positive')
            if args.command == 'strip' and min(args.size) < 1:
                raise ValueError('size must be positive')
            if args.command == 'strip' and args.face_preset and not args.model:
                raise ValueError('--face-preset requires --model')
            if args.command == 'strip' and args.draft_clip and (args.prop or args.before):
                raise ValueError('--draft-clip needs --model and no --before')
            if args.command == 'strip' and args.face and args.face_preset and not args.before:
                raise ValueError('--face only applies to the old side of --before when --face-preset is given')
            if args.command == 'strip' and args.decision:
                raise ValueError('strip renders a self-check frame strip; user previews use video or viewer')
            if args.command == 'faces' and min(args.size) < 1:
                raise ValueError('size must be positive')
            if args.command == 'capture' and (args.zoom <= 0 or args.count < 2):
                raise ValueError('zoom must be positive and count at least 2')
            if args.command == 'video' and (args.fps < 1 or min(args.size) < 1):
                raise ValueError('fps and size must be positive')
            if args.command == 'video' and args.before and args.before_rev:
                raise ValueError('Use either --before or --before-rev, not both')
            if args.command == 'video' and args.draft_clip and (args.before or args.before_rev):
                raise ValueError('--draft-clip needs no --before/--before-rev')
            if args.command == 'video' and args.sequence and args.draft_clip:
                raise ValueError('--sequence cannot be combined with --draft-clip')
            questions = decision_questions(getattr(args, 'decision', None))
            verdict_items = verdict_item_questions(getattr(args, 'verdict_item', None))
            if verdict_items and questions:
                raise ValueError('--verdict-item replaces the per-section controls; drop --decision')
            reviewed = args.command in ('faces', 'video') or bool(verdict_items)
            if (reviewed and not getattr(args, 'no_inbox', False)
                    and (questions or verdict_items) and not (args.by or '').strip()):
                raise ValueError('--by "<模型> · <推理强度>" is required to register a faces/video card on the review inbox '
                                 '(or pass --no-inbox).')
            if args.command in ('faces', 'video'):
                args.verdict_start = 0
            appended = None
            if getattr(args, 'append', False):
                current = OUT/args.topic/'index.html'
                if not current.is_file():
                    raise ValueError(f'--append needs the existing page {current}')
                existing = current.read_text(encoding='utf-8')
                args.verdict_start = len(re.findall(r'data-verdict-id="' + re.escape(args.topic) + r'\.',
                                                   existing))
                appended = existing.split('</h1>', 1)[1].rsplit('</body>', 1)[0]
            with staging(args.topic) as stage:
                body = globals()[args.command.replace('-', '_')](args, stage)
                if appended is not None:
                    body = appended + body
                title = args.title or args.topic
                if reviewed:
                    doc = review_page(title, body, f'preview.py {args.command}')
                else:
                    doc = page(title, body)
                (stage/'index.html').write_text(doc, encoding='utf-8')
                write_json(stage/'topic.json', dict(title=title, command=args.command, inputs=vars(args)))
            per_item = reviewed and (questions or verdict_items)
            if (per_item or questions) and not getattr(args, 'no_inbox', False):
                from build_player_entries import moment_entry_id

                inbox(argparse.Namespace(action='add', id=args.topic, title=title,
                       url=(f'../{args.topic}/viewer.html?'+viewer_query(args) if args.command == 'viewer'
                            else (moment_url(args) if args.command == 'moment' else f'../{args.topic}/index.html')),
                       decision=ITEM_DECISION if per_item else decision_summary(questions),
                       entry=moment_entry_id(args.topic) if args.command == 'moment' else None,
                       look_only=args.command == 'viewer', scene=None, questions_json=None,
                       by=getattr(args, 'by', None), no_video=getattr(args, 'no_video', False),
                       kind=('review' if args.command in ('faces', 'video')
                             else ('motion' if args.command == 'viewer' else None))))
        elif args.command == 'inbox':
            inbox(args)
        if args.command in ('hub', 'kit'):
            from build_preview_hub import build

            build(OUT)
        relative = f'{args.topic}/index.html' if hasattr(args, 'topic') else ('inbox/index.html' if args.command == 'inbox' else 'index.html')
        if args.command == 'viewer':
            relative = f'{args.topic}/viewer.html?' + viewer_query(args)
        elif args.command == 'moment':
            relative = moment_url(args).removeprefix('../')
        print(f'{REVIEW_BASE}/.local/previews/'+relative)
    except (ValueError, OSError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'preview: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
