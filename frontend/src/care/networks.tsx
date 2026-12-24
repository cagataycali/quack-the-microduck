import { useState } from 'preact/hooks'
import { Icon } from '../icons'
import { useJob, type Care } from './kit'

export type Saved = { ssid: string; connected: boolean; signal: number | null }
type Answer = { networks: Saved[]; started?: boolean }

/** The Wi-Fi networks a duck knows, the one it likes best first. It keeps them itself, with their passwords. */
export function SavedNetworks({
  care,
  networks,
  put,
  found,
  changed,
}: {
  care: Care
  networks: Saved[]
  put: (answer: Answer) => void
  /** Networks that were just found around the duck, to choose a name from. */
  found: { ssid: string; security: string; signal: number }[]
  changed: () => void
}) {
  const [ssid, setSsid] = useState('')
  const [psk, setPsk] = useState('')
  const { run, busy, note } = useJob()
  const { name } = care.duck
  const known = networks.some(n => n.ssid === ssid)
  const open = found.find(n => n.ssid === ssid)?.security === 'open'
  const others = found.filter(n => n.ssid && !networks.some(k => k.ssid === n.ssid))
  const move = (from: number, to: number) => {
    const order = networks.map(n => n.ssid)
    order.splice(to, 0, ...order.splice(from, 1))
    void run('Saving the order', async () => put(await care.ask<Answer>('wifi.order', { order })))
  }
  return (
    <section class="saved-networks" aria-label="Saved networks">
      <h3>Saved networks</h3>
      <p class="fine">
        {name} joins the first one in reach by itself, also after a restart. Once one further up is in reach
        again, it comes back to that within a few minutes.
      </p>
      <ol>
        {networks.map((n, i) => (
          <li class="line" key={n.ssid}>
            <span>
              {n.ssid}
              <small>
                {n.connected
                  ? 'Connected'
                  : n.signal == null
                    ? 'Not seen in the last search'
                    : `In reach · ${n.signal}%`}
              </small>
            </span>
            <span class="section-actions">
              {/* The duck searches again before it changes, so a hotspot that was just switched on works too. */}
              {!n.connected && (
                <button
                  type="button"
                  class="text-btn"
                  aria-label={`Use ${n.ssid} now`}
                  disabled={busy}
                  onClick={() =>
                    void run(
                      'Changing network',
                      async () => {
                        await care.ask<Answer>('wifi.use', { ssid: n.ssid })
                        changed()
                        return `${name} changes to ${n.ssid}. This takes up to a minute.`
                      },
                      [
                        `${name} is offline for up to a minute. If this dashboard is not on ${n.ssid}, you then reach it over the internet, and it answers a little later. Change to ${n.ssid}?`,
                        'Change',
                      ],
                    )
                  }
                >
                  Use now
                </button>
              )}
              <button
                type="button"
                class="text-btn"
                aria-label={'Forget ' + n.ssid}
                disabled={busy}
                onClick={() =>
                  void run(
                    'Forgetting',
                    async () => {
                      const answer = await care.ask<Answer>('wifi.forget', { ssid: n.ssid })
                      if (answer.started) {
                        changed()
                        return `${name} forgets ${n.ssid} and leaves it.`
                      }
                      put(answer)
                      return 'Forgot ' + n.ssid
                    },
                    [
                      networks.length === 1
                        ? `This is the only network ${name} knows. Without it, only Bluetooth is left. Forget ${n.ssid}?`
                        : n.connected
                          ? `${name} is on ${n.ssid} now and will leave it. Forget it?`
                          : `Forget ${n.ssid} and its password?`,
                      'Forget it',
                      true,
                    ],
                  )
                }
              >
                Forget
              </button>
              <button
                type="button"
                class="icon"
                aria-label={`Move ${n.ssid} up`}
                disabled={busy || !i}
                onClick={() => move(i, i - 1)}
              >
                <Icon name="chevron" rotate={180} />
              </button>
              <button
                type="button"
                class="icon"
                aria-label={`Move ${n.ssid} down`}
                disabled={busy || i === networks.length - 1}
                onClick={() => move(i, i + 1)}
              >
                <Icon name="chevron" />
              </button>
            </span>
          </li>
        ))}
      </ol>
      <h3>Add a network</h3>
      <p class="fine">It need not be in reach now. The password is kept on {name}, not in the dashboard.</p>
      {others.map(n => (
        <div class="line" key={n.ssid}>
          <span>
            {n.ssid} · {n.signal}%
          </span>
          <button
            type="button"
            class="text-btn"
            aria-label={'Choose ' + n.ssid}
            aria-pressed={ssid === n.ssid}
            onClick={() => setSsid(n.ssid)}
          >
            Choose
          </button>
        </div>
      ))}
      <form
        onSubmit={e => {
          e.preventDefault()
          void run('Saving ' + ssid, async () => {
            put(await care.ask<Answer>('wifi.save', { ssid, ...(psk && !open && { psk }) }))
            setSsid('')
            setPsk('')
            return known
              ? `Saved the new password for ${ssid}`
              : `Saved ${ssid}. ${name} joins it when needed.`
          })
        }}
      >
        <label class="field">
          Name of the network
          <input
            value={ssid}
            disabled={busy}
            maxLength={32}
            autoCapitalize="off"
            autoCorrect="off"
            autoComplete="off"
            spellcheck={false}
            onInput={e => setSsid(e.currentTarget.value)}
          />
        </label>
        {!open && (
          <label class="field">
            Wi-Fi password
            <input
              type="password"
              autoComplete="new-password"
              value={psk}
              disabled={busy}
              minLength={8}
              maxLength={64}
              placeholder="Leave empty for an open network"
              onInput={e => setPsk(e.currentTarget.value)}
            />
          </label>
        )}
        <button class="secondary" disabled={busy || !ssid || (known && !psk)}>
          {known ? 'Save new password' : 'Save network'}
        </button>
      </form>
      {note}
    </section>
  )
}
