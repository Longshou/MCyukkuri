#!/usr/bin/env python3
"""Format and hygiene gate for docs/TODO.md. Python 3.10+, standard library only.

Checks:
- No heading containing `进行中` (active packages live in `.local/pkg/active.json` via `scripts/pkg.py`).
- Every top-level bullet (including its nested sub-bullets) is <= 1500 characters unless it carries
  a `<!-- long-ok: <reason> -->` marker with a non-empty reason; a nested bullet is capped on its own
  (the marker on its parent round does not exempt it).
- Every entry bullet uses only one of the six status words defined in `docs/roles/lead.md`.
- Every `已接入待自动测` entry names at least one backticked scene id that exists in `scripts/museum_scenarios*`.

Usage:
    <py> scripts/check_todo.py [--check] [path]
"""
from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
HERE = Path(__file__).resolve().parent
DEFAULT_TODO = ROOT / 'docs/TODO.md'

MAX_ENTRY_CHARS = 1500
VALID_STATUSES = ('未做', '部分接入', '已接入待自动测', '复测失败', '数值通过·演出待补', '已完成')
VALID_STATUS_SET = set(VALID_STATUSES)

FENCE = re.compile(r'^\s*(```|~~~)')
ATX = re.compile(r'^(#{1,6})\s+(.*?)\s*#*\s*$')
BULLET = re.compile(r'^(\s*)- (.*)$')
DATED_ROUND = re.compile(r'^\*\*\d{4}-\d{2}-\d{2}\b')
LONG_OK = re.compile(r'<!--\s*long-ok:\s*\S.*?-->')
BACKTICK_ID = re.compile(r'`([a-z][a-z0-9_]*)`')
STATUS_DELIM = re.compile(r'[（(。，；：:\s、]')


def load_valid_scene_ids() -> set[str]:
    """Active museum scene ids loaded from `scripts/museum_scenarios*`."""
    if str(HERE) not in sys.path:
        sys.path.insert(0, str(HERE))
    import museum_scenarios as ms
    return {scene.id for scene in ms.S}


def _strip_fenced(lines: list[str]) -> list[str]:
    """Replace fenced code block contents with empty lines while keeping line numbers intact."""
    out, fenced = [], False
    for line in lines:
        if FENCE.match(line):
            fenced = not fenced
            out.append('')
        else:
            out.append('' if fenced else line)
    return out


def _top_level_blocks(lines: list[str]) -> list[tuple[int, list[str]]]:
    """Group each top-level `- ` bullet with all of its indented sub-bullets and continuation lines."""
    blocks: list[tuple[int, list[str]]] = []
    start: int | None = None
    buf: list[str] = []

    def close():
        nonlocal start, buf
        if start is not None:
            while buf and not buf[-1].strip():
                buf.pop()
            blocks.append((start, buf))
        start, buf = None, []

    for idx, line in enumerate(lines, 1):
        if line.startswith('- '):
            close()
            start = idx
            buf = [line]
        elif start is not None:
            if line.startswith(' '):
                buf.append(line)
            elif not line.strip():
                buf.append('')
            else:
                close()
    close()
    return blocks


def _extract_status(body: str) -> str | None:
    """Extract the status token immediately following the entry label's `：` (allowing `<Cat>：<Title>：<Status>`).

    Returns None when the bullet has no `：` at all.
    """
    # Strip trailing HTML comments and anything inside/after the first user quote.
    head = LONG_OK.sub('', body)
    if '「' in head:
        head = head.split('「', 1)[0]
    if '：' not in head:
        return None
    rest = head.split('：', 1)[1].lstrip()
    token = STATUS_DELIM.split(rest, maxsplit=1)[0].strip()
    # Allow one category prefix such as `美术：表情与动作整理：未做`.
    if token not in VALID_STATUS_SET and '：' in rest:
        before_next, after_next = rest.split('：', 1)
        if not any(ch in before_next for ch in '（(。，；'):
            candidate = STATUS_DELIM.split(after_next.lstrip(), maxsplit=1)[0].strip()
            if candidate:
                return candidate
    return token


