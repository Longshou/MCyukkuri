#!/usr/bin/env python3
"""Generate or verify the script index block in scripts/README.md from script docstrings.

Usage:
    <py> scripts/build_script_index.py          # regenerate <!-- script-index:begin/end --> in scripts/README.md
    <py> scripts/build_script_index.py --check  # exit 1 if any script lacks a one-sentence docstring/header or index is stale

Scans top-level `scripts/*.py`, `*.cjs`, `*.sh` and `*.ps1` using Python 3.10+ stdlib only (safe in CI sparse
checkouts). Each Python file must start with a module docstring; each `.cjs` file with a leading `/* ... */` or
`// ...` comment; each `.sh`/`.ps1` file with a leading `# ...` comment (skipping shebangs and `'use strict';`).
"""
from __future__ import annotations

import argparse
import ast
from collections import defaultdict
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
SCRIPTS_DIR = ROOT / 'scripts'
README = SCRIPTS_DIR / 'README.md'
BEGIN = '<!-- script-index:begin -->'
END = '<!-- script-index:end -->'
EXTENSIONS = ('.py', '.cjs', '.sh', '.ps1')
MIN_SUMMARY_CHARS = 8
MAX_CELL_CHARS = 42
CODING_RE = re.compile(r'coding[:=]\s*[-\w.]+', re.I)

GROUPS = (
    '包管理、门禁与工具',
    '统一导出与资源生成',
    '静态检查与资产索引',
    '冒烟、时间线与 Colab',
    '截图、录像、姿态与预览',
    '试玩场生成',
    'Wiki 与参考库',
    '单元测试',
)

EXACT_GROUP = {
    'agent_guard.py': '包管理、门禁与工具',
    'build_script_index.py': '包管理、门禁与工具',
    'gates.py': '包管理、门禁与工具',
    'javac_check.sh': '包管理、门禁与工具',
    'javac_serial.py': '包管理、门禁与工具',
    'jfr_summary.py': '包管理、门禁与工具',
    'package_ci_runtime.py': '包管理、门禁与工具',
    'pkg.py': '包管理、门禁与工具',
    'safe_edit.py': '包管理、门禁与工具',
    'update_museum_runtime.py': '包管理、门禁与工具',
    'aquestalk_prosody.py': '统一导出与资源生成',
    'asset_export_checks.py': '统一导出与资源生成',
    'build_aquestalk_dialogue.py': '统一导出与资源生成',
    'build_art_catalog.py': '统一导出与资源生成',
    'build_ecology_audio.py': '统一导出与资源生成',
    'build_speech_tiers.py': '统一导出与资源生成',
    'catalogue_hakkei_dialogue.py': '统一导出与资源生成',
    'daily_diverse_lines.py': '统一导出与资源生成',
    'deficient_motion_contact.py': '统一导出与资源生成',
    'export.py': '统一导出与资源生成',
    'facility_outline.py': '统一导出与资源生成',
    'furniture_placement.py': '统一导出与资源生成',
    'import_presentation_classes.py': '统一导出与资源生成',
    'motion_compile_cache.py': '统一导出与资源生成',
    'motion_diff.py': '统一导出与资源生成',
    'motion_gate.py': '统一导出与资源生成',
    'myon_speech_lines.py': '统一导出与资源生成',
    'placement_fit.py': '统一导出与资源生成',
    'rounded_wound_surface.cjs': '统一导出与资源生成',
    'social_diverse_lines.py': '统一导出与资源生成',
    'asset_index.py': '静态检查与资产索引',
    'face_catalog_data.py': '静态检查与资产索引',
    'face_part_impact.py': '静态检查与资产索引',
    'face_usage.py': '静态检查与资产索引',
    'feedback_intake.py': '冒烟、时间线与 Colab',
    'headless_server.py': '冒烟、时间线与 Colab',
    'playtest_list.py': '冒烟、时间线与 Colab',
    'replay_compare.py': '冒烟、时间线与 Colab',
    'timeline.py': '冒烟、时间线与 Colab',
    'build_player_entries.py': '截图、录像、姿态与预览',
    'build_review_catalog.py': '截图、录像、姿态与预览',
    'build_rounded_preview.py': '截图、录像、姿态与预览',
    'build_wiki_pages.py': '截图、录像、姿态与预览',
    'preview.py': '截图、录像、姿态与预览',
    'serve_review.py': '截图、录像、姿态与预览',
    'settlement_site_preview.py': '截图、录像、姿态与预览',
    'start_review.ps1': '截图、录像、姿态与预览',
    'stop_review.ps1': '截图、录像、姿态与预览',
    'build_museum_full.py': '试玩场生成',
    'launch_museum.ps1': '试玩场生成',
    'render_museum_map.py': '试玩场生成',
}


