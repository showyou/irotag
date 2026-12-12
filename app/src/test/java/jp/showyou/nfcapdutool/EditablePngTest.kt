package jp.showyou.nfcapdutool

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.*
import org.junit.Test

/** Synthetic envelope checks + separate real host ImageIO decode; not Android decoder tests. */
class EditablePngTest {
    private fun chunk(kind: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { s ->
            val type = kind.toByteArray(Charsets.US_ASCII)
            s.writeInt(data.size); s.write(type); s.write(data)
            s.writeInt(CRC32().apply { update(type); update(data) }.value.toInt())
        }
        return out.toByteArray()
    }
    private fun png(w: Int, h: Int, depth: Int = 8, data: ByteArray = byteArrayOf(1)): ByteArray {
        val header = ByteArrayOutputStream()
        DataOutputStream(header).use { s ->
            s.writeInt(w); s.writeInt(h); s.write(byteArrayOf(depth.toByte(), 2, 0, 0, 0))
        }
        return byteArrayOf(0x89.toByte(),80,78,71,13,10,26,10) + chunk("IHDR",header.toByteArray()) +
            chunk("IDAT",data) + chunk("IEND",byteArrayOf())
    }
    private fun rejected(reason: LocalImagePixels.Reason, action: () -> Unit) {
        try { action(); fail("must reject") }
        catch (e: LocalImagePixels.Rejected) { assertEquals(reason, e.reason) }
    }
    @Test fun arbitraryDimensionsAcceptedOnlyByExplicitEditingMode() {
        for ((w,h) in listOf(480 to 320, 1 to 1, 8192 to 1, 2048 to 2048)) {
            LocalImagePixels.validatePngBytes(png(w,h), allowResize = true)
            rejected(LocalImagePixels.Reason.SIZE) { LocalImagePixels.validatePngBytes(png(w,h)) }
        }
    }
    @Test fun oversizedZeroAndUnsignedDimensionsRejectedBeforeDecode() {
        for ((w,h) in listOf(0 to 240, -1 to 240, 8193 to 1, 2049 to 2048, Int.MAX_VALUE to Int.MAX_VALUE))
            rejected(LocalImagePixels.Reason.EDIT_SIZE) {
                LocalImagePixels.validatePngBytes(png(w,h), allowResize = true)
            }
    }
    @Test fun sixteenBitStillRejectedInEditingMode() {
        rejected(LocalImagePixels.Reason.BIT_DEPTH) {
            LocalImagePixels.validatePngBytes(png(480,320,16), allowResize = true)
        }
    }
    @Test fun editableReaderBoundedAndOldReaderLimitPreserved() {
        val bytes = ByteArray(LocalImagePixels.MAX_ENCODED_BYTES + 1)
        assertArrayEquals(bytes, LocalImagePixels.readPngBytes(ByteArrayInputStream(bytes), LocalImagePixels.MAX_EDIT_ENCODED_BYTES))
        rejected(LocalImagePixels.Reason.TOO_LARGE) { LocalImagePixels.readPngBytes(ByteArrayInputStream(bytes)) }
        rejected(LocalImagePixels.Reason.TOO_LARGE) { LocalImagePixels.readPngBytes(ByteArrayInputStream(ByteArray(9)), 8) }
        assertArrayEquals(ByteArray(8),LocalImagePixels.readPngBytes(ByteArrayInputStream(ByteArray(8)),8))
    }
    @Test fun configurableReaderNeverAcceptsAnUnboundedCap() {
        for (n in listOf(0,-1,Int.MAX_VALUE)) {
            try { LocalImagePixels.readPngBytes(ByteArrayInputStream(byteArrayOf()),n); fail("cap") }
            catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun editableColorAndAlphaCheckIncludesAllOriginalPixels() {
        val p = IntArray(480 * 320) { -1 }
        assertEquals(480,LocalImagePixels.fromEditableArgb(480,320,p).width)
        p[0] = 0x80ffffff.toInt()
        rejected(LocalImagePixels.Reason.ALPHA) { LocalImagePixels.fromEditableArgb(480,320,p) }
        p[0] = 0xfffefefe.toInt()
        rejected(LocalImagePixels.Reason.COLOR) { LocalImagePixels.fromEditableArgb(480,320,p) }
    }
    @Test fun editableDimensionsAndPixelCountCheckedBeforeMapping() {
        rejected(LocalImagePixels.Reason.EDIT_SIZE) { LocalImagePixels.fromEditableArgb(Int.MAX_VALUE,2,IntArray(0)) }
        rejected(LocalImagePixels.Reason.PIXELS) { LocalImagePixels.fromEditableArgb(480,320,IntArray(0)) }
        val p = intArrayOf(-1)
        val image = LocalImagePixels.fromEditableArgb(1,1,p)
        p[0] = 0
        assertEquals(1,image.colorIds[0])
    }
    @Test fun realNonSquarePngHostDecodeMatchesSixColorSourceFixture() {
        val w = 480; val h = 320
        val ids = intArrayOf(0,1,2,3,5,7)
        val raw = ByteArrayOutputStream()
        for (y in 0 until h) {
            raw.write(0)
            for (x in 0 until w) {
                val rgb = DemoImage.rgb(ids[(x / 40 + 2 * (y / 40)) % 6])
                raw.write((rgb ushr 16) and 255); raw.write((rgb ushr 8) and 255); raw.write(rgb and 255)
            }
        }
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write(raw.toByteArray()) }
        val bytes = png(w,h,data = compressed.toByteArray())
        LocalImagePixels.validatePngBytes(bytes,allowResize = true)
        val file = File("build/edited-source.png").apply { parentFile?.mkdirs(); writeBytes(bytes) }
        val decoded = Class.forName("javax.imageio.ImageIO").getMethod("read",File::class.java).invoke(null,file)
        val type = decoded.javaClass
        val argb = type.getMethod("getRGB",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,IntArray::class.java,
            Int::class.javaPrimitiveType,Int::class.javaPrimitiveType).invoke(decoded,0,0,w,h,null,0,w) as IntArray
        val source = LocalImagePixels.fromEditableArgb(w,h,argb)
        source.colorIds.forEachIndexed { i, id -> assertEquals(ids[((i % w)/40 + 2*((i/w)/40))%6],id) }
        val output = File("build/edited-outputs").apply { mkdirs() }
        val images = mapOf("crop" to ImageTransform.crop(source,ImageTransform.Crop(120,40,160)),
            "fit" to ImageTransform.fit(source), "stretch" to ImageTransform.stretch(source))
        images.forEach { (name,image) ->
            File(output,"$name.ids").writeBytes(ByteArray(image.colorIds.size) { image.colorIds[it].toByte() })
        }
    }
}
