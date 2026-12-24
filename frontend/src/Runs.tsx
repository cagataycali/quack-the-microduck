import { useEffect, useMemo, useState } from 'preact/hooks'
import { api, err, nowLabel, titleCase } from './api'
import { Icon, type IconName } from './icons'
import { HubSync } from './HubSync'
import { Markdown } from './Markdown'
import { ReplayBar, type Frame, type Take } from './Replay'
import { Choice, Group, Page, Row, sure, Toggle, useUnsaved } from './sheet'
import type { Flock } from './useFlock'
import { DuckView } from './Viewer'
import { TagOverlay, TagReview, tagsAt, type Reading } from './AprilTags'
import './runs.css'

type Options = { enabled: boolean; camera: boolean; audio: boolean; text: boolean }
type Recorded = { file: string; frames?: number; fps?: number | null; seconds?: number; heard_s?: number }
type Run = Take & {
  duck: string
  mode: string
  source: string
  task: string
  outcome: string
  note: string
  status: string
  frames: number
  images: number
  /** The frame whose picture shows best what the run was. */
  picture?: number | null
  reply: string
  footage?: { video?: Recorded | null; audio?: Recorded | null }
}
type Index = Options & {
  can_sync: boolean
  active: string[]
  error: string
  count: number
  frames: number
  images: number
  ducks: string[]
  runs: Run[]
  bytes: number
  free: number
}
type Sample = Frame & {
  room: number[] | null
  games: string[]
  image: number | null
  apriltags?: Reading | null
  applied: number[]
  limited_by: string[]
  safety: { fallen: boolean }
  detections: { label: string }[]
  /** An answer of Locate Anything, in the sample where it arrived. It is about the picture at `image_t`. */
  found?: { image_t: number; boxes: { label: string }[] } | null
}
type Detail = {
  run: Run
  frames: Sample[]
  events: {
    action: string
    t: number
    tool?: string
    args?: Record<string, unknown>
    thought?: string
    reasoning?: string
  }[]
}
type Which = { q: string; duck: string; outcome: string }

const outcomes = [
  ['success', 'It worked'],
  ['partial', 'Partly'],
  ['failure', 'It failed'],
  ['unrated', 'Not rated'],
] as const
type Outcome = (typeof outcomes)[number][0]
const rated = Object.fromEntries(outcomes) as Record<string, string>
const sources: Record<string, [icon: IconName, label: string]> = {
  manual: ['gamepad', 'By hand'],
  guest: ['friends', 'By a friend'],
  voice: ['mic', 'By voice'],
  thinker: ['bulb', 'By the Thinker'],
}
const source = (run: Run) => sources[run.source] ?? (['chat', 'By ' + run.source] as const)
const size = (bytes: number) =>
  bytes > 1024 ** 3 ? (bytes / 1024 ** 3).toFixed(1) + ' GB' : (bytes / 1024 ** 2).toFixed(1) + ' MB'
const runs = (count: number) => count.toLocaleString() + (count === 1 ? ' run' : ' runs')
const lasted = (seconds: number) =>
  seconds < 60 ? Math.max(1, Math.round(seconds)) + ' s' : Math.round(seconds / 60) + ' min'

/** What a run is called: starts with a capital, and coordinates say nothing to people. */
const titled = (task: string) =>
  task.replace(/\(-?[\d.]+, -?[\d.]+\)/g, 'a spot').replace(/^./, c => c.toUpperCase())

function dayOf(ts: number) {
  const day = new Date(ts * 1000)
  const ago = (new Date().setHours(0, 0, 0, 0) - new Date(day).setHours(0, 0, 0, 0)) / 86_400_000
  if (ago < 1) return 'Today'
  if (ago < 1.5) return 'Yesterday'
  return day.toLocaleDateString([], {
    weekday: 'long',
    month: 'long',
    day: 'numeric',
    year: day.getFullYear() === new Date().getFullYear() ? undefined : 'numeric',
  })
}

