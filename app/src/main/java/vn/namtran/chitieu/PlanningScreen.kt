package vn.namtran.chitieu

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun PlanningAmount(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value, { change(it.filter { ch -> ch in '0'..'9' }.take(12)) },
        modifier = Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}

@Composable
internal fun RulesPanel(
    rules: List<CategoryRule>, categories: List<String>, close: () -> Unit,
    save: (CategoryRule) -> Unit, delete: (String) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val current = rules.firstOrNull { it.keyword == editing }
    if (editing != null) {
        var keyword by rememberSaveable { mutableStateOf(current?.keyword.orEmpty()) }
        var category by rememberSaveable { mutableStateOf(current?.category ?: categories.first()) }
        val key = foldVietnamese(keyword.trim())
        val exists = current == null && rules.any { it.keyword == key }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Quy tắc phân loại") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current == null) {
                        VietnameseTextField(keyword, { keyword = it }, "Từ khóa", Modifier.fillMaxWidth(),
                            singleLine = true, limit = 80, isError = exists)
                        if (exists) Text("Từ khóa đã có quy tắc.", color = MaterialTheme.colorScheme.error)
                    } else Text(current.keyword)
                    LabeledMenu("Danh mục", category, categories, showCategoryIcons = true) { category = it }
                    if (current != null) TextButton(onClick = {
                        delete(current.keyword)
                        editing = null
                    }) { Text("Xóa quy tắc") }
                }
            },
            confirmButton = {
                Button(enabled = key.isNotBlank() && !exists, onClick = {
                    save(CategoryRule(key, category))
                    editing = null
                }) { Text("Lưu quy tắc") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Hủy") } }
        )
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Quy tắc tự phân loại") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("Khi nhập giao dịch, app tìm từ khóa trong nội dung và ưu tiên từ khóa dài nhất nếu có nhiều quy tắc khớp.") }
                items(rules, key = { it.keyword }) { rule ->
                    OutlinedCard(onClick = { editing = rule.keyword }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(rule.keyword, style = MaterialTheme.typography.titleSmall)
                            Text(rule.category)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { editing = "" }) { Text("Thêm quy tắc") } },
        dismissButton = { TextButton(onClick = close) { Text("Đóng") } }
    )
}

@Composable
internal fun GoalsPanel(
    goals: List<SavingsGoal>, close: () -> Unit, save: (SavingsGoal) -> Unit, delete: (String) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val current = goals.firstOrNull { it.id == editing }
    if (editing != null) {
        GoalEditor(current, close = { editing = null }, save = {
            save(it)
            editing = null
        }, delete = current?.let { { delete(it.id); editing = null } })
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Mục tiêu tiết kiệm") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (goals.isEmpty()) item { Text("Đặt mục tiêu và cập nhật số tiền bạn đã dành riêng.") }
                items(goals, key = { it.id }) { goal ->
                    OutlinedCard(onClick = { editing = goal.id }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(goal.name, style = MaterialTheme.typography.titleMedium)
                            Text(vnd(goal.saved) + " / " + vnd(goal.target))
                            LinearProgressIndicator(
                                progress = { (goal.saved.toDouble() / goal.target).coerceIn(0.0, 1.0).toFloat() },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(if (goal.saved >= goal.target) "Đã đạt mục tiêu" else "Còn " + vnd(goal.target - goal.saved))
                            goal.due?.let(::civilDate)?.let { Text("Hạn " + it.format(displayDate)) }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { editing = "" }) { Text("Thêm mục tiêu") } },
        dismissButton = { TextButton(onClick = close) { Text("Đóng") } }
    )
}

@Composable
private fun GoalEditor(goal: SavingsGoal?, close: () -> Unit, save: (SavingsGoal) -> Unit, delete: (() -> Unit)?) {
    val id = rememberSaveable { goal?.id ?: newEntryId() }
    var name by rememberSaveable { mutableStateOf(goal?.name.orEmpty()) }
    var targetText by rememberSaveable { mutableStateOf(goal?.target?.toString().orEmpty()) }
    var savedText by rememberSaveable { mutableStateOf(goal?.saved?.toString().orEmpty()) }
    var due by rememberSaveable { mutableStateOf(goal?.due) }
    var calendar by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val target = targetText.toLongOrNull()?.takeIf { it in 1..MAX_TRACKED_AMOUNT }
    val saved = savedText.toLongOrNull() ?: 0
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (goal == null) "Thêm mục tiêu" else "Cập nhật mục tiêu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VietnameseTextField(name, { name = it }, "Tên mục tiêu", Modifier.fillMaxWidth(), singleLine = true, limit = 80)
                PlanningAmount("Số tiền đích (₫)", targetText) { targetText = it }
                PlanningAmount("Đã dành riêng (₫)", savedText) { savedText = it }
                Row {
                    TextButton(onClick = { calendar = true }) {
                        Text(due?.let(::civilDate)?.format(displayDate) ?: "Chọn ngày đích")
                    }
                    if (due != null) TextButton(onClick = { due = null }) { Text("Bỏ ngày") }
                }
                if (delete != null) TextButton(onClick = { confirmDelete = true }) { Text("Xóa mục tiêu") }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && target != null, onClick = {
                target?.let { save(SavingsGoal(id, name.trim(), it, saved, due)) }
            }) { Text("Lưu mục tiêu") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Hủy") } }
    )
    if (calendar) CalendarDialog(due?.let(::civilDate) ?: today(), close = { calendar = false }) { date, _ ->
        due = date.toString()
        calendar = false
    }
    if (confirmDelete && delete != null) AlertDialog(
        onDismissRequest = { confirmDelete = false }, title = { Text("Xóa mục tiêu?") },
        confirmButton = { Button(onClick = delete) { Text("Xóa") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Hủy") } }
    )
}
