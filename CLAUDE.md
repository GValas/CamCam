# CLAUDE.md — CamCam

Contexte projet pour Claude Code. Lis aussi `README.md` et `app/src/main/assets/README_MODELS.md`.

## But

App Android **personnelle** (prototype) pour un **Samsung Galaxy S25**, **100 % on-device** :
1. **Détection temps réel** d'objets/personnes sur le flux caméra (boîtes + labels).
2. **Description d'une scène en une phrase**, **à la demande** (bouton, sur image figée).

Contraintes tranchées avec l'utilisateur : Kotlin natif, tout offline/privé, simplicité
avant propreté Play Store. Langue de travail : **français**.

## Architecture

```
CameraX
 ├─ ImageAnalysis (live) → ObjectDetector (LiteRT + YOLO11m) → DetectionOverlay
 └─ ImageCapture (snapshot) → SceneDescriberApi → DescriptionSheet
```
Pas de serveur, pas de réseau (hors téléchargement initial des modèles).
Caméra : bascule **avant/arrière (selfie)** + **zoom au pincement** (cf `CameraScreen.kt`).

## Deux cibles : Android (racine) + Web (`web/`)

Ce dépôt contient **deux projets** : l'app **Android/Kotlin à la racine** (ce fichier la décrit)
et un **portage web PWA autonome dans `web/`** (Vite + TypeScript, indépendant du Gradle racine).
Le web N'a PAS son propre CLAUDE.md → voir `web/README.md` + `web/README_MODELS.md`. Points clés
appris en le portant (détails complets en mémoire projet `web-test-setup`) :
- **Détection** : YOLO ONNX (ONNX Runtime Web, WebGPU). Export : `bash tools/export_yolo_onnx.sh`
  (≠ `tools/export_yolo.sh` qui sort le `.tflite` Android). Les deux réutilisent le même venv.
- **Description** : **texte seul** (Gemma 3 1B int8, MediaPipe GenAI Web) ancrée sur les hints
  YOLO — le multimodal Gemma 3n (~2,9 Go) déclenche « Array buffer allocation failed » dans un
  onglet mobile. ⚠️ MediaPipe Web n'applique PAS le template de chat Gemma → l'ajouter à la main
  (`<start_of_turn>user…`), sinon sorties incohérentes.
- **Tester** : build + `vite preview` sur **:5173** en **HTTPS auto-signé** (contexte sécurisé
  requis par caméra/WebGPU sur IP LAN), pas `npm run dev` (il casse sur l'import ORT `.mjs`).

## Stack (versions vérifiées, build OK)

AGP 8.7.3 · Kotlin 2.1.0 · compileSdk/targetSdk 35 · minSdk 26 · Compose (BOM 2024.12.01) ·
CameraX 1.4.1 · **LiteRT 2.1.0** · **MediaPipe tasks-genai + tasks-core 0.10.35** ·
coroutines 1.9.0 (+ `-guava`). Package/namespace : `com.camcam`.
ABI unique **arm64-v8a** (`abiFilters`, app perso S25). APK ~**152 Mo** (le modèle de
détection YOLO11m float32 embarqué pèse ~77 Mo ; voir Modèles).

## Fichiers clés

- `ui/CameraScreen.kt` — binding CameraX (Preview/ImageAnalysis/ImageCapture), FIT_CENTER.
  **Bascule avant/arrière** (`lensFacing` + re-bind via `LaunchedEffect`) et **zoom au
  pincement** (`rememberTransformableState` → `camera.cameraControl.setZoomRatio`). Le binding
  récupère l'objet `Camera` (via `ProcessCameraProvider.getInstance().await()`, d'où `-guava`).
