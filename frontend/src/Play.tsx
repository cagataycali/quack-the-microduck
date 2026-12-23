import { useEffect, useRef, useState } from 'preact/hooks'
import { can, err, titleCase, type Access, type Duck, type GameName } from './api'
import { Icon, type IconName } from './icons'
import { doing, explore, lookAround } from './map'
import { looksFirst } from './MapView'
import { floorIsClear, trips } from './trips'
import { canEnable, free, ready, type Flock } from './useFlock'
import './play.css'

type Kind = {
  label: string
  about: string
  name: GameName
  alone?: boolean
  /** Where a real duck walks without anybody at the controls, for the question that comes first. */
  walks?: string
  real?: boolean
  icon?: 'gamepad'
}
const wander: Kind = {
  label: 'Wander',
  about: 'Goes where it likes, looks around and naps',
  name: 'solo',
  walks: 'wherever it likes',
}
const kinds: Kind[] = [
  {
    label: 'Play ball',
    about: 'Finds its purple ball and kicks it',
    name: 'ball',
    alone: true,
    walks: 'after its ball and kick it',
  },
  {
    label: 'Laser chase',
    about: 'Runs after a dot of light on the floor',
    name: 'laser',
    walks: 'after a dot on the floor',
  },
  { label: 'Theremin', about: 'Plays notes when a hand is at its beak', name: 'theremin' },
  {
    label: 'Follow me',
    about: 'Walks after the person it sees',
    name: 'follow',
    walks: 'after the person it sees',
    real: true,
  },
  {
    label: 'Gamepad ball',
    about: 'Puts the kicks on its gamepad’s bumpers',
    name: 'ball',
    real: true,
    icon: 'gamepad',
  },
]

const symbols = { ball: 'ball', solo: 'solo', laser: 'laser', theremin: 'audio', follow: 'user' } as const

const running = (kind: Kind) => (duck: Duck) =>
  duck.games.includes(kind.name) && (kind.name !== 'ball' || !!duck.play.ball?.alone === !!kind.alone)

const away = (target: [number, number] | null | undefined) =>
  target && `${Math.hypot(...target).toFixed(2)} m away`

export function gameDetails({ play, games }: Duck) {
  const { ball, laser, theremin, follow, chorale } = play
  const describe = (title: string, ...parts: (string | false | null | undefined)[]) => ({
    title,
    detail: parts.filter(Boolean).join(' · '),
  })
  return [
    ball && !ball.alone && describe('Gamepad ball'),
    ball?.alone &&
      describe(
        'Ball game',
        titleCase(ball.phase || 'searching'),
        ball.at || ball.target ? away(ball.target) : 'no ball in sight',
        ball.kicks != null && `${ball.kicks} ${ball.kicks === 1 ? 'kick' : 'kicks'}`,
      ),
    laser && describe('Laser chase', laser.at || laser.target ? away(laser.target) : 'no dot in sight'),
    theremin &&
      describe(
        'Theremin',
        theremin.hz ? 'Plays ' + (theremin.note ?? 'a note') : 'Hold a hand at its beak',
        theremin.hand != null && `hand at ${(theremin.hand * 100).toFixed(0)} cm`,
      ),
    games.includes('solo') && describe('Wandering', 'It goes where it likes'),
    follow && describe('Follows ' + (follow.what || 'what it sees'), away(follow.target)),
    chorale && describe('Sings with other ducks', chorale.voices != null && `${chorale.voices} voices`),
  ].filter((item): item is ReturnType<typeof describe> => !!item)
}

export function gameNews(duck: Duck) {
  return gameDetails(duck).map(({ title, detail }) => (detail ? title + ' · ' + detail : title))
}

/** After Stop, the way back is where people are, also without a panel. The panels have their own. */
export function PausedBar({ robot, notify, enable }: GameProps & { enable: () => void }) {
  const paused = robot.targets.filter(d => d.control.paused && canEnable(robot.guest)(d))
  if (!paused.length) return null
  const real = paused.some(d => d.mode === 'robot')
  const resume = () => robot.send('arm', {}, d => paused.some(p => p.id === d.id)).then(notify)
  return (
    <section class="game-bar" aria-label="Paused">
      <Icon name="pause" size={20} />
      <div>
        <b>{robot.targets.length > 1 && paused.map(d => d.name).join(', ') + ' · '}Paused</b>
        Stays still until you go on
      </div>
      <button
        class="primary small"
        onClick={() => (real ? enable() : void resume().catch(e => notify(err(e))))}
      >
        {real ? 'Enable controls' : 'Resume'}
      </button>
    </section>
  )
}

type GameProps = { robot: Flock; notify: (text: string) => void }

const inGame = (d: Duck) => d.online && d.games.length > 0

function EndGame({ robot, notify }: GameProps) {
  const [pending, setPending] = useState(false)
  async function end() {
    if (pending) return
    setPending(true)
    try {
      notify(await robot.send('play', { on: false }, inGame))
    } catch (error) {
      notify(err(error))
    } finally {
      setPending(false)
    }
  }
  return (
    <button class="secondary end-game" disabled={pending} onClick={end}>
      {pending ? 'Ending…' : robot.targets.filter(inGame).length > 1 ? 'End games' : 'End game'}
    </button>
  )
}

