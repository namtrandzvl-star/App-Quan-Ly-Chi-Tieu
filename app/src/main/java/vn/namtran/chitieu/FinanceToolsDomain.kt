package vn.namtran.chitieu

import java.time.LocalDate

internal const val MAX_TRACKED_AMOUNT = 999_999_999_999L

internal enum class BillCadence(val label: String) {
    WEEKLY("Hàng tuần"), MONTHLY("Hàng tháng"), YEARLY("Hàng năm");

    fun advance(due: LocalDate, anchorDay: Int): LocalDate {
        if (this == WEEKLY) return due.plusWeeks(1)
        val next = if (this == MONTHLY) due.plusMonths(1) else due.plusYears(1)
        return next.withDayOfMonth(minOf(anchorDay, next.lengthOfMonth()))
    }
}

internal data class BillRun(val created: Int, val next: LocalDate?)

internal data class BudgetUsage(val budget: Budget, val spent: Long) {
    val remaining get() = budget.amount - spent
    val fraction get() = (spent.toDouble() / budget.amount).coerceIn(0.0, 1.0).toFloat()
    val warning get() = when {
        remaining < 0 -> "Vượt " + vnd(-remaining)
        remaining == 0L -> "Đã chạm hạn mức"
        fraction >= .8f -> "Sắp chạm hạn mức"
        else -> null
    }
}

internal fun budgetUsage(budgets: List<Budget>, report: Report): List<BudgetUsage> {
    val spent = report.expensesByCategory.toMap()
    return budgets.map { BudgetUsage(it, spent[it.category] ?: 0) }
}
