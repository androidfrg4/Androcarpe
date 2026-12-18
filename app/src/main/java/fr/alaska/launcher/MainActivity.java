package fr.alaska.launcher;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Écran principal : plateau tournant de la voiture, grille d'applications,
 * navigation, à propos.
 */
public class MainActivity extends LauncherSettings {

    /** Nombre d'images du plateau tournant (1 tour complet = 36 images). */
    private static final int FRAME_COUNT = ClientConfig.TURNTABLE_FRAMES;

    /** Images gardées en mémoire (ARGB_8888 pour la transparence, ~2,4 Mo par image). */
    private static final int CACHE_MAX_FRAMES = 12;

    /** Pixels de glissement pour faire un tour complet. */
    private static final float DRAG_PX_PER_TURN = 900f;

    /** Vitesse de rotation automatique : 1 image toutes les 400 ms. */
    private static final long AUTO_ROTATE_MS = 400L;

    /** Delai sans contact avant de reprendre la rotation automatique. */
    private static final long AUTO_RESUME_MS = 3000L;

    private ImageView carImage;
    private final Map<Integer, Bitmap> frameCache = new HashMap<>();
    private float frameIndex;
    private String colorKey = "slate";
    private String loadedColorKey = "";
    private boolean dragging;
    private float dragLastX;
    private long dragLastTime;
    private float inertiaFramesPerTick;
    private boolean autoRunning;

    private WebView navView;
    private boolean navReady;
    private AppsAdapter appsAdapter;
    private final List<AppInfo> apps = new ArrayList<>();

    @Override
    protected void initMain() {
        setupTurntable();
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

    /** Voiture : séquence d'images pré-calculées, aucune 3D temps réel. */
    private void setupTurntable() {
        carImage = findViewById(R.id.car_image);
        carImage.setOnTouchListener(new View.OnTouchListener() {
            @SuppressLint("ClickableViewAccessibility")
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return handleCarTouch(event);
            }
        });
        applyCarSettings();
        showFrame();
    }

    /** Couleur et qualité choisies dans les réglages. */
    private void applyCarSettings() {
        colorKey = colorKeyForHex(carColor());
        if (!colorKey.equals(loadedColorKey)) {
            loadedColorKey = colorKey;
            frameCache.clear();
        }
        showFrame();
        startAutoRotate();
    }

    /** Convertit la couleur hexadécimale des réglages en dossier d'images. */
    private String colorKeyForHex(String hex) {
        if (hex == null) {
            return "slate";
        }
        String key = hex.toLowerCase().replace("#", "");
        String[] known = {"slate", "black", "white", "red", "blue"};
        for (String candidate : known) {
            if (candidate.equals(key)) {
                return candidate;
            }
        }
        Map<String, String> byHex = new HashMap<>();
        byHex.put("4a5a62", "slate");
        byHex.put("1c1f22", "black");
        byHex.put("e9edef", "white");
        byHex.put("8e2430", "red");
        byHex.put("22405c", "blue");
        String mapped = byHex.get(key);
        return mapped != null ? mapped : "slate";
    }

    /** Affiche l'image courante (avec rebouclage et chargement si besoin). */
    private void showFrame() {
        if (carImage == null) {
            return;
        }
        int index = wrapFrame((int) Math.floor(frameIndex));
        Bitmap bitmap = frameCache.get(index);
        if (bitmap == null) {
            bitmap = decodeFrame(index);
            if (bitmap == null) {
                return;
            }
            if (frameCache.size() >= CACHE_MAX_FRAMES) {
                frameCache.clear();
            }
            frameCache.put(index, bitmap);
        }
        carImage.setImageBitmap(bitmap);
        prefetchFrame(wrapFrame(index + 1));
        prefetchFrame(wrapFrame(index + 2));
    }

    private int wrapFrame(int index) {
        int wrapped = index % FRAME_COUNT;
        return wrapped < 0 ? wrapped + FRAME_COUNT : wrapped;
    }

    /** Décode une image du plateau (assets/car/couleur/fXX.webp, fond transparent). */
    private Bitmap decodeFrame(int index) {
        try {
            String path = "car/" + loadedColorKey + String.format("/f%02d.webp", index);
            InputStream in = getAssets().open(path);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
            in.close();
            return bitmap;
        } catch (Exception e) {
            logError("Image voiture illisible : " + index, e);
            return null;
        }
    }