export function GameBar({ robot, notify }: GameProps) {
  const playing = robot.targets.filter(inGame)
  if (!playing.length) return null
  const single = playing.length === 1
  const names = playing.map(d => d.name).join(', ')
  const { title, detail } = single
    ? (gameDetails(playing[0])[0] ?? { title: 'Game in progress', detail: '' })
    : { title: playing.length + ' ducks playing', detail: names }
  return (
    <section class="game-bar" aria-label="Current game">
      <Icon name={single ? symbols[playing[0].games[0]] : 'gamepad'} size={20} />
      <div>
        <b>
          {single && !robot.focus && names + ' · '}
          {title}
        </b>
        {detail}
      </div>
      <EndGame robot={robot} notify={notify} />
    </section>
  )
}

/** What plays right now, for every chosen duck, and the way to end it. */
export function Playing({ robot, notify }: GameProps) {
  const { targets } = robot
  const box = useRef<HTMLDivElement>(null)
  const plays = targets.some(inGame)
  // It stands above the button that started the game, and holds the one that ends it.
  useEffect(() => {
    if (plays) box.current?.scrollIntoView({ block: 'nearest' })
  }, [plays])
  if (!plays) return null
  return (
    <div class="playing-now" ref={box}>
      <div role="status">
        {targets.filter(inGame).flatMap(duck =>
          gameDetails(duck).map(({ title, detail }) => (
            <p key={duck.id + title}>
              <b>
                {targets.length > 1 && duck.name + ' · '}
                {title}
              </b>
              <span>{detail}</span>
            </p>
          )),
        )}
      </div>
      <EndGame robot={robot} notify={notify} />
    </div>
  )
}

/** What a duck can do by itself: find its own way, and play. */
export function Play({ robot, cfg, notify, enable }: GameProps & { cfg: Access; enable: () => void }) {
  const [pending, setPending] = useState(false)
  async function act(
    action: string,
    params: Record<string, string | boolean>,
    which: (d: Duck) => boolean,
  ) {
    if (pending) return
    setPending(true)
    try {
      notify(await robot.send(action, params, which))
    } catch (error) {
      notify(err(error))
    } finally {
      setPending(false)
    }
  }
  const { targets } = robot
  const mapped = can(cfg, 'map') ? robot.focus : null
  const waiting = targets.some(d => d.mode === 'robot' && canEnable(robot.guest)(d))
  const able = (kind: Kind) => (d: Duck) =>
    ready(d) &&
    d.seat !== true &&
    (!kind.real || d.mode === 'robot') &&
    !(d.locomotion === 'roller' && kind.name === 'solo') &&
    !running(kind)(d)
  const photographers = (d: Duck) => free(d) && d.mode === 'robot' && d.seat !== true
  async function start(kind: Kind) {
    if (
      kind.walks &&
      !(await floorIsClear(
        targets.filter(able(kind)),
        `walk without you ${kind.walks}, until you end it, press Stop or close this page`,
      ))
    )
      return
    void act('play', { name: kind.name, on: true, alone: !!kind.alone }, able(kind))
  }
  /** Where the controls are off, a press leads to them. A button that does nothing would look broken. */
  const tile = (
    label: string,
    about: string,
    icon: IconName,
    can: boolean,
    on: boolean,
    press: () => void,
  ) => (
    <button
      key={label}
      class={'tile' + (on ? ' playing' : '')}
      disabled={pending || (!can && (on || !waiting))}
      onClick={can ? press : enable}
    >
      <Icon name={icon} size={20} />
      <b>{label}</b>
      <small>{about}</small>
    </button>
  )
  const game = (kind: Kind) =>
    tile(
      kind.label,
      kind.about,
      kind.icon ?? symbols[kind.name],
      targets.some(able(kind)),
      targets.some(d => inGame(d) && running(kind)(d)),
      () => void start(kind),
    )
  const step = (name: string) => mapped?.control.combo?.steps[mapped.control.combo.at] === name
  const trip = mapped && trips(mapped, robot, notify)
  const roams = !!mapped && free(mapped) && !!mapped.map?.seen
  // The panel's first button already says “Let it look around”.
  const knows = !!mapped && !looksFirst(doing(mapped, robot.grids[mapped.id]).kind)
  return (
    <>
      <section class="section alone">
        <div class="section-head">
          <h2>On its own</h2>
        </div>
        {targets.some(d => d.seat) && (
          <div class="seated">
            <p class="hint">A sitting duck cannot walk or play.</p>
            <button
              class="text-btn"
              disabled={!targets.some(d => free(d) && d.seat)}
              onClick={() => void act('seat', { name: 'stand' }, d => free(d) && d.seat === true)}
            >
              <Icon name="sit" size={15} />
              Stand up
            </button>
          </div>
        )}
        <div class="tiles">
          {trip &&
            knows &&
            tile(
              'Look around',
              'Turns on the spot and draws the room',
              'eye',
              roams,
              step(lookAround),
              () => void trip.lookAround(),
            )}
          {trip &&
            knows &&
            tile(
              'Explore',
              'Walks once to where its map ends',
              'map',
              roams,
              step(explore),
              () => void trip.explore(),
            )}
          {game(wander)}
        </div>
      </section>
      <section class="section play">
        <div class="section-head">
          <h2>Games</h2>
        </div>
        <p class="hint">A game goes on until you press End or Stop, or leave the dashboard.</p>
        <div class="tiles">
          {kinds.filter(kind => !kind.real || targets.some(d => d.mode === 'robot')).map(game)}
          {can(cfg, 'photos') &&
            targets.some(d => d.mode === 'robot') &&
            tile(
              'Take a photo',
              'Poses, counts down and keeps the picture',
              'capture',
              targets.some(photographers),
              targets.some(d => d.control.effect === 'photo'),
              () => void act('photo', {}, photographers),
            )}
        </div>
      </section>
    </>
  )
}
