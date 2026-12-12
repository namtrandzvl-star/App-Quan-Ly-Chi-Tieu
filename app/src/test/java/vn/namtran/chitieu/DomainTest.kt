package vn.namtran.chitieu

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDate

class DomainTest {
    @Test fun museFixtureMatchesAllReports() {
        val fixture = JSONObject(File(System.getProperty("qa.fixture")!!).readText())
        val rows = fixture.getJSONArray("transactions")
        val entries = List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Entry(
                id = row.getString("id"),
                amount = row.getLong("amountVnd"),
                type = Kind.valueOf(row.getString("type").uppercase()),
                at = Instant.parse(row.getString("dateTime")).toEpochMilli(),
                category = row.optString("category"),
                tags = row.getJSONArray("tags").let { a -> List(a.length(), a::getString) },
                pending = row.getString("status") == "pending"
            )
        }
        val reports = fixture.getJSONArray("expectedReports")
        assertEquals(9, reports.length())
        for (i in 0 until reports.length()) {
            val row = reports.getJSONObject(i)
            val filter = row.optJSONObject("filters")
            val tags = filter?.optJSONArray("tags")
            val types = filter?.optJSONArray("types")
            val selected = entries.filter { entry ->
                (tags == null || (0 until tags.length()).any { tags.getString(it) in entry.tags }) &&
                    (types == null || (0 until types.length()).any {
                        types.getString(it).equals(entry.type.name, ignoreCase = true)
                    })
            }
            val period = Period(
                Instant.parse(row.getString("from")), Instant.parse(row.getString("toExclusive"))
            )
            val report = summarize(selected, period)
            val name = row.getString("name")
            assertEquals(name, row.getLong("expectedIncomeVnd"), report.income)
            assertEquals(name, row.getLong("expectedExpenseVnd"), report.expense)
            assertEquals(name, row.getLong("expectedNetVnd"), report.net)
            val ids = row.getJSONArray("countedIds")
            assertEquals(name, List(ids.length(), ids::getString).toSet(), report.entries.map { it.id }.toSet())
        }
    }

    @Test fun signedBalanceFormatsPositiveNegativeAndZero() {
        assertEquals("+445.000 ₫", signedVnd(445_000))
        assertEquals("-280.000 ₫", signedVnd(-280_000))
        assertEquals("0 ₫", signedVnd(0))
    }

    @Test fun datePickerSelectsCivilDatesAndHandlesRangeRestart() {
        assertEquals(null, civilDate("2026-02-29"))
        assertEquals(null, civilDate("2026-12-"))
        assertEquals(LocalDate.of(2026, 12, 2), civilDate("2026-12-02"))
        val first = LocalDate.of(2026, 12, 2)
        val last = first.plusDays(2)
        val selection = CalendarSelection().pick(first, range = true).pick(last, range = true)
        assertEquals(CalendarSelection(first, last), selection)
        assertEquals(Instant.parse("2026-12-01T17:00:00Z"), datePeriod(first, last).from)
        assertEquals(Instant.parse("2026-12-04T17:00:00Z"), datePeriod(first, last).until)
        assertEquals(CalendarSelection(first), selection.pick(first, range = true))
        assertEquals(CalendarSelection(first), CalendarSelection(last).pick(first, range = true))
        assertEquals(CalendarSelection(first, first), CalendarSelection(last).pick(first, range = false))
        assertEquals(listOf(Interval.DAY, Interval.WEEK, Interval.MONTH, Interval.YEAR), REPORT_INTERVALS)
    }

    @Test fun normalizesVietnameseWithoutLosingMarksOrSplittingEmoji() {
        val decomposed = "  Tie\u0302\u0300n nươ\u0301c  "
        assertEquals("Tiền nước", normalizeVietnameseText(decomposed.trim()))
        assertEquals("tien nuoc", foldVietnamese(decomposed.trim()))
        assertEquals("ắ🙂", limitVietnameseText("a\u0306\u0301🙂b", 2))
        assertEquals("Cà phê", limitVietnameseText("Cà phê", 30))
    }

    @Test fun listsOnlyIncomeAndExpenseWithoutChangingLegacyBalances() {
        val todayAt = Instant.parse("2026-12-02T18:00:00Z").toEpochMilli()
        val entries = listOf(
            Entry("income", 100_000, Kind.INCOME, todayAt),
            Entry("legacy", 300_000, Kind.TRANSFER, todayAt),
            Entry("expense", 45_000, Kind.EXPENSE, todayAt)
        )
        assertEquals(listOf(Kind.INCOME, Kind.EXPENSE), CASH_FLOW_KINDS)
        assertEquals(listOf("income", "expense"), visibleCashEntries(entries).map { it.id })
        assertEquals(55_000L, summarize(entries, Interval.DAY.period(LocalDate.of(2026, 12, 3))).net)
        assertNull(parseTransaction("Giao dịch: +300.000 VND. Chuyển nội bộ"))
    }

    @Test fun comparesDayAndMonthWithMixedTransactionTypes() {
        val day = LocalDate.of(2026, 12, 3)
        val previousDay = day.minusDays(1)
        val todayAtNine = day.atTime(9, 0).atZone(VIETNAM).toInstant().toEpochMilli()
        val yesterdayAtNine = previousDay.atTime(9, 0).atZone(VIETNAM).toInstant().toEpochMilli()
        val entries = listOf(
            Entry("meal", 350_000, Kind.EXPENSE, todayAtNine, "Ăn uống"),
            Entry("salary", 1_200_000, Kind.INCOME, todayAtNine, "Thu nhập"),
            Entry("travel", 125_000, Kind.EXPENSE, todayAtNine, "Đi lại"),
            Entry("electricity", 280_000, Kind.EXPENSE, yesterdayAtNine, "Hóa đơn"),
            Entry("savings", 200_000, Kind.TRANSFER, yesterdayAtNine, "Chuyển nội bộ")
        )

        val daily = summarize(entries, Interval.DAY.period(day))
        assertEquals(1_200_000L, daily.income)
        assertEquals(475_000L, daily.expense)
        assertEquals(725_000L, daily.net)
        assertEquals(listOf("Thu nhập" to 1_200_000L), daily.incomeByCategory)
        assertEquals(listOf("Ăn uống" to 350_000L, "Đi lại" to 125_000L), daily.expensesByCategory)

        val previous = summarize(entries, Interval.DAY.period(previousDay))
        assertEquals(0L, previous.income)
        assertEquals(280_000L, previous.expense)
        assertEquals(listOf("electricity"), previous.entries.map { it.id })

        val monthly = summarize(entries, Interval.MONTH.period(day))
        assertEquals(1_200_000L, monthly.income)
        assertEquals(755_000L, monthly.expense)
        assertEquals(445_000L, monthly.net)
        assertEquals(
            listOf("Ăn uống" to 350_000L, "Hóa đơn" to 280_000L, "Đi lại" to 125_000L),
            monthly.expensesByCategory
        )
    }

    @Test fun periodUsesVietnamMondayAndExclusiveEnd() {
        val monday = LocalDate.of(2026, 11, 30)
        val week = Interval.WEEK.period(monday.plusDays(6))
        assertEquals(Instant.parse("2026-11-29T17:00:00Z"), week.from)
        assertTrue(week.includes(week.from.toEpochMilli()))
        assertFalse(week.includes(week.until.toEpochMilli()))
        assertEquals(Instant.parse("2026-12-06T17:00:00Z"), week.until)
        assertEquals(LocalDate.of(2026, 10, 1), Interval.QUARTER.period(monday).from.atZone(VIETNAM).toLocalDate())
    }

    @Test fun notificationRequiresExplicitTransactionAmountAndExcludesOtp() {
        val result = parseTransaction("Giao dịch: -75.000 VND. Số dư: 1.250.000 VND. Mã GD: ABC123")
        assertEquals(75_000L, result?.amount)
        assertEquals(Kind.EXPENSE, result?.type)
        assertEquals("ABC123", result?.reference)
        assertEquals(Kind.INCOME, parseTransaction("Bien dong: +100,000 VND")?.type)
        assertNull(parseTransaction("OTP: 123456. Giao dịch: -75.000 VND"))
        assertNull(parseTransaction("Giao dịch thất bại: -75.000 VND"))
        assertNull(parseTransaction("Số dư: 150.000 VND"))
        assertNull(parseTransaction("Giao dịch: -75,00 VND"))
        assertNull(parseTransaction("Giao dịch: -75.000 VND và +50.000 VND"))
    }

    @Test fun repeatedTransactionTitleKeepsValidBodyAndStillRejectsOtp() {
        assertEquals(75_000L, parseTransaction("Giao dịch", "Giao dịch: -75.000 VND")?.amount)
        assertEquals(75_000L, parseTransaction("Biến động", "+75.000 VND")?.amount)
        assertNull(parseTransaction("OTP", "Giao dịch: -75.000 VND"))
        assertNull(parseTransaction("Giao dịch: -75.000 VND", "Giao dịch: +80.000 VND"))
    }


    @Test fun acceptsExplicitReceiptsAndRejectsAmbiguousAmounts() {
        assertEquals(ParsedTransaction(32_101, Kind.INCOME, null, null),
            parseTransaction("Biến động số dư", "Bạn vừa nhận được 32.101 VND. Số dư: 150.000 VND"))
        assertEquals(Kind.INCOME, parseTransaction("Nhận tiền", "150.000 đ")?.type)
        assertEquals(Kind.INCOME, parseTransaction("Bạn đã nhận 75.000 ₫")?.type)
        assertNull(parseTransaction("Bạn vừa nhận +32.101 VND và -20.000 VND"))
        assertNull(parseTransaction("Bạn vừa nhận 32.101 VND và 25.000 VND"))
        assertNull(parseTransaction("Bạn vừa nhận -32.101 VND"))
        assertNull(parseTransaction("Bạn vừa nhận 32.101 VND. Mã xác thực: 123456"))
        assertNull(parseTransaction("Nhận tiền", "Số dư: 150.000 VND"))
        assertNull(parseTransaction("Ưu đãi: Bạn vừa nhận 32.101 VND"))
    }

    @Test fun sameEventOrBankReferenceDeduplicatesWithoutMergingUnrelatedPayments() {
        val scoped = ParsedTransaction(75_000, Kind.EXPENSE, "ABC123", "1234")
        assertEquals(notificationFingerprint(scoped, "bank", "event1", 1), notificationFingerprint(scoped, "bank", "event2", 2))
        assertNotEquals(notificationFingerprint(scoped, "bank", "event1", 1),
            notificationFingerprint(scoped.copy(accountSuffix = "4321"), "bank", "event1", 1))
        val anonymous = scoped.copy(accountSuffix = null)
        assertEquals(notificationFingerprint(anonymous, "bank", "event1", 1),
            notificationFingerprint(anonymous.copy(amount = 10), "bank", "event1", 1))
        assertNotEquals(notificationFingerprint(anonymous, "bank", "event1", 1),
            notificationFingerprint(anonymous, "bank", "event2", 1))
        assertNotEquals(notificationFingerprint(anonymous, "bank", "event1", 1),
            notificationFingerprint(anonymous, "bank", "event1", 2))
    }
}
