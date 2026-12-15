#!/usr/bin/env python
"""The two tiers of a smoke run and what they decide.

FLOOR is the set of checks that gate every run whatever the scene says: an undeclared death, drowning, suffocation,
starvation or one refusal repeated 400 times (``smoke_checks.fates``), an empty log, and the calibrated ``ORPHAN`` and
``SPAWN`` checks (``smoke_museum.GATING_CHECKS``). PATH is the scene's own expectation: ``expect``, ``forbid``,
``verify``, ordered ``end`` paths and any extra ``gating_checks`` the scene asks for. A run records which tier failed.

A scene that fails PATH only is rerun with a new seed until it has two passes or two failures (at most three runs). Two
passes make it FLAKY (non-blocking); a FLOOR failure is never rerun and never excused as flaky. A scene still failing PATH
after the rerun is MAIN-FLAKY when the flake ledger shows main failing the same way, else KNOWN or NEW as before. The
pure decisions live here so the runner, the Colab ingest and the unit tests share one copy."""
import smoke_known

FLOOR, PATH = 'FLOOR', 'PATH'
MAX_RUNS = 3
PASSES_TO_CLEAR = 2
FAILURES_TO_FAIL = 2
FLOOR_CHECKS = frozenset({'ORPHAN', 'SPAWN'})


def classify_reason(reason):
    """The tier of a failure reason key, for runs recorded before the tier was stored with the failure."""
    return FLOOR if reason.startswith('fate ') or reason == 'empty log' or reason in FLOOR_CHECKS else PATH


def run_tier(run):
    """'' for a passing run, FLOOR when any failure of it is a floor failure, else PATH."""
    if run['passed']:
        return ''
    if 'failures' in run:
        tiers = {tier for _, _, tier in run['failures']}
    else:
        tiers = {classify_reason(reason) for reason in run['reasons']}
    return FLOOR if FLOOR in tiers else PATH


def needs_rerun(tiers):
    """Whether a scene whose runs so far ended in ``tiers`` ('' pass, PATH, FLOOR) wants one more run: only a PATH failure
    is retried, and only until two passes or two failures, at most three runs."""
    if FLOOR in tiers or PATH not in tiers or len(tiers) >= MAX_RUNS:
        return False
    return tiers.count('') < PASSES_TO_CLEAR and tiers.count(PATH) < FAILURES_TO_FAIL


def pending_reruns(results, scenes):
    """The scenes (of ``scenes``, in order; each has an ``id``) that want another run after the runs in ``results``."""
    outcomes = {}
    for run in results:
        outcomes.setdefault(run['scene'], []).append(run_tier(run))
    return [scene for scene in scenes if needs_rerun(outcomes.get(scene.id, []))]


def verdict(tiers, rerun=True):
    """PASS, FLAKY, PATH or FLOOR for a scene's runs. Without automatic reruns (a --repeat measurement) every failure
    counts, so only a clean series passes."""
    if FLOOR in tiers:
        return FLOOR
    if PATH not in tiers:
        return 'PASS'
    if rerun and tiers.count('') >= PASSES_TO_CLEAR:
        return 'FLAKY'
    return PATH


def failures_of(runs, tier):
    """Distinct (reason, text) failures of the failing runs; FLOOR looks only at the runs that failed the floor."""
    out = []
    for run in runs:
        if run['passed'] or (tier == FLOOR and run_tier(run) != FLOOR):
            continue
        for reason, text, _ in run.get('failures', [(r, t, classify_reason(r)) for r, t in zip(run['reasons'], run['problems'])]):
            if (reason, text) not in out:
                out.append((reason, text))
    return out


def judge(scene, runs, ledger, rerun=True, main_lookup=None):
    """The scene's final verdict dict: ``tier`` (PASS/FLAKY/PATH/FLOOR), ``label`` ('', FLAKY, MAIN-FLAKY(p/n), KNOWN or
    NEW), ``known`` ids, ``unmatched`` (reason, text) failures no ledger entry covers and ``failures`` (every one).
    ``main_lookup(scene, reasons)`` answers (passed, runs) when main fails these reasons often enough to excuse a PATH
    failure, else None; it is never asked for a FLOOR failure."""
    tiers = [run_tier(run) for run in runs]
    tier = verdict(tiers, rerun)
    out = dict(tier=tier, label='', known=[], unmatched=[], failures=[], flaky=[])
    if tier == 'PASS':
        return out
    if tier == 'FLAKY':
        out.update(label='FLAKY', flaky=failures_of(runs, PATH))
        return out
    failures = failures_of(runs, tier)
    out['failures'] = failures
    if tier == PATH and main_lookup is not None:
        main = main_lookup(scene, [reason for reason, _ in failures])
        if main is not None:
            out['label'] = f'MAIN-FLAKY({main[0]}/{main[1]})'
            return out
    out['label'], out['known'], out['unmatched'] = smoke_known.label(ledger or [], scene, failures)
    return out


def shorten(text, limit=80):
    return text if len(text) <= limit else text[:limit - 3] + '...'


def verdict_lines(table, baselines=None, checker=None):
    """The labelled line of every scene that failed a run, after reruns: FLAKY and MAIN-FLAKY say loudly that they do not
    block, KNOWN names its ledger entries, NEW (the only blocking label) the first failure no entry covers and the
    cached main baseline when one exists. ``table`` is ``smoke_museum.tally``'s."""
    lines = []
    for sid, row in table.items():
        label = row['label']
        if not label:
            continue
        passed = f'{row["passed"]}/{row["runs"]} passed'
        if label == 'FLAKY':
            reasons = '; '.join(shorten(text, 120) for _, text in row.get('flaky', [])[:3])
            lines.append(f'FLAKY {sid}: {passed} after an automatic rerun, not blocking; the failing run showed: {reasons}')
        elif label.startswith('MAIN-FLAKY'):
            reasons = '; '.join(shorten(text, 120) for _, text in row['failures'][:3])
            lines.append(f'{label} {sid}: {passed}; main fails this scene the same way (main passed {label[11:-1]} runs in '
                         f'7 days), so this is main\'s own flake floor and does not block; it needs a flake package, not a '
                         f'fix here. Failing: {reasons}')
        elif label.startswith('KNOWN'):
            lines.append(f'{label} {sid}: {passed}')
        else:
            unmatched = row['unmatched']
            note = smoke_known.baseline_note((baselines or {}).get(sid), [reason for reason, _ in unmatched], checker)
            more = f' (+{len(unmatched) - 1} more)' if len(unmatched) > 1 else ''
            lines.append(f'NEW {sid}: {row["tier"]} failed, {passed}' + (f'; {note}' if note else '') +
                         f'; new: {shorten(unmatched[0][1])}{more}')
    return lines
