package vn.namtran.chitieu;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

public final class BankNotificationListener extends NotificationListenerService {
    private static final long FIRST_REBIND_DELAY_MS = 1_500;
    private static final long LAST_REBIND_DELAY_MS = 6_000;
    private static final long SNAPSHOT_RETRY_DELAY_MS = 750;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile BankNotificationListener active;
    // Scheduled from the main thread and canceled as soon as Android connects the service.
    private static Runnable pendingRebind;

    public static boolean isConnected() {
        return active != null;
    }

    private static boolean requestSystemRebind(Context context) {
        if (active != null || !AndroidBridge.notificationAccessEnabled()) {
            return false;
        }
        try {
            requestRebind(new ComponentName(context, BankNotificationListener.class));
            return true;
        } catch (SecurityException accessRevoked) {
            // Access can change between checking it and the binder call.
            return false;
        }
    }

    private static void scheduleRebind(Context context, long delay) {
        if (pendingRebind != null || active != null || delay > LAST_REBIND_DELAY_MS) {
            return;
        }
        pendingRebind = () -> {
            pendingRebind = null;
            if (requestSystemRebind(context)) {
                scheduleRebind(context, delay * 2);
            }
        };
        MAIN.postDelayed(pendingRebind, delay);
    }

    private static void ensureConnected(Context context) {
        Context application = context.getApplicationContext();
        if (requestSystemRebind(application)) {
            scheduleRebind(application, FIRST_REBIND_DELAY_MS);
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        active = this;
        if (pendingRebind != null) {
            MAIN.removeCallbacks(pendingRebind);
            pendingRebind = null;
        }
        if (!scanActive(false)) {
            MAIN.postDelayed(() -> {
                if (active == this) {
                    scanActive(false);
                }
            }, SNAPSHOT_RETRY_DELAY_MS);
        }
    }

    @Override
    public void onListenerDisconnected() {
        recoverConnection();
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        recoverConnection();
        super.onDestroy();
    }

    private void recoverConnection() {
        if (active == this) {
            active = null;
            scheduleRebind(getApplicationContext(), FIRST_REBIND_DELAY_MS);
        }
    }

    static void recoverNotifications(Context context) {
        BankNotificationListener listener = active;
        if (listener == null) {
            ensureConnected(context);
        } else {
            listener.scanActive(false);
        }
    }

    static void scan(Context context) {
        BankNotificationListener listener = active;
        if (listener == null) {
            ensureConnected(context);
            AndroidBridge.showScanMessage("Đang kết nối quyền đọc thông báo. Hãy thử quét lại sau.");
            return;
        }
        listener.scanActive(true);
    }

    private boolean scanActive(boolean showResult) {
        if (!AndroidBridge.notificationAccessEnabled()) {
            return false;
        }
        StatusBarNotification[] events;
        try {
            events = getActiveNotifications();
        } catch (SecurityException disconnected) {
            events = null;
        }
        if (events == null) {
            if (showResult) {
                AndroidBridge.showScanMessage("Android chưa trả về danh sách thông báo. Hãy thử lại.");
            }
            return false;
        }
        StatusBarNotification[] snapshot = events;
        AndroidBridge.runEvent(() -> {
            int imported = 0;
            for (StatusBarNotification event : snapshot) {
                if (importEvent(event, !showResult && imported == 0)) {
                    imported++;
                }
            }
            if (showResult) {
                AndroidBridge.showScanMessage(imported == 0
                        ? "Không tìm thấy giao dịch mới trong các thông báo còn hiển thị."
                        : "Tìm thấy " + imported + " giao dịch mới. Xem mục Cần xem lại.");
            }
        });
        return true;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification event) {
        if (isTracked(event)) {
            AndroidBridge.runEvent(() -> importEvent(event, true));
        }
    }

    private boolean importEvent(StatusBarNotification event, boolean remind) {
        if (!isTracked(event) || !AndroidBridge.notificationAccessEnabled()
                || (event.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return false;
        }
        // The Preview sample is kept available for testing the listener itself.
        if (!getPackageName().equals(event.getPackageName()) && !AndroidBridge.backgroundAccessEnabled()) {
            return false;
        }
        Bundle extras = event.getNotification().extras;
        if (extras == null) {
            return false;
        }

        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        String textLines = lines == null ? "" : TextUtils.join("\n", lines);
        return AndroidBridge.nativeNotification(
                getFilesDir().getAbsolutePath(), event.getPackageName(), event.getKey(),
                event.getPostTime(), text(extras, Notification.EXTRA_TITLE),
                text(extras, Notification.EXTRA_TEXT), text(extras, Notification.EXTRA_BIG_TEXT),
                textLines, remind);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification event) {
        if (isTracked(event)) {
            String source = event.getPackageName();
            String key = event.getKey();
            AndroidBridge.runEvent(() -> AndroidBridge.nativeNotificationRemoved(source, key));
        }
    }

    private boolean isTracked(StatusBarNotification event) {
        String source = event.getPackageName();
        if ("com.mbmobile".equals(source) || "com.VCB".equals(source)) {
            return true;
        }
        return AndroidBridge.isDebug() && getPackageName().equals(source)
                && AndroidBridge.SAMPLE_CHANNEL.equals(event.getNotification().getChannelId());
    }

    private static String text(Bundle extras, String key) {
        CharSequence value = extras.getCharSequence(key);
        return value == null ? "" : value.toString();
    }
}
