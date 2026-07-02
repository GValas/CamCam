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

## 2. Description — `gemma-3-1b-it-int8.task` (texte seul)

⚠️ **Diffère du natif Android.** Le multimodal **Gemma 3n E2B** int4 (~2,9 Go) — celui de l'app
Android — **ne tient pas** dans un onglet Chrome mobile : l'allocation échoue (« Array buffer
allocation failed », plafond `ArrayBuffer`/WASM du navigateur). On utilise donc en web un modèle
**texte léger** qui décrit la scène à partir des **objets détectés par YOLO** (le hint), sans
« voir » l'image.

- Modèle : **Gemma 3 1B int8** (~1 Go). Fichier `gemma-3-1b-it-int8.task`.
  - Miroir non gated utilisé : `MiCkSoftware/Gemma3-1B-IT-LiteRT`.
  - Officiel (gated, licence + token HF) : `litert-community/Gemma3-1B-IT`.
  - ⚠️ L'**int4** (~700 Mo) donnait des sorties dégénérées (boucles de répétition) → **int8**
    nettement plus fiable, et 1 Go tient largement sur le S25.
- Placer sous `web/public/models/gemma-3-1b-it-int8.task` (nom attendu par `describer.ts`).
- WebGPU **obligatoire**.
- ⚠️ **Template de chat obligatoire** : MediaPipe GenAI Web n'ajoute pas le template Gemma →
  `describer.ts` encadre la requête (`<start_of_turn>user … <end_of_turn><start_of_turn>model`),
  sinon le modèle complète le prompt (anglais, répétitions) au lieu de répondre.

> Pour retenter le multimodal (image réellement « vue »), il faudrait un modèle vision < ~1,5 Go
> compatible MediaPipe Web — inexistant à ce jour (Gemma 3n E2B est le plus petit multimodal).
> La vision reste donc réservée à l'app **native Android**.
