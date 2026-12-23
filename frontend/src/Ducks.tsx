import { useEffect, useState } from 'preact/hooks'
import { api, err, fmt, titleCase, type DuckSettings, type Mode } from './api'
import { Icon } from './icons'
import { colors, type Shell } from './model'
import { shell } from './Settings'
import { Choice, Group, Page, Row, sure, Toggle, useUnsaved } from './sheet'
import type { Flock } from './useFlock'

type Draft = { name: string; color: Shell; mode: Mode; host: string; allow_motion: boolean }
type Wrong = { name?: string; host?: string; setup?: string }
type Step = 'kind' | 'link' | 'name' | 'joining'

const blank: Draft = { name: '', color: 'cream', mode: 'robot', host: '', allow_motion: true }
const code = /(?:^|[^\w])md1:([\w-]{1,128}):[\da-f]{64}(?![\da-f])/i
/** People paste an address the way their browser shows it. */
const bare = (host: string) =>
  host
    .trim()
    .replace(/^\w+:\/\//, '')
    .replace(/[/:].*$/, '')

async function scan(file: File) {
  if (file.size > 16_000_000) throw new Error('Choose a photo under 16 MB')
  const frame = await createImageBitmap(file)
  const scale = Math.min(1, 2000 / Math.max(frame.width, frame.height))
  const canvas = document.createElement('canvas')
  canvas.width = frame.width * scale
  canvas.height = frame.height * scale
  const ctx = canvas.getContext('2d')!
  ctx.drawImage(frame, 0, 0, canvas.width, canvas.height)
  frame.close()
  const pixels = ctx.getImageData(0, 0, canvas.width, canvas.height)
  const { default: decode } = await import('jsqr')
  const found = decode(pixels.data, pixels.width, pixels.height)?.data.match(code)
  if (!found) throw new Error('No setup code found in that picture. Go closer and hold the card straight.')
  return found[0].slice(found[0].indexOf('md1:'))
}

/** What the dashboard sees while it looks for a real duck, and what to do when it finds none. */
function Joining({
  robot,
  id,
  name,
  host,
  fix,
  care,
  again,
  done,
}: {
  robot: Flock
  id: string
  name: string
  host: string
  fix: () => void
  care: () => void
  again?: () => void
  done: () => void
}) {
  const [refused, setRefused] = useState(false)
  const [patient, wait] = useState(true)
  const duck = robot.ducks.find(d => d.id === id)
  const online = !!duck?.online
  useEffect(() => {
    if (online) return
    let live = true
    let timer = 0
    const patience = window.setTimeout(() => wait(false), 9000)
    // The management link tells a wrong code from a duck that is not there.
    async function look() {
      const { why } = await api<{ why: string }>('firmware/' + id).catch(() => ({ why: '' }))
      if (!live) return
      setRefused(why.startsWith('Cannot authenticate'))
      timer = window.setTimeout(look, 4000)
    }
    if (host) void look()
    return () => {
      live = false
      clearTimeout(timer)
      clearTimeout(patience)
    }
  }, [online, id, host])
  if (online)
    return (
      <>
        <div class="joining" role="status">
          <Icon name="check" size={34} />
          <h3>
            {name} is connected. Battery {fmt(duck.health.battery?.percent, '%')}.
          </h3>
          <p>
            It stays still for now. To move it, open Drive and choose <b>Enable controls</b>.
          </p>
        </div>
        <div class="foot">
          {again && (
            <button class="secondary" onClick={again}>
              Add another
            </button>
          )}
          <button class="primary" onClick={done}>
            Done
          </button>
        </div>
      </>
    )
  if (!host)
    return (
      <>
        <div class="joining" role="status">
          <Icon name="wifi" size={34} />
          <h3>{name} needs your Wi-Fi next</h3>
          <p>
            It has no address yet. Keep it close to the dashboard’s computer and join it to your network
            over Bluetooth.
          </p>
        </div>
        <div class="foot">
          <button class="secondary" onClick={done}>
            Later
          </button>
          <button class="primary" onClick={care}>
            Set up Wi-Fi
          </button>
        </div>
      </>
    )
  if (patient && !refused)
    return (
      <div class="joining" role="status">
        <span class="seeking" />
        <h3>Looking for {name}…</h3>
        <p>At {host}. This takes a few seconds.</p>
      </div>
    )
  return (
    <>
      <div class="joining" role="status">
        <Icon name="alert" size={34} />
        {refused ? (
          <>
            <h3>The setup code does not fit</h3>
            <p>A duck answers at {host}, but not to this code.</p>
            <ul>
              <li>Is this the card of this duck? Every duck has its own code.</li>
              <li>With several ducks, is {host} the right one?</li>
            </ul>
          </>
        ) : (
          <>
            <h3>No answer from {name}</h3>
            <p>Nothing answers at {host} yet. The dashboard keeps trying.</p>
            <ul>
              <li>Is the duck switched on? It needs about a minute to start.</li>
              <li>Is it on the same network as the dashboard?</li>
              <li>Is the address right? Your router’s list of devices shows it.</li>
              <li>Is another app showing its camera? Close that one.</li>
            </ul>
          </>
        )}
      </div>
      <div class="foot">
        <button class="secondary" onClick={done}>
          Keep it
        </button>
        <button class="primary" onClick={fix}>
          {refused ? 'Change the code' : 'Check the address'}
        </button>
      </div>
    </>
  )
}

export function DuckForm({
  robot,
  id,
  preview,
  done,
  notify,
  care,
}: {
  robot: Flock
  /** The duck to change. Empty to add one. */
  id: string
  preview: boolean
  done: () => void
  notify: (text: string) => void
  care: (id: string) => void
}) {
  const fresh: Draft = { ...blank, mode: preview ? 'sim' : 'robot' }
  const [draft, setDraft] = useState(fresh)
  const [ducks, setDucks] = useState<DuckSettings[]>([])
  const [bluetooth, setBluetooth] = useState(false)
  const [setup, setSetup] = useState('')
  const [step, setStep] = useState<Step>(preview || id ? 'name' : 'kind')
  // The duck this form is about, once there is one.
  const [mine, setMine] = useState(id)
  const [wrong, setWrong] = useState<Wrong>({})
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const saved = ducks.find(d => d.id === mine)
  const real = draft.mode === 'robot'
  const set = (change: Partial<Draft>) => {
    setDraft(old => ({ ...old, ...change }))
    setWrong({})
  }
  const typed = saved
    ? !!setup || (Object.keys(blank) as (keyof Draft)[]).some(key => draft[key] !== saved[key])
    : !!(draft.name || draft.host || setup)
  useUnsaved(
    !typed || step === 'joining' ? '' : saved ? 'Close without saving?' : 'Close without adding this duck?',
  )
  async function load() {
    const answer = await api<{ bluetooth: boolean; ducks: DuckSettings[] }>('ducks')
    setBluetooth(answer.bluetooth)
    setDucks(answer.ducks)
    return answer.ducks
  }
  useEffect(() => {
    void load()
      .then(ducks => {
        if (!id) return
        const duck = ducks.find(d => d.id === id)
        if (!duck) throw new Error('That duck is not on this dashboard')
        const { name, color, mode, host, allow_motion } = duck
        setDraft({ name, color, mode, host, allow_motion })
      })
      .catch(e => setError(err(e)))
  }, [id])
  async function run(job: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await job()
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  function refuse(problem: Wrong) {
    setWrong(problem)
    const first = (['name', 'host', 'setup'] as const).find(key => problem[key])
    if (first) document.getElementById('duck-' + first)?.focus()
    return !first
  }
  function linked() {
    const host = bare(draft.host)
    const found = setup.match(code)
    const other = found && ducks.find(d => d.id !== mine && d.robot_id === found[1])
    setDraft(old => ({ ...old, host }))
    return refuse({
      host:
        !host && bluetooth
          ? ''
          : !host
            ? 'Enter the duck’s address.'
            : /^[a-z\d][a-z\d.-]*$/i.test(host) && !host.includes('..')
              ? ''
              : 'That is no address. It looks like duck-2.local or 192.168.1.42.',
      setup: found
        ? other
          ? `That is the code of ${other.name}, which is here already.`
          : ''
        : setup.trim()
          ? 'Part of the code is missing. Paste the whole setup code, from md1: to the end.'
          : saved?.has_setup
            ? ''
            : 'Enter the code from the duck’s card.',
    })
  }
  const named = () => refuse({ name: draft.name.trim() ? '' : 'Give your duck a name.' })
  const save = () =>
    run(async () => {
      const card = setup.match(/md1:([\w-]+):/)?.[1]
      const another = id && saved && (saved.mode !== draft.mode || (card && card !== saved.robot_id))
      if (
        another &&
        !(await sure(
          'This is another robot. Recordings, photos, moves and places of the old one go.',
          'Save',
          true,
        ))
      )
        return
      const form = { ...draft, host: bare(draft.host), setup: real ? setup.trim() : '' }
      if (mine) await api('ducks/' + mine, form, 'PUT')
      else {
        setMine((await api<{ id: string }>('ducks', form)).id)
        // Behind the dialog the newcomer stands with the others.
        robot.show('')
      }
      const moved = real && !saved?.locked && (!saved || !!setup || form.host !== saved.host)
      setSetup('')
      await load()
      if (moved) return setStep('joining')
      notify(mine ? 'Saved ' + draft.name : draft.name + ' joined the flock')
      done()
    })
  const remove = () =>
    run(async () => {
      if (
        !(await sure(
          `Remove ${draft.name}? Its recordings, photos and learned moves go too.`,
          'Remove ' + draft.name,
          true,
        ))
      )
        return
      await api('ducks/' + mine, undefined, 'DELETE')
      notify(draft.name + ' left the flock')
      done()
    })

  const failed = error && (
    <p class="error" role="alert">
      {error}
    </p>
  )
  const help = (key: keyof Wrong, text?: string) => (
    <small
      id={'duck-' + key + '-help'}
      class={wrong[key] ? 'warn' : ''}
      role={wrong[key] ? 'alert' : undefined}
    >
      {wrong[key] || text}
    </small>
  )
  const about = (key: keyof Wrong) => ({
    id: 'duck-' + key,
    'aria-invalid': !!wrong[key],
    'aria-describedby': 'duck-' + key + '-help',
  })
  const address = (
    <div class="field">
      <label for="duck-host">Address on your network</label>
      <input
        {...about('host')}
        value={draft.host}
        maxLength={253}
        spellcheck={false}
        autoCapitalize="off"
        autoComplete="off"
        inputMode="url"
        placeholder="duck-2.local or 192.168.1.42"
        onInput={e => set({ host: e.currentTarget.value })}
      />
      {help(
        'host',
        bluetooth
          ? 'Your router’s list of devices shows it. Leave it empty for a new duck without Wi-Fi: you set that up next, over Bluetooth.'
          : 'Your router’s list of devices shows it. The duck and the dashboard have to be on the same network.',
      )}
    </div>
  )
  const card = (
    <>
      <div class="field">
        <label for="duck-setup">Setup code</label>
        <input
          {...about('setup')}
          type="password"
          autoComplete="new-password"
          value={setup}
          maxLength={600}
          placeholder={saved?.has_setup ? 'Saved. Paste a new code to replace it' : 'md1:…'}
          onInput={e => {
            setSetup(e.currentTarget.value)
            setWrong({})
          }}
        />
        {code.test(setup) && !wrong.setup ? (
          <small class="good">
            <Icon name="check" size={14} /> That is a whole code.
          </small>
        ) : (
          help(
            'setup',
            'On the card that came with your duck. It starts with md1: and stays on the server.',
          )
        )}
      </div>
      <label class="secondary scan">
        <Icon name="capture" size={18} />
        Scan the card’s QR code
        <input
          type="file"
          aria-label="Setup label photo"
          accept="image/*"
          capture="environment"
          disabled={busy}
          onChange={e => {
            const file = e.currentTarget.files?.[0]
            e.currentTarget.value = ''
            if (file)
              void run(async () => {
                setSetup(await scan(file))
                setWrong({})
              })
          }}
        />
      </label>
      <p class="fine">The picture stays in this browser.</p>
    </>
  )
  const looks = (
    <>
      <div class="field">
        <label for="duck-name">Name</label>
        <input
          {...about('name')}
          value={draft.name}
          maxLength={32}
          autoComplete="off"
          placeholder="Sky"
          onInput={e => set({ name: e.currentTarget.value })}
        />
        {help('name', 'You and the agent call it by this name.')}
      </div>
      <div class="swatches" role="group" aria-label="Shell color">
        {(Object.keys(colors) as Shell[]).map(color => (
          <button
            type="button"
            aria-pressed={draft.color === color}
            key={color}
            onClick={() => set({ color })}
          >
            <i style={{ backgroundColor: shell({ color }) }} />
            {titleCase(color)}
          </button>
        ))}
      </div>
    </>
  )
  const movement = (
    <Toggle
      title="Allow movement from this dashboard"
      about="You still enable the controls each time before it moves"
      on={draft.allow_motion}
      change={allow_motion => set({ allow_motion })}
    />
  )

  // What is chosen before the duck is here would be lost when it comes.
  if (id && !saved) return failed || <p role="status">Opening…</p>
  if (step === 'joining')
    return (
      <Joining
        robot={robot}
        id={mine}
        name={draft.name}
        host={draft.host}
        fix={() => setStep(id ? 'name' : 'link')}
        care={() => care(mine)}
        again={
          id
            ? undefined
            : () => {
                setMine('')
                setDraft(fresh)
                setStep('kind')
              }
        }
        done={done}
      />
    )
  if (step === 'kind')
    return (
      <Group>
        <Row
          icon="wifi"
          title="A real MicroDuck"
          about="You need the card it came with. The duck is switched on and on your Wi-Fi."
          open={() => {
            set({ mode: 'robot' })
            setStep('link')
          }}
        />
        <Row
          icon="cube"
          title="A simulated duck"
          about="You need nothing. It lives here on the dashboard, and is good for practice."
          open={() => {
            set({ mode: 'sim' })
            setStep('name')
          }}
        />
      </Group>
    )
  if (step === 'link')
    return (
      <Page title="Connect your duck" back={() => setStep(mine ? 'joining' : 'kind')}>
        <form
          noValidate
          inert={busy}
          onSubmit={e => {
            e.preventDefault()
            if (!linked()) return
            if (mine) void save()
            else setStep('name')
          }}
        >
          {address}
          {card}
          {failed}
          <div class="foot">
            <button class="primary" disabled={busy}>
              {mine ? 'Try again' : 'Next'}
            </button>
          </div>
        </form>
      </Page>
    )
  if (!id) {
    const form = (
      <form
        noValidate
        inert={busy}
        onSubmit={e => {
          e.preventDefault()
          if (named()) void save()
        }}
      >
        {preview && <p>The demo runs simulated ducks. You can add a real one on a deployed dashboard.</p>}
        {looks}
        {real && <Group>{movement}</Group>}
        {failed}
        <div class="foot">
          <button class="primary" disabled={busy}>
            Add duck
          </button>
        </div>
      </form>
    )
    return preview ? (
      form
    ) : (
      <Page title="Name your duck" back={() => setStep(real ? 'link' : 'kind')}>
        {form}
      </Page>
    )
  }
  return (
    <form
      noValidate
      inert={busy}
      onSubmit={e => {
        e.preventDefault()
        if (named() && (!real || saved?.locked || linked())) void save()
      }}
    >
      {looks}
      <Group>
        {real && !saved?.locked && movement}
        <Row
          icon="heart"
          title={'Care for ' + (saved?.name ?? 'the duck')}
          about="How it is, its Wi-Fi and its updates"
          open={() => care(id)}
        />
      </Group>
      {saved?.locked ? (
        <p>Its address and setup code are set on the server, in the environment, and change only there.</p>
      ) : preview ? (
        <p>The demo runs simulated ducks. You can add a real one on a deployed dashboard.</p>
      ) : (
        <section class="group">
          <h3>Connection</h3>
          <Choice
            label="Kind"
            options={
              [
                ['robot', 'Real MicroDuck'],
                ['sim', 'Simulated'],
              ] as const
            }
            value={draft.mode}
            change={mode => set({ mode })}
          />
          {real && address}
          {real && card}
        </section>
      )}
      {!saved?.locked && robot.ducks.length > 1 && (
        <button type="button" class="destroy" disabled={busy} onClick={() => void remove()}>
          Remove {saved?.name ?? 'duck'}…
        </button>
      )}
      {failed}
      <div class="foot">
        <button class="primary" disabled={busy || !typed}>
          Save duck
        </button>
      </div>
    </form>
  )
}
