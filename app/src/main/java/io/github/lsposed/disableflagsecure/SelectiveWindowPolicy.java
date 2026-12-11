package io.github.lsposed.disableflagsecure;

import android.os.Build;
import android.os.IBinder;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Window ownership must be resolved before changing any secure state. */
final class SelectiveWindowPolicy {
    private final ModuleConfig config;
    private final Method ownerUid, ownerPackage, policyInstance, policyAllowed;
    private final Field attrs, showUser;
    private final Field wmService, sensitivePackages;
    private final Method sensitiveBlocked, windowToken;

    SelectiveWindowPolicy(ClassLoader loader, Class<?> window, ModuleConfig config)
            throws ReflectiveOperationException {
        this.config = config;
        ownerUid = method(window, "getOwningUid");
        ownerPackage = method(window, "getOwningPackage");
        attrs = field(window, "mAttrs");
        showUser = field(window, "mShowUserId");
        Class<?> dpc = loader.loadClass("android.app.admin.DevicePolicyCache");
        policyInstance = method(dpc, "getInstance");
        policyAllowed = method(dpc, "isScreenCaptureAllowed", int.class);
        if (Build.VERSION.SDK_INT >= 35) {
            wmService = field(window, "mWmService");
            sensitivePackages = field(wmService.getType(), "mSensitiveContentPackages");
            Method block;
            Method token = null;
            try {
                block = method(sensitivePackages.getType(), "shouldBlockScreenCaptureForApp",
                        String.class, int.class, IBinder.class);
                token = method(window, "getWindowToken");
            } catch (NoSuchMethodException e) {
                block = method(sensitivePackages.getType(), "shouldBlockScreenCaptureForApp",
                        String.class, int.class);
            }
            sensitiveBlocked = block;
            windowToken = token;
        } else {
            wmService = null;
            sensitivePackages = null;
            sensitiveBlocked = null;
            windowToken = null;
        }
    }

    boolean mayClearFlag(Object window) {
        try {
            int uid = (Integer) ownerUid.invoke(window);
            String pkg = (String) ownerPackage.invoke(window);
            if (!config.allows(uid, pkg) || showUser.getInt(window) != 0) return false;
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) attrs.get(window);
            if (lp == null || (lp.flags & WindowManager.LayoutParams.FLAG_SECURE) == 0) return false;
            // Do not change privileged/system overlays.
            if (!((lp.type >= 1 && lp.type <= 99) || (lp.type >= 1000 && lp.type <= 1999))) return false;
            if (!Boolean.TRUE.equals(policyAllowed.invoke(policyInstance.invoke(null), 0))) return false;
            if (sensitiveBlocked != null) {
                Object sensitive = sensitivePackages.get(wmService.get(window));
                Object blocked;
                if (windowToken != null) {
                    Object token = windowToken.invoke(window);
                    if (token == null) return false;
                    blocked = sensitiveBlocked.invoke(sensitive, pkg, uid, token);
                } else {
                    blocked = sensitiveBlocked.invoke(sensitive, pkg, uid);
                }
                if (!Boolean.FALSE.equals(blocked)) return false;
            }
            return true;
        } catch (Throwable ignored) {
            // Unknown ownership or unsupported OEM internals: retain original protection.
            return false;
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... args)
            throws NoSuchMethodException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, args);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(name);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }
}
