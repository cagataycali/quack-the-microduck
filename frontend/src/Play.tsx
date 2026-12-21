import { useState } from 'preact/hooks'
import { err, fmt, titleCase, type Duck, type GameName } from './api'
import { Icon } from './icons'
import { free, ready, type Flock } from './useFlock'
import './play.css'

type Kind = {
  label: string
  about: string
  name: GameName
  alone?: boolean
  walks?: boolean
  real?: boolean
  icon?: 'gamepad'
}
const kinds: Kind[] = [
  { label: 'Play ball', about: 'Finds the ball and kicks it', name: 'ball', alone: true, walks: true },
  { label: 'Laser chase', about: 'Runs after a dot on the floor', name: 'laser', walks: true },
  { label: 'Wander', about: 'Roams, maps the room and naps by itself', name: 'solo', walks: true },
  { label: 'Theremin', about: 'Plays notes from your hand', name: 'theremin' },
  { label: 'Follow me', about: 'Walks after the person it sees', name: 'follow', walks: true, real: true },
  {
    label: 'Gamepad ball',
    about: 'Kicks on its gamepad’s bumpers',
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
        theremin.hz ? fmt(theremin.hz, ' Hz') : 'no hand in reach',
        theremin.hand != null && `hand at ${(theremin.hand * 100).toFixed(0)} cm`,
      ),
    games.includes('solo') && describe('Wander'),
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
    <button class="text-btn" disabled={pending} onClick={end}>
      <Icon name="close" size={14} />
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

export function Play({ robot, guest, notify, close }: GameProps & { guest: boolean; close?: () => void }) {
  const [pending, setPending] = useState(false)
  const [failure, setFailure] = useState('')
  async function act(
    action: string,
    params: Record<string, string | boolean>,
    which: (d: Duck) => boolean,
  ) {
    if (pending) return
    setPending(true)
    setFailure('')
    try {
      notify(await robot.send(action, params, which))
      close?.()
    } catch (error) {
      if (close) setFailure(err(error))
      else notify(err(error))
    } finally {
      setPending(false)
    }
  }
  const { targets } = robot
  const busy = targets.filter(inGame)
  const news = targets.flatMap(d => gameNews(d).map(line => ({ duck: d, line })))
  const real = targets.filter(d => ready(d) && d.mode === 'robot')
  const able = (kind: Kind) => (d: Duck) =>
    ready(d) &&
    d.seat !== true &&
    (!kind.real || d.mode === 'robot') &&
    !(d.locomotion === 'roller' && kind.name === 'solo') &&
    !running(kind)(d)
  const photographers = (d: Duck) => free(d) && d.mode === 'robot' && d.seat !== true
  function start(kind: Kind) {
    const names = real
      .filter(able(kind))
      .map(d => d.name)
      .join(', ')
    if (
      kind.walks &&
      names &&
      !confirm(
        `${names} will walk without you until you end it or close this page. Is the floor clear, with no stairs or edges?`,
      )
    )
      return
    void act('play', { name: kind.name, on: true, alone: !!kind.alone }, able(kind))
  }
  return (
    <section class="section play">
      <div class="section-head">
        <h2>{close ? targets.map(d => d.name).join(', ') || 'No ducks selected' : 'Play'}</h2>
        {busy.length > 0 && <EndGame robot={robot} notify={notify} />}
      </div>
      {failure && (
        <p role="alert" class="error">
          {failure}
        </p>
      )}
      {close && !targets.some(ready) && !busy.length && (
        <p>
          {targets.length
            ? 'Open Controls to check which ducks are ready to play.'
            : 'Select at least one duck in the flock.'}
        </p>
      )}
      {close && targets.some(d => d.seat) && <p>Use Stand up in Controls before starting a game.</p>}
      {news.length > 0 && (
        <div class="news">
          {news.map(({ duck, line }) => (
            <p key={duck.id + line.split(' · ')[0]}>
              {targets.length > 1 && <b>{duck.name} · </b>}
              {line}
            </p>
          ))}
        </div>
      )}
      <div class="move-list">
        {kinds
          .filter(kind => !kind.real || targets.some(d => d.mode === 'robot'))
          .map(kind => (
            <button
              key={kind.label}
              class={busy.some(running(kind)) ? 'playing' : ''}
              disabled={pending || !targets.some(able(kind))}
              onClick={() => start(kind)}
            >
              {close && (
                <span class={'game-symbol ' + kind.name}>
                  <Icon name={kind.icon ?? symbols[kind.name]} size={21} />
                </span>
              )}
              <b>{kind.label}</b>
              <small>{kind.about}</small>
            </button>
          ))}
        {!close && !guest && targets.some(d => d.mode === 'robot') && (
          <button
            class={targets.some(d => d.control.effect === 'photo') ? 'playing' : ''}
            disabled={pending || !targets.some(photographers)}
            onClick={() => void act('photo', {}, photographers)}
          >
            <b>Take a photo</b>
            <small>Poses, counts down and keeps it</small>
          </button>
        )}
      </div>
    </section>
  )
}
