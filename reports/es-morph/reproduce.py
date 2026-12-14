import json
import struct
from pathlib import Path


folder = Path(__file__).resolve().parent
for sparse in (True, False):
    binary = struct.pack('<9f', 0, 0, 0, 1, 0, 0, 0, 1, 0)
    views = [{'buffer': 0, 'byteLength': 36, 'target': 34962}]
    position = {'componentType': 5126, 'type': 'VEC3', 'count': 3, 'min': [0, 0, 0]}
    morph = dict(position, max=[0, 0, 1])
    if sparse:
        binary += struct.pack('<B3x3f', 2, 0, 0, 1)
        views.extend([{'buffer': 0, 'byteOffset': 36, 'byteLength': 1},
                      {'buffer': 0, 'byteOffset': 40, 'byteLength': 12}])
        morph['sparse'] = {'count': 1, 'indices': {'bufferView': 1, 'componentType': 5121}, 'values': {'bufferView': 2}}
    else:
        binary += struct.pack('<9f', 0, 0, 0, 0, 0, 0, 0, 0, 1)
        views.append({'buffer': 0, 'byteOffset': 36, 'byteLength': 36, 'target': 34962})
        morph['bufferView'] = 1
    scene = {'asset': {'version': '2.0'}, 'scene': 0, 'scenes': [{'nodes': [0]}], 'nodes': [{'mesh': 0}],
             'meshes': [{'name': 'Triangle', 'primitives': [{'attributes': {'POSITION': 0}, 'targets': [{'POSITION': 1}]}],
                         'extras': {'targetNames': ['Raise']}, 'weights': [0]}],
             'buffers': [{'byteLength': len(binary)}], 'bufferViews': views,
             'accessors': [dict(position, bufferView=0, max=[1, 1, 0]), morph]}
    payload = json.dumps(scene, separators=(',', ':')).encode()
    payload += b' ' * (-len(payload) % 4)
    header = struct.pack('<4sIII4s', b'glTF', 2, 28 + len(payload) + len(binary), len(payload), b'JSON')
    (folder / ('sparse.glb' if sparse else 'dense.glb')).write_bytes(
        header + payload + struct.pack('<I4s', len(binary), b'BIN\0') + binary)
