package vn.namtran.chitieu

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class NotificationFlowUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @SuppressLint("MissingPermission")
    @Test
    fun receivesDeduplicatesReviewsAndStopsAfterRevocation() = runBlocking {
        val app = compose.activity.application as ExpenseApplication
        val manager = app.getSystemService(NotificationManager::class.java)
        val listener = "${app.packageName}/.BankNotificationListener"
        val previousAccess = app.hasListenerAccess()
        val savedSources = BankSource.entries.associateWith { app.sources.getBoolean(it.packageId, false) }
        val originalIds = app.store.entries.first().mapTo(mutableSetOf()) { it.id }
        val id = (System.nanoTime() and 0x3FFFFFFF).toInt()
        val expense = 76_543L
        val income = 32_100L
        fun post(number: Int, body: String, subtitle: String? = null) {
            manager.notify(number, Notification.Builder(app, SAMPLE_CHANNEL)
                .setSmallIcon(R.drawable.ic_expense)
                .setContentTitle("Kiểm thử giao dịch")
                .setContentText(body)
                .setSubText(subtitle)
                .build())
        }
        suspend fun waitForEntry(amount: Long, pending: Boolean = true): Entry = withTimeout(10_000) {
            app.store.entries.first { rows -> rows.any {
                it.id !in originalIds && it.source == SAMPLE_SOURCE && it.amount == amount && it.pending == pending
            } }.first { it.id !in originalIds && it.source == SAMPLE_SOURCE && it.amount == amount && it.pending == pending }
        }
        try {
            app.sources.edit().also { edit -> savedSources.keys.forEach { edit.putBoolean(it.packageId, false) } }.commit()
            if (Build.VERSION.SDK_INT >= 33) {
                grantNotificationPermission(app)
                assumeTrue("Enable notifications for the debug app before running this test.", manager.areNotificationsEnabled())
            }
            manager.ensureSampleChannel()
            shell("cmd notification allow_listener $listener")
            assertTrue(app.hasListenerAccess())

            post(id, "Giao dịch: -76.543 VND")
            val imported = waitForEntry(expense)
            assertEquals(Kind.EXPENSE, imported.type)
            assertNotNull(imported.fingerprint)
            post(id, "Giao dịch: -76.543 VND", "Cập nhật thông báo")
            post(id + 1, "Giao dịch: +32.100 VND")
            assertEquals(Kind.INCOME, waitForEntry(income).type)
            assertEquals(1, app.store.entries.first().count { it.id !in originalIds && it.amount == expense })

            post(id + 2, "OTP: 123456. Giao dịch: -12.345 VND")
            assertNull(withTimeoutOrNull(1_250) { waitForEntry(12_345) })
            val pendingExpenses = summarize(app.store.entries.first(), Interval.DAY.period(today())).expense

            compose.onNodeWithText("giao dịch cần xem lại", substring = true).performClick()
            compose.onNodeWithText("−76.543 ₫").performClick()
            compose.onNodeWithText("Xác nhận").performClick()
            assertEquals(imported.id, waitForEntry(expense, pending = false).id)
            assertEquals(pendingExpenses + expense, summarize(
                app.store.entries.first(), Interval.DAY.period(Instant.ofEpochMilli(imported.at).atZone(VIETNAM).toLocalDate())
            ).expense)

            shell("cmd notification disallow_listener $listener")
            assertFalse(app.hasListenerAccess())
            post(id + 3, "Giao dịch: -54.321 VND")
            assertNull(withTimeoutOrNull(1_250) { waitForEntry(54_321) })
        } finally {
            for (number in id..id + 3) manager.cancel(number)
            shell("cmd notification ${if (previousAccess) "allow_listener" else "disallow_listener"} $listener")
            app.sources.edit().also { edit -> savedSources.forEach { (source, enabled) -> edit.putBoolean(source.packageId, enabled) } }.commit()
            val testAmounts = setOf(expense, income, 12_345L, 54_321L)
            app.store.entries.first().filter { it.id !in originalIds && it.source == SAMPLE_SOURCE && it.amount in testAmounts }
                .forEach { app.store.delete(it.id) }
        }
    }


    @SuppressLint("MissingPermission")
    @Test
    fun importsExplicitReceiptWithoutPlusSign() = runBlocking {
        val app = compose.activity.application as ExpenseApplication
        val manager = app.getSystemService(NotificationManager::class.java)
        val listener = "${app.packageName}/.BankNotificationListener"
        val previousAccess = app.hasListenerAccess()
        val originalIds = app.store.entries.first().mapTo(mutableSetOf()) { it.id }
        val id = (System.nanoTime() and 0x3FFFFFFF).toInt()
        val amount = 32_101L
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                grantNotificationPermission(app)
                assumeTrue(manager.areNotificationsEnabled())
            }
            manager.ensureSampleChannel()
            shell("cmd notification allow_listener $listener")
            assertTrue(app.hasListenerAccess())
            // Wait for binding before posting, so this exercises the parser instead of a listener startup race.
            withTimeout(10_000) {
                while (!shell("dumpsys notification listeners")
                        .substringAfter("Live notification listeners", "").substringBefore("Snoozed notification listeners")
                        .contains("BankNotificationListener")) {
                    kotlinx.coroutines.delay(100)
                }
            }
            shell("dumpsys gfxinfo ${app.packageName} reset")
            manager.notify(id, Notification.Builder(app, SAMPLE_CHANNEL)
                .setSmallIcon(R.drawable.ic_expense)
                .setContentTitle("Biến động số dư")
                .setContentText("Bạn vừa nhận được 32.101 VND. Số dư: 150.000 VND")
                .build())
            val receipt = withTimeoutOrNull(4_000) {
                app.store.entries.first { entries ->
                    entries.any { it.id !in originalIds && it.amount == amount && it.source == SAMPLE_SOURCE }
                }.first { it.id !in originalIds && it.amount == amount && it.source == SAMPLE_SOURCE }
            }
            if (InstrumentationRegistry.getArguments().getString("captureReceiptQa") == "true") {
                shell("cmd statusbar expand-notifications")
                kotlinx.coroutines.delay(800)
                shell("screencap -p /data/local/tmp/receipt-notification.png")
                shell("cmd statusbar collapse")
                kotlinx.coroutines.delay(800)
                File(app.cacheDir, "receipt-dashboard.txt").writeText(compose.onRoot().printToString(maxDepth = 12))
                if (receipt != null) {
                    compose.onNodeWithText("giao dịch cần xem lại", substring = true).performClick()
                    compose.onNodeWithText("+32.101 ₫").assertExists()
                    File(app.cacheDir, "receipt-review.txt").writeText(compose.onRoot().printToString(maxDepth = 12))
                }
                kotlinx.coroutines.delay(250)
                shell("screencap -p /data/local/tmp/receipt-dashboard.png")
                File(app.cacheDir, "receipt-framestats.txt").writeText(shell("dumpsys gfxinfo ${app.packageName} framestats"))
                File(app.cacheDir, "receipt-meminfo.txt").writeText(shell("dumpsys meminfo ${app.packageName}"))
            }
            assertNotNull("The posted receipt should appear in the review queue", receipt)
            assertEquals(Kind.INCOME, receipt?.type)
            assertEquals(true, receipt?.pending)
        } finally {
            manager.cancel(id)
            if (!previousAccess) shell("cmd notification disallow_listener $listener")
            app.store.entries.first()
                .filter { it.id !in originalIds && it.amount == amount && it.source == SAMPLE_SOURCE }
                .forEach { app.store.delete(it.id) }
        }
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes().decodeToString() }
    }
}
