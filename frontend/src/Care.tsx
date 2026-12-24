import type { ComponentChildren } from 'preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, getUp, type Duck } from './api'
import { Diagnostics, ReportTopic } from './care/Diagnostics'
import { advise, asked, updating, type Advice, type Readings, type TopicId } from './care/advice'
import { HealthTopic, LifetimeTopic, NameTopic, PowerTopic } from './care/body'
import { asking, useJob, type Care as Kit } from './care/kit'
import { AccountTopic, GamepadTopic, PhotoTopic, TagTopic, WifiTopic } from './care/links'
import { DetectorTopic, MovingTopic, ServiceTopic, SystemTopic, UpdateTopic } from './care/software'
import { Battery, Face, type IconName } from './icons'
import { Group, Page, Row } from './sheet'
import type { Flock } from './useFlock'

type Links = {
  receiver: string
  link: string
  host: string
  locked: boolean
  sim: boolean
  radio: boolean
  why: string
  networks: boolean
  tags: Record<string, string>
}
type Topic = [
  id: TopicId,
  icon: IconName,
  title: string,
  about: string,
  page: (props: { care: Kit }) => ComponentChildren,
]

const groups: [title: string, topics: Topic[]][] = [
  [
    'Body',
    [
      ['health', 'heart', 'Health', 'Battery, temperatures and sensors', HealthTopic],
      ['power', 'power', 'Power', 'Start, rest, restart and shut down', PowerTopic],
      ['lifetime', 'book', 'Lifetime', 'Everything it has done so far', LifetimeTopic],
      ['diagnostics', 'pulse', 'Diagnostics', 'Live sensor values and video sending', Diagnostics],
    ],
  ],
  [
    'What it can do',
    [
      ['moving', 'spark', 'How it moves', 'What it learned for walking, standing and kicks', MovingTopic],
      ['recognition', 'eye', 'Recognition', 'Seeing ducks and people', DetectorTopic],
      ['gamepad', 'gamepad', 'Gamepad', 'One that talks to the robot itself', GamepadTopic],
      ['photos', 'capture', 'Photos', 'Pictures it took and keeps', PhotoTopic],
      ['tags', 'tag', 'Tags', 'Stickers that start something', TagTopic],
    ],
  ],
  [
    'Who and where',
    [
      ['looks', 'face', 'Name and looks', 'The robot’s own name, shell and stickers', NameTopic],
      ['wifi', 'wifi', 'Wi-Fi', 'Its network, and others in reach', WifiTopic],
      ['account', 'user', 'Account and privacy', 'Hugging Face and usage data', AccountTopic],
    ],
  ],
  [
    'Software',
    [
      ['updates', 'download', 'Software updates', 'Versions of the robot’s programs', UpdateTopic],
      ['system', 'chip', 'Operating system', 'The system under the programs', SystemTopic],
      ['services', 'note', 'Services and logs', 'Every program and its log', ServiceTopic],
      ['report', 'book', 'Support report', 'A file for people who help you', ReportTopic],
    ],
  ],
]
// A simulated duck has a body and a life, but no board, radio or programs.
const simulated: TopicId[] = ['health', 'lifetime']

/** What a page would say, when it is known already. */
function said(id: TopicId, read: Readings) {
  switch (id) {
    case 'wifi':
      return read['net.status']?.ssid
    case 'updates':
      return read['update.status']?.[0]?.installed
    case 'system': {
      const { available, installed_build } = read['os.status'] ?? {}
      return available && available.build !== installed_build ? 'Update ready' : ''
    }
  }
}

