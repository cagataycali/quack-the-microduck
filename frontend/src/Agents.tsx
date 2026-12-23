import { useState } from 'preact/hooks'
import { err, type Settings } from './api'
import { list, memoryState, telegramState, thinkersState, voiceState, type State } from './agents/states'
import { Telegram } from './agents/Telegram'
import { Thinker } from './agents/Thinker'
import { DuckVoice, Voice } from './agents/Voice'
import type { DialogName } from './Controls'
import type { IconName } from './icons'
import { Memory } from './Memory'
import { Group, Row } from './sheet'
import { useAgents } from './useAgents'
import type { Flock } from './useFlock'
import './agents.css'

const pages = ['voice', 'telegram', 'thinker', 'live', 'memory'] as const
type PageName = (typeof pages)[number] | `duck ${string}`

/** The four ways a duck does more than answer here: each one's state on one page, and a page for each. */
export function Agents({
  first,
  done,
  go,
  robot,
  cfg,
}: {
  /** The page to open at. From there the way back leads out again. */
  first: string
  done: () => void
  go: (name: DialogName, about?: string) => void
  robot: Flock
  cfg: Settings
}) {
  const { info, error, setError, busy, act } = useAgents(true, 2500)
  const [page, setPage] = useState<PageName | undefined>(() => pages.find(p => p === first))
  // Until somebody chooses one, the duck that is live, or the one that somebody looks at.
  const [chosen, choose] = useState('')
  if (!info) return error ? <p class="error">{error}</p> : <p role="status">Loading…</p>
  const open = (next?: PageName) => {
    setError('')
    setPage(next)
  }
  const back = () => (page === first ? done() : open(undefined))
  const card = { info, act, busy }
  const who = robot.ducks.length ? list(robot.ducks.map(d => d.name)) : cfg.name
  const duck =
    chosen ||
    (robot.ducks.find(d => info.thinkers[d.id]?.live) ?? robot.focus ?? robot.targets[0] ?? robot.ducks[0])
      ?.id
  const device = info.voice.devices.find(d => 'duck ' + d.slug === page)
  const failed = error && (
    <p class="error" role="alert">
      {error}
    </p>
  )
  if (device)
    return (
      <>
        {failed}
        <DuckVoice {...card} key={device.slug} robot={robot} duck={device} back={() => open('voice')} />
      </>
    )
  if (page === 'voice')
    return (
      <>
        {failed}
        <Voice {...card} robot={robot} who={who} back={back} open={slug => open(`duck ${slug}`)} />
      </>
    )
  if (page === 'telegram' && !cfg.guest)
    return (
      <>
        {failed}
        <Telegram {...card} report={e => setError(err(e))} who={who} back={back} />
      </>
    )
  if (page === 'thinker' || page === 'live')
    return (
      <>
        {failed}
        <Thinker
          {...card}
          robot={robot}
          cfg={cfg}
          chosen={duck}
          choose={choose}
          live={page === 'live'}
          open={open}
          go={go}
          report={setError}
          back={page === 'live' && page !== first ? () => open('thinker') : back}
        />
      </>
    )
  if (page === 'memory')
    return (
      <>
        {failed}
        <Memory {...card} back={back} choose={() => go('settings', 'agent')} />
      </>
    )
  const line = (icon: IconName, title: string, next: PageName, state: State) => (
    <Row
      icon={icon}
      title={title}
      about={state.about}
      warn={state.warn}
      value={state.value}
      open={() => open(next)}
    />
  )
  return (
    <>
      {failed}
      {!info.locked && (
        <Group>
          {line('mic', 'Voice', 'voice', voiceState(info, who))}
          {/* Whoever is on Telegram stays there, so only the owner lets people in. */}
          {!cfg.guest && line('send', 'Telegram', 'telegram', telegramState(info, who))}
          {line('bulb', 'Thinker', 'thinker', thinkersState(info, robot.ducks))}
        </Group>
      )}
      <Group>{line('note', 'Memory', 'memory', memoryState(info))}</Group>
      {info.locked && (
        <p>
          In the demo {who} talks and remembers. On a dashboard of your own it also listens and speaks,
          answers on Telegram and acts by itself.
        </p>
      )}
    </>
  )
}
