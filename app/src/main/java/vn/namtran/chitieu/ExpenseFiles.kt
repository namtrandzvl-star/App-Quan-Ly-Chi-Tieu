package vn.namtran.chitieu

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.security.MessageDigest

internal data class ExpenseBackup(
    val entries: List<Entry>, val labels: List<LabelRow>, val assets: OpeningAssets?,
    val budgets: List<Budget>, val bills: List<RecurringBill>,
    val rules: List<CategoryRule> = emptyList(), val goals: List<SavingsGoal> = emptyList()
)

internal fun ExpenseBackup.encode(): String = JSONObject()
    .put("format", "quan-ly-chi-tieu")
    .put("version", 2)
    .put("entries", JSONArray(entries.map {
        JSONObject().put("id", it.id).put("amount", it.amount).put("type", it.type.name).put("at", it.at)
            .put("category", it.category).put("tags", JSONArray(it.tags)).put("note", it.note)
            .put("allocations", it.allocations.encodeAllocations())
            .put("source", it.source).put("pending", it.pending).put("fingerprint", it.fingerprint ?: JSONObject.NULL)
    }))
    .put("labels", JSONArray(labels.map { JSONObject().put("group", it.group).put("name", it.name) }))
    .put("assets", assets?.let { JSONObject().put("bank", it.bank).put("cash", it.cash) } ?: JSONObject.NULL)
    .put("budgets", JSONArray(budgets.map { JSONObject().put("category", it.category).put("amount", it.amount) }))
    .put("bills", JSONArray(bills.map {
        JSONObject().put("id", it.id).put("name", it.name).put("amount", it.amount).put("category", it.category)
            .put("cadence", it.cadence).put("date", it.nextDate).put("anchorDay", it.anchorDay)
    }))
    .put("rules", JSONArray(rules.map { JSONObject().put("keyword", it.keyword).put("category", it.category) }))
    .put("goals", JSONArray(goals.map {
        JSONObject().put("id", it.id).put("name", it.name).put("target", it.target).put("saved", it.saved)
            .put("due", it.due ?: JSONObject.NULL)
    }))
    .toString()

internal fun List<Allocation>.encodeAllocations() =
    JSONArray(map { JSONObject().put("category", it.category).put("amount", it.amount) })

internal fun JSONArray.decodeAllocations(): List<Allocation> {
    require(length() <= MAX_ALLOCATIONS)
    return List(length()) { index ->
        getJSONObject(index).run { Allocation(getString("category"), amount("amount")) }
    }
}

internal fun decodeBackup(text: String): ExpenseBackup {
    val root = JSONObject(text.removePrefix("\uFEFF"))
    val version = root.getInt("version")
    require(root.getString("format") == "quan-ly-chi-tieu" && version in 1..2)
    val entries = root.objects("entries") {
        val tags = getJSONArray("tags")
        Entry(getString("id").also { require(it.isNotBlank()) }, amount("amount"), Kind.valueOf(getString("type")),
            getLong("at").also { require(Instant.ofEpochMilli(it).atZone(VIETNAM).year in 1..9999) },
            getString("category"), List(tags.length()) { tags.getString(it) }, getString("note"),
            getString("source"), getBoolean("pending"), if (isNull("fingerprint")) null else getString("fingerprint"),
            if (version >= 2) getJSONArray("allocations").decodeAllocations() else emptyList()
        ).also { require(validAllocations(it.amount, it.type, it.allocations)) }
    }
    val labels = root.objects("labels") {
        LabelRow(getString("group").also { require(it == "category" || it == "tag") }, getString("name").also { require(it.isNotBlank()) })
    }
    val assets = root.optJSONObject("assets")?.let {
        OpeningAssets(bank = it.amount("bank", 0), cash = it.amount("cash", 0))
    }
    val budgets = root.objects("budgets") { Budget(getString("category"), amount("amount")) }
    val bills = root.objects("bills") {
        val date = LocalDate.parse(getString("date")).also { require(it.year in 2000..2199) }
        RecurringBill(getString("id"), getString("name"), amount("amount"), getString("category"),
            BillCadence.valueOf(getString("cadence")).name, date.toString(), getInt("anchorDay").also { require(it in 1..31) })
    }
    require(entries.distinctBy { it.id }.size == entries.size)
    val fingerprints = entries.mapNotNull { it.fingerprint }
    require(fingerprints.distinct().size == fingerprints.size)
    require(budgets.distinctBy { it.category }.size == budgets.size && bills.distinctBy { it.id }.size == bills.size)
    val rules = if (version >= 2) root.objects("rules") {
        val keyword = foldVietnamese(getString("keyword").trim())
        val category = getString("category")
        require(keyword.isNotBlank() && category.isNotBlank())
        CategoryRule(keyword, category)
    } else emptyList()
    val goals = if (version >= 2) root.objects("goals") {
        val due = if (isNull("due")) null else getString("due").also { require(civilDate(it) != null) }
        SavingsGoal(getString("id").also { require(it.isNotBlank()) },
            getString("name").also { require(it.isNotBlank()) }, amount("target"), amount("saved", 0), due)
    } else emptyList()
    require(rules.distinctBy { it.keyword }.size == rules.size && goals.distinctBy { it.id }.size == goals.size)
    return ExpenseBackup(entries, labels, assets, budgets, bills, rules, goals)
}

