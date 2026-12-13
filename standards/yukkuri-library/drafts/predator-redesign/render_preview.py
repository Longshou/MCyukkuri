"""Render isolated adult predator candidates through preview.py faces and video."""
from pathlib import Path
import argparse
import contextlib
import json
import shutil
import subprocess
import sys
import tempfile
from PIL import Image
from author_remilia_draft import compose_face_atlas, read, sha, variant_recipe

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = LIB.parents[1]
DRAFT_OUT = HERE / 'output'
sys.path.insert(0, str(ROOT / 'scripts'))
import preview  # noqa: E402


MODELS = ['remilia', 'flandre']


def build_draft_overlay(overlay_root):
    """Compose every runtime-selectable face against the candidate's own UVs."""
    assets_src = ROOT / 'src/main/resources/assets/mcyukkuri'
    assets_dst = overlay_root / 'src/main/resources/assets/mcyukkuri'
    (assets_dst / 'yukkuri').mkdir(parents=True, exist_ok=True)
    (assets_dst / 'yukkuri_presentation').mkdir(parents=True, exist_ok=True)
    (overlay_root / 'standards/yukkuri-library/runtime').mkdir(parents=True, exist_ok=True)
    motions = read(assets_src / 'yukkuri_presentation/motion_corrections.json')
    for name in ('house_ecology.json', 'toilet_contact.json', 'living.json'):
        src = assets_src / 'yukkuri_presentation' / name
        if src.is_file():
            shutil.copy2(src, assets_dst / 'yukkuri_presentation' / name)

    fl = read(assets_src / 'yukkuri_presentation/face_library.json')
    pf = read(assets_src / 'yukkuri_presentation/placement_fit.json')
    for ident in MODELS:
        shutil.copy2(DRAFT_OUT / f'{ident}.json', assets_dst / f'yukkuri/{ident}.json')
        # The candidate is already fitted and includes its own curved-face
        # vertex patches. The current predators use flat eye geometry.
        pf['models'].pop(ident, None)
        entry = fl['models'][ident]
        entry['expression_patches'] = {}
        motions['models'][ident]['expression_patches'] = {}
        recipe = variant_recipe(read(HERE / 'recipe.json'), ident)
        prefix = '' if ident == 'remilia' else ident+'-'
        manifest = read(DRAFT_OUT / (prefix+'manifest.json'))
        source = DRAFT_OUT / 'textures' / ('' if ident == 'remilia' else ident)
        out = assets_dst / 'textures/entity' / ident
        out.mkdir(parents=True, exist_ok=True)
        with Image.open(source / 'neutral.png') as base:
            for name in entry['selectable']:
                texture = compose_face_atlas(base, name, recipe, manifest['face_boxes'])
                if any(c not in (0,255) for _,c in texture.getchannel('A').getcolors()):
                    raise ValueError(f'Unexpected alpha on {ident}/{name}')
                texture.save(out / (name+'.png'))
                if name in manifest['textures'] and sha(out / (name+'.png')) != manifest['textures'][name]:
                    raise ValueError(f'Stale atlas for {ident}/{name}')
        print(ident, len(entry['selectable']), 'expression atlases')
    for name, data in [('placement_fit',pf),('face_library',fl),('motion_corrections',motions)]:
        preview.write_json(assets_dst / f'yukkuri_presentation/{name}.json', data)
    shutil.copy2(ROOT / 'standards/yukkuri-library/runtime/render.js',
                 overlay_root / 'standards/yukkuri-library/runtime/render.js')


