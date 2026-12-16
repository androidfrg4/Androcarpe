package fr.alaska.launcher;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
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

    private MediaController currentController;
    private boolean mediaBound;

    /** Rafraîchissement régulier de la carte musique (léger, toutes les 2 s). */
    private final Runnable refreshLoop = new Runnable() {
        @Override
        public void run() {
            refreshMusic();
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
