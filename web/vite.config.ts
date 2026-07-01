import { defineConfig, type Plugin } from 'vite'
import { cpSync, existsSync, mkdirSync, readdirSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

// MediaPipe (WASM threads) and ONNX Runtime Web (SharedArrayBuffer) both require the page
// to be cross-origin isolated. These two headers switch that on. Applied to dev AND preview.
const crossOriginIsolation = {
  'Cross-Origin-Opener-Policy': 'same-origin',
  'Cross-Origin-Embedder-Policy': 'require-corp',
}

// Self-signed HTTPS so a LAN IP (e.g. https://192.168.1.45:5173) counts as a *secure context*
// — required by getUserMedia (camera) and WebGPU, which localhost gets for free but a raw
// http:// IP does not. Generate the cert with tools/gen-dev-cert.sh; absent → plain HTTP.
const keyPath = resolve('certs/dev-key.pem')
const certPath = resolve('certs/dev-cert.pem')
const httpsOptions =
  existsSync(keyPath) && existsSync(certPath)
    ? { key: readFileSync(keyPath), cert: readFileSync(certPath) }
    : undefined

/**
 * Copy the runtime WASM assets we depend on into `public/` so everything is served
 * same-origin (required by COEP) and cacheable offline by the service worker — no CDN.
 *  - onnxruntime-web dist  -> /ort/
 *  - @mediapipe/tasks-genai/wasm -> /mediapipe-genai/
 */
function copyWasmAssets(): Plugin {
  const jobs: Array<{ from: string; to: string; filter?: (f: string) => boolean }> = [
    {
      from: resolve('node_modules/onnxruntime-web/dist'),
      to: resolve('public/ort'),
      filter: (f) => f.endsWith('.wasm') || f.endsWith('.mjs'),
    },
    {
      from: resolve('node_modules/@mediapipe/tasks-genai/wasm'),
      to: resolve('public/mediapipe-genai'),
    },
  ]
  const run = () => {
    for (const { from, to, filter } of jobs) {
      if (!existsSync(from)) continue
      mkdirSync(to, { recursive: true })
      for (const name of readdirSync(from)) {
        if (filter && !filter(name)) continue
        cpSync(resolve(from, name), resolve(to, name))
      }
    }
  }
  return { name: 'camcam-copy-wasm', buildStart: run, configureServer: run }
}

export default defineConfig({
  plugins: [copyWasmAssets()],
  server: { headers: crossOriginIsolation, host: true, https: httpsOptions },
  preview: { headers: crossOriginIsolation, host: true, https: httpsOptions },
  // ORT ships large prebuilt .wasm; don't let Vite try to pre-bundle them.
  optimizeDeps: { exclude: ['onnxruntime-web'] },
  build: { target: 'es2022' },
})
