package vn.namtran.chitieu;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

public final class AndroidBridge {
    static final String BILL_ID_EXTRA = "bill_id";
    static final String SAMPLE_CHANNEL = "debug_expense_sample_silent_badge";
    static final int NOTIFICATION_PERMISSION_REQUEST = 912;
    private static final String REVIEW_CHANNEL = "transaction_review_alerts";
    private static final String BILL_CHANNEL = "recurring_bill_alerts";
    private static final String BUDGET_CHANNEL = "budget_threshold_alerts";
    private static final String BILLS_DUE = "vn.namtran.chitieu.BILLS_DUE";
    private static final String BUDGET_ALERT = "vn.namtran.chitieu.BUDGET_ALERT";
    private static final String REVIEW_PENDING = "vn.namtran.chitieu.REVIEW_PENDING";
    private static final String REVIEW_CATEGORY = "vn.namtran.chitieu.REVIEW_CATEGORY";
    private static final int DOCUMENT_REQUEST = 911;
    private static final int MAX_DOCUMENT_BYTES = 24 * 1024 * 1024;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EVENTS = Executors.newSingleThreadExecutor();
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor();
    private static final AtomicReference<String> LAUNCH_ACTION = new AtomicReference<>("");
    private static volatile Application app;
    // Accessed on the main thread only.
    private static MainActivity activity;
    private static DocumentRequest document;
    private static boolean documentBusy;
    private static boolean documentUiReady;
    private static final Queue<Runnable> DOCUMENT_RESULTS = new ArrayDeque<>();

    static {
        System.loadLibrary("expense_rust");
    }

    private AndroidBridge() {}

    static void initialize(Application application) {
        app = application;
        createAlertChannels();
    }

    static void attach(MainActivity current, Bundle savedState) {
        activity = current;
        documentUiReady = false;
        if (!documentBusy) {
            if (document == null) {
                document = DocumentRequest.restore(savedState);
            }
            DocumentRequest retained = document;
            FILES.execute(() -> DocumentRequest.discardOrphans(app, retained));
        }
    }

    static void saveDocumentState(Bundle outState) {
        if (document != null) {
            document.save(outState);
        }
    }

    static void detach(MainActivity current) {
        if (activity == current) {
            activity = null;
            documentUiReady = false;
            if (current.isFinishing() && document != null) {
                DocumentRequest abandoned = document;
                document = null;
                FILES.execute(() -> abandoned.discard(app));
            }
        }
    }

    // Rust calls this after the controller enters the Slint event loop.
    public static void documentUiReady() {
        MAIN.post(() -> {
            documentUiReady = activity != null;
            deliverDocumentResults();
        });
    }

    private static void deliverDocumentResults() {
        if (documentUiReady) {
            while (!DOCUMENT_RESULTS.isEmpty()) {
                DOCUMENT_RESULTS.remove().run();
            }
        }
    }

    static void captureLaunchAction(Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (REVIEW_PENDING.equals(action) || REVIEW_CATEGORY.equals(action)
                || BILLS_DUE.equals(action) || BUDGET_ALERT.equals(action)) {
            LAUNCH_ACTION.set(action);
            intent.setAction(null);
        }
    }

    public static String takeLaunchAction() {
        return LAUNCH_ACTION.getAndSet("");
    }

    public static String filesDir() {
        return app.getFilesDir().getAbsolutePath();
    }

    public static String databasesDir() {
        return app.getDatabasePath("chi-tieu.db").getParentFile().getAbsolutePath();
    }

