"""The pose tests of the game on the draft model: every clip through HairPenetrationGateTest, in shards beside each other, and the other
tests of pose/cli once. gate.py [clip ...]: only these clips of the first."""
from concurrent.futures import ThreadPoolExecutor
import os
from pathlib import Path
import re
import subprocess
import sys

import build
from pose_check import java_command

CLI = 'io.github.longshou.mcyukkuri.pose.cli.'
TESTS = 'StrandRootTest', 'StruggleLimbsTest', 'CheekToCheekTest', 'CalmLocksTest', 'DishFitTest', 'CowerPoseTest', 'PoseBridgePenetrationTest'
STRIDE = 3


def main():
    workers = 5
    build.build('gate', build.OUT/'gate')
    command, main_checkout, tests = java_command(), build.ROOT.parents[1], build.OUT/'tests'
    path = command[command.index('-cp')+1].split(os.pathsep)
    junit = next((main_checkout/'.local/tools/junit').rglob('junit-platform-console-standalone-*.jar'))
    java = build.ROOT/'src'
    sources = [*(java/'test/java/io/github/longshou/mcyukkuri/pose/cli').glob('*.java')]
    # The pose classes are compiled from this checkout (pose_check.py); what else these tests name is in the class cache of javac_check.sh.
    classes = main_checkout/'.local/javac-cache'/build.ROOT.name/'classes'
    tests.mkdir(parents=True, exist_ok=True)
    subprocess.run([command[0].replace('java.exe', 'javac.exe'), '-encoding', 'UTF-8', '-proc:none', '-nowarn', '-cp', os.pathsep.join(map(str, [*path[:-1], classes, junit])),
                    '-sourcepath', str(java/'test/java'), '-d', str(tests), *map(str, sources)], check=True)
    where = os.pathsep.join(map(str, [path[0], tests, *path[1:-1], classes, build.OUT/'gate/src/main/resources', build.ROOT/'src/test/resources', path[-1]]))

    def run(name, *options):
        done = subprocess.run([command[0], '-Xmx1500m', *options, '-jar', str(junit), 'execute', '-cp', where, '-c', CLI+name, '--details=tree', '--disable-banner',
                               '--disable-ansi-colors'], cwd=build.OUT/'gate', capture_output=True, text=True, encoding='utf-8', errors='replace')
        return name, done.returncode, done.stdout+done.stderr
    model = build.read(build.OUT/'gate'/build.ASSETS/f'yukkuri/{build.MODEL}.json')
    clips = build.read(build.OUT/'gate'/build.ASSETS/'yukkuri_presentation/motion_corrections.json')['models'][build.MODEL]['clips']
    names = sorted(n for n in {*model['clips'], *clips} if not n.startswith('anatomy_'))
    shards = [('HairPenetrationGateTest', f'-Dhairgate.forms={build.MODEL}', f'-Dhairgate.stride={STRIDE}', *(['-Dhairgate.clips='+','.join(names[k::2*workers])] if k >= 0 else []))
              for k in range(-1, 2*workers)]
    if sys.argv[1:]:
        shards = [(*shards[0][:2], '-Dhairgate.stride=2', '-Dhairgate.clips='+','.join(sys.argv[1:]))]
    with ThreadPoolExecutor(workers) as pool:
        results = list(pool.map(lambda job: run(*job), [*shards, *((name,) for name in TESTS if not sys.argv[1:] or name in sys.argv)]))
    (build.OUT/'gate.log').write_text('\n'.join(t for *_, t in results), encoding='utf-8')
    depths = [(float(d), float(m), key) for *_, text in results for key, d, m in re.findall(r'HAIRGATE (.+?) +depth ([0-9.]+) .*?move ([0-9.]+)', text)]
    print(len(depths), 'plays; deepest', sorted(depths)[::-1][:12], 'root moves at most', max(m for _, m, _ in depths))
    for name, code, text in results:
        if code or name != 'HairPenetrationGateTest':
            print(name, 'passed' if code == 0 else 'FAILED\n'+'\n'.join(l for l in text.splitlines() if '[X]' in l or 'expected' in l or 'Error' in l)[:1500])


if __name__ == '__main__':
    main()
