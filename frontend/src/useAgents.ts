import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, type AgentsInfo } from './api'

export type Act = (path: string, body?: unknown, method?: string) => Promise<boolean>
/** What every page about an agent gets. */
export type Card = { info: AgentsInfo; act: Act; busy: boolean }

/** How the agents are doing, asked again every `pace` milliseconds and when `news` changes, while somebody looks. */
export function useAgents(looking: boolean, pace: number, news = 0) {
  const [info, setInfo] = useState<AgentsInfo | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  // An answer from before a change would show the old state again.
  const turn = useRef(0)
  useEffect(() => {
    if (!looking) return
    let live = true
    async function refresh() {
      const mine = turn.current
      try {
        const next = await api<AgentsInfo>('agents')
        if (live && mine === turn.current) setInfo(next)
      } catch (e) {
        if (live) setError(err(e))
      }
    }
    void refresh()
    const id = window.setInterval(() => void refresh(), pace)
    return () => {
      live = false
      clearInterval(id)
    }
  }, [looking, pace, news])
  const act: Act = async (path, body, method) => {
    turn.current++
    setBusy(true)
    setError('')
    try {
      const next = await api<AgentsInfo | { ok: true }>(path, body, method)
      if ('voice' in next) setInfo(next)
      return true
    } catch (e) {
      setError(err(e))
      return false
    } finally {
      turn.current++
      setBusy(false)
    }
  }
  return { info, error, setError, busy, act }
}
