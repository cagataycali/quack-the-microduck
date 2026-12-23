import { chromium } from 'playwright'
import { bridge } from './asgi.mjs'
import { existsSync } from 'node:fs'
import { mkdir, readFile } from 'node:fs/promises'
import { setTimeout as wait } from 'node:timers/promises'
import assert from 'node:assert/strict'
import axe from 'axe-core'

const args = [
  '--host-resolver-rules=MAP * ~NOTFOUND',
  '--enable-unsafe-swiftshader',
  '--use-fake-device-for-media-stream',
  '--use-fake-ui-for-media-stream',
]
// Without a graphics card everything arrives later, so every wait may take longer. What is waited for stays the same.
const software = process.platform !== 'darwin' || !!process.env.DUCK_SOFTWARE
const patience = software ? 3 : 1
if (!software) args.push('--use-gl=angle', '--use-angle=metal', '--enable-gpu')
const output = process.env.DUCK_SCREENSHOTS || 'test-results'
await mkdir(output, { recursive: true })

async function run(name, test) {
  const browser = await chromium.launch({ args })
  const page = await browser.newPage({
    viewport: { width: 1440, height: 900 },
    deviceScaleFactor: 1,
    bypassCSP: ['voice', 'live', 'independent'].includes(name),
  })
  page.setDefaultTimeout(20000 * patience)
  const errors = []
  const violations = []
  page.on('pageerror', e => {
    console.error(e)
    errors.push(e)
  })
  const service = await bridge(page, name)
  const button = label => page.getByRole('button', { name: label, exact: true })
  const click = label => button(label).click()
  const find = async text => {
    await click('Jump to')
    await page.getByRole('combobox', { name: 'Search dashboard' }).fill(text)
    await page.keyboard.press('Enter')
  }
  const save = async (key, fullPage = false) => {
    await page.evaluate(() => document.fonts.ready)
    await page.waitForTimeout(340)
    await page.screenshot({ path: output + '/' + key + '.png', fullPage })
  }
  async function checkA11y(label) {
    if (!(await page.evaluate(() => !!window.axe))) await page.evaluate(axe.source)
    const list = await page.evaluate(async () => {
      const result = await window.axe.run(document, {
        runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'] },
      })
      return result.violations.map(v => [
        v.id,
        v.nodes.map(n => n.target[0]).slice(0, 3),
        v.nodes[0].failureSummary,
      ])
    })
    if (list.length) {
      console.error(label, list)
      violations.push(label)
    }
  }
  async function narrow() {
    await page.setViewportSize({ width: 320, height: 670 })
    const extra = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
    assert.equal(extra, 0, 'Overflow at 320 px in ' + name)
    await save(name + '-compact')
    await page.setViewportSize({ width: 1440, height: 900 })
  }
  async function until(predicate, note, duck) {
    const end = Date.now() + 7000 * patience
    while (Date.now() < end) {
      if (predicate(await service.state(duck))) return
      await wait(35)
    }
    assert.fail(note)
  }
  try {
    await page.goto(service.origin)
    await page.locator('.viewer-status').waitFor({ state: 'hidden' })
    if (['voice', 'live', 'independent'].includes(name)) {
      await page.evaluate(() => {
        const add = AudioWorklet.prototype.addModule
        AudioWorklet.prototype.addModule = async function (url) {
          const script = await (await fetch(url)).blob()
          return add.call(this, URL.createObjectURL(script))
        }
      })
    }
    await test({ page, service, button, click, find, save, checkA11y, until, narrow, browser, errors })
    assert.deepEqual(errors, [])
    assert.deepEqual(violations, [])
    console.log('PASS', name)
  } catch (error) {
    console.error(
      'FAIL',
      name,
      (await page.locator('.error,.notice,.toast').allTextContents()).join(', '),
      (await service.state()).control,
    )
    await save(name + '-failure')
    throw error
  } finally {
    await page.close()
    await service.close()
    await browser.close()
  }
}

async function owner({ page, service, button, click, save, checkA11y, narrow }) {
  const cdp = await page.context().newCDPSession(page)
  await cdp.send('WebAuthn.enable')
  await cdp.send('WebAuthn.addVirtualAuthenticator', {
    options: {
      protocol: 'ctap2',
      transport: 'internal',
      hasResidentKey: true,
      hasUserVerification: true,
      isUserVerified: true,
      automaticPresenceSimulation: true,
    },
  })
  const field = page.getByLabel('Owner token')
  await field.waitFor()
  await page.locator('.viewer-status').waitFor({ state: 'hidden' })
  await save('login')
  await checkA11y('gate')
  await field.fill('wrong token')
  await click('Sign in')
  await page.getByText('Invalid owner token').waitFor()
  await field.fill(service.owner)
  await click('Sign in')
  await page.locator('.policy:has-text("Stand")').waitFor()
  await button('Zoom in').waitFor()
  const [cookie] = await page.context().cookies(service.origin)
  assert(
    cookie.name.startsWith('__Host-') && cookie.secure && cookie.httpOnly && cookie.sameSite === 'Strict',
  )
  await save('owner')
  await narrow()
  await agents({ page, service, button, click, save, checkA11y })
  await click('Settings')
  await page.getByLabel('Device name').fill('Test key')
  await click('Add passkey')
  await page.getByText('Test key', { exact: true }).waitFor()
  await save('settings')
  await checkA11y('settings')
  await page.getByLabel('Phone name').fill('Test phone')
  const pairing = page.waitForResponse(r => r.url().endsWith('/api/phones/pairing'))
  await click('Pair a phone')
  const code = new URL((await (await pairing).json()).link).searchParams.get('code')
  await page.getByRole('img', { name: 'Pairing QR code' }).waitFor()
  await checkA11y('pairing')
  const claimed = await page.evaluate(
    code =>
      fetch('/api/phones/claim', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ code }),
      }).then(r => r.ok),
    code,
  )
  assert(claimed)
  const phone = page.locator('.access .line', { hasText: 'Test phone' })
  await phone.waitFor()
  assert.equal(await page.getByRole('img', { name: 'Pairing QR code' }).count(), 0)
  page.once('dialog', dialog => void dialog.accept())
  await phone.getByRole('button', { name: 'Remove' }).click()
  await phone.waitFor({ state: 'detached' })
  const provider = page.getByRole('combobox', { name: 'Provider', exact: true })
  await provider.selectOption('anthropic')
  await click('Load models')
  await page.getByText('Add an API key for Anthropic').waitFor()
  await page.getByLabel('API key', { exact: true }).fill('test-fixture-key')
  await click('Load models')
  await page.getByText('Connected. 2 models available.').waitFor()
  await page.getByRole('combobox', { name: 'Model', exact: true }).selectOption('claude-haiku-5-5')
  const effort = page.getByRole('combobox', { name: 'Reasoning effort', exact: true })
  await effort.locator('option[value="max"]').waitFor({ state: 'attached' })
  assert.equal(await effort.inputValue(), 'auto')
  await effort.selectOption('high')
  await checkA11y('provider')
  await provider.scrollIntoViewIfNeeded()
  await save('provider')
  await click('Save settings')
  await click('Duck settings')
  await click('Sky')
  await click('Save duck')
  await page.getByText('Saved Duck').waitFor()
  await click('Lock dashboard')
  await click('Sign in with passkey')
  await button('Zoom in').waitFor()
  await page.locator('.policy:has-text("Stand")').waitFor()
  await click('Duck settings')
  await page.locator('button[aria-pressed="true"]:has-text("Sky")').waitFor()
  await click('Close')
  await click('Settings')
  assert.equal(await provider.inputValue(), 'anthropic')
  assert.equal(await effort.inputValue(), 'high')
  assert.equal(
    await page.getByRole('textbox', { name: 'Model', exact: true }).inputValue(),
    'claude-haiku-5-5',
  )
  assert.equal(await page.getByLabel('API key', { exact: true }).inputValue(), '')
  await button('Remove saved key').waitFor()
  const settings = await page.evaluate(async () => (await fetch('/api/config')).text())
  assert(!settings.includes('test-fixture-key'), 'A saved key must stay on the server')
  page.once('dialog', d => d.accept())
  await page.locator('.access').getByRole('button', { name: 'Remove' }).click()
  await field.waitFor()
  assert.equal(await page.evaluate(async () => (await fetch('/api/state')).status), 401)
  await cdp.detach()
}

async function agents({ page, service, button, click, save, checkA11y }) {
  const card = name => page.locator('.agent-card', { has: page.locator('summary b', { hasText: name }) })
  const open = name => card(name).locator('summary').click()
  const toggle = name => page.getByRole('switch', { name, exact: true })
  await click('Voice call')
  await page.getByText('Add an API key for OpenAI under Agents.').waitFor()
  await click('Roam')
  await click('Open Agents')
  await card('Memory').getByText('0 notes').waitFor()
  await save('agents')
  await checkA11y('agents')

  await open('Memory')
  await page.getByLabel('New note').fill('The charger is in the hall')
  await click('Add note')
  await button('Forget: The charger is in the hall').waitFor()
  await save('agents-memory')

  await open('Telegram')
  await page.getByLabel('Bot token').fill('wrong')
  await click('Connect bot')
  await page.getByText('Paste the whole token from BotFather').waitFor()
  await page.getByLabel('Bot token').fill('123456789:' + 'AbCdEfGh_-'.repeat(4))
  await click('Connect bot')
  await toggle('@test_duck_bot').waitFor()
  await page.locator('button:has-text("Add a person"):enabled').waitFor()

  // Who wrote without being allowed is offered by name and number.
  await service.telegram({ user: 9, text: 'Hello?' })
  await click('Allow Person9')
  await toggle('This is me').click()
  await page.getByRole('switch', { name: 'This is me', checked: false }).waitFor()
  await card('Telegram').getByRole('button', { name: 'Allow', exact: true }).click()
  await button('Remove Person9').waitFor()
  if (await card('Telegram').getByText('(you)').count()) throw new Error('A friend is shown as the owner')
  await click('Add by user ID')
  await page.getByLabel('Telegram user ID').fill('@ada')
  await card('Telegram').getByRole('button', { name: 'Allow', exact: true }).click()
  if (!(await page.locator('input:invalid').count())) throw new Error('A @name passed for a number')
  await page.getByLabel('Telegram user ID').fill('123456789')
  await page.getByLabel('Name (optional)').fill('Ada')
  await save('agents-telegram-id')
  await checkA11y('telegram user ID')
  await card('Telegram').getByRole('button', { name: 'Allow', exact: true }).click()
  await card('Telegram').getByText('Ada (you) · 123456789').waitFor()
  await click('Remove Ada')
  await click('Remove Person9')
  await button('Remove Person9').waitFor({ state: 'detached' })

  await page.locator('button:has-text("Add a person"):enabled').click()
  const link = await page.getByRole('link', { name: 'Open in Telegram' }).getAttribute('href')
  await save('agents-telegram')
  await checkA11y('telegram')
  await service.telegram({ user: 5, text: '/start ' + link.split('start=')[1] })
  await button('Remove Person5').waitFor()
  await card('Telegram').getByText('1 person').waitFor()
  await service.telegram({ user: 5, text: 'Remember that Ada visits on Friday' })
  await card('Memory').getByText('2 notes').waitFor()
  await open('Memory')
  await card('Memory').getByText('Only for Person5').waitFor()
  await button('Edit: Ada visits on Friday').click()
  await toggle('Only for Person5 on Telegram').click()
  await save('agents-memory-private')
  await checkA11y('private note')
  await click('Save note')
  await card('Memory').getByText('Only for Person5').waitFor({ state: 'detached' })

  await open('Thinker')
  await page.getByText('Local commands cannot think.').waitFor()
  assert(await toggle('Think in the background').isDisabled())
  await page.getByLabel('Think every').selectOption('60')
  await page.getByText('About 24 turns a day').waitFor()
  await toggle('May message me on Telegram').click()
  await page.getByRole('switch', { name: 'May message me on Telegram', checked: true }).waitFor()
  await save('agents-thinker')
  await checkA11y('thinker')

  await open('Voice')
  await page.getByLabel('OpenAI API key').fill('test-fixture-key')
  await page.getByRole('combobox', { name: 'Voice', exact: true }).selectOption('cedar')
  await click('Save voice')
  await card('Voice').getByText('Ready', { exact: true }).waitFor()
  await save('agents-voice')
  await checkA11y('voice settings')
  await click('Close')

  const agents = await page.evaluate(async () => (await fetch('/api/agents')).text())
  assert(!agents.includes('test-fixture-key') && !agents.includes('AbCdEfGh'), 'Secrets stay on the server')
}

