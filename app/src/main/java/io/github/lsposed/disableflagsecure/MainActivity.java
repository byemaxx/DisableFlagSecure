package io.github.lsposed.disableflagsecure;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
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
        note.setText("Save, then reboot the device to apply changes. Until reboot, the previous mode may remain active. Selected mode preserves system capture checks and does not suppress screenshot or recording detection.");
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
        save.setText("Save configuration (reboot required)");
        save.setOnClickListener(v -> {
            if (mode() == ModuleConfig.Mode.GLOBAL) {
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
            boolean ok = prefs.edit().putString(ModuleConfig.MODE, mode().name())
                    .putStringSet(ModuleConfig.APPS, installed).commit();
            status.setText(ok ? "Saved. Reboot required." : "Save failed; do not assume changes were applied.");
        } catch (RuntimeException e) {
            status.setText("Save failed; reconnect to LSPosed.");
        }
    }

    private void updateControls() {
        if (save == null) return;
        boolean ready = prefs != null;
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
            CheckBox box = convert instanceof CheckBox ? (CheckBox) convert : new CheckBox(MainActivity.this);
            box.setOnCheckedChangeListener(null);
            box.setText(app.label + "\n" + app.pkg);
            box.setPadding(dp(8), dp(8), dp(8), dp(8));
            box.setChecked(selected.contains(app.key()));
            box.setEnabled(prefs != null && mode() == ModuleConfig.Mode.SELECTIVE);
            box.setOnCheckedChangeListener((b, checked) -> {
                if (checked) selected.add(app.key()); else selected.remove(app.key());
                int n = 0;
                for (App a : apps) if (selected.contains(a.key())) n++;
                count.setText(n + " selected • " + visible.size() + " shown (primary user)");
            });
            return box;
        }
    }
}
