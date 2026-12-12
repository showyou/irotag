package jp.showyou.nfcapdutool

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ImageTransformTest {
    private val colors = intArrayOf(0, 1, 2, 3, 5, 7)
    private fun source(width: Int, height: Int, pixel: (Int, Int) -> Int = { x, y -> colors[(x + 2 * y) % 6] }) =
        ImageTransform.Source(width, height, IntArray(width * height) { pixel(it % width, it / width) })
    private fun rejected(action: () -> Unit) {
        try { action(); fail("Must reject") } catch (_: IllegalArgumentException) { }
    }
    private fun at(image: DemoImage.Raster, x: Int, y: Int) = image.colorIds[y * 240 + x]
    private fun assertSolid(image: DemoImage.Raster, id: Int) {
        assertEquals(57600, image.colorIds.size)
        assertTrue(image.colorIds.all { it == id })
    }

    @Test fun squareIdentityAcrossAllModes() {
        val input = source(240, 240)
        for (image in listOf(ImageTransform.fit(input), ImageTransform.stretch(input),
            ImageTransform.crop(input, ImageTransform.centeredCrop(input)))) {
            assertArrayEquals(input.colorIds, image.colorIds)
            assertNotSame(input.colorIds, image.colorIds)
        }
    }

    @Test fun landscapeFitCentersWhitePaddingAndKeepsRowOrder() {
        val image = ImageTransform.fit(source(480, 240) { _, y -> if (y < 120) 2 else 7 })
        for (y in 0 until 240) for (x in 0 until 240)
            assertEquals(if (y < 60 || y >= 180) 1 else if (y < 120) 2 else 7, at(image, x, y))
    }

    @Test fun portraitFitCentersWhitePaddingAndKeepsColumnOrder() {
        val image = ImageTransform.fit(source(240, 480) { x, _ -> if (x < 120) 5 else 3 })
        for (y in 0 until 240) for (x in 0 until 240)
            assertEquals(if (x < 60 || x >= 180) 1 else if (x < 120) 5 else 3, at(image, x, y))
    }

    @Test fun fitOddPaddingPlacesExtraPixelAtBottomOrRight() {
        val landscape = ImageTransform.fit(source(240, 239) { _, _ -> 2 })
        val portrait = ImageTransform.fit(source(239, 240) { _, _ -> 7 })
        for (i in 0 until 240) {
            assertEquals(2, at(landscape, i, 0)); assertEquals(2, at(landscape, i, 238))
            assertEquals(1, at(landscape, i, 239))
            assertEquals(7, at(portrait, 0, i)); assertEquals(7, at(portrait, 238, i))
            assertEquals(1, at(portrait, 239, i))
        }
    }

    @Test fun stretchUsesEntireNonSquareImageWithoutPadding() {
        val input = source(480, 120)
        val image = ImageTransform.stretch(input)
        for (y in 0 until 240) for (x in 0 until 240)
            assertEquals(input.colorIds[(y / 2) * 480 + 2 * x + 1], at(image, x, y))
    }

    @Test fun nearestNeighborDownsampleUsesPixelCentersNotEdges() {
        val input = source(720, 480)
        val image = ImageTransform.stretch(input)
        for (y in 0 until 240) for (x in 0 until 240)
            assertEquals(input.colorIds[(2 * y + 1) * 720 + 3 * x + 1], at(image, x, y))
    }

    @Test fun nonIntegralUpscaleHasExactCenterSamplingAndOnlySourceColors() {
        val input = source(7, 5)
        val image = ImageTransform.stretch(input)
        for (y in 0 until 240) for (x in 0 until 240) {
            val sx = ((x + 0.5) * 7 / 240).toInt()
            val sy = ((y + 0.5) * 5 / 240).toInt()
            assertEquals(input.colorIds[sy * 7 + sx], at(image, x, y))
        }
        assertTrue(image.colorIds.all { it in colors })
    }

    @Test fun stretchPreservesAsymmetricFourCornersAndOrientation() {
        val image = ImageTransform.stretch(source(2, 2) { x, y -> intArrayOf(0, 2, 5, 7)[y * 2 + x] })
        assertEquals(0, at(image, 0, 0)); assertEquals(2, at(image, 239, 0))
        assertEquals(5, at(image, 0, 239)); assertEquals(7, at(image, 239, 239))
    }

    @Test fun exactCropSelectsOffsetSquareWithoutChangingPixelOrder() {
        val input = source(480, 320)
        val image = ImageTransform.crop(input, ImageTransform.Crop(120, 40, 240))
        for (y in 0 until 240) for (x in 0 until 240)
            assertEquals(input.colorIds[(40 + y) * 480 + 120 + x], at(image, x, y))
    }

    @Test fun cropPanCanReachEverySourceCorner() {
        val input = source(480, 320) { x, y ->
            when { x == 0 && y == 0 -> 0; x == 479 && y == 0 -> 2
                x == 0 && y == 319 -> 5; x == 479 && y == 319 -> 7; else -> 1 }
        }
        for ((region, id) in listOf(ImageTransform.Crop(0, 0, 1) to 0,
            ImageTransform.Crop(479, 0, 1) to 2, ImageTransform.Crop(0, 319, 1) to 5,
            ImageTransform.Crop(479, 319, 1) to 7)) assertSolid(ImageTransform.crop(input, region), id)
    }

    @Test fun centeredCropUsesShorterSideAndZoom() {
        assertEquals(ImageTransform.Crop(80, 0, 320), ImageTransform.centeredCrop(source(480, 320)))
        assertEquals(ImageTransform.Crop(160, 80, 160), ImageTransform.centeredCrop(source(480, 320), 200))
        assertEquals(ImageTransform.Crop(220, 140, 40), ImageTransform.centeredCrop(source(480, 320), 800))
        assertEquals(ImageTransform.Crop(0, 80, 320), ImageTransform.centeredCrop(source(320, 480)))
    }

    @Test fun centeredCropFloorsSizeAndOffsetsWithMinimumOnePixel() {
        assertEquals(ImageTransform.Crop(1, 0, 5), ImageTransform.centeredCrop(source(8, 5)))
        assertEquals(ImageTransform.Crop(3, 2, 1), ImageTransform.centeredCrop(source(8, 5), 800))
        assertEquals(ImageTransform.Crop(0, 0, 1), ImageTransform.centeredCrop(source(1, 1), 800))
    }

    @Test fun invalidZoomRejectedWithoutCoercion() {
        val input = source(1, 1)
        for (zoom in intArrayOf(Int.MIN_VALUE, -1, 0, 99, 801, Int.MAX_VALUE))
            rejected { ImageTransform.centeredCrop(input, zoom) }
    }

    @Test fun invalidCropRectanglesIncludingOverflowRejected() {
        val input = source(480, 320)
        val regions = listOf(ImageTransform.Crop(-1, 0, 1), ImageTransform.Crop(0, -1, 1),
            ImageTransform.Crop(0, 0, 0), ImageTransform.Crop(0, 0, -1),
            ImageTransform.Crop(480, 0, 1), ImageTransform.Crop(0, 320, 1),
            ImageTransform.Crop(0, 0, 321), ImageTransform.Crop(241, 0, 240),
            ImageTransform.Crop(0, 81, 240), ImageTransform.Crop(Int.MAX_VALUE, 0, Int.MAX_VALUE),
            ImageTransform.Crop(0, Int.MAX_VALUE, Int.MAX_VALUE),
            ImageTransform.Crop(Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE))
        for (region in regions) rejected { ImageTransform.crop(input, region) }
    }

    @Test fun invalidSourceDimensionsRejectBeforePixelInspection() {
        val invalidPixels = intArrayOf(4)
        for ((width, height) in listOf(0 to 1, 1 to 0, -1 to 1, 1 to -1,
            8193 to 1, 1 to 8193, Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MIN_VALUE to Int.MIN_VALUE, 65536 to 65536))
            rejected { ImageTransform.Source(width, height, invalidPixels) }
    }

    @Test fun sourceCountMustExactlyMatchDimensions() {
        for (pixels in listOf(intArrayOf(), intArrayOf(0), IntArray(5)))
            rejected { ImageTransform.Source(2, 2, pixels) }
    }

    @Test fun invalidColorIdsRejectWithoutQuantization() {
        for (id in intArrayOf(Int.MIN_VALUE, -1, 4, 6, 8, 255, Int.MAX_VALUE))
            rejected { ImageTransform.Source(1, 1, intArrayOf(id)) }
        for (id in colors) assertSolid(ImageTransform.stretch(ImageTransform.Source(1, 1, intArrayOf(id))), id)
    }

    @Test fun sourcePixelLimitIsExactAndUsesWideArithmetic() {
        val maximum = source(2048, 2048) { _, _ -> 5 }
        assertEquals(ImageTransform.MAX_PIXELS, maximum.colorIds.size)
        assertSolid(ImageTransform.crop(maximum, ImageTransform.centeredCrop(maximum)), 5)
        rejected { ImageTransform.Source(2048, 2049, intArrayOf()) }
        rejected { ImageTransform.Source(8192, 8192, intArrayOf()) }
        val wide = source(8192, 512) { _, _ -> 2 }
        assertEquals(ImageTransform.MAX_PIXELS, wide.colorIds.size)
        assertSolid(ImageTransform.stretch(wide), 2)
    }

    @Test fun extremeAspectRatiosKeepAtLeastOneCenteredPixel() {
        val landscape = ImageTransform.fit(source(8192, 1) { _, _ -> 2 })
        val portrait = ImageTransform.fit(source(1, 8192) { _, _ -> 7 })
        for (y in 0 until 240) for (x in 0 until 240) {
            assertEquals(if (y == 119) 2 else 1, at(landscape, x, y))
            assertEquals(if (x == 119) 7 else 1, at(portrait, x, y))
        }
    }

    @Test fun singlePixelAllModesFillOutput() {
        val input = source(1, 1) { _, _ -> 3 }
        assertSolid(ImageTransform.fit(input), 3)
        assertSolid(ImageTransform.stretch(input), 3)
        assertSolid(ImageTransform.crop(input, ImageTransform.centeredCrop(input)), 3)
    }

    @Test fun outputsAreIndependentAndNeverModifySource() {
        val input = source(240, 240)
        val original = input.colorIds.copyOf()
        val outputs = listOf(ImageTransform.fit(input), ImageTransform.fit(input),
            ImageTransform.stretch(input), ImageTransform.crop(input, ImageTransform.Crop(0, 0, 240)))
        for (i in outputs.indices) {
            assertNotSame(input.colorIds, outputs[i].colorIds)
            for (j in 0 until i) assertNotSame(outputs[i].colorIds, outputs[j].colorIds)
        }
        outputs[0].colorIds.fill(7)
        assertArrayEquals(original, input.colorIds)
        outputs.drop(1).forEach { assertArrayEquals(original, it.colorIds) }
        input.colorIds.fill(3)
        outputs.drop(1).forEach { assertArrayEquals(original, it.colorIds) }
    }

    @Test fun editedCropExportsRealJvmPacketsAndPixels() {
        val input = source(480, 320) { x, y -> colors[((x / 40) + 2 * (y / 40)) % 6] }
        val image = ImageTransform.crop(input, ImageTransform.Crop(120, 40, 160))
        val expected = IntArray(240 * 240) { index ->
            val x = 120 + (((index % 240) + 0.5) * 160 / 240).toInt()
            val y = 40 + (((index / 240) + 0.5) * 160 / 240).toInt()
            colors[((x / 40) + 2 * (y / 40)) % 6]
        }
        assertArrayEquals(expected, image.colorIds)
        assertEquals(7, at(image, 0, 0)); assertEquals(2, at(image, 239, 0))
        assertEquals(7, at(image, 0, 239)); assertEquals(2, at(image, 239, 239))
        val profile = EinkyProtocol.Profile(240, 240, mapOf(0 to 0, 1 to 1, 2 to 3, 3 to 2, 5 to 6, 7 to 5))
        val packets = EinkyProtocol.packets(EinkyProtocol.encode(image.colorIds, profile))
        assertEquals(128, packets.size)
        val directory = File("build/edited-wire")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create edited-wire directory" }
        packets.forEachIndexed { i, bytes -> File(directory, "packet-%03d.bin".format(i)).writeBytes(bytes) }
        val pixels = File(directory, "pixels.ids")
        pixels.writeBytes(ByteArray(image.colorIds.size) { image.colorIds[it].toByte() })
        assertArrayEquals(ByteArray(expected.size) { expected[it].toByte() }, pixels.readBytes())
        packets.forEachIndexed { i, bytes ->
            assertArrayEquals(bytes, File(directory, "packet-%03d.bin".format(i)).readBytes())
        }
    }
}
