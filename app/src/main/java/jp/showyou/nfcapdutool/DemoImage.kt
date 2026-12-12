package jp.showyou.nfcapdutool

/** Six exact color IDs. Procedural samples plus the user-designated, preconverted sample photo. */
object DemoImage {
    const val WIDTH = 240
    const val HEIGHT = 240
    enum class Kind(val label: String) { ICON("PCアイコン"), CALIBRATION("6色・方向確認"), PORTRAIT("サンプル写真") }
    data class Raster(val colorIds: IntArray) {
        fun argb(): IntArray = IntArray(colorIds.size) { rgb(colorIds[it]) }
    }
    fun rgb(id: Int): Int = when (id) {
        0 -> 0xff000000.toInt(); 1 -> 0xffffffff.toInt()
        2 -> 0xffff0000.toInt(); 3 -> 0xffffff00.toInt()
        5 -> 0xff00a040.toInt(); 7 -> 0xff0050ff.toInt()
        else -> throw IllegalArgumentException("未知の色ID")
    }
    private class Drawing {
        val pixels = IntArray(WIDTH * HEIGHT) { 1 }
        fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) {
            for (py in y.coerceAtLeast(0) until (y + h).coerceAtMost(HEIGHT))
                for (px in x.coerceAtLeast(0) until (x + w).coerceAtMost(WIDTH)) pixels[py * WIDTH + px] = color
        }
        fun text(s: String, x: Int, y: Int, scale: Int, color: Int) {
            s.forEachIndexed { i, c ->
                val rows = glyphs[c] ?: error("Missing original bitmap glyph: $c")
                rows.forEachIndexed { row, bits ->
                    for (col in 0..4) if (bits and (1 shl (4-col)) != 0)
                        rect(x + (i * 6 + col) * scale, y + row * scale, scale, scale, color)
                }
            }
        }
    }
    // Hand-authored 5x7 glyphs, not an external font dependency.
    private val glyphs = mapOf(
        "A" to "01110/10001/10001/11111/10001/10001/10001",
        "B" to "11110/10001/10001/11110/10001/10001/11110",
        "C" to "01111/10000/10000/10000/10000/10000/01111",
        "D" to "11110/10001/10001/10001/10001/10001/11110",
        "E" to "11111/10000/10000/11110/10000/10000/11111",
        "F" to "11111/10000/10000/11110/10000/10000/10000",
        "G" to "01111/10000/10000/10111/10001/10001/01110",
        "H" to "10001/10001/10001/11111/10001/10001/10001",
        "I" to "11111/00100/00100/00100/00100/00100/11111",
        "K" to "10001/10010/10100/11000/10100/10010/10001",
        "L" to "10000/10000/10000/10000/10000/10000/11111",
        "N" to "10001/11001/11001/10101/10011/10011/10001",
        "O" to "01110/10001/10001/10001/10001/10001/01110",
        "P" to "11110/10001/10001/11110/10000/10000/10000",
        "R" to "11110/10001/10001/11110/10100/10010/10001",
        "T" to "11111/00100/00100/00100/00100/00100/00100",
        "U" to "10001/10001/10001/10001/10001/10001/01110",
        "W" to "10001/10001/10001/10101/10101/10101/01010",
        "Y" to "10001/10001/01010/00100/00100/00100/00100",
        " " to "00000/00000/00000/00000/00000/00000/00000"
    ).mapKeys { it.key.single() }.mapValues { (_, s) -> s.split("/").map { it.toInt(2) } }
    fun create(kind: Kind): Raster {
        if (kind == Kind.PORTRAIT) return Raster(PortraitImage.colorIds())
        val d = Drawing()
        with(d) {
            if (kind == Kind.ICON) {
                rect(8,8,224,224,0); rect(12,12,216,216,1)
                text("OFFLINE", 30,27,3,0)
                rect(27,66,186,114,0); rect(34,73,172,96,7)
                // White command prompt, green underscore, red power light.
                for (i in 0..5) { rect(54+i*4,91+i*4,5,5,1); rect(54+i*4,131-i*4,5,5,1) }
                rect(96,130,51,7,5); rect(187,155,8,8,2)
                rect(108,180,24,17,0); rect(86,195,68,7,0)
                rect(41,204,158,12,0); rect(46,207,148,5,3)
                // Asymmetric yellow star for orientation.
                rect(184,28,5,24,3); rect(175,37,23,5,3)
            } else {
                val colors = intArrayOf(0,1,2,3,5,7)
                val names = arrayOf("BLACK","WHITE","RED","YELLOW","GREEN","BLUE")
                for (i in colors.indices) {
                    val x = (i % 3)*80; val y = 28+(i / 3)*92
                    rect(x,y,80,92,0); rect(x+2,y+2,76,88,colors[i])
                    val contrast = if (colors[i] == 0 || colors[i] == 7) 1 else 0
                    text(names[i],x+7,y+38,1,contrast)
                }
                text("TL",4,8,2,0); text("UP",108,8,2,0); text("TR",212,8,2,0)
                text("BL",4,221,2,0); text("BR",212,221,2,0)
                // Upward arrow is not symmetric with the lower edge.
                rect(73,9,4,14,2); rect(69,12,12,4,2); rect(73,8,4,4,2)
            }
        }
        return Raster(d.pixels)
    }
}
