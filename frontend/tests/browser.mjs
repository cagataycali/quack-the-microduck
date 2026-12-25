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

/** Waits until everything that slides into its place is there. */
const still = page =>
  page.evaluate(() =>
    Promise.allSettled(
      document
        .getAnimations()
        .filter(a => a.effect.getComputedTiming().endTime !== Infinity)
        .map(a => a.finished),
    ),
  )

/** Not the first visit, so nothing is offered. */
const known = page => page.addInitScript(() => localStorage.setItem('duck-welcomed', 'yes'))

/** A slow connection: keeps the answers to one request in the page back until they are let go. */
const slow = async (page, request) => {
  await page.evaluate(request => {
    const { fetch } = window
    window.late = []
    window.catchUp = () => {
      window.fetch = fetch
      for (const go of window.late) go()
    }
    window.fetch = async (url, init) => {
      const answer = await fetch(url, init)
      if (`${init?.method ?? 'GET'} ${url}` === request) await new Promise(go => window.late.push(go))
      return answer
    }
  }, request)
  return {
    waiting: () => page.waitForFunction(() => window.late.length),
    end: () => page.evaluate(() => window.catchUp()),
  }
}

const reachable = async locator => {
  await still(locator.page())
  return locator.evaluate(node => {
    const { x, y, width, height } = node.getBoundingClientRect()
    return node.contains(document.elementFromPoint(x + width / 2, y + height / 2))
  })
}

let ran = false
/** What kind of duck to add. */
const simulated = page => page.locator('.sheet .row', { hasText: 'A simulated duck' }).click()

async function run(name, test) {
  ran = true
  const browser = await chromium.launch({ args })
  const page = await browser.newPage({
    viewport: { width: 1440, height: 900 },
    deviceScaleFactor: 1,
    bypassCSP: ['voice', 'live', 'independent'].includes(name),
    ...(name === 'stick' && { viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true }),
  })
  page.setDefaultTimeout(20000 * patience)
  if (name !== 'welcome') await known(page)
  const errors = []
  const violations = []
  page.on('pageerror', e => {
    console.error(e)
    errors.push(e)
  })
  const service = await bridge(page, name)
  const button = label => page.getByRole('button', { name: label, exact: true })
  // On a slow computer something could still slide away under the pointer, between its going down and up.
  const click = async label => {
    await still(page)
    await button(label).click()
  }
  const starts = label => new RegExp('^' + label.replace(/[^\w ]/g, '\\$&') + '\\b')
  const openMenu = () => page.getByRole('button', { name: /^Menu/ }).click()
  /** Opens something from the menu, by its name there. */
  const menu = async label => {
    await openMenu()
    await page.getByRole('option', { name: starts(label) }).click()
  }
  const find = async text => {
    await openMenu()
    await page.getByRole('combobox', { name: 'Search dashboard' }).fill(text)
    await page.keyboard.press('Enter')
  }
  // Inside a dialog: opens what a line of its list is about, goes back, and says yes to a question.
  const row = name =>
    page
      .locator('.sheet .row')
      .filter({ has: page.locator('b').getByText(name, { exact: true }) })
      .click()
  const back = () => click('Back')
  const agree = label =>
    page.getByRole('alertdialog').getByRole('button', { name: label, exact: true }).click()
  /** Presses something in the panel that the duck's name opens. */
  const about = async label => {
    const open = page.locator('#to-Duck')
    if ((await open.getAttribute('aria-expanded')) !== 'true') await open.click()
    if (!label) return
    const panel = page.getByRole('complementary', { name: /^About / })
    if (label === 'Details') {
      if (!(await panel.locator('details.details[open]').count()))
        await panel.locator('.details > summary').click()
    } else await panel.getByRole('button', { name: starts(label) }).click()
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
    // The frame is cut at the edge of the screen and never scrolls, so what does not fit would be gone.
    await still(page)
    const cut = await page.evaluate(() =>
      [...document.querySelectorAll('.top button, .places button, .composer, .panel-head button')]
        .filter(el => el.getClientRects().length)
        .filter(el => {
          const { left, right } = el.getBoundingClientRect()
          return left < 0 || right > window.innerWidth
        })
        .map(el => el.ariaLabel || el.textContent),
    )
    assert.deepEqual(cut, [], 'Cut off at 320 px in ' + name)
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
  /** Every Stop begins a new epoch, also where nothing moved. Afterwards anybody can go on at once. */
  async function halts(act, note, ducks = [undefined]) {
    const epochs = await Promise.all(ducks.map(async duck => (await service.state(duck)).control.epoch))
    await act()
    for (const [i, duck] of ducks.entries())
      await until(
        ({ games, control: c }) => c.epoch > epochs[i] && !c.driving && !c.combo && !games.length,
        note + ' ' + (duck ?? ''),
        duck,
      )
  }
  try {
    await page.goto(service.start)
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
    await test({
      page,
      service,
      button,
      click,
      row,
      back,
      agree,
      find,
      menu,
      about,
      openMenu,
      save,
      checkA11y,
      until,
      halts,
      narrow,
      browser,
      errors,
    })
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

async function owner({
  page,
  service,
  button,
  click,
  menu,
  about,
  row,
  back,
  agree,
  save,
  checkA11y,
  narrow,
}) {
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
  await page.locator('#to-Duck:has-text("Ready")').waitFor()
  await button('Zoom in').waitFor()
  const [cookie] = await page.context().cookies(service.origin)
  assert(
    cookie.name.startsWith('__Host-') && cookie.secure && cookie.httpOnly && cookie.sameSite === 'Strict',
  )
  await save('owner')
  await narrow()
  await agents({ page, service, button, click, save, checkA11y, row, back, agree })
  await menu('Settings')
  await row('Passkeys')
  await page.getByLabel('Name of this device').fill('Test key')
  await click('Add a passkey')
  await page.getByText('Test key', { exact: true }).waitFor()
  await save('passkeys')
  await checkA11y('passkeys')
  await back()
  await save('settings')
  await checkA11y('settings')
  // Going back puts the focus where one came from, so a keyboard does not start over.
  assert.match(await page.evaluate(() => document.activeElement.textContent), /^Passkeys/)
  await row('Phones')
  await page.getByLabel('Name of the phone').fill('Test phone')
  const pairing = page.waitForResponse(r => r.url().endsWith('/api/phones/pairing'))
  await click('Pair a phone')
  const code = new URL((await (await pairing).json()).link).searchParams.get('code')
  await page.getByRole('img', { name: 'Pairing QR code' }).waitFor()
  await save('pairing')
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
  const phone = page.locator('.access .item', { hasText: 'Test phone' })
  await phone.waitFor()
  assert.equal(await page.getByRole('img', { name: 'Pairing QR code' }).count(), 0)
  // The phones that are known already are no new ones, also when their list comes late.
  await back()
  const list = await slow(page, 'GET /api/phones')
  await row('Phones')
  await list.waiting()
  await click('Pair a phone')
  await page.waitForTimeout(300)
  await list.end()
  await page.getByRole('img', { name: 'Pairing QR code' }).waitFor()
  await page.waitForTimeout(2600)
  assert.equal(await page.getByRole('img', { name: 'Pairing QR code' }).count(), 1)
  await back()
  await row('Phones')
  await phone.getByRole('button', { name: 'Remove' }).click()
  assert(
    await reachable(page.getByRole('dialog').getByRole('button', { name: 'Stop', exact: true })),
    'Stop answers while a question is open',
  )
  await click('Cancel')
  await phone.getByRole('button', { name: 'Remove' }).click()
  await agree('Remove phone')
  await phone.waitFor({ state: 'detached' })
  await back()
  await row('Agent')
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
  // What was typed is still there after going back, and closing asks before it is lost.
  await back()
  await page.getByText('Not saved').waitFor()
  await page.keyboard.press('Escape')
  await page.getByText('Close without saving the changes to the agent?').waitFor()
  await click('Cancel')
  await row('Agent')
  assert.equal(await effort.inputValue(), 'high')
  await click('Save agent')
  await page.locator('.row', { hasText: 'Anthropic' }).waitFor()
  await click('Close')
  // Nothing can be chosen before the duck is here, because its answer would undo it.
  const ducks = await slow(page, 'GET /api/ducks')
  await about('Settings')
  await ducks.waiting()
  await page.getByText('Opening…').waitFor()
  assert.equal(await button('Sky').count(), 0)
  await ducks.end()
  await click('Sky')
  await click('Save duck')
  await page.getByText('Saved Duck').waitFor()
  await menu('Lock dashboard')
  await click('Sign in with passkey')
  await button('Zoom in').waitFor()
  await page.locator('#to-Duck:has-text("Ready")').waitFor()
  await about('Settings')
  await page.locator('button[aria-pressed="true"]:has-text("Sky")').waitFor()
  await click('Close')
  await menu('Settings')
  await row('Agent')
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
  await back()
  await row('Passkeys')
  await page.locator('.access').getByRole('button', { name: 'Remove' }).click()
  await agree('Remove passkey')
  await field.waitFor()
  assert.equal(await page.evaluate(async () => (await fetch('/api/state')).status), 401)
  await cdp.detach()
}

async function agents({ page, service, button, click, save, checkA11y, row, back, agree }) {
  const line = name =>
    page.locator('.sheet .row').filter({ has: page.locator('b').getByText(name, { exact: true }) })
  const sheet = page.locator('.sheet .page')
  const toggle = name => page.getByRole('switch', { name, exact: true })
  const allow = page.locator('.sheet .foot').getByRole('button', { name: 'Allow', exact: true })
  // What is missing stays on the screen, with the way to it. From there the way back leads to the talk again.
  await click('Speak')
  await page.getByText('Add an API key for OpenAI under Agents.').waitFor()
  await save('voice-without-key')
  await click('Set up voice')
  await page.getByLabel('OpenAI API key').waitFor()
  await back()
  await page.locator('dialog.sheet').waitFor({ state: 'detached' })
  await click('Connect a model')
  await page.getByRole('combobox', { name: 'Provider', exact: true }).waitFor()
  await back()
  await click('Agents')
  await line('Voice').getByText('Needs a key from OpenAI').waitFor()
  await line('Telegram').getByText('Needs a bot').waitFor()
  await line('Thinker').getByText('Needs a model first').waitFor()
  await line('Memory').getByText('Nothing yet').waitFor()
  await save('agents')
  await checkA11y('agents')

  await row('Memory')
  await page.getByText('keep each note until you delete it here').waitFor()
  await page.getByLabel('New note').fill('The charger is in the hall')
  await click('Add note')
  await button('Forget: The charger is in the hall').waitFor()
  await save('agents-memory')
  await back()

  await row('Telegram')
  await page.getByLabel('Bot token').fill('wrong')
  await click('Connect bot')
  await page.getByText('Paste the whole token from BotFather').waitFor()
  await page.getByLabel('Bot token').fill('123456789:' + 'AbCdEfGh_-'.repeat(4))
  await click('Connect bot')
  await toggle('@test_duck_bot').waitFor()
  await page.locator('button:has-text("Add yourself"):enabled').waitFor()
  await save('agents-telegram-nobody')

  // Who wrote without being allowed is offered by name and number.
  await service.telegram({ user: 9, text: 'Hello?' })
  await button('Allow Person9').waitFor()
  await back()
  await line('Telegram').getByText('Person9 wrote and waits for your yes').waitFor()
  await row('Telegram')
  await click('Allow Person9')
  await toggle('This is me').click()
  await page.getByRole('switch', { name: 'This is me', checked: false }).waitFor()
  await allow.click()
  await button('Remove Person9').waitFor()
  if (await sheet.getByText('(you)').count()) throw new Error('A friend is shown as the owner')
  await row('Add by user ID')
  await page.getByLabel('Telegram user ID').fill('@ada')
  await allow.click()
  if (!(await page.locator('input:invalid').count())) throw new Error('A @name passed for a number')
  await page.getByLabel('Telegram user ID').fill('123456789')
  await page.getByLabel('Name (optional)').fill('Ada')
  await save('agents-telegram-id')
  await checkA11y('telegram user ID')
  await allow.click()
  await sheet.locator('.item', { hasText: 'Ada (you)' }).getByText('123456789').waitFor()
  await save('agents-telegram')
  await checkA11y('telegram')
  await click('Remove Ada')
  await agree('Remove')
  await button('Remove Ada').waitFor({ state: 'detached' })
  await click('Remove Person9')
  await agree('Remove')
  await button('Remove Person9').waitFor({ state: 'detached' })

  await page.locator('button:has-text("Add yourself"):enabled').click()
  const link = await page.getByRole('link', { name: 'Open in Telegram' }).getAttribute('href')
  await page.getByRole('img', { name: 'QR code that opens the bot in Telegram' }).waitFor()
  await save('agents-telegram-link')
  await checkA11y('telegram link')
  await service.telegram({ user: 5, text: '/start ' + link.split('start=')[1] })
  await button('Remove Person5').waitFor()
  await back()
  await line('Telegram').getByText('can write to Duck').waitFor()
  await service.telegram({ user: 5, text: 'Remember that Ada visits on Friday' })
  await line('Memory').getByText('2 notes').waitFor()
  await row('Memory')
  await sheet.getByText('Only for Person5').waitFor()
  await button('Edit: Ada visits on Friday').click()
  await toggle('Only for Person5 on Telegram').click()
  await save('agents-memory-private')
  await checkA11y('private note')
  await click('Save note')
  await sheet.getByText('Only for Person5').waitFor({ state: 'detached' })
  await back()

  await row('Thinker')
  await page.getByText('Short commands cannot think.').waitFor()
  assert(await toggle('Think in the background').isDisabled())
  await page.getByLabel('Think every').selectOption('60')
  await page.getByText('About 24 turns a day').waitFor()
  await toggle('May message me on Telegram').click()
  await page.getByRole('switch', { name: 'May message me on Telegram', checked: true }).waitFor()
  await save('agents-thinker')
  await checkA11y('thinker')
  // A duck that stays still says so, and the way to change that is here.
  await toggle('May gesture').click()
  const on = page.getByRole('dialog').getByRole('button', { name: 'Switch motion on' })
  await service.real('duck', true)
  await on.click()
  await on.waitFor({ state: 'detached' })
  await service.real('duck', false)
  await click('Choose a model')
  await page.getByRole('combobox', { name: 'Provider', exact: true }).waitFor()
  await back()
  await row('Voice')
  await page.getByLabel('OpenAI API key').fill('test-fixture-key')
  await back()
  await page.getByText('Close without saving the voice?').waitFor()
  await click('Cancel')
  await page.getByRole('combobox', { name: 'Voice', exact: true }).selectOption('cedar')
  await click('Save voice')
  await page.getByText('Saved. The next call uses it.').waitFor()
  await save('agents-voice')
  await checkA11y('voice settings')
  await back()
  await line('Voice').getByText('Ready', { exact: true }).waitFor()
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
  // The greeting is readable at once, also where the sheet is lowest.
  await click('Talk')
  for (const [width, height] of [
    [320, 568],
    [390, 844],
    [844, 390],
    [1440, 900],
  ]) {
    await page.setViewportSize({ width, height })
    await page.getByRole('heading', { name: 'Hi, I’m Duck.' }).waitFor()
    await wait(300)
    const hidden = await page.locator('.messages').evaluate(e => e.scrollHeight - e.clientHeight)
    assert(hidden < 5, `The greeting is cut by ${hidden} px at ${width}x${height}`)
    await save('talk-' + width)
  }
  await checkA11y('greeting')
  const chirp = page.waitForRequest(r => r.url().includes('/api/sounds/chirp/')).catch(() => null)
  await click('Speak')
  const call = page.getByRole('region', { name: 'Voice call' })
  await call.getByText('Speaking', { exact: true }).waitFor()
  assert.ok(await chirp, 'A spoken request plays the chirp')
  await page.locator('.bubble.user:has-text("Can you chirp for me?")').waitFor()
  await page.locator('.bubble.reply:has-text("Sure, here it comes.")').waitFor()
  await call.getByText('Listening', { exact: true }).waitFor()
  await call.getByText('OpenAI hears this microphone.').waitFor()
  await save('voice')
  await checkA11y('voice')
  // Somebody who drives meanwhile still sees the call, and can end it there.
  await click('Drive')
  await call.getByText('Listening', { exact: true }).waitFor()
  // Also on a phone on its side, where the stick floats over the picture and Talk is hidden.
  const cdp = await page.context().newCDPSession(page)
  await cdp.send('Emulation.setTouchEmulationEnabled', { enabled: true })
  await page.setViewportSize({ width: 844, height: 390 })
  await page.locator('.over .stick').waitFor()
  await call.getByText('Listening', { exact: true }).waitFor()
  await button('End call').click({ trial: true })
  await save('voice-drive')
  await cdp.send('Emulation.setTouchEmulationEnabled', { enabled: false })
  await page.setViewportSize({ width: 1440, height: 900 })
  await click('Talk')
  await click('End call')
  await call.waitFor({ state: 'detached' })
  await button('Speak').waitFor()
  assert.equal(await page.locator('.bubble:has-text("Can you chirp for me?")').count(), 1)
  // A second press on Send must not start a call, which would cost money.
  await page.getByLabel('Ask Duck').fill('Chirp')
  await button('Send').dblclick()
  await page.locator('.bubble.reply:has-text("Finished chirp")').waitFor()
  await wait(300)
  assert.equal(await call.count(), 0)
  // The switch in the header does the same, from every place.
  await click('Drive')
  const heard = on =>
    page.locator('header').getByRole('switch', { name: 'Voice', exact: true, checked: on })
  await heard(false).click()
  await call.getByText('Listening', { exact: true }).waitFor()
  await save('voice-switch')
  await checkA11y('the switch of a call')
  await heard(true).click()
  await call.waitFor({ state: 'detached' })
  await heard(false).waitFor()
  await click('Close panel')
  await find('activity log')
  await page.getByLabel('Show', { exact: true }).selectOption('voice')
  await page.locator('.entry:has-text("Voice started with OpenAI")').first().waitFor()
  await click('Close')
}

async function places({ page, service, button, click, save, checkA11y, until, halts, narrow, about }) {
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
  // Where no button for it is in sight, an arrow scrolls and a letter does nothing.
  const rests = async where => {
    const before = await service.drives()
    for (const key of ['w', 'd', 'ArrowDown', 'ArrowLeft']) await page.keyboard.press(key, { delay: 120 })
    assert.equal(await service.drives(), before, 'No key drives while ' + where + ' is open')
    assert(!(await service.state()).control.driving)
  }
  await button('Zoom in').waitFor()
  assert.deepEqual(await main.getByRole('button').allInnerTexts(), names)
  await at()

  await click('Camera')
  for (const [place, section] of [
    ['Drive', 'Expressions'],
    ['Teach', 'What Duck can do'],
    ['Roam', 'Games'],
  ]) {
    await click(place)
    await at(place)
    await panel.getByRole('heading', { name: section, exact: true }).waitFor()
    assert.equal(await map.count(), place === 'Roam' ? 1 : 0)
    await (place === 'Drive' ? drives : rests)(place)
    await save('place-' + place.toLowerCase())
    await checkA11y(place)
  }
  // A double-click sends nobody anywhere: the second press is not for the button that has just come up there.
  await click('Roam')
  await click('Roam')
  await map.waitFor()
  const send = button('Send Duck here')
  const { x, y, width, height } = await map.boundingBox()
  await page.mouse.click(x + width / 2, y + height * 0.62)
  await send.waitFor()
  const to = await send.boundingBox()
  await click('Close')
  await send.waitFor({ state: 'detached' })
  const spot = [to.x + to.width / 2, to.y + to.height / 2]
  await page.waitForTimeout(600)
  await page.mouse.dblclick(...spot)
  await page.waitForTimeout(500)
  assert(!(await service.state()).control.combo, 'The second press of a double-click starts no trip')

  // Stop behind a dialog is dimmed but red, so it stops, and the dialog stays.
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: /^Wander/ }).click()
  const answer = page.getByRole('alertdialog').getByRole('button', { name: 'The floor is clear' })
  await Promise.race([answer.click(), until(s => s.games.includes('solo'), 'It wanders')]).catch(() => {})
  await until(s => s.games.includes('solo'), 'It wanders')
  await page.locator('#to-Duck').getByText('Wandering').waitFor()
  const red = await page.locator('header .stop').boundingBox()
  await page.getByRole('button', { name: /^Menu/ }).click()
  await page.getByRole('dialog').waitFor()
  await halts(
    () => page.mouse.click(red.x + red.width / 2, red.y + red.height / 2),
    'Stop behind a dialog stops at the first press',
  )
  assert(await page.getByRole('dialog').isVisible())
  await page.keyboard.press('Escape')
  await page.getByRole('dialog').waitFor({ state: 'hidden' })
  // A duck that sits gets up first, and Stop meanwhile means that it goes nowhere.
  const sits = async () => {
    await click('Drive')
    await click('Sit down')
    await until(s => s.seat && !s.control.effect, 'It sits')
    await click('Roam')
    await page.getByText(/sits now, and stands up first/).waitFor()
  }
  const wander = page.getByRole('button', { name: /^Wander/ })
  await sits()
  await wander.click()
  await until(s => s.control.effect === 'stand', 'It gets up')
  await click('Stop')
  await wait(1500)
  assert.deepEqual((await service.state()).games, [], 'Nothing starts after Stop')
  if ((await service.state()).seat === false) await sits()
  await wander.click()
  await until(s => s.seat === false && s.games.includes('solo'), 'It stands up and wanders')
  await halts(() => click('Stop'), 'Stop ends it')
  await click('Close panel')
  await click('Roam')

  await click('Roam')
  await at()
  assert(await panel.isHidden())
  assert.equal(await seen('Camera'), 'true', 'The view from before Roam comes back')
  await click('Roam')
  await map.waitFor()
  // Distances are another way to see with the camera, so there is a button for them.
  await click('Camera')
  await click('Depth')
  await page.keyboard.press('Escape')
  assert(await panel.isHidden())
  assert.equal(await seen('Depth'), 'true', 'A view chosen while roaming stays')
  assert.equal(await seen('Camera'), 'true')
  assert(await button('Roam').evaluate(el => el === document.activeElement))
  await click('Depth')
  assert.equal(await seen('Depth'), 'false', 'The same button goes back to the camera')
  await click('3D')

  await click('Teach')
  await click('Sounds')
  await click('Add Chirp')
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

  await about('Add a duck')
  await simulated(page)
  await page.getByLabel('Name', { exact: true }).fill('Sky')
  await click('Add duck')
  await page.locator('.duck-card').nth(1).waitFor()
  await click('Roam')
  await panel.getByText('2 ducks').waitFor()
  assert.equal(await map.count(), 0)
  await click('Open Sky')
  await map.waitFor()
  await about('All ducks')
  await map.waitFor({ state: 'detached' })
  await click('Open Sky')
  await map.waitFor()

  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  const bar = await main.boundingBox()
  assert(bar.y > 760 && bar.y + bar.height === 844, 'The navigation is a bar at the bottom of a phone')
  const above = async locator => {
    await still(page)
    await locator.scrollIntoViewIfNeeded()
    const box = await locator.boundingBox()
    assert(box.y + box.height <= bar.y, 'Nothing hides behind the bar')
  }
  // The page itself stays where it is: only what is in the sheet scrolls.
  assert.equal(await page.evaluate(() => document.documentElement.scrollHeight), 844)
  await save('place-phone-roam')
  await checkA11y('Roam on a phone')
  await click('Talk')
  await at('Talk')
  await above(page.locator('.composer'))
  await above(page.locator('.agent.panel'))
  await save('place-phone-talk')
  await checkA11y('Talk on a phone')
  await click('Drive')
  await above(page.locator('.pad'))
  await drives('Drive', 'sky')
  await click('Drive')
  assert(await panel.isHidden())
}

async function navigation({
  page,
  service,
  button,
  click,
  save,
  checkA11y,
  until,
  halts,
  about,
  openMenu,
}) {
  const search = page.getByRole('combobox', { name: 'Search dashboard' })
  const visible = async locator => {
    await still(page)
    return locator.evaluate(node => {
      const r = node.getBoundingClientRect()
      return node.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2))
    })
  }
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
  await page.keyboard.press('Meta+k')
  await search.fill('volume')
  await page.keyboard.press('Enter')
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
    await about('Add a duck')
    await simulated(page)
    await page.getByLabel('Name', { exact: true }).fill(name)
    await click(name)
    await click('Add duck')
    await page.getByRole('checkbox', { name, exact: true }).waitFor()
  }
  const sky = page.getByRole('checkbox', { name: 'Sky', exact: true })
  await sky.uncheck()
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('fleet')
  await about('Details')
  const readings = page.locator('.duck-readings')
  await readings.nth(3).waitFor()
  assert.equal(await readings.count(), 4)
  await save('fleet-readings')
  const positions = await page
    .locator('.duck-card')
    .evaluateAll(nodes => nodes.map(n => n.getBoundingClientRect().top))
  assert.equal(positions[0], positions[1])
  assert.equal(positions[2], positions[3])
  const skyDetails = page.locator('.duck-readings > summary').filter({ hasText: 'Sky' })
  // With Tab, as somebody without a mouse: only then Space presses a button.
  const { epoch } = (await service.state()).control
  await skyDetails.focus()
  await page.keyboard.press('Shift+Tab')
  await page.keyboard.press('Tab')
  await page.keyboard.press('Space')
  await page.getByRole('heading', { name: 'Joint angles' }).waitFor()
  assert.equal((await service.state()).control.epoch, epoch, 'It stops nothing')
  assert.equal(await readings.getByRole('img', { name: 'Selected' }).count(), 3)
  assert(!(await sky.isChecked()), 'Checking readings does not change selection')
  await checkA11y('Flock telemetry')
  await skyDetails.click()
  await click('Close panel')
  for (const width of [320, 390]) {
    await page.setViewportSize({ width, height: width === 320 ? 670 : 844 })
    await save('fleet-phone-' + width)
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width)
    await about()
    assert(await visible(page.getByRole('button', { name: /^Lavender/ })))
    await click('Make panel larger')
    await about('Details')
    await page.locator('.duck-readings > summary').first().scrollIntoViewIfNeeded()
    assert(await visible(page.locator('.duck-readings > summary').first()))
    assert(await visible(button('Stop all')))
    await save('fleet-measurements-' + width)
    await click('Close panel')
  }
  await about('Lavender')
  await page.getByLabel('Ask Lavender').waitFor()
  await openMenu()
  await save('jump-phone')
  await search.fill('expressions')
  await page.keyboard.press('Enter')
  await faces.waitFor()
  assert(await visible(faces))
  await save('jump-expressions')
  await page.keyboard.press('Meta+k')
  await search.fill('drive pad')
  await page.keyboard.press('Enter')
  await page.locator('.section.drive:focus').waitFor()
  assert(await visible(button('Forward')))
  assert(await visible(page.locator('#to-Duck')))
  assert(await visible(button('Stop all')))
  assert.equal(service.drives(), before)
  await checkA11y('Phone navigation')
}