@contextlib.contextmanager
def patched_preview_for_draft():
    """Redirect only the 'after' side of scripts/preview.py to the draft overlay, keeping ROOT & git intact."""
    tmp_base = ROOT / '.local/tmp'
    tmp_base.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='pred-draft-overlay-', dir=tmp_base) as td:
        overlay = Path(td)
        build_draft_overlay(overlay)

        orig_resolved = preview.resolved_clip
        orig_render = preview.render_strip

        def draft_resolved(root, model, clip):
            use_root = overlay if (model in MODELS and Path(root).resolve() == preview.ROOT.resolve()) else root
            return orig_resolved(use_root, model, clip)

        def draft_render(args, stage, times, before=False, unyielded=False):
            if not before and getattr(args, 'model', None) in MODELS:
                # Temporarily pass overlay as source_root via preview.ROOT only during render_strip,
                # while keeping scripts/render_preview_strip.cjs at the real ROOT.
                orig_root = preview.ROOT
                orig_sub = preview.subprocess.run

                def wrapped_run(cmd, *a, **kw):
                    cmd = [str(orig_root / 'scripts/render_preview_strip.cjs') if str(c).endswith('render_preview_strip.cjs') else c for c in cmd]
                    return orig_sub(cmd, *a, **kw)

                preview.ROOT = overlay
                preview.subprocess.run = wrapped_run
                try:
                    return orig_render(args, stage, times, before=False, unyielded=unyielded)
                finally:
                    preview.ROOT = orig_root
                    preview.subprocess.run = orig_sub
            return orig_render(args, stage, times, before=before, unyielded=unyielded)

        preview.resolved_clip = draft_resolved
        preview.render_strip = draft_render
        try:
            yield overlay
        finally:
            preview.resolved_clip = orig_resolved
            preview.render_strip = orig_render


def run_selfcheck(out_dir, model):
    """Render full-size offline strips for visual inspection and clipping checks."""
    out_dir = Path(out_dir) / model
    out_dir.mkdir(parents=True, exist_ok=True)
    bg = preview.REVIEW_BG

    def flatten(im):
        c = Image.new('RGB', im.size, bg)
        c.paste(im, (0, 0), im)
        return c

    with patched_preview_for_draft(), tempfile.TemporaryDirectory(dir=out_dir) as td:
        stage = Path(td)

        # 1. 4-angle turntable of the draft and current model (exact same camera!)
        views = [(0, 10), (-32, 12), (-90, 10), (155, 14)]
        size = [320, 300]
        new_views, old_views = [], []
        for az, el in views:
            opts = argparse.Namespace(
                model=model, prop=None, clip='idle', face='neutral',
                partner=None, before=None, size=size, view=[az, el], node='node',
                camera=[0.0, 6.7, 0.6, 14.1],
            )
            nf = flatten(preview.render_strip(opts, stage, [0.0])[0])
            new_views.append(nf)
            old_opts = argparse.Namespace(**{**vars(opts), 'before': str(ROOT)})
            of = flatten(preview.render_strip(old_opts, stage, [0.0], before=True)[0])
            old_views.append(of)
        turn = Image.new('RGB', (size[0] * 4, size[1] * 2), bg)
        for i, (o, n) in enumerate(zip(old_views, new_views)):
            turn.paste(o, (i * size[0], 0))
            turn.paste(n, (i * size[0], size[1]))
        turn.save(out_dir / 'turntable_old_vs_new.png')
        print('saved turntable_old_vs_new.png')

        # 2. Three faces closeup (neutral, open_smile, angry) old vs new
        fsize = [300, 300]
        face_sheet = Image.new('RGB', (fsize[0] * 3, fsize[1] * 2), bg)
        for i, fid in enumerate(('neutral', 'open_smile', 'angry')):
            opts = argparse.Namespace(
                model=model, prop=None, clip='idle', face=fid,
                partner=None, before=None, size=fsize, view=[0, 5], node='node',
                camera=[0.0, 5.2, -2.5, 7.6],
            )
            nf = flatten(preview.render_strip(opts, stage, [0.0])[0])
            old_opts = argparse.Namespace(**{**vars(opts), 'before': str(ROOT)})
            of = flatten(preview.render_strip(old_opts, stage, [0.0], before=True)[0])
            face_sheet.paste(of, (i * fsize[0], 0))
            face_sheet.paste(nf, (i * fsize[0], fsize[1]))
        face_sheet.save(out_dir / 'faces_old_vs_new.png')
        print('saved faces_old_vs_new.png')

        # 3. Motion strips at real size (waddle, predator_fly, predator_flap) across exposing angles
        for clip_id, times, clip_views, cam in [
            ('waddle', [0.0, 0.30, 0.60, 0.90], [(0, 10), (35, 14), (90, 12)], [0.0, 6.7, 0.6, 14.1]),
            ('predator_fly', [0.0, 0.15, 0.30, 0.45], [(0, 10), (35, 14), (145, 14)], [0.0, 6.7, 1.2, 15.6]),
            ('predator_flap', [0.0, 0.10, 0.20, 0.30], [(0, 10), (35, 14), (145, 14)], [0.0, 6.7, 1.2, 15.6]),
        ]:
            msize = [300, 280]
            sheet = Image.new('RGB', (msize[0] * len(times), msize[1] * len(clip_views)), bg)
            for row, (az, el) in enumerate(clip_views):
                opts = argparse.Namespace(
                    model=model, prop=None, clip=clip_id, face='open_smile' if clip_id != 'waddle' else 'neutral',
                    partner=None, before=None, size=msize, view=[az, el], node='node', camera=cam,
                )
                frames = preview.render_strip(opts, stage, times)
                for col, fr in enumerate(frames):
                    sheet.paste(flatten(fr), (col * msize[0], row * msize[1]))
            sheet.save(out_dir / f'strip_{clip_id}.png')
            print(f'saved strip_{clip_id}.png')