async function voice({ page, service, button, click, find, save, checkA11y }) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Zoom in').waitFor()
  await page.evaluate(() =>
    fetch('/api/agents/voice', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ provider: 'openai', api_key: 'test-fixture-key' }),
    }),
  )
  const chirp = page.waitForRequest(r => r.url().includes('/api/sounds/chirp/')).catch(() => null)
  await click('Voice call')
  await page.getByPlaceholder('Listening…').waitFor()
  assert.ok(await chirp, 'A spoken request plays the chirp')
  await page.locator('.bubble.user:has-text("Can you chirp for me?")').waitFor()
  await page.locator('.bubble.reply:has-text("Sure, here it comes.")').waitFor()
  await save('voice')
  await checkA11y('voice')
  await click('End voice call')
  await button('Voice call').waitFor()
  assert.equal(await page.locator('.bubble:has-text("Can you chirp for me?")').count(), 1)
  await click('Close conversation')
  await find('activity log')
  await page.getByLabel('Show', { exact: true }).selectOption('voice')
  await page.locator('.entry:has-text("Voice started with OpenAI")').waitFor()
  await click('Close')
}

async function places({ page, service, button, click, save, checkA11y, until, narrow }) {
  const names = ['Drive', 'Talk', 'Teach', 'Roam']
  const main = page.getByRole('navigation', { name: 'Main' })
  const panel = page.getByRole('complementary', { name: 'Control panel' })
  const entry = page.locator('#ask')
  const map = page.locator('.map-view')
  const at = async (...wanted) =>
    assert.deepEqual(await main.locator('[aria-pressed=true]').allInnerTexts(), wanted)
  const seen = label => button(label).getAttribute('aria-pressed')
  const drives = async (where, duck) => {
    await page.keyboard.down('w')
    await until(s => s.control.driving, 'The keys drive while ' + where + ' is open', duck)
    await page.keyboard.up('w')
    await until(s => !s.control.driving, 'Letting go stops in ' + where, duck)
  }
  await button('Zoom in').waitFor()
  assert.deepEqual(await main.getByRole('button').allInnerTexts(), names)
  await at()

  await click('Camera')
  for (const [place, section] of [
    ['Drive', 'Drive pad'],
    ['Teach', 'Moves'],
    ['Roam', 'Games'],
  ]) {
    await click(place)
    await at(place)
    await panel.getByRole('heading', { name: section, exact: true }).waitFor()
    assert.equal(await map.count(), place === 'Roam' ? 1 : 0)
    await drives(place)
    await save('place-' + place.toLowerCase())
    await checkA11y(place)
  }
  await click('Roam')
  await at()
  assert(await panel.isHidden())
  assert.equal(await seen('Camera'), 'true', 'The view from before Roam comes back')
  await click('Roam')
  await map.waitFor()
  await click('Depth')
  await page.keyboard.press('Escape')
  assert(await panel.isHidden())
  assert.equal(await seen('Depth'), 'true', 'A view chosen while roaming stays')
  assert(await button('Roam').evaluate(el => el === document.activeElement))
  await click('3D')

  await click('Teach')
  await page.getByLabel('Add a step').selectOption('chirp')
  await click('Talk')
  await at('Talk')
  assert(await panel.isHidden())
  assert(await entry.evaluate(el => el === document.activeElement))
  const before = service.drives()
  await page.keyboard.type('wasd')
  assert.equal(await entry.inputValue(), 'wasd')
  assert.equal(service.drives(), before, 'Talking never drives')
  await entry.fill('')
  await save('place-talk')
  await checkA11y('Talk')
  await click('Talk')
  await at()
  await page.getByRole('log', { name: 'Conversation' }).waitFor({ state: 'detached' })
  await click('Drive')
  await entry.focus()
  await at('Talk')
  await page.keyboard.press('Escape')
  await at('Drive')
  await click('Teach')
  await button('Remove Chirp, step 1').waitFor()
  await click('Close panel')

  await click('Add a duck')
  await page.getByLabel('Name', { exact: true }).fill('Sky')
  await click('Add duck')
  await page.locator('.duck-card').nth(1).waitFor()
  await click('Roam')
  await panel.getByText('2 ducks').waitFor()
  assert.equal(await map.count(), 0)
  await click('Open Sky')
  await map.waitFor()
  await click('All ducks')
  await map.waitFor({ state: 'detached' })
  await click('Open Sky')
  await map.waitFor()

  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  const bar = await main.boundingBox()
  assert(bar.y > 760 && bar.y + bar.height === 844, 'The navigation is a bar at the bottom of a phone')
  const above = async locator => {
    const box = await locator.boundingBox()
    assert(box.y + box.height <= bar.y, 'Nothing hides behind the bar')
  }
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
  await above(page.getByText('the Thinker lets a duck decide'))
  await save('place-phone-roam')
  await checkA11y('Roam on a phone')
  await click('Talk')
  await at('Talk')
  await above(page.locator('.composer'))
  await above(page.locator('.agent.open'))
  await save('place-phone-talk')
  await checkA11y('Talk on a phone')
  await click('Drive')
  await above(page.locator('.pad'))
  await drives('Drive', 'sky')
  await click('Drive')
  assert(await panel.isHidden())
}

async function navigation({ page, service, button, click, save, checkA11y, until }) {
  const search = page.getByRole('combobox', { name: 'Search dashboard' })
  const select = page.getByRole('combobox', { name: 'Jump to section' })
  const summary = page.locator('.monitor > .readings')
  const visible = locator =>
    locator.evaluate(node => {
      const r = node.getBoundingClientRect()
      return node.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2))
    })
  await button('Zoom in').waitFor()
  await click('Drive')
  await page.keyboard.down('w')
  await until(s => s.control.driving, 'Hold to move')
  await page.keyboard.press('Control+k')
  await search.waitFor()
  await until(s => !s.control.driving, 'Opening search releases held movement')
  await page.keyboard.up('w')
  const before = service.drives()
  assert(await search.evaluate(el => el === document.activeElement))
  await save('jump')
  await checkA11y('Search dashboard')
  await page.keyboard.type('wAsd qwe')
  await page.getByText(/No matches/).waitFor()
  await page.keyboard.press('Enter')
  await click('Clear search')
  await search.fill('faces')
  await page.keyboard.press('ArrowDown')
  await page.keyboard.press('Enter')
  const faces = page.getByRole('heading', { name: 'Expressions', exact: true })
  await faces.waitFor()
  assert(await visible(faces))
  await select.selectOption('voice')
  assert(await visible(page.getByRole('heading', { name: 'Sounds' })))
  await page.keyboard.press('Meta+k')
  await search.fill('games')
  await page.keyboard.press('Enter')
  assert(await visible(page.getByRole('heading', { name: 'Games', exact: true })))
  await page.locator('.map-view').waitFor()
  assert.deepEqual((await service.state()).games, [])
  assert.equal(service.drives(), before)
  await click('Close panel')
  for (const name of ['Sky', 'Lavender', 'Graphite']) {
    await click('Add a duck')
    await page.getByLabel('Name', { exact: true }).fill(name)
    await click(name)
    await click('Add duck')
    await page.getByRole('checkbox', { name, exact: true }).waitFor()
  }
  const sky = page.getByRole('checkbox', { name: 'Sky', exact: true })
  await sky.uncheck()
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('fleet')
  await summary.click()
  const readings = page.locator('.duck-readings')
  assert.equal(await readings.count(), 4)
  await save('fleet-readings')
  const positions = await page
    .locator('.duck-card')
    .evaluateAll(nodes => nodes.map(n => n.getBoundingClientRect().top))
  assert.equal(positions[0], positions[1])
  assert.equal(positions[2], positions[3])
  const skyDetails = page.locator('.duck-readings > summary').filter({ hasText: 'Sky' })
  await skyDetails.press('Space')
  await page.getByRole('heading', { name: 'Joint angles' }).waitFor()
  assert.equal((await service.state()).control.paused, false)
  assert.equal(await readings.getByRole('img', { name: 'Selected' }).count(), 3)
  assert(!(await sky.isChecked()), 'Checking readings does not change selection')
  await checkA11y('Flock telemetry')
  await skyDetails.click()
  await click('Close panel')
  for (const width of [320, 390]) {
    await page.setViewportSize({ width, height: width === 320 ? 670 : 844 })
    await save('fleet-phone-' + width)
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width)
    await summary.click()
    assert(await visible(page.locator('.duck-readings > summary').first()))
    assert(await visible(button('Stop all')))
    await save('fleet-measurements-' + width)
    await click('Close panel')
  }
  await page.getByLabel('Switch duck').selectOption('lavender')
  await page.getByLabel('Ask Lavender').waitFor()
  await click('Jump to')
  await save('jump-phone')
  await search.fill('expressions')
  await page.keyboard.press('Enter')
  await faces.waitFor()
  assert(await visible(faces))
  await save('jump-expressions')
  await select.selectOption('drive')
  assert(await visible(button('Forward')))
  assert(await visible(summary))
  assert(await visible(button('Stop all')))
  assert.equal(service.drives(), before)
  await checkA11y('Phone navigation')
}

async function games({ page, service, click, button, save, until, checkA11y, narrow }) {
  const panel = page.getByRole('complementary', { name: 'Control panel' })
  const bar = page.getByRole('region', { name: 'Current game' })
  const start = async label => {
    if ((await button('Roam').getAttribute('aria-pressed')) === 'false') await click('Roam')
    await panel.getByRole('button', { name: new RegExp('^' + label) }).click()
    await panel.getByRole('button', { name: /^End game/ }).waitFor()
    assert.equal(await bar.count(), 0, 'Roam already shows the game')
    await click('Close panel')
    await bar.waitFor()
  }
  const end = () => bar.getByRole('button', { name: 'End game', exact: true }).click()
  const checkMenu = async width => {
    await page.setViewportSize({ width, height: 810 })
    const clear = await page.locator('.stage-menu').evaluate(el => {
      const menu = el.getBoundingClientRect()
      const monitor = document.querySelector('.monitor').getBoundingClientRect()
      return menu.left >= monitor.right || menu.bottom <= monitor.top || menu.top >= monitor.bottom
    })
    assert(clear, 'Telemetry covers the view buttons at ' + width + ' px')
  }
  await button('Zoom in').waitFor()
  await checkMenu(1024)
  await click('Drive')
  await checkMenu(1366)
  await click('Close panel')
  await page.setViewportSize({ width: 1440, height: 900 })
  await click('Roam')
  await panel.getByText('Laser chase').waitFor()
  await save('games-picker')
  await checkA11y('Game picker')
  assert.deepEqual((await service.state()).games, [])
  await start('Play ball')
  await until(s => s.play.ball?.alone && s.play.ball.target, 'Ball tracking started')
  await bar.getByText('Ball game').waitFor()
  assert(await button('Forward').isHidden())
  await wait(550)
  await save('games-ball')
  await click('Camera')
  await bar.getByText('Ball game').waitFor()
  await click('3D')
  await until(s => s.play.ball.kicks > 0, 'Kick reported by the simulator')
  await page.waitForFunction(() => document.querySelector('.game-bar').textContent.includes('1 kick'))
  await save('games-kick')
  await end()
  await until(
    s => !s.games.length && s.control.armed && !s.control.paused,
    'End game keeps controls available',
  )
  await start('Laser chase')
  await bar.getByText('Laser chase').waitFor()
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('games-laser')
  await click('Drive')
  await narrow()
  await click('Close panel')
  await end()
  await until(s => !s.games.length, 'Laser chase ends')
  await click('Add a duck')
  await page.getByLabel('Name', { exact: true }).fill('Sky')
  await click('Sky')
  await click('Add duck')
  await page.locator('.duck-card').nth(1).waitFor()
  const sky = page.getByRole('checkbox', { name: 'Sky', exact: true })
  await sky.uncheck()
  await start('Theremin')
  await until(s => !!s.play.theremin?.hz, 'One duck is playing')
  await sky.check()
  await start('Theremin')
  await until(s => !!s.play.theremin?.hz, 'Sky joins the game', 'sky')
  await bar.getByText('2 ducks playing').waitFor()
  await sky.uncheck()
  await end()
  await until(s => !s.games.length, 'Selected duck ended the game')
  assert((await service.state('sky')).play.theremin)
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await start('Play ball')
  const card = page.getByRole('article', { name: 'Duck', exact: true })
  await card
    .locator('.card-game')
    .filter({ hasText: /m away/ })
    .waitFor()
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('games-flock')
  await click('Stop all')
  await until(s => s.control.paused && !s.games.length, 'Stop ends unselected games too', 'sky')
}

