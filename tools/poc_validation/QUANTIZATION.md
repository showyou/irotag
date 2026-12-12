# Optional quantization oracle specification

## Scope and entry point
`verify_quantized_image.py` runs only on the development host using the existing project-local Pillow environment. It is not bundled into the APK and does not install or change system packages.

```sh
./tools/build.sh > verification/build-0.8.0-poc.log 2>&1
.tools/image-venv/bin/python tools/poc_validation/verify_quantized_image.py
```

The JUnit `OriginalImageTest.realHostPngDecodeExportsAllGeometryAndOptionalReductionResultsAndWire` writes a real opaque 380×260 PNG with asymmetric RGB gradients, grayscale and exact/alias color stripes, reads it back with host ImageIO, validates the PNG envelope and passes decoded ARGB to the actual production `OriginalImage` and `PaletteQuantizer` classes. Java ImageIO/AWT are accessed through test-only reflection and are not Android runtime dependencies.

## Fixtures and outputs
- `app/build/quantized-source.png`: generated non-private source fixture, not a user photo.
- `app/build/quantized-outputs/{crop,fit,stretch}-{nearest,floyd_steinberg}.ids`: actual Kotlin row-major logical IDs, exactly 240×240 bytes each.
- `app/build/quantized-wire/{nearest,floyd_steinberg}/packet-%03d.bin`: actual codec's 128 packets for each crop output.
- `verification/quantized-image-roundtrip.json`: generated only after all oracle assertions succeed; deleted before each run to avoid stale success.
- `verification/quantized-*-host.png`: canonical RGB illustrations of actual Kotlin output; NOT Android screen or physical panel captures.

## Independent comparison
Pillow independently decodes the actual PNG. Crop rectangle is x52/y18/size220; fit uses proportional integer floor dimensions and centered white padding (odd extra padding right/bottom); stretch uses all pixels. Pillow nearest-center sampling yields each 240×240 ARGB input to the Python oracle.

The fixed palette is ID0=#000000, 1=#FFFFFF, 2=#FF0000, 3=#FFFF00, 5=#00A040, 7=#0050FF. Bright green #00FF00 and blue #0000FF normalize to their established canonical logical colors before approximate conversion. Nearest distance is the sum of three squared sRGB byte differences, with ties taking the first of IDs0,1,2,3,5,7.

Floyd–Steinberg scans left→right and top→bottom, clamps adjusted components to [0,255] and spreads adjusted-minus-selected residual to right7/16, down-left3/16, down5/16, down-right1/16. Python stores a full-image error grid rather than copying Kotlin's two rolling rows, giving a structurally different implementation. All six geometry/reduction combinations must agree for every pixel. Both reduction modes must differ on this general-color fixture, making a no-op dither implementation fail.

The wire oracle checks every fragment's header, region, block, fragment, terminal flag and lengths; native liblzo2 independently decompresses all 16 blocks. It reverses nibbles using the known panel-scan contract (top→bottom rows and right→left columns) and compares all 57,600 pixels for each reduction mode. No image/color correction is applied after encoding.

## Separate contracts and limits
OFF defaults, strict whole-original color rejection, aliases, alpha, dimensional bounds, nonmutation, independent arrays and prepared-image agreement with 0.7.0 are covered by JUnit. The original prepared-PNG and old edited-image wire oracles remain separate regressions. Fixed transport source hashes must remain unchanged.

None of these checks prove Android BitmapFactory/picker/widget/lifecycle/OOM behavior, installation, NFC firmware acceptance, visual quality, or real panel color. Those remain separate device/user-review gates. New inputs start reduction OFF and dither OFF; enabling them always remains an explicit editor decision.
