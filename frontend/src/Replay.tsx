import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, nowLabel, type Body, type Duck } from './api'
import { calm } from './Gallery'
import { Icon } from './icons'

export type Take = { id: string; ts: number; seconds: number }
export type Frame = {
  t: number
  joints: number[] | null
  pose: number[] | null
  body?: Body | null

  pitch?: number
  policy: string | null
  effect: string | null
}
/** A replay with a title is no recording of the duck. It starts again until somebody pauses it. */
export type Replay = { take: Take; frames: Frame[]; title?: string }

const focus = (el: HTMLElement | null) => el?.focus()
const clock = (seconds: number) =>
  Math.floor(seconds / 60) + ':' + String(Math.floor(seconds % 60)).padStart(2, '0')
const day = (ts: number) =>
  new Date(ts * 1000).toLocaleDateString([], { month: 'short', day: 'numeric' }) + ', ' + nowLabel(ts)

export function Recordings({
  duck,
  replay,
  setReplay,
}: {
  duck: Duck
  replay: Replay | null
  setReplay: (replay: Replay | null) => void
}) {
  const [takes, setTakes] = useState<Take[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [doomed, doom] = useState('')
  const { recording } = duck
  const own = '?duck=' + duck.id
  const active = recording != null
  async function run(path: string, body?: unknown, method?: string) {
    setBusy(true)
    setError('')
    try {
      setTakes((await api<{ takes: Take[] }>('recordings' + path + own, body, method)).takes)
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  useEffect(() => {
    let live = true
    api<{ takes: Take[] }>('recordings' + own).then(
      r => live && setTakes(r.takes),
      e => live && setError(err(e)),
    )
    return () => {
      live = false
    }
  }, [active, own])
  async function play(take: Take) {
    setBusy(true)
    setError('')
    try {
      const { frames } = await api<{ frames: Frame[] }>('recordings/' + take.id + own)
      setReplay({ take, frames })
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  return (
    <section class="section recordings">
      <div class="section-head">
        <h2>Recordings</h2>
        <button
          class="text-btn"
          disabled={busy || !duck.online}
          onClick={() => void run(active ? '/stop' : '', {})}
        >
          <i class={'dot ' + (active ? 'recording' : '')} />
          {active ? 'Finish · ' + clock(recording) : 'Record'}
        </button>
      </div>
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      {!takes.length && <p class="hint">Record movement for up to ten minutes and replay it in 3D.</p>}
      {takes.map(take =>
        doomed === take.id ? (
          <div class="line" key={take.id} role="alertdialog" aria-label="Delete this recording?">
            <span>Delete this recording?</span>
            <span class="take-actions">
              <button class="text-btn" ref={focus} onClick={() => doom('')}>
                Keep
              </button>
              <button
                class="text-btn destroy"
                disabled={busy}
                onClick={() => {
                  if (replay?.take.id === take.id) setReplay(null)
                  void run('/' + take.id, undefined, 'DELETE')
                }}
              >
                Delete
              </button>
            </span>
          </div>
        ) : (
          <div class="line" key={take.id}>
            <span>
              {day(take.ts)} · {clock(take.seconds)}
            </span>
            <span class="take-actions">
              <button
                class="text-btn"
                disabled={busy || replay?.take.id === take.id}
                aria-label={'Replay ' + day(take.ts)}
                onClick={() => void play(take)}
              >
                Replay
              </button>
              <a
                class="text-btn"
                href={'/api/recordings/' + take.id + own}
                download={duck.id + '-' + take.id + '.json'}
                aria-label={'Download ' + day(take.ts)}
                title="Download"
              >
                <Icon name="download" size={15} />
              </a>
              <button
                class="text-btn"
                disabled={busy}
                aria-label={'Delete ' + day(take.ts)}
                title="Delete"
                onClick={() => doom(take.id)}
              >
                <Icon name="close" size={14} />
              </button>
            </span>
          </div>
        ),
      )}
    </section>
  )
}

export function ReplayBar({
  replay,
  show,
  close,
  jump,
}: {
  replay: Replay
  jump?: { t: number }
  show: (frame: Frame) => void
  /** Not needed where the page around it has its own way out. */
  close?: () => void
}) {
  const { frames } = replay
  const end = frames[frames.length - 1].t
  const [at, setAt] = useState(0)
  const [playing, setPlayingNow] = useState(true)
  // The timer of a replay that was just paused can still tick once before its effect is cleaned up.
  const going = useRef(true)
  function setPlaying(on: boolean) {
    going.current = on
    setPlayingNow(on)
  }
  const time = useRef(0)
  function seek(value: number) {
    time.current = value
    setAt(value)
    let low = 0
    let high = frames.length - 1
    while (low < high) {
      const middle = Math.ceil((low + high) / 2)
      if (frames[middle].t <= value) low = middle
      else high = middle - 1
    }
    show(frames[low])
  }
  useEffect(() => {
    seek(0)
    setPlaying(true)
  }, [replay])
  useEffect(() => {
    if (!jump) return
    setPlaying(false)
    seek(Math.max(0, Math.min(end, jump.t)))
  }, [jump])
  useEffect(() => {
    if (!playing) return
    let last = performance.now()
    const id = window.setInterval(() => {
      if (!going.current) return
      const now = performance.now()
      const next = Math.min(end, time.current + (now - last) / 1000)
      last = now
      seek(next)
      if (next < end) return
      if (replay.title && !calm()) seek(0)
      else setPlaying(false)
    }, 40)
    return () => clearInterval(id)
  }, [playing, replay])
  return (
    <div class={'replay' + (replay.title ? ' titled' : '')}>
      <b>{replay.title ?? 'Replay'}</b>
      <button
        class="icon"
        aria-label={playing ? 'Pause replay' : 'Play replay'}
        onClick={() => {
          if (!playing && time.current >= end) seek(0)
          setPlaying(!playing)
        }}
      >
        {playing ? <Icon name="pause" size={17} /> : <span class="play-icon" />}
      </button>
      <input
        type="range"
        aria-label="Replay position"
        min={0}
        max={end}
        step="any"
        value={at}
        onInput={e => {
          setPlaying(false)
          seek(e.currentTarget.valueAsNumber)
        }}
      />
      {!replay.title && (
        <output>
          {clock(at)}.{Math.floor(at * 10) % 10} / {clock(end)}.{Math.floor(end * 10) % 10}
        </output>
      )}
      {close && !replay.title && (
        <button class="icon" aria-label="End replay" onClick={close}>
          <Icon name="close" size={17} />
        </button>
      )}
    </div>
  )
}
