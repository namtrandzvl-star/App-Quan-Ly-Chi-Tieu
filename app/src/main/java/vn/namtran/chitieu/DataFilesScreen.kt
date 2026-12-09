package vn.namtran.chitieu

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
internal fun DataFilesPanel(
    app: ExpenseApplication, statements: Boolean, close: () -> Unit
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var statement by remember { mutableStateOf<StatementReview?>(null) }
    var backup by remember { mutableStateOf<ExpenseBackup?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    fun runTask(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        status = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = failure
            } finally {
                busy = false
            }
        }
    }

    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask("Không đọc được sao kê. Kiểm tra định dạng CSV và tên cột.") {
            statement = withContext(Dispatchers.IO) {
                inspectStatement(resolver.readText(uri), app.store.currentEntries(), app.store.currentRules())
            }
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask("Tệp sao lưu bị lỗi hoặc có định dạng không hỗ trợ.") {
            backup = withContext(Dispatchers.IO) { decodeBackup(resolver.readText(uri)) }
        }
    }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runTask("Không lưu được tệp sao lưu.") {
            withContext(Dispatchers.IO) { resolver.writeText(uri, app.store.snapshot().encode()) }
            status = "Đã lưu bản sao lưu JSON"
        }
    }
    val createCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) runTask("Không xuất được tệp CSV.") {
            withContext(Dispatchers.IO) { resolver.writeText(uri, expenseCsv(app.store.currentEntries())) }
            status = "Đã xuất lịch sử giao dịch"
        }
    }

    val review = statement
    val restore = backup
    when {
        review != null -> StatementPreview(
            review, busy, error, close = { statement = null }, import = { entries ->
                runTask("Không nhập được giao dịch. Vui lòng thử lại.") {
                    val count = app.store.importEntries(entries)
                    statement = null
                    status = "Đã đưa $count giao dịch vào Cần xem lại"
                }
            }
        )
        restore != null -> AlertDialog(
            onDismissRequest = { if (!busy) backup = null },
            title = { Text("Khôi phục bản sao lưu?") },
            text = {
                val count = restore.entries.size
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Bản sao lưu có $count giao dịch, " + restore.budgets.size + " hạn mức, " +
                        restore.bills.size + " lịch hóa đơn, " + restore.rules.size + " quy tắc và " + restore.goals.size + " mục tiêu.")
                    Text("Khôi phục sẽ thay thế giao dịch, danh mục, tag, tài sản ban đầu, hạn mức, lịch hóa đơn, quy tắc và mục tiêu trên thiết bị.")
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    runTask("Không khôi phục được tệp. Dữ liệu hiện tại được giữ nguyên.") {
                        app.store.restore(restore)
                        BillReminders.updateAsync(app)
                        backup = null
                        status = "Đã khôi phục bản sao lưu"
                    }
                }) { Text("Khôi phục và thay thế") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { backup = null }) { Text("Hủy") } }
        )
        else -> AlertDialog(
            onDismissRequest = { if (!busy) close() },
            title = { Text(if (statements) "Đối soát sao kê" else "Sao lưu và khôi phục") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (statements) {
                        Text("Chọn sao kê CSV có cột ngày và số tiền, kèm loại Thu/Chi hoặc cột Ghi nợ/Ghi có. Với một cột tiền, bạn cũng có thể dùng dấu + hoặc −.")
                        Text("Các khoản cùng ngày, loại và số tiền sẽ được đánh dấu có thể trùng.")
                    } else {
                        Text("Tệp JSON dùng để sao lưu toàn bộ dữ liệu tài chính. Xuất CSV để mở lịch sử giao dịch bằng bảng tính.")
                        OutlinedButton(enabled = !busy, onClick = {
                            openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        }) { Text("Chọn bản sao lưu để khôi phục") }
                        OutlinedButton(enabled = !busy, onClick = {
                            createCsv.launch("giao-dich-" + today() + ".csv")
                        }) { Text("Xuất giao dịch CSV") }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    if (statements) openCsv.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream"))
                    else createBackup.launch("chi-tieu-" + today() + ".json")
                }) { Text(if (statements) "Chọn sao kê CSV" else "Tạo bản sao lưu") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Đóng") } }
        )
    }
}

@Composable
private fun StatementPreview(
    review: StatementReview, busy: Boolean, error: String?, close: () -> Unit, import: (List<Entry>) -> Unit
) {
    var selected by remember(review) {
        mutableStateOf(review.lines.filterNot { it.duplicate || it.imported }.mapTo(hashSetOf()) { it.entry.id }.toSet())
    }
    val duplicates = review.lines.count { it.duplicate || it.imported }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Xem trước sao kê") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Đọc được " + review.lines.size + " dòng · $duplicates trùng hoặc có thể trùng · " + review.skipped + " bỏ qua")
                if (review.lines.isEmpty()) Text("Không có giao dịch hợp lệ trong tệp.")
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(review.lines, key = { it.entry.id }) { line ->
                        val entry = line.entry
                        val checked = entry.id in selected
                        Row(
                            Modifier.fillMaxWidth().toggleable(checked, enabled = !busy && !line.imported, role = Role.Checkbox) {
                                selected = if (it) selected + entry.id else selected - entry.id
                            }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked, null, enabled = !busy && !line.imported)
                            Column(Modifier.weight(1f)) {
                                Text(entry.note.ifBlank { entry.type.label })
                                Text(entry.date().format(displayDate) + " · " + entry.type.label,
                                    style = MaterialTheme.typography.bodySmall)
                                val categories = entry.categoryAmounts().map(Allocation::category).distinct()
                                Text(categories.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (line.duplicate || line.imported) {
                                    Text(if (line.imported) "Đã nhập" else "Có thể trùng",
                                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Text(vnd(entry.amount), style = MaterialTheme.typography.labelMedium)
                        }
                        HorizontalDivider()
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && selected.isNotEmpty(), onClick = {
                import(review.lines.map { it.entry }.filter { it.id in selected })
            }) { Text("Nhập " + selected.size + " giao dịch") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Quay lại") } }
    )
}

private const val MAX_FILE_BYTES = 24 * 1024 * 1024

private fun ContentResolver.readText(uri: Uri): String = requireNotNull(openInputStream(uri)).use { input ->
    val buffer = ByteArray(8192)
    val output = ByteArrayOutputStream()
    var count = input.read(buffer)
    while (count >= 0) {
        require(output.size() + count <= MAX_FILE_BYTES)
        output.write(buffer, 0, count)
        count = input.read(buffer)
    }
    output.toString(Charsets.UTF_8.name())
}

private fun ContentResolver.writeText(uri: Uri, data: String) {
    requireNotNull(openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { it.write(data) }
}
