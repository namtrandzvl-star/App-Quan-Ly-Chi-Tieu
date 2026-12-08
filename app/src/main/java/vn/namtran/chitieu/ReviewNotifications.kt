package vn.namtran.chitieu

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal enum class ReviewTarget(val action: String) {
    PENDING("vn.namtran.chitieu.REVIEW_PENDING"),
    CATEGORY("vn.namtran.chitieu.REVIEW_CATEGORY");

    fun open(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 510 + ordinal,
        Intent(context, MainActivity::class.java).setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        fun from(intent: Intent?): ReviewTarget? = entries.firstOrNull { it.action == intent?.action }
    }
}

internal class ReviewNotifications(private val app: ExpenseApplication) {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val settings = app.getSharedPreferences("review_notifications", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val currentFloating = MutableStateFlow(settings.getBoolean("floating", true))
    val floating = currentFloating.asStateFlow()
    private val permission = MutableStateFlow(manager.areNotificationsEnabled())
    val postingAllowed = permission.asStateFlow()
    private val enabled get() = manager.areNotificationsEnabled()

    fun start() {
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, "Giao dịch mới và hóa đơn đến hạn", NotificationManager.IMPORTANCE_HIGH).apply {
                setShowBadge(false)
            }
        )
        manager.deleteNotificationChannel("transaction_review_badge")
        manager.cancel(LEGACY_BILL_ID)
        scope.launch {
            var previousPending = 0
            app.store.pendingCashCount.distinctUntilChanged().collect { pending ->
                if (previousPending > 0 && pending == 0) manager.cancel(ALERT_ID)
                previousPending = pending
            }
        }
    }

    fun refresh() {
        permission.value = enabled
    }

    fun setFloating(enabled: Boolean) {
        settings.edit().putBoolean("floating", enabled).apply()
        currentFloating.value = enabled
        if (!enabled) manager.cancel(ALERT_ID)
    }

    fun bankImported() {
        alert("Có giao dịch ngân hàng mới", "Mở Cần xem lại để kiểm tra giao dịch.")
    }

    fun billsDue(count: Int) {
        if (manager.getNotificationChannel("recurring_bills")?.importance == NotificationManager.IMPORTANCE_NONE) return
        alert("Hóa đơn định kỳ đến hạn", "$count giao dịch đang chờ bạn xác nhận.")
    }

    @SuppressLint("MissingPermission")
    private fun alert(title: String, text: String) {
        if (!currentFloating.value || !enabled) return
        manager.notify(ALERT_ID, Notification.Builder(app, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_expense_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(ReviewTarget.PENDING.open(app))
            .setAutoCancel(true)
            .setTimeoutAfter(15_000L)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build())
    }

    companion object {
        const val ALERT_CHANNEL = "transaction_review_alerts"
        internal const val ALERT_ID = 506
        private const val LEGACY_BILL_ID = 504
    }
}
