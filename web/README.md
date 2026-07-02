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
npm run build      # tsc --noEmit + build Vite dans dist/
npm run preview    # sert dist/ avec COOP/COEP (à privilégier, voir ⚠️)
```

⚠️ **Ne pas utiliser `npm run dev` pour tester la détection.** ONNX Runtime Web fait un
`import()` dynamique de son glue `/ort/*.mjs` (dans `public/`) que Vite en mode dev **refuse**
de transformer (« This file is in /public … should not be imported »). Passer par la **build +
`preview`** (le garde-fou ne s'applique qu'en dev). Corollaire : pas de hot-reload → `npm run
build` après chaque changement de code.

Les `.wasm` d'ONNX Runtime et de MediaPipe sont copiés depuis `node_modules` vers `public/ort/`
et `public/mediapipe-genai/` au démarrage/build (plugin dans `vite.config.ts`) → tout est
servi same-origin et cachable offline.

## Tester sur le Galaxy S25 (depuis le devcontainer)

`getUserMedia` et WebGPU exigent un **contexte sécurisé**. Lancer la build servie en preview sur
le port 5173 :

```bash
cd web && npm run build && npx vite preview --port 5173 --host   # 0.0.0.0:5173, COOP/COEP
```

Puis accéder depuis le S25, au choix :

- **`adb reverse` (le plus simple, pas de certificat)** : `localhost` = contexte sécurisé.
  ```bash
  adb -s <IP>:5555 reverse tcp:5173 tcp:5173   # S25 : http(s)://localhost:5173
  ```
- **IP LAN en HTTPS** (`https://<IP_PC>:5173`) : `http://` sur une IP n'est PAS un contexte
  sécurisé → il faut un cert auto-signé. `bash tools/gen-dev-cert.sh [IP]` génère `web/certs/`
  (chargé auto par `vite.config.ts`), + exposer le port côté hôte (voir `CLAUDE.md` racine :
  Docker Desktop, `netsh portproxy` / forward VS Code). Accepter l'avertissement de cert au 1ᵉʳ accès.

Chrome Android récent expose WebGPU par défaut ; sinon l'activer dans `chrome://flags`
(`#enable-unsafe-webgpu`). Vérifier l'écran déverrouillé (même piège que le natif : pas de
frame caméra si l'appareil dort). Le service worker est network-first pour l'app (une rebuild
est visible au rechargement suivant) et cache-first pour `/assets/` et `/models/` ; en cas de
doute résiduel, onglet privé.

## Modèles

Non versionnés — voir [`README_MODELS.md`](./README_MODELS.md). En résumé :
- `public/models/yolo11s.onnx` — export `yolo export format=onnx opset=12` (repli possible sur 11n/11m).
- `public/models/gemma-3-1b-it-int8.task` — Gemma 3 **1B texte** int8 (~1 Go). Le multimodal
  Gemma 3n (~2,9 Go) ne tient pas dans un onglet mobile → description ancrée sur les détections
  YOLO. (L'int4 ~700 Mo dégénérait en répétitions → int8.)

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
