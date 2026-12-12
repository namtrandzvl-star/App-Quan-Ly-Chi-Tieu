package vn.namtran.chitieu

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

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
    val version = root.get("version").toString().toInt()
    require(root.getString("format") == "quan-ly-chi-tieu" && version in 1..2)
    val entries = root.objects("entries") {
        val tags = getJSONArray("tags")
        Entry(getString("id").also { require(it.isNotBlank()) }, amount("amount"), Kind.valueOf(getString("type")),
            get("at").toString().toLong().also { require(Instant.ofEpochMilli(it).atZone(VIETNAM).year in 1..9999) },
            getString("category"), List(tags.length()) { tags.getString(it) }, getString("note"),
            getString("source"), getBoolean("pending"), if (isNull("fingerprint")) null else getString("fingerprint"),
            if (version >= 2) getJSONArray("allocations").decodeAllocations() else emptyList()
        ).also { require(validAllocations(it.amount, it.type, it.allocations)) }
    }
    val labels = root.objects("labels") {
        LabelRow(getString("group").also { require(it == "category" || it == "tag") }, getString("name").also { require(it.isNotBlank()) })
    }
    val assets = if (root.isNull("assets")) null else root.getJSONObject("assets").let {
        OpeningAssets(bank = it.amount("bank", 0), cash = it.amount("cash", 0))
    }
    require(labels.distinct().size == labels.size)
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
    val entries = mutableListOf<Entry>()
    val candidates = JSONArray()
    val dates = hashSetOf<LocalDate>()
    val matcher = CategoryRuleMatcher(rules)
    val skipped = StatementCore.read(text).use { records ->
        var skippedRows = records.readInt()
        repeat(records.readInt()) {
            val kind = when (records.readUnsignedByte()) {
                0 -> Kind.EXPENSE
                1 -> Kind.INCOME
                else -> error("Invalid statement direction")
            }
            val amount = records.readLong()
            val time = statementTime(records.readStatementText())
            val originalMemo = records.readStatementText()
            val category = records.readStatementText()
            val allocations = records.readStatementText()
            val day = time?.let { Instant.ofEpochMilli(it).atZone(VIETNAM).toLocalDate() }
            val parts = runCatching {
                allocations.takeIf(String::isNotEmpty)
                    ?.let { JSONArray(it).decodeAllocations() }.orEmpty()
            }.getOrNull()
            if (time == null || day == null || day.year !in 1..9999 ||
                parts == null || !validAllocations(amount, kind, parts)) {
                skippedRows++
                return@repeat
            }

            val memo = limitVietnameseText(originalMemo, 140)
            dates.add(day)
            candidates.put(JSONArray().put(time).put(day.toEpochDay()).put(kind.name).put(amount).put(foldVietnamese(memo)))
            entries.add(Entry("", amount, kind, time,
                category.takeUnless { it.isBlank() || it == UNCATEGORIZED }
                    ?: matcher.match(originalMemo) ?: suggestedCategory(memo, kind), note = memo,
                source = "Sao kê CSV", pending = true, allocations = parts))
        }
        skippedRows
    }

    if (entries.isEmpty()) return StatementReview(emptyList(), skipped)
    val existingKeys = JSONArray()
    val imported = JSONArray()
    for (entry in existing) {
        val day = entry.date()
        if (day in dates) {
            existingKeys.put(JSONArray().put(day.toEpochDay()).put(entry.type.name).put(entry.amount))
        }
        // A previously imported transaction can keep its fingerprint after a date edit.
        entry.fingerprint?.takeIf { it.startsWith("csv:") }?.let { imported.put(it) }
    }
    val batch = JSONObject().put("existing_keys", existingKeys).put("imported", imported).put("rows", candidates)
    val matches = JSONArray(StatementCore.reconcile(batch.toString().encodeToByteArray()).decodeToString())
    check(matches.length() == entries.size)
    val lines = entries.mapIndexed { index, entry ->
        val match = matches.getJSONObject(index)
        val fingerprint = match.getString("fingerprint")
        StatementLine(entry.copy(id = fingerprint, fingerprint = fingerprint),
            match.getBoolean("duplicate"), match.getBoolean("imported"))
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
