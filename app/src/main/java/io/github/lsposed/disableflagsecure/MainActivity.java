package io.github.lsposed.disableflagsecure;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.view.WindowInsets;
import android.view.Gravity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.*;
import io.github.libxposed.service.XposedService;

public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> selected = new HashSet<>();
    private final List<App> apps = new ArrayList<>();
    private final List<App> visible = new ArrayList<>();
    private TextView status, count;
    private RadioGroup modes;
    private EditText search;
    private Button save;
    private AppAdapter adapter;
    private XposedService connected;
    private SharedPreferences prefs;
    private ModuleConfig.Mode savedMode = ModuleConfig.Mode.DISABLED;
    private boolean globalTransitionPending;
    private final LruCache<String, Drawable> icons = new LruCache<>(64);
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            XposedService service = ((ModuleApplication) getApplication()).service();
            if (service != connected || (service != null && prefs == null)) connect(service);
            handler.postDelayed(this, 1500);
        }
    };

    private record App(String label, String pkg, int uid) {
        String key() { return ModuleConfig.key(uid, pkg); }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        layout.setPadding(p, p, p, p);
        setContentView(layout);
        layout.setOnApplyWindowInsetsListener((v, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var ime = insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(p + bars.left, p + bars.top, p + bars.right, p + Math.max(bars.bottom, ime.bottom));
            return insets;
        });
        layout.requestApplyInsets();
        TextView title = new TextView(this);
        title.setText("DisableFlagSecure");
        title.setTextSize(26);
        layout.addView(title);
        status = new TextView(this);
        status.setPadding(0, dp(8), 0, dp(8));
        layout.addView(status);
        modes = new RadioGroup(this);
        addMode("Disabled", 100);
        addMode("Selected apps only", 101);
        addMode("All apps (original behavior)", 102);
        modes.check(100);
        layout.addView(modes);
        TextView note = new TextView(this);
        note.setText("Selected apps are shown first. Save to update the allowlist without rebooting. If an existing window does not refresh, force-stop and reopen that app. Switching to or from All apps requires a reboot.");
        note.setPadding(0, dp(8), 0, dp(8));
        layout.addView(note);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search application or package");
        layout.addView(search);
        count = new TextView(this);
        layout.addView(count);
        ListView list = new ListView(this);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        save = new Button(this);
        save.setText("Save configuration");
        save.setOnClickListener(v -> {
            if (mode() == ModuleConfig.Mode.GLOBAL && savedMode != ModuleConfig.Mode.GLOBAL) {
                new AlertDialog.Builder(this).setTitle("Enable global mode?")
                    .setMessage("The original module disables capture protections system-wide, including unselected apps. Disable the original module if installed separately. Reboot after saving.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Save global mode", (d, w) -> persist()).show();
            } else persist();
        });
        layout.addView(save);
        modes.setOnCheckedChangeListener((g, id) -> updateControls());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter(); }
            @Override public void afterTextChanged(Editable e) {}
        });
        loadApps();
        filter();
        connect(((ModuleApplication) getApplication()).service());
    }

    private void addMode(String title, int id) {
        RadioButton button = new RadioButton(this);
        button.setId(id);
        button.setText(title);
        modes.addView(button);
    }

    private ModuleConfig.Mode mode() {
        return switch (modes.getCheckedRadioButtonId()) {
            case 101 -> ModuleConfig.Mode.SELECTIVE;
            case 102 -> ModuleConfig.Mode.GLOBAL;
            default -> ModuleConfig.Mode.DISABLED;
        };
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            if (info.uid < 10000 || info.uid > 19999 || info.packageName.equals(getPackageName())) continue;
            String label = info.loadLabel(pm).toString();
            apps.add(new App(label, info.packageName, info.uid));
        }
        apps.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER).thenComparing(App::pkg));
    }

    private void connect(XposedService service) {
        connected = service;
        prefs = null;
        if (service == null) {
            status.setText("LSPosed service not connected. Enable this module in LSPosed.");
        } else {
            try {
                SharedPreferences remote = service.getRemotePreferences(ModuleConfig.GROUP);
                ModuleConfig cfg = ModuleConfig.read(remote);
                savedMode = cfg.mode;
                globalTransitionPending = getPreferences(MODE_PRIVATE).getInt("pending_global_boot", -1) == bootCount();
                selected.clear();
                selected.addAll(cfg.apps);
                modes.check(switch (cfg.mode) {
                    case DISABLED -> 100;
                    case SELECTIVE -> 101;
                    case GLOBAL -> 102;
                });
                prefs = remote;
                status.setText("LSPosed service connected. Showing saved configuration, not live hook status.");
            } catch (RuntimeException e) {
                status.setText("Cannot read LSPosed configuration. Changes disabled.");
            }
        }
        updateControls();
        filter();
    }

    private void persist() {
        if (prefs == null || connected == null) return;
        try {
            Set<String> installed = new HashSet<>();
            for (App app : apps) if (selected.contains(app.key())) installed.add(app.key());
            boolean needsReboot = rebootRequired();
            boolean ok = prefs.edit().putString(ModuleConfig.MODE, mode().name())
                    .putStringSet(ModuleConfig.APPS, installed).commit();
            if (ok) {
                if (needsReboot) {
                    globalTransitionPending = true;
                    getPreferences(MODE_PRIVATE).edit().putInt("pending_global_boot", bootCount()).apply();
                }
                savedMode = mode();
                status.setText(needsReboot ? "Saved. Reboot required for global mode transition."
                        : "Saved. Allowlist updated; reopen affected apps if needed. Verify protection after deselecting.");
                updateControls();
            } else {
                status.setText("Save failed; do not assume changes were applied.");
            }
        } catch (RuntimeException e) {
            status.setText("Save failed; reconnect to LSPosed.");
        }
    }

    private int bootCount() {
        return android.provider.Settings.Global.getInt(getContentResolver(), "boot_count", -2);
    }

    private boolean rebootRequired() {
        return globalTransitionPending || (savedMode != mode()
                && (savedMode == ModuleConfig.Mode.GLOBAL || mode() == ModuleConfig.Mode.GLOBAL));
    }

    private void updateControls() {
        if (save == null) return;
        boolean ready = prefs != null;
        save.setText(rebootRequired() ? "Save configuration (reboot required)" : "Save configuration");
        save.setEnabled(ready);
        for (int i = 0; i < modes.getChildCount(); i++) modes.getChildAt(i).setEnabled(ready);
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void filter() {
        if (adapter == null || search == null) return;
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        visible.clear();
        int installedSelected = 0;
        for (App app : apps) {
            if (selected.contains(app.key())) installedSelected++;
            if ((app.label + " " + app.pkg).toLowerCase(Locale.ROOT).contains(query)) visible.add(app);
        }
        visible.sort(Comparator.comparing((App a) -> !selected.contains(a.key()))
                .thenComparing(App::label, String.CASE_INSENSITIVE_ORDER).thenComparing(App::pkg));
        count.setText(installedSelected + " selected • " + visible.size() + " shown (primary user)");
        adapter.notifyDataSetChanged();
    }

    @Override protected void onStart() { super.onStart(); handler.post(refresh); }
    @Override protected void onStop() { handler.removeCallbacks(refresh); super.onStop(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return visible.size(); }
        @Override public Object getItem(int pos) { return visible.get(pos); }
        @Override public long getItemId(int pos) { return pos; }
        @Override public View getView(int pos, View convert, ViewGroup parent) {
            App app = visible.get(pos);
            LinearLayout row;
            ImageView icon;
            CheckBox box;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                icon = (ImageView) row.getChildAt(0);
                box = (CheckBox) row.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(8), dp(6), dp(8), dp(6));
                icon = new ImageView(MainActivity.this);
                row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
                box = new CheckBox(MainActivity.this);
                box.setPadding(dp(12), dp(6), 0, dp(6));
                row.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
            }
            Drawable drawable = icons.get(app.pkg);
            if (drawable == null) {
                try { drawable = getPackageManager().getApplicationIcon(app.pkg); }
                catch (PackageManager.NameNotFoundException e) { drawable = getPackageManager().getDefaultActivityIcon(); }
                icons.put(app.pkg, drawable);
            }
            icon.setImageDrawable(drawable);
            box.setOnCheckedChangeListener(null);
            box.setText(app.label + "\n" + app.pkg);
            box.setChecked(selected.contains(app.key()));
            box.setEnabled(prefs != null && mode() == ModuleConfig.Mode.SELECTIVE);
            box.setOnCheckedChangeListener((b, checked) -> {
                if (checked) selected.add(app.key()); else selected.remove(app.key());
                filter();
            });
            return row;
        }
    }
}
