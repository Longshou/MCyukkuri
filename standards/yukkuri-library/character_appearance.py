"""Apply registered character-local atlas revisions after composing shared face parts."""
from functools import lru_cache
from pathlib import Path
import json
import runpy
import sys

LIB = Path(__file__).resolve().parent
if str(LIB / 'tools') not in sys.path:
    sys.path.insert(0, str(LIB / 'tools'))
import face_palette as fp  # noqa: E402


@lru_cache(None)
def author(character):
    registration = LIB / 'characters' / (character + '.json')
    if registration.exists():
        source = json.loads(registration.read_text(encoding='utf-8')).get('texture_style')
        return runpy.run_path(str(LIB / source))['repaint'] if source else None
    predator = LIB / 'subspecies/predator/species.json'
    if predator.exists() and character in json.loads(predator.read_text(encoding='utf-8')).get('variants', {}):
        return runpy.run_path(str(LIB / 'subspecies/predator/author_species.py'))['style_for'](character)
    return None


def apply_style(character, atlas):
    repaint = author(character)
    styled = repaint(atlas) if repaint else atlas
    return fp.recolor_brows(styled, character)
