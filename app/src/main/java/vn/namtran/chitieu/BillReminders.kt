package vn.namtran.chitieu

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object BillReminders {
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun updateAsync(app: ExpenseApplication, finished: () -> Unit = {}) {
        scope.launch {
            try {
                update(app)
            } catch (error: Exception) {
                android.util.Log.e("BillReminders", "Could not update recurring bills", error)
            } finally {
                finished()
            }
        }
    }

    private suspend fun update(app: ExpenseApplication) = lock.withLock {
        val result = app.store.materializeBills(today())
        val alarm = app.getSystemService(AlarmManager::class.java)
        val action = PendingIntent.getBroadcast(
            app, 0, Intent(app, BillReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (result.next == null) {
            alarm.cancel(action)
        } else {
            val time = result.next.atTime(9, 0).atZone(VIETNAM).toInstant().toEpochMilli()
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, action)
        }
        if (result.created > 0) app.reviewNotifications.billsDue(result.created)
    }


}

class BillReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        BillReminders.updateAsync(context.applicationContext as ExpenseApplication, pending::finish)
    }
}
