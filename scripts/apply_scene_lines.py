"""Apply reviewed scene chapter JSON files into the dialogue authoring sources.

Validates everything before writing any file:
  - Every old line id belonging to the chapter's events must have a verdict (keep/change/replace/drop).
  - Every (species, quirk, age) profile that could speak an event must still resolve a line.
  - Every new line's variant must be a known runtime variant.
  - No new line may use a banned word from glossary.json or the dialogue red-line terms.
  - Public-repo hygiene: basis stores source ids only (no source_zh, no original text, no local paths).

New ids:
  - Species lines (speech-tiers.json): <species>[.<quirk>].<age>.sc_<event>[_<variant>]_<n>
  - Shared lines (situation.json, shared_runtime=true): sc_<event>[_<variant>]_<n>

Usage:
  python scripts/apply_scene_lines.py --check <chapter.json>...
  python scripts/apply_scene_lines.py <chapter.json>...
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEECH_TIERS = ROOT / 'art/dialogue/speech-tiers.json'
RUNTIME_LINES = ROOT / 'art/dialogue/runtime-lines.json'
SITUATION = ROOT / 'art/dialogue/corpus/situation.json'
GLOSSARY = ROOT / 'art/dialogue/voice-bank/glossary.json'

SPECIES_PROFILES = (
    ('reimu', ('',)), ('marisa', ('',)), ('alice', ('',)), ('chen', ('',)),
    ('patchouli', ('',)), ('myon', ('miyo', 'kinbao')), ('remilia', ('',)), ('flandre', ('',)),
)
ALL_SPECIES = {sp for sp, _ in SPECIES_PROFILES}
AGE_TIERS = ('baby', 'juvenile', 'young', 'adult')
VALID_VERDICTS = frozenset({'keep', 'change', 'replace', 'drop'})
IDENTITY_TAGS = frozenset({'pet', 'stray', 'wild'})
OWNER_TERMS = frozenset({'owner_bro', 'owner_sis', 'owner_master'})
BASE_VARIANTS = frozenset({
    'plain', 'timid', 'cocky', 'polite', 'warm', 'proud', 'aloof',
    'welcoming', 'insolent', 'careful',
    'hostile', 'wary', 'fond', 'wild', 'pet', 'stray',
    'owner_bro', 'owner_sis', 'owner_master',
    'hurt_bad', 'with_young', 'again', 'deibu',
    'to_human', 'to_peer', 'to_predator', 'to_kin', 'to_mother', 'to_father', 'to_mate',
    'clever', 'simple',
})
REDLINE_ZH_BANNED = ('亲亲油', '家人', '让人', '平安')
BAD_BASIS_MARKERS = ('/', '\\', ':', '.local', '.jsonl', 'voice-corpus', 'novels-zh', 'C:', 'F:')
SOURCE_ID_SPLIT = re.compile(r'\s*\+\s*|\s*,\s*')
SAFE_ID_TOKEN = re.compile(r'^[A-Za-z0-9_.#-]+$')
BANNED_GLOSSARY_SKIP = frozenset({'banned_narrate_action', 'counting_cap_rule'})


def load_banned_words(glossary_path: Path) -> list[tuple[str, str]]:
    """Return list of (word, source_id) banned words from glossary.json and hard red-line terms."""
    banned: list[tuple[str, str]] = [(w, 'redline') for w in REDLINE_ZH_BANNED]
    if glossary_path.is_file():
        doc = json.loads(glossary_path.read_text(encoding='utf-8'))
        for entry in doc.get('canonical_terms', []):
            if entry.get('category') != 'banned_drift':
                continue
            eid = entry.get('id', '')
            if eid in BANNED_GLOSSARY_SKIP:
                continue
            for raw in entry.get('raw_forms', []):
                if isinstance(raw, str) and raw.strip():
                    banned.append((raw.strip(), f'glossary:{eid}'))
    # Deduplicate preserving order
    seen = set()
    out = []
    for word, src in banned:
        if word not in seen:
            seen.add(word)
            out.append((word, src))
    return out


def load_known_variants(speech_lines: list[dict], situation_lines: list[dict],
                        runtime_lines: list[dict]) -> set[str]:
    known = set(BASE_VARIANTS)
    for row in (*speech_lines, *situation_lines, *runtime_lines):
        v = row.get('variant')
        if isinstance(v, str) and v:
            known.add(v)
    return known


def is_known_variant(variant: str | None, known: set[str]) -> bool:
    if variant is None or variant == '' or variant == 'plain':
        return True
    if variant in known:
        return True
    for prefix in IDENTITY_TAGS:
        if variant.startswith(prefix + '_') and variant[len(prefix) + 1:] in known:
            return True
    for suffix in OWNER_TERMS:
        if variant.endswith('_' + suffix):
            base = variant[:-(len(suffix) + 1)]
            if base in known:
                return True
    return False


def sanitize_basis_ids(raw: str) -> list[str]:
    """Parse source_id into safe public id tokens only; reject local paths or prose."""
    if not isinstance(raw, str) or not raw.strip():
        return []
    tokens = [t.strip() for t in SOURCE_ID_SPLIT.split(raw.strip()) if t.strip()]
    out = []
    for tok in tokens:
        if any(m in tok for m in BAD_BASIS_MARKERS):
            return []
        if not SAFE_ID_TOKEN.match(tok):
            return []
        out.append(tok)
    return out


def _lookup_species(events_idx, sp, ag, qk, ev):
    spec = events_idx.get((sp, ag, qk, ev))
    if spec:
        return spec
    if ag in ('baby', 'juvenile'):
        return events_idx.get((sp, 'young', qk, ev))
    if ag == 'young':
        return events_idx.get((sp, 'juvenile', qk, ev))
    return None


def reachable_profiles(runtime_lines: list[dict], speech_lines: list[dict],
                       situation_lines: list[dict], events: set[str]) -> dict[str, set[tuple[str, str, str]]]:
    """Return {event: set of (species, quirk, age) profiles that resolve at least one line}."""
    idx: dict[tuple[str, str, str, str], int] = defaultdict(int)
    for row in (*runtime_lines, *speech_lines):
        sp = row.get('species', '*')
        ag = row.get('age', '*')
        qk = row.get('quirk') or ''
        for ev in row.get('events') or []:
            if ev in events:
                idx[(sp, ag, qk, ev)] += 1
    for row in situation_lines:
        if not row.get('shared_runtime'):
            continue
        ev = row.get('event')
        if ev in events:
            idx[('*', '*', '', ev)] += 1

    result: dict[str, set[tuple[str, str, str]]] = {}
    for ev in events:
        shared = idx.get(('*', '*', '', ev), 0) > 0
        covered = set()
        for sp, quirks in SPECIES_PROFILES:
            for qk in quirks:
                for ag in AGE_TIERS:
                    ok = shared or bool(_lookup_species(idx, sp, ag, qk, ev))
                    if not ok and qk:
                        ok = bool(_lookup_species(idx, sp, ag, '', ev))
                    if ok:
                        covered.add((sp, qk, ag))
        result[ev] = covered
    return result


def allocate_id(prefix: str, used: set[str], counters: dict[str, int]) -> str:
    n = counters.get(prefix, 0) + 1
    while f'{prefix}_{n}' in used:
        n += 1
    counters[prefix] = n
    ident = f'{prefix}_{n}'
    used.add(ident)
    return ident


def _splice_situation_text(raw_text: str, drop_line_ids: set[str],
                           add_events: list[dict], add_lines: list[dict]) -> str:
    """Edit art/dialogue/corpus/situation.json in place without reformatting untouched lines."""
    lines = raw_text.splitlines(keepends=True)
    nl = '\r\n' if '\r\n' in raw_text else '\n'

    # Find section spans for "events": [ ... ] and "lines": [ ... ]
    def find_array_bounds(key: str) -> tuple[int, int]:
        start = -1
        depth = 0
        for i, ln in enumerate(lines):
            if start < 0:
                if ln.lstrip().startswith(f'"{key}": ['):
                    start = i
                    depth = ln.count('[') - ln.count(']')
            else:
                depth += ln.count('[') - ln.count(']')
                if depth == 0:
                    return start, i
        raise ValueError(f'Could not find top-level "{key}" array in situation.json')

    # Drop lines by id inside "lines"
    if drop_line_ids:
        ls, le = find_array_bounds('lines')
        kept = []
        for i in range(ls + 1, le):
            ln = lines[i]
            stripped = ln.strip().rstrip(',')
            if stripped.startswith('{') and stripped.endswith('}'):
                try:
                    obj = json.loads(stripped)
                except json.JSONDecodeError:
                    kept.append(ln)
                    continue
                if obj.get('id') in drop_line_ids:
                    continue
            kept.append(ln)
        # Ensure commas between remaining items are valid
        fixed = []
        for idx, ln in enumerate(kept):
            body = ln.rstrip('\r\n')
            if idx < len(kept) - 1:
                if not body.rstrip().endswith(','):
                    body = body.rstrip() + ','
            else:
                if body.rstrip().endswith(','):
                    body = body.rstrip()[:-1]
            fixed.append(body + nl)
        lines[ls + 1:le] = fixed

    def append_compact(key: str, records: list[dict]) -> None:
        if not records:
            return
        s, e = find_array_bounds(key)
        # Find last non-empty element line before closing bracket
        last_idx = e - 1
        while last_idx > s and not lines[last_idx].strip():
            last_idx -= 1
        if last_idx > s:
            body = lines[last_idx].rstrip('\r\n').rstrip()
            if not body.endswith(','):
                lines[last_idx] = body + ',' + nl
        # Match indentation of existing entries (4 spaces)
        indent = '    '
        if last_idx > s:
            m = re.match(r'^(\s*)', lines[last_idx])
            if m:
                indent = m.group(1)
        new_rows = []
        for idx, rec in enumerate(records):
            comma = ',' if idx < len(records) - 1 else ''
            encoded = json.dumps(rec, ensure_ascii=False, separators=(',', ':'))
            new_rows.append(f'{indent}{encoded}{comma}{nl}')
        lines[e:e] = new_rows

    append_compact('events', add_events)
    append_compact('lines', add_lines)
    return ''.join(lines)


def plan_and_validate(chapters: list[dict], tiers_doc: dict, runtime_doc: dict,
                      sit_doc: dict, banned: list[tuple[str, str]],
                      add_only: bool = False) -> tuple[dict, list[str]]:
    errors: list[str] = []
    speech_lines = tiers_doc.get('lines', [])
    runtime_lines = runtime_doc.get('lines', [])
    sit_events = sit_doc.get('events', [])
    sit_lines = sit_doc.get('lines', [])

    known_events = {e.get('event') for e in sit_events if e.get('event')}
    known_variants = load_known_variants(speech_lines, sit_lines, runtime_lines)

    # Index all existing lines by id (including non-runtime situation reference rows)
    existing_by_id: dict[str, tuple[str, dict]] = {}
    for row in speech_lines:
        existing_by_id[row['id']] = ('tiers', row)
    for row in runtime_lines:
        existing_by_id[row['id']] = ('runtime', row)
    for row in sit_lines:
        src_kind = 'situation' if row.get('shared_runtime') else 'situation_ref'
        existing_by_id[row['id']] = (src_kind, row)

    # Collect touched events & verdicts across all chapters
    verdicts: dict[str, str] = {}
    touched_events: set[str] = set()
    incoming_lines: list[tuple[str, dict]] = []
    chapter_titles: dict[str, str] = {}

    for ch in chapters:
        ch_name = ch.get('chapter', '<unknown>')
        chapter_titles[ch_name] = ch.get('title_zh', ch_name)
        for idx, line in enumerate(ch.get('lines', [])):
            if not isinstance(line, dict):
                errors.append(f'{ch_name}: lines[{idx}] must be an object')
                continue
            ev = line.get('event')
            if isinstance(ev, str) and ev:
                touched_events.add(ev)
            incoming_lines.append((ch_name, line))
        for old_item in ch.get('old', []):
            oid = old_item.get('id')
            v = old_item.get('verdict')
            if not isinstance(oid, str) or not oid:
                errors.append(f'{ch_name}: old[] entry missing id')
                continue
            if v not in VALID_VERDICTS:
                errors.append(f'{ch_name}: old[{oid}] invalid verdict {v!r}')
                continue
            if oid in verdicts and verdicts[oid] != v:
                errors.append(f'{ch_name}: conflicting verdict for old[{oid}]: {verdicts[oid]} vs {v}')
                continue
            verdicts[oid] = v
            if oid not in existing_by_id:
                errors.append(f'{ch_name}: old[{oid}] not found in dialogue sources')
                continue
            src, row = existing_by_id[oid]
            if src in ('situation', 'situation_ref'):
                if row.get('event'):
                    touched_events.add(row['event'])
            else:
                evs = list(row.get('events') or [])
                if len(evs) == 1:
                    touched_events.add(evs[0])

    # 1. Every old runtime line of every touched event must be judged (unless --add-only)
    if not add_only:
        unjudged = []
        for oid, (src, row) in sorted(existing_by_id.items()):
            if src == 'situation_ref':
                continue
            evs = [row.get('event')] if src == 'situation' else list(row.get('events') or [])
            if any(e in touched_events for e in evs) and oid not in verdicts:
                unjudged.append(f'{oid} ({src}, events={evs})')
        if unjudged:
            preview = ', '.join(unjudged[:10])
            more = f' (+{len(unjudged) - 10} more)' if len(unjudged) > 10 else ''
            errors.append(f'Unjudged old line(s) for touched event(s): {preview}{more}')

    # Index existing exact (event, species, age, quirk, variant, zh) tuples for duplicate skipping in --add-only mode
    existing_exact: set[tuple[str, str, str, str, str, str]] = set()
    if add_only:
        for row in (*speech_lines, *runtime_lines):
            rsp = row.get('species', '*')
            rag = row.get('age', '*')
            rqk = row.get('quirk') or ''
            rvar = row.get('variant') or ''
            rvar = '' if rvar == 'plain' else rvar
            rzh = row.get('chinese', '')
            for rev in row.get('events') or []:
                existing_exact.add((rev, rsp, rag, rqk, rvar, rzh))
        for row in sit_lines:
            if not row.get('shared_runtime'):
                continue
            rvar = row.get('variant') or ''
            rvar = '' if rvar == 'plain' else rvar
            existing_exact.add((row.get('event', ''), '*', '*', '', rvar, row.get('zh', '')))

    # Validate incoming lines
    used_ids = set(existing_by_id.keys())
    counters: dict[str, int] = {}
    new_tiers_lines: list[dict] = []
    new_sit_lines: list[dict] = []
    new_sit_events_needed: dict[str, bool] = {}  # event -> has_shared_line
    skipped_dups = 0

    for ch_name, line in incoming_lines:
        ev = line.get('event')
        sp = line.get('species')
        ag = line.get('age')
        qk = line.get('quirk') or ''
        var = line.get('variant') or ''
        zh = line.get('zh')
        ja = line.get('ja')
        en = line.get('en')
        raw_basis = line.get('source_id')

        if not all(isinstance(x, str) and x.strip() for x in (ev, sp, ag, zh, ja, en)):
            errors.append(f'{ch_name}: line missing required text field(s): event={ev!r} sp={sp!r} age={ag!r}')
            continue
        if sp != '*' and sp not in ALL_SPECIES:
            errors.append(f'{ch_name}: unknown species {sp!r} for event {ev}')
            continue
        if sp != '*' and ag not in AGE_TIERS:
            errors.append(f'{ch_name}: invalid age {ag!r} for species {sp} event {ev}')
            continue
        if qk and sp != 'myon':
            errors.append(f'{ch_name}: quirk {qk!r} only valid for myon (got species={sp!r})')
            continue
        if not is_known_variant(var, known_variants):
            errors.append(f'{ch_name}: unknown variant {var!r} for event {ev}')
            continue
        basis_ids = sanitize_basis_ids(raw_basis)
        if not basis_ids:
            errors.append(f'{ch_name}: invalid or non-public source_id {raw_basis!r} for event {ev}')
            continue
        # Banned word check on zh (and ensure no forbidden human address)
        for word, src in banned:
            if word in zh:
                errors.append(f'{ch_name}: banned word {word!r} ({src}) in zh={zh!r} (event={ev})')

        if add_only:
            dedup_key = (ev, sp, '*' if sp == '*' else ag, qk, '' if var == 'plain' else var, zh)
            if dedup_key in existing_exact:
                skipped_dups += 1
                continue
            existing_exact.add(dedup_key)

        if sp == '*':
            prefix = f'sc_{ev}' + (f'_{var}' if var else '')
            ident = allocate_id(prefix, used_ids, counters)
            rec = {
                'id': ident,
                'event': ev,
                'zh': zh,
                'ja': ja,
                'en': en,
                'basis': basis_ids,
                'status': 'ready',
                'shared_runtime': True,
            }
            if var and var != 'plain':
                rec['variant'] = var
            new_sit_lines.append(rec)
            if ev not in known_events:
                new_sit_events_needed[ev] = True
        else:
            qk_part = f'.{qk}' if qk else ''
            var_part = f'_{var}' if var and var != 'plain' else ''
            prefix = f'{sp}{qk_part}.{ag}.sc_{ev}{var_part}'
            ident = allocate_id(prefix, used_ids, counters)
            rec = {
                'id': ident,
                'species': sp,
                'age': ag,
                'events': [ev],
                'japanese': ja,
                'chinese': zh,
                'english': en,
                'origin': 'project-original',
                'basis': ' + '.join(basis_ids),
            }
            if qk:
                rec['quirk'] = qk
            if var and var != 'plain':
                rec['variant'] = var
            new_tiers_lines.append(rec)
            if ev not in known_events:
                new_sit_events_needed.setdefault(ev, False)

    # Register new events
    new_sit_events = []
    for ev, has_shared in sorted(new_sit_events_needed.items()):
        rec = {
            'id': ev,
            'event': ev,
            'zh': ev,
            'ja': ev,
            'en': ev,
            'basis': ['P'],
            'status': 'ready' if has_shared else 'rule',
        }
        if not has_shared:
            rec['axis_refs'] = ['common.welcome_take_it_easy']
        new_sit_events.append(rec)

    # Compute post-apply pools; on multi-event old lines keep untouched events intact.
    drop_ids = {oid for oid, v in verdicts.items() if v != 'keep'}

    def filter_rows(rows: list[dict]) -> tuple[list[dict], int, int]:
        kept, dropped, trimmed = [], 0, 0
        for r in rows:
            if r['id'] not in drop_ids:
                kept.append(r)
                continue
            remaining_evs = [e for e in (r.get('events') or []) if e not in touched_events]
            if remaining_evs:
                nr = dict(r)
                nr['events'] = remaining_evs
                kept.append(nr)
                trimmed += 1
            else:
                dropped += 1
        return kept, dropped, trimmed

    kept_runtime, drop_rt_cnt, trim_rt_cnt = filter_rows(runtime_lines)
    kept_tiers, drop_tiers_cnt, trim_tiers_cnt = filter_rows(speech_lines)
    # Keep non-runtime situation reference rows if removing them would leave a "ready" event empty
    sit_event_status = {e.get('event'): e.get('status') for e in sit_events if e.get('event')}
    new_sit_ev_counts = Counter(r.get('event') for r in new_sit_lines)
    kept_sit_lines = []
    dropped_sit_ids = set()
    for r in sit_lines:
        if r['id'] not in drop_ids:
            kept_sit_lines.append(r)
            continue
        if not r.get('shared_runtime') and sit_event_status.get(r.get('event')) == 'ready':
            # Only drop if another line for this event stays or is added
            ev = r.get('event')
            has_other = (new_sit_ev_counts[ev] > 0 or any(
                x['id'] != r['id'] and x.get('event') == ev and x['id'] not in drop_ids for x in sit_lines
            ))
            if not has_other:
                kept_sit_lines.append(r)
                continue
        dropped_sit_ids.add(r['id'])

    final_tiers = kept_tiers + new_tiers_lines
    final_sit_lines = kept_sit_lines + new_sit_lines

    # 2. Coverage check across every (species, quirk, age) profile
    before_cov = reachable_profiles(runtime_lines, speech_lines, sit_lines, touched_events)
    after_cov = reachable_profiles(kept_runtime, final_tiers, final_sit_lines, touched_events)
    all_profiles = {(sp, qk, ag) for sp, quirks in SPECIES_PROFILES for qk in quirks for ag in AGE_TIERS}
    for ev in sorted(touched_events):
        required = all_profiles if ev not in known_events else before_cov[ev]
        missing = sorted(required - after_cov[ev])
        if missing:
            sample = ', '.join(f'{sp}{("." + qk) if qk else ""}.{ag}' for sp, qk, ag in missing[:8])
            more = f' (+{len(missing) - 8} more)' if len(missing) > 8 else ''
            errors.append(f'Event {ev!r} loses coverage for {len(missing)} profile(s): {sample}{more}')

    plan = {
        'chapters': list(chapter_titles.keys()),
        'touched_events': sorted(touched_events),
        'verdict_counts': dict(Counter(verdicts.values())),
        'drop_ids': drop_ids,
        'dropped_sit_ids': dropped_sit_ids,
        'drop_runtime_count': drop_rt_cnt,
        'trim_runtime_count': trim_rt_cnt,
        'drop_tiers_count': drop_tiers_cnt,
        'trim_tiers_count': trim_tiers_cnt,
        'drop_situation_count': len(dropped_sit_ids),
        'kept_runtime': kept_runtime,
        'final_tiers': final_tiers,
        'new_tiers_lines': new_tiers_lines,
        'new_sit_lines': new_sit_lines,
        'new_sit_events': new_sit_events,
        'skipped_dups': skipped_dups,
    }
    return plan, errors


def apply_plan(plan: dict, tiers_path: Path, runtime_path: Path, sit_path: Path,
               tiers_doc: dict, runtime_doc: dict) -> None:
    if plan['drop_tiers_count'] or plan['trim_tiers_count'] or plan['new_tiers_lines']:
        new_tiers = dict(tiers_doc)
        new_tiers['lines'] = plan['final_tiers']
        tiers_path.write_text(json.dumps(new_tiers, ensure_ascii=False, indent=2) + '\n',
                              encoding='utf-8', newline='\n')
    if plan['drop_runtime_count'] or plan['trim_runtime_count']:
        new_runtime = dict(runtime_doc)
        new_runtime['lines'] = plan['kept_runtime']
        runtime_path.write_text(json.dumps(new_runtime, ensure_ascii=False, indent=2) + '\n',
                                encoding='utf-8', newline='\n')
    if plan['drop_situation_count'] or plan['new_sit_events'] or plan['new_sit_lines']:
        raw = sit_path.read_text(encoding='utf-8')
        updated = _splice_situation_text(
            raw,
            plan['dropped_sit_ids'],
            plan['new_sit_events'],
            plan['new_sit_lines'],
        )
        # Sanity parse before writing
        json.loads(updated)
        sit_path.write_text(updated, encoding='utf-8', newline='\n')


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('chapters', nargs='+', type=Path, help='Chapter JSON file(s) to apply')
    parser.add_argument('--check', action='store_true', help='Validate and report without modifying any file')
    parser.add_argument('--add-only', action='store_true', help='Allow unjudged existing lines and skip exact duplicates')
    parser.add_argument('--tiers', type=Path, default=SPEECH_TIERS)
    parser.add_argument('--runtime', type=Path, default=RUNTIME_LINES)
    parser.add_argument('--situation', type=Path, default=SITUATION)
    parser.add_argument('--glossary', type=Path, default=GLOSSARY)
    args = parser.parse_args(argv)

    chapters = []
    for path in args.chapters:
        try:
            chapters.append(json.loads(path.read_text(encoding='utf-8')))
        except (OSError, json.JSONDecodeError) as exc:
            print(f'ERROR reading {path}: {exc}', file=sys.stderr)
            return 1

    tiers_doc = json.loads(args.tiers.read_text(encoding='utf-8'))
    runtime_doc = json.loads(args.runtime.read_text(encoding='utf-8'))
    sit_doc = json.loads(args.situation.read_text(encoding='utf-8'))
    banned = load_banned_words(args.glossary)

    plan, errors = plan_and_validate(chapters, tiers_doc, runtime_doc, sit_doc, banned, add_only=args.add_only)
    if errors:
        for err in errors:
            print(f'REFUSE: {err}', file=sys.stderr)
        print(f'REFUSED ({len(errors)} error(s)); no files modified.', file=sys.stderr)
        return 1

    action = 'CHECK OK' if args.check else 'APPLIED'
    print(
        f'{action}: chapters={plan["chapters"]} events={len(plan["touched_events"])} '
        f'added_tiers={len(plan["new_tiers_lines"])} added_shared={len(plan["new_sit_lines"])} '
        f'new_events={len(plan["new_sit_events"])} skipped_dups={plan["skipped_dups"]} '
        f'dropped={len(plan["drop_ids"])} '
        f'(tiers={plan["drop_tiers_count"]}, runtime={plan["drop_runtime_count"]}, sit={plan["drop_situation_count"]}) '
        f'verdicts={plan["verdict_counts"]}'
    )
    if not args.check:
        apply_plan(plan, args.tiers, args.runtime, args.situation, tiers_doc, runtime_doc)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
