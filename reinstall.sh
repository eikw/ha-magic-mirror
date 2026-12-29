#!/usr/bin/env bash
set -euo pipefail

PKG="com.example.hamagicmirror"
ACTIVITY="${PKG}/.ui.MirrorActivity"
ADMIN_RECEIVER="${PKG}/.update.MirrorDeviceAdminReceiver"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ -f "${SCRIPT_DIR}/app-release.apk" ]]; then
  APK="${SCRIPT_DIR}/app-release.apk"
else
  APK="$(find "${SCRIPT_DIR}" -maxdepth 1 -name "*.apk" -print -quit)"
fi

if [[ -z "${APK:-}" || ! -f "${APK}" ]]; then
  echo "Fehler: Keine APK-Datei im Ordner ${SCRIPT_DIR} gefunden."
  exit 1
fi

if ! command -v adb >/dev/null 2>&1; then
  echo "Fehler: adb ist nicht installiert oder nicht im PATH."
  exit 1
fi

SET_DEVICE_OWNER=false
SERIAL="${ANDROID_SERIAL:-}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --device-owner)
      SET_DEVICE_OWNER=true
      shift
      ;;
    -s|--serial)
      SERIAL="${2:-}"
      shift 2
      ;;
    *)
      echo "Unbekanntes Argument: $1"
      exit 1
      ;;
  esac
done

if [[ -z "${SERIAL}" ]]; then
  mapfile -t ONLINE_DEVICES < <(adb devices | awk 'NR>1 && $2=="device" {print $1}')
  if [[ ${#ONLINE_DEVICES[@]} -eq 0 ]]; then
    echo "Fehler: Kein online Android-Gerät per adb gefunden."
    adb devices
    exit 1
  elif [[ ${#ONLINE_DEVICES[@]} -gt 1 ]]; then
    echo "Fehler: Mehrere online Geräte gefunden. Bitte mit -s <SERIAL> auswählen:"
    printf '  %s\n' "${ONLINE_DEVICES[@]}"
    exit 1
  fi
  SERIAL="${ONLINE_DEVICES[0]}"
fi

ADB=(adb -s "${SERIAL}")

echo "Verwende Gerät: ${SERIAL}"
echo "Verwende APK:   ${APK}"

echo "1/3 Entferne alte Version (${PKG})..."
"${ADB[@]}" uninstall "${PKG}" >/dev/null 2>&1 || echo "  (App war noch nicht installiert – übersprungen)"

echo "2/3 Installiere neue Version..."
"${ADB[@]}" install -r "${APK}"

if [[ "${SET_DEVICE_OWNER}" == true ]]; then
  echo "    Setze Device Owner für stille OTA-Updates..."
  "${ADB[@]}" shell dpm set-device-owner "${ADMIN_RECEIVER}"
fi

echo "3/3 Starte App..."
"${ADB[@]}" shell am start -n "${ACTIVITY}"

echo "Fertig!"
