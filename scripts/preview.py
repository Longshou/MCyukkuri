"""One offline preview command; run a subcommand with --help for its inputs."""
import argparse
import base64
from contextlib import contextmanager
import html
from html.parser import HTMLParser
import json
import math
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from urllib.parse import urlencode

from PIL import Image, ImageDraw, ImageFont, ImageOps

import headless_server as server

ROOT = Path(__file__).resolve().parents[1]
SHARED = Path(subprocess.check_output(
    ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=ROOT,
    text=True).strip()).parent
OUT = Path(os.environ.get('MCYUKKURI_PREVIEWS', SHARED / '.local/previews')).resolve()
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
STYLE = 'body{font:16px/1.6 sans-serif;margin:24px;background:#222;color:#eee}a{color:#8cf}img,video{max-width:100%}figure{margin:16px 0}pre{white-space:pre-wrap}iframe{width:100%;height:80vh}small{color:#bbb}'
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


def write_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def page(title, body):
    return (f'<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>{E(title)}</title>'
            f'<style>{STYLE}</style><body><a href="../index.html">预览总入口</a><h1>{E(title)}</h1>{body}</body></html>')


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
    path = assets / ('yukkuri_props' if prop else 'yukkuri') / f'{prop or model}.json'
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


def before_checkout(value, stage):
    """Resolve a before checkout, or archive just the renderer inputs from a Git ref."""
    path = Path(value).resolve()
    if path.is_dir():
        return path
    result = subprocess.run(['git', 'rev-parse', '--verify', value+'^{commit}'], cwd=ROOT,
                            text=True, capture_output=True)
    if result.returncode:
        raise ValueError(f'--before is neither a checkout nor a Git commit: {value}')
    ref = result.stdout.strip()
    work = stage/'before-source'
    work.mkdir()
    archive = work/'source.tar'
    subprocess.run(['git', 'archive', '--format=tar', '--output', str(archive), ref, '--',
                    'src/main/resources/assets/mcyukkuri', 'standards/yukkuri-library/runtime/render.js'],
                   cwd=ROOT, check=True)
    root = work/'checkout'
    root.mkdir()
    with tarfile.open(archive) as source:
        source.extractall(root, filter='data')
    return root


