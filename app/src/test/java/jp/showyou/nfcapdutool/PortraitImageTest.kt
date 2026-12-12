package jp.showyou.nfcapdutool

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class PortraitImageTest {
    @Test fun suppliedPortraitMatchesPreparedPixelsAndIsIndependent() {
        val raw = File("../artwork/generated/portrait-6color.ids").readBytes()
        val actual = DemoImage.create(DemoImage.Kind.PORTRAIT).colorIds
        assertEquals(57600, actual.size)
        assertArrayEquals(raw, ByteArray(actual.size) { actual[it].toByte() })
        assertEquals(setOf(0,1,2,3,5,7), actual.toSet())
        fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(PortraitImage.PIXELS_SHA256, sha(raw))
        assertEquals("a89644229f83a76d8e6b5d98b6325974216979e0a03014024599fe32fc284bf3", PortraitImage.SOURCE_SHA256)
        assertEquals(PortraitImage.SOURCE_SHA256, sha(File("../artwork/source/user-portrait.png").readBytes()))
        val second = DemoImage.create(DemoImage.Kind.PORTRAIT).colorIds
        actual[0] = if (actual[0] == 0) 1 else 0
        assertNotEquals(actual[0], second[0])
    }
    @Test fun exportActualJvmPortraitPacketsForIndependentDecode() {
        val image = DemoImage.create(DemoImage.Kind.PORTRAIT).colorIds
        val profile = EinkyProtocol.Profile(240,240,mapOf(0 to 0,1 to 1,2 to 3,3 to 2,5 to 6,7 to 5))
        val buffers = EinkyProtocol.encode(image,profile)
        val packets = EinkyProtocol.packets(buffers)
        assertEquals(128, packets.size)
        val directory = File("build/portrait-wire").apply { mkdirs() }
        packets.forEachIndexed { index, bytes -> File(directory,"packet-%03d.bin".format(index)).writeBytes(bytes) }
        File(directory,"pixels.ids").writeBytes(ByteArray(image.size) { image[it].toByte() })
    }
}
