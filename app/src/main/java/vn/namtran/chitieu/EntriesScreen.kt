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
    confirmedOnly: Boolean, clearConfirmedOnly: () -> Unit, period: Period?, clearReportPeriod: () -> Unit, open: (String) -> Unit
) {
    val term = remember(search) { foldVietnamese(search.trim()) }
    val visibleType = type?.takeIf(CASH_FLOW_KINDS::contains)
    val candidates = remember(entries, visibleType, category, source, pending, confirmedOnly, period, selectedTags) {
        entries.filter {
            (visibleType == null || it.type == visibleType) && (category == null || it.category == category) &&
                (source == null || it.source == source) && (!pending || it.pending) &&
                (!confirmedOnly || !it.pending) && (period == null || period.includes(it.at)) &&
                (selectedTags.isEmpty() || it.tags.any(selectedTags::contains))
        }
    }
    // Build the search index on the first nonblank query, then reuse it while typing.
    val searchIndex = remember(candidates) {
        lazy(LazyThreadSafetyMode.NONE) {
            candidates.map { foldVietnamese("${it.note} ${it.category} ${it.tags.joinToString(" ")} ${it.source} ${it.amount}") }
        }
    }
    val filtered = remember(candidates, term) {
        if (term.isEmpty()) candidates else {
            val terms = searchIndex.value
            candidates.filterIndexed { index, _ -> terms[index].contains(term) }
        }
    }
    val sources = remember(entries) { listOf("Tất cả") + entries.map { it.source }.distinct() }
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
            if (confirmedOnly) FilterChip(true, clearConfirmedOnly, { Text("Đã xác nhận") })
            AnimatedVisibility(
                visible = expand,
                enter = expandVertically(tween(TAB_ENTER_MS, easing = SettleEasing)) + fadeIn(tween(TAB_ENTER_MS)),
                exit = shrinkVertically(tween(TAB_EXIT_MS)) + fadeOut(tween(TAB_EXIT_MS))
            ) {
                Column {
                    LabeledMenu("Danh mục", category ?: "Tất cả", listOf("Tất cả") + categories) {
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
        if (filtered.isEmpty()) item {
            EmptyCard("Chưa có giao dịch phù hợp", "Thay đổi bộ lọc hoặc thêm giao dịch mới.")
        }
        items(filtered, key = { it.id }) { entry ->
            EntryCard(entry, Modifier.animateItem()) { open(entry.id) }
        }
    }
}

@Composable
internal fun LabeledMenu(label: String, selected: String, options: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label · $selected")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { open = false; select(option) })
            }
        }
    }
}

@Composable
internal fun EntryEditor(
    entry: Entry?, categories: List<String>, savedTags: List<String>, onClose: () -> Unit,
    onSave: (Entry) -> Unit, onDelete: (() -> Unit)?
) {
    val draftId = rememberSaveable(entry?.id) { entry?.id ?: newEntryId() }
    var submitting by remember { mutableStateOf(false) }
    var draftKind by rememberSaveable(entry?.id) { mutableStateOf(entry?.type ?: Kind.EXPENSE) }
    val kind = draftKind.takeIf(CASH_FLOW_KINDS::contains) ?: Kind.EXPENSE
    var amount by rememberSaveable(entry?.id) { mutableStateOf(entry?.amount?.toString().orEmpty()) }
    var date by rememberSaveable(entry?.id) { mutableStateOf((entry?.date() ?: today()).toString()) }
    var note by rememberSaveable(entry?.id) { mutableStateOf(entry?.note.orEmpty()) }
    var category by rememberSaveable(entry?.id) { mutableStateOf(entry?.category ?: UNCATEGORIZED) }
    var tags by rememberSaveable(entry?.id) { mutableStateOf(entry?.tags?.joinToString(", ").orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val amountValue = amount.toLongOrNull()?.takeIf { it in 1..999_999_999_999L }
    val dateValue = civilDate(date) ?: entry?.date() ?: today()
    var openCalendar by rememberSaveable { mutableStateOf(false) }
    val tagList = limitVietnameseText(tags, 250).split(',').map { normalizeVietnameseText(it.trim()) }.filter { it.isNotEmpty() }.distinct()
    val categorySuggestion = suggestedCategory(note, kind)
    val fieldsValid = amountValue != null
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
                OutlinedButton(onClick = { openCalendar = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Ngày · "+dateValue.format(displayDate))
                }
                VietnameseTextField(note, { note = it }, "Ghi chú", Modifier.fillMaxWidth(), limit = 140)
                LabeledMenu("Danh mục", category, categories) { category = it }
                if (category == UNCATEGORIZED && categorySuggestion != UNCATEGORIZED) {
                    AssistChip(onClick = { category = categorySuggestion }, label = { Text("Chọn $categorySuggestion") })
                }
                VietnameseTextField(tags, { tags = it }, "Tag, cách nhau bằng dấu phẩy", Modifier.fillMaxWidth(), limit = 250)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(savedTags) { name ->
                        FilterChip(name in tagList, {
                            tags = (if (name in tagList) tagList - name else tagList + name).joinToString(", ")
                        }, { Text(name) })
                    }
                }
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
                    limitVietnameseText(note.trim(), 140), entry?.source ?: "Nhập tay", false, entry?.fingerprint))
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
