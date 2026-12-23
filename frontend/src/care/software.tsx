import { useState, useEffect } from 'preact/hooks'
import { api, fill, titleCase, type Policy } from '../api'
import { Skills, Discovery } from './skills'
import { Switch } from '../parts'
import {
  Details,
  Line,
  Log,
  Nearby,
  Reading,
  away,
  day,
  size,
  useJob,
  type Ask,
  type Care,
  type Started,
} from './kit'

const told = ({ started }: Started, done: string) => (started ? away : done)

type Slot = {
  slot: string
  path?: string | null
  origin?: string | null
  overridden: boolean
  error?: string | null
}
type Policies = { mode: string; slots: Slot[] }
type Versions = {
  repo?: string | null
  installed?: string | null
  available?: string | null
  versions: string[]
  unreachable?: string | null
}
const jobs: Record<string, string> = {
  walk: 'Walking',
  stand: 'Standing',
  sitstand: 'Sitting and standing up',
  ground_pick: 'Picking something up',
  kick_left: 'Left kick',
  kick_right: 'Right kick',
  roulade: 'Roulade',
}
const job = (slot: string) => jobs[slot] ?? titleCase(slot)
const file = (path: string | null | undefined) => path?.split('/').pop() ?? 'Nothing'

function Edition({
  care,
  check,
  install,
  params = {},
  homes,
}: {
  care: Care
  check: string
  install: string
  params?: object
  homes: Ask
}) {
  const [version, setVersion] = useState('')
  const { run, busy, note } = useJob()
  return (
    <Reading<Versions> care={care} call={check} params={params}>
      {({ data, again }) => {
        const { installed, available, versions, unreachable } = data
        const wanted = version || available || versions[0] || ''
        return (
          <>
            <Line label="Installed">{installed ?? 'Nothing'}</Line>
            <Line label="Newest">{available ?? 'Unknown'}</Line>
            {unreachable && <p class="warn">{unreachable}</p>}
            {versions.length > 0 && (
              <div class="pick">
                <select
                  aria-label="Version"
                  value={wanted}
                  onChange={e => setVersion(e.currentTarget.value)}
                >
                  {versions.map(v => (
                    <option key={v} value={v}>
                      {v}
                      {v === installed ? ' · installed' : ''}
                    </option>
                  ))}
                </select>
                <button
                  class="secondary"
                  disabled={busy || !wanted || wanted === installed}
                  onClick={() =>
                    void run(
                      'Installing ' + wanted,
                      async () => {
                        const answer = await care.ask<Started>(install, { ...params, version: wanted })
                        if (!answer.started) await again()
                        return told(answer, 'Installed ' + wanted)
                      },
                      homes,
                    )
                  }
                >
                  Install
                </button>
              </div>
            )}
            {note}
          </>
        )
      }}
    </Reading>
  )
}

function Replace({ care, slot, done }: { care: Care; slot: string; done: () => Promise<void> }) {
  const [query, setQuery] = useState('')
  const [found, setFound] = useState<Policy[] | null>(null)
  const [more, setMore] = useState(false)
  const { run, busy, note } = useJob()
  const search = async (skip: number) => {
    const answer = await api<{ moves: Policy[]; more: boolean }>(
      'moves?' +
        new URLSearchParams({
          q: query.trim(),
          slot,
          mode: care.duck.locomotion ?? 'walk',
          skip: String(skip),
        }),
    )
    setFound(old => [...(skip ? (old ?? []) : []), ...answer.moves])
    setMore(answer.more)
  }
  return (
    <div class="replace">
      <form
        class="pick"
        onSubmit={e => {
          e.preventDefault()
          void run('Searching', () => search(0))
        }}
      >
        <input
          class="search"
          type="search"
          value={query}
          aria-label={'Search policies for ' + job(slot)}
          placeholder="Search Hugging Face"
          onInput={e => setQuery(e.currentTarget.value)}
        />
        <button class="secondary" disabled={busy}>
          Search
        </button>
      </form>
      {found && !found.length && <p>No published policy fits that search.</p>}
      {found?.map(policy => (
        <div class="policy-row" key={policy.id}>
          <div class="policy-head">
            <b>{policy.label}</b>
            <a href={policy.url} target="_blank" rel="noreferrer">
              {policy.author}
            </a>
          </div>
          {policy.about && <p>{policy.about}</p>}
          <button
            class="secondary"
            disabled={busy}
            onClick={() =>
              void run(
                'Installing ' + policy.label,
                async () => {
                  const { text } = await fill(care.duck.id, slot, policy.id, policy.sha)
                  await done()
                  return text
                },
                [
                  `${care.duck.name} will use ${policy.label} by ${policy.author} for ${job(slot).toLowerCase()}, also after a restart. It was not rehearsed here. The duck moves to its home pose now. Hold it or clear the floor.`,
                  'Use it',
                ],
              )
            }
          >
            Use it
          </button>
        </div>
      ))}
      {found && more && (
        <button
          class="secondary"
          disabled={busy}
          onClick={() => void run('Searching', () => search(found.length))}
        >
          Show more
        </button>
      )}
      {note}
    </div>
  )
}

