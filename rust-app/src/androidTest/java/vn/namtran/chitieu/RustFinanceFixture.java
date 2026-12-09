package vn.namtran.chitieu;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

final class RustFinanceFixture {
    private static final String MATCH = "qa-finance-0215-match";
    private static final String HIDDEN = "qa-finance-0215-hidden";
    private static final String BILL = "qa-finance-0215-bill";
    private static final String DAY = "2020-02-29";
    private static final String OCCURRENCE = "bill:" + BILL + ":" + DAY;
    private static final String NEXT_DAY = "2099-01-31";

    private RustFinanceFixture() {}

    static void run(Instrumentation runner, String phase) {
        Context context = runner.getTargetContext();
        if (!"vn.namtran.chitieu.preview".equals(context.getPackageName())) {
            throw new IllegalStateException("Finance fixture requires the Preview app");
        }
        runner.startActivitySync(new Intent(Intent.ACTION_MAIN)
                .setClassName(context.getPackageName(), "vn.namtran.chitieu.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                context.getDatabasePath("chi-tieu.db").getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            db.beginTransaction();
            try {
                if ("prepare".equals(phase)) {
                    entry(db, MATCH, "QA215MATCH", "INCOME", "Mô phỏng ngân hàng", 1796317200000L);
                    entry(db, HIDDEN, "QA215HIDDEN", "INCOME", "Mô phỏng ngân hàng", 1796317200000L);
                    db.execSQL("INSERT INTO recurring_bills (id, name, amount, category, cadence, nextDate, anchorDay)"
                            + " VALUES (?, 'QA215BILL', 19000, 'Khác', 'MONTHLY', ?, 31)", new Object[]{BILL, NEXT_DAY});
                    entry(db, OCCURRENCE, "QA215BILL", "EXPENSE", "Định kỳ", 1582909200000L);
                } else if ("verify".equals(phase)) {
                    if (pending(db, MATCH) != 0 || pending(db, HIDDEN) != 1 || pending(db, OCCURRENCE) != 0) {
                        throw new IllegalStateException("Expected visible confirmation, hidden draft and exact paid bill");
                    }
                    String next = DatabaseUtils.stringForQuery(db,
                            "SELECT nextDate FROM recurring_bills WHERE id = ?", new String[]{BILL});
                    long created = DatabaseUtils.longForQuery(db,
                            "SELECT COUNT(*) FROM entries WHERE id LIKE ?", new String[]{"bill:" + BILL + ":%"});
                    if (!NEXT_DAY.equals(next) || created != 1) {
                        throw new IllegalStateException("Payment changed the schedule or created a future occurrence");
                    }
                    cleanup(db);
                } else if ("cleanup".equals(phase)) {
                    cleanup(db);
                } else {
                    throw new IllegalArgumentException("Unknown finance phase");
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    private static void entry(SQLiteDatabase db, String id, String note, String kind, String source, long at) {
        db.execSQL("INSERT INTO entries (id, amount, type, at, category, tags, note, source, pending, fingerprint, allocations)"
                + " VALUES (?, 19000, ?, ?, 'Khác', '[]', ?, ?, 1, ?, '[]')",
                new Object[]{id, kind, at, note, source, id});
    }

    private static long pending(SQLiteDatabase db, String id) {
        return DatabaseUtils.longForQuery(db, "SELECT pending FROM entries WHERE id = ? AND fingerprint = ?",
                new String[]{id, id});
    }

    private static void cleanup(SQLiteDatabase db) {
        for (String id : new String[]{MATCH, HIDDEN, OCCURRENCE}) {
            db.delete("entries", "id = ? AND fingerprint = ?", new String[]{id, id});
        }
        db.delete("recurring_bills", "id = ? AND name = ?", new String[]{BILL, "QA215BILL"});
    }
}
