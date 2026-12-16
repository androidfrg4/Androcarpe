package fr.alaska.launcher;

import android.graphics.Color;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Couche interface : navigation entre les pages, horloge, thème et écran de veille.
 */
public abstract class LauncherUi extends LauncherBase {

    protected static final int PAGE_HOME = 0;
    protected static final int PAGE_NAV = 1;
    protected static final int PAGE_APPS = 2;
    protected static final int PAGE_SETTINGS = 3;
    protected static final int PAGE_ABOUT = 4;

    protected FrameLayout saver;
    protected TextView saverClock;

    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault());

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            main.postDelayed(this, 1000L);
        }
    };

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

        applyTheme();
        updateClock();
        main.postDelayed(clockTick, 1000L);
        poke();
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

    /** Thème : sombre (défaut) ou clair. */
    protected boolean isLightTheme() {
        return prefs.getBoolean("theme_light", false);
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
