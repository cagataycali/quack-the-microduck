// cards.mjs: draws the card that a link to a page of the docs site shows (docs/media/cards/<page>.jpg), in the look of
// the project's own card, social-preview.png (portraits.mjs). The title is the page's own first heading.
// docs/hooks/seo.yml says in words what each card shows.
//
//   cd frontend && npm run docs && node tools/cards.mjs            # every card
//   cd frontend && npm run docs && node tools/cards.mjs roam moves
//
// Needs Google Chrome.
import { createReadStream, mkdirSync, readFileSync, statSync } from 'node:fs'
import { createServer } from 'node:http'
import { join } from 'node:path'
import { chromium } from 'playwright'
import { ROOT } from './dashboard.mjs'

const OUT = join(ROOT, 'docs/media/cards')
const FONT = join(
  ROOT,
  'frontend/node_modules/@fontsource-variable/inter/files/inter-latin-wght-normal.woff2',
)

// line: what stands under the title. ducks: scene and moment of each (docs/media/scenes), its colour, where its picture
// stands (x and y of the middle and the height, in pixels) and where the camera stands (scene.ts). html: the rest.
const duck = (scene, at, shell, x, y, height, view = {}, style = '') => ({
  scene,
  at,
  shell,
  x,
  y,
  height,
  view: { grid: 0, ...view },
  style,
})
const said = words => `<p class="said">${words}</p>`
const drawing = name =>
  readFileSync(join(ROOT, `docs/hooks/${name}.html`), 'utf8').replaceAll('{base}', '/')
const phones = kind => `
  <img class="phone" style="left:300px;rotate:-7deg" src="/media/story/app/${kind}-drive.webp">
  <img class="phone" style="left:770px;rotate:7deg" src="/media/story/app/${kind}-map.webp">`
const LEAF = 'linear-gradient(#0b7a43, #16935a 55%, #0a5f36)'

