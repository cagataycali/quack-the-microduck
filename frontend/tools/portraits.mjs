// portraits.mjs: draws the duck's pictures for the README and the landing page from the dashboard's own 3D model.
//
//   duck.webp           the duck of the landing page, shown while its model loads
//   ask.webp            the duck beside somebody's AI app, further down on the landing page
//   flock.webp          three ducks side by side
//   <chapter>.webp      drive, talk, teach and roam as short loops, for the README
//   open/<page>.webp    what a page of the docs site opens with, until its model has loaded (docs/media/open/), and
//                       <page>-turn.webp, how the page before announces it; -dark where the theme changes it.
//                       What is on screen first, duck.webp too, also comes half as wide for phones, as -small
//   social-preview.png  the card that a link to the project shows (docs/media/). GitHub's own card is uploaded by
//                       hand: repository Settings -> Social preview.
//
// All but the card have a clear background, so one file suits light and dark pages. The poses come from the recordings
// in docs/media/scenes/ (scenes.mjs).
//
//   cd frontend && npm run docs && node tools/portraits.mjs            # every picture
//   cd frontend && npm run docs && node tools/portraits.mjs flock teach
//   cd frontend && npm run docs && node tools/portraits.mjs open open/home   # the openings, all or by name
//
// Needs Google Chrome and the Python environment (make setup), whose Pillow writes the WebP files.
import { spawnSync } from 'node:child_process'
import { createReadStream, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { chromium } from 'playwright'
import { ROOT } from './dashboard.mjs'

const OUT = join(ROOT, 'docs/media/story')
const FONT = join(
  ROOT,
  'frontend/node_modules/@fontsource-variable/inter/files/inter-latin-wght-normal.woff2',
)
const FPS = 12

// at: the moment in seconds. ducks: colour, scene and moment of each, from left to right. from and to: what a loop
// shows. view: where the camera stands (scene.ts). shift and rise move a duck, in parts of the picture's size.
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

// The openings of the pages (src/docs/opening.ts), each held at [place of its flight, second of its scene, size].
const OPENINGS = {
  about: { scene: 'hello', first: [0.6, 0] },
  app: { scene: 'hello', first: [0, 0], turn: [1, 5.2] },
  quickstart: { scene: 'drive', first: [0, 0, 0.62], turn: [0.45, 0, 0.42] },
  drive: { scene: 'drive', first: [0, 0], turn: [0, 1.1] },
  talk: { scene: 'look-turn', first: [0, 0], turn: [1, 0, 1.3] },
  teach: { scene: 'kick', first: [0, 0], turn: [0.47, 1.2], themed: true },
  roam: { scene: 'roam', first: [0, -1], turn: [1, 11], themed: true, only: 'turn' },
  robot: { scene: 'express', first: [0, 0], turn: [0.4, 2] },
  lost: { scene: 'walk', first: [0, 0.6] },
}

const types = { js: 'text/javascript', json: 'application/json', css: 'text/css', svg: 'image/svg+xml' }
const server = createServer((request, answer) => {
  if (request.url === '/') return answer.end('<!doctype html><style>body{margin:0;background:none}</style>')
  const file = createReadStream(request.url === '/inter.woff2' ? FONT : join(ROOT, 'docs', request.url))
  file.on('error', () => answer.writeHead(404).end())
  answer.setHeader('content-type', types[request.url.split('.').pop()] ?? 'application/octet-stream')
  file.pipe(answer)
}).listen(0, '127.0.0.1')
await new Promise(done => server.once('listening', done))
const url = `http://127.0.0.1:${server.address().port}/`

const encode = (frames, out, ...more) => {
  const made = spawnSync(
    join(ROOT, '.venv/bin/python'),
    ['-I', join(ROOT, 'scripts/encode_loop.py'), frames, out, String(FPS), ...more],
    { encoding: 'utf8' },
  )
  rmSync(frames, { recursive: true })
  return (made.stdout + made.stderr).trim()
}
mkdirSync(OUT, { recursive: true })
const wanted = process.argv.slice(2)
const known = [
  ...Object.keys(PICTURES),
  'open',
  ...[...Object.keys(OPENINGS), 'home', 'arena'].map(name => `open/${name}`),
  'social-preview',
]
const unknown = wanted.filter(name => !known.includes(name))
if (unknown.length) {
  console.error(`No picture named ${unknown.join(', ')}. There are: ${known.join(', ')}`)
  process.exit(1)
}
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
      console.log(name, encode(frames, join(OUT, name + '.webp'), ...(name === 'duck' ? ['small'] : [])))
      await page.close()
    }),
)
mkdirSync(join(ROOT, 'docs/media/open'), { recursive: true })
for (const [name, { scene, first, turn, themed, only }] of Object.entries(OPENINGS)) {
  if (wanted.length && !wanted.includes('open') && !wanted.includes(`open/${name}`)) continue
  for (const [kind, held] of Object.entries({ first, turn }))
    for (const dark of [false, true]) {
      if (!held || (dark && !(themed && (!only || only === kind)))) continue
      const page = await browser.newPage({
        viewport: { width: 900, height: name === 'roam' && kind === 'turn' ? 640 : 900 },
      })
      await page.goto(url)
      await page.evaluate(
        async ([name, scene, held, dark]) => {
          document.body.dataset.mdColorScheme = dark ? 'slate' : 'default'
          document.head.insertAdjacentHTML(
            'beforeend',
            `<link rel="stylesheet" href="/stylesheets/duck.css"><link rel="stylesheet" href="/stylesheets/open.css">
            <style>body { background: none !important } .open__stage::after, .scene__btn { display: none !important }
            .open--shot { height: 100vh !important; margin: 0 } .open__stick { padding: 0 !important }</style>`,
          )
          document.body.insertAdjacentHTML(
            'beforeend',
            `<header class="open open--shot open--${name}" data-opening="${name}" data-at="${held.join(' ')}"
            data-scene="/media/scenes/${scene}.json" data-model="/assets/motion/duck.bin"><div class="open__stick">
            <div class="open__stage"></div><div class="open__text"></div></div></header>`,
          )
          await new Promise(done => setTimeout(done, 300))
          await (await import('/assets/motion/motion.js')).unfold(document.querySelector('header'))
        },
        [name, scene, held, dark],
      )
      await page.waitForSelector('.is-live')
      await page.waitForTimeout(1200)
      const frames = mkdtempSync(join(tmpdir(), 'duck-opening-'))
      writeFileSync(join(frames, '0.png'), await page.screenshot({ omitBackground: true }))
      const file = `open/${name}${kind === 'turn' ? '-turn' : ''}${dark ? '-dark' : ''}.webp`
      console.log(
        file,
        encode(frames, join(ROOT, 'docs/media', file), ...(kind === 'first' ? ['small'] : [])),
      )
      await page.close()
    }
}
if (!wanted.length || wanted.includes('open/home'))
  // The house of "Give your duck a home", from the drawing the page itself opens with.
  for (const dark of [false, true]) {
    const page = await browser.newPage({ viewport: { width: 900, height: 605 } })
    await page.goto(url)
    const drawing = readFileSync(join(ROOT, 'docs/hooks/home.html'), 'utf8').replaceAll('{base}', '/')
    await page.evaluate(
      ([drawing, dark]) => {
        document.body.dataset.mdColorScheme = dark ? 'slate' : 'default'
        document.head.insertAdjacentHTML(
          'beforeend',
          '<link rel="stylesheet" href="/stylesheets/duck.css"><link rel="stylesheet" href="/stylesheets/open.css"><style>body { background: none !important }</style>',
        )
        document.body.innerHTML = `<figure class="drawing" style="margin: 0">${drawing}</figure>`
      },
      [drawing, dark],
    )
    await page.waitForLoadState('networkidle')
    await page.waitForTimeout(400)
    const frames = mkdtempSync(join(tmpdir(), 'duck-home-'))
    writeFileSync(join(frames, '0.png'), await page.screenshot({ omitBackground: true }))
    const file = `open/home${dark ? '-dark' : ''}.webp`
    console.log(file, encode(frames, join(ROOT, 'docs/media', file)))
    await page.close()
  }