def check_text(text: str, valid_scenes: set[str], label: str = 'docs/TODO.md') -> list[tuple[str, int, str]]:
    """Return a list of `(path_label, line_number, reason)` findings for one TODO document."""
    raw_lines = text.splitlines()
    lines = _strip_fenced(raw_lines)
    problems: list[tuple[str, int, str]] = []

    # 1. Forbidden 进行中 section heading.
    for idx, line in enumerate(lines, 1):
        m = ATX.match(line)
        if m and '进行中' in m.group(2):
            problems.append((label, idx, f'forbidden 进行中 section heading: {m.group(2)!r}'))

    # 2. Top-level bullet length cap (<= 1500 chars including sub-bullets unless <!-- long-ok: reason -->).
    for start, block_lines in _top_level_blocks(lines):
        non_blank = [ln for ln in block_lines if ln.strip()]
        block_text = '\n'.join(non_blank)
        if len(block_text) > MAX_ENTRY_CHARS and not LONG_OK.search(block_text):
            problems.append((
                label,
                start,
                f'top-level entry is {len(block_text)} chars (cap {MAX_ENTRY_CHARS}); '
                f'slim it or add <!-- long-ok: reason -->',
            ))

    # 2b. A nested entry is capped on its own: a long-ok marker on a dated round does not exempt its children.
    for idx, line in enumerate(lines, 1):
        m = BULLET.match(line)
        if not m or not m.group(1):
            continue
        indent = len(m.group(1))
        block = [line]
        for nxt in lines[idx:]:
            if nxt.strip() and len(nxt) - len(nxt.lstrip(' ')) <= indent:
                break
            if nxt.strip():
                block.append(nxt)
        block_text = '\n'.join(block)
        if len(block_text) > MAX_ENTRY_CHARS and not LONG_OK.search(line):
            problems.append((
                label,
                idx,
                f'nested entry is {len(block_text)} chars (cap {MAX_ENTRY_CHARS}); '
                f'slim it or add <!-- long-ok: reason -->',
            ))

    # 3 & 4. Per-bullet status validation and scene-id requirement for 已接入待自动测 entries.
    bullet_indices: list[tuple[int, int, str]] = []
    for idx, line in enumerate(lines, 1):
        m = BULLET.match(line)
        if m:
            bullet_indices.append((idx, len(m.group(1)), m.group(2)))

    for pos, (idx, indent, body) in enumerate(bullet_indices):
        if indent == 0 and DATED_ROUND.match(body):
            continue
        # A grouping bullet whose body ends right at `：` (no status of its own) and has nested children.
        stripped = LONG_OK.sub('', body).rstrip()
        has_child = pos + 1 < len(bullet_indices) and bullet_indices[pos + 1][1] > indent
        if stripped.endswith('：') and has_child:
            continue

        status = _extract_status(body)
        if status not in VALID_STATUS_SET:
            shown = repr(status) if status is not None else '<none>'
            problems.append((
                label,
                idx,
                f'invalid or missing status {shown}; allowed: {"、".join(VALID_STATUSES)}',
            ))
            continue

        if status == '已接入待自动测':
            # Collect this bullet plus any indented continuation lines and nested child bullets.
            scope = [body]
            for next_line in lines[idx:]:
                if not next_line.strip():
                    continue
                next_indent = len(next_line) - len(next_line.lstrip(' '))
                if next_indent <= indent:
                    break
                scope.append(next_line)
            tokens = BACKTICK_ID.findall('\n'.join(scope))
            if not any(tok in valid_scenes for tok in tokens):
                problems.append((
                    label,
                    idx,
                    '已接入待自动测 entry must name at least one backticked scene id from scripts/museum_scenarios*',
                ))

    return problems


def check_file(path: Path, valid_scenes: set[str] | None = None) -> list[tuple[str, int, str]]:
    """Run all checks on a TODO markdown file."""
    scenes = load_valid_scene_ids() if valid_scenes is None else valid_scenes
    try:
        rel = path.resolve().relative_to(ROOT.resolve()).as_posix()
    except ValueError:
        rel = str(path)
    return check_text(path.read_text(encoding='utf-8'), scenes, label=rel)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description='Check docs/TODO.md length cap, statuses, scene ids, and sections.')
    parser.add_argument('path', nargs='?', type=Path, default=DEFAULT_TODO,
                        help='TODO markdown file to check (default: docs/TODO.md)')
    parser.add_argument('--check', action='store_true', help='exit 1 when any problem is found')
    args = parser.parse_args(argv)
    if hasattr(sys.stdout, 'reconfigure'):
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    problems = check_file(args.path)
    for label, line, reason in problems:
        print(f'{label}:{line}: {reason}')
    return 1 if (args.check and problems) else 0


if __name__ == '__main__':
    sys.exit(main())