function Now({
  care,
  read,
  open,
  edit,
}: {
  care: Kit
  read: Readings
  open: (topic: TopicId) => void
  edit: () => void
}) {
  const { duck } = care
  const { run, busy, note } = useJob()
  const advice = advise(duck, read, care)
  const [first, ...rest] = advice
  const needed = first && first.level !== 'idea' ? first : null
  function act({ go }: Advice) {
    if (go === 'edit') edit()
    else if (go === 'retry') care.refresh()
    else if (go === 'up')
      void run(
        'Getting up',
        async () => {
          await getUp(duck.id, care.robot.peer.current)
          return duck.name + ' is getting up'
        },
        [
          `Help ${duck.name} up? It moves every joint to stand up by itself. Clear the floor around it and keep your hands away.`,
          'Get up',
        ],
      )
    else if (go) open(go)
  }
  return (
    <>
      <div class={'wellness ' + (needed?.level ?? '')} role="status">
        <Face name={needed ? (needed.level === 'now' ? 'sad' : 'mmh') : 'yes'} size={76} />
        <h3>{needed?.title ?? duck.name + ' is well'}</h3>
        <p>
          {needed?.text ??
            (duck.mode === 'sim'
              ? duck.name + ' is simulated and never wears out.'
              : 'Nothing needs you now.')}
        </p>
        {duck.online && <Battery value={duck.health.battery?.percent} />}
        {needed?.button && (
          <button class="primary" disabled={busy} onClick={() => act(needed)}>
            {needed.button}
          </button>
        )}
        {note}
      </div>
      {(needed ? rest : advice).map(tip => (
        <div class={'tip ' + tip.level} key={tip.title}>
          <span>
            <b>{tip.title}</b>
            <small>{tip.text}</small>
          </span>
          {tip.button && (
            <button class="text-btn" disabled={busy} onClick={() => act(tip)}>
              {tip.button}
            </button>
          )}
        </div>
      ))}
    </>
  )
}

export function Care({ duck, robot, edit }: { duck: Duck | undefined; robot: Flock; edit: () => void }) {
  const [links, setLinks] = useState<Links | null>(null)
  const [read, setRead] = useState<Readings>({})
  const [topic, open] = useState<TopicId | ''>('')
  const [changing, change] = useState('')
  const [error, setError] = useState('')
  const [retry, setRetry] = useState(0)
  const refresh = () => setRetry(n => n + 1)
  const id = duck?.id
  const online = !!duck?.online
  const real = duck?.mode === 'robot'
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
  }, [id, retry, online])
  // Everything the first page has an opinion about. A part that does not answer is left out.
  const ask = useRef<Kit['ask'] | null>(null)
  ask.current = id ? asking(id, robot) : null
  const busy = updating(read)
  useEffect(() => {
    if (!id || !real || !online) return
    let active = true
    let timer = 0
    async function look(calls: readonly (keyof Readings)[]) {
      await Promise.all(
        calls.map(call =>
          ask.current!(call).then(
            data => active && setRead(old => ({ ...old, [call]: data })),
            () => {},
          ),
        ),
      )
      if (active) timer = window.setTimeout(look, busy ? 3000 : 12000, ['update.status', 'os.status'])
    }
    void look(topic ? ['update.status', 'os.status'] : asked)
    return () => {
      active = false
      clearTimeout(timer)
    }
  }, [id, real, online, topic, busy, retry])
  if (error)
    return (
      <>
        <p class="error" role="alert">
          {error}
        </p>
        <button class="secondary" onClick={refresh}>
          Try again
        </button>
      </>
    )
  if (!duck || !links)
    return (
      <p role="status" class="doing">
        Asking {duck?.name ?? 'the duck'} how it is…
      </p>
    )
  const care: Kit = {
    duck,
    robot,
    ...links,
    refresh,
    updating: busy || !!changing,
    changing,
    change,
    ask: asking(duck.id, robot),
  }
  const at = groups.flatMap(([, topics]) => topics).find(([id]) => id === topic)
  if (at) {
    const [, , title, , Body] = at
    return (
      <Page title={title} back={() => open('')}>
        <div class="care">
          <Body care={care} />
        </div>
      </Page>
    )
  }
  return (
    <div class="care">
      <Now care={care} read={read} open={open} edit={edit} />
      {groups.map(([title, topics]) => {
        const shown = topics.filter(([id]) => real || simulated.includes(id))
        return (
          shown.length > 0 && (
            <Group title={title} key={title}>
              {shown.map(([id, icon, name, about]) => (
                <Row
                  key={id}
                  icon={icon}
                  title={name}
                  about={about}
                  value={said(id, read)}
                  open={() => open(id)}
                />
              ))}
            </Group>
          )
        )
      })}
      {!real && (
        <p>
          A real duck also shows its power, Wi-Fi, gamepad, how it moves, updates, logs, photos and tags
          here.
        </p>
      )}
    </div>
  )
}
