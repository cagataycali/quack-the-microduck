import { useEffect, useState } from 'preact/hooks'
import { api, err, titleCase, type Generation, type Settings } from './api'

export type Draft = {
  provider: string
  model: string
  effort?: string
  verbosity?: string
  tier?: string
  api_key: string | null
  url: string | null
  region: string | null
}

export function draftFor(cfg: Settings, provider: string): Draft {
  const saved = cfg.agent.options.find(o => o.id === provider)!
  return { provider, model: saved.model, api_key: null, url: saved.url, region: saved.region }
}

export function AgentModel({
  cfg,
  draft,
  change,
}: {
  cfg: Settings
  draft: Draft
  change: (draft: Draft) => void
}) {
  const [models, setModels] = useState<string[]>([])
  const [note, setNote] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const option = cfg.agent.options.find(o => o.id === draft.provider)!
  const [other, setOther] = useState<Generation>()
  const { provider, model, url } = draft
  const selected = option.model === model && url === option.url
  const generation = selected ? option.generation : other
  useEffect(() => {
    setOther(undefined)
    if (selected || !model.trim() || provider === 'local') return
    let active = true
    const timer = setTimeout(() => {
      void api<Generation>('models/options', { provider, model, url })
        .then(result => {
          if (active) setOther(result)
        })
        .catch(() => {
          if (active) setOther(undefined)
        })
    }, 180)
    return () => {
      active = false
      clearTimeout(timer)
    }
  }, [provider, model, url, selected])
  const keySaved = option.has_key && draft.url === option.url
  function edit(values: Partial<Draft>, keepModels = false) {
    const reset = 'model' in values || 'url' in values
    if (reset) setOther(undefined)
    change({
      ...draft,
      ...(reset ? { effort: undefined, verbosity: undefined, tier: undefined } : {}),
      ...values,
    })
    if (!keepModels) setModels([])
    setNote('')
    setError('')
  }
  async function load() {
    setBusy(true)
    setError('')
    setNote('')
    try {
      const result = await api<{ models: string[] }>('models', draft)
      setModels(result.models)
      setNote(
        result.models.length
          ? `Connected. ${result.models.length} models available.`
          : 'Connected, but no models were listed. Type a model ID.',
      )
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  if (cfg.agent.locked)
    return <p>The demo knows short commands. In your own dashboard you can connect a model here.</p>
  return (
    <>
      <label class="field">
        Provider
        <select
          value={draft.provider}
          disabled={busy}
          onChange={e => {
            change(draftFor(cfg, e.currentTarget.value))
            setModels([])
            setNote('')
            setError('')
          }}
        >
          {cfg.agent.options.map(o => (
            <option key={o.id} value={o.id}>
              {o.id === 'local' ? 'Short commands, no model' : o.label}
            </option>
          ))}
        </select>
      </label>
      {draft.provider === 'local' ? (
        <p>
          Works without an account. To talk freely, choose a provider above. You need a key from it, or a
          model that runs on your own computer.
        </p>
      ) : (
        <>
          {draft.url !== null && (
            <label class="field">
              Base URL
              <input
                type="url"
                value={draft.url}
                disabled={busy}
                maxLength={300}
                placeholder="https://example.com/v1"
                onInput={e => edit({ url: e.currentTarget.value })}
              />
            </label>
          )}
          {option.key && (
            <label class="field">
              {option.key === 'optional' ? 'API key (optional)' : 'API key'}
              <input
                type="password"
                autoComplete="new-password"
                spellcheck={false}
                value={draft.api_key ?? ''}
                disabled={busy}
                maxLength={2048}
                placeholder={
                  draft.api_key === ''
                    ? 'Removed when you save'
                    : keySaved
                      ? 'Saved. Paste a new key to replace it'
                      : ''
                }
                onInput={e => edit({ api_key: e.currentTarget.value || null })}
              />
            </label>
          )}
          {keySaved && draft.api_key === null && (
            <button class="text-btn" disabled={busy} onClick={() => edit({ api_key: '' })}>
              Remove saved key
            </button>
          )}
          {draft.region !== null && (
            <label class="field">
              AWS region
              <input
                value={draft.region}
                disabled={busy}
                maxLength={32}
                spellcheck={false}
                onInput={e => edit({ region: e.currentTarget.value })}
              />
            </label>
          )}
          <label class="field">
            Model
            {models.length ? (
              <select value={draft.model} onChange={e => edit({ model: e.currentTarget.value }, true)}>
                {!draft.model && <option value="">Choose a model</option>}
                {draft.model && !models.includes(draft.model) && (
                  <option value={draft.model}>{draft.model} (not listed)</option>
                )}
                {models.map(m => (
                  <option key={m} value={m}>
                    {m}
                  </option>
                ))}
              </select>
            ) : (
              <input
                value={draft.model}
                disabled={busy}
                maxLength={200}
                spellcheck={false}
                autoCapitalize="off"
                placeholder="Load the list or type a model ID"
                onInput={e => edit({ model: e.currentTarget.value })}
              />
            )}
          </label>
          <div class="model-actions">
            <button class="secondary" disabled={busy} onClick={() => void load()}>
              {busy ? 'Connecting…' : 'Load models'}
            </button>
            {models.length > 0 && (
              <button class="text-btn" onClick={() => setModels([])}>
                Type a model ID
              </button>
            )}
          </div>
          {model && generation && (
            <>
              <label class="field">
                Reasoning effort
                <select
                  value={draft.effort ?? generation.effort}
                  disabled={busy}
                  onChange={e => edit({ effort: e.currentTarget.value }, true)}
                >
                  <option value="auto">
                    {generation.levels.length
                      ? 'Highest supported · ' + titleCase(generation.levels.at(-1)!)
                      : 'Highest when supported'}
                  </option>
                  <option value="default">Provider default</option>
                  {generation.levels.map(level => (
                    <option key={level} value={level}>
                      {titleCase(level)}
                    </option>
                  ))}
                </select>
              </label>
              {generation.can_set_verbosity && (
                <label class="field">
                  Reply detail
                  <select
                    value={draft.verbosity ?? generation.verbosity}
                    disabled={busy}
                    onChange={e => edit({ verbosity: e.currentTarget.value }, true)}
                  >
                    <option value="default">Provider default</option>
                    {['low', 'medium', 'high'].map(level => (
                      <option key={level} value={level}>
                        {titleCase(level)}
                      </option>
                    ))}
                  </select>
                </label>
              )}
              {generation.fast_supported && (
                <>
                  <label class="field">
                    Processing speed
                    <select
                      value={draft.tier ?? generation.tier}
                      disabled={busy}
                      onChange={e => edit({ tier: e.currentTarget.value }, true)}
                    >
                      <option value="auto">OpenAI project default</option>
                      <option value="default">Standard</option>
                      <option value="fast">Fast · 2× token price</option>
                    </select>
                  </label>
                  <p>
                    Fast applies to chat, Telegram, Thinker and camera analysis. OpenAI can fall back to
                    Standard. Voice calls use their own model.
                  </p>
                </>
              )}
              <p class="model-limits">
                {generation.output
                  ? 'Up to ' + generation.output.toLocaleString() + ' output tokens.'
                  : 'The server sets the output limit.'}{' '}
                More reasoning can increase cost and response time.
              </p>
            </>
          )}
          <div role="status">{note && <p>{note}</p>}</div>
          {error && (
            <p class="error" role="alert">
              {error}
            </p>
          )}
          <p>
            Shared chat, notes, robot status and authorized camera frames go to {option.label}. Usage may be
            billed to your account.{option.key && ' Your key is stored on this host.'}
          </p>
        </>
      )}
    </>
  )
}
