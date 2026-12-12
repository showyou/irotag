package jp.showyou.nfcapdutool

import java.io.ByteArrayOutputStream

/** Experimental, narrowly guarded protocol derived from DITHR
 * c534b661c5ad5aa997c86f189713fd705deb4d52. Not a general device driver.
 * 240x240 / six-color / packed 4bpp interpretation remains a hardware hypothesis.
 */
object EinkyProtocol {
    val INFO_COMMAND: ByteArray get() = bytes(0x00, 0xD1, 0x00, 0x00, 0x00)
    data class Profile(val width: Int, val height: Int, val channels: Map<Int, Int>)
    private val mapping = mapOf(0 to 0, 1 to 1, 2 to 3, 3 to 2, 5 to 6, 7 to 5)
    private val lengths = mapOf(0xA0 to 7, 0xA1 to 7, 0xB1 to 1, 0xB2 to 1,
        0xB3 to 1, 0xC0 to 4, 0xC1 to 4, 0xD1 to 7, 0xE0 to 14)
    private val guards = mapOf(
        0xA0 to bytes(0xF0, 0x07, 0x60, 0x00, 0xF0, 0x00, 0xF0),
        0xC0 to bytes(0x20, 0x1E, 0xA0, 0x01),
        0xD1 to bytes(0x01, 0x20, 0, 0, 0, 0, 0),
        0xE0 to bytes(0x46, 0xE0, 0, 0x80, 1, 0x81, 2, 0x83, 3, 0x82, 5, 0x86, 7, 0x85)
    )
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun u(b: Byte) = b.toInt() and 255

    fun validateInfo(reply: ByteArray): Profile {
        require(reply.size == 66) { "INFO応答長が一致しません" }
        requireAck(reply.copyOfRange(64, 66), "INFO")
        val seen = mutableSetOf<Int>()
        var pos = 0
        while (pos < 64) {
            require(pos + 2 <= 64) { "INFO TLVが途切れています" }
            val tag = u(reply[pos++])
            val len = u(reply[pos++])
            require(seen.add(tag)) { "INFOタグが重複しています" }
            require(lengths[tag] == len && pos + len <= 64) { "INFOタグ構造が一致しません" }
            guards[tag]?.let {
                require(it.contentEquals(reply.copyOfRange(pos, pos + len))) { "INFOガードが一致しません" }
            }
            // C1 is opaque and sensitive: neither restrict its value nor include it in errors/logs.
            pos += len
        }
        require(pos == 64 && seen == lengths.keys) { "INFOタグ集合が一致しません" }
        return Profile(240, 240, mapping.toMap())
    }

    fun encode(colorIds: IntArray, profile: Profile): List<ByteArray> {
        require(profile.width == 240 && profile.height == 240 && profile.channels == mapping) {
            "対応する画像寸法・色コードではありません"
        }
        require(colorIds.size == 240 * 240) { "画像画素数が一致しません" }
        val packed = ByteArray(28800)
        // Input stays top-left row-major. Preserve right-to-left X scanning, but
        // send top rows first: full-array reversal also inverted Y on the device.
        var outputByte = 0
        for (y in 0 until profile.height) {
            val rowStart = y * profile.width
            for (x in profile.width - 1 downTo 0 step 2) {
                val hi = mapping[colorIds[rowStart + x]]
                    ?: throw IllegalArgumentException("未対応の色IDです")
                val lo = mapping[colorIds[rowStart + x - 1]]
                    ?: throw IllegalArgumentException("未対応の色IDです")
                packed[outputByte++] = ((hi shl 4) or lo).toByte()
            }
        }
        // Contiguous quarters of one nibble stream, NOT independent color bitplanes.
        return List(4) { packed.copyOfRange(it * 7200, (it + 1) * 7200) }
    }

    fun literalLzo(input: ByteArray): ByteArray {
        require(input.size in 4..2000) { "LZOブロック長が範囲外です" }
        val out = ByteArrayOutputStream()
        if (input.size <= 238) out.write(17 + input.size)
        else {
            out.write(0)
            var remaining = input.size - 18
            while (remaining > 255) { out.write(0); remaining -= 255 }
            out.write(remaining)
        }
        out.write(input)
        out.write(bytes(0x11, 0, 0))
        return out.toByteArray()
    }

    fun packets(buffers: List<ByteArray>): List<ByteArray> {
        require(buffers.size == 4 && buffers.all { it.size == 7200 }) { "転送バッファ寸法が一致しません" }
        val result = mutableListOf<ByteArray>()
        buffers.forEachIndexed { bufferIndex, buffer ->
            for (blockIndex in 0..3) {
                val start = blockIndex * 2000
                val compressed = literalLzo(buffer.copyOfRange(start, minOf(start + 2000, buffer.size)))
                var offset = 0
                var fragment = 0
                while (offset < compressed.size) {
                    val end = minOf(offset + 250, compressed.size)
                    result += bytes(0xF0, 0xD3, bufferIndex, if (end == compressed.size) 1 else 0,
                        end - offset + 2, blockIndex, fragment) + compressed.copyOfRange(offset, end)
                    offset = end
                    fragment++
                }
            }
        }
        return result
    }

    /** No arbitrary exception messages (possibly containing device data) enter the PoC log. */
    fun safeError(error: Exception): String {
        val allowed = setOf(
            "INFO応答長が一致しません", "INFO TLVが途切れています", "INFOタグが重複しています",
            "INFOタグ構造が一致しません", "INFOガードが一致しません", "INFOタグ集合が一致しません",
            "対応する画像寸法・色コードではありません", "画像画素数が一致しません", "未対応の色IDです",
            "LZOブロック長が範囲外です", "転送バッファ寸法が一致しません", "更新状態応答の形式が不正です",
            "転送を中止しました", "転送の総制限時間を超えました", "更新待ちの制限時間を超えました",
            "転送待機が中断されました", "接続が変わりました", "操作を中断しました", "接続セッションが無効です"
        ) + listOf("INFO", "画像転送", "更新要求", "更新状態").map { "$it: 厳密な9000応答ではありません" }
        return error.message?.takeIf { it in allowed } ?: "通信または処理エラー（詳細の生データは非記録）"
    }

    fun requireAck(response: ByteArray, stage: String) {
        check(response.contentEquals(bytes(0x90, 0))) { "$stage: 厳密な9000応答ではありません" }
    }
    fun pollBusy(response: ByteArray): Boolean {
        check(response.size == 3 && (u(response[0]) == 0 || u(response[0]) == 1)) {
            "更新状態応答の形式が不正です"
        }
        requireAck(response.copyOfRange(1, 3), "更新状態")
        return u(response[0]) == 1
    }
}