/** Everything that takes runs away from here: one of them, or the ones the list shows. */
function Share({ count, id, which, sync }: { count: number; id?: string; which?: Which; sync: boolean }) {
  const query = new URLSearchParams(id ? { id } : which).toString()
  return (
    <>
      <p>
        {count === 1
          ? 'This run'
          : which && (which.q || which.duck || which.outcome)
            ? `The ${runs(count)} that match your search`
            : `All ${runs(count)}`}
        , with what you wrote about {count === 1 ? 'it' : 'them'}. The camera, sound and chat can show
        people and private things. Watch before you share.
      </p>
      <a class="secondary" href={'/api/runs/export?' + query} download>
        <Icon name="download" size={18} />
        Download as ZIP
      </a>
      <p class="fine">For training and analysis: ECoT and JSONL, with the pictures as files.</p>
      {sync && <HubSync count={count} id={id} {...which} />}
    </>
  )
}

function Commands({ events, jump }: { events: Detail['events']; jump: (t: number) => void }) {
  if (!events.length) return null
  return (
    <details>
      <summary>
        What it was told · {events.length} <Icon name="chevron" size={15} />
      </summary>
      <p class="fine">Choose one to see that moment.</p>
      <div class="run-events">
        {events.map((e, i) => (
          <div key={i}>
            <button class="text-btn" onClick={() => jump(e.t)}>
              <span>{e.t.toFixed(2)}s</span> {e.action}
              {e.tool && ' · ' + e.tool}
            </button>
            {e.args && <code>{JSON.stringify(e.args)}</code>}
            {e.thought && <q>{e.thought}</q>}
            {e.reasoning && (
              <details>
                <summary>
                  Reasoning <Icon name="chevron" size={15} />
                </summary>
                <p>{e.reasoning}</p>
              </details>
            )}
          </div>
        ))}
      </div>
    </details>
  )
}

function Footage({ run }: { run: Run }) {
  const { video, audio } = run.footage ?? {}
  if (!video && !audio) return null
  return (
    <details class="run-footage">
      <summary>
        {video ? (audio ? 'Video and sound' : 'Video') : 'Sound'} <Icon name="chevron" size={15} />
      </summary>
      {video && (
        <>
          <video controls preload="none" src={`/api/runs/${run.id}/video`} aria-label="Run video" />
          <p class="fine">
            {video.frames} pictures{video.fps ? `, ${video.fps} in a second` : ''}
          </p>
        </>
      )}
      {audio && (
        <>
          <audio controls preload="none" src={`/api/runs/${run.id}/sound`} aria-label="Run sound" />
          <p class="fine">{audio.heard_s?.toFixed(1)} s heard</p>
        </>
      )}
    </details>
  )
}

