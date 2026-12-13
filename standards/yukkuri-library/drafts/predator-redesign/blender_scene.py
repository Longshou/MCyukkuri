"""blender -b --factory-startup --python-exit-code 1 -P blender_scene.py [-- remilia]

Build editable, self-contained resting meshes and studio stills from the draft exports.
The body is unposed. Wing and pendant controls use the actual exported pivots.
"""
import json
import sys
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


HERE = Path(__file__).resolve().parent
SOURCE = HERE / 'output'
LOCAL = HERE.parents[3] / '.local'
OUT = LOCAL / 'previews/predator-redesign'


def xyz(x, y, z):
    # The game's +X appears on the left. This rotation preserves triangle winding.
    return -x, z, y


def atlas_material(path):
    mat = bpy.data.materials.new('Pixel atlas')
    if mat.node_tree is None:
        mat.use_nodes = True
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    tex = nodes.new('ShaderNodeTexImage')
    tex.location = -600, 260
    tex.interpolation = 'Closest'
    tex.image = bpy.data.images.load(str(path))
    tex.image.pack()
    shader = nodes['Principled BSDF']
    shader.inputs['Roughness'].default_value = 1
    shader.inputs['Specular IOR Level'].default_value = 0
    shader.inputs['Emission Strength'].default_value = .13
    links.new(tex.outputs['Color'], shader.inputs['Base Color'])
    links.new(tex.outputs['Color'], shader.inputs['Emission Color'])
    links.new(tex.outputs['Alpha'], shader.inputs['Alpha'])
    return mat


def geometry(model, part):
    # Only weld coincident positions within one part. UV seams belong to loops.
    data = model['vertices']
    start = 8 * part['start']
    indices, corners, coords = {}, [], []
    for i in range(start, start + 8 * part['count'], 8):
        pt = xyz(*data[i:i + 3])
        corners.append(indices.setdefault(pt, len(indices)))
        coords.append((data[i + 3], 1 - data[i + 4]))
    mesh = bpy.data.meshes.new(part['name'])
    mesh.from_pydata(list(indices), [], [corners[i:i + 3] for i in range(0, len(corners), 3)])
    uv = mesh.uv_layers.new(name='Atlas')
    for loop, coord in zip(uv.data, coords, strict=True):
        loop.uv = coord
    mesh.update()
    return mesh


def assemble(scene, model, mat):
    groups = {}

    def add(group, name, data=None):
        if group not in groups:
            groups[group] = bpy.data.collections.new(group)
            scene.collection.children.link(groups[group])
        obj = bpy.data.objects.new(name, data)
        groups[group].objects.link(obj)
        return obj

    # Local offsets keep child meshes in rest position when a hinge is reset.
    pivots = {}
    for i, bone in enumerate(model['bones']):
        name = bone['name']
        if not name.startswith(('predator_wing_', 'predator_crystal_')) and name != 'hat':
            continue
        group = 'Bonnet' if name == 'hat' else 'Wings'
        pivot = Vector(xyz(*bone['pivot']))
        control = add(group, 'Pivot · ' + name)
        control.empty_display_size = .5
        control.location = pivot
        if bone['parent'] in pivots:
            control.parent, origin = pivots[bone['parent']]
            control.location -= origin
        pivots[i] = control, pivot

    for part in model['parts']:
        if part.get('anatomy'):
            continue
        name = part['name']
        idx = model['weights'][part['start']][0]
        if idx in pivots:
            parent, origin = pivots[idx]
            obj = add(parent.users_collection[0].name, name, geometry(model, part))
            obj.parent = parent
            obj.data.transform(Matrix.Translation(-origin))
        elif name.startswith('face_'):
            obj = add('Face', name, geometry(model, part))
            # Match Skin.faceCardLift without moving the editable base mesh.
            layer = {'brow': 0, 'mouth': 0, 'eye': 1, 'blush': 2, 'tear': 3, 'effect': 4}
            obj.location.y = -(.04 + .05 * layer[name.split('_')[1]])
            obj.visible_shadow = False
        else:
            group = 'Body' if name in ('rounded_rump_mark', 'predator_body_surface', 'rounded_body_surface') else 'Hair'
            if name.startswith(('bow_', 'hat_', 'brim_')):
                group = 'Bonnet'
            obj = add(group, name, geometry(model, part))
        obj.data.materials.append(mat)
    return add


