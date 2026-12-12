package vn.namtran.chitieu

import android.os.SystemClock
import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementImportTest {
    @Test fun statementImportPreservesUnicodeAndPreventsReimport() {
        val csv = buildString {
            appendLine("Ngày GD;Ghi nợ;Diễn giải")
            repeat(500) { index -> appendLine("04/12/2026;75.000;Cà phê đá 🧾 $index") }
        }
        val imported = inspectStatement(csv, emptyList()).lines.take(5).map { it.entry }
        val timings = List(5) {
            val started = SystemClock.elapsedRealtimeNanos()
            val review = inspectStatement(csv, imported)
            val elapsed = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
            assertEquals(0, review.skipped)
            assertEquals(500, review.lines.size)
            assertEquals(5, review.lines.count { it.imported })
            assertTrue(review.lines.all { it.duplicate })
            assertEquals("Cà phê đá 🧾 499", review.lines.last().entry.note)
            elapsed
        }
        Log.i("StatementImportTest", "500 rows, repeat timings in ms: $timings")
    }
}
