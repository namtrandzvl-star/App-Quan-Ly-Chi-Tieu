package vn.namtran.chitieu

import java.security.MessageDigest
import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

val VIETNAM: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
const val UNCATEGORIZED = "Chưa phân loại"

internal fun formatAmount(amount: Long): String =
    NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount)

internal fun vnd(amount: Long) = "${formatAmount(amount)} ₫"

internal fun signedVnd(net: Long) = if (net > 0) "+" + vnd(net) else vnd(net)

internal fun civilDate(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()
    ?.takeIf { it.year in 1..9999 }

internal data class CalendarSelection(val start: LocalDate? = null, val end: LocalDate? = null) {
    fun pick(day: LocalDate, range: Boolean): CalendarSelection = when {
        !range -> CalendarSelection(day, day)
        start == null || end != null || day < start -> CalendarSelection(day)
        else -> CalendarSelection(start, day)
    }
}

internal val REPORT_INTERVALS = listOf(Interval.DAY, Interval.WEEK, Interval.MONTH, Interval.YEAR)

enum class Kind(val label: String) {
    EXPENSE("Chi"), INCOME("Thu"),

    // Keep the previous enum name for transaction rows already stored in Room.
    TRANSFER("Chuyển nội bộ")
}

internal val CASH_FLOW_KINDS = listOf(Kind.INCOME, Kind.EXPENSE)

internal fun visibleCashEntries(entries: List<Entry>): List<Entry> =
    entries.filter { it.type in CASH_FLOW_KINDS }

data class Entry(
    val id: String,
    val amount: Long,
    val type: Kind,
    val at: Long,
    val category: String = UNCATEGORIZED,
    val tags: List<String> = emptyList(),
    val note: String = "",
    val source: String = "Nhập tay",
    val pending: Boolean = false,
    val fingerprint: String? = null,
    val allocations: List<Allocation> = emptyList()
) {
    fun categoryAmounts(): List<Allocation> = allocations.ifEmpty { listOf(Allocation(category, amount)) }
    fun hasCategory(name: String): Boolean = if (allocations.isEmpty()) category == name else allocations.any { it.category == name }
}

data class Period(val from: Instant, val until: Instant) {
    fun includes(timestamp: Long) = timestamp >= from.toEpochMilli() && timestamp < until.toEpochMilli()
}

fun datePeriod(first: LocalDate, last: LocalDate) =
    Period(first.atStartOfDay(VIETNAM).toInstant(), last.plusDays(1).atStartOfDay(VIETNAM).toInstant())

enum class Interval(val label: String) {
    DAY("Ngày"), WEEK("Tuần"), MONTH("Tháng"), QUARTER("Quý"), YEAR("Năm");

    fun period(anchor: LocalDate): Period {
        val first = when (this) {
            DAY -> anchor
            WEEK -> anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            MONTH -> anchor.withDayOfMonth(1)
            QUARTER -> anchor.withMonth((anchor.monthValue - 1) / 3 * 3 + 1).withDayOfMonth(1)
            YEAR -> anchor.withDayOfYear(1)
        }
        return datePeriod(first, shift(first, 1).minusDays(1))
    }

    fun shift(anchor: LocalDate, step: Long): LocalDate = when (this) {
        DAY -> anchor.plusDays(step)
        WEEK -> anchor.plusWeeks(step)
        MONTH -> anchor.plusMonths(step)
        QUARTER -> anchor.plusMonths(3 * step)
        YEAR -> anchor.plusYears(step)
    }
}

data class Report(val entries: List<Entry>) {
    val income = entries.sumOf { if (it.type == Kind.INCOME) it.amount else 0L }
    val expense = entries.sumOf { if (it.type == Kind.EXPENSE) it.amount else 0L }
    val net = income - expense
    val expensesByCategory by lazy { amountsByCategory(Kind.EXPENSE) }
    val incomeByCategory by lazy { amountsByCategory(Kind.INCOME) }

    private fun amountsByCategory(kind: Kind): List<Pair<String, Long>> {
        val totals = mutableMapOf<String, Long>()
        for (entry in entries) {
            if (entry.type != kind) continue
            if (entry.allocations.isEmpty()) {
                totals[entry.category] = (totals[entry.category] ?: 0L) + entry.amount
            } else {
                for (part in entry.allocations) {
                    totals[part.category] = (totals[part.category] ?: 0L) + part.amount
                }
            }
        }
        return totals.toList().sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
    }
}

fun summarize(entries: List<Entry>, period: Period) = Report(
    visibleCashEntries(entries).filter { !it.pending && period.includes(it.at) }
)


internal fun normalizeVietnameseText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC)

internal fun limitVietnameseText(text: String, limit: Int): String {
    val normalized = normalizeVietnameseText(text)
    val size = normalized.codePointCount(0, normalized.length)
    return if (size <= limit) normalized else normalized.substring(0, normalized.offsetByCodePoints(0, limit))
}