def studio(scene, add):
    scene.render.engine = 'CYCLES'
    scene.cycles.device = 'CPU'
    scene.cycles.samples = 16
    scene.cycles.use_denoising = True
    scene.cycles.max_bounces = 2
    scene.cycles.transparent_max_bounces = 16
    scene.render.resolution_x, scene.render.resolution_y = 1200, 900
    scene.render.resolution_percentage = 100
    scene.view_settings.view_transform = 'Standard'
    scene.world = bpy.data.worlds.new('Skylight')
    if scene.world.node_tree is None:
        scene.world.use_nodes = True
    scene.world.node_tree.nodes['Background'].inputs['Color'].default_value = (.34, .36, .43, 1)
    center = Vector((0, 1, 6.3))

    def aim(obj, pos):
        obj.location = pos
        obj.rotation_euler = (center - pos).to_track_quat('-Z', 'Y').to_euler()
        obj.hide_set(True)

    for name, pos, energy, size, color in [
        ('Key', (-14, -22, 31), 5400, 20, (1, .91, .84)),
        ('Fill', (18, -14, 15), 2200, 16, (.80, .88, 1)),
        ('Rim', (0, 19, 23), 4500, 14, (1, .82, .86)),
    ]:
        light = bpy.data.lights.new(name, 'AREA')
        light.energy, light.size, light.color = energy, size, color
        aim(add('Studio', name, light), Vector(pos))

    plane = bpy.data.meshes.new('Floor')
    plane.from_pydata([(x, y, -.015) for x, y in [(-200, -200), (200, -200), (200, 200), (-200, 200)]], [], [(0, 1, 2, 3)])
    floor = bpy.data.materials.new('Lavender grey')
    if floor.node_tree is None:
        floor.use_nodes = True
    bg = floor.node_tree.nodes['Principled BSDF']
    bg.inputs['Base Color'].default_value = (.38, .41, .56, 1)
    bg.inputs['Roughness'].default_value = 1
    bg.inputs['Emission Color'].default_value = (.16, .17, .24, 1)
    bg.inputs['Emission Strength'].default_value = 1
    plane.materials.append(floor)
    add('Studio', 'Floor', plane).hide_set(True)
    scene.camera = add('Studio', 'Portrait', bpy.data.cameras.new('Portrait'))
    scene.camera.data.type = 'ORTHO'
    # Center the tips in projection. Both wings sit well behind the face.
    bpy.context.view_layer.update()
    direction = Vector((12, -44, 8))
    right = Vector((-direction.y, direction.x, 0)).normalized()
    wings = bpy.data.collections.get('Wings')
    subject = wings.objects if wings else scene.objects
    points = [obj.matrix_world @ v.co - center for obj in subject if obj.type == 'MESH'
              and obj.name != 'Floor' for v in obj.data.vertices]
    span = [right.dot(p) for p in points]
    center += right * ((min(span) + max(span)) / 2)
    scale = (max(span) - min(span)) * 1.18
    if wings:
        scale = max(29, scale)
    else:
        up = direction.cross(right).normalized()
        height = [up.dot(p) for p in points]
        center += up * ((min(height) + max(height)) / 2)
        scale = max(scale, (max(height) - min(height)) * 1.58)
    scene.camera.data.ortho_scale = scale
    aim(scene.camera, center + direction)
    for area in bpy.context.screen.areas:
        if area.type == 'VIEW_3D':
            view = area.spaces.active
            view.shading.type = 'MATERIAL'
            view.overlay.show_overlays = False
            view.region_3d.view_rotation = scene.camera.rotation_euler.to_quaternion()
            view.region_3d.view_location = center
            view.region_3d.view_distance = 24
            view.region_3d.view_perspective = 'ORTHO'


def build(ident):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.name = ident.title()
    if ident in ('reimu', 'marisa'):
        assets = LOCAL / 'tmp/bonnet-study/src/main/resources/assets/mcyukkuri'
        source = assets / f'{ident}-studio.json'
        folder = assets / 'textures/entity' / ident
        dest = LOCAL / 'previews/bonnet-study'
    else:
        source = SOURCE / f'{ident}.json'
        folder = SOURCE / 'textures' / ('' if ident == 'remilia' else ident)
        dest = OUT
    model = json.loads(source.read_text(encoding='utf-8'))
    add = assemble(scene, model, atlas_material(folder / 'neutral.png'))
    studio(scene, add)
    scene.render.filepath = str(dest / f'{ident}.png')
    bpy.ops.wm.save_as_mainfile(filepath=str(dest / f'{ident}.blend'))
    bpy.ops.render.render(write_still=True)


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    ids = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
    for species in ids or [s for s in ('remilia', 'flandre') if (SOURCE / f'{s}.json').is_file()]:
        build(species)
