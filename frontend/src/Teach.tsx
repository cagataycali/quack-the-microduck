import { useEffect, useRef, useState } from 'preact/hooks'
import { api, can, err, type Access, type Duck, type Move } from './api'
import { ComboBuilder } from './Combo'
import type { Command, Show } from './Controls'
import { calm, PolicyVideo, title, useFilms, useFresh, type Films } from './Gallery'
import { Icon } from './icons'
import { lasts, origin, reach, mishap, rehearsal, type Practice } from './moves'
import { Rehearsal } from './Rehearsal'
import type { Replay } from './Replay'
import { sure } from './sheet'
import { floorIsClear } from './trips'
import { ready, type Flock } from './useFlock'
import './teach.css'

const few = 8
/** Steps of a combo that take the duck somewhere. */
const walks = /^(walk|turn|go) /

type Stage = {
  replay: Replay | null
  setReplay: (replay: Replay | null) => void
}

/** Takes a move off these ducks. Each says what became of it. */
const drop = async (ducks: Duck[], move: Move) =>
  (
    await Promise.all(
      ducks
        .filter(d => d.moves.some(m => m.name === move.name))
        .map(d =>
          api<{ message: string }>(`moves/${d.id}/${encodeURIComponent(move.name)}`, undefined, 'DELETE'),
        ),
    )
  ).map(answer => answer.message)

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
      notify((await drop(students, move)).join('. '))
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

/** The way to moves that these ducks do not know yet, with a few of them to begin with. */
function SomethingNew({
  open,
  moves,
  who,
  find,
}: {
  open: boolean
  moves: Move[]
  who: string
  find: (id?: string) => void
}) {
  const fresh = useFresh(open, new Set(moves.map(m => origin(m)?.repo)))
  return (
    <section class="section learn">
      <div>
        <h2>Something new</h2>
        <p class="hint">Watch moves that people trained and teach them to {who}.</p>
      </div>
      <button class="primary find-moves" onClick={() => find()}>
        Find moves
      </button>
      {!!fresh.length && (
        <div class="posters">
          {fresh.map(({ id, poster }) => (
            <button key={id} onClick={() => find(id)}>
              <img src={poster} alt="" loading="lazy" onError={e => (e.currentTarget.hidden = true)} />
              <b>{title(id)}</b>
            </button>
          ))}
        </div>
      )}
    </section>
  )
}

/** Several moves at once make room for new ones. */
function TidyUp({
  moves,
  robot,
  done,
  notify,
}: {
  moves: Move[]
  robot: Flock
  done: () => void
  notify: (text: string) => void
}) {
  const [picked, pick] = useState<string[]>([])
  const [at, setAt] = useState(0)
  const [error, setError] = useState('')
  const chosen = moves.filter(m => picked.includes(m.name))
  async function forget() {
    const ducks = robot.targets.filter(d => d.moves.some(m => picked.includes(m.name)))
    const names = ducks.map(d => d.name).join(', ')
    const labels = chosen.map(m => m.label).join(', ')
    const text = `Forget ${labels}? ${names} cannot do ${chosen.length > 1 ? 'them' : 'it'} any more. Find moves has ${chosen.length > 1 ? 'them' : 'it'} whenever you want.`
    if (!(await sure(text, chosen.length > 1 ? `Forget ${chosen.length} moves` : 'Forget it', true))) return
    setError('')
    let gone = 0
    try {
      // The robot loads its moves again after each one, so they go one by one.
      for (const move of chosen) {
        setAt(++gone)
        await drop(ducks, move)
        pick(old => old.filter(name => name !== move.name))
      }
      notify(chosen.length > 1 ? `Forgot ${chosen.length} moves` : `Forgot ${chosen[0].label}`)
      done()
    } catch (e) {
      setError(err(e))
    } finally {
      setAt(0)
    }
  }
  return (
    <>
      <div class="section-head">
        <h2>Tidy up</h2>
        <button class="text-btn" disabled={!!at} onClick={done}>
          Done
        </button>
      </div>
      <p class="hint">Choose what to forget. You can teach it again at any time.</p>
      <div class="move-list all">
        {moves.map(move => (
          <button
            key={move.name}
            role="checkbox"
            aria-checked={picked.includes(move.name)}
            disabled={!!at || !origin(move)}
            title={origin(move) ? undefined : 'It came with the duck'}
            onClick={() =>
              pick(old =>
                old.includes(move.name) ? old.filter(n => n !== move.name) : [...old, move.name],
              )
            }
          >
            <i class="tick">{picked.includes(move.name) && <Icon name="check" size={15} />}</i>
            <span>
              <b>{move.label}</b>
              {!origin(move) && <small>Came with it</small>}
            </span>
          </button>
        ))}
      </div>
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      <div class="tidy-foot">
        <button class="secondary destroy" disabled={!chosen.length || !!at} onClick={() => void forget()}>
          {at
            ? `Forgetting ${at}…`
            : chosen.length > 1
              ? `Forget ${chosen.length} moves…`
              : chosen.length
                ? `Forget ${chosen[0].label}…`
                : 'Nothing chosen'}
        </button>
      </div>
    </>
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
  const [tidy, setTidy] = useState(false)
  const [chosen, choose] = useState('')
  /** Without it a friend only runs what the duck knows already. */
  const teaches = can(cfg, 'teach')
  const list = useRef<HTMLDivElement>(null)
  const films = useFilms(open)
  const { targets } = robot
  const moves = [...new Map(targets.flatMap(d => d.moves).map(m => [m.name, m])).values()]
  const page = moves.find(m => m.name === chosen)
  const knows = (name: string) => (d: Duck) => ready(d) && d.moves.some(m => m.name === name)
  const cannot = (move: Move) => !targets.some(knows(move.name))
  const who = targets.length === 1 ? targets[0].name : 'your ducks'
  useEffect(() => {
    choose('')
    setTidy(false)
  }, [open, targets.map(d => d.id).join()])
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
    if (!(await dares(steps, ready))) return
    if (
      steps.some(step => walks.test(step)) &&
      !(await floorIsClear(targets.filter(ready), 'walk in this combo'))
    )
      return
    void command('combo', { steps }, ready)
  }
  // A combo has no rehearsal on the server, but a simulated duck of the flock can do it first.
  const real = targets.some(d => d.mode === 'robot')
  const stand = robot.ducks.find(d => d.mode === 'sim' && d.online)
  async function tryOut(steps: string[]) {
    if (!stand) return setDialog('duck')
    robot.show(stand.id)
    await new Promise(requestAnimationFrame)
    void command('combo', { steps }, d => d.id === stand.id && ready(d))
  }
  return (
    <>
      {!page && !tidy && teaches && (
        <SomethingNew open={open} moves={moves} who={who} find={id => setDialog('moves', id)} />
      )}
      <section class="section moves">
        {tidy ? (
          <TidyUp moves={moves} robot={robot} done={() => setTidy(false)} notify={notify} />
        ) : page ? (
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
            {teaches && moves.filter(origin).length > 1 && (
              <button class="text-btn tidy" onClick={() => setTidy(true)}>
                Tidy up…
              </button>
            )}
          </>
        )}
      </section>
      <div hidden={!!page || tidy}>
        <ComboBuilder
          sounds={cfg.sounds}
          expressions={[...new Set(targets.flatMap(d => d.expressions))]}
          moves={moves}
          agent={can(cfg, 'talk')}
          disabled={!targets.some(ready)}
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
