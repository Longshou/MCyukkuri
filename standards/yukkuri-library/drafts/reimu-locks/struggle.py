"""The struggle in the player's hands on a draft root (build.py), drawn by the film tool of the package that made it
(.local/refactor/shots/struggle/StruggleFilm.java of the main checkout, which is not in the repository).

struggle.py <today|new> <out.mp4|out.png> <from> <seconds> <columns> form:scale:bold|timid|spent:front|side|back|threeq:face:seed ...
"""
import os
from pathlib import Path
import subprocess
import sys

import build
from pose_check import java_command

MAIN = build.ROOT.parents[1]
FILM = MAIN/'.local/refactor/shots/struggle/StruggleFilm.java'
FFMPEG = MAIN/'.local/tools/video-decode/imageio_ffmpeg/binaries/ffmpeg-win-x86_64-v7.1.exe'
CLASSES = build.OUT/'film'


def film(design, out, *args, options=()):
    command = java_command()
    path = command[command.index('-cp')+1]
    ready = CLASSES/'ready'
    if not ready.exists() or ready.read_text() != path:
        CLASSES.mkdir(parents=True, exist_ok=True)
        hands = build.ROOT/'src/main/java/io/github/longshou/mcyukkuri/interaction/HandArmMath.java'
        subprocess.run([command[0].replace('java.exe', 'javac.exe'), '-encoding', 'UTF-8', '-proc:none', '-cp', path, '-d', str(CLASSES), str(hands), str(FILM)], check=True)
        ready.write_text(path)
    subprocess.run([command[0], '-Xmx2g', *options, f'-Dffmpeg={FFMPEG}', '-cp', os.pathsep.join((str(CLASSES), path)),
                    'io.github.longshou.mcyukkuri.pose.cli.StruggleFilm', str(build.OUT/design/build.ASSETS), str(out), *map(str, args)], check=True)


if __name__ == '__main__':
    film(*sys.argv[1:])