export function MovingTopic({ care }: { care: Care }) {
  const [open, setOpen] = useState('')
  const { run, busy, note } = useJob()
  const moves = `${care.duck.name} moves to its home pose and then stands up again. Is there room around it?`
  return (
    <>
      <p>
        This is what it learned for walking, standing and kicks. Moves that run once are in Teach, under
        Find moves.
      </p>
      <Reading<Policies> care={care} call="robot.policies">
        {({ data: { mode, slots }, again }) => (
          <>
            {slots.map(({ slot, path, origin, overridden, error }) => (
              <div class="slot" key={slot}>
                <div class="line">
                  <span>{job(slot)}</span>
                  <b title={path ?? undefined}>
                    {path ? `${file(path)} · ${origin ?? 'unknown'}` : 'Switched off'}
                  </b>
                </div>
                {error && <p class="warn">{error}</p>}
                <div class="section-actions">
                  <button
                    class="text-btn"
                    aria-label={`Replace ${job(slot)}`}
                    aria-expanded={open === slot}
                    onClick={() => setOpen(open === slot ? '' : slot)}
                  >
                    Replace
                  </button>
                  {slot !== 'walk' && path && (
                    <button
                      class="text-btn"
                      disabled={busy}
                      onClick={() =>
                        void run(
                          'Switching off',
                          async () => {
                            await care.ask('robot.loadPolicy', { slot, disable: true })
                            await again()
                          },
                          [`Switch off ${job(slot).toLowerCase()}? ${moves}`, 'Switch off', true],
                        )
                      }
                    >
                      Switch off
                    </button>
                  )}
                  {overridden && (
                    <button
                      class="text-btn"
                      aria-label={`Put back the original for ${job(slot)}`}
                      disabled={busy}
                      onClick={() =>
                        void run(
                          'Putting it back',
                          async () => {
                            await care.ask('robot.loadPolicy', { slot })
                            await again()
                            return job(slot) + ' is the original again'
                          },
                          [moves, 'Put it back'],
                        )
                      }
                    >
                      Put back the original
                    </button>
                  )}
                </div>
                {open === slot && <Replace care={care} slot={slot} done={again} />}
              </div>
            ))}
            {note}
            <Skills care={care} />
            <Discovery care={care} />
            <Details title="Read again or restore">
              <div class="model-actions">
                <button
                  class="secondary"
                  disabled={busy}
                  onClick={() =>
                    void run(
                      'Reading them again',
                      async () => {
                        await care.ask('robot.reloadPolicies')
                        await again()
                        return 'Everything was read again'
                      },
                      [moves, 'Read again'],
                    )
                  }
                >
                  Read everything again
                </button>
                <button
                  class="danger"
                  disabled={busy}
                  onClick={() =>
                    void run(
                      'Restoring',
                      async () => {
                        await care.ask('robot.loadPolicy', { reset_all: true })
                        await again()
                      },
                      ['Put back everything it came with? ' + moves, 'Restore all', true],
                    )
                  }
                >
                  Restore all
                </button>
              </div>
            </Details>
            <h3>Feet or skates</h3>
            <Line label="Now">{mode === 'roller' ? 'Roller skates' : 'Feet'}</Line>
            <Nearby care={care}>
              <button
                class="secondary"
                disabled={busy}
                onClick={() =>
                  void run(
                    'Changing',
                    async () => {
                      await care.ask('robot.setMode', { mode: mode === 'roller' ? 'walk' : 'roller' })
                      await again()
                      return mode === 'roller' ? 'It walks on its feet' : 'It skates'
                    },
                    [
                      `Did you ${mode === 'roller' ? 'take the skates off' : 'put the skates on'}? ${moves}`,
                      'Yes, switch',
                    ],
                  )
                }
              >
                {mode === 'roller' ? 'Switch to feet' : 'Switch to roller skates'}
              </button>
            </Nearby>
          </>
        )}
      </Reading>
      <h3>Pollen’s official set</h3>
      <Edition care={care} check="policy.check" install="policy.install" homes={[moves, 'Install']} />
    </>
  )
}

