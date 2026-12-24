# Mein Equalizer

Android-App (ab Android 9): Musikplayer mit 10-Band-Equalizer, der auch auf andere Apps wirken kann. Dazu ein Widget zum Wechseln der Presets.

## APK bauen, ohne Computer (GitHub)

1. Bei jeder Änderung läuft unter „Actions“ „APK bauen“ von selbst.
2. Danach liegt `Mein-Equalizer.apk` unter „Releases“. Auf dem Handy herunterladen und antippen.

## APK bauen mit Android Studio

Ordner öffnen, Handy per USB verbinden, auf „Run“ tippen. Im Terminal: `./gradlew assembleRelease`, die Datei liegt dann in `app/build/outputs/apk/release/`.

## „Wirkt auf“

- **Nur hier:** Songs, die in dieser App laufen.
- **Erkannte Apps:** Apps, die Android ihre Wiedergabe melden. Die Musik-App nach dem Einschalten neu starten.
- **Alle Apps:** der ganze Ton des Handys. Android garantiert das nicht, je nach Gerät bleibt es ohne Wirkung.

Den Equalizer des Herstellers oder der Musik-App ausschalten, sonst wirken beide.

## Aufbau

- `Eq.java` Klangrechnung und Presets, `Fx.java` Effekt auf einer Audio-Sitzung
- `EqService.java` Player und Equalizer im Hintergrund, `EqWidget.java` Widget
- `MainActivity.java` zeigt `assets/index.html`, `Store.java` speichert Einstellungen

## Signatur

Neue Versionen lassen sich nur über die alte installieren, wenn beide mit demselben Schlüssel signiert sind. Der Schlüssel `app/mein-equalizer.jks` liegt absichtlich nicht im Repository. GitHub bekommt ihn als Secret `SIGNING_KEY` (Base64). Fehlt es, wird mit einem Wegwerf-Schlüssel signiert, und vor einem Update muss die alte Version deinstalliert werden.
