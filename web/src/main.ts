import './styles.css'
import { Camera } from './camera'
import { Detector } from './detector'
import { Describer } from './describer'
import { Speaker } from './speaker'
import { drawDetections } from './overlay'
import {
  addHistory,
  clearHistory,
  loadHistory,
  loadSettings,
  saveSettings,
  type Settings,
} from './store'
import type { Detection } from './types'

// --- DOM ---------------------------------------------------------------------
const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T
const video = $<HTMLVideoElement>('video')
const overlay = $<HTMLCanvasElement>('overlay')
const hud = $<HTMLDivElement>('hud')

const settings: Settings = loadSettings()

const camera = new Camera(video)
const detector = new Detector()
const describer = new Describer()
const speaker = new Speaker()

let latest: Detection[] = []
let busy = false
let running = false

// --- Layout : video + overlay dimensionnés identiquement (object-fit contain) --
function layout(): void {
  const vw = video.videoWidth
  const vh = video.videoHeight
  if (!vw || !vh) return
  const availW = window.innerWidth
  const availH = window.innerHeight
  const scale = Math.min(availW / vw, availH / vh)
  const dispW = Math.round(vw * scale)
  const dispH = Math.round(vh * scale)
  for (const el of [video, overlay]) {
    el.style.width = `${dispW}px`
    el.style.height = `${dispH}px`
  }
  // Backing store en pixels physiques (sinon traits/texte flous sur écran HiDPI, ~×3 sur S25).
  const dpr = window.devicePixelRatio || 1
  overlay.width = Math.round(dispW * dpr)
  overlay.height = Math.round(dispH * dpr)
}
window.addEventListener('resize', layout)

// --- Boucle live -------------------------------------------------------------
// L'inférence part en tâche de fond (gardée par `busy`, jamais deux à la fois) ;
// le rAF continue de dessiner overlay + HUD à 60 Hz même si l'inférence est lente.
let realFps = 0
let lastDetDone = 0

function loop(): void {
  if (!running) return
  if (!busy && video.readyState >= 2 && video.videoWidth) {
    busy = true
    detector
      .detect(video, video.videoWidth, video.videoHeight)
      .then((dets) => {
        latest = dets
        const now = performance.now()
        if (lastDetDone) realFps = Math.round(1000 / (now - lastDetDone))
        lastDetDone = now
      })
      .catch(() => {
        /* une frame ratée ne doit jamais casser la preview */
      })
      .finally(() => {
        busy = false
      })
  }
  drawDetections(overlay, latest, {
    mirror: camera.facing === 'user',
    showLabels: settings.labelsVisible,
  })
  hud.textContent = `${detector.backend} · ${detector.lastInferenceMs} ms · ${realFps} i/s`
  requestAnimationFrame(loop)
}

// --- Description à la demande -------------------------------------------------
function summarize(dets: Detection[]): string {
  if (!dets.length) return ''
  const counts = new Map<string, number>()
  for (const d of dets) counts.set(d.label, (counts.get(d.label) ?? 0) + 1)
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .map(([label, n]) => `${n} ${label}`)
    .join(', ')
}

// Garde de réentrance : un 2ᵉ tap pendant le (long) chargement/génération ne doit
// jamais lancer un 2ᵉ chargement du modèle (~1 Go) ni deux générations concurrentes.
let describing = false

async function describeScene(): Promise<void> {
  if (describing) return
  describing = true
  const hint = summarize(latest)
  const text = $<HTMLParagraphElement>('describe-text')
  const replay = $<HTMLButtonElement>('btn-replay')
  replay.hidden = true
  openSheet('sheet-describe')
  text.classList.add('spin')
  text.textContent = 'Préparation du modèle…'
  try {
    const ready = await describer.ensureReady((msg) => {
      text.textContent = msg
    })
    if (!ready) {
      text.classList.remove('spin')
      text.textContent =
        `Modèle de description introuvable. Place le fichier Gemma sous web/public${describer.modelUrl}.`
      return
    }
    text.textContent = 'Analyse de la scène…'
    let acc = ''
    const result = await describer.describe(hint, (partial) => {
      acc = partial
      text.textContent = acc
    })
    text.classList.remove('spin')
    text.textContent = result || acc
    replay.hidden = false
    const entries = await addHistory(result || acc, nowMs())
    renderHistory(entries.map((e) => e.text))
    if (settings.speakEnabled) speaker.speak(result || acc)
  } catch (e) {
    text.classList.remove('spin')
    text.textContent = `Erreur : ${(e as Error).message ?? 'inconnue'}`
  } finally {
    describing = false
  }
}

// performance.now() est autorisé côté navigateur ; Date.now l'est aussi ici (pas un workflow).
function nowMs(): number {
  return Date.now()
}

// --- Sheets ------------------------------------------------------------------
function openSheet(id: string): void {
  for (const s of document.querySelectorAll<HTMLElement>('.sheet')) s.hidden = s.id !== id
}
function closeSheets(): void {
  for (const s of document.querySelectorAll<HTMLElement>('.sheet')) s.hidden = true
}
document.querySelectorAll<HTMLButtonElement>('[data-close]').forEach((b) =>
  b.addEventListener('click', closeSheets),
)