async function games({ page, service, click, button, save, until, halts, checkA11y, narrow, about }) {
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
    const clear = await page.locator('.stage-menu button').evaluateAll(all =>
      all.every(el => {
        const { x, y, width, height } = el.getBoundingClientRect()
        return el.contains(document.elementFromPoint(x + width / 2, y + height / 2))
      }),
    )
    assert(clear, 'Something covers the view buttons at ' + width + ' px')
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
  await until(s => !s.games.length && s.control.armed, 'After a game it can be driven at once')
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
  await about('Add a duck')
  await simulated(page)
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
  await halts(() => click('Stop all'), 'Stop ends unselected games too', ['sky'])
}

async function monitor({ page, service, click, button, save, checkA11y, until, halts, menu, about }) {
  const entry = page.getByLabel('Ask Duck')
  const pip = page.locator('.pip-toggle')
  const readings = page.getByRole('complementary', { name: 'About Duck' })
  const panel = page.getByRole('complementary', { name: 'Control panel' })
  const stopped = () => until(s => !s.control.driving && !s.move.applied.some(Boolean), 'Released drive')
  /** Holds a key until the duck walks. A gap in the readings lets go of it, as on a slow computer, so it is pressed again. */
  const drive = async (key, note) => {
    for (let press = 1; ; press++) {
      await page.keyboard.down(key)
      const end = Date.now() + 2500 * patience
      while (Date.now() < end) {
        if ((await service.state()).control.driving) return
        await wait(35)
      }
      if (press === 3) assert.fail(note)
      await page.keyboard.up(key)
    }
  }
  const noDrive = async run => {
    const before = service.drives()
    await run()
    await wait(200)
    assert.equal(service.drives(), before, 'Typing or a closed panel must never send drive commands')
    await stopped()
  }

  await button('Zoom in').waitFor()
  // The battery and the vitals are there without opening anything.
  assert.equal(await page.locator('#to-Duck .battery').innerText(), '86%')
  assert.equal(await page.getByRole('img', { name: 'Battery' }).count(), 1)
  const vitals = page.getByRole('list', { name: 'Vitals of Duck' })
  assert.match(await vitals.innerText(), /^Motors\s+3\d °C\s+Board\s+4\d °C\s+Loop\s+50 Hz$/)
  await about('Details')
  await readings.getByText('50.0 Hz').waitFor()
  await service.networks(false, true)
  await readings.getByText('On another Wi-Fi').waitFor()
  await save('monitor-away')
  await checkA11y('monitor away')
  await service.networks(false)
  await readings.getByText('On another Wi-Fi').waitFor({ state: 'detached' })
  await click('Close panel')
  await readings.waitFor({ state: 'detached' })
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
  // macOS does not tell that W goes up while Cmd is down, and with Option it tells of another key.
  for (const key of ['Meta', 'Alt', 'Control']) {
    await drive('w', 'Drive before ' + key)
    await page.keyboard.down(key)
    await stopped()
    await noDrive(() => page.keyboard.up(key))
    await page.keyboard.up('w')
  }
  await drive('ArrowUp', 'The pad responds after editing')
  await click('Close panel')
  await stopped()
  await page.keyboard.up('ArrowUp')
  await noDrive(() => page.keyboard.press('ArrowUp'))
  await about('Details')
  await page.getByText('15 axes').waitFor()
  await noDrive(() => page.keyboard.type('ws'))
  await page.keyboard.press('Escape')
  await readings.waitFor({ state: 'detached' })
  assert(await page.locator('#to-Duck').evaluate(el => el === document.activeElement))
  await click('Drive')
  await drive('a', 'Drive before opening a dialog')
  await menu('Settings')
  await stopped()
  await page.keyboard.up('a')
  await noDrive(() => page.keyboard.type('qweasd'))
  const dialog = page.getByRole('dialog')
  assert(await reachable(dialog.getByRole('button', { name: 'Stop', exact: true })))
  await click('Close')
  await about('Details')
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
    await halts(
      () => win.getByRole('button', { name: 'Stop', exact: true }).click(),
      'The small window can stop motion',
    )
    await win.locator('.pip header b').first().click()
    await Promise.all([
      page.waitForRequest(r => /control.stop$/.test(r.url()) && r.postDataJSON().source === 'space key'),
      win.keyboard.press('Space'),
    ])
    await win.close()
    await page.locator('.pip-toggle[aria-pressed=false]').waitFor()
  } else await pip.click()
  await page.evaluate(() => Object.defineProperty(window, 'documentPictureInPicture', { value: undefined }))
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('.toast').waitFor({ state: 'hidden' })
  await save('monitor-phone')
  for (const [width, height] of [
    [390, 844],
    [320, 568],
    [844, 390],
    [700, 800],
  ]) {
    await page.setViewportSize({ width, height })
    const [strip, views, name, menuButton] = await Promise.all(
      [vitals, page.locator('.stage-menu'), page.locator('#to-Duck'), page.locator('.menu-open')].map(x =>
        x.boundingBox(),
      ),
    )
    const apart = (a, b) =>
      a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y
    assert(strip.x >= 0 && strip.x + strip.width <= width, 'The vitals fit at ' + width)
    assert(apart(strip, views), 'The vitals cover no view at ' + width)
    assert(apart(name, menuButton), 'The battery pushes nothing away at ' + width)
  }
  await page.setViewportSize({ width: 390, height: 844 })
  await click('Map')
  assert(await vitals.isHidden(), 'A phone’s map needs the room')
  assert(await page.locator('#to-Duck .battery').isVisible())
  await click('3D')
  await click('Drive')
  assert(await reachable(button('Forward')))
  await save('monitor-pad')
  await page
    .locator('.panel-scroll')
    .first()
    .evaluate(el => el.scrollTo(0, el.scrollHeight))
  assert(await reachable(button('Stop')))
  assert(await reachable(button('Close panel')))
  await about('Details')
  await pip.scrollIntoViewIfNeeded()
  assert(await reachable(pip))
  await pip.click()
  await page.locator('.pip .battery').waitFor()
  assert(await vitals.isHidden(), 'The pinned readings say it already')
  assert(await reachable(button('Stop')))
  await save('monitor-fallback')
  await checkA11y('Pinned readings')
  await click('Close the readings')
  await page.locator('.pip').waitFor({ state: 'detached' })
  await click('Close panel')
  await readings.waitFor({ state: 'detached' })
  await checkA11y('Phone with controls hidden')
}

async function local({ page, button, click, find, save, checkA11y, until, halts, service, menu, about }) {
  await button('Zoom in').waitFor()
  await page.locator('#to-Duck:has-text("Ready")').waitFor()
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
  await halts(() => click('Stop'), 'Stop ends the walk')
  await wait(400)
  assert(!(await service.state()).control.driving, 'A key that is still held walks nothing after Stop')
  await page.keyboard.up('s')
  await page.keyboard.down('w')
  await until(s => s.control.driving, 'The next press drives, without anything to switch on')
  await page.keyboard.up('w')
  await until(s => !s.control.driving, 'And letting go ends it')
  await click('Sit down')
  await until(s => s.seat && !s.control.effect, 'Sit works')
  await page.locator('button[aria-label="Forward"]:disabled').waitFor()
  await click('Stand up')
  await until(s => s.seat === false && !s.control.effect, 'Stand works')
  await page.locator('.pad-foot button:has-text("Sit down"):enabled').waitFor()
  await exact(page)
  const yaw = page.getByLabel('Head turn')
  await page.locator('input[aria-label="Head turn"]:enabled').waitFor()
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
  await page.getByRole('combobox', { name: 'Sound', exact: true }).selectOption('coo')
  const voice = page.waitForResponse(r => r.url().includes('/api/sounds/coo/'))
  await click('Play')
  assert.ok((await voice).ok())
  await page.getByText('Sound · coo accepted').waitFor()
  await click('How are you?')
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
  await menu('Settings')
  await page.locator('.sheet .row', { hasText: 'Connect an AI app' }).click()
  const apps = page.getByRole('region', { name: 'Connect an AI app' })
  await apps.getByRole('button', { name: 'Make a key' }).click()
  assert.match(
    await apps.locator('pre').textContent(),
    /^claude mcp add --transport http --scope user quack http:\/\/127\.0\.0\.1:8098\/mcp --header "Authorization: Bearer quack_/,
  )
  await click('Back')
  await page.locator('.sheet .row', { hasText: 'Activity log' }).click()
  await page.locator('.entry:has-text("Released drive")').first().waitFor()
  await save('activity')
  await click('Close')
  await menu('Settings')
  // No phone and no friend can reach this computer, so there is nothing to pair or to invite.
  await page.getByText('This dashboard answers only this computer.').waitFor()
  assert.equal(await page.locator('.sheet .row', { hasText: /^(Phones|Friends|Passkeys)/ }).count(), 0)
  await click('Close')
  await about('Details')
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
  await about('Details')
  await page.getByRole('button', { name: /^Delete / }).click()
  await click('Keep')
  await page.getByRole('button', { name: /^Delete / }).click()
  await click('Delete')
  await page.getByText('Record movement for up to ten minutes').waitFor()
  await click('Drive')
  await click('Center')
  await click('3D')
  await gamepad({ page, click, until, halts })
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
  await click('Talk')
  await page.locator('.bubble.reply:has-text("86%")').waitFor()
  await save('phone-chat')
  assert(
    await page.locator('.messages').evaluate(el => {
      const r = el.getBoundingClientRect()
      return el.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2))
    }),
    'Phone conversation must cover the drive pad',
  )
  await click('Close panel')
  await menu('Settings')
  await save('phone-settings')
  await click('Close')
}

async function gamepad({ page, click, until, halts }) {
  await page.evaluate(() => {
    window.centerSeen = 0
    window.pad = {
      connected: true,
      mapping: 'standard',
      axes: [0, -1, 0, 0],
      buttons: [{}, { pressed: false }],
    }
    navigator.getGamepads = () => {
      // Stop and the sticks each look for themselves, so both have seen it after a few looks.
      if (window.pad.axes.every(axis => axis === 0)) window.centerSeen++
      return [window.pad]
    }
  })
  const set = change => page.evaluate(c => void Object.assign(window.pad, c), change)
  await page.waitForTimeout(250)
  await until(s => !s.control.driving, 'A stick that was already pushed does nothing')
  await set({ axes: [0, 0, 0, 0] })
  await page.waitForFunction(() => window.centerSeen > 3)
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
    window.centerSeen = 0
  })
  await set({ axes: [0, 0, 0, 0] })
  await page.waitForFunction(() => window.centerSeen > 3)
  await set({ axes: [0, 0, 1, 0] })
  await until(s => s.move.applied[2] < 0 && s.move.applied[0] === 0, 'The right stick turns')
  await halts(() => set({ buttons: [{}, { pressed: true }] }), 'B stops')
  await set({ buttons: [{}, { pressed: false }] })
  await page.waitForTimeout(400)
  await until(s => !s.control.driving, 'A stick that is still held walks nothing after Stop')
  await set({ connected: false })
}

