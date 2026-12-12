package jp.showyou.nfcapdutool

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Internal source rasters (including supplied artwork), not real display/NFC observations. */
class DemoImageTest {
    @Test fun dimensionsAndSixColors() {
        for (kind in DemoImage.Kind.entries) {
            val image = DemoImage.create(kind)
            assertEquals(240*240,image.colorIds.size)
            assertEquals(setOf(0,1,2,3,5,7),image.colorIds.toSet())
            assertEquals(image.colorIds.size,image.argb().size)
        }
    }
    @Test fun deterministicAndIndependent() {
        val first=DemoImage.create(DemoImage.Kind.ICON)
        val second=DemoImage.create(DemoImage.Kind.ICON)
        assertArrayEquals(first.colorIds,second.colorIds)
        first.colorIds[0]=7
        assertNotEquals(first.colorIds[0],second.colorIds[0])
    }
    @Test fun calibrationPatchesAndOrientation() {
        val p=DemoImage.create(DemoImage.Kind.CALIBRATION).colorIds
        intArrayOf(0,1,2,3,5,7).forEachIndexed { i,c ->
            assertEquals(c,p[(28+(i/3)*92+15)*240+(i%3)*80+20])
        }
        assertEquals(2,p[9*240+74])
        assertEquals(1,p[230*240+74])
    }
    @Test(expected=IllegalArgumentException::class) fun unknownColorRejected() { DemoImage.rgb(4) }
    @Test fun exportAuthenticPreviewData() {
        val dir=File("build/poc-previews").apply { mkdirs() }
        for (kind in DemoImage.Kind.entries) {
            val p=DemoImage.create(kind).argb()
            File(dir,"${kind.name.lowercase()}.ppm").outputStream().use { out ->
                out.write("P6\n240 240\n255\n".toByteArray(Charsets.US_ASCII))
                p.forEach { out.write(it ushr 16 and 255); out.write(it ushr 8 and 255); out.write(it and 255) }
            }
        }
    }
}
