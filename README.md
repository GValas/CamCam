# CamCam

Application Android (Kotlin) de **reconnaissance en temps réel** + **description de scène**,
**100% on-device** (offline, privé), pensée pour un **Samsung Galaxy S25**.

- **Détection temps réel** : objets / personnes détectés sur le flux caméra, avec
  boîtes englobantes et labels (LiteRT + YOLO11n, 80 classes COCO).
- **Description à la demande** : un bouton capture l'image et génère une phrase
  **en français** décrivant la scène (Gemma 3n multimodal via MediaPipe LLM Inference).

## Architecture

```
Caméra (CameraX)
  ├─ ImageAnalysis (flux live) ─► ObjectDetector (LiteRT/YOLO11n) ─► DetectionOverlay
  └─ ImageCapture (snapshot)   ─► Gemma3nDescriber (MediaPipe)    ─► DescriptionSheet
```

Tout tourne sur le téléphone. Aucun serveur, aucun appel réseau (hormis le
téléchargement initial des modèles).

## Structure du code

| Fichier | Rôle |
|---|---|
| `MainActivity.kt` | Point d'entrée, permission caméra, hôte Compose |
| `ui/CameraScreen.kt` | Aperçu CameraX + overlay + bouton + binding des use cases |
| `ui/CameraViewModel.kt` | Orchestration : détection live + description à la demande |
| `ui/DetectionOverlay.kt` | Dessin des boîtes (Canvas Compose), mapping FIT_CENTER |
| `ui/DescriptionSheet.kt` | Bottom sheet affichant la description |
| `detection/ObjectDetector.kt` | Inférence YOLO11 (LiteRT `CompiledModel`) + NMS |
| `detection/FrameUtils.kt` | Conversion `ImageProxy` → bitmap redressé |
| `detection/DetectionResult.kt`, `CocoLabels.kt` | Modèle de données + classes COCO |
| `describe/SceneDescriberApi.kt` | Interface commune de description |
| `describe/Gemma3nDescriber.kt` | Wrapper Gemma 3n / MediaPipe (français) |

## Démarrage

1. **Ouvrir dans Android Studio** (version récente, Koala+). Laisser Gradle se
   synchroniser ; si le wrapper manque, lancer `gradle wrapper` ou laisser Android
   Studio le régénérer.
2. **Déposer le modèle de détection** : voir `app/src/main/assets/README_MODELS.md`
   (export `yolo11n_float32.tflite` via Ultralytics).
3. **Brancher le Galaxy S25** (mode développeur + débogage USB) et lancer :
   ```bash
   ./gradlew installDebug
   ```
   ou bouton *Run* dans Android Studio.

## Environnement reproductible (devcontainer)

Un devcontainer fournit toute la chaîne de build (JDK 17, Android SDK, Gradle) sans
rien installer sur l'hôte. Voir `.devcontainer/`.

1. **Ouvrir dans le container** : VS Code → *Reopen in Container* (ou GitHub Codespaces).
   Au premier démarrage, `postCreateCommand` génère le wrapper Gradle.
2. **Builder** :
   ```bash
   ./gradlew assembleDebug      # produit app/build/outputs/apk/debug/app-debug.apk
   ```
3. **Installer / lancer sur le S25 via ADB sans fil** (le passthrough USB est pénible
   sous WSL2/Docker, le Wi-Fi est le chemin simple) :
   - Sur le S25 : *Options développeur → Débogage sans fil → activer*, puis *Associer
     l'appareil avec un code* (note l'IP\:port).
   - Dans le container :
     ```bash
     adb pair <IP-S25>:<port-pairing>     # une seule fois, entrer le code affiché
     adb connect <IP-S25>:<port-debug>
     ./gradlew installDebug                # déploie sur le téléphone
     ```

