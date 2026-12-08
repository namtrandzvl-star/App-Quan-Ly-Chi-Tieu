package vn.namtran.chitieu

import android.app.Application
import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.util.UUID
import java.time.LocalDate

@Entity(tableName = "entries", indices = [Index(value = ["fingerprint"], unique = true)])
data class EntryRow(
    @PrimaryKey val id: String,
    val amount: Long,
    val type: String,
    val at: Long,
    val category: String,
    val tags: String,
    val note: String,
    val source: String,
    val pending: Boolean,
    val fingerprint: String?,
    @ColumnInfo(defaultValue = "'[]'") val allocations: String = "[]"
) {
    fun domain() = Entry(
        id, amount, Kind.valueOf(type), at, category, JSONArray(tags).let { a -> List(a.length(), a::getString) },
        note, source, pending, fingerprint, JSONArray(allocations).decodeAllocations()
    )
}

@Entity(tableName = "labels", primaryKeys = ["group", "name"])
data class LabelRow(val group: String, val name: String)

@Entity(tableName = "opening_assets")
data class OpeningAssets(
    @PrimaryKey val id: Int = 1,
    val bank: Long = 0,
    val cash: Long = 0
)

@Entity(tableName = "budgets")
data class Budget(@PrimaryKey val category: String, val amount: Long)

@Entity(tableName = "recurring_bills")
data class RecurringBill(
    @PrimaryKey val id: String, val name: String, val amount: Long, val category: String,
    val cadence: String, val nextDate: String, val anchorDay: Int
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM category_rules ORDER BY keyword")
    fun rules(): Flow<List<CategoryRule>>

    @Query("SELECT * FROM category_rules ORDER BY keyword")
    suspend fun ruleRows(): List<CategoryRule>

    @Query("SELECT * FROM savings_goals ORDER BY due IS NULL, due, name, id")
    fun goals(): Flow<List<SavingsGoal>>

    @Query("SELECT * FROM savings_goals ORDER BY due IS NULL, due, name, id")
    suspend fun goalRows(): List<SavingsGoal>

    @Upsert suspend fun saveRule(rule: CategoryRule)
    @Upsert suspend fun saveGoal(goal: SavingsGoal)
    @Query("DELETE FROM category_rules WHERE keyword = :keyword")
    suspend fun deleteRule(keyword: String)
    @Query("DELETE FROM savings_goals WHERE id = :id")
    suspend fun deleteGoal(id: String)
    @Query("DELETE FROM category_rules")
    suspend fun clearRules()
    @Query("DELETE FROM savings_goals")
    suspend fun clearGoals()

    @Query("SELECT * FROM entries ORDER BY at DESC, id DESC")
    fun entries(): Flow<List<EntryRow>>

    @Query("SELECT COUNT(*) FROM entries WHERE pending = 1 AND type IN ('INCOME', 'EXPENSE')")
    fun pendingCashCount(): Flow<Int>

    @Query("SELECT * FROM entries ORDER BY at DESC, id DESC")
    suspend fun entryRows(): List<EntryRow>

    @Query("SELECT * FROM labels ORDER BY name")
    suspend fun labelRows(): List<LabelRow>

    @Query("SELECT * FROM opening_assets WHERE id = 1")
    suspend fun assetRow(): OpeningAssets?

    @Query("SELECT * FROM budgets ORDER BY category")
    fun budgets(): Flow<List<Budget>>

    @Query("SELECT * FROM budgets ORDER BY category")
    suspend fun budgetRows(): List<Budget>

    @Query("SELECT * FROM recurring_bills ORDER BY nextDate, name")
    fun bills(): Flow<List<RecurringBill>>

    @Query("SELECT * FROM recurring_bills ORDER BY nextDate, name")
    suspend fun billRows(): List<RecurringBill>

    @Upsert
    suspend fun saveBudget(budget: Budget)

    @Upsert
    suspend fun saveBill(bill: RecurringBill)

    @Query("DELETE FROM budgets WHERE category = :category")
    suspend fun deleteBudget(category: String)

    @Query("DELETE FROM recurring_bills WHERE id = :id")
    suspend fun deleteBill(id: String)

    @Query("DELETE FROM budgets")
    suspend fun clearBudgets()

    @Query("DELETE FROM recurring_bills")
    suspend fun clearBills()

    @Query("SELECT * FROM opening_assets WHERE id = 1")
    fun openingAssets(): Flow<OpeningAssets?>

    @Upsert
    suspend fun saveOpeningAssets(assets: OpeningAssets)

    @Query("DELETE FROM opening_assets")
    suspend fun clearOpeningAssets()

    @Query("SELECT * FROM labels ORDER BY name")
    fun labels(): Flow<List<LabelRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(entry: EntryRow): Long

    @Update
    suspend fun update(entry: EntryRow)

    @Query("UPDATE entries SET pending = 0 WHERE id = :id AND pending = 1")
    suspend fun confirm(id: String): Int

    @Query("UPDATE entries SET pending = 0 WHERE pending = 1 AND type IN ('INCOME', 'EXPENSE')")
    suspend fun confirmAll(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addLabel(label: LabelRow)

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM entries")
    suspend fun clearEntries()

    @Query("DELETE FROM labels")
    suspend fun clearLabels()
}

@Database(entities = [EntryRow::class, LabelRow::class, OpeningAssets::class, Budget::class, RecurringBill::class, CategoryRule::class, SavingsGoal::class], version = 4)
abstract class ExpenseDatabase : RoomDatabase() {
    abstract fun dao(): ExpenseDao
}

private val addOpeningAssets = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS opening_assets " +
                "(id INTEGER NOT NULL PRIMARY KEY, bank INTEGER NOT NULL, cash INTEGER NOT NULL)"
        )
    }
}

