#!/usr/bin/env bash
# export_yolo.sh — (re)génère un modèle de détection YOLO11 en LiteRT (.tflite)
# et le dépose dans app/src/main/assets/. À lancer depuis le devcontainer.
#
# Usage : bash tools/export_yolo.sh [model]   (model par défaut : yolo11n)
#   ex.  bash tools/export_yolo.sh yolo11m    → app/src/main/assets/yolo11m_float32.tflite
#
# Prérequis : un venv Ultralytics dans ~/.venvs/ultralytics (créé une fois — voir
# le bloc d'install plus bas si absent). Le travail se fait dans tools/yolo-work/
# (ignoré, jetable). Réseau requis au premier run (téléchargement de <model>.pt).
set -euo pipefail

MODEL="${1:-yolo11n}"
VENV="$HOME/.venvs/ultralytics"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="$ROOT/tools/yolo-work"
ASSETS="$ROOT/app/src/main/assets"

# --- venv Ultralytics (création paresseuse) --------------------------------
if [[ ! -x "$VENV/bin/yolo" ]]; then
  echo ">> venv Ultralytics absent, création dans $VENV"
  python3 -m venv "$VENV"   # nécessite python3-venv (apt) dans le conteneur
  "$VENV/bin/pip" install --upgrade pip -q
  "$VENV/bin/pip" install -q ultralytics
  # Ultralytics tire opencv-python (GUI, réclame libxcb absente du conteneur) → headless.
  "$VENV/bin/pip" uninstall -y -q opencv-python opencv-contrib-python 2>/dev/null || true
  "$VENV/bin/pip" install -q opencv-python-headless
fi

# --- Export ---------------------------------------------------------------
mkdir -p "$WORK"
cd "$WORK"
echo ">> Export $MODEL → tflite (float32) dans $WORK"
"$VENV/bin/yolo" export model="$MODEL.pt" format=tflite

# L'export produit un dossier <model>_saved_model/ contenant plusieurs variantes.
# On veut le float32 du modèle demandé ; on prend le premier qui matche.
SRC="$(find "$WORK" -path "*${MODEL}_saved_model*" -name '*float32.tflite' | head -1)"
if [[ -z "$SRC" ]]; then
  echo "!! ${MODEL}_float32.tflite introuvable après export. Contenu :" >&2
  find "$WORK" -name '*.tflite' >&2
  exit 1
fi

mkdir -p "$ASSETS"
cp "$SRC" "$ASSETS/${MODEL}_float32.tflite"
echo ">> Déposé : $ASSETS/${MODEL}_float32.tflite ($(du -h "$ASSETS/${MODEL}_float32.tflite" | cut -f1))"
