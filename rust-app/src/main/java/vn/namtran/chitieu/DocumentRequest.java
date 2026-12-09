package vn.namtran.chitieu;

import android.content.Context;
import android.os.Bundle;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

final class DocumentRequest {
    private static final String STATE_KEY = "expense.document_request";
    private static final String PREFIX = "export-";
    private static final String SUFFIX = ".tmp";

    final int request;
    private final String exportName;

    DocumentRequest(int request) {
        this(request, null);
    }

    private DocumentRequest(int request, String exportName) {
        this.request = request;
        this.exportName = exportName;
    }

    static DocumentRequest stageExport(Context context, int request, byte[] contents)
            throws IOException {
        File directory = directory(context);
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Không thể tạo vùng lưu tạm cho tệp xuất.");
        }
        File file = File.createTempFile(PREFIX, SUFFIX, directory);
        boolean staged = false;
        try {
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(contents);
                output.getFD().sync();
            }
            staged = true;
            return new DocumentRequest(request, file.getName());
        } finally {
            if (!staged) {
                file.delete();
            }
        }
    }

    void save(Bundle outState) {
        Bundle state = new Bundle();
        state.putInt("request", request);
        state.putString("export", exportName);
        outState.putBundle(STATE_KEY, state);
    }

    static DocumentRequest restore(Bundle savedState) {
        if (savedState == null) {
            return null;
        }
        Bundle state = savedState.getBundle(STATE_KEY);
        if (state == null) {
            return null;
        }
        int request = state.getInt("request");
        String export = state.getString("export");
        if (request <= 0 || (export != null && !isExportName(export))) {
            return null;
        }
        return new DocumentRequest(request, export);
    }

    boolean isExport() {
        return exportName != null;
    }

    File exportFile(Context context) {
        return isExport() ? new File(directory(context), exportName) : null;
    }

    void discard(Context context) {
        if (isExport()) {
            exportFile(context).delete();
        }
    }

    static void discardOrphans(Context context, DocumentRequest retained) {
        File[] files = directory(context).listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            String name = file.getName();
            if (isExportName(name) && (retained == null || !name.equals(retained.exportName))) {
                file.delete();
            }
        }
    }

    private static File directory(Context context) {
        return new File(context.getNoBackupFilesDir(), "document-exports");
    }

    private static boolean isExportName(String name) {
        return name.startsWith(PREFIX) && name.endsWith(SUFFIX) && new File(name).getName().equals(name);
    }
}
