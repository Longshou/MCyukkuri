#!/usr/bin/env python
"""Slice a demo recording into stacked stage clips and build a reviewable index.html.

Usage:
    <py> scripts/film_stages.py <table.json> [--out-root PATH] [--dry-run]

Table JSON fields:
    scene        Scene ID (required unless `topic` is set)
    topic        Preview folder name (default: `demo-<scene>`)
    title        Page heading
    intro        Optional one-line intro under the heading
    stages       List of stage dicts:
                   title      Stage heading (numbered automatically)
                   from_tick  Start scene tick (inclusive)
                   to_tick    End scene tick (inclusive)
                   what       One line describing what happens
                   question   One question for the user to judge
                   note       Optional extra note (e.g. difference from sketch)
                   sketch     Optional relative video filename; two-column layout is
                              only used when at least one stage provides `sketch`

Reads `subtitles.json` and `demo-*.mp4` in `<out-root>/<topic>/`, writes
`stage-01.mp4`, `stage-02.mp4`, ... and updates `index.html` idempotently
between `<!--stages-->` and `<!--/stages-->` while preserving the full
recording videos, timeline `<details>`, and `digest.md` link.
"""
import argparse
import html
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys

sys.dont_write_bytecode = True
import preview

E = html.escape
STAGES_START = '<!--stages-->'
STAGES_END = '<!--/stages-->'
COMPARE_RE = re.compile(r'<!--(?:stages|compare)-->.*?<!--/(?:stages|compare)-->', re.S)
FULL_HEADER_RE = re.compile(r'(<figure><video[^>]*src="demo(?:-\d+)?\.mp4")', re.I)


def _segment_spans(subtitles):
    """Return ordered list of segment dicts with video filename, tick bounds, fps, and duration."""
    videos = subtitles.get('videos') or []
    spans = []
    frame_sub = subtitles.get('frame_subtitles') or []
    by_video = {}
    for row in frame_sub:
        v = row.get('video')
        if v:
            by_video.setdefault(v, []).append(row)
    for seg in videos:
        name = seg.get('file')
        if not name:
            continue
        rows = by_video.get(name) or []
        first_tick = seg.get('first_tick')
        last_tick = seg.get('last_tick')
        dur = float(seg.get('duration_seconds') or 0.0)
        frames = int(seg.get('frames') or len(rows) or 0)
        if first_tick is None and rows:
            first_tick = rows[0].get('tick')
        if last_tick is None and rows:
            last_tick = rows[-1].get('tick')
        if first_tick is None or last_tick is None:
            continue
        fps = (frames / dur) if (frames > 0 and dur > 0) else 20.0
        spans.append({
            'file': name,
            'first_tick': int(first_tick),
            'last_tick': int(last_tick),
            'duration': dur,
            'fps': fps,
            'rows': rows,
        })
    return spans


def _time_for_tick(seg, tick, *, is_end=False):
    """Map a scene tick to seconds inside a segment (handles cumulative frame_subtitles seconds)."""
    rows = seg.get('rows') or []
    if rows:
        base_s = float(rows[0]['seconds'])
        if is_end:
            chosen = None
            for row in rows:
                if int(row['tick']) <= tick:
                    chosen = row
                else:
                    break
            if chosen is not None:
                step_s = 1.0 / max(seg['fps'], 1.0)
                rel = float(chosen['seconds']) - base_s + step_s
                return min(seg['duration'], rel) if seg['duration'] > 0 else rel
            return 0.0
        for row in rows:
            if int(row['tick']) >= tick:
                return max(0.0, float(row['seconds']) - base_s)
        return max(0.0, float(rows[-1]['seconds']) - base_s)
    span_ticks = max(1, seg['last_tick'] - seg['first_tick'] + 1)
    step_s = seg['duration'] / span_ticks if seg['duration'] > 0 else 0.05
    if is_end:
        return min(seg['duration'], max(0.0, (tick - seg['first_tick'] + 1) * step_s))
    return max(0.0, (tick - seg['first_tick']) * step_s)


def resolve_stage_slices(spans, from_tick, to_tick):
    """Return [(video_file, start_s, end_s), ...] overlapping [from_tick, to_tick]."""
    if to_tick < from_tick:
        raise ValueError(f'Invalid tick range: {from_tick}..{to_tick}')
    slices = []
    for seg in spans:
        if seg['last_tick'] < from_tick or seg['first_tick'] > to_tick:
            continue
        lo = max(from_tick, seg['first_tick'])
        hi = min(to_tick, seg['last_tick'])
        start_s = _time_for_tick(seg, lo, is_end=False)
        end_s = _time_for_tick(seg, hi, is_end=True)
        if end_s <= start_s:
            continue
        slices.append((seg['file'], round(start_s, 3), round(end_s, 3)))
    if not slices:
        avail = [(s['file'], s['first_tick'], s['last_tick']) for s in spans]
        raise ValueError(f'No frames in tick range {from_tick}..{to_tick}; available segments: {avail}')
    return slices