async function lab({
  page,
  button,
  click,
  service,
  save,
  until,
  halts,
  checkA11y,
  narrow,
  about,
  browser,
  errors,
}) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await click('Drive')
  // A real duck that is new here stays still until its owner has switched its motion on, once.
  const motion = page.getByRole('switch', { name: 'Motion', exact: true })
  await button('Switch motion on').waitFor()
  assert(!(await motion.isChecked()))
  assert(await button('Forward').isDisabled())
  // What a real duck sees comes first. Its 3D model stands small beside it.
  await button('Enlarge 3D').waitFor()
  assert.equal(await button('Camera').getAttribute('aria-pressed'), 'true')
  await page.locator('.video[width="480"]').waitFor()
  await save('fixture-monitor')
  await narrow()
  await about('Details')
  await page.getByText('Homed', { exact: true }).waitFor()
  await page.getByText('Measured', { exact: true }).waitFor()
  const nearby = page.locator('.section', { hasText: 'Ducks nearby' })
  await nearby.locator('.line', { hasText: 'Duck 3D2A' }).getByText('right beside it').waitFor()
  await nearby.locator('.line', { hasText: 'Duck 001F' }).getByText('far away').waitFor()
  await click('Velocity & load')
  await page.locator('.details details[open]').getByText('35 mA', { exact: true }).first().waitFor()
  await click('Show angles')
  await click('Drive')
  await click('Include current camera frame')
  await page.getByText(/The current camera picture/).waitFor()
  await click('Close panel')
  assert.equal(await button('Include current camera frame').getAttribute('aria-pressed'), 'false')
  await click('Enlarge 3D')
  await button('Zoom in').waitFor()
  // The other button takes its place, where a second press of a double one does nothing.
  await page.waitForTimeout(600)
  await click('Enlarge camera')
  await page.getByRole('link', { name: 'Save snapshot' }).waitFor()
  await button('Enlarge 3D').waitFor()
  await page.locator('.tag-bar').waitFor()
  await click('Data')
  await page.getByText('Lane 4/4 · Basket').waitFor()
  await page.locator('.tag-data').getByText('Sock basket', { exact: true }).waitFor()
  assert.deepEqual(await page.locator('.tag-overlay .tag-id').allTextContents(), [
    '194 Lane near left',
    '195 Lane near right',
    '196 Lane far left',
    '197 Lane far right',
    '198 Sock basket',
  ])
  const steady = await page.evaluate(async () => {
    const least = { tags: 99, bars: 99, status: new Set() }
    for (const end = performance.now() + 2500; performance.now() < end;) {
      await new Promise(requestAnimationFrame)
      least.tags = Math.min(least.tags, document.querySelectorAll('.tag-overlay .tag-id').length)
      least.bars = Math.min(least.bars, document.querySelectorAll('.tag-bar').length)
      least.status.add(document.querySelector('.tag-data [role="status"]').textContent)
    }
    return { ...least, status: [...least.status] }
  })
  assert.deepEqual(steady, { tags: 5, bars: 1, status: ['Lane 4/4 · Basket'] }, 'The tags never blink')
  for (const axis of ['x', 'y', 'z']) {
    assert.equal(
      await page.locator('.tag-overlay .axis-' + axis).count(),
      5,
      'Every tag has its three arrows',
    )
  }
  await save('fixture-tags')
  await page.setViewportSize({ width: 320, height: 670 })
  await save('fixture-tags-phone')
  assert(await page.locator('.tag-data').evaluate(el => el.clientHeight > 120))
  for (const selector of ['.tag-overlay', '.sights']) {
    assert.deepEqual(await page.locator(selector).boundingBox(), await page.locator('.video').boundingBox())
  }
  await page.setViewportSize({ width: 1440, height: 900 })
  await click('Data')
  // Tags are pressed in the picture, and stand in the message as long as they are picked.
  const ask = page.locator('#ask')
  const basket = page.getByRole('button', { name: /^198 Sock basket/ })
  const lane = page.getByRole('button', { name: /^194 Lane near left/ })
  const picked = page.getByRole('region', { name: 'Picked tags' })
  await ask.fill('look at')
  await page.keyboard.press('Escape')
  await basket.click()
  assert.equal(await ask.inputValue(), 'look at Sock basket (tag 198) ')
  await lane.click()
  assert.equal(await ask.inputValue(), 'look at Sock basket (tag 198), Lane near left (tag 194) ')
  assert.deepEqual(
    [await basket.getAttribute('aria-pressed'), await page.locator('.tag-overlay .picked').count()],
    ['true', 2],
  )
  await picked.getByText('Sock basket, Lane near left').waitFor()
  assert.equal(await page.locator('.tag-look').count(), 0, 'With motion off the head stays where it is')
  await save('fixture-tags-picked')
  await checkA11y('tags-picked')
  await page.setViewportSize({ width: 390, height: 780 })
  await save('fixture-tags-picked-phone')
  await page.setViewportSize({ width: 1440, height: 900 })
  await basket.press('Enter')
  assert.equal(await ask.inputValue(), 'look at Lane near left (tag 194) ')
  assert.equal(await page.locator('.tag-overlay .picked').count(), 1)
  await picked.getByRole('button', { name: /^Ask/ }).click()
  assert(await ask.evaluate(el => el === document.activeElement), 'Ask leads to the message')
  await save('fixture-tags-ask')
  await ask.fill('look at')
  assert.equal(
    await page.locator('.tag-overlay .picked').count(),
    0,
    'What is no longer written is not picked',
  )
  await ask.fill('')
  await page.keyboard.press('Escape')
  const wanted = page.getByRole('textbox', { name: 'Look for' })
  const find = page.locator('.tag-row .find')
  assert.equal(await wanted.count(), 0, 'The field is there only when somebody wants to find something')
  await find.click()
  await page.locator('.look-for input:focus').waitFor()
  const boxes = page.locator('.sights .thing:not(.late) text')
  await page.locator('.look-for [role="status"]').getByText('cup', { exact: true }).waitFor()
  assert.deepEqual(await boxes.allTextContents(), ['cup'], 'Nothing typed is everything')
  await wanted.fill('marker, sock')
  await page.locator('.look-for .go').click()
  await page.locator('.look-for [role="status"]').getByText('marker', { exact: true }).waitFor()
  assert.deepEqual(await boxes.allTextContents(), ['marker'], 'Only what was typed has a box')
  await save('fixture-look-for')
  await checkA11y('look-for')
  for (const width of [320, 390, 820, 1024, 1440]) {
    await page.setViewportSize({ width, height: 670 })
    const [panel, picture, views] = await Promise.all(
      ['.tag-panel', '.viewer', '.stage-menu'].map(name => page.locator(name).boundingBox()),
    )
    assert(
      panel.x >= picture.x && panel.x + panel.width <= picture.x + picture.width,
      'It fits at ' + width,
    )
    assert(panel.height < 120, 'It leaves the picture free at ' + width)
    assert(
      panel.y >= views.y + views.height || panel.x >= views.x + views.width,
      'It is beside the views at ' + width,
    )
    if (width < 400) await save('fixture-look-for-' + width)
  }
  await page.setViewportSize({ width: 320, height: 670 })
  await wanted.fill('sock')
  await wanted.press('Enter')
  await page.locator('.look-for').getByText('Not in the picture').waitFor()
  await wanted.fill('broken')
  await page.locator('.look-for .go').click()
  await page.locator('.look-for').getByText('No answer. These are the usual boxes.').waitFor()
  await page.locator('.sights .thing text:has-text("duck")').waitFor()
  await click('Clear')
  await page.locator('.sights .thing text:has-text("cup")').waitFor()
  assert.equal(await wanted.inputValue(), '')
  await page.setViewportSize({ width: 1440, height: 900 })
  await wanted.press('Escape')
  assert.equal(await wanted.count(), 0)
  const objects = page.locator('.tag-row').getByRole('button', { name: 'Objects' })
  assert.equal(await objects.getAttribute('aria-pressed'), 'true')
  await objects.click()
  await page.locator('.sights .thing').first().waitFor({ state: 'detached' })
  assert.equal(
    await page.evaluate(() => localStorage.getItem('duck-objects')),
    'false',
    'This screen remembers it',
  )
  assert((await page.locator('.tag-overlay .tag-id').count()) > 0, 'The tags stay')
  await button('Find').click()
  await wanted.fill('duck')
  await wanted.press('Enter')
  await page.locator('.sights .thing text:has-text("duck")').waitFor()
  assert.equal(await objects.getAttribute('aria-pressed'), 'true', 'A search nobody sees is useless')
  await click('Clear')
  await page.locator('.sights .thing text:has-text("cup")').waitFor()
  await wanted.press('Escape')
  const depth = page.locator('.tag-row').getByRole('button', { name: 'Depth' })
  const marks = page.locator('.depth-marks')
  assert.equal(await marks.count(), 0, 'The distances are only there when somebody wants them')
  await depth.click()
  await marks.locator('.nearest').waitFor()
  assert.match(
    await marks.locator('.nearest text').textContent(),
    /^\d.* c?m$/,
    'The nearest one stands out',
  )
  const numbers = await marks.locator('text').count()
  assert(numbers > 1 && numbers <= 9, 'A few numbers, not one for each zone')
  assert.match(
    await page.locator('.tag-overlay .tag-id').last().textContent(),
    /^198 Sock basket · \d.* c?m$/,
    'A tag says how far it is',
  )
  assert.match(
    await page.locator('.sights .thing text').first().textContent(),
    / · \d.* c?m$/,
    'So does a thing',
  )
  const seen = await page.locator('.video').boundingBox()
  await page.mouse.move(seen.x + seen.width / 2, seen.y + seen.height / 2)
  await marks.locator('.here').waitFor()
  await save('fixture-depth')
  await checkA11y('depth')
  await page.mouse.move(seen.x + seen.width / 2, 5)
  await marks.locator('.here').waitFor({ state: 'detached' })
  await page.setViewportSize({ width: 390, height: 780 })
  await page.waitForTimeout(400)
  const [closest, small] = await Promise.all([
    marks.locator('.nearest').boundingBox(),
    page.locator('.viewer .inset').boundingBox(),
  ])
  assert(
    closest.x >= small.x + small.width - 1 || closest.y + closest.height <= small.y + 1,
    'The small 3D duck does not hide the nearest distance',
  )
  await save('fixture-depth-phone')
  await page.setViewportSize({ width: 1440, height: 900 })
  await click('Data')
  await click('All 64 distances')
  await page.locator('.depth-view').waitFor()
  await click('Depth')
  await marks.waitFor()
  await click('AprilTags')
  await click('Data')
  await button('All 64 distances').waitFor()
  assert.equal(await page.locator('.tag-data table').count(), 0, 'Without tags it has the distances alone')
  await click('Data')
  await click('AprilTags')
  await page.locator('.tag-overlay .tag-id').nth(4).waitFor()
  await depth.click()
  await marks.waitFor({ state: 'detached' })
  assert.equal(await page.locator('.tag-overlay .tag-id').last().textContent(), '198 Sock basket')
  await page.evaluate(() => Promise.allSettled(document.getAnimations().map(a => a.finished)))
  await click('Switch motion on')
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  assert(await motion.isChecked())
  await checkA11y('lab')
  await save('fixture-armed')
  // All five in one moment. A picture that comes late may lack one of them.
  await page.waitForFunction(() => document.querySelectorAll('.tag-look').length === 5)
  // The button below a tag turns the head there, and leaves the message as it is.
  const lookAt = page.getByRole('button', { name: 'Look at 195 Lane near right' })
  const shows = async () => Number(await lookAt.evaluate(el => getComputedStyle(el).opacity))
  assert.equal(await shows(), 0, 'It is there only while somebody points at the tag')
  await page.getByRole('button', { name: /^195 Lane near right/ }).hover()
  assert.equal(await shows(), 1)
  await save('fixture-tags-look')
  const [video, mark] = await Promise.all([
    page.locator('.video').boundingBox(),
    page.getByRole('button', { name: /^195 Lane near right/ }).boundingBox(),
  ])
  await service.asked()
  await lookAt.click()
  const aims = []
  for (let i = 0; !aims.length && i < 100; i++) {
    await page.waitForTimeout(30)
    aims.push(...(await service.asked()).filter(([method]) => method === 'aim'))
  }
  assert.equal(aims.length, 1, 'The head turns there')
  const [across, down] = aims[0][1]
  assert(Math.abs(video.x + ((across + 1) / 2) * video.width - mark.x - mark.width / 2) < mark.width / 2)
  assert(Math.abs(video.y + ((down + 1) / 2) * video.height - mark.y - mark.height / 2) < mark.height)
  assert.equal(await ask.inputValue(), '', 'It writes nothing')
  await page.mouse.move(5, 5)
  await page.getByRole('button', { name: /^198 Sock basket/ }).focus()
  await page.keyboard.press('Tab')
  assert(
    await page
      .getByRole('button', { name: 'Look at 198 Sock basket' })
      .evaluate(el => el === document.activeElement),
  )
  await checkA11y('tags-look')
  await page.setViewportSize({ width: 390, height: 780 })
  await page.getByRole('button', { name: /^196 Lane far left/ }).click()
  await save('fixture-tags-look-phone')
  const finger = await page.getByRole('button', { name: 'Look at 196 Lane far left' }).boundingBox()
  assert(finger.width >= 44 && finger.height >= 28, 'A finger can press it')
  await page.getByRole('button', { name: /^196 Lane far left/ }).click()
  assert.equal(await ask.inputValue(), '')
  await page.setViewportSize({ width: 1440, height: 900 })
  const glances = page.getByRole('switch', { name: 'Glances around while idle' })
  assert(await glances.isChecked(), 'A duck looks alive until somebody wants it still')
  await glances.click()
  await until(s => s.glances === false, 'The head keeps still')
  await page.getByRole('switch', { name: 'Glances around while idle', checked: false }).waitFor()
  await glances.click()
  await until(s => s.glances === true, 'It glances around again')
  await page.getByRole('switch', { name: 'Glances around while idle', checked: true }).waitFor()
  await button('Forward').hover()
  await page.mouse.down()
  await until(s => s.control.driving, 'Driving in the fixture')
  await service.camera(false)
  await page.getByText('In 3D you can drive with the duck in sight').waitFor()
  await until(s => !s.control.driving, 'Losing camera when selected releases drive')
  await page.locator('.feed.paused').waitFor()
  assert.equal(await page.locator('.tag-overlay').count(), 0, 'No marks on an old picture')
  assert(await page.locator('.video').isVisible(), 'A short gap keeps the view')
  assert(await button('Forward').isDisabled())
  await page.mouse.up()
  await service.camera(true)
  await page.locator('.video[width="480"]').waitFor()
  await page.locator('.tag-overlay .tag-id').nth(4).waitFor()
  assert.equal(await page.locator('.tag-overlay .tag-id').count(), 5, 'The tags come back with the picture')
  await click('AprilTags')
  assert.equal(await page.locator('.tag-overlay').count(), 0)
  assert(!(await service.state()).control.driving)
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await halts(() => page.getByRole('button', { name: 'Stop', exact: true }).click(), 'Stop')
  await page.getByText('Drive stopped.').waitFor()
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  assert(await motion.isChecked(), 'Stop leaves motion on')
  await service.fall()
  await page.getByText('It has fallen over').waitFor()
  assert(await button('Forward').isDisabled())
  await save('fixture-fallen')
  await click('Get up')
  await page.getByText(/is getting up/).waitFor()
  await until(s => !s.control.blocked, 'Get up stands the fallen duck back up')
  assert((await service.asked()).some(([method, params]) => method === 'robot.enable' && params.on))
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await click('Roam')
  await page.getByRole('button', { name: /^Follow me/ }).click()
  const question = page.getByRole('alertdialog')
  await question.getByText(/walk without you/).waitFor()
  await save('question')
  await checkA11y('question')
  assert(!(await service.state()).games.length, 'Following walks, so it asks first')
  await page.keyboard.press('Escape')
  await question.waitFor({ state: 'hidden' })
  await page.getByRole('button', { name: /^Follow me/ }).click()
  await question.getByRole('button', { name: 'The floor is clear' }).click()
  await until(s => s.games.includes('follow') && s.play.follow.what === 'person', 'It follows a person')
  assert(
    (await service.asked()).some(
      ([method, params]) =>
        method === 'robot.follow' && params.active && params.target === 'person' && params.walk === true,
    ),
    'Follow me asks the robot for a person, walking',
  )
  const playing = page.locator('.playing-now')
  await playing.getByText('Follows person', { exact: true }).waitFor()
  await playing.getByText('1.20 m away').waitFor()
  await playing.getByRole('button', { name: 'End game' }).click()
  await until(s => !s.games.length, 'Following ends')
  // A person reads a question for a while, and a Stop beside it means no.
  await page.getByRole('button', { name: /^Wander/ }).click()
  await question.waitFor()
  await click('Stop')
  await question.waitFor({ state: 'hidden' })
  assert(!(await service.state()).games.length, 'Stop works beside a question, and means no')
  await page.getByRole('button', { name: /^Wander/ }).click()
  await page.waitForTimeout(2500)
  await question.getByRole('button', { name: 'The floor is clear' }).click()
  await until(s => s.games.includes('solo'), 'It wanders after a slow yes')
  await playing.getByRole('button', { name: 'End game' }).click()
  await until(s => !s.games.length, 'The wandering stops')
  // A move that falls over in its rehearsal warns before a real duck learns it. What came with it has no rehearsal.
  await click('Teach')
  await page.locator('.move-list button', { hasNotText: 'Chirp' }).first().click()
  await page.getByText(/there is no rehearsal to watch/).waitFor()
  assert.equal(await button('Forget this move…').count(), 0)
  await click('Moves')
  await click('Find moves')
  await click('By Pollen')
  await click('Teach Test fixture Bob by Pollen Robotics')
  await question.getByText(/fell over in the rehearsal/).waitFor()
  await question.getByRole('button', { name: 'Cancel' }).click()
  await button('Teach Test fixture Bob by Pollen Robotics').waitFor()
  // One that lay on its back on the way and got up again asks wherever a real duck would do it.
  const tipped = question.getByText('Chirp tipped over in its rehearsal. Run it on Test fixture anyway?')
  await click('All moves')
  await page.getByLabel('Search moves').fill('chirp')
  await click('Do it now, Chirp by other')
  await tipped.waitFor()
  await question.getByRole('button', { name: 'Cancel' }).click()
  await click('Close')
  const rolling = page.locator('.move-list button', { hasText: 'Chirp' })
  await rolling.getByText('Tips over').waitFor()
  await rolling.click()
  await page.getByText('It tipped over in the rehearsal, and got up again.').waitFor()
  await click('Do it')
  await tipped.waitFor()
  await question.getByRole('button', { name: 'Cancel' }).click()
  assert(!(await service.state()).control.effect, 'Cancel runs nothing')
  await click('Moves')
  // A combo that walks asks. A simulated duck could do it first.
  await click('Walk')
  await click('Add Walk forward, 1 s')
  await button('Add a simulated duck to try it first').waitFor()
  await click('Play combo')
  await question.getByText(/will walk in this combo.*stairs/).waitFor()
  await question.getByRole('button', { name: 'Cancel' }).click()
  assert(!(await service.state()).control.combo, 'Cancel starts nothing')
  await click('Clear')
  await click('Roam')
  // A trip asks too, and while motion is off a spot on the map leads to the switch.
  await page.getByRole('img', { name: 'Map that Test fixture drew' }).waitFor({ timeout: 30000 })
  const card = page.getByRole('region', { name: 'Send it there' })
  const spot = await page.locator('.map-view').boundingBox()
  await page.mouse.click(spot.x + spot.width * 0.4, spot.y + spot.height * 0.5)
  await card.getByRole('button', { name: 'Send Test fixture here' }).click()
  await question.getByText(/walk without you to this spot.*stairs/).waitFor()
  await save('map-question')
  await checkA11y('a trip of a real duck')
  await page.keyboard.press('Escape')
  await question.waitFor({ state: 'hidden' })
  assert(!(await service.state()).control.combo, 'No answer is a no')
  await click('Drive')
  await motion.click()
  await button('Switch motion on').waitFor()
  await click('Roam')
  await page.getByRole('img', { name: 'Map that Test fixture drew' }).waitFor()
  await page.mouse.click(spot.x + spot.width * 0.4, spot.y + spot.height * 0.5)
  await save('map-motion-off')
  await card.getByRole('button', { name: 'Switch motion on' }).click()
  await card.getByRole('button', { name: 'Send Test fixture here' }).waitFor()
  await click('Drive')
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()

  // The controls belong to the dashboard, so any screen can drive. The newest press counts.
  const phone = await browser.newPage({ viewport: { width: 390, height: 844 } })
  phone.setDefaultTimeout(11000)
  phone.on('pageerror', e => errors.push(e))
  await known(phone)
  await service.attach(phone)
  await phone.goto(service.origin)
  await phone.getByLabel('Owner token').fill(service.owner)
  await phone.getByRole('button', { name: 'Sign in', exact: true }).click()
  await phone.getByRole('button', { name: 'Drive', exact: true }).click()
  await page.locator('button[aria-label="Forward"]:enabled').hover()
  await page.mouse.down()
  await until(s => s.move.applied[0] > 0, 'The computer walks it')
  await phone.getByText('Another screen drives').waitFor()
  await phone.screenshot({ path: output + '/other-screen.png' })
  await phone.locator('button[aria-label="Backward"]:enabled').hover()
  await phone.mouse.down()
  await until(s => s.move.applied[0] < 0, 'The phone walks it now')
  await page.getByText('Another screen drives').waitFor()
  await phone.mouse.up()
  await until(s => !s.control.driving, 'The phone lets go')
  await page.waitForTimeout(600)
  assert(!(await service.state()).control.driving, 'A button still held on the computer walks nothing')
  await page.mouse.up()
  await page.mouse.down()
  await until(s => s.move.applied[0] > 0, 'The next press on the computer walks it again')
  await page.mouse.up()
  await until(s => !s.control.driving, 'The computer lets go')
  await phone.getByRole('switch', { name: 'Motion', exact: true }).click()
  await button('Switch motion on').waitFor()
  assert(await button('Forward').isDisabled())
  await phone.close()
}

