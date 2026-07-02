/**
 * Letterbox d'une source (video/canvas) vers un carré `size`×`size` avec padding gris (114),
 * puis extraction d'un tenseur NCHW `[1,3,size,size]` en [0,1] pour ONNX Runtime.
 *
 * NB : le modèle Android LiteRT attend du NHWC ; l'export ONNX attend du **NCHW**.
 * Les infos de letterbox (scale/pad) servent à dé-normaliser les boîtes ensuite,
 * exactement comme `ObjectDetector.letterbox()` / `decode()` en Kotlin.
 */
export interface Letterbox {
  scale: number
  padX: number
  padY: number
}

// Canvas et tenseur de sortie réutilisés pour éviter les allocations à chaque frame
// (~5 Mo/frame sinon). Sûr : la boucle live sérialise les inférences, le buffer n'est
// jamais lu par deux frames à la fois.
const lbCanvas = document.createElement('canvas')
const lbCtx = lbCanvas.getContext('2d', { willReadFrequently: true })!
let outBuf = new Float32Array(0)

export function letterboxToTensor(
  source: CanvasImageSource,
  srcW: number,
  srcH: number,
  size = 640,
): { data: Float32Array; lb: Letterbox } {
  const scale = Math.min(size / srcW, size / srcH)
  const newW = srcW * scale
  const newH = srcH * scale
  const padX = (size - newW) / 2
  const padY = (size - newH) / 2

  if (lbCanvas.width !== size || lbCanvas.height !== size) {
    lbCanvas.width = size
    lbCanvas.height = size
  }
  lbCtx.fillStyle = 'rgb(114,114,114)'
  lbCtx.fillRect(0, 0, size, size)
  lbCtx.drawImage(source, padX, padY, newW, newH)

  const { data: rgba } = lbCtx.getImageData(0, 0, size, size)
  // NCHW, [0,1] : planes R puis G puis B.
  const plane = size * size
  if (outBuf.length !== 3 * plane) outBuf = new Float32Array(3 * plane)
  const out = outBuf
  for (let i = 0, p = 0; i < plane; i++, p += 4) {
    out[i] = rgba[p] / 255
    out[plane + i] = rgba[p + 1] / 255
    out[2 * plane + i] = rgba[p + 2] / 255
  }
  return { data: out, lb: { scale, padX, padY } }
}
