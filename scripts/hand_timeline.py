#!/usr/bin/env python
"""What a body in the hand shows, tick by tick, beside what it showed in the original the user passed; nothing may be lost unnoticed.

Usage:
    <py> scripts/hand_timeline.py <smoke log> [<smoke log> ...]                          compare with the recorded original
    <py> scripts/hand_timeline.py <smoke log> ... --against <original log> ...           compare two sets of runs
    <py> scripts/hand_timeline.py <original log> ... --record                            write the original (scripts/fixtures/hand-timeline.json.gz)

Reads the dense [trace] rows and the event lines of `smoke_museum.py` logs (`<scene>-<run>.log`). A hold is cut into phases: `held`,
`squeeze 1`, `eased 1`, `squeeze 2` ..., `down` (put down, AFTER ticks; `set down` when nothing squeezed it: it is free and idles by chance,
so that phase is printed and not judged). Each phase lists faces with the mark beside them, clips, lines and
what comes out of the body, with the tick they begin at and how long they last. The user knows the original by heart, so these differences
alone are allowed (his words of 12-31 and 01-01); any other is printed as FAULT and makes the exit code 1:
    a  a leak never changes the face        c  no angry face while a hand hurts it, the pain face around it goes on
    d  the struggle's shut mouth may open   e  after putting down it runs, trembles or cries
It eats nothing in a hand that squeezes it (01-01, 「为什么被捏着还能进食 移除」): the original is recorded with just that taken out.
The client alone draws the pause of the struggle (`teary_pant`, YukkuriRenderer) over the struggle's faces, so it is not in the rows.
"""
import argparse
from collections import Counter, defaultdict
import difflib
import gzip
import json
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / 'scripts/fixtures/hand-timeline.json.gz'
FACES = json.loads((ROOT / 'standards/yukkuri-library/expressions/registry.json').read_text(encoding='utf-8'))['faces']
# How long after it was put down a body is still followed; how far a beat may move and still be the same beat; shorter looks are blinks.
AFTER, DRIFT, BLINK = 100, 12, 6
# A face is held at least this long before the next one (holds.json `min`), so what a leak's answer delays is the leak's doing too.
FLOOR = 10
LEAK_FACES = {'leak_startle', 'leak_flow'}
EATING = {'eat', 'braid_eat', 'braid_eat_bin', 'boat_eat', 'meal_content'}
STRUGGLE_OPENS = ('squeezed_frown', 'squeezed_sob')
TRACE = '[trace] '
EVENT = re.compile(r'\[(interaction|leak|needs|body|speech)\] \S+ #\d+ uuid=([0-9a-f-]{36}) t=(\d+) .*?pos=\S+ \S+ \S+ (.*)$')
HAPPENS = (('operation started', re.compile(r'operation started;.*\bpose=(\w+)')), ('squeeze', re.compile(r'squeeze (started|eased);')),
           ('ended', re.compile(r'(operation ended);')), ('comes out', re.compile(r'(squeeze vomit|squeeze tear|squeeze bruise);')),
           ('leak', re.compile(r'(result=flow|puddle placed|self_reaction)')), ('line', re.compile(r'line event=(\S+)')))


def family(face):
    return FACES.get(face, {}).get('family') or ''


def angry(face):
    """As HeldPain#defiant: the eyes a blow shuts are filed with the anger faces and are none."""
    return family(face) == 'anger' and face != 'impact'


