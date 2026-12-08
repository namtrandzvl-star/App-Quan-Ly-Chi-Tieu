package vn.namtran.chitieu

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

internal const val SAMPLE_CHANNEL = "debug_expense_sample_silent_badge"
internal const val SAMPLE_SOURCE = "Thông báo mẫu"

internal fun NotificationManager.ensureSampleChannel() {
    createNotificationChannel(NotificationChannel(SAMPLE_CHANNEL, "Giao dịch mô phỏng", NotificationManager.IMPORTANCE_LOW)
        .apply { setShowBadge(false) })
}

@SuppressLint("MissingPermission")
internal fun Context.postDebugSample(): String {
    if (!hasListenerAccess()) return "Bật quyền truy cập thông báo để thử luồng nhập."
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        return "Bật quyền gửi thông báo cho bản debug, rồi thử lại."
    }
    val manager = getSystemService(NotificationManager::class.java)
    manager.ensureSampleChannel()
    if (manager.getNotificationChannel(SAMPLE_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
        return "Kênh giao dịch mô phỏng hiện đang tắt."
    }
    val notice = Notification.Builder(this, SAMPLE_CHANNEL)
        .setSmallIcon(R.drawable.ic_expense)
        .setContentTitle("Giao dịch mẫu")
        .setContentText("Giao dịch: -75.000 VND")
        .setAutoCancel(true)
        .build()
    manager.notify((System.nanoTime() and 0x7FFFFFFF).toInt(), notice)
    return "Đã gửi thông báo. Mở Giao dịch → Cần xem lại để kiểm tra."
}
