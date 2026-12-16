# HA Magic Mirror

Ressourcensparende Android-App (**ab Android 8.1 / API 27**) für einen Smart Mirror mit **Home Assistant** und **ESPHome Native API**.

![HA Magic Mirror Beispiel-Screenshot](docs/screenshot.png)

## Features & Architektur
- **Minimaler Ressourcenverbrauch:** Native Android Views + Kotlin (kein Jetpack Compose, kein AppCompat), ~**865 KB** Release-APK, ~**29 MB** RAM-Verbrauch.
- **Smart-Mirror-Optik:** Reiner `#000000`-Hintergrund, Immersive-Fullscreen-Kiosk-Modus (Systemleisten ausgeblendet, Bildschirm aktiv), konfigurierbare Uhr-Position, globale Schriftgrößen-Skalierung (`0.82×` / `1.0×` / `1.22×`) und **Burn-In-Schutz** (Pixel-Shift).
- **Home-App-fähig:** Kann direkt als Android-Launcher/Home-App festgelegt werden.
- **Material Design Icons:** Gebündelter MDI-Icon-Font (`mdi:*`) für alle Home-Assistant-Symbole.

## Unterstützte Entity-Darstellungen
Widgets können den 5 Zonen (`TOP_LEFT`, `TOP_RIGHT`, `CENTER`, `BOTTOM_LEFT`, `BOTTOM_RIGHT`) zugewiesen werden:

| Modus | Beschreibung |
| :--- | :--- |
| `AUTO` | Erkennt den passenden Typ automatisch anhand der Entity-ID |
| `VALUE` | Standard-Zeile mit Icon, Label und aktuellem Wert |
| `GRAPH` | 24h-Verlaufsgraph für numerische Sensoren (`/api/history/period`) mit Live-Updates |
| `WEATHER` | Aktuelles Wetter + 5-Tage-Vorhersage (`weather.get_forecasts`) |
| `CALENDAR_LIST` | Liste anstehender Termine (`calendar.*`) |
| `COUNTDOWN` | Relativer Countdown (*Heute*, *Morgen*, *in X Tagen*) für Kalender- & Datums-Entities |
| `TODO_LIST` | Offene Aufgaben + letzte 3 erledigte Einträge (`todo.*`), per Tap abhakbar |
| `MEDIA_PLAYER` | Cover, Titel, Interpret und Touch-Steuerung (Zurück, Play/Pause, Weiter) |
| `CLIMATE` | Ist-/Soll-Temperatur mit `−` / `+` Touch-Steuerung (`0,5°`-Schritte) |
| `LIGHT_TOGGLE` | Licht-Status mit Touch-Toggle (`light.*`) |
| `ACTION_TILE` | Touch-Kachel für `switch.*`, `scene.*`, `script.*`, `button.*` |
| `CAMERA_POPUP` | Zeigt bei Tap oder Event ein Live-Pop-up (inkl. Google-Nest-WebRTC & Snapshot-Fallback) |

---

## Einrichtung

### 1. Web-Interface (empfohlen)
Öffne im lokalen Netzwerk im Browser:
```text
http://<IP-DES-SPIEGELS>:8080
```
Dort kannst du bequem am PC/Handy:
- Home-Assistant-URL & Long-Lived Access Token hinterlegen
- Entities per Autovervollständigung aus Home Assistant laden und Zonen/Darstellungen zuweisen
- Display, Helligkeit, Uhrzeit, Uhr-Position, Schriftgröße, Nachrichten-Position und Pixel-Shift **live** steuern
- Die komplette Konfiguration als `.json`-Backup exportieren und wieder importieren

### 2. Einstellungen direkt am Spiegel
Durch einen **Long-Press** auf eine freie Fläche des Spiegels öffnet sich die lokale Einstellungsseite (inkl. Anzeige des ESPHome Encryption Keys).

---

## ESPHome-Integration (Steuerung & Benachrichtigungen)
Die App startet einen eigenen verschlüsselten **ESPHome Native API Server** (`Noise_NNpsk0_25519_ChaChaPoly_SHA256`) auf **Port `6053`** und meldet sich per mDNS (`_esphomelib._tcp.`) automatisch in Home Assistant.

Den **Encryption Key** findest du in den App-Einstellungen (Long-Press) oder im Web-Interface.

### Steuerbare Entities in Home Assistant
- **Light (`Mirror Display`):** Display ein-/ausschalten (mit Ein-/Ausschalt-Animation) & Helligkeit (`1–100 %`)
- **Switch (`Show Clock`):** Uhrzeit & Datum ein-/ausblenden
- **Switch (`Burn-In Protection`):** Pixel-Shift ein-/ausschalten
- **Select (`Clock Position`):** `TOP_LEFT`, `TOP_RIGHT`, `BOTTOM_LEFT`, `BOTTOM_RIGHT`, `CENTER`
- **Select (`Font Size`):** `Klein`, `Normal`, `Groß`
- **Select (`Message Position`):** `TOP`, `BOTTOM`
- **Sensoren:** `App RAM` (MB), `System Available RAM` (MB), `WiFi Signal` (dBm), `Battery` (%)

### Benachrichtigungen (`show_message`)
Über die Aktion `esphome.ha_magic_mirror_show_message` lassen sich Hinweise auf den Spiegel senden:

```yaml
action: esphome.ha_magic_mirror_show_message
data:
  text: "Waschmaschine ist fertig!"
  icon: "mdi:washing-machine"
  duration: "15"   # Optional in Sekunden; leer = bleibt bis zum Antippen
  type: "info"     # "info", "warning" (hervorgehoben) oder "important" (mittig)
```

---

## Build & Tests

Voraussetzungen: Android SDK (API 35) und JDK 17/21.

```bash
# Unit-Tests ausführen
./gradlew testDebugUnitTest

# Verkleinerte Release-APK bauen (app/build/outputs/apk/release/app-release.apk)
./gradlew assembleRelease
```
