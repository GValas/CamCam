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

// Canvas réutilisé pour éviter les allocations à chaque frame.
const lbCanvas = document.createElement('canvas')
const lbCtx = lbCanvas.getContext('2d', { willReadFrequently: true })!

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
  const out = new Float32Array(3 * plane)
  for (let i = 0, p = 0; i < plane; i++, p += 4) {
    out[i] = rgba[p] / 255
    out[plane + i] = rgba[p + 1] / 255
    out[2 * plane + i] = rgba[p + 2] / 255
  }
  return { data: out, lb: { scale, padX, padY } }
}
