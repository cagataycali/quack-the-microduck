import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, type Duck } from './api'
import type { createArena, Slot } from './arenaScene'
import { Icon } from './icons'
import './arena.css'

export type Episode = {
  frames: number[][][]
  fps: number
  targets: number[][]
  radius: number
  contact_by_frame: number | null
  score: { success: boolean; closest_m: number; upright: boolean; arrived: number }
}

const modes = [
  ['exchange', 'Crossing', 'Trade opposite corners without touching.'],
  ['orbit', 'Orbit', 'Rotate the square by a quarter turn.'],
  ['wedge', 'Wedge', 'March forward and fold the line into a wedge.'],
]
const shells = ['cream', 'sky', 'lavender', 'graphite'] as const
const inks = ['#dc7714', '#227fc6', '#965cdb', '#009477']
const cm = (d: number) => (100 * d).toFixed(1) + ' cm'
type Scene = Awaited<ReturnType<typeof createArena>>

export function Arena({ ducks, back }: { ducks: Duck[]; back: () => void }) {
  const [offset, rotate] = useState(0)
  const slots: Slot[] = shells.map((color, i) => {
    const d = ducks[(offset + i) % ducks.length]
    return {
      name: i < ducks.length ? d.name : 'Sim ' + (i + 1),
      color: i < ducks.length ? d.color : color,
      ink: inks[i],
    }
  })
  const key = slots.map(d => d.name + d.color).join('/')
  const [mode, choose] = useState(0)
  const [policy, setPolicy] = useState('team')
  const [seed, setSeed] = useState(1)
  const [custom, setCustom] = useState<number[][] | null>(null)
  const [draft, setDraft] = useState<number[][] | null>(null)
  const [selected, select] = useState(0)
  const [run, update] = useState<Episode | null>(null)
  const [failure, fail] = useState('')
  const [playing, play] = useState(false)
  const [speed, rate] = useState(1)
  const [at, seek] = useState(0)
  const [ready, loaded] = useState(false)
  const [gpuError, webgl] = useState(false)
  const canvas = useRef<HTMLCanvasElement>(null)
  const labels = useRef<HTMLElement[]>([])
  const view = useRef<Scene | null>(null)
  const last = run ? run.frames.length - 1 : 0
  const ended = !!run && at === last
  const goals = draft ?? run?.targets
  const [task, title, detail] = modes[mode]
  const time = (frame: number) => (frame / (run?.fps ?? 25)).toFixed(1) + 's'
  const distances = slots.map((_, i) => {
    if (!run || !goals) return 0
    const [x, y] = run.frames[at][i]
    return Math.hypot(goals[i][0] - x, goals[i][1] - y)
  })
  const arrived = run ? distances.filter(d => d <= run.radius).length : 0
  const contact = run?.contact_by_frame != null && at >= run.contact_by_frame
  useEffect(() => {
    let live = true
    loaded(false)
    void import('./arenaScene')
      .then(mod => (live ? mod.createArena(canvas.current!, labels.current, slots) : null))
      .then(scene => {
        if (!scene) return
        if (live) {
          view.current = scene
          loaded(true)
        } else scene.dispose()
      })
      .catch(() => {
        if (live) webgl(true)
      })
    return () => {
      live = false
      view.current?.dispose()
      view.current = null
    }
  }, [key])
  useEffect(() => {
    let live = true
    update(null)
    seek(0)
    play(false)
    fail('')
    setDraft(null)
    api<Episode>('arena', { mode: task, policy, seed, targets: custom })
      .then(data => {
        if (!live) return
        update(data)
        play(!matchMedia('(prefers-reduced-motion: reduce)').matches)
      })
      .catch(error => {
        if (live) fail(err(error))
      })
    return () => {
      live = false
    }
  }, [task, policy, seed, custom])
  useEffect(() => {
    if (!run || !playing || !ready) return
    let id = 0
    const start = performance.now()
    function next(now: number) {
      const frame = Math.min(last, at + Math.floor(((now - start) * run!.fps * speed) / 1000))
      seek(frame)
      if (frame >= last) play(false)
      else id = requestAnimationFrame(next)
    }
    id = requestAnimationFrame(next)
    return () => cancelAnimationFrame(id)
  }, [playing, run, ready, speed])
  useEffect(() => {
    if (run && ready) view.current?.render(run, at, draft ?? run.targets, !!draft)
  }, [run, ready, at, draft])
  function edit() {
    if (!run) return
    play(false)
    seek(0)
    select(0)
    setDraft(run.targets)
    view.current?.reset(true)
  }
  function place(x: number, y: number) {
    const point = view.current?.place(x, y)
    if (!point || !draft) return
    setDraft(draft.map((p, i) => (i === selected ? point : p)))
    select((selected + 1) % 4)
  }
  const crowded = draft?.some(([x, y], i) =>
    draft.some(([a, b], j) => j !== i && Math.hypot(x - a, y - b) < 0.21),
  )
  return (
    <>
      <nav class="team-bar">
        <button onClick={back}>
          <Icon name="chevron" rotate={90} size={17} />
          Dashboard
        </button>
        <strong>Team arena</strong>
        <span>Simulation only</span>
      </nav>
      <main class="arena">
        <section class="pitch">
          <div class="field">
            <canvas
              ref={canvas}
              role="img"
              aria-label="Four ducks in one MuJoCo world"
              class={draft ? 'placing' : ''}
              onClick={e => place(e.clientX, e.clientY)}
              onDblClick={() => {
                if (!draft) view.current?.reset()
              }}
            />
            {slots.map((s, i) => (
              <span
                class="team-pin"
                hidden={!ready || !run}
                ref={el => {
                  if (el) labels.current[i] = el
                }}
                style={{ borderColor: s.ink }}
              >
                {s.name}
              </span>
            ))}
            <div class="arena-stamp">
              <b>{custom || draft ? 'Custom targets' : title}</b>
              <span>
                {draft
                  ? 'Tap the ground to place ' + slots[selected].name
                  : custom
                    ? 'Reach all four new targets.'
                    : detail}
              </span>
            </div>
            <div class="arena-camera">
              <button onClick={() => view.current?.reset(true)} title="Top view" aria-label="Top view">
                <Icon name="map" />
              </button>
              <button onClick={() => view.current?.reset()} title="Reset camera" aria-label="Reset camera">
                <Icon name="orbit" />
              </button>
            </div>
            {(!ready || !run) && (
              <div class="arena-wait" role="status">
                {gpuError ? 'WebGL unavailable' : failure || 'Simulating four ducks…'}
              </div>
            )}
            {run && !draft && (
              <div role="status" class={'arena-outcome ' + (contact ? 'hit' : '')}>
                {contact
                  ? 'Contact detected'
                  : ended
                    ? run.score.success
                      ? 'All four arrived'
                      : run.score.upright
                        ? 'Time up'
                        : 'Lost balance'
                    : arrived + ' / 4 at target'}
              </div>
            )}
          </div>
          <div class="transport">
            <button
              aria-label={ended ? 'Replay' : playing ? 'Pause' : 'Play'}
              disabled={!run || !!draft}
              onClick={() => {
                if (ended) seek(0)
                play(!playing)
              }}
            >
              {ended ? (
                <Icon name="turn" />
              ) : playing ? (
                <Icon name="pause" />
              ) : (
                <svg width="17" height="17" viewBox="0 0 16 16" aria-hidden="true">
                  <path fill="currentColor" d="M3 1L15 8L3 15Z" />
                </svg>
              )}
            </button>
            <input
              type="range"
              min={0}
              max={last}
              step={1}
              value={at}
              disabled={!run || !!draft}
              aria-label="Arena time"
              onInput={e => {
                play(false)
                seek(+e.currentTarget.value)
              }}
            />
            <output>
              {time(at)} / {time(last)}
            </output>
            <button aria-label="Change playback speed" onClick={() => rate(speed === 2 ? 0.5 : speed * 2)}>
              {speed}×
            </button>
          </div>
        </section>
        <aside class="team-tools">
          <h2>Team task</h2>
          <div class="team-options">
            {modes.map(([, label], i) => (
              <button
                aria-pressed={mode === i && !custom}
                onClick={() => {
                  setCustom(null)
                  setDraft(null)
                  choose(i)
                }}
              >
                {label}
              </button>
            ))}
          </div>
          <div class="team-options">
            <button aria-pressed={policy === 'team'} onClick={() => setPolicy('team')}>
              MAPPO
            </button>
            <button aria-pressed={policy === 'direct'} onClick={() => setPolicy('direct')}>
              Independent
            </button>
          </div>
          <p>
            {policy === 'team'
              ? 'Each duck adjusts its route and pace as teammates move.'
              : 'Each duck heads straight for its own target, ignoring teammates.'}
          </p>
          <div class="team-roll">
            <span>Seed {seed}</span>
            <button
              onClick={() => {
                setSeed((seed % 999999) + 1)
                setCustom(null)
              }}
            >
              <Icon name="turn" size={15} />
              New start
            </button>
          </div>
          <div class="team-roll">
            <h2>Flock</h2>
            {ducks.length > 4 ? (
              <button onClick={() => rotate((offset + 1) % ducks.length)}>Rotate roster</button>
            ) : (
              <small>Distance to goal</small>
            )}
          </div>
          <div class="team-roster">
            {slots.map((s, i) => (
              <button disabled={!draft} aria-pressed={!!draft && selected === i} onClick={() => select(i)}>
                <i style={{ background: s.ink }} />
                <b>{s.name}</b>
                {run && distances[i] <= run.radius && <Icon name="check" size={15} />}
                <output>{run ? cm(distances[i]) : '—'}</output>
              </button>
            ))}
          </div>
          {draft ? (
            <>
              {crowded && <p role="alert">Keep targets at least 21 cm apart.</p>}
              <div class="team-options">
                <button onClick={() => setDraft(null)}>Cancel</button>
                <button
                  aria-pressed="true"
                  disabled={!!crowded}
                  onClick={() => {
                    setCustom(draft.map(p => p.slice()))
                    setDraft(null)
                  }}
                >
                  Run targets
                </button>
              </div>
            </>
          ) : (
            <button class="team-edit" onClick={edit} disabled={!run}>
              <Icon name="reset" size={16} />
              Move targets
            </button>
          )}
          <div class="team-info">
            <span>
              Goal radius <b>8.5 cm</b>
            </span>
            <span>
              Closest pair <b>{run && ended ? cm(run.score.closest_m) : '—'}</b>
            </span>
          </div>
          <small>MuJoCo · 4 simulated robots · 1 shared world</small>
        </aside>
      </main>
    </>
  )
}
