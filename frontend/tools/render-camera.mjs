import { createInterface } from 'node:readline'
import { fileURLToPath } from 'node:url'
import { build } from 'vite'
import { chromium } from 'playwright'

const local = path => fileURLToPath(new URL(path, import.meta.url))
const bundle = await build({
  configFile: false,
  logLevel: 'silent',
  publicDir: false,
  build: { write: false, lib: { entry: local('./camera.ts'), name: 'Camera', formats: ['iife'] } },
})
const browser = await chromium.launch({
  args: ['--enable-unsafe-swiftshader', '--host-resolver-rules=MAP * ~NOTFOUND'],
})
try {
  const page = await browser.newPage()
  await page.route('**/*', route => {
    const url = route.request().url()
    if (url === 'http://localhost/')
      return route.fulfill({ contentType: 'text/html', body: '<!doctype html>' })
    if (url === 'http://localhost/duck.bin') return route.fulfill({ path: local('../public/duck.bin') })
    return route.abort()
  })
  await page.goto('http://localhost/')
  await page.addScriptTag({ content: bundle[0].output[0].code })
  await page.evaluate(async () => {
    window.captureFrame = await window.Camera.open()
  })
  for await (const row of createInterface({ input: process.stdin })) {
    const frame = await page.evaluate(state => window.captureFrame(state), JSON.parse(row))
    process.stdout.write(frame + '\n')
  }
} finally {
  await browser.close()
}
