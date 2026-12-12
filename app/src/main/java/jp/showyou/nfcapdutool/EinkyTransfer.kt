package jp.showyou.nfcapdutool

import java.io.IOException

/** One attempt only. No authentication, configuration, retry, or automatic resume. */
class EinkyTransfer {
    fun run(
        colorIds: IntArray,
        exchange: (ByteArray) -> ByteArray,
        cancelled: () -> Boolean,
        progress: (String) -> Unit,
        nowMs: () -> Long = { System.nanoTime() / 1000000 },
        sleepMs: (Long) -> Unit = { Thread.sleep(it) },
        beforeExchange: (Long) -> Unit = {}
    ) {
        val start = nowMs()
        var pollStart: Long? = null
        fun checkActive() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw IOException("転送を中止しました")
            val now = nowMs()
            if (now - start >= 150000) throw IOException("転送の総制限時間を超えました")
            pollStart?.let { if (now - it >= 90000) throw IOException("更新待ちの制限時間を超えました") }
        }
        fun send(command: ByteArray): ByteArray {
            checkActive()
            val now = nowMs()
            val remaining = minOf(150000L - (now - start), pollStart?.let { 90000L - (now - it) } ?: Long.MAX_VALUE)
            // Android adapter clamps its per-command timeout to this remaining budget.
            beforeExchange(remaining)
            checkActive()
            val response = exchange(command)
            checkActive()
            return response
        }
        fun waitFor(ms: Long) {
            val waitStart = nowMs()
            while (true) {
                checkActive()
                val remaining = ms - (nowMs() - waitStart)
                if (remaining <= 0) return
                try { sleepMs(minOf(50, remaining)) }
                catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("転送待機が中断されました", e)
                }
            }
        }
        checkActive()
        progress("機器情報を再取得して照合しています")
        val profile = EinkyProtocol.validateInfo(send(EinkyProtocol.INFO_COMMAND))
        checkActive()
        val packets = EinkyProtocol.packets(EinkyProtocol.encode(colorIds, profile))
        packets.forEachIndexed { index, packet ->
            EinkyProtocol.requireAck(send(packet), "画像転送")
            progress("画像転送 ${index + 1}/${packets.size}")
        }
        EinkyProtocol.requireAck(send(byteArrayOf(0xF0.toByte(), 0xD4.toByte(), 0x85.toByte(), 0x80.toByte(), 0)), "更新要求")
        pollStart = nowMs()
        progress("更新状態を待っています。実画面の完了保証ではありません")
        waitFor(3000)
        while (EinkyProtocol.pollBusy(send(byteArrayOf(0xF0.toByte(), 0xDE.toByte(), 0, 0, 1)))) {
            waitFor(750)
        }
        checkActive()
        progress("更新待ち終了候補。実画面を確認してください")
    }
}
