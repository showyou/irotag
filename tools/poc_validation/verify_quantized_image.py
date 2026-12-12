#!/usr/bin/env python3
"""Independent PNG/geometry/quantization/wire oracle. Host-only, not Android/panel QA."""
from pathlib import Path
import ctypes
import ctypes.util
import hashlib
import json
from PIL import Image
ROOT = Path(__file__).resolve().parents[2]
REPORT = ROOT / 'verification/quantized-image-roundtrip.json'
REPORT.unlink(missing_ok=True)
PALETTE = [(0, (0, 0, 0)), (1, (255, 255, 255)), (2, (255, 0, 0)),
           (3, (255, 255, 0)), (5, (0, 160, 64)), (7, (0, 80, 255))]
ALIASES = {(0, 255, 0): (0, 160, 64), (0, 0, 255): (0, 80, 255)}
with Image.open(ROOT / 'app/build/quantized-source.png') as png:
    assert png.size == (380, 260)
    rgba = png.convert('RGBA')
    assert all(alpha == 255 for alpha in rgba.tobytes()[3::4])
    original = rgba.convert('RGB')
rgb_bytes = original.tobytes()
allowed = {rgb for _, rgb in PALETTE} | set(ALIASES)
assert any(tuple(rgb_bytes[i:i+3]) not in allowed for i in range(0, len(rgb_bytes), 3))
nearest = Image.Resampling.NEAREST
images = {'crop': original.crop((52, 18, 272, 238)).resize((240, 240), nearest),
          'stretch': original.resize((240, 240), nearest)}
fit = Image.new('RGB', (240, 240), 'white')
fit_height = original.height * 240 // original.width
fit.paste(original.resize((240, fit_height), nearest), (0, (240 - fit_height) // 2))
images['fit'] = fit


def quantize(image, dither):
    # Full-image error grid differs from Kotlin's rolling-row implementation.
    width, height = image.size
    errors = [[[0.0, 0.0, 0.0] for _ in range(width)] for _ in range(height)] if dither else None
    output = bytearray()
    for y in range(height):
        for x in range(width):
            pixel = image.getpixel((x, y))
            pixel = ALIASES.get(pixel, pixel)
            adjusted = [min(255.0, max(0.0, float(pixel[c]) + (errors[y][x][c] if dither else 0.0))) for c in range(3)]
            index = min(range(len(PALETTE)), key=lambda i: sum((adjusted[c] - PALETTE[i][1][c]) ** 2 for c in range(3)))
            color_id, rgb = PALETTE[index]
            output.append(color_id)
            if dither:
                for nx, ny, weight in [(x + 1, y, 7 / 16), (x - 1, y + 1, 3 / 16),
                                       (x, y + 1, 5 / 16), (x + 1, y + 1, 1 / 16)]:
                    if 0 <= nx < width and ny < height:
                        for c in range(3):
                            errors[ny][nx][c] += (adjusted[c] - rgb[c]) * weight
    return bytes(output)


lib = ctypes.CDLL(ctypes.util.find_library('lzo2'))
decode = lib.lzo1x_decompress_safe
decode.argtypes = [ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, ctypes.POINTER(ctypes.c_size_t), ctypes.c_void_p]
decode.restype = ctypes.c_int


def restore_wire(path):
    paths = sorted(path.glob('packet-*.bin'))
    assert [p.name for p in paths] == [f'packet-{i:03d}.bin' for i in range(128)]
    packed = bytearray()
    cursor = 0
    for region in range(4):
        for block in range(4):
            coded = bytearray()
            fragments = 5 if block == 3 else 9
            for fragment in range(fragments):
                packet = paths[cursor].read_bytes(); cursor += 1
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
    result = bytearray(57600)
    position = 0
    for y in range(240):
        for x in range(239, -1, -1):
            value = packed[position // 2]
            result[y * 240 + x] = inverse[value >> 4 if position % 2 == 0 else value % 16]
            position += 1
    return bytes(result)


results = {}
for geometry, image in images.items():
    for reduction in ['nearest', 'floyd_steinberg']:
        name = f'{geometry}-{reduction}'
        expected = quantize(image, reduction == 'floyd_steinberg')
        actual = (ROOT / f'app/build/quantized-outputs/{name}.ids').read_bytes()
        assert len(actual) == 57600 and actual == expected, name
        values = {'pixels_matched': len(actual), 'logical_sha256': hashlib.sha256(actual).hexdigest()}
        if geometry == 'crop':
            assert restore_wire(ROOT / f'app/build/quantized-wire/{reduction}') == actual
            values['wire'] = {'packets': 128, 'native_lzo_blocks': 16, 'pixels_matched': 57600}
        preview = Image.frombytes('P', (240, 240), actual)
        palette = [255] * 768
        for color_id, rgb in PALETTE: palette[color_id * 3:color_id * 3 + 3] = rgb
        preview.putpalette(palette)
        preview.convert('RGB').save(ROOT / f'verification/quantized-{name}-host.png')
        results[name] = values
    a = (ROOT / f'app/build/quantized-outputs/{geometry}-nearest.ids').read_bytes()
    b = (ROOT / f'app/build/quantized-outputs/{geometry}-floyd_steinberg.ids').read_bytes()
    assert a != b, 'Dither control must actually change this general-color fixture'
result = {'passed': True, 'results': results,
          'scope': 'Real PNG -> host ImageIO -> actual OriginalImage geometry -> optional PaletteQuantizer -> actual codec; independent Pillow geometry, Python full-error-grid quantizer, native liblzo2',
          'android_picker_bitmapfactory_editor_nfc_panel': 'NOT RUN'}
REPORT.write_text(json.dumps(result, ensure_ascii=False, indent=2) + chr(10))
print(json.dumps(result, ensure_ascii=False, indent=2))
