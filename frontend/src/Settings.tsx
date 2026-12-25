import { useEffect, useState } from 'preact/hooks'
import { AgentModel, draftFor, type Draft } from './AgentModel'
import {
  api,
  can,
  homebound,
  err,
  type Duck,
  type Friend,
  type KeyInfo,
  type PhoneInfo,
  type Settings,
} from './api'
import type { DialogName } from './Controls'
import { Keys } from './Keys'
import { colors } from './model'
import { Passkeys, Phones } from './Phones'
import { Group, Page, Row, Toggle, useUnsaved } from './sheet'
import type { Flock } from './useFlock'

export const mismatch = (d: Duck) => d.online && d.version.api_version !== d.client_version
export const shell = (duck: Pick<Duck, 'color'>) => '#' + colors[duck.color].toString(16).padStart(6, '0')

function state(duck: Duck) {
  if (mismatch(duck)) return 'Its software does not match this dashboard'
  if (duck.mode === 'sim') return 'Simulated'
  if (!duck.online) return 'Offline'
  const where = duck.away ? 'Online over the internet' : 'Online'
  return duck.allow_motion ? where : where + ', movement is off'
}
const amount = (n: number | undefined) => (n ? String(n) : '')

type Counts = { phones?: number; friends?: number; apps?: number; keys?: number }

const pages = ['agent', 'limits', 'phones', 'apps', 'passkeys'] as const
type PageName = (typeof pages)[number]