async function monitor({ page, service, click, button, save, checkA11y, until }) {
  const entry = page.getByLabel('Ask Duck')
  const pip = page.locator('.pip-toggle')
  const status = page.getByRole('region', { name: 'Telemetry summary' })
  const panel = page.getByRole('complementary', { name: 'Control panel' })
  const stopped = () => until(s => !s.control.driving && !s.move.applied.some(Boolean), 'Released drive')
  const noDrive = async run => {
    const before = service.drives()
    await run()
    await wait(200)
    assert.equal(service.drives(), before, 'Typing or a closed panel must never send drive commands')
    await stopped()
  }
  const reachable = locator =>
    locator.evaluate(node => {
      const { x, y, width, height } = node.getBoundingClientRect()
      return node.contains(document.elementFromPoint(x + width / 2, y + height / 2))
    })

  await button('Zoom in').waitFor()
  await status.getByText('50.0 Hz').waitFor()
  assert(await panel.isHidden())
  assert(await reachable(button('Stop')))
  await noDrive(() => page.keyboard.type('wasdqe'))
  await click('Drive')
  await page.keyboard.down('w')
  await until(s => s.control.driving, 'Keyboard works as soon as Drive is open')
  assert(service.drives() > 0)
  await entry.focus()
  await stopped()
  await page.keyboard.up('w')
  await noDrive(async () => {
    await entry.pressSequentially('we saw a duck / ')
    await page.keyboard.press('ArrowLeft')
    assert.equal(await entry.inputValue(), 'we saw a duck / ')
    await entry.fill('')
    await page.keyboard.press('Escape')
    await page.evaluate(() => {
      const field = document.createElement('div')
      field.contentEditable = 'true'
      const child = document.createElement('span')
      child.tabIndex = 0
      field.append(child)
      document.body.append(field)
      child.focus()
    })
    await page.keyboard.type('wasdqe ')
    await page.evaluate(() => document.querySelector('[contenteditable]').remove())
    await page.evaluate(() => {
      const field = document.createElement('div')
      field.setAttribute('role', 'textbox')
      field.tabIndex = 0
      document.body.append(field)
      field.focus()
    })
    await page.keyboard.type('qweasd')
    await page.evaluate(() => document.querySelector('div[role=textbox]').remove())
    await page.evaluate(() =>
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w', isComposing: true })),
    )
    await page.keyboard.press('Control+a')
    await page.keyboard.press('Meta+s')
    await page.keyboard.press('Shift+e')
    await page.getByLabel('Drive speed').focus()
    await page.keyboard.type('wasd')
    await page.keyboard.press('ArrowDown')
    await button('Forward').focus()
  })
  await page.keyboard.down('ArrowUp')
  await until(s => s.control.driving, 'The pad responds after editing')
  await click('Close panel')
  await stopped()
  await page.keyboard.up('ArrowUp')
  await noDrive(() => page.keyboard.press('ArrowUp'))
  await status.locator('.readings').click()
  await page.getByText('15 axes').waitFor()
  await noDrive(() => page.keyboard.type('ws'))
  await page.keyboard.press('Escape')
  assert(await panel.isHidden())
  await click('Drive')
  await page.keyboard.down('a')
  await until(s => s.control.driving, 'Drive before opening a dialog')
  await click('Settings')
  await stopped()
  await page.keyboard.up('a')
  await noDrive(() => page.keyboard.type('qweasd'))
  const dialog = page.getByRole('dialog')
  assert(await reachable(dialog.getByRole('button', { name: 'Stop', exact: true })))
  await click('Close')
  await click('Close panel')
  await pip.click()
  await page.waitForFunction(
    () =>
      document.querySelector('.pip') ||
      window.documentPictureInPicture?.window?.document.querySelector('.pip'),
  )
  if (await page.evaluate(() => !!window.documentPictureInPicture?.window)) {
    const win = page
      .context()
      .pages()
      .find(other => other !== page)
    assert(win)
    await win.setViewportSize({ width: 320, height: 197 })
    await win.locator('.pip .policy').waitFor()
    assert.equal(await win.locator('.pip').evaluate(node => getComputedStyle(node).display), 'flex')
    assert.equal(await win.locator('.pip .battery').innerText(), '86%')
    await win.screenshot({ path: output + '/telemetry-pip.png' })
    await win.getByRole('button', { name: 'Stop', exact: true }).click()
    await until(s => s.control.paused, 'PiP can stop motion')
    await win.getByText('Paused', { exact: true }).waitFor()
    await win.close()
    await page.locator('.pip-toggle[aria-pressed=false]').waitFor()
    await click('Drive')
    await click('Resume')
    await click('Close panel')
  } else await pip.click()
  await page.evaluate(() => Object.defineProperty(window, 'documentPictureInPicture', { value: undefined }))
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('monitor-phone')
  await click('Drive')
  assert(await reachable(button('Forward')))
  await save('monitor-pad')
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
  assert(await reachable(button('Stop')))
  assert(await reachable(button('Close panel')))
  assert(await reachable(pip))
  await pip.click()
  await page.locator('.pip .battery').waitFor()
  assert(await reachable(button('Stop')))
  await save('monitor-fallback')
  await checkA11y('Pinned readings')
  await click('Close telemetry window')
  await click('Close panel')
  assert(await panel.isHidden())
  await checkA11y('Phone with controls hidden')
}

async function preview({ page, button, click, find, save, checkA11y, until, service }) {
  await button('Zoom in').waitFor()
  await page.locator('.policy:has-text("Stand")').waitFor()
  await save('dashboard')
  await checkA11y('dashboard')
  await find('dark theme')
  await save('dark')
  await checkA11y('dashboard dark')
  await find('light theme')
  await click('Zoom in')
  await click('Reset view')
  await click('Camera')
  await page.getByText('Simulated camera').waitFor()
  await save('practice')
  assert.equal(await button('Forward').count(), 0)
  await click('Drive')
  await button('Forward').waitFor()
  await page.keyboard.down('w')
  await until(s => s.control.driving && s.move.applied[0] > 0, 'W moves forward')
  await page.keyboard.up('w')
  await until(s => !s.control.driving && s.move.applied[0] === 0, 'Key release stops drive')
  await page.getByLabel('Drive speed').selectOption('0')
  await button('Step left').hover()
  await page.mouse.down()
  await until(s => s.move.applied[1] === 0.2, 'Pointer press steps left at selected speed')
  await page.mouse.move(10, 10)
  await page.mouse.up()
  await until(s => !s.control.driving, 'Pointer capture releases drive')
  await page.locator('.sights').click()
  await page.keyboard.down('e')
  await until(s => s.move.applied[2] < 0, 'E turns right')
  await page.evaluate(() => window.dispatchEvent(new Event('blur')))
  await until(s => !s.control.driving, 'Focus loss stops drive')
  await page.keyboard.up('e')
  await page.keyboard.down('s')
  await until(s => s.move.applied[0] < 0, 'S moves backward')
  await click('Stop')
  await until(s => s.control.paused && !s.control.driving, 'Stop pauses controls')
  await page.keyboard.up('s')
  await button('Resume').waitFor()
  assert(await button('Forward').isDisabled())
  await click('Resume')
  await until(s => s.control.armed, 'Resume enables controls')
  await click('Sit down')
  await until(s => s.seat && !s.control.effect, 'Sit works')
  await page.locator('button[aria-label="Forward"]:disabled').waitFor()
  await click('Stand up')
  await until(s => s.seat === false && !s.control.effect, 'Stand works')
  await page.locator('.pad-foot button:has-text("Sit down"):enabled').waitFor()
  const yaw = page.getByLabel('Head yaw')
  await page.locator('input[aria-label="Head yaw"]:enabled').waitFor()
  await yaw.focus()
  await page.keyboard.press('ArrowLeft')
  await until(s => s.head[2] > 0, 'Head changes')
  await click('Center')
  await until(s => s.head[2] === 0, 'Head centered')
  await click('All 13')
  assert.equal(await page.locator('.expression-grid button').count(), 13)
  await click('Devastated')
  await page.getByText('Play “Devastated”?').waitFor()
  await click('Cancel')
  assert.equal((await service.state()).seat, false)
  await click('Show less')
  const curiousAudio = page.waitForResponse(r => r.url().endsWith('/api/emotions/curious/audio'))
  await click('Curious')
  assert.ok((await curiousAudio).ok())
  await until(s => s.control.effect === 'curious', 'Emotion plays')
  await until(s => !s.control.effect, 'Emotion ends')
  await page.getByLabel('Voice-bank sound').selectOption('coo')
  const voice = page.waitForResponse(r => r.url().includes('/api/sounds/coo/'))
  await click('Play')
  assert.ok((await voice).ok())
  await page.getByText('Sound · coo accepted').waitFor()
  await click('Battery?')
  await page.locator('.bubble.reply:has-text("86%")').waitFor()
  await click('Look left, then chirp')
  await until(s => s.head[2] > 0.5, 'Strands tool moves the head')
  await page.locator('.tool:has-text("Finished look left, chirp")').waitFor()
  await page.locator('.bubble.reply:has-text("Finished look left, chirp")').waitFor()
  assert.equal(await page.locator('.tool-preview:has-text("Finished look left, chirp")').count(), 0)
  await save('chat')
  await checkA11y('conversation')
  const chirp = page.waitForResponse(r => r.url().includes('/api/sounds/chirp/'))
  await page.getByLabel('Ask Duck').fill('Chirp')
  await click('Send')
  assert.ok((await chirp).ok())
  await page.locator('.bubble.reply:has-text("Finished chirp")').last().waitFor()
  await page.keyboard.press('Escape')
  await click('Settings')
  const apps = page.getByRole('region', { name: 'Connect an AI app' })
  await apps.getByText('The demo needs no key.').waitFor()
  assert.equal(
    await apps.locator('pre').textContent(),
    'claude mcp add --transport http quack http://127.0.0.1:8098/mcp',
  )
  assert.equal(await apps.getByRole('button', { name: 'Make a key' }).count(), 0)
  await click('Show log')
  await page.locator('.entry:has-text("Released drive")').first().waitFor()
  await save('activity')
  await click('Close')
  assert.equal(await button('Voice call').count(), 0)
  await click('Agents')
  await page.getByText('The demo has chat and memory.').waitFor()
  await click('Close')
  await page.locator('.monitor > .readings').click()
  await page.getByText('15 axes').waitFor()
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('telemetry')
  await checkA11y('telemetry')
  await click('Record')
  await until(s => s.recording >= 1, 'Recording runs')
  await page.locator('.recordings button:has-text("Finish")').click()
  await page.getByRole('button', { name: /^Replay / }).click()
  await button('End replay').waitFor()
  await save('replay')
  await checkA11y('replay')
  await click('Drive')
  await page.getByText('The 3D view shows a recording').waitFor()
  assert(await button('Forward').isDisabled())
  await button('Play replay').waitFor()
  await click('End replay')
  await page.locator('.monitor > .readings').click()
  page.once('dialog', d => d.accept())
  await page.getByRole('button', { name: /^Delete / }).click()
  await page.getByText('Record movement for up to ten minutes').waitFor()
  await click('Drive')
  await click('Center')
  await click('3D')
  await gamepad({ page, click, until })
  await button('Zoom in').waitFor()
  for (const [key, width, height] of [
    ['laptop', 1280, 800],
    ['tablet', 768, 1024],
    ['landscape', 844, 390],
    ['compact', 320, 670],
    ['phone', 390, 844],
  ]) {
    await page.setViewportSize({ width, height })
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
    assert.equal(overflow, 0, 'Overflow on ' + key)
    await save(key)
  }
  await save('phone-full', true)
  await checkA11y('phone')
  await click('Show chat')
  await page.locator('.bubble.reply:has-text("86%")').waitFor()
  await save('phone-chat')
  assert(
    await page.locator('.messages').evaluate(el => {
      const r = el.getBoundingClientRect()
      return el.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2))
    }),
    'Phone conversation must cover the drive pad',
  )
  await click('Close conversation')
  await click('Settings')
  await save('phone-settings')
  await click('Close')
}

