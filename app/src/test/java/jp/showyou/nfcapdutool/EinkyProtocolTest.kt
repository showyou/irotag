package jp.showyou.nfcapdutool

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class EinkyProtocolTest {
    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()
    // Synthetic/redacted fixture, NOT the actual device response. Sensitive C1 is 00000000.
    private fun info() = hex("A0 07 F0 07 60 00 F0 00 F0 A1 07 01 FF FF FF FF FF FF B1 01 21 B2 01 14 B3 01 00 C0 04 20 1E A0 01 C1 04 00 00 00 00 D1 07 01 20 00 00 00 00 00 E0 0E 46 E0 00 80 01 81 02 83 03 82 05 86 07 85 90 00")
    private fun profile() = EinkyProtocol.validateInfo(info())
    private fun u(b: Byte) = b.toInt() and 255
    private fun fails(block: () -> Unit): Exception {
        try { block() } catch (e: Exception) { return e }
        throw AssertionError("Expected failure")
    }
    @Test fun strictInfoAndOpaqueIdentity() {
        assertEquals(66, info().size)
        assertEquals(240, profile().width)
        assertEquals(240, profile().height)
        assertEquals(mapOf(0 to 0, 1 to 1, 2 to 3, 3 to 2, 5 to 6, 7 to 5), profile().channels)
        val changed = info(); for (i in 35..38) changed[i] = 0xAA.toByte()
        assertEquals(profile(), EinkyProtocol.validateInfo(changed))
        val command = EinkyProtocol.INFO_COMMAND; command[0] = 1
        assertArrayEquals(hex("00 D1 00 00 00"), EinkyProtocol.INFO_COMMAND)
    }
    @Test fun rejectsEveryGuardMutationTruncationDuplicateUnknownAndLength() {
        for (i in listOf(2,3,4,5,6,7,8,29,30,31,32,41,42,43,44,45,46,47) + (50..63)) {
            val changed = info(); changed[i] = (u(changed[i]) xor 1).toByte()
            fails { EinkyProtocol.validateInfo(changed) }
        }
        for (n in 0..65) fails { EinkyProtocol.validateInfo(info().copyOf(n)) }
        fails { EinkyProtocol.validateInfo(info() + byteArrayOf(0)) }
        for (i in listOf(1,10,19,22,25,28,34,40,49)) {
            val changed = info(); changed[i] = (u(changed[i]) + 1).toByte()
            fails { EinkyProtocol.validateInfo(changed) }
        }
        val duplicate = info(); duplicate[21] = 0xB1.toByte()
        fails { EinkyProtocol.validateInfo(duplicate) }
        val unknown = info(); unknown[21] = 0xB4.toByte()
        fails { EinkyProtocol.validateInfo(unknown) }
        val badSw = info(); badSw[64] = 0x69
        fails { EinkyProtocol.validateInfo(badSw) }
    }
    @Test fun colorsDimensionsAndContinuousReverseScan() {
        for ((id, nibble) in profile().channels) {
            val encoded = EinkyProtocol.encode(IntArray(57600) { id }, profile())
            assertEquals(4, encoded.size)
            assertTrue(encoded.all { it.size == 7200 && it.all { b -> u(b) == nibble * 17 } })
        }
        val pixels = IntArray(57600) { 1 }
        // Four asymmetric corners; first output pixels are source[239], [238].
        pixels[0] = 0; pixels[239] = 2
        pixels[57360] = 5; pixels[57599] = 7
        pixels[238] = 3; pixels[237] = 5; pixels[236] = 7
        // Next output row starts with source[479], [478], not the bottom row.
        pixels[479] = 7; pixels[478] = 2
        // Each 7200-byte quarter is 60 complete rows of the SAME 4bpp stream.
        for (quarter in 1..3) {
            val precedingRow = (quarter * 60 - 1) * 240
            val followingRow = quarter * 60 * 240
            pixels[precedingRow + 1] = 2; pixels[precedingRow] = 3
            pixels[followingRow + 239] = 5; pixels[followingRow + 238] = 7
        }
        val out = EinkyProtocol.encode(pixels, profile())
        assertEquals(0x32, u(out[0][0])); assertEquals(0x65, u(out[0][1]))
        assertEquals(0x10, u(out[0][119])) // top-left is the LOW nibble
        assertEquals(0x53, u(out[0][120])) // next row, still right-to-left
        for (quarter in 1..3) {
            assertEquals(0x32, u(out[quarter - 1].last()))
            assertEquals(0x65, u(out[quarter][0]))
        }
        assertEquals(0x51, u(out[3][59 * 120])) // bottom-right
        assertEquals(0x16, u(out[3].last())) // bottom-left
        for (id in listOf(-1,4,6,8,255)) {
            val invalid = pixels.copyOf(); invalid[123] = id
            fails { EinkyProtocol.encode(invalid, profile()) }
        }
        fails { EinkyProtocol.encode(IntArray(1), profile()) }
        fails { EinkyProtocol.encode(pixels, profile().copy(width = 239)) }
        fails { EinkyProtocol.encode(pixels, profile().copy(height = 241)) }
        fails { EinkyProtocol.encode(pixels, profile().copy(channels = mapOf(0 to 15))) }
    }
    /** Synthetic display emulator: photo-inferred scan hypothesis, NOT hardware measurement.
     * Consume the wire stream independently of encode's source-index calculation:
     * high nibble first, physical X descending, physical Y ascending, no reset at quarters.
     */
    private fun emulatePhotoInferredDisplay(buffers: List<ByteArray>): IntArray {
        assertEquals(4, buffers.size)
        assertTrue(buffers.all { it.size == 7200 })
        val display = IntArray(240 * 240) { -1 }
        var x = 239
        var y = 0
        for (buffer in buffers) for (byte in buffer) for (shift in listOf(4, 0)) {
            val color = when ((u(byte) ushr shift) and 15) {
                0 -> 0
                1 -> 1
                3 -> 2
                2 -> 3
                6 -> 5
                5 -> 7
                else -> throw AssertionError("Unknown wire color")
            }
            assertTrue("More than 57600 wire pixels", y < 240)
            display[y * 240 + x] = color
            x--
            if (x < 0) { x = 239; y++ }
        }
        assertEquals(240, y)
        assertEquals(239, x)
        return display
    }

    @Test fun syntheticDisplayEmulatorCorrectsOnlyYForEveryPixel() {
        val ids = intArrayOf(0, 1, 2, 3, 5, 7)
        val pixels = IntArray(240 * 240) { i ->
            val x = i % 240
            val y = i / 240
            ids[(x * 17 + y * 31 + x * y + x / 7 + y / 11) % ids.size]
        }
        pixels[0] = 0; pixels[239] = 2
        pixels[57360] = 5; pixels[57599] = 7
        val displayed = emulatePhotoInferredDisplay(EinkyProtocol.encode(pixels, profile()))
        assertArrayEquals(pixels, displayed)

        // Reproduce ONLY the previous full-array-reverse wire order as a regression control.
        val wireCodes = intArrayOf(0, 1, 3, 2, -1, 6, -1, 5)
        val legacyPacked = ByteArray(28800)
        val reversed = pixels.reversedArray()
        for (i in legacyPacked.indices) {
            legacyPacked[i] = ((wireCodes[reversed[2 * i]] shl 4) or
                wireCodes[reversed[2 * i + 1]]).toByte()
        }
        val legacyDisplay = emulatePhotoInferredDisplay(
            List(4) { legacyPacked.copyOfRange(it * 7200, (it + 1) * 7200) })
        var changed = false
        for (y in 0 until 240) for (x in 0 until 240) {
            val index = y * 240 + x
            // All 57600 pixels retain X; only the old physical Y was inverted.
            assertEquals("corrected ($x,$y)", pixels[index], displayed[index])
            assertEquals("legacy ($x,$y)", pixels[(239 - y) * 240 + x], legacyDisplay[index])
            assertEquals("Y-only correction ($x,$y)", legacyDisplay[(239 - y) * 240 + x], displayed[index])
            if (displayed[index] != legacyDisplay[index]) changed = true
        }
        assertTrue("Asymmetric fixture must detect the original Y inversion", changed)
    }

    @Test fun literalBoundariesAndExportForNativeVerification() {
        val dir = File("build/poc-fixtures"); assertTrue(dir.mkdirs() || dir.isDirectory)
        for (n in listOf(4,18,19,238,239,273,274,528,1200,2000)) {
            val raw = ByteArray(n) { ((it * 37 + n) and 255).toByte() }
            val encoded = EinkyProtocol.literalLzo(raw)
            var cursor = 0
            val decodedLength = if (u(encoded[0]) > 17) { cursor = 1; u(encoded[0]) - 17 }
            else {
                cursor = 1; var length = 18
                while (encoded[cursor] == 0.toByte()) { length += 255; cursor++ }
                length + u(encoded[cursor++])
            }
            assertEquals(n, decodedLength)
            assertArrayEquals(raw, encoded.copyOfRange(cursor, cursor + n))
            assertArrayEquals(hex("11 00 00"), encoded.copyOfRange(cursor + n, encoded.size))
            if (n == 2000) assertEquals(2012, encoded.size)
            if (n == 1200) assertEquals(1209, encoded.size)
            File(dir, "literal-$n.raw").writeBytes(raw)
            File(dir, "literal-$n.lzo").writeBytes(encoded)
        }
        for (n in listOf(0,1,2,3,2001)) fails { EinkyProtocol.literalLzo(ByteArray(n)) }
    }
    @Test fun packetFramingOrderFlagsAndContents() {
        val buffers = List(4) { b -> ByteArray(7200) { (it + b).toByte() } }
        val packets = EinkyProtocol.packets(buffers)
        assertEquals(128, packets.size)
        var index = 0
        for (buffer in 0..3) for (block in 0..3) {
            val count = if (block == 3) 5 else 9
            val joined = mutableListOf<Byte>()
            for (fragment in 0 until count) {
                val packet = packets[index++]
                assertEquals(0xF0, u(packet[0])); assertEquals(0xD3, u(packet[1]))
                assertEquals(buffer, u(packet[2])); assertEquals(if (fragment == count - 1) 1 else 0, u(packet[3]))
                assertEquals(packet.size - 5, u(packet[4]))
                assertEquals(block, u(packet[5])); assertEquals(fragment, u(packet[6]))
                assertTrue(packet.size in 8..257)
                joined.addAll(packet.drop(7))
            }
            val raw = buffers[buffer].copyOfRange(block * 2000, minOf(block * 2000 + 2000, 7200))
            assertArrayEquals(EinkyProtocol.literalLzo(raw), joined.toByteArray())
        }
        fails { EinkyProtocol.packets(emptyList()) }
        fails { EinkyProtocol.packets(List(4) { ByteArray(7199) }) }
    }
    @Test fun strictAckAndPoll() {
        EinkyProtocol.requireAck(hex("90 00"), "test")
        for (bad in listOf("90", "69 82", "00 90 00", "90 00 00")) fails { EinkyProtocol.requireAck(hex(bad), "test") }
        assertFalse(EinkyProtocol.pollBusy(hex("00 90 00")))
        assertTrue(EinkyProtocol.pollBusy(hex("01 90 00")))
        for (bad in listOf("90 00", "02 90 00", "01 69 82", "01 90 00 00", "01")) fails { EinkyProtocol.pollBusy(hex(bad)) }
        fails { EinkyProtocol.pollBusy(byteArrayOf()) }
    }
    private class Harness {
        var clock = 0L
        var stop = false
        var hook: ((ByteArray) -> ByteArray)? = null
        val commands = mutableListOf<ByteArray>()
        val sleeps = mutableListOf<Long>()
        val messages = mutableListOf<String>()
        fun run() = EinkyTransfer().run(IntArray(57600) { 1 }, { command ->
            commands += command.copyOf()
            hook?.invoke(command) ?: when (uStatic(command[1])) {
                0xD1 -> EinkyProtocolTest().info()
                0xDE -> byteArrayOf(0, 0x90.toByte(), 0)
                else -> byteArrayOf(0x90.toByte(), 0)
            }
        }, { stop }, { messages += it }, { clock }, { sleeps += it; clock += it })
        private fun uStatic(b: Byte) = b.toInt() and 255
    }
    @Test fun fullSequenceWithoutAuthenticationOrConfiguration() {
        val h = Harness(); var polls = 0
        h.hook = { command -> when(u(command[1])) {
            0xD1 -> info()
            0xDE -> if (polls++ == 0) hex("01 90 00") else hex("00 90 00")
            else -> hex("90 00")
        } }
        h.run()
        assertEquals(132, h.commands.size)
        assertArrayEquals(EinkyProtocol.INFO_COMMAND, h.commands.first())
        val packets = EinkyProtocol.packets(EinkyProtocol.encode(IntArray(57600) { 1 }, profile()))
        packets.forEachIndexed { i, packet -> assertArrayEquals(packet, h.commands[i + 1]) }
        assertArrayEquals(hex("F0 D4 85 80 00"), h.commands[129])
        assertArrayEquals(hex("F0 DE 00 00 01"), h.commands[130])
        assertArrayEquals(hex("F0 DE 00 00 01"), h.commands[131])
        assertEquals(3750L, h.clock)
        assertTrue(h.sleeps.all { it in 1L..50L })
        assertEquals("更新待ち終了候補。実画面を確認してください", h.messages.last())
        assertTrue(h.commands.all { u(it[1]) in listOf(0xD1,0xD3,0xD4,0xDE) })
    }
    @Test fun mismatchOrInvalidAckNeverRefreshes() {
        val initial = Harness(); initial.hook = { info().also { it[42] = 0x21 } }
        fails { initial.run() }; assertEquals(1, initial.commands.size)
        val midway = Harness(); midway.hook = { c -> if (u(c[1]) == 0xD1) info() else hex("69 82") }
        fails { midway.run() }; assertEquals(2, midway.commands.size)
        assertFalse(midway.commands.any { u(it[1]) == 0xD4 })
        val refresh = Harness(); refresh.hook = { c -> when (u(c[1])) {
            0xD1 -> info(); 0xD4 -> hex("90 00 00"); else -> hex("90 00")
        } }
        fails { refresh.run() }; assertEquals(130, refresh.commands.size)
    }
    @Test fun cancelBeforeDuringExchangeAndWaitStopsCommands() {
        val before = Harness(); before.stop = true
        fails { before.run() }; assertEquals(0, before.commands.size)
        val during = Harness(); during.hook = { during.stop = true; info() }
        fails { during.run() }; assertEquals(1, during.commands.size)
        val wait = Harness(); wait.hook = { c -> when (u(c[1])) {
            0xD1 -> info(); 0xD4 -> { wait.stop = true; hex("90 00") }; else -> hex("90 00")
        } }
        fails { wait.run() }; assertEquals(130, wait.commands.size)
        var clock = 0L; var count = 0
        fails { EinkyTransfer().run(IntArray(57600), { c -> count++; if (u(c[1]) == 0xD1) info() else hex("90 00") },
            { clock >= 100 }, {}, { clock }, { clock += it }) }
        assertEquals(130, count); assertEquals(100L, clock)
    }
    @Test fun totalAndPollingTimeoutAndMalformedPollStopImmediately() {
        val total = Harness(); total.hook = { total.clock = 150000; info() }
        assertTrue(fails { total.run() } is IOException); assertEquals(1, total.commands.size)
        val busy = Harness(); busy.hook = { c -> when (u(c[1])) {
            0xD1 -> info(); 0xDE -> hex("01 90 00"); else -> hex("90 00")
        } }
        assertTrue(fails { busy.run() } is IOException)
        assertEquals(90000L, busy.clock)
        assertEquals(0xDE, u(busy.commands.last()[1]))
        val malformed = Harness(); malformed.hook = { c -> when(u(c[1])) {
            0xD1 -> info(); 0xDE -> hex("02 90 00"); else -> hex("90 00")
        } }
        fails { malformed.run() }; assertEquals(131, malformed.commands.size)
    }
    @Test fun remainingBudgetIsProvidedBeforeEachIo() {
        var clock = 0L
        var polls = 0
        var count = 0
        val budgets = mutableListOf<Long>()
        EinkyTransfer().run(IntArray(57600) { 1 }, { c ->
            count++
            when(u(c[1])) {
                0xD1 -> info()
                0xDE -> if (polls++ == 0) hex("01 90 00") else hex("00 90 00")
                else -> hex("90 00")
            }
        }, { false }, {}, { clock }, { clock += it }, { budgets += it })
        assertEquals(count, budgets.size)
        assertEquals(150000L, budgets.first())
        assertEquals(87000L, budgets[130])
        assertEquals(86250L, budgets[131])
        assertTrue(budgets.all { it > 0 && it <= 150000 })
    }
    @Test fun arbitraryFailureDataNeverEntersSafeError() {
        val secret = "sensitive device RX identifier"
        assertFalse(EinkyProtocol.safeError(IOException(secret)).contains(secret))
        assertEquals("INFOガードが一致しません", EinkyProtocol.safeError(IllegalArgumentException("INFOガードが一致しません")))
        assertEquals("画像転送: 厳密な9000応答ではありません", EinkyProtocol.safeError(IllegalStateException("画像転送: 厳密な9000応答ではありません")))
    }
    @Test fun interruptAndExchangeExceptionDoNotSendMore() {
        val h = Harness()
        try { Thread.currentThread().interrupt(); fails { h.run() }; assertEquals(0, h.commands.size) }
        finally { Thread.interrupted() }
        h.hook = { throw IOException("transport") }
        assertTrue(fails { h.run() } is IOException); assertEquals(1, h.commands.size)
        var clock = 0L; var count = 0
        try {
            assertTrue(fails { EinkyTransfer().run(IntArray(57600), { c -> count++; if (u(c[1]) == 0xD1) info() else hex("90 00") },
                { false }, {}, { clock }, { throw InterruptedException("fake") }) } is IOException)
            assertTrue(Thread.currentThread().isInterrupted); assertEquals(130, count)
        } finally { Thread.interrupted() }
    }
}
