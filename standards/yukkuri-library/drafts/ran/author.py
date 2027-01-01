"""Export the editable Ran adult and its interchangeable expression atlases."""
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from adult_study import build
import shape

OUT = HERE / 'output'

if __name__ == '__main__':
    build(OUT, 'ran', shape)
