package jp.showyou.nfcapdutool

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** UID is classified, memory-only. File writes are serialized, coalesced and atomic. */
class TrafficLog(private val file: File, private val maxBytes: Int = 1024 * 1024) {
    private data class Entry(val privateUid: Boolean, val line: String)
    private val entries = ArrayDeque<Entry>()
    private var bytes = 0
    private var revision = 0L
    private var queued = false
    private var deleteRequested = false
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "traffic-log-writer").apply { isDaemon = true }
    }
    @Volatile var persistenceError: String? = null
        private set
    @Volatile var onPersistenceResult: (() -> Unit)? = null
    init {
        try {
            if (file.exists()) file.forEachLine { line ->
                if (line.startsWith("P\t")) addMemory(Entry(false, line.drop(2)))
            }
        } catch (e: IOException) { persistenceError = "ログ読込失敗: ${e.javaClass.simpleName}: ${e.message}" }
    }
    private fun addMemory(entry: Entry) {
        val size = entry.line.toByteArray(Charsets.UTF_8).size + 3
        if (size > maxBytes) return
        entries.addLast(entry); bytes += size
        while (bytes > maxBytes && entries.isNotEmpty()) {
            bytes -= entries.removeFirst().line.toByteArray(Charsets.UTF_8).size + 3
        }
    }
    @Synchronized fun append(message: String, privateUid: Boolean = false) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.ROOT).format(Date())
        message.lines().forEach { addMemory(Entry(privateUid, "[$stamp] $it")) }
        deleteRequested = false
        scheduleWrite()
    }
    private fun scheduleWrite() {
        revision++
        if (queued) return
        queued = true
        writer.execute { persistLoop() }
    }
    private data class Snapshot(val revision: Long, val delete: Boolean, val text: String)
    private fun persistLoop() {
        while (true) {
            val snapshot = synchronized(this) {
                Snapshot(revision, deleteRequested, entries.filterNot { it.privateUid }.joinToString("") { "P\t${it.line}\n" })
            }
            val temp = File(file.parentFile, file.name + ".tmp")
            try {
                if (snapshot.delete) {
                    Files.deleteIfExists(file.toPath()); Files.deleteIfExists(temp.toPath())
                } else {
                    temp.writeText(snapshot.text)
                    try {
                        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                persistenceError = null
            } catch (e: IOException) {
                persistenceError = "ログ保存/消去失敗（メモリ表示のみ維持）: ${e.javaClass.simpleName}: ${e.message}"
            }
            onPersistenceResult?.invoke()
            val complete = synchronized(this) {
                if (snapshot.revision == revision) { queued = false; true } else false
            }
            if (complete) return
        }
    }
    @Synchronized fun text(includeUid: Boolean = false): String =
        entries.filter { includeUid || !it.privateUid }.joinToString("\n") { it.line }
    @Synchronized fun clear() {
        entries.clear(); bytes = 0; deleteRequested = true; scheduleWrite()
    }
    /** Test/verification barrier; never call from the Android main thread. */
    fun awaitPersistence() { writer.submit { }.get(10, TimeUnit.SECONDS) }
}
