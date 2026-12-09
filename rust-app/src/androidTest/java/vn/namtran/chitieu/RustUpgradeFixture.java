package vn.namtran.chitieu;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.file.Files;

final class RustUpgradeFixture {
    private static final String ID = "qa-upgrade-preview-6a4f6172";
    private static final long TIME = 1796317200000L;
    private static final long AMOUNT = 135790L;
    private static final String TAGS = "[\"qa-upgrade\"]";
    private static final String ALLOCATIONS = "[{\"amount\":35790,\"category\":\"Đi lại\"},"
            + "{\"amount\":100000,\"category\":\"Ăn uống\"}]";

    private RustUpgradeFixture() {}

    static void run(Instrumentation runner, String phase) throws Exception {
        if (!"prepare".equals(phase) && !"verify".equals(phase) && !"cleanup".equals(phase)) {
            throw new IllegalArgumentException("Unknown upgrade phase");
        }
        Context context = runner.getTargetContext();
        if (!"vn.namtran.chitieu.preview".equals(context.getPackageName())) {
            throw new IllegalStateException("Upgrade fixture requires the Preview app");
        }
        runner.startActivitySync(new Intent(Intent.ACTION_MAIN)
                .setClassName(context.getPackageName(), "vn.namtran.chitieu.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        File file = context.getDatabasePath("chi-tieu.db");
        File backup = new File(context.getFilesDir(), "qa-rust-upgrade-backup.json");
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        while (!file.isFile() && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(100);
        }
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                file.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            if ("prepare".equals(phase)) {
                db.execSQL("INSERT OR ABORT INTO entries"
                        + "(id, amount, type, at, category, tags, note, source, pending, fingerprint, allocations)"
                        + " VALUES (?, ?, 'EXPENSE', ?, 'Ăn uống', ?, 'Kiểm thử nâng cấp', 'Sao lưu mẫu', 0, ?, ?)",
                        new Object[]{ID, AMOUNT, TIME, TAGS, ID, ALLOCATIONS});
                try {
                    Files.write(backup.toPath(), portableBackup().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                } catch (Exception failure) {
                    remove(db, backup);
                    throw failure;
                }
            } else if ("verify".equals(phase)) {
                try {
                    String saved = new String(Files.readAllBytes(backup.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                    if (!portableBackup().toString().equals(saved)) {
                        throw new IllegalStateException("Portable backup changed during upgrade");
                    }
                    try (Cursor row = db.rawQuery(
                            "SELECT amount, at, pending, tags, allocations FROM entries WHERE id = ? AND fingerprint = ?",
                            new String[]{ID, ID})) {
                        if (!row.moveToFirst() || row.getLong(0) != AMOUNT || row.getLong(1) != TIME
                                || row.getInt(2) != 0 || !TAGS.equals(row.getString(3))
                                || !ALLOCATIONS.equals(row.getString(4))) {
                            throw new IllegalStateException("Ledger fields changed during upgrade");
                        }
                    }
                } finally {
                    remove(db, backup);
                }
            } else {
                remove(db, backup);
            }
        }
    }

    private static JSONObject portableBackup() throws Exception {
        JSONObject entry = new JSONObject()
                .put("id", ID).put("amount", AMOUNT).put("type", "EXPENSE")
                .put("at", TIME).put("category", "Ăn uống").put("tags", new JSONArray(TAGS))
                .put("note", "Kiểm thử nâng cấp").put("source", "Sao lưu mẫu")
                .put("pending", false).put("fingerprint", ID)
                .put("allocations", new JSONArray(ALLOCATIONS));
        return new JSONObject().put("format", "quan-ly-chi-tieu").put("version", 2)
                .put("entries", new JSONArray().put(entry)).put("labels", new JSONArray())
                .put("assets", new JSONObject().put("bank", 0).put("cash", 0))
                .put("budgets", new JSONArray()).put("bills", new JSONArray())
                .put("rules", new JSONArray()).put("goals", new JSONArray());
    }

    private static void remove(SQLiteDatabase db, File backup) throws Exception {
        db.delete("entries", "id = ? AND fingerprint = ?", new String[]{ID, ID});
        Files.deleteIfExists(backup.toPath());
    }
}