async function flock({
  page,
  service,
  button,
  click,
  row,
  back,
  agree,
  save,
  checkA11y,
  until,
  halts,
  narrow,
  browser,
  errors,
  about,
  menu,
}) {
  const dialog = page.getByRole('dialog')
  const tick = name => page.getByRole('checkbox', { name, exact: true })
  const card = name => page.locator('.duck-card', { has: page.getByText(name, { exact: true }) })
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Zoom in').waitFor()

  await about('Add a duck')
  await save('flock-add')
  await checkA11y('add a duck')
  await row('A simulated duck')
  await click('Add duck')
  await page.getByText('Give your duck a name.').waitFor()
  await page.getByLabel('Name', { exact: true }).fill('Sky')
  await click('Sky')
  await click('Add duck')
  await page.getByText('Sky joined the flock').waitFor()
  await card('Sky').waitFor()

  // Every step says what is wrong with what was typed, and going back loses nothing.
  await about('Add a duck')
  await row('A real MicroDuck')
  await click('Next')
  await page.getByText('Enter the duck’s address.').waitFor()
  await page.getByText('Enter the code from the duck’s card.').waitFor()
  const address = page.getByLabel('Address on your network')
  assert(await address.evaluate(el => el === document.activeElement), 'The first mistake gets the focus')
  await address.fill('lost duck')
  await page.getByLabel('Setup code').fill('md1:sun')
  await click('Next')
  await page.getByText('That is no address.').waitFor()
  await page.getByText('Part of the code is missing.').waitFor()
  await save('flock-add-wrong')
  await checkA11y('add a duck, wrong')
  await address.fill('http://lost.local/')
  await page.getByLabel('Setup code').fill('md1:sun:' + 'ab'.repeat(32))
  await click('Next')
  await page.getByLabel('Name', { exact: true }).fill('Sun')
  await back()
  assert.equal(await address.inputValue(), 'lost.local')
  await click('Next')
  assert.equal(await page.getByLabel('Name', { exact: true }).inputValue(), 'Sun')
  await page.getByLabel('Allow movement from this dashboard').check()
  await click('Add duck')
  await page.getByText('Looking for Sun…').waitFor()
  await page.getByText('No answer from Sun').waitFor()
  await save('flock-add-lost')
  await checkA11y('a duck that does not answer')
  await click('Check the address')
  await address.fill('stranger.local')
  await click('Try again')
  await page.getByText('The setup code does not fit').waitFor()
  await click('Change the code')
  await address.fill('duck-3.local')
  await page.getByLabel('Setup code').fill('md1:sun:' + 'cd'.repeat(32))
  await click('Try again')
  await page.getByText('Sun is connected. Battery 86%').waitFor()
  // Done stands where “Try again” was. A press as quick as a double-click would not count.
  await wait(600)
  await click('Done')

  // The same card twice is a mistake, and an extra duck leaves only after a question.
  await about('Add a duck')
  await row('A real MicroDuck')
  await address.fill('duck-4.local')
  await page.getByLabel('Setup code').fill('md1:sun:' + 'cd'.repeat(32))
  await click('Next')
  await page.getByText('That is the code of Sun, which is here already.').waitFor()
  await click('Close')
  await page.getByText('Close without adding this duck?').waitFor()
  await agree('Discard')
  await dialog.waitFor({ state: 'detached' })

  // The card of another robot takes away what belongs to the old one, so it asks.
  await menu('Settings')
  await row('Sun')
  await page.getByLabel('Setup code').fill('md1:moon:' + 'ef'.repeat(32))
  await click('Save duck')
  await page.getByText('Recordings, photos, moves and places of the old one go.').waitFor()
  await click('Cancel')
  assert.equal(await page.getByLabel('Name', { exact: true }).inputValue(), 'Sun')
  await click('Close')
  await agree('Discard')
  await dialog.waitFor({ state: 'detached' })
  // With a real duck among them the cards show cameras, and 3D is one press away.
  await page.locator('.duck-card').nth(2).waitFor()
  assert.equal(await button('Camera').getAttribute('aria-pressed'), 'true')
  await click('3D')
  await page.locator('canvas[data-drawn]').nth(2).waitFor()
  await page.locator('#to-Duck:has-text("3 of 3 online")').waitFor()
  await save('flock')
  await checkA11y('flock')
  await click('Drive')

  await page.keyboard.down('w')
  for (const duck of ['duck', 'sky'])
    await until(s => s.control.driving && s.move.applied[0] > 0, duck + ' walks with the flock', duck)
  assert.equal((await service.state('sun')).control.driving, false)
  await page.keyboard.up('w')
  await until(s => !s.control.driving, 'Letting go stops the flock', 'sky')
  await click('Switch motion on')
  await page.getByRole('switch', { name: 'Motion', exact: true, checked: true }).waitFor()
  await tick('Duck').uncheck()
  await page.locator('.panel-head:has-text("2 ducks")').waitFor()
  await page.keyboard.down('w')
  await until(s => s.control.driving, 'The real duck walks too', 'sun')
  await until(s => s.control.driving, 'Sky walks', 'sky')
  assert.equal((await service.state('duck')).control.driving, false)
  const { epoch } = (await service.state('sky')).control
  await halts(() => click('Stop Sun'), 'One duck stops', ['sun'])
  await page.keyboard.up('w')
  assert.equal((await service.state('sky')).control.epoch, epoch, 'It stops no other one')
  await tick('Duck').check()
  await tick('Sun').uncheck()

  await click('Teach')
  await click('Find moves')
  await click('All moves')
  await page.getByLabel('Search moves').fill('hop')
  await page.getByRole('article', { name: 'Tiny hop by friend' }).waitFor()
  await page.getByText('Made for bigduck').waitFor()
  await save('moves')
  await checkA11y('moves')
  await click('Teach Duck and Sky Tiny hop by friend')
  await click('Do it now, Tiny hop by friend')
  for (const duck of ['duck', 'sky']) await until(s => s.policy === 'tiny-hop', duck + ' hops', duck)
  for (const duck of ['duck', 'sky']) await until(s => s.policy === 'stand', duck + ' stands', duck)
  await click('Find moves')
  await click('All moves')
  await page.getByLabel('Search moves').fill('strut')
  await page.getByLabel('Seconds').fill('1')
  await click('Teach Duck and Sky Strut by friend')
  await page.getByText(/learned strut/).waitFor()
  await click('Close')
  const strut = page.locator('.move-list button:has-text("Strut")', { hasText: '1 s' })
  await strut.waitFor()
  assert.match(await page.locator('.move-list button').first().innerText(), /^Strut/)

  // Two ducks have no big picture of their own, so the rehearsal plays in the panel.
  await strut.click()
  await page.locator('.move-page .rehearsal canvas.model').waitFor()
  await page.getByText(/stayed up in the rehearsal/).waitFor()
  await checkA11y('a move of two ducks')
  await click('Forget this move…')
  await page
    .getByRole('alertdialog')
    .getByText(/Duck, Sky cannot do it any more/)
    .waitFor()
  await agree('Forget it')
  await page.locator('.move-page').waitFor({ state: 'detached' })
  await strut.waitFor({ state: 'detached' })
  assert(!(await service.state('sky')).moves?.some(m => m.name === 'strut'))

  // Several go at once, from every duck that is ticked.
  await click('Find moves')
  await click('All moves')
  await page.getByLabel('Search moves').fill('strut')
  await page.getByLabel('Seconds').fill('1')
  await click('Teach Duck and Sky Strut by friend')
  await page.getByText(/learned strut/).waitFor()
  await page.getByLabel('Search moves').fill('chirp')
  await click('Teach Duck and Sky Chirp by other')
  await page.getByText(/learned chirp/i).waitFor()
  await click('Close')
  await click('Tidy up…')
  const pick = name => page.getByRole('checkbox', { name })
  assert(await button('Nothing chosen').isDisabled())
  await pick('Strut').click()
  await pick('Chirp').click()
  await save('tidy-up')
  await checkA11y('tidying up')
  await click('Forget 2 moves…')
  await page
    .getByRole('alertdialog')
    .getByText(/^Forget .*Strut.*\? Duck, Sky cannot do them any more/)
    .waitFor()
  await agree('Forget 2 moves')
  await page.getByText('Forgot 2 moves').waitFor()
  await button('Tidy up…').waitFor()
  await page.locator('.move-list button:has-text("Tiny hop")').waitFor()
  for (const name of ['Strut', 'Chirp'])
    await page.locator('.move-list button', { hasText: name }).waitFor({ state: 'detached' })

  for (const [kind, step] of [
    ['Sounds', 'Chirp'],
    ['Moves', 'Tiny hop'],
    ['Look', 'Look left'],
  ]) {
    await click(kind)
    await click('Add ' + step)
  }
  await click('Remove Chirp, step 1')
  await page.locator('.combo').scrollIntoViewIfNeeded()
  await save('combo')
  await click('Play combo')
  await page.locator('.chip.now:has-text("Tiny hop")').waitFor()
  await until(s => s.head[2] > 0.5 && !s.control.combo, 'The combo ends with a look', 'sky')
  await page.getByLabel('Ask your ducks').fill('Sky, sit then chirp')
  await click('Send')
  await page.locator('.bubble.reply:has-text("Finished sit, chirp")').waitFor()
  assert.equal((await service.state('sky')).seat, true)
  assert.equal((await service.state('duck')).seat, false)
  await save('flock-chat')
  await click('Close panel')
  await click('Open Sky')
  await button('Zoom in').waitFor()
  await page.locator('#to-Duck:has-text("Sky")').waitFor()
  await click('Drive')
  await click('Stand up')
  await until(s => s.seat === false && !s.control.effect, 'Sky stands again', 'sky')
  await friend({ page, service, click, menu, back, agree, save, checkA11y, until, halts, browser, errors })
  await about('All ducks')
  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  await save('flock-phone', true)
  await checkA11y('flock phone')
  await halts(() => click('Stop all'), 'Stop all', ['duck', 'sky', 'sun'])
}

async function friend({
  page,
  service,
  click,
  menu,
  back,
  agree,
  save,
  checkA11y,
  until,
  halts,
  browser,
  errors,
}) {
  await menu('Invite a friend')
  await page.getByLabel('Name', { exact: true }).fill('Ada')
  assert(await page.getByLabel('Sky', { exact: true }).isChecked())
  const parts = [
    ...['Talk', 'Voice calls', 'Teach', 'Map', 'Photos and volume'],
    ...['Care', 'Runs', 'Agents', 'Settings', 'Activity log'],
  ]
  const part = name => page.getByRole('dialog').getByRole('switch', { name, exact: true })
  assert(await part('Everything').isChecked(), 'A friend gets the whole dashboard')
  assert(await part('Only while I have the dashboard open').isChecked())
  assert.equal(await part('Talk').count(), 0)
  await page.getByText('They read your whole conversation').waitFor()
  await save('friends-everything')
  await part('Everything').click()
  for (const name of ['Drive', ...parts])
    assert(await part(name).isChecked(), name + ' is on until the owner switches it off')
  await part('Talk').click()
  assert.equal(await part('Voice calls').count(), 0, 'A call is part of the conversation')
  for (const name of parts.slice(2)) await part(name).click()
  await save('friends')
  await checkA11y('friends')
  await click('Create invitation')
  const link = await page.getByLabel('Invitation link').inputValue()
  await page.getByRole('img', { name: 'QR code of the invitation for Ada' }).waitFor()
  await save('invitation')
  await checkA11y('invitation')
  await back()
  const context = await browser.newContext({ viewport: { width: 390, height: 844 } })
  const other = await context.newPage()
  other.setDefaultTimeout(11000)
  other.on('pageerror', e => errors.push(e))
  await service.attach(other)
  // This page is from before an update. It begins again by itself as soon as it notices.
  const page0 = await readFile('dist/index.html', 'utf8')
  const old = page0.replace(/(src="[^"]+\.js)"/, '$1?before"')
  assert.notEqual(old, page0)
  await other.route(
    url => url.pathname === '/',
    route => route.fulfill({ contentType: 'text/html', body: old }),
    { times: 1 },
  )
  const from = () => other.locator('script[type="module"]').getAttribute('src')
  await other.goto(link)
  await other.getByText('You are invited').waitFor()
  assert.match(await from(), /\?before$/)
  await other.locator('.viewer-status').waitFor({ state: 'hidden' })
  await other.screenshot({ path: output + '/join.png' })
  await other.getByRole('button', { name: 'Join' }).click()
  await other.getByRole('heading', { name: 'Meet Sky' }).waitFor()
  await other.screenshot({ path: output + '/friend-welcome.png' })
  await other.getByRole('button', { name: 'Say hello' }).click()
  await until(s => !!s.control.effect || s.control.busy, 'Sky says hello to the friend', 'sky')
  await other.getByRole('heading', { name: 'Nice to meet you' }).waitFor()
  assert.equal(await other.locator('.welcome .row').count(), 3, 'A friend does not get Talk')
  await other.getByRole('button', { name: 'Close panel' }).click()
  await other.getByRole('button', { name: 'Zoom in' }).waitFor()
  assert.equal(new URL(other.url()).hash, '', 'The link does not stay in the address bar')
  assert.match(await other.locator('#to-Duck').innerText(), /^Sky/)
  await other.locator('#to-Duck').click()
  await other.locator('.flock-note:has-text("Ada")').waitFor()
  for (const hidden of [
    'Talk',
    'Settings',
    'Runs',
    'Agents',
    'Add a duck',
    'Map',
    'Depth',
    'Care',
    'All ducks',
  ])
    assert.equal(await other.getByRole('button', { name: new RegExp('^' + hidden) }).count(), 0, hidden)
  await other.getByRole('button', { name: 'Camera', exact: true }).click()
  await other.getByText('Simulated camera').waitFor()
  assert.equal(await other.getByRole('button', { name: 'Depth' }).count(), 0, 'Distances are for the owner')
  await other.getByRole('button', { name: '3D', exact: true }).click()
  await other.getByRole('button', { name: /^Menu/ }).click()
  for (const hidden of [
    'Agents',
    'Runs',
    'Settings',
    'Add a duck',
    'Invite a friend',
    'Team arena',
    'Care for Sky',
  ])
    assert.equal(await other.getByRole('option', { name: hidden }).count(), 0, hidden)
  await other.getByRole('option', { name: 'Leave' }).waitFor()
  await other.keyboard.press('Escape')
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
  const ada = page.getByRole('dialog').getByRole('button', { name: /^Ada/ })
  await ada.getByText('Here now').waitFor()
  await other.keyboard.up('Enter')
  await other.keyboard.press('Shift+Tab')
  await other.locator('.panel-head h2:visible').click()
  await halts(() => other.keyboard.press('Space'), "The friend's space bar stops", ['sky'])
  await other.screenshot({ path: output + '/friend.png', fullPage: true })
  await other.keyboard.press('Escape')
  // The owner switches things on for somebody who is here, without a new invitation.
  await ada.click()
  assert(!(await part('Talk').isChecked()) && (await part('Drive').isChecked()))
  await save('friend-switches')
  await checkA11y('the switches of a friend')
  await part('Everything').click()
  await click('Save')
  await ada.getByText('Everything · Sky').waitFor()
  await other.getByRole('button', { name: 'Talk', exact: true }).click()
  await other.getByText('Shared with the owner').waitFor()
  assert.doesNotMatch(await from(), /before/, 'The page is the new one')
  await other.getByRole('button', { name: 'Speak' }).waitFor()
  await other.getByLabel('Ask Sky').fill('How are you?')
  await other.getByRole('button', { name: 'Send', exact: true }).click()
  await other.locator('.message-row:not(.incoming)').getByText('Battery').last().waitFor()
  await other.screenshot({ path: output + '/friend-talk.png' })
  await other.reload()
  await other.getByRole('button', { name: 'Talk', exact: true }).click()
  await other.locator('.message-row.incoming').getByText('How are you?').waitFor()
  await other.getByRole('button', { name: 'Teach', exact: true }).click()
  await other.getByRole('button', { name: 'Find moves' }).waitFor()
  await other.getByRole('button', { name: 'Roam', exact: true }).click()
  await other.locator('.map-view').waitFor()
  await other.getByText('About this map').waitFor()
  await other.screenshot({ path: output + '/friend-map.png' })
  // The other pages are there too. Only what lets somebody in stays with the owner.
  const open = async (name, seen) => {
    await other.getByRole('button', { name: /^Menu/ }).click()
    await other.getByRole('option', { name: new RegExp('^' + name) }).click()
    await other.locator('dialog[open]').getByText(seen).first().waitFor()
    await other.screenshot({ path: `${output}/friend-${name.toLowerCase().replaceAll(' ', '-')}.png` })
    await other.locator('dialog[open]').getByRole('button', { name: 'Close' }).click()
  }
  await open('Settings', 'Add a duck')
  await open('Agents', 'Memory')
  await open('Runs', 'Record')
  await open('Care for Sky', 'Health')
  await open('Activity log', 'Ada')
  await other.getByRole('button', { name: /^Menu/ }).click()
  assert.equal(await other.getByRole('option', { name: 'Invite a friend' }).count(), 0)
  await other.getByRole('option', { name: 'Settings', exact: false }).first().click()
  for (const closed of ['Passkeys', 'Phones', 'Connect an AI app', 'Friends'])
    assert.equal(await other.locator('dialog[open]').getByText(closed, { exact: true }).count(), 0, closed)
  await other.locator('dialog[open]').getByRole('button', { name: 'Close' }).click()
  // Only the owner switches motion on. From then on both drive, and the newest press counts.
  await click('Close')
  await service.real('sky', true)
  await other.getByRole('button', { name: 'Drive', exact: true }).click()
  await other.locator('.notice').getByText('Only the owner can switch it on.').waitFor()
  assert.equal(await other.getByRole('button', { name: 'Switch motion on' }).count(), 0)
  assert.equal(await other.getByRole('switch', { name: 'Motion', exact: true }).count(), 0)
  await other.screenshot({ path: output + '/friend-motion-off.png' })
  await page.locator('.notice').getByRole('button', { name: 'Switch motion on' }).click()
  const mine = page.locator('button[aria-label="Forward"]:enabled')
  const hers = other.locator('button[aria-label="Backward"]:enabled')
  await hers.waitFor()
  await mine.hover()
  await page.mouse.down()
  await until(s => s.move.applied[0] > 0, 'The owner drives', 'sky')
  await other.getByText('The owner drives').waitFor()
  await other.screenshot({ path: output + '/friend-owner-drives.png' })
  await hers.hover()
  await other.mouse.down()
  await until(s => s.move.applied[0] < 0, 'The friend drives', 'sky')
  await page.getByText('Ada drives').waitFor()
  await save('friend-drives')
  await other.mouse.up()
  await until(s => !s.control.driving, 'The friend lets go', 'sky')
  await wait(500)
  assert(!(await service.state('sky')).control.driving, 'What the owner still holds walks nothing')
  await page.mouse.up()
  // It is one conversation, and the owner sees who wrote what.
  await page.locator('#to-Talk').click()
  await page.locator('.message-row.incoming', { hasText: 'Ada' }).getByText('How are you?').waitFor()
  await save('friend-in-the-conversation')
  await menu('Invite a friend')
  await ada.waitFor()
  // An answer from before the end comes late and must not bring Ada back.
  const guests = await slow(page, 'GET /api/guests')
  await guests.waiting()
  await ada.click()
  await page.locator('.row.dangerous', { hasText: 'End visit' }).click()
  await agree('End visit')
  await other.getByText('Your visit has ended').waitFor()
  await ada.waitFor({ state: 'detached' })
  await guests.end()
  await page.waitForTimeout(200)
  assert.equal(await ada.count(), 0)
  await service.real('sky', false)
  await click('Close')
  await context.close()
}

