import { useCallback, useEffect, useMemo, useRef, useState } from 'preact/hooks'
import { none, type Chips } from './suggest'
import { api, err, type About, type Duck, type Grid, type Live, type Sense } from './api'

export type StopSource = '' | 'button' | 'space key' | 'gamepad' | 'feed' | 'live' | 'bar'

type Pending = { resolve: (s: string) => void; reject: (e: Error) => void; timeout: number }
type Args = Record<string, number | string | boolean | string[] | number[]>
type Which = (duck: Duck) => boolean

const unknown: Live = {
  online: false,
  error: '',
  policy: null,
  joints: null,
  readiness: { homed: null, enabled: null, sitting: null },
  head: null,
  sim_pose: null,
  sim_body: null,
  t: 0,
  loop: null,
  move: null,
  safety: null,
  health: {},
  seat: null,
  games: [],
  play: {},
  sees: [],
  stance: { height: 0, roll: 0, pitch: 0, open: 0 },
  light: null,
  volume: null,
  petted: false,
  sim_room: null,
  camera: false,
  collecting: false,
  capture_error: false,
  recording: null,
  cue: null,
  control: {
    epoch: -1,
    stamp: 0,
    armed: false,
    paused: false,
    pause_reason: '',
    busy: false,
    holder: null,
    guest: false,
    driving: false,
    blocked: 'Waiting for the dashboard',
    effect: null,
    combo: null,
    holding: false,
    keep: false,
  },
}

export const ready: Which = ({ online, control: c }) =>
  online && c.armed && !c.blocked && !c.effect && !c.combo
export const canWalk: Which = duck => ready(duck) && duck.seat !== true

export const free: Which = duck => ready(duck) && !duck.games.length

export const canEnable =
  (guest: boolean): Which =>
  ({ online, control: c }) =>
    online && !c.armed && !c.blocked && (!c.busy || (c.guest && !guest))

const remembered = 'duck-view'

