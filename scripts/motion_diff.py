"""Exact per-clip diff of the exported motion data between two revisions.

Compares every (form, clip, bone, channel) track value and key timing, so a
pipeline refactor can prove "looks unchanged" without rendering. Exit 1 on any
difference above ``--eps``.
"""
import argparse
import json
import subprocess
import sys
import time
from pathlib import Path

MOTION = 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json'
DEFAULT_EPS = 1e-7


def repository_root():
    return Path(subprocess.run(['git', 'rev-parse', '--show-toplevel'], capture_output=True, text=True,
                               check=True).stdout.strip())


def load_revision(root, rev):
    """Load the exported motion JSON once: worktree file, or a blob streamed out of git."""
    if rev == 'worktree':
        return json.loads((root/MOTION).read_text(encoding='utf-8'))
    process = subprocess.Popen(['git', '-C', str(root), 'show', f'{rev}:{MOTION}'],
                               stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    try:
        return json.load(process.stdout)
    except json.JSONDecodeError as error:
        process.wait()
        detail = process.stderr.read().decode('utf-8', 'replace').strip()
        raise ValueError(f'cannot read {MOTION} at {rev}: {detail or error}')
    finally:
        process.stdout.close()
        process.wait()


def names(values):
    out = []
    for value in values:
        out.extend(name.strip() for name in value.split(',') if name.strip())
    return out


def tracks(clip, bones):
    # Clips.Track samples in list order, so a repeated (bone, channel) is last-wins at runtime.
    return {(bones[track['bone']], track['channel']): track['keys'] for track in clip['tracks']}


def gap(x, y):
    """|x-y|; NaN on either side counts as an infinite gap unless both are NaN."""
    if x != x or y != y:
        return 0.0 if x != x and y != y else float('inf')
    return abs(x - y)


def same(a, b, eps):
    """Deep equality of non-track clip data (floats within eps, NaN-aware)."""
    if isinstance(a, bool) or isinstance(b, bool) or not isinstance(a, (int, float)) or not isinstance(b, (int, float)):
        if isinstance(a, dict) and isinstance(b, dict):
            return a.keys() == b.keys() and all(same(a[k], b[k], eps) for k in a)
        if isinstance(a, list) and isinstance(b, list):
            return len(a) == len(b) and all(same(x, y, eps) for x, y in zip(a, b))
        return type(a) is type(b) and a == b
    return gap(a, b) <= eps


def compare_keys(first, last, eps):
    """Max component delta and number of keys whose time moved, over aligned key pairs."""
    delta = 0.0
    timing = 0
    for a, b in zip(first, last):
        if not gap(a[0], b[0]) <= eps:
            timing += 1
            continue
        if len(a) != len(b):
            timing += 1
            continue
        for x, y in zip(a[1:], b[1:]):
            moved = gap(x, y)
            if moved > delta:
                delta = moved
    return delta, timing


def compare_clip(first, last, first_bones, last_bones, eps):
    reasons = []
    structural = False
    timing = 0
    if not gap(first['duration'], last['duration']) <= eps:
        reasons.append(f'duration {first["duration"]:g}->{last["duration"]:g}')
        structural = True
    if first['loop'] != last['loop']:
        reasons.append(f'loop {first["loop"]}->{last["loop"]}')
        structural = True
    for field in sorted((set(first) | set(last)) - {'tracks', 'duration', 'loop'}):
        if not same(first.get(field), last.get(field), eps):
            reasons.append(f'field {field}')
            structural = True
    first_tracks = tracks(first, first_bones)
    last_tracks = tracks(last, last_bones)
    max_delta = 0.0
    at = None
    changed = 0
    for key in sorted(set(first_tracks) | set(last_tracks)):
        label = '/'.join(key)
        if key not in first_tracks:
            reasons.append('track +' + label)
            structural = True
            changed += 1
            continue
        if key not in last_tracks:
            reasons.append('track -' + label)
            structural = True
            changed += 1
            continue
        a, b = first_tracks[key], last_tracks[key]
        if len(a) != len(b):
            reasons.append(f'{label} keys {len(a)}->{len(b)}')
            structural = True
        delta, late = compare_keys(a, b, eps)
        if late:
            timing += late
        if delta > eps:
            if delta > max_delta:
                max_delta, at = delta, label
            changed += 1
        elif late or len(a) != len(b):
            changed += 1
    if not changed and not structural:
        return None
    return {'max_delta': max_delta, 'at': at, 'tracks': changed, 'timing': timing, 'reasons': reasons}


def compare(source, target, eps, forms, clips):
    first_models = source['models']
    last_models = target['models']
    known_forms = set(first_models) | set(last_models)
    unknown = [form for form in forms if form not in known_forms]
    if unknown:
        raise ValueError('unknown form(s): ' + ', '.join(unknown))
    known_clips = set()
    for model in list(first_models.values()) + list(last_models.values()):
        known_clips.update(model['clips'])
    unknown = [clip for clip in clips if clip not in known_clips]
    if unknown:
        raise ValueError('unknown clip(s): ' + ', '.join(unknown))
    selected_forms = forms or list(dict.fromkeys(list(first_models) + list(last_models)))
    result = {'changed': [], 'added': [], 'removed': [], 'form_clips': 0, 'tracks': 0, 'model_fields': []}
    selected_clips = set(clips)
    for form in selected_forms:
        if form not in last_models:
            keep = [name for name in first_models[form]['clips'] if not selected_clips or name in selected_clips]
            result['removed'].extend((form, name) for name in keep)
            continue
        if form not in first_models:
            keep = [name for name in last_models[form]['clips'] if not selected_clips or name in selected_clips]
            result['added'].extend((form, name) for name in keep)
            continue
        if not same({k: v for k, v in first_models[form].items() if k not in ('clips', 'bone_names')},
                    {k: v for k, v in last_models[form].items() if k not in ('clips', 'bone_names')}, eps):
            result['model_fields'].append(form)
        before = first_models[form]['clips']
        after = last_models[form]['clips']
        for name in dict.fromkeys(list(before) + list(after)):
            if selected_clips and name not in selected_clips:
                continue
            if name not in after:
                result['removed'].append((form, name))
                continue
            if name not in before:
                result['added'].append((form, name))
                continue
            result['form_clips'] += 1
            result['tracks'] += len(tracks(before[name], first_models[form]['bone_names']))
            change = compare_clip(before[name], after[name], first_models[form]['bone_names'],
                                  last_models[form]['bone_names'], eps)
            if change:
                result['changed'].append({'form': form, 'clip': name, **change})
    result['changed_clips'] = sorted({change['clip'] for change in result['changed']})
    return result


def report(result, source, target, eps, elapsed, as_json, changed_clips):
    if changed_clips:
        for clip in result['changed_clips']:
            print(clip)
        return 1 if result['changed'] or result['added'] or result['removed'] or result['model_fields'] else 0
    if as_json:
        print(json.dumps({'from': source, 'to': target, 'eps': eps, **result, 'elapsed': elapsed},
                         ensure_ascii=False))
        return 1 if result['changed'] or result['added'] or result['removed'] or result['model_fields'] else 0
    changed, added, removed = len(result['changed']), len(result['added']), len(result['removed'])
    if not (changed or added or removed or result['model_fields']):
        print(f'motion_diff: {source} -> {target}: unchanged (eps {eps:g}; '
              f'{result["form_clips"]} form-clips, {result["tracks"]} tracks; {elapsed:.2f}s)')
        return 0
    print(f'motion_diff: {source} -> {target} (eps {eps:g})')
    for change in result['changed']:
        line = f'CHANGED {change["form"]}/{change["clip"]}: '
        line += f'max |delta| {change["max_delta"]:.6g} at {change["at"]}' if change['at'] else 'no value delta'
        line += f'; {change["tracks"]} track(s) differ'
        if change['timing']:
            line += f', timing differs on {change["timing"]} key(s)'
        if change['reasons']:
            line += '; ' + '; '.join(change['reasons'][:4])
            if len(change['reasons']) > 4:
                line += f'; +{len(change["reasons"]) - 4} more'
        print(line)
    for form in result['model_fields']:
        print(f'MODEL-FIELDS {form}: patch_source/body_height/hop_height/expression_patches differ')
    for form, clip in result['added']:
        print(f'ADDED {form}/{clip}')
    for form, clip in result['removed']:
        print(f'REMOVED {form}/{clip}')
    print(f'SUMMARY: {changed} changed, {added} added, {removed} removed '
          f'({result["form_clips"]} form-clips, {result["tracks"]} tracks; {elapsed:.2f}s)')
    return 1


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('rev', help="source revision, or 'worktree'")
    parser.add_argument('--to', default='worktree', help="target revision (default: worktree)")
    parser.add_argument('--form', action='extend', nargs='+', default=[], metavar='FORM',
                        help='limit to forms (space or comma separated)')
    parser.add_argument('--clip', action='extend', nargs='+', default=[], metavar='CLIP',
                        help='limit to clips (space or comma separated)')
    parser.add_argument('--eps', type=float, default=DEFAULT_EPS, help=f'max |delta| tolerance (default {DEFAULT_EPS:g})')
    parser.add_argument('--json', action='store_true', help='machine-readable summary')
    parser.add_argument('--changed-clips', action='store_true', help='print only the clip ids that moved')
    args = parser.parse_args(argv)
    if args.json and args.changed_clips:
        parser.error('use either --json or --changed-clips')
    if args.eps < 0:
        parser.error('--eps must not be negative')
    started = time.perf_counter()
    try:
        root = repository_root()
        source = load_revision(root, args.rev)
        target = load_revision(root, args.to)
        result = compare(source, target, args.eps, names(args.form), names(args.clip))
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        print(f'motion_diff: {error}', file=sys.stderr)
        return 2
    return report(result, args.rev, args.to, args.eps, time.perf_counter() - started,
                  args.json, args.changed_clips)


if __name__ == '__main__':
    sys.exit(main())