const CARDS = {
  'what-is-microduck': {
    line: 'A small robot duck that walks on two legs.',
    html: `<div class="drawing" style="width:640px;top:196px;height:430px">${drawing('duck')}</div>`,
  },
  quickstart: {
    line: 'Three commands, and a simulated duck walks.',
    ducks: [duck('hello', 6, 'sky', 790, 420, 520)],
    html: '<p class="typed" style="left:270px;top:372px"><i>$</i> make start</p>',
  },
  deployment: {
    line: 'One small computer looks after every duck.',
    html: `<div class="drawing" style="width:640px;top:196px;height:430px">${drawing('home')}</div>`,
  },
  dashboard: {
    line: 'Take it for a walk.',
    ducks: [duck('drive', 1.4, 'cream', 800, 420, 560, { azimuth: -0.5 })],
    html: `<div class="keys">${[...'QWEASD'].map(key => `<kbd${key === 'W' ? ' class="held"' : ''}>${key}</kbd>`).join('')}</div>`,
  },
  agents: {
    line: 'Just say it.',
    ducks: [duck('look-turn', 0.9, 'cream', 800, 432, 520)],
    html: said('Look left, then chirp'),
  },
  moves: {
    line: 'Watch it rehearsed first. Then your duck knows it.',
    ducks: [duck('kick', 2.15, 'graphite', 640, 420, 540, { azimuth: -1.1 })],
  },
  roam: {
    line: 'Let it find its own way.',
    ducks: [duck('roam', 1.2, 'cream', 440, 430, 500, { azimuth: -0.6 })],
    html: `<svg viewBox="0 0 1280 640"><path class="way" d="M560 545C690 600 740 480 840 480S960 520 990 410"/><circle cx="990" cy="392" r="12"/></svg>
      <p class="place" style="left:990px;top:296px">Kitchen</p>`,
  },
  flock: {
    line: 'Drive one, or all of them at once.',
    ducks: ['sky', 'cream', 'lavender', 'graphite'].map((shell, n) =>
      duck(
        ...[
          ['hello', 4.4],
          ['express', 1.6],
          ['hello', 5.6],
          ['hello', 0],
        ][n],
        shell,
        235 + n * 270,
        430,
        460,
        {
          azimuth: [-0.35, -0.5, -0.7, -0.85][n],
        },
      ),
    ),
  },
  dataset: {
    line: 'Everything it did, to look at again.',
    ducks: [1.9, 2.07, 2.15, 2.4].map((at, n) =>
      duck(
        'kick',
        at,
        'sky',
        275 + n * 243,
        395,
        420,
        { azimuth: -1.1 },
        `opacity:${[0.22, 0.4, 0.65, 1][n]}`,
      ),
    ),
    html: '<div class="time"><i></i></div>',
  },
  arena: {
    line: 'Four ducks trade places without touching.',
    ducks: [
      duck('hello', 0, 'sky', 440, 330, 270, { azimuth: -0.7, tilt: 0.42 }),
      duck('hello', 0, 'lavender', 840, 330, 270, { azimuth: 0.7, tilt: 0.42 }),
      duck('hello', 0, 'cream', 350, 490, 330, { azimuth: -2.3, tilt: 0.42 }),
      duck('hello', 0, 'graphite', 930, 490, 330, { azimuth: 2.3, tilt: 0.42 }),
    ],
    html: '<svg viewBox="0 0 1280 640"><path class="way" d="M440 545L770 405M840 545L510 405"/></svg>',
  },
  robot: {
    line: 'Every control, and how far it goes.',
    ducks: [duck('express', 1.6, 'sky', 640, 432, 530)],
  },
  'duck-audio': {
    line: 'Talk through its own microphone and speaker.',
    ducks: [duck('hello', 5, 'lavender', 590, 446, 500)],
    html: `<svg viewBox="0 0 1280 640"><path class="wave" d="M738 296a46 46 0 0 1 0 72M770 266a88 88 0 0 1 0 132M802 236a130 130 0 0 1 0 192"/></svg>`,
  },
  'ios-app': {
    line: 'See, drive, talk and stop, from the sofa or from the train.',
    paper: LEAF,
    ducks: [duck('hello', 5.6, 'cream', 640, 430, 520)],
    html: phones('ios'),
  },
  'android-app': {
    line: 'See, drive, talk and stop, from the sofa or from the train.',
    paper: LEAF,
    ducks: [duck('express', 1.6, 'sky', 640, 430, 520)],
    html: phones('android'),
  },
}

const STYLE = `
  body { margin: 0; width: 1280px; height: 640px; overflow: hidden; background: #f5f7f5; color: #171c1a; font-family: Inter; text-align: center;
    --ink: #171c1a; --green: #007642; --sans: Inter }
  body.leaf { color: #fff } body.leaf .line { color: #d9f2e4 }
  h1 { display: inline-block; margin: 52px 0 0; font-size: 80px; font-weight: 700; line-height: 1; letter-spacing: -.055em; white-space: nowrap }
  p { margin: 0 } .line { margin-top: 16px; font-size: 27px; letter-spacing: -.015em; color: #626c66 }
  canvas { position: absolute } svg { position: absolute; inset: 0 } circle { fill: #007642 }
  .way, .wave { fill: none; stroke: #007642; stroke-width: 9; stroke-linecap: round; stroke-linejoin: round }
  .way { stroke-dasharray: 1 24 }
  .said { position: absolute; left: 190px; top: 360px; padding: 20px 30px; border-radius: 34px 34px 8px 34px; background: #007642; color: #fff; font-size: 34px; letter-spacing: -.02em }
  .typed { position: absolute; padding: 20px 32px; border-radius: 22px; background: #171c1a; color: #fff; font: 34px/1.2 ui-monospace, Menlo, monospace } .typed i { color: #5fd39b; font-style: normal }
  .place { position: absolute; translate: -50%; padding: 14px 26px; border-radius: 99px; background: #fff; box-shadow: 0 2px 14px #0001; font-size: 30px; font-weight: 620; letter-spacing: -.02em }
  .keys { position: absolute; left: 260px; top: 320px; display: grid; grid-template-columns: repeat(3, 84px); gap: 12px }
  kbd { padding: 26px 0; border-radius: 20px; background: #fff; box-shadow: 0 2px 10px #0001; font: 650 28px/1 Inter } .held { background: #007642; color: #fff }
  .phone { position: absolute; top: 238px; width: 210px; border: 7px solid #111; border-radius: 40px; background: #111 }
  .time { position: absolute; left: 160px; right: 160px; bottom: 34px; height: 8px; border-radius: 9px; background: linear-gradient(90deg, #007642 88%, #d2d9d3 0) }
  .time i { position: absolute; left: 88%; top: 50%; width: 26px; height: 26px; border-radius: 50%; background: #007642; translate: -50% -50% }
  .drawing { position: absolute; left: 50%; translate: -50% } .drawing svg { position: static; width: 100% } .drawing img { position: absolute; height: auto }
  .drawing__line, .drawing__way { fill: none; stroke: #171c1a; stroke-width: 5; stroke-linecap: round; stroke-linejoin: round }
  .drawing__way { stroke: #007642; stroke-dasharray: 1 14 } .drawing__light { fill: #007642 }`

