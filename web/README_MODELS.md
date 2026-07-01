# Modèles (web) — non versionnés

Déposer les fichiers dans `web/public/models/`. Ils sont servis same-origin et cachés par le
navigateur/service worker après le 1ᵉʳ chargement.

## 1. Détection — `yolo11s.onnx`

Export ONNX depuis Ultralytics (opset 12, compatible WebGPU) :

```bash
# venv ultralytics (cf tools/export_yolo.sh à la racine du repo)
yolo export model=yolo11s.pt format=onnx opset=12
# → yolo11s.onnx  → copier dans web/public/models/
```

- Défaut : **yolo11s** (bon compromis vitesse/qualité en WebGPU navigateur).
- Repli léger : `yolo11n`. Plus précis : `yolo11m` (plus lent qu'en natif LiteRT).
- ⚠️ L'export **ONNX** sort les coordonnées en **pixels de l'entrée 640** (l'export **TFLite**
  les normalisait en `[0,1]`). `detector.ts` en tient compte — ne pas re-normaliser.

## 2. Description — `gemma-3-1b-it-web.task` (texte seul)

⚠️ **Diffère du natif Android.** Le multimodal **Gemma 3n E2B** int4 (~2,9 Go) — celui de l'app
Android — **ne tient pas** dans un onglet Chrome mobile : l'allocation échoue (« Array buffer
allocation failed », plafond `ArrayBuffer`/WASM du navigateur). On utilise donc en web un modèle
**texte léger** qui décrit la scène à partir des **objets détectés par YOLO** (le hint), sans
« voir » l'image.

- Modèle : **Gemma 3 1B int4, variante web** (~700 Mo). Fichier `gemma3-1b-it-int4-web.task`.
  - Officiel (gated, licence + token HF) : `litert-community/Gemma3-1B-IT`.
  - Miroir non gated utilisé : `darkB/gemma3-1b-it-int4-web-litert`.
- Placer sous `web/public/models/gemma-3-1b-it-web.task` (nom attendu par `describer.ts`).
- WebGPU **obligatoire**. Tient largement en mémoire sur le S25.

> Pour retenter le multimodal (image réellement « vue »), il faudrait un modèle vision < ~1,5 Go
> compatible MediaPipe Web — inexistant à ce jour (Gemma 3n E2B est le plus petit multimodal).
> La vision reste donc réservée à l'app **native Android**.
