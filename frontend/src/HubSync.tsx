import { useEffect, useState } from 'preact/hooks'
import { api, err } from './api'

type Scope = { count: number; id?: string; duck?: string; outcome?: string; q?: string }
type Progress = {
  repo: string
  total: number
  changed: number
  checked: number
  running: boolean
  error: string
}

const saved = 'duck.hub.dataset'

export function HubSync(scope: Scope) {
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
    if (busy) return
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
    <form
      class="hub-sync"
      onSubmit={e => {
        e.preventDefault()
        void sync()
      }}
    >
      <h3>Sync to Hugging Face</h3>
      <p>
        Adds {scope.id ? 'this run' : scope.count === 1 ? 'it' : 'them'} to a dataset of yours. What you
        delete here stays there.
      </p>
      <label class="field">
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
      <label class="field">
        Write token
        <input
          type="password"
          autoComplete="off"
          placeholder="hf_…"
          value={token}
          disabled={busy}
          onInput={e => setToken(e.currentTarget.value)}
        />
      </label>
      <p class="fine">
        It is used once and not kept.{' '}
        <a href="https://huggingface.co/settings/tokens" target="_blank" rel="noreferrer">
          Make one at Hugging Face
        </a>
      </p>
      <label class="check">
        <input
          type="checkbox"
          checked={create}
          disabled={busy}
          onChange={e => setCreate(e.currentTarget.checked)}
        />
        Create a private dataset if missing
      </label>
      <label class="check">
        <input
          type="checkbox"
          checked={share}
          disabled={busy}
          onChange={e => setShare(e.currentTarget.checked)}
        />
        Allow upload to an existing public dataset
      </label>
      {share && <p class="error">Anyone could download these runs, including faces and private text.</p>}
      <button class="primary" disabled={busy || !repo.trim() || !token.trim() || !scope.count}>
        {busy
          ? state?.running
            ? `Syncing ${state.checked} of ${state.total}…`
            : 'Syncing…'
          : 'Sync ' + scope.count + (scope.count === 1 ? ' run' : ' runs')}
      </button>
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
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
    </form>
  )
}
