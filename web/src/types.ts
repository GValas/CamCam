/** Une boîte en coordonnées **normalisées** [0,1] relatives à la frame analysée (origine haut-gauche). */
export interface Box {
  x1: number
  y1: number
  x2: number
  y2: number
}

/** Un objet détecté. Miroir de `detection/DetectionResult.kt`. */
export interface Detection {
  label: string
  score: number
  box: Box
}