export function DetectorTopic({ care }: { care: Care }) {
  return (
    <>
      <p>With these the camera recognises other ducks and people. A change interrupts the video.</p>
      {(['duck', 'person'] as const).map(detector => (
        <div key={detector}>
          <h3>{detector === 'duck' ? 'Ducks' : 'People'}</h3>
          <Edition
            care={care}
            check="detector.check"
            install="detector.install"
            params={{ detector }}
            homes={['The camera link restarts, so the picture stops for a moment.', 'Install']}
          />
        </div>
      ))}
    </>
  )
}

type Part = {
  component: string
  installed?: string | null
  phase: string
  healthy?: boolean | null
  degraded?: boolean
  reason?: string | null
  pinned?: string | null
  last_checked?: number | null
}
type Offer = {
  state: 'up_to_date' | 'available' | 'incompatible'
  candidate?: string
  changelog?: string | null
  mandatory?: boolean
  reason?: string
}
type Release = { version: string; active: boolean; golden: boolean }
type Attempt = {
  at: number
  component: string
  from?: string | null
  to?: string | null
  outcome: { kind: string; reason?: string }
  run?: number | null
}
type Transcript = { run: number; events: ({ at: number; event: string } & Record<string, unknown>)[] }
const ends: Record<string, string> = {
  success: 'Worked',
  rolled_back: 'Went back',
  aborted: 'Did not start',
  stuck: 'Got stuck',
}