    public static String legacyPreferences() {
        SharedPreferences banks = app.getSharedPreferences("bank_sources", Context.MODE_PRIVATE);
        SharedPreferences review = app.getSharedPreferences("review_notifications", Context.MODE_PRIVATE);
        SharedPreferences appearance = app.getSharedPreferences("appearance", Context.MODE_PRIVATE);
        JSONObject result = new JSONObject();
        try {
            result.put("bankMb", banks.getBoolean("com.mbmobile", false));
            result.put("bankVcb", banks.getBoolean("com.VCB", false));
            result.put("floating", review.getBoolean("floating", true));
            String color = appearance.getString("color", null);
            result.put("themeColor", color == null ? JSONObject.NULL : color);
        } catch (org.json.JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return result.toString();
    }

    public static boolean notificationAccessEnabled() {
        ComponentName component = new ComponentName(app, BankNotificationListener.class);
        if (Build.VERSION.SDK_INT >= 27) {
            return app.getSystemService(NotificationManager.class)
                    .isNotificationListenerAccessGranted(component);
        }
        String listeners = Settings.Secure.getString(
                app.getContentResolver(), "enabled_notification_listeners");
        if (listeners != null) {
            for (String entry : listeners.split(":")) {
                if (component.equals(ComponentName.unflattenFromString(entry))) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isDebug() {
        return (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    public static boolean animationsEnabled() {
        return android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    public static boolean notificationsEnabled() {
        return app.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    public static boolean backgroundAccessEnabled() {
        return app.getSystemService(PowerManager.class)
                .isIgnoringBatteryOptimizations(app.getPackageName());
    }

    public static void openBackgroundAccess() {
        MAIN.post(() -> {
            if (activity == null) {
                return;
            }
            try {
                activity.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (ActivityNotFoundException unavailable) {
                activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", app.getPackageName(), null)));
            }
        });
    }

    public static void recoverBankNotifications() {
        MAIN.post(() -> BankNotificationListener.recoverNotifications(app));
    }

    public static void openNotificationAccess() {
        openSettings(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    public static void scanBankNotifications() {
        MAIN.post(() -> {
            if (notificationAccessEnabled()) {
                BankNotificationListener.scan(app);
            } else {
                openNotificationAccess();
            }
        });
    }

    static void showScanMessage(String message) {
        MAIN.post(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
    }

    public static void openAppNotificationSettings() {
        openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, app.getPackageName()));
    }

    private static void openSettings(Intent intent) {
        MAIN.post(() -> {
            if (activity != null) {
                activity.startActivity(intent);
            }
        });
    }

    public static void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            MAIN.post(() -> {
                if (activity != null
                        && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    activity.requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            NOTIFICATION_PERMISSION_REQUEST);
                }
            });
        }
    }

    public static boolean scheduleBillReminder(long billId, long triggerAtMillis) {
        AlarmManager alarms = app.getSystemService(AlarmManager.class);
        alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, triggerAtMillis, billPendingIntent(billId));
        return true;
    }

    public static void cancelBillReminder(long billId) {
        app.getSystemService(AlarmManager.class).cancel(billPendingIntent(billId));
    }

    private static PendingIntent billPendingIntent(long billId) {
        Intent intent = new Intent(app, BillReminderReceiver.class).putExtra(BILL_ID_EXTRA, billId);
        return PendingIntent.getBroadcast(app, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void createAlertChannels() {
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        createChannel(manager, REVIEW_CHANNEL, "Giao dịch cần xem lại", NotificationManager.IMPORTANCE_HIGH);
        createChannel(manager, BILL_CHANNEL, "Hóa đơn đến hạn", NotificationManager.IMPORTANCE_HIGH);
        createChannel(manager, BUDGET_CHANNEL, "Cảnh báo ngân sách", NotificationManager.IMPORTANCE_HIGH);
    }

    private static void createChannel(NotificationManager manager, String id, String name, int importance) {
        NotificationChannel channel = new NotificationChannel(id, name, importance);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    public static boolean postNotification(String channel, int id, String title, String text) {
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) {
            return false;
        }
        boolean sample = SAMPLE_CHANNEL.equals(channel);
        if (sample) {
            createChannel(manager, channel, "Giao dịch mô phỏng", NotificationManager.IMPORTANCE_LOW);
        }
        NotificationChannel settings = manager.getNotificationChannel(channel);
        if (settings == null || settings.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return false;
        }
        Notification.Builder notification = new Notification.Builder(app, channel)
                .setSmallIcon(R.drawable.ic_expense_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
        if (!sample) {
            String action = BILL_CHANNEL.equals(channel) ? BILLS_DUE
                    : BUDGET_CHANNEL.equals(channel) ? BUDGET_ALERT : REVIEW_PENDING;
            Intent intent = new Intent(app, MainActivity.class)
                    .setAction(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent review = PendingIntent.getActivity(app, id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            notification.setCategory(Notification.CATEGORY_REMINDER)
                    .setContentIntent(review)
                    .setStyle(new Notification.BigTextStyle().bigText(text));
        }
        try {
            manager.notify(id, notification.build());
            return true;
        } catch (SecurityException denied) {
            return false;
        }
    }

    public static void cancelNotification(int id) {
        app.getSystemService(NotificationManager.class).cancel(id);
    }

    public static void openDocument(int request, String mimeTypes) {
        String[] types = mimeTypes.split("\\s*,\\s*");
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setType(types.length == 1 ? types[0] : "*/*");
        if (types.length > 1) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, types);
        }
        pickDocument(intent, request, null);
    }

    public static void createDocument(int request, String mime, String filename, byte[] bytes) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .setType(mime)
                .putExtra(Intent.EXTRA_TITLE, filename);
        pickDocument(intent, request, bytes);
    }

    private static void pickDocument(Intent intent, int request, byte[] contents) {
        MAIN.post(() -> {
            if (activity == null) {
                failDocument(request, "Không thể mở trình chọn tệp.");
                return;
            }
            if (document != null || documentBusy) {
                failDocument(request, "Đang xử lý yêu cầu với tệp trước đó.");
                return;
            }
            if (contents == null) {
                launchDocument(intent, new DocumentRequest(request));
                return;
            }
            MainActivity owner = activity;
            documentBusy = true;
            FILES.execute(() -> {
                try {
                    DocumentRequest operation = DocumentRequest.stageExport(app, request, contents);
                    MAIN.post(() -> {
                        documentBusy = false;
                        if (owner.isFinishing()) {
                            FILES.execute(() -> operation.discard(app));
                        } else {
                            launchDocument(intent, operation);
                        }
                    });
                } catch (IOException | SecurityException error) {
                    MAIN.post(() -> {
                        documentBusy = false;
                        failDocument(request, "Không thể chuẩn bị tệp xuất. Vui lòng thử lại.");
                    });
                }
            });
        });
    }

    private static void launchDocument(Intent intent, DocumentRequest operation) {
        if (activity == null) {
            FILES.execute(() -> operation.discard(app));
            failDocument(operation.request, "Không thể mở trình chọn tệp.");
            return;
        }
        document = operation;
        try {
            activity.startActivityForResult(intent, DOCUMENT_REQUEST);
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            document = null;
            FILES.execute(() -> operation.discard(app));
            failDocument(operation.request, "Không thể mở trình chọn tệp trên thiết bị này.");
        }
    }

    static void documentResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != DOCUMENT_REQUEST) {
            return;
        }
        DocumentRequest operation = document;
        document = null;
        if (operation == null) {
            failDocument(0, "Không thể khôi phục thao tác với tệp. Vui lòng thử lại.");
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || uri == null) {
            FILES.execute(() -> operation.discard(app));
            failDocument(operation.request, "Đã hủy chọn tệp.");
            return;
        }
        documentBusy = true;
        FILES.execute(() -> {
            try {
                transferDocument(operation, uri);
            } finally {
                operation.discard(app);
                MAIN.post(() -> documentBusy = false);
            }
        });
    }

    private static void transferDocument(DocumentRequest operation, Uri uri) {
        try {
            String name = documentName(uri);
            if (!operation.isExport()) {
                finishDocument(operation.request, name, readDocument(uri), "");
                return;
            }
            if (!operation.exportFile(app).isFile()) {
                throw new IOException("Tệp xuất tạm đã mất. Vui lòng xuất lại.");
            }
            try (FileInputStream input = new FileInputStream(operation.exportFile(app));
                    OutputStream output = app.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) {
                    throw new IOException("Không thể mở tệp để ghi.");
                }
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
            }
            finishDocument(operation.request, name, new byte[0], "");
        } catch (IOException | SecurityException error) {
            failDocument(operation.request, error.getMessage());
        }
    }

    private static String documentName(Uri uri) {
        try (Cursor cursor = app.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        }
        String name = uri.getLastPathSegment();
        return name == null ? "" : name;
    }

    private static byte[] readDocument(Uri uri) throws IOException {
        try (InputStream input = app.getContentResolver().openInputStream(uri);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            if (input == null) {
                throw new IOException("Không thể mở tệp để đọc.");
            }
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (bytes.size() + count > MAX_DOCUMENT_BYTES) {
                    throw new IOException("Tệp vượt quá giới hạn 24 MB.");
                }
                bytes.write(buffer, 0, count);
            }
            return bytes.toByteArray();
        }
    }

    private static void failDocument(int request, String error) {
        finishDocument(request, "", new byte[0], error == null ? "Không thể xử lý tệp." : error);
    }

    private static void finishDocument(int request, String name, byte[] data, String error) {
        MAIN.post(() -> {
            DOCUMENT_RESULTS.add(() -> nativeDocumentResult(request, name, data, error));
            deliverDocumentResults();
        });
    }

    static void runEvent(Runnable action) {
        EVENTS.execute(action);
    }

    static native boolean nativeNotification(String filesDir, String packageName, String key,
            long postTime, String title, String text, String bigText, String textLines, boolean remind);

    static native void nativeNotificationRemoved(String packageName, String key);

    static native void nativeAlarm(String filesDir, long billId);

    static native void nativeDocumentResult(int request, String name, byte[] data, String error);

    static native void nativeResume();

    static native boolean nativeBack();
}
