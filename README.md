# Alaska

Launcher Android open source pour autoradio, moderne et épuré façon Tesla.
Conçu pour les autoradios modestes (F9212A, écran 1024×600, 4× Cortex-A7, 1 Go de RAM).

## Fonctionnalités

- **Accueil** : voiture 3D (VW Golf IV) sur plateau tournant — rotation auto, rotation au doigt
  avec inertie, couleur modifiable, rendu plafonné à 30 i/s, tout embarqué (100 % hors ligne)
- **Carte satellite** : imagerie satellite Esri, position GPS en direct, itinéraires OSRM
  (appui long = destination)
- **En-tête** : heure, date, météo réelle (Open-Meteo), vitesse GPS réelle — « -- » si donnée absente
- **Musique** : titre, artiste, pochette, lecture/pause/précédent/suivant via les sessions média
  (autorisation « Accès aux notifications » à accorder une fois, écran d'aide intégré)
- **Applications** : grille de toutes les apps installées, lancement au toucher
- **Réglages** : couleur de la voiture, qualité 3D, thème clair/sombre, écran de veille,
  application GPS préférée, ville de secours pour la météo
- **Écran de veille** discret après inactivité réglable
- **À propos** : version et crédits

## Personnalisation « client »

Toutes les valeurs spécifiques sont regroupées dans
`app/src/main/java/fr/alaska/launcher/ClientConfig.java` (nom, version, véhicule,
couleur par défaut, ville par défaut) et `app/src/main/assets/golf.html` (modèle 3D).

## Compilation

L'APK est compilé automatiquement par GitHub Actions à chaque push
(voir `.github/workflows/build.yml`) : onglet **Actions** → dernier run → **Artifacts**.

En local : `gradle assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`

## Installation sur l'autoradio

1. Copiez `app-debug.apk` sur une clé USB et installez-le (sources inconnues autorisées)
2. Appuyez sur « Accueil » → **Alaska** → « Toujours »
3. Pour revenir à l'ancien launcher : Réglages → Applications → launcher d'origine → « Définir par défaut »

## Technique

- Java pur, aucune dépendance (ni AndroidX, ni Google Play Services)
- AGP 7.4.2, Gradle 7.5, compileSdk 33, targetSdk 29, minSdk 23, JDK 17
- three.js r128 (MIT) et Leaflet 1.9.4 (BSD-2) embarqués dans `assets/`
- Météo : Open-Meteo · Imagerie satellite : Esri World Imagery · Itinéraires : OSRM

## Licence

MIT
