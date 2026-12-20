import { chromium } from 'playwright'
import { readFile } from 'node:fs/promises'
const svg = await readFile('public/favicon.svg', 'utf8')
const browser = await chromium.launch({
  args: process.env.DUCK_SINGLE_PROCESS ? ['--single-process', '--no-zygote'] : [],
})
try {
  const page = await browser.newPage({ deviceScaleFactor: 1 })
  await page.setContent('<style>body{margin:0;background:#111813}svg{width:84%;margin:8%}</style>' + svg)
  for (const size of [192, 512]) {
    await page.setViewportSize({ width: size, height: size })
    await page.screenshot({ path: 'public/app-icon-' + size + '.png' })
  }
} finally {
  await browser.close()
}
