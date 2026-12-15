#!/usr/bin/env python
"""The known-issue ledger of the smoke runs: ``scripts/smoke_known.json`` records, for each pre-existing smoke
failure, the scene, a regex for the failure line and the docs/TODO item that owns it. A smoke run labels a
failing scene KNOWN(<id>) when every one of its failure lines matches a signature the ledger holds for that
scene, and NEW otherwise, so a pre-existing failure needs no control run on main to be recognised. FLAKY and MAIN-FLAKY
(smoke_tiers/smoke_flakes) are decided before this ledger is asked."""
import json
import re
from pathlib import Path

LEDGER = Path(__file__).with_name('smoke_known.json')


def issues(path=LEDGER):
    """The ledger's entries in file order (one per known issue; an entry without a scene is a ledger-only
    record of a problem smoke cannot fail on)."""
    data = json.loads(Path(path).read_text(encoding='utf-8'))
    for entry in data['issues']:
        if entry.get('signature'):
            re.compile(entry['signature'])
        elif entry.get('scene') is not None and not entry.get('check'):
            raise ValueError(f'Known issue {entry.get("id")} needs a signature or a check')
    return data['issues']


def label(ledger, scene, failures):
    """(label, known ids, unmatched (reason, text)) of one failing scene: KNOWN only when every failure line
    matches a signature this ledger holds for this scene; the rest is NEW."""
    entries = [entry for entry in ledger if entry.get('scene') == scene and not entry.get('check')]
    known, unmatched = [], []
    for reason, text in failures:
        hits = [entry['id'] for entry in entries if re.search(entry['signature'], text)]
        known.extend(hit for hit in hits if hit not in known)
        if not hits:
            unmatched.append((reason, text))
    return ('NEW' if unmatched else 'KNOWN'), known, unmatched


def fixed(ledger, scene, passed, checks):
    """Ids of this scene's known issues that did not reproduce in the invocation: a passing scene for entries
    judged by the scene's failure lines, a check that no longer fails for report-only entries."""
    out = []
    for entry in ledger:
        if entry.get('scene') != scene:
            continue
        if entry.get('check'):
            if checks.get(entry['check']) == 'pass':
                out.append(entry['id'])
        elif passed:
            out.append(entry['id'])
    return out


def exit_code(rows, strict=False):
    """Non-zero only for a scene labelled NEW, or under --strict for any scene that still fails (KNOWN, MAIN-FLAKY, NEW);
    KNOWN and MAIN-FLAKY failures keep the gate open, and a FLAKY scene (two passes after a PATH failure) never closes it.
    ``rows`` are the scene rows of ``smoke_museum.tally``."""
    labels = [row['label'] for row in rows]
    return 1 if any(label == 'NEW' or strict and label not in ('', 'FLAKY') for label in labels) else 0


def counts(table):
    """(known, new) failing scenes of a result table, by the labels tally wrote."""
    return (sum(row['label'].startswith('KNOWN') for row in table.values()),
            sum(row['label'] == 'NEW' for row in table.values()))


def counts_flaky(table):
    """(flaky, main-flaky) scenes of a result table: the non-blocking labels of the two-tier run."""
    return (sum(row['label'] == 'FLAKY' for row in table.values()),
            sum(row['label'].startswith('MAIN-FLAKY') for row in table.values()))


def baseline_note(row, reasons, checker=None):
    """The main-baseline suffix of a NEW label: the cached pass count and whether main failed the same way.
    A row counted by another fate checker is not compared (``unknown``): its gating contract was different."""
    if row is None:
        return None
    if checker is not None and row['checker'] != checker:
        return f'main baseline: {row["passed"]}/{row["runs"]}, same signature: unknown'
    same = bool(reasons) and all(reason in row['reasons'] for reason in reasons)
    return f'main baseline: {row["passed"]}/{row["runs"]}, same signature: {"yes" if same else "no"}'


def baseline_report(row, scene, commit):
    """Lines describing the cached main baseline of one scene (a lookup, never a run)."""
    if row is None:
        return [f'No cached main baseline for {scene} at {commit[:9]}']
    lines = [f'{scene} on main {commit[:9]}: {row["passed"]}/{row["runs"]} passed '
             f'(fate checker {row["checker"]}, updated {row["updated"]})']
    lines += [f'  {reason} ({count})' for reason, count in sorted(row['reasons'].items(), key=lambda item: -item[1])]
    return lines + ([] if row['reasons'] else ['  no recorded failure'])
