package com.androidfrg4.androcarpe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.AdapterView;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class HomeActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<AppInfo> apps = new ArrayList<>();

    private PackageManager pm;
    private SharedPreferences prefs;
    private AppAdapter adapter;
    private TextView clockView;
    private TextView dateView;
    private TextView batteryView;
    private LinearLayout dock;

    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault());

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 1000L);
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBattery(intent);
        }
    };

    private final BroadcastReceiver appsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            loadApps();
            renderDock();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Context app = this;
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable throwable) {
                ErrorActivity.stack = android.util.Log.getStackTraceString(throwable);
                Intent intent = new Intent(app, ErrorActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                app.startActivity(intent);
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });

        setContentView(R.layout.activity_home);

        pm = getPackageManager();
        prefs = getSharedPreferences("dock", MODE_PRIVATE);

        clockView = findViewById(R.id.clock);
        dateView = findViewById(R.id.date);
        batteryView = findViewById(R.id.battery);
        GridView grid = findViewById(R.id.grid);
        dock = findViewById(R.id.dock);

        adapter = new AppAdapter(this, apps);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                launch(apps.get(position));
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                showAppMenu(apps.get(position));
                return true;
            }
        });

        IntentFilter batteryFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(batteryReceiver, batteryFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(batteryReceiver, batteryFilter);
        }

        IntentFilter appsFilter = new IntentFilter();
        appsFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        appsFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        appsFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        appsFilter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(appsReceiver, appsFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(appsReceiver, appsFilter);
        }

        Intent sticky = registerReceiver(null, batteryFilter);
        if (sticky != null) {
            updateBattery(sticky);
        }

        loadApps();
        renderDock();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadApps();
        renderDock();
        updateClock();
        handler.postDelayed(clockTick, 1000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTick);
    }

    @Override
    public void onBackPressed() {
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private void updateClock() {
        Date now = new Date();
        clockView.setText(clockFormat.format(now));
        String d = dateFormat.format(now);
        dateView.setText(d.substring(0, 1).toUpperCase(Locale.getDefault()) + d.substring(1));
    }

    private void updateBattery(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level >= 0 && scale > 0) {
            batteryView.setText(getString(R.string.battery, (level * 100) / scale));
        }
    }

    private void loadApps() {
        apps.clear();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        for (ResolveInfo ri : list) {
            if (getPackageName().equals(ri.activityInfo.packageName)) {
                continue;
            }
            apps.add(new AppInfo(
                    ri.loadLabel(pm).toString(),
                    ri.activityInfo.packageName,
                    ri,
                    ri.loadIcon(pm)));
        }
        Collections.sort(apps, new Comparator<AppInfo>() {
            @Override
            public int compare(AppInfo a, AppInfo b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        adapter.notifyDataSetChanged();
    }

    private void launch(AppInfo app) {
        Intent intent = pm.getLaunchIntentForPackage(app.packageName);
        if (intent == null) {
            intent = new Intent(Intent.ACTION_MAIN);
            intent.setComponent(new ComponentName(
                    app.resolve.activityInfo.packageName,
                    app.resolve.activityInfo.name));
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        startActivity(intent);
    }

    private void showAppMenu(final AppInfo app) {
        boolean pinned = getPins().contains(app.packageName);
        String[] options;
        if (pinned) {
            options = new String[]{
                    getString(R.string.unpin),
                    getString(R.string.app_info),
                    getString(R.string.cancel)
            };
        } else {
            options = new String[]{
                    getString(R.string.pin),
                    getString(R.string.app_info),
                    getString(R.string.cancel)
            };
        }
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setItems(options, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (which == 0) {
                            togglePin(app.packageName);
                        } else if (which == 1) {
                            openAppInfo(app.packageName);
                        }
                    }
                })
                .show();
    }

    private Set<String> getPins() {
        return new HashSet<>(prefs.getStringSet("pins", new HashSet<String>()));
    }

    private void togglePin(String packageName) {
        Set<String> pins = getPins();
        if (pins.contains(packageName)) {
            pins.remove(packageName);
        } else {
            pins.add(packageName);
        }
        prefs.edit().putStringSet("pins", pins).apply();
        renderDock();
    }

    private void openAppInfo(String packageName) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", packageName, null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    private void renderDock() {
        dock.removeAllViews();
        Set<String> pins = getPins();
        List<AppInfo> pinnedApps = new ArrayList<>();
        for (AppInfo app : apps) {
            if (pins.contains(app.packageName)) {
                pinnedApps.add(app);
            }
        }
        if (pinnedApps.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText(R.string.dock_hint);
            hint.setTextColor(0xFF9AA3AB);
            hint.setTextSize(13f);
            int pad = dp(12);
            hint.setPadding(pad, pad, pad, pad);
            dock.addView(hint);
            return;
        }
        int size = dp(54);
        int margin = dp(10);
        for (final AppInfo app : pinnedApps) {
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(app.icon);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(margin, 0, margin, 0);
            icon.setLayoutParams(lp);
            icon.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launch(app);
                }
            });
            icon.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    togglePin(app.packageName);
                    return true;
                }
            });
            dock.addView(icon);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
