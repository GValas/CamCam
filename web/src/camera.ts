import type { LensFacing } from './store'

/**
 * Accès caméra via getUserMedia. Port des responsabilités de `ui/CameraScreen.kt` :
 * bascule avant/arrière, zoom, torche, tap-to-focus. Les capabilities (zoom/torche/focus)
 * ont un support inégal en web mobile → on dégrade proprement si absentes.
 */
export class Camera {
  readonly video: HTMLVideoElement
  facing: LensFacing = 'environment'
  private stream: MediaStream | null = null

  constructor(video: HTMLVideoElement) {
    this.video = video
  }

  private get track(): MediaStreamTrack | null {
    return this.stream?.getVideoTracks()[0] ?? null
  }

  /** (Ré)ouvre le flux avec la caméra demandée et attend la 1ʳᵉ frame. */
  async start(facing: LensFacing = this.facing): Promise<void> {
    this.stop()
    this.facing = facing
    this.stream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: facing, width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: false,
    })
    this.video.srcObject = this.stream
    await this.video.play()
    // Attendre des dimensions valides (sinon letterbox/overlay se calent sur 0).
    if (!this.video.videoWidth) {
      await new Promise<void>((r) => this.video.addEventListener('loadedmetadata', () => r(), { once: true }))
    }
  }

  async flip(): Promise<void> {
    await this.start(this.facing === 'environment' ? 'user' : 'environment')
  }

  stop(): void {
    this.stream?.getTracks().forEach((t) => t.stop())
    this.stream = null
  }

  private caps(): MediaTrackCapabilities & { torch?: boolean; zoom?: { min: number; max: number; step: number } } {
    return (this.track?.getCapabilities?.() ?? {}) as never
  }

  get supportsTorch(): boolean {
    return 'torch' in this.caps()
  }

  get zoomRange(): { min: number; max: number } | null {
    const z = this.caps().zoom
    return z ? { min: z.min, max: z.max } : null
  }

  async setZoom(value: number): Promise<void> {
    const range = this.zoomRange
    if (!range || !this.track) return
    const v = Math.min(range.max, Math.max(range.min, value))
    await this.track.applyConstraints({ advanced: [{ zoom: v } as never] })
  }

  async setTorch(on: boolean): Promise<void> {
    if (!this.supportsTorch || !this.track) return
    await this.track.applyConstraints({ advanced: [{ torch: on } as never] })
  }

  /** tap-to-focus : `pointsOfInterest` en coords normalisées [0,1]. Support partiel. */
  async focusAt(xNorm: number, yNorm: number): Promise<void> {
    const track = this.track
    if (!track) return
    const caps = this.caps() as { focusMode?: string[] }
    if (!caps.focusMode?.includes('manual') && !caps.focusMode?.includes('single-shot')) return
    try {
      await track.applyConstraints({
        advanced: [{ pointsOfInterest: [{ x: xNorm, y: yNorm }] } as never],
      })
    } catch {
      /* focus non supporté sur cet appareil : ignorer */
    }
  }
}