private fun JSONObject.amount(key: String, min: Long = 1) = get(key).toString().toLong().also {
    require(it in min..MAX_TRACKED_AMOUNT)
}

private fun <T> JSONObject.objects(key: String, map: JSONObject.() -> T): List<T> {
    val array = getJSONArray(key)
    return List(array.length()) { array.getJSONObject(it).map() }
}

internal fun expenseCsv(entries: List<Entry>): String = buildString {
    append("\uFEFFdate,type,amount,category,note,status,source,allocations\r\n")
    entries.forEach {
        val values = listOf(Instant.ofEpochMilli(it.at).toString(), it.type.name, it.amount.toString(),
            it.category, it.note, if (it.pending) "pending" else "confirmed", it.source,
            if (it.allocations.isEmpty()) "" else it.allocations.encodeAllocations().toString())
        append(values.joinToString(",") { cell -> "\"" + csvSafe(cell).replace("\"", "\"\"") + "\"" })
        append("\r\n")
    }
}

private fun csvSafe(cell: String): String =
    if (cell.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || cell.firstOrNull() in listOf('\t', '\r', '\n')) "'$cell" else cell

internal data class StatementLine(val entry: Entry, val duplicate: Boolean, val imported: Boolean)
internal data class StatementReview(val lines: List<StatementLine>, val skipped: Int)

