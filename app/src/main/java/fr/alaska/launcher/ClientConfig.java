package fr.alaska.launcher;

/**
 * Toutes les valeurs qui changent d'un client à l'autre.
 * Pour refaire le launcher pour un nouveau client : modifier uniquement cette classe,
 * et regénérer les images avec tools/render_car.py.
 */
public final class ClientConfig {

    /** Nom affiché de l'application. */
    public static final String APP_NAME = "Alaska";

    /** Nom du paquet (identifiant unique de l'app). */
    public static final String PACKAGE_NAME = "fr.alaska.launcher";

    /** Version affichée dans « À propos ». */
    public static final String VERSION = "1.0";

    /** Véhicule du client. */
    public static final String VEHICULE = "Volkswagen Golf IV 2001";

    /** Nom court du véhicule, affiché dans l'en-tête. */
    public static final String VEHICULE_COURT = "Golf IV";

    /** Modèle d'autoradio cible. */
    public static final String AUTORADIO = "F9212A (1024x600)";

    /** Couleur par défaut de la voiture (gris ardoise foncé). */
    public static final String COULEUR_PAR_DEFAUT = "#4A5A62";

    /** Nombre d'images du plateau tournant (1 tour complet). */
    public static final int TURNTABLE_FRAMES = 36;

    /** Ville de secours pour la météo si le GPS n'a jamais fonctionné. */
    public static final String METEO_VILLE_PAR_DEFAUT = "";

    private ClientConfig() {
    }
}
