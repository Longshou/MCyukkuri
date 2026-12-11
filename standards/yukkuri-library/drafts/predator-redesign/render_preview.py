"""Render offline self-check strips and the official old-vs-new preview.py comparison page for the adult Remilia draft.

Never modifies src/main/resources/, subspecies/predator/assembled/, or scripts/preview.py:
builds an isolated overlay root in the worktree's .local/tmp/ containing only the draft
remilia.json and textures, then delegates rendering and page generation directly to
scripts/preview.py (`faces` and `video` with `--before-rev origin/main`).
"""
from pathlib import Path
import argparse
import contextlib
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = LIB.parents[1]
DRAFT_OUT = HERE / 'output'
sys.path.insert(0, str(ROOT / 'scripts'))
import preview  # noqa: E402


def build_draft_overlay(overlay_root):
    """Create a minimal renderer root in .local/tmp/ pointing remilia at the draft outputs."""
    assets_src = ROOT / 'src/main/resources/assets/mcyukkuri'
    assets_dst = overlay_root / 'src/main/resources/assets/mcyukkuri'
    (assets_dst / 'yukkuri').mkdir(parents=True, exist_ok=True)
    (assets_dst / 'textures/entity/remilia').mkdir(parents=True, exist_ok=True)
    (assets_dst / 'yukkuri_presentation').mkdir(parents=True, exist_ok=True)
    (overlay_root / 'standards/yukkuri-library/runtime').mkdir(parents=True, exist_ok=True)

    # Copy our draft runtime model & textures
    shutil.copy2(DRAFT_OUT / 'remilia.json', assets_dst / 'yukkuri/remilia.json')
    draft_tex_dir = DRAFT_OUT / 'textures'
    for png in draft_tex_dir.glob('*.png'):
        shutil.copy2(png, assets_dst / 'textures/entity/remilia' / png.name)

    # Copy untouched presentation resources needed by render_preview_strip.cjs, adjusting placement_fit / face_library
    # for the draft remilia (the draft is already pre-fitted and uses canonical 28x24 mouth UVs).
    for name in ('motion_corrections.json', 'house_ecology.json', 'toilet_contact.json', 'living.json'):
        src = assets_src / 'yukkuri_presentation' / name
        if src.is_file():
            shutil.copy2(src, assets_dst / 'yukkuri_presentation' / name)

    pf = json.loads((assets_src / 'yukkuri_presentation/placement_fit.json').read_text(encoding='utf-8'))
    pf['models'].pop('remilia', None)
    (assets_dst / 'yukkuri_presentation/placement_fit.json').write_text(json.dumps(pf), encoding='utf-8')

    fl = json.loads((assets_src / 'yukkuri_presentation/face_library.json').read_text(encoding='utf-8'))
    if 'remilia' in fl.get('models', {}):
        fl['models']['remilia']['expression_patches'] = {}
    (assets_dst / 'yukkuri_presentation/face_library.json').write_text(json.dumps(fl), encoding='utf-8')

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
            use_root = overlay if (model == 'remilia' and Path(root).resolve() == preview.ROOT.resolve()) else root
            return orig_resolved(use_root, model, clip)

        def draft_render(args, stage, times, before=False, unyielded=False):
            if not before and getattr(args, 'model', None) == 'remilia':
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


def run_selfcheck(out_dir):
    """Render full-size offline strips for visual inspection and clipping checks."""
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    bg = preview.REVIEW_BG

    def flatten(im):
        c = Image.new('RGB', im.size, bg)
        c.paste(im, (0, 0), im)
        return c

    with patched_preview_for_draft(), tempfile.TemporaryDirectory(dir=out_dir) as td:
        stage = Path(td)

        # 1. 4-angle turntable of redesigned Remilia vs old Remilia (exact same camera!)
        views = [(0, 10), (32, 12), (90, 10), (155, 14)]
        size = [320, 300]
        new_views, old_views = [], []
        for az, el in views:
            opts = argparse.Namespace(
                model='remilia', prop=None, clip='idle', face='neutral',
                partner=None, before=None, size=size, view=[az, el], node='node',
                camera=[0.0, 6.4, 0.6, 11.4],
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
                model='remilia', prop=None, clip='idle', face=fid,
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
            ('waddle', [0.0, 0.30, 0.60, 0.90], [(0, 10), (35, 14), (90, 12)], [0.0, 6.4, 0.6, 11.4]),
            ('predator_fly', [0.0, 0.15, 0.30, 0.45], [(0, 10), (35, 14), (145, 14)], [0.0, 6.4, 1.2, 13.8]),
            ('predator_flap', [0.0, 0.10, 0.20, 0.30], [(0, 10), (35, 14), (145, 14)], [0.0, 6.4, 1.2, 13.8]),
        ]:
            msize = [300, 280]
            sheet = Image.new('RGB', (msize[0] * len(times), msize[1] * len(clip_views)), bg)
            for row, (az, el) in enumerate(clip_views):
                opts = argparse.Namespace(
                    model='remilia', prop=None, clip=clip_id, face='open_smile' if clip_id != 'waddle' else 'neutral',
                    partner=None, before=None, size=msize, view=[az, el], node='node', camera=cam,
                )
                frames = preview.render_strip(opts, stage, times)
                for col, fr in enumerate(frames):
                    sheet.paste(flatten(fr), (col * msize[0], row * msize[1]))
            sheet.save(out_dir / f'strip_{clip_id}.png')
            print(f'saved strip_{clip_id}.png')