private val addFinancialTools = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, amount INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS recurring_bills (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, " +
                "amount INTEGER NOT NULL, category TEXT NOT NULL, cadence TEXT NOT NULL, nextDate TEXT NOT NULL, anchorDay INTEGER NOT NULL)"
        )
    }
}

private val addPlanning = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN allocations TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("CREATE TABLE category_rules (keyword TEXT NOT NULL PRIMARY KEY, category TEXT NOT NULL)")
        db.execSQL("CREATE TABLE savings_goals (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, " +
            "target INTEGER NOT NULL, saved INTEGER NOT NULL, due TEXT)")
    }
}

class ExpenseStore(context: Context) {
    private val db = Room.databaseBuilder(context, ExpenseDatabase::class.java, "chi-tieu.db")
        .addMigrations(addOpeningAssets, addFinancialTools, addPlanning)
        .build()
    private val dao = db.dao()
    val entries = dao.entries()
        .map { rows -> rows.map(EntryRow::domain) }
        .flowOn(Dispatchers.Default)
    val labels = dao.labels()
    internal val pendingCashCount = dao.pendingCashCount()
    val openingAssets = dao.openingAssets()
    val budgets = dao.budgets()
    val bills = dao.bills()
    val rules = dao.rules()
    val goals = dao.goals()
    suspend fun currentRules() = dao.ruleRows()
    suspend fun saveRule(rule: CategoryRule) = dao.saveRule(rule.copy(keyword = foldVietnamese(rule.keyword.trim())))
    suspend fun deleteRule(keyword: String) = dao.deleteRule(keyword)
    suspend fun saveGoal(goal: SavingsGoal) = dao.saveGoal(goal)
    suspend fun deleteGoal(id: String) = dao.deleteGoal(id)

    suspend fun saveOpeningAssets(bank: Long, cash: Long) = dao.saveOpeningAssets(OpeningAssets(bank = bank, cash = cash))

