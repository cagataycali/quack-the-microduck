import { useEffect, useRef, useState } from 'preact/hooks'
import { api, can, err, type Access, type Duck, type Move } from './api'
import { ComboBuilder } from './Combo'
import type { Command, Show } from './Controls'
import { calm, PolicyVideo, useFilms, type Films } from './Gallery'
import { Icon } from './icons'
import { lasts, origin, reach, mishap, rehearsal, type Practice } from './moves'
import { Rehearsal } from './Rehearsal'
import type { Replay } from './Replay'
import { sure } from './sheet'
import { floorIsClear } from './trips'
import { free, ready, type Flock } from './useFlock'
import './teach.css'

const few = 8
/** Steps of a combo that take the duck somewhere. */
const walks = /^(walk|turn|go) /

type Stage = {
  replay: Replay | null
  setReplay: (replay: Replay | null) => void
}

/** One learned move: its rehearsal plays in the big picture before the duck does it. */
function MovePage({
  move,
  robot,
  films,
  replay,
  setReplay,
  disabled,
  back,
  perform,
  notify,
}: Stage & {
  move: Move
  robot: Flock
  films: Films
  disabled: boolean
  back: () => void
  perform: (seen: string) => void
  notify: (text: string) => void
}) {
  const [run, setRun] = useState<Practice | null>(null)
  const [error, setError] = useState('')
  const [forgetting, setForgetting] = useState(false)
  const top = useRef<HTMLHeadingElement>(null)
  const from = origin(move)
  // With several ducks chosen there is no big picture of one, so the rehearsal plays here.
  const big = !!robot.focus
  const students = robot.targets.filter(d => d.moves.some(m => m.name === move.name))
  const names = students.map(d => d.name).join(', ')
  useEffect(() => {
    top.current?.focus({ preventScroll: true })
    top.current?.closest('.panel-scroll')?.scrollTo(0, 0)
    if (!from) return
    let live = true
    void api<Practice>('moves/rehearse?frames=true', { id: from.id, sha: from.sha })
      .then(answer => {
        if (!live) return
        setRun(answer)
        if (big) setReplay(rehearsal(answer))
      })
      .catch(e => live && setError(err(e)))
    return () => {
      live = false
      setReplay(null)
    }
  }, [])
  const busy = robot.targets.some(d => d.control.effect === move.name)
  async function forget() {
    const text = `Forget ${move.label}? ${names} cannot do it any more. Find moves has it whenever you want it back.`
    if (!(await sure(text, 'Forget it', true))) return
    setForgetting(true)
    try {
      const said = await Promise.all(
        students.map(d => api<{ message: string }>(`moves/${d.id}/${move.name}`, undefined, 'DELETE')),
      )
      notify(said.map(s => s.message).join('. '))
      back()
    } catch (e) {
      setForgetting(false)
      notify(err(e))
    }
  }
  const seen = run ? mishap(run.ok, run.tipped) : mishap(move.trusted, move.tipped)
  return (
    <div class="move-page">
      <button class="text-btn back" onClick={back}>
        <Icon name="chevron" size={16} rotate={90} />
        Moves
      </button>
      <h2 ref={top} tabIndex={-1}>
        {move.label}
      </h2>
      <p class="hint">{[lasts(move.seconds), reach(move)].filter(Boolean).join(', ')}</p>
      <div class="move-acts">
        <button class="primary" disabled={disabled || busy} onClick={() => perform(seen)}>
          {busy ? 'Doing it…' : 'Do it'}
        </button>
        {run && big && (
          <button
            class="secondary"
            onClick={() => setReplay(replay ? null : rehearsal(run))}
            aria-pressed={!!replay}
          >
            {replay ? 'Back to live' : 'Rehearsal'}
          </button>
        )}
      </div>
      {from ? (
        <p class={'verdict' + (seen && ' fell')} role="status">
          <Icon name={seen ? 'alert' : 'check'} size={18} />
          <span>
            <b>{error || (run ? run.text : 'Rehearsing…')}</b>
            {!error && ' A simulated duck did it first, with real physics.'}
            {seen && ' A fall can break a real duck.'}
          </span>
        </p>
      ) : (
        <p class="hint">It came with {names}, so there is no rehearsal to watch.</p>
      )}
      {run && !big && <Rehearsal run={run} />}
      {move.about && <p class="move-about">{move.about}</p>}
      {from && <PolicyVideo title={move.label} card={films[from.repo]} revision={from.sha} />}
      {from && (
        <button class="text-btn destroy" disabled={forgetting} onClick={() => void forget()}>
          {forgetting ? 'Forgetting…' : 'Forget this move…'}
        </button>
      )}
    </div>
  )
}