def group_for(name: str) -> str:
    """Assign a top-level script filename to its index group."""
    if name in EXACT_GROUP:
        return EXACT_GROUP[name]
    if name.startswith('test_'):
        return '单元测试'
    if name.startswith('wiki_'):
        return 'Wiki 与参考库'
    if name.startswith('museum_'):
        return '试玩场生成'
    if name.startswith(('smoke_', 'colab_')):
        return '冒烟、时间线与 Colab'
    if name.startswith(('check_', 'verify_', 'presentation_', 'face_')):
        return '静态检查与资产索引'
    if name.startswith(('capture_', 'demo_', 'pose_', 'preview_', 'render_', 'review_', 'build_preview_')):
        return '截图、录像、姿态与预览'
    if name.startswith(('export_', 'runtime_', 'motion_', 'build_')):
        return '统一导出与资源生成'
    return '包管理、门禁与工具'


def first_sentence(text: str) -> str:
    """Extract the first sentence of the opening paragraph."""
    lines = []
    for line in text.strip().splitlines():
        stripped = line.strip()
        if not stripped:
            break
        lines.append(stripped)
    para = re.sub(r'\s+', ' ', ' '.join(lines)).strip()
    if not para or CODING_RE.search(para):
        return ''
    for match in re.finditer(r'(?:[。！？]|(?<![0-9])\.(?=\s|$))', para):
        before = para[:match.start()]
        if match.group() == '.' and re.search(r'(?:e\.g|i\.e|etc|vs|Dr|Mr|Ms)$', before, re.I):
            continue
        return para[:match.end()].strip()
    return para


def extract_summary(path: Path) -> str:
    """Return the first docstring/header sentence of a script, or '' when missing."""
    text = path.read_text(encoding='utf-8-sig')
    if path.suffix == '.py':
        tree = ast.parse(text, filename=str(path))
        doc = ast.get_docstring(tree, clean=True) or ''
        return first_sentence(doc)

    lines = text.splitlines()
    i = 0
    while i < len(lines):
        s = lines[i].strip()
        if not s or s.startswith('#!') or s in ("'use strict';", '"use strict";'):
            i += 1
            continue
        break
    if i >= len(lines):
        return ''

    s = lines[i].strip()
    if path.suffix == '.cjs':
        if s.startswith('/*'):
            buf = []
            while i < len(lines):
                part = lines[i].strip()
                if part.startswith('/*'):
                    part = part[2:]
                done = '*/' in part
                if done:
                    part = part.split('*/', 1)[0]
                buf.append(part.lstrip('*').strip())
                i += 1
                if done:
                    break
            return first_sentence('\n'.join(buf))
        if s.startswith('//'):
            buf = []
            while i < len(lines) and lines[i].strip().startswith('//'):
                buf.append(lines[i].strip()[2:].strip())
                i += 1
            return first_sentence('\n'.join(buf))
        return ''

    if path.suffix in ('.sh', '.ps1') and s.startswith('#'):
        buf = []
        while i < len(lines) and lines[i].strip().startswith('#'):
            buf.append(lines[i].strip()[1:].strip())
            i += 1
        return first_sentence('\n'.join(buf))

    return ''


