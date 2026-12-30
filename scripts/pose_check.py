"""Compile/cache the pure Java pose checker and run its JSON protocol (no Gradle).

Usage:
    <py> scripts/pose_check.py --model marisa --clip bank_beckon --t 0:1.6:0.05 --metric tilt,wet,pass [--water 0.5] [--partner child=marisa:baby@0,8,-2] [--care reimu:.15:rear_licked_long:away]
    <py> scripts/pose_check.py --frames <capture>/pose.jsonl [--metric plane --context <json>] [--actor UUID] [--from-tick T] [--until-tick T] [--report out.json]
    <py> scripts/pose_check.py --serve                 # line-delimited JSON server (used by pose_client / pose_worker)

Requires local JDK 21 and cached Gson/JOML jars. Exits 0 on valid reports (including fail verdicts) and 2 on input or
missing-evidence errors. JSON protocol ops include `render` (supports `leakStream`, `outlet`, `vertexFormat: "float32le"`,
`emote` with `X-Pose-Emote` header on HTTP binary responses, `leakAge`, `scratch`), `leak`, and `floorEffect`.
Protocol spec and check bands live in `src/main/java/io/github/longshou/mcyukkuri/pose/check/README.md`.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import gzip

import headless_server as server

ROOT = Path(__file__).resolve().parents[1]


def preview_sources():
    """Inputs that invalidate cached core-backed preview pixels."""
    return [*java_sources(), *[ROOT/'scripts'/name for name in
            ('pose_check.py', 'pose_client.py', 'pose_client.cjs', 'pose_worker.cjs')]]


def java_sources():
    base = ROOT / 'src/main/java/io/github/longshou/mcyukkuri'
    return [*sorted((base/'pose').rglob('*.java')), *(base/name for name in (
        'motor/geom/BodyShape.java', 'motor/geom/BraidChain.java', 'motor/geom/ContactStand.java', 'motor/geom/GeometryJson.java',
        'motor/geom/SideProfile.java', 'motor/geom/Vec.java',
        'body/BodyConstants.java', 'body/BodyWound.java', 'body/HairParts.java', 'body/ModelFingerprint.java',
        'body/SkinDecal.java', 'body/SkinInk.java', 'body/SqueezeMarks.java', 'body/SurfaceMark.java', 'body/WoundInk.java', 'body/WoundKind.java',
        'body/WoundMotion.java', 'body/WoundProfiles.java', 'body/WoundShape.java', 'body/WoundSurface.java',
        'dialogue/VoicePitch.java', 'entity/YukkuriVariant.java', 'family/PregnancyAttachments.java',
        'headwear/HatDamageGeometry.java', 'headwear/ShellHitGeometry.java', 'headwear/WornHatGeometry.java',
        'mind/ExcitedLeak.java',
    ))]


def java_command():
    common = Path(subprocess.check_output(
        ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=ROOT, text=True).strip()).parent
    suffix = '.exe' if os.name == 'nt' else ''
    homes = [Path(os.environ['JAVA_HOME'])] if 'JAVA_HOME' in os.environ else []
    homes += [p.parent.parent for p in (common / '.local/tools/java').rglob('javac' + suffix)]
    javac = next((p / ('bin/javac' + suffix) for p in homes if (p / ('bin/javac' + suffix)).is_file()), None)
    if javac is None:
        raise RuntimeError('JDK 21 missing: set JAVA_HOME or install under .local/tools/java')
    jars = []
    for name in ('gson-2.10.1.jar', 'joml-1.10.5.jar'):
        matches = sorted((common / '.local/gradle-home').rglob(name))
        if not matches:
            raise RuntimeError(f'missing dependency {name} under .local/gradle-home')
        jars.append(matches[0])
    sources = java_sources()
    digest = hashlib.sha256(str(javac).encode())
    for path in sources + jars:
        digest.update(str(path).encode()); digest.update(path.read_bytes())
    cache = ROOT / '.local/pose-check' / digest.hexdigest()
    cp = os.pathsep.join(map(str, jars))
    if not (cache / '.ready').exists():
        cache.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='compile-', dir=cache.parent) as temp:
            args = Path(temp) / 'sources.args'
            args.write_text('\n'.join('"' + str(p).replace('\\', '/') + '"' for p in sources), encoding='utf-8')
            classes = Path(temp) / 'classes'; classes.mkdir()
            subprocess.run([str(javac), '-encoding', 'UTF-8', '-proc:none', '-cp', cp, '-d', str(classes), '@' + str(args)], check=True)
            cache.mkdir(exist_ok=True)
            shutil.copytree(classes, cache, dirs_exist_ok=True)
            (cache / '.ready').touch()
    resources = ROOT/'src/main/resources'
    return [str(javac.with_name('java' + suffix)), '-Xmx1g', '-cp', os.pathsep.join((str(cache), cp, str(resources))),
            'io.github.longshou.mcyukkuri.pose.cli.PoseCli', str(resources/'assets/mcyukkuri')]


def main():
    server.below_normal_priority()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model'); parser.add_argument('--clip'); parser.add_argument('--t', default='0')
    parser.add_argument('--metric', default='tilt'); parser.add_argument('--water', type=float)
    parser.add_argument('--partner', action='append', default=[]); parser.add_argument('--care')
    parser.add_argument('--frames', type=Path); parser.add_argument('--serve', action='store_true')
    parser.add_argument('--vertices', type=Path); parser.add_argument('--pose-out', type=Path)
    parser.add_argument('--context', type=Path, help='explicit additional frame context JSON; see pose/check/README.md')
    parser.add_argument('--actor', help='captured actor UUID; filters frames before loading mesh evidence')
    parser.add_argument('--from-tick', type=int); parser.add_argument('--until-tick', type=int)
    parser.add_argument('--report', type=Path, help='write the exact checker result JSON')
    args = parser.parse_args()
    if not args.serve and not args.frames and (not args.model or not args.clip):
        parser.error('--model and --clip are required without --frames or --serve')
    try:
        command = java_command()
        if args.serve:
            return subprocess.call(command + ['--serve'])
        request = {'metric': args.metric.split(',')}
        if args.frames:
            request['frames'] = [json.loads(line) for line in args.frames.read_text(encoding='utf-8').splitlines() if line.strip()]
            request['frames'] = [f for f in request['frames'] if (not args.actor or f.get('u') == args.actor)
                                 and (args.from_tick is None or f['t'] >= args.from_tick)
                                 and (args.until_tick is None or f['t'] <= args.until_tick)]
            if not request['frames']:
                raise ValueError('no frames in requested actor/tick interval')
        else:
            request.update(model=args.model, clip=args.clip, t=args.t, partner=args.partner)
        for key in ('water', 'vertices', 'pose_out'):
            value = getattr(args, key)
            if value is not None:
                request[key] = str(value) if isinstance(value, Path) else value
        if args.care:
            request['care'] = args.care
        if args.context:
            request['context'] = json.loads(args.context.read_text(encoding='utf-8'))
        def evidence(frame):
            if 'evidence' in frame:
                path = (args.frames.parent / frame['evidence']).resolve()
                if path.parent != args.frames.parent.resolve():
                    raise ValueError('pose evidence must be beside frames JSONL')
                with gzip.open(path, 'rt', encoding='utf-8') as source:
                    full = json.load(source)
                if 'server' in frame:
                    full['server'] = frame['server']
                frame = full
            frame.update(request.get('context', {}))
            return frame
        # Plane checks have no temporal state. Keep one mesh snapshot in memory for long captures.
        if args.frames and request['metric'] == ['plane']:
            result = dict(source='frames', results=[])
            with subprocess.Popen(command + ['--serve'], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                  text=True, encoding='utf-8') as process:
                try:
                    for frame in request['frames']:
                        process.stdin.write(json.dumps(dict(frames=[evidence(frame)], metric=['plane']), allow_nan=False)+'\n')
                        process.stdin.flush()
                        reply = json.loads(process.stdout.readline())
                        if 'error' in reply:
                            raise ValueError(reply['error'])
                        result['results'].extend(reply['results'])
                finally:
                    process.stdin.close()
                code = process.wait()
            output = json.dumps(result, ensure_ascii=False)+'\n'
        else:
            if args.frames:
                request['frames'] = [evidence(frame) for frame in request['frames']]
            completed = subprocess.run(command, input=json.dumps(request, allow_nan=False), text=True, encoding='utf-8', stdout=subprocess.PIPE)
            output, code = completed.stdout, completed.returncode
        print(output, end='')
        if args.report:
            args.report.write_text(output, encoding='utf-8')
        if code:
            return code
        result = json.loads(output)
        return 2 if any(r['verdict'] == 'error' for r in result['results']) else 0
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as exc:
        print(json.dumps({'error': str(exc)}, ensure_ascii=False), file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
