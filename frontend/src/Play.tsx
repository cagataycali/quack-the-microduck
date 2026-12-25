import { useEffect, useRef, useState } from 'preact/hooks'
import { can, err, titleCase, type Access, type Duck, type GameName } from './api'
import { Icon, type IconName } from './icons'
import { doing, explore, lookAround } from './map'
import { looksFirst } from './MapView'
import { floorIsClear, trips } from './trips'
import { ready, type Flock } from './useFlock'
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
const follow: Kind = {
  label: 'Follow me',
  about: 'Walks after the person it sees',
  name: 'follow',
  walks: 'after the person it sees',
  real: true,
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

type Tile = {
  label: string
  about: string
  icon: IconName
  can: boolean
  on: boolean
  press: () => void
}

/** What to press for it. A duck that sits gets up first. */
function useStarts({ robot, notify }: GameProps) {
  const [pending, setPending] = useState(false)
  const { targets } = robot
  const able = (kind: Kind) => (d: Duck) =>
    ready(d) &&
    (!kind.real || d.mode === 'robot') &&
    !(d.locomotion === 'roller' && kind.name === 'solo') &&
    !running(kind)(d)
  const photographers = (d: Duck) => ready(d) && d.mode === 'robot'
  async function act(
    action: string,
    params: Record<string, string | boolean>,
    which: (d: Duck) => boolean,
  ) {
    if (pending) return
    setPending(true)
    try {
      if (await robot.onFeet(which)) notify(await robot.send(action, params, which))
    } catch (error) {
      notify(err(error))
    } finally {
      setPending(false)
    }
  }
  async function start(kind: Kind) {
    const ducks = targets.filter(able(kind))
    const up = ducks.some(d => d.seat) ? 'stand up and ' : ''
    if (
      kind.walks &&
      !(await floorIsClear(
        ducks,
        `${up}walk without you ${kind.walks}, until you end it, press Stop or close this page`,
      ))
    )
      return
    void act('play', { name: kind.name, on: true, alone: !!kind.alone }, able(kind))
  }
  const game = (kind: Kind): Tile => ({
    label: kind.label,
    about: kind.about,
    icon: kind.icon ?? symbols[kind.name],
    can: targets.some(able(kind)),
    on: targets.some(d => inGame(d) && running(kind)(d)),
    press: () => void start(kind),
  })
  const photo: Tile = {
    label: 'Take a photo',
    about: 'Poses, counts down and keeps the picture',
    icon: 'capture',
    can: targets.some(photographers),
    on: targets.some(d => d.control.effect === 'photo'),
    press: () => void act('photo', {}, photographers),
  }
  return { pending, game, photo, real: targets.some(d => d.mode === 'robot') }
}

const Tiles = ({ tiles, pending }: { tiles: Tile[]; pending: boolean }) => (
  <div class="tiles">
    {tiles.map(({ label, about, icon, can, on, press }) => (
      <button
        key={label}
        class={'tile' + (on ? ' playing' : '')}
        disabled={pending || !can}
        onClick={press}
      >
        <Icon name={icon} size={20} />
        <b>{label}</b>
        <small>{about}</small>
      </button>
    ))}
  </div>
)

/** What people come here for: the duck goes with them, or its own way. */
export function Alone({ robot, cfg, notify }: GameProps & { cfg: Access }) {
  const { pending, game, real } = useStarts({ robot, notify })
  const mapped = can(cfg, 'map') ? robot.focus : null
  const step = (name: string) => mapped?.control.combo?.steps[mapped.control.combo.at] === name
  const trip = mapped && trips(mapped, robot, notify)
  const roams = !!mapped && ready(mapped) && !!mapped.map?.seen
  // The first button below already says “Let it look around”.
  const knows = !!mapped && !looksFirst(doing(mapped, robot.grids[mapped.id]).kind)
  const seated = robot.targets.filter(d => ready(d) && d.seat).map(d => d.name)
  return (
    <section class="section alone" aria-label="On its own">
      <Tiles
        pending={pending}
        tiles={[
          ...(real ? [game(follow)] : []),
          game(wander),
          ...(trip && knows
            ? [
                {
                  label: 'Explore',
                  about: 'Walks once to where its map ends',
                  icon: 'map' as const,
                  can: roams,
                  on: step(explore),
                  press: () => void trip.explore(),
                },
                {
                  label: 'Look around',
                  about: 'Turns on the spot and draws the room',
                  icon: 'eye' as const,
                  can: roams,
                  on: step(lookAround),
                  press: () => void trip.lookAround(),
                },
              ]
            : []),
        ]}
      />
      {!!seated.length && (
        <p class="hint">
          {seated.join(' and ')} {seated.length > 1 ? 'sit' : 'sits'} now, and{' '}
          {seated.length > 1 ? 'stand' : 'stands'} up first.
        </p>
      )}
    </section>
  )
}

export function Games({ robot, cfg, notify }: GameProps & { cfg: Access }) {
  const { pending, game, photo, real } = useStarts({ robot, notify })
  return (
    <section class="section play">
      <div class="section-head">
        <h2>Games</h2>
      </div>
      <Tiles
        pending={pending}
        tiles={[
          ...kinds.filter(kind => !kind.real || real).map(game),
          ...(can(cfg, 'photos') && real ? [photo] : []),
        ]}
      />
      <p class="hint">A game goes on until you press End or Stop, or leave the dashboard.</p>
    </section>
  )
}
