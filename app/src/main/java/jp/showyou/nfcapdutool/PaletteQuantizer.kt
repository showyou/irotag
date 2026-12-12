package jp.showyou.nfcapdutool

/** Optional, deterministic six-color conversion; OFF never approximates a color. */
object PaletteQuantizer {
    enum class Mode { OFF, NEAREST, FLOYD_STEINBERG }

    private val ids = intArrayOf(0, 1, 2, 3, 5, 7)
    private val palette = IntArray(ids.size) { DemoImage.rgb(ids[it]) }

    /** The six canonical colors and the two existing bright green/blue aliases. */
    fun exactId(argb: Int): Int? = when (argb) {
        0xff000000.toInt() -> 0
        0xffffffff.toInt() -> 1
        0xffff0000.toInt() -> 2
        0xffffff00.toInt() -> 3
        0xff00a040.toInt(), 0xff00ff00.toInt() -> 5
        0xff0050ff.toInt(), 0xff0000ff.toInt() -> 7
        else -> null
    }

    fun convert(
        width: Int,
        height: Int,
        argb: IntArray,
        mode: Mode = Mode.OFF
    ): DemoImage.Raster {
        // Validate the entire input before allocating output or diffusion buffers.
        if (width !in 1..8192 || height !in 1..8192 ||
            width.toLong() * height.toLong() > 4_194_304L
        ) reject(LocalImagePixels.Reason.EDIT_SIZE)
        if (argb.size.toLong() != width.toLong() * height.toLong()) {
            reject(LocalImagePixels.Reason.PIXELS)
        }
        if (argb.any { it ushr 24 != 255 }) reject(LocalImagePixels.Reason.ALPHA)
        if (mode == Mode.OFF && argb.any { exactId(it) == null }) {
            reject(LocalImagePixels.Reason.COLOR)
        }

        val output = IntArray(argb.size)
        if (mode == Mode.OFF) {
            for (i in argb.indices) output[i] = exactId(argb[i])!!
        } else if (mode == Mode.NEAREST) {
            for (i in argb.indices) {
                val color = normalized(argb[i])
                output[i] = ids[nearest(component(color, 16), component(color, 8), component(color, 0))]
            }
        } else {
            // Padding absorbs out-of-image neighbors and is never read as a pixel.
            var current = Array(3) { DoubleArray(width + 2) }
            var next = Array(3) { DoubleArray(width + 2) }
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val index = y * width + x
                    val slot = x + 1
                    val color = normalized(argb[index])
                    val r = (component(color, 16) + current[0][slot]).coerceIn(0.0, 255.0)
                    val g = (component(color, 8) + current[1][slot]).coerceIn(0.0, 255.0)
                    val b = (component(color, 0) + current[2][slot]).coerceIn(0.0, 255.0)
                    val chosen = nearest(r, g, b)
                    output[index] = ids[chosen]
                    for (channel in 0..2) {
                        val adjusted = when (channel) { 0 -> r; 1 -> g; else -> b }
                        val error = adjusted - component(palette[chosen], 16 - channel * 8)
                        current[channel][slot + 1] += error * (7.0 / 16.0)
                        next[channel][slot - 1] += error * (3.0 / 16.0)
                        next[channel][slot] += error * (5.0 / 16.0)
                        next[channel][slot + 1] += error * (1.0 / 16.0)
                    }
                }
                val old = current
                current = next
                next = old
                for (channel in next) channel.fill(0.0)
            }
        }
        return DemoImage.Raster(output)
    }

    private fun normalized(color: Int): Int = exactId(color)?.let { DemoImage.rgb(it) } ?: color
    private fun component(color: Int, shift: Int): Double = ((color ushr shift) and 255).toDouble()

    private fun nearest(r: Double, g: Double, b: Double): Int {
        var best = 0
        var distance = Double.POSITIVE_INFINITY
        for (i in palette.indices) {
            val dr = r - component(palette[i], 16)
            val dg = g - component(palette[i], 8)
            val db = b - component(palette[i], 0)
            val candidate = dr * dr + dg * dg + db * db
            // Strict comparison preserves the first palette ID on ties.
            if (candidate < distance) {
                distance = candidate
                best = i
            }
        }
        return best
    }

    private fun reject(reason: LocalImagePixels.Reason): Nothing = throw LocalImagePixels.Rejected(reason)
}
