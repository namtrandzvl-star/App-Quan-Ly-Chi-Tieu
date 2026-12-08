package vn.namtran.chitieu

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

enum class BankSource(val packageId: String, val title: String) {
    MB("com.mbmobile", "MB Bank"),
    VCB("com.VCB", "VCB Digibank");

    fun parse(title: String, body: String): ParsedTransaction? = parseTransaction(title, body)
}

fun Context.hasListenerAccess(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
            ComponentName(this, BankNotificationListener::class.java)
        )
    } else {
        packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
    }

class BankNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = mutableMapOf<String, Pair<ParsedTransaction, Long>>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = application as ExpenseApplication
        val isSample = BuildConfig.DEBUG && sbn.packageName == app.packageName && sbn.notification.channelId == SAMPLE_CHANNEL
        val bank = BankSource.entries.firstOrNull { it.packageId == sbn.packageName }
        if (!isSample && (bank == null || !arePostsAllowed(app, bank))) return
        if (isSample && !app.hasListenerAccess()) return
        val label = if (isSample) SAMPLE_SOURCE else bank?.title ?: return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return
        val notice = if (bank == null) parseTransaction(title, body) else bank.parse(title, body)
        if (notice == null) {
            if (BuildConfig.DEBUG) Log.d("BankNotificationImport", "Skipped unsupported transaction format")
            return
        }
        val eventTime = active[sbn.key]?.takeIf { it.first == notice }?.second ?: sbn.postTime
        active[sbn.key] = notice to eventTime
        val fingerprint = notificationFingerprint(notice, sbn.packageName, sbn.key, eventTime)
        scope.launch {
            if (if (isSample) app.hasListenerAccess() else bank != null && arePostsAllowed(app, bank)) {
                val entry = notice.toEntry(label, eventTime, fingerprint)
                val category = ruleCategory("$title $body", app.store.currentRules())
                val inserted = app.store.addEntry(entry.copy(category = category ?: entry.category)) != -1L
                if (inserted) app.reviewNotifications.bankImported()
                if (BuildConfig.DEBUG) {
                    Log.d("BankNotificationImport", if (inserted) "Queued ${notice.type.name} for review" else "Skipped duplicate")
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        active.remove(sbn.key)
    }

    override fun onListenerDisconnected() {
        active.clear()
    }

    private fun arePostsAllowed(app: ExpenseApplication, bank: BankSource): Boolean =
        app.sources.getBoolean(bank.packageId, false) && app.hasListenerAccess()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

fun ParsedTransaction.toEntry(sourceLabel: String, time: Long, key: String) = Entry(
    id = newEntryId(), amount = amount, type = type, at = time, source = sourceLabel,
    pending = true, fingerprint = key
)