- `ui/CameraViewModel.kt` — orchestration ; instancie `Gemma3nDescriber` (mono-moteur).
- `ui/DetectionOverlay.kt` — dessin des boîtes (coords normalisées → vue) ; param `mirrorX`
  pour la caméra avant (preview en miroir, frames d'analyse non → on flippe les boîtes en X).
- `detection/ObjectDetector.kt` — YOLO11 LiteRT, **double mode `ModelPrecision.FLOAT32/INT8`**, NMS.
  Défaut : **`yolo11m_float32.tflite`**, `confThreshold = 0.25` (yolo11n jugé trop imprécis en réel).
- `detection/FrameUtils.kt` — `ImageProxy.toUprightBitmap()`.
- `describe/SceneDescriberApi.kt` — interface commune (1 seule implé désormais).
- `describe/Gemma3nDescriber.kt` — Gemma 3n multimodal via MediaPipe (**français**).

## Build & run (depuis le devcontainer)

```bash
./gradlew assembleDebug          # build (APK dans app/build/outputs/apk/debug/)
adb -s <IP>:5555 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <IP>:5555 shell am start -n com.camcam/.MainActivity
adb -s <IP>:5555 logcat -d --pid=$(adb -s <IP>:5555 shell pidof com.camcam)
```

### Connexion ADB depuis ce devcontainer (⚠️ Docker Desktop) — méthode QUI MARCHE

Le devcontainer tourne dans la VM **`docker-desktop`** (DNS `192.168.65.7`), **séparée** de la
distro WSL2 Ubuntu. Conséquences vérifiées :
- `adb pair` (Wireless Debugging One UI) **échoue** depuis le conteneur :
  `protocol fault (couldn't read status message)` — le NAT casse le handshake TLS d'appairage.
- Le conteneur **ne peut pas** joindre un serveur ADB lancé dans la distro WSL2 (172.17.0.1:5037
  → refusé) ni l'hôte Windows (host.docker.internal en IPv6 injoignable).
- **Mais** le conteneur **atteint directement le LAN** (ex. le téléphone en `192.168.1.x`).

Procédure retenue (USB → bascule TCP/IP → connexion directe LAN) :
1. **S25** : désactiver **Blocage automatique** (Sécurité et confidentialité — il se **réactive
   tout seul après ~30 min**, re-vérifier) ; activer **Débogage USB** ; écran déverrouillé.
2. **Windows (PowerShell admin)** : `winget install usbipd` ; brancher l'USB ; `usbipd list` →
   noter le BUSID du Samsung ; `usbipd bind --busid X` ; `usbipd attach --wsl --busid X`.
   (Re-`attach` après chaque changement de mode USB / rebranchement : ça se dé-attache.)
3. **Distro WSL2 (Ubuntu, pas le conteneur)** : platform-tools (adb 37.x pour matcher) ;
   `sudo ./adb devices` doit montrer le S25 en `device` (interface ADB = `lsusb -t` → `Vendor
   Specific Class`, n'apparaît que si Blocage auto OFF + débogage ON). Puis `sudo ./adb tcpip 5555`.
4. **Conteneur** : `adb connect <IP_LAN_du_S25>:5555` → première fois `unauthorized`, **accepter
   la fenêtre RSA sur le tél** (« Toujours autoriser »), reconnecter → `device`. ✅
   Ensuite tout passe par `adb -s <IP>:5555 …` (install/push lisent le fichier côté conteneur).

**Export YOLO automatisé dans le conteneur** : `bash tools/export_yolo.sh [model]`
(défaut `yolo11n`, ex. `bash tools/export_yolo.sh yolo11m`) génère `<model>_float32.tflite`
et le dépose dans `assets/`. Le script crée au besoin un venv `~/.venvs/ultralytics`
(Python + Ultralytics). ⚠️ Ultralytics tire `opencv-python` (GUI, réclame `libxcb.so.1`
absente du conteneur) → installer `opencv-python-headless`. Travail jetable dans `tools/yolo-work/`.

**Raccourci `run.sh`** (connect + `installDebug` + lancement + logcat filtré sur le PID) :
```bash
./run.sh pair <IP:PORT_PAIR>     # une seule fois (code à 6 chiffres)
./run.sh <IP:PORT_DEBUG>         # déploiement complet
./run.sh                         # réutilise un appareil déjà connecté
# SKIP_BUILD=1 → réinstalle l'APK existant ; NO_LOGCAT=1 → s'arrête après lancement
```

## Modèles (non versionnés, voir README_MODELS.md)

- **Détection (requis)** : `yolo11m_float32.tflite` dans `assets/` (~77 Mo). Généré par
  `bash tools/export_yolo.sh yolo11m`. (yolo11n marchait mais imprécis en réel → passé à m.)
- **Description (français)** : `gemma-3n-E2B-it-int4.task` (~3,14 Go), dépôt HF gated
  `google/gemma-3n-E2B-it-litert-preview` (accepter la licence + token HF). Poussé sur le S25 :
  ```bash
  adb -s <IP>:5555 push gemma-3n.task /sdcard/Android/data/com.camcam/files/gemma-3n.task
  ```
  (Le moteur ML Kit/Gemini Nano anglais a été retiré — voir historique.)

## Faits API vérifiés (par inspection des .aar — ne pas re-deviner)

- **MediaPipe** `generateResponseAsync()` renvoie un `ListenableFuture` (Guava) → await via
  `kotlinx-coroutines-guava` (raison pour laquelle on garde cette dépendance).
- **LiteRT `TensorBuffer`** : `writeFloat`/`readFloat` **et** `writeInt8`/`readInt8`.
  `CompiledModel.create(AssetManager, name, Options)` ; `Options(Accelerator.GPU/CPU/NPU)`.
  ⚠️ **L'API n'expose PAS les params de quantification** → pour l'INT8 full-integer, ils sont
  passés à `ObjectDetector` (lire avec `ai_edge_litert.Interpreter`, cf README_MODELS).
- **MediaPipe** : `LlmInferenceSession.addImage(MPImage)` + `GraphOptions.enableVisionModality(true)` ;
  `MPImage`/`BitmapImageBuilder` viennent de **tasks-core** (pas transitif depuis tasks-genai).
  API LLM Inference **dépréciée** (migration LiteRT-LM) mais fonctionnelle → `@file:Suppress`.

## Gotchas connus

- **Devcontainer** : l'image base a un dépôt apt Yarn cassé (supprimé dans le Dockerfile) ;
  les volumes nommés sont root-owned → pré-création vscode dans le Dockerfile + `chown` au
  `postCreateCommand` (Gradle ET ~/.claude). Ne pas régresser.
- **APK ~152 Mo** : ~64 Mo de libs natives (réduit de 187→64 via `abiFilters = arm64-v8a` ; les
  4 ABIs pesaient ~165 Mo de `.so`) **+ ~77 Mo** pour `yolo11m_float32.tflite` embarqué. Retirer
  ML Kit n'avait gagné que ~0,5 Mo (wrapper AICore ; le poids vient des libs natives MediaPipe/
  LiteRT, `libllm_inference_engine_jni.so` ~25 Mo en arm64 seul). Pour alléger : `yolo11s` (~37 Mo).
- **YOLO INT8** : l'export `int8=True` d'Ultralytics garde souvent des **I/O float32** (quant
  interne) → garder `FLOAT32`, gain sans changement de code. INT8 mode = I/O int8 seulement.

## État / reste à faire

- ✅ Tout **compile** (build réel, sans warning). Devcontainer OK de bout en bout.
- ✅ **Validé à l'exécution sur le S25 (2026-06-30)** :
  - Détection **YOLO11m** sur **GPU OpenCL** (LiteRT, NPU indispo → repli GPU auto ; délégué
    `LITERT_CL` prend 100 % du graphe). Qualité jugée « bien meilleure » que yolo11n par l'user.
  - Description **Gemma 3n** OK (MediaPipe + XNNPACK, écrit un cache de poids → runs suivants
    plus rapides). 1ʳᵉ inférence lente (chargement 3 Go + compile).
  - Caméra : **selfie + zoom** validés.
- ✅ Mono-moteur **Gemma 3n (français)** : ML Kit retiré, `abiFilters arm64-v8a`.
- 🔎 **Piège de test à distance** : si l'écran du S25 est verrouillé/éteint, CameraX ne produit
  pas de frame → `analyze()` jamais appelé → aucun log LiteRT (ressemble à un bug, n'en est pas).
  Vérifier `dumpsys activity activities | grep isSleeping`. Toujours valider écran déverrouillé.
- ⏳ Pistes : APK 152 Mo (gros à cause de yolo11m) — si besoin, redescendre à `yolo11s` ;
  mesurer le framerate réel de yolo11m sur le S25.

## Validation des changements

Builder dans le devcontainer : `./gradlew assembleDebug` doit rester **BUILD SUCCESSFUL sans
warning**. Pour une vraie validation, installer sur le S25 et observer détection + description.
