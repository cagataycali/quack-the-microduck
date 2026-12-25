import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, type AgentsInfo, type ThinkerTurn } from './api'
import { known } from './thoughts'

/** Changes something. `report` gets what went wrong where the page of the agents is not open. */
export type Act = (
  path: string,
  body?: unknown,
  method?: string,
  report?: (text: string) => void,
) => Promise<boolean>
/** What every page about an agent gets. */
export type Card = { info: AgentsInfo; act: Act; busy: boolean }

/** A Thinker has news many times in a turn. This often is enough to follow its switch and its turns, in
 *  milliseconds. */
const OFTEN = 1500
const LIVELY = 300

/** How the agents are doing, asked again every `pace` milliseconds and soon after `news` changes, while somebody
 *  looks. */
export function useAgents(looking: boolean, pace: number, news = '') {
  const [info, setInfo] = useState<AgentsInfo | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  // An answer from before a change would show the old state again.
  const turn = useRef(0)
  const asked = useRef(-Infinity)
  const watched = useRef(false)
  const refresh = useRef(async () => {
    const mine = turn.current
    asked.current = performance.now()
    try {
      const next = await api<AgentsInfo>('agents')
      if (watched.current && mine === turn.current) setInfo(next)
    } catch (e) {
      if (watched.current) setError(err(e))
    }
  }).current
  useEffect(() => {
    if (!looking) return
    watched.current = true
    void refresh()
    const id = window.setInterval(() => void refresh(), pace)
    return () => {
      watched.current = false
      clearInterval(id)
    }
  }, [looking, pace])
  useEffect(() => {
    if (!looking || !news) return
    const soon = window.setTimeout(
      () => void refresh(),
      Math.max(0, asked.current + OFTEN - performance.now()),
    )
    return () => clearTimeout(soon)
  }, [looking, news])
  const act: Act = async (path, body, method, report = setError) => {
    turn.current++
    setBusy(true)
    setError('')
    try {
      const next = await api<AgentsInfo | { ok: true }>(path, body, method)
      if ('voice' in next) setInfo(next)
      return true
    } catch (e) {
      report(err(e))
      return false
    } finally {
      turn.current++
      setBusy(false)
    }
  }
  return { info, error, setError, busy, act }
}

/** The last turns of these Thinkers, by the ID of their duck, followed while somebody looks. */
export function useTurns(ids: string[], looking: boolean, news: number) {
  const [turns, setTurns] = useState<Record<string, ThinkerTurn[]>>({})
  const latest = useRef(turns)
  const job = useRef({ running: false, again: false })
  const which = ids.join()
  useEffect(() => {
    if (!looking || !which) return
    async function follow() {
      if (job.current.running) {
        job.current.again = true
        return
      }
      job.current.running = true
      do {
        job.current.again = false
        const fresh = await Promise.all(
          which.split(',').map(async id => {
            const old = latest.current[id] ?? []
            const after = known(old)
            try {
              const path = `agents/thinker/${id}/turns?after=${after}`
              const next = (await api<{ turns: ThinkerTurn[] }>(path)).turns
              return [id, [...old.filter(t => t.id <= after), ...next].slice(-40)] as const
            } catch {
              // The connection is told of elsewhere. The next news asks again.
              return [id, old] as const
            }
          }),
        )
        latest.current = { ...latest.current, ...Object.fromEntries(fresh) }
        setTurns(latest.current)
        await new Promise(done => setTimeout(done, LIVELY))
      } while (job.current.again)
      job.current.running = false
    }
    void follow()
  }, [looking, which, news])
  return turns
}
