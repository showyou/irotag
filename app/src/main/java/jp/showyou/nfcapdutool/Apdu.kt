package jp.showyou.nfcapdutool

object Apdu {
    fun parse(text: String): ByteArray {
        require(text.all { it in "0123456789abcdefABCDEF:" || it.isWhitespace() }) { "16進数・空白・コロンのみ使用できます" }
        val hex = text.filterNot { it.isWhitespace() || it == ':' }
        require(hex.isNotEmpty()) { "コマンドを入力してください" }
        require(hex.length % 2 == 0) { "16進数が奇数桁です" }
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 255) }
    fun status(response: ByteArray): String {
        if (response.size < 2) return "SW1/SW2: 取得不可（応答が2バイト未満）"
        val sw1 = response[response.size - 2].toInt() and 255
        val sw2 = response.last().toInt() and 255
        val code = "%02X%02X".format(sw1, sw2)
        val meaning = when(code) {
            "9000" -> "正常終了"
            "6A82" -> "ファイルまたはアプリケーションが見つからない"
            "6D00" -> "命令コード非対応"
            "6E00" -> "クラスバイト非対応"
            "6700" -> "長さ不正"
            "6985" -> "使用条件未充足"
            else -> "未定義／個別仕様を確認"
        }
        return "SW候補: $code (SW1=%02X, SW2=%02X): $meaning\n末尾2バイトをAPDU形式と仮定。独自プロトコルでは意味が異なる場合があります。".format(sw1, sw2)
    }
    fun timeout(text: String): Int {
        val value = text.toIntOrNull()
        require(value != null && value in 1..120000) { "タイムアウトは1〜120000 msの整数で指定してください" }
        return value
    }
}
