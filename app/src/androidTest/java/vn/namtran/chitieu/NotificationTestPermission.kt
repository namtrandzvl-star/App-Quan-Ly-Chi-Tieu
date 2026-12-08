package vn.namtran.chitieu

import android.Manifest
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry

internal fun grantNotificationPermission(app: ExpenseApplication) {
    if (Build.VERSION.SDK_INT >= 33) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS
        )
    }
}