def fringe_sheet(stage, models, candidate):
    """Frame both foreheads at the same scale, independent of hat and wing size."""
    frames, labels = [], []
    names = {'flandre': '芙兰', 'remilia': '蕾米莉亚', 'reimu': '灵梦', 'marisa': '魔理沙'}
    size = (420, 266)
    with tempfile.TemporaryDirectory(dir=stage) as td:
        work = Path(td)
        original = preview.before_checkout('origin/main', work, models)
        preview.write_json(work / 'camera.json', {'center': [0, 5.7, -3], 'radius': 6.0})
        for model in models:
            for source, label in [(original, '游戏原版'), (candidate, '本次调整')]:
                opts = argparse.Namespace(model=model, prop=None, clip='idle', face='neutral',
                                          before=str(source), partner=None, size=size, view=[0, 0], node='node')
                frames.append(preview.render_strip(opts, work, [0], before=True)[0])
                labels.append(names[model]+' · '+label)
    path = stage / 'fringe.png'
    preview.sheet(frames, labels, path, columns=2, cell=size)
    return preview.media(path.name, '正面同机位 · 刘海与眉眼')


def detail_sheet(stage):
    """Keep the jaw, cheeks and side tie legible without enlarging a thumbnail."""
    frames, labels = [], []
    for model, name in [('flandre', '芙兰'), ('remilia', '蕾米莉亚')]:
        for angle, face, label in [(0, 'neutral', '正面'), (-30, 'neutral', '斜前方'),
                                   (0, 'angry', '生气'), (0, 'open_smile', '张嘴笑')]:
            opts = argparse.Namespace(
                model=model, prop=None, clip='idle',
                face=face, partner=None, before=None, size=[280, 232], view=[angle, 6], node='node',
                camera=[0, 6.8, 1.8, 13.0] if angle else [0, 6.8, 0, 11.6])
            frames.append(preview.render_strip(opts, stage, [.2])[0])
            labels.append(name+' · '+label)
    path = stage / 'expressions.png'
    preview.sheet(frames, labels, path, columns=4, cell=(280, 232))
    return preview.media(path.name, '候选近景')


