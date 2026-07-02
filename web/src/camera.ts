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

  /**
   * (Ré)ouvre le flux avec la caméra demandée et attend la 1ʳᵉ frame.
   * L'ancien flux n'est coupé qu'une fois le nouveau obtenu : si la caméra demandée
   * échoue, l'image courante reste vivante au lieu d'un écran noir silencieux.
   */
  async start(facing: LensFacing = this.facing): Promise<void> {
    let stream: MediaStream
    try {
      stream = await this.open(facing)
    } catch {
      // Certains appareils refusent 2 caméras ouvertes en même temps :
      // on coupe l'ancienne puis on retente une fois.
      this.stop()
      stream = await this.open(facing)
    }
    this.stop()
    this.facing = facing
    this.stream = stream
    this.video.srcObject = stream
    // getUserMedia ne miroite PAS la preview (contrairement à CameraX) : pour l'UX selfie
    // classique, on miroite la vidéo en CSS — l'overlay flippe ses boîtes en cohérence.
    this.video.style.transform = facing === 'user' ? 'scaleX(-1)' : ''
    await this.video.play()
    // Attendre des dimensions valides (sinon letterbox/overlay se calent sur 0).
    if (!this.video.videoWidth) {
      await new Promise<void>((r) => this.video.addEventListener('loadedmetadata', () => r(), { once: true }))
    }
  }

  private open(facing: LensFacing): Promise<MediaStream> {
    return navigator.mediaDevices.getUserMedia({
      video: { facingMode: facing, width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: false,
    })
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
    // Sans focusMode explicite dans la même contrainte, Chrome Android ignore
    // généralement pointsOfInterest.
    const mode = caps.focusMode?.includes('single-shot')
      ? 'single-shot'
      : caps.focusMode?.includes('manual')
        ? 'manual'
        : null
    if (!mode) return
    try {
      await track.applyConstraints({
        advanced: [{ focusMode: mode, pointsOfInterest: [{ x: xNorm, y: yNorm }] } as never],
      })
    } catch {
      /* focus non supporté sur cet appareil : ignorer */
    }
  }
}
