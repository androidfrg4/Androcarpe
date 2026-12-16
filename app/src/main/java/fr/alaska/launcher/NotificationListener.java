package fr.alaska.launcher;

import android.content.ComponentName;
import android.media.session.MediaController;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Vrai service d'écoute des notifications : il récupère les sessions musicales
 * (titre, artiste, pochette, contrôles) de toutes les applications musicales.
 * À activer une fois dans Réglages Android > Accès aux notifications.
 */
public class NotificationListener extends NotificationListenerService {

    /** Sessions musicales actives, lues par l'interface. */
    public static final List<MediaController> SESSIONS = new CopyOnWriteArrayList<>();

    /** Prévenu par l'interface quand la liste change. */
    public static volatile Runnable onSessionsChanged;

    @Override
    public void onListenerConnected() {
        log("Service musique connecté");
        refresh(getActiveSessions(null));
    }

    @Override
    public void onActiveSessionsChanged(List<MediaController> controllers) {
        refresh(controllers);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        refresh(getActiveSessions(null));
    }

    @Override
    public void onDestroy() {
        SESSIONS.clear();
        super.onDestroy();
    }

    private void refresh(List<MediaController> controllers) {
        SESSIONS.clear();
        if (controllers != null) {
            for (MediaController controller : controllers) {
                if (controller.getMetadata() != null) {
                    SESSIONS.add(controller);
                }
            }
        }
        Runnable hook = onSessionsChanged;
        if (hook != null) {
            hook.run();
        }
    }

    private void log(String message) {
        android.util.Log.i("Alaska", message);
    }

    /** Composant de ce service, pour interroger MediaSessionManager depuis l'interface. */
    public static ComponentName componentName(android.content.Context context) {
        return new ComponentName(context, NotificationListener.class);
    }
}
