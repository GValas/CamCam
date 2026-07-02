#!/usr/bin/env bash
# run.sh — cycle de déploiement CamCam sur le S25 (devcontainer, ADB sans fil).
#
# Usage :
#   ./run.sh pair <IP:PORT_PAIR>     # une seule fois : appairage (demande le code à 6 chiffres)
#   ./run.sh <IP:PORT_DEBUG>         # connect + build + install + lancement + logcat
#   ./run.sh                         # idem, en réutilisant un appareil déjà connecté
#
# Variables d'env utiles :
#   SKIP_BUILD=1   # ne pas rebâtir l'APK (réinstalle l'existant)
#   NO_LOGCAT=1    # ne pas suivre les logs après lancement
set -euo pipefail

# ./gradlew et le chemin de l'APK sont relatifs à la racine du repo.
cd "$(dirname "${BASH_SOURCE[0]}")"

PKG="com.camcam"
ACT=".MainActivity"

# --- Mode appairage --------------------------------------------------------
if [[ "${1:-}" == "pair" ]]; then
  [[ -n "${2:-}" ]] || { echo "Usage: ./run.sh pair <IP:PORT_PAIR>" >&2; exit 1; }
  echo ">> Appairage avec $2 (entrer le code à 6 chiffres affiché sur le S25)"
  adb pair "$2"
  echo ">> Appairage terminé. Relance : ./run.sh <IP:PORT_DEBUG>"
  exit 0
fi

# --- Connexion -------------------------------------------------------------
if [[ -n "${1:-}" ]]; then
  echo ">> Connexion à $1"
  adb connect "$1"
fi

# Vérifie qu'au moins un appareil est réellement en ligne.
if ! adb devices | grep -qw "device"; then
  echo "!! Aucun appareil ADB en ligne." >&2
  echo "   Première fois ?  ./run.sh pair <IP:PORT_PAIR>  puis  ./run.sh <IP:PORT_DEBUG>" >&2
  exit 1
fi

# --- Build + install -------------------------------------------------------
if [[ "${SKIP_BUILD:-}" == "1" ]]; then
  echo ">> SKIP_BUILD=1 : installation de l'APK existant"
  adb install -r app/build/outputs/apk/debug/app-debug.apk
else
  echo ">> Build + installation (installDebug)"
  ./gradlew installDebug
fi

# --- Lancement -------------------------------------------------------------
echo ">> Lancement de $PKG$ACT"
adb shell am start -n "$PKG/$ACT"

# --- Logcat ----------------------------------------------------------------
if [[ "${NO_LOGCAT:-}" == "1" ]]; then
  echo ">> NO_LOGCAT=1 : terminé."
  exit 0
fi

echo ">> Logcat (Ctrl-C pour quitter)…"
# Laisse le process démarrer avant de filtrer sur son PID.
PID=""
for _ in $(seq 1 10); do
  PID="$(adb shell pidof "$PKG" | tr -d '\r')"
  [[ -n "$PID" ]] && break
  sleep 0.5
done

if [[ -n "$PID" ]]; then
  adb logcat --pid="$PID"
else
  echo "!! PID introuvable, logcat global filtré sur le tag de l'app." >&2
  adb logcat | grep -i "camcam"
fi
