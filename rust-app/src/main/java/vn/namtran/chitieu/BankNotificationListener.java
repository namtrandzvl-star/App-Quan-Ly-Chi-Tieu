package vn.namtran.chitieu;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

public final class BankNotificationListener extends NotificationListenerService {
    private static volatile BankNotificationListener active;

    public static boolean isConnected() {
        return active != null;
    }

    static void ensureConnected(Context context) {
        if (active == null && AndroidBridge.notificationAccessEnabled()) {
            requestRebind(new ComponentName(context, BankNotificationListener.class));
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        active = this;
        scanActive(false);
    }

    @Override
    public void onListenerDisconnected() {
        if (active == this) {
            active = null;
        }
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        if (active == this) {
            active = null;
        }
        super.onDestroy();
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

    private void scanActive(boolean showResult) {
        if (!AndroidBridge.notificationAccessEnabled()) {
            return;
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
            return;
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
