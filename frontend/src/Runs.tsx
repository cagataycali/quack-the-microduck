import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'preact/hooks'
import { api, err, titleCase } from './api'
import { DuckView } from './Viewer'
import { ReplayBar, type Frame, type Take } from './Replay'
import { Markdown } from './Markdown'
import { Icon } from './icons'
import { HubSync } from './HubSync'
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
  applied: number[]
  limited_by: string[]
  safety: { fallen: boolean }
  detections: { label: string }[]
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
const outcomes = ['unrated', 'success', 'partial', 'failure']
const size = (bytes: number) =>
  bytes > 1024 ** 3 ? (bytes / 1024 ** 3).toFixed(1) + ' GB' : (bytes / 1024 ** 2).toFixed(1) + ' MB'
const stamp = (run: Run) =>
  new Date(run.ts * 1000).toLocaleString([], {
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
    second: '2-digit',
  })
const context = (run: Run) =>
  [run.duck, run.mode === 'sim' ? 'Sim' : 'Robot', run.source, run.seconds.toFixed(1) + ' s'].join(' · ')

type ReviewControls = {
  canLeave: () => boolean
  onDirty: (value: boolean) => void
}

function Review({
  canSync,
  detail,
  back,
  advance,
  position,
  total,
  saved,
  canLeave,
  onDirty,
}: ReviewControls & {
  canSync: boolean
  detail: Detail
  back: (message?: string) => void
  advance?: () => Promise<void>
  position: number
  total: number
  saved: boolean
}) {
  const { run, frames, events } = detail
  const [at, show] = useState(frames[0])
  const replay = useMemo(() => ({ take: run, frames }), [detail])
  const [task, setTask] = useState(run.task)
  const [note, setNote] = useState(run.note)
  const [outcome, rate] = useState(run.outcome)
  const [busy, wait] = useState(false)
  const [error, setError] = useState('')
  const [camera, toggle] = useState(!!run.images)
  const path = 'runs/' + run.id
  const [jump, setJump] = useState<{ t: number }>()
  const heading = useRef<HTMLButtonElement>(null)
  const dirty = task !== run.task || note !== run.note || outcome !== run.outcome
  useLayoutEffect(() => {
    heading.current?.closest('.dialog-body')?.scrollTo(0, 0)
    heading.current?.focus({ preventScroll: true })
  }, [])
  useLayoutEffect(() => {
    onDirty(dirty)
    return () => onDirty(false)
  }, [dirty, onDirty])
  function leave() {
    if (!busy && canLeave()) back()
  }
  async function submit(action: 'save' | 'advance' | 'delete') {
    if (busy) return
    if (action === 'delete' && !confirm('Delete this run and all its camera frames?')) return
    wait(true)
    setError('')
    try {
      if (action === 'delete') {
        await api(path, undefined, 'DELETE')
        back('Run deleted')
      } else {
        await api(path, { task, note, outcome })
        if (action === 'advance' && advance) await advance()
        else back('Review saved')
      }
    } catch (e) {
      setError(err(e))
      wait(false)
    }
  }
  return (
    <div class="run-review">
      <div class="run-line review-nav">
        <button ref={heading} class="text-btn" disabled={busy} onClick={leave}>
          ← All runs
        </button>
        {total > 1 && (
          <span class="run-meta" role="status">
            {saved && !dirty && 'Previous review saved · '}Run {position} of {total} on this page
          </span>
        )}
        {dirty ? (
          <button class="text-btn" disabled>
            Export ZIP
          </button>
        ) : (
          <a class="text-btn" href={'/api/runs/export?id=' + run.id} download>
            Export ZIP
          </a>
        )}
      </div>
      <div class="run-meta">
        {context(run)} · {run.status} · {stamp(run)} · {run.frames} samples · {run.images} images
      </div>
      <div class="review-layout">
        <div class="review-playback">
          <div class="rehearsal">
            <div class="practice-stage">
              {camera && run.mode !== 'sim' ? (
                at.image !== null ? (
                  <img
                    class="run-image"
                    src={'/api/' + path + '/camera/' + at.image}
                    alt="Recorded duck camera"
                  />
                ) : (
                  <span class="hint">No fresh frame</span>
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
            <ReplayBar replay={replay} show={f => show(f as Sample)} close={leave} jump={jump} />
          </div>
          <div class="run-line">
            <b>{at.effect || at.policy || 'Idle'}</b>
            {(run.images > 0 || run.mode === 'sim') && (
              <button class="text-btn" onClick={() => toggle(!camera)}>
                {camera ? 'Show twin' : run.mode === 'sim' ? 'Simulated camera' : 'Show camera'}
              </button>
            )}
          </div>
          <dl class="run-motion">
            {['Forward', 'Left', 'Turn'].map((axis, i) => (
              <div key={axis}>
                <dt>{axis}</dt>
                <dd>
                  {at.applied[i].toFixed(2)} <span>{i === 2 ? 'rad/s' : 'm/s'}</span>
                </dd>
              </div>
            ))}
          </dl>
          <div class="run-meta">
            {at.safety.fallen && <p class="warn">Fall detected</p>}
            {at.limited_by.length > 0 && <p>Limited by {at.limited_by.join(', ')}</p>}
            {at.detections.length > 0 && <p>Detected {at.detections.map(d => d.label).join(', ')}</p>}
          </div>
          <details>
            <summary>
              Commands · {events.length} <Icon name="chevron" size={15} />
            </summary>
            <div class="run-events">
              <span>Choose a command to pause there.</span>
              {events.map((e, i) => (
                <div key={i}>
                  <button
                    class="text-btn"
                    disabled={busy}
                    onClick={event => {
                      setJump({ t: e.t })
                      event.currentTarget
                        .closest('.review-playback')
                        ?.querySelector('.rehearsal')
                        ?.scrollIntoView({ block: 'nearest' })
                    }}
                  >
                    <span>{e.t.toFixed(2)}s</span> {e.action}
                    {e.tool && ' · ' + e.tool}
                  </button>
                  {e.args && <code>{JSON.stringify(e.args)}</code>}
                  {e.thought && <q>{e.thought}</q>}
                  {e.reasoning && (
                    <details class="run-reasoning">
                      <summary>Reasoning</summary>
                      <p>{e.reasoning}</p>
                    </details>
                  )}
                </div>
              ))}
            </div>
          </details>
          {(run.footage?.video || run.footage?.audio) && (
            <details class="run-footage">
              <summary>
                {[
                  run.footage.video &&
                    `Video · ${run.footage.video.frames} frames` +
                      (run.footage.video.fps ? ` at ${run.footage.video.fps} fps` : ''),
                  run.footage.audio && `Sound · ${run.footage.audio.heard_s?.toFixed(1)} s heard`,
                ]
                  .filter(Boolean)
                  .join(' · ')}{' '}
                <Icon name="chevron" size={15} />
              </summary>
              {run.footage.video && (
                <video controls preload="none" src={'/api/' + path + '/video'} aria-label="Run video" />
              )}
              {run.footage.audio && (
                <audio controls preload="none" src={'/api/' + path + '/sound'} aria-label="Run sound" />
              )}
            </details>
          )}
          {run.reply && <Markdown text={run.reply} />}
        </div>
        <div class="review-fields">
          <label>
            Task
            <textarea rows={2} disabled={busy} value={task} onInput={e => setTask(e.currentTarget.value)} />
          </label>
          <label>
            Outcome
            <select
              aria-label="Outcome"
              disabled={busy}
              value={outcome}
              onChange={e => rate(e.currentTarget.value)}
            >
              {outcomes.map(v => (
                <option key={v} value={v}>
                  {titleCase(v)}
                </option>
              ))}
            </select>
          </label>
          <label>
            Review notes
            <textarea
              value={note}
              disabled={busy}
              rows={3}
              placeholder="What happened? What should change?"
              onInput={e => setNote(e.currentTarget.value)}
            />
          </label>
          {error && (
            <p class="error" role="alert">
              {error}
            </p>
          )}
          <div class="review-save">
            <button
              class={advance ? 'secondary' : 'primary'}
              disabled={busy || !task.trim()}
              onClick={() => void submit('save')}
            >
              Save review
            </button>
            {advance && (
              <button
                class="primary"
                disabled={busy || !task.trim()}
                onClick={() => void submit('advance')}
              >
                Save &amp; next
              </button>
            )}
          </div>
          {dirty && <p class="unsaved">Save changes before exporting{canSync && ' or syncing'}.</p>}
        </div>
      </div>
      <div class="review-footer">
        {canSync && <HubSync id={run.id} count={1} disabled={dirty || busy} />}
        <button class="text-btn danger" disabled={busy} onClick={() => void submit('delete')}>
          Delete run
        </button>
      </div>
    </div>
  )
}

export function Runs({ notify, ...controls }: ReviewControls & { notify: (text: string) => void }) {
  const [data, set] = useState<(Index & { request: string }) | null>(null)
  const [detail, view] = useState<Detail | null>(null)
  const [error, setError] = useState('')
  const [duck, filter] = useState('')
  const [outcome, rate] = useState('')
  const [offset, page] = useState(0)
  const [version, refresh] = useState(0)
  const [busy, wait] = useState(false)
  const query = new URLSearchParams({ duck, outcome }).toString()
  const request = 'runs?' + query + '&offset=' + offset
  const reload = () => refresh(v => v + 1)
  useEffect(() => {
    if (detail || busy) return
    let live = true
    let timer = 0
    async function load() {
      try {
        const next = await api<Index>(request)
        if (live) {
          if (offset && next.count <= offset) page(0)
          set({ ...next, request })
          setError('')
        }
      } catch (e) {
        if (live) setError(err(e))
      }
      if (live) timer = window.setTimeout(load, 1800)
    }
    void load()
    return () => {
      live = false
      clearTimeout(timer)
    }
  }, [request, detail, version, busy])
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
  const list = useRef<HTMLElement>(null)
  const returnTo = useRef<{ scroll: number; id: string } | null>(null)
  const [message, status] = useState('')
  useLayoutEffect(() => {
    const item = returnTo.current
    if (!list.current || !item) return
    const body = list.current.closest('.dialog-body')
    if (body) body.scrollTop = item.scroll
    const target = Array.from(list.current.querySelectorAll<HTMLButtonElement>('.run-item')).find(
      el => el.dataset.id === item.id,
    )
    target?.focus({ preventScroll: true })
    returnTo.current = null
  }, [data, detail])
  function changePage(start: number) {
    list.current?.closest('.dialog-body')?.scrollTo(0, 0)
    status('')
    page(start)
  }
  function back(text = '') {
    status(text)
    if (text) notify(text)
    view(null)
    set(null)
  }
  async function open(id: string) {
    wait(true)
    status('')
    try {
      const next = await api<Detail>('runs/' + id)
      returnTo.current = { scroll: list.current?.closest('.dialog-body')?.scrollTop ?? 0, id }
      view(next)
    } catch (e) {
      status(err(e))
    } finally {
      wait(false)
    }
  }
  if (detail && data) {
    const index = data.runs.findIndex(run => run.id === detail.run.id)
    const next = data.runs[index + 1]
    return (
      <Review
        {...controls}
        key={detail.run.id}
        canSync={data.can_sync}
        detail={detail}
        position={index + 1}
        total={data.runs.length}
        saved={!!message}
        back={back}
        advance={
          next &&
          (async () => {
            try {
              const following = await api<Detail>('runs/' + next.id)
              if (returnTo.current) returnTo.current.id = next.id
              status('Review saved')
              view(following)
            } catch (e) {
              back('Review saved. Could not open the next run. ' + err(e))
            }
          })
        }
      />
    )
  }
  if (!data) return <p role="status">{error || 'Opening dataset…'}</p>
  const choices = [
    ['camera', 'Camera frames and video'],
    ['audio', 'Microphone sound'],
    ['text', 'Agent text and thoughts'],
  ] as const
  const toggle = (key: keyof Options, label: string) => (
    <label key={key}>
      <input
        type="checkbox"
        checked={data[key]}
        disabled={busy}
        onChange={e => void change(key, e.currentTarget.checked)}
      />
      {label}
    </label>
  )
  return (
    <section class="run-list" ref={list}>
      <div class="run-summary">
        <div class="run-line">
          <b>
            {data.active.length
              ? 'Recording · ' + data.active.join(', ')
              : data.enabled && !data.error
                ? 'Ready to record'
                : 'Recording paused'}
          </b>
          <button class="text-btn" onClick={reload}>
            Refresh
          </button>
        </div>
        <div class="run-meta">
          Local storage · {size(data.bytes || 0)} used · {size(data.free || 0)} free
        </div>
        <details>
          <summary>
            Capture settings <Icon name="chevron" size={16} />
          </summary>
          {toggle('enabled', 'Record runs automatically')}
          <p>
            Every run keeps commands, joints, odometry, IMU, map pose, depth and detections at 10 Hz, the
            camera as frames and full frame rate video, the duck’s microphone and the request’s text, for
            all ducks, including guest controls.
          </p>
          <b class="run-share">Share for training</b>
          {choices.map(([key, label]) => toggle(key, label))}
          <p>
            Exports and Hugging Face syncs leave out what you don’t share. The camera, sound and chat can
            contain personal information. Review runs before sharing.
          </p>
        </details>
      </div>
      {(error || data.error) && (
        <p role="alert" class="error">
          {error || data.error}
        </p>
      )}
      {message && (
        <p role="status" class="said">
          {message}
        </p>
      )}
      <div class="run-filters">
        <select
          aria-label="Filter by duck"
          value={duck}
          onChange={e => {
            filter(e.currentTarget.value)
            changePage(0)
          }}
        >
          <option value="">All ducks</option>
          {data.ducks.map(d => (
            <option value={d} key={d}>
              {d}
            </option>
          ))}
        </select>
        <select
          aria-label="Filter by outcome"
          value={outcome}
          onChange={e => {
            rate(e.currentTarget.value)
            changePage(0)
          }}
        >
          <option value="">All outcomes</option>
          {outcomes.map(v => (
            <option key={v} value={v}>
              {titleCase(v)}
            </option>
          ))}
        </select>
        {(duck || outcome) && (
          <button
            class="text-btn"
            onClick={() => {
              filter('')
              rate('')
              changePage(0)
            }}
          >
            Clear filters
          </button>
        )}
      </div>
      {data.request !== request ? (
        <p role="status">Loading runs…</p>
      ) : data.count > 0 ? (
        <>
          <div class="run-line">
            <b>
              {data.count} {data.count === 1 ? 'run' : 'runs'}
            </b>
            <a class="text-btn" download href={'/api/runs/export?' + query}>
              Export {duck || outcome ? 'filtered' : 'all'} · ZIP
            </a>
          </div>
          <div class="run-meta">
            {data.frames.toLocaleString()} samples · {data.images.toLocaleString()} images · ECoT + JSONL
          </div>
          {data.can_sync && <HubSync count={data.count} duck={duck} outcome={outcome} />}
          {data.runs.map(run => (
            <button
              class="run-item"
              data-id={run.id}
              disabled={busy}
              key={run.id}
              onClick={() => void open(run.id)}
            >
              <div class="run-line">
                <span>{stamp(run)}</span>
                <span class={'rating ' + run.outcome}>{titleCase(run.outcome)}</span>
              </div>
              <b>{run.task}</b>
              <div class="run-line">
                <span>
                  {context(run)}
                  {run.status !== 'idle' && ' · ' + run.status}
                </span>
                <Icon name="chevron" rotate={-90} size={15} />
              </div>
            </button>
          ))}
          {data.count > 20 && (
            <div class="run-line">
              <button class="text-btn" disabled={!offset} onClick={() => changePage(offset - 20)}>
                Previous
              </button>
              <span>
                {offset + 1}–{offset + data.runs.length}
              </span>
              <button
                class="text-btn"
                disabled={offset + 20 >= data.count}
                onClick={() => changePage(offset + 20)}
              >
                Next
              </button>
            </div>
          )}
        </>
      ) : (
        <p>
          {duck || outcome
            ? 'No matching runs.'
            : data.enabled
              ? 'Completed runs appear here. Drive a duck or play a move, then open the run to replay and label it.'
              : 'Turn on automatic recording in Capture settings to start a dataset.'}
        </p>
      )}
    </section>
  )
}