    /** Prépare à l'avance une image proche pour éviter les à-coups. */
    private void prefetchFrame(final int index) {
        if (frameCache.containsKey(index)) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!frameCache.containsKey(index)) {
                    Bitmap bitmap = decodeFrame(index);
                    if (bitmap != null) {
                        if (frameCache.size() >= CACHE_MAX_FRAMES) {
                            frameCache.clear();
                        }
                        frameCache.put(index, bitmap);
                    }
                }
            }
        });
    }

    /** Rotation automatique : avance d'une image à intervalle régulier. */
    private void startAutoRotate() {
        if (autoRunning) {
            return;
        }
        autoRunning = true;
        scheduleAutoRotate();
    }

    private void scheduleAutoRotate() {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!autoRunning || dragging) {
                    return;
                }
                if (Math.abs(inertiaFramesPerTick) > 0.001f) {
                    scheduleAutoRotate();
                    return;
                }
                frameIndex += 1f;
                showFrame();
                scheduleAutoRotate();
            }
        }, AUTO_ROTATE_MS);
    }

    private void stopAutoRotate() {
        autoRunning = false;
    }

    /** Glissement horizontal pour faire tourner la voiture, avec inertie. */
    private boolean handleCarTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                inertiaFramesPerTick = 0f;
                dragLastX = event.getX();
                dragLastTime = System.currentTimeMillis();
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - dragLastX;
                long dt = Math.max(1L, System.currentTimeMillis() - dragLastTime);
                dragLastX = event.getX();
                dragLastTime = System.currentTimeMillis();
                frameIndex += dx * FRAME_COUNT / DRAG_PX_PER_TURN;
                inertiaFramesPerTick = dx * FRAME_COUNT / DRAG_PX_PER_TURN / dt * 16f;
                showFrame();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (Math.abs(inertiaFramesPerTick) > 0.02f) {
                    scheduleInertia();
                } else {
                    inertiaFramesPerTick = 0f;
                    scheduleAutoResume();
                }
                return true;
            default:
                return false;
        }
    }

    /** Inertie : la voiture continue de tourner puis ralentit toute seule. */
    private void scheduleInertia() {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (dragging || Math.abs(inertiaFramesPerTick) <= 0.02f) {
                    inertiaFramesPerTick = 0f;
                    scheduleAutoResume();
                    return;
                }
                frameIndex += inertiaFramesPerTick;
                inertiaFramesPerTick *= 0.94f;
                showFrame();
                scheduleInertia();
            }
        }, 16L);
    }

    /** Reprend la rotation automatisee apres une petite pause. */
    private void scheduleAutoResume() {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!dragging && Math.abs(inertiaFramesPerTick) <= 0.02f) {
                    startAutoRotate();
                }
            }
        }, AUTO_RESUME_MS);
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
        appsAdapter.setLabelColor(isLightTheme() ? 0xFF10151A : 0xFFF5F7FA);
        onThemeChanged = new Runnable() {
            @Override
            public void run() {
                appsAdapter.setLabelColor(isLightTheme() ? 0xFF10151A : 0xFFF5F7FA);
            }
        };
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
                showAppActions(apps.get(position).packageName);
                return true;
            }
        });
        loadApps();
    }

    /** Appui long sur une appli : épingler au rail ou voir les infos. */
    private void showAppActions(final String packageName) {
        String[] options = {
                getString(R.string.dock_pin),
                getString(R.string.app_info)
        };
        new AlertDialog.Builder(this)
                .setTitle(appsAdapter.labelFor(packageName))
                .setItems(options, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (which == 0) {
                            chooseDockSlot(packageName);
                        } else {
                            openAppInfo(packageName);
                        }
                    }
                })
                .show();
    }

    /** Choix de la place du rail (1 à 3), puis rafraîchit le dock. */
    private void chooseDockSlot(final String packageName) {
        String[] slots = {
                getString(R.string.dock_place, 1),
                getString(R.string.dock_place, 2),
                getString(R.string.dock_place, 3)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.dock_pin)
                .setItems(slots, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (which >= 0 && which < 3) {
                            prefs.edit().putString("dock_" + (which + 1), packageName).apply();
                            refreshDock();
                            Toast.makeText(MainActivity.this, R.string.dock_pinned,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .show();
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
        refreshDock();
        startAutoRotate();
        if (navView != null) {
            navView.onResume();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopAutoRotate();
        if (navView != null) {
            navView.onPause();
        }
    }

    @Override
    protected void onDestroy() {
        NotificationListener.onSessionsChanged = null;
        onLocationHook = null;
        stopAutoRotate();
        frameCache.clear();
        if (navView != null) {
            navView.destroy();
        }
        super.onDestroy();
    }
}
