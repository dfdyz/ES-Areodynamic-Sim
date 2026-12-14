import json
import struct
from pathlib import Path

import bpy


target = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/es_areo_sim/es/sources/j10c.glb'
target.parent.mkdir(parents=True, exist_ok=True)
rig = bpy.data.objects['J-10C Rig']
for obj in list(bpy.data.objects):
    if obj.type == 'MESH' and obj.data.shape_keys is None:
        bpy.data.objects.remove(obj, do_unlink=True)
for track in rig.animation_data.nla_tracks:
    strip = track.strips[0]
    strip.frame_start = 1
    strip.action_frame_end = strip.action.frame_range[1]
    strip.frame_end = strip.action_frame_end
bpy.context.scene.frame_set(1)
bpy.ops.export_scene.gltf(filepath=str(target), export_format='GLB', export_animation_mode='NLA_TRACKS',
                          export_morph=True, export_morph_normal=False, export_try_sparse_sk=False,
                          export_try_omit_sparse_sk=False, export_force_sampling=True,
                          export_optimize_animation_size=True, export_anim_slide_to_zero=True)
data = target.read_bytes()
size = struct.unpack_from('<I', data, 12)[0]
model = json.loads(data[20:20 + size])
for material in model['materials']:
    material.pop('emissiveTexture', None)
    material.pop('emissiveFactor', None)
    if 'extensions' in material:
        material['extensions'].pop('KHR_materials_emissive_strength', None)
        if not material['extensions']:
            del material['extensions']
assert len(model['animations']) == 4 and len(model['meshes']) == 1 and len(model['meshes'][0]['weights']) == 36
used = set()
for animation in model['animations']:
    samplers = animation['samplers']
    channels = [channel for channel in animation['channels']
                if model['accessors'][samplers[channel['sampler']]['input']]['count'] > 2]
    joints = {channel['target']['node'] for channel in channels}
    assert joints and not joints.intersection(used)
    used.update(joints)
    animation['channels'] = channels
    animation['samplers'] = [samplers[channel['sampler']] for channel in channels]
    for index, channel in enumerate(channels):
        channel['sampler'] = index
    print(animation['name'], len(channels), model['accessors'][animation['samplers'][0]['input']]['max'])
payload = json.dumps(model, separators=(',', ':')).encode()
payload += b' ' * (-len(payload) % 4)
binary = data[20 + size:]
target.write_bytes(struct.pack('<4sIII4s', b'glTF', 2, 20 + len(payload) + len(binary), len(payload), b'JSON')
                   + payload + binary)
