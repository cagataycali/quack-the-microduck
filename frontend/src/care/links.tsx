import { useEffect, useState } from 'preact/hooks'
import { api, titleCase, type DuckSettings } from '../api'
import { ago } from '../map'
import { Switch } from '../parts'
import { away, Details, Line, Nearby, Reading, day, size, useJob, type Care } from './kit'
import { SavedNetworks, type Saved } from './networks'

type Net = {
  state: string
  ssid?: string
  signal?: number
  ip4?: string
  ip6?: string
  mac?: string
  joining?: { ssid: string } | null
}
type Network = { ssid: string; signal: number; security: string; saved: boolean }

const guide = 'https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks'

export function WifiTopic({ care }: { care: Care }) {
  const [found, setFound] = useState<Network[]>([])
  const [ssid, setSsid] = useState('')
  const [psk, setPsk] = useState('')
  const [looked, setLooked] = useState(0)
  const { run, busy, note } = useJob()
  const locked = found.find(n => n.ssid === ssid)?.security !== 'open'
  return (
    <Reading<Net> care={care} call="net.status" fallback={{ state: 'unknown' }}>
      {({ data, again }) => (
        <>
          <Line label="Network">
            {data.joining ? `Joining ${data.joining.ssid}` : data.ssid || titleCase(data.state)}
          </Line>
          <Line label="Signal">{data.signal != null && data.signal + '%'}</Line>
          <Line label="Address">{data.ip4 || data.ip6}</Line>
          <Line label="Reached">{care.duck.away && 'Over the internet, from another network'}</Line>
          <Details>
            <Line label="Hardware address">{data.mac}</Line>
          </Details>
          {/* Away from home it has another address for a while. The one at home stays the right one. */}
          {data.ip4 && !care.locked && !care.duck.away && data.ip4 !== care.host && (
            <button
              class="text-btn"
              disabled={busy}
              onClick={() =>
                void run(
                  'Changing address',
                  async () => {
                    const { ducks } = await api<{ ducks: DuckSettings[] }>('ducks')
                    const current = ducks.find(d => d.id === care.duck.id)
                    if (!current || current.host !== care.host || current.mode !== 'robot')
                      throw new Error('Settings changed. Reopen Care.')
                    const { name, color, mode, allow_motion } = current
                    await api(
                      'ducks/' + current.id,
                      { name, color, mode, allow_motion, host: data.ip4, setup: '' },
                      'PUT',
                    )
                    care.refresh()
                    return 'Address saved. Check the connection above.'
                  },
                  [`Use ${data.ip4} for this duck and reconnect?`, 'Use it'],
                )
              }
            >
              Use {data.ip4} for this duck
            </button>
          )}
          <button
            class="secondary"
            disabled={busy}
            onClick={() =>
              void run('Looking for networks', async () => {
                const { networks } = await care.ask<{ networks: Network[] }>('net.scan')
                setFound(networks.sort((a, b) => b.signal - a.signal))
                setLooked(n => n + 1)
                return networks.length ? '' : 'It sees no networks'
              })
            }
          >
            Find networks
          </button>
          <button
            class="text-btn"
            disabled={busy}
            onClick={() => {
              void again()
              care.refresh()
              setLooked(n => n + 1)
            }}
          >
            Refresh
          </button>
          {care.networks ? (
            <Reading<{ networks: Saved[] }> key={looked} care={care} call="wifi.list">
              {({ data: list, put }) => (
                <SavedNetworks
                  care={care}
                  networks={list.networks}
                  put={put}
                  found={found}
                  changed={() => void again()}
                />
              )}
            </Reading>
          ) : (
            <>
              <p class="fine">
                {care.duck.name} can also keep several networks in an order that you choose. That takes a
                small program on the duck, see{' '}
                <a href={guide} target="_blank" rel="noreferrer">
                  how to set it up
                </a>
                .
              </p>
              <Nearby care={care}>
                {found.map(n => (
                  <div class="line" key={n.ssid + n.security}>
                    <span>
                      {n.ssid || 'Hidden network'} · {n.signal}%{n.saved && ' · saved'}
                    </span>
                    <span class="section-actions">
                      {n.saved && (
                        <button
                          class="text-btn"
                          aria-label={'Forget ' + n.ssid}
                          disabled={busy}
                          onClick={() =>
                            void run(
                              'Forgetting',
                              async () => {
                                const result = await care.ask<{ started?: boolean }>('net.forget', {
                                  ssid: n.ssid,
                                })
                                if (result.started) {
                                  await again()
                                  return away
                                }
                                setFound(old =>
                                  old.map(o => (o.ssid === n.ssid ? { ...o, saved: false } : o)),
                                )
                                return 'Forgot ' + n.ssid
                              },
                              n.ssid === data.ssid
                                ? [
                                    `${care.duck.name} uses this network now and will leave the dashboard. Forget it anyway?`,
                                    'Forget it',
                                    true,
                                  ]
                                : undefined,
                            )
                          }
                        >
                          Forget
                        </button>
                      )}
                      <button
                        type="button"
                        class="text-btn"
                        aria-label={'Choose ' + n.ssid}
                        aria-pressed={ssid === n.ssid}
                        onClick={() => setSsid(n.ssid)}
                      >
                        Choose
                      </button>
                    </span>
                  </div>
                ))}
                <label class="field">
                  Network to join
                  <input
                    value={ssid}
                    disabled={busy}
                    maxLength={32}
                    autoCapitalize="off"
                    spellcheck={false}
                    onInput={e => setSsid(e.currentTarget.value)}
                  />
                </label>
                {locked && (
                  <label class="field">
                    Wi-Fi password
                    <input
                      type="password"
                      autoComplete="new-password"
                      value={psk}
                      disabled={busy}
                      maxLength={64}
                      placeholder="Leave empty for a saved or open network"
                      onInput={e => setPsk(e.currentTarget.value)}
                    />
                  </label>
                )}
                <button
                  class="secondary"
                  disabled={busy || !ssid}
                  onClick={() =>
                    void run(
                      'Joining ' + ssid,
                      async () => {
                        const result = await care.ask<{ started?: boolean }>('net.connect', {
                          ssid,
                          ...(psk && locked && { psk }),
                        })
                        setPsk('')
                        const status = await care.ask<Net>('net.status').catch(() => null)
                        await again()
                        if (status?.ssid === ssid && !status.joining && status.ip4) return 'Joined ' + ssid
                        return result.started
                          ? away
                          : 'Waiting for the network. Refresh to check the address.'
                      },
                      [
                        `${care.duck.name} must stay on the dashboard’s network, or the dashboard loses it. Join ${ssid}?`,
                        'Join',
                      ],
                    )
                  }
                >
                  Join network
                </button>
              </Nearby>
            </>
          )}
          {note}
        </>
      )}
    </Reading>
  )
}

