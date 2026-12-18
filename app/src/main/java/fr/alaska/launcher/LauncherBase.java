package fr.alaska.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.ViewFlipper;

/**
 * Classe de base de tout le launcher.
 * Elle installe l'écran d'erreur, affiche l'interface, et appelle dans l'ordre
 * l'initialisation de chaque couche : UI, capteurs, musique, réglages, principal.
 */
public abstract class LauncherBase extends Activity {

    /** File d'attente principale : toute mise à jour d'écran passe par ici. */
    protected Handler main;

    /** Réglages sauvegardés de l'application. */
    protected SharedPreferences prefs;

    protected TextView clock;
    protected TextView date;
    protected TextView weatherTemp;
    protected TextView weatherDesc;
    protected TextView gpsSpeed;
    protected ViewFlipper flipper;
    protected View root;
    protected View rail;

    @Override
    protected final void onCreate(Bundle savedInstanceState) {
        // En cas de plantage, on affiche l'erreur au lieu de fermer l'application.
        final Activity activity = this;
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable throwable) {
                ErrorActivity.stack = Log.getStackTraceString(throwable);
                Intent intent = new Intent(activity, ErrorActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                activity.startActivity(intent);
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        main = new Handler(Looper.getMainLooper());
        prefs = getSharedPreferences("alaska", MODE_PRIVATE);

        root = findViewById(R.id.root);
        rail = findViewById(R.id.rail);
        clock = findViewById(R.id.clock);
        date = findViewById(R.id.date);
        weatherTemp = findViewById(R.id.weather_temp);
        weatherDesc = findViewById(R.id.weather_desc);
        gpsSpeed = findViewById(R.id.gps_speed);
        flipper = findViewById(R.id.flipper);

        // Valeurs par défaut de l'en-tête : jamais de donnée inventée.
        weatherTemp.setText(R.string.dash);
        weatherDesc.setText("");
        gpsSpeed.setText(R.string.dash);

        initUi();
        initSensors();
        initMedia();
        initSettings();
        initMain();
    }

    /** Interface, horloge, écran de veille. */
    protected abstract void initUi();

    /** GPS et météo. */
    protected abstract void initSensors();

    /** Musique. */
    protected abstract void initMedia();

    /** Réglages. */
    protected abstract void initSettings();

    /** Voiture 3D, applications, navigation, à propos. */
    protected abstract void initMain();

    /** Journal clair et toujours visible (jamais de catch vide). */
    protected void log(String message) {
        Log.i("Alaska", message);
    }

    @Override
    protected void onResume() {
        super.onResume();
        onResumeSensors();
    }

    @Override
    protected void onPause() {
        super.onPause();
        onPauseSensors();
    }

    /** Relance des capteurs quand l'écran revient (sans doublon). */
    protected void onResumeSensors() {
    }

    /** Pause des capteurs quand l'écran part. */
    protected void onPauseSensors() {
    }

    protected void logError(String message, Throwable error) {
        Log.e("Alaska", message, error);
    }

    @Override
    public void onBackPressed() {
        // Retour sur l'écran d'accueil, jamais de fermeture du launcher.
        if (flipper != null && flipper.getDisplayedChild() != 0) {
            flipper.setDisplayedChild(0);
        }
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
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }
}
