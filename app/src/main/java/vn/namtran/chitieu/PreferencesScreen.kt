package vn.namtran.chitieu

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreferencesScreen(
    app: ExpenseApplication, access: Boolean, openAccess: () -> Unit, categories: List<String>,
    tags: List<String>, themeColor: String?, usage: List<BudgetUsage>, padding: PaddingValues, feedback: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(BankSource.entries.filter { app.sources.getBoolean(it.packageId, false) }.toSet()) }
    var financialTool by rememberSaveable { mutableStateOf<String?>(null) }
    val bills by app.store.bills.collectAsStateWithLifecycle(initialValue = emptyList())
    val rules by app.store.rules.collectAsStateWithLifecycle(initialValue = emptyList())
    val goals by app.store.goals.collectAsStateWithLifecycle(initialValue = emptyList())
    var newLabel by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var sampleStatus by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = screenPadding(padding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { ScreenTitle("Cài đặt") }
        item { ThemeSetting(themeColor, app::setThemeColor) }
        item { ReviewNotificationSettings(app.reviewNotifications) }
        item {
            Card {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Quản lý tài chính", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { financialTool = "budgets" }) { Text("Ngân sách theo danh mục") }
                    TextButton(onClick = { financialTool = "bills" }) { Text("Hóa đơn định kỳ") }
                    TextButton(onClick = { financialTool = "statements" }) { Text("Đối soát sao kê") }
                    TextButton(onClick = { financialTool = "rules" }) { Text("Quy tắc tự phân loại") }
                    TextButton(onClick = { financialTool = "goals" }) { Text("Mục tiêu tiết kiệm") }
                    TextButton(onClick = { financialTool = "backup" }) { Text("Sao lưu và khôi phục") }
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Thông báo ngân hàng", style = MaterialTheme.typography.titleLarge)
                    Text("Khi bạn cấp quyền, Android cho phép ứng dụng nhận thông báo. Chỉ nguồn bạn bật bên dưới được xử lý. Khoản thu hoặc chi nhận dạng được lưu trên máy và chờ bạn duyệt.")
                    MotionText(if (access) "Quyền thông báo đã bật" else "Chưa có quyền truy cập thông báo",
                        style = MaterialTheme.typography.labelLarge)
                    OutlinedButton(onClick = openAccess) { Text("Mở cài đặt quyền Android") }
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Nguồn thử nghiệm", style = MaterialTheme.typography.titleLarge)
                    Text("Các định dạng hiện được kiểm bằng mẫu tổng hợp. Một số giao dịch có thể thiếu hoặc bị Android ẩn nội dung.")
                    BankSource.entries.forEach { bank ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(bank.title, Modifier.weight(1f))
                            Switch(
                                checked = bank in enabled,
                                onCheckedChange = { on ->
                                    app.sources.edit().putBoolean(bank.packageId, on).apply()
                                    enabled = if (on) enabled + bank else enabled - bank
                                    if (on && !access) openAccess()
                                }
                            )
                        }
                    }
                    if (BuildConfig.DEBUG) {
                        OutlinedButton(onClick = {
                            sampleStatus = app.postDebugSample()
                        }) { Text("Thêm thông báo mẫu") }
                        sampleStatus?.let { MotionText(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
        item {
            Card {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Danh mục", style = MaterialTheme.typography.titleLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        categories.forEach { category ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CategoryIcon(category)
                                Text(category)
                            }
                        }
                    }
                }
            }
            TextButton(onClick = { newLabel = "category" }) { Text("Thêm danh mục") }
        }
        item {
            EmptyCard("Tag", tags.joinToString(" · ").ifEmpty { "Bạn có thể tạo tag khi nhập giao dịch." })
            TextButton(onClick = { newLabel = "tag" }) { Text("Thêm tag") }
        }
        item {
            TextButton(onClick = { confirmClear = true }) { Text("Xóa dữ liệu trên thiết bị", color = MaterialTheme.colorScheme.error) }
        }
    }
    val closeTool = { financialTool = null }
    when (financialTool) {
        "budgets" -> BudgetPanel(usage, categories, closeTool,
            save = { scope.launch { app.store.saveBudget(it); feedback("Đã lưu hạn mức") } },
            remove = { scope.launch { app.store.deleteBudget(it); feedback("Đã xóa hạn mức") } })
        "bills" -> BillsPanel(bills, categories, closeTool,
            save = {
                scope.launch {
                    app.store.saveBill(it)
                    BillReminders.updateAsync(app)
                    feedback("Đã lưu hóa đơn định kỳ")
                }
            },
            remove = {
                scope.launch {
                    app.store.deleteBill(it)
                    BillReminders.updateAsync(app)
                    feedback("Đã xóa lịch hóa đơn")
                }
            })
        "rules" -> RulesPanel(rules, categories.filterNot { it == UNCATEGORIZED }, closeTool,
            save = { scope.launch { app.store.saveRule(it); feedback("Đã lưu quy tắc") } },
            delete = { scope.launch { app.store.deleteRule(it); feedback("Đã xóa quy tắc") } })
        "goals" -> GoalsPanel(goals, closeTool,
            save = { scope.launch { app.store.saveGoal(it); feedback("Đã lưu mục tiêu") } },
            delete = { scope.launch { app.store.deleteGoal(it); feedback("Đã xóa mục tiêu") } })
        "statements", "backup" -> DataFilesPanel(app, financialTool == "statements", closeTool, feedback)
    }

    val group = newLabel
    if (group != null) {
        val category = group == "category"
        val existing = if (category) categories else tags
        var name by remember { mutableStateOf("") }
        val label = limitVietnameseText(name.trim(), 35)
        val duplicate = existing.any { normalizeVietnameseText(it).equals(label, ignoreCase = true) }
        AlertDialog(onDismissRequest = { newLabel = null }, title = { Text(if (category) "Thêm danh mục" else "Thêm tag") },
            text = { VietnameseTextField(name, { name = it }, "Tên", singleLine = true, limit = 35,
                isError = duplicate, supportingText = if (duplicate) ({ Text("Tên đã tồn tại.") }) else null) },
            confirmButton = {
                Button(enabled = label.isNotEmpty() && !duplicate && ',' !in label, onClick = {
                    scope.launch { app.store.addLabel(group, label); newLabel = null; feedback(if (category) "Đã thêm danh mục" else "Đã thêm tag") }
                }) { Text("Lưu") }
            }, dismissButton = { TextButton(onClick = { newLabel = null }) { Text("Hủy") } })
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Xóa toàn bộ dữ liệu?") },
        text = { Text("Giao dịch, tài sản ban đầu, danh mục tự tạo, tag, ngân sách, lịch hóa đơn, quy tắc và mục tiêu sẽ bị xóa khỏi thiết bị.") },
        confirmButton = { Button(onClick = { scope.launch { app.store.clear(); BillReminders.updateAsync(app); confirmClear = false; sampleStatus = null; feedback("Đã xóa dữ liệu trên thiết bị") } }) { Text("Xóa dữ liệu") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Hủy") } }
    )
}
