package vn.namtran.chitieu

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ReviewNotificationUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun floatingAlertStillWorksWithoutAnIconBadge() {
        val app = compose.activity.application as ExpenseApplication
        val manager = app.getSystemService(NotificationManager::class.java)
        assertNull(manager.getNotificationChannel("transaction_review_badge"))
        assertFalse(manager.getNotificationChannel(ReviewNotifications.ALERT_CHANNEL).canShowBadge())
        grantNotificationPermission(app)
        assumeTrue(manager.areNotificationsEnabled())

        val previous = app.reviewNotifications.floating.value
        fun alert() = manager.activeNotifications.firstOrNull { it.id == ReviewNotifications.ALERT_ID }
        try {
            app.reviewNotifications.setFloating(true)
            app.reviewNotifications.bankImported()
            compose.waitUntil(5_000) { alert() != null }
            assertEquals("Có giao dịch ngân hàng mới",
                alert()?.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            app.reviewNotifications.setFloating(false)
            compose.waitUntil(5_000) { alert() == null }
        } finally {
            app.reviewNotifications.setFloating(previous)
        }
    }
}
