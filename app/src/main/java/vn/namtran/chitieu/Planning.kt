package vn.namtran.chitieu

import androidx.room.Entity
import androidx.room.PrimaryKey

data class Allocation(val category: String, val amount: Long)

@Entity(tableName = "category_rules")
data class CategoryRule(@PrimaryKey val keyword: String, val category: String)

@Entity(tableName = "savings_goals")
data class SavingsGoal(
    @PrimaryKey val id: String,
    val name: String,
    val target: Long,
    val saved: Long,
    val due: String?
)

internal const val MAX_ALLOCATIONS = 12

internal fun validAllocations(amount: Long, kind: Kind, parts: List<Allocation>): Boolean =
    parts.isEmpty() || (
        kind == Kind.EXPENSE && parts.size in 2..MAX_ALLOCATIONS &&
            parts.all { it.category.isNotBlank() && it.amount in 1..MAX_TRACKED_AMOUNT } &&
            parts.sumOf { it.amount } == amount
    )

internal fun ruleCategory(text: String, rules: List<CategoryRule>): String? =
    CategoryRuleMatcher(rules).match(text)

internal class CategoryRuleMatcher(rules: List<CategoryRule>) {
    private val ordered = rules
        .map { foldVietnamese(it.keyword.trim()) to it.category }
        .filter { it.first.isNotBlank() }
        .sortedWith(compareByDescending<Pair<String, String>> { it.first.length }.thenBy { it.first })

    fun match(text: String): String? {
        if (ordered.isEmpty()) return null
        val folded = foldVietnamese(text)
        return ordered.firstOrNull { (keyword, _) -> keyword in folded }?.second
    }
}
