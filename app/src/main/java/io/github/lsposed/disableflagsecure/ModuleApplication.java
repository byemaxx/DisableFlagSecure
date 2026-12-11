package io.github.lsposed.disableflagsecure;

import android.app.Application;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class ModuleApplication extends Application {
    private volatile XposedService service;

    @Override public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public synchronized void onServiceBind(XposedService value) {
                service = value;
            }
            @Override public synchronized void onServiceDied(XposedService value) {
                if (service == value) service = null;
            }
        });
    }

    XposedService service() { return service; }
}
