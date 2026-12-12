package jp.showyou.nfcapdutool

import org.junit.Assert.*
import org.junit.Test

class PaletteQuantizerTest {
    // Independent literal palette: do not derive the nearest oracle from production helpers.
    private val ids = intArrayOf(0, 1, 2, 3, 5, 7)
    private val colors = intArrayOf(
        0xff000000.toInt(), 0xffffffff.toInt(), 0xffff0000.toInt(),
        0xffffff00.toInt(), 0xff00a040.toInt(), 0xff0050ff.toInt()
    )
    private val aliases = intArrayOf(0xff00ff00.toInt(), 0xff0000ff.toInt())

    @Test fun exactIdAcceptsOnlyTheEightOpaqueColors() {
        for (i in ids.indices) assertEquals(ids[i], PaletteQuantizer.exactId(colors[i]))
        assertEquals(5, PaletteQuantizer.exactId(aliases[0]))
        assertEquals(7, PaletteQuantizer.exactId(aliases[1]))
        for (color in colors + aliases) {
            for (alpha in intArrayOf(0, 1, 127, 254)) {
                assertNull(PaletteQuantizer.exactId((color and 0xffffff) or (alpha shl 24)))
            }
        }
        for (color in intArrayOf(rgb(1, 0, 0), rgb(254, 255, 255), rgb(0, 159, 64), rgb(0, 80, 254))) {
            assertNull(PaletteQuantizer.exactId(color))
        }
    }

    @Test fun defaultAndExplicitOffNeverApproximateEvenAnAlmostExactColor() {
        for (color in intArrayOf(rgb(1, 0, 0), rgb(254, 255, 255), rgb(0, 159, 64), rgb(0, 80, 254))) {
            rejection(LocalImagePixels.Reason.COLOR) { PaletteQuantizer.convert(1, 1, intArrayOf(color)) }
            rejection(LocalImagePixels.Reason.COLOR) {
                PaletteQuantizer.convert(1, 1, intArrayOf(color), PaletteQuantizer.Mode.OFF)
            }
        }
        assertArrayEquals(ids, PaletteQuantizer.convert(3, 2, colors).colorIds)
    }

    @Test fun preparedImagesAndAliasesKeepTheirLogicalIdsInEveryMode() {
        val source = IntArray(8 * 7) { (colors + aliases)[it % 8] }
        val expected = IntArray(source.size) { intArrayOf(0, 1, 2, 3, 5, 7, 5, 7)[it % 8] }
        for (mode in PaletteQuantizer.Mode.values()) {
            val result = PaletteQuantizer.convert(8, 7, source, mode)
            assertArrayEquals(expected, result.colorIds)
            assertArrayEquals(IntArray(expected.size) { colors[ids.indexOf(expected[it])] }, result.argb())
            assertFalse(result.argb().any { it == aliases[0] || it == aliases[1] })
        }
    }

    @Test fun dimensionsAndLongPixelProductAreCheckedBeforeArrayLength() {
        val invalid = arrayOf(
            0 to 1, 1 to 0, -1 to 1, 1 to -1, 8193 to 1, 1 to 8193,
            Int.MAX_VALUE to Int.MAX_VALUE, Int.MIN_VALUE to 1,
            8192 to 513, 513 to 8192, 2049 to 2048, 8192 to 8192
        )
        for (mode in PaletteQuantizer.Mode.values()) {
            for ((width, height) in invalid) {
                rejection(LocalImagePixels.Reason.EDIT_SIZE) {
                    PaletteQuantizer.convert(width, height, intArrayOf(), mode)
                }
            }
            for ((width, height) in arrayOf(1 to 1, 8192 to 512, 512 to 8192, 2048 to 2048)) {
                rejection(LocalImagePixels.Reason.PIXELS) {
                    PaletteQuantizer.convert(width, height, intArrayOf(), mode)
                }
            }
            rejection(LocalImagePixels.Reason.PIXELS) {
                PaletteQuantizer.convert(1, 1, intArrayOf(0, 0), mode)
            }
            rejection(LocalImagePixels.Reason.PIXELS) {
                PaletteQuantizer.convert(2, 2, intArrayOf(0), mode)
            }
        }
    }