def cut_stage_video(topic_dir, slices, out_path, ffmpeg_exe):
    """Trim and (if spanning segments) concatenate slices into one H.264 yuv420p MP4."""
    tmp_dir = topic_dir / f'.stage-tmp-{secrets.token_hex(4)}'
    tmp_dir.mkdir(parents=True, exist_ok=False)
    try:
        out_tmp = tmp_dir / 'stage.mp4'
        if len(slices) == 1:
            name, start_s, end_s = slices[0]
            dur = max(0.05, end_s - start_s)
            cmd = [
                ffmpeg_exe, '-hide_banner', '-loglevel', 'error', '-y',
                '-ss', f'{start_s:.3f}', '-t', f'{dur:.3f}',
                '-i', str(topic_dir / name),
                '-c:v', 'libx264', '-preset', 'medium', '-crf', '20',
                '-pix_fmt', 'yuv420p', '-movflags', '+faststart', '-an',
                str(out_tmp),
            ]
        else:
            inputs = []
            parts = []
            for idx, (name, start_s, end_s) in enumerate(slices):
                dur = max(0.05, end_s - start_s)
                inputs += ['-ss', f'{start_s:.3f}', '-t', f'{dur:.3f}', '-i', str(topic_dir / name)]
                parts.append(f'[{idx}:v]')
            filt = ''.join(parts) + f'concat=n={len(slices)}:v=1:a=0[v]'
            cmd = [
                ffmpeg_exe, '-hide_banner', '-loglevel', 'error', '-y',
                *inputs,
                '-filter_complex', filt, '-map', '[v]',
                '-c:v', 'libx264', '-preset', 'medium', '-crf', '20',
                '-pix_fmt', 'yuv420p', '-movflags', '+faststart', '-an',
                str(out_tmp),
            ]
        subprocess.run(cmd, check=True)
        os.replace(out_tmp, out_path)
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)


def render_stages_block(table, stage_files):
    """Build the HTML block inserted into index.html (no sketch column unless a stage has one)."""
    has_sketch = any((st.get('sketch') or '').strip() for st in table['stages'])
    style = (
        '<style>'
        'body{max-width:1180px;margin:24px auto;padding:0 16px}'
        '.stage{margin:28px 0 36px}'
        '.stage h2{margin:0 0 6px}'
        '.stage .what{margin:4px 0 10px;color:#eee}'
        '.stage figure{margin:0}'
        '.stage video{width:100%;max-width:1080px;border-radius:6px;background:#111}'
        '.stage .question{margin:8px 0 0;color:#d8e8ff}'
        '.stage .note{margin:4px 0 0;color:#bbb;font-size:.95rem}'
        '.stage .ticks{color:#9aa;font-size:.85rem;font-weight:normal;margin-left:8px}'
        '.pair{display:grid;grid-template-columns:1fr 1fr;gap:12px}'
        '.pair figure{margin:0}'
        '.pair .none{display:grid;place-items:center;background:#1a1a1a;min-height:160px;border-radius:6px}'
        '@media(max-width:800px){.pair{grid-template-columns:1fr}}'
        '</style>'
    )
    chunks = [STAGES_START, style]
    if table.get('intro'):
        chunks.append(f'<p>{E(table["intro"])}</p>')
    for idx, (st, fname) in enumerate(zip(table['stages'], stage_files), 1):
        ticks_label = f'tick {int(st["from_tick"])}–{int(st["to_tick"])}'
        head = f'<h2>{idx}. {E(st["title"])}<span class="ticks">{E(ticks_label)}</span></h2>'
        what = f'<p class="what">{E(st["what"])}</p>'
        if has_sketch:
            sketch = (st.get('sketch') or '').strip()
            left = (f'<figure><video autoplay loop muted controls playsinline src="{E(sketch, quote=True)}"></video>'
                    '<figcaption>示意</figcaption></figure>'
                    if sketch else '<figure class="none"><figcaption>示意里没有这一段</figcaption></figure>')
            right = (f'<figure><video autoplay loop muted controls playsinline src="{E(fname, quote=True)}"></video>'
                     '<figcaption>游戏里</figcaption></figure>')
            media = f'<div class="pair">{left}{right}</div>'
        else:
            media = f'<figure><video autoplay loop muted controls playsinline src="{E(fname, quote=True)}"></video></figure>'
        question = f'<p class="question"><b>看这里：</b>{E(st["question"])}</p>' if st.get('question') else ''
        note = f'<p class="note">{E(st["note"])}</p>' if st.get('note') else ''
        chunks.append(f'<section class="stage">{head}{what}{media}{question}{note}</section>')
    chunks.append('<h2>整段录像</h2>')
    chunks.append(STAGES_END)
    return '\n'.join(chunks)


