import { useEffect, useState } from 'preact/hooks'
import { api, err, type Duck } from './api'
import { Diagnostics } from './care/Diagnostics'
import { HealthTopic, LifetimeTopic, NameTopic, PowerTopic } from './care/body'
import { Topic, asking, type Care as Kit } from './care/kit'
import { AccountTopic, GamepadTopic, PhotoTopic, TagTopic, WifiTopic } from './care/links'
import { DetectorTopic, PolicyTopic, ServiceTopic, SystemTopic, UpdateTopic } from './care/software'
import type { Flock } from './useFlock'

type Links = {
  receiver: string
  link: string
  host: string
  locked: boolean
  sim: boolean
  radio: boolean
  why: string
  tags: Record<string, string>
}

export function Care({ duck, robot }: { duck: Duck | undefined; robot: Flock }) {
  const [links, setLinks] = useState<Links | null>(null)
  const [error, setError] = useState('')
  const [retry, setRetry] = useState(0)
  const refresh = () => setRetry(n => n + 1)
  const id = duck?.id
  useEffect(() => {
    if (!id) return
    let active = true
    setError('')
    void api<Links>('firmware/' + id)
      .then(next => active && setLinks(next))
      .catch(e => active && setError(err(e)))
    return () => {
      active = false
    }
  }, [id, retry, duck?.online])
  if (error)
    return (
      <p class="error" role="alert">
        {error} <button onClick={refresh}>Retry</button>
      </p>
    )
  if (!duck || !links) return <p role="status">Opening…</p>
  const care: Kit = { duck, robot, ...links, refresh, ask: asking(duck.id, robot) }
  return (
    <div class="care">
      {duck.mode === 'sim' ? (
        <p>
          {duck.name} is simulated. A real duck also shows its power, Wi-Fi, gamepad, policies, updates,
          logs, photos and tags here.
        </p>
      ) : (
        <>
          {!duck.online && <p class="error">{duck.error || duck.name + ' is offline'}</p>}
          <div class="line">
            <span>
              {links.link === 'wifi'
                ? 'Wi-Fi management'
                : links.link === 'bluetooth'
                  ? 'Bluetooth management'
                  : links.why}
            </span>
            <button class="text-btn" onClick={refresh}>
              Check connection
            </button>
          </div>
        </>
      )}
      <Topic
        icon="heart"
        title="Health"
        status={duck.health.healthy == null ? '' : duck.health.healthy ? 'Well' : 'Check it'}
      >
        <HealthTopic care={care} />
      </Topic>
      {duck.mode === 'robot' && (
        <Topic icon="power" title="Power">
          <PowerTopic care={care} />
        </Topic>
      )}
      <Topic icon="book" title="Lifetime">
        <LifetimeTopic care={care} />
      </Topic>
      {duck.mode === 'robot' && (
        <>
          <Topic icon="pulse" title="Diagnostics">
            <Diagnostics care={care} />
          </Topic>
          <Topic icon="pulse" title="Policies">
            <PolicyTopic care={care} />
          </Topic>
          <Topic icon="gamepad" title="Gamepad">
            <GamepadTopic care={care} />
          </Topic>
          <Topic icon="capture" title="Photos">
            <PhotoTopic care={care} />
          </Topic>
          <Topic icon="tag" title="Tags">
            <TagTopic care={care} />
          </Topic>
          <Topic icon="eye" title="Recognition">
            <DetectorTopic care={care} />
          </Topic>
          <Topic icon="face" title="Name and looks">
            <NameTopic care={care} />
          </Topic>
          <Topic icon="wifi" title="Wi-Fi">
            <WifiTopic care={care} />
          </Topic>
          <Topic icon="user" title="Account and privacy">
            <AccountTopic care={care} />
          </Topic>
          <Topic icon="download" title="Software updates">
            <UpdateTopic care={care} />
          </Topic>
          <Topic icon="chip" title="Operating system">
            <SystemTopic care={care} />
          </Topic>
          <Topic icon="note" title="Services and logs">
            <ServiceTopic care={care} />
          </Topic>
        </>
      )}
    </div>
  )
}
