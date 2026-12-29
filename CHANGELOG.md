# Changelog

Alle nennenswerten Änderungen an **HA Magic Mirror** werden in dieser Datei dokumentiert.

## [v0.4.1] - 2026-12-29

### Hinzugefügt
- **Widget-Theme-System (`Classic` & `Material Expressive`):**
  - Globales Theme wählbar über Web-UI (`:8080`) und ESPHome Select-Entity `Widget Theme` (`widget_theme`); pro Widget überschreibbar über `options["theme"]`.
  - `Material Expressive`-Variante für **Uhr**, **Werte (`VALUE`)**, **Wetter**, **Licht**, **Media-Player** (inkl. Play/Pause Shape-Morphing) und **Timer** – kompatibel mit Schwarz-Weiß-, Farb- und Non-Touch-Modus.
- **Reinstall-Script:** `reinstall.sh` zur einfachen Neuinstallation per ADB (inkl. automatischer Filterung auf `device` und optionalem `--device-owner`).

## [v0.4.0] - 2026-12-29

### Hinzugefügt
- **OTA App-Updates via Home Assistant `update`-Entity (#26):**
  - `AppUpdater` mit automatischer GitHub-Releases-Prüfung (30 s nach Start & alle 12 h), APK-Download mit Fortschritt (`0–100 %`) und optionaler SHA-256-Prüfung.
  - Automatische 3-stufige Installation: **Device Owner (Silent)** → **Root (Silent)** → **Standard-Android Dialog**.
  - Automatischer Neustart nach dem Update (`MY_PACKAGE_REPLACED`-Receiver).
  - Optionale Device-Owner-Registrierung (`MirrorDeviceAdminReceiver`).
  - ESPHome Native API `update`-Entity (`app_update`) inkl. Fortschritt, Version, Release-Summary, `CHECK` & `UPDATE`.
  - Neue Update-Karte in der Web-UI (`:8080`) inkl. `/api/update`, `/api/update/check` und `/api/update/install`.
  - GitHub Actions Workflow (`.github/workflows/release.yml`) für signierte Releases inkl. SHA-256-Prüfsumme.
  - Optionale Release-Signatur via `keystore.properties` oder Umgebungsvariablen (Fallback auf `debug`).

## [v0.3.0] - 2026-12-29

### Hinzugefügt
- **Schwarz-Weiß- / Farbmodus:** Neuer Switch (`monochromeModeEnabled`, Standard: `true`) in der Web-UI (`:8080`) und als ESPHome-Entity `Black & White Mode` (`monochrome_mode`).
  - Bei aktiviertem Schwarz-Weiß-Modus bleibt die bisherige monochrome Smart-Mirror-Optik unverändert.
  - Im Farbmodus erhalten Widgets semantische Akzentfarben auf `#000000`:
    - **Wetter & Vorhersage:** Farbige Icons je nach Wetterlage (Sonne, Regen, Gewitter, Schnee, Nacht, Bewölkt).
    - **Licht:** Eingeschaltete Icons in warmem Gelb (`#FFD54F`).
    - **Action-Tiles:** Aktive Switches (`#FFD54F`), Szenen/Skripte/Buttons (`#4FC3F7`).
    - **Klima:** Heizen (`#FF8A65`), Kühlen (`#4FC3F7`), Ziel erreicht (`#81C784`).
    - **Timer:** Aktiv (`#4FC3F7`), pausiert (`#FFD54F`), dringend ≤ 10 s (`#FF7043`).
    - **Kalender / Countdown / Kamera / To-Do:** Dezente Icon-Farben.
    - **Sensor-Graphen:** Farbige Verlaufslinie (`#4FC3F7`).
  - Neue `LocalMonochromeMode`-CompositionLocal in `MirrorTheme.kt` als Grundlage für weitere farbige Widget-Varianten.
- **Touch- / Non-Touch-Modus:** Neuer Switch (`touchModeEnabled`, Standard: `true`) in der Web-UI (`:8080`) und als ESPHome-Entity `Touch Mode` (`touch_mode`).
  - Im Non-Touch-Modus werden interaktive Elemente ausgeblendet bzw. deaktiviert:
    - To-Do-Liste: Checkbox-Icons ausgeblendet, Zeilen nicht anklickbar.
    - Klima: `−` / `+`-Buttons ausgeblendet.
    - Media-Player: Wiedergabe-Buttons ausgeblendet.
    - Licht / Action-Tiles / Kamera-Zeilen: Klick-Interaktion deaktiviert (Kamera-Pop-up über HA/Events bleibt aktiv).
    - Benachrichtigungen & Important-Modals: `✕`-Schließen-Button ausgeblendet, Klick-Dismiss deaktiviert.

### Geändert
- Migration der Benutzeroberfläche auf Jetpack Compose (`3a723c6`).
- Gradle-Konfiguration aktualisiert (`c3ab932`).

## [v0.2.0]

### Hinzugefügt
- Hardware Screen Power & Soft Power Steuerung.
- Timer- & Timer-Listen-Widgets.
- Audio-Durchsagen (`AnnouncementPlayer`) & Chime-Sound für wichtige Benachrichtigungen (`/api/play-audio`, `/api/play-audio-url`).
- Layout-Profile (`Alltag`, `Morgen`, `Nacht`).
- Live-Web-UI (`:8080`) und erweiterte Widget-Optionen.
- ESPHome Native API Server (Port `6053`) mit Noise-Verschlüsselung, mDNS-Discovery und Home-Assistant-Steuerung.
