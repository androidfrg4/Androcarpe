package fr.alaska.launcher;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Couche réglages : couleur de la voiture, qualité 3D, thème, écran de veille,
 * application GPS préférée, ville de secours météo, autorisation musique.
 */
public abstract class LauncherSettings extends LauncherMedia {

    /** Couleurs de voiture proposées (nom affiché, code hexadécimal). */
    protected static final String[][] COULEURS = {
            {"Gris ardoise", "#4A5A62"},
            {"Noir", "#1C1F22"},
            {"Blanc", "#E9EDEF"},
            {"Rouge", "#8E2430"},
            {"Bleu nuit", "#22405C"},
    };

    /** Notifié quand la couleur de la voiture change (le WebView s'en charge). */
    protected Runnable onCarColorChanged;

    private final List<Button> colorButtons = new ArrayList<>();
    private final List<Button> qualityButtons = new ArrayList<>();
    private final List<Button> themeButtons = new ArrayList<>();
    private final List<Button> saverButtons = new ArrayList<>();
    private final List<Button> unitButtons = new ArrayList<>();

    @Override
    protected void initSettings() {
        colorButtons.add((Button) findViewById(R.id.color_slate));
        colorButtons.add((Button) findViewById(R.id.color_black));
        colorButtons.add((Button) findViewById(R.id.color_white));
        colorButtons.add((Button) findViewById(R.id.color_red));
        colorButtons.add((Button) findViewById(R.id.color_blue));

        View.OnClickListener colorClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int index = colorButtons.indexOf(v);
                if (index < 0) {
                    return;
                }
                String hex = COULEURS[index][1];
                prefs.edit().putString("car_color", hex).apply();
                refreshSettingsUi();
                if (onCarColorChanged != null) {
                    onCarColorChanged.run();
                }
            }
        };
        for (Button button : colorButtons) {
            button.setOnClickListener(colorClick);
        }

        qualityButtons.add((Button) findViewById(R.id.quality_high));
        qualityButtons.add((Button) findViewById(R.id.quality_low));
        View.OnClickListener qualityClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().putString("quality", v.getId() == R.id.quality_low ? "low" : "high").apply();
                refreshSettingsUi();
                if (onCarColorChanged != null) {
                    onCarColorChanged.run();
                }
            }
        };
        for (Button button : qualityButtons) {
            button.setOnClickListener(qualityClick);
        }

        themeButtons.add((Button) findViewById(R.id.theme_dark));
        themeButtons.add((Button) findViewById(R.id.theme_light));
        themeButtons.add((Button) findViewById(R.id.theme_auto));
        View.OnClickListener themeClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String mode;
                int id = v.getId();
                if (id == R.id.theme_light) {
                    mode = "light";
                } else if (id == R.id.theme_auto) {
                    mode = "auto";
                } else {
                    mode = "dark";
                }
                prefs.edit().putString("theme_mode", mode).apply();
                applyTheme();
                refreshSettingsUi();
            }
        };
        for (Button button : themeButtons) {
            button.setOnClickListener(themeClick);
        }

        saverButtons.add((Button) findViewById(R.id.saver_off));
        saverButtons.add((Button) findViewById(R.id.saver_1));
        saverButtons.add((Button) findViewById(R.id.saver_5));
        saverButtons.add((Button) findViewById(R.id.saver_10));
        View.OnClickListener saverClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long minutes;
                int id = v.getId();
                if (id == R.id.saver_off) {
                    minutes = 0L;
                } else if (id == R.id.saver_1) {
                    minutes = 1L;
                } else if (id == R.id.saver_10) {
                    minutes = 10L;
                } else {
                    minutes = 5L;
                }
                prefs.edit().putLong("saver_min", minutes).apply();
                refreshSettingsUi();
                poke();
            }
        };
        for (Button button : saverButtons) {
            button.setOnClickListener(saverClick);
        }

        findViewById(R.id.btn_gps_app).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseGpsApp();
            }
        });
        findViewById(R.id.btn_city).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseWeatherCity();
            }
        });
        findViewById(R.id.btn_music_perm).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMusicPermissionScreen();
            }
        });

        // Unités d'affichage : km/h ou mph (technique de Kesh Car).
        unitButtons.add((Button) findViewById(R.id.unit_kmh));
        unitButtons.add((Button) findViewById(R.id.unit_mph));
        View.OnClickListener unitClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().putString("unit", String.valueOf(v.getTag())).apply();
                updateUnitLabels();
                refreshSettingsUi();
            }
        };
        for (Button button : unitButtons) {
            button.setOnClickListener(unitClick);
        }

        // Reprise de la dernière app musicale au démarrage de la voiture.
        findViewById(R.id.btn_resume).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !prefs.getBoolean("resume_music", true);
                prefs.edit().putBoolean("resume_music", on).apply();
                refreshSettingsUi();
            }
        });

        // Thème au vol : appui long sur la date = Auto → Clair → Sombre (Belgee X50).
        findViewById(R.id.date).setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                String mode = themeMode();
                String next = "auto".equals(mode) ? "light" : "light".equals(mode) ? "dark" : "auto";
                prefs.edit().putString("theme_mode", next).apply();
                applyTheme();
                refreshSettingsUi();
                Toast.makeText(LauncherSettings.this,
                        "auto".equals(next) ? R.string.theme_is_auto
                                : "light".equals(next) ? R.string.theme_is_light
                                : R.string.theme_is_dark,
                        Toast.LENGTH_SHORT).show();
                return true;
            }
        });

        refreshSettingsUi();
    }

    protected String carColor() {
        return prefs.getString("car_color", ClientConfig.COULEUR_PAR_DEFAUT);
    }

    protected String quality() {
        return prefs.getString("quality", "high");
    }

    protected void refreshSettingsUi() {
        markSelected(colorButtons, carColor());
        markSelected(qualityButtons, quality());
        markSelected(themeButtons, themeMode());
        markSelected(saverButtons, String.valueOf(prefs.getLong("saver_min", 5L)));
        markSelected(unitButtons, prefs.getString("unit", "kmh"));

        Button resume = findViewById(R.id.btn_resume);
        resume.setText(prefs.getBoolean("resume_music", true)
                ? R.string.resume_on : R.string.resume_off);

        String gps = prefs.getString("gps_pkg", "");
        Button gpsButton = findViewById(R.id.btn_gps_app);
        gpsButton.setText(gps == null || gps.isEmpty()
                ? getString(R.string.setting_gps_none)
                : getString(R.string.setting_gps_set, appLabel(gps)));

        String city = prefs.getString("wx_city", ClientConfig.METEO_VILLE_PAR_DEFAUT);
        Button cityButton = findViewById(R.id.btn_city);
        cityButton.setText(city == null || city.trim().isEmpty()
                ? getString(R.string.setting_city_none)
                : getString(R.string.setting_city_set, city));
    }

    private void markSelected(List<Button> buttons, String currentValue) {
        boolean light = isLightTheme();
        for (Button button : buttons) {
            Object value = button.getTag();
            boolean selected = value != null && value.equals(currentValue);
            button.setBackgroundResource(selected
                    ? R.drawable.btn_bg_accent
                    : (light ? R.drawable.btn_bg_light : R.drawable.btn_bg));
            button.setTextColor(Color.parseColor(selected ? "#FFFFFF"
                    : (light ? "#4A555E" : "#9AA3AB")));
        }
    }

    private String appLabel(String packageName) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(
                    pm.getApplicationInfo(packageName, 0)).toString();
        } catch (Exception e) {
            logError("Application GPS inconnue : " + packageName, e);
            return packageName;
        }
    }

    /** Boîte de choix de l'application GPS parmi les apps installées. */
    private void chooseGpsApp() {
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager().queryIntentActivities(main, 0);
        List<String> labels = new ArrayList<>();
        final List<String> packages = new ArrayList<>();
        for (ResolveInfo info : apps) {
            String pkg = info.activityInfo.packageName;
            if (ClientConfig.PACKAGE_NAME.equals(pkg)) {
                continue;
            }
            labels.add(info.loadLabel(getPackageManager()).toString());
            packages.add(pkg);
        }
        labels.add(getString(R.string.setting_gps_none));
        packages.add("");

        new AlertDialog.Builder(this)
                .setTitle(R.string.setting_gps_dialog)
                .setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (which >= 0 && which < packages.size()) {
                            prefs.edit().putString("gps_pkg", packages.get(which)).apply();
                            refreshSettingsUi();
                        }
                    }
                })
                .show();
    }

    /** Boîte de saisie de la ville de secours pour la météo. */
    private void chooseWeatherCity() {
        final EditText input = new EditText(this);
        input.setHint(R.string.setting_city_hint);
        String current = prefs.getString("wx_city", "");
        if (current != null) {
            input.setText(current);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.setting_city_dialog)
                .setView(input)
                .setPositiveButton(R.string.ok, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        String city = input.getText().toString().trim();
                        prefs.edit().putString("wx_city", city).apply();
                        refreshSettingsUi();
                        refreshWeather();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