// --- History -----------------------------------------------------------------
function renderHistory(items: string[]): void {
  const ul = $<HTMLUListElement>('history-list')
  ul.innerHTML = ''
  for (const t of items) {
    const li = document.createElement('li')
    li.textContent = t
    li.addEventListener('click', () => speaker.speak(t))
    ul.appendChild(li)
  }
}

// --- Wiring des contrôles ----------------------------------------------------
$<HTMLButtonElement>('btn-describe').addEventListener('click', describeScene)
$<HTMLButtonElement>('btn-replay').addEventListener('click', () => {
  const t = $<HTMLParagraphElement>('describe-text').textContent ?? ''
  if (t) speaker.speak(t)
})

const torchBtn = $<HTMLButtonElement>('btn-torch')
let torchOn = false
torchBtn.addEventListener('click', async () => {
  torchOn = !torchOn
  await camera.setTorch(torchOn)
  torchBtn.style.opacity = torchOn ? '1' : '0.6'
})

$<HTMLButtonElement>('btn-flip').addEventListener('click', async () => {
  const prev = camera.facing
  try {
    await camera.flip()
  } catch {
    hud.textContent = 'Bascule caméra impossible'
    // Retenter l'ancienne caméra pour ne pas rester sur un écran noir.
    try {
      await camera.start(prev)
    } catch {
      /* caméra définitivement indisponible : le HUD affiche déjà l'échec */
    }
    return
  }
  settings.lensFacing = camera.facing
  saveSettings(settings)
  // Le nouveau flux repart à zoom 1 et torche éteinte : resynchroniser l'UI.
  currentZoom = 1
  torchOn = false
  torchBtn.style.opacity = '0.6'
  syncCameraCaps()
  layout()
})

$<HTMLButtonElement>('btn-settings').addEventListener('click', () => {
  $<HTMLParagraphElement>('backend-info').textContent =
    `Détection : ${detector.backend || '—'} (préférence) · dernière inférence ${detector.lastInferenceMs} ms`
  openSheet('sheet-settings')
})
$<HTMLButtonElement>('btn-history').addEventListener('click', async () => {
  renderHistory((await loadHistory()).map((e) => e.text))
  openSheet('sheet-history')
})
$<HTMLButtonElement>('btn-clear-history').addEventListener('click', async () => {
  await clearHistory()
  renderHistory([])
})

// Réglages
const confSlider = $<HTMLInputElement>('conf-slider')
const confValue = $<HTMLSpanElement>('conf-value')
confSlider.value = String(settings.confThreshold)
confValue.textContent = settings.confThreshold.toFixed(2)
detector.confThreshold = settings.confThreshold
confSlider.addEventListener('input', () => {
  const v = parseFloat(confSlider.value)
  settings.confThreshold = v
  detector.confThreshold = v
  confValue.textContent = v.toFixed(2)
  saveSettings(settings)
})

const labelsToggle = $<HTMLInputElement>('labels-toggle')
labelsToggle.checked = settings.labelsVisible
labelsToggle.addEventListener('change', () => {
  settings.labelsVisible = labelsToggle.checked
  saveSettings(settings)
})

const speakToggle = $<HTMLInputElement>('speak-toggle')
speakToggle.checked = settings.speakEnabled
speakToggle.addEventListener('change', () => {
  settings.speakEnabled = speakToggle.checked
  saveSettings(settings)
  if (!settings.speakEnabled) speaker.stop()
})

// --- Pinch-to-zoom + tap-to-focus -------------------------------------------
function syncCameraCaps(): void {
  torchBtn.hidden = !camera.supportsTorch
}

const stage = $<HTMLDivElement>('stage')
let pinchStart = 0
let zoomStart = 1
let currentZoom = 1
stage.addEventListener(
  'touchstart',
  (e) => {
    if (e.touches.length === 2) {
      pinchStart = pinchDist(e.touches)
      zoomStart = currentZoom
    }
  },
  { passive: true },
)
stage.addEventListener(
  'touchmove',
  (e) => {
    if (e.touches.length === 2 && pinchStart > 0) {
      const range = camera.zoomRange
      if (!range) return
      const factor = pinchDist(e.touches) / pinchStart
      currentZoom = Math.min(range.max, Math.max(range.min, zoomStart * factor))
      void camera.setZoom(currentZoom)
    }
  },
  { passive: true },
)
stage.addEventListener('touchend', () => {
  pinchStart = 0
})
video.addEventListener('click', (e) => {
  const r = video.getBoundingClientRect()
  void camera.focusAt((e.clientX - r.left) / r.width, (e.clientY - r.top) / r.height)
})

function pinchDist(t: TouchList): number {
  const dx = t[0].clientX - t[1].clientX
  const dy = t[0].clientY - t[1].clientY
  return Math.hypot(dx, dy)
}

// --- Bootstrap ---------------------------------------------------------------
async function main(): Promise<void> {
  hud.textContent = 'Démarrage…'
  try {
    if ('storage' in navigator && navigator.storage.persist) await navigator.storage.persist()
    await camera.start(settings.lensFacing)
    layout()
    syncCameraCaps()
    hud.textContent = 'Chargement du modèle…'
    await detector.load('/models/yolo11s.onnx')
    running = true
    loop()
  } catch (e) {
    hud.textContent = `Erreur caméra/modèle : ${(e as Error).message}`
  }
  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('/sw.js').catch(() => {})
  }
}

void main()