async function gamepad({ page, click, until }) {
  await page.evaluate(() => {
    window.pad = {
      connected: true,
      mapping: 'standard',
      axes: [0, -1, 0, 0],
      buttons: [{}, { pressed: false }],
    }
    navigator.getGamepads = () => {
      if (window.pad.axes.every(axis => axis === 0)) window.centerSeen = true
      return [window.pad]
    }
  })
  const set = change => page.evaluate(c => void Object.assign(window.pad, c), change)
  await page.waitForTimeout(250)
  await until(s => !s.control.driving, 'A stick that was already pushed does nothing')
  await set({ axes: [0, 0, 0, 0] })
  await page.waitForFunction(() => window.centerSeen)
  await set({ axes: [0, -0.5, 0, 0] })
  await until(s => Math.abs(s.move.applied[0] - 0.1) < 0.001, 'Half a push walks at half speed')
  await page.getByLabel('Ask Duck').focus()
  await until(s => !s.control.driving, 'Focusing chat releases the stick')
  await page.keyboard.type('wasd')
  await page.getByLabel('Ask Duck').fill('')
  await page.keyboard.press('Escape')
  await wait(200)
  await until(s => !s.control.driving, 'A stick held while typing cannot resume motion')
  await page.evaluate(() => {
    window.centerSeen = false
  })
  await set({ axes: [0, 0, 0, 0] })
  await page.waitForFunction(() => window.centerSeen)
  await set({ axes: [0, 0, 1, 0] })
  await until(s => s.move.applied[2] < 0 && s.move.applied[0] === 0, 'The right stick turns')
  await set({ buttons: [{}, { pressed: true }] })
  await until(s => s.control.paused && !s.control.driving, 'B stops')
  await set({ buttons: [{}, { pressed: false }] })
  await click('Resume')
  await until(s => s.control.armed, 'Resumed')
  await page.waitForTimeout(250)
  await until(s => !s.control.driving, 'Resuming never restarts a held stick')
  await set({ connected: false })
}

async function lab({ page, button, click, service, save, until, checkA11y, narrow }) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await click('Drive')
  await button('Enable controls').waitFor()
  assert(await button('Forward').isDisabled())
  await button('Enlarge camera').waitFor()
  await page.locator('.video[width="480"]').waitFor()
  await save('fixture-monitor')
  await narrow()
  await page.locator('.monitor > .readings').click()
  await page.getByText('Homed', { exact: true }).waitFor()
  await page.getByText('Measured', { exact: true }).waitFor()
  const nearby = page.locator('.section', { hasText: 'Ducks nearby' })
  await nearby.locator('.line', { hasText: 'Duck 3D2A' }).getByText('right beside it').waitFor()
  await nearby.locator('.line', { hasText: 'Duck 001F' }).getByText('far away').waitFor()
  await click('Velocity & load')
  await page.locator('details[open]').getByText('35 mA', { exact: true }).first().waitFor()
  await click('Show angles')
  await click('Drive')
  await click('Include current camera frame')
  await page.getByText(/The current camera picture/).waitFor()
  await click('Close conversation')
  assert.equal(await button('Include current camera frame').getAttribute('aria-pressed'), 'false')
  await click('Enlarge camera')
  await page.getByRole('link', { name: 'Save snapshot' }).waitFor()
  await button('Enlarge 3D').waitFor()
  await click('Enable controls')
  await page.getByRole('dialog').getByText('Test fixture', { exact: true }).waitFor()
  await page.getByRole('dialog').getByRole('button', { name: 'Enable controls' }).click()
  await button('Release').waitFor()
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await checkA11y('lab')
  await save('fixture-armed')
  await button('Forward').hover()
  await page.mouse.down()
  await until(s => s.control.driving, 'Driving in the fixture')
  await service.camera(false)
  await page.getByText('No fresh camera frames').waitFor()
  await until(s => !s.control.driving, 'Losing camera when selected releases drive')
  assert(await button('Forward').isDisabled())
  await page.mouse.up()
  await service.camera(true)
  await page.locator('.video[width="480"]').waitFor()
  assert(!(await service.state()).control.driving)
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await page.getByText('In control · stays on until you release it').waitFor()
  await page.getByRole('button', { name: 'Stop', exact: true }).click()
  await page.getByText(/Controls stay on/).waitFor()
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  assert.equal(await button('Enable controls').count(), 0, 'Stop keeps kept controls on')
  await service.fall()
  await page.getByText('It has fallen over').waitFor()
  assert(await button('Forward').isDisabled())
  await save('fixture-fallen')
  await click('Get up')
  await page.getByText(/is getting up/).waitFor()
  await until(s => !s.control.blocked, 'Get up stands the fallen duck back up')
  assert((await service.asked()).some(([method, params]) => method === 'robot.enable' && params.on))
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  const warned = new Promise(resolve =>
    page.once('dialog', d => {
      resolve(d.message())
      void d.accept()
    }),
  )
  await click('Roam')
  await page.getByRole('button', { name: /^Follow me/ }).click()
  assert((await warned).includes('walk without you'), 'Following walks, so it asks first')
  await until(s => s.games.includes('follow') && s.play.follow.what === 'person', 'It follows a person')
  assert(
    (await service.asked()).some(
      ([method, params]) =>
        method === 'robot.follow' && params.active && params.target === 'person' && params.walk === true,
    ),
    'Follow me asks the robot for a person, walking',
  )
  await page.locator('.news:has-text("Follows person · 1.20 m away")').waitFor()
  await page.locator('.play .text-btn:has-text("End game")').click()
  await until(s => !s.games.length, 'Following ends')
  await click('Drive')
  await click('Release')
  await button('Enable controls').waitFor()
  assert(await button('Forward').isDisabled())
}

async function flock({ page, service, button, click, save, checkA11y, until, narrow, browser, errors }) {
  const dialog = page.getByRole('dialog')
  const tick = name => page.getByRole('checkbox', { name, exact: true })
  const card = name => page.locator('.duck-card', { has: page.getByText(name, { exact: true }) })
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Zoom in').waitFor()

  await click('Add a duck')
  await page.getByLabel('Name', { exact: true }).fill('Sky')
  await page.getByLabel('Kind').selectOption('sim')
  await click('Sky')
  await click('Add duck')
  await page.getByText('Sky joined the flock').waitFor()
  await card('Sky').waitFor()
  await click('Add a duck')
  await page.getByLabel('Name', { exact: true }).fill('Sun')
  await page.getByLabel('Address on your network').fill('duck-3.local')
  await page.getByLabel('Setup code').fill('md1:sun')
  await save('flock-add')
  await checkA11y('add a duck')
  await click('Add duck')
  await page.getByText('Paste the whole setup code').waitFor()
  await page.getByLabel('Setup code').fill('md1:sun:' + 'ab'.repeat(32))
  await page.getByLabel('Allow movement from this dashboard').check()
  await click('Add duck')
  await page.getByText('Sun is connected. Battery 86%').waitFor()
  await click('Done')
  await page.locator('canvas[data-drawn]').nth(2).waitFor()
  await page.locator('.mode:has-text("3 of 3 online")').waitFor()
  await save('flock')
  await checkA11y('flock')
  await click('Drive')

  await page.keyboard.down('w')
  for (const duck of ['duck', 'sky'])
    await until(s => s.control.driving && s.move.applied[0] > 0, duck + ' walks with the flock', duck)
  assert.equal((await service.state('sun')).control.driving, false)
  await page.keyboard.up('w')
  await until(s => !s.control.driving, 'Letting go stops the flock', 'sky')
  await click('Enable controls')
  await dialog.getByText('Sun', { exact: true }).waitFor()
  await dialog.getByRole('button', { name: 'Enable controls' }).click()
  await page.getByText(/Sun in control/).waitFor()
  await tick('Duck').uncheck()
  await page.locator('.panel-head:has-text("2 ducks")').waitFor()
  await page.keyboard.down('w')
  await until(s => s.control.driving, 'The real duck walks too', 'sun')
  await until(s => s.control.driving, 'Sky walks', 'sky')
  assert.equal((await service.state('duck')).control.driving, false)
  await click('Stop Sun')
  await until(s => !s.control.driving && !s.control.paused, 'One duck stops and keeps its controls', 'sun')
  await page.keyboard.up('w')
  assert.equal((await service.state('sky')).control.paused, false)
  await tick('Duck').check()
  await tick('Sun').uncheck()

  await click('Teach')
  await click('Find moves')
  await click('Hub search')
  await page.getByLabel('Search moves').fill('hop')
  await page.getByRole('article', { name: 'Tiny hop by friend' }).waitFor()
  await page.getByText('Made for bigduck').waitFor()
  await save('moves')
  await checkA11y('moves')
  await click('Run now Tiny hop by friend')
  for (const duck of ['duck', 'sky']) await until(s => s.policy === 'tiny-hop', duck + ' hops', duck)
  for (const duck of ['duck', 'sky']) await until(s => s.policy === 'stand', duck + ' stands', duck)
  await click('Find moves')
  await click('Hub search')
  await page.getByLabel('Search moves').fill('strut')
  await page.getByLabel('Seconds').fill('1')
  await click('Add only Strut by friend')
  await page.getByText(/learned strut/).waitFor()
  await click('Close')
  await page.locator('.move-list button:has-text("Strut")', { hasText: '1.0 s' }).waitFor()
  assert.match(await page.locator('.move-list button').first().innerText(), /^Strut/)

  for (const step of ['chirp', 'tiny-hop', 'look left'])
    await page.getByLabel('Add a step').selectOption(step)
  await click('Remove Chirp, step 1')
  await page.locator('.combo').scrollIntoViewIfNeeded()
  await save('combo')
  await click('Play combo')
  await page.locator('.chip.now:has-text("Tiny hop")').waitFor()
  await until(s => s.head[2] > 0.5 && !s.control.combo, 'The combo ends with a look', 'sky')
  await page.getByLabel('Ask the flock').fill('Sky, sit then chirp')
  await click('Send')
  await page.locator('.bubble.reply:has-text("Finished sit, chirp")').waitFor()
  assert.equal((await service.state('sky')).seat, true)
  assert.equal((await service.state('duck')).seat, false)
  await save('flock-chat')
  await click('Close conversation')
  await click('Open Sky')
  await button('Zoom in').waitFor()
  await page.locator('.flock-list button[aria-pressed="true"]:has-text("Sky")').waitFor()
  await click('Drive')
  await click('Stand up')
  await until(s => s.seat === false && !s.control.effect, 'Sky stands again', 'sky')
  await friend({ page, service, click, save, checkA11y, until, browser, errors })
  await click('All ducks')
  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  await save('flock-phone', true)
  await checkA11y('flock phone')
  await click('Stop all')
  for (const duck of ['duck', 'sky']) await until(s => s.control.paused, duck + ' stops', duck)
  await until(s => !s.control.driving && !s.control.paused, 'Sun stops and keeps its controls', 'sun')
}

