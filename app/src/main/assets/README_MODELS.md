# Modèles (à déposer ici)

Ce dossier `assets/` doit contenir le modèle de détection. Il est ignoré par git
(voir `.gitignore`) car volumineux.

## Détection (requis) — YOLO11n en LiteRT

Le fichier attendu par défaut est **`yolo11m_float32.tflite`** (cf défaut de
`ObjectDetector`). yolo11n fonctionne aussi mais est jugé trop imprécis en réel.

**Méthode automatisée (devcontainer)** — recommandée :

```bash
bash tools/export_yolo.sh yolo11m   # ou yolo11n / yolo11s / yolo11l
```

Le script crée au besoin un venv `~/.venvs/ultralytics`, exporte le modèle et le copie
ici. ⚠️ Il installe `opencv-python-headless` (la variante GUI tirée par Ultralytics exige
`libxcb.so.1`, absente du conteneur sans écran).

**Méthode manuelle** (hors conteneur, ou pour la variante int8) :

```bash
pip install ultralytics opencv-python-headless
yolo export model=yolo11n.pt format=tflite          # produit yolo11n_float32.tflite
# variante plus rapide / plus légère :
yolo export model=yolo11n.pt format=tflite int8=True # produit yolo11n_int8.tflite
```
puis copiez le `.tflite` dans `app/src/main/assets/`.

### INT8 : deux saveurs

Un export « int8 » peut avoir deux types d'I/O — c'est ce qui compte pour le code,
pas les poids internes :

- **I/O float32** (défaut Ultralytics) : l'entrée/sortie restent en float, la
  quantification est interne. → **Aucun changement de code** : déposez le fichier et
  utilisez `ModelPrecision.FLOAT32` (déjà le défaut). Vous gagnez en taille/vitesse.
- **I/O int8** (full-integer) : l'entrée/sortie sont en int8. → Utilisez
  `ModelPrecision.INT8` et fournissez les paramètres de quantification (l'API LiteRT
  2.1.0 ne les expose pas à l'exécution).

`ObjectDetector` choisit automatiquement INT8 si le nom du fichier contient `int8`.
Pour le mode INT8, **lisez les vrais paramètres** de votre modèle :

```python
# pip install ai-edge-litert
from ai_edge_litert.interpreter import Interpreter
it = Interpreter(model_path="yolo11n_int8.tflite")
print("IN ", it.get_input_details()[0]["dtype"],  it.get_input_details()[0]["quantization"])
print("OUT", it.get_output_details()[0]["dtype"], it.get_output_details()[0]["quantization"])
# quantization = (scale, zero_point). dtype int8 -> mode INT8 ; float32 -> mode FLOAT32.
```

Puis passez-les à `ObjectDetector(..., precision = ModelPrecision.INT8,
inputScale = …, inputZeroPoint = …, outputScale = …, outputZeroPoint = …)`.

## Description (français) — Gemma 3n via MediaPipe

La description de scène utilise **Gemma 3n** multimodal (`Gemma3nDescriber`), seul
moteur depuis le passage mono-moteur. À faire :

1. Téléchargez un bundle Gemma 3n multimodal (`.task`, variante **E2B** recommandée
   pour la rapidité) depuis la communauté LiteRT sur Hugging Face.
2. Le modèle est trop gros pour `assets/` : poussez-le sur l'appareil, dans le dossier
   de fichiers externes de l'app (chemin attendu par `CameraViewModel`) :
   ```bash
   adb push gemma-3n-E2B-it-int4.task \
     /sdcard/Android/data/com.camcam/files/gemma-3n.task
   ```
   (Ou copiez-le depuis l'app vers `getExternalFilesDir(null)/gemma-3n.task`.)

Note : l'API MediaPipe LLM Inference est en mode maintenance (migration vers
LiteRT-LM) ; elle fonctionne mais est marquée dépréciée.
