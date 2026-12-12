package vn.namtran.chitieu

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class PlanningTest {
    private val entry = Entry("expense", 150_000, Kind.EXPENSE, Instant.parse("2026-12-08T08:00:00Z").toEpochMilli(),
        allocations = listOf(Allocation("Ăn uống", 100_000), Allocation("Mua sắm", 50_000)))

    @Test fun splitIsOnePaymentAndReportsAllocateOnlyTheAssignedAmount() {
        assertTrue(validAllocations(entry.amount, entry.type, entry.allocations))
        assertFalse(validAllocations(149_999, entry.type, entry.allocations))
        assertFalse(validAllocations(entry.amount, Kind.INCOME, entry.allocations))
        val report = summarize(listOf(entry), Interval.MONTH.period(entry.date()))
        assertEquals(150_000L, report.expense)
        assertEquals(listOf("Ăn uống" to 100_000L, "Mua sắm" to 50_000L), report.expensesByCategory)
        assertEquals(50_000L, budgetUsage(listOf(Budget("Mua sắm", 100_000)), report).single().spent)
        assertTrue(entry.hasCategory("Mua sắm"))
        assertFalse(entry.hasCategory(UNCATEGORIZED))
    }

    @Test fun csvUsesTheMostSpecificRuleAndPreservesExplicitCategory() {
        val rules = listOf(CategoryRule("Grab", "Đi lại"), CategoryRule("Grab Đồ Ăn", "Ăn uống"))
        val csv = """date,type,amount,note,category
2026-12-08,Chi,100000,GRAB DO AN,
2026-12-08,Chi,25000,GRAB,Giải trí""".trimIndent()
        val preview = inspectStatement(csv, emptyList(), rules)
        assertEquals(listOf("Ăn uống", "Giải trí"), preview.lines.map { it.entry.category })
        assertTrue(preview.lines.all { it.entry.pending })
        assertEquals("Đi lại", ruleCategory("thanh toán Grab", rules))
    }

    @Test fun backupAndCsvPreserveAllocationsAndOlderBackupsRemainReadable() {
        val backup = ExpenseBackup(listOf(entry), emptyList(), null, emptyList(), emptyList(),
            listOf(CategoryRule("grab", "Đi lại")), listOf(SavingsGoal("g1", "Du lịch", 500_000, 75_000, "2027-01-31")))
        assertEquals(backup, decodeBackup(backup.encode()))
        assertEquals(entry.allocations, inspectStatement(expenseCsv(listOf(entry)), emptyList()).lines.single().entry.allocations)
        val legacy = JSONObject(backup.encode()).put("version", 1)
        legacy.remove("rules")
        legacy.remove("goals")
        legacy.getJSONArray("entries").getJSONObject(0).remove("allocations")
        val restored = decodeBackup(legacy.toString())
        assertTrue(restored.rules.isEmpty() && restored.goals.isEmpty() && restored.entries.single().allocations.isEmpty())
        assertEquals(entry.amount, restored.entries.single().amount)
    }
}