async function features({ page, service, button, click, find, save, checkA11y, until, halts, about }) {
  const slide = async (name, key) => {
    await page.locator(`input[aria-label="${name}"]:enabled`).focus()
    await page.keyboard.press(key)
  }
  const near = (a, b) => Math.abs(a - b) < 0.02
  await click('Drive')
  await exact(page)

  // On a slow connection a value stays where a person put it until the duck has it, by slider and by field.
  const low = page.getByLabel('Body height')
  const stays = async (read, wanted, note) => {
    for (let i = 0; i < 18; i++) {
      assert.equal(await read(), wanted, note)
      await wait(100)
    }
  }
  service.delay(900)
  await wait(1000)
  await slide('Body height', 'Home')
  await stays(() => low.inputValue(), '-25', 'The slider does not jump back')
  await until(s => near(s.stance.height, -25), 'The body goes down')
  await slide('Body height', 'End')
  await wait(750)
  await slide('Lean to the front', 'End')
  await until(s => s.stance.pitch > 1, 'It leans')
  assert(
    near((await service.state()).stance.height, await low.inputValue()),
    'With the height that was set',
  )
  assert(!near((await service.state()).stance.height, -25), 'And not with the old one')
  const head = page.locator('.field-pad').first()
  const place = await head.boundingBox()
  await page.mouse.click(place.x + place.width - 30, place.y + place.height / 2)
  const turn = page.getByLabel('Head turn')
  const turned = await turn.inputValue()
  assert.notEqual(turned, '0')
  await stays(() => turn.inputValue(), turned, 'The knob of the field does not jump back')
  await until(s => Math.abs(s.head[2]) > 0.3, 'The head turns')
  service.delay(0)
  await wait(1000)
  await click('Center')
  await click('Straighten')
  await until(s => s.head[2] === 0 && s.stance.height === 0 && s.stance.pitch === 0, 'All is back at rest')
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

  await page.getByRole('combobox', { name: 'Sound', exact: true }).selectOption('wheee')
  const ride = page.locator('.play-btn.hold')
  await ride.hover()
  await page.mouse.down()
  await page.locator('.play-btn.held').waitFor()
  await page.waitForTimeout(600)
  await save('wheee')
  await page.mouse.up()
  await page.locator('.play-btn.held').waitFor({ state: 'hidden' })
  await page.getByRole('combobox', { name: 'Sound', exact: true }).selectOption('coo')

  await click('Roam')
  await page.locator('.map-view').waitFor()
  await page.getByRole('button', { name: /^Play ball/ }).click()
  await until(s => s.games.includes('ball') && s.play.ball.alone, 'It plays ball by itself')
  const playing = page.locator('.playing-now')
  await playing.waitFor()
  assert.equal(await page.getByText('Tap the map').count(), 0, 'A duck that plays is not offered a trip')
  assert(await page.getByLabel('Head turn').isDisabled(), 'The head belongs to the game')
  await save('play')
  await checkA11y('play')
  await click('Map')
  await page.getByRole('img', { name: 'Map that Duck drew' }).waitFor({ timeout: 30000 })
  await page.waitForTimeout(6000)
  await save('map')
  await checkA11y('map')
  await click('Camera')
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
  await playing.getByRole('button', { name: 'End game' }).click()
  await until(s => !s.games.length, 'The game ends')
  await page.getByRole('button', { name: /^Theremin/ }).click()
  await until(s => s.games.includes('theremin'), 'The theremin plays')
  await playing.getByText('Theremin', { exact: true }).waitFor()
  await halts(() => click('Stop'), 'Stop ends every game')
  await click('Map')
  // The computer sleeps or the page is busy for a while, and the states of that time come a moment after it. The page
  // must not take that for a lost connection.
  const deliver = service.late()
  await page.evaluate(() => {
    for (const end = Date.now() + 2500; Date.now() < end;);
  })
  setTimeout(deliver, 600)
  await page.waitForTimeout(1200)
  assert.equal(await page.getByText('Waiting for the dashboard').count(), 0, 'It woke up, nothing was lost')
  // The server wants a moment between two games.
  await page.waitForTimeout(1000)
  await page.getByRole('button', { name: /^Wander/ }).click()
  await until(s => s.games.includes('solo'), 'A simulated duck wanders at once: it has no floor to clear')
  await playing.getByRole('button', { name: 'End game' }).click()
  await until(s => !s.games.length, 'The wandering stops')

  // Tap a place on the map, and the duck goes there.
  const status = page.locator('.whereto .map-now')
  if (await status.getByRole('button', { name: 'Let it look around' }).count()) {
    await click('Let it look around')
    await status.getByText('Looking around').waitFor()
    await status.getByText('Looking around').waitFor({ state: 'detached', timeout: 40000 })
  }
  await status.getByText('Where should Duck go?').waitFor()
  await still(page)
  const area = await page.locator('.map-view').boundingBox()
  const { x, y } = await page.locator('.map-duck').evaluate(el => {
    const box = el.getBoundingClientRect()
    return { x: box.x + box.width / 2, y: box.y + box.height / 2 }
  })
  const card = page.getByRole('region', { name: 'Send it there' })
  const tap = (dx, dy) => page.mouse.click(x + dx, y + dy)
  await tap(-60, -30)
  await card.getByText('This spot').waitFor()
  await save('map-spot')
  await checkA11y('a spot on the map')
  await page.keyboard.press('Escape')
  await card.waitFor({ state: 'detached' })
  assert(await page.locator('.panel').first().isVisible(), 'Escape closes the card and not the panel')
  await page.mouse.move(x, y + 60)
  await page.mouse.down()
  await page.mouse.move(x + 40, y + 20, { steps: 4 })
  await page.mouse.up()
  assert.equal(await card.count(), 0, 'Dragging the map chooses nothing')
  await click('Show the whole map')
  await button('Show the whole map').waitFor({ state: 'detached' })
  await tap(-60, -30)
  await card.getByRole('button', { name: 'Send Duck here' }).click()
  await page.locator('.map-lines polyline').waitFor({ state: 'attached', timeout: 10000 })
  await status.getByText('On its way').waitFor()
  await save('map-trip')
  await status.getByRole('button', { name: 'End' }).waitFor()
  await page.locator('.map-lines polyline').waitFor({ state: 'detached', timeout: 30000 })
  await until(s => !s.control.combo, 'The trip ends')
  await page
    .locator('.toast')
    .getByText(/the spot/)
    .waitFor()
  assert(area.width > 600, 'The map is as large as the picture')

  // A spot gets a name through the agent, here a pretend one. The keyboard of a phone does not cover the field.
  await page.addInitScript(() => {
    const request = window.fetch
    window.fetch = async (path, options) => {
      if (path === '/api/config') {
        const cfg = await (await request(path, options)).json()
        cfg.agent.provider = cfg.agent.options.find(o => o.id !== 'local').id
        return Response.json(cfg)
      }
      if (path !== '/api/chat/stream') return request(path, options)
      window.asked = JSON.parse(options.body).message
      return new Response('{"type":"done"}\n')
    }
  })
  const { width, height } = page.viewportSize()
  await page.setViewportSize({ width: 390, height: 844 })
  await page.reload()
  await click('Roam')
  await status.getByText('Where should Duck go?').waitFor()
  await still(page)
  const duck = await page.locator('.map-duck').boundingBox()
  await page.mouse.click(duck.x + duck.width / 2 - 50, duck.y + duck.height / 2)
  await card.getByRole('button', { name: 'Name it' }).click()
  const field = card.getByLabel('Name of this spot')
  await field.waitFor()
  await page.evaluate(() => {
    Object.defineProperty(visualViewport, 'height', { value: 500, configurable: true })
    visualViewport.dispatchEvent(new Event('resize'))
  })
  await still(page)
  assert(
    await field.evaluate(el => {
      const { x, y, width, height } = el.getBoundingClientRect()
      return y + height < 500 && el === document.elementFromPoint(x + width / 2, y + height / 2)
    }),
    'The field for the name is in sight above the keyboard',
  )
  await field.fill('Window')
  await page.evaluate(() => {
    delete visualViewport.height
    visualViewport.dispatchEvent(new Event('resize'))
  })
  await card.getByRole('button', { name: 'Save' }).click()
  await page.getByText('The agent did not name it.').waitFor()
  assert.match(await page.evaluate(() => window.asked), /“Window”/)
  assert(!(await service.state()).control.combo, 'Naming a spot sends nobody there')
  await page.setViewportSize({ width, height })
  // A server that falls silent while the page is awake is a lost connection, and the page connects again.
  const speak = service.late()
  const lost = page.getByText('No connection to your dashboard').first()
  await lost.waitFor()
  speak()
  await lost.waitFor({ state: 'hidden' })
  await click('3D')
  await about('Care')
  await page.getByText(/is simulated/).waitFor()
  await page.locator('.sheet .row', { hasText: 'Lifetime' }).click()
  await page.locator('.line:has-text("Walked")').waitFor()
  await save('care-simulated')
  await checkA11y('care simulated')
  await click('Close')
  for (const [key, width, height] of [
    ['features-phone', 390, 844],
    ['features-compact', 320, 670],
  ]) {
    await page.setViewportSize({ width, height })
    for (const view of ['Map', 'Camera', 'Depth']) {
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
async function keys({ page, service, button, click, menu, row, agree, find, save, checkA11y }) {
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

  await menu('Settings')
  await row('Connect an AI app')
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
  await menu('Settings')
  await row('Connect an AI app')
  await part.getByText(/Look and act, last used/).waitFor()

  await click('Close')
  await find('dark theme')
  await menu('Settings')
  await row('Connect an AI app')
  await show('keys-dark', 1440, 900)
  await show('keys-dark-phone', 320, 670)
  await page.setViewportSize({ width: 1440, height: 900 })
  await part.getByRole('button', { name: 'Remove the key of Claude Code' }).click()
  await agree('Remove key')
  await part.getByText(/last used/).waitFor({ state: 'detached' })
  assert.equal(await ask(), 401)
}

async function memory({ page, service, button, click, save, checkA11y, menu, row, back, agree }) {
  const card = page.locator('.sheet .page')
  const learning = page.getByRole('switch', { name: 'Learn after each conversation' })
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Enlarge 3D').waitFor()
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
  await menu('Agents')
  await page.locator('.sheet .row', { hasText: '46 notes' }).waitFor()
  await row('Memory')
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
  await agree('Forget')
  await button('Edit: Ada feeds the cat at eight').waitFor({ state: 'detached' })
  await back()
  await page.locator('.sheet .row', { hasText: '45 notes' }).waitFor()
  await row('Memory')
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
  assert(await page.locator('.dialog-body').evaluate(e => e.scrollWidth <= e.clientWidth))
}

async function care({
  page,
  button,
  click,
  menu,
  about,
  row,
  back,
  agree,
  service,
  save,
  until,
  halts,
  checkA11y,
  narrow,
}) {
  const sheet = page.locator('.sheet .care')
  const title = page.locator('#dialog-heading')
  const home = async () => {
    if (!(await title.innerText()).startsWith('Care for')) await back()
  }
  const open = async name => {
    await home()
    await row(name)
    await page.getByRole('heading', { name, exact: true, level: 2 }).waitFor()
    await page.waitForFunction(() => !document.querySelector('.care')?.innerText.includes('Asking '))
  }
  const press = label => sheet.getByRole('button', { name: label, exact: true }).first().click()
  const says = text => sheet.getByText(text).first().waitFor()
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
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await button('Enlarge 3D').waitFor()
  // A real duck answers before it moves, and Talk says how to change that.
  await click('Talk')
  await page.getByText('Motion of Test fixture is off.').waitFor()
  await button('Switch motion on').waitFor()
  assert.equal(await button('Look left, then chirp').count(), 0, 'Only what works now is offered')
  await save('talk-still')
  await checkA11y('talk without motion')
  await click('Agents')
  await row('Voice')
  await row('Test fixture')
  await click('Pair Test fixture')
  await page.getByLabel('Pairing key').waitFor()
  assert.ok((await page.getByLabel('Pairing key').inputValue()).length > 30)
  await page.getByText(/python3 duck_audio.py/).waitFor()
  await checkA11y('Duck audio')
  await row('Unpair')
  await page.getByRole('alertdialog').getByRole('button', { name: 'Disconnect' }).click()
  await button('Pair Test fixture').waitFor()
  await click('Close')
  await page.locator('.video[width="480"]').waitFor()
  await page.locator('.sights text:has-text("cup")').first().waitFor()
  await click('Drive')
  await click('Switch motion on')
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

  await about('Care')
  await page.getByRole('heading', { name: 'Care for Test fixture' }).waitFor()
  // The first page says what is wrong and offers the one thing to do about it.
  await says('One of its programs is not running')
  await says('A system update is ready')
  await says(/Bluetooth is off on the dashboard/)
  await save('care')
  await checkA11y('care')
  await press('See the log')
  await page.getByRole('heading', { name: 'Services and logs' }).waitFor()
  for (const [name, text] of [
    ['Health', 'Test fixture is well'],
    ['Power', 'Cuts the power of all joints at once'],
    ['Diagnostics', 'Shape of its body'],
    ['Support report', 'Download report'],
    ['Lifetime', 'New left foot'],
    ['How it moves', 'calm.onnx · community'],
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
    await says(text)
    const key = 'care-' + name.toLowerCase().split(' ')[0]
    await save(key)
    await checkA11y(key)
    assert.equal(await page.locator('.care .error').count(), 0, name)
  }
  await back()
  // Every page gives the focus back to the line that opened it.
  assert.match(await page.evaluate(() => document.activeElement.textContent), /^Services and logs/)

  await open('Photos')
  await says(/Bluetooth is off on the dashboard/)
  assert(await sheet.getByRole('button', { name: 'Show photos' }).isDisabled())

  await service.asked()
  await open('Power')
  await row('Rest')
  await agree('Rest')
  await says('accepted: rest')
  await asked('robot.rest')
  // While an update runs nothing here can cut its power.
  await service.updating(true)
  await home()
  await says('Test fixture is updating')
  await open('Power')
  await says('An update is running.')
  const deed = name =>
    page.locator('.sheet .row').filter({ has: page.locator('b').getByText(name, { exact: true }) })
  assert(await deed('Restart computer').isDisabled())
  assert(await deed('Shut down').isDisabled())
  assert(await deed('Rest').isEnabled())
  await open('Software updates')
  await says('Installing…')
  await says(/The update goes on by itself/)
  await save('care-updating')
  await service.updating(false)
  await sheet.locator('.updating').waitFor({ state: 'detached' })
  await open('Power')
  await sheet.locator('.error').waitFor({ state: 'detached' })
  assert(await deed('Shut down').isEnabled())

  await open('How it moves')
  await press('Put back the original for Standing')
  await agree('Put it back')
  await asked('robot.loadPolicy', { slot: 'stand' })
  await open('Gamepad')
  const binding = sheet.getByLabel('A button')
  await binding.selectOption('')
  await asked('pad.bind', { button: 'a', skill: '' })
  await binding.locator('option[value=" default"]').waitFor({ state: 'attached' })
  await binding.selectOption('sit_toggle')
  await asked('pad.bind', { button: 'a', skill: 'sit_toggle' })
  await binding.selectOption(' default')
  await asked('pad.bind', { button: 'a' })
  await page.waitForFunction(
    () => document.querySelector('select[aria-label="A button"]')?.value === 'roulade',
  )
  await open('Name and looks')
  await sheet.getByLabel('Shell').selectOption('sky')
  await asked('system.setLooks', { colour: 'sky', pattern: 'wave' })
  await sheet.getByLabel('Name on the robot').fill('Sky')
  await press('Rename')
  await asked('system.setName', { name: 'Sky' })
  await open('Account and privacy')
  await press('Change account')
  await agree('Go on')
  await says('ABCD-1234')
  await sheet.getByRole('switch').click()
  await asked('telemetry.set', { enabled: false })
  await open('Software updates')
  await press('Check for updates')
  await says('1.5.0 is ready')
  await press('Details of update 7')
  await sheet.locator('.log:has-text("Now runs 1.4.0")').waitFor()
  await save('care-software-open')
  await open('Operating system')
  await press('Update')
  await agree('Update')
  await asked('os.apply', { build: '20261201120000', interrupt_sessions: false })
  await press('Use the other copy')
  await agree('Use the other copy')
  await asked('os.switch', { interrupt_sessions: false })
  await open('Services and logs')
  await press('Log of Movement')
  await sheet.locator('.log:has-text("<b>policy loaded</b>")').waitFor()
  await save('care-logs')
  await click('Close')

  await service.bluetooth(true)
  await about('Care')
  await open('Photos')
  await press('Show photos')
  await press('Show')
  await page.waitForFunction(() => document.querySelector('.shot')?.naturalWidth === 480)
  await save('care-photo')
  await checkA11y('care photo')
  await press('Delete')
  await agree('Delete photo')
  await says('There are no photos on the robot.')
  await open('Tags')
  await press('Write tag')
  await says('The tag is ready')
  await press('Read tag')
  await says('04:a1:22')
  await service.tag(
    'duck',
    'WARN nfcd: neither a pairing nor a mode tag tag=04:b7:01 records=[Text("dance for me")]',
  )
  await says('dance for me, just now')
  await save('care-tags')
  await checkA11y('care tags')
  await open('Wi-Fi')
  await press('Find networks')
  await press('Choose Garden')
  assert.equal(await sheet.getByLabel('Wi-Fi password').count(), 0, 'An open network has no password')
  await press('Choose Pond')
  await sheet.getByLabel('Wi-Fi password').fill('quack quack')
  await save('care-join')
  await checkA11y('care join')
  await press('Join network')
  await agree('Join')
  await asked('net.connect', { ssid: 'Pond', psk: 'quack quack' })
  // With its own list on the duck, networks are kept in an order and need not be in reach.
  await service.networks(true)
  await press('Refresh')
  await says('Ada’s phone')
  assert(await sheet.getByRole('button', { name: 'Move Pond up' }).isDisabled())
  // A hotspot may have been switched on after the last search. The duck searches again before it changes.
  await says('Not seen in the last search')
  await sheet.getByRole('button', { name: 'Use Ada’s phone now' }).waitFor()
  await press('Move Ada’s phone up')
  await asked('wifi.order', { order: ['Ada’s phone', 'Pond'] })
  await sheet.locator('.saved-networks li').first().getByText('Ada’s phone').waitFor()
  await press('Choose Garden')
  assert.equal(await sheet.getByLabel('Wi-Fi password').count(), 0, 'An open network has no password')
  await sheet.getByLabel('Name of the network').fill('Attic')
  await sheet.getByLabel('Wi-Fi password').fill('quack quack')
  await save('care-networks')
  await checkA11y('care networks')
  await press('Save network')
  await asked('wifi.save', { ssid: 'Attic', psk: 'quack quack' })
  await says(/Saved Attic/)
  assert.equal(
    await sheet.getByLabel('Wi-Fi password').inputValue(),
    '',
    'The password does not stay on the page',
  )
  await press('Use Attic now')
  await agree('Change')
  await asked('wifi.use', { ssid: 'Attic' })
  await press('Forget Ada’s phone')
  await agree('Forget it')
  await asked('wifi.forget', { ssid: 'Ada’s phone' })
  await sheet
    .locator('.saved-networks li')
    .filter({ hasText: 'Ada’s phone' })
    .waitFor({ state: 'detached' })
  await page.setViewportSize({ width: 390, height: 844 })
  await save('care-networks-phone')
  await checkA11y('care networks phone')
  await page.setViewportSize({ width: 1440, height: 900 })
  await service.networks(true, true)
  await says('Over the internet, from another network')
  await save('care-away')
  await service.networks(true)
  await open('Lifetime')
  await sheet.getByLabel('New diary note').fill('Waxed the wheels')
  await press('Add note')
  await asked('robot.vetbookNote', { text: 'Waxed the wheels' })
  await press('Publish a card')
  await agree('Publish')
  await sheet.getByRole('link', { name: 'Open the card' }).waitFor()
  await asked('vetbook.share', { listed: false })
  await open('Gamepad')
  await press('Pair a gamepad')
  await says('Paired Xbox Wireless Controller')
  await open('Software updates')
  await press('Check for updates')
  await press('Verify only')
  await agree('Verify')
  await says(/Verification passed for 1.5.0/)
  await service.asked()
  await press('Update to 1.5.0')
  await agree('Update')
  await asked('update.apply', {
    component: 'daemon',
    target: { exact: '1.5.0' },
    options: { dry_run: false, interrupt_sessions: true, from_dir: null },
  })
  await says(/Update rolled back to 1.4.0/)
  await says(/Checking 10%/)
  assert.equal(await page.getByText('Updated to 1.5.0').count(), 0)
  await narrow()
  await page.setViewportSize({ width: 390, height: 844 })
  await save('care-phone')
  await checkA11y('care phone')
  await click('Close')
  await page.setViewportSize({ width: 1440, height: 900 })

  // A duck that lies on the floor is the first thing one reads.
  await service.fall()
  await about('Care')
  await says('Test fixture has fallen')
  await press('Help it up')
  await page.getByText(/keep your hands away/).waitFor()
  await service.asked()
  await agree('Get up')
  await asked('robot.enable')
  await sheet.getByText('Test fixture has fallen').waitFor({ state: 'detached' })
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
  await page.locator('.agent.panel').waitFor()
  await click('Close panel')
  await page.reload()
  await click('Talk')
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
  await click('Talk')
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
  await click('By Pollen')
  await click('Gallery')
  await page.getByText(/13–24 of/).waitFor()
  await click('Previous')
  const inspect = page.locator('.move-card').nth(7).locator('.open-move')
  await inspect.focus()
  const pager = await page.locator('.catalog-count').boundingBox()
  const modal = await page.locator('.dialog-body').boundingBox()
  assert.ok(pager.y >= modal.y)
  const scroll = () => page.locator('.dialog-body').evaluate(el => el.scrollTop)
  const position = await scroll()
  assert.ok(position > 0)
  await inspect.click()
  await click('Back to the gallery')
  assert.ok(await inspect.evaluate(el => document.activeElement === el))
  assert.ok(Math.abs((await scroll()) - position) < 2)
  await click('Close')
  await click('Find moves')
  await click('Saved (2)')
  await page.getByText('1–2 of 2').waitFor()
  await page.setViewportSize({ width: 390, height: 844 })
  await save('moves-phone')
  await click('Filters')
  await page.getByLabel('Made for').selectOption('stock')
  await page.setViewportSize({ width: 320, height: 670 })
  assert.ok(await page.locator('.dialog-body').evaluate(el => el.scrollWidth <= el.clientWidth))
  await page.setViewportSize({ width: 1440, height: 900 })
  await bookmark('friend/microduck-strut')
  await bookmark(hop)
  await page.getByText(/Use the bookmark/).waitFor()
  await click('Show all')
  await search.pressSequentially('wasd')
  await page.getByText('No matches').waitFor()
  await click('Show all')
  await search.fill('friend/tiny_hop')
  await page.getByText('1–1 of 1').waitFor()
  await click('By Pollen')
  await click('Gallery')
  assert.equal(await search.inputValue(), 'friend/tiny_hop')
  await click('Show all')
  assert.equal(service.drives(), before)
  await page.getByText(/With a film/).click()
  await page.getByText('1–1 of 1').waitFor()
  await save('gallery')
  // Videos load by themselves once in view. This one points at a host the test browser cannot reach.
  await page.getByText('Video unavailable here.').waitFor()
  await page.getByText(/With a film/).click()
  await checkA11y('policy gallery')
  await page.getByLabel('Search gallery').fill('tiny-hop')
  await page.getByRole('article', { name: 'friend/microduck-tiny-hop' }).locator('.open-move').click()
  await page.getByRole('article', { name: 'Tiny hop by friend' }).waitFor()
  await page
    .getByRole('article', { name: 'Tiny hop by friend' })
    .getByText('Video unavailable here.')
    .waitFor()
  await click('Rehearse Tiny hop by friend')
  await page.locator('.rehearsal canvas.model').waitFor()
  await page.locator('.rehearsal .viewer-status').waitFor({ state: 'hidden' })
  await page.getByLabel('Replay position').focus()
  await page.keyboard.press('End')
  await page.getByRole('button', { name: 'Play replay' }).waitFor()
  await save('rehearsal')
  await checkA11y('simulation')
  await narrow()
  await click('Film of Tiny hop by friend')
  await page.locator('.rehearsal').waitFor({ state: 'detached' })
  await click('Back to the gallery')
  assert.equal(await page.getByLabel('Search gallery').inputValue(), 'tiny-hop')
  await click('By Pollen')
  await page.getByText('Only for roller mode').waitFor()
  await click('All moves')
  await page.getByLabel('Search moves').fill('friend/microduck-tiny-hop')
  await page.getByRole('article', { name: 'Tiny hop by friend' }).waitFor()
  await click('Close')
}

async function dataset({
  page,
  button,
  click,
  menu,
  about,
  row,
  back,
  agree,
  save,
  until,
  halts,
  checkA11y,
  narrow,
  service,
}) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await click('Drive')
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await page.locator('button[aria-label="Forward"]').hover()
  await page.mouse.down()
  await until(s => s.collecting && s.move.applied[0] > 0, 'Drive starts a run')
  await wait(350)
  await page.mouse.up()
  await menu('Runs')
  await page.locator('.run-item').first().waitFor()
  await row('Recording')
  await page.getByText('Record runs automatically').waitFor()
  await page.getByText(/Runs stay on the dashboard’s own computer/).waitFor()
  await save('runs-recording')
  await checkA11y('Recording settings')
  await back()
  const title = page.locator('#dialog-heading')
  const sync = async updated => {
    await page.getByLabel('Write token').fill('hf_testonly')
    await click('Sync 1 run')
    await page.getByText(`1 / 1 verified · ${updated} updated`).waitFor()
    assert.equal(await page.getByPlaceholder('hf_…').inputValue(), '')
  }
  await row('Share this run')
  await page.getByRole('link', { name: 'Download as ZIP' }).waitFor()
  await page.getByLabel('Dataset repository').fill('my-org/data')
  await page.getByLabel('Create a private dataset').check()
  await sync(1)
  await save('runs-share')
  await checkA11y('Share runs')
  await back()
  await save('runs')
  await checkA11y('Dataset list')
  await page.locator('.run-item').first().click()
  await page.locator('.rehearsal canvas.model').waitFor()
  await row('Share this run')
  assert.equal(await page.getByLabel('Dataset repository').inputValue(), 'my-org/data')
  await sync(0)
  await back()
  await page.locator('.rehearsal canvas.model').waitFor()
  const drives = service.drives()
  const commands = page.locator('.run-review > details', { hasText: 'What it was told' }).locator('summary')
  await commands.first().click()
  const command = page.locator('.run-events button').first()
  await command.click()
  await page.getByRole('button', { name: 'Play replay' }).waitFor()
  // The replay moves to the command after it renders, so wait for the slider rather than read it once.
  const chosen = parseFloat(await command.innerText())
  await page.waitForFunction(
    t => Math.abs(Number(document.querySelector('[aria-label="Replay position"]')?.value) - t) < 0.01,
    chosen,
  )
  await commands.first().click()
  const task = page.getByLabel('What was it about?')
  const notes = page.getByLabel('Notes', { exact: true })
  const went = name => page.getByRole('radio', { name, exact: true })
  // The words on top of a drawn answer take the press.
  const rate = name => page.locator('.choice label', { hasText: name }).click()
  await task.fill('Walk forward')
  await rate('It worked')
  await notes.fill('Straight path')
  for (const dismiss of [() => page.keyboard.press('Escape'), back, () => click('Close')]) {
    await dismiss()
    await page.getByRole('alertdialog').getByText('Discard your unsaved review?').waitFor()
    await click('Cancel')
    await page.locator('dialog[open] .run-review').waitFor()
    assert.equal(await notes.inputValue(), 'Straight path')
  }
  const share = page.locator('.sheet .row', { hasText: 'Share this run' })
  assert(await share.isDisabled(), 'What is not saved cannot be shared')
  assert.equal(service.drives(), drives)
  await save('dataset-review')
  await checkA11y('Run review')
  await narrow()
  await click('Save review')
  await page.locator('.run-item', { hasText: 'Walk forward' }).getByText('It worked').waitFor()
  await click('Close')
  await page.locator('button[aria-label="Forward"]:enabled').hover()
  await page.mouse.down()
  await until(s => s.collecting && s.move.applied[0] > 0, 'Start a second run')
  await wait(350)
  await page.mouse.up()
  await menu('Runs')
  await page.locator('.run-item').nth(1).waitFor()
  await page.locator('.run-item').first().click()
  await page.getByText('Run 1 of 2 on this page').waitFor()
  await task.fill('Short stride')
  await rate('Partly')
  await notes.fill('Try a longer step')
  await page.locator('.rehearsal .viewer-status').waitFor({ state: 'hidden' })
  await save('dataset-batch')
  await click('Save & next')
  await page.getByText(/^Review saved\. .*Run 2 of 2 on this page/).waitFor()
  assert.equal(await title.innerText(), 'Walk forward')
  assert.equal(await notes.inputValue(), 'Straight path')
  assert(await went('It worked').isChecked())
  assert.equal(await page.getByRole('button', { name: 'Save & next' }).count(), 0)
  await back()
  await page.locator('.run-item', { hasText: 'Short stride' }).waitFor()

  // Found again by a word of its note, or by how it went.
  await page.getByLabel('Find a run').fill('straight walk')
  await page.locator('.run-item', { hasText: 'Short stride' }).waitFor({ state: 'detached' })
  await page.locator('.run-item', { hasText: 'Walk forward' }).waitFor()
  await page.getByText('Share this run').waitFor()
  await page.getByLabel('Find a run').fill('nowhere')
  await page.getByText('No run matches that.').waitFor()
  await click('Show all runs')
  await page.locator('.run-item').nth(1).waitFor()
  await page.getByLabel('Filter by outcome').selectOption('success')
  await page.locator('.run-item', { hasText: 'Short stride' }).waitFor({ state: 'detached' })
  await page.locator('.run-item').first().click()
  assert.equal(await notes.inputValue(), 'Straight path')
  await click('Delete run…')
  await page.getByText(/This cannot be undone/).waitFor()
  await click('Cancel')
  await click('Delete run…')
  await agree('Delete run')
  await page.getByText('No run matches that.').waitFor()
  await click('Show all runs')
  await page.locator('.run-item', { hasText: 'Short stride' }).click()
  assert.equal(await notes.inputValue(), 'Try a longer step')
  await click('Close')
  assert(await page.getByRole('button', { name: /^Menu/ }).isVisible())
}

async function suggestions({
  page,
  service,
  button,
  click,
  find,
  save,
  checkA11y,
  narrow,
  browser,
  about,
  until,
  halts,
}) {
  const chip = (label, say = label) => ({ label, say })
  const row = page.locator('.prompt-row')
  const labels = async (where = row) => (await where.getByRole('button').allTextContents()).join(' | ')
  const becomes = async (text, where = row) => {
    const end = Date.now() + 7000
    while ((await labels(where)) !== text && Date.now() < end) await wait(35)
    assert.equal(await labels(where), text)
  }
  const own = 'Say hello | Look left, then chirp | How are you?'
  await becomes(own)
  assert.equal(await button('Clear suggestions').count(), 0, 'Nothing to clear yet')

  // Every open screen gets what an agent suggests, as plain text.
  const other = await browser.newPage({ viewport: { width: 390, height: 844 } })
  await known(other)
  await service.attach(other)
  await other.goto(service.start)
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
    if (open) await click('Talk')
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
  await about('All ducks')
  await becomes('Say hello, all of you')
  const duck = page.locator('.card-row').getByRole('checkbox', { name: 'Duck' })
  await duck.click()
  await becomes('Sky, look up')
  await duck.click()
  await becomes('Say hello, all of you')
  await about('Sky')
  await becomes('Sky, look up')

  // Somebody changes their mind while the duck is still at it. Every message stands there once, whatever comes of it.
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.reload()
  await button('Zoom in').waitFor()
  const field = page.locator('#ask')
  const say = async text => {
    await field.fill(text)
    await field.press('Enter')
  }
  const said = text => page.locator('.message-row.incoming').getByText(text, { exact: true })
  const before = await page.locator('.message-row').count()
  await say('walk forward 6 seconds')
  await until(s => s.control.driving, 'It walks', 'sky')
  await say('sit down')
  await until(s => s.control.next.length === 1, 'The second wish waits in line', 'sky')
  await save('talk-two-at-once')
  await halts(() => say('stop'), 'Stop is heard while it works', ['sky'])
  await page.locator('.thinking').waitFor({ state: 'detached' })
  for (const text of ['walk forward 6 seconds', 'sit down', 'stop'])
    assert.equal(await said(text).count(), 1, text + ' stands there once')
  assert((await page.locator('.message-row').count()) >= before + 6, 'Each has its answer')
  assert.equal((await service.state('sky')).seat, false, 'What waited is gone after Stop')
  await page.reload()
  await click('Talk')
  await said('sit down').waitFor()
  assert.equal(await said('sit down').count(), 1)
  // What the dashboard did not take is back in the field.
  const full = { type: 'error', text: 'Earlier messages are still being answered.', unsent: true }
  await page.route('**/api/chat/stream', r => r.fulfill({ body: JSON.stringify(full) + '\n' }), {
    times: 1,
  })
  await say('turn around')
  await page.locator('.notice').getByText(full.text).waitFor()
  assert.equal(await field.inputValue(), 'turn around')
  assert.equal(await said('turn around').count(), 0)
}

async function setupLive(page, service, click, menu) {
  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await menu('Settings')
  await page.locator('.sheet .row', { hasText: 'Understands your words' }).click()
  await page.getByRole('combobox', { name: 'Provider', exact: true }).selectOption('openai')
  await page.getByLabel('API key', { exact: true }).fill('test-fixture-key')
  await page.getByRole('textbox', { name: 'Model', exact: true }).fill('gpt-6.3-astra')
  await page.getByRole('combobox', { name: 'Reasoning effort' }).waitFor()
  await page.getByLabel('Processing speed').selectOption('fast')
  await click('Save agent')
  await page.locator('.row', { hasText: 'OpenAI' }).waitFor()
  await click('Close')
}

async function independent({ page, service, click, save, checkA11y, narrow, menu, row }) {
  await setupLive(page, service, click, menu)
  await page.evaluate(() =>
    fetch('/api/ducks', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: 'Sky', color: 'sky' }),
    }),
  )
  await menu('Agents')
  await row('Thinker')
  await row('Live interaction')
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
  await view.getByText(/Answer [0-9]+, from 16 pictures/).waitFor()
  await save('two-thinkers')
  await checkA11y('Two Thinkers')
  await tab('Sky').click()
  await view.getByText(/Answer [0-9]+, from 16 pictures/).waitFor()
  await click('Open Talk')
  await page.getByLabel('Live duck').selectOption('duck')
  await narrow()
  await click('End session')
  await page.getByText('Sky is live', { exact: true }).waitFor()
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

async function live({ page, service, click, save, checkA11y, until, halts, menu, row }) {
  await setupLive(page, service, click, menu)
  await menu('Agents')
  await row('Thinker')
  assert.equal(await page.getByLabel('Think every').inputValue(), '0')
  await row('Live interaction')
  const start = page.getByRole('button', { name: 'Start live interaction' })
  assert(await start.isDisabled())
  await page.getByRole('switch', { name: 'May gesture' }).click()
  assert.equal(await page.getByLabel('How often').inputValue(), '4')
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
  await page.getByText('Answer 2, from 16 pictures and sound').waitFor()
  await save('live-phone')
  await checkA11y('live phone')
  assert(await page.locator('.interaction').evaluate(e => e.scrollWidth <= e.clientWidth))
  await click('Open Talk')
  const conversation = page.getByRole('log', { name: 'Conversation' })
  await conversation.getByText('Hello again!').waitFor()
  const now = conversation.getByRole('region', { name: 'Duck, to itself' })
  await now.getByText('Duck, to itself: Wait for their hand.').waitFor()
  await save('reasoning-phone')
  await now.locator('summary').click()
  await now.getByText('Nobody is at the table.').waitFor()
  await now.getByRole('button', { name: 'Enlarge What it saw' }).waitFor()
  // The page scrolls to it a moment after it has opened.
  await page.waitForFunction(() => {
    const text = document.querySelector('.musing .tool-body').getBoundingClientRect()
    return text.top + 40 < document.querySelector('.messages').getBoundingClientRect().bottom
  })
  await save('reasoning-open-phone')
  await checkA11y('reasoning')
  await now.locator('summary').click()
  // A turn in which it did something looks like an answer of the chat: what it saw, its reasoning, its tools.
  const busy = conversation.locator('.message-row.thinker', { hasText: 'To itself: Go and get it.' })
  assert(
    await busy.locator('.chat-frame img').evaluate(img => img.decode().then(() => img.naturalWidth > 100)),
  )
  const how = busy.locator('.reasoning')
  assert(!(await how.getByText('Something blue lies there.').isVisible()), 'Folded up until somebody asks')
  await how.getByText('Its reasoning').click()
  await how.getByText('Something blue lies there.').waitFor()
  await how.getByText('Its reasoning').click()
  await busy.getByText('Turned its head').click()
  await busy.getByRole('paragraph').filter({ hasText: 'Turned 20° to the left' }).waitFor()
  await save('thinker-turn-phone')
  await checkA11y('a turn of the Thinker')
  await busy.getByText('Turned its head').click()
  await busy.getByText('Spoke up').waitFor()
  assert.equal(await conversation.locator('.message-row.thinker', { hasText: 'Hi there!' }).count(), 1)
  // Whoever reads further up stays there, until they want the newest again.
  await click('Jump to latest message')
  await conversation.locator('.message-row.telegram').getByText('Can Duck say hello?').waitFor()
  await conversation.locator('.message-row.voice').getByText('I see a wave.').waitFor()
  await until(s => !s.control.effect, 'Wait for the last motion before requesting a sound')
  await click('Speak')
  const call = page.getByRole('region', { name: 'Voice call' })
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
  await click('End call')
  await call.waitFor({ state: 'detached' })
  assert(
    await page
      .locator('.live-bar video')
      .evaluate(v => v.srcObject.getTracks().every(t => t.readyState === 'live')),
  )
  await halts(() => click('Stop duck'), 'Stop in the live bar')
  await page.locator('.live-bar').waitFor({ state: 'hidden' })
  assert(await page.locator('video[hidden]').evaluate(v => v.srcObject === null))
  await page.reload()
  await click('Talk')
  await conversation.getByText('Hello again!').waitFor()
  await switches({ page, click, save, checkA11y, menu, row })
}

/** The Thinker and the voice are one press away in every place, and it says what is on. */
async function switches({ page, click, save, checkA11y, row }) {
  const toggle = (name, state) =>
    page.locator('header').getByRole('switch', { name, exact: true, ...state })
  await click('Drive')
  // The first time leads to where it says what this costs.
  await toggle('Thinker', { checked: false }).click()
  await page.getByLabel('Think every').selectOption('15')
  assert.equal(
    await page.evaluate(async () => (await (await fetch('/api/agents')).json()).thinkers.duck.on),
    false,
  )
  await page.locator('.sheet').getByRole('switch').first().click()
  await toggle('Thinker', { checked: true, includeHidden: true }).waitFor()
  await page.keyboard.press('Escape')
  await page.getByRole('dialog').waitFor({ state: 'hidden' })
  await toggle('Thinker', { checked: true }).click()
  await toggle('Thinker', { checked: false }).click()
  await page.getByText('acts by itself now').waitFor()
  await save('switches')
  await checkA11y('the switches in the header')
  // Off again before its first look around, which would ask a model.
  await toggle('Thinker', { checked: true }).click()
  await toggle('Thinker', { checked: false }).waitFor()
  for (const [width, height] of [
    [1100, 800],
    [900, 700],
    [390, 844],
    [320, 640],
    [844, 390],
  ]) {
    await page.setViewportSize({ width, height })
    for (const name of ['Thinker', 'Voice']) {
      const box = await toggle(name).boundingBox()
      assert(box.x >= 0 && box.x + box.width <= width && box.width >= 40, `${name} fits at ${width}`)
    }
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
    await toggle('Voice').click({ trial: true })
    await page.getByRole('button', { name: 'Stop', exact: true }).first().click({ trial: true })
    await save(`switches-${width}`)
  }
  await page.setViewportSize({ width: 390, height: 844 })
  await checkA11y('the switches on a phone')
  await page.setViewportSize({ width: 1440, height: 900 })
}

/** Offered once, never in the way, and it never moves a real duck by itself. */
async function welcome({
  page,
  service,
  button,
  click,
  menu,
  save,
  checkA11y,
  until,
  halts,
  narrow,
  browser,
}) {
  const panel = page.getByRole('complementary', { name: 'Welcome' })
  const quiet = s => !s.control.effect && !s.control.busy && !s.control.driving
  await panel.getByRole('heading', { name: 'Meet Duck' }).waitFor()
  await save('welcome')
  await checkA11y('Welcome')
  assert(quiet(await service.state()), 'Nothing moves before somebody asks for it')
  await click('Skip')
  await panel.waitFor({ state: 'detached' })
  await page.reload()
  await button('Zoom in').waitFor()
  assert.equal(await panel.count(), 0, 'Offered once')

  await menu('Welcome')
  await page.setViewportSize({ width: 390, height: 844 })
  await still(page)
  await save('welcome-phone')
  await click('Say hello')
  await until(s => !quiet(s), 'The duck answers')
  await panel.getByRole('heading', { name: 'Nice to meet you' }).waitFor()
  assert.equal(await panel.locator('.row').count(), 4)
  await save('welcome-met')
  await checkA11y('Welcome on a phone')
  await halts(() => click('Stop'), 'Stop works during the welcome')
  await panel.getByRole('button', { name: /^Roam/ }).click()
  await page.locator('.map-view').waitFor()
  await click('Close panel')
  await menu('Welcome')
  await page.locator('button.primary:has-text("Say hello"):enabled').waitFor()
  await narrow()

  // Opening a place is as good as skipping.
  await page.evaluate(() => localStorage.removeItem('duck-welcomed'))
  await page.setViewportSize({ width: 390, height: 844 })
  await page.reload()
  await panel.waitFor()
  await click('Talk')
  assert((await page.locator('#ask').boundingBox()).height > 20, 'The field was hidden until now')
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.reload()
  await button('Zoom in').waitFor()
  assert.equal(await panel.count(), 0)

  const other = await browser.newPage()
  const home = await bridge(other, 'lab')
  try {
    await other.goto(home.origin)
    await other.getByLabel('Owner token').fill(home.owner)
    await other.getByRole('button', { name: 'Sign in', exact: true }).click()
    await other.getByText(/Its motion is off/).waitFor()
    assert.equal(await other.getByRole('button', { name: 'Say hello' }).count(), 0)
    await other.screenshot({ path: output + '/welcome-real.png' })
    assert(quiet(await home.state()) && !(await home.state()).control.armed, 'It waits for the owner')
    await other.getByRole('button', { name: 'Switch motion on' }).click()
    await other.getByRole('button', { name: 'Say hello' }).click()
    await other.getByRole('heading', { name: 'Nice to meet you' }).waitFor()
  } finally {
    await other.close()
    await home.close()
  }
}

/** Space and B on a gamepad stop every duck, whatever is open, and never take a space from a text. */
async function stop({ page, service, button, click, menu, about, until, halts, openMenu }) {
  const stops = []
  page.on('request', r => {
    if (r.url().endsWith('/api/control/stop')) stops.push(r.postDataJSON())
  })
  const expect = async (count, source, note, act) => {
    const before = stops.length
    await act()
    await wait(200)
    const sent = stops.slice(before)
    assert.equal(sent.length, count, note)
    for (const one of sent) assert.deepEqual([one.source, one.ducks], [source, []], note)
  }
  const space = note => expect(1, 'space key', note, () => page.keyboard.press('Space'))
  const quiet = (note, act = () => page.keyboard.press('Space')) => expect(0, '', note, act)
  const both = (note, act) => halts(act, note, ['duck', 'sky'])
  const on = label => button(label).getAttribute('aria-pressed')
  await button('Zoom in').waitFor()
  await about('Add a duck')
  await simulated(page)
  await page.getByLabel('Name', { exact: true }).fill('Sky')
  await click('Add duck')
  await page.locator('.duck-card').nth(1).waitFor()

  await page.locator('.top').click({ position: { x: 5, y: 5 } })
  await both('Space at home', () => space('Nothing is open'))
  for (const place of ['Drive', 'Teach', 'Roam']) {
    await click(place)
    await space(place + ' is open, and its button was the last thing clicked')
    assert.equal(await on(place), 'true', 'Space does not press the button again')
  }
  await click('Drive')
  await exact(page)
  await page.getByLabel('Head turn').click()
  await space('A slider was used')
  await page.locator('button[aria-label="Forward"]:enabled').waitFor()
  await button('Close panel').focus()
  await page.keyboard.press('Shift+Tab')
  await page.keyboard.press('Tab')
  await page.keyboard.down('w')
  await until(s => s.control.driving, 'Driving')
  await space('While driving it stops even with a button in focus')
  await page.keyboard.up('w')
  await quiet('Somebody who goes there with Tab presses the button')
  assert.equal(await on('Drive'), 'false')

  await about()
  await space("The duck's own panel is open")
  await click('Talk')
  await quiet('A space in a message', () => page.keyboard.type('a b '))
  assert.equal(await page.locator('#ask').inputValue(), 'a b ')
  await page.locator('#ask').fill('')
  await page.getByRole('heading', { name: 'Talk' }).click()
  await space('Talk is open, and nobody types')
  await menu('Welcome')
  await space('The welcome is open')

  const dialog = page.getByRole('dialog')
  await openMenu()
  const search = page.locator('input[aria-label="Search dashboard"]:focus')
  await search.waitFor()
  await quiet('A space in the search', () => page.keyboard.type('a b'))
  assert.equal(await search.inputValue(), 'a b')
  await dialog.getByRole('heading').first().click()
  await space('The menu is open')
  await page.keyboard.press('Escape')
  await space('The menu was closed with Escape')
  assert.equal(await dialog.count(), 0)
  for (const name of ['Settings', 'Runs', 'Agents']) {
    await menu(name)
    await space(name + ' is open')
    assert(await dialog.isVisible(), 'It stays open')
    await click('Close')
  }

  await page.evaluate(() => {
    const pad = {
      connected: true,
      mapping: 'standard',
      axes: [0, 0, 0, 0],
      buttons: [{}, { pressed: false }],
    }
    window.press = pressed => (pad.buttons[1] = { pressed })
    navigator.getGamepads = () => [null, pad]
  })
  const b = note =>
    expect(1, 'gamepad', note, async () => {
      await page.evaluate(() => window.press(true))
      await wait(200)
      await page.evaluate(() => window.press(false))
    })
  await b('B with nothing open')
  await menu('Settings')
  await b('B with a dialog open')
  await click('Close')
  await menu('Team arena')
  await page.locator('.arena').waitFor()
  await both('Space in the arena', () => space('The team arena is open'))
  await click('Orbit')
  await space('The arena again, after a click in it')
  await b('B in the arena')
  await page.keyboard.press('Escape')
}

/** Shows the sliders of the head and the body. */
const exact = page => page.locator('.pose details:not([open]) > summary').click()

/** The stick for a thumb, on a real duck: every way a hold can end, and nothing goes on from a finger left over. */
async function stick({ page, service, button, click, save, checkA11y, until, halts }) {
  const cdp = await page.context().newCDPSession(page)
  const plate = page.locator('.stick')
  const touch = (type, ...points) =>
    cdp.send('Input.dispatchTouchEvent', {
      type: 'touch' + type,
      touchPoints: points.map(([x, y], id) => ({ x, y, id })),
    })
  /** A place on the stick, in shares of its radius from the middle, right and up. */
  const spot = async (right, up) => {
    await still(page)
    const { x, y, width } = await plate.boundingBox()
    return [x + (width / 2) * (1 + right), y + (width / 2) * (1 - up)]
  }
  const stands = async note => {
    await until(s => !s.control.driving && s.move.applied.every(v => v === 0), note)
    await page.waitForFunction(() => !document.querySelector('.stick.held'))
  }
  const walk = async (note = 'It walks') => {
    await page.locator('.stick:not(.off)').waitFor()
    await touch('Start', await spot(0, 0))
    await touch('Move', await spot(0, 0.7))
    await until(s => s.control.driving && s.move.applied[0] > 0, note)
    assert.equal(await page.locator('.stick.held').count(), 1)
  }
  /** Ends a walk by `act`. The finger stays where it is and moves on, and that must not walk again. */
  const ends = async (note, act, { back = async () => {}, lifted = false } = {}) => {
    await walk(note + ': it walks first')
    const further = [await spot(0, 0.6), await spot(0.2, 0.5)]
    await act()
    await stands(note)
    if (!lifted) {
      const sent = service.drives()
      for (const place of further) await touch('Move', place)
      await wait(250)
      assert.equal(service.drives(), sent, note + ': the finger that is left over drives nothing')
      await touch('End')
    }
    await back()
    await stands(note + ', afterwards')
  }

  await page.getByLabel('Owner token').fill(service.owner)
  await click('Sign in')
  await click('Drive')

  // A real duck that stays still says so where the stick will be, and nothing else pretends to work.
  await button('Switch motion on').waitFor()
  assert.equal(await plate.count(), 0)
  assert(await reachable(button('Switch motion on')))
  await save('stick-locked')
  await checkA11y('stick, motion off')
  const before = service.drives()
  await click('Switch motion on')
  await page.locator('.stick:not(.off)').waitFor()
  await page.getByRole('switch', { name: 'Motion', exact: true, checked: true }).waitFor()
  assert.equal(service.drives(), before)
  await save('stick')
  await checkA11y('stick')

  // Everything a thumb needs is in the low sheet, above the navigation, on small phones too.
  for (const [width, height] of [
    [320, 568],
    [375, 667],
    [390, 844],
  ]) {
    await page.setViewportSize({ width, height })
    const bar = await page.locator('.places').boundingBox()
    for (const thing of [plate, button('Step left'), button('Step right'), button('Sit down')]) {
      const box = await (await still(page), thing).boundingBox()
      assert(box.width >= 44 && box.height >= 44, 'Large enough at ' + width)
      assert(
        box.x >= 0 && box.x + box.width <= width && box.y + box.height <= bar.y,
        'In sight at ' + width,
      )
      if (thing !== plate) assert(await reachable(thing))
    }
  }

  // Stop hears the finger that comes down: beside a palm on the screen, sliding, or tapping. Each counts once.
  const middle = async thing => {
    const { x, y, width, height } = await (await still(page), thing).boundingBox()
    return [x + width / 2, y + height / 2]
  }
  const stops = async () => {
    await wait(300)
    return (await service.asked()).filter(([method]) => method === 'robot.stop').length
  }
  const red = page.locator('.top .stop')
  const [x, y] = await middle(red)
  const palm = await middle(page.getByRole('heading', { name: 'Drive', exact: true }))
  await stops()
  await touch('Start', palm)
  await touch('Start', palm, [x, y])
  assert.equal(await stops(), 1, 'Stop works while a palm rests on the screen')
  await touch('End')
  await touch('Start', [x - 12, y])
  await touch('Move', [x + 13, y])
  assert.equal(await stops(), 1, 'Stop works for a finger that slides')
  await touch('End')
  await page.touchscreen.tap(x, y)
  assert.equal(await stops(), 1, 'One tap is one Stop')
  await red.focus()
  await page.keyboard.press('Enter')
  assert.equal(await stops(), 1, 'Enter on it is one Stop too')
  await page.locator('.stick:not(.off)').waitFor()

  // In the menu, a thumb finds Stop where it is on the page.
  for (const size of [
    { width: 390, height: 844 },
    { width: 844, height: 390 },
  ]) {
    await page.setViewportSize(size)
    const [at, on] = await middle(red)
    await page.getByRole('button', { name: /^Menu/ }).click()
    const inside = page.getByRole('dialog').getByRole('button', { name: 'Stop', exact: true })
    const box = await (await still(page), inside).boundingBox()
    assert(at > box.x && at < box.x + box.width && on > box.y && on < box.y + box.height, 'Stop stays put')
    // It is where the menu's button was, and the second press of a double-click must not close it again.
    await wait(600)
    await page.getByRole('dialog').getByRole('button', { name: 'Close' }).click()
    await page.getByRole('dialog').waitFor({ state: 'detached' })
  }
  await page.setViewportSize({ width: 390, height: 844 })

  // A finger that scrolls over a slider moves the panel and not the head. One that slides it does.
  await page.getByText('Exact values').click()
  const turn = page.getByRole('slider', { name: 'Head turn' })
  await turn.scrollIntoViewIfNeeded()
  const [tx, ty] = await middle(turn)
  const looks = async () => (await service.asked()).filter(([method]) => /head|look/i.test(method)).length
  const was = await turn.inputValue()
  await looks()
  await touch('Start', [tx + 70, ty])
  for (const up of [6, 20, 50, 90]) await touch('Move', [tx + 70, ty - up])
  await touch('End')
  await wait(500)
  assert.equal(await turn.inputValue(), was, 'Scrolling over a slider leaves it')
  assert.equal(await looks(), 0, 'and tells the duck nothing')
  await turn.scrollIntoViewIfNeeded()
  const [rx, ry] = await middle(turn)
  await touch('Start', [rx, ry])
  for (const right of [6, 20, 45]) await touch('Move', [rx + right, ry])
  await touch('End')
  await until(s => Math.abs(s.head?.[2] ?? 0) > 0.2, 'Sliding it turns the head')
  await click('Center')
  await page.getByText('Exact values').click()
  await page.locator('.stick').scrollIntoViewIfNeeded()

  // Resting in the middle is nothing. From there up walks, further out faster, and to the side turns.
  await touch('Start', await spot(0, 0))
  await wait(250)
  assert.equal(service.drives(), before, 'A thumb that rests on the stick drives nothing')
  await touch('Move', await spot(0, 0.25))
  await until(s => s.move.applied[0] > 0 && s.move.applied[0] < 0.15, 'A small push walks slowly')
  await touch('Move', await spot(0, 0.9))
  await until(s => Math.abs(s.move.applied[0] - 0.3) < 0.001, 'The rim walks at the chosen speed')
  await save('stick-held')
  await touch('Move', await spot(0.5, 0.5))
  await until(s => s.move.applied[0] > 0 && s.move.applied[2] < 0, 'Between the two it walks a curve')
  await touch('Move', await spot(-0.6, 0))
  await until(s => s.move.applied[0] === 0 && s.move.applied[2] > 0, 'To the left it turns left')
  await touch('Move', await spot(0, 0))
  await until(s => !s.control.driving, 'Back in the middle it stands')
  await touch('Move', await spot(0, -0.6))
  await until(s => s.move.applied[0] < 0, 'The same finger may go on, backward')
  await touch('End')
  await stands('Letting go stops')
  await touch('Start', await spot(0, 0.75))
  await until(s => s.move.applied[0] > 0.2, 'Pressing the arrow walks at once')
  await touch('End')
  await stands('And letting go stops')

  await ends('Lifting the finger', () => touch('End'), { lifted: true })
  await ends('The system takes the finger', () => touch('Cancel'), { lifted: true })
  await ends('Sliding off, far away', async () => touch('Move', await spot(0, 2.4)))
  const picture = [195, 200]
  await ends('A second finger on the picture', async () => touch('Start', await spot(0, 0.7), picture))
  await ends('A second finger on the stick', async () =>
    touch('Start', await spot(0, 0.7), await spot(0.5, 0)),
  )
  await ends('The window loses the focus', () =>
    page.evaluate(() => void window.dispatchEvent(new Event('blur'))),
  )
  await ends(
    'The page is hidden',
    () =>
      page.evaluate(() => {
        Object.defineProperty(document, 'hidden', { value: true, configurable: true })
        document.dispatchEvent(new Event('visibilitychange'))
      }),
    {
      back: () =>
        page.evaluate(() => {
          delete document.hidden
          document.dispatchEvent(new Event('visibilitychange'))
        }),
    },
  )
  await ends(
    'The browser forgets to say that the finger is gone',
    () => page.evaluate(() => (document.querySelector('.stick').hasPointerCapture = () => false)),
    { back: () => page.evaluate(() => delete document.querySelector('.stick').hasPointerCapture) },
  )
  await ends('Space', () => page.keyboard.press('Space'))
  await ends('Somebody else presses Stop', () =>
    page.evaluate(() =>
      fetch('/api/control/stop', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ ducks: [], source: 'button' }),
      }).then(r => r.json()),
    ),
  )
  await ends('The menu opens', () => page.keyboard.press('Control+k'), {
    back: async () => {
      await page.keyboard.press('Escape')
      await page.getByRole('dialog').waitFor({ state: 'detached' })
    },
  })
  await ends('The panel closes', () => page.keyboard.press('Escape'), { back: () => click('Drive') })
  await ends(
    'A text field takes the focus',
    () =>
      page.evaluate(() => {
        window.field = document.body.appendChild(document.createElement('input'))
        window.field.focus()
      }),
    { back: () => page.evaluate(() => window.field.remove()) },
  )
  await ends('The phone is turned', () => page.setViewportSize({ width: 844, height: 390 }), {
    back: () => page.setViewportSize({ width: 390, height: 844 }),
  })
  await ends('It falls', () => service.fall(), {
    back: async () => {
      await click('Get up')
      await until(s => !s.control.blocked, 'It gets up')
      await page.locator('.stick:not(.off)').waitFor()
    },
  })
  await ends('The connection is silent', () => service.silence(true), {
    back: async () => {
      await page.locator('.lost').waitFor()
      service.silence(false)
      await page.locator('.lost').waitFor({ state: 'detached' })
      await page.locator('.stick:not(.off)').waitFor()
    },
  })
  await ends('The connection breaks', () => Promise.all([service.cut(), page.locator('.lost').waitFor()]), {
    back: async () => {
      await page.locator('.lost').waitFor({ state: 'detached' })
      await page.locator('.stick:not(.off)').waitFor()
    },
  })

  // By the camera it walks only while there is a picture.
  await click('Camera')
  await page.locator('.video[width="480"]').waitFor()
  await ends('The camera picture is gone', () => service.camera(false), {
    back: async () => {
      await page.getByText('No picture from the camera').waitFor()
      await save('stick-blind')
      await service.camera(true)
      await page.locator('.stick:not(.off)').waitFor()
    },
  })

  // A duck that goes away ends the walk, and the panel and the picture say what to do.
  await ends('The duck goes offline', () => service.away(true), {
    back: async () => {
      const notice = page.locator('.notices .notice')
      await notice.getByText('Offline').waitFor()
      await notice.getByText('Is it still switched on and near its Wi-Fi?').waitFor()
      await page.locator('.viewer-status').getByText('is offline').waitFor()
      assert.equal(await button('Switch motion on').count(), 0)
      await save('stick-offline')
      service.away(false)
      await page.locator('.stick:not(.off)').waitFor()
    },
  })

  // A step to the side is held too, and one finger drives there as well.
  const step = async () => {
    const { x, y, width, height } = await button('Step left').boundingBox()
    return [x + width / 2, y + height / 2]
  }
  await touch('Start', await step())
  await until(s => s.move.applied[1] > 0, 'It steps to the left')
  await touch('Start', await step(), picture)
  await stands('A second finger ends a step')
  await touch('End')
  const [across, along] = await step()
  await touch('Start', [across, along])
  await until(s => s.move.applied[1] > 0, 'It steps again')
  await touch('Move', [across + 20, along])
  await wait(250)
  assert((await service.state()).control.driving, 'A finger that only drifts goes on')
  await touch('Move', [across, along - 130])
  await stands('Sliding off a step ends it')
  await touch('Move', [across, along])
  await wait(250)
  await stands('And coming back does not start it again')
  await touch('End')

  // Sitting, the stick waits and the way to stand up stands out.
  await click('Sit down')
  await until(s => s.seat && !s.control.effect, 'It sits')
  await page.locator('.stick.off').waitFor()
  await save('stick-sitting')
  await touch('Start', await spot(0, 0.7))
  await wait(250)
  await until(s => !s.control.driving, 'A sitting duck does not walk')
  await touch('End')
  await click('Stand up')
  await until(s => s.seat === false && !s.control.effect, 'It stands')

  // On its side the picture is everywhere, and the stick floats over it.
  await page.setViewportSize({ width: 844, height: 390 })
  await still(page)
  const video = await page.locator('.video').boundingBox()
  assert.deepEqual([video.x, video.width], [0, 844], 'The picture takes the whole width')
  await walk('It walks with the stick over the picture')
  await save('stick-side')
  assert(await reachable(button('Stop')))
  await touch('End')
  await stands('Letting go stops there too')
  await checkA11y('stick over the picture')
  await click('Make panel larger')
  await page.getByRole('heading', { name: 'Expressions' }).waitFor()
  await walk('It walks beside the picture')
  await touch('End')
  await click('Make panel smaller')
  await page.setViewportSize({ width: 390, height: 844 })

  // Leaving the page says nothing, so the duck stops by itself.
  await walk()
  await page.goto(service.origin + '/api/auth/status')
  await until(s => !s.control.driving, 'A page that is gone does not drive')
}

