"""Generate docs/SPEECH_SCENES.md from local chapter JSON files.

Only our own Chinese descriptions are written (title, trigger, events, line counts, gaps).
No source texts, source quotes, or local corpus paths are emitted.

Usage:
  python scripts/build_speech_scenes.py --write [--dir F:/yukkuri/.local/voice-corpus/scenes/lines]
  python scripts/build_speech_scenes.py --check [--dir F:/yukkuri/.local/voice-corpus/scenes/lines]
"""
from __future__ import annotations

import argparse
import json
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CHAPTERS_DIR = Path('F:/yukkuri/.local/voice-corpus/scenes/lines')
DEFAULT_OUT = ROOT / 'docs/SPEECH_SCENES.md'


def render(chapters: list[dict]) -> str:
    lines = [
        '# 实装场景对白总表',
        '',
        '本页由 `<py> scripts/build_speech_scenes.py --write` 从已完成章节自动生成（`--check` 仅作按需核对，不进门禁）。仅含本项目自撰的场景说明、事件列表、台词数量与缺口清单，不含外部原文或路径。',
        '',
        f'- 已完成章节：{len(chapters)} 章',
        '',
        '| 章节 | 标题 | 事件数 | 新台词 | 旧句保留/改动/替换/删除 | 缺口 |',
        '| --- | --- | ---: | ---: | --- | ---: |',
    ]
    for ch in chapters:
        cid = ch.get('chapter', '')
        title = ch.get('title_zh', cid)
        new_lines = ch.get('lines') or []
        old_items = ch.get('old') or []
        gaps = ch.get('gaps') or []
        events = sorted({ln.get('event', '') for ln in new_lines if ln.get('event')})
        vc = Counter(item.get('verdict', '') for item in old_items)
        old_summary = f'{vc["keep"]} / {vc["change"]} / {vc["replace"]} / {vc["drop"]}'
        lines.append(f'| `{cid}` | {title} | {len(events)} | {len(new_lines)} | {old_summary} | {len(gaps)} |')

    for ch in chapters:
        cid = ch.get('chapter', '')
        title = ch.get('title_zh', cid)
        trigger = (ch.get('trigger_zh') or '').strip()
        new_lines = ch.get('lines') or []
        gaps = ch.get('gaps') or []
        by_event = Counter(ln.get('event', '') for ln in new_lines if ln.get('event'))
        lines.extend(['', f'## {title}（`{cid}`）', ''])
        if trigger:
            lines.extend([trigger, ''])
        if by_event:
            lines.append('**事件与台词数**：' + '、'.join(f'`{ev}`（{n}）' for ev, n in sorted(by_event.items())))
            lines.append('')
        if gaps:
            lines.append('**缺口与待补**：')
            for g in gaps:
                moment = (g.get('moment_zh') or '').strip()
                why = (g.get('why_zh') or '').strip()
                lines.append(f'- {moment}：{why}' if why else f'- {moment}')
            lines.append('')

    return '\n'.join(lines).rstrip() + '\n'


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument('--write', action='store_true')
    mode.add_argument('--check', action='store_true')
    parser.add_argument('--dir', type=Path, default=DEFAULT_CHAPTERS_DIR)
    parser.add_argument('--out', type=Path, default=DEFAULT_OUT)
    args = parser.parse_args(argv)

    chapters = []
    if args.dir.is_dir():
        for path in sorted(args.dir.glob('*.json')):
            chapters.append(json.loads(path.read_text(encoding='utf-8')))

    rendered = render(chapters)
    if args.write:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(rendered, encoding='utf-8', newline='\n')
        print(f'WROTE {args.out.relative_to(ROOT) if args.out.is_relative_to(ROOT) else args.out} ({len(chapters)} chapter(s))')
        return 0
    if not args.out.is_file():
        print(f'MISSING {args.out}')
        return 1
    current = args.out.read_text(encoding='utf-8')
    if current != rendered:
        print(f'OUT OF DATE {args.out}')
        return 1
    print(f'OK {args.out} ({len(chapters)} chapter(s))')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