**Limites** : pas d'émulateur dans le container (lourd sous WSL2) — inutile ici de
toute façon, car la **description Gemini Nano (AICore)** et l'**accélération NPU**
n'existent que sur le **vrai S25**. Le container sert à *builder* ; on *teste* sur
l'appareil physique en Wi-Fi. L'édition Kotlin dans VS Code est moins riche qu'Android
Studio (autocomplétion/refactoring) — Android Studio reste préférable pour coder.

## La description en français

La description utilise **Gemma 3n** (multimodal) via MediaPipe LLM Inference
(`Gemma3nDescriber`), ce qui permet de **contrôler la langue (français)** et le prompt :

- prompt français + image passés à une session `LlmInference` avec
  `GraphOptions.enableVisionModality(true)` ;
- modèle `.task` à pousser sur l'appareil (voir `assets/README_MODELS.md`).

> **Historique** : l'app a un temps embarqué *deux* moteurs (ML Kit GenAI anglais +
> Gemma 3n français), d'où un APK ~187 Mo. Le choix étant fixé sur Gemma, ML Kit a été
> retiré. Le gain réel (~120 Mo, APK ~64 Mo) vient surtout de `abiFilters = arm64-v8a`
> dans `build.gradle.kts` : on ne garde que l'architecture du S25, pas les 4 ABIs.

## ✅ État / limites connues

- **Compilation vérifiée** : `./gradlew assembleDebug` passe avec AGP 8.7.3 / Kotlin
  2.1.0 / SDK 35 et toutes les dépendances résolues (CameraX, LiteRT, MediaPipe
  tasks-genai). Reste à valider le **runtime sur le S25 physique**.
- **API vérifiées par inspection des AAR** : MediaPipe `generateResponseAsync()` renvoie
  un `ListenableFuture` (awaité via `kotlinx-coroutines-guava`) ; LiteRT `TensorBuffer`
  expose `writeFloat`/`readFloat` et `writeInt8`/`readInt8` ; MediaPipe expose
  `LlmInferenceSession.addImage` + `GraphOptions.enableVisionModality`.
- **Détecteur double précision** : `ObjectDetector` gère `FLOAT32` et `INT8`. ⚠️ L'API
  LiteRT 2.1.0 n'expose pas les paramètres de quantification → pour l'INT8 full-integer,
  fournissez-les (voir `assets/README_MODELS.md`). Non testé à l'exécution.
- **Maintenance** : MediaPipe LLM Inference est déprécié (migration LiteRT-LM) mais
  fonctionnel ; `@file:Suppress("DEPRECATION")` dans `Gemma3nDescriber`.
- **APK ~64 Mo** (était 187) : ML Kit retiré + `abiFilters = arm64-v8a`.
- **Perf** : YOLO11n via GPU/NPU vise le temps réel ; si saccades, baisser la résolution
  d'analyse ou throttler (n'analyser qu'1 frame sur N).

## Portage web (PWA)

Un portage **web** (PWA 100 % on-device) vit dans [`web/`](./web/) — projet autonome
(Vite + TypeScript, indépendant du build Gradle). Voir [`web/README.md`](./web/README.md).

- **Détection** : YOLO11 via **ONNX Runtime Web** (WebGPU, repli WASM). Export ONNX :
  `bash tools/export_yolo_onnx.sh [model]` → `web/public/models/` (vs `tools/export_yolo.sh`
  qui sort le `.tflite` pour l'Android).
- **Description** : **texte seul** (Gemma 3 1B via MediaPipe GenAI Web), ancrée sur les objets
  détectés — le multimodal Gemma 3n (~2,9 Go) ne tient pas dans un onglet mobile. La vraie
  vision reste réservée à l'app native.
- **Tester sur le S25** : `cd web && npm run build && npx vite preview --port 5173 --host` (HTTPS
  auto-signé pour un contexte sécurisé), puis `https://<IP>:5173` sur le tél (ou `adb reverse`).

## Sources

- LiteRT for Android — https://developers.google.com/edge/litert/android
- MediaPipe LLM Inference (Gemma 3n) — https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android
- Exemple YOLO11 → LiteRT — https://github.com/gy6543721/LiteRT