function Program({
  care,
  part,
  again,
  log,
}: {
  log: () => void
  care: Care
  part: Part
  again: () => Promise<void>
}) {
  const [offer, setOffer] = useState<Offer | null>(null)
  const [releases, setReleases] = useState<Release[] | null>(null)
  const { run, busy, note } = useJob()
  const { component } = part
  const progress = care.duck.updates?.progress[component]
  const working = part.phase !== 'idle'
  const changing = care.changing === component
  const restart = `${care.duck.name} may go limp and stop what it is doing. Let it rest or hold it first. Then leave it switched on and on its charger until this is done.`
  const change = (
    doing: string,
    call: string,
    yes: string,
    params: { version?: string; dry_run?: boolean } = {},
  ) =>
    void run(doing, async () => {
      if (!params.dry_run) care.change(component)
      if (!params.dry_run) setOffer(null)
      setReleases(null)
      try {
        const result = await care.ask<
          Started & {
            outcome: string
            version?: string
            to?: string
            candidate?: string
            stale?: string[]
          }
        >(call, { component, ...params })
        if (result.outcome === 'dry_run_passed')
          return 'Verification passed for ' + result.candidate + '. Nothing was changed.'
        const expected = result.to ?? result.version
        const installed = await care.ask<Release[]>('update.listInstalled', { component }).catch(() => [])
        const status = await care.ask<Part[]>('update.status').catch(() => [])
        const active = installed.find(v => v.active)?.version
        const running = status.find(p => p.component === component)
        setReleases(installed)
        if (
          result.started ||
          !expected ||
          expected !== active ||
          expected !== running?.installed ||
          running?.healthy === false
        ) {
          throw new Error(
            (result.started ? away : 'Version change unconfirmed.') +
              ' Active version ' +
              (active ?? 'unknown') +
              '. Check status and recent updates.',
          )
        }
        if (result.outcome === 'already_current')
          return (
            'Already running ' +
            expected +
            (result.stale?.length ? '. Services pending restart — ' + result.stale.join(', ') : '')
          )
        return 'Now running ' + expected
      } finally {
        care.change('')
        await again()
        log()
      }
    }, [params.dry_run ? 'Check this version without installing it?' : restart, yes])
  return (
    <div class="slot">
      <div class="line">
        <span>{component === 'daemon' ? 'Robot software' : titleCase(component)}</span>
        <b>
          {part.installed ?? 'Not installed'}
          {part.pinned && ' · held at ' + part.pinned}
        </b>
      </div>
      {(working || changing) && (
        <div class="updating" role="status">
          <b>{titleCase(progress?.phase ?? (working ? part.phase : 'starting'))}…</b>
          {progress?.percent != null && ' ' + progress.percent + '%'}
          <progress aria-label="Update progress" max={100} value={progress?.percent} />
          <p>
            Leave {care.duck.name} switched on and on its charger. The update goes on by itself, also when
            you close this page.
          </p>
        </div>
      )}
      {progress && !working && !changing && (
        <p class="fine">
          Last step seen: {titleCase(progress.phase)} {progress.percent != null && progress.percent + '%'} ·{' '}
          {day(progress.received)} {progress.detail && '· ' + progress.detail}
        </p>
      )}
      {part.healthy === false && <p class="warn">{part.reason || 'It is not healthy'}</p>}
      {part.last_checked && <p class="fine">Last looked for updates {day(part.last_checked)}</p>}
      {offer && (
        <p class={offer.state === 'incompatible' ? 'warn' : 'said'}>
          {offer.state === 'up_to_date'
            ? 'This is the newest version'
            : offer.state === 'available'
              ? `${offer.candidate} is ready${offer.mandatory ? ' and needed' : ''}. ${offer.changelog ?? ''}`
              : `${offer.candidate} does not fit this robot. ${offer.reason ?? ''}`}
        </p>
      )}
      <div class="section-actions">
        <button
          class="text-btn"
          disabled={busy}
          onClick={() =>
            void run('Checking', async () => setOffer(await care.ask('update.check', { component })))
          }
        >
          Check for updates
        </button>
        <button
          class="text-btn"
          disabled={busy}
          onClick={() =>
            void run('Reading', async () =>
              setReleases(releases ? null : await care.ask('update.listInstalled', { component })),
            )
          }
        >
          {releases ? 'Hide versions' : 'Versions on the robot'}
        </button>
      </div>
      {(offer?.state === 'available' || releases) && (
        <Nearby care={care}>
          {offer?.state === 'available' && offer.candidate && (
            <>
              <button
                class="text-btn"
                disabled={busy || care.updating}
                onClick={() =>
                  change('Verifying', 'update.apply', 'Verify', { version: offer.candidate, dry_run: true })
                }
              >
                Verify only
              </button>
              <button
                class="primary"
                disabled={busy || care.updating}
                onClick={() => change('Updating', 'update.apply', 'Update', { version: offer.candidate })}
              >
                Update to {offer.candidate}
              </button>
            </>
          )}
          {releases?.map(({ version, active, golden }) => (
            <div class="line" key={version}>
              <span>
                {version}
                {active && ' · in use'}
                {golden && ' · fallback'}
              </span>
              {!active && (
                <button
                  class="text-btn"
                  aria-label={'Use ' + version}
                  disabled={busy || care.updating}
                  onClick={() => change('Changing', 'update.select', 'Use ' + version, { version })}
                >
                  Use
                </button>
              )}
            </div>
          ))}
          {releases && releases.length > 1 && (
            <button
              class="text-btn"
              disabled={busy || care.updating}
              onClick={() => change('Going back', 'update.rollback', 'Go back')}
            >
              Go back one version
            </button>
          )}
        </Nearby>
      )}
      {note}
    </div>
  )
}

const phrase = ({ at: _, event, ...facts }: Transcript['events'][number]) =>
  [
    event,
    ...Object.entries(facts)
      .filter(([, value]) => value != null && value !== '')
      .map(([key, value]) => `${key}: ${typeof value === 'object' ? JSON.stringify(value) : value}`),
  ].join('  ')

