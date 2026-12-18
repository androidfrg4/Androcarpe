package fr.alaska.launcher;

import android.content.Context;
import android.graphics.Color;
import android.media.AudioManager;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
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
    protected static final int PAGE_ABOUT = 4;

    protected FrameLayout saver;
    protected TextView saverClock;

    private TextView tripLine1;
    private TextView tripLine2;
    private TextView tripLine3;
    private boolean tripShowAccel;

    private final Runnable tripTick = new Runnable() {
        @Override
        public void run() {
            updateTripCard();
            main.postDelayed(this, 5000L);
        }
    };

    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault());

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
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
    };

    @Override
    protected void initUi() {
        saver = findViewById(R.id.saver);
        saverClock = findViewById(R.id.saver_clock);
        saver.setOnClickListener(new SaverClick());

        findViewById(R.id.rail_home).setOnClickListener(new PageClick(PAGE_HOME));
        findViewById(R.id.rail_nav).setOnClickListener(new PageClick(PAGE_NAV));
        findViewById(R.id.rail_apps).setOnClickListener(new PageClick(PAGE_APPS));
        findViewById(R.id.rail_settings).setOnClickListener(new PageClick(PAGE_SETTINGS));
        findViewById(R.id.rail_about).setOnClickListener(new PageClick(PAGE_ABOUT));

        setupVolumeButtons();
        setupTripCard();

        applyTheme();
        updateClock();
        main.postDelayed(clockTick, 1000L);
        main.postDelayed(tripTick, 2000L);
        poke();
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

    /** Carte trajet : appui = 0–100 km/h, appui long = remise à zéro. */
    private void setupTripCard() {
        tripLine1 = findViewById(R.id.trip_line1);
        tripLine2 = findViewById(R.id.trip_line2);
        tripLine3 = findViewById(R.id.trip_line3);
        View card = findViewById(R.id.trip_card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tripShowAccel = !tripShowAccel;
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

        String dist = meters >= 1000f
                ? String.format(Locale.FRANCE, "%.1f km", meters / 1000f)
                : String.format(Locale.FRANCE, "%d m", Math.round(meters));
        long minutes = ms / 60000L;
        tripLine1.setText(dist + " · " + minutes + " min");
        tripLine2.setText(String.format(Locale.FRANCE, "moy %.0f · max %.0f km/h", kmh, max));

        if (tripShowAccel) {
            float last = prefs.getFloat("accel_last", 0f);
            float best = prefs.getFloat("accel_best", 0f);
            if (last > 0f) {
                String text = String.format(Locale.FRANCE, "0–100 km/h : %.2f s", last);
                if (best > 0f && best < last) {
                    text += String.format(Locale.FRANCE, " (record %.2f s)", best);
                }
                tripLine3.setText(text);
            } else {
                tripLine3.setText(R.string.trip_accel_none);
            }
            tripLine3.setVisibility(View.VISIBLE);
        } else {
            tripLine3.setVisibility(View.GONE);
        }
    }

    private class PageClick implements View.OnClickListener {
        private final int page;

        PageClick(int page) {
            this.page = page;
        }

        @Override
        public void onClick(View v) {
            flipper.setDisplayedChild(page);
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
        date.setText(d.substring(0, 1).toUpperCase(Locale.getDefault()) + d.substring(1));
        saverClock.setText(clockFormat.format(now));
    }

    /** Météo : température et description, ou « -- » si indisponible. */
    protected void showWeather(String temp, String description) {
        weatherTemp.setText(temp == null ? getString(R.string.dash) : temp);
        weatherDesc.setText(description == null ? "" : description);
    }

    /** Vitesse GPS en km/h, ou « -- » si indisponible. */
    protected void showSpeed(String kmh) {
        gpsSpeed.setText(kmh == null ? getString(R.string.dash) : kmh);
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

    protected void applyTheme() {
        boolean light = isLightTheme();
        root.setBackgroundColor(Color.parseColor(light ? "#E8ECEF" : "#0B0D10"));
        rail.setBackgroundColor(Color.parseColor(light ? "#D3DAE0" : "#12161A"));
        int primary = Color.parseColor(light ? "#10151A" : "#F5F7FA");
        int secondary = Color.parseColor(light ? "#4A555E" : "#9AA3AB");
        clock.setTextColor(primary);
        date.setTextColor(secondary);
        weatherTemp.setTextColor(primary);
        weatherDesc.setTextColor(secondary);
        gpsSpeed.setTextColor(secondary);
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