    @Test fun inclusiveDimensionAndPixelLimitsAreAccepted() {
        for ((width, height) in arrayOf(8192 to 1, 1 to 8192, 2048 to 2048)) {
            val source = IntArray(width * height) { colors[0] }
            val result = PaletteQuantizer.convert(width, height, source)
            assertEquals(source.size, result.colorIds.size)
            assertTrue(result.colorIds.all { it == 0 })
        }
    }

    @Test fun allAlphaIsValidatedBeforeUnknownColorIncludingLastPixel() {
        for (mode in PaletteQuantizer.Mode.values()) {
            for (alpha in intArrayOf(0, 1, 127, 254)) {
                val transparent = (alpha shl 24) or 0x00a040
                rejection(LocalImagePixels.Reason.ALPHA) {
                    PaletteQuantizer.convert(2, 1, intArrayOf(rgb(1, 2, 3), transparent), mode)
                }
                rejection(LocalImagePixels.Reason.ALPHA) {
                    PaletteQuantizer.convert(1, 1, intArrayOf(transparent), mode)
                }
            }
        }
    }

    @Test fun nearestMatchesIndependentSrgbByteDistanceOracle() {
        val source = IntArray(16 * 16 * 16) { i ->
            rgb((i / 256) * 17, ((i / 16) % 16) * 17, (i % 16) * 17)
        }
        val expected = IntArray(source.size) { nearestOracle(normalizeOracle(source[it])) }
        val actual = PaletteQuantizer.convert(64, 64, source, PaletteQuantizer.Mode.NEAREST).colorIds
        assertArrayEquals(expected, actual)
        assertTrue(actual.all { it in ids })
    }

    @Test fun nearestAndDitherResolveExactDistanceTiesByFirstPaletteId() {
        // (0,80,32) is equally far from black and canonical green: 7424 each.
        val tie = rgb(0, 80, 32)
        for (mode in arrayOf(PaletteQuantizer.Mode.NEAREST, PaletteQuantizer.Mode.FLOYD_STEINBERG)) {
            assertArrayEquals(intArrayOf(0), PaletteQuantizer.convert(1, 1, intArrayOf(tie), mode).colorIds)
        }
    }

    @Test fun floydSteinbergHasPinnedForwardRowMajorOrientation() {
        val source = intArrayOf(
            rgb(100, 100, 100), rgb(180, 30, 80), rgb(30, 200, 200), rgb(220, 200, 180),
            rgb(80, 70, 190), rgb(140, 170, 40), rgb(20, 20, 20), rgb(250, 100, 50),
            rgb(70, 130, 210), rgb(170, 170, 170), rgb(60, 240, 100), rgb(200, 60, 230)
        )
        // Independently calculated using a full-grid Python reference, not production code.
        assertArrayEquals(
            intArrayOf(5, 2, 7, 1, 7, 3, 0, 2, 7, 1, 5, 1),
            PaletteQuantizer.convert(4, 3, source, PaletteQuantizer.Mode.FLOYD_STEINBERG).colorIds
        )
    }

    @Test fun diffusionMatchesFullGridOracleAtEdgesAndClampsAdjustedComponents() {
        // Narrow/tall/wide shapes exercise both padding slots, row clearing and nonwrapping.
        for ((width, height) in arrayOf(1 to 1, 1 to 19, 19 to 1, 2 to 11, 11 to 2, 3 to 9, 7 to 5)) {
            val source = IntArray(width * height) { i ->
                when (i % 7) {
                    0 -> rgb(0, 255, 230)
                    1 -> rgb(255, 0, 150)
                    2 -> rgb(110, 120, 130)
                    3 -> aliases[0]
                    4 -> aliases[1]
                    5 -> rgb(255, 255, 254)
                    else -> rgb((i * 41) % 256, (i * 73) % 256, (i * 97) % 256)
                }
            }
            val expected = diffusionOracle(width, height, source)
            assertArrayEquals(
                "shape $width x $height", expected,
                PaletteQuantizer.convert(width, height, source, PaletteQuantizer.Mode.FLOYD_STEINBERG).colorIds
            )
        }
    }

