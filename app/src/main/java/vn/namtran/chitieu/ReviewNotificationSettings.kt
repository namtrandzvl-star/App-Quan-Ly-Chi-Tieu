package vn.namtran.chitieu

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun ReviewNotificationSettings(notifications: ReviewNotifications) {
    val context = LocalContext.current
    val floating by notifications.floating.collectAsState()
    val allowed by notifications.postingAllowed.collectAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications.refresh()
    }
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Thông báo của ứng dụng", style = MaterialTheme.typography.titleLarge)
            NotificationSwitch("Thông báo nổi", "Báo khi nhập khoản ngân hàng hoặc đến hạn hóa đơn.", floating,
                notifications::setFloating)
            if (!allowed && Build.VERSION.SDK_INT >= 33) {
                OutlinedButton(onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Cấp quyền thông báo cho app")
                }
            }
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Cài đặt thông báo Android") }
        }
    }
}

@Composable
private fun NotificationSwitch(title: String, description: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, change, modifier = Modifier.semantics { contentDescription = title })
    }
}