export function UpdateTopic({ care }: { care: Care }) {
  const [revision, refresh] = useState(0)
  const { watch } = care.robot
  useEffect(() => {
    watch('updater', 'updates')
    return () => watch('updater', '')
  }, [watch])
  const [shown, setShown] = useState<Transcript | null>(null)
  const { run, busy, note } = useJob()
  return (
    <>
      {care.duck.updates?.error && <p class="warn">{care.duck.updates.error}</p>}
      <Reading<Part[]> care={care} call="update.status" interval={8000}>
        {({ data, again }) => (
          <>
            {data.map(part => (
              <Program
                log={() => refresh(n => n + 1)}
                key={part.component}
                care={care}
                part={part}
                again={again}
              />
            ))}
          </>
        )}
      </Reading>
      <h3>Earlier updates</h3>
      <Reading<Attempt[]> key={revision} care={care} call="update.log" interval={30000}>
        {({ data }) => (
          <>
            {!data.length && <p>Nothing yet.</p>}
            {data.map((attempt, i) => (
              <div class="line" key={i}>
                <span>
                  {ends[attempt.outcome.kind] ?? titleCase(attempt.outcome.kind)} · {attempt.from ?? 'new'}{' '}
                  to {attempt.to ?? 'unknown'}
                  <small>
                    {day(attempt.at)}
                    {attempt.outcome.reason && ' · ' + attempt.outcome.reason}
                  </small>
                </span>
                {attempt.run != null && (
                  <button
                    class="text-btn"
                    aria-label={`Details of update ${attempt.run}`}
                    disabled={busy}
                    onClick={() =>
                      void run('Reading', async () =>
                        setShown(
                          shown?.run === attempt.run
                            ? null
                            : await care.ask('update.show', { run: attempt.run }),
                        ),
                      )
                    }
                  >
                    Details
                  </button>
                )}
              </div>
            ))}
          </>
        )}
      </Reading>
      {note}
      {shown && <Log label={`Update ${shown.run}`}>{shown.events.map(phrase).join('\n')}</Log>}
    </>
  )
}

type Os = {
  channel?: string | null
  slot?: string | null
  installed_build?: string | null
  available?: { version: string; build: string; size: number } | null
  other?: { slot?: string | null; build?: string | null; good: boolean } | null
  builds?: { channel: string; build: string; version: string }[]
  phase: string
  progress?: number
  message?: string | null
  last_result?: string | null
  auto_updates?: boolean | null
  ring?: string | null
}
const rings: Record<string, string> = {
  none: 'With everyone else',
  'beta-tester': 'Early, as a beta tester',
  'alpha-tester': 'First, with Pollen’s own robots',
}

export function SystemTopic({ care }: { care: Care }) {
  const [build, setBuild] = useState('')
  const { run, busy, note } = useJob()
  const restart = `${care.duck.name} restarts for this and may go limp. Let it rest or hold it first. Then leave it switched on and on its charger until it is back.`
  return (
    <>
      <p>The operating system comes in two copies. An update goes into the one that is not in use.</p>
      <Reading<Os> care={care} call="os.status" interval={6000}>
        {({ data, put }) => {
          const { available, other, installed_build } = data
          const working = data.phase !== 'idle'
          const held = busy || working || care.updating
          const fresh = available && available.build !== installed_build ? available : null
          const others = (data.builds ?? []).filter(b => b.build !== installed_build).reverse()
          const install = (id: string, bytes = 0) =>
            void run(
              'Starting',
              async () => {
                const answer = await care.ask<Started>('os.apply', { build: id })
                if (answer.started) return away
                return `It downloads ${bytes ? size(bytes) : 'the build'} and restarts by itself. You see here how far it is.`
              },
              [restart, 'Update'],
            )
          const set = (change: object) =>
            void run('Saving', async () => {
              put({ ...data, ...(await care.ask<Os>('os.set', change)) })
            })
          return (
            <>
              <Line label="In use">
                {installed_build ?? 'As it came'}
                {data.slot && ` · copy ${data.slot}`}
              </Line>
              <Line label="Newest">
                {available ? `${available.version} · ${available.build}` : 'Not checked yet'}
              </Line>
              {other && (
                <Line label="Other copy">
                  {other.build ?? 'As it came'}
                  {other.good ? '' : ' · did not start last time'}
                </Line>
              )}
              {working && (
                <div class="updating" role="status">
                  <b>{titleCase(data.phase)}…</b>
                  {data.phase === 'downloading' && ` ${data.progress ?? 0}%`}
                  <progress
                    aria-label="Update progress"
                    max={100}
                    value={data.phase === 'downloading' ? (data.progress ?? 0) : undefined}
                  />
                  <p>
                    Leave {care.duck.name} switched on and on its charger. The update goes on by itself,
                    also when you close this page.
                  </p>
                </div>
              )}
              {data.last_result && <p>Last update: {data.last_result}</p>}
              {data.message && <p>{data.message}</p>}
              <div class="model-actions">
                <button
                  class="secondary"
                  disabled={busy}
                  onClick={() =>
                    void run('Checking', async () => put({ ...data, ...(await care.ask<Os>('os.check')) }))
                  }
                >
                  Check for updates
                </button>
                {fresh && (
                  <button class="primary" disabled={held} onClick={() => install(fresh.build, fresh.size)}>
                    Update
                  </button>
                )}
                {other && (
                  <button
                    class="text-btn"
                    disabled={held}
                    onClick={() =>
                      void run(
                        'Switching',
                        async () => {
                          await care.ask('os.switch')
                          return away
                        },
                        [restart, 'Use the other copy'],
                      )
                    }
                  >
                    Use the other copy
                  </button>
                )}
              </div>
              {others.length > 0 && (
                <div class="pick">
                  <select
                    aria-label="Published builds"
                    value={build}
                    onChange={e => setBuild(e.currentTarget.value)}
                  >
                    <option value="">Another build…</option>
                    {others.map(b => (
                      <option key={b.channel + b.build} value={b.build}>
                        {b.version} · {b.build} · {b.channel}
                      </option>
                    ))}
                  </select>
                  <button class="secondary" disabled={held || !build} onClick={() => install(build)}>
                    Install
                  </button>
                </div>
              )}
              {data.auto_updates != null && (
                <Switch
                  label="Install system updates by itself"
                  on={data.auto_updates}
                  disabled={busy}
                  change={auto_updates => set({ auto_updates })}
                />
              )}
              {data.ring != null && (
                <label class="field">
                  When it gets new versions
                  <select
                    value={data.ring}
                    disabled={busy}
                    onChange={e => set({ ring: e.currentTarget.value })}
                  >
                    {[...new Set([data.ring, ...Object.keys(rings)])].map(ring => (
                      <option key={ring} value={ring}>
                        {rings[ring] ?? titleCase(ring)}
                      </option>
                    ))}
                  </select>
                </label>
              )}
              {note}
            </>
          )
        }}
      </Reading>
    </>
  )
}

