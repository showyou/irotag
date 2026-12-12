package jp.showyou.nfcapdutool

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.zip.CRC32

/** Strict prepared-image acceptance, not resizing, alpha compositing or quantization. */
object LocalImagePixels {
    const val MAX_ENCODED_BYTES = 2 * 1024 * 1024
    const val MAX_EDIT_ENCODED_BYTES = 8 * 1024 * 1024
    enum class Reason(val userMessage: String) {
        SIZE("画像は240×240ピクセルにしてください。"),
        EDIT_SIZE("元画像は各辺8192以下・合計4,194,304画素以下にしてください。"),
        MEMORY("画像を処理するメモリが不足しています。小さな画像を選んでください。"),
        PIXELS("画像の画素数が一致しません。"),
        ALPHA("透明・半透明の画素があります。不透明なPNGにしてください。"),
        COLOR("対応6色以外の色があります。採用するには編集画面で「6色に減色する」をONにしてください。"),
        TOO_LARGE("PNGの容量上限を超えています（通常取込2 MiB、編集取込8 MiB）。"),
        PNG("有効な静止PNGとして読み込めません。JPEG等には未対応です。"),
        BIT_DEPTH("16bit/chのPNGには未対応です。8bit/ch以下またはインデックスPNGにしてください。"),
        ANIMATED("アニメーションPNGには対応していません。静止PNGを選んでください。")
    }
    class Rejected(val reason: Reason) : IllegalArgumentException(reason.userMessage)
    private fun reject(reason: Reason): Nothing = throw Rejected(reason)

    fun fromArgb(width: Int, height: Int, pixels: IntArray): DemoImage.Raster {
        if (width != DemoImage.WIDTH || height != DemoImage.HEIGHT) reject(Reason.SIZE)
        if (pixels.size != DemoImage.WIDTH * DemoImage.HEIGHT) reject(Reason.PIXELS)
        return DemoImage.Raster(mapColors(pixels))
    }

    fun fromEditableArgb(width: Int, height: Int, pixels: IntArray): ImageTransform.Source {
        validateEditableSize(width.toLong(), height.toLong())
        if (pixels.size.toLong() != width.toLong() * height) reject(Reason.PIXELS)
        return ImageTransform.Source(width, height, mapColors(pixels))
    }

    private fun mapColors(pixels: IntArray): IntArray = IntArray(pixels.size) { index ->
            val color = pixels[index]
            if (color ushr 24 != 255) reject(Reason.ALPHA)
            when (color) {
                0xff000000.toInt() -> 0
                0xffffffff.toInt() -> 1
                0xffff0000.toInt() -> 2
                0xffffff00.toInt() -> 3
                0xff00ff00.toInt(), 0xff00a040.toInt() -> 5
                0xff0000ff.toInt(), 0xff0050ff.toInt() -> 7
                else -> reject(Reason.COLOR)
            }
        }


    /** Does not use provider size/available(); does not close the caller's stream. */
    fun readPngBytes(input: InputStream, maxBytes: Int = MAX_ENCODED_BYTES): ByteArray {
        require(maxBytes in 1..MAX_EDIT_ENCODED_BYTES)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("画像取込みを中止しました")
            val n = input.read(buffer, 0, minOf(buffer.size, maxBytes - output.size() + 1))
            if (n < 0) break
            if (n == 0) {
                val single = input.read()
                if (single < 0) break
                output.write(single)
            } else output.write(buffer, 0, n)
            if (output.size() > maxBytes) reject(Reason.TOO_LARGE)
        }
        return output.toByteArray()
    }

    private fun unsigned32(bytes: ByteArray, offset: Int): Long =
        (0..3).fold(0L) { value, i -> (value shl 8) or (bytes[offset + i].toLong() and 255L) }

    /** Bounded PNG envelope and CRC checks, before handing pixel decoding to Android. */
    fun validatePngBytes(bytes: ByteArray, allowResize: Boolean = false) {
        if (bytes.size > (if (allowResize) MAX_EDIT_ENCODED_BYTES else MAX_ENCODED_BYTES)) reject(Reason.TOO_LARGE)
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 13, 10, 26, 10)
        if (bytes.size < signature.size || !signature.indices.all { bytes[it] == signature[it] }) reject(Reason.PNG)
        var offset = 8
        var first = true
        var colorType = -1
        var bitDepth = -1
        var seenPalette = false
        var seenData = false
        var dataEnded = false
        var dataBytes = 0
        while (offset < bytes.size) {
            if (bytes.size - offset < 12) reject(Reason.PNG)
            val lengthLong = unsigned32(bytes, offset)
            if (lengthLong > (bytes.size - offset - 12).toLong()) reject(Reason.PNG)
            val length = lengthLong.toInt()
            val kind = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            if (!kind.all { it in 'A'..'Z' || it in 'a'..'z' } || kind[2] !in 'A'..'Z') reject(Reason.PNG)
            if (kind[0] in 'A'..'Z' && kind !in setOf("IHDR", "PLTE", "IDAT", "IEND")) reject(Reason.PNG)
            val data = offset + 8
            val end = data + length + 4
            val crc = CRC32().apply { update(bytes, offset + 4, length + 4) }.value
            if (crc != unsigned32(bytes, data + length)) reject(Reason.PNG)
            if (first && (kind != "IHDR" || length != 13)) reject(Reason.PNG)
            if (kind == "IHDR") {
                if (!first || length != 13) reject(Reason.PNG)
                val width = unsigned32(bytes, data)
                val height = unsigned32(bytes, data + 4)
                if (allowResize) validateEditableSize(width, height)
                else if (width != 240L || height != 240L) reject(Reason.SIZE)
                bitDepth = bytes[data + 8].toInt() and 255
                colorType = bytes[data + 9].toInt() and 255
                if (bitDepth == 16) reject(Reason.BIT_DEPTH)
                val depthValid = when (colorType) {
                    0, 3 -> bitDepth in intArrayOf(1, 2, 4, 8)
                    2, 4, 6 -> bitDepth == 8
                    else -> false
                }
                if (!depthValid || bytes[data + 10].toInt() != 0 || bytes[data + 11].toInt() != 0 ||
                    bytes[data + 12].toInt() !in 0..1) reject(Reason.PNG)
            }
            if (kind == "acTL" || kind == "fcTL" || kind == "fdAT") reject(Reason.ANIMATED)
            if (seenData && kind != "IDAT") dataEnded = true
            if (kind == "PLTE") {
                if (seenPalette || seenData || colorType == 0 || colorType == 4 ||
                    length !in 3..768 || length % 3 != 0 ||
                    (colorType == 3 && length / 3 > (1 shl bitDepth))) reject(Reason.PNG)
                seenPalette = true
            }
            if (kind == "IDAT") {
                if (dataEnded || (colorType == 3 && !seenPalette)) reject(Reason.PNG)
                seenData = true
                dataBytes += length // Total is bounded by encoded file size (2 MiB).
            }
            if (kind == "IEND") {
                if (length != 0 || !seenData || dataBytes == 0 || end != bytes.size) reject(Reason.PNG)
                return
            }
            first = false
            offset = end
        }
        reject(Reason.PNG)
    }
    private fun validateEditableSize(width: Long, height: Long) {
        if (width !in 1L..ImageTransform.MAX_SIDE.toLong() ||
            height !in 1L..ImageTransform.MAX_SIDE.toLong() ||
            width * height > ImageTransform.MAX_PIXELS.toLong()) reject(Reason.EDIT_SIZE)
    }

}