internal fun inspectStatement(text: String, existing: List<Entry>, rules: List<CategoryRule> = emptyList()): StatementReview {
    val content = text.removePrefix("\uFEFF")
    // Pick the separator that produces the widest header, ignoring quoted delimiters.
    val separator = listOf(',', ';', '\t').maxBy { csvRows(content.lineSequence().firstOrNull().orEmpty(), it).firstOrNull()?.size ?: 0 }
    val rows = csvRows(content, separator)
    val header = rows.firstOrNull()?.map { foldVietnamese(it.trim()).replace('_', ' ') }.orEmpty()
    fun column(vararg names: String) = header.indexOfFirst { it in names }
    val date = column("date", "datetime", "ngay", "ngay giao dich", "ngay gd", "ngay hach toan", "thoi gian")
    val type = column("type", "loai", "loai giao dich")
    val amount = column("amount", "so tien", "so tien giao dich", "gia tri")
    val debit = column("debit", "chi", "ghi no", "phat sinh no", "ps no", "so tien ghi no")
    val credit = column("credit", "thu", "ghi co", "phat sinh co", "ps co", "so tien ghi co")
    val note = column("note", "description", "noi dung", "noi dung giao dich", "dien giai", "ghi chu")
    val category = column("category", "danh muc")
    val allocations = column("allocations")
    require(date >= 0 && (amount >= 0 || debit >= 0 || credit >= 0))
    val byDay = existing.groupBy { Triple(it.date(), it.type, it.amount) }
    val fingerprints = existing.mapNotNullTo(hashSetOf()) { it.fingerprint }
    val occurrences = mutableMapOf<String, Int>()
    var skipped = 0
    val lines = rows.drop(1).mapNotNull { row ->
        fun field(index: Int) = row.getOrNull(index).orEmpty().trim()
        val time = statementTime(field(date))
        val signedText = field(amount)
        val typeText = foldVietnamese(field(type))
        val outgoing = statementAmount(field(debit))?.takeIf { it > 0 }
        val incoming = statementAmount(field(credit))?.takeIf { it > 0 }
        val direction = when {
            outgoing != null && incoming != null -> null
            outgoing != null -> Kind.EXPENSE
            incoming != null -> Kind.INCOME
            typeText in listOf("expense", "chi", "debit", "no") -> Kind.EXPENSE
            typeText in listOf("income", "thu", "credit", "co") -> Kind.INCOME
            typeText.isNotEmpty() -> null
            signedText.startsWith('-') || signedText.startsWith('−') -> Kind.EXPENSE
            signedText.startsWith('+') -> Kind.INCOME
            else -> null
        }
        val value = outgoing ?: incoming ?: statementAmount(signedText)
        if (time == null || value == null || value !in 1..MAX_TRACKED_AMOUNT || direction == null) {
            skipped++
            return@mapNotNull null
        }
        val parts = runCatching {
            field(allocations).takeIf(String::isNotEmpty)?.let { JSONArray(it).decodeAllocations() }.orEmpty()
        }.getOrNull()
        if (parts == null || !validAllocations(value, direction, parts)) {
            skipped++
            return@mapNotNull null
        }
        val originalMemo = field(note)
        val memo = limitVietnameseText(originalMemo, 140)
        val day = Instant.ofEpochMilli(time).atZone(VIETNAM).toLocalDate()
        val identity = listOf(time, direction, value, foldVietnamese(memo)).joinToString("|")
        val ordinal = (occurrences[identity] ?: 0) + 1
        occurrences[identity] = ordinal
        val hash = MessageDigest.getInstance("SHA-256").digest("$identity|$ordinal".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val fingerprint = "csv:$hash"
        val entry = Entry("csv:$hash", value, direction, time,
            field(category).takeUnless { it.isBlank() || it == UNCATEGORIZED }
                ?: ruleCategory(originalMemo, rules) ?: suggestedCategory(memo, direction), note = memo,
            source = "Sao kê CSV", pending = true, fingerprint = fingerprint, allocations = parts)
        StatementLine(entry, byDay.containsKey(Triple(day, direction, value)), fingerprint in fingerprints)
    }
    return StatementReview(lines, skipped)
}

private val statementDates = listOf("dd/MM/uuuu", "d/M/uuuu", "uuuu-MM-dd").map {
    DateTimeFormatter.ofPattern(it).withResolverStyle(ResolverStyle.STRICT)
}
private val statementDateTimes = listOf("d/M/uuuu H:mm:ss", "d/M/uuuu H:mm", "uuuu-MM-dd HH:mm:ss").map {
    DateTimeFormatter.ofPattern(it).withResolverStyle(ResolverStyle.STRICT)
}

private fun statementTime(value: String): Long? {
    runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()?.let { return it }
    for (format in statementDateTimes) {
        runCatching { LocalDateTime.parse(value, format) }.getOrNull()?.let {
            return it.atZone(VIETNAM).toInstant().toEpochMilli()
        }
    }
    for (format in statementDates) {
        runCatching { LocalDate.parse(value, format) }.getOrNull()?.let {
            return it.atStartOfDay(VIETNAM).toInstant().toEpochMilli()
        }
    }
    return null
}

private fun statementAmount(raw: String): Long? {
    val amount = raw.trim().removePrefix("+").removePrefix("-").removePrefix("−").trim()
    val value = if (amount.endsWith(".00") || amount.endsWith(",00")) amount.dropLast(3) else amount
    if (value.matches(Regex("[0-9]+"))) return value.toLongOrNull()
    for (separator in listOf('.', ',', ' ')) {
        val groups = value.split(separator)
        if (groups.size > 1 && groups.first().length in 1..3 &&
            groups.drop(1).all { it.length == 3 } && groups.all { group -> group.all { it in '0'..'9' } }) {
            return groups.joinToString("").toLongOrNull()
        }
    }
    return null
}

private fun csvRows(text: String, separator: Char): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val fields = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var index = 0
    fun field() { fields.add(cell.toString()); cell.clear() }
    fun row() {
        field()
        if (fields.any { it.isNotBlank() }) rows.add(fields.toList())
        fields.clear()
    }
    while (index < text.length) {
        val char = text[index++]
        when {
            char == '"' && quoted && text.getOrNull(index) == '"' -> { cell.append('"'); index++ }
            char == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
            quoted -> cell.append(char)
            char == separator -> field()
            char == '\r' || char == '\n' -> {
                if (char == '\r' && text.getOrNull(index) == '\n') index++
                row()
            }
            else -> cell.append(char)
        }
    }
    require(!quoted)
    if (fields.isNotEmpty() || cell.isNotEmpty()) row()
    return rows
}
