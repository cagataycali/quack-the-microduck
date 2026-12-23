import { useEffect, useState } from 'preact/hooks'
import { api, err, fmt, titleCase, type DuckSettings, type Mode } from './api'
import { colors, type Shell } from './model'
import type { Flock } from './useFlock'

const blank = { name: '', color: 'cream' as Shell, mode: 'robot' as Mode, host: '', allow_motion: true }

export function DuckForm({
  robot,
  id,
  preview,
  close,
  notify,
  edit,
}: {
  robot: Flock

  id: string
  preview: boolean
  close: () => void
  notify: (text: string) => void
  edit: (id: string) => void
}) {
  const [draft, setDraft] = useState({ ...blank, mode: preview ? ('sim' as Mode) : blank.mode })
  const [saved, setSaved] = useState<DuckSettings | null>(null)
  const [bluetooth, setBluetooth] = useState(false)
  const [setup, setSetup] = useState('')
  const [added, setAdded] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(!!id)
  const set = (change: Partial<typeof draft>) => setDraft(old => ({ ...old, ...change }))
  useEffect(() => {
    void api<{ bluetooth: boolean; ducks: DuckSettings[] }>('ducks')
      .then(({ ducks, bluetooth }) => {
        setBluetooth(bluetooth)
        if (!id) return
        const duck = ducks.find(d => d.id === id)
        if (!duck) throw new Error('That duck is not on this dashboard')
        const { name, color, mode, host, allow_motion } = duck
        setSaved(duck)
        setDraft({ name, color, mode, host, allow_motion })
        setBusy(false)
      })
      .catch(e => setError(err(e)))
  }, [id])
  async function run(job: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await job()
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  const save = () =>
    run(async () => {
      const code = setup.match(/md1:([\w-]+):/)?.[1]
      const another = saved && (saved.mode !== draft.mode || (code && code !== saved.robot_id))
      if (
        another &&
        !confirm('This is another robot. Recordings, photos, moves and places of the old one go. Save?')
      )
        return
      const form = { ...draft, setup: draft.mode === 'robot' ? setup.trim() : '' }
      if (id) {
        await api('ducks/' + id, form, 'PUT')
        notify('Saved ' + draft.name)
        return close()
      }
      const made = await api<{ id: string }>('ducks', form)
      setSetup('')
      if (draft.mode === 'robot') return setAdded(made.id)
      notify(draft.name + ' joined the flock')
      close()
    })
  const remove = () =>
    run(async () => {
      if (!confirm(`Remove ${draft.name}? Its recordings, photos and learned moves go too.`)) return
      await api('ducks/' + id, undefined, 'DELETE')
      notify(draft.name + ' left the flock')
      close()
    })

  if (added) {
    const duck = robot.ducks.find(d => d.id === added)
    return (
      <div role="status">
        {duck?.online ? (
          <p class="said">
            {draft.name} is connected. Battery {fmt(duck.health.battery?.percent, '%')}.
          </p>
        ) : (
          <p>
            Connecting to {draft.name}… {duck?.error}
          </p>
        )}
        {!duck?.online && (
          <p>
            {draft.host
              ? 'Check that the duck is powered on and on the same network as the dashboard.'
              : 'Close this window and open Wi-Fi in Care to finish setup over Bluetooth.'}
          </p>
        )}
        <div class="dialog-actions">
          <button
            class="secondary"
            onClick={() => {
              setAdded('')
              setDraft(blank)
            }}
          >
            Add another duck
          </button>
          {!duck?.online && (
            <button class="secondary" onClick={() => edit(added)}>
              Change connection
            </button>
          )}
          <button class="primary" onClick={close}>
            Done
          </button>
        </div>
      </div>
    )
  }
  // What somebody changed before the duck is here would be lost when it comes.
  if (id && !saved && !error) return <p role="status">Loading…</p>
  const real = draft.mode === 'robot'
  return (
    <form
      onSubmit={e => {
        e.preventDefault()
        void save()
      }}
    >
      <label class="field">
        Name
        <input
          value={draft.name}
          maxLength={32}
          required
          placeholder="Sky"
          onInput={e => set({ name: e.currentTarget.value })}
        />
      </label>
      <div class="swatches" role="group" aria-label="Shell color">
        {(Object.keys(colors) as Shell[]).map(k => (
          <button type="button" aria-pressed={draft.color === k} key={k} onClick={() => set({ color: k })}>
            <i style={{ backgroundColor: '#' + colors[k].toString(16).padStart(6, '0') }} />
            {titleCase(k)}
          </button>
        ))}
      </div>
      {saved?.locked ? (
        <p>This duck's connection is set in the server's environment.</p>
      ) : preview ? (
        <p>The demo runs simulated ducks. Add real ones on a deployed dashboard.</p>
      ) : (
        <>
          <label class="field">
            Kind
            <select value={draft.mode} onChange={e => set({ mode: e.currentTarget.value as Mode })}>
              <option value="robot">Real MicroDuck</option>
              <option value="sim">Simulated duck</option>
            </select>
          </label>
          {real && (
            <>
              <label class="field">
                Address on your network
                {bluetooth && (
                  <small>Leave blank for Bluetooth setup. Open Wi-Fi in Care after saving.</small>
                )}
                <input
                  value={draft.host}
                  maxLength={253}
                  required={!bluetooth}
                  spellcheck={false}
                  autoCapitalize="off"
                  placeholder="duck-2.local or 192.168.1.42"
                  onInput={e => set({ host: e.currentTarget.value })}
                />
              </label>
              <label class="field">
                Setup code
                <input
                  type="password"
                  autoComplete="new-password"
                  value={setup}
                  maxLength={600}
                  required={!saved?.has_setup}
                  placeholder={saved?.has_setup ? 'Saved. Paste a new code to replace it' : 'md1:…'}
                  onInput={e => setSetup(e.currentTarget.value)}
                />
              </label>
              <details>
                <summary>Scan setup QR code</summary>
                <p>Choose a picture of the label. It stays in this browser.</p>
                <input
                  type="file"
                  aria-label="Setup label photo"
                  accept="image/*"
                  capture="environment"
                  disabled={busy}
                  onChange={e => {
                    const file = e.currentTarget.files?.[0]
                    e.currentTarget.value = ''
                    if (file)
                      void run(async () => {
                        if (file.size > 16_000_000) throw new Error('Choose a photo under 16 MB')
                        const frame = await createImageBitmap(file)
                        const scale = Math.min(1, 2000 / Math.max(frame.width, frame.height))
                        const canvas = document.createElement('canvas')
                        canvas.width = frame.width * scale
                        canvas.height = frame.height * scale
                        const ctx = canvas.getContext('2d')!
                        ctx.drawImage(frame, 0, 0, canvas.width, canvas.height)
                        frame.close()
                        const pixels = ctx.getImageData(0, 0, canvas.width, canvas.height)
                        const { default: decode } = await import('jsqr')
                        const code = decode(pixels.data, pixels.width, pixels.height)?.data.match(
                          /(?:^|:)(md1:[\w-]{1,128}:[\da-fA-F]{64})\s*$/,
                        )?.[1]
                        if (!code) throw new Error('No setup code found. Try a closer picture.')
                        setSetup(code)
                        notify('Setup code filled in')
                      })
                  }}
                />
              </details>
              <label class="check">
                <input
                  type="checkbox"
                  checked={draft.allow_motion}
                  onChange={e => set({ allow_motion: e.currentTarget.checked })}
                />
                Allow movement from this dashboard
              </label>
            </>
          )}
        </>
      )}
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      <div class="dialog-actions">
        {id && !saved?.locked && robot.ducks.length > 1 && (
          <button type="button" class="text-btn apart" disabled={busy} onClick={() => void remove()}>
            Remove duck
          </button>
        )}
        <button type="button" class="secondary" onClick={close}>
          Cancel
        </button>
        <button class="primary" disabled={busy || !draft.name.trim()}>
          {id ? 'Save duck' : 'Add duck'}
        </button>
      </div>
    </form>
  )
}
