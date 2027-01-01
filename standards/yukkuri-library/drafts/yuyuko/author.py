"""The two adult haircuts, each with its own detachable bonnet."""
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from adult_study import build
import shape

OUT = HERE / 'output'
FORMS = ('yuyuko_waves', 'yuyuko_bob')

if __name__ == '__main__':
    for form in FORMS:
        build(OUT / form, form, shape, style_face=form == 'yuyuko_waves')
