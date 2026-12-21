import { chromium } from 'playwright'
import { readFile } from 'node:fs/promises'
const svg = await readFile('public/favicon.svg', 'utf8')
const browser = await chromium.launch({
  args: process.env.DUCK_SINGLE_PROCESS ? ['--single-process', '--no-zygote'] : [],
})
try {
  const page = await browser.newPage({ deviceScaleFactor: 1 })
  // The favicon is 32 pixels square (scripts/logo.py): draw it at a whole multiple so its pixels stay square.
  for (const size of [192, 512]) {
    const side = 32 * Math.floor((size * 0.86) / 32)
    await page.setViewportSize({ width: size, height: size })
    await page.setContent(
      `<style>body{margin:0;background:#111813;display:grid;place-items:center;height:100vh}` +
        `svg{width:${side}px;height:${side}px}</style>` +
        svg,
    )
    await page.screenshot({ path: 'public/app-icon-' + size + '.png' })
  }
} finally {
  await browser.close()
}