/** After an update everybody goes on where they were, and is told. */
async function update({ page, service, button, click, save, checkA11y }) {
  const news = page.getByText('Your dashboard was updated.')
  const place = page.locator('.panel').getByRole('heading', { name: 'Roam', exact: true })
  await button('Zoom in').waitFor()
  assert(!page.url().includes('#'), 'The link that signs in leaves the address bar')
  await click('Drive')
  await page.getByLabel('Ask Duck').fill('Half a mess')
  await page.keyboard.press('Escape')
  await click('Roam')
  await place.waitFor()
  await service.cut()
  await page.locator('.lost').waitFor()
  await page.locator('.lost').waitFor({ state: 'hidden' })
  assert.equal(await news.count(), 0, 'A connection that broke is no update')

  // The new version has another script. The page that is open finds out when it connects again.
  let asked = 0
  await page.route(service.origin + '/', async route => {
    if (route.request().resourceType() === 'document') return route.fallback()
    asked++
    return route.fulfill({
      contentType: 'text/html',
      body: '<script type="module" crossorigin src="/assets/index-new.js"></script>',
    })
  })
  const loaded = page.waitForEvent('load')
  await service.cut()
  await loaded
  await news.waitFor()
  assert.equal(asked, 1)
  assert.equal(await page.getByLabel('Owner token').count(), 0, 'Nobody has to sign in again')
  await place.waitFor()
  assert.equal(await page.getByLabel('Ask Duck').inputValue(), 'Half a mess')
  await save('updated')
  await checkA11y('updated')
  await page.unroute(service.origin + '/')
  await page.reload()
  await button('Zoom in').waitFor()
  assert.equal(await news.count(), 0, 'It is said once')
}

