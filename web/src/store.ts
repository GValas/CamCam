/**
 * Persistance : réglages en localStorage (synchrone), historique en IndexedDB.
 * Port de `data/SettingsStore.kt` (mêmes clés/valeurs par défaut, historique max 50).
 */

export type LensFacing = 'environment' | 'user'

export interface Settings {
  lensFacing: LensFacing
  confThreshold: number
  labelsVisible: boolean
  speakEnabled: boolean
}

const DEFAULTS: Settings = {
  lensFacing: 'environment',
  confThreshold: 0.25,
  labelsVisible: true,
  speakEnabled: true,
}

const LS_KEY = 'camcam.settings'

export function loadSettings(): Settings {
  try {
    return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(LS_KEY) ?? '{}') }
  } catch {
    return { ...DEFAULTS }
  }
}

export function saveSettings(s: Settings): void {
  localStorage.setItem(LS_KEY, JSON.stringify(s))
}

// --- Historique (IndexedDB) --------------------------------------------------

export interface HistoryEntry {
  text: string
  ts: number
}

const DB_NAME = 'camcam'
const STORE = 'history'
const MAX_HISTORY = 50

// Connexion unique, mémoïsée (une ouverture par transaction fuyait des connexions).
let dbPromise: Promise<IDBDatabase> | null = null

function openDb(): Promise<IDBDatabase> {
  return (dbPromise ??= new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1)
    req.onupgradeneeded = () => {
      req.result.createObjectStore(STORE, { keyPath: 'ts' })
    }
    req.onsuccess = () => resolve(req.result)
    req.onerror = () => {
      dbPromise = null
      reject(req.error)
    }
  }))
}

function tx<T>(mode: IDBTransactionMode, fn: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return openDb().then(
    (db) =>
      new Promise<T>((resolve, reject) => {
        const store = db.transaction(STORE, mode).objectStore(STORE)
        const req = fn(store)
        req.onsuccess = () => resolve(req.result)
        req.onerror = () => reject(req.error)
      }),
  )
}

/** Plus récent en premier. */
export async function loadHistory(): Promise<HistoryEntry[]> {
  const all = (await tx<HistoryEntry[]>('readonly', (s) => s.getAll() as IDBRequest<HistoryEntry[]>)) ?? []
  return all.sort((a, b) => b.ts - a.ts).slice(0, MAX_HISTORY)
}

export async function addHistory(text: string, ts: number): Promise<HistoryEntry[]> {
  const clean = text.replace(/\n/g, ' ').trim()
  if (clean) {
    await tx('readwrite', (s) => s.put({ text: clean, ts }))
    // Élaguer au-delà de 50 — sur la liste COMPLÈTE (loadHistory tronque déjà à 50,
    // itérer son surplus ne supprimait jamais rien).
    const all = ((await tx<HistoryEntry[]>('readonly', (s) => s.getAll() as IDBRequest<HistoryEntry[]>)) ?? [])
      .sort((a, b) => b.ts - a.ts)
    for (const e of all.slice(MAX_HISTORY)) await tx('readwrite', (s) => s.delete(e.ts))
    return all.slice(0, MAX_HISTORY)
  }
  return loadHistory()
}

export async function clearHistory(): Promise<void> {
  await tx('readwrite', (s) => s.clear())
}
