package vn.namtran.chitieu

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
internal fun DashboardBudgets(usage: List<BudgetUsage>) {
    if (usage.isEmpty()) return
    val visible = usage.sortedByDescending { it.fraction }.take(2)
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ngân sách tháng này", style = MaterialTheme.typography.titleLarge)
            visible.forEach { BudgetProgress(it) }
        }
    }
}

@Composable
private fun BudgetProgress(usage: BudgetUsage) {
    val accent = if (usage.warning == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(usage.budget.category)
            Text(usage.budget.category, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(vnd(usage.spent) + " / " + vnd(usage.budget.amount), style = MaterialTheme.typography.labelMedium)
        }
        LinearProgressIndicator(progress = { usage.fraction }, modifier = Modifier.fillMaxWidth(), color = accent)
        Text(
            usage.warning?.let { if (usage.remaining > 0) "$it · Còn " + vnd(usage.remaining) else it }
                ?: ("Còn " + vnd(usage.remaining)),
            style = MaterialTheme.typography.bodySmall, color = accent
        )
    }
}

@Composable
internal fun BudgetPanel(
    usage: List<BudgetUsage>, categories: List<String>, close: () -> Unit,
    save: (Budget) -> Unit, remove: (String) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val previous = usage.firstOrNull { it.budget.category == editing }?.budget
    if (editing != null) {
        BudgetEditor(previous, categories, close = { editing = null }, save = {
            save(it)
            editing = null
        }, remove = {
            previous?.let { remove(it.category) }
            editing = null
        })
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Ngân sách tháng này") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (usage.isEmpty()) item { Text("Đặt hạn mức theo danh mục để theo dõi mức chi mỗi tháng.") }
                items(usage, key = { it.budget.category }) { item ->
                    OutlinedCard(onClick = { editing = item.budget.category }) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) { BudgetProgress(item) }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { editing = "" }) { Text("Thêm hạn mức") } },
        dismissButton = { TextButton(onClick = close) { Text("Đóng") } }
    )
}

@Composable
private fun BudgetEditor(
    budget: Budget?, categories: List<String>, close: () -> Unit,
    save: (Budget) -> Unit, remove: () -> Unit
) {
    var category by rememberSaveable { mutableStateOf(budget?.category ?: categories.first()) }
    var value by rememberSaveable { mutableStateOf(budget?.amount?.toString().orEmpty()) }
    val amount = value.toLongOrNull()?.takeIf { it in 1..MAX_TRACKED_AMOUNT }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (budget == null) "Thêm hạn mức" else "Sửa hạn mức") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (budget == null) {
                    LabeledMenu("Danh mục", category, categories, showCategoryIcons = true) { category = it }
                } else {
                    Text(category)
                }
                MoneyField("Hạn mức mỗi tháng", value) { value = it }
                if (budget != null) TextButton(onClick = remove) { Text("Xóa hạn mức") }
            }
        },
        confirmButton = { Button(enabled = amount != null, onClick = { amount?.let { save(Budget(category, it)) } }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = close) { Text("Hủy") } }
    )
}

@Composable
internal fun BillsPanel(
    bills: List<RecurringBill>, categories: List<String>, close: () -> Unit,
    save: (RecurringBill) -> Unit, remove: (String) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val previous = bills.firstOrNull { it.id == editing }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (editing != null) {
        BillEditor(previous, categories, close = { editing = null }, save = {
            save(it)
            editing = null
        }, remove = {
            previous?.let { remove(it.id) }
            editing = null
        })
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Hóa đơn định kỳ") },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text("Đến hạn, hóa đơn được đưa vào Cần xem lại để bạn xác nhận.")
                    if (Build.VERSION.SDK_INT >= 33) TextButton(onClick = {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }) { Text("Bật thông báo nhắc") }
                }
                items(bills, key = { it.id }) { bill ->
                    OutlinedCard(onClick = { editing = bill.id }) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(bill.name, style = MaterialTheme.typography.titleMedium)
                            Text(vnd(bill.amount) + " · " + BillCadence.valueOf(bill.cadence).label)
                            Text("Kỳ tới · " + LocalDate.parse(bill.nextDate).format(displayDate),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { editing = "" }) { Text("Thêm hóa đơn") } },
        dismissButton = { TextButton(onClick = close) { Text("Đóng") } }
    )
}

@Composable
private fun BillEditor(
    bill: RecurringBill?, categories: List<String>, close: () -> Unit,
    save: (RecurringBill) -> Unit, remove: () -> Unit
) {
    val id = rememberSaveable { bill?.id ?: newEntryId() }
    var name by rememberSaveable { mutableStateOf(bill?.name.orEmpty()) }
    var value by rememberSaveable { mutableStateOf(bill?.amount?.toString().orEmpty()) }
    var category by rememberSaveable { mutableStateOf(bill?.category ?: "Hóa đơn") }
    var cadence by rememberSaveable { mutableStateOf(bill?.cadence?.let(BillCadence::valueOf) ?: BillCadence.MONTHLY) }
    var dateText by rememberSaveable { mutableStateOf(bill?.nextDate ?: today().toString()) }
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.parse(dateText)
    val amount = value.toLongOrNull()?.takeIf { it in 1..MAX_TRACKED_AMOUNT }
    val validDate = date.year in 2000..2199
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (bill == null) "Thêm hóa đơn định kỳ" else "Sửa hóa đơn định kỳ") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VietnameseTextField(name, { name = it }, "Tên hóa đơn", Modifier.fillMaxWidth(), singleLine = true, limit = 80)
                MoneyField("Số tiền dự kiến", value) { value = it }
                LabeledMenu("Danh mục", category, categories, showCategoryIcons = true) { category = it }
                LabeledMenu("Lặp lại", cadence.label, BillCadence.entries.map { it.label }) { label ->
                    cadence = BillCadence.entries.first { it.label == label }
                }
                OutlinedButton(onClick = { showCalendar = true }) { Text("Ngày đến hạn · " + date.format(displayDate)) }
                if (!validDate) Text("Chọn ngày từ năm 2000 đến 2199.", color = MaterialTheme.colorScheme.error)
                if (bill != null) TextButton(onClick = remove) { Text("Xóa lịch") }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && amount != null && validDate, onClick = {
                amount?.let {
                    val anchor = bill?.anchorDay?.takeIf { bill.nextDate == dateText && bill.cadence == cadence.name }
                    save(RecurringBill(id, name.trim(), it, category, cadence.name, dateText, anchor ?: date.dayOfMonth))
                }
            }) { Text("Lưu hóa đơn") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Hủy") } }
    )
    if (showCalendar) CalendarDialog(date, close = { showCalendar = false }) { chosen, _ ->
        dateText = chosen.toString()
        showCalendar = false
    }
}

@Composable
private fun MoneyField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value, { change(it.filter { char -> char in '0'..'9' }.take(12)) },
        Modifier.fillMaxWidth(), label = { Text(label) }, suffix = { Text("₫") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}