/** The panel is a sheet over the picture on a phone and a column beside it on a laptop. */
async function sheet({ page, service, button, click, save, checkA11y, until, halts, about }) {
  const box = selector => page.locator(selector).first().boundingBox()
  const at = async selector => {
    await still(page)
    return box(selector)
  }
  const drag = async (from, to) => {
    const head = await at('.panel:not([hidden]) .panel-head')
    // From within the title, whatever the width of the font.
    const x = head.x + 40
    await page.mouse.move(x, head.y + from)
    await page.mouse.down()
    // No hand pulls quite straight.
    for (let i = 1; i <= 6; i++) await page.mouse.move(x + i * 4, head.y + from + (to * i) / 6)
    await page.mouse.up()
    await still(page)
  }
  await button('Zoom in').waitFor()
  const rest = await at('.twin')
  for (const place of ['Drive', 'Talk', 'Teach', 'Duck']) {
    if (place === 'Duck') await about()
    else await click(place)
    const [panel, twin, field] = [
      await at('.panel:not([hidden])'),
      await at('.twin'),
      await box('.composer'),
    ]
    assert(panel.x >= twin.x + twin.width - 1, place + ' stands beside the picture')
    assert.equal(twin.y, rest.y, 'The picture keeps its height')
    assert.equal(twin.height, rest.height)
    assert(field.width > 200, 'The text field stays')
    assert.equal(await button('Make panel larger').isVisible(), false)
  }
  await click('Close panel')
  await page.setViewportSize({ width: 390, height: 760 })
  await click('Drive')
  const low = await at('.panel:not([hidden])')
  const twin = await box('.twin')
  assert(low.height < 360 && twin.height > 240 && twin.width > 380, 'The duck stays large')
  await click('Make panel larger')
  const high = await at('.panel:not([hidden])')
  assert(high.height > low.height + 150)
  assert.deepEqual(await box('.twin'), twin, 'Only the sheet moves')
  await save('sheet-tall')
  await checkA11y('Tall sheet')
  await click('Make panel smaller')
  assert.equal((await at('.panel:not([hidden])')).height, low.height)
  await drag(20, -160)
  assert.equal((await at('.panel:not([hidden])')).height, high.height, 'Dragging up makes it tall')
  await drag(20, 90)
  assert.equal(await page.evaluate(() => String(getSelection())), '', 'Dragging selects no text')
  assert.equal((await at('.panel:not([hidden])')).height, low.height, 'Dragging down makes it low')
  await drag(20, 220)
  assert.equal(await button('Drive').getAttribute('aria-pressed'), 'false', 'Dragging far down closes it')
  assert(!(await service.state()).control.driving)

  // What somebody writes goes with them, and an open keyboard takes nothing away.
  await page.getByLabel('Ask Duck').fill('Look left')
  await page.locator('.agent.panel').waitFor()
  assert.equal(await page.getByLabel('Ask Duck').inputValue(), 'Look left')
  await page.evaluate(() => {
    Object.defineProperty(visualViewport, 'height', { value: 420, configurable: true })
    visualViewport.dispatchEvent(new Event('resize'))
  })
  const field = await at('.composer')
  const stop = await box('.stop')
  assert(
    field.y + field.height <= 420 && field.y > stop.y + stop.height,
    'The field stands above the keyboard',
  )
  await save('sheet-keyboard')
  await page.evaluate(() => {
    delete visualViewport.height
    visualViewport.dispatchEvent(new Event('resize'))
  })
  await page.keyboard.press('Escape')

  // A phone on its side, and the smallest phone.
  for (const [width, height] of [
    [844, 390],
    [320, 568],
  ]) {
    await page.setViewportSize({ width, height })
    for (const place of ['Drive', 'Talk', 'Teach', 'Roam']) {
      if ((await button(place).getAttribute('aria-pressed')) === 'false') await click(place)
      for (const selector of [
        '.stop',
        '.menu-open',
        '#to-Duck',
        '.panel:not([hidden]) [aria-label="Close panel"]',
      ]) {
        await still(page)
        const seen = await page.locator(selector).evaluate(el => {
          const { x, y, width, height } = el.getBoundingClientRect()
          return (
            Math.min(width, height) >= 40 &&
            el.contains(document.elementFromPoint(x + width / 2, y + height / 2))
          )
        })
        assert(seen, selector + ' in ' + place + ' at ' + width)
      }
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width)
    }
    await click('Close panel')
  }
  await until(s => !s.control.driving, 'Nothing drives')
}

