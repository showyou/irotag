package jp.showyou.nfcapdutool

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class OriginalImageTest {
    private val ids = intArrayOf(0, 1, 2, 3, 5, 7)
    private fun prepared(w: Int, h: Int): OriginalImage = OriginalImage(w, h,
        IntArray(w * h) { DemoImage.rgb(ids[((it % w) / 7 + 2 * (it / w) / 9) % 6]) })
    private fun reject(reason: LocalImagePixels.Reason? = null, action: () -> Unit) {
        try { action(); fail("Must reject") } catch (error: IllegalArgumentException) {
            if (reason != null) assertEquals(reason, (error as LocalImagePixels.Rejected).reason)
        }
    }

    @Test fun newEditSpecDefaultsToReductionOff() {
        assertEquals(PaletteQuantizer.Mode.OFF, ImageEditSpec(0, ImageTransform.Crop(0, 0, 1)).quantization)
    }

    @Test fun offNeverApproximatesEvenColorsOutsideCrop() {
        val source = OriginalImage(2, 1, intArrayOf(0xffffffff.toInt(), 0xfffefefe.toInt()))
        assertFalse(source.isPrepared)
        reject(LocalImagePixels.Reason.COLOR) { source.render(0, ImageTransform.Crop(0, 0, 1)) }
        assertTrue(source.render(0, ImageTransform.Crop(0, 0, 1), PaletteQuantizer.Mode.NEAREST).colorIds.all { it == 1 })
        reject(LocalImagePixels.Reason.COLOR) { source.render(0, ImageTransform.Crop(0, 0, 1)) }
    }

    @Test fun preparedModesExactlyMatchPreviousReleaseAndAllReductionSettings() {
        val source = prepared(371, 257)
        val old = LocalImagePixels.fromEditableArgb(source.width, source.height, source.argb)
        val region = ImageTransform.Crop(41, 19, 210)
        val expected = listOf(ImageTransform.crop(old, region), ImageTransform.fit(old), ImageTransform.stretch(old))
        for (mode in 0..2) for (quantization in PaletteQuantizer.Mode.entries) {
            val actual = source.render(mode, region, quantization)
            assertArrayEquals(expected[mode].colorIds, actual.colorIds)
            assertNotSame(old.colorIds, actual.colorIds)
        }
    }

    @Test fun brightAliasesKeepTheirLogicalIdsEvenWithDither() {
        val source = OriginalImage(2, 1, intArrayOf(0xff00ff00.toInt(), 0xff0000ff.toInt()))
        assertTrue(source.isPrepared)
        for (mode in PaletteQuantizer.Mode.entries) {
            val pixels = source.render(2, source.centeredCrop(), mode).colorIds
            assertEquals(5, pixels[0]); assertEquals(7, pixels[239])
        }
    }

    @Test fun outputDoesNotModifyOriginalOrBecomeNextOriginal() {
        val source = OriginalImage(2, 2, intArrayOf(0xffb6a697.toInt(), 0xff103578.toInt(), 0xff787878.toInt(), 0xffedbba1.toInt()))
        val before = source.argb.copyOf()
        val first = source.render(2, source.centeredCrop(), PaletteQuantizer.Mode.NEAREST)
        val copy = first.colorIds.copyOf()
        val other = source.render(2, source.centeredCrop(), PaletteQuantizer.Mode.FLOYD_STEINBERG)
        assertNotSame(first.colorIds, other.colorIds)
        assertArrayEquals(before, source.argb)
        assertArrayEquals(copy, source.render(2, source.centeredCrop(), PaletteQuantizer.Mode.NEAREST).colorIds)
        first.colorIds.fill(0)
        assertArrayEquals(before, source.argb)
    }

    @Test fun boundedDimensionsCountAndOpacityAreValidated() {
        for ((w, h) in listOf(0 to 1, 1 to -1, 8193 to 1, Int.MAX_VALUE to Int.MAX_VALUE, 2048 to 2049))
            reject(LocalImagePixels.Reason.EDIT_SIZE) { OriginalImage(w, h, intArrayOf()) }
        reject(LocalImagePixels.Reason.PIXELS) { OriginalImage(2, 2, intArrayOf(0xffffffff.toInt())) }
        for (color in intArrayOf(0, 0x7fffffff, 0xfeffffff.toInt()))
            reject(LocalImagePixels.Reason.ALPHA) { OriginalImage(1, 1, intArrayOf(color)) }
        reject(LocalImagePixels.Reason.ALPHA) { OriginalImage(2, 1, intArrayOf(0xffffffff.toInt(), 0)) }
    }

    @Test fun geometryRejectsInvalidArgumentsAndMatchesPriorZoom() {
        val source = prepared(371, 257)
        val old = LocalImagePixels.fromEditableArgb(source.width, source.height, source.argb)
        for (zoom in intArrayOf(100, 101, 200, 799, 800))
            assertEquals(ImageTransform.centeredCrop(old, zoom), source.centeredCrop(zoom))
        for (zoom in intArrayOf(Int.MIN_VALUE, -1, 0, 99, 801, Int.MAX_VALUE)) reject { source.centeredCrop(zoom) }
        for (mode in intArrayOf(-1, 3, Int.MAX_VALUE)) reject { source.render(mode, source.centeredCrop()) }
        for (region in listOf(ImageTransform.Crop(-1, 0, 1), ImageTransform.Crop(0, -1, 1),
            ImageTransform.Crop(0, 0, 0), ImageTransform.Crop(370, 256, 2),
            ImageTransform.Crop(Int.MAX_VALUE, 0, Int.MAX_VALUE))) reject { source.render(0, region) }
    }

    @Test fun extremeAspectRatiosAndSinglePixelsMatchPriorFit() {
        for ((w, h) in listOf(8192 to 1, 1 to 8192, 1 to 1, 240 to 239, 239 to 240)) {
            val source = prepared(w, h)
            val old = LocalImagePixels.fromEditableArgb(w, h, source.argb)
            assertArrayEquals(ImageTransform.fit(old).colorIds, source.render(1, source.centeredCrop()).colorIds)
        }
    }

    @Test fun realHostPngDecodeExportsAllGeometryAndOptionalReductionResultsAndWire() {
        // Reflection keeps java.awt/ImageIO host-only, never an Android dependency.
        val w = 380; val h = 260
        val aliases = intArrayOf(0xff000000.toInt(), 0xffffffff.toInt(), 0xffff0000.toInt(), 0xffffff00.toInt(),
            0xff00ff00.toInt(), 0xff00a040.toInt(), 0xff0000ff.toInt(), 0xff0050ff.toInt())
        val pixels = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (y < 24) aliases[(x / 40) % aliases.size]
            else if (y in 80..111) { val v = x * 255 / (w - 1); 0xff000000.toInt() or (v shl 16) or (v shl 8) or v }
            else 0xff000000.toInt() or (((x * 13 + y * 3) % 256) shl 16) or
                (((x * 5 + y * 17) % 256) shl 8) or ((x * 11 + y * 7) % 256)
        }
        val cls = Class.forName("java.awt.image.BufferedImage")
        val image = cls.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .newInstance(w, h, 2)
        cls.getMethod("setRGB", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, IntArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .invoke(image, 0, 0, w, h, pixels, 0, w)
        val png = File("build/quantized-source.png"); check(png.parentFile.isDirectory || png.parentFile.mkdirs())
        val imageIo = Class.forName("javax.imageio.ImageIO")
        assertEquals(true, imageIo.getMethod("write", Class.forName("java.awt.image.RenderedImage"), String::class.java, File::class.java)
            .invoke(null, image, "png", png))
        LocalImagePixels.validatePngBytes(png.readBytes(), allowResize = true)
        val decoded = imageIo.getMethod("read", File::class.java).invoke(null, png)
        val argb = cls.getMethod("getRGB", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, IntArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .invoke(decoded, 0, 0, w, h, null, 0, w) as IntArray
        assertArrayEquals(pixels, argb)
        val original = OriginalImage(w, h, argb)
        assertFalse(original.isPrepared)
        val region = ImageTransform.Crop(52, 18, 220)
        val profile = EinkyProtocol.Profile(240, 240, mapOf(0 to 0, 1 to 1, 2 to 3, 3 to 2, 5 to 6, 7 to 5))
        for (mode in 0..2) {
            reject(LocalImagePixels.Reason.COLOR) { original.render(mode, region) }
            for (reduction in listOf(PaletteQuantizer.Mode.NEAREST, PaletteQuantizer.Mode.FLOYD_STEINBERG)) {
                val raster = original.render(mode, region, reduction)
                val name = listOf("crop", "fit", "stretch")[mode] + "-" + reduction.name.lowercase()
                val out = File("build/quantized-outputs/$name.ids"); check(out.parentFile.isDirectory || out.parentFile.mkdirs())
                out.writeBytes(ByteArray(raster.colorIds.size) { raster.colorIds[it].toByte() })
                if (mode == 0) {
                    val dir = File("build/quantized-wire/${reduction.name.lowercase()}"); check(dir.isDirectory || dir.mkdirs())
                    val packets = EinkyProtocol.packets(EinkyProtocol.encode(raster.colorIds, profile))
                    assertEquals(128, packets.size)
                    packets.forEachIndexed { index, bytes -> File(dir, "packet-%03d.bin".format(index)).writeBytes(bytes) }
                }
            }
        }
    }
}