def build_comparison_page(topic, decision, register_inbox=True):
    """Build the official old-vs-new comparison page using scripts/preview.py faces + video (--before-rev origin/main)."""
    title = '捕食种代表形态（成体蕾米）新造型对照'
    with patched_preview_for_draft():
        # Step 1: Render the three face comparisons (neutral, open_smile with fangs, angry) via preview.py faces.
        face_args = argparse.Namespace(
            command='faces', topic=topic, title=title,
            pair=[
                '普通（含集成虎牙）|idle|neutral|neutral|0s',
                '天真残忍张嘴笑（含集成虎牙）|idle|open_smile|open_smile|0s',
                '生气（含集成虎牙）|idle|angry|angry|0s',
            ],
            model=['remilia'], before_rev='origin/main',
            size=[260, 260], view=[0.0, 5.0], node='node',
            decision=[decision], no_inbox=True,
        )
        with preview.staging(topic) as stage:
            face_body = preview.faces(face_args, stage)
            doc = preview.review_page(title, face_body, 'preview.py faces', questions=[decision])
            (stage / 'index.html').write_text(doc, encoding='utf-8')
            preview.write_json(stage / 'topic.json', {'title': title, 'command': 'faces', 'inputs': vars(face_args)})
        print('built faces comparison section')

        # Step 2: Append real-speed synchronized old-vs-new videos (idle, walk, flight, wing flap) via preview.py video.
        vid_args = argparse.Namespace(
            command='video', topic=topic, title=title,
            model=['remilia'],
            clip=['idle@neutral', 'waddle@neutral', 'predator_fly@open_smile', 'predator_flap@open_smile'],
            sequence=None, transition_ticks=0, compare_snap=False,
            before=None, before_rev='origin/main', before_clip=None, before_face=None,
            face=None, draft_clip=None, fps=20, size=[320, 320], scale=None,
            view=[[0.0, 10.0], [36.0, 14.0], [145.0, 14.0]],
            leash_loop=False, ice_shell=False, ice_crack=0, ice_growth=1.0,
            hat_prop=None, hat_form='aquatic_marisa', hull=None, hull_rock=False,
            partner=None, partner_offset=[20, 0, 0], partner_clip=None, partner_scale=None,
            camera=None, append=True, node='node',
            decision=[decision], no_inbox=True,
        )
        with preview.staging(topic) as stage:
            vid_body = preview.video(vid_args, stage)
            current = preview.OUT / topic / 'index.html'
            merged_body = current.read_text(encoding='utf-8').split('</h1>', 1)[1].rsplit('</body>', 1)[0] + vid_body
            doc = preview.review_page(title, merged_body, 'preview.py video', questions=())
            (stage / 'index.html').write_text(doc, encoding='utf-8')
            preview.write_json(stage / 'topic.json', {'title': title, 'command': 'video', 'inputs': vars(vid_args)})
        print('appended video comparison section')

    if register_inbox:
        cmd = [
            sys.executable, str(ROOT / 'scripts/preview.py'), 'inbox', 'add', topic,
            '--title', title,
            '--decision', decision,
            '--url', f'../{topic}/index.html',
            '--kind', 'art',
        ]
        subprocess.run(cmd, cwd=ROOT, check=True)
        print('registered in inbox:', topic)


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--selfcheck', action='store_true', help='render offline inspection strips into .local/tmp/')
    ap.add_argument('--compare', action='store_true', help='generate old-vs-new preview.py page and register in inbox')
    ap.add_argument('--topic', default='predator-redesign')
    ap.add_argument('--decision', default='捕食种代表形态（成体蕾米）新造型：认可后铺开到芙兰与幼体？')
    ap.add_argument('--no-inbox', action='store_true')
    args = ap.parse_args()
    if args.selfcheck:
        run_selfcheck(ROOT / '.local/tmp/predator-redesign-check')
    if args.compare:
        build_comparison_page(args.topic, args.decision, register_inbox=not args.no_inbox)
    if not args.selfcheck and not args.compare:
        ap.error('Specify --selfcheck and/or --compare')


if __name__ == '__main__':
    main()