def inject_stages_html(existing_html, title, block, full_videos=()):
    """Replace or insert the stages block inside a demo index.html without losing timeline/digest."""
    if not existing_html:
        vids = ''.join(
            f'<figure><video autoplay loop muted controls preload="metadata" poster="thumb.jpg" src="{E(v, quote=True)}"></video>'
            f'<figcaption>{E(v)}</figcaption></figure>\n'
            for v in full_videos
        )
        return (
            f'<!doctype html><html lang="zh-CN"><meta charset="utf-8">'
            f'<meta name="viewport" content="width=device-width,initial-scale=1">'
            f'<title>{E(title)}</title>'
            '<style>body{font:16px/1.6 sans-serif;margin:24px;background:#222;color:#eee}'
            'a{color:#8cf}img,video{max-width:100%}figure{margin:16px 0}'
            'pre{white-space:pre-wrap}small{color:#bbb}</style>'
            f'<body><a href="../index.html">预览总入口</a><h1>{E(title)}</h1>\n'
            f'{block}\n{vids}</body></html>\n'
        )
    text = existing_html
    if COMPARE_RE.search(text):
        stripped = COMPARE_RE.sub('', text, count=1)
        m_full = FULL_HEADER_RE.search(stripped)
        if m_full and COMPARE_RE.search(text).start() > m_full.start():
            text = FULL_HEADER_RE.sub(lambda m: block + '\n' + m.group(1), stripped, count=1)
        else:
            text = COMPARE_RE.sub(lambda _: block, text, count=1)
    elif FULL_HEADER_RE.search(text):
        text = FULL_HEADER_RE.sub(lambda m: block + '\n' + m.group(1), text, count=1)
    else:
        text = text.replace('</body>', block + '\n</body>', 1) if '</body>' in text else text + '\n' + block + '\n'
    text = re.sub(r'<h1>.*?</h1>', lambda _: f'<h1>{E(title)}</h1>', text, count=1, flags=re.S)
    text = re.sub(r'<title>.*?</title>', lambda _: f'<title>{E(title)}</title>', text, count=1, flags=re.S)
    return text


def build_stage_page(table, out_root, *, dry_run=False):
    """Validate table, cut stage MP4s, and update `<out_root>/<topic>/index.html`."""
    topic = table.get('topic') or (f'demo-{table["scene"]}' if table.get('scene') else '')
    if not topic:
        raise ValueError('Table requires `scene` or `topic`')
    preview.valid_topic(topic)
    stages = table.get('stages') or []
    if not stages:
        raise ValueError('Table requires at least one entry in `stages`')
    topic_dir = Path(out_root) / topic
    sub_path = topic_dir / 'subtitles.json'
    if not sub_path.is_file():
        raise FileNotFoundError(f'Missing subtitles.json: {sub_path}')
    subtitles = json.loads(sub_path.read_text(encoding='utf-8'))
    spans = _segment_spans(subtitles)
    if not spans:
        raise ValueError(f'No video segments found in {sub_path}')

    title = table.get('title') or (subtitles.get('scene') or {}).get('label') or topic
    ffmpeg_exe = None if dry_run else str(preview.ffmpeg_path())
    stage_files = []
    report = []
    for idx, st in enumerate(stages, 1):
        for key in ('title', 'from_tick', 'to_tick', 'what'):
            if key not in st:
                raise ValueError(f'Stage {idx} missing required field `{key}`')
        from_t, to_t = int(st['from_tick']), int(st['to_tick'])
        slices = resolve_stage_slices(spans, from_t, to_t)
        total_s = round(sum(end - start for _, start, end in slices), 2)
        fname = f'stage-{idx:02d}.mp4'
        stage_files.append(fname)
        report.append((idx, fname, from_t, to_t, total_s, slices))
        if not dry_run:
            cut_stage_video(topic_dir, slices, topic_dir / fname, ffmpeg_exe)
        if total_s < 0.5:
            print(f'WARN: {topic} {fname} is very short ({total_s:.2f}s for ticks {from_t}..{to_t})', file=sys.stderr)

    block = render_stages_block(table, stage_files)
    index_path = topic_dir / 'index.html'
    existing = index_path.read_text(encoding='utf-8') if index_path.is_file() else ''
    new_html = inject_stages_html(existing, title, block, full_videos=[s['file'] for s in spans])
    if not dry_run:
        tmp = index_path.with_name(f'index.html.{secrets.token_hex(3)}.tmp')
        tmp.write_text(new_html, encoding='utf-8', newline='\n')
        os.replace(tmp, index_path)
    return topic_dir, report


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('table', type=Path, help='JSON table describing scene and stages')
    ap.add_argument('--out-root', type=Path, default=preview.OUT, help='Previews root (default: main .local/previews)')
    ap.add_argument('--dry-run', action='store_true', help='Validate tick ranges without invoking ffmpeg or writing files')
    args = ap.parse_args(argv)
    table = json.loads(args.table.read_text(encoding='utf-8'))
    topic_dir, report = build_stage_page(table, args.out_root, dry_run=args.dry_run)
    for idx, fname, from_t, to_t, total_s, slices in report:
        print(f'stage {idx}: {fname} ticks={from_t}..{to_t} dur={total_s:.2f}s slices={slices}')
    print(f'{"DRY-RUN" if args.dry_run else "WROTE"} {topic_dir / "index.html"} ({len(report)} stages)')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
