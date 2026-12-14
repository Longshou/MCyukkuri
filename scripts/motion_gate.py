"""Hard authored-body checks on exported runtime tracks (no re-authoring).

Composes `root` and `body_motion` in game ZYX order and checks whole-body tilt against the 12-degree default
from standards/yukkuri-library/AGENTS.md (overridable only per clip via `parameters.tilt_max` with `tilt_why`).
Samples every exported keyframe and inter-key Euler midpoint (including loop tails). Runs Marisa `braid_*`
continuity checks via `braid_keys.py` (printing SKIPPED on models without braid bones) and reports loop-seam
mismatches via `loop_seam` (report-only for known offenders until fixed). On request (`export.py motion --contact TOL`)
`contact_gate` checks the root-driven lowest point between keys, where the game's per-channel interpolation can lift a
rolling body off the floor or sink it.
"""
import importlib.util
import math
import runpy

import numpy as np

from export_registry import load

# standards/yukkuri-library/AGENTS.md: the whole body's pitch and roll together stay about 12 degrees.
# PoseChecks.tilt applies it to the composed root up axis; a clip that leans further on purpose declares
# parameters.tilt_max with a one-line tilt_why in its authoring source, and the exporters carry both into runtime.
TILT_MAX = 12
LOOP_EPS = 1e-7


def loop_seam(clip, bones, eps=LOOP_EPS):
    """Offenders where a looping clip's last key does not return to its first key.

    TODO loop-seam: report-only while the exported loops have known offenders
    (cold_shiver, sukkiri_held_loop, sukkiri_mamu_loop, water_hat_grip). Fail the
    gate once those seams are fixed.
    """
    if not clip.get('loop'):
        return []
    # Clips.Track applies tracks in list order, so a repeated (bone, channel) keeps the last.
    tracks = {(bones[track['bone']], track['channel']): track['keys'] for track in clip['tracks']}
    offenders = []
    for (bone, channel), keys in tracks.items():
        first, last = keys[0], keys[-1]
        delta = max(abs(a - b) for a, b in zip(first[1:], last[1:]))
        if not delta <= eps:
            offenders.append(f'{bone}/{channel} first={first[0]:g}s last={last[0]:g}s delta={delta:g}')
    return offenders


def exported(root, model, name):
    assets = root/'src/main/resources/assets/mcyukkuri'
    data = load(assets/'yukkuri'/f'{model}.json')
    names = [b['name'] for b in data['bones']]
    clips = dict(data['clips'])
    # Same clip revision order as OfflineModel; placement_fit changes geometry only.
    for file in ('motion_corrections', 'house_ecology', 'toilet_contact', 'face_library'):
        revision = load(assets/'yukkuri_presentation'/f'{file}.json')['models'].get(model)
        if revision is not None:
            if revision['bone_names'] != names:
                raise ValueError(f'incompatible {file} for {model}')
            clips.update(revision['clips'])
    clips.update(data.get('behavior_clips', {}))
    return data, clips[name], clips['idle']


def body_gate(root, model, name):
    data, clip, idle = exported(root, model, name)
    return check_body(root, model, name, data, clip, idle)


