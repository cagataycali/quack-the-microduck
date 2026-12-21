import { useEffect, useState } from 'preact/hooks'
import { api, err } from './api'
import { Icon } from './icons'

type Scope = { count: number; id?: string; duck?: string; outcome?: string }
type Progress = {
  repo: string
  total: number
  changed: number
  checked: number
  running: boolean
  error: string
}

const saved = 'duck.hub.dataset'

export function HubSync({ disabled, ...scope }: Scope & { disabled?: boolean }) {
  const [state, update] = useState<Progress>()
  const [repo, setRepo] = useState(() => localStorage.getItem(saved) || '')
  const [token, setToken] = useState('')
  const [create, setCreate] = useState(false)
  const [share, setShare] = useState(false)
  const [pending, wait] = useState(false)
  const [error, report] = useState('')
  const busy = pending || state?.running
  useEffect(() => {
    if (pending || (state && !state.running)) return
    let active = true
    let timer: number
    async function refresh() {
      try {
        const next = await api<Progress>('runs/hub')
        if (active) {
          update(next)
          report('')
          if (next.running) timer = window.setTimeout(refresh, 1400)
        }
      } catch (e) {
        if (active) {
          report(err(e))
          timer = window.setTimeout(refresh, 4000)
        }
      }
    }
    void refresh()
    return () => {
      active = false
      clearTimeout(timer)
    }
  }, [pending, state?.running])
  async function sync() {
    if (disabled || busy) return
    wait(true)
    report('')
    try {
      const next = await api<Progress>('runs/hub', {
        ...scope,
        repo: repo.trim(),
        token: token.trim(),
        create,
        public: share,
      })
      update(next)
      setToken('')
      setShare(false)
      setRepo(next.repo)
      localStorage.setItem(saved, next.repo)
    } catch (e) {
      report(err(e))
    } finally {
      wait(false)
    }
  }
  return (
    <details class="hub-sync">
      <summary>
        <span>Sync to Hugging Face {state?.running && '· ' + state.checked + ' / ' + state.total}</span>
        <Icon name="chevron" size={16} />
      </summary>
      <div class="hub-fields">
        <p>
          {scope.id
            ? 'Send this saved run'
            : scope.duck || scope.outcome
              ? 'Send all matching runs across pages'
              : 'Send all completed runs'}{' '}
          with reviews, telemetry, ECoT and any recorded images or chat. Local deletions stay local.
        </p>
        <label>
          Dataset repository
          <input
            value={repo}
            placeholder="owner/dataset or dataset URL"
            autoCapitalize="none"
            spellcheck={false}
            disabled={busy}
            onInput={e => {
              setRepo(e.currentTarget.value)
              setShare(false)
            }}
          />
        </label>
        <label>
          <a href="https://huggingface.co/settings/tokens" target="_blank" rel="noreferrer">
            Write token
          </a>{' '}
          · used for this sync only
          <input
            type="password"
            autoComplete="off"
            placeholder="hf_…"
            value={token}
            disabled={busy}
            onInput={e => setToken(e.currentTarget.value)}
          />
        </label>
        <label>
          <input
            type="checkbox"
            checked={create}
            disabled={busy}
            onChange={e => setCreate(e.currentTarget.checked)}
          />{' '}
          Create a private dataset if missing
        </label>
        <label>
          <input
            type="checkbox"
            checked={share}
            disabled={busy}
            onChange={e => setShare(e.currentTarget.checked)}
          />{' '}
          Allow upload to an existing public dataset
        </label>
        {share && <strong>Anyone could download these runs, including faces and private text.</strong>}
        <button
          class="secondary"
          disabled={disabled || busy || !repo.trim() || !token.trim() || !scope.count}
          onClick={() => void sync()}
        >
          {busy ? 'Syncing…' : 'Sync ' + scope.count + (scope.count === 1 ? ' run' : ' runs')}
        </button>
        {error && (
          <div class="error" role="alert">
            {error}
          </div>
        )}
        {state?.repo && (
          <div role="status">
            <a target="_blank" rel="noreferrer" href={'https://huggingface.co/datasets/' + state.repo}>
              {state.repo}
            </a>
            {' · '}
            {state.checked} / {state.total} verified · {state.changed} updated
            {state.error && <p class="error">{state.error}</p>}
          </div>
        )}
      </div>
    </details>
  )
}
