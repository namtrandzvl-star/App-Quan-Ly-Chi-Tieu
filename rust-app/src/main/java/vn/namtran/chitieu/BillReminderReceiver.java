package vn.namtran.chitieu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BillReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        // The app’s explicit alarm PendingIntent has no action, including alarms scheduled before an update.
        if (action != null && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        if (action != null) {
            BankNotificationListener.recoverNotifications(context);
        }
        PendingResult pending = goAsync();
        String filesDir = context.getFilesDir().getAbsolutePath();
        long billId = intent.getLongExtra(AndroidBridge.BILL_ID_EXTRA, 0);
        AndroidBridge.runEvent(() -> {
            try {
                AndroidBridge.nativeAlarm(filesDir, billId);
            } finally {
                pending.finish();
            }
        });
    }
}