def read(lines):
    """{uuid: {'name': ..., 'events': [(t, kind, id)], 'face': [(t, id, source)], 'clip': [(t, id)]}} of every body in the log."""
    bodies = defaultdict(lambda: dict(name='', events=[], face=[], clip=[]))
    sources = {}
    for line in lines:
        if TRACE in line:
            if '"k":"st"' not in line and '"k":"fs"' not in line and '"k":"pr"' not in line:
                continue
            row = json.loads(line.split(TRACE, 1)[1])
            uid = row.get('u')
            if not uid:
                continue
            if row['k'] == 'pr':
                bodies[uid]['name'] = f"{row['species']}/{row['stage']}"
            elif row['k'] == 'fs':
                sources[uid] = f"{row.get('from', '')}:{row.get('id', '')}"
                if bodies[uid]['face'] and bodies[uid]['face'][-1][0] == row['t']:
                    bodies[uid]['face'][-1] = (*bodies[uid]['face'][-1][:2], sources[uid])
            else:
                state = row.get('st') or {}
                for kind, *shown in (('face', state.get('face'), sources.get(uid, '')), ('clip', state.get('animation'))):
                    if shown[0] and (not bodies[uid][kind] or bodies[uid][kind][-1][1:] != tuple(shown)):
                        bodies[uid][kind].append((row['t'], *shown))
        elif match := EVENT.search(line):
            _, uid, tick, text = match.groups()
            for kind, pattern in HAPPENS:
                if found := pattern.search(text):
                    bodies[uid]['events'].append((int(tick), kind, found[1]))
                    break
    return bodies


def holds(body):
    """[[(phase, begin, end)]] of every hold; ticks of the log."""
    out, now, squeezes = [], None, 0
    for tick, kind, what in body['events']:
        if kind == 'operation started' and what in ('LIFT', 'GRIP') and now is None:
            squeezes = int(what == 'GRIP')
            now = [['squeeze 1' if squeezes else 'held', tick, None]]
        elif now and kind == 'squeeze':
            if what == 'eased' and not squeezes:
                continue
            now[-1][2] = tick
            squeezes += what == 'started'
            now.append([f"{'squeeze' if what == 'started' else 'eased'} {squeezes}", tick, None])
        elif now and kind == 'ended':
            now[-1][2] = tick
            now.append(['down' if squeezes else 'set down', tick, tick + AFTER])
            out.append([tuple(phase) for phase in now])
            now = None
    return out


def segments(changes, begin, end):
    """(offset, length, id, *more) of what stood between two ticks, from the changes of it."""
    out = []
    for index, (tick, *what) in enumerate(changes):
        until = changes[index + 1][0] if index + 1 < len(changes) else end
        first, last = max(tick, begin), min(until, end)
        if last <= first:
            continue
        if out and out[-1][2] == what[0]:
            out[-1] = (out[-1][0], last - begin - out[-1][0], *out[-1][2:])
        else:
            out.append((first - begin, last - first, *what))
    return out


def timeline(lines):
    """{'<uuid> <hold>': {'name', 'phases': [{'phase', 'ticks', 'face', 'clip', 'event'}]}}"""
    out = {}
    for uid, body in read(lines).items():
        # The face and the clip that come with a body's answer to its leak are the leak's.
        answers = {t for t, kind, what in body['events'] if kind == 'leak' and what == 'self_reaction'}
        body['face'] = [(t, face, 'leak:answer' if t in answers else source) for t, face, source in body['face']]
        for before, short, late in zip(body['face'], body['face'][1:], body['face'][2:]):
            if before[2] == 'leak:answer' and late[0] - short[0] < FLOOR:
                body['face'][body['face'].index(late)] = (*late[:2], 'leak:wake')
        body['clip'] = [(t, clip, 'leak:answer' if t in answers else '') for t, clip in body['clip']]
        for number, phases in enumerate(holds(body), 1):
            out[f'{uid} {number}'] = dict(name=body['name'], phases=[dict(
                phase=phase, ticks=end - begin,
                face=[list(row) for row in segments(body['face'], begin, end)],
                clip=[list(row) for row in segments(body['clip'], begin, end)],
                event=[[t - begin, 0, f'{kind}: {what}'] for t, kind, what in body['events']
                       if begin <= t < end and kind in ('comes out', 'leak', 'line')]) for phase, begin, end in phases])
    return out


def at(rows, tick):
    return next((row for row in rows if row[0] <= tick < row[0] + row[1]), None)


def allowed(phase, old, source, new):
    """The letter of the user's exception that lets ``new`` stand where the original showed ``old``, or ''."""
    if old in LEAK_FACES or source.startswith('leak'):
        return 'a'
    if phase == 'down':
        return 'e'
    if phase == 'set down':
        return '-'
    if angry(old) and family(new) in ('sad', 'fear'):
        return 'c'
    if phase.startswith(('squeeze', 'eased')) and (old, new) == STRUGGLE_OPENS:
        return 'd'
    return ''


