package vn.namtran.chitieu

import android.app.Application
import android.content.Context
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.util.UUID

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
    val fingerprint: String?
) {
    fun domain() = Entry(
        id, amount, Kind.valueOf(type), at, category, JSONArray(tags).let { a -> List(a.length(), a::getString) },
        note, source, pending, fingerprint
    )
}

@Entity(tableName = "labels", primaryKeys = ["group", "name"])
data class LabelRow(val group: String, val name: String)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM entries ORDER BY at DESC, id DESC")
    fun entries(): Flow<List<EntryRow>>

    @Query("SELECT * FROM labels ORDER BY name")
    fun labels(): Flow<List<LabelRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(entry: EntryRow): Long

    @Update
    suspend fun update(entry: EntryRow)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addLabel(label: LabelRow)

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM entries")
    suspend fun clearEntries()

    @Query("DELETE FROM labels")
    suspend fun clearLabels()
}

@Database(entities = [EntryRow::class, LabelRow::class], version = 1)
abstract class ExpenseDatabase : RoomDatabase() {
    abstract fun dao(): ExpenseDao
}

class ExpenseStore(context: Context) {
    private val db = Room.databaseBuilder(context, ExpenseDatabase::class.java, "chi-tieu.db").build()
    private val dao = db.dao()
    val entries = dao.entries()
        .map { rows -> rows.map(EntryRow::domain) }
        .flowOn(Dispatchers.Default)
    val labels = dao.labels()

    suspend fun addEntry(entry: Entry) = dao.add(entry.row())
    suspend fun update(entry: Entry) = dao.update(entry.row())
    suspend fun delete(id: String) = dao.delete(id)
    suspend fun addLabel(group: String, name: String) = dao.addLabel(LabelRow(group, name))
    suspend fun clear() = db.withTransaction {
        dao.clearEntries()
        dao.clearLabels()
    }

    private fun Entry.row() = EntryRow(
        id, amount, type.name, at, category, JSONArray(tags).toString(), note, source, pending, fingerprint
    )
}

class ExpenseApplication : Application() {
    val store by lazy { ExpenseStore(this) }
    val sources by lazy { getSharedPreferences("bank_sources", MODE_PRIVATE) }
}

fun newEntryId() = UUID.randomUUID().toString()

val DEFAULT_CATEGORIES = listOf(
    "Ăn uống", "Đi lại", "Mua sắm", "Hóa đơn", "Sức khỏe", "Giải trí",
    "Thu nhập", UNCATEGORIZED
)
