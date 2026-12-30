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
DEFAULT_MORE_DIR = Path('F:/yukkuri/.local/voice-corpus/scenes/more')
DEFAULT_OUT = ROOT / 'docs/SPEECH_SCENES.md'


def load_more_splits(more_dir: Path | None) -> tuple[dict[str, list[dict]], dict[str, int]]:
    """Load split definitions from second-round packs (grouped by `from` event) and line counts per new event."""
    by_from: dict[str, list[dict]] = {}
    counts: dict[str, int] = Counter()
    if not more_dir or not more_dir.is_dir():
        return by_from, counts
    for path in sorted(more_dir.glob('*.json')):
        if path.name.endswith('.facts.json'):
            continue
        doc = json.loads(path.read_text(encoding='utf-8'))
        if not isinstance(doc, dict) or not str(doc.get('chapter', '')).startswith('more_'):
            continue
        for ln in doc.get('lines') or []:
            ev = ln.get('event')
            if ev:
                counts[ev] += 1
        for sp in doc.get('splits') or []:
            src = sp.get('from', '')
            if src and sp.get('event'):
                by_from.setdefault(src, []).append(sp)
    # care_ashore is an already-wired AquaticLife/Ashore call shipped in elders.json without a split record.
    if 'care_ashore' in counts and not any(s.get('event') == 'care_ashore' for v in by_from.values() for s in v):
        by_from.setdefault('call_aboard', []).append({
            'event': 'care_ashore',
            'from': 'call_aboard',
            'when_zh': '在岸边催促还在水里的幼油快点上岸（Ashore.java）。',
        })
    return by_from, counts


def render(chapters: list[dict], more_splits: dict[str, list[dict]] | None = None,
           more_counts: dict[str, int] | None = None) -> str:
    more_splits = more_splits or {}
    more_counts = more_counts or {}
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
        ch_splits: list[dict] = []
        seen_split_evs: set[str] = set()
        fallback_from = {
            'daily_mood_affection': ('uneasy', 'audience_cheer'),
            'hatless_sanction': ('unrecognized',),
        }
        for ev in sorted(set(by_event) | set(fallback_from.get(cid, ()))):
            for sp in more_splits.get(ev, ()):
                sev = sp.get('event', '')
                if sev and sev not in seen_split_evs:
                    seen_split_evs.add(sev)
                    ch_splits.append(sp)
        lines.extend(['', f'## {title}（`{cid}`）', ''])
        if trigger:
            lines.extend([trigger, ''])
        if by_event:
            lines.append('**事件与台词数**：' + '、'.join(f'`{ev}`（{n}）' for ev, n in sorted(by_event.items())))
            lines.append('')
        if ch_splits:
            lines.append('**细分事件**：')
            for sp in sorted(ch_splits, key=lambda s: s.get('event', '')):
                sev = sp.get('event', '')
                src = sp.get('from', '')
                when = (sp.get('when_zh') or '').strip()
                n = more_counts.get(sev, 0)
                lines.append(f'- `{sev}`（由 `{src}` 细分，{n}）：{when}')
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
    parser.add_argument('--more-dir', type=Path, default=DEFAULT_MORE_DIR)
    parser.add_argument('--out', type=Path, default=DEFAULT_OUT)
    args = parser.parse_args(argv)

    chapters = []
    if args.dir.is_dir():
        for path in sorted(args.dir.glob('*.json')):
            chapters.append(json.loads(path.read_text(encoding='utf-8')))

    more_splits, more_counts = load_more_splits(args.more_dir)
    rendered = render(chapters, more_splits, more_counts)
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
