"""Merge a presentation classification (faces, clips, performance entries) into its source files, then run the gate.

    python scripts/import_presentation_classes.py <classes.json> [--dry-run]

The input is the shape documented in standards/yukkuri-library/presentation/emotions.json `fields.import`:

    {"faces":   {face id: {tags, intensity, scope?, reads_as?, family?, note?}},
     "clips":   {clip id: {fit, families?, intensity?, scope?, nodes?, time?, repeat?, note?}},
     "entries": {semantic id: {cause, tag, intensity, note?}}}

Faces go to expressions/registry.json (A frames only; a `family` that differs from the registry's is refused, record the
reading under `reads_as` instead), clips to motions/tiers.json (one line per clip, every other line kept), entries to
presentation/moments.json `performances` (the fields are written after the entry's `family`, every other byte kept). A field
given replaces the old value; `note` is not stored. The script then prints scripts/check_presentation.py's classification
problems and shrinks the unclassified baseline (never grows it).
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT/'standards/yukkuri-library'
REGISTRY = LIB/'expressions/registry.json'
TIERS = LIB/'motions/tiers.json'
MOMENTS = LIB/'presentation/moments.json'
FACE_KEYS = ('tags', 'intensity', 'scope', 'reads_as')
CLIP_KEYS = ('fit', 'families', 'intensity', 'scope', 'nodes', 'time', 'repeat')
ENTRY_KEYS = ('cause', 'tag', 'intensity')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def merge_faces(faces, registry):
    """The registry with the face fields set; raises on an unknown face, a B frame or a refiled family."""
    for face, row in faces.items():
        have = registry['faces'].get(face)
        if have is None:
            raise ValueError(f'face {face}: not in the registry')
        if have.get('frame_of'):
            raise ValueError(f'face {face}: a B frame follows its A frame {have["frame_of"]}')
        if 'family' in row and row['family'] != have['family']:
            raise ValueError(f'face {face}: family {row["family"]} differs from the registry {have["family"]}; record it as reads_as')
        have.update({k: row[k] for k in FACE_KEYS if k in row})
    return registry


def merge_lines(text, section_start, values, keys, pattern):
    """Rewrite one-line JSON rows `"id": {...}` of a section in place; returns the new text and the ids not found."""
    lines = text.split('\n')
    start = next(i for i, line in enumerate(lines) if line.startswith(section_start))
    todo = dict(values)
    for i in range(start, len(lines)):
        match = pattern.match(lines[i])
        if match and match.group(2) in todo:
            row = json.loads(match.group(3))
            row.update({k: todo[match.group(2)][k] for k in keys if k in todo[match.group(2)]})
            lines[i] = f'{match.group(1)}"{match.group(2)}": {json.dumps(row, ensure_ascii=False)}{match.group(4)}'
            del todo[match.group(2)]
    return '\n'.join(lines), sorted(todo)


def merge_clips(clips, text):
    out, missing = merge_lines(text, '  "clips"', clips, CLIP_KEYS, re.compile(r'^(    )"([^"]+)": (\{.*\})(,?)$'))
    if missing:
        raise ValueError(f'clips not in motions/tiers.json: {missing}')
    return out


def merge_entries(entries, text):
    """Writes cause, tag and intensity right after the `family` of each entry of `performances` (one-line or spread over lines)."""
    start = text.index('"performances"')
    head, body = text[:start], text[start:]
    for semantic, row in entries.items():
        key = re.search(r'\n    ' + re.escape(json.dumps(semantic)) + r': \{', body)
        if key is None:
            raise ValueError(f'entry {semantic}: not in moments.json performances')
        family = re.compile(r'"family": "[a-z_]+"').search(body, key.end())
        tail = body[family.end():]
        tail = re.sub(r'^(, "(?:cause|tag|intensity)": (?:"[^"]*"|\d+))+', '', tail)
        added = ''.join(f', {json.dumps(k)}: {json.dumps(row[k], ensure_ascii=False)}' for k in ENTRY_KEYS if k in row)
        body = body[:family.end()] + added + tail
    return head + body


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('classes', help='The classification JSON.')
    ap.add_argument('--dry-run', action='store_true', help='Merge and check in memory; write nothing.')
    args = ap.parse_args(argv)
    doc = read(args.classes)
    registry = merge_faces(doc.get('faces', {}), read(REGISTRY))
    tiers = merge_clips(doc.get('clips', {}), TIERS.read_text(encoding='utf-8'))
    moments = merge_entries(doc.get('entries', {}), MOMENTS.read_text(encoding='utf-8'))
    # The merged text must still be the same data plus the new fields (no stray edit).
    for name, text, rows, path in (('clips', tiers, doc.get('clips', {}), ('clips',)),
                                   ('entries', moments, doc.get('entries', {}), ('performances',))):
        parsed = json.loads(text)
        for key in path:
            parsed = parsed[key]
        for ident, row in rows.items():
            for k, v in row.items():
                if k != 'note' and parsed[ident].get(k) != v:
                    raise ValueError(f'{name} {ident}: {k} did not merge')
    print(f'merged {len(doc.get("faces", {}))} faces, {len(doc.get("clips", {}))} clips, {len(doc.get("entries", {}))} entries')
    if args.dry_run:
        return 0
    REGISTRY.write_text(json.dumps(registry, ensure_ascii=False, indent=2)+'\n', encoding='utf-8', newline='\n')
    TIERS.write_text(tiers, encoding='utf-8', newline='\n')
    MOMENTS.write_text(moments, encoding='utf-8', newline='\n')
    import check_presentation
    return check_presentation.main(['--shrink-classes'])


if __name__ == '__main__':
    raise SystemExit(main())
