package vn.namtran.chitieu;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.os.Parcel;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

final class DocumentRequestTest {
    private DocumentRequestTest() {}

    static void verify(Context context) throws IOException {
        File privateDir = Files.createTempDirectory(context.getCacheDir().toPath(),
                "document-request-").toFile();
        Context isolatedContext = new ContextWrapper(context) {
            @Override
            public File getNoBackupFilesDir() {
                return privateDir;
            }
        };
        byte[] data = new byte[2 * 1024 * 1024];
        Arrays.fill(data, (byte) 91);
        try {
            DocumentRequest importRequest = roundTrip(new DocumentRequest(1));
            if (importRequest == null || importRequest.request != 1 || importRequest.isExport()) {
                throw new IllegalStateException("Import lost its operation ID");
            }

            DocumentRequest export = DocumentRequest.stageExport(isolatedContext, 3, data);
            DocumentRequest orphan = DocumentRequest.stageExport(isolatedContext, 4, data);
            DocumentRequest restored = roundTrip(export);
            if (restored == null || restored.request != 3 || !restored.isExport()) {
                throw new IllegalStateException("Export lost its operation ID or staged path");
            }
            DocumentRequest.discardOrphans(isolatedContext, restored);
            if (orphan.exportFile(isolatedContext).exists()
                    || !Arrays.equals(data, Files.readAllBytes(restored.exportFile(isolatedContext).toPath()))) {
                throw new IllegalStateException("Cleanup removed active bytes or kept an abandoned export");
            }
            restored.discard(isolatedContext);
            if (restored.exportFile(isolatedContext).exists() || DocumentRequest.restore(null) != null) {
                throw new IllegalStateException("Completed requests must remove staged bytes");
            }
        } finally {
            DocumentRequest.discardOrphans(isolatedContext, null);
            new File(privateDir, "document-exports").delete();
            privateDir.delete();
        }
    }

    private static DocumentRequest roundTrip(DocumentRequest operation) {
        Bundle state = new Bundle();
        operation.save(state);
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(state);
            if (parcel.dataSize() > 1024) {
                throw new IllegalStateException("Picker state must contain only metadata");
            }
            parcel.setDataPosition(0);
            return DocumentRequest.restore(parcel.readBundle(DocumentRequestTest.class.getClassLoader()));
        } finally {
            parcel.recycle();
        }
    }
}
