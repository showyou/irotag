#!/usr/bin/env python3
"""Development-host validation of JVM local-image mapping and APDU wire fixtures.
Uses Pillow only here, never in the APK. Not Android picker/BitmapFactory/device execution.
"""
from pathlib import Path
import ctypes,ctypes.util,hashlib,json
from PIL import Image
ROOT=Path(__file__).resolve().parents[2]
report=ROOT/'verification/local-image-roundtrip.json';report.unlink(missing_ok=True)
wire=ROOT/'app/build/local-wire'; paths=sorted(wire.glob('packet-*.bin'))
assert [p.name for p in paths]==[f'packet-{i:03d}.bin' for i in range(128)], 'actual JVM fixture set missing/incomplete'
lib=ctypes.CDLL(ctypes.util.find_library('lzo2'))
fn=lib.lzo1x_decompress_safe
fn.argtypes=[ctypes.c_void_p,ctypes.c_size_t,ctypes.c_void_p,ctypes.POINTER(ctypes.c_size_t),ctypes.c_void_p];fn.restype=ctypes.c_int
cursor=0;packed=bytearray()
for region in range(4):
 for block in range(4):
  coded=bytearray();count=5 if block==3 else 9
  for fragment in range(count):
   p=paths[cursor].read_bytes();cursor+=1
   assert p[:2]==bytes([240,211]) and p[2]==region and p[3]==int(fragment==count-1)
   assert p[4]==len(p)-5 and p[5]==block and p[6]==fragment and 8<=len(p)<=257
   coded.extend(p[7:])
  n=1200 if block==3 else 2000;dest=ctypes.create_string_buffer(n);size=ctypes.c_size_t(n)
  source=ctypes.create_string_buffer(bytes(coded));rc=fn(source,len(coded),dest,ctypes.byref(size),None)
  assert rc==0 and size.value==n,(region,block,rc,size.value)
  packed.extend(dest.raw[:n])
assert len(packed)==28800
inverse={0:0,1:1,3:2,2:3,6:5,5:7};restored=bytearray(57600);pos=0
for y in range(240):
 for x in range(239,-1,-1):
  b=packed[pos//2];restored[y*240+x]=inverse[b>>4 if pos%2==0 else b&15];pos+=1
raster=(wire/'pixels.ids').read_bytes();assert bytes(restored)==raster
png=ROOT/'artwork/generated/portrait-6color.png'
with Image.open(png) as image:
 assert image.size==(240,240)
 data=image.convert('RGBA').tobytes()
 rgba=[tuple(data[i:i+4]) for i in range(0,len(data),4)]
allowed={(0,0,0):0,(255,255,255):1,(255,0,0):2,(255,255,0):3,(0,255,0):5,(0,160,64):5,(0,0,255):7,(0,80,255):7}
assert all(c[3]==255 for c in rgba)
expected=bytes(allowed[c[:3]] for c in rgba)
assert raster==expected==(ROOT/'artwork/generated/portrait-6color.ids').read_bytes()
baseline=json.loads((ROOT/'tools/poc_validation/transport-baseline.json').read_text())
for n,digest in baseline.items(): assert hashlib.sha256((ROOT/n).read_bytes()).hexdigest()==digest,n
result={'passed':True,'packet_count':128,'native_decoded_lzo_blocks':16,'full_pixels_matched':57600,
'prepared_png_sha256':hashlib.sha256(png.read_bytes()).hexdigest(),'logical_pixels_sha256':hashlib.sha256(raster).hexdigest(),
'scope':'Actual JVM local mapping and wire fixtures; independent host PNG decode and liblzo2 roundtrip',
'original_transport_sources_unchanged':True,'android_picker_and_bitmapfactory_device_test':'NOT RUN','physical_local_png_transfer':'NOT RUN'}
report.write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');print(json.dumps(result,ensure_ascii=False,indent=2))