type Unit = { unit: string; state: string; identity?: { version?: string } | null }
type Logs = { unit: string; lines: string[]; truncated: boolean }
const roles: Record<string, string> = {
  robotd: 'Movement',
  mediad: 'Camera and link',
  configd: 'Settings',
  updaterd: 'Updates',
  btd: 'Bluetooth',
  padd: 'Gamepad',
  netpadd: 'Network gamepad',
  autod: 'Wander',
  tofd: 'Depth sensor',
  nfcd: 'Tags and photos',
  mapd: 'Map',
}

export function ServiceTopic({ care }: { care: Care }) {
  const [logs, setLogs] = useState<Logs | null>(null)
  const { run, busy, note } = useJob()
  const read = (unit: string, boot = 0) =>
    void run('Reading', async () => setLogs(await care.ask('system.logs', { unit, lines: 200, boot })))
  return (
    <Reading<Unit[]> care={care} call="system.services">
      {({ data, again }) => (
        <>
          {data.map(({ unit, state, identity }) => {
            const name = unit.replace('.service', '')
            return (
              <div class="line" key={unit}>
                <span>
                  {roles[name] ?? name}
                  <small class={['failed', 'restarting'].includes(state) ? 'warn' : ''}>
                    {titleCase(state)}
                    {identity?.version && ' · ' + identity.version}
                  </small>
                </span>
                <button
                  class="text-btn"
                  aria-label={'Log of ' + (roles[name] ?? name)}
                  disabled={busy || state === 'absent'}
                  onClick={() => read(unit)}
                >
                  Log
                </button>
              </div>
            )
          })}
          <button class="text-btn" onClick={() => void again()}>
            Check again
          </button>
          {note}
          {logs && (
            <>
              <h3>{roles[logs.unit.replace('.service', '')] ?? logs.unit}</h3>
              {logs.truncated && <p>Older lines are left out.</p>}
              <Log label={'Log of ' + logs.unit}>{logs.lines.join('\n') || 'Nothing was logged.'}</Log>
              <div class="section-actions">
                <button class="text-btn" disabled={busy} onClick={() => read(logs.unit)}>
                  Read again
                </button>
                <button class="text-btn" disabled={busy} onClick={() => read(logs.unit, -1)}>
                  Before the last restart
                </button>
              </div>
            </>
          )}
        </>
      )}
    </Reading>
  )
}
