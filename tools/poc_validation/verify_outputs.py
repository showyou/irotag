#!/usr/bin/env python3
"""Validate JVM-generated LZO fixtures against system liblzo2; export exact raster previews.
Build/development host only, never shipped or loaded into Android. No network calls.
"""
from pathlib import Path
import ctypes
import ctypes.util
import hashlib
import json
import struct
import zlib
ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "verification"
OUT.mkdir(exist_ok=True)
report = OUT / "poc-native-codec.txt"
report.unlink(missing_ok=True)
(OUT / "portrait-wire-roundtrip.txt").unlink(missing_ok=True)
name = ctypes.util.find_library("lzo2")
if not name:
    raise RuntimeError("Build-host liblzo2 not found; do not claim native interoperability")
lib = ctypes.CDLL(name)
fn = lib.lzo1x_decompress_safe
fn.argtypes = [ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, ctypes.POINTER(ctypes.c_size_t), ctypes.c_void_p]
fn.restype = ctypes.c_int
fixture_dir = ROOT / "app/build/poc-fixtures"
fixtures = sorted(fixture_dir.glob("*.lzo"))
assert fixtures, "No actual JVM .lzo output found"
lengths = set()
for p in fixtures:
    raw = p.with_suffix(".raw").read_bytes()
    coded = p.read_bytes()
    source = ctypes.create_string_buffer(coded)
    dest = ctypes.create_string_buffer(len(raw))
    size = ctypes.c_size_t(len(raw))
    rc = fn(source, len(coded), dest, ctypes.byref(size), None)
    assert rc == 0 and size.value == len(raw) and dest.raw[:size.value] == raw, (p.name, rc, size.value)
    lengths.add(len(raw))
assert {4,18,19,238,239,273,274,528,1200,2000} <= lengths, lengths

def chunk(kind, payload):
    return struct.pack(">I", len(payload)) + kind + payload + struct.pack(">I", zlib.crc32(kind + payload))

images=[]
for name in ("icon", "calibration", "portrait"):
    p = ROOT / "app/build/poc-previews" / (name + ".ppm")
    data = p.read_bytes()
    header = b"P6\n240 240\n255\n"
    assert data.startswith(header), (p, data[:30])
    rgb = data[len(header):]
    assert len(rgb) == 240*240*3
    rows = b"".join(b"\x00" + rgb[y*720:(y+1)*720] for y in range(240))
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR",struct.pack(">IIBBBBB",240,240,8,2,0,0,0))
    png += chunk(b"IDAT",zlib.compress(rows)) + chunk(b"IEND",b"")
    dest = OUT / ("einky-poc-"+name+".png")
    dest.write_bytes(png)
    images.append({"path":str(dest.relative_to(ROOT)),"sha256":hashlib.sha256(png).hexdigest()})

# Independent native decode of every actual portrait fragment (no NFC).
wire = ROOT / 'app/build/portrait-wire'
paths = sorted(wire.glob('packet-*.bin'))
assert len(paths) == 128
cursor = 0
whole = bytearray()
for region in range(4):
    for block in range(4):
        coded = bytearray()
        count = 5 if block == 3 else 9
        for fragment in range(count):
            packet = paths[cursor].read_bytes(); cursor += 1
            assert packet[:2] == bytes([240,211])
            assert packet[2] == region and packet[3] == int(fragment == count-1)
            assert packet[4] == len(packet)-5 and packet[5] == block and packet[6] == fragment
            assert 8 <= len(packet) <= 257
            coded.extend(packet[7:])
        n = 1200 if block == 3 else 2000
        source = ctypes.create_string_buffer(bytes(coded))
        dest = ctypes.create_string_buffer(n); size = ctypes.c_size_t(n)
        rc = fn(source,len(coded),dest,ctypes.byref(size),None)
        assert rc == 0 and size.value == n, (region,block,rc,size.value)
        whole.extend(dest.raw[:n])
assert len(whole) == 28800
# Scan model is inferred from the previous user photo, not a physical run.
inverse = {0:0,1:1,3:2,2:3,6:5,5:7}
restored = bytearray(57600)
position = 0
for y in range(240):
    for x in range(239,-1,-1):
        packed = whole[position//2]
        nibble = packed >> 4 if position%2 == 0 else packed % 16
        restored[y*240+x] = inverse[nibble]
        position += 1
prepared = (ROOT/'artwork/generated/portrait-6color.ids').read_bytes()
assert bytes(restored) == prepared == (wire/'pixels.ids').read_bytes()
palette = {0:(0,0,0),1:(255,255,255),2:(255,0,0),3:(255,255,0),5:(0,160,64),7:(0,80,255)}
ppm = (ROOT/'app/build/poc-previews/portrait.ppm').read_bytes()
assert ppm == b'P6\n240 240\n255\n' + bytes(c for v in prepared for c in palette[v])
wire_text = '128 JVM packets: framing checked; 16 LZO blocks decoded with liblzo2\n'
wire_text += 'All 57600 reconstructed color IDs equal prepared portrait; Kotlin RGB preview matches\n'
wire_text += 'Photo-inferred scan model; corrected physical display: NOT RUN\n'
(OUT/'portrait-wire-roundtrip.txt').write_text(wire_text)
print(wire_text)

text = "JVM-generated LZO1X literal streams: native lzo1x_decompress_safe OK\n"
text += "Verified lengths: " + ",".join(map(str,sorted(lengths))) + "\n"
text += "Firmware acceptance/NFC transfer/display: NOT RUN\n"
text += "Previews: actual Kotlin raster data, not Android screenshots or E-Ink observations\n"
text += json.dumps(images,ensure_ascii=False,indent=2)+"\n"
report.write_text(text)
print(text)
