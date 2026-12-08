package vn.namtran.chitieu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant

@Composable
internal fun History(
    entries: List<Entry>, categories: List<String>, tags: List<String>, padding: PaddingValues,
    search: String, onSearch: (String) -> Unit, type: Kind?, onType: (Kind?) -> Unit,
    category: String?, onCategory: (String?) -> Unit, source: String?, onSource: (String?) -> Unit,
    selectedTags: List<String>, onTag: (String) -> Unit, pending: Boolean, onPending: (Boolean) -> Unit,
    confirmedOnly: Boolean, clearConfirmedOnly: () -> Unit, period: Period?, clearReportPeriod: () -> Unit,
    confirm: (String) -> Unit, confirmAll: () -> Unit, open: (String) -> Unit
) {
    val term = remember(search) { foldVietnamese(search.trim()) }
    val visibleType = type?.takeIf(CASH_FLOW_KINDS::contains)
    val candidates = remember(entries, visibleType, category, source, pending, confirmedOnly, period, selectedTags) {
        entries.filter {
            (visibleType == null || it.type == visibleType) && (category == null || it.hasCategory(category)) &&
                (source == null || it.source == source) && (!pending || it.pending) &&
                (!confirmedOnly || !it.pending) && (period == null || period.includes(it.at)) &&
                (selectedTags.isEmpty() || it.tags.any(selectedTags::contains))
        }
    }
    // Build the search index on the first nonblank query, then reuse it while typing.
    val searchIndex = remember(candidates) {
        lazy(LazyThreadSafetyMode.NONE) {
            candidates.map { entry ->
                val categoriesText = entry.categoryAmounts().joinToString(" ") { it.category }
                val tagsText = entry.tags.joinToString(" ")
                foldVietnamese("${entry.note} $categoriesText $tagsText ${entry.source} ${entry.amount}")
            }
        }
    }
    val filtered = remember(candidates, term) {
        if (term.isEmpty()) candidates else {
            val terms = searchIndex.value
            candidates.filterIndexed { index, _ -> terms[index].contains(term) }
        }
    }
    val sources = remember(entries) { listOf("Tất cả") + entries.map { it.source }.distinct() }
    val pendingCount = remember(entries) { entries.count { it.pending } }
    var expand by rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding = screenPadding(padding, 78), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenTitle("Giao dịch") }
        item {
            VietnameseTextField(search, onSearch, "Tìm theo ghi chú, danh mục hoặc tag", Modifier.fillMaxWidth(), singleLine = true)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(visibleType == null, { onType(null) }, { Text("Tất cả") }) }
                items(CASH_FLOW_KINDS) { kind -> FilterChip(visibleType == kind, { onType(kind) }, { Text(kind.label) }) }
                item { FilterChip(pending, { onPending(!pending) }, { Text("Cần xem lại") }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(expand || category != null || source != null || selectedTags.isNotEmpty(),
                    { expand = !expand }, { Text("Bộ lọc") })
                if (period != null) TextButton(onClick = clearReportPeriod) { Text("Bỏ lọc theo báo cáo") }
            }
            if (confirmedOnly) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(true, clearConfirmedOnly, { Text("Đã xác nhận") })
                    if (category == UNCATEGORIZED) FilterChip(true, { onCategory(null) }, { Text(UNCATEGORIZED) })
                }
            }
            AnimatedVisibility(
                visible = expand,
                enter = expandVertically(tween(TAB_ENTER_MS, easing = SettleEasing)) + fadeIn(tween(TAB_ENTER_MS)),
                exit = shrinkVertically(tween(TAB_EXIT_MS)) + fadeOut(tween(TAB_EXIT_MS))
            ) {
                Column {
                    LabeledMenu("Danh mục", category ?: "Tất cả", listOf("Tất cả") + categories, showCategoryIcons = true) {
                        onCategory(it.takeUnless { name -> name == "Tất cả" })
                    }
                    LabeledMenu("Nguồn", source ?: "Tất cả", sources) {
                        onSource(it.takeUnless { name -> name == "Tất cả" })
                    }
                    if (tags.isNotEmpty()) {
                        Text("Tag", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(tags) { name -> FilterChip(name in selectedTags, { onTag(name) }, { Text(name) }) }
                        }
                    }
                }
            }
        }
        if (pending && pendingCount > 0) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("$pendingCount chờ xác nhận", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                FilledTonalButton(onClick = confirmAll) { Text("Xác nhận tất cả") }
            }
        }
        if (filtered.isEmpty()) item {
            EmptyCard("Chưa có giao dịch phù hợp", "Thay đổi bộ lọc hoặc thêm giao dịch mới.")
        }
        items(filtered, key = { it.id }) { entry ->
            EntryCard(entry, Modifier.animateItem(), confirm = { confirm(entry.id) }) { open(entry.id) }
        }
    }
}

