package vn.namtran.chitieu;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Runs on a Preview installation with notification and listener access granted. */
public final class RustSmokeInstrumentation extends Instrumentation {
    private String upgradePhase;
    private String financePhase;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        upgradePhase = arguments == null ? null : arguments.getString("upgrade_phase");
        financePhase = arguments == null ? null : arguments.getString("finance_phase");
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            if (financePhase != null) {
                RustFinanceFixture.run(this, financePhase);
                result.putString("stream", "\nFinance fixture " + financePhase + ": PASS\n");
            } else if (upgradePhase != null) {
                RustUpgradeFixture.run(this, upgradePhase);
                result.putString("stream", "\nUpgrade fixture " + upgradePhase + ": PASS\n");
            } else {
                verifyNotificationImport();
                verifyAlertChannels();
                DocumentRequestTest.verify(getTargetContext());
                result.putString("stream", "\nBackground import, automatic reconnect scan, duplicate and OTP rejection: PASS\n"
                        + "Review, budget and recurring bill channels: PASS\nDocument request recovery: PASS\nRust smoke: PASS\n");
            }
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError error) {
            result.putString("stream", "\nRust Android instrumentation: FAIL\n"
                    + android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void verifyNotificationImport() throws Exception {
        Context context = getTargetContext();
        if (!"vn.namtran.chitieu.preview".equals(context.getPackageName())) {
            throw new IllegalStateException("Synthetic bank notifications require a Preview installation");
        }
        Intent launch = new Intent(Intent.ACTION_MAIN)
                .setClassName(context.getPackageName(), "vn.namtran.chitieu.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity launched = startActivitySync(launch);
        Class<?> bridge = context.getClassLoader().loadClass("vn.namtran.chitieu.AndroidBridge");
        boolean access = (boolean) bridge.getMethod("notificationAccessEnabled").invoke(null);
        if (!access) {
            throw new IllegalStateException("Preview notification listener access has not been granted");
        }
        Class<?> listener = context.getClassLoader().loadClass("vn.namtran.chitieu.BankNotificationListener");
        var connected = listener.getMethod("isConnected");
        awaitConnection(connected, true);
        String reference = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        String liveReference = "LIVE" + reference;
        String recoveredReference = "REC" + reference;
        String otpReference = "OTP" + reference;
        String expenseReference = "OUT" + reference;
        String liveFingerprint = fingerprint(context, liveReference);
        String recoveredFingerprint = fingerprint(context, recoveredReference);
        String otpFingerprint = fingerprint(context, otpReference);
        String expenseFingerprint = fingerprint(context, expenseReference);
        var cancel = bridge.getMethod("cancelNotification", int.class);
        try {
            runOnMainSync(launched::finishAndRemoveTask);
            awaitDestroyed(launched);
            post(bridge, 92181, "Thông báo tài khoản",
                    "Biến động số dư: +27.861 VND. Số dư hiện tại: +900.000 VND. TK **7788. Mã GD: "
                            + liveReference);
            awaitPending(context, liveFingerprint, "INCOME", 27_861);

            post(bridge, 92184, "Thông báo tài khoản",
                    "Biến động số dư: -65.000 VND. TK **7788. Mã GD: " + expenseReference);
            awaitPending(context, expenseFingerprint, "EXPENSE", 65_000);

            var active = listener.getDeclaredField("active");
            active.setAccessible(true);
            runOnMainSync(((NotificationListenerService) active.get(null))::requestUnbind);
            awaitConnection(connected, false);
            post(bridge, 92182, "Thông báo tài khoản",
                    "Tiền vào: 28.543 đ. Số dư hiện tại: +900.000 đ. TK **7788. Mã GD: " + recoveredReference);
            if (entryCount(context, recoveredFingerprint) != 0) {
                throw new IllegalStateException("Unexpected import while the listener was disconnected");
            }
            awaitConnection(connected, true, "Listener did not reconnect with the Activity closed");
            awaitPending(context, recoveredFingerprint, "INCOME", 28_543);

            post(bridge, 92183, "OTP giao dịch", "Giao dịch +29.641 VND. TK **7788. Mã GD: " + otpReference);
            bridge.getMethod("scanBankNotifications").invoke(null);
            awaitEventQueue(bridge);
            if (entryCount(context, liveFingerprint) != 1
                    || entryCount(context, recoveredFingerprint) != 1
                    || entryCount(context, expenseFingerprint) != 1
                    || entryCount(context, otpFingerprint) != 0) {
                throw new IllegalStateException("Rescanning duplicated a transaction or imported an OTP");
            }
        } finally {
            try {
                for (int id = 92181; id <= 92184; id++) {
                    cancel.invoke(null, id);
                }
                awaitEventQueue(bridge);
            } finally {
                removeFixtures(context, liveFingerprint, recoveredFingerprint, otpFingerprint, expenseFingerprint);
                var refresh = bridge.getDeclaredMethod("nativeResume");
                refresh.setAccessible(true);
                refresh.invoke(null);
            }
        }
    }

    private void awaitDestroyed(Activity activity) {
        var destroyed = new java.util.concurrent.atomic.AtomicBoolean();
        long deadline = SystemClock.elapsedRealtime() + 12_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            runOnMainSync(() -> destroyed.set(activity.isDestroyed()));
            if (destroyed.get()) {
                return;
            }
            SystemClock.sleep(100);
        }
        throw new IllegalStateException("Test must close the app Activity before posting notifications");
    }

    private void awaitEventQueue(Class<?> bridge) throws Exception {
        waitForIdleSync();
        var queue = bridge.getDeclaredMethod("runEvent", Runnable.class);
        queue.setAccessible(true);
        CountDownLatch drained = new CountDownLatch(1);
        queue.invoke(null, (Runnable) drained::countDown);
        if (!drained.await(12, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Android notification test queue did not drain");
        }
    }

    private static String fingerprint(Context context, String reference) throws Exception {
        // Matches finance::bank_entry for a notification that contains an account and reference.
        String token = context.getPackageName() + "|7788|" + reference.toUpperCase(java.util.Locale.ROOT);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte value : hash) {
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
            hex.append(Character.forDigit(value & 0x0f, 16));
        }
        return hex.toString();
    }

    private static void removeFixtures(Context context, String live, String recovered, String otp, String expense) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                context.getDatabasePath("chi-tieu.db").getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            db.delete("entries", "source = ? AND fingerprint IN (?, ?, ?, ?)",
                    new String[]{"Mô phỏng ngân hàng", live, recovered, otp, expense});
        }
    }

    private static void post(Class<?> bridge, int id, String title, String body) throws Exception {
        boolean posted = (boolean) bridge.getMethod("postNotification",
                String.class, int.class, String.class, String.class)
                .invoke(null, "debug_expense_sample_silent_badge", id, title, body);
        if (!posted) {
            throw new IllegalStateException("Preview POST_NOTIFICATIONS permission has not been granted");
        }
    }

    private static void awaitConnection(Method connected, boolean expected) throws Exception {
        awaitConnection(connected, expected, "Unexpected notification listener connection state");
    }

    private static void awaitConnection(Method connected, boolean expected, String message) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 12_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if ((boolean) connected.invoke(null) == expected) {
                return;
            }
            SystemClock.sleep(150);
        }
        throw new IllegalStateException(message);
    }

    private static void awaitPending(Context context, String fingerprint, String kind, int amount) {
        long deadline = SystemClock.elapsedRealtime() + 12_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (pendingCount(context, fingerprint, kind, amount) == 1) {
                return;
            }
            SystemClock.sleep(150);
        }
        throw new IllegalStateException("Expected exactly one pending " + kind + " entry");
    }

    private void verifyAlertChannels() throws Exception {
        Context context = getTargetContext();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        Class<?> bridge = context.getClassLoader().loadClass("vn.namtran.chitieu.AndroidBridge");
        var post = bridge.getMethod("postNotification",
                String.class, int.class, String.class, String.class);
        String[] channels = {"transaction_review_alerts", "budget_threshold_alerts", "recurring_bill_alerts"};
        try {
            for (int index = 0; index < channels.length; index++) {
                var channel = manager.getNotificationChannel(channels[index]);
                if (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_HIGH
                        || channel.canShowBadge()
                        || !(boolean) post.invoke(null, channels[index], 92200 + index,
                            "Thông báo thử", "Nội dung thử nghiệm")) {
                    throw new IllegalStateException("Could not post alert to " + channels[index]);
                }
            }
            boolean[] seen = new boolean[channels.length];
            long deadline = SystemClock.elapsedRealtime() + 5_000;
            while (SystemClock.elapsedRealtime() < deadline && !(seen[0] && seen[1] && seen[2])) {
                for (var event : manager.getActiveNotifications()) {
                    int index = event.getId() - 92200;
                    if (index >= 0 && index < channels.length
                            && channels[index].equals(event.getNotification().getChannelId())
                            && event.getNotification().contentIntent != null) {
                        seen[index] = true;
                    }
                }
                SystemClock.sleep(80);
            }
            if (!(seen[0] && seen[1] && seen[2])) {
                throw new IllegalStateException("Three separate alerts did not remain available");
            }
        } finally {
            for (int index = 0; index < channels.length; index++) {
                manager.cancel(92200 + index);
            }
        }
    }

    private static long pendingCount(Context context, String fingerprint, String kind, int amount) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                context.getDatabasePath("chi-tieu.db").getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            return DatabaseUtils.longForQuery(db,
                    "SELECT COUNT(*) FROM entries WHERE fingerprint = ? AND type = ? AND pending = 1 AND amount = ?",
                    new String[]{fingerprint, kind, Integer.toString(amount)});
        }
    }

    private static long entryCount(Context context, String fingerprint) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                context.getDatabasePath("chi-tieu.db").getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            return DatabaseUtils.longForQuery(db,
                    "SELECT COUNT(*) FROM entries WHERE fingerprint = ?", new String[]{fingerprint});
        }
    }
}
