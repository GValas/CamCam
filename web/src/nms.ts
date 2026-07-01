import type { Box, Detection } from './types'

/** IoU de deux boîtes normalisées. Port de `ObjectDetector.iou()`. */
function iou(a: Box, b: Box): number {
  const interL = Math.max(a.x1, b.x1)
  const interT = Math.max(a.y1, b.y1)
  const interR = Math.min(a.x2, b.x2)
  const interB = Math.min(a.y2, b.y2)
  const interW = Math.max(0, interR - interL)
  const interH = Math.max(0, interB - interT)
  const inter = interW * interH
  const areaA = (a.x2 - a.x1) * (a.y2 - a.y1)
  const areaB = (b.x2 - b.x1) * (b.y2 - b.y1)
  const union = areaA + areaB - inter
  return union <= 0 ? 0 : inter / union
}

/**
 * NMS par classe. Port de `ObjectDetector.nms()` : tri par score décroissant, on garde le
 * meilleur et on écarte ceux de **même label** dont l'IoU dépasse `iouThreshold` (0.45).
 */
export function nms(input: Detection[], iouThreshold = 0.45): Detection[] {
  const sorted = [...input].sort((a, b) => b.score - a.score)
  const kept: Detection[] = []
  while (sorted.length) {
    const best = sorted.shift()!
    kept.push(best)
    for (let i = sorted.length - 1; i >= 0; i--) {
      if (sorted[i].label === best.label && iou(best.box, sorted[i].box) > iouThreshold) {
        sorted.splice(i, 1)
      }
    }
  }
  return kept
}