def check_body(root, model, name, data, clip, idle):
    # The whole body leans through root and body_motion (the rig's spine below every body part);
    # a lean authored on either one is what the budget limits.
    spine = [i for i, b in enumerate(data['bones']) if b['name'] in ('root', 'body_motion')]

    def rotation_keys(bone):
        tracks = [t for t in clip['tracks'] if t['bone'] == bone and t['channel'] == 'rotation']
        defaults = [t for t in idle['tracks'] if t['bone'] == bone and t['channel'] == 'rotation']
        return tracks[-1]['keys'] if tracks else defaults[-1]['keys'][:1] if defaults else [[0, 0, 0, 0]]

    keys = {bone: rotation_keys(bone) for bone in spine}

    # Clips.Track linearly interpolates Euler channels; Compose applies them as Rz*Ry*Rx, so the
    # visible lean is that composed up axis' angle to the world's. Summing the channels is wrong
    # once yaw is large: a yawed pose can carry big pitch/roll channels and still lean little.
    def rotation(bone, t):
        samples = keys[bone]
        a, b = samples[0], samples[-1]
        for x, y in zip(samples, samples[1:]):
            if t <= y[0]:
                a, b = x, y
                break
        q = 0 if a[0] == b[0] else min(1, max(0, (t-a[0])/(b[0]-a[0])))
        return [x+(y-x)*q for x, y in zip(a[1:], b[1:])]

    def matrix(angles):
        x, y, z = (math.radians(v) for v in angles)
        cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
        return [[cz*cy, cz*sy*sx-sz*cx, cz*sy*cx+sz*sx],
                [sz*cy, sz*sy*sx+cz*cx, sz*sy*cx-cz*sx],
                [-sy, cy*sx, cy*cx]]

    def composed(t):
        m = [[1., 0., 0.], [0., 1., 0.], [0., 0., 1.]]
        for bone in spine:
            n = matrix(rotation(bone, t))
            m = [[sum(m[i][k]*n[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
        return m

    def tilt(t):
        return math.degrees(math.acos(max(-1., min(1., composed(t)[1][1]))))

    # Sample every key span like braid_keys.continuity: the composed angle is not convex, so a
    # yaw swing between two keys can lean further than either key.
    times = {0., clip['duration']}
    for samples in keys.values():
        for a, b in zip(samples, samples[1:]):
            times.update(t for t in (a[0]+(b[0]-a[0])*i/8 for i in range(9)) if 0 <= t <= clip['duration'])
    params = clip.get('parameters', {})
    limit = params.get('tilt_max', TILT_MAX)
    if 'tilt_max' in params and 'tilt_why' not in params:
        raise ValueError(f'{name}: tilt_max requires tilt_why')
    failures = []
    for t in sorted(times):
        value = tilt(t)
        if value > limit and not math.isclose(value, limit, rel_tol=0, abs_tol=1e-9):
            lean = '; '.join(f'{data["bones"][bone]["name"]} pitch={rotation(bone, t)[0]:g}, '
                             f'yaw={rotation(bone, t)[1]:g}, roll={rotation(bone, t)[2]:g}' for bone in spine)
            failures.append(f'{name}/{model} t={t:g}s tilt={value:.2f} deg > {limit:g} ({lean})')
    print(f'{name}/{model}: whole-clip tilt {"FAIL" if failures else "PASS"} ({len(times)} samples, limit {limit:g} deg)', flush=True)
    if model == 'marisa' and name.startswith('braid_') and any(b['name'] == 'hand_right_braid_1' for b in data['bones']):
        path = root/'standards/yukkuri-library/motions/variants/lore/braid_keys.py'
        spec = importlib.util.spec_from_file_location('motion_braid_keys', path)
        checker = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(checker)
        try:
            checker.continuity(data, name, clip['tracks'])
        except ValueError as error:
            failures.append(f'{name}/{model}: continuity FAIL {error}')
    else:
        print(f'{name}/{model}: continuity SKIPPED (requires Marisa braid_* clip with braid bones)', flush=True)
    for seam in loop_seam(clip, [bone['name'] for bone in data['bones']]):
        print(f'{name}/{model}: loop seam REPORT-ONLY {seam}', flush=True)
    for failure in failures:
        print('FAIL '+failure, flush=True)
    return bool(failures)


def contact_gate(root, model, name, tolerance):
    """Rolling contact between keys (`export.py motion --contact TOL`): the exporter grounds a clip's keys, but the game
    interpolates position, Euler rotation and scale of each key pair on their own (Clips.Track.sample), so a body turning on
    its contact rides a chord off the floor or into it between grounded keys. Poses the exporter's support points (contact-safe
    `support_points`: no anatomy, puff cheeks or decal rectangles; the marks' painted texels count) under the root track only, composed about the root pivot like
    Compose, at every key and 16 times inside each span. Fails where the lowest point leaves the straight line between its two
    keys' heights over the floor by more than `tolerance` model units (an authored hop or rebound is keyed, so it stays on that
    line), or sinks below the floor by more than it. Keys held above the floor are listed, report-only, for the author to tell
    an authored hop or rebound from a float. For a knock-down the back rests on the folded wings or tails until upright.
    Other moving parts are outside this root-contact check."""
    data, clip, _ = exported(root, model, name)
    r = [b['name'] for b in data['bones']].index('root')
    from placement_fit import fitted  # the game and the exporter's ground both pose the placement-fitted mesh
    mesh = fitted(root/'src/main/resources/assets/mcyukkuri/yukkuri'/f'{model}.json')
    # The exporter's own support set: the physical support parts plus the painted texels of the rump and rear marks.
    folded = []
    if name in ('supine_slide', 'supine_struggle', 'supine_getup'):
        folded = [tr for tr in clip['tracks'] if data['bones'][tr['bone']]['name'].startswith(('chen_tail_', 'predator_wing_'))]
    points = runpy.run_path(str(root/'standards/yukkuri-library/motions/variants/contact-safe/author.py'))['support_points'](mesh, folded)
    return check_contact(name, model, points, data['bones'][r]['pivot'], clip, r, tolerance)


def check_contact(name, model, points, pivot, clip, r, tolerance):
    """`contact_gate` on given rest points (N x 3, model units) and root bone index `r`; True when it fails."""
    floor = float(points[:, 1].min())
    points = points-np.array(pivot)
    channels = {t['channel']: t['keys'] for t in clip['tracks'] if t['bone'] == r}
    rest = {'position': [0., 0., 0.], 'rotation': [0., 0., 0.], 'scale': [1., 1., 1.]}

    def sample(keys, t):
        if keys is None:
            return None
        a, b = keys[0], keys[-1]
        for x, y in zip(keys, keys[1:]):
            if t <= y[0]:
                a, b = x, y
                break
        q = 0 if a[0] == b[0] else min(1, max(0, (t-a[0])/(b[0]-a[0])))
        return [u+(v-u)*q for u, v in zip(a[1:], b[1:])]

    def height(t):
        pos, rot, scale = (sample(channels.get(ch), t) or rest[ch] for ch in ('position', 'rotation', 'scale'))
        x, y, z = (math.radians(v) for v in rot)
        cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
        row = [sz*cy*scale[0], (sz*sy*sx+cz*cx)*scale[1], (sz*sy*cx-cz*sx)*scale[2]]
        return pivot[1]+pos[1]+float((points@np.array(row)).min())-floor

    times = sorted({k[0] for keys in channels.values() for k in keys})
    heights = {t: height(t) for t in times}
    worst, deepest, failures = (0., 0.), (0., 0.), []
    for a, b in zip(times, times[1:]):
        ha, hb = heights[a], heights[b]
        for i in range(17):
            t = a+(b-a)*i/16
            h = height(t) if 0 < i < 16 else (ha if i == 0 else hb)
            drift = h-(ha+(hb-ha)*i/16)
            if abs(drift) > abs(worst[0]): worst = (drift, t)
            if h < deepest[0]: deepest = (h, t)
    if abs(worst[0]) > tolerance:
        failures.append(f'{name}/{model} t={worst[1]:.4f}s lowest point {worst[0]:+.3f} off the line between its keys (> {tolerance:g})')
    if deepest[0] < -tolerance:
        failures.append(f'{name}/{model} t={deepest[1]:.4f}s lowest point {deepest[0]:.3f} below the floor')
    print(f'{name}/{model}: contact {"FAIL" if failures else "PASS"} ({len(times)} keys, worst drift {worst[0]:+.4f} at '
          f'{worst[1]:.4f}s, lowest {deepest[0]:+.4f}, tolerance {tolerance:g})', flush=True)
    run = []
    for t in times+[None]:
        if t is not None and heights[t] > tolerance:
            run.append(t)
        elif run:
            print(f'{name}/{model}: keys {run[0]:.3f}-{run[-1]:.3f}s off the floor, up to {max(heights[k] for k in run):+.3f} '
                  f'(report-only: an authored hop or rebound, or a float)', flush=True)
            run = []
    for failure in failures:
        print('FAIL '+failure, flush=True)
    return bool(failures)
