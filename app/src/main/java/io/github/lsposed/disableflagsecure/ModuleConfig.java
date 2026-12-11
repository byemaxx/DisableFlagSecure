package io.github.lsposed.disableflagsecure;

import android.content.SharedPreferences;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class ModuleConfig {
    static final String GROUP = "capture_policy";
    static final String MODE = "mode";
    static final String APPS = "apps";
    enum Mode { DISABLED, SELECTIVE, GLOBAL }
    final Mode mode;
    final Set<String> apps;

    ModuleConfig(Mode mode, Set<String> apps) {
        this.mode = mode;
        this.apps = Collections.unmodifiableSet(new HashSet<>(apps));
    }

    static ModuleConfig disabled() {
        return new ModuleConfig(Mode.DISABLED, Collections.emptySet());
    }

    static ModuleConfig read(SharedPreferences prefs) {
        Map<String, ?> values = prefs.getAll();
        Object modeValue = values.get(MODE);
        if (!(modeValue instanceof String)) return disabled();
        Mode mode = Mode.valueOf((String) modeValue);
        Set<String> apps = new HashSet<>();
        Object value = values.get(APPS);
        if (value instanceof Set<?>) {
            for (Object entry : (Set<?>) value) {
                if (entry instanceof String) apps.add((String) entry);
            }
        }
        return new ModuleConfig(mode, apps);
    }

    static String key(int uid, String packageName) {
        return uid + ":" + packageName;
    }

    boolean allows(int uid, String packageName) {
        // Only primary-user application UIDs, never system or work-profile UIDs.
        return mode == Mode.SELECTIVE && uid >= 10000 && uid <= 19999
                && packageName != null && apps.contains(key(uid, packageName));
    }
}
