import { nowLabel, type Settings } from '../api'
import type { DialogName } from '../Controls'
import { Waiting } from '../Greeting'
import { Icon } from '../icons'
import { LiveInteraction } from '../LiveInteraction'
import { Markdown } from '../Markdown'
import { shell } from '../Settings'
import { Group, Page, Row, Toggle } from '../sheet'
import type { Card } from '../useAgents'
import type { Flock } from '../useFlock'
import { thinkerState } from './states'

export const rhythms = [
  [0, 'Continuous, every 4 seconds'],
  [5, '5 minutes'],
  [15, '15 minutes'],
  [60, 'Hour'],
  [240, '4 hours'],
] as const

export function Thinker({
  info,
  act,
  busy,
  robot,
  cfg,
  chosen,
  choose,
  live,
  open,
  go,
  report,
  back,
}: Card & {
  robot: Flock
  cfg: Settings
  chosen: string
  choose: (duck: string) => void
  /** The page inside, for reacting to what it sees and hears at this moment. */
  live: boolean
  open: (page: 'live' | 'telegram' | 'voice') => void
  go: (name: DialogName, about?: string) => void
  report: (text: string) => void
  back: () => void
}) {
  const { thinkers, telegram } = info
  const duck = robot.ducks.find(d => d.id === chosen) ?? robot.ducks[0]
  const thinker = duck && thinkers[duck.id]
  if (!thinker)
    return (
      <Page title="Thinker" back={back}>
        <p role="status">Loading…</p>
      </Page>
    )
  const sim = duck.mode === 'sim'
  const device = info.voice.devices.find(d => d.slug === duck.id)
  const { on, minutes, gestures, photos, senses, speak } = thinker
  const path = 'agents/thinker/' + duck.id
  const set = (change: object) =>
    void act(
      path,
      { on, minutes, gestures, telegram: thinker.telegram, photos, senses, speak, ...change },
      'PUT',
    )
  const ducks = robot.ducks.length > 1 && (
    <div role="group" aria-label="Thinker by duck" class="thinker-ducks">
      {robot.ducks.map(d => (
        <button key={d.id} aria-pressed={d.id === duck.id} onClick={() => choose(d.id)}>
          <i class="shell" style={{ backgroundColor: shell(d) }} />
          <strong>{d.name}</strong>
          <span>{thinkerState(thinkers[d.id])}</span>
        </button>
      ))}
    </div>
  )
  const waiting = gestures && (
    <Waiting
      robot={robot}
      ducks={robot.targets.filter(d => d.id === duck.id)}
      show={(name, about) => go(name as DialogName, about)}
      notify={report}
    />
  )
  const may = (
    <Toggle
      icon="gamepad"
      title="May gesture"
      about="It moves, walks and makes faces by itself, once the controls are on. What you do comes first."
      on={gestures}
      disabled={busy}
      change={value => set({ gestures: value })}
    />
  )
  if (live)
    return (
      <Page title="Live interaction" back={back}>
        {ducks}
        {!thinker.live && <Group>{may}</Group>}
        {waiting}
        <LiveInteraction duck={duck} info={info} cfg={cfg} robot={robot} />
      </Page>
    )
  const earlier = thinker.thoughts.filter(t => t.text !== thinker.last).reverse()
  return (
    <Page title="Thinker" back={back}>
      {ducks}
      <p class="lead">
        {duck.name} looks around, thinks for itself and does small things, also when nobody asks.
      </p>
      {thinker.error && (
        <p class="error" role="alert">
          {thinker.error}
        </p>
      )}
      {!info.model && (
        <div class="offer">
          <span>Short commands cannot think. {duck.name} needs a model for this.</span>
          <button class="primary small" onClick={() => go('settings', 'agent')}>
            Choose a model
          </button>
        </div>
      )}
      <Group>
        <Toggle
          icon="bulb"
          title="Think in the background"
          about={on ? thinkerState(thinker) : 'Also while the dashboard is closed'}
          on={on}
          disabled={busy || (!info.model && !on)}
          change={value => set({ on: value, ...(!value && { senses: false }) })}
        />
      </Group>
      <label class="field">
        Think every
        <select
          value={minutes}
          disabled={busy}
          onChange={e => set({ minutes: Number(e.currentTarget.value), senses: false })}
        >
          {rhythms.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
        <small>
          {minutes ? 'About ' + 1440 / minutes : 'Up to 21,600'} turns a day for {duck.name}. Your provider
          bills each turn.
        </small>
      </label>
      {waiting}
      <Group title={'What ' + duck.name + ' may do'}>
        {may}
        <Toggle
          icon="volume"
          title="May speak out loud"
          about="Each spoken line is billed by your voice provider"
          on={speak}
          disabled={busy}
          change={value => set({ speak: value })}
        />
        {speak && !info.voice.active && !device?.active && (
          <p>
            {device?.connected
              ? duck.name + ' speaks through its own speaker, without a call.'
              : 'To hear ' +
                duck.name +
                ', start a call' +
                (sim ? '' : ' or connect its audio bridge under Voice') +
                '.'}
          </p>
        )}
        <Toggle
          icon="send"
          title="May message me on Telegram"
          about="Only when something is worth it"
          on={thinker.telegram}
          disabled={busy}
          change={value => set({ telegram: value })}
        />
        {thinker.telegram && !telegram.people.length && (
          <p>
            Nobody can get a message yet.{' '}
            {!robot.guest && (
              <button class="text-btn inline" onClick={() => open('telegram')}>
                Set up Telegram
              </button>
            )}
          </p>
        )}
        {thinker.telegram && !sim && (
          <Toggle
            icon="capture"
            title="Attach a camera photo"
            on={photos}
            disabled={busy}
            change={value => set({ photos: value })}
          />
        )}
      </Group>
      {(thinker.video || !sim) && (
        <Group title="What it sees and hears">
          {thinker.video && !senses && (
            <Row
              icon="eye"
              title="Live interaction"
              about={
                thinker.live
                  ? 'Live now'
                  : `Wave or say hello, and ${duck.name} reacts at once. Uses OpenAI while it runs`
              }
              open={() => open('live')}
            />
          )}
          {!sim && (senses || (thinker.video && minutes === 0)) && (
            <>
              <Toggle
                icon="mic"
                title="Use duck camera and microphone"
                about={`It watches and listens all the time, and does what people near it ask, with every tool you have in Talk.`}
                on={senses}
                disabled={busy || (!senses && (!device?.connected || !cfg.agent_camera || !!thinker.live))}
                change={value => set({ senses: value, on: value, minutes: 0 })}
              />
              <p>
                {duck.name} sends clips of four seconds to OpenAI, even after you close the dashboard, and
                can walk on its own. A voice call can share this microphone. Each duck costs separately.
              </p>
              {!device?.connected && (
                <p>
                  First connect its own microphone.{' '}
                  <button class="text-btn inline" onClick={() => open('voice')}>
                    Open Voice
                  </button>
                </p>
              )}
              {!cfg.agent_camera && (
                <p>
                  First allow agents to use the camera.{' '}
                  <button class="text-btn inline" onClick={() => go('settings', 'limits')}>
                    Open What agents may do
                  </button>
                </p>
              )}
            </>
          )}
          {!sim && !senses && thinker.video && minutes !== 0 && (
            <p>To let {duck.name} watch and listen without a browser, choose “Continuous” above.</p>
          )}
          {!thinker.video && <p>Choose GPT-6.3 Astra as the model to let {duck.name} watch and listen.</p>}
        </Group>
      )}
      {sim && info.model && !thinker.video && (
        <p>Choose GPT-6.3 Astra as the model to let {duck.name} watch and listen through this browser.</p>
      )}
      {(on || thinker.last) && (
        <Group title={'What ' + duck.name + ' thought last'}>
          {thinker.last ? (
            <div class="thought">
              <Markdown text={thinker.last} />
              {thinker.last_at > 0 && <small>{nowLabel(thinker.last_at)}</small>}
            </div>
          ) : (
            <p>Nothing yet.</p>
          )}
          {on && !senses && (
            <button
              class="secondary"
              disabled={busy || !!thinker.live || thinker.thinking || thinker.state !== 'on'}
              onClick={() => void act(path + '/now', {})}
            >
              {thinker.thinking ? 'Thinking…' : 'Think now'}
            </button>
          )}
        </Group>
      )}
      {earlier.length > 0 && (
        <details>
          <summary>
            Earlier thoughts <Icon name="chevron" size={16} />
          </summary>
          {earlier.map(t => (
            <div class="thought" key={t.id}>
              <Markdown text={t.text} />
              <small>{nowLabel(t.ts)}</small>
            </div>
          ))}
        </details>
      )}
    </Page>
  )
}
