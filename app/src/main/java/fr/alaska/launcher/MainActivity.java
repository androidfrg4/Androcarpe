package fr.alaska.launcher;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.GridView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Écran principal : voiture 3D, grille d'applications, navigation, à propos.
 */
public class MainActivity extends LauncherSettings {

    private WebView carView;
    private boolean carReady;
    private WebView navView;
    private boolean navReady;
    private AppsAdapter appsAdapter;
    private final List<AppInfo> apps = new ArrayList<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void initMain() {
        setupCar();
        setupNavMap();
        setupApps();
        setupNavigation();
        setupAbout();

        onCarColorChanged = new Runnable() {
            @Override
            public void run() {
                applyCarSettings();
            }
        };
    }

    /** Voiture 3D : WebView local, aucune ressource réseau. */
    @SuppressLint("SetJavaScriptEnabled")
    private void setupCar() {
        carView = findViewById(R.id.car_view);
        WebSettings settings = carView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        carView.setBackgroundColor(0x00000000);
        carView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                carReady = true;
                applyCarSettings();
            }
        });
        carView.addJavascriptInterface(new CarBridge(), "Alaska");
        carView.loadUrl(ClientConfig.MODELE_3D + "?q=" + quality());
    }

    /** Pont Java ↔ page 3D (réservé aux appels de la page locale). */
    private class CarBridge {
        @JavascriptInterface
        public void ready() {
            log("Voiture 3D prête");
            carReady = true;
            main.post(new Runnable() {
                @Override
                public void run() {
                    applyCarSettings();
                }
            });
        }
    }

    /** Envoie couleur et qualité à la page 3D (appelé sur le thread principal). */
    private void applyCarSettings() {
        if (carView == null || !carReady) {
            return;
        }
        carView.evaluateJavascript(
                "setColor('" + carColor() + "');setQuality('" + quality() + "');", null);
    }

    /** Carte satellite : tuiles Esri World Imagery, position GPS réelle, itinéraire OSRM. */
    @SuppressLint("SetJavaScriptEnabled")
    private void setupNavMap() {
        navView = findViewById(R.id.nav_view);
        WebSettings settings = navView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        navView.setBackgroundColor(0xFF0B0D10);
        navView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                navReady = true;
            }
        });
        navView.addJavascriptInterface(new NavBridge(), "AlaskaNav");
        navView.loadUrl("file:///android_asset/nav.html");
        onLocationHook = new Runnable() {
            @Override
            public void run() {
                pushLocationToMap();
            }
        };
    }

    /** Envoie la dernière position GPS connue à la carte (thread principal). */
    private void pushLocationToMap() {
        if (navView == null || !navReady) {
            return;
        }
        float lat = prefs.getFloat("wx_lat", 0f);
        float lon = prefs.getFloat("wx_lon", 0f);
        if (lat == 0f && lon == 0f) {
            return;
        }
        String kmh = gpsSpeed.getText().toString();
        navView.evaluateJavascript(
                "updateGps(" + lat + "," + lon + ",'" + kmh.replace("'", "") + "');", null);
    }

    /** Pont Java ↔ carte (réservé aux appels de la page locale). */
    private class NavBridge {
        @JavascriptInterface
        public void ready() {
            log("Carte satellite prête");
            navReady = true;
            main.post(new Runnable() {
                @Override
                public void run() {
                    pushLocationToMap();
                }
            });
        }
    }

    /** Grille des applications installées. */
    private void setupApps() {
        GridView grid = findViewById(R.id.grid);
        appsAdapter = new AppsAdapter(this, apps);
        grid.setAdapter(appsAdapter);
        grid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                launch(apps.get(position).packageName);
            }
        });
        grid.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                openAppInfo(apps.get(position).packageName);
                return true;
            }
        });
        loadApps();
    }

    private void loadApps() {
        apps.clear();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = getPackageManager().queryIntentActivities(mainIntent, 0);
        for (ResolveInfo info : list) {
            if (ClientConfig.PACKAGE_NAME.equals(info.activityInfo.packageName)) {
                continue;
            }
            apps.add(AppInfo.from(info, getPackageManager()));
        }
        Collections.sort(apps, new Comparator<AppInfo>() {
            @Override
            public int compare(AppInfo a, AppInfo b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        appsAdapter.notifyDataSetChanged();
    }

    private void launch(String packageName) {
        Intent intent = getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) {
            Toast.makeText(this, R.string.app_not_launchable, Toast.LENGTH_SHORT).show();
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        startActivity(intent);
    }

    private void openAppInfo(String packageName) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", packageName, null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    /** Navigation : lance l'application GPS choisie, ou la détecte automatiquement. */
    private void setupNavigation() {
        findViewById(R.id.btn_nav).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String gps = prefs.getString("gps_pkg", "");
                if (gps != null && !gps.isEmpty() && isInstalled(gps)) {
                    launch(gps);
                    return;
                }
                String detected = detectNavigationApp();
                if (detected != null) {
                    prefs.edit().putString("gps_pkg", detected).apply();
                    launch(detected);
                } else {
                    Toast.makeText(MainActivity.this, R.string.nav_none, Toast.LENGTH_LONG).show();
                    flipper.setDisplayedChild(PAGE_SETTINGS);
                }
            }
        });
    }

    private boolean isInstalled(String packageName) {
        try {
            getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Cherche une application de navigation connue parmi les apps installées. */
    private String detectNavigationApp() {
        String[] known = {
                "com.google.android.apps.maps",
                "com.waze",
                "net.osmand.plus",
                "net.osmand",
                "com.sygic.aura",
                "ru.yandex.yandexnavi",
                "com.here.app.maps",
                "fr.alaska.nav"
        };
        for (String candidate : known) {
            if (isInstalled(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** Page « À propos » : version, matériel, crédits. */
    private void setupAbout() {
        TextView about = findViewById(R.id.about_text);
        about.setText(getString(
                R.string.about_text,
                ClientConfig.APP_NAME,
                ClientConfig.VERSION,
                ClientConfig.VEHICULE,
                ClientConfig.AUTORADIO,
                android.os.Build.VERSION.RELEASE));
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadApps();
        if (carView != null) {
            carView.onResume();
            if (carReady) {
                carView.evaluateJavascript("resume3d();", null);
            }
        }
        if (navView != null) {
            navView.onResume();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (carView != null) {
            if (carReady) {
                carView.evaluateJavascript("pause3d();", null);
            }
            carView.onPause();
        }
        if (navView != null) {
            navView.onPause();
        }
    }

    @Override
    protected void onDestroy() {
        NotificationListener.onSessionsChanged = null;
        onLocationHook = null;
        if (carView != null) {
            carView.destroy();
        }
        if (navView != null) {
            navView.destroy();
        }
        super.onDestroy();
    }
}