async function friend({ page, service, click, save, checkA11y, until, browser, errors }) {
  await click('Invite a friend')
  await page.getByLabel('Name', { exact: true }).fill('Ada')
  assert(await page.getByLabel('Sky', { exact: true }).isChecked())
  await save('friends')
  await checkA11y('friends')
  await click('Create invitation')
  const link = await page.getByLabel('Invitation link').inputValue()
  const context = await browser.newContext({ viewport: { width: 390, height: 844 } })
  const other = await context.newPage()
  other.setDefaultTimeout(11000)
  other.on('pageerror', e => errors.push(e))
  await service.attach(other)
  await other.goto(link)
  await other.getByText('You are invited').waitFor()
  await other.locator('.viewer-status').waitFor({ state: 'hidden' })
  await other.screenshot({ path: output + '/join.png' })
  await other.getByRole('button', { name: 'Join' }).click()
  await other.getByRole('button', { name: 'Zoom in' }).waitFor()
  assert.equal(new URL(other.url()).hash, '', 'The link does not stay in the address bar')
  await other.locator('.flock-note:has-text("Ada")').waitFor()
  assert.deepEqual(await other.locator('.flock-list button').allTextContents(), ['Sky'])
  for (const hidden of [
    'Talk',
    'Settings',
    'Runs',
    'Agents',
    'Add a duck',
    'Show chat',
    'Map',
    'Depth',
    'Care for Sky',
  ])
    assert.equal(await other.getByRole('button', { name: hidden, exact: true }).count(), 0, hidden)
  await other.bringToFront()
  await other.getByRole('button', { name: 'Teach', exact: true }).click()
  await other.locator('.move-list button').first().waitFor()
  assert.equal(await other.getByRole('button', { name: 'Find moves' }).count(), 0)
  await other.getByRole('button', { name: 'Roam', exact: true }).click()
  await other.getByText('Laser chase').waitFor()
  assert.equal(await other.locator('.map-view').count(), 0, 'The map of a home stays private')
  assert.equal(await other.getByText('Thinker').count(), 0)
  await other.getByRole('button', { name: 'Drive', exact: true }).click()
  await other.locator('button[aria-label="Forward"]:enabled').focus()
  await other.keyboard.down('Enter')
  await until(s => s.control.driving, 'The friend drives Sky', 'sky')
  await page.getByText('Ada · Sky').waitFor()
  await page.getByText('Here now').waitFor()
  await other.keyboard.up('Enter')
  await other.screenshot({ path: output + '/friend.png', fullPage: true })
  await page.getByRole('button', { name: 'Remove Ada' }).click()
  await other.getByText('Your visit has ended').waitFor()
  await click('Close')
  await context.close()
}

async function features({ page, service, button, click, find, save, checkA11y, until }) {
  const slide = async (name, key) => {
    await page.locator(`input[aria-label="${name}"]:enabled`).focus()
    await page.keyboard.press(key)
  }
  const near = (a, b) => Math.abs(a - b) < 0.02
  await click('Drive')
  const answer = service.late()
  await slide('Body height', 'Home')
  await page.waitForTimeout(1000)
  assert.equal(await page.getByLabel('Body height').inputValue(), '-25', 'It waits for a slow answer')
  answer()
  await until(s => near(s.stance.height, -25), 'The body goes down')
  await slide('Lean to the side', 'End')
  await until(s => near(s.stance.roll, 15) && near(s.stance.height, -25), 'It leans too')
  await slide('Beak opening', 'End')
  await until(s => near(s.stance.open, 1), 'The beak opens')
  await slide('Head tilt', 'End')
  await until(s => s.head[3] > 0.3, 'The head tilts')
  await click('Cyan')
  await until(s => s.light.on && s.light.color === 'cyan', 'The light is cyan')
  await slide('Brightness', 'Home')
  await until(s => near(s.light.level, 0.05), 'The light is dim')
  await page.locator('.viewer').scrollIntoViewIfNeeded()
  await save('body')
  await page.getByRole('switch', { name: 'Light' }).click()
  await until(s => !s.light.on, 'The light is off')
  await click('Straighten')
  await until(
    s => s.stance.height === 0 && s.stance.roll === 0 && s.stance.open === 0,
    'It stands straight',
  )
  await click('Center')

  await page.getByLabel('Voice-bank sound').selectOption('wheee')
  const ride = page.locator('.play-btn.hold')
  await ride.hover()
  await page.mouse.down()
  await page.locator('.play-btn.held').waitFor()
  await page.waitForTimeout(600)
  await save('wheee')
  await page.mouse.up()
  await page.locator('.play-btn.held').waitFor({ state: 'hidden' })
  await page.getByLabel('Voice-bank sound').selectOption('coo')

  await click('Roam')
  await page.locator('.map-view').waitFor()
  await page.getByRole('button', { name: /^Play ball/ }).click()
  await until(s => s.games.includes('ball') && s.play.ball.alone, 'It plays ball by itself')
  await page.locator('.news').waitFor()
  assert(await page.getByLabel('Head yaw').isDisabled(), 'The head belongs to the game')
  await save('play')
  await checkA11y('play')
  await click('Map')
  await page.getByText(/\d+ stops/).waitFor({ timeout: 30000 })
  await page.waitForTimeout(6000)
  await save('map')
  await checkA11y('map')
  await click('Depth')
  await page.getByRole('img', { name: /Nearest thing|Nothing in reach/ }).waitFor()
  await save('depth')
  await checkA11y('depth')
  await find('dark theme')
  await save('depth-dark')
  await click('Map')
  await page.locator('.map-view canvas').waitFor()
  await save('map-dark')
  await checkA11y('map dark')
  await find('light theme')
  await click('3D')
  await page.locator('.news').scrollIntoViewIfNeeded()
  await page.locator('.play .text-btn:has-text("End game")').click()
  await until(s => !s.games.length, 'The game ends')
  await page.getByRole('button', { name: /^Theremin/ }).click()
  await until(s => s.games.includes('theremin'), 'The theremin plays')
  await page.locator('.news:has-text("Theremin ·")').waitFor()
  await click('Stop')
  await until(s => !s.games.length && s.control.paused, 'Stop ends every game')
  await click('Resume')
  await click('Map')
  // A person reads a confirm box for a while, and the page is frozen until they answer. On a busy computer the
  // states of that time come a moment after the answer. The page must not take that for a lost connection.
  const slowly = () =>
    page.once('dialog', d => {
      const deliver = service.late()
      setTimeout(async () => {
        await d.accept()
        setTimeout(deliver, 600)
      }, 2500)
    })
  slowly()
  await page.locator('.map-view .text-btn:has-text("Wander")').click()
  await until(s => s.games.includes('solo'), 'It wanders after a slow yes')
  await page.locator('.map-view .text-btn:has-text("Stop wandering")').click()
  await until(s => !s.games.length, 'The wandering stops')
  const drawing = page.locator('.map-view svg.map-go')
  await drawing.waitFor()
  const area = await drawing.boundingBox()
  slowly()
  await drawing.click({ position: { x: area.width / 2 - 40, y: area.height / 2 - 30 } })
  await page.locator('.map-route').waitFor({ timeout: 10000 })
  await save('map-trip')
  await page.locator('.map-route').waitFor({ state: 'detached', timeout: 30000 })
  await until(s => !s.control.combo, 'The trip ends')
  // A server that falls silent while the page is awake is a lost connection, and the page connects again.
  const speak = service.late()
  const lost = page.getByText('Waiting for the dashboard').first()
  await lost.waitFor()
  speak()
  await lost.waitFor({ state: 'hidden' })
  await click('3D')
  await page.getByRole('button', { name: /^Care for/ }).click()
  await page.getByText(/is simulated/).waitFor()
  await page.locator('summary:has-text("Lifetime")').click()
  await page.locator('.line:has-text("Walked")').waitFor()
  await save('care-simulated')
  await checkA11y('care simulated')
  await click('Close')
  for (const [key, width, height] of [
    ['features-phone', 390, 844],
    ['features-compact', 320, 670],
  ]) {
    await page.setViewportSize({ width, height })
    for (const view of ['Map', 'Depth']) {
      await click(view)
      const extra = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
      assert.equal(extra, 0, 'Overflow on ' + key)
      await save(key + '-' + view.toLowerCase())
    }
    await click('3D')
    await save(key, true)
  }
  await checkA11y('features phone')
}

// Settings, "Connect an AI app": make a key, use it, find the right set-up, and take the key away again.
async function keys({ page, service, button, click, find, save, checkA11y }) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Zoom in').waitFor()
  await page.evaluate(() => {
    window.pasted = ''
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText: async text => void (window.pasted = text) },
    })
  })
  const part = page.getByRole('region', { name: 'Connect an AI app' })
  const setup = part.getByRole('combobox', { name: 'Set up' })
  const shown = part.locator('pre')
  const show = async (name, width, height) => {
    await page.setViewportSize({ width, height })
    await part.evaluate(node => node.scrollIntoView())
    const over = await part.evaluate(node => {
      const right = node.closest('dialog').getBoundingClientRect().right
      return [...node.querySelectorAll('*')].filter(
        n => !n.closest('pre *') && n.getBoundingClientRect().right > right,
      ).length
    })
    assert.equal(over, 0, name + ' is wider than the dialog')
    await save(name)
    await checkA11y(name)
  }

  await click('Settings')
  await part.waitFor()
  // Everything by keyboard: name, what it may do, make.
  await part.getByLabel('Which app').focus()
  await page.keyboard.type('Claude Code')
  await page.keyboard.press('Tab')
  assert(
    await part.getByRole('radio', { name: /^Look See/ }).isChecked(),
    'Looking is what a key may do at first',
  )
  await page.keyboard.press('ArrowDown')
  assert(await part.getByRole('radio', { name: /^Look and act/ }).isChecked())
  await show('keys-form', 1440, 900)
  await show('keys-form-phone', 320, 670)
  await page.keyboard.press('Enter')
  const heading = part.getByRole('heading', { name: 'The key for Claude Code' })
  await heading.waitFor()
  assert(await heading.evaluate(node => node === document.activeElement), 'The new key takes the focus')
  const key = await part.locator('code').textContent()
  assert.match(key, /^quack_[\w-]{43}$/)
  await part.getByRole('button', { name: 'Copy key' }).click()
  await part.getByText('Copied').waitFor()
  assert.equal(await page.evaluate(() => window.pasted), key)

  // The guide and this screen give the same set-ups, whatever their line breaks.
  const guide = new URL('../../docs/mcp.md', import.meta.url)
  const squeeze = text => text.replace(/\s/g, '')
  const told = existsSync(guide) && squeeze(await readFile(guide, 'utf8'))
  for (const app of await setup.locator('option').allTextContents()) {
    await setup.selectOption(app)
    const text = await shown.textContent()
    if (text.startsWith('{')) JSON.parse(text)
    assert(text.includes(service.origin), app + ' has the address')
    assert(text.includes(key) || app === 'Claude on the web', app + ' has the key')
    for (const part of app.endsWith('by address') ? text.split('\n') : [text])
      assert(
        !told || told.includes(squeeze(part).replaceAll(key, 'quack_your_key')),
        app + ' is as in docs/mcp.md',
      )
  }
  await setup.selectOption('Claude Code')
  await part.getByRole('button', { name: 'Copy set-up' }).click()
  await page.waitForFunction(() =>
    window.pasted.startsWith('claude mcp add --transport http --scope user quack https://'),
  )
  await show('keys-made', 1440, 900)
  await show('keys-made-phone', 320, 670)

  const ask = () =>
    page.evaluate(
      key =>
        fetch('/mcp', {
          method: 'POST',
          credentials: 'omit',
          headers: {
            'Content-Type': 'application/json',
            Accept: 'application/json, text/event-stream',
            Authorization: 'Bearer ' + key,
          },
          body: JSON.stringify({
            jsonrpc: '2.0',
            id: 1,
            method: 'initialize',
            params: {
              protocolVersion: '2025-11-25',
              capabilities: {},
              clientInfo: { name: 'browser test', version: '1' },
            },
          }),
        }).then(r => r.status),
      key,
    )
  assert.equal(await ask(), 200)
  await part.getByRole('button', { name: 'Done' }).click()
  assert(!(await page.content()).includes(key), 'The key is shown once')
  await click('Close')
  await click('Settings')
  await part.getByText(/Look and act, last used/).waitFor()

  await click('Close')
  await find('dark theme')
  await click('Settings')
  await show('keys-dark', 1440, 900)
  await show('keys-dark-phone', 320, 670)
  await page.setViewportSize({ width: 1440, height: 900 })
  page.once('dialog', dialog => void dialog.accept())
  await part.getByRole('button', { name: 'Remove the key of Claude Code' }).click()
  await part.getByText(/last used/).waitFor({ state: 'detached' })
  assert.equal(await ask(), 401)
}

