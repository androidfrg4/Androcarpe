package fr.alaska.launcher;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioManager;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Couche interface : navigation entre les pages, horloge, thème et écran de veille,
 * ordinateur de bord et volume rapide (standard des launchers auto).
 */
public abstract class LauncherUi extends LauncherBase {

    protected static final int PAGE_HOME = 0;
    protected static final int PAGE_NAV = 1;
    protected static final int PAGE_APPS = 2;
    protected static final int PAGE_SETTINGS = 3;
    protected static final int PAGE_VEHICULE = 4;
    protected static final int PAGE_ABOUT = 5;

    protected FrameLayout saver;
    protected TextView saverClock;
    private TextView saverDate;
    private TextView saverSpeed;

    private TextView tripLine1;
    private TextView tripLine2;
    private TextView tripLine3;
    /** Vue de la carte trajet : 0 = trajet, 1 = 0–100, 2 = position (alt + cap). */
    private int tripMode;
    private TextView streetName;
    private TextView connInfo;
    private TextView batteryText;
    private TextView speedUnit;
    private TextView vehName;
    private TextView vehExt;
    private TextView vehBatt;
    private TextView vehTrip;
    private TextView vehSpeed;
    private TextView vehAlt;
    private TextView vehCap;
    private TextView vehUpdate;

    /** Rail : ids des pages, page active, et notifié quand le thème change. */
    private static final int[] RAIL_IDS = {R.id.rail_home, R.id.rail_veh, R.id.rail_nav,
            R.id.rail_apps, R.id.rail_settings, R.id.rail_about};
    private static final int[] RAIL_PAGES = {PAGE_HOME, PAGE_VEHICULE, PAGE_NAV,
            PAGE_APPS, PAGE_SETTINGS, PAGE_ABOUT};
    /** Couleurs CarPlay des tuiles du rail : bleu, sarcelle, violet, rose, ardoise, vert. */
    private static final int[] RAIL_COLORS = {0xFF3D6BFF, 0xFF1FA8A0, 0xFF7C5CFF,
            0xFFE85D9C, 0xFF44506E, 0xFF27A668};
    private int railSelected = PAGE_HOME;
    protected Runnable onThemeChanged;

    private static final int[] DOCK_IDS = {R.id.rail_dock1, R.id.rail_dock2, R.id.rail_dock3};

    private final Runnable tripTick = new Runnable() {
        @Override
        public void run() {
            updateTripCard();
            main.postDelayed(this, 5000L);
        }
    };

