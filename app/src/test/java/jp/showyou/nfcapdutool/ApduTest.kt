package jp.showyou.nfcapdutool
// テストフィクスチャ：UID・コマンド・応答は実タグの観測結果ではない。
import org.junit.Assert.*
import org.junit.Test

class ApduTest {
    private val expected = byteArrayOf(0, 0xD1.toByte(), 0, 0, 0)
    @Test fun compact() = assertArrayEquals(expected, Apdu.parse("00D1000000"))
    @Test fun spaces() = assertArrayEquals(expected, Apdu.parse("00 D1 00 00 00"))
    @Test fun colons() = assertArrayEquals(expected, Apdu.parse("00:D1:00:00:00"))
    @Test fun mixedLowercaseAndWhitespace() = assertArrayEquals(expected, Apdu.parse(" 00:d1\t00\n00 00 "))
    @Test fun signedBytesRoundtrip() {
        val bytes = byteArrayOf(0, 0x7F, 0x80.toByte(), 0xFF.toByte())
        assertEquals("00 7F 80 FF", Apdu.hex(bytes)); assertArrayEquals(bytes, Apdu.parse(Apdu.hex(bytes)))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsEmpty() { Apdu.parse("") }
    @Test(expected = IllegalArgumentException::class) fun rejectsOnlySeparators() { Apdu.parse(" : \n") }
    @Test(expected = IllegalArgumentException::class) fun rejectsOddDigits() { Apdu.parse("00 D") }
    @Test(expected = IllegalArgumentException::class) fun rejectsNonhex() { Apdu.parse("00 GG") }
    @Test(expected = IllegalArgumentException::class) fun rejectsPrefix() { Apdu.parse("0x00") }
    @Test(expected = IllegalArgumentException::class) fun rejectsHyphen() { Apdu.parse("00-D1") }
    @Test(expected = IllegalArgumentException::class) fun rejectsFullwidth() { Apdu.parse("００") }
    @Test fun handlesEveryByte() {
        val all = ByteArray(256) { it.toByte() }; assertArrayEquals(all, Apdu.parse(Apdu.hex(all)))
    }
    @Test fun statusMappingsAndCaveat() {
        mapOf("9000" to "正常終了", "6A82" to "見つからない", "6D00" to "命令コード", "6E00" to "クラスバイト", "6700" to "長さ不正", "6985" to "使用条件").forEach { (sw, meaning) ->
            val status = Apdu.status(Apdu.parse("A0 03 $sw"))
            assertTrue(status, status.contains(sw)); assertTrue(status, status.contains(meaning))
            assertTrue(status.contains("独自プロトコル")); assertTrue(status.contains("SW1=")); assertTrue(status.contains("SW2="))
        }
    }
    @Test fun unknownStatusRemainsCandidate() { assertTrue(Apdu.status(Apdu.parse("1234")).contains("未定義")) }
    @Test fun emptyAndOneByteResponsesHaveNoStatus() {
        assertTrue(Apdu.status(byteArrayOf()).contains("取得不可")); assertTrue(Apdu.status(byteArrayOf(0x90.toByte())).contains("取得不可"))
    }
    @Test fun timeoutBounds() { assertEquals(1, Apdu.timeout("1")); assertEquals(10000, Apdu.timeout("10000")); assertEquals(120000, Apdu.timeout("120000")) }
    @Test(expected = IllegalArgumentException::class) fun zeroTimeout() { Apdu.timeout("0") }
    @Test(expected = IllegalArgumentException::class) fun negativeTimeout() { Apdu.timeout("-1") }
    @Test(expected = IllegalArgumentException::class) fun tooLargeTimeout() { Apdu.timeout("120001") }
    @Test(expected = IllegalArgumentException::class) fun overflowingTimeout() { Apdu.timeout("999999999999999999999") }
    @Test(expected = IllegalArgumentException::class) fun malformedTimeout() { Apdu.timeout("1.5") }
}
