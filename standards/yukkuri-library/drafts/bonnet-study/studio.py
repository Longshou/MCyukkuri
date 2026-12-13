"""Editable fitted models for adults or their alternate forms. Run inside Blender."""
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
if '--variants' in sys.argv:
    assets = tmp/'variant-models/src/main/resources/assets/mcyukkuri'
    models = json.loads((assets/'variant-ids.json').read_bytes())
    if '--batch' in sys.argv:
        models = sys.argv[sys.argv.index('--batch')+1:]
    out = tmp/'variant-review/studio'
    out.mkdir(exist_ok=True,parents=True)
elif '--model' in sys.argv:
    only = sys.argv[sys.argv.index('--model')+1]
    models = (only,)
    assets = tmp / ('ordinary-models-'+only) / 'src/main/resources/assets/mcyukkuri'
    out = out.with_name('bonnet-study-'+only)
for species in models:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.name = species.title()
    model = json.loads((assets / f'{species}-studio.json').read_text(encoding='utf-8'))
    if species.startswith('house_') or species.endswith('_bean'):
        # Only the front quad of each expression card is visible. Blender's
        # two-sided material also shows the parked back and edge triangles.
        for part in model['parts']:
            if part['name'].startswith('face_'):
                parked = model['vertices'][(part['start']+6)*8+3:(part['start']+part['count'])*8:8]
                assert all(u>=127/128 for u in parked)
                part['count']=6
    atlas = atlas_material(assets / 'textures/entity' / species / 'neutral.png')
    add = assemble(scene, model, atlas)
    if species.endswith('_bean'):
        # Thin cheek panels have no cast shadows in the runtime renderer.
        for obj in scene.objects:
            if obj.name.startswith(('puff_left_', 'puff_right_')):
                obj.visible_shadow = False
    if 'hatRows' in model:
        from mathutils import Matrix, Vector
        prop = json.loads((assets/'yukkuri_props/aquatic_basin_hat.json').read_bytes())
        matrix = Matrix(model['hatRows'])
        vertices = prop['vertices']
        for i in range(0,len(vertices),8):
            vertices[i:i+3] = matrix @ Vector([*vertices[i:i+3],1])
        prop.update(bones=[],weights=[[-1]]*(len(vertices)//8))
        for part in prop['parts']:
            part['name']='hat_'+part['name']
        assemble(scene,prop,atlas)
    studio(scene, add)
    scene.render.filepath = str(out / f'{species}.png')
    bpy.ops.wm.save_as_mainfile(filepath=str(out / f'{species}.blend'))
    bpy.ops.render.render(write_still=True)