fun foldVietnamese(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace('đ', 'd')

private val sensitiveOrIrrelevant = Regex(
    "\\botp\\b|\\bpin\\b|mat khau|ma xac (?:thuc|minh)|verification code|chuyen noi bo|that bai|khong thanh cong|dang xu ly|quang cao|uu dai|nhac no"
)
private val transactionMarker = Regex("\\b(?:giao dich|bien dong|gd)\\s*[:：]?\\s*")
private val qualifiedAmount = Regex("([+−-])\\s*(\\d{1,16}|\\d{1,3}(?:[., ]\\d{3})+)\\s*(?:vnd\\b|₫)")
private val receiptMarker = Regex("^(?:ban\\s+)?(?:(?:vua|da)\\s+)?nhan(?:\\s+duoc)?(?:\\s+(?:so\\s+)?tien)?\\s*[:：]?\\s*")
private val receiptAmount = Regex("([+−-]?)\\s*(\\d{1,16}|\\d{1,3}(?:[., ]\\d{3})+)\\s*(?:vnd\\b|₫|d\\b)")
private val balanceMarker = Regex("\\b(?:so du|sd)\\b")
private val referencePattern = Regex("\\bma\\s*(?:gd|giao dich)\\s*:\\s*([a-z0-9-]{4,32})\\b", RegexOption.IGNORE_CASE)
private val accountSuffixPattern = Regex("\\b(?:tk|tai khoan)\\s*[:：]?\\s*[*x•]{2,}(\\d{4})\\b")

data class ParsedTransaction(val amount: Long, val type: Kind, val reference: String?, val accountSuffix: String?)

fun parseTransaction(title: String, body: String): ParsedTransaction? {
    val normalized = foldVietnamese("$title $body".take(1500))
    if (sensitiveOrIrrelevant.containsMatchIn(normalized)) return null
    val first = parseTransaction(title)
    val second = parseTransaction(body)
    if (first != null && second != null && (first.amount != second.amount || first.type != second.type)) return null
    return (second ?: first ?: parseTransaction("$title: $body"))?.copy(
        reference = referencePattern.find(normalized)?.groupValues?.get(1)?.uppercase(),
        accountSuffix = accountSuffixPattern.find(normalized)?.groupValues?.get(1)
    )
}

fun notificationFingerprint(notice: ParsedTransaction, source: String, event: String, time: Long): String {
    val identity = if (notice.reference != null && notice.accountSuffix != null) {
        "$source|${notice.accountSuffix}|${notice.reference}"
    } else {
        "$source|$event|$time"
    }
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

fun parseTransaction(text: String): ParsedTransaction? {
    val plain = foldVietnamese(text.take(1500))
    if (sensitiveOrIrrelevant.containsMatchIn(plain)) return null
    val receipt = receiptMarker.find(plain)
    val match = if (receipt != null) {
        val remainder = plain.substring(receipt.range.last + 1)
        val transaction = remainder.take(balanceMarker.find(remainder)?.range?.first ?: remainder.length)
        receiptAmount.findAll(transaction).singleOrNull()
            ?.takeIf { it.range.first == 0 && it.groupValues[1] in setOf("", "+") }
    } else {
        val marker = transactionMarker.find(plain) ?: return null
        val remainder = plain.substring(marker.range.last + 1)
        qualifiedAmount.findAll(remainder).singleOrNull()?.takeIf { it.range.first == 0 }
    } ?: return null
    val formattedAmount = match.groupValues[2]
    if (formattedAmount.filterNot(Char::isDigit).toSet().size > 1) return null
    val amount = formattedAmount.filter(Char::isDigit).toLongOrNull()
        ?.takeIf { it in 1..999_999_999_999L } ?: return null
    val type = if (receipt != null || match.groupValues[1] == "+") Kind.INCOME else Kind.EXPENSE
    return ParsedTransaction(
        amount, type, referencePattern.find(plain)?.groupValues?.get(1)?.uppercase(),
        accountSuffixPattern.find(plain)?.groupValues?.get(1)
    )
}

fun suggestedCategory(note: String, kind: Kind): String {
    val words = foldVietnamese(note)
    return when {
        kind == Kind.TRANSFER -> "Chuyển nội bộ"
        kind == Kind.INCOME -> "Thu nhập"
        listOf("ca phe", "an sang", "an trua", "an toi", "bun", "pho").any(words::contains) -> "Ăn uống"
        listOf("xang", "taxi", "xe om", "gui xe").any(words::contains) -> "Đi lại"
        listOf("tien dien", "tien nuoc", "internet").any(words::contains) -> "Hóa đơn"
        else -> UNCATEGORIZED
    }
}