function Review({
  canSync,
  detail,
  duck,
  back,
  advance,
  position,
  total,
  saved,
}: {
  canSync: boolean
  detail: Detail
  duck: string
  back: (message?: string) => void
  /** Opens the next run and says there what became of this one. */
  advance?: (saved: string) => Promise<void>
  position: number
  total: number
  saved: string
}) {
  const { run, frames, events } = detail
  const [at, show] = useState(frames[0])
  const tags = tagsAt(frames, at)
  const found = frames.filter(f => f.found && f.found.image_t <= at.t).at(-1)?.found
  const replay = useMemo(() => ({ take: run, frames }), [detail])
  const [task, setTask] = useState(run.task)
  const [note, setNote] = useState(run.note)
  const [outcome, rate] = useState(run.outcome as Outcome)
  const [busy, wait] = useState(false)
  const [error, setError] = useState('')
  const [camera, toggle] = useState(!!run.images)
  const [jump, setJump] = useState<{ t: number }>()
  const [sharing, share] = useState(false)
  const path = 'runs/' + run.id
  const dirty = task !== run.task || note !== run.note || outcome !== run.outcome
  const leave = useUnsaved(dirty ? 'Discard your unsaved review?' : '')
  async function submit(action: 'save' | 'advance' | 'delete') {
    if (busy) return
    if (
      action === 'delete' &&
      !(await sure('Delete this run and all its camera frames? This cannot be undone.', 'Delete run', true))
    )
      return
    wait(true)
    setError('')
    try {
      if (action === 'delete') {
        await api(path, undefined, 'DELETE')
        back('Run deleted')
      } else {
        if (dirty) await api(path, { task, note, outcome })
        if (action === 'advance' && advance) await advance(dirty ? 'Review saved' : '')
        else back('Review saved')
      }
    } catch (e) {
      setError(err(e))
      wait(false)
    }
  }
  if (sharing)
    return (
      <Page title="Share this run" back={() => share(false)}>
        <Share count={1} id={run.id} sync={canSync} />
      </Page>
    )
  const [, by] = source(run)
  return (
    <Page title={titled(run.task) || 'Run'} back={() => void leave().then(ok => ok && back())}>
      <div class="run-review">
        <p class="run-meta" role="status">
          {saved && !dirty && saved + '. '}
          {dayOf(run.ts)}, {nowLabel(run.ts)} · {duck}
          {run.mode === 'sim' && ', simulated'} · {by}
          {total > 1 && ` · Run ${position} of ${total} on this page`}
        </p>
        <div class="review-layout">
          <div class="review-playback">
            <div class="rehearsal">
              <div class="practice-stage">
                {camera && run.mode !== 'sim' ? (
                  at.image !== null ? (
                    <>
                      <img
                        key={at.image}
                        class="run-image"
                        src={'/api/' + path + '/camera/' + at.image}
                        alt="What the duck saw"
                      />
                      {tags && <TagOverlay reading={tags} />}
                    </>
                  ) : (
                    <span class="hint">No picture at this moment</span>
                  )
                ) : (
                  <DuckView
                    name="Recorded motion"
                    camera={camera}
                    ball={at.room && at.games.includes('ball') ? [at.room[0], at.room[1]] : null}
                    dot={at.room && at.games.includes('laser') ? [at.room[2], at.room[3]] : null}
                    color="cream"
                    pose={at.pose}
                    body={at.body}
                    joints={at.joints}
                  />
                )}
              </div>
              <ReplayBar replay={replay} show={f => show(f as Sample)} jump={jump} />
            </div>
            <div class="run-line">
              <span>
                <b>{titleCase(at.effect || at.policy || 'Idle')}</b>
                {at.safety.fallen && <span class="warn"> · It fell</span>}
              </span>
              {(run.images > 0 || run.mode === 'sim') && (
                <button class="text-btn" onClick={() => toggle(!camera)}>
                  {camera ? 'Show 3D' : 'Show camera'}
                </button>
              )}
            </div>
            {run.reply && <Markdown text={run.reply} />}
          </div>
          <form
            class="review-fields"
            onSubmit={e => {
              e.preventDefault()
              void submit('save')
            }}
          >
            <Choice
              label="How did it go?"
              options={outcomes}
              value={outcome}
              disabled={busy}
              change={rate}
            />
            <label class="field">
              What was it about?
              <textarea
                rows={2}
                disabled={busy}
                value={task}
                onInput={e => setTask(e.currentTarget.value)}
              />
            </label>
            <label class="field">
              Notes
              <textarea
                value={note}
                disabled={busy}
                rows={3}
                placeholder="What happened? What should change?"
                onInput={e => setNote(e.currentTarget.value)}
              />
            </label>
          </form>
        </div>
        <Commands
          events={events}
          jump={t => {
            setJump({ t })
            document.querySelector('.run-review .rehearsal')?.scrollIntoView({ block: 'nearest' })
          }}
        />
        <TagReview
          frames={frames}
          at={at}
          jump={t => {
            toggle(true)
            setJump({ t })
            document.querySelector('.run-review .rehearsal')?.scrollIntoView({ block: 'nearest' })
          }}
        />
        <Footage run={run} />
        <details>
          <summary>
            Details of this moment <Icon name="chevron" size={15} />
          </summary>
          <dl class="run-motion">
            {['Forward', 'Left', 'Turn'].map((axis, i) => (
              <div key={axis}>
                <dt>{axis}</dt>
                <dd>
                  {at.applied[i].toFixed(2)} {i === 2 ? 'rad/s' : 'm/s'}
                </dd>
              </div>
            ))}
          </dl>
          {at.limited_by.length > 0 && <p>Held back by {at.limited_by.join(', ')}</p>}
          {at.detections.length > 0 && <p>It saw {at.detections.map(d => d.label).join(', ')}</p>}
          {found && found.boxes.length > 0 && (
            <p>Locate Anything found {[...new Set(found.boxes.map(b => b.label))].join(', ')}</p>
          )}
          <p class="fine">
            {run.seconds.toFixed(1)} s · {run.frames} samples · {run.images} images · ended: {run.status}
          </p>
        </details>
        <Group>
          <Row
            icon="download"
            title="Share this run"
            about={
              dirty ? 'Save your review first' : canSync ? 'As a file, or to Hugging Face' : 'As a ZIP file'
            }
            disabled={dirty || busy}
            open={() => share(true)}
          />
        </Group>
        <button class="destroy" disabled={busy} onClick={() => void submit('delete')}>
          Delete run…
        </button>
        {error && (
          <p class="error" role="alert">
            {error}
          </p>
        )}
        <div class="foot">
          <button
            class={advance ? 'secondary' : 'primary'}
            disabled={busy || !task.trim() || !dirty}
            onClick={() => void submit('save')}
          >
            Save review
          </button>
          {advance && (
            <button class="primary" disabled={busy || !task.trim()} onClick={() => void submit('advance')}>
              {dirty ? 'Save & next' : 'Next run'}
            </button>
          )}
        </div>
      </div>
    </Page>
  )
}

