package jp.showyou.nfcapdutool
// テストフィクスチャ：UID・TX/RXは実タグの観測結果ではない。
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrafficLogTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun uidExcludedByDefaultAndNeverPersisted() {
        val file = folder.newFile(); val log = TrafficLog(file)
        log.append("NFC Tag detected"); log.append("UID: 12 34", true); log.append("TX: 00 D1")
        assertFalse(log.text().contains("12 34")); assertTrue(log.text(true).contains("12 34"))
        log.awaitPersistence()
        assertFalse(file.readText().contains("12 34")); assertFalse(TrafficLog(file).text(true).contains("12 34"))
        assertTrue(TrafficLog(file).text().contains("TX: 00 D1"))
    }
    @Test fun multilineUidClassificationIsPreserved() {
        val log = TrafficLog(folder.newFile()); log.append("UID: 12\n34", true)
        log.awaitPersistence(); assertEquals("", log.text()); assertTrue(log.text(true).contains("34"))
    }
    @Test fun persistsAndRestoresChronologicalOrder() {
        val file = folder.newFile(); val log = TrafficLog(file)
        log.append("TX: 00"); log.append("RX: 90 00"); log.append("Duration: 125 ms"); log.awaitPersistence()
        val text = TrafficLog(file).text(); assertTrue(text.indexOf("TX:") < text.indexOf("RX:")); assertTrue(text.indexOf("RX:") < text.indexOf("Duration:"))
        assertTrue(text.matches(Regex("(?s).*\\[\\d{4}-\\d{2}-\\d{2} .*")))
    }
    @Test fun byteBoundRemovesOldestIncludingUtf8() {
        val file = folder.newFile(); val log = TrafficLog(file, 200)
        log.append("old entry"); repeat(20) { log.append("テスト番号 $it") }; log.awaitPersistence()
        assertFalse(log.text().contains("old entry")); assertTrue(log.text().contains("番号 19")); assertTrue(file.length() <= 200)
    }
    @Test fun oversizedEntryCannotBreakBound() {
        val file = folder.newFile(); val log = TrafficLog(file, 100)
        log.append("a".repeat(500)); log.awaitPersistence(); assertTrue(file.length() <= 100)
    }
    @Test fun clearRemovesPersistedAndPrivateEntriesIncludingQueuedWrites() {
        val file = folder.newFile(); val log = TrafficLog(file)
        repeat(100) { log.append("RX: 90 00 item=$it") }; log.append("UID: 12", true); log.clear(); log.awaitPersistence()
        assertEquals("", log.text(true)); assertFalse(file.exists()); assertEquals("", TrafficLog(file).text())
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())
    }
    @Test fun loadRejectsUnclassifiedAndLegacyUidEntries() {
        val file = folder.newFile(); file.writeText("U\tUID: 1234\nUID: unknown\nP\tpublic\n")
        val log = TrafficLog(file); assertEquals("public", log.text(true))
    }
    @Test fun concurrentAppendsStayConsistent() {
        val file = folder.newFile(); val log = TrafficLog(file)
        val threads = (0..3).map { worker -> Thread { repeat(10) { log.append("TX worker=$worker item=$it") } }.apply { start() } }
        threads.forEach { it.join() }; log.awaitPersistence()
        assertEquals(40, log.text().lines().size); assertEquals(log.text(), TrafficLog(file).text()); assertNull(log.persistenceError)
    }
    @Test fun writeFailureRetainsMemoryAndReportsError() {
        val log = TrafficLog(File(folder.root, "missing-parent/traffic.log"))
        log.append("RX: 90 00"); log.awaitPersistence()
        assertTrue(log.text().contains("RX: 90 00")); assertNotNull(log.persistenceError)
    }
    @Test fun readAndDeleteFailuresAreReportedWithoutThrowing() {
        val directory = folder.newFolder(); File(directory, "keep").writeText("fixture")
        val log = TrafficLog(directory); assertNotNull(log.persistenceError)
        log.clear(); log.awaitPersistence(); assertNotNull(log.persistenceError); assertEquals("", log.text(true)); assertTrue(directory.exists())
    }
}