def compare_phase(old, new):
    """{(old face, new face, letter or '?'): ticks} over a phase of one run of each; a beat that only moved is no difference."""
    out = Counter()
    ticks = min(old['ticks'], new['ticks'])
    for tick in range(ticks):
        was, now = at(old['face'], tick), at(new['face'], tick)
        if was is None or now is None or was[2] == now[2]:
            continue
        near = {row[2] for row in new['face'] if row[0] < tick + DRIFT and row[0] + row[1] > tick - DRIFT}
        letter = allowed(old['phase'], was[2], was[3], now[2])
        if letter:
            out[was[2], now[2], letter] += 1
        elif was[2] not in near and was[1] >= BLINK:
            out[was[2], now[2], '?'] += 1
    return out


def shown(runs, key, index, kind='face'):
    """{id: ticks (faces, clips) or times (events)} of one phase in each run that has it."""
    return [Counter({name: sum(row[1] or 1 for row in run[key]['phases'][index][kind] if row[2] == name)
                     for name in {row[2] for row in run[key]['phases'][index][kind]}})
            for run in runs if key in run and index < len(run[key]['phases'])]


def lost(originals, runs):
    """
    What the original always showed in a phase and these runs do not, as [(body, phase, kind, id, ticks then, ticks now)]. Chance moves words and wounds from
    run to run, so a thing counts as lost when every original run had it and what is seen now is less than half of the least seen then.
    """
    out = []
    for key in originals[0]:
        for index, phase in enumerate(originals[0][key]['phases']):
            if phase['phase'].endswith('down'):
                continue
            for kind in ('face', 'clip'):
                then, now = shown(originals, key, index, kind), shown(runs, key, index, kind)
                if not then or not now:
                    continue
                seen = [Counter() for _ in now]
                sources = {}
                for run in originals:
                    if key in run and index < len(run[key]['phases']):
                        for row in run[key]['phases'][index][kind]:
                            if sources.get(row[2], 'leak').startswith('leak'):
                                sources[row[2]] = row[3]
                for name in set.intersection(*(set(one) for one in then)):
                    least = min(one[name] for one in then)
                    if least < BLINK:
                        continue
                    if sources[name].startswith('leak'):
                        continue
                    for total, one in zip(seen, now):  # what an allowed difference has put in its place stands for it
                        total[name] = one[name] + (sum(ticks for other, ticks in one.items() if allowed(phase['phase'], name, sources[name], other))
                                                   if kind == 'face' else 0)
                    most = max(one[name] for one in seen)
                    if most < least / 2:
                        out.append((originals[0][key]['name'], phase['phase'], kind, name, least, most))
    return out


def angered(runs):
    """Angry faces shown in a hand that has squeezed the body: [(body, phase, face, tick, ticks)]"""
    return [(hold['name'], phase['phase'], row[2], row[0], row[1]) for run in runs for hold in run.values()
            for phase in hold['phases'] if phase['phase'].startswith(('squeeze', 'eased')) for row in phase['face'] if angry(row[2])]


def fed(runs):
    """Meals in a hand that has squeezed the body: [(body, phase, clip, tick, ticks)]"""
    return [(hold['name'], phase['phase'], row[2], row[0], row[1]) for run in runs for hold in run.values()
            for phase in hold['phases'] if phase['phase'].startswith(('squeeze', 'eased')) for row in phase['clip'] if row[2] in EATING]


def words(row, kind):
    if row is None:
        return ''
    mark = FACES.get(row[2], {}).get('mark', '') if kind == 'face' else ''
    return f"{row[0]:4d} {'+' + str(row[1]) if row[1] else '':>5} {row[2]}{' [' + mark + ']' if mark else ''}"


def side_by_side(old, new):
    """The two phases as rows of text, the same things on the same row."""
    rows = []
    for kind in ('face', 'clip', 'event'):
        a, b = old[kind], new[kind]
        for tag, i1, i2, j1, j2 in difflib.SequenceMatcher(None, [r[2] for r in a], [r[2] for r in b], autojunk=False).get_opcodes():
            left, right = a[i1:i2], b[j1:j2]
            for n in range(max(len(left), len(right))):
                l, r = left[n] if n < len(left) else None, right[n] if n < len(right) else None
                rows.append(f"  {kind:5} {words(l, kind):46} | {words(r, kind):46} {'' if tag == 'equal' else '<>'}")
    return rows


