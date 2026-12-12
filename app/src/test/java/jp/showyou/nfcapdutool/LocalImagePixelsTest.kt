package jp.showyou.nfcapdutool

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InterruptedIOException
import java.util.zip.CRC32
import org.junit.Assert.*
import org.junit.Test

/** PNG envelope fixtures are synthetic; ImageIO is host-only, not Android BitmapFactory. */
class LocalImagePixelsTest {
    private fun pixels(value: Int = -1) = IntArray(240 * 240) { value }
    private fun rejected(reason: LocalImagePixels.Reason? = null, action: () -> Unit) {
        try { action(); fail("Must reject") }
        catch (e: LocalImagePixels.Rejected) { if (reason != null) assertEquals(reason, e.reason) }
    }
    private fun chunk(kind: String, data: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use {
            val type = kind.toByteArray(Charsets.US_ASCII)
            it.writeInt(data.size); it.write(type); it.write(data)
            val crc = CRC32().apply { update(type); update(data) }
            it.writeInt(crc.value.toInt())
        }
        return output.toByteArray()
    }
    private fun header(width: Int = 240, height: Int = 240, depth: Int = 8, type: Int = 2): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { it.writeInt(width); it.writeInt(height); it.write(byteArrayOf(depth.toByte(),type.toByte(),0,0,0)) }
        return chunk("IHDR", output.toByteArray())
    }
    private val signature = byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,13,10,26,10)
    private fun envelope(ihdr: ByteArray = header(), extra: ByteArray = byteArrayOf()): ByteArray {
        val palette = if (ihdr[17].toInt() == 3) chunk("PLTE",byteArrayOf(0,0,0,-1,-1,-1)) else byteArrayOf()
        // IDAT here is deliberately only a nonempty framing fixture, not a decodable PNG.
        return signature + ihdr + palette + extra + chunk("IDAT", byteArrayOf(1)) + chunk("IEND", byteArrayOf())
    }

    @Test fun exactRgbAndPreviewAliasesMapToCorrectIds() {
        val rgb = intArrayOf(0xff000000.toInt(),-1,0xffff0000.toInt(),0xffffff00.toInt(),
            0xff00ff00.toInt(),0xff00a040.toInt(),0xff0000ff.toInt(),0xff0050ff.toInt())
        val expected = intArrayOf(0,1,2,3,5,5,7,7)
        val result = LocalImagePixels.fromArgb(240,240,IntArray(57600) { rgb[it % rgb.size] })
        result.colorIds.forEachIndexed { i, id -> assertEquals(expected[i % expected.size], id) }
    }
    @Test fun FewerThanSixUsedColorsAreAccepted() {
        assertEquals(setOf(1), LocalImagePixels.fromArgb(240,240,pixels()).colorIds.toSet())
    }
    @Test fun resultsAreIndependentAndSourceIsNotMutated() {
        val source = pixels(); val first = LocalImagePixels.fromArgb(240,240,source)
        val second = LocalImagePixels.fromArgb(240,240,source)
        first.colorIds[0] = 7
        assertEquals(1,second.colorIds[0]); assertEquals(-1,source[0])
    }
    @Test fun wrongDimensionsRejectIncludingOverflowCandidates() {
        for ((w,h) in listOf(239 to 240,240 to 241,-1 to 240,Int.MAX_VALUE to Int.MAX_VALUE))
            rejected(LocalImagePixels.Reason.SIZE) { LocalImagePixels.fromArgb(w,h,pixels()) }
    }
    @Test fun mismatchingPixelCountRejected() {
        for (n in listOf(0,57599,57601)) rejected(LocalImagePixels.Reason.PIXELS) {
            LocalImagePixels.fromArgb(240,240,IntArray(n) { -1 })
        }
    }
    @Test fun transparentAndPartialAlphaRejectNotComposite() {
        for (color in intArrayOf(0x00ffffff,0x80ffffff.toInt(),0x00000000)) {
            val p = pixels();p[p.lastIndex] = color
            rejected(LocalImagePixels.Reason.ALPHA) { LocalImagePixels.fromArgb(240,240,p) }
        }
    }
    @Test fun intermediateColorsRejectNotApproximate() {
        for (color in intArrayOf(0xfffefefe.toInt(),0xff008000.toInt(),0xff0051ff.toInt())) {
            val p = pixels();p[100] = color
            rejected(LocalImagePixels.Reason.COLOR) { LocalImagePixels.fromArgb(240,240,p) }
        }
    }
    @Test fun exactEncodedSizeLimitAcceptedByReader() {
        val bytes = ByteArray(LocalImagePixels.MAX_ENCODED_BYTES) { (it % 251).toByte() }
        assertArrayEquals(bytes,LocalImagePixels.readPngBytes(ByteArrayInputStream(bytes)))
    }
    @Test fun overLimitRejectedEvenWhenProviderSizeUnavailable() {
        val input = object : ByteArrayInputStream(ByteArray(LocalImagePixels.MAX_ENCODED_BYTES + 1)) {
            override fun available() = 0
        }
        rejected(LocalImagePixels.Reason.TOO_LARGE) { LocalImagePixels.readPngBytes(input) }
    }
    @Test fun callerRetainsStreamOwnership() {
        var closed = false
        val input = object : ByteArrayInputStream(byteArrayOf(1,2,3)) { override fun close() { closed = true } }
        assertArrayEquals(byteArrayOf(1,2,3),LocalImagePixels.readPngBytes(input));assertFalse(closed)
    }
    @Test fun validEnvelopeAndSupportedHeaderTypes() {
        for ((depth,type) in listOf(8 to 2,8 to 6,1 to 3,8 to 3,1 to 0))
            LocalImagePixels.validatePngBytes(envelope(header(depth = depth,type = type)))
    }
    @Test fun foreignSignatureAndJpegReject() {
        for (bytes in listOf(byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte()),ByteArray(30),envelope().also { it[0] = 0 }))
            rejected(LocalImagePixels.Reason.PNG) { LocalImagePixels.validatePngBytes(bytes) }
    }
    @Test fun wrongPngDimensionsRejectBeforeAnyPixelDecode() {
        for ((w,h) in listOf(480 to 240,240 to 239,Int.MAX_VALUE to Int.MAX_VALUE))
            rejected(LocalImagePixels.Reason.SIZE) { LocalImagePixels.validatePngBytes(envelope(header(w,h))) }
    }
    @Test fun oversizedChunksDoNotOverflowOrAllocate() {
        val bytes = envelope(); for (i in 8..11) bytes[i] = 0xff.toByte()
        rejected(LocalImagePixels.Reason.PNG) { LocalImagePixels.validatePngBytes(bytes) }
    }
    @Test fun allTruncationsAndBadCrcReject() {
        val bytes = envelope()
        for (n in 0 until bytes.size) rejected { LocalImagePixels.validatePngBytes(bytes.copyOf(n)) }
        val broken = bytes.copyOf();broken[broken.lastIndex] = (broken.last().toInt() xor 1).toByte()
        rejected(LocalImagePixels.Reason.PNG) { LocalImagePixels.validatePngBytes(broken) }
    }
    @Test fun allAnimationChunkTypesReject() {
        for (kind in listOf("acTL","fcTL","fdAT")) rejected(LocalImagePixels.Reason.ANIMATED) {
            LocalImagePixels.validatePngBytes(envelope(extra = chunk(kind,ByteArray(8))))
        }
    }
    @Test fun malformedPngOrderMissingDataAndTrailingBytesReject() {
        val cases = listOf(signature + chunk("IEND",byteArrayOf()),signature + header() + chunk("IEND",byteArrayOf()),
            envelope(extra = header()),envelope() + byteArrayOf(0),signature + header())
        for (bytes in cases) rejected(LocalImagePixels.Reason.PNG) { LocalImagePixels.validatePngBytes(bytes) }
    }
    @Test fun interruptedReaderStopsAndDoesNotClearInterruption() {
        Thread.currentThread().interrupt()
        try {
            try { LocalImagePixels.readPngBytes(ByteArrayInputStream(ByteArray(8)));fail("Interrupted reader must stop") }
            catch (_: InterruptedIOException) { assertTrue(Thread.currentThread().isInterrupted) }
        } finally { Thread.interrupted() }
    }
    @Test fun badIhdrDepthAndColorTypeReject() {
        for ((depth,type) in listOf(3 to 2,3 to 3,8 to 5)) rejected(LocalImagePixels.Reason.PNG) {
            LocalImagePixels.validatePngBytes(envelope(header(depth = depth,type = type)))
        }
    }
    @Test fun sixteenBitPngRejectedBeforeLossyArgbConversion() {
        for (type in listOf(0,2,4,6)) rejected(LocalImagePixels.Reason.BIT_DEPTH) {
            LocalImagePixels.validatePngBytes(envelope(header(depth = 16,type = type)))
        }
    }
    @Test fun unknownCriticalChunkNonConsecutiveOrEmptyDataReject() {
        val cases = listOf(envelope(extra = chunk("ABCD",byteArrayOf(1))),
            envelope(extra = chunk("abct",byteArrayOf(1))),
            signature + header() + chunk("IDAT",byteArrayOf(1)) + chunk("tEXt",byteArrayOf(65,0,66)) +
                chunk("IDAT",byteArrayOf(1)) + chunk("IEND",byteArrayOf()),
            signature + header() + chunk("IDAT",byteArrayOf()) + chunk("IEND",byteArrayOf()))
        for (bytes in cases) rejected(LocalImagePixels.Reason.PNG) { LocalImagePixels.validatePngBytes(bytes) }
    }
    @Test fun indexedPaletteStructureIsRequiredAndBounded() {
        val cases = listOf(signature + header(type = 3) + chunk("IDAT",byteArrayOf(1)) + chunk("IEND",byteArrayOf()),
            envelope(extra = chunk("PLTE",byteArrayOf(1))),
            envelope(header(type = 0),chunk("PLTE",byteArrayOf(0,0,0))),
            envelope(header(depth = 1,type = 3),chunk("PLTE",byteArrayOf(0,0,0))))
        for (bytes in cases) rejected(LocalImagePixels.Reason.PNG) { LocalImagePixels.validatePngBytes(bytes) }
    }
    @Test fun actualPreparedPngHostDecodeMapsAndExportsRealJvmPackets() {
        val png = File("../artwork/generated/portrait-6color.png")
        LocalImagePixels.validatePngBytes(png.inputStream().use { LocalImagePixels.readPngBytes(it) })
        // AGP exposes Android boot stubs at test compile time, excluding javax.imageio.
        // Host JDK's real PNG decoder is reflected only here; never referenced by the APK.
        val decoded = Class.forName("javax.imageio.ImageIO").getMethod("read",File::class.java).invoke(null,png)
        assertNotNull(decoded)
        val type = decoded.javaClass
        val width = type.getMethod("getWidth").invoke(decoded) as Int
        val height = type.getMethod("getHeight").invoke(decoded) as Int
        val argb = type.getMethod("getRGB",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,IntArray::class.java,
            Int::class.javaPrimitiveType,Int::class.javaPrimitiveType)
            .invoke(decoded,0,0,width,height,null,0,width) as IntArray
        val image = LocalImagePixels.fromArgb(width,height,argb)
        val expected = File("../artwork/generated/portrait-6color.ids").readBytes()
        assertArrayEquals(expected,ByteArray(image.colorIds.size) { image.colorIds[it].toByte() })
        val profile = EinkyProtocol.Profile(240,240,mapOf(0 to 0,1 to 1,2 to 3,3 to 2,5 to 6,7 to 5))
        val packets = EinkyProtocol.packets(EinkyProtocol.encode(image.colorIds,profile))
        assertEquals(128,packets.size)
        val directory = File("build/local-wire").apply { mkdirs() }
        packets.forEachIndexed { i, bytes -> File(directory,"packet-%03d.bin".format(i)).writeBytes(bytes) }
        File(directory,"pixels.ids").writeBytes(ByteArray(image.colorIds.size) { image.colorIds[it].toByte() })
    }
}
