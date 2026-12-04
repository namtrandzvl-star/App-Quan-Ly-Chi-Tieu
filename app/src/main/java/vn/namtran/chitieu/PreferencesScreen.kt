package vn.namtran.chitieu

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun PreferencesScreen(
    app: ExpenseApplication, access: Boolean, openAccess: () -> Unit, categories: List<String>,
    tags: List<String>, padding: PaddingValues, feedback: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(BankSource.entries.filter { app.sources.getBoolean(it.packageId, false) }.toSet()) }
    var newLabel by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var sampleStatus by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = screenPadding(padding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { ScreenTitle("Cài đặt") }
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
            EmptyCard("Danh mục", categories.joinToString(" · "))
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
        text = { Text("Giao dịch, danh mục tự tạo và tag sẽ bị xóa khỏi thiết bị.") },
        confirmButton = { Button(onClick = { scope.launch { app.store.clear(); confirmClear = false; sampleStatus = null; feedback("Đã xóa dữ liệu trên thiết bị") } }) { Text("Xóa dữ liệu") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Hủy") } }
    )
}
