package jp.showyou.nfcapdutool

/** Bounded opaque original, kept separately from each optional six-color output.
 * Caller owns the array and must never mutate it after construction. */
class OriginalImage(val width: Int, val height: Int, val argb: IntArray) {
    val isPrepared: Boolean
    init {
        if (width !in 1..ImageTransform.MAX_SIDE || height !in 1..ImageTransform.MAX_SIDE ||
            width.toLong() * height > ImageTransform.MAX_PIXELS.toLong())
            throw LocalImagePixels.Rejected(LocalImagePixels.Reason.EDIT_SIZE)
        if (argb.size.toLong() != width.toLong() * height)
            throw LocalImagePixels.Rejected(LocalImagePixels.Reason.PIXELS)
        var exact = true
        for (color in argb) {
            if (color ushr 24 != 255) throw LocalImagePixels.Rejected(LocalImagePixels.Reason.ALPHA)
            if (PaletteQuantizer.exactId(color) == null) exact = false
        }
        isPrepared = exact
    }

    fun centeredCrop(zoomPercent: Int = 100): ImageTransform.Crop {
        require(zoomPercent in 100..800) { "Invalid crop zoom" }
        val size = (minOf(width, height).toLong() * 100 / zoomPercent).toInt().coerceAtLeast(1)
        return ImageTransform.Crop((width - size) / 2, (height - size) / 2, size)
    }

    /** Geometry first, quantization second. OFF validates the WHOLE original, as in 0.7. */
    fun render(mode: Int, region: ImageTransform.Crop,
        quantization: PaletteQuantizer.Mode = PaletteQuantizer.Mode.OFF): DemoImage.Raster {
        require(mode in 0..2) { "Invalid edit mode" }
        require(region.left >= 0 && region.top >= 0 && region.size > 0 &&
            region.left.toLong() + region.size <= width && region.top.toLong() + region.size <= height) {
            "Invalid crop region"
        }
        if (quantization == PaletteQuantizer.Mode.OFF && !isPrepared)
            throw LocalImagePixels.Rejected(LocalImagePixels.Reason.COLOR)
        val pixels = IntArray(240 * 240) { 0xffffffff.toInt() }
        val left: Int; val top: Int; val sw: Int; val sh: Int
        val dw: Int; val dh: Int
        when (mode) {
            0 -> { left = region.left; top = region.top; sw = region.size; sh = region.size; dw = 240; dh = 240 }
            1 -> {
                left = 0; top = 0; sw = width; sh = height
                if (width >= height) { dw = 240; dh = (height.toLong() * 240 / width).toInt().coerceAtLeast(1) }
                else { dh = 240; dw = (width.toLong() * 240 / height).toInt().coerceAtLeast(1) }
            }
            else -> { left = 0; top = 0; sw = width; sh = height; dw = 240; dh = 240 }
        }
        val dx = (240 - dw) / 2; val dy = (240 - dh) / 2
        for (y in 0 until dh) {
            val sy = top + ((2L * y + 1) * sh / (2L * dh)).toInt()
            for (x in 0 until dw) {
                val sx = left + ((2L * x + 1) * sw / (2L * dw)).toInt()
                pixels[(dy + y) * 240 + dx + x] = argb[sy * width + sx]
            }
        }
        return PaletteQuantizer.convert(240, 240, pixels, quantization)
    }
}