async function memory({ page, service, button, click, save, checkA11y }) {
  const card = page.locator('.agent-card', { has: page.locator('summary b', { hasText: 'Memory' }) })
  const learning = page.getByRole('switch', { name: 'Learn after each conversation' })
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Enlarge camera').waitFor()
  await page.evaluate(async () => {
    const post = (path, body) =>
      fetch('/api/' + path, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }).then(r => r.text())
    for (let i = 1; i <= 44; i++) await post('notes', { text: `Box ${i} stands in the cellar` })
    await post('notes', { text: 'Ada feeds the cat at seven', about: 'Ada', important: true })
    await post('chat', { message: 'Remember that the ladder is behind the kitchen door' })
  })
  await click('Agents')
  await card.getByText('46 notes').waitFor()
  await card.locator('summary').click()
  await button('Forget: Box 44 stands in the cellar').waitFor()
  await page.waitForFunction(() => document.querySelectorAll('.notes li').length === 20)
  await save('memory')
  await checkA11y('memory')
  await click('Show more')
  await click('Show more')
  await button('Forget: Box 1 stands in the cellar').waitFor()
  await button('Show more').waitFor({ state: 'detached' })

  const search = page.getByLabel('Search notes')
  await search.fill('when are the cats fed')
  await page.getByText('of 46 notes').waitFor()
  await button('Edit: Ada feeds the cat at seven').click()
  await page.getByLabel('Note', { exact: true }).fill('Ada feeds the cat at eight')
  await save('memory-edit')
  await checkA11y('memory edit')
  await click('Save note')
  await button('Edit: Ada feeds the cat at eight').waitFor()
  await click('Forget: Ada feeds the cat at eight')
  await card.getByText('45 notes', { exact: true }).waitFor()
  await search.fill('spaceship')
  await page.getByText('No note fits.').waitFor()
  await search.fill('')

  await learning.click()
  await page.getByRole('switch', { name: 'Learn after each conversation', checked: true }).waitFor()
  await page.getByText('That costs about 1 request to the model.').waitFor()
  await click('Learn from what happened so far')
  await button('Learn from what happened so far').waitFor({ state: 'detached' })
  await button('Stop reading').waitFor({ state: 'detached' })
  assert.equal(await card.locator('.error').count(), 0)
  await page.evaluate(() => (document.documentElement.dataset.theme = 'dark'))
  await save('memory-dark')
  await checkA11y('memory dark')
  await page.setViewportSize({ width: 390, height: 844 })
  await save('memory-phone-dark')
  await page.evaluate(() => (document.documentElement.dataset.theme = 'light'))
  await save('memory-phone')
  await checkA11y('memory phone')
  assert(await card.evaluate(e => e.scrollWidth <= e.clientWidth))
}

async function care({ page, button, click, service, save, until, checkA11y, narrow }) {
  const card = name => page.locator('.agent-card', { has: page.locator('summary b', { hasText: name }) })
  const open = async name => {
    await card(name).locator('summary').first().click()
    await card(name).locator('.agent-body').waitFor()
    await page.waitForFunction(() => !document.querySelector('.care')?.innerText.includes('Asking '))
  }
  const press = (name, label) =>
    card(name).getByRole('button', { name: label, exact: true }).first().click()
  const asked = async (method, params) => {
    const calls = []
    for (let i = 0; i < 100; i++) {
      calls.push(...(await service.asked()))
      const call = calls.find(c => c[0] === method)
      if (call) {
        if (params) assert.deepEqual(call[1], params)
        return
      }
      await wait(30)
    }
    assert.fail(method + ' was not asked, only ' + calls.map(c => c[0]).join(', '))
  }
  const yes = () => page.once('dialog', d => d.accept())
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Enlarge camera').waitFor()
  await click('Agents')
  await card('Voice').locator('summary').first().click()
  await click('Pair Test fixture')
  await page.getByLabel('Pairing key').waitFor()
  assert.ok((await page.getByLabel('Pairing key').inputValue()).length > 30)
  await page.getByText(/python3 duck_audio.py/).waitFor()
  await checkA11y('Duck audio')
  yes()
  await click('Unpair')
  await button('Pair Test fixture').waitFor()
  await click('Close')
  await page.locator('.video[width="480"]').waitFor()
  await click('Enlarge camera')
  await page.locator('.sights text:has-text("duck")').first().waitFor()
  await click('Drive')
  await click('Enable controls')
  await page.getByRole('dialog').getByRole('button', { name: 'Enable controls' }).click()
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await page.locator('input[aria-label="Volume"]:enabled').focus()
  await page.keyboard.press('End')
  await asked('robot.setVolume', { volume: 100 })
  const picture = page.locator('.sights.able')
  await picture.click({ position: { x: 200, y: 400 } })
  await until(s => s.head[2] > 0.1, 'A click on the picture turns the head')
  await click('Record clip')
  await wait(450)
  const clip = page.waitForEvent('download')
  await click('Stop and save')
  assert.match((await clip).suggestedFilename(), /^duck-\d+\.(webm|mp4)$/)
  await save('sights')
  await checkA11y('sights')

  await click('Care for Test fixture')
  await page.getByRole('heading', { name: 'Care for Test fixture' }).waitFor()
  for (const [name, text] of [
    ['Health', 'Test fixture is well'],
    ['Power', 'Cuts the power of all joints at once.'],
    ['Diagnostics', 'Download report'],
    ['Lifetime', 'New left foot'],
    ['Policies', 'calm.onnx · community'],
    ['Gamepad', 'A + LB'],
    ['Photos', 'Show photos'],
    ['Tags', 'Write tag'],
    ['Recognition', 'Ducks'],
    ['Name and looks', '0123456789abcdef'],
    ['Wi-Fi', '192.168.10.148'],
    ['Account and privacy', 'duckowner'],
    ['Software updates', 'Robot software'],
    ['Operating system', 'copy A'],
    ['Services and logs', 'Movement'],
  ]) {
    await open(name)
    await card(name).getByText(text).first().waitFor()
    const key = 'care-' + name.toLowerCase().split(' ')[0]
    await page.locator('.care').evaluate((el, title) => {
      for (const b of el.querySelectorAll('summary b')) if (b.textContent === title) b.scrollIntoView()
    }, name)
    await save(key)
    await checkA11y(key)
  }
  assert.equal(await page.locator('.care .error').count(), 0)

  await open('Photos')
  await card('Photos')
    .getByText(/Bluetooth is off on the dashboard/)
    .waitFor()
  assert(await card('Photos').getByRole('button', { name: 'Show photos' }).isDisabled())

  await service.asked()
  await open('Power')
  yes()
  await press('Power', 'Rest')
  await card('Power').getByText('accepted: rest').waitFor()
  await asked('robot.rest')
  await open('Lifetime')
  await open('Policies')
  yes()
  await press('Policies', 'Put back the original for Standing')
  await asked('robot.loadPolicy', { slot: 'stand' })
  await open('Gamepad')
  await card('Gamepad').getByLabel('A button').selectOption('')
  await asked('pad.bind', { button: 'a', skill: '' })
  const binding = card('Gamepad').getByLabel('A button')
  await binding.locator('option[value=" default"]').waitFor({ state: 'attached' })
  await binding.selectOption('sit_toggle')
  await asked('pad.bind', { button: 'a', skill: 'sit_toggle' })
  await binding.selectOption(' default')
  await asked('pad.bind', { button: 'a' })
  await page.waitForFunction(
    () => document.querySelector('select[aria-label="A button"]')?.value === 'roulade',
  )
  await open('Name and looks')
  await card('Name and looks').getByLabel('Shell').selectOption('sky')
  await asked('system.setLooks', { colour: 'sky', pattern: 'wave' })
  await card('Name and looks').getByLabel('Name on the robot').fill('Sky')
  await press('Name and looks', 'Rename')
  await asked('system.setName', { name: 'Sky' })
  await open('Account and privacy')
  yes()
  await press('Account and privacy', 'Change account')
  await card('Account and privacy').getByText('ABCD-1234').waitFor()
  await card('Account and privacy').getByRole('switch').click()
  await asked('telemetry.set', { enabled: false })
  await open('Software updates')
  await press('Software updates', 'Check for updates')
  await card('Software updates').getByText('1.5.0 is ready').waitFor()
  await press('Software updates', 'Details of update 7')
  await card('Software updates').locator('.log:has-text("Now runs 1.4.0")').waitFor()
  await save('care-software-open')
  await open('Operating system')
  yes()
  await press('Operating system', 'Update')
  await asked('os.apply', { build: '20261201120000', interrupt_sessions: false })
  yes()
  await press('Operating system', 'Use the other copy')
  await asked('os.switch', { interrupt_sessions: false })
  await open('Services and logs')
  await press('Services and logs', 'Log of Movement')
  await card('Services and logs').locator('.log:has-text("<b>policy loaded</b>")').waitFor()
  await save('care-logs')
  await click('Close')

  await service.bluetooth(true)
  await click('Care for Test fixture')
  await open('Photos')
  await press('Photos', 'Show photos')
  await press('Photos', 'Show')
  await page.waitForFunction(() => document.querySelector('.shot')?.naturalWidth === 480)
  await save('care-photo')
  await checkA11y('care photo')
  yes()
  await press('Photos', 'Delete')
  await card('Photos').getByText('There are no photos on the robot.').waitFor()
  await open('Tags')
  await press('Tags', 'Write tag')
  await card('Tags').getByText('The tag is ready').waitFor()
  await press('Tags', 'Read tag')
  await card('Tags').getByText('04:a1:22').waitFor()
  await open('Wi-Fi')
  await press('Wi-Fi', 'Find networks')
  await press('Wi-Fi', 'Choose Garden')
  assert.equal(
    await card('Wi-Fi').getByLabel('Wi-Fi password').count(),
    0,
    'An open network has no password',
  )
  await press('Wi-Fi', 'Choose Pond')
  await card('Wi-Fi').getByLabel('Wi-Fi password').fill('quack quack')
  await save('care-join')
  await checkA11y('care join')
  yes()
  await press('Wi-Fi', 'Join network')
  await asked('net.connect', { ssid: 'Pond', psk: 'quack quack' })
  await open('Lifetime')
  await card('Lifetime').getByLabel('New diary note').fill('Waxed the wheels')
  await press('Lifetime', 'Add note')
  await asked('robot.vetbookNote', { text: 'Waxed the wheels' })
  yes()
  await press('Lifetime', 'Publish a card')
  await card('Lifetime').getByRole('link', { name: 'Open the card' }).waitFor()
  await asked('vetbook.share', { listed: false })
  await open('Gamepad')
  await press('Gamepad', 'Pair a gamepad')
  await card('Gamepad').getByText('Paired Xbox Wireless Controller').waitFor()
  await open('Software updates')
  await press('Software updates', 'Check for updates')
  yes()
  await press('Software updates', 'Verify only')
  await card('Software updates')
    .getByText(/Verification passed for 1.5.0/)
    .waitFor()
  await service.asked()
  yes()
  await press('Software updates', 'Update to 1.5.0')
  await asked('update.apply', {
    component: 'daemon',
    target: { exact: '1.5.0' },
    options: { dry_run: false, interrupt_sessions: true, from_dir: null },
  })
  await card('Software updates')
    .getByText(/Update rolled back to 1.4.0/)
    .waitFor()
  await card('Software updates')
    .getByText(/Checking 10%/)
    .waitFor()
  assert.equal(await page.getByText('Updated to 1.5.0').count(), 0)
  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  await save('care-phone')
  await checkA11y('care phone')
  await click('Close')
}

