package jp.showyou.nfcapdutool

/** Exact six-color, top-left row-major transforms; no Android or interpolation. */
object ImageTransform {
    const val MAX_SIDE = 8192
    const val MAX_PIXELS = 4194304
    private const val SIDE = 240

    /** The caller retains the array and must not mutate it while transforming. */
    class Source(val width: Int, val height: Int, val colorIds: IntArray) {
        init {
            require(width in 1..MAX_SIDE && height in 1..MAX_SIDE) { "Invalid source dimensions" }
            val count = width.toLong() * height.toLong()
            require(count <= MAX_PIXELS.toLong()) { "Source pixel limit exceeded" }
            require(count == colorIds.size.toLong()) { "Invalid source pixel count" }
            require(colorIds.all { it == 0 || it == 1 || it == 2 || it == 3 || it == 5 || it == 7 }) {
                "Invalid source color ID"
            }
        }
    }

    data class Crop(val left: Int, val top: Int, val size: Int)

    fun centeredCrop(source: Source, zoomPercent: Int = 100): Crop {
        require(zoomPercent in 100..800) { "Invalid crop zoom" }
        val size = (minOf(source.width, source.height).toLong() * 100L / zoomPercent.toLong())
            .toInt().coerceAtLeast(1)
        return Crop((source.width - size) / 2, (source.height - size) / 2, size)
    }

    fun crop(source: Source, region: Crop): DemoImage.Raster {
        require(region.left >= 0 && region.top >= 0 && region.size > 0 &&
            region.left.toLong() + region.size.toLong() <= source.width.toLong() &&
            region.top.toLong() + region.size.toLong() <= source.height.toLong()) { "Invalid crop region" }
        val output = IntArray(SIDE * SIDE)
        render(source, region.left, region.top, region.size, region.size, output, 0, 0, SIDE, SIDE)
        return DemoImage.Raster(output)
    }

    fun fit(source: Source): DemoImage.Raster {
        val width: Int
        val height: Int
        if (source.width >= source.height) {
            width = SIDE
            height = (source.height.toLong() * SIDE / source.width.toLong()).toInt().coerceAtLeast(1)
        } else {
            height = SIDE
            width = (source.width.toLong() * SIDE / source.height.toLong()).toInt().coerceAtLeast(1)
        }
        val output = IntArray(SIDE * SIDE) { 1 }
        // Odd leftover padding puts the extra pixel on the right/bottom.
        render(source, 0, 0, source.width, source.height, output,
            (SIDE - width) / 2, (SIDE - height) / 2, width, height)
        return DemoImage.Raster(output)
    }

    fun stretch(source: Source): DemoImage.Raster {
        val output = IntArray(SIDE * SIDE)
        render(source, 0, 0, source.width, source.height, output, 0, 0, SIDE, SIDE)
        return DemoImage.Raster(output)
    }

    /** Map destination pixel centers into the source, choosing the containing pixel. */
    private fun sample(position: Int, sourceSize: Int, destinationSize: Int): Int =
        (((2L * position + 1L) * sourceSize.toLong()) / (2L * destinationSize)).toInt()

    private fun render(source: Source, left: Int, top: Int, sourceWidth: Int, sourceHeight: Int,
        output: IntArray, destinationLeft: Int, destinationTop: Int, width: Int, height: Int) {
        for (y in 0 until height) {
            val sourceRow = (top + sample(y, sourceHeight, height)) * source.width
            val destinationRow = (destinationTop + y) * SIDE + destinationLeft
            for (x in 0 until width) {
                output[destinationRow + x] = source.colorIds[sourceRow + left + sample(x, sourceWidth, width)]
            }
        }
    }
}
