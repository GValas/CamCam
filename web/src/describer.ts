import { FilesetResolver, LlmInference } from '@mediapipe/tasks-genai'

/**
 * Description de scène **en français** avec **Gemma 3 1B** (texte seul) via MediaPipe GenAI
 * Web (WebGPU). 100% on-device.
 *
 * ⚠️ Diffère du natif Android (`Gemma3nDescriber.kt`, Gemma 3n **multimodal**) : le multimodal
 * Gemma 3n int4 pèse ~2,9 Go et **ne tient pas** dans un onglet Chrome mobile (« Array buffer
 * allocation failed »). On retombe donc sur un modèle **texte** léger (Gemma 3 1B **int8**,
 * ~1 Go) qui décrit la scène à partir des **objets détectés par YOLO** (le hint), sans « voir »
 * l'image. (L'int4 ~700 Mo dégénérait en répétitions.)
 *
 * Modèle non versionné : déposer le fichier sous `web/public/models/gemma-3-1b-it-int8.task`
 * (voir README_MODELS.md). Chargé paresseusement à la 1ʳᵉ description, puis mis en cache par
 * le navigateur/service worker.
 */
export class Describer {
  private llm: LlmInference | null = null
  private loading: Promise<boolean> | null = null
  readonly modelUrl = '/models/gemma-3-1b-it-int8.task'

  /**
   * Charge le moteur si besoin. Retourne false si le modèle est absent (message clair côté UI).
   * Mémoïse la promesse de chargement : deux appels concurrents (double tap pendant les longues
   * minutes du 1ᵉʳ chargement) partagent le même `createFromOptions` au lieu d'en créer deux.
   */
  async ensureReady(onProgress: (msg: string) => void): Promise<boolean> {
    if (this.llm) return true
    this.loading ??= this.init(onProgress)
    const ok = await this.loading.catch((e) => {
      this.loading = null // échec transitoire → retenter au prochain appel
      throw e
    })
    if (!ok) this.loading = null // modèle absent → re-vérifier une fois déposé
    return ok
  }

  private async init(onProgress: (msg: string) => void): Promise<boolean> {
    // Un 404 franc = modèle non déposé. Une erreur réseau (offline) n'est PAS concluante :
    // on tente quand même le chargement, le cache HTTP/SW peut encore servir le fichier.
    try {
      const head = await fetch(this.modelUrl, { method: 'HEAD' })
      if (!head.ok) return false
    } catch {
      /* offline : on laisse createFromOptions essayer via le cache */
    }
    onProgress('Chargement du modèle Gemma (~1 Go, patiente)…')
    const fileset = await FilesetResolver.forGenAiTasks('/mediapipe-genai')
    this.llm = await LlmInference.createFromOptions(fileset, {
      baseOptions: { modelAssetPath: this.modelUrl },
      maxTokens: 512,
      topK: 40,
      temperature: 0.7,
      // Pas de `maxNumImages` : Gemma 3 1B est texte seul (voir en-tête de classe).
    })
    return true
  }

  /**
   * Décrit la scène à partir du résumé YOLO. `hint` = objets détectés (« 2 personne, 1 chaise »).
   * Gemma 3 1B est texte seul : pas d'image en entrée (voir en-tête de classe).
   * `onPartial` reçoit le texte accumulé au fil du streaming.
   */
  async describe(hint: string, onPartial: (partial: string) => void): Promise<string> {
    const llm = this.llm
    if (!llm) throw new Error('Moteur non prêt — appeler ensureReady() d’abord')

    // Sans objet détecté, rien à décrire (pas de vision pour suppléer).
    if (!hint) return 'Aucun objet détecté à décrire.'

    // MediaPipe n'ajoute PAS le template de chat Gemma → sans lui, le modèle *complète* le
    // prompt (répétitions, anglais) au lieu de répondre. On encadre donc avec les tokens de
    // tour Gemma 3 : <start_of_turn>user … <end_of_turn> puis <start_of_turn>model.
    const instruction =
      `Un détecteur d'objets a repéré dans une scène : ${hint}. ` +
      'Décris cette scène en une seule phrase naturelle en français, en te basant sur ces objets.'
    const query = `<start_of_turn>user\n${instruction}<end_of_turn>\n<start_of_turn>model\n`

    let acc = ''
    const result = await llm.generateResponse(query, (partial: string) => {
      acc += partial
      onPartial(acc)
    })
    return (result || acc).trim()
  }
}