def report(originals, runs, out=print):
    """Prints both time lines of the first pair of runs, then every difference over all of them; the number of faults."""
    faults = 0
    pairs = Counter()
    for old_run, new_run in zip(originals, runs):
        for key in old_run:
            if key not in new_run:
                out(f'{key}: never held and squeezed in the new run')
                faults += 1
                continue
            for old, new in zip(old_run[key]['phases'], new_run[key]['phases']):
                if old_run is originals[0]:
                    out(f"\n{old_run[key]['name']} {key[:8]} {old['phase']} ({old['ticks']} | {new['ticks']} ticks)      original | now")
                    for row in side_by_side(old, new):
                        out(row)
                for what, ticks in compare_phase(old, new).items():
                    pairs[(old_run[key]['name'], old['phase'], *what)] += ticks
    out('\nFaces that differ at the same tick (body, phase, original -> now, ticks over all runs, exception; ? is judged over all runs below):')
    for (name, phase, was, now, letter), ticks in sorted(pairs.items()):
        out(f'  {name:16} {phase:10} {was:20} -> {now:20} {ticks:5}  {letter}')
    gone = lost(originals, runs)
    for name, phase, kind, what, then, now in gone:
        out(f'FAULT {name} {phase}: the {kind} {what} was there for {then} ticks, now {now}')
    for name, phase, face, tick, ticks in (anger := angered(runs)):
        out(f'FAULT {name} {phase}: angry face {face} at {tick} for {ticks} ticks')
    for name, phase, clip, tick, ticks in (meals := fed(runs)):
        out(f'FAULT {name} {phase}: it eats ({clip}) at {tick} for {ticks} ticks')
    return faults + len(gone) + len(anger) + len(meals)


def scene_of(log):
    return re.sub(r'-\d+$', '', Path(log).stem)


def load(logs):
    """{scene: [timeline of each run]}"""
    out = defaultdict(list)
    for log in logs:
        with open(log, encoding='utf-8', errors='replace') as lines:
            out[scene_of(log)].append(timeline(lines))
    return out


def recorded():
    with gzip.open(FIXTURE, 'rt', encoding='utf-8') as source:
        return json.load(source)


def verify(scene, window, trace):
    """For a scene's smoke: the first thing the original showed in the hand that this run lacks, or None."""
    run = [timeline([*window.splitlines(), *trace])]
    for name, phase, kind, what, then, now in lost(recorded()[scene], run):
        return f'{name} {phase}: the {kind} {what} the original shows for {then} ticks is shown for {now} (scripts/hand_timeline.py)'
    for name, phase, face, tick, _ in angered(run):
        return f'{name} {phase}: angry face {face} in the hand that hurts it, tick {tick}'
    for name, phase, clip, tick, _ in fed(run):
        return f'{name} {phase}: it eats ({clip}) in the hand that squeezes it, tick {tick}'
    return None


def main():
    sys.stdout.reconfigure(encoding='utf-8')
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('logs', nargs='+', type=Path)
    parser.add_argument('--against', nargs='+', type=Path)
    parser.add_argument('--record', action='store_true')
    args = parser.parse_args()
    runs = load(args.logs)
    if args.record:
        FIXTURE.write_bytes(gzip.compress(json.dumps(runs, separators=(',', ':'), sort_keys=True).encode(), mtime=0))
        print(f'{FIXTURE}: ' + ', '.join(f'{scene} x{len(found)}' for scene, found in sorted(runs.items())))
        return 0
    originals = load(args.against) if args.against else recorded()
    faults = 0
    for scene in runs:
        print(f'\n===== {scene}: {len(originals[scene])} original run(s), {len(runs[scene])} now')
        faults += report(originals[scene], runs[scene])
    print(f'\n{faults} fault(s)')
    return 1 if faults else 0


if __name__ == '__main__':
    raise SystemExit(main())