export function useFlock(notify: (message: string) => void) {
  const [about, setAbout] = useState<About[]>([])
  const [live, setLive] = useState<Record<string, Live>>({})
  const [connection, setConnection] = useState<'connecting' | 'open' | 'lost'>('connecting')
  const [open, setOpen] = useState(() => localStorage.getItem(remembered) ?? '')
  const [off, setOff] = useState<string[]>([])

  const [chat, setChat] = useState(0)
  const [chips, setChips] = useState<Chips>(none)
  const [calls, setCalls] = useState('')
  const [working, setWorking] = useState('')
  const socket = useRef<WebSocket | null>(null)
  const peer = useRef('')
  const last = useRef(0)
  // The newest state as it arrived, the least lag seen between the server's clock and this page's,
  // and sends waiting for a state that is current again after something froze the page.
  const current = useRef<Record<string, Live>>({})
  const lag = useRef(Infinity)
  const waiting = useRef(new Set<() => void>())
  const serial = useRef(0)
  const pending = useRef(new Map<string, Pending>())
  const [logVersion, setLogVersion] = useState(0)
  const [grids, setGrids] = useState<Record<string, Grid>>({})
  const [views, setViews] = useState<Record<string, Sense | ''>>({})
  const bump = useCallback(() => setLogVersion(v => v + 1), [])

  const ducks = useMemo<Duck[]>(() => about.map(a => ({ ...a, ...(live[a.id] ?? unknown) })), [about, live])
  const focus = ducks.length === 1 ? ducks[0] : (ducks.find(d => d.id === open) ?? null)
  const targets = focus ? [focus] : ducks.filter(d => !off.includes(d.id))

  const latest = useRef({ ducks, targets })
  latest.current = { ducks, targets }

  const show = useCallback((id: string) => {
    window.dispatchEvent(new Event('drive-cancel'))
    localStorage.setItem(remembered, id)
    setOpen(id)
  }, [])
  const toggle = useCallback((id: string) => {
    window.dispatchEvent(new Event('drive-cancel'))
    setOff(old => (old.includes(id) ? old.filter(x => x !== id) : [...old, id]))
  }, [])

  const chosen = targets.map(d => d.id).join(' ')
  const session = connection === 'open' ? peer.current : ''
  useEffect(() => {
    if (session) socket.current?.send(JSON.stringify({ select: chosen ? chosen.split(' ') : [] }))
  }, [chosen, session])

  const watch = useCallback(
    (place: string, view: Sense | '') =>
      setViews(old => ((old[place] ?? '') === view ? old : { ...old, [place]: view })),
    [],
  )
  const wanted = [...new Set(Object.values(views).filter(Boolean))].join(' ')
  useEffect(() => {
    if (session) socket.current?.send(JSON.stringify({ watch: wanted ? wanted.split(' ') : [] }))
  }, [wanted, session])

  const [muted, setMuted] = useState(() => localStorage.getItem('duck-muted') === 'true')
  const players = useRef(new Map<string, { cue: number; audio: HTMLAudioElement }>())
  const toggleAudio = () => {
    localStorage.setItem('duck-muted', String(!muted))
    setMuted(!muted)
  }
  useEffect(() => {
    for (const { id, cue, online, control, volume } of ducks) {
      const player = players.current.get(id) ?? { cue: 0, audio: new Audio() }
      players.current.set(id, player)
      if (control.paused || muted || !online) player.audio.pause()
      if (!cue || cue[0] === player.cue) continue
      player.cue = cue[0]
      if (control.paused || muted || !/^\/api\/(emotions|sounds)\//.test(cue[1])) continue
      player.audio.src = cue[1]
      player.audio.volume = (volume ?? 70) / 200
      void player.audio.play().catch(() => {})
    }
  }, [ducks, muted])

  useEffect(() => {
    let closed = false,
      retry = 0,
      delay = 400
    function connect() {
      const ws = new WebSocket(
        (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws',
      )
      socket.current = ws
      last.current = Date.now()
      ws.onmessage = event => {
        if (closed || socket.current !== ws) return
        const data = JSON.parse(event.data)
        if (data.type === 'flock') return setAbout(data.ducks)
        if (data.type === 'chips') return setChips({ all: data.all, ducks: data.ducks })
        if (data.type === 'grid') return setGrids(old => ({ ...old, [data.duck]: data.grid }))
        if (data.type === 'state') {
          last.current = Date.now()
          current.current = data.ducks
          // A confirm box or a busy tab holds messages back. They are delivered late, oldest first:
          // only one that arrived about as quickly as the quickest is current.
          const stamp = Object.values(data.ducks as Record<string, Live>)[0]?.control.stamp
          const behind = stamp ? performance.now() / 1000 - stamp : 0
          if (stamp) lag.current = Math.min(lag.current, behind)
          if (!stamp || behind - lag.current < 0.3) {
            waiting.current.forEach(wake => wake())
            waiting.current.clear()
          }
          delay = 400
          peer.current = data.peer
          setConnection('open')
          setLive(data.ducks)
          setChat(data.chat)
          setCalls(data.calls || '')
          setWorking(data.working || '')
          return
        }
        const job = pending.current.get(data.id)
        if (job) {
          window.clearTimeout(job.timeout)
          pending.current.delete(data.id)
          if (data.type === 'error') job.reject(new Error(data.message))
          else job.resolve(data.message)
          bump()
        } else if (data.type === 'error') {
          window.dispatchEvent(new Event('drive-cancel'))
          notify(data.message)
        }
      }
      ws.onclose = event => {
        if (closed || socket.current !== ws) return
        window.dispatchEvent(new Event('drive-cancel'))
        lag.current = Infinity
        waiting.current.forEach(wake => wake())
        waiting.current.clear()
        setCalls('')
        peer.current = ''
        setLive({})
        setConnection('lost')
        for (const p of pending.current.values()) {
          clearTimeout(p.timeout)
          p.reject(new Error('Dashboard disconnected'))
        }
        pending.current.clear()
        if (event.code === 4401) {
          window.dispatchEvent(new Event('locked'))
          return
        }
        void api('config').catch(() => {})
        retry = window.setTimeout(connect, delay)
        delay = Math.min(5000, delay * 2)
      }
    }
    connect()
    let looked = Date.now(),
      awake = looked
    const watch = window.setInterval(() => {
      const now = Date.now()
      // A confirm box or a sleeping computer stops this page, not the server. What came meanwhile is still to be
      // delivered, so silence counts from the moment the page can hear again.
      if (now - looked > 1500) awake = now
      looked = now
      if (socket.current?.readyState === WebSocket.OPEN && now - Math.max(last.current, awake) > 1800) {
        socket.current.close()
        setConnection('lost')
        setLive({})
      }
    }, 350)
    return () => {
      closed = true
      players.current.forEach(({ audio }) => audio.pause())
      window.clearInterval(watch)
      window.clearTimeout(retry)
      socket.current?.close()
      for (const p of pending.current.values()) {
        clearTimeout(p.timeout)
        p.reject(new Error('Dashboard closed'))
      }
      pending.current.clear()
    }
  }, [notify])

  const send = useCallback(
    async (action: string, params: Args = {}, which: Which = ready, ack = true): Promise<string> => {
      // Stop and Release count whatever the state, so they go out over any open connection at once.
      const everyone = action === 'stop' || action === 'release'
      const stale = () => {
        const ws = socket.current
        return !ws || ws.readyState !== WebSocket.OPEN || (!everyone && Date.now() - last.current > 1000)
      }
      // A confirm box freezes the page and with it the state. Wait for a current one rather than refuse.
      // Driving never waits: a late drive packet is worse than none.
      if (stale() && action !== 'drive' && socket.current?.readyState === WebSocket.OPEN)
        await new Promise<void>(resolve => {
          const wake = () => {
            window.clearTimeout(timer)
            waiting.current.delete(wake)
            resolve()
          }
          const timer = window.setTimeout(wake, 2000)
          waiting.current.add(wake)
        })
      const ws = socket.current
      if (!ws || stale() || (action === 'drive' && ws.bufferedAmount > 1024))
        throw new Error('Connection unavailable')
      const meant = everyone ? latest.current.ducks : latest.current.targets.filter(which)
      if (!meant.length) throw new Error('Select a duck that is ready')
      const id = ack ? String(++serial.current) : ''
      const to = Object.fromEntries(
        meant.map(d => {
          const { epoch, stamp } = current.current[d.id]?.control ?? d.control
          return [d.id, [epoch, stamp]]
        }),
      )
      ws.send(JSON.stringify({ action, id, to, ...params }))
      if (!ack) return ''
      return new Promise<string>((resolve, reject) => {
        const timeout = window.setTimeout(() => {
          pending.current.delete(id)
          reject(new Error('Command unconfirmed'))
        }, 4000)
        pending.current.set(id, { resolve, reject, timeout })
      })
    },
    [],
  )

  const stop = useCallback(
    async (ids: string[] = [], source: StopSource = '', release = false) => {
      window.dispatchEvent(new Event('drive-cancel'))
      try {
        const response = await api<{ message: string }>('control/stop', { ducks: ids, source, release })
        bump()
        notify(response.message)
      } catch (e) {
        try {
          notify(await send('stop'))
        } catch (second) {
          notify('Stop unconfirmed. ' + err(second || e))
        }
      }
    },
    [notify, send],
  )

  const hush = useCallback(() => players.current.forEach(({ audio }) => audio.pause()), [])
  return {
    grids,
    watch,
    hush,
    ducks,
    focus,
    targets,
    show,
    toggle,
    peer,
    connection,
    chat,
    chips,
    working,
    calls,
    logVersion,
    bump,
    send,
    stop,
    muted,
    toggleAudio,
  }
}
export type Flock = ReturnType<typeof useFlock>