    @Test fun everyCallIsDeterministicFreshAndDoesNotMutateItsInput() {
        val prepared = colors + aliases
        val arbitrary = IntArray(8) { rgb(it * 31, 255 - it * 29, it * 17) }
        for (mode in PaletteQuantizer.Mode.values()) {
            val source = if (mode == PaletteQuantizer.Mode.OFF) prepared.copyOf() else arbitrary.copyOf()
            val before = source.copyOf()
            val first = PaletteQuantizer.convert(4, 2, source, mode).colorIds
            val second = PaletteQuantizer.convert(4, 2, source, mode).colorIds
            assertArrayEquals(before, source)
            assertArrayEquals(first, second)
            assertNotSame(source, first)
            assertNotSame(first, second)
            assertTrue(first.all { it in ids })
            first[0] = -123
            assertArrayEquals(second, PaletteQuantizer.convert(4, 2, source, mode).colorIds)
            assertArrayEquals(before, source)
        }
    }

    private fun rgb(r: Int, g: Int, b: Int): Int = (255 shl 24) or (r shl 16) or (g shl 8) or b
    private fun normalizeOracle(color: Int): Int = when (color) {
        aliases[0] -> colors[4]
        aliases[1] -> colors[5]
        else -> color
    }
    private fun channels(color: Int): DoubleArray = doubleArrayOf(
        ((color ushr 16) and 255).toDouble(), ((color ushr 8) and 255).toDouble(), (color and 255).toDouble()
    )
    private fun nearestOracle(color: Int): Int = nearestOracle(channels(color))
    private fun nearestOracle(adjusted: DoubleArray): Int {
        // Compare independent (distance, palette-index) pairs; first index wins ties.
        val best = colors.indices.minWithOrNull(compareBy<Int> { index ->
            val candidate = channels(colors[index])
            (0..2).sumOf { channel ->
                val delta = adjusted[channel] - candidate[channel]
                delta * delta
            }
        }.thenBy { it })!!
        return ids[best]
    }

    /** Full image error grid and explicit neighbor bounds, unlike production's rolling rows. */
    private fun diffusionOracle(width: Int, height: Int, source: IntArray): IntArray {
        val errors = Array(height) { Array(width) { DoubleArray(3) } }
        val output = IntArray(source.size)
        for (y in 0 until height) for (x in 0 until width) {
            val adjusted = channels(normalizeOracle(source[y * width + x]))
            for (channel in 0..2) adjusted[channel] =
                (adjusted[channel] + errors[y][x][channel]).coerceIn(0.0, 255.0)
            val id = nearestOracle(adjusted)
            output[y * width + x] = id
            val chosen = channels(colors[ids.indexOf(id)])
            val neighbors = arrayOf(
                intArrayOf(x + 1, y, 7), intArrayOf(x - 1, y + 1, 3),
                intArrayOf(x, y + 1, 5), intArrayOf(x + 1, y + 1, 1)
            )
            for ((nx, ny, weight) in neighbors) {
                if (nx !in 0 until width || ny !in 0 until height) continue
                for (channel in 0..2) {
                    errors[ny][nx][channel] += (adjusted[channel] - chosen[channel]) * weight / 16.0
                }
            }
        }
        return output
    }

    private fun rejection(reason: LocalImagePixels.Reason, action: () -> Unit) {
        try {
            action()
            fail("Expected rejection: $reason")
        } catch (rejected: LocalImagePixels.Rejected) {
            assertEquals(reason, rejected.reason)
        }
    }
}