async function chat({ page, service, click, button, save, checkA11y, narrow }) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await page.locator('.video[width="480"]').waitFor()
  await page.locator('button[aria-label="Include current camera frame"]:enabled').waitFor()
  await click('Include current camera frame')
  await page.locator('.composer textarea').fill('What do you see?')
  await click('Send')
  await page.locator('.markdown td:has-text("Gold")').waitFor()
  await page.locator('.tool img').first().waitFor()
  await page.waitForFunction(
    () =>
      document.querySelectorAll('.chat-frame button img').length === 3 &&
      Array.from(document.querySelectorAll('.chat-frame button img')).every(
        img => img.naturalWidth === 480,
      ),
  )
  assert.equal(
    await page.locator('.markdown script, .markdown img, .markdown a[href^="javascript:"]').count(),
    0,
  )
  assert.equal(await page.locator('.markdown a[rel="noopener noreferrer"]').count(), 2)
  assert.equal(await page.locator('.tool-preview').innerText(), 'One fresh frame')
  await page.locator('.tool summary').click()
  await page.locator('.tool-body .markdown strong:has-text("One")').waitFor()
  await page.locator('.markdown td br').waitFor({ state: 'attached' })
  assert((await page.locator('.markdown table').innerText()).includes('Clear & bright'))
  await page.locator('.tool pre:has-text("[image]")').waitFor()
  await click('Enlarge Duck · now')
  await page.locator('dialog.lightbox[open] img').waitFor()
  await page.keyboard.press('Escape')
  await page.locator('.thread').waitFor()
  await click('Close conversation')
  await page.reload()
  await click('Show chat')
  await page.locator('.tool img').first().waitFor()
  await page.locator('.markdown pre code').waitFor()
  await page.locator('.messages').evaluate(el => (el.scrollTop = 0))
  await button('Jump to latest message').waitFor()
  await save('chat-pictures')
  await checkA11y('chat')
  await click('Jump to latest message')
  await button('Jump to latest message').waitFor({ state: 'hidden' })
  assert(
    await page.locator('.messages').evaluate(el => el.scrollHeight - el.clientHeight - el.scrollTop < 3),
  )
  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('.messages').evaluate(el => (el.scrollTop = el.scrollHeight))
  await save('chat-markdown')
  await checkA11y('chat phone')
  assert(await page.locator('.table-scroll').evaluate(el => el.scrollWidth <= el.clientWidth))
  await page.locator('.wide .cell-label').first().waitFor()
  const composer = page.locator('.composer textarea')
  await composer.fill('## Rehearsal')
  await composer.press('Shift+Enter')
  await composer.press('Shift+Enter')
  await composer.pressSequentially('**Who jumped?**')
  await page.evaluate(() => {
    const request = window.fetch
    window.fetch = async (path, options) => {
      const response = await request(path, options)
      if (path !== '/api/chat/stream') return response
      window.fetch = request
      const [first, ...rest] = (await response.text()).split('\n')
      const encoder = new TextEncoder()
      return new Response(
        new ReadableStream({
          start(controller) {
            controller.enqueue(encoder.encode(first + '\n'))
            window.finishReply = () => {
              controller.enqueue(encoder.encode(rest.join('\n')))
              controller.close()
            }
          },
        }),
      )
    }
  })
  await composer.press('Enter')
  await page.getByText('All four ducks learned Happy Hop', { exact: true }).waitFor()
  assert.equal(
    await page.locator('.bubble.reply strong').last().innerText(),
    'All four ducks learned Happy Hop',
  )
  await page.evaluate(() => window.finishReply())
  await page.getByText('They can now hop whenever you ask!', { exact: false }).waitFor()
  async function checkHop() {
    const reply = page.locator('.bubble.reply').filter({ hasText: 'Happy Hop' })
    await reply.locator('p strong').waitFor()
    assert.equal(
      await reply.locator('p strong').innerText(),
      'All four ducks learned Happy Hop and completed a synchronized jump in simulation!',
    )
    assert.deepEqual(await reply.locator('ul li').allTextContents(), [
      '🤍 Cream — ✅',
      '🩵 Sky — ✅',
      '💜 Lavender — ✅',
      '🩶 Graphite — ✅',
    ])
    assert.equal(await reply.locator('p').count(), 3)
    assert(!(await reply.innerText()).includes('**'))
    await page.locator('.bubble.user h2:has-text("Rehearsal")').waitFor()
    await page.locator('.bubble.user strong:has-text("Who jumped?")').waitFor()
  }
  await checkHop()
  await page.reload()
  await click('Show chat')
  await checkHop()
  await save('chat-hop')
}

async function gallery({ page, click, save, checkA11y, narrow, service }) {
  await click('Teach')
  await page.getByLabel('Search moves').waitFor({ state: 'hidden' })
  await click('Find moves')
  await page.getByText(/1–12 of/).waitFor()
  const before = service.drives()
  const hop = 'friend/microduck-tiny-hop'
  const search = page.getByLabel('Search gallery')
  const bookmark = id => click('Save ' + id)
  await bookmark(hop)
  await bookmark('friend/microduck-strut')
  await save('move-grid')
  await click('Next')
  await page.getByText(/13–24 of/).waitFor()
  await click('Official')
  await click('Gallery')
  await page.getByText(/13–24 of/).waitFor()
  await click('Previous')
  const inspect = page
    .locator('.move-card')
    .nth(7)
    .getByRole('button', { name: /^Inspect / })
  await inspect.focus()
  const pager = await page.locator('.catalog-count').boundingBox()
  const modal = await page.locator('.dialog-body').boundingBox()
  assert.ok(pager.y >= modal.y)
  const scroll = () => page.locator('.dialog-body').evaluate(el => el.scrollTop)
  const position = await scroll()
  assert.ok(position > 0)
  await inspect.click()
  await click('← Back to gallery')
  assert.ok(await inspect.evaluate(el => document.activeElement === el))
  assert.ok(Math.abs((await scroll()) - position) < 2)
  await click('Close')
  await click('Find moves')
  await page.getByText('Saved · 2').click()
  await page.getByText('1–2 of 2').waitFor()
  await page.setViewportSize({ width: 390, height: 844 })
  await save('moves-phone')
  await click('Filters')
  await page.getByLabel('Hardware').selectOption('stock')
  await page.setViewportSize({ width: 320, height: 670 })
  assert.ok(await page.locator('.dialog-body').evaluate(el => el.scrollWidth <= el.clientWidth))
  await page.setViewportSize({ width: 1440, height: 900 })
  await bookmark('friend/microduck-strut')
  await bookmark(hop)
  await page.getByText(/Use the bookmark/).waitFor()
  await click('Clear filters')
  await search.pressSequentially('wasd')
  await page.getByText('No matches').waitFor()
  await click('Clear filters')
  await search.fill('friend/tiny_hop')
  await page.getByText('1–1 of 1').waitFor()
  await click('Official')
  await click('Gallery')
  assert.equal(await search.inputValue(), 'friend/tiny_hop')
  await click('Clear filters')
  assert.equal(service.drives(), before)
  await page.getByText(/With video/).click()
  await page.getByText('1–1 of 1').waitFor()
  await save('gallery')
  // Videos load by themselves once in view. This one points at a host the test browser cannot reach.
  await page.getByText('Video unavailable here.').waitFor()
  await page.getByText(/With video/).click()
  await checkA11y('policy gallery')
  await page.getByLabel('Search gallery').fill('tiny-hop')
  await click('Inspect friend/microduck-tiny-hop')
  await page.getByRole('article', { name: 'Tiny hop by friend' }).waitFor()
  await page
    .getByRole('article', { name: 'Tiny hop by friend' })
    .getByText('Video unavailable here.')
    .waitFor()
  await click('Simulate Tiny hop by friend')
  await page.locator('.rehearsal canvas.model').waitFor()
  await page.locator('.rehearsal .viewer-status').waitFor({ state: 'hidden' })
  await page.getByLabel('Replay position').focus()
  await page.keyboard.press('End')
  await page.getByRole('button', { name: 'Play replay' }).waitFor()
  await save('rehearsal')
  await checkA11y('simulation preview')
  await narrow()
  await click('End replay')
  await click('← Back to gallery')
  assert.equal(await page.getByLabel('Search gallery').inputValue(), 'tiny-hop')
  await click('Official')
  await page.getByText('Only for roller mode').waitFor()
  await click('Hub search')
  await page.getByLabel('Search moves').fill('friend/microduck-tiny-hop')
  await page.getByRole('article', { name: 'Tiny hop by friend' }).waitFor()
  await click('Close')
}

async function dataset({ page, click, save, until, checkA11y, narrow, service }) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await click('Drive')
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await page.locator('button[aria-label="Forward"]').hover()
  await page.mouse.down()
  await until(s => s.collecting && s.move.applied[0] > 0, 'Drive starts a run')
  await wait(350)
  await page.mouse.up()
  await click('Runs')
  await page.getByText('Capture settings').click()
  await page.getByText('Record runs automatically').waitFor()
  await page.locator('.run-item').first().waitFor()
  await page.getByText('Sync to Hugging Face').click()
  await page.getByLabel('Dataset repository').fill('my-org/data')
  await page.getByLabel('Write token').fill('hf_testonly')
  await page.getByLabel('Create a private dataset').check()
  await click('Sync 1 run')
  await page.getByText(/1 \/ 1 verified · 1 updated/).waitFor()
  assert.equal(await page.getByPlaceholder('hf_…').inputValue(), '')
  await save('runs')
  await checkA11y('Dataset list')
  await page.locator('.run-item').first().click()
  await page.locator('.rehearsal canvas.model').waitFor()
  await page.getByText('Sync to Hugging Face').click()
  assert.equal(await page.getByLabel('Dataset repository').inputValue(), 'my-org/data')
  await page.getByLabel('Write token').fill('hf_testonly')
  await click('Sync 1 run')
  await page.getByText(/1 \/ 1 verified · 0 updated/).waitFor()
  await page.getByText('Sync to Hugging Face').click()
  const drives = service.drives()
  await page.locator('.review-playback summary').click()
  const command = page.locator('.run-events button').first()
  await command.click()
  await page.getByRole('button', { name: 'Play replay' }).waitFor()
  // The replay moves to the command after it renders, so wait for the slider rather than read it once.
  const chosen = parseFloat(await command.innerText())
  await page.waitForFunction(
    t => Math.abs(Number(document.querySelector('[aria-label="Replay position"]')?.value) - t) < 0.01,
    chosen,
  )
  await page.locator('.review-playback summary').click()
  await page.getByLabel('Task', { exact: true }).fill('Walk forward')
  await page.getByLabel('Outcome', { exact: true }).selectOption('success')
  await page.getByLabel('Review notes').fill('Straight path')
  for (const dismiss of [
    () => page.keyboard.press('Escape'),
    () => click('← All runs'),
    () => click('End replay'),
    () => click('Close'),
  ]) {
    let question
    page.once('dialog', async dialog => {
      question = dialog.message()
      await dialog.dismiss()
    })
    await dismiss()
    await page.locator('dialog[open] .run-review').waitFor()
    assert.equal(question, 'Discard your unsaved review?')
    assert.equal(await page.getByLabel('Review notes').inputValue(), 'Straight path')
  }
  assert.equal(await page.getByRole('link', { name: 'Export ZIP' }).count(), 0)
  assert.equal(service.drives(), drives)
  await save('dataset-review')
  await checkA11y('Run review')
  await narrow()
  await click('Save review')
  await page.getByText('Walk forward', { exact: true }).waitFor()
  await click('Close')
  await page.locator('button[aria-label="Forward"]:enabled').hover()
  await page.mouse.down()
  await until(s => s.collecting && s.move.applied[0] > 0, 'Start a second run')
  await wait(350)
  await page.mouse.up()
  await click('Runs')
  await page.locator('.run-item').nth(1).waitFor()
  await page.locator('.run-item').first().click()
  await page.getByText('Run 1 of 2 on this page').waitFor()
  await page.getByLabel('Task', { exact: true }).fill('Short stride')
  await page.getByLabel('Outcome', { exact: true }).selectOption('partial')
  await page.getByLabel('Review notes').fill('Try a longer step')
  await page.locator('.rehearsal .viewer-status').waitFor({ state: 'hidden' })
  await save('dataset-batch')
  await click('Save & next')
  await page.getByText('Previous review saved · Run 2 of 2 on this page').waitFor()
  assert.equal(await page.getByLabel('Review notes').inputValue(), 'Straight path')
  assert.equal(await page.getByLabel('Outcome', { exact: true }).inputValue(), 'success')
  assert.equal(await page.getByRole('button', { name: 'Save & next' }).count(), 0)
  await click('← All runs')
  await page.getByText('Short stride', { exact: true }).waitFor()
  await page.getByLabel('Filter by outcome').selectOption('success')
  await page.getByText('Short stride', { exact: true }).waitFor({ state: 'hidden' })
  await page.getByText('Export filtered · ZIP').waitFor()
  await page.locator('.run-item').first().click()
  assert.equal(await page.getByLabel('Review notes').inputValue(), 'Straight path')
  page.once('dialog', dialog => dialog.accept())
  await click('Delete run')
  await page.getByText('No matching runs.').waitFor()
  await click('Clear filters')
  await page.getByText('Short stride', { exact: true }).click()
  assert.equal(await page.getByLabel('Review notes').inputValue(), 'Try a longer step')
  await click('Close')
}