function Recording({
  data,
  busy,
  change,
}: {
  data: Index
  busy: boolean
  change: (key: keyof Options, on: boolean) => void
}) {
  const toggle = (key: keyof Options, title: string, about?: string) => (
    <Toggle title={title} about={about} on={data[key]} disabled={busy} change={on => change(key, on)} />
  )
  return (
    <>
      <Group>
        {toggle(
          'enabled',
          'Record runs automatically',
          'Every time a duck moves, also when a friend drives',
        )}
      </Group>
      <p class="fine">
        Runs stay on the dashboard’s own computer. They use {size(data.bytes || 0)} there, and{' '}
        {size(data.free || 0)} is free.
      </p>
      <Group title="Share for training">
        {toggle('camera', 'Camera frames and video')}
        {toggle('audio', 'Microphone sound')}
        {toggle('text', 'Agent text and thoughts')}
      </Group>
      <p>
        ZIP files and Hugging Face syncs leave out what you don’t share. The camera, sound and chat can
        contain personal information. Review runs before sharing.
      </p>
      <details>
        <summary>
          What is in a run <Icon name="chevron" size={16} />
        </summary>
        <p>
          Commands, joints, odometry, balance sensor, place on the map, depth and what it recognised, ten
          times a second. The camera as frames and as full video, the duck’s microphone, and the text of the
          request. {data.frames.toLocaleString()} samples and {data.images.toLocaleString()} images so far.
        </p>
      </details>
    </>
  )
}

