"""Editable fitted models for all six adult profiles. Run inside Blender."""
import json
import sys
from pathlib import Path

import bpy

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parent / 'predator-redesign'))
from blender_scene import assemble, atlas_material, studio

tmp = here.parents[3] / '.local/tmp'
assets = tmp / 'ordinary-models/src/main/resources/assets/mcyukkuri'
out = tmp / 'ordinary-review/bonnet-study'

models = ('reimu', 'alice', 'myon', 'chen', 'patchouli', 'marisa')
if '--model' in sys.argv:
    only = sys.argv[sys.argv.index('--model')+1]
    models = (only,)
    assets = tmp / ('ordinary-models-'+only) / 'src/main/resources/assets/mcyukkuri'
    out = out.with_name('bonnet-study-'+only)
for species in models:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.name = species.title()
    model = json.loads((assets / f'{species}-studio.json').read_text(encoding='utf-8'))
    atlas = atlas_material(assets / 'textures/entity' / species / 'neutral.png')
    studio(scene, assemble(scene, model, atlas))
    scene.render.filepath = str(out / f'{species}.png')
    bpy.ops.wm.save_as_mainfile(filepath=str(out / f'{species}.blend'))
    bpy.ops.render.render(write_still=True)