async function suggestions({ page, service, button, click, find, save, checkA11y, narrow, browser }) {
  const chip = (label, say = label) => ({ label, say })
  const row = page.locator('.prompt-row')
  const labels = async (where = row) => (await where.getByRole('button').allTextContents()).join(' | ')
  const becomes = async (text, where = row) => {
    const end = Date.now() + 7000
    while ((await labels(where)) !== text && Date.now() < end) await wait(35)
    assert.equal(await labels(where), text)
  }
  const own = 'Battery? | Look left, then chirp | Find moves hop'
  await becomes(own)
  assert.equal(await button('Clear suggestions').count(), 0, 'Nothing to clear yet')

  // Every open screen gets what an agent suggests, as plain text.
  const other = await browser.newPage({ viewport: { width: 390, height: 844 } })
  await service.attach(other)
  await other.goto(service.origin)
  const home = chip('Go home', 'Walk back to your charger and rest there')
  await service.suggest('duck', [home, chip('Battery?'), chip('<b>Wave</b>')])
  await becomes('Go home | Battery? | <b>Wave</b>')
  await becomes('Go home | Battery? | <b>Wave</b>', other.locator('.prompt-row'))
  assert.match(await button('Go home').getAttribute('title'), /Walk back to your charger/)
  await find('dark theme')
  await save('suggestions-dark')
  await checkA11y('suggestions in the dark')
  await find('light theme')
  await save('suggestions')
  await checkA11y('suggestions')
  await page.reload()
  await becomes('Go home | Battery? | <b>Wave</b>')

  // They stay while somebody is about to take one.
  await button('Battery?').hover()
  await service.suggest('duck', [home, chip('Look around')])
  await wait(700)
  assert.equal(await labels(), 'Go home | Battery? | <b>Wave</b>', 'Never under a pointer')
  await page.mouse.move(5, 5)
  await becomes('Go home | Look around')

  // The person sees the full words as they are sent, and the chip is used up.
  await wait(450)
  await click('Go home')
  await page.locator('.bubble.user', { hasText: home.say }).waitFor()
  await becomes('Look around')
  await becomes('Look around', other.locator('.prompt-row'))
  await page.locator('.bubble.reply').first().waitFor()

  // By keyboard, which goes on in the text field.
  await service.suggest('duck', [chip('Battery?'), chip('Look around')])
  await page.mouse.move(5, 5)
  await becomes('Battery? | Look around')
  await wait(450)
  await button('Battery?').focus()
  await page.keyboard.press('Tab')
  assert(await button('Look around').evaluate(e => e === document.activeElement))
  await page.keyboard.press('Shift+Tab')
  await service.suggest('duck', [chip('Something else')])
  await wait(700)
  await page.keyboard.press('Enter')
  await page.locator('.bubble.user', { hasText: 'Battery?' }).waitFor()
  await page.locator('.bubble.reply:has-text("86%")').waitFor()
  assert(await page.getByLabel('Ask Duck').evaluate(e => e === document.activeElement))
  await becomes('Something else')

  // On a phone the row scrolls, a long one is visibly cut, and nothing is covered.
  const long = 'Tell me about everything that you have seen in the kitchen'
  await service.suggest('duck', [chip(long), chip('Take a photo'), chip('Come back here'), chip('Rest')])
  await becomes([long, 'Take a photo', 'Come back here', 'Rest'].join(' | '))
  for (const [name, open] of [
    ['suggestions-phone', false],
    ['suggestions-phone-chat', true],
  ]) {
    await page.setViewportSize({ width: 390, height: 844 })
    await page.keyboard.press('Escape')
    if (open) await click('Show chat')
    await save(name)
    const box = async selector => page.locator(selector).last().boundingBox()
    const [prompts, composer] = [await box('.prompts'), await box('.composer')]
    assert(prompts.y + prompts.height <= composer.y, 'Above the text field')
    assert(prompts.x >= 0 && prompts.x + prompts.width <= 390)
    if (open) {
      const messages = await box('.messages')
      assert(messages.y + messages.height <= prompts.y, 'Below the conversation')
    }
    const words = button(long).locator('span')
    assert(await words.evaluate(e => e.scrollWidth > e.clientWidth), 'Cut with an ellipsis')
    assert(await row.evaluate(e => e.scrollWidth > e.clientWidth))
    await button('Rest').scrollIntoViewIfNeeded()
    assert((await button('Rest').boundingBox()).x < 390)
    await checkA11y(name)
  }
  await narrow()

  await wait(700)
  await click('Clear suggestions')
  await becomes(own)
  await becomes(own, other.locator('.prompt-row'))
  await other.close()

  // With several ducks the flock has its own, unless only one of them is meant.
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.evaluate(() =>
    fetch('/api/ducks', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: 'Sky', color: 'sky' }),
    }),
  )
  await service.suggest('', [chip('Say hello, all of you')])
  await service.suggest('sky', [chip('Sky, look up')])
  await becomes('Say hello, all of you')
  await click('Hide chat')
  const duck = page.locator('.card-row').getByRole('checkbox', { name: 'Duck' })
  await duck.click()
  await becomes('Sky, look up')
  await duck.click()
  await becomes('Say hello, all of you')
  await click('Sky')
  await becomes('Sky, look up')
}

async function setupLive(page, service, click) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await click('Settings')
  await page.getByRole('combobox', { name: 'Provider', exact: true }).selectOption('openai')
  await page.getByLabel('API key', { exact: true }).fill('test-fixture-key')
  await page.getByRole('textbox', { name: 'Model', exact: true }).fill('gpt-6.3-astra')
  await page.getByRole('combobox', { name: 'Reasoning effort' }).waitFor()
  await page.getByLabel('Processing speed').selectOption('fast')
  await click('Save settings')
}

async function independent({ page, service, click, save, checkA11y, narrow }) {
  await setupLive(page, service, click)
  await page.evaluate(() =>
    fetch('/api/ducks', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: 'Sky', color: 'sky' }),
    }),
  )
  await click('Agents')
  await page.locator('.agent-card summary b', { hasText: 'Thinker' }).click()
  const tab = name => page.locator('.thinker-ducks button').filter({ hasText: name })
  const settings = () => page.evaluate(async () => (await (await fetch('/api/agents')).json()).thinkers)
  const view = page.getByRole('region', { name: 'Live interaction' })
  for (const name of ['Duck', 'Sky']) {
    await tab(name).click()
    await page.getByRole('switch', { name: 'May gesture', checked: false }).click()
    await click('Start live interaction')
    await view.getByText('Watching and listening').waitFor()
  }
  const active = await settings()
  assert.equal(active.duck.live, 'duck')
  assert.equal(active.sky.live, 'sky')
  await tab('Duck').click()
  await view.getByText(/Turn [0-9]+ · 16 frames/).waitFor()
  await save('two-thinkers')
  await checkA11y('Two Thinkers')
  await tab('Sky').click()
  await view.getByText(/Turn [0-9]+ · 16 frames/).waitFor()
  await click('Open shared chat')
  await page.getByLabel('Live duck').selectOption('duck')
  await narrow()
  await click('End session')
  await page.getByText('Sky · Live', { exact: true }).waitFor()
  await page.waitForFunction(async () => !(await (await fetch('/api/agents')).json()).thinkers.duck.live)
  assert.equal((await settings()).sky.live, 'sky')
  assert(
    await page
      .locator('.live-bar video')
      .evaluate(v => v.srcObject.getTracks().every(t => t.readyState === 'live')),
  )
  await click('End session')
  await page.locator('.live-bar').waitFor({ state: 'hidden' })
  assert(await page.locator('video[hidden]').evaluateAll(videos => videos.every(v => !v.srcObject)))
}

async function live({ page, service, click, save, checkA11y, until }) {
  await setupLive(page, service, click)
  await click('Agents')
  await page.locator('.agent-card summary b', { hasText: 'Thinker' }).click()
  const start = page.getByRole('button', { name: 'Start live interaction' })
  assert(await start.isDisabled())
  await page.getByRole('switch', { name: 'May gesture' }).click()
  assert.equal(await page.getByLabel('Turn interval').inputValue(), '4')
  assert.equal(await page.getByLabel('Think every').inputValue(), '0')
  await page.evaluate(() => {
    const encode = HTMLCanvasElement.prototype.toDataURL
    HTMLCanvasElement.prototype.toDataURL = function (type, quality) {
      if (type !== 'image/jpeg') return encode.call(this, type, quality)
      HTMLCanvasElement.prototype.toDataURL = encode
      return 'data:image/jpeg;base64,' + btoa('\0'.repeat(300 * 1024))
    }
  })
  await click('Start live interaction')
  await page.getByText('Watching and listening').waitFor()
  const interaction = page.getByRole('region', { name: 'Live interaction' })
  await interaction.getByText('Hi there!').waitFor()
  await until(state => state.control.effect === 'curious', 'Expected a real simulated expression')
  await save('live')
  await checkA11y('live')
  await page.setViewportSize({ width: 390, height: 844 })
  await interaction.getByText('Hello again!').waitFor()
  await page.getByText('Turn 2 · 16 frames + audio', { exact: false }).waitFor()
  await save('live-phone')
  await checkA11y('live phone')
  assert(await page.locator('.interaction').evaluate(e => e.scrollWidth <= e.clientWidth))
  await click('Open shared chat')
  const conversation = page.getByRole('log', { name: 'Conversation' })
  await conversation.getByText('Hello again!').waitFor()
  await conversation.locator('.message-row.telegram').getByText('Can Duck say hello?').waitFor()
  await conversation.locator('.message-row.voice').getByText('I see a wave.').waitFor()
  await until(s => !s.control.effect, 'Wait for the last motion before requesting a sound')
  await click('Voice call')
  await page.getByPlaceholder('Listening…').waitFor()
  await conversation.locator('.message-row.voice').getByText('Can you chirp for me?').waitFor()
  await save('shared-phone')
  await checkA11y('live shared phone')
  await page.setViewportSize({ width: 1440, height: 900 })
  await conversation.getByText('A nod for you.').first().waitFor()
  assert.equal(await conversation.getByText('Hi there!').count(), 1)
  await save('shared')
  assert(
    await conversation.evaluate(el => el.scrollHeight - el.scrollTop - el.clientHeight < 4),
    'Keep the latest reaction visible after a resize',
  )
  await checkA11y('live shared chat')
  await click('End voice call')
  await page.getByRole('button', { name: 'Voice call', exact: true }).waitFor()
  assert(
    await page
      .locator('.live-bar video')
      .evaluate(v => v.srcObject.getTracks().every(t => t.readyState === 'live')),
  )
  await click('Stop duck')
  await until(state => state.control.paused, 'Stop did not pause the duck')
  await page.locator('.live-bar').waitFor({ state: 'hidden' })
  assert(await page.locator('video[hidden]').evaluate(v => v.srcObject === null))
  await page.reload()
  await click('Show chat')
  await conversation.getByText('Hello again!').waitFor()
}

const suite = process.env.DUCK_SUITE
if (!suite || suite === 'independent') await run('independent', independent)
if (!suite || suite === 'live') await run('live', live)
if (!suite || suite === 'dataset') await run('dataset', dataset)
if (!suite || suite === 'gallery') await run('gallery', gallery)
if (!suite || suite === 'chat') await run('chat', chat)
if (!suite || suite === 'lab') await run('lab', lab)
if (!suite || suite === 'owner') await run('owner', owner)
if (!suite || suite === 'voice') await run('voice', voice)
if (!suite || suite === 'flock') await run('flock', flock)
if (!suite || suite === 'care') await run('care', care)
if (!suite || suite === 'memory') await run('memory', memory)
if (!suite || suite === 'keys') await run('keys', keys)
if (!suite || suite === 'features') await run('features', features)
if (!suite || suite === 'places') await run('places', places)
if (!suite || suite === 'navigation') await run('navigation', navigation)
if (!suite || suite === 'suggestions') await run('suggestions', suggestions)
if (!suite || suite === 'games') await run('games', games)
if (!suite || suite === 'monitor') await run('monitor', monitor)
if (!suite || suite === 'preview') await run('preview', preview)
