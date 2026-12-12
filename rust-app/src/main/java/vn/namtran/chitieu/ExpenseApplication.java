package vn.namtran.chitieu;

import android.app.Application;

public final class ExpenseApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        AndroidBridge.initialize(this);
    }
}
