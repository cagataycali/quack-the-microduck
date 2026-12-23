// portraits.mjs: draws the duck's pictures for the README and the landing page from the dashboard's own 3D model.
//
//   duck.webp           the duck of the landing page, shown while its model loads
//   ask.webp            the duck beside somebody's AI app, further down on the landing page
//   flock.webp          three ducks side by side
//   <chapter>.webp      drive, talk, teach and roam as short loops, for the README
//   social-preview.png  the card that a link to the project shows (docs/media/). GitHub's own card is uploaded by
//                       hand: repository Settings -> Social preview.
//
// All but the card have a clear background, so one file suits light and dark pages. The poses come from the recordings
// in docs/media/scenes/ (scenes.mjs).
//
//   cd frontend && npm run docs && node tools/portraits.mjs            # every picture
//   cd frontend && npm run docs && node tools/portraits.mjs flock teach
//
// Needs Google Chrome and the Python environment (make setup), whose Pillow writes the WebP files.
import { spawnSync } from 'node:child_process'
import { createReadStream, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { chromium } from 'playwright'
import { ROOT } from './preview.mjs'

const OUT = join(ROOT, 'docs/media/story')
const FONT = join(
  ROOT,
  'frontend/node_modules/@fontsource-variable/inter/files/inter-latin-wght-normal.woff2',
)
const FPS = 12

// at: the moment in seconds. ducks: colour, scene and moment of each, from left to right. from and to: what a loop
// shows. view: where the camera stands (scene.ts). shift moves a duck sideways, in parts of the picture's width.
const LOOP = { grid: 0.45, zoom: 1.2 }
const PICTURES = {
  duck: { size: [800, 900], ducks: [{ scene: 'hello', at: 0 }], view: { grid: 0 } },
  ask: { size: [800, 900], ducks: [{ scene: 'hello', at: 5.2 }], view: { grid: 0, azimuth: 0.45 } },
  flock: {
    size: [1600, 700],
    ducks: [
      { scene: 'hello', at: 4.4, shell: 'sky', shift: -0.27, view: { azimuth: -0.35, zoom: 0.86 } },
      { scene: 'express', at: 1.6, shell: 'cream' },
      { scene: 'hello', at: 5.6, shell: 'lavender', shift: 0.27, view: { azimuth: -0.85, zoom: 0.86 } },
    ],
    view: { grid: 0 },
  },
  drive: { size: [480, 360], ducks: [{ scene: 'drive' }], from: 0.2, to: 8, view: { ...LOOP, zoom: 1.12 } },
  talk: { size: [480, 360], ducks: [{ scene: 'look-turn' }], from: 0, to: 4.5, view: LOOP },
  teach: { size: [480, 360], ducks: [{ scene: 'kick' }], from: 0.2, to: 5.6, view: LOOP },
  roam: { size: [480, 360], ducks: [{ scene: 'roam' }], from: 0.2, to: 12, view: { ...LOOP, zoom: 1.12 } },
}

const types = { js: 'text/javascript', json: 'application/json' }
const server = createServer((request, answer) => {
  if (request.url === '/') return answer.end('<!doctype html><style>body{margin:0;background:none}</style>')
  const file = createReadStream(request.url === '/inter.woff2' ? FONT : join(ROOT, 'docs', request.url))
  file.on('error', () => answer.writeHead(404).end())
  answer.setHeader('content-type', types[request.url.split('.').pop()] ?? 'application/octet-stream')
  file.pipe(answer)
}).listen(0, '127.0.0.1')
await new Promise(done => server.once('listening', done))
const url = `http://127.0.0.1:${server.address().port}/`

mkdirSync(OUT, { recursive: true })
const wanted = process.argv.slice(2)
const browser = await chromium.launch({ channel: 'chrome', args: ['--use-angle=metal', '--enable-gpu'] })
await Promise.all(
  Object.entries(PICTURES)
    .filter(([name]) => !wanted.length || wanted.includes(name))
    .map(async ([name, picture]) => {
      const [width, height] = picture.size
      const page = await browser.newPage({ viewport: { width, height } })
      await page.goto(url)
      await page.evaluate(async ({ ducks, view }) => {
        const { stand } = await import('/assets/motion/motion.js')
        window.poses = await Promise.all(
          ducks.map(duck =>
            stand({ ...duck, view: { ...view, ...duck.view }, model: '/assets/motion/duck.bin' }),
          ),
        )
      }, picture)
      const frames = mkdtempSync(join(tmpdir(), 'duck-portrait-'))
      const { from = 0, to = 0 } = picture
      const count = Math.max(1, Math.round((to - from) * FPS))
      for (let i = 0; i < count; i++) {
        await page.evaluate(
          ([at, moment]) => Promise.all(window.poses.map((show, n) => show(at ?? moment[n]))),
          [to ? from + i / FPS : null, picture.ducks.map(d => d.at ?? 0)],
        )
        writeFileSync(
          join(frames, String(i).padStart(4, '0') + '.png'),
          await page.screenshot({ omitBackground: true }),
        )
      }
      const made = spawnSync(
        join(ROOT, '.venv/bin/python'),
        ['-I', join(ROOT, 'scripts/encode_loop.py'), frames, join(OUT, name + '.webp'), String(FPS)],
        { encoding: 'utf8' },
      )
      rmSync(frames, { recursive: true })
      console.log(name, (made.stdout + made.stderr).trim())
      await page.close()
    }),
)
if (!wanted.length || wanted.includes('social-preview')) {
  const page = await browser.newPage({ viewport: { width: 1280, height: 640 } })
  await page.goto(url)
  await page.evaluate(async () => {
    const font = new FontFace('Inter', 'url(/inter.woff2)', { weight: '100 900' })
    document.fonts.add(await font.load())
    document.body.innerHTML = `<style>
      body { width: 1280px; height: 640px; overflow: hidden; background: #f5f7f5; color: #171c1a; font-family: Inter; text-align: center }
      h1 { margin: 58px 0 0; font-size: 80px; font-weight: 700; line-height: 1; letter-spacing: -.055em }
      p { margin: 20px 0 0; font-size: 27px; letter-spacing: -.015em; color: #626c66 }
      img { position: absolute; left: 50%; bottom: -8px; width: 940px; transform: translateX(-50%) }
    </style><h1>Bring your MicroDuck to life.</h1><p>Drive it, talk to it, teach it, let it roam.</p><img src="/media/story/flock.webp">`
    await document.querySelector('img').decode()
  })
  await page.screenshot({ path: join(ROOT, 'docs/media/social-preview.png') })
  console.log('social-preview')
}
await browser.close()
server.close()
