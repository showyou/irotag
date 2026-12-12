#!/usr/bin/env python3
"""Independently check real JVM edit output and packets. Host only, not an Android UI test."""
from pathlib import Path
import ctypes
import ctypes.util
import hashlib
import json
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
REPORT = ROOT / 'verification/edited-image-roundtrip.json'
REPORT.unlink(missing_ok=True)
wire = ROOT / 'app/build/edited-wire'
paths = sorted(wire.glob('packet-*.bin'))
assert [p.name for p in paths] == [f'packet-{i:03d}.bin' for i in range(128)]
lib = ctypes.CDLL(ctypes.util.find_library('lzo2'))
decode = lib.lzo1x_decompress_safe
decode.argtypes = [ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, ctypes.POINTER(ctypes.c_size_t), ctypes.c_void_p]
decode.restype = ctypes.c_int
packed = bytearray()
cursor = 0
for region in range(4):
    for block in range(4):
        coded = bytearray()
        fragments = 5 if block == 3 else 9
        for fragment in range(fragments):
            packet = paths[cursor].read_bytes()
            cursor += 1
            assert packet[:2] == bytes([240, 211])
            assert packet[2] == region and packet[3] == int(fragment == fragments - 1)
            assert packet[4] == len(packet) - 5 and packet[5:7] == bytes([block, fragment])
            assert 8 <= len(packet) <= 257
            coded.extend(packet[7:])
        size = 1200 if block == 3 else 2000
        destination = ctypes.create_string_buffer(size)
        output_size = ctypes.c_size_t(size)
        source = ctypes.create_string_buffer(bytes(coded))
        assert decode(source, len(coded), destination, ctypes.byref(output_size), None) == 0
        assert output_size.value == size
        packed.extend(destination.raw[:size])
assert len(packed) == 28800
inverse = {0: 0, 1: 1, 3: 2, 2: 3, 6: 5, 5: 7}
restored = bytearray(57600)
position = 0
for y in range(240):
    for x in range(239, -1, -1):
        value = packed[position // 2]
        restored[y * 240 + x] = inverse[value >> 4 if position % 2 == 0 else value & 15]
        position += 1
assert bytes(restored) == (wire / 'pixels.ids').read_bytes()
palette = {(0, 0, 0): 0, (255, 255, 255): 1, (255, 0, 0): 2,
           (255, 255, 0): 3, (0, 160, 64): 5, (0, 80, 255): 7}
with Image.open(ROOT / 'app/build/edited-source.png') as png:
    original = png.convert('RGB')
assert original.size == (480, 320)
nearest = Image.Resampling.NEAREST
expected = {
    'crop': original.crop((120, 40, 280, 200)).resize((240, 240), nearest),
    'stretch': original.resize((240, 240), nearest),
}
fit = Image.new('RGB', (240, 240), 'white')
fit.paste(original.resize((240, 160), nearest), (0, 40))
expected['fit'] = fit
results = {}
for mode, image in expected.items():
    rgb = image.tobytes()
    pixels = bytes(palette[tuple(rgb[i:i+3])] for i in range(0, len(rgb), 3))
    actual = (ROOT / f'app/build/edited-outputs/{mode}.ids').read_bytes()
    assert actual == pixels, mode
    results[mode] = {'pixels_matched': len(pixels), 'logical_sha256': hashlib.sha256(actual).hexdigest()}
    if mode == 'crop':
        assert actual == bytes(restored)
    image.save(ROOT / f'verification/edited-{mode}-host.png')
result = {'passed': True, 'modes': results, 'crop_wire': {'packet_count': cursor,
          'native_decoded_lzo_blocks': 16, 'full_pixels_matched': len(restored)},
          'scope': 'Real host ImageIO PNG decode -> JVM exact-color map/transform; independent Pillow nearest+native liblzo2',
          'android_bitmapfactory_picker_editor_nfc': 'NOT RUN'}
REPORT.write_text(json.dumps(result, ensure_ascii=False, indent=2) + chr(10))
print(json.dumps(result, ensure_ascii=False, indent=2))