def format_cell(summary: str, limit: int = MAX_CELL_CHARS) -> str:
    """Make a summary safe and compact for a Markdown table cell."""
    clean = summary.replace('``', '').replace('`', '').replace('|', r'\|').strip()
    if len(clean) <= limit:
        return clean
    for sep in ('; ', ': ', ' — ', ' ('):
        idx = clean.find(sep)
        if 24 <= idx <= limit:
            return clean[:idx].rstrip(' ,;:-') + '…'
    cut = clean[:limit - 1].rsplit(' ', 1)[0].rstrip(' ,;:-(')
    return (cut or clean[:limit - 1]) + '…'


def collect_scripts(scripts_dir: Path = SCRIPTS_DIR) -> tuple[list[tuple[str, str]], list[str]]:
    """Scan top-level scripts; return sorted (name, summary) pairs and validation errors."""
    entries: list[tuple[str, str]] = []
    errors: list[str] = []
    files = sorted(
        (p for p in scripts_dir.iterdir() if p.is_file() and p.suffix in EXTENSIONS),
        key=lambda p: p.name,
    )
    for path in files:
        try:
            summary = extract_summary(path)
        except SyntaxError as exc:
            errors.append(f'{path.name}: syntax error: {exc}')
            continue
        if len(summary) < MIN_SUMMARY_CHARS:
            errors.append(f'{path.name}: missing or too-short one-sentence docstring/header')
            continue
        entries.append((path.name, summary))
    return entries, errors


def render_index(entries: list[tuple[str, str]]) -> str:
    """Render grouped Markdown tables for the script index block."""
    by_group: dict[str, list[tuple[str, str]]] = defaultdict(list)
    for name, summary in entries:
        by_group[group_for(name)].append((name, summary))

    blocks: list[str] = []
    for group in GROUPS:
        rows = by_group.get(group)
        if not rows:
            continue
        lines = [f'### {group}', '', '|脚本|说明|', '|---|---|']
        for name, summary in rows:
            lines.append(f'|`{name}`|{format_cell(summary)}|')
        blocks.append('\n'.join(lines))
    return '\n\n'.join(blocks)


def replace_block(readme_text: str, body: str) -> str:
    """Replace the text between BEGIN and END markers, preserving the markers."""
    start = readme_text.find(BEGIN)
    end = readme_text.find(END)
    if start == -1 or end == -1 or end < start:
        raise ValueError(f'Missing or malformed {BEGIN} / {END} markers in README')
    before = readme_text[:start + len(BEGIN)]
    after = readme_text[end:]
    return f'{before}\n{body}\n{after}'


def run(check: bool = False, scripts_dir: Path = SCRIPTS_DIR, readme: Path = README) -> int:
    """Generate or verify the script index block; return process exit code."""
    entries, errors = collect_scripts(scripts_dir)
    if errors:
        for err in errors:
            print(f'ERROR: {err}', file=sys.stderr)
        return 1
    if not readme.is_file():
        print(f'ERROR: README not found: {readme}', file=sys.stderr)
        return 1
    current = readme.read_text(encoding='utf-8')
    try:
        updated = replace_block(current, render_index(entries))
    except ValueError as exc:
        print(f'ERROR: {exc}', file=sys.stderr)
        return 1
    if check:
        if current != updated:
            print('ERROR: scripts/README.md script index is stale; run `<py> scripts/build_script_index.py`',
                  file=sys.stderr)
            return 1
        print(f'PASS script-index: {len(entries)} scripts indexed and up to date')
        return 0
    if current != updated:
        readme.write_text(updated, encoding='utf-8', newline='\n')
    print(f'Updated {readme.name}: {len(entries)} scripts indexed')
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--check', action='store_true',
                        help='Verify all scripts have a one-sentence docstring/header and the README index is up to date')
    args = parser.parse_args(argv)
    return run(check=args.check)


if __name__ == '__main__':
    raise SystemExit(main())
