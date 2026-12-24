"""Print what a scene shows as a script to read: when, who, face, clip, words, and how far each body turned and went since its last row.

Usage: <py> scripts/scene_script.py <smoke log with [trace] rows>      (smoke_museum.py --script prints the same for each scene it runs)
A row stands for every change of a body's face or clip and for every line it says. Looks shorter than --blink ticks are left out.
"""
import argparse
import json
import math
import re
import sys
from pathlib import Path

SPEECH = re.compile(r'\[speech\] (\S+) #\d+ uuid=([0-9a-f-]{36}) t=(\d+) .*? line event=(\S+) .*?(?:shown|text)=(.*)$')
TRACE = '[trace] '


def rows(lines):
    """[tick, uuid, state] for every change of what a body shows, [tick, uuid, words] for every line, in order; and each body's name."""
    shown, names, out = {}, {}, []
    for line in lines:
        if TRACE in line:
            try:
                row = json.loads(line.split(TRACE, 1)[1])
            except ValueError:
                continue
            uid = row.get('u')
            if row.get('k') == 'pr' and uid:
                names[uid] = f"{row['species']}/{row['stage']}"
            if row.get('k') != 'st' or not uid:
                continue
            state = row.get('st') or {}
            now = shown.setdefault(uid, {})
            before = now.get('face'), now.get('animation')
            now.update({key: state[key] for key in ('p', 'by', 'face', 'animation') if state.get(key) is not None})
            if (now.get('face'), now.get('animation')) != before:
                out.append((row['t'], uid, dict(now), ''))
        elif match := SPEECH.search(line):
            species, uid, tick, event, words = match.groups()
            names.setdefault(uid, species)
            out.append((int(tick), uid, dict(shown.get(uid, {})), f'{words.strip()} ({event})'))
    return out, names


def table(lines, blink=5):
    changes, names = rows(lines)
    if not changes:
        return []
    start, text, last = changes[0][0], [], {}
    for index, (tick, uid, state, words) in enumerate(changes):
        following = next((t for t, other, _, said in changes[index + 1:] if other == uid and not said), None)
        if not words and following is not None and following - tick < blink:
            continue
        place, turned = state.get('p'), ''
        if place and uid in last:
            before, yaw = last[uid]
            went = math.hypot(place[0] - before[0], place[2] - before[2])
            turn = (state.get('by', yaw) - yaw + 180) % 360 - 180
            turned = f'{went:4.1f} m {turn:+5.0f} deg'
        if place:
            last[uid] = place, state.get('by', 0)
        near = [math.hypot(place[0] - p[0], place[2] - p[2]) for other, (p, _) in last.items() if other != uid] if place else []
        text.append(f'{(tick - start) / 20:7.1f} s t{tick} {names.get(uid, "?")} {uid[:4]} | {state.get("face", "?"):<16} | {state.get("animation", "?"):<16} | '
                    f'{turned:<18} | {f"{min(near):4.1f}" if near else "   -"} | {words}')
    return text


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('log', type=Path)
    parser.add_argument('--blink', type=int, default=5)
    args = parser.parse_args(argv)
    sys.stdout.reconfigure(encoding='utf-8')
    with args.log.open(encoding='utf-8', errors='replace') as lines:
        print('\n'.join(table(lines, args.blink)))


if __name__ == '__main__':
    main()