    /** Tuile connexion (Wi-Fi / Bluetooth audio) : rafraîchie toutes les 10 s. */
    private final Runnable connTick = new Runnable() {
        @Override
        public void run() {
            updateConnTile();
            main.postDelayed(this, 10000L);
        }
    };

    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault());

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            updateStreet();
            updateBattery();
            updateVehiclePage();
            maybeAutoTheme();
            main.postDelayed(this, 1000L);
        }
    };

    /** Dernier état jour/nuit appliqué en mode auto (pour basculer au coucher du soleil). */
    private Boolean lastDaylight;

    private final Runnable showSaver = new Runnable() {
        @Override
        public void run() {
            saver.setVisibility(FrameLayout.VISIBLE);
            updateClock();
        }
    };    @Override
    protected void initUi() {
        saver = findViewById(R.id.saver);
        saverClock = findViewById(R.id.saver_clock);
        saverDate = findViewById(R.id.saver_date);
        saverSpeed = findViewById(R.id.saver_speed);
        saver.setOnClickListener(new SaverClick());

        findViewById(R.id.rail_home).setOnClickListener(new PageClick(PAGE_HOME));
        findViewById(R.id.rail_nav).setOnClickListener(new PageClick(PAGE_NAV));
        findViewById(R.id.rail_apps).setOnClickListener(new PageClick(PAGE_APPS));
        findViewById(R.id.rail_settings).setOnClickListener(new PageClick(PAGE_SETTINGS));
        findViewById(R.id.rail_about).setOnClickListener(new PageClick(PAGE_ABOUT));

        setupVolumeButtons();
        setupAssistantButton();
        setupTripCard();
        setupHeaderExtras();
        setupPills();
        setupDock();

        applyTheme();
        updateClock();
        main.postDelayed(clockTick, 1000L);
        main.postDelayed(tripTick, 2000L);
        main.postDelayed(connTick, 3000L);
        poke();
    }

    /** Appui long sur l'horloge : réglages (standard Reality Design / jdvne). */
    private void setupClockLongPress() {
        clock.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                flipper.setDisplayedChild(PAGE_SETTINGS);
                railSelected = PAGE_SETTINGS;
                updateRailSelection();
                return true;
            }
        });
    }

    /**
     * Dock du rail : 3 applications épinglées (technique DashFlow / jdvne).
     * Emplacement vide : touche pour ouvrir la bibliothèque d'applis.
     */
    private void setupDock() {
        setupClockLongPress();
        for (int i = 0; i < DOCK_IDS.length; i++) {
            final int slot = i;
            findViewById(DOCK_IDS[i]).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String pkg = prefs.getString("dock_" + (slot + 1), "");
                    if (pkg == null || pkg.isEmpty()) {
                        flipper.setDisplayedChild(PAGE_APPS);
                        railSelected = PAGE_APPS;
                        updateRailSelection();
                        return;
                    }
                    try {
                        Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
                        if (intent == null) {
                            return;
                        }
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                        startActivity(intent);
                    } catch (Exception e) {
                        logError("Ouverture dock impossible : " + pkg, e);
                    }
                }
            });
        }
        refreshDock();
    }

    /** Repeint les 3 emplacements du dock depuis les réglages (icônes réelles). */
    protected void refreshDock() {
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < DOCK_IDS.length; i++) {
            View view = findViewById(DOCK_IDS[i]);
            if (!(view instanceof ImageView)) {
                continue;
            }
            ImageView icon = (ImageView) view;
            String pkg = prefs.getString("dock_" + (i + 1), "");
            android.graphics.drawable.GradientDrawable tile =
                    new android.graphics.drawable.GradientDrawable();
            tile.setCornerRadius(12f * density);
            boolean filled = false;
            if (pkg != null && !pkg.isEmpty()) {
                try {
                    icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));
                    filled = true;
                } catch (Exception e) {
                    prefs.edit().remove("dock_" + (i + 1)).apply();
                }
            }
            if (!filled) {
                icon.setImageResource(android.R.drawable.ic_menu_add);
                icon.setColorFilter(0xFF8B94B8);
                tile.setColor(0xFF1A2242);
                icon.setAlpha(0.5f);
            } else {
                tile.setColor(0xFF2E3A66);
                icon.setColorFilter(null);
                icon.setAlpha(1f);
            }
            icon.setBackground(tile);
            icon.setPadding((int) (8 * density), (int) (8 * density),
                    (int) (8 * density), (int) (8 * density));
        }
    }

    /** Pastilles rapides de l'accueil (Navigation / Applications / Réglages). */
    private void setupPills() {
        findViewById(R.id.pill_nav).setOnClickListener(new PageClick(PAGE_NAV));
        findViewById(R.id.pill_apps).setOnClickListener(new PageClick(PAGE_APPS));
        findViewById(R.id.pill_settings).setOnClickListener(new PageClick(PAGE_SETTINGS));
    }

    /** Bandeau d'en-tête : rue, connexion, batterie, unité de vitesse, nom du véhicule. */
    private void setupHeaderExtras() {
        streetName = findViewById(R.id.street_name);
        connInfo = findViewById(R.id.conn_info);
        batteryText = findViewById(R.id.battery);
        speedUnit = findViewById(R.id.speed_unit);
        speedUnit.setText(useMph() ? R.string.unit_mph : R.string.kmh);
        vehName = findViewById(R.id.veh_name);
        vehName.setText(ClientConfig.VEHICULE_COURT);
        vehExt = findViewById(R.id.veh_ext);
        vehBatt = findViewById(R.id.veh_batt);
        vehTrip = findViewById(R.id.veh_trip);
        vehSpeed = findViewById(R.id.veh_speed);
        vehAlt = findViewById(R.id.veh_alt);
        vehCap = findViewById(R.id.veh_cap);
        vehUpdate = findViewById(R.id.veh_update);
    }

    /** Page Véhicule : tuiles façon Car Launcher, mises à jour depuis les mêmes données. */
    private void updateVehiclePage() {
        if (vehExt == null) {
            return;
        }
        String desc = weatherDesc.getText().toString();
        vehExt.setText(weatherTemp.getText() + (desc.isEmpty() ? "" : " · " + desc));
        vehBatt.setText(batteryText.getText());
        vehTrip.setText(tripLine1.getText());
        vehSpeed.setText(gpsSpeed.getText() + " " + speedUnit.getText());
        vehAlt.setText(String.format(Locale.FRANCE, "%.0f m", prefs.getFloat("trip_alt", 0f)));
        float bearing = prefs.getFloat("trip_bearing", -1f);
        vehCap.setText(bearing >= 0f ? cardinal(bearing) : getString(R.string.dash));
        vehUpdate.setText(getString(R.string.veh_update, clockFormat.format(new Date())));
    }

    /** Assistant vocal (technique des launchers auto : ACTION_VOICE_COMMAND puis repli). */
    private void setupAssistantButton() {
        findViewById(R.id.btn_assist).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VOICE_COMMAND)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                } catch (Exception ignored) {
                }
                try {
                    startActivity(new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    Toast.makeText(LauncherUi.this, R.string.assist_none, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    /** Tension batterie (diffusion persistante système, aucun receveur à gérer). */
    private void updateBattery() {
        if (batteryText == null) {
            return;
        }
        try {
            android.content.Intent sticky = registerReceiver(
                    null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            if (sticky == null) {
                return;
            }
            int mv = sticky.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, -1);
            if (mv <= 0) {
                return;
            }
            batteryText.setText(String.format(Locale.FRANCE, "%.1f V", mv / 1000f));
            batteryText.setTextColor(Color.parseColor(
                    mv < 11800 ? "#C0392B" : (isLightTheme() ? "#4A555E" : "#9AA3AB")));
        } catch (Exception e) {
            logError("Tension batterie indisponible", e);
        }
    }

    /** Rue / ville courante via Geocoder (remplie par la couche capteurs). */
    private void updateStreet() {
        if (streetName == null) {
            return;
        }
        String street = prefs.getString("street_label", "");
        if (street == null || street.isEmpty()) {
            streetName.setVisibility(View.GONE);
        } else {
            streetName.setText(street);
            streetName.setVisibility(View.VISIBLE);
        }
    }

    /** Tuile connexion : SSID Wi-Fi et audio Bluetooth, rien de plus. */
    private void updateConnTile() {
        if (connInfo == null) {
            return;
        }
        String label = wifiLabel();
        try {
            AudioManager audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audio != null && audio.isBluetoothA2dpOn()) {
                label = label.isEmpty() ? getString(R.string.conn_bt) : label + " · " + getString(R.string.conn_bt);
            }
        } catch (Exception ignored) {
        }
        if (label.isEmpty()) {
            connInfo.setVisibility(View.GONE);
        } else {
            connInfo.setText(label);
            connInfo.setVisibility(View.VISIBLE);
        }
    }

    private String wifiLabel() {
        try {
            android.net.wifi.WifiManager wifi = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifi == null || !wifi.isWifiEnabled()) {
                return "";
            }
            android.net.wifi.WifiInfo info = wifi.getConnectionInfo();
            if (info == null || info.getIpAddress() == 0) {
                return "";
            }
            String ssid = info.getSSID();
            if (ssid == null || ssid.contains("unknown")) {
                return "Wi-Fi";
            }
            return ssid.replace("\"", "");
        } catch (Exception e) {
            return "";
        }
    }

    /** Unités choisies dans les réglages : km/h ou mph (standard Kesh Car). */
    protected boolean useMph() {
        return "mph".equals(prefs.getString("unit", "kmh"));
    }

    /** Notifié quand l'unité change : met à jour l'étiquette et la carte trajet. */
    protected void updateUnitLabels() {
        if (speedUnit != null) {
            speedUnit.setText(useMph() ? R.string.unit_mph : R.string.kmh);
        }
        updateTripCard();
    }

    /** Volume rapide : réglage direct du flux musique (standard des launchers auto). */
    private void setupVolumeButtons() {
        final AudioManager audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        View.OnClickListener up = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (audio != null) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                }
            }
        };
        View.OnClickListener down = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (audio != null) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                }
            }
        };
        ImageButton volUp = findViewById(R.id.btn_vol_up);
        ImageButton volDown = findViewById(R.id.btn_vol_down);
        volUp.setOnClickListener(up);
        volDown.setOnClickListener(down);
    }

    /** Carte trajet : appui = cycle trajet / 0–100 / position, appui long = remise à zéro. */
    private void setupTripCard() {
        tripLine1 = findViewById(R.id.trip_line1);
        tripLine2 = findViewById(R.id.trip_line2);
        tripLine3 = findViewById(R.id.trip_line3);
        View card = findViewById(R.id.trip_card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tripMode = (tripMode + 1) % 3;
                updateTripCard();
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                prefs.edit()
                        .putFloat("trip_m", 0f)
                        .putLong("trip_ms", 0L)
                        .putFloat("trip_max", 0f)
                        .putFloat("accel_last", 0f)
                        .putFloat("accel_best", 0f)
                        .apply();
                updateTripCard();
                Toast.makeText(LauncherUi.this, R.string.trip_reset, Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        updateTripCard();
    }

    /** Met à jour les 3 lignes de la carte trajet depuis les réglages sauvegardés. */
    protected void updateTripCard() {
        if (tripLine1 == null) {
            return;
        }
        float meters = prefs.getFloat("trip_m", 0f);
        long ms = prefs.getLong("trip_ms", 0L);
        float kmh = ms > 0L ? meters / 1000f / (ms / 3600000f) : 0f;
        float max = prefs.getFloat("trip_max", 0f);
        boolean mph = useMph();
        float factor = mph ? 0.621371f : 1f;

        String dist = meters >= 1000f
                ? String.format(Locale.FRANCE, "%.1f %s", meters / (mph ? 1609.344f : 1000f),
                        mph ? "mi" : "km")
                : String.format(Locale.FRANCE, "%d m", Math.round(meters));
        long minutes = ms / 60000L;
        tripLine1.setText(dist + " · " + minutes + " min");
        tripLine2.setText(String.format(Locale.FRANCE, "moy %.0f · max %.0f %s",
                kmh * factor, max * factor, mph ? "mph" : "km/h"));

        if (tripMode == 1) {
            float last = prefs.getFloat("accel_last", 0f);
            float best = prefs.getFloat("accel_best", 0f);
            if (last > 0f) {
                String text = mph
                        ? String.format(Locale.FRANCE, getString(R.string.trip_accel_mph), last)
                        : String.format(Locale.FRANCE, "0–100 km/h : %.2f s", last);
                if (best > 0f && best < last) {
                    text += String.format(Locale.FRANCE, " (record %.2f s)", best);
                }
                tripLine3.setText(text);
            } else {
                tripLine3.setText(R.string.trip_accel_none);
            }
            tripLine3.setVisibility(View.VISIBLE);
        } else if (tripMode == 2) {
            float alt = prefs.getFloat("trip_alt", 0f);
            float bearing = prefs.getFloat("trip_bearing", -1f);
            String text = String.format(Locale.FRANCE, "alt %.0f m", alt);
            if (bearing >= 0f) {
                text += " · cap " + cardinal(bearing);
            }
            tripLine3.setText(text);
            tripLine3.setVisibility(View.VISIBLE);
        } else {
            tripLine3.setVisibility(View.GONE);
        }
    }

    /** Point cardinal français depuis un cap en degrés. */
    private static String cardinal(float degrees) {
        String[] points = {"N", "NE", "E", "SE", "S", "SO", "O", "NO"};
        return points[Math.round(degrees / 45f) & 7];
    }

    private class PageClick implements View.OnClickListener {
        private final int page;

        PageClick(int page) {
            this.page = page;
        }

        @Override
        public void onClick(View v) {
            flipper.setDisplayedChild(page);
            railSelected = page;
            updateRailSelection();
            poke();
        }
    }

    private class SaverClick implements View.OnClickListener {
        @Override
        public void onClick(View v) {
            saver.setVisibility(FrameLayout.GONE);
            poke();
        }
    }

    protected void updateClock() {
        Date now = new Date();
        clock.setText(clockFormat.format(now));
        String d = dateFormat.format(now);
        d = d.substring(0, 1).toUpperCase(Locale.getDefault()) + d.substring(1);
        date.setText(d);
        saverClock.setText(clockFormat.format(now));
        if (saverDate != null) {
            saverDate.setText(d);
            saverSpeed.setText(gpsSpeed.getText() + " " + speedUnit.getText());
        }
    }

    /** Météo : température et description, ou « -- » si indisponible. */
    protected void showWeather(String temp, String description) {
        weatherTemp.setText(temp == null ? getString(R.string.dash) : temp);
        weatherDesc.setText(description == null ? "" : description);
    }

    /** Vitesse GPS affichée dans l'unité choisie, ou « -- » si indisponible. */
    protected void showSpeed(String kmh) {
        if (kmh == null) {
            gpsSpeed.setText(getString(R.string.dash));
            return;
        }
        if (useMph()) {
            try {
                kmh = String.valueOf(Math.round(Float.parseFloat(kmh) * 0.621371f));
            } catch (NumberFormatException ignored) {
            }
        }
        gpsSpeed.setText(kmh);
    }

    /** Thème : sombre, clair, ou auto (jour/nuit via horaires soleil Open-Meteo). */
    protected boolean isLightTheme() {
        return "light".equals(themeMode()) || ("auto".equals(themeMode()) && isDaylightNow());
    }

    /** Mode choisi dans les réglages : dark / light / auto. */
    protected String themeMode() {
        return prefs.getString("theme_mode", "dark");
    }

    /** Heures lever/coucher du soleil sauvegardées (format « HH:mm »). */
    private boolean isDaylightNow() {
        String sunrise = prefs.getString("wx_sunrise", "");
        String sunset = prefs.getString("wx_sunset", "");
        if (sunrise.length() < 5 || sunset.length() < 5) {
            return false;
        }
        try {
            int minutesNow = java.util.Calendar.getInstance().get(
                    java.util.Calendar.HOUR_OF_DAY) * 60 + java.util.Calendar.getInstance().get(
                    java.util.Calendar.MINUTE);
            int minutesUp = Integer.parseInt(sunrise.substring(0, 2)) * 60
                    + Integer.parseInt(sunrise.substring(3, 5));
            int minutesDown = Integer.parseInt(sunset.substring(0, 2)) * 60
                    + Integer.parseInt(sunset.substring(3, 5));
            return minutesNow >= minutesUp && minutesNow < minutesDown;
        } catch (NumberFormatException e) {
            logError("Horaires soleil illisibles", e);
            return false;
        }
    }

    /** Notifié quand les horaires soleil sont rafraîchis (relance le thème auto). */
    protected void onSunTimesChanged() {
        if ("auto".equals(themeMode())) {
            applyTheme();
        }
    }

    /** Bascule le thème auto quand on passe du jour à la nuit (ou l'inverse). */
    private void maybeAutoTheme() {
        if (!"auto".equals(themeMode())) {
            lastDaylight = null;
            return;
        }
        boolean day = isDaylightNow();
        if (lastDaylight == null || lastDaylight != day) {
            lastDaylight = day;
            applyTheme();
        }
    }

    /** Icônes du rail : tuiles colorées façon CarPlay, page active pleine, autres atténuées. */
    private void updateRailSelection() {
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < RAIL_IDS.length; i++) {
            View view = findViewById(RAIL_IDS[i]);
            if (!(view instanceof ImageView)) {
                continue;
            }
            ImageView icon = (ImageView) view;
            android.graphics.drawable.GradientDrawable tile = new android.graphics.drawable.GradientDrawable();
            tile.setCornerRadius(14f * density);
            tile.setColor(RAIL_COLORS[i]);
            icon.setBackground(tile);
            icon.setPadding((int) (12 * density), (int) (12 * density),
                    (int) (12 * density), (int) (12 * density));
            icon.setColorFilter(0xFFFFFFFF);
            icon.setAlpha(RAIL_PAGES[i] == railSelected ? 1f : 0.42f);
        }
    }

    protected void applyTheme() {
        boolean light = isLightTheme();
        root.setBackgroundColor(Color.parseColor(light ? "#E8ECEF" : "#0B0D10"));
        rail.setBackgroundColor(Color.parseColor(light ? "#D3DAE0" : "#12161A"));
        int primary = Color.parseColor(light ? "#10151A" : "#F5F7FA");
        int secondary = Color.parseColor(light ? "#4A555E" : "#9AA3AB");
        int accent = Color.parseColor("#3B9DD4");
        clock.setTextColor(primary);
        date.setTextColor(secondary);
        weatherTemp.setTextColor(primary);
        weatherDesc.setTextColor(secondary);
        gpsSpeed.setTextColor(secondary);
        if (streetName != null) {
            streetName.setTextColor(secondary);
        }
        if (connInfo != null) {
            connInfo.setTextColor(secondary);
        }
        if (speedUnit != null) {
            speedUnit.setTextColor(secondary);
        }

        // Surfaces : cartes et boutons suivent le thème.
        int cardRes = light ? R.drawable.card_bg_light : R.drawable.card_bg;
        int btnRes = light ? R.drawable.btn_bg_light : R.drawable.btn_bg;
        findViewById(R.id.trip_card).setBackgroundResource(cardRes);
        findViewById(R.id.music_card).setBackgroundResource(cardRes);
        int[] plainButtons = {R.id.btn_gps_app, R.id.btn_city, R.id.btn_music_perm, R.id.btn_resume};
        for (int id : plainButtons) {
            findViewById(id).setBackgroundResource(btnRes);
        }
        setText(R.id.trip_line1, primary);
        setText(R.id.trip_line2, secondary);
        setText(R.id.trip_line3, accent);
        setText(R.id.music_title, primary);
        setText(R.id.music_artist, secondary);
        setText(R.id.music_hint, accent);

        // Icônes : rail + volume + assistant.
        updateRailSelection();
        int iconTint = Color.parseColor(light ? "#2A343D" : "#F5F7FA");
        int[] icons = {R.id.btn_vol_down, R.id.btn_vol_up, R.id.btn_assist};
        for (int id : icons) {
            View view = findViewById(id);
            if (view instanceof ImageView) {
                ((ImageView) view).setColorFilter(iconTint);
            }
        }
        if (onThemeChanged != null) {
            onThemeChanged.run();
        }
    }

    private void setText(int id, int color) {
        View view = findViewById(id);
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(color);
        }
    }

    /** Écran de veille : délai réglé dans les réglages, 0 = désactivé. */
    protected void poke() {
        main.removeCallbacks(showSaver);
        if (saver != null) {
            saver.setVisibility(FrameLayout.GONE);
        }
        long minutes = prefs.getLong("saver_min", 5L);
        if (minutes > 0) {
            main.postDelayed(showSaver, minutes * 60L * 1000L);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        poke();
        return super.dispatchTouchEvent(ev);
    }
}