export function Runs({ robot, notify }: { robot: Flock; notify: (text: string) => void }) {
  const [data, set] = useState<(Index & { request: string }) | null>(null)
  const [detail, view] = useState<Detail | null>(null)
  const [page, turn] = useState<'' | 'recording' | 'share'>('')
  const [error, setError] = useState('')
  const [which, choose] = useState<Which>({ q: '', duck: '', outcome: '' })
  const [offset, skip] = useState(0)
  const [busy, wait] = useState(false)
  const [message, status] = useState('')
  const request = 'runs?' + new URLSearchParams(which).toString() + '&offset=' + offset
  const called = (id: string) => robot.ducks.find(d => d.id === id)?.name ?? id
  const filtered = !!(which.q || which.duck || which.outcome)
  useEffect(() => {
    if (detail || busy) return
    let live = true
    let timer = 0
    async function load() {
      try {
        const next = await api<Index>(request)
        if (live) {
          if (offset && next.count <= offset) skip(0)
          set({ ...next, request })
          setError('')
        }
      } catch (e) {
        if (live) setError(err(e))
      }
      if (live) timer = window.setTimeout(load, 1800)
    }
    // Not for every letter that is typed.
    timer = window.setTimeout(load, data && data.request !== request ? 200 : 0)
    return () => {
      live = false
      clearTimeout(timer)
    }
  }, [request, detail, busy])
  async function change(key: keyof Options, value: boolean) {
    if (!data) return
    const { enabled, camera, audio, text } = data
    wait(true)
    try {
      await api('runs/settings', { enabled, camera, audio, text, [key]: value })
      set({ ...data, [key]: value })
    } catch (e) {
      setError(err(e))
    } finally {
      wait(false)
    }
  }
  function find(change: Partial<Which>) {
    status('')
    skip(0)
    choose({ ...which, ...change })
  }
  function back(text = '') {
    status(text)
    if (text) notify(text)
    view(null)
  }
  async function open(id: string) {
    wait(true)
    status('')
    try {
      view(await api<Detail>('runs/' + id))
    } catch (e) {
      status(err(e))
    } finally {
      wait(false)
    }
  }
  if (!data)
    return (
      <p role="status" class={error ? 'error' : 'doing'}>
        {error || 'Opening runs…'}
      </p>
    )
  const failed = (error || data.error) && (
    <p role="alert" class="error">
      {error || data.error}
    </p>
  )
  if (detail) {
    const index = data.runs.findIndex(run => run.id === detail.run.id)
    const next = index >= 0 ? data.runs[index + 1] : undefined
    return (
      <Review
        key={detail.run.id}
        canSync={data.can_sync}
        detail={detail}
        duck={called(detail.run.duck)}
        position={index + 1}
        total={index < 0 ? 0 : data.runs.length}
        saved={message}
        back={back}
        advance={
          next &&
          (async saved => {
            try {
              const following = await api<Detail>('runs/' + next.id)
              status(saved)
              view(following)
            } catch (e) {
              back([saved, 'Could not open the next run.', err(e)].filter(Boolean).join('. '))
            }
          })
        }
      />
    )
  }
  if (page === 'recording')
    return (
      <Page title="Recording" back={() => turn('')}>
        <Recording data={data} busy={busy} change={(key, on) => void change(key, on)} />
        {failed}
      </Page>
    )
  if (page === 'share')
    return (
      <Page title={data.count === 1 ? 'Share this run' : 'Share ' + runs(data.count)} back={() => turn('')}>
        <Share count={data.count} which={which} sync={data.can_sync} />
      </Page>
    )
  const days = new Map<string, Run[]>()
  for (const run of data.runs) {
    const day = dayOf(run.ts)
    days.set(day, [...(days.get(day) ?? []), run])
  }
  return (
    <div class="run-list">
      {(data.count > 0 || filtered) && (
        <div class="run-filters">
          <input
            class="search"
            type="search"
            aria-label="Find a run"
            placeholder="Find a run"
            maxLength={200}
            value={which.q}
            onInput={e => find({ q: e.currentTarget.value })}
          />
          {data.ducks.length > 1 && (
            <select
              aria-label="Filter by duck"
              value={which.duck}
              onChange={e => find({ duck: e.currentTarget.value })}
            >
              <option value="">All ducks</option>
              {data.ducks.map(d => (
                <option value={d} key={d}>
                  {called(d)}
                </option>
              ))}
            </select>
          )}
          <select
            aria-label="Filter by outcome"
            value={which.outcome}
            onChange={e => find({ outcome: e.currentTarget.value })}
          >
            <option value="">All outcomes</option>
            {outcomes.map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </div>
      )}
      {failed}
      {message && (
        <p role="status" class="said">
          {message}
        </p>
      )}
      {data.active.length > 0 && (
        <p role="status" class="recording-now">
          <i class="dot recording" /> Recording {data.active.map(called).join(', ')} now
        </p>
      )}
      {!data.count &&
        (data.request !== request ? (
          <p role="status" class="doing">
            Looking…
          </p>
        ) : filtered ? (
          <div class="blank" role="status">
            <p>No run matches that.</p>
            <button class="secondary" onClick={() => find({ q: '', duck: '', outcome: '' })}>
              Show all runs
            </button>
          </div>
        ) : (
          <div class="blank">
            <Icon name="dataset" size={34} />
            <h3>{data.enabled ? 'No runs yet' : 'Recording is off'}</h3>
            <p>
              {data.enabled
                ? 'Each time a duck moves, it is kept here by itself. Drive one, then come back to watch it again.'
                : 'Turn it on to keep what your ducks do, and to watch it again here.'}
            </p>
          </div>
        ))}
      {[...days].map(([day, list]) => (
        <section class="group" key={day}>
          <h3>{day}</h3>
          <div class="rows">
            {list.map(run => {
              const [icon, by] = source(run)
              return (
                <button class="row run-item" disabled={busy} key={run.id} onClick={() => void open(run.id)}>
                  {run.picture != null ? (
                    <img loading="lazy" alt="" src={`/api/runs/${run.id}/camera/${run.picture}`} />
                  ) : (
                    <span class="run-tile">
                      <Icon name={icon} size={22} />
                    </span>
                  )}
                  <span class="row-text">
                    <b>{titled(run.task)}</b>
                    <small>
                      {nowLabel(run.ts)} · {data.ducks.length > 1 && called(run.duck) + ' · '}
                      {lasted(run.seconds)} · {by}
                      {run.status === 'interrupted' && ' · cut short'}
                    </small>
                  </span>
                  {run.outcome !== 'unrated' && (
                    <span class={'rating ' + run.outcome}>
                      {rated[run.outcome] ?? titleCase(run.outcome)}
                    </span>
                  )}
                  <Icon name="chevron" rotate={-90} size={16} />
                </button>
              )
            })}
          </div>
        </section>
      ))}
      {data.count > 20 && (
        <div class="run-line pages">
          <button class="secondary" disabled={!offset} onClick={() => skip(offset - 20)}>
            Newer
          </button>
          <span>
            {offset + 1}–{offset + data.runs.length} of {data.count.toLocaleString()}
          </span>
          <button class="secondary" disabled={offset + 20 >= data.count} onClick={() => skip(offset + 20)}>
            Older
          </button>
        </div>
      )}
      <Group title={data.count ? 'All runs' : ''}>
        {data.count > 0 && (
          <Row
            icon="download"
            title={
              data.count === 1
                ? 'Share this run'
                : `Share ${filtered ? 'these' : 'all'} ${runs(data.count)}`
            }
            about={data.can_sync ? 'As a file, or to Hugging Face' : 'As a ZIP file'}
            open={() => turn('share')}
          />
        )}
        <Row
          icon="settings"
          title="Recording"
          about="When to record, and what may be shared"
          value={data.enabled && !data.error ? 'On' : 'Off'}
          open={() => turn('recording')}
        />
      </Group>
    </div>
  )
}