export function Preferences({
  first,
  done,
  robot,
  cfg,
  update,
  toggleTheme,
  dark,
  go,
  lock,
}: {
  /** The page to open at. From there the way back leads out again. */
  first: string
  done: () => void
  robot: Flock
  cfg: Settings
  update: (v: Settings) => void
  toggleTheme: () => void
  dark: boolean
  go: (name: DialogName, about?: string) => void
  lock: () => void
}) {
  const [page, open] = useState<PageName | undefined>(() => pages.find(p => p === first))
  const [personality, setPersonality] = useState(cfg.personality)
  const [draft, setDraft] = useState<Draft | null>(null)
  const [counts, count] = useState<Counts>({})
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const agent = draft ?? draftFor(cfg, cfg.agent.provider)
  const edited = !!draft || personality !== cfg.personality
  const real = robot.ducks.some(d => d.mode === 'robot')
  useUnsaved(edited ? 'Close without saving the changes to the agent?' : '')
  useEffect(() => {
    if (cfg.guest || page) return
    void Promise.all([
      api<PhoneInfo[]>('phones'),
      api<{ friends: Friend[] }>('guests'),
      api<unknown[]>('keys'),
      api<KeyInfo[]>('auth/credentials'),
    ]).then(
      ([phones, guests, apps, keys]) =>
        count({
          phones: phones.length,
          friends: guests.friends.length,
          apps: apps.length,
          keys: keys.length,
        }),
      () => {},
    )
  }, [page])
  const back = () => {
    setError('')
    if (page === first) done()
    else open(undefined)
  }
  async function save(change: object) {
    setBusy(true)
    setError('')
    try {
      const { personality, agent_gestures, agent_moves, agent_camera, agent_tags } = cfg
      update(
        await api<Settings>(
          'config',
          { personality, agent_gestures, agent_moves, agent_camera, agent_tags, agent: null, ...change },
          'PUT',
        ),
      )
      return true
    } catch (e) {
      setError(err(e))
      return false
    } finally {
      setBusy(false)
    }
  }
  const failed = error && (
    <p class="error" role="alert">
      {error}
    </p>
  )
  if (page === 'phones')
    return (
      <Page title="Phones" back={back}>
        <Phones />
      </Page>
    )
  if (page === 'apps')
    return (
      <Page title="Connect an AI app" back={back}>
        <Keys cfg={cfg} />
      </Page>
    )
  if (page === 'passkeys')
    return (
      <Page title="Passkeys" back={back}>
        <Passkeys />
      </Page>
    )
  if (page === 'limits')
    return (
      <Page title="What agents may do" back={back}>
        <p>This is for real ducks, and only while their motion is on.</p>
        <Group>
          <Toggle
            title="Look around and gesture"
            about="Turn the head, play expressions and make sounds"
            on={cfg.agent_gestures}
            disabled={busy}
            change={on => void save({ agent_gestures: on })}
          />
          <Toggle
            title="Walk and move"
            about="Walk, sit, and learn and run moves"
            on={cfg.agent_moves}
            disabled={busy || !cfg.agent_gestures}
            change={on => void save({ agent_moves: on })}
          />
          {cfg.agent.provider !== 'local' && (
            <Toggle
              title="Use the camera"
              about="Look through it by themselves"
              on={cfg.agent_camera}
              disabled={busy}
              change={on => void save({ agent_camera: on })}
            />
          )}
          {cfg.agent.provider !== 'local' && (
            <Toggle
              title="Answer NFC tags"
              about="Do what a tag says as soon as somebody holds it to the duck’s head, also when nobody is on the dashboard"
              on={cfg.agent_tags}
              disabled={busy}
              change={on => void save({ agent_tags: on })}
            />
          )}
        </Group>
        {failed}
      </Page>
    )
  if (page === 'agent')
    return (
      <Page title="Agent" back={back}>
        <form
          onSubmit={e => {
            e.preventDefault()
            void save({ personality, agent: draft }).then(ok => {
              if (!ok) return
              setDraft(null)
              setPersonality(personality.trim())
              back()
            })
          }}
        >
          <AgentModel cfg={cfg} draft={agent} change={setDraft} />
          {agent.provider !== 'local' && (
            <label class="field">
              Personality
              <textarea
                rows={3}
                placeholder="How should your ducks speak?"
                value={personality}
                onInput={e => setPersonality(e.currentTarget.value)}
              />
            </label>
          )}
          {failed}
          <div class="foot">
            <button class="primary" disabled={busy || !edited}>
              Save agent
            </button>
          </div>
        </form>
      </Page>
    )
  const provider = cfg.agent.options.find(o => o.id === cfg.agent.provider)
  return (
    <>
      <Group title={robot.ducks.length > 1 ? 'Your ducks' : 'Your duck'}>
        {robot.ducks.map(duck => (
          <Row
            key={duck.id}
            color={shell(duck)}
            title={duck.name}
            about={state(duck)}
            warn={mismatch(duck)}
            open={() => go('duck', duck.id)}
          />
        ))}
        <Row icon="plus" title="Add a duck" about="A real one or a simulated one" open={() => go('duck')} />
      </Group>
      {robot.ducks.some(mismatch) && (
        <p class="error">
          A duck runs software that this dashboard was not made for. Check its software updates in Care
          before you enable its controls.
        </p>
      )}
      <Group title="How it thinks and talks">
        <Row
          icon="spark"
          title="Agent"
          about="Understands your words"
          value={edited ? 'Not saved' : agent.provider === 'local' ? 'Short commands' : provider?.label}
          open={() => open('agent')}
        />
        {can(cfg, 'agents') && (
          <Row
            icon="agents"
            title={cfg.guest ? 'Voice and memory' : 'Voice, memory and Telegram'}
            about="And the Thinker, which acts by itself"
            open={() => go('agents')}
          />
        )}
        {real && (
          <Row
            icon="sliders"
            title="What agents may do"
            about="On a real duck, while controls are on"
            value={
              cfg.agent_moves && cfg.agent_gestures ? 'Walk' : cfg.agent_gestures ? 'Gesture' : 'Nothing'
            }
            open={() => open('limits')}
          />
        )}
      </Group>
      {!cfg.guest && (
        <Group title="People and phones">
          {homebound(cfg) ? (
            <p>
              This dashboard answers only this computer. For your phone and your friends,{' '}
              <a
                href="https://cagataycali.github.io/quack-the-microduck/deployment/"
                target="_blank"
                rel="noreferrer"
              >
                give your duck a home
              </a>
              .
            </p>
          ) : (
            <>
              <Row
                icon="phone"
                title="Phones"
                about="Use the Quack app with your ducks"
                value={amount(counts.phones)}
                open={() => open('phones')}
              />
              <Row
                icon="friends"
                title="Friends"
                about="Let somebody drive or watch for a while"
                value={amount(counts.friends)}
                open={() => go('friends')}
              />
            </>
          )}
          <Row
            icon="cube"
            title="Connect an AI app"
            about="Claude, Codex and others can use your ducks"
            value={amount(counts.apps)}
            open={() => open('apps')}
          />
        </Group>
      )}
      <Group title="This browser">
        <Toggle
          icon="volume"
          title="Sounds in this browser"
          about="Hear what a simulated duck says"
          on={!robot.muted}
          change={robot.toggleAudio}
        />
        <Toggle icon="moon" title="Dark theme" on={dark} change={toggleTheme} />
        <Row icon="keyboard" title="Keyboard shortcuts" open={() => go('keys')} />
      </Group>
      {(can(cfg, 'log') || !cfg.guest) && (
        <Group title="Safety">
          {!cfg.guest && !homebound(cfg) && (
            <Row
              icon="key"
              title="Passkeys"
              about="Sign in with your face or finger"
              value={amount(counts.keys)}
              open={() => open('passkeys')}
            />
          )}
          {can(cfg, 'log') && (
            <Row
              icon="clock"
              title="Activity log"
              about="Who did what, and when"
              open={() => go('activity')}
            />
          )}
          {!cfg.guest && (
            <Row icon="lock" title="Lock now" about="Sign out this browser" plain open={lock} />
          )}
        </Group>
      )}
      <p class="address">This dashboard is {cfg.origin.split('://')[1]}</p>
    </>
  )
}