// Teach: what the duck can do, seen before it is done, and combos of it.
async function teach({ page, service, button, click, save, checkA11y, until, halts, narrow }) {
  await button('Zoom in').waitFor()
  await click('Teach')
  const tile = page.locator('.move-list button').first()
  const name = await tile.locator('b').innerText()
  const bar = page.locator('.viewer > .replay')
  const before = service.drives()
  await tile.click()
  await bar.getByText('Rehearsal', { exact: true }).waitFor()
  await page.getByRole('heading', { name }).waitFor()
  await page.getByText(/in the rehearsal/).waitFor()
  assert(!(await service.state()).control.effect, 'Looking at a move does not run it')
  await save('move')
  await checkA11y('a move')
  await page.keyboard.press('Escape')
  await bar.waitFor({ state: 'detached' })
  assert(await tile.evaluate(el => el === document.activeElement), 'Back leads to where one was')

  await tile.click()
  await bar.waitFor()
  await click('Do it')
  await until(s => s.control.effect, 'The duck does the move')
  await bar.waitFor({ state: 'detached' })
  await until(s => !s.control.effect && s.policy === 'stand', 'The move ends, and it stands again')
  await click('Rehearsal')
  await bar.waitFor()
  await click('Back to live')
  await bar.waitFor({ state: 'detached' })
  await click('Rehearsal')
  await bar.waitFor()
  await click('Drive')
  await bar.waitFor({ state: 'detached' })
  await click('Teach')
  await tile.waitFor()

  // A combo is pressed together, and End is one press away.
  await click('Walk')
  await click('Add Walk forward, 1 s')
  await click('Pose')
  for (let i = 0; i < 5; i++) await click('Add Wait, 1 s')
  await page.locator('.combo').scrollIntoViewIfNeeded()
  await save('combo-steps')
  await checkA11y('a combo')
  assert.equal(service.drives(), before, 'Putting a combo together moves nothing')
  await click('Play combo')
  await page.getByRole('list', { name: 'Running combo' }).getByText('Walk forward, 1 s').waitFor()
  await halts(() => click('End'), 'End stops the combo')
  await click('Clear')
  await page.locator('.chips').waitFor({ state: 'detached' })
  await narrow()
  for (const [key, width, height] of [
    ['teach-small', 320, 568],
    ['teach-side', 844, 390],
  ]) {
    await page.setViewportSize({ width, height })
    await tile.click()
    await bar.waitFor()
    await still(page)
    const [play, stage] = [await button('Do it').boundingBox(), await bar.boundingBox()]
    assert(play.y + play.height < height && stage.x + stage.width <= width, 'It fits at ' + width)
    await save(key)
    await click('Moves')
  }

  // What lies on its back on the way and gets up again did not stay up. The duck learns it, and its tile says so.
  await page.setViewportSize({ width: 1440, height: 900 })
  await click('Find moves')
  await click('All moves')
  await page.getByLabel('Search moves').fill('chirp')
  await click('Rehearse Chirp by other')
  await page
    .locator('.policy-row .warn')
    .getByText('It tipped over in the rehearsal, and got up again.')
    .waitFor()
  await click('Teach Duck Chirp by other')
  await page.getByText(/learned .*It tipped over in the rehearsal, and got up again/).waitFor()
  await click('Close')
  const chirp = page.locator('.move-list button', { hasText: 'Chirp' })
  await chirp.getByText('Tips over').waitFor()
  await save('moves-tips-over')
  await checkA11y('a move that tips over')
  await chirp.click()
  await page.getByText(/A fall can break a real duck/).waitFor()
  await click('Do it')
  await until(s => s.control.effect, 'A simulated duck does it without a question')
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
if (!suite || suite === 'local') await run('local', local)
if (!suite || suite === 'update') await run('update', update)
if (!suite || suite === 'welcome') await run('welcome', welcome)
if (!suite || suite === 'sheet') await run('sheet', sheet)
if (!suite || suite === 'stop') await run('stop', stop)
if (!suite || suite === 'teach') await run('teach', teach)
if (!suite || suite === 'stick') await run('stick', stick)
// A name that nobody knows would look like a pass.
assert(ran, 'There is no suite called ' + suite)