const types = { js: 'text/javascript', json: 'application/json', svg: 'image/svg+xml' }
const server = createServer((request, answer) => {
  if (request.url === '/') return answer.end('<!doctype html><body>')
  const file = createReadStream(request.url === '/inter.woff2' ? FONT : join(ROOT, 'docs', request.url))
  file.on('error', () => answer.writeHead(404).end())
  answer.setHeader('content-type', types[request.url.split('.').pop()] ?? 'application/octet-stream')
  file.pipe(answer)
}).listen(0, '127.0.0.1')
await new Promise(done => server.once('listening', done))

mkdirSync(OUT, { recursive: true })
const wanted = process.argv.slice(2)
const browser = await chromium.launch({ channel: 'chrome', args: ['--use-angle=metal', '--enable-gpu'] })
for (const [name, card] of Object.entries(CARDS)) {
  if (wanted.length && !wanted.includes(name)) continue
  const title = readFileSync(join(ROOT, `docs/${name}.md`), 'utf8').match(/^# (.+)$/m)[1]
  const page = await browser.newPage({ viewport: { width: 1280, height: 640 } })
  page.on('pageerror', error => console.error(name, String(error)))
  await page.goto(`http://127.0.0.1:${server.address().port}/`)
  await page.evaluate(
    async ({ title, card, STYLE }) => {
      const font = new FontFace('Inter', 'url(/inter.woff2)', { weight: '100 900' })
      document.fonts.add(await font.load())
      document.body.classList.toggle('leaf', Boolean(card.paper))
      if (card.paper) document.body.style.background = card.paper
      document.body.innerHTML = `<style>${STYLE}</style><h1></h1><p class="line">${card.line}</p>`
      const heading = document.querySelector('h1')
      heading.textContent = title
      heading.style.fontSize = `${Math.min(80, (80 * 1120) / heading.offsetWidth)}px`
      const { stand } = await import('/assets/motion/motion.js')
      const shown = []
      for (const { at, x, y, height, style, ...duck } of card.ducks ?? []) {
        const show = await stand({ ...duck, model: '/assets/motion/duck.bin' })
        // A picture of its own for each duck, wide enough for its shadow.
        document.body.querySelector('canvas:last-of-type').style.cssText =
          `position:absolute;left:${x - height}px;top:${y - height / 2}px;width:${height * 2}px;height:${height}px;${style}`
        shown.push([show, at])
      }
      document.body.insertAdjacentHTML('beforeend', card.html ?? '')
      await Promise.all([...document.images].map(image => image.decode()))
      await new Promise(done => setTimeout(done, 300))
      await Promise.all(shown.map(([show, at]) => show(at)))
    },
    { title, card, STYLE },
  )
  await page.waitForTimeout(300)
  const path = join(OUT, `${name}.jpg`)
  await page.screenshot({ path, type: 'jpeg', quality: 86 })
  console.log(name, `${Math.round(statSync(path).size / 1024)} KB`)
  await page.close()
}
await browser.close()
server.close()
