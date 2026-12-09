package vn.namtran.chitieu

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class FinanceToolsTest {
    private val date = LocalDate.of(2026, 12, 4)
    private val at = date.atStartOfDay(VIETNAM).toInstant().toEpochMilli()

    @Test fun budgetCountsConfirmedExpensesForTheMonth() {
        val rows = listOf(
            Entry("paid", 80_000, Kind.EXPENSE, at, "Ăn uống"),
            Entry("pending", 50_000, Kind.EXPENSE, at, "Ăn uống", pending = true),
            Entry("income", 50_000, Kind.INCOME, at, "Ăn uống"),
            Entry("past", 50_000, Kind.EXPENSE, at - 10 * 86_400_000L, "Ăn uống")
        )
        val usage = budgetUsage(listOf(Budget("Ăn uống", 100_000)), summarize(rows, Interval.MONTH.period(date))).single()
        assertEquals(80_000L, usage.spent)
        assertEquals(20_000L, usage.remaining)
        assertEquals("Sắp chạm hạn mức", usage.warning)
    }

    @Test fun monthlyAndYearlyBillsKeepTheirOriginalDayAfterAShortMonth() {
        val monthly = BillCadence.MONTHLY.advance(LocalDate.of(2027, 1, 31), 31)
        assertEquals(LocalDate.of(2027, 2, 28), monthly)
        assertEquals(LocalDate.of(2027, 3, 31), BillCadence.MONTHLY.advance(monthly, 31))
        assertEquals(LocalDate.of(2028, 2, 29), BillCadence.YEARLY.advance(LocalDate.of(2027, 2, 28), 29))
    }

    @Test fun csvFlagsExistingEntriesAndKeepsIdenticalRowsInTheStatementDistinct() {
        val text = """
            Ngày GD;Ghi nợ;Ghi có;Diễn giải
            04/12/2026;75.000;;"Đi lại; bến xe"
            04/12/2026;75.000;;"Đi lại; bến xe"
            04/12/2026;;1,250,000.00;Lương
            04/12/2026;10;20;Mơ hồ
        """.trimIndent()
        val existing = listOf(Entry("x", 75_000, Kind.EXPENSE, at))
        val first = inspectStatement(text, existing)
        assertEquals(1, first.skipped)
        assertEquals(listOf(true, true, false), first.lines.map { it.duplicate })
        assertEquals(listOf(75_000L, 75_000L, 1_250_000L), first.lines.map { it.entry.amount })
        assertEquals("Đi lại; bến xe", first.lines.first().entry.note)
        assertEquals(3, first.lines.map { it.entry.id }.distinct().size)
        val retry = inspectStatement(text, existing + first.lines.map { it.entry })
        assertTrue(retry.lines.all { it.imported })
    }

    @Test fun csvRejectsConflictingDirectionsAndMalformedDebitColumns() {
        val csv = """

            Date,Type,Amount,Debit,Credit
            2026-12-04,Chi,+50000,,
            2026-12-04,Thu,,75000,
            2026-12-04,Thu,,bad,125000
            2026-12-04,Chi,-34500,,
            2026-12-04,Chi,20000,,
        """.trimIndent()
        val result = inspectStatement(csv, emptyList())
        assertEquals(3, result.skipped)
        assertEquals(listOf(34_500L, 20_000L), result.lines.map { it.entry.amount })
    }


    @Test fun csvKeepsExistingFingerprintsAndQuotedUnicodeFields() {
        val csv = "\uFEFFNgày GD;Ghi nợ;Diễn giải\r\n04/12/2026;75.000;\"Đi lại; bến xe\"\r\n" +
            "04/12/2026;26.000;\"Cà phê ☕ \"\"đá\"\"\r\n🧾\u0000" + "\\" + "\"\r\n"
        val previousFingerprint = "csv:16d508e0a11e978d05a6b30cf11fa1de6122f321f5b3644afc177b34a4aa31bb"
        val existing = Entry(previousFingerprint, 75_000, Kind.EXPENSE, at, fingerprint = previousFingerprint)
        val result = inspectStatement(csv, listOf(existing))
        assertEquals(0, result.skipped)
        assertEquals(previousFingerprint, result.lines.first().entry.fingerprint)
        assertTrue(result.lines.first().duplicate)
        assertTrue(result.lines.first().imported)
        assertEquals("Cà phê ☕ \"đá\"\r\n🧾\u0000\\", result.lines.last().entry.note)
    }

    @Test fun csvRejectsUnclosedQuotes() {
        assertThrows(IllegalArgumentException::class.java) {
            inspectStatement("Date,Amount,Note\n2026-12-04,+20000,\"bad", emptyList())
        }
    }

    @Test fun backupRejectsMalformedAssetsInsteadOfDroppingOpeningBalances() {
        val valid = ExpenseBackup(emptyList(), emptyList(), OpeningAssets(bank = 9, cash = 2),
            emptyList(), emptyList())
        val damaged = org.json.JSONObject(valid.encode()).put("assets", "invalid")
        assertThrows(org.json.JSONException::class.java) { decodeBackup(damaged.toString()) }
    }

    @Test fun backupRoundTripsFinancialDataAndCsvExportsSafely() {
        val entries = listOf(Entry("a", 200, Kind.TRANSFER, at), Entry("b", 500, Kind.INCOME, at, note = "=1+1", pending = true))
        val backup = ExpenseBackup(entries, listOf(LabelRow("tag", "Cố định")), OpeningAssets(bank = 5, cash = 7),
            listOf(Budget("Hóa đơn", 100)), listOf(RecurringBill("r", "Điện", 10, "Hóa đơn", "MONTHLY", date.toString(), 4)))
        assertEquals(backup, decodeBackup(backup.encode()))
        val csv = expenseCsv(entries)
        assertTrue(csv.contains("'=1+1"))
        val review = inspectStatement(csv, emptyList())
        assertEquals(1, review.skipped)
        assertEquals(Kind.INCOME, review.lines.single().entry.type)
    }
}