def render_strip(args, stage, times, before=False, unyielded=False):
    source_root = Path(args.before).resolve() if before else ROOT
    # A before reference is another checkout's actual model, fit and motion inputs.
    actors, textures, paper_slots, leash_slot, ice_slot = [], [], None, None, None
    specs = [(args.model, args.prop, [0, 0, 0], getattr(args, 'scale', None))]
    if args.partner:
        specs.append((args.partner, None, args.partner_offset, getattr(args, 'partner_scale', None)))
    for index, (model, prop, offset, custom_scale) in enumerate(specs):
        clip_id = (getattr(args, 'before_clip', None) or args.clip) if (before and index == 0) else (index and getattr(args, 'partner_clip', None) or args.clip)
        a, images = actor(model, prop, clip_id, offset, source_root)
        if custom_scale is not None:
            a['scale'] = custom_scale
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
            from runtime_face_library import compose_preset
            preset_path = Path(args.face_preset).resolve()
            preset = read(preset_path)
            selection = read(ROOT/'standards/yukkuri-library/expressions/runtime.json')
            row = selection['models'][model]
            library = preset_path.parents[2]
            common = {e['name']: e for e in read(library/'components/common/face.json')['elements']}
            atlas, patches = compose_preset(read(a['path']), preset, ROOT/row['neutral_source'], common, library=library)
            a['face'] = preset_path.stem
            a['draftFace'] = patches
            draft_textures = stage/'draft-textures'
            draft_textures.mkdir(exist_ok=True)
            images = [(draft_textures/f'{model}.png',None,[0,0],[1,1])]
            atlas.save(images[0][0])
        elif (getattr(args, 'before_face', None) if before else getattr(args, 'face', None)) and not prop:
            library = read(source_root/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json')
            face = args.before_face if (before and getattr(args, 'before_face', None)) else args.face
            a['face'] = face
            images = [(source_root/'src/main/resources/assets/mcyukkuri/textures/entity'/model/(face+'.png'),None,[0,0],[1,1])]
            animation = library['animations'].get(face)
            if animation:
                images.append((images[0][0].with_name(animation['frames'][1]+'.png'),None,[0,0],[1,1]))
        if getattr(args, 'texture', None) and not before and not prop:
            # An atlas outside the face library (e.g. a wound-pipeline dry face) on the face id's geometry.
            a.setdefault('face', 'neutral')
            images = [(Path(args.texture).resolve(),None,[0,0],[1,1])]
        schedule = getattr(args, 'clip_schedule', None) if index == 0 else None
        if schedule:
            a['clipSchedule'] = schedule
        blend_schedule = getattr(args, 'blend_schedule', None) if index == 0 else None
        if blend_schedule:
            a['blendSchedule'] = blend_schedule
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
        # The main actor's worn prop hat (--hat-prop, at its --hat-form size) or the hull it sits in (--hull): prop meshes posed by
        # the render job, each part on its own atlas slot. A --before side wears and sits in its own checkout's props.
        if index == 0 and not prop:
            props = []
            if getattr(args, 'hat_prop', None):
                props.append(('hat', args.hat_prop, dict(mesh=args.hat_prop, form=args.hat_form)))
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
    loaded = []
    for path, tint, low, extent in textures:
        with Image.open(path) as image:
            image = image.convert('RGBA')
            if image.width != image.height:
                raise ValueError(f'Non-square texture: {path}')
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
        job = dict(root=str(source_root), actors=actors, times=times, slots=slots, textureSize=side,
                   texture=str(texture), width=args.size[0], height=args.size[1], work=str(work),
                   az=math.radians(args.view[0]), el=math.radians(args.view[1]))
        if getattr(args, 'wall', None):
            # Faces span the floor to 1.25 blocks; the unyielded pass shows the same wall with the model as authored.
            turn = args.yaw + args.yaw[-1:]
            job['wall'] = dict(yaws=[turn[0]+(turn[1]-turn[0])*i/max(1, len(times)-1) for i in range(len(times))], faces=[[x/math.hypot(x, z), z/math.hypot(x, z), d, 0, 1.25] for x, z, d in args.wall],
                               **{'yield': not unyielded})
        if getattr(args, 'clocks', None):
            job['clocks'] = args.clocks
        if before or unyielded:
            job['camera'] = read(stage/'camera.json')
        elif getattr(args, 'camera', None):
            job['camera'] = dict(center=args.camera[:3], radius=args.camera[3])
        write_json(work/'job.json', job)
        subprocess.run([args.node, str(ROOT/'scripts/render_preview_strip.cjs'), str(work/'job.json')], check=True)
        if not before:
            shutil.copy2(work/'camera.json', stage/'camera.json')
        frames = [Image.frombytes('RGBA', tuple(args.size), (work/f'{i}.rgba').read_bytes()) for i in range(len(times))]
    return frames


def strip(args, stage):
    times = beat_times(args)
    views = args.view or [[26, 10]]
    before_root = before_checkout(args.before, stage) if args.before else None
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
    before_root = before_checkout(args.before, stage) if args.before else None
    background = '#eee8dd'
    label_font = font(max(14, args.size[1]//22))

    def compose(image, label=''):
        canvas = Image.new('RGB', tuple(args.size), background)
        canvas.paste(image, (0, 0), image)
        if label:
            ImageDraw.Draw(canvas).text((8, 6), label, font=label_font, fill='#222',
                                        stroke_width=2, stroke_fill=background)
        return canvas

    body = ''
    models = args.model if isinstance(args.model, list) else [args.model]
    multi = len(models) > 1
    views = getattr(args, 'view', None) or [[0, 10]]
    sequences = getattr(args, 'sequence', None)
    if sequences:
        parsed = [[c.strip() for c in seq.split(',') if c.strip()] for seq in sequences]
        if any(not seq for seq in parsed):
            raise ValueError('Empty clip sequence in --sequence')
        rendered = 0
        for model in models:
            for seq_idx, clip_specs in enumerate(parsed):
                try:
                    steps = []
                    for spec in clip_specs:
                        cid, sep, dur_txt = spec.partition('=')
                        cdata = resolved_clip(ROOT, model, cid)
                        seg_sec = float(dur_txt) if sep else cdata['duration']
                        steps.append((cid, cdata, min(seg_sec, cdata['duration'])))
                except ValueError:
                    if multi or len(parsed) > 1:
                        continue
                    raise
                clip_names = [cid for cid, _, _ in steps]
                transition_ticks = getattr(args, 'transition_ticks', 0) or 0
                compare_snap = getattr(args, 'compare_snap', False) and transition_ticks > 0
                for view in views:
                    times, clip_schedule, blend_schedule, frame_labels, timeline_rows = [], [], [], [], []
                    offset = 0.0
                    prev_end = None
                    for cid, cdata, seconds in steps:
                        count = round(seconds * args.fps)
                        if count < 1:
                            raise ValueError(f'Clip too short for {args.fps} fps: {model}/{cid}')
                        spans = cdata.get('expression_spans', [])
                        win_sec = transition_ticks / 20.0
                        for i in range(count):
                            t = i / args.fps
                            if args.face:
                                face = args.face
                            else:
                                face = 'neutral'
                                for a, b, f in spans:
                                    if a <= t < b:
                                        face = f
                                        break
                                else:
                                    if spans and t >= spans[-1][0]:
                                        face = spans[-1][2]
                            times.append(t)
                            clip_schedule.append(cid)
                            if prev_end and win_sec > 0 and t < win_sec:
                                blend_schedule.append(dict(action=prev_end[0], time=prev_end[1], weight=t / win_sec))
                            else:
                                blend_schedule.append(None)
                            frame_labels.append(f'{cid} · {face}')
                        prev_end = (cid, (count - 1) / args.fps)
                        if args.face:
                            span_text = f'{offset:.2f}–{offset+seconds:.2f}s {args.face}'
                        elif spans:
                            parts = [f'{offset+max(0.0, a):.2f}–{offset+min(seconds, b):.2f}s {f}'
                                     for a, b, f in spans if min(seconds, b) > max(0.0, a) + 1e-6]
                            span_text = ' → '.join(parts) if parts else f'{offset:.2f}–{offset+seconds:.2f}s neutral'
                        else:
                            span_text = f'{offset:.2f}–{offset+seconds:.2f}s neutral'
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
                    opts = argparse.Namespace(model=model, prop=None, clip=clip_names[0], clip_schedule=clip_schedule,
                                              blend_schedule=blend_schedule if any(blend_schedule) else None,
                                              partner=None, face=args.face, draft_clip=None, face_preset=None, texture=None,
                                              paper_cover=False, leash_loop=getattr(args, 'leash_loop', False),
                                              ice_shell=getattr(args, 'ice_shell', False),
                                              ice_crack=getattr(args, 'ice_crack', 0),
                                              ice_growth=getattr(args, 'ice_growth', 1.0),
                                              ice_schedule=ice_schedule,
                                              hat_prop=getattr(args, 'hat_prop', None),
                                              hat_form=getattr(args, 'hat_form', 'aquatic_marisa'),
                                              hull=getattr(args, 'hull', None),
                                              hull_rock=getattr(args, 'hull_rock', False),
                                              scale=getattr(args, 'scale', None), size=args.size, view=view, node=args.node)
                    raw_frames = render_strip(opts, stage, times)
                    has_before = False
                    if before_root:
                        try:
                            before_steps = {cid: resolved_clip(before_root, model, cid) for cid in clip_names}
                            has_before = True
                        except ValueError:
                            has_before = False
                    if compare_snap:
                        snap_frames = render_strip(argparse.Namespace(**{**vars(opts), 'blend_schedule': None}), stage, times, unyielded=True)
                        frames = []
                        for old_frame, new_frame, label in zip(snap_frames, raw_frames, frame_labels):
                            pair = Image.new('RGB', (args.size[0]*2, args.size[1]))
                            pair.paste(compose(old_frame, f'旧（直弹） · {label}'), (0, 0))
                            pair.paste(compose(new_frame, f'新（{transition_ticks}t过渡） · {label}'), (args.size[0], 0))
                            frames.append(pair)
                    elif has_before:
                        old_times = [
                            (t % before_steps[cid]['duration'] if before_steps[cid].get('loop') else min(t, before_steps[cid]['duration']))
                            for t, cid in zip(times, clip_schedule)
                        ]
                        old_frames = render_strip(argparse.Namespace(**{**vars(opts), 'before': str(before_root)}),
                                                  stage, old_times, before=True)
                        frames = []
                        for old_frame, new_frame, label in zip(old_frames, raw_frames, frame_labels):
                            pair = Image.new('RGB', (args.size[0]*2, args.size[1]))
                            pair.paste(compose(old_frame, f'旧 · {label}'), (0, 0))
                            pair.paste(compose(new_frame, f'新 · {label}'), (args.size[0], 0))
                            frames.append(pair)
                    else:
                        frames = [compose(frame, label) for frame, label in zip(raw_frames, frame_labels)]
                    angle = f'-{view[0]:g}' if len(views) > 1 else ''
                    suffix = f'-seq{seq_idx+1}' if len(parsed) > 1 else '-seq'
                    name = ((f'{model}-{clip_names[0]}{suffix}' if getattr(args, 'append', False) else f'{model}{suffix}') if multi or getattr(args, 'append', False) else suffix.lstrip('-')) + angle + '.mp4'
                    encode_video(frames, stage/name, args.fps)
                    chain_label = ' → '.join(clip_names)
                    heading = (f'{model} · {chain_label}' if multi or len(parsed) > 1 else chain_label) + (f' · 机位 {view[0]:g}°' if len(views) > 1 else '')
                    body += (f'<h2>{E(heading)}</h2>'
                             + media(name, f'{model} · {offset:.2f}s · {"机位 %g°" % view[0] if len(views) > 1 else "正对机位"} {args.fps} fps', loop=True)
                             + '<ul>' + ''.join(timeline_rows) + '</ul>')
                    rendered += 1
        if not rendered:
            raise ValueError('No matching model/clip sequence rendered')
        return body
    for model, spec, view in ((m, c, v) for m in models for c in args.clip for v in views):
        spec, _, motion = spec.partition('~')
        if motion and motion not in WORLD_MOTIONS:
            raise ValueError(f'Unknown world motion {motion!r}; use one of {", ".join(WORLD_MOTIONS)}')
        clip, face_override = spec.split('@', 1) if '@' in spec else (spec, args.face)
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
                if multi and not args.draft_clip and not face_override and not getattr(args, 'before_clip', None) and before_clip == cur_clip:
                    continue
                seconds = max(seconds, before_clip['duration'])
                has_before = True
            except ValueError:
                has_before = False
        if motion:
            seconds = WORLD_MOTIONS[motion][1]
        count = round(seconds*args.fps)
        if count < 1:
            raise ValueError(f'Clip too short for {args.fps} fps: {model}/{clip}')
        times = [i/args.fps for i in range(count)]
        nd = cur_clip['duration']
        new_times = [t % nd if cur_clip.get('loop') else min(t, nd) for t in times]
        opts = argparse.Namespace(model=model, prop=None, clip=clip, partner=getattr(args, 'partner', None), face=face_override,
                                  partner_offset=getattr(args, 'partner_offset', None), partner_clip=getattr(args, 'partner_clip', None),
                                  partner_scale=getattr(args, 'partner_scale', None), hull_rock=getattr(args, 'hull_rock', False),
                                  before_clip=before_clip_id, before_face=getattr(args, 'before_face', None),
                                  draft_clip=args.draft_clip, face_preset=None, texture=None, paper_cover=False,
                                  leash_loop=getattr(args, 'leash_loop', False),
                                  ice_shell=getattr(args, 'ice_shell', False),
                                  ice_crack=getattr(args, 'ice_crack', 0),
                                  ice_growth=getattr(args, 'ice_growth', 1.0),
                                  scale=getattr(args, 'scale', None),
                                  hat_prop=getattr(args, 'hat_prop', None), hat_form=getattr(args, 'hat_form', None),
                                  hull=getattr(args, 'hull', None),
                                  motion=motion or None, clocks=times if motion else None, camera=args.camera,
                                  size=args.size, view=view, node=args.node)
        frames = render_strip(opts, stage, new_times)
        if has_before:
            bd = before_clip['duration']
            old_times = [t % bd if before_clip.get('loop') else min(t, bd) for t in times]
            old = render_strip(argparse.Namespace(**{**vars(opts), 'before': str(before_root)}), stage, old_times, before=True)
            pairs = []
            for old_frame, new_frame in zip(old, frames):
                pair = Image.new('RGB', (args.size[0]*2, args.size[1]))
                pair.paste(compose(old_frame, '旧'), (0, 0))
                pair.paste(compose(new_frame, '新'), (args.size[0], 0))
                pairs.append(pair)
            frames = pairs
        else:
            frames = [compose(frame, '新' if before_root else '') for frame in frames]
        angle = f'-{view[0]:g}' if len(views) > 1 else ''
        partner_tag = f'-with-{args.partner}' + (f'-s{args.partner_scale:g}' if getattr(args, 'partner_scale', None) else '') if getattr(args, 'partner', None) else ''
        scale_tag = f'-sc{args.scale:g}' if getattr(args, 'scale', None) else ''
        slug = (f'{clip}-{face_override}' if '@' in spec else clip) + scale_tag + partner_tag + (f'-{motion}' if motion else '') + ('-close' if args.camera else '')
        name = (f'{model}-{slug}' if multi or args.append else slug) + angle + '.mp4'
        encode_video(frames, stage/name, args.fps)
        scale_lbl = f' ({args.scale:g}×)' if getattr(args, 'scale', None) else ''
        label = ((f'{clip} ({face_override})' if '@' in spec else clip)
                 + (f' + {args.partner} ({getattr(args, "partner_clip", None) or clip})' if getattr(args, 'partner', None) else '')
                 + (f' · {WORLD_MOTIONS[motion][0]}' if motion else ''))
        heading = (f'{model}{scale_lbl} / {label}' if multi or args.append else label) + (' · 近景' if args.camera else '') + (f' · 机位 {view[0]:g}°' if len(views) > 1 else '')
        body += f'<h2>{E(heading)}</h2>' + media(name, f'{model} / {label} · {"机位 %g°" % view[0] if view[0] else "正对机位"} {args.fps} fps', loop=True)
    return body


def faces(args, stage):
    """Before/after runtime faces for the same beat, on each listed form and again at play-distance size."""
    rows = []
    for pair in args.pair:
        fields = [field.strip() for field in pair.split('|')]
        if len(fields) not in (4, 5):
            raise ValueError(f'--pair is "label|clip|before face|after face[|time]": {pair}')
        rows.append((*fields[:4], timed(fields[4]) if len(fields) == 5 else .5))
    rendered, body = {}, ''
    for number, (label, clip, old, new, at) in enumerate(rows, 1):
        images, labels = [], []
        for model in args.model:
            for face, side in ((old, '原'), (new, '现')):
                key = (model, clip, face, at)
                if key not in rendered:
                    rendered[key] = render_strip(argparse.Namespace(model=model, prop=None, clip=clip, face=face, partner=None,
                                                 before=None, size=args.size, view=args.view, node=args.node), stage, [at])[0]
                images.append(rendered[key])
                labels.append(f'{model} {side} {face}')
        name = f'pair-{number}.png'
        sheet(images, labels, stage/name, 2*len(args.model), tuple(args.size))
        far = [image.resize((args.size[0]//3, args.size[1]//3), Image.Resampling.BILINEAR) for image in images]
        sheet(far, ['']*len(far), stage/('far-'+name), 2*len(args.model), (args.size[0]//3, args.size[1]//3))
        body += f'<h2>{E(label)}</h2><p>{E(clip)} @ {at:g}s：{E(old)} → {E(new)}</p>' + media(name) + media('far-'+name, '游玩距离大小')
    return '<p>同一片段同一时刻的运行表情：原 / 现；离线渲染，行为由试玩确认。</p>' + body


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
    body += '<h2>头顶符号</h2>'+media('emotes.png')+'<ul>'+''.join('<li>'+E(row['id']+'：'+row['meaning'])+'</li>' for row in emotes['emotes'])+'</ul>'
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


def inbox(args):
    target = OUT/'inbox'
    target.mkdir(parents=True, exist_ok=True)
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
        kind = kind or infer_kind(item)
        if args.look_only or entry:
            item['tag'] = 'look-only'
        item['kind'] = kind
        items = [old for old in items if old['id'] != args.id] + [item]
    else:
        items = [item for item in items if item['id'] != args.id]
    for item in items:
        item.setdefault('kind', infer_kind(item))
    write_json(target/'items.json', items)
    catalog = OUT/'entries.json'
    refresh_inbox(OUT, read(catalog)['entries'] if catalog.is_file() else [])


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
    match = re.fullmatch(r'\.\./([\w-]+)/[^?#]*', item['url'].split('?')[0])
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
    ident = E(item.get('entry', item['id']), quote=True)
    thumb = f'<img class="thumb" loading="lazy" src="{E(image, quote=True)}" alt="">' if image else ''
    reviewable = kind in REVIEWABLE
    status = ' data-reviewable data-status="pending"' if reviewable else ''
    badge = '<span class="badge">待审</span>' if reviewable else ''
    verdict = f'<div data-verdict-id="{ident}" data-kind="{kind}"></div>' if reviewable else ''
    return (f'<article class="card"{status}>{thumb}<h3>{E(item["title"])}</h3>'
            f'<p class="decision">要你决定：{E(item.get("decision", ""))}</p>'
            f'<div class="meta"><a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">打开预览</a>{badge}</div>'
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
    return (f'<article class="card" data-decision-id="{E(item["id"], quote=True)}"><h3>{E(item["title"])}</h3>'
            f'<div class="meta">{link}</div>{"".join(questions)}</article>')


def playtest_card(item):
    """A manually listed playtest scene; playtest.js resolves its runtime commit and verdict id with the live rows."""
    link = (f'<a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">打开预览</a>'
            if item.get('url') else '')
    watch = f'<p class="decision">看点：{E(item.get("decision", ""))}</p>' if item.get('decision') else ''
    return (f'<article class="card" data-manual-scene="{E(item["scene"], quote=True)}"'
            f' data-title="{E(item["title"], quote=True)}"><h3>{E(item["title"])}</h3>'
            f'<div class="meta"><span class="chip-new">手动登记</span>{link}</div>{watch}'
            '<div class="manual-verdict"></div></article>')


COLLECTION = 'demos'


def is_demo(item):
    """An auto-recorded interaction demo (the `demo-<scene>` ids demo_record and colab_capture publish): one card each in the collection."""
    return item['id'].startswith('demo-')


def verdict_records():
    from review_verdicts import latest

    return latest(OUT.parent/'reports/verdicts.jsonl')


def collection_card(item):
    """The inbox card of the demo collection: no verdict of its own; verdicts.js keeps its pending count live."""
    ids = ' '.join(item['ids'])
    thumb = f'<img class="thumb" loading="lazy" src="{E(item["thumb"], quote=True)}" alt="">' if item.get('thumb') else ''
    status = 'pending' if item['pending'] else 'pass'
    return (f'<article class="card" data-reviewable data-status="{status}" data-collection="{E(ids, quote=True)}">{thumb}'
            f'<h3>动作待审合集（{len(item["ids"])} 段，待审 <span class="collection-pending">{item["pending"]}</span>）</h3>'
            f'<p class="decision">要你决定：{E(item["decision"])}</p>'
            f'<div class="meta"><a class="open" target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">打开合集</a></div></article>')


def demo_card(item, digest, records):
    """One demo in the collection: its videos, the scene line, and its own pass/fail verdict (id `demo-<scene>`)."""
    ident = item['id']
    base = f'../{ident}/'
    videos = [segment['file'] for segment in digest.get('segments', ())] or sorted(
        path.name for path in (OUT/ident).glob('demo*.mp4'))
    clips = ''.join(
        f'<figure><video controls preload="none" poster="{E(base, quote=True)}thumb.jpg" src="{E(base + name, quote=True)}"></video>'
        f'<figcaption>第 {number}/{len(videos)} 段</figcaption></figure>' for number, name in enumerate(videos, 1))
    record = records.get(ident)
    recorded = digest.get('recording', {}).get('recorded') or ''
    chips = f'<span class="badge">待审</span><span class="chip-status">录像 {E(recorded[5:16].replace("T", " "))}</span>'
    if record and recorded and record['ts'] < recorded:
        chips += '<span class="chip-status retest">录像比结论新</span>'
    if digest.get('flags'):
        chips += f'<span class="chip-status">自动标记 {len(digest["flags"])}</span>'
    title = item['title']
    return (f'<article class="card demo" data-reviewable data-status="pending">'
            f'<h3><a target="_blank" rel="noopener" href="{E(item["url"], quote=True)}">{E(title)}</a></h3>'
            f'<p class="decision">{E(item.get("decision", ""))}</p><div class="clips">{clips}</div>'
            f'<div class="meta">{chips}</div>'
            f'<div data-verdict-id="{E(ident, quote=True)}" data-kind="motion" data-title="{E(title[:80], quote=True)}"></div></article>')


def write_demo_collection(out, demos, records):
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
    pending = sum(1 for item in demos if item['id'] not in records)
    sections = []
    for field, rows in groups.items():
        waiting = sum(1 for _, _, item, _ in rows if item['id'] not in records)
        sections.append(f'<section class="kind" data-kind="motion"><h2>{E(field)}<small>待审 <span class="pending-count">{waiting}</span>'
                        f' / 共 {len(rows)}</small></h2><div class="cards demos">'
                        + ''.join(demo_card(item, digest, records) for _, _, item, digest in rows) + '</div></section>')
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
    (target/'index.html').write_text(doc, encoding='utf-8')
    newest = cards and max(cards, key=lambda c: c[0])[2]
    return pending, (f'../{newest["id"]}/thumb.jpg' if newest and (out/newest['id']/'thumb.jpg').is_file() else None)


def write_inbox_page(target, items, entries=()):
    out = target.parent
    sections = []
    # The demos fold into one collection card (with its own page); it rides at the newest end of the motion cards.
    demos = [item for item in items if is_demo(item)]
    items = [item for item in items if not is_demo(item)]
    if demos:
        pending, thumb = write_demo_collection(out, demos, verdict_records())
        items.append(dict(id=COLLECTION, kind='motion', collection=True, ids=[item['id'] for item in demos], pending=pending,
                          thumb=thumb, url=f'../{COLLECTION}/index.html', title='动作待审合集',
                          decision='逐段看录像，每段点通过或不通过（不通过时写哪里不对）'))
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
        cards = (''.join(decision_card(item) for item in group) if kind == 'decision'
                 else ''.join(collection_card(item) if item.get('collection')
                              else inbox_card(dict(item, kind=kind), thumbnail(out, item, entries)) for item in group))
        sections.append(f'<section class="kind" data-kind="{kind}"><h2>{name}<small>{count}</small></h2>'
                        f'<div class="cards">{cards}</div></section>')
    pending = sum(1 for item in items if (item.get('kind') or infer_kind(item)) in REVIEWABLE)
    # The in-game 待看 rows and the manually listed scenes are filled in by playtest.js from the server's /playtest.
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
    (target/'index.html').write_text(doc, encoding='utf-8')


def refresh_inbox(out, entries):
    target = out/'inbox'
    target.mkdir(parents=True, exist_ok=True)
    if not (target/'items.json').exists() and (target/'index.html').exists():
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
            p.add_argument('--partner'); p.add_argument('--partner-offset', type=float, nargs=3, default=[20, 0, 0])
            p.add_argument('--partner-clip', help='clip the partner plays on the same clock (default: --clip), e.g. the mirrored side of a pair')
            p.add_argument('--scale', type=float, help='growth/body scale of --model (e.g. 0.42 for a baby)')
            p.add_argument('--partner-scale', type=float, help='growth/body scale of --partner')
            p.add_argument('--paper-cover', action='store_true', help='drape the live-fitted newspaper tent over each model')
            p.add_argument('--leash-loop', action='store_true', help='wrap the live-fitted vanilla lead rope loop around each model')
            p.add_argument('--ice-shell', action='store_true', help='wrap the live-fitted bevelled cold-stiff ice shell around each model')
            p.add_argument('--ice-crack', type=int, default=0, choices=(0, 1, 2, 3), help='chisel crack stage 0..3 on --ice-shell')
            p.add_argument('--ice-growth', type=float, default=1.0, help='ice shell growth fraction 0..1 on --ice-shell')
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
            p.add_argument('--kind', choices=sorted(KINDS), help='motion/art get pass/fail buttons; decision asks numbered questions; default inferred from url and entry')
            p.add_argument('--scene', help='with --kind playtest, list this museum scene beside the live rows')
            p.add_argument('--questions-json', help='with --kind decision, JSON file [{"q": "...", "options": [...], "recommended": 0}]')
    commands.add_parser('verdicts', help='print the latest verdict per id as JSON')
    fp = commands.add_parser('faces', help='before/after runtime faces per beat on several forms')
    fp.add_argument('topic', type=valid_topic)
    fp.add_argument('--pair', action='append', required=True, metavar='LABEL|CLIP|BEFORE|AFTER[|TIME]')
    fp.add_argument('--model', nargs='+', default=['reimu', 'marisa', 'remilia'])
    fp.add_argument('--size', type=int, nargs=2, default=[240, 210])
    fp.add_argument('--view', type=float, nargs=2, default=[20, 8], metavar=('AZ', 'EL'))
    fp.add_argument('--node', default='node')
    fp.add_argument('--title')
    fp.add_argument('--decision')
    commands.add_parser('hub', help='refresh the live player and preview home')
    mp = commands.add_parser('moment',help='open a presentation data row in the live player')
    mp.add_argument('topic',type=valid_topic)
    mp.add_argument('--model')
    mp.add_argument('--paper-cover', action='store_true')
    mp.add_argument('--title')
    mp.add_argument('--decision')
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
    vd.add_argument('--decision', help='also add to the review inbox with this decision')
    vd.add_argument('--model', nargs='+', required=True, help='one or more runtime models')
    vd.add_argument('--clip', nargs='+', default=['idle'],
                    help='one video per clip; CLIP@FACE shows that face, CLIP~MOTION adds a world-motion preset the hair feels '
                         '(turn, hop, walk)')
    vd.add_argument('--sequence', action='append', metavar='CLIP[=SEC],CLIP[=SEC],...',
                    help='comma-separated clip chain rendered as one continuous video per model (optional =SEC cuts a clip early), with phase and face timeline under each video; repeat for variants')
    vd.add_argument('--transition-ticks', type=int, default=0,
                    help='blend across clip switches in --sequence over N game ticks via ClipBlend.applyAll')
    vd.add_argument('--compare-snap', action='store_true',
                    help='with --sequence and --transition-ticks, place the unblended snap beside the blended release')
    vd.add_argument('--before', help='before checkout path or Git ref, played beside the current clip')
    vd.add_argument('--before-clip', help='clip id to play on --before when replacing a placeholder clip')
    vd.add_argument('--before-face', help='face id to show on --before when replacing a placeholder face')
    vd.add_argument('--face', help='runtime expression id')
    vd.add_argument('--draft-clip', help='draft clip JSON (runtime units, bones by name) played by --model')
    vd.add_argument('--fps', type=int, default=20)
    vd.add_argument('--size', type=int, nargs=2, default=[360, 360])
    vd.add_argument('--scale', type=float, help='growth/body scale of --model (e.g. 0.45 for a child)')
    vd.add_argument('--view', type=float, nargs=2, action='append', metavar=('AZ', 'EL'),
                    help='camera azimuth/elevation (default 0 10); repeat for several camera angles of each clip')
    vd.add_argument('--leash-loop', action='store_true', help='wrap the live-fitted vanilla lead rope loop around each model')
    vd.add_argument('--ice-shell', action='store_true', help='wrap the live-fitted bevelled cold-stiff ice shell around each model')
    vd.add_argument('--ice-crack', type=int, default=0, choices=(0, 1, 2, 3), help='chisel crack stage 0..3 on --ice-shell')
    vd.add_argument('--ice-growth', type=float, default=1.0, help='ice shell growth fraction 0..1 on --ice-shell')
    vd.add_argument('--hat-prop', help='worn prop hat drawn on hat_follow in place of the model hat (e.g. aquatic_basin_hat)')
    vd.add_argument('--hat-form', default='aquatic_marisa', help='hat_vessel.json scale form of --hat-prop')
    vd.add_argument('--hull', help='seat the model on the captain seat of this hull_bounds form (e.g. aquatic_basin_hat_turned), own hat hidden')
    vd.add_argument('--hull-rock', action='store_true', help='rock the --hull and its rider as the game does for a rump dance aboard (aquatic_hull.json dance_rock_*)')
    vd.add_argument('--partner', help='second model in the same frame (single clips only)')
    vd.add_argument('--partner-offset', type=float, nargs=3, default=[20, 0, 0])
    vd.add_argument('--partner-clip', help='clip the partner plays on the same clock (default: the clip)')
    vd.add_argument('--partner-scale', type=float, help='growth/body scale of --partner')
    vd.add_argument('--camera', type=float, nargs=4, metavar=('X', 'Y', 'Z', 'RADIUS'),
                    help='close-up: look at this model-space point with this half extent (model units) instead of framing the whole model')
    vd.add_argument('--append', action='store_true', help="add this invocation's videos below the topic's current page instead of replacing it")
    vd.add_argument('--node', default='node')
    return ap


def main():
    server.below_normal_priority()
    args = parser().parse_args()
    try:
        if args.command == 'verdicts':
            from review_verdicts import latest, LOG

            records = latest(LOG)
            for ident, record in sorted(records.items()):
                if not ident.startswith('decision.'):
                    continue
                item, _, number = ident[len('decision.'):].rpartition('.')
                note = f'（备注：{record["note"]}）' if record['note'] else ''
                print(f'{item} 第 {number} 问：{record["choice"]}{note}')
            print(json.dumps(records, ensure_ascii=False, sort_keys=True, indent=2))
            return 0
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
            if args.command == 'faces' and args.decision:
                raise ValueError('faces renders self-check contact sheets; user previews use video or viewer')
            if args.command == 'capture' and (args.zoom <= 0 or args.count < 2):
                raise ValueError('zoom must be positive and count at least 2')
            if args.command == 'video' and (args.fps < 1 or min(args.size) < 1):
                raise ValueError('fps and size must be positive')
            if args.command == 'video' and args.draft_clip and args.before:
                raise ValueError('--draft-clip needs no --before')
            if args.command == 'video' and args.sequence and args.draft_clip:
                raise ValueError('--sequence cannot be combined with --draft-clip')
            with staging(args.topic) as stage:
                body = globals()[args.command.replace('-', '_')](args, stage)
                if getattr(args, 'append', False):
                    current = OUT/args.topic/'index.html'
                    if not current.is_file():
                        raise ValueError(f'--append needs the existing page {current}')
                    body = current.read_text(encoding='utf-8').split('</h1>', 1)[1].rsplit('</body>', 1)[0] + body
                title = args.title or args.topic
                (stage/'index.html').write_text(page(title, body), encoding='utf-8')
                write_json(stage/'topic.json', dict(title=title, command=args.command, inputs=vars(args)))
            if args.decision:
                from build_player_entries import moment_entry_id

                inbox(argparse.Namespace(action='add', id=args.topic, title=title,
                       url=(f'../{args.topic}/viewer.html?'+viewer_query(args) if args.command == 'viewer'
                            else (moment_url(args) if args.command == 'moment' else f'../{args.topic}/index.html')),
                       decision=args.decision,
                       entry=moment_entry_id(args.topic) if args.command == 'moment' else None,
                       look_only=args.command == 'viewer', scene=None, questions_json=None,
                       kind='motion' if args.command in ('video', 'viewer') else None))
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
        print('http://127.0.0.1:8766/.local/previews/'+relative)
    except (ValueError, OSError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'preview: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