def build_comparison_page(topic, decision, register_inbox=True):
    """Build the official old-vs-new comparison page using scripts/preview.py faces + video (--before-rev origin/main)."""
    title = '蕾米和芙兰 · 原版长度的七束刘海'
    with patched_preview_for_draft() as overlay:
        face_args = argparse.Namespace(
            command='faces', topic=topic, title=title,
            pair=[
                '待机与小虎牙|idle|neutral|neutral|0s',
                '咬取|predator_bite|biting|biting|0.2s',
                '张嘴笑|idle|open_smile|open_smile|0s',
                '哈欠|idle|yawn_b|yawn_b|0s',
                '大哭|idle|cry|cry|0s',
                '生气|idle|angry|angry|0s',
                '噗咕|puff|cheek_puff|cheek_puff|0.4s',
                '睡着|idle|sleep|sleep|0s',
            ],
            model=MODELS, before_rev='origin/main',
            size=[440, 340], view=[0.0, 6.0], node='node',
            decision=[decision], no_inbox=True,
        )
        # Generate the complete topic before replacing any previous page.
        vid_args = argparse.Namespace(
            command='video', topic=topic, title=title,
            model=MODELS,
            clip=['predator_bite@biting', 'waddle@neutral', 'predator_fly@open_smile', 'predator_flap@open_smile',
                  'predator_land@neutral', 'predator_tease_pin@open_smile', 'rump_dance@neutral'],
            sequence=None, transition_ticks=0, compare_snap=False,
            before=None, before_rev='origin/main', before_clip=None, before_face=None,
            face=None, draft_clip=None, fps=20, size=[420, 340], scale=None,
            view=[[0.0, 10.0], [145.0, 14.0]],
            leash_loop=False, ice_shell=False, ice_crack=0, ice_growth=1.0,
            hat_prop=None, hat_form='aquatic_marisa', hull=None, hull_rock=False,
            partner=None, partner_offset=[20, 0, 0], partner_clip=None, partner_scale=None,
            camera=None, append=True, node='node',
            decision=[decision], no_inbox=True,
        )
        with preview.staging(topic) as stage:
            face_body = fringe_sheet(stage, MODELS, overlay) + detail_sheet(stage) + preview.faces(face_args, stage)
            print('built faces comparison section', flush=True)
            vid_body = preview.video(vid_args, stage)
            studio = ROOT / '.local/previews/predator-redesign'
            portraits = ''
            for model in MODELS:
                image = studio / (model+'.png')
                if image.is_file():
                    shutil.copy2(image, stage / image.name)
                    portraits += preview.media(image.name, 'Blender 静态模型 · '+preview.zh_labels()[0][model])
            doc = preview.review_page(title, face_body+vid_body+portraits, 'preview.py video', questions=[decision])
            (stage / 'index.html').write_text(doc, encoding='utf-8')
            preview.write_json(stage / 'topic.json', {'title': title, 'command': 'video', 'inputs': vars(vid_args)})
        print('appended video comparison section')

    if register_inbox:
        cmd = [
            sys.executable, str(ROOT / 'scripts/preview.py'), 'inbox', 'add', topic,
            '--title', title,
            '--decision', decision,
            '--url', f'../{topic}/index.html',
            '--kind', 'art', '--look-only',
        ]
        subprocess.run(cmd, cwd=ROOT, check=True)
        print('registered in inbox:', topic)


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--selfcheck', action='store_true', help='render offline inspection strips into .local/tmp/')
    ap.add_argument('--compare', action='store_true', help='generate old-vs-new preview.py page and register in inbox')
    ap.add_argument('--topic', default='predator-redesign')
    ap.add_argument('--decision', default='请对照左侧原版，看右侧刘海的长度和发梢宽度是否自然，咬取时眉眼是否清楚。')
    ap.add_argument('--no-inbox', action='store_true')
    args = ap.parse_args()
    if args.selfcheck:
        for model in MODELS:
            run_selfcheck(ROOT / '.local/tmp/predator-redesign-check', model)
    if args.compare:
        build_comparison_page(args.topic, args.decision, register_inbox=not args.no_inbox)
    if not args.selfcheck and not args.compare:
        ap.error('Specify --selfcheck and/or --compare')


if __name__ == '__main__':
    main()
