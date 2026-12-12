package vn.namtran.chitieu;

import android.app.NativeActivity;
import android.content.Intent;
import android.os.Bundle;

public final class MainActivity extends NativeActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AndroidBridge.attach(this, savedInstanceState);
        AndroidBridge.captureLaunchAction(getIntent());
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        AndroidBridge.saveDocumentState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        BankNotificationListener.recoverNotifications(this);
        AndroidBridge.nativeResume();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        AndroidBridge.captureLaunchAction(intent);
        AndroidBridge.nativeResume();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        AndroidBridge.documentResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == AndroidBridge.NOTIFICATION_PERMISSION_REQUEST) {
            AndroidBridge.nativeResume();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!AndroidBridge.nativeBack()) {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        AndroidBridge.detach(this);
        super.onDestroy();
    }
}
