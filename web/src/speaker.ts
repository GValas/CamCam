/**
 * Synthèse vocale française minimale via la Web Speech API. Port de `util/Speaker.kt`.
 * L'init des voix est asynchrone ; on choisit une voix fr-* dès qu'elle est disponible.
 */
export class Speaker {
  private voice: SpeechSynthesisVoice | null = null

  constructor() {
    if (!('speechSynthesis' in window)) return
    const pick = () => {
      const voices = speechSynthesis.getVoices()
      this.voice = voices.find((v) => v.lang.toLowerCase().startsWith('fr')) ?? null
    }
    pick()
    speechSynthesis.onvoiceschanged = pick
  }

  speak(text: string): void {
    if (!('speechSynthesis' in window) || !text) return
    speechSynthesis.cancel() // QUEUE_FLUSH
    const u = new SpeechSynthesisUtterance(text)
    u.lang = 'fr-FR'
    if (this.voice) u.voice = this.voice
    speechSynthesis.speak(u)
  }

  stop(): void {
    if ('speechSynthesis' in window) speechSynthesis.cancel()
  }
}
