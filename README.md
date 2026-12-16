# Androcarpe

Launcher Android open source pour autoradios Android ("head units" chinoises type XY AUTO),
optimisé pour les écran 1024×600 et les petites configurations (1 Go RAM, 16 Go flash).

## Fonctionnalités

- Écran d'accueil plein écran paysage : horloge, date, batterie
- Grille de toutes les applications installées (icônes + noms)
- Dock d'applications favorites épinglables (appui long sur une app)
- Rafraîchissement automatique à l'installation / désinstallation d'apps
- Sans Google Play Services, sans AndroidX : ultra léger et rapide
- Compatible Android 5.0 (API 21) et supérieur

## Compilation

L'APK est compilé automatiquement par GitHub Actions à chaque push
(voir `.github/workflows/build.yml`) : ouvrez l'onglet **Actions**, cliquez sur le
dernier run et téléchargez l'artefact `Androcarpe-debug-apk`.

En local :

```bash
gradle assembleDebug
# APK : app/build/outputs/apk/debug/app-debug.apk
```

## Installation sur l'autoradio

1. Copiez `app-debug.apk` sur une clé USB ou envoyez-le via ADB :

```bash
adb connect <ip-autoradio>:5555
adb install app-debug.apk
```

2. Sur l'autoradio, appuyez sur « Accueil », choisissez **Androcarpe** puis « Toujours ».

## Licence

MIT
