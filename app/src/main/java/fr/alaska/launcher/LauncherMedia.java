package fr.alaska.launcher;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Couche musique : titre, artiste, pochette et contrôles de l'application en cours.
 * Nécessite l'autorisation « Accès aux notifications » (écran d'aide intégré).
 */
public abstract class LauncherMedia extends LauncherSensors {

    protected ImageView musicCover;
    protected TextView musicTitle;
    protected TextView musicArtist;
    protected TextView musicHint;
    protected ImageButton btnPlay;
    protected ImageButton btnPrev;
    protected ImageButton btnNext;

    private SeekBar musicSeek;
    private boolean userSeeking;
    private long knownDuration;

    private MediaController currentController;
    private boolean mediaBound;
    private boolean autoResumeDone;
    private boolean pendingPlayOnce;

    /** Rafraîchissement régulier de la carte musique (léger, toutes les 2 s). */
    private final Runnable refreshLoop = new Runnable() {
        @Override
        public void run() {
            refreshMusic();
            updateSeekPosition();
            main.postDelayed(this, 2000L);
        }
    };

    @Override
    protected void initMedia() {
        musicCover = findViewById(R.id.music_cover);
        musicTitle = findViewById(R.id.music_title);
        musicArtist = findViewById(R.id.music_artist);
        musicHint = findViewById(R.id.music_hint);
        btnPlay = findViewById(R.id.btn_play);
        btnPrev = findViewById(R.id.btn_prev);
        btnNext = findViewById(R.id.btn_next);

        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MediaController controller = currentController;
                if (controller == null || controller.getPlaybackState() == null) {
                    // Aucune session : relance la dernière application musicale connue.
                    if (launchLastMediaApp()) {
                        return;
                    }
                    openMusicPermissionScreen();
                    return;
                }
                PlaybackState state = controller.getPlaybackState();
                if ((state.getState() & PlaybackState.STATE_PLAYING) != 0) {
                    controller.getTransportControls().pause();
                    btnPlay.setImageResource(android.R.drawable.ic_media_play);
                } else {
                    controller.getTransportControls().play();
                    btnPlay.setImageResource(android.R.drawable.ic_media_pause);
                }
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        refreshMusic();
                    }
                }, 400L);
            }
        });
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentController != null) {
                    currentController.getTransportControls().skipToPrevious();
                } else {
                    openMusicPermissionScreen();
                }
            }
        });
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentController != null) {
                    currentController.getTransportControls().skipToNext();
                } else {
                    openMusicPermissionScreen();
                }
            }
        });

        // Carte musique cliquable : ouvre l'application en cours (standard Kesh Car).
        findViewById(R.id.music_card).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MediaController controller = currentController;
                if (controller != null && launchApp(controller.getPackageName())) {
                    return;
                }
                if (!launchLastMediaApp()) {
                    openMusicPermissionScreen();
                }
            }
        });

        // Barre de progression : position réelle de la session, seek au relâché.
        musicSeek = findViewById(R.id.music_seek);
        musicSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                userSeeking = false;
                MediaController controller = currentController;
                if (controller != null && knownDuration > 0L) {
                    controller.getTransportControls().seekTo(
                            bar.getProgress() * knownDuration / bar.getMax());
                }
            }
        });

        NotificationListener.onSessionsChanged = new Runnable() {
            @Override
            public void run() {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshMusic();
                    }
                });
            }
        };
        mediaBound = true;
        main.post(refreshLoop);
        refreshMusic();
        scheduleMusicResume();
    }

    /**
     * Reprise musique au démarrage de la voiture (technique de Kesh Car) :
     * si aucune session n'est active quelques secondes après le lancement,
     * ouvre la dernière application musicale utilisée.
     */
    private void scheduleMusicResume() {
        if (autoResumeDone || !prefs.getBoolean("resume_music", true)) {
            return;
        }
        autoResumeDone = true;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (currentController == null) {
                    launchLastMediaApp();
                }
            }
        }, 4000L);
    }

    /** Ouvre la dernière application musicale connue et reprendra la lecture ; faux si aucune. */
    protected boolean launchLastMediaApp() {
        String pkg = prefs.getString("last_media_pkg", "");
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        boolean opened = launchApp(pkg);
        pendingPlayOnce = opened;
        return opened;
    }

    /** Ouvre une application par son nom de paquet ; faux si indisponible. */
    protected boolean launchApp(String packageName) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(packageName);
            if (intent == null) {
                return false;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(intent);
            return true;
        } catch (Exception e) {
            logError("Ouverture impossible : " + packageName, e);
            return false;
        }
    }

    @Override
    protected void onResumeSensors() {
        if (mediaBound) {
            refreshMusic();
        }
    }

    @Override
    protected void onPauseSensors() {
        // Rien à arrêter : le service d'écoute continue en arrière-plan.
    }

    /** Lit les sessions actives et met à jour la carte musique. */
    protected void refreshMusic() {
        MediaSessionManager manager = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
        if (manager == null) {
            showNoMusic(getString(R.string.dash), "");
            return;
        }
        try {
            java.util.List<MediaController> sessions =
                    manager.getActiveSessions(NotificationListener.componentName(this));
            MediaController best = null;
            for (MediaController controller : sessions) {
                if (controller.getMetadata() == null) {
                    continue;
                }
                if (best == null || isPlaying(controller)) {
                    best = controller;
                    if (isPlaying(controller)) {
                        break;
                    }
                }
            }
            currentController = best;
            if (best == null) {
                showNoMusic(getString(R.string.music_none), "");
                return;
            }
            prefs.edit().putString("last_media_pkg", best.getPackageName()).apply();
            // Reprise réelle : une fois l'application relancée, on envoie PLAY.
            if (pendingPlayOnce) {
                pendingPlayOnce = false;
                PlaybackState state = best.getPlaybackState();
                if (state == null || state.getState() != PlaybackState.STATE_PLAYING) {
                    best.getTransportControls().play();
                }
            }
            MediaMetadata meta = best.getMetadata();
            String title = stringOr(meta.getString(MediaMetadata.METADATA_KEY_TITLE), getString(R.string.music_none));
            String artist = stringOr(meta.getString(MediaMetadata.METADATA_KEY_ARTIST), "");
            musicTitle.setText(title);
            musicArtist.setText(artist);
            musicHint.setVisibility(View.GONE);
            Bitmap art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) {
                art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (art != null) {
                int target = getResources().getDisplayMetrics().densityDpi / 2;
                musicCover.setImageBitmap(Bitmap.createScaledBitmap(art, target, target, true));
            } else {
                musicCover.setImageResource(android.R.drawable.ic_media_play);
            }
            boolean playing = isPlaying(best);
            btnPlay.setImageResource(playing
                    ? android.R.drawable.ic_media_pause
                    : android.R.drawable.ic_media_play);

            long duration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
            knownDuration = duration;
            if (duration > 0L) {
                musicSeek.setVisibility(View.VISIBLE);
                musicSeek.setMax((int) Math.min(duration, Integer.MAX_VALUE));
                if (!userSeeking) {
                    musicSeek.setProgress((int) Math.min(estimatedPosition(best, duration),
                            Integer.MAX_VALUE));
                }
            } else {
                musicSeek.setVisibility(View.GONE);
            }
        } catch (SecurityException e) {
            logError("Accès aux notifications non accordé", e);
            showNoMusic(getString(R.string.music_permission_needed), "");
        } catch (Exception e) {
            logError("Lecture de la musique impossible", e);
            showNoMusic(getString(R.string.music_none), "");
        }
    }

    private void showNoMusic(String title, String artist) {
        currentController = null;
        musicTitle.setText(title);
        musicArtist.setText(artist);
        musicCover.setImageResource(R.drawable.ic_music_placeholder);
        btnPlay.setImageResource(android.R.drawable.ic_media_play);
        musicHint.setVisibility(View.VISIBLE);
        knownDuration = 0L;
        if (musicSeek != null) {
            musicSeek.setVisibility(View.GONE);
        }
    }

    /**
     * Position de lecture estimée : dernière position de la session + temps écoulé
     * depuis cette mise à jour, pondéré par la vitesse de lecture (technique des
     * contrôleurs média Android).
     */
    private long estimatedPosition(MediaController controller, long duration) {
        PlaybackState state = controller.getPlaybackState();
        if (state == null) {
            return 0L;
        }
        long position = state.getPosition();
        long age = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
        if (isPlaying(controller) && age > 0L) {
            position += (long) (age * state.getPlaybackSpeed());
        }
        return Math.max(0L, Math.min(position, duration));
    }

    /** Avance la barre de progression sans recharger toute la carte. */
    private void updateSeekPosition() {
        if (musicSeek == null || userSeeking
                || musicSeek.getVisibility() != View.VISIBLE || knownDuration <= 0L) {
            return;
        }
        MediaController controller = currentController;
        if (controller == null) {
            return;
        }
        musicSeek.setProgress((int) Math.min(estimatedPosition(controller, knownDuration),
                Integer.MAX_VALUE));
    }

    private boolean isPlaying(MediaController controller) {
        PlaybackState state = controller.getPlaybackState();
        return state != null && state.getState() == PlaybackState.STATE_PLAYING;
    }

    private String stringOr(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    /** Ouvre l'écran Android qui autorise Alaska à lire la musique. */
    protected void openMusicPermissionScreen() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            logError("Écran d'autorisation musique indisponible", e);
        }
    }
}
