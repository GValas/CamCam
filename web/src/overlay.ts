import type { Detection } from './types'

/**
 * Dessin des boîtes de détection sur un canvas overlay. Port de `ui/DetectionOverlay.kt`.
 * Coords normalisées [0,1] → pixels du canvas. `mirror` = true pour la caméra avant :
 * la vidéo est miroitée en CSS (`scaleX(-1)`, posé par camera.ts — getUserMedia ne
 * miroite pas la preview) mais pas ce canvas → on flippe les boîtes en X pour suivre.
 */
export function drawDetections(
  canvas: HTMLCanvasElement,
  detections: Detection[],
  opts: { mirror: boolean; showLabels: boolean },
): void {
  const ctx = canvas.getContext('2d')!
  const w = canvas.width
  const h = canvas.height
  ctx.clearRect(0, 0, w, h)

  ctx.lineWidth = Math.max(2, Math.round(w / 320))
  ctx.strokeStyle = '#00e676'
  ctx.font = `${Math.max(12, Math.round(w / 40))}px system-ui, sans-serif`
  ctx.textBaseline = 'top'

  for (const d of detections) {
    let x1 = d.box.x1 * w
    let x2 = d.box.x2 * w
    if (opts.mirror) {
      const nx1 = w - x2
      const nx2 = w - x1
      x1 = nx1
      x2 = nx2
    }
    const y1 = d.box.y1 * h
    const y2 = d.box.y2 * h
    ctx.strokeRect(x1, y1, x2 - x1, y2 - y1)

    if (opts.showLabels) {
      const text = `${d.label} ${Math.round(d.score * 100)}%`
      const tw = ctx.measureText(text).width
      const th = parseInt(ctx.font, 10) * 1.2
      ctx.fillStyle = 'rgba(0,0,0,0.6)'
      ctx.fillRect(x1, Math.max(0, y1 - th), tw + 8, th)
      ctx.fillStyle = '#00e676'
      ctx.fillText(text, x1 + 4, Math.max(0, y1 - th) + 2)
    }
  }
}