    suspend fun addEntry(entry: Entry) = dao.add(entry.row())
    suspend fun update(entry: Entry) = dao.update(entry.row())
    suspend fun confirm(id: String) = dao.confirm(id)
    suspend fun confirmAll() = dao.confirmAll()
    suspend fun delete(id: String) = dao.delete(id)
    suspend fun addLabel(group: String, name: String) = dao.addLabel(LabelRow(group, name))
    suspend fun saveBudget(budget: Budget) = dao.saveBudget(budget)
    suspend fun deleteBudget(category: String) = dao.deleteBudget(category)
    suspend fun saveBill(bill: RecurringBill) = dao.saveBill(bill)
    suspend fun deleteBill(id: String) = dao.deleteBill(id)
    suspend fun currentEntries() = dao.entryRows().map(EntryRow::domain)

    internal suspend fun importEntries(entries: List<Entry>): Int = db.withTransaction {
        entries.count { dao.add(it.row()) != -1L }
    }

    internal suspend fun snapshot(): ExpenseBackup = db.withTransaction {
        ExpenseBackup(currentEntries(), dao.labelRows(), dao.assetRow(), dao.budgetRows(), dao.billRows(), dao.ruleRows(), dao.goalRows())
    }

    internal suspend fun restore(backup: ExpenseBackup) = db.withTransaction {
        clearRows()
        backup.entries.forEach { check(dao.add(it.row()) != -1L) }
        backup.labels.forEach { dao.addLabel(it) }
        backup.assets?.let { dao.saveOpeningAssets(it) }
        backup.budgets.forEach { dao.saveBudget(it) }
        backup.bills.forEach { dao.saveBill(it) }
        backup.rules.forEach { saveRule(it) }
        backup.goals.forEach { dao.saveGoal(it) }
    }

    internal suspend fun materializeBills(day: LocalDate): BillRun = db.withTransaction {
        var created = 0
        var next: LocalDate? = null
        for (rule in dao.billRows()) {
            var due = LocalDate.parse(rule.nextDate)
            val cadence = BillCadence.valueOf(rule.cadence)
            while (due <= day) {
                val key = "bill:" + rule.id + ":" + due
                val entry = Entry(
                    id = key, amount = rule.amount, type = Kind.EXPENSE,
                    at = due.atStartOfDay(VIETNAM).toInstant().toEpochMilli(), category = rule.category,
                    note = rule.name, source = "Định kỳ", pending = true, fingerprint = key
                )
                if (dao.add(entry.row()) != -1L) created++
                due = cadence.advance(due, rule.anchorDay)
            }
            if (due.toString() != rule.nextDate) dao.saveBill(rule.copy(nextDate = due.toString()))
            next = next?.let { minOf(it, due) } ?: due
        }
        BillRun(created, next)
    }

    suspend fun clear() = db.withTransaction { clearRows() }

    private suspend fun clearRows() {
        dao.clearEntries()
        dao.clearLabels()
        dao.clearOpeningAssets()
        dao.clearBudgets()
        dao.clearBills()
        dao.clearRules()
        dao.clearGoals()
    }

    private fun Entry.row(): EntryRow {
        require(validAllocations(amount, type, allocations))
        return EntryRow(id, amount, type.name, at, category, JSONArray(tags).toString(), note, source,
            pending, fingerprint, allocations.encodeAllocations().toString())
    }
}

class ExpenseApplication : Application() {
    val store by lazy { ExpenseStore(this) }
    internal val reviewNotifications by lazy { ReviewNotifications(this) }

    override fun onCreate() {
        super.onCreate()
        reviewNotifications.start()
    }
    val sources by lazy { getSharedPreferences("bank_sources", MODE_PRIVATE) }
    private val appearance by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    private val selectedColor by lazy { MutableStateFlow(normalizeThemeHex(appearance.getString("color", null))) }
    internal val themeColor by lazy { selectedColor.asStateFlow() }

    internal fun setThemeColor(color: String?) {
        val normalized = normalizeThemeHex(color)
        appearance.edit().putString("color", normalized).apply()
        selectedColor.value = normalized
    }
}

fun newEntryId() = UUID.randomUUID().toString()

val DEFAULT_CATEGORIES = listOf(
    "Ăn uống", "Đi lại", "Mua sắm", "Hóa đơn", "Sức khỏe", "Giải trí",
    "Thu nhập", UNCATEGORIZED
)
