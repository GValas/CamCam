import * as ort from 'onnxruntime-web/webgpu'
import { COCO_LABELS } from './labels'
import { letterboxToTensor } from './letterbox'
import { nms } from './nms'
import type { Detection } from './types'

// Servir les .wasm d'ONNX Runtime en local (copiés dans public/ort par vite.config.ts),
// donc same-origin (COEP) et cachables offline par le service worker.
ort.env.wasm.wasmPaths = '/ort/'

const INPUT_SIZE = 640
const NUM_CLASSES = COCO_LABELS.length // 80
const NUM_CHANNELS = 4 + NUM_CLASSES // 84
const NUM_ANCHORS = 8400

/**
 * Détecteur temps réel YOLO11 via ONNX Runtime Web (WebGPU, repli WASM/CPU).
 * Port de `detection/ObjectDetector.kt`. Le post-traitement (décodage [1,84,8400] + NMS)
 * est identique ; seule différence : l'export ONNX sort les coords en **pixels de 640**
 * (l'export TFLite les normalisait en [0,1], d'où le `* inputSize` côté Android).
 */
export class Detector {
  private session: ort.InferenceSession | null = null
  private inputName = 'images'
  private outputName = 'output0'

  /** Backend réellement utilisé (webgpu | wasm), pour l'affichage. */
  backend = ''
  /** Durée (ms) de la dernière inférence — alimente le compteur FPS. */
  lastInferenceMs = 0
  /** Seuil de confiance, réglable en direct depuis les réglages. */
  confThreshold = 0.25

  private readonly iouThreshold = 0.45

  async load(modelUrl = '/models/yolo11s.onnx'): Promise<void> {
    // WebGPU en priorité (accéléré), repli WASM multithread sinon.
    const providers: ort.InferenceSession.ExecutionProviderConfig[] =
      'gpu' in navigator ? ['webgpu', 'wasm'] : ['wasm']
    this.session = await ort.InferenceSession.create(modelUrl, {
      executionProviders: providers,
      graphOptimizationLevel: 'all',
    })
    this.inputName = this.session.inputNames[0]
    this.outputName = this.session.outputNames[0]
    // ORT ne renvoie pas le provider effectif ; on affiche la préférence.
    this.backend = providers[0] as string
  }

  /**
   * Détecte les objets d'une frame (video ou canvas) de dimensions srcW×srcH.
   * Retourne des boîtes normalisées [0,1] relatives à la frame.
   */
  async detect(source: CanvasImageSource, srcW: number, srcH: number): Promise<Detection[]> {
    const session = this.session
    if (!session) throw new Error('Detector not loaded — call load() first')

    const t0 = performance.now()
    const { data, lb } = letterboxToTensor(source, srcW, srcH, INPUT_SIZE)
    const input = new ort.Tensor('float32', data, [1, 3, INPUT_SIZE, INPUT_SIZE])
    const outputs = await session.run({ [this.inputName]: input })
    const raw = outputs[this.outputName].data as Float32Array
    const result = this.decode(raw, srcW, srcH, lb)
    this.lastInferenceMs = Math.round(performance.now() - t0)
    return result
  }

  /** Port de `ObjectDetector.decode()` (coords en pixels de 640 pour l'export ONNX). */
  private decode(
    raw: Float32Array,
    srcW: number,
    srcH: number,
    lb: { scale: number; padX: number; padY: number },
  ): Detection[] {
    const candidates: Detection[] = []
    for (let a = 0; a < NUM_ANCHORS; a++) {
      let bestCls = -1
      let bestScore = 0
      for (let c = 0; c < NUM_CLASSES; c++) {
        const s = raw[(4 + c) * NUM_ANCHORS + a]
        if (s > bestScore) {
          bestScore = s
          bestCls = c
        }
      }
      if (bestScore < this.confThreshold || bestCls < 0) continue

      const cx = raw[a]
      const cy = raw[NUM_ANCHORS + a]
      const w = raw[2 * NUM_ANCHORS + a]
      const h = raw[3 * NUM_ANCHORS + a]

      const x1 = (cx - w / 2 - lb.padX) / lb.scale
      const y1 = (cy - h / 2 - lb.padY) / lb.scale
      const x2 = (cx + w / 2 - lb.padX) / lb.scale
      const y2 = (cy + h / 2 - lb.padY) / lb.scale

      candidates.push({
        label: COCO_LABELS[bestCls],
        score: bestScore,
        box: {
          x1: clamp01(x1 / srcW),
          y1: clamp01(y1 / srcH),
          x2: clamp01(x2 / srcW),
          y2: clamp01(y2 / srcH),
        },
      })
    }
    return nms(candidates, this.iouThreshold)
  }

  // Marqueur pour indiquer que le champ statique est bien connu.
  static readonly channels = NUM_CHANNELS
}

function clamp01(v: number): number {
  return v < 0 ? 0 : v > 1 ? 1 : v
}