@Composable
internal fun LabeledMenu(
    label: String, selected: String, options: List<String>,
    showCategoryIcons: Boolean = false, select: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            if (showCategoryIcons) {
                CategoryIcon(selected)
                Spacer(Modifier.width(8.dp))
            }
            Text("$label · $selected")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    leadingIcon = if (showCategoryIcons) ({ CategoryIcon(option) }) else null,
                    onClick = { open = false; select(option) }
                )
            }
        }
    }
}

@Composable
internal fun EntryEditor(
    entry: Entry?, categories: List<String>, savedTags: List<String>, onClose: () -> Unit,
    onSave: (Entry) -> Unit, onDelete: (() -> Unit)?,
    template: Entry? = null, onCopy: (() -> Unit)? = null
) {
    val initial = entry ?: template
    val draftId = rememberSaveable(entry?.id) { entry?.id ?: newEntryId() }
    var submitting by remember { mutableStateOf(false) }
    var draftKind by rememberSaveable(entry?.id) { mutableStateOf(initial?.type ?: Kind.EXPENSE) }
    val kind = draftKind.takeIf(CASH_FLOW_KINDS::contains) ?: Kind.EXPENSE
    var amount by rememberSaveable(entry?.id) { mutableStateOf(initial?.amount?.toString().orEmpty()) }
    var date by rememberSaveable(entry?.id) { mutableStateOf((entry?.date() ?: today()).toString()) }
    var note by rememberSaveable(entry?.id) { mutableStateOf(initial?.note.orEmpty()) }
    var category by rememberSaveable(entry?.id) { mutableStateOf(initial?.category ?: UNCATEGORIZED) }
    var tags by rememberSaveable(entry?.id) { mutableStateOf(initial?.tags?.joinToString(", ").orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val amountValue = amount.toLongOrNull()?.takeIf { it in 1..999_999_999_999L }
    val suggestedAmounts = remember(amountValue) {
        val base = amountValue?.takeIf { it <= 999L } ?: 10L
        listOf(base * 1_000, base * 10_000, base * 100_000)
    }
    val dateValue = civilDate(date) ?: entry?.date() ?: today()
    var openCalendar by rememberSaveable { mutableStateOf(false) }
    val tagList = limitVietnameseText(tags, 250).split(',').map { normalizeVietnameseText(it.trim()) }.filter { it.isNotEmpty() }.distinct()
    val categorySuggestion = suggestedCategory(note, kind)
    var partCategories by rememberSaveable { mutableStateOf(ArrayList(initial?.allocations.orEmpty().map { it.category })) }
    var partAmounts by rememberSaveable { mutableStateOf(ArrayList(initial?.allocations.orEmpty().map { it.amount.toString() })) }
    val parts = partCategories.zip(partAmounts) { name, value -> Allocation(name, value.toLongOrNull() ?: 0) }
    val fieldsValid = amountValue != null && validAllocations(amountValue, kind, parts)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (entry == null) "Thêm giao dịch" else if (entry.pending) "Duyệt giao dịch" else "Chi tiết giao dịch") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (entry != null) Text("Nguồn · ${entry.source}")
                Text("Loại giao dịch", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    CASH_FLOW_KINDS.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = kind == choice,
                            enabled = choice == Kind.EXPENSE || parts.isEmpty(),
                            onClick = { draftKind = choice },
                            shape = SegmentedButtonDefaults.itemShape(index, CASH_FLOW_KINDS.size),
                            icon = { CashFlowIcon(choice, null, Modifier.size(18.dp)) },
                            label = { Text(choice.label) }
                        )
                    }
                }
                MotionText(if (kind == Kind.INCOME) "Tiền nhận vào" else "Tiền trả ra",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(amount, { amount = it.filter { ch -> ch in '0'..'9' }.take(12) }, Modifier.fillMaxWidth(),
                    label = { Text("Số tiền (₫)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = amount.isNotEmpty() && amountValue == null, singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    suggestedAmounts.forEach { suggestion ->
                        FilledTonalButton(
                            onClick = { amount = suggestion.toString() },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 2.dp)
                        ) {
                            Text(formatAmount(suggestion), maxLines = 1)
                        }
                    }
                }
                OutlinedButton(onClick = { openCalendar = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Ngày · "+dateValue.format(displayDate))
                }
                VietnameseTextField(note, { note = it }, "Ghi chú", Modifier.fillMaxWidth(), limit = 140)
                if (parts.isEmpty()) {
                    LabeledMenu("Danh mục", category, categories, showCategoryIcons = true) { category = it }
                }
                if (parts.isEmpty() && category == UNCATEGORIZED && categorySuggestion != UNCATEGORIZED) {
                    AssistChip(
                        onClick = { category = categorySuggestion },
                        label = { Text("Chọn $categorySuggestion") },
                        leadingIcon = { CategoryIcon(categorySuggestion, Modifier.size(16.dp)) }
                    )
                }
                if (kind == Kind.EXPENSE) {
                    if (parts.isEmpty()) {
                        TextButton(onClick = {
                            partCategories = arrayListOf(category, UNCATEGORIZED)
                            partAmounts = arrayListOf("", "")
                        }) { Text("Chia khoản chi") }
                    } else {
                        Text("Chia theo danh mục", style = MaterialTheme.typography.titleSmall)
                        parts.forEachIndexed { index, part ->
                            LabeledMenu("Phần " + (index + 1), part.category, categories, showCategoryIcons = true) { name ->
                                partCategories = ArrayList(partCategories).apply { set(index, name) }
                            }
                            PlanningAmount("Số tiền phần " + (index + 1), partAmounts[index]) { value ->
                                partAmounts = ArrayList(partAmounts).apply { set(index, value) }
                            }
                            if (parts.size > 2) TextButton(onClick = {
                                partCategories = ArrayList(partCategories).apply { removeAt(index) }
                                partAmounts = ArrayList(partAmounts).apply { removeAt(index) }
                            }) { Text("Xóa phần " + (index + 1)) }
                        }
                        val difference = (amountValue ?: 0) - parts.sumOf { it.amount }
                        Text(when {
                            difference > 0 -> "Còn " + vnd(difference) + " chưa phân bổ"
                            difference < 0 -> "Phân bổ vượt " + vnd(-difference)
                            else -> "Đã phân bổ " + vnd(parts.sumOf { it.amount })
                        }, color = if (fieldsValid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                        Row {
                            if (parts.size < MAX_ALLOCATIONS) TextButton(onClick = {
                                partCategories = ArrayList(partCategories + UNCATEGORIZED)
                                partAmounts = ArrayList(partAmounts + "")
                            }) { Text("Thêm phần") }
                            TextButton(onClick = {
                                partCategories = arrayListOf()
                                partAmounts = arrayListOf()
                            }) { Text("Bỏ chia") }
                        }
                    }
                }
                VietnameseTextField(tags, { tags = it }, "Tag, cách nhau bằng dấu phẩy", Modifier.fillMaxWidth(), limit = 250)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(savedTags) { name ->
                        FilterChip(name in tagList, {
                            tags = (if (name in tagList) tagList - name else tagList + name).joinToString(", ")
                        }, { Text(name) })
                    }
                }
                if (onCopy != null) TextButton(onClick = onCopy) { Text("Sao chép giao dịch") }
                if (onDelete != null) TextButton(onClick = { confirmDelete = true }) { Text("Xóa giao dịch") }
            }
        },
        confirmButton = {
            Button(enabled = fieldsValid && !submitting, onClick = {
                if (submitting) return@Button
                val day = dateValue
                val originalTime = (entry?.at?.let(Instant::ofEpochMilli) ?: Instant.now())
                    .atZone(VIETNAM).toLocalTime()
                val at = day.atTime(originalTime).atZone(VIETNAM).toInstant().toEpochMilli()
                val validAmount = amountValue ?: return@Button
                submitting = true
                onSave(Entry(draftId, validAmount, kind, at, category, tagList,
                    limitVietnameseText(note.trim(), 140), entry?.source ?: "Nhập tay", false, entry?.fingerprint, parts))
            }) { Text(if (entry?.pending == true) "Xác nhận" else "Lưu") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Hủy") } }
    )
    if (openCalendar) CalendarDialog(dateValue, close = { openCalendar = false }) { selected, _ ->
        date = selected.toString()
        openCalendar = false
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Xóa giao dịch?") }, text = { Text("Khoản này sẽ bị xóa khỏi lịch sử và báo cáo.") },
        confirmButton = { Button(onClick = { confirmDelete = false; onDelete?.invoke() }) { Text("Xóa") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Hủy") } }
    )
}
