# CamCam Web — portage PWA

Version web (PWA, 100 % on-device) de l'app Android CamCam : **détection temps réel YOLO11**
(ONNX Runtime Web + WebGPU) et **description de scène à la demande par Gemma 3n multimodal**
(MediaPipe GenAI Web + WebGPU), en **français**, avec TTS, historique, réglages et contrôles
caméra (selfie, zoom, torche, tap-to-focus).

## Prérequis

- Navigateur **Chromium récent avec WebGPU** (Chrome/Edge Android ou desktop). Repli WASM/CPU
  pour YOLO si WebGPU absent ; **Gemma exige WebGPU**.
- Contexte **sécurisé** (HTTPS ou `localhost`) — requis par `getUserMedia` et WebGPU.
- **Cross-origin isolation** (en-têtes COOP/COEP) — posés automatiquement par le serveur Vite
  en dev/preview (voir `vite.config.ts`). En prod statique sans contrôle des en-têtes, ajouter
  un `coi-serviceworker`.

## Développement

```bash
cd web
npm install
npm run dev        # http://localhost:5173 (COOP/COEP actifs)
npm run build      # tsc --noEmit + build Vite dans dist/
npm run preview    # sert dist/ avec COOP/COEP
```

Les `.wasm` d'ONNX Runtime et de MediaPipe sont copiés depuis `node_modules` vers `public/ort/`
et `public/mediapipe-genai/` au démarrage/build (plugin dans `vite.config.ts`) → tout est
servi same-origin et cachable offline.

## Tester sur le Galaxy S25 (depuis le devcontainer)

`getUserMedia` et WebGPU exigent un **contexte sécurisé**. Le plus simple : mapper le port du
serveur Vite sur le **`localhost` du téléphone** via `adb reverse` (localhost = contexte
sécurisé, pas besoin de certificat HTTPS). ADB est déjà opérationnel depuis le conteneur (voir
le `CLAUDE.md` racine pour la connexion USB→TCP/IP).

```bash
cd web && npm run dev            # sert sur 0.0.0.0:5173 (host: true), COOP/COEP actifs
# dans un autre terminal, S25 connecté en adb :
adb -s <IP>:5555 reverse tcp:5173 tcp:5173
# puis, sur Chrome (S25) : http://localhost:5173
```

Chrome Android récent expose WebGPU par défaut ; sinon l'activer dans `chrome://flags`
(`#enable-unsafe-webgpu`). Vérifier l'écran déverrouillé (même piège que le natif : pas de
frame caméra si l'appareil dort).

## Modèles

Non versionnés — voir [`README_MODELS.md`](./README_MODELS.md). En résumé :
- `public/models/yolo11s.onnx` — export `yolo export format=onnx opset=12` (repli possible sur 11n/11m).
- `public/models/gemma-3-1b-it-web.task` — Gemma 3 **1B texte** (~700 Mo). Le multimodal Gemma 3n
  (~2,9 Go) ne tient pas dans un onglet mobile → description ancrée sur les détections YOLO.

## Correspondance avec l'app Android

| Web (`src/`) | Android |
|---|---|
| `detector.ts` + `letterbox.ts` + `nms.ts` | `detection/ObjectDetector.kt` |
| `describer.ts` | `describe/Gemma3nDescriber.kt` |
| `camera.ts` | `ui/CameraScreen.kt` (getUserMedia vs CameraX) |
| `overlay.ts` | `ui/DetectionOverlay.kt` |
| `speaker.ts` | `util/Speaker.kt` |
| `store.ts` | `data/SettingsStore.kt` |
| `labels.ts` | `detection/CocoLabels.kt` |
| `main.ts` | `ui/CameraViewModel.kt` |