/** What the ducks have learned, what they can learn, and what people put together themselves. */
export function Teach({
  open,
  robot,
  cfg,
  command,
  setDialog,
  notify,
  replay,
  setReplay,
}: Stage & {
  /** False while another place is in the panel. A combo in the making stays, a rehearsal ends. */
  open: boolean
  robot: Flock
  cfg: Access
  command: Command
  setDialog: Show
  notify: (text: string) => void
}) {
  const [all, setAll] = useState(false)
  const [chosen, choose] = useState('')
  /** Without it a friend only runs what the duck knows already. */
  const teaches = can(cfg, 'teach')
  const list = useRef<HTMLDivElement>(null)
  const films = useFilms(open)
  const { targets } = robot
  const driving = targets.some(d => d.control.driving)
  const moves = [...new Map(targets.flatMap(d => d.moves).map(m => [m.name, m])).values()]
  const page = moves.find(m => m.name === chosen)
  const knows = (name: string) => (d: Duck) =>
    ready(d) && !d.games.includes('solo') && d.moves.some(m => m.name === name)
  const cannot = (move: Move) => driving || !targets.some(knows(move.name))
  const who = targets.length === 1 ? targets[0].name : 'your ducks'
  useEffect(() => choose(''), [open, targets.map(d => d.id).join()])
  function back() {
    const last = chosen
    choose('')
    requestAnimationFrame(() =>
      [...(list.current?.querySelectorAll<HTMLElement>('[data-move]') ?? [])]
        .find(el => el.dataset.move === last)
        ?.focus(),
    )
  }
  useEffect(() => {
    if (!page) return
    const escape = (e: KeyboardEvent) => {
      if (e.key !== 'Escape' || document.querySelector('.page-question:not([hidden]), dialog[open]')) return
      e.stopPropagation()
      back()
    }
    window.addEventListener('keydown', escape, true)
    return () => window.removeEventListener('keydown', escape, true)
  }, [page?.name])
  /** Asks before a real duck does something that went over when a simulated one did it. */
  async function dares(names: string[], which: (d: Duck) => boolean, seen = '') {
    const risky = targets
      .filter(d => which(d) && d.mode === 'robot')
      .flatMap(d =>
        d.moves
          .filter(m => names.includes(m.name))
          .map(m => ({ duck: d.name, label: m.label, how: mishap(m.trusted, m.tipped) || seen })),
      )
      .filter(({ how }) => how)
    const went = [...new Set(risky.map(({ label, how }) => label + ' ' + how))].join(', ')
    const ducks = [...new Set(risky.map(({ duck }) => duck))].join(', ')
    return (
      !risky.length || (await sure(`${went} in its rehearsal. Run it on ${ducks} anyway?`, 'Run it', true))
    )
  }
  async function perform(move: Move, seen = '') {
    if (!(await dares([move.name], ready, seen))) return
    setReplay(null)
    void command('move', { name: move.name }, knows(move.name))
  }
  async function play(steps: string[]) {
    if (!(await dares(steps, free))) return
    if (
      steps.some(step => walks.test(step)) &&
      !(await floorIsClear(targets.filter(free), 'walk in this combo'))
    )
      return
    void command('combo', { steps }, free)
  }
  // A combo has no rehearsal on the server, but a simulated duck of the flock can do it first.
  const real = targets.some(d => d.mode === 'robot')
  const stand = robot.ducks.find(d => d.mode === 'sim' && d.online)
  async function tryOut(steps: string[]) {
    if (!stand) return setDialog('duck')
    robot.show(stand.id)
    await new Promise(requestAnimationFrame)
    void command('combo', { steps }, d => d.id === stand.id && free(d))
  }
  return (
    <>
      <section class="section moves">
        {page ? (
          <MovePage
            key={page.name}
            move={page}
            robot={robot}
            films={films}
            replay={replay}
            setReplay={setReplay}
            disabled={cannot(page)}
            back={back}
            perform={seen => void perform(page, seen)}
            notify={notify}
          />
        ) : (
          <>
            <div class={'section-head' + (moves.length > few ? '' : ' few')}>
              <h2>What {targets.length === 1 ? who : 'they'} can do</h2>
              {moves.length > 4 && (
                <button class="text-btn" aria-expanded={all} onClick={() => setAll(!all)}>
                  {all ? 'Show less' : `All ${moves.length}`}
                </button>
              )}
            </div>
            {!moves.length && <p class="hint">No move learned yet.</p>}
            <div class={'move-list' + (all ? ' all' : '')} ref={list}>
              {moves.slice(0, all ? undefined : few).map(move => {
                const film = films[origin(move)?.repo ?? '']
                return (
                  <button
                    key={move.name}
                    data-move={move.name}
                    class={targets.some(d => d.control.effect === move.name) ? 'playing' : ''}
                    disabled={!teaches && cannot(move)}
                    onClick={() => (teaches ? choose(move.name) : void perform(move))}
                  >
                    {film?.poster && <img src={film.poster} alt="" loading="lazy" />}
                    <span>
                      <b>{move.label}</b>
                      <small>
                        {lasts(move.seconds)}
                        {mishap(move.trusted, move.tipped) && (
                          <em>
                            <Icon name="alert" size={13} />
                            {move.trusted ? 'Tips over' : 'Falls over'}
                          </em>
                        )}
                      </small>
                    </span>
                  </button>
                )
              })}
            </div>
          </>
        )}
      </section>
      {!page && teaches && (
        <section class="section learn">
          <div>
            <h2>Something new</h2>
            <p class="hint">Watch moves that people trained and teach them to {who}.</p>
          </div>
          <button class="primary find-moves" onClick={() => setDialog('moves')}>
            Find moves
          </button>
        </section>
      )}
      <div hidden={!!page}>
        <ComboBuilder
          sounds={cfg.sounds}
          expressions={[...new Set(targets.flatMap(d => d.expressions))]}
          moves={moves}
          agent={can(cfg, 'talk')}
          disabled={driving || !targets.some(free)}
          running={targets.find(d => d.control.combo)?.control.combo ?? null}
          end={() =>
            void robot.stop(
              targets.filter(d => d.control.combo).map(d => d.id),
              'bar',
            )
          }
          play={steps => void play(steps)}
          first={
            real && can(cfg, 'settings')
              ? {
                  label: stand ? `Try it on ${stand.name} first` : 'Add a simulated duck to try it first',
                  run: steps => void tryOut(steps),
                }
              : null
          }
        />
      </div>
    </>
  )
}