type Login = { user_code: string; verification_uri: string; verification_uri_complete?: string }
type Account = {
  account?: { username: string; token_expires_in: number; refreshable: boolean } | null
  login?: Login | null
  last_error?: string | null
}
const secure = (url: string | undefined) => (url && /^https:\/\//.test(url) ? url : undefined)

function Signing({ login, again }: { login: Login; again: () => Promise<void> }) {
  useEffect(() => {
    const id = window.setInterval(() => void again(), 4000)
    return () => clearInterval(id)
  }, [again])
  return (
    <p class="said">
      Open{' '}
      <a
        href={secure(login.verification_uri_complete) ?? secure(login.verification_uri)}
        target="_blank"
        rel="noreferrer"
      >
        {login.verification_uri.replace('https://', '')}
      </a>{' '}
      and enter <b class="mono">{login.user_code}</b>. This page notices when you are done.
    </p>
  )
}

export function AccountTopic({ care }: { care: Care }) {
  const { run, busy, note } = useJob()
  return (
    <>
      <p>
        You need no account to use your duck here. Signing in to Hugging Face lets it publish its lifetime
        card, and registers it with Pollen’s relay for remote access. Relayed video uses that account’s
        bandwidth. Sign out to remove the duck from the relay. This dashboard cannot check that connection.
      </p>
      <Reading<Account> care={care} call="account.status">
        {({ data: { account, login, last_error }, again, put }) => (
          <>
            <Line label="Signed in as">{account ? account.username : 'Nobody'}</Line>
            {account && account.token_expires_in < 0 && !account.refreshable && (
              <p class="warn">The sign-in has expired.</p>
            )}
            {login && <Signing login={login} again={again} />}
            {!login && last_error && <p class="error">{last_error}</p>}
            <div class="model-actions">
              <button
                class="secondary"
                disabled={busy}
                onClick={() =>
                  void run(
                    'Asking for a code',
                    async () =>
                      put({
                        account,
                        login: await care.ask<Login>('account.login', { force: !!account || !!login }),
                      }),
                    [
                      (account ? 'Replace ' + account.username + '? ' : '') +
                        'Allow remote access through Pollen’s relay and use this account’s bandwidth for video?',
                      'Go on',
                    ],
                  )
                }
              >
                {account ? 'Change account' : login ? 'New code' : 'Sign in'}
              </button>
              {account && (
                <button
                  class="text-btn"
                  disabled={busy}
                  onClick={() =>
                    void run('Signing out', async () => {
                      await care.ask('account.logout')
                      put({})
                      return 'Signed out'
                    })
                  }
                >
                  Sign out
                </button>
              )}
            </div>
          </>
        )}
      </Reading>
      <Reading<{ enabled: boolean; active: boolean }> care={care} call="telemetry.status">
        {({ data, put }) => (
          <Switch
            label="Share anonymous usage data with Pollen"
            on={data.enabled}
            disabled={busy}
            change={enabled =>
              void run('Saving', async () => put(await care.ask('telemetry.set', { enabled })))
            }
          />
        )}
      </Reading>
      {note}
    </>
  )
}

type Pad = {
  mac: string
  name: string
  paired?: boolean
  trusted?: boolean
  connected: boolean
  battery?: { level: string; charging: boolean } | null
}
type Binding = { button: string; skill: string; overridden: boolean; error?: string | null }
const faces: Record<string, string> = {
  BTN_SOUTH: 'A',
  BTN_EAST: 'B',
  BTN_NORTH: 'X',
  BTN_WEST: 'Y',
  BTN_TL: 'LB',
  BTN_TR: 'RB',
  BTN_SELECT: 'Select',
  BTN_START: 'Start',
  BTN_MODE: 'Home',
}
const called = (key: string) => faces[key] ?? key.replace('BTN_', '')

function PadTest({ care }: { care: Care }) {
  const { watch } = care.robot
  useEffect(() => {
    watch('care', 'pad')
    return () => watch('care', '')
  }, [watch])
  const { seen, trouble } = care.duck.pad ?? { seen: null, trouble: null }
  if (trouble) return <p class="warn">{trouble}</p>
  if (!seen) return <p>Press a button on the gamepad to test it.</p>
  return (
    <div class="pad-test">
      <Line label="Dropped reports">{seen.dropped ?? 0}</Line>
      <Line label="Pressed">{seen.held.map(called).join(' + ') || 'Nothing'}</Line>
      <Line label="Last button">{seen.last ? called(seen.last) : '—'}</Line>
      <Line label="Sticks and triggers">
        {Object.entries(seen.axes)
          .map(([axis, value]) => `${axis.replace('ABS_', '')} ${value}`)
          .join('  ') || '—'}
      </Line>
    </div>
  )
}

export function GamepadTopic({ care }: { care: Care }) {
  const { run, busy, note } = useJob()
  const { duck } = care
  const [candidates, setCandidates] = useState<Pad[]>([])
  const skills = [
    ...new Set([
      ...duck.moves.map(m => m.name),
      ...duck.expressions,
      ...(duck.seat != null ? ['sit_toggle'] : []),
    ]),
  ]
  async function pair(again: () => Promise<void>, mac?: string) {
    const { pad, candidates } = await care.ask<{ pad?: Pad; candidates?: Pad[] }>(
      'pad.pair',
      mac ? { mac } : {},
    )
    setCandidates(candidates ?? [])
    if (!pad) return 'Choose the controller to pair.'
    await again()
    return 'Paired ' + pad.name
  }
  return (
    <>
      <p>
        This is a gamepad that talks to the robot itself, without the dashboard. Start powers the joints and
        A sits or stands.
      </p>
      <Reading<{ pads: Pad[]; driver?: string }> care={care} call="pad.status" fallback={{ pads: [] }}>
        {({ data: { pads, driver }, again }) => (
          <>
            {driver && <Line label="Driver">{driver}</Line>}
            {!pads.length && driver && <p>No gamepad is paired.</p>}
            {pads.map(pad => (
              <div class="line" key={pad.mac}>
                <span>
                  {pad.name} · {pad.connected ? 'connected' : 'away'}
                  {pad.paired != null && (pad.paired ? ' · paired' : ' · unpaired')}
                  {pad.trusted != null && (pad.trusted ? ' · trusted' : ' · untrusted')}
                  {pad.battery &&
                    ` · battery ${pad.battery.level}${pad.battery.charging ? ', charging' : ''}`}
                </span>
                <button
                  class="text-btn"
                  aria-label={'Forget ' + pad.name}
                  disabled={busy}
                  onClick={() =>
                    void run(
                      'Forgetting',
                      async () => {
                        await care.ask('pad.forget', { mac: pad.mac })
                        await again()
                        return 'Forgot ' + pad.name
                      },
                      [`Forget ${pad.name}? It has to be paired again to come back.`, 'Forget it', true],
                    )
                  }
                >
                  Forget
                </button>
              </div>
            ))}
            {pads.some(pad => pad.connected) && (
              <>
                <PadTest care={care} />
                {duck.pad?.imu?.seen && (
                  <Details title="Its motion sensor">
                    <pre class="log">{JSON.stringify(duck.pad.imu.seen, null, 2)}</pre>
                  </Details>
                )}
              </>
            )}
            {candidates.map(pad => (
              <button
                key={pad.mac}
                disabled={busy}
                class="secondary"
                onClick={() => void run('Pairing', () => pair(again, pad.mac))}
              >
                {pad.name} · {pad.mac}
              </button>
            ))}
            <Nearby care={care}>
              <button
                class="secondary"
                disabled={busy}
                onClick={() => void run('Looking for a gamepad in pairing mode', () => pair(again))}
              >
                Pair a gamepad
              </button>
            </Nearby>
          </>
        )}
      </Reading>
      <h3>Buttons</h3>
      <Reading<{ bindings: Binding[] }> care={care} call="pad.bindings">
        {({ data: { bindings }, again }) => (
          <>
            {bindings.map(({ button, skill, overridden, error }) => (
              <div key={button}>
                <label class="bind">
                  <b class="mono">{button.toUpperCase()}</b>
                  <select
                    aria-label={button.toUpperCase() + ' button'}
                    value={skill}
                    disabled={busy}
                    onChange={e => {
                      const chosen = e.currentTarget.value
                      void run('Saving', async () => {
                        await care.ask('pad.bind', {
                          button,
                          ...(chosen !== ' default' && { skill: chosen }),
                        })
                        await again()
                        return button.toUpperCase() + ' changed'
                      })
                    }}
                  >
                    <option value="">Nothing</option>
                    {[...new Set([skill, ...skills])].filter(Boolean).map(name => (
                      <option key={name} value={name}>
                        {duck.moves.find(m => m.name === name)?.label ?? titleCase(name)}
                      </option>
                    ))}
                    {overridden && <option value=" default">Back to the original</option>}
                  </select>
                </label>
                {error && <p class="warn">{error}</p>}
              </div>
            ))}
          </>
        )}
      </Reading>
      {note}
    </>
  )
}

type Touched = {
  read?: boolean
  written?: boolean
  uid?: string
  reason?: string
  records?: { type: string; value: string }[]
}

export function TagTopic({ care }: { care: Care }) {
  const { tags } = care
  const [kind, setKind] = useState(Object.keys(tags)[0] ?? '')
  const [own, setOwn] = useState('')
  const [found, setFound] = useState<Touched | null>(null)
  const { run, busy, note } = useJob()
  const text = kind || own.trim()
  return (
    <>
      <p>
        Hold an NFC tag to the duck’s head and it does what the tag says. Any blank NTAG sticker works.
        Write your own words, such as “dance for me”, and the agent answers them, or tell it in the chat
        what a tag means.
      </p>
      {care.duck.scanned && (
        <Line label="Last tag">
          {care.duck.scanned.records.map(r => tags[r.value] ?? r.value).join(', ') || care.duck.scanned.uid}
          {', ' + ago(Date.now() / 1000 - care.duck.scanned.at)}
        </Line>
      )}
      <Nearby care={care}>
        <label class="field">
          What the tag does
          <select value={kind} onChange={e => setKind(e.currentTarget.value)}>
            {Object.entries(tags).map(([key, label]) => (
              <option key={key} value={key}>
                {label}
              </option>
            ))}
            <option value="">Something else</option>
          </select>
        </label>
        {!kind && (
          <label class="field">
            Text on the tag
            <input value={own} maxLength={300} onInput={e => setOwn(e.currentTarget.value)} />
          </label>
        )}
        <div class="model-actions">
          <button
            class="secondary"
            disabled={busy || !text}
            onClick={() =>
              void run('Hold the tag to the duck now', async () => {
                const { written, reason } = await care.ask<Touched>('nfc.write', { text })
                if (!written) throw new Error(reason || 'No tag was written')
                return 'The tag is ready'
              })
            }
          >
            Write tag
          </button>
          <button
            class="secondary"
            disabled={busy}
            onClick={() =>
              void run('Hold the tag to the duck now', async () => {
                setFound(null)
                const tag = await care.ask<Touched>('nfc.read')
                if (!tag.read) throw new Error(tag.reason || 'No tag was read')
                setFound(tag)
              })
            }
          >
            Read tag
          </button>
        </div>
        <button
          class="text-btn"
          disabled={busy}
          onClick={() =>
            void run('Saving', async () => {
              await care.ask('nfc.hold', { on: true })
              return 'Tags do nothing for one minute'
            })
          }
        >
          Ignore tags for a minute
        </button>
        <button
          class="text-btn"
          disabled={busy}
          onClick={() =>
            void run('Resuming', async () => {
              await care.ask('nfc.hold', { on: false })
              return 'Listening for tags'
            })
          }
        >
          Resume tags
        </button>
      </Nearby>
      {note}
      {found && (
        <>
          <Line label="Tag">{found.uid}</Line>
          {(found.records ?? []).map((record, i) => (
            <Line label={titleCase(record.type)} key={i}>
              {tags[record.value] ?? record.value}
            </Line>
          ))}
          {!found.records?.length && <p>{found.reason || 'The tag is empty.'}</p>}
        </>
      )}
    </>
  )
}

type Photo = { name: string; bytes: number; taken_s: number }

function PhotoRow({ care, photo, drop }: { care: Care; photo: Photo; drop: () => void }) {
  const [shown, setShown] = useState('')
  const { run, busy, note } = useJob()
  const path = `/api/firmware/${care.duck.id}/photos/${photo.name}`
  const load = (preview: boolean) =>
    run(preview ? 'Loading' : 'Loading the whole picture, which takes a while over Bluetooth', async () => {
      await care.ask('photo.get', { name: photo.name, preview })
      setShown(path + (preview ? '?preview=1' : ''))
    })
  return (
    <div class="entry plain">
      <div>
        <div class="line">
          <span>{day(photo.taken_s)}</span>
          <b>{size(photo.bytes)}</b>
        </div>
        {shown && <img class="shot" src={shown} alt={'Photo from ' + day(photo.taken_s)} />}
        {note}
        <div class="model-actions">
          {!shown && (
            <button class="text-btn" disabled={busy} onClick={() => void load(true)}>
              Show
            </button>
          )}
          {shown.endsWith('preview=1') && (
            <button class="text-btn" disabled={busy} onClick={() => void load(false)}>
              Full size
            </button>
          )}
          {shown && !shown.includes('?') && (
            <a class="text-btn" href={shown} download={photo.name + '.jpg'}>
              Save
            </a>
          )}
          <button
            class="text-btn"
            disabled={busy}
            onClick={() =>
              void run(
                'Deleting',
                async () => {
                  await care.ask('photo.delete', { name: photo.name })
                  drop()
                },
                ['Delete this photo from the robot? There is no copy here.', 'Delete photo', true],
              )
            }
          >
            Delete
          </button>
        </div>
      </div>
    </div>
  )
}

export function PhotoTopic({ care }: { care: Care }) {
  const [photos, setPhotos] = useState<Photo[] | null>(null)
  const { run, busy, note } = useJob()
  return (
    <>
      <p>“Take a photo” in Roam, under Games, makes the duck pose and keeps the picture on the robot.</p>
      <Nearby care={care}>
        <button
          class="secondary"
          disabled={busy}
          onClick={() =>
            void run('Looking for photos', async () => {
              setPhotos((await care.ask<{ photos: Photo[] }>('photo.list')).photos)
            })
          }
        >
          {photos ? 'Look again' : 'Show photos'}
        </button>
        {photos && !photos.length && <p>There are no photos on the robot.</p>}
        {photos?.map(photo => (
          <PhotoRow
            key={photo.name}
            care={care}
            photo={photo}
            drop={() => setPhotos(old => old && old.filter(p => p !== photo))}
          />
        ))}
      </Nearby>
      {note}
    </>
  )
}