if (!wanted.length || wanted.includes('open/arena')) {
  // Four ducks at the corners of a square, and the ways they are about to go.
  const page = await browser.newPage({ viewport: { width: 1600, height: 900 } })
  await page.goto(url)
  await page.evaluate(async () => {
    document.body.innerHTML = `<svg viewBox="0 0 1600 900" style="position:fixed;inset:0" fill="none" stroke="#19975c" stroke-width="9" stroke-linecap="round" stroke-dasharray="1 24">
      <path d="M455 700 L1070 330"/><path d="M1145 700 L530 330"/></svg>`
    const { stand } = await import('/assets/motion/motion.js')
    const duck = (shell, shift, rise, azimuth, zoom) =>
      stand({
        scene: 'hello',
        shell,
        shift,
        rise,
        view: { azimuth, tilt: 0.42, zoom, grid: 0 },
        model: '/assets/motion/duck.bin',
      })
    const ducks = await Promise.all([
      duck('sky', -0.2, 0.2, -0.7, 0.5),
      duck('lavender', 0.2, 0.2, 0.7, 0.5),
      duck('cream', -0.27, -0.2, -2.3, 0.68),
      duck('graphite', 0.27, -0.2, 2.3, 0.68),
    ])
    await Promise.all(ducks.map(show => show(0)))
  })
  await page.waitForTimeout(600)
  const frames = mkdtempSync(join(tmpdir(), 'duck-arena-'))
  writeFileSync(join(frames, '0.png'), await page.screenshot({ omitBackground: true }))
  console.log('open/arena.webp', encode(frames, join(ROOT, 'docs/media/open/arena.webp')))
  await page.close()
}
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
