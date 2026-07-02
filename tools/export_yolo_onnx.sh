#!/usr/bin/env bash
# export_yolo_onnx.sh — (re)génère un modèle YOLO11 au format ONNX (opset 12, compatible
# WebGPU/onnxruntime-web) et le dépose dans web/public/models/. À lancer depuis le devcontainer.
#
# Usage : bash tools/export_yolo_onnx.sh [model]   (model par défaut : yolo11s)
#   ex.  bash tools/export_yolo_onnx.sh yolo11n    → web/public/models/yolo11n.onnx
#
# Réutilise le venv Ultralytics de tools/export_yolo.sh (~/.venvs/ultralytics), créé au besoin.
# ⚠️ ONNX sort les coords en pixels de 640 (le TFLite les normalisait) — géré par detector.ts.
set -euo pipefail

MODEL="${1:-yolo11s}"
VENV="$HOME/.venvs/ultralytics"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="$ROOT/tools/yolo-work"
MODELS="$ROOT/web/public/models"

# --- venv Ultralytics (création paresseuse, identique à export_yolo.sh) ------
if [[ ! -x "$VENV/bin/yolo" ]]; then
  echo ">> venv Ultralytics absent, création dans $VENV"
  python3 -m venv "$VENV"   # nécessite python3-venv (apt) dans le conteneur
  "$VENV/bin/pip" install --upgrade pip -q
  "$VENV/bin/pip" install -q ultralytics onnx onnxslim
  # Ultralytics tire opencv-python (GUI, réclame libxcb absente du conteneur) → headless.
  "$VENV/bin/pip" uninstall -y -q opencv-python opencv-contrib-python 2>/dev/null || true
  "$VENV/bin/pip" install -q opencv-python-headless
fi

# --- Export ONNX -----------------------------------------------------------
mkdir -p "$WORK"
cd "$WORK"
echo ">> Export $MODEL → ONNX (opset 12) dans $WORK"
"$VENV/bin/yolo" export model="$MODEL.pt" format=onnx opset=12

# L'export vient d'écrire dans le cwd ($WORK) — chemin direct, pas de find dans
# yolo-work/ (partagé avec l'export TFLite qui produit des ONNX intermédiaires).
SRC="$WORK/${MODEL}.onnx"
if [[ ! -f "$SRC" ]]; then
  echo "!! ${MODEL}.onnx introuvable après export. Contenu :" >&2
  find "$WORK" -name '*.onnx' >&2
  exit 1
fi

mkdir -p "$MODELS"
cp "$SRC" "$MODELS/${MODEL}.onnx"
echo ">> Déposé : $MODELS/${MODEL}.onnx ($(du -h "$MODELS/${MODEL}.onnx" | cut -f1))"
echo ">> Rappel : main.ts charge '/models/yolo11s.onnx' par défaut (adapter si autre modèle)."
